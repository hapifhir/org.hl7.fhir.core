package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.CodeSystem;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives a manager with a long random sequence of additions, removals and clears, and after every step compares
 * everything it answers with a model that is too simple to be wrong: a list of what should be registered, searched
 * from end to end. The sequences come from a seed, so a failure can be run again.
 *
 * The model covers resources that aren't from a package, with at most one resource for a url and version (the manager
 * has its own rules for which of several wins, and for packages: CanonicalResourceManagerTests has those)
 */
class CanonicalResourceManagerModelTests {

  private static final String[] URLS = {"http://example.org/cs/a", "http://example.org/cs/b", "http://example.org/cs/c", "http://example.org/cs/d"};
  private static final String[] VERSIONS = {null, "1.0.0", "1.0.1", "1.1.0", "2.0.0", "2.1.0", "2.1.3", "10.0.0"};
  private static final int STEPS = 400;

  private static class Registered {
    private final String id;
    private final String url;
    private final String version;
    private CodeSystem resource;

    Registered(String id, String url, String version, CodeSystem resource) {
      this.id = id;
      this.url = url;
      this.version = version;
      this.resource = resource;
    }
  }

  private static int[] parts(String version) {
    String[] p = version.split("\\.");
    return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
  }

  /** no version is before every version */
  private static int compare(String v1, String v2) {
    if (v1 == null || v2 == null) {
      return v1 == null ? (v2 == null ? 0 : -1) : 1;
    }
    int[] p1 = parts(v1);
    int[] p2 = parts(v2);
    for (int i = 0; i < 3; i++) {
      if (p1[i] != p2[i]) {
        return Integer.compare(p1[i], p2[i]);
      }
    }
    return 0;
  }

  private static String majMin(String version) {
    return version.substring(0, version.lastIndexOf('.'));
  }

  private final List<Registered> model = new ArrayList<>();

  private Registered find(String url, String version) {
    for (Registered r : model) {
      if (r.url.equals(url) && java.util.Objects.equals(r.version, version)) {
        return r;
      }
    }
    return null;
  }

  private Registered latest(String url, String majMin) {
    Registered latest = null;
    for (Registered r : model) {
      if (r.url.equals(url) && (majMin == null || (r.version != null && majMin.equals(majMin(r.version))))) {
        if (latest == null || compare(r.version, latest.version) > 0) {
          latest = r;
        }
      }
    }
    return latest;
  }

  private void removeId(String id) {
    model.removeIf(r -> r.id.equals(id));
  }

  @ParameterizedTest(name = "seed={0}, enforceUniqueId={1}, sealed={2}")
  @CsvSource({
    "1,false,false", "2,false,false", "3,false,false", "4,false,false", "5,false,false", "6,false,false",
    "1,true,false", "2,true,false", "3,true,false", "4,true,false", "5,true,false", "6,true,false",
    "7,false,true", "8,false,true", "9,false,true", "7,true,true", "8,true,true", "9,true,true"})
  void theManagerAgreesWithTheModel(long seed, boolean enforceUniqueId, boolean sealed) {
    Random rnd = new Random(seed);
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(enforceUniqueId);
    if (sealed) {
      m.seal();
    }
    int nextId = 0;
    for (int step = 0; step < STEPS; step++) {
      String at = "seed " + seed + " step " + step + ": ";
      int op = rnd.nextInt(100);
      if (op < 70) {
        String url = URLS[rnd.nextInt(URLS.length)];
        String version = VERSIONS[rnd.nextInt(VERSIONS.length)];
        Registered existing = find(url, version);
        boolean proxy = rnd.nextBoolean();
        if (proxy && existing != null) {
          continue; // a proxy never takes another's place, so this would make two for the url and version
        }
        String id;
        if (existing != null && rnd.nextBoolean()) {
          id = existing.id; // the same resource again
        } else if (enforceUniqueId && !model.isEmpty() && rnd.nextInt(10) == 0) {
          id = model.get(rnd.nextInt(model.size())).id; // the id of another resource, which it then replaces
        } else {
          id = "id" + (nextId++);
        }
        CodeSystem cs = new CodeSystem();
        cs.setId(id);
        cs.setUrl(url);
        cs.setVersion(version);
        at = at + (proxy ? "register " : "see ") + id + " " + url + "|" + version + ": ";
        if (proxy) {
          assertTrue(m.register(new ManagerTestProxy(cs), null), at);
        } else {
          m.see(cs, null);
        }
        if (existing != null && existing.id.equals(id)) {
          existing.resource = cs;
        } else {
          if (existing != null) {
            model.remove(existing);
          }
          if (enforceUniqueId) {
            removeId(id);
          }
          model.add(new Registered(id, url, version, cs));
        }
      } else if (op < 97) {
        String id = model.isEmpty() || rnd.nextInt(10) == 0 ? "missing" : model.get(rnd.nextInt(model.size())).id;
        at = at + "drop " + id + ": ";
        m.drop(id);
        removeId(id);
      } else {
        at = at + "clear: ";
        m.clear();
        model.clear();
      }
      check(m, at, sealed);
    }
  }

  private void check(CanonicalResourceManager<CodeSystem> m, String at, boolean sealed) {
    assertEquals(List.of(), m.checkIntegrity(), at);
    assertEquals(model.size(), m.size(), at);
    assertEquals(model.size(), m.entries().size(), at);
    Set<CodeSystem> expectedAll = new HashSet<>();
    for (Registered r : model) {
      expectedAll.add(r.resource);
      assertTrue(m.has(r.id), at + r.id);
    }
    assertEquals(expectedAll, new HashSet<>(m.getList()), at);
    assertFalse(m.has("missing"), at);

    for (String url : URLS) {
      Registered latest = latest(url, null);
      assertSame(latest == null ? null : latest.resource, m.get(url), at + url);
      assertEquals(latest != null, m.has(url), at + url);
      assertEquals(latest != null, m.exists(url), at + url);
      assertSame(latest == null ? null : latest.resource, m.getByPackage(url, List.of("some.package#1.0.0")), at + url);

      List<CodeSystem> expected = new ArrayList<>();
      for (Registered r : model) {
        if (r.url.equals(url)) {
          expected.add(r.resource);
        }
      }
      expected.sort((c1, c2) -> compare(c1.getVersion(), c2.getVersion()));
      assertEquals(expected, m.getForUrl(url), at + url);
      assertEquals(new HashSet<>(expected), new HashSet<>(m.getVersionList(url)), at + url);

      for (String version : VERSIONS) {
        if (version == null) {
          continue;
        }
        // the version itself, or failing that the latest with the same major.minor
        Registered r = find(url, version);
        if (r == null) {
          r = latest(url, majMin(version));
        }
        String what = at + url + "|" + version;
        assertSame(r == null ? null : r.resource, m.get(url, version), what);
        assertEquals(r != null, m.has(url, version), what);
        assertEquals(r != null, m.exists(url, version), what);
        assertEquals(r != null, m.existsByPackage(url, version, List.of("some.package#1.0.0")), what);
        assertSame(r == null ? null : r.resource, m.getByPackage(url, version, List.of("some.package#1.0.0")), what);

        Registered mm = latest(url, majMin(version));
        assertSame(mm == null ? null : mm.resource, m.get(url, majMin(version)), what + " (major.minor)");
      }
    }
    if (sealed) {
      for (CodeSystem cs : m.getList()) {
        assertTrue(cs.isFrozen(), at + cs.getId());
      }
    }
  }
}
