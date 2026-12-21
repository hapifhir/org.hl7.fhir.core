package org.hl7.fhir.validation.instance.type;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.TerminologyUtilities;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.elementmodel.ObjectConverter;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Kind;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.IValidatorResourceFetcher;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.ExpansionParameterRules;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.codesystem.*;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.*;

@Slf4j
public class ValueSetValidator extends BaseValidator {

  public class ParameterDeclaration {
    private Element ext;
    private String name;
    private String doco;
    private boolean used;
    public ParameterDeclaration(Element ext, String name, String doco) {
      super();
      this.ext = ext;
      this.name = name;
      this.doco = doco;
    }
    public String getName() {
      return name;
    }
    public String getDoco() {
      return doco;
    }
    public boolean isUsed() {
      return used;
    }
  }

  public enum PropertyOperation {
    Equals, IsA, DescendentOf, IsNotA, RegEx, In, NotIn, Generalizes, ChildOf, DescendentLeaf, Exists;

    public String toString() {
      switch (this) {
      case ChildOf: return "child-of";
      case DescendentLeaf: return "descendent-leaf";
      case DescendentOf: return "descendent-of";
      case Equals: return "=";
      case Exists: return "exists";
      case Generalizes: return "generalizes";
      case In: return "in";
      case IsA: return "is-a";
      case IsNotA: return "is-not-a";
      case NotIn: return "not-in";
      case RegEx: return "regex";
      default: return "?";
      }
    }

  }

  public enum CodeValidationRule {
    Warning, Error, None

  }

  public static class PropertyValidationRules {
    private PropertyFilterType type;
    private CodeValidationRule codeValidation; 
    private EnumSet<PropertyOperation> ops;
    private List<String> codeList = new ArrayList<>();
    private boolean change;

    protected PropertyValidationRules(PropertyFilterType type, CodeValidationRule codeValidation, PropertyOperation... ops) {
      super();
      this.type = type;
      this.codeValidation = codeValidation;
      this.ops = EnumSet.noneOf(PropertyOperation.class);
      for (PropertyOperation op : ops) {
        this.ops.add(op);
      }
    }
    public PropertyValidationRules(PropertyFilterType type, CodeValidationRule codeValidation, EnumSet<PropertyOperation> ops) {
      super();
      this.type = type;
      this.codeValidation = codeValidation;
      this.ops = ops;
    }

    public PropertyFilterType getType() {
      return type;
    }

    public EnumSet<PropertyOperation> getOps() {
      return ops;
    }

    public CodeValidationRule getCodeValidation() {
      return codeValidation;
    }
    public List<String> getCodeList() {
      return codeList;
    }
    public PropertyValidationRules setCodes(String... values) {
      for (String v : values) {
        codeList.add(v);
      }
      return this;
    }
    public boolean isChange() {
      return change;
    }
    public PropertyValidationRules setChange(boolean change) {
      this.change = change;
      return this;
    }

  }

  public enum PropertyFilterType {
    Boolean, Integer, Decimal, Code, DateTime, Coding, CodeList, String
  }

  private static final int VALIDATION_BATCH_SIZE = 300;
  // the expansion of a value set's compose, to compare with its stated expansion, has at least this many codes
  private static final int DEFAULT_EXPANSION_COUNT = 1000;
  // the most codes of a stated expansion that are checked one at a time (in batches) when the compose's
  // expansion is incomplete (SNOMED CT, too costly); the rest are reported as undetermined
  private static final int MAX_MEMBERSHIP_CHECKS = 1000;
  /** the most displays in an expansion that are checked against the terminology server */
  private static final int MAX_DISPLAY_CHECKS = 1000;
  /** the code system of the types of issue the terminology service reports */
  private static final String TX_ISSUE_TYPE = "http://hl7.org/fhir/tools/CodeSystem/tx-issue-type";


  private CodeSystemChecker getSystemValidator(ValidationFrame frame, String system, List<ValidationMessage> errors) {
    if (system == null) {
      return new GeneralCodeSystemChecker(context, xverManager, errors);
    }
    switch (system) {
    case "http://snomed.info/sct" :return new SnomedCTChecker(context, xverManager, errors);
    case "http://loinc.org": return new LoincChecker(context, xverManager, errors);
    case "http://www.nlm.nih.gov/research/umls/rxnorm": return new RxNormChecker(context, xverManager, errors); 
    case "http://unitsofmeasure.org": return new UcumChecker(context, xverManager, errors); 
    case "http://www.ama-assn.org/go/cpt": return new CPTChecker(context, xverManager, errors); 
    case "urn:ietf:bcp:47": return new BCP47Checker(context, xverManager, errors);  
    default: 
      CodeSystem cs = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule());
      if (cs != null) {
        return new CodeSystemBasedChecker(context, xverManager, errors, cs, frame.getSettings().isForPublication());
      } else {
        return new GeneralCodeSystemChecker(context, xverManager, errors);
      }
    }
  }

  public class VSCodingValidationRequest extends CodingValidationRequest {

    private NodeStack stack;
    private String display; // the display given for the code (not necessarily the one being checked)
    private Element acceptable; // the designation that gives the code system's display, if there is one
    private NodeStack acceptableStack;
    private boolean displayOnly; // only checking whether the display is valid (the code is checked by another request)
    private VSCodingValidationRequest displayCheck; // the displayOnly request that checks the display, when a designation gives the code system's display

    public VSCodingValidationRequest(NodeStack stack, Coding code) {
      super(code);
      this.stack = stack;
    }

    public NodeStack getStack() {
      return stack;
    }

  }

  // a designation with this use gives the code system's display for a code, where the value set gives its own display
  private static final String ACCEPTABLE_SYSTEM = ValueSetUtilities.CS_DISPLAY_USE_SYSTEM;
  private static final String ACCEPTABLE_CODE = ValueSetUtilities.CS_DISPLAY_USE_CODE;

  private FHIRPathEngine fpe;

  public ValueSetValidator(InstanceValidator parent) {
    super(parent);
    fpe = parent.getFHIRPathEngine();
  }

  public boolean validateValueSet(ValidationContext valContext, List<ValidationMessage> errors, Element vs, NodeStack stack) {
    boolean ok = true;
    if (!VersionUtilities.isR2Ver(context.getFHIRVersion())) {
      List<ParameterDeclaration> parameters = new ArrayList<ValueSetValidator.ParameterDeclaration>(); 
      int i = 0;
      for (Element ext : vs.getExtensions(ExtensionDefinitions.EXT_VALUESET_PARAMETER)) {
        Element n = ext.getExtension("name");
        if (n != null && n.getNamedChildValue("value") != null) {
          Element d = ext.getExtension("documentation");
          NodeStack estack = stack.push(ext, i, null, null);
          String name = n.getNamedChildValue("value");
          if (d == null) {                     
            warning(valContext.getFrame(), errors, "2025-03-22", IssueType.BUSINESSRULE, estack, name.startsWith("p-"), I18nConstants.VALUESET_PARAMETER_NO_DOCO, name);               
            parameters.add(new ParameterDeclaration(ext, n.primitiveValue(), null));            
          } else {
            parameters.add(new ParameterDeclaration(ext, name, d == null ? null : d.getNamedChildValue("value")));
          }
          hint(valContext.getFrame(), errors, "2025-03-22", IssueType.BUSINESSRULE, estack, name.startsWith("p-"), I18nConstants.VALUESET_PARAMETER_NAME_WARNING, name);               
        }
        i++;
      }
      ValueSet vss = null;
      try {
        vss = (ValueSet) new ObjectConverter(context).convert(vs);
      } catch (Exception e) {
        // nothing - any issues will be validation issues elsewhere
      }
      List<Element> composes = vs.getChildrenByName("compose");
      int cc = 0;     
      for (Element compose : composes) {
        ok = validateValueSetCompose(valContext, errors, compose, stack.push(compose, composes.size() > 1 ? cc : -1, null, null), vs.getNamedChildValue("url", false), "retired".equals(vs.getNamedChildValue("url", false)), vs, parameters, vss) && ok;
        cc++;
      }
      for (ParameterDeclaration p : parameters) {
        warning(valContext.getFrame(), errors, "2025-03-21", IssueType.BUSINESSRULE, stack.push(p.ext, i, null, null), p.used, I18nConstants.VALUESET_PARAMETER_NOT_USED, p.name);     
      }
      List<Element> expansions = vs.getChildrenByName("expansion");
      cc = 0;
      for (Element expansion : expansions) {
        ok = validateValueSetExpansion(valContext, errors, expansion, stack.push(expansion, expansions.size() > 1 ? cc : -1, null, null), vs.getNamedChildValue("url", false), vs, vss) && ok;
        cc++;
      }
    }
    if (!stack.isContained()) {
      ok = checkShareableValueSet(valContext, errors, vs, stack) && ok;
    }
    return ok;
  }

  private boolean checkShareableValueSet(ValidationContext valContext, List<ValidationMessage> errors, Element vs, NodeStack stack) {
    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.VALUESET_METADATA_CHECKS, stack.getLiteralPath(), vs, null) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {
      if (valContext.getFrame().getSettings().isForPublication()) { 
        if (isHL7(vs)) {
          boolean ok = true;
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("url", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "url") && ok;                      
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("version", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "version") && ok;                      
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("title", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "title") && ok;                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("name", false), I18nConstants.VALUESET_SHAREABLE_EXTRA_MISSING_HL7, "name");                      
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("status", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "status") && ok;                      
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("experimental", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "experimental") && ok;                      
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("description", false), I18nConstants.VALUESET_SHAREABLE_MISSING_HL7, "description") && ok;
          return ok;
        } else {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("url", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "url");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("version", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "version");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("title", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "title");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("name", false), I18nConstants.VALUESET_SHAREABLE_EXTRA_MISSING, "name");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("status", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "status");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("experimental", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "experimental");                      
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, stack, vs.hasChild("description", false), I18nConstants.VALUESET_SHAREABLE_MISSING, "description");
        }
      }
    }
    return true;
  }


  private boolean validateValueSetCompose(ValidationContext valContext, List<ValidationMessage> errors, Element compose, NodeStack stack, String vsid, boolean retired, Element vsSrc, List<ParameterDeclaration> parameters, ValueSet vs) {
    boolean ok = true;
    checkComposeExpansionParameters(valContext.getFrame(), errors, compose, stack);
    List<Element> includes = compose.getChildrenByName("include");
    int ci = 0;
    // the codes enumerated in the includes so far, to find the ones that are enumerated more than once
    Map<String, NodeStack> includedConcepts = new HashMap<>();
    for (Element include : includes) {
      ok = validateValueSetInclude(valContext, errors, include, stack.push(include, ci, null, null), vsid, retired, vsSrc, parameters, vs, includedConcepts) && ok;
      ci++;
    }
    List<Element> excludes = compose.getChildrenByName("exclude");
    int ce = 0;
    for (Element exclude : excludes) {
      // excluding a code twice does no harm, so duplicates aren't looked for here
      ok = validateValueSetInclude(valContext, errors, exclude, stack.push(exclude, ce, null, null), vsid, retired, vsSrc, parameters, vs, null) && ok;
      ce++;
    }
    return ok;
  }

  /**
   * A code that is enumerated more than once in the includes, whether in one include or in several. The
   * expansion has the code once, with the details of the first occurrence, so the repeat is at best
   * redundant (a warning), and if both have a display and they differ, the later display is never used (an error).
   * <p>
   * The key includes the version, like the key the expander uses, so the same code from two different
   * versions of the code system is not a duplicate. It also includes the value sets the include imports
   * (include.valueSet): those filter the codes it lists, so a code is only a duplicate of one that is filtered by
   * the same value sets. (Under other value sets, which of the two is in the expansion, if either is, depends on
   * what is in those value sets, which isn't looked at here)
   */
  private boolean checkDuplicateConcepts(ValidationFrame frame, List<ValidationMessage> errors, List<Element> concepts, NodeStack stack, String system, String version, String valueSets, Map<String, NodeStack> includedConcepts) {
    boolean ok = true;
    String sv = version == null ? system : system+"|"+version;
    int cc = 0;
    for (Element concept : concepts) {
      String code = concept.getChildValue("code");
      if (code != null) {
        NodeStack ns = stack.push(concept, cc, null, null);
        NodeStack existing = includedConcepts.putIfAbsent(sv+"#"+code+valueSets, ns);
        if (existing != null) {
          String display = concept.getChildValue("display");
          String existingDisplay = existing.getElement().getChildValue("display");
          // a different display means that both of them have a display. If either has none, it's just a repeat
          if (Utilities.noString(display) || Utilities.noString(existingDisplay) || display.equals(existingDisplay)) {
            warning(frame, errors, "2026-12-15", IssueType.BUSINESSRULE, ns, false, I18nConstants.VALUESET_INCLUDE_CONCEPT_DUPLICATE, sv, code, existing.getLiteralPath());
          } else {
            ok = rule(frame, errors, "2026-12-15", IssueType.BUSINESSRULE, ns, false, I18nConstants.VALUESET_INCLUDE_CONCEPT_DUPLICATE_DISPLAY, sv, code, existing.getLiteralPath(), existingDisplay, display) && ok;
          }
        }
      }
      cc++;
    }
    return ok;
  }

  /** the value sets an include imports, as part of a key: "" if none, otherwise sorted, so the order doesn't matter */
  private String includeValueSets(Element include) {
    List<String> list = new ArrayList<>();
    for (Element vs : include.getChildrenByName("valueSet")) {
      if (vs.primitiveValue() != null) {
        list.add(vs.primitiveValue());
      }
    }
    if (list.isEmpty()) {
      return "";
    }
    Collections.sort(list);
    return " in " + String.join(" ", list);
  }

  /**
   * expansion parameters declared in the value set itself (valueset-expansion-parameter extension on compose).
   * Parameters that only change how the codes are presented (language, display, properties) are fine, but
   * parameters that change which codes are in the value set mean that the value set has a different
   * membership for any system that doesn't process the extension
   */
  private void checkComposeExpansionParameters(ValidationFrame frame, List<ValidationMessage> errors, Element compose, NodeStack stack) {
    int i = 0;
    for (Element ext : compose.getChildrenByName("extension")) {
      if (isExpansionParameterExtension(ext)) {
        String name = getSubExtensionValue(ext, "name");
        if (name != null) {
          warning(frame, errors, "2026-12-04", IssueType.BUSINESSRULE, stack.push(ext, i, null, null), !(expansionParameterAffectsMembership(name) || PAGING_EXPANSION_PARAMETERS.contains(name)),
            I18nConstants.VALUESET_COMPOSE_PARAMETER_AFFECTS_MEMBERSHIP, name);
        }
      }
      i++;
    }
  }

  private boolean isExpansionParameterExtension(Element ext) {
    return Utilities.existsInList(ext.getNamedChildValue("url"), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD);
  }

  private String getSubExtensionValue(Element ext, String url) {
    for (Element sub : ext.getChildrenByName("extension")) {
      if (url.equals(sub.getNamedChildValue("url"))) {
        Element v = sub.getNamedChild("value", false);
        return v == null ? null : v.primitiveValue();
      }
    }
    return null;
  }

  private boolean validateValueSetInclude(ValidationContext valContext, List<ValidationMessage> errors, Element include, NodeStack stack, String vsid, boolean retired,  Element vsSrc, List<ParameterDeclaration> parameters, ValueSet vss, Map<String, NodeStack> includedConcepts) {
    boolean ok = true;
    String system = include.getChildValue("system");
    String version = include.getChildValue("version");
    if (system != null && system.contains("|")) {
      String uver = system.substring(system.indexOf("|")+1);
      system = system.substring(0, system.indexOf("|"));
      if (Utilities.noString(uver)) {
         warning(valContext.getFrame(), errors, "2024-06-13", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_REFERENCE_INVALID_TYPE_NO_VERSION_0, system);                   
      } else if (version == null) {
        ok = rule(valContext.getFrame(), errors, "2024-06-13", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_REFERENCE_INVALID_TYPE_NO_VERSION_1, uver) && ok;                   
      } else if (!uver.equals(version)) {
        ok = rule(valContext.getFrame(), errors, "2024-06-13", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_REFERENCE_INVALID_TYPE_NO_VERSION_2, uver, version) && ok;                   
      } else {
        ok = rule(valContext.getFrame(), errors, "2024-06-13", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_REFERENCE_INVALID_TYPE_NO_VERSION_3, uver) && ok;                             
      }
    }      

    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.VALUESET_IMPORT_CHECKS, stack.getLiteralPath(), vsSrc, include) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {
      List<Element> valuesets = include.getChildrenByName("valueSet");
      int i = 0;
      for (Element ve : valuesets) {
        String v = ve.getValue();
        if (v != null && v.startsWith("#")) {
          // a value set contained in this one: it's here, or nowhere (not in the context, nor on a terminology server)
          Element contained = findContained(vsSrc, v);
          NodeStack ns = stack.push(ve, i, ve.getProperty().getDefinition(), ve.getProperty().getDefinition());
          if (contained == null) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, ns.getLiteralPath(), false, I18nConstants.VALUESET_REFERENCE_UNKNOWN, v);
          } else {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, ns.getLiteralPath(), "ValueSet".equals(contained.fhirType()), I18nConstants.VALUESET_REFERENCE_INVALID_TYPE, v, contained.fhirType());
          }
          i++;
          continue;
        }
        ValueSet vs = context.findTxResource(ValueSet.class, v, ElementModelUtilities.getVersionResolutionRules(ve));
        if (vs == null) {
          // we couldn't find it, but it might be an implicit value set 
          ValueSetExpansionOutcome vse = context.expandVS(new ExpansionOptions().withCacheOk(true).withHierarchical(false).withMaxCount(0), v);
          if (!vse.isOk() ) {
            NodeStack ns = stack.push(ve, i, ve.getProperty().getDefinition(), ve.getProperty().getDefinition());

            Resource rs = context.fetchResource(Resource.class, v, ElementModelUtilities.getVersionResolutionRules(ve));
            if (rs != null) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, ns.getLiteralPath(), false, I18nConstants.VALUESET_REFERENCE_INVALID_TYPE, v, rs.fhirType());                      
            } else { 
              // todo: it's possible, at this point, that the txx server knows the value set, but it's not in scope
              // should we handle this case?
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, ns.getLiteralPath(), false, I18nConstants.VALUESET_REFERENCE_UNKNOWN, v);            
            }
          }
        }
        i++;
      }
      if (valuesets.size() > 1) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_IMPORT_UNION_INTERSECTION);                  
      }
    }
    if (system != null) {
      rule(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, Utilities.isAbsoluteUrl(system), system.startsWith("#") ? I18nConstants.VALUESET_INCLUDE_SYSTEM_ABSOLUTE_FRAG : I18nConstants.VALUESET_INCLUDE_SYSTEM_ABSOLUTE, system);
      if (system.startsWith("#")) {
        List<Element> cs = new ArrayList<>();
        for (Element contained : vsSrc.getChildrenByName("contained")) {
          if (("#"+contained.getIdBase()).equals(system)) {
            ok = false; // see absolute check above.

            if (rule(valContext.getFrame(), errors, "2024-02-10", IssueType.INVALID, stack, "CodeSystem".equals(contained.fhirType()), I18nConstants.VALUESET_INCLUDE_CS_NOT_CS, system, contained.fhirType())) {
              if (version == null || version.equals(contained.getChildValue("version"))) {
                cs.add(contained);
              }            
            } 
          }
        }
        if (cs.isEmpty()) {
          ok = rule(valContext.getFrame(), errors, "2024-02-10", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_NOT_FOUND : I18nConstants.VALUESET_INCLUDE_CSVER_NOT_FOUND, system, version) && ok;   
        } else {
          ok = rule(valContext.getFrame(), errors, "2024-02-10", IssueType.INVALID, stack, cs.size() == 1, version == null ? I18nConstants.VALUESET_INCLUDE_CS_MULTI_FOUND : I18nConstants.VALUESET_INCLUDE_CSVER_MULTI_FOUND, system, version) && ok;   
        }
      }
      if (version == null && !system.startsWith("#")) {
        CodeSystem cs = context.fetchCodeSystem(system, ElementModelUtilities.getVersionResolutionRules(include));

        if (cs != null && !CodeSystemUtilities.isExemptFromMultipleVersionChecking(system) && fetcher != null && ElementModelUtilities.getVersionResolutionRules(include) != VersionResolutionRules.LATEST) {
          Set<IValidatorResourceFetcher.ResourceVersionInformation> possibleVersions = fetcher.fetchCanonicalResourceVersions(resourceValidator(), valContext.getAppContext(), system);
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID,  stack.getLiteralPath()+".system", possibleVersions.size() <= 1, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_MULTIPLE_POSSIBLE_VERSIONS,
              system, cs.getVersion(), CommaSeparatedStringBuilder.join(", ", Utilities.sorted(IValidatorResourceFetcher.ResourceVersionInformation.toStrings(possibleVersions))));
        }
      }
    }
    List<Element> concepts = include.getChildrenByName("concept");
    List<Element> filters = include.getChildrenByName("filter");
    if (includedConcepts != null && !Utilities.noString(system)) {
      ok = checkDuplicateConcepts(valContext.getFrame(), errors, concepts, stack, system, version, includeValueSets(include), includedConcepts) && ok;
    }

    CodeSystemChecker csChecker = getSystemValidator(valContext.getFrame(), system, errors);
    CodeSystem cs = null;
    // a system that is a reference to a contained code system (#id) has been looked for in the value set, above (and
    // reported: it has to be the code system's url). It's not looked for anywhere else, and the concepts aren't
    // checked against it: there's no code system of that name to check them in
    boolean fragment = system != null && system.startsWith("#");
    if (!Utilities.noString(system)) {
      cs = fragment ? null : context.fetchCodeSystem(system, ElementModelUtilities.getVersionResolutionRules(include), version, null);
      if (cs == null && !fragment) {
        // can we get it from a terminology server? 
        cs = context.findTxResource(CodeSystem.class, system, ElementModelUtilities.getVersionResolutionRules(include), version, null);
      }
      boolean validateConcepts = !fragment;
      if (cs != null) { // if it's null, we can't analyse this
        ok = rule(valContext.getFrame(), errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !cs.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "CodeSystem", cs.getSourcePackage() != null ? cs.getSourcePackage().getVID() : "??") && ok;
        if (cs.getContent() == null) {
          warning(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_CONTENT : I18nConstants.VALUESET_INCLUDE_CSVER_CONTENT, system, "null", version);             
        } else {
          switch (cs.getContent()) {
          case EXAMPLE:
            warning(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_CONTENT : I18nConstants.VALUESET_INCLUDE_CSVER_CONTENT, system, cs.getContent().toCode(), version);             
            break;
          case FRAGMENT:
            hint(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_CONTENT : I18nConstants.VALUESET_INCLUDE_CSVER_CONTENT, system, cs.getContent().toCode(), version);             
            break;
          case SUPPLEMENT:
            validateConcepts = false;
            ok = rule(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_SUPPLEMENT : I18nConstants.VALUESET_INCLUDE_CSVER_SUPPLEMENT, system, cs.getSupplements(), version) && ok;             
            break;
          case NOTPRESENT:
            // what happens next depends on whether we can validate this codeSystem
            if (!context.getTxSupportInfo(cs.getUrl(), cs.getVersion()).isServerSide()) {
              validateConcepts = false;
              warning(valContext.getFrame(), errors, "2024-03-06", IssueType.INVALID, stack, false, version == null ? I18nConstants.VALUESET_INCLUDE_CS_CONTENT : I18nConstants.VALUESET_INCLUDE_CSVER_CONTENT, system, cs.getContent().toCode(), version);
            }
            break;
          default:
            break;
          }
        }
      } else {
        if (system.startsWith("urn:oid:")) {
          List<CodeSystem> csl = cu.fetchByIdentifier(CodeSystem.class, system);
          if (!csl.isEmpty()) {
            if (csl.size() == 1) {
              ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.INVALID, stack, csl.isEmpty(), I18nConstants.VALUESET_INCLUDE_WRONG_CS_OID, system, csl.get(0).getUrl()) && ok;
            } else {
              List<String> ids = new ArrayList<>();
              for (CodeSystem c : csl) {
                ids.add(c.getVersionedUrl());
              }
              ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.INVALID, stack, csl.isEmpty(), I18nConstants.VALUESET_INCLUDE_WRONG_CS_OID_PLURAL, system, CommaSeparatedStringBuilder.join(",", ids)) && ok;
            }
          }
        }
        ValueSet vs = fragment ? null : context.findTxResource(ValueSet.class, system, ElementModelUtilities.getVersionResolutionRules(include), version, null);
        if (vs != null) {
          validateConcepts = false;
          List<String> systems = TerminologyUtilities.listSystems(vs);
          if (systems.size() == 0) {
            ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.INVALID, stack, false, I18nConstants.VALUESET_INCLUDE_WRONG_VS, system) && ok;
          } else if (systems.size() == 1) {
            ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.INVALID, stack, false, I18nConstants.VALUESET_INCLUDE_WRONG_VS_HINT, system, systems.get(0)) && ok;
          } else { 
            ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.INVALID, stack, false, I18nConstants.VALUESET_INCLUDE_WRONG_VS_MANY, system, CommaSeparatedStringBuilder.join(", ", systems)) && ok;
          }
        }
      }
      if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.VALUESET_SYSTEM_CHECKS, stack.getLiteralPath(), vsSrc, include) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {

        if (!valContext.getFrame().getSettings().isNoTerminologyChecks() && validateConcepts) {
          boolean systemOk = true;
          int cc = 0;
          List<VSCodingValidationRequest> batch = new ArrayList<>();
          boolean first = true;
          int codeLimit = valContext.getFrame().getSettings().getCodeSystemValidationSizeLimit();
          if (codeLimit > 0 && concepts.size() > codeLimit) {
            hint(valContext.getFrame(), errors, "2023-09-06", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_INC_TOO_MANY_CODES, concepts.size(), codeLimit);
          } else if (context.isNoTerminologyServer()) {
            hint(valContext.getFrame(), errors, "2023-09-06", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_INC_NO_SERVER, concepts.size());
          } else {
            var si = context.getTxSupportInfo(system, version);
            if (concepts.size() > 1 && !si.isSupported()) {
              hint(valContext.getFrame(), errors, "2023-09-06", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_INC_CS_NO_SUPPORT, si.getServer(), system);
            } else if (concepts.size() > 1 && (si.getTestVersion() == null || !VersionUtilities.isThisOrLater("1.7.8", si.getTestVersion(), VersionUtilities.VersionPrecision.PATCH))) {
              hint(valContext.getFrame(), errors, "2023-09-06", IssueType.BUSINESSRULE, stack, false, I18nConstants.VALUESET_INC_NO_BATCH_ON_SERVER, si.getServer());
            } else {
              NotChecked notChecked = new NotChecked();
              int notSent = 0;
              try {
                for (Element concept : concepts) {
                  // we treat the first differently because we want to know if the system is worth validating. if it is, then we batch the rest
                  if (first) {
                    systemOk = validateValueSetIncludeConcept(valContext.getFrame(), errors, concept, stack, stack.push(concept, cc, null, null), system, version, csChecker, cs != null, vss, notChecked);
                    first = false;
                  } else if (systemOk) {
                    VSCodingValidationRequest req = prepareValidateValueSetIncludeConcept(errors, concept, stack.push(concept, cc, null, null), system, version, csChecker);
                    batch.add(req);
                    if (req.displayCheck != null) {
                      // whether the display is valid too goes in the same batch
                      batch.add(req.displayCheck);
                    }
                    if (batch.size() > VALIDATION_BATCH_SIZE) {
                      // after a batch that wasn't checked, the server isn't sent the rest
                      systemOk = executeValidationBatch(valContext.getFrame(), errors, vsid, retired, system, version, batch, stack, vss, notChecked);
                      batch.clear();
                    }
                  } else {
                    notSent++;
                  }
                  cc++;
                }
                executeValidationBatch(valContext.getFrame(), errors, vsid, retired, system, version, batch, stack, vss, notChecked);
              } catch (Exception e) {
                ok = false;
                VSCodingValidationRequest cv = batch.get(0);
                rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, cv.getStack().getLiteralPath(), false, e.getMessage());
              }
              // the codes not sent after a failure weren't checked either
              notChecked.notSent(notSent);
              report(valContext.getFrame(), errors, stack, notChecked);
            }
          }
        }
        int cf = 0;
        for (Element filter : filters) {
          ok = validateValueSetIncludeFilter(valContext.getFrame(), errors, filter, stack.push(filter, cf, null, null), system, version, cs, csChecker, parameters) && ok;
          cf++;
        }    
      }
      csChecker.finish(valContext.getFrame(), include, stack);
    } else {
      warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack, filters.size() == 0 && concepts.size() == 0, I18nConstants.VALUESET_NO_SYSTEM_WARNING);      
    }
    return ok;
  }

  /**
   * The options for checking a code in this value set against the terminology server.
   * <p>
   * Derived from the validator settings rather than ValidationOptions.defaults(), so that the validation
   * language comes along. Without it the request would still carry a displayLanguage merged in from the
   * expansion parameters, but findValidationLanguage() would see no language on the options and route the
   * request as though it had none - which sends a Czech display check to the default server rather than to
   * the one that is authoritative for Czech.
   * <p>
   * withLanguage() copies (getValidationOptionsLanguage never returns null), which matters because the
   * withCheckCodeSystemExampleContent/setDisplayWarningMode/withExternalSource that follow all mutate in place - and settings
   * is shared with every other validator in the run.
   */
  private ValidationOptions txOptions(ValidationFrame frame, NodeStack stack, ValueSet externalSource) {
    return txOptions(frame, stack, externalSource, null);
  }

  /** @param language the language to check displays in, if it isn't the language of the validation (an expansion says what language its displays are in) */
  private ValidationOptions txOptions(ValidationFrame frame, NodeStack stack, ValueSet externalSource, String language) {
    String lang = language != null ? language : ((InstanceValidator) parent).getValidationOptionsLanguage(frame, stack);
    return frame.getTxOptions().withLanguage(lang).withCheckCodeSystemExampleContent().setDisplayWarningMode(true).withExternalSource(externalSource);
  }

  /** @return false if the codes weren't checked: the server can't batch, there's no service, or the request failed */
  private boolean executeValidationBatch(ValidationFrame frame, List<ValidationMessage> errors, String vsid, boolean retired, String system,
      String version, List<VSCodingValidationRequest> batch, NodeStack baseStack, ValueSet vss, NotChecked notChecked) {
    if (batch.size() > 0) {
      SystemSupportInformation txInfo = context.getTxSupportInfo(system, version);
      if (checkTxBatchSupport(frame, errors, baseStack, txInfo, system+(version == null ? "" : "|"+version))) {
        long t = System.currentTimeMillis();
        log.debug("  : Validate "+batch.size()+" codes from "+system+" for "+vsid);
        context.validateCodeBatch(txOptions(frame, baseStack, vss), batch, null);
        log.debug("  :   .. "+(System.currentTimeMillis()-t)+"ms");
        List<VSCodingValidationRequest> codes = new ArrayList<>();
        for (VSCodingValidationRequest cv : batch) {
          if (!cv.displayOnly) { // a display-only request is read with the request for the code, below
            codes.add(cv);
          }
        }
        List<VSCodingValidationRequest> answered = answeredInBatch(codes, notChecked);
        for (VSCodingValidationRequest cv : answered) {
          if (version == null) {
            warningOrError(frame, !retired, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, cv.getStack(), cv.getResult().isOk(), I18nConstants.VALUESET_INCLUDE_INVALID_CONCEPT_CODE, system, cv.getCoding().getCode(), cv.getResult().getMessage());
          } else {
            warningOrError(frame, !retired, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, cv.getStack(), cv.getResult().isOk(), I18nConstants.VALUESET_INCLUDE_INVALID_CONCEPT_CODE_VER, system, version, cv.getCoding().getCode(), cv.getResult().getMessage());
          }
          processConceptIssues(frame, errors, cv.getStack().getElement(), cv.getStack(), system, version, cv.getResult(), cv.display, cv.acceptable, cv.acceptableStack);
          if (cv.getResult().isOk()) {
            checkAcceptableNotNeeded(frame, errors, cv.getStack(), system, version, cv.getCoding().getCode(), cv.display, cv.acceptable, cv.getResult(),
              cv.displayCheck == null ? null : cv.displayCheck.getResult(), vss);
          }
        }
        return answered.size() == codes.size();
      }
      return false;
    }
    return true;
  }

  private boolean validateValueSetIncludeConcept(ValidationFrame frame, List<ValidationMessage> errors, Element concept, NodeStack stackInc, NodeStack stack, String system, String version, CodeSystemChecker slv, boolean locallyKnownCodeSystem, ValueSet vs, NotChecked notChecked) {
    VSCodingValidationRequest req = prepareValidateValueSetIncludeConcept(errors, concept, stack, system, version, slv);
    String code = req.getCoding().getCode();
    String display = req.display;
    Element acceptable = req.acceptable;
    NodeStack acceptableStack = req.acceptableStack;

    if (!frame.getSettings().isNoTerminologyChecks()) {
      if (version == null) {
        ValidationResult vv = context.validateCode(txOptions(frame, stack, vs), req.getCoding(), null);
        if (vv.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
          if (isExampleUrl(system)) {
            if (frame.getSettings().isAllowExamplesInReferences()) {
              hint(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stackInc.getLiteralPath(), false, I18nConstants.VALUESET_EXAMPLE_SYSTEM_HINT, system);
            } else {
              rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stackInc.getLiteralPath(), false, I18nConstants.VALUESET_EXAMPLE_SYSTEM_ERROR, system);
            }
          } else {
            warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stackInc.getLiteralPath(), false, I18nConstants.VALUESET_UNC_SYSTEM_WARNING, system, vv.getMessage());
          }
          return false;
        } else if (!notChecked.add(vv, system)) {
          // no service, or the request failed: as for a batch, and the rest aren't sent
          return false;
        } else {
          boolean ok = vv.isOk();
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack, ok, I18nConstants.VALUESET_INCLUDE_INVALID_CONCEPT_CODE, system, code, vv.getMessage());
          if (vv.hasIssues()) {
            processConceptIssues(frame, errors, concept, stack, system, version, vv, display, acceptable, acceptableStack);
          } else if (vv.getMessage() != null) {
            hint(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack, false, vv.getMessage());
          }
          if (ok) {
            checkAcceptableNotNeeded(frame, errors, stack, system, version, code, display, acceptable, vv, null, vs);
          }
        }
      } else {
        ValidationResult vv = context.validateCode(txOptions(frame, stack, null), req.getCoding(), null);
        if (vv.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
          warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stackInc.getLiteralPath(), false, I18nConstants.VALUESET_UNC_SYSTEM_WARNING_VER, system+"#"+version, vv.getMessage());            
          return false;        
        } else if (!notChecked.add(vv, system)) {
          // no service, or the request failed: as for a batch, and the rest aren't sent
          return false;
        } else {
          boolean ok = vv.isOk();
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack, ok, I18nConstants.VALUESET_INCLUDE_INVALID_CONCEPT_CODE_VER, system, version, code, vv.getMessage());
          if (vv.hasIssues()) {
            processConceptIssues(frame, errors, concept, stack, system, version, vv, display, acceptable, acceptableStack);
          } else if (vv.getMessage() != null) {
            hint(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack, false, vv.getMessage());
          }
          if (ok) {
            checkAcceptableNotNeeded(frame, errors, stack, system, version, code, display, acceptable, vv, null, null);
          }
        }
      }
    }
    return true;
  }

  /** the resource contained in the value set that a fragment reference (#id) is to, if there is one */
  private Element findContained(Element vs, String ref) {
    for (Element contained : vs.getChildrenByName("contained")) {
      if (ref.substring(1).equals(contained.getIdBase())) {
        return contained;
      }
    }
    return null;
  }

  private Element findAcceptableDesignation(Element concept) {
    for (Element d : concept.getChildrenByName("designation")) {
      Element use = d.getNamedChild("use");
      if (use != null && ACCEPTABLE_SYSTEM.equals(use.getNamedChildValue("system")) && ACCEPTABLE_CODE.equals(use.getNamedChildValue("code"))) {
        return d;
      }
    }
    return null;
  }

  // the issue that says the display is wrong, if there is one. An invalid-display issue that is only information is
  // a comment on a display that is accepted (there's no display for the language, so the default one is fine; or
  // the code is in a reserved code space, and has no fixed display): that isn't a wrong display
  private OperationOutcome.OperationOutcomeIssueComponent invalidDisplayIssue(ValidationResult vr) {
    for (OperationOutcome.OperationOutcomeIssueComponent iss : vr.getIssues()) {
      if (iss.getSeverity() != OperationOutcome.IssueSeverity.INFORMATION && iss.getDetails().hasCoding(TX_ISSUE_TYPE, "invalid-display")) {
        return iss;
      }
    }
    return null;
  }

  private boolean hasInvalidDisplay(ValidationResult vr) {
    return invalidDisplayIssue(vr) != null;
  }

  private String invalidDisplayMessage(ValidationResult vr) {
    OperationOutcome.OperationOutcomeIssueComponent iss = invalidDisplayIssue(vr);
    return iss == null ? vr.getMessage() : iss.getDetails().getText();
  }

  /**
   * Where there's a designation giving the code system's display, and the display is already a valid display
   * for the code, the designation isn't needed (a hint). vr is the result of checking the designation's value,
   * displayResult the result of checking the display, if that has been done already (in the batch: see
   * VSCodingValidationRequest.displayCheck), and source the value set that check was made for (for its supplements),
   * if it was
   */
  private void checkAcceptableNotNeeded(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String system, String version, String code, String display, Element acceptable, ValidationResult vr, ValidationResult displayResult, ValueSet source) {
    if (acceptable == null || Utilities.noString(display)) {
      return;
    }
    boolean valid;
    if (display.equals(acceptable.getNamedChildValue("value"))) {
      valid = vr.isOk() && !hasInvalidDisplay(vr);
    } else {
      ValidationResult dvr = displayResult != null ? displayResult : context.validateCode(txOptions(frame, stack, source), new Coding(system, code, display).setVersion(version), null);
      valid = dvr.isOk() && !hasInvalidDisplay(dvr);
    }
    hint(frame, errors, "2026-12-11", IssueType.INFORMATIONAL, stack, !valid, I18nConstants.VALUESET_CONCEPT_ACCEPTABLE_DISPLAY_NOT_NEEDED, display, system, code);
  }

  private void processConceptIssues(ValidationFrame frame, List<ValidationMessage> errors, Element concept, NodeStack stack, String system, String version, ValidationResult vv, String display, Element acceptable, NodeStack acceptableStack) {
    for (OperationOutcome.OperationOutcomeIssueComponent iss : vv.getIssues()) {
      if (iss.getDetails().hasCoding(TX_ISSUE_TYPE, "invalid-code")) {
        // already handled.
      } else if (iss.getDetails().hasCoding(TX_ISSUE_TYPE, "invalid-display") && acceptable != null && iss.getSeverity() != OperationOutcome.IssueSeverity.INFORMATION) {
        // the designation says what the code system's display is, and it's wrong. An invalid-display issue that is
        // only information says the display is accepted (see invalidDisplayIssue), as the expansion check reads it:
        // that is the hint below
        rule(frame, errors, "2026-12-11", IssueType.BUSINESSRULE, acceptableStack, false, I18nConstants.VALUESET_CONCEPT_ACCEPTABLE_DISPLAY_INVALID,
          acceptable.getNamedChildValue("value"), system, concept.getChildValue("code"), iss.getDetails().getText());
      } else if (iss.getDetails().hasCoding(TX_ISSUE_TYPE, "invalid-display")) {
        hint(frame, errors, "2025-10-30", IssueType.INFORMATIONAL, stack, false,
          version == null ? I18nConstants.VALUESET_CODE_CONCEPT_HINT :  I18nConstants.VALUESET_CODE_CONCEPT_HINT_VER, display, system, version, iss.getDetails().getText());
      } else {
        var validationMessage = buildValidationMessage(vv.getTxLink(), vv.getDiagnostics(), concept.line(), concept.col(), stack.getLiteralPath(), iss);
        errors.add(validationMessage);
      }
    }
  }

  private VSCodingValidationRequest prepareValidateValueSetIncludeConcept(List<ValidationMessage> errors, Element concept, NodeStack stack, String system, String version, CodeSystemChecker slv) {
    String code = concept.getChildValue("code");
    String display = concept.getChildValue("display");
    slv.checkConcept(code, display);
    Element acceptable = findAcceptableDesignation(concept);

    Coding c = new Coding(system, code, acceptable == null ? display : acceptable.getNamedChildValue("value"));
    if (version != null) {
      c.setVersion(version);
    }
    VSCodingValidationRequest req = new VSCodingValidationRequest(stack, c);
    req.display = display;
    req.acceptable = acceptable;
    req.acceptableStack = acceptable == null ? null : stack.push(acceptable, concept.getChildrenByName("designation").indexOf(acceptable), null, null);
    if (acceptable != null && !Utilities.noString(display) && !display.equals(acceptable.getNamedChildValue("value"))) {
      // is the display a valid display too? Then the designation isn't needed (checkAcceptableNotNeeded)
      Coding dc = new Coding(system, code, display);
      if (version != null) {
        dc.setVersion(version);
      }
      req.displayCheck = new VSCodingValidationRequest(stack, dc);
      req.displayCheck.displayOnly = true;
    }
    return req;
  }

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "Regex sourced from FHIR ValueSet filter value; compiled to validate syntax only, not used in matching")
  private boolean validateValueSetIncludeFilter(ValidationFrame frame, List<ValidationMessage> errors, Element filter, NodeStack stack, String system, String version, CodeSystem cs, CodeSystemChecker csChecker, List<ParameterDeclaration> params) {
    boolean ok = true;
    String property = filter.getChildValue("property");
    String op = filter.getChildValue("op");
    Element ve = filter.getNamedChild("value");
    String value = ve == null ? null : ve.primitiveValue();
    Element expr = ve == null ? null : ve.getExtension(ExtensionDefinitions.EXT_CQF_EXP);
    
    if (property != null) {
      List<String> knownNames = new ArrayList<String>();
      csChecker.listPropertyNames(knownNames);

      boolean pok = false;
      if (cs == null) {
        pok = hint(frame, errors, "2024-03-09", IssueType.INVALID, stack, knownNames.contains(property), I18nConstants.VALUESET_UNKNOWN_FILTER_PROPERTY_NO_CS, property, system, CommaSeparatedStringBuilder.join(",", knownNames));        
      } else {
        pok = warning(frame, errors, "2024-03-09", IssueType.INVALID, stack, knownNames.contains(property), I18nConstants.VALUESET_UNKNOWN_FILTER_PROPERTY, property, system, CommaSeparatedStringBuilder.join(",", knownNames));
      }
      if (pok) {
        PropertyValidationRules rules = csChecker.rulesForFilter(property, EnumSet.noneOf(PropertyOperation.class));
        if (rules != null) {
          if (!rules.getOps().isEmpty()) {
            ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack,op == null || opInSet(op, rules.getOps()), I18nConstants.VALUESET_BAD_FILTER_OP, op, property, CommaSeparatedStringBuilder.join(",", rules.getOps()), system) && ok;
          }

          if (value == null) {
            if (rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, expr != null && expr.hasChild("value"), I18nConstants.VALUESET_BAD_FILTER_EXPR_OR_VALUE)) {
              NodeStack estack = stack.push(expr, -1, null, null);  
              expr = expr.getNamedChild("value"); 
              estack = estack.push(expr, -1, null, null);  
              String lang = expr.getNamedChildValue("language");
              if (rule(frame, errors, "2024-03-09", IssueType.INVALID, estack, "text/fhirpath".equals(lang), I18nConstants.VALUESET_BAD_FILTER_EXPR_LANG, lang)) {
                String expression = expr.getNamedChildValue("expression");
                ExpressionNode node = null;
                try {
                  node = fpe.parse(frame.newFHIRPathFrame(fpe), expression);
                } catch (Exception e) {
                  rule(frame, errors, "2024-03-09", IssueType.EXCEPTION, estack, false, I18nConstants.VALUESET_BAD_FILTER_EXPR_VALUE, expression, e.getMessage());
                  ok = false;
                }
                if (node != null) {
                  checkFHIRPathRegexes(frame, errors, estack, node);
                  Set<String> constants = new HashSet<>();
                  scanForConstants(constants, node);
                  for (String s : constants) {
                    String pn = s.substring(1);
                    ParameterDeclaration p = null;
                    for (ParameterDeclaration pd : params) {
                      if (pd.getName().equals(pn)) {
                        p = pd;
                      }
                    }
                    if (p == null) {
                      rule(frame, errors, "2024-03-09", IssueType.EXCEPTION, estack, false, I18nConstants.VALUESET_BAD_FILTER_EXPR_PARAM_NAME, expression, pn);
                      ok = false;                    
                    } else {
                      p.used = true;
                    }
                  }
                }
              } else {
                ok = false;
              }
            } else {
              ok = false;
            }

          } else {
            ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, expr == null, I18nConstants.VALUESET_BAD_FILTER_EXPR_AND_VALUE) && ok;
            
            if ("exists".equals(op)) {
              ok = checkFilterValue(frame, errors, stack, system, version, ok, property, op, value,  new PropertyValidationRules(PropertyFilterType.Boolean, null)) && ok;
            } else if ("regex".equals(op)) {
              String err = null;
              try {
                //Regex sourced from FHIR ValueSet filter value; compiled to validate syntax only, not used in matching
                Pattern compiled = Pattern.compile(value);
              } catch (PatternSyntaxException e) {
                err = e.getMessage();
              }            
              ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, err == null, I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_REGEX, property, value, err) && ok;
              ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, !"concept".equals(property), I18nConstants.VALUESET_BAD_PROPERTY_NO_REGEX, property) && ok;
            } else if (Utilities.existsInList(op, "in", "not-in")) {
              String[] filterValues = value.split("\\,");
              for (String v : filterValues) {
                ok = checkFilterValue(frame, errors, stack, system, version, ok, property, op, v, rules) && ok;
              }
            } else {
              ok = checkFilterValue(frame, errors, stack, system, version, ok, property, op, value, rules) && ok;
            }
          }
        }
      }
    }

    return ok;
  }

  private void scanForConstants(Set<String> constants, ExpressionNode node) {
    if (node.getKind() == Kind.Constant) {
      constants.add(node.getConstant().primitiveValue());
    }
    if (node.getOpNext() != null) {
      scanForConstants(constants, node.getOpNext());
    }
    if (node.getInner() != null) {
      scanForConstants(constants, node.getInner());
    }
    if (node.getGroup() != null) {
      scanForConstants(constants, node.getGroup());
    }
    if (node.getParameters() != null) {
      for (ExpressionNode p : node.getParameters()) {
        scanForConstants(constants, p);
      }
    }
  }

  private boolean opInSet(String op, EnumSet<PropertyOperation> ops) {
    switch (op) {
    case "=": return ops.contains(PropertyOperation.Equals); 
    case "is-a": return ops.contains(PropertyOperation.IsA); 
    case "descendent-of": return ops.contains(PropertyOperation.DescendentOf);  
    case "is-not-a": return ops.contains(PropertyOperation.IsNotA); 
    case "regex": return ops.contains(PropertyOperation.RegEx);  
    case "in": return ops.contains(PropertyOperation.In);   
    case "not-in": return ops.contains(PropertyOperation.NotIn);  
    case "generalizes": return ops.contains(PropertyOperation.Generalizes);  
    case "child-of": return ops.contains(PropertyOperation.ChildOf);  
    case "descendent-leaf": return ops.contains(PropertyOperation.DescendentLeaf); 
    case "exists": return ops.contains(PropertyOperation.Exists);
    }
    return false;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored, bounded date/time segments, safe; anchored, non-overlapping segments, safe")
  private boolean checkFilterValue(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String system, String version,boolean ok, String property, String op, String value, PropertyValidationRules rules) {
    if (rules.getType() != null) {
      if (!Utilities.existsInList(op, "in", "not-in")) {
        hint(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(), !value.contains(","), I18nConstants.VALUESET_BAD_FILTER_VALUE_HAS_COMMA, rules.getType().toString());
      }
      switch (rules.getType()) {
      case Boolean:
        ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, 
            Utilities.existsInList(value, "true", "false"), 
            I18nConstants.VALUESET_BAD_FILTER_VALUE_BOOLEAN, property, value) && ok;
        break;
      case String:
        // nothing to check
        break;
      case Code:
        ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, 
            value.trim().equals(value), 
            I18nConstants.VALUESET_BAD_FILTER_VALUE_CODE, property, value) && ok;
        if (!frame.getSettings().isNoTerminologyChecks() && (rules.getCodeValidation() == CodeValidationRule.Error || rules.getCodeValidation() == CodeValidationRule.Warning)) {
          ValidationResult vr = context.validateCode(frame.getTxOptions(), system, version, value, null);
          if (vr.isOk()) {
            warning(frame, errors, "2025-06-04", IssueType.INVALID, stack.getLiteralPath(), !vr.isInactive(), I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_CODE_INACTIVE, property, value, system);            
          } else if (rules.getCodeValidation() == CodeValidationRule.Error) {
            ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(), false, rules.isChange() ? I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_CODE_CHANGE : I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_CODE, property, value, system, vr.getMessage()) && ok;
          } else {
            warning(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(), false, rules.isChange() ? I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_CODE_CHANGE : I18nConstants.VALUESET_BAD_FILTER_VALUE_VALID_CODE, property, value, system, vr.getMessage());
          }
        }
        break;
      case CodeList:
        ok = rule(frame, errors, "2024-05-12", IssueType.INVALID, stack.getLiteralPath(), rules.getCodeList().contains(value), I18nConstants.VALUESET_BAD_FILTER_VALUE_DATETIME, property, value) && ok;
        break;        
      case DateTime:
        if (value != null && Utilities.startsWithInList(value, "eq", "ne", "gt", "lt", "ge", "le", "sa", "eb", "ap")) {
          value = value.substring(2);
        }  
        //anchored, bounded date/time segments, safe
        boolean validDateTime = value.matches("([0-9]([0-9]([0-9][1-9]|[1-9]0)|[1-9]00)|[1-9]000)(-(0[1-9]|1[0-2])(-(0[1-9]|[1-2][0-9]|3[0-1])(T([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]+)?(Z|(\\+|-)((0[0-9]|1[0-3]):[0-5][0-9]|14:00))?)?)?)?");
        ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(),
            validDateTime,
            I18nConstants.VALUESET_BAD_FILTER_VALUE_DATETIME, property, value) && ok;
        break;
      case Decimal:
        if (value != null && Utilities.startsWithInList(value, "eq", "ne", "gt", "lt", "ge", "le", "sa", "eb", "ap")) {
          value = value.substring(2);
        }  
        ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(),
            Utilities.isDecimal(value, true), 
            I18nConstants.VALUESET_BAD_FILTER_VALUE_DECIMAL, property, value) && ok;
        break;
      case Integer:
        if (value != null && Utilities.startsWithInList(value, "eq", "ne", "gt", "lt", "ge", "le", "sa", "eb", "ap")) {
          value = value.substring(2);
        }  
        ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack.getLiteralPath(),
            Utilities.isInteger(value), 
            I18nConstants.VALUESET_BAD_FILTER_VALUE_INTEGER, property, value) && ok;
        break;
      case Coding :
        Coding code;
        //anchored, non-overlapping segments, safe
        boolean isCodingLegacyFormat = value.matches("[a-zA-Z][a-zA-Z0-9+.-]*:[^\\s|]+\\|\\S+");
        if (isCodingLegacyFormat) {
          warning(frame, errors, "2025-07-10", IssueType.INVALID, stack, false, I18nConstants.VALUESET_BAD_FILTER_VALUE_CODED_LEGACY, property, value);
          code = new Coding().setSystem(value.substring(0, value.lastIndexOf("|"))).setCode(value.substring(value.lastIndexOf("|") + 1));
        } else {
          code = Coding.fromLiteral(value);
        }

        if (code == null) {
          ok = rule(frame, errors, "2025-07-10", IssueType.INVALID, stack, false, I18nConstants.VALUESET_BAD_FILTER_VALUE_CODED, property, value) && ok;
        } else if (!frame.getSettings().isNoTerminologyChecks()) {
          ValidationResult vr = context.validateCode(frame.getTxOptions(), code, null);
          ok = rule(frame, errors, "2024-03-09", IssueType.INVALID, stack, vr.isOk(), I18nConstants.VALUESET_BAD_FILTER_VALUE_CODED_INVALID, property, value, vr.getMessage()) && ok;
        }
        break;
      default:
        break;        
      }
    }
    return ok;
  }

  private boolean validateValueSetExpansion(ValidationContext valContext, List<ValidationMessage> errors, Element expansion, NodeStack stack, String vsid, Element vsSrc, ValueSet vs) {
    boolean ok = true;
    // we start by validating the contains, and collecting any obligations for the parameters and properties
    Set<String> versionedSystems = new HashSet<>();
    Set<String> unversionedSystems = new HashSet<>();
    Set<String> keys = new HashSet<>();
    Map<String, Set<String>> properties = new HashMap<>();
    List<Element> parameters = expansion.getChildrenByName("parameter");
    List<Element> controlParameters = filterParameters(parameters);

    warning(valContext.getFrame(), errors, "2026-03-27", IssueType.BUSINESSRULE, stack, !controlParameters.isEmpty(), I18nConstants.VALUESET_EXPANSION_PARAMETER_NOT_FOUND);
    hint(valContext.getFrame(), errors, "2026-03-27", IssueType.BUSINESSRULE, stack, expansion.hasChild("identifier"), I18nConstants.VALUESET_EXPANSION_NO_IDENTIFIER);
    // if there's a date, it should be the same or after the vs date

    AtomicInteger count = new AtomicInteger();
    List<VSCodingValidationRequest> displayChecks = new ArrayList<>();
    List<Element> containsList = expansion.getChildrenByName("contains");
    int cc = 0;
    for (Element contains : containsList) {
      ok = validateValueSetExpansionContains(valContext, errors, contains, stack.push(contains, cc, null, null),
        versionedSystems, unversionedSystems, properties, keys, count, displayChecks) && ok;
      cc++;
    }
    ok = checkExpansionDisplays(valContext.getFrame(), errors, stack, displayChecks, vs, expansionDisplayLanguage(parameters)) && ok;

    // ok we have 3 lists now, all systems, systems that don't have versions, and all the properties
    String total = expansion.getNamedChildValue("total");
    String offset = expansion.getNamedChildValue("offset");
    if (total != null && offset != null && Utilities.isInteger(total) && Utilities.isInteger(offset)) {
      int t = Integer.parseInt(total);
      int o = Integer.parseInt(offset);
      warning(valContext.getFrame(), errors, "2026-03-27", IssueType.INVALID, stack, o+count.intValue() <= t, I18nConstants.VALUESET_EXPANSION_PARAMETER_COUNT_WRONG, total, count.intValue(), offset);
    }

    Set<String> usedSystems = scanForUsedCodeSystems(parameters);
    for (String system : unversionedSystems) {
      Set<String> matches = findVersionMatches(system, usedSystems);
      if (matches.isEmpty()) {
        warning(valContext.getFrame(), errors, "2026-03-27", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_PARAMETER_SYSTEM_NEEDED, system);
      } else if (matches.size() > 1) {
        ok = rule(valContext.getFrame(), errors, "2026-03-27", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_PARAMETER_SYSTEM_MULTIPLE, system, CommaSeparatedStringBuilder.join(", ", matches)) && ok;
      }
    }
    // there should be parameters for code system for each code system in the expansion

    for (String p : properties.keySet()) {
      Element defn = getPropertyDefinition(expansion, p);
      if (defn == null) {
        ok = rule(valContext.getFrame(), errors, "2026-03-27", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_PROPERTY_NO_DEFN, p) && ok;
      } else {
        // todo: check types
      }
    }

    // if there's a compose, and we can produce a valid value set from it, we expand it, and compare the members.
    // (no compose, nothing to compare the expansion with)
    if (vs != null && vsSrc.hasChild("compose")) {
      checkExpansionAgainstCompose(valContext.getFrame(), errors, expansion, stack, vsSrc, vs, parameters, keys, count.intValue(), versionedSystems, unversionedSystems);
    }
    return ok;
  }

  /**
   * parameters that change which codes are in an expansion. Any other parameter only changes how the codes are
   * presented, or is about the mechanics of the request, or isn't known - and a server that echoes a parameter
   * that isn't known here doesn't make the expansions incomparable. (Paging is dealt with separately)
   */
  private static final Set<String> MEMBERSHIP_EXPANSION_PARAMETERS = new HashSet<>(Arrays.asList(
    "activeOnly", "excludeNotForUI", "excludePostCoordinated", "versionsMatch", "filter", "date", "exclude-system",
    "system-version", "check-system-version", "force-system-version",
    "default-valueset-version", "check-valueset-version", "force-valueset-version",
    // which version is used when none is named; which version of the value set; and (R5) the context the expansion is for
    "default-to-latest-version", "valueSetVersion", "context", "contextDirection"));

  // paging. These do change membership (of the page), and are dealt with separately when cross-checking
  private static final Set<String> PAGING_EXPANSION_PARAMETERS = new HashSet<>(Arrays.asList("count", "offset"));

  // boolean parameters that default to false, so false is the same as absent
  private static final Set<String> FALSE_DEFAULT_EXPANSION_PARAMETERS = new HashSet<>(Arrays.asList(
    "activeOnly", "excludeNotForUI", "excludePostCoordinated", "versionsMatch", "default-to-latest-version"));

  // parameters that say which version of a code system to use: system|version
  private static final Set<String> VERSION_EXPANSION_PARAMETERS = new HashSet<>(Arrays.asList(
    "system-version", "check-system-version", "force-system-version"));

  private static final List<String> USED_PARAMETERS = Arrays.asList("used-codesystem", "used-valueset", "used-supplement");

  private boolean expansionParameterAffectsMembership(String name) {
    return MEMBERSHIP_EXPANSION_PARAMETERS.contains(name);
  }

  /**
   * the parameters a server reports about what it did (as opposed to the parameters of the request, which it echoes)
   */
  private boolean isExpansionResultParameter(String name) {
    return name.startsWith("used-") || name.startsWith("warning-") || "version".equals(name);
  }

  /**
   * A url for the value set's compose, to expand it and check codes against it: made from the compose itself (a
   * name-based UUID), so that the same compose has the same url every time. What the terminology cache keeps is
   * keyed on the url (a code validated against the value set), and a new url every run would add entries that are
   * never used again. Two value sets with the same compose share the answers, as they should: the compose (and the
   * expansion parameters it declares) decides what's in them
   */
  private String composeUrl(ValueSet vs) {
    ValueSet c = new ValueSet();
    c.setCompose(vs.getCompose());
    String json;
    try {
      json = new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).composeString(c);
    } catch (Exception e) {
      return "urn:uuid:"+UUID.randomUUID().toString().toLowerCase();
    }
    return "urn:uuid:"+UUID.nameUUIDFromBytes(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().toLowerCase();
  }

  private void checkExpansionAgainstCompose(ValidationFrame frame, List<ValidationMessage> errors, Element expansion, NodeStack stack, Element vsSrc, ValueSet vs,
                                            List<Element> parameters, Set<String> keys, int count, Set<String> versionedSystems, Set<String> unversionedSystems) {
    // safe to hack it here, because we're otherwise finished with it. With no version, the expansion is cached by
    // its compose, not its url; the url is the compose's own (composeUrl), for checking codes against it
    String tempUrl = composeUrl(vs);
    vs.setUrl(tempUrl);
    vs.setVersion(null);
    vs.setExpansion(null);
    ValueSetExpansionOutcome vse;
    try {
      // at least as many codes as the stated expansion has (and one more, so that more shows): the default limit
      // (1000) made a bigger expansion look incomplete, and every code past it was then checked one by one
      vse = context.expandVS(vs, true, false, Math.max(count + 1, DEFAULT_EXPANSION_COUNT));
    } catch (Exception e) {
      warning(frame, errors, "2026-12-04", IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_EXPANSION_NOT_CHECKED, e.getMessage());
      return;
    }
    if (!vse.isOk() || vse.getValueset() == null) {
      warning(frame, errors, "2026-12-04", IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_EXPANSION_NOT_CHECKED, vse.getError() == null ? "?" : vse.getError());
      return;
    }
    ValueSet.ValueSetExpansionComponent exp = vse.getValueset().getExpansion();

    // 1. the versions of things used: stated in the expansion vs used by the validator's expansion
    Map<String, Map<String, Set<String>>> statedUsed = new HashMap<>();
    for (Element parameter : parameters) {
      String name = parameter.getNamedChildValue("name");
      Element v = parameter.getNamedChild("value", false);
      addUsed(statedUsed, name, v == null ? null : v.primitiveValue(), null);
    }
    // the code systems the parameters state a version for; the others only have the versions in the contains
    Set<String> paramCodeSystems = new HashSet<>(statedUsed.getOrDefault("used-codesystem", new HashMap<>()).keySet());
    for (String s : versionedSystems) {
      addUsed(statedUsed, "used-codesystem", s, null);
    }
    Map<String, Map<String, Set<String>>> ourUsed = new HashMap<>();
    for (ValueSet.ValueSetExpansionParameterComponent p : exp.getParameterList()) {
      addUsed(ourUsed, p.getName(), p.hasValue() ? p.getValue().primitiveValue() : null, tempUrl);
    }
    boolean versionsDiffer = false;
    for (String kind : USED_PARAMETERS) {
      Map<String, Set<String>> stated = statedUsed.getOrDefault(kind, new HashMap<>());
      Map<String, Set<String>> ours = ourUsed.getOrDefault(kind, new HashMap<>());
      for (String url : Utilities.sorted(ours.keySet())) {
        Set<String> ov = ours.get(url);
        Set<String> sv = stated.get(url);
        if (sv == null || sv.isEmpty()) {
          // if it's an unversioned system in the contains, that's already been reported (VALUESET_EXPANSION_PARAMETER_SYSTEM_NEEDED),
          // and an expansion without any parameters has been told so already (VALUESET_EXPANSION_PARAMETER_NOT_FOUND)
          if (!ov.isEmpty() && !parameters.isEmpty() && !("used-codesystem".equals(kind) && unversionedSystems.contains(url))) {
            warning(frame, errors, "2026-12-04", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_USED_VERSION_MISSING, kind, url, CommaSeparatedStringBuilder.join(", ", Utilities.sorted(ov)));
          }
        } else if (!ov.isEmpty() && !sv.equals(ov)) {
          if ("used-codesystem".equals(kind) && !paramCodeSystems.contains(url)) {
            warning(frame, errors, "2026-12-04", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_CONTAINS_VERSION_DIFFERENT, url,
              CommaSeparatedStringBuilder.join(", ", Utilities.sorted(sv)), CommaSeparatedStringBuilder.join(", ", Utilities.sorted(ov)));
          } else {
            warning(frame, errors, "2026-12-04", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_USED_VERSION_DIFFERENT, kind, url,
              CommaSeparatedStringBuilder.join(", ", Utilities.sorted(sv)), CommaSeparatedStringBuilder.join(", ", Utilities.sorted(ov)));
          }
          if (!"used-supplement".equals(kind)) {
            versionsDiffer = true;
          }
        }
      }
      if (!ours.isEmpty()) { // if our expansion doesn't report this kind at all, we can't say it wasn't used
        for (String url : Utilities.sorted(stated.keySet())) {
          if (!ours.containsKey(url)) {
            warning(frame, errors, "2026-12-04", IssueType.INVALID, stack, false, I18nConstants.VALUESET_EXPANSION_USED_NOT_USED, kind, url,
              stated.get(url).isEmpty() ? "?" : CommaSeparatedStringBuilder.join(", ", Utilities.sorted(stated.get(url))));
          }
        }
      }
    }
    if (versionsDiffer) {
      // already reported. A difference in the parameters (a system-version, typically) would only say why, and the
      // differences in content would just be noise
      return;
    }

    // 2. the parameters that control membership: the ones in the value set + the context, vs the ones stated in the expansion.
    // A version parameter (system-version etc) for a code system that neither expansion has codes from doesn't apply
    // (the context's system-version for SNOMED CT, on a value set of LOINC codes)
    Set<String> systems = new HashSet<>(unversionedSystems);
    for (String s : versionedSystems) {
      systems.add(s.substring(0, s.indexOf("|")));
    }
    collectSystems(exp.getContainsList(), systems);
    Map<String, Set<String>> ourParams = new TreeMap<>();
    for (Element compose : vsSrc.getChildrenByName("compose")) {
      for (Element ext : compose.getChildrenByName("extension")) {
        if (isExpansionParameterExtension(ext)) {
          addComparableParameter(ourParams, systems, getSubExtensionValue(ext, "name"), getSubExtensionValue(ext, "value"));
        }
      }
    }
    Parameters cp = context.getExpansionParameters();
    if (cp != null) {
      // the context's parameters win over the value set's, as far as they can (see ExpansionParameterRules)
      for (Parameters.ParametersParameterComponent p : cp.getParameterList()) {
        String v = p.hasValue() ? p.getValue().primitiveValue() : null;
        if (p.getName() != null && ourParams.containsKey(p.getName())) {
          ourParams.get(p.getName()).removeIf(ov -> ExpansionParameterRules.replaces(p.getName(), v, p.getName(), ov));
          if (ourParams.get(p.getName()).isEmpty()) {
            ourParams.remove(p.getName());
          }
        }
      }
      for (Parameters.ParametersParameterComponent p : cp.getParameterList()) {
        addComparableParameter(ourParams, systems, p.getName(), p.hasValue() ? p.getValue().primitiveValue() : null);
      }
    }
    Map<String, Set<String>> statedParams = new TreeMap<>();
    for (Element parameter : parameters) {
      Element v = parameter.getNamedChild("value", false);
      addComparableParameter(statedParams, systems, parameter.getNamedChildValue("name"), v == null ? null : v.primitiveValue());
    }
    if (!statedParams.equals(ourParams)) {
      warning(frame, errors, "2026-12-04", IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_EXPANSION_PARAMS_DIFFERENT, describeParameters(statedParams), describeParameters(ourParams));
      return;
    }

    // 3. our expansion might be incomplete (typically SNOMED CT, where the server won't return everything).
    // The codes it does have are still members, so missing codes can still be reported, but a code in the
    // provided expansion that we didn't see might just be in the part we didn't get
    AtomicInteger ourCount = new AtomicInteger();
    Set<String> ourKeys = new HashSet<>();
    collectKeys(exp.getContainsList(), ourKeys, ourCount);
    // offset = 0 is not a page - servers often report it for a complete expansion
    boolean ourIncomplete = (exp.hasTotal() && exp.getTotal() > ourCount.intValue()) || (exp.hasOffset() && exp.getOffset() > 0) || isUnclosed(exp);

    // 4. if the expansion is a page, codes that aren't in it are presumed to be on another page.
    // Servers routinely echo offset = 0 and count = (some big number) on a complete expansion, so neither
    // being present means paging by itself: it's a page if it doesn't start at the beginning, if the total
    // says there's more, or (no total) if it's filled the count it was asked for
    // an unclosed expansion doesn't claim to list everything, so it's treated the same way
    boolean paged = intValue(expansion.getNamedChildValue("offset")) > 0 || intValue(getParameterValue(parameters, "offset")) > 0 || isUnclosed(expansion);
    String total = expansion.getNamedChildValue("total");
    if (total != null && Utilities.isInteger(total)) {
      if (Integer.parseInt(total) > count) {
        paged = true;
      }
    } else {
      int countParam = intValue(getParameterValue(parameters, "count"));
      if (countParam > 0 && count >= countParam) {
        paged = true;
      }
    }

    Set<String> missing = new HashSet<>();
    Set<String> extra = new HashSet<>(keys);
    for (String k : ourKeys) {
      if (!extra.remove(k)) {
        missing.add(k);
      }
    }
    if (!paged) {
      warningPlural(frame, errors, "2026-03-27", IssueType.INVALID, stack, missing.isEmpty(), missing.size(), I18nConstants.VALUESET_EXPANSION_MISSING, showCodeList(missing));
    }
    if (ourIncomplete && !extra.isEmpty()) {
      // the codes we didn't see might be in the part of the expansion we didn't get. Ask the terminology service
      // about them directly: the ones that are members are fine, the ones that are definitely not are extra, and
      // the ones it can't say about are reported with a note that our expansion is incomplete
      Set<String> undetermined = new HashSet<>();
      checkMembership(frame, stack, vs, extra, undetermined);
      warningPlural(frame, errors, "2026-12-04", IssueType.INVALID, stack, undetermined.isEmpty(), undetermined.size(), I18nConstants.VALUESET_EXPANSION_EXTRA_INCOMPLETE, showCodeList(undetermined));
    }
    warningPlural(frame, errors, "2026-03-27", IssueType.INVALID, stack, extra.isEmpty(), extra.size(), I18nConstants.VALUESET_EXPANSION_EXTRA, showCodeList(extra));
  }

  /**
   * check the membership of the codes in extra (system#code) in the value set directly. On return, extra holds
   * only the codes that are definitely not in the value set, and undetermined the codes that couldn't be checked.
   * One code is validated on its own; more than one is validated in batches
   */
  void checkMembership(ValidationFrame frame, NodeStack stack, ValueSet vs, Set<String> extra, Set<String> undetermined) {
    if (frame.getSettings().isNoTerminologyChecks()) {
      undetermined.addAll(extra);
      extra.clear();
      return;
    }
    List<String> keys = Utilities.sorted(extra);
    extra.clear();
    if (keys.size() > MAX_MEMBERSHIP_CHECKS) {
      undetermined.addAll(keys.subList(MAX_MEMBERSHIP_CHECKS, keys.size()));
      keys = keys.subList(0, MAX_MEMBERSHIP_CHECKS);
    }
    ValidationOptions options = txOptions(frame, stack, vs);
    Set<String> done = new HashSet<>();
    try {
      if (keys.size() == 1) {
        String key = keys.get(0);
        classifyMembership(key, context.validateCode(options, codingForKey(key), vs), extra, undetermined);
        done.add(key);
      } else {
        for (int i = 0; i < keys.size(); i += VALIDATION_BATCH_SIZE) {
          List<CodingValidationRequest> batch = new ArrayList<>();
          for (String key : keys.subList(i, Math.min(i + VALIDATION_BATCH_SIZE, keys.size()))) {
            batch.add(new CodingValidationRequest(codingForKey(key)));
          }
          context.validateCodeBatch(options, batch, vs);
          for (CodingValidationRequest cv : batch) {
            String key = cv.getCoding().getSystem()+"#"+cv.getCoding().getCode();
            classifyMembership(key, cv.getResult(), extra, undetermined);
            done.add(key);
          }
          if (anyNotChecked(batch)) {
            break; // no service, or the request failed: the rest can't be determined either, and aren't sent
          }
        }
      }
    } catch (Exception e) {
      // no terminology service, or it failed: anything not yet classified can't be determined (below)
    }
    for (String key : keys) {
      if (!done.contains(key)) {
        undetermined.add(key);
      }
    }
  }

  private Coding codingForKey(String key) {
    int i = key.indexOf("#");
    return new Coding(key.substring(0, i), key.substring(i+1), null);
  }

  private void classifyMembership(String key, ValidationResult vr, Set<String> extra, Set<String> undetermined) {
    if (vr == null) {
      undetermined.add(key);
    } else if (vr.isOk() && vr.getCode() != null) {
      // it's a member - nothing to report
    } else if (!vr.isOk() && vr.getErrorClass() == null && (vr.getUnknownSystems() == null || vr.getUnknownSystems().isEmpty())) {
      extra.add(key);
    } else {
      // e.g. no terminology service, unknown code system, or an unknown code in a fragment
      undetermined.add(key);
    }
  }

  private void collectSystems(List<ValueSet.ValueSetExpansionContainsComponent> list, Set<String> systems) {
    for (ValueSet.ValueSetExpansionContainsComponent ccs : list) {
      if (ccs.hasSystem()) {
        systems.add(ccs.getSystem());
      }
      collectSystems(ccs.getContainsList(), systems);
    }
  }

  private void collectKeys(List<ValueSet.ValueSetExpansionContainsComponent> list, Set<String> keys, AtomicInteger count) {
    for (ValueSet.ValueSetExpansionContainsComponent ccs : list) {
      if (ccs.hasCode()) {
        count.incrementAndGet();
        keys.add(ccs.getSystem()+"#"+ccs.getCode());
      }
      collectKeys(ccs.getContainsList(), keys, count);
    }
  }

  private String getParameterValue(List<Element> parameters, String name) {
    for (Element parameter : parameters) {
      if (name.equals(parameter.getNamedChildValue("name"))) {
        Element v = parameter.getNamedChild("value", false);
        return v == null ? null : v.primitiveValue();
      }
    }
    return null;
  }

  /**
   * whether an expansion says it doesn't list all the codes (valueset-unclosed, or too costly)
   */
  private boolean isUnclosed(Element expansion) {
    for (Element ext : expansion.getChildrenByName("extension")) {
      if (isUnclosedExtension(ext.getNamedChildValue("url"), ext.getNamedChild("value", false) == null ? null : ext.getNamedChild("value", false).primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  private boolean isUnclosed(ValueSet.ValueSetExpansionComponent exp) {
    for (Extension ext : exp.getExtension()) {
      if (isUnclosedExtension(ext.getUrl(), ext.hasValue() ? ext.getValue().primitiveValue() : null)) {
        return true;
      }
    }
    return false;
  }

  private boolean isUnclosedExtension(String url, String value) {
    if (ExtensionDefinitions.EXT_UNCLOSED.equals(url)) {
      return !"false".equals(value);
    }
    return ExtensionDefinitions.EXT_EXP_TOOCOSTLY.equals(url);
  }

  private int intValue(String s) {
    return s != null && Utilities.isInteger(s) ? Integer.parseInt(s) : 0;
  }

  private void addUsed(Map<String, Map<String, Set<String>>> used, String name, String value, String ignoreUrl) {
    if (name == null || value == null) {
      return;
    }
    String kind = "version".equals(name) ? "used-codesystem" : name; // R4 used 'version' for this
    if (!USED_PARAMETERS.contains(kind)) {
      return;
    }
    String url = value.contains("|") ? value.substring(0, value.indexOf("|")) : value;
    String version = value.contains("|") ? value.substring(value.indexOf("|")+1) : null;
    if (url.equals(ignoreUrl)) {
      return;
    }
    Set<String> versions = used.computeIfAbsent(kind, k -> new HashMap<>()).computeIfAbsent(url, k -> new HashSet<>());
    if (!Utilities.noString(version)) {
      versions.add(version);
    }
  }

  private void addComparableParameter(Map<String, Set<String>> params, Set<String> systems, String name, String value) {
    if (name == null || value == null) {
      return;
    }
    if (VERSION_EXPANSION_PARAMETERS.contains(name) && value.contains("|") && !systems.contains(value.substring(0, value.indexOf("|")))) {
      return;
    }
    if (!expansionParameterAffectsMembership(name) || PAGING_EXPANSION_PARAMETERS.contains(name) || isExpansionResultParameter(name)) {
      return;
    }
    if (FALSE_DEFAULT_EXPANSION_PARAMETERS.contains(name) && "false".equals(value)) {
      return;
    }
    params.computeIfAbsent(name, k -> new TreeSet<>()).add(value);
  }

  private String describeParameters(Map<String, Set<String>> params) {
    if (params.isEmpty()) {
      return "(none)";
    }
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (String n : params.keySet()) {
      for (String v : params.get(n)) {
        b.append(n+"="+v);
      }
    }
    return b.toString();
  }

  private String showCodeList(Set<String> set) {
    if (set.isEmpty()) {
      return "";
    } else if (set.size() == 1) {
      return extractCode(set.iterator().next());
    } else {
      boolean more = false;
      List<String> codes = new ArrayList<>();
      int c = 0;
      for (String s : Utilities.sorted(set)) {
        codes.add(extractCode(s));
        c++;
        if (c == 5) {
          more = true;
          break;
        }
      }
      return CommaSeparatedStringBuilder.join(", ", codes)+(more ? ",..." : "");
    }
  }

  private String extractCode(String s) {
    return s.substring(s.indexOf("#")+1);
  }

  private Element getPropertyDefinition(Element expansion, String p) {
    for (Element defn : expansion.getChildrenByName("property")) {
      String code = defn.getNamedChildValue("code");
      if (code != null && code.equals(p)) {
        return defn;
      }
    }
    return null;
  }

  private List<Element> filterParameters(List<Element> parameters) {
    List<Element> result = new ArrayList<>();
    for (Element parameter : parameters) {
      String name = parameter.getNamedChildValue("name");
      if (name == null || !name.startsWith("used-")) {
        result.add(parameter);
      }
    }
    return result;
  }

  private Set<String> findVersionMatches(String system, Set<String> systems) {
    Set<String> result = new HashSet<>();
    for (String s : systems) {
      if (s.startsWith(system+"|")) {
        result.add(s);
      }
    }
    return result;
  }

  private Set<String> scanForUsedCodeSystems(List<Element> parameters) {
    Set<String> result = new HashSet<>();
    for (Element parameter : parameters) {
      String name = parameter.getNamedChildValue("name");
      if (name != null && name.equals("used-codesystem")) {
        String value = parameter.getNamedChildValue("value");
        if (value != null) {
          result.add(value);
        }
      }
    }
    return result;
  }

  private boolean validateValueSetExpansionContains(ValidationContext valContext, List<ValidationMessage> errors, Element contains, NodeStack stack,
                                                    Set<String> versionedSystems, Set<String> unversionedSystems, Map<String, Set<String>> properties, Set<String> keys, AtomicInteger count,
                                                    List<VSCodingValidationRequest> displayChecks) {
    boolean ok = true;
    count.getAndAdd(1);
    String system = contains.getNamedChildValue("system");
    String version = contains.getNamedChildValue("version");
    String code = contains.getNamedChildValue("code");
    if (system != null) {
      if (version == null) {
        unversionedSystems.add(system);
      } else {
        versionedSystems.add(system+"|"+version);
      }
      if (code != null) {
        keys.add(system+"#"+code);
        addExpansionDisplayChecks(contains, stack, system, version, code, displayChecks);
      }
    }

    List<Element> propertyList = contains.getChildrenByName("property");
    int cc = 0;
    for (Element property : propertyList) {
      ok = validateValueSetExpansionContainsProperty(valContext, errors, property, stack.push(property, cc, null, null), properties) && ok;
      cc++;
    }

    List<Element> containsList = contains.getChildrenByName("contains");
    cc = 0;
    for (Element containsChild : containsList) {
      ok = validateValueSetExpansionContains(valContext, errors, containsChild, stack.push(containsChild, cc, null, null),
        versionedSystems, unversionedSystems, properties, keys, count, displayChecks) && ok;
      cc++;
    }
    return ok;
  }

  /**
   * The display in an expansion has to be a valid display for the code, unless there's a designation giving the
   * code system's display (where the value set gives its own display); then that designation has to be right
   */
  private void addExpansionDisplayChecks(Element contains, NodeStack stack, String system, String version, String code, List<VSCodingValidationRequest> displayChecks) {
    String display = contains.getNamedChildValue("display");
    Element acceptable = findAcceptableDesignation(contains);
    String checkDisplay = acceptable == null ? display : acceptable.getNamedChildValue("value");
    if (Utilities.noString(checkDisplay)) {
      return;
    }
    VSCodingValidationRequest req = new VSCodingValidationRequest(stack, new Coding(system, code, checkDisplay).setVersion(version));
    req.display = display;
    req.acceptable = acceptable;
    req.acceptableStack = acceptable == null ? null : stack.push(acceptable, contains.getChildrenByName("designation").indexOf(acceptable), null, null);
    displayChecks.add(req);
    if (acceptable != null && !Utilities.noString(display) && !display.equals(checkDisplay)) {
      // is the display itself valid? then the designation isn't needed
      VSCodingValidationRequest dreq = new VSCodingValidationRequest(stack, new Coding(system, code, display).setVersion(version));
      dreq.display = display;
      dreq.acceptable = acceptable;
      dreq.displayOnly = true;
      displayChecks.add(dreq);
    }
  }

  /**
   * Checks the displays in the expansion (addExpansionDisplayChecks), with the value set's supplements: they can
   * give the displays. Says so when they couldn't be checked, or not all of them
   *
   * @return false if a display is wrong
   */
  private boolean checkExpansionDisplays(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, List<VSCodingValidationRequest> displayChecks, ValueSet vs, String language) {
    if (frame.getSettings().isNoTerminologyChecks() || displayChecks.isEmpty() || context.isNoTerminologyServer()) {
      return true;
    }
    boolean ok = true;
    List<VSCodingValidationRequest> checks = displayChecks;
    if (displayChecks.size() > MAX_DISPLAY_CHECKS) {
      int cut = MAX_DISPLAY_CHECKS;
      while (cut < displayChecks.size() && displayChecks.get(cut).displayOnly) {
        cut++; // it goes with the check before it
      }
      checks = displayChecks.subList(0, cut);
      warning(frame, errors, "2026-12-13", IssueType.INFORMATIONAL, stack, cut == displayChecks.size(), I18nConstants.VALUESET_EXPANSION_DISPLAYS_PARTLY_CHECKED,
        countDisplays(checks), countDisplays(displayChecks));
    }
    // the displays are checked in the language the expansion says they are in, if it says
    ValidationOptions options = txOptions(frame, stack, vs, language);
    try {
      for (int i = 0; i < checks.size(); i += VALIDATION_BATCH_SIZE) {
        List<CodingValidationRequest> batch = new ArrayList<>(checks.subList(i, Math.min(i + VALIDATION_BATCH_SIZE, checks.size())));
        context.validateCodeBatch(options, batch, null);
        if (anyNotChecked(batch)) {
          break; // no service, or the request failed: the rest aren't sent, and are passed over below
        }
      }
    } catch (Exception e) {
      // no terminology service, or it failed: the displays can't be checked
      warning(frame, errors, "2026-12-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_EXPANSION_DISPLAYS_NOT_CHECKED, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
      return true;
    }
    for (VSCodingValidationRequest cv : checks) {
      if (isNotChecked(cv.getResult())) {
        // no terminology service, or the request failed: those displays can't be checked, and are passed over below
        warning(frame, errors, "2026-12-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.VALUESET_EXPANSION_DISPLAYS_NOT_CHECKED, cv.getResult().getMessage());
        break;
      }
    }
    for (VSCodingValidationRequest cv : checks) {
      ValidationResult vr = cv.getResult();
      if (vr == null) {
        continue;
      }
      boolean badDisplay = hasInvalidDisplay(vr);
      if (!badDisplay && !vr.isOk()) {
        continue; // not a display problem (unknown code or code system): reported elsewhere, if at all
      }
      String system = cv.getCoding().getSystem();
      String code = cv.getCoding().getCode();
      if (cv.displayOnly) {
        hint(frame, errors, "2026-12-11", IssueType.INFORMATIONAL, cv.getStack(), badDisplay, I18nConstants.VALUESET_CONCEPT_ACCEPTABLE_DISPLAY_NOT_NEEDED, cv.display, system, code);
      } else if (cv.acceptable != null) {
        ok = rule(frame, errors, "2026-12-11", IssueType.BUSINESSRULE, cv.acceptableStack, !badDisplay, I18nConstants.VALUESET_CONCEPT_ACCEPTABLE_DISPLAY_INVALID,
          cv.getCoding().getDisplay(), system, code, invalidDisplayMessage(vr)) && ok;
        if (!badDisplay && cv.getCoding().getDisplay().equals(cv.display)) {
          hint(frame, errors, "2026-12-11", IssueType.INFORMATIONAL, cv.getStack(), false, I18nConstants.VALUESET_CONCEPT_ACCEPTABLE_DISPLAY_NOT_NEEDED, cv.display, system, code);
        }
      } else {
        ok = rule(frame, errors, "2026-12-11", IssueType.BUSINESSRULE, cv.getStack(), !badDisplay, I18nConstants.VALUESET_EXPANSION_DISPLAY_INVALID,
          cv.display, system, code, invalidDisplayMessage(vr)) && ok;
      }
    }
    return ok;
  }

  /**
   * the language the displays in an expansion are in, if the expansion says: its displayLanguage parameter (the
   * language that was asked for when it was made). null if it doesn't say
   */
  private String expansionDisplayLanguage(List<Element> parameters) {
    for (Element p : parameters) {
      if ("displayLanguage".equals(p.getNamedChildValue("name"))) {
        String lang = p.getNamedChildValue("value");
        if (!Utilities.noString(lang)) {
          return lang;
        }
      }
    }
    return null;
  }

  /** how many displays the checks are for (a display can have a second check, of the display itself) */
  private int countDisplays(List<VSCodingValidationRequest> checks) {
    int count = 0;
    for (VSCodingValidationRequest cv : checks) {
      if (!cv.displayOnly) {
        count++;
      }
    }
    return count;
  }

  private boolean validateValueSetExpansionContainsProperty(ValidationContext valContext, List<ValidationMessage> errors, Element property, NodeStack stack, Map<String, Set<String>> properties) {
    boolean ok = true;
    checkPropertyDetails(property, properties);
    List<Element> subPropertyList = property.getChildrenByName("subProperty");
    int cc = 0;
    for (Element subProperty : subPropertyList) {
      ok = validateValueSetExpansionContainsPropertySubProperty(valContext, errors, subProperty, stack.push(subProperty, cc, null, null), properties) && ok;
      cc++;
    }
    return ok;
  }

  private boolean validateValueSetExpansionContainsPropertySubProperty(ValidationContext valContext, List<ValidationMessage> errors, Element subProperty, NodeStack push, Map<String, Set<String>> properties) {
    checkPropertyDetails(subProperty, properties);
    return true;
  }

  private void checkPropertyDetails(Element property, Map<String, Set<String>> properties) {
    String subPropertyName = property.getNamedChildValue("code");
    if (subPropertyName != null) {
      Set<String> propTypes = properties.get(subPropertyName);
      if (propTypes == null) {
        propTypes = new HashSet<>();
        properties.put(subPropertyName, propTypes);
      }
      Element subPropertyValue = property.getNamedChild("value");
      if (subPropertyValue != null) {
        propTypes.add(subPropertyValue.fhirType());
      }
    }
  }
}
