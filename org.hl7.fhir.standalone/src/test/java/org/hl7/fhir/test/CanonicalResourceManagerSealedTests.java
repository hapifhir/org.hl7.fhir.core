package org.hl7.fhir.test;

import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.standalone.context.CanonicalResourceManager;

/**
 * Runs every test in CanonicalResourceManagerTests against a sealed manager: sealing changes what state the resources
 * are handed out in (frozen), and must not change which resource any look up finds
 */
class CanonicalResourceManagerSealedTests extends CanonicalResourceManagerTests {

  @Override
  protected <R extends CanonicalResource> CanonicalResourceManager<R> newManager(boolean enforceUniqueId) {
    CanonicalResourceManager<R> manager = new CanonicalResourceManager<>(enforceUniqueId);
    manager.seal();
    return manager;
  }
}
