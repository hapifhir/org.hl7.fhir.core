package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;

/**
 * Writes the synthetic cases used by {@link RoundTrip50_NTest}: for each resource type the convertors support, a
 * resource with nearly every element populated (synthetic-[type]-[n].json). Variant n picks the n-th type of each
 * choice element and the n-th code of each code element (wrapping round), so between them the variants use the
 * different types and codes; repeating elements get two values near the top of the resource and one deeper down.
 * The values are made up and not meant to be meaningful, only to give every element something the convertors have
 * to carry. Not a test - run it by hand when the models change:
 * <pre>
 *   RoundTrip50_NSynthesiser r5|r6 [variants] [roundtrip50_N folder]
 * </pre>
 * The default is 4 variants, and the local fhir-test-cases checkout. Existing files are overwritten.
 */
public class RoundTrip50_NSynthesiser {

  private static final Set<String> SKIP = Set.of("id", "meta", "implicitRules", "language", "text", "contained", "extension", "modifierExtension");
  // resources that hold other resources (made up resources inside them would only repeat the other cases)
  private static final Set<String> SKIP_TYPES = Set.of("Bundle", "Parameters");
  private static final int MAX_DEPTH = 6;

  private final int variant;

  private RoundTrip50_NSynthesiser(int variant) {
    this.variant = variant;
  }

  public static void main(String[] args) throws IOException {
    if (args.length < 1 || !(args[0].equals("r5") || args[0].equals("r6"))) {
      System.out.println("Usage: RoundTrip50_NSynthesiser r5|r6 [variants] [roundtrip50_N folder]");
      return;
    }
    int variants = args.length > 1 ? Integer.parseInt(args[1]) : 4;
    Path target = (args.length > 2 ? Paths.get(args[2]) : RoundTrip50_NTest.root()).resolve(args[0]).resolve("resource");
    Files.createDirectories(target);
    int n = 0;
    for (int v = 0; v < variants; v++) {
      RoundTrip50_NSynthesiser s = new RoundTrip50_NSynthesiser(v);
      n += args[0].equals("r5") ? s.writeR5(target) : s.writeR6(target);
    }
    System.out.println(n + " synthetic cases written to " + target);
  }

  private static String primitive(String type, int k) {
    switch (type) {
      case "boolean": return "true";
      case "integer": case "positiveInt": case "unsignedInt": case "integer64": return "2";
      case "decimal": return "1.5";
      case "date": return "2020-01-02";
      case "dateTime": return "2020-01-02T10:00:00Z";
      case "instant": return "2020-01-02T10:00:00.000Z";
      case "time": return "10:00:00";
      case "base64Binary": return "AAEC";
      case "uri": case "url": case "canonical": return "http://example.org/x" + (k > 0 ? k : "");
      case "oid": return "urn:oid:1.2.3";
      case "uuid": return "urn:uuid:c757873d-ec9a-4326-a141-556f43239520";
      case "id": return "id" + (k + 1);
      case "code": return "c" + (k + 1);
      default: return "text" + (k > 0 ? k : "");
    }
  }

  // the type this variant uses for an element with these types ("" for a backbone element)
  private String pick(String typeCode) {
    if (typeCode == null || typeCode.isEmpty())
      return "";
    String[] types = typeCode.split("\\|");
    String t = types[variant % types.length].trim();
    return t.contains("(") ? t.substring(0, t.indexOf("(")) : t;
  }

  // the code this variant uses for an enumeration (the k-th value of a list is the next code)
  private static String code(Object factory, int index) throws ReflectiveOperationException {
    Class<?> e = null;
    for (Method m : factory.getClass().getMethods())
      if (m.getName().equals("fromCode") && m.getReturnType().isEnum())
        e = m.getReturnType();
    Object[] codes = e.getEnumConstants();
    Object pick = codes[index % codes.length];
    if (pick.toString().equals("NULL"))
      pick = codes[0];
    return (String) pick.getClass().getMethod("toCode").invoke(pick);
  }

  // ---- R5 ----

  // variant n of an R5 resource type, or null if the convertors don't handle the type
  static org.hl7.fhir.r5.model.Resource makeR5(String type, int variant) {
    org.hl7.fhir.r5.model.Resource r;
    try {
      r = org.hl7.fhir.r5.model.ResourceFactory.createResource(type);
      VersionConvertorFactory_50_N.convertResource(r);
    } catch (Exception e) {
      return null;
    }
    r.setId("synthetic-" + variant);
    new RoundTrip50_NSynthesiser(variant).populate(r, 0);
    return r;
  }

  static java.util.List<String> typesR5() {
    java.util.List<String> res = new java.util.ArrayList<>();
    for (org.hl7.fhir.r5.model.ResourceType rt : org.hl7.fhir.r5.model.ResourceType.values())
      if (!SKIP_TYPES.contains(rt.name()) && makeR5(rt.name(), 0) != null)
        res.add(rt.name());
    return res;
  }

  private int writeR5(Path target) throws IOException {
    org.hl7.fhir.r5.formats.JsonParser json = new org.hl7.fhir.r5.formats.JsonParser();
    json.setOutputStyle(org.hl7.fhir.r5.formats.IParser.OutputStyle.PRETTY);
    int n = 0;
    for (String type : typesR5()) {
      org.hl7.fhir.r5.model.Resource r = makeR5(type, variant);
      // parsed again, so the file is what the test's parser and composer make of it
      String text = json.composeString(json.parse(json.composeString(r)));
      Files.write(target.resolve("synthetic-" + type + "-" + variant + ".json"), text.getBytes(StandardCharsets.UTF_8));
      n++;
    }
    return n;
  }

  private void populate(org.hl7.fhir.r5.model.Base b, int depth) {
    for (org.hl7.fhir.r5.model.Property p : b.children()) {
      String name = p.getName();
      String bare = name.replace("[x]", "");
      if (SKIP.contains(bare))
        continue;
      String t = pick(p.getTypeCode());
      int count = p.getMaxCardinality() > 1 ? (depth <= 1 ? 2 : 1) : 1;
      for (int k = 0; k < count; k++) {
        try {
          if (t.isEmpty() || t.startsWith("@") || t.equals("BackboneElement") || t.equals("Element")) {
            if (depth < MAX_DEPTH)
              populate(b.makeProperty(bare.hashCode(), bare), depth + 1);
          } else if (t.equals("*")) {
            b.setProperty(name, new org.hl7.fhir.r5.model.StringType(primitive("string", k)));
          } else if (t.equals("Resource") || t.equals("xhtml") || t.equals("Narrative") || t.equals("Extension") || t.equals("Meta")) {
            break;
          } else if (Character.isLowerCase(t.charAt(0)) && !name.endsWith("[x]")) {
            org.hl7.fhir.r5.model.Base c = b.makeProperty(bare.hashCode(), bare);
            if (c instanceof org.hl7.fhir.r5.model.Enumeration)
              ((org.hl7.fhir.r5.model.Enumeration<?>) c).setValueAsString(code(((org.hl7.fhir.r5.model.Enumeration<?>) c).getEnumFactory(), variant + k));
            else if (c instanceof org.hl7.fhir.r5.model.PrimitiveType)
              ((org.hl7.fhir.r5.model.PrimitiveType<?>) c).setValueAsString(primitive(t, k));
          } else if (depth < MAX_DEPTH) {
            org.hl7.fhir.r5.model.Base v = org.hl7.fhir.r5.model.ResourceFactory.createType(t);
            if (v instanceof org.hl7.fhir.r5.model.PrimitiveType)
              ((org.hl7.fhir.r5.model.PrimitiveType<?>) v).setValueAsString(primitive(t, k));
            else
              populate(v, depth + 3);
            if (v instanceof org.hl7.fhir.r5.model.Reference)
              ((org.hl7.fhir.r5.model.Reference) v).setReference("Patient/p" + k);
            b.setProperty(name, v);
          }
        } catch (Exception | LinkageError e) {
          // an element that can't be made this way: left out
        }
      }
    }
  }

  // ---- R6 ----

  // variant n of an R6 resource type, or null if it isn't a resource type or the convertors don't handle it
  static org.hl7.fhir.model.core.Resource makeR6(String type, int variant) {
    org.hl7.fhir.model.core.Resource r;
    try {
      if (!(org.hl7.fhir.model.core.ResourceFactory.createResourceOrType(type) instanceof org.hl7.fhir.model.core.Resource))
        return null;
      r = (org.hl7.fhir.model.core.Resource) org.hl7.fhir.model.core.ResourceFactory.createResourceOrType(type);
      VersionConvertorFactory_50_N.convertResource(r);
    } catch (Exception e) {
      return null;
    }
    r.setId("synthetic-" + variant);
    new RoundTrip50_NSynthesiser(variant).populate(r, 0);
    return r;
  }

  static java.util.List<String> typesR6() {
    java.util.List<String> res = new java.util.ArrayList<>();
    for (org.hl7.fhir.model.core.Enumerations.FHIRTypes ft : org.hl7.fhir.model.core.Enumerations.FHIRTypes.values()) {
      String type = ft.toCode();
      if (type != null && Character.isUpperCase(type.charAt(0)) && !SKIP_TYPES.contains(type) && makeR6(type, 0) != null)
        res.add(type);
    }
    return res;
  }

  private int writeR6(Path target) throws IOException {
    org.hl7.fhir.model.core.formats.JsonParser json = new org.hl7.fhir.model.core.formats.JsonParser(org.hl7.fhir.model.ModelContext.fullCoreContext());
    json.setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY);
    int n = 0;
    for (String type : typesR6()) {
      org.hl7.fhir.model.core.Resource r = makeR6(type, variant);
      // parsed again, so the file is what the test's parser and composer make of it
      String text = json.composeString(json.parse(json.composeString(r)));
      Files.write(target.resolve("synthetic-" + type + "-" + variant + ".json"), text.getBytes(StandardCharsets.UTF_8));
      n++;
    }
    return n;
  }

  private void populate(org.hl7.fhir.model.Base b, int depth) {
    for (org.hl7.fhir.model.Property p : b.getChildren()) {
      String name = p.getName();
      String bare = name.replace("[x]", "");
      if (SKIP.contains(bare))
        continue;
      String t = pick(p.getTypeCode());
      int count = p.getMaxCardinality() > 1 ? (depth <= 1 ? 2 : 1) : 1;
      for (int k = 0; k < count; k++) {
        try {
          if (t.isEmpty() || t.startsWith("@") || t.equals("BackboneElement") || t.equals("Element")) {
            if (depth < MAX_DEPTH)
              populate(b.makeProperty(bare), depth + 1);
          } else if (t.equals("*")) {
            b.setProperty(name, new org.hl7.fhir.model.core.StringType(primitive("string", k)));
          } else if (t.equals("Resource") || t.equals("xhtml") || t.equals("Narrative") || t.equals("Extension") || t.equals("Meta")) {
            break;
          } else if (Character.isLowerCase(t.charAt(0)) && !name.endsWith("[x]")) {
            org.hl7.fhir.model.Base c = b.makeProperty(bare);
            if (c instanceof org.hl7.fhir.model.core.Enumeration)
              ((org.hl7.fhir.model.core.Enumeration<?>) c).setValueAsString(code(((org.hl7.fhir.model.core.Enumeration<?>) c).getEnumFactory(), variant + k));
            else if (c instanceof org.hl7.fhir.model.core.PrimitiveType)
              ((org.hl7.fhir.model.core.PrimitiveType<?>) c).setValueAsString(primitive(t, k));
          } else if (depth < MAX_DEPTH) {
            org.hl7.fhir.model.Base v = org.hl7.fhir.model.core.ResourceFactory.createType(t);
            if (v instanceof org.hl7.fhir.model.core.PrimitiveType)
              ((org.hl7.fhir.model.core.PrimitiveType<?>) v).setValueAsString(primitive(t, k));
            else
              populate(v, depth + 3);
            if (v instanceof org.hl7.fhir.model.core.Reference)
              ((org.hl7.fhir.model.core.Reference) v).setReference("Patient/p" + k);
            b.setProperty(name, v);
          }
        } catch (Exception | LinkageError e) {
          // an element that can't be made this way: left out
        }
      }
    }
  }
}
