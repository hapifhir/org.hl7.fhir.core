package org.hl7.fhir.utilities.npm;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The OID index of a package folder (NpmPackageFolder.oidIndex()): where it comes from, and when it's built again
 */
class NpmPackageOidIndexTests {

  private static final String PACKAGE_JSON = "{\"name\":\"test\",\"version\":\"0.0.1\",\"fhirVersions\":[\"4.0.1\"],\"dependencies\":{}}";
  private static final String VS_Y = "{\"resourceType\":\"ValueSet\",\"id\":\"y\",\"url\":\"http://example.org/ValueSet/y\",\"identifier\":[{\"value\":\"urn:oid:2.3.4\"}]}";
  private static final String NS_Z = "{\"resourceType\":\"NamingSystem\",\"id\":\"z\",\"kind\":\"codesystem\",\"uniqueId\":[{\"type\":\"oid\",\"value\":\"3.4.5\"},{\"type\":\"uri\",\"value\":\"http://example.org/z\"}]}";
  private static final String PATIENT = "{\"resourceType\":\"Patient\",\"id\":\"p\"}";

  // what the files above have (a folder on disk is indexed in the order of the file names)
  private static final String BUILT = "{\"oids-version\":"+NpmPackageIndexBuilder.CURRENT_OIDS_VERSION+",\"files\":{\"NamingSystem-z.json\":[\"3.4.5\"],\"ValueSet-y.json\":[\"2.3.4\"]},"
    + "\"uris\":{\"NamingSystem-z.json\":\"http://example.org/z\"}}";
  // a current .oids.json that isn't what the files have, to tell an index that was read from one that was built
  private static final String SHIPPED = "{\"oids-version\":"+NpmPackageIndexBuilder.CURRENT_OIDS_VERSION+",\"files\":{\"ValueSet-y.json\":[\"9.9.9\"]},\"uris\":{}}";

  @TempDir
  Path tempDir;

  /**
   * A package on disk that has a current .index.json, so that loading it doesn't index it: what happens to the
   * .oids.json is then up to oidIndex()
   */
  private File packageOnDisk() throws IOException {
    File pkg = ManagedFileAccess.file(Utilities.path(tempDir.toString(), "test#0.0.1", "package"));
    FileUtilities.createDirectory(pkg.getAbsolutePath());
    write(pkg, "package.json", PACKAGE_JSON);
    write(pkg, "ValueSet-y.json", VS_Y);
    write(pkg, "NamingSystem-z.json", NS_Z);
    write(pkg, "Patient-p.json", PATIENT);
    write(pkg, "readme.txt", "not json");
    new NpmPackageIndexBuilder().execute(pkg.getAbsolutePath());
    return pkg;
  }

  private static void write(File folder, String name, String content) throws IOException {
    FileUtilities.stringToFile(content, Utilities.path(folder.getAbsolutePath(), name));
  }

  private static File oidsFile(File folder) throws IOException {
    return ManagedFileAccess.file(Utilities.path(folder.getAbsolutePath(), NpmPackageIndexBuilder.OIDS_FILENAME));
  }

  private static NpmPackage load(File pkg, boolean minimal) throws IOException {
    String root = pkg.getParentFile().getAbsolutePath();
    return minimal ? NpmPackage.fromFolderMinimal(root) : NpmPackage.fromFolder(root);
  }

  private static String compact(JsonObject json) {
    return JsonParser.compose(json, false);
  }

  private static String compact(File file) throws IOException {
    return compact(JsonParser.parseObject(file));
  }

  private static Map<String, List<String>> oidsByFile(NpmPackage npm) throws IOException {
    Map<String, List<String>> res = new HashMap<>();
    for (NpmPackage.PackageResourceInformation pri : npm.listIndexedResources()) {
      res.put(ManagedFileAccess.file(pri.getFilename()).getName(), pri.getOids());
    }
    return res;
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void testExistingOidIndexIsRead(boolean minimal) throws IOException {
    File pkg = packageOnDisk();
    write(pkg, NpmPackageIndexBuilder.OIDS_FILENAME, SHIPPED);

    NpmPackage npm = load(pkg, minimal);
    assertEquals(SHIPPED, compact(npm.getFolders().get("package").oidIndex()));
    assertEquals(SHIPPED, compact(oidsFile(pkg)));
    assertEquals(List.of("9.9.9"), oidsByFile(npm).get("ValueSet-y.json"));
  }

  static Stream<Arguments> unusableOidIndexes() {
    return Stream.of(
      Arguments.of("missing", null),
      Arguments.of("corrupt", "{\"oids-version\":"),
      Arguments.of("not an object", "[]"),
      Arguments.of("no version", "{\"files\":{\"ValueSet-y.json\":[\"9.9.9\"]},\"uris\":{}}"),
      Arguments.of("older version", SHIPPED.replace("\"oids-version\":"+NpmPackageIndexBuilder.CURRENT_OIDS_VERSION, "\"oids-version\":"+(NpmPackageIndexBuilder.CURRENT_OIDS_VERSION - 1))),
      Arguments.of("newer version", SHIPPED.replace("\"oids-version\":"+NpmPackageIndexBuilder.CURRENT_OIDS_VERSION, "\"oids-version\":"+(NpmPackageIndexBuilder.CURRENT_OIDS_VERSION + 1))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("unusableOidIndexes")
  void testOidIndexIsRebuiltAndSaved(String name, String content) throws IOException {
    for (boolean minimal : new boolean[] {false, true}) {
      File pkg = packageOnDisk();
      if (content == null) {
        assertTrue(oidsFile(pkg).delete());
      } else {
        write(pkg, NpmPackageIndexBuilder.OIDS_FILENAME, content);
      }

      NpmPackage npm = load(pkg, minimal);
      assertEquals(BUILT, compact(npm.getFolders().get("package").oidIndex()), name+" minimal="+minimal);
      assertEquals(BUILT, compact(oidsFile(pkg)), name+" minimal="+minimal);
      Map<String, List<String>> oids = oidsByFile(npm);
      assertEquals(List.of("2.3.4"), oids.get("ValueSet-y.json"));
      assertEquals(List.of("3.4.5"), oids.get("NamingSystem-z.json"));
      assertEquals(List.of(), oids.get("Patient-p.json"));
    }
  }

  // a file that is there but can't be read: an index without it would be saved, and used from then on
  @Test
  void testOidIndexIsNotBuiltOrSavedWithoutAFileThatCannotBeRead() throws IOException {
    File pkg = packageOnDisk();
    assertTrue(oidsFile(pkg).delete());
    File unreadable = ManagedFileAccess.file(Utilities.path(pkg.getAbsolutePath(), "ValueSet-y.json"));
    assumeTrue(unreadable.setReadable(false) && !unreadable.canRead(), "this file system (or user) can't make a file unreadable");
    try {
      NpmPackage npm = load(pkg, false);
      assertThrows(IOException.class, () -> npm.getFolders().get("package").oidIndex());
      assertFalse(oidsFile(pkg).exists());
      assertThrows(IOException.class, () -> npm.indexFolder("test#0.0.1", npm.getFolders().get("package")));
      assertFalse(oidsFile(pkg).exists());

      assertTrue(unreadable.setReadable(true));
      assertEquals(BUILT, compact(npm.getFolders().get("package").oidIndex()));
      assertEquals(BUILT, compact(oidsFile(pkg)));
    } finally {
      unreadable.setReadable(true);
    }
  }

  @Test
  void testNamingSystemUriIsReported() throws IOException {
    NpmPackage npm = load(packageOnDisk(), false);
    for (NpmPackage.PackageResourceInformation pri : npm.listIndexedResources("NamingSystem", "ValueSet")) {
      assertEquals("NamingSystem".equals(pri.getResourceType()) ? "http://example.org/z" : null, pri.getOidUri());
    }
  }

  @Test
  void testIndexingAFolderWritesTheOidIndex() throws IOException {
    File pkg = packageOnDisk();
    assertTrue(ManagedFileAccess.file(Utilities.path(pkg.getAbsolutePath(), ".index.json")).delete());
    write(pkg, NpmPackageIndexBuilder.OIDS_FILENAME, SHIPPED);

    // no .index.json, so the folder is indexed when it's loaded, and that replaces the .oids.json as well
    NpmPackage npm = load(pkg, false);
    assertEquals(BUILT, compact(oidsFile(pkg)));

    // and what was built is what's used: the file isn't read again
    write(pkg, NpmPackageIndexBuilder.OIDS_FILENAME, SHIPPED);
    assertEquals(BUILT, compact(npm.getFolders().get("package").oidIndex()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void testOidIndexThatCannotBeSavedIsBuiltOnce(boolean minimal) throws IOException {
    File pkg = packageOnDisk();
    // A folder in the place of the .oids.json: it can't be read, and it can't be replaced by a file. (A read-only
    // folder would be simpler, but it doesn't stop a test that runs as root from writing to it.)
    assertTrue(oidsFile(pkg).delete());
    FileUtilities.createDirectory(oidsFile(pkg).getAbsolutePath());

    NpmPackage npm = load(pkg, minimal);
    NpmPackage.NpmPackageFolder folder = npm.getFolders().get("package");
    JsonObject first = folder.oidIndex();
    assertEquals(BUILT, compact(first));
    assertTrue(oidsFile(pkg).isDirectory());

    // it's not built a second time: the files aren't read again
    write(pkg, "ValueSet-y.json", VS_Y.replace("2.3.4", "2.3.7"));
    assertSame(first, folder.oidIndex());
    assertEquals(List.of("2.3.4"), oidsByFile(npm).get("ValueSet-y.json"));
  }

  private static byte[] tgz(Map<String, String> files) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (GzipCompressorOutputStream gzipOut = new GzipCompressorOutputStream(baos);
         TarArchiveOutputStream tarOut = new TarArchiveOutputStream(gzipOut, "UTF-8")) {
      for (Map.Entry<String, String> e : files.entrySet()) {
        byte[] content = e.getValue().getBytes(StandardCharsets.UTF_8);
        TarArchiveEntry entry = new TarArchiveEntry(e.getKey());
        entry.setSize(content.length);
        tarOut.putArchiveEntry(entry);
        tarOut.write(content);
        tarOut.closeArchiveEntry();
      }
    }
    return baos.toByteArray();
  }

  /**
   * A package in a .tgz that comes with a current .oids.json that isn't what its files have
   */
  private static NpmPackage packageFromTgz() throws IOException {
    return NpmPackage.fromPackage(new ByteArrayInputStream(tgz(Map.of(
      "package/package.json", PACKAGE_JSON,
      "package/ValueSet-y.json", VS_Y,
      "package/NamingSystem-z.json", NS_Z,
      "package/Patient-p.json", PATIENT,
      "package/" + NpmPackageIndexBuilder.OIDS_FILENAME, SHIPPED))));
  }

  // the order of the files in a package in memory isn't fixed, so the index is compared file by file
  private static void assertBuilt(JsonObject oids) {
    assertNotNull(oids);
    assertEquals(NpmPackageIndexBuilder.CURRENT_OIDS_VERSION, oids.asInteger("oids-version"));
    JsonObject files = oids.getJsonObject("files");
    assertEquals(2, files.getProperties().size());
    assertEquals(List.of("2.3.4"), files.getStrings("ValueSet-y.json"));
    assertEquals(List.of("3.4.5"), files.getStrings("NamingSystem-z.json"));
    assertEquals("{\"NamingSystem-z.json\":\"http://example.org/z\"}", compact(oids.getJsonObject("uris")));
  }

  @Test
  void testOidIndexOfAPackageFromTgzIsBuiltNotTrusted() throws IOException {
    NpmPackage npm = packageFromTgz();
    NpmPackage.NpmPackageFolder folder = npm.getFolders().get("package");
    JsonObject oids = folder.oidIndex();
    assertBuilt(oids);
    assertSame(oids, folder.oidIndex());
    assertEquals(List.of("2.3.4"), oidsByFile(npm).get("ValueSet-y.json"));
  }

  @Test
  void testOidIndexFollowsFilesAddedAndRemoved() throws IOException {
    NpmPackage npm = packageFromTgz();
    NpmPackage.NpmPackageFolder folder = npm.getFolders().get("package");
    assertBuilt(folder.oidIndex());

    npm.addFile("package", "ValueSet-w.json", VS_Y.replace("2.3.4", "2.3.8").getBytes(StandardCharsets.UTF_8), "ValueSet");
    assertEquals(List.of("2.3.8"), folder.oidIndex().getJsonObject("files").getStrings("ValueSet-w.json"));

    folder.removeFile("ValueSet-w.json");
    assertBuilt(folder.oidIndex());

    folder.removeFile("ValueSet-y.json");
    assertFalse(folder.oidIndex().getJsonObject("files").has("ValueSet-y.json"));
  }

  @Test
  void testSaveToFolderWritesTheOidIndex() throws IOException {
    NpmPackage npm = packageFromTgz();
    File dir = ManagedFileAccess.file(Utilities.path(tempDir.toString(), "saved"));
    FileUtilities.createDirectory(dir.getAbsolutePath());
    npm.save(dir);

    File saved = ManagedFileAccess.file(Utilities.path(dir.getAbsolutePath(), "test", "package", NpmPackageIndexBuilder.OIDS_FILENAME));
    assertTrue(saved.exists());
    assertBuilt(JsonParser.parseObject(saved));
  }

  @Test
  void testSaveToStreamWritesTheOidIndex() throws IOException {
    NpmPackage npm = packageFromTgz();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    npm.save(out);

    Map<String, byte[]> entries = new HashMap<>();
    NpmPackage.readTgz(new ByteArrayInputStream(out.toByteArray()), "test", 0, new NpmPackage.TgzEntryHandler() {
      @Override
      public void folder(String name) {
        // nothing
      }

      @Override
      public void file(String name, InputStream content) throws IOException {
        entries.put(name, content.readAllBytes());
      }
    });
    byte[] saved = entries.get("package/" + NpmPackageIndexBuilder.OIDS_FILENAME);
    assertNotNull(saved);
    assertBuilt(JsonParser.parseObject(saved));
  }
}
