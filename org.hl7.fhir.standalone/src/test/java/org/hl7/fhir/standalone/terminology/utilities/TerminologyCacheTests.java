package org.hl7.fhir.standalone.terminology.utilities;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.apache.commons.io.IOUtils;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.terminology.CacheToken;
import org.hl7.fhir.services.terminology.ExpansionOptions;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.context.CacheTestUtils;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.tests.ResourceLoaderTests;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.*;

public class TerminologyCacheTests implements ResourceLoaderTests {

  static final ValueSet.ConceptSetComponent include = new ValueSet.ConceptSetComponent();
  static {
    include.setSystem("dummyIncludeSystem");
    include.setVersion("dummyIncludeVersion");
  }

  static final ValueSet.ConceptSetComponent exclude = new ValueSet.ConceptSetComponent();
  static {
    exclude.setSystem("dummyExcludeSystem");
    exclude.setVersion("dummyExcludeVersion");
  }

  static final ValueSet.ValueSetExpansionContainsComponent containsComponent = new ValueSet.ValueSetExpansionContainsComponent();
  static {
    containsComponent.setSystem("dummyContainsSystem");
    containsComponent.setVersion("dummyContainsVersion");
  }

  private JsonParser jsonParser = new JsonParser();

  private JsonElement getJsonFromFile(String filename) throws URISyntaxException, IOException {
    InputStream inputStream = getResourceAsInputStream("context", filename);

    final String stringValue = IOUtils.toString(inputStream, java.nio.charset.StandardCharsets.UTF_8);
    return jsonParser.parse(stringValue);
  };

  private TerminologyCache createTerminologyCache() throws IOException {
    Object lock = new Object();
    TerminologyCache terminologyCache = new TerminologyCache(lock, null, TestingUtilities.getSharedWorkerContext());
    return terminologyCache;
  }

  // A fresh temp directory yields a genuinely empty cache that is kept on disk. (A null folder is
  // also empty now, but memory only - it no longer resolves to a shared [tmp]/default-tx-cache.)
  private TerminologyCache createEmptyTerminologyCache() throws IOException {
    return new TerminologyCache(new Object(), createTempCacheDirectory().toString(), TestingUtilities.getSharedWorkerContext());
  }

  @Test
  void testNullFolderIsMemoryOnly() throws IOException {
    TerminologyCache cache = new TerminologyCache(new Object(), null, TestingUtilities.getSharedWorkerContext());
    assertNull(cache.getFolder());
    TerminologyCache legacy = new TerminologyCache(new Object(), "n/a", TestingUtilities.getSharedWorkerContext());
    assertNull(legacy.getFolder());
  }

  /** a memory only cache gives out what it says it has, a new copy each time, as one with a folder does */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testFetchedResourcesAreGivenOut(boolean memoryOnly) throws IOException {
    TerminologyCache cache = memoryOnly ? createTerminologyCache() : createEmptyTerminologyCache();
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/fetched");
    CodeSystem cs = new CodeSystem();
    cs.setUrl("http://example.org/fhir/CodeSystem/fetched");
    cache.cacheValueSet(vs.getUrl(), new TerminologyCache.SourcedValueSet("http://tx.example.org", vs));
    cache.cacheCodeSystem(cs.getUrl(), new TerminologyCache.SourcedCodeSystem("http://tx.example.org", cs));
    cache.cacheValueSet("http://example.org/fhir/ValueSet/unknown", null);

    assertTrue(cache.hasValueSet(vs.getUrl()));
    TerminologyCache.SourcedValueSet svs = cache.getValueSet(vs.getUrl());
    assertEquals("http://tx.example.org", svs.getServer());
    assertEquals(vs.getUrl(), svs.getVs().getUrl());
    assertNotSame(svs.getVs(), cache.getValueSet(vs.getUrl()).getVs());
    assertTrue(cache.hasCodeSystem(cs.getUrl()));
    TerminologyCache.SourcedCodeSystem scs = cache.getCodeSystem(cs.getUrl());
    assertEquals("http://tx.example.org", scs.getServer());
    assertEquals(cs.getUrl(), scs.getCs().getUrl());
    assertNotSame(scs.getCs(), cache.getCodeSystem(cs.getUrl()).getCs());
    assertTrue(cache.hasValueSet("http://example.org/fhir/ValueSet/unknown"));
    assertNull(cache.getValueSet("http://example.org/fhir/ValueSet/unknown"));
  }

  @Test
  void testCachedValidationSaysWhatTheOriginalDid() throws IOException {
    Path dir = createTempCacheDirectory();
    TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
    Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, new ValueSet(), new Parameters());
    ValidationResult wrongDisplay = new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "wrong display", null).setErrorIsDisplayIssue(true);
    Parameters p = new Parameters();
    p.addParameter("x-only-the-server-says", "this");
    wrongDisplay.setParameters(p);
    assertTrue(wrongDisplay.isOk());
    cache.cacheValidation(token, wrongDisplay, true);

    ValidationResult cached = cache.getValidation(token);
    assertTrue(cached.isOk());
    assertTrue(cached.isErrorIsDisplayIssue());
    assertEquals("this", cached.getOrMakeParameters().getParameterString("x-only-the-server-says"));

    // the parameters aren't written: they are made again from the rest
    cache.save();
    ValidationResult reloaded = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext()).getValidation(token);
    assertTrue(reloaded.isOk());
    assertTrue(reloaded.isErrorIsDisplayIssue());
    assertEquals("wrong display", reloaded.getOrMakeParameters().getParameterString("message"));
    deleteTempCacheDirectory(dir);
  }

  /** an expansion is given to every caller that asks, so it is frozen: from when it is cached, and when it is read from a file */
  @Test
  void testCachedExpansionIsFrozen() throws IOException {
    Path dir = createTempCacheDirectory();
    TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
    ValueSet vs = new ValueSet(); // with no model context
    vs.setUrl("http://example.org/fhir/ValueSet/test");
    vs.getExpansion().addContains().setSystem("http://example.org/sys").setCode("a");
    ValueSetExpansionOutcome outcome = new ValueSetExpansionOutcome(vs);
    CacheToken token = cache.generateExpandToken(vs, new ExpansionOptions());
    cache.cacheExpansion(token, outcome, true);

    assertSame(outcome, cache.getExpansion(token));
    assertExpansionIsFrozen(outcome);
    vs.setUserData("test", "value");
    assertEquals("value", vs.getUserData("test"));
    ValueSet copy = vs.copy(Base.COPY_NOTHING);
    copy.getExpansion().addContains().setCode("b");
    assertEquals(1, vs.getExpansion().getContainsList().size());

    // it is written, though it had no model context when it was given to the cache
    cache.save();
    ValueSetExpansionOutcome reloaded = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext()).getExpansion(token);
    assertNotSame(outcome, reloaded);
    assertExpansionIsFrozen(reloaded);
    deleteTempCacheDirectory(dir);
  }

  private void assertExpansionIsFrozen(ValueSetExpansionOutcome outcome) {
    assertTrue(outcome.isFrozen());
    assertTrue(outcome.getValueset().isFrozen());
    assertThrows(IllegalStateException.class, () -> outcome.setTxLink("x"));
    assertThrows(UnsupportedOperationException.class, () -> outcome.getAllErrors().add("x"));
    assertThrows(IllegalStateException.class, () -> outcome.getValueset().setUrl("x"));
    assertThrows(IllegalStateException.class, () -> outcome.getValueset().getExpansion().getContainsList().get(0).setCode("x"));
    assertTrue(outcome.getValueset().getExpansion().getContainsList().get(0).getContainsList().isEmpty());
  }

  @Test
  void testCachedExpansionIssuesAreFrozen() throws IOException {
    TerminologyCache cache = createTerminologyCache();
    List<OperationOutcome.OperationOutcomeIssueComponent> issues = new ArrayList<>();
    issues.add(new OperationOutcome.OperationOutcomeIssueComponent());
    ValueSetExpansionOutcome outcome = new ValueSetExpansionOutcome("error", TerminologyServiceErrorClass.UNKNOWN, null, issues);
    CacheToken token = cache.generateExpandToken("http://example.org/fhir/ValueSet/test", new ExpansionOptions());
    cache.cacheExpansion(token, outcome, false);
    assertThrows(IllegalStateException.class, () -> cache.getExpansion(token).getIssues().get(0).setDiagnostics("x"));
    assertThrows(UnsupportedOperationException.class, () -> cache.getExpansion(token).getIssues().clear());
  }

  /** each caller gets its own validation result, that it can change without changing the one that is cached */
  @Test
  void testCachedValidationCanBeChangedByTheCaller() throws IOException {
    TerminologyCache cache = createTerminologyCache();
    Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, new ValueSet(), new Parameters());
    List<OperationOutcome.OperationOutcomeIssueComponent> issues = new ArrayList<>();
    issues.add(new OperationOutcome.OperationOutcomeIssueComponent().addExpression("Coding.code"));
    issues.get(0).getDetails().setText("issue");
    ValidationResult original = new ValidationResult(ValidationMessage.IssueSeverity.WARNING, "message", issues);
    cache.cacheValidation(token, original, false);

    original.trimPath("Coding");
    cache.getValidation(token).trimPath("Coding");
    assertEquals("Coding.code", cache.getValidation(token).getIssues().get(0).getExpressionList().get(0).primitiveValue());
  }

  @Test
  void testCachedCapabilitiesAndPropertiesCanNotBeChanged() throws IOException {
    Path dir = createTempCacheDirectory();
    TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
    cache.cacheTerminologyCapabilities("http://tx.example.org", new TerminologyCapabilities());
    cache.cacheCapabilityStatement("http://tx.example.org", new CapabilityStatement());
    TerminologyCache next = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
    for (TerminologyCache c : new TerminologyCache[] {cache, next}) {
      assertThrows(IllegalStateException.class, () -> c.getTerminologyCapabilities("http://tx.example.org").setUrl("x"));
      assertThrows(IllegalStateException.class, () -> c.getCapabilityStatement("http://tx.example.org").setUrl("x"));
    }

    Map<String, List<String>> properties = new HashMap<>();
    properties.put("p", new ArrayList<>(List.of("v")));
    CacheToken token = cache.generateLookupPropertiesToken("http://example.org/sys", null, "code", java.util.Set.of("p"));
    cache.cacheLookupProperties(token, properties, true);
    properties.get("p").add("later");
    Map<String, List<String>> cached = cache.getLookupProperties(token).getProperties();
    assertEquals(List.of("v"), cached.get("p"));
    assertThrows(UnsupportedOperationException.class, () -> cached.put("q", List.of()));
    assertThrows(UnsupportedOperationException.class, () -> cached.get("p").add("x"));
    deleteTempCacheDirectory(dir);
  }

  @Test
  void testDefaultFolderIsPerFhirVersion() throws IOException {
    assertTrue(TerminologyCache.defaultFolder("1.0.2").endsWith(File.separator+"default-tx-cache"+File.separator+"r2"));
    assertTrue(TerminologyCache.defaultFolder("3.0.2").endsWith(File.separator+"r3"));
    assertTrue(TerminologyCache.defaultFolder("4.0.1").endsWith(File.separator+"r4"));
    assertTrue(TerminologyCache.defaultFolder("4.0").endsWith(File.separator+"r4"));
    assertTrue(TerminologyCache.defaultFolder("4.3.0").endsWith(File.separator+"r4"));
    assertTrue(TerminologyCache.defaultFolder("5.0.0").endsWith(File.separator+"r5"));
    assertTrue(TerminologyCache.defaultFolder("6.0.0-ballot3").endsWith(File.separator+"r6"));
    assertThrows(org.hl7.fhir.exceptions.FHIRException.class, () -> TerminologyCache.defaultFolder(null));
    assertThrows(org.hl7.fhir.exceptions.FHIRException.class, () -> TerminologyCache.defaultFolder("banana"));
  }

  /** the cache's folder is chosen by the user, so clearing the cache deletes only the files the cache keeps there */
  @Test
  void testClearDeletesOnlyTheCachesOwnFiles() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    Path dir = Path.of(cache.getFolder());
    for (String fn : new String[] {"a.cache", "a.cache.nonce", "a.cache.1234.tmp", "servers.ini", "vs-externals.json",
        "vs-0f8d6a2e-3b1c-4d5e-8f90-a1b2c3d4e5f6.json", "cs-0f8d6a2e-3b1c-4d5e-8f90-a1b2c3d4e5f6.json",
        "notes.md", "other.json", "vs-1234.json", "cs-my-codes.json", "vs-9A8B7C6D-5E4F-4A3B-9C2D-1E0F9A8B7C6D.json"}) {
      Files.writeString(dir.resolve(fn), "x");
    }
    Files.createDirectories(dir.resolve("sub"));
    Files.writeString(dir.resolve("sub").resolve("b.cache"), "x");
    cache.clear();
    String[] left = dir.toFile().list();
    Arrays.sort(left);
    // vs- and cs- files are only the cache's if they're named as the cache names them, with a (lower case) uuid. The
    // upper case one isn't the same uuid as the others: on a file system that ignores case (macOS, Windows) it would
    // be the same file
    assertArrayEquals(new String[] {"cs-my-codes.json", "notes.md", "other.json", "sub", "vs-1234.json", "vs-9A8B7C6D-5E4F-4A3B-9C2D-1E0F9A8B7C6D.json"}, left);
    assertTrue(Files.exists(dir.resolve("sub").resolve("b.cache")));
  }

  public Path createTempCacheDirectory() throws IOException {
    Path tmp = Files.createTempDirectory("integrationTestCache");
    ManagedFileAccess.fromPath(tmp).deleteOnExit();
    return tmp;
  }

  public void deleteTempCacheDirectory(Path path) throws IOException {
    File directory = ManagedFileAccess.file(path.toString());
    for (File file : directory.listFiles()) {
      file.delete();
    }
  }

  @Nested
  class PersistenceTests {
    final Path tempCacheDirectory;
    final ValueSet valueSet = new ValueSet();
    final String address = "my.dummy.server";

    final TerminologyCapabilities terminologyCapabilities = new TerminologyCapabilities();
    final CapabilityStatement.CapabilityStatementSoftwareComponent software = new CapabilityStatement.CapabilityStatementSoftwareComponent();
    final CapabilityStatement capabilityStatement = new CapabilityStatement();
    Coding coding = new Coding();
    CodeableConcept concept = new CodeableConcept();

    final Object lock = new Object();

    final TerminologyCache terminologyCacheA;
    final ValidationResult codingResultA = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyInfo", null);
    final CacheToken codingTokenA;

    final ValidationResult codeableConceptResultA = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyInfo", null);
    final CacheToken codeableConceptTokenA;

    final CacheToken expansionTokenA;
    final ValueSetExpansionOutcome expansionOutcomeA;

    PersistenceTests() throws IOException {
      tempCacheDirectory = createTempCacheDirectory();
      valueSet.setUrl("dummyValueSetURL");
      terminologyCapabilities.getExpansion().setParameterList(Arrays.asList());
      software.setVersion("dummyVersion");
      capabilityStatement.setSoftware(software);
      coding.setCode("dummyCode");
      concept.addCoding(new Coding().setCode("dummyCode"));

      terminologyCacheA = new TerminologyCache(lock, tempCacheDirectory.toString(), TestingUtilities.getSharedWorkerContext());

      terminologyCacheA.cacheTerminologyCapabilities(address, terminologyCapabilities);
      terminologyCacheA.cacheCapabilityStatement(address, capabilityStatement);

      codingTokenA = terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions,
        coding, valueSet, new Parameters());

      terminologyCacheA.cacheValidation(codingTokenA, codingResultA, true);

      codeableConceptTokenA = terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions,
        concept, valueSet, new Parameters());

      terminologyCacheA.cacheValidation(codeableConceptTokenA, codeableConceptResultA, true);

      expansionTokenA = terminologyCacheA.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true));
      expansionOutcomeA = new ValueSetExpansionOutcome(valueSet);

      terminologyCacheA.cacheExpansion(expansionTokenA, expansionOutcomeA, true);
    }

    @Test
    public void testCachePersistence() throws IOException {
      assertInMemoryCacheContents();

      // Writes are debounced (see TerminologyCache.SAVE_DELAY_MS), so explicitly flush
      // before constructing a second cache that reads from disk.
      terminologyCacheA.save();

      //Create another cache using the same directory, and check that it gives the same results.

        TerminologyCache terminologyCacheB = new TerminologyCache(lock, tempCacheDirectory.toString(), TestingUtilities.getSharedWorkerContext());

        assertCanonicalResourceEquals(terminologyCapabilities, terminologyCacheB.getTerminologyCapabilities(address));
        assertCanonicalResourceEquals(capabilityStatement, terminologyCacheB.getCapabilityStatement(address));

        ValidationResult retrievedCodingResultA = terminologyCacheB.getValidation(terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters()));
        assertNotSame(codingResultA, retrievedCodingResultA);
        assertValidationResultEquals(codingResultA, retrievedCodingResultA);

        ValidationResult retrievedCodeableConceptResultA = terminologyCacheB.getValidation(terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions, concept, valueSet, new Parameters()));
        assertNotSame(codeableConceptResultA, retrievedCodeableConceptResultA);
        assertValidationResultEquals(codeableConceptResultA, retrievedCodeableConceptResultA);
        assertExpansionOutcomeEquals(expansionOutcomeA, terminologyCacheB.getExpansion(terminologyCacheA.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true))));

        deleteTempCacheDirectory(tempCacheDirectory);
    }

    /** an expansion that worked has no error class when it is read back, or the class is added to the file at the next save */
    @Test
    void testExpansionErrorClassPersistence() throws IOException {
      ExpansionOptions flat = new ExpansionOptions().withHierarchical(false);
      terminologyCacheA.cacheExpansion(terminologyCacheA.generateExpandToken(valueSet, flat), new ValueSetExpansionOutcome("failed", null, false), true);
      terminologyCacheA.save();

      TerminologyCache terminologyCacheB = new TerminologyCache(lock, tempCacheDirectory.toString(), TestingUtilities.getSharedWorkerContext());
      ValueSetExpansionOutcome worked = terminologyCacheB.getExpansion(expansionTokenA);
      assertNull(worked.getError());
      assertNull(worked.getErrorClass());
      ValueSetExpansionOutcome failed = terminologyCacheB.getExpansion(terminologyCacheB.generateExpandToken(valueSet, flat));
      assertEquals("failed", failed.getError());
      assertEquals(TerminologyServiceErrorClass.UNKNOWN, failed.getErrorClass());

      deleteTempCacheDirectory(tempCacheDirectory);
    }

    @Test
    public void testCacheExpiresCapabilitiesFiles() throws IOException, InterruptedException {
      assertInMemoryCacheContents();

      // Writes are debounced (see TerminologyCache.SAVE_DELAY_MS), so explicitly flush
      // before constructing a second cache that reads from disk.
      terminologyCacheA.save();

      Thread.sleep(200L);
      TerminologyCache terminologyCacheB = new TerminologyCache(lock, tempCacheDirectory.toString(), 100L, TestingUtilities.getSharedWorkerContext());

      assertThat(terminologyCacheB.getTerminologyCapabilities(address)).isNull();
      assertThat(terminologyCacheB.getCapabilityStatement(address)).isNull();

      ValidationResult retrievedCodingResultA = terminologyCacheB.getValidation(terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters()));
      assertNotSame(codingResultA, retrievedCodingResultA);
      assertValidationResultEquals(codingResultA, retrievedCodingResultA);

      ValidationResult retrievedCodeableConceptResultA = terminologyCacheB.getValidation(terminologyCacheA.generateValidationToken(CacheTestUtils.validationOptions, concept, valueSet, new Parameters()));
      assertNotSame(codeableConceptResultA, retrievedCodeableConceptResultA);
      assertValidationResultEquals(codeableConceptResultA, retrievedCodeableConceptResultA);
      assertExpansionOutcomeEquals(expansionOutcomeA, terminologyCacheB.getExpansion(terminologyCacheA.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true))));

      deleteTempCacheDirectory(tempCacheDirectory);
    }

    private void assertInMemoryCacheContents() {
      assertEquals(terminologyCapabilities, terminologyCacheA.getTerminologyCapabilities(address));
      assertEquals(capabilityStatement, terminologyCacheA.getCapabilityStatement(address));

      ValidationResult retrievedCodingResultA = terminologyCacheA.getValidation(codingTokenA);
      assertNotSame(codingResultA, retrievedCodingResultA);
      assertValidationResultEquals(codingResultA, retrievedCodingResultA);

      ValidationResult retrievedCodeableConceptResultA = terminologyCacheA.getValidation(codeableConceptTokenA);
      assertNotSame(codeableConceptResultA, retrievedCodeableConceptResultA);
      assertValidationResultEquals(codeableConceptResultA, retrievedCodeableConceptResultA);
      assertExpansionOutcomeEquals(expansionOutcomeA, terminologyCacheA.getExpansion(expansionTokenA));
    }
  }


  @Test
  public void testCacheMakesCopiesOfResults() throws IOException{

    Object lock = new Object();
    Path tempCacheDirectory = createTempCacheDirectory();

    TerminologyCache terminologyCache = new TerminologyCache(lock, tempCacheDirectory.toString(), TestingUtilities.getSharedWorkerContext());

    Coding coding = new Coding();
    coding.setCode("dummyCode");

    CodeableConcept concept = new CodeableConcept();
    concept.addCoding(new Coding().setCode("dummyCode"));

    ValueSet valueSet = new ValueSet();
    valueSet.setUrl("dummyValueSetURL");

    ValidationResult codingResult = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyInfo", null);
    CacheToken codingToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      coding, valueSet, new Parameters());
    terminologyCache.cacheValidation(codingToken, codingResult, true);

    ValidationResult retrievedCodingResult = terminologyCache.getValidation(codingToken);
    assertEquals(codingResult, retrievedCodingResult);

    codingResult.setMessage("changed");

    retrievedCodingResult = terminologyCache.getValidation(codingToken);
    assertNotEquals(codingResult, retrievedCodingResult);
    assertEquals("dummyInfo", retrievedCodingResult.getMessage());

    ValidationResult codeableConceptResult = new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "dummyInfo", null);
    CacheToken codeableConceptToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      concept, valueSet, new Parameters());
    terminologyCache.cacheValidation(codeableConceptToken, codeableConceptResult, true);

    ValidationResult retrievedCodeableConceptResult = terminologyCache.getValidation(codeableConceptToken);
    assertEquals(codeableConceptResult, retrievedCodeableConceptResult);

    codeableConceptResult.setMessage("changed");

    retrievedCodeableConceptResult = terminologyCache.getValidation(codeableConceptToken);
    assertNotEquals(codeableConceptResult, retrievedCodeableConceptResult);
    assertEquals("dummyInfo", retrievedCodeableConceptResult.getMessage());
  }

  private void assertCanonicalResourceEquals(CanonicalResource a, CanonicalResource b) {
    assertTrue(a.equalsDeep(b));
  }

  private void assertValidationResultEquals(ValidationResult a, ValidationResult b) {
    assertEquals(a.getSeverity(), b.getSeverity());
    assertEquals(a.getMessage(), b.getMessage());
  }

  private void assertExpansionOutcomeEquals(ValueSetExpansionOutcome a, ValueSetExpansionOutcome b) {
    assertEquals(a.getValueset().getUrl(), b.getValueset().getUrl());
  }

  @Test
  public void testCodingCacheTokenGeneration() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();

    Coding coding = new Coding();
    coding.setCode("dummyCode");
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      coding, valueSet, new Parameters());

    JsonElement actual = jsonParser.parse(cacheToken.getRequest());
    JsonElement expected = getJsonFromFile("codingEmptyValueSet.json");

    assertEquals(expected, actual);
    assertEquals(terminologyCache.hashJson(expected.toString()), terminologyCache.hashJson(actual.toString()));
  }

  @Test
  public void testCodingWithSystemCacheTokenGeneration() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();

    Coding coding = new Coding();
    coding.setCode("dummyCode");
    coding.setSystem("dummySystem");
    coding.setVersion("dummyVersion");
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      coding, valueSet, new Parameters());

    JsonElement actual = jsonParser.parse(cacheToken.getRequest());
    JsonElement expected = getJsonFromFile("codingEmptyValueSetSystem.json");

    assertEquals(expected, actual);
    assertEquals(expected.toString(), actual.toString());
    assertEquals(terminologyCache.hashJson(expected.toString()), terminologyCache.hashJson(actual.toString()));
  }

  @Test
  public void testCodingWithSystemCacheTokenGenerationNoSystem() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();

    Coding coding = new Coding();
    coding.setCode("dummyCode");

    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      coding, valueSet, new Parameters());
    assertEquals("all-systems", cacheToken.getName());
  }

  /**
   * A validation against no value set (a null url) is named from the code's system alone, as the ValueSet form names
   * one with no value set. It used to throw a NullPointerException
   */
  @ParameterizedTest
  @ValueSource(strings = {"http://example.org/cs", ""})
  void testValidationTokenWithNoValueSetUrl(String system) throws IOException {
    TerminologyCache terminologyCache = createTerminologyCache();
    Coding coding = new Coding().setCode("a");
    if (!system.isEmpty()) {
      coding.setSystem(system);
    }
    CacheToken byUrl = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions, coding, (String) null, new Parameters());
    CacheToken byValueSet = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions, coding, (ValueSet) null, new Parameters());
    assertNotNull(byUrl.getName());
    assertEquals(byValueSet.getName(), byUrl.getName());
  }

  @Test
  public void testCodingWithSystemCacheTokenGenerationWithSystem() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();

    Coding coding = new Coding();
    coding.setCode("dummyCode");
    coding.setSystem("dummySystem");
    coding.setVersion("dummyVersion");
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      coding, valueSet, new Parameters());
    assertEquals("dummySystem", cacheToken.getName());
  }



  @Test
  public void testCodableConceptCacheTokenGeneration() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    CodeableConcept concept = new CodeableConcept();
    concept.addCoding(new Coding().setCode("dummyCode"));
    ValueSet valueSet = new ValueSet();
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      concept, valueSet, new Parameters());

    assertNull(cacheToken.getName());

    JsonElement actual = jsonParser.parse(cacheToken.getRequest());
    JsonElement expected = getJsonFromFile("codableConceptEmptyValueSet.json");

    assertEquals(expected, actual);
    assertEquals(terminologyCache.hashJson(expected.toString()), terminologyCache.hashJson(actual.toString()));
  }

  @Test
  public void testCodableConceptCacheTokenGenerationWithSystem() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    CodeableConcept concept = new CodeableConcept();
    Coding coding = new Coding().setCode("dummyCode");
    coding.setSystem("dummySystem");
    coding.setVersion("dummyVersion");
    concept.addCoding(coding);

    ValueSet valueSet = new ValueSet();
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      concept, valueSet, new Parameters());

    assertEquals("dummySystem", cacheToken.getName());

    JsonElement actual = jsonParser.parse(cacheToken.getRequest());
    JsonElement expected = getJsonFromFile("codableConceptEmptyValueSetSystem.json");

    assertEquals(expected, actual);
    assertEquals(terminologyCache.hashJson(expected.toString()), terminologyCache.hashJson(actual.toString()));

  }

  @Test
  public void testCodableConceptCacheTokenGenerationNoSystem() throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    CodeableConcept concept = new CodeableConcept();
    Coding coding = new Coding().setCode("dummyCode");

    concept.addCoding(coding);

    ValueSet valueSet = new ValueSet();
    CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
      concept, valueSet, new Parameters());

    assertNull(cacheToken.getName());
  }

  private static Stream<Arguments> getExpansionTokenParams() {
    ValueSet baseValueSet = new ValueSet();
    baseValueSet.setUrl("dummyUrl");

    ValueSet withInclude = baseValueSet.copy(Base.COPY_DATA);
    withInclude.getCompose().setIncludeList(Arrays.asList(include));

    ValueSet withExclude = baseValueSet.copy(Base.COPY_DATA);
    withExclude.getCompose().setExcludeList(Arrays.asList(exclude));

    ValueSet withExpansion = baseValueSet.copy(Base.COPY_DATA);
    withExpansion.getExpansion().setContainsList(Arrays.asList(containsComponent));

    ValueSet allSystem = baseValueSet.copy(Base.COPY_DATA);
    allSystem.getCompose().setExcludeList(Arrays.asList(exclude));
    allSystem.getExpansion().setContainsList(Arrays.asList(containsComponent));

    return Stream.of(
      Arguments.of(baseValueSet, null),
      Arguments.of(withInclude, "dummyIncludeSystem"),
      Arguments.of(withExclude, "dummyExcludeSystem"),
      Arguments.of(withExpansion, "dummyContainsSystem"),
      // Essentially, if more than one system is used, we're switching to 'all-systems'
      Arguments.of(allSystem, "all-systems")
    );
  }

  @ParameterizedTest
  @MethodSource("getExpansionTokenParams")
  public void testExpansionTokenInclude(ValueSet valueSet, String expectedName) throws IOException, URISyntaxException {
    TerminologyCache terminologyCache = createTerminologyCache();

    CacheToken expansionToken = terminologyCache.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(false));
    CacheToken expansionTokenHierarchical = terminologyCache.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true));

    assertEquals(expectedName, expansionToken.getName());
    assertEquals(expectedName, expansionTokenHierarchical.getName());
  }

  /**
   * The expansion parameters are part of an expansion's key: an expansion made with one count (or system-version...)
   * isn't the answer for another. The same parameters give the same key, and none gives the key there always was
   */
  @Test
  public void testExpansionTokenHasTheParameters() throws IOException, URISyntaxException {
    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();
    valueSet.getCompose().addInclude().setSystem("http://example.org/cs");
    ExpansionOptions options = new ExpansionOptions().withHierarchical(false);

    Parameters p1000 = new Parameters();
    p1000.addParameter("count", 1000);
    Parameters p1000again = new Parameters();
    p1000again.addParameter("count", 1000);
    Parameters p20000 = new Parameters();
    p20000.addParameter("count", 20000);
    Parameters version = new Parameters();
    version.addParameter("count", 1000);
    version.addParameter("system-version", new CanonicalType("http://example.org/cs|2"));

    CacheToken none = terminologyCache.generateExpandToken(valueSet, options);
    CacheToken empty = terminologyCache.generateExpandToken(valueSet, options, new Parameters());
    CacheToken t1000 = terminologyCache.generateExpandToken(valueSet, options, p1000);
    assertEquals(none.getRequest(), empty.getRequest());
    assertNotEquals(none.getRequest(), t1000.getRequest());
    assertEquals(t1000.getRequest(), terminologyCache.generateExpandToken(valueSet, options, p1000again).getRequest());
    assertNotEquals(t1000.getRequest(), terminologyCache.generateExpandToken(valueSet, options, p20000).getRequest());
    assertNotEquals(t1000.getRequest(), terminologyCache.generateExpandToken(valueSet, options, version).getRequest());

    // by url too
    assertNotEquals(terminologyCache.generateExpandToken("http://example.org/vs", options, p1000).getRequest(),
      terminologyCache.generateExpandToken("http://example.org/vs", options, p20000).getRequest());
    assertEquals(terminologyCache.generateExpandToken("http://example.org/vs", options).getRequest(),
      terminologyCache.generateExpandToken("http://example.org/vs", options, null).getRequest());
  }

  @Test
  public void testExpansionToken() throws IOException, URISyntaxException {
    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();
    valueSet.setUrl("dummyUrl");

    valueSet.getCompose().setIncludeList(Arrays.asList(include));
    valueSet.getCompose().setExcludeList(Arrays.asList(exclude));
    valueSet.getExpansion().setContainsList(Arrays.asList(containsComponent));

    CacheToken expansionToken = terminologyCache.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(false));
    CacheToken expansionTokenHierarchical = terminologyCache.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true));

    JsonElement actualExpansion = jsonParser.parse(expansionToken.getRequest());
    JsonElement expectedExpansion = getJsonFromFile("expansion.json");

    assertEquals(expectedExpansion, actualExpansion);

    JsonElement actualExpansionHierarchical = jsonParser.parse(expansionTokenHierarchical.getRequest());
    JsonElement expectedExpansionHierarchical = getJsonFromFile("expansionHierarchical.json");

    assertEquals(expectedExpansionHierarchical, actualExpansionHierarchical);

    assertEquals(terminologyCache.hashJson(expectedExpansion.toString()),
      terminologyCache.hashJson(actualExpansion.toString()));
    assertEquals(terminologyCache.hashJson(expectedExpansionHierarchical.toString()),
      terminologyCache.hashJson(actualExpansionHierarchical.toString()));

  }

  /**
   * An IG edits its ValueSets and CodeSystems without changing the version. The keys stay as they are; an answer
   * records what it depended on, and is dropped when the context loads something different for one of those
   */
  @Nested
  class DependencyTests {

    private static final String VS = "ValueSet http://example.org/fhir/ValueSet/test|1.0.0";
    private static final String CS = "CodeSystem http://example.org/fhir/CodeSystem/local";

    /** what the context would say: the state of each request, and how often it was asked */
    private final Map<String, String> states = new HashMap<>();
    private final AtomicInteger asked = new AtomicInteger();

    private TerminologyCache.DependencyResolver resolver() {
      return request -> {
        asked.incrementAndGet();
        return states.getOrDefault(request, TerminologyCache.ABSENT);
      };
    }

    private ValueSet valueSet() {
      ValueSet vs = new ValueSet();
      vs.setUrl("http://example.org/fhir/ValueSet/test");
      vs.setVersion("1.0.0");
      vs.getCompose().addInclude().setSystem("http://example.org/fhir/CodeSystem/local");
      return vs;
    }

    private ExpansionOptions options() {
      return new ExpansionOptions().withHierarchical(true);
    }

    private CacheToken expandToken(TerminologyCache cache, Map<String, String> dependencies) {
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      if (dependencies != null) {
        token.setDependencies(() -> new HashMap<>(dependencies));
      }
      return token;
    }

    private CacheToken validationToken(TerminologyCache cache, Map<String, String> dependencies) {
      CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, new Coding("http://example.org/fhir/CodeSystem/local", "a", null), valueSet(), new Parameters(), "Coding");
      if (dependencies != null) {
        token.setDependencies(() -> new HashMap<>(dependencies));
      }
      return token;
    }

    private ValidationResult valid() {
      return new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "valid", null);
    }

    private CacheToken subsumesToken(TerminologyCache cache, Map<String, String> dependencies) {
      Coding parent = new Coding("http://example.org/fhir/CodeSystem/local", "a", null);
      Coding child = new Coding("http://example.org/fhir/CodeSystem/local", "b", null);
      CacheToken token = cache.generateSubsumesToken(CacheTestUtils.validationOptions, parent, child, new Parameters());
      if (dependencies != null) {
        token.setDependencies(() -> new HashMap<>(dependencies));
      }
      return token;
    }

    @Test
    void testSubsumptionIsDroppedWhenTheCodeSystemChanges() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      cache.cacheSubsumes(subsumesToken(cache, states), true, true);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertEquals(Boolean.TRUE, cache.getSubsumes(subsumesToken(cache, null)));

      states.put(CS, "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getSubsumes(subsumesToken(cache, null)));
    }

    @Test
    void testSubsumptionIsCheckedInTheNextRun() throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cacheA = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheA.cacheSubsumes(subsumesToken(cacheA, Map.of(CS, "a")), true, true);
      cacheA.save();

      states.put(CS, "a");
      TerminologyCache cacheB = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheB.setDependencyResolver(resolver());
      cacheB.invalidate("http://example.org/fhir/CodeSystem/local");
      assertEquals(Boolean.TRUE, cacheB.getSubsumes(subsumesToken(cacheB, null)));

      states.put(CS, "b");
      TerminologyCache cacheC = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheC.setDependencyResolver(resolver());
      cacheC.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cacheC.getSubsumes(subsumesToken(cacheC, null)));
      deleteTempCacheDirectory(dir);
    }

    /**
     * What removeCS removes stays removed when the cache is saved, though it is still in the file until then: whether
     * or not it says what it depends on, and whether or not the file has a nonce (one from version control doesn't),
     * without which the save merges what is in the file
     */
    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void testRemovedAnswersDoNotComeBackFromTheFile(boolean hasDependencies, boolean hasNonce) throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cacheA = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      Map<String, String> dependencies = hasDependencies ? Map.of(CS, "a") : null;
      cacheA.cacheSubsumes(subsumesToken(cacheA, dependencies), true, true);
      cacheA.cacheValidation(validationToken(cacheA, dependencies), valid(), true);
      cacheA.save();
      if (!hasNonce) {
        for (File f : dir.toFile().listFiles((d, n) -> n.endsWith(".nonce"))) {
          Files.delete(f.toPath());
        }
      }

      TerminologyCache cacheB = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      assertEquals(Boolean.TRUE, cacheB.getSubsumes(subsumesToken(cacheB, null)));
      cacheB.removeCS("http://example.org/fhir/CodeSystem/local");
      assertNull(cacheB.getSubsumes(subsumesToken(cacheB, null)));
      cacheB.save();
      assertNull(cacheB.getSubsumes(subsumesToken(cacheB, null)));
      assertNull(cacheB.getValidation(validationToken(cacheB, null)));

      // an answer cached since is kept, and the next run has it
      cacheB.cacheSubsumes(subsumesToken(cacheB, null), false, true);
      cacheB.save();
      TerminologyCache cacheC = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      assertEquals(Boolean.FALSE, cacheC.getSubsumes(subsumesToken(cacheC, null)));
      if (!hasDependencies) {
        assertNull(cacheC.getValidation(validationToken(cacheC, null)));
      }
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testKeysDoNotDependOnTheDefinitions() throws IOException {
      // a hit costs what it did: the key is the ValueSet's url and version, and the options, as before
      TerminologyCache cache = createTerminologyCache();
      ValueSet edited = valueSet();
      edited.getCompose().getIncludeFirstRep().addConcept().setCode("b");
      assertEquals(cache.generateExpandToken(valueSet(), options()).getRequest(), cache.generateExpandToken(edited, options()).getRequest());
      assertEquals("{\"hierarchical\" : true, \"url\": \"http://example.org/fhir/ValueSet/test\", \"version\": \"1.0.0\"}\r\n", cache.generateExpandToken(valueSet(), options()).getRequest());
    }

    @Test
    void testChangedDependencyMisses() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(VS, "1");
      states.put(CS, "a");
      cache.cacheExpansion(expandToken(cache, states), new ValueSetExpansionOutcome(valueSet()), true);
      cache.cacheValidation(validationToken(cache, states), valid(), true);

      // loaded again, the same
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));
      assertNotNull(cache.getValidation(validationToken(cache, null)));

      // loaded again, edited
      states.put(CS, "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local|2.0");
      assertNull(cache.getExpansion(expandToken(cache, null)));
      assertNull(cache.getValidation(validationToken(cache, null)));
    }

    /** two threads ask at once, and one gets an answer, and the other a failure */
    @Test
    void testAFailureDoesNotReplaceAnAnswer() throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      ValidationResult failed = new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "timed out", TerminologyServiceErrorClass.SERVER_ERROR, null);
      cache.cacheValidation(validationToken(cache, null), valid(), true);
      cache.cacheValidation(validationToken(cache, null), failed, true);
      assertNull(cache.getValidation(validationToken(cache, null)).getErrorClass(), "the answer");

      cache.save();
      TerminologyCache next = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      assertNotNull(next.getValidation(validationToken(next, null)));
      deleteTempCacheDirectory(dir);
    }

    /** an answer that isn't to be saved replaces one that was: the old one isn't left behind in the file */
    @Test
    void testAnAnswerThatIsReplacedIsNotSaved() throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cache.cacheValidation(validationToken(cache, null), valid(), true);
      cache.cacheValidation(validationToken(cache, null), valid(), false);
      assertNotNull(cache.getValidation(validationToken(cache, null)));

      cache.save();
      TerminologyCache next = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      assertNull(next.getValidation(validationToken(next, null)));
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testAValueSetThatIsNotSavedIsNotWritten() throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cache.cacheValueSet(valueSet().getUrl(), new TerminologyCache.SourcedValueSet("http://tx.example.org", valueSet()), false);
      assertEquals(valueSet().getUrl(), cache.getValueSet(valueSet().getUrl()).getVs().getUrl());
      assertEquals(0, dir.toFile().listFiles((d, n) -> n.startsWith("vs-") && !n.startsWith("vs-externals")).length);
      cache.cacheValueSet(valueSet().getUrl(), new TerminologyCache.SourcedValueSet("http://tx.example.org", valueSet()), true);
      assertEquals(1, dir.toFile().listFiles((d, n) -> n.startsWith("vs-") && !n.startsWith("vs-externals")).length);
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testServerFailuresAreForgotten() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.cacheValidation(validationToken(cache, null), new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "timed out", TerminologyServiceErrorClass.SERVER_ERROR, null), true);
      cache.cacheExpansion(expandToken(cache, null), new ValueSetExpansionOutcome(valueSet()), true);
      cache.cacheValueSet("http://example.org/vs/failed", null, false);
      cache.cacheValueSet("http://example.org/vs/none", null, true);
      cache.cacheCodeSystem("http://example.org/cs/failed", null, false);
      cache.cacheCodeSystem("http://example.org/cs/none", null, true);
      assertNotNull(cache.getValidation(validationToken(cache, null)));

      cache.forgetServerFailures();

      assertNull(cache.getValidation(validationToken(cache, null)));
      assertNotNull(cache.getExpansion(expandToken(cache, null)), "an answer");
      assertFalse(cache.hasValueSet("http://example.org/vs/failed"));
      assertTrue(cache.hasValueSet("http://example.org/vs/none"), "not found is an answer");
      assertFalse(cache.hasCodeSystem("http://example.org/cs/failed"));
      assertTrue(cache.hasCodeSystem("http://example.org/cs/none"), "not found is an answer");
    }

    @Test
    void testServerFailuresAreOnlyRememberedForAWhile() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      ValueSetExpansionOutcome failed = new ValueSetExpansionOutcome("timed out", TerminologyServiceErrorClass.SERVER_ERROR, false);
      cache.cacheExpansion(expandToken(cache, null), failed, true);
      cache.cacheValidation(validationToken(cache, null), new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "timed out", TerminologyServiceErrorClass.SERVER_ERROR, null), true);
      cache.cacheSubsumes(subsumesToken(cache, null), true, true);
      cache.cacheValueSet("http://example.org/vs/failed", null, false);
      cache.cacheValueSet("http://example.org/vs/none", null, true);
      cache.cacheCodeSystem("http://example.org/cs/failed", null, false);
      cache.cacheCodeSystem("http://example.org/cs/none", null, true);
      assertNotNull(cache.getExpansion(expandToken(cache, null)));
      assertNotNull(cache.getValidation(validationToken(cache, null)));
      assertTrue(cache.hasValueSet("http://example.org/vs/failed"));
      assertTrue(cache.hasCodeSystem("http://example.org/cs/failed"));

      cache.setFailureMemoryMs(0); // they are all too old now

      assertNull(cache.getExpansion(expandToken(cache, null)));
      assertNull(cache.getValidation(validationToken(cache, null)));
      assertFalse(cache.hasValueSet("http://example.org/vs/failed"));
      assertFalse(cache.hasCodeSystem("http://example.org/cs/failed"));
      assertEquals(Boolean.TRUE, cache.getSubsumes(subsumesToken(cache, null)), "answers don't expire");
      assertTrue(cache.hasValueSet("http://example.org/vs/none"));
      assertTrue(cache.hasCodeSystem("http://example.org/cs/none"));
    }

    /**
     * That a server doesn't support a code system isn't kept for later runs, and is forgotten as a failure is - unless
     * errors are kept (as the tests that use recorded answers have it), and then it is an answer like any other
     */
    @Test
    void testAnUnsupportedCodeSystemIsForgottenLikeAFailure() throws IOException {
      boolean cacheErrors = TerminologyCache.isCacheErrors();
      try {
        TerminologyCache.setCacheErrors(false);
        TerminologyCache cache = createTerminologyCache();
        ValidationResult unsupported = new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "unknown code system", TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, null);
        cache.cacheValidation(validationToken(cache, null), unsupported, true);
        assertNotNull(cache.getValidation(validationToken(cache, null)));

        cache.forgetServerFailures();
        assertNull(cache.getValidation(validationToken(cache, null)));

        cache.cacheValidation(validationToken(cache, null), unsupported, true);
        assertNotNull(cache.getValidation(validationToken(cache, null)));
        cache.setFailureMemoryMs(0); // too old now
        assertNull(cache.getValidation(validationToken(cache, null)));

        TerminologyCache.setCacheErrors(true);
        cache.cacheValidation(validationToken(cache, null), unsupported, true);
        cache.forgetServerFailures();
        assertNotNull(cache.getValidation(validationToken(cache, null)), "kept, so it's an answer");
      } finally {
        TerminologyCache.setCacheErrors(cacheErrors);
      }
    }

    @Test
    void testDroppedMessageSaysWhatChanged() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      cache.cacheExpansion(expandToken(cache, states), new ValueSetExpansionOutcome(valueSet()), true);
      cache.cacheValidation(validationToken(cache, states), valid(), true);
      states.put(CS, "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      cache.cacheSubsumes(subsumesToken(cache, states), true, true);
      cache.invalidateRemoved("http://example.org/fhir/CodeSystem/local");
      assertEquals("Terminology cache: 3 cached answers were dropped, to be worked out again when needed, because of what changed since: "
        + CS + " changed (2), http://example.org/fhir/CodeSystem/local was removed (1)", cache.droppedMessage());
    }

    @Test
    void testDroppedMessageNamesOnlyTheFirstFew() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      for (int i = 1; i <= 7; i++) {
        String url = "http://example.org/fhir/CodeSystem/cs" + i;
        cache.cacheSubsumes(subsumesToken(cache, Map.of(url, "a")), true, true);
        cache.invalidateRemoved(url);
      }
      assertTrue(cache.droppedMessage().endsWith("/cs5 was removed (1), and 2 more"), cache.droppedMessage());
    }

    @Test
    void testHitsDoNoDependencyWork() throws IOException {
      // what an answer depends on is worked out on a miss, before the answer is, and checked only after the context
      // loads something it depends on
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      AtomicInteger worked = new AtomicInteger();
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      token.setDependencies(() -> {
        worked.incrementAndGet();
        return Map.of(CS, "a");
      });
      assertNull(cache.getExpansion(token));
      assertEquals(1, worked.get());
      cache.cacheExpansion(token, new ValueSetExpansionOutcome(valueSet()), true);
      assertEquals(1, worked.get());

      asked.set(0);
      for (int i = 0; i < 10; i++) {
        assertNotNull(cache.getExpansion(token));
      }
      assertEquals(1, worked.get());
      assertEquals(0, asked.get());

      // something nothing depends on
      cache.invalidate("http://example.org/fhir/CodeSystem/other");
      assertNotNull(cache.getExpansion(token));
      assertEquals(0, asked.get());

      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(token));
      assertEquals(1, asked.get());
      assertNotNull(cache.getExpansion(token));
      assertEquals(1, asked.get());
    }

    @Test
    void testAbsentDependencyIsNotAChangeButADroppedOneIs() throws IOException {
      // the context may not have loaded it yet, so a deletion between runs isn't seen
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      cache.invalidateRemoved("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testDependenciesAreCheckedInTheNextRun() throws IOException {
      Path dir = createTempCacheDirectory();
      TerminologyCache cacheA = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheA.cacheExpansion(expandToken(cacheA, Map.of(VS, "1", CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cacheA.cacheValidation(validationToken(cacheA, Map.of(VS, "1", CS, "a")), valid(), true);
      cacheA.save();
      assertTrue(Files.readString(dir.resolve(expandToken(cacheA, null).getName() + ".cache")).contains("\"depends-on\""));

      // the next run, the same definitions
      states.put(VS, "1");
      states.put(CS, "a");
      TerminologyCache cacheB = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheB.setDependencyResolver(resolver());
      assertNotNull(cacheB.getExpansion(expandToken(cacheB, null)));
      assertNotNull(cacheB.getValidation(validationToken(cacheB, null)));

      // the next run, an edited code system: the entries are dropped when the context loads it
      states.put(CS, "b");
      TerminologyCache cacheC = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheC.setDependencyResolver(resolver());
      asked.set(0);
      cacheC.invalidate("http://example.org/fhir/ValueSet/test");
      cacheC.invalidate("http://example.org/fhir/CodeSystem/local");
      assertEquals(2, asked.get());
      assertNull(cacheC.getExpansion(expandToken(cacheC, null)));
      assertNull(cacheC.getValidation(validationToken(cacheC, null)));
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testEntryWithoutDependenciesIsUsedAsBefore() throws IOException {
      Path dir = createTempCacheDirectory();
      String name = expandToken(new TerminologyCache(new Object(), null, TestingUtilities.getSharedWorkerContext()), null).getName();
      // an entry written before dependencies were kept
      String marker = "-------------------------------------------------------------------------------------";
      Files.writeString(dir.resolve(name + ".cache"), marker + "\r\n"
        + "{\"hierarchical\" : true, \"url\": \"http://example.org/fhir/ValueSet/test\", \"version\": \"1.0.0\"}\r\n####\r\n"
        + "e: {\r\n  \"error\" : \"old entry\",\r\n  \"class\" : \"UNKNOWN\"\r\n}\r\n"
        + marker + "\r\n", StandardCharsets.UTF_8);

      states.put(CS, "b");
      TerminologyCache cache = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cache.setDependencyResolver(resolver());
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      ValueSetExpansionOutcome res = cache.getExpansion(expandToken(cache, null));
      assertNotNull(res);
      assertEquals("old entry", res.getError());
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testDependencyThatCantBeLoadedHasChanged() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      states.put(CS, TerminologyCache.FAILED);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testDependencyThatCantBeCheckedMisses() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(request -> {
        throw new RuntimeException("proxy failed");
      });
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testCodeSystemWithoutContentIsLikeAnAbsentOne() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      cache.cacheExpansion(expandToken(cache, Map.of(CS, TerminologyCache.ABSENT)), new ValueSetExpansionOutcome(valueSet()), true);
      // a not-present stub is loaded: the answer still came from the server
      states.put(CS, TerminologyCache.NO_CONTENT);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      // a complete code system becomes a not-present one
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testFetchedFromAServerIsLikeAnAbsentOne() throws IOException {
      // a code system only the server has is fetched for a later request (a rendering, say): the server had it all along
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      cache.cacheExpansion(expandToken(cache, Map.of(CS, TerminologyCache.ABSENT)), new ValueSetExpansionOutcome(valueSet()), true);
      states.put(CS, TerminologyCache.FETCHED + "a");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      // and is the same as one loaded with that content
      cache.cacheExpansion(expandToken(cache, Map.of(CS, TerminologyCache.FETCHED + "a")), new ValueSetExpansionOutcome(valueSet()), true);
      states.put(CS, "a");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      states.put(CS, TerminologyCache.FETCHED + "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testDependenciesAreTakenBeforeTheAnswerIsWorkedOut() throws IOException {
      // the code system is edited while the answer is worked out from the old one
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      token.setDependencies(() -> new HashMap<>(states));
      assertNull(cache.getExpansion(token));
      states.put(CS, "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      cache.cacheExpansion(token, new ValueSetExpansionOutcome(valueSet()), true);
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testAnswerWhoseDependenciesCantBeWorkedOutIsNotStored() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      token.setDependencies(() -> {
        throw new RuntimeException("unable to load an import");
      });
      cache.cacheExpansion(token, new ValueSetExpansionOutcome(valueSet()), true);
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testEntriesFromAnotherProcessAreKeptButNotUsed() throws IOException {
      // what they depend on was checked against the other process's context
      Path dir = createTempCacheDirectory();
      states.put(CS, "b");
      TerminologyCache cacheB = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheB.setDependencyResolver(resolver());
      TerminologyCache cacheA = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheA.cacheExpansion(expandToken(cacheA, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cacheA.cacheValidation(validationToken(cacheA, Map.of(CS, "b")), valid(), true);
      cacheA.save();

      // B saves, and takes in what A wrote
      ValueSet other = valueSet();
      other.setVersion("2.0.0");
      cacheB.cacheExpansion(cacheB.generateExpandToken(other, options()), new ValueSetExpansionOutcome(other), true);
      cacheB.save();
      assertNull(cacheB.getValidation(validationToken(cacheB, null)));
      assertNull(cacheB.getExpansion(expandToken(cacheB, null)));

      // the next run uses them, and checks them as the context loads what they depend on
      TerminologyCache cacheC = new TerminologyCache(new Object(), dir.toString(), TestingUtilities.getSharedWorkerContext());
      cacheC.setDependencyResolver(resolver());
      cacheC.invalidate("http://example.org/fhir/CodeSystem/local");
      assertNotNull(cacheC.getValidation(validationToken(cacheC, null)));
      assertNull(cacheC.getExpansion(expandToken(cacheC, null)));
      deleteTempCacheDirectory(dir);
    }

    @Test
    void testHitAfterAnUnrelatedLoadDoesNoDependencyWork() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cache.cacheValidation(validationToken(cache, Map.of(CS, "a")), valid(), true);

      asked.set(0);
      for (int i = 0; i < 100; i++) {
        cache.invalidate("http://example.org/fhir/CodeSystem/other" + i);
      }
      cache.invalidateRemoved("http://example.org/fhir/ValueSet/other");
      AtomicInteger worked = new AtomicInteger();
      CacheToken expansion = expandToken(cache, null);
      expansion.setDependencies(() -> {
        worked.incrementAndGet();
        return Map.of(CS, "a");
      });
      CacheToken validation = validationToken(cache, null);
      validation.setDependencies(expansion.getDependencies());
      assertNotNull(cache.getExpansion(expansion));
      assertNotNull(cache.getValidation(validation));
      assertEquals(0, asked.get());
      assertEquals(0, worked.get());
    }

    @Test
    void testImportFetchedForTheAnswerDoesNotMissAgain() throws IOException {
      // an import that isn't loaded is fetched from a server while the answer is worked out, and the context loads it
      String imp = "ValueSet http://example.org/fhir/ValueSet/import";
      String imported = "ValueSet http://example.org/fhir/ValueSet/imported";
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      token.setDependencies(() -> {
        Map<String, String> res = new HashMap<>();
        res.put(CS, states.get(CS));
        res.put(imp, states.getOrDefault(imp, TerminologyCache.ABSENT));
        if (states.containsKey(imp)) {
          // what it imports is only known once it is there
          res.put(imported, states.getOrDefault(imported, TerminologyCache.ABSENT));
        }
        return res;
      });
      assertNull(cache.getExpansion(token));
      states.put(imp, TerminologyCache.FETCHED + "i");
      states.put(imported, "j");
      cache.invalidate("http://example.org/fhir/ValueSet/import");
      cache.invalidate("http://example.org/fhir/ValueSet/imported");
      cache.cacheExpansion(token, new ValueSetExpansionOutcome(valueSet()), true);
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      // loaded again as it was
      cache.invalidate("http://example.org/fhir/ValueSet/import");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));
      // not fetched yet, in the next run say
      states.remove(imp);
      cache.invalidate("http://example.org/fhir/ValueSet/import");
      assertNotNull(cache.getExpansion(expandToken(cache, null)));

      // what it imports changes
      states.put(imported, "k");
      cache.invalidate("http://example.org/fhir/ValueSet/imported");
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    @Test
    void testLoadingAChangedDependencyDropsWhatDependsOnIt() throws IOException {
      String other = "CodeSystem http://example.org/fhir/CodeSystem/other";
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      states.put(other, "o");
      cache.cacheExpansion(expandToken(cache, Map.of(CS, "a")), new ValueSetExpansionOutcome(valueSet()), true);
      cache.cacheValidation(validationToken(cache, Map.of(other, "o")), valid(), true);

      states.put(CS, "b");
      asked.set(0);
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      assertEquals(1, asked.get());
      assertNull(cache.getExpansion(expandToken(cache, null)));
      assertNotNull(cache.getValidation(validationToken(cache, null)));
      assertEquals(1, asked.get());
    }

    @Test
    void testAnswerWorkedOutWithoutALookUpTakesItsDependenciesFirst() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      cache.setDependencyResolver(resolver());
      states.put(CS, "a");
      CacheToken token = cache.generateExpandToken(valueSet(), options());
      token.setDependencies(() -> new HashMap<>(states));
      cache.captureDependencies(token);
      states.put(CS, "b");
      cache.invalidate("http://example.org/fhir/CodeSystem/local");
      cache.cacheExpansion(token, new ValueSetExpansionOutcome(valueSet()), true);
      assertNull(cache.getExpansion(expandToken(cache, null)));
    }

    private CodeSystem codeSystem(String display) {
      CodeSystem cs = new CodeSystem();
      cs.setUrl("http://example.org/fhir/CodeSystem/local");
      cs.setVersion("1.0.0");
      cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
      cs.addConcept().setCode("a").setDisplay(display);
      return cs;
    }

    @Test
    void testContentDigestIsTheContent() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      String digest = cache.contentDigest(codeSystem("A"));
      assertEquals(digest, cache.contentDigest(codeSystem("A")));
      assertNotEquals(digest, cache.contentDigest(codeSystem("A changed")));

      // narrative and metadata don't change an answer
      CodeSystem renarrated = codeSystem("A");
      renarrated.setTitle("A new title");
      renarrated.setDate(new Date());
      renarrated.getText().setStatus(Narrative.NarrativeStatus.GENERATED);
      assertEquals(digest, cache.contentDigest(renarrated));

      // an expansion warns about draft content
      CodeSystem draft = codeSystem("A");
      draft.setStatus(Enumerations.PublicationStatus.DRAFT);
      assertNotEquals(digest, cache.contentDigest(draft));
      CodeSystem trialUse = codeSystem("A");
      trialUse.addExtension("http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status", new CodeType("trial use "));
      assertNotEquals(digest, cache.contentDigest(trialUse));
      // but not one the publisher propagated from the IG: it adds that after the code system is loaded
      CodeSystem propagated = codeSystem("A");
      CodeType derived = new CodeType("trial-use");
      derived.addExtension(ExtensionDefinitions.EXT_FMM_DERIVED, new CanonicalType("http://example.org/fhir/ImplementationGuide/ig"));
      propagated.addExtension(ExtensionDefinitions.EXT_STANDARDS_STATUS, derived);
      propagated.addExtension(ExtensionDefinitions.EXT_FMM_LEVEL, new IntegerType(3));
      propagated.addExtension(ExtensionDefinitions.EXT_WORKGROUP, new CodeType("vocab"));
      assertEquals(digest, cache.contentDigest(propagated));
      assertNotEquals(cache.contentDigest(propagated), cache.contentDigest(trialUse));

      // whether a supplement is used without being named is decided by the code system itself
      CodeSystem global = codeSystem("A");
      global.addExtension(ExtensionDefinitions.EXT_SUPPL_GLOBAL, new BooleanType(true));
      assertNotEquals(digest, cache.contentDigest(global));

      // a contained code system is given a new urn:uuid: every run
      CodeSystem a = codeSystem("A");
      a.setUrl("urn:uuid:" + java.util.UUID.randomUUID());
      CodeSystem b = codeSystem("A");
      b.setUrl("urn:uuid:" + java.util.UUID.randomUUID());
      assertEquals(cache.contentDigest(a), cache.contentDigest(b));
    }

    @Test
    void testValueSetDigestIsTheDefinition() throws IOException {
      TerminologyCache cache = createTerminologyCache();
      String digest = cache.contentDigest(valueSet());
      ValueSet edited = valueSet();
      edited.getCompose().getIncludeFirstRep().addConcept().setCode("b");
      assertNotEquals(digest, cache.contentDigest(edited));

      // an expansion added to it, by the publisher say, is not part of the definition
      ValueSet expanded = valueSet();
      expanded.getExpansion().addContains().setCode("a");
      assertEquals(digest, cache.contentDigest(expanded));

      // a supplement that isn't global is only used when the ValueSet names it
      ValueSet named = valueSet();
      named.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType("http://example.org/fhir/CodeSystem/supplement"));
      assertNotEquals(digest, cache.contentDigest(named));
    }
  }

  @Test
  public void testGetVSEssence() throws IOException {
    ValueSet.ValueSetExpansionParameterComponent vsepc = new ValueSet.ValueSetExpansionParameterComponent().setName("dummyValueSetExpansionParameterComponent");

    ValueSet vs = new ValueSet();
    vs.getExpansion().setParameterList(Arrays.asList(vsepc));
    vs.getExpansion().setContainsList(Arrays.asList(new ValueSet.ValueSetExpansionContainsComponent().setCode("dummyVSExpansionContainsComponent")));
    vs.getExpansion().setIdentifier("dummyIdentifier");
    vs.getExpansion().setTimestamp(new Date());

    assertTrue(vs.getExpansion().hasIdentifier());

    TerminologyCache cache = createTerminologyCache();
    ValueSet vse = cache.getVSEssense(vs);

    assertEquals(vs.getExpansion().getParameterList(), vse.getExpansion().getParameterList());
    assertEquals(vs.getExpansion().getContainsList(), vse.getExpansion().getContainsList());

    assertFalse(vse.getExpansion().hasIdentifier());
    assertFalse(vse.getExpansion().hasTimestamp());
  }

  private List<ValueSet.ValueSetExpansionContainsComponent> createContainsArray(int size) {
    return IntStream.range(0, size).boxed()
      .map(value -> new ValueSet.ValueSetExpansionContainsComponent().setCode("dummyVSExpansionContainsComponent"
        + value)).collect(Collectors.toList());
  }

  private static Stream<Arguments> under1000IntParams() {
    return getIntParams(0, 1000);
  }

  private static Stream<Arguments> over1000IntParams() {
    return getIntParams(1001, 1100);
  }

  private static Stream<Arguments> getIntParams(int min, int max) {
    return new Random().ints(5, min, max).boxed().map( value ->
      Arguments.of(value)
    );
  }

  @ParameterizedTest
  @MethodSource("under1000IntParams")
  void testExtractedUnder1000(int max) throws IOException {
    TerminologyCache cache = createTerminologyCache();
    ValueSet vs = new ValueSet();

    List<ValueSet.ValueSetExpansionContainsComponent> list = createContainsArray(max);

    vs.setUrl("http://dummy.org");
    vs.getExpansion().setContainsList(list);

    org.hl7.fhir.model.core.formats.JsonParser json = new org.hl7.fhir.model.core.formats.JsonParser(TestingUtilities.getSharedWorkerContext().getModelContext());
    json.setOutputStyle(OutputStyle.PRETTY);
    String extracted = cache.extracted(json, vs);

    JsonElement element = jsonParser.parse(extracted);
    final int expansionSize = element.getAsJsonObject().has("expansion")
      ? element.getAsJsonObject().getAsJsonObject("expansion").getAsJsonArray("contains").size()
      : 0;
    assertEquals(max, expansionSize);
  }

  @ParameterizedTest
  @MethodSource("over1000IntParams")
  public void testExtractedOver1000(int max) throws IOException {

    TerminologyCache cache = createTerminologyCache();
    ValueSet vs = new ValueSet();

    List<ValueSet.ValueSetExpansionContainsComponent> list = createContainsArray(max);

    vs.setUrl("http://dummy.org");
    vs.getExpansion().setContainsList(list);

    org.hl7.fhir.model.core.formats.JsonParser json = new org.hl7.fhir.model.core.formats.JsonParser(TestingUtilities.getSharedWorkerContext().getModelContext());
    json.setOutputStyle(OutputStyle.PRETTY);
    String extracted = cache.extracted(json, vs);

    assertEquals("http://dummy.org", extracted);
  }

  @ParameterizedTest
  @CsvSource({
    "http://terminology.hl7.org/CodeSystem/id,id",
    "http://hl7.org/fhir/id,id",
    "http://hl7.org/fhir/sid/id,id",
    "http://www.nlm.nih.gov/research/umls/rxnorm,rxnorm",
    "http://snomed.info/sct,snomed",
    "http://www.nlm.nih.gov/research/umls/rxnorm,rxnorm",
    "http://loinc.org,loinc",
    "http://unitsofmeasure.org,ucum",
    "urn:iso:std:iso:id,isoid",
    "urn:ietf:bcp:47,lang",
    "urn:ietf:bcp:13,mimetypes",
    "urn:iso:std:iso:11073:10101,11073",
    "my://random/system?with#chars,my___random_systemXwithXchars",
    "http://dicom.nema.org/resources/ontology/DCM,dicom"
  })
  public void testCacheTokenGeneration(String system, String expectedName) throws IOException, URISyntaxException {

    TerminologyCache terminologyCache = createTerminologyCache();
    ValueSet valueSet = new ValueSet();
    {
      Coding coding = new Coding();
      coding.setSystem(system);
      CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
        coding, valueSet, new Parameters());
      assertEquals(expectedName, cacheToken.getName());
    }
    {
      Coding coding = new Coding();
      coding.setSystem(system + "|dummyVersion");
      CacheToken cacheToken = terminologyCache.generateValidationToken(CacheTestUtils.validationOptions,
        coding, valueSet, new Parameters());
      assertEquals(expectedName + "_dummyVersion", cacheToken.getName());
    }
  }

  @Test
  void testHashJsonHandlesDifferentEndOfLine() throws IOException {
    TerminologyCache terminologyCache = createTerminologyCache();
    String newLineJson = "{\n" +
        "  \"resourceType\": \"ValueSet\",\n" +
        "  \"id\": \"dummyId\"\n" +
        "}";
    String newLineAndCarriageReturnJson = "{\r\n" +
        "  \"resourceType\": \"ValueSet\",\r\n" +
        "  \"id\": \"dummyId\"\r\n" +
        "}";
    String newLineToken = terminologyCache.hashJson(newLineJson);
    String newLineAndCarriageReturnToken = terminologyCache.hashJson(newLineAndCarriageReturnJson);

    assertEquals(newLineToken, newLineAndCarriageReturnToken);
  }

  @Test
  void testHashJsonHandlesLeadingAndTrailingWhitespace() throws IOException {
    TerminologyCache terminologyCache = createTerminologyCache();
    String paddedJson = "   {\n" +
      "  \"resourceType\": \"ValueSet\",\n" +
      "  \"id\": \"dummyId\"\n" +
      "}\n   ";
    String json = "{\n" +
      "  \"resourceType\": \"ValueSet\",\n" +
      "  \"id\": \"dummyId\"\n" +
      "}";
    String paddedJsonToken = terminologyCache.hashJson(paddedJson);
    String jsonToken = terminologyCache.hashJson(json);

    assertEquals(paddedJsonToken, jsonToken);
  }

  @Test
  void testHashJsonNormalizesLoneAndPairedCarriageReturns() throws IOException {
    TerminologyCache terminologyCache = createTerminologyCache();
    // Lone \r and \r\n are both normalized to \n before hashing.
    assertEquals(terminologyCache.hashJson("a\nb\nc"), terminologyCache.hashJson("a\rb\rc"));
    assertEquals(terminologyCache.hashJson("a\nb\nc"), terminologyCache.hashJson("a\r\nb\r\nc"));
    // Mixed line endings collapse to the same value.
    assertEquals(terminologyCache.hashJson("a\nb\nc"), terminologyCache.hashJson("a\rb\r\nc"));
  }

  @Test
  void testHashJsonDistinguishesDifferentContent() throws IOException {
    TerminologyCache terminologyCache = createTerminologyCache();
    assertNotEquals(terminologyCache.hashJson("{\"a\":1}"), terminologyCache.hashJson("{\"a\":2}"));
  }

  @Test
  void testHashJsonAvoidsKnownHashCodeCollision() throws IOException {
    // "Aa" and "BB" share the same 32-bit String.hashCode() (2112); the widened key must
    // give them distinct hashes so they can't collide onto the same cache entry.
    TerminologyCache terminologyCache = createTerminologyCache();
    assertEquals(2112, "Aa".hashCode());
    assertEquals(2112, "BB".hashCode());
    assertNotEquals(terminologyCache.hashJson("Aa"), terminologyCache.hashJson("BB"));
  }

  @Test
  void testDistinctRequestsGetDistinctEntries() throws IOException {
    // Two requests in the same named-cache bucket (same system) must not collide:
    // each token must retrieve its own result, never the other's.
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    Coding coding1 = new Coding().setSystem("http://example.org/sys").setCode("code1");
    Coding coding2 = new Coding().setSystem("http://example.org/sys").setCode("code2");

    CacheToken token1 = cache.generateValidationToken(CacheTestUtils.validationOptions, coding1, valueSet, new Parameters());
    CacheToken token2 = cache.generateValidationToken(CacheTestUtils.validationOptions, coding2, valueSet, new Parameters());

    assertEquals(token1.getName(), token2.getName());
    assertNotEquals(token1.getRequest(), token2.getRequest());

    cache.cacheValidation(token1, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "first", null), false);
    cache.cacheValidation(token2, new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "second", null), false);

    assertEquals("first", cache.getValidation(token1).getMessage());
    assertEquals(ValidationMessage.IssueSeverity.INFORMATION, cache.getValidation(token1).getSeverity());
    assertEquals("second", cache.getValidation(token2).getMessage());
    assertEquals(ValidationMessage.IssueSeverity.ERROR, cache.getValidation(token2).getSeverity());
  }

  @Test
  void testHitAndMissCountersTrackLookups() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());

    assertNull(cache.getValidation(token));
    assertEquals(1, cache.getRequestCount());
    assertEquals(0, cache.getHitCount());
    assertEquals(1, cache.getNetworkCount());

    cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v", null), false);

    assertNotNull(cache.getValidation(token));
    assertEquals(2, cache.getRequestCount());
    assertEquals(1, cache.getHitCount());
    assertEquals(1, cache.getNetworkCount());
  }

  @Test
  void testPersistentUpdateReplacesEntryRatherThanDuplicating() throws IOException {
    // Re-caching the same token must replace the persisted entry, not append a duplicate.
    // getReport() counts entries across buckets, so it externally reflects the list size.
    // Use an isolated (empty) cache so the count reflects only what this test adds.
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());

    cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "first", null), true);
    assertThat(cache.getReport()).contains("report: 1 entries");

    cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.ERROR, "second", null), true);
    assertThat(cache.getReport()).contains("report: 1 entries");
    assertEquals("second", cache.getValidation(token).getMessage());
  }

  @Test
  void testSubsumesCacheRoundTrip() throws IOException {
    Object lock = new Object();
    Path dir = createTempCacheDirectory();
    TerminologyCache cacheA = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());

    Coding parent = new Coding().setSystem("http://example.org/sys").setCode("parent");
    Coding child = new Coding().setSystem("http://example.org/sys").setCode("child");

    CacheToken token = cacheA.generateSubsumesToken(CacheTestUtils.validationOptions, parent, child, new Parameters());
    assertNull(cacheA.getSubsumes(token));

    cacheA.cacheSubsumes(token, Boolean.TRUE, true);
    assertEquals(Boolean.TRUE, cacheA.getSubsumes(token));

    // Writes are debounced, so flush before reading from a second cache.
    cacheA.save();

    TerminologyCache cacheB = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());
    Boolean reloaded = cacheB.getSubsumes(cacheA.generateSubsumesToken(CacheTestUtils.validationOptions, parent, child, new Parameters()));
    assertEquals(Boolean.TRUE, reloaded);

    deleteTempCacheDirectory(dir);
  }

  @Test
  void testRemoveCSDropsBucket() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding().setSystem("http://snomed.info/sct").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());
    assertEquals("snomed", token.getName());

    cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v", null), false);
    assertNotNull(cache.getValidation(token));

    cache.removeCS("http://snomed.info/sct");
    assertNull(cache.getValidation(token));
  }

  @Test
  void testNoCachingDisablesStorage() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code");
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());

    TerminologyCache.setNoCaching(true);
    try {
      cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v", null), false);
      assertNull(cache.getValidation(token));
    } finally {
      TerminologyCache.setNoCaching(false);
    }
  }

  @Test
  void testGetServerIdIsStableAndPersists() throws IOException {
    Object lock = new Object();
    Path dir = createTempCacheDirectory();
    TerminologyCache cacheA = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());

    String id = cacheA.getServerId("https://tx.fhir.org/r4");
    assertEquals("tx.fhir.org.r4", id);
    assertEquals(id, cacheA.getServerId("https://tx.fhir.org/r4"));

    // A fresh cache over the same folder loads the persisted server map from servers.ini.
    TerminologyCache cacheB = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());
    assertEquals(id, cacheB.getServerId("https://tx.fhir.org/r4"));

    deleteTempCacheDirectory(dir);
  }

  @Test
  void testGetServerIdDisambiguatesCollidingAddresses() throws IOException {
    Object lock = new Object();
    Path dir = createTempCacheDirectory();
    TerminologyCache cache = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());

    // http:// and https:// of the same host strip to the same base id, so the second must
    // get a clean, well-formed suffix (the old code produced a malformed "..tx.fhir.org.r42").
    assertEquals("tx.fhir.org.r4", cache.getServerId("http://tx.fhir.org/r4"));
    assertEquals("tx.fhir.org.r42", cache.getServerId("https://tx.fhir.org/r4"));
    // Each address keeps its own stable id on repeat lookups.
    assertEquals("tx.fhir.org.r4", cache.getServerId("http://tx.fhir.org/r4"));
    assertEquals("tx.fhir.org.r42", cache.getServerId("https://tx.fhir.org/r4"));

    deleteTempCacheDirectory(dir);
  }

  @Test
  void testLoadSkipsMalformedEntryAndLoadsTheRest() throws IOException {
    // A single malformed entry must be skipped without aborting the rest of the file.
    Object lock = new Object();
    Path dir = createTempCacheDirectory();
    TerminologyCache cacheA = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());

    ValueSet valueSet = new ValueSet();
    Coding coding1 = new Coding().setSystem("http://example.org/sys").setCode("code1");
    Coding coding2 = new Coding().setSystem("http://example.org/sys").setCode("code2");

    CacheToken token1 = cacheA.generateValidationToken(CacheTestUtils.validationOptions, coding1, valueSet, new Parameters());
    CacheToken token2 = cacheA.generateValidationToken(CacheTestUtils.validationOptions, coding2, valueSet, new Parameters());

    cacheA.cacheValidation(token1, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "first", null), true);
    cacheA.cacheValidation(token2, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "second", null), true);
    cacheA.save();

    // Both entries share one named-cache file. Inject a malformed entry (no '####' break)
    // as the first segment, ahead of both good entries. The entry separator is the file's
    // own first line, so we don't depend on the private marker constant.
    File cacheFile = findCacheFile(dir);
    String content = new String(Files.readAllBytes(cacheFile.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    int firstLineEnd = content.indexOf('\n') + 1;
    String marker = content.substring(0, firstLineEnd - 1).replace("\r", "");
    String corrupted = content.substring(0, firstLineEnd)
      + "this entry has no break separator\r\n" + marker + "\r\n"
      + content.substring(firstLineEnd);
    Files.write(cacheFile.toPath(), corrupted.getBytes(java.nio.charset.StandardCharsets.UTF_8));

    // Loading the corrupted file must not throw, and both good entries must survive.
    TerminologyCache cacheB = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());
    ValidationResult r1 = cacheB.getValidation(cacheA.generateValidationToken(CacheTestUtils.validationOptions, coding1, valueSet, new Parameters()));
    ValidationResult r2 = cacheB.getValidation(cacheA.generateValidationToken(CacheTestUtils.validationOptions, coding2, valueSet, new Parameters()));
    assertNotNull(r1);
    assertNotNull(r2);
    assertEquals("first", r1.getMessage());
    assertEquals("second", r2.getMessage());

    deleteTempCacheDirectory(dir);
  }

  @Test
  void testPersistentEntriesAreCappedFifo() throws IOException {
    int original = TerminologyCache.getMaxEntriesPerCache();
    TerminologyCache.setMaxEntriesPerCache(3);
    try {
      TerminologyCache cache = createEmptyTerminologyCache();
      ValueSet valueSet = new ValueSet();
      CacheToken[] tokens = new CacheToken[5];
      for (int i = 0; i < 5; i++) {
        Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code" + i);
        tokens[i] = cache.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());
        cache.cacheValidation(tokens[i], new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v" + i, null), true);
      }
      // FIFO: the two oldest entries are evicted, the newest three remain.
      assertThat(cache.getReport()).contains("report: 3 entries");
      assertNull(cache.getValidation(tokens[0]));
      assertNull(cache.getValidation(tokens[1]));
      assertEquals("v2", cache.getValidation(tokens[2]).getMessage());
      assertEquals("v3", cache.getValidation(tokens[3]).getMessage());
      assertEquals("v4", cache.getValidation(tokens[4]).getMessage());
    } finally {
      TerminologyCache.setMaxEntriesPerCache(original);
    }
  }

  @Test
  void testLoadTrimsOversizedCacheToLimit() throws IOException {
    int original = TerminologyCache.getMaxEntriesPerCache();
    try {
      Object lock = new Object();
      Path dir = createTempCacheDirectory();
      ValueSet valueSet = new ValueSet();

      // Write 5 entries with a generous limit so the file legitimately holds all of them.
      TerminologyCache.setMaxEntriesPerCache(5000);
      TerminologyCache cacheA = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());
      for (int i = 0; i < 5; i++) {
        Coding coding = new Coding().setSystem("http://example.org/sys").setCode("code" + i);
        CacheToken token = cacheA.generateValidationToken(CacheTestUtils.validationOptions, coding, valueSet, new Parameters());
        cacheA.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v" + i, null), true);
      }
      cacheA.save();

      // Reload with a tighter limit: only the newest 3 entries survive the load.
      TerminologyCache.setMaxEntriesPerCache(3);
      TerminologyCache cacheB = new TerminologyCache(lock, dir.toString(),TestingUtilities.getSharedWorkerContext());
      assertThat(cacheB.getReport()).contains("3 entries");
      assertNull(cacheB.getValidation(cacheA.generateValidationToken(CacheTestUtils.validationOptions,
        new Coding().setSystem("http://example.org/sys").setCode("code0"), valueSet, new Parameters())));
      assertNotNull(cacheB.getValidation(cacheA.generateValidationToken(CacheTestUtils.validationOptions,
        new Coding().setSystem("http://example.org/sys").setCode("code4"), valueSet, new Parameters())));

      deleteTempCacheDirectory(dir);
    } finally {
      TerminologyCache.setMaxEntriesPerCache(original);
    }
  }

  @Test
  void testGetValidationAfterUnloadThrows() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions,
      new Coding().setSystem("http://example.org/sys").setCode("code"), new ValueSet(), new Parameters());
    cache.unload();
    assertThrows(IllegalStateException.class, () -> cache.getValidation(token));
  }

  @Test
  void testCacheValidationAfterUnloadThrows() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions,
      new Coding().setSystem("http://example.org/sys").setCode("code"), new ValueSet(), new Parameters());
    cache.unload();
    assertThrows(IllegalStateException.class,
      () -> cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "v", null), false));
  }

  @Test
  void testGetExpansionAfterUnloadThrows() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    ValueSet valueSet = new ValueSet();
    valueSet.setUrl("http://example.org/vs");
    valueSet.setVersion("1.0.0");
    CacheToken token = cache.generateExpandToken(valueSet, new ExpansionOptions().withHierarchical(true));
    cache.unload();
    assertThrows(IllegalStateException.class, () -> cache.getExpansion(token));
  }

  @Test
  void testGetSubsumesAfterUnloadThrows() throws IOException {
    TerminologyCache cache = createEmptyTerminologyCache();
    CacheToken token = cache.generateSubsumesToken(CacheTestUtils.validationOptions,
      new Coding().setSystem("http://example.org/sys").setCode("parent"),
      new Coding().setSystem("http://example.org/sys").setCode("child"), new Parameters());
    cache.unload();
    assertThrows(IllegalStateException.class, () -> cache.getSubsumes(token));
  }

  private File findCacheFile(Path dir) throws IOException {
    for (File f : ManagedFileAccess.file(dir.toString()).listFiles()) {
      if (f.getName().endsWith(".cache")) {
        return f;
      }
    }
    throw new AssertionError("no .cache file found in " + dir);
  }

  private static final long HASH_JSON_SPEED_SEED = 0xC0FFEEBABEL;



  @Nested
  class HashJsonSpeedTests {
    private static Stream<Arguments> hashJsonSpeedInputs() {
      return Stream.of(
        // 100M characters a case: about 0.15s on a developer machine, so the timeout leaves
        // plenty of room for a slow, busy CI agent while still catching a hash that has gone
        // quadratic or started allocating. (At 1G characters a case, ~1.5s locally, the first
        // case timed out on the pipeline.)
        Arguments.of(1_000_000, 100),
        Arguments.of(100_000, 1_000),
        Arguments.of(10_000, 10_000),
        Arguments.of(1_000, 100_000)
      );
    }

    TerminologyCache cache;

    @BeforeEach
    void setUp() throws IOException {
      cache = createTerminologyCache();
    }

    @ParameterizedTest
    @MethodSource("hashJsonSpeedInputs")
    @Timeout(value = 6, unit = TimeUnit.SECONDS)
    void testHashJsonSpeed(int inputLength, int iterations) {
      Random random = new Random(HASH_JSON_SPEED_SEED);
      char[] chars = new char[inputLength];
      for (int i = 0; i < inputLength; i++) {
        chars[i] = (char) (random.nextInt(94) + 32); // printable ASCII range
      }
      String input = new String(chars);

      for (int i = 0; i < iterations; i++) {
        cache.hashJson(input);
      }
    }
  }

  @Nested
  class DeferredFlushTests {

    private static final long WINDOW = 300;

    private Path folder;

    @BeforeEach
    void setUp() throws IOException {
      folder = createTempCacheDirectory();
    }

    private TerminologyCache cache(boolean deferredFlush) throws IOException {
      TerminologyCache cache = new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext(), deferredFlush);
      cache.setSaveDelayMs(WINDOW);
      return cache;
    }

    private CacheToken token(TerminologyCache cache, int i) {
      return cache.generateValidationToken(CacheTestUtils.validationOptions,
          new Coding().setSystem("http://example.org/sys").setCode("code-" + i), new ValueSet(), new Parameters());
    }

    private void store(TerminologyCache cache, int i) {
      cache.cacheValidation(token(cache, i), new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "m" + i, null), true);
    }

    /** what a fresh cache over the folder finds on disk */
    private boolean onDisk(int i) throws IOException {
      TerminologyCache fresh = new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext());
      return fresh.getValidation(token(fresh, i)) != null;
    }

    private boolean waitForDisk(int i, long timeoutMs) throws IOException, InterruptedException {
      long end = System.currentTimeMillis() + timeoutMs;
      while (System.currentTimeMillis() < end) {
        if (onDisk(i)) {
          return true;
        }
        Thread.sleep(50);
      }
      return onDisk(i);
    }

    private void storeTwoAndDrop(boolean deferredFlush) throws IOException {
      TerminologyCache cache = cache(deferredFlush);
      store(cache, 1); // the first store in a session is written straight away
      store(cache, 2); // this one waits out the window
    }

    @Test
    void testPendingEntryIsNotWrittenBeforeTheWindowCloses() throws IOException {
      TerminologyCache cache = cache(true);
      cache.setSaveDelayMs(60000);
      store(cache, 1);
      store(cache, 2);
      assertTrue(onDisk(1));
      assertFalse(onDisk(2));
      cache.save();
      assertTrue(onDisk(2));
    }

    @Test
    void testDeferredFlushWritesPendingEntryOfADroppedCache() throws IOException, InterruptedException {
      storeTwoAndDrop(true);
      System.gc();
      assertTrue(waitForDisk(2, 5000), "the pending entry should be written when the window closes");
      assertTrue(onDisk(1));
    }

    @Test
    void testWithoutDeferredFlushPendingEntryOfADroppedCacheIsLost() throws IOException, InterruptedException {
      storeTwoAndDrop(false);
      System.gc();
      Thread.sleep(WINDOW * 3);
      assertTrue(onDisk(1));
      assertFalse(onDisk(2), "by default, nothing writes the pending entry of a cache that was dropped");
    }

    @Test
    void testUnloadedCacheIsNotFlushedAgain() throws IOException, InterruptedException {
      TerminologyCache cache = cache(true);
      store(cache, 1); // written straight away
      store(cache, 2); // pending, with a deferred flush scheduled
      // Swap the cache folder for a plain file of the same name, so the save in unload() fails
      // and the cache is left dirty. (If that save succeeded, it would leave nothing for a
      // leftover flush to write, and this test would prove nothing.)
      org.hl7.fhir.utilities.FileUtilities.clearDirectory(folder.toString());
      Files.delete(folder);
      Files.createFile(folder);
      cache.unload();
      // put back an empty folder for the pending flush, if there still is one, to write into
      Files.delete(folder);
      Files.createDirectory(folder);
      Thread.sleep(WINDOW * 3);
      assertFalse(onDisk(1), "a flush left over from the unloaded cache must not write it out");
      assertFalse(onDisk(2), "a flush left over from the unloaded cache must not write it out");
    }
  }

  /**
   * Two TerminologyCache instances over one folder stand in for two processes sharing a
   * terminology cache - two validator runs, or a validator alongside an IG publisher. Each
   * saves whenever it feels like it, so a save has to fold in whatever the other one has
   * written since, rather than overwriting the file with its own view of the world.
   */
  @Nested
  class SharedCacheFolderTests {

    private Path folder;

    @BeforeEach
    void setUp() throws IOException {
      folder = createTempCacheDirectory();
    }

    private TerminologyCache cache() throws IOException {
      return new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext());
    }

    private Coding coding(int i) {
      return new Coding().setSystem("http://example.org/sys").setCode("code-" + i);
    }

    private void cache(TerminologyCache cache, int i, String message) {
      CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions,
          coding(i), new ValueSet(), new Parameters());
      cache.cacheValidation(token, new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, message, null), true);
    }

    private String read(TerminologyCache cache, int i) {
      CacheToken token = cache.generateValidationToken(CacheTestUtils.validationOptions,
          coding(i), new ValueSet(), new Parameters());
      ValidationResult result = cache.getValidation(token);
      return result == null ? null : result.getMessage();
    }

    private int countPresent(TerminologyCache cache, int from, int to) {
      int found = 0;
      for (int i = from; i < to; i++) {
        if (read(cache, i) != null) {
          found++;
        }
      }
      return found;
    }

    private Path cacheFile() throws IOException {
      try (Stream<Path> files = Files.list(folder)) {
        return files.filter(f -> f.toString().endsWith(".cache")).findFirst().orElseThrow();
      }
    }

    private Path nonceFile() throws IOException {
      try (Stream<Path> files = Files.list(folder)) {
        return files.filter(f -> f.toString().endsWith(".cache.nonce")).findFirst().orElseThrow();
      }
    }

    @Test
    void testEntriesWrittenByAnotherProcessSurviveOurSave() throws IOException {
      TerminologyCache a = cache();
      TerminologyCache b = cache(); // both opened while the folder was still empty

      for (int i = 0; i < 10; i++) {
        cache(a, i, "a" + i);
      }
      a.save();
      for (int i = 10; i < 20; i++) {
        cache(b, i, "b" + i);
      }
      b.save(); // b has never seen a's entries, and must not drop them

      assertEquals(20, countPresent(cache(), 0, 20));
    }

    @Test
    void testAStaleWriterMergesRatherThanRevertingTheFile() throws IOException {
      TerminologyCache a = cache();
      TerminologyCache b = cache();

      cache(a, 0, "a0");
      a.save();
      cache(b, 1, "b1");
      b.save(); // file is now ahead of what a knows about

      cache(a, 2, "a2");
      a.save();

      assertEquals(3, countPresent(cache(), 0, 3));
    }

    @Test
    void testOurOwnAnswerWinsWhenBothHoldTheSameRequest() throws IOException {
      TerminologyCache a = cache();
      TerminologyCache b = cache();

      cache(a, 0, "from-a");
      a.save();
      cache(b, 0, "from-b");
      b.save(); // b asked the server more recently, so b's answer is the one to keep

      assertEquals("from-b", read(cache(), 0));
    }

    @Test
    void testMergeOverflowingTheCapEvictsDiskEntriesNotJustFetchedOnes() throws IOException {
      int previousLimit = TerminologyCache.getMaxEntriesPerCache();
      TerminologyCache.setMaxEntriesPerCache(12);
      try {
        TerminologyCache a = cache();
        TerminologyCache b = cache();

        for (int i = 0; i < 10; i++) {
          cache(a, i, "a" + i);
        }
        a.save();
        for (int i = 10; i < 20; i++) {
          cache(b, i, "b" + i);
        }
        b.save(); // 20 entries merged into a cache that holds 12

        TerminologyCache reloaded = cache();
        int fresh = countPresent(reloaded, 10, 20);
        int fromDisk = countPresent(reloaded, 0, 10);
        assertEquals(10, fresh, "everything the saving process had just fetched should be kept");
        assertTrue(fromDisk > 0, "older entries should be trimmed, not all discarded");
        assertTrue(fresh + fromDisk <= 12, "the entry cap should still hold");
      } finally {
        TerminologyCache.setMaxEntriesPerCache(previousLimit);
      }
    }

    @Test
    void testTheNonceGoesInAPartnerFileAndNotInTheCache() throws IOException {
      TerminologyCache a = cache();
      cache(a, 0, "a0");
      a.save();

      // the cache file itself must be free of per-save churn: these folders live in version
      // control (core's own test txCache, IG repos, the auto-builder's cache repo)
      List<String> lines = Files.readAllLines(cacheFile());
      assertTrue(lines.get(0).startsWith("-----"), "the entry marker should be the first line");
      assertTrue(Files.readAllLines(cacheFile()).stream().noneMatch(l -> l.contains("nonce")),
          "the cache file should carry no nonce at all");

      assertEquals(cacheFile().getFileName().toString() + ".nonce", nonceFile().getFileName().toString());
      assertTrue(Files.readAllLines(nonceFile()).size() > 1, "the nonce file should say what it is");
      try (Stream<Path> files = Files.list(folder)) {
        assertTrue(files.noneMatch(f -> f.toString().endsWith(".tmp")), "no scratch file should be left behind");
      }
    }

    @Test
    void testSavingTheSameEntriesTwiceLeavesTheCacheFileByteIdentical() throws IOException {
      TerminologyCache a = cache();
      cache(a, 0, "a0");
      a.save();
      byte[] first = Files.readAllBytes(cacheFile());

      cache(a, 0, "a0"); // same request, same answer: nothing has actually changed
      a.save();

      assertArrayEquals(first, Files.readAllBytes(cacheFile()),
          "a save that learns nothing new should not produce a diff");
    }

    @Test
    void testACacheWithNoNonceFileIsMergedRatherThanClobbered() throws IOException {
      TerminologyCache stale = cache(); // opened while the folder was empty: it knows no nonce

      TerminologyCache other = cache();
      cache(other, 0, "from-other");
      other.save();

      Files.delete(nonceFile()); // as a fresh clone, or a tidied cache folder, has it

      cache(stale, 1, "from-stale");
      stale.save();

      assertEquals(2, countPresent(cache(), 0, 2));
    }

    @Test
    void testACacheRewrittenWithoutItsNonceIsMergedRatherThanClobbered() throws IOException {
      TerminologyCache a = cache();
      cache(a, 0, "a0");
      a.save();
      byte[] ourNonce = Files.readAllBytes(nonceFile());

      TerminologyCache b = cache();
      cache(b, 1, "b1");
      b.save();

      // the cache has moved on but our nonce file has not - what a checkout of a
      // version-controlled cache folder, a hand edit, or an older build all look like
      Files.write(nonceFile(), ourNonce);

      cache(a, 2, "a2");
      a.save();

      assertEquals(3, countPresent(cache(), 0, 3));
    }

    @Test
    void testALegacyInFileNonceHeaderIsIgnoredAndDropped() throws IOException {
      TerminologyCache a = cache();
      cache(a, 0, "a0");
      a.save();

      // as a build between #2332 and the move to a partner file left it
      Files.delete(nonceFile());
      List<String> lines = new ArrayList<>(Files.readAllLines(cacheFile()));
      lines.add(0, "# nonce: 8e2b4a1c-legacy");
      Files.write(cacheFile(), String.join("\r\n", lines).getBytes(StandardCharsets.UTF_8));

      TerminologyCache reader = cache();
      assertEquals("a0", read(reader, 0), "the header should not stop the file loading");

      cache(reader, 1, "a1");
      reader.save();

      assertTrue(Files.readAllLines(cacheFile()).get(0).startsWith("-----"),
          "rewriting the file should drop the legacy header");
      assertEquals(2, countPresent(cache(), 0, 2));
    }
  }
}
