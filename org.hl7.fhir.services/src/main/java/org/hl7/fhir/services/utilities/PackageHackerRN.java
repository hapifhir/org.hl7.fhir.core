package org.hl7.fhir.services.utilities;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.ConstraintSeverity;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionConstraintComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.MarkdownType;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.UrlType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptReferenceComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Work arounds for problems in published packages that can't (practically) be fixed in the packages themselves.
 * All the hacks live here, so that there's one place to look:
 *
 * - fixRegisteredResource(proxy, packageInfo): when a resource is registered from a package (before it is loaded)
 * - fixLoadedResource(resource): when a resource is actually loaded from a package
 * - fixPackageResource(resource, packageInfo): both of the above, for a resource from a package that is loaded
 *   directly rather than lazily (SimpleWorkerContext.loadDefinitionItem)
 * - fixBindingDescriptions(context, md): when a binding description is rendered
 *
 * The R5 equivalent is org.hl7.fhir.r5.utils.PackageHackerR5
 *
 * These fixes are applied to everything loaded from a package, lazily (registerResourceFromPackage /
 * PackageResourceLoader) or not (SimpleWorkerContext.loadDefinitionItem with package information). Loose
 * files and zips loaded without package information don't get them. Code that loads definitions some
 * other way (e.g. HAPI) should call these methods itself.
 */
public class PackageHackerRN {

  private static final String DESIGNATION_USE = "http://hl7.org/fhir/ValueSet/designation-use";
  private static final String SNOMED_CT = ValueSetUtilities.CS_DISPLAY_USE_SYSTEM;
  private static final String ACCEPTABLE = ValueSetUtilities.CS_DISPLAY_USE_CODE;

  private static final String SIMPLE_QUANTITY = "http://hl7.org/fhir/StructureDefinition/SimpleQuantity";

  public static void fixRegisteredResource(CanonicalResourceProxy r, PackageInformation packageInfo) {
   if ("http://terminology.hl7.org/CodeSystem/v2-0391|2.6".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0391-2.6", "2.6");
   }
   if ("http://terminology.hl7.org/CodeSystem/v2-0391|2.4".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0391-2.4", "2.4");
   }
   if ("http://terminology.hl7.org/CodeSystem/v2-0360|2.7".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0360-2.7", "2.7");
   }

   if ("http://terminology.hl7.org/CodeSystem/v2-0006|2.1".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0006-2.1", "2.1");
   }

   if ("http://terminology.hl7.org/CodeSystem/v2-0360|2.7".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0360-2.7", "2.7");
   }

   if ("http://terminology.hl7.org/CodeSystem/v2-0006|2.4".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0006-2.4", "2.4");
   }

   if ("http://terminology.hl7.org/CodeSystem/v2-0360|2.3.1".equals(r.getUrl())) {
     r.hack("http://terminology.hl7.org/CodeSystem/v2-0360-2.3.1", "2.3.1");
   }

   if ("http://hl7.org/fhir/ValueSet/languages".equals(r.getUrl())) {
     r.getResource().setExperimental(false);
   }
   
   if ("http://hl7.org/fhir/StructureDefinition/iso21090-nullFlavor".equals(r.getUrl()) && "4.0.1".equals(r.getVersion())) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
       if (ed.hasBinding() && "http://terminology.hl7.org/ValueSet/v3-NullFlavor|4.0.1".equals(ed.getBinding().getValueSet())) {
         ed.getBinding().setValueSet("http://terminology.hl7.org/ValueSet/v3-NullFlavor");
       }
     }
     for (ElementDefinition ed : sd.getDifferential().getElementList()) {
       if (ed.hasBinding() && "http://terminology.hl7.org/ValueSet/v3-NullFlavor|4.0.1".equals(ed.getBinding().getValueSet())) {
         ed.getBinding().setValueSet("http://terminology.hl7.org/ValueSet/v3-NullFlavor");
       }
     }
   }
   if ("http://hl7.org/fhir/StructureDefinition/DeviceUseStatement".equals(r.getUrl()) && "4.0.1".equals(r.getVersion())) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
       if (ed.hasRequirements()) {
         ed.setRequirements(ed.getRequirements().replace("[http://hl7.org/fhir/StructureDefinition/bodySite](null.html)", "[http://hl7.org/fhir/StructureDefinition/bodySite](http://hl7.org/fhir/extension-bodysite.html)"));
       }
     }
     for (ElementDefinition ed : sd.getDifferential().getElementList()) {
       if (ed.hasRequirements()) {
         ed.setRequirements(ed.getRequirements().replace("[http://hl7.org/fhir/StructureDefinition/bodySite](null.html)", "[http://hl7.org/fhir/StructureDefinition/bodySite](http://hl7.org/fhir/extension-bodysite.html)"));
       }
     }
   }
   if ("http://hl7.org/fhir/StructureDefinition/ServiceRequest".equals(r.getUrl()) && "4.0.1".equals(r.getVersion())) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
       if (ed.hasBinding()) {
         if ("Codes for tests or services that can be carried out by a designated individual, organization or healthcare service.  For laboratory, LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred] and a valueset using LOINC Order codes is available [here](valueset-diagnostic-requests.html).".equals(ed.getBinding().getDescription())) {
           ed.getBinding().setDescription("Codes for tests or services that can be carried out by a designated individual, organization or healthcare service.  For laboratory, LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred].");
         }
       }
     }
     for (ElementDefinition ed : sd.getDifferential().getElementList()) {
       if (ed.hasBinding()) {
         if ("Codes for tests or services that can be carried out by a designated individual, organization or healthcare service.  For laboratory, LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred] and a valueset using LOINC Order codes is available [here](valueset-diagnostic-requests.html).".equals(ed.getBinding().getDescription())) {
           ed.getBinding().setDescription("Codes for tests or services that can be carried out by a designated individual, organization or healthcare service.  For laboratory, LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred].");
         }
       }
     }
   }
   if (r.getUrl() != null && r.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/") && "StructureDefinition".equals(r.getType()) && "4.0.1".equals(r.getVersion())) {
     // the R4 profile wrongly applies this value set to all types. Fixing it properly is too big a thing to do here, but we can at least back off the binding strength
     StructureDefinition sd = (StructureDefinition) r.getResource();
     if (sd.getType().equals("Observation") && ("http://hl7.org/fhir/StructureDefinition/vitalsigns".equals(sd.getUrl()) || "http://hl7.org/fhir/StructureDefinition/vitalsigns".equals(sd.getBaseDefinition()))) {
       for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
         if (ed.getPath().equals("Observation.component.value[x]") && ed.hasBinding() && "http://hl7.org/fhir/ValueSet/ucum-vitals-common|4.0.1".equals(ed.getBinding().getValueSet())) {
           ed.getBinding().setStrength(Enumerations.BindingStrength.EXTENSIBLE);
         }
       }
       for (ElementDefinition ed : sd.getDifferential().getElementList()) {
         if (ed.getPath().equals("Observation.component.value[x]") && ed.hasBinding() && "http://hl7.org/fhir/ValueSet/ucum-vitals-common|4.0.1".equals(ed.getBinding().getValueSet())) {
           ed.getBinding().setStrength(Enumerations.BindingStrength.EXTENSIBLE);
         }
       }
     }
   }
   // work around an r2b issue
   if (packageInfo.getId().equals("hl7.fhir.r2b.core") && r.getType().equals("StructureDefinition")) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
       if (ed.getPath().equals(sd.getType()+".id")) {
         ed.getBase().setMax("1");
       }
     }
   }
   
   // work around a r4 version of extension pack issue
   if (packageInfo.getId().equals("hl7.fhir.uv.extensions.r4") && r.getType().equals("StructureDefinition")) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
       if (ed.getTypeList().removeIf(tr -> Utilities.existsInList(tr.getCode(), "integer64", "CodeableReference", "RatioRange", "Availability", "ExtendedContactDetail"))) {
         // sd.setUserData(UserDataNames.fixed_by_loader, true);
         // don't need to track this (for now)
       }
     }
     for (ElementDefinition ed : sd.getDifferential().getElementList()) {
       if (ed.getTypeList().removeIf(tr -> Utilities.existsInList(tr.getCode(), "integer64", "CodeableReference", "RatioRange", "Availability", "ExtendedContactDetail"))) {
         // sd.setUserData(UserDataNames.fixed_by_loader, true);
         // don't need to track this (for now)
       }
     }
   }
   // quantity-confidenceInterval doesn't fix the url of its sub-extensions, so they don't identify an extension
   // (SNAPSHOT_EXTENSION_SLICE_UNIDENTIFIED). Fixed in the extensions source 2026-10-01 - remove this once all
   // the versions of hl7.fhir.uv.extensions in use have been republished
   if ("http://hl7.org/fhir/StructureDefinition/quantity-confidenceInterval".equals(r.getUrl()) && packageInfo != null && packageInfo.getId() != null && packageInfo.getId().startsWith("hl7.fhir.uv.extensions")) {
     StructureDefinition sd = (StructureDefinition) r.getResource();
     fixSubExtensionUrl(sd, "confidence");
     fixSubExtensionUrl(sd, "interval");
   }

   // pre-adopt FHIR-59812: textLink repeats on Narrative - one repetition per linked target (max 1 -> *).
   // Remove this once the extensions packages in use have been republished with the change
   if ("http://hl7.org/fhir/StructureDefinition/textLink".equals(r.getUrl()) && "StructureDefinition".equals(r.getType())) {
     fixRootMax((StructureDefinition) r.getResource(), "*");
   }

   if (r.hasUrl() && r.getUrl().contains("|")) {
     assert false;
   }
   
  }

  /**
   * set the max cardinality of the root element of the structure definition, in both the differential and the snapshot
   */
  static void fixRootMax(StructureDefinition sd, String max) {
    String root = sd.getType();
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      if (root.equals(ed.getPath())) {
        ed.setMax(max);
      }
    }
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (root.equals(ed.getPath())) {
        ed.setMax(max);
      }
    }
  }

  /**
   * make sure that the sub-extension slice Extension.extension:{name} fixes its url to {name}, in both the
   * differential (adding the url element if it's missing) and the snapshot
   */
  static void fixSubExtensionUrl(StructureDefinition sd, String name) {
    String sliceId = "Extension.extension:"+name;
    String urlId = sliceId+".url";
    List<ElementDefinition> diff = sd.getDifferential().getElementList();
    int slice = -1;
    ElementDefinition url = null;
    for (int i = 0; i < diff.size(); i++) {
      if (sliceId.equals(diff.get(i).getId())) {
        slice = i;
      }
      if (urlId.equals(diff.get(i).getId())) {
        url = diff.get(i);
      }
    }
    if (slice > -1) {
      if (url == null) {
        url = new ElementDefinition(sd.getModelContext(), "Extension.extension.url");
        url.setId(urlId);
        // straight after the slice. url comes after the slice's own extension element, but the sub-extensions
        // of quantity-confidenceInterval don't constrain that, so the next thing in the slice is value[x]
        diff.add(slice+1, url);
      }
      if (!url.hasFixed()) {
        url.setFixed(new UriType(name));
      }
    }
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (urlId.equals(ed.getId()) && !ed.hasFixed()) {
        ed.setFixed(new UriType(name));
      }
    }
  }

  /**
   * Applies all the package hacks - fixRegisteredResource, then fixLoadedResource - to a resource from a package
   * that has been loaded directly, rather than registered with a proxy and loaded on demand. That happens when
   * the package can't be lazy loaded, when lazy loading is turned off, or when the package index entry has no id
   */
  public static CanonicalResource fixPackageResource(CanonicalResource cr, PackageInformation packageInfo) {
    if (packageInfo != null) {
      CanonicalResourceProxy proxy = new CanonicalResourceProxy(cr.fhirType(), cr.getId(), cr.getUrl(), cr.getVersion(), null, null, null) {
        @Override
        public CanonicalResource loadResource() {
          return cr;
        }
      };
      proxy.setResource(cr);
      fixRegisteredResource(proxy, packageInfo);
      if (!Objects.equals(proxy.getUrl(), cr.getUrl()) || !Objects.equals(proxy.getVersion(), cr.getVersion())) {
        cr.setUrl(proxy.getUrl()).setVersion(proxy.getVersion());
      }
    }
    return fixLoadedResource(cr);
  }

  /**
   * Fixes content of a resource when it is loaded from a package (formerly R6Hacker)
   */
  public static CanonicalResource fixLoadedResource(CanonicalResource cr) {
    if (cr instanceof StructureDefinition) {
      StructureDefinition sd = (StructureDefinition) cr;
      for (ElementDefinition ed : sd.getDifferential().getElementList()) {
        fixLoadedElement(ed);
      }
      for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
        fixLoadedElement(ed);
        fixSimpleQuantity(ed);
      }
    }
    if (cr instanceof ValueSet && DESIGNATION_USE.equals(cr.getUrl())) {
      fixDesignationUse((ValueSet) cr);
    }
    return cr;
  }

  /**
   * The terminology committee decided that a value set's expansion gives the code system's display, when it differs
   * from the value set's display, as a designation with use SNOMED CT 900000000000549004 (Acceptable). Published versions
   * of designation-use (R4, R4B, R5) only list 900000000000003001 and 900000000000013009, so the extensible binding on
   * designation.use complains about it. Add it to the enumerated SNOMED CT include, if it's not already there
   */
  static void fixDesignationUse(ValueSet vs) {
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      if (SNOMED_CT.equals(inc.getSystem()) && !inc.hasVersion() && inc.hasConcept() && !inc.hasFilter() && !inc.hasValueSet()) {
        for (ConceptReferenceComponent c : inc.getConceptList()) {
          if (ACCEPTABLE.equals(c.getCode())) {
            return;
          }
        }
        inc.addConcept().setCode(ACCEPTABLE).setDisplay("Acceptable");
        return;
      }
    }
  }

  /**
   * Snapshots generated before the constraints on the root of a datatype profile were merged into the
   * element that references it (see TypeProfileRootMerger and the type-profile-constraints extension)
   * are missing those constraints. We can't regenerate old snapshots at load - that's far too expensive -
   * but the only datatype profile used in the core specifications is SimpleQuantity, and the only thing
   * its root adds over Quantity is sqty-1. So we fix that case here, cheaply, for every package (IG
   * snapshots built from the core definitions inherited the same gap), and mark the profile as fully
   * merged. Anything else stays unmarked, which means the constraints are assumed to be not merged.
   *
   * Only elements with a single type, Quantity, with a single profile, SimpleQuantity, are fixed - that
   * matches what the snapshot generator merges. Choice elements are left alone
   */
  private static void fixSimpleQuantity(ElementDefinition ed) {
    if (ed.getTypeList().size() != 1) {
      return;
    }
    TypeRefComponent t = ed.getTypeList().get(0);
    if (!"Quantity".equals(t.getCode()) || t.getProfileList().size() != 1) {
      return;
    }
    CanonicalType ct = t.getProfileList().get(0);
    String url = ct.getValue();
    if (url == null || !(url.equals(SIMPLE_QUANTITY) || url.startsWith(SIMPLE_QUANTITY+"|")) || ct.hasExtension(ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS)) {
      return;
    }
    boolean found = false;
    for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
      found = found || "sqty-1".equals(inv.getKey());
    }
    if (!found) {
      ElementDefinitionConstraintComponent inv = ed.addConstraint();
      inv.setKey("sqty-1");
      inv.setSeverity(ConstraintSeverity.ERROR);
      inv.setHuman("The comparator is not used on a SimpleQuantity");
      inv.setExpression("comparator.empty()");
      inv.setSource(SIMPLE_QUANTITY);
    }
    ct.addExtension(ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS, new CodeType("full"));
  }

  private static void fixLoadedElement(ElementDefinition ed) {
    if (ed.hasDefinition() && ed.getDefinition() != null) {
      ed.setDefinition(ed.getDefinition().replace("http://hl7.org/fhir/5.0.0-snapshot3/", "http://hl7.org/fhir/R5/"));
    }
    fixBuildBindingDefinition(ed);
    if (ed.hasBinding() && ed.getBinding().hasExtension(ExtensionDefinitions.EXT_BINDING_DEFINITION)) {
      Extension ext = ed.getBinding().getExtensionByUrl(ExtensionDefinitions.EXT_BINDING_DEFINITION);
      ext.setValue(new MarkdownType(ext.getValue().primitiveValue()));
    }
    fixResourceIdType(ed);
  }

  private static final String BUILD_BINDING_DEFINITION = "http://hl7.org/fhir/build/StructureDefinition/binding-definition";
  private static final String BUILD_DEFINITION = "http://hl7.org/fhir/build/StructureDefinition/definition";

  /**
   * The R4B build (hl7.fhir.r4b.core#4.3.0) gives binding definitions in two extensions that aren't defined anywhere:
   * build/.../binding-definition and build/.../definition. The defined extension is the tools one
   * (ExtensionDefinitions.EXT_BINDING_DEFINITION), so they're renamed to that. Snapshots in other packages that were
   * built on those definitions inherited them, so this is done for every package, not only the core one. If the
   * binding already has the tools extension, the build one is dropped
   */
  private static void fixBuildBindingDefinition(ElementDefinition ed) {
    if (!ed.hasBinding()) {
      return;
    }
    boolean hasTools = ed.getBinding().hasExtension(ExtensionDefinitions.EXT_BINDING_DEFINITION);
    Iterator<Extension> it = ed.getBinding().getExtensionList().iterator();
    while (it.hasNext()) {
      Extension ext = it.next();
      if (Utilities.existsInList(ext.getUrl(), BUILD_BINDING_DEFINITION, BUILD_DEFINITION)) {
        if (hasTools) {
          it.remove();
        } else {
          ext.setUrl(ExtensionDefinitions.EXT_BINDING_DEFINITION);
          hasTools = true;
        }
      }
    }
  }

  /**
   * In R6, Resource.id is an id and Element.id is a string, but the published definitions do not
   * say so consistently: in 6.0.0-ballot5, only 8 of the 124 resource StructureDefinitions (Bundle,
   * Composition, DiagnosticReport, FamilyMemberHistory, Observation, Parameters, Provenance, and
   * Resource itself) carry a fhir-type of 'id' on their id element. The other 116 - Patient, Task,
   * Device and so on - say 'string', even though their base is Resource.id, which says 'id'.
   * Element.id and the complex/primitive types are all 'string', which is correct
   * <p>
   * Anything that asks what type the id is therefore gets a different answer per resource, and, once
   * definitions from a package built against an earlier release are also in the context (where
   * Resource.id is 'id' everywhere), a different answer depending on which definition wins - which is
   * how the SQL-on-FHIR tests come to pass alone and fail in a full run
   * <p>
   * So force it here, at load, for every element based on Resource.id, regardless of what the
   * definition says. Remove this once the spec build emits it consistently
   * <p>
   * Only where the type is FHIRPath's System.String, which is how R4 and later publish it (and where the
   * fhir-type extension says what the FHIR type is). DSTU2 and STU3 give the type as 'id' itself, and are left
   * alone: that is the R4-and-later check the snapshot generator had, decided by the definition rather than by
   * the version of the package it came from
   */
  private static final String FHIRPATH_STRING = "http://hl7.org/fhirpath/System.String";

  private static void fixResourceIdType(ElementDefinition ed) {
    if (ed.hasBase() && "Resource.id".equals(ed.getBase().getPath()) && ed.getTypeList().size() == 1
        && FHIRPATH_STRING.equals(ed.getTypeFirstRep().getCode())) {
      ElementDefinition.TypeRefComponent t = ed.getTypeFirstRep();
      if (!"id".equals(t.getExtensionString(ExtensionDefinitions.EXT_FHIR_TYPE))) {
        t.removeExtension(ExtensionDefinitions.EXT_FHIR_TYPE);
        t.addExtension(ExtensionDefinitions.EXT_FHIR_TYPE, new UrlType("id"));
      }
    }
  }

  /**
   * Fixes up broken binding descriptions from past FHIR publications when they are rendered (formerly PublicationHacker).
   * All of them will be or are fixed in a later version, but fixing old versions is procedurally very difficult.
   */
  public static MarkdownType fixBindingDescriptions(IWorkerContext context, MarkdownType md) {
    MarkdownType ret = null;

    // ServiceRequest.code
    if (md.getValue().contains("LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred]")) {
      ret = md.copy(Base.COPY_NOTHING);
      ret.setValue(ret.getValue().replace("LOINC is  (preferred)[http://build.fhir.org/terminologies.html#preferred]", "LOINC is [preferred]("+Utilities.pathURL(VersionUtilities.getSpecUrl(context.getFHIRVersion()), "terminologies.html#preferred)")));
    }
    if (md.getValue().contains("[here](valueset-diagnostic-requests.html)")) {
      if (ret == null) {
        ret = md.copy(Base.COPY_NOTHING);
      }
      ret.setValue(ret.getValue().replace("[here](valueset-diagnostic-requests.html)", "here"));
    }
    return ret == null ? md : ret;
  }

}
