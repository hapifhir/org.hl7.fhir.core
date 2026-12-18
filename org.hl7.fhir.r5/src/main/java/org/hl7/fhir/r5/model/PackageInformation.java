package org.hl7.fhir.r5.model;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.utilities.npm.NpmPackage;

public class PackageInformation {
  private String id;
  private String version;
  private Date date;

  private String name;
  private String canonical;
  private String web;

  private List<String> dependencies = new ArrayList<>();
  private String fhirVersion;

  /**
   * this marks the package as the very first package loaded, the master definitions
   * these are the ones that provide type definitions, and if there's a version-less request
   * for any of these, the master ones override any other version.
   */
  @Getter private boolean isMaster;

  /**
   * true if the package is an npm package that was loaded (a dependency, say), not something made up
   * for content that isn't in one - the IG being built, or files being validated. A code system from a
   * loaded package is the same as any other copy of that version, so a terminology server that lists that
   * version already has it, and needn't be sent it (see BaseWorkerContext.addDependentCodeSystem)
   */
  @Getter private boolean fromNpmPackage;

  public PackageInformation(String id, String version, String fhirVersion, Date date, String name, String canonical, String web) {
    super();
    this.id = id;
    this.version = version;
    this.date = date;
    this.name = name;
    this.canonical = canonical;
    this.web = web;
    this.fhirVersion = fhirVersion;
  }

  public PackageInformation(String src, String fhirVersion, Date date) {
    super();
    this.id = src;
    this.date = date;
    this.fhirVersion = fhirVersion;
  }

  public PackageInformation(NpmPackage pi) {
    super();
    this.id = pi.name();
    this.version = pi.version();
    this.date = pi.dateAsDate();
    this.name = pi.title();
    this.canonical = pi.canonical();
    this.web = pi.getWebLocation();
    this.fhirVersion = pi.fhirVersion();
    this.fromNpmPackage = true;
    dependencies.addAll(pi.dependencies());
  }

  public PackageInformation(NpmPackage pi, boolean isMaster) {
    super();
    this.id = pi.name();
    this.version = pi.version();
    this.date = pi.dateAsDate();
    this.name = pi.title();
    this.canonical = pi.canonical();
    this.web = pi.getWebLocation();
    this.fhirVersion = pi.fhirVersion();
    this.isMaster = isMaster;
    this.fromNpmPackage = true;
    dependencies.addAll(pi.dependencies());
  }

  public PackageInformation(String id, String version, String fhirVersion, Date date) {
    super();
    this.id = id;
    this.version = version;
    this.fhirVersion = fhirVersion;
    this.date = date;
  }

  public String getId() {
    return id;
  }

  public String getVersion() {
    return version;
  }

  public Date getDate() {
    return date;
  }

  public String getName() {
    return name;
  }

  public String getCanonical() {
    return canonical;
  }

  public String getWeb() {
    return web;
  }

  public List<String> getDependencies() {
    return dependencies;
  }

  public boolean isExamplesPackage() {
    boolean b = id.startsWith("hl7.fhir.r") && id.endsWith(".examples");
    return b;
  }

  /**
   * whether this is a package of HL7 Terminology (THO): hl7.terminology itself, or one of its version specific
   * packages (hl7.terminology.r4 etc.). THO content overrides the same content in the core packages
   */
  public boolean isTHO() {
    return id != null && id.startsWith("hl7.terminology");
  }

  public String getVID() {
    return id+"#"+version;
  }

  public String getFhirVersion() {
    return fhirVersion;
  }

  public String toString() {
    return getVID();
  }

  public boolean isCore() {
    boolean b = id.startsWith("hl7.fhir.r") && id.endsWith(".core");
    return b;
  }

  public boolean isExtensionsPack() {
    return id.equals("hl7.fhir.uv.extensions");
  }
}
