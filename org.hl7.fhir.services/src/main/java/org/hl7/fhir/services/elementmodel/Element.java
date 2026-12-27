package org.hl7.fhir.services.elementmodel;

import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang3.Validate;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.*;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.utilities.ElementDecoration.DecorationType;
import org.hl7.fhir.utilities.NamedItemList.NamedItem;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;
import org.hl7.fhir.utilities.*;

import java.io.PrintStream;
import java.util.*;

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

/**
 * This class represents the underlying reference model of FHIR
 * 
 * A resource is nothing but a set of elements, where every element has a 
 * name, maybe a stated type, maybe an id, and either a value or child elements 
 * (one or the other, but not both or neither)
 * 
 * <h2>Threads</h2>
 * <p>The element model is not thread safe for writes, and never will be: an Element, and the tree it's in, is 
 * built and changed by one thread. The freezing that org.hl7.fhir.model.Base offers, which is how the object 
 * model is made safe to share between threads, is not an applicable concept here: freeze() and freezeUserData() 
 * throw an UnsupportedOperationException, and isFrozen() is always false.</p>
 * 
 * <p>Used across threads, an element tree is read only: once more than one thread has it, nothing adds, removes or 
 * changes an element in it. Two of the methods that look like reads do write - getChildList() and getComments() 
 * create an empty list when there isn't one - but that's all they do: what a thread gets is an empty list either way, 
 * and nothing is added to it while the tree is shared. (The validator still records things about a validation on the 
 * Elements it validates: see the open issues in org.hl7.fhir.validation.BaseValidator.)</p>
 * 
 * <h2>Parents</h2>
 * <p>An element knows its parent (getParent()): the element whose child list it is in, or null for the root of a tree. 
 * The child list keeps that up to date as elements are added to it and removed from it, however that's done - by the 
 * parsers, by the methods here that make children, or by adding to getChildList() directly - so there's nothing for 
 * anyone who reads a tree to set up first. An element is in one tree: one that's added to a second child list belongs 
 * to that one from then on.</p>
 * 
 * @author Grahame Grieve
 *
 */

public class Element extends Base implements NamedItem {

  public class SliceDefinition {

    private StructureDefinition profile;
    private ElementDefinition definition;
    private ElementDefinition slice;

    public SliceDefinition(StructureDefinition profile, ElementDefinition definition, ElementDefinition slice) {
      this.profile = profile;
      this.definition = definition;
      this.slice = slice;
    }

    public StructureDefinition getProfile() {
      return profile;
    }

    public ElementDefinition getDefinition() {
      return definition;
    }

    public ElementDefinition getSlice() {
      return slice;
    }

  }

  private static final HashSet<String> extensionList = new HashSet<>(Arrays.asList("extension", "modifierExtension"));

  public enum SpecialElement {
		CONTAINED, BUNDLE_ENTRY, BUNDLE_OUTCOME, BUNDLE_ISSUES, PARAMETER, LOGICAL;

    public static SpecialElement fromProperty(Property property) {
      if (property.getStructure().getType().equals("Parameters"))
        return PARAMETER;
      if (property.getStructure().getType().equals("Bundle") && property.getName().equals("resource"))
        return BUNDLE_ENTRY;
      if (property.getStructure().getType().equals("Bundle") && property.getName().equals("outcome"))
        return BUNDLE_OUTCOME;
      if (property.getStructure().getType().equals("Bundle") && property.getName().equals("issues"))
        return BUNDLE_ISSUES;
      if (property.getName().equals("contained")) 
        return CONTAINED;
      if (property.getStructure().getKind() == StructureDefinitionKind.LOGICAL)
        return LOGICAL;
      throw new FHIRException("Unknown resource containing a native resource: "+property.getDefinition().getId());
    }

    public String toHuman() {
      switch (this) {
      case BUNDLE_ENTRY: return "entry";
      case BUNDLE_OUTCOME: return "outcome";
      case BUNDLE_ISSUES: return "issues";
      case CONTAINED: return "contained";
      case PARAMETER: return "parameter";
      case LOGICAL: return "logical";
      default: return "??";        
      }
    }
	}

	private List<String> comments;// not relevant for production, but useful in documentation
	private String name;
	private String type;

  // as of 2-9-2026, value is not used on the xhtml type
	private String value;
	private int index = -1;
	private NamedItemList<Element> children;
	private Property property;
  private Property elementProperty; // this is used when special is set to true - it tracks the underlying element property which is used in a few places
	private int line;
	private int col;
	private SpecialElement special;

	private XhtmlNode xhtml; // if this is populated, then value will also hold the string representation
  @Getter @Setter private String xhtmlSource; // if provided, the original string (json, ttl. not provided: xml, built directly)
  private int xhtmlOutputHash; // used to track if the tree has changed

	private String explicitType; // for xsi:type attribute
	private Element parent; // the element whose child list this is in: kept by ChildList
	private String path;
	private List<ValidationMessage> messages;
	private boolean prohibited;
	private boolean required;
  private int instanceId;
  private boolean isNull;
  private Base source;
  private boolean ignorePropertyOrder;
  private FhirFormat format;
  private Object nativeObject;
  private List<SliceDefinition> sliceDefinitions;
  private boolean elided;
  @Getter @Setter private String resourceDefinition;
  
	public Element(String name) {
		super();
		this.name = name;
	}

  public Element(Element other) {
    super();
    name = other.name;
    type = other.type;
    property = other.property;
    elementProperty = other.elementProperty;
    special = other.special;
  }
  
  public Element(String name, Property property) {
		super();
		this.name = name;
		this.property = property;
		if (property.isResource()) {
		  children = new ChildList(this);
		}
	}

	public Element(String name, Property property, String type, String value) {
		super();
		this.name = name;
		this.property = property;
		this.type = type;
		this.value = value;
	}

  /**
   * The element model can't be frozen: see the class documentation. This is where freeze() and freezeUserData() 
   * come through. Unfreezing does nothing, since an Element is never frozen
   */
  @Override
  protected void applyFreezing(Freezing freezing) {
    if (freezing != Freezing.NONE) {
      throw new UnsupportedOperationException("An element model Element can't be frozen: the element model is not thread safe for writes, and doesn't support freezing");
    }
  }

	public void updateProperty(Property property, SpecialElement special, Property elementProperty) {
		this.property = property;
    this.elementProperty = elementProperty;
		this.special = special;
	}

	public SpecialElement getSpecial() {
		return special;
	}

  public String getName() {
    return name;
  }

  public String getJsonName() {
    return property.getJsonName();
  }

	public String getType() {
		if (type == null)
			return property.getType(name);
		else
		  return type;
	}

	public String getValue() {
	  if (isXhtml()) {
	    throw new Error("Don't use getValue() for xhtml");
	  }
		return value;
	}

	public boolean hasChildren() {
		return !(children == null || children.isEmpty());
	}

	public NamedItemList<Element> getChildList() {
		if (children == null)
			children = new ChildList(this);
		return children;
	}

	public boolean hasComments() {
		return !(comments == null || comments.isEmpty());
	}

	public List<String> getComments() {
		if (comments == null)
			comments = new ArrayList<String>();
		return comments;
	}

	public Property getProperty() {
		return property;
	}

	public void setValue(String value) {
		if (isXhtml()) {
      throw new Error("Don't use setValue() for xhtml");
    }
    this.value = value;
	}

	public Element setType(String type) {
		this.type = type;
		return this;

	}

	public boolean isNull() {
    return isNull;
  }

  public void setNull(boolean isNull) {
    this.isNull = isNull;
  }

  public boolean hasValue() {
		return isXhtml() ? xhtml != null : value != null;
	}

	public List<Element> getChildrenByName(String name) {
		return children == null ? new ArrayList<>() : children.getByName(name);
	}

	public void numberChildren() {
		if (children == null)
			return;
		
		String last = "";
		int index = 0;
		for (Element child : children) {
			if (child.getProperty().isList()) {
			  if (last.equals(child.getName())) {
			  	index++;
			  } else {
			  	last = child.getName();
			  	index = 0;
			  }
		  	child.index = index;
			} else {
				child.index = -1;
			}
			child.numberChildren();
		}	
	}

	public int getIndex() {
		return index;
	}

	public boolean hasIndex() {
		return index > -1;
	}

	public void setIndex(int index) {
		this.index = index;
	}

	public String getChildValue(String name) {
		if (children == null)
			return null;
		for (Element child : children) {
			if (name.equals(child.getName()))
				return child.getValue();
		}
		for (Element child : children) {
      if (name.equals(child.getNameBase()))
        return child.getValue();
    }
  	return null;
	}

  private String getNameBase() {
    if (property.isChoice()) {
      return property.getName().replace("[x]", "");
    } else  {
      return getName();
    }
  }

  public void setChildValue(String name, String value) {
    if (children == null)
      children = new ChildList(this);
    for (Element child : children) {
      if (name.equals(child.getName())) {
        if (!child.isPrimitive())
          throw new Error("Cannot set a value of a non-primitive type ("+name+" on "+this.getName()+")");
        if (child.isXhtml()) {
          child.setXhtml(null, value);
        } else {
          child.setValue(value);
        }
      }
    }

    try {
      setProperty(name, new StringType(value));
    } catch (FHIRException e) {
      throw new Error(e);
    }
  }

  public void setChildValue(String name, Base value) {
    if (children == null)
      children = new ChildList(this);
    for (Element child : children) {
      if (nameMatches(child.getName(), name)) {
        if (!child.isPrimitive())
          throw new Error("Cannot set a value of a non-primitive type ("+name+" on "+this.getName()+")");
        child.setValue(value.primitiveValue());
        return;
      }
    }

    try {
      setProperty(name, value);
    } catch (FHIRException e) {
      throw new Error(e);
    }
  }

  public List<Element> getChildren(String name) {
    List<Element> res = new ArrayList<Element>(); 
    if (children != null) {
      if (children.size() > 20) {
        List<Element> l = children.getByName(name);
        if (l != null) {
          res.addAll(l);
        }
      } else {
        for (Element child : children) {
          if (name.equals(child.getName()))
            res.add(child);
        }
      }
    }
		return res;
	}

  public boolean hasType() {
    if (type == null)
      return property.hasType(name);
    else
      return true;
  }

  @Override
  public String fhirType() {
    return getType();
  }

  @Override
	public Base[] getNamedValue(String name, boolean checkValid) throws FHIRException {
  	if (isPrimitive() && "value".equals(name) && !Utilities.noString(value)) {
//  		String tn = getType();
//  		throw new Error(tn+" not done yet");
  	  Base[] b = new Base[1];
  	  b[0] = new StringType(value);
  	  return b;
  	}
  		
  	List<Base> result = new ArrayList<Base>();
  	if (children != null) {
  	  if (children.size() > 20) {
        List<Element> l = children.getByName(name);
        if (l != null) {
          result.addAll(l);
        }
  	  } else {
      	for (Element child : children) {
  	    	if (child.getName().equals(name)) {
  			    result.add(child);
  	    	}
      		if (child.getName().startsWith(name) && child.getProperty().isChoice() && child.getProperty().getName().equals(name+"[x]")) {
  	    		result.add(child);
      		}
      	}
  	  }
  	}
  	if (result.isEmpty() && checkValid) {
//  		throw new FHIRException("not determined yet");
  	}
  	return result.toArray(new Base[result.size()]);
	}

	@Override
	protected void listChildren(List<org.hl7.fhir.model.Property> childProps) {
	  if (children != null) {
	    Map<String, org.hl7.fhir.model.Property> map = new HashMap<String, org.hl7.fhir.model.Property>();
	    for (Element c : children) {
	      org.hl7.fhir.model.Property p = map.get(c.getName());
	      if (p == null) {
  	      p = new org.hl7.fhir.model.Property(c.getName(), c.fhirType(), c.getProperty().getDefinition().getDefinition(), c.getProperty().getDefinition().getMin(), maxToInt(c.getProperty().getDefinition().getMax()), c);
          childProps.add(p);
          map.put(c.getName(), p);
  	      
	      } else
	        p.getValues().add(c);
	    }
	  }
	}

  /**
   * The same values in the same order as listChildren(), which groups the children by name, in
   * order of first appearance. Normally the children with the same name are already together
   */
  @Override
  protected void visitChildren(IModelObjectVisitor visitor) {
    if (children == null || children.isEmpty()) {
      return;
    }
    if (childNamesAreGrouped()) {
      String last = null;
      int index = 0;
      for (Element c : children) {
        if (!c.getName().equals(last)) {
          last = c.getName();
          index = 0;
        }
        visitor.visit(this, c.getName(), c.getProperty().isList() ? index : -1, c);
        index++;
      }
    } else {
      Map<String, List<Element>> groups = new LinkedHashMap<>();
      for (Element c : children) {
        groups.computeIfAbsent(c.getName(), k -> new ArrayList<>()).add(c);
      }
      for (List<Element> group : groups.values()) {
        int index = 0;
        for (Element c : group) {
          visitor.visit(this, c.getName(), c.getProperty().isList() ? index : -1, c);
          index++;
        }
      }
    }
  }

  private boolean childNamesAreGrouped() {
    Set<String> done = null;
    String last = null;
    for (Element c : children) {
      String n = c.getName();
      if (!n.equals(last)) {
        if (last != null) {
          if (done == null) {
            done = new HashSet<>();
          }
          done.add(last);
        }
        if (done != null && done.contains(n)) {
          return false;
        }
        last = n;
      }
    }
    return true;
  }
	
  @Override
  public Base setProperty(String name, Base value) throws FHIRException {
    if (isXhtml() && "value".equals(name)) {
      this.setXhtml(TypeConvertor.castToXhtml(value), TypeConvertor.castToXhtmlString(value));
      return this;
    }
    if (isPrimitive() && "value".equals(name)) {
      this.value = TypeConvertor.castToString(value).asStringValue();
      return this;
    }
    
    List<Property> childProperties = property.getChildProperties(this.name, type);
    Property propertyForValue = null;
    for (Property p : childProperties) {
      if (p.getName().equals(name) || p.getName().equals(name + "[x]")
          || (p.getName().endsWith("[x]") && p.getName().replace("[x]", Utilities.capitalize(value.fhirType())).equals(name))) {
        propertyForValue = p;
        break;
      }
    }
    if (propertyForValue == null) {
      throw new FHIRException("Cannot set property " + name + " on " + this.name + " to a " + value.fhirType());
    }

    if (!value.isPrimitive() && !(value instanceof Element)) {
      if (isDataType(value)) 
        value = convertToElement(propertyForValue, value);
      else
        throw new FHIRException("Cannot set property "+name+" on "+this.name+" - value is not a primitive type ("+value.fhirType()+") or an ElementModel type");
    }
    
    if (children == null)
      children = new ChildList(this);
    Element childForValue = null;
    
    // look through existing children
    for (Element child : children) {
      if (child.getName().equals(name) || (propertyForValue.getName().endsWith("[x]")
          && propertyForValue.getName().equals(child.getProperty().getName()))) {
        if (!child.isList()) {
          childForValue = child;
          if (propertyForValue.getName().endsWith("[x]") && !child.fhirType().equals(value.fhirType())) {
            childForValue.type = value.fhirType();
            childForValue.value = null;
            childForValue.children = null;
            childForValue.xhtml = null;
            childForValue.xhtmlSource = null;
            childForValue.xhtmlOutputHash = 0;
            childForValue.explicitType = null;
          }
          break;
        } else {
          Element ne = new Element(child).setFormat(format);
          children.add(ne);
          ne.index = children.getSizeByName(ne.getListName()) - 1;
          childForValue = ne;
          break;
        }
      }
    }

    int i = 0;
    if (childForValue == null) {
      for (Property p : childProperties) {
        int t = -1;
        for (int c =0; c < children.size(); c++) {
          Element e = children.get(c);
          if (p.getName().equals(e.getName()))
            t = c;
        }
        if (t >= i)
          i = t+1;
        if (p == propertyForValue) {
          Element ne = new Element(name, p).setFormat(format);
          children.add(i, ne);
          childForValue = ne;
          break;
        }
      }
    }
    
    if (childForValue == value) {
      return childForValue;
    }
    if (childForValue == null)
      throw new Error("Cannot set property "+name+" on "+this.name);
    else if (value.isPrimitive()) {
      if (childForValue.property.getName().endsWith("[x]")) {
        childForValue.type = value.fhirType();
        childForValue.name = childForValue.property.getName().replace("[x]", Utilities.capitalize(value.fhirType()));
      }
      if (!childForValue.isXhtml()) {
        childForValue.setValue(value.primitiveValue());
      } else {
        if (value instanceof final XhtmlType xhtmlValue) {
          // Avoid reparsing the XHTML content if we can
          childForValue.setXhtml(xhtmlValue.getXhtml());
        } else {
          childForValue.setXhtml(null, value.primitiveValue());
        }
      }
    } else {
      Element ve = (Element) value;
      childForValue.type = ve.getType();
      if (childForValue.property.getName().endsWith("[x]"))
        childForValue.name = childForValue.property.getName().replace("[x]", Utilities.capitalize(childForValue.type));
      else if (value.isResource()) {
        if (childForValue.elementProperty == null)
          childForValue.elementProperty = childForValue.property;
        childForValue.property = ve.property;
        childForValue.special = SpecialElement.BUNDLE_ENTRY;
      }
      if (ve.children != null) {
        if (childForValue.children == null)
          childForValue.children = new ChildList(childForValue);
        else 
          childForValue.children.clear();
        childForValue.children.addAll(ve.children);
      } else if (childForValue.children != null) {
        childForValue.children.clear();
      }
    }
    return childForValue;
  }

  private Base convertToElement(Property prop, Base v) throws FHIRException {
    return new ObjectConverter(property.getContext()).convert(prop, (DataType) v);
  }

  private boolean isDataType(Base v) {
    return v instanceof DataType && StructureDefinitionUtilities.getTypeNames(property.getContext()).contains(v.fhirType());
  }

  @Override
  public Base makeProperty(String name) throws FHIRException {
    if (isPrimitive() && "value".equals(name)) {
      return new StringType(value);
    } else {
      return makeElement(name);
    }
  }

  public Element makeElement(String name) throws FHIRException {
    if (children == null)
      children = new ChildList(this);
    
    // look through existing children
    for (Element child : children) {
      if (child.getName().equals(name)) {
        if (!child.isList()) {
          return child;
        } else {
          Element ne = new Element(child).setFormat(format);
          children.add(ne);
          ne.index = children.getSizeByName(ne.getListName()) - 1;
          return ne;
        }
      }
    }

    for (Property p : property.getChildProperties(this.name, type)) {
      if (p.getName().equals(name)) {
        Element ne = new Element(name, p).setFormat(format);
        children.add(ne);
        ne.index = children.getSizeByName(ne.getListName()) - 1;
        return ne;
      } else if (p.getDefinition().isChoice() && name.startsWith(p.getName().replace("[x]", ""))) {
        String type = name.substring(p.getName().length()-3);
        if (property.getContext().isPrimitiveType(Utilities.uncapitalize(type))) {
          type = Utilities.uncapitalize(type);
        }
        Element ne = new Element(name, p).setFormat(format);
        ne.setType(type);
        Element child = (Element) setProperty(name, ne);
        child.index = children.getSizeByName(child.getListName()) - 1;
        return child;
        
      }
    }
      
    throw new Error("Unrecognised name "+name+" on "+this.name); 
  }

  public Element forceElement(String name) throws FHIRException {
    if (children == null)
      children = new ChildList(this);
    
    // look through existing children
    for (Element child : children) {
      if (child.getName().equals(name)) {
        return child;
      }
    }
    
    int index = -1;

    for (Property p : property.getChildProperties(this.name, type)) {
      if (p.getName().equals(name)) {
        Element ne = new Element(name, p).setFormat(format);
        children.add(index+1, ne);
        for (int i = 0; i < children.size(); i++) {
          children.get(i).index = i;
        }        
        return ne;
      } else {
        for (int i = 0; i < children.size(); i++) {
          if (children.get(i).getName().equals(p.getName())) {
            index = i;
          }
        }
      }
    }
      
    throw new Error("Unrecognised name "+name+" on "+this.name); 
  }


	private int maxToInt(String max) {
    if (max.equals("*"))
      return Integer.MAX_VALUE;
    else
      return Integer.parseInt(max);
	}

	@Override
	public boolean isPrimitive() {
		return type != null ? property.isPrimitive(type) : property.isPrimitive(property.getType(name));
	}
	
  @Override
  public boolean isBooleanPrimitive() {
    return isPrimitive() && ("boolean".equals(type) || "boolean".equals(property.getType(name)));
  }
 
  @Override
  public boolean isResource() {
    return property.isResource();
  }
  

  @Override
  public boolean hasPrimitiveValue() {
    //return property.isPrimitiveName(name) || property.IsLogicalAndHasPrimitiveValue(name);
    return super.hasPrimitiveValue();
  }
  
  @Override
  public boolean canHavePrimitiveValue() {
    return property.isPrimitiveName(name) || property.IsLogicalAndHasPrimitiveValue(name);
  }
  

	@Override
	public String primitiveValue() {
    if (isXhtml()) {
      return getXhtmlSource(false);
    } else  if (isPrimitive() || value != null) {
      return value;
    } else {
			if (canHavePrimitiveValue() && children != null) {
				for (Element c : children) {
					if (c.getName().equals("value"))
						return c.primitiveValue();
				}
			}
			return null;
		}
	}
	
	// for the validator
  public int line() {
    return line;
  }

  public int col() {
    return col;
  }

	public Element markLocation(int line, int col) {
		this.line = line;
		this.col = col;	
		return this;
	}

  public Element markLocation(SourceLocation loc) {
    this.line = loc.getLine();
    this.col = loc.getColumn(); 
    return this;
  }

  public Element markLocation(Element src) {
    this.line = src.line();
    this.col = src.col(); 
    return this;
  }

	public void clearDecorations() {
	  clearUserData(UserDataNames.rendering_xml_decorations);
	  if (children != null) {
	    for (Element e : children) {
	      e.clearDecorations();
	    }
	  }
	}
	
	public void markValidation(StructureDefinition profile, ElementDefinition definition) {
	  @SuppressWarnings("unchecked")
    List<ElementDecoration> decorations = (List<ElementDecoration>) getUserData(UserDataNames.rendering_xml_decorations);
	  if (decorations == null) {
	    decorations = new ArrayList<>();
	    setUserData(UserDataNames.rendering_xml_decorations, decorations);
	  }
	  decorations.add(new ElementDecoration(DecorationType.TYPE, profile.getWebPath(), definition.getPath()));
	  if (definition.getId() != null && tail(definition.getId()).contains(":")) {
    String[] details = tail(definition.getId()).split(":");
	    decorations.add(new ElementDecoration(DecorationType.SLICE, null, details[1]));
	  }
	}
	
  private String tail(String id) {
    return id.contains(".") ? id.substring(id.lastIndexOf(".")+1) : id;
  }

  public Element getNamedChild(String name) {
    return getNamedChild(name, true);
  }

  public Element getNamedChild(String name, boolean exception) {
    if (children == null)
      return null;
    if (children.size() > 20) {
      List<Element> l = children.getByName(name);
      if (l == null || l.size() == 0) {
        // try the other way (in case of complicated naming rules)
      } else if (l.size() > 1 && exception) {
        throw new Error("Attempt to read a single element when there is more than one present ("+name+")");
      } else {
        return l.get(0);
      }
    } else {

    }
    Element result = null;

    for (Element child : children) {
      if (child.getName() != null && name != null && child.getProperty() != null && child.getProperty().getDefinition() != null && child.fhirType() != null) {
        if (child.getName().equals(name) || (child.getName().length() >  child.fhirType().length() && child.getName().substring(0, child.getName().length() - child.fhirType().length()).equals(name) && child.getProperty().getDefinition().isChoice())) {
          if (result == null)
            result = child;
          else
            throw new Error("Attempt to read a single element when there is more than one present ("+name+")");
        }
      }
    }
    return result;
  }

  public Element getNamedChildSingle(String name, boolean exception) {
    if (children == null)
      return null;
    if (children.size() > 20) {
      List<Element> l = children.getByName(name);
      if (l == null || l.size() == 0) {
        // try the other way (in case of complicated naming rules)
      } else if (l.size() > 1 && exception) {
        throw new Error("Attempt to read a single element when there is more than one present ("+name+")");
      } else {
        return l.get(0);
      }
    }
    for (Element child : children) {
      if (child.getName() != null && name != null && child.getProperty() != null && child.getProperty().getDefinition() != null && child.fhirType() != null) {
        if (child.getName().equals(name) || (child.getName().length() >  child.fhirType().length() && child.getName().substring(0, child.getName().length() - child.fhirType().length()).equals(name) && child.getProperty().getDefinition().isChoice())) {
          return child;
        }
      }
    }
    return null;
  }

  public void getNamedChildren(String name, List<Element> list) {
  	if (children != null)
  	  if (children.size() > 20) {
        List<Element> l = children.getByName(name);
        if (l != null) {
          list.addAll(l);
        }
      } else {
  		  for (Element child : children) 
  			  if (child.getName().equals(name))
  				  list.add(child);
      }
  }

  public String getNamedChildValue(String... names) {
    for (String name : names) {
      String result = getNamedChildValue(name, true);
      if (result != null) {
        return result;
      }
    }
    return null;
  }

  public String getNamedChildValue(String name, boolean exception) {
    Element child = getNamedChild(name, exception);
    return child == null ? null : child.value;
  }

  public String getNamedChildValueSingle(String... names) {
    for (String name : names) {
      String result = getNamedChildValueSingle(name, false);
      if (result != null) {
        return result;
      }
    }
    return null;
  }

  public String getNamedChildValueSingle(String name, boolean exception) {
    Element child = getNamedChildSingle(name, exception);
    return child == null ? null : child.value;
  }

  public void getNamedChildrenWithWildcard(String string, List<Element> values) {
    Validate.isTrue(string.endsWith("[x]"));

    String start = string.substring(0, string.length() - 3);
    if (children != null) {
      for (Element child : children) { 
        if (child.getName().startsWith(start)) {
          values.add(child);
        }
      }
    }
  }



	@Override
	public boolean isEmpty() {
  	// GG: this used to also test !"".equals(value). 
    // the condition where "" is empty and there are no children is an error, and so this really only manifested as an issue in corner cases technical testing of the validator / FHIRPath.
	  // it should not cause any problems in real life.
		if (value != null) {   
			return false;
		}
    if (xhtml != null) {
      return false;
    }
		for (Element next : getChildList()) {
			if (!next.isEmpty()) {
				return false;
			}
		}
		return true;
	}

  public Property getElementProperty() {
    return elementProperty;
  }

  public boolean hasElementProperty() {
    return elementProperty != null;
  }

  public boolean hasChild(String name) {
    return getNamedChild(name, true) != null;
  }

  public boolean hasChild(String name, boolean exception) {
    return getNamedChild(name, exception) != null;
  }

  public boolean canHaveChild(String name) {
    for (Property p : property.getChildProperties(this.name, type)) {
      if (name.equals(p.getName())) {
        return true;
      }
    }
    return false;
  }

  
  
  public boolean hasChildren(String name) {
    if (children != null)
      for (Element child : children) 
        if (child.getName().equals(name))
          return true;
    return false;
  }

  @Override
  public String toString() {
    if (name.equals(fhirType()) && isResource()) {
      return fhirType()+"/"+getIdBase() + "["+(children == null || hasValue() ? value : Integer.toString(children.size())+" children")+"]";
      
    } else if (isResource()) {
      return name+"="+fhirType()+"/"+getIdBase()+ "["+(children == null || hasValue() ? value : Integer.toString(children.size())+" children")+"]";
    } else {
      return name+"="+fhirType() + "["+(children == null || hasValue() ? value : Integer.toString(children.size())+" children")+"]";
    }
  }

  @Override
  public String getIdBase() {
    return getChildValue("id");
  }

  @Override
  public void setIdBase(String value) {
    setChildValue("id", value);
  }


  /**
   * Deep equality with another Element, or with an object of the generated classes (Base.compareDeep sends
   * a comparison with an object here, whichever side it is on), on the rules the generated classes use (but see dates):
   * <ul>
   * <li>children are matched by the name in their definition, so a choice matches whatever it is called
   *   (valueString here, value[x] in an object); children with no content don't count</li>
   * <li>the repeats of a child are compared in order</li>
   * <li>a primitive is compared by its type and its value, and also by its other children (extensions). Dates
   *   (date, dateTime, instant) are compared as dates, by the FHIRPath rules: the same moment written in two
   *   timezones is equal, and values with different precisions are not. The generated classes, compared with each
   *   other, differ here: they compare java.util.Date values, so 2020 equals 2020-01, and a value with no timezone
   *   is read in the JVM's default timezone</li>
   * <li>a resource is only equal to a resource of the same type</li>
   * </ul>
   */
  @Override
  public boolean equalsDeep(Base other) {
    if (!super.equalsDeep(other)) {
      return false;
    }
    if (isPrimitive() || other.isPrimitive()) {
      if (!isPrimitive() || !other.isPrimitive() || !samePrimitiveType(other) || !samePrimitiveValue(this, other)) {
        return false;
      }
    }
    if ((isResource() || other.isResource()) && !(isResource() && other.isResource() && fhirType().equals(other.fhirType()))) {
      return false;
    }
    Map<String, List<Base>> mine = childValuesForEquality(this);
    Map<String, List<Base>> theirs = childValuesForEquality(other);
    if (!mine.keySet().equals(theirs.keySet())) {
      return false;
    }
    for (String name : mine.keySet()) {
      List<Base> l = mine.get(name);
      List<Base> r = theirs.get(name);
      if (l.size() != r.size()) {
        return false;
      }
      for (int i = 0; i < l.size(); i++) {
        if (!Base.compareDeep(l.get(i), r.get(i), true)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * The children of b that count for equality, by the name in their definition, leaving out children without content
   */
  private static Map<String, List<Base>> childValuesForEquality(Base b) {
    Map<String, List<Base>> res = new HashMap<>();
    if (b instanceof Element) {
      Element e = (Element) b;
      if (e.children != null) {
        for (Element c : e.children) {
          // a resource (contained, Bundle.entry.resource) has the property of its type, so it goes by its own name
          String name = c.isResource() ? c.getName() : c.getProperty().getName();
          if (hasContentForEquality(c)) {
            res.computeIfAbsent(name, k -> new ArrayList<>()).add(c);
          }
        }
      }
    } else {
      for (org.hl7.fhir.model.Property p : b.getChildren()) {
        List<Base> values = new ArrayList<>();
        for (Base v : p.getValues()) {
          if (v != null && hasContentForEquality(v)) {
            values.add(v);
          }
        }
        if (!values.isEmpty()) {
          res.put(p.getName(), values);
        }
      }
    }
    return res;
  }

  /**
   * Primitives must be the same type (so valueString and valueCode differ). The exception is an element id: the
   * element model has it as an id, and some versions of the generated classes have it as a string
   */
  private boolean samePrimitiveType(Base other) {
    if (fhirType().equals(other.fhirType())) {
      return true;
    }
    return property != null && "id".equals(property.getName()) && !isResource()
        && ("id".equals(fhirType()) || "string".equals(fhirType())) && ("id".equals(other.fhirType()) || "string".equals(other.fhirType()));
  }

  /** l and r are primitives of the same type */
  private static boolean samePrimitiveValue(Base l, Base r) {
    if ("date".equals(l.fhirType()) || "dateTime".equals(l.fhirType()) || "instant".equals(l.fhirType())) {
      org.hl7.fhir.model.core.BaseDateTimeType dl = dateValue(l);
      org.hl7.fhir.model.core.BaseDateTimeType dr = dateValue(r);
      if (dl != null && dr != null) {
        // the FHIRPath rules: the same moment at the same precision, whatever the timezone. Not Date.equals, which
        // reads a value without a timezone in the JVM's default timezone, so the answer would depend on the machine
        Boolean eq = dl.equalsUsingFhirPathRules(dr);
        return eq != null && eq;
      }
    }
    return java.util.Objects.equals(l.primitiveValue(), r.primitiveValue());
  }

  /** a date, dateTime or instant as the generated class (null if there's no valid value) */
  private static org.hl7.fhir.model.core.BaseDateTimeType dateValue(Base b) {
    if (b instanceof org.hl7.fhir.model.core.BaseDateTimeType) {
      // (one with only an extension has no value to compare)
      return ((org.hl7.fhir.model.core.BaseDateTimeType) b).getValue() == null ? null : (org.hl7.fhir.model.core.BaseDateTimeType) b;
    }
    String s = b.primitiveValue();
    if (s == null) {
      return null;
    }
    try {
      switch (b.fhirType()) {
      case "date":
        return new org.hl7.fhir.model.core.DateType(s);
      case "instant":
        return new org.hl7.fhir.model.core.InstantType(s);
      default:
        return new org.hl7.fhir.model.core.DateTimeType(s);
      }
    } catch (Exception e) {
      return null;
    }
  }

  /** the generated XhtmlType says it is empty when the div has content, so a primitive value counts as content too */
  private static boolean hasContentForEquality(Base b) {
    return !b.isEmpty() || b.primitiveValue() != null;
  }

  @Override
  public boolean equalsShallow(Base other) {
    if (!super.equalsShallow(other))
      return false;
    if (isPrimitive() && other.isPrimitive())
      return primitiveValue().equals(other.primitiveValue());
    if (isPrimitive() || other.isPrimitive())
      return false;
    return true; //?
  }

  public DataType asType() throws FHIRException {
    return new ObjectConverter(property.getContext()).convertToType(this);
  }

  @Override
  public boolean isMetadataBased() {
    return true;
  }

  public boolean isList() {
    if (elementProperty != null)
      return elementProperty.isList();
    else
      return property.isList();
  }
  
  public boolean isBaseList() {
    if (elementProperty != null)
      return elementProperty.isBaseList();
    else
      return property.isBaseList();
  }
  
  public void sort() {
    if (children != null) {
      List<Element> remove = new ArrayList<Element>();
      for (Element child : children) {
        child.sort();
        if (child.isEmpty())
          remove.add(child);
      }
      children.removeAll(remove);
      children.sort(new ElementSortComparator(this, this.property));
    }
  }

  public class ElementSortComparator implements Comparator<Element> {
    private List<ElementDefinition> children;
    public ElementSortComparator(Element e, Property property) {
      String tn = e.getType();
      StructureDefinition sd = property.getContext().fetchResource(StructureDefinition.class, ProfileUtilities.sdNs(tn, null), VersionResolutionRules.defaultRule());
      if (sd != null && !sd.getAbstract())
        children = sd.getSnapshot().getElementList();
      else
        children = property.getStructure().getSnapshot().getElementList();
    }
    
    @Override
    public int compare(Element e0, Element e1) {
      int i0 = find(e0);
      int i1 = find(e1);
      return Integer.compare(i0, i1);
    }
    private int find(Element e0) {
      int i =  e0.elementProperty != null ? children.indexOf(e0.elementProperty.getDefinition()) :  children.indexOf(e0.property.getDefinition());
      return i; 
    }

  }

  public class ICodingImpl implements ICoding {
    private String system;
    private String version;
    private String code;
    private String display;
    private boolean doesSystem;
    private boolean doesVersion;
    private boolean doesCode;
    private boolean doesDisplay;
    public ICodingImpl(boolean doesCode, boolean doesSystem, boolean doesVersion, boolean doesDisplay) {
      super();
      this.doesCode = doesCode;
      this.doesSystem = doesSystem;
      this.doesVersion = doesVersion;
      this.doesDisplay = doesDisplay;
    }
    public String getSystem() {
      return system;
    }
    public String getVersion() {
      return version;
    }
    public String getCode() {
      return code;
    }
    public String getDisplay() {
      return display;
    }
    public boolean hasSystem() {
      return !Utilities.noString(system); 
    }
    public boolean hasVersion() {
      return !Utilities.noString(version);
    }
    public boolean hasCode() {
      return !Utilities.noString(code);
    }
    public boolean hasDisplay() {
      return !Utilities.noString(display);
    }
    public boolean supportsSystem() {
      return doesSystem;
    }
    public boolean supportsVersion() {
      return doesVersion;
    }
    public boolean supportsCode() {
      return doesCode;
    }
    public boolean supportsDisplay() {
      return doesDisplay;
    }    
  }

  public ICoding getAsICoding() throws FHIRException {
    if ("code".equals(fhirType())) {
      if (property.getDefinition().getBinding().getStrength() != BindingStrength.REQUIRED)
        return null;
      ICodingImpl c = new ICodingImpl(true, true, false, false);
      c.code = primitiveValue();
      org.hl7.fhir.services.terminology.ValueSetExpansionOutcome vse = property.getContext().expandVS(property.getStructure(), property.getDefinition().getBinding(), true, false);
      if (vse.getValueset() == null)
        return null;
      for (ValueSetExpansionContainsComponent cc : vse.getValueset().getExpansion().getContainsList()) {
        if (cc.getCode().equals(c.code)) {
          c.system = cc.getSystem();
          if (cc.hasVersion()) {
            c.doesVersion = true;
            c.version = cc.getVersion();
          }
          if (cc.hasDisplay()) {
            c.doesDisplay = true;
            c.display = cc.getDisplay();
          }
        }
      }
      if (c.system == null)
        return null;
      return c;   
    } else if ("Coding".equals(fhirType())) {
      ICodingImpl c = new ICodingImpl(true, true, true, true);
      c.system = getNamedChildValue("system", false);
      c.code = getNamedChildValue("code", false);
      c.display = getNamedChildValue("display", false);
      c.version = getNamedChildValue("version", false);
      return c;
    } else if ("Quantity".equals(fhirType())) {
      ICodingImpl c = new ICodingImpl(true, true, false, false);
      c.system = getNamedChildValue("system", false);
      c.code = getNamedChildValue("code", false);
      return c;
    } else 
      return null;
  }

  public String getExplicitType() {
    return explicitType;
  }

  public void setExplicitType(String explicitType) {
    this.explicitType = explicitType;
  }

  public boolean hasDescendant(Element element) {
    if (children != null) {
      for (Element child : children) {
        if (element == child || child.hasDescendant(element)) {
          return true;        
        }
      }
    }
    return false;
  }

  public Element getExtension(String url) {
    if (children != null) {
      for (Element child : children) {
        if (extensionList.contains(child.getName())) {
          String u = child.getChildValue("url");
          if (url.equals(u)) {
            return child;
          }
        }
      }
    }
    return null;
  }

  public Element getExtension(String... urls) {
    for (String url : urls) {
      Element e = getExtension(url);
      if (e != null) {
        return e;
      }
    }
    return null;
  }

  public String getExtensionString(String url) {
    if (children != null) {
      for (Element child : children) {
        if (extensionList.contains(child.getName())) {
          String u = child.getChildValue("url");
          if (url.equals(u)) {
            return child.getNamedChildValue("value");
          }
        }
      }
    }
    return null;
  }

  public List<Element> getExtensions(String url) {
    List<Element> list = new ArrayList<>();
    if (children != null) {
      for (Element child : children) {
        if (extensionList.contains(child.getName())) {
          String u = child.getChildValue("url");
          if (url.equals(u)) {
            list.add(child);
          }
        }
      }
    }
    return list;
  }

  public Base getExtensionValue(String... url) {
    if (children != null) {
      for (Element child : children) {
        if (Utilities.existsInList(child.getName(), "extension", "modifierExtension")) {
          String u = child.getChildValue("url");
          if (Utilities.existsInList(u, url)) {
            return child.getNamedChild("value", false);
          }
        }
      }
    }
    return null;
  }

  public boolean hasExtension(String... url) {
    if (children != null) {
      for (Element child : children) {
        if (Utilities.existsInList(child.getName(), "extension", "modifierExtension")) {
          String u = child.getChildValue("url");
          if (Utilities.existsInList(u, url)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * @return the element this one is a child of, or null if it's the root of its tree (or isn't in one). Kept up to
   *   date as the tree is built and changed: see the class documentation
   */
  public Element getParent() {
    return parent;
  }

  /**
   * The children of an element: a NamedItemList that keeps each child's parent. Whatever is added becomes a child of
   * the owner. Whatever is removed has no parent, unless it has been added to another element's list since (moving the
   * children of one element to another is done by adding them to the second, and then the first lets them go)
   */
  private static class ChildList extends NamedItemList<Element> {
    private final Element owner;

    private ChildList(Element owner) {
      this.owner = owner;
    }

    private void attach(Element e) {
      if (e != null) {
        e.parent = owner;
      }
    }

    private void detach(Object o) {
      if (o instanceof Element && ((Element) o).parent == owner) {
        ((Element) o).parent = null;
      }
    }

    /** after something was taken out of the list by other means: whatever was in it before and isn't now is let go */
    private void detachMissing(List<Element> before) {
      if (before.size() != size()) {
        Set<Element> now = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Element e : this) {
          now.add(e);
        }
        for (Element e : before) {
          if (!now.contains(e)) {
            detach(e);
          }
        }
      }
    }

    private List<Element> snapshot() {
      List<Element> res = new ArrayList<>(size());
      for (Element e : this) {
        res.add(e);
      }
      return res;
    }

    @Override
    public boolean add(Element e) {
      attach(e);
      return super.add(e);
    }

    @Override
    public void add(int index, Element e) {
      attach(e);
      super.add(index, e);
    }

    @Override
    public boolean addAll(Collection<? extends Element> c) {
      for (Element e : c) {
        attach(e);
      }
      return super.addAll(c);
    }

    @Override
    public boolean remove(Object o) {
      boolean res = super.remove(o);
      if (res && !contains(o)) {
        detach(o);
      }
      return res;
    }

    @Override
    public boolean removeAll(Collection<?> c) {
      List<Element> before = snapshot();
      boolean res = super.removeAll(c);
      detachMissing(before);
      return res;
    }

    @Override
    public boolean retainAll(Collection<?> c) {
      List<Element> before = snapshot();
      boolean res = super.retainAll(c);
      detachMissing(before);
      return res;
    }

    @Override
    public boolean removeIf(java.util.function.Predicate<? super Element> filter) {
      List<Element> before = snapshot();
      boolean res = super.removeIf(filter); // through the iterator, which doesn't come back here
      detachMissing(before);
      return res;
    }

    @Override
    public void clear() {
      for (Element e : this) {
        detach(e);
      }
      super.clear();
    }
  }

  public void clear() {
    comments = null;
    if (children != null) {
      children.clear();
    }
    property = null;
    elementProperty = null;
    xhtml = null;
    xhtmlSource = null;
    xhtmlOutputHash = 0;
    path = null;
    value = null;
  }

  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }  
  
  public void addMessage(ValidationMessage vm) {
    if (messages == null) {
      messages = new ArrayList<>();
    }
    messages.add(vm);
  }

  public boolean hasMessages() {
    return messages != null && !messages.isEmpty();
  }

  public List<ValidationMessage> getMessages() {
    return messages;
  }

  public void removeChild(String name) {
    if (children != null && children.removeIf(n -> name.equals(n.getName()))) {
      children.clearMap();
    }
  }

  public void removeChild(Element child) {
    if (children != null && children.removeIf(n -> n == child)) {
      children.clearMap();
    }
  }

  public boolean isProhibited() {
    return prohibited;
  }

  public void setProhibited(boolean prohibited) {
    this.prohibited = prohibited;
  }

  public boolean isRequired() {
    return required;
  }

  public void setRequired(boolean required) {
    this.required = required;
  }

  /**
   * @return how many elements there are under this one, at any depth. Counted each time, and nothing is kept: it's a
   *   read, so it can be asked of a tree that other threads have, and it's right for the tree as it is now
   */
  public int countDescendents() {
    int count = 0;
    if (children != null) {
      count = children.size();
      for (Element e : children) {
        count = count + e.countDescendents();
      }
    }
    return count;
  }

  public int getInstanceId() {
    return instanceId;
  }

  public void setInstanceId(int instanceId) {
    this.instanceId = instanceId;
  }


  @Override
  public boolean hasValidationInfo() {
    return hasSource() ? source.hasValidationInfo() : super.hasValidationInfo();
  }

  public boolean hasSource() {
    return source != null;
  }

  
  public Base getSource() {
    return source;
  }

  public void setSource(Base source) {
    this.source = source;
  }

  @SuppressWarnings("checkstyle:systemout")
  public void printToOutput() {
    printToOutput(System.out, "");
  }

  public void printToOutput(PrintStream stream) {
    printToOutput(stream, "");
    
  }

  private void printToOutput(PrintStream out, String indent) {
    String s = indent+name +(index == -1 ? "" : "["+index+"]") +(special != null ? "$"+special.toHuman(): "")+ (type!= null || explicitType != null ? " : "+type+(explicitType != null ? "/'"+explicitType+"'" : "") : "");
    if (isNull) {
      s = s + " = (null)";
    } else if (xhtml != null) {
      s = s + " = (xhtml)";
    } else if (value != null || xhtmlSource != null) {
      s = s + " = '"+value+"'";      
    }
    if (property != null) {
      s = s +" {"+property.summary();
      if (elementProperty != null) {
        s = s +" -> "+elementProperty.summary();
      }
      s = s + "}";
    }
    if (line > 0) {
      s = s + " (l"+line+":c"+col+")";
    }
    out.println(s);
    if (children != null) {
      for (Element child : children) {
        child.printToOutput(out, indent+"  ");
      }
    }
    
  }

  private String msgCounts() {
    int e = 0;
    int w = 0;
    int h = 0;
    for (ValidationMessage msg : messages) {
      switch (msg.getLevel()) {
      case ERROR:
        e++;
        break;
      case FATAL:
        e++;
        break;
      case INFORMATION:
        h++;
        break;
      case NULL:
        break;
      case WARNING:
        w++;
        break;
      default:
        break;      
      }
    }
    return "e:"+e+",w:"+w+",h:"+h;
  }

  public void populatePaths(String path) {
    if (path == null) {
      path = fhirType();
    }
    setPath(path);
    if (children != null) {
      for (Element n : children) {
        n.populatePaths(path+"."+n.getName());
      }
    }
    
  }

  public String fhirTypeRoot() {
    if (fhirType().contains("/")) {
      return fhirType().substring(fhirType().lastIndexOf("/")+1);
    } else {
      return fhirType();
    }
  }

  public void setElement(String string, Element map) {
    throw new Error("Not done yet");    
  }

  public Element addElement(String name) {
    if (children == null)
      children = new ChildList(this);
    int insertionPoint = 0;

    for (Property p : property.getChildProperties(this.name, type)) {
      while (insertionPoint < children.size() && nameMatches(children.get(insertionPoint).getName(), p.getName())) {
        insertionPoint++;
      }
      if (p.getName().equals(name)) {
        if (!p.isList() && hasChild(name, false)) {
          throw new Error(name+" on "+this.name+" is not a list, so can't add an element"); 
        }
        Element ne = new Element(name, p).setFormat(format);
        children.add(insertionPoint, ne);
        return ne;
      }
      // polymorphic support
      if (p.getName().endsWith("[x]")) {
        String base = p.getName().substring(0, p.getName().length()-3);
        
        if (name.startsWith(base)) {
          String type = name.substring(base.length());
          if (p.getContext().isPrimitiveType(Utilities.uncapitalize(type))) {
            type = Utilities.uncapitalize(type);
          }
          if (p.canBeType(type)) {
            Element ne = new Element(name, p).setFormat(format);
            ne.setType(type);
            children.add(insertionPoint, ne);
            return ne;
          }
        }
      }
    }

    throw new Error("Unrecognised property '"+name+"' on "+this.name); 
  }

  private boolean nameMatches(String elementName, String propertyName) {
    if (propertyName.endsWith("[x]")) {
      String base = propertyName.replace("[x]", "");
      return elementName.startsWith(base);
    } else {
      return elementName.equals(propertyName);
    }
  }

  @Override
  public Element copy(EnumSet<CopyObjectOptions> options) {
    Element element = new Element(this);
    this.copyValues(element, options);
    if (this.isElided())
      element.setElided(true);
    return element;
  }

  @Override
  public void copyValues(Base dst, EnumSet<CopyObjectOptions> options) {
    super.copyValues(dst, options);
    
    Element dest = (Element) dst;
    if (comments != null) {
      dest.comments = new ArrayList<>();
      dest.comments.addAll(comments);
    } else {
      dest.comments = null;
    }
    dest.value = value;
    if (children != null) {
      dest.children = new ChildList(dest);
      for (Element child : children) {
        dest.children.add(child.copy(options));
      }
    } else {
      dest.children = null;
    }    
    dest.line = line;
    dest.col = col;
    dest.xhtml = xhtml == null ? null : xhtml.copy(); // a copy must not share the (mutable) narrative with the original
    dest.xhtmlSource = xhtmlSource;
    dest.xhtmlOutputHash = xhtmlOutputHash;
    dest.explicitType = explicitType;
    // dest has no parent: a copy is the root of a tree of its own, until it's added to one
    dest.path = path;
    dest.messages = null;
    dest.prohibited = prohibited;
    dest.required = required;
    dest.instanceId = instanceId;
    dest.isNull = isNull;
    dest.source = source;
    dest.format = format;
    dest.ignorePropertyOrder = ignorePropertyOrder;
    dest.nativeObject = nativeObject; // shared: the parser's source object (the validator reads it, and works on a copy where it would change it)
    dest.resourceDefinition = resourceDefinition;
    dest.webPath = webPath;
  }
  
  public boolean isIgnorePropertyOrder() {
    return ignorePropertyOrder;
  }

  public void setIgnorePropertyOrder(boolean ignorePropertyOrder) {
    this.ignorePropertyOrder = ignorePropertyOrder;
    if (children != null) {
      for (Element e : children) {
        e.setIgnorePropertyOrder(ignorePropertyOrder);
      }
    }
  }
  

  private String webPath;
  public boolean hasWebPath() {
    return webPath != null;
  }
  public String getWebPath() {
    return webPath;
  }
  public void setWebPath(String webPath) {
    this.webPath = webPath;
  }

  public String getTranslation(String lang) {
    for (Element e : getChildList()) {
      if (e.fhirType().equals("Extension")) {
        String url = e.getNamedChildValue("url", false);
        if (ExtensionDefinitions.EXT_TRANSLATION.equals(url)) {
          String l = null;
          String v = null;
          for (Element g : e.getChildList()) {
            if (g.fhirType().equals("Extension")) {
              String u = g.getNamedChildValue("url", false);
              if ("lang".equals(u)) {
                l = g.getNamedChildValue("value", false);
              } else if ("value".equals(u)) {
                v = g.getNamedChildValue("value", false);
              }
            }
          }
          if (LanguageUtils.langsMatch(lang, l)) {
            return v;
          }
        }
      }
    }
    return null;
  }

  public String getBasePath() {
    // a resource can implement more than one interface: use the first one that defines this element
    for (Extension ext : property.getStructure().getExtensionsByUrl(ExtensionDefinitions.EXT_RESOURCE_IMPLEMENTS)) {
      String implemented = ext.hasValue() ? ext.getValue().primitiveValue() : null;
      StructureDefinition sd = implemented == null ? null : property.getContext().fetchResource(StructureDefinition.class, implemented, VersionResolutionRules.defaultRule());
      if (sd != null) {
        ElementDefinition ed = sd.getSnapshot().getElementByPath(property.getDefinition().getPath().replace(property.getStructure().getType(), sd.getType()));
        if (ed != null) {
          return ed.getBase().getPath();
        }
      }
    }
    return property.getDefinition().getBase().getPath();
  }

  public void setTranslation(String lang, String translation) {
    for (Element e : getChildList()) {
      if (e.fhirType().equals("Extension")) {
        String url = e.getNamedChildValue("url", false);
        if (ExtensionDefinitions.EXT_TRANSLATION.equals(url)) {
          String l = null;
          Element v = null;
          for (Element g : e.getChildList()) {
            if (g.fhirType().equals("Extension")) {
              String u = g.getNamedChildValue("url", false);
              if ("lang".equals(u)) {
                l = g.getNamedChildValue("value", false);
              } else if ("value".equals(u)) {
                v = g.getNamedChild("value", false);
              }
            }
          }
          if (LanguageUtils.langsMatch(lang, l)) {
            if (v == null) {
              Element ext = e.addElement("extension");
              ext.addElement("url").setValue("value");
              ext.addElement("valueString").setValue(translation);
            } else {
              v.setValue(translation);
            }
          }
        }
      }
    }
    Element t = addElement("extension");
    t.addElement("url").setValue(ExtensionDefinitions.EXT_TRANSLATION);

    Element ext = t.addElement("extension");
    ext.addElement("url").setValue("lang");
    ext.addElement("valueCode").setValue(lang);
   
    ext = t.addElement("extension");
    ext.addElement("url").setValue("content");
    ext.addElement("valueString").setValue(translation);
  }

  @Override
  public String getListName() {
    if (getProperty().getName().endsWith("[x]")) {
      String n = getProperty().getName();
      return n.substring(0, n.length()-3);
    } else {
      return getName();
    }
  }

  public FhirFormat getFormat() {
    return format;
  }

  public Element setFormat(FhirFormat format) {
    this.format = format;
    return this;
  }

  public Object getNativeObject() {
    return nativeObject;
  }

  public Element setNativeObject(Object nativeObject) {
    this.nativeObject = nativeObject;
    return this;
  }

  public void removeExtension(String url) {
    if (children != null) {
      List<Element> rem = new ArrayList<>();
      for (Element e : children) {
        if ("extension".equals(e.getName()) && url.equals(e.getChildValue("url"))) {
          rem.add(e);
        }
      }
      children.removeAll(rem);
    }
  }

  public void addSliceDefinition(StructureDefinition profile, ElementDefinition definition, ElementDefinition slice) {
    if (sliceDefinitions == null) {
      sliceDefinitions = new ArrayList<>();
    }
    sliceDefinitions.add(new SliceDefinition(profile, definition, slice));
  }

  public boolean hasSlice(StructureDefinition sd, String sliceName) {
    if (sliceDefinitions != null) {
      for (SliceDefinition def : sliceDefinitions) {
        if (def.profile == sd && sliceName.equals(def.definition.getSliceName())) {
          return true;
        }
      }
    }
    return false;
  }

  public FhirPublication getFHIRPublicationVersion() {
    return FhirPublication.fromCode(property.getStructure().getVersion());
  }

  public void setElided(boolean elided) {
    this.elided = elided;
  }

  public boolean isElided() {
    return this.elided;
  }
  
  public void stripLocations() {
    line = -1;
    col = -1;
    if (children != null) {
      for (Element child : children) {
        child.stripLocations();
      }
    }
  }

  public void sortChildren(Comparator<Element> sorter) {
    if (children != null) {
      children.sort(sorter);
    }
  }

  public String getStatedResourceId() {
    for (Property p : getProperty().getChildProperties(null)) {
      if (ExtensionUtilities.readBoolExtension(p.getDefinition(), ExtensionDefinitions.EXT_USE_AS_RESOURCE_ID)) {
        return getNamedChildValue(p.getName());
      }
    }
    return null;
  }

  public boolean isElementForPath(String... paths) {
    for (String s : paths) {
      if (s.equals(property.getDefinition().getBase().getPath())) {
        return true;
      }
    }
    return false;
  }


  //---- xhtml handling -------

  public XhtmlNode getXhtml() {
    return xhtml;
  }

  /**
   * what's going on here is that round-tripping through the XHTML model changes the source
   * that matters for digital signatures
   * so we check: if the xhtml tree has changed since we parsed it, then we return the current
   * but if it hasn't, we return the original source
   *
   * note that we do consider the original source as canonical if it's provided
   *
   * @return
   */
  public String getXhtmlSource(boolean canonical) {
    if (xhtml == null) {
      return xhtmlSource;
    }
    String currentXhtml = new XhtmlComposer(true, false).compose(xhtml);
    if (currentXhtml.hashCode() != xhtmlOutputHash || xhtmlSource == null) {
      if (canonical) {
        return new XhtmlComposer(true, false).setCanonical(true).compose(xhtml);
      } else {
        return currentXhtml;
      }
    } else {
      return xhtmlSource;
    }
  }


  public boolean isXhtml() {
    return "xhtml".equals(getType());
  }

  public Base setXhtml(XhtmlNode node) {
    setXhtml(node, null);
    return this;
  }

  public Element setXhtml(XhtmlNode xhtml, String source) {
    if (source == null && xhtml == null) {
      this.xhtml = null;
      this.xhtmlSource = null;
      this.xhtmlOutputHash = 0;
    } else {
      xhtmlSource = source;
      if (xhtml == null) {
        try {
          this.xhtml = new XhtmlParser().parse(xhtmlSource, "div");
        } catch (Exception e) {
          // nothing?
        }
      } else {
        this.xhtml = xhtml;
      }
      if (this.xhtml != null) {
        this.xhtmlOutputHash = new XhtmlComposer(true, false).compose(this.xhtml).hashCode();
      } else {
        this.xhtmlOutputHash = 0;
      }
    }
    return this;
  }

}
