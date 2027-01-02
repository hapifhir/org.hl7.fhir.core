package org.hl7.fhir.validation.instance.advisor;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.json.JsonException;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;

public class TextDrivenPolicyAdvisor extends RulesDrivenPolicyAdvisor {

  public TextDrivenPolicyAdvisor(IValidationPolicyAdvisor base, File source) throws JsonException, IOException {
    super(base);
    load(source);
  }

  public TextDrivenPolicyAdvisor(ReferenceValidationPolicy refpol, File source, Set<String> referencesTo) throws JsonException, IOException {
    super(refpol, referencesTo);
    load(source);
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  public TextDrivenPolicyAdvisor(IValidationPolicyAdvisor base, String filename, String source) throws JsonException, IOException {
    super(base);
    //simple character class split; safe
    String[] lines= source.split("\\R");
    int i = 0;
    for (String line : lines) {
      i++;
      processLine(filename, i, line);
    }
  }

  private void load(File source) throws JsonException, IOException {
    try (BufferedReader reader = new BufferedReader(new FileReader(source))) {
      int i = 0;
      String line = reader.readLine();
      while (line != null) {
        i++;
        processLine(source.getName(), i, line);
        line = reader.readLine();
      }
    }
  }

  private void processLine(String filename, int lineNumber, String line) {
    line = line.trim();
    if (Utilities.noString(line) || line.startsWith("#")) {
      return;
    }
    try {
      if (line.startsWith("-")) {
        processSuppression(stripComment(line.substring(1)).trim());
      } else {
        processRule(line);
      }
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Error in advisor file " + filename + " at line " + lineNumber + ": " + e.getMessage(), e);
    }
  }

  /**
   * A comment starts at a # that follows whitespace. (Not at any #: the message id for an invariant is
   * {profile url}#{key}, and a path given as a regex can contain one too)
   */
  private String stripComment(String s) {
    for (int i = 1; i < s.length(); i++) {
      if (s.charAt(i) == '#' && Character.isWhitespace(s.charAt(i - 1))) {
        return s.substring(0, i);
      }
    }
    return s;
  }

  private void processSuppression(@Nonnull String s) {
    if (s.contains("@")) {
      String id = s.substring(0, s.indexOf("@"));
      String path = s.substring(s.indexOf("@")+1);
      boolean regex = false;
      if (path.startsWith("^")) {
        regex = true;
        path = path.substring(1);
      }
      addSuppressMessageRule(id, path, regex);
    } else {
      addSuppressMessageRule(s);
    }
  }

  /**
   * A rule: {kind} ({filter}={value}, {filter}={value}...): {option} {option}... # comment
   *
   * The filters (and the brackets) are optional. A value that contains a comma, a bracket or a quote, or that starts
   * or ends with a space, is put in double quotes, in which \ escapes a quote or a backslash
   */
  private void processRule(String line) {
    int i = 0;
    while (i < line.length() && !Character.isWhitespace(line.charAt(i)) && line.charAt(i) != '(' && line.charAt(i) != ':') {
      i++;
    }
    String kind = line.substring(0, i);
    List<String> filters = new ArrayList<>();
    i = skipWhitespace(line, i);
    if (i < line.length() && line.charAt(i) == '(') {
      i = skipWhitespace(line, i + 1);
      while (i < line.length() && line.charAt(i) != ')') {
        int eq = line.indexOf('=', i);
        if (eq < 0) {
          throw new IllegalArgumentException("expected {name}={value} in the filters of the " + kind + " rule");
        }
        filters.add(line.substring(i, eq).trim());
        i = skipWhitespace(line, eq + 1);
        StringBuilder value = new StringBuilder();
        if (i < line.length() && line.charAt(i) == '"') {
          i++;
          while (i < line.length() && line.charAt(i) != '"') {
            if (line.charAt(i) == '\\' && i + 1 < line.length() && (line.charAt(i + 1) == '"' || line.charAt(i + 1) == '\\')) {
              i++;
            }
            value.append(line.charAt(i));
            i++;
          }
          if (i == line.length()) {
            throw new IllegalArgumentException("unterminated quoted value in the filters of the " + kind + " rule");
          }
          i++;
          filters.add(value.toString());
        } else {
          while (i < line.length() && line.charAt(i) != ',' && line.charAt(i) != ')') {
            value.append(line.charAt(i));
            i++;
          }
          filters.add(value.toString().trim());
        }
        i = skipWhitespace(line, i);
        if (i < line.length() && line.charAt(i) == ',') {
          i = skipWhitespace(line, i + 1);
        } else if (i < line.length() && line.charAt(i) != ')') {
          throw new IllegalArgumentException("expected ',' or ')' after the value of the filter '" + filters.get(filters.size() - 2) + "' of the " + kind + " rule");
        }
      }
      if (i == line.length()) {
        throw new IllegalArgumentException("the filters of the " + kind + " rule are not closed with ')'");
      }
      i = skipWhitespace(line, i + 1);
    }
    if (i == line.length() || line.charAt(i) != ':') {
      throw new IllegalArgumentException("expected ':' before the options of the " + kind + " rule");
    }
    String rest = line.substring(i + 1);
    if (rest.contains("#")) {
      rest = rest.substring(0, rest.indexOf("#"));
    }
    List<String> options = new ArrayList<>();
    int start = -1;
    for (int j = 0; j <= rest.length(); j++) {
      boolean ws = j == rest.length() || Character.isWhitespace(rest.charAt(j));
      if (!ws && start < 0) {
        start = j;
      } else if (ws && start >= 0) {
        options.add(rest.substring(start, j));
        start = -1;
      }
    }
    addRule(kind, filters, options);
  }

  private int skipWhitespace(String line, int i) {
    while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
      i++;
    }
    return i;
  }
}
