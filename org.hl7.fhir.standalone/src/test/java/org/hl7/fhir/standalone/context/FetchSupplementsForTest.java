package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R6 counterpart of the org.hl7.fhir.r5 test of the same name.
 * fetchSupplementsFor finds the supplements for a system (and system|version) from the context's supplement index:
 * the supplemented code system doesn't have to be loaded (as for urn:ietf:bcp:47), and other code systems aren't
 * loaded to find them
 */
class FetchSupplementsForTest {

  private static final String SYSTEM = "http://example.org/fhir/CodeSystem/fetch-supplements-for-external";
  private static final String OTHER_SYSTEM = "http://example.org/fhir/CodeSystem/fetch-supplements-for-other";

  private static class CountingProxy extends CanonicalResourceProxy {
    private final CodeSystem cs;
    private final AtomicInteger loads = new AtomicInteger();

    CountingProxy(CodeSystem cs) {
      super("CodeSystem", cs.getId(), cs.getUrl(), cs.getVersion(), cs.getSupplements(), null, cs.getContent().toCode());
      this.cs = cs;
    }

    @Override
    public CanonicalResource loadResource() throws FHIRException {
      loads.incrementAndGet();
      return cs;
    }
  }

  private static CodeSystem codeSystem(String id, String version, CodeSystemContentMode content, String supplements) {
    CodeSystem cs = new CodeSystem();
    cs.setId(id);
    cs.setUrl("http://example.org/fhir/CodeSystem/fetch-supplements-for-" + id);
    cs.setVersion(version);
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(content);
    if (supplements != null) {
      cs.setSupplements(supplements);
    }
    return cs;
  }

  private SimpleWorkerContext context;
  private CountingProxy plain;
  private CountingProxy plainV2;
  private CountingProxy versioned;
  private CountingProxy otherVersion;
  private CountingProxy otherSystem;
  private CountingProxy notASupplement;

  @BeforeEach
  void setup() throws IOException {
    context = new SimpleWorkerContext((SimpleWorkerContext) TestingUtilities.getSharedWorkerContext());
    plain = new CountingProxy(codeSystem("plain", "1.0.0", CodeSystemContentMode.SUPPLEMENT, SYSTEM));
    // a second version of the same supplement
    plainV2 = new CountingProxy(codeSystem("plain", "2.0.0", CodeSystemContentMode.SUPPLEMENT, SYSTEM));
    versioned = new CountingProxy(codeSystem("versioned", "1.0.0", CodeSystemContentMode.SUPPLEMENT, SYSTEM + "|2.0"));
    otherVersion = new CountingProxy(codeSystem("other-version", "1.0.0", CodeSystemContentMode.SUPPLEMENT, SYSTEM + "|1.0"));
    otherSystem = new CountingProxy(codeSystem("other-system", "1.0.0", CodeSystemContentMode.SUPPLEMENT, OTHER_SYSTEM));
    notASupplement = new CountingProxy(codeSystem("complete", "1.0.0", CodeSystemContentMode.COMPLETE, null));
    PackageInformation pi = new PackageInformation("example.fetch.supplements.for", "1.0.0", "6.0.0", new Date());
    for (CountingProxy p : new CountingProxy[] { plain, plainV2, versioned, otherVersion, otherSystem, notASupplement }) {
      context.registerResourceFromPackage(p, pi);
    }
  }

  private static Set<CodeSystem> set(CountingProxy... proxies) {
    Set<CodeSystem> res = new HashSet<>();
    for (CountingProxy p : proxies) {
      res.add(p.cs);
    }
    return res;
  }

  private Set<CodeSystem> filteringAllCodeSystems(String system, String version) {
    Set<CodeSystem> res = new HashSet<>();
    for (CodeSystem cs : context.fetchResourcesByType(CodeSystem.class)) {
      if (cs.getContent() == CodeSystemContentMode.SUPPLEMENT && cs.hasSupplements()
        && (cs.getSupplements().equals(system) || cs.getSupplements().equals(system + "|" + version))) {
        res.add(cs);
      }
    }
    return res;
  }

  @Test
  void unversionedFindsEveryVersionOfTheSupplementsForTheSystem() {
    List<CodeSystem> actual = context.fetchSupplementsFor(SYSTEM, null);

    assertEquals(2, actual.size());
    assertEquals(set(plain, plainV2), new HashSet<>(actual));
  }

  @Test
  void versionedAlsoFindsTheSupplementsForThatVersion() {
    List<CodeSystem> actual = context.fetchSupplementsFor(SYSTEM, "2.0");

    assertEquals(3, actual.size());
    assertEquals(set(plain, plainV2, versioned), new HashSet<>(actual));
  }

  @Test
  void anUnknownSystemHasNoSupplements() {
    assertTrue(context.fetchSupplementsFor("http://example.org/fhir/CodeSystem/fetch-supplements-for-unknown", null).isEmpty());
  }

  @Test
  void otherCodeSystemsArentLoaded() {
    int otherSystemLoads = otherSystem.loads.get();
    int otherVersionLoads = otherVersion.loads.get();
    int notASupplementLoads = notASupplement.loads.get();

    context.fetchSupplementsFor(SYSTEM, "2.0");

    assertEquals(otherSystemLoads, otherSystem.loads.get(), "a supplement for another system shouldn't be loaded");
    assertEquals(otherVersionLoads, otherVersion.loads.get(), "a supplement for another version shouldn't be loaded");
    assertEquals(notASupplementLoads, notASupplement.loads.get(), "a code system that isn't a supplement shouldn't be loaded");
  }

  @Test
  void sameAsFilteringAllCodeSystems() {
    assertEquals(filteringAllCodeSystems(SYSTEM, null), new HashSet<>(context.fetchSupplementsFor(SYSTEM, null)));
    assertEquals(filteringAllCodeSystems(SYSTEM, "2.0"), new HashSet<>(context.fetchSupplementsFor(SYSTEM, "2.0")));
    assertEquals(filteringAllCodeSystems(SYSTEM, "1.0"), new HashSet<>(context.fetchSupplementsFor(SYSTEM, "1.0")));
  }
}
