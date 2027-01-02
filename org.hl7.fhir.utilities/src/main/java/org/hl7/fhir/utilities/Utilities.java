package org.hl7.fhir.utilities;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.http.client.utils.URLEncodedUtils;
import org.apache.http.message.BasicNameValuePair;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.regex.RegexConstants;
import org.hl7.fhir.utilities.settings.FhirSettings;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

import static org.apache.commons.lang3.StringUtils.isBlank;

public class Utilities {

  static final String C_TEMP_DIR = "c:\\temp";

  /**
   * Returns the plural form of the word in the string.
   * <p>
   * Examples:
   *
   * <pre>
   *   inflector.pluralize(&quot;post&quot;)               #=&gt; &quot;posts&quot;
   *   inflector.pluralize(&quot;octopus&quot;)            #=&gt; &quot;octopi&quot;
   *   inflector.pluralize(&quot;sheep&quot;)              #=&gt; &quot;sheep&quot;
   *   inflector.pluralize(&quot;words&quot;)              #=&gt; &quot;words&quot;
   *   inflector.pluralize(&quot;the blue mailman&quot;)   #=&gt; &quot;the blue mailmen&quot;
   *   inflector.pluralize(&quot;CamelOctopus&quot;)       #=&gt; &quot;CamelOctopi&quot;
   * </pre>
   * <p>
   * <p>
   * <p>
   * Note that if the {@link Object#toString()} is called on the supplied object, so this method works for non-strings, too.
   *
   * @param word the word that is to be pluralized.
   * @return the pluralized form of the word, or the word itself if it could not be pluralized
   * @see Inflector#singularize(Object)
   */
  public static String pluralizeMe(String word) {
    Inflector inf = new Inflector();
    return inf.pluralize(word);
  }

  public static String pluralize(String word, int count) {
    if (count == 1)
      return word;
    Inflector inf = new Inflector();
    return inf.pluralize(word);
  }

  public static String singularise(String word) {
    Inflector inf = new Inflector();
    return inf.singularize(word);
  }

  
  public static boolean isInteger(String string) {
    if (isBlank(string)) {
      return false;
    }
    String value = string.startsWith("-") ? string.substring(1) : string;
    if (Utilities.noString(value)) {
      return false;
    }
    for (char next : value.toCharArray()) {
      if (!Character.isDigit(next)) {
        return false;
      }
    }
    // check bounds -2,147,483,648..2,147,483,647
    if (value.length() > 10)
      return false;
    // (value, not string: the sign isn't part of the comparison)
    if (string.startsWith("-")) {
      if (value.length() == 10 && value.compareTo("2147483648") > 0)
        return false;
    } else {
      if (value.length() == 10 && value.compareTo("2147483647") > 0)
        return false;
    }
    return true;
  }

  public static boolean isLong(String string) {
    if (isBlank(string)) {
      return false;
    }
    String value = string.startsWith("-") ? string.substring(1) : string;
    for (char next : value.toCharArray()) {
      if (!Character.isDigit(next)) {
        return false;
      }
    }
    if (value.isEmpty()) { // "-" alone
      return false;
    }
    // check bounds  -9,223,372,036,854,775,808 to +9,223,372,036,854,775,807 (19 digits)
    if (value.length() > 19)
      return false;
    if (string.startsWith("-")) {
      if (value.length() == 19 && value.compareTo("9223372036854775808") > 0)
        return false;
    } else {
      if (value.length() == 19 && value.compareTo("9223372036854775807") > 0)
        return false;
    }
    return true;
  }

  public static boolean isHex(String string) {
    try {
      int i = Integer.parseInt(string, 16);
      return i != i + 1;
    } catch (Exception e) {
      return false;
    }
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known RegexConstants; reviewed in RegexConstants")
  public static boolean isValidId(String id) {
    return id.matches(RegexConstants.ID_REGEX);
  }

  public static String[] concatStringArray(String[] array1, String[] array2) {
    String[] result = new String[array1.length + array2.length];
    System.arraycopy(array1, 0, result, 0, array1.length);
    System.arraycopy(array2, 0, result, array1.length, array2.length);
    return result;
  }

  private static final Set<String> EXCLUDED_FILES = Set.of(
    "arch-uml1.png", "arch-uml2.png", "arch-uml3.png", "change.png", "conformance-module-resources.png", "dt-map.png",
    "fhr.icns", "financial-module.png", "genomics-image10.png", "genomics-image16.png", "genomics-image19.png", "genomics-image24.png", "medication-definition-and-prescribing-resources.png", "pkb.png", "res-map.png", "sdmap.details",
    "terminology-module-relationships.png", "togaf.png", "workflow-relations.png", "xver-paths-1.0.json", "xver-paths-1.4.json", "xver-paths-3.0.json", "xver-paths-4.0.json", "xver-paths-5.0.json", "zachman.png",
    "13f2d978-cac6-493f-a3cf-16c32e3ad411.png", "951ae1e2-60d2-457e-9ce2-42e37f122808.gif", "action-and-activity-definition.png", "administration-module-interactions.png", "administration-module-person.png", "administration-module-prov-dir.png", "administration-module-research.png", "administration-module-scheduling.png", "basic-product-structure-simpler.png", "basic-product-structure-simplest.png",
    "basic-product-structure.png", "cands1.png", "cands2.png", "claim-3-tiers.png", "clinicalreasoning-cdshooks-approach.png", "clinicalreasoning-components-diagram.jpg", "clinicalreasoning-ig-types.png",
    "clinicalreasoning-knowledge-artifact-distribution.png", "clinicalreasoning-knowledge-artifact-types.png", "clinicalreasoning-measure-report-individual.png", "clinicalreasoning-measure-report-patient-list.png", "clinicalreasoning-measure-report-population.png", "clinicalreasoning-measure-structure.png", "'complex-pack-2(mix-and-device).png'", "'complex-pack-3(tablet-and-cream).png'",
    "consent-provisions-example.png", "consent-provisions.png", "diagnostic-module-resources.png", "examplescenario-example-laborder.png", "examplescenario-example.png", "framework-2.png", "genomics-image02.png", "genomics-image03.png", "genomics-image04.png",
    "genomics-image07.png", "genomics-image08.png", "genomics-image09.png", "genomics-image11.png", "genomics-image13.png", "genomics-image14.png", "genomics-image17.png", "genomics-image18.png", "genomics-image21.png", "genomics-image23.png",
    "genomics-image25.png", "genomics-image29.png", "genomics-image30.png", "genomics-image36.png", "genomics-image37.png", "icon-administration.png", "icon-clinical.png", "icon-documentation.png", "icon-fhir-720.png", "icon-implementation.png",
    "icon-infrastructure.png", "layout.png", "legal_state_machine_final.png", "manufactured-item-components.png", "manufactured-item-without-components.png", "packages-and-backbone.png", "packages-for-products-1.png", "parent-child-structure-1.png", "parent-child-structure-2.png",
    "parent-child-structure-3.png", "researchstudy-profile-proposal.png", "researchstudy-state-machine.png", "researchsubject-state-machine.png", "saif.png", "security-layout.png", "shot.png", "slicing.png", "spec.internals", "treestructure.png", "validation-oo.json",
    "watermark.png", "workflow-optionb.png", "workflow-optionc.png", "workflow-optionf.png", "workflow-optiong.png", "workflow-optionh-a.png", "workflow-optionh.png", "workflow-optioni.png", "workflow-optionl.png", "administration.jpg"
  );

  // work around bad practices in past binary handling
  public static boolean isProhibitedBinaryFile(String k) {
    return EXCLUDED_FILES.contains(k);
  }

  /**
   * Whether a binary from the spec pack (pubpack) is one that rendered pages use: style sheets, the publisher's
   * scripts, and the table and conformance images. Only these get copied into a rendered output folder; the rest of
   * the pack (spec diagrams, fonts, the redirect.*.template files...) is never needed there
   */
  public static boolean isRenderingSupportFile(String k) {
    if (k == null || isProhibitedBinaryFile(k)) {
      return false;
    }
    return k.endsWith(".css") || k.endsWith(".js") || k.startsWith("tbl") || k.startsWith("icon") || k.startsWith("conf-") ||
      existsInList(k, "modifier.png", "alert.jpg", "tree-filter.png", "mustsupport.png", "information.png", "summary.png", "help.png", "new.png", "lock.png", "external.png", "cc0.png", "target.png", "link.svg");
  }

  public static String insertBreakingSpaces(String text, Set<Character> breakingChars) {
    if (text == null || text.isEmpty() || breakingChars == null || breakingChars.isEmpty()) {
      return text;
    }

    StringBuilder result = new StringBuilder();
    int charsSinceLastBreak = 0;

    for (int i = 0; i < text.length(); i++) {
      char currentChar = text.charAt(i);
      result.append(currentChar);
      charsSinceLastBreak++;

      // If we've gone 20+ chars and current char is a breaking char, insert zero-width space
      if (charsSinceLastBreak >= 20 && breakingChars.contains(currentChar)) {
        result.append('\u200B');
        charsSinceLastBreak = 0;
      }
    }

    return result.toString();
  }

  public static String escapeUrl(String canonical) {
    StringBuilder sb = new StringBuilder();
    byte[] bytes = canonical.getBytes(StandardCharsets.UTF_8);
    for (byte b : bytes) {
      int c = b & 0xFF;
      if (isUnreserved(c)) {
        sb.append((char) c);
      } else {
        sb.append('%');
        sb.append(Character.forDigit((c >> 4) & 0xF, 16));
        sb.append(Character.forDigit(c & 0xF, 16));
      }
    }
    return sb.toString();
  }

  private static boolean isUnreserved(int c) {
    return (c >= 'A' && c <= 'Z')
      || (c >= 'a' && c <= 'z')
      || (c >= '0' && c <= '9')
      || c == '-' || c == '_' || c == '.' || c == '~';
  }
  public enum DecimalStatus {
    BLANK, SYNTAX, RANGE, OK
  }

  public static boolean isDecimal(String value, boolean allowExponent, boolean allowLeadingZero) {
    DecimalStatus ds = checkDecimal(value, allowExponent, true);
    return ds == DecimalStatus.OK || ds == DecimalStatus.RANGE;
  }

  public static boolean isDecimal(String value, boolean allowExponent) {
    DecimalStatus ds = checkDecimal(value, allowExponent, false);
    return ds == DecimalStatus.OK || ds == DecimalStatus.RANGE;
  }

  public static DecimalStatus checkDecimal(String value, boolean allowExponent, boolean allowLeadingZero) {
    if (isBlank(value)) {
      return DecimalStatus.BLANK;
    }

    // check for leading zeros
    if (!allowLeadingZero) {
      if (value.startsWith("0") && !"0".equals(value) && !value.startsWith("0."))
        return DecimalStatus.SYNTAX;
      if (value.startsWith("-0") && !"-0".equals(value) && !value.startsWith("-0."))
        return DecimalStatus.SYNTAX;
      if (value.startsWith("+0") && !"+0".equals(value) && !value.startsWith("+0."))
        return DecimalStatus.SYNTAX;
    }

    // check for trailing dot
    if (value.endsWith(".")) {
      return DecimalStatus.SYNTAX;
    }

    boolean havePeriod = false;
    boolean haveExponent = false;
    boolean haveSign = false;
    boolean haveDigits = false;
    int preDecLength = 0;
    int postDecLength = 0;
    int exponentLength = 0;
    int length = 0;
    for (char next : value.toCharArray()) {
      if (next == '.') {
        if (!haveDigits || havePeriod || haveExponent)
          return DecimalStatus.SYNTAX;
        havePeriod = true;
        preDecLength = length;
        length = 0;
      } else if (next == '-' || next == '+') {
        if (haveDigits || haveSign)
          return DecimalStatus.SYNTAX;
        haveSign = true;
      } else if (next == 'e' || next == 'E') {
        if (!haveDigits || haveExponent || !allowExponent)
          return DecimalStatus.SYNTAX;
        haveExponent = true;
        haveSign = false;
        haveDigits = false;
        if (havePeriod)
          postDecLength = length;
        else
          preDecLength = length;
        length = 0;
      } else if (!Character.isDigit(next)) {
        return DecimalStatus.SYNTAX;
      } else {
        haveDigits = true;
        length++;
      }
    }
    if (haveExponent && !haveDigits)
      return DecimalStatus.SYNTAX;
    if (haveExponent)
      exponentLength = length;
    else if (havePeriod)
      postDecLength = length;
    else
      preDecLength = length;

    // now, bounds checking - these are arbitrary
    if (exponentLength > 4)
      return DecimalStatus.RANGE;
    if (preDecLength + postDecLength > 18)
      return DecimalStatus.RANGE;

    return DecimalStatus.OK;
  }

  public static String camelCase(String value) {
    return new Inflector().camelCase(value.trim().replace(" ", "_"), false);
  }

  public static String upperCamelCase(String value) {
    return new Inflector().upperCamelCase(value.trim().replace(" ", "_"));
  }

  public static String escapeXml(String doco) {
    if (doco == null)
      return "";

    StringBuilder b = new StringBuilder();
    for (char c : doco.toCharArray()) {
      if (c == '<')
        b.append("&lt;");
      else if (c == '>')
        b.append("&gt;");
      else if (c == '&')
        b.append("&amp;");
      else if (c == '"')
        b.append("&quot;");
      else
        b.append(c);
    }
    return b.toString();
  }

  public static String escapeXmlText(String doco) {
    if (doco == null)
      return "";

    StringBuilder b = new StringBuilder();
    for (char c : doco.toCharArray()) {
      if (c == '<')
        b.append("&lt;");
      else if (c == '>')
        b.append("&gt;");
      else if (c == '&')
        b.append("&amp;");
      else
        b.append(c);
    }
    return b.toString();
  }

  public static String titleize(String s) {
    StringBuilder b = new StringBuilder();
    boolean up = true;
    for (char c : s.toCharArray()) {
      if (up)
        b.append(Character.toUpperCase(c));
      else
        b.append(c);
      up = c == ' ';
    }
    return b.toString();
  }

  public static String capitalize(String s) {
    if (s == null) return null;
    if (s.length() == 0) return s;
    if (s.length() == 1) return s.toUpperCase(Locale.ROOT);

    return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
  }


  public static String asCSV(List<String> strings) {
    StringBuilder s = new StringBuilder();
    boolean first = true;
    for (String n : strings) {
      if (!first)
        s.append(",");
      s.append(n);
      first = false;
    }
    return s.toString();
  }

  public static String asHtmlBr(String prefix, List<String> strings) {
    StringBuilder s = new StringBuilder();
    boolean first = true;
    for (String n : strings) {
      if (!first)
        s.append("<br/>");
      s.append(prefix);
      s.append(n);
      first = false;
    }
    return s.toString();
  }

  public static String generateUniqueRandomUUIDPath(String path) throws IOException {
    String randomUUIDPath = null;

    while (randomUUIDPath == null) {
      final String uuid = UUID.randomUUID().toString().toLowerCase();
      final String pathCandidate = Utilities.path(path, uuid);

      if (!ManagedFileAccess.file(pathCandidate).exists()) {
        randomUUIDPath = pathCandidate;
      }
    }

    return randomUUIDPath;
  }

  public static String cleanupTextString(String contents) {
    if (contents == null || contents.trim().equals(""))
      return null;
    else
      return contents.trim();
  }

  public static boolean noString(String v) {
    return v == null || v.equals("");
  }

  public static String appendSlash(String definitions) {
    return definitions.endsWith(File.separator) ? definitions : definitions + File.separator;
  }

  public static String appendForwardSlash(String definitions) {
    if (definitions == null) {
      return "/";
    }
    return definitions.endsWith("/") ? definitions : definitions + "/";
  }

  public static String systemEol() {
    return System.getProperty("line.separator");
  }

  public static String normaliseEolns(String value) {
    return value.replace("\r\n", "\r").replace("\n", "\r").replace("\r", "\r\n");
  }

  public static String unescapeXml(String xml) throws FHIRException {
    if (xml == null)
      return null;

    StringBuilder b = new StringBuilder();
    int i = 0;
    while (i < xml.length()) {
      if (xml.charAt(i) == '&') {
        StringBuilder e = new StringBuilder();
        i++;
        while (xml.charAt(i) != ';') {
          e.append(xml.charAt(i));
          i++;
        }
        if (e.toString().equals("lt"))
          b.append("<");
        else if (e.toString().equals("gt"))
          b.append(">");
        else if (e.toString().equals("amp"))
          b.append("&");
        else if (e.toString().equals("quot"))
          b.append("\"");
        else if (e.toString().equals("mu"))
          b.append((char) 956);
        else
          throw new FHIRException("unknown XML entity \"" + e.toString() + "\"");
      } else
        b.append(xml.charAt(i));
      i++;
    }
    return b.toString();
  }


    
  public static String unescapeJson(String json) throws FHIRException {
    if (json == null)
      return null;

    StringBuilder b = new StringBuilder();
    int i = 0;
    while (i < json.length()) {
      if (json.charAt(i) == '\\') {
        i++;
        if (i == json.length()) {
          throw new FHIRException("Unterminated JSON escape at the end of the string");
        }
        char ch = json.charAt(i);
        switch (ch) {
        case '"':
          b.append('"');
          break;
        case '\\':
          b.append('\\');
          break;
        case '/':
          b.append('/');
          break;
        case 'b':
          b.append('\b');
          break;
        case 'f':
          b.append('\f');
          break;
        case 'n':
          b.append('\n');
          break;
        case 'r':
          b.append('\r');
          break;
        case 't':
          b.append('\t');
          break;
        case 'u':
          if (i + 5 > json.length()) {
            throw new FHIRException("Incomplete JSON escape \\" + json.substring(i));
          }
          String hex = json.substring(i + 1, i + 5);
          for (char h : hex.toCharArray()) {
            if (Character.digit(h, 16) < 0) {
              throw new FHIRException("Invalid JSON escape \\u" + hex);
            }
          }
          b.append(Character.toString(Integer.parseInt(hex, 16)));
          i += 4;
          break;
        default:
          throw new FHIRException("Unknown JSON escape \\" + ch);
        }
      } else
        b.append(json.charAt(i));
      i++;
    }
    return b.toString();
  }


  public static boolean isPlural(String word) {
    word = word.toLowerCase();
    if ("restricts".equals(word) || "contains".equals(word) || "data".equals(word) || "specimen".equals(word) || "replaces".equals(word) || "addresses".equals(word)
        || "supplementalData".equals(word) || "instantiates".equals(word) || "imports".equals(word) || "covers".equals(word))
      return false;
    Inflector inf = new Inflector();
    return !inf.singularize(word).equals(word);
  }


  public static String padRight(String src, char c, int len) {
    StringBuilder s = new StringBuilder();
    if (src != null) {
      s.append(src);
      for (int i = 0; i < len - src.length(); i++)
        s.append(c);
    }
    return s.toString();
  }

  public static String padRight(int num, char c, int len) {
    return padRight(Integer.toString(num), c, len);
  }


  public static String padLeft(String src, char c, int len) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < len - src.length(); i++)
      s.append(c);
    s.append(src);
    return s.toString();
  }

  /**
   * Composes a path string using by concatenating the passed arguments.
   *
   * This method enables all checks for unintended path locations.
   *
   * @param args
   * @return
   * @throws IOException
   * @see PathBuilder#buildPath(String...)
   */
  public static String path(String... args) throws IOException {
    return PathBuilder.getPathBuilder().buildPath(args);
  }

  public static File pathFile(String... args) throws IOException {
    return ManagedFileAccess.file(PathBuilder.getPathBuilder().buildPath(args));
  }

  public static String path(File f, String... args) throws IOException {
    String[] a = new String[args.length+1];
    a[0] = f.getAbsolutePath();
    for (int i = 0; i < args.length; i++) {
      a[i+1] = args[i];
    }
    return PathBuilder.getPathBuilder().buildPath(a);
  }

  /**
     * Composes a path string using by concatenating the passed arguments.
     *
     * This method does not check for unintentional access to areas of the file
     * system outside of the first entry. ONLY USE THIS METHOD IN CASES WHERE YOU
     * ARE CERTAIN THE COMPOSED PATH IS NOT MALICIOUS.
     *
     * @param args
     * @return
     * @throws IOException
     *
     * @see PathBuilder#buildPath(String...)
     */
    @Deprecated
    public static String uncheckedPath(String... args) throws IOException {
      return PathBuilder.getPathBuilder()
          .withRequireNonRootFirstEntry(false)
          .withRequireNonNullNonEmptyFirstEntry(false)
          .withRequirePathIsChildOfTarget(false)
          .buildPath(args);
    }




  public static String pathURL(String... args) {
    StringBuilder s = new StringBuilder();
    boolean d = false;
    for (String arg : args) {
      if (arg != null) {
        if (!d)
          d = !noString(arg);
        else if (!s.toString().endsWith("/") && !arg.startsWith("/") && !arg.startsWith("?") && !arg.startsWith("&"))
          s.append("/");
        s.append(arg);
      }
    }
    return s.toString();
  }

  public static String nmtokenize(String cs) {
    if (cs == null)
      return "";
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < cs.length(); i++) {
      char c = cs.charAt(i);
      if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_')
        s.append(c);
      else if (c != ' ')
        s.append("." + Integer.toString(c));
    }
    return s.toString();
  }

  public static String javaTokenize(String cs, boolean capFirst) {
    if (cs == null)
      return "";
    StringBuilder s = new StringBuilder();
    boolean upcase = capFirst;
    for (int i = 0; i < cs.length(); i++) {
      char c = cs.charAt(i);
      if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
        if (upcase) {
          s.append(Character.toUpperCase(c));
          upcase = false;
        } else {
          s.append(c);
        }
      } else {
        upcase = true;
      }
    }
    String res = s.toString();
    if (isJavaReservedWord(res)) {
      return "_"+res;
    } else { 
      return res;
    }
  }

  public static boolean isJavaReservedWord(String word) {
    if (word.equals("abstract")) return true;   
    if (word.equals("assert")) return true;
    if (word.equals("boolean")) return true;
    if (word.equals("break")) return true;  
    if (word.equals("byte")) return true;   
    if (word.equals("case")) return true;
    if (word.equals("catch")) return true;  
    if (word.equals("char")) return true;   
    if (word.equals("class")) return true;  
    if (word.equals("const")) return true;  
    if (word.equals("continue")) return true;   
    if (word.equals("default")) return true;
    if (word.equals("double")) return true;   
    if (word.equals("do")) return true;   
    if (word.equals("else")) return true;   
    if (word.equals("enum")) return true;   
    if (word.equals("extends")) return true;  
    if (word.equals("false")) return true;
    if (word.equals("final")) return true;  
    if (word.equals("finally")) return true;  
    if (word.equals("float")) return true;  
    if (word.equals("for")) return true;  
    if (word.equals("goto")) return true;   
    if (word.equals("if")) return true;
    if (word.equals("implements")) return true;   
    if (word.equals("import")) return true;   
    if (word.equals("instanceof")) return true;   
    if (word.equals("int")) return true;  
    if (word.equals("interface")) return true;  
    if (word.equals("long")) return true;
    if (word.equals("native")) return true;   
    if (word.equals("new")) return true;  
    if (word.equals("null")) return true;   
    if (word.equals("package")) return true;  
    if (word.equals("private")) return true;  
    if (word.equals("protected")) return true;
    if (word.equals("public")) return true;   
    if (word.equals("return")) return true;   
    if (word.equals("short")) return true;  
    if (word.equals("static")) return true;   
    if (word.equals("strictfp")) return true;   
    if (word.equals("super")) return true;
    if (word.equals("switch")) return true;   
    if (word.equals("synchronized")) return true;   
    if (word.equals("this")) return true;   
    if (word.equals("throw")) return true;  
    if (word.equals("throws")) return true;   
    if (word.equals("transient")) return true;
    if (word.equals("true")) return true;   
    if (word.equals("try")) return true;  
    if (word.equals("void")) return true;   
    if (word.equals("volatile")) return true;
    if (word.equals("while")) return true;
    if (word.equals("Exception")) return true;
    return false;
  }
  public static boolean isToken(String tail) {
    if (tail == null || tail.length() == 0)
      return false;
    boolean result = isAlphabetic(tail.charAt(0));
    for (int i = 1; i < tail.length(); i++) {
      result = result && (isAlphabetic(tail.charAt(i)) || isDigit(tail.charAt(i)) || (tail.charAt(i) == '_') || (tail.charAt(i) == '[') || (tail.charAt(i) == ']'));
    }
    return result;
  }

  public static boolean isTokenChar(char ch) {
    return isAlphabetic(ch) || (ch == '_'); 
  }

  public static boolean isDigit(char c) {
    return (c >= '0') && (c <= '9');
  }


  public static boolean isAlphabetic(char c) {
    return ((c >= 'a') && (c <= 'z')) || ((c >= 'A') && (c <= 'Z'));
  }

  public static String appendPeriod(String s) {
    if (Utilities.noString(s))
      return s;
    s = s.trim();
    if (s.endsWith(".") || s.endsWith("?"))
      return s;
    return s + ".";
  }


  public static String removePeriod(String s) {
    if (Utilities.noString(s))
      return s;
    if (s.endsWith("."))
      return s.substring(0, s.length() - 1);
    return s;
  }


  public static String stripBOM(String string) {
    return string == null ? null : string.replace("\uFEFF", "");
  }


  /** Escapes special characters in a Java string: \n \r " and \
   */
  public static String escapeJava(String doco) {
    if (doco == null)
      return "";

    StringBuilder b = new StringBuilder();
    for (char c : doco.toCharArray()) {
      if (c == '\r')
        b.append("\\r");
      else if (c == '\n')
        b.append("\\n");
      else if (c == '"')
        b.append("\\\"");
      else if (c == '\\')
        b.append("\\\\");
      else
        b.append(c);
    }
    return b.toString();
  }


  public static String[] splitByCamelCase(String name) {
    List<String> parts = new ArrayList<String>();
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      if (i > 0 && Character.isUpperCase(name.charAt(i))) {
        parts.add(b.toString());
        b = new StringBuilder();
      }
      b.append(Character.toLowerCase(name.charAt(i)));
    }
    parts.add(b.toString());
    return parts.toArray(new String[]{});
  }

  @Deprecated
  public static String encodeUri(String string) {
    return encodeUriParam(string);
  }

  public static String encodeUriParam(String key, String value) {
    new BasicNameValuePair(key, value);
    return URLEncodedUtils.format(Collections.singletonList(new BasicNameValuePair(key, value)), StandardCharsets.UTF_8);
  }

  @Deprecated
  /* The following should not be used, as encodeUriParam automatically adds the key. The implementation below is a hack
  * that ensures both methods are using apache utils to do the encoding. */
  public static String encodeUriParam(String param) {
    String dummyEncode = encodeUriParam("dummy", param);
    return dummyEncode.substring("dummy=".length());
  }

  public static String normalize(String s) {
    return normalize(s, true);
  }
  public static String normalize(String s, boolean lower) {
    if (noString(s))
      return null;
    StringBuilder b = new StringBuilder();
    boolean isWhitespace = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!isWhitespace(c)) {
        b.append(lower ? Character.toLowerCase(c) : c);
        isWhitespace = false;
      } else if (!isWhitespace) {
        if (c == '\r' || c == '\n') {
          b.append('\n');
        } else {
          b.append(' ');
        }
        isWhitespace = true;
      }
    }
    return b.toString().trim();
  }

  public static String normalizeSameCase(String s) {
    if (noString(s))
      return null;
    StringBuilder b = new StringBuilder();
    boolean isWhitespace = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!Character.isWhitespace(c)) {
        b.append(c);
        isWhitespace = false;
      } else if (!isWhitespace) {
        b.append(' ');
        isWhitespace = true;
      }
    }
    return b.toString().trim();
  }

  public static String URLEncode(String string) {
    try {
      return URLEncoder.encode(string, "UTF-8");
    } catch (UnsupportedEncodingException e) {
      throw new Error(e.getMessage());
    }
  }


  public static String URLDecode(String ref) {
    try {
      return URLDecoder.decode(ref, "UTF-8");
    } catch (UnsupportedEncodingException e) {
      throw new Error(e.getMessage());
    }
  }

  // fixed-arity overloads for the common cases. The varargs form below allocates a char[]
  // on every call, which matters in per-character loops such as the JSON lexer's whitespace skip.
  public static boolean charInSet(char value, char c1) {
    return value == c1;
  }

  public static boolean charInSet(char value, char c1, char c2) {
    return value == c1 || value == c2;
  }

  public static boolean charInSet(char value, char c1, char c2, char c3) {
    return value == c1 || value == c2 || value == c3;
  }

  public static boolean charInSet(char value, char c1, char c2, char c3, char c4) {
    return value == c1 || value == c2 || value == c3 || value == c4;
  }

  public static boolean charInSet(char value, char c1, char c2, char c3, char c4, char c5) {
    return value == c1 || value == c2 || value == c3 || value == c4 || value == c5;
  }

  public static boolean charInSet(char value, char c1, char c2, char c3, char c4, char c5, char c6) {
    return value == c1 || value == c2 || value == c3 || value == c4 || value == c5 || value == c6;
  }

  public static boolean charInSet(char value, char... array) {
    for (int i : array)
      if (value == i)
        return true;
    return false;
  }


  public static boolean charInRange(char ch, char a, char z) {
    return ch >= a && ch <= z;
  }

  public static boolean existsInList(String value, List<String> array) {
    if (value == null)
      return false;
    for (String s : array)
      if (value.equals(s))
        return true;
    return false;
  }

  public static boolean containsInList(String value, String... array) {
    if (value == null)
      return false;
    for (String s : array)
      if (value.contains(s))
        return true;
    return false;
  }

  public static boolean existsInList(String value, String... array) {
    if (value == null)
      return false;
    for (String s : array)
      if (value.equals(s))
        return true;
    return false;
  }
  
  public static boolean existsInListTrimmed(String value, String... array) {
    if (value == null)
      return false;
    for (String s : array)
      if (value.equals(s.trim()))
        return true;
    return false;
  }

  public static boolean existsInList(int value, int... array) {
    for (int i : array)
      if (value == i)
        return true;
    return false;
  }

  public static boolean existsInListNC(String value, String... array) {
    for (String s : array)
      if (value.equalsIgnoreCase(s))
        return true;
    return false;
  }

  public static String stringJoin(String sep, String... array) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(sep);
    for (String s : array)
      if (!noString(s))
        b.append(s);
    return b.toString();
  }


  public static String getFileNameForName(String name) {
    return name.toLowerCase();
  }

  public static boolean isAsciiChar(char ch) {
    return ch >= ' ' && ch <= '~';
  }


  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored, safe")
  public static boolean isURL(String s) {
    //TODO Check if this can be replaced with RegexConstants.URL_REGEX
    //anchored, safe
    boolean ok = s.matches("^http(s{0,1})://[a-zA-Z0-9_/\\-\\.]+\\.([A-Za-z/]{2,5})[a-zA-Z0-9_/\\&\\?\\=\\-\\.\\~\\%]*");
    return ok;
  }


  public static String escapeCSV(String value) {
    if (value == null)
      return "";

    StringBuilder b = new StringBuilder();
    for (char c : value.toCharArray()) {
      if (c == '"')
        b.append("\"\"");
      else if (isWhitespace(c)) 
        b.append(" ");
      else
        b.append(c);
    }
    return b.toString();
  }

  /** escape a string based on FHIRPaths encoding rules */
  public static String escapeFhirPathString(String s) {
    if (s == null) {
      return "";
    }
    StringBuilder b = new StringBuilder(s.length());
    for (char c : s.toCharArray()) {
      switch (c) {
        case '\\': b.append("\\\\"); break;
        case '\'': b.append("\\'"); break;
        case '\r': b.append("\\r"); break;
        case '\n': b.append("\\n"); break;
        case '\t': b.append("\\t"); break;
        case ' ': b.append(" "); break;
        default:
          if ((c == '\r' || c == '\n') || isWhitespace(c) || c < 32) { 
            b.append("\\u");
            b.append(Utilities.padLeft(Integer.toHexString(c), '0', 4));
          } else
            b.append(c);
      }
    }
    return b.toString();
  }
  public static String escapeJson(String value) {
    return escapeJson(value, true);
  }
  
  public static String escapeJson(String value, boolean escapeUnicodeWhitespace) {
    if (value == null)
      return "";

    // Almost every string written to JSON needs no escaping at all, and this is called for every one of
    // them. Scan first: when nothing has to change, hand back the original rather than copying it into a
    // char[] and rebuilding it a character at a time
    int first = -1;
    for (int i = 0; i < value.length(); i++) {
      if (needsJsonEscape(value.charAt(i), escapeUnicodeWhitespace)) {
        first = i;
        break;
      }
    }
    if (first == -1) {
      return value;
    }

    StringBuilder b = new StringBuilder(value.length() + 16);
    b.append(value, 0, first);
    for (int i = first; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '\r')
        b.append("\\r");
      else if (c == '\n')
        b.append("\\n");
      else if (c == '\t')
        b.append("\\t");
      else if (c == '"')
        b.append("\\\"");
      else if (c == '\\')
        b.append("\\\\");
      else if (c == ' ')
        b.append(" ");
      else if ((c == '\r' || c == '\n') || (isWhitespace(c) && escapeUnicodeWhitespace)) { 
        b.append("\\u" + Utilities.padLeft(Integer.toHexString(c), '0', 4));
      } else if (((int) c) < 32)
        b.append("\\u" + Utilities.padLeft(Integer.toHexString(c), '0', 4));
      else
        b.append(c);
    }
    return b.toString();
  }

  /**
   * whether escapeJson would write this character as anything other than itself - the exact complement of
   * the branches above, so that the scan and the rewrite can never disagree
   */
  private static boolean needsJsonEscape(char c, boolean escapeUnicodeWhitespace) {
    if (c == '\r' || c == '\n' || c == '\t' || c == '"' || c == '\\') {
      return true;
    }
    if (c == ' ') {
      return false;
    }
    return (isWhitespace(c) && escapeUnicodeWhitespace) || ((int) c) < 32;
  }

  public static String humanize(String code) {
    StringBuilder b = new StringBuilder();
    boolean lastBreak = true;
    for (char c : code.toCharArray()) {
      if (Character.isLetter(c)) {
        if (lastBreak)
          b.append(Character.toUpperCase(c));
        else {
          if (Character.isUpperCase(c))
            b.append(" ");
          b.append(c);
        }
        lastBreak = false;
      } else {
        b.append(" ");
        lastBreak = true;
      }
    }
    if (b.length() == 0)
      return code;
    else
      return b.toString();
  }


  public static String uncapitalize(String s) {
    if (s == null) return null;
    if (s.length() == 0) return s;
    if (s.length() == 1) return s.toLowerCase(Locale.ROOT);

    return s.substring(0, 1).toLowerCase(Locale.ROOT) + s.substring(1);
  }

  public static int charCount(String s, char c) {
    int res = 0;
    for (char ch : s.toCharArray())
      if (ch == c)
        res++;
    return res;
  }


  public static int startCharCount(String s, char c) {
    int res = 0;
    for (char ch : s.toCharArray()) {
      if (ch == c) {
        res++;
      } else {
        break;
      }
    } 
    return res;
  }

  
  public static boolean equals(String one, String two) {
    if (one == null && two == null)
      return true;
    if (one == null || two == null)
      return false;
    return one.equals(two);
  }


  public static boolean compareIgnoreWhitespace(File f1, File f2) throws IOException {
    InputStream in1 = null;
    InputStream in2 = null;
    try {
      in1 = new BufferedInputStream(ManagedFileAccess.inStream(f1));
      in2 = new BufferedInputStream(ManagedFileAccess.inStream(f2));

      int expectedByte = in1.read();
      while (expectedByte != -1) {
        boolean w1 = Character.isWhitespace(expectedByte);
        if (w1)
          while (Character.isWhitespace(expectedByte))
            expectedByte = in1.read();
        int foundByte = in2.read();
        if (w1) {
          if (!Character.isWhitespace(foundByte))
            return false;
          while (Character.isWhitespace(foundByte))
            foundByte = in2.read();
        }
        if (expectedByte != foundByte)
          return false;
        expectedByte = in1.read();
      }
      if (in2.read() != -1) {
        return false;
      }
      return true;
    } finally {
      if (in1 != null) {
        try {
          in1.close();
        } catch (IOException e) {
        }
      }
      if (in2 != null) {
        try {
          in2.close();
        } catch (IOException e) {
        }
      }
    }
  }


  public static boolean compareIgnoreWhitespace(String fn1, String fn2) throws IOException {
    return compareIgnoreWhitespace(ManagedFileAccess.file(fn1), ManagedFileAccess.file(fn2));
  }


  public static boolean isAbsoluteUrl(String ref) {
    if (ref != null && ref.contains(":")) {
      String scheme = ref.substring(0, ref.indexOf(":"));
      String details = ref.substring(ref.indexOf(":")+1);
      return (existsInList(scheme, "http", "https", "urn", "file:") || (isToken(scheme) && scheme.equals(scheme.toLowerCase())) || Utilities.startsWithInList(ref, "urn:iso:", "urn:iso-iec:", "urn:iso-cie:", "urn:iso-astm:", "urn:iso-ieee:", "urn:iec:"))
          && details != null && details.length() > 0 && !details.contains(" "); // rfc5141
    }
    return false; 
  }

  /**
   * Percent-encode any character that can't appear unescaped in a URL, leaving everything else 
   * alone. The set of characters left alone is the same set the validator accepts in xhtml 
   * links (UrlUtil.checkValidUrl), so it's safe to apply to an href that's already escaped. 
   * e.g. http://snomed.info/id/{attribute} -> http://snomed.info/id/%7Battribute%7D. A backslash
   * before the query or fragment becomes '/', as a browser reads it there (..\images\x.png -> ../images/x.png), not %5C.
   * In the query or fragment it's %5C
   */
  public static String escapeUrlChars(String url) {
    if (url == null) {
      return null;
    }
    int i = 0;
    while (i < url.length() && isValidUrlChar(url.charAt(i))) {
      i++;
    }
    if (i == url.length()) {
      return url;
    }
    StringBuilder b = new StringBuilder(url.length() + 16);
    b.append(url, 0, i);
    boolean inPath = url.lastIndexOf('?', i) < 0 && url.lastIndexOf('#', i) < 0; // not yet in the query or fragment
    while (i < url.length()) {
      int cp = url.codePointAt(i);
      int len = Character.charCount(cp);
      if (cp == '?' || cp == '#') {
        inPath = false;
      }
      if (len == 1 && isValidUrlChar((char) cp)) {
        b.append((char) cp);
      } else if (cp == '\\' && inPath) {
        b.append('/'); // a file path made on Windows: a browser reads \ as / in a URL, but not %5C
      } else if (len == 1 && Character.isSurrogate((char) cp)) {
        b.append("%EF%BF%BD"); // a lone surrogate: U+FFFD, as a browser encodes it (getBytes would make it '?')
      } else {
        for (byte by : url.substring(i, i + len).getBytes(StandardCharsets.UTF_8)) {
          b.append('%');
          b.append(Character.toUpperCase(Character.forDigit((by >> 4) & 0xF, 16)));
          b.append(Character.toUpperCase(Character.forDigit(by & 0xF, 16)));
        }
      }
      i += len;
    }
    return b.toString();
  }

  /**
   * Percent-decode as the URL standard does: %XX (two hex digits) is a byte, and anything else is kept as it is (+ is
   * not a space, and a % that isn't followed by two hex digits stays), then the bytes are read as UTF-8 (U+FFFD for any
   * that aren't). A browser does this to a #fragment when no element has it as written
   */
  public static String percentDecode(String s) {
    if (s == null || s.indexOf('%') < 0) {
      return s;
    }
    byte[] in = s.getBytes(StandardCharsets.UTF_8);
    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(in.length);
    for (int i = 0; i < in.length; i++) {
      int h = i + 2 < in.length && in[i] == '%' ? Character.digit(in[i + 1], 16) : -1;
      int l = h >= 0 ? Character.digit(in[i + 2], 16) : -1;
      if (l >= 0) {
        b.write(h * 16 + l);
        i += 2;
      } else {
        b.write(in[i]);
      }
    }
    return new String(b.toByteArray(), StandardCharsets.UTF_8);
  }

  /**
   * Whether the character can be in a URL as it is (not percent-encoded). This is the list the validator checks URLs in
   * xhtml against (UrlUtil.checkValidUrl), and the list escapeUrlChars leaves alone, so an escaped URL is always valid
   */
  public static boolean isValidUrlChar(char ch) {
    return Character.isDigit(ch) || Character.isAlphabetic(ch) || existsInList(ch, ';', '?', ':', '@', '&', '=', '+', '$', '.', ',', '/', '%', '-', '_', '~', '#', '[', ']', '!', '\'', '(', ')', '*', '|');
  }

  public static boolean isAbsoluteUrlLinkable(String ref) {
    if (ref != null && ref.contains(":")) {
      String scheme = ref.substring(0, ref.indexOf(":"));
      String details = ref.substring(ref.indexOf(":")+1);
      return (existsInList(scheme, "http", "https", "ftp"))
          && details != null && details.length() > 0 && !details.contains(" "); // rfc5141
    }
    return false; 
  }

  public static boolean equivalent(String l, String r) {
    if (Utilities.noString(l) && Utilities.noString(r))
      return true;
    if (Utilities.noString(l) || Utilities.noString(r))
      return false;
    return normaliseWhitespace(l).toLowerCase().equals(normaliseWhitespace(r).toLowerCase());
  }

  /**
   * The text with no white space at either end, and each run of white space inside it as one space (FHIRPath
   * string equivalence: "normalizing whitespace")
   */
  public static String normaliseWhitespace(String s) {
    StringBuilder b = new StringBuilder(s.length());
    boolean pending = false;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (Character.isWhitespace(ch)) {
        pending = b.length() > 0;
      } else {
        if (pending) {
          b.append(' ');
          pending = false;
        }
        b.append(ch);
      }
    }
    return b.toString();
  }


  public static boolean equivalentNumber(String l, String r) {
    if (Utilities.noString(l) && Utilities.noString(r))
      return true;
    if (Utilities.noString(l) || Utilities.noString(r))
      return false;
    if (!Utilities.isDecimal(l, true) || !Utilities.isDecimal(r, true))
      return false;
    BigDecimal dl = new BigDecimal(l);
    BigDecimal dr = new BigDecimal(r);
    if (dl.scale() < dr.scale()) {
      dr = roundToScale(dr, dl.scale());
    } else if (dl.scale() > dr.scale()) {
      dl = roundToScale(dl, dr.scale());
    }
    return dl.equals(dr);
  }

  /**
   * rounds value (HALF_UP) to a smaller scale. A value whose leading digit is more than one place below the
   * rounding position rounds to zero. That is worked out here, because setScale would compute 10^(value.scale() - scale)
   * to find it out, and that is a billion digits when the value is 1e-999999999 or the scale comes from 1e999999999
   */
  private static BigDecimal roundToScale(BigDecimal value, int scale) {
    long leadingDigit = (long) value.precision() - value.scale() - 1; // the power of 10 of the leading digit
    if (leadingDigit < -(long) scale - 1) {
      return BigDecimal.valueOf(0, scale);
    }
    return value.setScale(scale, RoundingMode.HALF_UP);
  }

  public static String getFileExtension(String fn) {
    return fn.contains(".") ? fn.substring(fn.lastIndexOf(".") + 1) : "";
  }

  public static String unCamelCaseKeepCapitals(String name) {
    StringBuilder b = new StringBuilder();
    boolean first = true;
    for (char c : name.toCharArray()) {
      if (Character.isUpperCase(c)) {
        if (!first)
          b.append(" ");
        b.append(c);
      } else
        b.append(c);
      first = false;
    }
    return b.toString();
  }

  public static String unCamelCase(String name) {
    StringBuilder b = new StringBuilder();
    boolean first = true;
    for (char c : name.toCharArray()) {
      if (Character.isUpperCase(c)) {
        if (!first)
          b.append(" ");
        b.append(Character.toLowerCase(c));
      } else
        b.append(c);
      first = false;
    }
    return b.toString();
  }


  public static boolean isAbsoluteFileName(String source) {
    if (isWindows())
      return (source.length() > 2 && source.charAt(1) == ':') || source.startsWith("\\\\");
    else
      return source.startsWith("//");
  }


  public static boolean isWindows() {
    return System.getProperty("os.name").startsWith("Windows");
  }


  public static String splitLineForLength(String line, int prefixLength, int indent, int allowedLength) {
    List<String> list = new ArrayList<String>();
    while (prefixLength + line.length() > allowedLength) {
      int i = allowedLength - (list.size() == 0 ? prefixLength : indent);
      while (i > 0 && line.charAt(i) != ' ')
        i--;
      if (i == 0)
        break;
      list.add(line.substring(0, i));
      line = line.substring(i + 1);
    }
    list.add(line);
    StringBuilder b = new StringBuilder();
    boolean first = true;
    for (String s : list) {
      if (first)
        first = false;
      else
        b.append("\r\n" + padLeft("", ' ', indent));
      b.append(s);
    }
    return b.toString();
  }

  public static String makeId(String name) {
    StringBuilder b = new StringBuilder();
    for (char ch : name.toCharArray()) {
      if (ch >= 'a' && ch <= 'z')
        b.append(ch);
      else if (ch >= 'A' && ch <= 'Z')
        b.append(ch);
      else if (ch >= '0' && ch <= '9')
        b.append(ch);
      else if (ch == '-' || ch == '.')
        b.append(ch);
    }
    return b.toString();
  }

  public static String makeNameFromCode(String code) {
    StringBuilder b = new StringBuilder();
    boolean upcase = false;
    for (char ch : code.toCharArray()) {
      if (ch >= 'a' && ch <= 'z') {
        if (upcase) {
          b.append(Character.toUpperCase(ch));
        } else {
          b.append(ch);
        }
        upcase = false;
      } else if (ch >= 'A' && ch <= 'Z') {
        upcase = false;
        b.append(ch);
      } else if (ch >= '0' && ch <= '9') {
        upcase = false;
        b.append(ch);
      } else {
        upcase = true;
      }
    }
    if (b.isEmpty()) {
      b.append("name");
    }
    return b.toString();
  }


  public static String extractBaseUrl(String url) {
    if (url == null)
      return null;
    else if (url.contains("/"))
      return url.substring(0, url.lastIndexOf("/"));
    else
      return url;
  }

  public static String listCanonicalUrls(Set<String> keys) {
    return keys.toString();
  }

  public static class CaseInsensitiveSorter implements Comparator<String> {
    @Override
    public int compare(String o1, String o2) {
      return o1.compareToIgnoreCase(o2);
    }
  }

  public static List<String> sortedCaseInsensitive(Collection<String> set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list, new CaseInsensitiveSorter());
    return list;
  }

  
  public static List<String> sorted(Collection<String> set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list);
    return list;
  }

  public static List<String> sortedReverse(Collection<String> set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list);
    List<String> rlist = new ArrayList<>();
    for (int i = list.size()-1; i >= 0; i--) {
      rlist.add(list.get(i));
    }
    return rlist;
  }

  public static List<String> sorted(String[] set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list);
    return list;
  }


  public static List<String> reverseSorted(Collection<String> set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list, Collections.reverseOrder());
    return list;
  }

  public static List<String> reverseSorted(String[] set) {
    List<String> list = new ArrayList<>();
    for (String s : set) {
      if (s != null) {
        list.add(s);
      }
    }
    Collections.sort(list, Collections.reverseOrder());
    return list;
  }


  public static void analyseStringDiffs(Set<String> source, Set<String> target, Set<String> missed, Set<String> extra) {
    for (String s : source)
      if (!target.contains(s))
        missed.add(s);
    for (String s : target)
      if (!source.contains(s))
        extra.add(s);

  }

  /**
   * Only handles simple FHIRPath expressions of the type produced by the validator
   *
   * @param path
   * @return
   */
  public static String fhirPathToXPath(String path) {
    String[] p = path.split("\\.");
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(".");
    int i = 0;
    while (i < p.length) {
      String s = p[i];
      if (s.contains("[")) {
        String si = s.substring(s.indexOf("[") + 1, s.length() - 1);
        if (!Utilities.isInteger(si))
          throw new FHIRException("The FHIRPath expression '" + path + "' is not valid");
        s = s.substring(0, s.indexOf("[")) + "[" + Integer.toString(Integer.parseInt(si) + 1) + "]";
      }
      if (i < p.length - 1 && p[i + 1].startsWith(".ofType(")) {
        i++;
        s = s + capitalize(p[i].substring(8, p.length - 1));
      }
      b.append(s);
      i++;
    }
    return b.toString();
  }

  public static String describeDuration(Duration d) {
    if (d.toDays() > 2) {
      return String.format("%s days", d.toDays());
    } else if (d.toHours() > 2) {
      return String.format("%s hours", d.toHours());
    } else if (d.toMinutes() > 2) {
      return String.format("%s mins", d.toMinutes());
    } else {
      return String.format("%s ms", d.toMillis());
    }
  }

  public static String describeDuration(long ms) {
    long days = ms / (1000 * 60 * 60 * 24);
    long hours = ms / (1000 * 60 * 60) % 24;
    long mins = ms / (1000 * 60) % 60;
    long secs = ms / (1000) % 60;
    ms = ms % 1000;
    if (days > 0) {
      return ""+days+"d "+pad(hours,2)+":"+pad(mins,2)+":"+pad(secs,2)+"."+ms;      
    } else {
      return ""+pad(hours, 2)+":"+pad(mins,2)+":"+pad(secs,2)+"."+ms;
    }
  }

  private static String pad(long v, int i) {
    return padLeft(Long.toString(v), '0', i);
  }

  public static boolean startsWithInList(String s, String... list) {
    if (s == null) {
      return false;
    }
    for (String l : list) {
      if (l != null) {
        if (s.startsWith(l)) {
          return true;
        }
      }
    }
    return false;
  }

  public static boolean startsWithInList(String s, Collection<String> list) {
    if (s == null || list == null) {
      return false;
    }
    for (String l : list) {
      if (s.startsWith(l)) {
        return true;
      }
    }
    return false;
  }

  public static boolean endsWithInList(String s, String... list) {
    if (s == null) {
      return false;
    }
    for (String l : list) {
      if (s.endsWith(l)) {
        return true;
      }
    }
    return false;
  }

  public static boolean endsWithInList(String s, Collection<String> list) {
    if (s == null) {
      return false;
    }
    for (String l : list) {
      if (s.endsWith(l)) {
        return true;
      }
    }
    return false;
  }

  public static final int ONE_MB = 1024;
  public static final String GB = "Gb";
  public static final String MB = "Mb";
  public static final String KB = "Kb";
  public static final String BT = "b";

  public static String describeSize(int length) {
    if (length < 0) throw new IllegalArgumentException("File length of < 0  passed in...");

    if (length > Math.pow(ONE_MB, 3)) {
      return length / ((long) Math.pow(ONE_MB, 3)) + GB;
    }
    if (length > Math.pow(ONE_MB, 2)) {
      return length / ((long) Math.pow(ONE_MB, 2)) + MB;
    }
    if (length > ONE_MB) {
      return length / (ONE_MB) + KB;
    }
    return length + BT;
  }

  public static String describeSize(long length) {
    if (length < 0) throw new IllegalArgumentException("File length of < 0  passed in...");

    if (length > Math.pow(ONE_MB, 3)) {
      return length / ((long) Math.pow(ONE_MB, 3)) + GB;
    }
    if (length > Math.pow(ONE_MB, 2)) {
      return length / ((long) Math.pow(ONE_MB, 2)) + MB;
    }
    if (length > ONE_MB) {
      return length / (ONE_MB) + KB;
    }
    return length + BT;
  }

  public static List<byte[]> splitBytes(byte[] array, byte[] delimiter) {
    List<byte[]> byteArrays = new LinkedList<byte[]>();
    if (delimiter.length == 0)
    {
      return byteArrays;
    }
    int begin = 0;

    outer: for (int i = 0; i < array.length - delimiter.length + 1; i++)
    {
      for (int j = 0; j < delimiter.length; j++)
      {
        if (array[i + j] != delimiter[j])
        {
          continue outer;
        }
      }

      // If delimiter is at the beginning then there will not be any data.
      if (begin < i)
        byteArrays.add(Arrays.copyOfRange(array, begin, i));
      begin = i + delimiter.length;
    }

    // delimiter at the very end with no data following?
    if (begin != array.length)
      byteArrays.add(Arrays.copyOfRange(array, begin, array.length));

    return byteArrays;
  }

  final static int[] illegalChars = {34, 60, 62, 124, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 58, 42, 63, 92, 47};

  static {
    Arrays.sort(illegalChars);
  }

  public static int findinList(String[] list, String val) {
    for (int i = 0; i < list.length; i++) {
      if (val.equals(list[i])) {
        return i;
      }
    }
    return -1;
  }

  public static String toString(String[] expected) {
    return "['"+String.join("' | '", expected)+"']";
  }

  public static String lowBoundaryForDecimal(String value, int precision) {
    if (Utilities.noString(value)) {
      throw new FHIRException("Unable to calculate lowBoundary for a null decimal string");
    }
    return boundaryForDecimal(value, precision, false);
  }

  private static String applyPrecision(String v, int p, boolean down) {
    String nv = v;
    int dp = -1;
    if (nv.contains(".")) {
      dp = nv.indexOf(".");
      nv = nv.substring(0, dp)+nv.substring(dp+1);
    }
    String s = null;
    int d = p - getDecimalPrecision(v);
    if (d == 0) {
      s = nv;
    } else if (d > 0) {
      s = nv + padLeft("", '0', d);
    } else {
      int l = v.length();
      int ld = l+d;
      if (dp > -1) {
        ld--;
      }
      if (nv.charAt(ld) >= '5' && !down) {
        s = plusOne(nv.substring(0, ld));
        if (s.length() > ld && dp > -1) {
          // the carry added a leading digit (9.96 to 10.0), so the decimal point moves one place right
          dp++;
        }
      } else {
        s = nv.substring(0, ld);
      }
    }
    if (s.endsWith(".")) {
      s = s.substring(0, s.length()-1);
    }
    return dp == -1 || dp >= s.length() ? s : s.substring(0, dp)+"."+s.substring(dp);
  }

  private static String plusOne(String digits) {
    StringBuilder s = new StringBuilder(digits);
    for (int i = s.length()-1; i >= 0; i--) {
      if (s.charAt(i) == '9') {
        s.setCharAt(i, '0');
      } else {
        s.setCharAt(i, (char) (s.charAt(i)+1));
        return s.toString();
      }
    }
    return "1"+s;
  }

  private static String minusOne(String value) {
    StringBuffer s = new StringBuffer(value);
    for (int i = s.length()-1; i >= 0; i--) {
      if (s.charAt(i) == '0') {
        s.setCharAt(i, '9');
      } else if (s.charAt(i) != '.') {
        s.setCharAt(i, (char) (s.charAt(i)-1));
        break;
      }
    }
    return s.toString();
  }


  public static String highBoundaryForDecimal(String value, int precision) {
    if (Utilities.noString(value)) {
      throw new FHIRException("Unable to calculate highBoundary for a null decimal string");
    }
    return boundaryForDecimal(value, precision, true);
  }

  /**
   * The boundary is worked out from the digits as presented, since they carry the precision. If the value has an
   * exponent (9.5e2), that's done on the mantissa, and then the decimal point is moved, so 9.5e2 has the boundaries
   * 945 and 955 (to the requested precision). The result never has an exponent.
   */
  private static String boundaryForDecimal(String value, int precision, boolean high) {
    int exponent = 0;
    int e = Math.max(value.indexOf('e'), value.indexOf('E'));
    if (e > -1) {
      exponent = Integer.parseInt(value.substring(e+1));
      value = value.substring(0, e);
    }
    if (isZero(value)) {
      return high ? applyPrecision("0.50000000000000000000000000000", precision, false) : applyPrecision("-0.5000000000000000000000000", precision, true);
    } else if (value.startsWith("-")) {
      // the high boundary of a negative number is the negative of the low boundary of its magnitude, and vice versa
      return "-"+boundaryForPositiveDecimal(value.substring(1), exponent, precision, !high);
    } else {
      return boundaryForPositiveDecimal(value, exponent, precision, high);
    }
  }

  private static String boundaryForPositiveDecimal(String value, int exponent, int precision, boolean high) {
    String v = value.contains(".") ? value : value+".";
    String boundary = (high ? v : minusOne(v))+"50000000000000000000000000000";
    return applyPrecision(stripLeadingZeros(moveDecimalPoint(boundary, exponent)), precision, !high);
  }

  /**
   * moves the decimal point (which must be present) by places (right if positive, left if negative). The result always
   * has at least one digit on each side of the point
   */
  private static String moveDecimalPoint(String value, int places) {
    if (places == 0) {
      return value;
    }
    int dp = value.indexOf('.');
    String digits = value.substring(0, dp)+value.substring(dp+1);
    int ndp = dp+places;
    if (ndp < 1) {
      digits = padLeft("", '0', 1-ndp)+digits;
      ndp = 1;
    }
    if (ndp >= digits.length()) {
      digits = digits+padLeft("", '0', ndp+1-digits.length());
    }
    return digits.substring(0, ndp)+"."+digits.substring(ndp);
  }

  /**
   * minusOne leaves a leading zero behind when it borrows from the first digit (10 to 09)
   */
  private static String stripLeadingZeros(String value) {
    int i = 0;
    while (i < value.length()-1 && value.charAt(i) == '0' && value.charAt(i+1) != '.') {
      i++;
    }
    return value.substring(i);
  }

  private static boolean isZero(String value) {
    return value.replace(".", "").replace("-", "").replace("0", "").length() == 0;
  }

  public static Integer getDecimalPrecision(String value) {
    if (value.contains("e")) {
      value = value.substring(0, value.indexOf("e"));
    }
    if (value.contains(".")) {
      String[] decimalParts = value.split("\\.");
      return decimalParts[1].length();
    } else {
      return 0;
    }
  }


  public static String padInt(int i, int len) {
    return Utilities.padLeft(Integer.toString(i), ' ', len);
  }

  public static String padInt(long i, int len) {
    return Utilities.padLeft(Long.toString(i), ' ', len);
  }

  public static Object makeSingleLine(String text) {
    text = text.replace("\r", " ");
    text = text.replace("\n", " ");
    while (text.contains("  ")) {
      text = text.replace("  ", " ");
    }
    return text;
  }

  public static int parseInt(String value, int def) {
    if (isInteger(value)) {
      return Integer.parseInt(value);
    } else {
      return def;
    }
  }

  /**
   * Appends a text from a derived element to its base element.
   *
   * @param baseText The text set in the base element, or {@code null}.
   * @param derivedText The text set in the derived element, starting with "...".
   * @return The resulting text.
   */
  public static String appendDerivedTextToBase(@Nullable final String baseText,
      final String derivedText) {
    if (baseText == null) {
      return derivedText.substring(3);
    }
    return baseText + "\r\n" + derivedText.substring(3);
  }

  public static String getRelativeUrlPath(String root, String path) {
    String res = path.substring(root.length());
    if (res.startsWith("/")) {
      res = res.substring(1);
    }
    return res;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored, bounded, safe")
  public static boolean isValidCRName(String name) {
    return name != null && name.matches("[A-Z]([A-Za-z0-9_]){1,254}");
  }

  public static boolean isAllWhitespace(String s) {
    if (Utilities.noString(s)) {
      return true;
    }
    for (char ch : s.toCharArray()) {
      if (!isWhitespace(ch)) {
        return false;
      }
    }
    return true;
  }

  public static String trimWS(String s) {
    if (Utilities.noString(s)) {
      return s;
    }
    int start = 0;
    while (start < s.length() && isWhitespace(s.charAt(start))) {
      start++;      
    }
    if (start == s.length()) {
      return "";
    }
    int end = s.length() - 1;
    while (end >= 0 && isWhitespace(s.charAt(end))) {
      end--;      
    }
    if (start > end) {
      return "";
    }
    return s.substring(start, end+1);    
  }

  public static String trimProhibitedWS(String s) {
    final String prohibitedWhitespace = " \t\n\r";
    if (Utilities.noString(s)) {
      return s;
    }
    int start = 0;
    while (start < s.length() && prohibitedWhitespace.indexOf(s.charAt(start)) != -1) {
      start++;      
    }
    if (start == s.length()) {
      return "";
    }
    int end = s.length() - 1;
    while (end >= 0 && prohibitedWhitespace.indexOf(s.charAt(end)) != -1) {
      end--;      
    }
    if (start > end) {
      return "";
    }
    return s.substring(start, end+1);    
  }

  /**
   * Decode FHIR base64Binary content.
   *
   * FHIR says that base64Binary content does not include whitespace, but that readers should ignore it
   * (per RFC 4648), and before R5 line-wrapped content was common. So whitespace is always skipped.
   *
   * What happens to other characters that are not valid base64 depends on stripInvalid:
   * <ul>
   *   <li>false: this is as strict as {@link Base64#getDecoder()}: illegal characters, bad padding and
   *     content after the padding all throw an IllegalArgumentException with the JDK's message</li>
   *   <li>true: every character that is not in the base64 alphabet (A-Z, a-z, 0-9, '+', '/') or the
   *     padding character '=' is skipped, like whitespace. Padding is still checked: bad padding and
   *     content after the padding still throw, as does content that is the wrong length once the
   *     invalid characters are gone</li>
   * </ul>
   * (Don't use the MIME decoder or commons-codec as a substitute for stripInvalid = true: they skip illegal
   * characters, but are also lax about padding and trailing content, so they will "decode" any string at all.)
   *
   * This costs no more than Base64.getDecoder().decode(String), which copies the string into a byte[]
   * before decoding anyway; this just makes that copy itself and leaves the skipped characters out. When
   * there is nothing to skip, it is exactly that call. Note that when characters are skipped, the offset
   * in a 'incorrect ending byte at n' message is into the content without them.
   *
   * @param value the base64 content
   * @param stripInvalid true to skip all characters that are not valid base64, not just whitespace
   * @return the decoded bytes
   * @throws IllegalArgumentException if the content is not valid base64 (after skipping)
   */
  public static byte[] decodeBase64(String value, boolean stripInvalid) {
    int len = value.length();
    int skip = 0;
    for (int i = 0; i < len; i++) {
      if (isSkippedInBase64(value.charAt(i), stripInvalid)) {
        skip++;
      }
    }
    if (skip == 0) {
      return Base64.getDecoder().decode(value);
    }
    byte[] src = new byte[len - skip];
    int n = 0;
    for (int i = 0; i < len; i++) {
      char ch = value.charAt(i);
      if (!isSkippedInBase64(ch, stripInvalid)) {
        // a non-ASCII character is never valid base64. Map it to a character that isn't either, rather
        // than letting the cast truncate it into one that is (U+0141 would become 'A'). (When stripInvalid
        // is true, non-ASCII characters have already been skipped)
        src[n++] = ch < 0x80 ? (byte) ch : (byte) '?';
      }
    }
    return Base64.getDecoder().decode(src);
  }

  /**
   * Whether a character is left out of base64 content before it is decoded: always the ASCII whitespace
   * (space, tab, LF, VT, FF, CR - the same characters that {@link #isWhitespace(int)} accepts below 0x80),
   * and, if stripInvalid, anything else that isn't in the base64 alphabet or '='.
   */
  private static boolean isSkippedInBase64(char ch, boolean stripInvalid) {
    return stripInvalid ? !isBase64Char(ch) : isBase64Whitespace(ch);
  }

  private static boolean isBase64Whitespace(char ch) {
    return ch == ' ' || (ch >= 0x09 && ch <= 0x0D);
  }

  /**
   * The base64 alphabet (RFC 4648 table 1, not the URL safe one) plus the padding character
   */
  private static boolean isBase64Char(char ch) {
    return (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '+' || ch == '/' || ch == '=';
  }

  // from https://en.wikipedia.org/wiki/Whitespace_character#Unicode  
  public static boolean isWhitespace(int ch) {
    // Hot path: escapeJson calls this for nearly every character of every string
    // it writes. existsInList is varargs, so the old form allocated a fresh
    // int[25] on every call. The only sub-0x80 whitespace is 0x20 and the
    // 0x09-0x0D control range, so ASCII (the overwhelming majority of characters)
    // resolves in two comparisons; the rare Unicode space separators fall through
    // to a non-allocating switch. Behaviour is identical to the previous list.
    if (ch < 0x80) {
      return ch == 0x0020 || (ch >= 0x0009 && ch <= 0x000D);
    }
    switch (ch) {
      case 0x0085: case 0x00A0: case 0x1680:
      case 0x2000: case 0x2001: case 0x2002: case 0x2003: case 0x2004:
      case 0x2005: case 0x2006: case 0x2007: case 0x2008: case 0x2009: case 0x200A:
      case 0x2028: case 0x2029: case 0x202F: case 0x205F: case 0x3000:
        return true;
      default:
        return false;
    }
  }

  public static boolean stringsEqual(String s1, String s2) {
    if  (s1 == null && s2 == null) {
      return true;
    } else if (s1 == null) {
      return false;
    } else {
      return s1.equals(s2);
    }
  }

  public static String tail(String url) {
    int i = url.length()-1;
    while (i >= 0 && (isTokenChar(url.charAt(i)) || isDigit(url.charAt(i))) ) {
      i--;
    }
    if (i < 0) {
      return url;
    } else {
      return url.substring(i+1);
    }
  }

  public static List<String> strings(String... members) {
    List<String> ret = new ArrayList<>();
    for (String m : members) {
      ret.add(m);
    }
    return ret;
  }

  public static Set<String> stringSet(String... members) {
    Set<String> ret = new HashSet<>();
    for (String m : members) {
      ret.add(m);
    }
    return ret;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regexes sourced from known callers; reviewed in MappingAssistant")
  public static List<String> splitStrings(String src, String regex) {
    List<String> ret = new ArrayList<>();
    //Regexes sourced from known callers; reviewed in MappingAssistant
    String[] parts = src.split(regex);
    for (String m : parts) {
      ret.add(m);
    }
    return ret;
  }

  public static String stripPara(String p) {
    if (noString(p)) {
      return "";
    }
    p = p.trim();
    if (p.startsWith("<p>")) {
      p = p.substring(3);
    }
    if (p.endsWith("</p>")) {
      p = p.substring(0, p.length()-4);
    }
    return p;
  }

  public static String stripAllPara(String p) {
    if (noString(p)) {
      return "";
    }
    p = p.trim();
    if (p.startsWith("<p>")) {
      p = p.substring(3);
    }
    if (p.endsWith("</p>")) {
      p = p.substring(0, p.length()-4);
    }
    p = p.replace("</p>", " ");
    p = p.replace("<p>", "");
    while (p.contains("<p ")) {
      int start = p.indexOf("<p ");
      int end = start;
      while (end < p.length() && p.charAt(end) != '>') {
        end++;
      }
      p = p.substring(start, end);
    }
    return p;
  }



  //public static boolean !isWhitespace(String s) {
  //boolean ok = true;
  //for (int i = 0; i < s.length(); i++)
  //  ok = ok && Character.isWhitespace(s.charAt(i));
  //return ok;
  //
  //}


  public static boolean isTxFhirOrgServer(String s) {
    return Utilities.startsWithInList(s.replace("http://", "https://"), FhirSettings.getTxFhirProduction(), FhirSettings.getTxFhirDevelopment(), FhirSettings.getTxFhirLocal());
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  public static String[] splitLines(String txt) {
    //simple character class split; safe
    String[] lines = txt.split("\\r?\\n|\\r");
    return lines;
  }

  public static String rightTrim(String s) {
    // i is the last character that is not white space, or -1 if there is none
    int i = s.length()-1;
    while (i >= 0 && Character.isWhitespace(s.charAt(i))) {
      i--;
    }
    return i < 0 ? "" : s.substring(0, i+1);
  }

  public static String urlTail(String url) {
    if (url == null) {
      return null;
    }
    return url.contains("/") ? url.substring(url.lastIndexOf("/")+1) : url;
  }

  public static String pathTail(String path) {
    return path.substring(path.lastIndexOf('.') + 1);
  }

  public static String escapeSql(String s) {
    return s.replace("'", "''");
  }

  public static String[] simpleSplit(String cnt, String div) {
    if (cnt == null) {
      return new String[] {};
    }
    if (div != null && div.isEmpty() && !cnt.isEmpty()) {
      // each character on its own (as Java's and JavaScript's split do): an empty divider matches everywhere, and never moves on
      String[] res = new String[cnt.length()];
      for (int i = 0; i < cnt.length(); i++) {
        res[i] = cnt.substring(i, i + 1);
      }
      return res;
    }
    List<String> parts = new ArrayList<>();
    int cursor = 0;
    int last = 0;
    while (cursor < cnt.length()) {
      if (matches(cnt, div, cursor)) {
        parts.add(cnt.substring(last, cursor));
        cursor = cursor + div.length();
        last = cursor;
      } else {
        cursor++;
      }
    }
    parts.add(cnt.substring(last, cursor));
    return parts.toArray(new String[] {});
  }

  private static boolean matches(String cnt, String div, int cursor) {
    if (div.length() + cursor > cnt.length()) {
      return false;
    }
    for (int i = 0; i < div.length(); i++) {
      if (cnt.charAt(cursor+i) != div.charAt(i)) {
        return false;
      }
    }
    return true;
  }

  public static String stripEoln(String text) {
    if (text == null) {
      return "";
    }
    return text.replace("\r\n",  " ").replace("\n",  " ").replace("\r",  " ");
  }

  public static String extractDomain(String source) {
    try {
      URI uri = URI.create(source);
      return uri.getHost();
    } catch (Exception e) {
      return "??";
    }
  }

  public static boolean isValidHtmlAnchorChar(char c) {
    if ( (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
      return true;
    } 
    switch (c) {
    case '!':
    case '$':
    case '&':
    case '\'':
    case '(':
    case ')':
    case '*':
    case '+':
    case ',':
    case ';':
    case '=':
    case '.':
    case '_':
    case '-':
    case '~':
    case ':':
    case '@':
    case '/':
    case '?':
      return true;
    default:
      return false;
    }
  }

  public static boolean listValueStartsWith(String s, Set<String> list) {
    if (s == null || list == null) {
      return false;
    }
    for (String l : list) {
      if (l.startsWith(s)) {
        return true;
      }
    }
    return false;
  }

  public static String getDirectoryForURL(String url) {
    return url.contains("/") && url.lastIndexOf("/") > 10 ? url.substring(0, url.lastIndexOf("/")) : url;
  }

  public static List<String> copyAdd(List<String> oldList, String newItem) {
    List<String> newList = new ArrayList<>(oldList);
    newList.add(newItem);
    return newList;
  }

  public static String limitString(String text, int length) {
    text = text.trim();
    if (text.length() > length) {
      return text.substring(0, length-1)+"...";
    } else {
      return text;
    }
  }


  
}
