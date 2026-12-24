package org.hl7.fhir.utilities.npm;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MinimalMemoryTests {

  @TempDir
  Path cacheFolder;

  private MockPackageServer server;

  @BeforeEach
  void startServer() throws IOException {
    server = new MockPackageServer();
  }

  @AfterEach
  void stopServer() throws IOException {
    server.shutdown();
  }

  @Test
  void testFetch() throws IOException {
    server.enqueueDummyPackageDescription();
    server.enqueueDummyPackage();
    PackageServer packageServer = new PackageServer(server.getPackageServerUrl())
      .withServerType(PackageServer.PackageServerType.NPM)
      .withAllowHttp(true)
      .withAllowPrivateNetwork(true);
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder()
      .withCacheFolder(cacheFolder.toString())
      .withPackageServers(List.of(packageServer))
      .build();
    pcm.setMinimalMemory(true);

    NpmPackage npm = pcm.loadPackage(MockPackageServer.DUMMY_PACKAGE_NAME, MockPackageServer.DUMMY_PACKAGE_VERSION);

    assertTrue(npm.isMinimalMemory());
  }

}
