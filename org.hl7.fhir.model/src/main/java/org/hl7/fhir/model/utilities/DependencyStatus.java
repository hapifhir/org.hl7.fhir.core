package org.hl7.fhir.model.utilities;

import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.utilities.StandardsStatus;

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
    } else if (cr.getStatus() == PublicationStatus.DRAFT || standardsStatus == StandardsStatus.DRAFT) {
      return DRAFT;
    } else {
      return ACTIVE;
    }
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
}
