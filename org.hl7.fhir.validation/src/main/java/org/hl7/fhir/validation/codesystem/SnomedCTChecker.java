package org.hl7.fhir.validation.codesystem;

import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.type.ValueSetValidator.CodeValidationRule;
import org.hl7.fhir.validation.instance.type.ValueSetValidator.PropertyFilterType;
import org.hl7.fhir.validation.instance.type.ValueSetValidator.PropertyOperation;
import org.hl7.fhir.validation.instance.type.ValueSetValidator.PropertyValidationRules;
import org.hl7.fhir.validation.instance.utils.NodeStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SnomedCTChecker extends CodeSystemChecker {
  /**
   * the code system of the semantic tags of SNOMED CT that a terminology server derives from the editions it holds
   * (FHIRsmith does): a concept for each tag, with the editions it is used in as the property edition
   */
  public static final String SEMANTIC_TAGS_SYSTEM = "http://hl7.org/fhir/tools/CodeSystem/snomed-semantic-tags";

  /**
   * The semantic tags to go by when the terminology server has no list of them (or there is no server): those of
   * the International, US, UK, Canadian and Dutch editions, as tx.fhir.org listed them in 
   * CodeSystem/1-snomed-semantic-tags on 2027-01-01. Tags of other editions are not known then: a display that
   * ends in one is not taken for a fully specified name
   */
  static final Set<String> FALLBACK_SEMANTIC_TAGS = Set.of(
      "OWL metadata concept", "aandoening", "administration method", "afwijkende morfologie", "assessment scale", "attribute", "attribuut",
      "basic dose form", "beoordelingsschaal", "beroep", "bevinding", "body structure", "calculation", "cel", "cell", "cell structure",
      "celstructuur", "clinical drug", "core metadata concept", "disorder", "disposition", "dose form", "eigenschap", "environment", "event",
      "farmaceutisch product", "farmaceutisch product en vorm", "finding", "foundation metadata concept", "fysiek object", "fysische kracht",
      "gebeurtenis", "gegevensobject", "geographic location", "gradering", "intended site", "kwalificatiewaarde", "lichaamsstructuur",
      "link assertion", "medicinal product", "medicinal product form", "metadata", "monster", "morphologic abnormality", "namespace concept",
      "navigational concept", "observable entity", "occupation", "omgeving", "organism", "organisme", "packaged clinical drug", "person", "persoon",
      "physical force", "physical object", "procedure", "product", "qualifier value", "racial group", "ras", "real clinical drug",
      "real packaged clinical drug", "record artifact", "regime/therapie", "regime/therapy", "release characteristic", "religie/filosofie",
      "religion/philosophy", "role", "situatie", "situation", "sociaal concept", "social concept", "specimen", "staging scale", "state of matter",
      "substance", "substantie", "supplier", "transformation", "tumor staging", "unit of presentation", "verrichting", "waarneembare entiteit");

  private List<String> displays = new ArrayList<>();
  
  public SnomedCTChecker(IWorkerContext context, XVerExtensionManager xverManager, List<ValidationMessage> errors) {
    super(context, xverManager, errors);
  }
  
  public void checkConcept(String code, String display) {
    super.checkConcept(code, display);
    if (!Utilities.noString(display)) {
      displays.add(display);
    }
  }

  public void finish(ValidationFrame frame, Element inc, NodeStack stack) {
    super.finish(frame, inc, stack);
    if (displays.isEmpty()) {
      return;
    }
    // a display with a semantic tag is a fully specified name. Whether what a display ends in is a tag is asked of
    // the terminology server's list of them, once in a session; with no list, the fallback list is used
    Set<String> knownTags = semanticTags(frame, inc.getNamedChildValue("version"));
    List<String> tags = new ArrayList<>();
    List<String> noTags = new ArrayList<>();
    boolean hasTag = false;
    boolean noTag = false;
    for (String display : displays) {
      if (hasSemanticTag(display, knownTags)) {
        hasTag = true;
        if (tags.size() < 5) {
          tags.add(display);
        }
      } else {
        noTag = true;
        if (noTags.size() < 5) {
          noTags.add(display);
        }
      }
    }
    hint(frame, errors, "2023-07-21", IssueType.BUSINESSRULE, inc.line(), inc.col(), stack.getLiteralPath(), !(noTag && hasTag), I18nConstants.VALUESET_CONCEPT_DISPLAY_SCT_TAG_MIXED, tags.toString(), noTags.toString()); 
  }

  /** whether the display ends in a semantic tag: one of the known tags, or (if there are none) one of the tags in the fallback list */
  static boolean hasSemanticTag(String display, Set<String> knownTags) {
    int s = display.lastIndexOf("(");
    int e = display.lastIndexOf(")");
    if (e != display.length() - 1 || s < 0) {
      return false;
    }
    if (knownTags == null || knownTags.isEmpty()) {
      knownTags = FALLBACK_SEMANTIC_TAGS;
    }
    return s > 0 && display.charAt(s - 1) == ' ' && knownTags.contains(display.substring(s + 1, e));
  }

  /**
   * The semantic tags, from the terminology server: those of the edition the include names a version of, if the
   * server has that edition, or else those of every edition it has. Empty if there is no server, or it has no list
   * (or couldn't be asked): the fallback list is used then
   */
  private Set<String> semanticTags(ValidationFrame frame, String version) {
    if (context.isNoTerminologyServer() || frame.getSettings().isNoTerminologyChecks()) {
      return Collections.emptySet();
    }
    String edition = editionOf(version);
    if (edition != null) {
      Set<String> tags = frame.getSession().getSctSemanticTags(edition, () -> fetchSemanticTags(edition));
      if (!tags.isEmpty()) {
        return tags;
      }
    }
    return frame.getSession().getSctSemanticTags("", () -> fetchSemanticTags(null));
  }

  /** http://snomed.info/sct/{module} from a version (which may go on with /version/{date}); null if it isn't one */
  static String editionOf(String version) {
    if (version == null || !version.startsWith("http://snomed.info/sct/")) {
      return null;
    }
    int i = version.indexOf("/version/");
    return i > 0 ? version.substring(0, i) : version;
  }

  private Set<String> fetchSemanticTags(String edition) {
    Set<String> tags = new HashSet<>();
    try {
      ValueSet vs = new ValueSet();
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.setUrl(SEMANTIC_TAGS_SYSTEM.replace("/CodeSystem/", "/ValueSet/") + (edition == null ? "" : "-" + edition.substring(edition.lastIndexOf("/") + 1)));
      ConceptSetComponent inc = vs.getCompose().addInclude().setSystem(SEMANTIC_TAGS_SYSTEM);
      if (edition != null) {
        inc.addFilter().setProperty("edition").setOp(FilterOperator.EQUAL).setValue(edition);
      }
      ValueSetExpansionOutcome exp = context.expandVS(vs, true, false);
      if (exp != null && exp.isOk() && exp.getValueset() != null) {
        for (ValueSetExpansionContainsComponent c : exp.getValueset().getExpansion().getContainsList()) {
          if (c.hasCode()) {
            tags.add(c.getCode());
          }
        }
      }
    } catch (Exception e) {
      // no list: the fallback list is used
    }
    return tags;
  }

  @Override
  public void listPropertyNames(List<String> knownNames) { 
    // list from https://tx.fhir.org/r4/ValueSet/$expand?url=http://snomed.info/sct?fhir_vs=isa/410662002
    addName(knownNames, "concept");
    addName(knownNames, "constraint");
    addName(knownNames, "expressions");
    addName(knownNames, "inactive");
    addName(knownNames, "410662002");
    addName(knownNames, "42752001");
    addName(knownNames, "47429007");
    addName(knownNames, "116676008");
    addName(knownNames, "116686009");
    addName(knownNames, "118168003");
    addName(knownNames, "118169006");
    addName(knownNames, "118170007");
    addName(knownNames, "118171006");
    addName(knownNames, "127489000");
    addName(knownNames, "131195008");
    addName(knownNames, "246075003");
    addName(knownNames, "246090004");
    addName(knownNames, "246093002");
    addName(knownNames, "246112005");
    addName(knownNames, "246454002");
    addName(knownNames, "246456000");
    addName(knownNames, "246501002");
    addName(knownNames, "246513007");
    addName(knownNames, "246514001");
    addName(knownNames, "255234002");
    addName(knownNames, "260507000");
    addName(knownNames, "260686004");
    addName(knownNames, "260870009");
    addName(knownNames, "263502005");
    addName(knownNames, "272741003");
    addName(knownNames, "288556008");
    addName(knownNames, "363589002");
    addName(knownNames, "363698007");
    addName(knownNames, "363699004");
    addName(knownNames, "363700003");
    addName(knownNames, "363701004");
    addName(knownNames, "363702006");
    addName(knownNames, "363703001");
    addName(knownNames, "363704007");
    addName(knownNames, "363705008");
    addName(knownNames, "363709002");
    addName(knownNames, "363710007");
    addName(knownNames, "363713009");
    addName(knownNames, "363714003");
    addName(knownNames, "370129005");
    addName(knownNames, "370130000");
    addName(knownNames, "370131001");
    addName(knownNames, "370132008");
    addName(knownNames, "370133003");
    addName(knownNames, "370134009");
    addName(knownNames, "370135005");
    addName(knownNames, "371881003");
    addName(knownNames, "405813007");
    addName(knownNames, "405814001");
    addName(knownNames, "405815000");
    addName(knownNames, "405816004");
    addName(knownNames, "408729009");
    addName(knownNames, "408730004");
    addName(knownNames, "408731000");
    addName(knownNames, "408732007");
    addName(knownNames, "410675002");
    addName(knownNames, "411116001");
    addName(knownNames, "418775008");
    addName(knownNames, "419066007");
    addName(knownNames, "424226004");
    addName(knownNames, "424244007");
    addName(knownNames, "424361007");
    addName(knownNames, "424876005");
    addName(knownNames, "425391005");
    addName(knownNames, "609096000");
    addName(knownNames, "704319004");
    addName(knownNames, "704320005");
    addName(knownNames, "704321009");
    addName(knownNames, "704322002");
    addName(knownNames, "704323007");
    addName(knownNames, "704324001");
    addName(knownNames, "704325000");
    addName(knownNames, "704326004");
    addName(knownNames, "704327008");
    addName(knownNames, "704346009");
    addName(knownNames, "704347000");
    addName(knownNames, "704647008");
    addName(knownNames, "718497002");
    addName(knownNames, "719715003");
    addName(knownNames, "719722006");
    addName(knownNames, "726542003");
    addName(knownNames, "726633004");
    addName(knownNames, "732943007");
    addName(knownNames, "732945000");
    addName(knownNames, "732947008");
    addName(knownNames, "733722007");
    addName(knownNames, "733725009");
    addName(knownNames, "733928003");
    addName(knownNames, "733930001");
    addName(knownNames, "733931002");
    addName(knownNames, "733932009");
    addName(knownNames, "733933004");
    addName(knownNames, "734136001");
    addName(knownNames, "734137005");
    addName(knownNames, "736472000");
    addName(knownNames, "736473005");
    addName(knownNames, "736474004");
    addName(knownNames, "736475003");
    addName(knownNames, "736476002");
    addName(knownNames, "736518005");
    addName(knownNames, "738774007");
    addName(knownNames, "762705008");
    addName(knownNames, "762706009");
    addName(knownNames, "762949000");
    addName(knownNames, "762951001");
    addName(knownNames, "763032000");
    addName(knownNames, "766939001");
    addName(knownNames, "774081006");
    addName(knownNames, "774158006");
    addName(knownNames, "774159003");
    addName(knownNames, "774160008");
    addName(knownNames, "774163005");
    addName(knownNames, "827081001");
    addName(knownNames, "836358009");
    addName(knownNames, "840560000");
    addName(knownNames, "860779006");
    addName(knownNames, "860781008");
    addName(knownNames, "1003703000");
    addName(knownNames, "1003735000");
    addName(knownNames, "1142135004");
    addName(knownNames, "1142136003");
    addName(knownNames, "1142137007");
    addName(knownNames, "1142138002");
    addName(knownNames, "1142139005");
    addName(knownNames, "1142140007");
    addName(knownNames, "1142141006");
    addName(knownNames, "1142142004");
    addName(knownNames, "1142143009");
    addName(knownNames, "1148793005");
    addName(knownNames, "1148965004");
    addName(knownNames, "1148967007");
    addName(knownNames, "1148968002");
    addName(knownNames, "1148969005");
    addName(knownNames, "1149366004");
    addName(knownNames, "1149367008");
    addName(knownNames, "1230370004");
    addName(knownNames, "320091000221107");
  }

  @Override
  public PropertyValidationRules rulesForFilter(String property, EnumSet<PropertyOperation> ops) {
    switch (property) {
    case "constraint": return new PropertyValidationRules(null, null, addToOps(ops, PropertyOperation.Equals)); // ECL - checked by the terminology server like any other value set content
    case "expressions": return new PropertyValidationRules(PropertyFilterType.Boolean, null, addToOps(ops, PropertyOperation.Equals, PropertyOperation.In));
    case "inactive": return new PropertyValidationRules(PropertyFilterType.Boolean, null, addToOps(ops, PropertyOperation.Equals, PropertyOperation.In));
    case "concept": return new PropertyValidationRules(PropertyFilterType.Code, CodeValidationRule.Error, addToOps(ops, PropertyOperation.IsA, PropertyOperation.IsNotA, PropertyOperation.In, PropertyOperation.DescendentOf, PropertyOperation.DescendentLeaf));
    default:
      return new PropertyValidationRules(PropertyFilterType.Code, CodeValidationRule.Error, addToOps(ops, PropertyOperation.Equals, PropertyOperation.In));
    }
  }

}
