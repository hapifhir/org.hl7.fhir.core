package org.hl7.fhir.standalone.server;

import org.hl7.fhir.exceptions.FHIRException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A context for a server to do its work with: sealed, and ready to be used for validation etc, by any number of
 * threads. Made by a ServerBaseContext, with the packages that were asked for.
 *
 * It has to be closed when it's finished with, and not while any thread is still using it. Until then its packages stay
 * loaded
 */
public class ServerWorkerContext extends ServerContext {

  private final ServerBaseContext base;
  private final List<ServerPackage> packages;
  private final AtomicBoolean closed = new AtomicBoolean();

  /** With packages, which are in use for this */
  ServerWorkerContext(ServerBaseContext base, List<ServerPackage> packages, ServerContextSettings settings) throws IOException, FHIRException {
    super(base, allPackages(base, packages));
    this.base = base;
    this.packages = List.copyOf(packages);
    boolean ok = false;
    try {
      for (ServerPackage p : packages) {
        addReadyResources(p.getResources(), p.getInformation());
        for (String s : p.getBinaries()) {
          addBinary(s, new BytesFromPackageProvider(p.getNpm(), s));
        }
      }
      applySettings(base, settings);
      seal();
      ok = true;
    } finally {
      if (!ok) {
        releaseTerminologyServers();
      }
    }
  }

  /** The same as another, but for the settings. Its packages are in use for this as well */
  ServerWorkerContext(ServerWorkerContext source, ServerContextSettings settings) throws IOException, FHIRException {
    super(source, source.getLoadedPackages());
    this.base = source.base;
    this.packages = source.packages;
    boolean ok = false;
    try {
      applySettings(base, settings);
      seal();
      ok = true;
    } finally {
      if (!ok) {
        releaseTerminologyServers();
      }
    }
  }

  /**
   * Makes a context with the same packages as this one, and different settings. It's much quicker than making one from
   * the base context. It's separate from this one, which can be closed first - but not until this is done
   *
   * @param settings what the new one is to do. What they don't say is as in the base context, not as in this one
   */
  public ServerWorkerContext copyWithSettings(ServerContextSettings settings) throws IOException, FHIRException {
    return base.copyWorkerContext(this, packages, settings);
  }

  private static List<String> allPackages(ServerBaseContext base, List<ServerPackage> packages) {
    List<String> res = new ArrayList<>(base.getLoadedPackages());
    for (ServerPackage p : packages) {
      res.add(p.getVID());
    }
    return res;
  }

  public boolean isClosed() {
    return closed.get();
  }

  /**
   * Lets go of the packages, so that they can be unloaded, and of the terminology servers. What is shared with other
   * contexts stays as it is. Closing it again does nothing
   */
  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      releaseTerminologyServers();
      base.contextClosed(this, packages);
    }
  }
}
