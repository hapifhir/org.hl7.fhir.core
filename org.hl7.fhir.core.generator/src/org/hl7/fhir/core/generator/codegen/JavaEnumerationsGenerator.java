package org.hl7.fhir.core.generator.codegen;

import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.hl7.fhir.core.generator.engine.Definitions;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.terminologies.ValueSetUtilities;
import org.hl7.fhir.r5.model.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;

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

/*
changes for James
- lazy construction of lists
- getX will construct if null
- add hasX
  
*/
public class JavaEnumerationsGenerator extends JavaBaseGenerator {
  
  public JavaEnumerationsGenerator(OutputStream out, Definitions definitions, Configuration configuration, String genDate, String version, String jid) throws UnsupportedEncodingException {
    super(out, definitions, configuration, version, genDate, jid);
  }
  
	public void generate() throws Exception {		
		write(startVMarkValue());
		write("package org.hl7.fhir."+jid+".core;\n");
    startMark(version, genDate);
    write("\n");
    write("import org.hl7.fhir.instance.model.api.*;\n");
    write("import org.hl7.fhir.exceptions.FHIRException;\n");
    write("import org.hl7.fhir.utilities.Utilities;\n");
    write("import org.hl7.fhir.model.*;\n");
    write("\n");

    write(generatedAnnotationValue()+"\n");
    write("public class Enumerations {\n");
    write("\n");
    write("// In here: \n");
		
    Map<String, ValueSet> enums = scanForEnums();
    List<String> names = new ArrayList<String>();
    names.addAll(enums.keySet());
    Collections.sort(names);
    for (String n : names) {
      ValueSet vs = enums.get(n);
      write("//   "+sanitizeComment(n)+": "+sanitizeComment(vs.getDescription()));
      if (vs.hasUserData("usages")) {
        write(vs.getUserData("usages").toString());
      } else {
        write("?null?");        
      }
      write("\n");
    }
    write("\n");
    write("\n");
    for (String n : names) {
      ValueSet vs = enums.get(n);
      generateEnum(n, (ValueSet) vs.getUserData(UserDataNames.EXPANSION));
		}
		write("\n");
		write("}\n");
		write("\n");
		flush();
	}

	private Map<String, ValueSet> scanForEnums() {
	  Map<String, ValueSet> res = new HashMap<>();
    for (ValueSet vs : definitions.getValuesets().getSortedList()) {
      if (vs.hasUserData("shared") && vs.hasUserData(UserDataNames.EXPANSION)) {
        res.put(getCodeListType(vs.getName()), vs);
      }
    }
    return res;
  }


	 
  private void generateEnum(String name, ValueSet vs) throws Exception {
    ValueSetUtilities.checkExpansionIsFlat(vs);
    String url = vs.getUrl();
    CommaSeparatedStringBuilder el = new CommaSeparatedStringBuilder();

		write("    public enum "+name+" {\n");
		int l = vs.getExpansion().getContains().size();
		int i = 0;
		for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
				i++;
				String cc = Utilities.camelCase(c.getCode());
	      cc = makeConst(cc);
	      el.append(cc);

	      write("        /**\n");
	      write("         * "+sanitizeComment(definitions.getCodeDefinition(c.getSystem(), c.getCode()))+"\n");
	      write("         */\n");      
				write("        "+cc.toUpperCase()+", \n");
			}
    write("        /**\n");
    write("         * added to help the parsers\n");
    write("         */\n");      
    write("        NULL;\n");
    el.append("NULL");


		write("        public static "+name+" fromCode(String codeString) throws FHIRException {\n");
		write("            if (codeString == null || \"\".equals(codeString))\n");
		write("                return null;\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
				String cc = Utilities.camelCase(c.getCode());
				cc = makeConst(cc);
				write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
				write("          return "+cc+";\n");
			}
		write("        throw new FHIRException(\"Unknown "+escapeJavaString(name)+" code '\"+codeString+\"'\");\n");
		write("        }\n");	

    write("        public static boolean isValidCode(String codeString) {\n");
    write("            if (codeString == null || \"\".equals(codeString))\n");
    write("                return false;\n");
    write("          return Utilities.existsInList(codeString");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
        write(", \""+escapeJavaString(c.getCode())+"\"");
    }
    write(");\n");
    write("        }\n"); 

		write("        public String toCode() {\n");
		write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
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
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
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
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
	      String cc = Utilities.camelCase(c.getCode());
	      cc = makeConst(cc);
	      write("            case "+cc+": return \""+escapeJavaString(definitions.getCodeDefinition(c.getSystem(), c.getCode()))+"\";\n");
			}
    write("            case NULL: return null;\n");
    write("            default: return \"?\";\n");
    write("          }\n"); 
    write("        }\n"); 

    write("        public String getDisplay() {\n");
    write("          switch (this) {\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
	      String cc = Utilities.camelCase(c.getCode());
	      cc = makeConst(cc);
	      write("            case "+cc+": return \""+escapeJavaString(Utilities.noString(c.getDisplay()) ? c.getCode() : c.getDisplay())+"\";\n");
			}
    write("            case NULL: return null;\n");
    write("            default: return \"?\";\n");
    write("          }\n"); 
    write("        }\n"); 

    if (config.getAdornments().containsKey(name)) {
      write("// manual code from configuration.txt:\n");
      write(config.getAdornments().get(name)+"\n");
      write("// end addition\n");
    }

		write("    }\n");
		write("\n");

		
		write("  public static class "+name+"EnumFactory implements EnumFactory<"+name+"> {\n");
		write("    private final IModelContext modelContext;\n");
		write("    public "+name+"EnumFactory(IModelContext modelContext) {\n");
		write("      this.modelContext = modelContext;\n");
		write("    }\n");
		write("    public "+name+"EnumFactory() {\n");
		write("      this(null);\n");
		write("    }\n");
		write("    public "+name+" fromCode(String codeString) throws IllegalArgumentException {\n");
		
		write("      if (codeString == null || \"\".equals(codeString))\n");
    write("            if (codeString == null || \"\".equals(codeString))\n");
    write("                return null;\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
	      String cc = Utilities.camelCase(c.getCode());
	      cc = makeConst(cc);
	      write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
	      write("          return "+name+"."+cc+";\n");
			}
    write("        throw new IllegalArgumentException(\"Unknown "+escapeJavaString(name)+" code '\"+codeString+\"'\");\n");
    write("        }\n"); 
    write("\n");
    write("        public Enumeration<"+name+"> fromType(PrimitiveType<?> code) throws FHIRException {\n");
    write("          if (code == null)\n");
    write("            return null;\n");
    write("          if (code.isEmpty())\n");
    write("            return new Enumeration<"+name+">(modelContext, this, "+name+".NULL, code);\n");
    write("          String codeString = ((PrimitiveType) code).asStringValue();\n");
    write("          if (codeString == null || \"\".equals(codeString))\n");
    write("            return new Enumeration<"+name+">(modelContext, this, "+name+".NULL, code);\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
      String cc = Utilities.camelCase(c.getCode());
      cc = makeConst(cc);
      write("        if (\""+escapeJavaString(c.getCode())+"\".equals(codeString))\n");
      write("          return new Enumeration<"+name+">(modelContext, this, "+name+"."+cc+", code);\n");
    }   
    write("        throw new FHIRException(\"Unknown "+escapeJavaString(name)+" code '\"+codeString+\"'\");\n");
    write("        }\n"); 
    write("    public String toCode("+name+" code) {\n");
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContains()) {
	      String cc = Utilities.camelCase(c.getCode());
	      cc = makeConst(cc);
	      write("      if (code == "+name+"."+cc+")\n        return \""+escapeJavaString(c.getCode())+"\";\n");
    }
    write("      return \"?\";\n"); 
    write("      }\n");
    
    write("    public String toSystem("+name+" code) {\n");
    write("      return code.getSystem();\n");
    write("      }\n"); 

    write("    }\n"); 
    write("\n");
	}

}