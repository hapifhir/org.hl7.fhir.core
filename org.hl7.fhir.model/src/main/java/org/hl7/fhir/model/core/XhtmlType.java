package org.hl7.fhir.model.core;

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



import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelObjectVisitor;
import java.util.EnumSet;

import java.util.*;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;

/**
 * The div of a Narrative, wrapping the XhtmlNode that the Narrative holds. Freezing it (as part of freezing
 * the resource) freezes the XhtmlNode tree too: after that, changing a node, its attributes or its child
 * list throws an IllegalStateException, as changing a frozen model object does
 */
public class XhtmlType extends PrimitiveType<String> {

  private Narrative place;
  
  public XhtmlType(IModelContext modelContext, Narrative place) {
    super();

    this.modelContext = modelContext;
    this.place = place;
  }

  public XhtmlType(Narrative place) {
    this((IModelContext) null, place);
  }

  public XhtmlType() {
    // "<div xmlns=\""+FormatUtilities.XHTML_NS+"\"></div>"
  }

  /**
   * Constructor
   *
   * @param context the model context this object belongs to - all objects in a tree must share the same context
   */
  public XhtmlType(IModelContext modelContext) {
    this();
    this.modelContext = modelContext;
  }

  @Override
  public String fhirType() {
    return "xhtml";
  }

  @Override
  protected void listChildren(List<Property> result) {
  }

  @Override
  protected void visitChildren(IModelObjectVisitor visitor) {
    // as listChildren(): nothing
  }

  @Override
  public String getIdBase() {
    return null;
  }

  @Override
  public void setIdBase(String value) {
    checkNotFrozen();
  }

  @Override
  public XhtmlType copy(EnumSet<CopyObjectOptions> options) {
    // this is a view of a narrative, so the copy is a view of a copy of the narrative: nothing done to it reaches this one's
    XhtmlType dst = new XhtmlType(modelContext, place == null ? null : place.copy(options));
    copyValues(dst, options);
    return dst;
  }

  public String getValue() {
    return primitiveValue();
  }

  public XhtmlNode getXhtml() {
    if (place != null) {
      return place.getDiv();
    }
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    if (isFrozen()) {
      div.freeze();
    }
    return div;
  }

  @Override
  public Base setProperty(String name, Base value) throws FHIRException {
    if ("value".equals(name)) {
      checkNotFrozen();
      if (value instanceof StringType) {
        // div is already generated with getValue, we cannot just overwrite it
        place.getDiv().setValueAsString(((StringType) value).asStringValue());
      } else {
        place.setDiv(TypeConvertor.castToXhtml(value));
      }
      return value;
    } else
      return super.setProperty(name, value);
  }

  @Override
  public Base[] getNamedValue(String name, boolean checkValid) throws FHIRException {
    if ("value".equals(name))
      return new Base[] {this};
    return super.getNamedValue(name, checkValid);
  }

  @Override
  public String primitiveValue() {
    return new XhtmlComposer(false).compose(getXhtml());
  }  
  
  @Override
  public boolean isPrimitive() {
    return true;
  }
  
  @Override
  public boolean hasPrimitiveValue() {
    return true;
  }

  @Override
  protected String encode(String theValue) {
    return theValue;
  }

  @Override
  protected String parse(String theValue) {
    return theValue;
  }

  public Narrative getPlace() {
    return place;
  }

  public void setPlace(Narrative place) {
    checkNotFrozen();
    this.place = place;
  }

  @Override
  public Base setXhtml(XhtmlNode node) {
    checkNotFrozen();
    return place.setDiv(node);
  }

  /**
   * The Narrative creates one of these whenever it's asked for its div, so whether it's frozen is up to the 
   * Narrative
   */
  @Override
  public boolean isFrozen() {
    return super.isFrozen() || (place != null && place.isFrozen());
  }

  @Override
  protected void checkNotFrozen() {
    if (isFrozen()) {
      throw new IllegalStateException("This "+fhirType()+" is frozen and cannot be changed");
    }
  }

  @Override
  protected void applyFreezing(Freezing freezing) {
    super.applyFreezing(freezing);
    // the field, not hasDiv(): that's false for a div that's there but empty
    if (place != null && place.div != null) {
      if (freezing == Freezing.NONE) {
        place.div.unfreeze();
      } else {
        place.div.freeze();
      }
    }
  }

}