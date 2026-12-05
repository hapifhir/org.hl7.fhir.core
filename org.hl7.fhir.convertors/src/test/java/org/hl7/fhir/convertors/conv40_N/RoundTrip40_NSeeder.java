package org.hl7.fhir.convertors.conv40_N;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Populates the resource folders used by {@link RoundTrip40_NTest} from the examples of the two
 * specifications. Not a test - run it by hand when the examples change:
 * <pre>
 *   RoundTrip40_NSeeder r4 ~/.fhir/packages/hl7.fhir.r4.examples#4.0.1/package
 *   RoundTrip40_NSeeder r6 [r6 publish folder]/examples-json.zip
 * </pre>
 * (the source can be a folder or a zip of json files). An optional third parameter is the
 * roundtrip40_N folder; the default is conversion/roundtrip40_N in the local fhir-test-cases checkout.
 * <p>
 * Each example is parsed and re-composed (so resource/ is in the same format as converted/ and returned/,
 * and folder diffs only show real differences), and written to [version]/resource. Examples are left out
 * if they can't be parsed, if the convertors say they don't handle them (including Bundles with entries
 * they don't handle), or if they're too big or are the specification's own definitions (non-example
 * StructureDefinitions, SearchParameters, CodeSystems and ValueSets) - there's thousands of those, and
 * the test resources would be several hundred MB.
 * <p>
 * Existing files are overwritten; files are never deleted, so to drop a case, delete its files by hand.
 * <p>
 * It also makes the elements- cases, from the synthetic and choice cases already there:
 * <pre>
 *   RoundTrip40_NSeeder elements [roundtrip40_N folder]
 * </pre>
 * Each is a copy of a case with an id and an extension on every primitive element ({@link #ELEMENT_SOURCES} says
 * which cases). The synthetic and choice cases only have values, so they can't show a convertor that moves a
 * primitive's value without its id and extensions (when it folds elements together, splits one up, or wraps a
 * primitive in a datatype); these do. Run it again when the synthetic or choice cases change.
 */
public class RoundTrip40_NSeeder {

  private static final Logger log = LoggerFactory.getLogger(RoundTrip40_NSeeder.class);

  private static final long MAX_SIZE = 1_000_000;
  private static final Set<String> DEFINITION_TYPES = Set.of("StructureDefinition", "SearchParameter", "CodeSystem", "ValueSet");

  /**
   * The cases the elements- cases are made from: the first synthetic case of each type (the others mostly vary
   * the values, which doesn't matter here) and all the choice cases (the primitive types of the choice elements)
   */
  static boolean isElementSource(String name) {
    return (name.startsWith("synthetic-") && name.endsWith("-0.json")) || name.startsWith("choice-");
  }

  static final String ELEMENT_SOURCES = "synthetic-*-0.json and choice-*.json";
  static final String ELEMENT_EXTENSION_URL = "http://example.org/fhir/StructureDefinition/roundtrip-element";

  private int added;
  private final TreeMap<String, String> skipped = new TreeMap<>();

  public static void main(String[] args) throws IOException {
    if (args.length >= 1 && args[0].equals("elements")) {
      Path root = args.length > 1 ? Paths.get(args[1]) : RoundTrip40_NTest.root();
      new RoundTrip40_NSeeder().elements(true, root.resolve("r4").resolve("resource"));
      new RoundTrip40_NSeeder().elements(false, root.resolve("r6").resolve("resource"));
      return;
    }
    if (args.length < 2 || !(args[0].equals("r4") || args[0].equals("r6"))) {
      log.info("Usage: RoundTrip40_NSeeder r4|r6 [source folder or zip] [roundtrip40_N folder]");
      log.info("   or: RoundTrip40_NSeeder elements [roundtrip40_N folder]");
      return;
    }
    Path target = (args.length > 2 ? Paths.get(args[2]) : RoundTrip40_NTest.root()).resolve(args[0]).resolve("resource");
    Files.createDirectories(target);
    new RoundTrip40_NSeeder().seed(args[0].equals("r4"), Paths.get(args[1]), target);
  }

  private void seed(boolean r4, Path source, Path target) throws IOException {
    if (Files.isDirectory(source)) {
      try (Stream<Path> files = Files.list(source)) {
        for (Path f : (Iterable<Path>) files.sorted()::iterator) {
          String name = f.getFileName().toString();
          if (name.endsWith(".json") && !name.startsWith(".")) {
            process(r4, name, Files.size(f), Files.readAllBytes(f), target);
          }
        }
      }
    } else {
      try (ZipFile zip = new ZipFile(source.toFile())) {
        TreeMap<String, ZipEntry> entries = new TreeMap<>();
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
          ZipEntry ze = e.nextElement();
          if (!ze.isDirectory() && ze.getName().endsWith(".json") && !ze.getName().contains("/")) {
            entries.put(ze.getName(), ze);
          }
        }
        for (ZipEntry ze : entries.values()) {
          try (InputStream in = zip.getInputStream(ze)) {
            process(r4, ze.getName(), ze.getSize(), in.readAllBytes(), target);
          }
        }
      }
    }
    log.info("Added {}, skipped {}", added, skipped.size());
    skipped.forEach((n, r) -> log.info("  {}: {}", n, r));
  }

  private void process(boolean r4, String name, long size, byte[] content, Path target) {
    if (size > MAX_SIZE) {
      skipped.put(name, "too big");
      return;
    }
    try {
      String type;
      String json;
      if (r4) {
        org.hl7.fhir.r4.model.Resource res = RoundTrip40_NTest.r4Parser().parse(content);
        type = res.fhirType();
        if (isDefinition(type, name)) {
          return;
        }
        json = RoundTrip40_NTest.r4Parser().composeString(res);
        if (!convertible(() -> VersionConvertorFactory_40_N.convertResource(res), name)) {
          return;
        }
      } else {
        org.hl7.fhir.model.core.Resource res = RoundTrip40_NTest.r6Parser().parse(content);
        type = res.fhirType();
        if (isDefinition(type, name)) {
          return;
        }
        json = RoundTrip40_NTest.r6Parser().composeString(res);
        if (!convertible(() -> VersionConvertorFactory_40_N.convertResource(res), name)) {
          return;
        }
      }
      Files.write(target.resolve(name), json.getBytes(StandardCharsets.UTF_8));
      added++;
    } catch (Exception e) {
      skipped.put(name, "can't parse: " + e.getMessage());
    }
  }

  /**
   * Write elements-[name] for each of the element sources in folder (see the class comment)
   */
  private void elements(boolean r4, Path folder) throws IOException {
    List<String> names = new ArrayList<>();
    try (Stream<Path> files = Files.list(folder)) {
      files.map(f -> f.getFileName().toString()).filter(RoundTrip40_NSeeder::isElementSource).sorted().forEach(names::add);
    }
    for (String name : names) {
      byte[] content = Files.readAllBytes(folder.resolve(name));
      String json;
      if (r4) {
        org.hl7.fhir.r4.model.Resource res = RoundTrip40_NTest.r4Parser().parse(content);
        List<org.hl7.fhir.r4.model.PrimitiveType<?>> list = new ArrayList<>();
        collectR4(res, list);
        int n = 0;
        for (org.hl7.fhir.r4.model.PrimitiveType<?> p : list) {
          n++;
          p.setId("e" + n);
          p.addExtension(ELEMENT_EXTENSION_URL, new org.hl7.fhir.r4.model.StringType("e" + n));
        }
        json = RoundTrip40_NTest.r4Parser().composeString(res);
      } else {
        org.hl7.fhir.model.core.Resource res = RoundTrip40_NTest.r6Parser().parse(content);
        List<org.hl7.fhir.model.core.PrimitiveType<?>> list = new ArrayList<>();
        collectR6(res, list);
        int n = 0;
        for (org.hl7.fhir.model.core.PrimitiveType<?> p : list) {
          n++;
          p.setId("e" + n);
          p.addExtension(ELEMENT_EXTENSION_URL, new org.hl7.fhir.model.core.StringType("e" + n));
        }
        json = RoundTrip40_NTest.r6Parser().composeString(res);
      }
      Files.write(folder.resolve("elements-" + name), json.getBytes(StandardCharsets.UTF_8));
      added++;
    }
    log.info("Wrote {} elements- cases in {}", added, folder);
  }

  // the elements that can't have an id or extensions in JSON: an element's id, an extension's url, the narrative
  private static boolean noElement(String name, boolean extension) {
    return "id".equals(name) || "div".equals(name) || (extension && "url".equals(name));
  }

  // the primitives in b, all the way down (collected first, so the extensions being added aren't walked)
  private static void collectR4(org.hl7.fhir.r4.model.Base b, List<org.hl7.fhir.r4.model.PrimitiveType<?>> list) {
    for (org.hl7.fhir.r4.model.Property p : b.children()) {
      if (noElement(p.getName(), b instanceof org.hl7.fhir.r4.model.Extension)) {
        continue;
      }
      for (org.hl7.fhir.r4.model.Base v : p.getValues()) {
        if (v instanceof org.hl7.fhir.r4.model.XhtmlType) {
          continue;
        }
        if (v instanceof org.hl7.fhir.r4.model.PrimitiveType) {
          list.add((org.hl7.fhir.r4.model.PrimitiveType<?>) v);
        } else {
          collectR4(v, list);
        }
      }
    }
  }

  private static void collectR6(org.hl7.fhir.model.Base b, List<org.hl7.fhir.model.core.PrimitiveType<?>> list) {
    for (org.hl7.fhir.model.Property p : b.getChildren()) {
      if (noElement(p.getName(), b instanceof org.hl7.fhir.model.core.Extension)) {
        continue;
      }
      for (org.hl7.fhir.model.Base v : p.getValues()) {
        if (v instanceof org.hl7.fhir.model.core.XhtmlType) {
          continue;
        }
        if (v instanceof org.hl7.fhir.model.core.PrimitiveType) {
          list.add((org.hl7.fhir.model.core.PrimitiveType<?>) v);
        } else {
          collectR6(v, list);
        }
      }
    }
  }

  private boolean isDefinition(String type, String name) {
    return DEFINITION_TYPES.contains(type) && !name.toLowerCase().contains("example");
  }

  /**
   * other errors are kept: they're things the test should report
   */
  private boolean convertible(Runnable conversion, String name) {
    try {
      conversion.run();
    } catch (Throwable e) {
      // the convertors throw Errors as well as Exceptions
      if (e instanceof Exception && RoundTrip40_NTest.isUnsupported((Exception) e)) {
        skipped.put(name, "not supported: " + e.getMessage());
        return false;
      }
    }
    return true;
  }
}
