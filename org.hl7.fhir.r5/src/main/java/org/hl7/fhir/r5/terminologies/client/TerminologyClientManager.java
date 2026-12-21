package org.hl7.fhir.r5.terminologies.client;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r5.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.terminologies.CodeSystemUtilities;
import org.hl7.fhir.r5.terminologies.ImplicitValueSets;
import org.hl7.fhir.r5.terminologies.ValueSetUtilities;
import org.hl7.fhir.r5.terminologies.client.TerminologyClientContext.TerminologyClientContextUseType;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache.SourcedCodeSystem;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache.SourcedValueSet;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.VersionUtil;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.*;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.*;


/**
 * The terminology servers a worker context uses: the master server, and whatever other servers the ecosystem
 * routes requests to. Each is held as a TerminologyClientContext.
 * <p>
 * <b>The manager owns its clients, and they are frozen.</b> A client given to setMasterClient(), and every client
 * the manager creates for another server, is frozen (see ITerminologyClient5.freeze()), because it is shared by every thread
 * using the worker context. Set a client up - client headers, format, languages, request id provider - before
 * giving it to the manager: afterwards those setters throw an IllegalStateException, whoever calls them. What can
 * still be changed is what this class passes on to the master client - setUserAgent(), setLogger() and
 * setRetryCount() - and the cache id, which the contexts look after.
 */
public class TerminologyClientManager implements ITerminologyClientManager {

  private ImplicitValueSets implicitValueSets;

  public class ServerOptionList {
    private String url;
    private List<String> authoritative = new ArrayList<String>();
    private List<String> candidates = new ArrayList<String>();
    private String language; // the language this resolution was made for (null = no language; see Language Specific Claims in the tx ecosystem IG)
    private boolean fallback; // the registry couldn't be asked, so this is just the master server - use it for this run, but don't persist it
    
    public ServerOptionList(String url, String address) {
      this.url = url;
      candidates.add(address);
    }
    
    public ServerOptionList(String url) {
      this.url = url;
    }

    public ServerOptionList(String url,List<String> auth, List<String> cand) {
      this.url = url;
      authoritative.addAll(auth);
      candidates.addAll(cand);
    }

    public void replace(String src, String dst) {
      for (int i = 0; i < candidates.size(); i++) {
        if (candidates.get(i).contains("://"+src)) {
          candidates.set(i, candidates.get(i).replace("://"+src, "://"+dst));
        }
      }
      for (int i = 0; i < authoritative.size(); i++) {
        if (authoritative.get(i).contains("://"+src)) {
          authoritative.set(i, authoritative.get(i).replace("://"+src, "://"+dst));
        }
      }      
    }

    @Override
    public String toString() {
      return "["+url+(language == null ? "" : " in "+language)+ "]: authoritative = " + CommaSeparatedStringBuilder.join("|", authoritative)+ ", candidates=" + CommaSeparatedStringBuilder.join("|", candidates);
    }    
    
  }

  public ITerminologyClientFactory5 getFactory() {
    return factory;
  }

  public class InternalLogEvent {
    private boolean error;
    private String message;
    private String server;
    private String vs;
    private String systems;
    private String choices;
    private String context;
    private String request;
    protected InternalLogEvent(String message, String server, String vs, String systems, String choices) {
      super();
      this.message = message;
      this.server = server;
      this.vs = vs;
      this.systems = systems;
      this.choices = choices;
    }
    protected InternalLogEvent(String message, String ctxt, String request) {
      super();
      error = true;
      this.message = message;
      this.context = ctxt;
      this.request = request;
    }
    public String getMessage() {
      return message;
    }
    public String getVs() {
      return vs;
    }
    public String getSystems() {
      return systems;
    }
    public String getChoices() {
      return choices;
    }
    public String getServer() {
      return server;
    }
    public boolean isError() {
      return error;
    }
    public String getContext() {
      return context;
    }
    public String getRequest() {
      return request;
    }
  }

  public static final String UNRESOLVED_VALUESET = "--unknown--";

  private static final boolean IGNORE_TX_REGISTRY = false;
  
  private ITerminologyClientFactory5 factory;
  // clients by server address; read (e.g. getBatchUnsupported) while chooseServer adds to it
  private List<TerminologyClientContext> serverList = new CopyOnWriteArrayList<>();
  private Map<String, TerminologyClientContext> serverMap = new HashMap<>(); // clients by server address
  private Map<String, Boolean> serverSupportMap = new HashMap<>(); // clients by server address
  private Map<String, ServerOptionList> resMap = new HashMap<>(); // client resolution list
  private List<InternalLogEvent> internalLog = new ArrayList<>();
  protected Parameters expParameters;

  private TerminologyCache cache;

  private File cacheFile;
  private String usage;

  // the ecosystem coordination server (tx-reg) - see setMasterClient. null when there is no ecosystem
  private String monitorServiceURL;

  // the registry the persisted resolutions in system-map.json were made against (see setCache)
  private String cacheRegistryURL;

  private boolean useEcosystem;

  private ILoggingService logger;

  private int ecosystemfailCount;

  // canonicals for which a findValueSetOnServer / findCodeSystemOnServer call failed in this run
  // (registry or server down, timeout, error) rather than got an answer - see lookupFailed().
  // Only ever added to, so a concurrent lookup of the same canonical can't clear a failure
  private Set<String> failedLookups = ConcurrentHashMap.newKeySet();

  // hosts (with the usage, if there is one: see unknownHostKey) that the registry said, when it
  // found no server for a code system on them, no server hosts any code system on at all
  // (unknown-host: see 'Unknown Hosts' in the tx ecosystem IG). The registry isn't asked about
  // any other code system on them in this run. Not persisted: like any other resolution that
  // found nothing, it's asked again next run
  private Set<String> unknownHosts = ConcurrentHashMap.newKeySet();

  // Set once by shutdown(). A manager must release its hold on each server context
  // exactly once, or the holder count those contexts keep goes wrong and a shared
  // cache is closed while another manager is still using it - so repeat shutdowns
  // (unload() is a best-effort path that may run more than once) do nothing here.
  private boolean isShutdown;

  public TerminologyClientManager(ITerminologyClientFactory5 factory, ILoggingService logger) {
    super();
    this.factory = factory;
    this.logger = logger;
    implicitValueSets = new ImplicitValueSets(null);
  }

  /**
   * Adopt another manager's servers. Note that this shares the server contexts by
   * reference - it does not build new ones - so afterwards both managers are using
   * the same connections and the same server-side terminology caches. Each context
   * is retained here so it knows it now has two holders, and only releases its
   * cache when the last of them shuts down (see TerminologyClientContext.shutdown).
   */
  public void copy(TerminologyClientManager other) {
    for (TerminologyClientContext server : other.serverList) {
      server.retain();
    }
    serverList.addAll(other.serverList);
    serverMap.putAll(other.serverMap);
    resMap.putAll(other.resMap);
    unknownHosts.addAll(other.unknownHosts);
    useEcosystem = other.useEcosystem;
    ecosystemfailCount = other.ecosystemfailCount;
    monitorServiceURL = other.monitorServiceURL;
    cacheRegistryURL = other.cacheRegistryURL;
    factory = other.factory;
    usage = other.usage;
    internalLog = other.internalLog;
  }


  public TerminologyClientContext chooseServer(ValueSet vs, Set<String> systems, boolean expand) throws TerminologyServiceException {
    return chooseServer(vs, systems, expand, null);
  }

  /**
   * Choose a server for a set of code systems.
   * 
   * language is the language(s) of the request being routed, in Accept-Language syntax, or null.
   * Language specific authoritative claims in the ecosystem registration are only considered when
   * a language is passed, so it should only be provided when the operation being routed is language
   * sensitive (an expansion where the display language matters, a validation that checks a display,
   * a lookup that returns designations). The routing language and the language on the subsequent
   * operation must agree, or the routing is meaningless.
   */
  public TerminologyClientContext chooseServer(ValueSet vs, Set<String> systems, boolean expand, String language) throws TerminologyServiceException {
    return chooseServerInt(vs, withRequiredSupplements(vs, systems), expand, language);
  }

  private TerminologyClientContext chooseServerInt(ValueSet vs, Set<String> systems, boolean expand, String language) throws TerminologyServiceException {
    if (serverList.isEmpty()) {
      return null;
    }
    if (systems.contains(UNRESOLVED_VALUESET) || systems.isEmpty() || !useEcosystem) {
      return getMaster();
    }
    language = effectiveLanguage(language, expand);
    
    List<ServerOptionList> choices = new ArrayList<>();
    for (String s : systems) {
      choices.add(findServerForSystem(s, language));
    }    
    
    TerminologyClientContext agreed = findAuthoritativeServer(vs, systems, expand, choices);
    if (agreed != null) {
      return agreed;
    }

    for (String sys : systems) {
      String uri = sys.contains("|") ? sys.substring(0, sys.indexOf("|")) : sys;
      // this list is the list of code systems that have special handling on tx.fhir.org, and might not be resolved above.
      // we don't want them to go to secondary servers (e.g. VSAC) by accident (they might go deliberately above)
      if (Utilities.existsInList(uri, "http://snomed.info/sct") && systems.size() > 1) {
        Set<String> sct = new HashSet<>();
        sct.add("http://snomed.info/sct");
        return chooseServerInt(vs, sct, expand, language);
      }
      if (Utilities.existsInList(uri, "http://unitsofmeasure.org", "http://loinc.org", "http://snomed.info/sct",
        "http://www.nlm.nih.gov/research/umls/rxnorm", "http://hl7.org/fhir/sid/cvx", "urn:ietf:bcp:13", "urn:ietf:bcp:47",
        "urn:ietf:rfc:3986", "http://www.ama-assn.org/go/cpt", "urn:oid:1.2.36.1.2001.1005.17", "urn:iso:std:iso:3166",
        "http://varnomen.hgvs.org", "http://unstats.un.org/unsd/methods/m49/m49.htm", "urn:iso:std:iso:4217",
        "http://hl7.org/fhir/sid/ndc", "http://fhir.ohdsi.org/CodeSystem/concepts", "http://fdasis.nlm.nih.gov", "https://www.usps.com/")) {
        TerminologyClientContext pserver = findPrimaryServer(serverList);
        log(vs, pserver.getAddress(), systems, choices, "Use primary server for "+uri);
        return pserver;
      }
    }

    agreed = findCandidateServer(vs, systems, expand, choices);
    if (agreed != null) {
      return agreed;
    }


    // no agreement - take the one that is most authoritative
    Map<String, Integer> counts = new HashMap<>();
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        counts.put(s, counts.getOrDefault(s, 0) + 1);
      }
    }
    // Find the maximum
    String max = counts.entrySet().stream()
        .max(Map.Entry.comparingByValue())
        .map(Map.Entry::getKey)
        .orElse(null);
    if (max != null) {
      log(vs, max, systems, choices, "Found most authoritative server "+max);
      return findClientContext(max, systems, expand);
    }

    // no agreement? Then what we do depends     
    if (vs != null) {
      if (vs.hasUserData(UserDataNames.render_external_link)) {
        String el = vs.getUserString(UserDataNames.render_external_link);
        if ("https://vsac.nlm.nih.gov".equals(el)) {
          el = getMaster().getAddress();
        }
        if (systems.size() == 1) {
          log(vs, el, systems, choices, "Not handled by any servers. Using source @ '"+el+"'");
        } else {
          log(vs, el, systems, choices, "Handled by multiple servers. Using source @ '"+el+"'");
        }        
        return findClientContext(el, systems, expand);
      } else {
        if (systems.size() == 1) {
          log(vs, serverList.get(0).getAddress(), systems, choices, "System not handled by any servers. Using primary server");
        } else {
          log(vs, serverList.get(0).getAddress(), systems, choices, "Systems handled by multiple servers. Using primary server");
        }
        return findClientContext(serverList.get(0).getAddress(), systems, expand);
      }      
    } else {
      if (systems.size() == 1) {
        log(vs, serverList.get(0).getAddress(), systems, choices, "System not handled by any servers. Using primary server");
      } else {
        log(vs, serverList.get(0).getAddress(), systems, choices, "Systems handled by multiple servers. Using primary server");
      }
      log(vs, serverList.get(0).getAddress(), systems, choices, "Fallback: primary server");
      return findClientContext(serverList.get(0).getAddress(), systems, expand);
    }
  }

  /**
   * the registry answered, but knows of no server at all for the system
   */
  /**
   * Choose a server that can handle all of these code systems by itself, or null if there isn't one.
   *
   * chooseServer() always picks a server, even when the systems are spread across servers and none of
   * them can do it all. This only returns a server when one server is authoritative or a candidate for
   * all of the systems (or there's only one system, or the ecosystem isn't in use), so the caller can
   * send a whole value set there, instead of splitting it up by code system (fhir-ig-publisher#1469)
   */
  public TerminologyClientContext chooseSingleServer(ValueSet vs, Set<String> systems, boolean expand) throws TerminologyServiceException {
    if (serverList.isEmpty() || systems.isEmpty() || systems.contains(UNRESOLVED_VALUESET)) {
      return null;
    }
    systems = withRequiredSupplements(vs, systems);
    if (systems.size() == 1 || !useEcosystem) {
      return chooseServer(vs, systems, expand);
    }
    String language = effectiveLanguage(null, expand);
    List<ServerOptionList> choices = new ArrayList<>();
    for (String s : systems) {
      choices.add(findServerForSystem(s, language));
    }
    TerminologyClientContext agreed = findAuthoritativeServer(vs, systems, expand, choices);
    if (agreed == null) {
      agreed = findCandidateServer(vs, systems, expand, choices);
    }
    if (agreed == null) {
      log(vs, null, systems, choices, "No single server handles all the systems");
    }
    return agreed;
  }

  /**
   * The supplements a value set requires (valueset-supplement) are routed as if they were code systems
   * in their own right: the server that does the operation has to know them, so a server that is
   * authoritative for the code system, but doesn't know the supplement, is the wrong choice (e.g. a
   * value set from the Canadian server that includes v3 ActCode, and requires the Infoway fr-CA
   * supplement to it, has to go to the Canadian server, not to tx.fhir.org). The registry resolves a
   * supplement url (and version) the same way it does a code system url.
   *
   * Returns a new set if anything is added - the caller's set is not changed (it may be immutable)
   */
  private Set<String> withRequiredSupplements(ValueSet vs, Set<String> systems) {
    if (vs == null) {
      return systems;
    }
    Set<String> res = null;
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValue() && ext.getValue().isPrimitive() && !Utilities.noString(ext.getValue().primitiveValue())) {
        String supp = ext.getValue().primitiveValue();
        if (!systems.contains(supp)) {
          if (res == null) {
            res = new HashSet<>(systems);
          }
          res.add(supp);
        }
      }
    }
    return res == null ? systems : res;
  }

  private TerminologyClientContext findAuthoritativeServer(ValueSet vs, Set<String> systems, boolean expand, List<ServerOptionList> choices) {
    // first we look for a server that's authoritative for all of them
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        boolean ok = true;
        for (ServerOptionList t : choices) {
          if (!t.authoritative.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          log(vs, s, systems, choices, "Found authoritative server "+s);
          return findClientContext(s, systems, expand);
        }
      }
    }

    // now we look for a server that's authoritative for one of them and a candidate for the others.
    // A system that the registry knows no server for at all doesn't constrain the choice - any
    // server is as good as any other for it - so it doesn't stop a server qualifying here
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        boolean ok = true;
        for (ServerOptionList t : choices) {
          if (!isUnresolved(t) && !t.authoritative.contains(s) && !t.candidates.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          log(vs, s, systems, choices, "Found partially authoritative server "+s);
          return findClientContext(s, systems, expand);
        }
      }
    }
    return null;
  }

  private TerminologyClientContext findCandidateServer(ValueSet vs, Set<String> systems, boolean expand, List<ServerOptionList> choices) {
    // now we look for a server that's a candidate for all of them (again, systems no server is
    // known for don't constrain the choice), and that actually has a usable copy of the code
    // systems. The support check costs a round trip (or several) per server, so it's only done
    // for a server that would otherwise be chosen, stopping at the first that passes. Note that
    // the outcome of the check is not written back to the ServerOptionList objects: they are
    // cached in resMap (and persisted to system-map.json), and must keep recording what the
    // registry actually said, not the outcome of a possibly-transient support check
    for (ServerOptionList ol : choices) {
      for (String s : ol.candidates) {
        boolean ok = true;
        for (ServerOptionList t : choices) {
          if (!isUnresolved(t) && !t.candidates.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          ok = actuallySupportsAll(vs, s, systems, choices);
        }
        if (ok) {
          log(vs, s, systems, choices, "Found candidate server " + s);
          return findClientContext(s, systems, expand);
        }
      }
    }
    return null;
  }

  private boolean isUnresolved(ServerOptionList choice) {
    return choice.authoritative.isEmpty() && choice.candidates.isEmpty();
  }

  /**
   * check that a candidate server really has a usable copy of each of the code systems
   * it is a candidate for. Systems where tx.fhir.org is among the candidates aren't
   * checked (then the registry is trusted)
   */
  private boolean actuallySupportsAll(ValueSet vs, String server, Set<String> systems, List<ServerOptionList> choices) {
    for (ServerOptionList t : choices) {
      if (isUnresolved(t) || !t.candidates.contains(server) || hasTxFhirOrgCandidate(t)) {
        continue;
      }
      if (!isSupportedServer(server, t.url)) {
        log(vs, null, systems, choices, "Candidate server "+server+" dropped for "+t.url+": no usable copy of the code system found there");
        return false;
      }
    }
    return true;
  }

  private boolean hasTxFhirOrgCandidate(ServerOptionList choice) {
    for (String s : choice.candidates) {
      if (isTxFhirOrg(s)) {
        return true;
      }
    }
    return false;
  }

  private boolean isSupportedServer(String server, String url) {
    if (isTxFhirOrg(server)) {
      return true;
    }
    return checkCSAvailable(server, url);
  }

  private boolean isTxFhirOrg(String s) {
    String server = s.replace("http://", "https://");
    return Utilities.startsWithInList(server, "https://tx.fhir.org/", "https://tx-dev.fhir.org/");
  }

  private TerminologyClientContext findPrimaryServer(List<TerminologyClientContext> serverList) {
    for (TerminologyClientContext sc : serverList) {
      if (Utilities.existsInList(sc.getAddress(), FhirSettings.getTxFhirProduction(), FhirSettings.getTxFhirDevelopment(), FhirSettings.getTxFhirLocal())) {
        return sc;
      }
    }
    return serverList.get(0);
  }

  public TerminologyClientContext chooseServer(String vs, boolean expand) throws TerminologyServiceException {
    return chooseServer(vs, expand, null);
  }

  public TerminologyClientContext chooseServer(String vs, boolean expand, String language) throws TerminologyServiceException {
    if (serverList.isEmpty()) {
      return null;
    }
    if (IGNORE_TX_REGISTRY || !useEcosystem) {
      return findClientContext(getMasterClient().getAddress(), null, expand);
    }
    language = effectiveLanguage(language, expand);
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&valueSet="+Utilities.URLEncode(vs));
    if (usage != null) {
      request = request + "&usage="+usage;
    } 
    if (language != null) {
      request = request + "&language="+Utilities.URLEncode(language);
    }
    try {
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
        return findClientContext(item.asString("url"), null, expand);
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        return findClientContext(item.asString("url"), null, expand);
      }
    } catch (Exception e) {
      String msg = "Error resolving valueSet "+vs+": "+e.getMessage();
      if (!hasMessage(msg)) {
        internalLog.add(new InternalLogEvent(msg, vs, request));
      }
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      // no server because the registry couldn't be asked, not because none has it
      failedLookups.add(vs);
    }
    return null; 
  }

  private void log(ValueSet vs, String server, Set<String> systems, List<ServerOptionList> choices, String message) {
    String svs = (vs == null ? "null" : vs.getVersionedUrl());
    String sys = systems.isEmpty() ? "--" : systems.size() == 1 ? systems.iterator().next() : systems.toString();
    String sch = choices.isEmpty() ? "--" : choices.size() == 1 ? choices.iterator().next().toString() : choices.toString();
    internalLog.add(new InternalLogEvent(message, server, svs, sys, sch));
  }

  @Override
  public String getBatchUnsupported(String server) {
    // by the client's own address: serverMap is keyed by the address it was asked for, without the /r4 etc that the
    // client may have added
    for (TerminologyClientContext client : serverList) {
      if (client.getAddress().equals(server)) {
        return client.getBatchUnsupported();
      }
    }
    return null;
  }

  private TerminologyClientContext findClientContext(String server, Set<String> systems, boolean expand) {
    server = ManagedWebAccess.makeSecureRef(server);
    TerminologyClientContext client = serverMap.get(server);
    if (client == null) {
      try {
        client = new TerminologyClientContext(factory.makeClientR5("id"+(serverList.size()+1), server, getMasterClient().getUserAgent(), getMasterClient().getLogger()), cache, false, logger);
      } catch (Exception e) {
        throw new TerminologyServiceException("Error accessing "+server+" for "+CommaSeparatedStringBuilder.join(",", systems)+": "+e.getMessage(), e);
      }
      //client.setTxCache(cache);
      serverList.add(client);
      serverMap.put(server, client);
    }
    client.seeUse(systems, expand ? TerminologyClientContextUseType.expand : TerminologyClientContextUseType.validate);
    return client;
  }

  /**
   * All access to the ecosystem coordination server (tx-reg) goes through here, so that
   * tests can supply their own registry responses without any network access
   * (see TerminologyClientManagerLanguageTest)
   */
  protected JsonObject fetchRegistryJson(String request) throws IOException, org.hl7.fhir.utilities.json.JsonException {
    return JsonParser.parseObjectFromUrl(request);
  }

  private ServerOptionList findServerForSystem(String s, String language) throws TerminologyServiceException {
    // resolutions are language specific - the server chosen for German requests is not the
    // right resolution for the same code system in English - so resolutions are remembered
    // (and persisted) against both the code system and the language they were made for
    String key = language == null ? s : s+" in "+language;
    ServerOptionList serverList = resMap.get(key);
    if (serverList == null) {
      serverList = decideWhichServer(s, language);
      // testing support
      try {
        serverList.replace("tx.fhir.org", host());
      } catch (MalformedURLException e) {
      }
      resMap.put(key, serverList);
      save();
    }
    return serverList;
  }

  private String host() throws MalformedURLException {
    URL url = URI.create(getMasterClient().getAddress()).toURL();
    if (url.getPort() > 0) {
      return url.getHost()+":"+url.getPort();
    } else {
      return url.getHost();
    }
  }

  /**
   * The language to use for routing: whatever the caller passed, if anything, else (for
   * expansions) whatever displayLanguage is fixed in the expansion parameters - the same
   * approach as the version handling in decideWhichServer()
   */
  private String effectiveLanguage(String language, boolean expand) {
    if (language != null) {
      language = language.trim();
      if (language.isEmpty()) {
        language = null;
      }
    }
    if (language == null && expand && expParameters != null) {
      for (ParametersParameterComponent p : expParameters.getParameter()) {
        if ("displayLanguage".equals(p.getName()) && p.hasValuePrimitive()) {
          language = p.getValue().primitiveValue();
        }
      }
    }
    return language;
  }

  /**
   * The host of an http: or https: code system url (any version after '|' ignored), as the
   * registry gives it in unknown-host: lower case, with the port if it isn't the scheme's
   * default. null for anything else (urn:oid:, urn:uuid: ...)
   */
  public static String hostOf(String url) {
    if (url == null) {
      return null;
    }
    String base = url.contains("|") ? url.substring(0, url.indexOf("|")) : url;
    String lower = base.toLowerCase(Locale.ROOT);
    boolean https = lower.startsWith("https://");
    if (!https && !lower.startsWith("http://")) {
      return null;
    }
    try {
      URI uri = new URI(base);
      String host = uri.getHost();
      if (host == null || host.isEmpty()) {
        return null;
      }
      host = host.toLowerCase(Locale.ROOT);
      int port = uri.getPort();
      if (port > 0 && port != (https ? 443 : 80)) {
        host = host + ":" + port;
      }
      return host;
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /**
   * What an unknown host is remembered under: the registry's answer depends on the usage
   * as well as the host (the FHIR version is fixed for a manager)
   */
  private String unknownHostKey(String url) {
    String host = hostOf(url);
    return host == null ? null : usage == null ? host : host + "|" + usage;
  }

  /** Whether the registry has said, in this run, that it knows of no code system on url's host */
  private boolean isUnknownHost(String url) {
    String hostKey = unknownHostKey(url);
    return hostKey != null && unknownHosts.contains(hostKey);
  }

  /**
   * The search for a canonical (url|version) on a server: by url, and by version if there is one. The url is
   * what's before the first '|' (a url can't have a '|' in it; a version could)
   */
  static String searchCriteria(String canonical) {
    CanonicalPair cp = CanonicalPair.of(canonical);
    return "?_format=json&url="+Utilities.URLEncode(cp.getUrl())+(cp.hasVersion() ? "&version="+Utilities.URLEncode(cp.getVersion()) : "");
  }

  /**
   * When a resolution of url found nothing, remember it if the registry said that it knows
   * of no code system on url's host at all
   */
  private void seeUnknownHost(String url, JsonObject json) {
    String host = hostOf(url);
    if (host != null && json.has("unknown-host") && host.equals(json.asString("unknown-host"))) {
      unknownHosts.add(unknownHostKey(url));
    }
  }

  private ServerOptionList decideWhichServer(String url, String language) {
    if (IGNORE_TX_REGISTRY || !useEcosystem) {
      return new ServerOptionList(url, getMasterClient().getAddress());
    }
    if (expParameters != null) {
      if (!url.contains("|")) {
        // the client hasn't specified an explicit version, but the expansion parameters might
        for (ParametersParameterComponent p : expParameters.getParameter()) {
          if (Utilities.existsInList(p.getName(), "system-version", "force-system-version") && p.hasValuePrimitive() && p.getValue().primitiveValue().startsWith(url+"|")) {
            url = p.getValue().primitiveValue();
          }
        }
      } else {
        // the expansion parameters might override the version
        for (ParametersParameterComponent p : expParameters.getParameter()) {
          if (Utilities.existsInList(p.getName(), "force-system-version") && p.hasValueCanonicalType() && p.getValue().primitiveValue().startsWith(url+"|")) {
            url = p.getValue().primitiveValue();
          }
        }
      }
    }
    if (isUnknownHost(url)) {
      // the registry has said it knows of no code system on this host
      ServerOptionList ret = new ServerOptionList(url);
      ret.language = language;
      return ret;
    }
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode(url));
    if (usage != null) {
      request = request + "&usage="+usage;
    } 
    if (language != null) {
      request = request + "&language="+Utilities.URLEncode(language);
    }
    try {
      ServerOptionList ret = new ServerOptionList(url);
      ret.language = language;
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
          ret.authoritative.add(item.asString("url"));
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        ret.candidates.add(item.asString("url"));
      }
      if (ret.authoritative.isEmpty() && ret.candidates.isEmpty()) {
        seeUnknownHost(url, json);
      }
      return ret;
    } catch (Exception e) {
      String msg = "Error resolving system "+url+": "+e.getMessage();
      if (!hasMessage(msg)) {
        internalLog.add(new InternalLogEvent(msg, url, request));
      }
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
    }
    ServerOptionList ret = new ServerOptionList(url, getMasterClient().getAddress());
    ret.fallback = true;
    return ret;
  }

  /**
   * true if the ecosystem server was switched off for this run because it stopped responding
   */
  private boolean ecosystemFailed() {
    return !useEcosystem && ecosystemfailCount > 3;
  }

  /**
   * true if a findValueSetOnServer / findCodeSystemOnServer / chooseServer(url) call for this canonical
   * failed in this run rather than got an answer, so a null result means 'unknown', not 'not found',
   * and shouldn't be remembered across runs
   */
  public boolean lookupFailed(String canonical) {
    return failedLookups.contains(canonical);
  }

  /**
   * Whether a candidate server has the content of a code system (canonical may have a version).
   * What its TerminologyCapabilities says comes first: if it lists the code system, that's enough,
   * whatever content it reports (listing it says the server supports it). Otherwise its CodeSystem
   * resources are searched for, and one with complete or fragment content is needed.
   *
   * Only candidates are checked (see actuallySupportsAll): a server that provides services for a
   * code system it says it has no content for (because it holds the concepts in its own tables)
   * has to be registered as authoritative for it
   */
  private boolean checkCSAvailable(String server, String canonical) {
    if (isTxFhirOrg(server)) {
      return true;
    }
    String key = server+"^"+canonical;
    if (serverSupportMap.containsKey(key)) {
      return serverSupportMap.get(key);
    }
    try {
      var client = findClientContext(server, null, false);
      if (client.supportsSystem(canonical)) {
        serverSupportMap.put(key, true);
        return true;
      }
      // (requests go through send(): if the server has lost this client's cache, a new one is started)
      Bundle bnd = client.send(again -> client.getClient().search("CodeSystem",
        canonical.contains("|")
          ? "?url=" + Utilities.escapeUrl(canonical.substring(0, canonical.indexOf("|")))+"&version="+Utilities.escapeUrl(canonical.substring(canonical.indexOf("|")+1))
          : "?url=" + Utilities.escapeUrl(canonical)));
      if (bnd.getEntry().size() > 0) {
        boolean ok = anyUsableCodeSystem(bnd);
        serverSupportMap.put(key, ok);
        return ok;
      }
      if (canonical.contains("|")) {
        bnd = client.send(again -> client.getClient().search("CodeSystem",
          "?url=" + Utilities.escapeUrl(canonical.substring(0, canonical.indexOf("|")))));
        if (bnd.getEntry().size() > 0) {
          boolean ok = anyUsableCodeSystem(bnd);
          serverSupportMap.put(key, ok);
          return ok;
        }
      }
    } catch (Exception e) {
      // nothing
    }
    serverSupportMap.put(key, false);
    return false;
  }

  /**
   * A server supports a code system if any version it hosts has usable content.
   * Servers commonly host multiple versions of the same code system (e.g. ANZSCO
   * on the AU servers) - this used to require exactly one search match, which
   * wrongly disqualified any server holding more than one version.
   */
  private boolean anyUsableCodeSystem(Bundle bnd) {
    for (Bundle.BundleEntryComponent be : bnd.getEntry()) {
      if (be.hasResource() && be.getResource() instanceof CodeSystem) {
        CodeSystem cs = (CodeSystem) be.getResource();
        if (cs.getContent() == Enumerations.CodeSystemContentMode.COMPLETE || cs.getContent() == Enumerations.CodeSystemContentMode.FRAGMENT) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean hasMessage(String msg) {
    for (InternalLogEvent log : internalLog) {
      if (msg.equals(log.message)) {
        return true;
      }
    }
    return false;
  }

  public List<TerminologyClientContext> serverList() {
    return serverList;
  }

  /**
   * Release this manager's hold on every server context, e.g. on worker context
   * unload. A context shared with another manager (see copy()) keeps working for
   * that manager; a context nobody else holds releases its owned server cache
   * (best-effort). Idempotent, and it must be: releasing twice would make a shared
   * context think it had lost a holder it never had. Once this manager has shut
   * down, its contexts must not be used for further requests.
   */
  public void shutdown() {
    if (isShutdown) {
      return;
    }
    isShutdown = true;
    for (TerminologyClientContext server : serverList) {
      server.shutdown();
    }
  }
  
  public boolean hasClient() {
    return !serverList.isEmpty();
  }

  public int getRetryCount() {
    return hasClient() ? getMasterClient().getRetryCount() : 0;
  }

  public void setRetryCount(int value) {
    if (hasClient()) {
      getMasterClient().setRetryCount(value);
    }
  }

  public void setUserAgent(String value) {
    if (hasClient()) {
      // what the tool is, and this library's version, as the factory makes them
      getMasterClient().setUserAgent(VersionUtil.toolingUserAgent(value));
    }
  }

  public void setLogger(ToolingClientLogger txLog) {
    if (hasClient()) {
      getMasterClient().setLogger(txLog);
    }
  }

  /**
   * @deprecated use {@link #setMasterClient(ITerminologyClient5, String)}: the ecosystem
   * registry is no longer located relative to the terminology server. true means the
   * default ecosystem if the server is the default one, and none otherwise
   * (FhirSettings.getDefaultTxEcosystemFor()); false means no ecosystem
   */
  @Deprecated
  public TerminologyClientContext setMasterClient(ITerminologyClient5 client, boolean useEcosystem) throws IOException {
    return setMasterClient(client, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(client.getAddress()) : null);
  }

  /**
   * Set the terminology server this manager talks to, and the ecosystem coordination
   * server (tx-reg) it consults for routing. The two are independent: the ecosystem
   * is typically https://ecosystem.hl7.org/tx-reg (FhirSettings.getTxEcosystem())
   * whichever terminology server is in use, and null means that no ecosystem is
   * consulted - all requests go to the master server. When an ecosystem is in use
   * with a server other than tx.fhir.org, that server stands in for tx.fhir.org in
   * the ecosystem's answers (see findServerForSystem)
   */
  public TerminologyClientContext setMasterClient(ITerminologyClient5 client, String ecosystemUrl) throws IOException {
    this.monitorServiceURL = ecosystemUrl;
    this.useEcosystem = ecosystemUrl != null;
    this.ecosystemfailCount = 0;
    failedLookups.clear();
    TerminologyClientContext terminologyClientContext = new TerminologyClientContext(client, cache, true, logger);
    // Note: the cleared contexts are deliberately NOT released here. Releasing one
    // that turned out to be the last holder would end its cache - and if it shared
    // this client, the context just constructed above has already adopted that very
    // cache-id from the client's header, so we would be closing the cache we are
    // about to use. Leaving the hold means an abandoned cache lives until the
    // server's idle timeout instead, which is the harmless direction to be wrong in.
    serverList.clear();
    serverList.add(terminologyClientContext);
    serverMap.put(client.getAddress(), terminologyClientContext);
    checkRegistryMatches();
    return terminologyClientContext;
  }
  
  public TerminologyClientContext getMaster() {
    return serverList.isEmpty() ? null : serverList.get(0);
  }

  public ITerminologyClient5 getMasterClient() {
    return serverList.isEmpty() ? null : serverList.get(0).getClient();
  }

  public Map<String, TerminologyClientContext> serverMap() {
    Map<String, TerminologyClientContext> map = new HashMap<>();
    for (TerminologyClientContext t : serverList) {
      map.put(t.getClient().getAddress(), t);
    }
    return map;
  }


  public void setFactory(ITerminologyClientFactory5 factory) {
    this.factory = factory;    
  }

  public void setCache(TerminologyCache cache) {
    this.cache = cache;
    this.cacheFile = null;

    if (cache != null && cache.getFolder() != null) {
      try {
        cacheFile = ManagedFileAccess.file(Utilities.path(cache.getFolder(), "system-map.json"));
        if (cacheFile.exists()) {
          JsonObject json = JsonParser.parseObject(cacheFile);
          cacheRegistryURL = json.asString("registry");
          for (JsonObject pair : json.getJsonObjects("systems")) {
            String url = pair.asString("url");
            if (url != null) {
              if (pair.has("server")) {
                resMap.put(pair.asString("system"), new ServerOptionList(url, pair.asString("server")));
              } else {
                ServerOptionList sol = new ServerOptionList(url, pair.getStrings("authoritative"), pair.getStrings("candidates"));
                if (sol.authoritative.isEmpty() && sol.candidates.isEmpty()) {
                  continue; // don't reload a persisted empty resolution (written by older versions) - re-ask the registry
                }
                sol.language = pair.asString("language");
                resMap.put(pair.asString("system"), sol);
              }
            }
          }
        }
      } catch (Exception e) {
        e.printStackTrace();
      }
    }
    if (hasClient()) {
      checkRegistryMatches();
    }
  }

  /**
   * Resolutions are only meaningful for the registry that made them, so the
   * registry is recorded in system-map.json and the persisted resolutions are
   * discarded if this manager is talking to a different one (or none). setCache
   * and setMasterClient can happen in either order, so both call this.
   */
  private void checkRegistryMatches() {
    if (!Objects.equals(cacheRegistryURL, monitorServiceURL)) {
      resMap.clear();
      cacheRegistryURL = monitorServiceURL;
    }
  }

  private void save() {
    if (cacheFile != null && cache.getFolder() != null) {
      JsonObject json = new JsonObject();
      if (monitorServiceURL != null) {
        json.add("registry", monitorServiceURL);
      }
      for (String s : Utilities.sorted(resMap.keySet())) {
        ServerOptionList sol = resMap.get(s);
        if (sol.fallback || (sol.authoritative.isEmpty() && sol.candidates.isEmpty())) {
          continue; // a fallback or empty resolution isn't worth remembering across runs - it may have been transient (registry outage etc), so re-ask next time
        }
        JsonObject si = new JsonObject();
        json.forceArray("systems").add(si);
        si.add("system", s);
        si.add("url", sol.url);
        if (sol.language != null) {
          si.add("language", sol.language);
        }
        si.add("authoritative", sol.authoritative);
        si.add("candidates", sol.candidates);
      }
      try {
        JsonParser.compose(json, cacheFile, true);
      } catch (IOException e) {
      }
    }
  }

  public List<TerminologyClientContext> getServerList() {
    return serverList;
  }

  public Map<String, TerminologyClientContext> getServerMap() {
    return serverMap;
  }

  /**
   * The ecosystem coordination server (tx-reg) in use, or null if there is none
   */
  public String getMonitorServiceURL() {
    return monitorServiceURL;
  }

  public Parameters getExpansionParameters() {
    return expParameters;
  }

  public void setExpansionParameters(Parameters expParameters) {
    this.expParameters = expParameters;
    implicitValueSets = new ImplicitValueSets(expParameters);
  }

  public String getUsage() {
    return usage;
  }

  public void setUsage(String usage) {
    this.usage = usage;
  }

  public SourcedValueSet findValueSetOnServer(String canonical) {
    if (IGNORE_TX_REGISTRY || getMasterClient() == null) {
      return null;
    }
    String request = null;
    boolean isImplicit = false;
    String iVersion = null;
    if (implicitValueSets.isImplicitSCTValueSet(canonical)) {
      isImplicit = true;
      iVersion = canonical.substring(0, canonical.indexOf("?fhir_vs"));
      if ("http://snomed.info/sct".equals(iVersion) && canonical.contains("|")) {
        iVersion = canonical.substring(canonical.indexOf("|")+1);
      } 
      iVersion = ValueSetUtilities.versionFromExpansionParams(expParameters, "http://snomed.info/sct", iVersion); 
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode("http://snomed.info/sct"+(iVersion == null ? "": "|"+iVersion)));
    } else if (implicitValueSets.isImplicitLoincValueSet(canonical)) {
      isImplicit = true;
      iVersion = null;
      if (canonical.contains("|")) {
        iVersion = canonical.substring(canonical.indexOf("|")+1);
      } 
      iVersion = ValueSetUtilities.versionFromExpansionParams(expParameters, "http://loinc.org", iVersion); 
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode("http://loinc.org"+(iVersion == null ? "": "|"+iVersion)));
    } else {
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&valueSet="+Utilities.URLEncode(canonical));
    }
    String server = null;
    try {
      if (!useEcosystem) {
        server = getMasterClient().getAddress();
        if (ecosystemFailed()) {
          failedLookups.add(canonical);
        }
      } else {
        try {
          if (usage != null) {
            request = request + "&usage="+usage;
          }
          JsonObject json = fetchRegistryJson(request);
          // the count is of consecutive failures: a response from the ecosystem server resets it
          ecosystemfailCount = 0;
          for (JsonObject item : json.getJsonObjects("authoritative")) {
            if (server == null) {
              server = item.asString("url");
            }
          }
          for (JsonObject item : json.getJsonObjects("candidates")) {
            if (server == null) {
              server = item.asString("url");
            }
          }
          if (server == null) {
            server = getMasterClient().getAddress();
          }
          if (server.contains("://tx.fhir.org")) {
            try {
              server = server.replace("tx.fhir.org", host());
            } catch (MalformedURLException e) {
            }
          }
        } catch (Exception e) {
          // the ecosystem cal failed, so we're just going to fall back to 
          String msg = "Error resolving valueSet "+canonical+": "+e.getMessage();
          if (!hasMessage(msg)) {
            internalLog.add(new InternalLogEvent(msg, canonical, request));
          }
          logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
          ecosystemfailCount++;
          if (ecosystemfailCount > 3) {
            // the ecosystem server is independent of the terminology server, so it can be
            // down (or blocked) while the terminology server is fine: stop asking, and send
            // everything to the master server for the rest of this run
            useEcosystem = false;
            logger.logMessage("The terminology ecosystem server at "+monitorServiceURL+" is not responding; all terminology requests will go to "+getMasterClient().getAddress()+" from now on");
          }
          // whatever the master server says, the registry wasn't asked, so don't let it be persisted
          failedLookups.add(canonical);
          server = getMasterClient().getAddress();
        }
      }
      TerminologyClientContext client = serverMap.get(server);
      if (client == null) {
        try {
          client = new TerminologyClientContext(factory.makeClientR5("id"+(serverList.size()+1), ManagedWebAccess.makeSecureRef(server), getMasterClient().getUserAgent(), getMasterClient().getLogger()), cache, false, logger);
        } catch (URISyntaxException | IOException e) {
          throw new TerminologyServiceException(e);
        }

        serverList.add(client);
        serverMap.put(server, client);
      }
      client.seeUse(canonical, TerminologyClientContextUseType.readVS);
      final TerminologyClientContext tcc = client;
      String criteria = searchCriteria(canonical);
      request = Utilities.pathURL(client.getAddress(), "ValueSet"+ criteria);
      Bundle bnd = tcc.send(again -> tcc.getClient().search("ValueSet", criteria));
      // only a value set with the url asked for is an answer: a server may return others too
      // (one that left matches the url found ...1267.39 for ...1267.3), and the url decides the
      // order they are sorted in below, so the wrong one can win
      String vsUrl = CanonicalPair.of(canonical).getUrl();
      List<ValueSet> vslist = new ArrayList<>();
      for (BundleEntryComponent be : bnd.getEntry()) {
        if (be.hasResource() && be.getResource() instanceof ValueSet && vsUrl.equals(((ValueSet) be.getResource()).getUrl())) {
          vslist.add((ValueSet) be.getResource());
        }
      }
      String rid = null;
      if (vslist.isEmpty()) {
        if (isImplicit) {
          // couldn't find it, but can we expand on it? 
          Parameters p= new Parameters();
          p.addParameter("url", new UriType(canonical));
          p.addParameter("count", 0);
          p.addParameters(expParameters);
          try {
            ValueSet vs = tcc.send(again -> tcc.getClient().expandValueset(null, p));
            if (vs != null) {
              return new SourcedValueSet(server, implicitValueSets.generateImplicitValueSet(canonical, iVersion));
            }
          } catch (Exception e) {
            failedLookups.add(canonical);
            return null;
          }
        } else {
          return null;
        }
      } else {
        Collections.sort(vslist, new ValueSetUtilities.ValueSetSorter());
        rid = vslist.get(vslist.size()-1).getIdBase();
      }
      if (rid == null) {
        return null;
      }
      final String vsid = rid;
      ValueSet vs = (ValueSet) tcc.send(again -> tcc.getClient().read("ValueSet", vsid));
      return new SourcedValueSet(server, vs);
    } catch (Exception e) {
      String msg = "Error resolving valueSet "+canonical+": "+e.getMessage();
      if (!hasMessage(msg)) {
        internalLog.add(new InternalLogEvent(msg, canonical, request));
      }
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      failedLookups.add(canonical);
      return null;
    }
  }
  public SourcedCodeSystem findCodeSystemOnServer(String canonical) {
    if (IGNORE_TX_REGISTRY || getMasterClient() == null || !useEcosystem) {
      if (ecosystemFailed()) {
        failedLookups.add(canonical);
      }
      return null;
    }
    if (isUnknownHost(canonical)) {
      return null; // the registry has said it knows of no code system on this host
    }
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode(canonical));
    if (usage != null) {
      request = request + "&usage="+usage;
    }
    String server = null;
    try {
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
        if (server == null) {
          server = item.asString("url");
        }
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        if (server == null) {
          server = item.asString("url");
        }
      }
      if (server == null) {
        seeUnknownHost(canonical, json);
        return null;
      }
      if (server.contains("://tx.fhir.org")) {
        try {
          server = server.replace("tx.fhir.org", host());
        } catch (MalformedURLException e) {
        }
      }
      TerminologyClientContext client = serverMap.get(server);
      if (client == null) {
        try {
          client = new TerminologyClientContext(factory.makeClientR5("id"+(serverList.size()+1), ManagedWebAccess.makeSecureRef(server), getMasterClient().getUserAgent(), getMasterClient().getLogger()), cache, false, logger);
        } catch (URISyntaxException | IOException e) {
          throw new TerminologyServiceException("Error accessing "+server+" for "+canonical+": "+e.getMessage(), e);
        }
        serverList.add(client);
        serverMap.put(server, client);
      }
      client.seeUse(canonical, TerminologyClientContextUseType.readCS);
      final TerminologyClientContext tcc = client;
      String criteria = searchCriteria(canonical);
      request = Utilities.pathURL(client.getAddress(), "CodeSystem"+ criteria);
      Bundle bnd = tcc.send(again -> tcc.getClient().search("CodeSystem", criteria));
      String rid = null;
      if (bnd.getEntry().size() == 0) {
        return null;
      } else if (bnd.getEntry().size() > 1) {
        List<CodeSystem> cslist = new ArrayList<>();
        for (BundleEntryComponent be : bnd.getEntry()) {
          if (be.hasResource() && be.getResource() instanceof CodeSystem) {
            CodeSystem cs = (CodeSystem) be.getResource();
            if (canonical.equals(cs.getUrl())) {
              cslist.add(cs);
            }
          }
        }
        if (cslist.isEmpty()) {
          return null;
        }
        Collections.sort(cslist, new CodeSystemUtilities.CodeSystemSorter());
        rid = cslist.get(cslist.size()-1).getIdBase();
      } else {
        if (bnd.getEntryFirstRep().hasResource() && bnd.getEntryFirstRep().getResource() instanceof CodeSystem) {
          rid = bnd.getEntryFirstRep().getResource().getIdBase();
        }
      }
      if (rid == null) {
        return null;
      }
      final String csid = rid;
      CodeSystem vs = (CodeSystem) tcc.send(again -> tcc.getClient().read("CodeSystem", csid));
      return new SourcedCodeSystem(server, vs);
    } catch (Exception e) {
      String msg = "Error resolving CodeSystem "+canonical+": "+e.getMessage();
      if (!hasMessage(msg)) {
        internalLog.add(new InternalLogEvent(msg, canonical, request));
      }
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      failedLookups.add(canonical);
      return null;
    }
  }

  /**
   * Whether the ecosystem registry knows of a server for this canonical (a code system or a supplement,
   * with or without a version). false if the ecosystem isn't in use, or the registry couldn't be asked
   * (then nothing is known about it)
   */
  public boolean isKnownToEcosystem(String url) {
    if (serverList.isEmpty() || !useEcosystem || IGNORE_TX_REGISTRY || Utilities.noString(url)) {
      return false;
    }
    try {
      ServerOptionList ol = findServerForSystem(url, null);
      return !ol.fallback && !isUnresolved(ol);
    } catch (TerminologyServiceException e) {
      return false;
    }
  }

  public boolean supportsSystem(String system) throws IOException {
    for (TerminologyClientContext client : serverList) {
      if (client.supportsSystem(system)) {
        return true;
      }
    }
    return false;
  }

  public List<InternalLogEvent> getInternalLog() {
    return internalLog;
  }

  public ILoggingService getLogger() {
    return logger;
  }

  public void setLogger(ILoggingService logger) {
    this.logger = logger;
  }

  
}
