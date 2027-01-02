package org.hl7.fhir.validation;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.ImplementationGuide;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
public class IgLoaderTests {

  final static String DUMMY_PATH = Paths.get("src","test","resources", "igLoad", "my-dummy-ig.json").toAbsolutePath().toString();
  final static String DUMMY_FOO_PATH = Paths.get("src","test","resources", "igLoad", "my-dummy-ig[foo].json").toAbsolutePath().toString();

  @Mock
  FilesystemPackageCacheManager filesystemPackageCacheManager;

  @Mock
  SimpleWorkerContext simpleWorkerContext;

  @Mock
  org.hl7.fhir.utilities.TimeTracker timeTracker;

  private static Stream<Arguments> getTestIgLoadParams() {
      return Stream.of(
              Arguments.of(DUMMY_PATH, DUMMY_PATH, "4.0.1"),
              Arguments.of("[3.0.2]" + DUMMY_PATH, DUMMY_PATH, "3.0.2"),
              Arguments.of("[" + DUMMY_PATH, "[" + DUMMY_PATH, "4.0.1"),
              Arguments.of(DUMMY_FOO_PATH, DUMMY_FOO_PATH, "4.0.1"),
              Arguments.of("[3.0.2]"+DUMMY_FOO_PATH, DUMMY_FOO_PATH, "3.0.2")
      );
  }

  @ParameterizedTest
  @MethodSource("getTestIgLoadParams")
  public void testIgLoad(String packageString, String expectedPackageName, String expectedFhirVersion) throws IOException {

    final byte[] dummyBytes = {};
    final String dummyKey = "dummyKey";

    final Map<String, ByteProvider> dummyMap = new HashMap<>();
    dummyMap.put(dummyKey, ByteProvider.forBytes(dummyBytes));


      IgLoader igLoader = Mockito.spy(new IgLoader(
      filesystemPackageCacheManager,
      simpleWorkerContext,
      "4.0.1"
    ));

    doReturn(dummyMap).when(igLoader).loadIgSource(expectedPackageName, false, true);
    doReturn(timeTracker).when(simpleWorkerContext).clock();

    List<ImplementationGuide> igs = Collections.emptyList();
    igLoader.loadIg( igs,
      Collections.emptyMap(),
      packageString,
   false);

    Mockito.verify(igLoader, times(1)).loadResourceByVersion(expectedFhirVersion, dummyBytes, dummyKey);
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({ "R4,4.0.1", "4.0,4.0", "4.0.1,4.0.1", "R4B,4.3.0", "4.3,4.3", "4.3.0,4.3.0", "4.1,4.1", "4.1.0,4.1.0", "R5,5.0.0" })
  public void testStatedVersionIsAccepted(String stated, String expected) {
    IgLoader.SourceWithFHIRVersion src = new IgLoader.SourceWithFHIRVersion("[" + stated + "]" + DUMMY_PATH);
    assertEquals(expected, src.getFhirVersion());
    assertEquals(DUMMY_PATH, src.getSource());
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = { "0.1.2", "4.2", "4.4", "7.0" })
  public void testStatedVersionIsRefused(String stated) {
    assertThrows(FHIRException.class, () -> new IgLoader.SourceWithFHIRVersion("[" + stated + "]" + DUMMY_PATH));
  }

  @Test
  public void testFailIfInvalidFHIRVersion() throws IOException {
    IgLoader igLoader = Mockito.spy(new IgLoader(
      filesystemPackageCacheManager,
      simpleWorkerContext,
      "4.0.1"
    ));
    Exception exception = assertThrows(FHIRException.class, () -> {

      List<ImplementationGuide> igs = Collections.emptyList();
      igLoader.loadIg(igs,
        Collections.emptyMap(),
        "[0.1.2]" + DUMMY_PATH,
        false);
    });

    assertLinesMatch(Arrays.asList(".*Unsupported FHIR Version.*"), Arrays.asList(exception.getMessage()));
  }

  public static Stream<Arguments> zipSlipData()  {

    return Stream.of(
      Arguments.of("/zip-slip/zip-slip.zip", "Entry with an illegal path: ../evil.txt"),
      Arguments.of("/zip-slip/zip-slip-2.zip", "Entry with an illegal path: child/../../evil.txt"),
      Arguments.of("/zip-slip/zip-slip-peer.zip", "Entry with an illegal path: ../childpeer/evil.txt"),
      Arguments.of("/zip-slip/zip-slip-win.zip", "Entry with an illegal path: ../evil.txt")
    );
  }

  @ParameterizedTest(name = "{index}: file {0}")
  @MethodSource("zipSlipData")
  public void testReadZipSlip(String classPath, String expectedMessage) {
    RuntimeException thrown = Assertions.assertThrows(RuntimeException.class, () -> {
      IgLoader igLoader = Mockito.spy(new IgLoader(
        filesystemPackageCacheManager,
        simpleWorkerContext,
        "4.0.1"
      ));
      igLoader.readZip(IgLoaderTests.class.getResourceAsStream((classPath)));
    });
    assertNotNull(thrown);
    Assertions.assertEquals(expectedMessage, thrown.getMessage());
  }

  @Test
  public void testReadZip() throws IOException {
    IgLoader igLoader = Mockito.spy(new IgLoader(
      filesystemPackageCacheManager,
      simpleWorkerContext,
      "4.0.1"
    ));
    Map<String, ByteProvider> map = igLoader.readZip(IgLoaderTests.class.getResourceAsStream("/zip-slip/zip-normal.zip"));
    final String testPath = "zip-normal/depth1/test.txt";
    assertTrue(map.containsKey(testPath));
    String testFileContent = new String(map.get(testPath).getBytes(), StandardCharsets.UTF_8);
    Assertions.assertEquals("dummy file content", testFileContent);
  }


  @Test
  public void testCrossVersionPrecedence() throws IOException {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().withTestingCacheFolder().build();
    SimpleWorkerContext simpleWorkerContext = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).withAllowLoadingDuplicates(true).fromPackage(pcm.loadPackage("hl7.fhir.r4.core"));
    simpleWorkerContext.setPackageManager(pcm);
    simpleWorkerContext.setLoaderFactory(new IgLoader(simpleWorkerContext.packageManager(), simpleWorkerContext, simpleWorkerContext.getFHIRVersion(), true));

    ValueSet es = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, null);
    ValueSet es4 = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, "4.0.1");
    ValueSet es5 = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, "5.0.0");
    assertNotNull(es);
    assertEquals("4.0.1", es.getVersion());
    assertNotNull(es4);
    assertNull(es5);

    simpleWorkerContext.loadPackage("hl7.fhir.r5.core");
    es = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, null);
    es4 = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, "4.0.1");
    es5 = simpleWorkerContext.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/encounter-status", VersionResolutionRules.LATEST, "5.0.0");
    assertNotNull(es);
    assertEquals("4.0.1", es.getVersion());
    assertNotNull(es4);
    assertNotNull(es5);

  }

  @Test
  public void testDependenciesOfAFolderPackageAreLoadedAsPackages(@TempDir Path folder) throws IOException {
    Files.write(folder.resolve("package.tgz"), buildPackage("test.top", "3.0.0", "test.ext#2.0.0", "test.mid#1.0.0"));
    for (byte[] dependency : Arrays.asList(
      buildPackage("test.ext", "1.0.0"),
      buildPackage("test.ext", "2.0.0"),
      buildPackage("test.mid", "1.0.0", "test.ext#1.0.0"))) {
      NpmPackage npm = NpmPackage.fromPackage(new ByteArrayInputStream(dependency));
      doReturn(npm).when(filesystemPackageCacheManager).loadPackage(npm.name(), npm.version());
      doReturn(npm.version()).when(filesystemPackageCacheManager).getLatestVersion(npm.name(), npm.version());
    }
    doReturn(timeTracker).when(simpleWorkerContext).clock();

    IgLoader igLoader = new IgLoader(filesystemPackageCacheManager, simpleWorkerContext, "4.0.1");
    igLoader.loadIg(null, new HashMap<>(), folder.toString(), false);

    ArgumentCaptor<NpmPackage> packages = ArgumentCaptor.forClass(NpmPackage.class);
    Mockito.verify(simpleWorkerContext, times(3)).loadFromPackage(packages.capture(), Mockito.any());
    assertEquals(Arrays.asList("test.ext#2.0.0", "test.ext#1.0.0", "test.mid#1.0.0").stream().sorted().toList(),
      packages.getAllValues().stream().map(npm -> npm.name() + "#" + npm.version()).sorted().toList());
  }

  private static byte[] buildPackage(String name, String version, String... dependencies) throws IOException {
    JsonObject dependencyList = new JsonObject();
    for (String dependency : dependencies) {
      dependencyList.add(dependency.substring(0, dependency.indexOf('#')), dependency.substring(dependency.indexOf('#') + 1));
    }
    JsonObject manifest = new JsonObject();
    manifest.add("name", name);
    manifest.add("version", version);
    manifest.add("fhirVersions", new JsonArray().add("4.0.1"));
    manifest.add("dependencies", dependencyList);
    NpmPackage npm = NpmPackage.empty();
    npm.setNpm(manifest);
    String structureDefinition = "{\"resourceType\":\"StructureDefinition\",\"id\":\"x\",\"url\":\"http://example.org/" + name + "\",\"version\":\"" + version + "\"}";
    npm.addFile("package", "StructureDefinition-x.json", structureDefinition.getBytes(StandardCharsets.UTF_8), "StructureDefinition");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    npm.save(out);
    return out.toByteArray();
  }
}
