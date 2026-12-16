package org.hl7.fhir.validation.codegen;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;

public class Configuration {
  public static final SimpleDateFormat DATE_FORMAT() {
    return new SimpleDateFormat("EEE, MMM d, yyyy HH:mmZ", new Locale("en", "US"));
  }
  private String license;
  private String targetVersion = "r5"; // the model generated against: "r5" (org.hl7.fhir.r5) or "r6" (org.hl7.fhir.model)
  private IniFile ini;


  private Map<String, String> adornments = new HashMap<>();

  public String getTargetVersion() {
    return targetVersion;
  }

  public void setTargetVersion(String targetVersion) {
    this.targetVersion = targetVersion;
  }

  public boolean isR6() {
    return "r6".equals(targetVersion);
  }
  
  public Configuration(String path) throws IOException {
    license = readTemplateAndNormalizeLineEndings(Utilities.path(path, "license.txt"));
    ini = new IniFile(Utilities.path(path, "configuration.ini"));
    for (File jfn : ManagedFileAccess.file(path).listFiles()) {
      if (jfn.getName().endsWith(".java")) {
        adornments.put(FileUtilities.changeFileExt(jfn.getName(), ""), readTemplateAndNormalizeLineEndings(jfn.getAbsolutePath()));
      }
    }
  }
  

  /**
   * Reads a template with LF line endings, because templates are copied into the generated code as they
   * are and the generated code uses LF. CRLF and lone CR line endings both become LF.
   */
  private static String readTemplateAndNormalizeLineEndings(String path) throws IOException {
    return FileUtilities.fileToString(path).replace("\r\n", "\n").replace('\r', '\n');
  }

  public String getLicense() {
    return license;
  }
  
  public Map<String, String> getAdornments() {
    return adornments;
  }


  public IniFile getIni() {
    return ini;
  }
    
             
}