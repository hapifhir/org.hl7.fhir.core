package org.hl7.fhir.validation.instance;

import lombok.Getter;
import org.hl7.fhir.services.elementmodel.Element;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Shows progress on the console while a resource is validated: a heading, a dot for every 2% of its elements, and a
 * closing bar.
 * <p>
 * This is for one validation at a time. Each validation writes to the console as it goes, so if two threads
 * validate at once with progress on, their output is mixed together. It isn't buffered, because progress that only
 * appears when the validation finishes is no use. An application that validates on more than one thread leaves
 * progress off (ValidatorSettings.logProgress)
 */
@SuppressWarnings("checkstyle:systemout")
public class ResourcePercentageLogger {

  private final Logger logger;
  private final int total;
  /**
   * whether this logger does anything: progress is wanted for the call, and logging isn't suppressed. If not, it never touches an Element
   */
  private final boolean active;
  private final String fhirType;

  private static volatile boolean loggingSuppressed;
  private int last;
  private int current;
  private final boolean log;
  @Getter
  private final String url;

  /**
   * The elements that have been counted. An element is validated more than once (against its type, then against
   * what the profile says about it, and once more for each further profile), and it only counts once. The
   * record is kept here, not on the element, so the logger never writes to what is being validated. It is only
   * filled when progress is being logged. A logger belongs to one validation, so only one thread uses it.
   */
  private final Set<Element> seen;

  /**
   * @param total the number of elements inside the resource that is being validated (the resource itself is added here)
   */
  public ResourcePercentageLogger(Logger logger, int total, String fhirType, String url, boolean log) {
    this.logger = logger;
    this.active = log && !loggingSuppressed;
    this.total = total + 1;
    this.fhirType = fhirType;
    last = 0;
    this.log = log;
    this.url = url;
    this.seen = active ? Collections.newSetFromMap(new IdentityHashMap<>()) : null;
  }

  public void done() {
    // if no element was counted, nothing was said: the resource had already been validated against the profile,
    // and the answer was used again
    if (active && current > 0) {
      System.out.println("|");
      this.logger.debug("Done validating " + fhirType + " against " + url);
    }
  }

  public void seeElement(Element e) {
    if (!active || !seen.add(e)) {
      return;
    }
    if (current == 0) {
      // the heading waits for the first element, so that it isn't printed when there turns out to be nothing to do
      String startString = "Validate " + fhirType + " against " + url;
      System.out.print(startString);
      this.logger.debug(startString);
    }
    current++;
    int pct = total == 0 ? 0 : (current * 100) / total;
    if (pct >= last + 2) {
      while (last + 2 <= pct) {
        if (log) {
          System.out.print(".");
        }
        last = last + 2;
        if (last % 20 == 0) {
          if (log) {
            System.out.print("" + last);
            logger.debug(last + "% complete");
          }
        }
      }
    }
  }

  private static final ResourcePercentageLogger UNTRACKED = new ResourcePercentageLogger(null, 0, null, null, false);

  /**
   * @return a logger that does nothing, for when validation goes on to a resource that isn't part of the one
   *   that progress is being reported for (the target of a reference). It has no state, so everything shares it
   */
  public static ResourcePercentageLogger untracked() {
    return UNTRACKED;
  }

  public static boolean isLoggingSuppressed() {
    return loggingSuppressed;
  }

  public static void setLoggingSuppressed(boolean loggingSuppressed) {
    ResourcePercentageLogger.loggingSuppressed = loggingSuppressed;
  }

}
