package org.hl7.fhir.validation;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.r5.Constants;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ResourceValidationTests {

  private static IWorkerContext ctxt;
  private static ValidationEngine engine;
  private static InstanceValidator val;
  private static ValidatorSettings settings;

  @AfterAll
  static void tearDownClass() {
    // Only the first new answer in each cache file is written straight away. The rest wait to be saved, and are lost
    // when the engine is dropped - so without this, each run adds one more entry to each file
    if (engine != null) {
      engine.saveTerminologyCache();
    }
    // Release the per-class engine (a full r5 context) so it doesn't stay resident for the
    // rest of the module's single reused test JVM.
    engine = null;
    ctxt = null;
    val = null;
    System.gc();
  }


  private List<ValidationMessage> runTest(String filename) throws IOException, FileNotFoundException, Exception {
    TestingUtilities.injectCorePackageLoader();
    if (val == null) {
      ctxt = TestingUtilities.getSharedWorkerContext();
      engine = TestUtilities.getValidationEngine("hl7.fhir.r5.core#5.0.0", FhirSettings.getTxFhirDevelopment(), null, FhirPublication.R5, true, "5.0.0", false, Constants.THO_WORKING_VERSION, Constants.EXTENSIONS_WORKING_VERSION);
      val = engine.getValidator(null);
      settings = engine.getValidatorSettings();
      settings.setDebug(false);
    }
    List<ValidationMessage> errors = new ArrayList<>();
    Resource res = (Resource) new XmlParser(ModelContext.fullCoreContext()).parse(TestingUtilities.loadTestResourceStream("r5", filename));
    val.validate(new ValidationFrame(settings, new ValidatorSession(), val, errors), res);
    Assertions.assertNotNull(errors);
    return errors;
  }


  @Test
  public void testObservation() throws Exception {
    runTest("observation-example.xml");
  }

  @Test
  public void testPatient() throws Exception {
    runTest("patient-example.xml");
  }

  @Test
  public void testPatientGlossy() throws Exception {
    runTest("patient-glossy-example.xml");
  }

  @Test
  public void testPatientPeriod() throws Exception {
    runTest("patient-example-period.xml");
  }

  @Test
  public void testPatientXds() throws Exception {
    runTest("patient-example-xds.xml");
  }

  @Test
  public void testQuestionnaire() throws Exception {
    runTest("questionnaire-example.xml");
  }

  @Test
  public void testQuestionnaireLifelines() throws Exception {
    runTest("questionnaire-example-f201-lifelines.xml");
  }

  @Test
  public void testValueSet() throws Exception {
    runTest("valueset-example-expansion.xml");
  }
  
  @Test
  public void testParameters() throws Exception {
    runTest("parameters-example.xml");
  }

  @Test
  public void testParametersTypes() throws Exception {
    runTest("parameters-example-types.xml");
  }

  @Test
  public void testObservation2() throws Exception {
    runTest("observation-example-20minute-apgar-score.xml");
  }

  @Test
  public void testDispense() throws Exception {
    runTest("medicationdispenseexample8.xml");
  }

  @Test
  public void testDispense2() throws Exception {
    runTest("medicationdispense8.xml");
  }


  @Test
  public void testList() throws Exception {
    runTest("list-example-long.xml");
  }

  @Test
  public void testCondition() throws Exception {
    runTest("condition-example.xml");
  }


  @Test
  public void testCodesystem() throws Exception {
    runTest("codesystem-example.xml");
  }

}