package org.hl7.fhir.standalone.context;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.fhir.ucum.UcumService;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetComposeComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.fml.StructureMap.StructureMapModelModeVS;
import org.hl7.fhir.model.fml.StructureMap.StructureMapStructureComponent;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.*;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.SnapshotGenerator;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.*;
import org.hl7.fhir.services.profilemodel.PEBuilder;
import org.hl7.fhir.services.profilemodel.PEBuilder.PEElementPropertiesPolicy;
import org.hl7.fhir.services.renderers.OperationOutcomeRenderer;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.services.utilities.CoreVersionPinner;
import org.hl7.fhir.services.utilities.PackageHackerRN;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientManager;
import org.hl7.fhir.standalone.terminology.client.TerminologyServerAccess;
import org.hl7.fhir.standalone.terminology.client.TxRequestBuilder;
import org.hl7.fhir.standalone.terminology.client.TxResultInterpreter;
import org.hl7.fhir.standalone.terminology.expansion.ValueSetExpander;
import org.hl7.fhir.standalone.terminology.subsumption.SubsumptionException;
import org.hl7.fhir.standalone.terminology.subsumption.SubsumptionOutcome;
import org.hl7.fhir.standalone.terminology.subsumption.TerminologySubsumptionTester;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext;
import org.hl7.fhir.standalone.terminology.utilities.TxDefinitionsHasher;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.standalone.terminology.validation.VSCheckerException;
import org.hl7.fhir.standalone.terminology.validation.ValueSetValidator;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.i18n.I18nBase;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistry;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistryLoader;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import java.util.*;
import javax.annotation.Nonnull;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
    
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
 */

/**
 * Base implementation of IWorkerContext.
 *
 * Thread safe once it is sealed (see seal()): from then on everything it hands out is frozen, and its own state is
 * guarded ({@code lock}, and the locks of the managers), so that it can be used from more than one thread at once. A
 * context that isn't sealed is for a single thread: it can be changed, and it derives state from what it loads on first
 * use. This is new, and still being bedded down: see "Thread Safety" in this module's readme.md.
 *
 * New code here has to keep it that way: what a sealed context hands out is frozen, shared state is guarded, and
 * nothing slow (loading a resource, asking a server, generating a snapshot) is done while holding the lock.
 */
@Slf4j

public abstract class BaseWorkerContext extends I18nBase implements IWorkerContext, IWorkerContextManager {
  private static volatile boolean allowedToIterateTerminologyResources;
  // changed only while holding lock; volatile, so that getDefinitionsVersion() sees the current value without
  // taking the lock
  private volatile long definitionsVersion = 0;
  // The analyses are in a concurrent map, and not guarded by the context's lock, which is held while a resource is
  // loaded: getting an analysis is done all the time, from every thread (once per element parsed, for one), and it
  // mustn't wait for anything. A change to the definitions increases the version and then clears the map; a store
  // that checks the version checks it before and after it stores, and takes what it stored back out if the version
  // changed in between. So a store can't leave something from before a change: either it saw the change, or the
  // change's clear came after it
  private final Map<String, Object> analyses = new java.util.concurrent.ConcurrentHashMap<>();

  @Getter
  protected final IModelContext modelContext;
  /** What a terminology server's answer means: see txResults() */
  private volatile TxResultInterpreter txResults;
  /** What goes in a request to a terminology server: see txRequests() */
  private volatile TxRequestBuilder txRequests;
  /** The requests this context sends to terminology servers: see serverAccess() */
  private volatile TerminologyServerAccess serverAccess;

  public interface IByteProvider {
    byte[] bytes() throws IOException;
  }

  public class BytesProvider implements IByteProvider {

    private byte[] bytes; // handed out as is, not copied: whoever gets it must only read it

    protected BytesProvider(byte[] bytes) {
      super();
      this.bytes = bytes;
    }

    @Override
    public byte[] bytes() throws IOException {
      return bytes;
    }

  }

  public class BytesFromPackageProvider implements IByteProvider {

    private NpmPackage pi;
    private String name;

    public BytesFromPackageProvider(NpmPackage pi, String name) {
      this.pi = pi;
      this.name = name;
    }

    @Override
    public byte[] bytes() throws IOException {
      return FileUtilities.streamToBytes(pi.load("other", name));
    }

  }

  public class BytesFromFileProvider implements IByteProvider {

    private String name;

    public BytesFromFileProvider(String name) {
      this.name = name;
    }

    @Override
    public byte[] bytes() throws IOException {
      return FileUtilities.streamToBytes(ManagedFileAccess.inStream(name));
    }

  }

  private static final boolean QA_CHECK_REFERENCE_SOURCE = false; // see comments below

  public static class ResourceProxy {
    private Resource resource;
    private CanonicalResourceProxy proxy;

    public ResourceProxy(Resource resource) {
      super();
      this.resource = resource;
    }

    public ResourceProxy(CanonicalResourceProxy proxy) {
      super();
      this.proxy = proxy;
    }

    private PackageInformation packageInfo; // the package it was registered as coming from: for sealing a proxy that no manager holds

    public Resource getResource() {
      return resource != null ? resource : proxy.getResource();
    }

    public CanonicalResourceProxy getProxy() {
      return proxy;
    }

    public String getUrl() {
      if (resource == null) {
        return proxy.getUrl();
      } else if (resource instanceof CanonicalResource) {
        return ((CanonicalResource) resource).getUrl();
      } else {
        return null;
      }
    }

    private boolean hasTypeAndId(String type, String id) {
      if (resource == null) {
        return type.equals(proxy.getType()) && id.equals(proxy.getId());
      } else {
        return type.equals(resource.fhirType()) && id.equals(resource.getId());
      }
    }

  }

  public class MetadataResourceVersionComparator<T extends CanonicalResource> implements Comparator<T> {

    final private List<T> list;

    public MetadataResourceVersionComparator(List<T> list) {
      this.list = list;
    }

    @Override
    public int compare(T arg1, T arg2) {
      String v1 = arg1.getVersion();
      String v2 = arg2.getVersion();
      if (v1 == null && v2 == null) {
        return Integer.compare(list.indexOf(arg1), list.indexOf(arg2)); // retain original order
      } else if (v1 == null) {
        return -1;
      } else if (v2 == null) {
        return 1;
      } else {
        String mm1 = VersionUtilities.getMajMin(v1);
        String mm2 = VersionUtilities.getMajMin(v2);
        if (mm1 == null || mm2 == null) {
          return v1.compareTo(v2);
        } else {
          return mm1.compareTo(mm2);
        }
      }
    }
  }

  // Guards what has been registered: the two maps that follow, and the managers taken together (each manager is thread
  // safe in its own right). Registering something, or a set of things, takes the write lock, so that it happens in one
  // step: a thread that finds a profile from a package can find everything else in the package. Looking something up
  // takes the read lock, and only to find the entry. Nothing is loaded while holding it: loading reads and parses a
  // file, and no one else should wait for that (see CanonicalResourceManager.lookup()). Neither is a server asked, nor a
  // snapshot generated, except in a context that isn't sealed, which has the one thread. A thread that holds the read
  // lock must not do anything that takes the write lock: it would wait for itself
  private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
  // held by a thread that is making a copy of this context: copying generates the snapshots the types still need, and
  // two copies being made at once would do that to the same definitions
  private final Object copyLock = new Object();
  // see seal(). Set holding the lock, and never unset
  private volatile boolean sealed;
  // In a context that is being used to get a set of things ready for a sealed context (see addAsSet()): everything
  // that is added to it, in order, so that it can be added to the sealed context once it's ready. Otherwise null
  private List<SetMember> setMembers;
  protected String version; // although the internal resources are all R5, the version of FHIR they describe may not be 

  // the type/id of every resource that has been added and not dropped. Only so that a resource from an examples package
  // doesn't shadow a real one with the same type and id (see indexResource()): it's not a way to find a resource
  private Set<String> allResourceTypeIds = new HashSet<>();
  // every resource that has a url, of any type, by url (see indexResource())
  private Map<String, List<ResourceProxy>> allResourcesByUrl = new HashMap<String, List<ResourceProxy>>();

  // all maps are to the full URI
  private CanonicalResourceManager<CodeSystem> codeSystems = new CanonicalResourceManager<CodeSystem>(false);
  private final Map<String, SystemSupportInformation> supportedCodeSystems = new java.util.concurrent.ConcurrentHashMap<>(); // not guarded by the lock
  // (the code systems that the terminology server doesn't support are remembered by the terminologyClientManager, for
  // a while: see isUnsupportedCodeSystem)
  private CanonicalResourceManager<ValueSet> valueSets = new CanonicalResourceManager<ValueSet>(false);
  private CanonicalResourceManager<ConceptMap> maps = new CanonicalResourceManager<ConceptMap>(false);
  protected CanonicalResourceManager<StructureMap> transforms = new CanonicalResourceManager<StructureMap>(false);
  private CanonicalResourceManager<StructureDefinition> structures = new CanonicalResourceManager<StructureDefinition>(false);
  // thread safe in its own right, and read without the lock (see TypeManager). Volatile because a copy replaces it
  private volatile TypeManager typeManager = new TypeManager(structures, () -> version);
  private final CanonicalResourceManager<Measure> measures = new CanonicalResourceManager<Measure>(false);
  private final CanonicalResourceManager<Library> libraries = new CanonicalResourceManager<Library>(false);
  private CanonicalResourceManager<ImplementationGuide> guides = new CanonicalResourceManager<ImplementationGuide>(false);
  private final CanonicalResourceManager<CapabilityStatement> capstmts = new CanonicalResourceManager<CapabilityStatement>(false);
  private final CanonicalResourceManager<SearchParameter> searchParameters = new CanonicalResourceManager<SearchParameter>(false);
  private final CanonicalResourceManager<Questionnaire> questionnaires = new CanonicalResourceManager<Questionnaire>(false);
  private final CanonicalResourceManager<OperationDefinition> operations = new CanonicalResourceManager<OperationDefinition>(false);
  private final CanonicalResourceManager<PlanDefinition> plans = new CanonicalResourceManager<PlanDefinition>(false);
  private final CanonicalResourceManager<ActorDefinition> actors = new CanonicalResourceManager<ActorDefinition>(false);
  private final CanonicalResourceManager<CompartmentDefinition> compartments = new CanonicalResourceManager<CompartmentDefinition>(false);
  private final CanonicalResourceManager<Requirements> requirements = new CanonicalResourceManager<Requirements>(false);
  private final CanonicalResourceManager<NamingSystem> systems = new CanonicalResourceManager<NamingSystem>(false);

  private static LanguageSubtagRegistry languageRegistry; // guarded by the class: see sharedLanguageRegistry()
  private final LanguageSubtagRegistry registry;

  private UcumService ucumService;
  // the binaries of the packages that are loaded, and what else has been added, by name. Guarded by itself: see
  // addBinary(), and the get/has methods
  private final Map<String, IByteProvider> binaries = new HashMap<String, IByteProvider>();
  // what the context knows about OIDs. It has its own lock (see OIDServices)
  protected final OIDServices oidServices = new OIDServices();

  protected String name;
  @Getter
  private boolean allowLoadingDuplicates;

  public void setAllowLoadingDuplicates(boolean allowLoadingDuplicates) {
    checkNotSealed("allowLoadingDuplicates");
    this.allowLoadingDuplicates = allowLoadingDuplicates;
  }

  // the code systems the content uses. Written by every validation and expansion, on any thread: synchronized
  // (not concurrent, which refuses null, and a value set include can have no system)
  private final Set<String> codeSystemsUsed = Collections.synchronizedSet(new HashSet<>());
  protected ToolingClientLogger txLog;
  protected boolean canRunWithoutTerminology;
  protected volatile boolean noTerminologyServer;
  private int expandCodesLimit = 1000;
  protected ILoggingService logger = new org.hl7.fhir.utilities.logging.Slf4JLoggingService(log);

  // NB: not a field initialiser - modelContext is assigned in the constructor body, which runs
  // after field initialisers, so initialising here would pass null as the model context
  @Getter
  protected final TerminologyClientManager terminologyClientManager;
  protected AtomicReference<Parameters> expansionParameters = new AtomicReference<>(null);
  // read without the context's lock (see populatePVList), and never handed out
  private final Map<String, PackageInformation> packages = new java.util.concurrent.ConcurrentHashMap<>();

  @Getter
  protected TerminologyCache txCache;
  private volatile TxDefinitionsHasher definitionsHasher; // made when the context is sealed, or on first use before that
  protected TimeTracker clock;
  protected String revision; // of the definitions, if what was loaded said (version.info)
  protected String date; // of the definitions, if what was loaded said (version.info)
  protected boolean progress;
  protected boolean canNoTS;
  protected volatile XVerExtensionManager xverManager; // made when the context is sealed, or on first use before that
  private boolean tlogging = true;
  private IWorkerContextManager.ICanonicalResourceLocator locator;
  protected String userAgent;
  // what fills out the snapshots of the definitions in this context. Copies of the context share it (see SnapshotGenerator)
  private volatile ISnapshotGenerator snapshotGenerator = new SnapshotGenerator();

  protected BaseWorkerContext(IModelContext modelContext) throws FileNotFoundException, IOException, FHIRException {
    this.modelContext = modelContext;
    this.terminologyClientManager = new TerminologyClientManager(modelContext, new TerminologyClientR6.TerminologyClientR6Factory(), logger);
    setValidationMessageLanguage(getLocale());
    clock = new TimeTracker();
    registry = sharedLanguageRegistry();
    txCache = new TerminologyCache(new Object(), null, this); // memory only until initTxCache() is called - see TerminologyCache
  }

  protected BaseWorkerContext(IModelContext modelContext, Locale locale) throws FileNotFoundException, IOException, FHIRException {
    this.modelContext = modelContext;
    this.terminologyClientManager = new TerminologyClientManager(modelContext, new TerminologyClientR6.TerminologyClientR6Factory(), logger);
    this.setLocale(locale);
    clock = new TimeTracker();
    registry = sharedLanguageRegistry();
    txCache = new TerminologyCache(new Object(), null, this); // memory only until initTxCache() is called - see TerminologyCache
  }

  protected BaseWorkerContext(IModelContext modelContext, CanonicalResourceManager<CodeSystem> codeSystems, CanonicalResourceManager<ValueSet> valueSets, CanonicalResourceManager<ConceptMap> maps, CanonicalResourceManager<StructureDefinition> profiles,
                              CanonicalResourceManager<ImplementationGuide> guides) throws FileNotFoundException, IOException, FHIRException {
    this(modelContext);
    this.codeSystems = codeSystems;
    this.valueSets = valueSets;
    this.maps = maps;
    this.structures = profiles;
    this.typeManager = new TypeManager(structures, () -> version);
    this.guides = guides;
    clock = new TimeTracker();
  }

  /**
   * The registry is the same for every context, and reading it took about a third of the time it takes to copy one. So
   * it's read once, and shared: nothing changes it after that. If it can't be read, the next context tries again
   */
  private static synchronized LanguageSubtagRegistry sharedLanguageRegistry() throws IOException {
    if (languageRegistry == null) {
      LanguageSubtagRegistry res = new LanguageSubtagRegistry();
      new LanguageSubtagRegistryLoader(res).loadFromDefaultResource();
      languageRegistry = res;
    }
    return languageRegistry;
  }

  protected void copy(BaseWorkerContext other) {
    synchronized (other.copyLock) {
     other.lock.readLock().lock();
     try {
      // the resources copied below were created under the other context, and can only be used under
      // this one because a copy shares the source's model context (see the constructors) rather than
      // building its own - otherwise a context copied from one with custom resources registered
      // (e.g. the shared test context) would be incompatible with every resource it just inherited
      // the maps are copied rather than shared, so that resources added to or dropped from one context don't
      // change the other's maps
      allResourceTypeIds.addAll(other.allResourceTypeIds);
      for (Map.Entry<String, List<ResourceProxy>> e : other.allResourcesByUrl.entrySet()) {
        allResourcesByUrl.put(e.getKey(), new ArrayList<>(e.getValue()));
      }
      codeSystems.copy(other.codeSystems);
      valueSets.copy(other.valueSets);
      maps.copy(other.maps);
      transforms.copy(other.transforms);
      structures.copy(other.structures); // the type manager hears of what's copied from the manager, and indexes it
      // the generator first: it's what the snapshots below are generated with (or not, if the source has none)
      snapshotGenerator = other.snapshotGenerator;
      // Snapshot generation is not thread safe, so before this copy of can be used by another thread, we create all the
      // necessary snapshots. This prevent asynchronous snapshot generation for the shared structure definitions.
      for (String typeName : typeManager.getTypeNames()) {
        if (typeName != null) {
          StructureDefinition structureDefinition = typeManager.fetchTypeDefinition(typeName);
          generateSnapshot(structureDefinition, "6");
        }
      }
      searchParameters.copy(other.searchParameters);
      plans.copy(other.plans);
      questionnaires.copy(other.questionnaires);
      operations.copy(other.operations);
      systems.copy(other.systems);
      guides.copy(other.guides);
      capstmts.copy(other.capstmts);
      measures.copy(other.measures);
      libraries.copy(other.libraries);
      actors.copy(other.actors);
      compartments.copy(other.compartments);
      requirements.copy(other.requirements);

      // being sealed isn't copied: see seal()

      allowLoadingDuplicates = other.allowLoadingDuplicates;
      name = other.name;
      txLog = other.txLog;
      canRunWithoutTerminology = other.canRunWithoutTerminology;
      noTerminologyServer = other.noTerminologyServer;
      // the copy shares the tx cache. They can load different definitions, since those are in the keys (see TxDefinitionsHasher)
      if (other.txCache != null)
        txCache = other.txCache; // no copy. for now?
      expandCodesLimit = other.expandCodesLimit;
      logger = other.logger;
      expansionParameters = other.expansionParameters != null ? new AtomicReference<>(freeze(copyWithUserData(other.expansionParameters.get()))) : null;
      version = other.version;
      supportedCodeSystems.putAll(other.supportedCodeSystems);
      codeSystemsUsed.addAll(other.getCodeSystemsUsed());
      ucumService = other.ucumService;
      addBinaries(other);
      oidServices.copyFrom(other.oidServices);
      tlogging = other.tlogging;
      locator = other.locator;
      userAgent = other.userAgent;
      terminologyClientManager.copy(other.terminologyClientManager);
      if (expansionParameters != null) {
        // servers are chosen by the same parameters that the requests are made with (as in setExpansionParameters())
        terminologyClientManager.setExpansionParameters(expansionParameters.get());
      }
      cachingAllowed = other.cachingAllowed;
      revision = other.revision;
      date = other.date;
      progress = other.progress;
      canNoTS = other.canNoTS;
      // not the other's cross-version extension manager: that one works on the other context. This gets its own
      // the package information is needed to resolve canonicals with the dependencies of the package of the
      // referencing resource (see populatePVList), without it the copy falls back to the latest version
      packages.putAll(other.packages);
     } finally {
      other.lock.readLock().unlock();
     }
    }
  }


  public void cacheResource(Resource r) throws FHIRException {
    cacheResourceFromPackage(r, null);
  }

  public void registerResourceFromPackage(CanonicalResourceProxy r, PackageInformation packageInfo) throws FHIRException {
    PackageHackerRN.fixRegisteredResource(r, packageInfo);
    registerFixedResourceFromPackage(r, packageInfo);
  }

  // the package hacker has seen it
  private void registerFixedResourceFromPackage(CanonicalResourceProxy r, PackageInformation packageInfo) throws FHIRException {
    // Not holding the lock: generating a snapshot can ask a terminology server, and no one else should wait on the lock
    // for that. The definition isn't registered yet, so no one else has it
    boolean readied = sealed && "StructureDefinition".equals(r.getType()) && readyBeforeFreezing((StructureDefinition) r.getResource());
    lock.writeLock().lock();
    try {
      if (setMembers != null) {
        setMembers.add(new SetMember(r, null, packageInfo));
      }
      definitionsChanged();
      if (packageInfo != null) {
        packages.put(packageInfo.getVID(), packageInfo);
      }

      String url = r.getUrl();
      // isTHO() is tested before hasResourceVersion() deliberately: hasResourceVersion() resolves the
      // resource, and resolving a proxy parses and version-converts it. For a THO package - where
      // duplicate urls across versions are expected and allowed - this was materialising an already
      // registered resource for every resource loaded, and then discarding the answer
      if (!allowLoadingDuplicates && (packageInfo == null || !packageInfo.isTHO()) && hasResourceVersion(r.getType(), url, r.getVersion())) {
        // special workaround for known problems with existing packages
        if (Utilities.existsInList(url, "http://hl7.org/fhir/SearchParameter/example")) {
          return;
        }
        CanonicalResource ex = fetchResourceWithException(r.getType(), url, VersionResolutionRules.defaultRule());
        throw new DefinitionException(formatMessage(I18nConstants.DUPLICATE_RESOURCE_, url, r.getVersion(), ex.getVersion(),
          ex.fhirType()));
      }
      boolean added = registerResource(r, packageInfo, readied);
      if (added) {
        registerInAllResourceIndex(r, packageInfo);
        oidServices.seeProxy(r, packageInfo == null ? null : packageInfo.getVID());
      }
    } finally {
      lock.writeLock().unlock();
    }
  }

  private void registerInAllResourceIndex(CanonicalResourceProxy r, PackageInformation packageInfo) {
    indexResource(r.getType(), r.getId(), new ResourceProxy(r), packageInfo);
  }

  /**
   * Adds the entry to allResourcesByUrl, if it has a url (a resource without one can't be looked up, so it isn't kept).
   * An entry from an examples package is not added if a resource with the same type and id has been added already,
   * whatever its url.
   *
   * allResourcesByUrl keeps the earlier entries for a url, because they are usually other versions of the resource that
   * are still loaded (the canonical resource managers keep other versions too, and fetchResourceVersions() lists them).
   * It also keeps an entry that a manager has let go of: a manager has one resource for a url and version from one
   * place, and the same url and version given again takes the earlier one's place there, whatever its id. It has
   * the most recently added entry first, so an earlier entry never hides a later one. dropResource() removes every
   * entry with the type and id, whatever its url.
   * This relies on an entry's url not changing after it's added: the urls that are changed (by PackageHacker) are
   * changed before the resource is registered
   *
   * @return false if the entry was not added
   */
  private boolean indexResource(String type, String id, ResourceProxy r, PackageInformation packageInfo) {
    if (id != null && !allResourceTypeIds.add(type + "/" + id) && packageInfo != null && packageInfo.isExamplesPackage()) {
      return false;
    }
    r.packageInfo = packageInfo;
    String url = r.getUrl();
    if (url != null) {
      allResourcesByUrl.computeIfAbsent(url, k -> new ArrayList<>()).add(0, r);
    }
    return true;
  }

  /**
   * Removes every entry with the type and id from allResourcesByUrl. They can be under several urls (the same id used
   * again with another url), and there's no index by id, so this looks through all of them: resources are dropped
   * rarely, and a few at a time
   */
  private void unindex(String type, String id) {
    if (!allResourceTypeIds.remove(type + "/" + id)) {
      return; // nothing with the type and id was ever added
    }
    Iterator<Map.Entry<String, List<ResourceProxy>>> it = allResourcesByUrl.entrySet().iterator();
    while (it.hasNext()) {
      List<ResourceProxy> list = it.next().getValue();
      list.removeIf(e -> e.hasTypeAndId(type, id));
      if (list.isEmpty()) {
        it.remove();
      }
    }
  }

  /**
   * @return the entries with the url (of any type), the most recently added first
   */
  private List<ResourceProxy> getResourcesForUrl(String url) {
    List<ResourceProxy> list = allResourcesByUrl.get(url);
    return list == null ? Collections.emptyList() : list;
  }

  // readied: readyBeforeFreezing() has been done for it already
  private boolean registerResource(CanonicalResourceProxy r, PackageInformation packageInfo, boolean readied) {
    switch (r.getType()) {
      case "StructureDefinition":
        if (!readied) {
          if ("1.4.0".equals(version)) {
            StructureDefinition sd = (StructureDefinition) r.getResource();
            fixOldSD(sd);
          }
          if (sealed) {
            // it can't be given a snapshot once it's registered, so it's loaded now, to give it one
            generateSnapshotBeforeFreezing((StructureDefinition) r.getResource());
          }
        }
        return structures.register(r, packageInfo); // the type manager hears of it from the manager
      case "ValueSet":
        return valueSets.register(r, packageInfo);
      case "CodeSystem":
        return codeSystems.register(r, packageInfo);
      case "ImplementationGuide":
        return guides.register(r, packageInfo);
      case "CapabilityStatement":
        return capstmts.register(r, packageInfo);
      case "Measure":
        return measures.register(r, packageInfo);
      case "Library":
        return libraries.register(r, packageInfo);
      case "SearchParameter":
        return searchParameters.register(r, packageInfo);
      case "PlanDefinition":
        return plans.register(r, packageInfo);
      case "OperationDefinition":
        return operations.register(r, packageInfo);
      case "Questionnaire":
        return questionnaires.register(r, packageInfo);
      case "ConceptMap":
        return maps.register(r, packageInfo);
      case "StructureMap":
        return transforms.register(r, packageInfo);
      case "NamingSystem":
        return systems.register(r, packageInfo);
      case "Requirements":
        return requirements.register(r, packageInfo);
      case "ActorDefinition":
        return actors.register(r, packageInfo);
      case "CompartmentDefinition":
        return compartments.register(r, packageInfo);
    }
    return false;
  }

  public void cacheResourceFromPackage(Resource r, PackageInformation packageInfo) throws FHIRException {
    // one built in code may have no model context. It would adopt one when it is first composed, but by then other
    // threads can be using it, and could see it part way through
    if (r.getModelContext() == null) {
      r.setModelContext(getModelContext());
    }
    // Not holding the lock: generating a snapshot can ask a terminology server, and no one else should wait on the lock
    // for that. The definition isn't registered yet, so no one else has it
    boolean readied = sealed && r instanceof StructureDefinition && readyBeforeFreezing((StructureDefinition) r);
    lock.writeLock().lock();
    try {
     try {
      if (setMembers != null) {
        setMembers.add(new SetMember(null, r, packageInfo));
      }
      definitionsChanged();
      if (packageInfo != null) {
        packages.put(packageInfo.getVID(), packageInfo);
      }

      if (!indexResource(r.fhirType(), r.getId(), new ResourceProxy(r), packageInfo)) {
        logger.logDebugMessage(ILoggingService.LogCategory.PROGRESS, "Ignore " + r.fhirType() + "/" + r.getId() + " from package " + packageInfo.toString());
      }

      oidServices.seeResource(r, packageInfo == null ? null : packageInfo.getVID());

      if (r instanceof CanonicalResource) {
        CanonicalResource m = (CanonicalResource) r;
        String url = m.getUrl();
        if (!allowLoadingDuplicates && isRegistered(m)) {
          // special workaround for known problems with existing packages
          if (Utilities.existsInList(url, "http://hl7.org/fhir/SearchParameter/example")) {
            return;
          }
          CanonicalResource ex = (CanonicalResource) fetchResourceWithException(r.getClass(), url, VersionResolutionRules.defaultRule());
          throw new DefinitionException(formatMessage(I18nConstants.DUPLICATE_RESOURCE_, url, ((CanonicalResource) r).getVersion(), ex.getVersion(),
            ex.fhirType()));
        }
        if (r instanceof StructureDefinition) {
          StructureDefinition sd = (StructureDefinition) m;
          if (!readied) {
            if ("1.4.0".equals(version)) {
              fixOldSD(sd);
            }
            if (sealed) {
              generateSnapshotBeforeFreezing(sd);
            }
          }
          structures.see(sd, packageInfo); // the type manager hears of it from the manager
        } else if (r instanceof ValueSet) {
          valueSets.see((ValueSet) m, packageInfo);
        } else if (r instanceof CodeSystem) {
          CodeSystemUtilities.crossLinkCodeSystem((CodeSystem) r);
          codeSystems.see((CodeSystem) m, packageInfo);
        } else if (r instanceof ImplementationGuide) {
          guides.see((ImplementationGuide) m, packageInfo);
        } else if (r instanceof CapabilityStatement) {
          capstmts.see((CapabilityStatement) m, packageInfo);
        } else if (r instanceof Measure) {
          measures.see((Measure) m, packageInfo);
        } else if (r instanceof Library) {
          libraries.see((Library) m, packageInfo);
        } else if (r instanceof SearchParameter) {
          searchParameters.see((SearchParameter) m, packageInfo);
        } else if (r instanceof PlanDefinition) {
          plans.see((PlanDefinition) m, packageInfo);
        } else if (r instanceof OperationDefinition) {
          operations.see((OperationDefinition) m, packageInfo);
        } else if (r instanceof Questionnaire) {
          questionnaires.see((Questionnaire) m, packageInfo);
        } else if (r instanceof ConceptMap) {
          maps.see((ConceptMap) m, packageInfo);
        } else if (r instanceof StructureMap) {
          transforms.see((StructureMap) m, packageInfo);
        } else if (r instanceof NamingSystem) {
          systems.see((NamingSystem) m, packageInfo);
        } else if (r instanceof Requirements) {
          requirements.see((Requirements) m, packageInfo);
        } else if (r instanceof ActorDefinition) {
          actors.see((ActorDefinition) m, packageInfo);
        } else if (r instanceof CompartmentDefinition) {
          compartments.see((CompartmentDefinition) m, packageInfo);
        }
      }
     } finally {
      if (sealed && !r.isFrozen()) {
        // one that no manager holds (the managers freeze their own): before the lock is released, and anyone can get it.
        // Whichever way this is left: one that turns out to be a duplicate is in allResourcesByUrl by then
        ResourceFreezer.freeze(r, getModelContext());
      }
     }
    } finally {
      lock.writeLock().unlock();
    }
  }

  /** whether there's a resource of the same type with the same url already. Doesn't load it, so the lock can be held */
  private boolean isRegistered(CanonicalResource r) {
    if (r.getUrl() == null) {
      return false;
    }
    try {
      String url = r instanceof StructureDefinition ? ProfileUtilities.sdNs(r.getUrl(), null) : r.getUrl();
      return lookup(r.getClass(), url, null, Collections.emptyList()) != null;
    } catch (FHIRException e) {
      return false; // not a type that's looked up by url
    }
  }

  // ---- sealing --------------------------------------------------------------------------------------------------

  /** something that was added to a context that is getting a set of things ready: a proxy, or a resource */
  private static class SetMember {
    private final CanonicalResourceProxy proxy;
    private final Resource resource;
    private final PackageInformation packageInfo;

    SetMember(CanonicalResourceProxy proxy, Resource resource, PackageInformation packageInfo) {
      this.proxy = proxy;
      this.resource = resource;
      this.packageInfo = packageInfo;
    }
  }

  /**
   * A way of adding to this context.
   */
  protected interface SetLoader {
    void loadInto(BaseWorkerContext context) throws IOException, FHIRException;
  }

  /**
   * @return a copy of this context that a set of things can be got ready in (see addAsSet()), or null if this kind of
   *   context can't be copied. A copy of a sealed context is not sealed
   */
  /**
   * @return whether the calling thread holds the context's lock. A thread that does can't wait for another thread
   *   that is adding to the context, because adding takes the lock
   */
  protected boolean holdsContextLock() {
    return lock.isWriteLockedByCurrentThread() || lock.getReadHoldCount() > 0;
  }

  protected BaseWorkerContext newStagingCopy() throws IOException, FHIRException {
    return null;
  }

  /**
   * Adds a set of things to a sealed context: a package, or resources that depend on each other.
   *
   * What goes into a sealed context is frozen as it goes in, so a structure definition has to have its snapshot by
   * then - and it can't have one until what it's based on is there, which may come later in the same set. So the set
   * is loaded into a copy of this context, which isn't sealed and which no one else can see; the copy is sealed, which
   * generates the snapshots that are missing, in whatever order they need, and freezes everything; and then what was
   * loaded is added here, ready, all at once (holding the lock, so that no one sees part of the set).
   *
   * A snapshot that can't be generated even then is logged, and its definition goes in without one.
   *
   * @param loader loads the set into the context it is given, which is the copy
   */
  protected void addAsSet(SetLoader loader) throws IOException, FHIRException {
    BaseWorkerContext staging = newStagingCopy();
    if (staging == null) {
      loader.loadInto(this); // the best that can be done: one at a time, each getting its snapshot from what's there
      return;
    }
    try {
      List<SetMember> members = new ArrayList<>();
      staging.setMembers = members;
      loader.loadInto(staging);
      staging.setMembers = null;
      staging.seal();
      lock.writeLock().lock();
      try {
        for (SetMember m : members) {
          if (m.proxy != null) {
            registerFixedResourceFromPackage(m.proxy, m.packageInfo);
          } else {
            cacheResourceFromPackage(m.resource, m.packageInfo);
          }
        }
      } finally {
        lock.writeLock().unlock();
      }
    } finally {
      // The staging copy has its own terminology client manager, but that manager shares this context's terminology
      // server connections, and each connection counts the managers using it (TerminologyClientManager.copy() adds one).
      // The copy is finished with, so take its manager off that count: otherwise the count never gets back to zero, and
      // the server-side cache is never ended when this context is unloaded.
      // Not staging.unload(): that would also empty the terminology cache, which the copy shares with this context
      staging.terminologyClientManager.shutdown();
    }
  }

  /** A resource that was loaded into a context directly, not lazily: see loadAndCollect() */
  private static class LoadedResourceProxy extends CanonicalResourceProxy {
    private LoadedResourceProxy(CanonicalResource resource) {
      super(resource.fhirType(), resource.getId(), resource.getUrl(), resource.getVersion(), null, null, null);
      setResource(resource);
      updateInfo(); // for what depends on the type of the resource
    }

    @Override
    public CanonicalResource loadResource() throws FHIRException {
      throw new FHIRException("The resource " + getUrl() + " is already loaded"); // can't happen: it's never let go of
    }
  }

  /**
   * Loads the content of a package into this context, which must not be sealed yet, and returns what was loaded, in
   * order, so that once this context has been sealed - which generates the snapshots, and freezes everything - it can be
   * added to other contexts (see addReadyResources()).
   *
   * @param loader loads the package into the context it is given, which is this one
   * @param packageInfo the package. Everything that's returned has this as its source package, or the one that the
   *   loader registered it with
   */
  protected List<CanonicalResourceProxy> loadAndCollect(SetLoader loader, PackageInformation packageInfo) throws IOException, FHIRException {
    checkNotSealed("the packages that are being got ready");
    List<SetMember> members = new ArrayList<>();
    setMembers = members;
    try {
      loader.loadInto(this);
    } finally {
      setMembers = null;
    }
    List<CanonicalResourceProxy> res = new ArrayList<>();
    for (SetMember m : members) {
      if (m.proxy != null) {
        res.add(m.proxy);
      } else if (m.resource instanceof CanonicalResource) { // nothing else can be looked up
        // it can't be given its package once it's frozen, and not every way of loading has done that
        if (m.resource.getSourcePackage() == null) {
          m.resource.setSourcePackage(packageInfo);
        }
        res.add(new LoadedResourceProxy((CanonicalResource) m.resource));
      }
    }
    return res;
  }

  /**
   * Adds the content of a package that another context with the same model context has got ready (see
   * loadAndCollect()), and that is frozen, or will be when it's loaded. It's shared with every context it's added to,
   * so nothing here changes it: the package hacker has seen it already, and isn't asked again
   *
   * @param packageInfo the package: the same object that the resources have as their source package, since that can't
   *   be changed any more
   */
  protected void addReadyResources(Collection<? extends CanonicalResourceProxy> proxies, PackageInformation packageInfo) throws FHIRException {
    packages.put(packageInfo.getVID(), packageInfo); // even if there's nothing in it: its dependencies matter
    for (CanonicalResourceProxy p : proxies) {
      if (!p.isSealed()) {
        throw new IllegalStateException("The resource " + p + " from " + packageInfo.getVID() + " has not been got ready");
      }
      registerFixedResourceFromPackage(p, packageInfo);
      if (p instanceof LoadedResourceProxy) {
        // there's no index to say what its OIDs are
        oidServices.seeResource(p.getResource(), packageInfo.getVID());
      }
    }
  }

  /**
   * @return what is known about a package that something in this context came from, or null
   */
  protected PackageInformation getPackageInformation(String vid) {
    return packages.get(vid);
  }

  /**
   * Adds a set of resources. If the context is sealed, they are got ready together before any of them is added (see
   * addAsSet()), so they can be in any order: a profile can come before the one it's based on. If it isn't sealed,
   * this is the same as adding them one at a time
   */
  @Override
  public void cacheResources(Collection<? extends Resource> resources) throws FHIRException {
    cacheResourcesFromPackage(resources, null);
  }

  /**
   * As cacheResources(), for resources from a package
   */
  public void cacheResourcesFromPackage(Collection<? extends Resource> resources, PackageInformation packageInfo) throws FHIRException {
    if (sealed && resources.size() > 1) {
      try {
        addAsSet(context -> {
          for (Resource r : resources) {
            context.cacheResourceFromPackage(r, packageInfo);
          }
        });
      } catch (IOException e) {
        throw new FHIRException(e);
      }
    } else {
      for (Resource r : resources) {
        cacheResourceFromPackage(r, packageInfo);
      }
    }
  }

  private List<CanonicalResourceManager<?>> allManagers() {
    return Arrays.asList(codeSystems, valueSets, maps, transforms, structures, measures, libraries, guides, capstmts,
      searchParameters, questionnaires, operations, plans, actors, compartments, requirements, systems);
  }

  /**
   * Seals the context: the end of setting it up, and what makes it safe to use from more than one thread. Whoever owns
   * the context decides when (and whether): nothing that uses a context insists on it.
   *
   * Until it's sealed, a context is for one thread, and the resources in it can be changed: that's when to load
   * packages, add resources, fix them, and generate what has to be generated. Sealing it:
   * <ul>
   * <li>loads every structure definition, and generates a snapshot for each one that doesn't have one (if that fails,
   *   it's logged, and the definition is left without one)</li>
   * <li>freezes every resource that is loaded, and from then on every resource is frozen when it's loaded, before
   *   anyone can see it. So everything the context hands out is frozen (see Base), and can be shared between threads</li>
   * </ul>
   * A sealed context can still be added to, but what's added has to arrive ready, because it's frozen as it goes in:
   * a structure definition gets its snapshot generated first, so what it's based on has to be there already. If its
   * snapshot can't be generated, it goes in without one, and never gets one.
   *
   * There's no unsealing. Sealing a sealed context does nothing.
   *
   * A copy of a sealed context is not sealed. It shares the source's resources, which stay frozen, but what's added to
   * the copy is its own, and can be worked on like anything in a context that hasn't been sealed - until the copy is
   * sealed itself. That is how a set of things that depend on each other is added to a sealed context: a package that
   * is loaded (see SimpleWorkerContext.loadFromPackage()) and resources added with cacheResources() are got ready in a
   * copy, and then added (see addAsSet())
   */
  public void seal() {
    if (sealed) {
      return;
    }
    // what is otherwise made on first use is made now, while this is still the one thread
    definitionsHasher();
    prepareForSealing();
    prepareMessages(); // the locale (the default one, if none has been set - it can't change once the context is sealed), and its messages
    // not holding the lock: generating a snapshot fetches other definitions, and this is still the one thread
    int notGenerated = 0;
    for (StructureDefinition sd : listStructures()) {
      try {
        if (!sd.isFrozen()) {
          if (snapshotGenerator != null) {
            fillOutSnapshot(sd);
          } else if (!sd.hasSnapshot()) {
            notGenerated++;
          }
        }
      } catch (Exception e) {
        log.error("Unable to generate snapshot @seal for " + sd.getVersionedUrl() + ": " + e.getMessage());
        logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
      }
    }
    if (notGenerated > 0) {
      log.warn("The context has no snapshot generator, and has been sealed with " + notGenerated + " structure definitions that have no snapshot");
    }
    lock.writeLock().lock();
    try {
      sealed = true; // first: what's added from here on is frozen as it's added
      for (CanonicalResourceManager<?> m : allManagers()) {
        m.seal(getModelContext());
      }
      // and the ones that no manager holds
      for (List<ResourceProxy> list : allResourcesByUrl.values()) {
        for (ResourceProxy r : list) {
          if (r.resource != null) {
            ResourceFreezer.freeze(r.resource, getModelContext());
          } else if (r.proxy != null && !r.proxy.isSealed()) {
            // a manager seals the proxies it holds. One that a manager let go of (a later one took its place) is still
            // here, and fetchResourceVersions() hands it out
            r.proxy.seal(r.packageInfo, getModelContext());
          }
        }
      }
    } finally {
      lock.writeLock().unlock();
    }
    // sealing gives snapshots to the definitions that had none, and what was worked out before that may have been
    // worked out without them, so it's dropped, as for any other change to the definitions
    definitionsChanged();
  }

  /**
   * Called at the start of seal(), on the one thread that is using the context: the place for a subclass to make
   * anything that it otherwise makes on first use
   */
  protected void prepareForSealing() {
    getXVer();
  }

  /**
   * How a context is configured (its logger, its services, what it allows) is settled while it's being set up, on the
   * one thread. Once it's sealed it's shared, and the setters for those things call this, and throw
   */
  protected void checkNotSealed(String what) {
    if (sealed) {
      throw new IllegalStateException("The context is sealed, and its configuration can't be changed (" + what + ")");
    }
  }

  /**
   * @return whether the context has been sealed (see seal()): everything it hands out is frozen, and it can be used from
   *   more than one thread
   */
  @Override
  public boolean isSealed() {
    return sealed;
  }

  /**
   * For a structure definition that is being added to a sealed context: generates its snapshot, if it hasn't got one,
   * because once it's added it is frozen, and can't be given one. It isn't registered yet, so no one else can see it.
   *
   * If the snapshot can't be generated - what it's based on isn't there, or the definition is wrong - that's logged, and
   * it goes in without one, as it does when the context is sealed (see seal()). Then it never gets one
   */
  /**
   * What has to be done to a definition before it goes into a sealed context, done before the lock is taken
   *
   * @return true, always: it's been done
   */
  private boolean readyBeforeFreezing(StructureDefinition sd) {
    if ("1.4.0".equals(version)) {
      fixOldSD(sd);
    }
    generateSnapshotBeforeFreezing(sd);
    return true;
  }

  /**
   * The same as seal() does for each definition: the generator is asked whether or not there's a snapshot already (it
   * decides whether one is needed), and if it reports an error, whatever snapshot the definition has is kept - the
   * generator takes away one that it only half built itself
   */
  private void generateSnapshotBeforeFreezing(StructureDefinition sd) {
    if (!sd.isFrozen()) {
      try {
        fillOutSnapshot(sd);
      } catch (Exception e) {
        log.error("Unable to generate snapshot @sealed for " + sd.getVersionedUrl() + ": " + e.getMessage());
        logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
      }
    }
  }

  public void fixOldSD(StructureDefinition sd) {
    if (sd.isFrozen()) {
      return; // it was fixed before it was frozen (see addAsSet())
    }
    // only the definitions of the 1.4.0 core package (they say 1.4.0 or 1.6.0) have a snapshot that can't be used;
    // the extensions pack is loaded for 1.4.0 too, and its snapshots can't be generated again against the 1.4.0 types
    boolean oldDefinition = !sd.hasFhirVersion() || sd.getFhirVersion().toCode().startsWith("1.");
    if (oldDefinition && sd.getDerivation() == TypeDerivationRule.CONSTRAINT && sd.getType().equals("Extension") && sd.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/")) {
      sd.setSnapshot(null);
    }
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      if (ed.getPath().equals("Extension.url") || ed.getPath().endsWith(".extension.url")) {
        ed.setMin(1);
        if (ed.hasBase()) {
          ed.getBase().setMin(1);
        }
      }
      if ("extension".equals(ed.getSliceName())) {
        ed.setSliceName(null);
      }
    }
    if (sd.hasSnapshot()) {
      // the 1.4.0 core package has base.max = * for these elements wherever they are inherited
      for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
        if (ed.hasBase() && "*".equals(ed.getBase().getMax()) && Utilities.existsInList(ed.getBase().getPath(), "Resource.id", "Resource.meta", "Resource.implicitRules", "Resource.language", "DomainResource.text", "Element.id")) {
          ed.getBase().setMax("1");
        }
      }
    }
  }

  /*
   *  Compare business versions, returning "true" if the candidate newer version is in fact newer than the oldVersion
   *  Comparison will work for strictly numeric versions as well as multi-level versions separated by ., -, _, : or space
   *  Failing that, it will do unicode-based character ordering.
   *  E.g. 1.5.3 < 1.14.3
   *       2017-3-10 < 2017-12-7
   *       A3 < T2
   */
  private boolean laterVersion(String newVersion, String oldVersion) {
    // Compare business versions, retur
    newVersion = newVersion.trim();
    oldVersion = oldVersion.trim();
    if (StringUtils.isNumeric(newVersion) && StringUtils.isNumeric(oldVersion)) {
      return Double.parseDouble(newVersion) > Double.parseDouble(oldVersion);
    } else if (hasDelimiter(newVersion, oldVersion, ".")) {
      return laterDelimitedVersion(newVersion, oldVersion, "\\.");
    } else if (hasDelimiter(newVersion, oldVersion, "-")) {
      return laterDelimitedVersion(newVersion, oldVersion, "\\-");
    } else if (hasDelimiter(newVersion, oldVersion, "_")) {
      return laterDelimitedVersion(newVersion, oldVersion, "\\_");
    } else if (hasDelimiter(newVersion, oldVersion, ":")) {
      return laterDelimitedVersion(newVersion, oldVersion, "\\:");
    } else if (hasDelimiter(newVersion, oldVersion, " ")) {
      return laterDelimitedVersion(newVersion, oldVersion, "\\ ");
    } else {
      return newVersion.compareTo(oldVersion) > 0;
    }
  }

  /*
   * Returns true if both strings include the delimiter and have the same number of occurrences of it
   */
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "single literal character split; all callers pass single literal character delimiters")
  private boolean hasDelimiter(String s1, String s2, String delimiter) {
    //single literal character split; all callers pass single literal character delimiters
    int len1 = s1.split(delimiter).length;
    //single literal character split; all callers pass single literal character delimiters
    int len2 = s2.split(delimiter).length;
    return s1.contains(delimiter) && s2.contains(delimiter) && len1 == len2;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "single literal character split; all callers pass single literal character delimiters")
  private boolean laterDelimitedVersion(String newVersion, String oldVersion, String delimiter) {
    //single literal character split; all callers pass single literal character delimiters
    String[] newParts = newVersion.split(delimiter);
    //single literal character split; all callers pass single literal character delimiters
    String[] oldParts = oldVersion.split(delimiter);
    for (int i = 0; i < newParts.length; i++) {
      if (!newParts[i].equals(oldParts[i])) {
        return laterVersion(newParts[i], oldParts[i]);
      }
    }
    // This should never happen
    throw new Error(formatMessage(I18nConstants.DELIMITED_VERSIONS_HAVE_EXACT_MATCH_FOR_DELIMITER____VS_, delimiter, Arrays.toString(newParts), Arrays.toString(oldParts)));
  }

  protected <T extends CanonicalResource> void seeMetadataResource(T r, Map<String, T> map, List<T> list, boolean addId) throws FHIRException {
//    if (addId)
    //      map.put(r.getId(), r); // todo: why?
    list.add(r);
    if (r.hasUrl()) {
      // first, this is the correct reosurce for this version (if it has a version)
      if (r.hasVersion()) {
        map.put(r.getUrl() + "|" + r.getVersion(), r);
      }
      // if we haven't get anything for this url, it's the correct version
      if (!map.containsKey(r.getUrl())) {
        map.put(r.getUrl(), r);
      } else {
        List<T> rl = new ArrayList<T>();
        for (T t : list) {
          if (t.getUrl().equals(r.getUrl()) && !rl.contains(t)) {
            rl.add(t);
          }
        }
        Collections.sort(rl, new MetadataResourceVersionComparator<T>(list));
        map.put(r.getUrl(), rl.get(rl.size() - 1));
        T latest = null;
        for (T t : rl) {
          if (VersionUtilities.versionMatches(t.getVersion(), r.getVersion())) {
            latest = t;
          }
        }
        if (latest != null) { // might be null if it's not using semver
          map.put(r.getUrl() + "|" + VersionUtilities.getMajMin(latest.getVersion()), rl.get(rl.size() - 1));
        }
      }
    }
  }

  @Override
  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules) {
    return fetchCodeSystem(system, rules, null, null);
  }


  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules, String version) {
    return fetchCodeSystem(system, rules, version, null);
  }

  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules, String version, Resource sourceOfReference) {
    return fetchCodeSystem(system, rules, version, sourceOfReference, true);
  }

  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules, String version, Resource sourceOfReference, boolean checkForImplicits) {
    CodeSystem cs = (CodeSystem) fetchResource(CodeSystem.class, system, rules, version, sourceOfReference);
    if (cs == null && locator != null) {
      locator.findResource(this, system + (version != null ? "|" + version : ""), rules);
      cs = (CodeSystem) fetchResource(CodeSystem.class, system, rules, version, sourceOfReference);
    }

    // try implicit code systems
    if (cs == null && checkForImplicits) {
      Resource resource = fetchResource(Resource.class, system, rules, version);
      if (resource != null) {
        switch (resource.fhirType()) {
          case "StructureDefinition":
            return ImplicitCodeSystemSupport.convertStructure((StructureDefinition) resource);
          case "Questionnaire":
            return ImplicitCodeSystemSupport.convertQuestionnaire((Questionnaire) resource);
          case "Requirements":
            return ImplicitCodeSystemSupport.convertRequirements((Requirements) resource);
          case "Measure":
            return ImplicitCodeSystemSupport.convertMeasure((Measure) resource);
          default:
            log.warn("The resource type " + resource.fhirType() + " for "+system+" cannot be treated as a CodeSystem");
            return null;
        }
      }
    }
    return cs;
  }

  /**
   * A supplement needs a canonical url of its own. When one has the url of the code system it supplements, every
   * operation that uses the code system - for vs, the value sets it imports, or the codings - fails, whether it would
   * be done here or on a server, and says which supplement is wrong. Otherwise the supplement is taken for the code
   * system, here or on the server, and the errors that come out of that don't say what the problem is. This is checked
   * before anything is done, and isn't cached
   *
   * @return the error, or null if there is no such supplement
   */
  private String supplementWithCodeSystemUrl(ValueSet vs, List<Coding> codings) {
    lock.readLock().lock();
    try {
      if (!codeSystems.mayHaveSupplementsWithCodeSystemUrl()) {
        return null;
      }
    } finally {
      lock.readLock().unlock();
    }
    Set<String> systems = new LinkedHashSet<>();
    for (Coding c : codings) {
      systems.add(c.getSystem());
    }
    if (vs != null) {
      findLocalSystems(vs, systems, new HashSet<>());
    }
    lock.readLock().lock();
    try {
      for (String system : systems) {
        if (system != null) {
          int i = system.indexOf('|');
          String vurl = codeSystems.getSupplementWithCodeSystemUrl(i > -1 ? system.substring(0, i) : system);
          if (vurl != null) {
            return formatMessage(I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL, vurl);
          }
        }
      }
    } finally {
      lock.readLock().unlock();
    }
    return null;
  }

  /** the code systems vs uses, and those of the value sets it imports, as far as we have them: no server is asked */
  private void findLocalSystems(ValueSet vs, Set<String> systems, Set<ValueSet> visited) {
    if (!visited.add(vs)) {
      return;
    }
    List<ConceptSetComponent> list = new ArrayList<>(vs.getCompose().getIncludeList());
    list.addAll(vs.getCompose().getExcludeList());
    for (ConceptSetComponent inc : list) {
      systems.add(inc.getSystem());
      for (CanonicalType c : inc.getValueSetList()) {
        ValueSet imp = fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, vs);
        if (imp != null) {
          findLocalSystems(imp, systems, visited);
        }
      }
    }
  }

  /** The issue for a supplement that supplementWithCodeSystemUrl found: a new one each time */
  private List<OperationOutcomeIssueComponent> supplementWithCodeSystemUrlIssues(String msg) {
    OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.INVALID);
    iss.getDetails().setText(msg);
    iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", OpIssueCode.VersionError.toCode(), null);
    iss.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL));
    return new ArrayList<>(Collections.singletonList(iss));
  }

  /**
   * The answer to a validation that supplementWithCodeSystemUrl stops. It's fatal, as for a required supplement that
   * is missing: the request couldn't be done, which is not the same as the code not being valid
   */
  private ValidationResult supplementWithCodeSystemUrlResult(String msg) {
    return new ValidationResult(IssueSeverity.FATAL, msg, TerminologyServiceErrorClass.BUSINESS_RULE, supplementWithCodeSystemUrlIssues(msg));
  }

  /**
   * The supplements of a code system: found under the lock, and loaded outside it. Each is a new list
   */
  private List<CodeSystem> supplementsOf(CodeSystem cs) {
    return lookup(() -> codeSystems.lookupSupplements(cs)).get();
  }

  private List<CodeSystem> supplementsOf(String url) {
    return supplementsOf(url, null);
  }

  private List<CodeSystem> supplementsOf(String url, String version) {
    return lookup(() -> codeSystems.lookupSupplements(url, version, null)).get();
  }

  /** every supplement that is loaded, whatever it supplements */
  public List<CodeSystem> fetchAllSupplements() {
    return lookup(codeSystems::lookupAllSupplements).get();
  }

  /**
   * Looks something up holding the read lock. What the finder returns is asked for the resources after that, when the
   * lock has been let go of (see lock)
   */
  private <R> R lookup(Supplier<R> finder) {
    lock.readLock().lock();
    try {
      return finder.get();
    } finally {
      lock.readLock().unlock();
    }
  }

  /**
   * Made when the context is sealed (see seal()), so that the threads that share it from then on all find it there.
   * Before that it's made on first use, for the same reasons as txRequests(), and there's only the one thread
   */
  private TxDefinitionsHasher definitionsHasher() {
    TxDefinitionsHasher h = definitionsHasher;
    if (h == null) {
      h = new TxDefinitionsHasher(this);
      definitionsHasher = h;
    }
    return h;
  }

  @Override
  public List<CodeSystem> fetchSupplementsFor(String system, String version) {
    return supplementsOf(system, version);
  }

  /**
   * fetchSupplementedCodeSystem returns a code system with its supplements. A supplement isn't one: codes can't be
   * looked up in it, so finding one is an error, not an answer. Either the url is a supplement's (it can't be used as
   * a system), or the supplement has the url of the code system it supplements, which is the supplement's mistake
   */
  private CodeSystem notASupplement(CodeSystem cs) {
    if (cs != null && (cs.hasSupplements() || cs.getContent() == CodeSystemContentMode.SUPPLEMENT)) {
      if (CanonicalResourceManager.isSupplementWithCodeSystemUrl(cs.getUrl(), cs.getSupplements())) {
        throw new TerminologyOperationContext.TerminologyServiceProtectionException(formatMessage(I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL, cs.getVersionedUrl()),
          TerminologyServiceErrorClass.BUSINESS_RULE, OperationOutcome.IssueType.INVALID, I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL, OpIssueCode.VersionError);
      }
      throw new TerminologyOperationContext.TerminologyServiceProtectionException(formatMessage(I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT, cs.getVersionedUrl()),
        TerminologyServiceErrorClass.BUSINESS_RULE, OperationOutcome.IssueType.INVALID, I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT, OpIssueCode.InvalidData);
    }
    return cs;
  }

  @Override
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules) {
    CodeSystem cs = notASupplement(fetchCodeSystem(system, rules));
    if (cs != null) {
      List<CodeSystem> supplements = supplementsOf(cs);
      if (supplements.size() > 0) {
        cs = CodeSystemUtilities.mergeSupplements(cs, supplements);
      }
    }
    return cs;
  }

  @Override
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules, String version, List<String> specifiedSupplements, Resource sourceOfReference) {
    CodeSystem cs = notASupplement(fetchCodeSystem(system, rules, version, sourceOfReference));
    if (cs != null) {
      List<CodeSystem> supplements = new ArrayList<>(supplementsOf(cs));
      // getSupplements prefers supplements from the code system's own package, and only looks in other packages
      // when there are none there. A supplement asked for by version is a candidate wherever it comes from, so
      // that oneVersionEach can choose it over a version of the same supplement in the code system's package
      if (specifiedSupplements != null) {
        for (String s : specifiedSupplements) {
          if (s.contains("|") && !hasSupplementVersion(supplements, s)) {
            CodeSystem scs = fetchResource(CodeSystem.class, s, VersionResolutionRules.defaultRule());
            if (scs != null && s.equals(scs.getVersionedUrl()) && CodeSystemUtilities.supplementApplies(scs, cs)) {
              supplements.add(scs);
            }
          }
        }
      }
      List<CodeSystem> activeSupplements = new ArrayList<>();
      for (CodeSystem c : supplements) {
        // a global supplement that the request also names is only added once
        if (CodeSystemUtilities.isGlobalSupplement(c)) {
          activeSupplements.add(c);
        } else if (specifiedSupplements != null && (specifiedSupplements.contains(c.getUrl()) || specifiedSupplements.contains(c.getVersionedUrl()))) {
          activeSupplements.add(c);
        }
      }

      // one version of each supplement: the one asked for by version, else the latest
      activeSupplements = CodeSystemUtilities.oneVersionEach(activeSupplements, specifiedSupplements);
      if (activeSupplements.size() > 0) {
        cs = CodeSystemUtilities.mergeSupplements(cs, activeSupplements);
      }
    }
    return cs;
  }

  private boolean hasSupplementVersion(List<CodeSystem> supplements, String versionedUrl) {
    for (CodeSystem c : supplements) {
      if (versionedUrl.equals(c.getVersionedUrl())) {
        return true;
      }
    }
    return false;
  }

  @Override
  public SystemSupportInformation getTxSupportInfo(String system, String version) throws TerminologyServiceException {
    // No lock is held here: loading the code system reads a file, finding it can ask a server, and choosing a server can
    // make a context for it (reading its capabilities and starting a cache, which take seconds), and no other thread
    // should wait for that. Two threads can then ask about the same code system at once: the first answer stored is kept
    String urlWithVersion = CanonicalType.urlWithVersion(system, version);
    Supplier<CodeSystem> local = lookup(() -> codeSystems.has(urlWithVersion) ? codeSystems.lookup(urlWithVersion, null) : null);
    if (local != null && local.get().getContent() != CodeSystemContentMode.NOTPRESENT) {
      return new SystemSupportInformation(true, "internal", TerminologyClientContext.LATEST_VERSION, null);
    }
    SystemSupportInformation known = supportedCodeSystems.get(urlWithVersion);
    if (known != null) {
      return known;
    }
    CodeSystem res = fetchCodeSystem(system, VersionResolutionRules.defaultRule(), version);
    if (res != null && (res.getContent() == CodeSystemContentMode.COMPLETE || res.getContent() == CodeSystemContentMode.FRAGMENT)) {
      return new SystemSupportInformation(true, "internal", TerminologyClientContext.LATEST_VERSION, null);
    }
    if (system.startsWith("http://example.org") || system.startsWith("http://acme.com") || system.startsWith("http://hl7.org/fhir/valueset-")) {
      return new SystemSupportInformation(false);
    } else {
      if (noTerminologyServer) {
        return new SystemSupportInformation(false);
      }
      if (terminologyClientManager != null) {
        try {
          TerminologyClientContext client = terminologyClientManager.chooseServer(null, Set.of(urlWithVersion), false);
          if (client == null) {
            // no terminology server is configured at all; the catch below is what puts the
            // context into no-terminology-server mode, and it should get a reason, not an NPE
            throw new TerminologyServiceException(formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, "", system));
          }
          boolean connected = client.isConnected(); // before it's asked, since another thread might connect it meanwhile
          SystemSupportInformation info = new SystemSupportInformation(client.supportsSystem(urlWithVersion), client.getAddress(), client.getTxTestVersion(), client.supportsSystem(urlWithVersion) ? null : "The server does not support this code system");
          if (!connected) {
            return info; // it's what was recorded about the server: not remembered, because the server might say otherwise
          }
          SystemSupportInformation stored = supportedCodeSystems.putIfAbsent(urlWithVersion, info);
          return stored == null ? info : stored;
        } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
          // one server that might support it couldn't be asked. That's not a reason to stop using the others, and it
          // isn't known that the code system isn't supported, so the caller should go ahead: its request then fails with
          // the reason. Not remembered, because the server might answer next time
          return new SystemSupportInformation(true, e.getServer(), TerminologyClientContext.LATEST_VERSION, e.getMessage());
        } catch (Exception e) {
          if (canRunWithoutTerminology) {
            noTerminologyServer = true;
            logger.logMessage("==============!! Running without terminology server !! ==============");
            if (terminologyClientManager.getMasterClient() != null) {
              logger.logMessage("txServer = " + terminologyClientManager.getMasterClient().getId());
              logger.logMessage("Error = " + e.getMessage() + "");
            }
            logger.logMessage("=====================================================================");
            return new SystemSupportInformation(false);
          } else {
            e.printStackTrace();
            throw new TerminologyServiceException(e);
          }
        }
      }
    }
    return new SystemSupportInformation(false);
  }

  protected void txLog(String msg) {
    if (tlogging) {
      logger.logDebugMessage(ILoggingService.LogCategory.TX, msg);
    }
  }

  // --- expansion support ------------------------------------------------------------------------------------------------------------

  public int getExpandCodesLimit() {
    return expandCodesLimit;
  }

  public void setExpandCodesLimit(int expandCodesLimit) {
    checkNotSealed("expandCodesLimit");
    this.expandCodesLimit = expandCodesLimit;
  }

  @Override
  public ValueSetExpansionOutcome expandVS(Resource src, ElementDefinitionBindingComponent binding, boolean cacheOk, boolean heirarchical) throws FHIRException {
    ValueSet vs = null;
    vs = fetchResource(ValueSet.class, binding.getValueSet(), ExtensionUtilities.getVersionResolutionRules(binding.getValueSetElement()), null, src);
    if (vs == null) {
      throw new FHIRException(formatMessage(I18nConstants.UNABLE_TO_RESOLVE_VALUE_SET_, binding.getValueSet()));
    }
    return expandVS(vs, cacheOk, heirarchical);
  }

  public ValueSetExpansionOutcome expandVS(ValueSetProcessBase.TerminologyOperationDetails opCtxt, ConceptSetComponent inc, boolean hierarchical, boolean noInactive) throws TerminologyServiceException {
    ValueSet vs = new ValueSet();
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.setCompose(new ValueSetComposeComponent());
    vs.getCompose().setInactive(!noInactive);
    vs.getCompose().getIncludeList().add(inc);
    CacheToken cacheToken = txCache.generateExpandToken(vs, new ExpansionOptions().withHierarchical(hierarchical));
    txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(vs, false, List.of(), getExpansionParametersForCacheToken()));
    ValueSetExpansionOutcome res;
    res = txCache.getExpansion(cacheToken);
    if (res != null) {
      return res;
    }
    Set<String> systems = findRelevantSystems(vs);
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(vs, systems, true);
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      // not cached: the server might answer next time
      return frozen(new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.SERVER_ERROR, true));
    }
    if (tc == null) {
      return frozen(new ValueSetExpansionOutcome("No server available", TerminologyServiceErrorClass.INTERNAL_ERROR, true));
    }
    for (ConceptSetComponent incl : vs.getCompose().getIncludeList()) {
      codeSystemsUsed.add(incl.getSystem());
    }
    for (ConceptSetComponent incl : vs.getCompose().getExcludeList()) {
      codeSystemsUsed.add(incl.getSystem());
    }

    if (noTerminologyServer) {
      return frozen(new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, false));
    }
    txLog("$expand on " + txCache.summary(vs) + " on " + tc.getAddress());

    try {
      res = serverAccess().expandInclude(opCtxt, tc, vs, hierarchical, expandCodesLimit);
    } catch (Exception e) {
      TerminologyServiceErrorClass errorClass = classifyExpansionFailure(e);
      res = new ValueSetExpansionOutcome(e.getMessage() == null ? e.getClass().getName() : e.getMessage(), errorClass, true);
      if (txLog != null) {
        res.setTxLink(txLog == null ? null : txLog.getLastId());
      }
    }
    txCache.cacheExpansion(cacheToken, res, TerminologyCache.PERMANENT);
    return res;
  }

  @Override
  public ValueSetExpansionOutcome expandVS(ValueSet vs, boolean cacheOk, boolean heirarchical) {
    if (expansionParameters.get() == null)
      throw new Error(formatMessage(I18nConstants.NO_EXPANSION_PARAMETERS_PROVIDED));
    return expandVS(vs, cacheOk, heirarchical, false, getExpansionParameters());
  }

  @Override
  public ValueSetExpansionOutcome expandVS(ValueSet vs, boolean cacheOk, boolean heirarchical, int count) {
    if (expansionParameters.get() == null)
      throw new Error(formatMessage(I18nConstants.NO_EXPANSION_PARAMETERS_PROVIDED));
    Parameters p = getExpansionParameters();
    p.addParameter("count", count);
    return expandVS(vs, cacheOk, heirarchical, false, p);
  }

  @Override
  public ValueSetExpansionOutcome expandVS(ExpansionOptions options, String url) {
    if (expansionParameters.get() == null)
      throw new Error(formatMessage(I18nConstants.NO_EXPANSION_PARAMETERS_PROVIDED));
    if (noTerminologyServer) {
      return frozen(new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, null, false));
    }

    Parameters p = getExpansionParameters();
    p.addParameter("count", options.getMaxCount());
    p.addParameter("url", new UriType(url));
    p.setParameter("_limit", new IntegerType("10000"));
    p.setParameter("_incomplete", new BooleanType("true"));

    CacheToken cacheToken = txCache.generateExpandToken(url, options, p);
    Parameters asked = p.copy(Base.COPY_DATA); // p is added to below
    txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(null, true, List.of(), asked));
    ValueSetExpansionOutcome res;
    if (options.isCacheOk()) {
      res = txCache.getExpansion(cacheToken);
      if (res != null) {
        return res;
      }
    }
    p.setParameter("excludeNested", !options.isHierarchical());
    List<String> allErrors = new ArrayList<>();

    TerminologyClientContext tc = terminologyClientManager.chooseServer(url, true);
    try {
      if (tc == null) {
        throw new FHIRException("Unable to find a server to expand '" + url + "'");
      }
      txLog("$expand " + url + " on " + tc.getAddress());
      res = serverAccess().expandByUrl(tc, url, p);
    } catch (Exception e) {
      boolean registryFailed = tc == null && terminologyClientManager.lookupFailed(url);
      // no server to ask: there's no terminology service (NOSERVICE), the registry couldn't be reached (SERVER_ERROR), or
      // the registry answered that no server has the value set (RESOURCE_UNSUPPORTED) - an answer, kept as one
      TerminologyServiceErrorClass errorClass = registryFailed ? TerminologyServiceErrorClass.SERVER_ERROR
        : tc == null ? (terminologyClientManager.hasClient() ? TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED : TerminologyServiceErrorClass.NOSERVICE)
        : classifyExpansionFailure(e);
      res = new ValueSetExpansionOutcome((e.getMessage() == null ? e.getClass().getName() : e.getMessage()), errorClass, allErrors, true).setTxLink(txLog == null ? null : txLog.getLastId());
    }
    keepExpansion(options.isCacheOk(), cacheToken, res, TerminologyCache.PERMANENT);
    return res;
  }

  public ValueSetExpansionOutcome expandVS(ValueSet vs, boolean cacheOk, boolean hierarchical, boolean incompleteOk, Parameters pIn) {
    return expandVS(new ExpansionOptions(cacheOk, hierarchical, 0, incompleteOk, null), vs, pIn, false);
  }

  public ValueSetExpansionOutcome expandVS(ExpansionOptions options, ValueSet vs) {
    return expandVS(options, vs, getExpansionParameters(), false);
  }

  public ValueSetExpansionOutcome expandVS(ExpansionOptions options, ValueSet vs, Parameters pIn, boolean noLimits) {
    if (pIn == null) {
      throw new Error(formatMessage(I18nConstants.NO_PARAMETERS_PROVIDED_TO_EXPANDVS));
    }
    String supplementError = supplementWithCodeSystemUrl(vs, List.of());
    if (supplementError != null) {
      return frozen(new ValueSetExpansionOutcome(supplementError, TerminologyServiceErrorClass.BUSINESS_RULE, null, supplementWithCodeSystemUrlIssues(supplementError)));
    }

    Parameters p = getExpansionParameters(); // it's already a copy
    if (p == null) {
      p = new Parameters();
    }
    // the request's parameters win, as far as they can (see ExpansionParameterRules): a repeating one is added, and
    // any other replaces the context's value (for a url|version parameter, its value for the same url)
    for (ParametersParameterComponent pp : pIn.getParameterList()) {
      ParametersParameterComponent existing = null;
      if (ExpansionParameterRules.cardinality(pp.getName()) != ExpansionParameterRules.Cardinality.REPEATING) {
        String v = pp.hasValue() ? pp.getValue().primitiveValue() : null;
        for (ParametersParameterComponent t : p.getParameterList()) {
          if (ExpansionParameterRules.replaces(pp.getName(), v, t.getName(), t.hasValue() ? t.getValue().primitiveValue() : null)) {
            existing = t;
            break;
          }
        }
      }
      if (existing != null) {
        existing.setValue(pp.hasValue() ? pp.getValue().copy(Base.COPY_NOTHING) : null);
      } else {
        p.getParameterList().add(pp.copy(Base.COPY_NOTHING));
      }
    }
    p.setParameter("_limit", new IntegerType("10000"));
    p.setParameter("_incomplete", new BooleanType("true"));
    if (options.hasLanguage()) {
      p.setParameter("displayLanguage", new CodeType(options.getLanguage()));
    }
    // a value set's own (stored) expansion is used by the expander, when its compose can't be expanded, and only if
    // it can answer the request (see ValueSetProcessBase.storedExpansionIsTheAnswer, StoredExpansionChecker)
    if (!vs.hasUrl()) {
      if (vs.hasExpansion()) {
        return frozen(new ValueSetExpansionOutcome(vs.copy(Base.COPY_NOTHING)));
      }
      throw new Error(formatMessage(I18nConstants.NO_VALUE_SET_IN_URL));
    }
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      if (inc.hasSystem()) {
        codeSystemsUsed.add(inc.getSystem());
      }
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      if (inc.hasSystem()) {
        codeSystemsUsed.add(inc.getSystem());
      }
    }

    if (!noLimits && !p.hasParameter("count")) {
      p.addParameter("count", expandCodesLimit);
      p.addParameter("offset", 0);
    }
    p.setParameter("excludeNested", !options.isHierarchical());
    if (options.isIncompleteOk()) {
      p.setParameter("incomplete-ok", true);
    }

    CacheToken cacheToken = txCache.generateExpandToken(vs, options, p);
    Parameters asked = p.copy(Base.COPY_DATA); // p is added to below
    txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(vs, false, List.of(), asked));
    ValueSetExpansionOutcome res;
    if (options.isCacheOk()) {
      res = txCache.getExpansion(cacheToken);
      if (res != null) {
        return res;
      }
    }

    List<String> allErrors = new ArrayList<>();

    // a value set with excludes on a server side code system, or with only server side includes, goes to
    // the server as a whole if one server can do it all (see chooseServerForWholeValueSet)
    TerminologyClientContext wholeServer = chooseServerForWholeValueSet(vs);
    if (wholeServer != null) {
      return expandOnServer(vs, p, cacheToken, wholeServer, null, options.isCacheOk());
    }

    // ok, first we try to expand locally
    ValueSetExpander vse = constructValueSetExpanderSimple(new ValidationOptions(vs.getFHIRPublicationVersion()));
    vse.setNoTerminologyServer(noTerminologyServer);
    res = null;
    try {
      res = vse.expand(vs, p);
      if (res != null && res.getValueset() != null) {
        res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, vse.getSource());
      }
    } catch (Exception e) {
      allErrors.addAll(vse.getAllErrors());
      e.printStackTrace();
      res = new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.UNKNOWN, e instanceof EFhirClientException);
      if (res.isFromServer()) {
        return frozen(res);
      }
    }
    allErrors.addAll(vse.getAllErrors());
    if (res.getValueset() != null) {
      if (!res.getValueset().hasUrl()) {
        throw new Error(formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET));
      }
      keepExpansion(options.isCacheOk(), cacheToken, res, TerminologyCache.TRANSIENT);
      return res;
    }
    if (res.getErrorClass() == TerminologyServiceErrorClass.INTERNAL_ERROR
      || res.getErrorClass() == TerminologyServiceErrorClass.VALUESET_UNKNOWN
      || isNoTerminologyServer()
      || res.isFromServer()) { // no point consulting the server again if the server is already the source
      return frozen(res);
    }

    // if that failed, we try to expand on the server
    if (noTerminologyServer) {
      return frozen(new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, allErrors, false));
    }

    Set<String> systems = findRelevantSystems(vs);
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(vs, systems, true);
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      // not cached: the server might answer next time
      String msg = res.getError() == null ? e.getMessage() : res.getError() + " (and " + e.getMessage() + ")";
      return frozen(new ValueSetExpansionOutcome(msg, TerminologyServiceErrorClass.SERVER_ERROR, allErrors, false));
    }
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return frozen(new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, allErrors, false));
    }
    return expandOnServer(vs, p, cacheToken, tc, res, options.isCacheOk());
  }

  /**
   * An expansion that isn't cached is frozen all the same, as one that is (see TerminologyCache.cacheExpansion): what a
   * caller can do with an expansion doesn't depend on where it came from
   */
  private ValueSetExpansionOutcome frozen(ValueSetExpansionOutcome res) {
    res.freeze(getModelContext());
    return res;
  }

  /**
   * Keep an expansion in the terminology cache - if the caller said the cache could be used (ExpansionOptions.cacheOk).
   * If it didn't, the cache isn't looked in for the expansion, and the expansion isn't put in it either: the cache
   * is left exactly as it was. The expansion is frozen either way
   */
  private void keepExpansion(boolean cacheOk, CacheToken cacheToken, ValueSetExpansionOutcome res, boolean persistent) {
    if (cacheOk) {
      txCache.cacheExpansion(cacheToken, res, persistent);
    } else if (res != null) {
      frozen(res);
    }
  }

  /**
   * Expand the value set on the server tc. res is the outcome of trying to expand it locally first, if that was tried.
   * The answer is only kept in the cache if cacheOk (see keepExpansion)
   */
  private ValueSetExpansionOutcome expandOnServer(ValueSet vs, Parameters p, CacheToken cacheToken, TerminologyClientContext tc, ValueSetExpansionOutcome res, boolean cacheOk) {
    List<String> allErrors = new ArrayList<>();
    txLog("$expand on " + txCache.summary(vs) + " on " + tc.getAddress());

    try {
      res = serverAccess().expand(tc, vs, p);
    } catch (Exception e) {
      TerminologyServiceErrorClass errorClass = classifyExpansionFailure(e);
      if (errorClass == TerminologyServiceErrorClass.UNKNOWN && res != null) {
        // the server answered without saying what kind of error it was, so the local failure's class stands
        errorClass = res.getErrorClass();
      }
      if (res != null && !res.isFromServer()) {
        res = new ValueSetExpansionOutcome(res.getError() + " (and " + e.getMessage() + ")", errorClass, false);
      } else {
        res = new ValueSetExpansionOutcome((e.getMessage() == null ? e.getClass().getName() : e.getMessage()), errorClass, allErrors, true).setTxLink(txLog == null ? null : txLog.getLastId());
      }
      if (TerminologyClientContext.isCacheGone(e)) {
        // the server lost the cache twice running: that's about the server, not the value set - so
        // not to be remembered beyond this session
        res = new ValueSetExpansionOutcome(res.getError(), TerminologyServiceErrorClass.SERVER_ERROR, allErrors, true).setTxLink(res.getTxLink());
      }
    }
    if (res != null && res.getValueset() != null) {
      res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
    }
    keepExpansion(cacheOk, cacheToken, res, TerminologyCache.PERMANENT);
    return res;
  }


  /**
   * Whether to hand the whole value set to a terminology server rather than expanding it here, where server side
   * code systems are expanded one include (and exclude) at a time (fhir-ig-publisher#1469):
   *
   *  - an exclude on a server side code system means fetching everything it excludes, which might be very big, so
   *    then the whole value set goes to the server if a single server can do it all - whether or not there are
   *    local code systems as well (they're sent with the request)
   *  - otherwise, if any include is local (including imports of other value sets), it's expanded here
   *  - otherwise (all the includes are server side), it goes to the server if a single server can do it all
   *
   * Returns null to expand it here (piecemeal, if it uses more than one server)
   */
  private TerminologyClientContext chooseServerForWholeValueSet(ValueSet vs) {
    if (noTerminologyServer || terminologyClientManager == null || !vs.hasCompose() || vs.getCompose().getIncludeList().isEmpty()) {
      return null;
    }
    boolean serverExclude = false;
    for (ConceptSetComponent exc : vs.getCompose().getExcludeList()) {
      if (exc.hasSystem() && isServerSideSystem(exc, vs)) {
        serverExclude = true;
      }
    }
    if (!serverExclude) {
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        if (!inc.hasSystem() || inc.hasValueSet() || !isServerSideSystem(inc, vs)) {
          return null;
        }
      }
    }
    try {
      return terminologyClientManager.chooseSingleServer(vs, findRelevantSystems(vs), true);
    } catch (Exception e) {
      return null; // then the expander works it out
    }
  }

  /**
   * the same test the expander uses to decide to send an include to the server
   */
  private boolean isServerSideSystem(ConceptSetComponent inc, ValueSet vs) {
    if (ValueSetUtilities.isServerSide(inc.getSystem())) {
      return true;
    }
    CodeSystem cs = fetchCodeSystem(inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), inc.getVersion(), vs);
    return cs == null || (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT);
  }

  /**
   * See TxResultInterpreter.isServerUnavailable
   */
  public static boolean isServerUnavailable(Throwable e) {
    return TxResultInterpreter.isServerUnavailable(e);
  }

  /**
   * See TxResultInterpreter.classifyExpansionFailure
   */
  public static TerminologyServiceErrorClass classifyExpansionFailure(Throwable e) {
    return TxResultInterpreter.classifyExpansionFailure(e);
  }

//  private boolean hasTooCostlyExpansion(ValueSet valueset) {
//    return valueset != null && valueset.hasExpansion() && ExtensionUtilities.hasExtension(valueset.getExpansion(), ExtensionDefinitions.EXT_EXP_TOOCOSTLY);
//  }

  // --- validate code -------------------------------------------------------------------------------

  /**
   * The language to pass to the ecosystem when routing a validation. A request that carries a
   * display language is language sensitive by definition: even when no display is provided to
   * check, the display in the response comes back in the requested language and callers use it
   * (e.g. the renderers' display lookups), so the request must be routed to a server that can
   * supply that language (language specific claims are invisible to language-free requests -
   * see 'Language Specific Claims' in the tx ecosystem IG)
   */
  private String findValidationLanguage(ValidationOptions options) {
    if (options == null || !options.hasLanguages()) {
      return null;
    }
    return options.getLanguages().getSource();
  }

  @Override
  public ValidationResult validateCode(ValidationOptions options, String system, String version, String code, String display) {
    assert options != null;
    Coding c = new Coding(system, version, code, display);
    return validateCode(options, c, null);
  }

  @Override
  public ValidationResult validateCode(ValidationOptions options, String system, String version, String code, String display, ValueSet vs) {
    assert options != null;
    Coding c = new Coding(system, version, code, display);
    ValidationResult ret = validateCode(options, "$", c, vs);
    ret.trimPath("$");
    return ret;
  }

  @Override
  public ValidationResult validateCode(ValidationOptions options, String code, ValueSet vs) {
    assert options != null;
    Coding c = new Coding(null, code, null);
    return validateCode(options.withGuessSystem(), c, vs);
  }


  /**
   * When the local check of a code in a batch fails, the code gets the answer validateCode() gives for it, so that
   * the answer is the same whether the code is checked alone or in a batch (#2851). If that fails too, the code
   * still gets an answer - an error - and the rest of the batch carries on
   */
  private ValidationResult batchFallback(ValidationOptions options, Coding coding, ValueSet vs, Exception localFailure) {
    try {
      return validateCode(options, "Coding", coding, vs, null);
    } catch (Exception e) {
      String msg = e.getMessage() != null ? e.getMessage() : localFailure.getMessage() != null ? localFailure.getMessage() : e.getClass().getName();
      ValidationResult res = new ValidationResult(IssueSeverity.ERROR, msg, null).setErrorClass(TerminologyServiceErrorClass.UNKNOWN);
      res.setDiagnostics("Local Error: " + localFailure.getMessage() + ". Then: " + e.getMessage());
      return res;
    }
  }

  @Override
  public void validateCodeBatch(ValidationOptions options, List<? extends CodingValidationRequest> codes, ValueSet vs, boolean notUsed) {
    if (options == null) {
      options = ValidationOptions.defaults();
    }
    // 1st pass: what is in the cache? 
    // 2nd pass: What can we do internally 
    // 3rd pass: hit the server
    for (CodingValidationRequest t : codes) {
      String supplementError = supplementWithCodeSystemUrl(vs, List.of(t.getCoding()));
      if (supplementError != null) {
        t.setResult(supplementWithCodeSystemUrlResult(supplementError));
        continue;
      }
      t.setCacheToken(txCache != null ? txCache.generateValidationToken(options, t.getCoding(), vs, getExpansionParametersForCacheToken()) : null);
      if (t.getCacheToken() != null) {
        Coding coding = t.getCoding();
        txCache.addDefinitions(t.getCacheToken(), () -> definitionsHasher().hash(vs, false, List.of(coding), getExpansionParametersForCacheToken()));
      }
      if (t.getCoding().hasSystem()) {
        codeSystemsUsed.add(t.getCoding().getSystem());
      }
      if (txCache != null) {
        t.setResult(txCache.getValidation(t.getCacheToken()));
        if (t.hasResult()) {
          updateUnsupportedCodeSystems(t.getResult(), t.getCoding(), getCodeKey(t.getCoding()));
        }
      }
    }
    // the codes left for the server whose system isn't known here, with the local warning validateCode() gives
    // if the server doesn't know the system either
    Map<CodingValidationRequest, String> localWarnings = new IdentityHashMap<>();
    boolean toServer = options.isUseServer() && !isNoTerminologyServer();
    // looked up once per system: a batch can hold thousands of codes from one code system that isn't here
    Map<String, Boolean> notCodeSystems = new HashMap<>();
    
    if (options.isUseClient()) {
      for (CodingValidationRequest t : codes) {
        // as validateCode() does, a code from a code system that is only checked on the server isn't checked here. Not
        // with a value set: the batch only sends its url, so those codes are left to batchFallback, which sends all of it
        if (!t.hasResult() && !(toServer && vs == null && ValueSetUtilities.isServerSide(t.getCoding().getSystem()))) {
          Set<String> unknownSystems = new HashSet<>();
          try {
            ValueSetValidator vsc = constructValueSetCheckerSimple(options, vs);
            // without it, a code system that isn't here fails the local check with an NPE, and every code from
            // it goes through batchFallback: a $validate-code each, rather than one batch
            vsc.setUnknownSystems(unknownSystems);
            vsc.setThrowToServer(toServer);
            ValidationResult res = vsc.validateCode("Coding", t.getCoding());
            if (txCache != null) {
              txCache.cacheValidation(t.getCacheToken(), res, TerminologyCache.TRANSIENT);
            }
            t.setResult(res);
          } catch (VSCheckerException e) {
            // with a server to ask, the code is left for the server batch, as validateCode() does; without
            // one, the local error is the answer (#2851)
            if (!toServer) {
              t.setResult(batchFallback(options, t.getCoding(), vs, e));
            } else {
              boolean warning = e.isWarning() || e.getType() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
              List<OperationOutcomeIssueComponent> issues = e.getIssues() == null ? new ArrayList<>() : new ArrayList<>(e.getIssues());
              if (notCodeSystems.computeIfAbsent(t.getCoding().getSystem(), this::isNotACodeSystem)) {
                t.setResult(notACodeSystemResult(warning ? null : e.getMessage(), warning ? e.getMessage() : null, issues));
              } else if (!unknownSystems.isEmpty()) {
                localWarnings.put(t, e.getMessage());
              }
            }
          } catch (Exception e) {
            // anything else - a TerminologyServiceProtectionException (e.g. a required supplement that isn't
            // there), or a local failure - gets the same answer validateCode() gives for the code (#2851)
            t.setResult(batchFallback(options, t.getCoding(), vs, e));
          }
        }
      }
    }

    for (CodingValidationRequest t : codes) {
      if (!t.hasResult()) {
        String codeKey = t.getCoding().hasVersion() ? t.getCoding().getSystem() + "|" + t.getCoding().getVersion() : t.getCoding().getSystem();
        if (!options.isUseServer()) {
          t.setResult(new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, null));
        } else if (terminologyClientManager.isUnsupportedCodeSystem(codeKey) && vs == null && localWarnings.containsKey(t)) {
          t.setResult(unknownCodeSystemWarning(localWarnings.get(t)));
        } else if (terminologyClientManager.isUnsupportedCodeSystem(codeKey)) {
          // the same answer, and the same issue, as the one code path gives for this - see the note
          // there. Without the issue the message lands on the element rather than on the system, and
          // the two read as two different problems with the one coding
          String msg = formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, t.getCoding().getSystem());
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.NOTFOUND);
          iss.getDetails().setText(msg);
          iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-found", null);
          iss.addExpression("Coding.system"); // the path the batch validates its codings at
          t.setResult(new ValidationResult(IssueSeverity.ERROR, msg, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, new ArrayList<>(Collections.singletonList(iss))));
        } else if (noTerminologyServer) {
          t.setResult(new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, t.getCoding().getCode(), t.getCoding().getSystem()), TerminologyServiceErrorClass.NOSERVICE, null));
        }
      }
    }

    if (expansionParameters.get() == null)
      throw new Error(formatMessage(I18nConstants.NO_EXPANSIONPROFILE_PROVIDED));
    // for those that that failed, we try to validate on the server
    Parameters batch = new Parameters();
    Set<String> systems = findRelevantSystems(vs);
    List<CodingValidationRequest> items = new ArrayList<>();
    for (CodingValidationRequest codingValidationRequest : codes) {
      if (!codingValidationRequest.hasResult()) {
        items.add(codingValidationRequest);
        Parameters pIn = constructParameters(options, codingValidationRequest);
        setTerminologyOptions(options, pIn);
        batch.addParameter().setName("validation").setResource(pIn);
        systems.add(codingValidationRequest.getCoding().getSystem());
        findRelevantSystems(systems, codingValidationRequest.getCoding());
      }
    }

    if (items.size() > 0) {
      TerminologyClientContext tc;
      try {
        tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
      } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
        // not cached: the server might answer next time
        for (CodingValidationRequest t : items) {
          t.setResult(new ValidationResult(IssueSeverity.ERROR, e.getMessage(), TerminologyServiceErrorClass.SERVER_ERROR, null));
        }
        return;
      }
      // chooseServer() returns null when no terminology server is configured at all (an empty server
      // list), which is not the same state as noTerminologyServer - answer them the same way
      if (tc == null) {
        for (CodingValidationRequest t : items) {
          t.setResult(new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, t.getCoding().getCode(), t.getCoding().getSystem()), TerminologyServiceErrorClass.NOSERVICE, null));
        }
        return;
      }
      Parameters resp = serverAccess().validateBatch(tc, batch, vs, options, systems, items.size());
      List<ParametersParameterComponent> validations = resp.getParameters("validation");
      for (int i = 0; i < items.size(); i++) {
        CodingValidationRequest requestAtIndex = items.get(i);
        ParametersParameterComponent responseAtIndex = validations.get(i);

        if (responseAtIndex.getResource() instanceof Parameters) {
          txResults().checkBatchResultMatches(tc, requestAtIndex, (Parameters) responseAtIndex.getResource(), i);
          ValidationResult res = processValidationResult((Parameters) responseAtIndex.getResource(), null, tc.getAddress());
          // as validateCode() does: the server isn't asked again in this run about a code system it says it doesn't know
          updateUnsupportedCodeSystems(res, requestAtIndex.getCoding(), getCodeKey(requestAtIndex.getCoding()));
          String localWarning = localWarnings.get(requestAtIndex);
          if (localWarning != null && !res.isOk() && res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED && res.getUnknownSystems() != null && res.getUnknownSystems().contains(getCodeKey(requestAtIndex.getCoding()))) {
            // as validateCode() does: neither this context nor the server knows the code system, and this isn't cached
            requestAtIndex.setResult(unknownCodeSystemWarning(localWarning));
          } else {
            requestAtIndex.setResult(res);
            if (txCache != null) {
              txCache.cacheValidation(requestAtIndex.getCacheToken(), res, TerminologyCache.PERMANENT);
            }
          }
        } else {
          requestAtIndex.setResult(new ValidationResult(IssueSeverity.ERROR, getResponseText(responseAtIndex.getResource()), null).setTxLink(txLog == null ? null : txLog.getLastId()));
        }
      }
    }
  }


  //  @Override
//  public void validateCodeBatchByRef(ValidationOptions options, List<? extends CodingValidationRequest> codes, String vsUrl) {
//    if (options == null) {
//      options = ValidationOptions.defaults();
//    }
//    // 1st pass: what is in the cache?
//    // 2nd pass: What can we do internally
//    // 3rd pass: hit the server
//    for (CodingValidationRequest t : codes) {
//      t.setCacheToken(txCache != null ? txCache.generateValidationToken(options, t.getCoding(), vsUrl, expParameters) : null);
//      if (t.getCoding().hasSystem()) {
//        codeSystemsUsed.add(t.getCoding().getSystem());
//      }
//      if (txCache != null) {
//        t.setResult(txCache.getValidation(t.getCacheToken()));
//      }
//    }
//    ValueSet vs = fetchResource(ValueSet.class, vsUrl);
//    if (options.isUseClient()) {
//      if (vs != null) {
//        for (CodingValidationRequest t : codes) {
//          if (!t.hasResult()) {
//            try {
//              ValueSetValidator vsc = constructValueSetCheckerSimple(options, vs);
//              vsc.setThrowToServer(options.isUseServer() && terminologyClientManager.hasClient());
//              ValidationResult res = vsc.validateCode("Coding", t.getCoding());
//              if (txCache != null) {
//                txCache.cacheValidation(t.getCacheToken(), res, TerminologyCache.TRANSIENT);
//              }
//              t.setResult(res);
//            } catch (Exception e) {
//            }
//          }
//        }
//      }
//    }
//
//    for (CodingValidationRequest t : codes) {
//      if (!t.hasResult()) {
//        String codeKey = t.getCoding().hasVersion() ? t.getCoding().getSystem()+"|"+t.getCoding().getVersion() : t.getCoding().getSystem();
//        if (!options.isUseServer()) {
//         t.setResult(new ValidationResult(IssueSeverity.WARNING,formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, null));
//        } else if (terminologyClientManager.isUnsupportedCodeSystem(codeKey)) {
//          t.setResult(new ValidationResult(IssueSeverity.ERROR,formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, t.getCoding().getSystem()), TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, null));
//        } else if (noTerminologyServer) {
//          t.setResult(new ValidationResult(IssueSeverity.ERROR,formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, t.getCoding().getCode(), t.getCoding().getSystem()), TerminologyServiceErrorClass.NOSERVICE, null));
//        }
//      }
//    }
//
//    if (expParameters == null)
//      throw new Error(formatMessage(I18nConstants.NO_EXPANSIONPROFILE_PROVIDED));
//    // for those that that failed, we try to validate on the server
//    Bundle batch = new Bundle();
//    batch.setType(BundleType.BATCH);
//    Set<String> systems = vs != null ? findRelevantSystems(vs) : new HashSet<>();
//    for (CodingValidationRequest codingValidationRequest : codes) {
//      if (!codingValidationRequest.hasResult()) {
//        Parameters pIn = constructParameters(options, codingValidationRequest, vsUrl);
//        setTerminologyOptions(options, pIn);
//        BundleEntryComponent be = batch.addEntry();
//        be.setResource(pIn);
//        be.getRequest().setMethod(HTTPVerb.POST);
//        if (vsUrl != null) {
//          be.getRequest().setUrl("ValueSet/$validate-code");
//        } else {
//          be.getRequest().setUrl("CodeSystem/$validate-code");
//        }
//        be.setUserData(UserDataNames.TX_REQUEST, codingValidationRequest);
//        systems.add(codingValidationRequest.getCoding().getSystem());
//      }
//    }
//    TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, false);
//
//    if (batch.getEntry().size() > 0) {
//      Bundle resp = processBatch(tc, batch, systems);
//      for (int i = 0; i < batch.getEntry().size(); i++) {
//        CodingValidationRequest t = (CodingValidationRequest) batch.getEntry().get(i).getUserData(UserDataNames.TX_REQUEST);
//        BundleEntryComponent r = resp.getEntry().get(i);
//
//        if (r.getResource() instanceof Parameters) {
//          t.setResult(processValidationResult((Parameters) r.getResource(), vsUrl, tc.getAddress()));
//          if (txCache != null) {
//            txCache.cacheValidation(t.getCacheToken(), t.getResult(), TerminologyCache.PERMANENT);
//          }
//        } else {
//          t.setResult(new ValidationResult(IssueSeverity.ERROR, getResponseText(r.getResource()), null).setTxLink(txLog == null ? null : txLog.getLastId()));
//        }
//      }
//    }
//  }
//
  private String getResponseText(Resource resource) {
    if (resource instanceof OperationOutcome) {
      return OperationOutcomeRenderer.toString((OperationOutcome) resource);
    }
    return "Todo";
  }

  @Override
  public ValidationResult validateCode(ValidationOptions options, Coding code, ValueSet vs) {
    ValidationContextCarrier ctxt = new ValidationContextCarrier();
    return validateCode(options, "Coding", code, vs, ctxt);
  }

  public ValidationResult validateCode(ValidationOptions options, String path, Coding code, ValueSet vs) {
    ValidationContextCarrier ctxt = new ValidationContextCarrier();
    return validateCode(options, path, code, vs, ctxt);
  }

  private final String getCodeKey(Coding code) {
    return code.hasVersion() ? code.getSystem() + "|" + code.getVersion() : code.getSystem();
  }

  @Override
  public ValidationResult validateCode(final ValidationOptions optionsArg, final Coding code, final ValueSet vs, final ValidationContextCarrier ctxt) {
    return validateCode(optionsArg, "Coding", code, vs, ctxt);
  }

  public ValidationResult validateCode(final ValidationOptions optionsArg, String path, final Coding code, final ValueSet vs, final ValidationContextCarrier ctxt) {

    ValidationOptions options = optionsArg != null ? optionsArg : ValidationOptions.defaults();

    if (code.hasSystem()) {
      codeSystemsUsed.add(code.getSystem());
    }

    String supplementError = supplementWithCodeSystemUrl(vs, List.of(code));
    if (supplementError != null) {
      return supplementWithCodeSystemUrlResult(supplementError);
    }
    final CacheToken cacheToken = cachingAllowed && txCache != null ? txCache.generateValidationToken(options, code, vs, getExpansionParametersForCacheToken(), path) : null;
    if (cacheToken != null) {
      txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(vs, false, List.of(code), getExpansionParametersForCacheToken()));
    }
    ValidationResult res = null;
    if (cachingAllowed && txCache != null) {
      res = txCache.getValidation(cacheToken);
    }
    if (res != null) {
      updateUnsupportedCodeSystems(res, code, getCodeKey(code));
      return res;
    }

    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    Set<String> unknownSystems = new HashSet<>();

    String localError = null;
    String localWarning = null;
    TerminologyServiceErrorClass type = TerminologyServiceErrorClass.UNKNOWN;
    if (options.isUseClient()) {
      // ok, first we try to validate locally
      try {
        ValueSetValidator vsc = constructValueSetCheckerSimple(options, vs, ctxt);
        if (vsc.getOpContext() != null) {
          vsc.getOpContext().note("Validate " + code.toString() + " @ " + path + " against " + (vs == null ? "null" : vs.getVersionedUrl()));
        }
        vsc.setUnknownSystems(unknownSystems);
        vsc.setThrowToServer(options.isUseServer() && !isNoTerminologyServer());
        vsc.setExternalSource((CanonicalResource) options.getExternalSource());
        if (!ValueSetUtilities.isServerSide(code.getSystem())) {
          res = vsc.validateCode(path, code.copy(Base.COPY_NOTHING));
          if (txCache != null && cachingAllowed) {
            txCache.cacheValidation(cacheToken, res, TerminologyCache.TRANSIENT);
          }
          return res;
        }
      } catch (VSCheckerException e) {
        if (e.isWarning() || e.getType() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
          localWarning = e.getMessage();
        } else {
          localError = e.getMessage();
        }
        if (e.getIssues() != null) {
          issues.addAll(e.getIssues());
        }
        type = e.getType();
      } catch (TerminologyOperationContext.TerminologyServiceProtectionException e) {
        OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, e.getType());
        iss.getDetails().setText(e.getMessage());
        iss.setDiagnostics(e.getDiagnostics());
        issues.add(iss);
        iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", e.getCode().toCode(), null);
        iss.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(e.getMsgId()));

        return new ValidationResult(IssueSeverity.FATAL, e.getMessage(), e.getError(), issues);
      } catch (Exception e) {
//        e.printStackTrace();!
        localError = e.getMessage();
      }
    }

    if (localError != null && isNoTerminologyServer()) {
      if (unknownSystems.size() > 0) {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, issues).setUnknownSystems(unknownSystems);
      } else if (type == TerminologyServiceErrorClass.INTERNAL_ERROR) {
        return new ValidationResult(IssueSeverity.FATAL, localError, TerminologyServiceErrorClass.INTERNAL_ERROR, issues);
      } else if (TerminologyServiceException.NO_SERVICE_CODE.equals(localError)) {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.NOSERVICE, issues);
      } else {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.UNKNOWN, issues);
      }
    }
    if (localWarning != null && isNoTerminologyServer()) {
      return new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localWarning), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
    }
    if (!options.isUseServer()) {
      if (localWarning != null) {
        return new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localWarning), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
      } else {
        return new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localError), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
      }
    }

    if (options.isUseClient() && (localError != null || localWarning != null)) {
      if (isNotACodeSystem(code.getSystem())) {
        return notACodeSystemResult(localError, localWarning, issues);
      }
    }
    String codeKey = getCodeKey(code);
    if (terminologyClientManager.isUnsupportedCodeSystem(codeKey)) {
      if (vs == null && localWarning != null) {
        // the answer the server gives for a code from a system that neither we nor it know
        return unknownCodeSystemWarning(localWarning);
      }
      // this is the same answer we already got for this code system, so it is reported the same way:
      // against the system, which is the part that could not be resolved, and not against the coding.
      // Without the expression it lands on the element instead, and reads as a second, different problem.
      // The issue severity has to match the result's, or ValidationResult.messageIsInIssues() will not
      // see the message in the issues (it compares severity ordinals) and the CodeableConcept walk in
      // ValueSetValidator adds the message a second time, at the coding. The validator lowers a
      // not-found error to a warning itself, where the binding calls for that
      String msg = formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, code.getSystem());
      OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.NOTFOUND);
      iss.getDetails().setText(msg);
      iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-found", null);
      iss.addExpression(path+".system");
      issues.add(iss);
      return new ValidationResult(IssueSeverity.ERROR, msg, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, issues);
    }

    // if that failed, we try to validate on the server
    if (noTerminologyServer) {
      return new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, code.getCode(), code.getSystem()), TerminologyServiceErrorClass.NOSERVICE, issues);
    }

    Set<String> systems = findRelevantSystems(code, vs);
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      // not cached: the server might answer next time
      ValidationResult failed = new ValidationResult(IssueSeverity.ERROR, e.getMessage(), null).setErrorClass(TerminologyServiceErrorClass.SERVER_ERROR);
      if (localError != null) {
        failed.setDiagnostics("Local Error: " + localError.trim() + ". Server Error: " + e.getMessage());
      }
      return failed;
    }
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, code.getCode(), code.getSystem()), TerminologyServiceErrorClass.NOSERVICE, issues);
    }

    String csumm = cachingAllowed && txCache != null ? txCache.summary(code) : null;
    if (cachingAllowed && txCache != null) {
      txLog("$validate " + csumm + (vs == null ? "" : " for " + txCache.summary(vs)) + " on " + tc.getAddress());
    } else {
      txLog("$validate " + csumm + " before cache exists on " + tc.getAddress());
    }
    try {
      Parameters pIn = constructParameters(options, code);
      res = validateOnServer2(tc, vs, pIn, options, systems);
    } catch (Exception e) {
      res = new ValidationResult(IssueSeverity.ERROR, e.getMessage() == null ? e.getClass().getName() : e.getMessage(), null).setTxLink(txLog == null ? null : txLog.getLastId()).setErrorClass(TerminologyServiceErrorClass.SERVER_ERROR);
    }
    if (!res.isOk() && res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED && (localError != null && !localError.equals(ValueSetValidator.NO_TRY_THE_SERVER))) {
      res = new ValidationResult(IssueSeverity.ERROR, localError, null).setTxLink(txLog == null ? null : txLog.getLastId()).setErrorClass(type);
    }
    if (!res.isOk() && localError != null) {
      res.setDiagnostics("Local Error: " + localError.trim() + ". Server Error: " + res.getMessage());
    } else if (!res.isOk() && res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED && res.getUnknownSystems() != null && res.getUnknownSystems().contains(codeKey) && localWarning != null) {
      // we had some problem evaluating locally, but the server doesn't know the code system, so we'll just go with the local error.
      // This isn't cached, but the server isn't asked about this system again in this run. Only a real answer
      // gets here: a failed request is a SERVER_ERROR
      updateUnsupportedCodeSystems(res, code, codeKey);
      return unknownCodeSystemWarning(localWarning);
    }
    updateUnsupportedCodeSystems(res, code, codeKey);
    if (cachingAllowed && txCache != null) { // we never cache unsupported code systems - we always keep trying (but only once per run)
      txCache.cacheValidation(cacheToken, res, TerminologyCache.PERMANENT);
    }
    return res;
  }


  /**
   * Is the system of a code that failed the local check the url of something other than a code system, such as a value
   * set? Then the server isn't asked, and notACodeSystemResult() is the answer
   */
  private boolean isNotACodeSystem(String system) {
    Resource rt = fetchResource(Resource.class, system, VersionResolutionRules.defaultRule());
    return rt != null && !rt.fhirType().equals("CodeSystem");
  }

  private ValidationResult notACodeSystemResult(String localError, String localWarning, List<OperationOutcomeIssueComponent> issues) {
    if (localWarning != null) {
      return new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localWarning), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
    } else {
      return new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localError), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
    }
  }

  private ValidationResult unknownCodeSystemWarning(String localWarning) {
    ValidationResult res = new ValidationResult(IssueSeverity.WARNING, localWarning, null);
    res.setDiagnostics("Local Warning: " + localWarning.trim() + ". Server Error: " + res.getMessage());
    return res;
  }

  /**
   * ask the terminology system whether parent subsumes child.
   *
   * @return true if it does, false if it doesn't, and null if it's not know whether it does
   */
  public Boolean subsumes(ValidationOptions optionsArg, Coding parent, Coding child) {
    ValidationOptions options = optionsArg != null ? optionsArg : ValidationOptions.defaults();

    if (parent.hasSystem()) {
      codeSystemsUsed.add(parent.getSystem());
    } else {
      return null;
    }
    if (child.hasSystem()) {
      codeSystemsUsed.add(child.getSystem());
    } else {
      return null;
    }

    if (supplementWithCodeSystemUrl(null, List.of(parent, child)) != null) {
      return null; // there's nowhere to say why: validating either of the codes does
    }

    final CacheToken cacheToken = cachingAllowed && txCache != null ? txCache.generateSubsumesToken(options, parent, child, getExpansionParametersForCacheToken()) : null;
    if (cachingAllowed && txCache != null) {
      txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(null, false, List.of(parent, child), getExpansionParametersForCacheToken()));
      Boolean res = txCache.getSubsumes(cacheToken);
      if (res != null) {
        return res;
      }
    }

    if (options.isUseClient()) {
      try {
        SubsumptionOutcome outcome = new TerminologySubsumptionTester(this).subsumes(parent, child);
        Boolean b = outcome == SubsumptionOutcome.EQUIVALENT || outcome == SubsumptionOutcome.SUBSUMES;
        if (txCache != null && cachingAllowed) {
          txCache.cacheSubsumes(cacheToken, b, true);
        }
        return b;
      } catch (SubsumptionException e) {
        // we can't determine subsumption locally (unknown code system, not complete, hierarchy
        // doesn't mean is-a, code not known...) so we ask the server, if there is one
      }
    }

    if (!terminologyClientManager.hasClient() || !options.isUseServer() || terminologyClientManager.isUnsupportedCodeSystem(parent.getSystem()) || terminologyClientManager.isUnsupportedCodeSystem(child.getSystem()) || noTerminologyServer) {
      return null;
    }

    Set<String> systems = new HashSet<>();
    systems.add(parent.getSystem());
    systems.add(child.getSystem());
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(null, systems, false);
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      return null; // as when the server can't answer
    }
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return null;
    }

    txLog("$subsumes " + parent.toString() + " > " + child.toString() + " on " + tc.getAddress());

    try {
      Boolean b = serverAccess().subsumes(tc, parent, child);
      // the server's answer is cached as the local one is: it was asked again every time
      if (b != null && txCache != null && cachingAllowed) {
        txCache.cacheSubsumes(cacheToken, b, true);
      }
      return b;
    } catch (Exception e) {
      // nothing - for now?
    }
    return null;
  }


  // lookupProperties(): what a server said about a concept's properties, or null when it couldn't
  // say, by system|version#code?properties - one request per concept for the life of the context
  private final Map<String, Map<String, List<String>>> propertyLookups = new HashMap<>();

  @Override
  public Map<String, List<String>> lookupProperties(ValidationOptions optionsArg, String system, String version, String code, Set<String> properties) {
    ValidationOptions options = optionsArg != null ? optionsArg : ValidationOptions.defaults();
    if (system == null || code == null || properties == null || properties.isEmpty()) {
      return null;
    }
    String key = system + "|" + (version == null ? "" : version) + "#" + code + "?" + String.join(",", new TreeSet<>(properties));
    synchronized (propertyLookups) {
      if (propertyLookups.containsKey(key)) {
        return propertyLookups.get(key);
      }
    }
    final CacheToken cacheToken = cachingAllowed && txCache != null ? txCache.generateLookupPropertiesToken(system, version, code, properties) : null;
    if (cacheToken != null) {
      TerminologyCache.PropertiesResult cached = txCache.getLookupProperties(cacheToken);
      if (cached != null) {
        // (a cached unknown code has no properties: null)
        synchronized (propertyLookups) {
          propertyLookups.put(key, cached.getProperties());
        }
        return cached.getProperties();
      }
    }
    if (!terminologyClientManager.hasClient() || !options.isUseServer() || terminologyClientManager.isUnsupportedCodeSystem(system) || noTerminologyServer) {
      return null;
    }
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(null, Set.of(system), false);
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      return null; // not remembered in propertyLookups: the server might answer next time
    }
    // chooseServer() returns null when no terminology server is configured at all
    if (tc == null) {
      return null;
    }

    txLog("$lookup " + system + "#" + code + " " + properties + " on " + tc.getAddress());
    Map<String, List<String>> result = null;
    boolean unknown = false;
    try {
      result = serverAccess().lookup(tc, system, version, code, properties);
    } catch (EFhirClientException e) {
      // the server said no: a 4xx is about the request - the code isn't known - and that is an
      // answer; anything else is the server's problem. Except that a 404 can also be about the
      // server's cache (cache-id-unknown: it restarted, or the cache expired), which says nothing
      // about the code, and must not be remembered as if it did
      unknown = e.getCode() >= 400 && e.getCode() < 500 && !TerminologyClientContext.isCacheGone(e);
    } catch (Exception e) {
      // the server couldn't answer
    }
    result = TerminologyCache.PropertiesResult.unmodifiable(result); // every caller gets this one
    // either way, nothing is known about it, and it isn't asked again this session
    synchronized (propertyLookups) {
      propertyLookups.put(key, result);
    }
    // an answer goes in the terminology cache - properties, or that the code isn't known - but not
    // a failure, which may be the server's, not the concept's
    if ((result != null || unknown) && cacheToken != null) {
      txCache.cacheLookupProperties(cacheToken, result, true);
    }
    return result;
  }

  /**
   * The values of the properties asked for, from a $lookup response.
   * public for testing only
   */
  public Map<String, List<String>> processLookupProperties(Parameters pOut, Set<String> properties) {
    Map<String, List<String>> result = new HashMap<>();
    for (ParametersParameterComponent p : pOut.getParameterList()) {
      if ("property".equals(p.getName())) {
        String pcode = null;
        String value = null;
        for (ParametersParameterComponent part : p.getPartList()) {
          if ("code".equals(part.getName()) && part.hasValue()) {
            pcode = part.getValue().primitiveValue();
          } else if ("value".equals(part.getName()) && part.hasValue()) {
            value = part.getValue() instanceof Coding ? ((Coding) part.getValue()).getCode() : part.getValue().primitiveValue();
          }
        }
        if (pcode != null && value != null && properties.contains(pcode)) {
          result.computeIfAbsent(pcode, k -> new ArrayList<>()).add(value);
        }
      } else if ("designation".equals(p.getName()) && properties.contains("designation")) {
        // asked for as "designation": the active designations, as designation:{use code}
        String use = null;
        String value = null;
        boolean active = true;
        for (ParametersParameterComponent part : p.getPartList()) {
          if ("use".equals(part.getName()) && part.getValue() instanceof Coding) {
            use = ((Coding) part.getValue()).getCode();
          } else if ("value".equals(part.getName()) && part.hasValue()) {
            value = part.getValue().primitiveValue();
          } else if ("status".equals(part.getName()) && part.hasValue()) {
            active = !"inactive".equals(part.getValue().primitiveValue());
          }
        }
        if (value != null && active) {
          result.computeIfAbsent("designation:" + (use == null ? "" : use), k -> new ArrayList<>()).add(value);
        }
      }
    }
    return result;
  }

  public Boolean processSubsumesResult(Parameters pOut, String server) {
    for (ParametersParameterComponent p : pOut.getParameterList()) {
      if (p.hasValue()) {
        if (p.getName().equals("outcome")) {
          return Utilities.existsInList(p.getValue().primitiveValue(), "equivalent", "subsumes");
        }
      }
    }
    return null;
  }

  /**
   * public for testing only
   *
   * @param options
   * @return
   */
  public ValueSetExpander constructValueSetExpanderSimple(ValidationOptions options) {
    return new ValueSetExpander(this, new TerminologyOperationContext(this, options, "expansion"));
  }

  /**
   * testing only
   *
   * @param options
   * @param vs
   * @param ctxt
   * @return
   */
  public ValueSetValidator constructValueSetCheckerSimple(ValidationOptions options, ValueSet vs, ValidationContextCarrier ctxt) {
    return new ValueSetValidator(this, new TerminologyOperationContext(this, options, "validation"), options, vs, ctxt, getExpansionParameters(), terminologyClientManager, registry);
  }

  /**
   * public for testing only
   *
   * @param options
   * @param vs
   * @return
   */
  public ValueSetValidator constructValueSetCheckerSimple(ValidationOptions options, ValueSet vs) {
    ValueSetValidator vsv = new ValueSetValidator(this, new TerminologyOperationContext(this, options, "validation"), options, vs, getExpansionParameters(), terminologyClientManager, registry);
    vsv.setExternalSource((CanonicalResource) options.getExternalSource());
    return vsv;
  }

  /**
   * public for testing only (see TxRequestBuilder)
   */
  public Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tcd, ValueSet vs, boolean hierarchical) {
    return txRequests().constructParameters(opCtxt, tcd, vs, hierarchical);
  }

  public Parameters constructParameters(ValidationOptions options, Coding coding) {
    return txRequests().constructParameters(options, coding);
  }

  public Parameters constructParameters(ValidationOptions options, CodeableConcept codeableConcept) {
    return txRequests().constructParameters(options, codeableConcept);
  }

  protected Parameters constructParameters(ValidationOptions options, CodingValidationRequest codingValidationRequest) {
    return txRequests().constructParameters(options, codingValidationRequest);
  }

  private void updateUnsupportedCodeSystems(ValidationResult res, Coding code, String codeKey) {
    // a code with no system has no key: recording that (null) would make every later code with no system - e.g. a
    // code element whose system is inferred from the value set - look like it's from an unsupported code system (#2773)
    if (res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED && code.hasSystem() && !code.hasVersion() && fetchCodeSystem(codeKey, ExtensionUtilities.getVersionResolutionRules(code.getSystemElement())) == null) {
      terminologyClientManager.seeUnsupportedCodeSystem(codeKey);
    }
  }

  private void setTerminologyOptions(ValidationOptions options, Parameters pIn) {
    txRequests().setTerminologyOptions(options, pIn);
  }

  @Override
  public ValidationResult validateCode(ValidationOptions options, CodeableConcept source, ValueSet vs) {
    // The validator fills in what it works out on the codings it's given (a system and version it inferred, marks in
    // their user data), so it works on a copy, as it does for a single Coding: what the caller passed might be frozen,
    // or be in use on another thread. (Not the batch: that works differently at source)
    CodeableConcept code = source.copy(Base.COPY_NOTHING);
    String supplementError = supplementWithCodeSystemUrl(vs, code.getCodingList());
    if (supplementError != null) {
      return supplementWithCodeSystemUrlResult(supplementError);
    }
    CacheToken cacheToken = txCache.generateValidationToken(options, code, vs, getExpansionParametersForCacheToken());
    txCache.addDefinitions(cacheToken, () -> definitionsHasher().hash(vs, false, code.getCodingList(), getExpansionParametersForCacheToken()));
    ValidationResult res = null;
    if (cachingAllowed) {
      res = txCache.getValidation(cacheToken);
      if (res != null) {
        return res;
      }
    }
    for (Coding c : code.getCodingList()) {
      if (c.hasSystem()) {
        codeSystemsUsed.add(c.getSystem());
      }
    }
    Set<String> unknownSystems = new HashSet<>();

    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    TerminologyServiceErrorClass type = null;

    String localError = null;
    String localWarning = null;

    if (options.isUseClient()) {
      // ok, first we try to validate locally
      try {
        ValueSetValidator vsc = constructValueSetCheckerSimple(options, vs);
        vsc.setUnknownSystems(unknownSystems);
        vsc.setThrowToServer(options.isUseServer() && !isNoTerminologyServer());
        res = vsc.validateCode("CodeableConcept", code);
        if (cachingAllowed && res.getErrorClass() != TerminologyServiceErrorClass.SERVER_ERROR) { // the server might answer next time
          txCache.cacheValidation(cacheToken, res, TerminologyCache.TRANSIENT);
        }
        return res;
      } catch (VSCheckerException e) {
        if (e.isWarning()) {
          localWarning = e.getMessage();
        } else {
          localError = e.getMessage();
        }
        if (e.getIssues() != null) {
          issues.addAll(e.getIssues());
        }
        type = e.getType();
      } catch (TerminologyOperationContext.TerminologyServiceProtectionException e) {
        OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, e.getType());
        iss.getDetails().setText(e.getMessage());
        iss.setDiagnostics(e.getDiagnostics());
        iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", e.getCode().toCode(), null);
        iss.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(e.getMsgId()));
        issues.add(iss);
        return new ValidationResult(IssueSeverity.FATAL, e.getMessage(), e.getError(), issues);
      } catch (Exception e) {
//        e.printStackTrace();
        localError = e.getMessage();
      }
    }

    if (localError != null && isNoTerminologyServer()) {
      if (unknownSystems.size() > 0) {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, issues).setUnknownSystems(unknownSystems);
      } else if (type == TerminologyServiceErrorClass.INTERNAL_ERROR) {
        // as for a Coding: the request was refused (a value set that can't be used, say)
        return new ValidationResult(IssueSeverity.FATAL, localError, TerminologyServiceErrorClass.INTERNAL_ERROR, issues);
      } else {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.UNKNOWN, issues);
      }
    }
    if (localWarning != null && isNoTerminologyServer()) {
      return new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localWarning), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
    }

    if (!options.isUseServer()) {
      return new ValidationResult(IssueSeverity.WARNING, "Unable to validate code without using server", TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, null);
    }

    // if that failed, we try to validate on the server
    if (noTerminologyServer) {
      return new ValidationResult(IssueSeverity.ERROR, "Error validating code: running without terminology services", TerminologyServiceErrorClass.NOSERVICE, null);
    }
    Set<String> systems = findRelevantSystems(code, vs);
    TerminologyClientContext tc;
    try {
      tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
    } catch (TerminologyClientManager.CandidateServerUnavailableException e) {
      // not cached: the server might answer next time
      issues.clear();
      OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.EXCEPTION);
      iss.getDetails().setText(e.getMessage());
      issues.add(iss);
      return new ValidationResult(IssueSeverity.ERROR, e.getMessage(), issues).setErrorClass(TerminologyServiceErrorClass.SERVER_ERROR);
    }
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return new ValidationResult(IssueSeverity.ERROR, "Error validating code: running without terminology services", TerminologyServiceErrorClass.NOSERVICE, null);
    }

    txLog("$validate " + txCache.summary(code) + " for " + txCache.summary(vs) + " on " + tc.getAddress());
    try {
      Parameters pIn = constructParameters(options, code);
      res = validateOnServer2(tc, vs, pIn, options, systems);
    } catch (Exception e) {
      issues.clear();
      OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.EXCEPTION);
      iss.getDetails().setText(e.getMessage());
      issues.add(iss);
      res = new ValidationResult(IssueSeverity.ERROR, e.getMessage() == null ? e.getClass().getName() : e.getMessage(), issues).setTxLink(txLog == null ? null : txLog.getLastId()).setErrorClass(TerminologyServiceErrorClass.SERVER_ERROR);
    }
    if (cachingAllowed) {
      txCache.cacheValidation(cacheToken, res, TerminologyCache.PERMANENT);
    }
    return res;
  }

  private Set<String> findRelevantSystems(ValueSet vs) {
    Set<String> set = new HashSet<>();
    if (vs != null) {
      findRelevantSystems(set, vs);
    }
    return set;
  }

  private Set<String> findRelevantSystems(CodeableConcept code, ValueSet vs) {
    Set<String> set = new HashSet<>();
    if (vs != null) {
      findRelevantSystems(set, vs);
    }
    for (Coding c : code.getCodingList()) {
      findRelevantSystems(set, c);
    }
    return set;
  }

  private Set<String> findRelevantSystems(Coding code, ValueSet vs) {
    Set<String> set = new HashSet<>();
    if (vs != null) {
      findRelevantSystems(set, vs);
    }
    if (code != null) {
      findRelevantSystems(set, code);
    }
    return set;
  }

  private void findRelevantSystems(Set<String> set, ValueSet vs) {
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      findRelevantSystems(set, inc);
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      findRelevantSystems(set, inc);
    }
  }

  private void findRelevantSystems(Set<String> set, ConceptSetComponent inc) {
    if (inc.hasSystem()) {
      if (inc.hasVersion()) {
        set.add(inc.getSystem() + "|" + inc.getVersion());
      } else {
        set.add(inc.getSystem());
      }
    }
    for (CanonicalType u : inc.getValueSetList()) {
      ValueSet vs = findTxResource(ValueSet.class, u.getValue(), ExtensionUtilities.getVersionResolutionRules(inc));
      if (vs != null) {
        findRelevantSystems(set, vs);
      } else if (u.getValue() != null && u.getValue().startsWith("http://snomed.info/sct")) {
        set.add("http://snomed.info/sct");
      } else if (u.getValue() != null && u.getValue().startsWith("http://loinc.org")) {
        set.add("http://loinc.org");
      } else {
        set.add(TerminologyClientManager.UNRESOLVED_VALUESET);
      }
    }
  }

  private void findRelevantSystems(Set<String> set, Coding c) {
    if (c.hasSystem()) {
      if (c.hasVersion()) {
        set.add(c.getSystem() + "|" + c.getVersion());
      } else {
        set.add(c.getSystem());
      }
    }
  }

  protected ValidationResult validateOnServer(TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options) throws FHIRException {
    return validateOnServer2(tc, vs, pin, options, null);
  }

  /**
   * public for testing only
   *
   * @param tc
   * @param vs
   * @param pin
   * @param options
   * @param systems
   * @return
   * @throws FHIRException
   */
  public ValidationResult validateOnServer2(TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) throws FHIRException {
    return serverAccess().validate(tc, vs, pin, options, systems);
  }

  /**
   * Public for testing only
   *
   * @param opCtxt
   * @param terminologyClientContext
   * @param vs
   * @param pin
   * @param options
   */
  public void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext terminologyClientContext, ValueSet vs, Parameters pin, ValidationOptions options) {
    addServerValidationParameters(opCtxt, terminologyClientContext, vs, pin, options, null);
  }

  /**
   * Public for testing only (see TxRequestBuilder)
   */
  protected void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext terminologyClientContext, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) {
    txRequests().addServerValidationParameters(opCtxt, terminologyClientContext, vs, pin, options, systems);
  }

  private void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs) {
    txRequests().addDependentResources(opCtxt, tc, pin, vs);
  }

  public void addDependentCodeSystem(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, String sys, Resource src, Element element) {
    txRequests().addDependentCodeSystem(opCtxt, tc, pin, sys, src, element);
  }

  /**
   * the supplements sent with an include that is expanded on a server, so that an answer from the tx cache sees the
   * same ones (see TxRequestBuilder)
   */
  public Set<CodeSystem> getSupplementsSentWith(ConceptSetComponent inc) {
    return txRequests().getSupplementsSentWith(inc);
  }

  /**
   * What a terminology server's answer means (see TxResultInterpreter). Made on first use, not in the constructor,
   * so that it reaches this context through the object it's called on: a Mockito spy is a copy of the context it
   * spies on, and one made in the constructor would format messages in the original's locale. That only works if the
   * spy is made before this is (see txRequests()). It holds no state, so two threads that make one at once do no harm
   */
  private TxResultInterpreter txResults() {
    TxResultInterpreter r = txResults;
    if (r == null) {
      r = new TxResultInterpreter(getModelContext(), this);
      txResults = r;
    }
    return r;
  }

  /**
   * What goes in a request to a terminology server (see TxRequestBuilder). Made on first use, not in the constructor,
   * so that it reaches this context through the object it's called on: a Mockito spy is a copy of the context it
   * spies on, and a builder made in the constructor would reach the original. That only works if the spy is made
   * before the builder is: a spy of a context that has already used it copies the builder, which still reaches the
   * original. It holds no state, so two threads that make one at once do no harm
   */
  private TxRequestBuilder txRequests() {
    TxRequestBuilder b = txRequests;
    if (b == null) {
      b = new TxRequestBuilder(new RequestHost());
      txRequests = b;
    }
    return b;
  }

  /**
   * The requests this context sends to terminology servers (see TerminologyServerAccess). Made on first use, for the
   * same reasons, and with the same limit, as txRequests()
   */
  private TerminologyServerAccess serverAccess() {
    TerminologyServerAccess a = serverAccess;
    if (a == null) {
      a = new TerminologyServerAccess(new ServerHost());
      serverAccess = a;
    }
    return a;
  }

  /**
   * what TerminologyServerAccess reads from this context. The build goes through this context's own methods, as it
   * did before the requests were moved out: they can be overridden (and tests stub constructParameters on a spy)
   */
  private class ServerHost implements TerminologyServerAccess.ITerminologyServerHost {
    @Override
    public ToolingClientLogger getTxLog() {
      return txLog;
    }

    @Override
    public void txLog(String msg) {
      BaseWorkerContext.this.txLog(msg);
    }

    @Override
    public TerminologyClientManager getTerminologyClientManager() {
      return terminologyClientManager;
    }

    @Override
    public Set<String> getCodeSystemsUsed() {
      return codeSystemsUsed;
    }

    @Override
    public String formatMessage(String theMessage, Object... theMessageArguments) {
      return BaseWorkerContext.this.formatMessage(theMessage, theMessageArguments);
    }

    @Override
    public Parameters constructBatchParameters(TerminologyClientContext tc, ValueSet vs, Parameters validations, ValidationOptions options, Set<String> systems) {
      return txRequests().constructBatchParameters(tc, vs, validations, options, systems);
    }

    @Override
    public Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, boolean hierarchical) {
      return BaseWorkerContext.this.constructParameters(opCtxt, tc, vs, hierarchical);
    }

    @Override
    public void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs) {
      BaseWorkerContext.this.addDependentResources(opCtxt, tc, pin, vs);
    }

    @Override
    public void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) {
      BaseWorkerContext.this.addServerValidationParameters(opCtxt, tc, vs, pin, options, systems);
    }

    @Override
    public ValidationResult processValidationResult(Parameters pOut, String vs, String server) {
      return BaseWorkerContext.this.processValidationResult(pOut, vs, server);
    }

    @Override
    public Boolean processSubsumesResult(Parameters pOut, String server) {
      return BaseWorkerContext.this.processSubsumesResult(pOut, server);
    }

    @Override
    public Map<String, List<String>> processLookupProperties(Parameters pOut, Set<String> properties) {
      return BaseWorkerContext.this.processLookupProperties(pOut, properties);
    }
  }

  /** what TxRequestBuilder reads from this context */
  private class RequestHost implements TxRequestBuilder.IRequestHost {
    @Override
    public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules) {
      return BaseWorkerContext.this.fetchResource(class_, uri, rules);
    }

    @Override
    public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference) {
      return BaseWorkerContext.this.fetchResource(class_, uri, rules, version, sourceForReference);
    }

    @Override
    public List<CodeSystem> getSupplements(CodeSystem cs) {
      return supplementsOf(cs);
    }

    @Override
    public List<CodeSystem> getSupplements(String url) {
      return supplementsOf(url);
    }

    @Override
    public Parameters getExpansionParameters() {
      return BaseWorkerContext.this.getExpansionParameters();
    }

    @Override
    public Parameters getExpansionParametersForCacheToken() {
      return BaseWorkerContext.this.getExpansionParametersForCacheToken();
    }

    @Override
    public ILoggingService getLogger() {
      return logger;
    }

    @Override
    public String formatMessage(String theMessage, Object... theMessageArguments) {
      return BaseWorkerContext.this.formatMessage(theMessage, theMessageArguments);
    }
  }

  public ValidationResult processValidationResult(Parameters pOut, String vs, String server) {
    return txResults().processValidationResult(pOut, vs, server, txLog == null ? null : txLog.getLastId());
  }

  // --------------------------------------------------------------------------------------------------------------------------------------------------------


  /**
   * Give this context a terminology cache kept in a folder. Until this (or
   * {@link #initTxCache(TerminologyCache)}) is called, a context has a memory only cache: nothing
   * it learns from a terminology server outlives it, and it doesn't read or write any folder.
   * There is no implicit default folder - see {@link TerminologyCache} and
   * {@link TerminologyCache#defaultFolder(String)}.
   *
   * @param cachePath the folder; null leaves the current cache in place
   */
  public void initTxCache(String cachePath) throws FileNotFoundException, FHIRException, IOException {
    checkNotSealed("terminology cache");
    if (cachePath != null) {
      // a lock of its own: the cache uses nothing from the context but its model context, and saving the cache shouldn't
      // hold up anyone who is looking up a definition
      txCache = new TerminologyCache(new Object(), cachePath, this);
      initTxCache(txCache);
    }
  }

  public void initTxCache(TerminologyCache cache) {
    checkNotSealed("terminology cache");
    txCache = cache;
    terminologyClientManager.setCache(txCache);
  }

  public void clearTSCache(String url) throws Exception {
    txCache.removeCS(url);
  }

  public boolean isCanRunWithoutTerminology() {
    return canRunWithoutTerminology;
  }

  public void setCanRunWithoutTerminology(boolean canRunWithoutTerminology) {
    checkNotSealed("canRunWithoutTerminology");
    this.canRunWithoutTerminology = canRunWithoutTerminology;
  }

  public void setLogger(@Nonnull ILoggingService logger) {
    checkNotSealed("logger");
    this.logger = logger;
    getTxClientManager().setLogger(logger);
  }

  /**
   * Returns a copy of the expansion parameters used by this context. Note that because the return value is a copy, any
   * changes done to it will not be reflected in the context and any changes to the context will likewise not be
   * reflected in the return value after it is returned. If you need to change the expansion parameters, use
   * {@link #setExpansionParameters(Parameters)}.
   *
   * @return a copy of the expansion parameters
   */
  public Parameters getExpansionParameters() {
    final Parameters parameters = expansionParameters.get();
    return parameters == null ? null : parameters.copy(Base.COPY_NOTHING);
  }

  /**
   * The master expansion Parameters with no defensive copy, for read-only use
   * only - specifically cache-token generation, where passing the same stable
   * instance lets {@link org.hl7.fhir.services.terminologies.utilities.TerminologyCache}
   * memoise the serialised form across calls (and avoids a per-call deep copy).
   * The result is frozen. The reference changes whenever the expansion
   * parameters are replaced, which the memo keys off.
   */
  protected Parameters getExpansionParametersForCacheToken() {
    return expansionParameters.get();
  }

  /**
   * Set the expansion parameters. They are frozen: every thread that uses the context reads them, and the tx cache's
   * keys are made from them. To change them, get a copy ({@link #getExpansionParameters()}), change that, and set it.
   *
   * If a locale has been set (see {@link #setLocale(Locale)}), it's the default display language, unless these
   * parameters have a displayLanguage. Then it's a copy of them that is used. They are replaced in one step, display
   * language and all, so this can be done while other threads are using the context
   */
  public void setExpansionParameters(Parameters expansionParameters) {
    Parameters parameters = expansionParameters;
    if (hasChosenLocale() && displayLanguageIsMissing(parameters, getLocale().toLanguageTag())) {
      parameters = withDisplayLanguage(parameters, getLocale().toLanguageTag());
    }
    replaceExpansionParameters(parameters);
  }

  /** the parameters are as they are to be used */
  private void replaceExpansionParameters(Parameters parameters) {
    // the lock, so that if two threads do this at once, the context and the terminology clients end up with the same ones
    lock.writeLock().lock();
    try {
      this.expansionParameters.set(freeze(parameters));
      this.terminologyClientManager.setExpansionParameters(parameters);
      // some of what is worked out from the definitions depends on these too (which version of a profile a reference
      // resolves to), so what has been kept is dropped, as for a change to the definitions
      definitionsChanged();
    } finally {
      lock.writeLock().unlock();
    }
  }

  /** as {@link #setExpansionParameters(Parameters)} */
  public void setExpansionParameters(AtomicReference<Parameters> expansionParameters) {
    setExpansionParameters(expansionParameters.get());
  }

  private Parameters freeze(Parameters parameters) {
    if (parameters != null) {
      // frozen, it can't be given a model context, and it can't be composed without one
      if (parameters.getModelContext() == null) {
        parameters.setModelContext(getModelContext());
      }
      parameters.freeze();
    }
    return parameters;
  }

  @Override
  public boolean isNoTerminologyServer() {
    return noTerminologyServer || !terminologyClientManager.hasClient();
  }

  public void setNoTerminologyServer(boolean noTerminologyServer) {
    this.noTerminologyServer = noTerminologyServer;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    checkNotSealed("name");
    this.name = name;
  }


  /**
   * What answers questions about the types that the context knows. Thread safe (see TypeManager)
   */
  @Override
  public IContextTypeServices typeServices() {
    return typeManager;
  }

  public List<String> getResourceNames(FhirPublication fhirVersion) {
    return getResourceNames();
  }

  @Override
  public List<String> getResourceNames() {
    return typeManager.getResourceNames();
  }

  public Set<String> getResourceNamesAsSet(FhirPublication fhirVersion) {
    return getResourceNamesAsSet();
  }

  @Override
  public Set<String> getResourceNamesAsSet() {
    return typeManager.getResourceNamesAsSet();
  }

  @Override
  public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri, VersionResolutionRules rules) throws FHIRException {
    return fetchResourceWithException(class_, uri, rules, null, null);
  }

  public <T extends Resource> T fetchResourceWithException(String cls, String uri, VersionResolutionRules rules) throws FHIRException {
    return fetchResourceWithExceptionByVersion(cls, uri, rules, null, null);
  }

  public <T extends Resource> T fetchResourceByVersionWithException(Class<T> class_, String uri, VersionResolutionRules rules, String version) throws FHIRException {
    return fetchResourceWithExceptionByVersion(class_, uri, rules, version, null);
  }

  public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference) throws FHIRException {
    return fetchResourceWithExceptionByVersion(class_, uri, rules, version, sourceForReference);
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> T fetchResourceWithExceptionByVersion(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference) throws FHIRException {
    if (uri == null) {
      return null;
    }
    if (uri.startsWith("#")) {
      // a #id is resolved against the resource's contained resources. If the reference is itself
      // inside a contained resource, the id refers to a sibling: contained resources cannot contain
      // others, so look in the container (see UserDataNames.CONTAINER_RESOURCE)
      Resource container = sourceForReference;
      int depth = 0; // the chain is the source and at most its container: bound it, so it can never loop
      while (container != null && depth++ < 2) {
        if (container instanceof DomainResource) {
          for (Resource r : ((DomainResource) container).getContained()) {
            if (r.getClass() == class_ && ("#" + r.getIdBase()).equals(uri)) {
              if (r instanceof CanonicalResource) {
                CanonicalResource cr = (CanonicalResource) r;
                // a contained resource needs a url once it's found. In a frozen container it already has one
                ResourceFreezer.assignContainedUrl(container, cr);
              }
              r.setUserData(UserDataNames.CONTAINED_RESOURCE, true);
              r.setUserData(UserDataNames.CONTAINER_RESOURCE, container);
              return (T) r;
            }
          }
        }
        Object up = container.getUserData(UserDataNames.CONTAINER_RESOURCE);
        container = up instanceof Resource ? (Resource) up : null;
      }
      return null;
    }

    if (QA_CHECK_REFERENCE_SOURCE) {
      // it can be tricky to trace the source of a reference correctly. The code isn't water tight,
      // particularly around snapshot generation. Enable this code to check that the references are 
      // correct (but it's slow)
      if (sourceForReference != null && uri.contains("ValueSet")) {
        if (!ResourceUtilities.hasURL(uri, sourceForReference)) {
          log.warn("Claimed source doesn't have url in it: " + sourceForReference.fhirType() + "/" + sourceForReference.getIdPart() + " -> " + uri);
        }
      }
    }

    List<String> pvlist = new ArrayList<>();
    if (sourceForReference != null && sourceForReference.getSourcePackage() != null && rules != VersionResolutionRules.LATEST) {
      populatePVList(pvlist, sourceForReference.getSourcePackage());
    }

    if (class_ == StructureDefinition.class) {
      uri = ProfileUtilities.sdNs(uri, null);
    }
    Supplier<? extends Resource> found = lookup(class_, uri, version, pvlist);
    return found == null ? null : (T) found.get();
  }

  /**
   * Finds a resource, holding the lock, without loading it: whoever asks the supplier for it loads it, and holds no lock
   *
   * @param uri may have a version and a fragment
   * @param pvlist the packages to prefer (see populatePVList())
   * @return null if there's no such resource
   */
  private Supplier<? extends Resource> lookup(Class<? extends Resource> class_, String uri, String version, List<String> pvlist) throws FHIRException {
    String v = version;
    if (v == null) {
      if (uri.contains("|")) {
        v = uri.substring(uri.lastIndexOf("|") + 1);
        uri = uri.substring(0, uri.lastIndexOf("|"));
      }
    } else {
      assert !uri.contains("|");
    }
    if (uri.contains("#")) {
      uri = uri.substring(0, uri.indexOf("#"));
    }
    lock.readLock().lock();
    try {
      return find(class_, uri, v, pvlist);
    } finally {
      lock.readLock().unlock();
    }
  }

  // holding the lock
  private Supplier<? extends Resource> find(Class<? extends Resource> class_, String uri, String version, List<String> pvlist) throws FHIRException {
    if (class_ == Resource.class || class_ == null) {
      if (structures.has(uri)) {
        return structures.lookupByPackage(uri, version, pvlist);
      }
      if (guides.has(uri)) {
        return guides.lookupByPackage(uri, version, pvlist);
      }
      if (capstmts.has(uri)) {
        return capstmts.lookupByPackage(uri, version, pvlist);
      }
      if (measures.has(uri)) {
        return measures.lookupByPackage(uri, version, pvlist);
      }
      if (libraries.has(uri)) {
        return libraries.lookupByPackage(uri, version, pvlist);
      }
      if (valueSets.has(uri)) {
        return valueSets.lookupByPackage(uri, version, pvlist);
      }
      if (codeSystems.has(uri)) {
        return codeSystems.lookupByPackage(uri, version, pvlist);
      }
      if (systems.has(uri)) {
        return systems.lookupByPackage(uri, version, pvlist);
      }
      if (operations.has(uri)) {
        return operations.lookupByPackage(uri, version, pvlist);
      }
      if (searchParameters.has(uri)) {
        return searchParameters.lookupByPackage(uri, version, pvlist);
      }
      if (plans.has(uri)) {
        return plans.lookupByPackage(uri, version, pvlist);
      }
      if (maps.has(uri)) {
        return maps.lookupByPackage(uri, version, pvlist);
      }
      if (transforms.has(uri)) {
        return transforms.lookupByPackage(uri, version, pvlist);
      }
      if (actors.has(uri)) {
        return actors.lookupByPackage(uri, version, pvlist);
      }
      if (compartments.has(uri)) {
        return compartments.lookupByPackage(uri, version, pvlist);
      }
      if (requirements.has(uri)) {
        return requirements.lookupByPackage(uri, version, pvlist);
      }
      if (questionnaires.has(uri)) {
        return questionnaires.lookupByPackage(uri, version, pvlist);
      }

      List<ResourceProxy> list = new ArrayList<>(getResourcesForUrl(uri));
      return list.isEmpty() ? null : () -> chooseVersion(list, version);
    } else if (class_ == ImplementationGuide.class) {
      return guides.lookupByPackage(uri, version, pvlist);
    } else if (class_ == CapabilityStatement.class) {
      return capstmts.lookupByPackage(uri, version, pvlist);
    } else if (class_ == Measure.class) {
      return measures.lookupByPackage(uri, version, pvlist);
    } else if (class_ == Library.class) {
      return libraries.lookupByPackage(uri, version, pvlist);
    } else if (class_ == StructureDefinition.class) {
      return structures.lookupByPackage(uri, version, pvlist);
    } else if (class_ == StructureMap.class) {
      return transforms.lookupByPackage(uri, version, pvlist);
    } else if (class_ == NamingSystem.class) {
      return systems.lookupByPackage(uri, version, pvlist);
    } else if (class_ == ValueSet.class) {
      return valueSets.lookupByPackage(uri, version, pvlist);
    } else if (class_ == CodeSystem.class) {
      return codeSystems.lookupByPackage(uri, version, pvlist);
    } else if (class_ == ConceptMap.class) {
      return maps.lookupByPackage(uri, version, pvlist);
    } else if (class_ == ActorDefinition.class) {
      return actors.lookupByPackage(uri, version, pvlist);
    } else if (class_ == CompartmentDefinition.class) {
      return compartments.lookupByPackage(uri, version, pvlist);
    } else if (class_ == Requirements.class) {
      return requirements.lookupByPackage(uri, version, pvlist);
    } else if (class_ == PlanDefinition.class) {
      return plans.lookupByPackage(uri, version, pvlist);
    } else if (class_ == OperationDefinition.class) {
      return operations.lookup(uri, version);
    } else if (class_ == Questionnaire.class) {
      return questionnaires.lookupByPackage(uri, version, pvlist);
    } else if (class_ == SearchParameter.class) {
      return searchParameters.lookupByPackage(uri, version, pvlist);
    }
    if (supportedCodeSystems.containsKey(uri)) {
      return null;
    }
    throw new FHIRException(formatMessage(I18nConstants.NOT_DONE_YET_CANT_FETCH_, uri));
  }

  /** the one with the version (or the most recently added, if there's no version) of the resources with a url. Loads them */
  private Resource chooseVersion(List<ResourceProxy> list, String version) {
    for (ResourceProxy r : list) {
      Resource resource = r.getResource();
      if (version == null) {
        return resource;
      }
      if (resource instanceof CanonicalResource && version.equals(((CanonicalResource) resource).getVersion())) {
        return resource;
      }
      if (version.equals(resource.getMeta().getVersionId())) {
        return resource;
      }
    }
    return null;
  }

  private void populatePVList(List<String> pvlist, PackageInformation sourcePackage) {
    pvlist.add(sourcePackage.getVID());
    List<String> toadd = new ArrayList<>();
    do {
      toadd.clear();
      for (String s : pvlist) {
        PackageInformation pi = packages.get(s);
        if (pi != null) {
          for (String v : pi.getDependencies()) {
            if (!pvlist.contains(v) && !toadd.contains(v)) {
              toadd.add(v);
            }
          }
        }
      }
      pvlist.addAll(toadd);
    } while (toadd.size() > 0);
  }

  public PackageInformation getPackageForUrl(String uri) {
    if (uri == null) {
      return null;
    }
    uri = ProfileUtilities.sdNs(uri, null);

    lock.readLock().lock();
    try {

      String version = null;
      if (uri.contains("|")) {
        version = uri.substring(uri.lastIndexOf("|") + 1);
        uri = uri.substring(0, uri.lastIndexOf("|"));
      }
      if (uri.contains("#")) {
        uri = uri.substring(0, uri.indexOf("#"));
      }
      if (structures.has(uri)) {
        return structures.getPackageInfo(uri, version);
      }
      if (guides.has(uri)) {
        return guides.getPackageInfo(uri, version);
      }
      if (capstmts.has(uri)) {
        return capstmts.getPackageInfo(uri, version);
      }
      if (measures.has(uri)) {
        return measures.getPackageInfo(uri, version);
      }
      if (libraries.has(uri)) {
        return libraries.getPackageInfo(uri, version);
      }
      if (valueSets.has(uri)) {
        return valueSets.getPackageInfo(uri, version);
      }
      if (codeSystems.has(uri)) {
        return codeSystems.getPackageInfo(uri, version);
      }
      if (operations.has(uri)) {
        return operations.getPackageInfo(uri, version);
      }
      if (searchParameters.has(uri)) {
        return searchParameters.getPackageInfo(uri, version);
      }
      if (plans.has(uri)) {
        return plans.getPackageInfo(uri, version);
      }
      if (maps.has(uri)) {
        return maps.getPackageInfo(uri, version);
      }
      if (transforms.has(uri)) {
        return transforms.getPackageInfo(uri, version);
      }
      if (actors.has(uri)) {
        return actors.getPackageInfo(uri, version);
      }
      if (compartments.has(uri)) {
        return compartments.getPackageInfo(uri, version);
      }
      if (requirements.has(uri)) {
        return requirements.getPackageInfo(uri, version);
      }
      if (questionnaires.has(uri)) {
        return questionnaires.getPackageInfo(uri, version);
      }
      return null;
    } finally {
      lock.readLock().unlock();
    }
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> T fetchResourceWithExceptionByVersion(String cls, String uri, VersionResolutionRules rules, String version, CanonicalResource source) throws FHIRException {
    if (uri == null) {
      return null;
    }

    if ("StructureDefinition".equals(cls)) {
      uri = ProfileUtilities.sdNs(uri, null);
    }
    if (version == null) {
      if (uri.contains("|")) {
        version = uri.substring(uri.lastIndexOf("|") + 1);
        uri = uri.substring(0, uri.lastIndexOf("|"));
      }
    } else {
      boolean b = !uri.contains("|");
      assert b;
    }
    if (uri.contains("#")) {
      uri = uri.substring(0, uri.indexOf("#"));
    }
    Supplier<? extends Resource> found;
    lock.readLock().lock();
    try {
      found = find(cls, uri, version);
    } finally {
      lock.readLock().unlock();
    }
    return found == null ? null : (T) found.get(); // loaded, if it has to be, once the lock has been let go of
  }

  // holding the lock
  private Supplier<? extends Resource> find(String cls, String uri, String version) throws FHIRException {
    if (cls == null || "Resource".equals(cls)) {
      if (structures.has(uri)) {
        return structures.lookup(uri, version);
      }
      if (guides.has(uri)) {
        return guides.lookup(uri, version);
      }
      if (capstmts.has(uri)) {
        return capstmts.lookup(uri, version);
      }
      if (measures.has(uri)) {
        return measures.lookup(uri, version);
      }
      if (libraries.has(uri)) {
        return libraries.lookup(uri, version);
      }
      if (valueSets.has(uri)) {
        return valueSets.lookup(uri, version);
      }
      if (codeSystems.has(uri)) {
        return codeSystems.lookup(uri, version);
      }
      if (operations.has(uri)) {
        return operations.lookup(uri, version);
      }
      if (searchParameters.has(uri)) {
        return searchParameters.lookup(uri, version);
      }
      if (plans.has(uri)) {
        return plans.lookup(uri, version);
      }
      if (maps.has(uri)) {
        return maps.lookup(uri, version);
      }
      if (transforms.has(uri)) {
        return transforms.lookup(uri, version);
      }
      if (actors.has(uri)) {
        return actors.lookup(uri, version);
      }
      if (compartments.has(uri)) {
        return compartments.lookup(uri, version);
      }
      if (requirements.has(uri)) {
        return requirements.lookup(uri, version);
      }
      if (questionnaires.has(uri)) {
        return questionnaires.lookup(uri, version);
      }
      List<ResourceProxy> list = getResourcesForUrl(uri);
      if (!list.isEmpty()) {
        return list.get(0)::getResource;
      }
    } else if ("ImplementationGuide".equals(cls)) {
      return guides.lookup(uri, version);
    } else if ("CapabilityStatement".equals(cls)) {
      return capstmts.lookup(uri, version);
    } else if ("Measure".equals(cls)) {
      return measures.lookup(uri, version);
    } else if ("Library".equals(cls)) {
      return libraries.lookup(uri, version);
    } else if ("StructureDefinition".equals(cls)) {
      return structures.lookup(uri, version);
    } else if ("StructureMap".equals(cls)) {
      return transforms.lookup(uri, version);
    } else if ("Requirements".equals(cls)) {
      return requirements.lookup(uri, version);
    } else if ("ActorDefinition".equals(cls)) {
      return actors.lookup(uri, version);
    } else if ("CompartmentDefinition".equals(cls)) {
      return compartments.lookup(uri, version);
    } else if ("ValueSet".equals(cls)) {
      return valueSets.lookup(uri, version);
    } else if ("CodeSystem".equals(cls)) {
      return codeSystems.lookup(uri, version);
    } else if ("NamingSystem".equals(cls)) {
      return systems.lookup(uri, version);
    } else if ("ConceptMap".equals(cls)) {
      return maps.lookup(uri, version);
    } else if ("PlanDefinition".equals(cls)) {
      return plans.lookup(uri, version);
    } else if ("OperationDefinition".equals(cls)) {
      return operations.lookup(uri, version);
    } else if ("Questionnaire".equals(cls)) {
      return questionnaires.lookup(uri, version);
    } else if ("SearchParameter".equals(cls)) {
      return searchParameters.lookup(uri, version);
    }
    if (cls == null) {
      return null;
    }
    if (supportedCodeSystems.containsKey(uri)) {
      return null;
    }
    throw new FHIRException(formatMessage(I18nConstants.NOT_DONE_YET_CANT_FETCH_, uri));
  }

  public <T extends Resource> List<T> fetchResourcesByType(Class<T> class_, FhirPublication fhirVersion) {
    return fetchResourcesByType(class_);
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> List<T> fetchResourcesByType(Class<T> class_) {

    List<T> res = new ArrayList<>();

    if (class_ == Resource.class || class_ == ValueSet.class) {
      if (!isAllowedToIterateTerminologyResources()) {
        // what's going on here?
        // it's not unusual to have >50k ValueSets in context. Iterating all of
        // them will cause every one of them to loaded through the lazy loading infrastructure. This
        // can consume upwards of 10GB of RAM.
        //
        // By default, the context won't let you do that. If you do want to do it, and take the performance hit, then
        // setAllowedToIterateTerminologyResources(true);
        throw new Error("This context is configured to not allow Iterating ValueSet resources due to performance concerns");
      }
    }
    List<Supplier<? extends List<? extends Resource>>> found = new ArrayList<>();
    lock.readLock().lock();
    try {

      if (class_ == Resource.class || class_ == DomainResource.class || class_ == CanonicalResource.class || class_ == null) {
        found.add(structures.lookupList());
        found.add(guides.lookupList());
        found.add(capstmts.lookupList());
        found.add(measures.lookupList());
        found.add(libraries.lookupList());
        found.add(valueSets.lookupList());
        found.add(codeSystems.lookupList());
        found.add(operations.lookupList());
        found.add(searchParameters.lookupList());
        found.add(plans.lookupList());
        found.add(maps.lookupList());
        found.add(transforms.lookupList());
        found.add(questionnaires.lookupList());
        found.add(systems.lookupList());
        found.add(actors.lookupList());
        found.add(compartments.lookupList());
        found.add(requirements.lookupList());
      } else if (class_ == ImplementationGuide.class) {
        found.add(guides.lookupList());
      } else if (class_ == CapabilityStatement.class) {
        found.add(capstmts.lookupList());
      } else if (class_ == Measure.class) {
        found.add(measures.lookupList());
      } else if (class_ == Library.class) {
        found.add(libraries.lookupList());
      } else if (class_ == StructureDefinition.class) {
        found.add(structures.lookupList());
      } else if (class_ == StructureMap.class) {
        found.add(transforms.lookupList());
      } else if (class_ == ValueSet.class) {
        found.add(valueSets.lookupList());
      } else if (class_ == CodeSystem.class) {
        found.add(codeSystems.lookupList());
      } else if (class_ == NamingSystem.class) {
        found.add(systems.lookupList());
      } else if (class_ == ActorDefinition.class) {
        found.add(actors.lookupList());
      } else if (class_ == CompartmentDefinition.class) {
        found.add(compartments.lookupList());
      } else if (class_ == Requirements.class) {
        found.add(requirements.lookupList());
      } else if (class_ == ConceptMap.class) {
        found.add(maps.lookupList());
      } else if (class_ == PlanDefinition.class) {
        found.add(plans.lookupList());
      } else if (class_ == OperationDefinition.class) {
        found.add(operations.lookupList());
      } else if (class_ == Questionnaire.class) {
        found.add(questionnaires.lookupList());
      } else if (class_ == SearchParameter.class) {
        found.add(searchParameters.lookupList());
      }
    } finally {
      lock.readLock().unlock();
    }
    for (Supplier<? extends List<? extends Resource>> list : found) { // loading what isn't loaded, holding no lock
      res.addAll((List<T>) list.get());
    }
    return res;
  }

  @Override
  public List<StructureDefinition> fetchSpecializations() {
    List<StructureDefinition> res = new ArrayList<>();
    // the same resources in the same order as structures.getList(), but a definition that the package
    // index says is a constraint isn't loaded just to find that out. This has to give the same result
    // as filtering fetchResourcesByType(StructureDefinition.class), so keep the two in step
    for (CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr : lookup(structures::entries)) {
      if (!"constraint".equals(cr.getDerivation())) {
        StructureDefinition sd = cr.getResource();
        if (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) {
          res.add(sd);
        }
      }
    }
    return res;
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> List<T> fetchResourceVersionsByTypeAndUrl(Class<T> class_, String url) {

    List<T> res = new ArrayList<>();

    List<Supplier<? extends List<? extends Resource>>> found = new ArrayList<>();
    lock.readLock().lock();
    try {

      if (class_ == Resource.class || class_ == DomainResource.class || class_ == CanonicalResource.class || class_ == null) {
        found.add(structures.lookupVersionList(url));
        found.add(guides.lookupVersionList(url));
        found.add(capstmts.lookupVersionList(url));
        found.add(measures.lookupVersionList(url));
        found.add(libraries.lookupVersionList(url));
        found.add(valueSets.lookupVersionList(url));
        found.add(codeSystems.lookupVersionList(url));
        found.add(operations.lookupVersionList(url));
        found.add(searchParameters.lookupVersionList(url));
        found.add(plans.lookupVersionList(url));
        found.add(maps.lookupVersionList(url));
        found.add(transforms.lookupVersionList(url));
        found.add(questionnaires.lookupVersionList(url));
        found.add(systems.lookupVersionList(url));
        found.add(actors.lookupVersionList(url));
        found.add(compartments.lookupVersionList(url));
        found.add(requirements.lookupVersionList(url));
      } else if (class_ == ImplementationGuide.class) {
        found.add(guides.lookupVersionList(url));
      } else if (class_ == CapabilityStatement.class) {
        found.add(capstmts.lookupVersionList(url));
      } else if (class_ == Measure.class) {
        found.add(measures.lookupVersionList(url));
      } else if (class_ == Library.class) {
        found.add(libraries.lookupVersionList(url));
      } else if (class_ == StructureDefinition.class) {
        found.add(structures.lookupVersionList(url));
      } else if (class_ == StructureMap.class) {
        found.add(transforms.lookupVersionList(url));
      } else if (class_ == ValueSet.class) {
        found.add(valueSets.lookupVersionList(url));
      } else if (class_ == CodeSystem.class) {
        found.add(codeSystems.lookupVersionList(url));
      } else if (class_ == NamingSystem.class) {
        found.add(systems.lookupVersionList(url));
      } else if (class_ == ActorDefinition.class) {
        found.add(actors.lookupVersionList(url));
      } else if (class_ == CompartmentDefinition.class) {
        found.add(compartments.lookupVersionList(url));
      } else if (class_ == Requirements.class) {
        found.add(requirements.lookupVersionList(url));
      } else if (class_ == ConceptMap.class) {
        found.add(maps.lookupVersionList(url));
      } else if (class_ == PlanDefinition.class) {
        found.add(plans.lookupVersionList(url));
      } else if (class_ == OperationDefinition.class) {
        found.add(operations.lookupVersionList(url));
      } else if (class_ == Questionnaire.class) {
        found.add(questionnaires.lookupVersionList(url));
      } else if (class_ == SearchParameter.class) {
        found.add(searchParameters.lookupVersionList(url));
      }
    } finally {
      lock.readLock().unlock();
    }
    for (Supplier<? extends List<? extends Resource>> list : found) { // loading what isn't loaded, holding no lock
      res.addAll((List<T>) list.get());
    }
    return res;
  }

  protected IWorkerContextManager.IPackageLoadingTracker packageTracker;
  private boolean forPublication;
  private boolean cachingAllowed = true;
  // the load failures that have been logged (see fetchFailed()), so that each is logged once
  private final Set<String> loadFailuresLogged = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /**
   * fetchResource() doesn't throw when the definition is known but can't be loaded (say, a file in a package that
   * can't be parsed): the failure is logged once, with the name of the file, and the definition is treated as not
   * found. Any other exception is not expected, and still ends as an Error
   */
  private <T extends Resource> T fetchFailed(String uri, FHIRException e) {
    if (e.getCause() == null) {
      throw new Error(e);
    }
    if (loadFailuresLogged.add(e.getMessage())) {
      log.error("The definition " + uri + " can't be loaded, and is treated as not found: " + e.getMessage());
    }
    return null;
  }

  /**
   * A structure definition that is returned has its snapshot, if the context can generate one (see
   * setSnapshotGenerator()). If that fails, it's logged, and the definition is returned without one
   */
  @Override
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference) {
    T resource;
    try {
      resource = fetchResourceWithException(class_, uri, rules, version, sourceForReference);
    } catch (FHIRException e) {
      return fetchFailed(uri, e);
    }
    if (resource instanceof StructureDefinition) {
      StructureDefinition structureDefinition = (StructureDefinition)resource;
      generateSnapshot(structureDefinition, "4");
    }
    return resource;
  }

  /**
   * A structure definition that is returned has its snapshot, if the context can generate one (see
   * setSnapshotGenerator()). If that fails, it's logged, and the definition is returned without one.
   * fetchResourceRaw() is the same without the snapshot
   */
  @Override
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules) {
    T r = fetchResourceNoSnapshot(class_, uri, rules);
    if (r instanceof StructureDefinition) {
      StructureDefinition p = (StructureDefinition)r;
      try {
        fillOutSnapshot(p);
      } catch (Exception e) {
        // not sure what to do in this case?
        log.error("Unable to generate snapshot @3 for "+uri+": "+e.getMessage());
        logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
      }
    }
    return r;
  }

  /**
   * As fetchResource(), but a structure definition is returned as it is, whether or not it has a snapshot
   */
  @Override
  public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri, VersionResolutionRules rules) {
    return fetchResourceNoSnapshot(class_, uri, rules);
  }

  // not something a subclass can override: fetchResource() and fetchResourceRaw() must not end up calling each other
  private <T extends Resource> T fetchResourceNoSnapshot(Class<T> class_, String uri, VersionResolutionRules rules) {
    try {
      return fetchResourceWithException(class_, uri, rules, null, null);
    } catch (FHIRException e) {
      return fetchFailed(uri, e);
    }
  }

  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version) {
    try {
      return fetchResourceWithExceptionByVersion(class_, uri, rules, version, null);
    } catch (FHIRException e) {
      return fetchFailed(uri, e);
    }
  }

  /**
   * Thread safe: the lookup (fetchResourceWithExceptionByVersion) finds the resource under the lock, and loads it, if
   * it isn't loaded, outside it. (A '#id' reference is resolved against the contained resources of the source
   * without the lock, but that only reads the resource and writes user data, which is thread safe)
   */
  @Override
  public <T extends Resource> boolean hasResource(Class<T> class_, String uri) {
    try {
      return fetchResourceWithException(class_, uri, VersionResolutionRules.defaultRule()) != null;
    } catch (Exception e) {
      return false;
    }
  }

  public <T extends Resource> boolean hasResource(String cls, String uri) {
    try {
      return fetchResourceWithException(cls, uri, VersionResolutionRules.defaultRule()) != null;
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * a boolean twin of fetchResourceWithExceptionByVersion(String, ...), mirroring its resolution order but
   * never resolving the resource. That method ends in CanonicalResourceManager.get(), which for a lazily
   * loaded resource reads, parses and version-converts the file, so using it to ask merely whether something
   * is registered - all hasResourceVersion() ever wanted - materialised a resource on every call. Any change
   * to the resolution order there has to be mirrored here.
   *
   * Two deliberate differences, neither visible to a caller that only wants the boolean: where the fetch
   * would throw NOT_DONE_YET_CANT_FETCH_ this returns false, and a resource that is registered but fails to
   * parse counts as present here, where the fetch would have thrown and been read as absent.
   */
  public boolean checkResourceExists(String cls, String uri, VersionResolutionRules rules) {
    return checkResourceExistsByVersion(cls, uri, rules, null);
  }

  public boolean checkResourceExistsByVersion(String cls, String uri, VersionResolutionRules rules, String version) {
    if (uri == null) {
      return false;
    }
    if ("StructureDefinition".equals(cls)) {
      uri = ProfileUtilities.sdNs(uri, null);
    }
    lock.readLock().lock();
    try {
      if (version == null) {
        if (uri.contains("|")) {
          version = uri.substring(uri.lastIndexOf("|") + 1);
          uri = uri.substring(0, uri.lastIndexOf("|"));
        }
      }
      if (uri.contains("#")) {
        uri = uri.substring(0, uri.indexOf("#"));
      }
      if (cls == null || "Resource".equals(cls)) {
        if (structures.has(uri)) {
          return structures.exists(uri, version);
        }
        if (guides.has(uri)) {
          return guides.exists(uri, version);
        }
        if (capstmts.has(uri)) {
          return capstmts.exists(uri, version);
        }
        if (measures.has(uri)) {
          return measures.exists(uri, version);
        }
        if (libraries.has(uri)) {
          return libraries.exists(uri, version);
        }
        if (valueSets.has(uri)) {
          return valueSets.exists(uri, version);
        }
        if (codeSystems.has(uri)) {
          return codeSystems.exists(uri, version);
        }
        if (operations.has(uri)) {
          return operations.exists(uri, version);
        }
        if (searchParameters.has(uri)) {
          return searchParameters.exists(uri, version);
        }
        if (plans.has(uri)) {
          return plans.exists(uri, version);
        }
        if (maps.has(uri)) {
          return maps.exists(uri, version);
        }
        if (transforms.has(uri)) {
          return transforms.exists(uri, version);
        }
        if (actors.has(uri)) {
          return actors.exists(uri, version);
        }
        if (compartments.has(uri)) {
          return compartments.exists(uri, version);
        }
        if (requirements.has(uri)) {
          return requirements.exists(uri, version);
        }
        if (questionnaires.has(uri)) {
          return questionnaires.exists(uri, version);
        }
        if (!getResourcesForUrl(uri).isEmpty()) {
          return true;
        }
      } else if ("ImplementationGuide".equals(cls)) {
        return guides.exists(uri, version);
      } else if ("CapabilityStatement".equals(cls)) {
        return capstmts.exists(uri, version);
      } else if ("Measure".equals(cls)) {
        return measures.exists(uri, version);
      } else if ("Library".equals(cls)) {
        return libraries.exists(uri, version);
      } else if ("StructureDefinition".equals(cls)) {
        return structures.exists(uri, version);
      } else if ("StructureMap".equals(cls)) {
        return transforms.exists(uri, version);
      } else if ("Requirements".equals(cls)) {
        return requirements.exists(uri, version);
      } else if ("ActorDefinition".equals(cls)) {
        return actors.exists(uri, version);
      } else if ("CompartmentDefinition".equals(cls)) {
        return compartments.exists(uri, version);
      } else if ("ValueSet".equals(cls)) {
        return valueSets.exists(uri, version);
      } else if ("CodeSystem".equals(cls)) {
        return codeSystems.exists(uri, version);
      } else if ("NamingSystem".equals(cls)) {
        return systems.exists(uri, version);
      } else if ("ConceptMap".equals(cls)) {
        return maps.exists(uri, version);
      } else if ("PlanDefinition".equals(cls)) {
        return plans.exists(uri, version);
      } else if ("OperationDefinition".equals(cls)) {
        return operations.exists(uri, version);
      } else if ("Questionnaire".equals(cls)) {
        return questionnaires.exists(uri, version);
      } else if ("SearchParameter".equals(cls)) {
        return searchParameters.exists(uri, version);
      }
      if ("CodeSystem".equals(cls) && codeSystems.has(uri)) {
        return codeSystems.exists(uri, version);
      }
      if ("ValueSet".equals(cls) && valueSets.has(uri)) {
        return valueSets.exists(uri, version);
      }
      if ("Questionnaire".equals(cls)) {
        return questionnaires.exists(uri, version);
      }
      return false;
    } finally {
      lock.readLock().unlock();
    }
  }

  public <T extends Resource> boolean hasResourceVersion(Class<T> class_, String uri, String version) {
    try {
      return fetchResourceWithExceptionByVersion(class_, uri, VersionResolutionRules.defaultRule(), version, null) != null;
    } catch (Exception e) {
      return false;
    }
  }

  public <T extends Resource> boolean hasResourceVersion(String cls, String uri, String version) {
    try {
      return checkResourceExistsByVersion(cls, uri, VersionResolutionRules.defaultRule(), version);
    } catch (Exception e) {
      return false;
    }
  }

  public <T extends Resource> boolean hasResource(Class<T> class_, String uri, String version, Resource sourceForReference) {
    try {
      return fetchResourceWithExceptionByVersion(class_, uri, VersionResolutionRules.defaultRule(), version, sourceForReference) != null;
    } catch (Exception e) {
      return false;
    }
  }

  public <T extends Resource> boolean hasResource(Class<T> class_, String uri, Resource sourceOfReference) {
    try {
      return fetchResourceWithExceptionByVersion(class_, uri, VersionResolutionRules.defaultRule(), version, null) != null;
    } catch (Exception e) {
      return false;
    }
  }

  public void dropResource(Resource r) throws FHIRException {
    dropResource(r.fhirType(), r.getId());
  }

  public void dropResource(String fhirType, String id) {
    lock.writeLock().lock();
    try {
      definitionsChanged();
      // there might be more than one resource with this id (different versions), and they can have different urls
      if (id != null) {
        unindex(fhirType, id);
        oidServices.drop(fhirType, id);
      }

      if (fhirType.equals("StructureDefinition")) {
        structures.drop(id); // the type manager hears of it from the manager
      } else if (fhirType.equals("ImplementationGuide")) {
        guides.drop(id);
      } else if (fhirType.equals("CapabilityStatement")) {
        capstmts.drop(id);
      } else if (fhirType.equals("Measure")) {
        measures.drop(id);
      } else if (fhirType.equals("Library")) {
        libraries.drop(id);
      } else if (fhirType.equals("ValueSet")) {
        valueSets.drop(id);
      } else if (fhirType.equals("CodeSystem")) {
        codeSystems.drop(id);
      } else if (fhirType.equals("OperationDefinition")) {
        operations.drop(id);
      } else if (fhirType.equals("Questionnaire")) {
        questionnaires.drop(id);
      } else if (fhirType.equals("ConceptMap")) {
        maps.drop(id);
      } else if (fhirType.equals("StructureMap")) {
        transforms.drop(id);
      } else if (fhirType.equals("NamingSystem")) {
        systems.drop(id);
      } else if (fhirType.equals("ActorDefinition")) {
        actors.drop(id);
      } else if (fhirType.equals("CompartmentDefinition")) {
        compartments.drop(id);
      } else if (fhirType.equals("Requirements")) {
        requirements.drop(id);
      }
    } finally {
      lock.writeLock().unlock();
    }
  }


  public List<StructureDefinition> listStructures() {
    return lookup(structures::lookupList).get();
  }

  public List<ValueSet> listValueSets() {
    return lookup(valueSets::lookupList).get();
  }

  public List<CodeSystem> listCodeSystems() {
    return lookup(codeSystems::lookupList).get();
  }

  public StructureDefinition getStructure(String code) {
    Supplier<StructureDefinition> found = lookup(() -> structures.lookup(code, null));
    return found == null ? null : found.get();
  }

  @Override
  public ILoggingService getLogger() {
    return logger;
  }


  public StructureDefinition fetchTypeDefinition(String typeName, FhirPublication fhirVersion) {
    return fetchTypeDefinition(typeName);
  }

  @Override
  public StructureDefinition fetchTypeDefinition(String typeName) {
    if (Utilities.isAbsoluteUrl(typeName)) {
      StructureDefinition res = fetchResource(StructureDefinition.class, typeName, VersionResolutionRules.defaultRule());
      if (res != null) {
        return res;
      }
    }
    // thread safety: the type manager is thread safe, and reading it doesn't wait for the lock. Snapshots have to be
    // generated before multi-threaded use starts (see Thread Safety in the README), so that is normally a no-op
    StructureDefinition structureDefinition = typeManager.fetchTypeDefinition(typeName);
    generateSnapshot(structureDefinition, "5");
    return structureDefinition;
  }

  @Override
  public StructureDefinition fetchTypeDefinitionRaw(String typeName) {
    if (Utilities.isAbsoluteUrl(typeName)) {
      StructureDefinition res = fetchResourceRaw(StructureDefinition.class, typeName, VersionResolutionRules.defaultRule());
      if (res != null) {
        return res;
      }
    }
    return typeManager.fetchTypeDefinition(typeName);
  }

  void generateSnapshot(StructureDefinition structureDefinition, String breadcrumb) {
    // a frozen definition has whatever snapshot it's going to have (see seal())
    if (structureDefinition != null && !structureDefinition.isFrozen() && !structureDefinition.isGeneratedSnapshot()) {
      if (structureDefinition.isGeneratingSnapshot()) {
        throw new FHIRException("Attempt to fetch the profile " + structureDefinition.getVersionedUrl() + " while generating the snapshot for it");
      }
      try {

        // logger.logDebugMessage(LogCategory.GENERATE,"Generating snapshot for "+ structureDefinition.getVersionedUrl());

        // structureDefinition.setGeneratingSnapshot(true);
        try {
          fillOutSnapshot(structureDefinition);
        } finally {
          //structureDefinition.setGeneratingSnapshot(false);
        }
      } catch (Exception e) {
        // not sure what to do in this case?
        log.error("Unable to generate snapshot in @" + breadcrumb + " for " + structureDefinition.getVersionedUrl() + ": " + e.getMessage());
        logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
      }
    }
  }

  @Override
  public List<StructureDefinition> fetchTypeDefinitions(String typeName) {
    return typeManager.getDefinitions(typeName);
  }

  public boolean isPrimitiveType(String type) {
    return typeManager.isPrimitive(type);
  }

  public boolean isDataType(String type) {
    return typeManager.isDataType(type);
  }

  public boolean isTlogging() {
    return tlogging;
  }

  public void setTlogging(boolean tlogging) {
    checkNotSealed("tlogging");
    this.tlogging = tlogging;
  }

  public UcumService getUcumService() {
    return ucumService;
  }

  public void setUcumService(UcumService ucumService) {
    checkNotSealed("ucumService");
    this.ucumService = ucumService;
  }

  public String getLinkForUrl(String corePath, String url) {
    if (url == null) {
      return null;
    }

    if (codeSystems.has(url)) {
      return codeSystems.get(url).getWebPath();
    }

    if (valueSets.has(url)) {
      return valueSets.get(url).getWebPath();
    }

    if (maps.has(url)) {
      return maps.get(url).getWebPath();
    }

    if (transforms.has(url)) {
      return transforms.get(url).getWebPath();
    }

    if (actors.has(url)) {
      return actors.get(url).getWebPath();
    }
    if (compartments.has(url)) {
      return compartments.get(url).getWebPath();
    }

    if (requirements.has(url)) {
      return requirements.get(url).getWebPath();
    }

    if (structures.has(url)) {
      return structures.get(url).getWebPath();
    }

    if (guides.has(url)) {
      return guides.get(url).getWebPath();
    }

    if (capstmts.has(url)) {
      return capstmts.get(url).getWebPath();
    }

    if (measures.has(url)) {
      return measures.get(url).getWebPath();
    }

    if (libraries.has(url)) {
      return libraries.get(url).getWebPath();
    }

    if (searchParameters.has(url)) {
      return searchParameters.get(url).getWebPath();
    }

    if (questionnaires.has(url)) {
      return questionnaires.get(url).getWebPath();
    }

    if (operations.has(url)) {
      return operations.get(url).getWebPath();
    }

    if (plans.has(url)) {
      return plans.get(url).getWebPath();
    }

    if (url.equals("http://loinc.org")) {
      return corePath + "loinc.html";
    }
    if (url.equals("http://unitsofmeasure.org")) {
      return corePath + "ucum.html";
    }
    if (url.equals("http://snomed.info/sct")) {
      return corePath + "snomed.html";
    }
    return null;
  }

  public List<ImplementationGuide> allImplementationGuides() {
    List<ImplementationGuide> res = new ArrayList<>();
    guides.listAll(res);
    return res;
  }

  /**
   * Adds a binary, or replaces the one that has the name. Thread safe
   */
  protected void addBinary(String name, IByteProvider provider) {
    synchronized (binaries) {
      binaries.put(name, provider);
    }
  }

  /**
   * Adds all the binaries that another context has
   */
  protected void addBinaries(BaseWorkerContext other) {
    Map<String, IByteProvider> copy;
    synchronized (other.binaries) {
      copy = new HashMap<>(other.binaries);
    }
    synchronized (binaries) {
      binaries.putAll(copy);
    }
  }

  /**
   * Thread safe
   *
   * @return the names of the binaries, as they are now: a copy, that can't be changed and doesn't change
   */
  @Override
  public Set<String> getBinaryKeysAsSet() {
    synchronized (binaries) {
      return Collections.unmodifiableSet(new HashSet<>(binaries.keySet()));
    }
  }

  /**
   * Thread safe
   */
  @Override
  public boolean hasBinaryKey(String binaryKey) {
    synchronized (binaries) {
      return binaries.containsKey(binaryKey);
    }
  }

  /**
   * Thread safe. The content is read without holding up anything else that wants a binary
   */
  @Override
  public byte[] getBinaryForKey(String binaryKey) {
    IByteProvider bp;
    synchronized (binaries) {
      bp = binaries.get(binaryKey);
    }
    try {
      return bp == null ? null : bp.bytes();
    } catch (Exception e) {
      throw new FHIRException(e);
    }
  }

  public void finishLoading(boolean genSnapshots) {
    if (!hasResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/Base")) {
      cacheResource(ProfileUtilities.makeBaseDefinition(version));
    }
    new CoreVersionPinner(this).pinCoreVersions(listCodeSystems(), listValueSets(), listStructures());
    if (genSnapshots) {
      for (StructureDefinition sd : listStructures()) {
        try {
          if (sd.getSnapshot().isEmpty()) {
            fillOutSnapshot(sd);
            //          new XmlParser().setOutputStyle(OutputStyle.PRETTY).compose(ManagedFileAccess.outStream(Utilities.path("[tmp]", "snapshot", tail(sd.getUrl())+".xml")), sd);
          }
        } catch (Exception e) {
          log.error("Unable to generate snapshot @1 for " + tail(sd.getUrl()) + " from " + tail(sd.getBaseDefinition()) + " because " + e.getMessage());
          logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
        }
      }
    }

    codeSystems.setVersion(version);
    valueSets.setVersion(version);
    maps.setVersion(version);
    transforms.setVersion(version);
    structures.setVersion(version);
    typeManager.reload();
    measures.setVersion(version);
    libraries.setVersion(version);
    guides.setVersion(version);
    capstmts.setVersion(version);
    searchParameters.setVersion(version);
    questionnaires.setVersion(version);
    operations.setVersion(version);
    plans.setVersion(version);
    systems.setVersion(version);
    actors.setVersion(version);
    compartments.setVersion(version);
    requirements.setVersion(version);
  }

  protected String tail(String url) {
    if (Utilities.noString(url)) {
      return "noname";
    }
    if (url.contains("/")) {
      return url.substring(url.lastIndexOf("/") + 1);
    }
    return url;
  }

  public TerminologyClientManager getTxClientManager() {
    return terminologyClientManager;
  }

  public TimeTracker clock() {
    return clock;
  }

  /**
   * A count of the structure definitions by what has happened to them so far: loaded or not, looked up or not, and
   * where their snapshot came from. Doesn't load anything
   */
  public StructureDefinitionCensus structureDefinitionCensus() {
    StructureDefinitionCensus census = new StructureDefinitionCensus();
    for (CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr : lookup(structures::entries)) {
      census.see(cr);
    }
    return census;
  }

  public int countAllCaches() {
    return codeSystems.size() + valueSets.size() + maps.size() + transforms.size() + structures.size() + measures.size() + libraries.size() +
      guides.size() + capstmts.size() + searchParameters.size() + questionnaires.size() + operations.size() + plans.size() +
      systems.size() + actors.size() + compartments.size() + requirements.size();
  }

  /** the code systems used so far: a copy, so that it can be read while other threads validate */
  public Set<String> getCodeSystemsUsed() {
    synchronized (codeSystemsUsed) {
      return new HashSet<>(codeSystemsUsed);
    }
  }

  public IWorkerContextManager.ICanonicalResourceLocator getLocator() {
    return locator;
  }

  public void setLocator(IWorkerContextManager.ICanonicalResourceLocator locator) {
    checkNotSealed("locator");
    this.locator = locator;
  }

  public String getUserAgent() {
    return userAgent;
  }

  protected void setUserAgent(String userAgent) {
    checkNotSealed("userAgent");
    this.userAgent = userAgent;
    terminologyClientManager.setUserAgent(userAgent);
  }


  public IWorkerContextManager.IPackageLoadingTracker getPackageTracker() {
    return packageTracker;
  }

  public IWorkerContext setPackageTracker(IWorkerContextManager.IPackageLoadingTracker packageTracker) {
    checkNotSealed("packageTracker");
    this.packageTracker = packageTracker;
    return this;
  }

  public PEBuilder getProfiledElementBuilder(PEElementPropertiesPolicy elementProps, boolean fixedProps) {
    // TODO Auto-generated method stub
    return new PEBuilder(this, elementProps, fixedProps);
  }

  public boolean isForPublication() {
    return forPublication;
  }

  public void setForPublication(boolean value) {
    checkNotSealed("forPublication");
    forPublication = value;
  }

  public boolean isCachingAllowed() {
    return cachingAllowed;
  }

  public void setCachingAllowed(boolean cachingAllowed) {
    checkNotSealed("cachingAllowed");
    this.cachingAllowed = cachingAllowed;
  }

  /**
   * Lets go of what the context holds for terminology (the terminology cache, and the caches on the terminology
   * servers) and the binaries. The definitions stay: they can still be fetched afterwards, but nothing that needs
   * terminology can be done.
   *
   * This is for shutting down, and it reaches further than this context. A copy of a context shares the terminology
   * cache of the context it was copied from (see copy()), so unloading any one of them unloads the cache for all of
   * them: the context it was copied from, and every other copy, can't do anything that uses the cache afterwards
   * (TerminologyCache throws an IllegalStateException). That is intended. So this is not how to let go of one copy
   * while the others are still in use - just stop using that one - and it must not be called while another thread is
   * using this context, or one that shares its cache
   */
  public void unload() {

    codeSystems.unload();
    valueSets.unload();
    maps.unload();
    transforms.unload();
    structures.unload();
    typeManager.unload();
    measures.unload();
    libraries.unload();
    guides.unload();
    capstmts.unload();
    searchParameters.unload();
    questionnaires.unload();
    operations.unload();
    plans.unload();
    actors.unload();
    compartments.unload();
    requirements.unload();
    systems.unload();

    synchronized (binaries) {
      binaries.clear();
    }
    txCache.unload();
    // release any server-side terminology caches we started (best-effort)
    if (terminologyClientManager != null) {
      terminologyClientManager.shutdown();
    }
  }

  /**
   * Registers a value set or code system that findTxResource fetched from a server, and returns the one to use. There
   * is no lock across the fetch (it is a network call), so another thread may have fetched the same one and
   * registered it meanwhile: then that one stays, and is the answer, and this one is dropped. Registering it again
   * would make a duplicate, which a context that doesn't allow them refuses
   */
  private <T extends CanonicalResource> T registerFetched(Class<T> class_, T r) {
    Supplier<? extends Resource> existing;
    lock.writeLock().lock();
    try {
      existing = lookup(class_, r.getUrl(), r.getVersion(), Collections.emptyList());
      if (existing == null) {
        return cacheFrozen(r);
      }
    } finally {
      lock.writeLock().unlock();
    }
    try {
      return class_.cast(existing.get());
    } catch (FHIRException e) {
      fetchFailed(r.getUrl(), e);
      return cacheFrozen(r); // the one that's here can't be loaded, which is the same as not having it
    }
  }

  private <T extends CanonicalResource> T cacheFrozen(T r) {
    lock.writeLock().lock();
    try {
      cacheResource(r);
      // frozen before the lock is released, since then any thread can get it. Not before it is registered: that gives it
      // an id if it hasn't got one
      ResourceFreezer.freeze(r, getModelContext());
      return r;
    } finally {
      lock.writeLock().unlock();
    }
  }

  private <T extends Resource> T doFindTxResource(Class<T> class_, String canonical, VersionResolutionRules rules) {
    if (canonical == null || canonical.startsWith("#")) {
      // a reference to a contained resource (#id) is resolved in the resource that makes it, by whoever has that
      // resource: it's not a canonical url, and a terminology server can't know anything about it
      return null;
    }
    // well, we haven't found it locally. We're going look it up
    if (class_ == ValueSet.class) {
      ValueSet ivs = new ImplicitValueSets(getExpansionParameters()).generateImplicitValueSet(canonical);
      if (ivs != null) {
        return (T) ivs;
      }
      TerminologyCache.SourcedValueSet svs = null;
      boolean cached = txCache.hasValueSet(canonical);
      if (cached) {
        svs = txCache.getValueSet(canonical);
      } else {
        svs = terminologyClientManager.findValueSetOnServer(canonical);
      }
      if (svs != null) {
        String web = ExtensionUtilities.readStringExtension(svs.getVs(), ExtensionDefinitions.EXT_WEB_SOURCE_OLD, ExtensionDefinitions.EXT_WEB_SOURCE_NEW);
        if (web == null) {
          web = Utilities.pathURL(svs.getServer(), "ValueSet", svs.getVs().getIdBase());
        }
        svs.getVs().setWebPath(web);
        svs.getVs().setUserData(UserDataNames.render_external_link, svs.getServer()); // so we can render it differently
      }
      ValueSet vs = svs == null ? null : registerFetched(ValueSet.class, svs.getVs());
      if (!cached) {
        // once it is registered: a thread that finds it in the cache then finds it here
        txCache.cacheValueSet(canonical, svs, !terminologyClientManager.lookupFailed(canonical));
      }
      return (T) vs;
    } else if (class_ == CodeSystem.class) {
      TerminologyCache.SourcedCodeSystem scs = null;
      boolean cached = txCache.hasCodeSystem(canonical);
      if (cached) {
        scs = txCache.getCodeSystem(canonical);
      } else {
        scs = terminologyClientManager.findCodeSystemOnServer(canonical);
      }
      if (scs != null) {
        String web = ExtensionUtilities.readStringExtension(scs.getCs(), ExtensionDefinitions.EXT_WEB_SOURCE_OLD, ExtensionDefinitions.EXT_WEB_SOURCE_NEW);
        if (web == null) {
          web = Utilities.pathURL(scs.getServer(), "CodeSystem", scs.getCs().getIdBase());
        }
        scs.getCs().setWebPath(web);
        scs.getCs().setUserData(UserDataNames.render_external_link, scs.getServer()); // so we can render it differently
        scs.getCs().setUserData(UserDataNames.tx_from_server, scs.getServer()); // so it isn't sent back to a server as a tx-resource
      }
      CodeSystem cs = scs == null ? null : registerFetched(CodeSystem.class, scs.getCs());
      if (!cached) {
        txCache.cacheCodeSystem(canonical, scs, !terminologyClientManager.lookupFailed(canonical));
      }
      return (T) cs;
    } else if (class_ == Resource.class) {
      Resource res = findTxResource(CodeSystem.class, canonical, rules);
      if (res == null) {
        res = findTxResource(ValueSet.class, canonical, rules);
      }
      return (T) res;
    } else {
      return null;
    }
  }

  public <T extends Resource> T findTxResource(Class<T> class_, String canonical, VersionResolutionRules rules, String version, Resource sourceOfReference) {
    if (canonical == null) {
      return null;
    }
    T result = fetchResource(class_, canonical, rules, version, sourceOfReference);
    if (result == null) {
      result = doFindTxResource(class_, version == null ? canonical : canonical + "|" + version, rules);
    }
    return result;
  }

  public <T extends Resource> T findTxResource(Class<T> class_, String canonical, VersionResolutionRules rules) {
    if (canonical == null) {
      return null;
    }
    T result = fetchResource(class_, canonical, rules);
    if (result == null) {
      result = doFindTxResource(class_, canonical, rules);
    }
    return result;
  }

  public <T extends Resource> T findTxResource(Class<T> class_, String canonical, VersionResolutionRules rules, String version) {
    if (canonical == null) {
      return null;
    }
    T result = fetchResource(class_, canonical, rules, version);
    if (result == null) {
      result = doFindTxResource(class_, version == null ? canonical : canonical + "|" + version, rules);
    }
    return result;
  }

  @Override
  public <T extends Resource> List<T> fetchResourceVersions(Class<T> class_, String uri) {
    List<T> res = new ArrayList<>();
    if (uri != null && !uri.startsWith("#")) {
      if (class_ == StructureDefinition.class) {
        uri = ProfileUtilities.sdNs(uri, null);
      }
      if (uri.contains("|")) {
        throw new Error("at fetchResourceVersions, but a version is found in the uri - should not happen ('" + uri + "')");
      }
      if (uri.contains("#")) {
        uri = uri.substring(0, uri.indexOf("#"));
      }
      List<ResourceProxy> byUrl = new ArrayList<>();
      Supplier<? extends List<? extends Resource>> found = null;
      lock.readLock().lock();
      try {
        if (class_ == Resource.class || class_ == null) {
          byUrl.addAll(getResourcesForUrl(uri));
        }
        if (class_ == ImplementationGuide.class || class_ == Resource.class || class_ == null) {
          found = guides.lookupForUrl(uri);
        } else if (class_ == CapabilityStatement.class) {
          found = capstmts.lookupForUrl(uri);
        } else if (class_ == Measure.class) {
          found = measures.lookupForUrl(uri);
        } else if (class_ == Library.class) {
          found = libraries.lookupForUrl(uri);
        } else if (class_ == StructureDefinition.class) {
          found = structures.lookupForUrl(uri);
        } else if (class_ == StructureMap.class) {
          found = transforms.lookupForUrl(uri);
        } else if (class_ == NamingSystem.class) {
          found = systems.lookupForUrl(uri);
        } else if (class_ == ValueSet.class) {
          found = valueSets.lookupForUrl(uri);
        } else if (class_ == CodeSystem.class) {
          found = codeSystems.lookupForUrl(uri);
        } else if (class_ == ConceptMap.class) {
          found = maps.lookupForUrl(uri);
        } else if (class_ == ActorDefinition.class) {
          found = actors.lookupForUrl(uri);
        } else if (class_ == CompartmentDefinition.class) {
          found = compartments.lookupForUrl(uri);
        } else if (class_ == Requirements.class) {
          found = requirements.lookupForUrl(uri);
        } else if (class_ == PlanDefinition.class) {
          found = plans.lookupForUrl(uri);
        } else if (class_ == OperationDefinition.class) {
          found = operations.lookupForUrl(uri);
        } else if (class_ == Questionnaire.class) {
          found = questionnaires.lookupForUrl(uri);
        } else if (class_ == SearchParameter.class) {
          found = searchParameters.lookupForUrl(uri);
        }
      } finally {
        lock.readLock().unlock();
      }
      // holding no lock: this loads what isn't loaded
      for (ResourceProxy r : byUrl) {
        if (uri.equals(r.getUrl())) {
          res.add((T) r.getResource());
        }
      }
      if (found != null) {
        for (Resource cr : found.get()) {
          // for Resource (or no class), allResourcesByUrl has already given the guides: not a second time
          if (res.stream().noneMatch(x -> x == cr)) {
            res.add((T) cr);
          }
        }
      }
    }
    return res;
  }

  /**
   * The locale of a context is the language of its messages, and the default display language of what it asks a
   * terminology server. Once the context is sealed it's shared, and its locale can't be changed: setting it to what it
   * already is does nothing, and anything else is an error
   */
  public void setLocale(Locale locale) {
    if (sealed) {
      Locale current = getLocale(); // never null once sealed: see seal()
      if (!Objects.equals(current, locale)) {
        throw new IllegalStateException("The locale of a context can't be changed once it's sealed (it is " + current + ", and can't be set to " + locale + ")");
      }
      // The expansion parameters have the display language already (see setExpansionParameters()), if the locale was
      // chosen before the context was sealed. If it was the system's, they don't until someone asks for it, here. So
      // this looks, and changes them only if it has to
      if (current != null && displayLanguageIsMissing(expansionParameters.get(), current.toLanguageTag())) {
        lock.writeLock().lock(); // so that it's not the ones that another thread has just replaced that are added to
        try {
          replaceExpansionParameters(withDisplayLanguage(expansionParameters.get(), current.toLanguageTag()));
        } finally {
          lock.writeLock().unlock();
        }
      }
      return;
    }
    if (locale != null && "und".equals(locale.toLanguageTag())) {
      throw new FHIRException("The locale " + locale.toString() + " is not valid");
    }
    super.setLocale(locale);
    if (locale != null && expansionParameters.get() != null) {
      replaceExpansionParameters(withDisplayLanguage(expansionParameters.get(), locale.toLanguageTag()));
    }
  }

  /**
   * @return whether the parameters need the display language to be added, or changed: see withDisplayLanguage()
   */
  private boolean displayLanguageIsMissing(Parameters p, String languageTag) {
    if (p == null) {
      return false;
    }
    for (ParametersParameterComponent pp : p.getParameterList()) {
      if ("displayLanguage".equals(pp.getName())) {
        // one that was set by the user is left alone
        return pp.hasUserData(UserDataNames.auto_added_parameter) && !(pp.hasValue() && languageTag.equals(pp.getValue().primitiveValue()));
      }
    }
    for (ParametersParameterComponent pp : p.getParameterList()) {
      if ("defaultDisplayLanguage".equals(pp.getName())) {
        return !(pp.hasUserData(UserDataNames.auto_added_parameter) && pp.hasValue() && languageTag.equals(pp.getValue().primitiveValue()));
      }
    }
    return true;
  }

  /**
   * @return a copy of the parameters with this display language, unless the user has set one
   */
  private Parameters withDisplayLanguage(Parameters parameters, String languageTag) {
    /*
    If displayLanguage is an existing parameter, we check to see if it was added automatically or explicitly set by
    the user

      * If it was added automatically, we update it to the new locale
      * If it was set by the user, we do not update it.

    In both cases, we are done.
    */

    Parameters newExpansionParameters = copyWithUserData(parameters);

    int displayLanguageCount = 0;
    for (ParametersParameterComponent expParameter : newExpansionParameters.getParameterList()) {
      if ("displayLanguage".equals(expParameter.getName())) {
        if (expParameter.hasUserData(UserDataNames.auto_added_parameter)) {
          expParameter.setValue(new CodeType(languageTag));
        }
        displayLanguageCount++;
      }
    }
    if (displayLanguageCount > 1) {
      throw new FHIRException("Multiple displayLanguage parameters found");
    }
    if (displayLanguageCount == 1) {
      return newExpansionParameters;
    }

    // There is no displayLanguage parameter so we are free to add a "defaultDisplayLanguage" instead.

    int defaultDisplayLanguageCount = 0;
    for (ParametersParameterComponent expansionParameter : newExpansionParameters.getParameterList()) {
      if ("defaultDisplayLanguage".equals(expansionParameter.getName())) {
        expansionParameter.setValue(new CodeType(languageTag));
        expansionParameter.setUserData(UserDataNames.auto_added_parameter, true);
        defaultDisplayLanguageCount++;
      }
    }
    if (defaultDisplayLanguageCount > 1) {
      throw new FHIRException("Multiple defaultDisplayLanguage parameters found");
    }
    if (defaultDisplayLanguageCount == 0) {
      ParametersParameterComponent p = newExpansionParameters.addParameter();
      p.setName("defaultDisplayLanguage");
      p.setValue(new CodeType(languageTag));
      p.setUserData(UserDataNames.auto_added_parameter, true);
    }
    return newExpansionParameters;
  }

  private static Parameters copyWithUserData(Parameters parameters) {
    Parameters newExpansionParameters = new Parameters();
    // Copy all existing parameters include userData (not usually included in copyies)
    if (parameters != null) {
      for (ParametersParameterComponent expParameter : parameters.getParameterList()) {
        ParametersParameterComponent copy = newExpansionParameters.addParameter();
        expParameter.copyValues(copy, Base.COPY_DATA);
        copy.copyUserData(expParameter);
      }
    }
    return newExpansionParameters;
  }

  @Override
  public OperationOutcome validateTxResource(ValidationOptions options, Resource resource) {
    if (resource instanceof ValueSet) {
      ValueSet vs = (ValueSet) resource;
      Set<String> systems = findRelevantSystems(vs);
      TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, false);
      if (tc == null) {
        throw new FHIRException(formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
      }
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        codeSystemsUsed.add(inc.getSystem());
      }
      for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
        codeSystemsUsed.add(inc.getSystem());
      }

      txLog("$validate ValueSet on " + tc.getAddress());
      return serverAccess().validateTxResource(tc, vs);
    }
    return null;
  }




  public String txCacheReport() {
    return txCache.getReport();
  }


  public static boolean isAllowedToIterateTerminologyResources() {
    return allowedToIterateTerminologyResources;
  }

  public static void setAllowedToIterateTerminologyResources(boolean allowedToIterateTerminologyResources) {
    BaseWorkerContext.allowedToIterateTerminologyResources = allowedToIterateTerminologyResources;
  }

  /**
   * @deprecated ContextUtilities is deprecated (see why there). The context doesn't have one any more
   * @return a new one each time
   */
  @Deprecated
  public ContextUtilities getCutils() {
    return new ContextUtilities(this);
  }

  /**
   * @deprecated the suppressed mappings are a setting of the snapshot generator: see setSnapshotGenerator() and
   *   SnapshotGenerator. This replaces the generator with one that has them, if the generator is a SnapshotGenerator
   */
  @Deprecated
  public void setSuppressedMappings(List<String> suppressedMappings) {
    ISnapshotGenerator generator = getSnapshotGenerator();
    if (generator instanceof SnapshotGenerator) {
      SnapshotGenerator sg = (SnapshotGenerator) generator;
      setSnapshotGenerator(new SnapshotGenerator(suppressedMappings, sg.getLocalFileNames(), sg.getTargetPageSets()));
    }
  }

  /**
   * @deprecated see setSuppressedMappings()
   */
  @Deprecated
  public List<String> getSuppressedMappings() {
    ISnapshotGenerator generator = getSnapshotGenerator();
    return generator instanceof SnapshotGenerator ? ((SnapshotGenerator) generator).getSuppressedMappings() : new ArrayList<>();
  }

  @Override
  public IOIDServices oidServices() {
    return oidServices;
  }

  public IWorkerContextManager getManager() {
    return this;
  }

  public long getDefinitionsVersion() {
    return definitionsVersion;
  }

  private void definitionsChanged() {
    lock.writeLock().lock();
    try {
      definitionsVersion++;
      analyses.clear();
    } finally {
      lock.writeLock().unlock();
    }
  }

  @Override
  public boolean canStoreAnalysis() {
    return true;
  }

  /**
   * @deprecated see IWorkerContext
   */
  @Override
  @Deprecated(forRemoval = true)
  public void storeAnalysis(Class className, Object analysis) {
    if (analysis == null) {
      analyses.remove(className.getName());
    } else {
      analyses.put(className.getName(), analysis);
    }
  }

  @Override
  public void storeAnalysis(Class className, Object analysis, long startingDefinitionsVersion) {
    if (analysis == null) {
      analyses.remove(className.getName());
    } else if (definitionsVersion == startingDefinitionsVersion) {
      analyses.put(className.getName(), analysis);
      if (definitionsVersion != startingDefinitionsVersion) {
        // the definitions changed while it was being stored, and the change's clear may have come first
        analyses.remove(className.getName(), analysis);
      }
    }
  }

  public Object retrieveAnalysis(Class className) {
    return analyses.get(className.getName());
  }

  /**
   * testing only
   *
   * @param txLog
   */
  public void setTxLog(ToolingClientLogger txLog) {
  }


  /**
   * @return what generates the snapshots for the definitions in this context that don't have one. null if nothing does
   */
  @Override
  public ISnapshotGenerator getSnapshotGenerator() {
    return snapshotGenerator;
  }

  /**
   * Provide what generates the snapshots for the definitions in this context that don't have one. A context starts with
   * a SnapshotGenerator with no settings. The generator is shared with the copies made of this context from here on, so
   * it must not keep anything between calls, and it must work in the context it's passed
   *
   * @param generator the generator, or null, and then no snapshots are generated: definitions have what they came with
   */
  @Override
  public void setSnapshotGenerator(ISnapshotGenerator generator) {
    this.snapshotGenerator = generator;
  }

  /**
   * generate the snapshot for a definition that hasn't got one, if there's something to generate it with
   */
  protected void fillOutSnapshot(StructureDefinition sd) {
    ISnapshotGenerator generator = snapshotGenerator;
    if (generator != null) {
      generator.generateSnapshot(this, sd);
    }
  }

  /**
   * Connect to a terminology server. ecosystemUrl is the ecosystem coordination server
   * (tx-reg) consulted to route requests to other servers - typically
   * FhirSettings.getTxEcosystem() - or null to use the one server for everything
   */
  public void connectToTSServer(ITerminologyClientFactoryN factory, org.hl7.fhir.services.client.ITerminologyClientN client, String ecosystemUrl) {
    checkNotSealed("terminology server");
    terminologyClientManager.setFactory(factory);
    if (txLog == null) {
      txLog = client.getLogger();
    }
    try {
      terminologyClientManager.setMasterClient(client, ecosystemUrl);
      txLog("Connect to "+client.getAddress());
    } catch (Exception e) {
      if (canRunWithoutTerminology) {
        noTerminologyServer = true;
        logger.logMessage("==============!! Running without terminology server !! ==============");
        if (terminologyClientManager.getMasterClient() != null) {
          logger.logMessage("txServer = "+ terminologyClientManager.getMasterClient().getId());
          logger.logMessage("Error = "+e.getMessage()+"");
        }
        logger.logMessage("=====================================================================");
      } else {
        e.printStackTrace();
        throw new TerminologyServiceException(e);
      }
    }      
  }
  
  /**
   * Connect to a terminology server. ecosystemUrl is the ecosystem coordination server
   * (tx-reg) consulted to route requests to other servers - typically
   * FhirSettings.getTxEcosystem() - or null to use the one server for everything
   */
  public void connectToTSServer(ITerminologyClientFactoryN factory, String address, String software, String log, String ecosystemUrl) {
    checkNotSealed("terminology server");
    try {
      terminologyClientManager.setFactory(factory);
      if (log != null) {
        if (log.endsWith(".htm") || log.endsWith(".html")) {
          txLog = new HTMLClientLogger(log);
        } else if (log.endsWith(".txt") || log.endsWith(".log")) {
          txLog = new TextClientLogger(log);
        } else {
          throw new IllegalArgumentException("Unknown extension for text file logging: \"" + log + "\" expected: .html, .htm, .txt or .log");
        }
      }
      org.hl7.fhir.services.client.ITerminologyClientN client = factory.makeClientN(this.getModelContext(),"tx-server", ManagedWebAccess.makeSecureRef(address), software, txLog);
      // txFactory.makeClient("Tx-Server", txServer, "fhir/publisher", null)
//      terminologyClientManager.setLogger(txLog);
//      terminologyClientManager.setUserAgent(userAgent);
      connectToTSServer(factory, client, ecosystemUrl);
      
    } catch (Exception e) {
      e.printStackTrace();
      throw new FHIRException(formatMessage(canNoTS ? I18nConstants.UNABLE_TO_CONNECT_TO_TERMINOLOGY_SERVER_USE_PARAMETER_TX_NA_TUN_RUN_WITHOUT_USING_TERMINOLOGY_SERVICES_TO_VALIDATE_LOINC_SNOMED_ICDX_ETC_ERROR__ : I18nConstants.UNABLE_TO_CONNECT_TO_TERMINOLOGY_SERVER, e.getMessage(), address), e);
    }
  }

  @Override
  public String getFHIRVersion() {
    return version;
  }

  
  public List<StructureMap> findTransformsforSource(String url) {
    List<StructureMap> res = new ArrayList<StructureMap>();
    for (StructureMap map : fetchResourcesByType(StructureMap.class)) {
      boolean match = false;
      boolean ok = true;
      for (StructureMapStructureComponent t : map.getStructureList()) {
        if (t.getMode() == StructureMapModelModeVS.SOURCE) {
          match = match || t.getUrl().equals(url);
          ok = ok && t.getUrl().equals(url);
        }
      }
      if (match && ok)
        res.add(map);
    }
    return res;
  }

  public String listMapUrls() {
    return Utilities.listCanonicalUrls(transforms.keys());
  }

  public boolean isProgress() {
    return progress;
  }

  public void setProgress(boolean progress) {
    checkNotSealed("progress");
    this.progress = progress;
  }

  public void setClock(TimeTracker tt) {
    checkNotSealed("clock");
    clock = tt;
  }

  public boolean isCanNoTS() {
    return canNoTS;
  }

  public void setCanNoTS(boolean canNoTS) {
    checkNotSealed("canNoTS");
    this.canNoTS = canNoTS;
  }

  /**
   * Made when the context is sealed (see prepareForSealing()), so that the threads that share it from then on all
   * find it there. Before that it's made on first use, and there's only the one thread
   */
  public XVerExtensionManager getXVer() {
    XVerExtensionManager x = xverManager;
    if (x == null) {
      x = XVerExtensionManagerFactory.createExtensionManager(this);
      xverManager = x;
    }
    return x;
  }

  // only for testing (and transient)
  public void setXVerManager(XVerExtensionManager value) {
    xverManager = value;
  }

  @Override
  public String getSpecUrl() {
    return VersionUtilities.getSpecUrl(getFHIRVersion())+"/";
  }

}
