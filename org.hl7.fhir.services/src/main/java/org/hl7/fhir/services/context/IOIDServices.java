package org.hl7.fhir.services.context;

import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.OIDUtilities;

import java.util.*;

/**
 * What a context knows about OIDs: which resources have which OID.
 *
 * <h2>Changes in 7.0.12 (towards a worker context that threads can share)</h2>
 * <ul>
 * <li>codeSystemForOid(context, oid) is new: the one place that turns an OID into the url of a code system. It takes
 *   the OID with or without urn:oid:, works for a context that has no OID services, and falls back to the OIDs that
 *   are known anyway (OIDUtilities). It does not turn the OID of a v2 table (2.16.840.1.113883.12.N) into the code
 *   system: only the OID of the code system itself (2.16.840.1.113883.18.N) is the code system's</li>
 * <li>What urlsForOid() answers from has changed. The implementation in org.hl7.fhir.standalone (OIDServices) reads
 *   the .oids.json index of each package (built for a package that doesn't come with one) and no
 *   longer reads .index.db; it also knows the OIDs in NamingSystems, which were never indexed before, and the OIDs
 *   of resources that are added outside a package. A resource that the context refused isn't reported</li>
 * <li>A match that comes from a NamingSystem has no version, and OIDDefinition.summary() doesn't put a | after the
 *   url for it</li>
 * </ul>
 */
public interface IOIDServices {

  public static class OIDDefinitionComparer implements Comparator<OIDDefinition> {

    @Override
    public int compare(OIDDefinition o1, OIDDefinition o2) {
      if (o1.getUrl().equals(o2.getUrl())) {
        return -o1.getVersion().compareTo(o2.getVersion());
      } else {
        return o1.getUrl().compareTo(o2.getUrl());
      }
    }
  }

  public static class OIDDefinition {
    private String type;
    private String oid;
    private String url;
    private String version;
    private String packageSrc;
    private String status;
    public OIDDefinition(String type, String oid, String url, String version, String status, String packageSrc) {
      super();
      this.type = type;
      this.oid = oid;
      this.url = url;
      this.version = version == null ? "" : version;
      this.packageSrc = packageSrc;
      this.status = status;
    }
    public String getType() {
      return type;
    }
    public String getOid() {
      return oid;
    }
    public String getUrl() {
      return url;
    }
    public String getVersion() {
      return version;
    }
    public String getStatus() {
      return status;
    }
    public String getPackageSrc() {
      return packageSrc;
    }
    public String summary() {
      return url+(version == null || version.isEmpty() ? "" : "|"+version)+(packageSrc != null ? "("+packageSrc+")" : "");
    }
    public boolean matches(OIDDefinition t) {
      return url.equals(t.url) && version.equals(t.version);
    }

  }

  public static class OIDSummary {
    private List<OIDDefinition> definitions = new ArrayList<>();
    private List<String> urls = new ArrayList<>();

    public void addOID(OIDDefinition d) {
      for (OIDDefinition t : definitions) {
        boolean isMatch = d.matches(t);
        if (isMatch) {
          return;
        }
      }
      definitions.add(d);
      if (!urls.contains(d.getUrl())) {
        urls.add(d.getUrl());
      }
    }

    public void addOIDs(Collection<OIDDefinition> collection) {
      for (OIDDefinition t : collection) {
        addOID(t);
      }
    }

    public List<OIDDefinition> getDefinitions() {
      return definitions;
    }

    public void sort() {
      Collections.sort(definitions, new OIDDefinitionComparer());
      Collections.sort(urls);
    }
    public String describe() {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (OIDDefinition d : definitions) {
        b.append(d.summary());
      }
      return b.toString();
    }

    public String chooseBestUrl() {
      for (OIDDefinition d : definitions) {
        if (d.getPackageSrc() == null) {
          return d.getUrl();
        }
      }
      for (OIDDefinition d : definitions) {
        if (d.getUrl().startsWith("http://hl7.org/fhir/")) {
          return d.getUrl();
        }
      }
      for (OIDDefinition d : definitions) {
        if (!d.getUrl().contains("vsac")) {
          return d.getUrl();
        }
      }
      return null;
    }

    public int urlCount() {
      return urls.size();
    }

    public String getUrl() {
      return urls.iterator().next();
    }
  }

  /**
   * @param oid the OID (without urn:oid:)
   * @param resourceType the type of resource that's wanted (e.g. CodeSystem), or null for any
   * @return the resources that the context knows to have that OID
   */
  public OIDSummary urlsForOid(String oid, String resourceType);

  /**
   * @param oid the OID, with or without urn:oid: in front
   * @return the url of the code system with this OID, if the context knows of one: the only one, or if there's more
   *   than one, the best of them (see OIDSummary.chooseBestUrl()). If the context doesn't know the OID, or has no
   *   OID services (it isn't one of the contexts in this library), the url of the code system that the OID is
   *   known to be for anyway (OIDUtilities.getUriForOid()), and null if there is none.
   *
   *   This is the OID of the code system itself. The OID of a v2 table (2.16.840.1.113883.12.N) is not the OID
   *   of its code system (2.16.840.1.113883.18.N), and is not resolved to it
   */
  public static String codeSystemForOid(IWorkerContext context, String oid) {
    if (oid == null) {
      return null;
    }
    if (oid.startsWith("urn:oid:")) {
      oid = oid.substring(8);
    }
    IOIDServices svc = context == null ? null : context.oidServices();
    if (svc != null) {
      OIDSummary summary = svc.urlsForOid(oid, "CodeSystem");
      if (summary.urlCount() == 1) {
        return summary.getUrl();
      } else if (summary.urlCount() > 1) {
        return summary.chooseBestUrl();
      }
    }
    return OIDUtilities.getUriForOid(oid);
  }

}
