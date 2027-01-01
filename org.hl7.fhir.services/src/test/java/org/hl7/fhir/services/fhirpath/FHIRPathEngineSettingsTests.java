package org.hl7.fhir.services.fhirpath;

import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEngineSettings;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.fail;

class FHIRPathEngineSettingsTests {

  /**
   * Every FHIRPathEvaluationFrame copies the settings it's given, so a setting that copy() leaves out is lost to every
   * caller that uses a frame. Each setting is given a value that isn't its default, and the copy must have it
   */
  @Test
  void copyKeepsEverySetting() throws IllegalAccessException {
    FHIRPathEngineSettings settings = new FHIRPathEngineSettings();
    List<Field> fields = settingFields();
    for (Field f : fields) {
      Object value = notTheDefault(f, f.get(settings));
      assertNotEquals(f.get(settings), value, "the test value for " + f.getName() + " is its default");
      f.set(settings, value);
    }
    FHIRPathEngineSettings copy = settings.copy();
    assertNotSame(settings, copy);
    for (Field f : fields) {
      if (f.getType() == ValidationOptions.class) {
        // the copy has options of its own (a frame doesn't share them with the settings it was made from), so
        // they are compared by what they say
        assertNotSame(f.get(settings), f.get(copy), "copy() shares " + f.getName());
        assertEquals(((ValidationOptions) f.get(settings)).toJson(), ((ValidationOptions) f.get(copy)).toJson(), "copy() doesn't copy " + f.getName());
      } else {
        assertEquals(f.get(settings), f.get(copy), "copy() doesn't copy " + f.getName());
      }
    }
  }

  /** a frame has its own copy of the settings: changing them afterwards doesn't change a run that's using the frame */
  @Test
  void aFrameIsNotChangedByLaterChangesToTheSettings() throws ReflectiveOperationException {
    FHIRPathEngineSettings settings = new FHIRPathEngineSettings();
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(settings);
    settings.setAllowDoubleQuotes(true);
    // the frame doesn't hand its settings out
    Field f = FHIRPathEvaluationFrame.class.getDeclaredField("settings");
    f.setAccessible(true);
    FHIRPathEngineSettings frameSettings = (FHIRPathEngineSettings) f.get(frame);
    assertNotSame(settings, frameSettings);
    assertFalse(frameSettings.isAllowDoubleQuotes());
  }

  /** FHIRPath's rule that `as` applies to a single item is relaxed for content from versions before R5 */
  @ParameterizedTest
  @CsvSource({"1.0.2,true", "3.0.2,true", "4.0.1,true", "4.3.0,true", "5.0.0,false", "6.0.0-ballot3,false"})
  void forVersionRelaxesTheAsSingletonRuleBeforeR5(String version, boolean relaxed) {
    assertEquals(relaxed, FHIRPathEngineSettings.forVersion(version).isDoNotEnforceAsSingletonRule());
  }

  private static List<Field> settingFields() {
    List<Field> res = new ArrayList<>();
    for (Field f : FHIRPathEngineSettings.class.getDeclaredFields()) {
      // the coverage agent adds a static synthetic field
      if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) {
        f.setAccessible(true);
        res.add(f);
      }
    }
    return res;
  }

  /** a value for the setting that isn't the one it has. A setting of a new type needs a case here */
  private static Object notTheDefault(Field f, Object current) {
    Class<?> type = f.getType();
    if (type == boolean.class) {
      return !((Boolean) current);
    } else if (type == long.class) {
      return ((Long) current) + 1;
    } else if (type == int.class) {
      return ((Integer) current) + 1;
    } else if (type == String.class) {
      return current + "-changed";
    } else if (type == ValidationOptions.class) {
      return new ValidationOptions(FhirPublication.R4);
    } else {
      fail("No test value for the setting " + f.getName() + " (" + type.getName() + "): add one to notTheDefault");
      return null;
    }
  }
}
