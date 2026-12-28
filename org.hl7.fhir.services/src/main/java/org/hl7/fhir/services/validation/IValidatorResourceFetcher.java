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
