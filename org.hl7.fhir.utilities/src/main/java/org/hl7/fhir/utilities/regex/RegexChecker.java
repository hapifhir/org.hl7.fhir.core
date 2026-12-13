package org.hl7.fhir.utilities.regex;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.hl7.fhir.utilities.i18n.I18nConstants;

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
 *   <li>{@link Kind#MALICIOUS}: a pattern that can backtrack catastrophically (ReDoS): something repeated that
 *   can match the same text in more than one way, so that an engine that backtracks tries every combination
 *   of them before it gives up: a repeated group that contains a repeated item and nothing that separates one
 *   repetition from the next (<code>(a+)+</code>, <code>(\w+\s?)*</code>, <code>(aa?)+</code>), or a repeated
 *   group whose alternatives can match the same text between them (<code>(a|aa)+</code>, <code>(\w|\d)*</code>,
 *   <code>(a|b|ab)+</code>). Engines that guard against ReDoS - timeouts, linear engines, security scanners -
 *   treat these as malicious content. So is a regex that is too long ({@link #MAX_LENGTH}), too deeply nested
 *   ({@link #MAX_DEPTH}) or too complex to be worth analysing: it's reported as malicious without being
 *   analysed</li>
 * </ul>
 *
 * <p>How the ReDoS check works: the regex is turned into its position automaton (one state for each character
 * or class in it), and the check looks for a state that some text can leave and come back to along two
 * different paths - the definition of exponential ambiguity. Two cases are found directly: a state that follows
 * another for two different reasons (<code>(a+)+</code>: the inner and the outer repeat), and two paths that
 * part and meet again (found in the product of the automaton with itself). So it doesn't matter how the regex
 * is written - extra parentheses, the kind of group, where a separator is - only what it can match.</p>
 *
 * <p>It is still an approximation, in these ways:</p>
 * <ul>
 *   <li>counted repeats: up to {@link #MAX_EXACT_REPEAT} are followed exactly. Above that, a fixed count of
 *   something with a fixed width (<code>[0-9a-f]{8}</code>) is still a fixed width, and anything else is taken
 *   as repeated without limit, so <code>(a+){5}</code> is malicious and <code>(a+){4}</code> is not</li>
 *   <li>a few ways to match the same text isn't reported, only a number of ways that grows without limit under
 *   a repeat: <code>a*a*</code> and <code>.*a.*</code> pass</li>
 *   <li>anchors, word boundaries, lookarounds and backreferences are taken to match anywhere; what's inside
 *   a lookaround is checked on its own</li>
 *   <li>possessive quantifiers and atomic groups don't backtrack once they're done, and aren't reported as
 *   malicious for being repeated (what's inside them is checked on its own)</li>
 *   <li>the escapes \d, \w and \s are read as Java reads them (ASCII), and . matches anything (single line
 *   mode, as FHIRPath requires); inline flags apply from where they are to the end of the regex</li>
 * </ul>
 *
 * <p>A regex that isn't a regex at all (an unclosed group, say) isn't analysed for ReDoS: no engine will run it.</p>
 */
public class RegexChecker {

  public enum Kind { PORTABILITY, MALICIOUS }

  /**
   * An issue with a regex. What it is about the regex, and which engines have a problem with it, are message ids
   * (I18nConstants.REGEX_FEATURE_* and REGEX_ENGINES_*), so that whoever reports it can say it in the user's language
   */
  public static class RegexIssue {
    private final Kind kind;
    private final String featureId;
    private final Object[] featureArgs;
    private final String enginesId;

    RegexIssue(Kind kind, String featureId, String enginesId, Object... featureArgs) {
      this.kind = kind;
      this.featureId = featureId;
      this.enginesId = enginesId;
      this.featureArgs = featureArgs;
    }

    public Kind getKind() {
      return kind;
    }

    /** the id of the message for what it is about the regex (it completes "The regex uses ...") */
    public String getFeatureId() {
      return featureId;
    }

    /** the parameters of that message */
    public Object[] getFeatureArgs() {
      return featureArgs.clone();
    }

    /** for a portability issue, the id of the message for the engines that have a problem with it; null for a malicious one */
    public String getEnginesId() {
      return enginesId;
    }

    @Override
    public String toString() {
      return kind + ": " + featureId + java.util.Arrays.toString(featureArgs) + (enginesId == null ? "" : " (" + enginesId + ")");
    }
  }

  /** a regex longer than this is reported as malicious, and not analysed */
  public static final int MAX_LENGTH = 1000;
  /** a regex with groups nested more deeply than this is reported as malicious, and not analysed */
  public static final int MAX_DEPTH = 20;
  /** a counted repeat of up to this many is followed exactly (see above) */
  public static final int MAX_EXACT_REPEAT = 4;

  /** the size of the automaton, and the work done on it, before a regex is reported as too complex to analyse */
  private static final int MAX_POSITIONS = 1000;
  private static final int MAX_WORK = 20000000;

  private static final int MAX_CODE_POINT = 0x10FFFF;

  /** the regex is over one of the limits on what is analysed; the issue is what to report */
  private static class NotAnalysedException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final transient RegexIssue issue;

    NotAnalysedException(String featureId, Object... args) {
      super(featureId);
      this.issue = new RegexIssue(Kind.MALICIOUS, featureId, null, args);
    }
  }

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
    if (regex.length() > MAX_LENGTH) {
      res.add(new RegexIssue(Kind.MALICIOUS, I18nConstants.REGEX_FEATURE_TOO_LONG, null, String.valueOf(MAX_LENGTH)));
      return res;
    }
    List<RegexIssue> portability = new ArrayList<>();
    checkPortability(regex, portability);
    try {
      Node root = new Parser(regex).parse();
      String malicious = new Analysis().findMalicious(root);
      res.addAll(portability);
      if (malicious != null) {
        res.add(new RegexIssue(Kind.MALICIOUS, malicious, null));
      }
    } catch (NotAnalysedException e) {
      // nothing else is said about a regex that's over the limits
      res.add(e.issue);
    } catch (IllegalArgumentException e) {
      // not a regex: no ReDoS analysis
      res.addAll(portability);
    }
    return res;
  }

  // --- portability ------------------------------------------------------------------------------

  /** adds the issue, unless it's already there (any backreference is the same issue as another) */
  private static void add(List<RegexIssue> res, String featureId, String enginesId, Object... args) {
    for (RegexIssue i : res) {
      if (i.featureId.equals(featureId) && (I18nConstants.REGEX_FEATURE_BACKREFERENCE.equals(featureId) || java.util.Arrays.equals(i.featureArgs, args))) {
        return;
      }
    }
    res.add(new RegexIssue(Kind.PORTABILITY, featureId, enginesId, args));
  }

  private static void checkPortability(String r, List<RegexIssue> res) {
    int i = 0;
    int classDepth = 0;
    boolean classIntersection = false; // an && seen in the class that is open
    boolean afterQuantifier = false;
    while (i < r.length()) {
      char c = r.charAt(i);
      boolean quantifier = false;
      if (c == '\\' && i + 1 < r.length()) {
        char n = r.charAt(i + 1);
        if (classDepth == 0 && n >= '1' && n <= '9') {
          add(res, I18nConstants.REGEX_FEATURE_BACKREFERENCE, I18nConstants.REGEX_ENGINES_RE2, String.valueOf(n));
        } else if (classDepth == 0 && n == 'k' && i + 2 < r.length() && r.charAt(i + 2) == '<') {
          add(res, I18nConstants.REGEX_FEATURE_NAMED_BACKREFERENCE, I18nConstants.REGEX_ENGINES_RE2);
        } else if (n == 'Q') {
          add(res, I18nConstants.REGEX_FEATURE_QUOTING, I18nConstants.REGEX_ENGINES_JS_PYTHON);
          int e = r.indexOf("\\E", i + 2);
          i = e < 0 ? r.length() : e + 2;
          afterQuantifier = false;
          continue;
        } else if (classDepth == 0 && (n == 'A' || n == 'Z' || n == 'z')) {
          add(res, I18nConstants.REGEX_FEATURE_ANCHOR, n == 'z' ? I18nConstants.REGEX_ENGINES_JS_PYTHON_BEFORE_314 : I18nConstants.REGEX_ENGINES_JS, String.valueOf(n));
        } else if (n == 'G' || n == 'R' || n == 'X' || n == 'h' || n == 'H' || n == 'K') {
          add(res, I18nConstants.REGEX_FEATURE_ESCAPE, I18nConstants.REGEX_ENGINES_NOT_JAVA_PCRE, String.valueOf(n));
        } else if ((n == 'p' || n == 'P') && i + 2 < r.length() && r.charAt(i + 2) == '{') {
          int e = r.indexOf('}', i + 3);
          String name = e < 0 ? "" : r.substring(i + 3, e);
          if (name.startsWith("java") || name.startsWith("In") || (name.startsWith("Is") && name.length() > 2)) {
            add(res, I18nConstants.REGEX_FEATURE_JAVA_CLASS, I18nConstants.REGEX_ENGINES_NOT_JAVA, String.valueOf(n), name);
          }
        }
        i += 2;
        afterQuantifier = false;
        continue;
      }
      if (classDepth > 0) {
        if (c == '[') {
          if (!classIntersection) {
            add(res, I18nConstants.REGEX_FEATURE_NESTED_CLASS, I18nConstants.REGEX_ENGINES_NOT_JAVA);
          }
          classDepth++;
        } else if (c == '&' && i + 1 < r.length() && r.charAt(i + 1) == '&') {
          add(res, I18nConstants.REGEX_FEATURE_CLASS_INTERSECTION, I18nConstants.REGEX_ENGINES_NOT_JAVA);
          classIntersection = true;
        } else if (c == ']') {
          classDepth--;
        }
        i++;
        continue;
      }
      if (c == '[') {
        classDepth = 1;
        classIntersection = false;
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
          add(res, I18nConstants.REGEX_FEATURE_LOOKAHEAD, I18nConstants.REGEX_ENGINES_RE2);
        } else if (rest.startsWith("<=") || rest.startsWith("<!")) {
          add(res, I18nConstants.REGEX_FEATURE_LOOKBEHIND, I18nConstants.REGEX_ENGINES_RE2_OLD_JS);
        } else if (rest.startsWith(">")) {
          add(res, I18nConstants.REGEX_FEATURE_ATOMIC_GROUP, I18nConstants.REGEX_ENGINES_JS_RE2_PYTHON_BEFORE_311);
        } else if (rest.startsWith("P<") || rest.startsWith("P=") || rest.startsWith("P>")) {
          add(res, I18nConstants.REGEX_FEATURE_PYTHON_NAMED_GROUP, I18nConstants.REGEX_ENGINES_JAVA_JS_NET);
        } else if (rest.startsWith("#")) {
          add(res, I18nConstants.REGEX_FEATURE_COMMENT_GROUP, I18nConstants.REGEX_ENGINES_JAVA_JS_RE2);
        } else if (isPCREGroup(rest)) {
          add(res, I18nConstants.REGEX_FEATURE_PCRE_GROUP, I18nConstants.REGEX_ENGINES_NOT_PCRE, String.valueOf(rest.charAt(0)));
        } else if (!rest.isEmpty() && (Character.isLetter(rest.charAt(0)) || rest.charAt(0) == '-') && !rest.startsWith("<")) {
          add(res, I18nConstants.REGEX_FEATURE_INLINE_FLAGS, I18nConstants.REGEX_ENGINES_JS_FLAGS);
        }
      } else if (c == '*' || c == '+' || c == '?') {
        if (afterQuantifier && c == '+') {
          add(res, I18nConstants.REGEX_FEATURE_POSSESSIVE, I18nConstants.REGEX_ENGINES_JS_RE2_PYTHON_BEFORE_311);
        }
        quantifier = !afterQuantifier;
      } else if (c == '}') {
        quantifier = i > 0 && isQuantifierEnd(r, i);
      }
      afterQuantifier = quantifier;
      i++;
    }
  }

  /**
   * whether what follows (? is one of PCRE's own groups: a named group in quotes, a branch reset, a conditional, or
   * a recursion or subroutine call
   */
  private static boolean isPCREGroup(String rest) {
    return rest.startsWith("'") || rest.startsWith("|") || rest.startsWith("(") || rest.startsWith("&") || rest.startsWith("R)")
      || (!rest.isEmpty() && isDigit(rest.charAt(0)));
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
      int x = 0;
      int y = 0;
      while (x < ranges.size() && y < o.ranges.size()) {
        int[] a = ranges.get(x);
        int[] b = o.ranges.get(y);
        if (a[0] <= b[1] && b[0] <= a[1]) {
          return true;
        }
        if (a[1] < b[1]) {
          x++;
        } else {
          y++;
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
    /** -1 for no limit */
    final int max;
    final boolean possessive;

    Repeat(Node item, int min, int max, boolean possessive) {
      this.item = item;
      this.min = min;
      this.max = max;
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
    private int depth;
    /** comments mode ((?x)): white space and # comments are ignored */
    private boolean extended;
    /** (?i) */
    private boolean caseInsensitive;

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
      skipIgnored();
      while (i < r.length() && r.charAt(i) != '|' && r.charAt(i) != ')') {
        Node atom = atom();
        skipIgnored();
        s.items.add(quantified(atom));
        skipIgnored();
      }
      return s;
    }

    /** in comments mode, the white space and comments before the next thing */
    private void skipIgnored() {
      while (extended && i < r.length()) {
        char c = r.charAt(i);
        if (Character.isWhitespace(c)) {
          i++;
        } else if (c == '#') {
          int e = r.indexOf('\n', i);
          i = e < 0 ? r.length() : e + 1;
        } else {
          return;
        }
      }
    }

    private Node quantified(Node atom) {
      if (i >= r.length()) {
        return atom;
      }
      char c = r.charAt(i);
      int min;
      int max;
      if (c == '*') {
        min = 0;
        max = -1;
        i++;
      } else if (c == '+') {
        min = 1;
        max = -1;
        i++;
      } else if (c == '?') {
        min = 0;
        max = 1;
        i++;
      } else if (c == '{') {
        int e = i + 1;
        while (e < r.length() && (isDigit(r.charAt(e)) || r.charAt(e) == ',')) {
          e++;
        }
        if (e >= r.length() || r.charAt(e) != '}' || !isQuantifierBody(r.substring(i + 1, e))) {
          return atom; // not a quantifier: the { is a literal, and comes next
        }
        String q = r.substring(i + 1, e);
        int comma = q.indexOf(',');
        min = count(comma < 0 ? q : q.substring(0, comma));
        max = comma < 0 ? min : comma == q.length() - 1 ? -1 : count(q.substring(comma + 1));
        if (max >= 0 && max < min) {
          throw new IllegalArgumentException("Bad counts at " + i);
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
      return new Repeat(atom, min, max, possessive);
    }

    /** the number in a counted quantifier (any very large number is as good as another) */
    private static int count(String digits) {
      return digits.length() > 6 ? 1000000 : Integer.parseInt(digits);
    }

    private Node atom() {
      Node n = readAtom();
      if (caseInsensitive && n instanceof Atom && !((Atom) n).zeroWidth) {
        return new Atom(bothCases(((Atom) n).set), false);
      }
      return n;
    }

    /** the set, with the other case of each of its (ASCII) letters */
    private static CharSet bothCases(CharSet set) {
      CharSet res = set;
      for (int[] range : set.ranges) {
        int lo = Math.max(range[0], 'A');
        int hi = Math.min(range[1], 'Z');
        if (lo <= hi) {
          res = res.union(CharSet.of(lo + 32, hi + 32));
        }
        lo = Math.max(range[0], 'a');
        hi = Math.min(range[1], 'z');
        if (lo <= hi) {
          res = res.union(CharSet.of(lo - 32, hi - 32));
        }
      }
      return res;
    }

    private Node readAtom() {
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
      if (depth >= MAX_DEPTH) {
        throw new NotAnalysedException(I18nConstants.REGEX_FEATURE_TOO_DEEP, String.valueOf(MAX_DEPTH));
      }
      depth++;
      try {
        return readGroup();
      } finally {
        depth--;
      }
    }

    private Node readGroup() {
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
        } else if (r.startsWith(":", i) || r.startsWith("|", i)) {
          i++; // (PCRE's branch reset only changes how the groups are numbered)
        } else if (r.startsWith("#", i)) {
          int e = r.indexOf(')', i);
          if (e < 0) {
            throw new IllegalArgumentException("Unterminated comment");
          }
          i = e + 1;
          return new Atom(CharSet.none(), true);
        } else if (r.startsWith("<", i) || r.startsWith("P<", i) || r.startsWith("'", i)) {
          int e = r.indexOf(r.charAt(i) == '\'' ? '\'' : '>', i + 1);
          if (e < 0) {
            throw new IllegalArgumentException("Unterminated group name");
          }
          i = e + 1;
        } else {
          // flags: (?i) or (?i:...)
          boolean on = true;
          while (i < r.length() && (Character.isLetter(r.charAt(i)) || r.charAt(i) == '-')) {
            char f = r.charAt(i);
            if (f == '-') {
              on = false;
            } else if (f == 'x') {
              extended = on;
            } else if (f == 'i') {
              caseInsensitive = on;
            }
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
      case 'h':
        return new Atom(horizontalSpace(), false);
      case 'H':
        return new Atom(horizontalSpace().complement(), false);
      case 'v':
      case 'R': // (a line break; \r\n is one too, but as a set of characters it's the same)
        return new Atom(verticalSpace(), false);
      case 'V':
        return new Atom(verticalSpace().complement(), false);
      case 'X':
        return new Atom(CharSet.any(), false);
      case 'N':
        if (i < r.length() && r.charAt(i) == '{') {
          int e = r.indexOf('}', i);
          i = e < 0 ? r.length() : e + 1;
        }
        return new Atom(CharSet.any(), false); // a named character: could be any
      case 'c':
        if (i >= r.length()) {
          throw new IllegalArgumentException("Bad \\c");
        }
        return literal(r.charAt(i++) ^ 64);
      case '0': {
        int v = 0;
        int n = 0;
        while (n < 3 && i < r.length() && r.charAt(i) >= '0' && r.charAt(i) <= '7') {
          v = v * 8 + (r.charAt(i++) - '0');
          n++;
        }
        return literal(v);
      }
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

    private static CharSet horizontalSpace() {
      return CharSet.of('\t', '\t').union(CharSet.of(' ', ' ')).union(CharSet.of(0xA0, 0xA0)).union(CharSet.of(0x1680, 0x1680))
        .union(CharSet.of(0x180E, 0x180E)).union(CharSet.of(0x2000, 0x200A)).union(CharSet.of(0x202F, 0x202F))
        .union(CharSet.of(0x205F, 0x205F)).union(CharSet.of(0x3000, 0x3000));
    }

    private static CharSet verticalSpace() {
      return CharSet.of('\n', '\r').union(CharSet.of(0x85, 0x85)).union(CharSet.of(0x2028, 0x2029));
    }
  }

  // --- the ReDoS analysis -----------------------------------------------------------------------

  /** part of an automaton: the positions it can start and end with, and whether it can match nothing */
  private static class Fragment {
    final List<Integer> first = new ArrayList<>();
    final List<Integer> last = new ArrayList<>();
    boolean nullable = true;
  }

  /**
   * The position automaton of a regex: a state for each character or class in it (a position), and for each
   * position the ones that can come next. A position that can come next for two different reasons is noted
   */
  private static class Automaton {
    final List<CharSet> sets = new ArrayList<>();
    final List<BitSet> follow = new ArrayList<>();
    boolean followsTwice;

    int size() {
      return sets.size();
    }
  }

  private static class Analysis {
    private int work;
    /** lookaround and atomic group bodies, which are analysed on their own */
    private final List<Node> queue = new ArrayList<>();
    private final Set<Node> queued = Collections.newSetFromMap(new IdentityHashMap<>());

    /** the id of the message that describes the first catastrophic backtracking found, or null */
    String findMalicious(Node root) {
      enqueue(root);
      for (int k = 0; k < queue.size(); k++) {
        Automaton a = new Automaton();
        build(queue.get(k), a);
        if (a.followsTwice) {
          return I18nConstants.REGEX_FEATURE_NESTED_QUANTIFIERS;
        }
        if (hasAmbiguousLoop(a)) {
          // how it's described: by what the regex looks like
          return hasNestedRepeat(queue.get(k)) ? I18nConstants.REGEX_FEATURE_NESTED_QUANTIFIERS : I18nConstants.REGEX_FEATURE_OVERLAPPING_ALTERNATIVES;
        }
      }
      return null;
    }

    private void enqueue(Node n) {
      if (queued.add(n)) {
        queue.add(n);
      }
    }

    private void work() {
      if (++work > MAX_WORK) {
        throw new NotAnalysedException(I18nConstants.REGEX_FEATURE_TOO_COMPLEX);
      }
    }

    // --- building the automaton

    private Fragment build(Node n, Automaton a) {
      work();
      if (n instanceof Atom) {
        Atom atom = (Atom) n;
        return atom.zeroWidth ? new Fragment() : position(a, atom.set, false);
      } else if (n instanceof Sequence) {
        Fragment f = new Fragment();
        for (Node item : ((Sequence) n).items) {
          f = concat(a, f, build(item, a));
        }
        return f;
      } else if (n instanceof Alternation) {
        Fragment f = null;
        for (Sequence alt : ((Alternation) n).alternatives) {
          Fragment g = build(alt, a);
          if (f == null) {
            f = g;
          } else {
            f.first.addAll(g.first);
            f.last.addAll(g.last);
            f.nullable = f.nullable || g.nullable;
          }
        }
        return f;
      } else if (n instanceof Group) {
        Group g = (Group) n;
        if (g.zeroWidth) {
          enqueue(g.body);
          return new Fragment();
        }
        if (g.atomic && hasRepeat(g.body)) {
          enqueue(g.body);
          return position(a, g.body.chars(), g.body.nullable());
        }
        return build(g.body, a);
      } else {
        return repeat((Repeat) n, a);
      }
    }

    /**
     * a single position. For an atomic group or a possessive repeat, it stands for all of it: once it has matched, there's
     * only the one way it did
     */
    private Fragment position(Automaton a, CharSet set, boolean nullable) {
      Fragment f = new Fragment();
      f.nullable = nullable;
      if (set.isEmpty() && nullable) {
        return f; // it can only match nothing
      }
      if (a.size() >= MAX_POSITIONS) {
        throw new NotAnalysedException(I18nConstants.REGEX_FEATURE_TOO_COMPLEX);
      }
      // (an empty set that isn't nullable matches nothing at all: a position nothing can ever reach)
      a.sets.add(set);
      a.follow.add(new BitSet());
      f.first.add(a.size() - 1);
      f.last.add(a.size() - 1);
      return f;
    }

    private Fragment concat(Automaton a, Fragment x, Fragment y) {
      link(a, x.last, y.first);
      Fragment f = new Fragment();
      f.first.addAll(x.first);
      if (x.nullable) {
        f.first.addAll(y.first);
      }
      f.last.addAll(y.last);
      if (y.nullable) {
        f.last.addAll(x.last);
      }
      f.nullable = x.nullable && y.nullable;
      return f;
    }

    /** each of the next positions can follow each of the last ones */
    private void link(Automaton a, List<Integer> last, List<Integer> next) {
      for (int l : last) {
        BitSet follow = a.follow.get(l);
        for (int n : next) {
          work();
          if (!follow.get(n)) {
            follow.set(n);
          } else if (!a.sets.get(n).isEmpty()) {
            // it already could, for another reason: the same text can be matched both ways, and (since following it
            // twice takes a repeat around both) again each time round
            a.followsTwice = true;
          }
        }
      }
    }

    private Fragment repeat(Repeat rp, Automaton a) {
      if (rp.possessive) {
        enqueue(rp.item);
        return position(a, rp.item.chars(), rp.nullable());
      }
      if (rp.max == 0) {
        return new Fragment();
      }
      Fragment f = new Fragment();
      if (rp.max > 0 && rp.max <= MAX_EXACT_REPEAT) {
        // exactly: min of them, then the rest optional, each only if the one before is there
        Fragment optional = new Fragment();
        for (int k = rp.min; k < rp.max; k++) {
          optional = concat(a, build(rp.item, a), optional);
          optional.nullable = true;
        }
        for (int k = 0; k < rp.min; k++) {
          f = concat(a, f, build(rp.item, a));
        }
        return concat(a, f, optional);
      }
      if (rp.max == rp.min && width(rp.item) >= 0) {
        // a fixed number of things of a fixed width: as good as a few of them
        for (int k = 0; k < MAX_EXACT_REPEAT; k++) {
          f = concat(a, f, build(rp.item, a));
        }
        return f;
      }
      // no limit, or too many to follow: any number of them, after the first few
      for (int k = 1; k < Math.min(rp.min, MAX_EXACT_REPEAT); k++) {
        f = concat(a, f, build(rp.item, a));
      }
      Fragment loop = build(rp.item, a);
      link(a, loop.last, loop.first);
      loop.nullable = loop.nullable || rp.min == 0;
      return concat(a, f, loop);
    }

    private static boolean hasRepeat(Node n) {
      if (n instanceof Repeat) {
        return true;
      } else if (n instanceof Group) {
        return hasRepeat(((Group) n).body);
      } else if (n instanceof Alternation) {
        for (Sequence s : ((Alternation) n).alternatives) {
          if (hasRepeat(s)) {
            return true;
          }
        }
      } else if (n instanceof Sequence) {
        for (Node c : ((Sequence) n).items) {
          if (hasRepeat(c)) {
            return true;
          }
        }
      }
      return false;
    }

    /** whether there's something repeated that has something repeated inside it */
    private static boolean hasNestedRepeat(Node n) {
      if (n instanceof Repeat) {
        return hasRepeat(((Repeat) n).item);
      } else if (n instanceof Group) {
        return hasNestedRepeat(((Group) n).body);
      } else if (n instanceof Alternation) {
        for (Sequence s : ((Alternation) n).alternatives) {
          if (hasNestedRepeat(s)) {
            return true;
          }
        }
      } else if (n instanceof Sequence) {
        for (Node c : ((Sequence) n).items) {
          if (hasNestedRepeat(c)) {
            return true;
          }
        }
      }
      return false;
    }

    /** the number of characters it always matches, or -1 if that varies */
    private static int width(Node n) {
      if (n instanceof Atom) {
        return ((Atom) n).zeroWidth ? 0 : 1;
      } else if (n instanceof Group) {
        return ((Group) n).zeroWidth ? 0 : width(((Group) n).body);
      } else if (n instanceof Repeat) {
        Repeat rp = (Repeat) n;
        int w = width(rp.item);
        return w == 0 ? 0 : w < 0 || rp.max != rp.min ? -1 : w * rp.min;
      } else if (n instanceof Alternation) {
        int res = -2;
        for (Sequence s : ((Alternation) n).alternatives) {
          int w = width(s);
          if (w < 0 || (res != -2 && res != w)) {
            return -1;
          }
          res = w;
        }
        return res;
      } else {
        int res = 0;
        for (Node c : ((Sequence) n).items) {
          int w = width(c);
          if (w < 0) {
            return -1;
          }
          res += w;
        }
        return res;
      }
    }

    // --- looking for two paths that part and meet again

    /**
     * Whether some text can take the automaton from a position back to that position along two different paths.
     * A pair of positions is two paths that have read the same text; a pair can move to another pair when there is
     * a character both of the next positions accept. So this is true when a pair of the same position can reach a
     * pair of two different positions and get back: when they are in the same strongly connected component of the
     * graph of the pairs (Tarjan's algorithm, without recursion)
     */
    private boolean hasAmbiguousLoop(Automaton a) {
      int n = a.size();
      if (n < 2) {
        return false;
      }
      int[][] follow = new int[n][];
      for (int p = 0; p < n; p++) {
        follow[p] = a.follow.get(p).stream().toArray();
      }
      byte[] overlap = new byte[n * n]; // 0: not worked out, 1: the two positions share a character, 2: they don't
      int[] index = new int[n * n]; // 0: not visited
      int[] low = new int[n * n];
      BitSet onStack = new BitSet(n * n);
      IntStack stack = new IntStack();
      IntStack path = new IntStack(); // the pairs being visited, and for each where it has got to in its followers
      int counter = 0;
      for (int root = 0; root < n; root++) {
        if (index[root * n + root] != 0 || a.sets.get(root).isEmpty()) {
          continue;
        }
        int start = root * n + root;
        index[start] = ++counter;
        low[start] = counter;
        stack.push(start);
        onStack.set(start);
        path.push(start);
        path.push(0);
        while (!path.isEmpty()) {
          int k = path.pop();
          int v = path.peek();
          int[] fp = follow[v / n];
          int[] fq = follow[v % n];
          int next = -1;
          while (next < 0 && k < fp.length * fq.length) {
            work();
            int p = fp[k / fq.length];
            int q = fq[k % fq.length];
            k++;
            if (overlap[p * n + q] == 0) {
              overlap[p * n + q] = (byte) (a.sets.get(p).intersects(a.sets.get(q)) ? 1 : 2);
            }
            if (overlap[p * n + q] == 1) {
              int w = p * n + q;
              if (index[w] == 0) {
                next = w;
              } else if (onStack.get(w)) {
                low[v] = Math.min(low[v], index[w]);
              }
            }
          }
          if (next >= 0) {
            path.push(k);
            index[next] = ++counter;
            low[next] = counter;
            stack.push(next);
            onStack.set(next);
            path.push(next);
            path.push(0);
            continue;
          }
          // done with v
          path.pop();
          if (low[v] == index[v]) {
            boolean same = false;
            boolean different = false;
            int w;
            do {
              w = stack.pop();
              onStack.clear(w);
              same = same || w / n == w % n;
              different = different || w / n != w % n;
            } while (w != v);
            if (same && different) {
              return true;
            }
          }
          if (!path.isEmpty()) {
            int parent = path.get(path.size() - 2);
            low[parent] = Math.min(low[parent], low[v]);
          }
        }
      }
      return false;
    }
  }

  private static class IntStack {
    private int[] items = new int[64];
    private int size;

    void push(int v) {
      if (size == items.length) {
        int[] bigger = new int[size * 2];
        System.arraycopy(items, 0, bigger, 0, size);
        items = bigger;
      }
      items[size++] = v;
    }

    int pop() {
      return items[--size];
    }

    int peek() {
      return items[size - 1];
    }

    int get(int i) {
      return items[i];
    }

    int size() {
      return size;
    }

    boolean isEmpty() {
      return size == 0;
    }
  }
}
