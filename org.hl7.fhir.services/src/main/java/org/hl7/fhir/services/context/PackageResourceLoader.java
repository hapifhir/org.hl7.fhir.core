package org.hl7.fhir.services.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.services.utilities.PackageHackerRN;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.npm.NpmPackage;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

public class PackageResourceLoader extends CanonicalResourceProxy {

  private final String filename;
  private IWorkerContext context;
  private final IContextResourceLoaderN loader;
  private final PackageInformation packageInformation;

  public PackageResourceLoader(NpmPackage.PackageResourceInformation pri, IContextResourceLoaderN loader, PackageInformation pi, IWorkerContext context) {
    super(pri.getResourceType(), pri.getId(), loader == null ? pri.getUrl() : loader.patchUrl(pri.getUrl(), pri.getResourceType()), pri.getVersion(), pri.getSupplements(), pri.getDerivation(), pri.getContent());
    this.filename = pri.getFilename();
    this.loader = loader;
    this.packageInformation = pi;
    this.context = context;
  }

  @Override
  public CanonicalResource loadResource() {
    try {
      FileInputStream f = ManagedFileAccess.inStream(filename);
      try {
        if (loader != null) {
          return setPi(PackageHackerRN.fixLoadedResource((CanonicalResource) loader.loadResource(f, true)));
        } else {
          return setPi(PackageHackerRN.fixLoadedResource((CanonicalResource) new JsonParser(context.getModelContext()).parse(f)));
        }
      } finally {
        f.close();
      }
    } catch (Exception e) {
      throw new FHIRException("Error loading " + filename + ": " + e.getMessage(), e);
    }
  }

  private CanonicalResource setPi(CanonicalResource cr) {
    // version converting loaders return resources without a model context; set it here, as adopting one once the resource is shared isn't thread safe
    if (cr.getModelContext() == null) {
      cr.setModelContext(context.getModelContext());
    }
    cr.setSourcePackage(packageInformation);
    return cr;
  }

  /**
   * This is not intended for use outside the package loaders
   *
   * @return
   * @throws IOException
   */
  public InputStream getStream() throws IOException {
    return ManagedFileAccess.inStream(filename);
  }

}
