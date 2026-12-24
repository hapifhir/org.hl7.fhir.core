package org.hl7.fhir.standalone.terminology;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.CodeSystem.PropertyType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.OperationOutcome.IssueSeverity;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.terminology.expansion.ValueSetExpander;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A code system that isn't case sensitive (caseSensitive false): a code in another case is the same code, whether
 * it is validated against a value set that lists the concept, includes it with a filter (or names it in another case
 * in the filter), or excludes it, and an expansion gives the code as the code system has it. The same as the case
 * suite of the tx ecosystem tests (FHIRsmith #434), and the same tests as r5's CaseInsensitiveCodesTest: keep the
 * two in step. A code system that is case sensitive is the control: there, alpha is not a code.
 */
class CaseInsensitiveCodesTest {

  private static final String CS_URL = "http://example.org/fhir/CodeSystem/case";

  /** Alpha, with child Beta (flavour = sweet), and Gamma */
  private static SimpleWorkerContext context(boolean caseSensitive) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    CodeSystem cs = new CodeSystem();
    cs.setUrl(CS_URL);
    cs.setVersion("1");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.setCaseSensitive(caseSensitive);
    cs.setHierarchyMeaning(CodeSystem.CodeSystemHierarchyMeaning.ISA);
    cs.addProperty().setCode("flavour").setType(PropertyType.STRING);
    ConceptDefinitionComponent alpha = cs.addConcept().setCode("Alpha").setDisplay("Alpha");
    alpha.addConcept().setCode("Beta").setDisplay("Beta").addProperty().setCode("flavour").setValue(new StringType("sweet"));
    cs.addConcept().setCode("Gamma").setDisplay("Gamma");
    ctxt.cacheResource(cs);
    return ctxt;
  }

  private static ValueSet valueSet(String kind) {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/case-" + kind);
    vs.setStatus(PublicationStatus.ACTIVE);
    ConceptSetComponent inc = vs.getCompose().addInclude().setSystem(CS_URL);
    switch (kind) {
    case "list":
      inc.addConcept().setCode("Alpha");
      inc.addConcept().setCode("Beta");
      break;
    case "list-lower":
      inc.addConcept().setCode("alpha");
      break;
    case "isa":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.ISA).setValue("Alpha");
      break;
    case "isa-lower":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.ISA).setValue("alpha");
      break;
    case "property":
      inc.addFilter().setProperty("flavour").setOp(FilterOperator.EQUAL).setValue("sweet");
      break;
    case "in-lower":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.IN).setValue("alpha,gamma");
      break;
    case "not-in-lower":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.NOTIN).setValue("alpha");
      break;
    case "descendent-of-lower":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.DESCENDENTOF).setValue("alpha");
      break;
    case "child-of-lower":
      inc.addFilter().setProperty("concept").setOp(FilterOperator.CHILDOF).setValue("alpha");
      break;
    case "active-only":
      // compose.inactive = false: only active codes, so the code is checked for being active
      vs.getCompose().setInactive(false);
      inc.addConcept().setCode("Alpha");
      break;
    case "exclude":
      vs.getCompose().addExclude().setSystem(CS_URL).addConcept().setCode("beta");
      break;
    default:
      throw new IllegalArgumentException(kind);
    }
    return vs;
  }

  /**
   * When the code is valid, the result gives the code as the code system has it (csCode), with no errors or warnings,
   * and an information issue (CODE_CASE_DIFFERENCE) only when the code was written in another case. csCode is empty
   * when the code isn't valid
   */
  @ParameterizedTest(name = "{0} {1}, caseSensitive {2}: {3}")
  @CsvSource({
    "list,                Alpha, false, true,  Alpha",
    "list,                alpha, false, true,  Alpha",
    "list,                BETA,  false, true,  Beta",
    "list,                gamma, false, false,",
    "list-lower,          Alpha, false, true,  Alpha",
    "isa,                 beta,  false, true,  Beta",
    "isa,                 alpha, false, true,  Alpha",
    "isa-lower,           Beta,  false, true,  Beta",
    "property,            beta,  false, true,  Beta",
    "exclude,             beta,  false, false,",
    "exclude,             gamma, false, true,  Gamma",
    "in-lower,            Alpha, false, true,  Alpha",
    "in-lower,            GAMMA, false, true,  Gamma",
    "in-lower,            beta,  false, false,",
    "not-in-lower,        Alpha, false, false,",
    "not-in-lower,        beta,  false, true,  Beta",
    "descendent-of-lower, beta,  false, true,  Beta",
    "descendent-of-lower, Alpha, false, false,",
    "child-of-lower,      BETA,  false, true,  Beta",
    "child-of-lower,      alpha, false, false,",
    "active-only,         alpha, false, true,  Alpha",
    "active-only,         Alpha, false, true,  Alpha",
    "list,                Alpha, true,  true,  Alpha",
    "list,                alpha, true,  false,",
    "isa,                 beta,  true,  false,",
    "property,            beta,  true,  false,",
    "in-lower,            Alpha, true,  false,",
    "descendent-of-lower, Beta,  true,  false,",
    "active-only,         Alpha, true,  true,  Alpha"
  })
  void validateCode(String kind, String code, boolean caseSensitive, boolean expected, String csCode) throws Exception {
    SimpleWorkerContext ctxt = context(caseSensitive);
    ValidationResult vr = ctxt.validateCode(new ValidationOptions(), new Coding(CS_URL, code, null), valueSet(kind));
    assertEquals(expected, vr.isOk(), () -> vr.getMessage());
    if (expected) {
      assertEquals(csCode, vr.getCode());
      List<String> problems = vr.getIssues().stream()
        .filter(i -> i.getSeverity() == IssueSeverity.ERROR || i.getSeverity() == IssueSeverity.WARNING)
        .map(i -> i.getDetails().getText()).collect(Collectors.toList());
      assertEquals(List.of(), problems);
      boolean caseNoted = vr.getIssues().stream()
        .anyMatch(i -> I18nConstants.CODE_CASE_DIFFERENCE.equals(i.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID)));
      assertEquals(!code.equals(csCode), caseNoted, "CODE_CASE_DIFFERENCE reported");
    }
  }

  @ParameterizedTest(name = "{0}: {1}")
  @CsvSource({
    "exclude,             Alpha|Gamma",
    "list-lower,          Alpha",
    "isa-lower,           Alpha|Beta",
    "in-lower,            Alpha|Gamma",
    "not-in-lower,        Beta|Gamma",
    "descendent-of-lower, Beta",
    "child-of-lower,      Beta"
  })
  void expansion(String kind, String codes) throws Exception {
    SimpleWorkerContext ctxt = context(false);
    ValueSetExpansionOutcome outcome = new ValueSetExpander(ctxt, new TerminologyOperationContext(ctxt, new ValidationOptions(), "expansion"))
      .expand(valueSet(kind), new Parameters().addParameter("excludeNested", true));
    assertNotNull(outcome.getValueset(), () -> "expansion failed: " + outcome.getError());
    List<String> found = outcome.getValueset().getExpansion().getContainsList().stream().map(c -> c.getCode()).collect(Collectors.toList());
    assertEquals(List.of(codes.split("\\|")), found);
  }
}
