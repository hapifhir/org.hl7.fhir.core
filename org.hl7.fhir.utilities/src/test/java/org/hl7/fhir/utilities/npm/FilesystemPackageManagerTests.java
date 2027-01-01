package org.hl7.fhir.utilities.npm;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.*;
import javax.annotation.Nonnull;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

public class FilesystemPackageManagerTests {

  private static final String DUMMY_URL_1 = "https://dummy1.org";
  private static final String DUMMY_URL_2 = "https://dummy2.org";

  private static final String DUMMY_URL_3 = "https://dummy3.org";

  private static final String DUMMY_URL_4 = "https://dummy4.org";
  public static final String CURRENT_PACKAGE_CACHE_VERSION = "4";
  public static final String MULTITHREAD_TEST_NAME_PATTERN = "Test iteration {0}: {1} threads {2} packageCacheManagers";
  private final List<PackageServer> dummyPrivateServers = List.of(
     new PackageServer(DUMMY_URL_1),
     new PackageServer(DUMMY_URL_2)
  );

  private final List<PackageServer> dummyDefaultServers = List.of(
    new PackageServer(DUMMY_URL_3),
    new PackageServer(DUMMY_URL_4)
  );

  @Test
  void testDefaultServers() throws IOException {
    FilesystemPackageCacheManager filesystemPackageCacheManager = getFilesystemPackageCacheManager(false);

    assertEquals(4, filesystemPackageCacheManager.myPackageServers.size());
    assertEquals(DUMMY_URL_1, filesystemPackageCacheManager.myPackageServers.get(0).getUrl());
    assertEquals(DUMMY_URL_2, filesystemPackageCacheManager.myPackageServers.get(1).getUrl());
    assertEquals(DUMMY_URL_3, filesystemPackageCacheManager.myPackageServers.get(2).getUrl());
    assertEquals(DUMMY_URL_4, filesystemPackageCacheManager.myPackageServers.get(3).getUrl());
  }

  @Test
  void testIgnoreDefaultServers() throws IOException {
    FilesystemPackageCacheManager filesystemPackageCacheManager = getFilesystemPackageCacheManager(true);

    assertEquals(2, filesystemPackageCacheManager.myPackageServers.size());
    assertEquals(DUMMY_URL_1, filesystemPackageCacheManager.myPackageServers.get(0).getUrl());
    assertEquals(DUMMY_URL_2, filesystemPackageCacheManager.myPackageServers.get(1).getUrl());
  }

  @Nonnull
  private FilesystemPackageCacheManager getFilesystemPackageCacheManager(final boolean ignoreDefaultPackageServers) throws IOException {

    FilesystemPackageCacheManager.Builder builder = new FilesystemPackageCacheManager.Builder() {
      @Override
      protected boolean isIgnoreDefaultPackageServers() {
        return ignoreDefaultPackageServers;
      }

      @Override
      @Nonnull
      protected List<PackageServer> getDefaultServers() {
        return dummyDefaultServers;
      }

      @Override
      protected List<PackageServer> getConfiguredServers() {
        return dummyPrivateServers;
      }
    };

    return builder.build();

  }

  @Test
  void testUserCacheDirectory() throws IOException {
    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().build();
    assertEquals(System.getProperty("user.home") + File.separator + ".fhir" + File.separator + "packages", filesystemPackageCacheManager.getFolder());
  }

  /*
    Targeted folder will only be valid on -nix style systems.
   */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void testSystemCacheDirectory() throws IOException {
    File folder = new FilesystemPackageCacheManager.Builder().withSystemCacheFolder().getCacheFolder();
    assertEquals( "/var/lib/.fhir/packages", folder.getAbsolutePath());
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void testSystemCacheDirectoryWin() throws IOException {
    File folder = new FilesystemPackageCacheManager.Builder().withSystemCacheFolder().getCacheFolder();
    assertEquals( System.getenv("ProgramData") + "\\.fhir\\packages", folder.getAbsolutePath());
  }

  @Test
  void testCacheFolderThatIsAFile() throws IOException {
    // what the cache is given exists, but isn't a folder: said so, rather than failing at the first use of the cache
    File base = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-notAFolder"));
    File aFile = new File(base, "a-file");
    Files.writeString(aFile.toPath(), "not a folder");

    IOException e = assertThrows(IOException.class, () -> new FilesystemPackageCacheManager.Builder().withCacheFolder(aFile.getAbsolutePath()).build());
    assertThat(e.getMessage()).contains(aFile.getAbsolutePath()).contains("isn't a folder");
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void testCacheFolderThatCantBeRead() throws IOException {
    File cacheFolder = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-cantRead"));
    Files.setPosixFilePermissions(cacheFolder.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("---------"));
    try {
      // root can read it anyway: nothing to test then
      Assumptions.assumeTrue(cacheFolder.list() == null);
      IOException e = assertThrows(IOException.class, () -> new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheFolder.getAbsolutePath()).build());
      assertThat(e.getMessage()).contains(cacheFolder.getAbsolutePath()).contains("can't be read");
    } finally {
      Files.setPosixFilePermissions(cacheFolder.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void testCorruptPackageCleanup() throws IOException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));

    File dummyPackage = createDummyPackage(cacheDirectory, "example.fhir.uv.myig", "1.2.3");
    File dummyLockFile = createDummyLockFile(cacheDirectory, "example.fhir.uv.myig" , "1.2.3");

    assertThat(dummyPackage).isDirectory();
    assertThat(dummyPackage).exists();
    assertThat(dummyLockFile).exists();

    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();

    assertThat(dummyPackage).doesNotExist();
    assertThat(dummyLockFile).doesNotExist();
  }

  @Test
  void testLockedPackageIsntCleanedUp() throws IOException, InterruptedException, TimeoutException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));

    File dummyPackage = createDummyPackage(cacheDirectory, "example.fhir.uv.myig", "1.2.3");

    Thread lockThread = LockfileTestProcessUtility.lockWaitAndDeleteInNewProcess(cacheDirectory.getAbsolutePath(), "example.fhir.uv.myig#1.2.3.lock", 2);

    LockfileTestUtility.waitForLockfileCreation(cacheDirectory.getAbsolutePath(), "example.fhir.uv.myig#1.2.3.lock");
    File dummyLockFile = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "example.fhir.uv.myig#1.2.3.lock");

    assertThat(dummyPackage).isDirectory();
    assertThat(dummyPackage).exists();
    assertThat(dummyLockFile).exists();

    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();

    assertThat(dummyPackage).exists();
    assertThat(dummyLockFile).exists();

    lockThread.join();
  }

  @Test
  void testTimeoutForLockedPackageRead() throws IOException, InterruptedException, TimeoutException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest")).getAbsolutePath();

    final FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder()
      .withCacheFolder(pcmPath)
      .withLockParameters(new FilesystemPackageCacheManagerLocks.LockParameters(5,TimeUnit.SECONDS))
      .build();

    Assertions.assertTrue(pcm.listPackages().isEmpty());

    Thread lockThread = LockfileTestProcessUtility.lockWaitAndDeleteInNewProcess(pcmPath, "example.fhir.uv.myig#1.2.3.lock", 10);
    File directory = ManagedFileAccess.file(pcmPath, "example.fhir.uv.myig#1.2.3" );
    directory.mkdir();

    LockfileTestUtility.waitForLockfileCreation(pcmPath, "example.fhir.uv.myig#1.2.3.lock");

    IOException exception = assertThrows(IOException.class, () -> pcm.loadPackageFromCacheOnly("example.fhir.uv.myig", "1.2.3"));

    assertThat(exception.getMessage()).contains("Package cache timed out waiting for lock");
    assertThat(exception.getCause().getMessage()).contains("Timeout waiting for lock file deletion");
    lockThread.join();
  }

  @Test
  void testNoVersionIsTheLatestVersionInTheCacheNotTheLastInTextOrder() throws IOException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-latestVersionTest")).getAbsolutePath();
    final FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();
    // the folder a package is found in says what version it is asked for as: copies of the one package, as three versions
    pcm.addPackageToCache("example.fhir.uv.myig", "1.2.3", this.getClass().getResourceAsStream("/npm/dummy-package.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.2.3");
    File added = ManagedFileAccess.file(pcmPath, "example.fhir.uv.myig#1.2.3");
    for (String version : new String[] { "9.0.0", "10.0.0" }) {
      FileUtilities.copyDirectory(added.getAbsolutePath(), ManagedFileAccess.file(pcmPath, "example.fhir.uv.myig#" + version).getAbsolutePath(), null);
    }

    NpmPackage npmPackage = pcm.loadPackageFromCacheOnly("example.fhir.uv.myig", null);
    assertThat(npmPackage.getPath()).endsWith("example.fhir.uv.myig#10.0.0");
    assertThat(pcm.loadPackageFromCacheOnly("example.fhir.uv.myig", "9.0.0").getPath()).endsWith("example.fhir.uv.myig#9.0.0");
  }

  /**
   * The first server gives the answer to every request, the second one has 0.2.0 but not 0.2.1
   */
  @ParameterizedTest
  @CsvSource({
    "0.2.1, 404, true",
    "0.2.1, 410, true",
    "0.2.1, 403, false",
    "0.2.1, 429, false",
    "0.2.1, 503, false",
    "0.2.1, NO_ANSWER, false",
    "0.2, 503, true"
  })
  void testAnotherPatchIsOnlyUsedIfNoServerCanHaveTheVersion(String version, String answer, boolean usesAnotherPatch, @TempDir Path cacheFolder) throws IOException {
    MockPackageServer failing = new MockPackageServer();
    failing.getMockWebServer().setDispatcher(dispatcher(path -> "NO_ANSWER".equals(answer)
      ? new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
      : new MockResponse().setResponseCode(Integer.parseInt(answer))));
    MockPackageServer working = new MockPackageServer();
    Buffer dummyPackage = working.getDummyPackageAsBuffer();
    working.getMockWebServer().setDispatcher(dispatcher(path -> switch (path) {
      case "/example.fhir.uv.myig" -> new MockResponse().setBody("{\"versions\": {\"0.2.0\": {\"name\": \"example.fhir.uv.myig\", \"version\": \"0.2.0\"}}}");
      case "/example.fhir.uv.myig/0.2.0" -> new MockResponse().setBody(dummyPackage);
      default -> new MockResponse().setResponseCode(404);
    }));
    FilesystemPackageCacheManager pcm = packageCacheManager(cacheFolder, null, failing, working);

    try {
      if (usesAnotherPatch) {
        assertEquals("0.2.0", pcm.loadPackage("example.fhir.uv.myig", version).version());
      } else {
        FHIRException e = assertThrows(FHIRException.class, () -> pcm.loadPackage("example.fhir.uv.myig", version));
        assertThat(e.getMessage()).contains("example.fhir.uv.myig#" + version).contains(failing.getPackageServerUrl());
        assertThat(pcm.listPackages()).isEmpty();
      }
    } finally {
      failing.shutdown();
      working.shutdown();
    }
  }

  @Test
  void testServerFailureIsReportedForAPackageWithACiBuild(@TempDir Path cacheFolder) throws IOException {
    MockPackageServer server = new MockPackageServer();
    server.getMockWebServer().setDispatcher(dispatcher(path -> new MockResponse().setResponseCode(503)));
    // not an https server, so neither the package list nor the package can be read from it
    FilesystemPackageCacheManager pcm = packageCacheManager(cacheFolder, server.getPackageServerUrl() + "/ig", server);

    try {
      FHIRException e = assertThrows(FHIRException.class, () -> pcm.loadPackage("example.fhir.uv.myig", "0.2.1"));
      assertThat(e.getMessage()).contains(server.getPackageServerUrl() + ": HTTP 503");
    } finally {
      server.shutdown();
    }
  }

  private static FilesystemPackageCacheManager packageCacheManager(Path cacheFolder, String ciBuildUrl, MockPackageServer... servers) throws IOException {
    return new FilesystemPackageCacheManager.Builder()
      .withCacheFolder(cacheFolder.toString())
      .withPackageServers(Arrays.stream(servers)
        .map(server -> new PackageServer(server.getPackageServerUrl()).withAllowHttp(true).withAllowPrivateNetwork(true))
        .toList())
      .withCiBuildClient(new CIBuildClient() {
        @Override
        String getPackageUrl(String packageId) {
          return ciBuildUrl;
        }
      })
      .build();
  }

  private static Dispatcher dispatcher(Function<String, MockResponse> responses) {
    return new Dispatcher() {
      @Nonnull
      @Override
      public MockResponse dispatch(@Nonnull RecordedRequest request) {
        return responses.apply(request.getPath());
      }
    };
  }

  @Test
  void testReadFromCacheOnlyWaitsForLockDelete() throws IOException, InterruptedException, TimeoutException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest")).getAbsolutePath();

    final FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();

    Assertions.assertTrue(pcm.listPackages().isEmpty());

    pcm.addPackageToCache("example.fhir.uv.myig", "1.2.3", this.getClass().getResourceAsStream("/npm/dummy-package.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.2.3");

    String packageAndVersion = "example.fhir.uv.myig#1.2.3";

    //Now sneak in a new lock file and directory:

    File directory = ManagedFileAccess.file(pcmPath, packageAndVersion);
    directory.mkdir();

    Thread lockThread = LockfileTestProcessUtility.lockWaitAndDeleteInNewProcess(pcmPath, "example.fhir.uv.myig#1.2.3.lock", 5);
    LockfileTestUtility.waitForLockfileCreation(pcmPath, "example.fhir.uv.myig#1.2.3.lock");

    NpmPackage npmPackage = pcm.loadPackageFromCacheOnly("example.fhir.uv.myig", "1.2.3");

    assertThat(npmPackage.id()).isEqualTo("example.fhir.uv.myig");

    lockThread.join();
  }

  /**
   * A package with two files of the same name, installed by a lenient cache manager (the XIG), is in the cache with a
   * marker: a cache manager that isn't lenient refuses to load it, and a lenient one loads it
   */
  @Test
  void testLenientInstallIsRefusedByOthers() throws IOException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-duplicateNames")).getAbsolutePath();
    byte[] packageJson = "{\"name\":\"example.dup\",\"version\":\"1.0.0\",\"fhirVersions\":[\"4.0.1\"],\"dependencies\":{}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    java.io.ByteArrayOutputStream tgz = new java.io.ByteArrayOutputStream();
    try (org.apache.commons.compress.archivers.tar.TarArchiveOutputStream tar = new org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(
        new org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream(tgz), "UTF-8")) {
      for (String name : new String[] {"package/package.json", "package/Patient-a.json", "package/Patient-a.json"}) {
        byte[] content = name.endsWith("package.json") ? packageJson : "{\"resourceType\":\"Patient\",\"id\":\"a\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.apache.commons.compress.archivers.tar.TarArchiveEntry entry = new org.apache.commons.compress.archivers.tar.TarArchiveEntry(name);
        entry.setSize(content.length);
        tar.putArchiveEntry(entry);
        tar.write(content);
        tar.closeArchiveEntry();
      }
    }

    FilesystemPackageCacheManager strict = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();
    assertThrows(IOException.class, () -> strict.addPackageToCache("example.dup", "1.0.0", new java.io.ByteArrayInputStream(tgz.toByteArray()), "test"));

    FilesystemPackageCacheManager lenient = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();
    lenient.setAllowDuplicateNames(true);
    lenient.addPackageToCache("example.dup", "1.0.0", new java.io.ByteArrayInputStream(tgz.toByteArray()), "test");
    assertTrue(ManagedFileAccess.file(org.hl7.fhir.utilities.Utilities.path(pcmPath, "example.dup#1.0.0", NpmPackage.DUPLICATE_NAMES_MARKER)).exists());
    assertNotNull(lenient.loadPackageFromCacheOnly("example.dup", "1.0.0"));

    IOException thrown = assertThrows(IOException.class, () -> strict.loadPackageFromCacheOnly("example.dup", "1.0.0"));
    assertTrue(thrown.getMessage().contains("package/Patient-a.json"), thrown.getMessage());
  }

  /**
    We repeat the same tests multiple times here, in order to catch very rare edge cases.
   */
  public static Stream<Arguments> packageCacheMultiThreadTestParams() {
    List<Arguments> params = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      params.add(Arguments.of(i,100, 1));
      params.add(Arguments.of(i,10,10));
      params.add(Arguments.of(i,100, 10));
    }
    return params.stream();
  }

  private File createDummyTemp(File cacheDirectory, String lowerCase) throws IOException {
    File dir = createDummyPackage(cacheDirectory, lowerCase);
    // old enough to be abandoned - deleteOldTempDirectories leaves recent ones alone
    dir.setLastModified(System.currentTimeMillis() - 2L * 60L * 60L * 1000L);
    return dir;
  }

  private File createDummyPackage(File cacheDirectory, String packageName, String packageVersion) throws IOException {
    String directoryName = packageName + "#" + packageVersion;
    return createDummyPackage(cacheDirectory, directoryName);
  }

  private static File createDummyPackage(File cacheDirectory, String directoryName) throws IOException {
    File packageDirectory = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), directoryName);
    packageDirectory.mkdirs();

    File dummyContentFile = ManagedFileAccess.file(packageDirectory.getAbsolutePath(), "dummy.txt");
    FileWriter wr = new FileWriter(dummyContentFile);
    wr.write("Ain't nobody here but us chickens");
    wr.flush();
    wr.close();
    return packageDirectory;
  }

  private File createDummyLockFile(File cacheDirectory, String packageName, String packageVersion) throws IOException {
    final File dummyLockFile = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), packageName + "#" + packageVersion + ".lock");
    final FileWriter wr = new FileWriter(dummyLockFile);
    wr.write("Ain't nobody here but us chickens");
    wr.flush();
    wr.close();
    return dummyLockFile;
  }

  private void assertThatDummyTempExists(File cacheDirectory, String dummyTempPackage) throws IOException {
    File dummyTempDirectory = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), dummyTempPackage);
    assertThat(dummyTempDirectory).exists();

    File dummyContentFile = ManagedFileAccess.file(dummyTempDirectory.getAbsolutePath(), "dummy.txt");
    assertThat(dummyContentFile).exists();
  }

  @ParameterizedTest
  @CsvSource({
    "current$my-branch, true",
    "current$2026-11-gg-supplement-unversioned, true",
    "current$v1.2_x, true",
    "current, false",
    "1.2.3, false",
    "dev, false",
    // the branch name is used in a url and a folder name: no '/' (not supported), and nothing else odd
    "current$, false",
    "current$a/b, false",
    "current$../x, false",
    "current$-x, false",
    "current$a b, false",
    "current$$x, false"
  })
  void testIsCurrentBranch(String version, boolean expected) {
    assertEquals(expected, FilesystemPackageCacheManager.isCurrentBranch(version), version);
  }

  /**
   * A current$branch with a bad branch name is refused before it's looked for in the cache or fetched: the branch is
   * used in a folder name and in a url (current$../../x would be fetched from build.fhir.org/ig/../../x)
   */
  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {
    "current$../../x",
    "current$a/b",
    "current$",
    "current$-x"})
  void aBadBranchIsRefusedBeforeItIsUsed(String version) throws IOException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-branch"));
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();
    org.hl7.fhir.exceptions.FHIRException e = org.junit.jupiter.api.Assertions.assertThrows(org.hl7.fhir.exceptions.FHIRException.class, () -> pcm.loadPackage("example.fhir.uv.myig", version));
    assertTrue(e.getMessage().contains("illegal"), e.getMessage());
  }

  /**
   * A branch's ci-build (current$branch) loads from start to finish when a released version of the same package is
   * already in the cache: it's fetched from the branch on the ci-build server, cached as id#current$branch, and the next
   * load finds it in the cache (and checks it's still the branch's latest build). current$branch has no dots, so the
   * cache lookup used to treat it as a wildcard version, and fail matching it against the released version
   */
  @Test
  void aBranchBuildLoadsWhenAReleasedVersionIsCached() throws IOException, InterruptedException {
    org.hl7.fhir.utilities.http.ManagedWebAccess.loadFromFHIRSettings(org.hl7.fhir.utilities.settings.FhirSettingsPOJO.builder().ssrfProtectionEnabled(false).build());
    okhttp3.mockwebserver.MockWebServer server = new okhttp3.mockwebserver.MockWebServer();
    try {
      String root = server.url("").toString();
      CIBuildClient ci = new CIBuildClient(root.substring(0, root.length() - 1), 3600000, false);
      File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-branch-build"));
      FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).withCiBuildClient(ci).build();
      pcm.addPackageToCache("example.fhir.uv.myig", "1.0.0", this.getClass().getResourceAsStream("/npm/dummy-package.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.0.0");

      byte[] tgz;
      try (java.io.InputStream in = this.getClass().getResourceAsStream("/npm/dummy-package.tgz")) {
        tgz = in.readAllBytes();
      }
      server.enqueue(new okhttp3.mockwebserver.MockResponse().setBody("[{\"url\": \"http://somewhere.org/fhir/uv/myig\", \"package-id\": \"example.fhir.uv.myig\", "
          + "\"date\": \"Sat, 30 Nov, 2024 00:31:05 +0000\", \"repo\": \"Org/myig/branches/main/qa.json\"}]").addHeader("Content-Type", "application/json"));
      server.enqueue(new okhttp3.mockwebserver.MockResponse().setBody(new okio.Buffer().write(tgz)));

      NpmPackage npm = pcm.loadPackage("example.fhir.uv.myig", "current$my-branch");
      assertEquals("current$my-branch", npm.version());
      assertTrue(ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "example.fhir.uv.myig#current$my-branch").exists());
      server.takeRequest(); // qas.json
      assertEquals("/ig/Org/myig/branches/my-branch/package.tgz", server.takeRequest().getRequestUrl().encodedPath());

      // loaded again, it comes from the cache, once the branch's manifest says it's still the latest build
      server.enqueue(new okhttp3.mockwebserver.MockResponse().setBody("{\"date\": \"" + npm.date() + "\"}").addHeader("Content-Type", "application/json"));
      assertEquals("current$my-branch", pcm.loadPackage("example.fhir.uv.myig", "current$my-branch").version());
      assertEquals("/ig/Org/myig/branches/my-branch/package.manifest.json", server.takeRequest().getRequestUrl().encodedPath());
      assertEquals(3, server.getRequestCount());

      // and the released version is still there
      assertEquals("1.0.0", pcm.loadPackage("example.fhir.uv.myig", "1.0.0").version());
    } finally {
      server.shutdown();
      org.hl7.fhir.utilities.http.ManagedWebAccess.loadFromFHIRSettings();
    }
  }

  @Test
  void anUnresolvedPackageSaysWhyEachServerFailed() throws IOException {
    MockPackageServer failing = new MockPackageServer();
    MockPackageServer missing = new MockPackageServer();
    MockPackageServer ciBuild = new MockPackageServer();
    try {
      // the version asked for, then the same major.minor
      failing.enqueueResponseCode(503);
      failing.enqueueResponseCode(500);
      missing.enqueueResponseCode(404);
      missing.enqueueResponseCode(404);
      ciBuild.enqueueResponseCode(404);
      File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-unresolved"));
      FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath())
        .withCiBuildClient(new CIBuildClient(ciBuild.getPackageServerUrl(), 3600000, false)).build();
      pcm.myPackageServers.clear();
      for (MockPackageServer server : List.of(failing, missing)) {
        pcm.addPackageServer(new PackageServer(server.getPackageServerUrl())
          .withServerType(PackageServer.PackageServerType.NPM).withAllowHttp(true).withAllowPrivateNetwork(true));
      }

      FHIRException e = assertThrows(FHIRException.class, () -> pcm.loadPackage("example.fhir.uv.myig", "0.2"));
      assertEquals("Unable to resolve package id example.fhir.uv.myig#0.2 (" + failing.getPackageServerUrl() + ": HTTP 503; "
        + missing.getPackageServerUrl() + ": HTTP 404)", e.getMessage());
    } finally {
      failing.shutdown();
      missing.shutdown();
      ciBuild.shutdown();
    }
  }

  @Test
  void testCreatesIniIfDoesntExistAndCacheStaysIntact() throws IOException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));
    File cacheIni = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "packages.ini");

    createDummyPackage(cacheDirectory, "example.fhir.uv.myig", "1.2.3");

    String dummyTempPackage = UUID.randomUUID().toString().toLowerCase();
    createDummyTemp(cacheDirectory, dummyTempPackage);
    assertThatDummyTempExists(cacheDirectory, dummyTempPackage);

    assertThat(cacheIni).doesNotExist();
    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();
    assertInitializedTestCacheIsValid(cacheDirectory, true);
  }



  @Test
  void testLeavesRecentTempDirectoryAlone() throws IOException {
    // another process may be extracting a package into it right now
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));
    String recentTemp = UUID.randomUUID().toString().toLowerCase();
    createDummyPackage(cacheDirectory, recentTemp);
    String oldTemp = UUID.randomUUID().toString().toLowerCase();
    createDummyTemp(cacheDirectory, oldTemp);

    new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();
    new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();

    assertThatDummyTempExists(cacheDirectory, recentTemp);
    assertThat(ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), oldTemp)).doesNotExist();
  }

  @Test
  void testClearsCacheIfVersionIsWrong() throws IOException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));
    File cacheIni = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "packages.ini");

    createDummyPackage(cacheDirectory, "example.fhir.uv.myig", "1.2.3");
    String dummyTempPackage = UUID.randomUUID().toString().toLowerCase();
    createDummyTemp(cacheDirectory, dummyTempPackage);
    assertThatDummyTempExists(cacheDirectory, dummyTempPackage);


    IniFile ini = new IniFile(cacheIni.getAbsolutePath());
    ini.setStringProperty("cache", "version", "2", null);
    ini.save();

    assertThat(cacheIni).exists();
    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();
    assertInitializedTestCacheIsValid(cacheDirectory, false);
  }

  @Test
  void testCacheStaysIntactIfVersionIsTheSame() throws IOException {
    File cacheDirectory = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest"));
    File cacheIni = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "packages.ini");

    createDummyPackage(cacheDirectory, "example.fhir.uv.myig", "1.2.3");
    String dummyTempPackage = UUID.randomUUID().toString().toLowerCase();
    createDummyTemp(cacheDirectory, dummyTempPackage);
    assertThatDummyTempExists(cacheDirectory, dummyTempPackage);


    IniFile ini = new IniFile(cacheIni.getAbsolutePath());
    ini.setStringProperty("cache", "version", CURRENT_PACKAGE_CACHE_VERSION, null);
    ini.save();

    assertThat(cacheIni).exists();
    FilesystemPackageCacheManager filesystemPackageCacheManager = new FilesystemPackageCacheManager.Builder().withCacheFolder(cacheDirectory.getAbsolutePath()).build();
    assertInitializedTestCacheIsValid(cacheDirectory, true);
  }

  private void assertInitializedTestCacheIsValid(File cacheDirectory, boolean dummyPackageShouldExist) throws IOException {
    assertThat(cacheDirectory).exists();
    File iniFile = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "packages.ini");
    assertThat(ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "packages.ini")).exists();
    IniFile ini = new IniFile(iniFile.getAbsolutePath());
    String version = ini.getStringProperty("cache", "version");
    assertThat(version).isEqualTo(CURRENT_PACKAGE_CACHE_VERSION);

    File[] files = cacheDirectory.listFiles();
    if (dummyPackageShouldExist) {
      // Check that only packages.ini and our dummy package are in the cache. Our previous temp should be deleted.
      assertThat(files).hasSize(2); // packages.ini and example.fhir.uv.myig#1.2.3 (directory)

      File dummyPackage = ManagedFileAccess.file(cacheDirectory.getAbsolutePath(), "example.fhir.uv.myig#1.2.3");
      assertThat(dummyPackage).exists();

      File dummyContentFile = ManagedFileAccess.file(dummyPackage.getAbsolutePath(), "dummy.txt");
      assertThat(dummyContentFile).exists();
    } else {
      // Check that only packages.ini is in the cache.
      assertThat(files).hasSize(1);
    }
  }

  @Test
  void generatesIndexWhenMissing() throws IOException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest")).getAbsolutePath();

    final FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();

    Assertions.assertTrue(pcm.listPackages().isEmpty());

    NpmPackage npmPackage = pcm.addPackageToCache("example.fhir.uv.myig", "1.2.3", this.getClass().getResourceAsStream("/npm/dummy-package-no-index.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.2.3");
    Assertions.assertTrue(npmPackage.isIndexed());
  }

  @Test
  void testAddScopedPackage() throws IOException {
    String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-scopedPackageTest")).getAbsolutePath();

    final FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();

    Assertions.assertTrue(pcm.listPackages().isEmpty());

    NpmPackage npmPackage = pcm.addPackageToCache("@fhir/example.fhir.uv.myig", "1.2.3", this.getClass().getResourceAsStream("/npm/dummy-package-no-index-scoped.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.2.3");
    Assertions.assertTrue(npmPackage.isIndexed());
    Assertions.assertNotNull(pcm.loadPackage("@fhir/example.fhir.uv.myig", "1.2.3"));
  }

  private class MultiThreadTestRunnable implements Runnable {

    private final FilesystemPackageCacheManager pcm;
    private final String originatingTest;
    private final int index;
    private final int operation;

    private boolean successful = false;

    private MultiThreadTestRunnable(FilesystemPackageCacheManager pcm, String originatingTest, int index, int operation) {
      this.pcm = pcm;
      this.originatingTest = originatingTest;
      this.index = index;
      this.operation = operation;
    }

    @Override
    public void run() {
      try {
      if (operation == 0) {
        pcm.addPackageToCache("example.fhir.uv.myig", "1.2.3", this.getClass().getResourceAsStream("/npm/dummy-package.tgz"), "https://packages.fhir.org/example.fhir.uv.myig/1.2.3");
      } else if (operation == 1) {
        pcm.clear();
      } else if (operation == 2) {
        pcm.loadPackageFromCacheOnly("example.fhir.uv.myig", "1.2.3");
      } else {
        pcm.removePackage("example.fhir.uv.myig", "1.2.3");
      }
      successful = true;
      System.out.println(getRunnableName() + " successful.");
    } catch (Exception e) {
      e.printStackTrace();
      System.err.println(getRunnableName() + " failed.");
    }
    }

    private @Nonnull String getRunnableName() {
      return "Test " + originatingTest + " Thread #" + index + " " + getOperationName();
    }

    public String getOperationName() {
      if (operation == 0) {
        return "addPackageToCache";
      } else if (operation == 1) {
        return "clear";
      } else if (operation == 2) {
        return "loadPackageFromCacheOnly";
      } else {
        return "removePackage";
      }
    }
  }

  @MethodSource("packageCacheMultiThreadTestParams")
  @ParameterizedTest(name = MULTITHREAD_TEST_NAME_PATTERN)
  @Timeout(120)
  void packageCacheMultiThreadTest(final int testIteration, final int threadTotal, final int packageCacheManagerTotal) throws IOException {
    final String testName = MessageFormat.format(MULTITHREAD_TEST_NAME_PATTERN, testIteration, threadTotal, packageCacheManagerTotal);
    System.out.println("Test name: " + testName);
    final String pcmPath = ManagedFileAccess.fromPath(Files.createTempDirectory("fpcm-multithreadingTest")).getAbsolutePath();
    System.out.println("Using temp pcm path: " + pcmPath);
    FilesystemPackageCacheManager[] packageCacheManagers = new FilesystemPackageCacheManager[packageCacheManagerTotal];
    Random rand = new Random();

    Map<Thread, MultiThreadTestRunnable> threads = new HashMap<>();

    for (int i = 0; i < threadTotal; i++) {
      final int randomPCM = rand.nextInt(packageCacheManagerTotal);
      if (packageCacheManagers[randomPCM] == null) {
        packageCacheManagers[randomPCM] = new FilesystemPackageCacheManager.Builder().withCacheFolder(pcmPath).build();
      }
      final FilesystemPackageCacheManager pcm = packageCacheManagers[randomPCM];

      final int randomOperation = rand.nextInt(4);
      MultiThreadTestRunnable runnable = new MultiThreadTestRunnable(pcm, testName, i, randomOperation);

      Thread t = new Thread(runnable);
      threads.put(t, runnable);
      t.start();
    }
    final int threadTimeout = 30000;
    threads.forEach((thread, aliveRunnable) -> {
      try {
        thread.join(threadTimeout);
      } catch (InterruptedException e) {
        e.printStackTrace();
      }
      if (thread.isAlive()) {
        System.err.println("Thread with Runnable " + aliveRunnable.getRunnableName() + " alive after " + threadTimeout + " milliseconds. Printing stack");
        for (StackTraceElement element : thread.getStackTrace()) {
          System.err.println(element);
        }
        System.err.println("State of other threads:");
        for (MultiThreadTestRunnable runnable : threads.values()) {
          System.err.println("  " + runnable.getRunnableName() + ": " + runnable.successful);
        }
        fail();
      }
    });

    for (MultiThreadTestRunnable runnable : threads.values()) {
      assertThat(runnable.successful).isTrue();
    }
  }
}
