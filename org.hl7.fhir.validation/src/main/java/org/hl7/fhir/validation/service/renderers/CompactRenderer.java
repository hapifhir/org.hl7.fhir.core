package org.hl7.fhir.validation.service.renderers;

import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CompactRenderer extends ValidationOutputRenderer {

  private boolean split;
  private File dir;

  public CompactRenderer(boolean split) {
    super();
    this.split = split;
  }

  @Override
  public void render(OperationOutcome op) throws IOException {
    if (split) {
      File file = ManagedFileAccess.file(Utilities.path(dir.getAbsolutePath(), FileUtilities.changeFileExt(tail(ExtensionUtilities.readStringExtension(op, ExtensionDefinitions.EXT_OO_FILE)), ".txt")));
      if (nothingToReport(op)) {
        if (file.exists()) {
          file.delete();
        }
      } else {
        PrintStream dstF = new PrintStream(ManagedFileAccess.outStream(file));
        render(dstF, op);
        dstF.close();
      }
    } else {
      render(dst, op);
    }
  }

  /**
   * true if all the issues are informational messages (such as 'All OK'). OperationOutcome.isSuccess()
   * is not used here because it decides at the first issue, and so misses errors after an information message
   */
  private boolean nothingToReport(OperationOutcome op) {
    for (OperationOutcome.OperationOutcomeIssueComponent issue : op.getIssueList()) {
      if (!issue.hasSeverity() || issue.isWarningOrMore() || issue.getCode() != OperationOutcome.IssueType.INFORMATIONAL) {
        return false;
      }
    }
    return true;
  }

  private void render(PrintStream d, OperationOutcome op) throws IOException {
    if (split) {
      d.println(ManagedFileAccess.file(ExtensionUtilities.readStringExtension(op, ExtensionDefinitions.EXT_OO_FILE)).getName()+" "+getRunDate()+":");
    } else {
      d.println();
      d.println("----------------------------------------------------------------------------------");
      d.println(ExtensionUtilities.readStringExtension(op, ExtensionDefinitions.EXT_OO_FILE)+" "+getRunDate());
    }
    // each entry is the sort key and the text to print. They are kept apart because the path, which is in both, can contain any character
    List<String[]> lines = new ArrayList<>();
    for (OperationOutcome.OperationOutcomeIssueComponent issue : op.getIssueList()) {
      String path = issue.hasExpression() ? issue.getExpressionList().get(0).asStringValue() : "n/a";
      int line = ExtensionUtilities.readIntegerExtension(issue, ExtensionDefinitions.EXT_ISSUE_LINE, -1);
      int col = ExtensionUtilities.readIntegerExtension(issue, ExtensionDefinitions.EXT_ISSUE_COL, -1);
      String text = "["+Integer.toString(line) + ", " + Integer.toString(col)+"] "+path+": "+issue.getSeverity().getDisplay()+" - "+issue.getDetails().getText()+
      renderMessageId(issue);
      lines.add(new String[] { Utilities.padLeft(Integer.toString(line), '0', 8) + ":" + Utilities.padLeft(Integer.toString(col), '0', 8)+":"+
      path+"|"+text, text });
    }
    Collections.sort(lines, (l1, l2) -> l1[0].compareTo(l2[0]));
    for (String[] s : lines) {
      d.println(s[1]);
    }
    if (split) {
    } else {
      d.println();
    }
  }

  private String tail(String n) {
    return n.contains(File.separator) ? n.substring(n.lastIndexOf(File.separator)+1) : n;
  }

  @Override
  public boolean isSingleFile() {
    return !split;
  }

  @Override
  public String getStyleCode() {
    return split ? "compact-split" : "compact";
  }

  @Override
  public void setFolder(File dir) {
    this.dir = dir;
  }

}
