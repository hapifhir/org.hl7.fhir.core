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


import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.ElementDefinition.PropertyRepresentation;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.formats.FormatUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.conformance.profile.StructureChildren;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.StringPair;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.List;


@Slf4j
public class Property {

  private IWorkerContext context;
	private ElementDefinition definition;
	private StructureDefinition structure;
  private TypeRefComponent type;

  // Derived metadata, cached on first use. These are pure functions of definition (and, for
  // the namespace, structure), neither of which changes for the life of a Property, and
  // Property instances are themselves cached per structure/path, for the context (see StructureChildren). Deriving
  // them is not cheap - each one tests for an extension on the ElementDefinition and most then
  // take a substring of the path - and the parsers ask for them once per child per element.
  // Races between threads are benign: two threads compute the same value and store the same
  // result. The byte fields are tri-state: 0 = not yet computed, 1 = false, 2 = true.
  private String cachedName;
  private String cachedJsonName;
  private String cachedUnderscoreJsonName;
  private String cachedXmlName;
  private String cachedXmlNamespace;
  private byte cachedHasJsonName;
  private byte cachedIsList;
  private byte cachedIsJsonList;
  // getType(elementName) result. Only one branch of getType depends on elementName - the choice
  // where the declared types differ - so cacheability is decided from the definition alone,
  // before elementName is looked at. null is a legitimate result, hence the NULL_TYPE marker, and
  // nothing is stored on the paths that throw. It's one volatile field (not a value + a flag) so that
  // another thread can never see 'cached' without also seeing the value
  private static final Object NULL_TYPE = new Object();
  private volatile Object cachedTypeName; // null: not cached yet

  public Property(IWorkerContext context, ElementDefinition definition, StructureDefinition structure) {
    this.context = context;
    this.definition = definition;
    this.structure = structure;
  }

  public Property(IWorkerContext context, ElementDefinition definition, StructureDefinition structure, String type) {
    this.context = context;
    this.definition = definition;
    this.structure = structure;
    for (TypeRefComponent tr : definition.getTypeList()) {
      if (tr.getWorkingCode().equals(type)) {
        this.type = tr;
      }
    }
  }

	public String getName() {
    String name = cachedName;
    if (name == null) {
      if (hasJsonName()) {
        name = ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED);
      }
      if (name == null) { // no json name, or a json name extension that has no value
        name = definition.getPath().substring(definition.getPath().lastIndexOf(".")+1);
      }
      cachedName = name;
    }
    return name;
	}

  public String getJsonName() {
    String name = cachedJsonName;
    if (name == null) {
      if (hasJsonName()) {
        name = ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED);
      }
      if (name == null) { // no json name, or a json name extension that has no value
        name = getName();
      }
      cachedJsonName = name;
    }
    return name;
  }

  /**
   * The json name prefixed with '_', which is where the extensions and id of a primitive live.
   * The parser looks for this for every primitive property, so it is worth not rebuilding.
   */
  public String getUnderscoreJsonName() {
    String name = cachedUnderscoreJsonName;
    if (name == null) {
      cachedUnderscoreJsonName = name = "_" + getJsonName();
    }
    return name;
  }

  public String getXmlName() {
    String name = cachedXmlName;
    if (name == null) {
      cachedXmlName = name = determineXmlName();
    }
    return name;
  }

  private String determineXmlName() {
    if (definition.hasExtension(ExtensionDefinitions.EXT_XML_NAME)) {
      return ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_XML_NAME);
    } else if (definition.hasExtension(ExtensionDefinitions.EXT_XML_NAME_DEPRECATED)) {
      return ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_XML_NAME_DEPRECATED);
    } else {
      return getName();
    }
  }

  public String getXmlNamespace() {
    String ns = cachedXmlNamespace;
    if (ns == null) {
      cachedXmlNamespace = ns = determineXmlNamespace();
    }
    return ns;
  }

  private String determineXmlNamespace() {
    if (ExtensionUtilities.hasAnyOfExtensions(definition, ExtensionDefinitions.EXT_XML_NAMESPACE, ExtensionDefinitions.EXT_XML_NAMESPACE_DEPRECATED)) {
      return ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_XML_NAMESPACE, ExtensionDefinitions.EXT_XML_NAMESPACE_DEPRECATED);
    } else if (ExtensionUtilities.hasAnyOfExtensions(structure, ExtensionDefinitions.EXT_XML_NAMESPACE, ExtensionDefinitions.EXT_XML_NAMESPACE_DEPRECATED)) {
      return ExtensionUtilities.readStringExtension(structure, ExtensionDefinitions.EXT_XML_NAMESPACE, ExtensionDefinitions.EXT_XML_NAMESPACE_DEPRECATED);
    } else {
      return FormatUtilities.FHIR_NS;
    }
  }
	
	public ElementDefinition getDefinition() {
		return definition;
	}

	public String getType() {
	  if (type != null) {
	    return type.getWorkingCode();
	  } else  if (definition.getTypeList().size() == 0)
			return null;
		else if (definition.getTypeList().size() > 1) {
			String tn = definition.getTypeList().get(0).getWorkingCode();
			for (int i = 1; i < definition.getTypeList().size(); i++) {
				if (!tn.equals(definition.getTypeList().get(i).getWorkingCode()))
					return null; // though really, we shouldn't get here - type != null when definition.getType.size() > 1, or it should be
			}
			return tn;
		} else
			return definition.getTypeList().get(0).getWorkingCode();
	}

	public String getType(String elementName) {
	  Object cached = cachedTypeName;
	  if (cached != null) {
	    return cached == NULL_TYPE ? null : (String) cached;
	  }
	  String result = determineType(elementName);
	  if (typeIsIndependentOfElementName()) {
	    cachedTypeName = result == null ? NULL_TYPE : result;
	  }
	  return result;
	}

	/**
	 * Whether getType's answer is the same whatever elementName it is given. The only branch that
	 * reads elementName is the '[x]' choice below, reached when the resolved definition declares
	 * more than one distinct type code. Content references resolve to another definition, so those
	 * are left uncached rather than resolved twice here.
	 */
	private boolean typeIsIndependentOfElementName() {
	  if (type != null || !definition.getPath().contains(".")) {
	    return true;
	  }
	  if (definition.hasContentReference()) {
	    return false;
	  }
	  if (definition.getTypeList().size() <= 1) {
	    return true;
	  }
	  String t = definition.getTypeList().get(0).getCode();
	  for (TypeRefComponent tr : definition.getTypeList()) {
	    if (!t.equals(tr.getCode())) {
	      return false;
	    }
	  }
	  return true;
	}

	private String determineType(String elementName) {
	  if (type != null) {
      return type.getWorkingCode();
    } 
	  if (!definition.getPath().contains("."))
      return definition.getPath();
    ElementDefinition ed = definition;
    if (definition.hasContentReference()) {
      String url = null;
      String path = definition.getContentReference();
      if (!path.startsWith("#")) {
        if (path.contains("#")) {
          url = path.substring(0, path.indexOf("#"));
          path = path.substring(path.indexOf("#")+1);
        } else {
          throw new Error("Illegal content reference '"+path+"'");
        }
      } else {
        path = path.substring(1);
      }
      StructureDefinition sd = (url == null || url.equals(structure.getUrl())) ? structure : StructureChildren.of(context).findProfileStr(url, structure);
      if (sd == null) {
        throw new Error("Unknown Type in content reference '"+path+"'");        
      }
      boolean found = false;
      for (ElementDefinition d : sd.getSnapshot().getElementList()) {
        if (d.hasId() && d.getId().equals(path)) {
          found = true;
          ed = d;
        }
      }
      if (!found)
        throw new Error("Unable to resolve "+definition.getContentReference()+" at "+definition.getPath()+" on "+sd.getUrl());
    }
    if (ed.getTypeList().size() == 0)
			return null;
    else if (ed.getTypeList().size() > 1) {
      String t = ed.getTypeList().get(0).getCode();
			boolean all = true;
      for (TypeRefComponent tr : ed.getTypeList()) {
				if (!t.equals(tr.getCode()))
					all = false;
			}
			if (all)
				return t;
      String tail = ed.getPath().substring(ed.getPath().lastIndexOf(".")+1);
      if (tail.endsWith("[x]") && elementName != null && elementName.startsWith(tail.substring(0, tail.length()-3))) {
				String name = elementName.substring(tail.length()-3);
        return isPrimitive(lowFirst(name)) ? lowFirst(name) : name;        
			} else {
	      if (ExtensionUtilities.hasExtension(ed, "http://hl7.org/fhir/StructureDefinition/elementdefinition-defaulttype"))
	        return ExtensionUtilities.readStringExtension(ed, "http://hl7.org/fhir/StructureDefinition/elementdefinition-defaulttype");
        throw new Error("logic error, gettype when types > 1, name mismatch for "+elementName+" on at "+ed.getPath());
			}
    } else if (ed.getTypeList().get(0).getCode() == null) {
      if (Utilities.existsInList(ed.getId(), "Element.id", "Extension.url"))
        return "string";
      else
        return structure.getId();
		} else
      return ed.getTypeList().get(0).getWorkingCode();
	}

  public boolean typeIsConsistent(String typeName) {
    for (TypeRefComponent tr : definition.getTypeList()) {
      if (typeName.equals(tr.getWorkingCode()) || typeSpecializes(tr.getWorkingCode(), typeName)) {
        return true;
      }
    }
    return false;
  }

  
  private boolean typeSpecializes(String workingCode, String typeName) {
    if ("string".equals(typeName)) {
      return Utilities.existsInList(workingCode, "uri", "oid", "canonical", "url", "uuid", "id", "markdown");
    }
    if ("integer".equals(typeName)) {
      return Utilities.existsInList(workingCode, "positiveInt", "unsignedInt");
    }
    return false;
  }


  public boolean hasType(String typeName) {
    if (type != null) {
      return false; // ?
    } else if (definition.getTypeList().size() == 0) {
      return false;
    } else if (isJsonPrimitiveChoice()) { 
      for (TypeRefComponent tr : definition.getTypeList()) {
        if (typeName.equals(tr.getWorkingCode())) {
          return true;
        }
      }
      return false;
    } else if (definition.getTypeList().size() > 1) {
      String t = definition.getTypeList().get(0).getCode();
      boolean all = true;
      for (TypeRefComponent tr : definition.getTypeList()) {
        if (!t.equals(tr.getCode()))
          all = false;
      }
      if (all)
        return true;
      String tail = definition.getPath().substring(definition.getPath().lastIndexOf(".")+1);
      if (tail.endsWith("[x]") && typeName.startsWith(tail.substring(0, tail.length()-3))) {
//        String name = elementName.substring(tail.length()-3);
        return true;        
      } else
        return false;
    } else
      return true;
  }

	public StructureDefinition getStructure() {
		return structure;
	}

	/**
	 * Is the given name a primitive
	 * 
	 * @param E.g. "Observation.status"
	 */
	public boolean isPrimitiveName(String name) {
	  String code = getType(name);
      return isPrimitive(code);
	}

	/**
	 * Is the given type a primitive
	 * 
	 * @param E.g. "integer"
	 */
	public boolean isPrimitive(String code) {
	  return context.isPrimitiveType(code);
	}

	public boolean isPrimitive() {
	  return isPrimitive(getType());
	}
	private String lowFirst(String t) {
		return t.substring(0, 1).toLowerCase(java.util.Locale.ROOT)+t.substring(1);
	}

	public boolean isResource() {
	  if (type != null) {
	    String tc = type.getCode();
      return (("Resource".equals(tc) || "DomainResource".equals(tc)) || context.typeServices().isResource(tc));
	  } else if (definition.getTypeList().size() > 0) {
      String tc = definition.getTypeList().get(0).getCode();
      return definition.getTypeList().size() == 1 && (("Resource".equals(tc) || "DomainResource".equals(tc)) ||  context.typeServices().isResource(tc));
    }
	  else {
	    return !definition.getPath().contains(".") && structure != null && structure.getKind() == StructureDefinitionKind.RESOURCE;
	  }
	}

  public boolean isList() {
    byte v = cachedIsList;
    if (v == 0) {
      cachedIsList = v = !"1".equals(definition.getBase().hasMax() ? definition.getBase().getMax() : definition.getMax()) ? (byte) 2 : (byte) 1;
    }
    return v == 2;
  }

  /**
   * This handles a very special case: An extension used with json extensions in CDS hooks, 
   * where the extension definition, not the base, decides whether it's an array or not 
   * @return
   */
  public boolean isJsonList() {
    byte v = cachedIsJsonList;
    if (v == 0) {
      boolean list;
      if (hasJsonName()) {
        list = !"1".equals(definition.getMax());
      } else {
        list = !"1".equals(definition.getBase().hasMax() ? definition.getBase().getMax() : definition.getMax());
      }
      cachedIsJsonList = v = list ? (byte) 2 : (byte) 1;
    }
    return v == 2;
  }

  public boolean isBaseList() {
    return !"1".equals(definition.getBase().getMax());
  }

  public String getScopedPropertyName() {
    return definition.getBase().getPath();
  }

  private boolean isElementWithOnlyExtension(final ElementDefinition ed, final List<ElementDefinition> children) {
    boolean result = false;
    if (!ed.getTypeList().isEmpty()) {
      result = true;
      for (final ElementDefinition ele : children) {
        if (!ele.getPath().contains("extension")) {
          result = false;
          break;
        }
      }
    }
    return result;
  }
  
	public boolean IsLogicalAndHasPrimitiveValue(String name) {
//		if (canBePrimitive!= null)
//			return canBePrimitive;
		
  	if (structure.getKind() != StructureDefinitionKind.LOGICAL)
  		return false;
  	if (!hasType(name))
  		return false;
  	StructureDefinition sd = context.fetchResource(StructureDefinition.class, structure.getUrl().substring(0, structure.getUrl().lastIndexOf("/")+1)+getType(name), VersionResolutionRules.defaultRule());
  	if (sd == null)
  	  sd = context.fetchResource(StructureDefinition.class, ProfileUtilities.sdNs(getType(name), null), VersionResolutionRules.defaultRule());
    if (sd != null && sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE)
      return true;
  	if (sd == null || sd.getKind() != StructureDefinitionKind.LOGICAL)
  		return false;
  	for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
  		if (ed.getPath().equals(sd.getId()+".value") && ed.getTypeList().size() == 1 && isPrimitive(ed.getTypeList().get(0).getCode())) {
  			return true;
  		}
  	}
  	return false;
	}

  public boolean isChoice() {
    if (type != null) {
      return true;
    }
    if (definition.getTypeList().size() <= 1)
      return false;
    String tn = definition.getTypeList().get(0).getCode();
    for (int i = 1; i < definition.getTypeList().size(); i++) 
      if (!java.util.Objects.equals(definition.getTypeList().get(i).getCode(), tn))
        return true;
    return false;
  }


  public List<Property> getChildProperties(String elementName, String statedType) throws FHIRException {
    // what's worked out here is kept for the context, and shared by everything that parses with it
    StructureChildren structureChildren = StructureChildren.of(context);
    String cacheKey = childPropertiesKey(structureChildren, elementName, statedType);
    List<Property> cached = structureChildren.getProperties(cacheKey, structure, definition);
    if (cached != null) {
      return cached;
    }
    ElementDefinition ed = definition;
    StructureDefinition sd = structure;
    boolean isCDA = isCDAElement(structure);
    SourcedChildDefinitions children = structureChildren.getChildMap(sd, ed, false, null);
    String url = null;
    org.hl7.fhir.model.core.Element urlSrc = null;
    if (children.getList().isEmpty() || isElementWithOnlyExtension(ed, children.getList())) {
      // ok, find the right definitions
      String t = null;
      if (ed.getTypeList().size() == 1 && (statedType == null || !isCDA))
        t = ed.getTypeList().get(0).getWorkingCode();
      else if (ed.getTypeList().size() == 0)
        throw new Error("types == 0, and no children found on "+getDefinition().getPath());
      else {
        t = ed.getTypeList().get(0).getWorkingCode();
        boolean all = true;
        for (TypeRefComponent tr : ed.getTypeList()) {
          if (!java.util.Objects.equals(tr.getWorkingCode(), t)) {
            all = false;
            break;
          }
        }
        if (!all || (isCDA && statedType != null)) {
          // ok, it's polymorphic
          if (ed.hasRepresentation(PropertyRepresentation.TYPEATTR) || isCDA) {
            t = statedType;
            if (t == null && ExtensionUtilities.hasExtension(ed, "http://hl7.org/fhir/StructureDefinition/elementdefinition-defaulttype"))
              t = ExtensionUtilities.readStringExtension(ed, "http://hl7.org/fhir/StructureDefinition/elementdefinition-defaulttype");
            boolean ok = false;
            for (TypeRefComponent tr : ed.getTypeList()) { 
              if (tr.getWorkingCode().equals(t)) 
                ok = true;
              if (Utilities.isAbsoluteUrl(tr.getWorkingCode())) {
                StructureDefinition sdt = context.fetchResource(StructureDefinition.class, tr.getWorkingCode(), ExtensionUtilities.getVersionResolutionRules(tr.getCodeElement()));
                if (sdt != null && sdt.getTypeTail().equals(t)) {
                  url = tr.getWorkingCode();
                  ok = true;
                }
                if (!ok) {
                  sdt = findAncestor(t, sdt);
                  if (sdt != null) {
                    url = sdt.getUrl();
                    ok = true;
                  }
                }
              }
              if (ok) {
                break;
              }
            }
            if (!ok) {
              log.error("Type '"+t+"' (from '"+statedType+"') is not an acceptable type for '"+elementName+"' of type '"+ed.typeSummary()+"' on property "+definition.getPath());
              return new ArrayList<Property>();
            }
          } else {
            t = elementName.substring(tail(ed.getPath()).length() - 3);
            if (isPrimitive(lowFirst(t)))
              t = lowFirst(t);
          }
        }
      }
      if (!"xhtml".equals(t)) {
        for (TypeRefComponent aType: ed.getTypeList()) {
          if (aType.getWorkingCode() != null && aType.getWorkingCode().equals(t)) {
            if (aType.hasProfile() && aType.getProfileList().size() == 1) {
              url = aType.getProfileList().get(0).getValue();
              urlSrc = aType.getProfileList().get(0);
            } else {
              // if we've got a choice, then we fall back to ignore the profile,
              // and parsing on the base type. This is less efficient but we don't
              // know which type applies
              url = ProfileUtilities.sdNs(t, null);
            }
            break;
          }
        }
        if (url==null) {
          throw new FHIRException("Unable to find type " + t + " for element " + elementName + " with path " + ed.getPath());
        }
        sd = context.fetchResource(StructureDefinition.class, url, ExtensionUtilities.getVersionResolutionRules(urlSrc));
        if (sd == null)
          throw new DefinitionException("Unable to find definition '"+url+"' for type '"+t+"' for name '"+elementName+"' on property "+definition.getPath());
        children = structureChildren.getChildMap(sd, sd.getSnapshot().getElementList().get(0), false, null);
      }
    }
    List<Property> properties = new ArrayList<Property>();
    for (ElementDefinition child : children.getList()) {
      properties.add(new Property(context, child, sd));
    }
    // the list that's kept, which is another thread's if it got there first: everyone gets the same Property objects
    return structureChildren.keepProperties(cacheKey, structure, definition, properties);
  }

  // Whether the answer of getChildProperties depends on the name of the element, or on the type it states (an
  // xsi:type): worked out once, from the definitions. 0 = not yet worked out, 1 = no, 2 = yes. (As for the other
  // cached fields, a race between threads is benign: they work out the same thing)
  private byte cachedNameMatters;
  private byte cachedStatedTypeMatters;

  /**
   * What the child properties of this element are kept under: the element, and whichever of the element's name and
   * its stated type the answer depends on - and only those. The name and the stated type come from the content
   * being parsed, so they must not be part of the key when the answer doesn't depend on them: every different value
   * would be kept, for the life of the context. (When the answer does depend on one of them, it has to be one that
   * the definitions allow, or nothing is kept.) Null if the structure has no url, so there's nothing to keep it under.
   *
   * This follows how getChildProperties chooses the type; they have to agree
   */
  private String childPropertiesKey(StructureChildren structureChildren, String elementName, String statedType) {
    if (!structure.hasUrl()) {
      return null;
    }
    if (cachedNameMatters == 0) {
      boolean nameMatters = false;
      boolean statedTypeMatters = false;
      SourcedChildDefinitions children = structureChildren.getChildMap(structure, definition, false, null);
      boolean usesType = children.getList().isEmpty() || isElementWithOnlyExtension(definition, children.getList());
      if (usesType && !definition.getTypeList().isEmpty()) {
        boolean isCDA = isCDAElement(structure);
        String t = definition.getTypeList().get(0).getWorkingCode();
        boolean all = true;
        for (TypeRefComponent tr : definition.getTypeList()) {
          if (!java.util.Objects.equals(tr.getWorkingCode(), t)) {
            all = false;
            break;
          }
        }
        if (definition.hasRepresentation(PropertyRepresentation.TYPEATTR) || isCDA) {
          // the stated type is used when the types differ, and for CDA whenever there is one
          statedTypeMatters = !all || isCDA;
        } else {
          // the type comes from the name when the types differ (a choice: valueString, valueQuantity...)
          nameMatters = !all;
        }
      }
      cachedStatedTypeMatters = (byte) (statedTypeMatters ? 2 : 1);
      cachedNameMatters = (byte) (nameMatters ? 2 : 1);
    }
    return structure.getVUrl()+"#"+(definition.hasId() ? definition.getId() : definition.getPath())
        +(cachedNameMatters == 2 ? ":"+elementName : "")+(cachedStatedTypeMatters == 2 ? "/"+statedType : "");
  }

  private StructureDefinition findAncestor(String type, StructureDefinition sdt) {
    if (sdt != null) {
      StructureDefinition sd = context.fetchTypeDefinition(type);
      StructureDefinition t = sd;
      while (t != null) {
        if (t == sdt) {
          return sd; 
        }
        t = context.fetchResource(StructureDefinition.class, t.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRulesBase(t.getBaseDefinitionElement()));
      }
    }
    return null;
  }


  private boolean isCDAElement(StructureDefinition sd) {
    return sd.hasUrl() && sd.getUrl().startsWith(Constants.NS_CDA_ROOT);
  }


  protected List<Property> getChildProperties(TypeDetails type) throws DefinitionException {
    ElementDefinition ed = definition;
    StructureDefinition sd = structure;
    StructureChildren structureChildren = StructureChildren.of(context);
    SourcedChildDefinitions children = structureChildren.getChildMap(sd, ed, false, null);
    if (children.getList().isEmpty()) {
      // ok, find the right definitions
      String t = null;
      org.hl7.fhir.model.core.Element tSrc = null;
      if (ed.getTypeList().size() == 1) {
        t = ed.getTypeList().get(0).getCode();
        tSrc = ed.getTypeList().get(0).getCodeElement();
      } else if (ed.getTypeList().size() == 0) {
        throw new Error("types == 0, and no children found");
      } else {
        t = ed.getTypeList().get(0).getCode();
        tSrc = ed.getTypeList().get(0).getCodeElement();
        boolean all = true;
        for (TypeRefComponent tr : ed.getTypeList()) {
          if (!tr.getCode().equals(t)) {
            all = false;
            break;
          }
        }
        if (!all) {
          // ok, it's polymorphic
          t = type.getType();
          tSrc = null;
        }
      }
      if (!"xhtml".equals(t)) {
        sd = context.fetchResource(StructureDefinition.class, t, ExtensionUtilities.getVersionResolutionRulesBase(tSrc) );
        if (sd == null)
          throw new DefinitionException("Unable to find class '"+t+"' for name '"+ed.getPath()+"' on property "+definition.getPath());
        children = structureChildren.getChildMap(sd, sd.getSnapshot().getElementList().get(0), false, null);
      }
    }
    List<Property> properties = new ArrayList<Property>();
    for (ElementDefinition child : children.getList()) {
      properties.add(new Property(context, child, sd));
    }
    return properties;
  }

  private String tail(String path) {
    return path.contains(".") ? path.substring(path.lastIndexOf(".")+1) : path;
  }

  public Property getChild(String elementName, String childName) throws FHIRException {
    List<Property> children = getChildProperties(elementName, null);
    for (Property p : children) {
      if (p.getName().equals(childName)) {
        return p;
      }
    }
    return null;
  }

  public Property getChild(String name, TypeDetails type) throws DefinitionException {
    List<Property> children = getChildProperties(type);
    for (Property p : children) {
      if (p.getName().equals(name) || p.getName().equals(name+"[x]")) {
        return p;
      }
    }
    return null;
  }

  public Property getChild(String name) throws FHIRException {
    List<Property> children = getChildProperties(name, null);
    for (Property p : children) {
      if (p.getName().equals(name)) {
        return p;
      }
    }
    return null;
  }

  public Property getChildSimpleName(String elementName, String name) throws FHIRException {
    List<Property> children = getChildProperties(elementName, null);
    for (Property p : children) {
      if (p.getName().equals(name) || p.getName().equals(name+"[x]")) {
        return p;
      }
    }
    return null;
  }

  public IWorkerContext getContext() {
    return context;
  }

  @Override
  public String toString() {
    return definition.getPath();
  }


  public boolean isJsonKeyArray() {
    return definition.hasExtension(ExtensionDefinitions.EXT_JSON_PROP_KEY);
  }


  public String getJsonKeyProperty() {
    return ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_JSON_PROP_KEY);
  }


  public boolean hasTypeSpecifier() {
    return definition.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC);
  }


  public List<StringPair> getTypeSpecifiers() {
    List<StringPair> res = new ArrayList<>();
    for (Extension e : definition.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      res.add(new StringPair(ExtensionUtilities.readStringExtension(e,  "condition"), ExtensionUtilities.readStringExtension(e,  "type")));
    }
    return res;
  }


  public Property cloneToType(StructureDefinition sd) {
    Property res = new Property(context, definition.copy(Base64BinaryType.COPY_DATA), sd);
    res.definition.getTypeList().clear();
    res.definition.getTypeList().add(new TypeRefComponent(context.getModelContext(), sd.getUrl()));
    return res;
  }


  public boolean hasImpliedPrefix() {
    return definition.hasExtension(ExtensionDefinitions.EXT_IMPLIED_PREFIX);
  }


  public String getImpliedPrefix() {
    return ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_IMPLIED_PREFIX);
  }


  public boolean isNullable() {    
    return ExtensionUtilities.readBoolExtension(definition, ExtensionDefinitions.EXT_JSON_NULLABLE);
  }


  public String summary() {
    return structure.getUrl()+"#"+definition.getId();
  }


  public boolean canBeEmpty() {
    if (definition.hasExtension(ExtensionDefinitions.EXT_JSON_EMPTY)) {
      return !"absent".equals(ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_JSON_EMPTY));
    } else {
      return false;
    }
  }


  public boolean isLogical() {
    return structure.getKind() == StructureDefinitionKind.LOGICAL;
  }


  /**
   * @deprecated ContextUtilities is deprecated (see why there). Use getContext()
   * @return a new one each time
   */
  @Deprecated
  public ContextUtilities getContextUtils() {
    return new ContextUtilities(context);
  }

  public boolean isJsonPrimitiveChoice() {
    return ExtensionUtilities.readBoolExtension(definition, ExtensionDefinitions.EXT_JSON_PRIMITIVE_CHOICE);
  }

  public Object typeSummary() {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(" | ");
    for (TypeRefComponent t : definition.getTypeList()) {
      b.append(t.getCode());
    }
    return b.toString();
  }


  public boolean hasJsonName() {
    byte v = cachedHasJsonName;
    if (v == 0) {
      cachedHasJsonName = v = definition.hasExtension(ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED) ? (byte) 2 : (byte) 1;
    }
    return v == 2;
  }


  public boolean isTranslatable() {
    boolean ok = ExtensionUtilities.readBoolExtension(definition, ExtensionDefinitions.EXT_TRANSLATABLE);
    if (!ok && !definition.getPath().endsWith(".id") && !definition.getPath().endsWith(".linkId") && !Utilities.existsInList(definition.getBase().getPath(), "Resource.id", "Reference.reference", "Coding.version", "Identifier.value", "SampledData.offsets", "SampledData.data", "ContactPoint.value")) {
      String t = getType();
      ok = Utilities.existsInList(t, "string", "markdown");
    }
    if (Utilities.existsInList(pathForElement(getStructure().getType(), getDefinition().getBase().getPath()), "CanonicalResource.version")) {
      return false;
    }
    return ok;
  }  


  private String pathForElement(String type, String path) {
    // special case support for metadata elements prior to R5:
    if (context.typeServices().isCanonicalResource(type)) {
      String fp = path.replace(type+".", "CanonicalResource.");
      if (Utilities.existsInList(fp,
         "CanonicalResource.url", "CanonicalResource.identifier", "CanonicalResource.version", "CanonicalResource.name", 
         "CanonicalResource.title", "CanonicalResource.status", "CanonicalResource.experimental", "CanonicalResource.date",
         "CanonicalResource.publisher", "CanonicalResource.contact", "CanonicalResource.description", "CanonicalResource.useContext", 
         "CanonicalResource.jurisdiction"))  {
        return fp;
      }
    }
    return path; 
  }
  
  public String getXmlTypeName() {
    TypeRefComponent tr = type;
    if (tr == null) {
      // getTypeFirstRep() adds an empty type when there isn't one, and this is reading, not changing, the definition
      tr = definition.hasType() ? definition.getTypeFirstRep() : new TypeRefComponent();
    }
    if (tr.getWorkingCode() == null) {
      // the root element of a structure has no type: its type is the structure's
      return structure.getSnapshot().getElementFirstRep().getPath();
    }
    StructureDefinition sd = context.fetchTypeDefinition(tr.getWorkingCode());
    return sd.getSnapshot().getElementFirstRep().getPath();
  }


  public boolean isReference() {
    if (type != null) {
      return isRef(type);
    }
    for (TypeRefComponent tr : definition.getTypeList()) {
      boolean ref = isRef(tr);
      if (ref) {
        return true;
      }
    }
    return false;
  }


  private boolean isRef(TypeRefComponent tr) {
    return Utilities.existsInList(tr.getWorkingCode(), "Reference", "url", "uri", "canonical");
  }


  public boolean canBeType(String type) {
    for (TypeRefComponent tr : getDefinition().getTypeList()) {
      if (type.equals(tr.getWorkingCode())) {
        return true;
      }
    }
    return false;
  }

  public String getExtensionStyle() {
    ElementDefinition ed = getDefinition();
    if (ed.hasExtension(ExtensionDefinitions.EXT_EXTENSION_STYLE_NEW, ExtensionDefinitions.EXT_EXTENSION_STYLE_DEPRECATED)) {
      return ed.getExtensionString(ExtensionDefinitions.EXT_EXTENSION_STYLE_NEW, ExtensionDefinitions.EXT_EXTENSION_STYLE_DEPRECATED);
    }
    if (ed.getTypeList().size() == 1) {
      StructureDefinition sd = context.fetchTypeDefinition(ed.getTypeFirstRep().getWorkingCode());
      if (sd != null && sd.hasExtension(ExtensionDefinitions.EXT_EXTENSION_STYLE_NEW, ExtensionDefinitions.EXT_EXTENSION_STYLE_DEPRECATED)) {
        return sd.getExtensionString(ExtensionDefinitions.EXT_EXTENSION_STYLE_NEW, ExtensionDefinitions.EXT_EXTENSION_STYLE_DEPRECATED);
      }
    }
    return null;
  }
}