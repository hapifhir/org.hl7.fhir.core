package org.hl7.fhir.validation.service;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.VersionUtil;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;
import org.hl7.fhir.validation.instance.utils.CanonicalResourceClient;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CanonicalResourceClientTests
{
  @Test
  void testGetTerminologyClient() throws URISyntaxException {
    ITerminologyClientN client = new CanonicalResourceClient(mock(IWorkerContext.class)).getTerminologyClient("http://dummyserver/fhir");

    // the tool's user agent, then this library's version (see VersionUtil.toolingUserAgent)
    assertEquals("fhir/validator/" + VersionUtil.getVersion() + " fhir-core/" + VersionUtil.getVersion(), client.getUserAgent());
  }

  @Test
  void testFetchReadsTheResourceFromItsServer() throws IOException, URISyntaxException {
    try (MockWebServer server = new MockWebServer()) {
      server.start();
      ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().servers(List.of(
        ServerDetailsPOJO.builder().url(server.url("/").toString()).type("fhir").authenticationType("none")
          .allowHttp(true).allowPrivateNetwork(true).build())).build());
      String url = server.url("/fhir/StructureDefinition/test-patient").toString();
      server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", server.url("/StructureDefinition-test-patient.xml")));
      server.enqueue(new MockResponse().setHeader("Content-Type", "text/xml")
        .setBody("<StructureDefinition xmlns=\"http://hl7.org/fhir\"><url value=\"" + url + "\"/><version value=\"1.0.0\"/></StructureDefinition>"));
      IWorkerContext context = mock(IWorkerContext.class);
      when(context.getResourceNames()).thenReturn(List.of("StructureDefinition"));
      when(context.getFHIRVersion()).thenReturn("4.0.1");
      when(context.getModelContext()).thenReturn(ModelContext.fullCoreContext());

      CanonicalResource resource = new CanonicalResourceClient(context).fetch(url + "|1.0.0");

      assertEquals(url + "|1.0.0", resource.getVersionedUrl());
    } finally {
      ManagedWebAccess.loadFromFHIRSettings();
    }
  }
}
