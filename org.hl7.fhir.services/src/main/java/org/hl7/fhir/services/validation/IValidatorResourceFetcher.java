package org.hl7.fhir.services.validation;

import lombok.Getter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.services.elementmodel.Element;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;



/**
 * NOTE: the first parameter of several of these methods is an IResourceValidator: the validator that is
 * making the call. IResourceValidator is the validator's old interface, and it is deprecated: it is how an
 * implementation reaches the validator's settings when the validator was created the old way (with its own
 * settings and session), and it throws if the validator wasn't. Implementations written for the current API
 * should not use it: what a call needs to know is in its other parameters. It can be null, when the call
 * doesn't come from a validator
 *
 * this interface will have breaking changes or be deprecated in the future - part of the rework of the InstanceValidator refactor
 * <p>
 * <b>Threads.</b> The validator has one of these, and every call to validate() calls it, on whatever thread that
 * call is running. So if the application uses the validator from more than one thread, the implementation MUST be
 * thread safe: its methods can be called at the same time from different threads, for different calls. What a
 * method is passed (the application's context object, the path, the element) is what tells the calls apart; an
 * implementation must not keep anything about "the current call" in its own fields. An application that only
 * ever validates on one thread doesn't need a thread safe implementation
 * <p>
 * For a fetcher there is one more thing: what fetch() returns may be kept by the validator's session, and handed to
 * every call (on every thread) that resolves a reference to it. The validator only reads it. If the fetcher
 * returns element trees that it keeps itself, nothing else may change them while a validation that could have been
 * given them is running
 * <p>
 * <b>The frame.</b> Each method that the validator calls while it validates has two forms: one that is also passed
 * the frame of the call it is being made for (an IValidationFrame, after the validator), and the older one without
 * it. The validator always calls the form with the frame. By default that form just calls the older one, so an
 * implementation that doesn't need the frame implements the older form and nothing else; one that does need it
 * overrides the form with the frame. In both, appContext is the object that the application put in the frame
 * (IValidationFrame.getAppContext()) - never anything of the validator's own
 */
public interface IValidatorResourceFetcher {

  Element fetch(IResourceValidator validator, Object appContext, String url) throws FHIRException, IOException;

  boolean resolveURL(IResourceValidator validator, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) throws IOException, FHIRException;

  byte[] fetchRaw(IResourceValidator validator, String url) throws IOException; // for attachment checking

  IValidatorResourceFetcher setLocale(Locale locale);

  /**
   * this is used when the validator encounters a reference to a structure definition, value set or code system at some random URL reference
   * while validating.
   * <p>
   * Added in v5.2.2. return null to leave functionality as it was before then.
   *
   * @return an R5 version of the resource
   * @throws URISyntaxException
   */
  CanonicalResource fetchCanonicalResource(IResourceValidator validator, Object appContext, String url) throws URISyntaxException;

  /**
   * Whether to try calling fetchCanonicalResource for this reference (not whether it will succeed - just throw an exception from fetchCanonicalResource if it doesn't resolve. This is a policy thing.
   * <p>
   * Added in v5.2.2. return false to leave functionality as it was before then.
   *
   * @param url
   * @return
   */
  boolean fetchesCanonicalResource(IResourceValidator validator, String url);

  Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, Object appContext, String url);

  // ------------------------------------------------------------------------------------------
  // The forms with the frame: these are the ones the validator calls. See the class documentation
  // ------------------------------------------------------------------------------------------

  /** as fetch without the frame, for the call that the frame is for */
  default Element fetch(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) throws FHIRException, IOException {
    return fetch(validator, appContext, url);
  }

  /** as resolveURL without the frame, for the call that the frame is for */
  default boolean resolveURL(IResourceValidator validator, IValidationFrame frame, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) throws IOException, FHIRException {
    return resolveURL(validator, appContext, path, url, rules, type, canonical, targets);
  }

  /** as fetchRaw without the frame, for the call that the frame is for */
  default byte[] fetchRaw(IResourceValidator validator, IValidationFrame frame, String url) throws IOException {
    return fetchRaw(validator, url);
  }

  /** as fetchCanonicalResource without the frame, for the call that the frame is for */
  default CanonicalResource fetchCanonicalResource(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) throws URISyntaxException {
    return fetchCanonicalResource(validator, appContext, url);
  }

  /** as fetchesCanonicalResource without the frame, for the call that the frame is for */
  default boolean fetchesCanonicalResource(IResourceValidator validator, IValidationFrame frame, String url) {
    return fetchesCanonicalResource(validator, url);
  }

  /** as fetchCanonicalResourceVersions without the frame, for the call that the frame is for */
  default Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) {
    return fetchCanonicalResourceVersions(validator, appContext, url);
  }

  public static class ResourceVersionInformation {
    @Getter private String version;
    @Getter private String sourcePackage;

    public ResourceVersionInformation(String version, PackageInformation sourcePackage) {
      this.version = version;
      this.sourcePackage = sourcePackage == null ? null : sourcePackage.getVID();
    }

    public static Set<String> toStrings(Set<ResourceVersionInformation> possibleVersions) {
      Set<String> result = new HashSet<>();
      for (ResourceVersionInformation v : possibleVersions) {
        if (v.getSourcePackage() == null) {
          result.add(v.getVersion());
        } else {
          result.add(v.getVersion()+" (from "+v.getSourcePackage()+")");
        }
      }
      return result;
    }
  }
}
