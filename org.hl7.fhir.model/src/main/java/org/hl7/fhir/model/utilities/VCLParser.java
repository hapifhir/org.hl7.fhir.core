package org.hl7.fhir.model.utilities;

import java.io.IOException;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetFilterComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetComposeComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * ValueSet Compose Language (VCL) parser: https://build.fhir.org/ig/FHIR/ig-guidance/en/vcl.html
 *
 * An expression is parsed by the grammar into a tree, and the tree is then written as a
 * ValueSet.compose. Kept in step with the other copy of this class (org.hl7.fhir.r5 and
 * org.hl7.fhir.model) and with FHIRsmith's vcl/vcl-parser.js; all are tested by the shared cases in
 * fhir-test-cases vcl/vcl-tests.json, whose readme sets out these rules.
 *
 * Parsing follows the grammar, with the lexer taking the longest match (so A-B is one code), and
 * these differences:
 * - a URI doesn't contain ';', ',', '^', '{' or '}' (the grammar's character set has ';', '^', '{' and '}', so that
 *   ^http://a/vs1;^http://a/vs2 would be one URI, and {p^http://x/vs} would take the '}' that closes the list)
 * - a version (uri|version) ends at '|', '(', ')', '{', '}', ';', ',' or white space (the grammar's only at '|',
 *   '(' and ')')
 * Newlines are not allowed (white space is spaces and tabs), and a quoted value escapes only " and \.
 *
 * Meaning, and the compose it gives:
 * - a (system) scope applies to the sub-expression after it, and carries into brackets inside it,
 *   unless they have a scope of their own
 * - ';' is a union: each part its own include (parts that are only codes, in the same system and
 *   version, are one include)
 * - ',' is an intersection: one include, with the parts' system, codes (intersected), filters and
 *   value sets
 * - '-' at the top is compose.exclude
 * - anything an include can't hold is an include of the implicit value set for that sub-expression
 *   (include.valueSet: http://fhir.org/VCL?v1={the sub-expression, with its system, percent-encoded})
 * - (system)* is all of the system: an include with just the system
 */
public class VCLParser {

  private IModelContext context;

  public VCLParser(IModelContext context) {
    this.context = context;
  }

  public static class VCLParseException extends Exception {
    public VCLParseException(String message) {
      super(message);
    }

    public VCLParseException(String message, int position) {
      super(position >= 0 ? message + " at position " + position : message);
    }
  }

  public static final String VCL_URI = "http://fhir.org/VCL?v1=";
  // the R6 filter operator "of", pre-adopted in R5 as an extension on op (= is the R5 code)
  public static final String OF_EXTENSION = "http://hl7.org/fhir/6.0/StructureDefinition/extension-ValueSet.compose.include.filter.op";
  // how deep brackets may nest: the parser recurses once per bracket
  public static final int MAX_NESTING_DEPTH = 100;

  private enum TokenType {
    DASH, OPEN, CLOSE, LCRLY, RCRLY, SEMI, COMMA, DOT, STAR,
    EQ, IS_A, IS_NOT_A, DESC_OF, REGEX, IN, NOT_IN,
    GENERALIZES, CHILD_OF, DESC_LEAF, EXISTS,
    URI, SCODE, QUOTED_VALUE, EOF;

    boolean isOperator() {
      return operator() != null;
    }

    FilterOperator operator() {
      switch (this) {
        case EQ: return FilterOperator.EQUAL;
        case IS_A: return FilterOperator.ISA;
        case IS_NOT_A: return FilterOperator.ISNOTA;
        case DESC_OF: return FilterOperator.DESCENDENTOF;
        case REGEX: return FilterOperator.REGEX;
        case IN: return FilterOperator.IN;
        case NOT_IN: return FilterOperator.NOTIN;
        case GENERALIZES: return FilterOperator.GENERALIZES;
        case CHILD_OF: return FilterOperator.CHILDOF;
        case DESC_LEAF: return FilterOperator.DESCENDENTLEAF;
        case EXISTS: return FilterOperator.EXISTS;
        default: return null;
      }
    }
  }

  private static String symbol(FilterOperator op) {
    switch (op) {
      case EQUAL: return "=";
      case ISA: return "<<";
      case ISNOTA: return "~<<";
      case DESCENDENTOF: return "<";
      case REGEX: return "/";
      case IN: return "^";
      case NOTIN: return "~^";
      case GENERALIZES: return ">>";
      case CHILDOF: return "<!";
      case DESCENDENTLEAF: return "!!<";
      case EXISTS: return "?";
      default: return op.toCode();
    }
  }

  private static class Token {
    final TokenType type;
    final String value;
    final int position;

    Token(TokenType type, String value, int position) {
      this.type = type;
      this.value = value;
      this.position = position;
    }

    @Override
    public String toString() {
      return type + "(" + value + ")";
    }
  }

  // ---- the lexer ---------------------------------------------------------------------------------

  private static class Lexer {
    private final String input;
    private int pos = 0;

    Lexer(String input) {
      this.input = input;
    }

    private char at(int p) {
      return p < input.length() ? input.charAt(p) : '\0';
    }

    private static boolean isScodeStart(char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static boolean isScodeChar(char c) {
      return isScodeStart(c) || c == '-' || c == '_';
    }

    private static boolean isSchemeChar(char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    // the grammar's URI characters, but ';', ',', '^', '{' and '}'
    private static boolean isUriChar(char c) {
      return isScodeStart(c) || "?=:&_%+-.@#$!/".indexOf(c) >= 0;
    }

    // a version runs to '|', '(', ')', '{', '}', ';', ',' or white space
    private static boolean isVersionChar(char c) {
      return "|(){};,".indexOf(c) < 0 && !Character.isWhitespace(c);
    }

    private boolean atUri() {
      int p = pos;
      while (p < input.length() && isSchemeChar(input.charAt(p))) {
        p++;
      }
      return p > pos && at(p) == ':';
    }

    private Token readUri(int start) throws VCLParseException {
      while (pos < input.length() && isSchemeChar(input.charAt(pos))) {
        pos++;
      }
      pos++; // ':'
      int restStart = pos;
      while (pos < input.length() && isUriChar(input.charAt(pos))) {
        pos++;
      }
      if (pos == restStart) {
        throw new VCLParseException("A URI needs something after the scheme", start);
      }
      if (at(pos) == '|') {
        pos++;
        while (pos < input.length() && isVersionChar(input.charAt(pos))) {
          pos++;
        }
      }
      return new Token(TokenType.URI, input.substring(start, pos), start);
    }

    private Token readQuotedValue(int start) throws VCLParseException {
      StringBuilder value = new StringBuilder();
      pos++; // the opening quote
      while (pos < input.length()) {
        char ch = input.charAt(pos);
        if (ch == '"') {
          pos++;
          return new Token(TokenType.QUOTED_VALUE, value.toString(), start);
        } else if (ch == '\\') {
          char escaped = at(pos + 1);
          if (escaped != '"' && escaped != '\\') {
            throw new VCLParseException("Only \\\" and \\\\ can be escaped in a quoted value", pos);
          }
          value.append(escaped);
          pos += 2;
        } else if (ch == '\n' || ch == '\r') {
          throw new VCLParseException("A quoted value can't contain a newline", pos);
        } else {
          value.append(ch);
          pos++;
        }
      }
      throw new VCLParseException("Unterminated quoted string", start);
    }

    private void add(List<Token> tokens, TokenType type, String value, int start) {
      tokens.add(new Token(type, value, start));
      pos += value.length();
    }

    List<Token> tokenize() throws VCLParseException {
      List<Token> tokens = new ArrayList<>();
      while (pos < input.length()) {
        char ch = input.charAt(pos);
        if (ch == ' ' || ch == '\t') {
          pos++;
          continue;
        }
        int start = pos;
        switch (ch) {
          case '\n':
          case '\r':
            throw new VCLParseException("Newlines are not allowed in VCL", start);
          case '-': add(tokens, TokenType.DASH, "-", start); break;
          case '(': add(tokens, TokenType.OPEN, "(", start); break;
          case ')': add(tokens, TokenType.CLOSE, ")", start); break;
          case '{': add(tokens, TokenType.LCRLY, "{", start); break;
          case '}': add(tokens, TokenType.RCRLY, "}", start); break;
          case ';': add(tokens, TokenType.SEMI, ";", start); break;
          case ',': add(tokens, TokenType.COMMA, ",", start); break;
          case '.': add(tokens, TokenType.DOT, ".", start); break;
          case '*': add(tokens, TokenType.STAR, "*", start); break;
          case '=': add(tokens, TokenType.EQ, "=", start); break;
          case '/': add(tokens, TokenType.REGEX, "/", start); break;
          case '^': add(tokens, TokenType.IN, "^", start); break;
          case '?': add(tokens, TokenType.EXISTS, "?", start); break;
          case '"': tokens.add(readQuotedValue(start)); break;
          default:
            if (ch == '>' && at(pos + 1) == '>') {
              add(tokens, TokenType.GENERALIZES, ">>", start);
            } else if (ch == '<' && at(pos + 1) == '<') {
              add(tokens, TokenType.IS_A, "<<", start);
            } else if (ch == '<' && at(pos + 1) == '!') {
              add(tokens, TokenType.CHILD_OF, "<!", start);
            } else if (ch == '<') {
              add(tokens, TokenType.DESC_OF, "<", start);
            } else if (ch == '~' && at(pos + 1) == '<' && at(pos + 2) == '<') {
              add(tokens, TokenType.IS_NOT_A, "~<<", start);
            } else if (ch == '~' && at(pos + 1) == '^') {
              add(tokens, TokenType.NOT_IN, "~^", start);
            } else if (ch == '!' && at(pos + 1) == '!' && at(pos + 2) == '<') {
              add(tokens, TokenType.DESC_LEAF, "!!<", start);
            } else if (atUri()) {
              tokens.add(readUri(start));
            } else if (isScodeStart(ch)) {
              while (pos < input.length() && isScodeChar(input.charAt(pos))) {
                pos++;
              }
              tokens.add(new Token(TokenType.SCODE, input.substring(start, pos), start));
            } else {
              throw new VCLParseException("Unexpected character: " + ch, start);
            }
        }
      }
      tokens.add(new Token(TokenType.EOF, "", pos));
      return tokens;
    }
  }

  // ---- the tree ------------------------------------------------------------------------------------

  private static abstract class Node {
    // the canonical VCL of the node, and its percent-encoded form, once rendered (see render)
    String vcl;
    String vclEncoded;
    // whether the node has a code or filter with no system (see systemless), once worked out
    Boolean systemless;
  }

  /** ; (and = false) or , (and = true) */
  private static class Junction extends Node {
    final boolean and;
    final List<Node> parts = new ArrayList<>();

    Junction(boolean and) {
      this.and = and;
    }
  }

  private static class Minus extends Node {
    final Node a;
    final Node b;

    Minus(Node a, Node b) {
      this.a = a;
      this.b = b;
    }
  }

  private static class Scope extends Node {
    final String system;
    final String version;
    final Node e;

    Scope(String[] sv, Node e) {
      this.system = sv[0];
      this.version = sv[1];
      this.e = e;
    }
  }

  private static class Star extends Node {
  }

  private static class Code extends Node {
    final String code;

    Code(String code) {
      this.code = code;
    }
  }

  private static class Vs extends Node {
    final String uri;

    Vs(String uri) {
      this.uri = uri;
    }
  }

  /** a filter's value, or the source of an "of": one of these is set */
  private static class Value {
    String code;
    String str;
    List<String> codes;
    String uri;
    List<Node> filters;
    boolean star;
  }

  private static class Filter extends Node {
    final String property;
    final FilterOperator op;
    final Value value;

    Filter(String property, FilterOperator op, Value value) {
      this.property = property;
      this.op = op;
      this.value = value;
    }
  }

  private static class Of extends Node {
    final Value source;
    final String property;

    Of(Value source, String property) {
      this.source = source;
      this.property = property;
    }
  }

  // ---- the parser: the grammar ----------------------------------------------------------------------

  private static class Parser {
    private final List<Token> tokens;
    private int pos = 0;
    private int depth = 0;

    Parser(List<Token> tokens) {
      this.tokens = tokens;
    }

    private Token current() {
      return pos < tokens.size() ? tokens.get(pos) : new Token(TokenType.EOF, "", -1);
    }

    private Token peek(int offset) {
      return pos + offset < tokens.size() ? tokens.get(pos + offset) : new Token(TokenType.EOF, "", -1);
    }

    private Token consume(TokenType expected) throws VCLParseException {
      Token t = current();
      if (t.type != expected) {
        throw new VCLParseException("Expected " + expected + " but got " + t.type, t.position);
      }
      pos++;
      return t;
    }

    Node parse() throws VCLParseException {
      Node tree = parseExpr();
      if (current().type != TokenType.EOF) {
        throw new VCLParseException("Expected EOF but got " + current().type, current().position);
      }
      return tree;
    }

    // expr : subExpr (conjunction | disjunction | exclusion)?
    private Node parseExpr() throws VCLParseException {
      Node first = parseSubExpr();
      TokenType type = current().type;
      if (type == TokenType.COMMA || type == TokenType.SEMI) {
        Junction j = new Junction(type == TokenType.COMMA);
        j.parts.add(first);
        while (current().type == type) {
          consume(type);
          j.parts.add(parseSubExpr());
        }
        TokenType other = type == TokenType.COMMA ? TokenType.SEMI : TokenType.COMMA;
        if (current().type == other || current().type == TokenType.DASH) {
          throw new VCLParseException("Use brackets to mix ',', ';' and '-'", current().position);
        }
        return j;
      } else if (type == TokenType.DASH) {
        consume(TokenType.DASH);
        Node b = parseSubExpr();
        if (current().type == TokenType.COMMA || current().type == TokenType.SEMI || current().type == TokenType.DASH) {
          throw new VCLParseException("Use brackets to mix ',', ';' and '-'", current().position);
        }
        return new Minus(first, b);
      }
      return first;
    }

    private boolean isSystemUri() {
      return current().type == TokenType.OPEN && peek(1).type == TokenType.URI && peek(2).type == TokenType.CLOSE;
    }

    // subExpr : systemUri? (simpleExpr | OPEN expr CLOSE)
    private Node parseSubExpr() throws VCLParseException {
      String[] scope = null;
      if (isSystemUri()) {
        consume(TokenType.OPEN);
        scope = splitSystemUri(consume(TokenType.URI).value);
        consume(TokenType.CLOSE);
      }
      Node e;
      if (current().type == TokenType.OPEN) {
        Token open = consume(TokenType.OPEN);
        if (++depth > MAX_NESTING_DEPTH) {
          throw new VCLParseException("The expression nests more than " + MAX_NESTING_DEPTH + " levels deep", open.position);
        }
        e = parseExpr();
        consume(TokenType.CLOSE);
        depth--;
      } else {
        e = parseSimpleExpr();
      }
      return scope != null ? new Scope(scope, e) : e;
    }

    // simpleExpr : STAR | code | filter | includeVs
    private Node parseSimpleExpr() throws VCLParseException {
      Token tok = current();
      switch (tok.type) {
        case STAR: {
          consume(TokenType.STAR);
          if (current().type == TokenType.DOT) {
            Value v = new Value();
            v.star = true;
            return parseOfRest(v);
          }
          return new Star();
        }
        case IN:
          return parseIncludeVs();
        case SCODE:
        case QUOTED_VALUE: {
          String code = parseCode();
          if (current().type.isOperator()) {
            return parseFilterRest(code);
          } else if (current().type == TokenType.DOT) {
            Value v = new Value();
            v.code = code;
            return parseOfRest(v);
          }
          return new Code(code);
        }
        case URI: {
          Value v = new Value();
          v.uri = consume(TokenType.URI).value;
          if (current().type != TokenType.DOT) {
            throw new VCLParseException("A URI here must be followed by '.' and a property", current().position);
          }
          return parseOfRest(v);
        }
        case LCRLY: {
          Value v = parseCodeOrFilterList();
          if (current().type != TokenType.DOT) {
            throw new VCLParseException("A list here must be followed by '.' and a property", current().position);
          }
          return parseOfRest(v);
        }
        default:
          throw new VCLParseException("Expected a code, a filter, '*', '^' or '('", tok.position);
      }
    }

    // includeVs : IN (URI | systemUri)
    private Node parseIncludeVs() throws VCLParseException {
      consume(TokenType.IN);
      if (current().type == TokenType.URI) {
        return new Vs(consume(TokenType.URI).value);
      } else if (isSystemUri()) {
        consume(TokenType.OPEN);
        String uri = consume(TokenType.URI).value;
        consume(TokenType.CLOSE);
        return new Vs(uri);
      }
      throw new VCLParseException("Expected a URI after '^'", current().position);
    }

    // filter: property op value
    private Node parseFilterRest(String property) throws VCLParseException {
      Token opTok = current();
      pos++;
      Value value = new Value();
      switch (opTok.type) {
        case REGEX:
          if (current().type != TokenType.QUOTED_VALUE) {
            throw new VCLParseException("A regex must be a quoted value", current().position);
          }
          if (current().value.isEmpty()) {
            // as for a quoted code or value (parseCode): the filter would have no value
            throw new VCLParseException("A regex can't be empty", current().position);
          }
          value.str = consume(TokenType.QUOTED_VALUE).value;
          break;
        case IN:
        case NOT_IN:
          if (current().type == TokenType.URI) {
            value.uri = consume(TokenType.URI).value;
          } else if (current().type == TokenType.LCRLY) {
            value = parseCodeOrFilterList();
          } else {
            throw new VCLParseException("Expected a list of codes or filters, or a URI", current().position);
          }
          break;
        case EXISTS: {
          int p = current().position;
          String code = parseCode();
          if (!"true".equals(code) && !"false".equals(code)) {
            throw new VCLParseException("'?' takes true or false", p);
          }
          value.code = code;
          break;
        }
        default:
          value.code = parseCode();
      }
      return new Filter(property, opTok.type.operator(), value);
    }

    // (code | codeList | STAR | URI | filterList) DOT property
    private Node parseOfRest(Value source) throws VCLParseException {
      consume(TokenType.DOT);
      return new Of(source, parseCode());
    }

    // codeList : { code (, code)+ }   filterList : { filter (, filter)* }
    private Value parseCodeOrFilterList() throws VCLParseException {
      Token open = consume(TokenType.LCRLY);
      TokenType t1 = current().type;
      TokenType t2 = peek(1).type;
      boolean isFilter = t1 == TokenType.LCRLY || t1 == TokenType.STAR || t1 == TokenType.URI
          || ((t1 == TokenType.SCODE || t1 == TokenType.QUOTED_VALUE) && (t2.isOperator() || t2 == TokenType.DOT));
      Value v = new Value();
      if (isFilter) {
        if (++depth > MAX_NESTING_DEPTH) {
          throw new VCLParseException("The expression nests more than " + MAX_NESTING_DEPTH + " levels deep", open.position);
        }
        v.filters = new ArrayList<>();
        v.filters.add(parseListFilter());
        while (current().type == TokenType.COMMA) {
          consume(TokenType.COMMA);
          v.filters.add(parseListFilter());
        }
        consume(TokenType.RCRLY);
        depth--;
        return v;
      }
      v.codes = new ArrayList<>();
      v.codes.add(parseCode());
      while (current().type == TokenType.COMMA) {
        consume(TokenType.COMMA);
        v.codes.add(parseCode());
      }
      if (v.codes.size() < 2) {
        throw new VCLParseException("A list of codes has at least two", open.position);
      }
      consume(TokenType.RCRLY);
      return v;
    }

    private Node parseListFilter() throws VCLParseException {
      Node e = parseSimpleExpr();
      if (!(e instanceof Filter) && !(e instanceof Of)) {
        throw new VCLParseException("Expected a filter", current().position);
      }
      return e;
    }

    private String parseCode() throws VCLParseException {
      Token tok = current();
      if (tok.type == TokenType.QUOTED_VALUE && tok.value.isEmpty()) {
        // a code, a property or a value can't be empty: the compose would have a concept with no code, or a filter
        // with no property or value
        throw new VCLParseException("A quoted code or value can't be empty", tok.position);
      }
      if (tok.type == TokenType.SCODE || tok.type == TokenType.QUOTED_VALUE) {
        pos++;
        return tok.value;
      }
      throw new VCLParseException("Expected code", tok.position);
    }
  }

  // ---- tree -> compose -------------------------------------------------------------------------------

  /** a filter, as the compose has it */
  private static class FilterSpec {
    String property;
    FilterOperator op;
    String value;
    boolean of;
  }

  /** an include (or exclude), being built */
  private static class Set {
    String system = "";
    String version = "";
    // a set, so that unions and intersections of long lists of codes stay linear
    LinkedHashSet<String> concept = new LinkedHashSet<>();
    List<FilterSpec> filter = new ArrayList<>();
    List<String> valueSet = new ArrayList<>();

    Set(String[] scope) {
      system = scope[0];
      version = scope[1];
    }

    boolean isCodesOnly() {
      return !concept.isEmpty() && filter.isEmpty() && valueSet.isEmpty();
    }
  }

  private static final String[] NO_SCOPE = { "", "" };

  private static String[] scopeOf(Scope s) {
    return new String[] { s.system, s.version };
  }

  private static List<Set> includes(Node e, String[] scope) {
    if (e instanceof Scope) {
      return includes(((Scope) e).e, scopeOf((Scope) e));
    } else if (e instanceof Junction && !((Junction) e).and) {
      List<Set> list = new ArrayList<>();
      // codes only, in the same system and version: one include (found by key, not by a search)
      Map<String, Set> codesOnly = new HashMap<>();
      for (Node p : ((Junction) e).parts) {
        for (Set cs : includes(p, scope)) {
          String key = cs.isCodesOnly() ? cs.system + "|" + cs.version : null;
          Set same = key != null ? codesOnly.get(key) : null;
          if (same != null) {
            same.concept.addAll(cs.concept);
          } else {
            list.add(cs);
            if (key != null) {
              codesOnly.put(key, cs);
            }
          }
        }
      }
      return list;
    } else if (e instanceof Minus) {
      List<Set> list = new ArrayList<>();
      list.add(implicitSet(e, scope));
      return list;
    } else {
      List<Set> list = new ArrayList<>();
      list.add(single(e, scope));
      return list;
    }
  }

  /** an include of the implicit value set for e */
  private static Set implicitSet(Node e, String[] scope) {
    Set cs = new Set(NO_SCOPE);
    cs.valueSet.add(implicitUrl(e, scope));
    return cs;
  }

  /** one include for e (a leaf, or an intersection, or a union of codes in one system) */
  private static Set single(Node e, String[] scope) {
    if (e instanceof Scope) {
      return single(((Scope) e).e, scopeOf((Scope) e));
    } else if (e instanceof Star) {
      return new Set(scope);
    } else if (e instanceof Code) {
      Set cs = new Set(scope);
      cs.concept.add(((Code) e).code);
      return cs;
    } else if (e instanceof Filter) {
      Filter f = (Filter) e;
      Set cs = new Set(scope);
      FilterSpec fs = new FilterSpec();
      fs.property = f.property;
      fs.op = f.op;
      fs.value = filterValue(f.value, scope);
      cs.filter.add(fs);
      return cs;
    } else if (e instanceof Of) {
      Of o = (Of) e;
      Set cs = new Set(scope);
      FilterSpec fs = new FilterSpec();
      fs.property = o.property;
      fs.op = FilterOperator.EQUAL;
      fs.value = o.source.star ? "*" : filterValue(o.source, scope);
      fs.of = true;
      cs.filter.add(fs);
      return cs;
    } else if (e instanceof Vs) {
      Set cs = new Set(scope);
      cs.valueSet.add(((Vs) e).uri);
      return cs;
    } else if (e instanceof Junction && ((Junction) e).and) {
      Set acc = null;
      for (Node p : ((Junction) e).parts) {
        Set cs = asSingle(p, scope);
        if (acc == null) {
          acc = cs != null ? cs : implicitSet(p, scope);
        } else if (cs == null || !merge(acc, cs)) {
          acc.valueSet.add(implicitUrl(p, scope));
        }
      }
      return acc;
    } else {
      return implicitSet(e, scope);
    }
  }

  /** e as one include, if it is one (a union is, only if it is codes in one system) */
  private static Set asSingle(Node e, String[] scope) {
    if (e instanceof Scope) {
      return asSingle(((Scope) e).e, scopeOf((Scope) e));
    } else if (e instanceof Minus) {
      return null;
    } else if (e instanceof Junction && !((Junction) e).and) {
      List<Set> list = includes(e, scope);
      return list.size() == 1 && list.get(0).isCodesOnly() ? list.get(0) : null;
    }
    return single(e, scope);
  }

  /** adds cs to acc (an intersection), if one include can hold both */
  private static boolean merge(Set acc, Set cs) {
    if (!cs.system.isEmpty() && !acc.system.isEmpty() && (!cs.system.equals(acc.system) || !cs.version.equals(acc.version))) {
      return false;
    }
    if (!cs.concept.isEmpty() && !acc.concept.isEmpty()) {
      LinkedHashSet<String> both = new LinkedHashSet<>(acc.concept);
      both.retainAll(cs.concept);
      if (both.isEmpty()) {
        return false; // nothing in common: the implicit value set says so (an include can't be empty)
      }
      acc.concept = both;
    } else if (!cs.concept.isEmpty()) {
      acc.concept = cs.concept;
    }
    if (!cs.system.isEmpty() && acc.system.isEmpty()) {
      acc.system = cs.system;
      acc.version = cs.version;
    }
    acc.filter.addAll(cs.filter);
    acc.valueSet.addAll(cs.valueSet);
    return true;
  }

  private static String filterValue(Value v, String[] scope) {
    if (v.code != null) {
      return v.code;
    } else if (v.str != null) {
      return v.str;
    } else if (v.codes != null) {
      return String.join(",", v.codes);
    } else if (v.uri != null) {
      return v.uri;
    } else if (v.filters != null) {
      // the codes that pass the filters: their implicit value set
      Junction j = new Junction(true);
      j.parts.addAll(v.filters);
      return implicitUrl(j, scope);
    }
    return "";
  }

  // ---- implicit value sets -----------------------------------------------------------------------------

  /**
   * The implicit value set URL for e: its canonical VCL, with its system, percent-encoded.
   *
   * Rendering is memoised on the tree, and the encoded form is built from the encoded forms of the
   * parts (percent-encoding a concatenation is the concatenation of the encodings), so that building
   * the URLs for nested sub-expressions doesn't take time in proportion to their depth times their size.
   */
  private static String implicitUrl(Node e, String[] scope) {
    if (scope[0].isEmpty()) {
      // the implicit value set has no system of its own, so it has to have one inside it
      checkHasSystem(e);
    }
    if (!scope[0].isEmpty() && !(e instanceof Scope)) {
      return VCL_URI + percentEncode("(" + scope[0] + (scope[1].isEmpty() ? "" : "|" + scope[1]) + ")(") + render(e, true) + percentEncode(")");
    }
    return VCL_URI + render(e, true);
  }

  private static final char[] HEX = "0123456789ABCDEF".toCharArray();

  /** every character but the unreserved ones (RFC 3986: A-Z a-z 0-9 - . _ ~) as %XX, UTF-8 */
  public static String percentEncode(String s) {
    byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
    StringBuilder b = new StringBuilder(bytes.length * 3);
    for (byte bt : bytes) {
      int c = bt & 0xFF;
      if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~') {
        b.append((char) c);
      } else {
        b.append('%').append(HEX[c >> 4]).append(HEX[c & 0xF]);
      }
    }
    return b.toString();
  }

  /**
   * The VCL expression of an implicit VCL value set URL (http://fhir.org/VCL?v1=...), percent-decoded,
   * or null if the url isn't one
   */
  @Nullable
  public static String vclFromImplicitUrl(String url) throws VCLParseException {
    if (url == null || !url.startsWith(VCL_URI)) {
      return null;
    }
    String s = url.substring(VCL_URI.length());
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '%') {
        if (i + 2 >= s.length()) {
          throw new VCLParseException("The VCL in the URL is not validly percent-encoded");
        }
        // two hex digits (Integer.parseInt would take a sign: %-1)
        int hi = Character.digit(s.charAt(i + 1), 16);
        int lo = Character.digit(s.charAt(i + 2), 16);
        if (hi < 0 || lo < 0) {
          throw new VCLParseException("The VCL in the URL is not validly percent-encoded");
        }
        out.write(hi * 16 + lo);
        i += 2;
      } else {
        // the whole code point (a character outside the BMP is two chars)
        int cp = s.codePointAt(i);
        byte[] bs = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
        out.write(bs, 0, bs.length);
        i += Character.charCount(cp) - 1;
      }
    }
    try {
      // malformed UTF-8 (%C3 on its own) is an error, not a replacement character
      return StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        .decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString();
    } catch (java.nio.charset.CharacterCodingException ex) {
      throw new VCLParseException("The VCL in the URL is not validly percent-encoded (it isn't UTF-8)");
    }
  }

  private static boolean isSimpleCode(String code) {
    if (code.isEmpty() || !Lexer.isScodeStart(code.charAt(0))) {
      return false;
    }
    for (int i = 1; i < code.length(); i++) {
      if (!Lexer.isScodeChar(code.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static String quote(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static String renderCode(String code) {
    return isSimpleCode(code) ? code : quote(code);
  }

  private static String lit(String s, boolean enc) {
    return enc ? percentEncode(s) : s;
  }

  private static String renderValue(Value v, boolean enc) {
    if (v.code != null) {
      return lit(renderCode(v.code), enc);
    } else if (v.str != null) {
      return lit(quote(v.str), enc);
    } else if (v.codes != null) {
      List<String> l = new ArrayList<>();
      for (String c : v.codes) {
        l.add(renderCode(c));
      }
      return lit("{" + String.join(",", l) + "}", enc);
    } else if (v.uri != null) {
      return lit(v.uri, enc);
    } else if (v.filters != null) {
      StringBuilder b = new StringBuilder(lit("{", enc));
      boolean first = true;
      for (Node f : v.filters) {
        if (!first) {
          b.append(lit(",", enc));
        }
        first = false;
        b.append(render(f, enc));
      }
      return b.append(lit("}", enc)).toString();
    } else if (v.star) {
      return lit("*", enc);
    }
    return "";
  }

  private static boolean isCompound(Node e) {
    return e instanceof Junction || e instanceof Minus;
  }

  private static String bracketed(Node e, boolean enc) {
    return lit("(", enc) + render(e, enc) + lit(")", enc);
  }

  /**
   * canonical VCL for e: no white space (but a space between a URI and the '.' of an "of"); a union, intersection or exclusion inside another in brackets;
   * each side of an exclusion in brackets. enc: percent-encoded. Memoised on the node.
   */
  private static String render(Node e, boolean enc) {
    String done = enc ? e.vclEncoded : e.vcl;
    if (done != null) {
      return done;
    }
    String r;
    if (e instanceof Junction) {
      Junction j = (Junction) e;
      StringBuilder b = new StringBuilder();
      String sep = lit(j.and ? "," : ";", enc);
      boolean first = true;
      for (Node p : j.parts) {
        if (!first) {
          b.append(sep);
        }
        first = false;
        b.append(isCompound(p) ? bracketed(p, enc) : render(p, enc));
      }
      r = b.toString();
    } else if (e instanceof Minus) {
      r = bracketed(((Minus) e).a, enc) + lit("-", enc) + bracketed(((Minus) e).b, enc);
    } else if (e instanceof Scope) {
      Scope s = (Scope) e;
      r = lit("(" + s.system + (s.version.isEmpty() ? "" : "|" + s.version) + ")", enc)
          + (isCompound(s.e) || s.e instanceof Scope ? bracketed(s.e, enc) : render(s.e, enc));
    } else if (e instanceof Star) {
      r = lit("*", enc);
    } else if (e instanceof Code) {
      r = lit(renderCode(((Code) e).code), enc);
    } else if (e instanceof Filter) {
      Filter f = (Filter) e;
      r = lit(renderCode(f.property) + symbol(f.op), enc) + renderValue(f.value, enc);
    } else if (e instanceof Of) {
      Of o = (Of) e;
      // a URI source is followed by a space: without it, the '.' and the property would be read as part of the URI
      // (or of its version)
      r = renderValue(o.source, enc) + lit((o.source.uri != null ? " ." : ".") + renderCode(o.property), enc);
    } else if (e instanceof Vs) {
      r = lit("^" + ((Vs) e).uri, enc);
    } else {
      r = "";
    }
    if (enc) {
      e.vclEncoded = r;
    } else {
      e.vcl = r;
    }
    return r;
  }

  private static String[] splitSystemUri(String uri) {
    int i = uri.indexOf('|');
    return i >= 0 ? new String[] { uri.substring(0, i), uri.substring(i + 1) } : new String[] { uri, "" };
  }

  /** thrown when a code or a filter has no code system: VCLParseException, to the caller (see parse) */
  private static class NoSystemException extends RuntimeException {
    NoSystemException() {
      super("A code or a filter in the expression has no code system: give it one with (system), or parse it with a default system");
    }
  }

  /**
   * an include (or exclude) with codes or filters needs a system, and one with no value set does too: a compose
   * can't say what the codes are without one
   */
  private static boolean isSystemless(Set cs) {
    return cs.system.isEmpty() && (!cs.concept.isEmpty() || !cs.filter.isEmpty() || cs.valueSet.isEmpty());
  }

  /**
   * e, as an implicit value set with no system of its own: an error if it would have a code or filter with no system.
   */
  private static void checkHasSystem(Node e) {
    if (systemless(e)) {
      throw new NoSystemException();
    }
  }

  /**
   * Whether e has a code, filter, "of" or * with no system: one that isn't inside a (system). Worked out from the
   * tree, once for each node, so that checking each implicit value set inside another isn't quadratic in the depth.
   * (A filter's value needs no separate walk: the filter itself is one that needs a system)
   */
  private static boolean systemless(Node e) {
    if (e.systemless == null) {
      boolean result = false;
      if (e instanceof Code || e instanceof Filter || e instanceof Of || e instanceof Star) {
        result = true;
      } else if (e instanceof Junction) {
        for (Node p : ((Junction) e).parts) {
          result = result || systemless(p);
        }
      } else if (e instanceof Minus) {
        result = systemless(((Minus) e).a) || systemless(((Minus) e).b);
      } // a Scope gives what's in it a system, and a value set needs none
      e.systemless = result;
    }
    return e.systemless;
  }

  private static ConceptSetComponent toComponent(Set cs) {
    if (isSystemless(cs)) {
      throw new NoSystemException();
    }
    ConceptSetComponent c = new ConceptSetComponent();
    if (!cs.system.isEmpty()) {
      c.setSystem(cs.system);
    }
    if (!cs.version.isEmpty()) {
      c.setVersion(cs.version);
    }
    for (String code : cs.concept) {
      c.addConcept().setCode(code);
    }
    for (FilterSpec fs : cs.filter) {
      ConceptSetFilterComponent f = c.addFilter().setProperty(fs.property).setOp(fs.op).setValue(fs.value);
      if (fs.of) {
        f.getOpElement().addExtension(OF_EXTENSION, new CodeType("of"));
      }
    }
    for (String vs : cs.valueSet) {
      c.addValueSet(vs);
    }
    return c;
  }

  // ---- the API ---------------------------------------------------------------------------------------------

  /**
   * The value set an expression is. Every code and filter in it has to have a code system: an error if one
   * doesn't (see parse(String, String))
   */
  public static ValueSet parse(String vclExpression) throws VCLParseException {
    return parse(vclExpression, null);
  }

  /**
   * The value set an expression is, with defaultSystem (a url, or url|version) as the code system of whatever
   * in it has none of its own - as if the expression were (defaultSystem)(expression). Without one (null), a
   * code or a filter with no code system is an error: a compose can't say what such codes are
   */
  public static ValueSet parse(String vclExpression, String defaultSystem) throws VCLParseException {
    if (vclExpression == null || vclExpression.trim().isEmpty()) {
      throw new VCLParseException("VCL expression cannot be empty");
    }
    Node tree = new Parser(new Lexer(vclExpression).tokenize()).parse();

    ValueSet vs = new ValueSet();
    vs.setStatus(Enumerations.PublicationStatus.DRAFT);
    ValueSetComposeComponent compose = vs.getCompose();
    Node e = tree;
    try {
      String[] scope = defaultSystem == null || defaultSystem.isEmpty() ? NO_SCOPE : splitSystemUri(defaultSystem);
      while (e instanceof Scope) {
        scope = scopeOf((Scope) e);
        e = ((Scope) e).e;
      }
      if (e instanceof Minus) {
        for (Set cs : includes(((Minus) e).a, scope)) {
          compose.addInclude(toComponent(cs));
        }
        for (Set cs : includes(((Minus) e).b, scope)) {
          compose.addExclude(toComponent(cs));
        }
      } else {
        for (Set cs : includes(e, scope)) {
          compose.addInclude(toComponent(cs));
        }
      }
    } catch (NoSystemException ex) {
      throw new VCLParseException(ex.getMessage());
    }
    return vs;
  }

  public static ValueSet parseAndId(String vclExpression, IModelContext context) throws VCLParseException, IOException {
    ValueSet vs = parse(vclExpression);
    String json = new JsonParser(context).composeString(vs);
    vs.setUrl("cid:" + json.hashCode());
    return vs;
  }
}
