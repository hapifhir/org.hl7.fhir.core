package org.hl7.fhir.r5.terminologies;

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
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.r5.context.IWorkerContext;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.extensions.ExtensionUtilities;
import org.hl7.fhir.r5.model.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.r5.model.CodeSystem.ConceptDefinitionDesignationComponent;
import org.hl7.fhir.r5.model.CodeSystem.ConceptPropertyComponent;
import org.hl7.fhir.r5.model.CodeSystem.PropertyComponent;
import org.hl7.fhir.r5.model.CodeSystem.PropertyType;
import org.hl7.fhir.r5.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.terminologies.providers.SpecialCodeSystem;
import org.hl7.fhir.r5.utils.CanonicalResourceUtilities;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.MarkDownProcessor;
import org.hl7.fhir.utilities.StandardsStatus;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.regex.RegexTimeout;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

@Slf4j
public class CodeSystemUtilities extends TerminologyUtilities {

  public static class CodeSystemSorter implements Comparator<CodeSystem> {

    @Override
    public int compare(CodeSystem o1, CodeSystem o2) {
      String url1 = o1.getUrl();
      String url2 = o2.getUrl();
      int c = compareString(url1, url2);
      if (c == 0) {
        String ver1 = o1.getVersion();
        String ver2 = o2.getVersion();
        c = VersionUtilities.compareVersions(ver1, ver2);
        if (c == 0) {
          String d1 = o1.getDateElement().asStringValue();
          String d2 = o2.getDateElement().asStringValue();
          c = compareString(url1, url2);
        }
      }
      return c;
    }

    private int compareString(String s1, String s2) {
      if (s1 == null) {
        return s2 == null ? 0 : 1;
      } else {
        return s1.compareTo(s2);
      }
    }

  }


  
  public static class SystemReference {
    private String link;
    private String text;
    private boolean local;
    
    public SystemReference(String text, String link) {
      super();
      this.link = link;
      this.text = text;
    }
    public SystemReference(String text, String link, boolean local) {
      super();
      this.link = link;
      this.text = text;
      this.local = local;
    }
    
    public String getLink() {
      return link;
    }
    public String getText() {
      return text;
    }
    public boolean isLocal() {
      return local;
    }
    
  }

  public static class ConceptDefinitionComponentSorter implements Comparator<ConceptDefinitionComponent> {

    @Override
    public int compare(ConceptDefinitionComponent o1, ConceptDefinitionComponent o2) {
      return o1.hasCode() ? o1.getCode().compareToIgnoreCase(o2.getCode()) : 0;
    }

  }

  public static final String USER_DATA_CROSS_LINK = "cs.utils.cross.link";
  public static final String USER_DATA_CROSS_LINKED = "cs.utils.cross.linked"; // on a CodeSystem: its concepts have been cross-linked (see crossLinkCodeSystem)

  /**
   * Walks the concepts of a code system for rendering, re-arranging the top level concepts under the
   * parents that properties say they have (see {@link CodeSystemHierarchy}).
   * <p>
   * The navigator keeps track of which concepts it has already returned, so it is for one rendering of
   * the code system only. The analysis it works from doesn't change, and can be shared and cached.
   */
  public static class CodeSystemNavigator {

    private final CodeSystem cs;
    private final CodeSystemHierarchy hierarchy;
    private final Set<String> processed = new HashSet<>();

    public CodeSystemNavigator(@Nonnull CodeSystem cs) {
      this(cs, new CodeSystemHierarchy(cs));
    }

    public CodeSystemNavigator(@Nonnull CodeSystem cs, @Nonnull CodeSystemHierarchy hierarchy) {
      if (hierarchy.getCodeSystem() != cs) {
        throw new IllegalArgumentException("The hierarchy was built for a different CodeSystem object");
      }
      this.cs = cs;
      this.hierarchy = hierarchy;
    }

    public CodeSystemHierarchy getHierarchy() {
      return hierarchy;
    }

    public boolean isRestructure() {
      return hierarchy.isRestructure();
    }

    public List<ConceptDefinitionComponent> getConcepts(ConceptDefinitionComponent context) {
      if (context == null) {
        if (isRestructure()) {
          List<ConceptDefinitionComponent> res = new ArrayList<>();
          for (ConceptDefinitionComponent cd : hierarchy.getRoots()) {
            res.add(cd);
            processed.add(cd.getCode());
          }
          return res;
        } else {
          return cs.getConcept();
        }
      } else {
        if (isRestructure()) {
          List<ConceptDefinitionComponent> res = new ArrayList<>();
          for (ConceptDefinitionComponent cd : context.getConcept()) {
            res.add(cd);
            processed.add(cd.getCode());
          }
          for (ConceptDefinitionComponent cd : hierarchy.getStatedChildren(context.getCode())) {
            if (!processed.contains(cd.getCode())) {
              res.add(cd);
              processed.add(cd.getCode());
            }
          }
          return res;
        } else {
          return context.getConcept();
        }
      }
    }

    /**
     * @return the concepts that are stated to be children of the context, but that have already been
     * returned somewhere else (because they have more than one parent)
     */
    public List<ConceptDefinitionComponent> getOtherChildren(@Nonnull ConceptDefinitionComponent context) {
      List<ConceptDefinitionComponent> res = new ArrayList<>();
      for (ConceptDefinitionComponent cd : hierarchy.getStatedChildren(context.getCode())) {
        if (processed.contains(cd.getCode())) {
          res.add(cd);
        }
      }
      return res;
    }
  }


  /** The prefix of the uris of the standard concept properties (http://hl7.org/fhir/concept-properties) */
  public static final String CONCEPT_PROPERTIES = "http://hl7.org/fhir/concept-properties#";

  /**
   * Whether the concept is not selectable (aka abstract): it has a boolean property with the value true
   * that is the code system's notSelectable property.
   *
   * This is on the expansion hot path, so it only looks at the code system's property declarations for
   * the concept's boolean properties (most concepts have none) rather than working out the property codes up front
   */
  public static boolean isNotSelectable(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def) {
    for (ConceptPropertyComponent p : def.getProperty()) {
      if (p.hasValue() && p.getValue() instanceof BooleanType && ((BooleanType) p.getValue()).booleanValue() && isNotSelectableProperty(cs, p.getCode())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a concept property code is the code system's code for the standard notSelectable property
   * (or its aliases abstract and not-selectable): see isStandardProperty
   */
  private static boolean isNotSelectableProperty(@Nonnull CodeSystem cs, String code) {
    return isStandardProperty(cs, code, "notSelectable", "abstract", "not-selectable");
  }

  /**
   * The concept's notSelectable property, by whatever code the code system gives it, or null if it
   * doesn't have one
   */
  public static ConceptPropertyComponent getNotSelectableProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def) {
    for (ConceptPropertyComponent p : def.getProperty()) {
      if (isNotSelectableProperty(cs, p.getCode())) {
        return p;
      }
    }
    return null;
  }

  /**
   * Whether a concept property code is the code system's code for one of the standard concept
   * properties (http://hl7.org/fhir/concept-properties#[name]). A property declared with the
   * standard uri counts whatever code it was given. A property declared with a different uri is a
   * different property, and doesn't count, whatever its code. Otherwise (not declared, or declared
   * with no uri) the standard code, and any aliases, are recognised by the code alone
   */
  public static boolean isStandardProperty(@Nonnull CodeSystem cs, String code, @Nonnull String name, String... aliases) {
    if (code == null) {
      return false;
    }
    PropertyComponent pc = cs.getProperty(code);
    if (pc != null && pc.hasUri()) {
      return (CONCEPT_PROPERTIES + name).equals(pc.getUri());
    }
    if (name.equals(code)) {
      return true;
    }
    for (String a : aliases) {
      if (a.equals(code)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether the code system declares the code of a standard concept property for a property of its
   * own (with a different uri). A filter on that code is then a filter on the code system's property
   */
  public static boolean redefinesStandardProperty(@Nonnull CodeSystem cs, @Nonnull String name) {
    PropertyComponent pc = cs.getProperty(name);
    return pc != null && pc.hasUri() && !(CONCEPT_PROPERTIES + name).equals(pc.getUri());
  }

  private static String primitiveValue(ConceptPropertyComponent p) {
    return p.hasValue() && p.getValue().isPrimitive() ? p.getValue().primitiveValue() : null;
  }

  public static boolean isNotSelectable(@Nonnull CodeSystem cs, @Nonnull String code) {
    ConceptDefinitionComponent cd = findCode(cs.getConcept(), code);
    return cd == null ? false : isNotSelectable(cs, cd);
  }

  public static void setNotSelectable(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent concept) throws FHIRFormatError {
    defineNotSelectableProperty(cs);
    ConceptPropertyComponent p = getProperty(concept, "notSelectable");
    if (p != null)
      p.setValue(new BooleanType(true));
    else
      concept.addProperty().setCode("notSelectable").setValue(new BooleanType(true));    
  }

  public static void setProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent concept, @Nonnull String code, @Nonnull DataType value) throws FHIRFormatError {
    defineProperty(cs, code, propertyTypeForValue(value));
    ConceptPropertyComponent p = getProperty(concept,  code);
    if (p != null)
      p.setValue(value);
    else
      concept.addProperty().setCode(code).setValue(value);    
  }
  
  public static void setProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent concept, @Nonnull String url, @Nonnull String code, @Nonnull DataType value) throws FHIRFormatError {
    defineProperty(cs, code, propertyTypeForValue(value), url);
    ConceptPropertyComponent p = getProperty(concept,  code);
    if (p != null)
      p.setValue(value);
    else
      concept.addProperty().setCode(code).setValue(value);    
  }
  

  private static PropertyType propertyTypeForValue(DataType value) {
    if (value instanceof BooleanType) {
      return PropertyType.BOOLEAN;
    }
    if (value instanceof CodeType) {
      return PropertyType.CODE;
    }
    if (value instanceof Coding) {
      return PropertyType.CODING;
    }
    if (value instanceof DateTimeType) {
      return PropertyType.DATETIME;
    }
    if (value instanceof DecimalType) {
      return PropertyType.DECIMAL;
    }
    if (value instanceof IntegerType) {
      return PropertyType.INTEGER;
    }
    if (value instanceof StringType) {
      return PropertyType.STRING;
    }
    throw new Error("Unknown property type "+value.getClass().getName());
  }

  private static String defineProperty(CodeSystem cs, String code, PropertyType pt) {
    String url = "http://hl7.org/fhir/concept-properties#"+code;
    return defineProperty(cs, code, pt, url);
  }
  private static String defineProperty(CodeSystem cs, String code, PropertyType pt, String url) {
    for (PropertyComponent p : cs.getProperty()) {
      if (p.hasCode() && p.getCode().equals(code)) {
        if (!p.getUri().equals(url)) {
          throw new Error("URI mismatch for code "+code+" url = "+p.getUri()+" vs "+url);
        }
        if (!p.getType().equals(pt)) {
          throw new Error("Type mismatch for code "+code+" type = "+p.getType()+" vs "+pt);
        }
        return code;
      }
    }
    cs.addProperty().setCode(code).setUri(url).setType(pt).setUri(url);
    return code;
  }

  public static void defineNotSelectableProperty(@Nonnull CodeSystem cs) {
    defineCodeSystemProperty(cs, "notSelectable", "Indicates that the code is abstract - only intended to be used as a selector for other concepts", PropertyType.BOOLEAN);
  }


  public enum ConceptStatus {
    Active, Experimental, Deprecated, Retired;

    public String toCode() {
      switch (this) {
      case Active: return "active";
      case Experimental: return "experimental";
      case Deprecated: return "deprecated";
      case Retired: return "retired";
      default: return null;
      }
    }
  }

  public static void setStatus(@Nonnull CodeSystem cs, ConceptDefinitionComponent concept, ConceptStatus status) throws FHIRFormatError {
    defineStatusProperty(cs);
    ConceptPropertyComponent p = getProperty(concept, "status");
    if (p != null)
      p.setValue(new CodeType(status.toCode()));
    else
      concept.addProperty().setCode("status").setValue(new CodeType(status.toCode()));    
  }

  public static void defineStatusProperty(@Nonnull CodeSystem cs) {
    defineCodeSystemProperty(cs, "status", "A property that indicates the status of the concept. One of active, experimental, deprecated, retired", PropertyType.CODE);
  }

  private static void defineDeprecatedProperty(CodeSystem cs) {
    defineCodeSystemProperty(cs, "deprecationDate", "The date at which a concept was deprecated. Concepts that are deprecated but not inactive can still be used, but their use is discouraged", PropertyType.DATETIME);
  }

  public static void defineParentProperty(@Nonnull CodeSystem cs) {
    defineCodeSystemProperty(cs, "parent", "The concept identified in this property is a parent of the concept on which it is a property. The property type will be 'code'. The meaning of parent/child relationships is defined by the hierarchyMeaning attribute", PropertyType.CODE);
  }

  public static void defineChildProperty(@Nonnull CodeSystem cs) {
    defineCodeSystemProperty(cs, "child", "The concept identified in this property is a child of the concept on which it is a property. The property type will be 'code'. The meaning of parent/child relationships is defined by the hierarchyMeaning attribute", PropertyType.CODE);
  }

  /**
   * Whether the concept is deprecated - its use is discouraged, though it is still valid: its status
   * property is deprecated (unless ignoreStatus), its deprecationDate (or the older deprecated
   * property, which means the same thing) has passed, the legacy boolean deprecated property is true,
   * or its standards-status is deprecated. A retired concept is inactive, not deprecated. All of
   * these are looked at: the order of the concept's properties makes no difference
   */
  public static boolean isDeprecated(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def, boolean ignoreStatus)  {
    try {
      for (ConceptPropertyComponent p : def.getProperty()) {
        if (!ignoreStatus && isStandardProperty(cs, p.getCode(), "status") && "deprecated".equals(primitiveValue(p))) {
          return true;
        }
        if (isStandardProperty(cs, p.getCode(), "deprecationDate") || isStandardProperty(cs, p.getCode(), "deprecated")) {
          DataType v = p.getValue();
          if (v instanceof DateTimeType && ((DateTimeType) v).getValue() != null && ((DateTimeType) v).before(new DateTimeType(Calendar.getInstance()))) {
            return true;
          }
          if (v instanceof BooleanType && Boolean.TRUE.equals(((BooleanType) v).getValue())) { // legacy
            return true;
          }
        }
      }
      return ExtensionUtilities.getStandardsStatus(def) == StandardsStatus.DEPRECATED;
    } catch (FHIRException e) {
      return false;
    }
  }

  /**
   * Whether the concept is inactive: its inactive property is true, its status property is inactive
   * or retired (unless ignoreStatus), or its standards-status is withdrawn. All of these are looked
   * at: the order of the concept's properties makes no difference
   */
  public static boolean isInactive(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def, boolean ignoreStatus)  {
    try {
      if (ExtensionUtilities.getStandardsStatus(def) == StandardsStatus.WITHDRAWN) {
        return true;
      }
      for (ConceptPropertyComponent p : def.getProperty()) {
        if (isStandardProperty(cs, p.getCode(), "inactive") && (p.getValue() instanceof BooleanType || p.getValue() instanceof CodeType) && "true".equals(primitiveValue(p))) {
          return true;
        }
        if (!ignoreStatus && isStandardProperty(cs, p.getCode(), "status")) {
          String status = primitiveValue(p);
          if ("inactive".equals(status) || "retired".equals(status)) {
            return true;
          }
        }
      }
      return false;
    } catch (FHIRException e) {
      return false;
    }
  }

  public static void setDeprecated(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent concept, @Nonnull DateTimeType date) throws FHIRFormatError {
    setStatus(cs, concept, ConceptStatus.Deprecated);
    defineDeprecatedProperty(cs);
    concept.addProperty().setCode("deprecationDate").setValue(date);    
  }


  public static void setDeprecated(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent concept) throws FHIRFormatError {
    setStatus(cs, concept, ConceptStatus.Deprecated);
  }
  
  public static boolean isInactive(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def) throws FHIRException {
    return isInactive(cs, def, false);
  }
  
  public static boolean isInactive(@Nonnull CodeSystem cs, @Nonnull String code) throws FHIRException {
    if (cs.hasUserData(UserDataNames.tx_cs_special)) {
      SpecialCodeSystem scs = (SpecialCodeSystem) cs.getUserData(UserDataNames.tx_cs_special);
      return scs.inactive(code);
    }
    ConceptDefinitionComponent def = findCode(cs.getConcept(), code);
    if (def == null)
      return true;
    return isInactive(cs, def);
  }

  public static void defineCodeSystemProperty(@Nonnull CodeSystem cs, @Nonnull String code, @Nonnull String description, @Nonnull PropertyType type) {
    for (PropertyComponent p : cs.getProperty()) {
      if (p.hasCode() && p.getCode().equals(code))
        return;
    }
    cs.addProperty().setCode(code).setDescription(description).setType(type).setUri("http://hl7.org/fhir/concept-properties#"+code);
  }

  public static String getCodeDefinition(@Nonnull CodeSystem cs, @Nonnull String code) {
    return getCodeDefinition(cs.getConcept(), code);
  }

  private static String getCodeDefinition(List<ConceptDefinitionComponent> list, String code) {
    for (ConceptDefinitionComponent c : list) {
      if (c.getCode() != null && c.getCode().equals(code))
        return c.getDefinition();
      String s = getCodeDefinition(c.getConcept(), code);
      if (s != null)
        return s;
    }
    return null;
  }

  public static boolean makeShareable(@Nonnull CodeSystem cs, boolean extension) {
    boolean changed = false;
    if (!cs.hasExperimental()) {
      cs.setExperimental(false);
      changed = true;
    }

    if (extension) {
      if (!cs.hasMeta())
        cs.setMeta(new Meta());
      for (UriType t : cs.getMeta().getProfile())
        if ("http://hl7.org/fhir/StructureDefinition/shareablecodesystem".equals(t.getValue()))
          return changed;
      cs.getMeta().getProfile().add(new CanonicalType("http://hl7.org/fhir/StructureDefinition/shareablecodesystem"));
    }
    return changed;
  }

  public static void setOID(@Nonnull CodeSystem cs, @Nonnull String oid) {
    if (!oid.startsWith("urn:oid:"))
       oid = "urn:oid:" + oid;
    if (!cs.hasIdentifier())
      cs.addIdentifier(new Identifier().setSystem("urn:ietf:rfc:3986").setValue(oid));
    else if ("urn:ietf:rfc:3986".equals(cs.getIdentifierFirstRep().getSystem()) && cs.getIdentifierFirstRep().hasValue() && cs.getIdentifierFirstRep().getValue().startsWith("urn:oid:"))
      cs.getIdentifierFirstRep().setValue(oid);
    else
      throw new Error("unable to set OID on code system");
    
  }

  public static boolean hasOID(@Nonnull CanonicalResource cs) {
    return getOID(cs) != null;
  }

  public static String getOID(@Nonnull CanonicalResource cs) {
    if (cs != null && cs.hasIdentifier() && "urn:ietf:rfc:3986".equals(cs.getIdentifierFirstRep().getSystem()) && cs.getIdentifierFirstRep().hasValue() && cs.getIdentifierFirstRep().getValue().startsWith("urn:oid:"))
        return cs.getIdentifierFirstRep().getValue().substring(8);
    return null;
  }

  public static ConceptDefinitionComponent findCode(@Nonnull List<ConceptDefinitionComponent> list, @Nonnull String code) {
    for (ConceptDefinitionComponent c : list) {
      if (c.getCode() != null && c.getCode().equals(code))
        return c;
      ConceptDefinitionComponent s = findCode(c.getConcept(), code);
      if (s != null)
        return s;
    }
    return null;
  }


  public static @Nullable List<ConceptDefinitionComponent> findCodeWithParents(List<ConceptDefinitionComponent> parents, @Nonnull List<ConceptDefinitionComponent> list, @Nonnull String code) {
    for (ConceptDefinitionComponent c : list) {
      if (c.getCode() != null && c.getCode().equals(code)) {
        return addToList(parents, c);
      }
      List<ConceptDefinitionComponent> s = findCodeWithParents(addToList(parents, c), c.getConcept(), code);
      if (s != null)
        return s;
    }
    return null;
  }

  private static List<ConceptDefinitionComponent> addToList(List<ConceptDefinitionComponent> parents, ConceptDefinitionComponent c) {
    List<ConceptDefinitionComponent> res = new ArrayList<CodeSystem.ConceptDefinitionComponent>();
    if (parents != null) {
      res.addAll(parents);
    }
    res.add(c);
    return res;
  }

  public static void markStatus(@Nonnull CodeSystem cs, String wg, StandardsStatus status, String fmm, String normativeVersion, String thisVersion) throws FHIRException {
    if (wg != null) {
      if (!ExtensionUtilities.hasExtension(cs, ExtensionDefinitions.EXT_WORKGROUP) || 
          (Utilities.existsInList(ExtensionUtilities.readStringExtension(cs, ExtensionDefinitions.EXT_WORKGROUP), "fhir", "vocab") && !Utilities.existsInList(wg, "fhir", "vocab"))) {
        CanonicalResourceUtilities.setHl7WG(cs, wg);
      }
    }
    if (status != null) {
      StandardsStatus ss = ExtensionUtilities.getStandardsStatus(cs);
      if (ss == null || ss.isLowerThan(status)) 
        ExtensionUtilities.setStandardsStatus(cs, status, normativeVersion, thisVersion);
      if (status == StandardsStatus.NORMATIVE) {
        cs.setStatus(PublicationStatus.ACTIVE);
      }
    }
    if (fmm != null) {
      String sfmm = ExtensionUtilities.readStringExtension(cs, ExtensionDefinitions.EXT_FMM_LEVEL);
      if (Utilities.noString(sfmm) || Integer.parseInt(sfmm) < Integer.parseInt(fmm)) { 
        ExtensionUtilities.setIntegerExtension(cs, ExtensionDefinitions.EXT_FMM_LEVEL, Integer.parseInt(fmm));
      }
    }
  }

 
  public static DataType readProperty(@Nonnull ConceptDefinitionComponent concept, @Nonnull String code) {
    for (ConceptPropertyComponent p : concept.getProperty())
      if (p.hasCode() && p.getCode().equals(code))
        return p.getValue(); 
    return null;
  }

  public static ConceptPropertyComponent getProperty(@Nonnull ConceptDefinitionComponent concept, @Nonnull String code) {
    for (ConceptPropertyComponent p : concept.getProperty())
      if (p.hasCode() && p.getCode().equals(code))
        return p; 
    return null;
  }
  
  public static List<ConceptPropertyComponent> getPropertyValues(@Nonnull ConceptDefinitionComponent concept, @Nonnull String code) {
    List<ConceptPropertyComponent> res = new ArrayList<>();
    if (code != null) {
      for (ConceptPropertyComponent p : concept.getProperty()) {
        if (code.equals(p.getCode())) {
          res.add(p); 
        }
      }
    }
    return res;
  }

  // see http://hl7.org/fhir/R4/codesystem.html#hierachy
  // returns additional parents not in the hierarchy
  public static List<String> getOtherChildren(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c) {
    List<String> res = new ArrayList<String>();
    for (ConceptPropertyComponent p : c.getProperty()) {
      if ("parent".equals(p.getCode())) {
        res.add(p.getValue().primitiveValue());
      }
    }
    return res;
  }

  // see http://hl7.org/fhir/R4/codesystem.html#hierachy
  public static void addOtherChild(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent owner, @Nonnull String code) {
    defineChildProperty(cs);
    owner.addProperty().setCode("child").setValue(new CodeType(code));
  }

  public static boolean hasProperty(@Nonnull ConceptDefinitionComponent c, @Nonnull String code) {
    for (ConceptPropertyComponent cp : c.getProperty()) {
      if (code.equals(cp.getCode())) {
        return true;
      }
    }
    return false;
  }

  public static String getProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c, @Nonnull String uri, @Nonnull String code) {
    for (ConceptPropertyComponent cp : c.getProperty()) {
      if (code.equals(cp.getCode())) {
        return cp.getValue().primitiveValue();
      }
    }
    for (PropertyComponent p : cs.getProperty()) {
      if (uri.equals(p.getUri())) {
        var t = getProperty(c, p.getCode());
        if (t != null) {
          return t.primitiveValue();
        }
      }
    }
    return null;
  }

  public static boolean hasProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c, @Nonnull String uri, @Nonnull String code) {
    for (ConceptPropertyComponent cp : c.getProperty()) {
      if (code.equals(cp.getCode())) {
        return true;
      }
    }
    for (PropertyComponent p : cs.getProperty()) {
      if (uri.equals(p.getUri())) {
        return hasProperty(c, p.getCode());
      }
    }
    return false;
  }

  public static boolean hasCode(@Nonnull CodeSystem cs, @Nonnull String code) {
    for (ConceptDefinitionComponent cc : cs.getConcept()) {
      if (hasCode(cc, code)) {
        return true;
      }
    }
    return false;
  }

  private static boolean hasCode(@Nonnull ConceptDefinitionComponent cc, @Nonnull String code) {
    if (code.equals(cc.getCode())) {
      return true;
    }
    for (ConceptDefinitionComponent c : cc.getConcept()) {
      if (hasCode(c, code)) {
        return true;
      }
    }
    return false;
  }

  public static ConceptDefinitionComponent getCode(@Nonnull CodeSystem cs, @Nonnull String code) {
    for (ConceptDefinitionComponent cc : cs.getConcept()) {
      ConceptDefinitionComponent cd = getCode(cc, code);
      if (cd != null) {
        return cd;
      }
    }
    return null;
  }

  private static ConceptDefinitionComponent getCode(@Nonnull ConceptDefinitionComponent cc, @Nonnull String code) {
    if (code.equals(cc.getCode())) {
      return cc;
    }
    for (ConceptDefinitionComponent c : cc.getConcept()) {
      ConceptDefinitionComponent cd = getCode(c, code);
      if (cd != null) {
        return cd;
      }
    }
    return null;
  }

  /**
   * Build the child lists (USER_DATA_CROSS_LINK) from the #parent property. This is done once per code system:
   * later calls do nothing. Thread safe: done under a lock on the code system, so that two threads can't build
   * the lists at the same time (but readers of the lists don't lock - a code system must be cross-linked before
   * it is published to other threads, see CanonicalResourceProxy.getResource())
   */
  public static void crossLinkCodeSystem(@Nonnull CodeSystem cs) {
    synchronized (cs) {
      if (cs.hasUserData(USER_DATA_CROSS_LINKED)) {
        return;
      }
      String parent = getPropertyByUrl(cs, "http://hl7.org/fhir/concept-properties#parent");
      if ((parent != null)) {
        crossLinkConcepts(cs.getConcept(), cs.getConcept(), parent);
      }
      // the hierarchy can also be stated from the other end, by the #child property
      String child = getPropertyByUrl(cs, "http://hl7.org/fhir/concept-properties#child");
      if (child != null) {
        crossLinkChildren(cs.getConcept(), cs.getConcept(), child);
      }
      cs.setUserData(USER_DATA_CROSS_LINKED, true);
    }
  }

  private static String getPropertyByUrl(@Nonnull CodeSystem cs, String url) {
    for (PropertyComponent pc : cs.getProperty()) {
      if (url.equals(pc.getUri())) {
        return pc.getCode();
      }
    }
    return null;
  }

  /**
   * whether target is the concept, or one of its descendants: the concepts nested in it, and the ones linked to it
   * so far (USER_DATA_CROSS_LINK). Not recursive, and each concept is looked at once
   */
  private static boolean isSelfOrDescendant(ConceptDefinitionComponent concept, ConceptDefinitionComponent target) {
    Set<ConceptDefinitionComponent> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<ConceptDefinitionComponent, Boolean>());
    List<ConceptDefinitionComponent> todo = new ArrayList<>();
    todo.add(concept);
    while (!todo.isEmpty()) {
      ConceptDefinitionComponent c = todo.remove(todo.size() - 1);
      if (c == target) {
        return true;
      }
      if (seen.add(c)) {
        if (c.hasConcept()) {
          todo.addAll(c.getConcept());
        }
        if (c.hasUserData(USER_DATA_CROSS_LINK)) {
          @SuppressWarnings("unchecked")
          List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) c.getUserData(USER_DATA_CROSS_LINK);
          todo.addAll(children);
        }
      }
    }
    return false;
  }

  private static void crossLinkConcepts(List<ConceptDefinitionComponent> root, List<ConceptDefinitionComponent> focus, String parent) {
    for (ConceptDefinitionComponent def : focus) {
      List<ConceptPropertyComponent> pcl = getPropertyValues(def, parent);
      for (ConceptPropertyComponent pc : pcl) {
        String code = pc.getValue().primitiveValue();
        ConceptDefinitionComponent tgt = findCode(root, code);
        if (tgt == null) {
          // the parent isn't defined in this code system (which is not wrong in a fragment or a supplement): no link
          continue;
        }
        if (isSelfOrDescendant(def, tgt)) {
          // the concept is its own parent, or the parent of one of its own ancestors. The code system is wrong: this
          // link would close a circle, and whatever follows the children would never end. So it's left out
          continue;
        }
        if (!tgt.hasUserData(USER_DATA_CROSS_LINK)) {
          tgt.setUserData(USER_DATA_CROSS_LINK, new ArrayList<>());
        }
        @SuppressWarnings("unchecked")
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) tgt.getUserData(USER_DATA_CROSS_LINK);
        children.add(def);
      }      
      if (def.hasConcept()) {
        crossLinkConcepts(root, def.getConcept(), parent);
      }
    }
    
  }

  /**
   * As crossLinkConcepts, for the #child property: the concept it names is a child of the concept that has it
   */
  private static void crossLinkChildren(List<ConceptDefinitionComponent> root, List<ConceptDefinitionComponent> focus, String child) {
    for (ConceptDefinitionComponent def : focus) {
      for (ConceptPropertyComponent pc : getPropertyValues(def, child)) {
        String code = pc.hasValue() ? pc.getValue().primitiveValue() : null;
        ConceptDefinitionComponent tgt = code == null ? null : findCode(root, code);
        if (tgt == null || isSelfOrDescendant(tgt, def)) {
          // not defined in this code system, or the link would close a circle (see crossLinkConcepts): no link
          continue;
        }
        if (!def.hasUserData(USER_DATA_CROSS_LINK)) {
          def.setUserData(USER_DATA_CROSS_LINK, new ArrayList<>());
        }
        @SuppressWarnings("unchecked")
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) def.getUserData(USER_DATA_CROSS_LINK);
        boolean known = false;
        for (ConceptDefinitionComponent c : def.getConcept()) {
          known = known || c == tgt;
        }
        for (ConceptDefinitionComponent c : children) {
          known = known || c == tgt;
        }
        if (!known) {
          children.add(tgt);
        }
      }
      if (def.hasConcept()) {
        crossLinkChildren(root, def.getConcept(), child);
      }
    }
  }

  public static boolean hasHierarchy(@Nonnull CodeSystem cs) {
    for (ConceptDefinitionComponent c : cs.getConcept()) {
      if (c.hasConcept()) {
        return true;
      }
    }
    return false;
  }

  public static void sortAllCodes(@Nonnull CodeSystem cs) {
    sortAllCodes(cs.getConcept());
  }

  private static void sortAllCodes(List<ConceptDefinitionComponent> list) {
    Collections.sort(list, new ConceptDefinitionComponentSorter());
    for (ConceptDefinitionComponent cd : list) {
      if (cd.hasConcept()) {
        sortAllCodes(cd.getConcept());
      }
    }    
  }

  public static Coding readCoding(String jurisdiction) {    
    return jurisdiction == null || !jurisdiction.contains("#") ?  null : new Coding().setCode(jurisdiction.substring(jurisdiction.indexOf("#")+1)).setSystem(jurisdiction.substring(0, jurisdiction.indexOf("#")));
  }

  public static SystemReference getSystemReference(String system, IWorkerContext ctxt) {
    if (system == null) {
      return null;
    } if ("http://snomed.info/sct".equals(system)) {
      return new SystemReference("SNOMED CT", "https://browser.ihtsdotools.org/");      
    } else if ("http://loinc.org".equals(system)) {
      return new SystemReference("LOINC", "https://loinc.org/");            
    } else if ("http://unitsofmeasure.org".equals(system)) {
      return new SystemReference("UCUM", "http://ucum.org");            
    } else if (system.equals("http://www.nlm.nih.gov/research/umls/rxnorm")) {
      return new SystemReference("RxNorm", "http://www.nlm.nih.gov/research/umls/rxnorm");
    } else if (ctxt != null) {
      CodeSystem cs = ctxt.fetchCodeSystem(system, IWorkerContext.VersionResolutionRules.defaultRule());
      if (cs != null && cs.hasWebPath()) {
        return new SystemReference(cs.present(), cs.getWebPath(), Utilities.isAbsoluteUrl(cs.getWebPath()));
      } else if (cs != null) {
        return new SystemReference(cs.present(), null);
      }
    }
    return null;
  }

  public static boolean isNotCurrent(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c) {
    return isInactive(cs, c) || isDeprecated(cs, c, false);
  }

  public static List<String> getDisplays(@Nonnull CodeSystem srcCS, @Nonnull ConceptDefinitionComponent cd) {
    List<String> list = new ArrayList<>();
    if (cd.hasDisplay()) {
      list.add(cd.getDisplay());
    }
    for (ConceptDefinitionDesignationComponent d : cd.getDesignation()) {
      if (!list.contains(d.getValue())) {
        list.add(d.getValue());
      }
    }
    return list;
  }

  public static boolean checkDisplay(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent cd, @Nonnull String display) {
    List<String> displays = getDisplays(cs, cd);
    for (String s : displays) {
      if (s.equalsIgnoreCase(display)) {
        return true;
      }
    }
    return false;
  }

  public static int countCodes(@Nonnull CodeSystem cs) {
    return countCodes(cs.getConcept());
  }

  private static int countCodes(List<ConceptDefinitionComponent> concept) {
    int t = concept.size();
    for (ConceptDefinitionComponent cd : concept) {
      t = t + (cd.hasConcept() ?  countCodes(cd.getConcept()) : 0);
    }
    return t;
  }

  /**
   * @return true if the supplement applies to this code system: CodeSystem.supplements names either
   * the code system's url (so it applies to every version) or its url|version - the same rule as
   * CanonicalResourceManager.getSupplements(url, version)
   */
  public static boolean supplementApplies(CodeSystem supplement, CodeSystem cs) {
    return supplement.hasSupplements() && Utilities.existsInList(supplement.getSupplements(), cs.getUrl(), cs.getVersionedUrl());
  }

  /**
   * @return true if mergeSupplements has already merged this supplement - or another version of it -
   * into the code system: only one version of a supplement applies (see oneVersionEach)
   */
  public static boolean isSupplementMerged(CodeSystem cs, CodeSystem supplement) {
    String merged = cs.getUserString(UserDataNames.tx_known_supplements);
    if (merged == null) {
      return false;
    }
    String[] mergedList = merged.split(",");
    for (String m : mergedList) {
      if (m.equals(supplement.getVersionedUrl()) || m.equals(supplement.getUrl()) || m.startsWith(supplement.getUrl() + "|")) {
        return true;
      }
    }
    return false;
  }

  /**
   * Only one version of a supplement applies. When more than one version is in scope (a server's own,
   * and another passed with the request; or one named by a value set without a version, and another
   * asked for by version), the one asked for by version (url|version in specified) is used, else the
   * latest
   *
   * @param supplements the supplements in scope, possibly several versions of one
   * @param specified the supplements asked for (url or url|version), or null
   * @return the supplements, one version of each
   */
  public static List<CodeSystem> oneVersionEach(List<CodeSystem> supplements, List<String> specified) {
    Map<String, CodeSystem> chosen = new LinkedHashMap<>();
    for (CodeSystem sup : supplements) {
      CodeSystem existing = chosen.get(sup.getUrl());
      if (existing == null) {
        chosen.put(sup.getUrl(), sup);
      } else {
        boolean supAsked = specified != null && sup.hasVersion() && specified.contains(sup.getVersionedUrl());
        boolean existingAsked = specified != null && existing.hasVersion() && specified.contains(existing.getVersionedUrl());
        if (supAsked && !existingAsked) {
          chosen.put(sup.getUrl(), sup);
        } else if (!existingAsked && VersionUtilities.compareVersionsGeneral(sup.getVersion(), existing.getVersion()) > 0) {
          chosen.put(sup.getUrl(), sup);
        }
      }
    }
    return new ArrayList<>(chosen.values());
  }

  public static CodeSystem mergeSupplements(@Nonnull CodeSystem cs, @Nonnull List<CodeSystem> supplements) {
    CodeSystem ret = cs.copy();
    // cs may already have supplements merged into it (the global ones, before the ones a request refers
    // to are added): the record of what is merged is all of them, not just these ones
    List<CodeSystem> all = new ArrayList<>();
    if (cs.hasUserData(UserDataNames.CS_SUPPLEMENT_LIST)) {
      @SuppressWarnings("unchecked")
      List<CodeSystem> merged = (List<CodeSystem>) cs.getUserData(UserDataNames.CS_SUPPLEMENT_LIST);
      all.addAll(merged);
    }
    // each supplement is merged once, however often it is asked for (e.g. a global supplement that a request
    // also names), and not at all if cs already has it
    List<CodeSystem> toMerge = new ArrayList<>();
    for (CodeSystem sup : supplements) {
      if (!listHasSupplement(all, sup)) {
        all.add(sup);
        toMerge.add(sup);
      }
    }
    supplements = toMerge;
    ret.setUserData(UserDataNames.CS_SUPPLEMENT_LIST, all);
    // the code system as loaded, before anything was merged into it: what it has in it can be looked at (and
    // what was found cached) there, rather than in each new merged copy
    ret.setUserData(UserDataNames.CS_SUPPLEMENT_BASE, cs.hasUserData(UserDataNames.CS_SUPPLEMENT_BASE) ? cs.getUserData(UserDataNames.CS_SUPPLEMENT_BASE) : cs);
    // readers (ValueSetValidator.resolveCodeSystem, ValueSetExpander) split this on "," alone, so the
    // separator must be a bare comma: the default ", " left every supplement after the first with a
    // leading space, and so never matched the url it was required by (useSupplement)
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(",");
    for (CodeSystem sup : all) {
      b.append(sup.getVersionedUrl());      
    }
    ret.setUserData(UserDataNames.tx_known_supplements, b.toString());

    // index each supplement by code, rather than searching it for every concept in the code system. A supplement
    // has the case sensitivity of the code system it supplements, whatever it says itself: if the code system is
    // not case sensitive, the supplement's codes are its codes whatever case the supplement writes them in
    boolean caseSensitive = cs.getCaseSensitive();
    List<Map<String, ConceptDefinitionComponent>> supplementIndexes = new ArrayList<>();
    for (CodeSystem sup : supplements) {
      Map<String, ConceptDefinitionComponent> index = new HashMap<>();
      indexCodes(index, sup.getConcept(), caseSensitive);
      supplementIndexes.add(index);
    }
    for (ConceptDefinitionComponent t : ret.getConcept()) {
      mergeSupplements(ret, t, supplements, supplementIndexes, caseSensitive);
    }
    return ret;
  }

  // the first concept with the code wins, in the same order that findCode() searches
  private static void indexCodes(Map<String, ConceptDefinitionComponent> index, List<ConceptDefinitionComponent> list, boolean caseSensitive) {
    for (ConceptDefinitionComponent c : list) {
      if (c.hasCode()) {
        index.putIfAbsent(supplementIndexKey(c.getCode(), caseSensitive), c);
      }
      indexCodes(index, c.getConcept(), caseSensitive);
    }
  }

  // how a code is looked up in a supplement: as it is when the code system is case sensitive, and whatever
  // case it is written in when it isn't
  private static String supplementIndexKey(String code, boolean caseSensitive) {
    if (code == null || caseSensitive) {
      return code;
    } else {
      return code.toLowerCase(Locale.ROOT);
    }
  }

  // a designation with no language of its own is in its code system's language - for a supplement, the
  // supplement's language, not the base code system's. If the supplement doesn't have one, the designation's
  // language is unknown, and it is marked so that it doesn't get the base code system's language either
  private static ConceptDefinitionDesignationComponent supplementDesignation(CodeSystem supplement, ConceptDefinitionDesignationComponent d) {
    if (!d.hasLanguage()) {
      if (supplement.hasLanguage()) {
        d.setLanguage(supplement.getLanguage());
      } else {
        d.setUserData(UserDataNames.tx_designation_no_language, true);
      }
    }
    return d;
  }

  private static void mergeSupplements(CodeSystem ret, ConceptDefinitionComponent fdef, List<CodeSystem> supplements, List<Map<String, ConceptDefinitionComponent>> supplementIndexes, boolean caseSensitive) {
    for (int i = 0; i < supplements.size(); i++) {
      CodeSystem cs = supplements.get(i);
      ConceptDefinitionComponent def = supplementIndexes.get(i).get(supplementIndexKey(fdef.getCode(), caseSensitive));
      if (def != null) {
        for (Extension ext : def.getExtension()) {
          fdef.addExtension(ext.copy());
        }
        // a supplement's display for a concept is another display for it, in the supplement's language (as
        // the server treats it: e.g. an extension-codes supplement's display for a code the code system defines)
        if (def.hasDisplay() && !def.getDisplay().equals(fdef.getDisplay())) {
          fdef.addDesignation().setLanguage(cs.getLanguage()).setValue(def.getDisplay());
        }
        for (ConceptDefinitionDesignationComponent d : def.getDesignation()) {
          fdef.addDesignation(supplementDesignation(cs, d.copy()));
        }
        for (ConceptPropertyComponent p : def.getProperty()) {
          PropertyComponent pd = CodeSystemUtilities.getPropertyDefinition(cs, p);
          String code;
          if (pd != null) {
            code = defineProperty(ret, pd, propertyTypeForType(p.getValue()));
          } else {
            code = defineProperty(ret, p.getCode(), propertyTypeForType(p.getValue()));
          }
          fdef.addProperty().setCode(code).setValue(p.getValue()).copyExtensions(p, "http://hl7.org/fhir/StructureDefinition/alternate-code-use", "http://hl7.org/fhir/StructureDefinition/alternate-code-status");
        }
      }
    }
    // the children once, with all the supplements (not once for each supplement, which merged each
    // supplement's content into a child as many times as there are supplements, and more below that)
    for (ConceptDefinitionComponent t : fdef.getConcept()) {
      mergeSupplements(ret, t, supplements, supplementIndexes, caseSensitive);
    }
  }

  private static boolean listHasSupplement(List<CodeSystem> list, CodeSystem sup) {
    for (CodeSystem c : list) {
      if (c == sup || (c.hasUrl() && c.getVersionedUrl().equals(sup.getVersionedUrl()))) {
        return true;
      }
    }
    return false;
  }

  private static PropertyType propertyTypeForType(DataType value) {
    if (value == null) {
      return PropertyType.NULL;
    }
    if (value instanceof CodeType) {
      return PropertyType.CODE;
    }
    if (value instanceof Coding) {
      return PropertyType.CODING;
    }
    if (value instanceof StringType) {
      return PropertyType.STRING;
    }
    if (value instanceof IntegerType) {
      return PropertyType.INTEGER;
    }
    if (value instanceof BooleanType) {
      return PropertyType.BOOLEAN;
    }
    if (value instanceof DateTimeType) {
      return PropertyType.DATETIME;
    }
    if (value instanceof DecimalType) {
      return PropertyType.DECIMAL;
    }
    throw new FHIRException("Unsupported property value for a CodeSystem Property: "+value.fhirType());
  }

  private static String defineProperty(CodeSystem cs, PropertyComponent pd, PropertyType pt) {
    for (PropertyComponent p : cs.getProperty()) {
      if (p.hasCode() && p.getCode().equals(pd.getCode())) {
        if (!p.getUri().equals(pd.getUri())) {
          throw new Error("URI mismatch for code "+pd.getCode()+" url = "+p.getUri()+" vs "+pd.getUri());
        }
        if (!p.getType().equals(pt)) {
          throw new Error("Type mismatch for code "+pd.getCode()+" type = "+p.getType().toCode()+" vs "+pt.toCode());
        }
        return pd.getCode();
      }
    }
    cs.addProperty().setCode(pd.getCode()).setUri(pd.getUri()).setType(pt);
    return pd.getCode();

  }


  private static PropertyComponent getPropertyDefinition(CodeSystem cs, ConceptPropertyComponent p) {
    for (PropertyComponent t : cs.getProperty()) {
      if (t.hasCode() && t.getCode().equals(p.getCode())) {
        return t;
      }
    }
    return null;
  }

  public static boolean hasProperties(@Nonnull CodeSystem cs) {
    return hasProperties(cs.getConcept());
  }

  private static boolean hasProperties(List<ConceptDefinitionComponent> list) {
    for (ConceptDefinitionComponent c : list) {
      if (c.hasProperty() || hasProperties(c.getConcept())) {
        return true;
      }
    }
    return false;
  }

  public static boolean hasDesignations(@Nonnull CodeSystem cs) {
    return hasDesignations(cs.getConcept());
  }

  private static boolean hasDesignations(List<ConceptDefinitionComponent> list) {
    for (ConceptDefinitionComponent c : list) {
      if (c.hasDesignation() || hasDesignations(c.getConcept())) {
        return true;
      }
    }
    return false;
  }

  public static boolean hasPropertyDef(@Nonnull CodeSystem cs, @Nonnull String property) {
    
    for (PropertyComponent pd : cs.getProperty()) {
      if (pd.hasCode() && pd.getCode().equals(property)) {
        return true;
      }
    }
    return false;
  }

  public static DataType getProperty(@Nonnull CodeSystem cs, @Nonnull String code, @Nonnull String property) {
    ConceptDefinitionComponent def = getCode(cs, code);
    return getProperty(cs, def, property);
  }
  
  public static DataType getProperty(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent def, @Nonnull String property) {
    PropertyComponent defn = getPropertyDefinition(cs, property);
    if (defn != null) {
      property = defn.getCode();
    }
    ConceptPropertyComponent cp = getProperty(def, property);
    return cp == null ? null : cp.getValue();
  }

  public static boolean hasMarkdownInDefinitions(@Nonnull CodeSystem cs, @Nonnull MarkDownProcessor md) {
    return hasMarkdownInDefinitions(cs.getConcept(), md);
  }

  private static boolean hasMarkdownInDefinitions(List<ConceptDefinitionComponent> concepts, MarkDownProcessor md) {
    for (ConceptDefinitionComponent c : concepts) {
      if (c.hasDefinition() && md.isProbablyMarkdown(c.getDefinition(), true)) {
        return true;
      }
      if (c.hasConcept() && hasMarkdownInDefinitions(c.getConcept(), md)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The concept's status. A standards-status of deprecated or withdrawn, or else its status property.
   * If it has neither, what its other properties say: retired, inactive or deprecated (if more than
   * one, the later stage). Failing that, any other standards-status it has (trial-use, normative...).
   * null if nothing says what its status is
   */
  public static String getStatus(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent cc) {
    StandardsStatus ss = ExtensionUtilities.getStandardsStatus(cc);
    if (ss == StandardsStatus.DEPRECATED || ss == StandardsStatus.WITHDRAWN) {
      return ss.toCode();
    }
    for (ConceptPropertyComponent p : cc.getProperty()) {
      if (isStandardProperty(cs, p.getCode(), "status")) {
        String v = primitiveValue(p);
        if (!Utilities.noString(v)) {
          return v;
        }
      }
    }
    for (ConceptPropertyComponent p : cc.getProperty()) {
      if ("retired".equals(p.getCode()) && "true".equals(primitiveValue(p))) { // legacy: not a standard property
        return "retired";
      }
    }
    if (isInactive(cs, cc, true)) {
      return "inactive";
    }
    if (isDeprecated(cs, cc, true)) {
      return "deprecated";
    }
    return ss == null ? null : ss.toCode();
  }

  /**
   * A simple subsumption test that only looks at nested concepts - it does not consider the
   * #parent / #child properties, hierarchyMeaning, or the content mode, and it cannot tell
   * 'no' from 'don't know'. Use TerminologySubsumptionTester instead, which does all of that.
   */
  public static Boolean subsumes(@Nonnull CodeSystem cs, @Nonnull String pc, @Nonnull String cc) {
    if (pc.equals(cc)) {
      return true;
    }
    List<ConceptDefinitionComponent> child = findCodeWithParents(null, cs.getConcept(), cc);
    if (child == null) { // cc isn't in the code system at all
      return false;
    }
    for (ConceptDefinitionComponent item : child) {
      if (pc.equals(item.getCode())) {
        return true;
      }
    }
    return false;
  }

  public static Set<String> codes(@Nonnull CodeSystem cs) {
    Set<String> res = new HashSet<>();
    addCodes(res, cs.getConcept());
    return res;
  }

  private static void addCodes(Set<String> res, List<ConceptDefinitionComponent> list) {
    for (ConceptDefinitionComponent cd : list) {
      if (cd.hasCode()) {
        res.add(cd.getCode());
      }
      if (cd.hasConcept()) {
        addCodes(res, cd.getConcept());
      }
    }    
  }
  
  /**
   * property in this case is the name of a property that appears in a ValueSet filter 
   * 
   * @param cs
   * @param property
   * @return
   */
  public static PropertyComponent getPropertyDefinition(@Nonnull CodeSystem cs, @Nonnull String property) {
    if (redefinesStandardProperty(cs, property)) {
      // the code system's own property with this code, not whatever it calls the standard one
      return cs.getProperty(property);
    }
    String uri = getStandardPropertyUri(property);
    if (uri != null) {
      for (PropertyComponent cp : cs.getProperty()) {
        if (uri.equals(cp.getUri())) {
          return cp;
        }
      }
    }
    for (PropertyComponent cp : cs.getProperty()) {
      if (cp.getCode().equals(property)) {
        return cp;
      }
    }
    return null;
  }

  public static boolean isDefinedProperty(@Nonnull CodeSystem cs, @Nonnull String property) {
    String uri = getStandardPropertyUri(property);
    if (uri != null) {
      for (PropertyComponent cp : cs.getProperty()) {
        if (uri.equals(cp.getUri())) {
          return true;
        }
      }
    }
    for (PropertyComponent cp : cs.getProperty()) {
      if (cp.getCode().equals(property) && (uri == null || !cp.hasUri())) { // if uri is right, will return from above
        return true;
      }
    }
    return false;
  }
  

  private static String getStandardPropertyUri(String property) {
    switch (property) {
    case "status" : return "http://hl7.org/fhir/concept-properties#status";
    case "inactive" : return "http://hl7.org/fhir/concept-properties#inactive";
    case "effectiveDate" : return "http://hl7.org/fhir/concept-properties#effectiveDate";
    case "deprecationDate" : return "http://hl7.org/fhir/concept-properties#deprecationDate";
    case "retirementDate" : return "http://hl7.org/fhir/concept-properties#retirementDate";
    case "notSelectable" : return "http://hl7.org/fhir/concept-properties#notSelectable";
    case "parent" : return "http://hl7.org/fhir/concept-properties#parent";
    case "child" : return "http://hl7.org/fhir/concept-properties#child";
    case "partOf" : return "http://hl7.org/fhir/concept-properties#partOf";
    case "synonym" : return "http://hl7.org/fhir/concept-properties#synonym";
    case "comment" : return "http://hl7.org/fhir/concept-properties#comment";
    case "itemWeight" : return "http://hl7.org/fhir/concept-properties#itemWeight";        
    }
    return null;
  }

  public static boolean isExemptFromMultipleVersionChecking(String url) {
    return Utilities.existsInList(url, "http://snomed.info/sct", "http://loinc.org");
  }

  public static PropertyComponent getPropertyByUri(@Nonnull CodeSystem cs, @Nonnull String uri) {
    for (PropertyComponent t : cs.getProperty()) {
      if (uri.equals(t.getUri())) {
        return t;
      }
    }
    return null;
  }

  public static CodeSystem convertSD(@Nonnull StructureDefinition sd) {
    CodeSystem cs = new CodeSystem();
    cs.setId(sd.getId());
    cs.setUrl(sd.getUrl());
    cs.setVersion(sd.getVersion());
    cs.setStatus(sd.getStatus());
    cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
    for (ElementDefinition ed : sd.getSnapshot().getElement()) {
      ConceptDefinitionComponent cd = cs.addConcept();
      cd.setCode(ed.getId());
      cd.setDisplay(ed.getId());
      ed.setDefinition(ed.getDefinition());
    }
    return cs;
  }

  public static boolean hasCSComments(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c) {
    return hasProperty(cs, c, "http://hl7.org/fhir/concept-properties#comments", "comments");
  }


  public static String getCSComments(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent c) {
    return getProperty(cs, c, "http://hl7.org/fhir/concept-properties#comments", "comments");
  }

  public static void addCSComments(@Nonnull CodeSystem cs, @Nonnull ConceptDefinitionComponent cc, @Nonnull String comments) {
    String code = "comments";

    for (PropertyComponent p : cs.getProperty()) {
      if ("http://hl7.org/fhir/concept-properties#comments".equals(p.getUri())) {
        code = p.getCode();
      }
    }
    setProperty(cs, cc, code, new StringType(comments));
  }

  /**
   * @return the supplement's type, from the codesystem-supplement-type extension: lang-pack, properties,
   *   extension-codes... (null if it doesn't say)
   */
  public static String getSupplementType(CodeSystem c) {
    Extension ext = ExtensionUtilities.getExtension(c,  ExtensionDefinitions.EXT_SUPPL_TYPE);
    return ext != null && ext.getValue() instanceof StringType ? ((StringType) ext.getValue()).getValue() : null;
  }

  /**
   * @return true if the supplement is a language pack (codesystem-supplement-type = lang-pack). A language
   *   pack is only used when it is referenced, unless it is also global - see isGlobalSupplement
   */
  public static boolean isLangPack(CodeSystem c) {
    return "lang-pack".equals(getSupplementType(c));
  }

  /**
   * @return true if the supplement is an extension-codes supplement (codesystem-supplement-type): one that
   *   defines codes in the reserved code space of the code system it supplements
   */
  public static boolean isExtensionCodesSupplement(CodeSystem c) {
    return "extension-codes".equals(getSupplementType(c));
  }

  /**
   * @return the regular expressions (codesystem-reservedCodeSpace.reservedCodeSpace) for the code spaces the code
   *   system's steward has reserved for users to define their own codes in
   */
  public static List<String> getReservedCodeSpaces(CodeSystem cs) {
    List<String> res = new ArrayList<>();
    for (Extension ext : cs.getExtensionsByUrl(ExtensionDefinitions.EXT_RESERVED_CODE_SPACE)) {
      Extension rcs = ext.getExtensionByUrl("reservedCodeSpace");
      if (rcs != null && rcs.hasValue() && !Utilities.noString(rcs.getValue().primitiveValue())) {
        res.add(rcs.getValue().primitiveValue());
      }
    }
    return res;
  }

  /**
   * @return true if the code is in a code space the code system reserves for users to define their own
   *   codes in (the code must match a reservedCodeSpace expression in full). An expression that doesn't
   *   compile, or takes too long, matches nothing
   */
  public static boolean isInReservedCodeSpace(CodeSystem cs, String code) {
    if (Utilities.noString(code)) {
      return false;
    }
    for (String regex : getReservedCodeSpaces(cs)) {
      try {
        boolean matches = RegexTimeout.matches(code, regex);
        if (matches) {
          return true;
        }
      } catch (TimeoutException | java.util.regex.PatternSyntaxException e) {
        // matches nothing
      }
    }
    return false;
  }

  /**
   * The user data a concept made for a code in a reserved code space carries (see findReservedCodeConcept):
   * where its display came from - DISPLAY_DEFAULT (the code space's default display, a placeholder),
   * DISPLAY_GLOBAL (a global extension-codes supplement: as if the code system defined it) or
   * DISPLAY_REFERENCED (an extension-codes supplement that is not global, so not the only correct display)
   */
  public static final String UD_RESERVED_CODE_DISPLAY = "tx.reserved-code.display";
  public static final String DISPLAY_DEFAULT = "default";
  public static final String DISPLAY_GLOBAL = "global";
  public static final String DISPLAY_REFERENCED = "referenced";

  /**
   * @return the default display for a code in the reserved code space it is in: the space's
   *   default-display, or 'User-assigned' (null if the code isn't in a reserved code space)
   */
  public static String getReservedCodeSpaceDefaultDisplay(CodeSystem cs, String code) {
    if (Utilities.noString(code)) {
      return null;
    }
    for (Extension ext : cs.getExtensionsByUrl(ExtensionDefinitions.EXT_RESERVED_CODE_SPACE)) {
      Extension rcs = ext.getExtensionByUrl("reservedCodeSpace");
      if (rcs != null && rcs.hasValue() && !Utilities.noString(rcs.getValue().primitiveValue())) {
        try {
          boolean matches = RegexTimeout.matches(code, rcs.getValue().primitiveValue());
          if (matches) {
            Extension dd = ext.getExtensionByUrl("default-display");
            return dd != null && dd.hasValue() && !Utilities.noString(dd.getValue().primitiveValue()) ? dd.getValue().primitiveValue() : "User-assigned";
          }
        } catch (TimeoutException | java.util.regex.PatternSyntaxException e) {
          // matches nothing
        }
      }
    }
    return null;
  }

  /**
   * A code the code system doesn't define, but that is in one of its reserved code spaces
   * (codesystem-reservedCodeSpace), is a valid code. This makes a concept for it: its display is the one an
   * extension-codes supplement merged into the code system (mergeSupplements) gives it - a global one first -
   * or, if none does, the code space's default display. The concept records which (UD_RESERVED_CODE_DISPLAY).
   * It is not part of the code system, so it is never listed with its concepts.
   *
   * @return the concept, or null if the code isn't in a reserved code space
   */
  @SuppressWarnings("unchecked")
  public static ConceptDefinitionComponent findReservedCodeConcept(CodeSystem cs, String code) {
    String defaultDisplay = getReservedCodeSpaceDefaultDisplay(cs, code);
    if (defaultDisplay == null) {
      return null;
    }
    ConceptDefinitionComponent res = new ConceptDefinitionComponent().setCode(code);
    List<CodeSystem> supplements = cs.hasUserData(UserDataNames.CS_SUPPLEMENT_LIST) ? (List<CodeSystem>) cs.getUserData(UserDataNames.CS_SUPPLEMENT_LIST) : new ArrayList<>();
    for (boolean global : new boolean[] { true, false }) {
      for (CodeSystem sup : supplements) {
        if (!res.hasDisplay() && isExtensionCodesSupplement(sup) && isGlobalSupplement(sup) == global) {
          ConceptDefinitionComponent def = findCode(sup.getConcept(), code);
          if (def != null && def.hasDisplay()) {
            res.setDisplay(def.getDisplay());
            res.setUserData(UD_RESERVED_CODE_DISPLAY, global ? DISPLAY_GLOBAL : DISPLAY_REFERENCED);
          }
        }
      }
    }
    if (!res.hasDisplay()) {
      res.setDisplay(defaultDisplay);
      res.setUserData(UD_RESERVED_CODE_DISPLAY, DISPLAY_DEFAULT);
    }
    return res;
  }

  /**
   * A global supplement is used for the code system it supplements whether or not it is referenced. It is a
   * language pack or an extension-codes supplement (codesystem-supplement-type) that is marked global with
   * codesystem-supplement-global = true. Any other supplement is only used when it is referenced
   */
  public static boolean isGlobalSupplement(CodeSystem c) {
    return Utilities.existsInList(getSupplementType(c), "lang-pack", "extension-codes")
      && ExtensionUtilities.readBoolExtension(c, ExtensionDefinitions.EXT_SUPPL_GLOBAL);
  }

}
