package org.hl7.fhir.validation.tests;

import com.google.gson.JsonObject;
import org.junit.runners.Parameterized.Parameters;

import java.io.IOException;

/**
 * The validator test cases for the advisor framework (documentation/advisor-framework.md): files that tell the
 * validator which messages to suppress, and which validation to run.
 *
 * They are in fhir-test-cases, in validator/advisor-manifest.json: a manifest of their own, because the advisor
 * framework is a feature of this validator, and other validators that run the tests in validator/manifest.json are
 * not expected to run these. The format of the manifest is the same, so the tests run just as ValidationTests
 * runs its own
 */
public class AdvisorValidationTests extends ValidationTests {

  @Parameters(name = "{0} (#{index})")
  public static Iterable<Object[]> data() throws IOException {
    return loadManifest("advisor-manifest.json");
  }

  public AdvisorValidationTests(String name, JsonObject content, String suite, String suiteVersion) throws IOException {
    super(name, content, suite, suiteVersion);
  }
}
