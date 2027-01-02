package org.hl7.fhir.standalone.server;

import org.hl7.fhir.convertors.loaders.loaderRN.NullLoaderKnowledgeProviderRN;
import org.hl7.fhir.convertors.loaders.loaderRN.R5ToRNLoader;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.NpmPackageIndexBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The contexts that a server makes, and the packages they share
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ServerContextTests {

  private static final String SD = "http://example.org/StructureDefinition/";
  private static final String PATIENT = "http://hl7.org/fhir/StructureDefinition/Patient";

  private static SimpleWorkerContext core;

  @TempDir
  Path tempDir;

  private final TestPackageCache cache = new TestPackageCache();
  private final List<ServerWorkerContext> open = new ArrayList<>();
  private ServerPackageManager manager;
  private ServerBaseContext base;

  @BeforeAll
  static void loadCore() throws Exception {
    core = TestingUtilities.getWorkerContext(new FilesystemPackageCacheManager.Builder().build().loadPackage("hl7.fhir.r5.core", "5.0.0"));
  }

  @BeforeEach
  void setUp() throws Exception {
    makeBase(Long.MAX_VALUE);
  }

  @AfterEach
  void closeContexts() {
    for (ServerWorkerContext c : open) {
      c.close();
    }
    // not base.close(): it would unload the terminology cache, and the next test's base context has the same one
  }

  private void makeBase(long maxSize) throws Exception {
    manager = new ServerPackageManager(cache, (mc, version) -> new R5ToRNLoader(mc, Utilities.stringSet("StructureDefinition", "ValueSet"), new NullLoaderKnowledgeProviderRN()), maxSize);
    base = new ServerBaseContext(new SimpleWorkerContext(core), manager);
  }

  private ServerWorkerContext make(String... ids) throws Exception {
    ServerWorkerContext res = base.createWorkerContext(List.of(ids));
    synchronized (open) {
      open.add(res);
    }
    return res;
  }

  /** A package cache with the packages that the tests write. Like the real one, each load makes a new NpmPackage */
  private static class TestPackageCache implements IPackageCacheManager {
    private final Map<String, String> folders = new HashMap<>();
    private final Map<String, AtomicInteger> loads = new ConcurrentHashMap<>();
    private volatile boolean failing;

    private int loads(String id) {
      return loads.getOrDefault(id, new AtomicInteger()).get();
    }

    @Override
    public NpmPackage loadPackage(String idAndVer) throws IOException {
      loads.computeIfAbsent(idAndVer, k -> new AtomicInteger()).incrementAndGet();
      if (failing) {
        throw new IOException("The package server isn't there");
      }
      String folder = folders.get(idAndVer);
      return folder == null ? null : NpmPackage.fromFolder(folder);
    }

    @Override
    public NpmPackage loadPackage(String id, String version) throws IOException {
      return loadPackage(version == null ? id : id + "#" + version);
    }

    @Override
    public String getPackageId(String canonicalUrl) {
      throw new UnsupportedOperationException();
    }

    @Override
    public NpmPackage addPackageToCache(String id, String version, InputStream stream, String sourceDesc) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getPackageUrl(String packageId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getLatestVersion(String statedId, boolean milestonesOnly) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getLatestVersion(String statedId, String versionFilter) {
      throw new UnsupportedOperationException();
    }

    @Override
    public NpmPackage loadPackageFromCacheOnly(String id) {
      throw new UnsupportedOperationException();
    }

    @Override
    public NpmPackage loadPackageFromCacheOnly(String statedId, String version) {
      throw new UnsupportedOperationException();
    }
  }

  // ---- writing packages ------------------------------------------------------------------------------------------

  /** a profile with no snapshot, which says something about the element that can be found in the snapshot */
  private static String profile(String id, String baseUrl, String element, String shortText) {
    return "{\"resourceType\":\"StructureDefinition\",\"id\":\"" + id + "\",\"url\":\"" + SD + id + "\",\"version\":\"1.0.0\",\"name\":\"T" + id + "\",\"status\":\"active\","
      + "\"fhirVersion\":\"5.0.0\",\"kind\":\"resource\",\"abstract\":false,\"type\":\"Patient\",\"baseDefinition\":\"" + baseUrl + "\",\"derivation\":\"constraint\","
      + "\"differential\":{\"element\":[{\"id\":\"Patient." + element + "\",\"path\":\"Patient." + element + "\",\"short\":\"" + shortText + "\"}]}}";
  }

  /** @param files name, content, name, content... A name that starts with other/ goes in that folder */
  private void write(String id, String version, List<String> dependencies, String... files) throws IOException {
    String root = Utilities.path(tempDir.toString(), id + "#" + version);
    String folder = Utilities.path(root, "package");
    FileUtilities.createDirectory(folder);
    StringBuilder deps = new StringBuilder("\"hl7.fhir.r5.core\":\"5.0.0\"");
    for (String d : dependencies) {
      deps.append(",\"").append(d.substring(0, d.indexOf('#'))).append("\":\"").append(d.substring(d.indexOf('#') + 1)).append("\"");
    }
    FileUtilities.stringToFile("{\"name\":\"" + id + "\",\"version\":\"" + version + "\",\"canonical\":\"http://example.org\",\"fhirVersions\":[\"5.0.0\"],\"lazy-load\":true,\"dependencies\":{" + deps + "}}",
      Utilities.path(folder, "package.json"));
    for (int i = 0; i < files.length; i += 2) {
      if (files[i].startsWith("other/")) {
        FileUtilities.createDirectory(Utilities.path(root, "other"));
        FileUtilities.stringToFile(files[i + 1], Utilities.path(root, "other", files[i].substring(6)));
      } else {
        FileUtilities.stringToFile(files[i + 1], Utilities.path(folder, files[i]));
      }
    }
    new NpmPackageIndexBuilder().execute(folder);
    cache.folders.put(id + "#" + version, root);
  }

  private static String shortFor(StructureDefinition sd, String path) {
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (path.equals(ed.getPath())) {
        return ed.getShort();
      }
    }
    return null;
  }

  private static StructureDefinition sd(ServerContext context, String id) {
    return context.fetchResource(StructureDefinition.class, SD + id);
  }

  // ---- what is made ----------------------------------------------------------------------------------------------

  @Test
  void aContextHasItsPackagesAndWhatTheyDependOnWithSnapshots() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));
    write("test.b", "1.0.0", List.of("test.a#1.0.0"), "b.json", profile("b", SD + "a", "birthDate", "from b"), "other/b.txt", "content of b");

    ServerWorkerContext context = make("test.b#1.0.0");
    assertTrue(context.isSealed());
    assertEquals(base.getFHIRVersion(), context.getFHIRVersion());
    StructureDefinition b = sd(context, "b");
    assertTrue(b.isFrozen());
    assertEquals("from a", shortFor(b, "Patient.gender"));
    assertEquals("from b", shortFor(b, "Patient.birthDate"));
    assertNotNull(context.fetchResource(StructureDefinition.class, PATIENT));

    assertTrue(context.hasPackage("test.a", "1.0.0"));
    assertTrue(context.hasPackage("test.a", null));
    assertFalse(context.hasPackage("test.a", "2.0.0"));
    assertTrue(context.hasPackage("hl7.fhir.r5.core", "5.0.0"));
    assertSame(b.getSourcePackage(), context.getPackage("test.b", "1.0.0"));
    assertEquals("content of b", new String(context.getBinaryForKey("b.txt"), StandardCharsets.UTF_8));

    // none of that is in the base context, or in another context that didn't ask for it
    assertNull(sd(base, "a"));
    assertNull(sd(base, "b"));
    assertFalse(base.hasPackage("test.a", null));
    assertFalse(base.hasBinaryKey("b.txt"));
    assertNull(sd(make(), "a"));
  }

  @Test
  void contextsShareTheResourcesOfAPackage() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"),
      "vs.json", "{\"resourceType\":\"ValueSet\",\"id\":\"vs\",\"url\":\"http://example.org/ValueSet/vs\",\"status\":\"active\"}");
    ServerWorkerContext c1 = make("test.a#1.0.0");
    ServerWorkerContext c2 = make("test.a#1.0.0");
    assertSame(sd(c1, "a"), sd(c2, "a"));
    ValueSet vs = c1.fetchResource(ValueSet.class, "http://example.org/ValueSet/vs"); // loaded now, after both were made
    assertTrue(vs.isFrozen());
    assertSame(vs, c2.fetchResource(ValueSet.class, "http://example.org/ValueSet/vs"));
    assertEquals(1, cache.loads("test.a#1.0.0"));

    // what is added to one context stays there
    ValueSet own = new ValueSet();
    own.setId("own");
    own.setUrl("http://example.org/ValueSet/own");
    c1.cacheResource(own);
    assertNotNull(c1.fetchResource(ValueSet.class, "http://example.org/ValueSet/own"));
    assertNull(c2.fetchResource(ValueSet.class, "http://example.org/ValueSet/own"));
    assertNull(base.fetchResource(ValueSet.class, "http://example.org/ValueSet/own"));
  }

  @Test
  void aResourceThatCannotBeLoadedLazilyIsSharedToo() throws Exception {
    // no id, so it's parsed when the package is loaded
    write("test.a", "1.0.0", List.of(), "vs.json", "{\"resourceType\":\"ValueSet\",\"url\":\"http://example.org/ValueSet/noid\",\"version\":\"1.0.0\",\"status\":\"active\",\"identifier\":[{\"system\":\"urn:ietf:rfc:3986\",\"value\":\"urn:oid:1.2.840.99999.8.1\"}]}");
    ServerWorkerContext c1 = make("test.a#1.0.0");
    ServerWorkerContext c2 = make("test.a#1.0.0");
    ValueSet vs = c1.fetchResource(ValueSet.class, "http://example.org/ValueSet/noid");
    assertNotNull(vs);
    assertTrue(vs.isFrozen());
    assertEquals("test.a#1.0.0", vs.getSourcePackage().getVID());
    assertSame(vs, c2.fetchResource(ValueSet.class, "http://example.org/ValueSet/noid"));
    for (ServerWorkerContext c : List.of(c1, c2)) {
      assertEquals(1, c.oidServices().urlsForOid("1.2.840.99999.8.1", "ValueSet").getDefinitions().size());
    }
  }

  @Test
  void aSnapshotComesFromWhatThePackageDependsOnWhateverElseWasAskedFor() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a 1"));
    write("test.a", "2.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a 2").replace("\"version\":\"1.0.0\"", "\"version\":\"2.0.0\""));
    write("test.b", "1.0.0", List.of("test.a#1.0.0"), "b.json", profile("b", SD + "a", "birthDate", "from b"));
    ServerWorkerContext context = make("test.a#2.0.0", "test.b#1.0.0");
    assertEquals("from a 1", shortFor(sd(context, "b"), "Patient.gender"));
    assertEquals("from a 2", shortFor(sd(context, "a"), "Patient.gender"));
  }

  @Test
  void packagesThatDependOnEachOtherAreGotReadyTogether() throws Exception {
    write("test.c", "1.0.0", List.of(), "c.json", profile("c", PATIENT, "gender", "from c"));
    write("test.a", "1.0.0", List.of("test.b#1.0.0", "test.c#1.0.0"), "a.json", profile("a", SD + "c", "birthDate", "from a"));
    write("test.b", "1.0.0", List.of("test.a#1.0.0"), "b.json", profile("b", SD + "a", "active", "from b"));
    for (String start : List.of("test.a#1.0.0", "test.b#1.0.0")) {
      makeBase(Long.MAX_VALUE);
      StructureDefinition b = sd(make(start), "b");
      assertEquals("from a", shortFor(b, "Patient.birthDate"));
      assertEquals("from c", shortFor(b, "Patient.gender"));
      assertEquals("from b", shortFor(b, "Patient.active"));
    }
  }

  @Test
  void whatCannotBeUsedIsRefused() throws Exception {
    write("test.b", "1.0.0", List.of("test.missing#1.0.0"), "b.json", profile("b", PATIENT, "birthDate", "from b"));
    assertThrows(FHIRException.class, () -> make("test.b#1.0.0"));
    assertThrows(FHIRException.class, () -> make("hl7.fhir.r4.core#4.0.1"));
    // the package cache would read these from wherever they say
    assertThrows(FHIRException.class, () -> make("test.b#file:" + tempDir));
    assertThrows(FHIRException.class, () -> make("../test.b#1.0.0"));
    assertEquals(0, base.getOpenContextCount());
    assertTrue(manager.getLoadedPackages(base).isEmpty());
    // the base context has it already
    assertEquals(base.getLoadedPackages(), make("hl7.fhir.r5.core#5.0.0").getLoadedPackages());
  }

  @Test
  void theExamplesOfTheSpecificationAreNotLoaded() throws Exception {
    write("test.a", "1.0.0", List.of("hl7.fhir.r5.examples#5.0.0"), "a.json", profile("a", PATIENT, "gender", "from a"));
    ServerWorkerContext context = make("test.a#1.0.0");
    assertNotNull(sd(context, "a"));
    assertFalse(context.hasPackage("hl7.fhir.r5.examples", null));
    assertEquals(0, cache.loads("hl7.fhir.r5.examples#5.0.0"));
  }

  @Test
  void aFailureIsNotRemembered() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));
    cache.failing = true;
    assertThrows(IOException.class, () -> make("test.a#1.0.0"));
    cache.failing = false;
    assertNotNull(sd(make("test.a#1.0.0"), "a"));
  }

  // ---- unloading ------------------------------------------------------------------------------------------------

  @Test
  void packagesAreUnloadedWhenThereIsTooMuchAndNothingUsesThem() throws Exception {
    for (String s : List.of("a", "b", "c", "p")) {
      write("test." + s, "1.0.0", List.of(), s + ".json", profile(s, PATIENT, "gender", "from " + s));
    }
    make("test.a#1.0.0").close();
    long one = manager.getOnDemandSize();
    assertTrue(one > 0);

    makeBase(one * 2 + one / 2); // room for two, since they are all the same size
    manager.preload(base, List.of("test.p#1.0.0"));
    assertEquals(0, manager.getOnDemandSize());
    ServerWorkerContext a = make("test.a#1.0.0");
    ServerWorkerContext b = make("test.b#1.0.0");
    ServerWorkerContext c = make("test.c#1.0.0");
    // too much, but it's all in use
    assertEquals(Set.of("test.a#1.0.0", "test.b#1.0.0", "test.c#1.0.0", "test.p#1.0.0"), manager.getLoadedPackages(base));
    b.close();
    assertEquals(Set.of("test.a#1.0.0", "test.c#1.0.0", "test.p#1.0.0"), manager.getLoadedPackages(base));
    c.close();
    a.close();
    a.close(); // nothing happens
    assertEquals(Set.of("test.a#1.0.0", "test.c#1.0.0", "test.p#1.0.0"), manager.getLoadedPackages(base));
    // c has been unused the longest
    int loads = cache.loads("test.b#1.0.0");
    assertNotNull(sd(make("test.b#1.0.0"), "b"));
    assertEquals(loads + 1, cache.loads("test.b#1.0.0"));
    assertEquals(Set.of("test.a#1.0.0", "test.b#1.0.0", "test.p#1.0.0"), manager.getLoadedPackages(base));
  }

  /** @return what a context asks of a terminology server: name=value */
  private static Set<String> expansion(ServerWorkerContext context) {
    Set<String> res = new java.util.TreeSet<>();
    for (Parameters.ParametersParameterComponent p : context.getExpansionParameters().getParameterList()) {
      res.add(p.getName() + "=" + p.getValue().primitiveValue());
    }
    return res;
  }

  private static Parameters parameters(String... values) {
    Parameters res = new Parameters();
    for (int i = 0; i < values.length; i += 2) {
      res.addParameter(values[i], values[i + 1]);
    }
    return res;
  }

  private ServerWorkerContext copy(ServerWorkerContext context, Locale locale, Parameters parameters) throws Exception {
    ServerWorkerContext res = context.copyWithSettings(new ServerContextSettings(locale, parameters));
    open.add(res);
    return res;
  }

  @Test
  void aContextCanHaveItsOwnLanguageAndExpansionParameters() throws Exception {
    SimpleWorkerContext source = new SimpleWorkerContext(core);
    source.setExpansionParameters(parameters("base", "1"));
    source.setLocale(Locale.forLanguageTag("es"));
    base = new ServerBaseContext(source, manager);
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));

    ServerWorkerContext plain = make("test.a#1.0.0");
    Set<String> spanish = Set.of("base=1", "defaultDisplayLanguage=es");
    assertEquals(spanish, expansion(plain));
    ServerWorkerContext german = copy(plain, Locale.GERMAN, null);
    assertEquals(Set.of("base=1", "defaultDisplayLanguage=de"), expansion(german));
    // what a copy is made from doesn't show in the copy
    ServerWorkerContext own = copy(german, null, parameters("own", "2"));
    assertEquals(Set.of("own=2", "defaultDisplayLanguage=es"), expansion(own));
    ServerWorkerContext both = copy(own, Locale.GERMAN, parameters("displayLanguage", "nl"));
    assertEquals(Set.of("displayLanguage=nl"), expansion(both));
    assertEquals(spanish, expansion(copy(both, null, null)));
    assertEquals(spanish, expansion(plain));

    assertEquals(List.of("es", "de", "es", "de"), List.of(plain, german, own, both).stream().map(c -> c.getLocale().toLanguageTag()).toList());
    assertNotEquals(plain.formatMessage("Terminology_TX_System_Unknown", "x"), german.formatMessage("Terminology_TX_System_Unknown", "x"));
    assertSame(sd(plain, "a"), sd(both, "a"));
    assertTrue(both.isSealed());
    assertEquals(plain.getLoadedPackages(), both.getLoadedPackages());

    // and made from nothing, it's the same
    ServerWorkerContext direct = base.createWorkerContext(List.of("test.a#1.0.0"), new ServerContextSettings(Locale.GERMAN, parameters("own", "2")));
    open.add(direct);
    assertEquals(Set.of("own=2", "defaultDisplayLanguage=de"), expansion(direct));
  }

  @Test
  void theSettingsOfAContextCannotBeChanged() throws Exception {
    ServerWorkerContext context = make();
    assertThrows(IllegalStateException.class, () -> context.setExpansionParameters(parameters("own", "2")));
    assertThrows(IllegalStateException.class, () -> context.setLocale(Locale.forLanguageTag("is")));
    context.setLocale(context.getLocale()); // it's that already
  }

  @Test
  void aCopyKeepsThePackagesLoaded() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));
    ServerWorkerContext context = make("test.a#1.0.0");
    ServerWorkerContext copy = copy(context, Locale.GERMAN, null);
    assertEquals(2, base.getOpenContextCount());
    context.close();
    manager.unloadUnused();
    assertEquals(Set.of("test.a#1.0.0"), manager.getLoadedPackages(base));
    assertThrows(IllegalStateException.class, () -> copy(context, Locale.FRENCH, null));
    // one that fails doesn't keep them
    assertThrows(FHIRException.class, () -> copy(copy, new Locale.Builder().build(), null));
    copy.close();
    manager.unloadUnused();
    assertTrue(manager.getLoadedPackages(base).isEmpty());
    assertEquals(0, base.getOpenContextCount());
  }

  @Test
  void packagesThatAreNotInUseCanBeUnloadedAtOnce() throws Exception {
    for (String s : List.of("a", "b", "p")) {
      write("test." + s, "1.0.0", List.of(), s + ".json", profile(s, PATIENT, "gender", "from " + s));
    }
    manager.preload(base, List.of("test.p#1.0.0"));
    make("test.a#1.0.0").close();
    make("test.b#1.0.0");
    manager.unloadUnused();
    assertEquals(Set.of("test.b#1.0.0", "test.p#1.0.0"), manager.getLoadedPackages(base));
  }

  @Test
  void aPackageIsLoadedAgainWhenWhatItDependsOnWasUnloaded() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));
    write("test.b", "1.0.0", List.of("test.a#1.0.0"), "b.json", profile("b", SD + "a", "birthDate", "from b"));
    makeBase(0); // nothing is kept that isn't in use
    make("test.b#1.0.0").close();
    assertTrue(manager.getLoadedPackages(base).isEmpty());
    ServerWorkerContext context = make("test.b#1.0.0");
    assertEquals("from a", shortFor(sd(context, "b"), "Patient.gender"));
    assertNotNull(sd(context, "a"));
  }

  @Test
  void contextsAreClosedNotUnloaded() throws Exception {
    ServerWorkerContext context = make();
    assertThrows(UnsupportedOperationException.class, context::unload);
    assertThrows(UnsupportedOperationException.class, base::unload);
    assertEquals(1, base.getOpenContextCount());
    assertThrows(IllegalStateException.class, base::close);
    context.close();
    assertTrue(context.isClosed());
    assertEquals(0, base.getOpenContextCount());
    assertFalse(context.canLoadPackages());
  }

  // ---- threads --------------------------------------------------------------------------------------------------

  @Test
  void manyThreadsMakeContextsAtOnce() throws Exception {
    write("test.a", "1.0.0", List.of(), "a.json", profile("a", PATIENT, "gender", "from a"));
    // two that are in a circle, which the threads start from different ends
    write("test.b", "1.0.0", List.of("test.a#1.0.0", "test.c#1.0.0"), "b.json", profile("b", SD + "a", "birthDate", "from b"));
    write("test.c", "1.0.0", List.of("test.a#1.0.0", "test.b#1.0.0"), "c.json", profile("c", SD + "b", "active", "from c"));
    write("test.d", "1.0.0", List.of("test.c#1.0.0"), "d.json", profile("d", SD + "c", "name", "from d"));
    String[] starts = { "test.a#1.0.0", "test.b#1.0.0", "test.c#1.0.0", "test.d#1.0.0" };
    for (long maxSize : new long[] { Long.MAX_VALUE, 0 }) { // keeping everything, and unloading all the time
      makeBase(maxSize);
      int threads = 8;
      CyclicBarrier start = new CyclicBarrier(threads);
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      try {
        List<Future<StructureDefinition>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
          int n = i;
          results.add(pool.submit(() -> {
            start.await();
            StructureDefinition last = null;
            for (int j = 0; j < 4; j++) {
              ServerWorkerContext context = base.createWorkerContext(List.of(starts[(n + j) % starts.length]));
              try {
                assertEquals("from a", shortFor(sd(context, "a"), "Patient.gender"));
                if ((n + j) % starts.length > 0) {
                  last = sd(context, "c");
                  assertTrue(last.isFrozen());
                  assertEquals("from a", shortFor(last, "Patient.gender"));
                  assertEquals("from b", shortFor(last, "Patient.birthDate"));
                }
              } finally {
                context.close();
              }
            }
            return last;
          }));
        }
        StructureDefinition first = results.get(0).get();
        for (Future<StructureDefinition> f : results) {
          StructureDefinition c = f.get();
          if (maxSize > 0) {
            assertSame(first, c, "it was only got ready once");
          }
        }
      } finally {
        pool.shutdownNow();
      }
      assertEquals(0, base.getOpenContextCount());
      assertEquals(maxSize == 0 ? 0 : 4, manager.getLoadedPackages(base).size());
    }
  }
}
