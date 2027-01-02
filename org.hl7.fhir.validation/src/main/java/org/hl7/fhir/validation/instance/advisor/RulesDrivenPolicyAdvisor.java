package org.hl7.fhir.validation.instance.advisor;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.validation.IMessagingServices;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidationFrame;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import javax.annotation.Nonnull;

@Slf4j
public class RulesDrivenPolicyAdvisor extends BasePolicyAdvisorForFullValidation {

  private IValidationPolicyAdvisor base;
  
  public RulesDrivenPolicyAdvisor(ReferenceValidationPolicy refpol, Set<String> referencesTo) {
    super(refpol, referencesTo);
    base = null;
  }

  public RulesDrivenPolicyAdvisor(IValidationPolicyAdvisor base) {
    super(base.getReferencePolicy(), base.getCheckReferencesTo());
    this.base = base;
  }

  private class SuppressMessageRule {
    private String id;
    private String path;
    private String[] pathSegments;
    private boolean regex;
    
    protected SuppressMessageRule(@Nonnull String id, String path, boolean regex) {
      super();
      this.id = id;
      this.path = path;
      this.pathSegments = splitPath(path);
      this.regex = regex;
    }

    protected SuppressMessageRule(@Nonnull String id) {
      super();
      this.id = id;
    }

    public boolean matches(@Nonnull String mid, @Nonnull String path, String[] p, Object... theMessageArguments) {
      if (regex) {
        try {
          return stringMatches(id, mid) && regexMatches(this.path, path);
        } catch (TimeoutException e) {
          throw new FHIRException("The advisor rule that suppresses the message '" + id + "' could not be evaluated: the regular expression '" + this.path + "' took too long on the path '" + path + "'", e);
        }
      } else {
        return stringMatches(id, mid) && pathMatches(pathSegments, p);
      }
    }
  }
  
  // string matching 

  boolean pathMatches(String[] specifier, String[] actual) {
    if (specifier == null) {
      return true;
    }
    for (int i = 0; i < specifier.length; i++) {
      if (i == actual.length) {
        return false;
      } else if (!pathSegmentMatches(specifier[i], actual[i])) {
        return false;
      }
    }
    if (actual.length > specifier.length) {
      return specifier[specifier.length-1].equals("*");
    } else {
      return true;
    }
  }

  boolean pathSegmentMatches(String specifier, String actual) {
    if ("*".equals(specifier)) {
      return true;
    } else if (!specifier.contains("[")) {
      if (actual.contains("[")) {
        actual = actual.substring(0, actual.indexOf("["));
      }
      return specifier.equals(actual);
    } else {      
      return specifier.equals(actual);
    }
  }

  boolean stringMatches(String specifier, @Nonnull String actual) {
    if (specifier == null) {
      return true;
    } else if (specifier.endsWith("*")) {
      return specifier.substring(0, specifier.length()-1).equalsIgnoreCase(actual.substring(0, Integer.min(specifier.length()-1, actual.length())));      
    } else {
      return specifier.equalsIgnoreCase(actual);
    }
  }
  
  boolean regexMatches(String specifier, @Nonnull String actual) throws TimeoutException {
    if (specifier == null) {
      return true;
    } else {
      return RegexTimeout.matches(actual, specifier);
    }
  }
  
  private List<SuppressMessageRule> suppressMessageRules = new ArrayList<>();
  private int suppressed = 0;

  protected void addSuppressMessageRule(@Nonnull String id, String path, boolean regex) {
    log.debug("SuppressingRule was added for: " + id + " at path " + path + " as regex?: " + regex);
    // check the rule now: a rule that can't be evaluated would otherwise stop the validation at the first message with this id
    if (path == null) {
      throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': no path");
    } else if (regex) {
      String err = RegexTimeout.syntaxError(path);
      if (err != null) {
        throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': the regular expression '" + path + "' is not valid: " + err);
      }
    } else if (!path.isEmpty() && path.replace(".", "").isEmpty()) {
      // a path of dots only has no segments to match
      throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': the path '" + path + "' is not valid");
    }
    suppressMessageRules.add(new SuppressMessageRule(id, path, regex));
  }
  
  /**
   * Add a rule that suppresses a message, as it is written in an advisor file: {id}, {id}@{path} or {id}@^{regex}
   */
  protected void addSuppression(@Nonnull String s) {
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

  protected void addSuppressMessageRule(@Nonnull String id) {
    log.debug("SuppressingRule was added for: " + id);
    suppressMessageRules.add(new SuppressMessageRule(id));
  }

  // ------------------------------------------------------------------------------------------
  // Rules that control what validation runs. See documentation/advisor-framework.md
  //
  // The rules are loaded before the validator is used, and don't change after that, so
  // evaluating them is thread safe
  // ------------------------------------------------------------------------------------------

  /** The kinds of rule, with the filters and the options that each of them allows */
  enum RuleKind {
    RESOURCE("resource", new String[] { "path", "type", "structure" }, new String[] { "base", "stated", "meta" }),
    ELEMENT("element", new String[] { "path", "structure", "id" }, new String[] { "cardinality", "invariants", "bindings", "additional-bindings", "status", "fixed" }),
    INVARIANT("invariant", new String[] { "path", "structure", "id", "key" }, new String[] { "check", "warning" }),
    CODED("coded", new String[] { "path", "structure", "id", "type", "kind", "binding", "valueSet", "system" },
        new String[] { "vs-check", "vs-check-this-code", "not-found", "invalid-code", "invalid-display", "cannot-infer", "code-rule", "vs-invalid", "status" }),
    REFERENCE("reference", new String[] { "path", "structure", "id", "url", "destination" }, new String[] { "exists", "type", "valid" }),
    CONTAINED("contained", new String[] { "path", "kind", "type", "id", "containerType", "containerId", "structure", "elementId" }, new String[] { "type", "valid" }),
    SPECIAL("special", new String[] { "path", "rule", "type" }, new String[] { "check" });

    private final String code;
    private final String[] filters;
    private final String[] options;

    RuleKind(String code, String[] filters, String[] options) {
      this.code = code;
      this.filters = filters;
      this.options = options;
    }

    static RuleKind fromCode(String code) {
      for (RuleKind k : values()) {
        if (k.code.equals(code)) {
          return k;
        }
      }
      return null;
    }

    private static String codes() {
      List<String> list = new ArrayList<>();
      for (RuleKind k : values()) {
        list.add(k.code);
      }
      return String.join(", ", list);
    }
  }

  /** What the validator knows at the point it asks: the values that a filter can be tested against */
  private interface RuleFacts {
    /** the values for the filter (a filter matches if any one of them does). Nulls are ignored */
    String[] values(String filterName);
  }

  private static final String[] NO_VALUES = new String[0];

  private final class RuleFilter {
    private final String name;
    private final String value;
    private final boolean regex;
    private final String[] pathSegments;

    private RuleFilter(String name, String value) {
      this.name = name;
      this.regex = value.startsWith("^");
      this.value = regex ? value.substring(1) : value;
      this.pathSegments = !regex && "path".equals(name) ? splitPath(this.value) : null;
    }

    private boolean matches(String path, String[] actualSegments, RuleFacts facts) throws TimeoutException {
      if ("path".equals(name)) {
        return regex ? regexMatches(value, path) : pathMatches(pathSegments, actualSegments);
      }
      for (String v : facts.values(name)) {
        if (v != null && (regex ? regexMatches(value, v) : wildcardMatches(value, v))) {
          return true;
        }
      }
      return false;
    }
  }

  private final class AdvisorRule {
    private final List<RuleFilter> filters;
    private final Object advice; // what the rule says to do, in the form that the method for the kind of rule returns
    private final boolean usesPathSegments;
    private final String description; // the rule as it is named in an error

    private AdvisorRule(String description, List<RuleFilter> filters, Object advice) {
      this.description = description;
      this.filters = filters;
      this.advice = advice;
      boolean segs = false;
      for (RuleFilter f : filters) {
        segs = segs || f.pathSegments != null;
      }
      this.usesPathSegments = segs;
    }

    private boolean matches(String path, String[] actualSegments, RuleFacts facts) {
      for (RuleFilter f : filters) {
        try {
          if (!f.matches(path, actualSegments, facts)) {
            return false;
          }
        } catch (TimeoutException e) {
          throw new FHIRException("The advisor rule '" + description + "' could not be evaluated at " + path + ": the regular expression '" + f.value + "' for the filter '" + f.name + "' took too long", e);
        }
      }
      return true;
    }
  }

  private final Map<RuleKind, List<AdvisorRule>> rules = new EnumMap<>(RuleKind.class);

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "split on a literal '.'; not a pattern that can backtrack")
  private static String[] splitPath(String path) {
    return path.split("\\.");
  }

  /**
   * The path without the comments that the validator adds to it to say which resource a nested resource is
   * (a slash-star comment with the type and id, after the name of the element that holds the resource)
   */
  static String stripComments(@Nonnull String path) {
    int start = path.indexOf("/*");
    if (start < 0) {
      return path;
    }
    StringBuilder b = new StringBuilder();
    int i = 0;
    while (start >= 0) {
      b.append(path, i, start);
      int end = path.indexOf("*/", start + 2);
      if (end < 0) {
        return b.toString();
      }
      i = end + 2;
      start = path.indexOf("/*", i);
    }
    b.append(path, i, path.length());
    return b.toString();
  }

  /** the values that the filters with a fixed set of values can have, or null if the filter can have any value */
  private static String[] knownValues(RuleKind kind, String filter) {
    switch (kind) {
    case CODED:
      if ("binding".equals(filter)) {
        return new String[] { "primary", "additional", "max", "none" };
      } else if ("kind".equals(filter)) {
        List<String> list = new ArrayList<>(List.of("required", "extensible", "preferred", "example"));
        for (AdditionalBindingPurpose p : AdditionalBindingPurpose.values()) {
          list.add(p.name().toLowerCase(Locale.ROOT));
        }
        return list.toArray(NO_VALUES);
      }
      return null;
    case REFERENCE:
      if ("destination".equals(filter)) {
        List<String> list = new ArrayList<>();
        for (ReferenceDestinationType t : ReferenceDestinationType.values()) {
          list.add(t.toCode());
        }
        return list.toArray(NO_VALUES);
      }
      return null;
    case CONTAINED:
      if ("kind".equals(filter)) {
        List<String> list = new ArrayList<>();
        for (Element.SpecialElement s : Element.SpecialElement.values()) {
          if (containedKind(s) != null) {
            list.add(containedKind(s));
          }
        }
        return list.toArray(NO_VALUES);
      }
      return null;
    case SPECIAL:
      if ("rule".equals(filter)) {
        List<String> list = new ArrayList<>();
        for (SpecialValidationRule r : SpecialValidationRule.values()) {
          list.add(r.name());
        }
        return list.toArray(NO_VALUES);
      }
      return null;
    default:
      return null;
    }
  }

  /** case insensitive match, where * in the specifier matches any run of characters (including none) */
  static boolean wildcardMatches(@Nonnull String specifier, @Nonnull String actual) {
    int s = 0;
    int a = 0;
    int star = -1;
    int mark = 0;
    while (a < actual.length()) {
      if (s < specifier.length() && specifier.charAt(s) == '*') {
        star = s++;
        mark = a;
      } else if (s < specifier.length() && Character.toLowerCase(specifier.charAt(s)) == Character.toLowerCase(actual.charAt(a))) {
        s++;
        a++;
      } else if (star >= 0) {
        s = star + 1;
        a = ++mark;
      } else {
        return false;
      }
    }
    while (s < specifier.length() && specifier.charAt(s) == '*') {
      s++;
    }
    return s == specifier.length();
  }

  /**
   * Add a rule that controls what validation runs. The rule is checked now: one that names a kind of rule, a
   * filter or an option that doesn't exist, or that can't be evaluated, is refused (IllegalArgumentException)
   *
   * @param kind the kind of rule: resource, element, invariant, coded, reference, contained or special
   * @param filters the filters, in pairs: name, value (see the documentation for the filters of each kind of rule).
   *   The rule applies when all of them match; with no filters, it always applies
   * @param options what to check when the rule applies. Anything not listed is not checked
   */
  protected void addRule(@Nonnull String kind, @Nonnull List<String> filters, @Nonnull List<String> options) {
    RuleKind k = RuleKind.fromCode(kind);
    if (k == null) {
      throw new IllegalArgumentException("Unknown kind of rule '" + kind + "' (expected one of " + RuleKind.codes() + ")");
    }
    if (filters.size() % 2 != 0) {
      throw new IllegalArgumentException("Invalid " + kind + " rule: the filters must be name, value pairs");
    }
    List<RuleFilter> list = new ArrayList<>();
    Set<String> names = new LinkedHashSet<>();
    for (int i = 0; i < filters.size(); i += 2) {
      String name = filters.get(i);
      String value = filters.get(i + 1);
      if (name == null || !Utilities.existsInList(name, k.filters)) {
        throw new IllegalArgumentException("Invalid " + kind + " rule: unknown filter '" + name + "' (expected one of " + String.join(", ", k.filters) + ")");
      }
      if (!names.add(name)) {
        throw new IllegalArgumentException("Invalid " + kind + " rule: the filter '" + name + "' is repeated");
      }
      if (Utilities.noString(value)) {
        throw new IllegalArgumentException("Invalid " + kind + " rule: the filter '" + name + "' has no value");
      }
      if (value.startsWith("^")) {
        String err = RegexTimeout.syntaxError(value.substring(1));
        if (err != null) {
          throw new IllegalArgumentException("Invalid " + kind + " rule: the regular expression '" + value.substring(1) + "' for the filter '" + name + "' is not valid: " + err);
        }
      } else if ("path".equals(name) && value.replace(".", "").isEmpty()) {
        // a path of dots only has no segments to match
        throw new IllegalArgumentException("Invalid " + kind + " rule: the path '" + value + "' is not valid");
      } else {
        // a value that none of the values the filter can have matches would never apply
        String[] known = knownValues(k, name);
        if (known != null) {
          boolean found = false;
          for (String v : known) {
            found = found || wildcardMatches(value, v);
          }
          if (!found) {
            throw new IllegalArgumentException("Invalid " + kind + " rule: unknown value '" + value + "' for the filter '" + name + "' (expected one of " + String.join(", ", known) + ")");
          }
        }
      }
      list.add(new RuleFilter(name, value));
    }
    Set<String> opts = new LinkedHashSet<>();
    for (String option : options) {
      if (option == null || !Utilities.existsInList(option, k.options)) {
        throw new IllegalArgumentException("Invalid " + kind + " rule: unknown option '" + option + "' (expected zero or more of " + String.join(", ", k.options) + ")");
      }
      opts.add(option);
    }
    log.debug("Rule was added: " + kind + " " + filters + ": " + opts);
    rules.computeIfAbsent(k, x -> new ArrayList<>()).add(new AdvisorRule(kind + " " + filters + ": " + String.join(" ", opts), list, adviceFor(k, opts)));
  }

  private Object adviceFor(RuleKind kind, Set<String> opts) {
    switch (kind) {
    case RESOURCE:
      EnumSet<ResourceValidationAction> res = EnumSet.noneOf(ResourceValidationAction.class);
      add(res, opts, "base", ResourceValidationAction.BaseType);
      add(res, opts, "stated", ResourceValidationAction.StatedProfiles);
      add(res, opts, "meta", ResourceValidationAction.MetaProfiles);
      return res;
    case ELEMENT:
      EnumSet<ElementValidationAction> el = EnumSet.noneOf(ElementValidationAction.class);
      add(el, opts, "cardinality", ElementValidationAction.Cardinality);
      add(el, opts, "invariants", ElementValidationAction.Invariants);
      add(el, opts, "bindings", ElementValidationAction.Bindings);
      add(el, opts, "additional-bindings", ElementValidationAction.AdditionalBindings);
      add(el, opts, "status", ElementValidationAction.StatusCheck);
      add(el, opts, "fixed", ElementValidationAction.Fixed);
      return el;
    case INVARIANT:
      // warning: check it, but report an error as a warning
      if (opts.contains("warning")) {
        return InvariantValidationAction.WARNING;
      } else {
        return opts.contains("check") ? InvariantValidationAction.CHECK : InvariantValidationAction.SKIP;
      }
    case CODED:
      EnumSet<CodedContentValidationAction> cd = EnumSet.noneOf(CodedContentValidationAction.class);
      add(cd, opts, "vs-check", CodedContentValidationAction.VSCheck);
      add(cd, opts, "vs-check-this-code", CodedContentValidationAction.VSCheckThisCode);
      add(cd, opts, "not-found", CodedContentValidationAction.NotFound);
      add(cd, opts, "invalid-code", CodedContentValidationAction.InvalidCode);
      add(cd, opts, "invalid-display", CodedContentValidationAction.InvalidDisplay);
      add(cd, opts, "cannot-infer", CodedContentValidationAction.CannotInfer);
      add(cd, opts, "code-rule", CodedContentValidationAction.CodeRule);
      add(cd, opts, "vs-invalid", CodedContentValidationAction.VSInvalid);
      add(cd, opts, "status", CodedContentValidationAction.StatusCheck);
      return cd;
    case REFERENCE:
      // exists and type are orthogonal; valid supersedes both: it can't be valid if it doesn't exist or has the wrong type
      if (opts.contains("valid")) {
        return ReferenceValidationPolicy.CHECK_VALID;
      } else if (opts.contains("exists")) {
        return opts.contains("type") ? ReferenceValidationPolicy.CHECK_EXISTS_AND_TYPE : ReferenceValidationPolicy.CHECK_EXISTS;
      } else {
        return opts.contains("type") ? ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS : ReferenceValidationPolicy.IGNORE;
      }
    case CONTAINED:
      if (opts.contains("valid")) {
        return ContainedReferenceValidationPolicy.CHECK_VALID;
      } else {
        return opts.contains("type") ? ContainedReferenceValidationPolicy.CHECK_TYPE : ContainedReferenceValidationPolicy.IGNORE;
      }
    case SPECIAL:
      return opts.contains("check") ? SpecialValidationAction.CHECK_RULE : SpecialValidationAction.IGNORE_RULE;
    default:
      throw new IllegalArgumentException("Unknown kind of rule " + kind);
    }
  }

  private static <T extends Enum<T>> void add(EnumSet<T> set, Set<String> opts, String option, T value) {
    if (opts.contains(option)) {
      set.add(value);
    }
  }

  private boolean hasRules(RuleKind kind) {
    return rules.containsKey(kind);
  }

  /** the advice of the first rule of the kind that applies, or null if there is none (then the base advisor decides) */
  private Object findAdvice(RuleKind kind, String path, RuleFacts facts) {
    path = path == null ? "" : stripComments(path);
    String[] segments = null;
    for (AdvisorRule rule : rules.get(kind)) {
      if (rule.usesPathSegments && segments == null) {
        segments = splitPath(path);
      }
      if (rule.matches(path, segments, facts)) {
        return rule.advice;
      }
    }
    return null;
  }

  private static String[] urls(StructureDefinition sd) {
    return sd == null ? NO_VALUES : new String[] { sd.getUrl(), sd.getVersionedUrl() };
  }

  private static String[] urls(ValueSet vs) {
    return vs == null ? NO_VALUES : new String[] { vs.getUrl(), vs.getVersionedUrl() };
  }

  private static String[] types(ElementDefinition definition) {
    if (definition == null) {
      return NO_VALUES;
    }
    List<String> list = new ArrayList<>();
    for (ElementDefinition.TypeRefComponent t : definition.getTypeList()) {
      list.add(t.getWorkingCode());
    }
    return list.toArray(NO_VALUES);
  }

  /** a system as it was given (which may be system|version), and the system on its own */
  private static String[] systems(List<String> systems) {
    if (systems == null) {
      return NO_VALUES;
    }
    List<String> list = new ArrayList<>();
    for (String s : systems) {
      if (s != null) {
        list.add(s);
        if (s.contains("|")) {
          list.add(s.substring(0, s.indexOf("|")));
        }
      }
    }
    return list.toArray(NO_VALUES);
  }

  /** the strength that applies to the part of the binding being checked: for an additional binding, its purpose */
  private static String strength(ElementDefinition definition, BindingKind kind, AdditionalBindingPurpose purpose) {
    if (purpose != null) {
      return purpose.name().toLowerCase(Locale.ROOT);
    } else if (kind == BindingKind.MAX_VS) {
      return "required"; // a max value set is a required binding
    } else if (definition != null && definition.hasBinding() && definition.getBinding().hasStrength()) {
      return definition.getBinding().getStrength().toCode();
    } else {
      return null;
    }
  }

  private static String containedKind(Element.SpecialElement special) {
    if (special == null) {
      return null;
    }
    switch (special) {
    case CONTAINED: return "contained";
    case BUNDLE_ENTRY: return "bundled";
    case BUNDLE_OUTCOME: return "outcome";
    case BUNDLE_ISSUES: return "issues";
    case PARAMETER: return "parameter";
    case LOGICAL: return "logical";
    default: return null;
    }
  }

  private static String[] one(String value) {
    return new String[] { value };
  }

  @Override
  public boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    // a path given in segments is matched without the comments that say which resource a nested resource is
    String[] p = splitPath(stripComments(path));
    for (SuppressMessageRule rule : suppressMessageRules) {
      boolean isMatch = rule.matches(messageId, path, p, theMessageArguments);
      if (isMatch) {
        log.debug("Suppressed: " + messageId + " at path " + path + " with rule-path: " + rule.path);
        return true;
      }
    }
    if (base != null) {
      return base.isSuppressMessageId(path, messageId, theMessageArguments);
    } else {
      return super.isSuppressMessageId(path, messageId, theMessageArguments);
    }
  }

  
  private ReferenceValidationPolicy adviceForReference(StructureDefinition structure, ElementDefinition element, String path, String url, ReferenceDestinationType destinationType) {
    if (!hasRules(RuleKind.REFERENCE)) {
      return null;
    }
    return (ReferenceValidationPolicy) findAdvice(RuleKind.REFERENCE, path, name -> {
      switch (name) {
      case "structure": return urls(structure);
      case "id": return one(element == null ? null : element.getId());
      case "url": return one(url);
      case "destination": return one(destinationType == null ? null : destinationType.toCode());
      default: return NO_VALUES;
      }
    });
  }

  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    ReferenceValidationPolicy advice = adviceForReference(structure, element, path, url, destinationType);
    if (advice != null) {
      return advice;
    } else if (base != null) {
      return base.policyForReference(validator, frame, appContext, structure, element, path, url, destinationType);
    } else {
      return super.policyForReference(validator, frame, appContext, structure, element, path, url, destinationType);
    }
  }

  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    // the form without the profile: the rules can't be filtered by structure or element id
    ReferenceValidationPolicy advice = adviceForReference(null, null, path, url, destinationType);
    if (advice != null) {
      return advice;
    } else if (base != null) {
      return base.policyForReference(validator, frame, appContext, path, url, destinationType);
    } else {
      return super.policyForReference(validator, appContext, path, url, destinationType);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    // the form without the frame: for a caller that has none
    return policyForReference(validator, null, appContext, path, url, destinationType);
  }

  private ContainedReferenceValidationPolicy adviceForContained(StructureDefinition structure, ElementDefinition element, String containerType, String containerId,
      Element.SpecialElement containingResourceType, Element resource, String path) {
    if (!hasRules(RuleKind.CONTAINED)) {
      return null;
    }
    return (ContainedReferenceValidationPolicy) findAdvice(RuleKind.CONTAINED, path, name -> {
      switch (name) {
      case "kind": return one(containedKind(containingResourceType));
      case "type": return one(resource == null ? null : resource.fhirType());
      case "id": return one(resource == null ? null : resource.getIdBase());
      case "containerType": return one(containerType);
      case "containerId": return one(containerId);
      case "structure": return urls(structure);
      case "elementId": return one(element == null ? null : element.getId());
      default: return NO_VALUES;
      }
    });
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               Element resource,
                                                               String path,
                                                               String url) {
    ContainedReferenceValidationPolicy advice = adviceForContained(structure, element, containerType, containerId, containingResourceType, resource, path);
    if (advice != null) {
      return advice;
    } else if (base != null) {
      return base.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, resource, path, url);
    } else {
      return super.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, resource, path, url);
    }
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               String path,
                                                               String url) {
    // the form without the resource: the rules can't be filtered by its type or id
    ContainedReferenceValidationPolicy advice = adviceForContained(structure, element, containerType, containerId, containingResourceType, null, path);
    if (advice != null) {
      return advice;
    } else if (base != null) {
      return base.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
    } else {
      return super.policyForContained(validator, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
    }
  }

  @Override
  public InvariantValidationAction policyForInvariant(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path,
                                                      String key) {
    if (hasRules(RuleKind.INVARIANT)) {
      Object advice = findAdvice(RuleKind.INVARIANT, path, name -> {
        switch (name) {
        case "structure": return urls(structure);
        case "id": return one(element == null ? null : element.getId());
        case "key": return one(key);
        default: return NO_VALUES;
        }
      });
      if (advice != null) {
        return (InvariantValidationAction) advice;
      }
    }
    if (base != null) {
      return base.policyForInvariant(validator, frame, appContext, structure, element, path, key);
    } else {
      return super.policyForInvariant(validator, frame, appContext, structure, element, path, key);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               String path,
                                                               String url) {
    // the form without the frame: for a caller that has none
    return policyForContained(validator, null, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  @Override
  @SuppressWarnings("unchecked") // the advice of a rule is of the type for its kind
  public EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition type,
      String path) {
    if (hasRules(RuleKind.RESOURCE)) {
      Object advice = findAdvice(RuleKind.RESOURCE, path, name -> {
        switch (name) {
        case "type": return one(type == null ? null : type.getType());
        case "structure": return urls(type);
        default: return NO_VALUES;
        }
      });
      if (advice != null) {
        return EnumSet.copyOf((EnumSet<ResourceValidationAction>) advice);
      }
    }
    if (base != null) {
      return base.policyForResource(validator, frame, appContext, type, path);      
    } else {
      return super.policyForResource(validator, appContext, type, path);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type,
      String path) {
    // the form without the frame: for a caller that has none
    return policyForResource(validator, null, appContext, type, path);
  }

  @Override
  @SuppressWarnings("unchecked") // the advice of a rule is of the type for its kind
  public EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path) {
    if (hasRules(RuleKind.ELEMENT)) {
      Object advice = findAdvice(RuleKind.ELEMENT, path, name -> {
        switch (name) {
        case "structure": return urls(structure);
        case "id": return one(element == null ? null : element.getId());
        default: return NO_VALUES;
        }
      });
      if (advice != null) {
        return EnumSet.copyOf((EnumSet<ElementValidationAction>) advice);
      }
    }
    if (base != null) {
      return base.policyForElement(validator, frame, appContext, structure, element, path);      
    } else {
      return super.policyForElement(validator, appContext, structure, element, path);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path) {
    // the form without the frame: for a caller that has none
    return policyForElement(validator, null, appContext, structure, element, path);
  }
  
  @Override
  @SuppressWarnings("unchecked") // the advice of a rule is of the type for its kind
  public EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        BindingKind kind,
                                                        AdditionalBindingPurpose purpose,
                                                        ValueSet valueSet,
                                                        List<String> systems) {
    if (hasRules(RuleKind.CODED)) {
      Object advice = findAdvice(RuleKind.CODED, stackPath, name -> {
        switch (name) {
        case "structure": return urls(structure);
        case "id": return one(definition == null ? null : definition.getId());
        case "type": return types(definition);
        case "kind": return one(strength(definition, kind, purpose));
        case "binding": return one(purpose != null ? "additional" : kind == BindingKind.MAX_VS ? "max" : valueSet == null ? "none" : "primary");
        case "valueSet": return urls(valueSet);
        case "system": return systems(systems);
        default: return NO_VALUES;
        }
      });
      if (advice != null) {
        return EnumSet.copyOf((EnumSet<CodedContentValidationAction>) advice);
      }
    }
    if (base != null) {
      return base.policyForCodedContent(validator, frame, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);      
    } else {
      return super.policyForCodedContent(validator, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        BindingKind kind,
                                                        AdditionalBindingPurpose purpose,
                                                        ValueSet valueSet,
                                                        List<String> systems) {
    // the form without the frame: for a caller that has none
    return policyForCodedContent(validator, null, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  @Override
  public List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        Element resource,
                                                        boolean valid,
                                                        IMessagingServices msgServices,
                                                        List<ValidationMessage> messages) {
    if (base != null) {
      return base.getImpliedProfilesForResource(validator, frame, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);      
    } else {
      return super.getImpliedProfilesForResource(validator, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        Element resource,
                                                        boolean valid,
                                                        IMessagingServices msgServices,
                                                        List<ValidationMessage> messages) {
    // the form without the frame: for a caller that has none
    return getImpliedProfilesForResource(validator, null, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, IValidationFrame frame, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element) {
    if (hasRules(RuleKind.SPECIAL)) {
      Object advice = findAdvice(RuleKind.SPECIAL, stackPath, name -> {
        switch (name) {
        case "rule": return one(rule == null ? null : rule.name());
        case "type": return one(resource == null ? null : resource.fhirType());
        default: return NO_VALUES;
        }
      });
      if (advice != null) {
        return (SpecialValidationAction) advice;
      }
    }
    if (base != null) {
      return base.policyForSpecialValidation(validator, frame, appContext, rule, stackPath, resource, element);
    } else {
      // the form without the frame, which a subclass may have overridden
      return policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    }
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element) {
    if (base != null) {
      return base.policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    } else {
      return super.policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    }
  }

  @Override
  public String relativeDatePlaceHolder() {
    if (base != null) {
      return base.relativeDatePlaceHolder();
    } else {
      return super.relativeDatePlaceHolder();
    }
  }

  
}
