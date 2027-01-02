package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.context.IContextTypeServices;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.util.function.Supplier;
import java.util.*;

/**
 * Finds the definition of a type by its name ("Patient", "string"), where the CanonicalResourceManager finds a
 * structure definition by its url. It indexes the definitions that define a type - the ones that aren't constraints
 * on another. It follows the manager on its own: it is the manager's change listener, so the manager tells it of
 * each definition that is added and each that leaves, and nothing else has to. There is one type manager for a manager
 * at a time, the latest made.
 *
 * <h2>Threads</h2>
 * Thread safe, and reading never waits. What it knows is one immutable State, which a change replaces with a new
 * one: a reader takes whichever is current, and works from that alone. Changes are made one at a time (they are
 * synchronized), and a change is seen whole or not at all.
 *
 * It holds the manager's entries, not the definitions themselves, and gets the definition from the entry when it's
 * asked for one. So what it hands out is what the manager hands out: frozen, if the manager is sealed
 *
 * It's also what answers the questions about types that a context is asked (IContextTypeServices): which types are
 * resources, which are canonical resources, and so on. Those are answered from what was read from each definition when
 * it was indexed, and what's worked out from that is kept with the State it was worked out from, so it's never out of
 * date
 */
public class TypeManager implements IContextTypeServices {

  /** an entry of the manager, with what was read from its definition when it was indexed */
  private static class Indexed {
    private final CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> entry;
    private final String type;
    private final String typeTail; // if the type is a url, its last part: the definition is found by that too
    private final boolean fhirNamespace;
    private final StructureDefinitionKind kind;
    private final String url;
    private final String name;
    private final boolean isAbstract;
    private final boolean specialization;
    private final boolean urlsPatched;
    private final String base; // without a version
    private final List<String> implemented = new ArrayList<>(); // the interfaces that it says it implements, without versions

    Indexed(CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> entry, StructureDefinition sd) {
      this.entry = entry;
      this.type = sd.getType();
      this.typeTail = Utilities.isAbsoluteUrl(type) ? sd.getTypeTail() : null;
      this.fhirNamespace = (sd.getUrl() != null && sd.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/")) || "true".equals(sd.getUserString(UserDataNames.loader_custom_resource));
      this.kind = sd.getKind();
      this.url = sd.getUrl();
      this.name = sd.getName();
      this.isAbstract = sd.getAbstract();
      this.specialization = sd.getDerivation() == TypeDerivationRule.SPECIALIZATION;
      this.urlsPatched = sd.hasUserData(UserDataNames.loader_urls_patched);
      this.base = sd.hasBaseDefinition() ? sd.getBaseDefinitionNoVersion() : null;
      for (Extension ext : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_RESOURCE_IMPLEMENTS)) {
        String v = ext.hasValue() ? ext.getValue().primitiveValue() : null;
        if (v != null) {
          this.implemented.add(v.contains("|") ? v.substring(0, v.indexOf("|")) : v);
        }
      }
    }

    @Override
    public String toString() {
      return entry.toString();
    }
  }

  /** everything the type manager knows. Never changed once it's made */
  private static class State {
    private static final State EMPTY = new State(new ArrayList<>());

    private final List<Indexed> all;
    private final Map<String, List<Indexed>> typeDefinitions = new HashMap<>();
    private final Map<String, List<Indexed>> fhirTypeDefinitions = new HashMap<>();
    private final Set<String> primitiveNames = new HashSet<>();
    private final Set<String> dataTypeNames = new HashSet<>();
    // what's worked out from the above when it's first asked for. It's the same whoever works it out, so if two threads
    // do, it doesn't matter which one's is kept
    private volatile Derived derived;

    private Derived derived() {
      Derived d = derived;
      if (d == null) {
        d = new Derived(all);
        derived = d;
      }
      return d;
    }

    State(List<Indexed> all) {
      this.all = all;
      for (Indexed ix : all) {
        typeDefinitions.computeIfAbsent(ix.type, k -> new ArrayList<>()).add(ix);
        if (ix.fhirNamespace) {
          fhirTypeDefinitions.computeIfAbsent(ix.type, k -> new ArrayList<>()).add(ix);
        }
        if (ix.typeTail != null) {
          typeDefinitions.computeIfAbsent(ix.typeTail, k -> new ArrayList<>()).add(ix);
        }
        if (ix.kind == StructureDefinitionKind.PRIMITIVETYPE) {
          primitiveNames.add(ix.type);
        } else if (ix.kind == StructureDefinitionKind.COMPLEXTYPE) {
          dataTypeNames.add(ix.type);
        }
      }
    }

    /** this, with one more. Only the lists the new one goes in are copied */
    private State(State other, Indexed ix) {
      this.all = new ArrayList<>(other.all.size() + 1);
      this.all.addAll(other.all);
      this.all.add(ix);
      this.typeDefinitions.putAll(other.typeDefinitions);
      this.fhirTypeDefinitions.putAll(other.fhirTypeDefinitions);
      this.primitiveNames.addAll(other.primitiveNames);
      this.dataTypeNames.addAll(other.dataTypeNames);
      add(typeDefinitions, ix.type, ix);
      if (ix.fhirNamespace) {
        add(fhirTypeDefinitions, ix.type, ix);
      }
      if (ix.typeTail != null) {
        add(typeDefinitions, ix.typeTail, ix);
      }
      if (ix.kind == StructureDefinitionKind.PRIMITIVETYPE) {
        primitiveNames.add(ix.type);
      } else if (ix.kind == StructureDefinitionKind.COMPLEXTYPE) {
        dataTypeNames.add(ix.type);
      }
    }

    private static void add(Map<String, List<Indexed>> map, String key, Indexed ix) {
      List<Indexed> old = map.get(key);
      List<Indexed> list = new ArrayList<>(old == null ? 1 : old.size() + 1);
      if (old != null) {
        list.addAll(old);
      }
      list.add(ix);
      map.put(key, list);
    }
  }

  /** the answers about resource types that come from looking at all the definitions. Never changed once it's made */
  private static class Derived {
    private final List<String> resourceNames;
    private final Set<String> resourceNameSet;
    private final Set<String> concreteResourceTypes;
    private final List<String> concreteResourceNames;
    private final Map<String, Indexed> byUrl = new HashMap<>();
    // filled in as it's asked: the answer for a type is the same whoever works it out
    private final Map<String, Boolean> canonical = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile List<String> canonicalResourceNames;
    private final Map<String, Boolean> metadata = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile List<String> metadataResourceNames;

    Derived(List<Indexed> all) {
      Set<String> names = new HashSet<>();
      Set<String> concrete = new HashSet<>();
      for (Indexed ix : all) {
        if (ix.url != null) {
          byUrl.put(ix.url, ix);
        }
        if (ix.kind == StructureDefinitionKind.RESOURCE && ix.specialization) {
          if (!ix.urlsPatched && ix.name != null) {
            names.add(ix.name);
          }
          if (!ix.isAbstract) {
            concrete.add(ix.type);
          }
        }
      }
      resourceNames = Collections.unmodifiableList(Utilities.sorted(names));
      resourceNameSet = Collections.unmodifiableSet(names);
      concreteResourceTypes = Collections.unmodifiableSet(concrete);
      concreteResourceNames = Collections.unmodifiableList(Utilities.sorted(concrete));
    }
  }

  private static final String FHIR_SD_ROOT = "http://hl7.org/fhir/StructureDefinition/";
  private static final String CANONICAL_RESOURCE = "CanonicalResource";
  private static final String METADATA_RESOURCE = "MetadataResource";

  private final CanonicalResourceManager<StructureDefinition> structures;
  private final Supplier<String> fhirVersion;
  private volatile State state = State.EMPTY;

  public TypeManager(CanonicalResourceManager<StructureDefinition> structures) {
    this(structures, null);
  }

  /**
   * @param fhirVersion gives the version of FHIR that the definitions are for, when it's known (it's asked each time
   *   it's wanted). It matters for isCanonicalResource(). May be null
   */
  public TypeManager(CanonicalResourceManager<StructureDefinition> structures, Supplier<String> fhirVersion) {
    super();
    this.structures = structures;
    this.fhirVersion = fhirVersion;
    // the manager says what is added to it and what leaves it, whatever the reason: that's all this goes by
    structures.setChangeListener(this::changed);
    reload();
  }

  /**
   * Starts again from everything that is registered in the manager
   */
  public synchronized void reload() {
    List<Indexed> all = new ArrayList<>();
    for (CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr : structures.entries()) {
      Indexed ix = index(cr);
      if (ix != null) {
        all.add(ix);
      }
    }
    state = new State(all);
  }

  protected Iterable<String> getTypeNames() {
    return Collections.unmodifiableSet(state.typeDefinitions.keySet());
  }

  /**
   * what to index an entry as, or null if it doesn't define a type. An entry that the package index says is a
   * constraint is not loaded to find that out
   */
  private Indexed index(CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr) {
    if ("constraint".equals(cr.getDerivation())) {
      return null;
    }
    StructureDefinition sd = cr.getResource();
    if (sd.getDerivation() == TypeDerivationRule.CONSTRAINT || (sd.getSourcePackage() != null && sd.getSourcePackage().isExamplesPackage())) {
      return null;
    }
    return new Indexed(cr, sd);
  }

  /**
   * What the manager holds has changed (see CanonicalResourceManager.ChangeListener). The entries that have left are
   * taken out, and the ones that were added - or whose definition was replaced, which may say something else - are
   * indexed as they are now, all in one step: a definition that took the place of another is never missing in between
   */
  private synchronized void changed(List<CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition>> added,
                                    List<CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition>> dropped) {
    State current = state;
    Set<Object> out = Collections.newSetFromMap(new IdentityHashMap<>());
    out.addAll(dropped);
    out.addAll(added);
    boolean known = false;
    for (Indexed ix : current.all) {
      if (out.contains(ix.entry)) {
        known = true;
        break;
      }
    }
    List<Indexed> indexed = new ArrayList<>();
    for (CanonicalResourceManager<StructureDefinition>.CachedCanonicalResource<StructureDefinition> cr : added) {
      Indexed ix = index(cr);
      if (ix != null) {
        indexed.add(ix);
      }
    }
    if (!known && indexed.size() == 1) {
      state = new State(current, indexed.get(0)); // the usual case: one more
    } else if (known || !indexed.isEmpty()) {
      List<Indexed> all = new ArrayList<>();
      for (Indexed ix : current.all) {
        if (!out.contains(ix.entry)) {
          all.add(ix);
        }
      }
      all.addAll(indexed);
      state = new State(all);
    }
  }

  public List<StructureDefinition> getDefinitions(String typeName) {
    List<StructureDefinition> list = new ArrayList<>();
    List<Indexed> defined = state.typeDefinitions.get(typeName);
    if (defined != null) {
      for (Indexed ix : defined) {
        StructureDefinition sd = ix.entry.getResource();
        if (!list.contains(sd)) {
          list.add(sd);
        }
      }
    }
    return list;
  }

  public StructureDefinition fetchTypeDefinition(String typeName) {
    if (typeName == null) {
      // no name, no type. (Definitions that have no type - Definition, Event and Request in STU3 - are indexed under null)
      return null;
    }
    State current = state;
    List<Indexed> types = current.typeDefinitions.get(typeName);
    if (types == null) {
      return null; // throw new FHIRException("Unresolved type "+typeName+" (0)");
    } else if (types.size() == 1) {
      return types.get(0).entry.getResource();
    } else {
      types = current.fhirTypeDefinitions.get(typeName);
      if (types == null) {
        return null;
      } else if (types.size() == 1) {
        return types.get(0).entry.getResource();
      } else {
        // More than one definition in the FHIR namespace for this type name. This happens when an
        // additional/incubator module (loaded as a "master" package) overrides a base-specification
        // resource: the base and the override share the same canonical URL but differ by version.
        // Prefer the master (overriding) definition - exactly as a version-less canonical lookup
        // does - rather than treating this as a genuine ambiguity.
        StructureDefinition master = pickMasterDefinition(types);
        if (master != null) {
          return master;
        }
        throw new FHIRException("Ambiguous type "+typeName+" ("+types.toString()+") (contact Grahame Grieve for investigation)");
      }
    }
  }

  /**
   * When a type name resolves to more than one definition in the FHIR namespace, decide whether the
   * collision is really an incubator override (a base resource plus a "master" definition that
   * overrides it, sharing the canonical URL) rather than a true ambiguity. If every candidate agrees
   * on the same master-preferred, version-less resolution and that resolution is one of the
   * candidates, it is returned; otherwise null (a genuine ambiguity, left for the caller to report).
   */
  private StructureDefinition pickMasterDefinition(List<Indexed> types) {
    StructureDefinition master = null;
    for (Indexed ix : types) {
      StructureDefinition m = structures.get(ix.entry.getUrl()); // master-aware, version-less resolution
      if (m == null) {
        return null;
      } else if (master == null) {
        master = m;
      } else if (!master.getUrl().equals(m.getUrl()) || !Objects.equals(master.getVersion(), m.getVersion())) {
        return null;
      }
    }
    if (master != null) {
      for (Indexed ix : types) {
        if (master.getUrl().equals(ix.entry.getUrl()) && Objects.equals(master.getVersion(), ix.entry.getVersion())) {
          return ix.entry.getResource();
        }
      }
    }
    return null;
  }

  public boolean isPrimitive(String type) {
    if (state.primitiveNames.contains(type) || Utilities.existsInList(type, "boolean", "integer", "integer64", "string", "decimal", "uri", "base64Binary", "instant", "date", "dateTime", "time", "code", "oid", "id", "markdown", "unsignedInt", "positiveInt", "uuid", "xhtml", "url", "canonical")) {
      return true;
    } else {
      StructureDefinition sd = structures.get(type);
      return sd != null && sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE;
    }
  }

  @Override
  public boolean isDataType(String type) {
    if (state.dataTypeNames.contains(type) || Utilities.existsInList(type, "Address", "Age", "Annotation", "Attachment", "CodeableConcept", "Coding", "ContactPoint", "Count", "Distance", "Duration", "HumanName", "Identifier", "Money", "Period", "Quantity", "Range", "Ratio", "Reference", "SampledData", "Signature", "Timing", 
        "ContactDetail", "Contributor", "DataRequirement", "Expression", "ParameterDefinition", "RelatedArtifact", "TriggerDefinition", "UsageContext")) {
      return true;
    } else {
      StructureDefinition sd = structures.get(type);
      return sd != null && sd.getKind() == StructureDefinitionKind.COMPLEXTYPE;      
    }
  }

  // -- IContextTypeServices ---------------------------------------------------------------------------

  @Override
  public boolean isPrimitiveType(String type) {
    return isPrimitive(type);
  }

  /**
   * @return the names of the resources that are defined (sorted alphabetically)
   */
  @Override
  public List<String> getResourceNames() {
    return state.derived().resourceNames;
  }

  @Override
  public Set<String> getResourceNamesAsSet() {
    return state.derived().resourceNameSet;
  }

  @Override
  public List<String> getConcreteResourceNames() {
    return state.derived().concreteResourceNames;
  }

  @Override
  public Set<String> getConcreteResourceNamesAsSet() {
    return state.derived().concreteResourceTypes;
  }

  @Override
  public boolean isResource(String type) {
    if (type == null) {
      return false;
    }
    Derived d = state.derived();
    if (d.concreteResourceTypes.contains(type)) {
      return true;
    }
    // the abstract ones, which are only the ones the specification defines. Constraints aren't indexed at all
    Indexed ix = d.byUrl.get(FHIR_SD_ROOT + type);
    return ix != null && ix.kind == StructureDefinitionKind.RESOURCE;
  }

  @Override
  public boolean isCanonicalResource(String type) {
    if (type == null) {
      return false;
    }
    State current = state;
    Derived d = current.derived();
    Boolean res = d.canonical.get(type);
    if (res == null) {
      Indexed ix = definitionFor(current, type);
      String version = fhirVersion == null ? null : fhirVersion.get();
      res = ix != null && implementsInterface(d, ix, CANONICAL_RESOURCE, new HashSet<>());
      if (!res && version != null && (ix == null || !VersionUtilities.isR5Plus(version))) {
        res = VersionUtilities.getCanonicalResourceNames(version).contains(type);
      }
      if (ix != null) {
        d.canonical.put(type, res);
      }
    }
    return res;
  }

  /** the definition of the type, for looking at what was indexed: the one in the FHIR namespace, if there's a choice */
  private Indexed definitionFor(State current, String type) {
    List<Indexed> types = current.typeDefinitions.get(type);
    if (types == null || types.isEmpty()) {
      return null;
    } else if (types.size() == 1) {
      return types.get(0);
    }
    List<Indexed> fhir = current.fhirTypeDefinitions.get(type);
    return fhir == null || fhir.isEmpty() ? types.get(0) : fhir.get(0);
  }

  /**
   * whether the type is the interface, is based on it, or says that it implements it (directly, or through
   * another interface that it implements: MetadataResource implements CanonicalResource)
   */
  private boolean implementsInterface(Derived d, Indexed ix, String name, Set<String> visited) {
    while (ix != null && visited.add(ix.url)) {
      if (name.equals(ix.type)) {
        return true;
      }
      for (String implemented : ix.implemented) {
        if ((FHIR_SD_ROOT + name).equals(implemented) || implementsInterface(d, d.byUrl.get(implemented), name, visited)) {
          return true;
        }
      }
      ix = ix.base == null ? null : d.byUrl.get(ix.base);
    }
    return false;
  }

  @Override
  public List<String> getCanonicalResourceNames() {
    State current = state;
    Derived d = current.derived();
    List<String> list = d.canonicalResourceNames;
    if (list == null) {
      Set<String> names = new HashSet<>();
      for (Indexed ix : current.all) {
        if (ix.kind == StructureDefinitionKind.RESOURCE && !ix.isAbstract && isCanonicalResource(ix.type)) {
          names.add(ix.type);
        }
      }
      list = Collections.unmodifiableList(Utilities.sorted(names));
      d.canonicalResourceNames = list;
    }
    return list;
  }

  @Override
  public boolean isMetadataResource(String type) {
    if (type == null) {
      return false;
    }
    State current = state;
    Derived d = current.derived();
    Boolean res = d.metadata.get(type);
    if (res == null) {
      Indexed ix = definitionFor(current, type);
      String version = fhirVersion == null ? null : fhirVersion.get();
      res = ix != null && implementsInterface(d, ix, METADATA_RESOURCE, new HashSet<>());
      if (!res && version != null && (ix == null || !VersionUtilities.isR5Plus(version))) {
        res = VersionUtilities.getMetadataResourceNames(version).contains(type);
      }
      if (ix != null) {
        d.metadata.put(type, res);
      }
    }
    return res;
  }

  @Override
  public List<String> getMetadataResourceNames() {
    State current = state;
    Derived d = current.derived();
    List<String> list = d.metadataResourceNames;
    if (list == null) {
      Set<String> names = new HashSet<>();
      for (Indexed ix : current.all) {
        if (ix.kind == StructureDefinitionKind.RESOURCE && !ix.isAbstract && isMetadataResource(ix.type)) {
          names.add(ix.type);
        }
      }
      list = Collections.unmodifiableList(Utilities.sorted(names));
      d.metadataResourceNames = list;
    }
    return list;
  }

  /**
   * Called when the context unloads. Like the manager it indexes (see CanonicalResourceManager.unload()), it lets go
   * of nothing: the types can still be found
   */
  public synchronized void unload() {
    structures.unload();
  }

}
