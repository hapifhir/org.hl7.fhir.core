package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.standalone.terminology.client.*;
import org.hl7.fhir.standalone.terminology.expansion.ValueSetExpander;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.terminology.utilities.TxDefinitionsHasher;
import org.hl7.fhir.standalone.terminology.validation.VSCheckerException;
import org.hl7.fhir.standalone.terminology.validation.ValueSetValidator;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.UUIDUtilities;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.npm.BasePackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.PackageLoadController;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatcher;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
public class BaseWorkerContextTests {

  private static final String DUMMY_URL = "http://dummyUrl";

  @Spy
  BaseWorkerContext context = new BaseWorkerContext(ModelContext.fullCoreContext()) {
    @Override
    public String getFHIRVersion() {
      return "4.0.1";
    }


    @Override
    public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri, VersionResolutionRules rules) {
      return null;
    }

    @Override
    public IResourceValidator newValidator() throws FHIRException {
      return null;
    }

    @Override
    public IPackageCacheManager packageManager() {
      return null;
    }

    @Override
    public void setPackageManager(IPackageCacheManager manager) {

    }

    @Override
    public PackageLoadController getPackageLoadController() {
      return null;
    }

    @Override
    public boolean canLoadPackages() {
      return false;
    }

    @Override
    public void cachePackage(PackageInformation packageInfo) {

    }

    @Override
    public List<String> getResourceNames() {
      return List.of();
    }

    @Override
    public int loadFromPackage(NpmPackage pi, IContextResourceLoaderN loader, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
      return 0;
    }

    @Override
    public int loadPackage(NpmPackage pi, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
      return 0;
    }

    @Override
    public int loadPackage(String idAndVer, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
      return 0;
    }

    @Override
    public int loadFromPackageAndDependencies(NpmPackage pi, IContextResourceLoaderN loader, BasePackageCacheManager pcm) throws FileNotFoundException, IOException, FHIRException {
      return 0;
    }

    @Override
    public List<String> getLoadedPackages() {
      return List.of();
    }

    @Override
    public boolean hasPackage(String id, String ver) {
      return false;
    }

    @Override
    public boolean hasPackage(PackageInformation pack) {
      return false;
    }

    @Override
    public PackageInformation getPackage(String id, String ver) {
      return null;
    }

    @Override
    public String getSpecUrl() {
      return "";
    }
  };

  @Mock
  TerminologyCache terminologyCache;

  @Mock
  ToolingClientLogger txLog;

  @Mock
  ITerminologyClientN terminologyClient;

  @Mock
  CacheToken cacheToken;

  ValidationResult cachedValidationResult = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyMessageForCached", List.of());

  ValidationResult createdValidationResult = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyMessageForCreated", List.of());

  @Mock
  ValueSetExpansionOutcome expectedExpansionResult;

  @Mock
  ValueSetValidator valueSetCheckerSimple;

  @Mock
  ValueSetExpander valueSetExpanderSimple;

  @Mock
  Parameters pIn;

  @Mock
  Parameters expParameters;

  public static final TerminologyCapabilities terminologyCapabilities = new TerminologyCapabilities();
  static {  terminologyCapabilities.getExpansion().setParameterList(Arrays.asList());}

  public static final CapabilityStatement.CapabilityStatementSoftwareComponent software = new CapabilityStatement.CapabilityStatementSoftwareComponent();
  static { software.setVersion("dummyVersion"); }

  public static final CapabilityStatement capabilitiesStatement = new CapabilityStatement();
  static { capabilitiesStatement.setSoftware(software);}

  private final static Parameters pInWithDependentResources = new Parameters();
  static {
    pInWithDependentResources.addParameter("includeDefinition", false);
    pInWithDependentResources.addParameter("excludeNester", false);
    pInWithDependentResources.addParameter("incomplete-ok", true);
  }

  public static class ValueSetMatcher implements ArgumentMatcher<ValueSet> {

    private final ValueSet left;

    ValueSetMatcher(ValueSet left) {
      this.left = left;
    }

    @Override
    public boolean matches(ValueSet right) {
      return left.getStatus().equals(right.getStatus())
        && left.getCompose().equalsDeep(right.getCompose());
    }
  }

  public static class ExpansionOptionsMatcher implements ArgumentMatcher<ExpansionOptions> {

    private final ExpansionOptions left;

    ExpansionOptionsMatcher(ExpansionOptions left) {
      this.left = left;
    }

    @Override
    public boolean matches(ExpansionOptions right) {
      return left.isHierarchical() == right.isHierarchical()
        && left.isIncompleteOk() == right.isIncompleteOk()
        && left.getMaxCount() == right.getMaxCount()
        && left.isCacheOk() == right.isCacheOk()
        && (left.hasLanguage()
        ? left.getLanguage().equals(right.getLanguage())
        : !right.hasLanguage());
    }
  }

  public static class CodingMatcher implements ArgumentMatcher<Coding> {
    final private Coding left;

    CodingMatcher(Coding left) { this.left = left; }

    public boolean matches(Coding right) {
      return left.equalsShallow(right);
    }
  }

  /** The context validates a copy of the CodeableConcept it's given, so it's matched by content */
  public static class CodeableConceptMatcher implements ArgumentMatcher<CodeableConcept> {
    private final CodeableConcept left;

    CodeableConceptMatcher(CodeableConcept left) { this.left = left; }

    @Override
    public boolean matches(CodeableConcept right) {
      return right != null && left.equalsDeep(right);
    }
  }

  public static class ParametersMatcher implements ArgumentMatcher<Parameters> {
    final private Parameters left;

    ParametersMatcher(Parameters left) {
      this.left = left;
    }

    @Override
    public boolean matches(Parameters right) {
      return left.equalsShallow(right);
    }
  }

  public static class TerminologyClientContextMatcher implements ArgumentMatcher<TerminologyClientContext> {

    final private TerminologyClientContext left;

    TerminologyClientContextMatcher(TerminologyClientContext left) {
      this.left = left;
    }

    @Override
    public boolean matches(TerminologyClientContext argument) {
      return left.getAddress().equals(argument.getAddress());
    }
  }

  @BeforeEach
  public void beforeEach() throws IOException {
    // the definitions that go in the cache key (see TxDefinitionsHasher)
    Mockito.lenient().doReturn("digest").when(terminologyCache).contentDigest(any());

    Mockito.doReturn(DUMMY_URL).when(terminologyClient).getAddress();
    context.initTxCache(terminologyCache);
    context.setExpansionParameters(new AtomicReference<>(expParameters));
    context.getTerminologyClientManager().setMasterClient(terminologyClient, null);
    context.setTxLog(txLog);
  }

  public BaseWorkerContextTests() throws IOException {
  }

  private BaseWorkerContext getBaseWorkerContext() throws IOException {
    BaseWorkerContext baseWorkerContext = new BaseWorkerContext(ModelContext.fullCoreContext()) {
      @Override
      public String getFHIRVersion() {
        return null;
      }

      @Override
      public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri, VersionResolutionRules rules) {
        return null;
      }

      @Override
      public IPackageCacheManager packageManager() {
        return null;
      }

      @Override
      public void setPackageManager(IPackageCacheManager manager) {

      }

      @Override
      public PackageLoadController getPackageLoadController() {
        return null;
      }

      @Override
      public boolean canLoadPackages() {
        return false;
      }

      @Override
      public void cachePackage(PackageInformation packageInfo) {

      }

      @Override
      public List<String> getResourceNames() {
        return null;
      }

      @Override
      public int loadFromPackage(NpmPackage pi, IContextResourceLoaderN loader, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
        return 0;
      }

      @Override
      public int loadPackage(NpmPackage pi, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
        return 0;
      }

      @Override
      public int loadPackage(String idAndVer, boolean isMaster) throws FileNotFoundException, IOException, FHIRException {
        return 0;
      }

      @Override
      public int loadFromPackageAndDependencies(NpmPackage pi, IContextResourceLoaderN loader, BasePackageCacheManager pcm) throws FileNotFoundException, IOException, FHIRException {
        return 0;
      }

      @Override
      public List<String> getLoadedPackages() {
        return List.of();
      }

      @Override
      public boolean hasPackage(String id, String ver) {
        return false;
      }

      @Override
      public boolean hasPackage(PackageInformation pack) {
        return false;
      }

      @Override
      public PackageInformation getPackage(String id, String ver) {
        return null;
      }

      @Override
      public String getSpecUrl() {
        return null;
      }

      @Override
      public <T extends Resource> List<T> fetchResourceVersions(Class<T> class_, String url) {
        return new ArrayList<>();
      }

      @Override
      public IResourceValidator newValidator() throws FHIRException {
        return null;
      }

    };
    baseWorkerContext.setExpansionParameters(new AtomicReference<>(new Parameters()));
    return baseWorkerContext;
  }

  @Test
  public void testAddServerValidationParametersDisplayWarning() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();
    Parameters pin = new Parameters();
    baseWorkerContext.addServerValidationParameters(null, baseWorkerContext.getTxClientManager().getMaster(), new ValueSet(), pin, new ValidationOptions(FhirPublication.fromCode(baseWorkerContext.getFHIRVersion())).setDisplayWarningMode(true));
    assertEquals("lenient-display-validation", pin.getParameter("mode").getValue().primitiveValue());
  }

  @Test
  public void testAddServerValidationParametersVsAsUrl() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();
    Parameters pin = new Parameters();
    baseWorkerContext.addServerValidationParameters(null, baseWorkerContext.getTxClientManager().getMaster(), new ValueSet().setUrl("http://dummy.org/vs"), pin, new ValidationOptions(FhirPublication.fromCode(baseWorkerContext.getFHIRVersion())).setVsAsUrl(true));
    assertEquals("uri", pin.getParameter("url").getValue().fhirType());
    assertEquals("http://dummy.org/vs", pin.getParameter("url").getValue().primitiveValue());
  }

  @Test
  public void testAddServerValidationParametersDisplayError() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();

    Parameters pin = new Parameters();
    baseWorkerContext.addServerValidationParameters(null, baseWorkerContext.getTxClientManager().getMaster(), new ValueSet(), pin, new ValidationOptions(FhirPublication.fromCode(baseWorkerContext.getFHIRVersion())));
    assertNull(pin.getParameter("mode"));
  }

  @Test
  public void testValidateCodingWithCache() throws IOException {
    ValidationOptions validationOptions = new ValidationOptions(FhirPublication.R5).withGuessSystem().withVersionFlexible(false);
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding();
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(validationOptions, coding, valueSet, expParameters, "Coding");
    Mockito.doReturn(cachedValidationResult).when(terminologyCache).getValidation(cacheToken);

    ValidationContextCarrier ctxt = mock(ValidationContextCarrier.class);

    ValidationResult actualValidationResult = context.validateCode(validationOptions, coding, valueSet, ctxt);

    assertEquals(cachedValidationResult, actualValidationResult);

    Mockito.verify(valueSetCheckerSimple, times(0)).validateCode("Coding", coding);
    Mockito.verify(terminologyCache).getValidation(cacheToken);
    Mockito.verify(terminologyCache, times(0)).cacheValidation(any(), any(), anyBoolean());
  }

  @Test
  public void testValidateCodingWithValueSetChecker() throws IOException {
    ValidationOptions validationOptions = new ValidationOptions(FhirPublication.R5).withGuessSystem().withVersionFlexible(false);
    ValueSet valueSet = new ValueSet();
    valueSet.setUrl(UUIDUtilities.makeUuidUrn());
    Coding coding = new Coding();
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(validationOptions, coding, valueSet, expParameters, "Coding");

    Mockito.doReturn(valueSetCheckerSimple).when(context).constructValueSetCheckerSimple(any(), any(), any());
    Mockito.doReturn(createdValidationResult).when(valueSetCheckerSimple).validateCode(eq("Coding"), any(Coding.class));

    ValidationContextCarrier ctxt = mock(ValidationContextCarrier.class);

    ValidationResult actualValidationResult = context.validateCode(validationOptions, coding, valueSet, ctxt);

    assertEquals(createdValidationResult, actualValidationResult);

    Mockito.verify(valueSetCheckerSimple).validateCode(eq("Coding"), argThat(new CodingMatcher(coding)));
    Mockito.verify(terminologyCache).getValidation(cacheToken);
    Mockito.verify(terminologyCache).cacheValidation(eq(cacheToken), same(createdValidationResult),eq(false));

  }


  @Test
  public void testValidateCodingWithServer() throws IOException {
    ValidationOptions validationOptions = new ValidationOptions(FhirPublication.R5).withGuessSystem().withVersionFlexible(false).withNoClient();
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding();
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(validationOptions, coding, valueSet, expParameters, "Coding");
    Mockito.doReturn(pIn).when(context).constructParameters(validationOptions, coding);

    TerminologyClientContext terminologyClientContext = context.getTxClientManager().getMaster();

    Mockito.doReturn(createdValidationResult).when(context).validateOnServer2(same(terminologyClientContext), same(valueSet), same(pIn), same(validationOptions), eq(Collections.emptySet()));

    ValidationContextCarrier ctxt = mock(ValidationContextCarrier.class);

    ValidationResult actualValidationResult = context.validateCode(validationOptions, coding, valueSet, ctxt);

    assertEquals(createdValidationResult, actualValidationResult);

    Mockito.verify(valueSetCheckerSimple, times(0)).validateCode("Coding", coding);
    Mockito.verify(terminologyCache).getValidation(cacheToken);
    Mockito.verify(terminologyCache).cacheValidation(eq(cacheToken), same(createdValidationResult),eq(true));
  }

  private static final String UNKNOWN_SYSTEM = "http://example.org/unknown-system";

  /**
   * Set up a code from a system that neither the context nor the server knows, as the renderers ask
   * for displays: no value set, and the local check throws to the server
   */
  private ValidationOptions setUpUnknownSystem() {
    ValidationOptions validationOptions = new ValidationOptions(FhirPublication.R5);
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(validationOptions), any(Coding.class), isNull(), any(), eq("Coding"));
    Mockito.doReturn(valueSetCheckerSimple).when(context).constructValueSetCheckerSimple(any(), isNull(), any());
    AtomicReference<Set<String>> unknownSystems = new AtomicReference<>();
    Mockito.doAnswer(inv -> {
      unknownSystems.set(inv.getArgument(0));
      return null;
    }).when(valueSetCheckerSimple).setUnknownSystems(any());
    Mockito.doAnswer(inv -> {
      unknownSystems.get().add(UNKNOWN_SYSTEM);
      throw new VSCheckerException("A definition for CodeSystem '" + UNKNOWN_SYSTEM + "' could not be found, so the code cannot be validated", new ArrayList<>(), TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
    }).when(valueSetCheckerSimple).validateCode(eq("Coding"), any(Coding.class));
    return validationOptions;
  }

  private static ValidationResult unknownSystemAnswer() {
    ValidationResult res = new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "A definition for CodeSystem '" + UNKNOWN_SYSTEM + "' could not be found", TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, new ArrayList<>());
    res.setUnknownSystems(new HashSet<>(Set.of(UNKNOWN_SYSTEM)));
    return res;
  }

  /**
   * That the server doesn't support a code system is remembered like any other failure: until a server loses its
   * cache, or for the failure memory. Before, the server was never asked about the code system again
   */
  @Test
  void unknownCodeSystemIsAskedAboutAgainAfterAWhile() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());

    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "b", null), null, null);
    Mockito.verify(context, times(1)).validateOnServer2(any(), isNull(), any(), any(), any());

    context.getTxClientManager().serverCacheLost();
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "c", null), null, null);
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "d", null), null, null);
    Mockito.verify(context, times(2)).validateOnServer2(any(), isNull(), any(), any(), any());

    context.getTxClientManager().setFailureMemoryMs(0); // too old now
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "e", null), null, null);
    Mockito.verify(context, times(3)).validateOnServer2(any(), isNull(), any(), any(), any());
  }

  @Test
  void unknownCodeSystemIsOnlyAskedAboutOnce() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());

    ValidationResult first = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);
    ValidationResult second = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "b", null), null, null);
    ValidationResult third = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);

    Mockito.verify(context, times(1)).validateOnServer2(any(), isNull(), any(), any(), any());
    // the local warning, as without the shortcut
    String localWarning = "A definition for CodeSystem '" + UNKNOWN_SYSTEM + "' could not be found, so the code cannot be validated";
    assertEquals(localWarning, first.getMessage());
    assertEquals("Local Warning: " + localWarning + ". Server Error: " + localWarning, first.getDiagnostics());
    for (ValidationResult res : List.of(first, second, third)) {
      assertEquals(ValidationMessage.IssueSeverity.WARNING, res.getSeverity());
      assertEquals(first.getMessage(), res.getMessage());
      assertEquals(first.getDiagnostics(), res.getDiagnostics());
      assertNull(res.getErrorClass());
    }
    // the answer is held for this run only: it isn't put in the terminology cache
    Mockito.verify(terminologyCache, times(0)).cacheValidation(any(), any(), anyBoolean());
  }

  @Test
  void failedRequestAboutUnknownCodeSystemIsAskedAgain() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doThrow(new FHIRException("Read timed out")).doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());

    ValidationResult failed = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, failed.getErrorClass());
    ValidationResult answered = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "b", null), null, null);
    assertEquals(ValidationMessage.IssueSeverity.WARNING, answered.getSeverity());
    Mockito.verify(context, times(2)).validateOnServer2(any(), isNull(), any(), any(), any());

    // the real answer is remembered
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "c", null), null, null);
    Mockito.verify(context, times(2)).validateOnServer2(any(), isNull(), any(), any(), any());
  }

  @Test
  void unknownCodeSystemIsAskedAgainForAVersion() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null).setVersion("1.0"), null, null);

    Mockito.verify(context, times(2)).validateOnServer2(any(), isNull(), any(), any(), any());
  }

  private ValueSet unknownSystemValueSet(ValidationOptions validationOptions, ValueSetValidator checker) {
    ValueSet valueSet = new ValueSet();
    valueSet.setUrl("http://example.org/vs");
    valueSet.getCompose().addInclude().setSystem(UNKNOWN_SYSTEM);
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(validationOptions), any(Coding.class), same(valueSet), any(), eq("Coding"));
    Mockito.doReturn(checker).when(context).constructValueSetCheckerSimple(any(), same(valueSet), any());
    return valueSet;
  }

  @Test
  void unknownCodeSystemWithAValueSetKeepsTheError() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);

    ValueSet valueSet = unknownSystemValueSet(validationOptions, valueSetCheckerSimple);
    ValidationResult res = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "b", null), valueSet, null);

    assertEquals(ValidationMessage.IssueSeverity.ERROR, res.getSeverity());
    assertEquals(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, res.getErrorClass());
    Mockito.verify(context, Mockito.never()).validateOnServer2(any(), same(valueSet), any(), any(), any());
  }

  @Test
  void unknownCodeSystemWithoutALocalCheckKeepsTheError() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), isNull(), any(), any(), any());
    context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), null, null);

    // no local check, so no local warning to give
    ValidationOptions noClient = validationOptions.withNoClient();
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(noClient), any(Coding.class), isNull(), any(), eq("Coding"));
    ValidationResult res = context.validateCode(noClient, new Coding(UNKNOWN_SYSTEM, "b", null), null, null);

    assertEquals(ValidationMessage.IssueSeverity.ERROR, res.getSeverity());
    assertEquals(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, res.getErrorClass());
    Mockito.verify(context, times(1)).validateOnServer2(any(), isNull(), any(), any(), any());
  }

  @Test
  void unknownCodeSystemFirstSeenWithAValueSetGetsTheWarningWithoutOne() throws IOException {
    ValidationOptions validationOptions = setUpUnknownSystem();
    // checked against a value set first: the local check hands it to the server, which doesn't know the
    // system, so the system is recorded as unsupported
    ValueSetValidator valueSetChecker = Mockito.mock(ValueSetValidator.class);
    Mockito.doThrow(new FHIRException(ValueSetValidator.NO_TRY_THE_SERVER)).when(valueSetChecker).validateCode(eq("Coding"), any(Coding.class));
    ValueSet valueSet = unknownSystemValueSet(validationOptions, valueSetChecker);
    Mockito.doReturn(unknownSystemAnswer()).when(context).validateOnServer2(any(), same(valueSet), any(), any(), any());
    ValidationResult withValueSet = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "a", null), valueSet, null);
    assertEquals(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, withValueSet.getErrorClass());

    // then against no value set: the warning the server would have given, without asking it
    ValidationResult res = context.validateCode(validationOptions, new Coding(UNKNOWN_SYSTEM, "b", null), null, null);

    String localWarning = "A definition for CodeSystem '" + UNKNOWN_SYSTEM + "' could not be found, so the code cannot be validated";
    assertEquals(ValidationMessage.IssueSeverity.WARNING, res.getSeverity());
    assertEquals(localWarning, res.getMessage());
    assertEquals("Local Warning: " + localWarning + ". Server Error: " + localWarning, res.getDiagnostics());
    assertNull(res.getErrorClass());
    Mockito.verify(context, Mockito.never()).validateOnServer2(any(), isNull(), any(), any(), any());
  }

  @Test
  public void testValidateCodableConceptWithCache() throws IOException {
    CodeableConcept codeableConcept = new CodeableConcept();
    ValueSet valueSet = new ValueSet();

    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(CacheTestUtils.validationOptions), argThat(new CodeableConceptMatcher(codeableConcept)), same(valueSet), same(expParameters));
    Mockito.doReturn(cachedValidationResult).when(terminologyCache).getValidation(cacheToken);

    ValidationResult actualValidationResult = context.validateCode(CacheTestUtils.validationOptions, codeableConcept, valueSet);
    assertEquals(cachedValidationResult, actualValidationResult);

    Mockito.verify(valueSetCheckerSimple, times(0)).validateCode(eq("CodeableConcept"), any(CodeableConcept.class));
    Mockito.verify(terminologyCache).getValidation(cacheToken);
    Mockito.verify(terminologyCache, times(0)).cacheValidation(any(), any(), anyBoolean());
  }

  @Test
  public void testValidateCodableConceptWithValueSetChecker() throws IOException {
    Mockito.doReturn(valueSetCheckerSimple).when(context).constructValueSetCheckerSimple(any(), any());
    Mockito.doReturn(createdValidationResult).when(valueSetCheckerSimple).validateCode(eq("CodeableConcept"),any(CodeableConcept.class));

    CodeableConcept codeableConcept = new CodeableConcept();
    ValueSet valueSet = new ValueSet();
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(CacheTestUtils.validationOptions), argThat(new CodeableConceptMatcher(codeableConcept)), same(valueSet), same(expParameters));

    ValidationResult validationResultB = context.validateCode(CacheTestUtils.validationOptions, codeableConcept, valueSet);
    assertEquals(createdValidationResult, validationResultB);

    // the validator writes to what it's given, so it gets a copy, and not what the caller passed
    Mockito.verify(valueSetCheckerSimple).validateCode(eq("CodeableConcept"), argThat((CodeableConcept c) -> c != codeableConcept && c.equalsDeep(codeableConcept)));
    Mockito.verify(terminologyCache).cacheValidation(eq(cacheToken), same(createdValidationResult), eq(false));
    Mockito.verify(context, times(0)).validateOnServer2(any(), any(), any(), any(), any());
  }


  @Test
  public void testValidateCodeableConceptWithServer() throws IOException {

    CodeableConcept codeableConcept = new CodeableConcept();
    ValueSet valueSet = new ValueSet();

    ValidationOptions validationOptions = CacheTestUtils.validationOptions.withNoClient();
    Mockito.doReturn(pIn).when(context).constructParameters(same(validationOptions), argThat(new CodeableConceptMatcher(codeableConcept)));

    TerminologyClientContext terminologyClientContext = context.getTxClientManager().getMaster();

    Mockito.doReturn(createdValidationResult).when(context).validateOnServer2(same(terminologyClientContext), same(valueSet), same(pIn),same(validationOptions), eq(Collections.emptySet()));
    Mockito.doReturn(cacheToken).when(terminologyCache).generateValidationToken(same(validationOptions), argThat(new CodeableConceptMatcher(codeableConcept)), same(valueSet), same(expParameters));

    ValidationResult validationResultB = context.validateCode(validationOptions, codeableConcept, valueSet);

    assertSame(createdValidationResult, validationResultB);

    Mockito.verify(valueSetCheckerSimple, times(0)).validateCode(eq("CodeableConcept"), any(CodeableConcept.class));
    Mockito.verify(terminologyCache).cacheValidation(eq(cacheToken), same(createdValidationResult), eq(true));
    Mockito.verify(context).validateOnServer2(same(terminologyClientContext), same(valueSet), same(pIn), same(validationOptions), eq(Collections.emptySet()));
  }

  @Test
  public void testExpandValueSetWithCache() throws IOException {

    ValueSet.ConceptSetComponent inc = new ValueSet.ConceptSetComponent();

    ValueSet vs = new ValueSet();
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.setCompose(new ValueSet.ValueSetComposeComponent());
    vs.getCompose().setInactive(true);
    vs.getCompose().getIncludeList().add(inc);

    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true);


    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(argThat(new ValueSetMatcher(vs)), argThat(new ExpansionOptionsMatcher(opt)));
    Mockito.doReturn(expectedExpansionResult).when(terminologyCache).getExpansion(cacheToken);

    ValueSetExpansionOutcome actualExpansionResult = context.expandVS(null, inc, true, false);

    assertEquals(expectedExpansionResult, actualExpansionResult);

    Mockito.verify(terminologyCache).getExpansion(cacheToken);
    Mockito.verify(terminologyCache, times(0)).cacheExpansion(any(), any(), anyBoolean());
    Mockito.verify(terminologyClient, times(0)).expandValueset(any(), any());
  }

  @Test
  public void testExpandValueSetWithClient() throws IOException {

    ValueSet.ConceptSetComponent inc = new ValueSet.ConceptSetComponent();

    ValueSet vs = new ValueSet();
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.setCompose(new ValueSet.ValueSetComposeComponent());
    vs.getCompose().setInactive(true);
    vs.getCompose().getIncludeList().add(inc);
    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true);


    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(argThat(new ValueSetMatcher(vs)),argThat(new ExpansionOptionsMatcher(opt)));

    TerminologyClientContext terminologyClientContext = context.getTxClientManager().getMaster();

    Mockito.doReturn(expParameters).when(context).constructParameters(any(), argThat(new TerminologyClientContextMatcher(terminologyClientContext)),argThat(new ValueSetMatcher(vs)), eq(true));

    ValueSet expectedValueSet = new ValueSet();

    Mockito.doReturn(expectedValueSet).when(terminologyClient).expandValueset(argThat(new ValueSetMatcher(vs)),
      argThat(new ParametersMatcher(pInWithDependentResources)));

    ValueSetExpansionOutcome actualExpansionResult = context.expandVS(null, inc, true, false);

    assertEquals(expectedValueSet, actualExpansionResult.getValueset());

    Mockito.verify(terminologyCache).getExpansion(cacheToken);
    Mockito.verify(terminologyCache).cacheExpansion(cacheToken, actualExpansionResult,true);
  }

  @Test
  void testExpandValueSetDeprecated() {
    assertDoesNotThrow(() -> {

      ValueSet vs = new ValueSet();
      vs.setUrl(DUMMY_URL);

      //This is the ExpansionOptions as it should be generated for the deprecated method
      ExpansionOptions opt = new ExpansionOptions().withHierarchical(true).withCacheOk(true).withIncompleteOk(true).withMaxCount(0);

      //This is the actual test. The ExpansionOptions generated should match the one above, and the rest of the test
      //should then be able to run without exception.
      Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(same(vs), argThat(new ExpansionOptionsMatcher(opt)), any(Parameters.class));
      Mockito.doReturn(expectedExpansionResult).when(terminologyCache).getExpansion(cacheToken);

      Parameters pIn = new Parameters();

      context.expandVS(vs, true, true, true, pIn);
    });

  }


  @Test
  public void testExpandValueSetWithOptionsWithCache() throws IOException {

    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true).withCacheOk(true);

    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(eq(vs), eq(opt), any(Parameters.class));
    Mockito.doReturn(expectedExpansionResult).when(terminologyCache).getExpansion(cacheToken);

    Parameters pIn = new Parameters();

    ValueSetExpansionOutcome actualExpansionResult = context.expandVS(opt, vs, pIn, false);

    assertEquals(expectedExpansionResult, actualExpansionResult);

    Mockito.verify(terminologyCache).getExpansion(cacheToken);
    Mockito.verify(terminologyCache, times(0)).cacheExpansion(any(), any(), anyBoolean());
    Mockito.verify(terminologyClient, times(0)).expandValueset(any(), any());
  }

  private static class ValidationOptionsFhirPublicationMatcher implements ArgumentMatcher<ValidationOptions> {

    final FhirPublication fhirPublication;

    ValidationOptionsFhirPublicationMatcher(FhirPublication fhirPublication) {
      this.fhirPublication = fhirPublication;
    }
    @Override
    public boolean matches(ValidationOptions argument) {
      return fhirPublication.toCode().equals(argument.getFhirVersion().toCode());
    }
  }

  @Test
  public void testExpandValueSetWithOptionsWithValueSetExpanderSimple() throws IOException {

    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true).withCacheOk(true);

    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(eq(vs), eq(opt), any(Parameters.class));

    Parameters pIn = new Parameters();

    Mockito.doReturn(vs).when(expectedExpansionResult).getValueset();

    Mockito.doReturn(expectedExpansionResult).when(valueSetExpanderSimple).expand(eq(vs),
      argThat(new ParametersMatcher(pInWithDependentResources)));

    Mockito.doReturn(valueSetExpanderSimple).when(context).constructValueSetExpanderSimple(argThat(new ValidationOptionsFhirPublicationMatcher(vs.getFHIRPublicationVersion())));

    ValueSetExpansionOutcome actualExpansionResult = context.expandVS(opt, vs, pIn, false);

    assertEquals(expectedExpansionResult, actualExpansionResult);

    Mockito.verify(terminologyCache).getExpansion(cacheToken);
    Mockito.verify(terminologyCache).cacheExpansion(cacheToken, actualExpansionResult, false);
    Mockito.verify(terminologyClient, times(0)).expandValueset(any(), any());
  }

  @Test
  public void testExpandValueSetWithOptionsWithClient() throws IOException {

    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true).withCacheOk(true);

    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(eq(vs), eq(opt), any(Parameters.class));

    Parameters pIn = new Parameters();

    ValueSet expectedValueSet = new ValueSet();
    expectedValueSet.setUrl("dummyUrl2");

    Mockito.doReturn(expectedExpansionResult).when(valueSetExpanderSimple).expand(eq(vs),
      argThat(new ParametersMatcher(pInWithDependentResources)));

    Mockito.doReturn(valueSetExpanderSimple).when(context).constructValueSetExpanderSimple(argThat(new ValidationOptionsFhirPublicationMatcher(vs.getFHIRPublicationVersion())));

    Mockito.doReturn(expectedValueSet).when(terminologyClient).expandValueset(eq(vs), argThat(new ParametersMatcher(pInWithDependentResources)));

    ValueSetExpansionOutcome actualExpansionResult = context.expandVS(opt, vs, pIn, false);

    assertEquals(expectedValueSet, actualExpansionResult.getValueset());

    Mockito.verify(terminologyCache).getExpansion(cacheToken);
    Mockito.verify(terminologyCache).cacheExpansion(cacheToken, actualExpansionResult, true);
  }

  @Test
  void unloadKeepsTheDefinitions() {
    String url = "http://example.org/cs/unload";
    CodeSystem cs = codeSystem(url, "1.0.0", "a");
    String otherUrl = "http://example.org/ActivityDefinition/unload";
    ActivityDefinition other = new ActivityDefinition(); // a resource of a type that no manager holds
    other.setId("a1");
    other.setUrl(otherUrl);
    context.cacheResource(cs);
    context.cacheResource(other);
    assertEquals(1, context.fetchResourceVersions(Resource.class, url).size());
    assertEquals(1, context.fetchResourceVersions(Resource.class, otherUrl).size());

    context.unload();
    // the definitions can still be fetched: from the managers, and from the index across them
    assertEquals(1, context.fetchResourceVersions(Resource.class, url).size());
    assertSame(cs, context.fetchResource(CodeSystem.class, url));
    assertEquals(1, context.fetchResourceVersions(Resource.class, otherUrl).size());
    assertFalse(context.fetchResourcesByType(CodeSystem.class).isEmpty());
  }

  private static CodeSystem codeSystem(String url, String display) {
    CodeSystem cs = new CodeSystem();
    cs.setId(Integer.toHexString(url.hashCode()));
    cs.setUrl(url);
    cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("a").setDisplay(display);
    return cs;
  }

  /** with an id of its own: dropResource drops everything with the id */
  private static CodeSystem codeSystem(String url, String version, String display) {
    CodeSystem cs = codeSystem(url, display);
    cs.setId(cs.getIdBase() + "-" + version);
    cs.setVersion(version);
    return cs;
  }

  private static CodeSystem supplement(String url, String supplements, String display) {
    CodeSystem supp = codeSystem(url, display);
    supp.setContent(Enumerations.CodeSystemContentMode.SUPPLEMENT);
    supp.setSupplements(supplements);
    return supp;
  }

  /** loads this one instead of what has its url and version */
  private void reload(CodeSystem was, CodeSystem now) {
    context.dropResource(was);
    context.cacheResource(now);
  }

  @Test
  void testDefinitionsFollowImports() throws IOException {
    // vs imports a, a imports b, and b imports a again
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.getCompose().addExclude().addValueSet("http://example.org/a");
    ValueSet a = new ValueSet();
    a.setUrl("http://example.org/a");
    a.getCompose().addInclude().addValueSet("http://example.org/b");
    ValueSet b = new ValueSet();
    b.setUrl("http://example.org/b");
    b.getCompose().addInclude().addValueSet("http://example.org/a");
    b.getCompose().addInclude().setSystem("http://example.org/cs");
    b.getCompose().addInclude().setSystem("http://snomed.info/sct");
    CodeSystem cs = codeSystem("http://example.org/cs", "A");
    context.cacheResource(a);
    context.cacheResource(b);
    context.cacheResource(cs);
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String before = hasher.hash(vs, false, List.of(), null);

    // a code system without its content says nothing about the answer
    CodeSystem stub = codeSystem("http://snomed.info/sct", null);
    stub.setContent(Enumerations.CodeSystemContentMode.NOTPRESENT);
    context.cacheResource(stub);
    // nor does one that nothing uses
    context.cacheResource(codeSystem("http://example.org/other", "A"));
    assertEquals(before, hasher.hash(vs, false, List.of(), null));

    reload(cs, codeSystem("http://example.org/cs", "A changed"));
    assertNotEquals(before, hasher.hash(vs, false, List.of(), null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"system-version", "force-system-version", "check-system-version", "default-system-version"})
  void testDefinitionsHaveThePinnedVersion(String param) throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = new ValueSet();
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    Parameters p = new Parameters();
    p.addParameter(param, new CanonicalType("http://example.org/cs|1.0"));
    context.cacheResource(codeSystem("http://example.org/cs", "A").setVersion("2.0"));
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String plain = hasher.hash(vs, false, List.of(), null);
    String pinned = hasher.hash(vs, false, List.of(), p);

    context.cacheResource(codeSystem("http://example.org/cs", "A").setVersion("1.0"));
    assertEquals(plain, hasher.hash(vs, false, List.of(), null));
    assertNotEquals(pinned, hasher.hash(vs, false, List.of(), p));
  }

  @Test
  void testDefinitionsHaveThePinnedImport() throws IOException {
    // the local expander imports the version default-valueset-version pins the ValueSet to; a pin without a value is
    // left to the expansion to report
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = new ValueSet();
    vs.getCompose().addInclude().addValueSet("http://example.org/b");
    ValueSet b = new ValueSet();
    b.setUrl("http://example.org/b");
    b.setVersion("2");
    b.getCompose().addInclude().setSystem("http://example.org/cs");
    context.cacheResource(b);
    Parameters p = new Parameters();
    p.addParameter().setName("default-valueset-version");
    p.addParameter("default-valueset-version", new CanonicalType("http://example.org/b|1"));
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String plain = hasher.hash(vs, false, List.of(), null);
    String pinned = hasher.hash(vs, false, List.of(), p);

    ValueSet b1 = b.copy(Base.COPY_DATA);
    b1.setVersion("1");
    b1.getCompose().getIncludeFirstRep().addConcept().setCode("a");
    context.cacheResource(b1);
    assertEquals(plain, hasher.hash(vs, false, List.of(), null));
    assertNotEquals(pinned, hasher.hash(vs, false, List.of(), p));
  }

  @Test
  void testDefinitionsHaveTheCodeSystemOfTheCoding() throws IOException {
    // the code is checked against its code system, whether or not the ValueSet names it
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    List<Coding> codings = List.of(new Coding(null, "a", null), new Coding("http://example.org/cs", "a", null));
    assertEquals("", hasher.hash(null, false, codings, null), "nothing is known here");
    CodeSystem cs = codeSystem("http://example.org/cs", "A");
    context.cacheResource(cs);
    String before = hasher.hash(null, false, codings, null);
    assertNotEquals("", before);
    reload(cs, codeSystem("http://example.org/cs", "A changed"));
    assertNotEquals(before, hasher.hash(null, false, codings, null));
    assertEquals("", hasher.hash(null, false, List.of(new Coding("http://example.org/other", "a", null)), null));
  }

  private ValueSetExpansionOutcome lookUp(TerminologyCache cache, ValueSet vs) {
    return cache.getExpansion(expansionToken(cache, vs));
  }

  /** a new token each time, as the context makes one for each request */
  private CacheToken expansionToken(TerminologyCache cache, ValueSet vs) {
    CacheToken token = cache.generateExpandToken(vs, new ExpansionOptions().withHierarchical(true));
    cache.addDefinitions(token, () -> new TxDefinitionsHasher(context).hash(vs, false, List.of(), null));
    return token;
  }

  private void storeExpansion(TerminologyCache cache, ValueSet vs) {
    cache.cacheExpansion(expansionToken(cache, vs), new ValueSetExpansionOutcome(vs.copy(Base.COPY_DATA)), true);
  }

  private static CodeSystem globalSupplement(String url, String supplements, String display) {
    CodeSystem supp = supplement(url, supplements, display);
    supp.addExtension(ExtensionDefinitions.EXT_SUPPL_TYPE, new CodeType("lang-pack"));
    supp.addExtension(ExtensionDefinitions.EXT_SUPPL_GLOBAL, new BooleanType(true));
    return supp;
  }

  /** the definitions an answer depends on are in its key: a different one misses, and the same one again hits */
  @Test
  void testAChangedCodeSystemOrSupplementIsADifferentKey() throws IOException {
    TerminologyCache cache = new TerminologyCache(new Object(), null, context);
    context.initTxCache(cache);
    context.setAllowLoadingDuplicates(true);
    CodeSystem cs = codeSystem("http://example.org/cs", "A");
    context.cacheResource(cs);
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.setVersion("1");
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    storeExpansion(cache, vs);
    assertNotNull(lookUp(cache, vs));

    // loaded again, unchanged
    context.cacheResource(codeSystem("http://example.org/cs", "A"));
    assertNotNull(lookUp(cache, vs));

    // a supplement that nothing names, and that isn't global, isn't used
    context.cacheResource(supplement("http://example.org/unused", "http://example.org/cs", "A"));
    assertNotNull(lookUp(cache, vs));

    // a global supplement is
    CodeSystem supp = globalSupplement("http://example.org/supp", "http://example.org/cs", "A");
    context.cacheResource(supp);
    assertNull(lookUp(cache, vs));
    storeExpansion(cache, vs);

    // the supplement is edited, and then it goes
    context.dropResource(supp);
    CodeSystem edited = globalSupplement("http://example.org/supp", "http://example.org/cs", "A changed");
    context.cacheResource(edited);
    assertNull(lookUp(cache, vs));
    context.dropResource(edited);
    assertNotNull(lookUp(cache, vs), "the answer from before there was a supplement still holds");

    // the code system is edited, and then put back
    context.dropResource(cs);
    CodeSystem editedCs = codeSystem("http://example.org/cs", "A changed");
    context.cacheResource(editedCs);
    assertNull(lookUp(cache, vs));
    context.dropResource(editedCs);
    context.cacheResource(codeSystem("http://example.org/cs", "A"));
    assertNotNull(lookUp(cache, vs));
  }

  /** a supplement that isn't global is used when the value set, or the parameters, name it */
  @Test
  void testANamedSupplementIsInTheKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    ValueSet naming = vs.copy(Base.COPY_DATA);
    naming.setUrl(DUMMY_URL + "-naming");
    naming.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType("http://example.org/supp"));
    Parameters parameters = new Parameters();
    parameters.addParameter("useSupplement", new CanonicalType("http://example.org/supp"));
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String plain = hasher.hash(vs, false, List.of(), null);
    String named = hasher.hash(naming, false, List.of(), null);
    String inParameters = hasher.hash(vs, false, List.of(), parameters);
    assertEquals(plain, inParameters);

    context.cacheResource(supplement("http://example.org/supp", "http://example.org/cs", "A"));
    assertEquals(plain, hasher.hash(vs, false, List.of(), null));
    assertNotEquals(named, hasher.hash(naming, false, List.of(), null));
    assertNotEquals(inParameters, hasher.hash(vs, false, List.of(), parameters));
  }

  /** when an import can't be found, it isn't known what it uses, so any global supplement might matter */
  @Test
  void testAnUnknownImportHasEveryGlobalSupplementInTheKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.getCompose().addInclude().addValueSet("http://example.org/unknown");
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String before = hasher.hash(vs, false, List.of(), null);
    context.cacheResource(supplement("http://example.org/unused", "http://example.org/other", "A"));
    assertEquals(before, hasher.hash(vs, false, List.of(), null));
    context.cacheResource(globalSupplement("http://example.org/supp", "http://example.org/other", "A"));
    assertNotEquals(before, hasher.hash(vs, false, List.of(), null));
  }

  @Test
  void testAChangedValueSetIsADifferentKey() throws IOException {
    // the key of a ValueSet with a version is its url and version, so an edit that keeps the version has to be in it some other way
    TerminologyCache cache = new TerminologyCache(new Object(), null, context);
    context.initTxCache(cache);
    ValueSet vs = new ValueSet();
    vs.setId("vs");
    vs.setUrl(DUMMY_URL);
    vs.setVersion("1");
    vs.getCompose().addInclude().setSystem("http://example.org/cs").addConcept().setCode("a");
    context.cacheResource(vs);
    storeExpansion(cache, vs);

    ValueSet same = vs.copy(Base.COPY_DATA);
    same.setTitle("A new title");
    context.setAllowLoadingDuplicates(true);
    context.cacheResource(same);
    assertNotNull(lookUp(cache, same));

    ValueSet edited = vs.copy(Base.COPY_DATA);
    edited.getCompose().getIncludeFirstRep().addConcept().setCode("b");
    context.dropResource(same);
    context.cacheResource(edited);
    assertNull(lookUp(cache, edited));
  }

  /** a value set can declare expansion parameters in its compose, and the expander and the validator use them */
  private static ValueSet declare(ValueSet vs, String extensionUrl, String name, String value) {
    Extension ext = new Extension(extensionUrl);
    ext.addExtension(new Extension("name").setValue(new CodeType(name)));
    ext.addExtension(new Extension("value").setValue(new UriType(value)));
    vs.getCompose().addExtension(ext);
    return vs;
  }

  private static ValueSet valueSet(String url) {
    ValueSet vs = new ValueSet();
    vs.setId(Integer.toHexString(url.hashCode()));
    vs.setUrl(url);
    vs.setVersion("1");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    return vs;
  }

  @ParameterizedTest
  @ValueSource(strings = {"system-version", "force-system-version", "check-system-version", "default-system-version", "System-Version"})
  void testDefinitionsHaveTheVersionTheValueSetPins(String param) throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    context.cacheResource(codeSystem("http://example.org/cs", "2.0", "A"));
    CodeSystem pinnedTo = codeSystem("http://example.org/cs", "1.0", "A");
    context.cacheResource(pinnedTo);
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    ValueSet plain = valueSet(DUMMY_URL);
    plain.getCompose().addInclude().setSystem("http://example.org/cs");
    ValueSet pinned = declare(plain.copy(Base.COPY_DATA), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, param, "http://example.org/cs|1.0");
    ValueSet pinnedOld = declare(plain.copy(Base.COPY_DATA), ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD, param, "http://example.org/cs|1.0");
    // it applies to what the value set imports too
    ValueSet importing = declare(valueSet("http://example.org/importing"), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, param, "http://example.org/cs|1.0");
    importing.getCompose().addInclude().addValueSet(DUMMY_URL);
    context.cacheResource(plain);
    Parameters inRequest = new Parameters();
    inRequest.addParameter(param, new CanonicalType("http://example.org/cs|1.0"));
    String plainWas = hasher.hash(plain, false, List.of(), null);
    String inRequestWas = hasher.hash(plain, false, List.of(), inRequest);
    String pinnedWas = hasher.hash(pinned, false, List.of(), null);
    String pinnedOldWas = hasher.hash(pinnedOld, false, List.of(), new Parameters());
    String importingWas = hasher.hash(importing, false, List.of(), null);

    reload(pinnedTo, codeSystem("http://example.org/cs", "1.0", "A changed"));
    assertEquals(plainWas, hasher.hash(plain, false, List.of(), null));
    assertNotEquals(inRequestWas, hasher.hash(plain, false, List.of(), inRequest));
    assertNotEquals(pinnedWas, hasher.hash(pinned, false, List.of(), null));
    assertNotEquals(pinnedOldWas, hasher.hash(pinnedOld, false, List.of(), new Parameters()));
    assertNotEquals(importingWas, hasher.hash(importing, false, List.of(), null));
  }

  @Test
  void testDefinitionsHaveTheImportTheValueSetPins() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet b1 = valueSet("http://example.org/b");
    b1.getCompose().addInclude().setSystem("http://example.org/cs");
    ValueSet b2 = b1.copy(Base.COPY_DATA);
    b2.setId("b2");
    b2.setVersion("2");
    context.cacheResource(b2);
    context.cacheResource(b1);
    ValueSet vs = declare(valueSet(DUMMY_URL), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, "default-valueset-version", "http://example.org/b|1");
    vs.getCompose().addInclude().addValueSet("http://example.org/b");
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String before = hasher.hash(vs, false, List.of(), null);
    ValueSet edited = b1.copy(Base.COPY_DATA);
    edited.getCompose().getIncludeFirstRep().addConcept().setCode("a");
    context.dropResource(b1);
    context.cacheResource(edited);
    assertNotEquals(before, hasher.hash(vs, false, List.of(), null));
  }

  /** the value set both import is looked at with the version each of them pins */
  @Test
  void testDefinitionsHaveWhatEachImporterPins() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet vs = valueSet(DUMMY_URL);
    CodeSystem[] versions = new CodeSystem[2];
    for (int i = 0; i < 2; i++) {
      String version = (i + 1) + ".0";
      versions[i] = codeSystem("http://example.org/cs", version, "A");
      context.cacheResource(versions[i]);
      ValueSet importer = declare(valueSet("http://example.org/importer" + i), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, "system-version", "http://example.org/cs|" + version);
      importer.getCompose().addInclude().addValueSet("http://example.org/shared");
      context.cacheResource(importer);
      vs.getCompose().addInclude().addValueSet(importer.getUrl());
    }
    context.cacheResource(codeSystem("http://example.org/cs", "3.0", "A"));
    ValueSet shared = valueSet("http://example.org/shared");
    shared.getCompose().addInclude().setSystem("http://example.org/cs");
    context.cacheResource(shared);
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    for (CodeSystem cs : versions) {
      String before = hasher.hash(vs, false, List.of(), null);
      reload(cs, codeSystem("http://example.org/cs", cs.getVersion(), "A changed"));
      assertNotEquals(before, hasher.hash(vs, false, List.of(), null), cs.getVersion());
    }
  }

  /** what is named by url|version, by an import, or in the parameters a value set declares, is used */
  @Test
  void testHoweverASupplementIsNamedItIsInTheKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    ValueSet byVersion = valueSet("http://example.org/by-version");
    byVersion.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType("http://example.org/supp|1"));
    byVersion.getCompose().addInclude().setSystem("http://example.org/cs");
    context.cacheResource(byVersion);
    ValueSet byImport = valueSet("http://example.org/by-import");
    byImport.getCompose().addInclude().addValueSet(byVersion.getUrl());
    ValueSet byParameter = declare(valueSet("http://example.org/by-parameter"), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, "useSupplement", "http://example.org/supp");
    byParameter.getCompose().addInclude().setSystem("http://example.org/cs");
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    List<ValueSet> all = List.of(byVersion, byImport, byParameter);
    List<String> before = new ArrayList<>();
    for (ValueSet vs : all) {
      before.add(hasher.hash(vs, false, List.of(), null));
    }
    context.cacheResource(supplement("http://example.org/supp", "http://example.org/cs", "A").setVersion("1"));
    for (int i = 0; i < all.size(); i++) {
      assertNotEquals(before.get(i), hasher.hash(all.get(i), false, List.of(), null), all.get(i).getUrl());
    }
  }

  @Test
  void testDefinitionsHaveTheVersionThatIsAskedFor() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    context.cacheResource(codeSystem("http://example.org/cs", "2.0", "A"));
    CodeSystem older = codeSystem("http://example.org/cs", "1.0", "A");
    context.cacheResource(older);
    ValueSet vs = valueSet(DUMMY_URL);
    vs.getCompose().addInclude().setSystem("http://example.org/cs").setVersion("1.0");
    List<Coding> versioned = List.of(new Coding("http://example.org/cs", "a", null).setVersion("1.0"));
    List<Coding> unversioned = List.of(new Coding("http://example.org/cs", "a", null));
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String include = hasher.hash(vs, false, List.of(), null);
    String coding = hasher.hash(null, false, versioned, null);
    String noVersion = hasher.hash(null, false, unversioned, null);
    reload(older, codeSystem("http://example.org/cs", "1.0", "A changed"));
    assertNotEquals(include, hasher.hash(vs, false, List.of(), null));
    assertNotEquals(coding, hasher.hash(null, false, versioned, null));
    assertEquals(noVersion, hasher.hash(null, false, unversioned, null));

    // a supplement to the version that is found, when no version is asked for
    context.cacheResource(globalSupplement("http://example.org/supp", "http://example.org/cs|2.0", "A"));
    assertNotEquals(noVersion, hasher.hash(null, false, unversioned, null));
  }

  /** the server's own definitions are its business: the key is the same before they are fetched and after */
  @Test
  void testWhatCameFromAServerIsNotInTheKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    CodeSystem fetched = codeSystem("http://example.org/fetched", "A");
    fetched.setUserData(UserDataNames.tx_from_server, "http://tx.example.org");
    context.cacheResource(fetched);
    assertEquals("", hasher.hash(null, false, List.of(new Coding(fetched.getUrl(), "a", null)), null));
    ValueSet external = valueSet("http://example.org/external");
    external.getCompose().addInclude().setSystem(fetched.getUrl());
    external.setUserData(UserDataNames.render_external_link, "http://tx.example.org");
    assertEquals("", hasher.hash(external, false, List.of(), null));

    // part of a code system is still content that is here
    CodeSystem fragment = codeSystem("http://example.org/fragment", "A");
    fragment.setContent(Enumerations.CodeSystemContentMode.FRAGMENT);
    context.cacheResource(fragment);
    assertNotEquals("", hasher.hash(null, false, List.of(new Coding(fragment.getUrl(), "a", null)), null));
  }

  /** if the hash depended on more than the definitions, the cache files would change from one run to the next */
  @Test
  void testTheSameDefinitionsAreAlwaysTheSameKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    context.setAllowLoadingDuplicates(true);
    CodeSystem one = globalSupplement("http://example.org/supp1", "http://example.org/cs", "one");
    CodeSystem two = globalSupplement("http://example.org/supp2", "http://example.org/cs", "two");
    context.cacheResource(codeSystem("http://example.org/cs", "A"));
    context.cacheResource(codeSystem("http://example.org/other", "A"));
    context.cacheResource(one);
    context.cacheResource(two);
    ValueSet vs = valueSet(DUMMY_URL);
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    TxDefinitionsHasher hasher = new TxDefinitionsHasher(context);
    String before = hasher.hash(vs, false, List.of(), null);

    // what was asked about the same value set before
    assertNotEquals(before, hasher.hash(vs, false, List.of(new Coding("http://example.org/other", "a", null)), null));
    assertEquals(before, hasher.hash(vs, false, List.of(), null));

    // the order things are loaded in
    context.dropResource(one);
    context.dropResource(two);
    context.cacheResource(two);
    context.cacheResource(one);
    assertEquals(before, hasher.hash(vs, false, List.of(), null));
  }

  /** what can't be loaded isn't the same as what isn't there */
  @Test
  void testADefinitionThatFailsToLoadIsInTheKey() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    ValueSet vs = valueSet(DUMMY_URL);
    vs.getCompose().addInclude().addValueSet("http://example.org/b");
    List<Coding> codings = List.of(new Coding("http://example.org/cs", "a", null));
    Mockito.doReturn(null).when(context).findTxResource(eq(ValueSet.class), eq("http://example.org/b"), any(), isNull(), any());
    String noImport = new TxDefinitionsHasher(context).hash(vs, false, List.of(), null);
    assertEquals("", new TxDefinitionsHasher(context).hash(null, false, codings, null));

    Mockito.doThrow(new FHIRException("can't be parsed")).when(context).findTxResource(eq(ValueSet.class), eq("http://example.org/b"), any(), isNull(), any());
    assertNotEquals(noImport, new TxDefinitionsHasher(context).hash(vs, false, List.of(), null));
    Mockito.doThrow(new FHIRException("can't be parsed")).when(context).fetchResource(eq(CodeSystem.class), eq("http://example.org/cs"), any(), isNull(), isNull());
    assertNotEquals("", new TxDefinitionsHasher(context).hash(null, false, codings, null));
  }

  private static SimpleWorkerContext localContext() throws IOException {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setAllowLoadingDuplicates(true);
    ctxt.setNoTerminologyServer(true);
    ctxt.setCanRunWithoutTerminology(true);
    ctxt.setCachingAllowed(true);
    Parameters parameters = new Parameters();
    parameters.addParameter("includeDesignations", true);
    ctxt.setExpansionParameters(parameters);
    ctxt.initTxCache(new TerminologyCache(new Object(), null, ctxt));
    return ctxt;
  }

  private interface Question {
    Object ask() throws Exception;
  }

  /**
   * Asks the context itself, so that each kind of request is known to have the definitions in its key: the answer is
   * the one for the definition that is loaded now. The question is asked twice first, and the caller checks that the
   * second answer came from the cache
   */
  private static void assertAnswerFollowsTheDefinition(SimpleWorkerContext ctxt, CodeSystem was, CodeSystem edited, Object answer, Object editedAnswer, Question question) throws Exception {
    ctxt.cacheResource(was);
    assertEquals(answer, question.ask());
    assertEquals(answer, question.ask());
    ctxt.dropResource(was);
    ctxt.cacheResource(edited);
    assertEquals(editedAnswer, question.ask());
  }

  /** b is a child of a, or beside it */
  private static CodeSystem hierarchy(boolean child) {
    CodeSystem cs = codeSystem("http://example.org/cs", "A");
    cs.setVersion("1.0");
    cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    cs.setHierarchyMeaning(CodeSystem.CodeSystemHierarchyMeaning.ISA);
    (child ? cs.getConceptFirstRep().addConcept() : cs.addConcept()).setCode("b").setDisplay(child ? "child" : "sibling");
    return cs;
  }

  private static ValueSet usesCs() {
    ValueSet vs = valueSet("http://example.org/uses-cs");
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    return vs;
  }

  private static String expand(SimpleWorkerContext ctxt, ValueSet vs) {
    ValueSetExpansionOutcome outcome = ctxt.expandVS(new ExpansionOptions().withCacheOk(true), vs);
    assertNotNull(outcome.getValueset(), outcome.getError());
    assertSame(outcome, ctxt.expandVS(new ExpansionOptions().withCacheOk(true), vs), "from the cache");
    StringBuilder b = new StringBuilder();
    for (ValueSet.ValueSetExpansionContainsComponent c : outcome.getValueset().getExpansion().getContainsList()) {
      b.append(c.getDisplay()).append(';');
      for (ValueSet.ConceptReferenceDesignationComponent d : c.getDesignationList()) {
        b.append(d.getValue()).append(';');
      }
    }
    return b.toString();
  }

  /** cacheOk = false leaves the cache alone altogether: the expansion isn't looked for in it, and isn't put in it either */
  @Test
  void testAnExpansionThatMayNotUseTheCacheLeavesItAlone() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ctxt.cacheResource(hierarchy(true));
    ValueSet vs = usesCs();
    ctxt.cacheResource(vs);
    ValueSetExpansionOutcome first = ctxt.expandVS(new ExpansionOptions().withCacheOk(false), vs);
    assertNotNull(first.getValueset(), first.getError());
    ValueSetExpansionOutcome second = ctxt.expandVS(new ExpansionOptions().withCacheOk(false), vs);
    assertNotSame(first, second, "worked out again");
    ValueSetExpansionOutcome third = ctxt.expandVS(new ExpansionOptions().withCacheOk(true), vs);
    assertNotSame(second, third, "the one that couldn't use the cache wasn't put in it");
    assertSame(third, ctxt.expandVS(new ExpansionOptions().withCacheOk(true), vs), "from the cache");
    assertNotSame(third, ctxt.expandVS(new ExpansionOptions().withCacheOk(false), vs), "and the cache isn't looked in");
  }

  @Test
  void testAnExpansionFollowsTheDefinition() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ValueSet vs = usesCs();
    ctxt.cacheResource(vs);
    assertAnswerFollowsTheDefinition(ctxt, hierarchy(true), hierarchy(false), "A;child;", "A;sibling;", () -> expand(ctxt, vs));
  }

  @Test
  void testACodingValidationFollowsTheDefinition() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ValueSet vs = usesCs();
    ctxt.cacheResource(vs);
    assertAnswerFollowsTheDefinition(ctxt, hierarchy(true), hierarchy(false), "child", "sibling",
      () -> ctxt.validateCode(ValidationOptions.defaults(), new Coding("http://example.org/cs", "b", null), vs).getDisplay());
    assertEquals(1, ctxt.getTxCache().getHitCount(), "the second time it was asked");
  }

  @Test
  void testACodeableConceptValidationFollowsTheDefinition() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ValueSet vs = usesCs();
    ctxt.cacheResource(vs);
    assertAnswerFollowsTheDefinition(ctxt, hierarchy(true), hierarchy(false), "child", "sibling",
      () -> ctxt.validateCode(ValidationOptions.defaults(), new CodeableConcept(new Coding("http://example.org/cs", "b", null)), vs).getDisplay());
    assertEquals(1, ctxt.getTxCache().getHitCount(), "the second time it was asked");
  }

  @Test
  void testASubsumptionFollowsTheDefinition() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    assertAnswerFollowsTheDefinition(ctxt, hierarchy(true), hierarchy(false), true, false,
      () -> ctxt.subsumes(ValidationOptions.defaults(), new Coding("http://example.org/cs", "a", null), new Coding("http://example.org/cs", "b", null)));
    assertEquals(1, ctxt.getTxCache().getHitCount(), "the second time it was asked");
  }

  /** the value set isn't here, so it isn't known what it uses, and the server is asked again when a global supplement is loaded */
  @Test
  void testAnExpansionByUrlFollowsTheGlobalSupplements() throws IOException {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    Mockito.doReturn("https://tx.example.org").when(terminologyClient).getAddress();
    context.getTerminologyClientManager().setMasterClient(terminologyClient, null);
    context.setExpansionParameters(new AtomicReference<>(new Parameters()));
    Mockito.doThrow(new EFhirClientException(404, "unknown value set", serverError(OperationOutcome.IssueType.NOTFOUND, "unknown value set"))).when(terminologyClient).expandValueset(any(), any(Parameters.class));
    ExpansionOptions options = new ExpansionOptions().withCacheOk(true);
    context.expandVS(options, DUMMY_URL);
    context.expandVS(options, DUMMY_URL);
    Mockito.verify(terminologyClient, times(1)).expandValueset(any(), any(Parameters.class));
    context.cacheResource(globalSupplement("http://example.org/supp", "http://example.org/cs", "A"));
    context.expandVS(options, DUMMY_URL);
    Mockito.verify(terminologyClient, times(2)).expandValueset(any(), any(Parameters.class));
  }

  @ParameterizedTest
  @ValueSource(strings = {"system-version", "force-system-version"})
  void testAnExpansionFollowsTheVersionTheValueSetPins(String param) throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ctxt.cacheResource(codeSystem("http://example.org/cs", "2.0", "two"));
    ValueSet vs = declare(usesCs(), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, param, "http://example.org/cs|1.0");
    ctxt.cacheResource(vs);
    CodeSystem was = codeSystem("http://example.org/cs", "1.0", "one");
    CodeSystem edited = codeSystem("http://example.org/cs", "1.0", "one, edited");
    assertAnswerFollowsTheDefinition(ctxt, was, edited, "one;", "one, edited;", () -> expand(ctxt, vs));
  }

  @Test
  void testAnExpansionFollowsTheSupplementTheValueSetUses() throws Exception {
    SimpleWorkerContext ctxt = localContext();
    ctxt.cacheResource(codeSystem("http://example.org/cs", "A"));
    ValueSet vs = declare(usesCs(), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, "useSupplement", "http://example.org/supp");
    ctxt.cacheResource(vs);
    CodeSystem was = supplement("http://example.org/supp", "http://example.org/cs", null);
    was.getConceptFirstRep().addDesignation().setLanguage("de").setValue("eins");
    CodeSystem edited = supplement("http://example.org/supp", "http://example.org/cs", null);
    edited.getConceptFirstRep().addDesignation().setLanguage("de").setValue("zwei");
    assertAnswerFollowsTheDefinition(ctxt, was, edited, "A;eins;", "A;zwei;", () -> expand(ctxt, vs));
  }

  @Test
  void testTxCacheHasAGetter() throws IOException {
    TerminologyCache cache = new TerminologyCache(new Object(), null, context);
    context.initTxCache(cache);
    assertSame(cache, context.getTxCache());
  }

  @Test
  void testWhatIsLoadedBeforeTheCacheIsGivenIsNotCompared(@TempDir java.nio.file.Path folder) throws IOException {
    // core has its own copy of a THO code system, and is loaded before the context is given its cache folder; the
    // answers are checked when THO's copy is loaded
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.setVersion("1");
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    context.setAllowLoadingDuplicates(true);
    context.cacheResource(codeSystem("http://example.org/cs", "THO"));
    TerminologyCache cache = new TerminologyCache(new Object(), folder.toString(), context);
    context.initTxCache(cache);
    storeExpansion(cache, vs);
    cache.unload();

    // the next run
    context.cacheResource(codeSystem("http://example.org/cs", "core"));
    TerminologyCache next = new TerminologyCache(new Object(), folder.toString(), context);
    context.initTxCache(next);
    // asked before THO is loaded, it is a different question
    assertNull(lookUp(next, vs));
    context.cacheResource(codeSystem("http://example.org/cs", "THO"));
    assertNotNull(lookUp(next, vs));
    context.cacheResource(codeSystem("http://example.org/cs", "THO, edited"));
    assertNull(lookUp(next, vs));
  }

  @Test
  void testBatchValidationSeesAnEditMadeWhileItIsWorkedOut() throws IOException {
    TerminologyCache cache = new TerminologyCache(new Object(), null, context);
    context.initTxCache(cache);
    CodeSystem cs = codeSystem("http://example.org/cs", "A");
    context.cacheResource(cs);
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.setVersion("1");
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    AtomicInteger validated = new AtomicInteger();
    Mockito.doAnswer(invocation -> {
      if (validated.incrementAndGet() == 1) {
        context.dropResource(cs);
        context.cacheResource(codeSystem("http://example.org/cs", "A changed"));
      }
      return createdValidationResult;
    }).when(valueSetCheckerSimple).validateCode(eq("Coding"), any(Coding.class));
    Mockito.doReturn(valueSetCheckerSimple).when(context).constructValueSetCheckerSimple(any(), any());

    for (int i = 0; i < 2; i++) {
      List<CodingValidationRequest> codes = List.of(new CodingValidationRequest(new Coding("http://example.org/other", "a", null)));
      context.validateCodeBatch(ValidationOptions.defaults(), codes, vs, false);
      assertSame(createdValidationResult, codes.get(0).getResult());
    }
    // it wasn't known which code system the first answer used, so it wasn't stored
    assertEquals(2, validated.get());
  }

  private static OperationOutcome serverError(OperationOutcome.IssueType type, String text) {
    OperationOutcome oo = new OperationOutcome();
    oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(type).getDetails().setText(text);
    return oo;
  }

  private static EFhirClientException status(int code) {
    // the way the client reports an error page from a proxy or gateway: an 'exception' issue with only a text
    return new EFhirClientException(code, "HTTP " + code, OperationOutcomeUtilities.createError("<html><body>" + code + "</body></html>"));
  }

  /**
   * $expand failures where the server couldn't be reached just then
   */
  static List<Exception> unavailableFailures() {
    return List.of(
      new FHIRException(new java.net.SocketTimeoutException("timed out")), // as the R5 client reports it
      new EFhirClientException(0, "timed out", new EFhirClientException(0, "timed out", new java.net.SocketTimeoutException("timed out"))), // the R4 client
      new FHIRException(new java.net.ConnectException("connection refused")),
      status(408), status(429), status(502), status(503), status(504));
  }

  /**
   * $expand failures that are the server's answer, so they are kept for later runs
   */
  static List<Exception> serverAnswers() {
    return List.of(
      new EFhirClientException(404, "unknown value set", serverError(OperationOutcome.IssueType.NOTFOUND, "unknown value set")),
      new EFhirClientException(422, "unable to expand", serverError(OperationOutcome.IssueType.BUSINESSRULE, "unable to expand")));
  }

  /**
   * $expand failures where the server responded, but not with an answer about the value set, so they are only kept
   * for this run
   */
  static List<Exception> serverFailures() {
    return List.of(
      // how FHIRsmith reports a failure it didn't anticipate: INTERNAL_ERROR
      new EFhirClientException(500, "Error from server: unexpected", OperationOutcomeUtilities.createError("Unexpected error expanding the value set")),
      // there was a response, so its status decides: INTERNAL_ERROR
      new EFhirClientException(500, "Error reading Http Response", new IOException("unexpected end of stream")),
      // not allowed to use the server: NOSERVICE
      new EFhirClientException(401, "unauthorized"),
      new EFhirClientException(403, "forbidden"),
      // no response status and no OperationOutcome - failed on this side: INTERNAL_ERROR
      new FHIRException("unable to build the request"));
  }

  private static boolean isForThisRun(TerminologyServiceErrorClass errorClass) {
    return errorClass == TerminologyServiceErrorClass.SERVER_ERROR || errorClass == TerminologyServiceErrorClass.NOSERVICE
      || errorClass == TerminologyServiceErrorClass.INTERNAL_ERROR;
  }

  private interface Expansion {
    ValueSetExpansionOutcome expand() throws IOException;
  }

  /**
   * With a real cache: a failed $expand is answered from the cache for the rest of the run. A new cache on the same
   * folder (the next run) has it only if it was the server's answer.
   */
  /** a real cache that records the expansion keys the context makes (with the expansion parameters), to look up what it cached */
  private static class RecordingCache extends TerminologyCache {
    private final List<CacheToken> expandTokens = new ArrayList<>();

    RecordingCache(Object lock, String folder, org.hl7.fhir.services.context.IWorkerContext context) throws IOException {
      super(lock, folder, context);
    }

    @Override
    public CacheToken generateExpandToken(ValueSet vs, ExpansionOptions options, Parameters parameters) {
      CacheToken t = super.generateExpandToken(vs, options, parameters);
      expandTokens.add(t);
      return t;
    }

    @Override
    public CacheToken generateExpandToken(String url, ExpansionOptions options, Parameters parameters) {
      CacheToken t = super.generateExpandToken(url, options, parameters);
      expandTokens.add(t);
      return t;
    }

    CacheToken lastExpandToken() {
      return expandTokens.get(expandTokens.size() - 1);
    }
  }

  private void expandTwiceThenReload(Exception failure, boolean expectReloaded, java.nio.file.Path folder, Expansion expansion) throws IOException {
    RecordingCache cache = new RecordingCache(new Object(), folder.toString(), context);
    context.initTxCache(cache);
    Mockito.doThrow(failure).when(terminologyClient).expandValueset(any(), any(Parameters.class));

    ValueSetExpansionOutcome res = expansion.expand();
    assertNull(res.getValueset());
    assertEquals(!expectReloaded, isForThisRun(res.getErrorClass()), "error class " + res.getErrorClass());
    assertSame(res, expansion.expand());
    Mockito.verify(terminologyClient, times(1)).expandValueset(any(), any(Parameters.class));
    cache.save();

    TerminologyCache next = new TerminologyCache(new Object(), folder.toString(), context);
    ValueSetExpansionOutcome reloaded = next.getExpansion(cache.lastExpandToken());
    if (expectReloaded) {
      assertNotNull(reloaded);
      assertEquals(res.getError(), reloaded.getError());
      assertEquals(res.getErrorClass(), reloaded.getErrorClass());
    } else {
      assertNull(reloaded);
    }
  }

  private void expandIncludeTwiceThenReload(Exception failure, boolean expectReloaded, java.nio.file.Path folder) throws IOException {
    ValueSet.ConceptSetComponent inc = new ValueSet.ConceptSetComponent().setSystem("http://example.org/cs");
    Mockito.doReturn(new Parameters()).when(context).constructParameters(any(), any(), any(ValueSet.class), anyBoolean());
    ValueSet vs = new ValueSet();
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.setCompose(new ValueSet.ValueSetComposeComponent());
    vs.getCompose().setInactive(true);
    vs.getCompose().getIncludeList().add(inc);
    expandTwiceThenReload(failure, expectReloaded, folder, () -> context.expandVS(null, inc, true, false));
  }

  @ParameterizedTest
  @MethodSource("unavailableFailures")
  void testExpandIncludeUnavailableIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandIncludeTwiceThenReload(failure, false, folder);
  }

  @ParameterizedTest
  @MethodSource("serverAnswers")
  void testExpandIncludeServerAnswerIsReloaded(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandIncludeTwiceThenReload(failure, true, folder);
  }

  @ParameterizedTest
  @MethodSource("serverFailures")
  void testExpandIncludeServerFailureIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandIncludeTwiceThenReload(failure, false, folder);
  }

  private void expandUrlTwiceThenReload(Exception failure, boolean expectReloaded, java.nio.file.Path folder) throws IOException {
    // an https master, so chooseServer(url) finds it as is
    Mockito.doReturn("https://tx.example.org").when(terminologyClient).getAddress();
    context.getTerminologyClientManager().setMasterClient(terminologyClient, null);
    context.setExpansionParameters(new AtomicReference<>(new Parameters()));
    ExpansionOptions opt = new ExpansionOptions().withCacheOk(true);
    expandTwiceThenReload(failure, expectReloaded, folder, () -> context.expandVS(opt, DUMMY_URL));
  }

  @ParameterizedTest
  @MethodSource("unavailableFailures")
  void testExpandUrlUnavailableIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandUrlTwiceThenReload(failure, false, folder);
  }

  @ParameterizedTest
  @MethodSource("serverAnswers")
  void testExpandUrlServerAnswerIsReloaded(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandUrlTwiceThenReload(failure, true, folder);
  }

  @ParameterizedTest
  @MethodSource("serverFailures")
  void testExpandUrlServerFailureIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandUrlTwiceThenReload(failure, false, folder);
  }

  @Test
  void testExpandUrlRegistryDownIsForThisRun(@TempDir java.nio.file.Path folder) throws IOException {
    org.hl7.fhir.utilities.http.ManagedWebAccess.WebAccessPolicy policy = org.hl7.fhir.utilities.http.ManagedWebAccess.getAccessPolicy();
    // the registry call fails with an IOException, as a timeout does, so there's no server to ask
    org.hl7.fhir.utilities.http.ManagedWebAccess.setAccessPolicy(org.hl7.fhir.utilities.http.ManagedWebAccess.WebAccessPolicy.PROHIBITED);
    try {
      // before the real cache, which can't save the mock's capabilities
      context.getTerminologyClientManager().setMasterClient(terminologyClient, "http://tx-registry.example.org");
      RecordingCache cache = new RecordingCache(new Object(), folder.toString(), context);
      context.initTxCache(cache);
      context.setExpansionParameters(new AtomicReference<>(new Parameters()));
      ExpansionOptions opt = new ExpansionOptions().withCacheOk(true);

      ValueSetExpansionOutcome res = context.expandVS(opt, DUMMY_URL);
      assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, res.getErrorClass(), res.getError());
      assertSame(res, context.expandVS(opt, DUMMY_URL));
      cache.save();
      TerminologyCache next = new TerminologyCache(new Object(), folder.toString(), context);
      assertNull(next.getExpansion(cache.lastExpandToken()));
    } finally {
      org.hl7.fhir.utilities.http.ManagedWebAccess.setAccessPolicy(policy);
    }
  }

  /**
   * The registry answers, and names no server for the value set: that's an answer (RESOURCE_UNSUPPORTED), not a missing
   * terminology service (NOSERVICE), so it's kept for later runs like other answers
   */
  @Test
  void testExpandUrlRegistryNoServerIsReloaded(@TempDir java.nio.file.Path folder) throws IOException {
    com.sun.net.httpserver.HttpServer registryServer = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("localhost", 0), 0);
    registryServer.createContext("/", exchange -> {
      byte[] body = "{\"formatVersion\":\"1\",\"authoritative\":[],\"candidates\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    registryServer.start();
    org.hl7.fhir.utilities.http.ManagedWebAccess.setSsrfProtectionEnabled(false);
    try {
      String registry = "http://localhost:" + registryServer.getAddress().getPort();
      // before the real cache, which can't save the mock's capabilities
      context.getTerminologyClientManager().setMasterClient(terminologyClient, registry);
      RecordingCache cache = new RecordingCache(new Object(), folder.toString(), context);
      context.initTxCache(cache);
      context.setExpansionParameters(new AtomicReference<>(new Parameters()));
      ExpansionOptions opt = new ExpansionOptions().withCacheOk(true);

      ValueSetExpansionOutcome res = context.expandVS(opt, DUMMY_URL);
      assertEquals(TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED, res.getErrorClass(), res.getError());
      cache.save();
      TerminologyCache next = new TerminologyCache(new Object(), folder.toString(), context);
      ValueSetExpansionOutcome reloaded = next.getExpansion(cache.lastExpandToken());
      assertNotNull(reloaded);
      assertEquals(TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED, reloaded.getErrorClass());
    } finally {
      org.hl7.fhir.utilities.http.ManagedWebAccess.setSsrfProtectionEnabled(true);
      registryServer.stop(0);
    }
  }

  @Test
  void testErrorClassReadsTheOldName() {
    assertEquals(TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED, TerminologyServiceErrorClass.fromName("VALUESET_UNSUPPORTED"));
    assertEquals(TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED, TerminologyServiceErrorClass.fromName("RESOURCE_UNSUPPORTED"));
    assertEquals(TerminologyServiceErrorClass.NOSERVICE, TerminologyServiceErrorClass.fromName("NOSERVICE"));
    assertThrows(IllegalArgumentException.class, () -> TerminologyServiceErrorClass.fromName("NOT_A_CLASS"));
  }

  @Test
  void testExpandUrlNoServerIsForThisRun(@TempDir java.nio.file.Path folder) throws IOException {
    // no terminology server at all: NOSERVICE, so it is asked again next run
    BaseWorkerContext ctx = getBaseWorkerContext();
    RecordingCache cache = new RecordingCache(new Object(), folder.toString(), ctx);
    ctx.initTxCache(cache);
    ctx.setExpansionParameters(new AtomicReference<>(new Parameters()));
    ExpansionOptions opt = new ExpansionOptions().withCacheOk(true);

    ValueSetExpansionOutcome res = ctx.expandVS(opt, DUMMY_URL);
    assertEquals(TerminologyServiceErrorClass.NOSERVICE, res.getErrorClass(), res.getError());
    cache.save();
    TerminologyCache next = new TerminologyCache(new Object(), folder.toString(), ctx);
    assertNull(next.getExpansion(cache.lastExpandToken()));
  }

  private void expandValueSetTwiceThenReload(Exception failure, boolean expectReloaded, java.nio.file.Path folder) throws IOException {
    ValueSet vs = new ValueSet();
    vs.setUrl(DUMMY_URL);
    vs.setCompose(new ValueSet.ValueSetComposeComponent());
    vs.getCompose().addInclude().setSystem("http://example.org/cs");
    ExpansionOptions opt = new ExpansionOptions().withHierarchical(true).withCacheOk(true);
    // there's no local code system, so the include is server side: the whole value set goes straight to the
    // server, without trying to expand it locally first (fhir-ig-publisher#1469)
    expandTwiceThenReload(failure, expectReloaded, folder, () -> context.expandVS(opt, vs, new Parameters(), false));
    Mockito.verify(context, Mockito.never()).constructValueSetExpanderSimple(any(ValidationOptions.class));
  }

  @ParameterizedTest
  @MethodSource("unavailableFailures")
  void testExpandValueSetUnavailableIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandValueSetTwiceThenReload(failure, false, folder);
  }

  @ParameterizedTest
  @MethodSource("serverAnswers")
  void testExpandValueSetServerAnswerIsReloaded(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandValueSetTwiceThenReload(failure, true, folder);
  }

  @ParameterizedTest
  @MethodSource("serverFailures")
  void testExpandValueSetServerFailureIsForThisRun(Exception failure, @TempDir java.nio.file.Path folder) throws IOException {
    expandValueSetTwiceThenReload(failure, false, folder);
  }

  @Test
  void setLocaleSetsDefaultDisplayLanguageIfNoDisplayLanguage() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();

    baseWorkerContext.setLocale(Locale.CHINA);
    Parameters actualParameters = baseWorkerContext.getExpansionParameters();
    assertThat(actualParameters.getParameterList().size()).isEqualTo(1);
    assertThat(actualParameters.getParameterList().get(0).getName()).isEqualTo("defaultDisplayLanguage");
    assertThat(actualParameters.getParameterList().get(0).getValue().toString()).isEqualTo(Locale.CHINA.toLanguageTag());
  }

  @Test
  void setLocaleResetsDisplayLanguageIfSetAutomatically() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();
    Parameters expansionParameters = new Parameters();
    expansionParameters.addParameter().setName("displayLanguage").setValue(new CodeType(Locale.FRANCE.toLanguageTag())).setUserData(UserDataNames.auto_added_parameter, "groovy");
    baseWorkerContext.setExpansionParameters(new AtomicReference<>(expansionParameters));

    baseWorkerContext.setLocale(Locale.CHINA);
    Parameters actualParameters = baseWorkerContext.getExpansionParameters();
    assertThat(actualParameters.getParameterList().size()).isEqualTo(1);
    assertThat(actualParameters.getParameterList().get(0).getName()).isEqualTo("displayLanguage");
    assertThat(actualParameters.getParameterList().get(0).getValue().toString()).isEqualTo(Locale.CHINA.toLanguageTag());
  }

  @Test
  void setLocaleDoesntChangeDisplayLanguageIfNotSetAutomatically() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();
    Parameters expansionParameters = new Parameters();
    expansionParameters.addParameter().setName("displayLanguage").setValue(new CodeType(Locale.FRANCE.toLanguageTag()));
    baseWorkerContext.setExpansionParameters(new AtomicReference<>(expansionParameters));
    baseWorkerContext.setLocale(Locale.CHINA);
    Parameters actualParameters = baseWorkerContext.getExpansionParameters();
    assertThat(actualParameters.getParameterList().size()).isEqualTo(1);
    assertThat(actualParameters.getParameterList().get(0).getName()).isEqualTo("displayLanguage");
    assertThat(actualParameters.getParameterList().get(0).getValue().toString()).isEqualTo(Locale.FRANCE.toLanguageTag());

  }

  @Test
  void setLocaleDoesNotCreateDuplicateParams() throws IOException {
    BaseWorkerContext baseWorkerContext = getBaseWorkerContext();

    for (int i = 0; i < 10; i++) {
      baseWorkerContext.setLocale(Locale.US);
      Parameters actualParameters = baseWorkerContext.getExpansionParameters();
      assertThat(actualParameters.getParameterList().size()).isEqualTo(1);
      assertThat(actualParameters.getParameterList().get(0).getName()).isEqualTo("defaultDisplayLanguage");
      assertThat(actualParameters.getParameterList().get(0).getValue().toString()).isEqualTo("en-US");
    }
  }

  @Test
  void expansionParametersMultithreadTest() throws IOException {
    final BaseWorkerContext baseWorkerContext = getBaseWorkerContext();
    List<Thread> threads = new ArrayList<>();
    final AtomicInteger successCount = new AtomicInteger(0);
    final List<Exception> exceptions = Collections.synchronizedList(new ArrayList<>());
    Locale[] locales = {
      Locale.CANADA,
      Locale.FRANCE,
      Locale.US,
      Locale.CHINA,
      Locale.ITALY,
      Locale.JAPAN,
      Locale.TAIWAN
    };
    Random rand = new Random();
    final int numberOfThreads = 1000;
    for (int i = 0; i < numberOfThreads; i++) {
      int threadIndex = i;
      Thread t = new Thread(() -> {
        try {
          if (rand.nextInt(2) == 0) {
            Locale locale = locales[rand.nextInt(locales.length)];
            for (int j = 0; j < 300; j++) {
              baseWorkerContext.setLocale(locale);
            }
            System.out.println("Set Locale ["+ threadIndex +"]: " + locale.toLanguageTag());
          } else {
            Parameters parameters = baseWorkerContext.getExpansionParameters();
            for (Parameters.ParametersParameterComponent component : parameters.getParameterList()) {
              // DO NOTHING
            }
            System.out.println("Read Params [" + threadIndex + "]");
          }
          successCount.incrementAndGet();
        } catch (Exception e) {
          exceptions.add(e);
        }
      });
      threads.add(t);
    }

    threads.forEach(Thread::start);
    threads.forEach(t -> {
      try {
        t.join();
      } catch (InterruptedException e) {
      }
    });
    assertThat(exceptions).isEmpty();
    assertThat(successCount.get()).isEqualTo(numberOfThreads);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "1.0")
  void externalLookupPreservesOptionalVersion(String version) {
    assertExternalLookupVersion(version, false);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "1.0")
  void externalLookupWithSourcePreservesOptionalVersion(String version) {
    assertExternalLookupVersion(version, true);
  }

  private void assertExternalLookupVersion(String version, boolean withSource) {
    String url = "http://example.org/CodeSystem/versioned";
    String canonical = version == null ? url : url + "|" + version;
    CodeSystem cs = new CodeSystem().setUrl(url).setVersion(version);
    cs.setIdBase("versioned");
    Mockito.when(terminologyCache.hasCodeSystem(canonical)).thenReturn(true);
    Mockito.when(terminologyCache.getCodeSystem(canonical))
        .thenReturn(new TerminologyCache.SourcedCodeSystem("https://tx.example.org/r4", cs));
    CodeSystem result = withSource
        ? context.findTxResource(CodeSystem.class, url, VersionResolutionRules.defaultRule(), version, new ValueSet())
        : context.findTxResource(CodeSystem.class, url, VersionResolutionRules.defaultRule(), version);
    assertSame(cs, result);
    Mockito.verify(terminologyCache).getCodeSystem(canonical);
  }

  /**
   * A ValueSet names a supplement in valueset-supplement and includes SNOMED CT codes, which are expanded on the
   * server. When that include comes from the tx cache, the supplement has to be marked as seen just as a server
   * answer marks it, or the local expansion fails with "Required supplement not found".
   */
  @Test
  void cachedIncludeExpansionSeesRequiredSupplement() throws Exception {
    assertCachedIncludeSeesSupplement("http://snomed.info/sct", new Parameters());
  }

  /** a supplement to one SNOMED CT edition is found through the system-version the expansion parameters pin */
  @Test
  void cachedIncludeExpansionSeesSupplementToPinnedVersion() throws Exception {
    String edition = "http://snomed.info/sct|http://snomed.info/sct/900000000000207008/version/20250101";
    Parameters params = new Parameters();
    params.addParameter("system-version", new CanonicalType(edition));
    assertCachedIncludeSeesSupplement(edition, params);
  }

  /**
   * The supplement is to a version of SNOMED CT that the include names, but the server is only sent the supplements of
   * the code system as resolved without a version, by url, or by the version the parameters fix. So it isn't seen with
   * a cached answer either, and is reported as missing
   */
  @Test
  void cachedIncludeDoesNotSeeSupplementThatIsNotSent() throws Exception {
    String version = "http://snomed.info/sct/900000000000207008/version/20250101";
    ValueSetExpansionOutcome res = expandWithCachedInclude("http://snomed.info/sct|" + version, new Parameters(), version);
    assertNotNull(res.getError());
    assertTrue(res.getError().contains("http://example.org/fhir/CodeSystem/sct-supplement"), res.getError());
  }

  /**
   * The include takes SNOMED CT codes that are also in a value set it imports, which draws on LOINC. The server is sent
   * the imported value set and the LOINC supplement with it, so a cached answer has to see the LOINC supplement too
   */
  @Test
  void cachedIncludeSeesSupplementSentWithItsImport() throws Exception {
    String sct = "http://snomed.info/sct";
    String loinc = "http://loinc.org";
    String supplementUrl = "http://example.org/fhir/CodeSystem/loinc-supplement";
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    TerminologyCache cache = new TerminologyCache(new Object(), null, ctxt);
    ctxt.initTxCache(cache);
    ctxt.cacheResource(supplement(supplementUrl, loinc, "A"));
    ValueSet imported = new ValueSet();
    imported.setUrl("http://example.org/fhir/ValueSet/loinc-codes").setVersion("0.1").setStatus(Enumerations.PublicationStatus.ACTIVE);
    imported.getCompose().setInactive(true).addInclude().setSystem(loinc).addConcept().setCode("8867-4");
    ctxt.cacheResource(imported);

    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/uses-supplement").setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType(supplementUrl));
    vs.getCompose().setInactive(true).addInclude().setSystem(sct).addValueSet(imported.getUrl());

    // the server answers for both includes, as an earlier build left them in the tx cache
    cacheIncludeAnswer(ctxt, cache, imported.getCompose().getIncludeFirstRep(), loinc, "8867-4");
    cacheIncludeAnswer(ctxt, cache, vs.getCompose().getIncludeFirstRep(), sct, "22298006");

    ValueSetExpansionOutcome res = ctxt.expandVS(new ExpansionOptions().withCacheOk(false), vs);
    assertNull(res.getError());
  }

  /**
   * The supplements an include is sent with, through the value sets it imports: one an imported value set names (to a
   * version of LOINC that isn't loaded, so its code system doesn't find it), one to a system an import excludes from,
   * and an import cycle
   */
  @Test
  void supplementsSentWithFollowImports() throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    CodeSystem loincSupplement = supplement("http://example.org/fhir/CodeSystem/loinc-280", "http://loinc.org|2.80", "A");
    CodeSystem ucumSupplement = supplement("http://example.org/fhir/CodeSystem/ucum-supplement", "http://unitsofmeasure.org", "A");
    ctxt.cacheResource(loincSupplement);
    ctxt.cacheResource(ucumSupplement);
    ValueSet a = new ValueSet();
    a.setUrl("http://example.org/fhir/ValueSet/a").setStatus(Enumerations.PublicationStatus.ACTIVE);
    a.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType(loincSupplement.getUrl()));
    a.getCompose().addInclude().addValueSet("http://example.org/fhir/ValueSet/b");
    ValueSet b = new ValueSet();
    b.setUrl("http://example.org/fhir/ValueSet/b").setStatus(Enumerations.PublicationStatus.ACTIVE);
    b.getCompose().addInclude().addValueSet(a.getUrl());
    b.getCompose().addExclude().setSystem("http://unitsofmeasure.org");
    ctxt.cacheResource(a);
    ctxt.cacheResource(b);

    ValueSet.ConceptSetComponent inc = new ValueSet.ConceptSetComponent().setSystem("http://snomed.info/sct").addValueSet(a.getUrl());
    Set<String> sent = new HashSet<>();
    for (CodeSystem supp : ctxt.getSupplementsSentWith(inc)) {
      sent.add(supp.getUrl());
    }
    assertEquals(Set.of(loincSupplement.getUrl(), ucumSupplement.getUrl()), sent);
  }

  private void cacheIncludeAnswer(SimpleWorkerContext ctxt, TerminologyCache cache, ValueSet.ConceptSetComponent inc, String system, String code) {
    ValueSet include = new ValueSet();
    include.setStatus(Enumerations.PublicationStatus.ACTIVE);
    include.getCompose().setInactive(true).getIncludeList().add(inc.copy(Base.COPY_ALL));
    ValueSet answer = new ValueSet();
    answer.getExpansion().setTotal(1).addContains().setSystem(system).setCode(code);
    cache.cacheExpansion(includeToken(ctxt, cache, include), new ValueSetExpansionOutcome(answer), false);
  }

  private void assertCachedIncludeSeesSupplement(String supplementTarget, Parameters expansionParameters) throws Exception {
    ValueSetExpansionOutcome res = expandWithCachedInclude(supplementTarget, expansionParameters, null);
    assertNull(res.getError());
    assertEquals("22298006", res.getValueset().getExpansion().getContainsFirstRep().getCode());
  }

  private ValueSetExpansionOutcome expandWithCachedInclude(String supplementTarget, Parameters expansionParameters, String includeVersion) throws Exception {
    String sct = "http://snomed.info/sct";
    String supplementUrl = "http://example.org/fhir/CodeSystem/sct-supplement";
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(expansionParameters);
    TerminologyCache cache = new TerminologyCache(new Object(), null, ctxt);
    ctxt.initTxCache(cache);
    CodeSystem supplement = new CodeSystem();
    supplement.setUrl(supplementUrl).setVersion("0.1").setStatus(Enumerations.PublicationStatus.ACTIVE);
    supplement.setContent(Enumerations.CodeSystemContentMode.SUPPLEMENT).setSupplements(supplementTarget);
    ctxt.cacheResource(supplement);

    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/uses-supplement").setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType(supplementUrl));
    vs.getCompose().setInactive(true).addInclude().setSystem(sct).setVersion(includeVersion).addConcept().setCode("22298006");

    // the include's server answer, as an earlier build left it in the tx cache
    ValueSet include = new ValueSet();
    include.setStatus(Enumerations.PublicationStatus.ACTIVE);
    include.getCompose().setInactive(true).getIncludeList().add(vs.getCompose().getIncludeFirstRep().copy(Base.COPY_ALL));
    ValueSet answer = new ValueSet();
    answer.getExpansion().setTotal(1).addContains().setSystem(sct).setCode("22298006").setDisplay("Myocardial infarction");
    cache.cacheExpansion(includeToken(ctxt, cache, include), new ValueSetExpansionOutcome(answer), false);

    ValueSetExpansionOutcome res = ctxt.expandVS(new ExpansionOptions().withCacheOk(false), vs);
    // the supplements are collected in a copy, not in the context's expansion parameters
    assertFalse(ctxt.getExpansionParameters().hasParameter("tx-resource"));
    return res;
  }

  /** an edited supplement is a different key for the includes of the system it supplements, and only those */
  @Test
  void changedSupplementIsADifferentKeyForAnIncludeOfItsSystem() throws Exception {
    String sct = "http://snomed.info/sct";
    String supplementUrl = "http://example.org/fhir/CodeSystem/sct-supplement";
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    TerminologyCache cache = new TerminologyCache(new Object(), null, ctxt);
    ctxt.initTxCache(cache);
    CodeSystem supplement = globalSupplement(supplementUrl, sct, "A");
    ctxt.cacheResource(supplement);
    CacheToken sctInclude = cacheInclude(ctxt, cache, sct, "22298006");
    CacheToken loincInclude = cacheInclude(ctxt, cache, "http://loinc.org", "8867-4");

    ctxt.dropResource(supplement);
    ctxt.cacheResource(globalSupplement(supplementUrl, sct, "A changed"));

    assertNotEquals(sctInclude.getKey(), includeToken(ctxt, cache, include(sct, "22298006")).getKey());
    assertEquals(loincInclude.getKey(), includeToken(ctxt, cache, include("http://loinc.org", "8867-4")).getKey());
  }

  private static ValueSet include(String system, String code) {
    ValueSet include = new ValueSet();
    include.setStatus(Enumerations.PublicationStatus.ACTIVE);
    include.getCompose().setInactive(true).addInclude().setSystem(system).addConcept().setCode(code);
    return include;
  }

  private static CacheToken includeToken(SimpleWorkerContext ctxt, TerminologyCache cache, ValueSet include) {
    CacheToken token = cache.generateExpandToken(include, new ExpansionOptions().withHierarchical(false));
    cache.addDefinitions(token, () -> new TxDefinitionsHasher(ctxt).hash(include, false, List.of(), ctxt.getExpansionParameters()));
    return token;
  }

  /** an include's server answer, cached as the context caches it */
  private CacheToken cacheInclude(SimpleWorkerContext ctxt, TerminologyCache cache, String system, String code) {
    CacheToken token = includeToken(ctxt, cache, include(system, code));
    ValueSet answer = new ValueSet();
    answer.getExpansion().setTotal(1).addContains().setSystem(system).setCode(code);
    cache.cacheExpansion(token, new ValueSetExpansionOutcome(answer), false);
    assertNotNull(cache.getExpansion(token));
    return token;
  }

  @Test
  void externalLookupAnswerIsPersisted() {
    // the lookups didn't fail, so their 'not found' is kept for later runs
    assertExternalLookupsCached(true);
  }

  @Test
  void failedExternalLookupIsForThisRun() throws IOException {
    org.hl7.fhir.utilities.http.ManagedWebAccess.WebAccessPolicy policy = org.hl7.fhir.utilities.http.ManagedWebAccess.getAccessPolicy();
    // the registry call fails with an IOException, as a timeout does
    org.hl7.fhir.utilities.http.ManagedWebAccess.setAccessPolicy(org.hl7.fhir.utilities.http.ManagedWebAccess.WebAccessPolicy.PROHIBITED);
    try {
      context.getTerminologyClientManager().setMasterClient(terminologyClient, "http://tx-registry.example.org");
      assertExternalLookupsCached(false);
    } finally {
      org.hl7.fhir.utilities.http.ManagedWebAccess.setAccessPolicy(policy);
    }
  }

  private void assertExternalLookupsCached(boolean persistent) {
    String vs = "http://example.org/ValueSet/unknown";
    String cs = "http://example.org/CodeSystem/unknown";
    // the server has no such value set
    Mockito.doReturn(new Bundle()).when(terminologyClient).search(Mockito.eq("ValueSet"), Mockito.anyString());
    assertNull(context.findTxResource(ValueSet.class, vs, VersionResolutionRules.defaultRule()));
    assertNull(context.findTxResource(CodeSystem.class, cs, VersionResolutionRules.defaultRule()));
    Mockito.verify(terminologyCache).cacheValueSet(vs, null, persistent);
    Mockito.verify(terminologyCache).cacheCodeSystem(cs, null, persistent);
  }

  // ---- an $expand of a value set the server's cache already has goes by url ---------------------

  /** the master server, with a client side cache (cache-control advertised and started) when cached */
  private TerminologyClientContext masterWithCache(boolean cached) throws IOException {
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    CapabilityStatement.CapabilityStatementRestComponent rest = cs.addRest();
    rest.addOperation().setName("expand").setDefinition("http://hl7.org/fhir/OperationDefinition/ValueSet-expand");
    if (cached) {
      rest.addOperation().setName("cache-control").setDefinition("http://hl7.org/fhir/tools/OperationDefinition/cache-control");
      Parameters started = new Parameters();
      started.addParameter().setName("cache-id").setValue(new IdType("cid-1"));
      Parameters restarted = new Parameters();
      restarted.addParameter().setName("cache-id").setValue(new IdType("cid-2"));
      Mockito.lenient().when(terminologyClient.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenReturn(started, restarted);
      Mockito.lenient().when(terminologyClient.addClientHeader(any())).thenReturn(terminologyClient);
    }
    Mockito.lenient().when(terminologyClient.getCapabilitiesStatement()).thenReturn(cs);
    Mockito.lenient().when(terminologyClient.getTerminologyCapabilities()).thenReturn(new TerminologyCapabilities());
    TerminologyClientContext tc = context.getTerminologyClientManager().setMasterClient(terminologyClient, (String) null);
    assertEquals(cached, tc.usingCache());
    return tc;
  }

  private ValueSet expandableValueSet(String version) {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/big");
    vs.setVersion(version);
    // the local expansion comes to nothing, so the server is asked
    Mockito.doReturn(expectedExpansionResult).when(valueSetExpanderSimple).expand(eq(vs), any());
    Mockito.doReturn(valueSetExpanderSimple).when(context).constructValueSetExpanderSimple(any());
    Mockito.doReturn(cacheToken).when(terminologyCache).generateExpandToken(eq(vs), any(), any(Parameters.class));
    return vs;
  }

  private ValueSetExpansionOutcome expand(ValueSet vs) {
    return context.expandVS(new ExpansionOptions().withHierarchical(true).withCacheOk(false), vs, new Parameters(), false);
  }

  /** What one $expand sent: the value set (or null), and its url and valueSetVersion parameters */
  private static class Sent {
    final ValueSet vs;
    final String url;
    final String version;

    Sent(ValueSet vs, Parameters p) {
      this.vs = vs;
      this.url = p.hasParameter("url") ? p.getParameterValue("url").primitiveValue() : null;
      this.version = p.hasParameter("valueSetVersion") ? p.getParameterValue("valueSetVersion").primitiveValue() : null;
    }
  }

  /**
   * Answers each $expand with what's next in answers (a ValueSet is returned, an exception thrown),
   * and records what each sent as it was sent (the parameters are changed for a retry)
   */
  private List<Sent> expansions(Object... answers) {
    List<Sent> sent = new ArrayList<>();
    AtomicInteger n = new AtomicInteger();
    Mockito.doAnswer(inv -> {
      sent.add(new Sent(inv.getArgument(0), inv.getArgument(1)));
      Object a = answers[Math.min(n.getAndIncrement(), answers.length - 1)];
      if (a instanceof RuntimeException) {
        throw (RuntimeException) a;
      }
      return a;
    }).when(terminologyClient).expandValueset(any(), any(Parameters.class));
    return sent;
  }

  private static ValueSet expansionOf(ValueSet vs) {
    ValueSet expanded = new ValueSet();
    expanded.setUrl(vs.getUrl());
    return expanded;
  }

  private static EFhirClientException cacheGone() {
    OperationOutcome oo = new OperationOutcome();
    oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(OperationOutcome.IssueType.NOTFOUND).getDetails()
      .addCoding().setSystem("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type").setCode("cache-id-unknown");
    return new EFhirClientException(404, "The cache 'cid-1' was dropped", oo);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1.0.0", ""})
  void testExpandOfACachedValueSetGoesByUrl(String version) throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    try {
      masterWithCache(true);
      ValueSet vs = expandableValueSet(version.isEmpty() ? null : version);
      ValueSet expanded = expansionOf(vs);
      List<Sent> sent = expansions(expanded);

      assertSame(expanded, expand(vs).getValueset());
      assertSame(expanded, expand(vs).getValueset());

      assertEquals(2, sent.size());
      // the first sends the value set (the server's cache keeps it), the second names it
      assertSame(vs, sent.get(0).vs);
      assertNull(sent.get(0).url);
      assertNull(sent.get(1).vs);
      assertEquals(vs.getUrl(), sent.get(1).url);
      assertEquals(version.isEmpty() ? null : version, sent.get(1).version);
    } finally {
      TerminologyClientContext.setCanUseCacheId(false);
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }

  @Test
  void testExpandWithoutACacheSendsTheValueSetEveryTime() throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    try {
      masterWithCache(false);
      ValueSet vs = expandableValueSet("1.0.0");
      List<Sent> sent = expansions(expansionOf(vs));

      expand(vs);
      expand(vs);
      assertEquals(2, sent.size());
      for (Sent s : sent) {
        assertSame(vs, s.vs);
        assertNull(s.url);
      }
    } finally {
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }

  @Test
  void testExpandByUrlWhenTheCacheIsGoneSendsTheValueSetToTheNewCache() throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    try {
      TerminologyClientContext tc = masterWithCache(true);
      ValueSet vs = expandableValueSet("1.0.0");
      ValueSet expanded = expansionOf(vs);
      // the second request (by url) finds the server has lost the cache; sent again, it works
      List<Sent> sent = expansions(expanded, cacheGone(), expanded);

      expand(vs);
      assertSame(expanded, expand(vs).getValueset());

      assertEquals(3, sent.size());
      assertNull(sent.get(1).vs);
      assertEquals(vs.getUrl(), sent.get(1).url);
      // the new cache doesn't have it: sent, not named
      assertSame(vs, sent.get(2).vs);
      assertNull(sent.get(2).url);
      assertNull(sent.get(2).version);
      assertEquals("cid-2", tc.getCacheId());
      assertTrue(tc.isValueSetCached(vs));
    } finally {
      TerminologyClientContext.setCanUseCacheId(false);
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }

  // ---- value sets that import each other --------------------------------------------------------

  /** a value set, in version 1, that imports another */
  private static ValueSet importing(String url, String imported) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setVersion("1");
    vs.getCompose().addInclude().addValueSet(imported);
    return vs;
  }

  /** the tx-resources a request sends, by versioned url */
  private static List<String> txResources(Parameters pin) {
    List<String> res = new ArrayList<>();
    for (Parameters.ParametersParameterComponent p : pin.getParameters("tx-resource")) {
      res.add(((CanonicalResource) p.getResource()).getVUrl());
    }
    return res;
  }

  /**
   * A value set the server held went by reference, so it wasn't in the request to stop the walk of what the request
   * depends on: with A and B importing each other and both held, building the request recursed until the stack
   * overflowed. The walk now puts each in once, marked as one the server might hold, whatever it holds; the ones it
   * holds are taken out when the request is made (resolveHeld)
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testValueSetsThatImportEachOtherAreWalkedOnce(boolean held) throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    try {
      TerminologyClientContext tc = masterWithCache(true);
      ValueSet a = importing("http://example.org/ValueSet/a", "http://example.org/ValueSet/b");
      ValueSet b = importing("http://example.org/ValueSet/b", "http://example.org/ValueSet/a");
      context.cacheResource(a);
      context.cacheResource(b);
      Parameters pin = new Parameters();
      ValueSet op = importing("http://example.org/ValueSet/op", "http://example.org/ValueSet/a");
      context.addServerValidationParameters(null, tc, op, pin, new ValidationOptions(FhirPublication.fromCode(context.getFHIRVersion())));

      assertEquals(List.of(a.getVUrl(), b.getVUrl()), txResources(pin));
      assertEquals(Set.of(TerminologyClientContext.cacheKey(op), TerminologyClientContext.cacheKey(a), TerminologyClientContext.cacheKey(b)), TxRequestBuilder.heldCandidates(pin));
      TxRequestBuilder.resolveHeld(pin, held ? Set.of(TerminologyClientContext.cacheKey(a), TerminologyClientContext.cacheKey(b)) : Set.of());
      assertEquals(held ? List.of() : List.of(a.getVUrl(), b.getVUrl()), txResources(pin));
    } finally {
      TerminologyClientContext.setCanUseCacheId(false);
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }

  /**
   * The value set the request is about, when the server holds it, is named by url and version in its place: the
   * valueSet parameter is replaced by url and valueSetVersion, ahead of the tx-resources, and those go as they would
   */
  @Test
  void aHeldValueSetIsNamedByUrlAndVersionInItsPlace() throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    try {
      TerminologyClientContext tc = masterWithCache(true);
      ValueSet a = importing("http://example.org/ValueSet/a", "http://example.org/ValueSet/b");
      ValueSet b = importing("http://example.org/ValueSet/b", "http://example.org/ValueSet/a");
      context.cacheResource(a);
      context.cacheResource(b);
      Parameters pin = new Parameters();
      ValueSet op = importing("http://example.org/ValueSet/op", "http://example.org/ValueSet/a");
      context.addServerValidationParameters(null, tc, op, pin, new ValidationOptions(FhirPublication.fromCode(context.getFHIRVersion())));
      assertEquals("valueSet", pin.getParameterList().get(0).getName());

      TxRequestBuilder.resolveHeld(pin, Set.of(TerminologyClientContext.cacheKey(op)));

      assertNull(pin.getParameter("valueSet"));
      assertEquals("url", pin.getParameterList().get(0).getName());
      assertEquals(op.getUrl(), pin.getParameterList().get(0).getValue().primitiveValue());
      assertEquals("valueSetVersion", pin.getParameterList().get(1).getName());
      assertEquals("1", pin.getParameterList().get(1).getValue().primitiveValue());
      assertEquals(List.of(a.getVUrl(), b.getVUrl()), txResources(pin));
    } finally {
      TerminologyClientContext.setCanUseCacheId(false);
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }

  /**
   * A request built while a new cache is being started marks what the server might hold, like any other: whether it
   * holds them is decided when the request is admitted, once the new cache is there. It wasn't marked (the builder
   * asked whether the cache was in use, which it isn't while it starts), so what it sent wasn't recorded, and the next
   * request that needed it sent it again: a re-send, which a server may refuse
   */
  @Test
  void aRequestBuiltWhileANewCacheIsStartingIsMarked() throws Exception {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    java.util.concurrent.ExecutorService thread = java.util.concurrent.Executors.newSingleThreadExecutor();
    java.util.concurrent.CountDownLatch starting = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
    try {
      TerminologyClientContext tc = masterWithCache(true);
      Parameters restarted = new Parameters();
      restarted.addParameter().setName("cache-id").setValue(new IdType("cid-2"));
      Mockito.lenient().when(terminologyClient.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenAnswer(inv -> {
        starting.countDown();
        assertTrue(gate.await(10, java.util.concurrent.TimeUnit.SECONDS));
        return restarted;
      });
      org.hl7.fhir.model.core.OperationOutcome oo = new org.hl7.fhir.model.core.OperationOutcome();
      oo.addIssue().setSeverity(org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR).setCode(org.hl7.fhir.model.core.OperationOutcome.IssueType.NOTFOUND).getDetails()
        .addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "cache-id-unknown", null);
      EFhirClientException gone = new EFhirClientException(404, "The cache was dropped", oo);
      // another thread's request finds the cache gone, and starts a new one: held open until the gate opens
      java.util.concurrent.Future<String> lost = thread.submit(() -> tc.send(again -> {
        if (!again) {
          throw gone;
        }
        return "answered";
      }));
      assertTrue(starting.await(10, java.util.concurrent.TimeUnit.SECONDS));
      assertFalse(tc.usingCache(), "the new cache isn't there yet");

      ValueSet a = importing("http://example.org/ValueSet/a", "http://example.org/ValueSet/b");
      ValueSet b = importing("http://example.org/ValueSet/b", "http://example.org/ValueSet/a");
      context.cacheResource(a);
      context.cacheResource(b);
      Parameters pin = new Parameters();
      ValueSet op = importing("http://example.org/ValueSet/op", "http://example.org/ValueSet/a");
      context.addServerValidationParameters(null, tc, op, pin, new ValidationOptions(FhirPublication.fromCode(context.getFHIRVersion())));
      assertEquals(Set.of(TerminologyClientContext.cacheKey(op), TerminologyClientContext.cacheKey(a), TerminologyClientContext.cacheKey(b)), TxRequestBuilder.heldCandidates(pin));

      gate.countDown();
      assertEquals("answered", lost.get(10, java.util.concurrent.TimeUnit.SECONDS));
      assertTrue(tc.usingCache());
    } finally {
      gate.countDown();
      thread.shutdownNow();
      TerminologyClientContext.setCanUseCacheId(false);
      TerminologyClientContext.setAllowNonConformantServers(false);
    }
  }
}
