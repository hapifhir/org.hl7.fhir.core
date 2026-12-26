package org.hl7.fhir.services.context;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.DomainResource;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.utilities.UUIDUtilities;

/**
 * Freezes a resource that is about to be shared between threads (see Base, and IWorkerContext.isSealed()), having first
 * done to it the things that are otherwise done to a resource the first time they are needed - which would be a change
 * to a frozen resource.
 *
 * Whatever freezes a resource for a context goes through here, so that there is one list of those things
 */
public class ResourceFreezer {

  private ResourceFreezer() {
  }

  /**
   * Freezes the resource, if it isn't already frozen
   */
  public static void freeze(Resource resource) {
    freeze(resource, null);
  }

  /**
   * Freezes the resource, if it isn't already frozen
   *
   * @param modelContext the model context of whatever the resource is being frozen for. A resource that has no model
   *   context is given this one first: one that was built in code may have none. It would adopt one the first time it
   *   is composed (to send it to a terminology server, or to hash it for a cache key), and that's a change that a
   *   frozen resource can't make. May be null, and then the resource is frozen as it is
   */
  public static void freeze(Resource resource, IModelContext modelContext) {
    if (resource != null && !resource.isFrozen()) {
      if (modelContext != null && resource.getModelContext() == null) {
        resource.setModelContext(modelContext);
      }
      prepare(resource);
      resource.freeze();
    }
  }

  private static void prepare(Resource resource) {
    if (resource instanceof DomainResource) {
      for (Resource contained : ((DomainResource) resource).getContained()) {
        if (contained instanceof CanonicalResource) {
          assignContainedUrl(resource, (CanonicalResource) contained);
        }
      }
    }
  }

  /**
   * Gives a contained canonical resource a url, if it hasn't got one. It is found by a reference to its id (#id), but
   * once it has been found it's used like any other, and that needs a url: it's what is reported about it, and the key
   * for what is cached about it (terminology server responses included).
   *
   * The url is the container's url with #id: the same every time, so what's cached under it is found again, and it
   * says where the resource is. Only if the container has no url, or the contained resource no id, is it a UUID.
   *
   * This is done when the container is frozen, for all it contains, and by a context that isn't sealed when it resolves
   * a reference to one: so a contained resource has the same url either way. Does nothing if the contained resource is
   * frozen
   */
  public static void assignContainedUrl(Resource container, CanonicalResource contained) {
    if (contained.hasUrl() || contained.isFrozen()) {
      return;
    }
    String base = container instanceof CanonicalResource ? ((CanonicalResource) container).getUrl() : null;
    if (base != null && contained.hasId()) {
      contained.setUrl(base + "#" + contained.getIdBase());
    } else {
      contained.setUrl(UUIDUtilities.makeUuidUrn());
    }
  }
}
