package org.hl7.fhir.standalone.context;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.utilities.NaturalOrderComparator;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.util.*;

/**
 * This manages a cached list of resources, and provides high speed access by URL / URL+version, and assumes that patch version doesn't matter for access
 * note, though, that not all resources have semver versions
 *
 * Not thread safe, and not meant to be: resources are loaded from their proxies lazily, on first use,
 * and nothing guards that against other threads. See "Thread Safety" in the README. Don't add
 * synchronization to new code here.
 *
 * @author graha
 *
 */


public class CanonicalResourceManager<T extends CanonicalResource> {

  private static final String[] INVALID_TERMINOLOGY_URLS = {
    "http://snomed.info/sct",
    "http://dicom.nema.org/resources/ontology/DCM",
    "http://nucc.org/provider-taxonomy"
  };
  private int loadCount = 0;

  public static class CanonicalListSorter implements Comparator<CanonicalResource> {

    @Override
    public int compare(CanonicalResource arg0, CanonicalResource arg1) {
      String u0 = arg0.getUrl();
      String u1 = arg1.getUrl();
      return u0.compareTo(u1);
    }
  }

  public class CachedCanonicalResource<T1 extends CanonicalResource> {
    @Setter
    @Getter
    int loadingOrder = 0;
    private T1 resource;
    private CanonicalResourceProxy proxy;
    @Getter
    private PackageInformation packageInfo;

    public CachedCanonicalResource(T1 resource, PackageInformation packageInfo) {
      super();
      if (resource == null) {
        throw new NullPointerException("Canonical resource cannot be null");
      }
      this.resource = resource;
      this.packageInfo = packageInfo;
    }

    public CachedCanonicalResource(CanonicalResourceProxy proxy, PackageInformation packageInfo) {
      super();
      if (proxy == null) {
        throw new NullPointerException("Canonical resource proxy cannot be null");
      }
      this.proxy = proxy;
      this.packageInfo = packageInfo;
    }

    public T1 getResource() {
      synchronized (this) {
        if (resource == null) {
          T1 res = (T1) proxy.getResource();
          if (res == null) {
            throw new Error("Proxy loading a resource from " + packageInfo + " failed and returned null");
          }
          resource = res;
          resource.setSourcePackage(packageInfo);
          proxy = null;
        }
      }
      return resource;
    }

    public String getUrl() {
      return resource != null ? resource.getUrl() : proxy.getUrl();
    }
    public String getId() {
      return resource != null ? resource.getId() : proxy.getId();
    }
    public String getVersion() {
      return resource != null ? resource.getVersion() : proxy.getVersion();
    }
    public boolean hasVersion() {
      return resource != null ? resource.hasVersion() : proxy.getVersion() != null;
    }
    public String getContent() {
      if (this.resource instanceof CodeSystem) {
        CodeSystemContentMode cnt = ((CodeSystem) resource).getContent();
        return cnt == null ? null : cnt.toCode();
      } else if (proxy != null) {
        return proxy.getContent();
      } else {
        return null;
      }
    }

    @Override
    public String toString() {
      return resource != null ? resource.fhirType()+"/"+resource.getId()+"["+resource.getUrl()+"|"+resource.getVersion()+"]" : proxy.toString();
    }

    public String supplements() {
      if (resource == null) {
        return proxy.getSupplements();
      } else {
        return resource instanceof CodeSystem ? ((CodeSystem) resource).getSupplements() : null;
      }
    }

    public Object getDerivation() {
      if (resource == null) {
        return proxy.getDerivation();
      } else {
        return resource instanceof StructureDefinition ? ((StructureDefinition) resource).getDerivationElement().primitiveValue() : null;
      }
    }

    public void unload() {
      synchronized (this) {
        if (proxy != null) {
          resource = null;
        }
      }
    }
  }

  public class MetadataResourceVersionComparator<T1 extends CachedCanonicalResource<T>> implements Comparator<T1> {
    @Override
    public int compare(T1 arg1, T1 arg2) {
      return compareResources(arg1, arg2);
    }

  }

  private boolean minimalMemory;
  private boolean enforceUniqueId;
  private Set<CachedCanonicalResource<T>> allResources = new HashSet<>();
  private Map<String, List<CachedCanonicalResource<T>>> listForId;
  private Map<String, List<CachedCanonicalResource<T>>> listForUrl;
  private Map<String, CachedCanonicalResource<T>> masterDefinitions;
  private Map<String, CachedCanonicalResource<T>> indexedResources;
  private Map<String, List<CachedCanonicalResource<T>>> supplements; // general index based on CodeSystem.supplements
  // whether any supplement with the url of the code system it supplements has been added: nearly always false, and
  // then there is nothing to look for (see getSupplementWithCodeSystemUrl)
  private boolean hasSupplementsWithCodeSystemUrl;
  private String version; // for debugging purposes

  // Core package resources that an hl7.terminology package also provides (see see()). hl7.terminology's
  // copy is what a reference with no version gets, so these are not in any of the indexes above - but a
  // reference that names one of their versions (url|5.0.0) can't mean anything else, so they are kept
  // here, by url|version, and by url|major.minor, where hl7.terminology doesn't have that version itself
  private Map<String, CachedCanonicalResource<T>> pinnedOnly = new HashMap<>();


  public CanonicalResourceManager(boolean enforceUniqueId, boolean minimalMemory) {
    super();
    this.enforceUniqueId = enforceUniqueId;
    this.minimalMemory = minimalMemory;
    allResources = new HashSet<>();
    listForId = new HashMap<>();
    masterDefinitions = new HashMap<>();
    listForUrl = new HashMap<>();
    indexedResources = new HashMap<>();
    supplements = new HashMap<>(); // general index based on CodeSystem.supplements
  }


  public String getVersion() {
    return version;
  }


  public void setVersion(String version) {
    this.version = version;
  }


  public void copy(CanonicalResourceManager<T> source) {
    allResources.clear();
    indexedResources.clear();
    listForUrl.clear();
    listForId.clear();
    masterDefinitions.clear();
    supplements.clear();
    allResources.addAll(source.allResources);
    indexedResources.putAll(source.indexedResources);
    for (Map.Entry<String, List<CachedCanonicalResource<T>>> entry : source.listForUrl.entrySet()) {
      listForUrl.put(entry.getKey(), new ArrayList<>(entry.getValue()));
    }
    for (Map.Entry<String, List<CachedCanonicalResource<T>>> entry : source.listForId.entrySet()) {
      listForId.put(entry.getKey(), new ArrayList<>(entry.getValue()));
    }
    // the master definitions decide which version of an unversioned canonical is used when the referencing
    // resource has no package (see getByPackage), without them the copy falls back to the latest version
    masterDefinitions.putAll(source.masterDefinitions);
    for (Map.Entry<String, List<CachedCanonicalResource<T>>> entry : source.supplements.entrySet()) {
      supplements.put(entry.getKey(), new ArrayList<>(entry.getValue()));
    }
    pinnedOnly.clear();
    pinnedOnly.putAll(source.pinnedOnly);
    hasSupplementsWithCodeSystemUrl = source.hasSupplementsWithCodeSystemUrl;
  }

  public boolean register(CanonicalResourceProxy canonicalResourceProxy, PackageInformation packageInfo) {
    if (!canonicalResourceProxy.hasId()) {
      throw new FHIRException("An id is required for a deferred load resource");
    }
    CachedCanonicalResource<T> cachedCanonicalResource = new CachedCanonicalResource<T>(canonicalResourceProxy, packageInfo);
    return see(cachedCanonicalResource);
  }

  public void see(T r, PackageInformation packgeInfo) {
    if (r != null) {
      if (r instanceof CodeSystem) {
        noteSupplementWithCodeSystemUrl(r.getUrl(), ((CodeSystem) r).getSupplements());
      }
      if (!r.hasId()) {
        if (r.isFrozen()) {
          throw new IllegalStateException("Cannot register a frozen resource that does not have an ID");
        } else {
          r.setId(UUID.randomUUID().toString());
        }
      }
      if (packgeInfo != null) {
        CachedCanonicalResource<T> cr = indexedResources.get(packgeInfo.getVID()+":"+ r.getUrl() + "|" + r.getVersion());
        if (cr != null && cr.getPackageInfo() != null && cr.getPackageInfo().getVID().equals(packgeInfo.getVID())) {
          cr.resource = r;
        } else {
          cr = new CachedCanonicalResource<T>(r, packgeInfo);
          see(cr);
        }
      } else {
        CachedCanonicalResource<T> cr = indexedResources.get(r.getUrl() + "|" + r.getVersion());
        if (cr != null && cr.getPackageInfo() == null) {
          cr.resource = r;
        } else {
          cr = new CachedCanonicalResource<T>(r, packgeInfo);
          see(cr);
        }
      }
    }
  }

  public boolean see(CachedCanonicalResource<T> cr) {
    // -- 1. exit conditions -----------------------------------------------------------------------------

    // ignore erroneous code systems found in THO
    if (cr.getPackageInfo() != null
      && cr.getPackageInfo().getId() != null
      && cr.getPackageInfo().getId().startsWith("hl7.terminology")
      && Arrays.stream(INVALID_TERMINOLOGY_URLS).anyMatch((it)->it.equals(cr.getUrl()))) {
      return false;
    }
    if (indexedResources.get(cr.getUrl()) != null && (cr.getPackageInfo() != null && cr.getPackageInfo().isExamplesPackage())) {
      return false;
    }

    // -- 2. preparation -----------------------------------------------------------------------------
    if (cr.resource != null && cr.getPackageInfo() != null) {
      if (cr.resource.isFrozen()) {
        throw new IllegalStateException("Cannot register a frozen resource as part of a package ("+cr.getPackageInfo().getVID()+"), because its source package can't be set: "+cr.getUrl());
      }
      cr.resource.setSourcePackage(cr.getPackageInfo());
    }

    // a core package resource whose url hl7.terminology already provides is only for a reference that
    // names its version (see the special case logic for UTG below, for the other load order)
    if (isBasePackage(cr.getPackageInfo()) && cr.getUrl() != null && thoProvides(cr.getUrl())) {
      keepForPinnedReference(cr, null);
      return false;
    }

    // -- 3. deleting existing content ---------------------------------------------------------------
    if (enforceUniqueId && indexedResources.containsKey(cr.getId())) {
      drop(cr.getId());
    }

    // special case logic for UTG support prior to version 5
    // listForUrl holds exactly the same resources as allResources, indexed by url, and drop() keeps the two
    // in step - so look the url up instead of scanning. Scanning made each hl7.terminology package cost
    // O(resources already loaded), which is why the THO loads got slower the later they came: the vsac
    // packages ahead of them add ~70k ValueSets that can never match this url
    if (isTHOPackage(cr.getPackageInfo()) && cr.getUrl() != null) {
      List<CachedCanonicalResource<T>> sameUrl = listForUrl.get(cr.getUrl());
      if (sameUrl != null) {
        List<CachedCanonicalResource<T>> toDrop = new ArrayList<>();
        for (CachedCanonicalResource<T> n : sameUrl) {
          if (isBasePackage(n.getPackageInfo())) {
            toDrop.add(n);
          }
        }
        for (CachedCanonicalResource<T> n : toDrop) {
          drop(n);
          keepForPinnedReference(n, cr);
        }
      }
      // a version that hl7.terminology provides is hl7.terminology's
      unpin(cr);
    }
//    CachedCanonicalResource<T> existing = cr.hasVersion() ? map.get(cr.getUrl()+"|"+cr.getVersion()) : map.get(cr.getUrl()+"|#0");
//    if (existing != null) {
//      drop(existing); // was list.remove(existing)
//    }

    // -- 4. ok we add it to the list ---------------------------------------------------------------
    if (!enforceUniqueId) {
      if (!listForId.containsKey(cr.getId())) {
        listForId.put(cr.getId(), new ArrayList<>());
      }
      List<CachedCanonicalResource<T>> set = listForId.get(cr.getId());
      set.add(cr);
    }
    allResources.add(cr);
    if (cr.getPackageInfo() != null && cr.getPackageInfo().isMaster() && cr.getUrl() != null) {
      String type = cr.proxy != null ? cr.proxy.getType() : cr.getResource().fhirType();
      String deriv = cr.proxy != null ? cr.proxy.getDerivation() : cr.getResource() instanceof StructureDefinition ? ((StructureDefinition) cr.getResource()).getDerivationElement().primitiveValue() : null;
      if ((Utilities.existsInList(type, "CodeSystem", "ValueSet") ||
            "StructureDefinition".equals(type) && "specialization".equals(deriv)) && !cr.getUrl().startsWith("http://terminology.hl7.org")) {
        masterDefinitions.put(cr.getUrl(), cr);
      }
    }
    addToSupplements(cr);
    addToMap(cr.getId(), cr); // we do this so we can drop by id - if not enforcing id, it's just the most recent resource with this id

    // a resource with no url cannot be found by url, so none of the url indexes below mean anything for it.
    // It used to go into listForUrl under the null key, which put every url-less resource into one shared
    // list that was re-sorted and then scanned by indexOf() on each insertion - quadratic in the number of
    // url-less resources loaded. That is why an hl7.terminology.r4 package cost ~20x its r5 twin: R4
    // NamingSystem has no url element (it arrived in R5), and each THO r4 package carries ~617 of them
    if (cr.getUrl() == null) {
      cr.setLoadingOrder(++loadCount);
      return true;
    }

    if (!listForUrl.containsKey(cr.getUrl())) {
      listForUrl.put(cr.getUrl(), new ArrayList<>());
    }
    List<CachedCanonicalResource<T>> set = listForUrl.get(cr.getUrl());
    set.add(cr);
    if (set.size() > 1) {
      Collections.sort(set, new MetadataResourceVersionComparator<CachedCanonicalResource<T>>());
    }

    // -- 4. add to the map all the ways ---------------------------------------------------------------
    String pv = cr.getPackageInfo() != null ? cr.getPackageInfo().getVID() : null;
    addToMap(cr.hasVersion() ? cr.getUrl()+"|"+cr.getVersion() : cr.getUrl()+"|#0", cr);
    if (pv != null) {
      if (cr.hasVersion()) {
        addToMap(pv + ":" + cr.getUrl() + "|" + cr.getVersion(), cr);
      }
      addToMap(pv+":"+cr.getUrl(), cr);
    }
    int ndx = set.indexOf(cr);
    if (ndx == set.size()-1) {
      addToMap(cr.getUrl(), cr);
      if (pv != null) {
        addToMap(pv+":"+cr.getUrl(), cr);
      }
    }
    String mmp = VersionUtilities.getMajMinPatch(cr.getVersion());
    if (mmp != null && !mmp.equals(cr.getVersion())) {
      if (pv != null) {
        addToMap(pv+":"+cr.getUrl()+"|"+mmp, cr);
      }
      if (set.size() - 1 == ndx) {
        addToMap(cr.getUrl()+"|"+mmp, cr);
      } else {
        for (int i = set.size() - 1; i > ndx; i--) {
          if (mmp.equals(VersionUtilities.getMajMinPatch(set.get(i).getVersion()))) {
            return true;
          }
          addToMap(cr.getUrl()+"|"+mmp, cr);
        }
      }
    }

    String mm = VersionUtilities.getMajMin(cr.getVersion());
    if (mm != null) {
      if (pv != null) {
        addToMap(pv+":"+cr.getUrl()+"|"+mm, cr);
      }
      if (set.size() - 1 == ndx) {
        addToMap(cr.getUrl()+"|"+mm, cr);
      } else {
        for (int i = set.size() - 1; i > ndx; i--) {
          if (mm.equals(VersionUtilities.getMajMin(set.get(i).getVersion()))) {
            return true;
          }
          addToMap(cr.getUrl()+"|"+mm, cr);
        }
      }
    }
    cr.setLoadingOrder(++loadCount);
    return true;
  }

  private int compareResources (CachedCanonicalResource<T> c1, CachedCanonicalResource<T> c2) {
    // the order of comparison is
    // by resource version
    // by content type (ignore content=not-present code systems)
    // by package version (e.g for THO)
    // by whether we've seen it or not
    int res = compareByResourceVersion(c1.getVersion(), c2.getVersion());
    if (res == 0) {
      res = compareByResourceContent(c1.getContent(), c2.getContent());
    }
    if (res == 0) {
      res = compareByPackageVersion(c1.getPackageInfo(), c2.getPackageInfo());
    }
    if (res == 0) {
      res = compareByLoadCount(c1.getLoadingOrder(), c2.getLoadingOrder());
    }
    return res;
  }

  private int compareByLoadCount(int o1, int o2) {
    if (o1 == 0 && o2 == 0) {
      return 0;
    } else if (o1 == 0) {
      return 1;
    } else if (o2 == 0) {
      return -1;
    } else {
      return Integer.compare(o1, o2);
    }
  }

  private int compareByResourceVersion(String v1, String v2) {
    if (v1 == null && v2 == null) {
      return 0;
    } else if (v1 == null) {
      return -1; // this order is deliberate
    } else if (v2 == null) {
      return 1;
    } else if (VersionUtilities.isSemVer(v1, true) && VersionUtilities.isSemVer(v2, true)) {
      return VersionUtilities.compareVersions(v1, v2);
    } else if (Utilities.isInteger(v1) && Utilities.isInteger(v2)) {
      return Integer.compare(Integer.parseInt(v1), Integer.parseInt(v2));
    } else {
      return new NaturalOrderComparator<String>().compare(v1, v2);
    }
  }

  private int compareByLoadCount(String v1, String v2) {
    if (v1 == null && v2 == null) {
      return 0;
    } else if (v1 == null) {
      return 1;
    } else if (v2 == null) {
      return -1;
    } else if (VersionUtilities.isSemVer(v1, true) && VersionUtilities.isSemVer(v2, true)) {
      return VersionUtilities.compareVersions(v1, v2);
    } else if (Utilities.isInteger(v1) && Utilities.isInteger(v2)) {
      return Integer.compare(Integer.parseInt(v1), Integer.parseInt(v2));
    } else {
      return new NaturalOrderComparator<String>().compare(v1, v2);
    }
  }

  private int compareByPackageVersion(PackageInformation p1, PackageInformation p2) {
    if (p1 == null && p2 == null) {
      return 0;
    } else if (p1 == null) {
      return 1; // this order is deliberate.
    } else if (p2 == null) {
      return -1;
    } else if (p1.getId().equals(p2.getId())) {
      int res = compareByResourceVersion(p1.getVersion(), p2.getVersion());
      if (res == 0) {
        res = compareByDate(p1.getDate(), p2.getDate());
      }
      return res;
    } else {
      // comes from a mismatch package - presumable some repackaging has gone on - the most recent by date wins
      return compareByDate(p1.getDate(), p2.getDate());
    }
  }

  private int compareByDate(Date d1, Date d2) {
    if (d1 == null && d2 == null) {
      return 0;
    } else if (d1 == null) {
      return 1;
    } else if (d2 == null) {
      return -1;
    } else {
      return d1.compareTo(d2);
    }
  }

  private int compareByResourceContent(String c1, String c2) {
    if (c1 == null && c2 == null) {
      return 0;
    } else if (c1 == null) {
      return -1;
    } else if (c2 == null) {
      return 1;
    } else if (c1.equals(c2)) {
      return 0;
    } else {
      int i1 = orderOfContent(c1);
      int i2 = orderOfContent(c2);
      return Integer.compare(i1, i2);
    }
  }

  private int orderOfContent(String c) {
    switch (c) {
      case "not-present": return 1;
      case "example": return 2;
      case "fragment": return 3;
      case "complete": return 5;
      case "supplement": return 4;
    }
    return 0;
  }

  private void addToMap(String key, CachedCanonicalResource<T> cr) {
    boolean newIsOlder = false;
    CachedCanonicalResource<T> existing = indexedResources.get(key);
    if (existing != null) {
      // at every level of adding something to the map, the most recent (by versioning) wins.
      int comp = compareResources(existing, cr);
      newIsOlder = comp == 1;
    }
    if (!newIsOlder) {
      indexedResources.put(key, cr);
    }
  }

  private void addToSupplements(CachedCanonicalResource<T> cr) {
    String surl = cr.supplements();
    if (surl != null) {
      noteSupplementWithCodeSystemUrl(cr.getUrl(), surl);
      List<CachedCanonicalResource<T>> list = supplements.get(surl);
      if (list == null) {
        list = new ArrayList<>();
        supplements.put(surl, list);
      }
      list.add(cr);
    }
  }


  public void drop(CachedCanonicalResource<T> cr) {
    while (indexedResources.values().remove(cr));
    List<CachedCanonicalResource<T>> byId = listForId.get(cr.getId());
    if (byId != null) {
      byId.remove(cr);
      if (byId.isEmpty()) {
        listForId.remove(cr.getId());
      } else if (!indexedResources.containsKey(cr.getId())) {
        indexedResources.put(cr.getId(), byId.get(byId.size() - 1));
      }
    }
    String surl = cr.supplements();
    if (surl != null) {
      supplements.get(surl).remove(cr);
    }
    allResources.remove(cr);
    List<CachedCanonicalResource<T>> set = listForUrl.get(cr.getUrl());
    if (set != null) { // it really should be
      boolean last = set.indexOf(cr) == set.size()-1;
      set.remove(cr);
      if (set.isEmpty()) {
        listForUrl.remove(cr.getUrl());
      } else {
        CachedCanonicalResource<T> crl = set.get(set.size()-1);
        if (last) {
          indexedResources.put(crl.getUrl(), crl);
        }
        String mm = VersionUtilities.getMajMin(cr.getVersion());
        if (mm != null) {
          for (int i = set.size()-1; i >= 0; i--) {
            if (mm.equals(VersionUtilities.getMajMin(set.get(i).getVersion()))) {
              indexedResources.put(cr.getUrl()+"|"+mm, set.get(i));
              break;
            }
          }
        }
      }
    }
  }

  public void drop(String id) {
    pinnedOnly.values().removeIf(cr -> id.equals(cr.getId()));
    if (enforceUniqueId) {
      CachedCanonicalResource<T> cr = indexedResources.get(id);
      if (cr != null) {
        drop(cr);
        if (masterDefinitions.containsKey(cr.getUrl())) {
          masterDefinitions.remove(cr.getUrl());
        }
      }
    } else {
      List<CachedCanonicalResource<T>> set = listForId.get(id);
      if (set != null) { // it really should be
        for (CachedCanonicalResource<T> i : new ArrayList<>(set)) {
          drop(i);
          if (masterDefinitions.containsKey(i.getUrl())) {
            masterDefinitions.remove(i.getUrl());
          }
        }
      }
    }
  }

  private static boolean isTHOPackage(PackageInformation packageInfo) {
    return packageInfo != null && packageInfo.isTHO();
  }

  private boolean thoProvides(String url) {
    List<CachedCanonicalResource<T>> list = listForUrl.get(url);
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        if (isTHOPackage(t.getPackageInfo())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Keep a core package resource that hl7.terminology also provides, for a reference that names its
   * version: by url|version, unless hl7.terminology has that version, and by url|major.minor, unless
   * hl7.terminology has a version with that major.minor (the latest patch is kept)
   *
   * @param core the core package resource
   * @param tho the hl7.terminology resource being added, if it isn't in listForUrl yet
   */
  private void keepForPinnedReference(CachedCanonicalResource<T> core, CachedCanonicalResource<T> tho) {
    String url = core.getUrl();
    String v = core.getVersion();
    if (url == null || v == null) {
      return;
    }
    Set<String> thoVersions = new HashSet<>();
    List<CachedCanonicalResource<T>> list = listForUrl.get(url);
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        if (isTHOPackage(t.getPackageInfo()) && t.getVersion() != null) {
          thoVersions.add(t.getVersion());
        }
      }
    }
    if (tho != null && tho.getVersion() != null) {
      thoVersions.add(tho.getVersion());
    }
    if (!thoVersions.contains(v)) {
      pinnedOnly.put(url + "|" + v, core);
    }
    String mm = VersionUtilities.getMajMin(v);
    if (mm != null && !mm.equals(v)) {
      boolean thoHasMM = false;
      for (String tv : thoVersions) {
        if (mm.equals(VersionUtilities.getMajMin(tv))) {
          thoHasMM = true;
        }
      }
      CachedCanonicalResource<T> existing = pinnedOnly.get(url + "|" + mm);
      if (!thoHasMM && (existing == null || compareByResourceVersion(existing.getVersion(), v) < 0)) {
        pinnedOnly.put(url + "|" + mm, core);
      }
    }
  }

  /**
   * hl7.terminology now provides this version (and major.minor) of the url, so it's no longer kept
   * for a core package resource
   */
  private void unpin(CachedCanonicalResource<T> tho) {
    if (pinnedOnly.isEmpty() || tho.getUrl() == null || tho.getVersion() == null) {
      return;
    }
    pinnedOnly.remove(tho.getUrl() + "|" + tho.getVersion());
    String mm = VersionUtilities.getMajMin(tho.getVersion());
    if (mm != null) {
      pinnedOnly.remove(tho.getUrl() + "|" + mm);
    }
  }

  private CachedCanonicalResource<T> getPinned(String system, String version) {
    return pinnedOnly.isEmpty() || version == null ? null : pinnedOnly.get(system + "|" + version);
  }

  private CachedCanonicalResource<T> getPinnedMajMin(String system, String version) {
    if (pinnedOnly.isEmpty() || version == null) {
      return null;
    }
    String mm = VersionUtilities.getMajMin(version);
    return mm == null ? null : pinnedOnly.get(system + "|" + mm);
  }

  private boolean isBasePackage(PackageInformation packageInfo) {
    return packageInfo == null ? false : VersionUtilities.isCorePackage(packageInfo.getId());
  }

  private void updateList(String url, String version) {
    List<CachedCanonicalResource<T>> rl = new ArrayList<>();
    for (CachedCanonicalResource<T> t : allResources) {
      if (url.equals(t.getUrl())) {
        rl.add(t);
      }
    }
    if (rl.size() > 0) {
      // sort by version as much as we are able
      // the current is the latest
      indexedResources.put(url, rl.get(rl.size()-1));
      // now, also, the latest for major/minor
      if (version != null) {
        CachedCanonicalResource<T> latest = null;
        for (CachedCanonicalResource<T> t : rl) {
          if (VersionUtilities.versionMatches(t.getVersion(), version)) {
            latest = t;
          }
        }
        if (latest != null) { // might be null if it's not using semver
          String lv = VersionUtilities.getMajMin(latest.getVersion());
          if (lv != null && !lv.equals(version))
            indexedResources.put(url+"|"+lv, rl.get(rl.size()-1));
        }
      }
    }
  }


  public boolean has(String url) {
    return indexedResources.containsKey(url);
  }

  public boolean has(String system, String version) {
    // shares resolve() with get() so the two can't disagree about which versions resolve (e.g. the
    // major.minor fallback, which only applies to unlabelled semver versions), but doesn't load the resource
    return resolve(system, version) != null;
  }

  public T get(String url) {
    CachedCanonicalResource<T> cr = masterDefinitions.get(url);
    if (cr != null) {
      return cr.getResource();
    }
    return indexedResources.containsKey(url) ? indexedResources.get(url).getResource() : null;
  }

  public T get(String system, String version) {
    CachedCanonicalResource<T> cr = resolve(system, version);
    return cr == null ? null : cr.getResource();
  }

  private CachedCanonicalResource<T> resolve(String system, String version) {

    if (version == null) {
      CachedCanonicalResource<T> cr = masterDefinitions.get(system);
      return cr != null ? cr : indexedResources.get(system);
    } else {
      if (indexedResources.containsKey(system+"|"+version))
        return indexedResources.get(system+"|"+version);
      CachedCanonicalResource<T> pinned = getPinned(system, version);
      if (pinned != null)
        return pinned;
      if (VersionUtilities.isSemVer(version, true) && !Utilities.containsInList(version, "+", "-")) {
        String mm = VersionUtilities.getMajMin(version);
        if (mm != null && indexedResources.containsKey(system + "|" + mm))
          return indexedResources.get(system + "|" + mm);
        pinned = getPinnedMajMin(system, version);
        if (pinned != null)
          return pinned;
      }
      if (VersionUtilities.isSemVerWithWildcards(version)) {
        List<CachedCanonicalResource<T>> matches = new ArrayList<>();
        for (CachedCanonicalResource<T> t : allResources) {
          if (system.equals(t.getUrl()) && t.getVersion() != null && VersionUtilities.versionMatches(version, t.getVersion())) {
            matches.add(t);
          }
        }
        if (matches.isEmpty()) {
          return null;
        } else {
          if (matches.size() > 1) {
            Collections.sort(matches, new MetadataResourceVersionComparator<CachedCanonicalResource<T>>());
          }
          return matches.get(matches.size() - 1);
        }
      }
      return null;
    }
  }

  public List<T> getForUrl(String url) {
    List<T> res = new ArrayList<>();
    List<CachedCanonicalResource<T>> list = listForUrl.get(url);
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        res.add(t.getResource());
      }
    }
    return res;
  }

  /**
   * This is asking for a packaged version aware resolution
   *
   * if we can resolve the reference in the package dependencies, we will. if we can't
   * then we fall back to the non-package approach
   *
   *  The context has to prepare the pvlist based on the original package
   * @param url
   * @param srcInfo
   * @return
   */
  public T getByPackage(String url, List<String> pvlist) {
    for (String pv : pvlist) {
      if (indexedResources.containsKey(pv+":"+url)) {
        return indexedResources.get(pv+":"+url).getResource();
      }
    }
    CachedCanonicalResource<T> cr = masterDefinitions.get(url);
    if (cr != null) {
      return cr.getResource();
    }
    return indexedResources.containsKey(url) ? indexedResources.get(url).getResource() : null;
  }

  public T getByPackage(String system, String version, List<String> pvlist) {

    if (version == null) {
      return getByPackage(system, pvlist);
    } else {
      for (String pv : pvlist) {
        if (indexedResources.containsKey(pv+":"+system+"|"+version))
          return indexedResources.get(pv+":"+system+"|"+version).getResource();
      }
      String mm = VersionUtilities.getMajMin(version);
      if (mm != null && indexedResources.containsKey(system+"|"+mm))
        for (String pv : pvlist) {
          if (indexedResources.containsKey(pv+":"+system+"|"+mm))
            return indexedResources.get(pv+":"+system+"|"+mm).getResource();
        }

      if (indexedResources.containsKey(system+"|"+version))
        return indexedResources.get(system+"|"+version).getResource();
      CachedCanonicalResource<T> pinned = getPinned(system, version);
      if (pinned != null)
        return pinned.getResource();
      if (mm != null && indexedResources.containsKey(system+"|"+mm))
        return indexedResources.get(system+"|"+mm).getResource();
      pinned = getPinnedMajMin(system, version);
      if (pinned != null)
        return pinned.getResource();
      else {
        List<CachedCanonicalResource<T>> list = listForUrl.get(system);
        if (list != null) {
          List<CachedCanonicalResource<T>> matches = new ArrayList<>();
          for (CachedCanonicalResource<T> t : list) {
            if (VersionUtilities.isSemVerWithWildcards(version) && VersionUtilities.isSemVer(t.getVersion(), true) && VersionUtilities.versionMatches(version, t.getVersion())) {
              matches.add(t);
            }
          }
          if (!matches.isEmpty()) {
            if (matches.size() > 1) {
              Collections.sort(matches, new MetadataResourceVersionComparator<CachedCanonicalResource<T>>());
            }
            return matches.get(matches.size() - 1).getResource();
          }
        }
        return null;
      }

    }
  }



  /**
   * exists() and existsByPackage() mirror the resolution order of get() and getByPackage() exactly, but
   * answer whether a resource is registered without resolving it. get() ends in
   * CachedCanonicalResource.getResource(), which for a lazily loaded resource reads, parses and
   * version-converts the file - far more work than an existence check needs, and the reason that loading a
   * package whose urls were already registered cost so much. Any change to the order in get() or
   * getByPackage() has to be mirrored here.
   */
  public boolean exists(String url) {
    return masterDefinitions.containsKey(url) || indexedResources.containsKey(url);
  }

  public boolean exists(String system, String version) {
    if (version == null) {
      return exists(system);
    } else {
      if (indexedResources.containsKey(system+"|"+version) || getPinned(system, version) != null) {
        return true;
      }
      if (VersionUtilities.isSemVer(version, true) && !Utilities.containsInList(version, "+", "-")) {
        String mm = VersionUtilities.getMajMin(version);
        if (mm != null && indexedResources.containsKey(system + "|" + mm)) {
          return true;
        }
        if (getPinnedMajMin(system, version) != null) {
          return true;
        }
      }
      if (VersionUtilities.isSemVerWithWildcards(version)) {
        for (CachedCanonicalResource<T> t : allResources) {
          if (system.equals(t.getUrl()) && t.getVersion() != null && VersionUtilities.versionMatches(version, t.getVersion())) {
            return true;
          }
        }
      }
      return false;
    }
  }

  public boolean existsByPackage(String url, List<String> pvlist) {
    for (String pv : pvlist) {
      if (indexedResources.containsKey(pv+":"+url)) {
        return true;
      }
    }
    return masterDefinitions.containsKey(url) || indexedResources.containsKey(url);
  }

  public boolean existsByPackage(String system, String version, List<String> pvlist) {
    if (version == null) {
      return existsByPackage(system, pvlist);
    } else {
      for (String pv : pvlist) {
        if (indexedResources.containsKey(pv+":"+system+"|"+version)) {
          return true;
        }
      }
      String mm = VersionUtilities.getMajMin(version);
      if (mm != null && indexedResources.containsKey(system+"|"+mm)) {
        for (String pv : pvlist) {
          if (indexedResources.containsKey(pv+":"+system+"|"+mm)) {
            return true;
          }
        }
      }
      if (indexedResources.containsKey(system+"|"+version) || getPinned(system, version) != null) {
        return true;
      }
      if (mm != null && indexedResources.containsKey(system+"|"+mm)) {
        return true;
      }
      if (getPinnedMajMin(system, version) != null) {
        return true;
      }
      List<CachedCanonicalResource<T>> list = listForUrl.get(system);
      if (list != null) {
        for (CachedCanonicalResource<T> t : list) {
          if (VersionUtilities.isSemVerWithWildcards(version) && VersionUtilities.isSemVer(t.getVersion(), true) && VersionUtilities.versionMatches(version, t.getVersion())) {
            return true;
          }
        }
      }
      return false;
    }
  }

  public PackageInformation getPackageInfo(String system, String version) {
    if (version == null) {
      return indexedResources.containsKey(system) ? indexedResources.get(system).getPackageInfo() : null;
    } else {
      if (indexedResources.containsKey(system+"|"+version))
        return indexedResources.get(system+"|"+version).getPackageInfo();
      CachedCanonicalResource<T> pinned = getPinned(system, version);
      if (pinned != null)
        return pinned.getPackageInfo();
      String mm = VersionUtilities.getMajMin(version);
      if (mm != null && indexedResources.containsKey(system+"|"+mm))
        return indexedResources.get(system+"|"+mm).getPackageInfo();
      pinned = getPinnedMajMin(system, version);
      if (pinned != null)
        return pinned.getPackageInfo();
      else
        return null;
    }
  }




  public int size() {
    return allResources.size();
  }



  public void listAll(List<T> result) {
    for (CachedCanonicalResource<T>  t : allResources) {
      result.add(t.getResource());
    }
  }

  /**
   * Whether a supplement has the url of the code system it supplements. That's not allowed: with url|version, it claims
   * to be a version of that code system, which it isn't. supplements can have a version, and it makes no difference
   */
  public static boolean isSupplementWithCodeSystemUrl(String url, String supplements) {
    if (url == null || supplements == null) {
      return false;
    }
    int i = supplements.indexOf('|');
    return url.equals(i > -1 ? supplements.substring(0, i) : supplements);
  }

  private void noteSupplementWithCodeSystemUrl(String url, String supplements) {
    if (isSupplementWithCodeSystemUrl(url, supplements)) {
      hasSupplementsWithCodeSystemUrl = true;
    }
  }

  /**
   * whether there might be a supplement with the url of the code system it supplements: if not, there's no need to ask
   * about each code system
   */
  public boolean mayHaveSupplementsWithCodeSystemUrl() {
    return hasSupplementsWithCodeSystemUrl;
  }

  /**
   * @return url|version of a supplement that has the url of the code system it supplements, for the code system with
   *   this url (without a version), or null if there isn't one
   */
  public String getSupplementWithCodeSystemUrl(String url) {
    List<CachedCanonicalResource<T>> list = hasSupplementsWithCodeSystemUrl ? listForUrl.get(url) : null;
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        if (isSupplementWithCodeSystemUrl(url, t.supplements())) {
          return t.hasVersion() ? url + "|" + t.getVersion() : url;
        }
      }
    }
    return null;
  }

  /** every supplement, whatever it supplements */
  public List<T> getAllSupplements() {
    List<T> res = new ArrayList<>();
    for (List<CachedCanonicalResource<T>> list : supplements.values()) {
      for (CachedCanonicalResource<T> t : list) {
        res.add(t.getResource());
      }
    }
    return res;
  }

  public List<T> getSupplements(T cr) {
    if (cr == null) {
      return new ArrayList<T>();
    }
    if (cr.hasSourcePackage()) {
      List<String> pvl = new ArrayList<>();
      pvl.add(cr.getSourcePackage().getVID());
      return getSupplements(cr.getUrl(), cr.getVersion(), pvl);
    } else {
      return getSupplements(cr.getUrl(), cr.getVersion(), null);
    }
  }

  public List<T> getSupplements(String url) {
    return getSupplements(url, null, null);
  }

  public List<T> getSupplements(String url, String version) {
    return getSupplements(url, version, null);
  }

  public List<T> getSupplements(String url, String version, List<String> pvlist) {
    boolean possibleMatches = false;
    List<T> res = new ArrayList<>();
    if (version != null) {
      List<CachedCanonicalResource<T>> list = supplements.get(url+"|"+version);
      if (list != null) {
        for (CachedCanonicalResource<T> t : list) {
          possibleMatches = true;
          if (pvlist == null || pvlist.contains(t.getPackageInfo().getVID())) {
            res.add(t.getResource());
          }
        }
      }
    }
    List<CachedCanonicalResource<T>> list = supplements.get(url);
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        possibleMatches = true;
        if (pvlist == null || t.getPackageInfo() == null || pvlist.contains(t.getPackageInfo().getVID())) {
          res.add(t.getResource());
        }
      }
    }
    if (res.isEmpty() && pvlist != null && possibleMatches) {
      return getSupplements(url, version, null);
    } else {
      return res;
    }
  }

  public void clear() {
    allResources.clear();
    indexedResources.clear();
    pinnedOnly.clear();
    hasSupplementsWithCodeSystemUrl = false;

  }

  public Set<CachedCanonicalResource<T>> getCachedList() {
    return allResources;
  }

  public List<T> getList() {
    List<T> res = new ArrayList<>();
    for (CachedCanonicalResource<T> t : allResources) {
      res.add(t.getResource());
    }
    return res;
  }

  public List<T> getVersionList(String url) {
    List<T> res = new ArrayList<>();
    for (CachedCanonicalResource<T> t : allResources) {
      if (url.equals(t.getUrl())) {
        if (!res.contains(t.getResource())) {
          res.add(t.getResource());
        }

      }
    }
    // the core versions that are only there for a reference that names them are still versions of the url
    for (CachedCanonicalResource<T> t : new HashSet<>(pinnedOnly.values())) {
      if (url.equals(t.getUrl()) && !res.contains(t.getResource())) {
        res.add(t.getResource());
      }
    }
    return res;
  }

  public List<T> getSortedList() {
    List<T> res = getList();
    Collections.sort(res, new CanonicalListSorter());
    return res;
  }

  public Set<String> keys() {
    return indexedResources.keySet();
  }

  public boolean isEnforceUniqueId() {
    return enforceUniqueId;
  }


  public void unload() {
    for (CachedCanonicalResource<T> t : allResources) {
      t.unload();
    }
    for (CachedCanonicalResource<T> t : pinnedOnly.values()) {
      t.unload();
    }

  }


}