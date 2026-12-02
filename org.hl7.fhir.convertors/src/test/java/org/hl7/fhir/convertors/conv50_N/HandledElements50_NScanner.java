package org.hl7.fhir.convertors.conv50_N;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Lists the elements the 50_N convertors map themselves: an element a convertor method reads from its source
 * ({@code src.getX()} / {@code src.hasX()}) that the other version's model has no element of that name for. That's a
 * renamed element (R5 AuditEvent.category, R6 subtype) or one the convertor moves somewhere else, and the generic
 * carrying in {@code CrossVersionElements50_N} must leave it alone, or it would be there twice on the way back.
 * Not a test - run it by hand, with the convertors' source folder as the parameter, and paste the output into
 * {@code CrossVersionElements50_N.HANDLED}.
 * <p>
 * It only sees reads in the convertor method of the element's own type, so it misses a mapping done in a parent's
 * method or a helper, and it lists an element a convertor merely tests. Its output is a starting point: the synthetic
 * cases in {@link RoundTrip50_NTest} are what check the list (an element missing from it comes back twice, and one
 * listed but not mapped is lost).
 */
public class HandledElements50_NScanner {

  private static final Pattern METHOD = Pattern.compile(
    "public static [\\w.<>]+ \\w+\\(((?:org\\.hl7\\.fhir\\.r5\\.model|org\\.hl7\\.fhir\\.model\\.core)\\.[\\w.]+) src\\)");
  private static final Pattern READ = Pattern.compile("\\bsrc\\.(?:get|has)([A-Z]\\w*?)(?:Element|List|FirstRep)?\\(");

  public static void main(String[] args) throws IOException {
    Path folder = Paths.get(args[0]);
    Map<String, TreeSet<String>> handled = new TreeMap<>();
    List<Path> files;
    try (Stream<Path> s = Files.walk(folder)) {
      files = s.filter(p -> p.toString().endsWith("50_N.java")).collect(Collectors.toList());
    }
    for (Path f : files) {
      String text = Files.readString(f);
      Matcher m = METHOD.matcher(text);
      int[] starts = m.results().mapToInt(r -> r.start()).toArray();
      m = METHOD.matcher(text);
      int i = 0;
      while (m.find()) {
        int end = i + 1 < starts.length ? starts[i + 1] : text.length();
        String body = text.substring(m.end(), end);
        i++;
        String type = m.group(1);
        boolean fromR5 = type.startsWith("org.hl7.fhir.r5.");
        String path = fhirType(type);
        if (path == null) {
          continue;
        }
        Matcher r = READ.matcher(body);
        TreeSet<String> names = new TreeSet<>();
        while (r.find()) {
          String name = Character.toLowerCase(r.group(1).charAt(0)) + r.group(1).substring(1);
          if (name.endsWith("_")) {
            name = name.substring(0, name.length() - 1);
          }
          names.add(name);
        }
        for (String read : names) {
          // a typed choice name (productCodeableConcept) is the element product[x]
          String name = choiceBase(fromR5, path, read);
          if (isBase(name) || has(!fromR5, path, name) || !has(fromR5, path, name)) {
            continue; // the other version has it, or the source doesn't (a helper, not an element)
          }
          handled.computeIfAbsent(path, k -> new TreeSet<>()).add(name);
        }
      }
    }
    handled.forEach((path, names) -> System.out.println("    handled(\"" + path + "\", "
      + names.stream().map(n -> "\"" + n + "\"").collect(Collectors.joining(", ")) + ");"));
  }

  private static boolean isBase(String name) {
    return List.of("id", "meta", "implicitRules", "language", "text", "contained", "extension", "modifierExtension").contains(name);
  }

  // the FHIR path of a model class (org.hl7.fhir.r5.model.AuditEvent.AuditEventAgentComponent -> AuditEvent.agent)
  private static String fhirType(String className) {
    try {
      Class<?> c = Class.forName(className.replaceAll("\\.([A-Z]\\w*)\\.([A-Z]\\w*Component)$", ".$1\\$$2"));
      Object o = c.getDeclaredConstructor().newInstance();
      return (String) c.getMethod("fhirType").invoke(o);
    } catch (Exception | LinkageError e) {
      return null;
    }
  }

  // whether the R5 (r5 true) or R6 (false) model has the element path.name
  private static boolean has(boolean r5, String path, String name) {
    try {
      String[] parts = path.split("\\.");
      if (r5) {
        org.hl7.fhir.r5.model.Base b = org.hl7.fhir.r5.model.ResourceFactory.createResourceOrType(parts[0]);
        for (int i = 1; i < parts.length; i++) {
          b = b.makeProperty(parts[i].hashCode(), parts[i]);
        }
        return b.getChildByName(name) != null || hasChoice(b.children().stream().map(p -> p.getName()).collect(Collectors.toList()), name);
      } else {
        org.hl7.fhir.model.Base b = org.hl7.fhir.model.core.ResourceFactory.createResourceOrType(parts[0]);
        for (int i = 1; i < parts.length; i++) {
          b = b.makeProperty(parts[i]);
        }
        return b.getChildByName(name) != null || hasChoice(b.getChildren().stream().map(p -> p.getName()).collect(Collectors.toList()), name);
      }
    } catch (Exception | LinkageError e) {
      return true; // can't tell: leave it to the generic carrying
    }
  }

  // the element a name read from the source is: the choice element's name for a typed choice name
  private static String choiceBase(boolean r5, String path, String name) {
    try {
      String[] parts = path.split("\\.");
      List<String> children;
      if (r5) {
        org.hl7.fhir.r5.model.Base b = org.hl7.fhir.r5.model.ResourceFactory.createResourceOrType(parts[0]);
        for (int i = 1; i < parts.length; i++) {
          b = b.makeProperty(parts[i].hashCode(), parts[i]);
        }
        children = b.children().stream().map(p -> p.getName()).collect(Collectors.toList());
      } else {
        org.hl7.fhir.model.Base b = org.hl7.fhir.model.core.ResourceFactory.createResourceOrType(parts[0]);
        for (int i = 1; i < parts.length; i++) {
          b = b.makeProperty(parts[i]);
        }
        children = b.getChildren().stream().map(p -> p.getName()).collect(Collectors.toList());
      }
      if (children.contains(name)) {
        return name;
      }
      for (String c : children) {
        String base = c.replace("[x]", "");
        if (c.endsWith("[x]") && name.startsWith(base) && name.length() > base.length() && Character.isUpperCase(name.charAt(base.length()))) {
          return base;
        }
      }
    } catch (Exception | LinkageError e) {
      // leave it as it is
    }
    return name;
  }

  // valueQuantity is the value[x] element
  private static boolean hasChoice(List<String> children, String name) {
    for (String c : children) {
      if (c.endsWith("[x]") && name.startsWith(c.substring(0, c.length() - 3)) && name.length() > c.length() - 3
        && Character.isUpperCase(name.charAt(c.length() - 3))) {
        return true;
      }
    }
    return false;
  }
}
