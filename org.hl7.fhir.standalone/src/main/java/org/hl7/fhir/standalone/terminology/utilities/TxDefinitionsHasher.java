package org.hl7.fhir.standalone.terminology.utilities;

import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;

/**
 * A hash of the local definitions that decide the answer to a terminology request, for the
 * key of its entry in the {@link TerminologyCache}: a different definition is a different key, so loading something says
 * nothing about the entries that are already there, and contexts that have loaded different things can share a cache.
 * <p>
 * What goes in it is what can change the answer, of what is sent to the server or used to work it out here:
 * <ul>
 * <li>the content of the value set, and the value sets it imports, all the way down</li>
 * <li>the content of the code systems they and the codings use, when the content is here</li>
 * <li>the supplements to those code systems that are used: the global ones, and the ones that are named, by a value set
 * or by useSupplement (in the request, or declared by a value set). The others make no difference (see CodeSystemUtilities.isGlobalSupplement)</li>
 * <li>if an import can't be found, so it isn't known what it uses, every global supplement</li>
 * </ul>
 * What isn't here, and what was fetched from a server, is left out: that is the server's business, and the key has to be
 * the same before it is fetched and after.
 */
public class TxDefinitionsHasher {

  /** what a value set uses, without the codings that are validated against it */
  private static class Scope {
    private final Set<String> digests = new TreeSet<>();
    /** url, or url|version */
    private final Set<String> systems = new LinkedHashSet<>();
    /** the supplements that are named: url, or url|version */
    private final Set<String> named = new LinkedHashSet<>();
    private boolean unresolved;

    private Scope copy() {
      Scope res = new Scope();
      res.digests.addAll(digests);
      res.systems.addAll(systems);
      res.named.addAll(named);
      res.unresolved = unresolved;
      return res;
    }
  }

  private static class CachedScope {
    private final String parameters;
    private final Scope scope;

    private CachedScope(String parameters, Scope scope) {
      this.parameters = parameters;
      this.scope = scope;
    }
  }

  private final BaseWorkerContext context;
  /** by identity (resources don't override equals), and only good for scopesVersion */
  private final Map<ValueSet, CachedScope> scopes = new WeakHashMap<>();
  private long scopesVersion = -1;

  public TxDefinitionsHasher(BaseWorkerContext context) {
    this.context = context;
  }

  /**
   * @param vs null if there isn't one, or it isn't known here (then unknownValueSet is true)
   * @return "" if there is nothing here that decides the answer
   */
  public String hash(ValueSet vs, boolean unknownValueSet, List<Coding> codings, Parameters parameters) {
    Scope scope = scopeOf(vs, parameters).copy();
    scope.unresolved = scope.unresolved || unknownValueSet;
    for (Coding c : codings) {
      if (c.hasSystem()) {
        addSystem(scope, c.getSystem(), c.getVersion(), VersionResolutionRules.defaultRule(), null, parameters);
      }
    }
    addSupplements(scope);
    return scope.digests.isEmpty() ? "" : context.getTxCache().hashJson(String.join(",", scope.digests));
  }

  private Scope scopeOf(ValueSet vs, Parameters parameters) {
    String key = relevantParameters(parameters);
    long version = context.getDefinitionsVersion();
    if (vs != null) {
      synchronized (scopes) {
        if (scopesVersion != version) {
          scopes.clear();
          scopesVersion = version;
        }
        CachedScope cached = scopes.get(vs);
        if (cached != null && cached.parameters.equals(key)) {
          return cached.scope;
        }
      }
    }
    // not under the lock: this can load resources, and ask a server for an import
    Scope res = new Scope();
    addNamedInParameters(res, parameters);
    if (vs != null) {
      addValueSet(res, vs, parameters, new HashSet<>());
      synchronized (scopes) {
        if (scopesVersion == version && context.getDefinitionsVersion() == version) {
          scopes.put(vs, new CachedScope(key, res));
        }
      }
    }
    return res;
  }

  private void addValueSet(Scope scope, ValueSet vs, Parameters importerParameters, Set<String> visited) {
    Parameters parameters = withDeclared(vs, importerParameters);
    // more than once if it is imported with different parameters, since they decide what it uses
    if (vs.hasUrl() && !visited.add(vs.getVersionedUrl() + "\n" + relevantParameters(parameters))) {
      return;
    }
    addNamedInParameters(scope, parameters);
    if (vs.hasUrl() && !vs.hasUserData(UserDataNames.render_external_link)) { // see BaseWorkerContext.findTxResource
      scope.digests.add(context.getTxCache().contentDigest(vs));
    }
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValueCanonicalType()) {
        scope.named.add(ext.getValueCanonicalType().asStringValue());
      }
    }
    if (vs.hasCompose()) {
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        addInclude(scope, inc, vs, parameters, visited);
      }
      for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
        addInclude(scope, inc, vs, parameters, visited);
      }
    }
  }

  private void addInclude(Scope scope, ConceptSetComponent inc, ValueSet src, Parameters parameters, Set<String> visited) {
    for (CanonicalType c : inc.getValueSetList()) {
      if (c.hasValue()) {
        addImport(scope, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), src, parameters, visited);
        // the local expander uses the version the parameters give it
        for (String version : pinnedVersions(c.getValue(), parameters, "default-valueset-version")) {
          addImport(scope, c.getValue() + "|" + version, ExtensionUtilities.getVersionResolutionRules(c), src, parameters, visited);
        }
      }
    }
    if (inc.hasSystem()) {
      addSystem(scope, inc.getSystem(), inc.getVersion(), ExtensionUtilities.getVersionResolutionRules(inc), src, parameters);
    }
  }

  private void addImport(Scope scope, String url, VersionResolutionRules rules, ValueSet src, Parameters parameters, Set<String> visited) {
    ValueSet vs = null;
    try {
      // from a server if it isn't here, as the request will: what it uses decides which supplements matter
      vs = context.findTxResource(ValueSet.class, url, rules, null, src);
    } catch (RuntimeException e) {
      scope.digests.add("can't load " + url);
    }
    if (vs == null) {
      scope.unresolved = true;
    } else {
      addValueSet(scope, vs, parameters, visited);
    }
  }

  private void addSystem(Scope scope, String system, String version, VersionResolutionRules rules, ValueSet src, Parameters parameters) {
    // the server is sent the one found without the version, the local code uses the version, or the one the parameters give
    addCodeSystem(scope, system, null, rules, src);
    if (version != null) {
      addCodeSystem(scope, system, version, rules, src);
    }
    for (String v : pinnedVersions(system, parameters, "force-system-version", "system-version", "check-system-version", "default-system-version")) {
      addCodeSystem(scope, system, v, rules, src);
    }
  }

  private void addCodeSystem(Scope scope, String system, String version, VersionResolutionRules rules, ValueSet src) {
    scope.systems.add(version == null ? system : system + "|" + version);
    try {
      CodeSystem cs = context.fetchResource(CodeSystem.class, system, rules, version, src);
      if (cs != null) {
        if (version == null && cs.hasVersion()) {
          scope.systems.add(system + "|" + cs.getVersion());
        }
        if (isContentHere(cs)) {
          scope.digests.add(context.getTxCache().contentDigest(cs));
        }
      }
    } catch (RuntimeException e) {
      scope.digests.add("can't load " + system + "|" + version);
    }
  }

  private static boolean isContentHere(CodeSystem cs) {
    return !cs.hasUserData(UserDataNames.tx_from_server)
      && (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT);
  }

  private void addSupplements(Scope scope) {
    List<CodeSystem> supplements = new ArrayList<>();
    if (scope.unresolved) {
      supplements.addAll(context.fetchAllSupplements());
    } else {
      for (String s : scope.systems) {
        int i = s.indexOf('|');
        supplements.addAll(context.fetchSupplementsFor(i < 0 ? s : s.substring(0, i), i < 0 ? null : s.substring(i + 1)));
      }
    }
    for (CodeSystem supplement : supplements) {
      if (CodeSystemUtilities.isGlobalSupplement(supplement) || scope.named.contains(supplement.getUrl()) || scope.named.contains(supplement.getVersionedUrl())) {
        scope.digests.add(context.getTxCache().contentDigest(supplement));
      }
    }
  }

  /**
   * The parameters, and the ones the value set declares in its compose (valueset-expansion-parameter), which apply to it
   * and to what it imports. Where both have one, the request's is used (see ValueSetExpander.mergeComposeParameters), but
   * it does no harm to have what the other one refers to in the hash as well
   */
  private static Parameters withDeclared(ValueSet vs, Parameters parameters) {
    if (!vs.hasCompose()) {
      return parameters;
    }
    Parameters res = null;
    for (Extension ext : vs.getCompose().getExtensionsByUrl(ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD)) {
      String name = ext.getExtensionString("name");
      Extension value = ext.getExtensionByUrl("value");
      if (isRelevant(name) && value != null && value.hasValue()) {
        if (res == null) {
          res = new Parameters();
          if (parameters != null) {
            for (ParametersParameterComponent p : parameters.getParameterList()) {
              if (isRelevant(p.getName())) {
                res.getParameterList().add(p);
              }
            }
          }
        }
        res.addParameter().setName(name).setValue(value.getValue());
      }
    }
    return res == null ? parameters : res;
  }

  private static void addNamedInParameters(Scope scope, Parameters parameters) {
    if (parameters != null) {
      for (ParametersParameterComponent p : parameters.getParameterList()) {
        if ("useSupplement".equals(p.getName()) && p.hasValue()) {
          scope.named.add(p.getValue().primitiveValue());
        }
      }
    }
  }

  private static List<String> pinnedVersions(String url, Parameters parameters, String... names) {
    List<String> res = new ArrayList<>();
    if (parameters != null && !url.contains("|")) {
      for (ParametersParameterComponent p : parameters.getParameterList()) {
        String v = p.getName() != null && Utilities.existsInList(p.getName().toLowerCase(Locale.ROOT), names) && p.hasValue() ? p.getValue().primitiveValue() : null;
        if (v != null && v.startsWith(url + "|")) {
          res.add(v.substring(url.length() + 1));
        }
      }
    }
    return res;
  }

  /** the parameters that decide what is used, each once. All of them are in the cache key itself */
  private static String relevantParameters(Parameters parameters) {
    Set<String> res = new TreeSet<>();
    if (parameters != null) {
      for (ParametersParameterComponent p : parameters.getParameterList()) {
        if (p.hasValue() && isRelevant(p.getName())) {
          res.add(p.getName() + "=" + p.getValue().primitiveValue());
        }
      }
    }
    return String.join("\n", res);
  }

  private static boolean isRelevant(String name) {
    return name != null && Utilities.existsInList(name.toLowerCase(Locale.ROOT), "usesupplement", "default-valueset-version", "force-system-version", "system-version", "check-system-version", "default-system-version");
  }
}
