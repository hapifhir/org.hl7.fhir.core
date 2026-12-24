package org.hl7.fhir.r5.context;

import org.hl7.fhir.r5.model.CapabilityStatement;
import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.CodeableConcept;
import org.hl7.fhir.r5.model.Coding;
import org.hl7.fhir.r5.model.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.r5.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r5.model.PackageInformation;
import org.hl7.fhir.r5.model.TerminologyCapabilities;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.terminologies.client.ITerminologyClient5;
import org.hl7.fhir.r5.terminologies.client.TerminologyClient5R5;
import org.hl7.fhir.r5.terminologies.client.TerminologyClientContext;
import org.hl7.fhir.r5.terminologies.expansion.ValueSetExpansionOutcome;
import org.hl7.fhir.r5.terminologies.utilities.CodingValidationRequest;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.r5.terminologies.utilities.ValidationResult;
import org.hl7.fhir.r5.test.utils.TestingUtilities;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A supplement needs a canonical url of its own. When one has the url of the code system it supplements, any
 * expansion or validation that uses the code system fails, and says so: with a terminology server or without one,
 * whichever of the two was loaded first, and whatever version is asked for. The server is never asked
 */
class SameUrlSupplementTests {

  private static final String URL = "http://example.org/fhir/CodeSystem/colours";
  private static final String OTHER = "http://example.org/fhir/CodeSystem/shapes";
  private static final PackageInformation CS_PACKAGE = new PackageInformation("example.colours", "1.0.0", "5.0.0", new Date());
  private static final PackageInformation SUPPLEMENT_PACKAGE = new PackageInformation("example.colours.de", "1.0.0", "5.0.0", new Date());

  @TempDir
  Path folder;
  private ITerminologyClient5 server;

  @BeforeEach
  void setup() {
    TerminologyClientContext.setAllowNonConformantServers(true);
  }

  @AfterEach
  void teardown() {
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static CodeSystem codeSystem(String url, String version) {
    CodeSystem cs = new CodeSystem();
    cs.setUrl(url);
    cs.setVersion(version);
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("red").setDisplay("Red");
    return cs;
  }

  private static CodeSystem supplement(String url, String version, String supplements) {
    CodeSystem cs = new CodeSystem();
    cs.setUrl(url);
    cs.setVersion(version);
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.SUPPLEMENT);
    cs.setSupplements(supplements);
    cs.addConcept().setCode("red").addDesignation().setLanguage("de").setValue("Rot");
    return cs;
  }

  private static ValueSet valueSet(String url, String system, String version) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(system).setVersion(version);
    return vs;
  }

  private SimpleWorkerContext context(CodeSystem supplement, boolean supplementFirst, boolean withServer) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    ctxt.initTxCache(folder.toString()); // not the shared one
    if (withServer) {
      server = mock(ITerminologyClient5.class);
      when(server.getAddress()).thenReturn("http://tx.example.org/fhir");
      CapabilityStatement cs = new CapabilityStatement();
      cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
      when(server.getCapabilitiesStatement()).thenReturn(cs);
      when(server.getCapabilitiesStatementQuick()).thenReturn(cs);
      when(server.getTerminologyCapabilities()).thenReturn(new TerminologyCapabilities());
      ctxt.connectToTSServer(new TerminologyClient5R5.TerminologyClientR5Factory(), server, null);
    }
    // from two packages, as they would be: two resources with the same url|version from the same source replace
    // each other
    if (supplementFirst) {
      ctxt.cacheResourceFromPackage(supplement, SUPPLEMENT_PACKAGE);
      ctxt.cacheResourceFromPackage(codeSystem(URL, "1.0"), CS_PACKAGE);
    } else {
      ctxt.cacheResourceFromPackage(codeSystem(URL, "1.0"), CS_PACKAGE);
      ctxt.cacheResourceFromPackage(supplement, SUPPLEMENT_PACKAGE);
    }
    ctxt.cacheResourceFromPackage(codeSystem(OTHER, "1.0"), CS_PACKAGE);
    return ctxt;
  }

  private static String error(String version) {
    return "The supplement '" + URL + "|" + version + "' has the url of the code system it supplements, so it claims to be a version of that code system. A supplement needs a canonical url of its own";
  }

  private static void checkFails(String version, ValidationResult vr) {
    assertFalse(vr.isOk());
    assertEquals(error(version), vr.getMessage());
    assertEquals(TerminologyServiceErrorClass.BUSINESS_RULE, vr.getErrorClass());
    assertTrue(vr.messageIsInIssues(), "or it would be reported twice");
    assertEquals(1, vr.getIssues().size());
    assertEquals(error(version), vr.getIssues().get(0).getDetails().getText());
  }

  private static void checkFails(String version, ValueSetExpansionOutcome vso) {
    assertNull(vso.getValueset());
    assertEquals(error(version), vso.getError());
    assertEquals(TerminologyServiceErrorClass.BUSINESS_RULE, vso.getErrorClass());
    assertEquals(1, vso.getIssues().size());
    assertEquals(error(version), vso.getIssues().get(0).getDetails().getText());
  }

  private void checkServerNotAsked() throws Exception {
    if (server != null) {
      verify(server, never()).expandValueset(any(), any());
      verify(server, never()).validateVS(any());
      verify(server, never()).validateCS(any());
      verify(server, never()).batchValidateVS(any());
      verify(server, never()).batchValidateCS(any());
      verify(server, never()).subsumes(any());
    }
  }

  @ParameterizedTest(name = "supplement {0} to {1}, asked for {2}, supplement loaded first {3}, with a server {4}")
  @CsvSource({
    // the supplement is the latest version
    "2.0, |1.0, ,    true,  false",
    "2.0, |1.0, ,    false, false",
    "2.0, |1.0, ,    true,  true",
    "2.0, |1.0, ,    false, true",
    // it has the code system's version
    "1.0, |1.0, ,    true,  false",
    "1.0, |1.0, 1.0, false, true",
    // the version asked for is the code system's, or the supplement's
    "2.0, |1.0, 1.0, true,  true",
    "2.0, |1.0, 2.0, true,  false",
    "2.0, |1.0, 2.0, true,  true",
    // it doesn't say what version it supplements
    "2.0, '',   ,    true,  true",
  })
  void usingTheCodeSystemFails(String suppVersion, String suppFor, String version, boolean supplementFirst, boolean withServer) throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, suppVersion, URL + suppFor), supplementFirst, withServer);
    ValueSet vs = valueSet("http://example.org/fhir/ValueSet/colours", URL, version);
    Coding red = new Coding(URL, "red", null);

    checkFails(suppVersion, ctxt.expandVS(vs, false, false));
    checkFails(suppVersion, ctxt.validateCode(ValidationOptions.defaults(), red, vs));
    checkFails(suppVersion, ctxt.validateCode(ValidationOptions.defaults(), red, null));
    checkFails(suppVersion, ctxt.validateCode(ValidationOptions.defaults().withNoClient(), red, vs));
    checkFails(suppVersion, ctxt.validateCode(ValidationOptions.defaults(), new CodeableConcept().addCoding(red), vs));
    assertNull(ctxt.subsumes(ValidationOptions.defaults(), red, red));
    checkServerNotAsked();
  }

  @ParameterizedTest(name = "with a server {0}")
  @ValueSource(booleans = {true, false})
  void inABatchOnlyTheCodesFromTheCodeSystemFail(boolean withServer) throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, "2.0", URL), true, withServer);
    List<CodingValidationRequest> codes = List.of(new CodingValidationRequest(new Coding(URL, "red", null)), new CodingValidationRequest(new Coding(OTHER, "red", null)));
    ctxt.validateCodeBatch(ValidationOptions.defaults(), codes, null);
    checkFails("2.0", codes.get(0).getResult());
    assertTrue(codes.get(1).getResult().isOk(), codes.get(1).getResult().getMessage());
    checkServerNotAsked();
  }

  /** the value set doesn't use the code system itself, but one it imports does, or it is only used to exclude codes */
  @ParameterizedTest(name = "with a server {0}")
  @ValueSource(booleans = {true, false})
  void importsAndExcludesCount(boolean withServer) throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, "2.0", URL), true, withServer);
    ctxt.cacheResource(valueSet("http://example.org/fhir/ValueSet/colours", URL, null));
    ValueSet imports = valueSet("http://example.org/fhir/ValueSet/imports", OTHER, null);
    imports.getCompose().addInclude().addValueSet("http://example.org/fhir/ValueSet/colours");
    ValueSet excludes = valueSet("http://example.org/fhir/ValueSet/excludes", OTHER, null);
    excludes.getCompose().addExclude().setSystem(URL);
    for (ValueSet vs : List.of(imports, excludes)) {
      checkFails("2.0", ctxt.expandVS(vs, false, false));
      checkFails("2.0", ctxt.validateCode(ValidationOptions.defaults(), new Coding(OTHER, "red", null), vs));
    }
    checkServerNotAsked();
  }

  /** value sets that import each other: this is found before anything that would report that is run */
  @Test
  void circularImports() throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, "2.0", URL), true, false);
    ValueSet a = valueSet("http://example.org/fhir/ValueSet/a", OTHER, null);
    a.getCompose().addInclude().addValueSet("http://example.org/fhir/ValueSet/b");
    ValueSet b = valueSet("http://example.org/fhir/ValueSet/b", URL, null);
    b.getCompose().addInclude().addValueSet("http://example.org/fhir/ValueSet/a");
    ctxt.cacheResource(a);
    ctxt.cacheResource(b);
    checkFails("2.0", ctxt.expandVS(a, false, false));
  }

  @Test
  void otherCodeSystemsAreNotAffected() throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, "2.0", URL), true, false);
    ValueSet vs = valueSet("http://example.org/fhir/ValueSet/shapes", OTHER, null);
    ValueSetExpansionOutcome vso = ctxt.expandVS(vs, false, false);
    assertNotNull(vso.getValueset(), vso.getError());
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(OTHER, "red", null), vs);
    assertTrue(vr.isOk(), vr.getMessage());
  }

  @Test
  void aSupplementWithItsOwnUrlIsFine() throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL + "-de", "2.0", URL + "|1.0"), true, false);
    ValueSet vs = valueSet("http://example.org/fhir/ValueSet/colours", URL, null);
    ValueSetExpansionOutcome vso = ctxt.expandVS(vs, false, false);
    assertNotNull(vso.getValueset(), vso.getError());
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URL, "red", null), vs);
    assertTrue(vr.isOk(), vr.getMessage());
  }

  /**
   * fetchSupplementedCodeSystem returns a code system with its supplements, never a supplement: when the url resolves to
   * a supplement that has the code system's url, that is an error that names the supplement
   */
  @Test
  void fetchingTheCodeSystemFailsWhenItResolvesToTheSupplement() throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL, "2.0", URL), false, false);
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ctxt.fetchSupplementedCodeSystem(URL, org.hl7.fhir.r5.context.IWorkerContext.VersionResolutionRules.defaultRule()));
    assertTrue(e.getMessage().contains(URL + "|2.0"), e.getMessage());
    e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ctxt.fetchSupplementedCodeSystem(URL, org.hl7.fhir.r5.context.IWorkerContext.VersionResolutionRules.defaultRule(), "2.0", null, null));
    assertTrue(e.getMessage().contains(URL + "|2.0"), e.getMessage());
  }

  /** and so is asking for a supplement by its own url: it isn't a code system. The code system itself is still found */
  @Test
  void fetchingASupplementAsACodeSystemFails() throws Exception {
    SimpleWorkerContext ctxt = context(supplement(URL + "-de", "1.0", URL), false, false);
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ctxt.fetchSupplementedCodeSystem(URL + "-de", org.hl7.fhir.r5.context.IWorkerContext.VersionResolutionRules.defaultRule()));
    assertTrue(e.getMessage().contains(URL + "-de"), e.getMessage());
    assertNotNull(ctxt.fetchSupplementedCodeSystem(URL, org.hl7.fhir.r5.context.IWorkerContext.VersionResolutionRules.defaultRule()));
  }
}
