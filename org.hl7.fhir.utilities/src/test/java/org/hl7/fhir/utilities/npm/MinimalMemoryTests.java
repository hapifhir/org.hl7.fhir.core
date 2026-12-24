package org.hl7.fhir.utilities.npm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MinimalMemoryTests {

  @TempDir
  Path cacheFolder;

  @Test
  void testInstallAndLoad() throws IOException {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheFolder.toString()).build();
    pcm.setMinimalMemory(true);

    try (InputStream tgz = getClass().getResourceAsStream("/npm/dummy-package.tgz")) {
      NpmPackage installed = pcm.addPackageToCache("example.fhir.uv.myig", "1.2.3", tgz, "dummy-package.tgz");
      assertTrue(installed.isMinimalMemory());
    }

    NpmPackage loaded = pcm.loadPackage("example.fhir.uv.myig", "1.2.3");
    assertTrue(loaded.isMinimalMemory());
  }

}
