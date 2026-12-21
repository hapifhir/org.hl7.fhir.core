package org.hl7.fhir.utilities.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ValidationOptions.toJson() is the terminology cache key: options that give the same results give the same key
 */
class ValidationOptionsTests {

  private static ValidationOptions withSuppressed(String... packages) {
    ValidationOptions o = new ValidationOptions();
    for (String p : packages) {
      o.getSuppressedDraftPackages().add(p);
    }
    return o;
  }

  @Test
  void suppressedDraftPackagesInAnyOrderGiveTheSameKey() {
    assertEquals(withSuppressed("hl7.fhir.uv.a", "hl7.fhir.uv.b#1.0.0").toJson(),
      withSuppressed("hl7.fhir.uv.b#1.0.0", "hl7.fhir.uv.a").toJson());
  }

  @Test
  void duplicateSuppressedDraftPackagesGiveTheSameKey() {
    assertEquals(withSuppressed("hl7.fhir.uv.a", "hl7.fhir.uv.b").toJson(),
      withSuppressed("hl7.fhir.uv.a", "hl7.fhir.uv.b", "hl7.fhir.uv.a").toJson());
  }

  @Test
  void differentSuppressedDraftPackagesGiveDifferentKeys() {
    assertNotEquals(withSuppressed("hl7.fhir.uv.a").toJson(), withSuppressed("hl7.fhir.uv.b").toJson());
    assertNotEquals(withSuppressed().toJson(), withSuppressed("hl7.fhir.uv.a").toJson());
    assertFalse(withSuppressed().toJson().contains("suppressedDraftPackages"));
  }

  @Test
  void exampleIsInTheKeyAndIsntExampleContent() {
    ValidationOptions example = new ValidationOptions();
    example.setExample(true);
    assertNotEquals(new ValidationOptions().toJson(), example.toJson());
    assertTrue(example.toJson().contains("\"example\""));
    assertFalse(example.toJson().contains("exampleOK"), "example isn't checkCodeSystemExampleContent");
    assertFalse(example.isCheckCodeSystemExampleContent());
  }

  @ParameterizedTest(name = "{0} covers {1}#{2}: {3}")
  @CsvSource({
    // a package id covers the package, and its FHIR version specific copies
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions, 5.2.0, true",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.r4, 5.2.0, true",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.r4b, 5.2.0, true",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.r5, 5.2.0, true",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.r2, 5.2.0, true",
    // but not other packages whose id starts the same way
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.other, 5.2.0, false",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensions.r7, 5.2.0, false",
    "hl7.fhir.uv.extensions, hl7.fhir.uv.extensionsr4, 5.2.0, false",
    "hl7.fhir.uv.ext, hl7.fhir.uv.extensions, 5.2.0, false",
    // a version specific copy only covers itself
    "hl7.fhir.uv.extensions.r4, hl7.fhir.uv.extensions, 5.2.0, false",
    "hl7.fhir.uv.extensions.r4, hl7.fhir.uv.extensions.r4, 5.2.0, true",
    // #version: the version must match, for the copies too
    "hl7.fhir.uv.extensions#5.2.0, hl7.fhir.uv.extensions, 5.2.0, true",
    "hl7.fhir.uv.extensions#5.2.0, hl7.fhir.uv.extensions.r4, 5.2.0, true",
    "hl7.fhir.uv.extensions#5.2.0, hl7.fhir.uv.extensions.r4, 5.1.0, false",
    "hl7.fhir.uv.extensions#5.2.0, hl7.fhir.uv.extensions.r5.other, 5.2.0, false"
  })
  void isDraftSuppressed(String suppressed, String packageId, String version, boolean expected) {
    assertEquals(expected, withSuppressed(suppressed).isDraftSuppressed(packageId, version));
  }

  @Test
  void aResourceNotFromAPackageIsntSuppressed() {
    assertFalse(withSuppressed("hl7.fhir.uv.extensions").isDraftSuppressed(null, null));
  }

  @Test
  void copyKeepsTheKey() {
    ValidationOptions o = withSuppressed("hl7.fhir.uv.b", "hl7.fhir.uv.a");
    o.setExample(true);
    ValidationOptions copy = o.copy();
    assertEquals(o.toJson(), copy.toJson());
    copy.getSuppressedDraftPackages().add("hl7.fhir.uv.c");
    assertEquals(2, o.getSuppressedDraftPackages().size(), "the copy has its own list");
  }
}
