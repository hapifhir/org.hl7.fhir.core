package org.hl7.fhir.standalone.server;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.utilities.npm.NpmPackage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What a server makes its contexts from: one of these for each version of FHIR that it supports. It has the definitions
 * that every context for that version has - the core package, and usually the terminology and extensions packages - and
 * it's where the snapshots of the other packages are generated from.
 *
 * It's sealed from the start, and making contexts doesn't change it. In particular, no other package is ever loaded into
 * it, even to generate snapshots: that's done in a copy, which is thrown away. Otherwise every context that was made
 * afterwards would have that package.
 *
 * Thread safe
 */
public class ServerBaseContext extends ServerContext {

  /** A package to be got ready. The dependencies are as in ServerPackage */
  record PackageSource(NpmPackage npm, Map<String, String> dependencies, long size) {}

  private final ServerPackageManager packages;
  private final Object contextsLock = new Object(); // guards what follows
  private final Set<ServerWorkerContext> contexts = new HashSet<>(); // the ones that haven't been closed
  private int working; // how many threads are getting packages or making contexts
  private boolean closed;

  /**
   * @param source a context that has been set up with the definitions that every context is to have, and everything else
   *   that they share: the terminology servers and cache, the locale, the expansion parameters, the UCUM service. It's
   *   handed over, and must not be used for anything else: this has its resources, and freezes them
   * @param packages where the other packages come from. It can be shared with the base contexts for other versions
   */
  public ServerBaseContext(BaseWorkerContext source, ServerPackageManager packages) throws IOException, FHIRException {
    super(source, source.getLoadedPackages());
    this.packages = Objects.requireNonNull(packages, "packages");
    if (getFHIRVersion() == null) {
      throw new FHIRException("A base context needs the definitions of a version of FHIR");
    }
    // packages from different places can define the same thing. That mustn't stop them being used together
    setAllowLoadingDuplicates(true);
    seal();
    // this has its own hold on them now
    source.getTerminologyClientManager().shutdown();
  }

  /**
   * Makes a context that has everything that's in this one, and some packages, with what they depend on. Packages that
   * aren't loaded yet are loaded. Close the context when it's finished with: until then, its packages can't be unloaded
   *
   * @param ids the packages: id#version, or just id for the latest version
   */
  public ServerWorkerContext createWorkerContext(Collection<String> ids) throws IOException, FHIRException {
    return createWorkerContext(ids, ServerContextSettings.NONE);
  }

  /**
   * As createWorkerContext(ids)
   *
   * @param settings what the context is to do differently from this one
   */
  public ServerWorkerContext createWorkerContext(Collection<String> ids, ServerContextSettings settings) throws IOException, FHIRException {
    startWork();
    try {
      List<ServerPackage> list = packages.acquire(this, ids);
      return makeWorkerContext(list, () -> new ServerWorkerContext(this, list, settings));
    } finally {
      finishWork();
    }
  }

  /** See ServerWorkerContext.copyWithSettings() */
  ServerWorkerContext copyWorkerContext(ServerWorkerContext source, List<ServerPackage> list, ServerContextSettings settings) throws IOException, FHIRException {
    startWork();
    try {
      if (source.isClosed()) {
        throw new IllegalStateException("The context has been closed, and can't be copied");
      }
      packages.retain(list);
      return makeWorkerContext(list, () -> new ServerWorkerContext(source, settings));
    } finally {
      finishWork();
    }
  }

  private interface ContextMaker {
    ServerWorkerContext make() throws IOException, FHIRException;
  }

  /** @param list the packages, which are in use for this context. If it can't be made, they're released */
  private ServerWorkerContext makeWorkerContext(List<ServerPackage> list, ContextMaker maker) throws IOException, FHIRException {
    ServerWorkerContext res = null;
    try {
      res = maker.make();
      synchronized (contextsLock) {
        contexts.add(res);
      }
    } finally {
      if (res == null) {
        packages.release(list);
      }
    }
    return res;
  }

  /**
   * @return how many of the contexts made from this one haven't been closed
   */
  public int getOpenContextCount() {
    synchronized (contextsLock) {
      return contexts.size();
    }
  }

  /**
   * For when the server is shutting down: unloads the terminology cache, and the packages that were loaded for this. All
   * the contexts made from this one have to be closed first
   */
  @Override
  public void close() {
    synchronized (contextsLock) {
      if (closed) {
        return;
      }
      if (working > 0 || !contexts.isEmpty()) {
        throw new IllegalStateException("The base context for " + getFHIRVersion() + " can't be closed: " + contexts.size() + " contexts made from it are still open, and " + working + " are being made");
      }
      closed = true;
    }
    packages.drop(this);
    unloadShared();
  }

  ServerPackageManager getPackages() {
    return packages;
  }

  // ---- for the package manager, and the contexts ------------------------------------------------------------------

  List<ServerPackage> acquirePackages(Collection<String> ids) throws IOException, FHIRException {
    startWork();
    try {
      return packages.acquire(this, ids);
    } finally {
      finishWork();
    }
  }

  void contextClosed(ServerWorkerContext context, List<ServerPackage> list) {
    packages.release(list);
    synchronized (contextsLock) {
      contexts.remove(context);
    }
  }

  private void startWork() {
    synchronized (contextsLock) {
      if (closed) {
        throw new IllegalStateException("The base context for " + getFHIRVersion() + " has been closed");
      }
      working++;
    }
  }

  private void finishWork() {
    synchronized (contextsLock) {
      working--;
    }
  }

  /**
   * Gets packages ready to be used in any context made from this one: loads them, generates the snapshots, and freezes
   * them
   *
   * @param sources the packages: just one, unless they depend on each other
   * @param scope everything else that they depend on
   */
  List<ServerPackage> prepare(List<PackageSource> sources, List<ServerPackage> scope) throws IOException, FHIRException {
    ServerStagingContext staging = new ServerStagingContext(this);
    try {
      staging.setLoaderFactory(packages.getLoaderFactory());
      for (ServerPackage p : scope) {
        staging.addPackage(p);
      }
      List<List<CanonicalResourceProxy>> loaded = new ArrayList<>();
      for (PackageSource s : sources) {
        loaded.add(staging.load(s.npm()));
      }
      staging.seal();
      List<ServerPackage> res = new ArrayList<>();
      for (int i = 0; i < sources.size(); i++) {
        PackageSource s = sources.get(i);
        PackageInformation info = staging.loadedInformation(s.npm());
        if (info == null) {
          info = new PackageInformation(s.npm());
        }
        for (CanonicalResourceProxy p : loaded.get(i)) {
          if (!p.isSealed()) { // the staging context didn't keep it (something else took its place)
            p.seal(info, getModelContext());
          }
        }
        res.add(new ServerPackage(this, info, s.npm(), loaded.get(i), s.npm().list("other"), s.dependencies(), s.size()));
      }
      return res;
    } finally {
      staging.finish();
    }
  }
}
