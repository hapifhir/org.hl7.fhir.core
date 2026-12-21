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
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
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
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * When the terminology server fails a $batch-validate-code request, the codes in it haven't been checked: the
 * validators say so in one error, with the server's message, rather than reporting each code as invalid, and don't
 * send the server more batches. The validator test cases in fhir-test-cases can't fail a batch, as the server they
 * use is a real one
 */
class TxBatchFailureTests {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String SERVER_MESSAGE = "Server returned error code 500";
  private static final String UNSUPPORTED_MESSAGE = "Server returned error code 405";

  private static NpmPackage core;

  @BeforeAll
  static void loadCore() throws Exception {
    core = new FilesystemPackageCacheManager.Builder().build().loadPackage("hl7.fhir.r5.core", "5.0.0");
  }

  static Stream<Arguments> resources() {
    return Stream.of(
      Arguments.of("ValueSet", valueSet(3), 2),
      Arguments.of("ConceptMap", conceptMap(), 4),
      Arguments.of("CodeSystem supplement", supplement(3), 2)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void codesInAFailedBatchAreNotCheckedRatherThanInvalid(String name, Resource resource, int notChecked) throws Exception {
    ITerminologyClientN client = server(500, SERVER_MESSAGE);
    List<ValidationMessage> errors = validate(context(client), resource);

    verify(client, times(1)).batchValidateCS(any());
    ValidationMessage reported = only(errors, I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED);
    // an error, as when the batch request threw
    assertEquals(IssueSeverity.ERROR, reported.getLevel());
    assertTrue(reported.getMessage().startsWith(notChecked + " codes could not be checked"), reported.getMessage());
    assertTrue(reported.getMessage().contains(SERVER_MESSAGE), reported.getMessage());
    for (ValidationMessage m : errors) {
      assertFalse(isInvalidCode(m), m.toString());
      assertFalse(m != reported && (m.getLevel() == IssueSeverity.ERROR || m.getLevel() == IssueSeverity.FATAL), m.toString());
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void aServerThatCannotBatchIsNotSentAnotherBatch(String name, Resource resource, int notChecked) throws Exception {
    ITerminologyClientN client = server(405, UNSUPPORTED_MESSAGE);
    SimpleWorkerContext context = context(client);
    List<ValidationMessage> first = validate(context, resource);
    assertEquals(IssueSeverity.ERROR, only(first, I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED).getLevel());

    List<ValidationMessage> second = validate(context, resource);

    verify(client, times(1)).batchValidateCS(any());
    ValidationMessage reported = only(second, m -> m.getMessage().contains("can't do batch validation"));
    assertEquals(IssueSeverity.WARNING, reported.getLevel());
    assertTrue(reported.getMessage().contains(UNSUPPORTED_MESSAGE), reported.getMessage());
    for (ValidationMessage m : second) {
      assertFalse(isInvalidCode(m) || I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED.equals(m.getMessageId()), m.toString());
    }
  }

  static Stream<Arguments> largeResources() {
    return Stream.of(
      Arguments.of("ValueSet", valueSet(700)),
      Arguments.of("CodeSystem supplement", supplement(700))
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("largeResources")
  void noMoreBatchesAfterOneFails(String name, Resource resource) throws Exception {
    ITerminologyClientN client = server(500, SERVER_MESSAGE);
    List<ValidationMessage> errors = validate(context(client), resource);

    verify(client, times(1)).batchValidateCS(any());
    ValidationMessage reported = only(errors, I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED);
    assertEquals(IssueSeverity.ERROR, reported.getLevel());
    // all but the first code, which was checked on its own: the 301 in the failed batch, and the 398 not sent after it
    assertTrue(reported.getMessage().startsWith("699 codes could not be checked"), reported.getMessage());
    for (ValidationMessage m : errors) {
      assertFalse(isInvalidCode(m), m.toString());
    }
  }

  @Test
  void displaysInAnExpansionAreNotCheckedAfterABatchFails() throws Exception {
    ITerminologyClientN client = server(500, SERVER_MESSAGE);
    List<ValidationMessage> errors = validate(context(client), expansion(700));

    verify(client, times(1)).batchValidateCS(any());
    ValidationMessage reported = only(errors, m -> m.getMessage().startsWith("The displays in the expansion could not be checked"));
    assertTrue(reported.getMessage().contains(SERVER_MESSAGE), reported.getMessage());
    for (ValidationMessage m : errors) {
      assertFalse(m.getMessageId() != null && m.getMessageId().contains("DISPLAY_INVALID"), m.toString());
    }
  }

  static Stream<Arguments> firstConcepts() {
    return Stream.of(
      Arguments.of("ValueSet", valueSet(700)),
      Arguments.of("CodeSystem supplement", supplement(700))
    );
  }

  /** the first concept is checked on its own: if that fails, none of the codes are checked, and no batch is sent */
  @ParameterizedTest(name = "{0}")
  @MethodSource("firstConcepts")
  void aFailedFirstCodeIsNotCheckedAndNoBatchIsSent(String name, Resource resource) throws Exception {
    ITerminologyClientN client = server(500, SERVER_MESSAGE);
    doThrow(new EFhirClientException(500, SERVER_MESSAGE, (OperationOutcome) null)).when(client).validateCS(any());
    List<ValidationMessage> errors = validate(context(client), resource);

    verify(client, never()).batchValidateCS(any());
    ValidationMessage reported = only(errors, I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED);
    assertEquals(IssueSeverity.ERROR, reported.getLevel());
    assertTrue(reported.getMessage().startsWith("700 codes could not be checked"), reported.getMessage());
    for (ValidationMessage m : errors) {
      assertFalse(isInvalidCode(m), m.toString());
    }
  }

  @Test
  void membershipChecksStopAfterABatchFails() throws Exception {
    ITerminologyClientN client = server(500, SERVER_MESSAGE);
    SimpleWorkerContext context = context(client);
    Set<String> extra = new HashSet<>();
    for (int i = 0; i < 700; i++) {
      extra.add(ICD10 + "#" + code(i));
    }
    Set<String> undetermined = new HashSet<>();
    ValidationFrame frame = new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), new ArrayList<>());

    new ValueSetValidator(new InstanceValidator(context, null, null)).checkMembership(frame, new NodeStack(context), icd10Scope(), extra, undetermined);

    verify(client, times(1)).batchValidateVS(any());
    assertTrue(extra.isEmpty(), extra.toString());
    assertEquals(700, undetermined.size());
  }

  /** an error from the check done here (e.g. a filter with no value) is an answer, not a code that wasn't checked */
  @Test
  void aLocalErrorInABatchIsAnInvalidCode() throws Exception {
    SimpleWorkerContext context = spy(context(server(500, SERVER_MESSAGE)));
    doAnswer(inv -> {
      for (CodingValidationRequest cv : (List<CodingValidationRequest>) inv.getArgument(1)) {
        cv.setResult(new ValidationResult(org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity.FATAL, "Local failure", TerminologyServiceErrorClass.INTERNAL_ERROR, null));
      }
      return null;
    }).when(context).validateCodeBatch(any(), anyList(), any());
    List<ValidationMessage> errors = validate(context, valueSet(3));

    assertEquals(2, errors.stream().filter(m -> I18nConstants.VALUESET_INCLUDE_INVALID_CONCEPT_CODE.equals(m.getMessageId())).count(), errors.toString());
    assertTrue(errors.stream().noneMatch(m -> I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED.equals(m.getMessageId())), errors.toString());
  }

  private static List<ValidationMessage> validate(SimpleWorkerContext context, Resource resource) throws Exception {
    List<ValidationMessage> errors = new ArrayList<>();
    new InstanceValidator(context, null, null).validate(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), errors), resource);
    return errors;
  }

  private static ValidationMessage only(List<ValidationMessage> errors, String messageId) {
    return only(errors, m -> messageId.equals(m.getMessageId()));
  }

  /** for a warning given at a NodeStack, which has no message id */
  private static ValidationMessage only(List<ValidationMessage> errors, Predicate<ValidationMessage> which) {
    List<ValidationMessage> found = errors.stream().filter(which).collect(Collectors.toList());
    assertEquals(1, found.size(), errors.toString());
    return found.get(0);
  }

  private static boolean isInvalidCode(ValidationMessage m) {
    return m.getMessageId() != null && (m.getMessageId().contains("INVALID_CONCEPT_CODE") || m.getMessageId().contains("SUPP_INVALID_CODE"));
  }

  /** a server that knows ICD-10 and says it can batch, answers each code on its own, and fails every batch */
  private static ITerminologyClientN server(int status, String message) throws Exception {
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
    lenient().when(client.batchValidateCS(any())).thenThrow(new EFhirClientException(status, message, (OperationOutcome) null));
    lenient().when(client.batchValidateVS(any())).thenThrow(new EFhirClientException(status, message, (OperationOutcome) null));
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

  private static String code(int i) {
    return i < 100 ? String.format("A%02d", i) : String.format("B%03d", i);
  }

  private static ValueSet valueSet(int count) {
    ValueSet vs = new ValueSet();
    vs.setId("icd10-codes");
    vs.setUrl("http://example.org/fhir/ValueSet/icd10-codes");
    vs.setStatus(PublicationStatus.ACTIVE);
    ValueSet.ConceptSetComponent inc = vs.getCompose().addInclude().setSystem(ICD10);
    for (int i = 0; i < count; i++) {
      inc.addConcept().setCode(code(i));
    }
    return vs;
  }

  /** an expansion (with no compose) whose displays are checked */
  private static ValueSet expansion(int count) {
    ValueSet vs = new ValueSet();
    vs.setId("icd10-expansion");
    vs.setUrl("http://example.org/fhir/ValueSet/icd10-expansion");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getExpansion().setIdentifier("urn:uuid:4e2a7cf0-8a4b-4c39-9d36-1f6f1f0e7a10").setTimestampElement(new org.hl7.fhir.model.core.DateTimeType("2026-12-21T00:00:00Z"));
    for (int i = 0; i < count; i++) {
      vs.getExpansion().addContains().setSystem(ICD10).setCode(code(i)).setDisplay("Display " + i);
    }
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

  private static CodeSystem supplement(int count) {
    CodeSystem cs = new CodeSystem();
    cs.setId("icd10-supplement");
    cs.setUrl("http://example.org/fhir/CodeSystem/icd10-supplement");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.SUPPLEMENT);
    cs.setSupplements(ICD10);
    for (int i = 0; i < count; i++) {
      cs.addConcept().setCode(code(i)).setDisplay("Display " + i);
    }
    return cs;
  }
}
