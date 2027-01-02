package org.hl7.fhir.services.fml;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
    
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
 */


// remember group resolution
// trace - account for which wasn't transformed in the source

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.*;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.fml.StructureMap.StructureMapConstComponent;
import org.hl7.fhir.model.fml.StructureMap.StructureMapInputModeVS;
import org.hl7.fhir.model.utilities.StructureMapUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileKnowledgeProvider;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.context.IOIDServices;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.Property;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRLexer;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.fhirpath.TypeDetails.ProfiledType;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;

import java.io.IOException;
import java.util.*;

/**
 * Services in this class:
 * <p>
 * string render(map) - take a structure and convert it to text
 * map parse(text) - take a text representation and parse it
 * getTargetType(map) - return the definition for the type to create to hand in
 * transform(appInfo, source, map, target) - transform from source to target following the map
 * analyse(appInfo, map) - generate profiles and other analysis artifacts for the targets of the transform
 * map generateMapFromMappings(StructureDefinition) - build a mapping from a structure definition with logical mappings
 *
 * @author Grahame Grieve
 */

@Slf4j
public class StructureMapTools {

  /**
   * @param url a canonical with a * in it, that stands for any text
   * @return the maps in the context whose url matches
   */
  public static List<StructureMap> listMaps(IWorkerContext context, String url) {
    List<StructureMap> res = new ArrayList<>();
    String start = url.substring(0, url.indexOf("*"));
    String end = url.substring(url.indexOf("*") + 1);
    for (StructureMap map : context.fetchResourcesByType(StructureMap.class)) {
      String u = map.getUrl();
      if (u != null && u.startsWith(start) && u.endsWith(end)) {
        res.add(map);
      }
    }
    return res;
  }

  public static final String MAP_WHERE_CHECK = "map.where.check";
  public static final String MAP_WHERE_LOG = "map.where.log";
  public static final String MAP_WHERE_EXPRESSION = "map.where.expression";
  public static final String MAP_SEARCH_EXPRESSION = "map.search.expression";
  public static final String MAP_DEFAULT_EXPRESSION = "map.default.expression";
  public static final String MAP_EXPRESSION = "map.transform.expression";
  public static final String AUTO_VAR_NAME = StructureMapUtilities.AUTO_VAR_NAME;
  public static final String DEF_GROUP_NAME = StructureMapUtilities.DEF_GROUP_NAME;
  public static final String BATCH_IDENTITY_UNNAMED_NAME = StructureMapUtilities.BATCH_IDENTITY_UNNAMED_NAME;
  
  private final IWorkerContext worker;
  private final FHIRPathEngine fpe;
  private ITransformerServices services;
  private ProfileKnowledgeProvider pkp;
  private final Map<String, Integer> ids = new HashMap<String, Integer>();
  private ValidationOptions terminologyServiceOptions = new ValidationOptions(FhirPublication.R5);
  private final ProfileUtilities profileUtilities;
  private boolean exceptionsForChecks = true;
  private boolean debug;

  /**
   * Replace the FHIRPath host services that the constructor set up, e.g. with ones that can
   * evaluate conformsTo(), which the default ones can't. Returns this
   */
  public StructureMapTools setHostServices(FHIRPathHostServices hostServices) {
    fpe.setHostServices(hostServices);
    return this;
  }

  public StructureMapTools(IWorkerContext worker, ITransformerServices services, ProfileKnowledgeProvider pkp) {
    super();
    this.worker = worker;
    this.services = services;
    this.pkp = pkp;
    fpe = new FHIRPathEngine(worker);
    fpe.setHostServices(new FHIRPathHostServices(this));
    profileUtilities = new ProfileUtilities(worker, null, null);
  }

  public StructureMapTools(IWorkerContext worker, ITransformerServices services) {
    super();
    this.worker = worker;
    this.services = services;
    fpe = new FHIRPathEngine(worker);
    fpe.setHostServices(new FHIRPathHostServices(this));
    profileUtilities = new ProfileUtilities(worker, null, null);
  }

  public StructureMapTools(IWorkerContext worker) {
    super();
    this.worker = worker;
    fpe = new FHIRPathEngine(worker);
    fpe.setHostServices(new FHIRPathHostServices(this));
    profileUtilities = new ProfileUtilities(worker, null, null);

  }

  // The FML rendering moved to org.hl7.fhir.model.utilities.StructureMapUtilities so that the
  // generated StructureMap classes - which live in the model module, below this one - can call it
  // from their toString(). These delegates keep the existing callers of StructureMapTools working
  public static String render(StructureMap map) {
    return StructureMapUtilities.render(map);
  }

  public static String groupToString(StructureMap.StructureMapGroupComponent g) {
    return StructureMapUtilities.groupToString(g);
  }

  public static String ruleToString(StructureMap.StructureMapGroupRuleComponent r) {
    return StructureMapUtilities.ruleToString(r);
  }

  public static String sourceToString(StructureMap.StructureMapGroupRuleSourceComponent r) {
    return StructureMapUtilities.sourceToString(r);
  }

  public static String targetToString(StructureMap.StructureMapGroupRuleTargetComponent rt) {
    return StructureMapUtilities.targetToString(rt);
  }

  public static String elementPath(List<StringType> elements) {
    return StructureMapUtilities.elementPath(elements);
  }

  public static String renderElementPath(List<StringType> elements) {
    return StructureMapUtilities.renderElementPath(elements);
  }

  public static String paramToString(StructureMap.StructureMapGroupRuleTargetParameterComponent rtp) {
    return StructureMapUtilities.paramToString(rtp);
  }

  public static String renderElementName(String name) {
    return StructureMapUtilities.renderElementName(name);
  }


  public ITransformerServices getServices() {
    return services;
  }

  public IWorkerContext getWorker() {
    return worker;
  }

  // === FML FHIRPath canonicalisation ===================================================
  // Several FML clauses (`where`, `check`, `log`) wrap their expressions in `( ... )`
  // per the grammar, but the wrapping parens belong to the clause syntax, NOT to the
  // FHIRPath expression itself. Other clauses (`default`, `@search`, EVALUATE) consume
  // the outer parens explicitly before invoking `fpe.parse(lexer)`. The hand-rolled
  // parser is permissive about missing parens on `where`/`check`/`log`, which means
  // the FHIRPath sub-parser can swallow a leading `(` and produce an AST whose root
  // is a redundant Group node. Storing that string verbatim and re-wrapping with `(`
  // on render would cause parens to grow on each round-trip.
  //
  // To avoid this we strip any redundant outer Group from the parsed AST before
  // stringifying. The render side can then unconditionally wrap with `( ... )` to
  // produce grammar-conformant output for the wrap-on-render clauses, and the stored
  // strings stay canonical (useful for equality, diff, and dedupe).

  /**
   * Strip redundant outer Group nodes from a freshly parsed FHIRPath expression.
   * A Group is "redundant" only when it forms the entire root expression — i.e.
   * it has no inner invocation chain (`(foo).bar` keeps its parens, because the
   * Group has an inner `.bar`) and is not the left operand of a binary operation
   * (`(a or b) and c` keeps its parens, because the Group has an operation).
   */
  private static ExpressionNode stripOuterGroup(ExpressionNode n) {
    while (n != null
        && n.getKind() == ExpressionNode.Kind.Group
        && n.getInner() == null
        && n.getOperation() == null) {
      n = n.getGroup();
    }
    return n;
  }

  /**
   * Parse an FML-embedded FHIRPath expression, canonicalise the AST by stripping
   * any redundant outer Group, and return the stringified form.
   *
   * @param lexer         current lexer positioned at the start of the expression
   * @param clause        the FML clause keyword (e.g. "where", "default") — used
   *                      only for the validation warning
   * @param requireParens when true, emit a soft warning if the original input did
   *                      not enclose the expression in parentheses (i.e. the AST
   *                      root is not a Group). Use true only for clauses where
   *                      the FML grammar requires `<clause> ( fpExpression )`.
   */
  private String parseFhirPathToCanonical(FHIRLexer lexer, String clause, boolean requireParens) throws FHIRLexerException {
    return parseFhirPathToCanonicalNode(lexer, clause, requireParens).toString();
  }

  /**
   * As {@link #parseFhirPathToCanonical} but also returns the canonicalised AST
   * so callers can stash it in userdata for later evaluation. Storing the
   * stripped node is safe because Group is a pure passthrough wrapper in
   * FHIRPath evaluation.
   */
  private ExpressionNode parseFhirPathToCanonicalNode(FHIRLexer lexer, String clause, boolean requireParens) throws FHIRLexerException {
    ExpressionNode raw = fpe.parse(lexer);
    if (requireParens) {
      warnIfNonCanonicalFmlExpression(lexer, clause, raw);
    }
    return stripOuterGroup(raw);
  }

  private void warnIfNonCanonicalFmlExpression(FHIRLexer lexer, String clause, ExpressionNode raw) {
    if (raw == null) {
      return;
    }
    if (raw.getKind() != ExpressionNode.Kind.Group
        || raw.getInner() != null
        || raw.getOperation() != null) {
      // The FML grammar requires `<clause> ( fpExpression )`. The engine accepts
      // unparenthesised forms for backwards compatibility, but downstream strict
      // parsers (e.g. ANTLR-generated tooling) will reject them. Warn so authors
      // can update their source; output will be canonicalised regardless.
      log.warn("FML: '{}' clause at {} is not enclosed in parentheses; the FML grammar requires `{} ( ... )`. Output will be canonicalised.",
          clause, lexer.getCurrentLocation(), clause);
    }
  }

  public StructureMap parse(String text, String srcName) throws FHIRException {
    FHIRLexer lexer = new FHIRLexer(Utilities.stripBOM(text), srcName, true, true);
    if (lexer.done())
      throw lexer.error("Map Input cannot be empty");
    StructureMap result = new StructureMap();
    if (lexer.hasToken("map")) { 
      lexer.token("map");
      result.setUrl(lexer.readConstant("url"));
      lexer.token("=");
      result.setName(lexer.readConstant("name"));
      result.setDescription(lexer.getAllComments());
      result.setStatus(Enumerations.PublicationStatus.DRAFT);
    } 
    while (lexer.hasToken("///")) {
      lexer.next();
      String fid = lexer.takeDottedToken();
      lexer.token("=");
      switch (fid) {
      case "url" :
        result.setUrl(lexer.readConstant("url"));
        break;
      case "name" :
        result.setName(lexer.readConstant("name"));
        break;
      case "title" : 
        result.setTitle(lexer.readConstant("title"));
        break;
      case "version" :
        result.setVersion(lexer.readConstant("version"));
        break;
      case "description" : 
        result.setDescription(lexer.readMarkdown("description"));
        break;
      case "status" : 
        result.setStatus(Enumerations.PublicationStatus.fromCode(lexer.readConstant("status")));
        break;
      case "experimental" : 
        if (lexer.isStringConstant()) {
          result.setExperimental(lexer.readConstant("experimental").equals("true"));
        } else if (lexer.hasToken("true")) {
          lexer.token("true");
          result.setExperimental(true);
        } else {
          lexer.token("false");
          result.setExperimental(false);
        }
        break;
      default:
        lexer.readConstant("nothing");
        // nothing
      }
    }
    if (!result.hasId() && result.hasName()) {
      String id = Utilities.makeId(result.getName());
      if (!Utilities.noString(id)) {
        result.setId(id);
      }
    }
    if (!result.hasStatus()) {
      result.setStatus(Enumerations.PublicationStatus.DRAFT);
    }
    if (!result.hasDescription() && result.hasTitle()) {
      result.setDescription(result.getTitle());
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

    return result;
  }

  
  private void parseConceptMap(StructureMap result, FHIRLexer lexer) throws FHIRLexerException {
    ConceptMap map = new ConceptMap();
    map.addFormatCommentsPre(lexer.getComments());
    lexer.token("conceptmap");
    String id = lexer.readConstant("map id");
    if (id.startsWith("#"))
      throw lexer.error("Concept Map identifier must start with #");
    map.setId(id);
    map.setStatus(result.getStatus()); // Just use the status of the SMap itself
    result.getContainedList().add(map);
    lexer.token("{");
    //	  lexer.token("source");
    //	  map.setSource(new UriType(lexer.readConstant("source")));
    //	  lexer.token("target");
    //	  map.setSource(new UriType(lexer.readConstant("target")));
    Map<String, String> prefixes = new HashMap<String, String>();
    while (lexer.hasToken("prefix")) {
      lexer.token("prefix");
      String n = lexer.take();
      lexer.token("=");
      String v = lexer.readConstant("prefix url");
      prefixes.put(n, v);
    }
    while (lexer.hasToken("unmapped")) {
      List<String> comments = lexer.cloneComments();
      lexer.token("unmapped");
      lexer.token("for");
      String n = readPrefix(prefixes, lexer);
      ConceptMap.ConceptMapGroupComponent g = getGroup(map, n, null);
      g.addFormatCommentsPre(comments);
      lexer.token("=");
      String v = lexer.take();
      if (v.equals("provided")) {
        g.getUnmapped().setMode(ConceptMap.ConceptMapGroupUnmappedMode.USESOURCECODE);
      } else
        throw lexer.error("Only unmapped mode PROVIDED is supported at this time");
    }
    while (!lexer.hasToken("}")) {
      List<String> comments = lexer.cloneComments();
      String srcs = readPrefix(prefixes, lexer);
      lexer.token(":");
      String sc = lexer.getCurrent().startsWith("\"") ? lexer.readConstant("code") : lexer.take();
      Enumerations.ConceptMapRelationship rel = readRelationship(lexer);
      String tgts = readPrefix(prefixes, lexer);
      ConceptMap.ConceptMapGroupComponent g = getGroup(map, srcs, tgts);
      ConceptMap.SourceElementComponent e = g.addElement();
      e.addFormatCommentsPre(comments);
      e.setCode(sc);
      if (e.getCode().startsWith("\"")) {
        e.setCode(lexer.processConstant(e.getCode()));
      }
      ConceptMap.TargetElementComponent tgt = e.addTarget();
      tgt.setRelationship(rel);
      lexer.token(":");
      tgt.setCode(lexer.take());
      if (tgt.getCode().startsWith("\"")) {
        tgt.setCode(lexer.processConstant(tgt.getCode()));
      }
      // tgt.setComment(lexer.getAllComments());
    }
    map.addFormatCommentsPost(lexer.getComments());
    lexer.token("}");
  }

 

  private ConceptMap.ConceptMapGroupComponent getGroup(ConceptMap map, String srcs, String tgts) {
    for (ConceptMap.ConceptMapGroupComponent grp : map.getGroupList()) {
      if (grp.getSource().equals(srcs))
        if (!grp.hasTarget() || tgts == null || tgts.equals(grp.getTarget())) {
          if (!grp.hasTarget() && tgts != null)
            grp.setTarget(tgts);
          return grp;
        }
    }
    ConceptMap.ConceptMapGroupComponent grp = map.addGroup();
    grp.setSource(srcs);
    grp.setTarget(tgts);
    return grp;
  }
  
 

  private String readPrefix(Map<String, String> prefixes, FHIRLexer lexer) throws FHIRLexerException {
    String prefix = lexer.take();
    if (!prefixes.containsKey(prefix))
      throw lexer.error("Unknown prefix '" + prefix + "'");
    return prefixes.get(prefix);
  }


  private Enumerations.ConceptMapRelationship readRelationship(FHIRLexer lexer) throws FHIRLexerException {
    String token = lexer.take();
    if (token.equals("-"))
      return Enumerations.ConceptMapRelationship.RELATEDTO;
    if (token.equals("=="))
      return Enumerations.ConceptMapRelationship.EQUIVALENT;
    if (token.equals("!="))
      return Enumerations.ConceptMapRelationship.NOTRELATEDTO;
    if (token.equals("<="))
      return Enumerations.ConceptMapRelationship.SOURCEISNARROWERTHANTARGET;
    if (token.equals(">="))
      return Enumerations.ConceptMapRelationship.SOURCEISBROADERTHANTARGET;
    throw lexer.error("Unknown relationship token '" + token + "'");
  }


  private void parseUses(StructureMap result, FHIRLexer lexer) throws FHIRException {
    // Capture any comments that appeared on the lines IMMEDIATELY before this
    // `uses` keyword. This mirrors how parseGroup treats pre-group comments and
    // makes `// doc \n uses "..." as source` populate structure.documentation
    // in addition to the inline `uses "..." as source // doc` form.
    String preComment = lexer.getAllComments();
    lexer.token("uses");
    StructureMap.StructureMapStructureComponent st = result.addStructure();
    st.setUrl(lexer.readConstant("url"));
    if (lexer.hasToken("alias")) {
      lexer.token("alias");
      st.setAlias(lexer.take());
    }
    if (!Utilities.noString(preComment)) {
      st.setDocumentation(preComment);
    }
    lexer.token("as");
    String doco;
    if (lexer.getCurrent().equals("source")) {
      st.setMode(StructureMap.StructureMapModelModeVS.SOURCE);
      doco = lexer.tokenWithTrailingComment("source");
    } else if (lexer.getCurrent().equals("queried")) {
      st.setMode(StructureMap.StructureMapModelModeVS.QUERIED);
      doco = lexer.tokenWithTrailingComment("queried");
    } else if (lexer.getCurrent().equals("target")) {
      st.setMode(StructureMap.StructureMapModelModeVS.TARGET);
      doco = lexer.tokenWithTrailingComment("target");
    } else if (lexer.getCurrent().equals("produced")) {
      st.setMode(StructureMap.StructureMapModelModeVS.PRODUCED);
      doco = lexer.tokenWithTrailingComment("produced");
    } else {
      throw lexer.error("Found '"+lexer.getCurrent()+"' expecting 'source', 'queried', 'target' or 'produced'");
    }
    if (doco != null) {
      st.getFormatCommentsPost().add(doco);
    }
  }
  
  

  private void parseImports(StructureMap result, FHIRLexer lexer) throws FHIRException {
    lexer.token("imports");
    result.addImport(lexer.readConstant("url"));
    lexer.skipToken(";");
  }

  private void parseConst(StructureMap result, FHIRLexer lexer) throws FHIRException {
    lexer.token("let");
    StructureMap.StructureMapConstComponent cmp = result.addConst();
    cmp.setName(lexer.take());
    lexer.token("=");
    // `let` does not require parens in the grammar, so no warning — just canonicalise.
    cmp.setValue(parseFhirPathToCanonical(lexer, "let", false));
    lexer.skipToken(";");
  }

  private void parseGroup(StructureMap result, FHIRLexer lexer) throws FHIRException {
    String comment = lexer.getAllComments();
    lexer.token("group");
    StructureMap.StructureMapGroupComponent group = result.addGroup();
    if (comment != null) {
      group.setDocumentation(comment);
    }
    boolean newFmt = false;
    if (lexer.hasToken("for")) {
      lexer.token("for");
      if ("type".equals(lexer.getCurrent())) {
        lexer.token("type");
        lexer.token("+");
        lexer.token("types");
        group.setTypeMode(StructureMap.StructureMapGroupTypeModeVS.TYPEANDTYPES);
      } else {
        lexer.token("types");
        group.setTypeMode(StructureMap.StructureMapGroupTypeModeVS.TYPES);
      }
    }
    group.setName(lexer.take());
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
      group.setExtends(lexer.take());
    }
    if (newFmt) {
      if (lexer.hasToken("<")) {
        lexer.token("<");
        lexer.token("<");
        if (lexer.hasToken("types")) {
          group.setTypeMode(StructureMap.StructureMapGroupTypeModeVS.TYPES);
          lexer.token("types");
        } else {
          lexer.token("type");
          lexer.token("+");
          group.setTypeMode(StructureMap.StructureMapGroupTypeModeVS.TYPEANDTYPES);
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
        parseRule(result, group.getRuleList(), lexer, true, 1);
      }
    } else {
      while (lexer.hasToken("input"))
        parseInput(group, lexer, false);
      while (!lexer.hasToken("endgroup")) {
        if (lexer.done())
          throw lexer.error("premature termination expecting 'endgroup'");
        parseRule(result, group.getRuleList(), lexer, false, 1);
      }
    }
    group.addFormatCommentsPost(lexer.getComments());
    lexer.next();
    if (newFmt && lexer.hasToken(";"))
      lexer.next();
  }

 
  
  private void parseInput(StructureMap.StructureMapGroupComponent group, FHIRLexer lexer, boolean newFmt) throws FHIRException {
    StructureMap.StructureMapGroupInputComponent input = group.addInput();
    if (newFmt) {
      input.setMode(StructureMap.StructureMapInputModeVS.fromCode(lexer.take()));
    } else
      lexer.token("input");
    input.setName(lexer.take());
    if (lexer.hasToken(":")) {
      lexer.token(":");
      input.setType(lexer.take());
    }
    if (!newFmt) {
      lexer.token("as");
      input.setMode(StructureMap.StructureMapInputModeVS.fromCode(lexer.take()));
      input.setDocumentation(lexer.getAllComments());
      lexer.skipToken(";");
    }
  }


  // The deepest nesting of rules (rule ... then { rule ... then { ... } }) that is read: the same limit as FmlParser has.
  // The rules are parsed, and then worked on, by recursion, so without a limit deeply nested rules end in a StackOverflowError
  private static final int MAX_RULE_NESTING = 250;

  private void parseRule(StructureMap map, List<StructureMap.StructureMapGroupRuleComponent> list, FHIRLexer lexer, boolean newFmt, int depth) throws FHIRException {
    if (depth > MAX_RULE_NESTING) {
      throw lexer.error("The rules are nested too deeply (more than " + MAX_RULE_NESTING + " levels)");
    }
    StructureMap.StructureMapGroupRuleComponent rule = new StructureMap.StructureMapGroupRuleComponent();
    if (!newFmt) {
      rule.setName(lexer.takeDottedToken());
      lexer.token(":");
      lexer.token("for");
    } else {
      if (lexer.hasComments()) {
        rule.setDocumentation(lexer.getAllComments());
      }
    }
    list.add(rule);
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

    if (lexer.hasToken(":")) {
      lexer.take();
      // Batch form that will produce a list of simple rules, comma separated ("Simple Form: Identity Transform" heading in the specification)
      // https://hl7.org/fhir/R5/mapping-language.html#simple
      // Each generated rule is filled with the same executable shape that the
      // non-batch isSimpleSyntax branch produces (vvv on both sides, CREATE on
      // target, no params) so the transformer's "simple inferred, map by type"
      // fallback in executeRule recognizes them. Without this, batch rules were
      // structurally bare and silently no-op at runtime.
      Queue<String> elements = new ArrayDeque<String>();
      String elementName = lexer.take();
      rule.getSourceFirstRep().addElement(elementName);
      rule.getSourceFirstRep().setVariable(AUTO_VAR_NAME);
      rule.getTargetFirstRep().addElement(elementName);
      rule.getTargetFirstRep().setVariable(AUTO_VAR_NAME);
      rule.getTargetFirstRep().setTransform(StructureMap.StructureMapTransformVS.CREATE);
      while (lexer.hasToken(",")) {
        lexer.token(",");
        elements.add(lexer.take());
      }

      // Optionally followed by an explicit ruleName. Each rule produced by this
      // batch (including the first) is named `makeId(ruleName + element)`. When
      // the source omits the ruleName the BATCH_IDENTITY_UNNAMED_NAME sentinel
      // is used as the prefix so the renderer can distinguish a batch from a
      // run of singly-written `src.x -> tgt.x;` rules (which carry the bare
      // element name with no prefix). The render side strips the sentinel back
      // out when emitting the compact form.
      String ruleName = null;
      if (lexer.isConstant()) {
        if (lexer.isStringConstant()) {
          ruleName = fixName(lexer.readConstant("ruleName"));
        } else {
          ruleName = lexer.take();
        }
      }
      String namePrefix = ruleName != null ? ruleName : BATCH_IDENTITY_UNNAMED_NAME;
      rule.setName(Utilities.makeId(namePrefix + elementName));
      String doco = lexer.tokenWithTrailingComment(";");
      if (doco != null) {
        rule.getFormatCommentsPost().add(doco);
      }

      // Now scan the list of elements and create new rules for each
      String sourceContext = rule.getSourceFirstRep().getContext();
      String targetContext = rule.getTargetFirstRep().getContext();
      for (String element : elements) {
        StructureMap.StructureMapGroupRuleComponent newRule = new StructureMap.StructureMapGroupRuleComponent();
        list.add(newRule);
        newRule.setName(Utilities.makeId(namePrefix + element));
        newRule.getSourceFirstRep().setContext(sourceContext);
        newRule.getSourceFirstRep().addElement(element);
        newRule.getSourceFirstRep().setVariable(AUTO_VAR_NAME);
        newRule.getTargetFirstRep().setContext(targetContext);
        newRule.getTargetFirstRep().addElement(element);
        newRule.getTargetFirstRep().setVariable(AUTO_VAR_NAME);
        newRule.getTargetFirstRep().setTransform(StructureMap.StructureMapTransformVS.CREATE);
      }

    } else {

      if (lexer.hasToken("then")) {
        lexer.token("then");
        if (lexer.hasToken("{")) {
          lexer.token("{");
          while (!lexer.hasToken("}")) {
            if (lexer.done())
              throw lexer.error("premature termination expecting '}' in nested group");
            parseRule(map, rule.getRuleList(), lexer, newFmt, depth + 1);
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
        rule.getSourceFirstRep().setVariable(AUTO_VAR_NAME);
        rule.getTargetFirstRep().setVariable(AUTO_VAR_NAME);
        rule.getTargetFirstRep().setTransform(StructureMap.StructureMapTransformVS.CREATE); // with no parameter - e.g. imply what is to be created
        // no dependencies - imply what is to be done based on types
      }
      if (newFmt) {
        if (lexer.isConstant()) {
          if (lexer.isStringConstant()) {
            rule.setName(fixName(lexer.readConstant("ruleName")));
          } else {
            rule.setName(lexer.take());
          }
        } else {
          if (rule.getSourceList().size() != 1 || !rule.getSourceFirstRep().hasElement() && exceptionsForChecks )
            throw lexer.error("Complex rules must have an explicit name");
          // Auto-generate a custom rule name
          if (rule.getSourceFirstRep().hasType())
            rule.setName(StructureMapUtilities.elementPath(rule.getSourceFirstRep().getElementList()) + Utilities.capitalize(rule.getSourceFirstRep().getType()));
          else
            rule.setName(StructureMapUtilities.elementPath(rule.getSourceFirstRep().getElementList()));
        }
        String doco = lexer.tokenWithTrailingComment(";");
        if (doco != null) {
          rule.getFormatCommentsPost().add(doco);
        }
      }
    }
  }

  /** Remove characters that are not supported in the name: - */
  private String fixName(String c) {
    return c.replace("-", "");
  }

  private boolean isSimpleSyntax(StructureMap.StructureMapGroupRuleComponent rule) {
    return
      (rule.getSourceList().size() == 1 && rule.getSourceFirstRep().hasContext() && rule.getSourceFirstRep().hasElement() && !rule.getSourceFirstRep().hasVariable()) &&
        (rule.getTargetList().size() == 1 && rule.getTargetFirstRep().hasContext() && rule.getTargetFirstRep().hasElement() && !rule.getTargetFirstRep().hasVariable() && !rule.getTargetFirstRep().hasParameter()) &&
        (rule.getDependentList().size() == 0 && rule.getRuleList().size() == 0);
  }


 
  private void parseRuleReference(StructureMap.StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRLexerException {
    StructureMap.StructureMapGroupRuleDependentComponent ref = rule.addDependent();
    ref.setName(lexer.take());
    lexer.token("(");
    boolean done = false;
    while (!done) {
      parseParameter(ref, lexer);
      done = !lexer.hasToken(",");
      if (!done)
        lexer.next();
    }
    lexer.token(")");
  }

 
  private void parseSource(StructureMap.StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRException {
    StructureMap.StructureMapGroupRuleSourceComponent source = rule.addSource();
    source.setContext(lexer.take());
    if (source.getContext().equals("search") && lexer.hasToken("(")) {
      source.setContext("@search");
      lexer.take();
      // Outer `(` already consumed above, so the FML grammar's required parens are
      // structurally present. Canonicalise to collapse any redundant inner wrapping.
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "@search", false);
      source.setUserData(MAP_SEARCH_EXPRESSION, node);
      source.addElement(node.toString());
      lexer.token(")");
    } else {
      while (lexer.hasToken(".")) {
        lexer.token(".");
        source.addElement(readAsStringOrProcessedConstant(lexer.take(), lexer));
      }
    }
    if (lexer.hasToken(":")) {
      // type and cardinality
      lexer.token(":");
      source.setType(lexer.takeDottedToken());
    }
    if (Utilities.isInteger(lexer.getCurrent())) {
      source.setMin(lexer.takeInt());
      lexer.token("..");
      source.setMax(lexer.take());
    }
    if (lexer.hasToken("default")) {
      lexer.token("default");
      if (lexer.hasToken("(")) {
        lexer.token("(");
        // Outer `(` already consumed above. Canonicalise the inner expression.
        source.setDefaultValue(parseFhirPathToCanonical(lexer, "default", false));
        lexer.token(")");
      } else {
        // legacy double-quoted format: convert to single-quoted FHIRPath string literal
        String s = lexer.readConstant("default value");
        source.setDefaultValue("'" + Utilities.escapeFhirPathString(s) + "'");
      }
    }
    if (Utilities.existsInList(lexer.getCurrent(), "first", "last", "not_first", "not_last", "only_one"))
      source.setListMode(StructureMap.StructureMapSourceListModeVS.fromCode(lexer.take()));

    if (lexer.hasToken("as")) {
      lexer.take();
      source.setVariable(lexer.take());
    }
    if (lexer.hasToken("where")) {
      lexer.take();
      // Grammar requires `where ( ... )`; warn on unparenthesised input and canonicalise.
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "where", true);
      source.setUserData(MAP_WHERE_EXPRESSION, node);
      source.setCondition(node.toString());
    }
    if (lexer.hasToken("check")) {
      lexer.take();
      // Grammar requires `check ( ... )`; warn on unparenthesised input and canonicalise.
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "check", true);
      source.setUserData(MAP_WHERE_CHECK, node);
      source.setCheck(node.toString());
    }
    if (lexer.hasToken("log")) {
      lexer.take();
      // Grammar requires `log ( ... )`; warn on unparenthesised input and canonicalise.
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "log", true);
      source.setUserData(MAP_WHERE_LOG, node);
      source.setLogMessage(node.toString());
    }
  }

  private String readAsStringOrProcessedConstant(String s, FHIRLexer lexer) throws FHIRLexerException {
    if (s.startsWith("\"") || s.startsWith("`"))
      return lexer.processConstant(s);
    else
      return s;
  }
 
  private void parseTarget(StructureMap.StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRException {
    StructureMap.StructureMapGroupRuleTargetComponent target = rule.addTarget();
    String start = lexer.take();
    if (lexer.hasToken(".")) {
      target.setContext(start);
      start = null;
      while (lexer.hasToken(".")) {
        lexer.token(".");
        target.addElement(readAsStringOrProcessedConstant(lexer.take(), lexer));
      }
    } 
    String name;
    boolean isConstant = false;
    if (lexer.hasToken("=")) {
      if (start != null)
        target.setContext(start);
      lexer.token("=");
      isConstant = lexer.isConstant();
      name = lexer.take();
    } else
      name = start;

    if ("(".equals(name)) {
      // inline fluentpath expression — outer `(` already consumed as `name`.
      target.setTransform(StructureMap.StructureMapTransformVS.EVALUATE);
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "evaluate", false);
      target.setUserData(MAP_EXPRESSION, node);
      target.addParameter().setValue(new StringType(node.toString()));
      lexer.token(")");
    } else if (lexer.hasToken("(")) {
      target.setTransform(StructureMap.StructureMapTransformVS.fromCode(name));
      lexer.token("(");
      if (target.getTransform() == StructureMap.StructureMapTransformVS.EVALUATE) {
        parseParameter(target, lexer);
        lexer.token(",");
        ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "evaluate", false);
        if (node != null) {
          target.setUserData(MAP_EXPRESSION, node);
          target.addParameter().setValue(new StringType(node.toString()));
        }
      } else {
        while (!lexer.hasToken(")")) {
          parseParameter(target, lexer);
          if (!lexer.hasToken(")"))
            lexer.token(",");
        }
      }
      lexer.token(")");
    } else if (name != null) {
      if (target.getContext() != null) {
        target.setTransform(StructureMap.StructureMapTransformVS.COPY);
        if (!isConstant) {
          String id = name;
          while (lexer.hasToken(".")) {
            id = id + lexer.take() + lexer.take();
          }
          target.addParameter().setValue(new IdType(id));
        } else
          target.addParameter().setValue(readConstant(name, lexer));
      } else {
        target.setContext(name);
      }
    }
    if (lexer.hasToken("as")) {
      lexer.take();
      target.setVariable(lexer.take());
    }
    if (Utilities.existsInList(lexer.getCurrent(), "first", "last", "share", "single")) {
      String mode = lexer.getCurrent();
      lexer.next();
      if (mode.equals("share")) {
        target.addListMode(StructureMap.StructureMapTargetListModeVS.SHARE);
        if (lexer.done() || Utilities.existsInList(lexer.getCurrent(), ";", ",", "then", "}", "first", "last", "share", "single")) {
          throw lexer.error("'share' target list mode requires a listRuleId (e.g. 'share myId')");
        }
        target.setListRuleId(lexer.take());
      } else if (mode.equals("first")) {
        target.addListMode(StructureMap.StructureMapTargetListModeVS.FIRST);
      } else if (mode.equals("last")) {
        target.addListMode(StructureMap.StructureMapTargetListModeVS.LAST);
      } else { // "single"
        target.addListMode(StructureMap.StructureMapTargetListModeVS.SINGLE);
      }
      if (Utilities.existsInList(lexer.getCurrent(), "first", "last", "share", "single")) {
        throw lexer.error("only one list mode is permitted on a target");
      }
    }
  }

 
  private void parseParameter(StructureMap.StructureMapGroupRuleDependentComponent ref, FHIRLexer lexer) throws FHIRLexerException, FHIRFormatError {
    if (!lexer.isConstant()) {
      ref.addParameter().setValue(new IdType(lexer.take()));
    } else if (lexer.isStringConstant())
      ref.addParameter().setValue(new StringType(lexer.readConstant("??")));
    else {
      ref.addParameter().setValue(readConstant(lexer.take(), lexer));
    }
  }

  private void parseParameter(StructureMap.StructureMapGroupRuleTargetComponent target, FHIRLexer lexer) throws FHIRLexerException, FHIRFormatError {
    DataType value;
    if (!lexer.isConstant()) {
      value = new IdType(lexer.take());
    } else if (lexer.isStringConstant())
      value = new StringType(lexer.readConstant("??"));
    else {
      value = readConstant(lexer.take(), lexer);
    }
    target.addParameter().setValue(value);
    if (target.getTransform() == StructureMap.StructureMapTransformVS.TRANSLATE && target.getParameterList().size() == 2
        && value instanceof StringType && value.primitiveValue().startsWith("#")) {
      value.addExtension(ExtensionDefinitions.EXT_REFERENCES_CONTAINED,
          new Reference().setReference(value.primitiveValue()));
    }
  }

 
  private DataType readConstant(String s, FHIRLexer lexer) throws FHIRLexerException {
    if (Utilities.isInteger(s))
      return new IntegerType(s);
    else if (Utilities.isDecimal(s, false))
      return new DecimalType(s);
    else if (Utilities.existsInList(s, "true", "false"))
      return new BooleanType(s.equals("true"));
    else
      return new StringType(lexer.processConstant(s));
  }


  /**
   * The definition of the type the map creates: see {@link #getModelType}
   */
  public StructureDefinition getTargetType(StructureMap map) throws FHIRException {
    return getModelType(map, StructureMapInputModeVS.TARGET, StructureMap.StructureMapModelModeVS.TARGET);
  }

  /**
   * The definition of the type the map reads: see {@link #getModelType}
   */
  public StructureDefinition getSourceType(StructureMap map) throws FHIRException {
    return getModelType(map, StructureMapInputModeVS.SOURCE, StructureMap.StructureMapModelModeVS.SOURCE);
  }

  /**
   * The definition for the type of the first group's (single) source or target input.
   * <p>
   * If the input declares a type, that is (in order): the 'uses' with that alias; an unaliased 'uses'
   * whose definition has that name; the type definition for it (a core type name or a URL); the one
   * StructureDefinition with that name (an error if several have it). Names are case-sensitive, as
   * they are in FML.
   * <p>
   * If the input has no type, or nothing matched, it's the 'uses' declared for that mode, if there's
   * only one
   */
  public StructureDefinition getModelType(StructureMap map, StructureMapInputModeVS inputMode, StructureMap.StructureMapModelModeVS modelMode) throws FHIRException {
    String label = inputMode.toCode();
    if (map.getGroupList().isEmpty())
      throw new FHIRException("Unable to determine the " + label + " type: map " + map.getUrl() + " has no groups");
    StructureMap.StructureMapGroupInputComponent input = null;
    for (StructureMap.StructureMapGroupInputComponent gp : map.getGroupFirstRep().getInputList()) {
      if (gp.getMode() == inputMode) {
        if (input != null)
          throw new FHIRException("Multiple " + label + " inputs found in the first group of map " + map.getUrl());
        input = gp;
      }
    }
    String type = input == null ? null : input.getType();
    List<StructureMap.StructureMapStructureComponent> uses = new ArrayList<>();
    for (StructureMap.StructureMapStructureComponent u : map.getStructureList()) {
      if (u.getMode() == modelMode)
        uses.add(u);
    }

    if (type != null) {
      for (StructureMap.StructureMapStructureComponent u : uses) {
        if (u.hasAlias() && u.getAlias().equals(type))
          return fetchUses(map, u, label);
      }
      for (StructureMap.StructureMapStructureComponent u : uses) {
        if (!u.hasAlias()) {
          StructureDefinition sd = worker.fetchResource(StructureDefinition.class, u.getUrl(), ExtensionUtilities.getVersionResolutionRules(u.getUrlElement()));
          if (sd != null && type.equals(sd.getName()))
            return sd;
        }
      }
      StructureDefinition sd = worker.fetchTypeDefinition(type);
      if (sd != null)
        return sd;
      List<StructureDefinition> named = new ArrayList<>();
      for (StructureDefinition t : worker.fetchResourcesByType(StructureDefinition.class)) {
        if (type.equals(t.getName()))
          named.add(t);
      }
      if (named.size() == 1)
        return named.get(0);
      if (named.size() > 1) {
        CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
        for (StructureDefinition t : named)
          b.append(t.getVersionedUrl());
        throw new FHIRException("The " + label + " type '" + type + "' in map " + map.getUrl() + " is ambiguous: it is the name of " + named.size() + " StructureDefinitions (" + b + ")");
      }
    }
    if (uses.size() == 1)
      return fetchUses(map, uses.get(0), label);
    if (type != null)
      throw new FHIRException("Unable to find a StructureDefinition for the " + label + " type '" + type + "' in map " + map.getUrl());
    if (uses.isEmpty())
      throw new FHIRException("No " + label + " types found in map " + map.getUrl());
    throw new FHIRException("Multiple " + label + " types found in map " + map.getUrl() + ", and the first group does not say which one it uses");
  }

  private StructureDefinition fetchUses(StructureMap map, StructureMap.StructureMapStructureComponent uses, String label) {
    StructureDefinition sd = worker.fetchResource(StructureDefinition.class, uses.getUrl(), ExtensionUtilities.getVersionResolutionRules(uses.getUrlElement()));
    if (sd == null)
      throw new FHIRException("Unable to find the " + label + " type " + uses.getUrl() + " referenced from map " + map.getUrl());
    return sd;
  }

  private void log(String cnt) {
    if (debug) {
      if (getServices() != null)
        getServices().log(cnt);
    }
    log.debug(cnt);
  }

  /**
   * Given an item, return all the children that conform to the pattern described in name
   * <p>
   * Possible patterns:
   * - a simple name (which may be the base of a name with [] e.g. value[x])
   * - a name with a type replacement e.g. valueCodeableConcept
   * - * which means all children
   * - ** which means all descendents
   *
   * @param item
   * @param name
   * @param result
   * @throws FHIRException
   */
  protected void getChildrenByName(Base item, String name, List<Base> result) throws FHIRException {
    if (!(item instanceof Element)) {
      org.hl7.fhir.model.Property property = item.getNamedProperty(name, false);
      if (property != null && property.getName().endsWith("[x]")) {
        String baseName = property.getName().replace("[x]", "");
        for (Base value : property.getValues()) {
          if (value != null && (name.equals(baseName) || name.equals(property.getName())
              || name.equals(baseName + Utilities.capitalize(value.fhirType())))) {
            result.add(value);
          }
        }
        return;
      }
    }
    for (Base v : item.getChildValues(name, true))
      if (v != null)
        result.add(v);
  }

  /** the most deeply groups can call each other in a transform (each call of a group from a rule is one level) */
  public static final int MAX_GROUP_DEPTH = 500;
  /** the longest a transform can take (ms), including the FHIRPath it runs; 0 or less is no limit */
  private long maxExecutionMillis = org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_MILLIS;
  /**
   * the most rules a transform can run: a map can call groups recursively, and one that calls two of them each time
   * goes exponential, and runs out of memory long before it runs out of time. 0 or less is no limit
   */
  private long maxRules = 1000000;

  public long getMaxExecutionMillis() {
    return maxExecutionMillis;
  }

  public void setMaxExecutionMillis(long maxExecutionMillis) {
    this.maxExecutionMillis = maxExecutionMillis;
  }

  public long getMaxRules() {
    return maxRules;
  }

  public void setMaxRules(long maxRules) {
    this.maxRules = maxRules;
  }

  /** the budget for a transform */
  private org.hl7.fhir.utilities.ExecutionLimits makeExecutionLimits() {
    return new org.hl7.fhir.utilities.ExecutionLimits(maxExecutionMillis, MAX_GROUP_DEPTH, org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_ITEMS,
        org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_STRING_LENGTH, maxRules);
  }

  /** before each rule: the transform mustn't be out of time, or have run too many rules */
  /** the transform mustn't be out of time (as each item a rule's source finds is processed) */
  private void checkTime(Variables vars) throws FHIRException {
    org.hl7.fhir.utilities.ExecutionLimits limits = vars.getExecutionLimits();
    if (limits != null && limits.isOutOfTime()) {
      throw new FHIRException("The transform didn't finish within " + limits.maxSeconds() + " seconds");
    }
  }

  /** a string a transform made (append) mustn't be too long: append(v, v) doubles it, rule after rule */
  private void checkLength(Variables vars, int length) throws FHIRException {
    org.hl7.fhir.utilities.ExecutionLimits limits = vars.getExecutionLimits();
    if (limits != null && limits.isTooLong(length)) {
      throw new FHIRException("The transform made a string of more than " + limits.getMaxStringLength() + " characters");
    }
  }

  private void checkRule(Variables vars) throws FHIRException {
    org.hl7.fhir.utilities.ExecutionLimits limits = vars.getExecutionLimits();
    if (limits == null) {
      return;
    }
    if (limits.isOutOfTime()) {
      throw new FHIRException("The transform didn't finish within " + limits.maxSeconds() + " seconds");
    }
    if (!limits.step()) {
      throw new FHIRException("The transform ran more than " + limits.getMaxSteps() + " rules (groups calling groups too many times?)");
    }
  }

  public void transform(Object appInfo, Base source, StructureMap map, Base target) throws FHIRException {
    TransformContext context = new TransformContext(appInfo);
    log("Start Transform " + map.getUrl());
    StructureMap.StructureMapGroupComponent g = map.getGroupList().get(0);

    Variables vars = new Variables(makeExecutionLimits());
    vars.add(VariableMode.INPUT, getInputName(g, StructureMap.StructureMapInputModeVS.SOURCE, "source"), source);
    if (target != null)
      vars.add(VariableMode.OUTPUT, getInputName(g, StructureMap.StructureMapInputModeVS.TARGET, "target"), target);
    else if (getInputName(g, StructureMap.StructureMapInputModeVS.TARGET, null) != null) {
      String type = getInputType(g, StructureMap.StructureMapInputModeVS.TARGET);
      throw new FHIRException("not handled yet: creating a type of " + type);
    }

    executeGroup("", context, map, vars, g, true);
    if (target instanceof Element)
      ((Element) target).sort();
  }

  private String getInputType(StructureMap.StructureMapGroupComponent g, StructureMap.StructureMapInputModeVS mode) {
    String type = null;
    for (StructureMap.StructureMapGroupInputComponent inp : g.getInputList()) {
      if (inp.getMode() == mode)
        if (type != null)
          throw new DefinitionException("This engine does not support multiple source inputs");
        else
          type = inp.getType();
    }
    return type;
  }

  private String getInputName(StructureMap.StructureMapGroupComponent g, StructureMap.StructureMapInputModeVS mode, String def) throws DefinitionException {
    String name = null;
    for (StructureMap.StructureMapGroupInputComponent inp : g.getInputList()) {
      if (inp.getMode() == mode)
        if (name != null)
          throw new DefinitionException("This engine does not support multiple source inputs");
        else
          name = inp.getName();
    }
    return name == null ? def : name;
  }

  private void executeGroup(String indent, TransformContext context, StructureMap map, Variables vars, StructureMap.StructureMapGroupComponent group, boolean atRoot) throws FHIRException {
    org.hl7.fhir.utilities.ExecutionLimits limits = vars.getExecutionLimits();
    if (limits != null && !limits.enter()) {
      throw new FHIRException("The transform's groups call each other too deeply (more than " + limits.getMaxDepth() + " levels)");
    }
    try {
      executeGroupInner(indent, context, map, vars, group, atRoot);
    } finally {
      if (limits != null) {
        limits.exit();
      }
    }
  }

  private void executeGroupInner(String indent, TransformContext context, StructureMap map, Variables vars, StructureMap.StructureMapGroupComponent group, boolean atRoot) throws FHIRException {
    // constants belong to the map that declares them: a group runs with its own map's constants,
    // whichever map it was called from, and the caller's are restored when it returns
    StructureMapConstantResolver callerConstants = vars.getConstants();
    vars.setConstants(context.getConstants(map, fpe));
    try {
      log(indent + "Group : " + group.getName() + "; vars = " + vars.summary());
      // todo: check inputs
      if (group.hasExtends()) {
        ResolvedGroup rg = resolveGroupReference(map, group, group.getExtends());
        executeGroup(indent + " ", context, rg.getTargetMap(), vars, rg.getTargetGroup(), false);
      }

      for (StructureMap.StructureMapGroupRuleComponent r : group.getRuleList()) {
        executeRule(indent + "  ", context, map, vars, group, r, atRoot);
      }
    } finally {
      vars.setConstants(callerConstants);
    }
  }

  private void executeRule(String indent, TransformContext context, StructureMap map, Variables vars, StructureMap.StructureMapGroupComponent group, StructureMap.StructureMapGroupRuleComponent rule, boolean atRoot) throws FHIRException {
    checkRule(vars);
    log(indent + "rule : " + rule.getName() + "; vars = " + vars.summary());
    Variables srcVars = vars.copy();
    if (rule.getSourceList().size() != 1)
      throw new FHIRException("Rule \"" + rule.getName() + "\": multiple sources not handled yet");
    List<Variables> source = processSource(rule.getName(), context, srcVars, rule.getSourceList().get(0), map.getUrl(), indent);
    if (source != null) {
      for (Variables v : source) {
        checkTime(vars);
        for (StructureMap.StructureMapGroupRuleTargetComponent t : rule.getTargetList()) {
          processTarget(map.getName()+"|"+group.getName()+"|"+rule.getName(), context, v, map, group, t, rule.getSourceList().size() == 1 ? rule.getSourceFirstRep().getVariable() : null, atRoot, vars);
        }
        if (rule.hasRule()) {
          for (StructureMap.StructureMapGroupRuleComponent childrule : rule.getRuleList()) {
            executeRule(indent + "  ", context, map, v, group, childrule, false);
          }
        } else if (rule.hasDependent()) {
          for (StructureMap.StructureMapGroupRuleDependentComponent dependent : rule.getDependentList()) {
            executeDependency(indent + "  ", context, map, v, group, dependent);
          }
        } else if (rule.getSourceList().size() == 1 && rule.getSourceFirstRep().hasVariable() && rule.getTargetList().size() == 1 && rule.getTargetFirstRep().hasVariable() && rule.getTargetFirstRep().getTransform() == StructureMap.StructureMapTransformVS.CREATE && !rule.getTargetFirstRep().hasParameter()) {
          // simple inferred, map by type
          if (debug) {
            log(v.summary());
          }
          Base src = v.get(VariableMode.INPUT, rule.getSourceFirstRep().getVariable());
          Base tgt = v.get(VariableMode.OUTPUT, rule.getTargetFirstRep().getVariable());
          String srcType = src.fhirType();
          String tgtType = tgt.fhirType();
          ResolvedGroup defGroup = resolveGroupByTypes(map, rule.getName(), group, srcType, tgtType);
          if (defGroup != null) {
            Variables vdef = new Variables(vars.getExecutionLimits());
            vdef.add(VariableMode.INPUT, defGroup.getTargetGroup().getInputList().get(0).getName(), src);
            vdef.add(VariableMode.OUTPUT, defGroup.getTargetGroup().getInputList().get(1).getName(), tgt);
            executeGroup(indent + "  ", context, defGroup.getTargetMap(), vdef, defGroup.getTargetGroup(), false);
          }
          else if (srcType.equals(tgtType))
          {
            // There's no group to call, and we didn't throw, so the types are the same, just copy the values over
            src.assignValues(tgt, Base.COPY_NOTHING);
          }
        }
      }
    }
  }

  private void executeDependency(String indent, TransformContext context, StructureMap map, Variables vin, StructureMap.StructureMapGroupComponent group, StructureMap.StructureMapGroupRuleDependentComponent dependent) throws FHIRException {
    ResolvedGroup rg = resolveGroupReference(map, group, dependent.getName());

    if (rg.getTargetGroup().getInputList().size() != dependent.getParameterList().size()) {
      throw new FHIRException("Rule '" + dependent.getName() + "' has " + rg.getTargetGroup().getInputList().size() + " but the invocation has " + dependent.getParameterList().size() + " variables");
    }
    Variables v = new Variables(vin.getExecutionLimits());
    for (int i = 0; i < rg.getTargetGroup().getInputList().size(); i++) {
      StructureMap.StructureMapGroupInputComponent input = rg.getTargetGroup().getInputList().get(i);
      StructureMap.StructureMapGroupRuleDependentParameterComponent rdp = dependent.getParameterList().get(i);
      String var = rdp.getValue().primitiveValue();
      VariableMode mode = input.getMode() == StructureMap.StructureMapInputModeVS.SOURCE ? VariableMode.INPUT : VariableMode.OUTPUT;
      Base vv = vin.get(mode, var);
      if (vv == null && mode == VariableMode.INPUT) //* once source, always source. but target can be treated as source at user convenient
        vv = vin.get(VariableMode.OUTPUT, var);
      if (vv == null)
        throw new FHIRException("Rule '" + dependent.getName() + "' " + mode.toString() + " variable '" + input.getName() + "' named as '" + var + "' has no value (vars = " + vin.summary() + ")");
      v.add(mode, input.getName(), vv);
    }
    executeGroup(indent + "  ", context, rg.getTargetMap(), v, rg.getTargetGroup(), false);
  }

  private String determineTypeFromSourceType(StructureMap map, StructureMap.StructureMapGroupComponent source, Base base, String[] types) throws FHIRException {
    String type = base.fhirType();
    String kn = "type^" + type;
    if (source.hasUserData(kn))
      return source.getUserString(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (matchesByType(map, grp, type)) {
        if (res.getTargetMap() == null) {
          res.setTargetMap(map);
          res.setTargetGroup(grp);
        } else
          throw new FHIRException("Multiple possible matches looking for default rule for '" + type + "'");
      }
    }
    if (res.getTargetMap() != null) {
      String result = getActualType(res.getTargetMap(), res.getTargetGroup().getInputList().get(1).getType());
      source.setUserData(kn, result);
      return result;
    }

    for (UriType imp : map.getImportList()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMap.StructureMapGroupComponent grp : impMap.getGroupList()) {
            if (matchesByType(impMap, grp, type)) {
              if (res.getTargetMap() == null) {
                res.setTargetMap(impMap);
                res.setTargetGroup(grp);
              } else
                throw new FHIRException("Multiple possible matches for default rule for '" + type + "' in " + res.getTargetMap().getUrl() + " (" + res.getTargetGroup().getName() + ") and " + impMap.getUrl() + " (" + grp.getName() + ")");
            }
          }
        }
      }
    }
    if (res.getTargetGroup() == null && Utilities.existsInList(type, types))
      return type;
    if (res.getTargetGroup() == null)
      throw new FHIRException("No matches found for default rule for '" + type + "' from " + map.getUrl());
    String result = getActualType(res.getTargetMap(), res.getTargetGroup().getInputList().get(1).getType()); // should be .getType, but R2...
    source.setUserData(kn, result);
    return result;
  }

  private List<StructureMap> findMatchingMaps(String value) {
    List<StructureMap> res = new ArrayList<StructureMap>();
    if (value.contains("*")) {
      for (StructureMap sm : worker.fetchResourcesByType(StructureMap.class)) {
        if (urlMatches(value, sm.getUrl())) {
          res.add(sm);
        }
      }
    } else {
      StructureMap sm = worker.fetchResource(StructureMap.class, value, VersionResolutionRules.defaultRule());
      if (sm != null)
        res.add(sm);
    }
    Set<String> check = new HashSet<String>();
    for (StructureMap sm : res) {
      if (check.contains(sm.getUrl()))
        throw new FHIRException("duplicate");
      else
        check.add(sm.getUrl());
    }
    return res;
  }

  private boolean urlMatches(String mask, String url) {
    return url.length() > mask.length() && url.startsWith(mask.substring(0, mask.indexOf("*"))) && url.endsWith(mask.substring(mask.indexOf("*") + 1));
  }

  private ResolvedGroup resolveGroupByTypes(StructureMap map, String ruleid, StructureMap.StructureMapGroupComponent source, String srcType, String tgtType) throws FHIRException {
    String kn = "types^" + srcType + ":" + tgtType;
    if (source.hasUserData(kn))
      return (ResolvedGroup) source.getUserData(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (matchesByType(map, grp, srcType, tgtType)) {
        if (res.getTargetMap() == null) {
          res.setTargetMap(map);
          res.setTargetGroup(grp);
        } else
          throw new FHIRException("Multiple possible matches looking for rule for '" + srcType + "/" + tgtType + "', from rule '" + ruleid + "'");
      }
    }

    // These are the same type, so we should be able to handle these directly.
    if (res.getTargetGroup() == null && srcType.equals(tgtType))
      return null;

    if (res.getTargetMap() != null) {
      source.setUserData(kn, res);
      return res;
    }

    for (UriType imp : map.getImportList()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMap.StructureMapGroupComponent grp : impMap.getGroupList()) {
            if (matchesByType(impMap, grp, srcType, tgtType)) {
              if (res.getTargetMap() == null) {
                res.setTargetMap(impMap);
                res.setTargetGroup(grp);
              } else
                throw new FHIRException("Multiple possible matches for rule for '" + srcType + "/" + tgtType + "' in " + res.getTargetMap().getUrl() + " and " + impMap.getUrl() + ", from rule '" + ruleid + "'");
            }
          }
        }
      }
    }
    if (res.getTargetGroup() == null)
      throw new FHIRException("No matches found for rule for '" + srcType + " to " + tgtType + "' from " + map.getUrl() + ", from rule '" + ruleid + "'");
    source.setUserData(kn, res);
    return res;
  }


  private boolean matchesByType(StructureMap map, StructureMap.StructureMapGroupComponent grp, String type) throws FHIRException {
    if (grp.getTypeMode() != StructureMap.StructureMapGroupTypeModeVS.TYPEANDTYPES)
      return false;
    if (grp.getInputList().size() != 2 || grp.getInputList().get(0).getMode() != StructureMap.StructureMapInputModeVS.SOURCE || grp.getInputList().get(1).getMode() != StructureMap.StructureMapInputModeVS.TARGET)
      return false;
    return matchesType(map, type, grp.getInputList().get(0).getType());
  }

  private boolean matchesByType(StructureMap map, StructureMap.StructureMapGroupComponent grp, String srcType, String tgtType) throws FHIRException {
    if (!grp.hasTypeMode())
      return false;
    if (grp.getInputList().size() != 2 || grp.getInputList().get(0).getMode() != StructureMap.StructureMapInputModeVS.SOURCE || grp.getInputList().get(1).getMode() != StructureMap.StructureMapInputModeVS.TARGET)
      return false;
    if (!grp.getInputList().get(0).hasType() || !grp.getInputList().get(1).hasType())
      return false;
    return matchesType(map, srcType, grp.getInputList().get(0).getType()) && matchesType(map, tgtType, grp.getInputList().get(1).getType());
  }

  private boolean matchesType(StructureMap map, String actualType, String statedType) throws FHIRException {
    // check the aliases
    for (StructureMap.StructureMapStructureComponent imp : map.getStructureList()) {
      if (imp.hasAlias() && statedType.equals(imp.getAlias())) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd != null)
          statedType = sd.getType();
        break;
      }
    }

    if (Utilities.isAbsoluteUrl(actualType)) {
      StructureDefinition sd = worker.fetchResource(StructureDefinition.class, actualType, VersionResolutionRules.defaultRule());
      if (sd != null)
        actualType = sd.getType();
    }
    if (Utilities.isAbsoluteUrl(statedType)) {
      StructureDefinition sd = worker.fetchResource(StructureDefinition.class, statedType, VersionResolutionRules.defaultRule());
      if (sd != null)
        statedType = sd.getType();
    }
    return actualType.equals(statedType);
  }

  private String getActualType(StructureMap map, String statedType) throws FHIRException {
    // check the aliases
    for (StructureMap.StructureMapStructureComponent imp : map.getStructureList()) {
      if (imp.hasAlias() && statedType.equals(imp.getAlias())) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd == null)
          throw new FHIRException("Unable to resolve structure " + imp.getUrl());
        return sd.getId(); // should be sd.getType(), but R2...
      }
    }
    return statedType;
  }


  private ResolvedGroup resolveGroupReference(StructureMap map, StructureMap.StructureMapGroupComponent source, String name) throws FHIRException {
    String kn = "ref^" + name;
    if (source.hasUserData(kn))
      return (ResolvedGroup) source.getUserData(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (grp.getName().equals(name)) {
        if (res.getTargetMap() == null) {
          res.setTargetMap(map);
          res.setTargetGroup(grp);
        } else
          throw new FHIRException("Multiple possible matches for rule '" + name + "'");
      }
    }
    if (res.getTargetMap() != null) {
      source.setUserData(kn, res);
      return res;
    }

    for (UriType imp : map.getImportList()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMap.StructureMapGroupComponent grp : impMap.getGroupList()) {
            if (grp.getName().equals(name)) {
              if (res.getTargetMap() == null) {
                res.setTargetMap(impMap);
                res.setTargetGroup(grp);
              } else
                throw new FHIRException("Multiple possible matches for rule group '" + name + "' in " +
                  res.getTargetMap().getUrl() + "#" + res.getTargetGroup().getName() + " and " +
                  impMap.getUrl() + "#" + grp.getName());
            }
          }
        }
      }
    }
    if (res.getTargetGroup() == null)
      throw new FHIRException("No matches found for rule '" + name + "'. Reference found in " + map.getUrl());
    source.setUserData(kn, res);
    return res;
  }

  private List<Variables> processSource(String ruleId, TransformContext context, Variables vars, StructureMap.StructureMapGroupRuleSourceComponent src, String pathForErrors, String indent) throws FHIRException {
    List<Base> items;
    if (src.getContext().equals("@search")) {
      ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_SEARCH_EXPRESSION);
      if (expr == null) {
        expr = fpe.parse(src.getElementName());
        src.setUserData(MAP_SEARCH_EXPRESSION, expr);
      }
      String search = fpe.evaluateToString(vars, null, null, new StringType(), expr); // string is a holder of nothing to ensure that variables are processed correctly 
      items = services.performSearch(context.getAppInfo(), search);
    } else {
      items = new ArrayList<Base>();
      Base b = vars.get(VariableMode.INPUT, src.getContext());
      if (b == null)
        throw new FHIRException("Unknown input variable " + src.getContext() + " in " + pathForErrors + " rule " + ruleId + " (vars = " + vars.summary() + ")");

      if (!src.hasElement())
        items.add(b);
      else {
        items.add(b);
        for (StringType element : src.getElementList()) {
          List<Base> children = new ArrayList<>();
          for (Base parent : items) {
            getChildrenByName(parent, element.getValue(), children);
          }
          items = children;
        }
        if (items.size() == 0 && src.hasDefaultValue()) {
          // the default value property is a fhirpath expression that needs to be evaluated
          ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_DEFAULT_EXPRESSION);
          if (expr == null) {
            expr = fpe.parse(src.getDefaultValue());
            src.setUserData(MAP_DEFAULT_EXPRESSION, expr);
          }

          List<Base> defaultValues = fpe.evaluate(vars, null, expr);
          items.addAll(defaultValues);
        }
      }
    }

    if (src.hasType()) {
      List<Base> remove = new ArrayList<Base>();
      for (Base item : items) {
        if (item != null && !isType(item, src.getType())) {
          remove.add(item);
        }
      }
      items.removeAll(remove);
    }
    
    if (src.hasCondition()) {
      ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_WHERE_EXPRESSION);
      if (expr == null) {
        expr = fpe.parse(src.getCondition());
        src.setUserData(MAP_WHERE_EXPRESSION, expr);
      }
      List<Base> remove = new ArrayList<Base>();
      for (Base item : items) {
        Variables varsForSource = vars.copy();
        if (src.hasVariable()) {
            varsForSource.add(VariableMode.INPUT, src.getVariable(), item);
        }
        if (!fpe.evaluateToBoolean(varsForSource, null, null, item, expr)) {
          log(indent + "  condition [" + src.getCondition() + "] for " + item.toString() + " : false");
          remove.add(item);
        } else
          log(indent + "  condition [" + src.getCondition() + "] for " + item.toString() + " : true");
      }
      items.removeAll(remove);
    }

    if (src.hasCheck()) {
      ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_WHERE_CHECK);
      if (expr == null) {
        expr = fpe.parse(src.getCheck());
        src.setUserData(MAP_WHERE_CHECK, expr);
      }
      for (Base item : items) {
        Variables varsForSource = vars.copy();
        if (src.hasVariable()) {
            varsForSource.add(VariableMode.INPUT, src.getVariable(), item);
        }
        if (!fpe.evaluateToBoolean(varsForSource, null, null, item, expr))
          throw new FHIRException("Rule \"" + ruleId + "\": Check condition failed");
      }
    }

    if (src.hasLogMessage()) {
      ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_WHERE_LOG);
      if (expr == null) {
        expr = fpe.parse(src.getLogMessage());
        src.setUserData(MAP_WHERE_LOG, expr);
      }
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (Base item : items) {
        Variables varsForSource = vars.copy();
        if (src.hasVariable()) {
            varsForSource.add(VariableMode.INPUT, src.getVariable(), item);
        }
        b.appendIfNotNull(fpe.evaluateToString(varsForSource, null, null, item, expr));
        if (b.length() > org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_STRING_LENGTH) {
          break; // the log is long enough
        }
      }
      if (b.length() > 0) {
        // the map's log(...) output is for the user: it goes to the transformer services, not just the debug log
        String logMessage = b.toString();
        if (getServices() != null) {
          getServices().log(logMessage);
        }
        log.debug(logMessage);
      }
    }
    

    if (src.hasListMode() && !items.isEmpty()) {
      switch (src.getListMode()) {
        case FIRST:
          Base bt = items.get(0);
          items.clear();
          items.add(bt);
          break;
        case NOTFIRST:
          if (items.size() > 0)
            items.remove(0);
          break;
        case LAST:
          bt = items.get(items.size() - 1);
          items.clear();
          items.add(bt);
          break;
        case NOTLAST:
          if (items.size() > 0)
            items.remove(items.size() - 1);
          break;
        case ONLYONE:
          if (items.size() > 1)
            throw new FHIRException("Rule \"" + ruleId + "\": Check condition failed: the collection has more than one item");
          break;
        case NULL:
      }
    }
    List<Variables> result = new ArrayList<Variables>();
    for (Base r : items) {
      Variables v = vars.copy();
      if (src.hasVariable())
        v.add(VariableMode.INPUT, src.getVariable(), r);
      result.add(v);
    }
    return result;
  }


  private boolean isType(Base item, String type) {
    return type.equals(item.fhirType());
  }

  private void processTarget(String rulePath, TransformContext context, Variables vars, StructureMap map, StructureMap.StructureMapGroupComponent group, StructureMap.StructureMapGroupRuleTargetComponent tgt, String srcVar, boolean atRoot, Variables sharedVars) throws FHIRException {
    List<String> elements = StructureMapUtilities.elementNames(tgt.getElementList());
    String element = elements.isEmpty() ? null : elements.get(elements.size() - 1);
    Base dest = null;
    if (tgt.hasContext()) {
      dest = vars.get(VariableMode.OUTPUT, tgt.getContext());
      if (dest == null) {
        throw new FHIRException("Rul \"" + rulePath + "\": target context not known: " + tgt.getContext());
      }
    }
    Base v = !tgt.hasTransform() && tgt.hasListMode(StructureMap.StructureMapTargetListModeVS.SHARE)
        ? sharedVars.get(VariableMode.SHARED, tgt.getListRuleId()) : null;
    if (dest != null && v == null) {
      for (int i = 0; i < elements.size() - 1; i++) {
        dest = makeTargetProperty(dest, elements.get(i));
        if (dest == null || dest.isPrimitive())
          throw new FHIRException("Rule \"" + rulePath + "\": Cannot create intermediate target "
              + tgt.getContext() + "." + String.join(".", elements.subList(0, i + 1)));
      }
    }
    if (tgt.hasTransform()) {
      v = runTransform(rulePath, context, map, group, tgt, vars, dest, element, srcVar, atRoot);
      if (v != null && dest != null) {
        try {
          String propertyName = element;
          if (!(dest instanceof Element)) {
            org.hl7.fhir.model.Property targetProperty = dest.getNamedProperty(propertyName, false);
            if (targetProperty == null) {
              targetProperty = dest.getNamedProperty(propertyName + "[x]", false);
            }
            if (targetProperty != null && targetProperty.getName().endsWith("[x]")) {
              String baseName = targetProperty.getName().replace("[x]", "");
              if (!propertyName.equals(baseName) && !propertyName.equals(targetProperty.getName())
                  && !propertyName.equals(baseName + Utilities.capitalize(v.fhirType()))) {
                throw new FHIRException("Cannot assign " + v.fhirType() + " to choice property " + propertyName);
              }
              // R6 object-model setters use the definition's [x] name.
              propertyName = targetProperty.getName();
            }
          }
          v = dest.setProperty(propertyName, v); // reset v because some implementations may have to rewrite v when setting the value
        } catch (Exception e) {
          throw new FHIRException("Error setting "+element+" on "+dest.fhirType()+" for rule "+rulePath+" to value "+v.toString()+": "+e.getMessage(), e);
        }
      }
    } else if (dest != null && v == null) {
      if (tgt.hasListMode(StructureMap.StructureMapTargetListModeVS.SHARE)) {
        v = sharedVars.get(VariableMode.SHARED, tgt.getListRuleId());
        if (v == null) {
          v = makeTargetProperty(dest, element);
          sharedVars.add(VariableMode.SHARED, tgt.getListRuleId(), v);
        }
      } else if (tgt.hasElement()) {
        v = makeTargetProperty(dest, element);
      } else {
        v = dest;
      }
    }
    if (tgt.hasVariable() && v != null)
      vars.add(VariableMode.OUTPUT, tgt.getVariable(), v);
  }

  private Base makeTargetProperty(Base dest, String name) {
    if (!(dest instanceof Element)) {
      org.hl7.fhir.model.Property p = dest.getNamedProperty(name, false);
      if (p != null && p.getName().endsWith("[x]")
          && name.equals(p.getName().replace("[x]", Utilities.capitalize(p.getTypeCode())))) {
        if (!p.isList()) {
          for (Base value : p.getValues()) {
            if (value.fhirType().equals(p.getTypeCode())) {
              return value;
            }
          }
        }
        return dest.setProperty(p.getName(), typeFactory(p.getTypeCode()));
      }
    }
    return dest.makeProperty(name);
  }

  /**
   * Work out the possible types for a child property of dest. In R5 this was 
   * Base.getTypesForProperty (with an element-model aware override on Element); this was 
   * the only place it was used, so the logic has moved here
   */
  private String[] typesForProperty(Base dest, String element) throws FHIRException {
    if (dest instanceof Element) {
      Element e = (Element) dest;
      Property p = e.getProperty().getChildSimpleName(e.getName(), element);
      if (p != null) {
        Set<String> types = new HashSet<String>();
        for (TypeRefComponent tr : p.getDefinition().getTypeList()) {
          // Check for the fhir type extension first
          if (tr.hasExtension(ExtensionDefinitions.EXT_FHIR_TYPE)) {
            var fhirType = tr.getExtensionString(ExtensionDefinitions.EXT_FHIR_TYPE);
            types.add(fhirType);
          }
          else
            types.add(tr.getCode());
        }
        return types.toArray(new String[]{});
      }
    }
    org.hl7.fhir.model.Property p = dest.getNamedProperty(element, true);
    if (p == null) {
      throw new FHIRException("Attempt to get types for unknown property "+element+" on "+dest.fhirType());
    }
    Set<String> types = new HashSet<String>();
    for (String t : splitTypeCode(p.getTypeCode())) {
      // the type code carries Reference target lists (e.g. Reference(Patient)); the callers just want the type name
      types.add(t.contains("(") ? t.substring(0, t.indexOf("(")) : t);
    }
    return types.toArray(new String[]{});
  }

  private List<String> splitTypeCode(String tc) {
    // "|" separates types, but not inside Reference(A|B) target lists
    List<String> res = new ArrayList<String>();
    int depth = 0;
    StringBuilder b = new StringBuilder();
    for (char c : tc.toCharArray()) {
      if (c == '(') {
        depth++;
      }
      if (c == ')') {
        depth--;
      }
      if (c == '|' && depth == 0) {
        res.add(b.toString().trim());
        b.setLength(0);
      } else {
        b.append(c);
      }
    }
    res.add(b.toString().trim());
    return res;
  }

  private Base runTransform(String rulePath, TransformContext context, StructureMap map, StructureMap.StructureMapGroupComponent group, StructureMap.StructureMapGroupRuleTargetComponent tgt, Variables vars, Base dest, String element, String srcVar, boolean root) throws FHIRException {
    try {
      switch (tgt.getTransform()) {
        case CREATE:
          String tn;
          if (tgt.getParameterList().isEmpty()) {
            // we have to work out the type. First, we see if there is a single type for the target. If there is, we use that
            String[] types = typesForProperty(dest, element);
            if (types.length == 1 && !"*".equals(types[0]) && !types[0].equals("Resource"))
              tn = types[0];
            else if (srcVar != null) {
              tn = determineTypeFromSourceType(map, group, vars.get(VariableMode.INPUT, srcVar), types);
            } else
              throw new FHIRException("Cannot determine type implicitly because there is no single input variable");
          } else {
            tn = getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString());
            // ok, now we resolve the type name against the import statements
            for (StructureMap.StructureMapStructureComponent uses : map.getStructureList()) {
              if (uses.getMode() == StructureMap.StructureMapModelModeVS.TARGET && uses.hasAlias() && tn.equals(uses.getAlias())) {
                tn = uses.getUrl();
                break;
              }
            }
          }
          Base res = services != null ? services.createType(context.getAppInfo(), tn, profileUtilities) : typeFactory(tn);
          if (res.isResource() && !res.fhirType().equals("Parameters")) {
//	        res.setIdBase(tgt.getParameterList().size() > 1 ? getParamString(vars, tgt.getParameterList().get(0)) : UUID.randomUUID().toString().toLowerCase());
            if (services != null)
              res = services.createResource(context.getAppInfo(), res, root);
          }
          if (tgt.hasUserData(UserDataNames.map_profile))
            res.setUserData(UserDataNames.map_profile, tgt.getUserData(UserDataNames.map_profile));
          return res;
        case COPY:
          Base val = getParam(vars, tgt.getParameterList().get(0));
          return val != null ? val.copy(Base.COPY_NOTHING) : val;
        case EVALUATE:
          ExpressionNode expr = (ExpressionNode) tgt.getUserData(MAP_EXPRESSION);
          if (expr == null) {
            expr = fpe.parse(getParamStringNoNull(vars, tgt.getParameterList().get(tgt.getParameterList().size() - 1), tgt.toString()));
            tgt.setUserData(MAP_EXPRESSION, expr);
          }
          List<Base> v = fpe.evaluate(vars, null, null, tgt.getParameterList().size() == 2 ? getParam(vars, tgt.getParameterList().get(0)) : new BooleanType(false), expr);
          if (v.size() == 0)
            return null;
          else if (v.size() != 1)
            throw new FHIRException("Rule \"" + rulePath+ "\": Evaluation of " + expr.toString() + " returned " + v.size() + " objects");
          else {
            Base value = v.get(0);
            // a literal belongs to the expression, and is frozen: the target needs an object of its own
            return value.isFrozen() ? value.copy(Base.COPY_NOTHING) : value;
          }

        case TRUNCATE:
          String src = getParamString(vars, tgt.getParameterList().get(0));
          String len = getParamStringNoNull(vars, tgt.getParameterList().get(1), tgt.toString());
          if (Utilities.isInteger(len)) {
            int l = Integer.parseInt(len);
            if (src.length() > l)
              src = src.substring(0, l);
          }
          return new StringType(src);
        case ESCAPE:
          throw new FHIRException("Rule \"" + rulePath + "\": Transform " + tgt.getTransform().toCode() + " not supported yet");
        case CAST:
          src = getParamString(vars, tgt.getParameterList().get(0));
          if (tgt.getParameterList().size() == 1)
            throw new FHIRException("Implicit type parameters on cast not yet supported");
          String t = getParamString(vars, tgt.getParameterList().get(1));
          switch(t) {
            case "boolean":
              return new BooleanType(src);
            case "integer":
              return new IntegerType(src);
            case  "integer64":
              return new Integer64Type(src);
            case  "string":
              return new StringType(src);
            case  "decimal":
              return new DecimalType(src);
            case  "uri":
              return new UriType(src);
            case  "base64Binary":
              return new Base64BinaryType(src);
            case  "instant":
              return new InstantType(src);
            case  "date":
              return new DateType(src);
            case  "dateTime":
              return new DateTimeType(src);
            case  "time":
              return new TimeType(src);
            case  "code":
              return new CodeType(src);
            case  "oid":
              return new OidType(src);
            case  "id":
              return new IdType(src);
            case  "markdown":
              return new MarkdownType(src);
            case  "unsignedInt":
              return new UnsignedIntType(src);
            case  "positiveInt":
              return new PositiveIntType(src);
            case  "uuid":
              return new UuidType(src);
            case  "url":
              return new UrlType(src);
            case  "canonical":
              return new CanonicalType(src);
          }
          throw new FHIRException("cast to " + t + " not yet supported");
        case APPEND:
          StringBuilder sb = new StringBuilder(getParamString(vars, tgt.getParameterList().get(0)));
          for (int i = 1; i < tgt.getParameterList().size(); i++) {
            var appValue = getParamString(vars, tgt.getParameterList().get(i));
            sb.append(appValue == null ? "" : appValue);
          }
          checkLength(vars, sb.length());
          return new StringType(sb.toString());
        case TRANSLATE:
          return translate(context, map, vars, tgt.getParameterList());
        case REFERENCE:
          Base b = getParam(vars, tgt.getParameterList().get(0));
          if (b == null)
            throw new FHIRException("Rule \"" + rulePath + "\": Unable to find parameter " + ((IdType) tgt.getParameterList().get(0).getValue()).asStringValue());
          if (!b.isResource())
            throw new FHIRException("Rule \"" + rulePath + "\": Transform engine cannot point at an element of type " + b.fhirType());
          else {
            String id = b.getIdBase();
            if (id == null) {
              id = UUID.randomUUID().toString().toLowerCase();
              b.setIdBase(id);
            }
            return new StringType(b.fhirType() + "/" + id);
          }
        case DATEOP:
          throw new FHIRException("Rule \"" + rulePath + "\": Transform " + tgt.getTransform().toCode() + " not supported yet");
        case UUID:
          return new IdType(UUID.randomUUID().toString());
        case POINTER:
          b = getParam(vars, tgt.getParameterList().get(0));
          if (b instanceof Resource)
            return new UriType("urn:uuid:" + ((Resource) b).getId());
          else
            throw new FHIRException("Rule \"" + rulePath + "\": Transform engine cannot point at an element of type " + b.fhirType());
        case CC:
          // cc(system, code [, display]), or cc(text) for a CodeableConcept with only a text value
          CodeableConcept cc = new CodeableConcept();
          String display = null;
          if (tgt.getParameterList().size() == 1) {
            cc.setText(getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString()));
            return cc;
          }
          if (tgt.getParameterList().size() > 2) {
            display = getParamStringNoNull(vars, tgt.getParameterList().get(2), tgt.toString());
          }
          cc.addCoding(buildCoding(getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString()), getParamStringNoNull(vars, tgt.getParameterList().get(1), tgt.toString()), display));
          return cc;
        case C:
          String displayForCoding = null;
          if (tgt.getParameterList().size() > 2) {
            displayForCoding = getParamStringNoNull(vars, tgt.getParameterList().get(2), tgt.toString());
          }
          Coding c = buildCoding(getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString()), getParamStringNoNull(vars, tgt.getParameterList().get(1), tgt.toString()), displayForCoding);
          return c;
        case ID:
          if (tgt.getParameterList().size() != 2 && tgt.getParameterList().size() != 3) {
            throw new FHIRException("Transform id requires 2 or 3 parameters");
          }
          org.hl7.fhir.model.core.Identifier id = new org.hl7.fhir.model.core.Identifier();
          id.setSystem(getParamString(vars, tgt.getParameterList().get(0)));
          id.setValue(getParamString(vars, tgt.getParameterList().get(1)));
          if (tgt.getParameterList().size() == 3) {
            // The optional type parameter is a code from the identifier type value set (https://hl7.org/fhir/valueset-identifier-type.html)
            var typeCode = getParamString(vars, tgt.getParameterList().get(2));
            id.setType(new CodeableConcept().addCoding(new Coding().setSystem("http://terminology.hl7.org/CodeSystem/v2-0203").setCode(typeCode)));
          }
          return id;
        case CP:
          if (tgt.getParameterList().size() == 2) {
            org.hl7.fhir.model.core.ContactPoint cp = new org.hl7.fhir.model.core.ContactPoint();
            cp.setSystem(ContactPoint.ContactPointSystem.fromCode(getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString())));
            cp.setValue(getParamString(vars, tgt.getParameterList().get(1)));
            return cp;
          } else if (tgt.getParameterList().size() == 1) {
            return contactPointForValue(getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString()));
          } else {
            throw new FHIRException("Transform cp requires 1 or 2 parameters");
          }
        case QTY:
          int qtyParameterCount = tgt.getParameterList().size();
          if (qtyParameterCount != 1 && qtyParameterCount != 2 && qtyParameterCount != 4) {
            throw new FHIRException("Transform qty requires 1, 2, or 4 parameters");
          }
          if (qtyParameterCount == 1) {
            return parseQuantityText(getParamString(vars, tgt.getParameterList().get(0)));
          }
          org.hl7.fhir.model.core.Quantity qty = new org.hl7.fhir.model.core.Quantity();
          String qtyValueString = getParamStringNoNull(vars, tgt.getParameterList().get(0), tgt.toString());
          java.math.BigDecimal qtyValue;
          try {
            qtyValue = new java.math.BigDecimal(qtyValueString);
          } catch (NumberFormatException e) {
            throw new FHIRException("Transform qty: the value \"" + qtyValueString + "\" is not a decimal number", e);
          }
          var qtyUnit = getParamString(vars, tgt.getParameterList().get(1));
          qty.setValue(qtyValue);
          qty.setUnit(qtyUnit);
          if (qtyParameterCount == 4) {
            var qtySystem = getParamString(vars, tgt.getParameterList().get(2));
            qty.setSystem(qtySystem);
            var qtyCode = getParamString(vars, tgt.getParameterList().get(3));
            qty.setCode(qtyCode);
          }
          return qty;
        default:
          throw new FHIRException("Rule \"" + rulePath + "\": Transform Unknown: " + tgt.getTransform().toCode());
      }
    } catch (Exception e) {
      throw new FHIRException("Exception executing transform " + tgt.toString() + " on Rule \"" + rulePath + "\": " + e.getMessage(), e);
    }
  }

  private org.hl7.fhir.model.core.Quantity parseQuantityText(String text) throws FHIRException {
    String valueAndUnit = text == null ? "" : text.trim();
    String comparator = null;
    if (valueAndUnit.startsWith("<=") || valueAndUnit.startsWith(">=") || valueAndUnit.startsWith("ad")) {
      comparator = valueAndUnit.substring(0, 2);
      valueAndUnit = valueAndUnit.substring(2).trim();
    } else if (valueAndUnit.startsWith("<") || valueAndUnit.startsWith(">") || valueAndUnit.startsWith("~")) {
      comparator = valueAndUnit.substring(0, 1);
      valueAndUnit = valueAndUnit.substring(1).trim();
    }

    int unitStart = -1;
    for (int i = 0; i < valueAndUnit.length(); i++) {
      if (Character.isWhitespace(valueAndUnit.charAt(i))) {
        unitStart = i;
        break;
      }
    }
    String value = unitStart < 0 ? valueAndUnit : valueAndUnit.substring(0, unitStart);
    String unit = unitStart < 0 ? null : valueAndUnit.substring(unitStart).trim();
    if (unit != null && unit.length() >= 2 && unit.startsWith("'") && unit.endsWith("'")) {
      unit = unit.substring(1, unit.length() - 1);
    }

    try {
      org.hl7.fhir.model.core.Quantity qty = new org.hl7.fhir.model.core.Quantity();
      qty.setValue(new java.math.BigDecimal(value));
      if (comparator != null) {
        qty.setComparator(Enumerations.QuantityComparator.fromCode(comparator));
      }
      if (!Utilities.noString(unit)) {
        qty.setUnit(unit);
      }
      return qty;
    } catch (NumberFormatException e) {
      throw new FHIRException("Unable to parse quantity text \"" + text + "\": expected [comparator]value[space]unit", e);
    }
  }

  private Base typeFactory(String tn) {
    if (Utilities.isAbsoluteUrl(tn) && !tn.startsWith("http://hl7.org/fhir/StructureDefinition")) {
      StructureDefinition sd = worker.fetchTypeDefinition(tn);
      if (sd == null) {
        if (Utilities.existsInList(tn, "http://hl7.org/fhirpath/System.String")) {
          sd = worker.fetchTypeDefinition("string"); 
        }
      }
      if (sd == null) {
        throw new FHIRException("Unable to create type "+tn);
      } else {
        return Manager.build(worker, sd);
      }
    } else {
      return ResourceFactory.createResourceOrType(tn);
    }
  }


  private Coding buildCodingUsingCodeInValueset(String uri, String code) throws FHIRException {
    // if we can get this as a valueSet, we will
    String system = null;
    String display = null;
    String version = null;
    ValueSet vs = Utilities.noString(uri) ? null : worker.fetchResourceWithException(ValueSet.class, uri, VersionResolutionRules.defaultRule());
    if (vs != null) {
      ValueSetExpansionOutcome vse = worker.expandVS(vs, true, false);
      if (vse.getError() != null)
        throw new FHIRException(vse.getError());
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (ValueSet.ValueSetExpansionContainsComponent t : vse.getValueset().getExpansion().getContainsList()) {
        if (t.hasCode())
          b.append(t.getCode());
        if (code.equals(t.getCode()) && t.hasSystem()) {
          system = t.getSystem();
          version = t.getVersion();
          display = t.getDisplay();
          break;
        }
        if (code.equalsIgnoreCase(t.getDisplay()) && t.hasSystem()) {
          system = t.getSystem();
          version = t.getVersion();
          display = t.getDisplay();
          break;
        }
      }
      if (system == null)
        throw new FHIRException("The code '" + code + "' is not in the value set '" + uri + "' (valid codes: " + b.toString() + "; also checked displays)");
    } else {
      system = uri;
    }
    ValidationResult vr = worker.validateCode(terminologyServiceOptions.withVersionFlexible(true), system, version, code, null);
    if (vr != null && vr.getDisplay() != null)
      display = vr.getDisplay();
    return new Coding().setSystem(system).setCode(code).setDisplay(display);
  }


  private String getParamStringNoNull(Variables vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter, String message) throws FHIRException {
    Base b = getParam(vars, parameter);
    if (b == null)
      throw new FHIRException("Unable to find a value for " + parameter.toString() + ". Context: " + message);
    if (!b.hasPrimitiveValue())
      throw new FHIRException("Found a value for " + parameter.toString() + ", but it has a type of " + b.fhirType() + " and cannot be treated as a string. Context: " + message);
    return b.primitiveValue();
  }

  private String getParamString(Variables vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
    Base b = getParam(vars, parameter);
    if (b == null || !b.hasPrimitiveValue())
      return null;
    return b.primitiveValue();
  }


  private Base getParam(Variables vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
    DataType p = parameter.getValue();
    if (!(p instanceof IdType))
      return p;
    else {
      String n = ((IdType) p).asStringValue();
      Base b = vars.get(VariableMode.INPUT, n);
      if (b == null)
        b = vars.get(VariableMode.OUTPUT, n);
      if (b == null)
        throw new DefinitionException("Variable " + n + " not found (" + vars.summary() + ")");
      return b;
    }
  }


  private Base translate(TransformContext context, StructureMap map, Variables vars, List<StructureMap.StructureMapGroupRuleTargetParameterComponent> parameter) throws FHIRException {
    Base src = getParam(vars, parameter.get(0));
    String id = getParamString(vars, parameter.get(1));
    String fld = parameter.size() > 2 ? getParamString(vars, parameter.get(2)) : null;
    return translate(context, map, src, id, fld);
  }

  public Base translate(TransformContext context, StructureMap map, Base source, String conceptMapUrl, String fieldToReturn) throws FHIRException {
    Coding src = new Coding();
    if (source.isPrimitive()) {
      src.setCode(source.primitiveValue());
    } else if ("Coding".equals(source.fhirType())) {
      Base[] b = source.getNamedValue("system", true);
      if (b.length == 1)
        src.setSystem(b[0].primitiveValue());
      b = source.getNamedValue("code", true);
      if (b.length == 1)
        src.setCode(b[0].primitiveValue());
    } else if ("CE".equals(source.fhirType())) {
      Base[] b = source.getNamedValue("codeSystem", true);
      if (b.length == 1)
        src.setSystem(b[0].primitiveValue());
      b = source.getNamedValue("code", true);
      if (b.length == 1)
        src.setCode(b[0].primitiveValue());
    } else
      throw new FHIRException("Unable to translate source " + source.fhirType());

    String su = conceptMapUrl;
    if (conceptMapUrl.equals("http://hl7.org/fhir/ConceptMap/special-oid2uri")) {
      String uri = IOIDServices.codeSystemForOid(worker, src.getCode());
      if (uri == null)
        uri = "urn:oid:" + src.getCode();
      if ("uri".equals(fieldToReturn))
        return new UriType(uri);
      else
        throw new FHIRException("Error in return code");
    } else {
      ConceptMap cmap = null;
      if (conceptMapUrl.startsWith("#")) {
        for (Resource r : map.getContainedList()) {
          if (r instanceof ConceptMap && r.getId().equals(conceptMapUrl.substring(1))) {
            cmap = (ConceptMap) r;
            su = map.getUrl() + "#" + conceptMapUrl;
          }
        }
        if (cmap == null)
          throw new FHIRException("Unable to translate - cannot find map " + conceptMapUrl);
      } else {
        if (conceptMapUrl.contains("#")) {
          String[] p = conceptMapUrl.split("\\#");
          StructureMap mapU = worker.fetchResource(StructureMap.class, p[0], VersionResolutionRules.defaultRule());
          for (Resource r : mapU.getContainedList()) {
            if (r instanceof ConceptMap && r.getId().equals(p[1])) {
              cmap = (ConceptMap) r;
              su = conceptMapUrl;
            }
          }
        }
        if (cmap == null)
          cmap = worker.fetchResource(ConceptMap.class, conceptMapUrl, VersionResolutionRules.defaultRule());
      }
      Coding outcome = null;
      boolean done = false;
      String message = null;
      if (cmap == null) {
        if (services == null)
          message = "No map found for " + conceptMapUrl;
        else {
          outcome = services.translate(context.getAppInfo(), src, conceptMapUrl);
          done = true;
        }
      } else {
        List<SourceElementComponentWrapper> list = new ArrayList<SourceElementComponentWrapper>();
        for (ConceptMap.ConceptMapGroupComponent g : cmap.getGroupList()) {
          for (ConceptMap.SourceElementComponent e : g.getElementList()) {
            if (!src.hasSystem() && src.getCode().equals(e.getCode()))
              list.add(new SourceElementComponentWrapper(g, e));
            else if (src.hasSystem() && src.getSystem().equals(g.getSource()) && src.getCode().equals(e.getCode()))
              list.add(new SourceElementComponentWrapper(g, e));
          }
        }
        if (list.size() == 0)
          done = true;
        else if (list.get(0).getComp().getTargetList().size() == 0)
          message = "Concept map " + su + " found no translation for " + src.getCode();
        else {
          for (ConceptMap.TargetElementComponent tgt : list.get(0).getComp().getTargetList()) {
            if (tgt.getRelationship() == null || EnumSet.of(Enumerations.ConceptMapRelationship.RELATEDTO, Enumerations.ConceptMapRelationship.EQUIVALENT, Enumerations.ConceptMapRelationship.SOURCEISNARROWERTHANTARGET).contains(tgt.getRelationship())) {
              if (done) {
                message = "Concept map " + su + " found multiple matches for " + src.getCode();
                done = false;
              } else {
                done = true;
                outcome = new Coding().setCode(tgt.getCode()).setSystem(list.get(0).getGroup().getTarget());
              }
            }
          }
          if (!done)
            message = "Concept map " + su + " found no usable translation for " + src.getCode();
        }
      }
      if (!done)
        throw new FHIRException(message);
      if (outcome == null)
        return null;
      if ("code".equals(fieldToReturn))
        return new CodeType(outcome.getCode());
      else if ("CodeableConcept".equals(fieldToReturn))
        return new CodeableConcept(outcome);
      else
        return outcome;
    }
  }


  /**
   * Given a structure map, return a set of analyses on it.
   * <p>
   * Returned:
   * - a list or profiles for what it will create. First profile is the target
   * - a table with a summary (in xhtml) for easy human undertanding of the mapping
   *
   * @param appInfo
   * @param map
   * @return
   * @throws Exception
   */
  public StructureMapAnalysis analyse(Object appInfo, StructureMap map) throws FHIRException {
    ids.clear();
    StructureMapAnalysis result = new StructureMapAnalysis();
    TransformContext context = new TransformContext(appInfo);
    VariablesForProfiling vars = new VariablesForProfiling(this, false, false);
    if (map.hasConst()) {
      StructureMapConstantResolver constantResolver = new StructureMapConstantResolver(map, fpe);
      for (StructureMapConstComponent constant : map.getConstList()) {
        TypeDetails constantTypes = new TypeDetails(CollectionStatus.SINGLETON);
        for (Base value : constantResolver.resolve(constant.getName())) {
          constantTypes.addType(value.fhirType());
        }
        vars.add(VariableMode.INPUT, constant.getName(), new PropertyWithType(constant.getName(), null, null, constantTypes));
      }
    }
    if (map.hasGroup()) {
      StructureMap.StructureMapGroupComponent start = map.getGroupList().get(0);
      for (StructureMap.StructureMapGroupInputComponent t : start.getInputList()) {
        PropertyWithType ti = resolveType(map, t.getType(), t.getMode());
        if (t.getMode() == StructureMap.StructureMapInputModeVS.SOURCE)
          vars.add(VariableMode.INPUT, t.getName(), ti);
        else
          vars.add(VariableMode.OUTPUT, t.getName(), createProfile(map, result.profiles, ti, start.getName(), start));
      }
      result.summary = new XhtmlNode(NodeType.Element, "table").setAttribute("class", "grid");
      XhtmlNode tr = result.summary.addTag("tr");
      tr.addTag("td").addTag("b").addText("Source");
      tr.addTag("td").addTag("b").addText("Target");

      log("Start Profiling Transform " + map.getUrl());
      analyseGroup("", context, map, vars, start, result);
    }
    ProfileUtilities pu = new ProfileUtilities(worker, null, pkp);
    for (StructureDefinition sd : result.getProfiles())
      pu.cleanUpDifferential(sd);
    return result;
  }


  private void analyseGroup(String indent, TransformContext context, StructureMap map, VariablesForProfiling vars, StructureMap.StructureMapGroupComponent group, StructureMapAnalysis result) throws FHIRException {
    log(indent + "Analyse Group : " + group.getName());
    // todo: extends
    // todo: check inputs
    XhtmlNode tr = result.summary.addTag("tr").setAttribute("class", "diff-title");
    XhtmlNode xs = tr.addTag("td");
    XhtmlNode xt = tr.addTag("td");
    for (StructureMap.StructureMapGroupInputComponent inp : group.getInputList()) {
      if (inp.getMode() == StructureMap.StructureMapInputModeVS.SOURCE)
        noteInput(vars, inp, VariableMode.INPUT, xs);
      if (inp.getMode() == StructureMap.StructureMapInputModeVS.TARGET)
        noteInput(vars, inp, VariableMode.OUTPUT, xt);
    }
    for (StructureMap.StructureMapGroupRuleComponent r : group.getRuleList()) {
      analyseRule(indent + "  ", context, map, vars, group, r, result);
    }
  }


  private void noteInput(VariablesForProfiling vars, StructureMap.StructureMapGroupInputComponent inp, VariableMode mode, XhtmlNode xs) {
    VariableForProfiling v = vars.get(mode, inp.getName());
    if (v != null)
      xs.addText("Input: " + v.getProperty().getPath());
  }

  private void analyseRule(String indent, TransformContext context, StructureMap map, VariablesForProfiling vars, StructureMap.StructureMapGroupComponent group, StructureMap.StructureMapGroupRuleComponent rule, StructureMapAnalysis result) throws FHIRException {
    log(indent + "Analyse rule : " + rule.getName());
    XhtmlNode tr = result.summary.addTag("tr");
    XhtmlNode xs = tr.addTag("td");
    XhtmlNode xt = tr.addTag("td");

    VariablesForProfiling source = vars.copy();
    for (StructureMap.StructureMapGroupRuleSourceComponent ruleSource : rule.getSourceList()) {
      source = analyseSource(rule.getName(), context, source, ruleSource, xs);
    }

    TargetWriter tw = new TargetWriter();
    for (StructureMap.StructureMapGroupRuleTargetComponent t : rule.getTargetList()) {
      analyseTarget(rule.getName(), context, source, map, t, rule.getSourceFirstRep().getVariable(), tw, result.profiles, rule.getName());
    }
    tw.commit(xt);

    for (StructureMap.StructureMapGroupRuleComponent childrule : rule.getRuleList()) {
      analyseRule(indent + "  ", context, map, source, group, childrule, result);
    }
//    for (StructureMap.StructureMapGroupRuleDependentComponent dependent : rule.getDependentList()) {
//      executeDependency(indent+"  ", context, map, v, group, dependent); // do we need group here?
//    }
  }

  private VariablesForProfiling analyseSource(String ruleId, TransformContext context, VariablesForProfiling vars, StructureMap.StructureMapGroupRuleSourceComponent src, XhtmlNode td) throws FHIRException {
    VariableForProfiling var = vars.get(VariableMode.INPUT, src.getContext());
    if (var == null)
      throw new FHIRException("Rule \"" + ruleId + "\": Unknown input variable " + src.getContext());
    PropertyWithType prop = var.getProperty();

    boolean optional = false;
    boolean repeating = false;

    if (src.hasCondition()) {
      optional = true;
    }

    if (src.hasElement()) {
      List<String> elements = StructureMapUtilities.elementNames(src.getElementList());
      for (int i = 0; i < elements.size(); i++) {
        String name = elements.get(i);
        if (prop.getBaseProperty() == null)
          throw new FHIRException("Rule \"" + ruleId + "\": Unable to navigate to " + name + " from " + prop.getPath() + " (it has no known structure)");
        Property element = prop.getBaseProperty().getChild(name, prop.getTypes());
        String path = String.join(".", elements.subList(0, i + 1));
        if (element == null)
          throw new FHIRException("Rule \"" + ruleId + "\": Unknown element name " + path);
        optional = optional || element.getDefinition().getMin() == 0;
        repeating = repeating || element.isList();
        TypeDetails type = analyseSourceTypes(ruleId, element, i == elements.size() - 1 ? src.getType() : null, path);
        prop = new PropertyWithType(prop.getPath() + "." + name, element, null, type);
      }
      VariablesForProfiling result = vars.copy(optional, repeating);
      td.addText(prop.getPath());
      if (src.hasVariable())
        result.add(VariableMode.INPUT, src.getVariable(), prop);
      return result;
    } else {
      td.addText(prop.getPath()); // ditto!
      return vars.copy(optional, repeating);
    }
  }

  private TypeDetails analyseSourceTypes(String ruleId, Property element, String filter, String path) {
    TypeDetails type = new TypeDetails(CollectionStatus.SINGLETON);
    boolean typeFilterMatched = filter == null;
    for (ElementDefinition.TypeRefComponent tr : element.getDefinition().getTypeList()) {
      if (!tr.hasCode())
        throw new FHIRException("Rule \"" + ruleId + "\": Element has no type");
      if (filter != null && !filter.equals(tr.getWorkingCode()))
        continue;
      typeFilterMatched = true;
      ProfiledType pt = new ProfiledType(tr.getWorkingCode());
      if (tr.hasProfile())
        pt.addProfiles(tr.getProfileList());
      if (element.getDefinition().hasBinding())
        pt.addBinding(element.getDefinition().getBinding());
      type.addType(pt);
    }
    if (!typeFilterMatched)
      throw new FHIRException("Rule \"" + ruleId + "\": Type " + filter + " is not valid for element " + path);
    return type;
  }


  private void analyseTarget(String ruleId, TransformContext context, VariablesForProfiling vars, StructureMap map, StructureMap.StructureMapGroupRuleTargetComponent tgt, String tv, TargetWriter tw, List<StructureDefinition> profiles, String sliceName) throws FHIRException {
    List<String> elements = StructureMapUtilities.elementNames(tgt.getElementList());
    String element = elements.isEmpty() ? null : elements.get(elements.size() - 1);
    VariableForProfiling var = null;
    if (tgt.hasContext()) {
      var = vars.get(VariableMode.OUTPUT, tgt.getContext());
      if (var == null)
        throw new FHIRException("Rule \"" + ruleId + "\": target context not known: " + tgt.getContext());
      if (!tgt.hasElement())
        throw new FHIRException("Rule \"" + ruleId + "\": Not supported yet");
      for (int i = 0; i < elements.size() - 1; i++) {
        String name = elements.get(i);
        TypeDetails intermediateType = analyseTargetType(var, name);
        PropertyWithType intermediate = updateProfile(var, name, intermediateType, map, profiles, sliceName, null, tgt);
        var = new VariableForProfiling(VariableMode.OUTPUT, tgt.getContext(), intermediate);
      }
    }


    TypeDetails type = null;
    boolean implicitCopy = tgt.getTransform() == StructureMap.StructureMapTransformVS.CREATE && !tgt.hasParameter()
        && AUTO_VAR_NAME.equals(tv) && AUTO_VAR_NAME.equals(tgt.getVariable());
    if (implicitCopy) {
      type = vars.get(VariableMode.INPUT, tv).getProperty().getTypes();
    } else if (tgt.hasTransform()) {
      type = analyseTransform(context, map, tgt, var, vars, element);
    } else {
      type = analyseTargetType(var, element);
    }

    if (tgt.getTransform() == StructureMap.StructureMapTransformVS.CREATE && tgt.hasParameter()) {
      String s = getParamString(vars, tgt.getParameterList().get(0));
      if (worker.getResourceNames().contains(s))
        tw.newResource(tgt.getVariable(), s);
    } else {
      boolean mapsSrc = implicitCopy;
      for (StructureMap.StructureMapGroupRuleTargetParameterComponent p : tgt.getParameterList()) {
        DataType pr = p.getValue();
        if (pr instanceof IdType && ((IdType) pr).asStringValue().equals(tv))
          mapsSrc = true;
      }
      if (mapsSrc) {
        if (var == null)
          throw new FHIRException("Rule \"" + ruleId + "\": Attempt to assign with no context");
        tw.valueAssignment(tgt.getContext(), var.getProperty().getPath() + "." + element
            + (implicitCopy ? "" : getTransformSuffix(tgt.getTransform())));
      } else if (tgt.hasContext()) {
        if (isSignificantElement(var.getProperty(), element)) {
          String td = describeTransform(tgt);
          if (td != null)
            tw.keyAssignment(tgt.getContext(), var.getProperty().getPath() + "." + element + " = " + td);
        }
      }
    }
    DataType fixed = generateFixedValue(tgt);

    PropertyWithType prop = updateProfile(var, element, type, map, profiles, sliceName, fixed, tgt);
    if (tgt.hasVariable())
      if (tgt.hasElement())
        vars.add(VariableMode.OUTPUT, tgt.getVariable(), prop);
      else
        vars.add(VariableMode.OUTPUT, tgt.getVariable(), prop);
  }

  private TypeDetails analyseTargetType(VariableForProfiling var, String element) {
    if (var == null)
      throw new FHIRException("Cannot infer a target type without a context");
    Property property = var.getProperty().getBaseProperty().getChild(element, var.getProperty().getTypes());
    if (property == null)
      throw new FHIRException("Unknown Property " + element + " on " + var.getProperty().getPath());
    if (property.getType() == null && !property.getDefinition().hasContentReference())
      throw new FHIRException("Cannot infer a single type for " + var.getProperty().getPath() + "." + element);
    String type = property.getType(element);
    if (Utilities.noString(type))
      throw new FHIRException("Cannot infer a single type for " + var.getProperty().getPath() + "." + element);
    return new TypeDetails(CollectionStatus.SINGLETON, type);
  }

  private DataType generateFixedValue(StructureMap.StructureMapGroupRuleTargetComponent tgt) {
    if (!allParametersFixed(tgt))
      return null;
    if (!tgt.hasTransform())
      return null;
    switch (tgt.getTransform()) {
      case COPY:
        return tgt.getParameterList().get(0).getValue();
      case TRUNCATE:
        return null;
      //case ESCAPE:
      //case CAST:
      //case APPEND:
      case TRANSLATE:
        return null;
      //case DATEOP,
      //case UUID,
      //case POINTER,
      //case EVALUATE,
      case CC:
        // cc(system, code [, display]), or cc(text) for a CodeableConcept with only a text value.
        // A parameter that isn't a primitive can't give a fixed value (allParametersFixed only rules out ids)
        if (tgt.getParameterList().size() == 1) {
          String text = fixedParam(tgt, 0);
          return text == null ? null : new CodeableConcept().setText(text);
        } else {
          Coding coding = fixedCoding(tgt);
          return coding == null ? null : new CodeableConcept().addCoding(coding);
        }
      case C:
        return fixedCoding(tgt);
      case QTY:
        return null;
      case ID: {
        String system = fixedParam(tgt, 0);
        String value = fixedParam(tgt, 1);
        if (system == null || value == null || tgt.getParameterList().size() > 3)
          return null;
        org.hl7.fhir.model.core.Identifier id = new org.hl7.fhir.model.core.Identifier().setSystem(system).setValue(value);
        if (tgt.getParameterList().size() == 3) {
          String typeCode = fixedParam(tgt, 2);
          if (typeCode == null)
            return null;
          id.setType(new CodeableConcept().addCoding(new Coding().setSystem("http://terminology.hl7.org/CodeSystem/v2-0203").setCode(typeCode)));
        }
        return id;
      }
      case CP:
        return fixedContactPoint(tgt);
      default:
        return null;
    }
  }


  private Coding buildCoding(String system, String code, String display) {
    var coding = new Coding().setSystem(system).setCode(code);
    if (display != null)
      coding.setDisplay(display);
    return coding;
  }

  /**
   * The value of a fixed (non-variable) transform parameter as a string, or null if it isn't one
   * we can read - allParametersFixed only rules out IdType, so the value can still be complex
   */
  @SuppressWarnings("rawtypes")
  private String fixedString(DataType value) {
    return value instanceof PrimitiveType ? ((PrimitiveType) value).asStringValue() : null;
  }

  /**
   * The value of fixed parameter {@code index} as a string, or null if there isn't one or it isn't a primitive
   */
  private String fixedParam(StructureMap.StructureMapGroupRuleTargetComponent tgt, int index) {
    return index < tgt.getParameterList().size() ? fixedString(tgt.getParameterList().get(index).getValue()) : null;
  }

  /**
   * c(system, code [, display]) / cc(system, code [, display]) with fixed values, or null if they can't be read
   */
  private Coding fixedCoding(StructureMap.StructureMapGroupRuleTargetComponent tgt) {
    int count = tgt.getParameterList().size();
    String system = fixedParam(tgt, 0);
    String code = fixedParam(tgt, 1);
    String display = fixedParam(tgt, 2);
    if (count < 2 || count > 3 || system == null || code == null || (count == 3 && display == null))
      return null;
    return buildCoding(system, code, display);
  }

  /**
   * cp(system, value) or cp(value) with fixed values, or null if they can't be read
   */
  private ContactPoint fixedContactPoint(StructureMap.StructureMapGroupRuleTargetComponent tgt) {
    int count = tgt.getParameterList().size();
    if (count == 2) {
      String system = fixedParam(tgt, 0);
      String value = fixedParam(tgt, 1);
      if (system == null || value == null)
        return null;
      try {
        return new ContactPoint().setSystem(ContactPoint.ContactPointSystem.fromCode(system)).setValue(value);
      } catch (FHIRException e) {
        return null; // not a valid system; the validator reports that
      }
    } else if (count == 1) {
      String value = fixedParam(tgt, 0);
      return value == null ? null : contactPointForValue(value);
    } else {
      return null;
    }
  }

  /**
   * cp(value): the system is inferred from the value - a url if it starts with http(s)://, an email
   * address if it contains an @, and otherwise not known
   */
  private ContactPoint contactPointForValue(String value) {
    ContactPoint cp = new ContactPoint().setValue(value);
    if (value.startsWith("http://") || value.startsWith("https://"))
      cp.setSystem(ContactPoint.ContactPointSystem.URL);
    else if (value.contains("@"))
      cp.setSystem(ContactPoint.ContactPointSystem.EMAIL);
    return cp;
  }

  private boolean allParametersFixed(StructureMap.StructureMapGroupRuleTargetComponent tgt) {
    for (StructureMap.StructureMapGroupRuleTargetParameterComponent p : tgt.getParameterList()) {
      DataType pr = p.getValue();
      if (pr instanceof IdType)
        return false;
    }
    return true;
  }

  private String describeTransform(StructureMap.StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
    switch (tgt.getTransform()) {
      case COPY:
        return null;
      case TRUNCATE:
        return null;
      //case ESCAPE:
      //case CAST:
      //case APPEND:
      case TRANSLATE:
        return null;
      //case DATEOP,
      //case UUID,
      //case POINTER,
      //case EVALUATE,
      case CC:
        return describeTransformCCorC(tgt);
      case C:
        return describeTransformCCorC(tgt);
      case QTY:
        return null;
      //case ID,
      //case CP,
      default:
        return null;
    }
  }

  @SuppressWarnings("rawtypes")
  private String describeTransformCCorC(StructureMap.StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
    if (tgt.getParameterList().size() < 2)
      return null;
    DataType p1 = tgt.getParameterList().get(0).getValue();
    DataType p2 = tgt.getParameterList().get(1).getValue();
    if (p1 instanceof IdType || p2 instanceof IdType)
      return null;
    if (!(p1 instanceof PrimitiveType) || !(p2 instanceof PrimitiveType))
      return null;
    String uri = ((PrimitiveType) p1).asStringValue();
    String code = ((PrimitiveType) p2).asStringValue();
    if (Utilities.noString(uri))
      throw new FHIRException("Describe Transform, but the uri is blank");
    if (Utilities.noString(code))
      throw new FHIRException("Describe Transform, but the code is blank");
    Coding c = buildCodingUsingCodeInValueset(uri, code);
    return c.getSystem() + "#" + c.getCode() + (c.hasDisplay() ? "(" + c.getDisplay() + ")" : "");
  }


  private boolean isSignificantElement(PropertyWithType property, String element) {
    if ("Observation".equals(property.getPath()))
      return "code".equals(element);
    else if ("Bundle".equals(property.getPath()))
      return "type".equals(element);
    else
      return false;
  }

  private String getTransformSuffix(StructureMap.StructureMapTransformVS transform) {
    switch (transform) {
      case COPY:
        return "";
      case TRUNCATE:
        return " (truncated)";
      //case ESCAPE:
      //case CAST:
      //case APPEND:
      case TRANSLATE:
        return " (translated)";
      //case DATEOP,
      //case UUID,
      //case POINTER,
      //case EVALUATE,
      case CC:
        return " (--> CodeableConcept)";
      case C:
        return " (--> Coding)";
      case QTY:
        return " (--> Quantity)";
      //case ID,
      //case CP,
      default:
        return " {??)";
    }
  }

  private PropertyWithType updateProfile(VariableForProfiling var, String element, TypeDetails type, StructureMap map, List<StructureDefinition> profiles, String sliceName, DataType fixed, StructureMap.StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
    if (var == null) {
      assert (Utilities.noString(element));
      // 1. start the new structure definition
      StructureDefinition sdn = worker.fetchResource(StructureDefinition.class, type.getType(), VersionResolutionRules.defaultRule());
      if (sdn == null)
        throw new FHIRException("Unable to find definition for " + type.getType());
      ElementDefinition edn = sdn.getSnapshot().getElementFirstRep();
      PropertyWithType pn = createProfile(map, profiles, new PropertyWithType(sdn.getId(), new Property(worker, edn, sdn), null, type), sliceName, tgt);
      return pn;
    } else {
      assert (!Utilities.noString(element));
      Property pvb = var.getProperty().getBaseProperty();
      Property pvd = var.getProperty().getProfileProperty();
      Property pc = pvb.getChild(element, var.getProperty().getTypes());
      if (pc == null)
        throw new DefinitionException("Unable to find a definition for " + pvb.getDefinition().getPath() + "." + element);

      // the profile structure definition (derived)
      StructureDefinition sd = var.getProperty().getProfileProperty().getStructure();
      ElementDefinition ednew = sd.getDifferential().addElement();
      ednew.setPath(var.getProperty().getProfileProperty().getDefinition().getPath() + "." + pc.getName());
      ednew.setUserData(UserDataNames.MAP_slice_name, sliceName); // todo.. why do this?
      ednew.setFixed(fixed);
      for (ProfiledType pt : type.getProfiledTypes()) {
        if (pt.hasBindings())
          ednew.setBinding(pt.getBindings().get(0));
        if (pt.getUri().startsWith("http://hl7.org/fhir/StructureDefinition/")) {
          String t = pt.getUri().substring(40);
          t = checkType(t, pc, pt.getProfiles());
          if (t != null) {
            if (pt.hasProfiles()) {
              for (String p : pt.getProfiles())
                if (t.equals("Reference"))
                  ednew.getType(t).addTargetProfile(p);
                else
                  ednew.getType(t).addProfile(p);
            } else
              ednew.getType(t);
          }
        }
      }

      return new PropertyWithType(var.getProperty().getPath() + "." + element, pc, new Property(worker, ednew, sd), type);
    }
  }


  private String checkType(String t, Property pvb, List<String> profiles) throws FHIRException {
    if (pvb.getDefinition().getTypeList().size() == 1 && isCompatibleType(t, pvb.getDefinition().getTypeList().get(0).getWorkingCode()) && profilesMatch(profiles, pvb.getDefinition().getTypeList().get(0).getProfileList()))
      return null;
    for (ElementDefinition.TypeRefComponent tr : pvb.getDefinition().getTypeList()) {
      if (isCompatibleType(t, tr.getWorkingCode()))
        return tr.getWorkingCode(); // note what is returned - the base type, not the inferred mapping type
    }
    throw new FHIRException("The type " + t + " is not compatible with the allowed types for " + pvb.getDefinition().getPath());
  }

  private boolean profilesMatch(List<String> profiles, List<CanonicalType> profile) {
    return profiles == null || profiles.size() == 0 || profile.size() == 0 || (profiles.size() == 1 && profiles.get(0).equals(profile.get(0).getValue()));
  }

  private boolean isCompatibleType(String t, String code) {
    if (t.equals(code))
      return true;
    TypeDetails allowedType = new TypeDetails(CollectionStatus.SINGLETON, code);
    if (allowedType.hasType(worker, t))
      return true;
    if (t.equals("string")) {
      StructureDefinition sd = worker.fetchTypeDefinition(code);
      return sd != null && sd.getBaseDefinition().equals("http://hl7.org/fhir/StructureDefinition/string");
    }
    return false;
  }

  private TypeDetails analyseTransform(TransformContext context, StructureMap map, StructureMap.StructureMapGroupRuleTargetComponent tgt, VariableForProfiling var, VariablesForProfiling vars, String element) throws FHIRException {
    var tgtParameters = tgt.getParameterList();
    switch (tgt.getTransform()) {
      case CREATE:
        if (tgtParameters.size() > 1)
          throw new FHIRException("Transform " + tgt.getTransform().toCode() + " requires at most 1 parameter");
        if (tgtParameters.isEmpty()) {
          return analyseTargetType(var, element);
        }
        String p = getParamString(vars, tgtParameters.get(0));
        return new TypeDetails(CollectionStatus.SINGLETON, p);
      case COPY:
        return getParam(vars, tgtParameters.get(0));
      case EVALUATE:
        ExpressionNode expr = (ExpressionNode) tgt.getUserData(MAP_EXPRESSION);
        if (expr == null) {
          expr = fpe.parse(getParamString(vars, tgtParameters.get(tgtParameters.size() - 1)));
        }
        if (tgtParameters.size() == 2) {
          TypeDetails expressionContext = getParam(vars, tgtParameters.get(0));
          return fpe.checkOnTypes(vars, null, null, expressionContext, expr, new ArrayList<>());
        }
        return fpe.check(vars, null, null, expr);
      case TRANSLATE:
        // the return type comes from the 3rd parameter
        if (tgtParameters.size() >= 3) {
          String param = getParamString(vars, tgtParameters.get(2));
          if (param != null) {
            if (param.equals("Coding") || param.equals("CodeableConcept") || param.equals("code"))
              return new TypeDetails(CollectionStatus.SINGLETON, param);
            throw new FHIRException("Invalid output format \"" + param + "\" provided to translate()");
          }
        }
        // default to CodeableConcept, though this probably should fail here
        return new TypeDetails(CollectionStatus.SINGLETON, "CodeableConcept");
      case CC:
        ProfiledType res = new ProfiledType("CodeableConcept");
        if (tgt.getParameterList().size() >= 2 && isParamId(vars, tgt.getParameterList().get(1))) {
          TypeDetails td = vars.get(null, getParamId(vars, tgt.getParameterList().get(1))).getProperty().getTypes();
          if (td != null && td.hasBinding())
            // todo: do we need to check that there's no implicit translation here? I don't think we do...
            res.addBinding(td.getBinding());
        }
        return new TypeDetails(CollectionStatus.SINGLETON, res);
      case APPEND:
      case TRUNCATE:
        return new TypeDetails(CollectionStatus.SINGLETON, "string");
      case C:
        return new TypeDetails(CollectionStatus.SINGLETON, "Coding");
      case CP:
        return new TypeDetails(CollectionStatus.SINGLETON, "ContactPoint");
      case CAST:
        if (tgtParameters.size() == 0 || tgtParameters.size() > 2)
          throw new FHIRException("Transform " + tgt.getTransform().toCode() + " requires a source parameter, and optionally an output type");
        if (tgtParameters.size() == 1) {
          return analyseTargetType(var, element);
        }
        String castType = getParamString(vars, tgtParameters.get(1));
        return new TypeDetails(CollectionStatus.SINGLETON, castType);
      case QTY:
        return new TypeDetails(CollectionStatus.SINGLETON, "Quantity");
      case REFERENCE:
        VariableForProfiling vrs = vars.get(null, getParamId(vars, tgt.getParameterFirstRep()));
        if (vrs == null)
          throw new FHIRException("Unable to resolve variable \"" + getParamId(vars, tgt.getParameterFirstRep()) + "\"");
        String profile = vrs.getProperty().getProfileProperty() == null
          ? vrs.getProperty().getTypes().getType()
          : vrs.getProperty().getProfileProperty().getStructure().getUrl();
        TypeDetails td = new TypeDetails(CollectionStatus.SINGLETON);
        td.addType("Reference", profile);
        return td;
      case UUID:
        return new TypeDetails(CollectionStatus.SINGLETON, "id");
      case ID:
        return new TypeDetails(CollectionStatus.SINGLETON, "Identifier");
      default:
        throw new FHIRException("Transform Unknown or not handled yet: " + tgt.getTransform().toCode());
    }
  }

  private String getParamString(VariablesForProfiling vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || p instanceof IdType)
      return null;
    if (!p.hasPrimitiveValue())
      return null;
    return p.primitiveValue();
  }

  private String getParamId(VariablesForProfiling vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || !(p instanceof IdType))
      return null;
    return p.primitiveValue();
  }

  private boolean isParamId(VariablesForProfiling vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || !(p instanceof IdType))
      return false;
    return vars.get(null, p.primitiveValue()) != null;
  }

  private TypeDetails getParam(VariablesForProfiling vars, StructureMap.StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
    DataType p = parameter.getValue();
    if (!(p instanceof IdType))
      return new TypeDetails(CollectionStatus.SINGLETON, ProfileUtilities.sdNs(p.fhirType(), null));
    else {
      String n = ((IdType) p).asStringValue();
      VariableForProfiling b = vars.get(VariableMode.INPUT, n);
      if (b == null)
        b = vars.get(VariableMode.OUTPUT, n);
      if (b == null)
        throw new DefinitionException("Variable " + n + " not found (" + vars.summary() + ")");
      return b.getProperty().getTypes();
    }
  }

  private PropertyWithType createProfile(StructureMap map, List<StructureDefinition> profiles, PropertyWithType prop, String sliceName, Base ctxt) throws FHIRException {
    if (prop.getBaseProperty().getDefinition().getPath().contains("."))
      throw new DefinitionException("Unable to process entry point");

    String type = prop.getBaseProperty().getDefinition().getPath();
    String suffix = "";
    if (ids.containsKey(type)) {
      int id = ids.get(type);
      id++;
      ids.put(type, id);
      suffix = "-" + id;
    } else
      ids.put(type, 0);

    StructureDefinition profile = new StructureDefinition();
    profiles.add(profile);
    profile.setDerivation(StructureDefinition.TypeDerivationRule.CONSTRAINT);
    profile.setType(type);
    profile.setBaseDefinition(prop.getBaseProperty().getStructure().getUrl());
    profile.setName("Profile for " + profile.getType() + " for " + sliceName);
    profile.setUrl(map.getUrl().replace("StructureMap", "StructureDefinition") + "-" + profile.getType() + suffix);
    ctxt.setUserData(UserDataNames.map_profile, profile.getUrl()); // then we can easily assign this profile url for validation later when we actually transform
    profile.setId(map.getId() + "-" + profile.getType() + suffix);
    profile.setStatus(map.getStatus());
    profile.setExperimental(map.getExperimental());
    profile.setDescription("Generated automatically from the mapping by the Java Reference Implementation");
    for (ContactDetail c : map.getContactList()) {
      ContactDetail p = profile.addContact();
      p.setName(c.getName());
      for (ContactPoint cc : c.getTelecomList())
        p.addTelecom(cc);
    }
    profile.setDate(map.getDate());
    profile.setCopyright(map.getCopyright());
    profile.setFhirVersion(Enumerations.FHIRVersion.fromCode(Constants.VERSION));
    profile.setKind(prop.getBaseProperty().getStructure().getKind());
    profile.setAbstract(false);
    ElementDefinition ed = profile.getDifferential().addElement();
    ed.setPath(profile.getType());
    prop.setProfileProperty(new Property(worker, ed, profile));
    return prop;
  }

  private PropertyWithType resolveType(StructureMap map, String type, StructureMap.StructureMapInputModeVS mode) throws FHIRException {
    for (StructureMap.StructureMapStructureComponent imp : map.getStructureList()) {
      if ((imp.getMode() == StructureMap.StructureMapModelModeVS.SOURCE && mode == StructureMap.StructureMapInputModeVS.SOURCE) ||
        (imp.getMode() == StructureMap.StructureMapModelModeVS.TARGET && mode == StructureMap.StructureMapInputModeVS.TARGET)) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd == null)
          throw new FHIRException("Import " + imp.getUrl() + " cannot be resolved");
        if ((imp.hasAlias() && imp.getAlias().equals(type)) || sd.getId().equals(type) || (sd.hasType() && sd.getType().equals(type))) {
          return new PropertyWithType(sd.getType(), new Property(worker, sd.getSnapshot().getElementList().get(0), sd), null, new TypeDetails(CollectionStatus.SINGLETON, sd.getUrl()));
        }
      }
    }
    throw new FHIRException("Unable to find structure definition for " + type + " in imports");
  }


  public StructureMap generateMapFromMappings(StructureDefinition sd) throws IOException, FHIRException {
    String id = getLogicalMappingId(sd);
    if (id == null)
      return null;
    String prefix = ExtensionUtilities.readStringExtension(sd, ExtensionDefinitions.EXT_MAPPING_PREFIX);
    String suffix = ExtensionUtilities.readStringExtension(sd, ExtensionDefinitions.EXT_MAPPING_SUFFIX);
    if (prefix == null || suffix == null)
      return null;
    // we build this by text. Any element that has a mapping, we put it's mappings inside it....
    StringBuilder b = new StringBuilder();
    b.append(prefix);

    ElementDefinition root = sd.getSnapshot().getElementFirstRep();
    String m = getMapping(root, id);
    if (m != null)
      b.append(m + "\r\n");
    addChildMappings(b, id, "", sd, root, false);
    b.append("\r\n");
    b.append(suffix);
    b.append("\r\n");
    StructureMap map = parse(b.toString(), sd.getUrl());
    map.setId(tail(map.getUrl()));
    if (!map.hasStatus()) {
      map.setStatus(Enumerations.PublicationStatus.DRAFT);
    }
    if (!map.hasDescription() && map.hasTitle()) {
      map.setDescription(map.getTitle());
    }
    map.getText().setStatus(Narrative.NarrativeStatus.GENERATED);
    map.getText().setDiv(new XhtmlNode(NodeType.Element, "div"));
    map.getText().getDiv().addTag("pre").addText(render(map));
    return map;
  }


  private String tail(String url) {
    return url.substring(url.lastIndexOf("/") + 1);
  }


  private void addChildMappings(StringBuilder b, String id, String indent, StructureDefinition sd, ElementDefinition ed, boolean inner) throws DefinitionException {
    boolean first = true;
    List<ElementDefinition> children = profileUtilities.getChildMap(sd, ed, true).getList();
    for (ElementDefinition child : children) {
      if (first && inner) {
        b.append(" then {\r\n");
        first = false;
      }
      String map = getMapping(child, id);
      if (map != null) {
        b.append(indent + "  " + child.getPath() + ": " + map);
        addChildMappings(b, id, indent + "  ", sd, child, true);
        b.append("\r\n");
      }
    }
    if (!first && inner)
      b.append(indent + "}");

  }


  private String getMapping(ElementDefinition ed, String id) {
    for (ElementDefinition.ElementDefinitionMappingComponent map : ed.getMappingList())
      if (id.equals(map.getIdentity()))
        return map.getMap();
    return null;
  }


  private String getLogicalMappingId(StructureDefinition sd) {
    String id = null;
    for (StructureDefinition.StructureDefinitionMappingComponent map : sd.getMappingList()) {
      if ("http://hl7.org/fhir/logical".equals(map.getUri()))
        return map.getIdentity();
    }
    return null;
  }

  public ValidationOptions getTerminologyServiceOptions() {
    return terminologyServiceOptions;
  }

  public void setTerminologyServiceOptions(ValidationOptions terminologyServiceOptions) {
    this.terminologyServiceOptions = terminologyServiceOptions;
  }

  public boolean isExceptionsForChecks() {
    return exceptionsForChecks;
  }

  public void setExceptionsForChecks(boolean exceptionsForChecks) {
    this.exceptionsForChecks = exceptionsForChecks;
  }

  public List<StructureMap> getMapsForUrl(List<StructureMap> maps, String url, StructureMap.StructureMapInputModeVS mode) {
    List<StructureMap> res = new ArrayList<>();
    for (StructureMap map : maps) {
      if (mapIsForUrl(map, url, mode)) {
        res.add(map);
      }
    }
    return res;
  }

  private boolean mapIsForUrl(StructureMap map, String url, StructureMap.StructureMapInputModeVS mode) {
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (grp.getTypeMode() != StructureMap.StructureMapGroupTypeModeVS.NULL) {
        for (StructureMap.StructureMapGroupInputComponent p : grp.getInputList()) {
          if (mode == null || mode == p.getMode()) { 
            String t = resolveInputType(p, map);
            if (url.equals(t)) {
              return true;
            }
          }
        }
      }
    }
    return false;
  }

  public List<StructureMap> getMapsForUrlPrefix(List<StructureMap> maps, String url, StructureMap.StructureMapInputModeVS mode) {
    List<StructureMap> res = new ArrayList<>();
    for (StructureMap map : maps) {
      if (mapIsForUrlPrefix(map, url, mode)) {
        res.add(map);
      }
    }
    return res;
  }

  private boolean mapIsForUrlPrefix(StructureMap map, String url, StructureMap.StructureMapInputModeVS mode) {
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (grp.getTypeMode() != StructureMap.StructureMapGroupTypeModeVS.NULL) {
        for (StructureMap.StructureMapGroupInputComponent p : grp.getInputList()) {
          if (mode == null || mode == p.getMode()) { 
            String t = resolveInputType(p, map);
            if (t != null && t.startsWith(url)) {
              return true;
            }
          }
        }
      }
    }
    return false;
  }

  private String resolveInputType(StructureMap.StructureMapGroupInputComponent p, StructureMap map) {
    for (StructureMap.StructureMapStructureComponent struc : map.getStructureList()) {
      if (struc.hasAlias() && struc.getAlias().equals(p.getType())) {
        return struc.getUrl();
      }
    }
    return null;
  }

  public ResolvedGroup getGroupForUrl(StructureMap map, String url, StructureMap.StructureMapInputModeVS mode) {
    for (StructureMap.StructureMapGroupComponent grp : map.getGroupList()) {
      if (grp.getTypeMode() != StructureMap.StructureMapGroupTypeModeVS.NULL) {
        for (StructureMap.StructureMapGroupInputComponent p : grp.getInputList()) {
          if (mode == null || mode == p.getMode()) { 
            String t = resolveInputType(p, map);
            if (url.equals(t)) {
              return new ResolvedGroup(map, grp);
            }
          }
        }
      }
    }
    return null;
 }

  public String getInputType(ResolvedGroup grp, StructureMap.StructureMapInputModeVS mode) {
    if (grp.getTargetGroup().getInputList().size() != 2 || grp.getTargetGroup().getInputList().get(0).getMode() == grp.getTargetGroup().getInputList().get(1).getMode()) {
      return null;      
    } else if (grp.getTargetGroup().getInputList().get(0).getMode() == mode) {
      return resolveInputType(grp.getTargetGroup().getInputList().get(0), grp.getTargetMap());
    } else {
      return resolveInputType(grp.getTargetGroup().getInputList().get(1), grp.getTargetMap());
    }
  }

  public boolean isDebug() {
    return debug;
  }

  public void setDebug(boolean debug) {
    this.debug = debug;
  }

}