package org.hl7.fhir.services.utilities;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Things that are worked out from the structure definitions that a context holds, that the context doesn't offer
 * itself. They are all static: there's nothing to create, and nothing to keep, so there's nothing here that isn't
 * thread safe. What is worth remembering - the list of all the structure definitions - the context remembers (see
 * allStructures()), for as long as its definitions don't change.
 *
 * This is where what ContextUtilities did has gone (other than what the context does itself now: see
 * IWorkerContext.typeServices(), IWorkerContext.oidServices() and IWorkerContextManager.getSnapshotGenerator()).
 */
public final class StructureDefinitionUtilities {

  private StructureDefinitionUtilities() {
    // static only
  }

  /** the list that allStructures() works out, as the context stores it (see IWorkerContext.storeAnalysis()) */
  private static final class AllStructures {
    private final List<StructureDefinition> list;

    private AllStructures(List<StructureDefinition> list) {
      this.list = list;
    }
  }

  // -- questions that the context answers --------------------------------------
  //

  /**
   * @return whether the type is a data type: a primitive or a complex type that isn't a profile of one. Note that
   *   this isn't IWorkerContext.isDataType(), which is true for complex types only
   */
  public static boolean isDatatype(IWorkerContext context, String type) {
    StructureDefinition sd = context.fetchTypeDefinition(type);
    return sd != null && (sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE || sd.getKind() == StructureDefinitionKind.COMPLEXTYPE) && sd.getDerivation() == TypeDerivationRule.SPECIALIZATION;
  }

  /**
   * @return whether the type is abstract (false if the type isn't known)
   */
  public static boolean isAbstractType(IWorkerContext context, String typeName) {
    StructureDefinition sd = context.fetchTypeDefinition(typeName);
    return sd != null && sd.getAbstract();
  }

  /**
   * @return whether the type is DomainResource, or specializes it
   */
  public static boolean isDomainResource(IWorkerContext context, String typeName) {
    StructureDefinition sd = context.fetchTypeDefinition(typeName);
    while (sd != null) {
      if ("DomainResource".equals(sd.getType())) {
        return true;
      }
      sd = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()));
    }
    return false;
  }

  /**
   * @return the definition of the type, or if the context doesn't know it as a type, the one structure of that type
   *   (null if there are none, or more than one)
   */
  public static StructureDefinition findType(IWorkerContext context, String typeName) {
    StructureDefinition t = context.fetchTypeDefinition(typeName);
    if (t != null) {
      return t;
    }
    List<StructureDefinition> candidates = new ArrayList<>();
    for (StructureDefinition sd : context.fetchResourcesByType(StructureDefinition.class)) {
      if (typeName != null && typeName.equals(sd.getType())) { // some definitions have no type (Definition, Event and Request in STU3)
        candidates.add(sd);
      }
    }
    if (candidates.size() == 1) {
      return candidates.get(0);
    }
    return null;
  }

  /**
   * @return where the canonical resource with this url is published, if the context has it and knows (else null)
   */
  public static String getLinkForUrl(IWorkerContext context, String url) {
    if (url == null) {
      return null;
    }
    if (context.hasResource(CanonicalResource.class, url)) {
      CanonicalResource cr = context.fetchResource(CanonicalResource.class, url, VersionResolutionRules.defaultRule());
      return cr.getWebPath();
    }
    return null;
  }

  // -- the structure definitions ---------------------------------------------------

  /**
   * All the structure definitions that the context has, each once.
   *
   * The list is worked out once, and the context keeps it until its definitions change (it's stored as an analysis:
   * see IWorkerContext.storeAnalysis()), so asking again costs nothing, and every thread gets the same one. The list
   * can't be changed, and it doesn't change: something that needs the same list for a while - whatever is loaded in the
   * meantime - keeps the list it was given. Asking again after the definitions change gets a new list
   *
   * Generating snapshots is the context's business (see IWorkerContextManager.getSnapshotGenerator()): a context that's
   * been sealed has generated all the ones it can
   *
   * @return the list (don't change it: copy it to sort it)
   */
  public static List<StructureDefinition> allStructures(IWorkerContext context) {
    boolean store = context.canStoreAnalysis();
    if (store) {
      Object stored = context.retrieveAnalysis(AllStructures.class);
      if (stored instanceof AllStructures) {
        return ((AllStructures) stored).list;
      }
    }
    long version = context.getDefinitionsVersion();
    List<StructureDefinition> list = new ArrayList<>();
    Set<StructureDefinition> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    for (StructureDefinition sd : context.fetchResourcesByType(StructureDefinition.class)) {
      if (seen.add(sd)) {
        list.add(sd);
      }
    }
    list = Collections.unmodifiableList(list);
    if (store) {
      // not stored if the definitions changed while it was being worked out: it may not have what was added
      context.storeAnalysis(AllStructures.class, new AllStructures(list), version);
    }
    return list;
  }

  /**
   * @return the structure definitions that define a type (not profiles, and not logical models)
   */
  public static List<StructureDefinition> allBaseStructures(IWorkerContext context) {
    List<StructureDefinition> res = new ArrayList<>();
    for (StructureDefinition sd : allStructures(context)) {
      if (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION && sd.getKind() != StructureDefinitionKind.LOGICAL) {
        res.add(sd);
      }
    }
    return res;
  }

  /**
   * @return a list of the resource and type names defined for this version
   */
  public static List<String> getTypeNames(IWorkerContext context) {
    Set<String> result = new HashSet<String>();
    for (StructureDefinition sd : context.fetchSpecializations()) {
      if (sd.getKind() != StructureDefinitionKind.LOGICAL && sd.getDerivation() == TypeDerivationRule.SPECIALIZATION)
        result.add(sd.getName());
    }
    return Utilities.sorted(result);
  }

  /**
   * @return a set of the resource and type names defined for this version
   */
  public static Set<String> getTypeNameSet(IWorkerContext context) {
    Set<String> result = new HashSet<String>();
    for (StructureDefinition sd : context.fetchSpecializations()) {
      if (sd.getKind() != StructureDefinitionKind.LOGICAL && sd.getDerivation() == TypeDerivationRule.SPECIALIZATION &&
        VersionUtilities.versionMatches(context.getFHIRVersion(), sd.getFhirVersion().toCode())) {
        result.add(sd.getName());
      }
    }
    return result;
  }

  /**
   * @return the structure definition that says it has this name in JSON (the json-name extension on its root
   *   element), or null
   */
  public static StructureDefinition fetchByJsonName(IWorkerContext context, String key) {
    for (StructureDefinition sd : allStructures(context)) {
      // not getElementFirstRep() when there is no snapshot: it would add an empty element to the definition
      ElementDefinition ed = sd.hasSnapshot() && sd.getSnapshot().hasElement() ? sd.getSnapshot().getElementFirstRep() : null;
      if (/*sd.getKind() == StructureDefinitionKind.LOGICAL && */
        // this is turned off because it's valid to use a FHIR type directly in
        // an extension of this kind, and that can't be a logical model. Any profile on
        // a type is acceptable as long as it has the json name on it
        ed != null && ed.hasExtension(ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED) &&
          key.equals(ExtensionUtilities.readStringExtension(ed, ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED))) {
        return sd;
      }
    }
    return null;
  }

  /**
   * @return the structure definition that has an identifier with this value, or null
   */
  public static StructureDefinition fetchProfileByIdentifier(IWorkerContext context, String tid) {
    for (StructureDefinition sd : allStructures(context)) {
      for (Identifier ii : sd.getIdentifierList()) {
        if (tid.equals(ii.getValue())) {
          return sd;
        }
      }
    }
    return null;
  }

  /**
   * @return the resources of the type that have an identifier with this value
   */
  public static <T extends Resource> List<T> fetchByIdentifier(IWorkerContext context, Class<T> class_, String system) {
    List<T> list = new ArrayList<>();
    for (T t : context.fetchResourcesByType(class_)) {
      if (t instanceof CanonicalResource) {
        CanonicalResource cr = (CanonicalResource) t;
        for (Identifier id : cr.getIdentifierList()) {
          if (system.equals(id.getValue())) {
            list.add(t);
          }
        }
      }
    }
    return list;
  }

  /**
   * @return the structure definition with this name, or null
   * @throws FHIRException if there's more than one
   */
  public static StructureDefinition fetchStructureByName(IWorkerContext context, String name) {
    StructureDefinition sd = null;
    for (StructureDefinition t : allStructures(context)) {
      if (name.equals(t.getName())) {
        if (sd == null) {
          sd = t;
        } else {
          throw new FHIRException("Duplicate Structure name " + name + ": found both " + t.getVersionedUrl() + " and " + sd.getVersionedUrl());
        }
      }
    }
    return sd;
  }
}
