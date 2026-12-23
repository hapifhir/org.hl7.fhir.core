package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.*;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;

import java.io.IOException;
import java.util.*;

/**
 * What goes in a request to a terminology server: the parameters of an operation, and the resources it depends on (the
 * value set, the value sets it imports, their code systems and supplements).
 * <p>
 * <b>The builder doesn't decide what the server holds.</b> It builds every request with every resource in full, and
 * marks the ones the server might hold instead (when the server has a cache: {@link #heldCandidates}). Whether each of
 * those goes in full or by reference is decided by the server's {@link ServerCacheCoordinator} when the request is
 * made, and the marked parameters are resolved against that decision just before it is sent ({@link #resolveHeld}): a
 * tx-resource the server holds is left out, and the operation's own value set is named by url instead. So:
 * <ul>
 * <li>the walk of what a request depends on is the same whatever the server holds, and it can run outside the
 * coordinator's lock (it fetches resources from the worker context, which has locks of its own);</li>
 * <li>nothing here reads or records the record of what the server holds: building a request has no effect on other
 * requests, and a request built and never sent leaves nothing behind;</li>
 * <li>the parameters are in the same order whatever is decided.</li>
 * </ul>
 * The one exception is a value set the options say to send by url: it never goes in full, and its version is added
 * when the server holds it, from a snapshot ({@link TerminologyClientContext#isHeld}) - a hint, not a decision.
 * <p>
 * Holds no state of its own: everything it reads comes from the host (the worker context) or the terminology client
 * context it's given, so one builder serves every thread.
 */
public class TxRequestBuilder {

  /** What the builder reads from the worker context */
  public interface IRequestHost {
    <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules);

    <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference);

    List<CodeSystem> getSupplements(CodeSystem cs);

    List<CodeSystem> getSupplements(String url);

    /** a copy, to add to */
    Parameters getExpansionParameters();

    /** the context's own, not copied: read only */
    Parameters getExpansionParametersForCacheToken();

    ILoggingService getLogger();

    String formatMessage(String theMessage, Object... theMessageArguments);
  }

  private final IRequestHost host;

  public TxRequestBuilder(IRequestHost host) {
    this.host = host;
  }

  /**
   * The parameters of an $expand of vs on the server tcd: the context's expansion parameters, with the ones the
   * operation needs (called through BaseWorkerContext.constructParameters, which subclasses can override)
   */
  public Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tcd, ValueSet vs, boolean hierarchical) {
    Parameters p = host.getExpansionParameters();
    p.setParameter("includeDefinition", false);
    p.setParameter("excludeNested", !hierarchical);

    addDependentResources(opCtxt, tcd, p, vs);
    return p;
  }

  public Parameters constructParameters(ValidationOptions options, Coding coding) {
    Parameters pIn = new Parameters();
    if (options.isGuessSystem()) {
      pIn.addParameter().setName("inferSystem").setValue(new BooleanType(true));
      pIn.addParameter().setName("code").setValue(coding.getCodeElement());
    } else {
      pIn.addParameter().setName("coding").setValue(coding);
    }
    setTerminologyOptions(options, pIn);
    return pIn;
  }

  public Parameters constructParameters(ValidationOptions options, CodeableConcept codeableConcept) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("codeableConcept").setValue(codeableConcept);
    setTerminologyOptions(options, pIn);
    return pIn;
  }

  public Parameters constructParameters(ValidationOptions options, CodingValidationRequest codingValidationRequest) {
    Parameters pIn = new Parameters();
    if (options.isGuessSystem()) {
      pIn.addParameter().setName("inferSystem").setValue(new BooleanType(true));
      pIn.addParameter().setName("code").setValue(codingValidationRequest.getCoding().getCodeElement());
    } else {
      pIn.addParameter().setName("coding").setValue(codingValidationRequest.getCoding());
    }
    pIn.addParameters(host.getExpansionParameters());
    return pIn;
  }

  public void setTerminologyOptions(ValidationOptions options, Parameters pIn) {
    if (options.hasLanguages()) {
      pIn.addParameter("displayLanguage", options.getLanguages().toParameterValue());
    }
    if (options.isMembershipOnly()) {
      pIn.addParameter("valueset-membership-only", true);
    }
    if (options.isDisplayWarningMode()) {
      pIn.addParameter("lenient-display-validation", true);
    }
    if (options.isVersionFlexible()) {
      pIn.addParameter("default-to-latest-version", true);
    }
  }

  /**
   * The parameters of a $validate-code: the value set (or its url), every resource it depends on as a tx-resource, the
   * code systems in systems, and the context's expansion parameters. Every resource is added in full: the ones the
   * server might hold are marked (see mayBeHeld), and resolveHeld takes out the ones it does hold, once the
   * coordinator has decided (see TerminologyServerAccess.validate). Public for testing
   */
  public void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext terminologyClientContext, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) {
    addValueSetAndDependencies(opCtxt, terminologyClientContext, vs, pin, options, systems);
    // cache-id is no longer sent as a parameter; it travels as an HTTP header
    // (X-Cache-Id) set on the per-server client when its cache was started.
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      if (pp.getName().equals("profile")) {
        throw new Error(host.formatMessage(I18nConstants.CAN_ONLY_SPECIFY_PROFILE_IN_THE_CONTEXT));
      }
    }
    Parameters contextParams = host.getExpansionParametersForCacheToken(); // read once: another thread can replace it
    if (contextParams == null) {
      throw new Error(host.formatMessage(I18nConstants.NO_EXPANSIONPROFILE_PROVIDED));
    }
    String defLang = null;
    for (ParametersParameterComponent pp : contextParams.getParameterList()) {
      if ("defaultDisplayLanguage".equals(pp.getName())) {
        defLang = pp.getValue().primitiveValue();
      } else if ("displayLanguage".equals(pp.getName()) && pin.hasParameter("displayLanguage")) {
        pin.setParameter(pp);
      } else if (!requestHasInstead(pin, pp)) {
        pin.addParameter(pp);
      }
    }
    if (defLang != null && !pin.hasParameter("displayLanguage")) {
      pin.addParameter().setName("displayLanguage").setValue(new CodeType(defLang));
    }

    if (options.isDisplayWarningMode()) {
      pin.addParameter("mode", "lenient-display-validation");
    }
    pin.addParameter("diagnostics", true);
  }

  /**
   * What a validation is made against, for one code (addServerValidationParameters) or a batch of them
   * (constructBatchParameters): the value set (or its url), every resource it depends on as a tx-resource, and the
   * code systems in systems. Everything goes in full, with the resources the server might hold marked (see mayBeHeld)
   */
  private void addValueSetAndDependencies(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext terminologyClientContext, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) {
    if (vs != null) {
      if (options.getVsAsUrl() || ImplicitValueSets.isSentByUrl(vs)) {
        ParametersParameterComponent pp = pin.addParameter().setName("url").setValue(new UriType(vs.getUrl()));
        if (vs.hasVersion() && terminologyClientContext != null && terminologyClientContext.mayUseCache()) {
          // named by url either way: the version too, when the server holds it (as it was before the coordinator).
          // Whether it does is for the coordinator to say, when the request is made (see resolveHeld): not now
          pp.setUserData(NAMED_IF_HELD, TerminologyClientContext.cacheKey(vs));
          pp.setUserData(NAMED_VERSION, vs.getVersion());
        }
      } else {
        if (vs.hasCompose() && vs.hasExpansion()) {
          vs = copyWithoutExpansion(vs);
        }
        ParametersParameterComponent pp = pin.addParameter().setName("valueSet").setResource(vs);
        if (terminologyClientContext != null && terminologyClientContext.mayUseCache() && vs.hasUrl()) {
          // the server may hold it: then it is named by url (see resolveHeld)
          mayBeHeld(pp, vs);
        }
      }
      addDependentResources(opCtxt, terminologyClientContext, pin, vs);
    }
    if (systems != null) {
      for (String s : systems) {
        addDependentCodeSystem(opCtxt, terminologyClientContext, pin, s, null, null);
      }
    }
  }

  /**
   * The parameters of a $batch-validate-code, against a value set (or, if vs is null, against the codes' own code
   * systems): the value set and what it depends on, and the code systems in systems, once, at the
   * top level, where the server applies them to every validation, and then the validations. As for one code
   * (addServerValidationParameters), everything goes in full, with the resources the server might hold marked, and
   * resolveHeldInBatch takes out the ones it does hold, once the coordinator has decided.
   * <p>
   * The rest of what a validation says (the expansion parameters, and those from the options) is on each validation
   * already, and stays there: the server doesn't apply those from the top level.
   *
   * @param validations the batch's validation parameters, one for each code. Not changed: this is called again for
   *                    each attempt
   */
  public Parameters constructBatchParameters(TerminologyClientContext tc, ValueSet vs, Parameters validations, ValidationOptions options, Set<String> systems) {
    // the code system versions the expansion parameters fix decide which supplements are sent (getFixedVersion), so
    // they're there while the resources are added
    Parameters pin = new Parameters();
    Parameters contextParams = host.getExpansionParametersForCacheToken(); // read once: another thread can replace it
    if (contextParams != null) {
      for (ParametersParameterComponent pp : contextParams.getParameterList()) {
        if (isFixedVersion(pp)) {
          pin.addParameter(pp);
        }
      }
    }
    addValueSetAndDependencies(null, tc, vs, pin, options, systems);
    Parameters res = new Parameters();
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      if (!isFixedVersion(pp)) {
        res.addParameter(pp);
      }
    }
    for (ParametersParameterComponent pp : validations.getParameterList()) {
      res.addParameter(pp);
    }
    return res;
  }

  /**
   * whether the request already has a parameter that takes the place of the context's one: the same one, if it can only
   * appear once, or the one for the same url (system-version and the like). A repeating parameter never does: they add
   * up (see ExpansionParameterRules)
   */
  private static boolean requestHasInstead(Parameters pin, ParametersParameterComponent pp) {
    String v = pp.hasValue() ? pp.getValue().primitiveValue() : null;
    for (ParametersParameterComponent t : pin.getParameterList()) {
      if (ExpansionParameterRules.replaces(t.getName(), t.hasValue() ? t.getValue().primitiveValue() : null, pp.getName(), v)) {
        return true;
      }
    }
    return false;
  }

  public void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs) {
    addDependentResources(opCtxt, tc, pin, vs, new HashSet<>());
  }

  /**
   * visited: the value sets already walked for this request, so that value sets that import each other aren't walked
   * until the stack overflows. What is already in pin doesn't do that by itself: the value set the request is about
   * goes as the operation's valueSet parameter, not as a tx-resource
   */
  private void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs, Set<String> visited) {
    if (vs.hasUrl() && !visited.add(vs.getVUrl())) {
      return;
    }
    // send the value set's own required supplements too: through its code systems, a supplement to a particular
    // version is only found when the copy of the code system we resolve is that version
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValueCanonicalType()) {
        String url = ext.getValueCanonicalType().asStringValue();
        CodeSystem supp = host.fetchResource(CodeSystem.class, url, ExtensionUtilities.getVersionResolutionRules(ext.getValue()));
        if (supp != null) {
          if (opCtxt != null) {
            opCtxt.seeSupplement(supp);
          }
          if (!hasCanonicalResource(pin, "tx-resource", supp.getVUrl())) {
            checkAddToParams(tc, pin, supp);
          }
        }
      }
    }
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      addDependentResources(opCtxt, tc, pin, inc, vs, visited);
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      addDependentResources(opCtxt, tc, pin, inc, vs, visited);
    }
  }

  private void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ConceptSetComponent inc, Resource src, Set<String> visited) {
    for (CanonicalType c : inc.getValueSetList()) {
      ValueSet vs = host.fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src);
      // an implicit value set the server knows by its url isn't sent (#2784)
      if (vs != null && !ImplicitValueSets.isSentByUrl(vs) && !hasCanonicalResource(pin, "tx-resource", vs.getVUrl())) {
        checkAddToParams(tc, pin, vs);
        addDependentResources(opCtxt, tc, pin, vs, visited);
      }
    }
    String sys = inc.getSystem();
    addDependentCodeSystem(opCtxt, tc, pin, sys, src, inc);
  }

  public void addDependentCodeSystem(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, String sys, Resource src, Element element) {
    CodeSystem cs = host.fetchResource(CodeSystem.class, sys, ExtensionUtilities.getVersionResolutionRules(element), null, src);
    if (cs != null && !hasCanonicalResource(pin, "tx-resource", cs.getVUrl()) && (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT)
      && !serverHasPackagedCopy(tc, cs)) {
      checkAddToParams(tc, pin, cs);
    }
    for (CodeSystem supp : dependentSupplements(cs, sys, pin)) {
      if (opCtxt != null) {
        opCtxt.seeSupplement(supp);
      }
      if (!hasCanonicalResource(pin, "tx-resource", supp.getVUrl())) {
        checkAddToParams(tc, pin, supp);
      }
    }
  }

  /**
   * The supplements sent with the code system sys, resolved as cs: those of cs, those by url (the resource might not
   * be versioned, or we might not have a copy), and those of the version the parameters fix
   */
  private Set<CodeSystem> dependentSupplements(CodeSystem cs, String sys, Parameters pin) {
    Set<CodeSystem> res = new LinkedHashSet<>(host.getSupplements(cs));
    if (sys != null) {
      res.addAll(host.getSupplements(sys));
      if (!sys.contains("!")) {
        String fixed = getFixedVersion(sys, pin);
        if (fixed != null) {
          res.addAll(host.getSupplements(fixed));
        }
      }
    }
    return res;
  }

  /**
   * the supplements sent with an include that is expanded on a server, so that an answer from the tx cache sees the
   * same ones. The parameters are the ones the request starts from (constructParameters copies them, and only adds
   * parameters that don't fix a version)
   */
  public Set<CodeSystem> getSupplementsSentWith(ConceptSetComponent inc) {
    Parameters p = host.getExpansionParametersForCacheToken();
    Set<CodeSystem> res = new LinkedHashSet<>();
    addSupplementsSentWith(inc, null, p == null ? new Parameters() : p, res, new HashSet<>());
    return res;
  }

  /** follows addDependentResources: the include's code system, and the value sets it imports, with what they draw on */
  private void addSupplementsSentWith(ConceptSetComponent inc, Resource src, Parameters pin, Set<CodeSystem> res, Set<String> imported) {
    for (CanonicalType c : inc.getValueSetList()) {
      ValueSet vs = host.fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src);
      if (vs != null && !ImplicitValueSets.isSentByUrl(vs) && imported.add(vs.getVUrl())) {
        for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
          if (ext.hasValueCanonicalType()) {
            CodeSystem supp = host.fetchResource(CodeSystem.class, ext.getValueCanonicalType().asStringValue(), ExtensionUtilities.getVersionResolutionRules(ext.getValue()));
            if (supp != null) {
              res.add(supp);
            }
          }
        }
        for (ConceptSetComponent i : vs.getCompose().getIncludeList()) {
          addSupplementsSentWith(i, vs, pin, res, imported);
        }
        for (ConceptSetComponent i : vs.getCompose().getExcludeList()) {
          addSupplementsSentWith(i, vs, pin, res, imported);
        }
      }
    }
    CodeSystem cs = host.fetchResource(CodeSystem.class, inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), null, src);
    res.addAll(dependentSupplements(cs, inc.getSystem(), pin));
  }

  /**
   * true if the code system came from a loaded package (not from the IG being built, or the files being
   * validated: those are always sent, as they may differ from what the server has), and the server lists
   * that version of it in its TerminologyCapabilities, with any content but example there (so a code system
   * the server lists as not-present or supplement isn't sent either: the server is taken to support it. One
   * it lists as example is sent: ours is complete or a fragment, which addDependentCodeSystem checks, and
   * that's better than the server's example). Then the server has the same code system already, and sending it
   * is only cost: the IG publisher sent the full ICD-10-CM (28 MB, from fhir.tx.support) to tx.fhir.org,
   * which has it, and that took the server 2 seconds to take in, each run (2026-11-20)
   */
  private boolean serverHasPackagedCopy(TerminologyClientContext tc, CodeSystem cs) {
    if (tc == null || !cs.hasVersion() || cs.getSourcePackage() == null || !cs.getSourcePackage().isFromNpmPackage()) {
      return false;
    }
    try {
      TerminologyCapabilities.TerminologyCapabilitiesCodeSystemComponent tccs = tc.findSystemDeclaration(cs.getVUrl());
      if (tccs == null) {
        return false;
      }
      return !"example".equals(declaredContent(tccs));
    } catch (Exception e) {
      // not known: send it
      return false;
    }
  }

  private static boolean isFixedVersion(ParametersParameterComponent p) {
    return Utilities.existsInList(p.getName(), "system-version", "force-system-version", "default-system-version");
  }

  public static String getFixedVersion(String sys, Parameters pin) {
    for (ParametersParameterComponent p : pin.getParameterList()) {
      if (isFixedVersion(p)) {
        if (p.hasValuePrimitive() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(sys)) {
          return p.getValue().primitiveValue();
        }
      }
    }
    return null;
  }

  /**
   * Add a resource the request depends on as a tx-resource. It always goes in, in full; when the server has a cache,
   * it is marked as one the server might hold (see mayBeHeld), and whether it stays in is decided when the request is
   * made. So the walk of what a request depends on never reads what the server holds: it is the same whatever the
   * server holds, and it runs outside the coordinator's lock (see ServerCacheCoordinator)
   */
  private void checkAddToParams(TerminologyClientContext tc, Parameters pin, CanonicalResource cr) {
    if (cr instanceof CodeSystem && cr.hasUserData(UserDataNames.tx_from_server)) {
      // a code system read from a terminology server (findTxResource) isn't the IG's or the user's: the server has
      // it already, and tx.fhir.org refuses a tx-resource for a code system it supports itself (#2937)
      host.getLogger().logDebugMessage(ILoggingService.LogCategory.CONTEXT, "not sent, from " + cr.getUserString(UserDataNames.tx_from_server) + ": " + cr.getVUrl());
      return;
    }
    ParametersParameterComponent pp = pin.addParameter().setName("tx-resource").setResource(withoutUnusedExpansion(tc, cr));
    if (tc.mayUseCache() && cr.hasUrl()) { // nothing to refer to it by without one
      mayBeHeld(pp, cr);
    }
  }

  // ---- what the server might hold -------------------------------------------------------------------------------

  /**
   * user data on a parameter that sends a resource the server might hold: the resource's key
   * (TerminologyClientContext.cacheKey)
   */
  private static final String MAY_BE_HELD = "tx-request.may-be-held";

  /**
   * user data on the url parameter that names the operation's value set, when the value set has a version: the value
   * set's key, and its version. The version is only sent if the server holds the value set (see namedIfHeld)
   */
  private static final String NAMED_IF_HELD = "tx-request.named-if-held";
  private static final String NAMED_VERSION = "tx-request.named-version";

  /**
   * Mark pp, which sends cr in full, as one the server might hold instead. The request's parameters are built with
   * every resource in full; the marks say which of them the coordinator decides on (see heldCandidates and
   * resolveHeld). Building the whole request first, and deciding afterwards, keeps the parameters in the order they
   * were always in, whatever the decision
   */
  private static void mayBeHeld(ParametersParameterComponent pp, CanonicalResource cr) {
    pp.setUserData(MAY_BE_HELD, TerminologyClientContext.cacheKey(cr));
  }

  /**
   * The resources in a request's parameters that the server might hold, by key, in the order they are sent: what
   * the request gives the coordinator to decide on (ServerCacheCoordinator.Request.prepare)
   */
  public static Set<String> heldCandidates(Parameters pin) {
    Set<String> res = new LinkedHashSet<>();
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      String key = (String) pp.getUserData(MAY_BE_HELD);
      if (key != null) {
        res.add(key);
      }
    }
    return res;
  }

  /**
   * The resources a request's parameters name by url, and would name by version too if the server holds them, by key:
   * the request sends nothing of them, so the coordinator only says whether they are held
   * (ServerCacheCoordinator.Request.refersTo)
   */
  public static Set<String> namedIfHeld(Parameters pin) {
    Set<String> res = new LinkedHashSet<>();
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      String key = (String) pp.getUserData(NAMED_IF_HELD);
      if (key != null) {
        res.add(key);
      }
    }
    return res;
  }

  /**
   * Take out of a request's parameters the resources the server holds (byReference: as the coordinator decided,
   * ServerCacheCoordinator.Request.send). A tx-resource the server holds is left out: the server has it. The
   * operation's own value set, if the server holds it, is named instead: url, and valueSetVersion if it has a version.
   * A value set that is named by url anyway gets its valueSetVersion, if the server holds it (see namedIfHeld).
   * Everything else stays as it was built, in the same order.
   */
  public static void resolveHeld(Parameters pin, Set<String> byReference) {
    if (byReference.isEmpty()) {
      return;
    }
    List<ParametersParameterComponent> res = new ArrayList<>();
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      String key = (String) pp.getUserData(MAY_BE_HELD);
      String named = (String) pp.getUserData(NAMED_IF_HELD);
      if (named != null) {
        res.add(pp);
        if (byReference.contains(named)) {
          res.add(new ParametersParameterComponent().setName("valueSetVersion").setValue(new StringType((String) pp.getUserData(NAMED_VERSION))));
        }
      } else if (key == null || !byReference.contains(key)) {
        res.add(pp);
      } else if ("valueSet".equals(pp.getName())) {
        ValueSet vs = (ValueSet) pp.getResource();
        res.add(new ParametersParameterComponent().setName("url").setValue(new UriType(vs.getUrl())));
        if (vs.hasVersion()) {
          res.add(new ParametersParameterComponent().setName("valueSetVersion").setValue(new StringType(vs.getVersion())));
        }
      }
    }
    pin.getParameterList().clear();
    pin.getParameterList().addAll(res);
  }

  /**
   * resolveHeld, for a batch (constructBatchParameters). A value set named by url can come with a valueSetVersion,
   * and servers apply the url at the top level of a batch to every validation, but not the version: without it, a
   * server that has two versions of the value set could use the wrong one. So the version goes on each validation.
   * The validations are the caller's, and are used again if the request is, so the ones sent are new ones.
   */
  public static void resolveHeldInBatch(Parameters pin, Set<String> byReference) {
    resolveHeld(pin, byReference);
    ParametersParameterComponent version = null;
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      if ("valueSetVersion".equals(pp.getName())) {
        version = pp;
      }
    }
    if (version == null) {
      return;
    }
    List<ParametersParameterComponent> res = new ArrayList<>();
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      if ("validation".equals(pp.getName())) {
        Parameters validation = new Parameters();
        validation.addParameter(version);
        for (ParametersParameterComponent t : ((Parameters) pp.getResource()).getParameterList()) {
          validation.addParameter(t);
        }
        res.add(new ParametersParameterComponent().setName("validation").setResource(validation));
      } else if (pp != version) {
        res.add(pp);
      }
    }
    pin.getParameterList().clear();
    pin.getParameterList().addAll(res);
  }

  /**
   * A value set sent as a tx-resource, without its expansion when the server won't use it: the
   * server expands the compose, and uses an expansion it's sent only when there's no compose, or
   * when a code system the compose includes isn't one it has, or not in the version the compose
   * names. So the expansion is left out when there's a compose and the server lists every code
   * system the compose names in its TerminologyCapabilities, as complete or a fragment, in the
   * version the compose names if it names one. When that isn't known, the value set is sent as it is. (The operation's
   * own valueSet goes without its expansion whenever there's a compose: addServerValidationParameters.)
   * VSAC value sets in IG packages carry their expansions: tx.fhir.org was sent 12 MB of them (RxNorm
   * medication value sets) with every new cache, and expanded the compose anyway (2026-12)
   */
  private CanonicalResource withoutUnusedExpansion(TerminologyClientContext tc, CanonicalResource cr) {
    if (!(cr instanceof ValueSet) || tc == null) {
      return cr;
    }
    ValueSet vs = (ValueSet) cr;
    if (!vs.hasCompose() || !vs.hasExpansion()) {
      return cr;
    }
    try {
      if (tc.getTxCapabilities() == null) {
        return cr;
      }
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        if ((inc.hasSystem() && !serverCanExpand(tc, systemAndVersion(inc))) || hasUnresolvedImport(inc, vs)) {
          return cr;
        }
      }
      for (ConceptSetComponent exc : vs.getCompose().getExcludeList()) {
        if ((exc.hasSystem() && !serverCanExpand(tc, systemAndVersion(exc))) || hasUnresolvedImport(exc, vs)) {
          return cr;
        }
      }
    } catch (Exception e) {
      // not known: send it as it is
      return cr;
    }
    return copyWithoutExpansion(vs);
  }

  /**
   * Whether the server can expand an include of the code system (in the version, if one is named): it lists it in
   * its TerminologyCapabilities, and says that what it has is complete or a fragment. A code system it lists as an
   * example, as not-present or as a supplement, or without saying what content it has, may not be one it can
   * expand, and then the expansion it's sent is its only answer
   */
  private boolean serverCanExpand(TerminologyClientContext tc, String system) throws IOException {
    TerminologyCapabilities.TerminologyCapabilitiesCodeSystemComponent tccs = tc.findSystemDeclaration(system);
    if (tccs == null) {
      return false;
    }
    String content = declaredContent(tccs);
    return "complete".equals(content) || "fragment".equals(content);
  }

  /** what a server says the content of a code system it lists is (an R4 server says it in the cross-version extension). null if it doesn't say */
  private String declaredContent(TerminologyCapabilities.TerminologyCapabilitiesCodeSystemComponent tccs) {
    return tccs.hasContent() ? tccs.getContent().toCode() : tccs.getExtensionString(ExtensionDefinitions.EXT_TX_CAPS_CONTENT);
  }

  /**
   * true if the include (or exclude) imports a value set we don't have, so that it isn't sent either
   * (addDependentResources): the server may not have that value set, and then the expansion is all it
   * has to go on
   */
  private boolean hasUnresolvedImport(ConceptSetComponent inc, ValueSet src) {
    for (CanonicalType c : inc.getValueSetList()) {
      if (host.fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src) == null) {
        return true;
      }
    }
    return false;
  }

  /**
   * A copy of the value set to send to a terminology server in place of one that has both a compose
   * and an expansion, where the server is to work from the compose: what identifies the value set
   * (and where it came from), its implicit rules, its extensions (they say how the compose is processed) and the compose. The expansion isn't
   * copied (it can be megabytes), nor the narrative or the descriptive content, which the server
   * doesn't use
   */
  private ValueSet copyWithoutExpansion(ValueSet vs) {
    ValueSet copy = new ValueSet();
    copy.setId(vs.getId());
    // (implicit rules decide whether the value set can be used at all, and the package it came from decides
    // which versions of what it refers to are the ones it means: addDependentResources)
    if (vs.hasImplicitRulesElement()) {
      copy.setImplicitRulesElement(vs.getImplicitRulesElement().copy(Base.COPY_NOTHING));
    }
    copy.setSourcePackage(vs.getSourcePackage());
    if (vs.hasMeta()) {
      copy.setMeta(vs.getMeta().copy(Base.COPY_NOTHING));
    }
    if (vs.hasLanguageElement()) {
      copy.setLanguageElement(vs.getLanguageElement().copy(Base.COPY_NOTHING));
    }
    for (Resource r : vs.getContainedList()) {
      copy.addContained(r.copy(Base.COPY_NOTHING));
    }
    for (Extension e : vs.getExtensionList()) {
      copy.addExtension(e.copy(Base.COPY_NOTHING));
    }
    for (Extension e : vs.getModifierExtensionList()) {
      copy.addModifierExtension(e.copy(Base.COPY_NOTHING));
    }
    if (vs.hasUrlElement()) {
      copy.setUrlElement(vs.getUrlElement().copy(Base.COPY_NOTHING));
    }
    for (Identifier id : vs.getIdentifierList()) {
      copy.addIdentifier(id.copy(Base.COPY_NOTHING));
    }
    if (vs.hasVersionElement()) {
      copy.setVersionElement(vs.getVersionElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasVersionAlgorithm()) {
      copy.setVersionAlgorithm(vs.getVersionAlgorithm().copy(Base.COPY_NOTHING));
    }
    if (vs.hasNameElement()) {
      copy.setNameElement(vs.getNameElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasTitleElement()) {
      copy.setTitleElement(vs.getTitleElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasStatusElement()) {
      copy.setStatusElement(vs.getStatusElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasExperimentalElement()) {
      copy.setExperimentalElement(vs.getExperimentalElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasDateElement()) {
      copy.setDateElement(vs.getDateElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasImmutableElement()) {
      copy.setImmutableElement(vs.getImmutableElement().copy(Base.COPY_NOTHING));
    }
    if (vs.hasCompose()) {
      copy.setCompose(vs.getCompose().copy(Base.COPY_NOTHING));
    }
    return copy;
  }

  private String systemAndVersion(ConceptSetComponent inc) {
    return inc.hasVersion() ? inc.getSystem()+"|"+inc.getVersion() : inc.getSystem();
  }

  private boolean hasCanonicalResource(Parameters pin, String name, String vUrl) {
    for (ParametersParameterComponent p : pin.getParameterList()) {
      if (name.equals(p.getName()) && p.hasResource() &&
        p.getResource() instanceof CanonicalResource && vUrl.equals(((CanonicalResource) p.getResource()).getVUrl())) {
        return true;
      }
    }
    return false;
  }
}
