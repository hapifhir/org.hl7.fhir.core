package org.hl7.fhir.utilities.npm;

import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;

public class CIBuildClientTests {

  @BeforeAll
    static void beforeAll() {
  ManagedWebAccess.loadFromFHIRSettings(
    FhirSettingsPOJO.builder().ssrfProtectionEnabled(false)
    .build()
    );
}

@AfterAll
  static void afterAll() {
    ManagedWebAccess.loadFromFHIRSettings();
}

  static final String DUMMY_PACKAGE = "my.dummy.package";

  public static final String DUMMY_PACKAGE_URL = "http://example.org/my-dummy-package";
  public static final String DUMMY_PACKAGE_NAME = "DummyPackage";
  static final String dummyQas = "[\n" +
    "  {\n" +
    "    \"url\": \"" + DUMMY_PACKAGE_URL + "\",\n" +
    "    \"name\": \"" + DUMMY_PACKAGE_NAME + "\",\n" +
    "    \"title\": \"Dummy Package\",\n" +
    "    \"description\": \"Not a real package.\",\n" +
    "    \"status\": \"draft\",\n" +
    "    \"package-id\": \""+ DUMMY_PACKAGE +"\",\n" +
    "    \"ig-ver\": \"1.1.0\",\n" +
    "    \"date\": \"Sat, 30 Nov, 2024 00:31:05 +0000\",\n" +
    "    \"dateISO8601\": \"2024-11-30T00:31:05+00:00\",\n" +
    "    \"version\": \"4.0.1\",\n" +
    "    \"repo\": \"Dummy-Organisation/dummy-project/branches/main/qa.json\"\n" +
    "  }]";

  public static final String DUMMY_PACKAGE_DATE = "20241227181832";
  static final String dummyManifest = "{\n" +
    "  \"version\" : \"1.1.0\",\n" +
    "  \"fhirVersion\" : [\"4.0.1\"],\n" +
    "  \"date\" : \"" + DUMMY_PACKAGE_DATE + "\",\n" +
    "  \"name\" : \""+ DUMMY_PACKAGE_NAME +"\",\n" +
    "  \"jurisdiction\" : \"urn:iso:std:iso:3166#CA\"\n" +
    "}";

  /** a branch name goes in a url: a bad one is refused before anything is asked of the server */
  @Test
  public void aBadBranchIsRefused() throws IOException {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);
    for (String branch : new String[] {"../../x", "a/b", "-x", ""}) {
      org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class, () -> ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, branch), branch);
    }
    assertThat(server.getRequestCount()).isEqualTo(0);
  }

  /** a package the build server has no build of: the error names the server, not its whole list of builds */
  @Test
  void aPackageWithNoBuildIsReported() {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);
    enqueueJson(server, dummyQas);
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ciBuildClient.loadFromCIBuild("my.other.package", null));
    assertThat(e.getMessage()).isEqualTo("The package 'my.other.package' has no entry on the current build server (" + ciBuildClient.getRootUrl() + ")");
  }

  /** the list of builds can't be read (the server is down): the error says so, rather than that the package has no build */
  @Test
  void anUnreadableBuildListIsReported() {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);
    // every request (the first, and the client's try again a second later)
    server.setDispatcher(new okhttp3.mockwebserver.Dispatcher() {
      @Override
      public MockResponse dispatch(okhttp3.mockwebserver.RecordedRequest request) {
        return new MockResponse().setResponseCode(503);
      }
    });
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, null));
    assertThat(e.getMessage()).startsWith("Unable to load the package '" + DUMMY_PACKAGE + "' from the current build server: the list of builds at "
      + ciBuildClient.getRootUrl() + "/ig/qas.json could not be read (");
  }

  /** a build server that answers, with an error, is asked once more (the file may have been changing), and that's all */
  @Test
  void aBuildServerThatAnswersWithAnErrorIsAskedOnceMore() {
    MockWebServer server = new MockWebServer();
    java.util.List<Long> pauses = new java.util.ArrayList<>();
    CIBuildClient ciBuildClient = getCiBuildClient(server, pauses);
    server.setDispatcher(new okhttp3.mockwebserver.Dispatcher() {
      @Override
      public MockResponse dispatch(okhttp3.mockwebserver.RecordedRequest request) {
        return new MockResponse().setResponseCode(503);
      }
    });
    org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class, () -> ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, null));
    assertThat(pauses).containsExactly(1000L);
    assertThat(server.getRequestCount()).isEqualTo(2);
  }

  /** a build server that can't be connected to is tried a few more times, further apart, before the build goes on without it */
  @Test
  void aBuildServerThatCantBeReachedIsTriedAgain() throws IOException {
    MockWebServer server = new MockWebServer();
    java.util.List<Long> pauses = new java.util.ArrayList<>();
    CIBuildClient ciBuildClient = getCiBuildClient(server, pauses);
    server.shutdown(); // nothing is listening on the port now: connection refused
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class,
      () -> ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, null));
    assertThat(e.getMessage()).startsWith("Unable to load the package '" + DUMMY_PACKAGE + "' from the current build server: the list of builds at ");
    assertThat(pauses).containsExactly(1000L, 2000L, 5000L, 10000L);
  }

  @Test
  public void testOnlyOneQasQueryUnderRefreshThreshold() throws IOException, InterruptedException {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);
    enqueueDummyTgzStream(server, "fake tgz");
    verifyInputStreamContent(ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, "main"), "fake tgz");

    assertThat(server.getRequestCount()).isEqualTo(2);
    assertThat(server.takeRequest().getPath()).startsWith("/ig/qas.json?nocache=");
    assertThat(server.takeRequest().getPath()).startsWith("/ig/Dummy-Organisation/dummy-project/branches/main/package.tgz");

    enqueueDummyTgzStream(server, "fake tgz 2");

    verifyInputStreamContent(ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, "main"), "fake tgz 2");
  }

  @Test
  void testNewQasQueryOverRefreshThreshold() throws IOException, InterruptedException {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);
    enqueueDummyTgzStream(server, "fake tgz");
    verifyInputStreamContent(ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, "main"), "fake tgz");

    assertThat(server.getRequestCount()).isEqualTo(2);
    assertThat(server.takeRequest().getPath()).startsWith("/ig/qas.json?nocache=");
    assertThat(server.takeRequest().getPath()).startsWith("/ig/Dummy-Organisation/dummy-project/branches/main/package.tgz");

    enqueueJson(server, dummyQas);
    enqueueDummyTgzStream(server, "fake tgz 2");

    Thread.sleep(1500);
    verifyInputStreamContent(ciBuildClient.loadFromCIBuild(DUMMY_PACKAGE, "main"), "fake tgz 2");
  }

  @Test
  void testGetPackageId() {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);

    String packageId = ciBuildClient.getPackageId(DUMMY_PACKAGE_URL);
    assertThat(packageId).isEqualTo(DUMMY_PACKAGE);
  }

  @Test
  void testGetPackageUrl() {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);

    String packageUrl = ciBuildClient.getPackageUrl(DUMMY_PACKAGE);
    assertThat(packageUrl).isEqualTo(DUMMY_PACKAGE_URL);
  }

  @Test
  void testIsCurrentPackage() throws IOException {
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);

    enqueueJson(server, dummyManifest);

    NpmPackage npmPackage = Mockito.spy(NpmPackage.empty());
    doReturn(DUMMY_PACKAGE_DATE).when(npmPackage).date();
    doReturn(DUMMY_PACKAGE_URL).when(npmPackage).url();
    assertTrue(ciBuildClient.isCurrent(DUMMY_PACKAGE, npmPackage));
    enqueueJson(server, dummyManifest);

    String wrongDate = "1092302309";
    assertThat(wrongDate).isNotEqualTo(DUMMY_PACKAGE_DATE);
    doReturn(wrongDate).when(npmPackage).date();
    assertFalse(ciBuildClient.isCurrent(DUMMY_PACKAGE, npmPackage));
  }

  @Test
  void testIsCurrentBranchPackage() throws IOException, InterruptedException {
    // a branch's ci-build (current$branch) is checked against the branch's own manifest
    MockWebServer server = new MockWebServer();
    CIBuildClient ciBuildClient = getCiBuildClient(server);

    enqueueJson(server, dummyQas);
    enqueueJson(server, dummyManifest);

    NpmPackage npmPackage = Mockito.spy(NpmPackage.empty());
    doReturn(DUMMY_PACKAGE_DATE).when(npmPackage).date();
    assertTrue(ciBuildClient.isCurrent(DUMMY_PACKAGE, npmPackage, "my-branch"));

    server.takeRequest(); // qas.json
    // JsonParser.parseObjectFromUrl adds ?nocache=<time>, so compare the path without the query
    assertThat(server.takeRequest().getRequestUrl().encodedPath()).isEqualTo("/ig/Dummy-Organisation/dummy-project/branches/my-branch/package.manifest.json");

    enqueueJson(server, dummyManifest);
    doReturn("1092302309").when(npmPackage).date();
    assertFalse(ciBuildClient.isCurrent(DUMMY_PACKAGE, npmPackage, "my-branch"));
  }

  private static void enqueueDummyTgzStream(MockWebServer server, String fake_tgz) {
    server.enqueue(
      new MockResponse()
        .setBody(fake_tgz)
        .addHeader("Content-Type", "application/text")
        .setResponseCode(200));
  }


  private static CIBuildClient getCiBuildClient(MockWebServer server) {
    HttpUrl serverRoot = server.url("");
    return new CIBuildClient(serverRoot.toString().substring(0, serverRoot.toString().length() - 1), 1000, false);
  }


  /** a client that records the pauses before its retries of qas.json, instead of waiting */
  private static CIBuildClient getCiBuildClient(MockWebServer server, java.util.List<Long> pauses) {
    HttpUrl serverRoot = server.url("");
    return new CIBuildClient(serverRoot.toString().substring(0, serverRoot.toString().length() - 1), 1000, false) {
      @Override
      protected void pauseBeforeRetry(long millis) {
        pauses.add(millis);
      }
    };
  }

  private static void enqueueJson(MockWebServer server, String qasJson) {
    byte[] payload = qasJson.getBytes(StandardCharsets.UTF_8);
    server.enqueue(
      new MockResponse()
        .setBody(new String(payload))
        .addHeader("Content-Type", "application/json")
        .setResponseCode(200)
    );
  }

  private static void verifyInputStreamContent(BasePackageCacheManager.InputStreamWithSrc inputStream, String expected) throws IOException {
    String content = new String(inputStream.stream.readAllBytes());
    assertThat(content).isEqualTo(expected);
  }
}
