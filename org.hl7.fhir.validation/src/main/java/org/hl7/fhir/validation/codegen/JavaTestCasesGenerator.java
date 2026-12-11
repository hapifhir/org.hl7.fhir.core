package org.hl7.fhir.validation.codegen;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.List;

/**
 * Generates a JUnit test class for a generated model. The test class fetches the source
 * package(s) (same version as the code was generated from), loads all the examples from
 * them, and checks that each example round trips correctly json -> xml -> json
 */
public class JavaTestCasesGenerator extends JavaBaseGenerator {

  public JavaTestCasesGenerator(OutputStream out, Definitions definitions, Configuration configuration, String version, String genDate, String packageName) throws UnsupportedEncodingException {
    super(out, definitions, configuration, version, genDate, packageName);
  }

  public void generate(String jname, String modelPackageName, List<String> pids, List<String> resourceNames) throws IOException {
    String cn = jname+"RoundTripTests";

    write(startVMarkValue());
    write("\n");
    write("package "+packageName+";\n");
    startMark(version, genDate);
    write("import java.io.IOException;\n");
    write("import java.nio.charset.StandardCharsets;\n");
    write("import java.util.ArrayList;\n");
    write("import java.util.List;\n");
    write("import java.util.stream.Stream;\n");
    write("\n");
    write("import org.hl7.fhir.model.core.Resource;\n");
    write("import org.hl7.fhir.utilities.FileUtilities;\n");
    write("import org.hl7.fhir.utilities.Utilities;\n");
    write("import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;\n");
    write("import org.hl7.fhir.utilities.npm.NpmPackage;\n");
    if (!packageName.equals(modelPackageName)) {
      write("import "+modelPackageName+".*;\n");
    }
    write("import org.junit.jupiter.params.ParameterizedTest;\n");
    write("import org.junit.jupiter.params.provider.Arguments;\n");
    write("import org.junit.jupiter.params.provider.MethodSource;\n");
    write("\n");
    write("import static org.junit.jupiter.api.Assertions.assertEquals;\n");
    write("import static org.junit.jupiter.api.Assertions.assertTrue;\n");
    write("\n");
    write("/**\n");
    write(" * Round trip tests for the "+jname+" model: each example in the source package(s) is\n");
    write(" * parsed from json, composed to xml, parsed back from the xml, composed back to json,\n");
    write(" * and then the two json representations are compared\n");
    write(" */\n");
    write(generatedAnnotationValue()+"\n");
    write("public class "+cn+" {\n");
    write("\n");
    write("  private static final String[] PACKAGES = {");
    boolean first = true;
    for (String pid : pids) {
      write((first ? "" : ", ")+"\""+escapeJavaString(pid)+"\"");
      first = false;
    }
    write("};\n");
    write("  private static final String[] RESOURCE_TYPES = {");
    first = true;
    for (String n : resourceNames) {
      write((first ? "" : ", ")+"\""+escapeJavaString(n)+"\"");
      first = false;
    }
    write("};\n");
    write("\n");
    write("  public static Stream<Arguments> data() throws IOException {\n");
    write("    List<Arguments> objects = new ArrayList<>();\n");
    write("    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();\n");
    write("    for (String pid : PACKAGES) {\n");
    write("      NpmPackage npm = pcm.loadPackage(pid);\n");
    write("      for (String filename : npm.listExamples()) {\n");
    write("        if (filename.endsWith(\".json\") && filename.contains(\"-\")) {\n");
    write("          String resourceType = filename.substring(0, filename.indexOf(\"-\"));\n");
    write("          if (Utilities.existsInList(resourceType, RESOURCE_TYPES)) {\n");
    write("            objects.add(Arguments.of(pid+\"/\"+filename, pid, filename));\n");
    write("          }\n");
    write("        }\n");
    write("      }\n");
    write("    }\n");
    write("    return objects.stream();\n");
    write("  }\n");
    write("\n");
    write("  @ParameterizedTest(name = \"{0}\")\n");
    write("  @MethodSource(\"data\")\n");
    write("  public void testRoundTrip(String name, String pid, String filename) throws IOException {\n");
    write("    NpmPackage npm = new FilesystemPackageCacheManager.Builder().build().loadPackage(pid);\n");
    write("    byte[] sourceJson = FileUtilities.streamToBytes(npm.loadExample(filename));\n");
    write("\n");
    write("    // what the example says, as parsed from the package\n");
    write("    Resource expected = new "+jname+"JsonParser(true, true).parse(sourceJson);\n");
    write("    String expectedJson = new "+jname+"JsonParser(true, true).composeString(expected);\n");
    write("\n");
    write("    // the same content after a trip out to xml and back\n");
    write("    String intermediateXml = new "+jname+"XmlParser(true).composeString(expected);\n");
    write("    Resource actual = new "+jname+"XmlParser(true).parse(intermediateXml.getBytes(StandardCharsets.UTF_8));\n");
    write("    String actualJson = new "+jname+"JsonParser(true, true).composeString(actual);\n");
    write("\n");
    write("    assertTrue(expected.equalsDeep(actual), name+\": resources differ after round trip json -> xml -> json\"\n");
    write("        +\"\\r\\nexpected:\\r\\n\"+expectedJson+\"\\r\\nactual:\\r\\n\"+actualJson+\"\\r\\nintermediate xml:\\r\\n\"+intermediateXml);\n");
    write("    assertEquals(expectedJson, actualJson, name+\": json differs after round trip json -> xml -> json\");\n");
    write("  }\n");
    write("\n");
    write("}");
    flush();
    close();
  }

}
