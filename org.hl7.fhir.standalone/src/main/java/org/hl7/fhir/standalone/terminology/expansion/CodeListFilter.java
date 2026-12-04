package org.hl7.fhir.standalone.terminology.expansion;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;

/**
 * concept / code not-in: the concepts whose code is not one of the listed codes (comma separated).
 * Only the listed codes are left out - not their descendants, as is-not-a would.
 */
public class CodeListFilter extends ConceptFilter {

  private Set<String> codes = new HashSet<>();

  protected CodeListFilter(List<String> allErrors, String value) {
    super(allErrors);
    if (value != null) {
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
      //single literal character split
      String[] listed = value.split("\\,");
      for (String v : listed) {
        codes.add(v.trim());
      }
    }
  }

  @Override
  public boolean includeConcept(CodeSystem cs, ConceptDefinitionComponent def) {
    if (codes.contains(def.getCode())) {
      return false;
    }
    if (!cs.getCaseSensitive()) {
      // a code system that isn't case sensitive: a listed code in another case is the same code
      for (String listed : codes) {
        if (listed.equalsIgnoreCase(def.getCode())) {
          return false;
        }
      }
    }
    return true;
  }
}
