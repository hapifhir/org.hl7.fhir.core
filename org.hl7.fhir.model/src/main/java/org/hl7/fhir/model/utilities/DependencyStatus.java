package org.hl7.fhir.model.utilities;

import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.utilities.StandardsStatus;
import org.hl7.fhir.utilities.validation.ValidationOptions;

/**
 * Where a canonical resource is in its life, for deciding what is said when other content depends on it (the validator's
 * checks on the definitions an instance or a profile uses, and the terminology engine's on the value sets and code
 * systems a request uses). The standards status (withdrawn, deprecated) is looked at before the publication status
 * (retired, draft).
 * <p>
 * What depends on the resource isn't always known (an instance isn't a canonical resource; a request names a value
 * set directly). What to say then differs between the places this is used, so it's left to each of them
 */
public enum DependencyStatus {
  ACTIVE, DRAFT, DEPRECATED, WITHDRAWN, RETIRED;

  public static DependencyStatus of(CanonicalResource cr) {
    StandardsStatus standardsStatus = ExtensionUtilities.getStandardsStatus(cr);
    if (standardsStatus == StandardsStatus.WITHDRAWN) {
      return WITHDRAWN;
    } else if (standardsStatus == StandardsStatus.DEPRECATED) {
      return DEPRECATED;
    } else if (cr.getStatus() == PublicationStatus.RETIRED) {
      return RETIRED;
    } else if (cr.getStatus() == PublicationStatus.DRAFT || (standardsStatus == StandardsStatus.DRAFT && !isCrossVersionDraft(cr))) {
      return DRAFT;
    } else {
      return ACTIVE;
    }
  }

  /**
   * The extensions packages for the other versions (hl7.fhir.uv.extensions.r4 etc) mark every extension that had to be
   * changed for that version as draft, with the reason "Extensions that have been modified for R{X} are still draft
   * while real-world experience is collected". That says nothing anyone can act on, so that draft is ignored (the
   * extension's publication status still counts)
   */
  private static boolean isCrossVersionDraft(CanonicalResource cr) {
    for (Extension ext : cr.getExtensionsByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON)) {
      if (isCrossVersionDraftReason(ext)) {
        return true;
      }
    }
    // the reason can also be inside the standards status extension
    for (Extension ss : cr.getExtensionsByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS)) {
      Extension ext = ss.hasValue() ? ss.getValue().getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON) : null;
      if (ext != null && isCrossVersionDraftReason(ext)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isCrossVersionDraftReason(Extension ext) {
    String reason = ext.hasValue() ? ext.getValue().primitiveValue() : null;
    if (reason == null) {
      return false;
    }
    String start = "Extensions that have been modified for R";
    String end = " are still draft while real-world experience is collected";
    reason = reason.trim();
    if (!reason.startsWith(start) || !reason.endsWith(end) || reason.length() <= start.length() + end.length()) {
      return false;
    }
    String version = reason.substring(start.length(), reason.length() - end.length());
    for (char c : version.toCharArray()) {
      if (!Character.isLetterOrDigit(c)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether content with this status can depend on content with the target's status, without comment:
   * <ul>
   *   <li>draft content can depend on draft and active content</li>
   *   <li>active content can depend on active content</li>
   *   <li>withdrawn or retired content can depend on anything</li>
   *   <li>deprecated content can depend on anything but draft, withdrawn or retired content</li>
   * </ul>
   */
  public boolean canDependOn(DependencyStatus target) {
    switch (this) {
    case WITHDRAWN:
    case RETIRED:
      return true;
    case DEPRECATED:
      return target == ACTIVE || target == DEPRECATED;
    case DRAFT:
      return target == ACTIVE || target == DRAFT;
    default:
      return target == ACTIVE;
    }
  }

  /**
   * Whether content with this status is past caring about what it depends on being experimental: only experimental
   * content can depend on experimental content, unless it is deprecated, withdrawn or retired itself
   */
  public boolean isEnded() {
    return this == DEPRECATED || this == WITHDRAWN || this == RETIRED;
  }

  /**
   * Whether the resource comes from a package whose draft resources the options say not to report as draft
   * (ValidationOptions.suppressedDraftPackages). A resource that doesn't come from a package is always reported, as
   * is everything when there are no options
   */
  public static boolean isDraftSuppressed(CanonicalResource resource, ValidationOptions options) {
    PackageInformation pi = resource.getSourcePackage();
    return pi != null && options != null && options.isDraftSuppressed(pi.getId(), pi.getVersion());
  }
}
