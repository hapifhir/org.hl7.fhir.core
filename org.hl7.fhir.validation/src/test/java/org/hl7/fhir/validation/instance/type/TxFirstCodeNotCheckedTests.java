package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The first code of a value set include, or of a supplement, is checked on its own, to find out whether the code system
 * can be checked at all. When the terminology server fails that request, the code hasn't been checked, so it isn't
 * reported as invalid, and the rest aren't sent to the server. The validator test cases in fhir-test-cases use a real
 * server, which can't be made to fail
 */
class TxFirstCodeNotCheckedTests {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String SERVER_MESSAGE = "Server returned error code 500";

  private static NpmPackage core;

  @BeforeAll
  static void loadCore() throws Exception {
    core = new FilesystemPackageCacheManager.Builder().build().loadPackage("hl7.fhir.r5.core", "5.0.0");
  }

  static Stream<Arguments> resources() {
    return Stream.of(
      Arguments.of("ValueSet", valueSet(3, null), I18nConstants.VALUESET_INC_NOT_CHECKED),
      Arguments.of("ValueSet, include with a version", valueSet(3, "2019"), I18nConstants.VALUESET_INC_NOT_CHECKED),
      Arguments.of("CodeSystem supplement", supplement(3), I18nConstants.CODESYSTEM_CS_SUPP_NOT_CHECKED)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void aServerErrorOnTheFirstCodeIsNotAnInvalidCode(String name, Resource resource, String notChecked) throws Exception {
    List<ValidationMessage> errors = validate(context(downServer()), resource);

    assertEquals(List.of(), invalidCodes(errors));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void noBatchIsSentAfterTheFirstCodeFails(String name, Resource resource, String notChecked) throws Exception {
    ITerminologyClientN client = downServer();
    List<ValidationMessage> errors = validate(context(client), resource);

    verify(client, never()).batchValidateCS(any());
    // the one message that reports the server's failure
    List<ValidationMessage> reported = errors.stream().filter(m -> m.getMessage().contains(SERVER_MESSAGE)).collect(Collectors.toList());
    assertEquals(1, reported.size(), errors.toString());
    assertEquals(IssueSeverity.ERROR, reported.get(0).getLevel());
    assertEquals(notChecked, reported.get(0).getMessageId());
  }

  /** an answer from the server that the first code isn't valid is still an invalid code, and the rest still go in a batch */
  @ParameterizedTest(name = "{0}")
  @MethodSource("resources")
  void anInvalidFirstCodeIsStillInvalid(String name, Resource resource, String notChecked) throws Exception {
    ITerminologyClientN client = server();
    doAnswer(inv -> invalid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding"))).when(client).validateCS(any());
    List<ValidationMessage> errors = validate(context(client), resource);

    assertEquals(1, invalidCodes(errors).size(), errors.toString());
    verify(client, times(1)).batchValidateCS(any());
  }

  private static List<ValidationMessage> validate(SimpleWorkerContext context, Resource resource) throws Exception {
    List<ValidationMessage> errors = new ArrayList<>();
    new InstanceValidator(context, null, null).validate(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), errors), resource);
    return errors;
  }

  private static List<ValidationMessage> invalidCodes(List<ValidationMessage> errors) {
    return errors.stream().filter(m -> m.getMessageId() != null && (m.getMessageId().contains("INVALID_CONCEPT_CODE") || m.getMessageId().contains("SUPP_INVALID_CODE"))).collect(Collectors.toList());
  }

  /** a server that knows ICD-10 and can batch, and fails every request */
  private static ITerminologyClientN downServer() throws Exception {
    ITerminologyClientN client = server();
    doThrow(new EFhirClientException(500, SERVER_MESSAGE, (OperationOutcome) null)).when(client).validateCS(any());
    lenient().doThrow(new EFhirClientException(500, SERVER_MESSAGE, (OperationOutcome) null)).when(client).batchValidateCS(any());
    return client;
  }

  /** a server that knows ICD-10 and can batch, and finds every code valid */
  private static ITerminologyClientN server() throws Exception {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn("https://tx.example.org");
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_TEST_VERSION, "1.9.0"));
    cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_CS_PARAMS, "true"));
    when(client.getCapabilitiesStatement()).thenReturn(cs);
    TerminologyCapabilities tc = new TerminologyCapabilities();
    tc.addCodeSystem().setUri(ICD10).addVersion().setValue("2019");
    when(client.getTerminologyCapabilities()).thenReturn(tc);
    lenient().when(client.validateCS(any())).thenAnswer(inv -> valid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    lenient().when(client.batchValidateCS(any())).thenAnswer(inv -> batchValid((Parameters) inv.getArgument(0)));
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

  private static Parameters invalid(Coding c) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(false));
    r.addParameter("system", new UriType(c.getSystem()));
    r.addParameter("code", new CodeType(c.getCode()));
    r.addParameter("message", new StringType("Unknown code '" + c.getCode() + "'"));
    return r;
  }

  private static Parameters batchValid(Parameters request) {
    Parameters r = new Parameters();
    for (Parameters.ParametersParameterComponent p : request.getParameters("validation")) {
      Parameters one = (Parameters) p.getResource();
      r.addParameter().setName("validation").setResource(valid((Coding) one.getParameterValue("coding")));
    }
    return r;
  }

  /** a context of its own, without a terminology cache, so nothing the mock server says is kept */
  private static SimpleWorkerContext context(ITerminologyClientN client) throws Exception {
    ModelContext mc = ModelContext.fullCoreContext();
    SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(mc).withAllowLoadingDuplicates(true)
      .fromPackage(core, new TestPackageLoader(SimpleWorkerContext.defaultTypesToLoad(), mc, core));
    context.setExpansionParameters(new Parameters());
    context.getTerminologyClientManager().setMasterClient(client, null);
    return context;
  }

  private static ValueSet valueSet(int count, String version) {
    ValueSet vs = new ValueSet();
    vs.setId("icd10-codes");
    vs.setUrl("http://example.org/fhir/ValueSet/icd10-codes");
    vs.setStatus(PublicationStatus.ACTIVE);
    ValueSet.ConceptSetComponent inc = vs.getCompose().addInclude().setSystem(ICD10).setVersion(version);
    for (int i = 0; i < count; i++) {
      inc.addConcept().setCode(String.format("A%02d", i));
    }
    return vs;
  }

  private static CodeSystem supplement(int count) {
    CodeSystem cs = new CodeSystem();
    cs.setId("icd10-supplement");
    cs.setUrl("http://example.org/fhir/CodeSystem/icd10-supplement");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.SUPPLEMENT);
    cs.setSupplements(ICD10);
    for (int i = 0; i < count; i++) {
      cs.addConcept().setCode(String.format("A%02d", i)).setDisplay("Display " + i);
    }
    return cs;
  }
}
