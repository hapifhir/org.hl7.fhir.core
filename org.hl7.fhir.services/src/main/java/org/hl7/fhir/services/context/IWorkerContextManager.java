package org.hl7.fhir.services.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.utilities.npm.BasePackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.PackageLoadController;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * How content gets into a context, and how the context is configured.
 *
 * <h2>Changes in 7.0.12 (towards a worker context that threads can share)</h2>
 *
 * What an implementation has to change:
 * <ul>
 * <li>ISnapshotGenerator, getSnapshotGenerator() and setSnapshotGenerator() are new. The context doesn't know how to
 *   generate a snapshot itself: the application gives it a generator (org.hl7.fhir.services has one,
 *   SnapshotGenerator), and it is the context that decides when to use it</li>
 * <li>cacheResources(Collection) is new: a set of resources that may depend on each other, in any order</li>
 * </ul>
 *
 * What a user has to know, once the context is sealed (see IWorkerContext.isSealed()):
 * <ul>
 * <li>cacheResource() freezes the resource as it's added, so it has to be ready: a profile gets its snapshot first, from
 *   what is already in the context. If what it's based on isn't there yet, it goes in without a snapshot, and stays
 *   that way. Use cacheResources() for resources that depend on each other</li>
 * <li>loadFromPackage() and the other package loaders get the whole package ready before any of it is added, so that
 *   no one sees part of a package. A package counts as loaded when that has finished: a thread that asks for a
 *   package that another thread is loading waits for it, and must not be holding a lock that the loading needs</li>
 * <li>setLocale() throws if the locale is different to the one the context was sealed with, and setPackageManager()
 *   throws: configure the context before it is sealed</li>
 * </ul>
 *
 * And whether or not it is sealed:
 * <ul>
 * <li>getLoadedPackages() returns a copy that can't be changed (adding to it used to be how a package was marked as
 *   loaded: SimpleWorkerContext has markPackageLoaded() for that). It doesn't list a package that another thread is
 *   still loading</li>
 * </ul>
 */
public interface IWorkerContextManager {

  interface IPackageLoadingTracker {
    void packageLoaded(String pid, String version);
  }

  interface ICanonicalResourceLocator {
    void findResource(Object caller, String url, VersionResolutionRules rules); // if it can be found, put it in the context
  }

  /**
   * Generating snapshots requires some infrastructure provided by the application.
   *
   * the host application can provide a factory that generates snapshots on request,
   * for if profile snapshots are generated lazily.
   *
   * Note that only simplifier published projects come without snapshots
   *
   */
  interface ISnapshotGenerator {
    void generateSnapshot(IWorkerContext context, StructureDefinition profile);
  }
  ISnapshotGenerator getSnapshotGenerator();
  void setSnapshotGenerator(ISnapshotGenerator generator);

  IPackageCacheManager packageManager();

  void setPackageManager(IPackageCacheManager manager);

  PackageLoadController getPackageLoadController();

  /**
   * Get the expansion parameters passed through the terminology server when txServer calls are made
   *
   * Note that the Validation Options override these when they are specified on validateCode
   */
  void setExpansionParameters(Parameters expParameters);

  /**
   * Sets the locale for this worker context.
   *
   * @param locale The locale to use.
   * @deprecated Usage of this method is discouraged outside very specific scenarios in testing and the IG publisher.
   * It is preferred to set the locale via the constructor of the implementing class.
   */
  @Deprecated
  void setLocale(Locale locale);

  /**
   * cache a resource for later retrieval using fetchResource.
   *
   * Note that various context implementations will have their own ways of loading
   * resources, and not all need implement cacheResource.
   *
   * If the resource is loaded out of a package, call cacheResourceFromPackage instead
   * @param res
   * @throws FHIRException
   */
  public void cacheResource(Resource res) throws FHIRException;

  /**
   * cache a set of resources that may depend on each other - a profile and the profile it is based on, say - in
   * any order.
   *
   * In a context that isn't sealed (see IWorkerContext.isSealed()) this is the same as calling cacheResource for
   * each. In a sealed context a resource is frozen as it's added, so a profile has to have its snapshot by then: the
   * set is got ready together, so that a snapshot can be generated from a profile that comes later in the set
   *
   * @param resources
   * @throws FHIRException
   */
  public void cacheResources(java.util.Collection<? extends Resource> resources) throws FHIRException;


  /**
   * Determines whether the implementation can load packages into the context.
   *
   * This method is typically used to check if the context supports loading resources
   * from FHIR packages, which may involve managing dependencies, resource types, and
   * lazy loading mechanisms.
   *
   * @return true if the implementation supports package loading; false otherwise.
   */
  public boolean canLoadPackages();

  /**
   * cache a resource for later retrieval using fetchResource.
   *
   * The package information is used to help manage the cache internally, and to
   * help with reference resolution. Packages should be defined using cachePackage (but don't have to be)
   *
   * Note that various context implementations will have their own ways of loading
   * resources, and not all need implement cacheResource
   *
   * @param res
   * @throws FHIRException
   */
  public void cacheResourceFromPackage(Resource res, PackageInformation packageInfo) throws FHIRException;

  /**
   * Inform the cache about package dependencies. This can be used to help resolve references
   *
   * Note that the cache doesn't load dependencies
   *
   * @param packageInfo
   */
  @Deprecated
  public void cachePackage(PackageInformation packageInfo);

  /**
   * Load relevant resources of the appropriate types (as specified by the loader) from the nominated package
   *
   * note that the package system may use lazy loading; the loader will be called later when the classes that use the context need the relevant resource
   *
   * @param npmPackage - the package to load
   * @param loader - an implemenation of IContextResourceLoader that knows how to read the resources in the package (e.g. for the appropriate version).
   * @param isMaster - marks that the package being loaded is the very first package loaded, the master definitions
   * @return the number of resources loaded
   */
  int loadFromPackage(NpmPackage npmPackage, IContextResourceLoaderN loader, boolean isMaster) throws  IOException, FHIRException;
  default int loadFromPackage(NpmPackage npmPackage, IContextResourceLoaderN loader) throws IOException, FHIRException {
    return loadFromPackage(npmPackage, loader, false);
  }

  /**
   * Load relevant resources of the appropriate types (as specified by the loader) from the nominated package
   *
   * note that the package system may use lazy loading; the loader will be called later when the classes that use the context need the relevant resource
   *
   * @param pi - the package to load
   * @param isMaster - marks that the package being loaded is the very first package loaded, the master definitions
   * @return the number of resources loaded
   */
  int loadPackage(NpmPackage pi, boolean isMaster) throws IOException, FHIRException;
  default int loadPackage(NpmPackage npmPackage) throws IOException, FHIRException {
    return loadPackage(npmPackage, false);
  }

  /**
   * Load relevant resources of the appropriate types (as specified by the loader) from the nominated package
   *
   * note that the package system may use lazy loading; the loader will be called later when the classes that use the context need the relevant resource
   *
   * @param idAndVer - the package to load
   * @param isMaster - marks that the package being loaded is the very first package loaded, the master definitions
   * @return the number of resources loaded
   */
  int loadPackage(String idAndVer, boolean isMaster) throws IOException, FHIRException;
  default int loadPackage(String idAndVer) throws IOException, FHIRException {
    return loadPackage(idAndVer, false);
  }


  /**
   * Load relevant resources of the appropriate types (as specified by the loader) from the nominated package
   *
   * note that the package system uses lazy loading; the loader will be called later when the classes that use the context need the relevant resource
   *
   * This method also loads all the packages that the package depends on (recursively)
   *
   * @param npmPackage - the package to load
   * @param loader - an implemenation of IContextResourceLoader that knows how to read the resources in the package (e.g. for the appropriate version).
   * @param pcm - used to find and load additional dependencies
   * @return the number of resources loaded
   */
  int loadFromPackageAndDependencies(NpmPackage npmPackage, IContextResourceLoaderN loader, BasePackageCacheManager pcm) throws IOException, FHIRException;

  List<String> getLoadedPackages();

}
