package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What sealing promises (everything a sealed manager hands out is frozen), that a refused addition changes nothing,
 * what a failing loader leaves behind, and what unload() lets go of
 */
class CanonicalResourceManagerSealingTests {

  private static final String URL = "http://example.org/CodeSystem/a";
  private static final String SUPP_URL = "http://example.org/CodeSystem/a-supp";

  private static CodeSystem cs(String id, String url, String version) {
    CodeSystem cs = new CodeSystem();
    cs.setId(id);
    cs.setUrl(url);
    cs.setVersion(version);
    return cs;
  }

  private static CodeSystem supplement(String id) {
    CodeSystem cs = cs(id, SUPP_URL, "1.0.0");
    cs.setContent(CodeSystemContentMode.SUPPLEMENT);
    cs.setSupplements(URL);
    return cs;
  }

  private static StructureDefinition sd(String id, boolean snapshot) {
    StructureDefinition sd = new StructureDefinition();
    sd.setId(id);
    sd.setUrl("http://example.org/StructureDefinition/" + id);
    sd.setVersion("1.0.0");
    sd.setDerivation(TypeDerivationRule.CONSTRAINT);
    sd.getDifferential().addElement().setPath("Patient");
    if (snapshot) {
      sd.getSnapshot().addElement().setPath("Patient");
    }
    return sd;
  }

  private static PackageInformation pkg(String id) {
    return new PackageInformation(id, "1.0.0", "5.0.0", new Date());
  }

  private static void add(CanonicalResourceManager<CodeSystem> m, CodeSystem cs, PackageInformation pi, boolean proxy) {
    if (proxy) {
      m.register(new ManagerTestProxy(cs), pi);
    } else {
      m.see(cs, pi);
    }
  }

  /** everything any of the read methods returns */
  private static List<CodeSystem> everythingHandedOut(CanonicalResourceManager<CodeSystem> m, PackageInformation pi) {
    List<String> pvl = Arrays.asList(pi.getVID());
    List<CodeSystem> all = new ArrayList<>();
    all.add(m.get(URL));
    all.add(m.get(URL, "1.0.0"));
    all.add(m.get(URL, "1.0"));
    all.add(m.get(URL, "2.0.0"));
    all.add(m.getByPackage(URL, pvl));
    all.add(m.getByPackage(URL, "1.0.0", pvl));
    all.add(m.get(SUPP_URL));
    all.addAll(m.getForUrl(URL));
    all.addAll(m.getList());
    all.addAll(m.getSortedList());
    all.addAll(m.getVersionList(URL));
    all.addAll(m.getSupplements(URL));
    all.addAll(m.getSupplements(URL, "1.0.0"));
    all.addAll(m.getSupplements(m.get(URL)));
    all.addAll(m.getAllSupplements());
    m.listAll(all);
    for (CanonicalResourceManager<CodeSystem>.CachedCanonicalResource<CodeSystem> e : m.entries()) {
      all.add(e.getResource());
      all.add(e.getResourceIfLoaded());
    }
    return all;
  }

  @ParameterizedTest(name = "proxy={0}, sealed first={1}")
  @CsvSource({"false,false", "false,true", "true,false", "true,true"})
  void everythingASealedManagerHandsOutIsFrozen(boolean proxy, boolean sealFirst) {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    if (sealFirst) {
      m.seal();
    }
    add(m, cs("a1", URL, "1.0.0"), pi, proxy);
    add(m, cs("a2", URL, "2.0.0"), pi, proxy);
    add(m, supplement("s1"), pi, proxy);
    if (!sealFirst) {
      if (proxy) {
        assertNotNull(m.get(URL, "1.0.0")); // one loaded before it's sealed, the others after
      }
      m.seal();
    }
    assertTrue(m.isSealed());
    List<CodeSystem> all = everythingHandedOut(m, pi);
    assertTrue(all.size() > 20);
    for (CodeSystem cs : all) {
      assertNotNull(cs);
      assertTrue(cs.isFrozen(), cs.getId() + " is not frozen");
      assertSame(pi, cs.getSourcePackage());
    }
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void anUnsealedManagerFreezesNothing() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    add(m, cs("a1", URL, "1.0.0"), pi, false);
    add(m, cs("a2", URL, "2.0.0"), pi, true);
    add(m, supplement("s1"), pi, true);
    assertFalse(m.isSealed());
    for (CodeSystem cs : everythingHandedOut(m, pi)) {
      assertFalse(cs.isFrozen());
    }
  }

  @Test
  void aLoaderMayReturnAResourceThatIsAlreadyFrozen() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    CodeSystem cs = cs("a1", URL, "1.0.0");
    cs.freeze();
    m.register(new ManagerTestProxy(cs), null);
    assertSame(cs, m.get(URL));
  }

  @Test
  void aRefusedResourceChangesNothing() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    m.see(cs("a1", URL, "1.0.0"), null);
    Set<String> keys = m.keys();

    CodeSystem noId = cs(null, URL, "2.0.0");
    noId.freeze();
    assertThrows(IllegalStateException.class, () -> m.see(noId, null));

    CodeSystem otherPackage = cs("a3", URL, "3.0.0");
    otherPackage.freeze();
    assertThrows(IllegalStateException.class, () -> m.see(otherPackage, pkg("example.pkg")));

    assertThrows(FHIRException.class, () -> m.register(new ManagerTestProxy(cs(null, URL, "4.0.0")), null));

    assertEquals(1, m.size());
    assertEquals(keys, m.keys());
    assertEquals("1.0.0", m.get(URL).getVersion());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void aFrozenResourceThatAlreadyHasItsPackageIsAccepted() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    CodeSystem cs = cs("a1", URL, "1.0.0");
    cs.setSourcePackage(pi);
    cs.freeze();
    m.see(cs, pi);
    assertSame(cs, m.getByPackage(URL, Arrays.asList(pi.getVID())));
  }

  @Test
  void aBatchWithOneBadResourceAddsNone() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    CodeSystem bad = cs(null, URL, "2.0.0");
    bad.freeze();
    List<CodeSystem> batch = Arrays.asList(cs("a1", URL, "1.0.0"), bad, cs("a3", URL, "3.0.0"));
    assertThrows(IllegalStateException.class, () -> m.seeAll(batch, null));
    assertEquals(0, m.size());
    assertNull(m.get(URL));
    assertEquals(List.of(), m.checkIntegrity());

    List<CanonicalResourceProxy> proxies = Arrays.asList(new ManagerTestProxy(cs("a1", URL, "1.0.0")), new ManagerTestProxy(cs(null, URL, "2.0.0")));
    assertThrows(FHIRException.class, () -> m.registerAll(proxies, null));
    assertEquals(0, m.size());
  }

  @Test
  void aBatchIsAddedWhole() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    m.seeAll(Arrays.asList(cs("a1", URL, "1.0.0"), cs("a2", URL, "2.0.0")), null);
    List<CanonicalResourceProxy> proxies = Arrays.asList(new ManagerTestProxy(cs("a3", URL, "3.0.0")), new ManagerTestProxy(supplement("s1")));
    assertEquals(proxies, m.registerAll(proxies, null));
    assertEquals(4, m.size());
    assertEquals("3.0.0", m.get(URL).getVersion());
    assertTrue(m.get(URL).isFrozen());
    assertEquals(1, m.getSupplements(URL).size());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void aLoaderThatFailsLeavesTheManagerUsable() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    CodeSystem a = cs("a1", URL, "1.0.0");
    AtomicBoolean fail = new AtomicBoolean(true);
    ManagerTestProxy proxy = new ManagerTestProxy(a, () -> {
      if (fail.get()) {
        throw new FHIRException("can't read it");
      }
      return a;
    });
    m.register(proxy, null);
    m.see(cs("b1", "http://example.org/CodeSystem/b", "1.0.0"), null);

    assertThrows(FHIRException.class, () -> m.get(URL));
    // it's still registered, everything that doesn't need the resource still works, and so does everything else
    assertTrue(m.has(URL));
    assertTrue(m.exists(URL, "1.0.0"));
    assertEquals(2, m.size());
    assertNotNull(m.get("http://example.org/CodeSystem/b"));
    assertThrows(FHIRException.class, () -> m.getList());
    m.see(cs("c1", "http://example.org/CodeSystem/c", "1.0.0"), null);
    // and it's tried again the next time
    fail.set(false);
    assertSame(a, m.get(URL));
    assertEquals(3, proxy.loads.get());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void aLoaderThatReturnsNothingIsAnError() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.register(new ManagerTestProxy(cs("a1", URL, "1.0.0"), () -> null), null);
    assertThrows(Throwable.class, () -> m.get(URL));
    assertTrue(m.has(URL));
  }

  @Test
  void clearEmptiesEverything() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    add(m, cs("a1", URL, "1.0.0"), pi, false);
    add(m, cs("a2", URL, "2.0.0"), pi, true);
    add(m, supplement("s1"), pi, false);
    m.clear();
    assertEquals(0, m.size());
    assertNull(m.get(URL));
    assertNull(m.get(URL, "1.0.0"));
    assertFalse(m.has(URL));
    assertFalse(m.exists(URL));
    assertTrue(m.getForUrl(URL).isEmpty());
    assertTrue(m.getVersionList(URL).isEmpty());
    assertTrue(m.getSupplements(URL).isEmpty());
    assertTrue(m.getAllSupplements().isEmpty());
    assertTrue(m.keys().isEmpty());
    assertTrue(m.entries().isEmpty());
    assertFalse(m.mayHaveSupplementsWithCodeSystemUrl());
    assertEquals(List.of(), m.checkIntegrity());
    // and it can be used again
    add(m, cs("a1", URL, "1.0.0"), pi, false);
    assertEquals(1, m.getForUrl(URL).size());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void keysAndEntriesAreCopies() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.see(cs("a1", URL, "1.0.0"), null);
    Set<String> keys = m.keys();
    List<CanonicalResourceManager<CodeSystem>.CachedCanonicalResource<CodeSystem>> entries = m.entries();
    m.see(cs("a2", URL, "2.0.0"), null);
    assertFalse(keys.contains(URL + "|2.0.0"));
    assertEquals(1, entries.size());
    keys.clear();
    entries.clear();
    assertEquals(2, m.size());
    assertEquals("2.0.0", m.get(URL).getVersion());
  }

  @Test
  void theSameResourceAgainTakesThePlaceOfTheFirst() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    CodeSystem first = cs("a1", URL, "1.0.0");
    CodeSystem second = cs("a1", URL, "1.0.0");
    m.see(first, null);
    m.see(second, null);
    assertEquals(1, m.size());
    assertSame(second, m.get(URL));
    assertTrue(second.isFrozen());
    // the same url and version with another id: the old one goes, and so does its id
    CodeSystem third = cs("a9", URL, "1.0.0");
    m.see(third, null);
    assertEquals(1, m.size());
    assertSame(third, m.get(URL, "1.0.0"));
    assertFalse(m.has("a1"));
    assertTrue(m.has("a9"));
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void aCopyOfASealedManagerIsNotSealed() {
    CanonicalResourceManager<CodeSystem> source = new CanonicalResourceManager<>(false);
    source.register(new ManagerTestProxy(cs("a1", URL, "1.0.0")), null);
    source.seal();
    CanonicalResourceManager<CodeSystem> copy = new CanonicalResourceManager<>(false);
    copy.copy(source);
    assertFalse(copy.isSealed());
    // what it shares with the source is frozen, even what is only loaded now
    assertTrue(copy.get(URL).isFrozen());
    assertSame(source.get(URL), copy.get(URL));
    // what's added to it is its own: not frozen, and not in the source
    CodeSystem added = cs("a2", URL, "2.0.0");
    copy.see(added, null);
    assertFalse(copy.get(URL).isFrozen());
    added.setTitle("still being worked on");
    assertEquals(1, source.size());
    // until the copy is sealed
    copy.seal();
    assertTrue(added.isFrozen());
    assertEquals(List.of(), copy.checkIntegrity());
  }

  @Test
  void aSealedManagerThatCopiesAnotherSealsWhatItTakesOn() {
    CanonicalResourceManager<CodeSystem> source = new CanonicalResourceManager<>(false);
    CodeSystem a = cs("a1", URL, "1.0.0");
    source.see(a, null);
    CanonicalResourceManager<CodeSystem> copy = new CanonicalResourceManager<>(false);
    copy.seal();
    copy.copy(source);
    assertTrue(copy.isSealed());
    assertTrue(a.isFrozen());
  }

  @Test
  void sealingACopyFreezesWhatItSharesWithTheSource() {
    CanonicalResourceManager<CodeSystem> source = new CanonicalResourceManager<>(false);
    source.register(new ManagerTestProxy(cs("a1", URL, "1.0.0")), null);
    source.see(cs("a2", URL, "2.0.0"), null);
    CanonicalResourceManager<CodeSystem> copy = new CanonicalResourceManager<>(false);
    copy.copy(source);
    copy.seal();
    assertFalse(source.isSealed());
    // the two share the resources, so the source hands out frozen ones too, including one it loads later
    assertTrue(source.get(URL, "2.0.0").isFrozen());
    assertTrue(source.get(URL, "1.0.0").isFrozen());
    assertSame(source.get(URL, "1.0.0"), copy.get(URL, "1.0.0"));
  }

  @Test
  void theSourceOfASealedCopyReplacesAResourceWithoutChangingTheCopy() {
    CanonicalResourceManager<StructureDefinition> source = new CanonicalResourceManager<>(false);
    StructureDefinition first = sd("p1", true);
    source.see(first, null);
    CanonicalResourceManager<StructureDefinition> copy = new CanonicalResourceManager<>(false);
    copy.copy(source);
    copy.seal();
    // the source isn't sealed: the same url and version again is its own, and isn't frozen (it has no snapshot yet,
    // and a frozen definition never gets one)
    StructureDefinition second = sd("p1", false);
    source.see(second, null);
    assertSame(second, source.get(first.getUrl(), "1.0.0"));
    assertFalse(second.isFrozen());
    assertEquals(1, source.size());
    // and the sealed copy still hands out what it was sealed with
    assertSame(first, copy.get(first.getUrl(), "1.0.0"));
    assertEquals(List.of(), source.checkIntegrity());
    assertEquals(List.of(), copy.checkIntegrity());
  }

  @Test
  void theSourceOfACopyReplacesAResourceBeforeTheCopyIsSealedWithoutChangingTheCopy() {
    CanonicalResourceManager<StructureDefinition> source = new CanonicalResourceManager<>(false);
    StructureDefinition first = sd("p1", true);
    source.see(first, null);
    CanonicalResourceManager<StructureDefinition> copy = new CanonicalResourceManager<>(false);
    copy.copy(source);
    // the other order: the source is given the same url and version again, and then the copy is sealed. What the
    // source was given is its own: it isn't what the copy has, and sealing the copy doesn't freeze it
    StructureDefinition second = sd("p1", false);
    source.see(second, null);
    copy.seal();
    assertSame(second, source.get(first.getUrl(), "1.0.0"));
    assertFalse(second.isFrozen());
    assertEquals(1, source.size());
    assertSame(first, copy.get(first.getUrl(), "1.0.0"));
    assertTrue(first.isFrozen());
    assertEquals(1, copy.size());
    assertEquals(List.of(), source.checkIntegrity());
    assertEquals(List.of(), copy.checkIntegrity());
  }

  @Test
  void aCopyReplacesAResourceWithoutChangingTheSource() {
    CanonicalResourceManager<StructureDefinition> source = new CanonicalResourceManager<>(false);
    StructureDefinition first = sd("p1", true);
    source.see(first, null);
    CanonicalResourceManager<StructureDefinition> copy = new CanonicalResourceManager<>(false);
    copy.copy(source);
    // neither is sealed. What is added to the copy is its own, when it's the same url and version too
    StructureDefinition second = sd("p1", false);
    copy.see(second, null);
    assertSame(second, copy.get(first.getUrl(), "1.0.0"));
    assertSame(first, source.get(first.getUrl(), "1.0.0"));
    source.seal();
    assertTrue(first.isFrozen());
    assertFalse(second.isFrozen());
    assertEquals(1, source.size());
    assertEquals(1, copy.size());
    assertEquals(List.of(), source.checkIntegrity());
    assertEquals(List.of(), copy.checkIntegrity());
  }

  @Test
  void aManagerThatHasNotBeenCopiedReplacesAResourceInPlace() {
    CanonicalResourceManager<StructureDefinition> m = new CanonicalResourceManager<>(false);
    StructureDefinition first = sd("p1", true);
    m.see(first, null);
    StructureDefinition second = sd("p1", false);
    m.see(second, null);
    assertSame(second, m.get(first.getUrl(), "1.0.0"));
    assertEquals(1, m.size());
    assertEquals(List.of(), m.checkIntegrity());
  }

  // -- unload ------------------------------------------------------------------------------------------------------

  @Test
  void unloadKeepsEverything() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    ManagerTestProxy proxy = new ManagerTestProxy(cs("a1", URL, "1.0.0"));
    m.register(proxy, pi);
    add(m, cs("a2", URL, "2.0.0"), pi, false);
    add(m, supplement("s1"), pi, true);
    CodeSystem held = m.get(URL, "1.0.0");

    m.unload();
    // whoever owns the manager can still be asked for what it holds
    assertEquals(3, m.size());
    assertSame(held, m.get(URL, "1.0.0"));
    assertEquals("2.0.0", m.get(URL).getVersion());
    assertEquals(1, m.getSupplements(URL).size());
    assertEquals(1, proxy.loads.get());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @Test
  void clearEmptiesTheManager() {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    PackageInformation pi = pkg("example.pkg");
    ManagerTestProxy proxy = new ManagerTestProxy(cs("a1", URL, "1.0.0"));
    m.register(proxy, pi);
    add(m, cs("a2", URL, "2.0.0"), pi, false);
    add(m, supplement("s1"), pi, true);
    CodeSystem held = m.get(URL, "1.0.0");
    CanonicalResourceManager<CodeSystem> copy = new CanonicalResourceManager<>(false);
    copy.copy(m);

    m.clear();
    // it holds nothing, whether it was given or to be loaded, and nothing is loaded again
    assertEquals(0, m.size());
    assertTrue(m.entries().isEmpty());
    assertTrue(m.keys().isEmpty());
    assertNull(m.get(URL));
    assertNull(m.get(URL, "1.0.0"));
    assertFalse(m.has(URL));
    assertFalse(m.exists(URL, "2.0.0"));
    assertTrue(m.getList().isEmpty());
    assertTrue(m.getForUrl(URL).isEmpty());
    assertTrue(m.getSupplements(URL).isEmpty());
    assertEquals(1, proxy.loads.get());
    assertEquals(List.of(), m.checkIntegrity());
    // what someone else still holds is theirs, and so is a copy made before
    assertEquals("1.0.0", held.getVersion());
    assertEquals(3, copy.size());
    assertSame(held, copy.get(URL, "1.0.0"));
  }

  @Test
  void theEntriesSayWhatHasHappenedToAResourceWithoutLoadingIt() {
    CanonicalResourceManager<StructureDefinition> m = new CanonicalResourceManager<>(false);
    ManagerTestProxy proxy = new ManagerTestProxy(sd("with", true));
    m.register(proxy, null);
    CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> e = m.entries().get(0);
    assertTrue(e.isDeferred());
    assertFalse(e.isLoaded());
    assertNull(e.getResourceIfLoaded());
    assertFalse(e.isCameWithSnapshot());
    assertEquals("constraint", e.getDerivation());
    assertEquals("StructureDefinition", e.getType());
    assertEquals(0, e.getFetchCount());
    assertEquals(0, proxy.loads.get());
    assertTrue(m.exists("http://example.org/StructureDefinition/with", "1.0.0"));
    assertEquals(0, proxy.loads.get());

    assertNotNull(m.get("http://example.org/StructureDefinition/with"));
    assertTrue(e.isLoaded());
    assertTrue(e.isCameWithSnapshot());
    assertEquals(1, e.getFetchCount());
    assertEquals(1, proxy.loads.get());
  }

  /** a value set built in code: nothing has given it a model context */
  private static org.hl7.fhir.model.core.ValueSet builtInCode(String id) {
    org.hl7.fhir.model.core.ValueSet vs = new org.hl7.fhir.model.core.ValueSet();
    vs.setId(id);
    vs.setUrl("http://example.org/ValueSet/" + id);
    vs.setVersion("1.0.0");
    vs.getCompose().addInclude().setSystem("http://example.org/CodeSystem/x").addConcept().setCode("a");
    return vs;
  }

  @Test
  void aResourceWithNoModelContextIsGivenOneBeforeItIsFrozen() throws Exception {
    org.hl7.fhir.model.IModelContext mc = org.hl7.fhir.model.ModelContext.fullCoreContext();
    CanonicalResourceManager<org.hl7.fhir.model.core.ValueSet> manager = new CanonicalResourceManager<>(false);
    org.hl7.fhir.model.core.ValueSet before = builtInCode("built-before");
    assertNull(before.getModelContext());
    manager.see(before, null);
    manager.seal(mc);
    assertTrue(before.isFrozen());
    assertSame(mc, before.getModelContext());
    assertSame(mc, before.getCompose().getModelContext());
    // so it can be composed - which is what a terminology cache does to it, and would be a change to it otherwise
    assertTrue(new org.hl7.fhir.model.core.formats.JsonParser(mc).composeString(before).contains("built-before"));
    // and a new value set can share what it has
    org.hl7.fhir.model.core.ValueSet wrapper = new org.hl7.fhir.model.core.ValueSet(before.getModelContext());
    wrapper.setCompose(before.getCompose());
    assertTrue(new org.hl7.fhir.model.core.formats.JsonParser(mc).composeString(wrapper).contains("http://example.org/CodeSystem/x"));

    // the same for one that's added once the manager is sealed
    org.hl7.fhir.model.core.ValueSet after = builtInCode("built-after");
    manager.see(after, null);
    assertTrue(after.isFrozen());
    assertSame(mc, after.getModelContext());
    assertTrue(new org.hl7.fhir.model.core.formats.JsonParser(mc).composeString(after).contains("built-after"));
  }
}
