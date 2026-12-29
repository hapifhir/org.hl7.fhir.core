package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.NamingSystem;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemIdentifierType;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemType;
import org.hl7.fhir.model.core.NamingSystem.NamingSystemUniqueIdComponent;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.IOIDServices;
import org.hl7.fhir.utilities.OIDUtilities;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What a context knows about OIDs: for an OID, the urls (and versions) of the resources that have it. That's all that's
 * kept: a map of sets.
 *
 * It hears about OIDs in two ways. For a resource in a package, from the proxy that stands for it until it's loaded,
 * which has the OIDs that the package's .oids.json gives for it (see NpmPackageIndexBuilder), so the resource doesn't
 * have to be loaded to find out what OIDs it has. And for a resource that is added to the context, from the resource
 * itself: an identifier with the value urn:oid:[oid], or a url that is one.
 *
 * A NamingSystem is different: its OIDs aren't its own, they belong to what it describes, which is known by the URI
 * that is another of its unique ids. So an OID from a naming system leads to that URI, with no version, and for a naming
 * system of kind codesystem it counts as the OID of a code system.
 *
 * The OIDs of the well known code systems (see OIDUtilities.knownCodeSystemOids()) are there from the start, so that
 * they are found whatever is loaded.
 *
 * Thread safe: everything is synchronized, and nothing that's handed out is changed afterwards.
 */
public class OIDServices implements IOIDServices {

  private static final String OID_PREFIX = "urn:oid:";

  /**
   * What has an OID, and the resource that said so, so that it can be dropped when the resource is. The status isn't
   * known for a resource that hasn't been loaded: it's only wanted when there's more than one answer, and then the
   * resource is asked (which loads it)
   */
  private static class Entry {
    private final String oid;
    private final String type;
    private final String url;
    private final String version;
    private final String packageSrc;
    private final String sourceType;
    private final String sourceId;
    private final String status;
    private final CanonicalResourceProxy proxy;

    private Entry(String oid, String type, String url, String version, String status, CanonicalResourceProxy proxy, String packageSrc, String sourceType, String sourceId) {
      this.oid = oid;
      this.type = type;
      this.url = url;
      this.version = version;
      this.status = status;
      this.proxy = proxy;
      this.packageSrc = packageSrc;
      this.sourceType = sourceType;
      this.sourceId = sourceId;
    }

    private OIDDefinition definition(boolean withStatus) {
      String st = status;
      if (st == null && withStatus && proxy != null) {
        try {
          CanonicalResource cr = proxy.getResource();
          st = cr != null && cr.hasStatus() ? cr.getStatus().toCode() : null;
        } catch (Exception e) {
          st = null; // it can't be loaded, so there's no knowing
        }
      }
      return new OIDDefinition(type, oid, url, version, st, packageSrc);
    }

    @Override
    public boolean equals(Object o) {
      if (!(o instanceof Entry)) {
        return false;
      }
      Entry e = (Entry) o;
      return Objects.equals(type, e.type) && Objects.equals(url, e.url) && Objects.equals(version, e.version) && Objects.equals(packageSrc, e.packageSrc)
        && Objects.equals(sourceType, e.sourceType) && Objects.equals(sourceId, e.sourceId);
    }

    @Override
    public int hashCode() {
      return Objects.hash(type, url, version, packageSrc, sourceType, sourceId);
    }
  }

  private final Map<String, Set<Entry>> map = new HashMap<>();

  public OIDServices() {
    super();
    for (Map.Entry<String, String> e : OIDUtilities.knownCodeSystemOids().entrySet()) {
      register(e.getKey(), "CodeSystem", e.getValue(), null, null, null, null, null, null);
    }
  }

  /**
   * add everything that another one knows
   */
  public void copyFrom(OIDServices other) {
    Map<String, Set<Entry>> copy = new HashMap<>();
    synchronized (other) {
      for (Map.Entry<String, Set<Entry>> e : other.map.entrySet()) {
        copy.put(e.getKey(), new LinkedHashSet<>(e.getValue()));
      }
    }
    synchronized (this) {
      for (Map.Entry<String, Set<Entry>> e : copy.entrySet()) {
        map.computeIfAbsent(e.getKey(), k -> new LinkedHashSet<>()).addAll(e.getValue());
      }
    }
  }

  private synchronized void register(String oid, String type, String url, String version, String status, CanonicalResourceProxy proxy, String packageSrc, String sourceType, String sourceId) {
    if (oid == null || oid.isEmpty() || url == null) {
      return;
    }
    map.computeIfAbsent(oid, k -> new LinkedHashSet<>()).add(new Entry(oid, type, url, version, status, proxy, packageSrc, sourceType, sourceId));
  }

  /**
   * A resource has been added to the context
   *
   * @param packageSrc the package it came from (id#version), or null if it didn't come from a package
   */
  public void seeResource(Resource r, String packageSrc) {
    if (r instanceof NamingSystem) {
      NamingSystem ns = (NamingSystem) r;
      String uri = null;
      List<String> oids = new ArrayList<>();
      for (NamingSystemUniqueIdComponent id : ns.getUniqueIdList()) {
        if (!id.hasValue()) {
          continue;
        }
        if (id.getType() == NamingSystemIdentifierType.OID) {
          oids.add(id.getValue());
        } else if (id.getType() == NamingSystemIdentifierType.URI && (uri == null || (id.hasPreferred() && id.getPreferred()))) {
          uri = id.getValue();
        }
      }
      String type = typeForNamingSystem(ns.getKind() == null ? null : ns.getKind().toCode());
      for (String oid : oids) {
        register(oid, type, uri, null, status(ns), null, packageSrc, "NamingSystem", ns.getIdBase()); // no version: the naming system's version is not a version of what it describes
      }
    } else if (r instanceof CanonicalResource) {
      CanonicalResource cr = (CanonicalResource) r;
      if (!cr.hasUrl() || cr.getUrl() == null) {
        return;
      }
      if (cr.getUrl().startsWith(OID_PREFIX)) {
        register(cr.getUrl().substring(OID_PREFIX.length()), cr.fhirType(), cr.getUrl(), cr.getVersion(), status(cr), null, packageSrc, cr.fhirType(), cr.getIdBase());
      }
      for (Identifier id : cr.getIdentifierList()) {
        if (id.hasValue() && id.getValue() != null && id.getValue().startsWith(OID_PREFIX)) {
          register(id.getValue().substring(OID_PREFIX.length()), cr.fhirType(), cr.getUrl(), cr.getVersion(), status(cr), null, packageSrc, cr.fhirType(), cr.getIdBase());
        }
      }
    }
  }

  private String status(CanonicalResource cr) {
    return cr.hasStatus() ? cr.getStatus().toCode() : null;
  }

  private static String typeForNamingSystem(String kind) {
    return NamingSystemType.CODESYSTEM.toCode().equals(kind) ? "CodeSystem" : "NamingSystem";
  }

  /**
   * A resource in a package has been registered with the context, by the proxy that stands for it until it's loaded.
   * The proxy knows the OIDs that the index of the package gives for the resource (see CanonicalResourceProxy.setOids())
   *
   * @param packageSrc the package it came from (id#version)
   */
  public void seeProxy(CanonicalResourceProxy proxy, String packageSrc) {
    if (proxy.getOids().isEmpty()) {
      return;
    }
    boolean ns = "NamingSystem".equals(proxy.getType());
    String type = ns ? typeForNamingSystem(proxy.getKind()) : proxy.getType();
    String url = ns ? proxy.getOidUri() : proxy.getUrl();
    // no version for a naming system: its version is not a version of what it describes
    String version = ns ? null : proxy.getVersion();
    for (String oid : proxy.getOids()) {
      register(oid, type, url, version, null, proxy, packageSrc, proxy.getType(), proxy.getId());
    }
  }

  /**
   * A resource has been dropped from the context: what's known about OIDs from it goes too
   */
  public synchronized void drop(String fhirType, String id) {
    if (fhirType == null || id == null) {
      return;
    }
    Iterator<Map.Entry<String, Set<Entry>>> i = map.entrySet().iterator();
    while (i.hasNext()) {
      Set<Entry> set = i.next().getValue();
      set.removeIf(e -> fhirType.equals(e.sourceType) && id.equals(e.sourceId));
      if (set.isEmpty()) {
        i.remove();
      }
    }
  }

  public synchronized void clear() {
    map.clear();
  }

  /**
   * @param oid the OID (without urn:oid:)
   * @param resourceType the type of resource that's wanted, or null for any
   * @return what has that OID. If there's more than one, the retired ones are left out (unless they all are)
   */
  @Override
  public OIDSummary urlsForOid(String oid, String resourceType) {
    List<Entry> matches = new ArrayList<>();
    synchronized (this) {
      Set<Entry> set = oid == null ? null : map.get(oid);
      if (set != null) {
        for (Entry e : set) {
          if (resourceType == null || resourceType.equals(e.type)) {
            matches.add(e);
          }
        }
      }
    }
    // not holding the lock from here: finding out the status of a resource can mean loading it
    OIDSummary summary = new OIDSummary();
    if (matches.size() > 1) {
      List<OIDDefinition> all = new ArrayList<>();
      for (Entry e : matches) {
        all.add(e.definition(true));
      }
      for (OIDDefinition d : all) {
        if (!"retired".equals(d.getStatus())) {
          summary.addOID(d);
        }
      }
      if (summary.getDefinitions().isEmpty()) {
        summary.addOIDs(all);
      }
    } else {
      for (Entry e : matches) {
        summary.addOID(e.definition(false));
      }
    }
    summary.sort();
    return summary;
  }
}
