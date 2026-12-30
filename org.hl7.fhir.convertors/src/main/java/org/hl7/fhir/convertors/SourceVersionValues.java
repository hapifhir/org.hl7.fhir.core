package org.hl7.fhir.convertors;

import org.hl7.fhir.utilities.SourceVersionValue;
import org.hl7.fhir.utilities.UserDataNames;

import java.io.IOException;

/**
 * Keeps the original of a value with the value it is converted to (see {@link SourceVersionValue}), for the fixed
 * values and patterns in profiles: the validator compares those with content that is still in the version it was
 * written in. Only for complex types - a primitive is the same text in every version - and not for the types that
 * the validator never uses the original for (see {@link SourceVersionValue#isKeptFor(String)}).
 * <p>
 * DSTU2, DSTU 2016May and STU3 are converted to R5, and then to R6. The original is kept with the R5 value, and
 * when that is converted to R6 the original it already has is passed on, not replaced by the R5 form.
 */
public class SourceVersionValues {

  private SourceVersionValues() {
    // static only
  }

  public static void keep(org.hl7.fhir.dstu2.model.Type src, org.hl7.fhir.r5.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("1.0", src.fhirType(), new org.hl7.fhir.dstu2.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // then there's no original to compare with, and the converted value is used, as it always was
      }
    }
  }

  public static void keep(org.hl7.fhir.dstu2016may.model.Type src, org.hl7.fhir.r5.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("1.4", src.fhirType(), new org.hl7.fhir.dstu2016may.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // as above
      }
    }
  }

  public static void keep(org.hl7.fhir.dstu3.model.Type src, org.hl7.fhir.r5.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("3.0", src.fhirType(), new org.hl7.fhir.dstu3.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // as above
      }
    }
  }

  public static void keep(org.hl7.fhir.r4.model.Type src, org.hl7.fhir.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("4.0", src.fhirType(), new org.hl7.fhir.r4.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // as above
      }
    }
  }

  public static void keep(org.hl7.fhir.r4b.model.DataType src, org.hl7.fhir.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("4.3", src.fhirType(), new org.hl7.fhir.r4b.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // as above
      }
    }
  }

  /**
   * R5 to R6: if the R5 value was itself converted from an earlier version, the original it has is passed on
   */
  public static void keep(org.hl7.fhir.r5.model.DataType src, org.hl7.fhir.model.Base tgt) {
    if (src != null && tgt != null && !src.isPrimitive() && SourceVersionValue.isKeptFor(src.fhirType())) {
      if (src.getUserData(UserDataNames.SOURCE_VERSION_VALUE) instanceof SourceVersionValue) {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, src.getUserData(UserDataNames.SOURCE_VERSION_VALUE));
        return;
      }
      try {
        tgt.setUserData(UserDataNames.SOURCE_VERSION_VALUE, new SourceVersionValue("5.0", src.fhirType(), new org.hl7.fhir.r5.formats.JsonParser().composeString(src, src.fhirType())));
      } catch (IOException e) {
        // as above
      }
    }
  }
}
