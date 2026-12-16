package org.hl7.fhir.utilities;

import java.util.Objects;
import java.util.Set;

/**
 * How the parameters of $expand and $validate-code combine when two sets of them meet: the context's expansion
 * parameters and a request's, or a value set's own (valueset-expansion-parameter, in the compose) and a request's.
 * The later set (the request) wins, as far as the parameter's cardinality says it can. This is the one definition of
 * that cardinality: BaseWorkerContext, ValueSetExpander and the validator's ValueSetValidator all use it
 */
public class ExpansionParameterRules {

  public enum Cardinality {
    /** one value: a later one replaces an earlier one */
    SINGLE,
    /** any number of values, and they add up */
    REPEATING,
    /** one value for each url (the value is url|version): a later one replaces an earlier one for the same url */
    PER_URL
  }

  private static final Set<String> REPEATING = Set.of(
    "designation", "property", "useSupplement", "tx-resource", "filterProperty", "exclude-system");

  private static final Set<String> PER_URL = Set.of(
    "system-version", "check-system-version", "force-system-version",
    "default-valueset-version", "check-valueset-version", "force-valueset-version");

  private ExpansionParameterRules() {
    // static methods only
  }

  public static Cardinality cardinality(String name) {
    if (name == null) {
      return Cardinality.SINGLE;
    }
    if (REPEATING.contains(name)) {
      return Cardinality.REPEATING;
    }
    if (PER_URL.contains(name)) {
      return Cardinality.PER_URL;
    }
    return Cardinality.SINGLE;
  }

  /** the url a url|version value is for (all of it, if there's no |) */
  public static String urlOf(String value) {
    if (value == null) {
      return null;
    }
    int i = value.indexOf('|');
    return i < 0 ? value : value.substring(0, i);
  }

  /**
   * Whether one parameter takes the place of the other: the same name, and for a parameter with one value for each
   * url, the same url. A repeating parameter never takes the place of another
   */
  public static boolean replaces(String name, String value, String otherName, String otherValue) {
    if (name == null || !name.equals(otherName)) {
      return false;
    }
    switch (cardinality(name)) {
      case SINGLE:
        return true;
      case PER_URL:
        return Objects.equals(urlOf(value), urlOf(otherValue));
      default:
        return false;
    }
  }
}
