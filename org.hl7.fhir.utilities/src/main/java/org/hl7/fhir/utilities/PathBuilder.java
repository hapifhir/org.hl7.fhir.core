package org.hl7.fhir.utilities;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.With;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.settings.FhirSettings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PathBuilder {

  /**
   * By default, the normalized built path must be a child of the first entry of the buildPath arguments. If a
   * different parent is desired, this can be set via <code>withRequiredTarget</code>
   */
  @With
  private final String requiredTarget;

  /**
   * By default, the first entry of the buildPath argument cannot be null or an empty string. Setting this to false will
   * disable this check.
   */
  @With
  private final boolean requireNonNullNonEmptyFirstEntry;

  /**
   * By default, the first entry of the buildPath argument cannot be a root directory (<code>"/", "C:\", etc. </code>. Setting this to false will disable this check.
   */
  @With
  private final boolean requireNonRootFirstEntry;

  /**
   * By default, the normalized built path must be a child of the first entry of the buildPath arguments. Setting this
   * to false will disable this check.
   */
  @With
  private final boolean requirePathIsChildOfTarget;

  /**
   * Returns an instance of PathBuilder with all checks enabled (recommended).
   *
   * @return
   */
  public static PathBuilder getPathBuilder() {
    return new PathBuilder(null, true, true, true);
  }

  /**
   * <p>Builds a path from the passed argument strings. This path will be compatible with the local filesystem.
   * </p>
   *
   * <p>
   * The first entry may start with one of the variables below, which is replaced in the built
   * path. Variables in later entries, and any other text in square brackets, are left as they are.
   * </p>
   *
   * <p>
   * Variables:
   * <ul>
   *  <li><i>[tmp]</i> An available temp directory (<code>c:\temp</code> on Windows if it is
   *  writable, otherwise the FHIR settings temp path, otherwise <code>java.io.tmpdir</code>). It
   *  can be followed by more path, for example <code>[tmp]/work</code>.</li>
   *  <li><i>[user]</i> The OS user directory (<code>user.home</code>). It must be the whole
   *  entry.</li>
   * </ul>
   * </p>
   *
   * <p>
   * This method will run several checks by default to ensure that the built path does not point to unintended areas of
   * the filesystem. If these checks are violated, a RuntimeException will be thrown. If needed in special cases, the
   * behavior of these checks can be modified via the linked fluent constructor methods below.
   * </p>
   *
   * @param args entries with which to construct the filesystem path
   * @throws RuntimeException
   * @return a local filesystem path
   * @throws IOException 
   *
   * @see this#withRequiredTarget(String)
   * @see this#withRequireNonNullNonEmptyFirstEntry(boolean)
   * @see this#withRequireNonRootFirstEntry(boolean)
   * @see this#withRequirePathIsChildOfTarget(boolean)
   */
  public String buildPath(String... args) throws IOException {

    checkNonNullNonEmptyFirstEntry(args);
    checkNonRootFirstEntry(args);

    StringBuilder stringBuilder = new StringBuilder();
    boolean argIsNotEmptyOrNull = false;

    boolean first = true;
    for (String arg : args) {
      if (first && arg == null)
        continue;
      first = false;
      if (!argIsNotEmptyOrNull)
        argIsNotEmptyOrNull = !Utilities.noString(arg);
      else if (!stringBuilder.toString().endsWith(File.separator))
        stringBuilder.append(File.separator);
      String a = arg;
      if (stringBuilder.length() == 0) {
        a = replaceVariables(a);
      }
      a = a.replace("\\", File.separator);
      a = a.replace("/", File.separator);
      if (stringBuilder.length() > 0 && a.startsWith(File.separator))
        a = a.substring(File.separator.length());

      // a .. at the start of the path as a whole (../file.json) stays as it is: there is nothing to go up from yet, and the
      // path is still relative to the current folder. A .. in a later entry goes up, and the check below refuses the
      // path if that leaves the first entry
      while (stringBuilder.length() > 0 && a.startsWith(".." + File.separator)) {
        String p = stringBuilder.substring(0, stringBuilder.length() - 1);
        if (!p.contains(File.separator)) {
          stringBuilder = new StringBuilder();
        } else {
          stringBuilder = new StringBuilder(p.substring(0, p.lastIndexOf(File.separator)) + File.separator);
        }
        a = a.substring(3);
      }
      if ("..".equals(a) && stringBuilder.length() > 0) {
        int i = stringBuilder.substring(0, stringBuilder.length() - 1).lastIndexOf(File.separator);
        stringBuilder = new StringBuilder(stringBuilder.substring(0, i + 1));
      } else
        stringBuilder.append(a);
    }
    checkPathIsChildOfTarget(stringBuilder.toString(), args);
    return stringBuilder.toString();
  }

  private void checkPathIsChildOfTarget(String path, String[] args) throws IOException {
    if (!requirePathIsChildOfTarget) {
      return;
    }

    final String target = requiredTarget != null
      ? requiredTarget
      : args[0];

    if (!Path.of(path).normalize().startsWith(Path.of(replaceVariables(target)).normalize())) {
      throw new RuntimeException("Computed path does not start with first element: " + String.join(", ", args));
    }
  }

  private void checkNonRootFirstEntry(String[] args) {
    if (!requireNonRootFirstEntry) {
      return;
    }
    if (isPathRoot(args[0])) {
      throw new RuntimeException("First entry in file path cannot be root: " + args[0]+", full path = "+String.join(", ", args));
    }
  }

  private void checkNonNullNonEmptyFirstEntry(String[] args) {
    if (!requireNonNullNonEmptyFirstEntry) {
      return;
    }
    if (args[0] == null || Utilities.noString(args[0].trim())) {
      throw new RuntimeException("First entry in file path cannot be null or empty, full path = "+String.join(", ", args));
    }
  }


  private String replaceVariables(String a) throws IOException {
    if ("[tmp]".equals(a)) {
      return getTempDir();
    } else if (a.startsWith("[tmp]")) {
      return getTempDir()+a.substring(5);
    } else if ("[user]".equals(a)) {
      return System.getProperty("user.home");
    }
    return a;
  }

  private String getTempDir() throws IOException {
    if (hasCTempDir()) {
      return Utilities.C_TEMP_DIR;
    } else if (FhirSettings.hasTempPath()) {
      return FhirSettings.getTempPath();
    } else {
      return System.getProperty("java.io.tmpdir");
    }
  }

  protected static boolean hasCTempDir() throws IOException {
    if (!System.getProperty("os.name").toLowerCase().contains("win")) {
      return false;
    }
    // c:\temp is only a candidate: if file access is confined and it isn't one of the allowed folders (e.g. it didn't
    // exist when the confinement was set up, so [tmp] was somewhere else then), it isn't the temp folder now either
    if (!ManagedFileAccess.inAllowedPaths(Utilities.C_TEMP_DIR)) {
      return false;
    }
    File tmp = ManagedFileAccess.file(Utilities.C_TEMP_DIR);
    return tmp.exists() && tmp.isDirectory() && tmp.canWrite();
  }

  protected static boolean isPathRoot(String pathString) {
    boolean actual;
    Path path = Path.of(pathString);
    Path normalizedPath = path.normalize();
    actual = normalizedPath.equals(path.getRoot());
    return actual;
  }
}
