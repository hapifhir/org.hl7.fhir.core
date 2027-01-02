package org.hl7.fhir.services.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.DomainResource;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;

import java.util.Collections;
import java.util.List;

public abstract class CanonicalResourceProxy {
  private String type;
  private String id;
  private String url;
  private String version;
  private String supplements;
  private String derivation;
  private volatile CanonicalResource resource; // only set once it's fully prepared (see getResource())
  private boolean hacked;
  private boolean loadedWithSnapshot; // metrics only: written before resource, which is what publishes it
  // once sealed, the resource is frozen before it's published. Volatile: read by getResource() before it takes the monitor
  private volatile boolean sealed;
  private PackageInformation sealedPackage; // holding the monitor: the source package to give the resource before freezing it
  private IModelContext sealedModelContext; // holding the monitor: the model context to give a resource that has none, before freezing it
  private String content;
  private String kind;
  private List<String> oids = Collections.emptyList();
  private String oidUri;

  public CanonicalResourceProxy(String type, String id, String url, String version, String supplements, String derivation, String content) {
    super();
    this.type = type;
    this.id = id;
    this.url = url;
    this.version = version;
    this.supplements = supplements;
    this.content = content;
    this.derivation = derivation;
  }

  public String getType() {
    return type;
  }

  public String getId() {
    return id;
  }

  public String getUrl() {
    return url;
  }

  public String getVersion() {
    return version;
  }

  public boolean hasId() {
    return id != null;
  }

  public boolean hasUrl() {
    return url != null;
  }

  public boolean hasVersion() {
    return version != null;
  }

  public String getSupplements() {
    return supplements;
  }


  public String getContent() {
    return content;
  }

  /**
   * What the index of a package says about the OIDs of the resource, so that it can be found by them without loading
   * it. Not changed once the proxy is in use
   *
   * @param oids the OIDs of the resource - or for a NamingSystem, of what it describes
   * @param oidUri for a NamingSystem, the URI that the OIDs stand for
   * @param kind the kind of the resource, if it's a kind of resource that has one (it matters for a NamingSystem)
   */
  public void setOids(List<String> oids, String oidUri, String kind) {
    this.oids = oids == null ? Collections.emptyList() : oids;
    this.oidUri = oidUri;
    this.kind = kind;
  }

  public List<String> getOids() {
    return oids;
  }

  public String getOidUri() {
    return oidUri;
  }

  public String getKind() {
    return kind;
  }

  public String getDerivation() {
    return derivation;
  }

  public void setDerivation(String derivation) {
    this.derivation = derivation;
  }

  /**
   * Thread safe: the resource is loaded once, under a lock, and only published (assigned to the field) once it is
   * fully prepared, so another thread never sees it half done (e.g. a CodeSystem that isn't cross-linked yet)
   */
  public CanonicalResource getResource() throws FHIRException {
    CanonicalResource res = resource;
    if (res == null) {
      synchronized (this) {
        res = resource;
        if (res == null) {
          res = loadResource();
          if (hacked) {
            res.setUrl(url).setVersion(version);
          }
          if (res instanceof CodeSystem) {
            CodeSystemUtilities.crossLinkCodeSystem((CodeSystem) res);
          }
          // if a resource is loaded by this path, we'll never need it's narrative.
          // and there's no reason to keep it in memory. at some stage, it is worth
          // investing in not loading it in the frst place, but it's quite a bit of
          // routing and piping. this saves a lot of memory
          if (res instanceof DomainResource && !res.isFrozen()) {
            (res).setText(null);
          }
          loadedWithSnapshot = res instanceof StructureDefinition && ((StructureDefinition) res).hasSnapshot();
          if (sealed) {
            freeze(res);
          }
          resource = res;
        }
      }
    }
    return res;
  }

  /**
   * From now on the resource is frozen: now, if it has been loaded, or else when it is loaded, before anyone can see
   * it. Whoever registers the proxy somewhere that is sealed calls this (a CanonicalResourceManager does), so that the
   * resource is frozen whichever way it is reached - through the manager, or through the proxy itself.
   *
   * A frozen resource can't be given its source package, so that is given here, to be set first. There's no unsealing
   *
   * @param sourcePackage the package the resource is registered as coming from (may be null)
   */
  public void seal(PackageInformation sourcePackage) {
    seal(sourcePackage, null);
  }

  /**
   * As seal(sourcePackage). A resource that has no model context is given this one before it's frozen (see
   * ResourceFreezer): one that a loader builds in code (an implementation guide made up for a package that has none,
   * a resource wrapped in a Basic) may have none
   *
   * @param modelContext the model context of the context the proxy is registered in (may be null)
   */
  public void seal(PackageInformation sourcePackage, IModelContext modelContext) {
    synchronized (this) {
      sealedPackage = sourcePackage;
      if (modelContext != null) {
        sealedModelContext = modelContext;
      }
      sealed = true;
      if (resource != null) {
        freeze(resource);
      }
    }
  }

  public boolean isSealed() {
    return sealed;
  }

  // holding the monitor
  private void freeze(CanonicalResource res) {
    if (!res.isFrozen()) {
      if (res.getSourcePackage() != sealedPackage) {
        res.setSourcePackage(sealedPackage);
      }
      ResourceFreezer.freeze(res, sealedModelContext);
    }
  }

  public void setResource(CanonicalResource resource) {
    synchronized (this) {
      loadedWithSnapshot = resource instanceof StructureDefinition && ((StructureDefinition) resource).hasSnapshot();
      if (sealed && resource != null) {
        freeze(resource);
      }
      this.resource = resource;
    }
  }

  /**
   * @return whether the resource has been loaded. Doesn't load it
   */
  public boolean isLoaded() {
    return resource != null;
  }

  /**
   * @return whether the resource is a StructureDefinition that had a snapshot when it was loaded (false if it's not
   *   loaded). For the structure definition census (see BaseWorkerContext.structureDefinitionCensus())
   */
  public boolean isLoadedWithSnapshot() {
    return resource != null && loadedWithSnapshot;
  }

  public abstract CanonicalResource loadResource() throws FHIRException;

  @Override
  public String toString() {
    return type+"/"+id+": "+url+"|"+version;
  }

  public void hack(String url, String version) {
    this.url = url;
    this.version = version;
    this.hacked = true;

  }

  /**
   * used in cross version settings by the package loaders.
   */
  public void updateInfo() {
    type = resource.fhirType();
    id = resource.getId();
    url = resource.getUrl();
    version = resource.getVersion();
    if (resource instanceof CodeSystem) {
      supplements = ((CodeSystem) resource).getSupplements();
      content = ((CodeSystem) resource).getContentElement().asStringValue();
    }
    if (resource instanceof StructureDefinition) {
      derivation = ((StructureDefinition) resource).getDerivationElement().asStringValue();
    }
  }
}
