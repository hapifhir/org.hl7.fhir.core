package org.hl7.fhir.utilities.tests;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.npm.CommonPackages;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.MockPackageServer;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.PackageServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;

class PackageCacheTests {

  private static final String US_CORE = "hl7.fhir.us.core";

  private static final Map<String, List<String>> PUBLISHED_VERSIONS = Map.of(
    CommonPackages.ID_PUBPACK, List.of("0.2.3", CommonPackages.VER_PUBPACK, "0.2.9"),
    US_CORE, List.of("3.0.0", "3.0.1", "3.1.0", "3.1.1", "4.0.0"),
    "kbv.basis", List.of("1.7.0"));

  /** Ignores the case of package ids, as packages.fhir.org does (packages2.fhir.org does not) */
  private static class PackageDispatcher extends Dispatcher {
    @Nonnull
    @Override
    public MockResponse dispatch(@Nonnull RecordedRequest request) {
      List<String> path = request.getRequestUrl().pathSegments();
      String id = path.get(0).toLowerCase(Locale.ROOT);
      List<String> versions = PUBLISHED_VERSIONS.getOrDefault(id, List.of());
      if (path.size() == 1 && !versions.isEmpty()) {
        return new MockResponse().setBody(versionList(id, versions));
      }
      if (path.size() == 2 && versions.contains(path.get(1))) {
        return new MockResponse().setBody(tgz(id, path.get(1)));
      }
      return new MockResponse().setResponseCode(404);
    }
  }

  @TempDir
  Path cacheFolder;

  private MockPackageServer server;

  @BeforeEach
  void startServer() throws IOException {
    server = new MockPackageServer();
    server.getMockWebServer().setDispatcher(new PackageDispatcher());
  }

  @AfterEach
  void stopServer() throws IOException {
    server.shutdown();
  }

  @Test
  void testPath(@TempDir Path savedPackages) throws IOException {
    FilesystemPackageCacheManager cache = packageCacheManager();
    NpmPackage packageToDelete = cache.loadPackage(CommonPackages.ID_PUBPACK, CommonPackages.VER_PUBPACK);
    Assertions.assertNotNull(packageToDelete);
    cache.clear();
    List<String> list = cache.listPackages();
    Assertions.assertTrue(list.isEmpty(), "List should be empty but is "+list);
    NpmPackage packageToTest = cache.loadPackage(CommonPackages.ID_PUBPACK, CommonPackages.VER_PUBPACK);
    packageToTest.loadAllFiles();
    Assertions.assertNotNull(packageToTest);
    packageToTest.save(savedPackages.toFile());
    NpmPackage npm2 = cache.loadPackage(CommonPackages.ID_PUBPACK, "file:" + savedPackages.toAbsolutePath());
    Assertions.assertNotNull(npm2);
    list = cache.listPackages();
    Assertions.assertFalse(list.isEmpty());
  }

  @Test
  void testPatchWildCard() throws IOException {
    FilesystemPackageCacheManager cache = packageCacheManager();
    Assertions.assertEquals("3.1.0", cache.loadPackage(US_CORE, "3.1.0").version());
    Assertions.assertEquals("3.1.1", cache.loadPackage(US_CORE, "3.1.1").version());
    Assertions.assertEquals("3.1.1", cache.loadPackage(US_CORE, "3.1.x").version());
    Assertions.assertEquals("3.0.1", cache.loadPackage(US_CORE, "3.0.x").version());
  }

  @Test
  void testNotCaseSensitive() throws IOException {
    FilesystemPackageCacheManager cache = packageCacheManager();
    Assertions.assertEquals("1.7.0", cache.loadPackage("KBV.Basis", "1.7.0").version());
    Assertions.assertEquals("1.7.0", cache.loadPackage("kbv.basis", "1.7.0").version());
  }

  @Test
  void testLastReleasedVersion() throws IOException {
    FilesystemPackageCacheManager cache = packageCacheManager();
    Assertions.assertEquals("0.2.3", cache.loadPackage(CommonPackages.ID_PUBPACK, "0.2.3").version());
    Assertions.assertEquals(CommonPackages.VER_PUBPACK, cache.loadPackage(CommonPackages.ID_PUBPACK).version());
  }

  @Test
  void testMinimal() throws IOException {
    FilesystemPackageCacheManager cache = packageCacheManager();
    NpmPackage uscore = cache.loadPackage(US_CORE, "3.1.0");
    cache.setMinimalMemory(true);
    NpmPackage uscoreMin = cache.loadPackage(US_CORE, "3.1.0");
    Assertions.assertEquals(uscore.version(), uscoreMin.version());
    Assertions.assertEquals(uscore.getFolders().size(), uscoreMin.getFolders().size());
    Assertions.assertEquals(uscore.list("package").size(), uscoreMin.list("package").size());
    byte[] b1 = FileUtilities.streamToBytes(uscore.load(uscore.list("package").get(1)));
    byte[] b2 = FileUtilities.streamToBytes(uscoreMin.load(uscore.list("package").get(1)));
    Assertions.assertArrayEquals(b1, b2);
  }

  private FilesystemPackageCacheManager packageCacheManager() throws IOException {
    PackageServer packageServer = new PackageServer(server.getPackageServerUrl())
      .withAllowHttp(true)
      .withAllowPrivateNetwork(true);
    return new FilesystemPackageCacheManager.Builder()
      .withCacheFolder(cacheFolder.toString())
      .withPackageServers(List.of(packageServer))
      .build();
  }

  private static String versionList(String id, List<String> versions) {
    return versions.stream()
      .map(version -> "\"" + version + "\": " + packageJson(id, version))
      .collect(Collectors.joining(", ", "{\"name\": \"" + id + "\", \"versions\": {", "}}"));
  }

  private static String packageJson(String id, String version) {
    return "{\"name\": \"" + id + "\", \"version\": \"" + version + "\", \"date\": \"2024-01-01T00:00:00Z\", \"fhirVersions\": [\"4.0.1\"]}";
  }

  private static Buffer tgz(String id, String version) {
    Buffer buffer = new Buffer();
    try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new GzipCompressorOutputStream(buffer.outputStream()))) {
      addFile(tar, "package/package.json", packageJson(id, version));
      addFile(tar, "package/Patient-a.json", "{\"resourceType\": \"Patient\", \"id\": \"a\"}");
      addFile(tar, "package/Patient-b.json", "{\"resourceType\": \"Patient\", \"id\": \"b\"}");
      addFile(tar, "package/example/Patient-c.json", "{\"resourceType\": \"Patient\", \"id\": \"c\"}");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return buffer;
  }

  private static void addFile(TarArchiveOutputStream tar, String name, String content) throws IOException {
    byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
    TarArchiveEntry entry = new TarArchiveEntry(name);
    entry.setSize(bytes.length);
    tar.putArchiveEntry(entry);
    tar.write(bytes);
    tar.closeArchiveEntry();
  }
}
