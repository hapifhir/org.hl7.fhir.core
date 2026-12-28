package org.hl7.fhir.validation.instance;

import lombok.Getter;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.utilities.DebugUtilities;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicInteger;

@SuppressWarnings("checkstyle:systemout")
public class ResourcePercentageLogger {

  private final Logger logger;
  private final int total;
  /**
   * whether this logger does anything: progress is wanted for the call, and logging isn't suppressed. If not, it never touches an Element
   */
  private final boolean active;
  private final String fhirType;

  private static boolean loggingSuppressed;
  private int last;
  private int current;
  private final boolean log;
  @Getter
  private final String url;

  /**
   * @param resource the resource that is being validated. Its elements are only counted (and, as they're validated,
   *                 marked as counted) if progress is being logged
   */
  public ResourcePercentageLogger(Logger logger, int total, String fhirType, String url, boolean log) {
    this.logger = logger;
    this.active = log && !loggingSuppressed;
    this.total = total;
    this.fhirType = fhirType;
    last = 0;
    this.log = log;
    this.url = url;
    if (active) {
      String startString = "Validate " + fhirType + " against " + url;
      System.out.print(startString);
      this.logger.debug(startString);
    }
  }

  public void done() {
    if (active) {
      System.out.println("|");
      this.logger.debug("Done validating " + fhirType + " against " + url);
    }
  }

  public void seeElement(Element e) {
    if (!active) {
      return;
    }
    current++;
    int pct = total == 0 ? 0 : (current * 100) / total;
    if (pct > last + 2) {
      while (last + 2 < pct) {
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

  public static boolean isLoggingSuppressed() {
    return loggingSuppressed;
  }

  public static void setLoggingSuppressed(boolean loggingSuppressed) {
    ResourcePercentageLogger.loggingSuppressed = loggingSuppressed;
  }

  /**
   * Some branches are not tracked - this is the easiest way to do that.
   * @return
   */
  public ResourcePercentageLogger noTrack() {
    return new ResourcePercentageLogger(null, 0, null, null, false);
  }

  public ResourcePercentageLogger checkTrack(boolean track) {
    if (track) {
      return this;
    } else {
      return noTrack();
    }
  }

}
