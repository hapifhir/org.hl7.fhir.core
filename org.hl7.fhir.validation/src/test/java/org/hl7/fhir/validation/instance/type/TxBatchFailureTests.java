package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.ConceptMap;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.ConceptMapRelationship;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestPackageLoader;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * When the terminology server fails a $batch-validate-code request, the codes in it haven't been checked: the
 * validators say so once, with the server's message, rather than reporting each code as invalid. The validator
 * test cases in fhir-test-cases can't fail a batch, as the server they use is a real one
 */
class TxBatchFailureTests {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String SERVER_MESSAGE = "Server returned error code 500";

  private static NpmPackage core;

  @BeforeAll
  static void loadCore() throws Exception {
    core = new FilesystemPackageCacheManager.Builder().build().loadPackage("hl7.fhir.r5.core", "5.0.0");
  }

  static Stream<Arguments> resources() {
    return Stream.of(
      Arguments.of("ValueSet", valueSet(), 2),
      Arguments.of("ConceptMap", conceptMap(), 4),
      Arguments.of("CodeSystem supplement", supplement(), 2)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void codesInAFailedBatchAreNotCheckedRatherThanInvalid(String name, Resource resource, int notChecked) throws Exception {
    ITerminologyClientN client = server();
    SimpleWorkerContext context = context(client);
    List<ValidationMessage> errors = new ArrayList<>();

    new InstanceValidator(context, null, null).validate(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), errors), resource);

    verify(client, atLeastOnce()).batchValidateCS(any());
    List<ValidationMessage> reported = errors.stream().filter(m -> I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED.equals(m.getMessageId())).collect(Collectors.toList());
    assertEquals(1, reported.size(), errors.toString());
    assertEquals(IssueSeverity.WARNING, reported.get(0).getLevel());
    assertTrue(reported.get(0).getMessage().startsWith(notChecked + " codes could not be checked"), reported.get(0).getMessage());
    assertTrue(reported.get(0).getMessage().contains(SERVER_MESSAGE), reported.get(0).getMessage());
    for (ValidationMessage m : errors) {
      assertFalse(m.getMessageId() != null && m.getMessageId().contains("INVALID_CONCEPT_CODE") || m.getMessageId() != null && m.getMessageId().contains("SUPP_INVALID_CODE"), m.toString());
      assertFalse(m.getLevel() == IssueSeverity.ERROR || m.getLevel() == IssueSeverity.FATAL, m.toString());
    }
  }

  /** a server that knows ICD-10 and can batch, answers each code on its own, and fails every batch */
  private static ITerminologyClientN server() throws Exception {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn("https://tx.example.org");
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_TEST_VERSION, "1.9.0"));
    cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_CS_PARAMS, "true"));
    when(client.getCapabilitiesStatement()).thenReturn(cs);
    TerminologyCapabilities tc = new TerminologyCapabilities();
    tc.addCodeSystem().setUri(ICD10);
    when(client.getTerminologyCapabilities()).thenReturn(tc);
    lenient().when(client.validateCS(any())).thenAnswer(inv -> valid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    lenient().when(client.validateVS(any())).thenAnswer(inv -> valid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    lenient().when(client.batchValidateCS(any())).thenThrow(new EFhirClientException(500, SERVER_MESSAGE, (OperationOutcome) null));
    lenient().when(client.batchValidateVS(any())).thenThrow(new EFhirClientException(500, SERVER_MESSAGE, (OperationOutcome) null));
    return client;
  }

  private static Extension feature(String definition, String value) {
    Extension ext = new Extension(ExtensionDefinitions.EXT_FEATURE);
    ext.addExtension("definition", new UriType(definition));
    ext.addExtension("value", new StringType(value));
    return ext;
  }

  private static Parameters valid(Coding c) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(true));
    r.addParameter("system", new UriType(c.getSystem()));
    r.addParameter("code", new CodeType(c.getCode()));
    r.addParameter("display", new StringType("Display of " + c.getCode()));
    return r;
  }

  /** a context of its own, without a terminology cache, so nothing the mock server says is kept */
  private static SimpleWorkerContext context(ITerminologyClientN client) throws Exception {
    ModelContext mc = ModelContext.fullCoreContext();
    SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(mc).withAllowLoadingDuplicates(true)
      .fromPackage(core, new TestPackageLoader(SimpleWorkerContext.defaultTypesToLoad(), mc, core));
    context.setExpansionParameters(new Parameters());
    context.getTerminologyClientManager().setMasterClient(client, null);
    context.cacheResource(icd10Scope());
    return context;
  }

  private static ValueSet icd10Scope() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/icd10-all");
    vs.setVersion("1");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(ICD10);
    return vs;
  }

  private static ValueSet valueSet() {
    ValueSet vs = new ValueSet();
    vs.setId("icd10-codes");
    vs.setUrl("http://example.org/fhir/ValueSet/icd10-codes");
    vs.setStatus(PublicationStatus.ACTIVE);
    ValueSet.ConceptSetComponent inc = vs.getCompose().addInclude().setSystem(ICD10);
    inc.addConcept().setCode("A00");
    inc.addConcept().setCode("A01");
    inc.addConcept().setCode("A02");
    return vs;
  }

  private static ConceptMap conceptMap() {
    ConceptMap cm = new ConceptMap();
    cm.setId("icd10-map");
    cm.setUrl("http://example.org/fhir/ConceptMap/icd10-map");
    cm.setStatus(PublicationStatus.ACTIVE);
    cm.setSourceScope(new UriType("http://example.org/fhir/ValueSet/icd10-all|1"));
    cm.setTargetScope(new UriType("http://example.org/fhir/ValueSet/icd10-all|1"));
    ConceptMap.ConceptMapGroupComponent g = cm.addGroup().setSource(ICD10).setTarget(ICD10);
    g.addElement().setCode("A00").addTarget().setCode("A01").setRelationship(ConceptMapRelationship.EQUIVALENT);
    g.addElement().setCode("A02").addTarget().setCode("A03").setRelationship(ConceptMapRelationship.EQUIVALENT);
    return cm;
  }

  private static CodeSystem supplement() {
    CodeSystem cs = new CodeSystem();
    cs.setId("icd10-supplement");
    cs.setUrl("http://example.org/fhir/CodeSystem/icd10-supplement");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.SUPPLEMENT);
    cs.setSupplements(ICD10);
    cs.addConcept().setCode("A00").setDisplay("Cholera");
    cs.addConcept().setCode("A01").setDisplay("Typhoid and paratyphoid fevers");
    cs.addConcept().setCode("A02").setDisplay("Other salmonella infections");
    return cs;
  }
}
