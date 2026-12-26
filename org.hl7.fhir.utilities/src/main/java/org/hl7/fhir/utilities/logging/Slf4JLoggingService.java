package org.hl7.fhir.utilities.logging;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;
import org.slf4j.event.Level;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

@RequiredArgsConstructor

public class Slf4JLoggingService implements org.hl7.fhir.utilities.logging.ILoggingService {

  private final Logger logger;

  // filled once, when the class is loaded, and not changed after that: it's read from any thread
  static final Map<LogCategory, Marker> markers = buildMarkers();

  private static Map<LogCategory, Marker> buildMarkers() {
    Map<LogCategory, Marker> res = new EnumMap<>(LogCategory.class);
    for (LogCategory c : LogCategory.values()) {
      res.put(c, MarkerFactory.getMarker(c.name().toLowerCase(Locale.ROOT)));
    }
    return Collections.unmodifiableMap(res);
  }

  private static Marker getMarker(LogCategory category) {
    return markers.get(category);
  }

  @Override
  public void logMessage(String message) {
    logger.info(message);
  }

  @Override
  public void logDebugMessage(LogCategory category, String message) {
    logger.atLevel(Level.DEBUG)
      .addMarker(getMarker(category))
      .setMessage(message)
      .log();
  }

}
