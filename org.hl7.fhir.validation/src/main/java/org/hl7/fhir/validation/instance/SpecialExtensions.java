package org.hl7.fhir.validation.instance;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import org.hl7.fhir.model.extensions.ExtensionDefinitions;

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
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/StructureDefinition/instance-name", ExtensionDefinitions.EXT_RESOURCE_NAME);
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/StructureDefinition/instance-description", ExtensionDefinitions.EXT_RESOURCE_DESC);
    // wrongly defined and used in the R4B/R5 builds. Definitions loaded from packages are fixed by the package hacker
    // (PackageHackerRN.fixBuildBindingDefinition), so this is only seen in content that uses them directly
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/build/StructureDefinition/definition", ExtensionDefinitions.EXT_BINDING_DEFINITION);
    REPLACED_EXTENSIONS.put("http://hl7.org/fhir/build/StructureDefinition/binding-definition", ExtensionDefinitions.EXT_BINDING_DEFINITION);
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
