package org.hl7.fhir.validation.codegen;
/*
Copyright (c) 2011+, HL7, Inc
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

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Operation;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;

public class JavaParserJsonGenerator extends JavaBaseGenerator {


  public static class TypeSpecifier {
    private String fnName;
    private String resName;
    private ElementDefinition ed;
    public TypeSpecifier(String fnName, String resName, ElementDefinition ed) {
      super();
      this.fnName = fnName;
      this.resName = resName;
      this.ed = ed;
    }
    public String getFnName() {
      return fnName;
    }
    public String getResName() {
      return resName;
    }
    public ElementDefinition getEd() {
      return ed;
    }
    
  }

  private StringBuilder register = new StringBuilder();
  private StringBuilder parser = new StringBuilder();
  private StringBuilder pregt = new StringBuilder();
  private StringBuilder pregt2 = new StringBuilder();
  private StringBuilder pregf = new StringBuilder();
  private StringBuilder pregn = new StringBuilder();

  private StringBuilder composer = new StringBuilder();
  private StringBuilder creg = new StringBuilder();
  private StringBuilder cregn = new StringBuilder();
  private StringBuilder cregtn = new StringBuilder();
  private StringBuilder cregtp = new StringBuilder();
  private StringBuilder cregti = new StringBuilder();
  private List<TypeSpecifier> typeSpecifiers  = new ArrayList<>();
  FHIRPathEngine fpe;
  private String javaPackageName;

  public JavaParserJsonGenerator(OutputStream out, Definitions definitions, Configuration configuration, String genDate, String version, String packageName, String javaPackageName) throws UnsupportedEncodingException {
    super(out, definitions, configuration, version, genDate, packageName);
    fpe = new FHIRPathEngine(definitions.getContext());
    this.javaPackageName = javaPackageName;
  }

  /**
   *  if the resource shadows a resource in the base model, the parse methods need a different name,
   *  because the base parser that this parser inherits from already has parse methods with those
   *  names, differing only by return type
   */
  private String javaParserPrefix(Analysis analysis) {
    return definitions.getContext().getResourceNames().contains(analysis.getName()) ? javaPackageName : "";
  }

  public void seeClass(Analysis analysis) throws Exception {
    generateParser(analysis);
    generateComposer(analysis);
    if (!analysis.isAbstract()) {
      if (analysis.getStructure().getKind() == StructureDefinitionKind.COMPLEXTYPE) {
        pregt.append("    } else if (json.has(prefix+\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+javaParserPrefix(analysis)+analysis.getRootType().getName()+"(getJObject(json, prefix+\""+escapeJavaString(analysis.getName())+"\"));\n");
        pregt2.append("   } else if (type.equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+javaParserPrefix(analysis)+analysis.getName()+"(json);\n");
        cregtn.append("    } else if (type instanceof "+analysis.getName()+") {\n       compose"+analysis.getName()+"(prefix+\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+") type);\n");
        cregti.append("    } else if (type instanceof "+analysis.getName()+") {\n       compose"+analysis.getName()+"Properties(("+analysis.getName()+") type);\n");
      }
      pregn.append("    if (json.has(prefix+\""+escapeJavaString(analysis.getName())+"\")) {\n      return true;\n    };\n");
      if (analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE) {
        pregf.append("    } else if (t.equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+javaParserPrefix(analysis)+analysis.getClassName()+"(json);\n");
        creg.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+")resource);\n");
        cregn.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(name, ("+analysis.getClassName()+")resource);\n");
      }
    }
  }
  
  public void generate() throws Exception {
    
    String template = config.getAdornments().get("JsonParser");
    template = template.replace("{{pid}}", packageName);
    template = template.replace("{{license}}", config.getLicense());
    template = template.replace("{{startMark}}", startVMarkValue());
    template = template.replace("{{generated}}", generatedAnnotationValue());

    template = template.replace("{{jname}}", javaPackageName);
    template = template.replace("{{parser}}", parser.toString());
    template = template.replace("{{register}}", register.toString());
    template = template.replace("{{parse-resource}}", pregf.toString());
    template = template.replace("{{parse-type-pfx}}", pregt.toString());
    template = template.replace("{{parse-type}}", pregt2.toString());
    template = template.replace("{{parse-has-type}}", pregn.toString());
    
    template = template.replace("{{composer}}", composer.toString());
    template = template.replace("{{compose-resource}}", creg.toString());
    template = template.replace("{{compose-resource-named}}", cregn.toString());
    template = template.replace("{{compose-type}}", cregtp.toString() + cregtn.toString());
    template = template.replace("{{compose-type-inner}}", cregti.toString());

    write(template);
    flush();
    close();
  }
  

  private String getAsJsonPrimitive(String code, boolean shrt) {
    if ("boolean".equals(code))
      return shrt ? "Boolean" : "java.lang.Boolean";
    if ("decimal".equals(code))
      return shrt ? "BigDecimal" : "java.math.BigDecimal";
    if ("integer".equals(code) || "integer64".equals(code) )
      return shrt ? "Long" : "java.lang.Long";
    else
      return "String";
  }


  private void generateParser(Analysis analysis) throws Exception {

    if (analysis.getAncestor().getName().equals("Resource")) {
      register.append("    registry.registerCustomResource(\""+escapeJavaString(analysis.getName())+"\", new "+javaPackageName+"JsonParserFactory(), overridesBase);\n");
      pregf.append("    } else if (t.equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+javaParserPrefix(analysis)+analysis.getClassName()+"(json);\n");
      creg.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+")resource);\n");
      cregn.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(name, ("+analysis.getClassName()+")resource);\n");
    }
    if (analysis.isAbstract()) {
      genInnerAbstract(analysis, analysis.getRootType());
    } else {
      genInner(analysis, analysis.getRootType());
    }
    
    for (TypeInfo ti : analysis.getTypeList()) {
      genInner(analysis, ti);
    }
  }

  private void genInner(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = ti.getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);
    String pn = "parse"+javaParserPrefix(analysis)+tn;
    if (stn.contains(".") && !pn.startsWith("parse"+javaParserPrefix(analysis)+analysis.getClassName())) {
      pn = "parse"+javaParserPrefix(analysis)+analysis.getClassName()+tn;
    }
    boolean bUseOwner = false;

    parser.append("  protected "+stn+" "+pn+"(JsonObject json) throws IOException, FHIRFormatError {\n");
    parser.append("    "+stn+" res = new "+stn+"("+(isR6() ? "modelContext" : "")+");\n");
    parser.append("    "+pn+"Properties(json, res);\n");
    parser.append("    return res;\n");
    parser.append("  }\n\n");
    
    parser.append("  protected void "+pn+"Properties(JsonObject json, "+stn+" res) throws IOException, FHIRFormatError {\n");
    parser.append("    parse"+ti.getAncestorName()+"Properties(json, res);\n");
    for (ElementDefinition e : ti.getChildren()) {
      genElementParser(analysis, ti, e, bUseOwner, matchingInheritedElement(ti.getInheritedChildren(), e, analysis.getName()));
    }
    parser.append("  }\n\n");
    
    for (TypeSpecifier ts : typeSpecifiers) {
      genTypeSpecifierParser(ts);
    }
    typeSpecifiers.clear();
  }

  private void genTypeSpecifierParser(TypeSpecifier ts) {

    parser.append("  protected "+ts.resName+" "+ts.fnName+"(JsonObject resource, JsonObject json) throws IOException, FHIRFormatError {\n");
    for (Extension ex : ts.ed.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      ExpressionNode cond = fpe.parse(ex.getExtensionString("condition"));
      parser.append("    if ("+renderNode(cond)+") {\n");
      parser.append("      return parse"+Utilities.urlTail(ex.getExtensionString("type"))+"(json);\n");
      parser.append("    }\n");
    }
    
    parser.append("    throw new FHIRFormatError(\"Unable to parse "+escapeJavaString(ts.resName)+": The content does not meet any of the type specifiers\");\n");
    parser.append("  }\n\n");
  }

  private String renderNode(ExpressionNode node) {
    StringBuilder b = new StringBuilder();
    switch (node.getKind()) {
    case Constant:
      if ("%resource".equals(node.getConstant().primitiveValue())) {
        b.append("resource");
      } else {
        b.append("\""+escapeJavaString(node.getConstant().primitiveValue())+"\"");
      }
      break;
    case Function:
      throw new Error("Not done yet");
//      break;
    case Group:
      throw new Error("Not done yet");
//      break;
    case Name:
      b.append("get(\""+escapeJavaString(node.getName())+"\").getAsString()");
      break;
    case Unary:
      throw new Error("Not done yet");
//      break;
    default:
      throw new Error("Not done yet");
//      break;    
    }
    if (node.getInner() != null) {
      b.append(".");
      b.append(renderNode(node.getInner()));
    }
    if (node.getOpNext() != null) {
      if (node.getOperation() == Operation.Equals) {
        b.append(".equals(");
        b.append(renderNode(node.getOpNext()));
        b.append(")");
      } else {
        throw new Error("Not done yet");      
      }
    }
    return b.toString();
  }

  private void genInnerAbstract(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = analysis.getRootType().getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);
    String pn = "parse"+javaParserPrefix(analysis)+tn;
    if (stn.contains(".") && !pn.startsWith("parse"+javaParserPrefix(analysis)+analysis.getClassName())) {
      pn = "parse"+javaParserPrefix(analysis)+analysis.getClassName()+tn;
    }
    boolean bUseOwner = false;
    

    parser.append("  protected "+stn+" "+pn+"(JsonObject json) throws IOException, FHIRFormatError {\n");
    parser.append("    if (json.has(\"_type\")) { throw new FHIRException(\"'_type' property not found\"); }\n");
    parser.append("    String type = json.get(\"_type\").getAsString();\n");  
    parser.append("    switch (type) {\n");            
    for (Entry<String, String> e : getConcreteDescendents(analysis, ti).entrySet()) {
      parser.append("    case \""+escapeJavaString(e.getKey())+"\": return parse"+e.getValue()+"(json);\n");      
    }
    parser.append("    default: throw new FHIRException(\"Unsupported type '\"+type+\"'\");\n");      
    parser.append("    }\n");    
    parser.append("  }\n\n");
    
    parser.append("  protected void parse"+upFirst(tn).replace(".", "")+"Properties(JsonObject json, "+tn+" res) throws IOException, FHIRFormatError {\n");

    if (!"Element".equals(tn) && analysis.getAncestor() != null) {
      parser.append("    parse"+analysis.getAncestor().getName()+"Properties(json, res);\n");
    }
    if (!analysis.isInterface()) {
      for (ElementDefinition e : analysis.getRootType().getChildren()) {
        genElementParser(analysis, analysis.getRootType(), e, bUseOwner, null);
      }
    }
    parser.append("  }\n\n");
  }

  private void genElementParser(Analysis analysis, TypeInfo ti, ElementDefinition ed, boolean bUseOwner, ElementDefinition inh) throws Exception {
    String name = ed.getName();
    String tn = ed.getUserString("java.type");
    if (isNamedElementExtensions(ed)) {
      parser.append("    // todo: Named Element Extensions\n"); 
    } else if (name.endsWith("[x]") || name.equals("[type]")) {
      String en = name.endsWith("[x]") && !name.equals("[x]") ? name.replace("[x]", "") : "value";
      String pfx = name.endsWith("[x]") ? name.replace("[x]", "") : "";
      parser.append("    DataType "+getElementName(en, false)+" = parseType(\""+escapeJavaString(en)+"\", json);\n");
      parser.append("    if ("+getElementName(en, false)+" != null)\n");
      parser.append("      res.set"+upFirst(getElementName(en, false))+"("+getElementName(en, false)+");\n");
    } else {
      String prsr = null;
      String aprsr = null;
      String anprsr = null;
      EnumInfo ei = null;
      String en = null;
      if (ed.hasUserData("java.enum")) {
        ei = (EnumInfo) ed.getUserData("java.enum"); // getCodeListType(cd.getBinding());
        ValueSet vs = ei.getValueSet();
        if (vs.hasUserData("java.core.enum")) {
          en = (isR6() ? "org.hl7.fhir.model.core" : "org.hl7.fhir.model.core")+".Enumerations."+ei.getName();
        } else if (vs.hasUserData("shared")) {
          en = "Enumerations."+ei.getName();
        } else {
          en = analysis.getClassName()+"."+ei.getName();
        }
        prsr = "parseEnumeration(json.get(\""+name+"\").getAsString(), "+en+".NULL, new "+en.substring(0, en.indexOf("."))+"."+en.substring(en.indexOf(".")+1)+"EnumFactory("+(isR6() ? "modelContext" : "")+"))"; // en+".fromCode(parseString(xpp))";
        aprsr = "parseEnumeration(array.get(i).getAsString(), "+en+".NULL, new "+en.substring(0, en.indexOf("."))+"."+en.substring(en.indexOf(".")+1)+"EnumFactory("+(isR6() ? "modelContext" : "")+"))"; // en+".fromCode(parseString(xpp))";
        anprsr = "parseEnumeration(null, "+en+".NULL, new "+en.substring(0, en.indexOf("."))+"."+en.substring(en.indexOf(".")+1)+"EnumFactory("+(isR6() ? "modelContext" : "")+"))"; // en+".fromCode(parseString(xpp))";
        // parseEnumeration(xpp, Narratived.NarrativeStatus.additional, new Narratived.NarrativeStatusEnumFactory())
      } else if (ed.hasUserData(UserDataNames.JGEN_ALL_PRIMITIVE)) {
        prsr = "parseNativePrimitive(json, \""+name+"\")";
      } else {
        if (ed.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC)) {
          prsr = "parse"+tn+"(json, getJObject(json, \""+name+"\"))";
          aprsr = "parse"+tn+"(json, array.get(i).getAsJsonObject())";
          anprsr = "parse"+tn+"(null, null)";
          typeSpecifiers.add(new TypeSpecifier("parse"+tn, tn, ed));
        } else if (tn.equals("XhtmlNode")) {
          prsr = "parseXhtml(json.get(\""+name+"\").getAsString())";
        } else if (tn.contains("Reference(")) {
          prsr = "parseReference(getJObject(json, \""+name+"\"))";
          aprsr = "parseReference(array.get(i).getAsJsonObject())";
          anprsr = "parseReference(null)";
        } else if (tn.contains("canonical(")) {
          prsr = "parseCanonical(json.get(\""+name+"\").getAsString())";
          aprsr = "parseCanonical(array.get(i).getAsString())";
          anprsr = "parseCanonical(null)";
        } else if (isPrimitive(ed.typeSummary())){
          if (tn.endsWith("Type")) {
            tn = tn.substring(0, tn.length()-4);
          }
          if ("decimal".equals(ed.typeSummary())) {
            // pass the JsonElement, not the BigDecimal, so that parseDecimal can keep the literal
            // the source used (1.0e0, 1e2) instead of whatever BigDecimal.toString() makes of it
            prsr = "parse"+upFirst(tn)+"(json.get(\""+name+"\"))";
            aprsr = "parse"+upFirst(tn)+"(array.get(i))";
          } else {
            prsr = "parse"+upFirst(tn)+"(json.get(\""+name+"\").getAs"+getAsJsonPrimitive(ed.typeSummary(), true)+"())";
            aprsr = "parse"+upFirst(tn)+"(array.get(i).getAs"+getAsJsonPrimitive(ed.typeSummary(), true)+"())";
          }
          anprsr = "parse"+upFirst(tn)+"(null)";
        } else {
          String pn = tn;
          if ((ed.isInlineType() || ed.hasContentReference()) && !pn.startsWith(analysis.getClassName())) {
            pn = analysis.getClassName()+pn;            
          }
          String jp = pn.startsWith(analysis.getClassName()) ? javaParserPrefix(analysis) : "";
          prsr = "parse"+jp+pn+"(getJObject(json, \""+name+"\"))";
          aprsr = "parse"+jp+pn+"(array.get(i).getAsJsonObject())";
          anprsr = "parse"+jp+pn+"(null)";
        }
      }

      if (ed.unbounded()) {
        if (isPrimitive(ed.typeSummary()) || ed.typeSummary().startsWith("canonical(")) {
          parser.append("    if (json.has(\""+escapeJavaString(name)+"\")) {\n");
          parser.append("      JsonArray array = getJArray(json, \""+escapeJavaString(name)+"\");\n");
          parser.append("      for (int i = 0; i < array.size(); i++) {\n");
          parser.append("        if (array.get(i).isJsonNull()) {\n");
          if (en == null) {
            parser.append("          res.get"+upFirst(name)+"List().add(new "+tn+"Type());\n");
          } else {
            parser.append("          res.get"+upFirst(name)+"List().add(new Enumeration<"+en+">("+(isR6() ? "modelContext, " : "")+"new "+en+"EnumFactory("+(isR6() ? "modelContext" : "")+"), "+en+".NULL));\n");
          }

          parser.append("        } else {;\n");
          parser.append("          res.get"+upFirst(name)+"List().add("+aprsr+");\n");
          parser.append("        }\n");
          parser.append("      }\n");
          parser.append("    };\n");
          parser.append("    if (json.has(\"_"+escapeJavaString(name)+"\")) {\n");
          parser.append("      JsonArray array = getJArray(json, \"_"+escapeJavaString(name)+"\");\n");
          parser.append("      for (int i = 0; i < array.size(); i++) {\n");
          parser.append("        if (i == res.get"+upFirst(name)+"List().size())\n");
          parser.append("          res.get"+upFirst(name)+"List().add("+anprsr+");\n");
          parser.append("        if (array.get(i) instanceof JsonObject) \n");
          parser.append("          parseElementProperties(array.get(i).getAsJsonObject(), res.get"+upFirst(name)+"List().get(i));\n");
          parser.append("      }\n");
          parser.append("    };\n");
        } else {
          parser.append("    if (json.has(\""+escapeJavaString(name)+"\")) {\n");
          parser.append("      JsonArray array = getJArray(json, \""+escapeJavaString(name)+"\");\n");
          parser.append("      for (int i = 0; i < array.size(); i++) {\n");
          parser.append("        res.get"+upFirst(getElementName(name, false))+"List().add("+aprsr+");\n");
          parser.append("      }\n");
          parser.append("    };\n");
        }
      } else if (inh != null && inh.unbounded()){
        parser.append("    if (json.has(\""+escapeJavaString(name)+"\"))\n");
        if ((isPrimitive(ed.typeSummary()) || ed.typeSummary().startsWith("canonical(")) && !tn.equals("XhtmlNode")) {
          parser.append("      res.add"+upFirst(getElementName(name, false))+"Element("+prsr+");\n");
          parser.append("    if (json.has(\"_"+escapeJavaString(name)+"\"))\n");
          parser.append("      parseElementProperties(getJObject(json, \"_"+escapeJavaString(name)+"\"), res.get"+upFirst(getElementName(name, false))+"ElementFirstRep());\n");
        } else {
          parser.append("      res.add"+upFirst(getElementName(name, false))+"("+prsr+");\n");
        }        
      } else {
        parser.append("    if (json.has(\""+escapeJavaString(name)+"\"))\n");
        if ((isPrimitive(ed.typeSummary()) || ed.typeSummary().startsWith("canonical(")) && !tn.equals("XhtmlNode")) {
          parser.append("      res.set"+upFirst(getElementName(name, false))+"Element("+prsr+");\n");
          parser.append("    if (json.has(\"_"+escapeJavaString(name)+"\"))\n");
          parser.append("      parseElementProperties(getJObject(json, \"_"+escapeJavaString(name)+"\"), res.get"+upFirst(getElementName(name, false))+"Element());\n");
        } else {
          parser.append("      res.set"+upFirst(getElementName(name, false))+"("+prsr+");\n");
        }
      }
    }
  }

  private String upFirst(String n) {
    return n.substring(0,1).toUpperCase() + n.substring(1);
  }

  private void generateComposer(Analysis analysis) throws Exception {
    if (analysis.isAbstract())
      genInnerAbstractComposer(analysis, analysis.getRootType());
    else
      genInnerComposer(analysis, analysis.getRootType());

    for (TypeInfo ti : analysis.getTypeList()) {
      genInnerComposer(analysis, ti);
    }
  }
  
  private void genInnerAbstractComposer(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = analysis.getRootType().getName();
    
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);

    if (!isTypeSpecifierTarget(analysis)) {
      // the generic dispatcher for an abstract type writes a _type discriminator property. Where 
      // an element of this type carries type-specifier extensions, the type-specifier machinery 
      // generates a dispatcher with this name and signature instead (instanceof-based, no _type 
      // on the wire, matching the condition-based parse dispatch), so this one is not generated
      composer.append("  protected void compose"+tn+"(String name, "+stn+" element) throws IOException {\n");
      composer.append("    if (element != null) {\n");
      composer.append("      open(name);\n");      
      composer.append("      prop(\"_type\", element.fhirType());\n");
      composer.append("      switch (element.fhirType()) {\n");            
      for (Entry<String, String> e : getConcreteDescendents(analysis, ti).entrySet()) {
        composer.append("      case \""+escapeJavaString(e.getKey())+"\":\n");      
        composer.append("        compose"+e.getValue()+"Properties(("+e.getValue()+") element);\n");      
        composer.append("        close();\n");      
        composer.append("        break;\n");      
      }
      composer.append("      default: throw new FHIRException(\"Unsupported type '\"+element.fhirType()+\"'\");\n");      
      composer.append("      }\n");    
      composer.append("    }\n");
      composer.append("  }\n\n");
    }


    composer.append("  protected void compose"+tn+"Properties("+tn+" element) throws IOException {\n");
    if (!"Element".equals(tn) && analysis.getAncestor() != null) {
      composer.append("      compose"+analysis.getAncestor().getName()+"Properties(element);\n");
    }
    if (!analysis.isInterface()) {
      for (ElementDefinition e : analysis.getRootType().getChildren()) {
        genElementComposer(analysis, analysis.getRootType(), e, null);
      }
    }
    composer.append("  }\n\n");
  }


  private void genInnerComposer(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = ti.getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);

    composer.append("  protected void compose"+tn+"(String name, "+stn+" element) throws IOException {\n");
    composer.append("    if (element != null) {\n");
    boolean isResource = ti == analysis.getRootType() && analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE;
    if (isResource) {
      composer.append("      prop(\"resourceType\", \""+escapeJavaString(analysis.getName())+"\");\n");
      if (ExtensionUtilities.readBoolExtension(analysis.getStructure(), ExtensionDefinitions.EXT_ADDITIONAL_RESOURCE)) {
        // additional resources carry their defining StructureDefinition, so the resource can round-trip
        // through the object model (e.g. ObjectConverter) without losing the type binding
        composer.append("      prop(\"resourceDefinition\", \""+escapeJavaString(analysis.getStructure().getVersionedUrl())+"\");\n");
      }
    } else {
      composer.append("      open(name);\n");      
    }

    composer.append("      compose"+upFirst(tn).replace(".", "")+"Properties(element);\n");
    if (!isResource) {
      composer.append("      close();\n");
    }
    composer.append("    }\n");
    composer.append("  }\n\n");
    
    composer.append("  protected void compose"+tn+"Properties("+stn+" element) throws IOException {\n");
    composer.append("    compose"+ti.getAncestorName()+"Properties(element);\n");
    for (ElementDefinition e : ti.getChildren()) {
      genElementComposer(analysis, analysis.getRootType(), e, matchingInheritedElement(ti.getInheritedChildren(), e, analysis.getName()));
    }
    composer.append("  }\n\n");
    
    for (TypeSpecifier ts : typeSpecifiers) {
      genTypeSpecifierCompose(ts);
    }
    typeSpecifiers.clear();
  }

  private void genTypeSpecifierCompose(TypeSpecifier ts) {
    composer.append("  protected void "+ts.fnName+"(String name, "+ts.resName+" element) throws IOException {\n");
    boolean first = true;
    for (Extension ex : ts.ed.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      String tn = Utilities.urlTail(ex.getExtensionString("type"));
      composer.append("    "+(first ? "":"} else ")+"if (element instanceof "+tn+") {\n");
      composer.append("      compose"+tn+"(name, ("+tn+") element);\n");
      first = false;
    }
    
    composer.append("    } else {\n");
    composer.append("      throw new FHIRFormatError(\"Unable to compose "+escapeJavaString(ts.resName)+": Unexpected type \"+element.getClass().getName());\n"); 
    composer.append("    }\n");
    composer.append("  }\n");
    composer.append("\n");
  }

  private String pathClass(String tn) {
    return tn.substring(0, tn.indexOf('.'));
  }

  private String pathNode(String tn) {
    return tn.substring(tn.indexOf('.')+1);
  }

  private void genElementComposer(Analysis analysis, TypeInfo ti, ElementDefinition ed, ElementDefinition inh) throws Exception {
    String name = ed.getName();
    if (isNamedElementExtensions(ed)) {
      composer.append("     // todo: Named Element Extensions\n");
      
    } else if (name.endsWith("[x]") || name.equals("[type]")) {
      String en = name.endsWith("[x]") && !name.equals("[x]") ? name.replace("[x]", "") : "value";
      String pfx = name.endsWith("[x]") ? name.replace("[x]", "") : "";
      composer.append("      if (element.has"+upFirst(en)+"()) {\n");
      composer.append("        composeType(\""+escapeJavaString(pfx)+"\", element.get"+upFirst(en)+"());\n");
      composer.append("      }\n");
    } else {
      String tn = ed.getUserString("java.type");
      String comp = null;
      String en = null;
      boolean enShared = false;
      if (ed.hasUserData("java.enum")) {
        EnumInfo ei = (EnumInfo) ed.getUserData("java.enum"); // getCodeListType(cd.getBinding());
        ValueSet vs = ei.getValueSet();
        enShared = vs.hasUserData("shared") || vs.hasUserData("java.core.enum");
        if (vs.hasUserData("java.core.enum")) {
          en = (isR6() ? "org.hl7.fhir.model.core" : "org.hl7.fhir.model.core")+".Enumerations."+ei.getName();
        } else if (vs.hasUserData("shared")) {
          en = "Enumerations."+ei.getName();
        } else {
          en = analysis.getClassName()+"."+ei.getName();
        }
      } else if (ed.hasUserData(UserDataNames.JGEN_ALL_PRIMITIVE)) {
        tn = ed.getUserString("java.type");
        comp = "composeNativePrimitive";
      } else { 
        if (tn.equals("XhtmlNode")) {
          tn = "xhtml";
          comp = "composeXhtml";
        } else if (tn.equals("code")) {
          tn = "Code";
          comp = "composeCode";
        } else if (tn.equals("instant")) {
          tn = "Instant";
        } else if (tn.contains("Reference(")) {
          comp = "composeReference";
          tn = "Reference";
        } else if (tn.contains("canonical(")) {
          comp = "composeCanonical";
          tn = "CanonicalType"; 
        } else if (tn.contains("(")) {
          comp = "compose"+tn;
        } else if (tn.startsWith(analysis.getName()) && !tn.equals(analysis.getClassName())) {
          comp = "compose"+leaf(tn);
        } else if (isPrimitive(ed)){
          comp = "compose"+leaf(tn);
          comp = comp.substring(0, comp.length()-4); // remove Type"
        } else {
          comp = "compose"+leaf(tn);
        }
      }
      //      if ((!contentsHaveId && typeIsSimple(e)) || ed.typeSummary().equals("xml:lang"))
      //        comp = comp+"Simple";

      if (ed.unbounded()) {
        tn = ed.getUserString("java.type");
        if (tn.contains("Reference(")) {
          comp = "composeReference";
          tn = "Reference";
        } else if (tn.contains("canonical(")) {
          comp = "composeCanonical";
          tn = "CanonicalType";
        }

        String stn = tn;
        if (ed.isInlineType() || ed.hasContentReference()) {
          stn = analysis.getClassName()+"."+tn;
        }
        
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        if (en == null) {
          if (tn.equals("String"))
            tn = "StringType";
          if (definitions.hasPrimitiveType(tn)) {
            tn = upFirst(tn)+"Type";
          }

          if (isPrimitive(ed) || ed.typeSummary().startsWith("canonical(")) {
            composer.append("        if (anyHasValue(element.get"+upFirst(getElementName(name, false))+"List())) {\n");
            composer.append("          openArray(\""+escapeJavaString(name)+"\");\n");
            composer.append("          for ("+(tn.contains("(") ? stn : upFirst(tn))+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
            composer.append("            "+comp+"Core(null, e, e != element.get"+upFirst(getElementName(name, false))+"List().get(element.get"+upFirst(getElementName(name, false))+"List().size()-1));\n");
            composer.append("          closeArray();\n");
            composer.append("        }\n");
            composer.append("        if (anyHasExtras(element.get"+upFirst(getElementName(name, false))+"List())) {\n");
            composer.append("          openArray(\"_"+escapeJavaString(name)+"\");\n");
            composer.append("          for ("+(stn.contains("(") ? stn : upFirst(stn))+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
            composer.append("            "+comp+"Extras(null, e, true);\n");
            composer.append("          closeArray();\n");
            composer.append("        }\n");
          } else if (ed.typeSummary().equals("Resource")){
            composer.append("        openArray(\""+escapeJavaString(name)+"\");\n");
            composer.append("        for ("+(stn.contains("(") ? tn : upFirst(tn))+" e : element.get"+upFirst(getElementName(name, false))+"List()) {\n");
            composer.append("          open(null);\n");
            composer.append("          "+comp+"(e);\n");
            composer.append("          close();\n");
            composer.append("        }\n");
            composer.append("        closeArray();\n");

          } else {
            composer.append("        openArray(\""+escapeJavaString(name)+"\");\n");
            if (stn.contains(".") || !stn.contains("Component")) {
              composer.append("        for ("+(stn.contains("(") ? stn : upFirst(stn))+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
            } else {
              composer.append("        for ("+ti.getName()+"."+(stn.contains("(") ? stn : upFirst(stn))+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
            }
            composer.append("          "+comp+"(null, e);\n");
            composer.append("        closeArray();\n");
          }
        } else {
          composer.append("        openArray(\""+escapeJavaString(name)+"\");\n");
          composer.append("        for (Enumeration<"+prepEnumName(en)+"> e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
          composer.append("          composeEnumerationCore(null, e, new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), true);\n");
          composer.append("        closeArray();\n");
          composer.append("        if (anyHasExtras(element.get"+upFirst(getElementName(name, false))+"List())) {\n");
          composer.append("          openArray(\"_"+escapeJavaString(name)+"\");\n");
          composer.append("          for (Enumeration<"+prepEnumName(en)+"> e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
          composer.append("            composeEnumerationExtras(null, e, new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), true);\n");
          composer.append("          closeArray();\n");
          composer.append("        }\n");
        }
        composer.append("      };\n");
      } else if (en != null) {
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"Element()) {\n");
        if (enShared) {
          composer.append("        composeEnumerationCore(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), false);\n");
          composer.append("        composeEnumerationExtras(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), false);\n");
        } else {
          composer.append("        composeEnumerationCore(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), false);\n");
          composer.append("        composeEnumerationExtras(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), new "+prepEnumName(en)+"EnumFactory("+(isR6() ? "modelContext" : "")+"), false);\n");
        }
        composer.append("      }\n");
        //composer.append("        composeString(\""+name+"\", element.get"+upFirst(getElementName(name, false))+"().toCode());\n");
      } else if (ed.typeSummary().equals("Resource")){
        composer.append("        if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("          open(\""+escapeJavaString(name)+"\");\n");
        composer.append("          "+comp+"(element.get"+upFirst(getElementName(name, false))+"());\n");
        composer.append("          close();\n");
        composer.append("        }\n");
      } else if (!"xhtml".equals(ed.typeSummary()) && (isPrimitive(ed) || ed.typeSummary().startsWith("canonical("))) {
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"Element()) {\n");
        composer.append("        "+comp+"Core(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), false);\n");
        composer.append("        "+comp+"Extras(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), false);\n");
        composer.append("      }\n");
      } else if (tn.equals("xhtml")) {
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        if (isR6()) {
          // R6's composeXhtml adds the namespace declaration to the output when the node has none: composing doesn't change the node
          composer.append("        "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"());\n");
        } else {
          composer.append("        XhtmlNode node = element.get"+upFirst(getElementName(name, false))+"();\n");
          composer.append("        if (node.getNsDecl() == null) {\n");
          composer.append("          node.attribute(\"xmlns\", XHTML_NS);\n");
          composer.append("        }\n");
          composer.append("        "+comp+"(\""+escapeJavaString(name)+"\", node);\n");
        }
        composer.append("      }\n");
      } else if (inh != null && inh.unbounded()){
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("        "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"FirstRep());\n");
        composer.append("      }\n");
      } else {
        if (ed.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC)) {
          typeSpecifiers.add(new TypeSpecifier(comp, tn, ed));
        }
        composer.append("      if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("        "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"());\n");
        composer.append("      }\n");
      }
    }
  }

  private boolean isPrimitive(ElementDefinition e) {
    return definitions.hasPrimitiveType(e.typeSummary());
  }


  private String prepEnumName(String en) {
    String[] parts = en.split("\\.");
    if (parts.length == 1)
      return upFirst(parts[0]);
    else if (parts.length == 2)
      return upFirst(parts[0])+'.'+upFirst(parts[1]);
    else
      return en; // already fully qualified
  }

  private String leaf(String tn) {
    return tn.startsWith("java.lang.") ? tn.substring(10) : tn;
  }
//
//  private boolean typeIsSimple(ElementDefn e) {
//    String t = ed.typeSummary();
//    return definitions.getPrimitives().containsKey(t);
//  }
//
//  private String typeName(ElementDefn root, ElementDefn elem, boolean formal) throws Exception {
//    String t = elem.typeSummary();
//    //    if (usePrimitive && definitions.getPrimitives().containsKey(t)) {
//    //      if (t.equals("boolean"))
//    //        return formal ? "boolean" : "java.lang.Boolean";
//    //      else if (t.equals("integer"))
//    //        return "int";
//    //      else if (t.equals("integer64"))
//    //        return "long";
//    //      else if (t.equals("decimal"))
//    //        return formal ? "BigDecimal" : "BigDecimal";
//    //      else if (t.equals("base64Binary"))
//    //        return formal ? "byte[]" : "bytes";
//    //      else if (t.equals("instant"))
//    //        return formal ? "java.util.Calendar" : "Date";
//    //      else if (t.equals("uri"))
//    //        return formal ? "java.net.URI" : "Uri";
//    //      else if (t.equals("dateTime"))
//    //        return "DateTime";
//    //      else if (t.equals("date"))
//    //        return "Date";
//    //      else
//    //        return "String";
//    ////        return upFirst(t);
//    //    }  else if (t.equals("xml:lang"))
//    //        return formal ? "string" : "Code";
//    //    else
//    if (elem.usesCompositeType()) {
//      if (typeNames.containsKey(elem) && typeNames.get(elem) != null)
//        return typeNames.get(elem);
//      else
//        return root.getName();
//    } else if (elem.getTypes().size() == 0) {
//      return typeNames.get(elem);
//    } else if (typeNames.containsKey(elem))
//      return typeNames.get(elem);
//    else
//      return upFirst(t);
//  }
//
//  private void finishComposer() throws Exception {
//    composer.append("  @Override\n");
//    composer.append("  protected void composeResource(Resource resource) throws IOException {\n");
//    composer.append("    "+reg.toString().substring(9));
//    composer.append("    else if (resource instanceof Binary)\n");
//    composer.append("      composeBinary(\"Binary\", (Binary)resource);\n");
//    composer.append("    else\n");
//    composer.append("      throw new Error(\"Unhandled resource type \"+resourced.getClass().getName());\n");
//    composer.append("  }\n\n");
//    composer.append("  protected void composeNamedReference(String name, Resource resource) throws IOException {\n");
//    composer.append("    "+regn.toString().substring(9));
//    composer.append("    else if (resource instanceof Binary)\n");
//    composer.append("      composeBinary(name, (Binary)resource);\n");
//    composer.append("    else\n");
//    composer.append("      throw new Error(\"Unhandled resource type \"+resourced.getClass().getName());\n");
//    composer.append("  }\n\n");
//    composer.append("  protected void composeType(String prefix, Type type) throws IOException {\n");
//    composer.append("    if (type == null)\n");
//    composer.append("      ;\n");
//    composer.append(regtp.toString());
//    composer.append(regtn.toString());
//    composer.append("    else\n");
//    composer.append("      throw new Error(\"Unhandled type\");\n");
//    composer.append("  }\n\n");
//    composer.append("  protected void composeTypeInner(Type type) throws IOException {\n");
//    composer.append("    if (type == null)\n");
//    composer.append("      ;\n");
//    composer.append(regti.toString());
//    composer.append("    else\n");
//    composer.append("      throw new Error(\"Unhandled type: \"+typed.fhirType());\n");
//    composer.append("  }\n\n");
//    //
//    //    composer.append("  private boolean nameIsTypeName(XmlPullParser xpp, String prefix) {\n");
//    //    composer.append("    "+regn.toString());
//    //    composer.append("    return false;\n");
//    //    composer.append("  }\n");
//    //
//  }
//
//  private void scanNestedTypesComposer(ElementDefn root, String path, ElementDefn e) throws Exception {
//    String tn = null;
//    if (ed.typeSummary().equals("code") && ed.hasBinding()) {
//      BindingSpecification cd = ed.getBinding();
//      if (cd != null && cd.getBinding() == BindingSpecification.BindingMethod.CodeList) {
//        tn = getCodeListType(cd.getValueSet().getName());
//        if (!enumNames.contains(tn)) {
//          enumNames.add(tn);
//          enums.add(e);
//        }
//        typeNames.put(e,  rootOf(path)+"."+tn);
//      }
//      if (cd != null && isEnum(cd)) {
//        tn = getCodeListType(cd.getName());
//        if (!enumNames.contains(tn)) {
//          enumNames.add(tn);
//          enums.add(e);
//        }
//        typeNames.put(e,  rootOf(path)+"."+tn);
//      }
//    }
//    if (tn == null) {
//      if (ed.usesCompositeType()) {
//        tn = typeNames.get(getElementForPath(root, ed.typeSummary().substring(1)));
//        typeNames.put(e,  tn);
//      } else if (ed.getTypes().size() > 0) {
//        tn = ed.typeSummary();
//        TypeRef tr = ed.getTypes().get(0);
//
//        if (tr.isUnboundGenericParam())
//          tn = genparam;
//        else if (tr.isXhtml())
//          tn = "char[]";
//        else if (tr.isWildcardType())
//          tn ="Type";
//        else if (tn.equals("xml:lang"))
//          tn = "Code";
//        else if (tn.equals("string"))
//          tn = "String";
//        if (tn.contains("<"))
//          tn = tn.substring(0, tn.indexOf('<')+1)+tn.substring(tn.indexOf('<')+1, tn.indexOf('<')+2).toUpperCase()+tn.substring(tn.indexOf('<')+2);
//        typeNames.put(e,  tn);
//      } else {
//        if (ed.getDeclaredTypeName() != null)
//          tn = ed.getDeclaredTypeName();
//        else
//          tn = upFirst(ed.getName());
//        if (tn.equals("Element"))
//          tn = "Element_";
//        if (!ed.getName().equals("extension"))
//          strucs.add(e);
//        if (typeNameStrings.contains(tn)) {
//          char i = 'A';
//          while (typeNameStrings.contains(tn+i))
//            i++;
//          tn = tn + i;
//        }
//        typeNameStrings.add(tn);
//        tn = path+"."+tn;
//        typeNames.put(e,  tn);
//        for (ElementDefn c : ed.getElements()) {
//          scanNestedTypesComposer(root, path, c);
//        }
//      }
//    }
//  }
//
//  private String rootOf(String path) {
//    int i = path.indexOf('.');
//    return i == -1 ? path : path.substring(0, i);
//  }
//
//  @Override
//  protected String getElementName(String name, boolean alone) {
//    if (name.equals("[type]"))
//      return "value";
//    else if ((alone && GeneratorUtils.isJavaReservedWord(name)) || (!alone && name.equals("class")))
//      return name+"_";
//    else
//      return name.replace("[x]", "");
//  }

}