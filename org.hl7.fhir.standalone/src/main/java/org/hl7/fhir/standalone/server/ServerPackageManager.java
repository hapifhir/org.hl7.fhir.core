package org.hl7.fhir.standalone.server;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.standalone.context.SimpleWorkerContext.ILoaderFactory;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.NpmPackage.NpmPackageFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The packages that a server has loaded, which the contexts it makes share (see ServerBaseContext).
 *
 * There are two kinds: the ones that are loaded up front (see preload()), which are never unloaded, and the ones that
 * are loaded when a context needs them. Those stay after the context is finished with, in case another needs them,
 * until there is too much of them: then the ones that no context is using are unloaded, the longest unused first. A
 * package that is in use is never unloaded, since that would free nothing (the context still has its resources), and the
 * next context to want it would load it a second time. So the limit can be exceeded, by what is in use.
 *
 * A package is got ready once, with what it depends on and nothing else, so what's in it doesn't depend on which
 * context asked for it first. Packages that depend on each other in a circle are got ready together.
 *
 * <h2>Threads</h2>
 * Thread safe. Loading a package doesn't hold up a thread that wants others; one that wants the same package waits for
 * it. If loading it fails, that thread tries for itself: a failure isn't remembered. A thread gets its packages in order,
 * each after what it depends on, and only waits for a package when it isn't in the middle of getting one ready itself. So
 * two threads can't end up waiting for each other.
 *
 * The package cache is used by one thread at a time. It is not asked for a package that is loaded already, if the exact
 * version is given. Otherwise (no version, a wildcard, current or dev) it has to be asked which version that is. What's
 * loaded for a version stays as it is, even if the package cache has since got another build of the same version.
 */
@Slf4j
public class ServerPackageManager {

  private static class Entry {
    private final ServerPackage pack;
    private boolean permanent;
    private int users;
    private long lastUsed;

    private Entry(ServerPackage pack) {
      this.pack = pack;
    }
  }

  /** A package that has been asked for, or that one of those depends on */
  private static class Node {
    private final String vid;
    private final String source; // what to ask the package cache for
    private NpmPackage npm; // null if it was loaded already when it was asked for
    private final Map<String, String> dependencies = new LinkedHashMap<>(); // as in ServerPackage
    private final Set<String> closure = new HashSet<>(); // everything it depends on, directly or not

    private Node(String vid, String source, NpmPackage npm) {
      this.vid = vid;
      this.source = source;
      this.npm = npm;
    }
  }

  private record Key(ServerBaseContext base, String vid) {}

  private final IPackageCacheManager packageCache;
  private final ILoaderFactory loaderFactory;
  private final long maxSize;

  private final Object cacheLock = new Object(); // held while the package cache is used. Never taken holding lock
  private final Object lock = new Object(); // guards what follows, and is waited on. Never held while anything is loaded
  private final Map<Key, Entry> packages = new HashMap<>();
  private final Set<Key> preparing = new HashSet<>();
  private long clock;

  /**
   * @param packageCache where packages come from
   * @param loaderFactory makes what converts the resources in a package from the package's version of FHIR
   * @param maxSize how much to keep of what is loaded on demand, by the size of the packages' files in bytes (see
   *   ServerPackage.getSize())
   */
  public ServerPackageManager(IPackageCacheManager packageCache, ILoaderFactory loaderFactory, long maxSize) {
    super();
    this.packageCache = Objects.requireNonNull(packageCache, "packageCache");
    this.loaderFactory = Objects.requireNonNull(loaderFactory, "loaderFactory");
    this.maxSize = maxSize;
  }

  ILoaderFactory getLoaderFactory() {
    return loaderFactory;
  }

  /**
   * Loads packages, and what they depend on, that are to be kept for as long as the base context is
   *
   * @param ids the packages: id#version, or just id for the latest version
   */
  public void preload(ServerBaseContext base, Collection<String> ids) throws IOException, FHIRException {
    List<ServerPackage> list = base.acquirePackages(ids);
    synchronized (lock) {
      for (ServerPackage p : list) {
        packages.get(new Key(base, p.getVID())).permanent = true;
      }
    }
    release(list);
  }

  /**
   * @return the packages (id#version) that are loaded for a base context. Not the ones in the base context itself
   */
  public Set<String> getLoadedPackages(ServerBaseContext base) {
    Set<String> res = new HashSet<>();
    synchronized (lock) {
      for (Key k : packages.keySet()) {
        if (k.base == base) {
          res.add(k.vid);
        }
      }
    }
    return res;
  }

  /**
   * @return the size of what has been loaded on demand: what is measured against the limit
   */
  public long getOnDemandSize() {
    synchronized (lock) {
      return onDemandSize();
    }
  }

  // holding lock
  private long onDemandSize() {
    long res = 0;
    for (Entry e : packages.values()) {
      if (!e.permanent) {
        res += e.pack.getSize();
      }
    }
    return res;
  }

  /**
   * Unloads every package that was loaded on demand and isn't in use, whatever the limit: for when memory is short
   */
  public void unloadUnused() {
    synchronized (lock) {
      packages.values().removeIf(e -> {
        boolean unused = !e.permanent && e.users == 0;
        if (unused) {
          log.info("Memory is short: unloading package " + e.pack.getVID());
        }
        return unused;
      });
    }
  }

  // ---- for ServerBaseContext -----------------------------------------------------------------------------------

  /**
   * Gets packages, and everything they depend on that the base context doesn't have, loading the ones that aren't
   * loaded. They are in use from now until they are given to release(), once
   *
   * @return the packages, each after the ones it depends on (unless they depend on each other)
   */
  List<ServerPackage> acquire(ServerBaseContext base, Collection<String> ids) throws IOException, FHIRException {
    Map<String, Node> nodes = resolve(base, ids);
    Map<String, ServerPackage> acquired = new LinkedHashMap<>();
    boolean ok = false;
    try {
      Set<String> passed = new HashSet<>();
      for (Node n : nodes.values()) {
        passed.add(n.vid);
        List<Node> circle = circle(n, nodes);
        // the last of a circle to be reached is when what the circle depends on has all been dealt with
        if (passed.containsAll(circle.stream().map(c -> c.vid).toList())) {
          acquireTogether(base, circle, acquired);
        }
      }
      ok = true;
    } finally {
      if (!ok) {
        release(acquired.values());
      }
    }
    return new ArrayList<>(acquired.values());
  }

  /** For another context with packages that are in use already. As for acquire(), they have to be given to release() */
  void retain(Collection<ServerPackage> list) {
    synchronized (lock) {
      for (ServerPackage p : list) {
        Entry e = packages.get(new Key(p.getBase(), p.getVID()));
        if (e == null || e.pack != p || (e.users == 0 && !e.permanent)) {
          throw new IllegalStateException("The package " + p.getVID() + " isn't in use");
        }
      }
      for (ServerPackage p : list) {
        packages.get(new Key(p.getBase(), p.getVID())).users++;
      }
    }
  }

  void release(Collection<ServerPackage> list) {
    synchronized (lock) {
      for (ServerPackage p : list) {
        Entry e = packages.get(new Key(p.getBase(), p.getVID()));
        if (e != null && e.pack == p) {
          e.users--;
          e.lastUsed = ++clock;
        }
      }
      unloadExcess();
    }
  }

  /** The base context is finished with, and nothing is using its packages */
  void drop(ServerBaseContext base) {
    synchronized (lock) {
      packages.keySet().removeIf(k -> k.base == base);
    }
  }

  // ---- working out what is needed --------------------------------------------------------------------------------

  /**
   * @return the packages that are needed, by id#version, each after the ones it depends on (unless they depend on each other)
   */
  private Map<String, Node> resolve(ServerBaseContext base, Collection<String> ids) throws IOException, FHIRException {
    Map<String, Node> found = new HashMap<>();
    Map<String, Node> ordered = new LinkedHashMap<>();
    for (String id : ids) {
      if (!isCoreExamples(id) && !base.providesPackage(id)) {
        if (VersionUtilities.isCorePackage(id)) {
          throw new FHIRException("The package " + id + " can't be used with FHIR version " + base.getFHIRVersion());
        }
        visit(base, id, found, ordered);
      }
    }
    for (Node n : ordered.values()) {
      addToClosure(n, n, ordered);
    }
    return ordered;
  }

  private void addToClosure(Node start, Node n, Map<String, Node> nodes) {
    for (String d : n.dependencies.keySet()) {
      if (start.closure.add(d)) {
        addToClosure(start, nodes.get(d), nodes);
      }
    }
  }

  private List<Node> circle(Node n, Map<String, Node> nodes) {
    List<Node> res = new ArrayList<>();
    for (Node o : nodes.values()) {
      if (o == n || (n.closure.contains(o.vid) && o.closure.contains(n.vid))) {
        res.add(o);
      }
    }
    return res;
  }

  private Node visit(ServerBaseContext base, String id, Map<String, Node> found, Map<String, Node> ordered) throws IOException, FHIRException {
    Node n = found.get(id);
    if (n != null) {
      return n;
    }
    ServerPackage loaded = getLoaded(base, id);
    if (loaded != null) {
      n = new Node(id, id, null);
    } else {
      NpmPackage npm = fetch(id);
      String vid = npm.id() + "#" + npm.version();
      n = found.get(vid);
      if (n != null) {
        found.put(id, n);
        return n;
      }
      n = new Node(vid, namesABuild(id) ? id : vid, npm);
    }
    found.put(id, n);
    found.put(n.vid, n);
    if (loaded != null) {
      for (Map.Entry<String, String> d : loaded.getDependencies().entrySet()) {
        // by its version if that is loaded, since that is the one that was used. If not, it has to be fetched again
        Node dn = visit(base, getLoaded(base, d.getKey()) != null ? d.getKey() : d.getValue(), found, ordered);
        n.dependencies.put(dn.vid, dn.source);
      }
    } else {
      for (String d : n.npm.dependencies()) {
        if (!VersionUtilities.isCorePackage(d) && !isCoreExamples(d) && !base.providesPackage(d)) {
          Node dn = visit(base, d, found, ordered);
          n.dependencies.put(dn.vid, dn.source);
        }
      }
    }
    ordered.put(n.vid, n);
    return n;
  }

  /**
   * @return whether this is the examples from a version of the FHIR specification (hl7.fhir.r4.examples etc). Packages
   *   do depend on these, but they aren't definitions to work with, and the validator doesn't load them either
   */
  private static boolean isCoreExamples(String id) {
    int i = id.indexOf('#');
    String name = i == -1 ? id : id.substring(0, i);
    return name.startsWith("hl7.fhir.r") && name.endsWith(".examples");
  }

  private ServerPackage getLoaded(ServerBaseContext base, String vid) {
    synchronized (lock) {
      Entry e = packages.get(new Key(base, vid));
      return e == null ? null : e.pack;
    }
  }

  /**
   * @return whether this asks for a build (current, dev), which the package cache has under that name, not under the
   *   version that the package says it is
   */
  private static boolean namesABuild(String id) {
    int i = id.indexOf('#');
    String v = i == -1 ? "" : id.substring(i + 1);
    return v.equals("dev") || v.equals("current") || v.startsWith("current$");
  }

  private NpmPackage fetch(String id) throws IOException, FHIRException {
    checkId(id);
    NpmPackage npm;
    synchronized (cacheLock) {
      npm = packageCache.loadPackage(id);
    }
    if (npm == null) {
      throw new FHIRException("Unable to find the package " + id);
    }
    return npm;
  }

  /**
   * What is asked for can come from outside the server, and the package cache takes more than packages: a version can be
   * the name of a folder (file:...)
   */
  private static void checkId(String id) throws FHIRException {
    int i = id == null ? -1 : id.indexOf('#');
    String name = i == -1 ? id : id.substring(0, i);
    String version = i == -1 ? "" : id.substring(i + 1);
    if (Utilities.noString(name) || name.contains("/") || name.contains("\\") || version.contains("/") || version.contains("\\") || version.contains(":")) {
      throw new FHIRException("'" + id + "' is not a package");
    }
  }

  // ---- getting packages ready ------------------------------------------------------------------------------------

  private void acquireTogether(ServerBaseContext base, List<Node> nodes, Map<String, ServerPackage> acquired) throws IOException, FHIRException {
    List<Node> missing = claim(base, nodes, acquired);
    if (missing.isEmpty()) {
      return;
    }
    List<ServerPackage> made = new ArrayList<>();
    try {
      List<ServerBaseContext.PackageSource> sources = new ArrayList<>();
      for (Node n : missing) {
        if (n.npm == null) { // it was loaded when it was asked for, but it has been unloaded since
          n.npm = fetch(n.source);
        }
        sources.add(new ServerBaseContext.PackageSource(n.npm, n.dependencies, size(n.npm)));
      }
      List<ServerPackage> scope = new ArrayList<>();
      for (ServerPackage p : acquired.values()) {
        if (nodes.get(0).closure.contains(p.getVID())) {
          scope.add(p);
        }
      }
      made.addAll(base.prepare(sources, scope));
    } finally {
      synchronized (lock) {
        for (ServerPackage p : made) {
          Entry e = new Entry(p);
          e.users = 1;
          packages.put(new Key(base, p.getVID()), e);
          acquired.put(p.getVID(), p);
        }
        for (Node n : missing) {
          preparing.remove(new Key(base, n.vid));
        }
        unloadExcess();
        lock.notifyAll();
      }
    }
  }

  /**
   * Waits until no other thread is getting any of these ready, and then takes the ones that are loaded, and claims the
   * rest, for the caller to get ready
   */
  private List<Node> claim(ServerBaseContext base, List<Node> nodes, Map<String, ServerPackage> acquired) throws FHIRException {
    List<Node> missing = new ArrayList<>();
    synchronized (lock) {
      while (nodes.stream().anyMatch(n -> preparing.contains(new Key(base, n.vid)))) {
        try {
          lock.wait();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new FHIRException("Interrupted while waiting for a package to be loaded");
        }
      }
      for (Node n : nodes) {
        Key key = new Key(base, n.vid);
        Entry e = packages.get(key);
        if (e != null) {
          e.users++;
          acquired.put(n.vid, e.pack);
        } else {
          preparing.add(key);
          missing.add(n);
        }
      }
    }
    return missing;
  }

  // holding lock
  private void unloadExcess() {
    long size = onDemandSize();
    while (size > maxSize) {
      Map.Entry<Key, Entry> oldest = null;
      for (Map.Entry<Key, Entry> e : packages.entrySet()) {
        if (!e.getValue().permanent && e.getValue().users == 0 && (oldest == null || e.getValue().lastUsed < oldest.getValue().lastUsed)) {
          oldest = e;
        }
      }
      if (oldest == null) {
        return; // it's all in use
      }
      log.info("Unloading package " + oldest.getKey().vid());
      size -= oldest.getValue().pack.getSize();
      packages.remove(oldest.getKey());
    }
  }

  private static long size(NpmPackage npm) throws IOException {
    NpmPackageFolder folder = npm.getFolders().get("package");
    long res = 0;
    if (folder != null) {
      for (String s : folder.listFiles()) {
        if (folder.getFolderPath() != null) {
          File f = ManagedFileAccess.file(Utilities.path(folder.getFolderPath(), s));
          res += f.length();
        } else {
          res += folder.fetchFile(s).length;
        }
      }
    }
    return res;
  }
}
