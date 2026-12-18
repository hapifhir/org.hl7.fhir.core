package org.hl7.fhir.validation.service;

import org.hl7.fhir.validation.instance.advisor.TextDrivenPolicyAdvisor;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisabledValidationPolicyAdvisorTests {

  @Test
  void advisorFileCanBeChainedOntoDisabledAdvisor() throws IOException {
    // this is how ValidationService adds an advisor file with -disable-default-resource-fetcher
    DisabledValidationPolicyAdvisor advisor = new DisabledValidationPolicyAdvisor();
    advisor.setPolicyAdvisor(new TextDrivenPolicyAdvisor(advisor.getPolicyAdvisor(), "advisor.txt", "- Test_Message_Id@Patient.name"));

    assertTrue(advisor.isSuppressMessageId("Patient.name", "Test_Message_Id", new Object[0]));
    assertFalse(advisor.isSuppressMessageId("Patient.name", "Other_Message_Id", new Object[0]));
  }
}
