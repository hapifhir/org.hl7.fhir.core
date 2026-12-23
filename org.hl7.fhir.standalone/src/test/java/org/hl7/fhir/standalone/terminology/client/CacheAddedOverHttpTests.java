package org.hl7.fhir.standalone.terminology.client;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the server says in X-Cache-Added gets from the HTTP layer to the ServerCacheCoordinator, with a real client.
 * (ServerCacheCoordinatorTests covers what the coordinator does with it.) The server is a local one
 */
class CacheAddedOverHttpTests {

  private static final String KEY = "ValueSet http://example.org/ValueSet/x|1";

  private MockWebServer server;
  private ITerminologyClientN client;
  private ServerCacheCoordinator coordinator;

  @BeforeEach
  void setup() throws Exception {
    ManagedWebAccess.setSsrfProtectionEnabled(false); // the server is http, on localhost
    server = new MockWebServer();
    server.start();
    client = new TerminologyClientR6.TerminologyClientR6Factory().makeClientN(TestingUtilities.getSharedWorkerContext().getModelContext(), "test", server.url("/r5").toString(), "test", null);
    coordinator = ServerCacheCoordinator.forClient(client);
    server.enqueue(json(200, "{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"cache-id\",\"valueId\":\"c1\"}]}"));
    assertTrue(coordinator.attach(client, true, null, null));
    server.takeRequest();
  }

  @AfterEach
  void teardown() throws IOException {
    server.shutdown();
    ManagedWebAccess.setSsrfProtectionEnabled(true);
  }

  private static MockResponse json(int status, String body) {
    return new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/fhir+json").setBody(body);
  }

  private Parameters validate() {
    return coordinator.execute(client, new ServerCacheCoordinator.Request<Parameters>() {
      @Override
      public Collection<String> prepare(int attempt) {
        return List.of(KEY);
      }

      @Override
      public Parameters send(Set<String> byReference) {
        Parameters p = new Parameters();
        p.addParameter("code", "a");
        return client.validateVS(p);
      }
    }, null);
  }

  /** without the header, a request that failed is taken to have added nothing */
  @Test
  void aRequestThatFailsCanHaveAddedWhatItSent() throws Exception {
    server.enqueue(json(422, "{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"invalid\"}]}").setHeader("X-Cache-Added", "true"));
    assertThrows(EFhirClientException.class, this::validate);
    assertTrue(coordinator.isHeld(KEY));
    assertEquals("c1", server.takeRequest().getHeader("X-Cache-Id"));
  }

  /** without the header, a request that worked is taken to have added what it sent */
  @Test
  void aRequestThatWorksCanHaveAddedNothing() {
    server.enqueue(json(200, "{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"result\",\"valueBoolean\":true}]}").setHeader("X-Cache-Added", "false"));
    assertTrue(validate().getParameterBool("result"));
    assertFalse(coordinator.isHeld(KEY));
  }
}
