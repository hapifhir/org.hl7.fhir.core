package org.hl7.fhir.services.context;

import org.fhir.ucum.UcumService;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.profilemodel.PEBuilder;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.utilities.TimeTracker;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.validation.ValidationOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;


/**
 * This is the standard interface used for access to underlying FHIR
 * services through the tools and utilities provided by the reference
 * implementation. 
 *
 * You need to provide an implementation of IWorkerContext in order to use
 * the following features:
 *
 *  - FHIRPath Engine
 *  - Rendering
 *  - Terminology functions
 *  - Validation
 *  - Version Comparison
 *
 * The class SimpleWorkerContext provides a fully functional implementation
 * that is tied to the use of a local filesystem based package management context.
 * The primary reason to not use the SimpleWorkerContext class is to store resources
 * and packages somewhere other than the local filesystem
 *
 * SimpleWorkerContext (org.hl7.fhir.standalone) is NOT thread safe, and is not meant
 * to be: it assumes a single thread, and loads and derives things lazily on first use.
 * See "Thread Safety" in the README for the threading contract of the R6 modules.
 *
 * If you provide your own implementation, you need to handle packages properly in
 * order to get correct version resolution
 *  
 * @author Grahame
 */

public interface IWorkerContext {

  //region General Properties

  /**
   * The model context for this WorkerContext (does not change during the lifetime of the context)
   *
   * @return
   */
  public IModelContext getModelContext();

  /**
   * This returns the main/core version that is in use - a draft version of R6 or more recent
   * @return
   */
  @Nonnull
  public String getFHIRVersion();

  /**
   * The context increments this anytime any definitions change. (that is, any
   * resources are made available through the fetch*() methods, or removed
   * from being available)
   * <p/>
   * Consumers can track this and reload any cached analysis if the value changes
   * Consumers of the IWorkerContext in the core library do this, and it makes a
   * significant difference to performance
   * <p/>
   * Contexts that aren't in a good position to track the content can just return a
   * serially incrementing number, but then the performance benefits of caching will
   * be lost
   *
   * @return a number that changes each time the content that the context represents changes
   */
  public long getDefinitionsVersion();

  /**
   * returns true if the context can store analysis for consumers of the context, so that they know whether to make use of this feature
   *
   * note: as a side effect, implementations that return true for this must override fetchResourceRaw() and not generate a snapshot doing so.
   * @return
   */
  public default boolean canStoreAnalysis() {
    return false;
  }

  /**
   * as an alternative to tracking, the context can store analysis for consumers of the context,
   * and return them if the loaded set hasn't changed
   *
   * @param className - the class name asking for analysis to be stored
   * @param analysis the object to store if there's been a change
   */
  public void storeAnalysis(Class className, Object analysis);

  /**
   * as an alternative to tracking, the context can store analysis for consumers of the context,
   * and return them if the loaded set hasn't changed
   *
   * @param className - the class name asking for analysis to be stored
   * @return the object previously stored, if there's been no change
   */
  public Object retrieveAnalysis(Class className);

  /**
   * As storeAnalysis(className, analysis), for an analysis that was worked out from the definitions as they were when
   * getDefinitionsVersion() was startingDefinitionsVersion (asked before the work started). If they've changed since -
   * something was loaded while it was being worked out - the analysis may be out of date, and it isn't kept (the
   * caller can still use it). Without this, an analysis that missed what was just loaded could be kept until the next
   * time something was loaded
   *
   * A context that doesn't track this stores the analysis anyway
   *
   * @param className - the class name asking for analysis to be stored
   * @param analysis the object to store
   * @param startingDefinitionsVersion the value of getDefinitionsVersion() before the analysis was started
   */
  default void storeAnalysis(Class className, Object analysis, long startingDefinitionsVersion) {
    storeAnalysis(className, analysis);
  }

  /**
   * @return The URL that points to the base specification for the version loaded
   */
  public String getSpecUrl();

  /**
   * @return the locale used when creating messages and invoking the terminology server
   */
  Locale getLocale();

  /**
   * @return the logging service configured for the context
   */
  public ILoggingService getLogger();

  /**
   * @return Get the UCUM service that provides access to units of measure reasoning services (if available)
   */
  public UcumService getUcumService();

  /**
   * @return a handle to provide information about OIDs known to the context (if available)
   */
  public IOIDServices oidServices();

  /**
   * if this returns null, the context is frozen (usually for threading concerns on the server)
   *
   * If you're considering not providing this service, the context can't load stuff on the fly
   * so you need to take care to load everything in advance. In particular, pay attention to
   * cross-version packages
   *
   * Also, beware of the impact of lazy-loading on thread safety
   *
   * @return the manager that can be used to load / unload content from the context
   */
  public IWorkerContextManager getManager();

  //endregion

  //region Binary and Messaging Support

  /**
   * Access to the contexts internationalised error messages
   *
   * For rendering internationalization, see RenderingContext
   *
   * Use String.format() functionality
   *
   * @param theMessage
   * @param theMessageArguments
   * @return the formatted message
   */
  String formatMessage(String theMessage, Object... theMessageArguments);

  /**
   * Access to the contexts internationalised error messages for messages
   * with a key plural property.
   *
   * There's no support for more than one plural property, so messages are designed accordingly
   *
   * For rendering internationalization, see RenderingContext
   *
   * Use String.format() functionality
   *
   * @param theMessage
   * @param theMessageArguments
   * @return the formatted message
   */
  String formatMessagePlural(Integer pluralNum, String theMessage, Object... theMessageArguments);


  /**
   * Returns a set of keys that can be used to get binaries from this context.
   * In general, the binaries come from the loaded packages (mostly the pubpack)
   *
   * @return a set of binaries or null
   */
  public Set<String> getBinaryKeysAsSet();

  /**
   * Returns true if this worker context contains a binary for this key.
   *
   * @param binaryKey
   * @return true if binary is available for this key
   */
  public boolean hasBinaryKey(String binaryKey);

  /**
   * Returns the binary for the key
   * @param binaryKey
   * @return the content, or null if there is none. It is READ ONLY: this may be the context's own array, not a copy,
   *   and every other user of the context gets the same one
   */
  public byte[] getBinaryForKey(String binaryKey);

  //endregion

  //region Package Services

  /**
   * @return true if the nominated package has been loaded
   */
  public boolean hasPackage(String id, String ver);

  /**
   * @return true if the nominated package has been loaded (by id and version)
   */
  public boolean hasPackage(PackageInformation pack);

  /**
   * @return package information for nominated package
   */
  public PackageInformation getPackage(String id, String ver);

  /**
   * Note: take care with this method - there are multiple packages with the same
   * canonical (different sub-packages, different versions)
   *
   * @param url - canonical URL
   * @return - package information for the most recent package with the given canonical
   */
  public PackageInformation getPackageForUrl(String url);

//endregion

  //region Type Management Services

  public IContextTypeServices typeServices();

  /**
   * moved to IContextTypeServices
   * @return a list of the resource names defined for this version (sorted alphabetically)
   */
  @Deprecated(forRemoval = true)
  public List<String> getResourceNames();

  /**
   * moved to IContextTypeServices
   * Thread safe: implementations must allow this to be called from any thread
   * 
   * @return a set of the resource names defined for this version (don't change it)
   */
  @Deprecated(forRemoval = true)
  public Set<String> getResourceNamesAsSet();

  /**
   * moved to IContextTypeServices
   * return whether type is primitive type. This is called a lot, and needs a high performance implementation
   * @param type
   * @return
   */
  @Deprecated(forRemoval = true)
  public boolean isPrimitiveType(String type);

  /**
   * moved to IContextTypeServices
   * return whether type is data type. This is called a lot, and needs a high performance implementation
   * @param type
   * @return
   */
  @Deprecated(forRemoval = true)
  public boolean isDataType(String type);

  /**
   * This is a short cut for fetchResource(StructureDefinition.class, ...)
   * but it accepts a typename - that is, it resolves based on StructureDefinition.type
   * or StructureDefinition.url. This only resolves to http://hl7.org/fhir/StructureDefinition/{typename}
   *
   * @param typeName
   * @return type (or exception if there is multiple candidates
   */
  public StructureDefinition fetchTypeDefinition(String typeName);

  /**
   * As fetchTypeDefinition, but without generating the snapshot of the type definition: for when only the type
   * definition's own properties are needed (its extensions, kind etc), including while its snapshot is being generated
   * (e.g. a logical model with elements whose type is the model itself)
   *
   * The default is for contexts that don't generate snapshots on demand
   *
   * @param typeName
   * @return the type definition, or null
   */
  default public StructureDefinition fetchTypeDefinitionRaw(String typeName) {
    return fetchTypeDefinition(typeName);
  }

  /**
   * This finds all the structure definitions that have the given typeName
   *
   * @param typeName
   * @return
   */
  public List<StructureDefinition> fetchTypeDefinitions(String typeName);

  //endregion

  //region Canonical Resource Fetchers

  /**
   * This region provides access to CanonicalResources loaded into the context.
   * For non-canonical resources, see the next region.
   *
   * In general, fetch a resource takes 4 properties:
   *   - the class of resource wanted (a generics thing - Resource.class, or a particular class)
   *   - the URL of the canonical resource
   *   - the version of the resource
   *   - the source of the reference
   *
   *  The URL may contain the version using the |version suffix. It's an error to provide both the suffix and a version.
   *  version can be in either place for ease of use acros different scenarios; in practice, it's generally best to not
   *  worry about it being in both places - it should not be and if it is, it's an error in the resource content, and
   *  just let this routine return an error if it is
   *
   *  If no version is provided in either parameter, then the latest known resource will be returned using a general
   *  heuristic based on the provided version algorithm etc.
   *
   *  The source of the reference gives a package context for the resolution, since the
   *  package context drives the version determination. It should always be provided if the
   *  reference being fetched come from another resource.
   */

  /**
   * find whether a resource is available. the principal use of this method is to find whether
   * a resource is known without actually loading it.
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @return if the resource is known
   *
   * Thread safe: implementations must allow this to be called from any thread
   */
  public <T extends Resource> boolean hasResource(Class<T> class_, String uri);

  /**
   * find whether a resource is available. the principal use of this method is to find whether
   * a resource is known without actually loading it.
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   * @return if the resource is known
   */
  public <T extends Resource> boolean hasResource(Class<T> class_, String uri, String version, Resource sourceOfReference);

  /**
   * Fetch (load if necessary) an identified resource. The most common use of this is to access the
   * standard conformance resources that are part of the standard - structure 
   * definitions, value sets, concept maps, etc.
   **
   * The URI can have one of 3 formats:
   *  - a full URL e.g. http://acme.org/fhir/ValueSet/[id]
   *  - a relative URL e.g. ValueSet/[id]
   *  - a logical id e.g. [id]
   *  
   * It's an error if the second form doesn't agree with class_. It's an 
   * error if class_ is null for the last form
   * 
   * class can be Resource, DomainResource or CanonicalResource, which means resource of all kinds
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use            
   * @return the resource if known (or null)
   */
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules);
  @Deprecated(since="2026-03-10") default public <T extends Resource> T fetchResource(Class<T> class_, String uri) {
    return fetchResource(class_, uri, VersionResolutionRules.defaultRule());
  }

  /**
   * Fetch (load if necessary) an identified resource. The most common use of this is to access the
   * standard conformance resources that are part of the standard - structure
   * definitions, value sets, concept maps, etc.
   **
   * The URI can have one of 3 formats:
   *  - a full URL e.g. http://acme.org/fhir/ValueSet/[id]
   *  - a relative URL e.g. ValueSet/[id]
   *  - a logical id e.g. [id]
   *
   * It's an error if the second form doesn't agree with class_. It's an
   * error if class_ is null for the last form
   *
   * class can be Resource, DomainResource or CanonicalResource, which means resource of all kinds
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   * @return if the resource is known
   */
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceOfReference);
  @Deprecated(since="2026-03-10") default public <T extends Resource> T fetchResource(Class<T> class_, String uri, String version, Resource sourceOfReference) {
    return fetchResource(class_, uri, VersionResolutionRules.defaultRule(), version, sourceOfReference);
  };

  /**
   * Fetch (load if necessary) an identified resource. The most common use of this is to access the
   * standard conformance resources that are part of the standard - structure
   * definitions, value sets, concept maps, etc.
   **
   * The URI can have one of 3 formats:
   *  - a full URL e.g. http://acme.org/fhir/ValueSet/[id]
   *  - a relative URL e.g. ValueSet/[id]
   *  - a logical id e.g. [id]
   *
   * It's an error if the second form doesn't agree with class_. It's an
   * error if class_ is null for the last form
   *
   * class can be Resource, DomainResource or CanonicalResource, which means resource of all kinds
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @return the resource if known (or an exception will be thrown)
   */
  public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri, VersionResolutionRules rules) throws FHIRException;
  @Deprecated(since="2026-03-10")  default public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri) throws FHIRException {
    return fetchResourceWithException(class_, uri, VersionResolutionRules.defaultRule());
  }

  /**
   * Fetch (load if necessary) an identified resource. The most common use of this is to access the
   * standard conformance resources that are part of the standard - structure
   * definitions, value sets, concept maps, etc.
   **
   * The URI can have one of 3 formats:
   *  - a full URL e.g. http://acme.org/fhir/ValueSet/[id]
   *  - a relative URL e.g. ValueSet/[id]
   *  - a logical id e.g. [id]
   *
   * It's an error if the second form doesn't agree with class_. It's an
   * error if class_ is null for the last form
   *
   * class can be Resource, DomainResource or CanonicalResource, which means resource of all kinds
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   * @return if the resource is known. Will throw an exception if the resource is not known
   */
  public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource sourceOfReference) throws FHIRException;
  @Deprecated(since="2026-03-10") default public <T extends Resource> T fetchResourceWithException(Class<T> class_, String uri, String version, Resource sourceOfReference) throws FHIRException {
    return fetchResourceWithException(class_, uri, VersionResolutionRules.defaultRule(), version, sourceOfReference);
  }

  /**
   * Find an identified resource, but do not do any processing on it.
   * The usual processing that happens is ensuring that the snapshot is
   * generated before returning it; This routine is used in the snapshot
   * generation routines to avoid circular dependency challenges generating
   * snapshots.

   * The URI can have one of 3 formats:
   *  - a full URL e.g. http://acme.org/fhir/ValueSet/[id]
   *  - a relative URL e.g. ValueSet/[id]
   *  - a logical id e.g. [id]
   *
   * It's an error if the second form doesn't agree with class_. It's an
   * error if class_ is null for the last form
   *
   * class can be Resource, DomainResource or CanonicalResource, which means resource of all kinds
   *
   * @param class_ the type of resource
   * @param uri the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @return the resource if known (or an exception will be thrown)
   */
  public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri, VersionResolutionRules rules);
  @Deprecated(since="2026-03-10") default public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri) {
    return fetchResourceRaw(class_, uri, VersionResolutionRules.defaultRule());
  }

  /**
   * Fetch all the resources of a particular type. if class == (null | Resource | DomainResource | CanonicalResource) return everything
   *
   * Note: this forces every resource to be loaded; this might take a very long time. Some implementations
   * require some flag to be set elsewhere to allow this method to be called for some types to prevent the
   * method from accidentally being called (ValueSets can take minutes to load, since there are so many in scope)
   *
   * @param class_ the type of resource to load
   * @return all the resources
   */
  public <T extends Resource> List<T> fetchResourcesByType(Class<T> class_);

  /**
   * The StructureDefinitions that define types ({@code derivation = specialization}), in the order
   * {@code fetchResourcesByType(StructureDefinition.class)} returns them.
   *
   * A context that loads its resources lazily can skip loading the ones it already knows to be
   * constraints, which are most of them.
   *
   * @return the StructureDefinitions whose derivation is specialization
   */
  public default List<StructureDefinition> fetchSpecializations() {
    List<StructureDefinition> res = new ArrayList<>();
    for (StructureDefinition sd : fetchResourcesByType(StructureDefinition.class)) {
      if (sd.getDerivation() == StructureDefinition.TypeDerivationRule.SPECIALIZATION) {
        res.add(sd);
      }
    }
    return res;
  }

  /**
   * Fetch all the versions of a resource.
   *
   * @param class_ the type of resource to load
   * @return all the resources
   */
  public <T extends Resource> List<T> fetchResourceVersions(Class<T> class_, String url);

  //endregion

  //region Terminology services

  /**
   this first does a fetch resource, and if nothing is found, looks in the
   * terminology eco-system for a matching definition for the resource
   * <p>
   * Limitations of use: a resource acquired this way is a <b>definition</b>, fetched from
   * whichever server the ecosystem resolved - it is not a substitute for the server that
   * hosts it. For CodeSystems in particular, the copy does not carry the supplements
   * (language packs etc.) loaded on the servers, and it is not kept current. For that
   * reason the terminology processing layer (validation / expansion) must not use this
   * method to acquire CodeSystem content to compute answers from - it uses
   * {@link IWorkerContext#fetchResource(Class, String, VersionResolutionRules)}
   * (local content only) and routes operations to the appropriate server instead, so that
   * supplements, languages and authority are honoured (see 'Language Specific Claims' in
   * the tx ecosystem IG). Retrieving ValueSet definitions this way is fine and necessary
   * (they carry no supplement dimension, and are needed client-side for the tx-resource
   * flow), as is retrieving definitions for rendering and metadata purposes.
   * @param class_ the type of resource
   * @param canonical the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   */
  public <T extends Resource> T findTxResource(Class<T> class_, String canonical, VersionResolutionRules rules);
  @Deprecated(since="2026-03-10") default public <T extends Resource> T findTxResource(Class<T> class_, String canonical) {
    return findTxResource(class_, canonical, VersionResolutionRules.defaultRule());
  }

  /**
   * this first does a fetch resource, and if nothing is found, looks in the
   * terminology eco-system for a matching definition for the resource
   * <p>
   * Limitations of use: a resource acquired this way is a <b>definition</b>, fetched from
   * whichever server the ecosystem resolved - it is not a substitute for the server that
   * hosts it. For CodeSystems in particular, the copy does not carry the supplements
   * (language packs etc.) loaded on the servers, and it is not kept current. For that
   * reason the terminology processing layer (validation / expansion) must not use this
   * method to acquire CodeSystem content to compute answers from - it uses
   * {@link IWorkerContext#fetchResource(Class, String, VersionResolutionRules, String, Resource)}
   * (local content only) and routes operations to the appropriate server instead, so that
   * supplements, languages and authority are honoured (see 'Language Specific Claims' in
   * the tx ecosystem IG). Retrieving ValueSet definitions this way is fine and necessary
   * (they carry no supplement dimension, and are needed client-side for the tx-resource
   * flow), as is retrieving definitions for rendering and metadata purposes.
   * @param class_ the type of resource
   * @param canonical the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   */
  public <T extends Resource> T findTxResource(Class<T> class_, String canonical, VersionResolutionRules rules, String version, Resource sourceOfReference);
  @Deprecated(since="2026-03-10") default public <T extends Resource> T findTxResource(Class<T> class_, String canonical, String version, Resource sourceOfReference) {
    return findTxResource(class_, canonical, VersionResolutionRules.defaultRule(), version, sourceOfReference);
  }

  /**
   * Get a copy of the expansion parameters to be passed through the terminology server when txServer calls are made
   *
   * You can change these - it's not setting the underlying expansion parameters (see IWorkerContextManager)
   *
   * Note that the Validation Options override these when they are specified on validateCode
   */
  public Parameters getExpansionParameters();

  /**
   * Find the code system definition for the nominated system uri. 
   * return null if there isn't one (then the tool might try 
   * supportsSystem)
   * 
   * This is a short cut for fetchResource(CodeSystem.class, system)
   *
   * @param system the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @return
   */
  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules);
  @Deprecated(since="2026-03-10") default public CodeSystem fetchCodeSystem(String system) {
    return fetchCodeSystem(system, VersionResolutionRules.defaultRule());
  }

  /**
   * Find the code system definition for the nominated system uri.
   * return null if there isn't one (then the tool might try
   * supportsSystem)
   *
   * This is a short cut for fetchResource(CodeSystem.class, system, version, sourceOfReference)
   * @param system the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   * @param checkForImplicits whether to look for resources that define implicit code systems (see R6 CodeSystem documentation).
   *
   * In general, checkForImplicits should be true, but there's cases where you definitely don't want implicits for various reasons.
   *
   */
  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules, String version, Resource sourceOfReference, boolean checkForImplicits);
  public CodeSystem fetchCodeSystem(String system, VersionResolutionRules rules, String version, Resource sourceOfReference);
  @Deprecated(since="2026-03-10") default public CodeSystem fetchCodeSystem(String system, String version, Resource sourceOfReference) {
    return fetchCodeSystem(system, VersionResolutionRules.defaultRule(), version, sourceOfReference);
  }

  /**
   * Like fetchCodeSystem, except that the context will find any CodeSysetm supplements and merge them into the
   * definition that's returned
   * <p>
   * A supplement is not a code system: if what is found is a supplement (the url is a supplement's, or a supplement
   * has the url of the code system it supplements), this throws a FHIRException that says so
   * @param system the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   */
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules);
  @Deprecated(since="2026-03-10") default public CodeSystem fetchSupplementedCodeSystem(String system) {
    return fetchSupplementedCodeSystem(system, VersionResolutionRules.defaultRule());
  }

  /**
   * Like fetchCodeSystem, except that the context will find any appropriate CodeSystem supplements and merge them into the
   * definition that's returned
   *
   * appropriate means:
   *  - found in specified supplements, which should be built from parameters and value set extensions
   *  - marked as a langpack in the supplement
   * <p>
   * A supplement is not a code system: if what is found is a supplement (the url is a supplement's, or a supplement
   * has the url of the code system it supplements), this throws a FHIRException that says so
   * @param system the URL of the resource, optionally with a |version suffix
   * @param rules - additional rules that apply when resolving the version to use
   * @param version the version. Don't provide both a version and a |version suffix
   * @param sourceOfReference where the reference was found (if the reference is in a resource)
   */
  public CodeSystem fetchSupplementedCodeSystem(String system, VersionResolutionRules rules, String version, List<String> specifiedSupplements, Resource sourceOfReference);
  @Deprecated(since="2026-03-10") default public CodeSystem fetchSupplementedCodeSystem(String system, String version, List<String> specifiedSupplements, Resource sourceOfReference) {
    return fetchSupplementedCodeSystem(system, VersionResolutionRules.defaultRule(), version, specifiedSupplements, sourceOfReference);
  }

  /**
   * The CodeSystem supplements whose {@code supplements} is the given system (with no version), or, when a
   * version is given, the given system with that version (system|version). Every loaded version of each
   * supplement is returned; the caller chooses between them. Unlike fetchSupplementedCodeSystem, this doesn't
   * need the supplemented CodeSystem to be loaded (e.g. supplements for urn:ietf:bcp:47)
   *
   * A context that indexes supplements loads only the matching ones; the default implementation iterates all
   * the CodeSystems, which loads them all.
   *
   * @param system the URL of the supplemented code system, without a |version suffix
   * @param version the version of the supplemented code system, or null
   * @return the matching supplements (never null)
   */
  public default List<CodeSystem> fetchSupplementsFor(String system, String version) {
    List<CodeSystem> res = new ArrayList<>();
    String versioned = version == null ? null : system + "|" + version;
    for (CodeSystem cs : fetchResourcesByType(CodeSystem.class)) {
      if (cs.getContent() == Enumerations.CodeSystemContentMode.SUPPLEMENT && cs.hasSupplements()
          && (cs.getSupplements().equals(system) || cs.getSupplements().equals(versioned))) {
        res.add(cs);
      }
    }
    return res;
  }

  /**
   * ValueSet Expansion - see $expand
   *
   * Note that caching makes a real performance difference, so turn it off with care.
   *
   * @param source - the valueset to expand
   * @param cacheOk - whether to look in the cache for an expansion
   * @param heiarchical - whether to accept a heirarchical expansion
   * The result is shared with other callers and threads, so don't change it: see {@link ValueSetExpansionOutcome}.
   *
   * @return the expansion, or information about how the expansion failed
   */
  @Deprecated
  public ValueSetExpansionOutcome expandVS(ValueSet source, boolean cacheOk, boolean heiarchical);


  /**
   * ValueSet Expansion - see $expand
   *
   * Note that caching makes a real performance difference, so turn it off with care.
   *
   * @param options - controls the expansion process (overrides expansion parameters)
   * @param source - the valueset to expand
   * The result is shared with other callers and threads, so don't change it: see {@link ValueSetExpansionOutcome}.
   *
   * @return the expansion, or information about how the expansion failed
   */
  public ValueSetExpansionOutcome expandVS(ExpansionOptions options, ValueSet source);

  /**
   * ValueSet Expansion - see $expand
   *
   * Note that caching makes a real performance difference, so turn it off with care.
   *
   * @param source - the valueset to expand
   * @param cacheOk - whether to look in the cache for an expansion
   * @param heiarchical - whether to accept a heirarchical expansion
   * @param count - maximum concepts to return
   * The result is shared with other callers and threads, so don't change it: see {@link ValueSetExpansionOutcome}.
   *
   * @return the expansion, or information about how the expansion failed
   */
  @Deprecated
  public ValueSetExpansionOutcome expandVS(ValueSet source, boolean cacheOk, boolean heiarchical, int count);

  /**
   * ValueSet Expansion - see $expand
   *
   * Note that caching makes a real performance difference, so turn it off with care.
   *
   * This isn't quite the same as findTxResource+expand because if the uri can't be
   * resolved, it'll be passed to the terminology service directly, and some terminology
   * servers will expand value sets that they won't return.
   *
   * @param options - controls the expansion process (overrides expansion parameters)
   * @param uri - valueset uri.
   * The result is shared with other callers and threads, so don't change it: see {@link ValueSetExpansionOutcome}.
   *
   * @return the expansion, or information about how the expansion failed
   */
  public ValueSetExpansionOutcome expandVS(ExpansionOptions options, String uri); // set to 0 to just check existence

  /**
   * ValueSet Expansion - see $expand, but resolves the binding first
   *
   * The result is shared with other callers and threads, so don't change it: see {@link ValueSetExpansionOutcome}.
   *  
   * @param src
   * @return
   * @throws FHIRException 
   */
  @Deprecated
  public ValueSetExpansionOutcome expandVS(Resource src, ElementDefinitionBindingComponent binding, boolean cacheOk, boolean heiarchical) throws FHIRException;

  /**
   * Validation of a code - consult the terminology infrstructure and/or service
   * to see whether it is known. If known, return a description of it
   *
   * note: always return a result, with either an error or a code description
   *
   * in this case, the system will be inferred from the value set. It's an error to call this one without the value set
   *
   * @param options - validation options (required)
   * @param code The code to validate (required)
   * @param vs the applicable valueset (required)
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, String code, ValueSet vs);

  /**
   * Validation of a code - consult the terminology infrstructure and/or service
   * to see whether it is known. If known, return a description of it
   *
   * corresponds to 2 terminology service calls: $validate-code and $lookup
   *
   * @param options - validation options (required)
   * @param system - equals Coding.system (required)
   * @param code - equals Coding.code (required)
   * @param display - equals Coding.display (optional)
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, String system, String version, String code, String display);

  /**
   * Validation of a code - consult the terminology infrstructure and/or service
   * to see whether it is known. If known, return a description of it
   *
   * note: always return a result, with either an error or a code description
   *
   * @param options - validation options (required)
   * @param system - equals Coding.system (required)
   * @param code - equals Coding.code (required)
   * @param display - equals Coding.display (optional)
   * @param vs the applicable valueset (optional)
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, String system, String version, String code, String display, ValueSet vs);

  /**
   * Validation of a code - consult the terminology infrstructure and/or service
   * to see whether it is known. If known, return a description of it
   *
   * note: always return a result, with either an error or a code description
   *
   * Note that this doesn't validate binding strength (e.g. is just text allowed?)
   *
   * @param options - validation options (required)
   * @param code - CodeableConcept to validate
   * @param vs the applicable valueset (optional)
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, CodeableConcept code, ValueSet vs);

  /**
   * Validation of a code - consult the terminology infrstructure and/or service
   * to see whether it is known. If known, return a description of it
   *
   * note: always return a result, with either an error or a code description
   *
   * @param options - validation options (required)
   * @param code - Coding to validate
   * @param vs the applicable valueset (optional)
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, Coding code, ValueSet vs);

  /**
   * See comments in ValidationContextCarrier. This is called when there might be additional value sets etc
   * available in the context, but we don't want to pre-process them.
   *
   * @param options
   * @param code
   * @param vs
   * @param ctxt
   * @return
   */
  public ValidationResult validateCode(ValidationOptions options, Coding code, ValueSet vs, ValidationContextCarrier ctxt);

  /**
   * Validate a batch of codes in a single round trip to the terminology server, instead of one round
   * trip per code.
   * <p>
   * Nothing is returned. Each result is set on the request it belongs to, and the caller reads it back
   * with {@link CodingValidationRequest#getResult()} once this returns. Callers that need to tie a
   * result back to something in their own world - a location in a resource, say - subclass
   * {@link CodingValidationRequest} and carry that context on the subclass.
   * <p>
   * Each code is resolved in three passes: from the terminology cache, then locally where this context
   * knows the code system, and finally on the terminology server for whatever is left. Only the third
   * pass costs a round trip, so a warm cache or a locally known code system can mean no server call at
   * all. Results from the server are cached permanently; results derived locally are cached for this
   * session only.
   * <p>
   * Requests that already carry a result when this is called are left alone, so the same list can be
   * passed in more than once - anything already answered is not asked about again.
   * <p>
   * Neither the size of the batch nor duplicates within it are managed here. A code that appears twice
   * is asked about twice, and breaking a long list into batches of a size the server will accept is the
   * caller's job.
   *
   * @param options controls how the codes are validated, and whether the client and the server may be
   *          used at all - see {@link ValidationOptions#isUseClient()} and
   *          {@link ValidationOptions#isUseServer()}. May be null, in which case
   *          {@link ValidationOptions#defaults()} applies. The options are part of the cache key, so
   *          results are not shared between calls that pass different options.
   * @param codes the codes to validate. Each request carries its own result, so every code keeps its own
   *          diagnostics. Every request is given a result unless this method throws.
   * @param vs the value set to validate the codes against - "is this code in this value set". May be
   *          null to ask only "is this code valid in its own code system", which is the batch equivalent
   *          of {@link #validateCode(ValidationOptions, Coding, ValueSet)} with a null value set.
   *          <p>
   *          As with the single code path, the batch goes to ValueSet/$batch-validate-code when there
   *          is a value set, and to CodeSystem/$batch-validate-code when vs is null.
   * @param notUsed not used - pass null. This was once a flag doing something, but no caller ever set it, and it did not make sense.
   *          The parameter is retained only so that the signature of this interface does not change.
   *
   * @throws FHIRException if no terminology server is available, or the server returns no response to
   *           the batch
   */
  @Deprecated(since="2026-03-10") public void validateCodeBatch(ValidationOptions options, List<? extends CodingValidationRequest> codes, ValueSet vs, boolean notUsed);

  /**
   * Validate a batch of codes in a single round trip to the terminology server, instead of one round
   * trip per code.
   * <p>
   * Nothing is returned. Each result is set on the request it belongs to, and the caller reads it back
   * with {@link CodingValidationRequest#getResult()} once this returns. Callers that need to tie a
   * result back to something in their own world - a location in a resource, say - subclass
   * {@link CodingValidationRequest} and carry that context on the subclass.
   * <p>
   * Each code is resolved in three passes: from the terminology cache, then locally where this context
   * knows the code system, and finally on the terminology server for whatever is left. Only the third
   * pass costs a round trip, so a warm cache or a locally known code system can mean no server call at
   * all. Results from the server are cached permanently; results derived locally are cached for this
   * session only.
   * <p>
   * Requests that already carry a result when this is called are left alone, so the same list can be
   * passed in more than once - anything already answered is not asked about again.
   * <p>
   * Neither the size of the batch nor duplicates within it are managed here. A code that appears twice
   * is asked about twice, and breaking a long list into batches of a size the server will accept is the
   * caller's job.
   *
   * @param options controls how the codes are validated, and whether the client and the server may be
   *          used at all - see {@link ValidationOptions#isUseClient()} and
   *          {@link ValidationOptions#isUseServer()}. May be null, in which case
   *          {@link ValidationOptions#defaults()} applies. The options are part of the cache key, so
   *          results are not shared between calls that pass different options.
   * @param codes the codes to validate. Each request carries its own result, so every code keeps its own
   *          diagnostics. Every request is given a result unless this method throws.
   * @param vs the value set to validate the codes against - "is this code in this value set". May be
   *          null to ask only "is this code valid in its own code system", which is the batch equivalent
   *          of {@link #validateCode(ValidationOptions, Coding, ValueSet)} with a null value set.
   *          <p>
   *          As with the single code path, the batch goes to ValueSet/$batch-validate-code when there
   *          is a value set, and to CodeSystem/$batch-validate-code when vs is null.
   *
   * @throws FHIRException if no terminology server is available, or the server returns no response to
   *           the batch
   */
  default public void validateCodeBatch(ValidationOptions options, List<? extends CodingValidationRequest> codes, ValueSet vs) {
    validateCodeBatch(options, codes, vs, false);
  }

  /**
   * Validate the actual terminology resource itself on the appropriate terminology server
   *
   * (used for ECL validation)
   *
   * @param options
   * @param resource
   * @return
   */
  public OperationOutcome validateTxResource(ValidationOptions options, Resource resource);

  /**
   * ask the terminology system whether parent subsumes child.
   *
   * @return true if it does, false if it doesn't, and null if it's not know whether it does
   */
  public Boolean subsumes(ValidationOptions options, Coding parent, Coding child);

  /**
   * ask the terminology system for some of a concept's properties ($lookup, with a property
   * parameter for each). The answer is remembered for the life of the context.
   *
   * @param properties the codes of the properties wanted - and "designation" for the active
   *   designations, which come back as designation:{use code} (e.g. designation:900000000000003001
   *   for a SNOMED CT fully specified name)
   * The map and its lists are shared with other callers and threads, so don't change them (copy
   * them first).
   *
   * @return the values of each of those properties that the concept has, as strings (the code,
   *   for a code or Coding); empty if it has none of them; null if the concept couldn't be looked
   *   up (no terminology server, an unknown code, the server failed...)
   */
  public default Map<String, List<String>> lookupProperties(ValidationOptions options, String system, String version, String code, Set<String> properties) {
    return null;
  }

  /**
   * return the System Support Information for the server that serves the specified code system
   * @param system
   * @param version
   * @return
   */
  public SystemSupportInformation getTxSupportInfo(String system, String version);

  /**
   * @return true if there is a terminology server supporting the context
   */
  public boolean isNoTerminologyServer();

  /**
   * @return a list of all the code systems used by the functions above
   */
  public Set<String> getCodeSystemsUsed();
  //endregion


  //region Deprecated

  /**
   * @return time tracker for when the context is being loaded (0 = start of loading)
   */
  @Deprecated
  public TimeTracker clock();

  //endregion

  /**
   * Get a validator that can check whether a resource is valid
   *
   * this is deprecated because there's lots of properties to set on the validator;
   * the functions using this need to be changed to use the validator directly
   *
   * @return a prepared generator
   * @throws FHIRException
   * @
   */

  ITerminologyClientManager getTerminologyClientManager();

  @Deprecated
  public IWorkerContextManager.IPackageLoadingTracker getPackageTracker();
  @Deprecated
  public IWorkerContext setPackageTracker(IWorkerContextManager.IPackageLoadingTracker packageTracker);


  /**
   * Whether the context is sealed: everything it hands out is frozen (see Base), so the context and what comes from it
   * can be used from more than one thread at once. A context that isn't sealed is for a single thread.
   *
   * There's no default, deliberately: an implementation has to say, and to say true it has to have made sure of it -
   * every snapshot that is needed has been generated, every resource is frozen before anyone can see it, and anything
   * added later arrives the same way. Nothing that uses a context insists that it is sealed; but something that would
   * do part of its work on another thread should only do that if it is
   */
  public boolean isSealed();

  @Deprecated
  public boolean isForPublication();
  @Deprecated
  public void setForPublication(boolean value);

  @Deprecated
  public PEBuilder getProfiledElementBuilder(PEBuilder.PEElementPropertiesPolicy elementProps, boolean fixedProps);


  /**
   * Get a validator that can check whether a resource is valid
   *
   * this is deprecated because there's lots of properties to set on the validator;
   * the functions using this need to be changed to use the validator directly
   *
   * @return a prepared generator
   * @throws FHIRException
   * @
   */
  @Deprecated
  public IResourceValidator newValidator() throws FHIRException;
}