package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.NpmPackageIndexBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A resource in a lazy loaded package that has no id is parsed when the package is loaded. One that can't be parsed
 * is left out, and the rest of the package is loaded; anything else that goes wrong ends the loading
 */
class SimpleWorkerContextPackageNoIdTests {

  private static final String PACKAGE_JSON = "{\"name\":\"test.noid\",\"version\":\"0.0.1\",\"fhirVersions\":[\"5.0.0\"],\"lazy-load\":true,\"dependencies\":{}}";

  @TempDir
  Path tempDir;

  private static String valueSet(String id, String name, String extra) {
    return "{\"resourceType\":\"ValueSet\"," + (id == null ? "" : "\"id\":\"" + id + "\",") + "\"url\":\"http://example.org/ValueSet/" + name + "\",\"status\":\"active\"" + extra + "}";
  }

  private File packageFolder(boolean withUnparseable) throws IOException {
    File pkg = ManagedFileAccess.file(Utilities.path(tempDir.toString(), "test.noid#0.0.1", "package"));
    FileUtilities.createDirectory(pkg.getAbsolutePath());
    write(pkg, "package.json", PACKAGE_JSON);
    write(pkg, "ValueSet-a.json", valueSet("a", "a", ""));
    if (withUnparseable) {
      // JSON, so it's indexed, but not a ValueSet that can be parsed
      write(pkg, "ValueSet-b-bad.json", valueSet(null, "bad", ",\"date\":{\"not\":\"a date\"}"));
    }
    write(pkg, "ValueSet-c-noid.json", valueSet(null, "noid", ""));
    new NpmPackageIndexBuilder().execute(pkg.getAbsolutePath());
    return pkg;
  }

  private static void write(File folder, String name, String content) throws IOException {
    FileUtilities.stringToFile(content, Utilities.path(folder.getAbsolutePath(), name));
  }

  private static NpmPackage load(File pkg) throws IOException {
    NpmPackage npm = NpmPackage.fromFolder(pkg.getParentFile().getAbsolutePath());
    assertTrue(npm.canLazyLoad());
    return npm;
  }

  @Test
  void aResourceWithNoIdThatCannotBeParsedIsLeftOutAndTheRestIsLoaded() throws IOException {
    SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    context.loadFromPackage(load(packageFolder(true)), null);

    assertNotNull(context.fetchResource(ValueSet.class, "http://example.org/ValueSet/a"));
    assertNotNull(context.fetchResource(ValueSet.class, "http://example.org/ValueSet/noid"));
    assertNull(context.fetchResource(ValueSet.class, "http://example.org/ValueSet/bad"));
  }

  @Test
  void aResourceWithNoIdThatCannotBeReadEndsTheLoading() throws IOException {
    File pkg = packageFolder(false);
    NpmPackage npm = load(pkg);
    File unreadable = ManagedFileAccess.file(Utilities.path(pkg.getAbsolutePath(), "ValueSet-c-noid.json"));
    assumeTrue(unreadable.setReadable(false) && !unreadable.canRead(), "this file system (or user) can't make a file unreadable");
    try {
      SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
      assertThrows(IOException.class, () -> context.loadFromPackage(npm, null));
    } finally {
      unreadable.setReadable(true);
    }
  }
}
