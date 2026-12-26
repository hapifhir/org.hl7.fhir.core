package org.hl7.fhir.utilities.i18n;

import com.ibm.icu.text.PluralRules;
import lombok.extern.slf4j.Slf4j;

import java.text.MessageFormat;
import java.util.stream.Collectors;
import java.util.*;
import javax.annotation.Nonnull;


/**
 * Handles the locale, ResourceBundle and String formatting for i18n
 * This abstract class should be extended when implementing a IWorkerContext Interface.
 */
@Slf4j
public abstract class I18nBase {

  public static final String KEY_DELIMITER = "_";

  public static final Map<Locale, Set<String>> uncontainedKeys = new java.util.concurrent.ConcurrentHashMap<>();

  // These are loaded on first use. An object that is shared between threads loads them first (see prepareMessages());
  // they are volatile for what is loaded again later, when a translation overlay is installed
  private volatile Locale locale = null;
  // whether the locale was set by setLocale(), not taken from the system by getLocale(). See hasChosenLocale()
  private volatile boolean localeChosen;
  private volatile ResourceBundle messages = null;
  private volatile PluralRules pluralRules = null;
  private boolean warnAboutMissingMessages = true;
  private volatile long bundleGeneration = 0;
  private static final Set<String> warnedLocales = java.util.concurrent.ConcurrentHashMap.newKeySet();
  private static boolean useMessageIdsDirectly;

  /**
   * Optional override for resource-bundle lookup. When non-null, every bundle this
   * class loads goes through this Control. Used by {@code RuntimePOLoader} to inject
   * editor-supplied .po translations at runtime without rebuilding the jar. The Control
   * is responsible for falling back to default loading for bundles it doesn't override.
   * Its {@link ResourceBundle.Control#getFallbackLocale} is effectively ignored: a bundle
   * that isn't one of the requested locale's candidates (such as the JVM default locale's)
   * is replaced by the root bundle (see {@link #loadBundle(Locale)}).
   */
  private static volatile ResourceBundle.Control overlayControl;

  /**
   * Incremented every time {@link #setOverlayControl(ResourceBundle.Control)} is called.
   * Existing {@link I18nBase} instances compare their cached {@code bundleGeneration}
   * against this on the next lookup and reload if it has changed — so the overlay
   * is picked up even by instances created before it was registered.
   */
  private static volatile long overlayGeneration = 0;

  private static final ResourceBundle.Control DEFAULT_CONTROL =
      ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_DEFAULT);

  /**
   * Install (or clear, by passing null) a resource-bundle overlay. Clears the
   * JDK's ResourceBundle cache and bumps the generation counter so existing
   * I18nBase instances re-resolve their bundles on the next lookup.
   */
  public static void setOverlayControl(ResourceBundle.Control control) {
    overlayControl = control;
    overlayGeneration++;
    ResourceBundle.clearCache();
  }

  public static ResourceBundle.Control getOverlayControl() {
    return overlayControl;
  }


  public Locale getLocale() {
    // the field is read once: another thread may set it between a check of it and a second read
    Locale res = locale;
    if (Objects.nonNull(res)) {
      return res;
    } else {
      Locale def = Locale.getDefault();
      setLocale(def);
      localeChosen = false; // it's the system's, not one that anyone asked for
      res = locale;
      return res != null ? res : def;
    }
  }

  /**
   * @return whether a locale has been set (with setLocale()). If not, getLocale() gives the default locale of the
   *   system that this is running on, and what depends on it differs from one system to another
   */
  public boolean hasChosenLocale() {
    return localeChosen;
  }

  public void setLocale(Locale locale) {
    this.localeChosen = locale != null;
    this.locale = locale;
    // Set the following to null. They will lazy-load when needed.
    this.messages = null;
    this.pluralRules = null;
  }

  /**
   * Verifies if a {@link ResourceBundle} has been loaded for the current {@link Locale}. If not, it triggers a load.
   *
   * @return the bundle. Callers use this, not the field: setLocale() on another thread sets the field back to null
   */
  private ResourceBundle checkResourceBundleIsLoaded() {
    ResourceBundle bundle = messages;
    if (bundle == null || bundleGeneration != overlayGeneration) {
      Locale locale = getLocale();
      bundle = loadMessages(locale);
      warnIfUnknownLocale(locale, bundle);
    }
    return bundle;
  }

  private ResourceBundle loadMessages(Locale locale) {
    // Read the generation first so an overlay installed during the load triggers another reload
    long generation = overlayGeneration;
    ResourceBundle bundle = loadBundle(locale);
    messages = bundle;
    bundleGeneration = generation;
    pluralRules = null;
    return bundle;
  }

  private void warnIfUnknownLocale(@Nonnull Locale locale, @Nonnull ResourceBundle bundle) {
    if (Locale.ROOT.equals(bundle.getLocale())) {
      if (!locale.getLanguage().equals("en")) {
        if (warnedLocales.add(locale.toLanguageTag())) {
          logUncontainedMessage("The locale " + locale.toLanguageTag() + " is not supported. Messages will default to en-US.");
        }
      }
    }
  }

  /**
   * Loads everything that is otherwise loaded on first use: the locale (the default one, if none was set), the
   * messages for it, and its plural rules. For an object that is about to be shared between threads (a worker context
   * calls this when it's sealed), so that none of them is the one to load it
   */
  public void prepareMessages() {
    getPluralRules();
  }

  protected ResourceBundle getMessages() {
    return checkResourceBundleIsLoaded();
  }

  protected PluralRules getPluralRules() {
    ResourceBundle bundle = checkResourceBundleIsLoaded();
    PluralRules rules = pluralRules;
    if (rules == null) {
      Locale bundleLocale = bundle.getLocale();
      rules = PluralRules.forLocale(Locale.ROOT.equals(bundleLocale) ? Locale.US : bundleLocale);
      pluralRules = rules;
    }
    return rules;
  }
  /**
   * Checks the loaded {@link ResourceBundle} to see if the passed in message exists with the current loaded {@link Locale}.
   * If no {@link Locale} is currently loaded, it will load the {@link Locale} (the JVM default {@link Locale} if none is
   * specified), and search.
   * @param message The {@link String} message to search for within the current {@link Locale}
   * @return {@link Boolean#TRUE} if the message exists within the loaded {@link Locale}.
   */
  private boolean messageExistsForLocale(ResourceBundle bundle, String message, boolean hasArgs) {
    if (!bundle.containsKey(message)) {
      if (!message.contains(" ")) {
        if (warnAboutMissingMessages && (hasArgs || !message.contains(" "))) {
          Locale locale = getLocale();
          Set<String> uncontainedKeys = I18nBase.uncontainedKeys.computeIfAbsent(locale, k -> java.util.concurrent.ConcurrentHashMap.newKeySet());
          if (!uncontainedKeys.contains(message)) {
            logUncontainedMessage("Attempting to localize " + typeOfString() + " " + message + ", but no such equivalent message exists for" +
              " the locale " + locale);
            uncontainedKeys.add(message);
          }
        }
      }
    }
    return bundle.containsKey(message);
  }

  protected void logUncontainedMessage(String message) {
    log.warn(message);
  }

  protected String typeOfString() {
    return "message";
  }

  protected boolean messageKeyExistsForLocale(String message) {
    // the field may not be loaded yet, or may be set to null by setLocale() on another thread
    return checkResourceBundleIsLoaded().containsKey(message);
  }


  /**
   * Formats the given message, if needed, with the passed in message arguments.
   * @param theMessage Base message to format.
   * @param theMessageArguments Placeholder arguments, if needed.
   * @return The formatted, internationalized, {@link String}
   */
  public String formatMessage(String theMessage, Object... theMessageArguments) {
    return formatMessageForLocale(theMessage, theMessageArguments);
  }

  protected String getPluralKey(Integer number, String baseKey) {
    return baseKey + KEY_DELIMITER + getPluralRules().select(number);
  }

  protected Set<String> getPluralKeys(String baseKey) {
    return getPluralRules()
      .getKeywords().stream()
      .map(entry -> baseKey + KEY_DELIMITER + entry).collect(Collectors.toSet());
  }


  protected Set<String> getPluralSuffixes() {
    return Collections.unmodifiableSet(getPluralRules().getKeywords());
  }
  
  protected String getRootKeyFromPlural(@Nonnull String pluralKey) {
    for (String keyword : getPluralRules()
      .getKeywords()) {
        final String suffix = KEY_DELIMITER + keyword;
        if (pluralKey.endsWith(suffix)) {
          return pluralKey.substring(0, pluralKey.length() - suffix.length());
        }
    }
    return null;
  }
  private String formatMessageForLocale(String theMessage, Object... theMessageArguments) {
    if (useMessageIdsDirectly) {
      return theMessage;
    }
    String message = theMessage;
    // one bundle is used for the check and for the look up: setLocale() on another thread may replace the field between them
    ResourceBundle bundle = checkResourceBundleIsLoaded();
    if (messageExistsForLocale(bundle, theMessage, (theMessageArguments != null && theMessageArguments.length > 0))) {
      if (Objects.nonNull(theMessageArguments) && theMessageArguments.length > 0) {
        message = MessageFormat.format(bundle.getString(theMessage).trim(), theMessageArguments);
      } else {
        message = MessageFormat.format(bundle.getString(theMessage).trim(), (Object) null);
      }
    }
    return message;
  }

  /**
   * Formats the message with locale correct pluralization using the passed in
   * message arguments.
   * </br>
   * In the message properties files, each plural specific message will have a
   * key consisting of a root key and a suffix denoting the plurality rule (_one
   * for singular, _other for multiple in English, for example). Suffixes are
   * provided by th ICU4J library from unicode.org
   *
   * @param plural The number that indicates the plurality of the phrase
   * @param theMessage the root key of the phrase.
   * @param theMessageArguments Placeholder arguments, if needed.
   * @return The formatted, internationalized, {@link String}
   */
  public String formatMessagePlural(Integer plural, String theMessage, Object... theMessageArguments) {
    if (useMessageIdsDirectly) {
      return theMessage;
    }
    Object[] args = new Object[theMessageArguments.length+1];
    args[0] = plural;
    for (int i = 0; i < theMessageArguments.length; i++) {
      args[i+1] = theMessageArguments[i];
    }
    String pluralKey = getPluralKey(plural, theMessage);
    return formatMessageForLocale(pluralKey, args);
  }

  /**
   * Loads the corresponding {@link ResourceBundle} for the passed in {@link Locale}, which
   * {@link #getLocale()} then returns. Unlike {@link #setLocale(Locale)}, subclass overrides of
   * that method (e.g. ones that also change the terminology display language) are not invoked.
   * @param locale {@link Locale} to load resources for.
   */
  @Deprecated
  public void setValidationMessageLanguage(Locale locale) {
    loadMessages(locale);
    this.locale = locale;
  }

  /**
   * {@link ResourceBundle#getBundle} falls back to {@link Locale#getDefault()} before the root
   * bundle, so a locale without its own bundle (including "en", whose text lives in the root
   * bundle) would get the JVM default locale's translations instead of English. Detect that and
   * load the root bundle instead.
   * <p>
   * This doesn't use {@link ResourceBundle.Control#getNoFallbackControl} because
   * {@code getBundle(..., Control)} throws when called from a named module, including the
   * automatic module this jar becomes on the module path. (Installing an overlay Control
   * still requires that overload.)
   */
  private ResourceBundle loadBundle(Locale locale) {
    String baseName = getMessagesSourceFileName();
    ResourceBundle.Control control = overlayControl;
    ResourceBundle bundle = getBundle(baseName, locale, control);
    List<Locale> candidates = (control != null ? control : DEFAULT_CONTROL).getCandidateLocales(baseName, locale);
    if (!candidates.contains(bundle.getLocale())) {
      bundle = getBundle(baseName, Locale.ROOT, control);
    }
    return bundle;
  }

  private static ResourceBundle getBundle(String baseName, Locale locale, ResourceBundle.Control control) {
    return control != null
        ? ResourceBundle.getBundle(baseName, locale, control)
        : ResourceBundle.getBundle(baseName, locale);
  }

  protected String getMessagesSourceFileName() {
    return "Messages";
  }

  public boolean isWarnAboutMissingMessages() {
    return warnAboutMissingMessages;
  }

  public void setWarnAboutMissingMessages(boolean warnAboutMissingMessages) {
    this.warnAboutMissingMessages = warnAboutMissingMessages;
  }

  public static boolean isUseMessageIdsDirectly() {
    return useMessageIdsDirectly;
  }

  public static void setUseMessageIdsDirectly(boolean useMessageIdsDirectly) {
    I18nBase.useMessageIdsDirectly = useMessageIdsDirectly;
  }
}