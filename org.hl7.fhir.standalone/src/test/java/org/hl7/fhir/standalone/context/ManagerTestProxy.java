package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.context.CanonicalResourceProxy;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * A proxy for the CanonicalResourceManager tests: it counts its loads, and gets the resource from a supplier, so a
 * test can make loading wait, fail, or produce a new copy each time
 */
class ManagerTestProxy extends CanonicalResourceProxy {

  private final Supplier<CanonicalResource> loader;
  final AtomicInteger loads = new AtomicInteger();

  /** always loads this resource */
  ManagerTestProxy(CanonicalResource resource) {
    this(resource, () -> resource);
  }

  /** indexed as the example is, loaded by the loader */
  ManagerTestProxy(CanonicalResource example, Supplier<CanonicalResource> loader) {
    super(example.fhirType(), example.getId(), example.getUrl(), example.getVersion(),
      example instanceof CodeSystem ? ((CodeSystem) example).getSupplements() : null,
      example instanceof StructureDefinition && ((StructureDefinition) example).hasDerivation() ? ((StructureDefinition) example).getDerivation().toCode() : null,
      example instanceof CodeSystem && ((CodeSystem) example).hasContent() ? ((CodeSystem) example).getContent().toCode() : null);
    this.loader = loader;
  }

  @Override
  public CanonicalResource loadResource() {
    loads.incrementAndGet();
    return loader.get();
  }
}
