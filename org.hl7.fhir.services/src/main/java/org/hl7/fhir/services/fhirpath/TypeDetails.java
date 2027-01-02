package org.hl7.fhir.services.fhirpath;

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


import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;

import java.util.*;


public class TypeDetails {
  public class ProfiledTypeSorter implements Comparator<ProfiledType> {

    @Override
    public int compare(ProfiledType o1, ProfiledType o2) {
      return o1.uri.compareTo(o2.uri);
    }

  }

  public static final String FHIR_NS = "http://hl7.org/fhir/StructureDefinition/";
  public static final String FP_NS = "http://hl7.org/fhirpath/";
  public static final String FP_String = "http://hl7.org/fhirpath/System.String";
  public static final String FP_Boolean = "http://hl7.org/fhirpath/System.Boolean";
  public static final String FP_Integer = "http://hl7.org/fhirpath/System.Integer";
  public static final String FP_Decimal = "http://hl7.org/fhirpath/System.Decimal";
  public static final String FP_Quantity = "http://hl7.org/fhirpath/System.Quantity";
  public static final String FP_DateTime = "http://hl7.org/fhirpath/System.DateTime";
  public static final String FP_Time = "http://hl7.org/fhirpath/System.Time";
  public static final String FP_SimpleTypeInfo = "http://hl7.org/fhirpath/System.SimpleTypeInfo";
  public static final String FP_ClassInfo = "http://hl7.org/fhirpath/System.ClassInfo";
  public static final Set<String> FP_NUMBERS = new HashSet<String>(Arrays.asList(FP_Integer, FP_Decimal));

  public static class ProfiledType {
    @Override
    public String toString() {
      return uri;
    }

    private String uri;
    private List<String> profiles; // or, not and
    private List<ElementDefinition.ElementDefinitionBindingComponent> bindings;
    
    public ProfiledType(String n) {
      uri = ns(n); 
    }
    
    public String getUri() {
      return uri;
    }

    public boolean hasProfiles() {
      return profiles != null && profiles.size() > 0;
    }
    public List<String> getProfiles() {
      return profiles;
    }

    public boolean hasBindings() {
      return bindings != null && bindings.size() > 0;
    }
    public List<ElementDefinition.ElementDefinitionBindingComponent> getBindings() {
      return bindings;
    }

    public static String ns(String n) {
      return Utilities.isAbsoluteUrl(n) ? n : FHIR_NS+n;
    }

    public void addProfile(String profile) {
      if (profiles == null)
        profiles = new ArrayList<String>();
      profiles.add(profile);
    }

    public void addBinding(ElementDefinition.ElementDefinitionBindingComponent binding) {
      bindings = new ArrayList<ElementDefinition.ElementDefinitionBindingComponent>();
      bindings.add(binding);
    }

    public boolean hasBinding(ElementDefinition.ElementDefinitionBindingComponent b) {
      return false; // todo: do we need to do this?
    }

    public void addProfiles(List<CanonicalType> list) {
      if (profiles == null)
        profiles = new ArrayList<String>();
      for (UriType u : list)
        profiles.add(u.getValue());
    }
    public boolean isSystemType() {
      return uri.startsWith(FP_NS);
    }

    public String describeMin() {
      if (uri.startsWith(FP_NS)) {
        return uri.substring(FP_NS.length());
      }
      if (uri.startsWith("http://hl7.org/fhir/StructureDefinition/")) {
        return "FHIR."+uri.substring("http://hl7.org/fhir/StructureDefinition/".length());
      }
      return uri;
    }
    
  }
  
  private List<ProfiledType> types = new ArrayList<ProfiledType>();
  /**
   * the first of the types with each uri (there's only one, unless a constructor was given the same name twice), so that
   * looking a type up doesn't mean going through the list: the type of descendants() can have thousands of them.
   * Kept in step with types by append() and appendAll()
   */
  private final Map<String, ProfiledType> typesByUri = new HashMap<>();
  private ExpressionNode.CollectionStatus collectionStatus;
  private Set<String> targets; // or, not and, canonical urls
  private boolean choice;

  public TypeDetails(ExpressionNode.CollectionStatus collectionStatus, String... names) {
    super();
    this.collectionStatus = collectionStatus;
    for (String n : names) {
      append(new ProfiledType(n));
    }
  }
  public TypeDetails(ExpressionNode.CollectionStatus collectionStatus, Set<String> names) {
    super();
    this.collectionStatus = collectionStatus;
    for (String n : names) {
      addType(new ProfiledType(n));
    }
  }
  public TypeDetails(ExpressionNode.CollectionStatus collectionStatus, ProfiledType pt) {
    super();
    this.collectionStatus = collectionStatus;
    append(pt);
  }
  
  private TypeDetails() {
  }
  
  public String addType(String n) {
    ProfiledType pt = new ProfiledType(n);
    String res = pt.uri;
    addType(pt);
    return res;
  }
  public String addType(String n, String p) {
    ProfiledType pt = new ProfiledType(n);
    pt.addProfile(p);
    String res = pt.uri;
    addType(pt);
    return res;
  }
  
  public void addType(ProfiledType pt) {
    ProfiledType et = typesByUri.get(pt.uri);
    if (et != null) {
      if (et == pt) {
        return; // the same object: nothing to add (and its lists can't be added to themselves)
      }
      if (pt.profiles != null) {
        for (String p : pt.profiles) {
          if (et.profiles == null)
            et.profiles = new ArrayList<String>();
          if (!et.profiles.contains(p))
            et.profiles.add(p);
        }
      }
      if (pt.bindings != null) {
        for (ElementDefinition.ElementDefinitionBindingComponent b : pt.bindings) {
          if (et.bindings == null)
            et.bindings = new ArrayList<ElementDefinition.ElementDefinitionBindingComponent>();
          if (!et.hasBinding(b))
            et.bindings.add(b);
        }
      }
      return;
    }
    append(pt);
  }

  public void addType(ExpressionNode.CollectionStatus status, ProfiledType pt) {
    addType(pt);
    if (collectionStatus == null) {
      collectionStatus = status;      
    } else {
      switch (status) {
      case ORDERED:
        if (collectionStatus == ExpressionNode.CollectionStatus.SINGLETON) {
          collectionStatus = status;
        }
        break;
      case SINGLETON:
        break;
      case UNORDERED:
        collectionStatus = status;
        break;
      default:
        break;    
      }
    }
  }

  public void addTypes(Collection<String> names) {
    for (String n : names) 
      addType(new ProfiledType(n));
  }
  
  public boolean hasType(IWorkerContext context, String... tn) {
    for (String n: tn) {
      String t = ProfiledType.ns(n);
      if (typesContains(t))
        return true;
      if (Utilities.existsInList(n, "boolean", "string", "integer", "decimal", "Quantity", "dateTime", "time", "ClassInfo", "SimpleTypeInfo")) {
        t = FP_NS+"System."+Utilities.capitalize(n);
        if (typesContains(t)) {
          return true;
        }
      }
      t = ProfiledType.ns(n);
      StructureDefinition sd = context.fetchTypeDefinition(t);
      if (sd != null && sd.getKind() != StructureDefinition.StructureDefinitionKind.LOGICAL && Utilities.existsInList(sd.getType(), "boolean", "string", "integer", "decimal", "Quantity", "dateTime", "time")) {
        t = FP_NS+"System."+Utilities.capitalize(sd.getType());
        if (typesContains(t)) {
          return true;
        }
      }
    }
    for (String n: tn) {
      String id = n.contains("#") ? n.substring(0, n.indexOf("#")) : n;
      String tail = null;
      if (n.contains("#")) {
        tail = n.substring( n.indexOf("#")+1);
        tail = tail.substring(tail.indexOf("."));
      }
      List<StructureDefinition> list = new ArrayList<>();
      if (!Utilities.isAbsoluteUrl(n)) {
        list.addAll(context.fetchTypeDefinitions(n));
      } else {
        String t = ProfiledType.ns(n);
        StructureDefinition sd = context.fetchResource(StructureDefinition.class, t, VersionResolutionRules.defaultRule());
        if (sd != null) {
          list.add(sd);
        }
      }
      for (int i = 0; i < list.size(); i++) {
        StructureDefinition sd = list.get(i);
        while (sd != null) {
          if (tail == null && typesContains(sd.getUrl()))
            return true;
          if (tail == null && getSystemType(sd.getUrl()) != null && typesContains(getSystemType(sd.getUrl())))
            return true;
          if (tail != null && typesContains(sd.getUrl()+"#"+sd.getType()+tail))
            return true;
          if ("http://hl7.org/fhir/StructureDefinition/string".equals(sd.getUrl()) && typesContains(FP_String)) {
            return true; // this is work around for R3
          }
          if (sd.hasBaseDefinition()) {
            if (sd.getType().equals("uri"))
              sd = context.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/string", VersionResolutionRules.defaultRule());
            else
              sd = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), VersionResolutionRules.defaultRule());
          } else {
            sd = null;
          }
        }
      }
    }
    return false;
  }
  
  private String getSystemType(String url) {
    if (url.startsWith("http://hl7.org/fhir/StructureDefinition/")) {
      String code = url.substring(40);
      if (Utilities.existsInList(code, "string",  "boolean", "integer", "decimal", "dateTime", "time", "Quantity"))
        return FP_NS+"System."+Utilities.capitalize(code);
    }
    return null;
  }
  
  private boolean typesContains(String t) {
    return typesByUri.containsKey(t);
  }

  /** the only way a type goes into the list (see typesByUri) */
  private void append(ProfiledType pt) {
    types.add(pt);
    typesByUri.putIfAbsent(pt.uri, pt);
  }

  private void appendAll(List<ProfiledType> list) {
    for (ProfiledType pt : list) {
      append(pt);
    }
  }
  
  public void update(TypeDetails source) {
    for (ProfiledType pt : source.types)
      addType(pt);
    if (collectionStatus == null || collectionStatus == ExpressionNode.CollectionStatus.SINGLETON)
      collectionStatus = source.collectionStatus;
    else if (source.collectionStatus == ExpressionNode.CollectionStatus.UNORDERED)
      collectionStatus = source.collectionStatus;
    else
      collectionStatus = ExpressionNode.CollectionStatus.ORDERED;
    if (source.targets != null) {
      if (targets == null) {
        targets = new HashSet<>();
      }
      targets.addAll(source.targets);
    }
    if (source.isChoice()) {
      choice = true;
    }
  }
  
  public TypeDetails union(TypeDetails right) {
    TypeDetails result = new TypeDetails(null);
    if (right.collectionStatus == ExpressionNode.CollectionStatus.UNORDERED || collectionStatus == ExpressionNode.CollectionStatus.UNORDERED)
      result.collectionStatus = ExpressionNode.CollectionStatus.UNORDERED;
    else 
      result.collectionStatus = ExpressionNode.CollectionStatus.ORDERED;
    for (ProfiledType pt : types)
      result.addType(pt);
    for (ProfiledType pt : right.types)
      result.addType(pt);
    if (targets != null || right.targets != null) {
      result.targets = new HashSet<>();
      if (targets != null) {
        result.targets.addAll(targets);
      }
      if (right.targets != null) {
        result.targets.addAll(right.targets);
      }
    }

    return result;
  }
  
  public TypeDetails intersect(TypeDetails right) {
    TypeDetails result = new TypeDetails(null);
    if (right.collectionStatus == ExpressionNode.CollectionStatus.UNORDERED || collectionStatus == ExpressionNode.CollectionStatus.UNORDERED)
      result.collectionStatus = ExpressionNode.CollectionStatus.UNORDERED;
    else 
      result.collectionStatus = ExpressionNode.CollectionStatus.ORDERED;
    for (ProfiledType pt : types) {
      boolean found = false;
      for (ProfiledType r : right.types)
        found = found || pt.uri.equals(r.uri);
      if (found)
        result.addType(pt);
    }
    for (ProfiledType pt : right.types)
      result.addType(pt);
    if (targets != null && right.targets != null) {
      result.targets = new HashSet<>();
      for (String s : targets) {
        if (right.targets.contains(s)) {
          result.targets.add(s);
        }
      }
    }

    return result;
  }
  
  public boolean hasNoTypes() {
    return types.isEmpty();
  }
  public Set<String> getTypes() {
    Set<String> res = new HashSet<String>();
    for (ProfiledType pt : types)
      res.add(pt.uri);
    return res;
  }
  public TypeDetails toSingleton() {
    TypeDetails result = new TypeDetails(ExpressionNode.CollectionStatus.SINGLETON);
    result.appendAll(types);
    return result;
  }
  public TypeDetails toOrdered() {
    TypeDetails result = new TypeDetails(ExpressionNode.CollectionStatus.ORDERED);
    result.appendAll(types);
    return result;
  }
  public TypeDetails toUnordered() {
    TypeDetails result = new TypeDetails(ExpressionNode.CollectionStatus.UNORDERED);
    result.appendAll(types);
    return result;
  }
  public ExpressionNode.CollectionStatus getCollectionStatus() {
    return collectionStatus;
  }
  
  private boolean hasType(ProfiledType pt) {
    return hasType(pt.uri);
  }
  
  public boolean hasType(String n) {
    String t = ProfiledType.ns(n);
    if (typesContains(t))
      return true;
    if (Utilities.existsInList(n, "boolean", "string", "integer", "decimal", "Quantity", "date", "dateTime", "time", "ClassInfo", "SimpleTypeInfo")) {
      t = FP_NS+"System."+Utilities.capitalize(n);
      if (typesContains(t))
        return true;
    }
    return false;
  }
  
  public boolean hasType(Set<String> tn) {
    for (String n: tn) {
      String t = ProfiledType.ns(n);
      if (typesContains(t))
        return true;
      if (Utilities.existsInList(n, "boolean", "string", "integer", "decimal", "Quantity", "dateTime", "time", "ClassInfo", "SimpleTypeInfo")) {
        t = FP_NS+"System."+Utilities.capitalize(n);
        if (typesContains(t))
          return true;
      }
    }
    return false;
  }
  
  public String describe() {
    return Utilities.sorted(getTypes()).toString();
  }
  
  public String describeMin() {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ProfiledType pt : sortedTypes(types))
      b.append(pt.describeMin());
    return b.toString();
  }
  
  private List<ProfiledType> sortedTypes(List<ProfiledType> types2) {
    List<ProfiledType> list = new ArrayList<>(types2);
    Collections.sort(list, new ProfiledTypeSorter());
    return list;
  }
  
  public String getType() {
    for (ProfiledType pt : types)
      return pt.uri;
    return null;
  }

  /**
   * Converts a FHIRPath system type identifier to a FHIR type name.
   * Other type identifiers are unchanged; this does not resolve a StructureDefinition.
   * The R5 SQL Validator (org.hl7.fhir.r5.utils.sql.Validator.typeName) could be refactored
   * to reuse this conversion while retaining its SQL-specific namespace and backbone handling.
   */
  public static String FhirTypeName(String type) {
    String prefix = FP_NS + "System.";
    if (type != null && type.startsWith(prefix)) {
      String name = type.substring(prefix.length());
      if (name.isEmpty()) {
        throw new DefinitionException("FHIRPath system type name is missing: " + type);
      }
      return "Quantity".equals(name) ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }
    return type;
  }
  
  @Override
  public String toString() {
    return (collectionStatus == null ? collectionStatus.SINGLETON.toString() : collectionStatus.toString()) + getTypes().toString();
  }
  public String getTypeCode() throws DefinitionException {
    if (types.size() != 1)
      throw new DefinitionException("Multiple types? ("+types.toString()+")");
    for (ProfiledType pt : types)
      if (pt.uri.startsWith("http://hl7.org/fhir/StructureDefinition/"))
        return pt.uri.substring(40);
      else
        return pt.uri;
    return null;
  }
  public List<ProfiledType> getProfiledTypes() {
    return types;
  }
  public boolean hasBinding() {
    for (ProfiledType pt : types) {
      if (pt.hasBindings())
        return true;
    }
    return false;
  }
  public ElementDefinition.ElementDefinitionBindingComponent getBinding() {
    for (ProfiledType pt : types) {
      for (ElementDefinition.ElementDefinitionBindingComponent b : pt.getBindings())
        return b;
    }
    return null;
  }
 

  public void addTarget(String url) {
    if (targets == null) {
      targets = new HashSet<>();
    }
    targets.add(url);
  }
  public Set<String> getTargets() {
    return targets;
  }
  public boolean typesHaveTargets() {
    for (ProfiledType pt : types) {
      if (Utilities.existsInList(pt.getUri(), "Reference", "CodeableReference", "canonical",  "http://hl7.org/fhir/StructureDefinition/Reference", "http://hl7.org/fhir/StructureDefinition/CodeableReference", "http://hl7.org/fhir/StructureDefinition/canonical")) {
        return true;
      }
    }
    return false;
  }
  public void addTargets(Set<String> src) {
    if (src != null) {
      for (String s : src) {
        addTarget(s);
      }
    }
    
  }
  public TypeDetails copy() {
    TypeDetails td = new TypeDetails();
    td.appendAll(types);
    td.collectionStatus = collectionStatus;
    if (targets != null ) {
      td.targets = new HashSet<>();
      td.targets.addAll(targets);
    }
    return td;
  }
  
  public boolean matches(TypeDetails other) {
    boolean result = collectionStatus == other.collectionStatus && types.equals(other.types);
    if (targets == null) {
      return result && other.targets == null;
    } else {
      return result && targets.equals(other.targets);
    }
    
  }
  public void addTypes(TypeDetails other) {
    if (other.collectionStatus != ExpressionNode.CollectionStatus.SINGLETON) {
      if (other.collectionStatus == ExpressionNode.CollectionStatus.UNORDERED || collectionStatus == ExpressionNode.CollectionStatus.UNORDERED) {
        collectionStatus = ExpressionNode.CollectionStatus.UNORDERED;
      } else {
        collectionStatus = ExpressionNode.CollectionStatus.ORDERED;
      }
    }
    for (ProfiledType pt : other.types) {
      addType(pt);
    }
    if (other.targets != null) {
      if (targets == null) {
        targets = new HashSet<>();
      }
      targets.addAll(other.targets);
    }
  }
  
  public boolean contains(TypeDetails other) {
    // TODO Auto-generated method stub
    if (other.collectionStatus != collectionStatus) {
      return false;
    }
    for (ProfiledType pt : other.types) {
      if (!hasType(pt)) {
        return false;
      }
    }
    return true;
  }
  public static TypeDetails empty() {
    return new TypeDetails(ExpressionNode.CollectionStatus.SINGLETON);
  }
  public boolean isList() {
    return collectionStatus != null && collectionStatus.isList();
  }
  
  // for SQL-on-FHIR: warnings when .ofType() is not paired with a choice element
  public void setChoice(boolean b) {
    choice = true;
  }
  public boolean isChoice() {
    return choice;
  }
  public boolean isEmpty() {
    return types.isEmpty();
  }
  public List<String> getProfiles(String t) {
    t = ProfiledType.ns(t);
    for (ProfiledType pt : types) {
      if (t.equals(pt.uri)) {
        return pt.getProfiles();
      }
    }
    return new ArrayList<String>();
  }
  
}