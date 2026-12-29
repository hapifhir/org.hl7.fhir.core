package org.hl7.fhir.validation.service.renderers;

import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.OperationOutcome.IssueSeverity;
import org.hl7.fhir.model.core.OperationOutcome.IssueType;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the output styles write for messages and paths that have the characters the styles use themselves
 */
class RendererOutputTests {

  private OperationOutcome outcome(String path, String text) {
    OperationOutcome oo = new OperationOutcome();
    ExtensionUtilities.addStringExtension(oo, ExtensionDefinitions.EXT_OO_FILE, "patient.json");
    OperationOutcome.OperationOutcomeIssueComponent issue = oo.addIssue();
    issue.setSeverity(IssueSeverity.ERROR);
    issue.setCode(IssueType.INVALID);
    issue.getDetails().setText(text);
    issue.addExpression(path);
    return oo;
  }

  private String render(ValidationOutputRenderer renderer, OperationOutcome oo) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream dst = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    renderer.setOutput(dst);
    renderer.start(false);
    renderer.render(oo);
    dst.flush();
    return bytes.toString(StandardCharsets.UTF_8);
  }

  @Test
  void csvDoublesAQuotationMarkInTheMessage() throws IOException {
    String out = render(new CSVRenderer(), outcome("Patient.name[0]", "The value \"x\" is not valid"));
    String[] lines = out.split("\\R");
    assertEquals("file, line, col, level, message", lines[0]);
    assertTrue(lines[1].endsWith("\"The value \"\"x\"\" is not valid\""), lines[1]);
  }

  // an issue from a terminology server, for one, has no message id
  @Test
  void anIssueWithNoMessageIdGetsNoIdSuffix() throws IOException {
    ESLintCompactRenderer eslint = new ESLintCompactRenderer();
    eslint.setShowMessageIds(true);
    assertTrue(render(eslint, outcome("Patient.name[0]", "Not valid")).trim().endsWith("Error - Not valid"));
    CompactRenderer compact = new CompactRenderer(false);
    compact.setShowMessageIds(true);
    String compactOut = render(compact, outcome("Patient.name[0]", "Not valid"));
    assertTrue(compactOut.contains("Error - Not valid") && !compactOut.contains("Not valid {"), compactOut);

    OperationOutcome withId = outcome("Patient.name[0]", "Not valid");
    withId.getIssueList().get(0).addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new org.hl7.fhir.model.core.StringType("SOME_MESSAGE_ID"));
    assertTrue(render(eslint, withId).trim().endsWith("Error - Not valid (SOME_MESSAGE_ID)"));
  }

  @Test
  void compactKeepsAPathThatHasAPipeInIt() throws IOException {
    String path = "Patient.extension('http://example.org/a|1.0').value";
    String out = render(new CompactRenderer(false), outcome(path, "Not valid"));
    assertTrue(out.contains("] " + path + ": "), out);
  }
}
