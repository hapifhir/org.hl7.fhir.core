package org.hl7.fhir.test;

import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A type check records what it found on the parsed expression's nodes, for use afterwards. A parsed expression can be
 * checked more than once (and on more than one thread at once), so the first check's types are kept
 */
class FHIRPathNodeTypesTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws Exception {
    fp = new FHIRPathEngine(new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext()));
  }

  @Test
  void theFirstChecksTypesAreKept() {
    ExpressionNode node = fp.parse("name");
    Assertions.assertNull(node.getTypes());

    fp.check(null, "Patient", "Patient", "Patient", node);
    TypeDetails first = node.getTypes();
    Assertions.assertTrue(first.hasType("HumanName"), first.describe());

    // Organization.name is a string: checking again doesn't change what the node has
    TypeDetails again = fp.check(null, "Organization", "Organization", "Organization", node);
    Assertions.assertTrue(again.hasType("string"), again.describe());
    Assertions.assertSame(first, node.getTypes());
    Assertions.assertTrue(node.getTypes().hasType("HumanName"), node.getTypes().describe());
  }

  @Test
  void theNodesTypesAreNotChangedByWhatTheCheckReturns() {
    ExpressionNode node = fp.parse("name");
    TypeDetails result = fp.check(null, "Patient", "Patient", "Patient", node);
    result.addType("string");
    Assertions.assertFalse(node.getTypes().hasType("string"), node.getTypes().describe());
  }
}
