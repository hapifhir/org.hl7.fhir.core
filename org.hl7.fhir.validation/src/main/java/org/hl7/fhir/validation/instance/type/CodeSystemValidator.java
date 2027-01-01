package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.CodeSystem.ConceptPropertyComponent;
import org.hl7.fhir.model.core.CodeSystem.PropertyComponent;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.standalone.context.CanonicalResourceManager;
import org.hl7.fhir.utilities.CanonicalPair;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.util.*;

public class CodeSystemValidator extends BaseValidator {

  public enum KnownProperty {
    Status, Inactive, EffectiveDate, DeprecationDate, RetirementDate, NotSelectable, Parent, Child, PartOf, Synonym, Comment, ItemWeight, AlternateCode, Deprecated;

    String getType() {
      switch (this) {
      case AlternateCode: return "code";
      case Child: return "code";
      case Comment: return "string";
      case Deprecated: return "dateTime";
      case DeprecationDate: return "dateTime";
      case EffectiveDate: return "dateTime";
      case Inactive: return "boolean";
      case ItemWeight: return "decimal";
      case NotSelectable: return "boolean";
      case Parent: return "code";
      case PartOf: return "code";
      case RetirementDate: return "dateTime";
      case Status: return "code";
      case Synonym: return "code";
      default: return null;      
      }
    }

    String getCode() {
      return Utilities.uncapitalize(this.toString());
    }

    String getUri() {
      return "http://hl7.org/fhir/concept-properties#"+ getCode();
    }

  }

  public enum CodeValidationRule {
    NO_VALIDATION, INTERNAL_CODE, INTERNAL_CODE_WARNING, VS_ERROR, VS_WARNING
  }
  
  public class PropertyDef {
    private String uri;
    private String code;
    private String type;
    
    private CodeValidationRule rule;
    private ValueSet valueset;
    
    protected PropertyDef(String uri, String code, String type) {
      super();
      this.uri = uri;
      this.code = code;
      this.type = type;
    }
    
    public void setCodeValidationRules(CodeValidationRule rule, ValueSet valueset) {
      this.rule = rule;
      this.valueset = valueset;
    }

    public String getUri() {
      return uri;
    }
    public String getCode() {
      return code;
    }
    public String getType() {
      return type;
    }
    public ValueSet getValueset() {
      return valueset;
    }

    public CodeValidationRule getRule() {
      return rule;
    }

  }

  private static final String VS_PROP_STATUS = null;
  private static final int VALIDATION_BATCH_SIZE = 300;

  /**
   * A code from a supplement, paired with the location of the concept it came from, so that a batched
   * result can still be reported against the concept that produced it.
   */
  public class CSCodingValidationRequest extends CodingValidationRequest {

    private final NodeStack stack;

    public CSCodingValidationRequest(NodeStack stack, Coding code) {
      super(code);
      this.stack = stack;
    }

    public NodeStack getStack() {
      return stack;
    }

  }

  private Set<String> propertyCodes = new HashSet<String>();
  private boolean noDisplayWarningDone;
  private boolean noDefinitionWarningDone;

  public CodeSystemValidator(BaseValidator parent) {
    super(parent);
  }

  public boolean validateCodeSystem(ValidationContext valContext, List<ValidationMessage> errors, Element cs, NodeStack stack, ValidationOptions options) {
    boolean ok = true;
    String url = cs.getNamedChildValue("url", false);
    String content = cs.getNamedChildValue("content", false);
    String caseSensitive = cs.getNamedChildValue("caseSensitive", false);
    String hierarchyMeaning = cs.getNamedChildValue("hierarchyMeaning", false);
    String supp = cs.getNamedChildValue("supplements", false);
    int count = countConcepts(cs); 
    CodeSystem csB = null;
    
    metaChecks(errors, cs, stack, url, content, caseSensitive, hierarchyMeaning, !Utilities.noString(supp), count, supp, valContext);

    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.CODESYSTEM_VALUESET_CHECKS, stack.getLiteralPath(), cs, null) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {
      String vsu = cs.getNamedChildValue("valueSet", false);
      if (!Utilities.noString(vsu)) {
        if ("supplement".equals(content)) {
          csB = context.fetchCodeSystem(supp, ElementModelUtilities.getVersionResolutionRules(cs.getNamedChild("supplements")));
          if (csB != null) {
            if (csB.hasValueSet()) {
              warning(valContext.getFrame(), errors, "2024-03-06", IssueType.BUSINESSRULE, stack.getLiteralPath(), vsu.equals(csB.getValueSet()), I18nConstants.CODESYSTEM_CS_NO_VS_SUPPLEMENT2, csB.getValueSet());            
            } else {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_NO_VS_SUPPLEMENT1);
            }
          } else {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), "complete".equals(content), I18nConstants.CODESYSTEM_CS_NO_VS_NOTCOMPLETE);
          }        
        } else { 
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), "complete".equals(content), I18nConstants.CODESYSTEM_CS_NO_VS_NOTCOMPLETE);
        }
        ValueSet vs;
        try {
          vs = context.fetchResourceWithException(ValueSet.class, vsu, ElementModelUtilities.getVersionResolutionRules(cs.getNamedChild("valueSet")));
        } catch (FHIRException e) {
          vs = null;
        }
        if (vs != null) {
          if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs.hasCompose(), I18nConstants.CODESYSTEM_CS_VS_INVALID, url, vsu)) { 
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs.getCompose().getIncludeList().size() == 1, I18nConstants.CODESYSTEM_CS_VS_INVALID, url, vsu)) {
              if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs.getCompose().getIncludeList().get(0).getSystem().equals(url), I18nConstants.CODESYSTEM_CS_VS_WRONGSYSTEM, url, vsu, vs.getCompose().getIncludeList().get(0).getSystem())) {
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !vs.getCompose().getIncludeList().get(0).hasValueSet()
                    && !vs.getCompose().getIncludeList().get(0).hasConcept() && !vs.getCompose().getIncludeList().get(0).hasFilter(), I18nConstants.CODESYSTEM_CS_VS_INCLUDEDETAILS, url, vsu) && ok;
                if (vs.hasExpansion()) {
                  ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs.getExpansion().getContainsList().size() == count, I18nConstants.CODESYSTEM_CS_VS_EXP_MISMATCH, url, vsu, count, vs.getExpansion().getContainsList().size()) && ok;
                }
              } else {
                ok = false;
              }
            } else {
              ok = false;
            }
          } else {
            ok = false;
          }
        }
      } // todo... try getting the value set the other way...
    }
    
    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.CODESYSTEM_SUPPLEMENT_CHECKS, stack.getLiteralPath(), cs, null) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {

      CodeSystem csSupp = null;
      if ("supplement".equals(content) || supp != null) {      
        checkSupplementLanguages(valContext.getFrame(), errors, cs, stack);
        if (rule(valContext.getFrame(), errors, "2024-03-06", IssueType.BUSINESSRULE, stack.getLiteralPath(), !Utilities.noString(supp), I18nConstants.CODESYSTEM_CS_SUPP_NO_SUPP)) {
          if (context.getTxSupportInfo(supp, null).isSupported()) {
            csSupp = context.fetchCodeSystem(supp, ElementModelUtilities.getVersionResolutionRules(cs.getNamedChild("supplements")));
            if (csSupp != null) {
              if (csSupp.getHierarchyMeaning() != null && cs.getNamedChildValue("hierarchyMeaning") != null) {
                String hm = cs.getNamedChildValue("hierarchyMeaning");
                ok = rule(valContext.getFrame(), errors, "2024-03-06", IssueType.BUSINESSRULE, stack.getLiteralPath(), hm.equals(csSupp.getHierarchyMeaning().toCode()), I18nConstants.CODESYSTEM_CS_SUPP_HIERARCHY_MEANING, hm, csSupp.getHierarchyMeaning().toCode()) && ok;
              }


            }
            // all the concepts, the nested ones too: a code nested in another concept in a supplement must be in the
            // code system just as much as one at the top level
            List<Element> concepts = new ArrayList<>();
            List<NodeStack> conceptStacks = new ArrayList<>();
            listSupplementConcepts(cs, stack, concepts, conceptStacks);
            int codeLimit = valContext.getFrame().getSettings().getCodeSystemValidationSizeLimit();
            boolean checkSupplementConcepts = codeLimit == 0 || concepts.size() <= codeLimit;
            if (!checkSupplementConcepts) {
              hint(valContext.getFrame(), errors, "2026-08-11", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_TOO_MANY_CODES, concepts.size(), codeLimit);
            }
            // when the supplement has the url of the code system (reported on the url, see metaChecks), nothing can be
            // validated against the code system once the supplement is loaded: say it once, not for every concept
            checkSupplementConcepts = checkSupplementConcepts && !CanonicalResourceManager.isSupplementWithCodeSystemUrl(cs.getNamedChildValue("url", false), supp);
            CanonicalPair suppCanonical = new CanonicalPair(supp);
            // an extension-codes supplement defines codes in the code spaces the code system reserves for
            // users (codesystem-reservedCodeSpace): those codes aren't in the code system, so they aren't checked
            // against it. A code outside them is treated as one the code system defines (as a language
            // pack would give it a display), with a warning that it's outside the scope of the supplement.
            // The reserved code spaces can only be known when the code system is available here
            boolean extensionCodes = "extension-codes".equals(cs.getExtensionString(ExtensionDefinitions.EXT_SUPPL_TYPE)) && csSupp != null;
            // no hierarchy (subsumption) is ever defined in a reserved code space, so a supplement can't nest codes
            // from one, at any level
            if (csSupp != null && !CodeSystemUtilities.getReservedCodeSpaces(csSupp).isEmpty()) {
              checkReservedCodeHierarchy(valContext.getFrame(), errors, cs, stack, csSupp, supp, false);
            }
            List<CSCodingValidationRequest> batch = new ArrayList<>();
            boolean systemOk = true;
            boolean first = true;
            try {
              for (int ce = 0; ce < concepts.size(); ce++) {
                Element concept = concepts.get(ce);
                NodeStack nstack = conceptStacks.get(ce);
                if (ce == 0) {
                  rule(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, nstack,  !"not-present".equals(content), I18nConstants.CODESYSTEM_CS_COUNT_NO_CONTENT_ALLOWED);
                }
                String ecode = concept.getChildValue("code");
                if (extensionCodes && !Utilities.noString(ecode)) {
                  if (CodeSystemUtilities.isInReservedCodeSpace(csSupp, ecode)) {
                    continue;
                  }
                  warning(valContext.getFrame(), errors, "2026-10-31", IssueType.BUSINESSRULE, nstack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_EXT_CODE_NOT_RESERVED, supp, ecode);
                }
                if (checkSupplementConcepts) {
                  // the first concept is validated on its own, to find out whether the base code system can be
                  // validated at all. If it can, the rest go to the server in batches
                  if (first) {
                    ValidationResult res = validateSupplementConcept(valContext.getFrame(), errors, concept, nstack, supp, options);
                    if (res != null) {
                      first = false;
                      systemOk = res.getErrorClass() != TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
                      ok = (!systemOk || res.isOk()) && ok;
                    }
                  } else if (systemOk) {
                    String code = concept.getChildValue("code");
                    if (!Utilities.noString(code) && !valContext.getFrame().getSettings().isNoTerminologyChecks()) {
                      batch.add(new CSCodingValidationRequest(nstack, new Coding(suppCanonical.getUrl(), suppCanonical.getVersion(), code, null)));
                      if (batch.size() > VALIDATION_BATCH_SIZE) {
                        ok = executeSupplementBatch(valContext.getFrame(), errors, batch, supp, options) && ok;
                        batch.clear();
                      }
                    }
                  }
                }
              }
              ok = executeSupplementBatch(valContext.getFrame(), errors, batch, supp, options) && ok;
            } catch (Exception e) {
              ok = false;
              NodeStack es = batch.isEmpty() ? stack : batch.get(0).getStack();
              rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, es.getLiteralPath(), false, e.getMessage());
            }
          } else {
            if (cs.hasChildren("concept")) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_CANT_CHECK, supp);
            }
          }
        } else {
          ok = false;
        }
      }
    }

    if (!stack.isContained()) {
      ok = checkShareableCodeSystem(valContext.getFrame(), errors, cs, stack) && ok;
    } else {
      // we approve of contained code systems in two circumstances:
      //   * inside a questionnaire for a code system only used by that questionnaire
      //   * inside a supplement, for creating properties in the supplement// otherwise, we put a hint on it that this is probably a bad idea 
      boolean isInQ = valContext.getRootResource() != null && valContext.getRootResource().fhirType().equals("Questionnaire");
      boolean isSuppProp = valContext.getRootResource() != null && valContext.getRootResource().fhirType().equals("CodeSystem"); // todo add more checks
      hint(valContext.getFrame(), errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), isInQ || isSuppProp, I18nConstants.CODESYSTEM_NOT_CONTAINED);      
    }

    Map<String, PropertyDef> properties = null;
    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.CODESYSTEM_PROPERTY_CHECKS, stack.getLiteralPath(), cs, null) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {
      properties = new HashMap<>();
      List<Element> propertyElements = cs.getChildrenByName("property");
      int i = 0;
      for (Element propertyElement : propertyElements) {
        ok = checkPropertyDefinition(valContext.getFrame(), errors, cs,  stack.push(propertyElement, i, null, null), "true".equals(caseSensitive), hierarchyMeaning, csB, propertyElement, properties) && ok;
        i++;
      }
    }

    Set<String> codes = new HashSet<>();
    // unless the code system says that it is case sensitive (if it doesn't say, that isn't known, and it can't be
    // relied on): its codes in lower case, with the code as defined
    Map<String, String> codesIgnoringCase = !"true".equals(caseSensitive) ? new HashMap<>() : null;

    List<Element> concepts = cs.getChildrenByName("concept");
    int i = 0;
    for (Element concept : concepts) {
      ok = checkConcept(errors, cs,  stack.push(concept, i, null, null), "true".equals(caseSensitive), hierarchyMeaning, csB, concept, codes, codesIgnoringCase, valContext) && ok;
      i++;
    }    
    if (properties != null) {
      i = 0;
      for (Element concept : concepts) {
        ok = checkConceptProps(valContext.getFrame(), errors, cs,  stack.push(concept, i, null, null), "true".equals(caseSensitive), hierarchyMeaning, csB, concept, codes, properties, supp) && ok;
        i++;
      }
      checkAlternateCodes(valContext.getFrame(), errors, cs, stack, concepts, properties, codes);
    }
    return ok;
  }

  private static final String ALTERNATE_CODE_URI = "http://hl7.org/fhir/concept-properties#alternateCode";

  /**
   * The alternateCode property names another code of the code system that stands for the same concept. Nothing else
   * follows from it (a terminology server takes no notice of it), so all there is to check is that the relationship
   * is stated properly: the other code is a code of this code system (which the check of the property value does,
   * as for a parent or a synonym), and it names this code as its alternateCode
   */
  private void checkAlternateCodes(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, List<Element> concepts, Map<String, PropertyDef> properties, Set<String> codes) {
    String propCode = "alternateCode";
    for (PropertyDef pd : properties.values()) {
      if (ALTERNATE_CODE_URI.equals(pd.uri)) {
        propCode = pd.code;
      }
    }
    Map<String, Set<String>> alternates = new HashMap<>();
    collectAlternateCodes(concepts, propCode, alternates);
    if (alternates.isEmpty()) {
      return;
    }
    reportAlternateCodes(frame, errors, stack, concepts, propCode, alternates, codes);
  }

  private void collectAlternateCodes(List<Element> concepts, String propCode, Map<String, Set<String>> alternates) {
    for (Element concept : concepts) {
      String code = concept.getNamedChildValue("code");
      for (Element property : concept.getChildrenByName("property")) {
        Element value = property.getNamedChild("value");
        if (code != null && propCode.equals(property.getNamedChildValue("code")) && value != null && value.isPrimitive() && value.primitiveValue() != null) {
          alternates.computeIfAbsent(code, k -> new HashSet<>()).add(value.primitiveValue());
        }
      }
      collectAlternateCodes(concept.getChildrenByName("concept"), propCode, alternates);
    }
  }

  private void reportAlternateCodes(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, List<Element> concepts, String propCode, Map<String, Set<String>> alternates, Set<String> codes) {
    int i = 0;
    for (Element concept : concepts) {
      NodeStack cstack = stack.push(concept, i, null, null);
      String code = concept.getNamedChildValue("code");
      int j = 0;
      for (Element property : concept.getChildrenByName("property")) {
        Element value = property.getNamedChild("value");
        if (code != null && propCode.equals(property.getNamedChildValue("code")) && value != null && value.isPrimitive() && value.primitiveValue() != null) {
          String alt = value.primitiveValue();
          NodeStack pstack = cstack.push(property, j, null, null);
          if (codes.contains(alt)) {
            warning(frame, errors, "2026-12-31", IssueType.BUSINESSRULE, property.line(), property.col(), pstack.getLiteralPath(), alternates.containsKey(alt) && alternates.get(alt).contains(code), I18nConstants.CODESYSTEM_ALTERNATE_CODE_NOT_REFLEXIVE, alt, code);
          }
        }
        j++;
      }
      reportAlternateCodes(frame, errors, cstack, concept.getChildrenByName("concept"), propCode, alternates, codes);
      i++;
    }
  }


  /**
   * the value set stated for the property by the codesystem-property-valueset extension, or null if there's no such
   * extension, or it has no value
   */
  private String propertyValueSet(Element property) {
    org.hl7.fhir.model.Base v = property.getExtensionValue("http://hl7.org/fhir/StructureDefinition/codesystem-property-valueset", "http://hl7.org/fhir/6.0/StructureDefinition/extension-CodeSystem.property.valueSet");
    return v == null ? null : v.primitiveValue();
  }

  private boolean checkPropertyDefinition(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, boolean equals, String hierarchyMeaning, CodeSystem csB, Element property, Map<String, PropertyDef> properties) {
    boolean ok = true;
    String uri = property.getNamedChildValue("uri");
    String code = property.getNamedChildValue("code");
    String type = property.getNamedChildValue("type");
    PropertyDef pd = new PropertyDef(uri, code, type);
    KnownProperty ukp = null;
    KnownProperty ckp = null;
    boolean foundPropDefn = false;
    CodeValidationRule ruleFromUri = CodeValidationRule.INTERNAL_CODE_WARNING;
    String valuesetFromUri = null;
    

    if (uri != null) {
      if (rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), Utilities.isAbsoluteUrl(uri), I18nConstants.CODESYSTEM_PROPERTY_ABSOLUTE_URI, uri)) {
        if (rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), !properties.containsKey(uri), I18nConstants.CODESYSTEM_PROPERTY_DUPLICATE_URI, uri)) {         
          properties.put(uri, pd);
          if (uri.contains("#")) {
            String base = uri.substring(0, uri.indexOf("#"));
            String pcode = uri.substring(uri.indexOf("#")+1);
            CodeSystem pcs = context.findTxResource(CodeSystem.class, base, VersionResolutionRules.defaultRule());
            if (pcs == null) {
              warning(frame, errors, "2025-01-09", IssueType.NOTFOUND, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_URI_UNKNOWN_BASE, base, code);
            } else {
              PropertyComponent cp = CodeSystemUtilities.getPropertyByUri(pcs, uri);
              if (cp != null) {
                foundPropDefn = true;
                if ("code".equals(type)) {
                  if (cp.hasExtension("http://hl7.org/fhir/StructureDefinition/codesystem-property-valueset", "http://hl7.org/fhir/6.0/StructureDefinition/extension-CodeSystem.property.valueSet")) {
                    ruleFromUri = CodeValidationRule.VS_ERROR;
                    org.hl7.fhir.model.Base vsFromUri = cp.getExtensionValue("http://hl7.org/fhir/StructureDefinition/codesystem-property-valueset", "http://hl7.org/fhir/6.0/StructureDefinition/extension-CodeSystem.property.valueSet");
                    valuesetFromUri = vsFromUri == null ? null : vsFromUri.primitiveValue();
                  } else {
                    ruleFromUri = CodeValidationRule.INTERNAL_CODE_WARNING;                    
                  }
                }
              } else {
                ConceptDefinitionComponent cc = CodeSystemUtilities.findCode(pcs.getConceptList(), pcode);   
                if (warning(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), cc != null || isOfficialRef(uri), I18nConstants.CODESYSTEM_PROPERTY_URI_INVALID, pcode, base, pcs.present(), uri, code)) {
                  if (cc != null) {
                    foundPropDefn = true;
                    if ("code".equals(type)) {
                      ConceptPropertyComponent ccp = CodeSystemUtilities.getProperty(cc, "binding");
                      if (ccp != null && ccp.hasValue() && ccp.getValue().hasPrimitiveValue()) {
                        ruleFromUri = CodeValidationRule.VS_ERROR;
                        valuesetFromUri = ccp.getValue().primitiveValue();
                      } else {
                        ruleFromUri = CodeValidationRule.INTERNAL_CODE_WARNING;                    
                      }
                    }
                  } else {
                    switch (uri) {
                    case "http://hl7.org/fhir/concept-properties#status":
                    case "http://hl7.org/fhir/concept-properties#retirementDate":
                    case "http://hl7.org/fhir/concept-properties#deprecationDate":
                    case "http://hl7.org/fhir/concept-properties#parent":
                    case "http://hl7.org/fhir/concept-properties#child":
                    case "http://hl7.org/fhir/concept-properties#notSelectable":
                    default:
                      // do nothing for now
                    }
                  }
                } else {
                  if ("code".equals(type)) {
                    ruleFromUri = CodeValidationRule.INTERNAL_CODE_WARNING;
                  }
                }
              }
            }
          } else {
            if ("code".equals(type)) {
              warning(frame, errors, "2025-01-09", IssueType.NOTFOUND, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_URI_UNKNOWN_TYPE, uri);
            } else {
              hint(frame, errors, "2025-01-09", IssueType.NOTFOUND, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_URI_UNKNOWN, uri);              
            }
          }
        } else {
          ok = false;
        }
        if (uri.contains("://hl7.org/fhir")) {
          switch (uri) {
          case "http://hl7.org/fhir/concept-properties#status" :
            ukp = KnownProperty.Status;
            break;
          case "http://hl7.org/fhir/concept-properties#inactive" :
            ukp = KnownProperty.Inactive;
            break;
          case "http://hl7.org/fhir/concept-properties#effectiveDate" :
            ukp = KnownProperty.EffectiveDate;
            break;
          case "http://hl7.org/fhir/concept-properties#deprecationDate" :
            ukp = KnownProperty.DeprecationDate;
            break;
          case "http://hl7.org/fhir/concept-properties#deprecated" :
            // defined in the code system of concept properties (the date a concept was deprecated), but itself
            // deprecated there in favour of deprecationDate. That is so from R5 on: before that it's the only one
            ukp = KnownProperty.Deprecated;
            if (VersionUtilities.isR5Plus(context.getFHIRVersion())) {
              warning(frame, errors, "2026-12-31", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_DEPRECATED_PROPERTY, uri,
                  "http://hl7.org/fhir/concept-properties#deprecationDate", "http://hl7.org/fhir/concept-properties#status");
            }
            break;
          case "http://hl7.org/fhir/concept-properties#retirementDate" :
            ukp = KnownProperty.RetirementDate;
            break;
          case "http://hl7.org/fhir/concept-properties#notSelectable" :
            ukp = KnownProperty.NotSelectable;
            break;
          case "http://hl7.org/fhir/concept-properties#parent" :
            ukp = KnownProperty.Parent;
            break;
          case "http://hl7.org/fhir/concept-properties#child" :
            ukp = KnownProperty.Child;
            break;
          case "http://hl7.org/fhir/concept-properties#partOf" :
            ukp = KnownProperty.PartOf;
            break;
          case "http://hl7.org/fhir/concept-properties#synonym" :
            ukp = KnownProperty.Synonym;
            break;
          case "http://hl7.org/fhir/concept-properties#comment" :
            ukp = KnownProperty.Comment;
            break;
          case ALTERNATE_CODE_URI :
            ukp = KnownProperty.AlternateCode;
            break;
          case "http://hl7.org/fhir/concept-properties#itemWeight" :
            ukp = KnownProperty.ItemWeight;
            break;
          default:
            ok = rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), isBaseSpec(cs.getNamedChildValue("url")) || isSelfRef(cs.getNamedChildValue("url"), uri), I18nConstants.CODESYSTEM_PROPERTY_BAD_HL7_URI, uri);
          }
        }
      } else {
        ok = false;
      }
    }    
    if (code != null) {
      boolean pcok = properties.containsKey(code);
      if (rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), !pcok, I18nConstants.CODESYSTEM_PROPERTY_DUPLICATE_CODE, code)) {         
        properties.put(code, pd);
      } else {
        ok = false;
      }
      switch (code) {
      case "status" :
        ckp = KnownProperty.Status;
        break;
      case "inactive" :
        ckp = KnownProperty.Inactive;
        break;
      case "effectiveDate" :
        ckp = KnownProperty.EffectiveDate;
        break;
      case "deprecationDate" :
        ckp = KnownProperty.DeprecationDate;
        break;
      case "deprecated" :
        ckp = KnownProperty.Deprecated;
        break;
      case "retirementDate" :
        ckp = KnownProperty.RetirementDate;
        break;
      case "notSelectable" :
        ckp = KnownProperty.NotSelectable;
        break;
      case "parent" :
        ckp = KnownProperty.Parent;
        break;
      case "child" :
        ckp = KnownProperty.Child;
        break;
      case "partOf" :
        ckp = KnownProperty.PartOf;
        break;
      case "synonym" :
        ckp = KnownProperty.Synonym;
        break;
      case "comment" :
        ckp = KnownProperty.Comment;
        break;
      case "alternateCode" :
        ckp = KnownProperty.AlternateCode;
        break;
      case "itemWeight" :
        ckp = KnownProperty.ItemWeight;
        break;
      default:
        // no rules around codes... 
      }
    }
    if (ukp != null) {
      ok = rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), ckp == null || ckp == ukp, I18nConstants.CODESYSTEM_PROPERTY_URI_CODE_MISMATCH, uri, ukp.getCode(), code) && ok;
      if (type != null) {
        ok = rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), type.equals(ukp.getType()), I18nConstants.CODESYSTEM_PROPERTY_URI_TYPE_MISMATCH, uri, ukp.getType(),type) && ok;
      }
      switch (ukp) {
      case Child:
      case Parent:
      case PartOf:
      case Synonym:
      case AlternateCode:
        // only a complete code system has all its codes: in a fragment (or an example), a code that isn't there may
        // be a code of the code system all the same, so that is a warning
        pd.setCodeValidationRules("complete".equals(cs.getNamedChildValue("content")) ? CodeValidationRule.INTERNAL_CODE : CodeValidationRule.INTERNAL_CODE_WARNING, null);
        break;
      case Status:
        pd.setCodeValidationRules(CodeValidationRule.VS_WARNING, findVS(frame, errors, cs, stack, VS_PROP_STATUS, I18nConstants.CODESYSTEM_PROPERTY_VALUESET_NOT_FOUND));
        break;
      default:
        break;
      }
    } else if ("code".equals(pd.getType())) { 
      if (propertyValueSet(property) != null) {
        pd.setCodeValidationRules(CodeValidationRule.VS_ERROR, findVS(frame, errors, cs, stack, 
            propertyValueSet(property), 
            I18nConstants.CODESYSTEM_PROPERTY_VALUESET_NOT_FOUND));
      } else if (foundPropDefn && valuesetFromUri != null) {
        pd.setCodeValidationRules(ruleFromUri, findVS(frame, errors, cs, stack, valuesetFromUri, I18nConstants.CODESYSTEM_PROPERTY_VALUESET_NOT_FOUND));
      } else if (VersionUtilities.isR6Plus(context.getFHIRVersion())) {
        hint(frame, errors, "2024-03-18", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), ukp != null && type.equals(ukp.getType()), I18nConstants.CODESYSTEM_PROPERTY_CODE_WARNING);
      } else {
        pd.setCodeValidationRules(ruleFromUri, null);
        hint(frame, errors, "2025-01-09", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_CODE_DEFAULT_WARNING, "code"); 
      }
    } else if ("Coding".equals(pd.getType()) && propertyValueSet(property) != null) {
      pd.setCodeValidationRules(CodeValidationRule.VS_ERROR, findVS(frame, errors, cs, stack, propertyValueSet(property), I18nConstants.CODESYSTEM_PROPERTY_VALUESET_NOT_FOUND));
    }
  
    if (uri == null) {
      if (ckp == null) {
        hint(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_UNKNOWN_CODE, code);
      } else {
        warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_PROPERTY_KNOWN_CODE_SUGGESTIVE, code, ckp.getUri());
        if (type != null) {
          warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), type.equals(ckp.getType()), I18nConstants.CODESYSTEM_PROPERTY_CODE_TYPE_MISMATCH, code, ckp.getType(), type);
        }
      }
    }
    return ok;
  }

  private boolean isOfficialRef(String uri) {
    if (VersionUtilities.isR5Plus(context.getFHIRVersion())) {
      return false;
    } else {
      return Utilities.existsInList(uri,
        // this list is from R6
        "http://hl7.org/fhir/concept-properties#status", // : code	A property that indicates the status of the concept. If the property is identified by this URL, then it SHALL use at least these status values (where appropriate):
        "http://hl7.org/fhir/concept-properties#inactive", //  : boolean	True if the concept is not considered active - e.g. not a valid concept any more. Property type is boolean, default value is false
        "http://hl7.org/fhir/concept-properties#effectiveDate", //  : date	The date at which the concept status was last changed
        "http://hl7.org/fhir/concept-properties#deprecationDate", //  : date	Date Concept was deprecated
        "http://hl7.org/fhir/concept-properties#retirementDate", // : date	Date Concept was retired
        "http://hl7.org/fhir/concept-properties#notSelectable", // : boolean	This concept is a grouping concept and not intended to be used in the normal use of the code system (though may be used for filters etc.). This is also known as 'Abstract'
        "http://hl7.org/fhir/concept-properties#parent", // : code	An immediate parent of the concept in the hierarchy
        "http://hl7.org/fhir/concept-properties#child", // : code	An immediate child of the concept in the hierarchy
        "http://hl7.org/fhir/concept-properties#partOf", // : code	The concept identified in this property (by its code) contains this concept as a component
        "http://hl7.org/fhir/concept-properties#synonym", // : code	This property contains an alternative code that may be used to identify this concept instead of the primary code (deprecated: use alternateCode, and see the discussion below)
        "http://hl7.org/fhir/concept-properties#alternateCode", // : code	This property contains the code for another representation of this concept, with the same real-world meaning, in this code system
        "http://hl7.org/fhir/concept-properties#comment", // : string	A string that provides additional detail pertinent to the use or understanding of the concept
        "http://hl7.org/fhir/concept-properties#itemWeight", // : decimal	A numeric value that allows the comparison (less than, greater than) or other numerical manipulation of a concept (e.g. Adding up components of a score). Scores are usually a whole number, but occasionally decimals are encountered in scores
        "http://hl7.org/fhir/concept-properties#order", // : decimal	A property that indicates the order of the concept amongst its siblings in the code system e.g. severity. The code system specific purpose of the ordering is defined elsewhere
        "http://hl7.org/fhir/concept-properties#definition" // : string	The definition of the concept. This corresponds to CodeSystem.concept.definition and is not used in the definition of CodeSystems but is used when clients request the definition property be included in an expansion
      );
    }
  }

  private ValueSet findVS(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, String url, String message) {
    if (url == null) {
      return null;
    } else {
      ValueSet vs = context.findTxResource(ValueSet.class, url, VersionResolutionRules.defaultRule());
      if (vs == null) {
        warning(frame, errors, "2025-01-09", IssueType.NOTFOUND, cs.line(), cs.col(), stack.getLiteralPath(), false, message, url);
      }
      return vs;
    }
  }

  private boolean isBaseSpec(String url) {
    return url.startsWith("http://hl7.org/fhir/") && !url.substring(20).contains("/");
  }

  private boolean isSelfRef(String url, String uri) {
    return (url != null) && uri.startsWith(url);
  }

  private boolean checkConcept(List<ValidationMessage> errors, Element cs, NodeStack stack, boolean caseSensitive, String hierarchyMeaning, CodeSystem csB, Element concept, Set<String> codes, Map<String, String> codesIgnoringCase, ValidationContext valContext) {
    boolean ok = true;
    String code = concept.getNamedChildValue("code");
    String display = concept.getNamedChildValue("display");

    if (codes.contains(code)) {
      ok = rule(valContext.getFrame(), errors, "2025-01-09", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_DUPLICATE_CODE, code) && ok;             
    } else if (codesIgnoringCase != null && code != null) {
      // in a code system that is not case sensitive, a code that differs from another only by case is that code
      String other = codesIgnoringCase.get(code.toLowerCase(Locale.ROOT));
      if (other != null) {
        ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_DUPLICATE_CODE_CASE, code, other) && ok;
      } else {
        codesIgnoringCase.put(code.toLowerCase(Locale.ROOT), code);
      }
    }
    codes.add(code);

    if (isHL7(cs)) {
      if (!noDisplayWarningDone) {
        if (!concept.hasChild("display")) {          
          warning(valContext.getFrame(), errors, "2025-01-31", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CONCEPT_NO_DISPLAY, code);
          noDisplayWarningDone = true;
        }
      }
      if (!noDefinitionWarningDone) {
        if (!concept.hasChild("definition")) {          
          warning(valContext.getFrame(), errors, "2025-01-31", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CONCEPT_NO_DEFINITION, code);
          noDefinitionWarningDone = true;
        }
      }
    }
    
    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.CODESYSTEM_DESIGNATION_CHECKS, stack.getLiteralPath(), cs, concept) == IValidationPolicyAdvisor.SpecialValidationAction.CHECK_RULE) {

      if (csB != null && !Utilities.noString(display)) {
        ConceptDefinitionComponent b = CodeSystemUtilities.findCode(csB.getConceptList(), code);
        if (b != null && !b.getDisplay().equalsIgnoreCase(display)) {
          String lang = cs.getNamedChildValue("language");
          if ((lang == null && !csB.hasLanguage()) || 
              csB.getLanguage().equals(lang)) {
            // nothing new language wise, and the display doesn't match
            hint(valContext.getFrame(), errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_SUPP_NO_DISPLAY, display, b.getDisplay(), lang == null? "undefined" : lang);        
          }
        }
      }

      List<Element> designations = concept.getChildrenByName("designation");
      int i = 0;
      for (Element designation : designations) {
        ok = checkDesignation(valContext.getFrame(), errors, cs, stack.push(designation, i, null, null), concept, designation) && ok;
        i++;
      }
    }

    List<Element> concepts = concept.getChildrenByName("concept");
    int i = 0;
    for (Element child : concepts) {
      ok = checkConcept(errors, cs,  stack.push(concept, i, null, null), caseSensitive, hierarchyMeaning, csB, child, codes, codesIgnoringCase, valContext) && ok;
      i++;
    }
    return ok;
  }
  
  private boolean checkConceptProps(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, boolean caseSensitive, String hierarchyMeaning, CodeSystem csB, Element concept, Set<String> codes, Map<String, PropertyDef> properties, String supplements) {
    boolean ok = true;

    List<Element> propertyElements = concept.getChildrenByName("property");
    int i = 0;
    for (Element propertyElement : propertyElements) {
      ok = checkPropertyValue(frame, errors, cs, stack.push(propertyElement, i, null, null), propertyElement, properties, codes, supplements) && ok;
      i++;
    }

    List<Element> concepts = concept.getChildrenByName("concept");
    i = 0;
    for (Element child : concepts) {
      ok = checkConceptProps(frame, errors, cs,  stack.push(concept, i, null, null), caseSensitive, hierarchyMeaning, csB, child, codes, properties, supplements) && ok;
      i++;
    }
    return ok;
  }

  private boolean checkDesignation(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, Element concept, Element designation) {
    boolean ok = true;
    
    String rlang = cs.getNamedChildValue("language");
    String display = concept.getNamedChildValue("display");
    String lang = designation.getNamedChildValue("language");
    List<Element> uses = new ArrayList<Element>();
    designation.getNamedChildren("additionalUse", uses);
    Element use = designation.getNamedChild("use");
    if (use != null) {
      uses.add(0, use);
    }
    String value = designation.getNamedChildValue("value");
    
    if (uses.isEmpty()) {
      // if we have no uses, we're kind of implying that it's the base display, so it should be the same
      if (rlang == null && lang == null) {
        warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), display == null || display.equals(value), I18nConstants.CODESYSTEM_DESIGNATION_DISP_CLASH_NO_LANG, value, display);
      } else if (rlang != null && ((lang == null) || rlang.equals(lang))) {
        warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), display == null || display.equals(value), I18nConstants.CODESYSTEM_DESIGNATION_DISP_CLASH_LANG, value, display, rlang);        
      }
    } else {
      // .... do we care?
    }
    
    return ok;
  }

  private boolean checkPropertyValue(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, Element property, Map<String, PropertyDef> properties, Set<String> codes, String supplements) {
    boolean ok = true;

    String code = property.getNamedChildValue("code");
    Element value = property.getNamedChild("value");
    if (code != null) {
      PropertyDef defn = properties.get(code);
      warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), defn != null, I18nConstants.CODESYSTEM_PROPERTY_UNDEFINED, code);

      if (rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), value != null, I18nConstants.CODESYSTEM_PROPERTY_NO_VALUE, code)) {
        if (defn != null) {
          if (rule(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), value.fhirType().equals(defn.type), I18nConstants.CODESYSTEM_PROPERTY_WRONG_TYPE, code, value.fhirType(), defn.type)) {
            if ("code".equals(value.fhirType())) {
              checkCodeProperty(frame, errors, cs, stack, defn, value.primitiveValue(), codes, supplements);
            }
          } else {
            ok = false;
          }
        }
      } else {
        ok = false;
      }
      if ("synonym".equals(code)) {
        String vcode = value.isPrimitive() ? value.primitiveValue() : null;
        warning(frame, errors, "2024-03-06", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), codes.contains(vcode), I18nConstants.CODESYSTEM_PROPERTY_SYNONYM_CHECK, vcode);
      }
    }
    return ok;
  }

  private void checkCodeProperty(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack, PropertyDef defn, String code, Set<String> codes, String supplements) {
    if (defn.getRule() == null) {
      return; // todo: why would this happen?
    }
    switch (defn.getRule()) {
    case INTERNAL_CODE:
      if (!isSeenPropertyCode(defn, code)) {
        if (supplements != null) {
          ValidationResult vr = context.validateCode(frame.getTxOptions(), supplements, null, code, null);
          rule(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), vr.isOk(), I18nConstants.CODESYSTEM_PROPERTY_BAD_INTERNAL_REFERENCE, code);
        } else {
          rule(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), codes.contains(code), I18nConstants.CODESYSTEM_PROPERTY_BAD_INTERNAL_REFERENCE, code);
        }
      }
      break;
    case INTERNAL_CODE_WARNING:
      if (!isSeenPropertyCode(defn, code)) {
        if (supplements != null) {
          ValidationResult vr = context.validateCode(frame.getTxOptions(), supplements, null, code, null);
          rule(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), vr.isOk(), I18nConstants.CODESYSTEM_PROPERTY_BAD_INTERNAL_REFERENCE, code);
        } else {
          warning(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), codes.contains(code), I18nConstants.CODESYSTEM_PROPERTY_BAD_INTERNAL_REFERENCE, code);
        }
      }
      break;
    case VS_ERROR:
      if (defn.getValueset() != null && !isSeenPropertyCode(defn, code)) {
        ValidationResult vo = context.validateCode(frame.getTxOptions(), code, defn.getValueset());
        rule(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), vo.isOk(), I18nConstants.CODESYSTEM_PROPERTY_BAD_PROPERTY_CODE, code);
      }
      break;
    case VS_WARNING:
      if (defn.getValueset() != null && !isSeenPropertyCode(defn, code)) {
        ValidationResult vo = context.validateCode(frame.getTxOptions(), code, defn.getValueset());
        warning(frame, errors, "2025-01-09", IssueType.INVALID, cs.line(), cs.col(), stack.getLiteralPath(), vo.isOk(), I18nConstants.CODESYSTEM_PROPERTY_BAD_PROPERTY_CODE, code, defn.getValueset().getVersionedUrl());
      }
      break;
    default:
    case NO_VALIDATION:
      break;
    }
  }

  private boolean isSeenPropertyCode(PropertyDef defn, String code) {
    String key = defn.getValueset() != null ? defn.getValueset().getVersionedUrl()+"#"+code : "null#"+code;
    boolean isnew = propertyCodes.contains(key);
    propertyCodes.add(key);
    return isnew;
  }

  private boolean checkShareableCodeSystem(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack) {
    if (frame.getSettings().isForPublication()) { 
      if (isHL7(cs)) {
        boolean ok = true;
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("url", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "url") && ok;                      
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("version", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "version") && ok;                      
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("title", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "title") && ok;                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("name", false), I18nConstants.CODESYSTEM_SHAREABLE_EXTRA_MISSING_HL7, "name");                      
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("status", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "status") && ok;                      
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("experimental", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "experimental") && ok;                      
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("description", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "description") && ok; 
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("content", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "content") && ok; 
        if (!"supplement".equals(cs.getChildValue("content"))) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("caseSensitive", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING_HL7, "caseSensitive") && ok;
        }
        return ok;
      } else {
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("url", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "url");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("version", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "version");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("title", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "title");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("name", false), I18nConstants.CODESYSTEM_SHAREABLE_EXTRA_MISSING, "name");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("status", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "status");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("experimental", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "experimental");                      
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("description", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "description"); 
        warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("content", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "content"); 
        if (!"supplement".equals(cs.getChildValue("content"))) {
          warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, cs.line(), cs.col(), stack.getLiteralPath(), cs.hasChild("caseSensitive", false), I18nConstants.CODESYSTEM_SHAREABLE_MISSING, "caseSensitive");
        }
      }
    }
    return true;
  }
  
  private void metaChecks(List<ValidationMessage> errors, Element cs, NodeStack stack, String url,  String content, String caseSensitive, String hierarchyMeaning, boolean isSupplement, int count, String supp, ValidationContext valContext) {
    if (policyAdvisor.policyForSpecialValidation(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), IValidationPolicyAdvisor.SpecialValidationRule.CODESYSTEM_METADATA_CHECKS, stack.getLiteralPath(), cs, null) == IValidationPolicyAdvisor.SpecialValidationAction.IGNORE_RULE) {
      return;
    }
    
    if (valContext.getFrame().getSettings().isForPublication() && url != null && (url.contains("hl7.org"))) {
      hint(valContext.getFrame(), errors, "2024-03-07", IssueType.BUSINESSRULE, cs.line(), cs.col(), stack.getLiteralPath(), url.contains("terminology.hl7.org") || url.contains("hl7.org/cda/stds/core"), I18nConstants.CODESYSTEM_THO_CHECK);
    }
    if (isSupplement) {
      if (!"supplement".equals(content)) {
        // no content at all: report on the code system itself
        NodeStack s = cs.getNamedChild("content", false) == null ? stack : stack.push(cs.getNamedChild("content", false), -1, null, null);
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_PRESENT_ELEMENT_SUPPL_WRONG);
      }
      // a supplement with the url of the code system it supplements claims to be a version of that
      // code system (url|version), which it is not
      if (!Utilities.noString(url)) {
        String suppUrl = supp.contains("|") ? supp.substring(0, supp.indexOf("|")) : supp;
        NodeStack s = stack.push(cs.getNamedChild("url", false), -1, null, null);
        String version = cs.getNamedChildValue("version", false);
        // (url|version, as the terminology server names it in its warning)
        rule(valContext.getFrame(), errors, "2026-11-19", IssueType.BUSINESSRULE, s.getLiteralPath(), !url.equals(suppUrl), I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL, Utilities.noString(version) ? url : url + "|" + version);
      }
      if (!Utilities.noString(caseSensitive)) {
        NodeStack s = stack.push(cs.getNamedChild("caseSensitive", false), -1, null, null);
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_PRESENT_ELEMENT_SUPPL, "caseSensitive");
      }
      // can't run this test because of csd-2/csd-3
//      if (!Utilities.noString(hierarchyMeaning)) {
//        NodeStack s = stack.push(cs.getNamedChild("hierarchyMeaning", false), -1, null, null);
//        rule(errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_PRESENT_ELEMENT_SUPPL, "hierarchyMeaning");
//      }

    } else {
      boolean isHL7 = url != null && (url.contains("hl7.org") || url.contains("fhir.org"));
      if (Utilities.noString(content)) {
        NodeStack s = stack;
        Element c = cs.getNamedChild("content", false);
        if (c != null) {
          s = stack.push(c, -1, null, null);
        }
        if (isHL7) {
          rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_MISSING_ELEMENT_SHALL, "content");
        } else {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_NONHL7_MISSING_ELEMENT, "content");          
        } 
      } else if ("supplement".equals(content)) {
        NodeStack s = stack.push(cs.getNamedChild("content", false), -1, null, null);
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_PRESENT_ELEMENT_SUPPL_MISSING);        
      }
      if (Utilities.noString(caseSensitive)) {
        NodeStack s = stack;
        Element c = cs.getNamedChild("caseSensitive", false);
        if (c != null) {
          s = stack.push(c, -1, null, null);
        }
        if (isHL7) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_MISSING_ELEMENT_SHOULD, "caseSensitive");
        } else {
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_NONHL7_MISSING_ELEMENT, "caseSensitive");          
        } 
      }      
      if (Utilities.noString(hierarchyMeaning) && hasHierarchy(cs)) {
        NodeStack s = stack;
        Element c = cs.getNamedChild("hierarchyMeaning", false);
        if (c != null) {
          s = stack.push(c, -1, null, null);
        }
        if (isHL7) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_HL7_MISSING_ELEMENT_SHOULD, "hierarchyMeaning");
        } else {
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, s.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_NONHL7_MISSING_ELEMENT, "hierarchyMeaning");          
        } 
      }     
    }

    if ("classified-with".equals(hierarchyMeaning)) {
      Element vn = cs.getNamedChild("versionNeeded", false);
      NodeStack s = vn == null ? stack : stack.push(vn, -1, null, null);
      warning(valContext.getFrame(), errors, "2026-10-17", IssueType.BUSINESSRULE, s, vn != null && "true".equals(vn.primitiveValue()), I18nConstants.CODESYSTEM_CS_CLASSIFIED_WITH_VERSION_NEEDED);
    }

    warning(valContext.getFrame(), errors, "2024-10-03", IssueType.BUSINESSRULE, stack.getLiteralPath(), !(count == 0 && "complete".equals(content)), I18nConstants.CODESYSTEM_CS_COMPLETE_AND_EMPTY);

    if (cs.hasChild("count", false)) {
      int statedCount = Utilities.parseInt(cs.getNamedChildValue("count", false), -1);
      if (statedCount > -1 && content != null) { // error elsewhere
        var nstack = stack.push(cs.getNamedChild("count", false), -1, null, null);
        switch (content) {
        case "complete": 
          rule(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, nstack, count == statedCount, I18nConstants.CODESYSTEM_CS_COUNT_COMPLETE_WRONG, count, statedCount);
          break;
        case "example":
        case "fragment":
          warning(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, nstack, count < statedCount, I18nConstants.CODESYSTEM_CS_COUNT_FRAGMENT_WRONG, count, statedCount);
          break;
        case "not-present":
          if (cs.hasChildren("concept")) {
            hint(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, stack.push(cs.getNamedChildSingle("concept", false), -1, null, null), statedCount > 0, I18nConstants.CODESYSTEM_CS_COUNT_NOTPRESENT_ZERO, statedCount);
          }
          break;
        case "supplement": 
          CodeSystem css = context.fetchCodeSystem(supp, ElementModelUtilities.getVersionResolutionRules(cs.getNamedChild("supplements")));
          if (css != null) {
            // the count a supplement states is the count of the code system it supplements. How many concepts the
            // supplement itself has says nothing about that: it can have fewer, and it can have more if the code
            // system has a grammar (codes that the code system doesn't list). More with no grammar is suspect
            if (css.hasCount()) {
              rule(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, nstack, statedCount == css.getCount(), I18nConstants.CODESYSTEM_CS_COUNT_SUPPLEMENT_WRONG, css.getCount(), statedCount);
            }
            warning(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, nstack, count <= statedCount || css.getCompositional(), I18nConstants.CODESYSTEM_CS_COUNT_SUPPLEMENT_MORE, count, statedCount);
          }
          break;
        default: 
          // do nothing
        }
      }
    }

    if ("not-present".equals(content)) {
      List<Element> concepts = cs.getChildrenByName("concept");
      if (concepts.size() > 0) {
        rule(valContext.getFrame(), errors, "2023-08-15", IssueType.INVALID, stack.push(concepts.get(0), 0, null, null), false, I18nConstants.CODESYSTEM_CS_COUNT_NO_CONTENT_ALLOWED);                    
      }
    }
  }


  private boolean hasHierarchy(Element cs) {
    for (Element c : cs.getChildren("concept")) {
      if (c.hasChildren("concept")) {
        return true;
      }
    }
    return false;
  }

  /**
   * Validate one supplement concept against the code system being supplemented, on its own.
   * <p>
   * Returns the result rather than a pass/fail so the caller can tell "this code is not in the base code
   * system" (a real error in the supplement) from "the base code system could not be resolved at all"
   * (nothing in the supplement can be checked). Returns null if there was nothing to check.
   */
  private ValidationResult validateSupplementConcept(ValidationFrame frame, List<ValidationMessage> errors, Element concept, NodeStack stack, String supp, ValidationOptions options) {
    String code = concept.getChildValue("code");
    if (Utilities.noString(code) || frame.getSettings().isNoTerminologyChecks()) {
      return null;
    }
    var canonical = new CanonicalPair(supp);
    ValidationResult res = context.validateCode(options, canonical.getUrl(), canonical.getVersion(), code, null);
    if (res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
      warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_CANT_CHECK, supp);
    } else {
      rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), res.isOk(), I18nConstants.CODESYSTEM_CS_SUPP_INVALID_CODE, supp, code);
    }
    return res;
  }

  private boolean executeSupplementBatch(ValidationFrame frame, List<ValidationMessage> errors, List<CSCodingValidationRequest> batch, String supp, ValidationOptions options) {
    boolean ok = true;
    if (!batch.isEmpty()) {
      context.validateCodeBatch(options, batch, null);
      for (CSCodingValidationRequest cv : batch) {
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, cv.getStack().getLiteralPath(), cv.getResult().isOk(),
            I18nConstants.CODESYSTEM_CS_SUPP_INVALID_CODE, supp, cv.getCoding().getCode()) && ok;
      }
    }
    return ok;
  }

  /**
   * A supplement that doesn't say what language it is in (CodeSystem.language): its displays, and its
   * designations with no language, are correct displays in every language - which may not be what the
   * author meant, so say so.
   */
  private void checkSupplementLanguages(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack) {
    if (!Utilities.noString(cs.getNamedChildValue("language", false))) {
      return;
    }
    int noLanguage = countSupplementDisplays(cs);
    if (noLanguage > 0) {
      warning(frame, errors, "2026-11-02", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_NO_LANGUAGE, noLanguage);
    }
  }

  // the displays and the designations with no language, in all the concepts
  private int countSupplementDisplays(Element parent) {
    int res = 0;
    for (Element concept : parent.getChildrenByName("concept")) {
      if (!Utilities.noString(concept.getNamedChildValue("display", false))) {
        res++;
      }
      for (Element d : concept.getChildrenByName("designation")) {
        if (Utilities.noString(d.getNamedChildValue("language", false))) {
          res++;
        }
      }
      res = res + countSupplementDisplays(concept);
    }
    return res;
  }

  // the concepts of a supplement, depth first, with the stack for each
  private void listSupplementConcepts(Element parent, NodeStack stack, List<Element> concepts, List<NodeStack> stacks) {
    int i = 0;
    for (Element concept : parent.getChildrenByName("concept")) {
      NodeStack cstack = stack.push(concept, i, null, null);
      concepts.add(concept);
      stacks.add(cstack);
      listSupplementConcepts(concept, cstack, concepts, stacks);
      i++;
    }
  }

  /**
   * A code in a code space that the base code system reserves for users (codesystem-reservedCodeSpace) has no
   * hierarchy: there is no subsumption in a reserved code space. So in a supplement, such a code shouldn't be
   * nested in another concept, or have concepts nested in it.
   */
  private void checkReservedCodeHierarchy(ValidationFrame frame, List<ValidationMessage> errors, Element parent, NodeStack stack, CodeSystem csSupp, String supp, boolean nested) {
    int i = 0;
    for (Element concept : parent.getChildrenByName("concept")) {
      NodeStack cstack = stack.push(concept, i, null, null);
      String code = concept.getNamedChildValue("code", false);
      if (!Utilities.noString(code) && (nested || concept.hasChildren("concept")) && CodeSystemUtilities.isInReservedCodeSpace(csSupp, code)) {
        warning(frame, errors, "2026-11-02", IssueType.BUSINESSRULE, cstack.getLiteralPath(), false, I18nConstants.CODESYSTEM_CS_SUPP_RESERVED_CODE_HIERARCHY, code, supp);
      }
      checkReservedCodeHierarchy(frame, errors, concept, cstack, csSupp, supp, true);
      i++;
    }
  }

  private int countConcepts(Element cs) {
    List<Element> concepts = cs.getChildrenByName("concept");
    int res = concepts.size();
    for (Element concept : concepts) {
      res = res + countConcepts(concept);
    }
    return res;
  }


}