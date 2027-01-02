package org.hl7.fhir.services.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.IdType;
import org.hl7.fhir.model.core.Observation;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Patient;
import org.hl7.fhir.model.core.Quantity;
import org.hl7.fhir.model.core.Reference;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.http.HTTPRequest;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.stubbing.OngoingStubbing;
import org.mockito.*;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.times;

/**
 * The R6 copy of the R5 FHIRToolingClientTest
 */
class FHIRToolingClientTest {

  private static final IModelContext CONTEXT = ModelContext.fullCoreContext();

  String TX_ADDR = FhirSettings.getTxFhirDevelopment();

  HTTPHeader h1 = new HTTPHeader("header1", "value1");
  HTTPHeader h2 = new HTTPHeader("header2", "value2");
  HTTPHeader h3 = new HTTPHeader("header3", "value3");

  HTTPHeader agentHeader = new HTTPHeader("User-Agent", "fhir/test-cases");

  private Client mockClient;
  /** the pauses the client asked for before trying a metadata fetch again */
  private final List<Long> retryPauses = new ArrayList<>();
  private FHIRToolingClient toolingClient;

  @Captor
  private ArgumentCaptor<Iterable<HTTPHeader>> headersArgumentCaptor;

  @BeforeEach
  void setUp() throws IOException, URISyntaxException {
    MockitoAnnotations.openMocks(this);
    mockClient = Mockito.mock(Client.class);
    ResourceRequest<Resource> resourceResourceRequest = new ResourceRequest<>(generateBundle(), 200, "");

    //GET
    Mockito.when(mockClient.issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
      Mockito.any(Iterable.class), Mockito.anyString(), Mockito.anyLong()))
      .thenReturn(resourceResourceRequest);

    //PUT
    Mockito.when(mockClient.issuePutRequest(Mockito.any(URI.class), Mockito.any(byte[].class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.anyString(), Mockito.anyLong()))
      .thenReturn(resourceResourceRequest);
    //POST
    Mockito.when(mockClient.issuePostRequest(Mockito.any(URI.class), Mockito.any(byte[].class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.anyString(), Mockito.anyLong()))
      .thenReturn(resourceResourceRequest);
    Mockito.when(mockClient.issuePostRequest(Mockito.any(URI.class), Mockito.any(byte[].class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.contains("validate"), Mockito.anyLong()))
      .thenReturn(new ResourceRequest<>(new OperationOutcome(CONTEXT), 200, "location"));
    //BUNDLE REQ
    Mockito.when(mockClient.executeBundleRequest(Mockito.any(HTTPRequest.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.anyString(), Mockito.anyLong()))
      .thenReturn(generateBundle());
    retryPauses.clear();
    toolingClient = new FHIRToolingClient(TX_ADDR, "fhir/test-cases", CONTEXT) {
      @Override
      protected void pauseBeforeRetry(long millis) {
        retryPauses.add(millis); // recorded, not waited
      }
    };
    toolingClient.setClient(mockClient);
  }

  private List<HTTPHeader> getHeaders() {
    return new ArrayList<>(Arrays.asList(h1, h2, h3));
  }

  private List<HTTPHeader> getHeadersWithAgent() {
    return new ArrayList<>(Arrays.asList(h1, h2, h3, agentHeader));
  }

  private Bundle generateBundle() {
    Patient patient = generatePatient();
    Observation observation = generateObservation();

    // The observation refers to the patient using the ID, which is already
    // set to a temporary UUID
    observation.setSubject(new Reference(CONTEXT, patient.getIdElement().getValue()));

    // Create a bundle that will be used as a transaction
    Bundle bundle = new Bundle(CONTEXT);

    // Add the patient as an entry.
    bundle.addEntry()
      .setFullUrl(patient.getIdElement().getValue())
      .setResource(patient)
      .getRequest()
      .setUrl("Patient")
      .setIfNoneExist("identifier=http://acme.org/mrns|12345")
      .setMethod(Bundle.HTTPVerb.POST);

    return bundle;
  }

  private Patient generatePatient() {
    // Create a patient object
    Patient patient = new Patient(CONTEXT);
    patient.addIdentifier()
      .setSystem("http://acme.org/mrns")
      .setValue("12345");
    patient.addName()
      .setFamily("Jameson")
      .addGiven("J")
      .addGiven("Jonah");
    patient.setGender(Enumerations.AdministrativeGender.MALE);

    // Give the patient a temporary UUID so that other resources in
    // the transaction can refer to it
    patient.setId(IdType.newRandomUuid());
    return patient;
  }

  private Observation generateObservation() {
    // Create an observation object
    Observation observation = new Observation(CONTEXT);
    observation
      .getCode()
      .addCoding()
      .setSystem("http://loinc.org")
      .setCode("789-8")
      .setDisplay("Erythrocytes [#/volume] in Blood by Automated count");
    observation.setValue(
      new Quantity(CONTEXT)
        .setValue(4.12)
        .setUnit("10 trillion/L")
        .setSystem("http://unitsofmeasure.org")
        .setCode("10*12/L"));
    return observation;
  }

  private void checkHeaders(Iterable<HTTPHeader> argumentCaptorValue) {
    List<HTTPHeader> capturedHeaders = new ArrayList<>();
    argumentCaptorValue.forEach(capturedHeaders::add);

    getHeadersWithAgent().forEach(header -> {
      assertTrue(capturedHeaders.contains(header));
    });
  }

  @Test
  void getTerminologyCapabilities() throws IOException {

    Mockito.when(mockClient.issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.eq("TerminologyCapabilities"), Mockito.anyLong()))
      .thenReturn(new ResourceRequest<>(new TerminologyCapabilities(CONTEXT), 200, "location"));

    toolingClient.setClientHeaders(getHeaders());
    toolingClient.getTerminologyCapabilities();
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void getTerminologyCapabilitiesNotSupported() throws IOException {
    Mockito.when(mockClient.issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.eq("TerminologyCapabilities"), Mockito.anyLong()))
      .thenReturn(new ResourceRequest<>(new CapabilityStatement(CONTEXT), 200, "location"));

    toolingClient.setClientHeaders(getHeaders());
    Exception exception = assertThrows(FHIRException.class, () -> {
      toolingClient.getTerminologyCapabilities();
    });
    assertEquals(exception.getCause().getClass(), ClassCastException.class);
  }

  @Test
  void getCapabilitiesStatement() throws IOException {
    Mockito.when(mockClient.issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.eq("CapabilitiesStatement"), Mockito.anyLong()))
      .thenReturn(new ResourceRequest<>(new CapabilityStatement(CONTEXT), 200, "location"));

    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());

    toolingClient.setClientHeaders(getHeaders());
    toolingClient.getCapabilitiesStatement();
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void getCapabilitiesStatementQuick() throws IOException {
    Mockito.when(mockClient.issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.eq("CapabilitiesStatement-Quick"), Mockito.anyLong()))
      .thenReturn(new ResourceRequest<>(new CapabilityStatement(CONTEXT), 200, "location"));
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());

    toolingClient.setClientHeaders(getHeaders());
    toolingClient.getCapabilitiesStatementQuick();
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());

  }

  /** the three ways of fetching the server's metadata, and the message each sends */
  enum MetadataFetch {
    TERMINOLOGY_CAPABILITIES("TerminologyCapabilities"),
    CAPABILITY_STATEMENT("CapabilitiesStatement"),
    CAPABILITY_STATEMENT_QUICK("CapabilitiesStatement-Quick");

    final String message;

    MetadataFetch(String message) {
      this.message = message;
    }
  }

  private Resource fetch(MetadataFetch f) {
    switch (f) {
    case TERMINOLOGY_CAPABILITIES: return toolingClient.getTerminologyCapabilities();
    case CAPABILITY_STATEMENT: return toolingClient.getCapabilitiesStatement();
    default: return toolingClient.getCapabilitiesStatementQuick();
    }
  }

  private ResourceRequest<Resource> metadata(MetadataFetch f) {
    Resource r = f == MetadataFetch.TERMINOLOGY_CAPABILITIES ? new TerminologyCapabilities(CONTEXT) : new CapabilityStatement(CONTEXT);
    return new ResourceRequest<>(r, 200, "location");
  }

  private OngoingStubbing<ResourceRequest<Resource>> whenMetadataFetched(MetadataFetch f) throws IOException {
    return Mockito.when(mockClient.<Resource>issueGetResourceRequest(Mockito.any(URI.class), Mockito.anyString(),
        ArgumentMatchers.any(), Mockito.eq(f.message), Mockito.anyLong()));
  }

  /** checks the headers of the metadata requests, and returns the formats they asked for, in order */
  private List<String> formatsAskedFor(MetadataFetch f, int requests) throws IOException {
    ArgumentCaptor<String> formats = ArgumentCaptor.forClass(String.class);
    Mockito.verify(mockClient, times(requests)).issueGetResourceRequest(ArgumentMatchers.any(URI.class), formats.capture(),
      headersArgumentCaptor.capture(), ArgumentMatchers.eq(f.message), ArgumentMatchers.anyLong());
    checkHeaders(headersArgumentCaptor.getValue());
    return formats.getAllValues();
  }

  /** the server's ways of saying it won't answer in the format asked for: 406, 415, or an answer that can't be read */
  private static EFhirClientException formatFailure(int code) {
    return code == 200
      ? new EFhirClientException(200, "Error parsing response message: dummy error", new FHIRFormatError("dummy error"))
      : new EFhirClientException(code, "dummy error " + code);
  }

  private static Stream<Arguments> formatFailures() {
    List<Arguments> list = new ArrayList<>();
    for (MetadataFetch f : MetadataFetch.values()) {
      for (int code : new int[] {406, 415, 200}) {
        list.add(Arguments.of(f, code));
      }
    }
    return list.stream();
  }

  @ParameterizedTest
  @MethodSource("formatFailures")
  void metadataIsFetchedAsXmlWhenTheServerWontGiveItAsJson(MetadataFetch f, int code) throws IOException {
    whenMetadataFetched(f).thenThrow(formatFailure(code)).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
    assertNotNull(fetch(f));
    List<String> formats = formatsAskedFor(f, 2);
    assertTrue(formats.get(0).startsWith(ResourceFormat.RESOURCE_JSON.getHeader()), formats.get(0));
    assertTrue(formats.get(1).startsWith(ResourceFormat.RESOURCE_XML.getHeader()), "the second attempt asks for XML: " + formats.get(1));
    assertEquals(ResourceFormat.RESOURCE_XML.getHeader(), toolingClient.getPreferredResourceFormat(), "a client that isn't frozen uses the format that worked");
  }

  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataThatCantBeHadInAnyFormatFails(MetadataFetch f) throws IOException {
    EFhirClientException xmlFailure = formatFailure(406);
    whenMetadataFetched(f).thenThrow(formatFailure(415)).thenThrow(xmlFailure);

    toolingClient.setClientHeaders(getHeaders());
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertSame(xmlFailure, e.getCause(), "the last failure is the cause");
    List<String> formats = formatsAskedFor(f, 2);
    assertTrue(formats.get(1).startsWith(ResourceFormat.RESOURCE_XML.getHeader()), formats.get(1));
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
  }

  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataIsntAskedForInAnotherFormatWhenTheServerCantBeReached(MetadataFetch f) throws IOException {
    IOException unreachable = new IOException("Connection refused");
    whenMetadataFetched(f).thenThrow(unreachable).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertSame(unreachable, e.getCause());
    assertEquals(1, formatsAskedFor(f, 1).size(), "the other format isn't tried");
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
    assertTrue(retryPauses.isEmpty(), "only a server that can't be found or connected to is tried again");
  }

  /** a name that doesn't resolve (or a refused connection) is usually momentary: the fetch is tried again, in the same format */
  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataIsFetchedAgainWhenTheServerCantBeFound(MetadataFetch f) throws IOException {
    whenMetadataFetched(f).thenThrow(new java.net.UnknownHostException("tx.fhir.org: No address associated with hostname"))
      .thenThrow(new java.net.ConnectException("Connection refused")).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    assertNotNull(fetch(f));
    List<String> formats = formatsAskedFor(f, 3);
    assertEquals(formats.get(0), formats.get(2), "the same format every time");
    assertEquals(Arrays.asList(2000L, 5000L), retryPauses);
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
  }

  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataFetchGivesUpOnAServerThatStaysUnfindable(MetadataFetch f) throws IOException {
    java.net.UnknownHostException unknown = new java.net.UnknownHostException("tx.fhir.org");
    whenMetadataFetched(f).thenThrow(unknown);

    toolingClient.setClientHeaders(getHeaders());
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertSame(unknown, e.getCause());
    assertEquals(4, formatsAskedFor(f, 4).size(), "the first attempt and three more");
    assertEquals(Arrays.asList(2000L, 5000L, 10000L), retryPauses);
  }

  /** a timeout has already been a long wait, and the server may well be there: it isn't tried again */
  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataIsntFetchedAgainAfterATimeout(MetadataFetch f) throws IOException {
    java.net.SocketTimeoutException timeout = new java.net.SocketTimeoutException("timeout");
    whenMetadataFetched(f).thenThrow(timeout).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertSame(timeout, e.getCause());
    assertTrue(retryPauses.isEmpty());
  }

  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void metadataIsntAskedForInAnotherFormatWhenTheServerFails(MetadataFetch f) throws IOException {
    EFhirClientException failure = new EFhirClientException(500, "Internal Server Error");
    whenMetadataFetched(f).thenThrow(failure).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertSame(failure, e.getCause());
    assertEquals(1, formatsAskedFor(f, 1).size(), "the other format isn't tried");
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat());
  }

  @ParameterizedTest
  @EnumSource(MetadataFetch.class)
  void aFrozenClientFailsWhenTheServerOnlyAnswersInAnotherFormat(MetadataFetch f) throws IOException {
    whenMetadataFetched(f).thenThrow(formatFailure(415)).thenReturn(metadata(f));

    toolingClient.setClientHeaders(getHeaders());
    toolingClient.freeze();
    FHIRException e = assertThrows(FHIRException.class, () -> fetch(f));
    assertTrue(e.getMessage().contains("only answers in " + ResourceFormat.RESOURCE_XML.getHeader()), e.getMessage());
    assertEquals(2, formatsAskedFor(f, 2).size());
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), toolingClient.getPreferredResourceFormat(), "a frozen client's format doesn't change");
  }

  @Test
  void read() throws IOException {
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.read(Patient.class, "id");
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void vread() throws IOException {
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.vread(Patient.class, "id", "version");
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void getCanonical() throws IOException {
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.getCanonical(Patient.class, "canonicalURL");
    Mockito.verify(mockClient).issueGetResourceRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture(), ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void update() throws IOException {
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.update(generatePatient());
    Mockito.verify(mockClient).issuePutRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.any(byte[].class),
      ArgumentMatchers.anyString(), headersArgumentCaptor.capture(), ArgumentMatchers.anyString(),
      ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  @Test
  void validate() throws IOException {
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.validate(Patient.class, generatePatient(), "id");
    Mockito.verify(mockClient).issuePostRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.any(byte[].class),
      ArgumentMatchers.anyString(), headersArgumentCaptor.capture(), ArgumentMatchers.anyString(),
      ArgumentMatchers.anyLong());

    Iterable<HTTPHeader> argumentCaptorValue = headersArgumentCaptor.getValue();
    checkHeaders(argumentCaptorValue);
  }

  /** a search carries the client's headers, and the cache id, like any other request */
  @Test
  void searchSendsTheClientHeadersAndTheCacheId() throws IOException {
    Mockito.when(mockClient.issueGetFeedRequest(Mockito.any(URI.class), Mockito.anyString(), ArgumentMatchers.any()))
      .thenReturn(new Bundle(CONTEXT));
    toolingClient.setClientHeaders(getHeaders());
    toolingClient.setCacheId("c1");
    toolingClient.search("CodeSystem", "?url=http://example.org/cs");
    Mockito.verify(mockClient).issueGetFeedRequest(ArgumentMatchers.any(URI.class), ArgumentMatchers.anyString(),
      headersArgumentCaptor.capture());
    checkHeaders(headersArgumentCaptor.getValue());
    boolean cacheId = false;
    for (HTTPHeader h : headersArgumentCaptor.getValue()) {
      cacheId = cacheId || (FHIRToolingClient.CACHE_ID_HEADER.equals(h.getName()) && "c1".equals(h.getValue()));
    }
    assertTrue(cacheId, "the cache id is sent");
  }
}
