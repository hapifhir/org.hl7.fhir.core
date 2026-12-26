package org.hl7.fhir.services.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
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
  // not the context it was made for: a proxy outlives that, when it's made for a context that only gets a set of
  // resources ready for another (see BaseWorkerContext.addAsSet()), and the model context is all it needs
  private final IModelContext modelContext;
  private final IContextResourceLoaderN loader;
  private final PackageInformation packageInformation;

  public PackageResourceLoader(NpmPackage.PackageResourceInformation pri, IContextResourceLoaderN loader, PackageInformation pi, IWorkerContext context) {
    super(pri.getResourceType(), pri.getId(), loader == null ? pri.getUrl() : loader.patchUrl(pri.getUrl(), pri.getResourceType()), pri.getVersion(), pri.getSupplements(), pri.getDerivation(), pri.getContent());
    this.filename = pri.getFilename();
    setOids(pri.getOids(), pri.getOidUri(), pri.getKind());
    this.loader = loader;
    this.packageInformation = pi;
    this.modelContext = context.getModelContext();
  }

  @Override
  public CanonicalResource loadResource() {
    try {
      FileInputStream f = ManagedFileAccess.inStream(filename);
      try {
        if (loader != null) {
          return prepare(PackageHackerRN.fixLoadedResource((CanonicalResource) loader.loadResource(f, true)));
        } else {
          return prepare(PackageHackerRN.fixLoadedResource((CanonicalResource) new JsonParser(modelContext).parse(f)));
        }
      } finally {
        f.close();
      }
    } catch (Exception e) {
      throw new FHIRException("Error loading " + filename + ": " + e.getMessage(), e);
    }
  }

  private CanonicalResource prepare(CanonicalResource cr) {
    cr.setSourcePackage(packageInformation);
    // one converted from another version has no model context. It would adopt one when it is first composed, but by then
    // other threads can be using it, and could see it part way through
    if (cr.getModelContext() == null) {
      cr.setModelContext(modelContext);
    }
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
