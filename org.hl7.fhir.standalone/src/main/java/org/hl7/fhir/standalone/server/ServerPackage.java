package org.hl7.fhir.standalone.server;

import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.utilities.npm.NpmPackage;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A package that is ready to be used in any number of contexts at once: what is known about it, and a proxy for each
 * of its resources.
 *
 * Immutable, and so are the resources, to anyone that can see them: the structure definitions have their snapshots and
 * are frozen, and the other resources are loaded when something first asks for them, and frozen then.
 *
 * A package is ready for one base context (see ServerBaseContext): the snapshots were generated from the types of that
 * version of FHIR.
 */
public class ServerPackage {
  private final ServerBaseContext base;
  private final PackageInformation information;
  private final NpmPackage npm;
  private final List<CanonicalResourceProxy> resources;
  private final List<String> binaries;
  // the packages this depends on, leaving out what the base context has: id#version, and what to ask the package cache for to get it
  private final Map<String, String> dependencies;
  private final long size;

  ServerPackage(ServerBaseContext base, PackageInformation information, NpmPackage npm, List<CanonicalResourceProxy> resources,
      List<String> binaries, Map<String, String> dependencies, long size) {
    super();
    this.base = base;
    this.information = information;
    this.npm = npm;
    this.resources = List.copyOf(resources);
    this.binaries = List.copyOf(binaries);
    this.dependencies = Collections.unmodifiableMap(new LinkedHashMap<>(dependencies));
    this.size = size;
  }

  /**
   * @return id#version
   */
  public String getVID() {
    return information.getVID();
  }

  /**
   * The same object that the resources have as their source package: anything that registers them has to use this one
   */
  public PackageInformation getInformation() {
    return information;
  }

  public List<CanonicalResourceProxy> getResources() {
    return resources;
  }

  /**
   * @return the size of the package's files, in bytes. What it takes in memory can't be known: its resources are
   *   loaded as they are needed. It's some multiple of this, once they have all been loaded
   */
  public long getSize() {
    return size;
  }

  ServerBaseContext getBase() {
    return base;
  }

  NpmPackage getNpm() {
    return npm;
  }

  /** the names of the files in the package's 'other' folder */
  List<String> getBinaries() {
    return binaries;
  }

  Map<String, String> getDependencies() {
    return dependencies;
  }

  @Override
  public String toString() {
    return getVID();
  }
}
