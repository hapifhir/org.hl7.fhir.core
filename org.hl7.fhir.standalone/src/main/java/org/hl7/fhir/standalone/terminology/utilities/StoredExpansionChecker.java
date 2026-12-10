package org.hl7.fhir.standalone.terminology.utilities;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptReferenceDesignationComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionParameterComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionPropertyComponent;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;

/**
 * Whether a value set's stored expansion (ValueSet.expansion, in the value set as it came: sent in the request,
 * or in a package) can answer a request - for $expand (and an import, which is expanded the same way) and for
 * $validate-code. The same rules as FHIRsmith's tx/library/stored-expansion.js (tx-ecosystem suite
 * 'stored-expansion', mode 'general').
 *
 * A stored expansion is an expansion made with the parameters in its expansion.parameter; one that isn't there
 * was the default. It can answer a request only if what the request asks for can be had from it:
 * - count, offset and filter are applied to it (they needn't match), and so are activeOnly, excludeNotForUI and
 *   excludeNested - unless it was made with a narrower one (activeOnly=true, and the request wants inactive
 *   codes, which aren't there)
 * - what can't be made from it must match: the display language (a request for the language it's in - by
 *   default, the value set's language, or the default, English - matches), designations, properties, the code
 *   system versions it was made from, the supplements used
 * - one that is only part of an expansion (paged), or was made with a text filter, isn't the value set, and
 *   can't answer anything else
 * For $validate-code only what decides membership matters: displays are checked against the code system, not
 * the stored expansion.
 *
 * When it can't, the caller expands the compose if it can; if it can't (there isn't one, or a code system it
 * includes isn't available), the request is refused (4xx) - a stored expansion made some other way is not the
 * answer to this request
 */
public class StoredExpansionChecker {


  /** What a request asks for, as far as a stored expansion goes */
  public static class Request {
    private boolean activeOnly;
    private boolean excludeNotForUI;
    private boolean excludePostCoordinated;
    private boolean includeDesignations;
    private final List<String[]> versionRules = new ArrayList<>(); // parameter name, system, version
    private String displayLanguage;
    private final List<String> designations = new ArrayList<>();
    private final List<String> properties = new ArrayList<>();
    private final List<String> supplements = new ArrayList<>();
    private String filter;

    /** The request, from the parameters of the operation */
    public static Request fromParameters(Parameters p) {
      Request r = new Request();
      if (p == null) {
        return r;
      }
      for (ParametersParameterComponent pp : p.getParameterList()) {
        String v = pp.hasValue() ? pp.getValue().primitiveValue() : null;
        if (v == null) {
          continue;
        }
        switch (pp.getName()) {
          case "activeOnly": r.activeOnly = "true".equals(v); break;
          case "excludeNotForUI": r.excludeNotForUI = "true".equals(v); break;
          case "excludePostCoordinated": r.excludePostCoordinated = "true".equals(v); break;
          case "includeDesignations": r.includeDesignations = "true".equals(v); break;
          case "system-version":
          case "force-system-version":
          case "check-system-version":
            if (v.contains("|")) {
              r.versionRules.add(new String[] { pp.getName(), v.substring(0, v.indexOf("|")), v.substring(v.indexOf("|") + 1) });
            }
            break;
          case "displayLanguage": r.displayLanguage = preferredLanguage(v); break;
          case "designation": r.designations.add(v); break;
          case "property": r.properties.add(v); break;
          case "useSupplement": r.supplements.add(v); break;
          case "filter": r.filter = v; break;
          default:
            break;
        }
      }
      return r;
    }

    public Request setActiveOnly(boolean activeOnly) {
      this.activeOnly = this.activeOnly || activeOnly;
      return this;
    }
  }

  /** Why a stored expansion can't answer a request: a message id, and its parameters after the value set's name */
  public static class Problem {
    private final String msgId;
    private final String[] args;

    private Problem(String msgId, String... args) {
      this.msgId = msgId;
      this.args = args;
    }

    public String getMsgId() {
      return msgId;
    }

    /** the parameters for the message: the value set's name, then the rest */
    public Object[] params(String label) {
      Object[] res = new Object[args.length + 1];
      res[0] = label;
      System.arraycopy(args, 0, res, 1, args.length);
      return res;
    }
  }

  /** the first language in an Accept-Language style list, or null for none (or *) */
  private static String preferredLanguage(String v) {
    @SuppressWarnings("checkstyle:stringImplicitPatternUsage") // single literal character splits don't compile a regex
    String first = v.split(",")[0].split(";")[0].trim();
    return Utilities.noString(first) || "*".equals(first) ? null : first;
  }

  /** How a value set is named in a message: url|version, else its id, else 'in the request' */
  public static String label(ValueSet vs) {
    if (vs.hasUrl()) {
      return vs.getVersionedUrl();
    } else if (vs.hasId()) {
      return vs.getIdBase();
    } else {
      return "in the request";
    }
  }

  /** the codes in the expansion: entries with a code (not the ones that only group others) */
  private static int countCodes(List<ValueSetExpansionContainsComponent> list) {
    int n = 0;
    for (ValueSetExpansionContainsComponent c : list) {
      n = n + (c.hasCode() ? 1 : 0) + countCodes(c.getContainsList());
    }
    return n;
  }

  private static int storedInt(ValueSetExpansionComponent exp, String name) {
    List<String> v = stored(exp, name);
    return !v.isEmpty() && Utilities.isInteger(v.get(0)) ? Integer.parseInt(v.get(0)) : 0;
  }

  private static List<String> stored(ValueSetExpansionComponent exp, String name) {
    List<String> res = new ArrayList<>();
    for (ValueSetExpansionParameterComponent p : exp.getParameterList()) {
      if (name.equals(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null) {
        res.add(p.getValue().primitiveValue());
      }
    }
    return res;
  }

  private static boolean storedBool(ValueSetExpansionComponent exp, String name) {
    List<String> v = stored(exp, name);
    return !v.isEmpty() && "true".equals(v.get(0));
  }

  /** The versions of a code system the stored expansion records using */
  private static Set<String> versionsUsed(ValueSetExpansionComponent exp, String system) {
    Set<String> versions = new LinkedHashSet<>();
    for (String name : new String[] { "used-codesystem", "version" }) {
      for (String v : stored(exp, name)) {
        int i = v.indexOf('|');
        if (i > 0 && v.substring(0, i).equals(system)) {
          versions.add(v.substring(i + 1));
        }
      }
    }
    versionsInContains(exp.getContainsList(), system, versions);
    return versions;
  }

  private static void versionsInContains(List<ValueSetExpansionContainsComponent> list, String system, Set<String> versions) {
    for (ValueSetExpansionContainsComponent c : list) {
      if (system.equals(c.getSystem()) && c.hasVersion()) {
        versions.add(c.getVersion());
      }
      versionsInContains(c.getContainsList(), system, versions);
    }
  }

  /** Whether the stored expansion has codes from the code system, or records using it */
  private static boolean usesSystem(ValueSetExpansionComponent exp, String system) {
    for (String name : new String[] { "used-codesystem", "version" }) {
      for (String v : stored(exp, name)) {
        int i = v.indexOf('|');
        if ((i < 0 ? v : v.substring(0, i)).equals(system)) {
          return true;
        }
      }
    }
    return containsSystem(exp.getContainsList(), system);
  }

  private static boolean containsSystem(List<ValueSetExpansionContainsComponent> list, String system) {
    for (ValueSetExpansionContainsComponent c : list) {
      if (system.equals(c.getSystem()) || containsSystem(c.getContainsList(), system)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a version of a code system (candidate) is one a request asks for (criteria): as the terminology engine
   * compares them (ValueSetProcessBase.versionsMatch - by the code system's version algorithm, so a SNOMED CT edition
   * on its own matches any version of that edition)
   */
  public interface VersionMatcher {
    boolean versionMatches(String system, String candidate, String criteria);
  }

  /**
   * Whether the value set fixes the version of a code system: it has includes for it, and they all have a version.
   * system-version is a default, for a code system whose version the value set doesn't fix
   */
  private static boolean composeFixesVersion(ValueSet vs, String system) {
    boolean any = false;
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      if (system.equals(inc.getSystem())) {
        if (!inc.hasVersion()) {
          return false;
        }
        any = true;
      }
    }
    return any;
  }

  /** the primary language subtag, lower case ('en' for 'en-US') */
  private static String primary(String lang) {
    int i = lang.indexOf('-');
    return (i < 0 ? lang : lang.substring(0, i)).toLowerCase(Locale.ROOT);
  }

  /**
   * Why a value set's stored expansion can't answer a request, if it can't (null if it can)
   * @param expand true for $expand (or an import), false for $validate-code
   */
  public static Problem problem(ValueSet vs, Request req, boolean expand, VersionMatcher matcher) {
    ValueSetExpansionComponent exp = vs.getExpansion();

    // only part of an expansion: a page of one. Servers echo offset = 0 and a big count on a complete expansion,
    // so it's a page if it doesn't start at the beginning, if the total says there's more, or (no total) if it
    // has filled the count it was made with (as the validator decides it, in ValueSetValidator)
    int n = countCodes(exp.getContainsList());
    int offset = exp.hasOffset() ? exp.getOffset() : storedInt(exp, "offset");
    if (offset > 0) {
      return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARTIAL, "offset " + offset);
    }
    if (exp.hasTotal()) {
      if (exp.getTotal() > n) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARTIAL, n + " of " + exp.getTotal() + " codes");
      }
    } else {
      int count = storedInt(exp, "count");
      if (count > 0 && n >= count) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARTIAL, n + " codes, made with count " + count);
      }
    }

    // made with a text filter: only some of the value set
    List<String> storedFilter = stored(exp, "filter");
    if (!storedFilter.isEmpty()) {
      boolean same = expand && req.filter != null && req.filter.trim().equalsIgnoreCase(storedFilter.get(0).trim());
      if (!same) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "filter", storedFilter.get(0), expand && req.filter != null ? req.filter : "");
      }
    }

    // made with a narrower selection than the request wants
    if (storedBool(exp, "activeOnly") && !req.activeOnly) {
      return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "activeOnly", "true", "false");
    }
    if (storedBool(exp, "excludeNotForUI") && !req.excludeNotForUI) {
      return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "excludeNotForUI", "true", "false");
    }
    if (storedBool(exp, "excludePostCoordinated") && !req.excludePostCoordinated) {
      return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "excludePostCoordinated", "true", "false");
    }

    // the code system versions it was made from
    for (String[] rule : req.versionRules) {
      if (!usesSystem(exp, rule[1])) {
        // a rule about a code system the stored expansion has nothing from (the context's system-version for
        // SNOMED CT, on a value set of LOINC codes): it doesn't apply
        continue;
      }
      if ("system-version".equals(rule[0]) && composeFixesVersion(vs, rule[1])) {
        // a default: the value set says which version, so it doesn't apply
        continue;
      }
      Set<String> used = versionsUsed(exp, rule[1]);
      boolean ok = !used.isEmpty();
      for (String u : used) {
        ok = ok && (u.equals(rule[2]) || matcher.versionMatches(rule[1], u, rule[2]));
      }
      if (!ok) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_VERSION, used.isEmpty() ? "(none recorded)" : String.join(", ", used), rule[1], rule[2], rule[0]);
      }
    }

    if (!expand) {
      // $validate-code checks displays against the code system: the rest doesn't matter
      return null;
    }

    // the display language: a request for the language it's in (by default, the value set's, or the default,
    // English) matches
    if (req.displayLanguage != null) {
      List<String> storedLang = stored(exp, "displayLanguage");
      String lang = !storedLang.isEmpty() ? storedLang.get(0) : vs.hasLanguage() ? vs.getLanguage() : "";
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage") // single literal character splits don't compile a regex
      String first = lang.split(",")[0].split(";")[0].trim();
      String effective = Utilities.noString(first) ? "en" : first;
      if (!primary(effective).equals(primary(req.displayLanguage))) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "displayLanguage", Utilities.noString(first) ? "(none: the default, en)" : first, req.displayLanguage);
      }
    }

    // designations
    if (req.includeDesignations && !storedBool(exp, "includeDesignations")) {
      return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_PARAMETER, "includeDesignations", "false", "true");
    }
    List<String> storedDesignations = stored(exp, "designation");
    for (String d : req.designations) {
      if (!storedDesignations.contains(d)) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_MISSING, "designation", d);
      }
    }

    // properties: each one asked for must be one it has (by code or uri); '*' is all of them, which it can't be
    // said to have unless it was made that way
    List<String> storedProperties = stored(exp, "property");
    for (String p : req.properties) {
      if (storedProperties.contains(p) || storedProperties.contains("*")) {
        continue;
      }
      boolean declared = false;
      for (ValueSetExpansionPropertyComponent d : exp.getPropertyList()) {
        declared = declared || p.equals(d.getCode()) || p.equals(d.getUri());
      }
      if ("*".equals(p) || !declared) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_MISSING, "property", p);
      }
    }

    // the supplements: each one the request (or the value set) uses must have been used
    List<String> used = stored(exp, "used-supplement");
    Set<String> wanted = new LinkedHashSet<>(req.supplements);
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValue() && ext.getValue().primitiveValue() != null) {
        wanted.add(ext.getValue().primitiveValue());
      }
    }
    for (String s : wanted) {
      String url = s.contains("|") ? s.substring(0, s.indexOf("|")) : s;
      boolean found = false;
      for (String u : used) {
        String uu = u.contains("|") ? u.substring(0, u.indexOf("|")) : u;
        found = found || u.equals(s) || (uu.equals(url) && !s.contains("|"));
      }
      if (!found) {
        return new Problem(I18nConstants.VALUESET_STORED_EXPANSION_MISSING, "supplement", s);
      }
    }
    return null;
  }

  /**
   * Whether a text filter ($expand filter) matches a code: each word of the filter starts a word of the display
   * or of a designation (case doesn't matter), or the code starts with the filter
   */
  public static boolean passesFilter(String filter, ValueSetExpansionContainsComponent c) {
    List<String> names = new ArrayList<>();
    if (c.hasDisplay()) {
      names.add(c.getDisplay());
    }
    for (ConceptReferenceDesignationComponent d : c.getDesignationList()) {
      if (d.hasValue()) {
        names.add(d.getValue());
      }
    }
    return passesFilter(filter, c.getCode(), names);
  }

  /**
   * Whether a text filter ($expand filter) matches a code: each word of the filter starts a word of one of the names
   * (the display, the designations - case doesn't matter), or the code starts with the filter
   */
  public static boolean passesFilter(String filter, String code, List<String> names) {
    if (Utilities.noString(filter)) {
      return true;
    }
    if (code != null && code.toLowerCase(Locale.ROOT).startsWith(filter.trim().toLowerCase(Locale.ROOT))) {
      return true;
    }
    String[] wanted = words(filter.toLowerCase(Locale.ROOT));
    if (wanted.length == 0) {
      // a filter with no words in it ('*') has nothing for a name to match: only the code can match it
      return false;
    }
    for (String name : names) {
      String[] words = words(name.toLowerCase(Locale.ROOT));
      boolean all = true;
      for (String w : wanted) {
        if (w.isEmpty()) {
          continue;
        }
        boolean one = false;
        for (String word : words) {
          one = one || word.startsWith(w);
        }
        all = all && one;
      }
      if (all) {
        return true;
      }
    }
    return false;
  }

  /**
   * The words of a filter or a display: runs of letters and numbers - anything else separates words.
   * (done by hand, not with a regex)
   */
  private static String[] words(String s) {
    List<String> res = new ArrayList<>();
    StringBuilder b = new StringBuilder();
    int i = 0;
    while (i < s.length()) {
      int cp = s.codePointAt(i);
      if (isWordChar(cp)) {
        b.appendCodePoint(cp);
      } else if (b.length() > 0) {
        res.add(b.toString());
        b.setLength(0);
      }
      i += Character.charCount(cp);
    }
    if (b.length() > 0) {
      res.add(b.toString());
    }
    return res.toArray(new String[0]);
  }

  // \p{L} or \p{N}
  private static boolean isWordChar(int cp) {
    if (Character.isLetter(cp)) {
      return true;
    }
    int t = Character.getType(cp);
    return t == Character.DECIMAL_DIGIT_NUMBER || t == Character.LETTER_NUMBER || t == Character.OTHER_NUMBER;
  }

}
