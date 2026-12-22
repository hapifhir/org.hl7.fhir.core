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
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CompartmentDefinition.CompartmentDefinitionResourceComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.Enumerations.SearchParamType;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.utilities.TypesUtilities;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;


/*
changes for James
- lazy construction of lists
- getX will construct if null
- add hasX
  
*/
@Slf4j
public class JavaResourceGenerator extends JavaBaseGenerator {

  public enum JavaGenClass { Type, Resource, Constraint }
	private JavaGenClass clss;
  private String allfields;
  private long hashSum;

	
	public JavaResourceGenerator(OutputStream out, Definitions definitions, Configuration configuration, String genDate, String version, String packageName) throws UnsupportedEncodingException {
		super(out, definitions, configuration, version, genDate, packageName);
	}

	// public void generate(ElementDefinition root, String name, JavaGenClass clss, ProfiledType cd, Date genDate, String version, boolean isAbstract, Map<String, SearchParameterDefn> nameToSearchParamDef, ElementDefinition template) throws Exception {
	public void generate(Analysis analysis) throws Exception {   
		if (analysis.getStructure().getKind() == StructureDefinitionKind.RESOURCE) {
		  clss = JavaGenClass.Resource;
		} else {
		  clss = JavaGenClass.Type;
		}    
    write(startVMarkValue());
    write("\n");
		write("package "+packageName+";\n");
    startMark(version, genDate);
		
    boolean hl = true; // hasList(root);
    boolean hh = hasXhtml(analysis.getStructure().getSnapshot().getElementList());
    boolean hd = hasDecimal(analysis.getStructure().getSnapshot().getElementList());
    boolean hs = hasString(analysis.getStructure().getSnapshot().getElementList());
    boolean he = hasSharedEnums(analysis.getStructure().getSnapshot().getElementList());
    boolean hn = hasNestedTypes(analysis.getStructure().getSnapshot().getElementList());
    if (hl || hh || hd || he) {
      if (hl) {
        write("import java.util.ArrayList;\n");
        write("import java.util.Date;\n");
        write("import java.util.List;\n");
      } else {
        write("import java.util.Date;\n");

      }
      if (hh) {
        write("import org.hl7.fhir.utilities.xhtml.NodeType;\n");
        write("import org.hl7.fhir.utilities.xhtml.XhtmlNode;\n");
      }
      if (hd)
        write("import java.math.*;\n");
      if (hs)
        write("import org.hl7.fhir.utilities.Utilities;\n");
      if (he)
        write("import "+packageName+".Enumerations.*;\n");
    }
    write("import org.hl7.fhir.exceptions.FHIRException;\n");
    if (isR6()) {
      write("import java.util.EnumSet;\n");
      write("import org.hl7.fhir.model.*;\n");
      write("import org.hl7.fhir.model.core.*;\n");
      write("import org.hl7.fhir.model.Base.CopyObjectOptions;\n");
    } else {
      write("import org.hl7.fhir.model.core.*;\n");
    }
    write("import org.hl7.fhir.instance.model.api.ICompositeType;\n");
    if (clss == JavaGenClass.Resource) {
      write("import ca.uhn.fhir.model.api.annotation.ResourceDef;\n");
      write("import ca.uhn.fhir.model.api.annotation.SearchParamDefinition;\n");
    } 
    if (clss == JavaGenClass.Resource || "BackboneElement".equals(analysis.getName()) || "BackboneType".equals(analysis.getName())) {
      write("import org.hl7.fhir.instance.model.api.IBaseBackboneElement;\n");
      write("import org.hl7.fhir.instance.model.api.IBaseDatatypeElement;\n");
    }
    write("import ca.uhn.fhir.model.api.annotation.Child;\n");
    write("import ca.uhn.fhir.model.api.annotation.ChildOrder;\n");
    if (clss != JavaGenClass.Resource) {
      write("import ca.uhn.fhir.model.api.annotation.DatatypeDef;\n");
    }
    write("import ca.uhn.fhir.model.api.annotation.Description;\n");
    write("import ca.uhn.fhir.model.api.annotation.Block;\n");
    
    write("\n");
    if (config.getIni().hasProperty("imports", analysis.getName())) {
      String[] imports = config.getIni().getStringProperty("imports", analysis.getName()).split("\\,");
      for (String imp : imports) {
        write("import "+imp.replace("{{pid}}", packageName)+";\n");
      }
    }
    
		jdoc("", replaceTitle(analysis.getName(), analysis.getStructure().getDescription()));
		TypeInfo ti = analysis.getRootType();
		boolean hasChildren = ti.getChildren().size() > 0;
		String superName = analysis.getAncestor() == null ? null : analysis.getAncestor().getName();
		
    String hierarchy = analysis.getAncestor() != null ? "extends "+fixExtendsName(superName) : "extends LogicalBase";
		
    if (clss == JavaGenClass.Resource) {
      if (!analysis.isAbstract()) {
        write("@ResourceDef(name=\""+escapeJavaString(upFirst(analysis.getName()).replace("ListResource", "List"))+"\", profile=\"http://hl7.org/fhir/StructureDefinition/"+escapeJavaString(upFirst(analysis.getName()))+"\")\n");
      }
    } else {
      write("@DatatypeDef(name=\""+escapeJavaString(upFirst(analysis.getName()))+"\")\n");
      hierarchy = hierarchy + " implements ICompositeType";
    }
    
    if (config.getIni().hasProperty("hierarchy", analysis.getName()) ) {
      String h = config.getIni().getStringProperty("hierarchy", analysis.getName());
      if (analysis.getAncestor() != null) {
        h = h.replace("{{super}}", superName);
      }
      hierarchy = h;
    }
				
    write(generatedAnnotationValue()+"\n");
    write("public "+(analysis.isAbstract()? "abstract " : "")+"class "+analysis.getClassName()+" "+hierarchy.trim()+" {\n");
		write("\n");

		for (String s : sorted(analysis.getEnums().keySet())) {
  		EnumInfo e = analysis.getEnums().get(s);
		  generateEnum(e, analysis.getClassName());
		}
    for (TypeInfo t : analysis.getTypeList()) {
		  generateType(analysis, t);
		}

		allfields = "";
		int i = 0;
		for (ElementDefinition e : ti.getChildren()) {
		  if (!analysis.isInterface()) {
		    generateField(analysis, ti, e, "    ", i++);
		  }
		}
		write("    private static final long serialVersionUID = "+Long.toString(allfields.hashCode())+"L;\n\n");
		hashSum = hashSum + allfields.hashCode();

		List<ElementDefinition> mandatory = new ArrayList<ElementDefinition>();
		generateConstructor(analysis.getClassName(), mandatory, "  ");      
		if (hasChildren) {
		  for (ElementDefinition e : ti.getChildren()) {
		    if (e.getMin() > 0)
		      mandatory.add(e);
		  }
		  if (mandatory.size() > 0)
		    generateConstructor(analysis.getClassName(), mandatory, "  ");

		  generateTypeSpecificConstructors(analysis.getClassName());

		  for (ElementDefinition e : ti.getChildren()) {
	      if (analysis.isInterface()) {
          generateAbstractAccessors(analysis, ti, e, "    ");
	      } else {
		      generateAccessors(analysis, ti, e, "    ", matchingInheritedElement(ti.getInheritedChildren(), e, analysis.getName()));
	      }
		  }
		  if (!analysis.isInterface() && ti.getInheritedChildren() != null) {
		    for (ElementDefinition e : filterInherited(ti.getInheritedChildren(), ti.getChildren())) {
		      generateUnimplementedAccessors(analysis, ti, e, "    ");
		    }
		  }

		  generateChildrenRegister(analysis, ti, "    ");
		  generatePropertyGetterId(analysis, ti, "    ");
		  generatePropertySetterId(analysis, ti, "    ");
		  generatePropertySetterName(analysis, ti, "    ");
		  generateRemoveChild(analysis, ti, "    ");
		  generatePropertyMaker(analysis, ti, "    ");
		  generatePropertyTypeGetter(analysis, ti, "    ");
		  generateChildAdder(analysis, ti, "    ");
		}
		generateFhirType(analysis.getName());
      
//      // check for mappings
//      for (String map : root.getMappings().keySet()) {
//        if ("http://hl7.org/fhir/workflow".equals(map)) {
//          String namenn = root.getMapping(map);
//          if (patterns.containsKey(namenn)) {
//            generateImpl(namenn, patterns.get(namenn), upFirst(name), root, version, genDate);
//          }
//        }
//      }

		generateCopy(analysis, ti, false);
		generateSetModelContext(analysis, ti, "    ");
    if (hasChildren) {
		  generateEquals(analysis, ti, false);
		  generateIsEmpty(analysis, ti, false);
    }

		if ((clss == JavaGenClass.Resource || Utilities.existsInList(superName, "Resource", "DomainResource")) && !analysis.isAbstract()) {
		  write("  @Override\n");
		  write("  public "+(isR6() ? "String" : "ResourceType")+" getResourceType() {\n");
		  if (isR6()) {
		    // there is no ResourceType enumeration in R6 - resource types are just strings
		    write("    return \""+escapeJavaString(analysis.getName())+"\";\n");
		  } else {
		    write("    return ResourceType.Custom;\n");
		  }
		  write("   }\n");
		  write("\n"); 
      write("  public String getCustomResourceName() {\n");
      write("    return \""+escapeJavaString(analysis.getName())+"\";\n");
      write("   }\n");
      write("\n"); 
		}		

		// Write resource fields which can be used as constants in client code
		// to refer to standard search params
		Set<String> spcodes = new HashSet<>();
		// generate search parameter constants in a stable (alphabetical by code)
		// order so the generated source does not churn between runs
		List<SearchParameter> sortedSearchParams = new ArrayList<>(analysis.getSearchParams());
		Collections.sort(sortedSearchParams, (a, b) -> a.getCode().compareTo(b.getCode()));
		for (SearchParameter sp : sortedSearchParams) {
		  String code = sp.getCode();
		  if (!spcodes.contains(code)) {
		    spcodes.add(code);

		    /* 
		     * For composite codes we want to find the two param this is a composite
		     * of. We generate search parameter constants which reference the 
		     * component parts of the composite.  
		     */
		    if (sp.getType() == SearchParamType.COMPOSITE) {
		      if (code.endsWith("-[x]")) {
		        // partialCode will have "value" in this example
		        String partialCode = code.substring(0, code.length() - 4);
		        partialCode = partialCode.substring(partialCode.lastIndexOf('-') + 1);

		        // rootCode will have "component-code"
		        String rootCode = code.substring(0, code.indexOf("-" + partialCode));

		        /*
		         * If the composite has the form "foo-bar[x]" we expand this to create 
		         * a constant for each of the possible [x] values, so that client have
		         * static binding to the individual possibilities. AFAIK this is only
		         * used right now in Observation (e.g. for code-value-[x]) 
		         */
		        for (SearchParameter nextCandidate : sortedSearchParams) {
		          if (nextCandidate.getCode().startsWith(partialCode)) {
		            String nextCompositeCode = rootCode + "-" + nextCandidate.getCode();
		            String[] compositeOf = new String[] { rootCode, nextCandidate.getCode() };
		            writeSearchParameterField(analysis.getName(), clss, analysis.isAbstract(), sp, nextCompositeCode, compositeOf, analysis.getSearchParams(), analysis.getName());
		          }
		        }
		      } else {
		        SearchParameter comp0 = definitions.getSearchParams().get(sp.getComponentList().get(0).getDefinition());
		        SearchParameter comp1 = definitions.getSearchParams().get(sp.getComponentList().get(1).getDefinition());
		        if (comp0 != null && comp1 != null) {
		          String[] compositeOf = new String[] { comp0.getCode(), comp1.getCode() };
		          writeSearchParameterField(analysis.getName(), clss, analysis.isAbstract(), sp, sp.getCode(), compositeOf, analysis.getSearchParams(), analysis.getName());
		        }
		      }  
		    } else if (code.contains("[x]")) {
		      /*
		       * We only know how to handle search parameters with [x] in the name
		       * where it's a composite, and the [x] comes last. Are there other possibilities?
		       */
		      throw new Exception("Unable to generate constant for search parameter: " + code);
		    } else {
		      writeSearchParameterField(analysis.getName(), clss, analysis.isAbstract(), sp, code, null, analysis.getSearchParams(), analysis.getName());
		    }
		  }
		}

		if (VersionUtilities.isR4BVer(version)) {
		  String extras = config.getIni().getStringProperty("R4B.NullImplementation", analysis.getName());
		  if (!Utilities.noString(extras)) {
		    String[] extraItems = extras.split("\\,");
		    for (String n : extraItems) {
		      String t = n.substring(n.indexOf(":")+1);
		      n = n.substring(0, n.indexOf(":"));
		      if (n.endsWith("[]")) {
		        n = Utilities.capitalize(n.substring(0, n.length()-2));
		        write("      @Override\n");
		        write("      public List<"+t+"> get"+n+"List() {\n");
		        write("        return new ArrayList<>();\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public CanonicalResource set"+n+"List(List<"+t+"> the"+n+") {\n");
		        write("        return this;\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public boolean has"+n+"() {\n");
		        write("        return false;\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public "+t+" add"+n+"() {\n");
		        write("	        return null;\n");
		        write("	      }\n");
		        write("	      \n");
		        write("      @Override\n");
		        write("      public CanonicalResource add"+n+"("+t+" t) {\n");
		        write("        return null;\n");
		        write("	      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public "+t+" get"+n+"FirstRep() {\n");
		        write("        return new "+t+"();\n");
		        write("      }\n");
		        write("      \n");
		      } else if (t.contains("|")) {
		        n = Utilities.capitalize(n);
		        String t1 = t.substring(0, t.indexOf("|"));
		        String t2 = t.substring(t.indexOf("|")+1);
		        write("      @Override\n");
		        write("      public "+t1+" get"+n+"() {\n");
		        if ("boolean".equals(t1)) {
		          write("        return false;\n");
		        } else {
		          write("        return new "+t1+"();\n");
		        }
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public "+t2+" get"+n+"Element() {\n");
		        write("        return new "+t2+"();\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public CanonicalResource set"+n+"("+t1+" the"+n+") {\n");
		        write("        return this;\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public CanonicalResource set"+n+"Element("+t2+" the"+n+") {\n");
		        write("        return this;\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public boolean has"+n+"() {\n");
		        write("        return false;\n");
		        write("      }\n");
		        write("      \n");
		        write("      @Override\n");
		        write("      public boolean has"+n+"Element() {\n");
		        write("        return false;\n");
		        write("      }\n");
		        write("      \n");
		        write("      \n");		    
          } else {
            n = Utilities.capitalize(n);
            write("      @Override\n");
            write("      public "+t+" get"+n+"() {\n");
            write("        return new "+t+"();\n");
            write("      }\n");
            write("      \n");
            write("      @Override\n");
            write("      public CanonicalResource set"+n+"("+t+" the"+n+") {\n");
            write("        return this;\n");
            write("      }\n");
            write("      \n");
            write("      @Override\n");
            write("      public boolean has"+n+"() {\n");
            write("        return false;\n");
            write("      }\n");
            write("      \n");
            write("      @Override\n");
            write("      public boolean has"+n+"Element() {\n");
            write("        return false;\n");
            write("      }\n");
            write("      \n");
            write("      \n");        
		      }		    
		    }		  
		  }
		}
		if (config.getAdornments().containsKey(analysis.getClassName())) {
      write("// Manual code (from Configuration.txt):\n");
		  write(config.getAdornments().get(analysis.getClassName())+"\n");
      write("// end addition\n");
		}
		write("\n");
		write("}\n");
		write("\n");
		flush();
}

	private List<String> sorted(Set<String> keys) {
	  List<String> res = new ArrayList<>();
	  res.addAll(keys);
	  Collections.sort(res);
    return res;
  }

 
	private List<ElementDefinition> filterInherited(List<ElementDefinition> inherited, List<ElementDefinition> children) {
	  List<ElementDefinition> res = new ArrayList<>();
	  for (ElementDefinition t : inherited) {
	    if (!hasMatchingChild(children, t)) {
	      res.add(t);
	    }
	  }
	  return res;
	}

	private boolean hasMatchingChild(List<ElementDefinition> children, ElementDefinition m) {
	  String mtail = m.getPath().substring(m.getPath().indexOf("."));
	  for (ElementDefinition t : children) {
	    String ttail = t.getPath().substring(t.getPath().indexOf("."));
	    if (ttail.equals(mtail)) {
	      return true;
	    }
	    
	  }
	  return false;
	}

//  private void generateImpl(String namenn, ResourceDefn resourceDefn, String jn, ElementDefinition root, String version, Date genDate) throws Exception {
//// TODO - restore this 
////    write("  public "+namenn+" get"+namenn+"() {\n"); 
////    write("    return new "+jn+namenn+"Impl(this);\n"); 
////    write("  }\n"); 
////
////    // now, generate the implementation
////    JavaPatternImplGenerator jrg = new JavaPatternImplGenerator(ManagedFileAccess.outStream(javaPatternDir+jn+namenn+"Impl.java"), definitions, adornments, enumInfo);
////    jrg.generate(resourceDefn.getRoot(), jn, JavaGenClass.Resource, null, genDate, version, false, null, null, namenn, root);
////    jrg.close();
////
//  }

  /**
   * SearchParameters are loaded from external FHIR packages, so their text fields are untrusted.
   * Neutralise comment delimiters so a value cannot break out of a Javadoc comment into class-level code.
   */
  private static String sanitizeJavadoc(String text) {
    if (text == null) {
      return "";
    }
    return sanitizeComment(text);
  }

  private void writeSearchParameterField(String name, JavaGenClass clss, boolean isAbstract, SearchParameter sp, String code, String[] theCompositeOf, List<SearchParameter> searchParams, String rn) throws IOException {
    String constName = cleanSpName(code).toUpperCase();
    
    /*
     * SearchParamDefinition (SP_[name])
     */
    write(" /**\n"); 
    write("   * Search parameter: <b>" + sanitizeJavadoc(code) + "</b>\n");
    write("   * <p>\n");
    write("   * Description: <b>" + sanitizeJavadoc(sp.getDescription()) + "</b><br>\n");
    write("   * Type: <b>"+ sanitizeJavadoc(sp.getType().toCode()) + "</b><br>\n");
    write("   * Path: <b>" + sanitizeJavadoc(sp.getExpression()) + "</b><br>\n");
    write("   * </p>\n");
    write("   */\n");
    write("  @SearchParamDefinition(name=\"" + escapeJavaString(code) + "\", path=\"" + escapeJavaString(defaultString(sp.getExpression())) + "\", description=\""+escapeJavaString(sp.getDescription())+"\", type=\""+escapeJavaString(sp.getType().toCode()) + "\"");
    if (theCompositeOf != null && theCompositeOf.length > 0) {
      write(", compositeOf={");
      for (int i = 0; i < theCompositeOf.length; i++) {
        if (i > 0) {
          write(", ");
        }
        write("\"" + escapeJavaString(theCompositeOf[i]) + "\"");
      }
      write("}");
    }

    Set<String> providesMembershipIn = new TreeSet<String>();
    for (CompartmentDefinition next : this.definitions.getCompartments().getList()) {
      for (CompartmentDefinitionResourceComponent nextEntry : next.getResourceList()) {
        if (nextEntry.getCode().toCode().equals(upFirst(name))) {
          for (StringType nextPart : nextEntry.getParamList()) {
            if (nextPart.toString().equals(code)) {
              providesMembershipIn.add(next.getName());
            }
          }
        }
      }
    }

    if (providesMembershipIn.size() > 0) {
      write(", providesMembershipIn={ ");
      boolean first = true;
      for (String next : providesMembershipIn) {
        if (first) {
          first = false;
        } else {
          write(", ");
        }
        write("@ca.uhn.fhir.model.api.annotation.Compartment(name=\"" + escapeJavaString(upFirst(next)) + "\")");
      }
      write(" }");
    }

    Set<String> targets = new TreeSet<>();
    for (UriType c : sp.getTargetList()) {
      targets.add(c.primitiveValue());
    }
    if (targets != null && !targets.isEmpty() && !targets.contains("Any")) {
      write(", target={");
      boolean first = true;
      for (String nextTarget : targets) {
        if (first) {
          first = false;
        } else {
          write(", ");
        }
        write("List".equals(nextTarget) ? "ListResource" : nextTarget);
        write(".class");
      }
      write(" }");
    }
    
    write(" )\n");
    write("  public static final String SP_"+constName+" = \""+escapeJavaString(code)+"\";\n");

    String genericTypes = "";
    if (theCompositeOf != null && theCompositeOf.length > 0) {
      SearchParameter typeDef0 = findSearchParam(searchParams, theCompositeOf[0]);
      SearchParameter typeDef1 = findSearchParam(searchParams, theCompositeOf[1]);
      genericTypes = "<ca.uhn.fhir.rest.gclient." + upFirst(typeDef0.getType().toCode()) + "ClientParam" + ", ca.uhn.fhir.rest.gclient." + upFirst(typeDef1.getType().toCode()) + "ClientParam>";
    }
    
    /*
     * Client parameter ([name])
     */
    write(" /**\n"); 
    write("   * <b>Fluent Client</b> search parameter constant for <b>" + sanitizeJavadoc(code) + "</b>\n");
    write("   * <p>\n");
    write("   * Description: <b>" + sanitizeJavadoc(sp.getDescription()) + "</b><br>\n");
    write("   * Type: <b>"+ sanitizeJavadoc(sp.getType().toCode()) + "</b><br>\n");
    write("   * Path: <b>" + sanitizeJavadoc(sp.getExpression()) + "</b><br>\n");
    write("   * </p>\n");
    write("   */\n");
    write("  public static final ca.uhn.fhir.rest.gclient." + upFirst(sp.getType().toCode()) + "ClientParam" + genericTypes + " " + constName + " = new ca.uhn.fhir.rest.gclient." + upFirst(sp.getType().toCode()) + "ClientParam" + genericTypes + "(SP_" + constName + ");\n\n"); 
    
    if (sp.getType() == SearchParamType.REFERENCE && clss == JavaGenClass.Resource && !isAbstract) {
      String incName = upFirst(name) + ":" + code;
      write("/**\n"); 
      write("   * Constant for fluent queries to be used to add include statements. Specifies\n"); 
      write("   * the path value of \"<b>" + sanitizeJavadoc(incName) + "</b>\".\n" );
      write("   */\n" );
      write("  public static final ca.uhn.fhir.model.api.Include INCLUDE_" + cleanSpName(code).toUpperCase() + " = new ca.uhn.fhir.model.api.Include(\"" + escapeJavaString(incName) + "\").toLocked();\n\n");
    }
  }

  private SearchParameter findSearchParam(List<SearchParameter> searchParams, String code) {
    for (SearchParameter sp : searchParams) {
      if (sp.getCode().equals(code))
        return sp;
    }
    return null;
  }

  private String defaultString(String expression) {
    return expression == null ? "" : expression;
  }

  private void generateTypeSpecificConstructors(String theName) throws IOException {
    if ("Coding".equals(theName)) {
      write("    /**\n"); 
      write(    "     * Convenience constructor\n" ); 
      write(    "     * \n" );
      write(    "     * @param theSystem The {@link #setSystem(String) code system}\n"); 
      write(    "     * @param theCode The {@link #setCode(String) code}\n" );
      write(    "     * @param theDisplay The {@link #setDisplay(String) human readable display}\n"); 
      write(    "     */\n" );
      write(    "      public Coding(String theSystem, String theCode, String theDisplay) {\n"); 
      write(    "        setSystem(theSystem);\n");
      write(    "        setCode(theCode);\n");
      write(    "        setDisplay(theDisplay);\n"); 
      write(    "      }\n");
    }
    if ("Extension".equals(theName)) {
          write("    /**\n"); 
          write("     * Constructor\n"); 
          write("     */\n"); 
          write("    public Extension(String theUrl, IBaseDatatype theValue) {\n"); 
          write("      setUrl(theUrl);\n"); 
          write("      setValue(theValue);\n"); 
          write("    }\n"); 
          write("\n");
    } else if ("Reference".equals(theName)) {
      write("    /**\n"); 
          write("     * Constructor\n"); 
          write("     * \n"); 
          write("     * @param theReference The given reference string (e.g. \"Patient/123\" or \"http://example.com/Patient/123\")\n"); 
          write("     */\n"); 
          write("    public Reference(String theReference) {\n"); 
          write("      super(theReference);\n"); 
          write("    }\n"); 
          write("\n"); 
          write("    /**\n"); 
          write("     * Constructor\n"); 
          write("     * \n"); 
          write("     * @param theReference The given reference as an IdType (e.g. \"Patient/123\" or \"http://example.com/Patient/123\")\n"); 
          write("     */\n"); 
          write("    public Reference(IIdType theReference) {\n"); 
          write("      super(theReference);\n"); 
          write("    }\n"); 
          write("\n"); 
          write("    /**\n"); 
          write("     * Constructor\n"); 
          write("     * \n"); 
          write("     * @param theResource The resource represented by this reference\n"); 
          write("     */\n"); 
          write("    public Reference(IAnyResource theResource) {\n"); 
          write("      super(theResource);\n"); 
          write("    }\n"); 
          write("\n");
    } else if ("Quantity".equals(theName)) {
      write(" /**\n"); 
          write("   * Convenience constructor\n"); 
          write("   * \n"); 
          write("   * @param theValue The {@link #setValue(double) value}\n"); 
          write("   */\n"); 
          write("  public Quantity(double theValue) {\n"); 
          write("    setValue(theValue);\n"); 
          write("  }\n"); 
          write("\n"); 
          write("  /**\n"); 
          write("   * Convenience constructor\n"); 
          write("   * \n"); 
          write("   * @param theValue The {@link #setValue(long) value}\n"); 
          write("   */\n"); 
          write("  public Quantity(long theValue) {\n"); 
          write("    setValue(theValue);\n"); 
          write("  }\n"); 
          write("  \n"); 
          write("  /**\n"); 
          write("   * Convenience constructor\n"); 
          write("   * \n"); 
          write("   * @param theComparator The {@link #setComparator(QuantityComparator) comparator}\n"); 
          write("   * @param theValue The {@link #setValue(BigDecimal) value}\n"); 
          write("   * @param theSystem The {@link #setSystem(String)} (the code system for the units}\n"); 
          write("   * @param theCode The {@link #setCode(String)} (the code for the units}\n"); 
          write("   * @param theUnit The {@link #setUnit(String)} (the human readable display name for the units}\n"); 
          write("   */\n"); 
          write("  public Quantity(QuantityComparator theComparator, double theValue, String theSystem, String theCode, String theUnit) {\n"); 
          write("    setValue(theValue);\n"); 
          write("    setComparator(theComparator);\n"); 
          write("    setSystem(theSystem);\n"); 
          write("    setCode(theCode);\n"); 
          write("    setUnit(theUnit);\n"); 
          write("  }\n"); 
          write("\n"); 
          write("  /**\n"); 
          write("   * Convenience constructor\n"); 
          write("   * \n"); 
          write("   * @param theComparator The {@link #setComparator(QuantityComparator) comparator}\n"); 
          write("   * @param theValue The {@link #setValue(BigDecimal) value}\n"); 
          write("   * @param theSystem The {@link #setSystem(String)} (the code system for the units}\n"); 
          write("   * @param theCode The {@link #setCode(String)} (the code for the units}\n"); 
          write("   * @param theUnit The {@link #setUnit(String)} (the human readable display name for the units}\n"); 
          write("   */\n"); 
          write("  public Quantity(QuantityComparator theComparator, long theValue, String theSystem, String theCode, String theUnit) {\n"); 
          write("    setValue(theValue);\n"); 
          write("    setComparator(theComparator);\n"); 
          write("    setSystem(theSystem);\n"); 
          write("    setCode(theCode);\n"); 
          write("    setUnit(theUnit);\n"); 
          write("  }\n"); 
          write("");
    }
  }


  private void generateFhirType(String path) throws IOException {
    write("  public String fhirType() {\n");
    write("    return \""+escapeJavaString(path)+"\";\n\n");
    write("  }\n\n");
  }

  private String cleanSpName(String code) {
    StringBuilder b = new StringBuilder();
    for (char c : code.toCharArray())
      if (Character.isLetter(c)) {
        b.append(c);
      } else if (c == '-') {
        b.append('_');
      }
    return b.toString();
  }

  private String pipeSeparate(List<String> paths) {
    StringBuilder b = new StringBuilder();
    boolean first = true;
    for (String p : paths) {
      if (first)
        first = false;
      else
        b.append("|");
      b.append(p);
    }
    return b.toString();
  }

  private void jdoc(String indent, String text) throws IOException {
    write(indent+"/**\n");
		write(indent+" * "+sanitizeComment(text)+"\n");
		write(indent+" */\n");
  }

	private void generateChildrenRegister(Analysis analysis, TypeInfo ti, String indent) throws Exception {
	  String rn = analysis.getName();
	  boolean isInterface = analysis.isInterface();
	  List<ElementDefinition> children = ti.getChildren();
	  write(indent+"  protected void listChildren(List<Property> children) {\n");
    write(indent+"    super.listChildren(children);\n");
	  for (ElementDefinition e : children) {
      if (!isInterface && !e.typeSummary().equals("xhtml")) {
	      write(indent+"    children.add(new Property(\""+escapeJavaString(e.getName())+"\", \""+escapeJavaString(resolvedTypeCode(e))+"\", \""+escapeJavaString(replaceTitle(rn, e.getDefinition()))+"\", 0, "+(e.unbounded() ? "java.lang.Integer.MAX_VALUE" : e.getMax())+", "+getElementName(e.getName(), true)+(e.unbounded() ? "List" : "")+"));\n");
      }
	  }
	  write(indent+"  }\n\n");  
    if (isR6()) {
      generateVisitChildren(analysis, ti, indent);
    }
    write(indent+"  @Override\n");
    if (isR6()) {
      write(indent+"  public Property getNamedProperty(String _name, boolean _checkValid) throws FHIRException {\n");
      write(indent+"    switch (_name) {\n");
    } else {
      write(indent+"  public Property getNamedProperty(int _hash, String _name, boolean _checkValid) throws FHIRException {\n");
      write(indent+"    switch (_hash) {\n");
    }
    for (ElementDefinition e : children) {
      if (!isInterface && !e.typeSummary().equals("xhtml")) {
        write(indent+"    "+(isR6() ? "case \""+escapeJavaString(e.getName())+"\": " : "case "+propId(e.getName())+": /*"+e.getName()+"*/ "));
        write(" return new Property(\""+escapeJavaString(e.getName())+"\", \""+escapeJavaString(resolvedTypeCode(e))+"\", \""+escapeJavaString(replaceTitle(rn, e.getDefinition()))+"\", 0, "+(e.unbounded() ? "java.lang.Integer.MAX_VALUE" : e.getMax())+", "+getElementName(e.getName(), true)+(e.unbounded() ? "List" : "")+");\n");
        if (e.getName().endsWith("[x]")) {
          String n = e.getName().substring(0, e.getName().length()-3);
          write(indent+"    "+(isR6() ? "case \""+escapeJavaString(n)+"\": " : "case "+propId(n)+": /*"+n+"*/ "));
          write(" return new Property(\""+escapeJavaString(e.getName())+"\", \""+escapeJavaString(resolvedTypeCode(e))+"\", \""+escapeJavaString(replaceTitle(rn, e.getDefinition()))+"\", 0, "+(e.unbounded() ? "java.lang.Integer.MAX_VALUE" : e.getMax())+", "+getElementName(e.getName(), true)+");\n");
          if (e.typeSummary().equals("*")) {
            // master list in datatypes.html
            for (String t : new String[] {
                "base64Binary", "boolean", "canonical", "code", "date", "dateTime", "decimal", "id", "instant", "integer", "integer64", "markdown", "oid", 
                "positiveInt", "string", "time", "unsignedInt", "uri", "url", "uuid", "Address", "Annotation", "Attachment", "CodeableConcept", 
                "Coding", "ContactPoint", "HumanName", "Identifier", "Period", "Quantity", "Range", "Ratio", "Reference", "SampledData", 
                "Signature", "Timing", "Dosage"
                }) {
              String tn = n + Utilities.capitalize(t);
              write(indent+"    "+(isR6() ? "case \""+escapeJavaString(tn)+"\": " : "case "+propId(tn)+": /*"+tn+"*/ "));
              write(" return new Property(\""+escapeJavaString(e.getName())+"\", \""+escapeJavaString(resolvedTypeCode(e, t))+"\", \""+escapeJavaString(replaceTitle(rn, e.getDefinition()))+"\", 0, "+(e.unbounded() ? "java.lang.Integer.MAX_VALUE" : e.getMax())+", "+getElementName(e.getName(), true)+");\n");
            }
          } else for (TypeRefComponent tr : e.getTypeList()) {
            String tn = n + Utilities.capitalize(checkConstraint(tr.getCode()));
            write(indent+"    "+(isR6() ? "case \""+escapeJavaString(tn)+"\": " : "case "+propId(tn)+": /*"+tn+"*/ "));
            write(" return new Property(\""+escapeJavaString(e.getName())+"\", \""+escapeJavaString(resolvedTypeCode(e, tr.getCode()))+"\", \""+escapeJavaString(replaceTitle(rn, e.getDefinition()))+"\", 0, "+(e.unbounded() ? "java.lang.Integer.MAX_VALUE" : e.getMax())+", "+getElementName(e.getName(), true)+");\n");
          }
        }
      }
    }
    write(indent+"    default: return super.getNamedProperty("+(isR6() ? "_name, _checkValid" : "_hash, _name, _checkValid")+");\n");
    write(indent+"    }\n\n");  
    write(indent+"  }\n\n");  
  }
	
  private boolean isContentReference(ElementDefinition e) {
    // in the past, content references were represented as a type with the code @{path}, but
    // now they come as {url}#{path} in ElementDefinition.contentReference (and we don't care
    // about the url - it's always a reference to the structure definition being processed)
    if (e.hasContentReference()) {
      return true;
    }
    if (e.getTypeList().size() > 0) {
      String s = e.getTypeList().get(0).getCode();
      return s != null && s.contains("#");
    }
    return false;
  }

  /**
   * visitChildren() visits the same values as listChildren() lists, in the same order, but reads
   * the fields directly, and skips the absent ones, instead of building a Property for every
   * element. See Base.visitChildren() and IModelObjectVisitor
   */
  private void generateVisitChildren(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    write(indent+"  @Override\n");
    write(indent+"  protected void visitChildren(IModelObjectVisitor visitor) {\n");
    write(indent+"    super.visitChildren(visitor);\n");
    if (!analysis.isInterface()) {
      for (ElementDefinition e : ti.getChildren()) {
        String name = escapeJavaString(e.getName());
        if (e.typeSummary().equals("xhtml")) {
          continue; // as in listChildren()
        }
        String field = getElementName(e.getName(), true)+(e.unbounded() ? "List" : "");
        write(indent+"    if (this."+field+" != null) {\n");
        if (e.unbounded()) {
          write(indent+"      int i = 0;\n");
          write(indent+"      for (Base v : this."+field+") {\n");
          write(indent+"        if (v != null) {\n");
          write(indent+"          visitor.visit(this, \""+name+"\", i, v);\n");
          write(indent+"        }\n");
          write(indent+"        i++;\n");
          write(indent+"      }\n");
        } else {
          write(indent+"      visitor.visit(this, \""+name+"\", -1, this."+field+");\n");
        }
        write(indent+"    }\n");
      }
    }
    write(indent+"  }\n\n");
  }

  private String resolvedTypeCode(ElementDefinition e) {
    return resolvedTypeCode(e, null);
  }
  
  private String resolvedTypeCode(ElementDefinition e, String tf) {
    if (e.hasContentReference()) {
      return "@"+e.getContentReference().substring(e.getContentReference().indexOf("#")+1);
    }
    StringBuilder tn = new StringBuilder();
    boolean first = true;
    for (TypeRefComponent t : e.getTypeList()) {
      if ((tf == null || t.getWorkingCode().equals(tf)) && !Utilities.existsInList(t.getWorkingCode(), "Element", "BackboneElement")) {
        if (!first)
          tn.append("|");
        first = false;
        tn.append(t.getWorkingCode());
        if (t.hasTargetProfile()) {
          tn.append("(");
          boolean f = true;
          for (CanonicalType s : t.getTargetProfileList()) {
            //          if (definitions.hasLogicalModel(s)) {
            //            for (String sn : definitions.getLogicalModel(s).getImplementations()) {
            //              if (!f)
            //                tn.append("|");
            //              f = false;
            //              tn.append(sn);
            //            }
            //          } else {
            if (!f)
              tn.append("|");
            f = false;
            String stn = s.getValue().substring(40);
            if (stn.contains("|")) { // remove any version specifier from the canonical
              stn = stn.substring(0, stn.indexOf("|"));
            }
            tn.append("Resource".equals(stn) ? "Any" : stn);
            //          }
          }
          tn.append(")");
        }
      }
    }
    return tn.toString();
  }

  private void generateRemoveChild(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    if (!isR6()) {
      return;
    }
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    write(indent+"  @Override\n");
    write(indent+"  public void removeChild(String name, Base value) throws FHIRException {\n");
    write(indent+"    checkNotFrozen();\n");
    boolean first = true;
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        if (first) {
          write(indent+"    switch (name) {\n");
        }
        first = false;
        write(indent+"    case \""+escapeJavaString(e.getName())+"\":\n");
        String name = e.getName().replace("[x]", "");
        if (e.unbounded()) {
          write(indent+"      this.get"+upFirst(getElementName(name, false))+"List().remove(value);\n");
        } else if (e.typeSummary().equals("xhtml")) {
          // an XhtmlNode is not a Base, so no identity check is possible - just clear it
          write(indent+"      this."+getElementName(name, true)+" = null;\n");
        } else {
          // same semantics as List.remove: only remove what was asked for (null = clear regardless)
          String fn = getElementName(name, true);
          write(indent+"      if (value == null || value == this."+fn+") {\n");
          write(indent+"        this."+fn+" = null;\n");
          write(indent+"      }\n");
        }
        write(indent+"      return;\n");
      }
    }
    if (!first) {
      write(indent+"    default:\n");
      write(indent+"      super.removeChild(name, value);\n");
      write(indent+"    }\n");
    } else {
      write(indent+"    super.removeChild(name, value);\n");
    }
    write(indent+"  }\n\n");  
  }

  private void generatePropertyMaker(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    List<ElementDefinition> inheritedChildren = ti.getInheritedChildren();

    write(indent+"  @Override\n");
    if (isR6()) {
      write(indent+"  public Base makeProperty(String name) throws FHIRException {\n");
      write(indent+"    checkNotFrozen();\n");
      write(indent+"    switch (name) {\n");
    } else {
      write(indent+"  public Base makeProperty(int hash, String name) throws FHIRException {\n");
      write(indent+"    switch (hash) {\n");
    }
    for (ElementDefinition e : children) {
      String tn = e.getUserString("java.type");
      StructureDefinition sd = findType(e, tn);
      boolean abstractTarget = false;
      if (sd != null) {
        abstractTarget = sd.getAbstract() && !sd.getUrl().equals("http://hl7.org/fhir/StructureDefinition/Element") && !sd.getUrl().equals("http://hl7.org/fhir/StructureDefinition/BackboneElement");
      } else {
        abstractTarget = Utilities.existsInList(e.typeSummary(),"Base");
      }
      if (!isInterface) {
        if (abstractTarget) {
          write(indent+"    "+(isR6() ? "case \""+escapeJavaString(e.getName())+"\":" : "case "+propId(e.getName())+": /*"+escapeJavaString(e.getName())+"*/")+"\n");
          write("          throw new Error(\"Unable to make an instance of the abstract property '"+escapeJavaString(e.getName())+"'\");\n");
        } else {
          ElementDefinition inh = inheritedChildren == null ? null : matchingInheritedElement(inheritedChildren, e, analysis.getName());
          if (!e.typeSummary().equals("xhtml")) {
            genPropMaker(indent, e, tn, e.getName(), inh);
          } else {
            write(indent+"    "+(isR6() ? "case \"div\":" : "case "+propId("div")+": /*div*/")+"\n");
            write("          if (div == null)\n");
            write("            div = new XhtmlNode(NodeType.Element, \"div\");\n");
            write("          return new StringType("+(isR6() ? "modelContext, " : "")+"new org.hl7.fhir.utilities.xhtml.XhtmlComposer(true).composeEx(this.div));\n");
          }
          if (e.getName().endsWith("[x]")) {
            genPropMaker(indent, e, tn, e.getName().replace("[x]", ""), inh);
          }
        }
      }
    }
    write(indent+"    default: return super.makeProperty("+(isR6() ? "name" : "hash, name")+");\n");
    write(indent+"    }\n\n");  
    write(indent+"  }\n\n");  
  }

  private void genPropMaker(String indent, ElementDefinition e, String tn, String elementname, ElementDefinition inh) throws IOException {
    write(indent+"    "+(isR6() ? "case \""+escapeJavaString(elementname)+"\": " : "case "+propId(elementname)+": "));
    String name = e.getName().replace("[x]", "");
    if (isPrimitive(e.typeSummary()) || (e.getTypeList().size() == 1 && e.typeSummary().startsWith("canonical("))) {
      if (e.unbounded())
        write(" return add"+upFirst(getElementName(name, false))+"Element();\n");
      else if ("Reference.reference".equals(e.getPath()) && "Reference".equals(upFirst(getElementName(name, false))))
        write(" return get"+upFirst(getElementName(name, false))+"Element_();\n");
      else
        write(" return get"+upFirst(getElementName(name, false))+"Element();\n");
    } else if (e.typeSummary().equals("Resource") || e.typeSummary().equals("DomainResource")) {
      write("throw new FHIRException(\"Cannot make property "+escapeJavaString(e.getName())+" as it is not a complex type\"); // "+tn+"\n");
    } else if (e.unbounded()) {
      write(" return add"+upFirst(getElementName(name, false))+"(); \n");
    } else if (inh != null && inh.unbounded()) {
      write(" return get"+upFirst(getElementName(name, false))+"FirstRep();\n");
    } else  {
      write(" return get"+upFirst(getElementName(name, false))+"();\n");
    }
  }

  private void generatePropertySetterName(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    write(indent+"  @Override\n");
    write(indent+"  public Base setProperty(String name, Base value) throws FHIRException {\n");
    if (isR6()) {
      write(indent+"  checkNotFrozen();\n");
    }
    boolean first = true;
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        String tn = e.getUserString("java.type");
        if (first) 
          write(indent+"    ");
        else
          write(indent+"    } else ");
        first = false;
        write("if (name.equals(\""+escapeJavaString(e.getName())+"\")) {\n");
        String name = e.getName().replace("[x]", "");
        String cn = "("+tn+") value";
        if (!Utilities.existsInList(e.typeSummary(), "Element", "BackboneElement")) {
          if (e.typeSummary().equals("xhtml")) {
            cn = "TypeConvertor.castToXhtml(value)";
          } else if (tn.contains("Enumeration<")) { // enumeration
            write(indent+"      value = new "+tn.substring(tn.indexOf("<")+1, tn.length()-1)+"EnumFactory("+(isR6() ? "modelContext" : "")+").fromType(TypeConvertor.castToCode(value));\n");
            cn = "(Enumeration) value";
          } else if (e.getTypeList().size() == 1 && !e.typeSummary().equals("*") && !isContentReference(e)) {
            StructureDefinition sd = definitions.getContext().fetchTypeDefinition(e.getTypeFirstRep().getCode());
            String tnn = checkConstraint(getTypeName(e));
            if (!isCoreType(sd) || sd.getKind() == StructureDefinitionKind.LOGICAL) {
              cn = "("+upFirst(tn)+") value";              
            } else if ("Base".equals(tnn)) {
              cn = "("+tn+") value"; ;                
            } else if (definitions.getContext().getResourceNames().contains(tnn)) {
              cn = "("+tn+") value";              
            } else {              
              cn = "TypeConvertor.castTo"+upFirst(tnn)+"(value)";
              if (cn.contains("Type(")) {
                cn = cn.replace("Type(", "(");
              }
            }
          } else if (e.getTypeList().size() > 0 && !isContentReference(e)) { 
            cn = "TypeConvertor.castToType(value)";
          }
        }
        if (e.unbounded()) {
          write(indent+"      this.get"+upFirst(getElementName(name, false))+"List().add("+cn+"); // "+tn+"\n");
        } else {
          write(indent+"      this."+getElementName(name, true)+" = "+cn+"; // "+tn+"\n");
          if (isR6() && !e.typeSummary().equals("xhtml")) {
            write(indent+"      if (this."+getElementName(name, true)+" != null) {\n");
            write(indent+"        this."+getElementName(name, true)+".setModelContext(this.modelContext);\n");
            write(indent+"      }\n");
          }
        }
      }
    }
    if (!first)
      write(indent+"    } else\n");
    write(indent+"      return super.setProperty(name, value);\n");
    if (!first)
      write(indent+"    return value;\n");
    write(indent+"  }\n\n");  
  }


  private void generatePropertySetterId(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    if (isR6()) {
      return; // R6 Base has no hash-based property machinery
    }
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    write(indent+"  @Override\n");
    write(indent+"  public Base setProperty(int hash, String name, Base value) throws FHIRException {\n");
    write(indent+"    switch (hash) {\n");
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        String tn = e.getUserString("java.type");
        String name = e.getName().replace("[x]", "");
        write(indent+"    case "+propId(name)+": // "+name+"\n");
        String cn = "("+tn+") value";
        if (!Utilities.existsInList(e.typeSummary(), "Element", "BackboneElement")) {
          if (e.typeSummary().equals("xhtml")) {
            cn = "TypeConvertor.castToXhtml(value)";
          } if (tn.contains("Enumeration<")) { // enumeration
            write(indent+"      value = new "+tn.substring(tn.indexOf("<")+1, tn.length()-1)+"EnumFactory("+(isR6() ? "modelContext" : "")+").fromType(TypeConvertor.castToCode(value));\n");
            cn = "(Enumeration) value";
          } else if (e.getTypeList().size() == 1 && !e.typeSummary().equals("*") && !isContentReference(e)) { 
            StructureDefinition sd = definitions.getContext().fetchTypeDefinition(e.getTypeFirstRep().getCode());
            String tnn = checkConstraint(getTypeName(e));
            if (!isCoreType(sd) || sd.getKind() == StructureDefinitionKind.LOGICAL) {
              cn = "("+upFirst(tn)+") value";              
            } else if ("Base".equals(tnn)) {
              cn = "("+tn+") value";                
            } else if (definitions.getContext().getResourceNames().contains(tnn)) {
              cn = "("+tn+") value";              
            } else {
              if (tnn.endsWith("Type")) {
                tnn = tnn.substring(0, tnn.length()-4);
              }
              cn = "TypeConvertor.castTo"+upFirst(tnn)+"(value)";
            }
          } else if (e.getTypeList().size() > 0 && !isContentReference(e)) { 
            cn = "TypeConvertor.castToType(value)";
          }
        }
        if (e.unbounded()) {
          write(indent+"      this.get"+upFirst(getElementName(name, false))+"List().add("+cn+"); // "+tn+"\n");
        } else {
          write(indent+"      this."+getElementName(name, true)+" = "+cn+"; // "+tn+"\n");
        }
        write(indent+"      return value;\n");
      }
    }
    write(indent+"    default: return super.setProperty(hash, name, value);\n");
    write(indent+"    }\n\n");  
    write(indent+"  }\n\n");  
  }

  private void generatePropertyGetterId(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    write(indent+"  @Override\n");
    if (isR6()) {
      write(indent+"  public Base[] getNamedValue(String name, boolean checkValid) throws FHIRException {\n");
      write(indent+"    switch (name) {\n");
    } else {
      write(indent+"  public Base[] getProperty(int hash, String name, boolean checkValid) throws FHIRException {\n");
      write(indent+"    switch (hash) {\n");
    }
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        String tn = e.getUserString("java.type");
        String name = e.getName().replace("[x]", "");
        write(indent+"    "+(isR6() ? "case \""+escapeJavaString(name)+"\": " : "case "+propId(name)+": /*"+name+"*/ "));
        if (e.unbounded()) {
          write("return this."+getElementName(name, true)+"List == null ? new Base[0] : this."+getElementName(name, true)+"List.toArray(new Base[this."+getElementName(name, true)+"List.size()]); // "+tn+"\n");
        } else if (e.typeSummary().equals("xhtml")) {
          write("return this."+getElementName(name, true)+" == null ? new Base[0] : new Base[] {new StringType("+(isR6() ? "modelContext, " : "")+"new org.hl7.fhir.utilities.xhtml.XhtmlComposer(true).composeEx(this."+getElementName(name, true)+"))}; // "+tn+"\n");
        } else {
          write("return this."+getElementName(name, true)+" == null ? new Base[0] : new Base[] {this."+getElementName(name, true)+"}; // "+tn+"\n");
        }
      }
    }
    write(indent+"    default: return super."+(isR6() ? "getNamedValue(name, checkValid)" : "getProperty(hash, name, checkValid)")+";\n");
    write(indent+"    }\n\n");  
    write(indent+"  }\n\n");  
  }

  private void generatePropertyTypeGetter(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    if (isR6()) {
      return; // getTypesForProperty was deleted from the R6 Base (derivable from getNamedProperty)
    }
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    write(indent+"  @Override\n");
    write(indent+"  public String[] getTypesForProperty(int hash, String name) throws FHIRException {\n");
    write(indent+"    switch (hash) {\n");
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        String name = e.getName().replace("[x]", "");
        write(indent+"    case "+propId(name)+": /*"+name+"*/ ");
        if (e.hasContentReference()) {
          write("return new String[] {\"@"+escapeJavaString(e.getContentReference().substring(e.getContentReference().indexOf("#")+1))+"\"};\n");
        } else {
          write("return new String[] {"+asCommaText(e.getTypeList())+"};\n");
        }
      }
    }
    write(indent+"    default: return super.getTypesForProperty(hash, name);\n");
    write(indent+"    }\n\n");  
    write(indent+"  }\n\n");  
  }

  private String asCommaText(List<TypeRefComponent> types) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    Set<String> tset = new HashSet<String>();
    for (TypeRefComponent t : types) {
      if (!Utilities.existsInList(t.getWorkingCode(),  "Element", "BackboneElement") && !tset.contains(t.getName())) {
        b.append("\""+escapeJavaString(t.getName())+"\"");
        tset.add(t.getName());
      }
    }
    return b.toString();
  }

  private String propId(String name) {
    return Integer.toString(name.hashCode());
  }

  private void generateChildAdder(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    boolean isInterface = analysis.isInterface();
    String parent = ti.getDefn().getPath();
    
    write(indent+"  @Override\n");
    write(indent+"  public Base addChild(String name) throws FHIRException {\n");
    if (isR6()) {
      write(indent+"  checkNotFrozen();\n");
    }
    boolean first = true;
    for (ElementDefinition e : children) {
      if (!isInterface) { 
        if (!e.typeSummary().equals("xhtml")) { 
          if (e.getTypeList().size() <= 1 && !e.typeSummary().equals("*")) {
            String tn = e.getUserString("java.type");
            String name = e.getName();
            String namet = e.getName();
            first = generateChildAddItem(indent, parent, first, e, tn, name, namet);
          } else {
            for (TypeRefComponent t : getTypes(e.getTypeList())) {
              if (!isAbstract(e.typeSummary())) {
                String tn = getTypename(t);
                String name = e.getName().replace("[x]", "");
                String namet = e.getName().replace("[x]", upFirst(checkConstraint(t.getName())));
                first = generateChildAddItem(indent, parent, first, e, tn, name, namet);
              }
            }
          }
        }
      }
    }
    if (!first)
      write(indent+"    else\n");
    write(indent+"      return super.addChild(name);\n");
    write(indent+"  }\n\n");  
  }

  private String checkConstraint(String name) {
    if ("SimpleQuantity".equals(name))
      return "Quantity";
    else
      return name;
  }

  private boolean generateChildAddItem(String indent, String parent, boolean first, ElementDefinition e, String tn, String name, String namet) throws IOException {
    if (first) 
      write(indent+"    ");
    else
      write(indent+"    else ");
    first = false;
    write("if (name.equals(\""+escapeJavaString(namet)+"\")) {\n");
    if (isPrimitive(e.typeSummary()) || e.typeSummary().startsWith("canonical("))
      write(indent+"      throw new FHIRException(\"Cannot call addChild on a singleton property "+escapeJavaString(parent)+"."+escapeJavaString(e.getName())+"\");\n"); 
    else if (isAbstract(e.typeSummary()))
      write(indent+"      throw new FHIRException(\"Cannot call addChild on an abstract type "+escapeJavaString(parent)+"."+escapeJavaString(e.getName())+"\");\n"); 
    else if (e.unbounded()) {
      write(indent+"      return add"+upFirst(getElementName(name, false))+"();\n");
    } else {
      write(indent+"      this."+getElementName(name, true)+" = new "+tn+"("+(isR6() ? "this.modelContext" : "")+");\n");
      write(indent+"      return this."+getElementName(name, true)+";\n");
    }
    write(indent+"    }\n");
    return first;
  }

  private List<TypeRefComponent> getTypes(List<TypeRefComponent> types) {
    if (types.size() == 1 && types.get(0).getName().equals("*")) {
      List<TypeRefComponent> t = new ArrayList<TypeRefComponent>();
      for (String s : TypesUtilities.wildcardTypes("5.0")) {
        t.add(new TypeRefComponent(null, s));
      }
      return t;
    }
    else
      return types;
  }

  private boolean isAbstract(String code) {
    StructureDefinition sd = definitions.getContext().fetchTypeDefinition(code);
    if (sd != null && sd.getAbstract()) {
      return true;
    }

    return Utilities.existsInList(code, "Resource", "Element", "BackboneElement");
  }

  private void generateConstructor(String className, List<ElementDefinition> params, String indent) throws IOException {
    if (isR6() && params.isEmpty()) {
      // two constructors: no arguments, and just the model context
      write(indent+"/**\n");
      write(indent+" * Constructor\n");
      write(indent+" */\n");
      write(indent+"  public "+className+"() {\n");
      write(indent+"    super();\n");
      write(indent+"  }\n\n");
      write(indent+"/**\n");
      write(indent+" * Constructor\n");
      write(indent+" *\n");
      write(indent+" * @param context the model context this object belongs to - all objects in a tree must share the same context (see Base.modelContext)\n");
      write(indent+" */\n");
      write(indent+"  public "+className+"(IModelContext modelContext) {\n");
      write(indent+"    super();\n");
      write(indent+"    this.modelContext = modelContext;\n");
      write(indent+"  }\n\n");
      return;
    }
    write(indent+"/**\n");
    write(indent+" * Constructor\n");
    write(indent+" */\n");
    write(indent+"  public "+className+"(");
    boolean first = true;
    if (isR6()) {
      write("IModelContext modelContext");
      first = false;
    }
    for (ElementDefinition e : params) {
      if (!first)
        write(", ");
      first = false;
      String tn = e.getUserString("java.type");
      if (definitions.hasPrimitiveType(e.typeSummary()) && !e.hasUserData("java.enum")) {
        if ("xhtml".equals(e.typeSummary())) {
          tn = "XhtmlNode";
        } else {
          tn = getSimpleType(tn);
        }
       
      } else if (tn.startsWith("Enumeration<")) {
        tn = tn.substring(12, tn.length()-1);
      }
      String en = getElementName(e.getName(), true);
      write(tn +" "+en);
    }
    write(") {\n");
    write(indent+"    super();\n");
    if (isR6()) {
      write(indent+"    this.modelContext = modelContext;\n");
    }
    for (ElementDefinition e : params) {
      String en = getElementName(e.getName(), true);
      if (e.unbounded()) {
        write(indent+"    this.add"+Utilities.capitalize(en)+"("+en+");\n");      
      } else {
        write(indent+"    this.set"+Utilities.capitalize(en).replace("Abstract_", "Abstract")+"("+en+");\n");
      }
    }
    write(indent+"  }\n\n");
  }

  private String upFirst(String name) {
		return name.substring(0,1).toUpperCase()+name.substring(1);
	}
  
	private boolean hasList(List<ElementDefinition>  list) {
		for (ElementDefinition e : list) {
			if (!e.getName().equals("text")) {
				if (e.unbounded())
					return true;
			}
		}
		return false;
	}

  private boolean hasDecimal(List<ElementDefinition>  list) {
    for (ElementDefinition e : list) {
      if (isDefinedInThisClass(e)) {
        if (e.typeSummary().equals("decimal")) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean hasString(List<ElementDefinition>  list) {
    for (ElementDefinition e : list) {
      if (isDefinedInThisClass(e)) {
       if (Utilities.existsInList(e.typeSummary(), "string", "id", "code", "uri", "oid", "uuid", "url", "canonical"))
          return true;
      }
    }
    return false;
  }

  private boolean hasNestedTypes(List<ElementDefinition> list) {
    for (ElementDefinition e : list) {
      if (isDefinedInThisClass(e)) {
        if (Utilities.charCount(e.getPath(), '.') >= 2);
          return true;
      }
    } 
    return false;
  }

  private boolean hasSharedEnums(List<ElementDefinition> list) {
    for (ElementDefinition e : list) {
      if (isDefinedInThisClass(e)) {
        if (e.getBinding() != null && e.getBinding().hasUserData("shared"));
          return true;
      }
    } 
    return false;
  }

  private boolean hasXhtml(List<ElementDefinition>  list) {
    for (ElementDefinition e : list) {
      if (isDefinedInThisClass(e)) {
        if (e.typeSummary().contains("xhtml"))
          return true;
      }
    }
    return false;
  }


	private boolean isDefinedInThisClass(ElementDefinition e) {
    return e.getPath().equals(e.getBase().getPath());
  }

  private void generateEnum(EnumInfo e, String className) throws Exception {
		String tn = e.getName();
		String tns = tn;
		if (tn.startsWith("Enumeration<")) {
		  tns = tn.substring(tn.indexOf("<")+1);
		  tns = tns.substring(0, tns.length()-1);
		} else {
		  tn = "Enumeration<"+tn+">";
		}
		ValueSet vs = e.getValueSet();
		if (vs.hasUserData("shared")) {
		  return;
		}
		ValueSet vse = expandValueSet(vs);
    if (vse == null) {
      // the generated code already refers to the enum (the analyser stamped the java types 
      // from the value set), so failing to generate it cannot be recovered from
      throw new FHIRException("Unable to expand the value set "+vs.getVersionedUrl()+" to generate the enum "+tns);
    }
    
		List<ValueSetExpansionContainsComponent> codes = vse.getExpansion().getContainsList();
    String url = vs.getUrl();
    CommaSeparatedStringBuilder el = new CommaSeparatedStringBuilder();

		write("    public enum "+tns+" {\n");
		int l = codes.size();
		int i = 0;
		for (ValueSetExpansionContainsComponent c : codes) {
			i++;
			String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      el.append(cc);
      String definition = definitions.getCodeDefinition(c.getSystem(), c.getCode());
      write("        /**\n");
      write("         * "+sanitizeComment(definition)+"\n");
      write("         */\n");      
			write("        "+cc.toUpperCase()+", \n");
		}
    write("        /**\n");
    write("         * added to help the parsers with the generic types\n");
    write("         */\n");      
    write("        NULL;\n");
    el.append("NULL");


		write("        public static "+tns+" fromCode(String codeString) throws FHIRException {\n");
		write("            if (codeString == null || \"\".equals(codeString))\n");
		write("                return null;\n");
    for (ValueSetExpansionContainsComponent c : codes) {
			String cc = Utilities.camelCase(c.getCode());
			cc = makeConst(cc);
			write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
			write("          return "+cc+";\n");
		}		
    write("        if (Configuration.isAcceptInvalidEnums())\n");
    write("          return null;\n");
    write("        else\n");
    write("          throw new FHIRException(\"Unknown "+escapeJavaString(tns)+" code '\"+codeString+\"'\");\n");
		write("        }\n");	

		write("        public String toCode() {\n");
		write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : codes) {
			String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
			write("            case "+cc+": return \""+escapeJavaString(c.getCode())+"\";\n");
		}   
    write("            case NULL: return null;\n");
		write("            default: return \"?\";\n");
		write("          }\n"); 
		write("        }\n"); 

    write("        public String getSystem() {\n");
    write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("            case "+cc+": return \""+escapeJavaString(c.getSystem())+"\";\n");
    }   
    write("            case NULL: return null;\n");
    write("            default: return \"?\";\n");
    write("          }\n"); 
    write("        }\n"); 

    write("        public String getDefinition() {\n");
    write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      String definition = definitions.getCodeDefinition(c.getSystem(), c.getCode());
      write("            case "+cc+": return \""+escapeJavaString(definition)+"\";\n");
    }   
    write("            case NULL: return null;\n");
    write("            default: return \"?\";\n");
    write("          }\n"); 
    write("        }\n"); 

    write("        public String getDisplay() {\n");
    write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("            case "+cc+": return \""+escapeJavaString(Utilities.noString(c.getDisplay()) ? c.getCode() : c.getDisplay())+"\";\n");
    }   
    write("            case NULL: return null;\n");
    write("            default: return \"?\";\n");
    write("          }\n"); 
    write("        }\n"); 
    // manual code for an enum local to a class: {config}/{Class}.{Enum}.java (shared enums are done
    // in JavaEnumerationsGenerator, keyed by the enum name alone)
    if (config.getAdornments().containsKey(className+"."+tns)) {
      write(config.getAdornments().get(className+"."+tns)+"\n");
    }

		write("    }\n");
		write("\n");

		
		write("  public static class "+tns+"EnumFactory implements EnumFactory<"+tns+"> {\n");
		if (isR6()) {
		  write("    private final IModelContext modelContext;\n");
		  write("    public "+tns+"EnumFactory(IModelContext modelContext) {\n");
		  write("      this.modelContext = modelContext;\n");
		  write("    }\n");
		  write("    public "+tns+"EnumFactory() {\n");
		  write("      this(null);\n");
		  write("    }\n");
		}
		write("    public "+tns+" fromCode(String codeString) throws IllegalArgumentException {\n");
		
		write("      if (codeString == null || \"\".equals(codeString))\n");
    write("            if (codeString == null || \"\".equals(codeString))\n");
    write("                return null;\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
      write("          return "+tns+"."+cc+";\n");
    }   
    write("        throw new IllegalArgumentException(\"Unknown "+escapeJavaString(tns)+" code '\"+codeString+\"'\");\n");
    write("        }\n"); 
    write("        public Enumeration<"+tns+"> fromType(PrimitiveType<?> code) throws FHIRException {\n");
    write("          if (code == null)\n");
    write("            return null;\n");
    write("          if (code.isEmpty())\n");
    write("            return new Enumeration<"+tns+">("+(isR6() ? "modelContext, " : "")+"this, "+tns+".NULL, code);\n");
    write("          String codeString = ((PrimitiveType) code).asStringValue();\n");
    write("          if (codeString == null || \"\".equals(codeString))\n");
    write("            return new Enumeration<"+tns+">("+(isR6() ? "modelContext, " : "")+"this, "+tns+".NULL, code);\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
      write("          return new Enumeration<"+tns+">("+(isR6() ? "modelContext, " : "")+"this, "+tns+"."+cc+", code);\n");
    }   
    write("        throw new FHIRException(\"Unknown "+escapeJavaString(tns)+" code '\"+codeString+\"'\");\n");
    write("        }\n"); 

    write("    public String toCode("+tns+" code) {\n");
    for (ValueSetExpansionContainsComponent c : codes) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("      if (code == "+tns+"."+cc+")\n        return \""+escapeJavaString(c.getCode())+"\";\n");
    }
    write("      return \"?\";\n"); 
    write("      }\n"); 
    
    write("    public String toSystem("+tns+" code) {\n");
    write("      return code.getSystem();\n");
    write("      }\n"); 
    write("    }\n"); 
    write("\n");
//    enumInfo.put("org.hl7.fhir."+jid+".model."+name+"."+tns, url+"|"+el.toString());
	}

  private void generateType(Analysis analysis, TypeInfo ti) throws Exception {
		String tn = ti.getName();
		ElementDefinition e = ti.getDefn();

		StructureDefinition sd = definitions.getType(e.typeSummary());
		List<ElementDefinition> children = ti.getChildren();
		write("    @Block()\n");
		write("    public static class "+tn+" extends "+fixExtendsName(sd.getName())+" {\n");

		allfields = "";
		int i = 1;
		for (ElementDefinition c : children) {
			generateField(analysis, ti, c, "        ", i++);
		}
		write("        private static final long serialVersionUID = "+Long.toString(allfields.hashCode())+"L;\n\n");
    hashSum = hashSum + allfields.hashCode();

    List<ElementDefinition> mandatory = new ArrayList<ElementDefinition>();
    generateConstructor(tn, mandatory, "    ");
    for (ElementDefinition c : children) {
      if (c.isMandatory())
        mandatory.add(c);
    }
    if (mandatory.size() > 0)
      generateConstructor(tn, mandatory, "    ");
		
		for (ElementDefinition c : children) {
			generateAccessors(analysis, ti, c, "        ", null);
		}

    generateChildrenRegister(analysis, ti,"      ");
    generatePropertyGetterId(analysis, ti,"    ");
    generatePropertySetterId(analysis, ti,"    ");
    generatePropertySetterName(analysis, ti,"    ");
    generateRemoveChild(analysis, ti, "    ");
    generatePropertyMaker(analysis, ti,"    ");
    generatePropertyTypeGetter(analysis, ti,"    ");
    generateChildAdder(analysis, ti,"    ");
    generateCopy(analysis, ti, true);
    generateSetModelContext(analysis, ti, "    ");
    generateEquals(analysis, ti, true);
    generateIsEmpty(analysis, ti, true);
    generateFhirType(e.getPath());
    if (config.getAdornments().containsKey(tn)) {
      write("// Additional Code from "+sanitizeComment(tn)+".java:\n");
      write(config.getAdornments().get(tn)+"\n");
      write("// end addition\n");
    }
    write("  }\n");
		write("\n");
	}

  
  private String fixExtendsName(String name) {
    if ("Base".equals(name)) {
      // logical models can't extend Base directly (it's abstract on e.g. the id machinery),
      // so they extend LogicalBase - in both R5 and R6
      return "LogicalBase";
    } else {
      return name;
    }
  }

  private void generateEquals(Analysis analysis, TypeInfo ti, boolean owner) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    String tn = ti.getName();
    boolean isAbstract = analysis.isAbstract(); 
    boolean isInterface = analysis.isInterface();
    
    write("      @Override\n");
    write("      public boolean equalsDeep(Base other_) {\n");
    write("        if (!super.equalsDeep(other_))\n");
    write("          return false;\n");
    write("        if (!(other_ instanceof "+tn+"))\n");
    write("          return false;\n");
    write("        "+tn+" o = ("+tn+") other_;\n");
    write("        return ");
    boolean first = true;
    int col = 18;
    for (ElementDefinition c : children) {
      if (!isInterface) {
        if (first)
          first = false;
        else {
          write(" && ");
          col = col+4;
        }
        String name = getElementName(c.getName(), true);
        if (c.unbounded()) {
          name = name + "List";
        }
        if (name.endsWith("[x]"))
          name = name.substring(0, name.length()-3);
        write("compareDeep("+name+", o."+name+", true)");
        col = col+21 + name.length()*2;
        if (col > 100) {
          col = 10;
          write("\n          ");
        }
      }
    }
    if (first)
      write("true"); 
    write(";\n");
    write("      }\n\n");  
    write("      @Override\n");
    write("      public boolean equalsShallow(Base other_) {\n");
    write("        if (!super.equalsShallow(other_))\n");
    write("          return false;\n");
    write("        if (!(other_ instanceof "+tn+"))\n");
    write("          return false;\n");
    write("        "+tn+" o = ("+tn+") other_;\n");
    write("        return ");
    first = true;
    col = 18;
    for (ElementDefinition c : children) {
      if (!isInterface) {
        if (isJavaPrimitive(c) && !"xhtml".equals(c.typeSummary())) {
          if (first)
            first = false;
          else {
            write(" && ");
            col = col+4;
          }
          String name = getElementName(c.getName(), true);
          if (name.endsWith("[x]"))
            name = name.substring(0, name.length()-3);
          if (c.unbounded()) {
            name = name+"List";
          }
          write("compareValues("+name+", o."+name+", true)");
          col = col+21 + name.length()*2;
          if (col > 100) {
            col = 10;
            write("\n          ");
          }
        }
      }
    }
    if (first)
      write("true"); 
    write(";\n");
    write("      }\n\n");  
  }
  
  /**
   * copyValues is declared with a different argument type at every level of the hierarchy
   * (Base -> DataType -> HumanName), so a call made through a Base reference binds statically to
   * Base.copyValues and never reaches the leaf. assignValues has the same signature all the way down, so
   * it dispatches virtually, and each override casts to its own type to select the right copyValues
   */
  private void generateAssignValues(String tn) throws Exception {
    if (isR6()) {
      write("      public void assignValues(Base dst, EnumSet<CopyObjectOptions> options) {\n");
      write("        copyValues(("+tn+") dst, options);\n");
    } else {
      write("      public void assignValues(Base dst) {\n");
      write("        copyValues(("+tn+") dst);\n");
    }
    write("      }\n\n");
  }

	private void generateCopy(Analysis analysis, TypeInfo ti, boolean owner) throws Exception {
	  List<ElementDefinition> children = ti.getChildren();
	  String tn = ti.getName();
	  boolean isAbstract = analysis.isAbstract();
	  boolean isInterface = analysis.isInterface();
	      
	  
	  if (isR6()) {
	    if (isAbstract) {
        write("      public abstract "+tn+" copy(EnumSet<CopyObjectOptions> options);\n\n");
        generateAssignValues(tn);
        write("      public void copyValues("+tn+" dst, EnumSet<CopyObjectOptions> options) {\n");
        write("        super.copyValues(dst, options);\n");
	    } else {
        write("      public "+tn+" copy(EnumSet<CopyObjectOptions> options) {\n");
        write("        "+tn+" dst = new "+tn+"(this.modelContext);\n");
        write("        copyValues(dst, options);\n");
        write("        return dst;\n");
        write("      }\n\n");
        generateAssignValues(tn);
        write("      public void copyValues("+tn+" dst, EnumSet<CopyObjectOptions> options) {\n");
        write("        super.copyValues(dst, options);\n");
	    }
	  } else if (isAbstract) {
      write("      public abstract "+tn+" copy();\n\n");
      generateAssignValues(tn);
      write("      public void copyValues("+tn+" dst) {\n");
      write("        super.copyValues(dst);\n");
	  } else {
      write("      public "+tn+" copy() {\n");
      write("        "+tn+" dst = new "+tn+"();\n");
      write("        copyValues(dst);\n");
      write("        return dst;\n");
      write("      }\n\n");
      generateAssignValues(tn);
      write("      public void copyValues("+tn+" dst) {\n");
      write("        super.copyValues(dst);\n");
	  }
    for (ElementDefinition c : children) {
      if (!isInterface) {
	      String name = getElementName(c.getName(), true);
	      if (c.unbounded()) {
	        String ctn = c.getUserString("java.type");
	        write("        if ("+name+"List != null) {\n");
	        if (isR6()) {
	          write("          dst."+name+"List = new BaseList<"+ctn+">(dst).copyFrom("+name+"List, options);\n");
	        } else {
	          write("          dst."+name+"List = new ArrayList<"+ctn+">();\n");
	          write("          for ("+ctn+" i : "+name+"List)\n");
	          write("            dst."+name+"List.add(i.copy());\n");
	        }
	        write("        };\n");
	      } else {
	        if (name.endsWith("[x]"))
	          name = name.substring(0, name.length()-3);
	        String copyArgs = isR6() && !c.typeSummary().equals("xhtml") ? "options" : "";
	        write("        dst."+name+" = "+name+" == null ? null : "+name+".copy("+copyArgs+");\n");
	      }
	    }
	  }
    write("      }\n\n");
    if (!owner && !isAbstract && !isR6()) {
      write("      protected "+tn+" typedCopy() {\n");
      write("        return copy();\n");
      write("      }\n\n");      
    }
  }

  private void generateSetModelContext(Analysis analysis, TypeInfo ti, String indent) throws Exception {
    if (!isR6() || analysis.isInterface()) {
      return;
    }
    List<ElementDefinition> children = ti.getChildren();
    boolean any = false;
    for (ElementDefinition e : children) {
      if (!e.typeSummary().equals("xhtml")) {
        any = true;
      }
    }
    if (!any) {
      return;
    }
    write(indent+"  @Override\n");
    write(indent+"  public void setModelContext(IModelContext modelContext) {\n");
    write(indent+"    if (this.modelContext == modelContext) {\n");
    write(indent+"      return; // fast no-op; a subtree whose root has the context is assumed consistent - see Base.setModelContext\n");
    write(indent+"    }\n");
    write(indent+"    super.setModelContext(modelContext);\n");
    for (ElementDefinition e : children) {
      if (!e.typeSummary().equals("xhtml")) {
        String name = getElementName(e.getName().replace("[x]", ""), true);
        if (e.unbounded()) {
          String ctn = e.getUserString("java.type");
          if (ctn == null && e.hasContentReference()) {
            ctn = analysis.getName();
          }
          write(indent+"    if (this."+name+"List != null) {\n");
          write(indent+"      for ("+ctn+" i : this."+name+"List) {\n");
          write(indent+"        i.setModelContext(modelContext);\n");
          write(indent+"      }\n");
          write(indent+"    }\n");
        } else {
          write(indent+"    if (this."+name+" != null) {\n");
          write(indent+"      this."+name+".setModelContext(modelContext);\n");
          write(indent+"    }\n");
        }
      }
    }
    write(indent+"  }\n\n");
  }

  private String newArgs(String tn) {
    if (isR6()) {
      return tn.startsWith("Enum") ? "modelContext, new "+tn.substring(12, tn.length()-1)+"EnumFactory(modelContext)" : "modelContext";
    } else {
      return tn.startsWith("Enum") ? "new "+tn.substring(12, tn.length()-1)+"EnumFactory()" : "";
    }
  }

  private void generateIsEmpty(Analysis analysis, TypeInfo ti, boolean owner) throws Exception {
    List<ElementDefinition> children = ti.getChildren();
    String tn = ti.getName();
    boolean isAbstract = analysis.isAbstract();
    boolean isInterface = analysis.isInterface();
    
    write("      public boolean isEmpty() {\n");
    write("        return super.isEmpty() && ca.uhn.fhir.util.ElementUtil.isEmpty(");
    int col = 70;
    boolean first = true;
    for (ElementDefinition c : children) {
      if (!isInterface) {
        if (first) {
          first = false;
        } else {
          write(", ");
        }
        col = col + 2;
        String name = getElementName(c.getName(), true);
        if (name.endsWith("[x]"))
          name = name.substring(0, name.length()-3);
        if (c.unbounded()) {
          name = name + "List";
        }
        write(name);
        col = col + name.length() + 2;
        if (col > 100) {
          col = 10;
          write("\n          ");
        }
      }
    }
    write(");\n");
    write("      }\n\n");
  }


	private ElementDefinition getElementForPath(StructureDefinition structure, String pathname) throws Exception {
	  String[] path = pathname.split("\\.");
	  if (!path[0].equals(structure.getName()))
	    throw new Exception("Element Path '"+pathname+"' is not legal in this context");
	  ElementDefinition res = null;
	  for (ElementDefinition t : structure.getSnapshot().getElementList()) {
	    if (t.getPath().equals(pathname)) {
	      res = t;
	    }
	  }
	  if (res == null) {
	    throw new Exception("unable to resolve "+pathname);
	  }

	  return res;

	}


	private void generateField(Analysis analysis, TypeInfo ti, ElementDefinition e, String indent, int order) throws Exception {
		String tn = e.getUserString("java.type");

		if (e.unbounded()) {
		  jdoc(indent, replaceTitle(analysis.getName(), e.getDefinition()));
      writeAttributeAnnotation(indent, e, order, tn, analysis.getName(), analysis.getStructure());
//			if (tn == null && e.hasContentReference())
//				writeWithHash(indent+"protected List<"+tn+"> "+getElementName(e.getName(), true)+";\n");
//			else {
			  writeWithHash(indent+"protected List<"+tn+"> "+getElementName(e.getName(), true)+"List;\n");
//			}
			write("\n");
		} else {
      jdoc(indent, replaceTitle(analysis.getName(), e.getDefinition()));
      writeAttributeAnnotation(indent, e, order, tn, analysis.getName(), analysis.getStructure());
      // R6: volatile, as the getter creates a missing element on first read, under a lock, and a thread
      // that reads the field without the lock must see the new element fully built (a list field needs no
      // volatile, as a BaseList's own fields are final - see generateLazyListGetter)
      writeWithHash(indent+"protected "+(isR6() ? "volatile " : "")+tn+" "+getElementName(e.getName(), true)+";\n");
      write("\n");
		}
	}

  public String getReferenceType(ElementDefinition e) {
    String rn = "Resource";
    if (e.getTypeList().size() == 1 && e.typeSummary().startsWith("Reference(")) {
      List<CanonicalType> params = e.getTypeList().get(0).getTargetProfileList();
      rn = params.size() == 1 ? params.get(0).getValue() : "Resource";
      if (rn.equals("Any"))
        rn = "Resource";
      else if (rn.equals("List"))
        rn = "ListResource";
    }
    return rn;
  }

  private void writeAttributeAnnotation(String indent, ElementDefinition e, int order, String tn, String rn, StructureDefinition structure) throws Exception {
    String elementName = getElementName(e.getName(), true);
    if (elementName.endsWith("_")) {
      // The annotation doesn't need trailing _
      elementName = elementName.substring(0, elementName.length() - 1);
    }
    
    StringBuilder childB = new StringBuilder();
    childB.append(indent);
    childB.append("@Child(name = \"");
    childB.append(elementName);
    childB.append("\", type = {");
    childB.append(getTypeClassList(e, tn, structure));
    childB.append("}, order=");
    childB.append(Integer.toString(order));
    childB.append(", min=");
    childB.append(Integer.toString(e.getMin()));
    childB.append(", max=");
    childB.append((e.getMax().equals("*") ?  "Child.MAX_UNLIMITED" : e.getMax().toString()));
    childB.append(", modifier=");
    childB.append(e.getIsModifier());
    childB.append(", summary=");
    childB.append(e.getIsSummary());
    childB.append(")\n");
    write(childB.toString());
    
    write(indent+"@Description(shortDefinition=\""+escapeJavaString(replaceTitle(rn, e.getShort()))+"\")\n");
    
    if (e.getBinding() != null) {
      if (e.getBinding().getValueSet() != null && !Utilities.noString(e.getBinding().getValueSet())) {
        write(indent+"@ca.uhn.fhir.model.api.annotation.Binding(valueSet=\""+escapeJavaString(noVer(e.getBinding().getValueSet()))+"\")\n");
      }
    }    
  }


  private String noVer(String url) {
    return url.contains("|") ? url.substring(0, url.indexOf("|")) : url;
  }

  private String replaceTitle(String rn, String cnt) {
    if (cnt == null) {
      return "";
    }
    String[] title = Utilities.splitByCamelCase(rn);
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(" ");
    for (String s : title) {
      b.append(s);
    }
    return cnt.replace("{{title}}", b.toString());
  }

  private String getTypeClassList(ElementDefinition e, String tn, StructureDefinition structure) throws Exception {
    if (e.hasContentReference()) {
      ElementDefinition er = getElementForPath(structure, e.getContentReference().substring(e.getContentReference().indexOf("#")+1));
      String s = er.getUserString("java.type");
      return s+".class";
    }
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (TypeRefComponent tr : e.getTypeList()) {
      if (!Utilities.existsInList(tr.getCode(), "Element", "BackboneElement")) {
        if (tr.isResourceReference()) {
          for (CanonicalType p : tr.getTargetProfileList()) {
            String s = p.getValue().substring(40);
            if (s.contains("|")) { // remove any version specifier from the canonical
              s = s.substring(0, s.indexOf("|"));
            }
            if (s.equalsIgnoreCase("Resource")) {
              b.append("Reference.class");
            } else {
              if (s.equals("List")) {
                b.append(s+"Resource.class");
                //            else if (definitions.hasLogicalModel(p)) {
                //              for (String s : definitions.getLogicalModel(p).getImplementations())
                //                b.append(s+".class");
              } else
                b.append(s+".class");
            }
          }
        } else if (definitions.hasPrimitiveType(tr.getWorkingCode())) {
          b.append(upFirst(tr.getWorkingCode())+"Type.class");
//        } else if (tr.getName().startsWith("@")){
//          b.append(tn+".class");
        } else if (!tr.getName().equalsIgnoreCase("*") && !tr.getName().equalsIgnoreCase("xhtml")) {
          b.append(getTypename(tr)+".class");
        }
      }
    }
    return b.toString();
  }

  private void writeWithHash(String string) throws IOException {
    allfields = allfields + string;
    write(string);
  }

  private String getSimpleType(String n) {
    if (n.equals("StringType"))
      return "String";
    if (n.equals("CodeType"))
      return "String";
    if (n.equals("MarkdownType"))
      return "String";
    if (n.equals("Base64BinaryType"))
      return "byte[]";
    if (n.equals("UriType"))
      return "String";
    if (n.equals("UrlType"))
      return "String";
    if (n.equals("CanonicalType"))
      return "String";
    if (n.equals("OidType"))
      return "String";
    if (n.equals("IntegerType"))
      return "int";
    if (n.equals("Integer64Type"))
      return "long";
    if (n.equals("UnsignedIntType"))
      return "int";
    if (n.equals("PositiveIntType"))
      return "int";
    if (n.equals("BooleanType"))
      return "boolean";
    if (n.equals("DecimalType"))
      return "BigDecimal";
    if (n.equals("DateTimeType"))
      return "Date";
    if (n.equals("DateType"))
      return "Date";
    if (n.equals("IdType"))
      return "String";
    if (n.equals("InstantType"))
      return "Date";
    if (n.equals("TimeType"))
      return "String";
    if (n.equals("UuidType"))
      return "String";
    
    String tns = null;
    if (n.indexOf("<") > 0) {
      tns = n.substring(n.indexOf("<")+1);
      tns = tns.substring(0, tns.length()-1);
    }

    if (tns != null /*&& enumNames.contains(tns)*/)
      return tns;
    
    return "??";
  }
	@SuppressFBWarnings(
	    value = "RCN_REDUNDANT_NULLCHECK_WOULD_HAVE_BEEN_A_NPE",
	    justification = "Experimental content-reference handling; the tn == null branch is intentionally kept")
	private void generateAccessors(Analysis analysis, TypeInfo ti, ElementDefinition e, String indent, ElementDefinition inh) throws Exception {
		String tn = e.getUserString("java.type");
		StructureDefinition sd = findType(e, tn);
		boolean abstractTarget = false;
		if (sd != null) {
		  abstractTarget = sd.getAbstract() && !sd.getUrl().equals("http://hl7.org/fhir/StructureDefinition/Element") && !sd.getUrl().equals("http://hl7.org/fhir/StructureDefinition/BackboneElement");
		} else {
      abstractTarget = Utilities.existsInList(e.typeSummary(),"Base");
		}
		String className = ti.getName();

		if (Utilities.noString(tn)) {
		  throw new Error("??");
		}
		boolean isReferenceRefField = (analysis.getName().equals("Reference") && e.getName().equals("reference"));


		String simpleType = getSimpleType(tn);
		if (e.unbounded() || (inh != null && inh.unbounded())) {
		  if (!e.unbounded()) {
		    jdoc(indent, "only one on this implementation");
		    write(indent+"@Override\n");
		    write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max() { \n");
		    write(indent+"  return 1;\n");
		    write(indent+"}\n");
		  }
		  /*
		   * getXXX()for repeatable type
		   */
		  jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
		  String listGenericType;
		  // tn cannot be null here (Utilities.noString(tn) throws above). The branch is experimental
		  // and kept intentionally. SpotBugs RCN_REDUNDANT_NULLCHECK_WOULD_HAVE_BEEN_A_NPE is suppressed on this method.
		  if (tn == null && e.hasContentReference()) {
		    listGenericType = analysis.getName();
		  } else {
		    listGenericType = tn;
		  }
		  write(indent+"public List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"List() { \n");
		  if (!e.unbounded()) {
        write(indent+"  List<"+listGenericType+"> list = new ArrayList<"+listGenericType+">();\n");
        write(indent+"  if (this."+getElementName(e.getName(), true)+" != null) {\n");
        write(indent+"    list.add("+getElementName(e.getName(), true)+");\n");
        write(indent+"  }\n");
        write(indent+"  return list;\n");
		  } else {
		    if (isR6()) {
		      generateLazyListGetter(indent, getElementName(e.getName(), true)+"List", listGenericType);
		    } else {
		      write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		      write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+listGenericType+">();\n");
		      write(indent+"  return this."+getElementName(e.getName(), true)+"List;\n");
		    }
		  }
		  write(indent+"}\n\n");

		  /*
		   * setXXX(List<foo>) for repeating type
		   */
		  jdoc(indent, "@return Returns a reference to <code>this</code> for easy method chaining");
		  write(indent+"public " + className + " set"+getTitle(getElementName(e.getName(), false))+"List(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + ") { \n");
		  if (isR6()) {
		    write(indent+"  checkNotFrozen();\n");
		  }
		  if (!e.unbounded()) {
        write(indent+"  if (the" + getTitle(getElementName(e.getName(), false)) + ".size() == 0) {\n");
        write(indent+"    this."+getElementName(e.getName(), true)+" = null;\n");
        write(indent+"  } else if (the" + getTitle(getElementName(e.getName(), false)) + ".size() == 1) {\n");
        write(indent+"    this."+getElementName(e.getName(), true)+" = the" + getTitle(getElementName(e.getName(), false)) + ".get(0);\n");
        if (isR6()) {
          write(indent+"    if (this."+getElementName(e.getName(), true)+" != null) {\n");
          write(indent+"      this."+getElementName(e.getName(), true)+".setModelContext(this.modelContext);\n");
          write(indent+"    }\n");
        }
        write(indent+"  } else {\n");
        write(indent+"    throw new Error(\"Cannot have more than one "+escapeJavaString(e.getPath())+"\");\n");
        write(indent+"  }\n");
		  } else {
		    if (isR6()) {
		      // copy into an owned list (stamping every element) rather than aliasing the caller's list
		      write(indent+"  this."+getElementName(e.getName(), true)+"List = new BaseList<"+listGenericType+">(this, the" + getTitle(getElementName(e.getName(), false)) + ");\n");
		    } else {
		      write(indent+"  this."+getElementName(e.getName(), true)+"List = the" + getTitle(getElementName(e.getName(), false)) + ";\n");
		    }
		  }
      write(indent+"  return this;\n");
		  write(indent+"}\n\n");

		  if (inh != null && !isR6()) {
		    // in R5, the class we inherit from declares abstract accessors for this element using the classical 
		    // naming style (no "List" suffix) - implement them, delegating to the List-style accessors
		    // (in R6 the base classes declare the List-style accessors directly, so no delegation is needed)
		    jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
		    write(indent+"@Override\n");
		    write(indent+"public List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"() { \n");
		    write(indent+"  return get"+getTitle(getElementName(e.getName(), false))+"List();\n");
		    write(indent+"}\n\n");
		    jdoc(indent, "@return Returns a reference to <code>this</code> for easy method chaining");
		    write(indent+"@Override\n");
		    write(indent+"public " + className + " set"+getTitle(getElementName(e.getName(), false))+"(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + ") { \n");
		    write(indent+"  return set"+getTitle(getElementName(e.getName(), false))+"List(the" + getTitle(getElementName(e.getName(), false)) + ");\n");
		    write(indent+"}\n\n");
		  }

		  /*
		   * hasXXX() for repeatable type
		   */
		  write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() { \n");
		  if (!e.unbounded()) {
        write(indent+"  return this."+getElementName(e.getName(), true)+" != null && !this."+getElementName(e.getName(), true)+".isEmpty();\n");	    
		  } else {
  		  write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
  		  write(indent+"    return false;\n");
  		  write(indent+"  for ("+tn+" item : this."+getElementName(e.getName(), true)+"List)\n");
  		  write(indent+"    if (!item.isEmpty())\n");
  		  write(indent+"      return true;\n");
  		  write(indent+"  return false;\n");
		  }
		  write(indent+"}\n");

		  write("\n");
		  if (e.getTypeList().size() == 1 && (definitions.hasPrimitiveType(e.typeSummary()) || e.typeSummary().equals("xml:lang") || e.typeSummary().startsWith("canonical("))) {
		    /*
		     * addXXXElement() for repeatable primitive
		     */
		    jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
		    write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"Element() {//2 \n");
		    if (isR6()) {
		      write(indent+"  checkNotFrozen();\n");
		    }
		    if (!e.unbounded()) {
          write(indent+"  if (this."+getElementName(e.getName(), true)+" == null) {\n");
          write(indent+"    this."+getElementName(e.getName(), true)+" = new "+tn+"();\n");
          write(indent+"  } else {\n");
          write(indent+"    throw new Error(\"Cannot have more than one "+escapeJavaString(e.getPath())+"\");\n");
          write(indent+"  }\n");
          write(indent+"  return this."+getElementName(e.getName(), true)+";\n");
		    } else {
  		    write(indent+"  "+tn+" t = new "+tn+"("+newArgs(tn)+");\n");
  		    if (isR6()) {
  		      write(indent+"  get"+getTitle(getElementName(e.getName(), false))+"List().add(t);\n");
  		    } else {
  		      write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
  		      write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+tn+">();\n");
  		      write(indent+"  this."+getElementName(e.getName(), true)+"List.add(t);\n");
  		    }
  		    write(indent+"  return t;\n");
		    }
		    write(indent+"}\n");
		    write("\n");

		    /*
		     * addXXX(foo) for repeatable primitive
		     */
		    jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
		    write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { //1\n");
		    if (isR6()) {
		      write(indent+"  checkNotFrozen();\n");
		    }
		    write(indent+"  "+tn+" t = new "+tn+"("+newArgs(tn)+");\n");
		    write(indent+"  t.setValue(value);\n");
		    if (isR6()) {
		      write(indent+"  get"+getTitle(getElementName(e.getName(), false))+"List().add(t);\n");
		    } else {
		      write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		      write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+tn+">();\n");
		      write(indent+"  this."+getElementName(e.getName(), true)+"List.add(t);\n");
		    }
		    write(indent+"  return this;\n");
		    write(indent+"}\n");
		    write("\n");

		    /*
		     * hasXXX(foo) for repeatable primitive
		     */
		    jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
		    write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { \n");
		    write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		    write(indent+"    return false;\n");
		    write(indent+"  for ("+tn+" v : this."+getElementName(e.getName(), true)+"List)\n");
		    if (isJavaPrimitive(e) && !tn.startsWith("Enum")) // GG: not sure why this is different? 
		      write(indent+"    if (v.getValue().equals(value)) // "+e.typeSummary()+"\n");
		    else
		      write(indent+"    if (v.getValue().equals(value)) // "+e.typeSummary()+"\n");
		    write(indent+"      return true;\n");
		    write(indent+"  return false;\n");
		    write(indent+"}\n");
		    write("\n");
		  } else {
		    if (!definitions.hasResource(tn)) {
		      if (abstractTarget) {
		        log.info(e.getPath()+" is abstract");
		      } else {
		        /*
		         * addXXX() for repeatable composite
		         */
		        write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"() { //3a\n");
		        if (isR6()) {
		          write(indent+"  checkNotFrozen();\n");
		        }
		        if (!e.unbounded()) {
		          write(indent+"  if (this."+getElementName(e.getName(), true)+" == null) {\n");
		          write(indent+"    this."+getElementName(e.getName(), true)+" = new "+tn+"();\n");
		          write(indent+"  } else {\n");
		          write(indent+"    throw new Error(\"Cannot have more than one "+escapeJavaString(e.getPath())+"\");\n");
		          write(indent+"  }\n");
		          write(indent+"  return this."+getElementName(e.getName(), true)+";\n");		        
		        } else {
		          write(indent+"  "+tn+" t = new "+tn+"();\n");
		          if (isR6()) {
		            write(indent+"  get"+getTitle(getElementName(e.getName(), false))+"List().add(t);\n");
		          } else {
		            write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		            write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+tn+">();\n");
		            write(indent+"  this."+getElementName(e.getName(), true)+"List.add(t);\n");
		          }
		          write(indent+"  return t;\n");
		        }
		        write(indent+"}\n");
		        write("\n");
		      }
		      /*
		       * addXXX(foo) for repeatable composite
		       */
		      write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) { //3b\n");
		      if (isR6()) {
		        write(indent+"  checkNotFrozen();\n");
		      }
		      if (!e.unbounded()) {
            write(indent+"  if (this."+getElementName(e.getName(), true)+" == null) {\n");
            write(indent+"    this."+getElementName(e.getName(), true)+" = t;\n");
            write(indent+"  } else {\n");
            write(indent+"    throw new Error(\"Cannot have more than one "+escapeJavaString(e.getPath())+"\");\n");
            write(indent+"  }\n");
		      } else {
		        write(indent+"  if (t == null)\n");
		        write(indent+"    return this;\n");
		        if (isR6()) {
		          write(indent+"  get"+getTitle(getElementName(e.getName(), false))+"List().add(t);\n");
		        } else {
		          write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		          write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+tn+">();\n");
		          write(indent+"  this."+getElementName(e.getName(), true)+"List.add(t);\n");
		        }
		      }
          write(indent+"  return this;\n");
		      write(indent+"}\n");
		      write("\n");
		    } else {
		      /*
		       * addXXX(foo) for repeatable composite
		       */
		      write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) { //3c\n");
		      if (isR6()) {
		        write(indent+"  checkNotFrozen();\n");
		      }
		      write(indent+"  if (t == null)\n");
		      write(indent+"    return this;\n");
		      if (isR6()) {
		        write(indent+"  get"+getTitle(getElementName(e.getName(), false))+"List().add(t);\n");
		      } else {
		        write(indent+"  if (this."+getElementName(e.getName(), true)+"List == null)\n");
		        write(indent+"    this."+getElementName(e.getName(), true)+"List = new ArrayList<"+tn+">();\n");
		        write(indent+"  this."+getElementName(e.getName(), true)+"List.add(t);\n");
		      }
		      write(indent+"  return this;\n");
		      write(indent+"}\n");
		      write("\n");          
		    }

		    /*
		     * getXXXFirstRep() for repeatable element
		     */
		    if (!"DomainResource".equals(className) && !abstractTarget) {
		      jdoc(indent, "@return The first repetition of repeating field {@link #"+getElementName(e.getName(), true)+"}, creating it if it does not already exist {3}");
		      write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"FirstRep() { \n");
		      if (e.unbounded()) {
		        write(indent+"  if (get"+getTitle(getElementName(e.getName(), false))+"List().isEmpty()) {\n");
		      } else {
            write(indent+"  if ("+getElementName(e.getName(), false)+" == null) {\n");
		      }
		      if (isR6()) {
		        // a frozen object isn't changed: the caller gets a detached empty element, itself frozen, so
		        // reading it gives nothing and writing to it fails (as writing to the frozen object would)
		        write(indent+"    if (isFrozen()) {\n");
		        write(indent+"      "+tn+" d = "+(definitions.hasPrimitiveType(e.typeSummary()) ? "new "+tn+"("+newArgs(tn)+")" : "new "+tn+"()")+";\n");
		        write(indent+"      d.freeze();\n");
		        write(indent+"      return d;\n");
		        write(indent+"    }\n");
		      }
		      if ((definitions.hasPrimitiveType(e.typeSummary()))) {
		        write(indent+"    add" + getTitle(getElementName(e.getName(), false)) + "Element();\n");
		      } else {
		        write(indent+"    add" + getTitle(getElementName(e.getName(), false)) + "();\n");
		      }
		      write(indent+"  }\n");
          if (e.unbounded()) {
  		      write(indent+"  return get"+getTitle(getElementName(e.getName(), false))+"List().get(0);\n");
          } else {
            write(indent+"  return "+getElementName(e.getName(), false)+";\n");            
          }
		      write(indent+"}\n\n");
		    }

		  }
		} else {
      if (!"xhtml".equals(e.typeSummary()) && isJavaPrimitive(e) || (e.getTypeList().size() == 1 && e.typeSummary().startsWith("canonical("))) {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        if (isReferenceRefField) {
          /*
           * Reference#getReferenceElement is defined differently in BaseReference.java?
           */
          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element_() { \n");
          if (isR6()) {
            generateLazyElementGetter(indent, className, getElementName(e.getName(), true), tn, "new "+tn+"("+newArgs(tn)+")", true);
          } else {
            write(indent+"  if (this."+getElementName(e.getName(), true)+" == null)\n");
            write(indent+"    if (Configuration.errorOnAutoCreate())\n");
            write(indent+"      throw new Error(\"Attempt to auto-create "+escapeJavaString(className)+"."+escapeJavaString(getElementName(e.getName(), true))+"\");\n");
            write(indent+"    else if (Configuration.doAutoCreate())\n");
            write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"("+newArgs(tn)+"); // bb\n");
            write(indent+"  return this."+getElementName(e.getName(), true)+";\n");
          }
          write(indent+"}\n");
        } else { 
          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element() { \n");
          if (isR6()) {
            generateLazyElementGetter(indent, className, getElementName(e.getName(), true), tn, "new "+tn+"("+newArgs(tn)+")", true);
          } else {
            write(indent+"  if (this."+getElementName(e.getName(), true)+" == null)\n");
            write(indent+"    if (Configuration.errorOnAutoCreate())\n");
            write(indent+"      throw new Error(\"Attempt to auto-create "+escapeJavaString(className)+"."+escapeJavaString(getElementName(e.getName(), true))+"\");\n");
            write(indent+"    else if (Configuration.doAutoCreate())\n");
            write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"("+newArgs(tn)+"); // bb\n");
            write(indent+"  return this."+getElementName(e.getName(), true)+";\n");
          }
          write(indent+"}\n");
        }
        write("\n");

        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"Element() { \n");
        write(indent+"  return this."+getElementName(e.getName(), true)+" != null && !this."+getElementName(e.getName(), true)+".isEmpty();\n");
        write(indent+"}\n");
        write("\n");
        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  return this."+getElementName(e.getName(), true)+" != null && !this."+getElementName(e.getName(), true)+".isEmpty();\n");
        write(indent+"}\n");
        write("\n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"Element("+tn+" value) { \n");
        if (isR6()) {
          write(indent+"  checkNotFrozen();\n");
        }
        if (isR6() && !"XhtmlNode".equals(tn)) {
          // an XhtmlNode is not a Base, so it doesn't carry a model context
          write(indent+"  if (value != null) {\n");
          write(indent+"    value.setModelContext(this.modelContext);\n");
          write(indent+"  }\n");
        }
        write(indent+"  this."+getElementName(e.getName(), true)+" = value;\n");
        write(indent+"  return this;\n");
        write(indent+"}\n");
        write("\n");
        jdoc(indent, "@return "+replaceTitle(analysis.getName(), e.getDefinition()));
        write(indent+"public "+simpleType+" get"+getTitle(getElementName(e.getName(), false))+"() { \n");
        if (e.typeSummary().equals("boolean"))
          write(indent+"  return this."+getElementName(e.getName(), true)+" == null || this."+getElementName(e.getName(), true)+".isEmpty() ? false : this."+getElementName(e.getName(), true)+".getValue();\n");
        else if (e.typeSummary().equals("integer") || e.typeSummary().equals("unsignedInt") || e.typeSummary().equals("positiveInt"))
          write(indent+"  return this."+getElementName(e.getName(), true)+" == null || this."+getElementName(e.getName(), true)+".isEmpty() ? 0 : this."+getElementName(e.getName(), true)+".getValue();\n");
        else if (e.typeSummary().equals("integer64"))
          write(indent+"  return this."+getElementName(e.getName(), true)+" == null || this."+getElementName(e.getName(), true)+".isEmpty() ? 0 : this."+getElementName(e.getName(), true)+".getValue();\n");
        else
          write(indent+"  return this."+getElementName(e.getName(), true)+" == null ? null : this."+getElementName(e.getName(), true)+".getValue();\n");
        write(indent+"}\n");
        write("\n");
	      generateSetter(e, indent, className, tn, simpleType, analysis.getName());

	      // BigDecimal sugar methods 
	      if (simpleType.equals("BigDecimal")) {
          generateSetter(e, indent, className, tn, "long", analysis.getName());
	        generateSetter(e, indent, className, tn, "double", analysis.getName());
	      }
//	      // code sugar methods
//	      if (e.typeSummary().equals("code")) {
//          jdoc(indent, "@return a string code value for "+replaceTitle(rn, e.getDefinition()));
//          write(indent+"public "+simpleType+" get"+getTitle(getElementName(e.getName(), false))+"AsCode() { \n");
//          write(indent+"  return this."+getElementName(e.getName(), true)+" == null ? null : this."+getElementName(e.getName(), true)+".getValue();\n");
//          write(indent+"}\n");
//          write("\n");
//          
//          jdoc(indent, "@param value String value for "+replaceTitle(rn, e.getDefinition()));
//          write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"AsCode(String value) throws FHIRException { \n");
//          write(indent+"  if (!Utilities.noString(value)) \n");
//          write(indent+"    this."+getElementName(e.getName(), true)+" = null;\n");
//          write(indent+"  else {\n");
//          write(indent+"    if (this."+getElementName(e.getName(), true)+" == null)\n");
//          write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"("+newArgs(tn)+");\n");
//          write(indent+"    this."+getElementName(e.getName(), true)+".setValue("+(tn.startsWith("Enum") ? tn.substring(12, tn.length()-1)+".fromCode(value)" : "value")+");\n");
//          write(indent+"  }\n");
//          write(indent+"  return this;\n");
//          write(indent+"}\n");
//          write("\n");
//          
//        }
	      
      } else {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"() { \n");
        if (!tn.equals("Resource") && !tn.equals("DataType") && !tn.endsWith(".DataType") && !isAbstract(e.getTypeFirstRep().getCode())) {
          if (isR6()) {
            if ("XhtmlNode".equals(tn)) {
              // an XhtmlNode is not a Base, so it can't be frozen: a frozen object hands out a detached one
              generateLazyElementGetter(indent, className, getElementName(e.getName(), true), tn, "new XhtmlNode(NodeType.Element, \"div\")", false);
            } else {
              generateLazyElementGetter(indent, className, getElementName(e.getName(), true), tn, "new "+tn+"(this.modelContext)", true);
            }
          } else {
            write(indent+"  if (this."+getElementName(e.getName(), true)+" == null)\n");
            write(indent+"    if (Configuration.errorOnAutoCreate())\n");
            write(indent+"      throw new Error(\"Attempt to auto-create "+escapeJavaString(className)+"."+escapeJavaString(getElementName(e.getName(), true))+"\");\n");
            write(indent+"    else if (Configuration.doAutoCreate())\n");
            if ("XhtmlNode".equals(tn))
              write(indent+"      this."+getElementName(e.getName(), true)+" = new XhtmlNode(NodeType.Element, \"div\"); // cc.1\n");
            else
              write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"(); // cc\n");
            write(indent+"  return this."+getElementName(e.getName(), true)+";\n");
          }
        } else {
          write(indent+"  return this."+getElementName(e.getName(), true)+";\n");
        }
        write(indent+"}\n");
        write("\n");
        if (e.getTypeList().size() > 1 && (tn.equals("DataType") || !tn.endsWith(".DataType"))) {
          for (TypeRefComponent t : e.getTypeList()) {
            jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
            String ttn = getTypename(t);
            write(indent+"public "+ttn+" get"+getTitle(getElementName(e.getName(), false))+ttn+"() throws FHIRException { \n");
            if (isR6()) {
              write(indent+"  "+tn+" v = this."+getElementName(e.getName(), true)+";\n");
              write(indent+"  if (v == null) {\n");
              write(indent+"    if (isFrozen()) {\n");
              write(indent+"      "+ttn+" d = new "+ttn+"();\n");
              write(indent+"      d.freeze();\n");
              write(indent+"      return d;\n");
              write(indent+"    }\n");
              write(indent+"    synchronized (this) {\n");
              write(indent+"      v = this."+getElementName(e.getName(), true)+";\n");
              write(indent+"      if (v == null) {\n");
              write(indent+"        v = new "+ttn+"();\n");
              write(indent+"        this."+getElementName(e.getName(), true)+" = v;\n");
              write(indent+"      }\n");
              write(indent+"    }\n");
              write(indent+"  }\n");
              write(indent+"  if (!(v instanceof "+ttn+"))\n");
              write(indent+"    throw new FHIRException(\"Type mismatch: the type "+escapeJavaString(ttn)+" was expected, but \"+v.getClass().getName()+\" was encountered\");\n");
              write(indent+"  return ("+ttn+") v;\n");
            } else {
              write(indent+"  if (this."+getElementName(e.getName(), true)+" == null)\n");
              write(indent+"    this."+getElementName(e.getName(), true)+" = new "+ttn+"();\n");
              write(indent+"  if (!(this."+getElementName(e.getName(), true)+" instanceof "+ttn+"))\n");
              write(indent+"    throw new FHIRException(\"Type mismatch: the type "+escapeJavaString(ttn)+" was expected, but \"+this."+getElementName(e.getName(), true)+".getClass().getName()+\" was encountered\");\n");
              write(indent+"  return ("+ttn+") this."+getElementName(e.getName(), true)+";\n");
            }
            write(indent+"}\n");
            write("\n");
            write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+ttn+"() { \n");
            write(indent+"  return this."+getElementName(e.getName(), true)+" != null && this."+getElementName(e.getName(), true)+" instanceof "+ttn+";\n");
            write(indent+"}\n");
            write("\n");
          }
        }
        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  return this."+getElementName(e.getName(), true)+" != null && !this."+getElementName(e.getName(), true)+".isEmpty();\n");
        write(indent+"}\n");
        write("\n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+tn+" value) { \n");
        if (isR6()) {
          write(indent+"  checkNotFrozen();\n");
        }
        if (e.getTypeList().size() > 1 && (tn.equals("DataType") || !tn.endsWith(".DataType"))) {
          write(indent+"  if (value != null && !(");
          boolean first = true;
          for (TypeRefComponent t : e.getTypeList()) {
            if (first) first = false; else write(" || ");
            write("value instanceof ");
            write(getTypename(t));            
          }
          write("))\n");
          write(indent+"    throw new FHIRException(\"Not the right type for "+escapeJavaString(e.getPath())+": \"+value.fhirType());\n");         
        }
        if (isR6() && !"XhtmlNode".equals(tn)) {
          // an XhtmlNode is not a Base, so it doesn't carry a model context
          write(indent+"  if (value != null) {\n");
          write(indent+"    value.setModelContext(this.modelContext);\n");
          write(indent+"  }\n");
        }
        write(indent+"  this."+getElementName(e.getName(), true)+" = value;\n");
        write(indent+"  return this;\n");
        write(indent+"}\n");
        write("\n");
			}
		}

	}

  private StructureDefinition findType(ElementDefinition e, String tn) {
    StructureDefinition sd = e.hasType() ? definitions.getStructures().get(pfxType(e.getTypeFirstRep().getCode())) : null;
		if (sd == null) {
		  for (StructureDefinition t : definitions.getStructures().getList()) {
		    if (tn.equals(t.getName().replace("-", "_"))) {
		      sd = t;
		      break;
		    }
		  }
		}
    return sd;
  }

  private String pfxType(String code) {
    return "http://hl7.org/fhir/StructureDefinition/"+code;
  }

  private void generateAbstractAccessors(Analysis analysis, TypeInfo ti, ElementDefinition e, String indent) throws Exception {
    String tn = e.getUserString("java.type");

    if (Utilities.noString(tn)) {
      throw new Error("??");
    }
    boolean isReferenceRefField = (ti.getDefn().getName().equals("Reference") && e.getName().equals("reference"));

    jdoc(indent, "How many allowed for this property by the implementation");
    write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max() { \n");
    write(indent+"  return "+(e.getMax().equals("*") ? "Integer.MAX_VALUE" : "1")+";\n");
    write(indent+"}\n");
    
    String simpleType = getSimpleType(tn);
    if (e.unbounded()) {
      /*
       * getXXX()for repeatable type
       */
      jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
      String listGenericType;
//      if (tn == null && e.hasContentReference()) {
//        listGenericType = root.getName();
//      } else {
        listGenericType = tn;
//      }
      write(indent+"public abstract List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"List(); \n");
      /*
       * setXXX(List<foo>) for repeating type
       */
      jdoc(indent, "@return Returns a reference to <code>this</code> for easy method chaining");
      write(indent+"public abstract " + ti.getName() + " set"+getTitle(getElementName(e.getName(), false))+"List(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + "); \n");

      /*
       * hasXXX() for repeatable type
       */
      write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+"(); \n");
      write("\n");
      if (e.getTypeList().size() == 1 && (definitions.hasPrimitiveType(e.typeSummary()) || e.typeSummary().equals("xml:lang") || e.typeSummary().startsWith("canonical("))) {
        /*
         * addXXXElement() for repeatable primitive
         */
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public abstract "+tn+" add"+getTitle(getElementName(e.getName(), false))+"Element();//2 \n");

        /*
         * addXXX(foo) for repeatable primitive
         */
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public abstract "+ti.getName()+" add"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value); //1\n");

        /*
         * hasXXX(foo) for repeatable primitive
         */
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value); \n");
      } else {
        if (!definitions.hasResource(tn)) {
          /*
           * addXXX() for repeatable composite
           */
          write(indent+"public abstract "+tn+" add"+getTitle(getElementName(e.getName(), false))+"(); //3d\n");

          /*
           * addXXX(foo) for repeatable composite
           */
          write(indent+"public abstract "+ti.getName()+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t); //3e\n");
        } else {
          /*
           * addXXX(foo) for repeatable composite
           */
          write(indent+"public abstract "+ti.getName()+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t); //3f\n");
        }

        /*
         * getXXXFirstRep() for repeatable element
         */
        if (!"DomainResource".equals(ti.getName())) {
          jdoc(indent, "@return The first repetition of repeating field {@link #"+getElementName(e.getName(), true)+"}, creating it if it does not already exist {1}");
          write(indent+"public abstract "+tn+" get"+getTitle(getElementName(e.getName(), false))+"FirstRep(); \n");
        }
      }
    } else {
      if (!"xhtml".equals(e.typeSummary()) && isJavaPrimitive(e) || (e.getTypeList().size() == 1 && e.typeSummary().startsWith("canonical("))) {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        if (isReferenceRefField) {
          /*
           * Reference#getReferenceElement is defined differently in BaseReference.java?
           */
          write(indent+"public abstract "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element_(); \n");
        } else { 
          write(indent+"public abstract "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element(); \n");
        }
        write("\n");

        write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+"Element(); \n");
        write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+"(); \n");
        write("\n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        write(indent+"public abstract "+ti.getName()+" set"+getTitle(getElementName(e.getName(), false))+"Element("+tn+" value); \n");
        jdoc(indent, "@return "+replaceTitle(analysis.getName(), e.getDefinition()));
        write(indent+"public abstract "+simpleType+" get"+getTitle(getElementName(e.getName(), false))+"(); \n");
        generateAbstractSetter(e, indent, ti.getName(), tn, simpleType, analysis.getName());

        // BigDecimal sugar methods 
        if (simpleType.equals("BigDecimal")) {
          generateAbstractSetter(e, indent, ti.getName(), tn, "long", analysis.getName());
          generateAbstractSetter(e, indent, ti.getName(), tn, "double", analysis.getName());
        }        
      } else {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public abstract "+tn+" get"+getTitle(getElementName(e.getName(), false))+"(); \n");
        if (e.getTypeList().size() > 1 && (tn.equals("DataType") || !tn.endsWith(".DataType"))) {
          for (TypeRefComponent t : e.getTypeList()) {
            jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
            String ttn = getTypename(t);
            write(indent+"public abstract "+ttn+" get"+getTitle(getElementName(e.getName(), false))+ttn+"() throws FHIRException; \n");
            write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+ttn+"(); \n");
          }
        }
        write(indent+"public abstract boolean has"+getTitle(getElementName(e.getName(), false))+"(); \n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public abstract "+ti.getName()+" set"+getTitle(getElementName(e.getName(), false))+"("+tn+" value); \n");
        write("\n");
      }
    }

  }

  /**
   * R6: the body of a repeating element's list getter. The list is created on first read, so a getter is a
   * write, and several threads may read the same (shared, e.g. cached) object at once. So:
   * - creation happens under the object's lock, and the field is read again under it, so only one list
   *   is ever stored and every caller gets that one (two lists, one replacing the other, would lose
   *   whatever was added to the first);
   * - the getter returns its local, not the field read again;
   * - the field needn't be volatile: a BaseList's fields are final, so a thread that sees the reference
   *   without the lock sees a fully built list;
   * - a frozen object is not changed: an empty, unmodifiable list is returned instead.
   * This makes reading thread safe. Writing to a shared object still isn't (see Base.freeze()).
   * Same as the core generator's (org.hl7.fhir.core.generator JavaResourceGenerator)
   */
  private void generateLazyListGetter(String indent, String field, String type) throws IOException {
    write(indent+"  List<"+type+"> l = this."+field+";\n");
    write(indent+"  if (l == null) {\n");
    write(indent+"    if (isFrozen()) {\n");
    write(indent+"      return java.util.Collections.emptyList();\n");
    write(indent+"    }\n");
    write(indent+"    synchronized (this) {\n");
    write(indent+"      l = this."+field+";\n");
    write(indent+"      if (l == null) {\n");
    write(indent+"        l = new BaseList<"+type+">(this);\n");
    write(indent+"        this."+field+" = l;\n");
    write(indent+"      }\n");
    write(indent+"    }\n");
    write(indent+"  }\n");
    write(indent+"  return l;\n");
  }

  /**
   * R6: the body of a getter that creates a missing single element (when Configuration.doAutoCreate()): as
   * for lists (see generateLazyListGetter), it's created under the object's lock and only one is stored, but
   * the field is volatile (see generateField), as the element's own fields aren't final. A frozen object isn't
   * changed: the caller gets a detached empty element, frozen too when it can be (an XhtmlNode can't)
   */
  private void generateLazyElementGetter(String indent, String className, String field, String type, String newExpr, boolean freezable) throws IOException {
    write(indent+"  "+type+" v = this."+field+";\n");
    write(indent+"  if (v == null) {\n");
    write(indent+"    if (Configuration.errorOnAutoCreate()) {\n");
    write(indent+"      throw new Error(\"Attempt to auto-create "+escapeJavaString(className)+"."+escapeJavaString(field)+"\");\n");
    write(indent+"    }\n");
    write(indent+"    if (Configuration.doAutoCreate()) {\n");
    write(indent+"      if (isFrozen()) {\n");
    write(indent+"        "+type+" d = "+newExpr+";\n");
    if (freezable) {
      write(indent+"        d.freeze();\n");
    }
    write(indent+"        return d;\n");
    write(indent+"      }\n");
    write(indent+"      synchronized (this) {\n");
    write(indent+"        v = this."+field+";\n");
    write(indent+"        if (v == null) {\n");
    write(indent+"          v = "+newExpr+";\n");
    write(indent+"          this."+field+" = v;\n");
    write(indent+"        }\n");
    write(indent+"      }\n");
    write(indent+"    }\n");
    write(indent+"  }\n");
    write(indent+"  return v;\n");
  }

  private void generateSetter(ElementDefinition e, String indent, String className, String tn, String simpleType, String rn) throws IOException {
    jdoc(indent, "@param value "+replaceTitle(rn, e.getDefinition()));
    write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { \n");
    if (isR6()) {
      write(indent+"  checkNotFrozen();\n");
    }
    if ("long".equals(simpleType) || "double".equals(simpleType)) {
      write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"("+newArgs(tn)+");\n");
      write(indent+"    this."+getElementName(e.getName(), true)+".setValue(value);\n");      
    } else {
      if (e.getMin() == 0 && !tn.equals("IntegerType") && !tn.equals("PositiveIntType") && !tn.equals("UnsignedIntType") && !tn.equals("BooleanType")) {
        if (isString(tn))
          write(indent+"  if (Utilities.noString(value))\n");
        else
          write(indent+"  if (value == null)\n");
        write(indent+"    this."+getElementName(e.getName(), true)+" = null;\n");
        write(indent+"  else {\n");
      }
      write(indent+"    if (this."+getElementName(e.getName(), true)+" == null)\n");
      write(indent+"      this."+getElementName(e.getName(), true)+" = new "+tn+"("+newArgs(tn)+");\n");
      write(indent+"    this."+getElementName(e.getName(), true)+".setValue(value);\n");
      if (e.getMin() == 0 && !tn.equals("IntegerType") && !tn.equals("PositiveIntType") && !tn.equals("UnsignedIntType") && !tn.equals("BooleanType")) {
        write(indent+"  }\n");
      }
    }
    write(indent+"  return this;\n");
    write(indent+"}\n");
    write("\n");
  }

  private void generateAbstractSetter(ElementDefinition e, String indent, String className, String tn, String simpleType, String rn) throws IOException {
    jdoc(indent, "@param value "+replaceTitle(rn, e.getDefinition()));
    write(indent+"public abstract "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value); \n");
  }

  private boolean isString(String tn) {
    return tn.equals("StringType") || tn.equals("CodeType") || tn.equals("IdType") || tn.equals("UriType") || tn.equals("OidType") || tn.equals("CanonicalType") || tn.equals("UrlType") || tn.equals("UuidType") || tn.equals("MarkdownType");
  }

  public long getHashSum() {
    return hashSum;
  }

  @SuppressFBWarnings(
      value = "RCN_REDUNDANT_NULLCHECK_WOULD_HAVE_BEEN_A_NPE",
      justification = "Experimental content-reference handling; the tn == null branch is intentionally kept")
  private void generateUnimplementedAccessors(Analysis analysis, TypeInfo ti, ElementDefinition e, String indent) throws Exception {
    log.info("   .. unimplemented: "+e.getPath());
    String tn = e.getUserString("java.type");
    String className = ti.getName();

    if (Utilities.noString(tn)) {
      tn = e.getUserString("type");
      if (Utilities.noString(tn)) {
        throw new Error("??");
      }
    }
    boolean isReferenceRefField = (analysis.getName().equals("Reference") && e.getName().equals("reference"));
    
    jdoc(indent, "not supported on this implementation");
    write(indent+"@Override\n");
    write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max() { \n");
    write(indent+"  return 0;\n");
    write(indent+"}\n");
    
    String simpleType = getSimpleType(tn);
    if (e.unbounded()) {

      /*
       * getXXX()for repeatable type
       */
      jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
      String listGenericType;
      // tn cannot be null here (Utilities.noString(tn) throws above). The branch is experimental
      // and kept intentionally. SpotBugs RCN_REDUNDANT_NULLCHECK_WOULD_HAVE_BEEN_A_NPE is suppressed on this method.
      if (tn == null && e.hasContentReference()) {
        listGenericType = analysis.getName();
      } else {
        listGenericType = tn;
      }
      write(indent+"public List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"List() { \n");
      write(indent+"  return new ArrayList<>();\n");
      write(indent+"}\n");
      /*
       * setXXX(List<foo>) for repeating type
       */
      jdoc(indent, "@return Returns a reference to <code>this</code> for easy method chaining");
      write(indent+"public " + className + " set"+getTitle(getElementName(e.getName(), false))+"List(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + ") { \n");
      write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
      write(indent+"}\n");

      if (!isR6()) {
        // in R5, the class we inherit from declares abstract accessors for this element using the classical
        // naming style (no "List" suffix) - implement them, delegating to the List-style accessors
        // (in R6 the base classes declare the List-style accessors directly, so no delegation is needed)
        write(indent+"@Override\n");
        write(indent+"public List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  return get"+getTitle(getElementName(e.getName(), false))+"List();\n");
        write(indent+"}\n");
        write(indent+"@Override\n");
        write(indent+"public " + className + " set"+getTitle(getElementName(e.getName(), false))+"(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + ") { \n");
        write(indent+"  return set"+getTitle(getElementName(e.getName(), false))+"List(the" + getTitle(getElementName(e.getName(), false)) + ");\n");
        write(indent+"}\n");
      }

      /*
       * hasXXX() for repeatable type
       */
      write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() { \n");
      write(indent+"  return false;\n");
      write(indent+"}\n");
      write("\n");
      if (e.getTypeList().size() == 1 && (definitions.hasPrimitiveType(e.typeSummary()) || e.typeSummary().equals("xml:lang") || e.typeSummary().startsWith("canonical("))) {
        /*
         * addXXXElement() for repeatable primitive
         */
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"Element(){//2 \n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");

        /*
         * addXXX(foo) for repeatable primitive
         */
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { //1\n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");

        /*
         * hasXXX(foo) for repeatable primitive
         */
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { \n");
        write(indent+"  return false;\n");
        write(indent+"}\n");
      } else {
        if (!definitions.hasResource(tn)) {
          /*
           * addXXX() for repeatable composite
           */
          write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"() { //3g\n");
          write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
          write(indent+"}\n");

          /*
           * addXXX(foo) for repeatable composite
           */
          write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) { //3h\n");
          write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
          write(indent+"}\n");
        } else {
          /*
           * addXXX(foo) for repeatable composite
           */
          write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) { //3i\n");
          write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
          write(indent+"}\n");
        }

        /*
         * getXXXFirstRep() for repeatable element
         */
        if (!"DomainResource".equals(className)) {
          jdoc(indent, "@return The first repetition of repeating field {@link #"+getElementName(e.getName(), true)+"}, creating it if it does not already exist {2}");
          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"FirstRep() { \n");
          write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
          write(indent+"}\n");
        }
      }
    } else {
      if (!"xhtml".equals(e.typeSummary()) && isJavaPrimitive(e) || (e.getTypeList().size() == 1 && e.typeSummary().startsWith("canonical("))) {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        if (isReferenceRefField) {
          /*
           * Reference#getReferenceElement is defined differently in BaseReference.java?
           */
          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element_() { \n");
        } else { 
          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element() { \n");
        }
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\");\n");
        write(indent+"}\n");
        write("\n");

        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"Element() { \n");
        write(indent+"  return false;\n");
        write(indent+"}\n");
        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() {\n");
        write(indent+"  return false;\n");
        write(indent+"}\n");
        write("\n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"Element("+tn+" value) { \n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");
        write(indent+"public "+simpleType+" get"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");
        generateUnimplementedSetter(analysis, e, indent, className, tn, simpleType, analysis.getName());

        // BigDecimal sugar methods 
        if (simpleType.equals("BigDecimal")) {
          generateUnimplementedSetter(analysis, e, indent, className, tn, "long", analysis.getName());
          generateUnimplementedSetter(analysis, e, indent, className, tn, "double", analysis.getName());
        }        
      } else {
        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");
        if (e.getTypeList().size() > 1 && (tn.equals("DataType") || !tn.endsWith(".DataType"))) {
          for (TypeRefComponent t : e.getTypeList()) {
            jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
            String ttn = getTypename(t);
            write(indent+"public "+ttn+" get"+getTitle(getElementName(e.getName(), false))+ttn+"() { \n");
            write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
            write(indent+"}\n");
            write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+ttn+"() { \n");
            write(indent+"  return false;////K \n");
            write(indent+"}\n");
          }
        }
        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"() { \n");
        write(indent+"  return false;\n");
        write(indent+"}\n");
        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+replaceTitle(analysis.getName(), e.getDefinition())+")");
        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+tn+" value) { \n");
        write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
        write(indent+"}\n");
        write("\n");
      }
    }

  }


  private void generateUnimplementedSetter(Analysis analysis, ElementDefinition e, String indent, String className, String tn, String simpleType, String rn) throws IOException {
    jdoc(indent, "@param value "+replaceTitle(rn, e.getDefinition()));
    write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) { \n");
    write(indent+"  throw new Error(\"The resource type \\\""+analysis.getName()+"\\\" does not implement the property \\\""+e.getName()+"\\\"\"); \n");
    write(indent+"}\n");
  }
}