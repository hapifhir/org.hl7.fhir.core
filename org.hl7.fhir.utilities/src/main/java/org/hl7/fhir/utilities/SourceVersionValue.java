package org.hl7.fhir.utilities;

/**
 * A value as it was in the version of FHIR that it was read in, kept beside the value it was converted to.
 * <p>
 * Everything is converted to the latest model when it is loaded, and the conversion changes the shape of some
 * types (e.g. Dosage.asNeededCodeableConcept in R4 is asNeededFor in R6). That doesn't matter for most uses, but a
 * fixed value or a pattern in a profile is compared with content that is still in the version it was written
 * in, element by element. So the converters keep the original of a fixed value or pattern of a complex type with
 * the converted value (in its user data, as {@link UserDataNames#SOURCE_VERSION_VALUE}, so that it goes where the
 * value goes when it is copied), and the validator compares with that when the content is in the same version.
 * <p>
 * The original is held as JSON - it is the same thing whichever version wrote it, and nothing here depends on the
 * model of any version. Whoever uses it can keep what they parse it to in the cache.
 */
public class SourceVersionValue {

  private final String version;
  private final String typeName;
  private final String json;
  private volatile Object cache;

  /**
   * @param version the version the value was read in, as major.minor (e.g. 4.0)
   * @param typeName the type of the value
   * @param json the value, as a JSON object
   */
  public SourceVersionValue(String version, String typeName, String json) {
    super();
    this.version = version;
    this.typeName = typeName;
    this.json = json;
  }

  public String getVersion() {
    return version;
  }

  public String getTypeName() {
    return typeName;
  }

  public String getJson() {
    return json;
  }

  /**
   * what the user of this parsed the JSON to (or whatever they keep to say that it couldn't be parsed), so that it's
   * only done once. Not part of the value
   */
  public Object getCache() {
    return cache;
  }

  public void setCache(Object cache) {
    this.cache = cache;
  }

  /** true if the value was read in this version (any form of it: 4.0, 4.0.1) */
  public boolean isForVersion(String otherVersion) {
    if (otherVersion == null) {
      return false;
    }
    // the major and minor parts of the other version
    int dot = otherVersion.indexOf('.');
    int end = dot < 0 ? -1 : otherVersion.indexOf('.', dot + 1);
    if (end < 0) {
      end = dot < 0 ? -1 : otherVersion.indexOf('-', dot + 1);
    }
    return version.equals(end < 0 ? otherVersion : otherVersion.substring(0, end));
  }
}
