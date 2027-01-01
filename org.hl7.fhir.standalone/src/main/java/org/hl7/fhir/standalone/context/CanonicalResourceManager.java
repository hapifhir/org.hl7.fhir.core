package org.hl7.fhir.standalone.context;

import lombok.Getter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.ResourceFreezer;
import org.hl7.fhir.utilities.NaturalOrderComparator;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import java.util.*;

/**
 * This manages a cached list of resources, and provides high speed access by URL / URL+version, and assumes that patch version doesn't matter for access
 * note, though, that not all resources have semver versions
 *
 * <h2>Threads</h2>
 * The manager is thread safe: the indexes are guarded by a read/write lock, and a resource that was registered as a
 * proxy is loaded once, by whichever thread asks for it first, outside that lock - so one thread parsing a file doesn't
 * hold up the others' look ups. That only makes the manager safe. Whether the resources it hands out can be shared
 * between threads depends on whether they are frozen (see Base), and that is what sealing is for:
 * <ul>
 * <li><b>Not sealed</b> (how a manager starts): resources are handed out as they were given, or loaded. They can be
 *   changed, so use from a single thread. This is how the build tools use a manager, as a plain collection.</li>
 * <li><b>Sealed</b> (seal(); there's no going back): every resource the manager hands out is frozen. The ones already
 *   loaded are frozen by seal(), a proxy's resource is frozen when it is loaded, before any thread can see it, and a
 *   resource given to see() is frozen before it is added. So anything that has to be done to a resource - fixing it,
 *   generating its snapshot - has to be done before it gets here.</li>
 * </ul>
 * A proxy's loader may look another resource up in the manager it is loading for, but not in a circle: two loaders
 * that need each other's resource wait for each other for ever.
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

  /**
   * One registered resource: what the indexes need to know about it (which never changes, and never needs the resource
   * itself), and the resource, which for one registered as a proxy is loaded when it is first asked for.
   *
   * Thread safe. The resource is published through a volatile field once it's ready (and frozen, if sealed), and loaded
   * holding this entry's monitor, so it's loaded once
   */
  public class CachedCanonicalResource<T1 extends CanonicalResource> {
    // written holding the manager's write lock, read holding either of its locks
    @Getter
    private int loadingOrder = 0;
    @Getter
    private final String type;
    private final String url;
    private final String id;
    private final String version;
    private final boolean hasVersion;
    private final String content;
    private final String supplements;
    private final String derivation;
    private final CanonicalResourceProxy proxy; // null if the resource was given directly
    @Getter
    private final PackageInformation packageInfo;
    private volatile T1 resource;
    private volatile boolean sealed; // once true, the resource is frozen before it is published
    // The model context of the manager that sealed the entry. An entry is shared with the copies of the manager it was
    // made in, and it's the one that seals it that says what a resource with no model context is given
    private volatile IModelContext sealContext;
    // Whether a copy of the manager has been made since the entry was added (see copy()): the entry is then in more
    // than one manager, and none of them changes it. Set holding the read lock of the manager that is copied, and the
    // write lock of the copy; read holding the write lock of either
    private volatile boolean shared;
    private boolean cameWithSnapshot; // holding the monitor. For the structure definition census
    private final AtomicInteger fetchCount = new AtomicInteger();

    private CachedCanonicalResource(T1 resource, PackageInformation packageInfo, boolean sealed) {
      super();
      if (resource == null) {
        throw new NullPointerException("Canonical resource cannot be null");
      }
      this.proxy = null;
      this.packageInfo = packageInfo;
      this.sealed = sealed;
      this.type = resource.fhirType();
      this.url = resource.getUrl();
      this.id = resource.getId();
      this.version = resource.getVersion();
      this.hasVersion = resource.hasVersion();
      if (resource instanceof CodeSystem) {
        CodeSystemContentMode cnt = ((CodeSystem) resource).getContent();
        this.content = cnt == null ? null : cnt.toCode();
        this.supplements = ((CodeSystem) resource).getSupplements();
      } else {
        this.content = null;
        this.supplements = null;
      }
      if (resource instanceof StructureDefinition) {
        StructureDefinition sd = (StructureDefinition) resource;
        this.derivation = sd.hasDerivation() ? sd.getDerivation().toCode() : null;
        this.cameWithSnapshot = sd.hasSnapshot();
      } else {
        this.derivation = null;
      }
      this.resource = resource;
    }

    private CachedCanonicalResource(CanonicalResourceProxy proxy, PackageInformation packageInfo, boolean sealed) {
      super();
      if (proxy == null) {
        throw new NullPointerException("Canonical resource proxy cannot be null");
      }
      this.proxy = proxy;
      this.packageInfo = packageInfo;
      this.sealed = sealed;
      this.type = proxy.getType();
      this.url = proxy.getUrl();
      this.id = proxy.getId();
      this.version = proxy.getVersion();
      this.hasVersion = proxy.getVersion() != null;
      this.content = proxy.getContent();
      this.supplements = proxy.getSupplements();
      this.derivation = proxy.getDerivation();
      if (sealed) {
        proxy.seal(packageInfo, modelContext);
      }
    }

    private IModelContext freezeContext() {
      IModelContext mc = sealContext;
      return mc != null ? mc : modelContext;
    }

    /**
     * The resource, loading it if it was registered as a proxy and hasn't been loaded yet.
     * Frozen, if the manager is sealed.
     *
     * Don't call this holding the manager's lock: loading reads and parses a file
     */
    @SuppressWarnings("unchecked")
    public T1 getResource() {
      T1 res = resource;
      if (res == null) {
        synchronized (this) {
          res = resource;
          if (res == null) {
            res = (T1) proxy.getResource();
            if (res == null) {
              throw new Error("Proxy loading a resource from " + packageInfo + " failed and returned null");
            }
            if (res.getSourcePackage() != packageInfo) {
              res.setSourcePackage(packageInfo);
            }
            cameWithSnapshot = proxy.isLoadedWithSnapshot();
            // sealed is read holding the monitor, and seal() takes the monitor after setting it: so either this
            // freezes the resource, or seal() does once this has published it. Either way, before seal() returns
            if (sealed && !res.isFrozen()) {
              ResourceFreezer.freeze(res, freezeContext());
            }
            resource = res;
          }
        }
      }
      return res;
    }

    /**
     * the resource, as the answer to a look up by url: counted, for the structure definition census
     */
    T1 fetch() {
      fetchCount.incrementAndGet();
      return getResource();
    }

    /**
     * @return the resource if it has been loaded, or null. Doesn't load it
     */
    public T1 getResourceIfLoaded() {
      T1 res = resource;
      if (res != null) {
        return res;
      }
      synchronized (this) {
        if (resource != null) {
          return resource;
        }
        // through getResource(), so that it's adopted (and frozen, if sealed) like any other
        return proxy != null && proxy.isLoaded() ? getResource() : null;
      }
    }

    /**
     * @return whether the resource is in memory. Doesn't load it
     */
    public boolean isLoaded() {
      return getResourceIfLoaded() != null;
    }

    /**
     * @return whether this was registered as a proxy, to be loaded when it's needed
     */
    public boolean isDeferred() {
      return proxy != null;
    }

    /**
     * @return whether this is a StructureDefinition that had a snapshot when it was loaded (or when it was registered,
     *   if it wasn't registered as a proxy). False if it isn't loaded
     */
    public boolean isCameWithSnapshot() {
      synchronized (this) {
        return resource != null ? cameWithSnapshot : proxy != null && proxy.isLoadedWithSnapshot();
      }
    }

    /**
     * @return how often this has been the answer to a look up by url
     */
    public int getFetchCount() {
      return fetchCount.get();
    }

    public String getUrl() {
      return url;
    }
    public String getId() {
      return id;
    }
    public String getVersion() {
      return version;
    }
    public boolean hasVersion() {
      return hasVersion;
    }
    public String getContent() {
      return content;
    }

    @Override
    public String toString() {
      return type+"/"+id+"["+url+"|"+version+"]";
    }

    public String supplements() {
      return supplements;
    }

    public String getDerivation() {
      return derivation;
    }

    /**
     * Gets a resource that was given directly ready to be added: its source package is set, and it's frozen if the
     * manager is sealed. Throws if that can't be done, and then nothing has changed
     */
    private void prepare() {
      synchronized (this) {
        T1 res = resource;
        if (res != null) {
          if (packageInfo != null && res.getSourcePackage() != packageInfo) {
            if (res.isFrozen()) {
              throw new IllegalStateException("Cannot register a frozen resource as part of a package ("+packageInfo.getVID()+"), because its source package can't be set: "+url);
            }
            res.setSourcePackage(packageInfo);
          }
          if (sealed && !res.isFrozen()) {
            ResourceFreezer.freeze(res, freezeContext());
          }
        }
      }
    }

    /**
     * The same resource (by url and version, from the same package) has been given again: it takes the place of the
     * one that was here. What the indexes know doesn't change, so the caller has checked that it's the same
     */
    private void replace(T1 r) {
      synchronized (this) {
        if (packageInfo != null && r.getSourcePackage() != packageInfo && !r.isFrozen()) {
          r.setSourcePackage(packageInfo);
        }
        if (sealed && !r.isFrozen()) {
          ResourceFreezer.freeze(r, freezeContext());
        }
        cameWithSnapshot = r instanceof StructureDefinition && ((StructureDefinition) r).hasSnapshot();
        resource = r;
      }
    }

    /**
     * From now on the resource is frozen before it's published, and if it's loaded, it's frozen now
     */
    private void seal(IModelContext mc) {
      if (mc != null) {
        sealContext = mc;
      }
      sealed = true;
      synchronized (this) {
        // the proxy first, so that its resource is frozen however it is reached (the context has its own way to it)
        if (proxy != null) {
          proxy.seal(packageInfo, freezeContext());
        }
        T1 res = resource;
        if (res != null && !res.isFrozen()) {
          ResourceFreezer.freeze(res, freezeContext());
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

  private final boolean enforceUniqueId;
  // guards everything below. Never held while a resource is loaded (see CachedCanonicalResource.getResource())
  private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
  private volatile boolean sealed;
  private volatile IModelContext modelContext; // what a resource with no model context is given before it's frozen: see seal()
  private volatile ChangeListener<CachedCanonicalResource<T>> changeListener;
  // the entries added and dropped since the write lock was taken, for the listener (see unlockWrite())
  private List<CachedCanonicalResource<T>> pendingAdds = new ArrayList<>();
  private List<CachedCanonicalResource<T>> pendingDrops = new ArrayList<>();
  private Set<CachedCanonicalResource<T>> allResources = new LinkedHashSet<>(); // in the order they were added: what's listed, and what's found first, doesn't change from run to run
  private Map<String, List<CachedCanonicalResource<T>>> listForId;
  private Map<String, List<CachedCanonicalResource<T>>> listForUrl;
  private Map<String, CachedCanonicalResource<T>> masterDefinitions;
  private Map<String, CachedCanonicalResource<T>> indexedResources;
  private Map<String, List<CachedCanonicalResource<T>>> supplements; // general index based on CodeSystem.supplements
  // whether any supplement with the url of the code system it supplements has been added: nearly always false, and
  // then there is nothing to look for (see getSupplementWithCodeSystemUrl)
  private volatile boolean hasSupplementsWithCodeSystemUrl;
  private volatile String version; // for debugging purposes

  // Core package resources that an hl7.terminology package also provides (see see()). hl7.terminology's
  // copy is what a reference with no version gets, so these are not in any of the indexes above - but a
  // reference that names one of their versions (url|5.0.0) can't mean anything else, so they are kept
  // here, by url|version, and by url|major.minor, where hl7.terminology doesn't have that version itself
  private Map<String, CachedCanonicalResource<T>> pinnedOnly = new HashMap<>();


  public CanonicalResourceManager(boolean enforceUniqueId) {
    super();
    this.enforceUniqueId = enforceUniqueId;
    allResources = new LinkedHashSet<>();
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

  /**
   * Hears of every change to what the manager holds, for a caller that keeps an index of its own in step with it
   * (the TypeManager)
   */
  public interface ChangeListener<E> {
    /**
     * Called by the thread that made the change, after the change, and not holding the manager's lock: so it can use
     * the manager, and until it has been called, its own index is a moment behind.
     *
     * Everything that one call on the manager did comes in one call here: a resource that took the place of another
     * comes as one dropped and one added.
     *
     * @param added the entries that have been added, and the entries whose resource has been replaced by another that
     *   is indexed the same way (see see()), in the order they were added
     * @param dropped the entries that have left, however they went: dropped by id or by entry, replaced by a resource
     *   that is indexed differently, displaced by another package's resource (hl7.terminology's, for a core resource),
     *   or cleared out
     */
    void changed(List<E> added, List<E> dropped);
  }

  /**
   * Asks to be told of every change to what the manager holds (see ChangeListener). There is one listener: setting
   * another replaces it. It isn't told of what is already there
   */
  public void setChangeListener(ChangeListener<CachedCanonicalResource<T>> listener) {
    lock.writeLock().lock();
    try {
      this.changeListener = listener;
    } finally {
      unlockWrite();
    }
  }

  /**
   * Releases the write lock, and if that was the last hold on it, tells the listener what changed while it was held
   */
  private void unlockWrite() {
    List<CachedCanonicalResource<T>> added = null;
    List<CachedCanonicalResource<T>> dropped = null;
    if (lock.getWriteHoldCount() == 1 && (!pendingAdds.isEmpty() || !pendingDrops.isEmpty())) {
      added = pendingAdds;
      dropped = pendingDrops;
      pendingAdds = new ArrayList<>();
      pendingDrops = new ArrayList<>();
      // what was added and dropped again in the same step never happened, as far as anyone else can tell
      added.removeIf(cr -> !allResources.contains(cr));
      dropped.removeIf(cr -> allResources.contains(cr));
    }
    lock.writeLock().unlock();
    tellChanged(added, dropped);
  }

  // not holding the lock
  private void tellChanged(List<CachedCanonicalResource<T>> added, List<CachedCanonicalResource<T>> dropped) {
    ChangeListener<CachedCanonicalResource<T>> listener = changeListener;
    if (listener != null && added != null && dropped != null && (!added.isEmpty() || !dropped.isEmpty())) {
      listener.changed(added, dropped);
    }
  }

  private <R> R read(Supplier<R> reader) {
    lock.readLock().lock();
    try {
      return reader.get();
    } finally {
      lock.readLock().unlock();
    }
  }

  private List<T> load(List<CachedCanonicalResource<T>> entries) {
    List<T> res = new ArrayList<>(entries.size());
    for (CachedCanonicalResource<T> t : entries) {
      res.add(t.getResource());
    }
    return res;
  }

  // ---- looking up now, and loading later ---------------------------------------------------------------------------
  // For a caller that holds a lock of its own while it looks things up (the worker context does): what's found is
  // settled when one of these returns, and nothing is loaded until the supplier is asked, which the caller does once
  // it has let go of its lock. The methods that return resources are these, asked at once

  /** as get(system, version): null if there's no such resource */
  Supplier<T> lookup(String system, String version) {
    return deferred(read(() -> resolve(system, version)));
  }

  /** as getByPackage(system, version, pvlist): null if there's no such resource */
  Supplier<T> lookupByPackage(String system, String version, List<String> pvlist) {
    return deferred(read(() -> resolveByPackage(system, version, pvlist)));
  }

  /** as getList(): never null */
  Supplier<List<T>> lookupList() {
    List<CachedCanonicalResource<T>> entries = entries();
    return () -> load(entries);
  }

  /** as getForUrl(url): never null */
  Supplier<List<T>> lookupForUrl(String url) {
    List<CachedCanonicalResource<T>> entries = read(() -> {
      List<CachedCanonicalResource<T>> list = listForUrl.get(url);
      return list == null ? new ArrayList<CachedCanonicalResource<T>>() : new ArrayList<>(list);
    });
    return () -> {
      List<T> res = new ArrayList<>();
      for (CachedCanonicalResource<T> t : entries) {
        res.add(t.fetch());
      }
      return res;
    };
  }

  /** as getVersionList(url): never null */
  Supplier<List<T>> lookupVersionList(String url) {
    List<CachedCanonicalResource<T>> entries = read(() -> {
      List<CachedCanonicalResource<T>> list = new ArrayList<>();
      for (CachedCanonicalResource<T> t : allResources) {
        if (url.equals(t.getUrl())) {
          list.add(t);
        }
      }
      // the core versions that are only there for a reference that names them are still versions of the url
      for (CachedCanonicalResource<T> t : new LinkedHashSet<>(pinnedOnly.values())) {
        if (url.equals(t.getUrl())) {
          list.add(t);
        }
      }
      return list;
    });
    return () -> {
      List<T> res = new ArrayList<>();
      for (CachedCanonicalResource<T> t : entries) {
        T r = t.getResource();
        if (!res.contains(r)) {
          res.add(r);
        }
      }
      return res;
    };
  }

  /** as getAllSupplements(): never null */
  Supplier<List<T>> lookupAllSupplements() {
    List<CachedCanonicalResource<T>> entries = read(() -> {
      List<CachedCanonicalResource<T>> res = new ArrayList<>();
      for (List<CachedCanonicalResource<T>> list : supplements.values()) {
        res.addAll(list);
      }
      return res;
    });
    return () -> load(entries);
  }

  /** as getSupplements(url, version, pvlist): never null */
  Supplier<List<T>> lookupSupplements(String url, String version, List<String> pvlist) {
    List<CachedCanonicalResource<T>> entries = read(() -> findSupplements(url, version, pvlist));
    return () -> load(entries);
  }

  /** as getSupplements(cr): never null */
  Supplier<List<T>> lookupSupplements(T cr) {
    if (cr == null) {
      return ArrayList::new;
    }
    return lookupSupplements(cr.getUrl(), cr.getVersion(), cr.hasSourcePackage() ? Collections.singletonList(cr.getSourcePackage().getVID()) : null);
  }

  private Supplier<T> deferred(CachedCanonicalResource<T> cr) {
    return cr == null ? null : cr::fetch;
  }

  private T fetch(CachedCanonicalResource<T> cr) {
    return cr == null ? null : cr.fetch();
  }

  /**
   * Seals the manager: from now on every resource it hands out is frozen. The ones that are loaded are frozen now, the
   * others when they are loaded, and anything added from now on before it is added. So do whatever has to be done to
   * the resources first. There's no unsealing
   */
  public void seal() {
    seal(null);
  }

  /**
   * As seal(). A resource that has no model context is given this one before it's frozen (see ResourceFreezer): one
   * that was built in code, and added here directly, may have none
   *
   * @param modelContext the model context of the context that this is the manager for (may be null)
   */
  public void seal(IModelContext modelContext) {
    List<CachedCanonicalResource<T>> entries;
    lock.writeLock().lock();
    try {
      if (modelContext != null) {
        this.modelContext = modelContext;
      }
      sealed = true; // anything added from here on is sealed as it's added
      entries = everyEntry();
    } finally {
      unlockWrite();
    }
    sealAll(entries);
  }

  // holding a lock
  private List<CachedCanonicalResource<T>> everyEntry() {
    List<CachedCanonicalResource<T>> entries = new ArrayList<>(allResources);
    entries.addAll(new LinkedHashSet<>(pinnedOnly.values()));
    return entries;
  }

  // Not holding the lock: sealing an entry waits for a load of it that's under way, and that mustn't hold up everyone
  // else. So seal() returns once every resource that is loaded, or was being loaded, is frozen
  private void sealAll(List<CachedCanonicalResource<T>> entries) {
    for (CachedCanonicalResource<T> cr : entries) {
      cr.seal(modelContext);
    }
  }

  public boolean isSealed() {
    return sealed;
  }

  /**
   * Makes this manager hold what the source holds. The resources themselves are shared between the two, so if either
   * is sealed (now or later), the resources they share are frozen. What either is given afterwards is its own, even
   * when it's a resource that they share given again (the same url and version): the other still has the one it had.
   *
   * But being sealed isn't copied. A copy of a sealed manager is not sealed: what it shares with the source is frozen,
   * and what is added to it is its own, and can be worked on until it is sealed itself. That's how to add to what a
   * sealed manager holds without the additions having to arrive ready: copy it, add to the copy, and seal the copy
   */
  public void copy(CanonicalResourceManager<T> source) {
    List<CachedCanonicalResource<T>> toSeal = null;
    List<CachedCanonicalResource<T>> added = null;
    List<CachedCanonicalResource<T>> dropped = null;
    source.lock.readLock().lock();
    try {
      lock.writeLock().lock();
      try {
        // what was here and isn't in the source has been dropped, and what's in the source and wasn't here has been added
        Set<CachedCanonicalResource<T>> before = changeListener == null ? null : new HashSet<>(allResources);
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
        loadCount = Math.max(loadCount, source.loadCount);
        List<CachedCanonicalResource<T>> taken = everyEntry();
        for (CachedCanonicalResource<T> cr : taken) {
          cr.shared = true; // in both managers from now on, so neither changes it (see seeResource())
        }
        if (sealed) {
          toSeal = taken; // this one is sealed already, so what it has taken on is too
        }
        if (before != null) {
          added = new ArrayList<>(allResources);
          added.removeAll(before);
          before.removeAll(allResources);
          dropped = new ArrayList<>(before);
        }
      } finally {
        lock.writeLock().unlock(); // not unlockWrite(): the source's lock is still held
      }
    } finally {
      source.lock.readLock().unlock();
    }
    if (toSeal != null) {
      sealAll(toSeal);
    }
    tellChanged(added, dropped);
  }

  /**
   * Registers a resource that will be loaded when it is first needed
   *
   * @return whether it was added (some are ignored: see the exit conditions in see())
   */
  public boolean register(CanonicalResourceProxy canonicalResourceProxy, PackageInformation packageInfo) {
    if (!canonicalResourceProxy.hasId()) {
      throw new FHIRException("An id is required for a deferred load resource");
    }
    lock.writeLock().lock();
    try {
      return see(new CachedCanonicalResource<T>(canonicalResourceProxy, packageInfo, sealed));
    } finally {
      unlockWrite();
    }
  }

  /**
   * Registers a set of resources (a package, usually) in one step: another thread sees none of them, or all of them
   *
   * @return the ones that were added
   */
  public List<CanonicalResourceProxy> registerAll(Collection<? extends CanonicalResourceProxy> proxies, PackageInformation packageInfo) {
    for (CanonicalResourceProxy p : proxies) {
      if (!p.hasId()) {
        throw new FHIRException("An id is required for a deferred load resource");
      }
    }
    List<CanonicalResourceProxy> added = new ArrayList<>();
    lock.writeLock().lock();
    try {
      for (CanonicalResourceProxy p : proxies) {
        if (see(new CachedCanonicalResource<T>(p, packageInfo, sealed))) {
          added.add(p);
        }
      }
    } finally {
      unlockWrite();
    }
    return added;
  }

  /**
   * Adds a resource. If the manager is sealed, the resource is frozen before it is added, so it has to be ready: a
   * structure definition that needs a snapshot has it, and so on. A resource that's already frozen can't be given an
   * id, or the package it is from, so it has to have them already
   */
  public void see(T r, PackageInformation packgeInfo) {
    if (r != null) {
      lock.writeLock().lock();
      try {
        checkCanAdd(r, packgeInfo);
        seeResource(r, packgeInfo);
      } finally {
        unlockWrite();
      }
    }
  }

  /**
   * Adds a set of resources in one step: another thread sees none of them, or all of them. And if any of them can't be
   * added (see see()), none of them are
   */
  public void seeAll(Collection<? extends T> resources, PackageInformation packageInfo) {
    lock.writeLock().lock();
    try {
      for (T r : resources) {
        if (r == null) {
          throw new NullPointerException("Canonical resource cannot be null");
        }
        checkCanAdd(r, packageInfo);
      }
      for (T r : resources) {
        seeResource(r, packageInfo);
      }
    } finally {
      unlockWrite();
    }
  }

  private void checkCanAdd(T r, PackageInformation packageInfo) {
    if (r.isFrozen()) {
      if (!r.hasId()) {
        throw new IllegalStateException("Cannot register a frozen resource that does not have an ID");
      }
      if (packageInfo != null && r.getSourcePackage() != packageInfo) {
        throw new IllegalStateException("Cannot register a frozen resource as part of a package ("+packageInfo.getVID()+"), because its source package can't be set: "+r.getUrl());
      }
    }
  }

  // holding the write lock, and checkCanAdd(r) has passed
  private void seeResource(T r, PackageInformation packgeInfo) {
    if (r instanceof CodeSystem) {
      noteSupplementWithCodeSystemUrl(r.getUrl(), ((CodeSystem) r).getSupplements());
    }
    if (!r.hasId()) {
      r.setId(UUID.randomUUID().toString());
    }
    CachedCanonicalResource<T> cr;
    // a resource with no version is indexed as url|#0 (see see(CachedCanonicalResource))
    String v = r.hasVersion() ? r.getVersion() : "#0";
    if (packgeInfo != null) {
      if (r.hasVersion()) {
        cr = indexedResources.get(packgeInfo.getVID()+":"+ r.getUrl() + "|" + v);
      } else {
        // within a package there's no url|#0: the package's latest for the url is the one, if it has no version either
        cr = indexedResources.get(packgeInfo.getVID()+":"+ r.getUrl());
        if (cr != null && cr.hasVersion()) {
          cr = null;
        }
      }
      if (cr != null && (cr.getPackageInfo() == null || !cr.getPackageInfo().getVID().equals(packgeInfo.getVID()))) {
        cr = null;
      }
    } else {
      cr = indexedResources.get(r.getUrl() + "|" + v);
      if (cr != null && cr.getPackageInfo() != null) {
        cr = null;
      }
    }
    // An entry that has been copied is in another manager too (this is a copy of that manager, or it's a copy of this
    // one, or a copy of a copy), so it isn't changed: the other manager goes on handing out what it has, which may be
    // what a sealed context hands out. This manager lets go of the entry, and gets an entry of its own: what it is
    // given is its own to work on, whichever of them is sealed, and whenever (a definition that was frozen because
    // the other manager was sealed would never get a snapshot). That doesn't depend on the entry being sealed, which
    // seal() does after it has let go of the lock
    boolean shared = cr != null && cr.shared;
    if (cr != null && !shared && sameIndexEntries(cr, r)) {
      // the same resource again: it takes the place of the one that was there
      cr.replace(r);
      if (changeListener != null) {
        pendingAdds.add(cr); // the same entry, but what its resource says may not be
      }
    } else {
      if (cr != null) {
        // the same url and version from the same place, but it's indexed differently (another id, say): out with the old
        drop(cr);
      }
      see(new CachedCanonicalResource<T>(r, packgeInfo, sealed));
    }
  }

  // whether a resource would be indexed exactly as the entry is, so that it can just take the place of the entry's
  private boolean sameIndexEntries(CachedCanonicalResource<T> cr, T r) {
    if (!Objects.equals(cr.getId(), r.getId()) || !Objects.equals(cr.getUrl(), r.getUrl()) || !Objects.equals(cr.getVersion(), r.getVersion())) {
      return false;
    }
    if (r instanceof CodeSystem) {
      CodeSystemContentMode cnt = ((CodeSystem) r).getContent();
      return Objects.equals(cr.supplements(), ((CodeSystem) r).getSupplements()) && Objects.equals(cr.getContent(), cnt == null ? null : cnt.toCode());
    }
    if (r instanceof StructureDefinition) {
      StructureDefinition sd = (StructureDefinition) r;
      return Objects.equals(cr.getDerivation(), sd.hasDerivation() ? sd.getDerivation().toCode() : null);
    }
    return true;
  }

  // holding the write lock
  private boolean see(CachedCanonicalResource<T> cr) {
    boolean added = index(cr);
    if (added && changeListener != null) {
      pendingAdds.add(cr);
    }
    return added;
  }

  // holding the write lock
  private boolean index(CachedCanonicalResource<T> cr) {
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
    cr.prepare();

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
      String type = cr.getType();
      String deriv = cr.getDerivation();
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
      cr.loadingOrder = ++loadCount;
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
    cr.loadingOrder = ++loadCount;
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


  /**
   * Removes one entry (see entries()): for removing one of several resources that share an id, which drop(id) can't do
   */
  public void drop(CachedCanonicalResource<T> cr) {
    lock.writeLock().lock();
    try {
      dropEntry(cr);
    } finally {
      unlockWrite();
    }
  }

  // holding the write lock
  private void dropEntry(CachedCanonicalResource<T> cr) {
    if (changeListener != null && allResources.contains(cr)) {
      pendingDrops.add(cr);
    }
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
    masterDefinitions.remove(cr.getUrl(), cr); // only if it is this entry: another version may be the master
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
    lock.writeLock().lock();
    try {
      dropById(id);
    } finally {
      unlockWrite();
    }
  }

  // holding the write lock
  private void dropById(String id) {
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
    return read(() -> indexedResources.containsKey(url));
  }

  public boolean has(String system, String version) {
    // shares resolve() with get() so the two can't disagree about which versions resolve (e.g. the
    // major.minor fallback, which only applies to unlabelled semver versions), but doesn't load the resource
    return read(() -> resolve(system, version) != null);
  }

  public T get(String url) {
    return fetch(read(() -> resolve(url, null)));
  }

  public T get(String system, String version) {
    return fetch(read(() -> resolve(system, version)));
  }

  // holding a lock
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
    return lookupForUrl(url).get();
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
    return fetch(read(() -> resolveByPackage(url, pvlist)));
  }

  public T getByPackage(String system, String version, List<String> pvlist) {
    return fetch(read(() -> resolveByPackage(system, version, pvlist)));
  }

  // holding a lock
  private CachedCanonicalResource<T> resolveByPackage(String url, List<String> pvlist) {
    for (String pv : pvlist) {
      if (indexedResources.containsKey(pv+":"+url)) {
        return indexedResources.get(pv+":"+url);
      }
    }
    CachedCanonicalResource<T> cr = masterDefinitions.get(url);
    if (cr != null) {
      return cr;
    }
    return indexedResources.get(url);
  }

  // holding a lock
  private CachedCanonicalResource<T> resolveByPackage(String system, String version, List<String> pvlist) {

    if (version == null) {
      return resolveByPackage(system, pvlist);
    } else {
      for (String pv : pvlist) {
        if (indexedResources.containsKey(pv+":"+system+"|"+version))
          return indexedResources.get(pv+":"+system+"|"+version);
      }
      String mm = VersionUtilities.getMajMin(version);
      if (mm != null && indexedResources.containsKey(system+"|"+mm))
        for (String pv : pvlist) {
          if (indexedResources.containsKey(pv+":"+system+"|"+mm))
            return indexedResources.get(pv+":"+system+"|"+mm);
        }

      if (indexedResources.containsKey(system+"|"+version))
        return indexedResources.get(system+"|"+version);
      CachedCanonicalResource<T> pinned = getPinned(system, version);
      if (pinned != null)
        return pinned;
      if (mm != null && indexedResources.containsKey(system+"|"+mm))
        return indexedResources.get(system+"|"+mm);
      pinned = getPinnedMajMin(system, version);
      if (pinned != null)
        return pinned;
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
            return matches.get(matches.size() - 1);
          }
        }
        return null;
      }

    }
  }

  /**
   * exists() and existsByPackage() answer whether get() and getByPackage() would find a resource, without loading
   * it: they share the resolution with them, so they can't disagree. get() ends in
   * CachedCanonicalResource.getResource(), which for a lazily loaded resource reads, parses and
   * version-converts the file - far more work than an existence check needs, and the reason that loading a
   * package whose urls were already registered cost so much.
   */
  public boolean exists(String url) {
    return read(() -> resolve(url, null) != null);
  }

  public boolean exists(String system, String version) {
    return read(() -> resolve(system, version) != null);
  }

  public boolean existsByPackage(String url, List<String> pvlist) {
    return read(() -> resolveByPackage(url, pvlist) != null);
  }

  public boolean existsByPackage(String system, String version, List<String> pvlist) {
    return read(() -> resolveByPackage(system, version, pvlist) != null);
  }

  public PackageInformation getPackageInfo(String system, String version) {
    return read(() -> {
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
    });
  }




  public int size() {
    return read(() -> allResources.size());
  }

  /**
   * @return every entry, as it is now: for working with what's registered without loading it
   */
  public List<CachedCanonicalResource<T>> entries() {
    return read(() -> new ArrayList<>(allResources));
  }

  public void listAll(List<T> result) {
    result.addAll(load(entries()));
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
    if (!hasSupplementsWithCodeSystemUrl) {
      return null;
    }
    return read(() -> {
      List<CachedCanonicalResource<T>> list = listForUrl.get(url);
      if (list != null) {
        for (CachedCanonicalResource<T> t : list) {
          if (isSupplementWithCodeSystemUrl(url, t.supplements())) {
            return t.hasVersion() ? url + "|" + t.getVersion() : url;
          }
        }
      }
      return null;
    });
  }

  /** every supplement, whatever it supplements */
  public List<T> getAllSupplements() {
    return lookupAllSupplements().get();
  }

  public List<T> getSupplements(T cr) {
    return lookupSupplements(cr).get();
  }

  public List<T> getSupplements(String url) {
    return getSupplements(url, null, null);
  }

  public List<T> getSupplements(String url, String version) {
    return getSupplements(url, version, null);
  }

  public List<T> getSupplements(String url, String version, List<String> pvlist) {
    return lookupSupplements(url, version, pvlist).get();
  }

  // holding a lock
  private List<CachedCanonicalResource<T>> findSupplements(String url, String version, List<String> pvlist) {
    boolean possibleMatches = false;
    List<CachedCanonicalResource<T>> res = new ArrayList<>();
    if (version != null) {
      List<CachedCanonicalResource<T>> list = supplements.get(url+"|"+version);
      if (list != null) {
        for (CachedCanonicalResource<T> t : list) {
          possibleMatches = true;
          if (pvlist == null || t.getPackageInfo() == null || pvlist.contains(t.getPackageInfo().getVID())) {
            res.add(t);
          }
        }
      }
    }
    List<CachedCanonicalResource<T>> list = supplements.get(url);
    if (list != null) {
      for (CachedCanonicalResource<T> t : list) {
        possibleMatches = true;
        if (pvlist == null || t.getPackageInfo() == null || pvlist.contains(t.getPackageInfo().getVID())) {
          res.add(t);
        }
      }
    }
    if (res.isEmpty() && pvlist != null && possibleMatches) {
      return findSupplements(url, version, null);
    } else {
      return res;
    }
  }

  /**
   * Empties the manager. It stays sealed, if it was
   */
  public void clear() {
    lock.writeLock().lock();
    try {
      if (changeListener != null) {
        pendingDrops.addAll(allResources);
      }
      allResources.clear();
      indexedResources.clear();
      listForId.clear();
      listForUrl.clear();
      masterDefinitions.clear();
      supplements.clear();
      pinnedOnly.clear();
      hasSupplementsWithCodeSystemUrl = false;
    } finally {
      unlockWrite();
    }
  }

  public List<T> getList() {
    return lookupList().get();
  }

  public List<T> getVersionList(String url) {
    return lookupVersionList(url).get();
  }

  public List<T> getSortedList() {
    List<T> res = getList();
    Collections.sort(res, new CanonicalListSorter());
    return res;
  }

  /**
   * @return every key a resource can be found by, as they are now (a copy)
   */
  public Set<String> keys() {
    return read(() -> new HashSet<>(indexedResources.keySet()));
  }

  public boolean isEnforceUniqueId() {
    return enforceUniqueId;
  }

  /**
   * Called when whoever owns the manager unloads (see BaseWorkerContext.unload()). The manager lets go of nothing:
   * everything it holds stays registered and can still be found, so that the owner can go on being asked for
   * definitions after it has unloaded (the IG publisher does that). To empty the manager, use clear()
   */
  public void unload() {
    // nothing: see above
  }

  /**
   * Checks that the indexes agree with each other. For the tests
   *
   * @return what's wrong, or an empty list
   */
  List<String> checkIntegrity() {
    return read(() -> {
      List<String> issues = new ArrayList<>();
      for (Map.Entry<String, CachedCanonicalResource<T>> e : indexedResources.entrySet()) {
        if (!allResources.contains(e.getValue())) {
          issues.add("indexedResources[" + e.getKey() + "] = " + e.getValue() + ", which is not registered");
        }
      }
      for (Map.Entry<String, CachedCanonicalResource<T>> e : masterDefinitions.entrySet()) {
        if (!allResources.contains(e.getValue())) {
          issues.add("masterDefinitions[" + e.getKey() + "] = " + e.getValue() + ", which is not registered");
        }
      }
      MetadataResourceVersionComparator<CachedCanonicalResource<T>> comparator = new MetadataResourceVersionComparator<>();
      int inUrlLists = 0;
      for (Map.Entry<String, List<CachedCanonicalResource<T>>> e : listForUrl.entrySet()) {
        List<CachedCanonicalResource<T>> list = e.getValue();
        if (list.isEmpty()) {
          issues.add("listForUrl[" + e.getKey() + "] is empty");
          continue;
        }
        inUrlLists += list.size();
        for (int i = 0; i < list.size(); i++) {
          CachedCanonicalResource<T> cr = list.get(i);
          if (!allResources.contains(cr)) {
            issues.add("listForUrl[" + e.getKey() + "] has " + cr + ", which is not registered");
          }
          if (!e.getKey().equals(cr.getUrl())) {
            issues.add("listForUrl[" + e.getKey() + "] has " + cr + ", which has another url");
          }
          if (i > 0 && comparator.compare(list.get(i - 1), cr) > 0) {
            issues.add("listForUrl[" + e.getKey() + "] is out of order at " + i);
          }
        }
        if (indexedResources.get(e.getKey()) != list.get(list.size() - 1)) {
          issues.add("indexedResources[" + e.getKey() + "] = " + indexedResources.get(e.getKey()) + ", but the latest is " + list.get(list.size() - 1));
        }
      }
      int withUrl = 0;
      for (CachedCanonicalResource<T> cr : allResources) {
        if (cr.getUrl() != null) {
          withUrl++;
          List<CachedCanonicalResource<T>> list = listForUrl.get(cr.getUrl());
          if (list == null || !list.contains(cr)) {
            issues.add(cr + " is registered, but not in listForUrl");
          }
        }
        if (!enforceUniqueId) {
          List<CachedCanonicalResource<T>> list = listForId.get(cr.getId());
          if (list == null || !list.contains(cr)) {
            issues.add(cr + " is registered, but not in listForId");
          }
        }
        if (!indexedResources.containsKey(cr.getId())) {
          issues.add(cr + " is registered, but its id is not indexed");
        }
        if (cr.supplements() != null) {
          List<CachedCanonicalResource<T>> list = supplements.get(cr.supplements());
          if (list == null || !list.contains(cr)) {
            issues.add(cr + " is registered, but not in supplements");
          }
        }
      }
      if (withUrl != inUrlLists) {
        issues.add(withUrl + " registered resources have a url, but listForUrl holds " + inUrlLists);
      }
      for (Map.Entry<String, List<CachedCanonicalResource<T>>> e : listForId.entrySet()) {
        for (CachedCanonicalResource<T> cr : e.getValue()) {
          if (!allResources.contains(cr)) {
            issues.add("listForId[" + e.getKey() + "] has " + cr + ", which is not registered");
          }
        }
      }
      for (Map.Entry<String, List<CachedCanonicalResource<T>>> e : supplements.entrySet()) {
        for (CachedCanonicalResource<T> cr : e.getValue()) {
          if (!allResources.contains(cr)) {
            issues.add("supplements[" + e.getKey() + "] has " + cr + ", which is not registered");
          }
        }
      }
      return issues;
    });
  }


}
