package org.hl7.fhir.standalone.server;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.npm.BasePackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.PackageLoadController;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * What the contexts of a server have in common: the packages in them are settled when they are made, and come from
 * the ServerPackageManager.
 *
 * So nothing loads a package into one of these (canLoadPackages() is false). That a context can't get another package
 * once it has been made is how it is for now: it's expected to change
 */
abstract class ServerContext extends BaseWorkerContext implements AutoCloseable {

  private final List<String> loadedPackages; // id#version

  protected ServerContext(BaseWorkerContext source, List<String> loadedPackages) throws IOException, FHIRException {
    super(source.getModelContext());
    copy(source);
    if (source.hasChosenLocale()) {
      setLocale(source.getLocale()); // copying a context doesn't copy this
    }
    this.loadedPackages = List.copyOf(loadedPackages);
  }

  /**
   * Before this is sealed: has it do what a request asks for, and what the base context does where the request doesn't
   * say. What this was copied from may have had settings of its own, and none of those are kept
   */
  protected void applySettings(ServerContext base, ServerContextSettings settings) {
    // the base's are shared, not copied: they're frozen, and they know which of them came from its locale
    setExpansionParameters(settings.getExpansionParameters() == null ? base.getExpansionParametersForCacheToken()
      : settings.getExpansionParameters().copy(Base.COPY_NOTHING));
    // after the parameters, because this gives them the display language if they don't have one
    if (settings.getLocale() != null) {
      setLocale(settings.getLocale());
    } else {
      setLocale(base.hasChosenLocale() ? base.getLocale() : null);
    }
  }

  /**
   * Once this is sealed, different requests are using it, so what one of them wants can't be set here: get a context
   * that has it (see ServerContextSettings)
   */
  @Override
  public void setExpansionParameters(Parameters expansionParameters) {
    checkNotSealed("expansion parameters");
    super.setExpansionParameters(expansionParameters);
  }

  /** As for setExpansionParameters(), though setting it to what it is already is allowed, and does nothing */
  @Override
  public void setLocale(Locale locale) {
    if (!isSealed()) {
      super.setLocale(locale);
    } else if (!Objects.equals(locale, getLocale())) {
      checkNotSealed("locale");
    }
  }

  /** Lets go of this context's hold on the terminology servers that it shares with others */
  protected void releaseTerminologyServers() {
    terminologyClientManager.shutdown();
  }

  /**
   * Not for these contexts: it unloads the terminology cache, which all of the contexts of a server share. Use close()
   */
  @Override
  public void unload() {
    throw new UnsupportedOperationException("A server context is closed, not unloaded: the terminology cache is shared with other contexts");
  }

  /** What unload() is in other contexts */
  protected void unloadShared() {
    super.unload();
  }

  @Override
  public abstract void close();

  @Override
  protected BaseWorkerContext newStagingCopy() throws IOException, FHIRException {
    return new ServerStagingContext(this);
  }

  // ---- packages -------------------------------------------------------------------------------------------------

  @Override
  public List<String> getLoadedPackages() {
    return loadedPackages;
  }

  /**
   * @param id id#version, where the version can have wildcards, or just id for any version
   * @return whether this context has the package. The extensions pack is also in packages for each version of FHIR
   *   (hl7.fhir.uv.extensions.r4 etc), and any of them will do
   */
  boolean providesPackage(String id) {
    int i = id.indexOf('#');
    String name = i == -1 ? id : id.substring(0, i);
    String version = i == -1 ? null : id.substring(i + 1);
    for (String p : loadedPackages) {
      int j = p.indexOf('#');
      String n = p.substring(0, j);
      String v = p.substring(j + 1);
      if (n.equals(name) || ("hl7.fhir.uv.extensions".equals(name) && n.startsWith("hl7.fhir.uv.extensions."))) {
        if (version == null || version.equals(v) ||
            (VersionUtilities.isSemVerWithWildcards(version) && VersionUtilities.isSemVer(v, true) && VersionUtilities.versionMatches(version, v))) {
          return true;
        }
      }
    }
    return false;
  }

  @Override
  public boolean hasPackage(String id, String ver) {
    return providesPackage(ver == null ? id : id + "#" + ver);
  }

  @Override
  public boolean hasPackage(PackageInformation pack) {
    return pack != null && loadedPackages.contains(pack.getVID());
  }

  @Override
  public PackageInformation getPackage(String id, String ver) {
    for (String p : loadedPackages) {
      if (ver == null ? p.startsWith(id + "#") : Objects.equals(p, id + "#" + ver)) {
        return getPackageInformation(p);
      }
    }
    return null;
  }

  @Override
  public boolean canLoadPackages() {
    return false;
  }

  @Override
  public IPackageCacheManager packageManager() {
    return null;
  }

  @Override
  public void setPackageManager(IPackageCacheManager manager) {
    throw cannotLoad();
  }

  @Override
  public PackageLoadController getPackageLoadController() {
    return new PackageLoadController();
  }

  @Override
  public void cachePackage(PackageInformation packageInfo) {
    // nothing, as in the other contexts
  }

  @Override
  public int loadFromPackage(NpmPackage npmPackage, IContextResourceLoaderN loader, boolean isMaster) {
    throw cannotLoad();
  }

  @Override
  public int loadPackage(NpmPackage pi, boolean isMaster) {
    throw cannotLoad();
  }

  @Override
  public int loadPackage(String idAndVer, boolean isMaster) {
    throw cannotLoad();
  }

  @Override
  public int loadFromPackageAndDependencies(NpmPackage npmPackage, IContextResourceLoaderN loader, BasePackageCacheManager pcm) {
    throw cannotLoad();
  }

  private UnsupportedOperationException cannotLoad() {
    return new UnsupportedOperationException("Packages can't be loaded into a server context: they are chosen when it is made (see ServerBaseContext.createWorkerContext())");
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator newValidator() {
    throw new UnsupportedOperationException("A server context doesn't make validators");
  }
}
