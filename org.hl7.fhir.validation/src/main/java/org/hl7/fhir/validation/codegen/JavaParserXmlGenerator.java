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
import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;

import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.PropertyRepresentation;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.validation.codegen.JavaParserJsonGenerator.TypeSpecifier;

public class JavaParserXmlGenerator extends JavaBaseGenerator {

  private StringBuilder parser = new StringBuilder();
  private StringBuilder pRes = new StringBuilder();
  private StringBuilder pTP = new StringBuilder();
  private StringBuilder pT = new StringBuilder();
  private StringBuilder pFrag = new StringBuilder();
  private StringBuilder pCtype   = new StringBuilder();
  private StringBuilder composer = new StringBuilder();
  private StringBuilder cRes = new StringBuilder();
  private StringBuilder cRN = new StringBuilder();
  private StringBuilder cType = new StringBuilder();
  private List<TypeSpecifier> typeSpecifiers  = new ArrayList<>();
  private String javaPackageName;

  public JavaParserXmlGenerator(OutputStream out, Definitions definitions, Configuration configuration, String genDate, String version, String packageName, String javaPackageName) throws UnsupportedEncodingException {
    super(out, definitions, configuration, version, genDate, packageName);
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
      pFrag.append("    } else if (type.equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+ javaParserPrefix(analysis)+analysis.getClassName()+"(xpp);\n");
      pCtype.append("    } else if (xpp.getName().equals(prefix+\""+escapeJavaString(analysis.getName())+"\")) {\n      return true;\n");
      if (analysis.getStructure().getKind() == StructureDefinitionKind.COMPLEXTYPE) {
        pTP.append("    } else if (xpp.getName().equals(prefix+\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+ javaParserPrefix(analysis)+analysis.getClassName()+"(xpp);\n");
        pT.append("    } else if (type.equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+ javaParserPrefix(analysis)+analysis.getClassName()+"(xpp);\n");
        cType.append("    } else if (type instanceof "+analysis.getClassName()+") {\n       compose"+analysis.getClassName()+"(prefix+\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+") type);\n");
      }
      if (analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE) {
        pRes.append("    } else if (xpp.getName().equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+ javaParserPrefix(analysis)+analysis.getClassName()+"(xpp);\n");
        cRes.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+")resource);\n");
        cRN.append( "    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(name, ("+analysis.getClassName()+")resource);\n");
      }
    }
  }

  public void generate() throws Exception {
    
    String template = config.getAdornments().get("XmlParser");
    template = template.replace("{{pid}}", packageName);
    template = template.replace("{{license}}", config.getLicense());
    template = template.replace("{{startMark}}", startVMarkValue());
    template = template.replace("{{generated}}", generatedAnnotationValue());

    template = template.replace("{{jname}}", javaPackageName);
    template = template.replace("{{parser}}", parser.toString());
    template = template.replace("{{parse-resource}}", pRes.toString());
    template = template.replace("{{parse-type-prefix}}", pTP.toString());
    template = template.replace("{{parse-type}}", pT.toString());
    template = template.replace("{{parse-fragment}}", pFrag.toString());
    template = template.replace("{{check-type}}", pCtype.toString());
    
    template = template.replace("{{composer}}", composer.toString());
    template = template.replace("{{compose-resource}}", cRes.toString());
    template = template.replace("{{compose-resource-name}}", cRN.toString());
    template = template.replace("{{compose-type}}", cType.toString());

    write(template);
    flush();
    close();
  }
  
  private void generateParser(Analysis analysis) throws Exception {
    if (analysis.getAncestor().getName().equals("Resource")) {
      pRes.append("    } else if (xpp.getName().equals(\""+escapeJavaString(analysis.getName())+"\")) {\n      return parse"+ javaParserPrefix(analysis)+analysis.getClassName()+"(xpp);\n");
      cRes.append("    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(\""+escapeJavaString(analysis.getName())+"\", ("+analysis.getClassName()+")resource);\n");
      cRN.append( "    } else if (resource instanceof "+analysis.getClassName()+") {\n      compose"+analysis.getClassName()+"(name, ("+analysis.getClassName()+")resource);\n");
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
    String pfx = (ti.getDefn().isInlineType()) && !tn.startsWith(analysis.getClassName()) ? analysis.getClassName() : "";

    if (!analysis.isAbstract() || ti != analysis.getRootType()) {
      parser.append("  protected "+stn+" parse"+ javaParserPrefix(analysis)+pfx+tn+"(XmlPullParser xpp) throws XmlPullParserException, IOException, FHIRFormatError {\n");
      parser.append("    "+stn+" res = new "+stn+"("+(isR6() ? "modelContext" : "")+");\n");      
      if (ti == analysis.getRootType() && analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE) {
        parser.append("    parseResourceAttributes(xpp, res);\n");
      } else if (Utilities.existsInList(ti.getAncestorName(), "Element", "BackboneElement", "DataType", "BackboneType")) {
        // this type is an Element, so it has an id attribute (types based on Base - e.g. in some logical models - don't)
        parser.append("    parseElementAttributes(xpp, res);\n");
      }
      for (ElementDefinition ed : ti.getChildren()) {
        if (ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
          parser.append("    if (xpp.getAttributeValue(null, \""+escapeJavaString(ed.getName())+"\") != null)\n");
          parser.append("        res.set"+upFirst(getElementName(ed.getName(), true))+"(xpp.getAttributeValue(null, \""+escapeJavaString(ed.getName())+"\"));\n");        
        }
      }    
      parser.append("    next(xpp);\n");
      parser.append("    int eventType = nextNoWhitespace(xpp);\n");
      parser.append("    while (eventType != XmlPullParser.END_TAG) {\n");
      parser.append("    if (!parse"+ javaParserPrefix(analysis)+pfx+tn+"Content(eventType, xpp, res)) // 1\n");
      parser.append("        unknownContent(xpp);\n");
      parser.append("      eventType = nextNoWhitespace(xpp);\n");
      parser.append("    }\n");
      parser.append("    next(xpp);\n");
      parser.append("    parseElementClose(res);\n");
      parser.append("    return res;\n");
      parser.append("  }\n\n");    
    }
    parser.append("  protected boolean parse"+ javaParserPrefix(analysis)+pfx+tn+"Content(int eventType, XmlPullParser xpp, "+stn+" res) throws XmlPullParserException, IOException, FHIRFormatError {\n");
    boolean first = true;
    for (ElementDefinition ed : ti.getChildren()) {
      if (!ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
        genElement(analysis, ti, ed, matchingInheritedElement(ti.getInheritedChildren(), ed, analysis.getName()), first);
        first = false;
      }
    }
    if (!first)
      parser.append("    } else ");
    else
      parser.append("    ");
    parser.append("if (!parse"+Utilities.urlTail(ti.getAncestorName())+"Content(eventType, xpp, res)){ //2\n");
    parser.append("      return false;\n");
    parser.append("    }\n");
    parser.append("    return true;\n");
    parser.append("  }\n\n");
    

    for (TypeSpecifier ts : typeSpecifiers) {
      genTypeSpecifierParser(ts);
    }
    typeSpecifiers.clear();
  }

  private void genTypeSpecifierParser(TypeSpecifier ts) {

    parser.append("  protected "+ts.getResName()+" "+ts.getFnName()+"(XmlPullParser xpp) throws XmlPullParserException, IOException, FHIRFormatError {\n");
    parser.append("    String xsiType = xpp.getAttributeValue(\"xsi\", \"type\");\n");
    for (Extension ex : ts.getEd().getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      parser.append("    if (\""+escapeJavaString(Utilities.urlTail(ex.getExtensionString("type")))+"\".equals(xsiType)) {\n");
      parser.append("      return parse"+Utilities.urlTail(ex.getExtensionString("type"))+"(xpp);\n");
      parser.append("    }\n");
    }
    
    parser.append("    throw new FHIRFormatError(\"Unable to parse "+escapeJavaString(ts.getResName())+": xsi:type '\"+xsiType+\"' not known\");\n");
    parser.append("  }\n\n");
  }

  private void genInnerAbstract(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = ti.getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);
    String pfx = (ti.getDefn().isInlineType()) && !tn.startsWith(analysis.getClassName()) ? analysis.getClassName() : "";


    parser.append("  protected "+stn+" parse"+ javaParserPrefix(analysis)+pfx+tn+"(XmlPullParser xpp) throws XmlPullParserException, IOException, FHIRFormatError {\n");
    parser.append("    String type = xpp.getAttributeValue(\"http://www.w3.org/2001/XMLSchema-instance\", \"type\");\n");      
    parser.append("    switch (type) {\n");            
    for (Entry<String, String> e : getConcreteDescendents(analysis, ti).entrySet()) {
      parser.append("    case \""+escapeJavaString(e.getKey())+"\": return parse"+e.getValue()+"(xpp);\n");      
    }
    parser.append("    default: throw new FHIRException(\"Unsupported type '\"+type+\"'\");\n");      
    parser.append("    }\n");            
    parser.append("  }\n\n");    

    parser.append("  protected boolean parse"+upFirst(tn).replace(".", "")+"Content(int eventType, XmlPullParser xpp, "+tn+" res) throws XmlPullParserException, IOException, FHIRFormatError {\n");
    boolean first = true;
    if (!analysis.isInterface()) {
      for (ElementDefinition ed : ti.getChildren()) {
        if (!ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
          genElement(analysis, ti, ed, null, first);
          first = false;
        }
      }
    }
    if (!first)
      parser.append("    } else ");
    else
      parser.append("    ");
    if (ti.getAncestorName() != null) {
      parser.append("if (!parse"+ti.getAncestorName()+"Content(eventType, xpp, res)) { //3 \n");
    } else {
      parser.append(" { \n");
    }
    parser.append("        return false;\n");
    parser.append("    }\n");
    parser.append("    return true;\n");
    parser.append("  }\n\n");
    
  }

  private void genElement(Analysis analysis, TypeInfo ti, ElementDefinition ed, ElementDefinition inh, boolean first) throws Exception {
    String name = ed.getName();
    if (isNamedElementExtensions(ed)) {
      parser.append("    "+(!first ? "} else " : "")+"if (eventType == XmlPullParser.START_TAG && xpp.getName().equals(\""+escapeJavaString(name)+"\")) {\n");
      parser.append("    // todo: Named Element Extensions\n");
    } else if (name.endsWith("[x]") || name.equals("[type]")) {
      String en = name.endsWith("[x]") && !name.equals("[x]") ? name.replace("[x]", "") : "value";
      String pfx = name.endsWith("[x]") && !name.equals("[x]") ? name.replace("[x]", "") : "";
      parser.append("    "+(!first ? "} else " : "")+"if (eventType == XmlPullParser.START_TAG && nameIsTypeName(xpp, \""+escapeJavaString(pfx)+"\")) {\n");
      parser.append("      res.set"+upFirst(getElementName(en, false))+"(parseType(\""+escapeJavaString(en)+"\", xpp));\n");
    } else {
      String prsr = null;
      if (ed.hasUserData("java.enum")) {
        EnumInfo ei = (EnumInfo) ed.getUserData("java.enum"); // getCodeListType(cd.getBinding());
        ValueSet vs = ei.getValueSet();
        boolean enShared = vs.hasUserData("shared") || vs.hasUserData("java.core.enum");
        String en;
        if (vs.hasUserData("java.core.enum")) {
          en = (isR6() ? "org.hl7.fhir.model.core" : "org.hl7.fhir.model.core")+".Enumerations."+ei.getName();
        } else if (vs.hasUserData("shared")) {
          en = "Enumerations."+ei.getName();
        } else {
          en = analysis.getClassName()+"."+ei.getName();
        }
        prsr = "parseEnumeration(xpp, "+en+".NULL, new "+en.substring(0, en.indexOf("."))+"."+en.substring(en.indexOf(".")+1)+"EnumFactory("+(isR6() ? "modelContext" : "")+"))"; // en+".fromCode(parseString(xpp))";
        // parseEnumeration(xpp, Narrative.NarrativeStatus.additional, new Narrative.NarrativeStatusEnumFactory())
      } else if (ed.hasUserData(UserDataNames.JGEN_ALL_PRIMITIVE)) {
        prsr = "parseNativePrimitive(xpp)";
      } else {   
        String tn = ed.getUserString("java.type");
        if (ed.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC) && !isAbstractGeneratedType(ed)) {
          typeSpecifiers.add(new TypeSpecifier("parse"+upFirst(tn), tn, ed));
        }
        if (tn.contains("Reference("))
          prsr = "parseReference(xpp)";
        else if (tn.contains("canonical("))
          prsr = "parseCanonical(xpp)";
        else if (tn.contains("("))
          prsr = "parse"+tn+"(xpp)";
        else if (tn.startsWith(analysis.getName()) && !tn.equals(analysis.getClassName())/* && !definitions.hasType(tn)*/) {
          prsr = "parse"+ javaParserPrefix(analysis)+upFirst(tn)+"(xpp)";
        } else if (tn.equals("Resource") || tn.equals("DomainResource"))
          prsr = "parse"+upFirst(tn)+"Contained(xpp)";
        else if (isPrimitive(ed)) {
          prsr = "parse"+upFirst(tn.substring(0, tn.length()-4))+"(xpp)";            
        } else if ((ed.hasContentReference() || ed.isInlineType()) && !tn.startsWith(analysis.getClassName()) ) {
          prsr = "parse"+ javaParserPrefix(analysis)+analysis.getClassName()+upFirst(tn)+"(xpp)";
        } else {
          prsr = "parse"+upFirst(tn)+"(xpp)";
        }
      }
      if (ed.unbounded()) {
        parser.append("    "+(!first ? "} else " : "")+"if (eventType == XmlPullParser.START_TAG && xpp.getName().equals(\""+escapeJavaString(name)+"\")) {\n");
        parser.append("      res.get"+upFirst(getElementName(name, false))+"List().add("+prsr+");\n");
      } else if (inh != null && inh.unbounded()) {
        parser.append("    "+(!first ? "} else " : "")+"if (eventType == XmlPullParser.START_TAG && xpp.getName().equals(\""+escapeJavaString(name)+"\")) {\n");
        parser.append("      res.add"+upFirst(getElementName(name, false))+(!ed.typeSummary().equals("xhtml") && (isPrimitive(ed) || ed.typeSummary().startsWith("canonical(")) ? "Element" : "")+"("+prsr+");\n");
      } else {
        parser.append("    "+(!first ? "} else " : "")+"if (eventType == XmlPullParser.START_TAG && xpp.getName().equals(\""+escapeJavaString(name)+"\")) {\n");
        parser.append("      res.set"+upFirst(getElementName(name, false))+(!ed.typeSummary().equals("xhtml") && (isPrimitive(ed) || ed.typeSummary().startsWith("canonical(")) ? "Element" : "")+"("+prsr+");\n");
      }
    }
  }

  private boolean isPrimitive(ElementDefinition e) {
    return definitions.hasPrimitiveType(e.typeSummary());
  }

  private void generateComposer(Analysis analysis) throws Exception {
    if (analysis.isAbstract()) {
      genInnerAbstractComposer(analysis, analysis.getRootType());
    } else {
      genInnerComposer(analysis, analysis.getRootType());
    }
    
    for (TypeInfo ti : analysis.getTypeList()) {
      genInnerComposer(analysis, ti);
    }

  }

  private void genInnerComposer(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = ti.getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);
    String pfx = (ti.getDefn().isInlineType()) && !tn.startsWith(analysis.getClassName()) ? analysis.getClassName() : "";
    
    composer.append("  protected void compose"+pfx+tn+"(String name, "+stn+" element) throws IOException {\n");
    composer.append("    if (element != null) {\n");
    if (ti == analysis.getRootType() && analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE) {
      composer.append("    composeResourceAttributes(element);\n");
      if (ExtensionUtilities.readBoolExtension(analysis.getStructure(), ExtensionDefinitions.EXT_ADDITIONAL_RESOURCE)) {
        // additional resources carry their defining StructureDefinition as a root attribute, so the
        // resource can round-trip through the object model without losing the type binding
        composer.append("      xml.attribute(\"resourceDefinition\", \""+escapeJavaString(analysis.getStructure().getVersionedUrl())+"\");\n");
      }
    } else if (Utilities.existsInList(ti.getAncestorName(), "Element", "BackboneElement", "DataType", "BackboneType")) {
      // this type is an Element, so it has an id attribute (types based on Base - e.g. in some logical models - don't)
      composer.append("      composeElementAttributes(element);\n");
    }
    for (ElementDefinition ed : ti.getChildren()) {
      if (ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
        composer.append("      if (element.has"+upFirst(getElementName(ed.getName(), true))+"Element())\n");
        composer.append("        xml.attribute(\""+escapeJavaString(ed.getName())+"\", element.get"+upFirst(getElementName(ed.getName(), true))+"Element().getValue());\n");
      }
    }
    
    composer.append("      xml.enter(FHIR_NS, name);\n");
    composer.append("      compose"+pfx+tn+"Elements(element);\n");
    composer.append("      composeElementClose(element);\n");
    composer.append("      xml.exit(FHIR_NS, name);\n");
    composer.append("    }\n");    
    composer.append("  }\n\n");    

    composer.append("  protected void compose"+pfx+tn+"Elements("+stn+" element) throws IOException {\n");
    if (!"Element".equals(tn) && analysis.getAncestor() != null) {
      composer.append("    compose"+ti.getAncestorName()+"Elements(element);\n");
    }
    
    for (ElementDefinition ed : ti.getChildren()) {
      if (!ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
        genElementCompose(analysis, ti, ed, matchingInheritedElement(ti.getInheritedChildren(),  ed, analysis.getName()));
      }
    }
    composer.append("  }\n\n");  
    

    for (TypeSpecifier ts : typeSpecifiers) {
      genTypeSpecifierCompose(ts);
    }
    typeSpecifiers.clear();
  }

  private void genTypeSpecifierCompose(TypeSpecifier ts) {
    composer.append("  protected void "+ts.getFnName()+"(String name, "+ts.getResName()+" element) throws IOException {\n");
    boolean first = true;
    for (Extension ex : ts.getEd().getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      String tn = Utilities.urlTail(ex.getExtensionString("type"));
      composer.append("    "+(first ? "":"} else ")+"if (element instanceof "+tn+") {\n");
      composer.append("      compose"+tn+"(name, ("+tn+") element);\n");
      first = false;
    }
    
    composer.append("    } else {\n");
    composer.append("      throw new FHIRFormatError(\"Unable to compose "+escapeJavaString(ts.getResName())+": Unexpected type \"+element.getClass().getName());\n"); 
    composer.append("    }\n");
    composer.append("  }\n");
    composer.append("\n");
  }

  private void genInnerAbstractComposer(Analysis analysis, TypeInfo ti) throws IOException, Exception {
    String tn = ti.getName();
    String stn = (ti == analysis.getRootType() ? tn : analysis.getClassName()+"."+tn);
    String pfx = (ti.getDefn().isInlineType()) && !tn.startsWith(analysis.getClassName()) ? analysis.getClassName() : "";
    
    composer.append("  protected void compose"+pfx+tn+"(String name, "+stn+" element) throws IOException {\n");
    composer.append("    if (element != null) {\n");
    composer.append("      xml.attribute(\"xsi:type\", element.fhirType());\n");
    composer.append("      switch (element.fhirType()) {\n");            
    for (Entry<String, String> e : getConcreteDescendents(analysis, ti).entrySet()) {
      composer.append("      case \""+escapeJavaString(e.getKey())+"\":\n");      
      composer.append("        compose"+e.getValue()+"(name, ("+e.getValue()+") element);\n");      
      composer.append("        break;\n");      
    }
    composer.append("      default: throw new FHIRException(\"Unsupported type '\"+element.fhirType()+\"'\");\n");      
    composer.append("      }\n");    
    composer.append("    }\n");    
    composer.append("  }\n\n");    
    
    composer.append("  protected void compose"+tn+"Elements("+tn+" element) throws IOException {\n");
    composer.append("    compose"+ti.getAncestorName()+"Elements(element);\n");

    if (!analysis.isInterface()) {
      for (ElementDefinition ed : ti.getChildren()) {
        if (!ed.hasRepresentation(PropertyRepresentation.XMLATTR)) {
          genElementCompose(analysis, ti, ed, null);
        }
      }
    }
    composer.append("  }\n\n");    
  }

  private void genElementCompose(Analysis analysis, TypeInfo ti, ElementDefinition ed, ElementDefinition inh) throws Exception {
    String name = ed.getName();
    if (isNamedElementExtensions(ed)) {
      parser.append("    // todo: Named Element Extensions\n");
     
    } else if (name.endsWith("[x]") || name.equals("[type]")) {
      String en = name.endsWith("[x]") && !name.equals("[x]") ? name.replace("[x]", "") : "value";
      String pfx = name.endsWith("[x]") ? name.replace("[x]", "") : "";
      composer.append("    if (element.has"+upFirst(getElementName(en, false))+"()) {\n");
      composer.append("      composeType(\""+escapeJavaString(pfx)+"\", element.get"+upFirst(getElementName(en, false))+"());\n");
      composer.append("    }");
    } else {
      String comp = null;
      String en = null;
      String tn = ed.getUserString("java.type");
      if (ed.hasUserData("java.enum")) {
        EnumInfo ei = (EnumInfo) ed.getUserData("java.enum");
        ValueSet vs = ei.getValueSet();
        boolean enShared = vs.hasUserData("shared") || vs.hasUserData("java.core.enum");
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
        } else if (isPrimitive(ed)) {
          comp = "compose"+tn.substring(0, tn.length()-4);
        } else if (tn.contains("Reference(")) {
          comp = "composeReference";
          tn = "Reference";
        } else if (tn.contains("canonical(")) {
          comp = "composeCanonical";
          tn = "CanonicalType";
        } else if (tn.contains("(")) {
          comp = "compose"+tn;
        } else if ((ed.hasContentReference() || ed.isInlineType()) && !tn.startsWith(analysis.getClassName()) ) {
          comp = "compose"+analysis.getClassName()+tn;
        } else {
          comp = "compose"+tn;
        }
      }
      
      if (ed.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC) && !isAbstractGeneratedType(ed)) {
        typeSpecifiers.add(new TypeSpecifier(comp, tn, ed));
      }
      if (ed.unbounded()) {
        if (en != null) {
          composer.append("      if (element.has"+upFirst(getElementName(name, false))+"()) \n");
          composer.append("        for (Enumeration<"+en+"> e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
          composer.append("          composeEnumeration(\""+escapeJavaString(name)+"\", e, new "+en+"EnumFactory("+(isR6() ? "modelContext" : "")+"));\n");
        } else {
          String stn = ed.isInlineType() || ed.hasContentReference() ? analysis.getClassName()+"."+tn : tn;
//          String pfx = ed.isInlineType() || ed.hasContentReference() ? analysis.getClassName() : "";

          composer.append("    if (element.has"+upFirst(getElementName(name, false))+"()) { \n");
          if (stn.contains(".") || !stn.contains("Component")) {
            composer.append("      for ("+stn+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");
          } else {
            composer.append("      for ("+analysis.getName()+"."+stn+" e : element.get"+upFirst(getElementName(name, false))+"List()) \n");            
          }
          if (ed.typeSummary().equals("Resource")) { 
            composer.append("        {\n");
            composer.append("          xml.enter(FHIR_NS, \""+escapeJavaString(name)+"\");\n");
            composer.append("          "+comp+"(e);\n");
            composer.append("          xml.exit(FHIR_NS, \""+escapeJavaString(name)+"\");\n");
            composer.append("        }\n");            
          } else {
            composer.append("          "+comp+"(\""+escapeJavaString(name)+"\", e); // a\n");
          }
          composer.append("    }\n");
        }
      } else if (en != null) {
        composer.append("    if (element.has"+upFirst(getElementName(name, false))+"Element())\n"); 
        composer.append("      composeEnumeration(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element(), new "+en+"EnumFactory("+(isR6() ? "modelContext" : "")+"));\n");
      } else if (!"xhtml".equals(ed.typeSummary()) && (isJavaPrimitive(ed) || ed.typeSummary().startsWith("canonical("))) {
        composer.append("    if (element.has"+upFirst(getElementName(name, false))+"Element()) {\n");
        composer.append("      "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"Element());\n");
        composer.append("    }\n");
      } else if (ed.typeSummary().equals("Resource")) {
        composer.append("    if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("      xml.enter(FHIR_NS, \""+escapeJavaString(name)+"\");\n");
        composer.append("      "+comp+"(element.get"+upFirst(getElementName(name, false))+"());\n");
        composer.append("      xml.exit(FHIR_NS, \""+escapeJavaString(name)+"\");\n");
        composer.append("    }\n");
      } else if (inh != null && inh.unbounded()) {
        composer.append("    if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("      "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"FirstRep());\n");
        composer.append("    }\n");
      } else {
        composer.append("    if (element.has"+upFirst(getElementName(name, false))+"()) {\n");
        composer.append("      "+comp+"(\""+escapeJavaString(name)+"\", element.get"+upFirst(getElementName(name, false))+"());\n");
        composer.append("    }\n");
      }
    }
  }
  
  private String upFirst(String n) {
    return n.substring(0,1).toUpperCase() + n.substring(1);
  }


}