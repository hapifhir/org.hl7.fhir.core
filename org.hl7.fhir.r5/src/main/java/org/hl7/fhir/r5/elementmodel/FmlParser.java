package org.hl7.fhir.r5.elementmodel;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.r5.context.IWorkerContext;
import org.hl7.fhir.r5.elementmodel.Element.SpecialElement;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.extensions.ExtensionUtilities;
import org.hl7.fhir.r5.fhirpath.ExpressionNode;
import org.hl7.fhir.r5.fhirpath.FHIRLexer;
import org.hl7.fhir.r5.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r5.formats.IParser.OutputStyle;
import org.hl7.fhir.r5.model.ConceptMap.ConceptMapGroupUnmappedMode;
import org.hl7.fhir.r5.model.Enumerations.ConceptMapRelationship;
import org.hl7.fhir.r5.model.StructureDefinition;
import org.hl7.fhir.r5.model.StructureMap.StructureMapGroupTypeMode;
import org.hl7.fhir.r5.model.StructureMap.StructureMapTransform;
import org.hl7.fhir.r5.utils.structuremap.StructureMapUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.SourceLocation;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


public class FmlParser extends ParserBase {

  private FHIRPathEngine fpe;

  public FmlParser(IWorkerContext context, FHIRPathEngine fpe) {
    super(context);
    this.fpe = fpe;
    if (this.fpe == null) {
      this.fpe = new FHIRPathEngine(context);
    }
  }

  @Override
  public List<ValidatedFragment> parse(InputStream inStream) throws IOException, FHIRFormatError, DefinitionException, FHIRException {
    byte[] content = FileUtilities.streamToBytes(inStream);
    ByteArrayInputStream stream = new ByteArrayInputStream(content);
    String text = FileUtilities.streamToString(stream);
    List<ValidatedFragment> result = new ArrayList<>();
    ValidatedFragment focusFragment = new ValidatedFragment(ValidatedFragment.FOCUS_NAME, "fml", content, false);
    focusFragment.setElement(parse(focusFragment.getErrors(), text));
    result.add(focusFragment);
    return result;
  }

  @Override
  public void compose(Element e, OutputStream destination, OutputStyle style, String base)
      throws FHIRException, IOException {
    throw new Error("Not done yet");
  }

  public Element parse(List<ValidationMessage> errors, String text) throws FHIRException {
    FHIRLexer lexer = new FHIRLexer(text, "source", true, true);
    if (lexer.done())
      throw lexer.error("Map Input cannot be empty");
    StructureDefinition smsd = context.fetchTypeDefinition("StructureMap");
    if (smsd == null) {
      throw lexer.error("The definition of StructureMap is not known in this context, so the map cannot be read");
    }
    Element result = Manager.build(context, smsd);
    if (ExtensionUtilities.readBoolExtension(smsd, ExtensionDefinitions.EXT_ADDITIONAL_RESOURCE)) {
      // FML has no syntax for resourceDefinition, but a map is always a StructureMap, so label it with the definition in use
      result.setResourceDefinition(smsd.getVersionedUrl());
    }
    try {
      if (lexer.hasToken("map")) {
        lexer.token("map");
        result.makeElement("url").markLocation(lexer.getCurrentLocation()).setValue(lexer.readConstant("url"));
        lexer.token("=");
        result.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.readConstant("name"));
        if (lexer.hasComments()) {
          result.makeElement("description").markLocation(lexer.getCurrentLocation()).setValue(lexer.getAllComments());
        }
      }
      while (lexer.hasToken("///")) {
        lexer.next();
        SourceLocation fidLoc = lexer.getCurrentLocation();
        String fid = lexer.takeDottedToken();
        lexer.token("=");
        // Per-field metadata handling, mirroring StructureMapUtilities.parse:
        //  - `description` uses readMarkdown so the triple-quoted (`"""...
        //    ..."""`) form is accepted as well as the single-line quoted form.
        //  - `experimental` accepts a quoted "true"/"false" string OR a bare
        //    true/false token (FML grammar permits both forms).
        //  - Unknown fields are tolerated and silently dropped (a constant is
        //    still consumed so the lexer stays in sync).
        switch (fid) {
          case "url":
            result.makeElement("url").markLocation(fidLoc).setValue(lexer.readConstant("url"));
            break;
          case "name":
            result.makeElement("name").markLocation(fidLoc).setValue(lexer.readConstant("name"));
            break;
          case "title":
            result.makeElement("title").markLocation(fidLoc).setValue(lexer.readConstant("title"));
            break;
          case "version":
            result.makeElement("version").markLocation(fidLoc).setValue(lexer.readConstant("version"));
            break;
          case "description":
            result.makeElement("description").markLocation(fidLoc).setValue(lexer.readMarkdown("description"));
            break;
          case "status":
            result.makeElement("status").markLocation(fidLoc).setValue(lexer.readConstant("status"));
            break;
          case "experimental":
            if (lexer.isStringConstant()) {
              result.makeElement("experimental").markLocation(fidLoc).setValue(Boolean.toString("true".equals(lexer.readConstant("experimental"))));
            } else if (lexer.hasToken("true")) {
              lexer.token("true");
              result.makeElement("experimental").markLocation(fidLoc).setValue("true");
            } else {
              lexer.token("false");
              result.makeElement("experimental").markLocation(fidLoc).setValue("false");
            }
            break;
          default:
            lexer.readConstant("nothing");
            break;
        }
      }
      lexer.setMetadataFormat(false);
      if (!result.hasChild("status")) {
        result.makeElement("status").setValue("draft");
      }
      if (!result.hasChild("id") && result.hasChild("name")) {
        String id = Utilities.makeId(result.getChildValue("name"));
        if (!Utilities.noString(id)) {
          result.makeElement("id").setValue(id);
        }
      }
      if (!result.hasChild("description") && result.hasChild("title")) {
        result.makeElement("description").setValue(result.getChildValue("title"));
      }
      
      while (lexer.hasToken("conceptmap"))
        parseConceptMap(result, lexer);

      while (lexer.hasToken("uses"))
        parseUses(result, lexer);
      while (lexer.hasToken("imports"))
        parseImports(result, lexer);

      while (lexer.hasToken("conceptmap"))
        parseConceptMap(result, lexer);

      while (lexer.hasToken("let"))
        parseConst(result, lexer);

      while (!lexer.done()) {
        parseGroup(result, lexer);
      }
    } catch (FHIRLexerException e) {
      if (policy == ValidationPolicy.NONE) {
        throw e;
      } else {
        logError(errors, "2023-02-24", e.getLocation().getLine(), e.getLocation().getColumn(), "??", IssueType.INVALID, e.getMessage(), IssueSeverity.FATAL);
      }
    } catch (Exception e) {
      if (policy == ValidationPolicy.NONE) {
        throw e;
      } else {
        logError(errors, "2023-02-24", -1, -1, "?", IssueType.INVALID, e.getMessage(), IssueSeverity.FATAL);
      }
    }
    result.setIgnorePropertyOrder(true);
    return result;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  private void parseConceptMap(Element structureMap, FHIRLexer lexer) throws FHIRLexerException {
    lexer.token("conceptmap");
    Element map = structureMap.makeElement("contained");
    StructureDefinition sd = context.fetchTypeDefinition("ConceptMap");
    map.updateProperty(new Property(context, sd.getSnapshot().getElement().get(0), sd, getProfileUtilities(), getContextUtilities()), SpecialElement.fromProperty(map.getElementProperty() != null ? map.getElementProperty() : map.getProperty()), map.getProperty());
    map.setType("ConceptMap");
    Element eid = map.makeElement("id").markLocation(lexer.getCurrentLocation());
    String id = lexer.readConstant("map id");
    if (id.startsWith("#"))
      throw lexer.error("Concept Map identifier must not start with #");
    eid.setValue(id);
    map.makeElement("status").setValue(structureMap.getChildValue("status"));
    lexer.token("{");
    //    lexer.token("source");
    //    map.setSource(new UriType(lexer.readConstant("source")));
    //    lexer.token("target");
    //    map.setSource(new UriType(lexer.readConstant("target")));
    Map<String, String> prefixes = new HashMap<String, String>();
    while (lexer.hasToken("prefix")) {
      lexer.token("prefix");
      String n = lexer.take();
      lexer.token("=");
      String v = lexer.readConstant("prefix url");
      prefixes.put(n, v);
    }
    while (lexer.hasToken("unmapped")) {
      lexer.token("unmapped");
      lexer.token("for");
      String n = readPrefix(prefixes, lexer);
      Element g = getGroupE(map, n, null);
      lexer.token("=");
      SourceLocation loc = lexer.getCurrentLocation();
      String v = lexer.take();
      if (v.equals("provided")) {
        g.makeElement("unmapped").makeElement("mode").markLocation(loc).setValue(ConceptMapGroupUnmappedMode.USESOURCECODE.toCode());
      } else
        throw lexer.error("Only unmapped mode PROVIDED is supported at this time");
    }
    while (!lexer.hasToken("}")) {
      String comments = lexer.hasComments() ? lexer.getAllComments() : null;
      String srcs = readPrefix(prefixes, lexer);
      lexer.token(":");
      SourceLocation scloc = lexer.getCurrentLocation();
      String sc = lexer.getCurrent().startsWith("\"") ? lexer.readConstant("code") : lexer.take();
      SourceLocation relLoc = lexer.getCurrentLocation();
      ConceptMapRelationship rel = readRelationship(lexer);
      String tgts = readPrefix(prefixes, lexer);
      Element g = getGroupE(map, srcs, tgts);
      Element e = g.addElement("element");
      if (comments != null) {
        //simple character class split; safe
        String[] commentLines = comments.split("\\r\\n");
        for (String s : commentLines) {
          e.getComments().add(s);
        }
      }
      e.makeElement("code").markLocation(scloc).setValue(sc.startsWith("\"") ? lexer.processConstant(sc) : sc);
      Element tgt = e.addElement("target");
      tgt.makeElement("relationship").markLocation(relLoc).setValue(rel.toCode());
      lexer.token(":");
      tgt.makeElement("code").markLocation(lexer.getCurrentLocation()).setValue(lexer.getCurrent().startsWith("\"") ? lexer.readConstant("code") : lexer.take());
      if (lexer.hasComments()) {
        tgt.makeElement("comment").markLocation(lexer.getCommentLocation()).setValue(lexer.getFirstComment());
      }
    }
    lexer.token("}");
  }
  
  private Element getGroupE(Element map, String srcs, String tgts) {
    for (Element grp : map.getChildrenByName("group")) {
      if (grp.getChildValue("source").equals(srcs)) {
        Element tgt = grp.getNamedChild("target");
        if (tgt == null || tgts == null || tgts.equals(tgt.getValue())) {
          if (tgt == null && tgts != null)
            grp.makeElement("target").setValue(tgts);
          return grp;
        }
      }
    }
    Element grp = map.addElement("group");
    grp.makeElement("source").setValue(srcs);
    grp.makeElement("target").setValue(tgts);
    return grp;
  }

  private String readPrefix(Map<String, String> prefixes, FHIRLexer lexer) throws FHIRLexerException {
    String prefix = lexer.take();
    if (!prefixes.containsKey(prefix))
      throw lexer.error("Unknown prefix '" + prefix + "'");
    return prefixes.get(prefix);
  }


  private ConceptMapRelationship readRelationship(FHIRLexer lexer) throws FHIRLexerException {
    String token = lexer.take();
    if (token.equals("-"))
      return ConceptMapRelationship.RELATEDTO;
    if (token.equals("=")) // temporary
      return ConceptMapRelationship.RELATEDTO;
    if (token.equals("=="))
      return ConceptMapRelationship.EQUIVALENT;
    if (token.equals("!="))
      return ConceptMapRelationship.NOTRELATEDTO;
    if (token.equals("<="))
      return ConceptMapRelationship.SOURCEISNARROWERTHANTARGET;
    if (token.equals(">="))
      return ConceptMapRelationship.SOURCEISBROADERTHANTARGET;
    throw lexer.error("Unknown relationship token '" + token + "'");
  }

  private void parseUses(Element result, FHIRLexer lexer) throws FHIRException {
    // Capture any comments that appeared on the lines IMMEDIATELY before this
    // `uses` keyword as the structure's documentation (idiomatic FML style;
    // matches the pre-comment handling for groups and StructureMapUtilities).
    String preComment = lexer.getAllComments();
    lexer.token("uses");
    Element st = result.addElement("structure");
    st.makeElement("url").markLocation(lexer.getCurrentLocation()).setValue(lexer.readConstant("url"));
    if (!Utilities.noString(preComment)) {
      st.makeElement("documentation").setValue(preComment);
    }
    if (lexer.hasToken("alias")) {
      lexer.token("alias");
      st.makeElement("alias").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    lexer.token("as");
    SourceLocation modeLoc = lexer.getCurrentLocation();
    String modeValue = lexer.getCurrent();
    String doco = lexer.tokenWithTrailingComment(modeValue);
    st.makeElement("mode").markLocation(modeLoc).setValue(modeValue);
    if (doco != null) {
      st.getFormatCommentsPost().add(doco);
    }
  }
  

  private void parseImports(Element result, FHIRLexer lexer) throws FHIRException {
    lexer.token("imports");
    result.addElement("import").markLocation(lexer.getCurrentLocation()).setValue(lexer.readConstant("url"));
    lexer.skipToken(";");
  }

  /**
   * Parse a top-level {@code let name = fp-expression;} declaration. The {@code
   * let} clause does not require parens in the FML grammar, so the FHIRPath
   * expression is parsed directly and canonicalised (any redundant outer Group
   * is stripped). Mirrors {@code StructureMapUtilities.parseConst}.
   */
  private void parseConst(Element result, FHIRLexer lexer) throws FHIRException {
    lexer.token("let");
    Element cnst = result.addElement("const").markLocation(lexer.getCurrentLocation());
    cnst.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    lexer.token("=");
    SourceLocation loc = lexer.getCurrentLocation();
    ExpressionNode node = parseCanonicalFhirPath(lexer);
    cnst.makeElement("value").markLocation(loc).setValue(node.toString());
    lexer.skipToken(";");
  }

  private void parseGroup(Element result, FHIRLexer lexer) throws FHIRException {
    SourceLocation commLoc = lexer.getCommentLocation();
    String comment = lexer.getAllComments();
    lexer.token("group");
    Element group = result.addElement("group").markLocation(lexer.getCurrentLocation());
    if (!Utilities.noString(comment)) {
      group.makeElement("documentation").markLocation(commLoc).setValue(comment);
    }
    boolean newFmt = false;
    if (lexer.hasToken("for")) {
      lexer.token("for");
      SourceLocation loc = lexer.getCurrentLocation();
      if ("type".equals(lexer.getCurrent())) {
        lexer.token("type");
        lexer.token("+");
        lexer.token("types");
        group.makeElement("typeMode").markLocation(loc).setValue(StructureMapGroupTypeMode.TYPEANDTYPES.toCode());
      } else {
        lexer.token("types");
        group.makeElement("typeMode").markLocation(loc).setValue(StructureMapGroupTypeMode.TYPES.toCode());
      }
    }
    group.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    if (lexer.hasToken("(")) {
      newFmt = true;
      lexer.take();
      while (!lexer.hasToken(")")) {
        if (lexer.done())
          throw lexer.error("premature termination expecting ')' after the inputs of the group");
        parseInput(group, lexer, true);
        if (lexer.hasToken(","))
          lexer.token(",");
      }
      lexer.take();
    }
    if (lexer.hasToken("extends")) {
      lexer.next();
      group.makeElement("extends").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    if (newFmt) {
      if (lexer.hasToken("<")) {
        lexer.token("<");
        lexer.token("<");
        if (lexer.hasToken("types")) {
          group.makeElement("typeMode").markLocation(lexer.getCurrentLocation()).setValue(StructureMapGroupTypeMode.TYPES.toCode());
          lexer.token("types");
        } else {
          group.makeElement("typeMode").markLocation(lexer.getCurrentLocation()).setValue(StructureMapGroupTypeMode.TYPEANDTYPES.toCode());
          lexer.token("type");
          lexer.token("+");
        }
        lexer.token(">");
        lexer.token(">");
      }
      lexer.token("{");
    }
    if (newFmt) {
      while (!lexer.hasToken("}")) {
        if (lexer.done())
          throw lexer.error("premature termination expecting 'endgroup'");
        parseRule(result, group, lexer, true, 1);
      }
    } else {
      while (lexer.hasToken("input"))
        parseInput(group, lexer, false);
      while (!lexer.hasToken("endgroup")) {
        if (lexer.done())
          throw lexer.error("premature termination expecting 'endgroup'");
        parseRule(result, group, lexer, false, 1);
      }
    }
    // Match the resource parser: group post-comments precede the closing delimiter.
    group.addFormatCommentsPost(lexer.getComments());
    lexer.next();
    if (newFmt && lexer.hasToken(";"))
      lexer.next();
  }
  

  // The deepest nesting of rules (rule ... then { rule ... then { ... } }) that is read. The parser, and then the validator,
  // work through nested rules by recursion, so without a limit deeply nested rules end in a StackOverflowError. This is the
  // depth that the JSON parser allows for the rules of a StructureMap (500 levels of objects and arrays); real maps have a handful
  private static final int MAX_RULE_NESTING = 250;

  private void parseRule(Element map, Element context, FHIRLexer lexer, boolean newFmt, int depth) throws FHIRException {
    if (depth > MAX_RULE_NESTING) {
      throw lexer.error("The rules are nested too deeply (more than " + MAX_RULE_NESTING + " levels)");
    }
    Element rule = context.addElement("rule").markLocation(lexer.getCurrentLocation());
    if (!newFmt) {
      rule.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.takeDottedToken());
      lexer.token(":");
      lexer.token("for");
    } else {
      if (lexer.hasComments()) {
        rule.makeElement("documentation").markLocation(lexer.getCommentLocation()).setValue(lexer.getAllComments());
      }
    }

    boolean done = false;
    while (!done) {
      parseSource(rule, lexer);
      done = !lexer.hasToken(",");
      if (!done)
        lexer.next();
    }
    if ((newFmt && lexer.hasToken("->")) || (!newFmt && lexer.hasToken("make"))) {
      lexer.token(newFmt ? "->" : "make");
      done = false;
      while (!done) {
        parseTarget(rule, lexer);
        done = !lexer.hasToken(",");
        if (!done)
          lexer.next();
      }
    }
    if (newFmt && lexer.hasToken(":")) {
      // Batch identity-transform form: `src -> tgt: e1, e2, e3 [ruleName];`
      // (https://hl7.org/fhir/R5/mapping-language.html#simple). The first
      // element name is attached to the rule that was just parsed; each
      // subsequent element produces a sibling rule with the same source/target
      // context. Mirrors StructureMapUtilities.parseRule's batch branch.
      parseIdentityTransformSet(context, rule, lexer);
    } else {
      if (lexer.hasToken("then")) {
        lexer.token("then");
        if (lexer.hasToken("{")) {
          lexer.token("{");
          while (!lexer.hasToken("}")) {
            if (lexer.done())
              throw lexer.error("premature termination expecting '}' in nested group");
            parseRule(map, rule, lexer, newFmt, depth + 1);
          }
          lexer.token("}");
        } else {
          done = false;
          while (!done) {
            parseRuleReference(rule, lexer);
            done = !lexer.hasToken(",");
            if (!done)
              lexer.next();
          }
        }
      }

      if (isSimpleSyntax(rule)) {
        rule.forceElement("source").makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
        rule.forceElement("target").makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
        rule.forceElement("target").makeElement("transform").setValue(StructureMapTransform.CREATE.toCode());
        // no dependencies - imply what is to be done based on types
      }
      if (newFmt) {
        if (lexer.isConstant()) {
          if (lexer.isStringConstant()) {
            rule.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(fixName(lexer.readConstant("ruleName")));
          } else {
            rule.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
          }
        } else {
          if (rule.getChildrenByName("source").size() != 1 || !rule.getChildrenByName("source").get(0).hasChildren("element"))
            throw lexer.error("Complex rules must have an explicit name");
          if (rule.getChildrenByName("source").get(0).hasChild("type"))
            rule.makeElement("name").setValue(elementPath(rule.getChildrenByName("source").get(0), StructureMapUtilities.SOURCE_ELEMENT_EXTENSION) + Utilities.capitalize(rule.getChildrenByName("source").get(0).getNamedChildValue("type")));
          else
            rule.makeElement("name").setValue(elementPath(rule.getChildrenByName("source").get(0), StructureMapUtilities.SOURCE_ELEMENT_EXTENSION));
        }
        // Consume the `;` plus any same-line trailing `// foo` comment.
        String trailingComment = lexer.tokenWithTrailingComment(";");
        if (trailingComment != null) {
          rule.getFormatCommentsPost().add(trailingComment);
        }
      }
    }
  }

  /**
   * Implements the "Simple Form: Identity Transform" batch syntax
   * (https://hl7.org/fhir/R5/mapping-language.html#simple). On entry the lexer
   * is positioned at the leading {@code :}; {@code rule} already has the
   * parsed source and target with their context set but no element. The first
   * element name is attached to the existing rule; each subsequent element
   * name produces a freshly minted sibling rule in {@code context} that shares
   * the same source/target context. Mirrors
   * {@code StructureMapUtilities.parseRule}'s batch branch: every produced
   * rule (including the first) is named {@code makeId(ruleName + element)}
   * (ruleName defaulting to the empty string) so that the renderer can
   * recover the compact form purely from the rule name pattern, without any
   * out-of-band user data. Each generated rule is filled with the executable
   * simple-form shape ({@code AUTO_VAR_NAME} variable on both sides plus a
   * {@code CREATE} transform on target) so the transformer's "simple inferred,
   * map by type" branch can execute them; the renderer's batch detector
   * accepts that shape too, so the compact form round-trips.
   */
  private void parseIdentityTransformSet(Element context, Element rule, FHIRLexer lexer) throws FHIRException {
    lexer.take(); // consume ':'
    List<String> elements = new ArrayList<>();
    String elementName = lexer.take();
    Element firstSource = rule.getChildren("source").get(0);
    Element firstTarget = rule.getChildren("target").get(0);
    firstSource.makeElement("element").setValue(elementName);
    firstSource.makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
    firstTarget.makeElement("element").setValue(elementName);
    firstTarget.makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
    firstTarget.makeElement("transform").setValue(StructureMapTransform.CREATE.toCode());
    while (lexer.hasToken(",")) {
      lexer.token(",");
      elements.add(lexer.take());
    }
    // Optional explicit rule name after the elements.
    String ruleName = null;
    if (lexer.isConstant()) {
      if (lexer.isStringConstant()) {
        ruleName = fixName(lexer.readConstant("ruleName"));
      } else {
        ruleName = lexer.take();
      }
    }
    String namePrefix = ruleName != null ? ruleName : StructureMapUtilities.BATCH_IDENTITY_UNNAMED_NAME;
    rule.makeElement("name").setValue(Utilities.makeId(namePrefix + elementName));
    // Consume the `;` plus any same-line trailing `// foo` comment.
    // StructureMapUtilities stores that trailing comment in
    // rule.formatCommentsPost; the element model has no equivalent slot, so
    // the trailing comment is intentionally discarded here.
    lexer.tokenWithTrailingComment(";");
    String sourceContext = firstSource.getChildValue("context");
    String targetContext = firstTarget.getChildValue("context");
    for (String element : elements) {
      Element newRule = context.addElement("rule");
      newRule.makeElement("name").setValue(Utilities.makeId(namePrefix + element));
      Element newSource = newRule.addElement("source");
      newSource.makeElement("context").setValue(sourceContext);
      newSource.makeElement("element").setValue(element);
      newSource.makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
      Element newTarget = newRule.addElement("target");
      newTarget.makeElement("context").setValue(targetContext);
      newTarget.makeElement("element").setValue(element);
      newTarget.makeElement("variable").setValue(StructureMapUtilities.AUTO_VAR_NAME);
      newTarget.makeElement("transform").setValue(StructureMapTransform.CREATE.toCode());
    }
  }

  private String fixName(String c) {
    return c.replace("-", "");
  }

  private String elementPath(Element component, String extensionUrl) {
    List<String> elements = new ArrayList<>();
    Element element = component.getNamedChild("element");
    if (element != null) {
      elements.add(element.primitiveValue());
    }
    for (Element extension : component.getChildrenByName("extension")) {
      if (extensionUrl.equals(extension.getNamedChildValue("url"))) {
        elements.add(extension.getNamedChildValue("valueString"));
      }
    }
    return String.join(".", elements);
  }

  private void addElementPathSegment(Element component, String extensionUrl, String value, SourceLocation location) {
    if (!component.hasChildren("element")) {
      component.makeElement("element").markLocation(location).setValue(value);
    } else {
      Element extension = component.addElement("extension").markLocation(location);
      extension.makeElement("url").setValue(extensionUrl);
      extension.makeElement("valueString").setValue(value);
    }
  }

  private void parseRuleReference(Element rule, FHIRLexer lexer) throws FHIRLexerException {
    Element ref = rule.addElement("dependent").markLocation(lexer.getCurrentLocation());
    ref.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    lexer.token("(");
    boolean done = false;
    while (!done) {
      parseParameter(ref, lexer, false);
      done = !lexer.hasToken(",");
      if (!done)
        lexer.next();
    }
    lexer.token(")");
  }

  private void parseSource(Element rule, FHIRLexer lexer) throws FHIRException {
    Element source = rule.addElement("source").markLocation(lexer.getCurrentLocation());
    source.makeElement("context").markLocation(lexer.getCurrentLocation()).setValue(readAsStringOrProcessedConstant(lexer.take(), lexer));
    if (source.getChildValue("context").equals("search") && lexer.hasToken("(")) {
      source.makeElement("context").markLocation(lexer.getCurrentLocation()).setValue("@search");
      lexer.take();
      SourceLocation loc = lexer.getCurrentLocation();
      ExpressionNode node = fpe.parse(lexer);
      source.setUserData(StructureMapUtilities.MAP_SEARCH_EXPRESSION, node);
      source.makeElement("element").markLocation(loc).setValue(node.toString());
      lexer.token(")");
    } else {
      while (lexer.hasToken(".")) {
        lexer.token(".");
        SourceLocation loc = lexer.getCurrentLocation();
        addElementPathSegment(source, StructureMapUtilities.SOURCE_ELEMENT_EXTENSION,
            readAsStringOrProcessedConstant(lexer.take(), lexer), loc);
      }
    }
    if (lexer.hasToken(":")) {
      // type and cardinality
      lexer.token(":");
      source.makeElement("type").markLocation(lexer.getCurrentLocation()).setValue(lexer.takeDottedToken());
    }
    if (Utilities.isInteger(lexer.getCurrent())) {
      source.makeElement("min").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
      lexer.token("..");
      source.makeElement("max").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    if (lexer.hasToken("default")) {
      lexer.token("default");
      SourceLocation defLoc = lexer.getCurrentLocation();
      if (lexer.hasToken("(")) {
        // New form: `default ( fp-expression )`. The outer parens belong to the
        // FML clause syntax, not to the FHIRPath itself, so canonicalise the AST
        // after parsing (mirrors StructureMapUtilities).
        lexer.token("(");
        ExpressionNode node = parseCanonicalFhirPath(lexer);
        source.makeElement("defaultValue").markLocation(defLoc).setValue(node.toString());
        lexer.token(")");
      } else {
        // Legacy form: `default "string"`. Convert to a single-quoted FHIRPath
        // string literal so the stored defaultValue is a valid FHIRPath
        // expression (mirrors StructureMapUtilities).
        String s = lexer.readConstant("default value");
        source.makeElement("defaultValue").markLocation(defLoc).setValue("'" + Utilities.escapeFhirPathString(s) + "'");
      }
    }
    if (Utilities.existsInList(lexer.getCurrent(), "first", "last", "not_first", "not_last", "only_one")) {
      source.makeElement("listMode").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }

    if (lexer.hasToken("as")) {
      lexer.take();
      source.makeElement("variable").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    if (lexer.hasToken("where")) {
      lexer.take();
      SourceLocation loc = lexer.getCurrentLocation();
      ExpressionNode node = parseCanonicalFhirPath(lexer);
      source.setUserData(StructureMapUtilities.MAP_WHERE_EXPRESSION, node);
      source.makeElement("condition").markLocation(loc).setValue(node.toString());
    }
    if (lexer.hasToken("check")) {
      lexer.take();
      SourceLocation loc = lexer.getCurrentLocation();
      ExpressionNode node = parseCanonicalFhirPath(lexer);
      source.setUserData(StructureMapUtilities.MAP_WHERE_CHECK, node);
      source.makeElement("check").markLocation(loc).setValue(node.toString());
    }
    if (lexer.hasToken("log")) {
      lexer.take();
      SourceLocation loc = lexer.getCurrentLocation();
      ExpressionNode node = parseCanonicalFhirPath(lexer);
      source.setUserData(StructureMapUtilities.MAP_WHERE_LOG, node);
      source.makeElement("logMessage").markLocation(loc).setValue(node.toString());
    }
  }
  
  private void parseTarget(Element rule, FHIRLexer lexer) throws FHIRException {
    Element target = rule.addElement("target").markLocation(lexer.getCurrentLocation());
    SourceLocation loc = lexer.getCurrentLocation();
    // Strip backticks (and process escapes) once here so both target.context
    // assignments below see the canonical value. Plain identifiers and the
    // sentinel '(' pass through unchanged.
    String start = readAsStringOrProcessedConstant(lexer.take(), lexer);
    if (lexer.hasToken(".")) {
      target.makeElement("context").markLocation(loc).setValue(start);
      start = null;
      while (lexer.hasToken(".")) {
        lexer.token(".");
        loc = lexer.getCurrentLocation();
        addElementPathSegment(target, StructureMapUtilities.TARGET_ELEMENT_EXTENSION,
            readAsStringOrProcessedConstant(lexer.take(), lexer), loc);
      }
    }
    String name;
    boolean isConstant = false;
    if (lexer.hasToken("=")) {
      if (start != null) {
        target.makeElement("context").markLocation(loc).setValue(start);
      }
      lexer.token("=");
      isConstant = lexer.isConstant();
      loc = lexer.getCurrentLocation();
      name = lexer.take();
    } else {
      loc = lexer.getCurrentLocation();
      name = start;
    }

    if ("(".equals(name)) {
      // inline fluentpath expression
      target.makeElement("transform").markLocation(lexer.getCurrentLocation()).setValue(StructureMapTransform.EVALUATE.toCode());
      loc = lexer.getCurrentLocation();
      ExpressionNode node = fpe.parse(lexer);
      target.setUserData(StructureMapUtilities.MAP_EXPRESSION, node);
      target.addElement("parameter").markLocation(loc).makeElement("valueString").setValue(node.toString());
      lexer.token(")");
    } else if (lexer.hasToken("(")) {
      target.makeElement("transform").markLocation(loc).setValue(name);
      lexer.token("(");
      if (target.getChildValue("transform").equals(StructureMapTransform.EVALUATE.toCode())) {
        parseParameter(target, lexer, true);
        lexer.token(",");
        loc = lexer.getCurrentLocation();
        ExpressionNode node = fpe.parse(lexer);
        target.setUserData(StructureMapUtilities.MAP_EXPRESSION, node);
        target.addElement("parameter").markLocation(loc).makeElement("valueString").setValue(node.toString());
      } else {
        while (!lexer.hasToken(")")) {
          parseParameter(target, lexer, true);
          if (!lexer.hasToken(")"))
            lexer.token(",");
        }
      }
      lexer.token(")");
    } else if (name != null) {
      // Mirror StructureMapUtilities.parseTarget: a bare identifier with no `=`
      // and no `(` is either the target.context (when one hasn't been set) or a
      // COPY transform parameter (when it has). Without this branch a bare
      // target like `tgt` in `src -> tgt: id, active;` would be mis-parsed as a
      // COPY transform and the batch identity-transform form would have no
      // target.context to anchor on.
      if (target.hasChild("context")) {
        target.makeElement("transform").markLocation(loc).setValue(StructureMapTransform.COPY.toCode());
        if (!isConstant) {
          loc = lexer.getCurrentLocation();
          String id = name;
          while (lexer.hasToken(".")) {
            id = id + lexer.take() + lexer.take();
          }
          target.addElement("parameter").markLocation(loc).makeElement("valueId").setValue(id);
        } else {
          // Bare constants on the right of `=` need typed dispatch so integers,
          // decimals and booleans land in valueInteger/valueDecimal/valueBoolean
          // instead of being stringified into valueString. Mirrors
          // StructureMapUtilities.readConstant's DataType return path.
          Element param = target.addElement("parameter").markLocation(lexer.getCurrentLocation());
          setParameterConstantValue(param, name, lexer);
        }
      } else {
        target.makeElement("context").markLocation(loc).setValue(name);
      }
    }
    if (lexer.hasToken("as")) {
      lexer.take();
      target.makeElement("variable").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    while (Utilities.existsInList(lexer.getCurrent(), "first", "last", "share", "collate")) {
      if (lexer.getCurrent().equals("share")) {
        target.makeElement("listMode").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
        target.makeElement("listRuleId").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
      } else {
        target.makeElement("listMode").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
      }
    }
  }

  private void parseParameter(Element ref, FHIRLexer lexer, boolean isTarget) throws FHIRLexerException, FHIRFormatError {
    boolean r5 = VersionUtilities.isR5Plus(context.getVersion());
    String name = r5 || isTarget ? "parameter" : "variable";
    Element parameter;
    if (ref.hasChildren(name) && !ref.getChildByName(name).isList()) {
      throw lexer.error("variable on target is not a list, so can't add an element");
    } else if (!lexer.isConstant()) {
      parameter = ref.addElement(name).markLocation(lexer.getCurrentLocation());
      parameter.makeElement(r5 ? "valueId" : "value").setValue(lexer.take());
    } else if (lexer.isStringConstant()) {
      parameter = ref.addElement(name).markLocation(lexer.getCurrentLocation());
      String value = lexer.readConstant("??");
      boolean containedConceptMapReference = isTarget
          && StructureMapTransform.TRANSLATE.toCode().equals(ref.getChildValue("transform"))
          && ref.getChildren(name).size() == 2 && value.startsWith("#");
      parameter.makeElement(r5 || containedConceptMapReference ? "valueString" : "value").setValue(value);
    } else if (r5) {
      // Typed dispatch for bare constants on the r5+ path; mirrors
      // StructureMapUtilities.readConstant so integers/decimals/booleans pick
      // the correct value[x] element instead of being stringified.
      parameter = ref.addElement(name).markLocation(lexer.getCurrentLocation());
      setParameterConstantValue(parameter, lexer.take(), lexer);
    } else {
      // Pre-r5: there is no value[x] discrimination; everything goes into
      // `value` as a string after escape processing.
      parameter = ref.addElement(name).markLocation(lexer.getCurrentLocation());
      parameter.makeElement("value").setValue(readConstant(lexer.take(), lexer));
    }
    if (isTarget && StructureMapTransform.TRANSLATE.toCode().equals(ref.getChildValue("transform"))
        && ref.getChildren(name).size() == 2) {
      Element mapUri = parameter.getNamedChild("valueString");
      if (mapUri == null) {
        mapUri = parameter.getNamedChild("value");
      }
      // an element named 'value' is value[x] with no type chosen (a token that isn't a constant, before R5): it can't
      // take an extension, and what follows in the source is reported by the lexer
      if (mapUri != null && !"value".equals(mapUri.getName()) && mapUri.primitiveValue().startsWith("#")) {
        Element extension = mapUri.addElement("extension");
        extension.makeElement("url").setValue(ExtensionDefinitions.EXT_REFERENCES_CONTAINED);
        extension.makeElement("valueReference").makeElement("reference").setValue(mapUri.primitiveValue());
      }
    }
  }
 
  private void parseInput(Element group, FHIRLexer lexer, boolean newFmt) throws FHIRException {
    Element input = group.addElement("input").markLocation(lexer.getCurrentLocation());
    if (newFmt) {
      input.makeElement("mode").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    } else
      lexer.token("input");
    input.makeElement("name").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    if (lexer.hasToken(":")) {
      lexer.token(":");
      input.makeElement("type").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
    }
    if (!newFmt) {
      lexer.token("as");
      input.makeElement("mode").markLocation(lexer.getCurrentLocation()).setValue(lexer.take());
      if (lexer.hasComments()) {
        input.makeElement("documentation").markLocation(lexer.getCommentLocation()).setValue(lexer.getFirstComment());
      }
      lexer.skipToken(";");
    }
  }
  
  private boolean isSimpleSyntax(Element rule) {
    return
      (rule.getChildren("source").size() == 1 && rule.getChildren("source").get(0).hasChild("context") && rule.getChildren("source").get(0).hasChildren("element") && !rule.getChildren("source").get(0).hasChild("variable")) &&
        (rule.getChildren("target").size() == 1 && rule.getChildren("target").get(0).hasChild("context") && rule.getChildren("target").get(0).hasChildren("element") && !rule.getChildren("target").get(0).hasChild("variable") &&
           !rule.getChildren("target").get(0).hasChild("parameter")) &&
        (rule.getChildren("dependent").size() == 0 && rule.getChildren("rule").size() == 0);
  }

  private String readConstant(String s, FHIRLexer lexer) throws FHIRLexerException {
    if (Utilities.isInteger(s))
      return s;
    else if (Utilities.isDecimal(s, false))
      return s;
    else if (Utilities.existsInList(s, "true", "false"))
      return s;
    else
      return lexer.processConstant(s);
  }

  /**
   * Set the appropriate {@code value[x]} child on a parameter element based on
   * the shape of the constant token: bare integers become {@code valueInteger},
   * decimals become {@code valueDecimal}, {@code true}/{@code false} become
   * {@code valueBoolean}, and anything else becomes {@code valueString} (with
   * lexer escape sequences processed). Mirrors the typed {@code DataType}
   * dispatch in {@code StructureMapUtilities.readConstant}, which is needed to
   * keep the element-model JSON output aligned with the typed-model JSON
   * output (otherwise everything ended up in {@code valueString}).
   */
  private void setParameterConstantValue(Element parameter, String s, FHIRLexer lexer) throws FHIRLexerException {
    if (Utilities.isInteger(s)) {
      parameter.makeElement("valueInteger").setValue(s);
    } else if (Utilities.isDecimal(s, false)) {
      parameter.makeElement("valueDecimal").setValue(s);
    } else if (Utilities.existsInList(s, "true", "false")) {
      parameter.makeElement("valueBoolean").setValue(s);
    } else {
      parameter.makeElement("valueString").setValue(lexer.processConstant(s));
    }
  }

  /**
   * If {@code s} is a backtick- or double-quoted token (used in FML to escape
   * names that contain special characters or that collide with grammar
   * keywords) strip the delimiters and process any escape sequences; otherwise
   * return {@code s} unchanged. Mirrors
   * {@code StructureMapUtilities.readAsStringOrProcessedConstant}.
   */
  private String readAsStringOrProcessedConstant(String s, FHIRLexer lexer) throws FHIRLexerException {
    if (s.startsWith("\"") || s.startsWith("`"))
      return lexer.processConstant(s);
    else
      return s;
  }

  /**
   * Parse an FML-embedded FHIRPath expression and strip any redundant outer Group
   * node from the AST. The FML grammar wraps {@code where}, {@code check} and
   * {@code log} expressions in {@code ( ... )} as part of the clause syntax; those
   * parens belong to the clause, not the FHIRPath, so the parsed AST root often
   * appears as a Group with no inner chain and no operation. Storing the
   * stringified form of such a Group and then re-wrapping with parens on render
   * would cause parens to accumulate on each round-trip. Mirrors
   * {@code StructureMapUtilities.parseFhirPathToCanonicalNode}.
   */
  private ExpressionNode parseCanonicalFhirPath(FHIRLexer lexer) throws FHIRLexerException {
    ExpressionNode n = fpe.parse(lexer);
    while (n != null
        && n.getKind() == ExpressionNode.Kind.Group
        && n.getInner() == null
        && n.getOperation() == null) {
      n = n.getGroup();
    }
    return n;
  }
 
}
