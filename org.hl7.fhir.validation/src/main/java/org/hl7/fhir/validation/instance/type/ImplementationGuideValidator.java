package org.hl7.fhir.validation.instance.type;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.hl7.fhir.model.core.ImplementationGuide;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.npm.*;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;

public class ImplementationGuideValidator extends BaseValidator {

  private static final int DATE_WARNING_CUTOFF = 3;

  private RegistryAnswerCache registryAnswers;
  private FilesystemPackageCacheManager pcm;

  public ImplementationGuideValidator(BaseValidator parent) {
    super(parent);
  }

  private RegistryAnswerCache registryAnswers(ValidationFrame frame) {
    if (registryAnswers == null) {
      registryAnswers = frame.getSettings().getRegistryAnswerCache() != null ? frame.getSettings().getRegistryAnswerCache() : new RegistryAnswerCache();
    }
    return registryAnswers;
  }

  /**
   * one for all the dependencies, so the list of IG builds on build.fhir.org is loaded once per validation
   */
  private FilesystemPackageCacheManager packageCacheManager(ValidationFrame frame) throws IOException {
    if (pcm == null) {
      pcm = new FilesystemPackageCacheManager.Builder().withRegistryAnswerCache(registryAnswers(frame)).build();
    }
    return pcm;
  }

  public boolean validateImplementationGuide(ValidationContext valContext, List<ValidationMessage> errors, Element ig, NodeStack stack) {
    boolean ok = true;
    List<Element> el = ig.getChildren("fhirVersion");
    List<String> fvl = new ArrayList<String>();
    for (Element e : el) {
      String fver = e.primitiveValue();
      fvl.add(fver);
    }
    warning(valContext.getFrame(), errors, "2024-06-13", IssueType.BUSINESSRULE, ig.line(), ig.col(), stack.getLiteralPath(), !fvl.isEmpty(), I18nConstants.IG_NO_VERSION);
    List<Element> dependencies = ig.getChildrenByName("dependsOn");
    int i = 0;
    for (Element dependency : dependencies) {
      ok = checkDependency(valContext.getFrame(), errors, ig, stack.push(dependency, i, null, null), dependency, fvl) && ok;
      i++;
    }

    if (isHL7Org(ig)) {
      ok = rule(valContext.getFrame(), errors, "2025-02-13", IssueType.BUSINESSRULE, ig.line(), ig.col(), stack.getLiteralPath(), ig.hasExtension(ExtensionDefinitions.EXT_STANDARDS_STATUS), I18nConstants.IG_HL7_STANDARDS_STATUS_REQUIRED) && ok;
      ok = rule(valContext.getFrame(), errors, "2025-02-13", IssueType.BUSINESSRULE, ig.line(), ig.col(), stack.getLiteralPath(), ig.hasExtension(ExtensionDefinitions.EXT_WORKGROUP), I18nConstants.IG_HL7_WG_REQUIRED) && ok;               
      warning(valContext.getFrame(), errors, "2025-02-13", IssueType.BUSINESSRULE, ig.line(), ig.col(), stack.getLiteralPath(), ig.hasExtension(ExtensionDefinitions.EXT_FMM_LEVEL), I18nConstants.IG_HL7_FMM_SHOULD);               
    }
    return ok;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from FilesystemPackageCacheManager.PACKAGE_REGEX; anchored, bounded segments, safe; Regex sourced from FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX; anchored, bounded segments, safe")
  private boolean checkDependency(ValidationFrame frame, List<ValidationMessage> errors, Element ig, NodeStack stack, Element dependency, List<String> fhirVersionList) {
    boolean ok = true;
    String uri = dependency.getNamedChildValue("uri");
    String packageId = dependency.getNamedChildValue("packageId");
    String version = dependency.getNamedChildValue("version");
    if (uri != null && uri.contains("|")) {
      String uver = uri.substring(uri.indexOf("|")+1);
      uri = uri.substring(0, uri.indexOf("|"));
      if (Utilities.noString(uver)) {
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(),false, I18nConstants.IG_DEPENDENCY_CAN_VERSION_NONE, uver) && ok;                   
      } else if (version == null) {
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(),false, I18nConstants.IG_DEPENDENCY_CAN_VERSION_ALONE, uver) && ok;                   
      } else if (!uver.equals(version)) {
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), uri == null || uri.contains("/ImplementationGuide/"), I18nConstants.IG_DEPENDENCY_CAN_VERSION_ERROR, uver, version) && ok;
      }
    }
    ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), uri == null || uri.contains("/ImplementationGuide/"), I18nConstants.IG_DEPENDENCY_DIRECT, uri) && ok;
    //Regex sourced from FilesystemPackageCacheManager.PACKAGE_REGEX; anchored, bounded segments, safe
    boolean validPackageId = packageId == null || packageId.matches(FilesystemPackageCacheManager.PACKAGE_REGEX);
    ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), validPackageId, I18nConstants.IG_DEPENDENCY_INVALID_PACKAGEID, packageId) && ok;

    try {
      ImplementationGuide fetchedIgDependency = context.fetchResource(ImplementationGuide.class, uri, ElementModelUtilities.getVersionResolutionRules(dependency.getNamedChild("uri")));
      warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), fetchedIgDependency != null, I18nConstants.IG_DEPENDENCY_INVALID_URL, uri);
      FilesystemPackageCacheManager pcm = packageCacheManager(frame);
      if (uri != null && packageId != null && (fetchedIgDependency == null || !fetchedIgDependency.hasUserData(UserDataNames.IG_FAKE))) {
        String pid = pcm.getPackageId(uri);
        String canonical = pcm.getPackageUrl(packageId);
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(),
          pid == null || pid.equals(packageId) || packageId.startsWith(pid+"."+ getVersionSuffix()), I18nConstants.IG_DEPENDENCY_CLASH_PACKAGEID, uri, pid, packageId) && ok;
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(),
          canonical == null || canonical.equals(uri) || uri.startsWith(Utilities.pathURL(canonical, "ImplementationGuide")), I18nConstants.IG_DEPENDENCY_CLASH_CANONICAL, packageId, canonical, uri) && ok;
      }
      if (packageId == null && ok) {
        packageId = pcm.getPackageId(uri);
      }
      if (ok && warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), packageId != null, I18nConstants.IG_DEPENDENCY_NO_PACKAGE) &&
          warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), version != null, I18nConstants.IG_DEPENDENCY_NO_VERSION)) {
        //Regex sourced from FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX; anchored, bounded segments, safe
        boolean validPackageVersion = (packageId+"#"+version).matches(FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX);
        ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), validPackageVersion, I18nConstants.IG_DEPENDENCY_INVALID_PACKAGE_VERSION, version) && ok;
        NpmPackage npm = pcm.loadPackage(packageId, version);
        if (warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), npm != null, I18nConstants.IG_DEPENDENCY_PACKAGE_UNKNOWN, packageId+"#"+version)) {
          if (!fhirVersionList.isEmpty()) {
            String pver = npm.fhirVersion();
            if (!VersionUtilities.versionMatchesList(pver, fhirVersionList)) {
              if (Utilities.existsInList(packageId, "hl7.fhir.uv.extensions", "hl7.fhir.uv.tools", "hl7.terminology")) {
                ok = rule(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), false, I18nConstants.IG_DEPENDENCY_VERSION_ERROR, CommaSeparatedStringBuilder.join(",", fhirVersionList), packageId+"#"+version, pver,
                    packageId+"."+VersionUtilities.getNameForVersion(fhirVersionList.get(0)).toLowerCase()) && ok;
              } else if (!(VersionUtilities.isR5Ver(pver) && VersionUtilities.isR6Ver(fhirVersionList.get(0)))) {
                warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), false, I18nConstants.IG_DEPENDENCY_VERSION_WARNING, CommaSeparatedStringBuilder.join(",", fhirVersionList), packageId+"#"+version, pver);
              }
            }
          }
        }
        if (frame.getSettings().isForPublication()) { 
          try {
            List<PackageInfo> list = getVersionsFromServers(frame, pcm, packageId);
            Collections.sort(list, new org.hl7.fhir.utilities.npm.PackageInfo.PackageInfoVersionSorter());
            String lver = pcm.getLatestVersion(packageId, true);
            String date = null;
            for (PackageInfo t : list) {
              if (!t.getVersion().contains("-")) {
                lver = t.getVersion();
              }
            }
            if (lver != null && !"current".equals(lver) && !"current".equals(version) && !VersionUtilities.versionMatches(version, lver) && isMoreThanXMonthsAgo(npm.dateAsLocalDate(), DATE_WARNING_CUTOFF)) {
              warning(frame, errors, "2025-03-06", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), false, I18nConstants.IG_DEPENDENCY_VERSION_WARNING_OLD, packageId+"#"+version, lver, npm.dateAsLocalDate().toString());            
            }
          } catch (org.hl7.fhir.validation.instance.utils.BoundedSizeList.BoundsExceededException e) {
            throw e;
          } catch (Exception e) {
          }
        }
      }
    } catch (org.hl7.fhir.validation.instance.utils.BoundedSizeList.BoundsExceededException e) {
      // the limit on the number of messages was reached: InstanceValidator.validate handles this
      throw e;
    } catch (Exception e) {
      warning(frame, errors, "2024-06-13", IssueType.BUSINESSRULE, dependency.line(), dependency.col(), stack.getLiteralPath(), version != null, I18nConstants.IG_DEPENDENCY_EXCEPTION, e.getMessage());
    }
    return ok;
  }

  /**
   * The package's versions from the first of the package cache manager's servers (the ones configured
   * in fhir-settings.json, then the defaults unless they're ignored) that has any. A server that doesn't know the
   * package, or can't be reached, has none (PackageClient.getVersions logs why, and returns an empty list)
   */
  private List<PackageInfo> getVersionsFromServers(ValidationFrame frame, FilesystemPackageCacheManager pcm, String packageId) throws IOException {
    for (PackageServer server : pcm.getPackageServers()) {
      List<PackageInfo> versions = new PackageClient(server, registryAnswers(frame)).getVersions(packageId);
      if (!versions.isEmpty()) {
        return versions;
      }
    }
    return new ArrayList<>();
  }

  private @Nonnull String getVersionSuffix() {
    // This is a workaround for the fact that R6 is not fully defined at this time.
    String version = context.getFHIRVersion();
    if (version.startsWith("6.")) {
      version = "5.0.0";
    }
    return VersionUtilities.getNameForVersion(version).toLowerCase();
  }

  public static boolean isMoreThanXMonthsAgo(LocalDate date, int months) {
    LocalDate today = LocalDate.now();
    LocalDate thresholdDate = today.minusMonths(months);
    return date.isBefore(thresholdDate);
  }
}