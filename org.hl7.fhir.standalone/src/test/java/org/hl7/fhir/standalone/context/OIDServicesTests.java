package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.NamingSystem;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemIdentifierType;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.context.IOIDServices;
import org.hl7.fhir.services.context.IOIDServices.OIDSummary;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OIDServicesTests {

  private static CodeSystem codeSystem(String id, String url, String version, PublicationStatus status, String... oids) {
    CodeSystem cs = new CodeSystem();
    cs.setId(id);
    cs.setUrl(url);
    cs.setVersion(version);
    cs.setStatus(status);
    for (String oid : oids) {
      cs.addIdentifier().setSystem("urn:ietf:rfc:3986").setValue("urn:oid:" + oid);
    }
    return cs;
  }

  @Test
  void theWellKnownCodeSystemsAreAlwaysThere() {
    OIDServices svc = new OIDServices();
    OIDSummary s = svc.urlsForOid("2.16.840.1.113883.6.96", "CodeSystem");
    assertEquals(1, s.urlCount());
    assertEquals("http://snomed.info/sct", s.getUrl());
    assertEquals(0, svc.urlsForOid("2.16.840.1.113883.6.96", "ValueSet").urlCount());
    assertEquals(0, svc.urlsForOid("1.2.3.4", null).urlCount());
    assertEquals(0, svc.urlsForOid(null, null).urlCount());
  }

  @Test
  void aResourceIsFoundByTheOidsInItsIdentifiers() {
    OIDServices svc = new OIDServices();
    svc.seeResource(codeSystem("a", "http://example.org/CodeSystem/a", "1.0.0", PublicationStatus.ACTIVE, "1.2.3.4", "1.2.3.5"), null);
    OIDSummary s = svc.urlsForOid("1.2.3.5", "CodeSystem");
    assertEquals(1, s.urlCount());
    assertEquals("http://example.org/CodeSystem/a", s.getUrl());
    assertEquals("1.0.0", s.getDefinitions().get(0).getVersion());
    assertEquals("active", s.getDefinitions().get(0).getStatus());
    assertNull(s.getDefinitions().get(0).getPackageSrc());
    assertEquals(1, svc.urlsForOid("1.2.3.4", null).urlCount());
    // an identifier that isn't an OID, and a system that is one, say nothing
    CodeSystem cs = codeSystem("b", "http://example.org/CodeSystem/b", null, PublicationStatus.ACTIVE);
    cs.addIdentifier(new Identifier().setSystem("urn:oid:1.2.3.6").setValue("b"));
    svc.seeResource(cs, null);
    assertEquals(0, svc.urlsForOid("1.2.3.6", null).urlCount());
  }

  @Test
  void anyCanonicalResourceCounts_andTheTypeCanBeAskedFor() {
    OIDServices svc = new OIDServices();
    ValueSet vs = new ValueSet();
    vs.setId("v");
    vs.setUrl("urn:oid:1.2.3.7");
    svc.seeResource(vs, "example.pkg#1.0.0");
    svc.seeResource(codeSystem("c", "http://example.org/CodeSystem/c", null, PublicationStatus.ACTIVE, "1.2.3.7"), null);
    assertEquals(2, svc.urlsForOid("1.2.3.7", null).urlCount());
    assertEquals("urn:oid:1.2.3.7", svc.urlsForOid("1.2.3.7", "ValueSet").getUrl());
    assertEquals("example.pkg#1.0.0", svc.urlsForOid("1.2.3.7", "ValueSet").getDefinitions().get(0).getPackageSrc());
    assertEquals("http://example.org/CodeSystem/c", svc.urlsForOid("1.2.3.7", "CodeSystem").getUrl());
  }

  @Test
  void aNamingSystemsOidLeadsToItsUri() {
    OIDServices svc = new OIDServices();
    NamingSystem ns = new NamingSystem();
    ns.setId("n");
    ns.setUrl("http://example.org/NamingSystem/n");
    ns.setKind(NamingSystemType.CODESYSTEM);
    ns.addUniqueId().setType(NamingSystemIdentifierType.URI).setValue("http://example.org/other");
    ns.addUniqueId().setType(NamingSystemIdentifierType.OID).setValue("1.2.3.8");
    ns.addUniqueId().setType(NamingSystemIdentifierType.URI).setValue("http://example.org/n").setPreferred(true);
    svc.seeResource(ns, null);
    // it's the code system that has the OID, not the naming system
    assertEquals("http://example.org/n", svc.urlsForOid("1.2.3.8", "CodeSystem").getUrl());
    assertEquals(0, svc.urlsForOid("1.2.3.8", "NamingSystem").urlCount());

    NamingSystem ids = new NamingSystem();
    ids.setId("i");
    ids.setKind(NamingSystemType.IDENTIFIER);
    ids.addUniqueId().setType(NamingSystemIdentifierType.OID).setValue("1.2.3.9");
    ids.addUniqueId().setType(NamingSystemIdentifierType.URI).setValue("http://example.org/ids");
    svc.seeResource(ids, null);
    assertEquals(0, svc.urlsForOid("1.2.3.9", "CodeSystem").urlCount());
    assertEquals("http://example.org/ids", svc.urlsForOid("1.2.3.9", "NamingSystem").getUrl());
  }

  @Test
  void whenThereIsMoreThanOneTheRetiredOnesAreLeftOut() {
    OIDServices svc = new OIDServices();
    svc.seeResource(codeSystem("old", "http://example.org/CodeSystem/old", "1.0.0", PublicationStatus.RETIRED, "1.2.4.1"), null);
    assertEquals(1, svc.urlsForOid("1.2.4.1", "CodeSystem").urlCount()); // the only one, so it's the answer
    svc.seeResource(codeSystem("new", "http://example.org/CodeSystem/new", "1.0.0", PublicationStatus.ACTIVE, "1.2.4.1"), null);
    OIDSummary s = svc.urlsForOid("1.2.4.1", "CodeSystem");
    assertEquals(1, s.urlCount());
    assertEquals("http://example.org/CodeSystem/new", s.getUrl());
  }

  @Test
  void whatAResourceSaidGoesWhenItIsDropped() {
    OIDServices svc = new OIDServices();
    svc.seeResource(codeSystem("d", "http://example.org/CodeSystem/d", "1.0.0", PublicationStatus.ACTIVE, "1.2.5.1", "1.2.5.2"), null);
    svc.seeResource(codeSystem("e", "http://example.org/CodeSystem/e", "1.0.0", PublicationStatus.ACTIVE, "1.2.5.1"), null);
    assertEquals(2, svc.urlsForOid("1.2.5.1", null).urlCount());
    svc.drop("CodeSystem", "d");
    assertEquals("http://example.org/CodeSystem/e", svc.urlsForOid("1.2.5.1", null).getUrl());
    assertEquals(0, svc.urlsForOid("1.2.5.2", null).urlCount());
    svc.drop("ValueSet", "e"); // not that one
    assertEquals(1, svc.urlsForOid("1.2.5.1", null).urlCount());
  }

  @Test
  void aResourceInAPackageIsHeardOfFromItsProxy_withoutLoadingIt() {
    OIDServices svc = new OIDServices();
    ManagerTestProxy p = new ManagerTestProxy(codeSystem("p", "http://example.org/CodeSystem/p", "2.0.0", PublicationStatus.ACTIVE));
    p.setOids(List.of("1.2.6.1", "1.2.6.2"), null, null);
    svc.seeProxy(p, "example.pkg#2.0.0");
    OIDSummary s = svc.urlsForOid("1.2.6.2", "CodeSystem");
    assertEquals("http://example.org/CodeSystem/p", s.getUrl());
    assertEquals("2.0.0", s.getDefinitions().get(0).getVersion());
    assertEquals("example.pkg#2.0.0", s.getDefinitions().get(0).getPackageSrc());
    assertEquals(0, p.loads.get());

    // a naming system: the OID is the OID of what the URI identifies
    NamingSystem ns = new NamingSystem();
    ns.setId("q");
    ns.setUrl("http://example.org/NamingSystem/q");
    ManagerTestProxy q = new ManagerTestProxy(ns);
    q.setOids(List.of("1.2.6.3"), "http://example.org/q", "codesystem");
    svc.seeProxy(q, "example.pkg#2.0.0");
    assertEquals("http://example.org/q", svc.urlsForOid("1.2.6.3", "CodeSystem").getUrl());
    assertEquals(0, q.loads.get());

    // a proxy with no OIDs says nothing
    svc.seeProxy(new ManagerTestProxy(codeSystem("r", "http://example.org/CodeSystem/r", "1.0.0", PublicationStatus.ACTIVE)), "example.pkg#2.0.0");

    svc.drop("CodeSystem", "p");
    assertEquals(0, svc.urlsForOid("1.2.6.1", null).urlCount());
    assertEquals(1, svc.urlsForOid("1.2.6.3", null).urlCount());
  }

  @Test
  void theStatusOfAResourceInAPackageIsOnlyAskedForWhenThereIsAChoice() {
    OIDServices svc = new OIDServices();
    ManagerTestProxy old = new ManagerTestProxy(codeSystem("old", "http://example.org/CodeSystem/old", "1.0.0", PublicationStatus.RETIRED));
    old.setOids(List.of("1.2.6.5"), null, null);
    svc.seeProxy(old, "example.pkg#1.0.0");
    assertEquals("http://example.org/CodeSystem/old", svc.urlsForOid("1.2.6.5", "CodeSystem").getUrl());
    assertEquals(0, old.loads.get());

    ManagerTestProxy current = new ManagerTestProxy(codeSystem("new", "http://example.org/CodeSystem/new", "1.0.0", PublicationStatus.ACTIVE));
    current.setOids(List.of("1.2.6.5"), null, null);
    svc.seeProxy(current, "example.pkg#1.0.0");
    OIDSummary s = svc.urlsForOid("1.2.6.5", "CodeSystem");
    assertEquals(1, s.urlCount());
    assertEquals("http://example.org/CodeSystem/new", s.getUrl());
    assertEquals(1, old.loads.get());
    assertEquals(1, current.loads.get());
  }

  @Test
  void aCopyKnowsWhatTheOriginalKnew_andTheyPartCompany() {
    OIDServices svc = new OIDServices();
    svc.seeResource(codeSystem("f", "http://example.org/CodeSystem/f", null, PublicationStatus.ACTIVE, "1.2.7.1"), null);
    OIDServices copy = new OIDServices();
    copy.copyFrom(svc);
    copy.seeResource(codeSystem("g", "http://example.org/CodeSystem/g", null, PublicationStatus.ACTIVE, "1.2.7.2"), null);
    copy.drop("CodeSystem", "f");
    assertEquals(1, svc.urlsForOid("1.2.7.1", null).urlCount());
    assertEquals(0, svc.urlsForOid("1.2.7.2", null).urlCount());
    assertEquals(0, copy.urlsForOid("1.2.7.1", null).urlCount());
    assertEquals(1, copy.urlsForOid("1.2.7.2", null).urlCount());
  }

  @Test
  void theContextKnowsTheOidsOfAPackageAndOfWhatIsAddedAndDropped() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    SimpleWorkerContext context = new SimpleWorkerContext(TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0")));
    // from the package: any code system in it that has an OID for an identifier
    CodeSystem found = null;
    String oid = null;
    for (CodeSystem cs : context.fetchResourcesByType(CodeSystem.class)) {
      for (Identifier id : cs.getIdentifierList()) {
        if (found == null && id.hasValue() && id.getValue().startsWith("urn:oid:")) {
          found = cs;
          oid = id.getValue().substring(8);
        }
      }
    }
    assertNotNull(found, "no code system in hl7.fhir.r5.core has an OID");
    assertEquals(found.getUrl(), IOIDServices.codeSystemForOid(context, oid));

    // added and dropped
    context.cacheResource(codeSystem("oid-test", "http://example.org/CodeSystem/oid-test", "1.0.0", PublicationStatus.ACTIVE, "1.2.8.1"));
    assertEquals("http://example.org/CodeSystem/oid-test", IOIDServices.codeSystemForOid(context, "1.2.8.1"));
    context.dropResource("CodeSystem", "oid-test");
    assertNull(IOIDServices.codeSystemForOid(context, "1.2.8.1"));

    // and when the context is sealed
    context.seal();
    context.cacheResource(codeSystem("oid-test-2", "http://example.org/CodeSystem/oid-test-2", "1.0.0", PublicationStatus.ACTIVE, "1.2.8.2"));
    assertEquals("http://example.org/CodeSystem/oid-test-2", IOIDServices.codeSystemForOid(context, "1.2.8.2"));
    assertEquals("http://loinc.org", IOIDServices.codeSystemForOid(context, "2.16.840.1.113883.6.1"));
  }
}
