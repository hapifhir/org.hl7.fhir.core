package org.hl7.fhir.utilities.i18n;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;

public class AcceptLanguageHeader {

  public class LanguageSorter implements Comparator<LanguagePreference> {

    @Override
    public int compare(LanguagePreference o1, LanguagePreference o2) {
      if (o1.getValue() == o2.getValue()) {
        return o1.getOrder() - o2.getOrder();
      } else if (o1.getValue() > o2.getValue()) {
        return -1;
      } else {
        return 1;
      }
    }

  }

  public class LanguagePreference {
    private int order;
    private String lang;
    private double value;
    private boolean auto;
    
    public String getLang() {
      return lang;
    }
    public double getValue() {
      return value;
    }
    
    public int getOrder() {
      return order;
    }
    public boolean isAuto() {
      return auto;
    }
    public LanguagePreference(int order, String lang, double value, boolean auto) {
      super();
      this.order = order;
      this.lang = lang;
      this.value = value;
      this.auto = auto;
    }

    @Override
    public String toString() {
      if (value == 1) {
        return lang;
      } else {
        @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
        //anchored, safe
        String formattedValue = String.format("%.6f", value).replaceAll("(\\.\\d+?)0*$", "$1");
        return lang+"; q="+formattedValue; //Double.toString(value);
      }
    }

    /**
     * this preference as it is written in a header or a displayLanguage parameter: "it;q=0.8", no space
     */
    public String toHeaderValue() {
      if (value == 1) {
        return lang;
      } else {
        // q has at most 3 decimal places (RFC 9110), and is written without trailing zeros: q=0, q=0.8.
        // The quality was parsed as a float, so round before trimming; and always '.', whatever the locale
        String q = new java.math.BigDecimal(String.format(java.util.Locale.ROOT, "%.3f", value)).stripTrailingZeros().toPlainString();
        return lang+";q="+q;
      }
    }
    public boolean matches(String dispLang) {
      return lang != null && lang.equals(dispLang);
    }
  }

  private String source;
  private List<LanguagePreference> langs = new ArrayList<>();
  private boolean doWildcard;
  
  public String getSource() {
    return source;
  }

  public List<LanguagePreference> getLangs() {
    return langs;
  }

  public AcceptLanguageHeader(String source, boolean doWildcard) {
    super();
    this.doWildcard = doWildcard;
    this.source = source == null ? "" : source;
    process(source, langs, doWildcard);
  }

  private void process(String src, List<LanguagePreference> list, boolean doWildcard) {
    list.clear();
    boolean wildcard = false;
    int offset = langs.size();
    if (!Utilities.noString(src)) {
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
      //single literal character split
      String[] parts = src.split("\\,");
      for (int i = 0; i < parts.length; i++) {
        String lang = parts[i].trim();
        double weight = 1;
        if (lang.contains(";")) {
          String w = lang.substring(lang.indexOf(";")+1);
          if (w.contains("=")) {
            w = w.substring(w.indexOf("=")+1);
          }
          lang = lang.substring(0, lang.indexOf(";"));
          weight = Float.valueOf(w);
        }
        if (!Utilities.noString(lang)) {
          list.add(new LanguagePreference(i+offset, lang, weight, false));
          wildcard = wildcard || "*".equals(lang);
        }
      }
    }
    if (!wildcard && doWildcard) {
      list.add(new LanguagePreference(100, "*", 0.01, true));
    }
    Collections.sort(list, new LanguageSorter());

  }

  public boolean hasChosen() {
    for (LanguagePreference lang : langs) {
      if (lang.value == 1) {
        return true;
      }
    }
    return false;
  }
  public String getChosen() {
    for (LanguagePreference lang : langs) {
      if (lang.value == 1) {
        return lang.lang;
      }
    }
    return null;
  }

  public void add(String language) {
    List<LanguagePreference> list = new ArrayList<>();
    process(language, list, false);
    for (LanguagePreference lang : list) {
      LanguagePreference existing = getByLang(langs, lang.lang);
      if (existing == null) {
        langs.add(lang);
      } else {
        existing.auto = false;
        existing.value = lang.value;
      }
    }
    Collections.sort(langs, new LanguageSorter());
    source = toString();
  }

  private LanguagePreference getByLang(List<LanguagePreference> list, String lang) {
    for (LanguagePreference l : list) {
      if (l.lang.equals(lang)) {
        return l;
      }
    }
    return null;
  }

  public AcceptLanguageHeader copy() {
    return new AcceptLanguageHeader(toString(), doWildcard);
  }

  @Override
  public String toString() {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (LanguagePreference lang : langs) {
      if (!lang.isAuto()) {
       b .append(lang.toString());
      }
    }
    return b.toString();
  }

  /**
   * The languages in the form a displayLanguage parameter (or an Accept-Language header) takes:
   * "en,it;q=0.8,*" - no spaces. toString() is the readable form, with spaces, and is also
   * used for source and copy(), so it is left as it is.
   */
  public String toParameterValue() {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(",");
    for (LanguagePreference lang : langs) {
      if (!lang.isAuto()) {
        b.append(lang.toHeaderValue());
      }
    }
    return b.toString();
  }

  @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
  //False positive: not using String.matches
  public boolean matches(String dispLang) {
    for (LanguagePreference lp : langs) {
      if (lp.matches(dispLang)) {
        return true;
      }
    }
    return false;
  }


  /**
   * An Accept-Language header with the entries that can't be read left out (RFC 9110 section 12.5.4: a server
   * ignores what it can't read, rather than refusing the request): an entry is read if its language is * or a
   * well-formed language tag (LanguageTag.isWellFormed), and any parameter it has is a weight (q=0 to 1). The
   * entries that are read are given as they were. The header as it is if every entry is read, and null if none is
   */
  @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
  //single literal character split
  public static String readableEntries(String header) {
    if (Utilities.noString(header)) {
      return header;
    }
    List<String> readable = new ArrayList<>();
    boolean skipped = false;
    for (String part : header.split("\\,")) {
      String entry = part.trim();
      if (isReadable(entry)) {
        readable.add(entry);
      } else if (!entry.isEmpty()) {
        skipped = true;
      }
    }
    if (!skipped) {
      return header;
    }
    return readable.isEmpty() ? null : String.join(",", readable);
  }

  private static boolean isReadable(String entry) {
    String lang = entry;
    if (entry.contains(";")) {
      lang = entry.substring(0, entry.indexOf(";")).trim();
      String w = entry.substring(entry.indexOf(";") + 1).trim();
      if (!(w.startsWith("q=") || w.startsWith("Q=")) || !isQValue(w.substring(2))) {
        return false;
      }
    }
    return "*".equals(lang) || LanguageTag.isWellFormed(lang);
  }

  /**
   * Whether the value is a weight as RFC 9110 section 12.4.2 writes it: 0 or 1, with up to three decimal places
   * ("0", "0.5", "0.125", "1", "1.000" - not "1.5", ".5", "5e-1" or "NaN")
   */
  private static boolean isQValue(String v) {
    if (v.isEmpty() || (v.charAt(0) != '0' && v.charAt(0) != '1')) {
      return false;
    }
    if (v.length() == 1) {
      return true;
    }
    if (v.charAt(1) != '.' || v.length() > 5) {
      return false;
    }
    for (int i = 2; i < v.length(); i++) {
      char ch = v.charAt(i);
      if (v.charAt(0) == '1' ? ch != '0' : (ch < '0' || ch > '9')) {
        return false;
      }
    }
    return true;
  }

}
