package org.hl7.fhir.validation.instance;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/**
 * Extensions the validator knows about that no package defines, and extensions that have been replaced by others
 */
public class SpecialExtensions {

  /**
   * Extensions that are known, though there's no definition for them (so their content isn't checked)
   */
  private static final HashSet<String> KNOWN_EXTENSIONS = new HashSet<>(Arrays.asList(
      "http://hl7.org/fhir/StructureDefinition/structuredefinition-rdf-type"
      ));

  /**
   * Extensions that have been replaced by other extensions: url of the old extension -> url of the one that replaces it.
   * Content that uses an old extension gets a warning that names the new one. Add to this table when an extension is
   * moved or replaced
   */
  private static final Map<String, String> REPLACED_EXTENSIONS = new HashMap<>();

  static {
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/StructureDefinition/instance-name", "http://hl7.org/fhir/StructureDefinition/resource-instance-name");
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/StructureDefinition/instance-description", "http://hl7.org/fhir/StructureDefinition/resource-instance-description");
    // wrongly defined and used in the R4B/R5 builds
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/build/StructureDefinition/definition", "http://hl7.org/fhir/tools/StructureDefinition/binding-definition");
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/build/StructureDefinition/binding-definition", "http://hl7.org/fhir/tools/StructureDefinition/binding-definition");
  }

  public static boolean isKnownExtension(String url) {
    return KNOWN_EXTENSIONS.contains(url) || REPLACED_EXTENSIONS.containsKey(url);
  }

  /**
   * @return the url of the extension that replaces the extension with this url, or null if it hasn't been replaced
   */
  public static String getReplacement(String url) {
    return REPLACED_EXTENSIONS.get(url);
  }

}
