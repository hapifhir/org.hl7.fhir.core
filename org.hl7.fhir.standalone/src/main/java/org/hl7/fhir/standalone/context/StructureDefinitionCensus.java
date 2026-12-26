package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A count of the structure definitions in a context, by what has happened to them: whether they have been loaded
 * (most are registered from the package index, and only loaded when something asks for them), whether anything
 * looked them up, and where their snapshot came from. It's there to inform decisions about loading, freezing and
 * snapshot generation - what would be done up front if the context had to be ready for threads.
 *
 * Taking the census doesn't load anything. Get one from BaseWorkerContext.structureDefinitionCensus()
 */
public class StructureDefinitionCensus {

  public static class Counts {
    private int total;
    private int deferred;
    private int notLoaded;
    private int loadedNotFetched;
    private int fetched;
    private int cameWithSnapshot;
    private int generated;
    private int noSnapshot;
    private int fetchedCameWithSnapshot;
    private int fetchedGenerated;
    private int fetchedNoSnapshot;

    /** every structure definition registered */
    public int getTotal() { return total; }
    /** registered from a package index, to be loaded when needed */
    public int getDeferred() { return deferred; }
    /** never loaded */
    public int getNotLoaded() { return notLoaded; }
    /** loaded, but never the answer to a look up by url (loaded by the type manager, the package hacker, or a listing) */
    public int getLoadedNotFetched() { return loadedNotFetched; }
    /** the answer to a look up by url at least once */
    public int getFetched() { return fetched; }
    /** loaded, and had a snapshot when they were */
    public int getCameWithSnapshot() { return cameWithSnapshot; }
    /** loaded without a snapshot, and have one now */
    public int getGenerated() { return generated; }
    /** loaded, and have no snapshot: either no one needed it, or generating it failed */
    public int getNoSnapshot() { return noSnapshot; }
    /** as getCameWithSnapshot(), for the ones that were looked up */
    public int getFetchedCameWithSnapshot() { return fetchedCameWithSnapshot; }
    /** as getGenerated(), for the ones that were looked up */
    public int getFetchedGenerated() { return fetchedGenerated; }
    /** as getNoSnapshot(), for the ones that were looked up */
    public int getFetchedNoSnapshot() { return fetchedNoSnapshot; }

    private void count(CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr) {
      total++;
      if (cr.isDeferred()) {
        deferred++;
      }
      StructureDefinition sd = cr.getResourceIfLoaded();
      if (sd == null) {
        notLoaded++;
        return;
      }
      boolean wasFetched = cr.getFetchCount() > 0;
      if (wasFetched) {
        fetched++;
      } else {
        loadedNotFetched++;
      }
      if (cr.isCameWithSnapshot()) {
        cameWithSnapshot++;
        if (wasFetched) {
          fetchedCameWithSnapshot++;
        }
      } else if (sd.hasSnapshot()) {
        generated++;
        if (wasFetched) {
          fetchedGenerated++;
        }
      } else {
        noSnapshot++;
        if (wasFetched) {
          fetchedNoSnapshot++;
        }
      }
    }
  }

  private final Counts all = new Counts();
  private final Map<String, Counts> byPackage = new TreeMap<>();
  private final Map<String, Counts> byDerivation = new TreeMap<>();

  void see(CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr) {
    all.count(cr);
    String pkg = cr.getPackageInfo() == null ? "(no package)" : cr.getPackageInfo().getVID();
    byPackage.computeIfAbsent(pkg, k -> new Counts()).count(cr);
    Object d = cr.getDerivation();
    byDerivation.computeIfAbsent(d == null ? "(none)" : d.toString(), k -> new Counts()).count(cr);
  }

  public Counts getAll() {
    return all;
  }

  /** by package id#version, in order */
  public Map<String, Counts> getByPackage() {
    return byPackage;
  }

  /** by StructureDefinition.derivation (specialization, constraint) */
  public Map<String, Counts> getByDerivation() {
    return byDerivation;
  }

  private static final String[] HEADINGS = {"", "total", "deferred", "not loaded", "loaded only", "fetched",
    "had snapshot", "generated", "no snapshot", "f:had", "f:generated", "f:none"};

  /**
   * @return a table of the counts as text: the total, then by derivation, then by package. The f: columns are the
   *   snapshot columns again, for the fetched ones alone
   */
  public String report() {
    List<String[]> rows = new ArrayList<>();
    rows.add(HEADINGS);
    rows.add(row("All", all));
    for (Map.Entry<String, Counts> e : byDerivation.entrySet()) {
      rows.add(row("derivation: " + e.getKey(), e.getValue()));
    }
    for (Map.Entry<String, Counts> e : byPackage.entrySet()) {
      rows.add(row(e.getKey(), e.getValue()));
    }
    int[] widths = new int[HEADINGS.length];
    for (String[] row : rows) {
      for (int i = 0; i < row.length; i++) {
        widths[i] = Math.max(widths[i], row[i].length());
      }
    }
    StringBuilder b = new StringBuilder();
    b.append("StructureDefinition census:\n");
    for (String[] row : rows) {
      b.append("  ");
      b.append(Utilities.padRight(row[0], ' ', widths[0]));
      for (int i = 1; i < row.length; i++) {
        b.append("  ");
        b.append(Utilities.padLeft(row[i], ' ', widths[i]));
      }
      b.append("\n");
    }
    return b.toString();
  }

  private String[] row(String name, Counts c) {
    return new String[] {name, pct(c.total, c.total), pct(c.deferred, c.total), pct(c.notLoaded, c.total),
      pct(c.loadedNotFetched, c.total), pct(c.fetched, c.total), pct(c.cameWithSnapshot, c.total),
      pct(c.generated, c.total), pct(c.noSnapshot, c.total), Integer.toString(c.fetchedCameWithSnapshot),
      Integer.toString(c.fetchedGenerated), Integer.toString(c.fetchedNoSnapshot)};
  }

  private String pct(int n, int total) {
    if (n == total || total == 0 || n == 0) {
      return Integer.toString(n);
    }
    return n + " (" + Math.round(100.0 * n / total) + "%)";
  }
}
