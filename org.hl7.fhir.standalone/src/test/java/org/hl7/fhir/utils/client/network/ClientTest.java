package org.hl7.fhir.utils.client.network;

import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.client.ByteUtils;
import org.hl7.fhir.services.client.Client;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ResourceRequest;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.HTMLClientLogger;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientTest {

  private static final long TIMEOUT = 5000;

  private MockWebServer server;
  private HttpUrl serverUrl;
  private Client client;

  private final Address address = new Address()
    .setCity("Toronto")
    .setState("Ontario")
    .setCountry("Canada");
  private final HumanName humanName = new HumanName()
    .addGiven("Mark")
    .setFamily("Iantorno");
  private final Patient patient = new Patient()
    .addName(humanName)
    .addAddress(address)
    .setGender(Enumerations.AdministrativeGender.MALE);

  @BeforeAll
  static void beforeAll() {
    ManagedWebAccess.loadFromFHIRSettings(
      FhirSettingsPOJO.builder().ssrfProtectionEnabled(false).build());
  }

  @AfterAll
  static void afterAll() {
    ManagedWebAccess.loadFromFHIRSettings();
  }

  @BeforeEach
  void setup() {
    setupMockServer();
    client = new Client(TestingUtilities.getSharedWorkerContext().getModelContext());
  }

  void setupMockServer() {
    server = new MockWebServer();
    serverUrl = server.url("/v1/endpoint");
  }

  byte[] generateResourceBytes(Resource resource) throws IOException {
    return new JsonParser(TestingUtilities.getSharedWorkerContext().getModelContext()).composeBytes(resource);
  }

  @Test
  @DisplayName("GET request, happy path.")
  void test_get_happy_path() throws IOException, URISyntaxException {
    server.enqueue(
      new MockResponse()
        .setBody(new String(generateResourceBytes(patient)))
    );
    ResourceRequest<Resource> resourceRequest = client.issueGetResourceRequest(new URI(serverUrl.toString()),
      "json", null, null, TIMEOUT);
    Assertions.assertTrue(resourceRequest.isSuccessfulRequest());
    Assertions.assertTrue(patient.equalsDeep(resourceRequest.getPayload()),
      "GET request returned resource does not match expected.");
  }

  @Test
  @DisplayName("GET request: a failure is not retried.")
  void test_get_failure_is_not_retried() throws IOException, URISyntaxException {
    server.enqueue(new MockResponse().setResponseCode(500).setBody("Server Error"));
    server.enqueue(new MockResponse().setBody(new String(generateResourceBytes(patient))));

    EFhirClientException e = Assertions.assertThrows(EFhirClientException.class, () -> client.issueGetResourceRequest(new URI(serverUrl.toString()),
      "json", null, null, TIMEOUT));
    Assertions.assertEquals(500, e.getCode());
    Assertions.assertEquals(1, server.getRequestCount(), "sent once");
  }

  @Test
  @DisplayName("PUT request, test payload received by server matches sent.")
  void test_put() throws IOException, URISyntaxException, InterruptedException {
    byte[] payload = ByteUtils.resourceToByteArray(patient, true, false, false, TestingUtilities.getSharedWorkerContext().getModelContext());
    // Mock server response of 200, with the same resource payload returned that we included in the PUT request
    server.enqueue(
      new MockResponse()
        .setResponseCode(200)
        .setBody(new String(payload))
    );

    ResourceRequest<Resource> request = client.issuePutRequest(new URI(serverUrl.toString()), payload,
      "xml", null, TIMEOUT);
    RecordedRequest recordedRequest = server.takeRequest();
    Assertions.assertArrayEquals(payload, recordedRequest.getBody().readByteArray(),
      "PUT request payload does not match send data.");
  }

  @Test
  @DisplayName("POST request, test payload received by server matches sent.")
  void test_post() throws IOException, URISyntaxException, InterruptedException {
    byte[] payload = ByteUtils.resourceToByteArray(patient, true, false, false, TestingUtilities.getSharedWorkerContext().getModelContext());
    // Mock server response of 200, with the same resource payload returned that we included in the PUT request
    server.enqueue(
      new MockResponse()
        .setResponseCode(200)
        .setBody(new String(payload))
    );

    ResourceRequest<Resource> request = client.issuePostRequest(new URI(serverUrl.toString()), payload,
      "xml", null, TIMEOUT);
    RecordedRequest recordedRequest = server.takeRequest();
    Assertions.assertArrayEquals(payload, recordedRequest.getBody().readByteArray(),
      "POST request payload does not match send data.");
  }

  @Test
  @DisplayName("POST request: a failure is not retried.")
  void test_post_failure_is_not_retried() throws IOException, URISyntaxException {
    byte[] payload = ByteUtils.resourceToByteArray(patient, true, false, false, TestingUtilities.getSharedWorkerContext().getModelContext());
    server.enqueue(new MockResponse().setResponseCode(500).setBody("Server Error"));
    server.enqueue(new MockResponse().setResponseCode(200).setBody(new String(payload)));

    URI uri = new URI(serverUrl.toString());
    Assertions.assertThrows(EFhirClientException.class, () -> client.issuePostRequest(uri, payload, "xml", null, TIMEOUT));
    Assertions.assertEquals(1, server.getRequestCount(), "sent once");
  }

  @Test
  @DisplayName("Testing the logger works.")
  void test_logger() throws IOException, URISyntaxException, InterruptedException {
    byte[] payload = ByteUtils.resourceToByteArray(patient, true, false, false, TestingUtilities.getSharedWorkerContext().getModelContext());
    server.enqueue(
      new MockResponse()
        .setResponseCode(200)
        .setBody(new String(payload))
    );
    HTMLClientLogger mockLogger = Mockito.mock(HTMLClientLogger.class);
    client.setLogger(mockLogger);
    client.issuePostRequest(new URI(serverUrl.toString()), payload,
      "xml", null, TIMEOUT);
    server.takeRequest();
    Mockito.verify(mockLogger, Mockito.times(1))
      .logRequest(Mockito.anyString(), Mockito.anyString(), Mockito.anyList(), Mockito.any());
    Mockito.verify(mockLogger, Mockito.times(1))
      .logResponse(Mockito.any(), Mockito.anyString(), Mockito.anyList(), Mockito.any(), Mockito.anyLong());
  }
}