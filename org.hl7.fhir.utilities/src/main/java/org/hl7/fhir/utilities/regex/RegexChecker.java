package org.hl7.fhir.utilities.regex;

import java.util.ArrayList;
import java.util.List;

/**
 * Inspects a regular expression - one from content: a FHIRPath matches(), matchesFull() or replaceMatches(), or
 * the regex extension - for the things that make it a problem for other implementations. It never runs the regex.
 *
 * <p>FHIRPath doesn't prescribe a regex dialect: platforms use their native regex engines, and FHIRPath recommends
 * PCRE as the dialect most likely to be broadly supported (the same rules are taken to apply to the regex
 * extension). So there are two kinds of finding:</p>
 *
 * <ul>
 *   <li>{@link Kind#PORTABILITY}: a feature some of the common engines (Java, .NET, JavaScript, RE2 - Go and
 *   re2js -, Python) reject, ignore or read differently: lookaround, backreferences, possessive quantifiers and
 *   atomic groups, \Q..\E, \A and \z, inline flags, Java's own character classes, class intersection, and
 *   escapes whose meaning differs</li>
 *   <li>{@link Kind#MALICIOUS}: a pattern that can backtrack catastrophically (ReDoS): a repeated group that
 *   contains a repeated item and nothing that separates one repetition from the next (<code>(a+)+</code>,
 *   <code>(\w+\s?)*</code>), or a repeated group whose alternatives can match the same text
 *   (<code>(a|aa)+</code>, <code>(\w|\d)*</code>). Engines that guard against ReDoS - timeouts, linear
 *   engines, security scanners - treat these as malicious content</li>
 * </ul>
 *
 * <p>The ReDoS check is a static approximation, as all of them are (cf. safe-regex, SonarSource's
 * RegexStackOverflowCheck): it looks for the shapes that cause exponential backtracking, and passes the common
 * safe forms, such as a repeated group with a mandatory separator the repeated item can't match
 * (<code>(\.(0|[1-9][0-9]*))+</code>). Possessive quantifiers and atomic groups don't backtrack, and aren't
 * reported as malicious. A regex that isn't valid Java isn't analysed for ReDoS (the validator reports it
 * elsewhere).</p>
 */
public class RegexChecker {

  public enum Kind { PORTABILITY, MALICIOUS }

  public static class RegexIssue {
    private final Kind kind;
    private final String feature;
    private final String engines;

    RegexIssue(Kind kind, String feature, String engines) {
      this.kind = kind;
      this.feature = feature;
      this.engines = engines;
    }

    public Kind getKind() {
      return kind;
    }

    /** what it is about the regex (for the message: "uses {feature}") */
    public String getFeature() {
      return feature;
    }

    /** for a portability issue, the engines that have a problem with it; null for a malicious one */
    public String getEngines() {
      return engines;
    }

    @Override
    public String toString() {
      return kind + ": " + feature + (engines == null ? "" : " (" + engines + ")");
    }
  }

  private static final String RE2 = "RE2 (Go, re2js)";
  private static final int MAX_CODE_POINT = 0x10FFFF;

  private RegexChecker() {
    // static methods only
  }

  /**
   * @return the issues with the regex, each once: portability issues in the order found, then any malicious one
   */
  public static List<RegexIssue> check(String regex) {
    List<RegexIssue> res = new ArrayList<>();
    if (regex == null || regex.isEmpty()) {
      return res;
    }
    checkPortability(regex, res);
    try {
      Node root = new Parser(regex).parse();
      String malicious = findMalicious(root);
      if (malicious != null) {
        res.add(new RegexIssue(Kind.MALICIOUS, malicious, null));
      }
    } catch (IllegalArgumentException e) {
      // not a regex the parser understands: no ReDoS analysis
    }
    return res;
  }

  // --- portability ------------------------------------------------------------------------------

  private static void add(List<RegexIssue> res, String feature, String engines) {
    for (RegexIssue i : res) {
      if (i.feature.equals(feature)) {
        return;
      }
    }
    res.add(new RegexIssue(Kind.PORTABILITY, feature, engines));
  }

  private static void checkPortability(String r, List<RegexIssue> res) {
    int i = 0;
    int classDepth = 0;
    boolean afterQuantifier = false;
    while (i < r.length()) {
      char c = r.charAt(i);
      boolean quantifier = false;
      if (c == '\\' && i + 1 < r.length()) {
        char n = r.charAt(i + 1);
        if (classDepth == 0 && n >= '1' && n <= '9') {
          add(res, "a backreference (\\" + n + ")", RE2);
        } else if (classDepth == 0 && n == 'k' && i + 2 < r.length() && r.charAt(i + 2) == '<') {
          add(res, "a named backreference (\\k<..>)", RE2);
        } else if (n == 'Q') {
          add(res, "\\Q..\\E quoting", "JavaScript, Python");
          int e = r.indexOf("\\E", i + 2);
          i = e < 0 ? r.length() : e + 2;
          afterQuantifier = false;
          continue;
        } else if (classDepth == 0 && (n == 'A' || n == 'Z' || n == 'z')) {
          add(res, "the anchor \\" + n, "JavaScript" + (n == 'z' ? ", Python before 3.14" : ""));
        } else if (n == 'G' || n == 'R' || n == 'X' || n == 'h' || n == 'H' || n == 'K') {
          add(res, "the escape \\" + n, "most engines other than Java and PCRE, which don't support it or read it differently");
        } else if ((n == 'p' || n == 'P') && i + 2 < r.length() && r.charAt(i + 2) == '{') {
          int e = r.indexOf('}', i + 3);
          String name = e < 0 ? "" : r.substring(i + 3, e);
          if (name.startsWith("java") || name.startsWith("In") || (name.startsWith("Is") && name.length() > 2)) {
            add(res, "a Java character class (\\" + n + "{" + name + "})", "engines other than Java");
          }
        }
        i += 2;
        afterQuantifier = false;
        continue;
      }
      if (classDepth > 0) {
        if (c == '[') {
          if (!r.substring(0, i).contains("&&")) {
            add(res, "a character class inside a character class (union or intersection)", "engines other than Java");
          }
          classDepth++;
        } else if (c == '&' && i + 1 < r.length() && r.charAt(i + 1) == '&') {
          add(res, "character class intersection (&&)", "engines other than Java");
        } else if (c == ']') {
          classDepth--;
        }
        i++;
        continue;
      }
      if (c == '[') {
        classDepth = 1;
        // a ] first (or after ^) is a literal
        if (i + 1 < r.length() && r.charAt(i + 1) == '^') {
          i++;
        }
        if (i + 1 < r.length() && r.charAt(i + 1) == ']') {
          i++;
        }
      } else if (c == '(' && i + 1 < r.length() && r.charAt(i + 1) == '?') {
        String rest = r.substring(i + 2);
        if (rest.startsWith("=") || rest.startsWith("!")) {
          add(res, "lookahead", RE2);
        } else if (rest.startsWith("<=") || rest.startsWith("<!")) {
          add(res, "lookbehind", RE2 + ", older JavaScript engines");
        } else if (rest.startsWith(">")) {
          add(res, "an atomic group", "JavaScript, " + RE2 + ", Python before 3.11");
        } else if (rest.startsWith("P<") || rest.startsWith("P=") || rest.startsWith("P>")) {
          add(res, "a Python-style named group ((?P<..>))", "Java, JavaScript, .NET");
        } else if (rest.startsWith("#")) {
          add(res, "a comment group", "Java, JavaScript, " + RE2);
        } else if (!rest.isEmpty() && (Character.isLetter(rest.charAt(0)) || rest.charAt(0) == '-') && !rest.startsWith("<")) {
          add(res, "inline flags", "JavaScript, and they can change whether it's case-sensitive and single line, as FHIRPath requires");
        }
      } else if (c == '*' || c == '+' || c == '?') {
        if (afterQuantifier && c == '+') {
          add(res, "a possessive quantifier", "JavaScript, " + RE2 + ", Python before 3.11");
        }
        quantifier = !afterQuantifier;
      } else if (c == '}') {
        quantifier = i > 0 && isQuantifierEnd(r, i);
      }
      afterQuantifier = quantifier;
      i++;
    }
  }

  /** whether the } at end closes a {n}, {n,} or {n,m} quantifier */
  private static boolean isQuantifierEnd(String r, int end) {
    int s = r.lastIndexOf('{', end);
    return s >= 0 && isQuantifierBody(r.substring(s + 1, end));
  }

  /** what is between the braces of a counted quantifier: digits, then optionally a comma and more digits (n, n, or n,m) */
  private static boolean isQuantifierBody(String q) {
    int i = 0;
    while (i < q.length() && isDigit(q.charAt(i))) {
      i++;
    }
    if (i == 0) {
      return false;
    }
    if (i < q.length() && q.charAt(i) == ',') {
      i++;
      while (i < q.length() && isDigit(q.charAt(i))) {
        i++;
      }
    }
    return i == q.length();
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  // --- the parse tree, for the ReDoS analysis ---------------------------------------------------

  /** a set of code points: sorted, disjoint, inclusive ranges */
  static class CharSet {
    final List<int[]> ranges = new ArrayList<>();

    static CharSet of(int lo, int hi) {
      CharSet s = new CharSet();
      s.ranges.add(new int[] {lo, hi});
      return s;
    }

    static CharSet any() {
      return of(0, MAX_CODE_POINT);
    }

    static CharSet none() {
      return new CharSet();
    }

    CharSet union(CharSet o) {
      List<int[]> all = new ArrayList<>(ranges);
      all.addAll(o.ranges);
      all.sort((a, b) -> Integer.compare(a[0], b[0]));
      CharSet res = new CharSet();
      for (int[] r : all) {
        if (!res.ranges.isEmpty() && r[0] <= res.ranges.get(res.ranges.size() - 1)[1] + 1) {
          int[] last = res.ranges.get(res.ranges.size() - 1);
          last[1] = Math.max(last[1], r[1]);
        } else {
          res.ranges.add(new int[] {r[0], r[1]});
        }
      }
      return res;
    }

    CharSet complement() {
      CharSet res = new CharSet();
      int next = 0;
      for (int[] r : ranges) {
        if (r[0] > next) {
          res.ranges.add(new int[] {next, r[0] - 1});
        }
        next = r[1] + 1;
      }
      if (next <= MAX_CODE_POINT) {
        res.ranges.add(new int[] {next, MAX_CODE_POINT});
      }
      return res;
    }

    boolean intersects(CharSet o) {
      for (int[] a : ranges) {
        for (int[] b : o.ranges) {
          if (a[0] <= b[1] && b[0] <= a[1]) {
            return true;
          }
        }
      }
      return false;
    }

    boolean isEmpty() {
      return ranges.isEmpty();
    }
  }

  /** a node: an alternation, a sequence, a repeated item, a group, or a single atom */
  abstract static class Node {
    /** the characters it can consume */
    abstract CharSet chars();

    /** whether it can match the empty string */
    abstract boolean nullable();
  }

  static class Atom extends Node {
    final CharSet set;
    final boolean zeroWidth;

    Atom(CharSet set, boolean zeroWidth) {
      this.set = set;
      this.zeroWidth = zeroWidth;
    }

    @Override
    CharSet chars() {
      return set;
    }

    @Override
    boolean nullable() {
      return zeroWidth;
    }
  }

  static class Alternation extends Node {
    final List<Sequence> alternatives = new ArrayList<>();

    @Override
    CharSet chars() {
      CharSet s = CharSet.none();
      for (Sequence a : alternatives) {
        s = s.union(a.chars());
      }
      return s;
    }

    @Override
    boolean nullable() {
      for (Sequence a : alternatives) {
        if (a.nullable()) {
          return true;
        }
      }
      return false;
    }
  }

  static class Sequence extends Node {
    final List<Node> items = new ArrayList<>();

    @Override
    CharSet chars() {
      CharSet s = CharSet.none();
      for (Node n : items) {
        s = s.union(n.chars());
      }
      return s;
    }

    @Override
    boolean nullable() {
      for (Node n : items) {
        if (!n.nullable()) {
          return false;
        }
      }
      return true;
    }
  }

  static class Group extends Node {
    final Alternation body;
    final boolean atomic;
    final boolean zeroWidth;

    Group(Alternation body, boolean atomic, boolean zeroWidth) {
      this.body = body;
      this.atomic = atomic;
      this.zeroWidth = zeroWidth;
    }

    @Override
    CharSet chars() {
      return zeroWidth ? CharSet.none() : body.chars();
    }

    @Override
    boolean nullable() {
      return zeroWidth || body.nullable();
    }
  }

  static class Repeat extends Node {
    final Node item;
    final int min;
    final boolean unbounded;
    final boolean possessive;

    Repeat(Node item, int min, boolean unbounded, boolean possessive) {
      this.item = item;
      this.min = min;
      this.unbounded = unbounded;
      this.possessive = possessive;
    }

    @Override
    CharSet chars() {
      return item.chars();
    }

    @Override
    boolean nullable() {
      return min == 0 || item.nullable();
    }
  }

  /** a recursive descent parser for the Java/PCRE regex syntax, as far as the ReDoS analysis needs it */
  static class Parser {
    private final String r;
    private int i;

    Parser(String r) {
      this.r = r;
    }

    Node parse() {
      Alternation a = alternation();
      if (i < r.length()) {
        throw new IllegalArgumentException("Unexpected ) at " + i);
      }
      return a;
    }

    private Alternation alternation() {
      Alternation a = new Alternation();
      a.alternatives.add(sequence());
      while (i < r.length() && r.charAt(i) == '|') {
        i++;
        a.alternatives.add(sequence());
      }
      return a;
    }

    private Sequence sequence() {
      Sequence s = new Sequence();
      while (i < r.length() && r.charAt(i) != '|' && r.charAt(i) != ')') {
        Node atom = atom();
        s.items.add(quantified(atom));
      }
      return s;
    }

    private Node quantified(Node atom) {
      if (i >= r.length()) {
        return atom;
      }
      char c = r.charAt(i);
      int min;
      boolean unbounded;
      if (c == '*') {
        min = 0;
        unbounded = true;
        i++;
      } else if (c == '+') {
        min = 1;
        unbounded = true;
        i++;
      } else if (c == '?') {
        min = 0;
        unbounded = false;
        i++;
      } else if (c == '{' && r.indexOf('}', i) > i && isQuantifierBody(r.substring(i + 1, r.indexOf('}', i)))) {
        int e = r.indexOf('}', i);
        String q = r.substring(i + 1, e);
        int comma = q.indexOf(',');
        min = Integer.parseInt(comma < 0 ? q : q.substring(0, comma));
        unbounded = comma >= 0 && comma == q.length() - 1;
        if (comma >= 0 && !unbounded) {
          // a large bounded repeat backtracks like an unbounded one
          unbounded = Integer.parseInt(q.substring(comma + 1)) > 25;
        }
        i = e + 1;
      } else {
        return atom;
      }
      boolean possessive = false;
      if (i < r.length() && (r.charAt(i) == '?' || r.charAt(i) == '+')) {
        possessive = r.charAt(i) == '+';
        i++;
      }
      return new Repeat(atom, min, unbounded, possessive);
    }

    private Node atom() {
      char c = r.charAt(i);
      switch (c) {
      case '(':
        return group();
      case '[':
        return new Atom(charClass(), false);
      case '.':
        i++;
        return new Atom(CharSet.any(), false); // single line mode, as FHIRPath requires
      case '^':
      case '$':
        i++;
        return new Atom(CharSet.none(), true);
      case '\\':
        return escape(false);
      default:
        i++;
        int cp = c;
        if (Character.isHighSurrogate(c) && i < r.length() && Character.isLowSurrogate(r.charAt(i))) {
          cp = Character.toCodePoint(c, r.charAt(i));
          i++;
        }
        return new Atom(CharSet.of(cp, cp), false);
      }
    }

    private Node group() {
      i++; // (
      boolean atomic = false;
      boolean zeroWidth = false;
      if (i < r.length() && r.charAt(i) == '?') {
        i++;
        if (r.startsWith("=", i) || r.startsWith("!", i)) {
          zeroWidth = true;
          i++;
        } else if (r.startsWith("<=", i) || r.startsWith("<!", i)) {
          zeroWidth = true;
          i += 2;
        } else if (r.startsWith(">", i)) {
          atomic = true;
          i++;
        } else if (r.startsWith(":", i)) {
          i++;
        } else if (r.startsWith("<", i) || r.startsWith("P<", i)) {
          int e = r.indexOf('>', i);
          if (e < 0) {
            throw new IllegalArgumentException("Unterminated group name");
          }
          i = e + 1;
        } else {
          // flags: (?i) or (?i:...)
          while (i < r.length() && (Character.isLetter(r.charAt(i)) || r.charAt(i) == '-')) {
            i++;
          }
          if (i < r.length() && r.charAt(i) == ')') {
            i++;
            return new Atom(CharSet.none(), true);
          }
          if (i < r.length() && r.charAt(i) == ':') {
            i++;
          } else {
            throw new IllegalArgumentException("Unknown group at " + i);
          }
        }
      }
      Alternation body = alternation();
      if (i >= r.length() || r.charAt(i) != ')') {
        throw new IllegalArgumentException("Unclosed group");
      }
      i++;
      return new Group(body, atomic, zeroWidth);
    }

    /** an escape; in a class, the character (set) it stands for */
    private Atom escape(boolean inClass) {
      i++; // the backslash
      if (i >= r.length()) {
        throw new IllegalArgumentException("Trailing backslash");
      }
      char c = r.charAt(i++);
      switch (c) {
      case 'd':
        return new Atom(digits(), false);
      case 'D':
        return new Atom(digits().complement(), false);
      case 'w':
        return new Atom(word(), false);
      case 'W':
        return new Atom(word().complement(), false);
      case 's':
        return new Atom(space(), false);
      case 'S':
        return new Atom(space().complement(), false);
      case 't':
        return literal('\t');
      case 'n':
        return literal('\n');
      case 'r':
        return literal('\r');
      case 'f':
        return literal('\f');
      case 'e':
        return literal(0x1B);
      case 'a':
        return literal(0x07);
      case 'x':
        if (i < r.length() && r.charAt(i) == '{') {
          int e = r.indexOf('}', i);
          if (e < 0) {
            throw new IllegalArgumentException("Bad \\x{");
          }
          int cp = Integer.parseInt(r.substring(i + 1, e), 16);
          i = e + 1;
          return literal(cp);
        }
        return literal(hex(2));
      case 'u':
        return literal(hex(4));
      case 'p':
      case 'P':
        if (i < r.length() && r.charAt(i) == '{') {
          int e = r.indexOf('}', i);
          i = e < 0 ? r.length() : e + 1;
        } else {
          i++;
        }
        return new Atom(CharSet.any(), false); // a property: could be anything
      case 'Q': {
        int e = r.indexOf("\\E", i);
        String q = e < 0 ? r.substring(i) : r.substring(i, e);
        i = e < 0 ? r.length() : e + 2;
        CharSet s = CharSet.none();
        for (int k = 0; k < q.length(); k++) {
          s = s.union(CharSet.of(q.charAt(k), q.charAt(k)));
        }
        return new Atom(s, q.isEmpty()); // (approximately: the quoted text, as a set)
      }
      case 'b':
        if (inClass) {
          return literal(0x08);
        }
        return new Atom(CharSet.none(), true);
      case 'B':
      case 'A':
      case 'z':
      case 'Z':
      case 'G':
        return new Atom(CharSet.none(), true);
      default:
        if (!inClass && ((c >= '1' && c <= '9') || c == 'k')) {
          if (c == 'k') {
            int e = r.indexOf('>', i);
            i = e < 0 ? r.length() : e + 1;
          }
          // a backreference: whatever the group matched
          return new Atom(CharSet.any(), true);
        }
        return literal(c);
      }
    }

    private int hex(int n) {
      if (i + n > r.length()) {
        throw new IllegalArgumentException("Bad hex escape");
      }
      int v = Integer.parseInt(r.substring(i, i + n), 16);
      i += n;
      return v;
    }

    private CharSet charClass() {
      i++; // [
      boolean negated = false;
      if (i < r.length() && r.charAt(i) == '^') {
        negated = true;
        i++;
      }
      CharSet s = CharSet.none();
      boolean first = true;
      while (i < r.length() && (r.charAt(i) != ']' || first)) {
        first = false;
        char c = r.charAt(i);
        if (c == '[' || (c == '&' && i + 1 < r.length() && r.charAt(i + 1) == '&')) {
          // Java's class union / intersection: too much to follow - it could be anything
          skipToClassEnd();
          return CharSet.any();
        }
        CharSet item;
        int lo = -1;
        if (c == '\\') {
          Atom a = escape(true);
          item = a.set;
          if (a.set.ranges.size() == 1 && a.set.ranges.get(0)[0] == a.set.ranges.get(0)[1]) {
            lo = a.set.ranges.get(0)[0];
          }
        } else {
          lo = r.codePointAt(i);
          i += Character.charCount(lo);
          item = CharSet.of(lo, lo);
        }
        if (lo >= 0 && i + 1 < r.length() && r.charAt(i) == '-' && r.charAt(i + 1) != ']') {
          i++;
          int hi;
          if (r.charAt(i) == '\\') {
            Atom a = escape(true);
            hi = a.set.ranges.isEmpty() ? lo : a.set.ranges.get(0)[0];
          } else {
            hi = r.codePointAt(i);
            i += Character.charCount(hi);
          }
          item = CharSet.of(Math.min(lo, hi), Math.max(lo, hi));
        }
        s = s.union(item);
      }
      if (i >= r.length()) {
        throw new IllegalArgumentException("Unclosed character class");
      }
      i++; // ]
      return negated ? s.complement() : s;
    }

    private void skipToClassEnd() {
      int depth = 1;
      while (i < r.length() && depth > 0) {
        char c = r.charAt(i);
        if (c == '\\') {
          i += 2;
          continue;
        }
        if (c == '[') {
          depth++;
        } else if (c == ']') {
          depth--;
        }
        i++;
      }
    }

    private static Atom literal(int cp) {
      return new Atom(CharSet.of(cp, cp), false);
    }

    private static CharSet digits() {
      return CharSet.of('0', '9');
    }

    private static CharSet word() {
      return CharSet.of('a', 'z').union(CharSet.of('A', 'Z')).union(digits()).union(CharSet.of('_', '_'));
    }

    private static CharSet space() {
      return CharSet.of('\t', '\r').union(CharSet.of(' ', ' '));
    }
  }

  // --- the ReDoS analysis -----------------------------------------------------------------------

  /** a description of the first catastrophic backtracking shape found, or null */
  private static String findMalicious(Node n) {
    if (n instanceof Repeat) {
      Repeat rp = (Repeat) n;
      if (rp.unbounded && !rp.possessive) {
        String s = maliciousRepeat(rp.item);
        if (s != null) {
          return s;
        }
      }
      return findMalicious(rp.item);
    } else if (n instanceof Group) {
      Group g = (Group) n;
      return g.atomic ? null : findMalicious(g.body);
    } else if (n instanceof Alternation) {
      for (Sequence s : ((Alternation) n).alternatives) {
        String r = findMalicious(s);
        if (r != null) {
          return r;
        }
      }
    } else if (n instanceof Sequence) {
      for (Node c : ((Sequence) n).items) {
        String r = findMalicious(c);
        if (r != null) {
          return r;
        }
      }
    }
    return null;
  }

  /** whether what's repeated, without limit, can match the same text in more than one way */
  private static String maliciousRepeat(Node item) {
    if (!(item instanceof Group)) {
      return null;
    }
    Group g = (Group) item;
    if (g.atomic || g.zeroWidth) {
      return null;
    }
    for (Sequence alt : g.body.alternatives) {
      CharSet inner = innerRepeatChars(alt);
      if (inner != null && !hasSeparator(alt, inner)) {
        return "nested quantifiers (a repeated item inside a repeated group, with nothing to tell the repetitions apart)";
      }
    }
    if (overlappingAlternatives(g.body)) {
      return "a repeated group whose alternatives can match the same text";
    }
    return null;
  }

  /** the characters the unbounded repeats inside the sequence can consume (null if there are none) */
  private static CharSet innerRepeatChars(Node n) {
    if (n instanceof Repeat) {
      Repeat rp = (Repeat) n;
      if (rp.possessive) {
        return null;
      }
      CharSet inside = innerRepeatChars(rp.item);
      if (rp.unbounded) {
        return inside == null ? rp.item.chars() : inside.union(rp.item.chars());
      }
      return inside;
    } else if (n instanceof Group) {
      Group g = (Group) n;
      return g.atomic || g.zeroWidth ? null : innerRepeatChars(g.body);
    } else if (n instanceof Alternation) {
      CharSet res = null;
      for (Sequence s : ((Alternation) n).alternatives) {
        CharSet c = innerRepeatChars(s);
        res = c == null ? res : res == null ? c : res.union(c);
      }
      return res;
    } else if (n instanceof Sequence) {
      CharSet res = null;
      for (Node c : ((Sequence) n).items) {
        CharSet s = innerRepeatChars(c);
        res = s == null ? res : res == null ? s : res.union(s);
      }
      return res;
    }
    return null;
  }

  /** whether the sequence has a mandatory part the inner repeats can't consume, which separates the repetitions */
  private static boolean hasSeparator(Sequence alt, CharSet inner) {
    for (Node n : alt.items) {
      if (!n.nullable() && !(n instanceof Repeat && ((Repeat) n).unbounded) && isSimple(n) && !n.chars().isEmpty() && !n.chars().intersects(inner)) {
        return true;
      }
    }
    return false;
  }

  /** an atom, or a group of a single alternative of atoms: something that consumes a fixed set of characters */
  private static boolean isSimple(Node n) {
    if (n instanceof Atom) {
      return true;
    }
    if (n instanceof Repeat) {
      return isSimple(((Repeat) n).item);
    }
    if (n instanceof Group) {
      Group g = (Group) n;
      if (g.zeroWidth || g.body.alternatives.size() != 1) {
        return false;
      }
      for (Node c : g.body.alternatives.get(0).items) {
        if (!isSimple(c)) {
          return false;
        }
      }
      return true;
    }
    return false;
  }

  /**
   * whether two of the alternatives can match the same text in more than one way: each a run of single characters,
   * and either the same length and matching position by position ((\w|\d), (ab|ab)), or the longer one made of
   * repeats of the shorter ((a|aa), (ab|abab)). (Mr|Mrs) is not: there's only one way to match any text
   */
  private static boolean overlappingAlternatives(Alternation a) {
    List<List<CharSet>> runs = new ArrayList<>();
    for (Sequence s : a.alternatives) {
      List<CharSet> run = new ArrayList<>();
      for (Node n : s.items) {
        if (!(n instanceof Atom) || ((Atom) n).zeroWidth) {
          run = null;
          break;
        }
        run.add(((Atom) n).set);
      }
      if (run != null && !run.isEmpty()) {
        runs.add(run);
      }
    }
    for (int x = 0; x < runs.size(); x++) {
      for (int y = x + 1; y < runs.size(); y++) {
        List<CharSet> s = runs.get(x).size() <= runs.get(y).size() ? runs.get(x) : runs.get(y);
        List<CharSet> l = s == runs.get(x) ? runs.get(y) : runs.get(x);
        if (l.size() % s.size() != 0) {
          continue;
        }
        boolean overlap = true;
        for (int k = 0; k < l.size() && overlap; k++) {
          overlap = s.get(k % s.size()).intersects(l.get(k));
        }
        if (overlap) {
          return true;
        }
      }
    }
    return false;
  }
}
