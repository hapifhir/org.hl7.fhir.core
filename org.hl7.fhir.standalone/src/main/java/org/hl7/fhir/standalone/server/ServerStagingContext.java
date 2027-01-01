package org.hl7.fhir.standalone.server;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.npm.NpmPackage;

import java.io.IOException;
import java.util.List;

/**
 * A copy of one of a server's contexts, that is used on one thread to get things ready, and then thrown away
 */
class ServerStagingContext extends SimpleWorkerContext {

  ServerStagingContext(ServerContext source) throws IOException, FHIRException {
    super((BaseWorkerContext) source);
    for (String p : source.getLoadedPackages()) {
      markPackageLoaded(p);
    }
  }

  void addPackage(ServerPackage p) throws FHIRException {
    addReadyResources(p.getResources(), p.getInformation());
    markPackageLoaded(p.getVID());
  }

  List<CanonicalResourceProxy> load(NpmPackage npm) throws IOException, FHIRException {
    return loadAndCollect(context -> loadPackage(npm, false), new PackageInformation(npm));
  }

  /** the package information that the resources were loaded with, or null if there weren't any */
  PackageInformation loadedInformation(NpmPackage npm) {
    return getPackageInformation(npm.id() + "#" + npm.version());
  }

  /** to be called when it's finished with: it shares its terminology servers with what it's a copy of */
  void finish() {
    terminologyClientManager.shutdown();
  }
}
