package org.hl7.fhir.utilities.i18n;

import java.util.ArrayList;
import java.util.List;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistry;

public class LanguageTag {

  private String code;
  private String language;
  private String script;
  private String region;
  private String variant;
  private String extension;
  private List<String> extLang;
  private List<String> privateUse;
  private LanguageSubtagRegistry registry;

  public LanguageTag(LanguageSubtagRegistry registry, String code) {
    this.registry = registry;
    this.code = code;

    if (!Utilities.noString(code)) {
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
      //single literal character split
      String[] parts = code.split("\\-");
      int c = 0;
      int t = parts.length;
      if (!registry.hasLanguage(parts[c])) {
        throw new FHIRException("Invalid Language code '"+parts[c]+'"');
      } else {
        language = parts[c];
        c++;
        for (int i = 1; i <= 3; i++) {
          if (c < t && registry.hasExtLanguage(parts[c])) {
            if (extLang == null) {
              extLang = new ArrayList<>();
            }
            extLang.add(parts[c]);
            c++;
          }        
        }

        if (c < t && registry.hasScript(parts[c])) {
          script = parts[c];
          c++;
        }

        if (c < t && registry.hasRegion(parts[c])) {
          region = parts[c];
          c++;
        }
        if (c < t && registry.hasVariant(parts[c])) {
          variant = parts[c];
          c++;
        }
        while (c < t && parts[c].startsWith("x")) {
          if (privateUse == null) {
            privateUse = new ArrayList<>();
          }
          privateUse.add(parts[c]);
          c++;
        }
        if (c < t) {
          throw new FHIRException( "Unable to recognise part "+(c+1)+" ('"+parts[c]+"') as a valid language part");
        }

      }                                  
    }
  }

  public String getCode() {
    return code;
  }

  public String getLanguage() {
    return language;
  }

  public String getScript() {
    return script;
  }

  public String getRegion() {
    return region;
  }

  public String getVariant() {
    return variant;
  }

  public String getExtension() {
    return extension;
  }

  public List<String> getExtLang() {
    return extLang;
  }

  public List<String> getPrivateUse() {
    return privateUse;
  }

  public String present() {
    StringBuilder b = new StringBuilder();
    b.append(registry.getLanguage(language).getDisplay());
    if (region != null) {
      b.append("/");
      b.append(registry.getRegion(region).getDisplay()); 
    }
    if (script != null || variant != null) {
      CommaSeparatedStringBuilder cb = new CommaSeparatedStringBuilder();
      if (script != null) {
        cb.append("Script="+ registry.getScript(script).getDisplay());
        if (variant != null) {
          cb.append("Variant="+ registry.getVariant(variant).getDisplay());
        }
        b.append(" (");
        b.append(cb.toString());
        b.append(")");
      }
    }
    return b.toString();

  }

  /**
   * The irregular grandfathered tags (RFC 5646 section 2.1): well-formed, though they don't fit the syntax
   */
  private static final String[] IRREGULAR = { "en-gb-oed", "i-ami", "i-bnn", "i-default", "i-enochian", "i-hak",
    "i-klingon", "i-lux", "i-mingo", "i-navajo", "i-pwn", "i-tao", "i-tay", "i-tsu", "sgn-be-fr", "sgn-be-nl", "sgn-ch-de" };

  /**
   * Whether the code is a well-formed language tag (RFC 5646 section 2.2.9): it fits the syntax (section 2.1),
   * and no variant or extension singleton appears twice. Only the syntax: whether the subtags are in the registry
   * isn't checked (the constructor does that)
   */
  @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
  //single literal character split
  public static boolean isWellFormed(String code) {
    if (Utilities.noString(code) || code.startsWith("-") || code.endsWith("-") || code.contains("--")) {
      return false;
    }
    // checked before lowercasing: toLowerCase turns some non-ASCII characters into ASCII ones (U+212A, the Kelvin sign, becomes k)
    if (!isAsciiAlphaNumOrHyphen(code)) {
      return false;
    }
    String lc = code.toLowerCase(java.util.Locale.ROOT);
    if (Utilities.existsInList(lc, IRREGULAR)) {
      return true;
    }
    String[] parts = lc.split("\\-");
    for (String part : parts) {
      if (part.length() > 8 || !isAlphaNum(part)) {
        return false;
      }
    }
    int c = 0;
    if ("x".equals(parts[0])) {
      return isPrivateUse(parts, 0);
    }
    // language: 2-3 letters with up to 3 extlangs of 3 letters, or 4-8 letters
    if (!isAlpha(parts[c]) || parts[c].length() < 2) {
      return false;
    }
    boolean shortLang = parts[c].length() <= 3;
    c++;
    if (shortLang) {
      for (int i = 0; i < 3 && c < parts.length && parts[c].length() == 3 && isAlpha(parts[c]); i++) {
        c++;
      }
    }
    // script: 4 letters
    if (c < parts.length && parts[c].length() == 4 && isAlpha(parts[c])) {
      c++;
    }
    // region: 2 letters or 3 digits
    if (c < parts.length && ((parts[c].length() == 2 && isAlpha(parts[c])) || (parts[c].length() == 3 && isDigits(parts[c])))) {
      c++;
    }
    // variants: 5-8 alphanumerics, or a digit and 3 alphanumerics. None twice
    List<String> variants = new ArrayList<>();
    while (c < parts.length && (parts[c].length() >= 5 || (parts[c].length() == 4 && Character.isDigit(parts[c].charAt(0))))) {
      if (variants.contains(parts[c])) {
        return false;
      }
      variants.add(parts[c]);
      c++;
    }
    // extensions: a singleton (not x) and one or more subtags of 2-8 alphanumerics. No singleton twice
    List<String> singletons = new ArrayList<>();
    while (c < parts.length && parts[c].length() == 1 && !"x".equals(parts[c])) {
      if (singletons.contains(parts[c])) {
        return false;
      }
      singletons.add(parts[c]);
      c++;
      int count = 0;
      while (c < parts.length && parts[c].length() >= 2) {
        count++;
        c++;
      }
      if (count == 0) {
        return false;
      }
    }
    // private use: x and one or more subtags of 1-8 alphanumerics
    if (c < parts.length && "x".equals(parts[c])) {
      return isPrivateUse(parts, c);
    }
    return c == parts.length;
  }

  private static boolean isPrivateUse(String[] parts, int c) {
    return c < parts.length - 1; // the parts after the x are already known to be 1-8 alphanumerics
  }

  private static boolean isAsciiAlphaNumOrHyphen(String s) {
    for (char ch : s.toCharArray()) {
      if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == '-')) {
        return false;
      }
    }
    return true;
  }

  private static boolean isAlpha(String s) {
    for (char ch : s.toCharArray()) {
      if (ch < 'a' || ch > 'z') {
        return false;
      }
    }
    return true;
  }

  private static boolean isDigits(String s) {
    for (char ch : s.toCharArray()) {
      if (ch < '0' || ch > '9') {
        return false;
      }
    }
    return true;
  }

  private static boolean isAlphaNum(String s) {
    if (s.isEmpty()) {
      return false;
    }
    for (char ch : s.toCharArray()) {
      if (!((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9'))) {
        return false;
      }
    }
    return true;
  }

}
