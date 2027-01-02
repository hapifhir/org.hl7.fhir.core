package org.hl7.fhir.validation.instance.utils;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.utilities.Utilities;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class NodeStack {

  protected IWorkerContext context;
  private ElementDefinition definition;
  private Element element;
  private ElementDefinition extension;
  private String literalPath; // xpath format
  private Set<String> logicalPaths; // dotted format, various entry points
  private NodeStack parent;
  private ElementDefinition type;
  private String workingLang;
  private Map<String, Element> ids;
  private boolean resetPoint = false;
  private boolean contained = false; 
  private boolean noAdvice = false; // true inside a test of content against a profile that an expression asked for (conformsTo()): the policy advisor's rules don't apply to it
  private java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ElementValidationAction> elementPolicy; // null: check everything

  public NodeStack(IWorkerContext context) {
    this.context = context;
  }

  public NodeStack(IWorkerContext context, String initialPath, Element element, String validationLanguage) {
    this.context = context;
    ids = new HashMap<>();
    this.element = element;
    literalPath = (initialPath == null ? "" : initialPath+".") + buildPathForElement(element, true);
    workingLang = validationLanguage;
    logicalPaths = new HashSet<>();
    logicalPaths.add(urlTail(element.fhirType()));
  }

  private String urlTail(String fhirType) {
    return Utilities.isAbsoluteUrl(fhirType) ? fhirType.substring(fhirType.lastIndexOf("/") + 1) : fhirType;
  }

  private String buildPathForElement(Element e, boolean first) {
    if (e.getParent() != null) {
      String node = e.getName().contains("/") ? e.getName().substring(e.getName().lastIndexOf("/")+1) : e.getName();
      if (e.hasIndex() && e.getProperty().isList() && e.getSpecial() == null) {
        node = node+"["+Integer.toString(e.getIndex())+"]";
      }
      if (!first && e.isResource()) {
        node = node +"/*"+e.fhirType()+"/"+e.getIdBase()+"*/";
      }
      return buildPathForElement(e.getParent(), false)+"."+node;
    } else {
      return e.getPath();
    }
  }

  public NodeStack(IWorkerContext context, Element element, String refPath, String validationLanguage) {
    this.context = context;
    ids = new HashMap<>();
    this.element = element;
    int i = element.getName().indexOf(".");
    if (i == -1) {
      literalPath = refPath+".resolve().ofType(" + element.getName()+")";      
    } else {
      literalPath = refPath+".resolve().ofType(" + element.getName().substring(0, i)+")"+element.getName().substring(i);
    }
    workingLang = validationLanguage;
  }

  public String addToLiteralPath(String... path) {
    StringBuilder b = new StringBuilder();
    b.append(getLiteralPath());
    for (String p : path) {
      if (p.startsWith(":")) {
        b.append("[");
        b.append(p.substring(1));
        b.append("]");
      } else {
        b.append(".");
        b.append(p);
      }
    }
    return b.toString();
  }

  public ElementDefinition getDefinition() {
    return definition;
  }

  public Element getElement() {
    return element;
  }

  public String getLiteralPath() {
    return literalPath == null ? "" : literalPath;
  }

  public Set<String> getLogicalPaths() {
    return logicalPaths == null ? new HashSet<String>() : logicalPaths;
  }

  private ElementDefinition getType() {
    return type;
  }

  public NodeStack pushTarget(Element element, int count, ElementDefinition definition, ElementDefinition type) {
    return pushInternal(element, count, definition, type, "->");
  }

  public NodeStack push(Element element, int count, ElementDefinition definition, ElementDefinition type) {
    return pushInternal(element, count, definition, type, ".");
  }

  private NodeStack pushInternal(Element element, int count, ElementDefinition definition, ElementDefinition type, String sep) {
    if (definition == null && element.getProperty() != null) {
      definition = element.getProperty().getDefinition();
    }
    NodeStack res = new NodeStack(context);
    res.ids = ids;
    res.parent = this;
    res.workingLang = this.workingLang;
    res.element = element;
    res.definition = definition;
    res.contained = contained;
    res.noAdvice = noAdvice;
    res.literalPath = getLiteralPath() + sep + element.getName();
    if (count > -1)
      res.literalPath = res.literalPath + "[" + Integer.toString(count) + "]";
    else if (element.getSpecial() == null && element.getProperty().isList())
      res.literalPath = res.literalPath + "[0]";
    else if (element.getProperty().isChoice()) {
      String n = res.literalPath.substring(res.literalPath.lastIndexOf(".") + 1);
      String en = element.getProperty().getName();
      if (en.endsWith("[x]")) {
        en = en.substring(0, en.length() - 3);
        String t = n.substring(en.length());
        if (context.isPrimitiveType(Utilities.uncapitalize(t)))
          t = Utilities.uncapitalize(t);
        res.literalPath = res.literalPath.substring(0, res.literalPath.lastIndexOf(".")) + "." + en + ".ofType(" + t + ")";
      } else {
        res.literalPath = res.literalPath.substring(0, res.literalPath.lastIndexOf(".")) + "." + en;;
      }
    }
    res.logicalPaths = new HashSet<String>();
    if (type != null) {
      // type will be null if we on a stitching point of a contained resource, or if....
      res.type = type;
      String tn = res.type.getPath();
      String t = tail(definition.getPath());
      if ("Resource".equals(tn)) {
        tn = element.fhirType();
      }
      for (String lp : getLogicalPaths()) {
        if (isRealPath(lp, t)) {
          res.logicalPaths.add(lp + "." + t);
          if (t.endsWith("[x]")) {
            res.logicalPaths.add(lp + "." + t.substring(0, t.length() - 3) + ".ofType("+type.getPath()+")");
            res.logicalPaths.add(lp + "." + t.substring(0, t.length() - 3) + type.getPath());
          }
        }
      }
      res.logicalPaths.add(tn);
    } else if (definition != null) {
      for (String lp : getLogicalPaths()) {
        if (isRealPath(lp, element.getName())) {
          res.logicalPaths.add(lp + "." + element.getName());
        }
      }
      if (definition.hasContentReference()) {
        res.logicalPaths.add(definition.getContentReference().substring(definition.getContentReference().indexOf("#")+1));        
      } else {
        res.logicalPaths.addAll(definition.typeNameList());
      }
    } else {
      res.logicalPaths.addAll(getLogicalPaths());
    }
    return res;
  }

  private boolean isRealPath(String lp, String t) {
    if (Utilities.existsInList(lp, "Element")) {
      return Utilities.existsInList(t, "id", "extension");
    }
    if (Utilities.existsInList(lp, "BackboneElement", "BackboneType")) {
      return Utilities.existsInList(t, "modifierExtension");
    }
    if (Utilities.existsInList(lp, "Resource")) {
      return Utilities.existsInList(t, "id", "meta", "implicitRules", "language");
    }
    if (Utilities.existsInList(lp, "DomainResource")) {
      return Utilities.existsInList(t, "text", "contained", "extension", "modifierExtension");
    }
    return true;
  }

  private void setType(ElementDefinition type) {
    this.type = type;
  }
  
  public NodeStack resetIds() {
    ids = new HashMap<>();
    resetPoint  = true;
    return this;
  }
  public Map<String, Element> getIds() {
    return ids;
  }
  private String tail(String path) {
    return path.substring(path.lastIndexOf(".") + 1);
  }


  public String getWorkingLang() {
    return workingLang;
  }

  public void setWorkingLang(String workingLang) {
    this.workingLang = workingLang;
  }

  public NodeStack getParent() {
    return parent;
  }

  public void pathComment(String comment) {
    literalPath = literalPath + "/*"+comment+"*/";
    
  }

  public boolean isResetPoint() {
    return resetPoint;
  }

  @Override
  public String toString() {
    return literalPath;
  }

  public int depth() {
    if (parent == null) {
      return 0;
    } else {
      return parent.depth()+1;
    }
  }

  /**
   * What the policy advisor said to check for this element (this element only, not its children). Code that
   * validates the element after the advisor was asked finds the advice here
   */
  public boolean checks(org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ElementValidationAction action) {
    return elementPolicy == null || elementPolicy.contains(action);
  }

  public java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ElementValidationAction> getElementPolicy() {
    return elementPolicy;
  }

  public void setElementPolicy(java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ElementValidationAction> elementPolicy) {
    this.elementPolicy = elementPolicy;
  }

  /**
   * true if this is inside a test of content against a profile that an expression asked for (conformsTo()). The test
   * checks what the profile says, whatever the policy advisor's rules for elements, invariants and coded content are
   */
  public boolean isNoAdvice() {
    return noAdvice;
  }

  public void setNoAdvice(boolean noAdvice) {
    this.noAdvice = noAdvice;
  }

  public boolean isContained() {
    return contained;
  }

  public void setContained(boolean contained) {
    this.contained = contained;
  }

  public int line() {
    return element.line();
  }

  public int col() {
    return element.col();
  }

  public boolean isInBundle() {
    if ("Bundle".equals(this.element.getProperty().getDefinition().getBase().getPath())) {
      return true;
    } else if (parent == null) {
      return false;
    } else {
      return parent.isInBundle();
    }
  }
}