package org.hl7.fhir.standalone.context;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.fhir.ucum.UcumService;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemIdentifierType;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemType;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemUniqueIdComponent;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetComposeComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.*;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.*;
import org.hl7.fhir.services.profilemodel.PEBuilder;
import org.hl7.fhir.services.profilemodel.PEBuilder.PEElementPropertiesPolicy;
import org.hl7.fhir.services.renderers.OperationOutcomeRenderer;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.services.utilities.CoreVersionPinner;
import org.hl7.fhir.services.utilities.PackageHackerRN;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientManager;
import org.hl7.fhir.standalone.terminology.expansion.ValueSetExpander;
import org.hl7.fhir.standalone.terminology.subsumption.SubsumptionException;
import org.hl7.fhir.standalone.terminology.subsumption.SubsumptionOutcome;
import org.hl7.fhir.standalone.terminology.subsumption.TerminologySubsumptionTester;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.standalone.terminology.validation.VSCheckerException;
import org.hl7.fhir.standalone.terminology.validation.ValueSetValidator;
import org.hl7.fhir.standalone.utilities.OidIndexBuilder;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.i18n.I18nBase;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistry;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistryLoader;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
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
 * Not thread safe, and not meant to be: like everything in org.hl7.fhir.standalone, this assumes a
 * single thread. It loads resources lazily and derives state from them on first use. See "Thread Safety"
 * in the README. Don't add synchronization to new code here - the existing {@code lock} is historical,
 * and isn't a promise that the context can be shared between threads.
 */
@Slf4j

public abstract class BaseWorkerContext extends I18nBase implements IWorkerContext, IWorkerContextManager, IOIDServices {
  private static boolean allowedToIterateTerminologyResources;
  // changed only while holding lock, with the analyses (so a store that checks it can't miss a change); volatile, so
  // that getDefinitionsVersion() sees the current value without taking the lock
  private volatile long definitionsVersion = 0;
  private Map<String, Object> analyses = new HashMap(); // only used while holding lock

  @Getter
  protected final IModelContext modelContext;

  public interface IByteProvider {
    byte[] bytes() throws IOException;
  }

  public class BytesProvider implements IByteProvider {

    private byte[] bytes;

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

  class OIDSource {
    private String folder;
    private Connection db;
    private String pid;

    protected OIDSource(String folder, String pid) {
      super();
      this.folder = folder;
      this.pid = pid;
    }

  }

  private static final boolean QA_CHECK_REFERENCE_SOURCE = false; // see comments below

  public static class ResourceProxy {
    private Resource resource;
    private CanonicalResourceProxy proxy;
    private ResourceProxy replaced; // the latest entry with a url that this one replaced in allResourcesById, if any

    public ResourceProxy(Resource resource) {
      super();
      this.resource = resource;
    }

    public ResourceProxy(CanonicalResourceProxy proxy) {
      super();
      this.proxy = proxy;
    }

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

  private final Object lock = new Object(); // used as a lock for the data that follows
  protected String version; // although the internal resources are all R5, the version of FHIR they describe may not be 

  private boolean minimalMemory = false;

  private Map<String, Map<String, ResourceProxy>> allResourcesById = new HashMap<String, Map<String, ResourceProxy>>();
  // the entries of allResourcesById, the earlier entries they replaced, and the entries without an id, by url (see indexResource())
  private Map<String, List<ResourceProxy>> allResourcesByUrl = new HashMap<String, List<ResourceProxy>>();

  // all maps are to the full URI
  private CanonicalResourceManager<CodeSystem> codeSystems = new CanonicalResourceManager<CodeSystem>(false, minimalMemory);
  private final HashMap<String, SystemSupportInformation> supportedCodeSystems = new HashMap<>();
  private final Set<String> unsupportedCodeSystems = new HashSet<String>(); // know that the terminology server doesn't support them
  private CanonicalResourceManager<ValueSet> valueSets = new CanonicalResourceManager<ValueSet>(false, minimalMemory);
  private CanonicalResourceManager<ConceptMap> maps = new CanonicalResourceManager<ConceptMap>(false, minimalMemory);
  protected CanonicalResourceManager<StructureMap> transforms = new CanonicalResourceManager<StructureMap>(false, minimalMemory);
  private CanonicalResourceManager<StructureDefinition> structures = new CanonicalResourceManager<StructureDefinition>(false, minimalMemory);
  private TypeManager typeManager = new TypeManager(structures);
  private final CanonicalResourceManager<Measure> measures = new CanonicalResourceManager<Measure>(false, minimalMemory);
  private final CanonicalResourceManager<Library> libraries = new CanonicalResourceManager<Library>(false, minimalMemory);
  private CanonicalResourceManager<ImplementationGuide> guides = new CanonicalResourceManager<ImplementationGuide>(false, minimalMemory);
  private final CanonicalResourceManager<CapabilityStatement> capstmts = new CanonicalResourceManager<CapabilityStatement>(false, minimalMemory);
  private final CanonicalResourceManager<SearchParameter> searchParameters = new CanonicalResourceManager<SearchParameter>(false, minimalMemory);
  private final CanonicalResourceManager<Questionnaire> questionnaires = new CanonicalResourceManager<Questionnaire>(false, minimalMemory);
  private final CanonicalResourceManager<OperationDefinition> operations = new CanonicalResourceManager<OperationDefinition>(false, minimalMemory);
  private final CanonicalResourceManager<PlanDefinition> plans = new CanonicalResourceManager<PlanDefinition>(false, minimalMemory);
  private final CanonicalResourceManager<ActorDefinition> actors = new CanonicalResourceManager<ActorDefinition>(false, minimalMemory);
  private final CanonicalResourceManager<Requirements> requirements = new CanonicalResourceManager<Requirements>(false, minimalMemory);
  private final CanonicalResourceManager<NamingSystem> systems = new CanonicalResourceManager<NamingSystem>(false, minimalMemory);

  private LanguageSubtagRegistry registry;

  private UcumService ucumService;
  protected Map<String, IByteProvider> binaries = new HashMap<String, IByteProvider>();
  protected Map<String, Set<IOIDServices.OIDDefinition>> oidCacheManual = new HashMap<>();
  protected List<OIDSource> oidSources = new ArrayList<>();

  protected Map<String, Map<String, ValidationResult>> validationCache = new HashMap<String, Map<String, ValidationResult>>();
  protected String name;
  @Setter
  @Getter
  private boolean allowLoadingDuplicates;

  private final Set<String> codeSystemsUsed = new HashSet<>();
  protected ToolingClientLogger txLog;
  protected boolean canRunWithoutTerminology;
  protected boolean noTerminologyServer;
  private int expandCodesLimit = 1000;
  protected ILoggingService logger = new org.hl7.fhir.utilities.logging.Slf4JLoggingService(log);

  // NB: not a field initialiser - modelContext is assigned in the constructor body, which runs
  // after field initialisers, so initialising here would pass null as the model context
  @Getter
  protected final TerminologyClientManager terminologyClientManager;
  protected AtomicReference<Parameters> expansionParameters = new AtomicReference<>(null);
  private Map<String, PackageInformation> packages = new HashMap<>();

  @Getter
  protected TerminologyCache txCache;
  /** see {@link TerminologyCache.DependencyResolver} */
  private final TerminologyCache.DependencyResolver txResolver = this::txDependencyState;
  protected TimeTracker clock;
  private boolean tlogging = true;
  private IWorkerContextManager.ICanonicalResourceLocator locator;
  protected String userAgent;
  protected ContextUtilities cutils;
  private List<String> suppressedMappings;

  protected BaseWorkerContext(IModelContext modelContext) throws FileNotFoundException, IOException, FHIRException {
    this.modelContext = modelContext;
    this.terminologyClientManager = new TerminologyClientManager(modelContext, new TerminologyClientR6.TerminologyClientR6Factory(), logger);
    setValidationMessageLanguage(getLocale());
    clock = new TimeTracker();
    initLang();
    cutils = new ContextUtilities(this, suppressedMappings);
    txCache = new TerminologyCache(this, null, this); // memory only until initTxCache() is called - see TerminologyCache
    txCache.setDependencyResolver(txResolver);
  }

  protected BaseWorkerContext(IModelContext modelContext, Locale locale) throws FileNotFoundException, IOException, FHIRException {
    this.modelContext = modelContext;
    this.terminologyClientManager = new TerminologyClientManager(modelContext, new TerminologyClientR6.TerminologyClientR6Factory(), logger);
    this.setLocale(locale);
    clock = new TimeTracker();
    initLang();
    cutils = new ContextUtilities(this, suppressedMappings);
    txCache = new TerminologyCache(this, null, this); // memory only until initTxCache() is called - see TerminologyCache
    txCache.setDependencyResolver(txResolver);
  }

  protected BaseWorkerContext(IModelContext modelContext, CanonicalResourceManager<CodeSystem> codeSystems, CanonicalResourceManager<ValueSet> valueSets, CanonicalResourceManager<ConceptMap> maps, CanonicalResourceManager<StructureDefinition> profiles,
                              CanonicalResourceManager<ImplementationGuide> guides) throws FileNotFoundException, IOException, FHIRException {
    this(modelContext);
    this.codeSystems = codeSystems;
    this.valueSets = valueSets;
    this.maps = maps;
    this.structures = profiles;
    this.typeManager = new TypeManager(structures);
    this.guides = guides;
    clock = new TimeTracker();
    initLang();
    cutils = new ContextUtilities(this, suppressedMappings);
  }

  private void initLang() throws IOException {
    registry = new LanguageSubtagRegistry();
    LanguageSubtagRegistryLoader loader = new LanguageSubtagRegistryLoader(registry);
    loader.loadFromDefaultResource();
  }

  protected void copy(BaseWorkerContext other) {
    synchronized (other.lock) { // tricky, because you need to lock this as well, but it's really not in use yet 
      // the resources copied below were created under the other context, and can only be used under
      // this one because a copy shares the source's model context (see the constructors) rather than
      // building its own - otherwise a context copied from one with custom resources registered
      // (e.g. the shared test context) would be incompatible with every resource it just inherited
      // the maps are copied rather than shared, so that resources added to or dropped from one context don't
      // change the other's maps
      for (Map.Entry<String, Map<String, ResourceProxy>> e : other.allResourcesById.entrySet()) {
        allResourcesById.put(e.getKey(), new HashMap<>(e.getValue()));
      }
      for (Map.Entry<String, List<ResourceProxy>> e : other.allResourcesByUrl.entrySet()) {
        allResourcesByUrl.put(e.getKey(), new ArrayList<>(e.getValue()));
      }
      codeSystems.copy(other.codeSystems);
      valueSets.copy(other.valueSets);
      maps.copy(other.maps);
      transforms.copy(other.transforms);
      structures.copy(other.structures);
      typeManager = new TypeManager(structures);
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

      allowLoadingDuplicates = other.allowLoadingDuplicates;
      name = other.name;
      txLog = other.txLog;
      canRunWithoutTerminology = other.canRunWithoutTerminology;
      noTerminologyServer = other.noTerminologyServer;
      // the copy shares the tx cache, but each context checks the entries against its own resources when it loads
      // one (txDependencyChanged passes its own resolver), and one it drops drops the entries that depend on it. So a
      // copy that loads different packages from the original can drop entries the original still has a use for, and
      // they are worked out again
      if (other.txCache != null)
        txCache = other.txCache; // no copy. for now?
      expandCodesLimit = other.expandCodesLimit;
      logger = other.logger;
      expansionParameters = other.expansionParameters != null ? new AtomicReference<>(other.copyExpansionParametersWithUserData()) : null;
      version = other.version;
      supportedCodeSystems.putAll(other.supportedCodeSystems);
      unsupportedCodeSystems.addAll(other.unsupportedCodeSystems);
      codeSystemsUsed.addAll(other.codeSystemsUsed);
      ucumService = other.ucumService;
      binaries.putAll(other.binaries);
      oidSources.addAll(other.oidSources);
      oidCacheManual.putAll(other.oidCacheManual);
      validationCache.putAll(other.validationCache);
      tlogging = other.tlogging;
      locator = other.locator;
      userAgent = other.userAgent;
      terminologyClientManager.copy(other.terminologyClientManager);
      cachingAllowed = other.cachingAllowed;
      suppressedMappings = other.suppressedMappings;
      cutils.setSuppressedMappings(other.suppressedMappings);
      // the package information is needed to resolve canonicals with the dependencies of the package of the
      // referencing resource (see populatePVList), without it the copy falls back to the latest version
      packages.putAll(other.packages);
    }
  }


  public void cacheResource(Resource r) throws FHIRException {
    cacheResourceFromPackage(r, null);
  }

  public void registerResourceFromPackage(CanonicalResourceProxy r, PackageInformation packageInfo) throws FHIRException {
    PackageHackerRN.fixRegisteredResource(r, packageInfo);

    synchronized (lock) {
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
      boolean added = registerResource(r, packageInfo);
      if (added) {
        registerInAllResourceIndex(r, packageInfo);
        if (Utilities.existsInList(r.getType(), "ValueSet", "CodeSystem")) {
          txDependencyChanged(url, r.getSupplements(), false);
        }
      }
    }
  }

  private void registerInAllResourceIndex(CanonicalResourceProxy r, PackageInformation packageInfo) {
    indexResource(r.getType(), r.getId(), new ResourceProxy(r), packageInfo);
  }

  /**
   * Adds the entry to allResourcesById, if it has an id, and to allResourcesByUrl, if it has a url. An entry from an
   * examples package doesn't replace an entry with the same type and id, and is not added at all.
   *
   * allResourcesById only has the latest entry for each type and id, but allResourcesByUrl keeps the earlier ones,
   * because they are usually other versions of the resource that are still loaded (the canonical resource managers
   * keep them too, and fetchResourceVersions() lists them). It has the most recently added entry first, so an earlier
   * entry never hides a later one. dropResource() removes every entry with the type and id from both: each entry
   * links to the one it replaced, so that the urls of the earlier entries can be found.
   * This relies on an entry's url not changing after it's added: the urls that are changed (by PackageHacker) are
   * changed before the resource is registered
   *
   * @return false if the entry was not added
   */
  private boolean indexResource(String type, String id, ResourceProxy r, PackageInformation packageInfo) {
    String url = r.getUrl();
    if (id != null) {
      Map<String, ResourceProxy> map = allResourcesById.computeIfAbsent(type, k -> new HashMap<>());
      if (packageInfo != null && packageInfo.isExamplesPackage() && map.containsKey(id)) {
        return false;
      }
      ResourceProxy previous = map.put(id, r);
      if (previous != null) {
        r.replaced = previous.getUrl() != null ? previous : previous.replaced;
      }
    }
    if (url != null) {
      allResourcesByUrl.computeIfAbsent(url, k -> new ArrayList<>()).add(0, r);
    }
    return true;
  }

  private void unindexUrl(String url, String type, String id) {
    List<ResourceProxy> list = allResourcesByUrl.get(url);
    if (list != null) {
      list.removeIf(e -> e.hasTypeAndId(type, id));
      if (list.isEmpty()) {
        allResourcesByUrl.remove(url);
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

  private boolean registerResource(CanonicalResourceProxy r, PackageInformation packageInfo) {
    switch (r.getType()) {
      case "StructureDefinition":
        if ("1.4.0".equals(version)) {
          StructureDefinition sd = (StructureDefinition) r.getResource();
          fixOldSD(sd);
        }
        boolean added = structures.register(r, packageInfo);
        if (added) {
          typeManager.see(r);
        }
        return added;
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
    }
    return false;
  }

  public void cacheResourceFromPackage(Resource r, PackageInformation packageInfo) throws FHIRException {
    synchronized (lock) {
      definitionsChanged();
      if (packageInfo != null) {
        packages.put(packageInfo.getVID(), packageInfo);
      }

      if (!indexResource(r.fhirType(), r.getId(), new ResourceProxy(r), packageInfo)) {
        logger.logDebugMessage(ILoggingService.LogCategory.PROGRESS, "Ignore " + r.fhirType() + "/" + r.getId() + " from package " + packageInfo.toString());
      }

      if (r instanceof CodeSystem || r instanceof NamingSystem) {
        String url = null;
        Set<String> oids = new HashSet<String>();
        if (r instanceof CodeSystem) {
          CodeSystem cs = (CodeSystem) r;
          url = cs.getUrl();
          for (Identifier id : cs.getIdentifierList()) {
            if (id.hasValue() && id.getValue().startsWith("urn:oid:")) {
              oids.add(id.getValue().substring(8));
            }
          }
        }
        if (r instanceof NamingSystem) {
          NamingSystem ns = ((NamingSystem) r);
          if (ns.getKind() == NamingSystemType.CODESYSTEM) {
            for (NamingSystemUniqueIdComponent id : ns.getUniqueIdList()) {
              if (id.getType() == NamingSystemIdentifierType.URI) {
                url = id.getValue();
              }
              if (id.getType() == NamingSystemIdentifierType.OID) {
                oids.add(id.getValue());
              }
            }
          }
        }
        if (url != null) {
          for (String s : oids) {
            if (!oidCacheManual.containsKey(s)) {
              oidCacheManual.put(s, new HashSet<>());
            }
            oidCacheManual.get(s).add(new IOIDServices.OIDDefinition(r.fhirType(), s, url, ((CanonicalResource) r).getVersion(), null, null));
          }
        }
      }

      if (r instanceof CanonicalResource) {
        CanonicalResource m = (CanonicalResource) r;
        String url = m.getUrl();
        if (!allowLoadingDuplicates && hasResource(r.getClass(), url)) {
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
          if ("1.4.0".equals(version)) {
            fixOldSD(sd);
          }
          structures.see(sd, packageInfo);
          typeManager.see(sd);
        } else if (r instanceof ValueSet) {
          valueSets.see((ValueSet) m, packageInfo);
          txDependencyChanged(url, null, false);
        } else if (r instanceof CodeSystem) {
          CodeSystemUtilities.crossLinkCodeSystem((CodeSystem) r);
          codeSystems.see((CodeSystem) m, packageInfo);
          txDependencyChanged(url, ((CodeSystem) m).getSupplements(), false);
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
        }
      }
    }
  }

  public void fixOldSD(StructureDefinition sd) {
    if (sd.getDerivation() == TypeDerivationRule.CONSTRAINT && sd.getType().equals("Extension") && sd.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/")) {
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
   * A supplement can have the url of the code system it supplements. If that's what resolving the url found (it's
   * the latest version, or it shares the version asked for), it isn't the code system: the code system is the one
   * with that url that isn't a supplement - the version asked for, or the latest. If there's no such code system,
   * the supplement is returned, and the caller reports that the code system (version) isn't known
   */
  private CodeSystem notASupplement(CodeSystem cs, String system, String version) {
    if (cs == null || !cs.hasSupplements() || system == null || !system.equals(cs.getUrl())) {
      return cs;
    }
    List<CodeSystem> candidates = new ArrayList<>();
    for (CodeSystem c : fetchResourceVersions(CodeSystem.class, system)) {
      if (!c.hasSupplements() && system.equals(c.getUrl()) && (version == null || versionIsFor(version, c.getVersion()))) {
        candidates.add(c);
      }
    }
    if (candidates.isEmpty()) {
      return cs;
    }
    if (candidates.size() > 1) {
      Collections.sort(candidates, new MetadataResourceVersionComparator<CodeSystem>(candidates));
    }
    return candidates.get(candidates.size() - 1);
  }

  private boolean versionIsFor(String version, String candidate) {
    if (candidate == null) {
      return false;
    }
    if (version.equals(candidate)) {
      return true;
    }
    if (VersionUtilities.isSemVerWithWildcards(version) && VersionUtilities.isSemVer(candidate, true)) {
      try {
        return VersionUtilities.versionMatches(version, candidate);
      } catch (Exception e) {
        return false;
      }
    }
    return false;
  }

  @Override
  public List<CodeSystem> fetchSupplementsFor(String system, String version) {
    return codeSystems.getSupplements(system, version);
  }

  @Override
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules) {
    CodeSystem cs = notASupplement(fetchCodeSystem(system, rules), system, null);
    if (cs != null) {
      List<CodeSystem> supplements = codeSystems.getSupplements(cs);
      if (supplements.size() > 0) {
        cs = CodeSystemUtilities.mergeSupplements(cs, supplements);
      }
    }
    return cs;
  }

  @Override
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules, String version, List<String> specifiedSupplements, Resource sourceOfReference) {
    CodeSystem cs = notASupplement(fetchCodeSystem(system, rules, version, sourceOfReference), system, version);
    if (cs != null) {
      List<CodeSystem> supplements = new ArrayList<>(codeSystems.getSupplements(cs));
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
    synchronized (lock) {
      String urlWithVersion = CanonicalType.urlWithVersion(system, version);
      if (codeSystems.has(urlWithVersion) && codeSystems.get(urlWithVersion).getContent() != CodeSystemContentMode.NOTPRESENT) {
        return new SystemSupportInformation(true, "internal", TerminologyClientContext.LATEST_VERSION, null);
      } else if (supportedCodeSystems.containsKey(urlWithVersion)) {
        return supportedCodeSystems.get(urlWithVersion);
      } else {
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
              supportedCodeSystems.put(urlWithVersion, new SystemSupportInformation(client.supportsSystem(urlWithVersion), client.getAddress(), client.getTxTestVersion(), client.supportsSystem(urlWithVersion) ? null : "The server does not support this code system"));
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
            if (supportedCodeSystems.containsKey(urlWithVersion)) {
              return supportedCodeSystems.get(urlWithVersion);
            }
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
    cacheToken.setDependencies(() -> findExpansionDependencies(vs, getExpansionParameters()));
    ValueSetExpansionOutcome res;
    res = txCache.getExpansion(cacheToken);
    if (res != null) {
      return res;
    }
    Set<String> systems = findRelevantSystems(vs);
    TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, true);
    if (tc == null) {
      return new ValueSetExpansionOutcome("No server available", TerminologyServiceErrorClass.INTERNAL_ERROR, true);
    }
    for (ConceptSetComponent incl : vs.getCompose().getIncludeList()) {
      codeSystemsUsed.add(incl.getSystem());
    }
    for (ConceptSetComponent incl : vs.getCompose().getExcludeList()) {
      codeSystemsUsed.add(incl.getSystem());
    }

    if (noTerminologyServer) {
      return new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, false);
    }
    txLog("$expand on " + txCache.summary(vs) + " on " + tc.getAddress());
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }

    try {
      // the parameters are built inside the request, so that if the server has lost its cache, they
      // are built again with everything in them (see TerminologyClientContext.send)
      ValueSet result = tc.send(again -> {
        Parameters p = constructParameters(opCtxt, tc, vs, hierarchical);
        p.addParameter("count", expandCodesLimit);
        p.addParameter("offset", 0);
        // dependent resources are still sent; the cache-id now travels as an HTTP header
        addDependentResources(opCtxt, tc, p, vs);
        return tc.getClient().expandValueset(vs, p);
      });
      res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
      if (res != null && res.getValueset() != null) {
        res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
      }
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
      return new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, null, false);
    }

    Parameters p = getExpansionParameters();
    p.addParameter("count", options.getMaxCount());
    p.addParameter("url", new UriType(url));
    p.setParameter("_limit", new IntegerType("10000"));
    p.setParameter("_incomplete", new BooleanType("true"));

    CacheToken cacheToken = txCache.generateExpandToken(url, options, p);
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
      if (txLog != null) {
        txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
      }

      ValueSet result = tc.send(again -> tc.getClient().expandValueset(null, p));
      if (result != null) {
        if (!result.hasUrl()) {
          result.setUrl(url);
        }
        if (!result.hasUrl()) {
          throw new Error(formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET_2));
        }
      }
      res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
      if (res != null && res.getValueset() != null) {
        res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
      }
    } catch (Exception e) {
      boolean registryFailed = tc == null && terminologyClientManager.lookupFailed(url);
      // no server to ask: there's no terminology service (NOSERVICE), the registry couldn't be reached (SERVER_ERROR), or
      // the registry answered that no server has the value set (RESOURCE_UNSUPPORTED) - an answer, kept as one
      TerminologyServiceErrorClass errorClass = registryFailed ? TerminologyServiceErrorClass.SERVER_ERROR
        : tc == null ? (terminologyClientManager.hasClient() ? TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED : TerminologyServiceErrorClass.NOSERVICE)
        : classifyExpansionFailure(e);
      res = new ValueSetExpansionOutcome((e.getMessage() == null ? e.getClass().getName() : e.getMessage()), errorClass, allErrors, true).setTxLink(txLog == null ? null : txLog.getLastId());
    }
    txCache.cacheExpansion(cacheToken, res, TerminologyCache.PERMANENT);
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
        existing.setValue(pp.getValue());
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
        return new ValueSetExpansionOutcome(vs.copy(Base.COPY_NOTHING));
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
    Parameters sent = p;
    cacheToken.setDependencies(() -> findExpansionDependencies(vs, sent));
    ValueSetExpansionOutcome res;
    if (options.isCacheOk()) {
      res = txCache.getExpansion(cacheToken);
      if (res != null) {
        return res;
      }
    } else {
      txCache.captureDependencies(cacheToken);
    }

    List<String> allErrors = new ArrayList<>();

    // a value set with excludes on a server side code system, or with only server side includes, goes to
    // the server as a whole if one server can do it all (see chooseServerForWholeValueSet)
    TerminologyClientContext wholeServer = chooseServerForWholeValueSet(vs);
    if (wholeServer != null) {
      return expandOnServer(vs, p, cacheToken, wholeServer, null);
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
        return res;
      }
    }
    allErrors.addAll(vse.getAllErrors());
    if (res.getValueset() != null) {
      if (!res.getValueset().hasUrl()) {
        throw new Error(formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET));
      }
      txCache.cacheExpansion(cacheToken, res, TerminologyCache.TRANSIENT);
      return res;
    }
    if (res.getErrorClass() == TerminologyServiceErrorClass.INTERNAL_ERROR
      || res.getErrorClass() == TerminologyServiceErrorClass.VALUESET_UNKNOWN
      || isNoTerminologyServer()
      || res.isFromServer()) { // no point consulting the server again if the server is already the source
      return res;
    }

    // if that failed, we try to expand on the server
    if (noTerminologyServer) {
      return new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, allErrors, false);
    }

    Set<String> systems = findRelevantSystems(vs);
    TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, true);
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return new ValueSetExpansionOutcome(formatMessage(I18nConstants.ERROR_EXPANDING_VALUESET_RUNNING_WITHOUT_TERMINOLOGY_SERVICES), TerminologyServiceErrorClass.NOSERVICE, allErrors, false);
    }
    return expandOnServer(vs, p, cacheToken, tc, res);
  }

  /**
   * Expand the value set on the server tc. res is the outcome of trying to expand it locally first, if that was tried
   */
  private ValueSetExpansionOutcome expandOnServer(ValueSet vs, Parameters p, CacheToken cacheToken, TerminologyClientContext tc, ValueSetExpansionOutcome res) {
    List<String> allErrors = new ArrayList<>();
    txLog("$expand on " + txCache.summary(vs) + " on " + tc.getAddress());
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }

    try {
      // what the dependent resources add to p is taken off again if the server has lost its cache,
      // and added again with everything in it (see TerminologyClientContext.send)
      final Parameters fp = p;
      final ValueSet fvs = vs;
      List<ParametersParameterComponent> given = new ArrayList<>(fp.getParameterList());
      ValueSet result = tc.send(again -> {
        if (again) {
          fp.getParameterList().clear();
          fp.getParameterList().addAll(given);
        }
        if (ImplicitValueSets.isSentByUrl(fvs)) {
          // the server knows this value set by its url (#2784)
          fp.setParameter("url", new UriType(fvs.getUrl()));
          return tc.getClient().expandValueset(null, fp);
        }
        addDependentResources(null, tc, fp, fvs);
        if (tc.isValueSetCached(fvs)) {
          // the server's cache has it from an earlier request (an $expand or a $validate-code sent
          // it), so it goes by its url: a big value set sent again with every expansion is an upload
          // the server doesn't need, and one it may refuse (FHIRsmith: cacheResendMaxConcepts)
          fp.setParameter("url", new UriType(fvs.getUrl()));
          if (fvs.hasVersion()) {
            fp.setParameter("valueSetVersion", new StringType(fvs.getVersion()));
          }
          return tc.getClient().expandValueset(null, fp);
        }
        ValueSet expanded = tc.getClient().expandValueset(fvs, fp);
        // the server keeps the value set an operation names in the cache, as well as the tx-resources
        tc.valueSetCached(fvs);
        return expanded;
      });
      if (result != null) {
        if (!result.hasUrl()) {
          result.setUrl(vs.getUrl());
        }
        if (!result.hasUrl()) {
          throw new Error(formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET_2));
        }
      }
      res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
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
    txCache.cacheExpansion(cacheToken, res, TerminologyCache.PERMANENT);
    return res;
  }

  /**
   * What an expansion of vs depends on, for the tx cache (see {@link TerminologyCache.DependencyResolver}): vs
   * itself, the ValueSets it imports, all the way down, and the CodeSystems it draws on and their supplements. These
   * are what addDependentResources sends the server as tx-resource, and what the local expander uses, and an IG can
   * edit any of them without changing a version. Worked out only when an answer is stored
   */
  public Map<String, String> findExpansionDependencies(ValueSet vs, Parameters p) {
    Map<String, String> res = new LinkedHashMap<>();
    if (vs.hasUrl() && !vs.getUrl().startsWith("urn:uuid:")) {
      addTxDependency(res, "ValueSet " + vs.getVersionedUrl());
    }
    findExpansionDependencies(vs, p, res);
    return res;
  }

  private void findExpansionDependencies(ValueSet vs, Parameters p, Map<String, String> res) {
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValueCanonicalType()) {
        addTxDependency(res, "CodeSystem " + ext.getValueCanonicalType().asStringValue());
      }
    }
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      findExpansionDependencies(inc, p, res);
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      findExpansionDependencies(inc, p, res);
    }
  }

  private void findExpansionDependencies(ConceptSetComponent inc, Parameters p, Map<String, String> res) {
    for (CanonicalType c : inc.getValueSetList()) {
      // the server is sent the import as resolved without a version, the local expander pins it by default-valueset-version
      String url = c.getValue();
      String pinned = pinnedImport(url, p);
      for (String u : url == null ? new String[0] : url.equals(pinned) ? new String[] {url} : new String[] {url, pinned}) {
        // one that can't be loaded is recorded as failed, and there is nothing to follow
        if (addTxDependency(res, "ValueSet " + u) && !TerminologyCache.FAILED.equals(res.get("ValueSet " + u))) {
          ValueSet imp = (ValueSet) resolveTxDependency("ValueSet " + u);
          if (imp != null) {
            findExpansionDependencies(imp, p, res);
          }
        }
      }
    }
    String sys = inc.getSystem();
    if (sys != null) {
      // the server is sent the code system as resolved without the include's version, the local expander uses that
      // version, or the one the parameters pin it to
      addCodeSystemDependencies(res, sys, inc.getVersion(), pinnedVersions(sys, p));
      if (!sys.contains("!") && p != null) {
        String fixed = getFixedVersion(sys, p);
        if (fixed != null) {
          addTxDependency(res, "supplements " + fixed);
        }
      }
    }
  }

  private void addCodeSystemDependencies(Map<String, String> res, String sys, String version, List<String> pinned) {
    addTxDependency(res, "CodeSystem " + sys);
    addTxDependency(res, "supplements " + sys);
    List<String> versions = new ArrayList<>(pinned);
    if (version != null) {
      versions.add(0, version);
    }
    for (String v : versions) {
      addTxDependency(res, "CodeSystem " + sys + "|" + v);
      addTxDependency(res, "supplements " + sys + "|" + v);
    }
  }

  /** url as default-valueset-version pins it, as ContextUtilities.pinValueSet does for the local expander, but a malformed parameter is left to the expansion to report */
  private String pinnedImport(String url, Parameters p) {
    if (url != null && p != null && !url.contains("|")) {
      for (ParametersParameterComponent pp : p.getParameterList()) {
        String v = "default-valueset-version".equals(pp.getName()) && pp.hasValue() ? pp.getValue().primitiveValue() : null;
        if (v != null && v.startsWith(url + "|")) {
          return v;
        }
      }
    }
    return url;
  }

  /** the versions of sys that force-system-version, system-version and check-system-version pin it to, as the local expander reads them */
  private List<String> pinnedVersions(String sys, Parameters p) {
    List<String> res = new ArrayList<>();
    if (sys != null && p != null && !sys.contains("|")) {
      for (ParametersParameterComponent pp : p.getParameterList()) {
        if (pp.getName() != null && Utilities.existsInList(pp.getName().toLowerCase(), "force-system-version", "system-version", "check-system-version")) {
          String v = pp.hasValue() ? pp.getValue().primitiveValue() : null;
          if (v != null && v.startsWith(sys + "|")) {
            res.add(v.substring(sys.length() + 1));
          }
        }
      }
    }
    return res;
  }

  /**
   * What a validate-code depends on: what an expansion of the ValueSet depends on, and the code system of each coding
   * with its supplements, which the code and display are checked against whether or not the ValueSet names it
   */
  public Map<String, String> findValidationDependencies(ValueSet vs, List<Coding> codings) {
    Parameters p = getExpansionParametersForCacheToken();
    Map<String, String> res = vs == null ? new LinkedHashMap<>() : findExpansionDependencies(vs, p);
    for (Coding c : codings) {
      if (c.getSystem() != null) {
        addCodeSystemDependencies(res, c.getSystem(), c.getVersion(), c.hasVersion() ? Collections.emptyList() : pinnedVersions(c.getSystem(), p));
      }
    }
    return res;
  }

  /** false if the request is already there, so the caller doesn't follow it again (imports can be circular) */
  private boolean addTxDependency(Map<String, String> res, String request) {
    if (res.containsKey(request)) {
      return false;
    }
    res.put(request, txDependencyState(request));
    return true;
  }

  /**
   * The state of a request that a cached answer depends on (see {@link TerminologyCache.DependencyResolver}): a
   * digest of the ValueSet or CodeSystem it names, or of the supplements of the code system it names.
   * {@link TerminologyCache#ABSENT} when there is none, {@link TerminologyCache#NO_CONTENT} for a code system whose
   * content isn't here (a not-present stub, such as THO's for SNOMED CT and LOINC, says nothing about the answer), and
   * {@link TerminologyCache#FAILED} when it can't be loaded. The digest of one fetched from a terminology server starts
   * with {@link TerminologyCache#FETCHED}
   */
  public String txDependencyState(String request) {
    try {
      return dependencyState(request);
    } catch (RuntimeException e) {
      if (keyFetchFailures.add(request)) {
        log.warn("Unable to load " + request + " for the tx cache: " + e.getMessage());
      }
      return TerminologyCache.FAILED;
    }
  }

  private String dependencyState(String request) {
    if (request.startsWith("supplements ")) {
      String ref = request.substring("supplements ".length());
      String url = ref.contains("|") ? ref.substring(0, ref.indexOf('|')) : ref;
      String version = ref.contains("|") ? ref.substring(ref.indexOf('|') + 1) : null;
      if (version == null) {
        CodeSystem cs = fetchForKey(CodeSystem.class, url, null, null, null);
        version = cs == null ? null : cs.getVersion();
      }
      List<String> digests = new ArrayList<>();
      for (CodeSystem supp : codeSystems.getSupplements(url, version)) {
        digests.add(txCache.contentDigest(supp));
      }
      if (digests.isEmpty()) {
        return TerminologyCache.ABSENT;
      }
      Collections.sort(digests);
      return txCache.hashJson(String.join(",", digests));
    }
    CanonicalResource cr = resolveTxDependency(request);
    if (cr == null) {
      return TerminologyCache.ABSENT;
    }
    if (cr instanceof CodeSystem && !isUsedContent(((CodeSystem) cr).getContent())) {
      return TerminologyCache.NO_CONTENT;
    }
    // see findTxResource
    return (cr.hasUserData(UserDataNames.render_external_link) ? TerminologyCache.FETCHED : "") + txCache.contentDigest(cr);
  }

  private static boolean isUsedContent(CodeSystemContentMode content) {
    return content == CodeSystemContentMode.COMPLETE || content == CodeSystemContentMode.FRAGMENT || content == CodeSystemContentMode.SUPPLEMENT;
  }

  /** "ValueSet {url}[|{version}]" or "CodeSystem {url}[|{version}]" */
  private CanonicalResource resolveTxDependency(String request) {
    int i = request.indexOf(' ');
    String ref = request.substring(i + 1);
    int v = ref.indexOf('|');
    String url = v < 0 ? ref : ref.substring(0, v);
    String version = v < 0 ? null : ref.substring(v + 1);
    if (request.startsWith("ValueSet ")) {
      return fetchForKey(ValueSet.class, url, null, version, null);
    } else {
      return fetchForKey(CodeSystem.class, url, null, version, null);
    }
  }

  /** a ValueSet or CodeSystem (or a supplement of the code system supplements) with this url was loaded, or dropped */
  private void txDependencyChanged(String url, String supplements, boolean removed) {
    if (txCache != null) {
      if (removed) {
        txCache.invalidateRemoved(url);
        txCache.invalidateRemoved(supplements);
      } else {
        // checked against this context: a copy shares the cache
        txCache.invalidate(url, txResolver);
        txCache.invalidate(supplements, txResolver);
      }
    }
  }

  /** dependencies that couldn't be loaded, so each is only reported once */
  private final Set<String> keyFetchFailures = ConcurrentHashMap.newKeySet();

  private <T extends Resource> T fetchForKey(Class<T> type, String url, VersionResolutionRules rules, String version, Resource src) {
    return url == null ? null : fetchResourceWithException(type, url, rules, version, src);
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
   * Did the $expand fail because the server couldn't be reached just then, rather than with an answer from it? That's
   * no response at all (a timeout or a network error), or a 408, 429, 502, 503 or 504. Those get SERVER_ERROR, which
   * TerminologyCache.store() keeps for this run only (#2524). See classifyExpansionFailure for how the other
   * failures are classed.
   */
  public static boolean isServerUnavailable(Throwable e) {
    boolean noResponse = false;
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof EFhirClientException && ((EFhirClientException) t).getCode() > 0) {
        // there was a response, so its status decides
        return Utilities.existsInList(((EFhirClientException) t).getCode(), 408, 429, 502, 503, 504);
      }
      if (t instanceof IOException) {
        noResponse = true;
      }
    }
    return noResponse;
  }

  /**
   * The error class of an $expand that threw instead of returning an expansion. Only an answer from the server about
   * the request is cached for later runs; the other classes are kept for this run only by TerminologyCache.store()
   * (see isTransientFailure there), so the request is made again next run:
   * <ul>
   *   <li>no response (a timeout or a network error), a 408, 429, 502, 503 or 504, or a server that lost its cache
   *   twice running: SERVER_ERROR</li>
   *   <li>a 401, 403 or 407: NOSERVICE - we may not use the server (or the proxy to it), which says nothing about the
   *   value set</li>
   *   <li>a 500 or any other 5xx: INTERNAL_ERROR - the server failed rather than answering</li>
   *   <li>no response status and no OperationOutcome: INTERNAL_ERROR - the request failed on this side</li>
   * </ul>
   * Any other response is the server's answer: the class its OperationOutcome gives (SERVER_ERROR if the issue is
   * transient, lock-error, timeout or throttled - see OperationOutcomeUtilities.getTerminologyErrorClass), otherwise
   * UNKNOWN.
   */
  public static TerminologyServiceErrorClass classifyExpansionFailure(Throwable e) {
    if (TerminologyClientContext.isCacheGone(e) || isServerUnavailable(e)) {
      return TerminologyServiceErrorClass.SERVER_ERROR;
    }
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof EFhirClientException) {
        EFhirClientException fe = (EFhirClientException) t;
        int code = fe.getCode();
        if (code == 401 || code == 403 || code == 407) {
          return TerminologyServiceErrorClass.NOSERVICE;
        }
        if (code >= 500) {
          return TerminologyServiceErrorClass.INTERNAL_ERROR;
        }
        if (fe.hasServerErrors()) {
          return OperationOutcomeUtilities.getTerminologyErrorClass(fe.getServerErrors().get(0));
        }
        if (code > 0) {
          return TerminologyServiceErrorClass.UNKNOWN;
        }
      }
    }
    return TerminologyServiceErrorClass.INTERNAL_ERROR;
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
      t.setCacheToken(txCache != null ? txCache.generateValidationToken(options, t.getCoding(), vs, getExpansionParametersForCacheToken()) : null);
      if (t.getCacheToken() != null) {
        Coding coding = t.getCoding();
        t.getCacheToken().setDependencies(() -> findValidationDependencies(vs, List.of(coding)));
      }
      if (t.getCoding().hasSystem()) {
        codeSystemsUsed.add(t.getCoding().getSystem());
      }
      if (txCache != null) {
        t.setResult(txCache.getValidation(t.getCacheToken()));
      }
    }
    if (options.isUseClient()) {
      for (CodingValidationRequest t : codes) {
        if (!t.hasResult()) {
          boolean toServer = options.isUseServer() && terminologyClientManager.hasClient();
          try {
            ValueSetValidator vsc = constructValueSetCheckerSimple(options, vs);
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
        } else if (unsupportedCodeSystems.contains(codeKey)) {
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
    ValueSet lastvs = null;
    if (vs != null) {
      batch.addParameter("url", vs.getUrl());
    }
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
      TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
      // chooseServer() returns null when no terminology server is configured at all (an empty server
      // list), which is not the same state as noTerminologyServer - answer them the same way
      if (tc == null) {
        for (CodingValidationRequest t : items) {
          t.setResult(new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, t.getCoding().getCode(), t.getCoding().getSystem()), TerminologyServiceErrorClass.NOSERVICE, null));
        }
        return;
      }
      Parameters resp = processBatch(tc, batch, systems, items.size(), vs == null);
      List<ParametersParameterComponent> validations = resp.getParameters("validation");
      for (int i = 0; i < items.size(); i++) {
        CodingValidationRequest requestAtIndex = items.get(i);
        ParametersParameterComponent responseAtIndex = validations.get(i);

        if (responseAtIndex.getResource() instanceof Parameters) {
          checkBatchResultMatches(tc, requestAtIndex, (Parameters) responseAtIndex.getResource(), i);
          requestAtIndex.setResult(processValidationResult((Parameters) responseAtIndex.getResource(), null, tc.getAddress()));
          if (txCache != null) {
            txCache.cacheValidation(requestAtIndex.getCacheToken(), requestAtIndex.getResult(), TerminologyCache.PERMANENT);
          }
        } else {
          requestAtIndex.setResult(new ValidationResult(IssueSeverity.ERROR, getResponseText(responseAtIndex.getResource()), null).setTxLink(txLog == null ? null : txLog.getLastId()));
        }
      }
    }
  }

  /**
   * Batch results are matched to the requests by position, so a server that returns them in the wrong
   * order would silently give each code another code's answer - and that answer would then be cached
   * against the wrong code. Servers that support batch validation are tested to echo the system and code
   * of each item, so we check them, and refuse the whole batch rather than mis-attribute any of it.
   */
  private void checkBatchResultMatches(TerminologyClientContext tc, CodingValidationRequest requestAtIndex, Parameters result, int index) {
    String system = null;
    String code = null;
    for (ParametersParameterComponent parameter : result.getParameterList()) {
      if (parameter.hasValue()) {
        if ("system".equals(parameter.getName())) {
          system = parameter.getValue().primitiveValue();
        } else if ("code".equals(parameter.getName())) {
          code = parameter.getValue().primitiveValue();
        }
      }
    }
    Coding requestCoding = requestAtIndex.getCoding();
    // the system is only checked when we asked with one - with inferSystem, the server picks it
    boolean mismatch = (code != null && !code.equals(requestCoding.getCode()))
      || (system != null && requestCoding.hasSystem() && !system.equals(requestCoding.getSystem()));
    if (mismatch) {
      throw new FHIRException(formatMessage(I18nConstants.TX_SERVER_BATCH_RESPONSE_MISMATCH, tc.getAddress(), index,
        (system == null ? "" : system + "#") + code, requestCoding.getSystem() + "#" + requestCoding.getCode()));
    }
  }

  /**
   * With a value set, the batch goes to ValueSet/$batch-validate-code (with the value set's url at the top
   * level). Without one, each code is validated against its own code system, so the batch goes to
   * CodeSystem/$batch-validate-code - just as the single code path uses CodeSystem/$validate-code when
   * there is no value set. A ValueSet batch with no url is not a valid request, and servers reject it.
   */
  private Parameters processBatch(TerminologyClientContext tc, Parameters batch, Set<String> systems, int size, boolean againstCodeSystems) {
    txLog("$batch validate for " + size + " codes on systems " + systems.toString());
    if (terminologyClientManager == null) {
      throw new FHIRException(formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
    }
    if (txLog != null) {
      txLog.clearLastId();
    }
    Parameters resp = tc.send(again -> againstCodeSystems ? tc.getClient().batchValidateCS(batch) : tc.getClient().batchValidateVS(batch));
    if (resp == null) {
      throw new FHIRException(formatMessage(I18nConstants.TX_SERVER_NO_BATCH_RESPONSE));
    }
    int count = resp.getParameters("validation").size();
    if (count != size) {
      throw new FHIRException(formatMessage(I18nConstants.TX_SERVER_BATCH_RESPONSE_SIZE, tc.getAddress(), count, size));
    }
    return resp;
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
//        } else if (unsupportedCodeSystems.contains(codeKey)) {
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

    final CacheToken cacheToken = cachingAllowed && txCache != null ? txCache.generateValidationToken(options, code, vs, getExpansionParametersForCacheToken(), path) : null;
    if (cacheToken != null) {
      cacheToken.setDependencies(() -> findValidationDependencies(vs, List.of(code)));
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
        vsc.setThrowToServer(options.isUseServer() && terminologyClientManager.hasClient());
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

    if (localError != null && !terminologyClientManager.hasClient()) {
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
    if (localWarning != null && !terminologyClientManager.hasClient()) {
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
      Resource rt = fetchResource(Resource.class, code.getSystem(), VersionResolutionRules.defaultRule());
      if (rt != null && !rt.fhirType().equals("CodeSystem")) {
        if (localWarning != null) {
          return new ValidationResult(IssueSeverity.WARNING, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localWarning), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
        } else {
          return new ValidationResult(IssueSeverity.ERROR, formatMessage(I18nConstants.UNABLE_TO_VALIDATE_CODE_WITHOUT_USING_SERVER, localError), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, issues);
        }
      }
    }
    String codeKey = getCodeKey(code);
    if (unsupportedCodeSystems.contains(codeKey)) {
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
    TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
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

    final CacheToken cacheToken = cachingAllowed && txCache != null ? txCache.generateSubsumesToken(options, parent, child, getExpansionParametersForCacheToken()) : null;
    if (cachingAllowed && txCache != null) {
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

    if (!terminologyClientManager.hasClient() || !options.isUseServer() || unsupportedCodeSystems.contains(parent.getSystem()) || unsupportedCodeSystems.contains(child.getSystem()) || noTerminologyServer) {
      return null;
    }

    Set<String> systems = new HashSet<>();
    systems.add(parent.getSystem());
    systems.add(child.getSystem());
    TerminologyClientContext tc = terminologyClientManager.chooseServer(null, systems, false);
    // chooseServer() returns null when no terminology server is configured at all (an empty server
    // list), which is not the same state as noTerminologyServer - answer it the same way
    if (tc == null) {
      return null;
    }

    txLog("$subsumes " + parent.toString() + " > " + child.toString() + " on " + tc.getAddress());

    try {
      Parameters pIn = new Parameters();
      pIn.addParameter().setName("codingA").setValue(parent);
      pIn.addParameter().setName("codingB").setValue(child);
      if (txLog != null) {
        txLog.clearLastId();
      }
      Parameters pOut = tc.send(again -> tc.getClient().subsumes(pIn));
      Boolean b = processSubsumesResult(pOut, tc.getClient().getAddress());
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
    if (!terminologyClientManager.hasClient() || !options.isUseServer() || unsupportedCodeSystems.contains(system) || noTerminologyServer) {
      return null;
    }
    TerminologyClientContext tc = terminologyClientManager.chooseServer(null, Set.of(system), false);
    // chooseServer() returns null when no terminology server is configured at all
    if (tc == null) {
      return null;
    }

    txLog("$lookup " + system + "#" + code + " " + properties + " on " + tc.getAddress());
    Map<String, List<String>> result = null;
    boolean unknown = false;
    try {
      Parameters pIn = new Parameters();
      pIn.addParameter().setName("system").setValue(new UriType(system));
      if (version != null) {
        pIn.addParameter().setName("version").setValue(new StringType(version));
      }
      pIn.addParameter().setName("code").setValue(new CodeType(code));
      for (String p : new TreeSet<>(properties)) {
        pIn.addParameter().setName("property").setValue(new CodeType(p));
      }
      if (txLog != null) {
        txLog.clearLastId();
      }
      result = processLookupProperties(tc.send(again -> tc.getClient().lookupCode(pIn)), properties);
    } catch (EFhirClientException e) {
      // the server said no: a 4xx is about the request - the code isn't known - and that is an
      // answer; anything else is the server's problem. Except that a 404 can also be about the
      // server's cache (cache-id-unknown: it restarted, or the cache expired), which says nothing
      // about the code, and must not be remembered as if it did
      unknown = e.getCode() >= 400 && e.getCode() < 500 && !TerminologyClientContext.isCacheGone(e);
    } catch (Exception e) {
      // the server couldn't answer
    }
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
   * public for testing only
   *
   * @param opCtxt
   * @param tcd
   * @param vs
   * @param hierarchical
   * @return
   */
  public Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tcd, ValueSet vs, boolean hierarchical) {
    Parameters p = getExpansionParameters();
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

  protected Parameters constructParameters(ValidationOptions options, CodingValidationRequest codingValidationRequest) {
    Parameters pIn = new Parameters();
    if (options.isGuessSystem()) {
      pIn.addParameter().setName("inferSystem").setValue(new BooleanType(true));
      pIn.addParameter().setName("code").setValue(codingValidationRequest.getCoding().getCodeElement());
    } else {
      pIn.addParameter().setName("coding").setValue(codingValidationRequest.getCoding());
    }
    pIn.addParameters(getExpansionParameters());
    return pIn;
  }

  private void updateUnsupportedCodeSystems(ValidationResult res, Coding code, String codeKey) {
    // a code with no system has no key: recording that (null) would make every later code with no system - e.g. a
    // code element whose system is inferred from the value set - look like it's from an unsupported code system (#2773)
    if (res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED && code.hasSystem() && !code.hasVersion() && fetchCodeSystem(codeKey, ExtensionUtilities.getVersionResolutionRules(code.getSystemElement())) == null) {
      unsupportedCodeSystems.add(codeKey);
    }
  }

  private void setTerminologyOptions(ValidationOptions options, Parameters pIn) {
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

  @Override
  public ValidationResult validateCode(ValidationOptions options, CodeableConcept code, ValueSet vs) {
    CacheToken cacheToken = txCache.generateValidationToken(options, code, vs, getExpansionParametersForCacheToken());
    cacheToken.setDependencies(() -> findValidationDependencies(vs, code.getCodingList()));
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
        vsc.setThrowToServer(options.isUseServer() && terminologyClientManager.hasClient());
        res = vsc.validateCode("CodeableConcept", code);
        if (cachingAllowed) {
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

    if (localError != null && !terminologyClientManager.hasClient()) {
      if (unknownSystems.size() > 0) {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, issues).setUnknownSystems(unknownSystems);
      } else if (type == TerminologyServiceErrorClass.INTERNAL_ERROR) {
        // as for a Coding: the request was refused (a value set that can't be used, say)
        return new ValidationResult(IssueSeverity.FATAL, localError, TerminologyServiceErrorClass.INTERNAL_ERROR, issues);
      } else {
        return new ValidationResult(IssueSeverity.ERROR, localError, TerminologyServiceErrorClass.UNKNOWN, issues);
      }
    }
    if (localWarning != null && !terminologyClientManager.hasClient()) {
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
    TerminologyClientContext tc = terminologyClientManager.chooseServer(vs, systems, false, findValidationLanguage(options));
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

    if (vs != null) {
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        codeSystemsUsed.add(inc.getSystem());
      }
      for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
        codeSystemsUsed.add(inc.getSystem());
      }
    }

    if (tc == null) {
      throw new FHIRException(formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
    }
    // what the validation parameters add to pin - the value set and its dependent resources, or
    // references to them when the server has them cached - is taken off again if the server has lost
    // its cache, and added again with everything in it (see TerminologyClientContext.send)
    List<ParametersParameterComponent> given = new ArrayList<>(pin.getParameterList());
    Parameters pOut = tc.send(again -> {
      if (again) {
        pin.getParameterList().clear();
        pin.getParameterList().addAll(given);
      }
      addServerValidationParameters(null, tc, vs, pin, options, systems);
      if (txLog != null) {
        txLog.clearLastId();
      }
      return vs == null ? tc.getClient().validateCS(pin) : tc.getClient().validateVS(pin);
    });
    return processValidationResult(pOut, vs == null ? null : vs.getUrl(), tc.getClient().getAddress());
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
   * Public for testing only
   *
   * @param opCtxt
   * @param terminologyClientContext
   * @param vs
   * @param pin
   * @param options
   * @param systems
   */
  protected void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext terminologyClientContext, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) {
    if (vs != null) {
      if (terminologyClientContext != null && terminologyClientContext.isValueSetCached(vs)) {
        pin.addParameter().setName("url").setValue(new UriType(vs.getUrl()));
        if (vs.hasVersion()) {
          pin.addParameter().setName("valueSetVersion").setValue(new StringType(vs.getVersion()));
        }
      } else if (options.getVsAsUrl() || ImplicitValueSets.isSentByUrl(vs)) {
        pin.addParameter().setName("url").setValue(new UriType(vs.getUrl()));
      } else {
        if (vs.hasCompose() && vs.hasExpansion()) {
          vs = copyWithoutExpansion(vs);
        }
        pin.addParameter().setName("valueSet").setResource(vs);
        if (terminologyClientContext != null) {
          terminologyClientContext.valueSetCached(vs);
        }
      }
      addDependentResources(opCtxt, terminologyClientContext, pin, vs);
    }
    if (systems != null) {
      for (String s : systems) {
        addDependentCodeSystem(opCtxt, terminologyClientContext, pin, s, null, null);
      }
    }
    // cache-id is no longer sent as a parameter; it travels as an HTTP header
    // (X-Cache-Id) set on the per-server client when its cache was started.
    for (ParametersParameterComponent pp : pin.getParameterList()) {
      if (pp.getName().equals("profile")) {
        throw new Error(formatMessage(I18nConstants.CAN_ONLY_SPECIFY_PROFILE_IN_THE_CONTEXT));
      }
    }
    if (expansionParameters.get() == null) {
      throw new Error(formatMessage(I18nConstants.NO_EXPANSIONPROFILE_PROVIDED));
    }
    String defLang = null;
    for (ParametersParameterComponent pp : expansionParameters.get().getParameterList()) {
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

  private void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs) {
    // send the value set's own required supplements too: through its code systems, a supplement to a particular
    // version is only found when the copy of the code system we resolve is that version
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValueCanonicalType()) {
        String url = ext.getValueCanonicalType().asStringValue();
        CodeSystem supp = fetchResource(CodeSystem.class, url, ExtensionUtilities.getVersionResolutionRules(ext.getValue()));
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
      addDependentResources(opCtxt, tc, pin, inc, vs);
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      addDependentResources(opCtxt, tc, pin, inc, vs);
    }
  }

  private void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ConceptSetComponent inc, Resource src) {
    for (CanonicalType c : inc.getValueSetList()) {
      ValueSet vs = fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src);
      // an implicit value set the server knows by its url isn't sent (#2784)
      if (vs != null && !ImplicitValueSets.isSentByUrl(vs) && !hasCanonicalResource(pin, "tx-resource", vs.getVUrl())) {
        checkAddToParams(tc, pin, vs);
        addDependentResources(opCtxt, tc, pin, vs);
      }
    }
    String sys = inc.getSystem();
    addDependentCodeSystem(opCtxt, tc, pin, sys, src, inc);
  }

  public void addDependentCodeSystem(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, String sys, Resource src, Element element) {
    CodeSystem cs = fetchResource(CodeSystem.class, sys, ExtensionUtilities.getVersionResolutionRules(element), null, src);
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
    Set<CodeSystem> res = new LinkedHashSet<>(codeSystems.getSupplements(cs));
    if (sys != null) {
      res.addAll(codeSystems.getSupplements(sys));
      if (!sys.contains("!")) {
        String fixed = getFixedVersion(sys, pin);
        if (fixed != null) {
          res.addAll(codeSystems.getSupplements(fixed));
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
    Parameters p = getExpansionParametersForCacheToken();
    Set<CodeSystem> res = new LinkedHashSet<>();
    addSupplementsSentWith(inc, null, p == null ? new Parameters() : p, res, new HashSet<>());
    return res;
  }

  /** follows addDependentResources: the include's code system, and the value sets it imports, with what they draw on */
  private void addSupplementsSentWith(ConceptSetComponent inc, Resource src, Parameters pin, Set<CodeSystem> res, Set<String> imported) {
    for (CanonicalType c : inc.getValueSetList()) {
      ValueSet vs = fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src);
      if (vs != null && !ImplicitValueSets.isSentByUrl(vs) && imported.add(vs.getVUrl())) {
        for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
          if (ext.hasValueCanonicalType()) {
            CodeSystem supp = fetchResource(CodeSystem.class, ext.getValueCanonicalType().asStringValue(), ExtensionUtilities.getVersionResolutionRules(ext.getValue()));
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
    CodeSystem cs = fetchResource(CodeSystem.class, inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), null, src);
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

  private String getFixedVersion(String sys, Parameters pin) {
    for (ParametersParameterComponent p : pin.getParameterList()) {
      if (Utilities.existsInList(p.getName(), "system-version", "force-system-version", "default-system-version")) {
        if (p.hasValuePrimitive() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(sys)) {
          return p.getValue().primitiveValue();
        }
      }
    }
    return null;
  }

  private boolean checkAddToParams(TerminologyClientContext tc, Parameters pin, CanonicalResource cr) {
    if (cr instanceof CodeSystem && cr.hasUserData(UserDataNames.tx_from_server)) {
      // a code system read from a terminology server (findTxResource) isn't the IG's or the user's: the server has
      // it already, and tx.fhir.org refuses a tx-resource for a code system it supports itself (#2937)
      logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, "not sent, from " + cr.getUserString(UserDataNames.tx_from_server) + ": " + cr.getVUrl());
      return false;
    }
    boolean cache = false;
    boolean addToParams = false;
    if (tc.usingCache()) {
      if (!tc.alreadyCached(cr)) {
        tc.addToCache(cr);

        logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, "add to cache: " + cr.getVUrl());

        addToParams = true;
        cache = true;
      } else {
        logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, "already cached: " + cr.getVUrl());
      }
    } else {
      addToParams = true;
    }
    if (addToParams) {
      pin.addParameter().setName("tx-resource").setResource(withoutUnusedExpansion(tc, cr));
    }
    return cache;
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
      if (fetchResource(ValueSet.class, c.getValue(), ExtensionUtilities.getVersionResolutionRules(c), null, src) == null) {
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

  public ValidationResult processValidationResult(Parameters pOut, String vs, String server) {
    boolean ok = false;
    String message = null;
    String display = null;
    String system = null;
    String code = null;
    String version = null;
    boolean inactive = false;
    String status = null;
    String diagnostics = null;
    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    Set<String> unknownSystems = new HashSet<>();

    TerminologyServiceErrorClass err = TerminologyServiceErrorClass.UNKNOWN;
    for (ParametersParameterComponent p : pOut.getParameterList()) {
      if (p.hasValue()) {
        if (p.getName().equals("result")) {
          ok = ((BooleanType) p.getValue()).getValue().booleanValue();
        } else if (p.getName().equals("message")) {
          message = p.getValue().primitiveValue();
        } else if (p.getName().equals("display")) {
          display = p.getValue().primitiveValue();
        } else if (p.getName().equals("system")) {
          system = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("version")) {
          version = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("code")) {
          code = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("diagnostics")) {
          diagnostics = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("inactive")) {
          inactive = "true".equals(((PrimitiveType<?>) p.getValue()).asStringValue());
        } else if (p.getName().equals("status")) {
          status = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("x-caused-by-unknown-system")) {
          String unkSystem = ((PrimitiveType<?>) p.getValue()).asStringValue();
          if (unkSystem != null && unkSystem.contains("|")) {
            err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED_VERSION;
            system = unkSystem.substring(0, unkSystem.indexOf("|"));
            version = unkSystem.substring(unkSystem.indexOf("|") + 1);
          } else {
            err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
            unknownSystems.add(unkSystem);
          }
        } else if (p.getName().equals("x-unknown-system")) {
          unknownSystems.add(((PrimitiveType<?>) p.getValue()).asStringValue());
        } else if (p.getName().equals("warning-withdrawn")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(formatMessage(vs == null ? I18nConstants.MSG_WITHDRAWN : I18nConstants.MSG_WITHDRAWN_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-deprecated")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(formatMessage(vs == null ? I18nConstants.MSG_DEPRECATED : I18nConstants.MSG_DEPRECATED_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-retired")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(formatMessage(vs == null ? I18nConstants.MSG_RETIRED : I18nConstants.MSG_RETIRED_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-experimental")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(formatMessage(vs == null ? I18nConstants.MSG_EXPERIMENTAL : I18nConstants.MSG_EXPERIMENTAL_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-draft")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(getModelContext(), org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(formatMessage(vs == null ? I18nConstants.MSG_DRAFT : I18nConstants.MSG_DRAFT_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("cause")) {
          try {
            IssueType it = IssueType.fromCode(((StringType) p.getValue()).getValue());
            if (it == IssueType.UNKNOWN) {
              err = TerminologyServiceErrorClass.UNKNOWN;
            } else if (it == IssueType.NOTFOUND) {
              err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
            } else if (it == IssueType.NOTSUPPORTED) {
              err = TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED;
            } else {
              err = null;
            }
          } catch (FHIRException e) {
          }
        }
      } else if (p.hasResource()) {
        if (p.getName().equals("issues")) {
          OperationOutcome oo = (OperationOutcome) p.getResource();
          for (OperationOutcomeIssueComponent iss : oo.getIssueList()) {
            iss.addExtension(ExtensionDefinitions.EXT_ISSUE_SERVER, new UrlType(server));
            issues.add(iss);
          }
        } else {
          // nothing?
        }
      }
    }
    if (!ok && message == null) {
      // the server didn't return a message, but it did fail. Servers are allowed to convey the reason for
      // failure in the issues alone, so build a message from them: error issues if there are any, otherwise
      // whatever issues there are (better than reporting an anonymous failure)
      List<String> msgs = new ArrayList<>();
      for (OperationOutcomeIssueComponent iss : issues) {
        if ((iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.FATAL ||
          iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR)
          && iss.getDetails().hasText() && !msgs.contains(iss.getDetails().getText())) {
          msgs.add(iss.getDetails().getText());
        }
      }
      if (msgs.isEmpty()) {
        for (OperationOutcomeIssueComponent iss : issues) {
          if (iss.getDetails().hasText() && !msgs.contains(iss.getDetails().getText())) {
            msgs.add(iss.getDetails().getText());
          }
        }
      }
      if (!msgs.isEmpty()) {
        Collections.sort(msgs);
        message = String.join("; ", msgs);
      }
    }
    ValidationResult res = null;
    if (!ok) {
      if (message == null) {
        message = "The server did not return an error message";
      }
      res = new ValidationResult(IssueSeverity.ERROR, message, err, null).setTxLink(txLog == null ? null : txLog.getLastId());
      if (code != null) {
        res.setDefinition(new ConceptDefinitionComponent().setDisplay(display).setCode(code));
        res.setDisplay(display);
      }
      if (system != null) {
        res.setSystem(system);
      }
      if (version != null) {
        res.setVersion(version);
      }
    } else if (message != null) {
      res = new ValidationResult(IssueSeverity.WARNING, message, system, version, new ConceptDefinitionComponent().setDisplay(display).setCode(code), display, null).setTxLink(txLog == null ? null : txLog.getLastId());
    } else if (display != null) {
      res = new ValidationResult(system, version, new ConceptDefinitionComponent().setDisplay(display).setCode(code), display).setTxLink(txLog == null ? null : txLog.getLastId());
    } else {
      res = new ValidationResult(system, version, new ConceptDefinitionComponent().setCode(code), null).setTxLink(txLog == null ? null : txLog.getLastId());
    }
    res.setIssues(issues);
    res.setStatus(inactive, status);
    res.setUnknownSystems(unknownSystems);
    res.setServer(server);
    res.setParameters(pOut);
    res.setDiagnostics(diagnostics);
    return res;
  }

  // --------------------------------------------------------------------------------------------------------------------------------------------------------

  private Object impliedType(String msg) {
    if (msg.contains("/CodeSystem")) {
      return "CodeSystem";
    }
    if (msg.contains("/ValueSet")) {
      return "ValueSet";
    }
    return "item";
  }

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
    if (cachePath != null) {
      txCache = new TerminologyCache(lock, cachePath, this);
      initTxCache(txCache);
    }
  }

  public void initTxCache(TerminologyCache cache) {
    txCache = cache;
    txCache.setDependencyResolver(txResolver);
    terminologyClientManager.setCache(txCache);
  }

  public void clearTSCache(String url) throws Exception {
    txCache.removeCS(url);
  }

  public boolean isCanRunWithoutTerminology() {
    return canRunWithoutTerminology;
  }

  public void setCanRunWithoutTerminology(boolean canRunWithoutTerminology) {
    this.canRunWithoutTerminology = canRunWithoutTerminology;
  }

  public void setLogger(@Nonnull ILoggingService logger) {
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
   * Callers must not mutate the result. The reference changes whenever the
   * expansion parameters are replaced, which the memo keys off.
   */
  protected Parameters getExpansionParametersForCacheToken() {
    return expansionParameters.get();
  }

  public void setExpansionParameters(Parameters expansionParameters) {
    this.expansionParameters.set(expansionParameters);
    this.terminologyClientManager.setExpansionParameters(expansionParameters);
  }

  public void setExpansionParameters(AtomicReference<Parameters> expansionParameters) {
    this.expansionParameters.set(expansionParameters.get());
    this.terminologyClientManager.setExpansionParameters(expansionParameters.get());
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
    this.name = name;
  }


  private List<String> cachedResourceNames = null;
  private Set<String> cachedResourceNameSet = null;

  public List<String> getResourceNames(FhirPublication fhirVersion) {
    return getResourceNames();
  }

  public List<String> getResourceNames() {
    synchronized (lock) {
      if (cachedResourceNames == null) {
        cachedResourceNames = generateResourceNames();
      }
      return cachedResourceNames;
    }
  }

  public List<String> generateResourceNames() {
    Set<String> result = new HashSet<String>();
    for (StructureDefinition sd : listStructures()) {
      if (sd.getKind() == StructureDefinition.StructureDefinitionKind.RESOURCE && sd.getDerivation() == TypeDerivationRule.SPECIALIZATION && !sd.hasUserData(UserDataNames.loader_urls_patched))
        result.add(sd.getName());
    }
    return Utilities.sorted(result);
  }

  public Set<String> getResourceNamesAsSet(FhirPublication fhirVersion) {
    return getResourceNamesAsSet();
  }

  /**
   * Thread safe: built and read under the lock, and the set handed out is never changed (it's
   * unmodifiable, and replaced, not changed, when the definitions change)
   */
  @Override
  public Set<String> getResourceNamesAsSet() {
    synchronized (lock) {
      if (cachedResourceNameSet == null) {
        cachedResourceNameSet = Collections.unmodifiableSet(new HashSet<String>(getResourceNames()));
      }
      return cachedResourceNameSet;
    }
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

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known Constants.URI_REGEX; anchored segments, safe")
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
                if (!cr.hasUrl()) {
                  cr.setUrl(UUIDUtilities.makeUuidUrn());
                }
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
    synchronized (lock) {

      if (version == null) {
        if (uri.contains("|")) {
          version = uri.substring(uri.lastIndexOf("|") + 1);
          uri = uri.substring(0, uri.lastIndexOf("|"));
        }
      } else {
        assert !uri.contains("|");
      }
      if (uri.contains("#")) {
        uri = uri.substring(0, uri.indexOf("#"));
      }
      if (class_ == Resource.class || class_ == null) {
        if (structures.has(uri)) {
          return (T) structures.getByPackage(uri, version, pvlist);
        }
        if (guides.has(uri)) {
          return (T) guides.getByPackage(uri, version, pvlist);
        }
        if (capstmts.has(uri)) {
          return (T) capstmts.getByPackage(uri, version, pvlist);
        }
        if (measures.has(uri)) {
          return (T) measures.getByPackage(uri, version, pvlist);
        }
        if (libraries.has(uri)) {
          return (T) libraries.getByPackage(uri, version, pvlist);
        }
        if (valueSets.has(uri)) {
          return (T) valueSets.getByPackage(uri, version, pvlist);
        }
        if (codeSystems.has(uri)) {
          return (T) codeSystems.getByPackage(uri, version, pvlist);
        }
        if (systems.has(uri)) {
          return (T) systems.getByPackage(uri, version, pvlist);
        }
        if (operations.has(uri)) {
          return (T) operations.getByPackage(uri, version, pvlist);
        }
        if (searchParameters.has(uri)) {
          return (T) searchParameters.getByPackage(uri, version, pvlist);
        }
        if (plans.has(uri)) {
          return (T) plans.getByPackage(uri, version, pvlist);
        }
        if (maps.has(uri)) {
          return (T) maps.getByPackage(uri, version, pvlist);
        }
        if (transforms.has(uri)) {
          return (T) transforms.getByPackage(uri, version, pvlist);
        }
        if (actors.has(uri)) {
          return (T) actors.getByPackage(uri, version, pvlist);
        }
        if (requirements.has(uri)) {
          return (T) requirements.getByPackage(uri, version, pvlist);
        }
        if (questionnaires.has(uri)) {
          return (T) questionnaires.getByPackage(uri, version, pvlist);
        }

        for (ResourceProxy r : getResourcesForUrl(uri)) {
          Resource resource = r.getResource();
          if (version == null) {
            return (T) resource;
          }
          if (resource instanceof CanonicalResource && version.equals(((CanonicalResource) resource).getVersion())) {
            return (T) resource;
          }
          if (version.equals(resource.getMeta().getVersionId())) {
            return (T) resource;
          }
        }
        //Regex sourced from known Constants.URI_REGEX; anchored segments, safe
        boolean uriMatchesKnown = uri.matches(Constants.URI_REGEX);
        if (uriMatchesKnown && !uri.contains("ValueSet")) {
          return null;
        }

        // it might be a special URL.
//        if (Utilities.isAbsoluteUrl(uri) || uri.startsWith("ValueSet/")) {
//          Resource res = null; // findTxValueSet(uri);
//          if (res != null) {
//            return (T) res;
//          }
//        }
        return null;
      } else if (class_ == ImplementationGuide.class) {
        return (T) guides.getByPackage(uri, version, pvlist);
      } else if (class_ == CapabilityStatement.class) {
        return (T) capstmts.getByPackage(uri, version, pvlist);
      } else if (class_ == Measure.class) {
        return (T) measures.getByPackage(uri, version, pvlist);
      } else if (class_ == Library.class) {
        return (T) libraries.getByPackage(uri, version, pvlist);
      } else if (class_ == StructureDefinition.class) {
        return (T) structures.getByPackage(uri, version, pvlist);
      } else if (class_ == StructureMap.class) {
        return (T) transforms.getByPackage(uri, version, pvlist);
      } else if (class_ == NamingSystem.class) {
        return (T) systems.getByPackage(uri, version, pvlist);
      } else if (class_ == ValueSet.class) {
        return (T) valueSets.getByPackage(uri, version, pvlist);
      } else if (class_ == CodeSystem.class) {
        return (T) codeSystems.getByPackage(uri, version, pvlist);
      } else if (class_ == ConceptMap.class) {
        return (T) maps.getByPackage(uri, version, pvlist);
      } else if (class_ == ActorDefinition.class) {
        return (T) actors.getByPackage(uri, version, pvlist);
      } else if (class_ == Requirements.class) {
        return (T) requirements.getByPackage(uri, version, pvlist);
      } else if (class_ == PlanDefinition.class) {
        return (T) plans.getByPackage(uri, version, pvlist);
      } else if (class_ == OperationDefinition.class) {
        OperationDefinition od = operations.get(uri, version);
        return (T) od;
      } else if (class_ == Questionnaire.class) {
        return (T) questionnaires.getByPackage(uri, version, pvlist);
      } else if (class_ == SearchParameter.class) {
        SearchParameter res = searchParameters.getByPackage(uri, version, pvlist);
        return (T) res;
      }
      if (class_ == CodeSystem.class && codeSystems.has(uri)) {
        return (T) codeSystems.getByPackage(uri, version, pvlist);
      }
      if (class_ == ValueSet.class && valueSets.has(uri)) {
        return (T) valueSets.getByPackage(uri, version, pvlist);
      }

      if (class_ == Questionnaire.class) {
        return (T) questionnaires.getByPackage(uri, version, pvlist);
      }
      if (supportedCodeSystems.containsKey(uri)) {
        return null;
      }
      throw new FHIRException(formatMessage(I18nConstants.NOT_DONE_YET_CANT_FETCH_, uri));
    }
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

    synchronized (lock) {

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
      if (requirements.has(uri)) {
        return requirements.getPackageInfo(uri, version);
      }
      if (questionnaires.has(uri)) {
        return questionnaires.getPackageInfo(uri, version);
      }
      return null;
    }
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known Constants.URI_REGEX; anchored segments, safe")
  @SuppressWarnings("unchecked")
  public <T extends Resource> T fetchResourceWithExceptionByVersion(String cls, String uri, VersionResolutionRules rules, String version, CanonicalResource source) throws FHIRException {
    if (uri == null) {
      return null;
    }

    if ("StructureDefinition".equals(cls)) {
      uri = ProfileUtilities.sdNs(uri, null);
    }
    synchronized (lock) {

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
      if (cls == null || "Resource".equals(cls)) {
        if (structures.has(uri)) {
          return (T) structures.get(uri, version);
        }
        if (guides.has(uri)) {
          return (T) guides.get(uri, version);
        }
        if (capstmts.has(uri)) {
          return (T) capstmts.get(uri, version);
        }
        if (measures.has(uri)) {
          return (T) measures.get(uri, version);
        }
        if (libraries.has(uri)) {
          return (T) libraries.get(uri, version);
        }
        if (valueSets.has(uri)) {
          return (T) valueSets.get(uri, version);
        }
        if (codeSystems.has(uri)) {
          return (T) codeSystems.get(uri, version);
        }
        if (operations.has(uri)) {
          return (T) operations.get(uri, version);
        }
        if (searchParameters.has(uri)) {
          return (T) searchParameters.get(uri, version);
        }
        if (plans.has(uri)) {
          return (T) plans.get(uri, version);
        }
        if (maps.has(uri)) {
          return (T) maps.get(uri, version);
        }
        if (transforms.has(uri)) {
          return (T) transforms.get(uri, version);
        }
        if (actors.has(uri)) {
          return (T) actors.get(uri, version);
        }
        if (requirements.has(uri)) {
          return (T) requirements.get(uri, version);
        }
        if (questionnaires.has(uri)) {
          return (T) questionnaires.get(uri, version);
        }
        List<ResourceProxy> list = getResourcesForUrl(uri);
        if (!list.isEmpty()) {
          return (T) list.get(0).getResource();
        }
      } else if ("ImplementationGuide".equals(cls)) {
        return (T) guides.get(uri, version);
      } else if ("CapabilityStatement".equals(cls)) {
        return (T) capstmts.get(uri, version);
      } else if ("Measure".equals(cls)) {
        return (T) measures.get(uri, version);
      } else if ("Library".equals(cls)) {
        return (T) libraries.get(uri, version);
      } else if ("StructureDefinition".equals(cls)) {
        return (T) structures.get(uri, version);
      } else if ("StructureMap".equals(cls)) {
        return (T) transforms.get(uri, version);
      } else if ("Requirements".equals(cls)) {
        return (T) requirements.get(uri, version);
      } else if ("ActorDefinition".equals(cls)) {
        return (T) actors.get(uri, version);
      } else if ("ValueSet".equals(cls)) {
        return (T) valueSets.get(uri, version);
      } else if ("CodeSystem".equals(cls)) {
        return (T) codeSystems.get(uri, version);
      } else if ("NamingSystem".equals(cls)) {
        return (T) systems.get(uri, version);
      } else if ("ConceptMap".equals(cls)) {
        return (T) maps.get(uri, version);
      } else if ("PlanDefinition".equals(cls)) {
        return (T) plans.get(uri, version);
      } else if ("OperationDefinition".equals(cls)) {
        OperationDefinition od = operations.get(uri, version);
        return (T) od;
      } else if ("Questionnaire".equals(cls)) {
        return (T) questionnaires.get(uri, version);
      } else if ("SearchParameter".equals(cls)) {
        SearchParameter res = searchParameters.get(uri, version);
        return (T) res;
      }
      if ("CodeSystem".equals(cls) && codeSystems.has(uri)) {
        return (T) codeSystems.get(uri, version);
      }
      if ("ValueSet".equals(cls) && valueSets.has(uri)) {
        return (T) valueSets.get(uri, version);
      }

      if ("Questionnaire".equals(cls)) {
        return (T) questionnaires.get(uri, version);
      }
      if (cls == null) {
        //Regex sourced from known Constants.URI_REGEX; anchored segments, safe
        boolean uriMatchesKnown = uri.matches(Constants.URI_REGEX);
        if (uriMatchesKnown && !uri.contains("ValueSet")) {
          return null;
        }

        // it might be a special URL.
        if (Utilities.isAbsoluteUrl(uri) || uri.startsWith("ValueSet/")) {
          Resource res = null; // findTxValueSet(uri);
          if (res != null) {
            return (T) res;
          }
        }
        return null;
      }
      if (supportedCodeSystems.containsKey(uri)) {
        return null;
      }
      throw new FHIRException(formatMessage(I18nConstants.NOT_DONE_YET_CANT_FETCH_, uri));
    }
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
    synchronized (lock) {

      if (class_ == Resource.class || class_ == DomainResource.class || class_ == CanonicalResource.class || class_ == null) {
        res.addAll((List<T>) structures.getList());
        res.addAll((List<T>) guides.getList());
        res.addAll((List<T>) capstmts.getList());
        res.addAll((List<T>) measures.getList());
        res.addAll((List<T>) libraries.getList());
        res.addAll((List<T>) valueSets.getList());
        res.addAll((List<T>) codeSystems.getList());
        res.addAll((List<T>) operations.getList());
        res.addAll((List<T>) searchParameters.getList());
        res.addAll((List<T>) plans.getList());
        res.addAll((List<T>) maps.getList());
        res.addAll((List<T>) transforms.getList());
        res.addAll((List<T>) questionnaires.getList());
        res.addAll((List<T>) systems.getList());
        res.addAll((List<T>) actors.getList());
        res.addAll((List<T>) requirements.getList());
      } else if (class_ == ImplementationGuide.class) {
        res.addAll((List<T>) guides.getList());
      } else if (class_ == CapabilityStatement.class) {
        res.addAll((List<T>) capstmts.getList());
      } else if (class_ == Measure.class) {
        res.addAll((List<T>) measures.getList());
      } else if (class_ == Library.class) {
        res.addAll((List<T>) libraries.getList());
      } else if (class_ == StructureDefinition.class) {
        res.addAll((List<T>) structures.getList());
      } else if (class_ == StructureMap.class) {
        res.addAll((List<T>) transforms.getList());
      } else if (class_ == ValueSet.class) {
        res.addAll((List<T>) valueSets.getList());
      } else if (class_ == CodeSystem.class) {
        res.addAll((List<T>) codeSystems.getList());
      } else if (class_ == NamingSystem.class) {
        res.addAll((List<T>) systems.getList());
      } else if (class_ == ActorDefinition.class) {
        res.addAll((List<T>) actors.getList());
      } else if (class_ == Requirements.class) {
        res.addAll((List<T>) requirements.getList());
      } else if (class_ == ConceptMap.class) {
        res.addAll((List<T>) maps.getList());
      } else if (class_ == PlanDefinition.class) {
        res.addAll((List<T>) plans.getList());
      } else if (class_ == OperationDefinition.class) {
        res.addAll((List<T>) operations.getList());
      } else if (class_ == Questionnaire.class) {
        res.addAll((List<T>) questionnaires.getList());
      } else if (class_ == SearchParameter.class) {
        res.addAll((List<T>) searchParameters.getList());
      }
    }
    return res;
  }

  @Override
  public List<StructureDefinition> fetchSpecializations() {
    List<StructureDefinition> res = new ArrayList<>();
    synchronized (lock) {
      // the same resources in the same order as structures.getList(), but a definition that the package
      // index says is a constraint isn't loaded just to find that out. This has to give the same result
      // as filtering fetchResourcesByType(StructureDefinition.class), so keep the two in step
      for (CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr : structures.getCachedList()) {
        if (!"constraint".equals(cr.getDerivation())) {
          StructureDefinition sd = cr.getResource();
          if (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) {
            res.add(sd);
          }
        }
      }
    }
    return res;
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> List<T> fetchResourceVersionsByTypeAndUrl(Class<T> class_, String url) {

    List<T> res = new ArrayList<>();

    synchronized (lock) {

      if (class_ == Resource.class || class_ == DomainResource.class || class_ == CanonicalResource.class || class_ == null) {
        res.addAll((List<T>) structures.getVersionList(url));
        res.addAll((List<T>) guides.getVersionList(url));
        res.addAll((List<T>) capstmts.getVersionList(url));
        res.addAll((List<T>) measures.getVersionList(url));
        res.addAll((List<T>) libraries.getVersionList(url));
        res.addAll((List<T>) valueSets.getVersionList(url));
        res.addAll((List<T>) codeSystems.getVersionList(url));
        res.addAll((List<T>) operations.getVersionList(url));
        res.addAll((List<T>) searchParameters.getVersionList(url));
        res.addAll((List<T>) plans.getVersionList(url));
        res.addAll((List<T>) maps.getVersionList(url));
        res.addAll((List<T>) transforms.getVersionList(url));
        res.addAll((List<T>) questionnaires.getVersionList(url));
        res.addAll((List<T>) systems.getVersionList(url));
        res.addAll((List<T>) actors.getVersionList(url));
        res.addAll((List<T>) requirements.getVersionList(url));
      } else if (class_ == ImplementationGuide.class) {
        res.addAll((List<T>) guides.getVersionList(url));
      } else if (class_ == CapabilityStatement.class) {
        res.addAll((List<T>) capstmts.getVersionList(url));
      } else if (class_ == Measure.class) {
        res.addAll((List<T>) measures.getVersionList(url));
      } else if (class_ == Library.class) {
        res.addAll((List<T>) libraries.getVersionList(url));
      } else if (class_ == StructureDefinition.class) {
        res.addAll((List<T>) structures.getVersionList(url));
      } else if (class_ == StructureMap.class) {
        res.addAll((List<T>) transforms.getVersionList(url));
      } else if (class_ == ValueSet.class) {
        res.addAll((List<T>) valueSets.getVersionList(url));
      } else if (class_ == CodeSystem.class) {
        res.addAll((List<T>) codeSystems.getVersionList(url));
      } else if (class_ == NamingSystem.class) {
        res.addAll((List<T>) systems.getVersionList(url));
      } else if (class_ == ActorDefinition.class) {
        res.addAll((List<T>) actors.getVersionList(url));
      } else if (class_ == Requirements.class) {
        res.addAll((List<T>) requirements.getVersionList(url));
      } else if (class_ == ConceptMap.class) {
        res.addAll((List<T>) maps.getVersionList(url));
      } else if (class_ == PlanDefinition.class) {
        res.addAll((List<T>) plans.getVersionList(url));
      } else if (class_ == OperationDefinition.class) {
        res.addAll((List<T>) operations.getVersionList(url));
      } else if (class_ == Questionnaire.class) {
        res.addAll((List<T>) questionnaires.getVersionList(url));
      } else if (class_ == SearchParameter.class) {
        res.addAll((List<T>) searchParameters.getVersionList(url));
      }
    }
    return res;
  }

  protected IWorkerContextManager.IPackageLoadingTracker packageTracker;
  private boolean forPublication;
  private boolean cachingAllowed = true;

  public Resource fetchResourceById(String type, String uri, FhirPublication fhirVersion) {
    return fetchResourceById(type, uri);
  }

  @Override
  public Resource fetchResourceById(String type, String uri) {
    synchronized (lock) {
      String[] parts = uri.split("\\/");
      if (!Utilities.noString(type) && parts.length == 1) {
        if (allResourcesById.containsKey(type)) {
          ResourceProxy res = allResourcesById.get(type).get(parts[0]);
          return res == null ? null : res.getResource();
        } else {
          return null;
        }
      }
      if (parts.length >= 2) {
        if (!Utilities.noString(type)) {
          if (!type.equals(parts[parts.length - 2])) {
            throw new Error(formatMessage(I18nConstants.RESOURCE_TYPE_MISMATCH_FOR___, type, uri));
          }
        }
        return allResourcesById.get(parts[parts.length - 2]).get(parts[parts.length - 1]).getResource();
      } else {
        throw new Error(formatMessage(I18nConstants.UNABLE_TO_PROCESS_REQUEST_FOR_RESOURCE_FOR___, type, uri));
      }
    }
  }

  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceForReference) {
    try {
      return fetchResourceWithException(class_, uri, rules, version, sourceForReference);
    } catch (FHIRException e) {
      throw new Error(e);
    }
  }


  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules) {
    try {
      return fetchResourceWithException(class_, uri, rules, null, null);
    } catch (FHIRException e) {
      throw new Error(e);
    }
  }

  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version) {
    try {
      return fetchResourceWithExceptionByVersion(class_, uri, rules, version, null);
    } catch (FHIRException e) {
      throw new Error(e);
    }
  }

  /**
   * Thread safe: the lookup (fetchResourceWithExceptionByVersion) runs under the lock, including any lazy
   * loading of the resource. (A '#id' reference is resolved against the contained resources of the source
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
    synchronized (lock) {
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
    synchronized (lock) {
      definitionsChanged();
      Map<String, ResourceProxy> map = allResourcesById.get(fhirType);
      if (map == null) {
        map = new HashMap<String, ResourceProxy>();
        allResourcesById.put(fhirType, map);
      }
      if (map.containsKey(id)) {
        // this is a challenge because we might have more than one resource with this id (different versions).
        // The earlier entries with this id can have other urls, so the urls of all of them are unindexed
        for (ResourceProxy r = map.remove(id); r != null; r = r.replaced) {
          if (r.getUrl() != null) {
            unindexUrl(r.getUrl(), fhirType, id);
          }
          if (Utilities.existsInList(fhirType, "ValueSet", "CodeSystem")) {
            txDependencyChanged(r.getUrl(), r.getProxy() != null ? r.getProxy().getSupplements() : r.getResource() instanceof CodeSystem ? ((CodeSystem) r.getResource()).getSupplements() : null, true);
          }
        }
      }

      if (fhirType.equals("StructureDefinition")) {
        structures.drop(id);
        typeManager.reload();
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
      } else if (fhirType.equals("Requirements")) {
        requirements.drop(id);
      }
    }
  }


  public List<StructureDefinition> listStructures() {
    List<StructureDefinition> m = new ArrayList<StructureDefinition>();
    synchronized (lock) {
      structures.listAll(m);
    }
    return m;
  }

  public List<ValueSet> listValueSets() {
    List<ValueSet> m = new ArrayList<ValueSet>();
    synchronized (lock) {
      valueSets.listAll(m);
    }
    return m;
  }

  public List<CodeSystem> listCodeSystems() {
    List<CodeSystem> m = new ArrayList<CodeSystem>();
    synchronized (lock) {
      codeSystems.listAll(m);
    }
    return m;
  }

  public StructureDefinition getStructure(String code) {
    synchronized (lock) {
      return structures.get(code);
    }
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
    // thread safety: the type manager is only changed under the lock, so it's read under the lock too. The
    // snapshot is not generated under the lock: snapshots have to be generated before multi-threaded use
    // starts (see Thread Safety in the README), so this is normally a no-op
    StructureDefinition structureDefinition;
    synchronized (lock) {
      structureDefinition = typeManager.fetchTypeDefinition(typeName);
    }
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
    // thread safety: as fetchTypeDefinition
    synchronized (lock) {
      return typeManager.fetchTypeDefinition(typeName);
    }
  }

  void generateSnapshot(StructureDefinition structureDefinition, String breadcrumb) {
    if (structureDefinition != null && !structureDefinition.isGeneratedSnapshot()) {
      if (structureDefinition.isGeneratingSnapshot()) {
        throw new FHIRException("Attempt to fetch the profile " + structureDefinition.getVersionedUrl() + " while generating the snapshot for it");
      }
      try {

        // logger.logDebugMessage(LogCategory.GENERATE,"Generating snapshot for "+ structureDefinition.getVersionedUrl());

        // structureDefinition.setGeneratingSnapshot(true);
        try {
          cutils.generateSnapshot(structureDefinition);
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
    synchronized (lock) {
      return typeManager.getDefinitions(typeName);
    }
  }

  public boolean isPrimitiveType(String type) {
    synchronized (lock) {
      return typeManager.isPrimitive(type);
    }
  }

  public boolean isDataType(String type) {
    synchronized (lock) {
      return typeManager.isDataType(type);
    }
  }

  public boolean isTlogging() {
    return tlogging;
  }

  public void setTlogging(boolean tlogging) {
    this.tlogging = tlogging;
  }

  public UcumService getUcumService() {
    return ucumService;
  }

  public void setUcumService(UcumService ucumService) {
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

  @Override
  public Set<String> getBinaryKeysAsSet() {
    return binaries.keySet();
  }

  @Override
  public boolean hasBinaryKey(String binaryKey) {
    return binaries.containsKey(binaryKey);
  }

  @Override
  public byte[] getBinaryForKey(String binaryKey) {
    IByteProvider bp = binaries.get(binaryKey);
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
            new ContextUtilities(this).generateSnapshot(sd);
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

  public int getClientRetryCount() {
    return terminologyClientManager.getRetryCount();
  }

  public IWorkerContext setClientRetryCount(int value) {
    terminologyClientManager.setRetryCount(value);
    return this;
  }

  public TerminologyClientManager getTxClientManager() {
    return terminologyClientManager;
  }

  public TimeTracker clock() {
    return clock;
  }

  public int countAllCaches() {
    return codeSystems.size() + valueSets.size() + maps.size() + transforms.size() + structures.size() + measures.size() + libraries.size() +
      guides.size() + capstmts.size() + searchParameters.size() + questionnaires.size() + operations.size() + plans.size() +
      systems.size() + actors.size() + requirements.size();
  }

  public Set<String> getCodeSystemsUsed() {
    return codeSystemsUsed;
  }

  public IWorkerContextManager.ICanonicalResourceLocator getLocator() {
    return locator;
  }

  public void setLocator(IWorkerContextManager.ICanonicalResourceLocator locator) {
    this.locator = locator;
  }

  public String getUserAgent() {
    return userAgent;
  }

  protected void setUserAgent(String userAgent) {
    this.userAgent = userAgent;
    terminologyClientManager.setUserAgent(userAgent);
  }


  public IWorkerContextManager.IPackageLoadingTracker getPackageTracker() {
    return packageTracker;
  }

  public IWorkerContext setPackageTracker(IWorkerContextManager.IPackageLoadingTracker packageTracker) {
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
    forPublication = value;
  }

  public boolean isCachingAllowed() {
    return cachingAllowed;
  }

  public void setCachingAllowed(boolean cachingAllowed) {
    this.cachingAllowed = cachingAllowed;
  }

  @Override
  public IOIDServices.OIDSummary urlsForOid(String oid, String resourceType) {
    IOIDServices.OIDSummary set = urlsForOid(oid, resourceType, true);
    if (set.getDefinitions().size() > 1) {
      set = urlsForOid(oid, resourceType, false);
    }
    return set;
  }

  public IOIDServices.OIDSummary urlsForOid(String oid, String resourceType, boolean retired) {
    IOIDServices.OIDSummary summary = new IOIDServices.OIDSummary();
    if (oid != null) {
      if (oidCacheManual.containsKey(oid)) {
        summary.addOIDs(oidCacheManual.get(oid));
      }
      for (OIDSource os : oidSources) {
        if (os.db == null) {
          os.db = connectToOidSource(os.folder);
        }
        if (os.db != null) {
          try {
            PreparedStatement psql = resourceType == null ?
              os.db.prepareStatement("Select TYPE, URL, VERSION, Status from OIDMap where OID = ?") :
              os.db.prepareStatement("Select TYPE, URL, VERSION, Status from OIDMap where TYPE = '" + resourceType + "' and OID = ?");
            psql.setString(1, oid);
            ResultSet rs = psql.executeQuery();
            while (rs.next()) {
              if (retired || !"retired".equals(rs.getString(4))) {
                String rt = rs.getString(1);
                String url = rs.getString(2);
                String version = rs.getString(3);
                String status = rs.getString(4);
                summary.addOID(new IOIDServices.OIDDefinition(rt, oid, url, version, os.pid, status));
              }
            }
          } catch (Exception e) {
            // nothing, there would alreagy have been an error
            //          e.printStackTrace();
          }
        }
      }

      switch (oid) {
        case "2.16.840.1.113883.6.1":
          summary.addOID(new IOIDServices.OIDDefinition("CodeSystem", "2.16.840.1.113883.6.1", "http://loinc.org", null, null, null));
          break;
        case "2.16.840.1.113883.6.8":
          summary.addOID(new IOIDServices.OIDDefinition("CodeSystem", "2.16.840.1.113883.6.8", "http://unitsofmeasure.org", null, null, null));
          break;
        case "2.16.840.1.113883.6.96":
          summary.addOID(new IOIDServices.OIDDefinition("CodeSystem", "2.16.840.1.113883.6.96", "http://snomed.info/sct", null, null, null));
          break;
        default:
      }
    }
    summary.sort();
    return summary;
  }

  private Connection connectToOidSource(String folder) {
    try {
      File ff = ManagedFileAccess.file(folder);
      File of = ManagedFileAccess.file(Utilities.path(ff.getAbsolutePath(), ".oid-map-2.db"));
      if (!of.exists()) {
        OidIndexBuilder oidBuilder = new OidIndexBuilder(ff, of);
        oidBuilder.build();
      }
      return DriverManager.getConnection("jdbc:sqlite:" + of.getAbsolutePath());
    } catch (Exception e) {
      return null;
    }
  }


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
    requirements.unload();
    systems.unload();

    binaries.clear();
    validationCache.clear();
    txCache.unload();
    // release any server-side terminology caches we started (best-effort)
    if (terminologyClientManager != null) {
      terminologyClientManager.shutdown();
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
      if (txCache.hasValueSet(canonical)) {
        svs = txCache.getValueSet(canonical);
      } else {
        svs = terminologyClientManager.findValueSetOnServer(canonical);
        txCache.cacheValueSet(canonical, svs, !terminologyClientManager.lookupFailed(canonical));
      }
      if (svs != null) {
        String web = ExtensionUtilities.readStringExtension(svs.getVs(), ExtensionDefinitions.EXT_WEB_SOURCE_OLD, ExtensionDefinitions.EXT_WEB_SOURCE_NEW);
        if (web == null) {
          web = Utilities.pathURL(svs.getServer(), "ValueSet", svs.getVs().getIdBase());
        }
        svs.getVs().setWebPath(web);
        svs.getVs().setUserData(UserDataNames.render_external_link, svs.getServer()); // so we can render it differently
      }
      if (svs == null) {
        return null;
      } else {
        cacheResource(svs.getVs());
        return (T) svs.getVs();
      }
    } else if (class_ == CodeSystem.class) {
      TerminologyCache.SourcedCodeSystem scs = null;
      if (txCache.hasCodeSystem(canonical)) {
        scs = txCache.getCodeSystem(canonical);
      } else {

        scs = terminologyClientManager.findCodeSystemOnServer(canonical);
        txCache.cacheCodeSystem(canonical, scs, !terminologyClientManager.lookupFailed(canonical));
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
      if (scs == null) {
        return null;
      } else {
        cacheResource(scs.getCs());
        return (T) scs.getCs();
      }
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
      synchronized (lock) {
        if (class_ == Resource.class || class_ == null) {
          List<ResourceProxy> list = allResourcesByUrl.get(uri);
          if (list != null) {
            for (ResourceProxy r : list) {
              if (uri.equals(r.getUrl())) {
                res.add((T) r.getResource());
              }
            }
          }
        }
        if (class_ == ImplementationGuide.class || class_ == Resource.class || class_ == null) {
          for (ImplementationGuide cr : guides.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == CapabilityStatement.class || class_ == Resource.class || class_ == null) {
          for (CapabilityStatement cr : capstmts.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == Measure.class || class_ == Resource.class || class_ == null) {
          for (Measure cr : measures.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == Library.class || class_ == Resource.class || class_ == null) {
          for (Library cr : libraries.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == StructureDefinition.class || class_ == Resource.class || class_ == null) {
          for (StructureDefinition cr : structures.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == StructureMap.class || class_ == Resource.class || class_ == null) {
          for (StructureMap cr : transforms.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == NamingSystem.class || class_ == Resource.class || class_ == null) {
          for (NamingSystem cr : systems.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == ValueSet.class || class_ == Resource.class || class_ == null) {
          for (ValueSet cr : valueSets.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == CodeSystem.class || class_ == Resource.class || class_ == null) {
          for (CodeSystem cr : codeSystems.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == ConceptMap.class || class_ == Resource.class || class_ == null) {
          for (ConceptMap cr : maps.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == ActorDefinition.class || class_ == Resource.class || class_ == null) {
          for (ActorDefinition cr : actors.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == Requirements.class || class_ == Resource.class || class_ == null) {
          for (Requirements cr : requirements.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == PlanDefinition.class || class_ == Resource.class || class_ == null) {
          for (PlanDefinition cr : plans.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == OperationDefinition.class || class_ == Resource.class || class_ == null) {
          for (OperationDefinition cr : operations.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == Questionnaire.class || class_ == Resource.class || class_ == null) {
          for (Questionnaire cr : questionnaires.getForUrl(uri)) {
            res.add((T) cr);
          }
        } else if (class_ == SearchParameter.class || class_ == Resource.class || class_ == null) {
          for (SearchParameter cr : searchParameters.getForUrl(uri)) {
            res.add((T) cr);
          }
        }
      }
    }
    return res;
  }

  public void setLocale(Locale locale) {
    super.setLocale(locale);
    if (locale == null) {
      return;
    }
    final String languageTag = locale.toLanguageTag();
    if ("und".equals(languageTag)) {
      throw new FHIRException("The locale " + locale.toString() + " is not valid");
    }

    if (expansionParameters.get() == null) {
      return;
    }

    /*
    If displayLanguage is an existing parameter, we check to see if it was added automatically or explicitly set by
    the user

      * If it was added automatically, we update it to the new locale
      * If it was set by the user, we do not update it.

    In both cases, we are done.
    */

    Parameters newExpansionParameters = copyExpansionParametersWithUserData();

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
      this.expansionParameters.set(newExpansionParameters);
      return;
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
    this.expansionParameters.set(newExpansionParameters);
  }

  private Parameters copyExpansionParametersWithUserData() {
    Parameters newExpansionParameters = new Parameters();
    // Copy all existing parameters include userData (not usually included in copyies)
    if (this.expansionParameters.get() != null && this.expansionParameters.get().hasParameter()) {
      for (ParametersParameterComponent expParameter : this.expansionParameters.get().getParameterList()) {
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
      if (txLog != null) {
        txLog.clearLastId();
      }
      return tc.send(again -> tc.getClient().validateResource(vs));
    }
    return null;
  }


  public List<String> getSuppressedMappings() {
    return suppressedMappings;
  }

  public void setSuppressedMappings(List<String> suppressedMappings) {
    this.suppressedMappings = suppressedMappings;
    this.cutils.setSuppressedMappings(suppressedMappings);
  }

  public ContextUtilities getCutils() {
    return cutils;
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

  public IOIDServices oidServices() {
    return this;
  }

  public IWorkerContextManager getManager() {
    return this;
  }

  public long getDefinitionsVersion() {
    return definitionsVersion;
  }

  private void definitionsChanged() {
    synchronized (lock) {
      definitionsVersion++;
      analyses.clear();
      cachedResourceNames = null;
      cachedResourceNameSet = null;
    }
  }

  public void storeAnalysis(Class className, Object analysis) {
    synchronized (lock) {
      analyses.put(className.getName(), analysis);
    }
  }

  @Override
  public void storeAnalysis(Class className, Object analysis, long startingDefinitionsVersion) {
    synchronized (lock) {
      // checked and stored together, holding the lock that a change takes: a change either happened before this (and the
      // version differs), or comes after (and clears it)
      if (definitionsVersion == startingDefinitionsVersion) {
        analyses.put(className.getName(), analysis);
      }
    }
  }

  public Object retrieveAnalysis(Class className) {
    synchronized (lock) {
      return analyses.get(className.getName());
    }
  }

  /**
   * testing only
   *
   * @param txLog
   */
  public void setTxLog(ToolingClientLogger txLog) {
  }
}