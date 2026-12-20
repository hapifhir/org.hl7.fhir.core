package org.hl7.fhir.utilities.validation;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.AcceptLanguageHeader;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

public class ValidationOptions {

  private AcceptLanguageHeader langs = null;
  private boolean useServer = true;
  private boolean useClient = true;
  private boolean guessSystem = false;
  private boolean membershipOnly = false;
  private boolean displayWarningMode = false;
  private boolean vsAsUrl;
  private boolean versionFlexible = true;
  private boolean useValueSetDisplays;
  private boolean englishOk = true;
  private boolean activeOnly = false;
  /**
   * Whether a code can be checked against a code system whose content is 'example' (CodeSystem.content = example). By
   * default it can't: an example code system only has some of its codes, so a code that isn't there may still be
   * valid. Not to be confused with isExample(), which is about the content being validated. (In the cache key, this
   * is "exampleOK")
   */
  private boolean checkCodeSystemExampleContent = false;
  final private FhirPublication fhirVersion;
  private boolean isDefaultLang = false;
  private boolean noAbstract = false;

  @Getter @Setter private Object externalSource;

  /**
   * Packages whose draft resources aren't reported as draft when other content depends on them: each is a package id,
   * optionally with #version (the version must then match exactly). A package id also covers the FHIR version
   * specific copies of that package ({id}.r4, {id}.r5 etc: hl7.fhir.uv.extensions covers hl7.fhir.uv.extensions.r4).
   * This only affects what is said about the resources that come from these packages - it is applied locally, and
   * isn't sent to terminology servers. It is part of the cache key (toJson), though, because the results worked out
   * locally depend on it; the order of the list, and duplicates in it, don't matter.
   * <p>
   * The list itself is returned, to be filled when the options are set up, before they're used (it isn't thread safe)
   */
  @Getter private List<String> suppressedDraftPackages = new ArrayList<>();

  /**
   * The content being validated is an example: it doesn't matter that it uses experimental content, so that isn't
   * reported. Applied locally, and isn't sent to terminology servers, but part of the cache key (toJson), as
   * suppressedDraftPackages. Not to be confused with isCheckCodeSystemExampleContent(), which is about code systems
   * whose content is 'example'.
   * <p>
   * The validator sets this for each resource, from ValidationFrame.setExample (see ValidationFrame.getTxOptions):
   * setting it on the validator's settings has no effect
   */
  @Getter @Setter private boolean example;
  
  public ValidationOptions() { this(FhirPublication.R5); }

  public ValidationOptions(FhirPublication fhirVersion) {
    super();
    this.fhirVersion = fhirVersion;
  }

  public ValidationOptions(FhirPublication fhirVersion, String language) {
    super();
    this.fhirVersion = fhirVersion;
    if (!Utilities.noString(language)) {
      langs = new AcceptLanguageHeader(language, false);
      isDefaultLang = false;
    }
  }

  public static ValidationOptions defaults() {
    ValidationOptions vo = new ValidationOptions(FhirPublication.R5, "en, en-US");
    vo.isDefaultLang  = true;
    return vo;
  }
  
  /**
   * The language that the validation is in (for display name checking etc
   * 
   * See also englishOK
   * 
   * @return
   */
  public AcceptLanguageHeader getLanguages() {
    return langs;
  }

  public boolean hasLanguages() {
    return langs != null && !Utilities.noString(langs.getSource());
  }


  /**
   * true (which is default) means that the validator will use the server if it needs to for this request
   * 
   * (there's a few corner cases where you want to turn this off?)
   * @return
   */
  public boolean isUseServer() {
    return useServer;
  }

  /**
   * True means that the validator will try to resolve the terminology request locally with the resources at hand 
   * 
   * There have been a few corner case code systems where the local code system from THO is wrong
   * 
   * @return
   */
  public boolean isUseClient() {
    return useClient;
  }

  /**
   * True if this is called from a code context where there's no known code system (inferred from the value set)
   * 
   * @return
   */
  public boolean isGuessSystem() {
    return guessSystem;
  }

  public boolean isActiveOnly() {
    return activeOnly;
  }
  public boolean isNoAbstract() {
    return noAbstract;
  }

  /**
   * Don't know what this does
   * 
   * @return
   */
  public boolean getVsAsUrl() {
    return vsAsUrl;
  }

  /**
   * Don't know exactly what this does
   * 
   * @return
   */
  public boolean isVersionFlexible() {
    return versionFlexible;
  }

  /**
   * see {link}
   *  
   * @return
   */
  public boolean isUseValueSetDisplays() {
    return useValueSetDisplays;
  }

  public boolean isMembershipOnly() {
    return membershipOnly;
  }

  /**
   * if the language is other than english, should the validator accept english as well?
   * 
   * @return
   */
  public boolean isEnglishOk() {
    return englishOk;
  }


  public ValidationOptions withLanguage(String language) {
    if (language == null) {
      return this;
    }
    ValidationOptions n = this.copy();
    n.addLanguage(language);
    return n;
  }

  public ValidationOptions withNoServer() {
    ValidationOptions n = this.copy();
    n.useServer = false;
    return n;
  }

  public ValidationOptions withNoClient() {
    ValidationOptions n = this.copy();
    n.useClient = false;
    return n;
  }

  public ValidationOptions withUseClient(boolean value) {
    ValidationOptions n = this.copy();
    n.useClient = value;
    return n;
  }

  public ValidationOptions withGuessSystem() {
    ValidationOptions n = this.copy();
    n.guessSystem = true;
    return n;
  }


  public ValidationOptions withGuessSystem(boolean value) {
    ValidationOptions n = this.copy();
    n.guessSystem = value;
    return n;
  }

  public ValidationOptions withActiveOnly() {
    ValidationOptions n = this.copy();
    n.activeOnly = true;
    return n;
  }

  public ValidationOptions withNoAbstract() {
    ValidationOptions n = this.copy();
    n.noAbstract = true;
    return n;
  }

  /** Only for additional bindings **/
  public ValidationOptions withCheckValueSetOnly() {
    ValidationOptions n = this.copy();
    n.membershipOnly = true;
    return n;
  }

  public ValidationOptions withVsAsUrl() {
    ValidationOptions n = this.copy();
    n.vsAsUrl = true;
    return n;
  }

  public ValidationOptions withVersionFlexible(boolean value) {
    ValidationOptions n = this.copy();
    n.versionFlexible = value;
    return n;
  }

  public ValidationOptions withUseValueSetDisplays(boolean useValueSetDisplays) {
    ValidationOptions n = this.copy();
    n.useValueSetDisplays = useValueSetDisplays;
    return n;
  }
  
  public ValidationOptions withEnglishOk(boolean englishOk) {
    ValidationOptions n = this.copy();
    n.englishOk = englishOk;
    return n;
  }

  public ValidationOptions addLanguage(String language) {
    if (this.langs == null || isDefaultLang) {
      langs = new AcceptLanguageHeader(language, false);
    } else {
      langs.add(language);
      isDefaultLang = false;
    }
    return this;
  }

  public ValidationOptions setLanguages(String language) {
    langs = new AcceptLanguageHeader(language, false);
    isDefaultLang = false;
    return this;
  }

  public ValidationOptions setUseServer(boolean useServer) {
    this.useServer = useServer;
    return this;
  }
  
  public ValidationOptions setUseClient(boolean useClient) {
    this.useClient = useClient;
    return this;
  }

  public ValidationOptions setGuessSystem(boolean guessSystem) {
    this.guessSystem = guessSystem;
    return this;
  }

  public ValidationOptions setActiveOnly(boolean activeOnly) {
    this.activeOnly = activeOnly;
    return this;
  }
  public ValidationOptions setNoAbstract(boolean noAbstract) {
    this.noAbstract = noAbstract;
    return this;
  }

  public ValidationOptions setCheckValueSetOnly() {
    this.membershipOnly = true;
    return this;
  }

  public ValidationOptions setVsAsUrl(boolean value) {
    this.vsAsUrl = value;
    return this;
  }

  public ValidationOptions setVersionFlexible(boolean value) {
    this.versionFlexible = value;
    return this;
  }

  public ValidationOptions setUseValueSetDisplays(boolean useValueSetDisplays) {
    this.useValueSetDisplays = useValueSetDisplays;
    return this;
  }

  public ValidationOptions setEnglishOk(boolean englishOk) {
    this.englishOk = englishOk;
    return this;
  }

  public boolean isDisplayWarningMode() {
    return displayWarningMode;
  }

  public ValidationOptions setDisplayWarningMode(boolean displayWarningMode) {
    this.displayWarningMode = displayWarningMode;
    return this;
  }

  public boolean isCheckCodeSystemExampleContent() {
    return checkCodeSystemExampleContent;
  }

  public ValidationOptions setCheckCodeSystemExampleContent(boolean checkCodeSystemExampleContent) {
    this.checkCodeSystemExampleContent = checkCodeSystemExampleContent;
    return this;
  }
  
  public ValidationOptions withCheckCodeSystemExampleContent() {
    ValidationOptions n = this.copy();
    n.checkCodeSystemExampleContent = true;
    return n;
  }

  
  public ValidationOptions copy() {
    ValidationOptions n = new ValidationOptions(fhirVersion);
    n.langs = langs == null ? null : langs.copy();
    n.isDefaultLang = isDefaultLang;
    n.useServer = useServer;
    n.useClient = useClient;
    n.guessSystem = guessSystem;
    n.activeOnly = activeOnly;
    n.noAbstract = noAbstract;
    n.vsAsUrl = vsAsUrl;
    n.versionFlexible = versionFlexible;
    n.membershipOnly = membershipOnly;
    n.useValueSetDisplays = useValueSetDisplays;   
    n.displayWarningMode = displayWarningMode;
    n.checkCodeSystemExampleContent = checkCodeSystemExampleContent;
    n.englishOk = englishOk;
    n.externalSource = externalSource;
    n.suppressedDraftPackages.addAll(suppressedDraftPackages);
    n.example = example;
    return n;
  }
  

  public String toJson() {
    return "\"langs\":\""+( langs == null ? "" : langs.toString())+"\", \"useServer\":\""+Boolean.toString(useServer)+"\", \"useClient\":\""+Boolean.toString(useClient)+"\", "+
      "\"guessSystem\":\""+Boolean.toString(guessSystem)+"\", \"noAbstract\":\""+Boolean.toString(noAbstract)+"\", \"activeOnly\":\""+Boolean.toString(activeOnly)+(checkCodeSystemExampleContent ? "\", \"exampleOK\":\""+Boolean.toString(checkCodeSystemExampleContent) : "")+
       "\", \"membershipOnly\":\""+Boolean.toString(membershipOnly)+"\", \"displayWarningMode\":\""+Boolean.toString(displayWarningMode)+
       "\", \"versionFlexible\":\""+Boolean.toString(versionFlexible)+"\""+
       // everything below here also changes the answer, so it has to be part of the terminology cache key
       // (see TerminologyCache.generateValidationToken). Each is only emitted when it is not at its default
       // value, so that cache entries recorded before these were added still match where they never varied
       (englishOk ? "" : ", \"englishOk\":\"false\"")+
       (useValueSetDisplays ? ", \"useValueSetDisplays\":\"true\"" : "")+
       (vsAsUrl ? ", \"vsAsUrl\":\"true\"" : "")+
       (isDefaultLang ? ", \"isDefaultLang\":\"true\"" : "")+
       (externalSource == null ? "" : ", \"externalSource\":\""+Utilities.escapeJson(externalSource.toString())+"\"")+
       (suppressedDraftPackages.isEmpty() ? "" : ", \"suppressedDraftPackages\":\""+Utilities.escapeJson(String.join(",", new TreeSet<>(suppressedDraftPackages)))+"\"")+ // sorted, without duplicates: the same packages give the same key
       (example ? ", \"example\":\"true\"" : "");
  }

  /**
   * Whether a draft resource from this package is not to be reported as draft (see suppressedDraftPackages). A resource
   * that doesn't come from a package (packageId is null) is always reported
   */
  public boolean isDraftSuppressed(String packageId, String packageVersion) {
    if (packageId == null) {
      return false;
    }
    for (String p : suppressedDraftPackages) {
      if (p.contains("#")) {
        if (isPackageOrVersionSpecificCopy(p.substring(0, p.indexOf("#")), packageId) && p.substring(p.indexOf("#") + 1).equals(packageVersion)) {
          return true;
        }
      } else if (isPackageOrVersionSpecificCopy(p, packageId)) {
        return true;
      }
    }
    return false;
  }

  /** the suffixes of the FHIR version specific copies of a package (hl7.fhir.uv.extensions.r4 etc) */
  private static final String[] FHIR_VERSION_SUFFIXES = {".r2", ".r2b", ".r3", ".r4", ".r4b", ".r5", ".r6"};

  /** whether packageId is id, or one of its FHIR version specific copies (id.r4, id.r5 etc) */
  private static boolean isPackageOrVersionSpecificCopy(String id, String packageId) {
    if (packageId.equals(id)) {
      return true;
    }
    if (packageId.startsWith(id)) {
      String suffix = packageId.substring(id.length());
      for (String s : FHIR_VERSION_SUFFIXES) {
        if (s.equals(suffix)) {
          return true;
        }
      }
    }
    return false;
  }

  public String langSummary() {
    if (langs == null) {
      return "--";
    } else {
      String s = langs.toString();
      if (Utilities.noString(s)) {
        s = "--";
      }
      return s;
    }
  }

  public FhirPublication getFhirVersion() {
    return fhirVersion;
  }

  public ValidationOptions withExternalSource(Object res) {
    ValidationOptions n = this.copy();
    n.externalSource = res;
    return n;
  }


}