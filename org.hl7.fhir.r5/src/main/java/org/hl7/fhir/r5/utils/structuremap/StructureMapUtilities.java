package org.hl7.fhir.r5.utils.structuremap;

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

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.r5.conformance.profile.ProfileKnowledgeProvider;
import org.hl7.fhir.r5.conformance.profile.ProfileUtilities;
import org.hl7.fhir.r5.context.ContextUtilities;
import org.hl7.fhir.r5.context.IWorkerContext;
import org.hl7.fhir.r5.elementmodel.Element;
import org.hl7.fhir.r5.elementmodel.Manager;
import org.hl7.fhir.r5.elementmodel.Property;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.extensions.ExtensionUtilities;
import org.hl7.fhir.r5.fhirpath.ExpressionNode;
import org.hl7.fhir.r5.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.r5.fhirpath.FHIRLexer;
import org.hl7.fhir.r5.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r5.fhirpath.TypeDetails;
import org.hl7.fhir.r5.fhirpath.TypeDetails.ProfiledType;
import org.hl7.fhir.r5.model.ConceptMap.ConceptMapGroupComponent;
import org.hl7.fhir.r5.model.ConceptMap.ConceptMapGroupUnmappedMode;
import org.hl7.fhir.r5.model.ConceptMap.SourceElementComponent;
import org.hl7.fhir.r5.model.ConceptMap.TargetElementComponent;
import org.hl7.fhir.r5.model.ElementDefinition.ElementDefinitionMappingComponent;
import org.hl7.fhir.r5.model.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.r5.model.Enumerations.ConceptMapRelationship;
import org.hl7.fhir.r5.model.Enumerations.FHIRVersion;
import org.hl7.fhir.r5.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r5.model.Narrative.NarrativeStatus;
import org.hl7.fhir.r5.model.StructureDefinition.StructureDefinitionMappingComponent;
import org.hl7.fhir.r5.model.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.r5.model.StructureMap.*;
import org.hl7.fhir.r5.model.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.terminologies.expansion.ValueSetExpansionOutcome;
import org.hl7.fhir.r5.terminologies.utilities.ValidationResult;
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
 * See also: documentation/structuremap-and-fhirpath-constants.md
 *
 * @author Grahame Grieve
 */

@Slf4j
public class StructureMapUtilities {

  public static final String MAP_WHERE_CHECK = "map.where.check";
  public static final String MAP_WHERE_LOG = "map.where.log";
  public static final String MAP_WHERE_EXPRESSION = "map.where.expression";
  public static final String MAP_SEARCH_EXPRESSION = "map.search.expression";
  public static final String MAP_DEFAULT_EXPRESSION = "map.default.expression";
  public static final String MAP_EXPRESSION = "map.transform.expression";
  private static final boolean MULTIPLE_TARGETS_ONELINE = true;
  public static final String AUTO_VAR_NAME = "vvv";
  public static final String DEF_GROUP_NAME = "DefaultMappingGroupAnonymousAlias";
  public static final String SOURCE_ELEMENT_EXTENSION = "http://hl7.org/fhir/6.0/StructureDefinition/extension-StructureMap.group.rule.source.element";
  public static final String TARGET_ELEMENT_EXTENSION = "http://hl7.org/fhir/6.0/StructureDefinition/extension-StructureMap.group.rule.target.element";
  // Sentinel prefix used by the "Simple Form: Identity Transform" batch parser
  // when the source FML did not supply an explicit ruleName. Stored as the
  // rule-name prefix (e.g. element `a` becomes `unnameda`) so that the renderer
  // can distinguish batch-form rules from singly-written `src.x -> tgt.x;`
  // rules — without the sentinel both shapes are indistinguishable in memory
  // and the renderer cannot tell whether to re-collapse into batch form.
  public static final String BATCH_IDENTITY_UNNAMED_NAME = "unnamed";
  
  private final IWorkerContext worker;
  private final FHIRPathEngine fpe;
  private ITransformerServices services;
  private ProfileKnowledgeProvider pkp;
  private final Map<String, Integer> ids = new HashMap<String, Integer>();
  private ValidationOptions terminologyServiceOptions = new ValidationOptions(FhirPublication.R5);
  private final ProfileUtilities profileUtilities;
  private boolean exceptionsForChecks = true;
  private boolean debug;

  public StructureMapUtilities(IWorkerContext worker, ITransformerServices services, ProfileKnowledgeProvider pkp) {
    super();
    this.worker = worker;
    this.services = services;
    this.pkp = pkp;
    if (worker != null) {
      fpe = new FHIRPathEngine(worker);
      fpe.setHostServices(new FHIRPathHostServices(this));
      profileUtilities = new ProfileUtilities(worker, null, null);
    } else {
      fpe = null;
      profileUtilities = null;
    }
  }

  public StructureMapUtilities(IWorkerContext worker, ITransformerServices services) {
    super();
    this.worker = worker;
    this.services = services;
    if (worker != null) {
      fpe = new FHIRPathEngine(worker);
      fpe.setHostServices(new FHIRPathHostServices(this));
      profileUtilities = new ProfileUtilities(worker, null, null);
    } else {
      fpe = null;
      profileUtilities = null;
    }
  }

  public StructureMapUtilities(IWorkerContext worker) {
    super();
    this.worker = worker;
    if (worker != null) {
      fpe = new FHIRPathEngine(worker);
      fpe.setHostServices(new FHIRPathHostServices(this));
      profileUtilities = new ProfileUtilities(worker, null, null);
    } else {
      fpe = null;
      profileUtilities = null;
    }
  }

  public static String render(StructureMap map) {
    StringBuilder b = new StringBuilder();
    b.append("/// url = '"+Utilities.escapeFhirPathString(map.getUrl())+"'\r\n");
    if (map.hasVersion()) {
      b.append("/// version = '"+Utilities.escapeFhirPathString(map.getVersion())+"'\r\n");
    }
    b.append("/// name = '"+Utilities.escapeFhirPathString(map.getName())+"'\r\n");
    if (map.hasTitle()) {
      b.append("/// title = '"+Utilities.escapeFhirPathString(map.getTitle())+"'\r\n");
    }
    b.append("/// status = '"+Utilities.escapeFhirPathString(map.getStatus().toCode())+"'\r\n");
    if (map.hasDescription() && !map.getDescription().equals(map.getTitle())) {
      String desc = map.getDescription();
      // Use triple-quoted markdown form when the description spans multiple lines so
      // the source remains human-readable. Falls back to the single-line escaped
      // form when: the description has no line breaks; it contains """ (which cannot
      // be represented inside a verbatim triple-quoted block); or it ends with a "
      // (which would be greedily merged into the closing """ by the parser).
      if ((desc.indexOf('\n') >= 0 || desc.indexOf('\r') >= 0) && !desc.contains("\"\"\"") && !desc.endsWith("\"")) {
        b.append("/// description = \"\"\"");
        b.append(desc);
        b.append("\"\"\"\r\n");
      } else {
        b.append("/// description = '"+Utilities.escapeFhirPathString(desc)+"'\r\n");
      }
    }
    if (map.hasExperimental()) {
      b.append("/// experimental = "+map.getExperimental()+"\r\n");
    }
    b.append("\r\n");
    renderConceptMaps(b, map);
    renderUses(b, map);
    renderImports(b, map);
    renderConsts(b, map);
    for (StructureMapGroupComponent g : map.getGroup())
      renderGroup(b, g);
    return b.toString();
  }

  // === Simple Form: Identity Transform batch detection =================================
  // The "Simple Form: Identity Transform" syntax `src -> tgt: e1, e2, e3 [ruleName];`
  // (https://hl7.org/fhir/R5/mapping-language.html#simple) is parsed into N sibling
  // rules. To round-trip back to the compact form on render without relying on out-of-
  // band user data, the parser names each generated rule `makeId(ruleName + element)`
  // (with ruleName defaulting to ""). On render, runs of consecutive sibling rules that
  // (a) look structurally like a simple identity rule (context+element on source AND
  // target with everything matching, no transform/variable/condition/etc), (b) share
  // the same source/target context, and (c) have names of the form `<prefix>` +
  // `makeId(element)` for one common `prefix`, are emitted as a single batch line.
  // A run of length 1 falls back to the normal renderRule path.

  private static boolean isSimpleIdentityRule(StructureMapGroupRuleComponent r) {
    if (r.getSource().size() != 1 || r.getTarget().size() != 1)
      return false;
    if (r.hasRule() || r.hasDependent())
      return false;
    StructureMapGroupRuleSourceComponent s = r.getSourceFirstRep();
    StructureMapGroupRuleTargetComponent t = r.getTargetFirstRep();
    if (!s.hasContext() || !s.hasElement())
      return false;
    if (!t.hasContext() || !t.hasElement())
      return false;
    if (s.hasType() || s.hasMin() || s.hasListMode() || s.hasDefaultValue()
        || s.hasCondition() || s.hasCheck() || s.hasLogMessage())
      return false;
    if (!t.getParameter().isEmpty() || !t.getListMode().isEmpty())
      return false;
    // Accept the executable simple-form shape: vvv variable on both sides plus a
    // CREATE transform on target with no params (matches both the non-batch
    // isSimpleSyntax branch and the batch-form rules produced just above). A
    // bare shape (no variable, no transform) is also accepted to stay tolerant
    // of programmatically-built rules.
    if (s.hasVariable() && !AUTO_VAR_NAME.equals(s.getVariable()))
      return false;
    if (t.hasVariable() && !AUTO_VAR_NAME.equals(t.getVariable()))
      return false;
    if (t.hasTransform() && t.getTransform() != StructureMapTransform.CREATE)
      return false;
    List<String> sourcePath = elementPath(s);
    List<String> targetPath = elementPath(t);
    return sourcePath.size() == 1 && targetPath.size() == 1 && sourcePath.equals(targetPath);
  }

  /**
   * If {@code r} is a simple identity rule whose name matches the
   * {@code <prefix> + makeId(element)} pattern (with a non-empty prefix),
   * returns the prefix part. A bare name with no prefix is not a batch (those
   * come from singly-written {@code src.x -> tgt.x;} rules that share the
   * shape but were never grouped) so {@code null} is returned in that case.
   * Returns {@code null} when {@code r} is not a simple identity rule.
   */
  private static String identityBatchPrefix(StructureMapGroupRuleComponent r) {
    if (!isSimpleIdentityRule(r) || !r.hasName())
      return null;
    String suffix = Utilities.makeId(r.getSourceFirstRep().getElement());
    String name = r.getName();
    if (suffix.isEmpty() || !name.endsWith(suffix))
      return null;
    String prefix = name.substring(0, name.length() - suffix.length());
    if (prefix.isEmpty())
      return null;
    return prefix;
  }

  /**
   * Returns the inclusive end index of an identity-transform batch starting at
   * {@code start}, or {@code start} itself if there's no batch (no batch is
   * emitted unless at least 2 consecutive rules match).
   */
  private static int detectIdentityBatchEnd(List<StructureMapGroupRuleComponent> rules, int start) {
    // Trailing `// comment` on the batch terminator is preserved on the first
    // rule by the parser, so a trailing comment on rules[start] doesn't prevent
    // batching. Trailing comments on subsequent rules WOULD be lost, so the loop
    // below stops if it sees one.
    StructureMapGroupRuleComponent first = rules.get(start);
    String prefix = identityBatchPrefix(first);
    if (prefix == null)
      return start;
    String srcCtx = first.getSourceFirstRep().getContext();
    String tgtCtx = first.getTargetFirstRep().getContext();
    int end = start;
    for (int j = start + 1; j < rules.size(); j++) {
      StructureMapGroupRuleComponent r = rules.get(j);
      // Don't swallow subsequent rules that have their own documentation or
      // trailing format comments — those would be silently lost in a batch.
      if (r.hasDocumentation() || r.hasFormatCommentPost())
        break;
      String p = identityBatchPrefix(r);
      if (p == null || !prefix.equals(p))
        break;
      if (!srcCtx.equals(r.getSourceFirstRep().getContext())
          || !tgtCtx.equals(r.getTargetFirstRep().getContext()))
        break;
      end = j;
    }
    return end;
  }

  private static void renderIdentityBatch(StringBuilder b, List<StructureMapGroupRuleComponent> rules,
      int start, int end, int indent) {
    StructureMapGroupRuleComponent first = rules.get(start);
    if (first.hasDocumentation()) {
      renderMultilineDoco(b, first.getDocumentation(), indent);
    }
    for (int i = 0; i < indent; i++)
      b.append(' ');
    b.append(first.getSourceFirstRep().getContext());
    b.append(" -> ");
    b.append(first.getTargetFirstRep().getContext());
    b.append(": ");
    for (int j = start; j <= end; j++) {
      if (j > start)
        b.append(", ");
      b.append(rules.get(j).getSourceFirstRep().getElement());
    }
    String prefix = identityBatchPrefix(first);
    if (prefix != null && !BATCH_IDENTITY_UNNAMED_NAME.equals(prefix)) {
      b.append(" \"");
      b.append(prefix);
      b.append("\"");
    }
    b.append(";");
    if (first.hasFormatCommentPost()) {
      b.append(" // ");
      b.append(first.getFormatCommentsPost().get(0));
    }
    b.append("\r\n");
  }

  private static void renderRules(StringBuilder b, List<StructureMapGroupRuleComponent> rules, int indent) {
    int i = 0;
    while (i < rules.size()) {
      int end = detectIdentityBatchEnd(rules, i);
      if (end > i) {
        renderIdentityBatch(b, rules, i, end, indent);
        i = end + 1;
      } else {
        renderRule(b, rules.get(i), indent);
        i++;
      }
    }
  }

  private static void renderConceptMaps(StringBuilder b, StructureMap map) {
    for (Resource r : map.getContained()) {
      if (r instanceof ConceptMap) {
        produceConceptMap(b, (ConceptMap) r);
      }
    }
  }

  private static void produceConceptMap(StringBuilder b, ConceptMap cm) {
    b.append("conceptmap \"");
    b.append(cm.getId());
    b.append("\" {\r\n");
    Map<String, String> prefixesSrc = new HashMap<String, String>();
    Map<String, String> prefixesTgt = new HashMap<String, String>();
    char prefix = 's';
    for (ConceptMapGroupComponent cg : cm.getGroup()) {
      if (!prefixesSrc.containsKey(cg.getSource())) {
        prefixesSrc.put(cg.getSource(), String.valueOf(prefix));
        b.append("  prefix ");
        b.append(prefix);
        b.append(" = \"");
        b.append(cg.getSource());
        b.append("\"\r\n");
        prefix++;
      }
      if (!prefixesTgt.containsKey(cg.getTarget())) {
        prefixesTgt.put(cg.getTarget(), String.valueOf(prefix));
        b.append("  prefix ");
        b.append(prefix);
        b.append(" = \"");
        b.append(cg.getTarget());
        b.append("\"\r\n");
        prefix++;
      }
    }
    b.append("\r\n");
    for (ConceptMapGroupComponent cg : cm.getGroup()) {
      if (cg.hasUnmapped()) {
        b.append("  unmapped for ");
        b.append(prefixesSrc.get(cg.getSource()));
        b.append(" = ");
        b.append(cg.getUnmapped().getMode().toCode());
        b.append("\r\n");
      }
    }

    for (ConceptMapGroupComponent cg : cm.getGroup()) {
      for (SourceElementComponent ce : cg.getElement()) {
        b.append("  ");
        b.append(prefixesSrc.get(cg.getSource()));
        b.append(":");
        if (Utilities.isToken(ce.getCode())) {
          b.append(ce.getCode());
        } else {
          b.append("\"");
          b.append(ce.getCode());
          b.append("\"");
        }
        b.append(" ");
        b.append(getChar(ce.getTargetFirstRep().getRelationship()));
        b.append(" ");
        b.append(prefixesTgt.get(cg.getTarget()));
        b.append(":");
        if (Utilities.isToken(ce.getTargetFirstRep().getCode())) {
          b.append(ce.getTargetFirstRep().getCode());
        } else {
          b.append("\"");
          b.append(ce.getTargetFirstRep().getCode());
          b.append("\"");
        }
        b.append("\r\n");
      }
    }
    b.append("}\r\n\r\n");
  }

  private static Object getChar(ConceptMapRelationship relationship) {
    switch (relationship) {
      case RELATEDTO:
        return "-";
      case EQUIVALENT:
        return "==";
      case NOTRELATEDTO:
        return "!=";
      case SOURCEISNARROWERTHANTARGET:
        return "<=";
      case SOURCEISBROADERTHANTARGET:
        return ">=";
      default:
        return "??";
    }
  }

  private static void renderUses(StringBuilder b, StructureMap map) {
    for (StructureMapStructureComponent s : map.getStructure()) {
      if (s.hasDocumentation()) {
        renderMultilineDoco(b, s.getDocumentation(), 0);
      }
      b.append("uses \"");
      b.append(s.getUrl());
      b.append("\" ");
      if (s.hasAlias()) {
        b.append("alias ");
        b.append(s.getAlias());
        b.append(" ");
      }
      b.append("as ");
      b.append(s.getMode().toCode());
      // Same-line trailing `//` comment captured in formatCommentsPost is
      // emitted after the mode keyword, mirroring how renderRule handles
      // trailing-on-`;` comments.
      if (s.hasFormatCommentPost()) {
        b.append(" // ");
        b.append(s.getFormatCommentsPost().get(0));
      }
      b.append("\r\n");
    }
    if (map.hasStructure())
      b.append("\r\n");
  }

  private static void renderImports(StringBuilder b, StructureMap map) {
    for (UriType s : map.getImport()) {
      b.append("imports \"");
      b.append(s.getValue());
      b.append("\"\r\n");
    }
    if (map.hasImport())
      b.append("\r\n");
  }

  private static void renderConsts(StringBuilder b, StructureMap map) {
    for (StructureMapConstComponent c : map.getConst()) {
      b.append("let ");
      b.append(c.getName());
      b.append(" = ");
      b.append(c.getValue());
      b.append(";\r\n");
    }
    if (map.hasConst())
      b.append("\r\n");
  }

  public static String groupToString(StructureMapGroupComponent g) {
    StringBuilder b = new StringBuilder();
    renderGroup(b, g);
    return b.toString();
  }

  private static void renderGroup(StringBuilder b, StructureMapGroupComponent g) {
    if (g.hasDocumentation()) {
      renderMultilineDoco(b, g.getDocumentation(), 0);
    }
    b.append("group ");
    b.append(g.getName());
    b.append("(");
    boolean first = true;
    for (StructureMapGroupInputComponent gi : g.getInput()) {
      if (first)
        first = false;
      else
        b.append(", ");
      b.append(gi.getMode().toCode());
      b.append(" ");
      b.append(gi.getName());
      if (gi.hasType()) {
        b.append(" : ");
        b.append(gi.getType());
      }
    }
    b.append(")");
    if (g.hasExtends()) {
      b.append(" extends ");
      b.append(g.getExtends());
    }

    if (g.hasTypeMode()) {
      switch (g.getTypeMode()) {
        case TYPES:
          b.append(" <<types>>");
          break;
        case TYPEANDTYPES:
          b.append(" <<type+>>");
          break;
        default: // NONE, NULL
      }
    }
    b.append(" {\r\n");
    renderRules(b, g.getRule(), 2);
    renderMultilineDoco(b, g.getFormatCommentsPost(), 2);
    b.append("}\r\n\r\n");
  }

  public static String ruleToString(StructureMapGroupRuleComponent r) {
    StringBuilder b = new StringBuilder();
    renderRule(b, r, 0);
    return b.toString();
  }

  private static void renderRule(StringBuilder b, StructureMapGroupRuleComponent r, int indent) {
    if (r.hasDocumentation()) {
      renderMultilineDoco(b, r.getDocumentation(), indent);
    }
    for (int i = 0; i < indent; i++)
      b.append(' ');
    boolean canBeAbbreviated = checkisSimple(r);
    {
      boolean first = true;
      for (StructureMapGroupRuleSourceComponent rs : r.getSource()) {
        if (first)
          first = false;
        else
          b.append(", ");
        renderSource(b, rs, canBeAbbreviated);
      }
    }
    if (r.getTarget().size() > 1) {
      b.append(" ->");
      boolean first = true;
      for (StructureMapGroupRuleTargetComponent rt : r.getTarget()) {
        if (first)
          first = false;
        else
          b.append(",");
        if (MULTIPLE_TARGETS_ONELINE)
          b.append(' ');
        else {
          b.append("\r\n");
          for (int i = 0; i < indent + 4; i++)
            b.append(' ');
        }
        renderTarget(b, rt, false);
      }
    } else if (r.hasTarget()) {
      b.append(" -> ");
      renderTarget(b, r.getTarget().get(0), canBeAbbreviated);
    }
    if (r.hasRule()) {
      b.append(" then {\r\n");
      renderRules(b, r.getRule(), indent + 2);
      for (int i = 0; i < indent; i++)
        b.append(' ');
      b.append("}");
    } else if (!canBeAbbreviated) {
      if (r.hasDependent()) {
        b.append(" then ");
        boolean first = true;
        for (StructureMapGroupRuleDependentComponent rd : r.getDependent()) {
          if (first)
            first = false;
          else
            b.append(", ");
          b.append(rd.getName());
          b.append("(");
          boolean ifirst = true;
          for (StructureMapGroupRuleTargetParameterComponent rdp : rd.getParameter()) {
            if (ifirst)
              ifirst = false;
            else
              b.append(", ");
            renderTransformParam(b, rdp);
          }
          b.append(")");
        }
      }
    }
    if (r.hasName()) {
      // only put the name in if it wasn't auto-generated
      String autoGeneratedName = elementPathString(r.getSourceFirstRep());
      if (r.getSourceFirstRep().hasType())
        autoGeneratedName += Utilities.capitalize(r.getSourceFirstRep().getType());
      
      String ruleName = r.getName();
      if (!ruleName.equals(autoGeneratedName))
      {
        b.append(" \"");
        b.append(ruleName);
        b.append("\"");
      }
    }
    b.append(";");
    if (r.hasFormatCommentPost()) {
      b.append(" // ");
      b.append(r.getFormatCommentsPost().get(0));
    }
    b.append("\r\n");
  }

  private static boolean matchesName(String n, List<StructureMapGroupRuleSourceComponent> source) {
    if (source.size() != 1)
      return false;
    if (!source.get(0).hasElement())
      return false;
    String s = elementPathString(source.get(0));
    if (n.equals(s) || n.equals("\"" + s + "\""))
      return true;
    if (source.get(0).hasType()) {
      s = elementPathString(source.get(0)) + "-" + source.get(0).getType();
      return n.equals(s) || n.equals("\"" + s + "\"");
    }
    return false;
  }

  private static String ntail(String name) {
    if (name == null)
      return null;
    if (name.startsWith("\"")) {
      name = name.substring(1);
      name = name.substring(0, name.length() - 1);
    }
    return "\"" + (name.contains(".") ? name.substring(name.lastIndexOf(".") + 1) : name) + "\"";
  }

  private static boolean checkisSimple(StructureMapGroupRuleComponent r) {
    return
      (r.getSource().size() == 1 && r.getSourceFirstRep().hasElement() && r.getSourceFirstRep().hasVariable()) &&
        (r.getTarget().size() == 1 && r.getTargetFirstRep().hasVariable() && (r.getTargetFirstRep().getTransform() == null || r.getTargetFirstRep().getTransform() == StructureMapTransform.CREATE) && r.getTargetFirstRep().getParameter().size() == 0) &&
        (r.getDependent().size() == 0 || (r.getDependent().size() == 1 && StructureMapUtilities.DEF_GROUP_NAME.equals(r.getDependentFirstRep().getName()))) && (r.getRule().size() == 0);
  }

  public static String sourceToString(StructureMapGroupRuleSourceComponent r) {
    StringBuilder b = new StringBuilder();
    renderSource(b, r, false);
    return b.toString();
  }

  public static List<String> elementPath(StructureMapGroupRuleSourceComponent source) {
    return elementPath(source.getElement(), source, SOURCE_ELEMENT_EXTENSION);
  }

  public static List<String> elementPath(StructureMapGroupRuleTargetComponent target) {
    return elementPath(target.getElement(), target, TARGET_ELEMENT_EXTENSION);
  }

  private static List<String> elementPath(String element, BackboneElement component, String extensionUrl) {
    List<String> result = new ArrayList<>();
    if (element != null) {
      result.add(element);
    }
    for (Extension extension : component.getExtensionsByUrl(extensionUrl)) {
      if (extension.hasValue() && extension.getValue().primitiveValue() != null) {
        result.add(extension.getValue().primitiveValue());
      }
    }
    return result;
  }

  public static String elementPathString(StructureMapGroupRuleSourceComponent source) {
    return String.join(".", elementPath(source));
  }

  public static String elementPathString(StructureMapGroupRuleTargetComponent target) {
    return String.join(".", elementPath(target));
  }

  public static String renderElementPath(List<String> elements) {
    List<String> result = new ArrayList<>();
    for (String element : elements) {
      result.add(renderElementName(element));
    }
    return String.join(".", result);
  }

  private static void renderSource(StringBuilder b, StructureMapGroupRuleSourceComponent rs, boolean abbreviate) {
    b.append(rs.getContext());
    if (rs.getContext().equals("@search")) {
      b.append('(');
      b.append(rs.getElement());
      b.append(')');
    } else if (rs.hasElement()) {
      b.append('.');
      b.append(renderElementPath(elementPath(rs)));
    }
    if (rs.hasType()) {
      b.append(" : ");
      b.append(rs.getType());
    }
    if (rs.hasMin()) {
      b.append(" ");
      b.append(rs.getMin());
      b.append("..");
      b.append(rs.getMax());
    }

    if (rs.hasListMode()) {
      b.append(" ");
      b.append(rs.getListMode().toCode());
    }
    if (rs.hasDefaultValue()) {
      b.append(" default (");
      b.append(rs.getDefaultValue());
      b.append(")");
    }
    if (!abbreviate && rs.hasVariable()) {
      b.append(" as ");
      b.append(rs.getVariable());
    }
    if (rs.hasCondition()) {
      b.append(" where (");
      b.append(rs.getCondition());
      b.append(")");
    }
    if (rs.hasCheck()) {
      b.append(" check (");
      b.append(rs.getCheck());
      b.append(")");
    }
    if (rs.hasLogMessage()) {
      b.append(" log (");
      b.append(rs.getLogMessage());
      b.append(")");
    }
  }

  public static String targetToString(StructureMapGroupRuleTargetComponent rt) {
    StringBuilder b = new StringBuilder();
    renderTarget(b, rt, false);
    return b.toString();
  }

  /** if the element name is NOT a valid token then it needs backticks */
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "one anchored character class [A-Za-z_] followed by \\w*, anchored at both ends with ^ and $")
  public static String renderElementName(String name) {
    // if the name isn't a simple identifier, then escaping is required (\w is `A-Za-z0-9_`)
    // one anchored character class [A-Za-z_] followed by \w*, anchored at both ends with ^ and $
    boolean matches = name.matches("^[A-Za-z_]\\w*$");
    if (matches)
      return name;
    // Inside backticks the lexer treats \ as an escape and ` as the terminator,
    // so both must be escaped to round-trip through FHIRLexer.processConstant.
    return "`" + name.replace("\\", "\\\\").replace("`", "\\`") + "`";
  }

  private static void renderTarget(StringBuilder b, StructureMapGroupRuleTargetComponent rt, boolean abbreviate) {
    if (rt.hasContext()) {
      b.append(rt.getContext());
      if (rt.hasElement()) {
        b.append('.');
        b.append(renderElementPath(elementPath(rt)));
      }
    }
    if (!abbreviate && rt.hasTransform()) {
      if (rt.hasContext())
        b.append(" = ");
      if (rt.getTransform() == StructureMapTransform.COPY && rt.getParameter().size() == 1) {
        renderTransformParam(b, rt.getParameter().get(0));
      } else if (rt.getTransform() == StructureMapTransform.EVALUATE && rt.getParameter().size() == 1) {
        b.append("(");
        b.append(((StringType) rt.getParameter().get(0).getValue()).asStringValue());
        b.append(")");
      } else if (rt.getTransform() == StructureMapTransform.EVALUATE && rt.getParameter().size() == 2) {
        b.append(rt.getTransform().toCode());
        b.append("(");
        b.append(((IdType) rt.getParameter().get(0).getValue()).asStringValue());
        b.append(", ");
        b.append(((StringType) rt.getParameter().get(1).getValue()).asStringValue());
        b.append(")");
      } else {
        b.append(rt.getTransform().toCode());
        b.append("(");
        boolean first = true;
        for (StructureMapGroupRuleTargetParameterComponent rtp : rt.getParameter()) {
          if (first)
            first = false;
          else
            b.append(", ");
          renderTransformParam(b, rtp);
        }
        b.append(")");
      }
    }
    if (!abbreviate && rt.hasVariable()) {
      b.append(" as ");
      b.append(rt.getVariable());
    }
    for (org.hl7.fhir.r5.model.Enumeration<StructureMapTargetListMode> lm : rt.getListMode()) {
      b.append(" ");
      b.append(lm.getValue().toCode());
      if (lm.getValue() == StructureMapTargetListMode.SHARE) {
        b.append(" ");
        b.append(rt.getListRuleId());
      }
    }
  }

  public static String paramToString(StructureMapGroupRuleTargetParameterComponent rtp) {
    StringBuilder b = new StringBuilder();
    renderTransformParam(b, rtp);
    return b.toString();
  }

  private static void renderTransformParam(StringBuilder b, StructureMapGroupRuleTargetParameterComponent rtp) {
    try {
      if (rtp.hasValueBooleanType())
        b.append(rtp.getValueBooleanType().asStringValue());
      else if (rtp.hasValueDecimalType())
        b.append(rtp.getValueDecimalType().asStringValue());
      else if (rtp.hasValueIdType())
        b.append(rtp.getValueIdType().asStringValue());
      else if (rtp.hasValueIntegerType())
        b.append(rtp.getValueIntegerType().asStringValue());
      else
        b.append("'" + Utilities.escapeFhirPathString(rtp.getValueStringType().asStringValue()) + "'");
    } catch (FHIRException e) {
      e.printStackTrace();
      b.append("error!");
    }
  }

  private static void renderDoco(StringBuilder b, String doco) {
    if (Utilities.noString(doco))
      return;
    if (b != null && b.length() > 1 && b.charAt(b.length() - 1) != '\n' && b.charAt(b.length() - 1) != ' ') {
      b.append(" ");
    }
    b.append("// ");
    b.append(doco.replace("\r\n", " ").replace("\r", " ").replace("\n", " "));
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  private static void renderMultilineDoco(StringBuilder b, String doco, int indent) {
    if (Utilities.noString(doco))
      return;
    //simple character class split; safe
    String[] lines = doco.split("\\r?\\n");
    for (String line : lines) {
      for (int i = 0; i < indent; i++)
        b.append(' ');
      renderDoco(b, line);
      b.append("\r\n");
    }
  }
  private static void renderMultilineDoco(StringBuilder b, List<String> doco, int indent) {
    if (doco == null || doco.isEmpty())
      return;
    for (String line : doco) {
      for (int i = 0; i < indent; i++)
        b.append(' ');
      renderDoco(b, line);
      b.append("\r\n");
    }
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
      result.setStatus(PublicationStatus.DRAFT);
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
        result.setStatus(PublicationStatus.fromCode(lexer.readConstant("status")));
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
      result.setStatus(PublicationStatus.DRAFT);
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
    result.getContained().add(map);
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
      ConceptMapGroupComponent g = getGroup(map, n, null);
      g.addFormatCommentsPre(comments);
      lexer.token("=");
      String v = lexer.take();
      if (v.equals("provided")) {
        g.getUnmapped().setMode(ConceptMapGroupUnmappedMode.USESOURCECODE);
      } else
        throw lexer.error("Only unmapped mode PROVIDED is supported at this time");
    }
    while (!lexer.hasToken("}")) {
      List<String> comments = lexer.cloneComments();
      String srcs = readPrefix(prefixes, lexer);
      lexer.token(":");
      String sc = lexer.getCurrent().startsWith("\"") ? lexer.readConstant("code") : lexer.take();
      ConceptMapRelationship rel = readRelationship(lexer);
      String tgts = readPrefix(prefixes, lexer);
      ConceptMapGroupComponent g = getGroup(map, srcs, tgts);
      SourceElementComponent e = g.addElement();
      e.addFormatCommentsPre(comments);
      e.setCode(sc);
      if (e.getCode().startsWith("\"")) {
        e.setCode(lexer.processConstant(e.getCode()));
      }
      TargetElementComponent tgt = e.addTarget();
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

 

  private ConceptMapGroupComponent getGroup(ConceptMap map, String srcs, String tgts) {
    for (ConceptMapGroupComponent grp : map.getGroup()) {
      if (grp.getSource().equals(srcs))
        if (!grp.hasTarget() || tgts == null || tgts.equals(grp.getTarget())) {
          if (!grp.hasTarget() && tgts != null)
            grp.setTarget(tgts);
          return grp;
        }
    }
    ConceptMapGroupComponent grp = map.addGroup();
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


  private ConceptMapRelationship readRelationship(FHIRLexer lexer) throws FHIRLexerException {
    String token = lexer.take();
    if (token.equals("-"))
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


  private void parseUses(StructureMap result, FHIRLexer lexer) throws FHIRException {
    // Capture any comments that appeared on the lines IMMEDIATELY before this
    // `uses` keyword. This mirrors how parseGroup treats pre-group comments and
    // makes `// doc \n uses "..." as source` populate structure.documentation
    // in addition to the inline `uses "..." as source // doc` form.
    String preComment = lexer.getAllComments();
    lexer.token("uses");
    StructureMapStructureComponent st = result.addStructure();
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
      st.setMode(StructureMapModelMode.SOURCE);
      doco = lexer.tokenWithTrailingComment("source");
    } else if (lexer.getCurrent().equals("queried")) {
      st.setMode(StructureMapModelMode.QUERIED);
      doco = lexer.tokenWithTrailingComment("queried");
    } else if (lexer.getCurrent().equals("target")) {
      st.setMode(StructureMapModelMode.TARGET);
      doco = lexer.tokenWithTrailingComment("target");
    } else if (lexer.getCurrent().equals("produced")) {
      st.setMode(StructureMapModelMode.PRODUCED);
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
    StructureMapConstComponent cmp = result.addConst();
    cmp.setName(lexer.take());
    lexer.token("=");
    // `let` does not require parens in the grammar, so no warning — just canonicalise.
    cmp.setValue(parseFhirPathToCanonical(lexer, "let", false));
    lexer.skipToken(";");
  }

  private void parseGroup(StructureMap result, FHIRLexer lexer) throws FHIRException {
    String comment = lexer.getAllComments();
    lexer.token("group");
    StructureMapGroupComponent group = result.addGroup();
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
        group.setTypeMode(StructureMapGroupTypeMode.TYPEANDTYPES);
      } else {
        lexer.token("types");
        group.setTypeMode(StructureMapGroupTypeMode.TYPES);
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
          group.setTypeMode(StructureMapGroupTypeMode.TYPES);
          lexer.token("types");
        } else {
          lexer.token("type");
          lexer.token("+");
          group.setTypeMode(StructureMapGroupTypeMode.TYPEANDTYPES);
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
        parseRule(result, group.getRule(), lexer, true, 1);
      }
    } else {
      while (lexer.hasToken("input"))
        parseInput(group, lexer, false);
      while (!lexer.hasToken("endgroup")) {
        if (lexer.done())
          throw lexer.error("premature termination expecting 'endgroup'");
        parseRule(result, group.getRule(), lexer, false, 1);
      }
    }
    group.addFormatCommentsPost(lexer.getComments());
    lexer.next();
    if (newFmt && lexer.hasToken(";"))
      lexer.next();
  }

 
  
  private void parseInput(StructureMapGroupComponent group, FHIRLexer lexer, boolean newFmt) throws FHIRException {
    StructureMapGroupInputComponent input = group.addInput();
    if (newFmt) {
      input.setMode(StructureMapInputMode.fromCode(lexer.take()));
    } else
      lexer.token("input");
    input.setName(lexer.take());
    if (lexer.hasToken(":")) {
      lexer.token(":");
      input.setType(lexer.take());
    }
    if (!newFmt) {
      lexer.token("as");
      input.setMode(StructureMapInputMode.fromCode(lexer.take()));
      input.setDocumentation(lexer.getAllComments());
      lexer.skipToken(";");
    }
  }


  // The deepest nesting of rules (rule ... then { rule ... then { ... } }) that is read: the same limit as FmlParser has.
  // The rules are parsed, and then worked on, by recursion, so without a limit deeply nested rules end in a StackOverflowError
  private static final int MAX_RULE_NESTING = 250;

  private void parseRule(StructureMap map, List<StructureMapGroupRuleComponent> list, FHIRLexer lexer, boolean newFmt, int depth) throws FHIRException {
    if (depth > MAX_RULE_NESTING) {
      throw lexer.error("The rules are nested too deeply (more than " + MAX_RULE_NESTING + " levels)");
    }
    StructureMapGroupRuleComponent rule = new StructureMapGroupRuleComponent();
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
      rule.getSourceFirstRep().setElement(elementName);
      rule.getSourceFirstRep().setVariable(AUTO_VAR_NAME);
      rule.getTargetFirstRep().setElement(elementName);
      rule.getTargetFirstRep().setVariable(AUTO_VAR_NAME);
      rule.getTargetFirstRep().setTransform(StructureMapTransform.CREATE);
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
        StructureMapGroupRuleComponent newRule = new StructureMapGroupRuleComponent();
        list.add(newRule);
        newRule.setName(Utilities.makeId(namePrefix + element));
        newRule.getSourceFirstRep().setContext(sourceContext);
        newRule.getSourceFirstRep().setElement(element);
        newRule.getSourceFirstRep().setVariable(AUTO_VAR_NAME);
        newRule.getTargetFirstRep().setContext(targetContext);
        newRule.getTargetFirstRep().setElement(element);
        newRule.getTargetFirstRep().setVariable(AUTO_VAR_NAME);
        newRule.getTargetFirstRep().setTransform(StructureMapTransform.CREATE);
      }

    } else {

      if (lexer.hasToken("then")) {
        lexer.token("then");
        if (lexer.hasToken("{")) {
          lexer.token("{");
          while (!lexer.hasToken("}")) {
            if (lexer.done())
              throw lexer.error("premature termination expecting '}' in nested group");
            parseRule(map, rule.getRule(), lexer, newFmt, depth + 1);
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
        rule.getTargetFirstRep().setTransform(StructureMapTransform.CREATE); // with no parameter - e.g. imply what is to be created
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
          if (rule.getSource().size() != 1 || !rule.getSourceFirstRep().hasElement() && exceptionsForChecks )
            throw lexer.error("Complex rules must have an explicit name");
          // Auto-generate a custom rule name
          if (rule.getSourceFirstRep().hasType())
            rule.setName(elementPathString(rule.getSourceFirstRep()) + Utilities.capitalize(rule.getSourceFirstRep().getType()));
          else
            rule.setName(elementPathString(rule.getSourceFirstRep()));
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

  private boolean isSimpleSyntax(StructureMapGroupRuleComponent rule) {
    return
      (rule.getSource().size() == 1 && rule.getSourceFirstRep().hasContext() && rule.getSourceFirstRep().hasElement() && !rule.getSourceFirstRep().hasVariable()) &&
        (rule.getTarget().size() == 1 && rule.getTargetFirstRep().hasContext() && rule.getTargetFirstRep().hasElement() && !rule.getTargetFirstRep().hasVariable() && !rule.getTargetFirstRep().hasParameter()) &&
        (rule.getDependent().size() == 0 && rule.getRule().size() == 0);
  }


 
  private void parseRuleReference(StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRLexerException {
    StructureMapGroupRuleDependentComponent ref = rule.addDependent();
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

 
  private void parseSource(StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRException {
    StructureMapGroupRuleSourceComponent source = rule.addSource();
    source.setContext(lexer.take());
    if (source.getContext().equals("search") && lexer.hasToken("(")) {
      source.setContext("@search");
      lexer.take();
      // Outer `(` already consumed above, so the FML grammar's required parens are
      // structurally present. Canonicalise to collapse any redundant inner wrapping.
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "@search", false);
      source.setUserData(MAP_SEARCH_EXPRESSION, node);
      source.setElement(node.toString());
      lexer.token(")");
    } else {
      while (lexer.hasToken(".")) {
        lexer.token(".");
        addSourceElement(source, readAsStringOrProcessedConstant(lexer.take(), lexer));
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
      source.setListMode(StructureMapSourceListMode.fromCode(lexer.take()));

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

  private void addSourceElement(StructureMapGroupRuleSourceComponent source, String element) {
    if (!source.hasElement()) {
      source.setElement(element);
    } else {
      source.addExtension(SOURCE_ELEMENT_EXTENSION, new StringType(element));
    }
  }

  private void addTargetElement(StructureMapGroupRuleTargetComponent target, String element) {
    if (!target.hasElement()) {
      target.setElement(element);
    } else {
      target.addExtension(TARGET_ELEMENT_EXTENSION, new StringType(element));
    }
  }
 
  private void parseTarget(StructureMapGroupRuleComponent rule, FHIRLexer lexer) throws FHIRException {
    StructureMapGroupRuleTargetComponent target = rule.addTarget();
    String start = lexer.take();
    if (lexer.hasToken(".")) {
      target.setContext(start);
      start = null;
      while (lexer.hasToken(".")) {
        lexer.token(".");
        addTargetElement(target, readAsStringOrProcessedConstant(lexer.take(), lexer));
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
      target.setTransform(StructureMapTransform.EVALUATE);
      ExpressionNode node = parseFhirPathToCanonicalNode(lexer, "evaluate", false);
      target.setUserData(MAP_EXPRESSION, node);
      target.addParameter().setValue(new StringType(node.toString()));
      lexer.token(")");
    } else if (lexer.hasToken("(")) {
      target.setTransform(StructureMapTransform.fromCode(name));
      lexer.token("(");
      if (target.getTransform() == StructureMapTransform.EVALUATE) {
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
        target.setTransform(StructureMapTransform.COPY);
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
        target.addListMode(StructureMapTargetListMode.SHARE);
        if (lexer.done() || Utilities.existsInList(lexer.getCurrent(), ";", ",", "then", "}", "first", "last", "share", "single")) {
          throw lexer.error("'share' target list mode requires a listRuleId (e.g. 'share myId')");
        }
        target.setListRuleId(lexer.take());
      } else if (mode.equals("first")) {
        target.addListMode(StructureMapTargetListMode.FIRST);
      } else if (mode.equals("last")) {
        target.addListMode(StructureMapTargetListMode.LAST);
      } else { // "single"
        target.addListMode(StructureMapTargetListMode.SINGLE);
      }
      if (Utilities.existsInList(lexer.getCurrent(), "first", "last", "share", "single")) {
        throw lexer.error("only one list mode is permitted on a target");
      }
    }
  }

 
  private void parseParameter(StructureMapGroupRuleDependentComponent ref, FHIRLexer lexer) throws FHIRLexerException, FHIRFormatError {
    if (!lexer.isConstant()) {
      ref.addParameter().setValue(new IdType(lexer.take()));
    } else if (lexer.isStringConstant())
      ref.addParameter().setValue(new StringType(lexer.readConstant("??")));
    else {
      ref.addParameter().setValue(readConstant(lexer.take(), lexer));
    }
  }

  private void parseParameter(StructureMapGroupRuleTargetComponent target, FHIRLexer lexer) throws FHIRLexerException, FHIRFormatError {
    DataType value;
    if (!lexer.isConstant()) {
      value = new IdType(lexer.take());
    } else if (lexer.isStringConstant())
      value = new StringType(lexer.readConstant("??"));
    else {
      value = readConstant(lexer.take(), lexer);
    }
    target.addParameter().setValue(value);
    if (target.getTransform() == StructureMapTransform.TRANSLATE && target.getParameter().size() == 2
        && value instanceof StringType && value.primitiveValue().startsWith("#")) {
      value.addExtension(ExtensionDefinitions.EXT_REFERENCES_CONTAINED, new Reference(value.primitiveValue()));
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
    return getModelType(map, StructureMapInputMode.TARGET, StructureMapModelMode.TARGET);
  }

  /**
   * The definition of the type the map reads: see {@link #getModelType}
   */
  public StructureDefinition getSourceType(StructureMap map) throws FHIRException {
    return getModelType(map, StructureMapInputMode.SOURCE, StructureMapModelMode.SOURCE);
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
  public StructureDefinition getModelType(StructureMap map, StructureMapInputMode inputMode, StructureMapModelMode modelMode) throws FHIRException {
    String label = inputMode.toCode();
    if (map.getGroup().isEmpty())
      throw new FHIRException("Unable to determine the " + label + " type: map " + map.getUrl() + " has no groups");
    StructureMapGroupInputComponent input = null;
    for (StructureMapGroupInputComponent gp : map.getGroupFirstRep().getInput()) {
      if (gp.getMode() == inputMode) {
        if (input != null)
          throw new FHIRException("Multiple " + label + " inputs found in the first group of map " + map.getUrl());
        input = gp;
      }
    }
    String type = input == null ? null : input.getType();
    List<StructureMapStructureComponent> uses = new ArrayList<>();
    for (StructureMapStructureComponent u : map.getStructure()) {
      if (u.getMode() == modelMode)
        uses.add(u);
    }

    if (type != null) {
      for (StructureMapStructureComponent u : uses) {
        if (u.hasAlias() && u.getAlias().equals(type))
          return fetchUses(map, u, label);
      }
      for (StructureMapStructureComponent u : uses) {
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

  private StructureDefinition fetchUses(StructureMap map, StructureMapStructureComponent uses, String label) {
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
      org.hl7.fhir.r5.model.Property property = item.getNamedProperty(name.hashCode(), name, false);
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
    for (Base v : item.listChildrenByName(name, true))
      if (v != null)
        result.add(v);
  }

  /**
   * The main entry point for the transformer. It will transform the source into the target according to the rules in the map.
   * @param appInfo the application-specific context information (note: this is NOT the same as the objContext used in the fhirpath engine functions/interfaces)
   * @param source input resource or element to be transformed
   * @param map the structure map that defines the transformation rules
   * @param target the target resource or element to be populated by the transformation
   * @throws FHIRException
   */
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
    if (fpe == null) {
      throw new Error("This method is not supported because no context was provided");
    }
    TransformContext context = new TransformContext(appInfo);
    log("Start Transform " + map.getUrl());
    StructureMapGroupComponent g = map.getGroup().get(0);

    Variables vars = new Variables(makeExecutionLimits());
    vars.add(VariableMode.INPUT, getInputName(g, StructureMapInputMode.SOURCE, "source"), source);
    if (target != null)
      vars.add(VariableMode.OUTPUT, getInputName(g, StructureMapInputMode.TARGET, "target"), target);
    else if (getInputName(g, StructureMapInputMode.TARGET, null) != null) {
      String type = getInputType(g, StructureMapInputMode.TARGET);
      throw new FHIRException("not handled yet: creating a type of " + type);
    }

    executeGroup("", context, map, vars, g, true);
    if (target instanceof Element)
      ((Element) target).sort();
  }

  private String getInputType(StructureMapGroupComponent g, StructureMapInputMode mode) {
    String type = null;
    for (StructureMapGroupInputComponent inp : g.getInput()) {
      if (inp.getMode() == mode)
        if (type != null)
          throw new DefinitionException("This engine does not support multiple source inputs");
        else
          type = inp.getType();
    }
    return type;
  }

  private String getInputName(StructureMapGroupComponent g, StructureMapInputMode mode, String def) throws DefinitionException {
    String name = null;
    for (StructureMapGroupInputComponent inp : g.getInput()) {
      if (inp.getMode() == mode)
        if (name != null)
          throw new DefinitionException("This engine does not support multiple source inputs");
        else
          name = inp.getName();
    }
    return name == null ? def : name;
  }

  private void executeGroup(String indent, TransformContext context, StructureMap map, Variables vars, StructureMapGroupComponent group, boolean atRoot) throws FHIRException {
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

  private void executeGroupInner(String indent, TransformContext context, StructureMap map, Variables vars, StructureMapGroupComponent group, boolean atRoot) throws FHIRException {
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

      for (StructureMapGroupRuleComponent r : group.getRule()) {
        executeRule(indent + "  ", context, map, vars, group, r, atRoot);
      }
    } finally {
      vars.setConstants(callerConstants);
    }
  }

  private void executeRule(String indent, TransformContext context, StructureMap map, Variables vars, StructureMapGroupComponent group, StructureMapGroupRuleComponent rule, boolean atRoot) throws FHIRException {
    checkRule(vars);
    log(indent + "rule : " + rule.getName() + "; vars = " + vars.summary());
    Variables srcVars = vars.copy();
    if (rule.getSource().size() != 1)
      throw new FHIRException("Rule \"" + rule.getName() + "\": multiple sources not supported yet");
    List<Variables> source = processSource(rule.getName(), context, srcVars, rule.getSource().get(0), map.getUrl(), indent);
    if (source != null) {
      for (Variables v : source) {
        checkTime(vars);
        for (StructureMapGroupRuleTargetComponent t : rule.getTarget()) {
          processTarget(map.getName()+"|"+group.getName()+"|"+rule.getName(), context, v, map, group, t, rule.getSource().size() == 1 ? rule.getSourceFirstRep().getVariable() : null, atRoot, vars);
        }
        if (rule.hasRule()) {
          for (StructureMapGroupRuleComponent childrule : rule.getRule()) {
            executeRule(indent + "  ", context, map, v, group, childrule, false);
          }
        } else if (rule.hasDependent()) {
          for (StructureMapGroupRuleDependentComponent dependent : rule.getDependent()) {
            executeDependency(indent + "  ", context, map, v, group, dependent);
          }
        } else if (rule.getSource().size() == 1 && rule.getSourceFirstRep().hasVariable() && rule.getTarget().size() == 1 && rule.getTargetFirstRep().hasVariable() && rule.getTargetFirstRep().getTransform() == StructureMapTransform.CREATE && !rule.getTargetFirstRep().hasParameter()) {
          // simple inferred, map by type
          if (debug) {
            log(v.summary());
          }
          Base src = v.get(VariableMode.INPUT, rule.getSourceFirstRep().getVariable());
          Base tgt = v.get(VariableMode.OUTPUT, rule.getTargetFirstRep().getVariable());
          String srcType = src.fhirType();
          String tgtType = tgt.fhirType();
          ResolvedGroup defGroup = resolveGroupByTypes(map, rule.getName(), group, srcType, tgtType);
          if (defGroup != null){
            Variables vdef = new Variables(vars.getExecutionLimits());
            vdef.add(VariableMode.INPUT, defGroup.getTargetGroup().getInput().get(0).getName(), src);
            vdef.add(VariableMode.OUTPUT, defGroup.getTargetGroup().getInput().get(1).getName(), tgt);
            executeGroup(indent + "  ", context, defGroup.getTargetMap(), vdef, defGroup.getTargetGroup(), false);
          }
          else if (srcType.equals(tgtType))
          {
            // There's no group to call, and we didn't throw, so the types are the same, just copy
            src.assignValues(tgt);
          }
        }
      }
    }
  }

  private void executeDependency(String indent, TransformContext context, StructureMap map, Variables vin, StructureMapGroupComponent group, StructureMapGroupRuleDependentComponent dependent) throws FHIRException {
    ResolvedGroup rg = resolveGroupReference(map, group, dependent.getName());

    if (rg.getTargetGroup().getInput().size() != dependent.getParameter().size()) {
      throw new FHIRException("Rule '" + dependent.getName() + "' has " + rg.getTargetGroup().getInput().size() + " but the invocation has " + dependent.getParameter().size() + " variables");
    }
    Variables v = new Variables(vin.getExecutionLimits());
    for (int i = 0; i < rg.getTargetGroup().getInput().size(); i++) {
      StructureMapGroupInputComponent input = rg.getTargetGroup().getInput().get(i);
      StructureMapGroupRuleTargetParameterComponent rdp = dependent.getParameter().get(i);
      String var = rdp.getValue().primitiveValue();
      VariableMode mode = input.getMode() == StructureMapInputMode.SOURCE ? VariableMode.INPUT : VariableMode.OUTPUT;
      Base vv = vin.get(mode, var);
      if (vv == null && mode == VariableMode.INPUT) //* once source, always source. but target can be treated as source at user convenient
        vv = vin.get(VariableMode.OUTPUT, var);
      if (vv == null)
        throw new FHIRException("Rule '" + dependent.getName() + "' " + mode.toString() + " variable '" + input.getName() + "' named as '" + var + "' has no value (vars = " + vin.summary() + ")");
      v.add(mode, input.getName(), vv);
    }
    executeGroup(indent + "  ", context, rg.getTargetMap(), v, rg.getTargetGroup(), false);
  }

  private String determineTypeFromSourceType(StructureMap map, StructureMapGroupComponent source, Base base, String[] types) throws FHIRException {
    String type = base.fhirType();
    String kn = "type^" + type;
    if (source.hasUserData(kn))
      return source.getUserString(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMapGroupComponent grp : map.getGroup()) {
      if (matchesByType(map, grp, type)) {
        if (res.getTargetMap() == null) {
          res.setTargetMap(map);
          res.setTargetGroup(grp);
        } else
          throw new FHIRException("Multiple possible matches looking for default rule for '" + type + "'");
      }
    }
    if (res.getTargetMap() != null) {
      String result = getActualType(res.getTargetMap(), res.getTargetGroup().getInput().get(1).getType());
      source.setUserData(kn, result);
      return result;
    }

    for (UriType imp : map.getImport()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMapGroupComponent grp : impMap.getGroup()) {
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
    String result = getActualType(res.getTargetMap(), res.getTargetGroup().getInput().get(1).getType()); // should be .getType, but R2...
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
      StructureMap sm = worker.fetchResource(StructureMap.class, value, IWorkerContext.VersionResolutionRules.defaultRule());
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

  private ResolvedGroup resolveGroupByTypes(StructureMap map, String ruleid, StructureMapGroupComponent source, String srcType, String tgtType) throws FHIRException {
    String kn = "types^" + srcType + ":" + tgtType;
    if (source.hasUserData(kn))
      return (ResolvedGroup) source.getUserData(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMapGroupComponent grp : map.getGroup()) {
      if (matchesByType(map, grp, srcType, tgtType)) {
        if (res.getTargetMap() == null) {
          res.setTargetMap(map);
          res.setTargetGroup(grp);
        } else
          throw new FHIRException("Multiple possible matches looking for rule for '" + srcType + "/" + tgtType + "', from rule '" + ruleid + "'");
      }
    }
    if (res.getTargetMap() != null) {
      source.setUserData(kn, res);
      return res;
    }

    for (UriType imp : map.getImport()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMapGroupComponent grp : impMap.getGroup()) {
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

    // These are the same type, so we should be able to handle these directly.
    if (res.getTargetGroup() == null && srcType.equals(tgtType))
      return null;

    if (res.getTargetGroup() == null)
      throw new FHIRException("No matches found for rule for '" + srcType + " to " + tgtType + "' from " + map.getUrl() + ", from rule '" + ruleid + "'");
    source.setUserData(kn, res);
    return res;
  }


  private boolean matchesByType(StructureMap map, StructureMapGroupComponent grp, String type) throws FHIRException {
    if (grp.getTypeMode() != StructureMapGroupTypeMode.TYPEANDTYPES)
      return false;
    if (grp.getInput().size() != 2 || grp.getInput().get(0).getMode() != StructureMapInputMode.SOURCE || grp.getInput().get(1).getMode() != StructureMapInputMode.TARGET)
      return false;
    return matchesType(map, type, grp.getInput().get(0).getType());
  }

  private boolean matchesByType(StructureMap map, StructureMapGroupComponent grp, String srcType, String tgtType) throws FHIRException {
    if (!grp.hasTypeMode())
      return false;
    if (grp.getInput().size() != 2 || grp.getInput().get(0).getMode() != StructureMapInputMode.SOURCE || grp.getInput().get(1).getMode() != StructureMapInputMode.TARGET)
      return false;
    if (!grp.getInput().get(0).hasType() || !grp.getInput().get(1).hasType())
      return false;
    return matchesType(map, srcType, grp.getInput().get(0).getType()) && matchesType(map, tgtType, grp.getInput().get(1).getType());
  }

  private boolean matchesType(StructureMap map, String actualType, String statedType) throws FHIRException {
    // check the aliases
    for (StructureMapStructureComponent imp : map.getStructure()) {
      if (imp.hasAlias() && statedType.equals(imp.getAlias())) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd != null)
          statedType = sd.getType();
        break;
      }
    }

    if (Utilities.isAbsoluteUrl(actualType)) {
      StructureDefinition sd = worker.fetchResource(StructureDefinition.class, actualType, IWorkerContext.VersionResolutionRules.defaultRule());
      if (sd != null)
        actualType = sd.getType();
    }
    if (Utilities.isAbsoluteUrl(statedType)) {
      StructureDefinition sd = worker.fetchResource(StructureDefinition.class, statedType, IWorkerContext.VersionResolutionRules.defaultRule());
      if (sd != null)
        statedType = sd.getType();
    }
    return actualType.equals(statedType);
  }

  private String getActualType(StructureMap map, String statedType) throws FHIRException {
    // check the aliases
    for (StructureMapStructureComponent imp : map.getStructure()) {
      if (imp.hasAlias() && statedType.equals(imp.getAlias())) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd == null)
          throw new FHIRException("Unable to resolve structure " + imp.getUrl());
        return sd.getId(); // should be sd.getType(), but R2...
      }
    }
    return statedType;
  }


  private ResolvedGroup resolveGroupReference(StructureMap map, StructureMapGroupComponent source, String name) throws FHIRException {
    String kn = "ref^" + name;
    if (source.hasUserData(kn))
      return (ResolvedGroup) source.getUserData(kn);

    ResolvedGroup res = new ResolvedGroup(null, null);
    for (StructureMapGroupComponent grp : map.getGroup()) {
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

    for (UriType imp : map.getImport()) {
      List<StructureMap> impMapList = findMatchingMaps(imp.getValue());
      if (impMapList.size() == 0)
        throw new FHIRException("Unable to find map(s) for " + imp.getValue());
      for (StructureMap impMap : impMapList) {
        if (!impMap.getUrl().equals(map.getUrl())) {
          for (StructureMapGroupComponent grp : impMap.getGroup()) {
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

  private List<Variables> processSource(String ruleId, TransformContext context, Variables vars, StructureMapGroupRuleSourceComponent src, String pathForErrors, String indent) throws FHIRException {
    List<Base> items;
    if (src.getContext().equals("@search")) {
      ExpressionNode expr = (ExpressionNode) src.getUserData(MAP_SEARCH_EXPRESSION);
      if (expr == null) {
        expr = fpe.parse(src.getElement());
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
        for (String element : elementPath(src)) {
          List<Base> children = new ArrayList<>();
          for (Base parent : items) {
            getChildrenByName(parent, element, children);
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

  private void processTarget(String rulePath, TransformContext context, Variables vars, StructureMap map, StructureMapGroupComponent group, StructureMapGroupRuleTargetComponent tgt, String srcVar, boolean atRoot, Variables sharedVars) throws FHIRException {
    List<String> elements = elementPath(tgt);
    String element = elements.isEmpty() ? null : elements.get(elements.size() - 1);
    Base dest = null;
    if (tgt.hasContext()) {
      dest = vars.get(VariableMode.OUTPUT, tgt.getContext());
      if (dest == null) {
        throw new FHIRException("Rul \"" + rulePath + "\": target context not known: " + tgt.getContext());
      }
    }
    Base v = !tgt.hasTransform() && tgt.hasListMode(StructureMapTargetListMode.SHARE)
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
            org.hl7.fhir.r5.model.Property targetProperty = dest.getNamedProperty(propertyName.hashCode(), propertyName, false);
            if (targetProperty != null && targetProperty.getName().endsWith("[x]")) {
              String baseName = targetProperty.getName().replace("[x]", "");
              if (!propertyName.equals(baseName) && !propertyName.equals(targetProperty.getName())
                  && !propertyName.equals(baseName + Utilities.capitalize(v.fhirType()))) {
                throw new FHIRException("Cannot assign " + v.fhirType() + " to choice property " + propertyName);
              }
              propertyName = baseName;
            }
          }
          v = dest.setProperty(propertyName.hashCode(), propertyName, v); // reset v because some implementations may have to rewrite v when setting the value
        } catch (Exception e) {
          throw new FHIRException("Error setting "+element+" on "+dest.fhirType()+" for rule "+rulePath+" to value "+v.toString()+": "+e.getMessage(), e);
        }
      }
    } else if (dest != null && v == null) {
      if (tgt.hasListMode(StructureMapTargetListMode.SHARE)) {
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
      org.hl7.fhir.r5.model.Property p = dest.getNamedProperty(name.hashCode(), name, false);
      if (p != null && p.getName().endsWith("[x]")
          && name.equals(p.getName().replace("[x]", Utilities.capitalize(p.getTypeCode())))) {
        if (!p.isList()) {
          for (Base value : p.getValues()) {
            if (value.fhirType().equals(p.getTypeCode())) {
              return value;
            }
          }
        }
        String baseName = p.getName().replace("[x]", "");
        return dest.setProperty(baseName.hashCode(), baseName, typeFactory(p.getTypeCode()));
      }
    }
    return dest.makeProperty(name.hashCode(), name);
  }

  private Base runTransform(String rulePath, TransformContext context, StructureMap map, StructureMapGroupComponent group, StructureMapGroupRuleTargetComponent tgt, Variables vars, Base dest, String element, String srcVar, boolean root) throws FHIRException {
    try {
      switch (tgt.getTransform()) {
        case CREATE:
          String tn;
          if (tgt.getParameter().isEmpty()) {
            // we have to work out the type. First, we see if there is a single type for the target. If there is, we use that
            String[] types = dest.getTypesForProperty(element.hashCode(), element);
            if (types.length == 1 && !"*".equals(types[0]) && !types[0].equals("Resource"))
              tn = types[0];
            else if (srcVar != null) {
              tn = determineTypeFromSourceType(map, group, vars.get(VariableMode.INPUT, srcVar), types);
            } else
              throw new FHIRException("Cannot determine type implicitly because there is no single input variable");
          } else {
            tn = getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString());
            // ok, now we resolve the type name against the import statements
            for (StructureMapStructureComponent uses : map.getStructure()) {
              if (uses.getMode() == StructureMapModelMode.TARGET && uses.hasAlias() && tn.equals(uses.getAlias())) {
                tn = uses.getUrl();
                break;
              }
            }
          }
          Base res = services != null ? services.createType(context.getAppInfo(), tn, profileUtilities) : typeFactory(tn);
          if (res.isResource() && !res.fhirType().equals("Parameters")) {
//	        res.setIdBase(tgt.getParameter().size() > 1 ? getParamString(vars, tgt.getParameter().get(0)) : UUID.randomUUID().toString().toLowerCase());
            if (services != null)
              res = services.createResource(context.getAppInfo(), res, root);
          }
          if (tgt.hasUserData(UserDataNames.map_profile))
            res.setUserData(UserDataNames.map_profile, tgt.getUserData(UserDataNames.map_profile));
          return res;
        case COPY:
          Base val = getParam(vars, tgt.getParameter().get(0));
          return val != null ? val.copy() : val;
        case EVALUATE:
          ExpressionNode expr = (ExpressionNode) tgt.getUserData(MAP_EXPRESSION);
          if (expr == null) {
            expr = fpe.parse(getParamStringNoNull(vars, tgt.getParameter().get(tgt.getParameter().size() - 1), tgt.toString()));
            tgt.setUserData(MAP_EXPRESSION, expr);
          }
          List<Base> v = fpe.evaluate(vars, null, null, tgt.getParameter().size() == 2 ? getParam(vars, tgt.getParameter().get(0)) : new BooleanType(false), expr);
          if (v.size() == 0)
            return null;
          else if (v.size() != 1)
            throw new FHIRException("Rule \"" + rulePath+ "\": Evaluation of " + expr.toString() + " returned " + v.size() + " objects");
          else
            return v.get(0);

        case TRUNCATE:
          String src = getParamString(vars, tgt.getParameter().get(0));
          String len = getParamStringNoNull(vars, tgt.getParameter().get(1), tgt.toString());
          if (Utilities.isInteger(len)) {
            int l = Integer.parseInt(len);
            if (src.length() > l)
              src = src.substring(0, l);
          }
          return new StringType(src);
        case ESCAPE:
          throw new FHIRException("Rule \"" + rulePath + "\": Transform " + tgt.getTransform().toCode() + " not supported yet");
        case CAST:
          src = getParamString(vars, tgt.getParameter().get(0));
          if (tgt.getParameter().size() == 1)
            throw new FHIRException("Implicit type parameters on cast not yet supported");
          String t = getParamString(vars, tgt.getParameter().get(1));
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
          StringBuilder sb = new StringBuilder(getParamString(vars, tgt.getParameter().get(0)));
          for (int i = 1; i < tgt.getParameter().size(); i++) {
            var appValue = getParamString(vars, tgt.getParameter().get(i));
            sb.append(appValue == null ? "" : appValue);
          }
          checkLength(vars, sb.length());
          return new StringType(sb.toString());
        case TRANSLATE:
          return translate(context, map, vars, tgt.getParameter());
        case REFERENCE:
          Base b = getParam(vars, tgt.getParameter().get(0));
          if (b == null)
            throw new FHIRException("Rule \"" + rulePath + "\": Unable to find parameter " + ((IdType) tgt.getParameter().get(0).getValue()).asStringValue());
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
          b = getParam(vars, tgt.getParameter().get(0));
          if (b instanceof Resource)
            return new UriType("urn:uuid:" + ((Resource) b).getId());
          else
            throw new FHIRException("Rule \"" + rulePath + "\": Transform engine cannot point at an element of type " + b.fhirType());
        case CC:
          // cc(system, code [, display]), or cc(text) for a CodeableConcept with only a text value
          CodeableConcept cc = new CodeableConcept();
          String display = null;
          if (tgt.getParameter().size() == 1) {
            cc.setText(getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString()));
            return cc;
          }
          if (tgt.getParameter().size() > 2) {
            display = getParamStringNoNull(vars, tgt.getParameter().get(2), tgt.toString());
          }
          cc.addCoding(buildCoding(getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString()), getParamStringNoNull(vars, tgt.getParameter().get(1), tgt.toString()), display));
          return cc;
        case C:
          String displayForCoding = null;
          if (tgt.getParameter().size() > 2) {
            displayForCoding = getParamStringNoNull(vars, tgt.getParameter().get(2), tgt.toString());
          }
          Coding c = buildCoding(getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString()), getParamStringNoNull(vars, tgt.getParameter().get(1), tgt.toString()), displayForCoding);
          return c;
        case ID:
          if (tgt.getParameter().size() != 2 && tgt.getParameter().size() != 3) {
            throw new FHIRException("Transform id requires 2 or 3 parameters");
          }
          org.hl7.fhir.r5.model.Identifier id = new org.hl7.fhir.r5.model.Identifier();
          id.setSystem(getParamString(vars, tgt.getParameter().get(0)));
          id.setValue(getParamString(vars, tgt.getParameter().get(1)));
          if (tgt.getParameter().size() == 3) {
            // The optional type parameter is a code from the identifier type value set (https://hl7.org/fhir/valueset-identifier-type.html)
            var typeCode = getParamString(vars, tgt.getParameter().get(2));
            id.setType(new CodeableConcept().addCoding(new Coding().setSystem("http://terminology.hl7.org/CodeSystem/v2-0203").setCode(typeCode)));
          }
          return id;
        case CP:
          if (tgt.getParameter().size() == 2) {
            org.hl7.fhir.r5.model.ContactPoint cp = new org.hl7.fhir.r5.model.ContactPoint();
            cp.setSystem(ContactPoint.ContactPointSystem.fromCode(getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString())));
            cp.setValue(getParamString(vars, tgt.getParameter().get(1)));
            return cp;
          } else if (tgt.getParameter().size() == 1) {
            return contactPointForValue(getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString()));
          } else {
            throw new FHIRException("Transform cp requires 1 or 2 parameters");
          }
        case QTY:
          int qtyParameterCount = tgt.getParameter().size();
          if (qtyParameterCount != 1 && qtyParameterCount != 2 && qtyParameterCount != 4) {
            throw new FHIRException("Transform qty requires 1, 2, or 4 parameters");
          }
          if (qtyParameterCount == 1) {
            return parseQuantityText(getParamString(vars, tgt.getParameter().get(0)));
          }
          org.hl7.fhir.r5.model.Quantity qty = new org.hl7.fhir.r5.model.Quantity();
          String qtyValueString = getParamStringNoNull(vars, tgt.getParameter().get(0), tgt.toString());
          java.math.BigDecimal qtyValue;
          try {
            qtyValue = new java.math.BigDecimal(qtyValueString);
          } catch (NumberFormatException e) {
            throw new FHIRException("Transform qty: the value \"" + qtyValueString + "\" is not a decimal number", e);
          }
          var qtyUnit = getParamString(vars, tgt.getParameter().get(1));
          qty.setValue(qtyValue);
          qty.setUnit(qtyUnit);
          if (qtyParameterCount == 4) {
            var qtySystem = getParamString(vars, tgt.getParameter().get(2));
            qty.setSystem(qtySystem);
            var qtyCode = getParamString(vars, tgt.getParameter().get(3));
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

  private org.hl7.fhir.r5.model.Quantity parseQuantityText(String text) throws FHIRException {
    String valueAndUnit = text == null ? "" : text.trim();
    String comparator = null;
    if (valueAndUnit.startsWith("<=") || valueAndUnit.startsWith(">=") || valueAndUnit.startsWith("ad")) {
      comparator = valueAndUnit.substring(0, 2);
      valueAndUnit = valueAndUnit.substring(2).trim();
    } else if (valueAndUnit.startsWith("<") || valueAndUnit.startsWith(">")) {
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
      org.hl7.fhir.r5.model.Quantity qty = new org.hl7.fhir.r5.model.Quantity();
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
        return Manager.build(worker, sd, profileUtilities);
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
    ValueSet vs = Utilities.noString(uri) ? null : worker.fetchResourceWithException(ValueSet.class, uri, IWorkerContext.VersionResolutionRules.defaultRule());
    if (vs != null) {
      ValueSetExpansionOutcome vse = worker.expandVS(vs, true, false);
      if (vse.getError() != null)
        throw new FHIRException(vse.getError());
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (ValueSetExpansionContainsComponent t : vse.getValueset().getExpansion().getContains()) {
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


  private String getParamStringNoNull(Variables vars, StructureMapGroupRuleTargetParameterComponent parameter, String message) throws FHIRException {
    Base b = getParam(vars, parameter);
    if (b == null)
      throw new FHIRException("Unable to find a value for " + parameter.toString() + ". Context: " + message);
    if (!b.hasPrimitiveValue())
      throw new FHIRException("Found a value for " + parameter.toString() + ", but it has a type of " + b.fhirType() + " and cannot be treated as a string. Context: " + message);
    return b.primitiveValue();
  }

  private String getParamString(Variables vars, StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
    Base b = getParam(vars, parameter);
    if (b == null || !b.hasPrimitiveValue())
      return null;
    return b.primitiveValue();
  }


  private Base getParam(Variables vars, StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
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


  private Base translate(TransformContext context, StructureMap map, Variables vars, List<StructureMapGroupRuleTargetParameterComponent> parameter) throws FHIRException {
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
      Base[] b = source.getProperty("system".hashCode(), "system", true);
      if (b.length == 1)
        src.setSystem(b[0].primitiveValue());
      b = source.getProperty("code".hashCode(), "code", true);
      if (b.length == 1)
        src.setCode(b[0].primitiveValue());
    } else if ("CE".equals(source.fhirType())) {
      Base[] b = source.getProperty("codeSystem".hashCode(), "codeSystem", true);
      if (b.length == 1)
        src.setSystem(b[0].primitiveValue());
      b = source.getProperty("code".hashCode(), "code", true);
      if (b.length == 1)
        src.setCode(b[0].primitiveValue());
    } else
      throw new FHIRException("Unable to translate source " + source.fhirType());

    String su = conceptMapUrl;
    if (conceptMapUrl.equals("http://hl7.org/fhir/ConceptMap/special-oid2uri")) {
      String uri = new ContextUtilities(worker).oid2Uri(src.getCode());
      if (uri == null)
        uri = "urn:oid:" + src.getCode();
      if ("uri".equals(fieldToReturn))
        return new UriType(uri);
      else
        throw new FHIRException("Error in return code");
    } else {
      ConceptMap cmap = null;
      if (conceptMapUrl.startsWith("#")) {
        for (Resource r : map.getContained()) {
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
          StructureMap mapU = worker.fetchResource(StructureMap.class, p[0], IWorkerContext.VersionResolutionRules.defaultRule());
          for (Resource r : mapU.getContained()) {
            if (r instanceof ConceptMap && r.getId().equals(p[1])) {
              cmap = (ConceptMap) r;
              su = conceptMapUrl;
            }
          }
        }
        if (cmap == null)
          cmap = worker.fetchResource(ConceptMap.class, conceptMapUrl, IWorkerContext.VersionResolutionRules.defaultRule());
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
        for (ConceptMapGroupComponent g : cmap.getGroup()) {
          for (SourceElementComponent e : g.getElement()) {
            if (!src.hasSystem() && src.getCode().equals(e.getCode()))
              list.add(new SourceElementComponentWrapper(g, e));
            else if (src.hasSystem() && src.getSystem().equals(g.getSource()) && src.getCode().equals(e.getCode()))
              list.add(new SourceElementComponentWrapper(g, e));
          }
        }
        if (list.size() == 0)
          done = true;
        else if (list.get(0).getComp().getTarget().size() == 0)
          message = "Concept map " + su + " found no translation for " + src.getCode();
        else {
          for (TargetElementComponent tgt : list.get(0).getComp().getTarget()) {
            if (tgt.getRelationship() == null || EnumSet.of(ConceptMapRelationship.RELATEDTO, ConceptMapRelationship.EQUIVALENT, ConceptMapRelationship.SOURCEISNARROWERTHANTARGET).contains(tgt.getRelationship())) {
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
    if (fpe == null) {
      throw new Error("This method is not supported because no context was provided");
    }
    ids.clear();
    StructureMapAnalysis result = new StructureMapAnalysis();
    TransformContext context = new TransformContext(appInfo);
    VariablesForProfiling vars = new VariablesForProfiling(this, false, false);
    if (map.hasConst()) {
      StructureMapConstantResolver constantResolver = new StructureMapConstantResolver(map, fpe);
      for (StructureMapConstComponent constant : map.getConst()) {
        TypeDetails constantTypes = new TypeDetails(CollectionStatus.SINGLETON);
        for (Base value : constantResolver.resolve(constant.getName())) {
          constantTypes.addType(value.fhirType());
        }
        vars.add(VariableMode.INPUT, constant.getName(), new PropertyWithType(constant.getName(), null, null, constantTypes));
      }
    }
    if (map.hasGroup()) {
      StructureMapGroupComponent start = map.getGroup().get(0);
      for (StructureMapGroupInputComponent t : start.getInput()) {
        PropertyWithType ti = resolveType(map, t.getType(), t.getMode());
        if (t.getMode() == StructureMapInputMode.SOURCE)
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


  private void analyseGroup(String indent, TransformContext context, StructureMap map, VariablesForProfiling vars, StructureMapGroupComponent group, StructureMapAnalysis result) throws FHIRException {
    log(indent + "Analyse Group : " + group.getName());
    // todo: extends
    // todo: check inputs
    XhtmlNode tr = result.summary.addTag("tr").setAttribute("class", "diff-title");
    XhtmlNode xs = tr.addTag("td");
    XhtmlNode xt = tr.addTag("td");
    for (StructureMapGroupInputComponent inp : group.getInput()) {
      if (inp.getMode() == StructureMapInputMode.SOURCE)
        noteInput(vars, inp, VariableMode.INPUT, xs);
      if (inp.getMode() == StructureMapInputMode.TARGET)
        noteInput(vars, inp, VariableMode.OUTPUT, xt);
    }
    for (StructureMapGroupRuleComponent r : group.getRule()) {
      analyseRule(indent + "  ", context, map, vars, group, r, result);
    }
  }


  private void noteInput(VariablesForProfiling vars, StructureMapGroupInputComponent inp, VariableMode mode, XhtmlNode xs) {
    VariableForProfiling v = vars.get(mode, inp.getName());
    if (v != null)
      xs.addText("Input: " + v.getProperty().getPath());
  }

  private void analyseRule(String indent, TransformContext context, StructureMap map, VariablesForProfiling vars, StructureMapGroupComponent group, StructureMapGroupRuleComponent rule, StructureMapAnalysis result) throws FHIRException {
    log(indent + "Analyse rule : " + rule.getName());
    XhtmlNode tr = result.summary.addTag("tr");
    XhtmlNode xs = tr.addTag("td");
    XhtmlNode xt = tr.addTag("td");

    VariablesForProfiling source = vars.copy();
    for (StructureMapGroupRuleSourceComponent ruleSource : rule.getSource()) {
      source = analyseSource(rule.getName(), context, source, ruleSource, xs);
    }

    TargetWriter tw = new TargetWriter();
    for (StructureMapGroupRuleTargetComponent t : rule.getTarget()) {
      analyseTarget(rule.getName(), context, source, map, t, rule.getSourceFirstRep().getVariable(), tw, result.profiles, rule.getName());
    }
    tw.commit(xt);

    for (StructureMapGroupRuleComponent childrule : rule.getRule()) {
      analyseRule(indent + "  ", context, map, source, group, childrule, result);
    }
//    for (StructureMapGroupRuleDependentComponent dependent : rule.getDependent()) {
//      executeDependency(indent+"  ", context, map, v, group, dependent); // do we need group here?
//    }
  }

  private VariablesForProfiling analyseSource(String ruleId, TransformContext context, VariablesForProfiling vars, StructureMapGroupRuleSourceComponent src, XhtmlNode td) throws FHIRException {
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
      List<String> elements = elementPath(src);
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
    for (TypeRefComponent tr : element.getDefinition().getType()) {
      if (!tr.hasCode())
        throw new FHIRException("Rule \"" + ruleId + "\": Element has no type");
      if (filter != null && !filter.equals(tr.getWorkingCode()))
        continue;
      typeFilterMatched = true;
      ProfiledType pt = new ProfiledType(tr.getWorkingCode());
      if (tr.hasProfile())
        pt.addProfiles(tr.getProfile());
      if (element.getDefinition().hasBinding())
        pt.addBinding(element.getDefinition().getBinding());
      type.addType(pt);
    }
    if (!typeFilterMatched)
      throw new FHIRException("Rule \"" + ruleId + "\": Type " + filter + " is not valid for element " + path);
    return type;
  }


  private void analyseTarget(String ruleId, TransformContext context, VariablesForProfiling vars, StructureMap map, StructureMapGroupRuleTargetComponent tgt, String tv, TargetWriter tw, List<StructureDefinition> profiles, String sliceName) throws FHIRException {
    List<String> elements = elementPath(tgt);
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
    boolean implicitCopy = tgt.getTransform() == StructureMapTransform.CREATE && !tgt.hasParameter()
        && AUTO_VAR_NAME.equals(tv) && AUTO_VAR_NAME.equals(tgt.getVariable());
    if (implicitCopy) {
      type = vars.get(VariableMode.INPUT, tv).getProperty().getTypes();
    } else if (tgt.hasTransform()) {
      type = analyseTransform(context, map, tgt, var, vars, element);
    } else {
      type = analyseTargetType(var, element);
    }

    if (tgt.getTransform() == StructureMapTransform.CREATE && tgt.hasParameter()) {
      String s = getParamString(vars, tgt.getParameter().get(0));
      if (worker.getResourceNames().contains(s))
        tw.newResource(tgt.getVariable(), s);
    } else {
      boolean mapsSrc = implicitCopy;
      for (StructureMapGroupRuleTargetParameterComponent p : tgt.getParameter()) {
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

  private DataType generateFixedValue(StructureMapGroupRuleTargetComponent tgt) {
    if (!allParametersFixed(tgt))
      return null;
    if (!tgt.hasTransform())
      return null;
    switch (tgt.getTransform()) {
      case COPY:
        return tgt.getParameter().get(0).getValue();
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
        if (tgt.getParameter().size() == 1) {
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
        if (system == null || value == null || tgt.getParameter().size() > 3)
          return null;
        org.hl7.fhir.r5.model.Identifier id = new org.hl7.fhir.r5.model.Identifier().setSystem(system).setValue(value);
        if (tgt.getParameter().size() == 3) {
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
  private String fixedParam(StructureMapGroupRuleTargetComponent tgt, int index) {
    return index < tgt.getParameter().size() ? fixedString(tgt.getParameter().get(index).getValue()) : null;
  }

  /**
   * c(system, code [, display]) / cc(system, code [, display]) with fixed values, or null if they can't be read
   */
  private Coding fixedCoding(StructureMapGroupRuleTargetComponent tgt) {
    int count = tgt.getParameter().size();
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
  private ContactPoint fixedContactPoint(StructureMapGroupRuleTargetComponent tgt) {
    int count = tgt.getParameter().size();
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

  private boolean allParametersFixed(StructureMapGroupRuleTargetComponent tgt) {
    for (StructureMapGroupRuleTargetParameterComponent p : tgt.getParameter()) {
      DataType pr = p.getValue();
      if (pr instanceof IdType)
        return false;
    }
    return true;
  }

  private String describeTransform(StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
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
  private String describeTransformCCorC(StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
    if (tgt.getParameter().size() < 2)
      return null;
    DataType p1 = tgt.getParameter().get(0).getValue();
    DataType p2 = tgt.getParameter().get(1).getValue();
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

  private String getTransformSuffix(StructureMapTransform transform) {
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

  private PropertyWithType updateProfile(VariableForProfiling var, String element, TypeDetails type, StructureMap map, List<StructureDefinition> profiles, String sliceName, DataType fixed, StructureMapGroupRuleTargetComponent tgt) throws FHIRException {
    if (var == null) {
      assert (Utilities.noString(element));
      // 1. start the new structure definition
      StructureDefinition sdn = worker.fetchResource(StructureDefinition.class, type.getType(), IWorkerContext.VersionResolutionRules.defaultRule());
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
    if (pvb.getDefinition().getType().size() == 1 && isCompatibleType(t, pvb.getDefinition().getType().get(0).getWorkingCode()) && profilesMatch(profiles, pvb.getDefinition().getType().get(0).getProfile()))
      return null;
    for (TypeRefComponent tr : pvb.getDefinition().getType()) {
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

  private TypeDetails analyseTransform(TransformContext context, StructureMap map, StructureMapGroupRuleTargetComponent tgt, VariableForProfiling var, VariablesForProfiling vars, String element) throws FHIRException {
    var tgtParameters = tgt.getParameter();
    switch (tgt.getTransform()) {
      case CREATE:
        if (tgtParameters.size() > 1)
          throw new FHIRException("Transform " + tgt.getTransform().toCode() + " requires at most 1 parameter");
        if (tgtParameters.isEmpty()) {
          return analyseTargetType(var, element);
        }
        String p = getParamString(vars, tgtParameters.get(0));
        return new TypeDetails(CollectionStatus.SINGLETON, p);
      case CAST:
        if (tgtParameters.size() == 0 || tgtParameters.size() > 2)
          throw new FHIRException("Transform " + tgt.getTransform().toCode() + " requires a source parameter, and optionally an output type");
        if (tgtParameters.size() == 1) {
          return analyseTargetType(var, element);
        }
        String castType = getParamString(vars, tgtParameters.get(1));
        return new TypeDetails(CollectionStatus.SINGLETON, castType);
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
        if (tgt.getParameter().size() >= 2 && isParamId(vars, tgt.getParameter().get(1))) {
          TypeDetails td = vars.get(null, getParamId(vars, tgt.getParameter().get(1))).getProperty().getTypes();
          if (td != null && td.hasBinding())
            // todo: do we need to check that there's no implicit translation here? I don't think we do...
            res.addBinding(td.getBinding());
        }
        return new TypeDetails(CollectionStatus.SINGLETON, res);
      case ID:
        return new TypeDetails(CollectionStatus.SINGLETON, "Identifier");
      case CP:
        return new TypeDetails(CollectionStatus.SINGLETON, "ContactPoint");
      case C:
        return new TypeDetails(CollectionStatus.SINGLETON, "Coding");
      case QTY:
        return new TypeDetails(CollectionStatus.SINGLETON, "Quantity");
      case APPEND:
      case TRUNCATE:
        return new TypeDetails(CollectionStatus.SINGLETON, "string");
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
      default:
        throw new FHIRException("Transform Unknown or not handled yet: " + tgt.getTransform().toCode());
    }
  }

  private String getParamString(VariablesForProfiling vars, StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || p instanceof IdType)
      return null;
    if (!p.hasPrimitiveValue())
      return null;
    return p.primitiveValue();
  }

  private String getParamId(VariablesForProfiling vars, StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || !(p instanceof IdType))
      return null;
    return p.primitiveValue();
  }

  private boolean isParamId(VariablesForProfiling vars, StructureMapGroupRuleTargetParameterComponent parameter) {
    DataType p = parameter.getValue();
    if (p == null || !(p instanceof IdType))
      return false;
    return vars.get(null, p.primitiveValue()) != null;
  }

  private TypeDetails getParam(VariablesForProfiling vars, StructureMapGroupRuleTargetParameterComponent parameter) throws DefinitionException {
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
    profile.setDerivation(TypeDerivationRule.CONSTRAINT);
    profile.setType(type);
    profile.setBaseDefinition(prop.getBaseProperty().getStructure().getUrl());
    profile.setName("Profile for " + profile.getType() + " for " + sliceName);
    profile.setUrl(map.getUrl().replace("StructureMap", "StructureDefinition") + "-" + profile.getType() + suffix);
    ctxt.setUserData(UserDataNames.map_profile, profile.getUrl()); // then we can easily assign this profile url for validation later when we actually transform
    profile.setId(map.getId() + "-" + profile.getType() + suffix);
    profile.setStatus(map.getStatus());
    profile.setExperimental(map.getExperimental());
    profile.setDescription("Generated automatically from the mapping by the Java Reference Implementation");
    for (ContactDetail c : map.getContact()) {
      ContactDetail p = profile.addContact();
      p.setName(c.getName());
      for (ContactPoint cc : c.getTelecom())
        p.addTelecom(cc);
    }
    profile.setDate(map.getDate());
    profile.setCopyright(map.getCopyright());
    profile.setFhirVersion(FHIRVersion.fromCode(Constants.VERSION));
    profile.setKind(prop.getBaseProperty().getStructure().getKind());
    profile.setAbstract(false);
    ElementDefinition ed = profile.getDifferential().addElement();
    ed.setPath(profile.getType());
    prop.setProfileProperty(new Property(worker, ed, profile));
    return prop;
  }

  private PropertyWithType resolveType(StructureMap map, String type, StructureMapInputMode mode) throws FHIRException {
    for (StructureMapStructureComponent imp : map.getStructure()) {
      if ((imp.getMode() == StructureMapModelMode.SOURCE && mode == StructureMapInputMode.SOURCE) ||
        (imp.getMode() == StructureMapModelMode.TARGET && mode == StructureMapInputMode.TARGET)) {
        StructureDefinition sd = worker.fetchResource(StructureDefinition.class, imp.getUrl(), ExtensionUtilities.getVersionResolutionRules(imp.getUrlElement()));
        if (sd == null)
          throw new FHIRException("Import " + imp.getUrl() + " cannot be resolved");
        if ((imp.hasAlias() && imp.getAlias().equals(type)) || sd.getId().equals(type) || (sd.hasType() && sd.getType().equals(type))) {
          return new PropertyWithType(sd.getType(), new Property(worker, sd.getSnapshot().getElement().get(0), sd), null, new TypeDetails(CollectionStatus.SINGLETON, sd.getUrl()));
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
      map.setStatus(PublicationStatus.DRAFT);
    }
    if (!map.hasDescription() && map.hasTitle()) {
      map.setDescription(map.getTitle());
    }
    map.getText().setStatus(NarrativeStatus.GENERATED);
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
    for (ElementDefinitionMappingComponent map : ed.getMapping())
      if (id.equals(map.getIdentity()))
        return map.getMap();
    return null;
  }


  private String getLogicalMappingId(StructureDefinition sd) {
    String id = null;
    for (StructureDefinitionMappingComponent map : sd.getMapping()) {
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

  public List<StructureMap> getMapsForUrl(List<StructureMap> maps, String url, StructureMapInputMode mode) {
    List<StructureMap> res = new ArrayList<>();
    for (StructureMap map : maps) {
      if (mapIsForUrl(map, url, mode)) {
        res.add(map);
      }
    }
    return res;
  }

  private boolean mapIsForUrl(StructureMap map, String url, StructureMapInputMode mode) {
    for (StructureMapGroupComponent grp : map.getGroup()) {
      if (grp.getTypeMode() != StructureMapGroupTypeMode.NULL) {
        for (StructureMapGroupInputComponent p : grp.getInput()) {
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

  public List<StructureMap> getMapsForUrlPrefix(List<StructureMap> maps, String url, StructureMapInputMode mode) {
    List<StructureMap> res = new ArrayList<>();
    for (StructureMap map : maps) {
      if (mapIsForUrlPrefix(map, url, mode)) {
        res.add(map);
      }
    }
    return res;
  }

  private boolean mapIsForUrlPrefix(StructureMap map, String url, StructureMapInputMode mode) {
    for (StructureMapGroupComponent grp : map.getGroup()) {
      if (grp.getTypeMode() != StructureMapGroupTypeMode.NULL) {
        for (StructureMapGroupInputComponent p : grp.getInput()) {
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

  private String resolveInputType(StructureMapGroupInputComponent p, StructureMap map) {
    for (StructureMapStructureComponent struc : map.getStructure()) {
      if (struc.hasAlias() && struc.getAlias().equals(p.getType())) {
        return struc.getUrl();
      }
    }
    return null;
  }

  public ResolvedGroup getGroupForUrl(StructureMap map, String url, StructureMapInputMode mode) {
    for (StructureMapGroupComponent grp : map.getGroup()) {
      if (grp.getTypeMode() != StructureMapGroupTypeMode.NULL) {
        for (StructureMapGroupInputComponent p : grp.getInput()) {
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

  public String getInputType(ResolvedGroup grp, StructureMapInputMode mode) {
    if (grp.getTargetGroup().getInput().size() != 2 || grp.getTargetGroup().getInput().get(0).getMode() == grp.getTargetGroup().getInput().get(1).getMode()) {
      return null;      
    } else if (grp.getTargetGroup().getInput().get(0).getMode() == mode) {
      return resolveInputType(grp.getTargetGroup().getInput().get(0), grp.getTargetMap());
    } else {
      return resolveInputType(grp.getTargetGroup().getInput().get(1), grp.getTargetMap());
    }
  }

  public boolean isDebug() {
    return debug;
  }

  public void setDebug(boolean debug) {
    this.debug = debug;
  }

}