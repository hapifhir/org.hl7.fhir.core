package org.hl7.fhir.validation.instance.advisor;

import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A rule for suppressing a message that can't be evaluated is refused when it is added, not when the first message
 * with its id turns up in the middle of a validation
 */
class RulesDrivenPolicyAdvisorRuleTests {

  private RulesDrivenPolicyAdvisor advisor() {
    return new RulesDrivenPolicyAdvisor(ReferenceValidationPolicy.IGNORE, new HashSet<>());
  }

  @ParameterizedTest
  @ValueSource(strings = { "...", "." })
  void aRuleThatCannotBeEvaluatedIsRefused(String path) {
    RulesDrivenPolicyAdvisor advisor = advisor();
    assertThrows(IllegalArgumentException.class, () -> advisor.addSuppressMessageRule("MSG_ID", path));
  }

  @Test
  void aNullPathIsRefused() {
    RulesDrivenPolicyAdvisor advisor = advisor();
    assertThrows(IllegalArgumentException.class, () -> advisor.addSuppressMessageRule("MSG_ID", null));
  }

  @ParameterizedTest
  @ValueSource(strings = { "Patient.name", "Patient.**.given", "" })
  void aRuleThatCanBeEvaluatedIsAccepted(String path) {
    RulesDrivenPolicyAdvisor advisor = advisor();
    assertDoesNotThrow(() -> advisor.addSuppressMessageRule("MSG_ID", path));
  }
}
