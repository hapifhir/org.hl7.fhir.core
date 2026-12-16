package org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N;

import org.hl7.fhir.convertors.conv43_N.datatypes43_N.Utilities43_N;
import java.util.Arrays;
import java.util.List;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Factory;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.utilities.Utilities;

/**
 * R4B copy of {@link org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.CrossVersionDatatype40_N}.
 * <p>
 * Represents an R6 datatype that R4B doesn't have (e.g. Availability, CodeableReference, VirtualServiceDetail)
 * as an R4B complex extension, and back again, generically, using the R6 model's property lists:
 * <ul>
 *   <li>each element of the datatype becomes a sub-extension whose url is the element name</li>
 *   <li>an element whose type R4B has goes in that sub-extension's value[x]</li>
 *   <li>an element whose type R4B doesn't have (incl. backbone elements) becomes a nested complex
 *       sub-extension, recursively. If it's a choice element, the url is the type-suffixed name
 *       (e.g. valueAvailability), since the type is otherwise unknown on the way back</li>
 *   <li>the datatype's own extensions are carried as sub-extensions with their own (absolute) urls</li>
 * </ul>
 * The caller provides the cross-version extension URL, and knows the R6 type on the way back
 */
public class CrossVersionDatatype43_N {

  // R4B types that Type43_N doesn't convert from R6, so they're carried as complex extensions, as R4 does
  private static final List<String> NOT_CONVERTED = Arrays.asList("CodeableReference", "RatioRange");

  /**
   * @return true if R4B has a type by this name, so the value can be converted directly
   */
  public static boolean isR4BType(Base value) {
    if (!(value instanceof org.hl7.fhir.model.core.DataType)) {
      return false; // a resource (R4B has the type name, but not as a datatype an extension can hold)
    }
    String t = value.fhirType();
    if (t == null || t.contains(".")) {
      return false; // backbone element
    }
    if (NOT_CONVERTED.contains(t)) {
      return false; // R4B has it, but Type43_N doesn't convert it from R6
    }
    return Utilities43_N.canHoldR4B(new org.hl7.fhir.r4b.model.Enumeration<>(new org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypesEnumFactory()), t);
  }

  // the sub-extension that holds an element's modifier extensions
  private static final String MODIFIER = "modifierExtension";

  private static void addModifierExtension(Base tgt, org.hl7.fhir.model.core.Extension ext) throws FHIRException {
    if (tgt instanceof org.hl7.fhir.model.core.BackboneElement)
      ((org.hl7.fhir.model.core.BackboneElement) tgt).addModifierExtension(ext);
    else if (tgt instanceof org.hl7.fhir.model.core.BackboneType)
      ((org.hl7.fhir.model.core.BackboneType) tgt).addModifierExtension(ext);
    else if (tgt instanceof org.hl7.fhir.model.core.DomainResource)
      ((org.hl7.fhir.model.core.DomainResource) tgt).addModifierExtension(ext);
    else
      throw new FHIRException("A modifier extension on " + tgt.fhirType() + ", which can't have one");
  }

  private static void addModifierExtension(org.hl7.fhir.r4b.model.Base tgt, org.hl7.fhir.r4b.model.Extension ext) throws FHIRException {
    if (tgt instanceof org.hl7.fhir.r4b.model.BackboneElement)
      ((org.hl7.fhir.r4b.model.BackboneElement) tgt).addModifierExtension(ext);
    else if (tgt instanceof org.hl7.fhir.r4b.model.BackboneType)
      ((org.hl7.fhir.r4b.model.BackboneType) tgt).addModifierExtension(ext);
    else if (tgt instanceof org.hl7.fhir.r4b.model.DomainResource)
      ((org.hl7.fhir.r4b.model.DomainResource) tgt).addModifierExtension(ext);
    else
      throw new FHIRException("A modifier extension on " + tgt.fhirType() + ", which can't have one");
  }

  public static org.hl7.fhir.r4b.model.Extension convertToExtension(String url, Base src) throws FHIRException {
    org.hl7.fhir.r4b.model.Extension tgt = new org.hl7.fhir.r4b.model.Extension(url);
    populateExtension(src, tgt);
    return tgt;
  }

  /**
   * add the content of src to tgt as sub-extensions
   */
  public static void populateExtension(Base src, org.hl7.fhir.r4b.model.Extension tgt) throws FHIRException {
    if (src instanceof org.hl7.fhir.model.core.Element && ((org.hl7.fhir.model.core.Element) src).hasId() && !tgt.hasId()) {
      tgt.setId(((org.hl7.fhir.model.core.Element) src).getId());
    }
    for (Property p : src.getChildren()) {
      String name = p.getName();
      if ("id".equals(name)) {
        continue;
      }
      boolean choice = name.endsWith("[x]");
      if (choice) {
        name = name.substring(0, name.length() - 3);
      }
      for (Base v : p.getValues()) {
        if ("modifierExtension".equals(name)) {
          // kept apart (in a modifierExtension sub-extension), so it comes back as a modifier extension
          tgt.addExtension().setUrl(MODIFIER).addExtension(Extension43_N.convertExtension((org.hl7.fhir.model.core.Extension) v));
        } else if ("extension".equals(name)) {
          tgt.addExtension(Extension43_N.convertExtension((org.hl7.fhir.model.core.Extension) v));
        } else if (v instanceof org.hl7.fhir.model.core.Enumeration) {
          // R4B has code, but the R6 Enumeration isn't a CodeType
          org.hl7.fhir.r4b.model.CodeType code = new org.hl7.fhir.r4b.model.CodeType(v.primitiveValue());
          ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement((org.hl7.fhir.model.core.Element) v, code);
          tgt.addExtension(name, code);
        } else if (v instanceof org.hl7.fhir.model.core.Resource) {
          throw new FHIRException("Unable to carry the resource in " + src.fhirType() + "." + name + " in an R4B extension");
        } else if (isR4BType(v)) {
          tgt.addExtension(name, ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType((org.hl7.fhir.model.core.DataType) v));
        } else if (v.isPrimitive()) {
          // a primitive type R4B doesn't have (integer64): carried as a string
          org.hl7.fhir.r4b.model.StringType str = new org.hl7.fhir.r4b.model.StringType(v.primitiveValue());
          ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement((org.hl7.fhir.model.core.Element) v, str);
          tgt.addExtension(choice ? name + Utilities.capitalize(v.fhirType()) : name, str);
        } else {
          org.hl7.fhir.r4b.model.Extension sub = tgt.addExtension().setUrl(choice ? name + Utilities.capitalize(v.fhirType()) : name);
          populateExtension(v, sub);
        }
      }
    }
  }

  /**
   * @param type - the R6 type, which the caller knows from the element definition (or from the original-datatype extension)
   */
  public static org.hl7.fhir.model.core.DataType convertFromExtension(org.hl7.fhir.r4b.model.Extension src, String type, String... urlsToIgnore) throws FHIRException {
    org.hl7.fhir.model.core.DataType tgt = new Factory().create(type);
    populateDatatype(src, tgt, urlsToIgnore);
    return tgt;
  }

  /**
   * fill tgt from the sub-extensions of src (the reverse of populateExtension)
   */
  /**
   * tgt.addChild(name), except that the R6 classes refuse addChild for some backbone elements
   * ("Cannot call addChild on an abstract type"), so this falls back to makeProperty, which adds to a list
   * or makes the singleton
   */
  public static Base addChild(Base tgt, String name) throws FHIRException {
    try {
      return tgt.addChild(name);
    } catch (FHIRException e) {
      return tgt.makeProperty(name);
    }
  }

  // the choice element of tgt that url is [choice][Type] for, if there is one
  private static Property choiceProperty(Base tgt, String url) {
    for (Property p : tgt.getChildren()) {
      String n = p.getName();
      if (n.endsWith("[x]") && url.startsWith(n.substring(0, n.length() - 3)) && url.length() > n.length() - 3
          && Character.isUpperCase(url.charAt(n.length() - 3)))
        return p;
    }
    return null;
  }

  // the value as the type, if the type is a primitive R4B doesn't have (so the value is a string)
  private static org.hl7.fhir.model.core.DataType choiceValue(String type, org.hl7.fhir.model.core.DataType v) {
    type = Character.toLowerCase(type.charAt(0)) + type.substring(1);
    if (v instanceof org.hl7.fhir.model.core.StringType && !type.equals("string")) {
      try {
        org.hl7.fhir.model.core.DataType t = (org.hl7.fhir.model.core.DataType) org.hl7.fhir.model.core.ResourceFactory.createType(type);
        if (t instanceof org.hl7.fhir.model.core.PrimitiveType) {
          ((org.hl7.fhir.model.core.PrimitiveType<?>) t).setValueAsString(v.primitiveValue());
          // and the string's id and extensions
          if (v.hasId())
            t.setId(v.getId());
          t.getExtension().addAll(v.getExtension());
          return t;
        }
      } catch (Exception e) {
        // not a type
      }
    }
    return v;
  }

  public static void populateDatatype(org.hl7.fhir.r4b.model.Extension src, Base tgt, String... urlsToIgnore) throws FHIRException {
    List<String> ignore = Arrays.asList(urlsToIgnore);
    if (src.hasId() && tgt instanceof org.hl7.fhir.model.core.Element) {
      ((org.hl7.fhir.model.core.Element) tgt).setId(src.getId());
    }
    for (org.hl7.fhir.r4b.model.Extension sub : src.getExtension()) {
      String url = sub.getUrl();
      if (url == null || ignore.contains(url)) {
        continue;
      }
      if (Utilities.isAbsoluteUrl(url)) {
        ((org.hl7.fhir.model.core.Element) tgt).addExtension(Extension43_N.convertExtension(sub));
      } else if (MODIFIER.equals(url)) {
        for (org.hl7.fhir.r4b.model.Extension m : sub.getExtension())
          addModifierExtension(tgt, Extension43_N.convertExtension(m));
      } else if (sub.hasValue()) {
        org.hl7.fhir.model.core.DataType v = ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(sub.getValue());
        Property p = tgt.getChildByName(url);
        Property cp = p == null ? choiceProperty(tgt, url) : null;
        if (cp != null) {
          // [choice][Type], e.g. valueInteger64 - a primitive type R4B doesn't have is a string (see populateExtension)
          tgt.setProperty(cp.getName(), choiceValue(url.substring(cp.getName().length() - 3), v));
        } else
          tgt.setProperty(p == null ? url : p.getName(), v);
      } else {
        populateDatatype(sub, addChild(tgt, url));
      }
    }
  }

  // --- the other way: R4B elements that R6 doesn't have (e.g. PractitionerRole.availableTime) ---------------

  /**
   * R4B to R6, for an R4B element that R6 doesn't have: the element becomes a complex extension, with a sub-extension
   * per child element (using the R4B model's property list), recursively for backbone elements
   */
  public static org.hl7.fhir.model.core.Extension convertR4BElementToExtension(String url, org.hl7.fhir.r4b.model.Base src) throws FHIRException {
    org.hl7.fhir.model.core.Extension tgt = new org.hl7.fhir.model.core.Extension().setUrl(url);
    populateR6Extension(src, tgt);
    return tgt;
  }

  private static void populateR6Extension(org.hl7.fhir.r4b.model.Base src, org.hl7.fhir.model.core.Extension tgt) throws FHIRException {
    if (src instanceof org.hl7.fhir.r4b.model.Element && ((org.hl7.fhir.r4b.model.Element) src).hasId()) {
      tgt.setId(((org.hl7.fhir.r4b.model.Element) src).getId());
    }
    for (org.hl7.fhir.r4b.model.Property p : src.children()) {
      String name = p.getName();
      if ("id".equals(name)) {
        continue;
      }
      boolean choice = name.endsWith("[x]");
      if (choice) {
        name = name.substring(0, name.length() - 3);
      }
      for (org.hl7.fhir.r4b.model.Base v : p.getValues()) {
        if ("modifierExtension".equals(name)) {
          // kept apart (see populateExtension)
          org.hl7.fhir.model.core.Extension m = new org.hl7.fhir.model.core.Extension().setUrl(MODIFIER);
          m.addExtension(Extension43_N.convertExtension((org.hl7.fhir.r4b.model.Extension) v));
          tgt.addExtension(m);
        } else if ("extension".equals(name)) {
          tgt.addExtension(Extension43_N.convertExtension((org.hl7.fhir.r4b.model.Extension) v));
        } else if (v instanceof org.hl7.fhir.r4b.model.Enumeration) {
          org.hl7.fhir.model.core.CodeType code = new org.hl7.fhir.model.core.CodeType(v.primitiveValue());
          ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement((org.hl7.fhir.r4b.model.Element) v, code);
          tgt.addExtension(name, code);
        } else if (v instanceof org.hl7.fhir.r4b.model.DataType && !v.fhirType().contains(".")) {
          tgt.addExtension(name, ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType((org.hl7.fhir.r4b.model.DataType) v));
        } else {
          org.hl7.fhir.model.core.Extension sub = new org.hl7.fhir.model.core.Extension().setUrl(choice ? name + Utilities.capitalize(v.fhirType()) : name);
          populateR6Extension(v, sub);
          tgt.addExtension(sub);
        }
      }
    }
  }

  /**
   * R6 to R4B: fill the R4B element tgt from an extension made by convertR4BElementToExtension
   */
  public static void populateR4BElement(org.hl7.fhir.model.core.Extension src, org.hl7.fhir.r4b.model.Base tgt) throws FHIRException {
    if (src.hasId() && tgt instanceof org.hl7.fhir.r4b.model.Element) {
      ((org.hl7.fhir.r4b.model.Element) tgt).setId(src.getId());
    }
    for (org.hl7.fhir.model.core.Extension sub : src.getExtensionList()) {
      String url = sub.getUrl();
      if (url == null) {
        continue;
      }
      if (Utilities.isAbsoluteUrl(url)) {
        ((org.hl7.fhir.r4b.model.Element) tgt).addExtension(Extension43_N.convertExtension(sub));
      } else if (MODIFIER.equals(url)) {
        for (org.hl7.fhir.model.core.Extension m : sub.getExtensionList())
          addModifierExtension(tgt, Extension43_N.convertExtension(m));
      } else if (sub.hasValue()) {
        tgt.setProperty(r4bPropertyName(tgt, url), ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(sub.getValue()));
      } else {
        populateR4BElement(sub, tgt.addChild(url));
      }
    }
  }

  private static String r4bPropertyName(org.hl7.fhir.r4b.model.Base tgt, String name) {
    for (org.hl7.fhir.r4b.model.Property p : tgt.children()) {
      if (p.getName().equals(name) || p.getName().equals(name + "[x]")) {
        return p.getName();
      }
    }
    return name;
  }
}
