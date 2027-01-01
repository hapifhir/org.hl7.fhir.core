package org.hl7.fhir.standalone.server;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Parameters;

import java.util.Locale;
import java.util.Objects;

/**
 * What a request can say about how it's to be processed that belongs to the context it's processed with. Anything it
 * doesn't say is as it is in the base context. Immutable, and two with the same content are equal
 */
public final class ServerContextSettings {

  /** Nothing in particular: everything is as it is in the base context */
  public static final ServerContextSettings NONE = new ServerContextSettings(null, null);

  private final Locale locale;
  private final Parameters expansionParameters; // frozen

  /**
   * @param locale the language of the messages, and the display language too unless the expansion parameters have one.
   *   null if the request doesn't say
   * @param expansionParameters used instead of the ones that the base context has, not as well as them. null (or empty)
   *   if the request doesn't have any. They're copied
   */
  public ServerContextSettings(Locale locale, Parameters expansionParameters) {
    this.locale = locale;
    if (expansionParameters == null || !expansionParameters.hasParameter()) {
      this.expansionParameters = null;
    } else {
      this.expansionParameters = expansionParameters.copy(Base.COPY_NOTHING);
      this.expansionParameters.freeze();
    }
  }

  public Locale getLocale() {
    return locale;
  }

  /** @return frozen. null if there aren't any */
  public Parameters getExpansionParameters() {
    return expansionParameters;
  }

  public boolean isEmpty() {
    return locale == null && expansionParameters == null;
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof ServerContextSettings)) {
      return false;
    }
    ServerContextSettings other = (ServerContextSettings) o;
    return Objects.equals(locale, other.locale) && (expansionParameters == null ? other.expansionParameters == null :
      other.expansionParameters != null && expansionParameters.equalsDeep(other.expansionParameters));
  }

  @Override
  public int hashCode() {
    int res = Objects.hashCode(locale);
    if (expansionParameters != null) {
      for (Parameters.ParametersParameterComponent p : expansionParameters.getParameterList()) {
        res = res * 31 + Objects.hashCode(p.getName());
        res = res * 31 + (p.hasValuePrimitive() ? Objects.hashCode(p.getValue().primitiveValue()) : 0);
      }
    }
    return res;
  }

  @Override
  public String toString() {
    return (locale == null ? "default language" : locale.toLanguageTag()) + ", "
      + (expansionParameters == null ? "default" : expansionParameters.getParameterList().size()) + " expansion parameters";
  }
}
