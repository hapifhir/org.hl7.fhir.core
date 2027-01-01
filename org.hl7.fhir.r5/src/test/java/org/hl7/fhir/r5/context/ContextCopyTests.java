package org.hl7.fhir.r5.context;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.hl7.fhir.r5.model.ActorDefinition;
import org.hl7.fhir.r5.model.CanonicalResource;
import org.hl7.fhir.r5.model.Requirements;
import org.junit.jupiter.api.Test;

/**
 * A copy of a context has everything that the context has
 */
class ContextCopyTests {

  private <T extends CanonicalResource> void checkIsCopied(SimpleWorkerContext context, T r, Class<T> class_) throws Exception {
    String url = "http://example.org/" + r.fhirType() + "/copy-test";
    r.setId("copy-test");
    r.setUrl(url);
    context.cacheResource(r);
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertSame(r, copy.fetchResource(class_, url));
    assertTrue(copy.fetchResourcesByType(class_).contains(r));
  }

  @Test
  void aCopyHasTheActorsAndRequirements() throws Exception {
    SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder().fromNothing();
    checkIsCopied(context, new ActorDefinition(), ActorDefinition.class);
    checkIsCopied(context, new Requirements(), Requirements.class);
  }
}
