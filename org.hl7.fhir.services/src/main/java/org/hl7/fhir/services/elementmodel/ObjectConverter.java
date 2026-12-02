package org.hl7.fhir.services.elementmodel;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
    
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
 */

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Factory;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.model.core.Enumerations.QuantityComparator;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;


public class ObjectConverter  {

  private IWorkerContext context;
  private ProfileUtilities profileUtilities;

  public ObjectConverter(IWorkerContext context) {
    this.context = context;
  }

  /**
   * use this constructor when there's a ProfileUtilities at hand - it's only needed to convert data types, and
   * creating one is not free
   */
  public ObjectConverter(IWorkerContext context, ProfileUtilities profileUtilities) {
    this.context = context;
    this.profileUtilities = profileUtilities;
  }

  private ProfileUtilities getProfileUtilities() {
    if (profileUtilities == null) {
      profileUtilities = new ProfileUtilities(context, null, null);
    }
    return profileUtilities;
  }


  public Element convert(Resource ig) throws IOException, FHIRException {
    if (ig == null)
      return null;
    ByteArrayOutputStream bs = new ByteArrayOutputStream();
    org.hl7.fhir.model.core.formats.JsonParser jp = new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext());
    jp.compose(bs, ig);
    ByteArrayInputStream bi = new ByteArrayInputStream(bs.toByteArray());
    List<ValidatedFragment> list = new JsonParser(context).parse(bi);
    if (list.size() != 1) {
      throw new FHIRException("Unable to convert because the source contains multiple resources");
    }
    return list.get(0).getElement();
  }

  public Element convert(Property property, DataType type) throws FHIRException {
    return convertElement(property, type);
  }
  
  private Element convertElement(Property property, Base base) throws FHIRException {
    if (base == null)
      return null;
    String tn = base.fhirType();
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, ProfileUtilities.sdNs(tn, null), VersionResolutionRules.defaultRule());
    if (sd == null)
      throw new FHIRException("Unable to find definition for type "+tn);
    Element res;
    if (property.isChoice())
      res = new Element(property.getName().replace("[x]", org.hl7.fhir.utilities.Utilities.capitalize(tn)), property);
    else
      res = new Element(property.getName(), property);
    if (sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE) 
      res.setValue(((PrimitiveType) base).asStringValue());

    SourcedChildDefinitions children = getProfileUtilities().getChildMap(sd, sd.getSnapshot().getElementFirstRep(), true); 
    for (ElementDefinition child : children.getList()) {
      String n = tail(child.getPath());
      if (sd.getKind() != StructureDefinitionKind.PRIMITIVETYPE || !"value".equals(n)) {
        Base[] values = base.getNamedValue(n, false);
        if (values != null)
          for (Base value : values) {
            res.getChildList().add(convertElement(new Property(context, child, sd), value));
          }
      }
    }
    return res;
  }

  private String tail(String path) {
    if (path.contains("."))
      return path.substring(path.lastIndexOf('.')+1);
    else
      return path;
  }

  /**
   * Convert an element model node to the equivalent object model data type. The type is created
   * from the node's type, and then all the content is copied across: primitive values, ids,
   * extensions, and children at any depth. Throws if there's content the object model has
   * no place for.
   */
  public DataType convertToType(Element element) throws FHIRException {
    DataType b = new Factory().create(element.fhirType());
    populate(element, b);
    return b;
  }

  private void populate(Element src, Base tgt) throws FHIRException {
    if ("xhtml".equals(tgt.fhirType())) {
      tgt.setXhtml(src.getXhtml());
    } else if (tgt.isPrimitive() && src.getValue() != null) {
      ((PrimitiveType<?>) tgt).setValueAsString(src.getValue());
    }
    for (Element child : src.getChildList()) {
      // the name in the definition, which is the [x] form for choice elements (the element's name is valueString etc)
      String path = child.getProperty().getDefinition().getPath();
      String name = path.substring(path.lastIndexOf('.') + 1);
      if (isAnonymousType(child)) {
        // an element defined inline (e.g. Timing.repeat) - the parent creates it, and we fill it in
        Base value;
        try {
          value = tgt.makeProperty(name);
        } catch (FHIRException e) {
          throw new FHIRException("Unable to convert " + child.getPath() + ": " + e.getMessage(), e);
        }
        populate(child, value);
      } else {
        DataType value = convertToType(child);
        try {
          tgt.setProperty(name, value);
        } catch (FHIRException e) {
          throw new FHIRException("Unable to convert " + child.getPath() + ": " + e.getMessage(), e);
        }
      }
    }
  }

  private boolean isAnonymousType(Element e) {
    return "Element".equals(e.fhirType()) || "BackboneElement".equals(e.fhirType());
  }

  public static DateTimeType readAsDateTime(Element e) {
    DateTimeType b = (DateTimeType) new Factory().create("dateTime");
    b.setValueAsString(e.primitiveValue());
    return b;
  }

  public Resource convert(Element element) throws FHIRException {
    ByteArrayOutputStream bo = new ByteArrayOutputStream();
    try {
      new JsonParser(context).compose(element, bo, OutputStyle.NORMAL, null);
      return new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).parse(bo.toByteArray());
    } catch (IOException e) {
      // won't happen
      throw new FHIRException(e);
    }
    
  }

  public static CodeableConcept readAsCodeableConcept(Element element) {
    if (element == null) {
      return null;
    }
    CodeableConcept cc = new CodeableConcept();
    List<Element> list = new ArrayList<Element>();
    element.getNamedChildren("coding", list);
    for (Element item : list)
      cc.addCoding(readAsCoding(item));
    cc.setText(element.getNamedChildValue("text"));
    return cc;
  }

  public static Coding readAsCoding(Element item) {
    Coding c = new Coding();
    c.setSystem(item.getNamedChildValue("system"));
    c.setVersion(item.getNamedChildValue("version"));
    c.setCode(item.getNamedChildValue("code"));
    c.setDisplay(item.getNamedChildValue("display"));
    return c;
  }

  public static Quantity readAsQuantity(Element item) {
    // Check the type of the item before trying to read it as a Quantity
    if (item == null || !item.fhirType().equals("Quantity")) {
      return null;
    }
    Quantity q = new Quantity();

    var value = item.getNamedChildValue("value");
    if (value != null) {
      q.setValue(new java.math.BigDecimal(value));
    }
    var comparator = item.getNamedChildValue("comparator");
    if (comparator != null) {
      if (QuantityComparator.isValidCode(comparator))
      {
        q.setComparator(QuantityComparator.fromCode(comparator));
      } else {
        // should we throw an exception here?
        // throw new FHIRException("Invalid comparator value: " + comparator);
      }
    }

    q.setSystem(item.getNamedChildValue("system"));
    q.setCode(item.getNamedChildValue("code"));
    q.setUnit(item.getNamedChildValue("unit"));
    return q;
  }

  public static Identifier readAsIdentifier(Element item) {
    Identifier r = new Identifier();
    r.setSystem(item.getNamedChildValue("system"));
    r.setValue(item.getNamedChildValue("value"));
    return r;
  }

  public static Reference readAsReference(Element item) {
    Reference r = new Reference();
    r.setDisplay(item.getNamedChildValue("display"));
    r.setReference(item.getNamedChildValue("reference"));
    r.setType(item.getNamedChildValue("type"));
    if (!r.hasType()) {
      Element ext = item.getExtension("http://hl7.org/fhir/4.0/StructureDefinition/extension-Reference.type");
      if (ext != null) {
        r.setType(ext.getChildValue("valueUri"));
      }
    }
    List<Element> identifier = item.getChildrenByName("identifier");
    if (identifier.isEmpty() == false) {
      r.setIdentifier(readAsIdentifier(identifier.get(0)));
    }
    return r;
  }

  public static TimeType readAsTime(Element e) {
    TimeType b = (TimeType) new Factory().create("time");
    ((PrimitiveType) b).setValueAsString(e.primitiveValue());
    return b;
  }
}