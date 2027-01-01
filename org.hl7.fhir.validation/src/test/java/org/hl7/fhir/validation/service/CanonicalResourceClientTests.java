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

import java.net.URISyntaxException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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
    assertThat(client.getAddress()).startsWith("https://dummyserver/fhir");
  }

  @Test
  void testFetchReadsTheResourceFromItsServer() throws Exception {
    try (MockWebServer server = new MockWebServer()) {
      server.start();
      ServerDetailsPOJO serverDetails = ServerDetailsPOJO.builder()
        .url(server.url("/").toString()).type("fhir").authenticationType("none")
        .allowHttp(true).allowPrivateNetwork(true).build();
      ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().servers(List.of(serverDetails)).build());
      String url = server.url("/fhir/StructureDefinition/test-patient").toString();
      server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", server.url("/StructureDefinition-test-patient.xml")));
      server.enqueue(new MockResponse().setHeader("Content-Type", "text/xml")
        .setBody("<StructureDefinition xmlns=\"http://hl7.org/fhir\"><url value=\"" + url + "\"/><version value=\"1.0.0\"/></StructureDefinition>"));
      IWorkerContext context = mock(IWorkerContext.class);
      when(context.getResourceNames()).thenReturn(List.of("StructureDefinition"));
      when(context.getFHIRVersion()).thenReturn("4.0.1");
      when(context.getModelContext()).thenReturn(ModelContext.fullCoreContext());

      String versionedUrl = url + "|1.0.0";

      CanonicalResource resource = new CanonicalResourceClient(context).fetch(versionedUrl);

      assertEquals(versionedUrl, resource.getVersionedUrl());
      assertEquals("/fhir/StructureDefinition/test-patient", server.takeRequest().getPath());
    } finally {
      ManagedWebAccess.loadFromFHIRSettings();
    }
  }
}
