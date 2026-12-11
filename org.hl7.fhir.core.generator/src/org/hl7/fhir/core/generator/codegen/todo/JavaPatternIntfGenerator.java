package org.hl7.fhir.core.generator.codegen.todo;

import java.io.OutputStream;
import java.io.UnsupportedEncodingException;

import org.hl7.fhir.core.generator.codegen.Configuration;
import org.hl7.fhir.core.generator.codegen.JavaBaseGenerator;
import org.hl7.fhir.core.generator.engine.Definitions;


/*
changes for James
- lazy construction of lists
- getX will construct if null
- add hasX
  
*/
public class JavaPatternIntfGenerator extends JavaBaseGenerator {

  public JavaPatternIntfGenerator(OutputStream arg0, Definitions definitions, Configuration config, String version, String genDate, String jid)
      throws UnsupportedEncodingException {
    super(arg0, definitions, config, version, genDate, jid);
    // TODO Auto-generated constructor stub
  }
//
//  /**
//   * This property should be committed with a value of false
//   * until HAPI 1.6 is released, at which point it will be 
//   * removed. Added by JA 2016-05-28
//   */
//  private static final boolean HAPI_16 = true;
//
//	private JavaGenClass clss;
//  private Map<String, String> adornments;
//  private Map<String, String> enumInfo;
//	
//	public JavaPatternIntfGenerator(OutputStream out, Definitions definitions, Map<String, String> adornments, Map<String, String> enumInfo) throws UnsupportedEncodingException {
//		super(out);
//		this.definitions = definitions;
//		this.adornments = adornments; 
//		this.enumInfo = enumInfo;
//	}
//
//	private Map<ElementDefn, String> typeNames = new HashMap<ElementDefn, String>();
//	private List<String> typeNameStrings = new ArrayList<String>();
//	private List<ElementDefn> enums = new ArrayList<ElementDefn>();
//	private List<String> enumNames = new ArrayList<String>();
//	private List<ElementDefn> strucs  = new ArrayList<ElementDefn>();
//  private String classname;
//  private long hashSum;
//  private String inheritedHash;
//
//
//	public Map<ElementDefn, String> getTypeNames() {
//		return typeNames;
//	}
//
//	public void generate(ElementDefn root, String name, JavaGenClass clss, ProfiledType cd, Date genDate, String version, boolean isAbstract, Map<String, SearchParameterDefn> nameToSearchParamDef, ElementDefn template) throws Exception {
//		typeNames.clear();
//		typeNameStrings.clear();
//		enums.clear();
//		strucs.clear();
//		enumNames.clear();
//		this.clss = clss;
//
//   
////      ElementDefn elem = root.getElementByName("reference");
////      elem.getTypes().get(0);
////    }
//		
//		write("package org.hl7.fhir.r5.patterns;\n");
//    startMark(version, genDate);
//    write("import org.hl7.fhir.r5.model.*;\n");
//    write("import org.hl7.fhir.r5.model.Enumeration;\n");
//    if (clss != JavaGenClass.Constraint) {
//      boolean l = true; // hasList(root);
//      boolean h = hasXhtml(root);
//      boolean d = hasDecimal(root);
//      boolean s = hasString(root);
//      boolean e = hasSharedEnums(root);
//      if (l || h || d || e) {
//        if (l)
//          write("import java.util.*;\n");
//        if (h) {
//          write("import org.hl7.fhir.utilities.xhtml.NodeType;\n");
//          write("import org.hl7.fhir.utilities.xhtml.XhtmlNode;\n");
//        }
//        write("\n");
//        if (d)
//          write("import java.math.*;\n");
//        if (s)
//          write("import org.hl7.fhir.utilities.Utilities;\n");
//        if (e)
//          write("import org.hl7.fhir.r5.model.Enumerations.*;\n");
//      }
//    }
//    write("import org.hl7.fhir.exceptions.FHIRException;\n");
//    
//    classname = upFirst(name);
//    if (adornments.containsKey(classname+".imports")) {
//      write("// added from java-adornments.txt:\n");
//      write(adornments.get(classname+".imports")+"\n");
//      write("// end addition\n");
//    }
//		jdoc("", root.getDefinition());
//		
//		write("public interface "+upFirst(name)+" extends PatternBase ");
//		
//		write("{\n");
//		write("\n");
//
//		if (clss != JavaGenClass.Constraint) {
//			for (ElementDefn e : root.getElements()) {
//  			scanNestedTypes(root, root.getName(), e);
//			}
//			for (ElementDefn e : enums) {
//				generateEnum(e, upFirst(name));
//			}
//			for (ElementDefn e : strucs) {
//				generateType(e, clss == JavaGenClass.Resource ? JavaGenClass.BackboneElement : JavaGenClass.Structure);
//			}
//    
//			for (ElementDefn e : root.getElements()) {
//			  if (doGenerateAccessors(e))
//			    generateAccessors(root, e, "    ", upFirst(name));
//			}
//			
//			generateTypeSpecificAccessors(name);
//			generateFhirType(root.getName());
//		} else {
//      write("    private static final long serialVersionUID = "+inheritedHash+"L;\n\n");
//		}
//
//
//		if (adornments.containsKey(classname)) {
//      write("// added from java-adornments.txt:\n");
//		  write(adornments.get(classname)+"\n");
//      write("// end addition\n");
//		}
//		write("\n");
//		write("}\n");
//		write("\n");
//		flush();
//	}
//
//  private boolean doGenerateAccessors(ElementDefn e) throws Exception {
//    String gen = e.getMapping("http://hl7.org/fhir/object-implementation");
//    if (!e.isFromTemplate()) {
//      if (gen == null)
//        return true;
//      else
//        return !"no-gen-base".equals(gen);
//    } else 
//      return true;
//  }
//
//
//  private void generateTypeSpecificAccessors(String name) throws IOException {
//    if (upFirst(name).equals("DomainResource")) {
//      write("    /**\n"); 
//          write("     * Returns a list of extensions from this element which have the given URL. Note that\n"); 
//          write("     * this list may not be modified (you can not add or remove elements from it)\n"); 
//          write("     */\n"); 
//          write("    public List<Extension> getExtensionsByUrl(String theUrl) {\n"); 
//          write("      org.apache.commons.lang3.Validate.notBlank(theUrl, \"theUrl must be provided with a value\");\n"); 
//          write("      ArrayList<Extension> retVal = new ArrayList<Extension>();\n"); 
//          write("      for (Extension next : getExtension()) {\n"); 
//          write("        if (theUrl.equals(next.getUrl())) {\n"); 
//          write("          retVal.add(next);\n"); 
//          write("        }\n"); 
//          write("      }\n"); 
//          write("      return Collections.unmodifiableList(retVal);\n"); 
//          write("    }\n"); 
//          write("\n"); 
//          write("    /**\n"); 
//          write("     * Returns a list of modifier extensions from this element which have the given URL. Note that\n"); 
//          write("     * this list may not be modified (you can not add or remove elements from it)\n"); 
//          write("     */\n"); 
//          write("    public List<Extension> getModifierExtensionsByUrl(String theUrl) {\n"); 
//          write("      org.apache.commons.lang3.Validate.notBlank(theUrl, \"theUrl must be provided with a value\");\n"); 
//          write("      ArrayList<Extension> retVal = new ArrayList<Extension>();\n"); 
//          write("      for (Extension next : getModifierExtension()) {\n"); 
//          write("        if (theUrl.equals(next.getUrl())) {\n"); 
//          write("          retVal.add(next);\n"); 
//          write("        }\n"); 
//          write("      }\n"); 
//          write("      return Collections.unmodifiableList(retVal);\n"); 
//          write("    }\n"); 
//          write("\n");
//    }
//    if (upFirst(name).equals("Element")) {
//      write("   /**\n"); 
//          write("    * Returns an unmodifiable list containing all extensions on this element which \n"); 
//          write("    * match the given URL.\n"); 
//          write("    * \n"); 
//          write("    * @param theUrl The URL. Must not be blank or null.\n"); 
//          write("    * @return an unmodifiable list containing all extensions on this element which \n"); 
//          write("    * match the given URL\n"); 
//          write("    */\n"); 
//          write("   public List<Extension> getExtensionsByUrl(String theUrl) {\n"); 
//          write("     org.apache.commons.lang3.Validate.notBlank(theUrl, \"theUrl must not be blank or null\");\n"); 
//          write("     ArrayList<Extension> retVal = new ArrayList<Extension>();\n"); 
//          write("     for (Extension next : getExtension()) {\n"); 
//          write("       if (theUrl.equals(next.getUrl())) {\n"); 
//          write("         retVal.add(next);\n"); 
//          write("       }\n"); 
//          write("     }\n"); 
//          write("     return java.util.Collections.unmodifiableList(retVal);\n"); 
//          write("   }\n");
//      write("  public boolean hasExtension(String theUrl) {\n");
//      write("    return !getExtensionsByUrl(theUrl).isEmpty(); \n");
//      write("  }\n");
//      write("\n");
//      write("  public String getExtensionString(String theUrl) throws FHIRException {\n");
//      write("    List<Extension> ext = getExtensionsByUrl(theUrl); \n");
//      write("    if (ext.isEmpty()) \n");
//      write("      return null; \n");
//      write("    if (ext.size() > 1) \n");
//      write("      throw new FHIRException(\"Multiple matching extensions found\");\n");
//      write("    if (!ext.get(0).getValue().isPrimitive())\n");
//      write("      throw new FHIRException(\"Extension could not be converted to a string\");\n");
//      write("    return ext.get(0).getValue().primitiveValue();\n");
//      write("  }\n");
//      write("\n");
//    }
//    if (upFirst(name).equals("Bundle") || upFirst(name).equals("BundleEntryComponent")) {
//		  write(" /**\n"); 
//		      write("   * Returns the {@link #getLink() link} which matches a given {@link BundleLinkComponent#getRelation() relation}. \n"); 
//		      write("   * If no link is found which matches the given relation, returns <code>null</code>. If more than one\n"); 
//		      write("   * link is found which matches the given relation, returns the first matching BundleLinkComponent.\n"); 
//		      write("   * \n"); 
//		      write("   * @param theRelation\n"); 
//		      write("   *            The relation, such as \"next\", or \"self. See the constants such as {@link IBaseBundle#LINK_SELF} and {@link IBaseBundle#LINK_NEXT}.\n"); 
//		      write("   * @return Returns a matching BundleLinkComponent, or <code>null</code>\n"); 
//		      write("   * @see IBaseBundle#LINK_NEXT\n"); 
//		      write("   * @see IBaseBundle#LINK_PREV\n"); 
//		      write("   * @see IBaseBundle#LINK_SELF\n"); 
//		      write("   */\n"); 
//		      write("  public BundleLinkComponent getLink(String theRelation) {\n"); 
//		      write("    org.apache.commons.lang3.Validate.notBlank(theRelation, \"theRelation may not be null or empty\");\n"); 
//		      write("    for (BundleLinkComponent next : getLink()) {\n"); 
//		      write("      if (theRelation.equals(next.getRelation())) {\n"); 
//		      write("        return next;\n"); 
//		      write("      }\n"); 
//		      write("    }\n"); 
//		      write("    return null;\n"); 
//		      write("  }\n"); 
//		      write("\n"); 
//		      write("  /**\n"); 
//		      write("   * Returns the {@link #getLink() link} which matches a given {@link BundleLinkComponent#getRelation() relation}. \n"); 
//		      write("   * If no link is found which matches the given relation, creates a new BundleLinkComponent with the\n"); 
//		      write("   * given relation and adds it to this Bundle. If more than one\n"); 
//		      write("   * link is found which matches the given relation, returns the first matching BundleLinkComponent.\n"); 
//		      write("   * \n"); 
//		      write("   * @param theRelation\n"); 
//		      write("   *            The relation, such as \"next\", or \"self. See the constants such as {@link IBaseBundle#LINK_SELF} and {@link IBaseBundle#LINK_NEXT}.\n"); 
//		      write("   * @return Returns a matching BundleLinkComponent, or <code>null</code>\n"); 
//		      write("   * @see IBaseBundle#LINK_NEXT\n"); 
//		      write("   * @see IBaseBundle#LINK_PREV\n"); 
//		      write("   * @see IBaseBundle#LINK_SELF\n"); 
//		      write("   */\n"); 
//		      write("  public BundleLinkComponent getLinkOrCreate(String theRelation) {\n"); 
//		      write("    org.apache.commons.lang3.Validate.notBlank(theRelation, \"theRelation may not be null or empty\");\n"); 
//		      write("    for (BundleLinkComponent next : getLink()) {\n"); 
//		      write("      if (theRelation.equals(next.getRelation())) {\n"); 
//		      write("        return next;\n"); 
//		      write("      }\n"); 
//		      write("    }\n"); 
//		      write("    BundleLinkComponent retVal = new BundleLinkComponent();\n"); 
//		      write("    retVal.setRelation(theRelation);\n"); 
//		      write("    getLink().add(retVal);\n"); 
//		      write("    return retVal;\n"); 
//		      write("  }\n"); 
//		      write("");
//		}
//    if (upFirst(name).equals("HumanName")) {
//      write(" /**\n"); 
//          write("  /**\n"); 
//          write("   * Returns all repetitions of {@link #getGiven() given name} as a space separated string\n"); 
//          write("   * \n"); 
//          write("   * @see DatatypeUtil#joinStringsSpaceSeparated(List)\n"); 
//          write("   */\n"); 
//          write("  public String getGivenAsSingleString() {\n"); 
//          write("    return joinStringsSpaceSeparated(getGiven());\n"); 
//          write("  }\n"); 
//          write("\n"); 
//          write("  /**\n"); 
//          write("   * Returns all repetitions of {@link #getPrefix() prefix name} as a space separated string\n"); 
//          write("   * \n"); 
//          write("   * @see DatatypeUtil#joinStringsSpaceSeparated(List)\n"); 
//          write("   */\n"); 
//          write("  public String getPrefixAsSingleString() {\n"); 
//          write("    return joinStringsSpaceSeparated(getPrefix());\n"); 
//          write("  }\n"); 
//          write("\n"); 
//          write("  /**\n"); 
//          write("   * Returns all repetitions of {@link #getSuffix() suffix} as a space separated string\n"); 
//          write("   * \n"); 
//          write("   * @see DatatypeUtil#joinStringsSpaceSeparated(List)\n"); 
//          write("   */\n"); 
//          write("  public String getSuffixAsSingleString() {\n"); 
//          write("    return joinStringsSpaceSeparated(getSuffix());\n"); 
//          write("  }\n"); 
//          write("\n"); 
//          write("  /**\n"); 
//          write("   * Returns all of the components of the name (prefix, given, family, suffix) as a single string with a single spaced\n"); 
//          write("   * string separating each part.\n"); 
//          write("   * <p>\n"); 
//          write("   * If none of the parts are populated, returns the {@link #getTextElement() text} element value instead.\n"); 
//          write("   * </p>\n"); 
//          write("   */\n"); 
//          write("  public String getNameAsSingleString() {\n"); 
//          write("    List<StringType> nameParts = new ArrayList<StringType>();\n"); 
//          write("    nameParts.addAll(getPrefix());\n"); 
//          write("    nameParts.addAll(getGiven());\n"); 
//          write("    nameParts.add(getFamilyElement());\n"); 
//          write("    nameParts.addAll(getSuffix());\n"); 
//          write("    if (nameParts.size() > 0) {\n"); 
//          write("      return joinStringsSpaceSeparated(nameParts);\n"); 
//          write("    } else {\n"); 
//          write("      return getTextElement().getValue();\n"); 
//          write("    }\n"); 
//          write("  }\n"); 
//          write("\n"); 
//          write("  /**\n"); 
//          write("   * Joins a list of strings with a single space (' ') between each string\n"); 
//          write("   * \n"); 
//          write("   * TODO: replace with call to ca.uhn.fhir.util.DatatypeUtil.joinStringsSpaceSeparated when HAPI upgrades to 1.4\n"); 
//          write("   */\n"); 
//          write("  private static String joinStringsSpaceSeparated(List<? extends IPrimitiveType<String>> theStrings) {\n"); 
//          write("    StringBuilder b = new StringBuilder();\n"); 
//          write("    for (IPrimitiveType<String> next : theStrings) {\n"); 
//          write("      if (next.isEmpty()) {\n"); 
//          write("        continue;\n"); 
//          write("      }\n"); 
//          write("      if (b.length() > 0) {\n"); 
//          write("        b.append(' ');\n"); 
//          write("      }\n"); 
//          write("      b.append(next.getValue());\n"); 
//          write("    }\n"); 
//          write("    return b.toString();\n"); 
//          write("  }\n"); 
//          write("");
//    }
//    if (upFirst(name).equals("Meta")) {
//      write("    /**\n"); 
//          write("     * Convenience method which adds a tag\n"); 
//          write("     * \n"); 
//          write("     * @param theSystem The code system\n"); 
//          write("     * @param theCode The code\n"); 
//          write("     * @param theDisplay The display name\n"); 
//          write("     * @return Returns a reference to <code>this</code> for easy chaining\n"); 
//          write("     */\n"); 
//          write("    public Meta addTag(String theSystem, String theCode, String theDisplay) {\n"); 
//          write("     addTag().setSystem(theSystem).setCode(theCode).setDisplay(theDisplay);\n"); 
//          write("     return this;\n"); 
//          write("    }\n"); 
//          write("");
//      write("    /**\n"); 
//          write("     * Convenience method which adds a security tag\n"); 
//          write("     * \n"); 
//          write("     * @param theSystem The code system\n"); 
//          write("     * @param theCode The code\n"); 
//          write("     * @param theDisplay The display name\n"); 
//          write("     * @return Returns a reference to <code>this</code> for easy chaining\n"); 
//          write("     */\n"); 
//          write("    public Meta addSecurity(String theSystem, String theCode, String theDisplay) {\n"); 
//          write("     addSecurity().setSystem(theSystem).setCode(theCode).setDisplay(theDisplay);\n"); 
//          write("     return this;\n"); 
//          write("    }\n"); 
//          write("");
//          write("   /**\n" );
//          write(    "   * Returns the first tag (if any) that has the given system and code, or returns\n"); 
//          write(    "   * <code>null</code> if none\n"); 
//          write(    "   */\n" );
//          write(    "  public Coding getTag(String theSystem, String theCode) {\n"); 
//          write (   "    for (Coding next : getTag()) {\n" );
//          write  (  "      if (ca.uhn.fhir.util.ObjectUtil.equals(next.getSystem(), theSystem) && ca.uhn.fhir.util.ObjectUtil.equals(next.getCode(), theCode)) {\n" ); 
//          write (   "        return next;\n" ); 
//          write (   "      }\n" ); 
//          write (   "    }\n" );
//              write(    "    return null;\n" ); 
//              write(     "  }\n" ); 
//              write(     "\n" );
//              write(     "  /**\n" );
//              write(     "   * Returns the first security label (if any) that has the given system and code, or returns\n" ); 
//              write(     "   * <code>null</code> if none\n"); 
//              write(     "   */\n" );
//              write(     "  public Coding getSecurity(String theSystem, String theCode) {\n"); 
//              write(     "    for (Coding next : getTag()) {\n" );
//              write(      "      if (ca.uhn.fhir.util.ObjectUtil.equals(next.getSystem(), theSystem) && ca.uhn.fhir.util.ObjectUtil.equals(next.getCode(), theCode)) {\n" ); 
//              write(      "        return next;\n" ); 
//              write(      "      }\n" ); 
//              write(      "    }\n" );
//              write(      "    return null;\n"); 
//              write(      "  }\n");
//    }
//    if (upFirst(name).equals("Period")) {
//      write("   /**\n");
//      write("   * Sets the value for <b>start</b> ()\n"); 
//      write("   *\n");
//      write("     * <p>\n");
//      write("     * <b>Definition:</b>\n");
//      write("     * The start of the period. The boundary is inclusive.\n"); 
//      write("     * </p> \n"); 
//      write("   */\n");
//      write("  public Period setStart( Date theDate,  TemporalPrecisionEnum thePrecision) {\n"); 
//      write("    start = new DateTimeType(theDate, thePrecision); \n"); 
//      write("    return this; \n"); 
//      write("  }\n"); 
//      write("\n");
//      write("   /**\n");
//      write("   * Sets the value for <b>end</b> ()\n"); 
//      write("   *\n");
//      write("     * <p>\n");
//      write("     * <b>Definition:</b>\n");
//      write("     * The end of the period. The boundary is inclusive.\n"); 
//      write("     * </p> \n"); 
//      write("   */\n");
//      write("  public Period setEnd( Date theDate,  TemporalPrecisionEnum thePrecision) {\n"); 
//      write("    end = new DateTimeType(theDate, thePrecision); \n"); 
//      write("    return this; \n"); 
//      write("  }\n"); 
//      write("\n");
//    }
//    if (upFirst(name).equals("Reference")) {
//      write(" /**\n"); 
//          write("   * Convenience setter which sets the reference to the complete {@link IIdType#getValue() value} of the given\n"); 
//          write("   * reference.\n"); 
//          write("   *\n"); 
//          write("   * @param theReference The reference, or <code>null</code>\n"); 
//          write("   * @return \n"); 
//          write("   * @return Returns a reference to this\n"); 
//          write("   */\n"); 
//          write("  public Reference setReferenceElement(IIdType theReference) {\n"); 
//          write("    if (theReference != null) {\n"); 
//          write("      setReference(theReference.getValue());\n"); 
//          write("    } else {\n"); 
//          write("      setReference(null);\n"); 
//          write("    }\n"); 
//          write("    return this;\n"); 
//          write("  }\n"); 
//          write("");
//    }
//  }
//
//  private void generateFhirType(String path) throws IOException {
//    write("  public String fhirType();\n\n");
//  }
//
//  private void jdoc(String indent, String text) throws IOException {
//    write(indent+"/**\n");
//		write(indent+" * "+text+"\n");
//		write(indent+" */\n");
//  }
//
//  private String upFirst(String name) {
//		return name.substring(0,1).toUpperCase()+name.substring(1);
//	}
//  
//  private boolean hasDecimal(ElementDefn root) {
//    for (ElementDefn e : root.getElements()) {
//      if (e.typeCode().equals("decimal") || hasDecimalInner(e))
//        return true;
//    }
//    return false;
//  }
//
//  private boolean hasString(ElementDefn root) {
//    for (ElementDefn e : root.getElements()) {
//      if (Utilities.existsInList(e.typeCode(), "string", "id", "code", "uri", "oid", "uuid", "url", "canonical") || hasString(e))
//        return true;
//    }
//    return false;
//  }
//
//  private boolean hasSharedEnums(ElementDefn root) {
//    for (ElementDefn e : root.getElements()) {
//      if ((e.getBinding() != null && e.getBinding().isShared()) || hasSharedEnums(e))
//        return true;
//    } 
//    return false;
//  }
//
//  private boolean hasXhtml(ElementDefn root) {
//		for (ElementDefn e : root.getElements()) {
//			if (e.isXhtmlElement() || hasXhtmlInner(e))
//				return true;
//		}
//		return false;
//	}
//
//	private boolean hasXhtmlInner(ElementDefn e) {
//		for (ElementDefn c : e.getElements()) {
//			if (c.isXhtmlElement() || hasXhtmlInner(c))
//				return true;
//		}
//
//		return false;
//	}
//
//  private boolean hasDecimalInner(ElementDefn e) {
//    for (ElementDefn c : e.getElements()) {
//      if (c.typeCode().equals("decimal") || hasDecimalInner(c))
//        return true;
//    }
//
//    return false;
//  }
//
//	private void generateEnum(ElementDefn e, String name) throws Exception {
//		String tn = typeNames.get(e);
//		String tns = tn.substring(tn.indexOf("<")+1);
//		tns = tns.substring(0, tns.length()-1);
//		BindingSpecification cd = e.getBinding();
//		if (cd.isShared())
//		  return;
//		cd.getValueSet().setUserData("java-generated", true);
//		List<DefinedCode> codes = cd.getAllCodes(definitions.getCodeSystems(), definitions.getValuesets(), true);
//
//    String url = cd.getValueSet().getUrl();
//    CommaSeparatedStringBuilder el = new CommaSeparatedStringBuilder();
//
//		write("    public enum "+tns+" {\n");
//		int l = codes.size();
//		int i = 0;
//		for (DefinedCode c : codes) {
//			i++;
//			String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      el.append(cc);
//      write("        /**\n");
//      write("         * "+c.getDefinition()+"\n");
//      write("         */\n");      
//			write("        "+cc.toUpperCase()+", \n");
//		}
//    write("        /**\n");
//    write("         * added to help the parsers with the generic types\n");
//    write("         */\n");      
//    write("        NULL;\n");
//    el.append("NULL");
//
//
//		write("        public static "+tns+" fromCode(String codeString) throws FHIRException {\n");
//		write("            if (codeString == null || \"\".equals(codeString))\n");
//		write("                return null;\n");
//		for (DefinedCode c : codes) {
//			String cc = Utilities.camelCase(c.getCode());
//			cc = makeConst(cc);
//			write("        if (\""+c.getCode()+"\".equals(codeString))\n");
//			write("          return "+cc+";\n");
//		}		
//    write("        if (Configuration.isAcceptInvalidEnums())\n");
//    write("          return null;\n");
//    write("        else\n");
//    write("          throw new FHIRException(\"Unknown "+tns+" code '\"+codeString+\"'\");\n");
//		write("        }\n");	
//
//		write("        public String toCode() {\n");
//		write("          switch (this) {\n");
//		for (DefinedCode c : codes) {
//			String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//			write("            case "+cc+": return \""+c.getCode()+"\";\n");
//		}   
//		write("            default: return \"?\";\n");
//		write("          }\n"); 
//		write("        }\n"); 
//
//    write("        public String getSystem() {\n");
//    write("          switch (this) {\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("            case "+cc+": return \""+c.getSystem()+"\";\n");
//    }   
//    write("            default: return \"?\";\n");
//    write("          }\n"); 
//    write("        }\n"); 
//
//    write("        public String getDefinition() {\n");
//    write("          switch (this) {\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("            case "+cc+": return \""+Utilities.escapeJava(c.getDefinition())+"\";\n");
//    }   
//    write("            default: return \"?\";\n");
//    write("          }\n"); 
//    write("        }\n"); 
//
//    write("        public String getDisplay() {\n");
//    write("          switch (this) {\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("            case "+cc+": return \""+Utilities.escapeJava(Utilities.noString(c.getDisplay()) ? c.getCode() : c.getDisplay())+"\";\n");
//    }   
//    write("            default: return \"?\";\n");
//    write("          }\n"); 
//    write("        }\n"); 
//
//		write("    }\n");
//		write("\n");
//
//		
//		write("  public class "+tns+"EnumFactory implements EnumFactory<"+tns+"> {\n");
//		write("    public "+tns+" fromCode(String codeString) throws IllegalArgumentException {\n");
//		
//		write("      if (codeString == null || \"\".equals(codeString))\n");
//    write("            if (codeString == null || \"\".equals(codeString))\n");
//    write("                return null;\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("        if (\""+c.getCode()+"\".equals(codeString))\n");
//      write("          return "+tns+"."+cc+";\n");
//    }   
//    write("        throw new IllegalArgumentException(\"Unknown "+tns+" code '\"+codeString+\"'\");\n");
//    write("        }\n"); 
//    write("        public Enumeration<"+tns+"> fromType(Base code) throws FHIRException {\n");
//    write("          if (code == null)\n");
//    write("            return null;\n");
//    write("          if (code.isEmpty())\n");
//    write("            return new Enumeration<"+tns+">(this);\n");
//    write("          String codeString = ((PrimitiveType) code).asStringValue();\n");
//    write("          if (codeString == null || \"\".equals(codeString))\n");
//    write("            return null;\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("        if (\""+c.getCode()+"\".equals(codeString))\n");
//      write("          return new Enumeration<"+tns+">(this, "+tns+"."+cc+");\n");
//    }   
//    write("        throw new FHIRException(\"Unknown "+tns+" code '\"+codeString+\"'\");\n");
//    write("        }\n"); 
//
//    write("    public String toCode("+tns+" code) {\n");
//    for (DefinedCode c : codes) {
//      String cc = Utilities.camelCase(c.getCode());
//      cc = makeConst(cc);
//      write("      if (code == "+tns+"."+cc+")\n        return \""+c.getCode()+"\";\n");
//    }
//    write("      return \"?\";\n"); 
//    write("      }\n"); 
//    
//    write("    public String toSystem("+tns+" code) {\n");
//    write("      return code.getSystem();\n");
//    write("      }\n"); 
//    write("    }\n"); 
//    write("\n");
//    enumInfo.put("org.hl7.fhir.r5.model."+name+"."+tns, url+"|"+el.toString());
//	}
//
//  private void generateType(ElementDefn e, JavaGenClass clss) throws Exception {
//		String tn = typeNames.get(e);
//
//		if (clss == JavaGenClass.BackboneElement) {
//	    write("    public interface "+tn+" extends PatternBase {\n");
//		} else {
//		  write("    public interface "+tn+" extends PatternBase {\n");
//		}
//		for (ElementDefn c : e.getElements()) {
//			generateAccessors(e, c, "        ", tn);
//		}
//    if (adornments.containsKey(tn)) {
//      write("// added from java-adornments.txt:\n");
//      write(adornments.get(tn)+"\n");
//      write("// end addition\n");
//    }
//    write("  }\n");
//		write("\n");
//
//	}
//
//
//  private void scanNestedTypes(ElementDefn root, String path, ElementDefn e) throws Exception {
//		String tn = null;
//		if (e.typeCode().equals("code") && e.hasBinding()) {
//			BindingSpecification cd = e.getBinding();
//			if (cd != null && (cd.getBinding() == BindingSpecification.BindingMethod.CodeList)) {
//				tn = getCodeListType(cd.getValueSet().getName());
//				if (!enumNames.contains(tn)) {
//					enumNames.add(tn);
//					enums.add(e);
//				}
//				typeNames.put(e,  "Enumeration<"+tn+">");
//			} else if (isEnum(cd)) {
//        tn = getCodeListType(cd.getName());
//        if (!enumNames.contains(tn)) {
//          enumNames.add(tn);
//          enums.add(e);
//        }
//        typeNames.put(e,  "Enumeration<"+tn+">");
//      }
//		}
//		if (tn == null) {
//			if (e.getTypes().size() > 0 && !e.usesCompositeType()) {
//				tn = e.typeCode();
////				if (clss != JavaGenClass.Resource) {
////					if (tn.equals("boolean")) tn = "Boolean";
////					else if (tn.equals("integer")) tn = "Integer";
////					else if (tn.equals("decimal")) tn = "Decimal";
////					else if (tn.equals("base64Binary")) tn = "Base64Binary";
////					else if (tn.equals("instant")) tn = "Instant";
////					else if (tn.equals("string")) tn = "StringType";
////          else if (tn.equals("uri")) tn = "Uri";
////          else if (tn.equals("xml:lang")) tn = "Code";
////					else if (tn.equals("code")) tn = "Code";
////					else if (tn.equals("oid")) tn = "Oid";
////          else if (tn.equals("uuid")) tn = "Uuid";
////					else if (tn.equals("sid")) tn = "Sid";
////					else if (tn.equals("id")) tn = "Id";
////					else if (tn.equals("date")) tn = "Date";
////					else if (tn.equals("dateTime")) tn = "DateTime";
////					else 
////						tn = getTypeName(e);
////				} else 
//				tn = getTypeName(e);
//				if (e.typeCode().equals("xml:lang"))
//				  tn = "CodeType";
//				if (e.getTypes().get(0).isUnboundGenericParam())
//					tn = "T";
//				else if (e.isXhtmlElement()) 
//					tn = "XhtmlNode";
//				else if (e.getTypes().get(0).isWildcardType())
//					tn ="org.hl7.fhir.r5.model.Type";
//				else if (definitions.hasPrimitiveType(tn))
//				  tn = upFirst(tn)+"Type";
//
//				typeNames.put(e,  tn);
//			} else {
//				if (e.usesCompositeType()) {
//					tn = typeNames.get(getElementForPath(root, e.typeCode().substring(1)));
//					typeNames.put(e,  tn);
////				} else if (e.getDeclaredTypeName() != null) {
////					tn = e.getDeclaredTypeName();
////					typeNames.put(e,  tn);
////					System.out.println(tn);
//				} else {
//					if (e.getDeclaredTypeName() != null) 
//						tn = e.getDeclaredTypeName();
//					else
//						tn = getTitle(e.getName());
//					if (tn.equals("Element"))
//						tn = "Element_";
//					strucs.add(e);
//					if (typeNameStrings.contains(tn)) {
//						char i = 'A';
//						while (typeNameStrings.contains(tn+i))
//							i++;
//						tn = tn + i;
//					}
//					typeNames.put(e,  tn);
//					typeNameStrings.add(tn);
//					for (ElementDefn c : e.getElements()) {
//						scanNestedTypes(root, path+getTitle(e.getName()), c);
//					}
//				}
//			}
//		}
//	}
//
//	private Object getElementForPath(ElementDefn root, String pathname) throws Exception {
//		String[] path = pathname.split("\\.");
//		if (!path[0].equals(root.getName()))
//			throw new Exception("Element Path '"+pathname+"' is not legal in this context");
//		ElementDefn res = root;
//		for (int i = 1; i < path.length; i++)
//		{
//			String en = path[i];
//			if (en.length() == 0)
//				throw new Exception("Improper path "+pathname);
//			ElementDefn t = res.getElementByName(definitions, en, true, false);
//			if (t == null) {
//				throw new Exception("unable to resolve "+pathname);
//			}
//			res = t; 
//		}
//		return res;
//
//	}
//
//	private String getCodeListType(String binding) {
//		StringBuilder b = new StringBuilder();
//		boolean up = true;
//		for (char ch: binding.toCharArray()) {
//			if (ch == '-')
//				up = true;
//			else if (up) {
//				b.append(Character.toUpperCase(ch));
//				up = false;
//			}
//			else				
//				b.append(ch);
//		}
//		return b.toString();
//	}
//
//
//
//
//  private String getSimpleType(String n) {
//    if (n.equals("StringType"))
//      return "String";
//    if (n.equals("CodeType"))
//      return "String";
//    if (n.equals("MarkdownType"))
//      return "String";
//    if (n.equals("Base64BinaryType"))
//      return "byte[]";
//    if (n.equals("UriType"))
//      return "String";
//    if (n.equals("UrlType"))
//      return "String";
//    if (n.equals("CanonicalType"))
//      return "String";
//    if (n.equals("OidType"))
//      return "String";
//    if (n.equals("IntegerType"))
//      return "int";
//    if (n.equals("UnsignedIntType"))
//      return "int";
//    if (n.equals("PositiveIntType"))
//      return "int";
//    if (n.equals("BooleanType"))
//      return "boolean";
//    if (n.equals("DecimalType"))
//      return "BigDecimal";
//    if (n.equals("DateTimeType"))
//      return "Date";
//    if (n.equals("DateType"))
//      return "Date";
//    if (n.equals("IdType"))
//      return "String";
//    if (n.equals("InstantType"))
//      return "Date";
//    if (n.equals("TimeType"))
//      return "String";
//    
//    String tns = null;
//    if (n.indexOf("<") > 0) {
//      tns = n.substring(n.indexOf("<")+1);
//      tns = tns.substring(0, tns.length()-1);
//    }
//
//    if (tns != null && enumNames.contains(tns))
//      return tns;
//    
//    return "??";
//  }
//	private void generateAccessors(ElementDefn root, ElementDefn e, String indent, String className) throws Exception {
//		String tn = typeNames.get(e);
//
//		boolean isReferenceRefField = (root.getName().equals("Reference") && e.getName().equals("reference"));
//		
//		String simpleType = getSimpleType(tn);
//		if (e.unbounded()) {
//		  /*
//		   * getXXX()for repeatable type
//		   */
//		  jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//		  String listGenericType;
//		  if (tn == null && e.usesCompositeType()) {
//		    listGenericType = root.getName();
//		  } else {
//		    listGenericType = tn;
//		  }
//		  write(indent+"public List<"+listGenericType+"> get"+getTitle(getElementName(e.getName(), false))+"() throws FHIRException;\n\n");
//
//		  /*
//		   * setXXX(List<foo>) for repeating type
//		   */
//		  jdoc(indent, "@return Returns a reference to <code>this</code> for easy method chaining");
//		  write(indent+"public " + className + " set"+getTitle(getElementName(e.getName(), false))+"(" + "List<"+listGenericType+"> the" + getTitle(getElementName(e.getName(), false)) + ") throws FHIRException;\n\n");
//
//		  /*
//		   * hasXXX() for repeatable type
//		   */
//      jdoc(indent, "@return whether there is more than zero values for "+getElementName(e.getName(), false));
//      write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"();\n");
//      jdoc(indent, "@return minimum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//      write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Min();\n");
//      jdoc(indent, "@return maximum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//      write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max();\n");
//
//		  write("\n");
//		  if (e.getTypes().size() == 1 && (definitions.getPrimitives().containsKey(e.typeCode()) || e.typeCode().equals("xml:lang") || e.typeCode().startsWith("canonical("))) {
//		    /*
//		     * addXXXElement() for repeatable primitive
//		     */
//		    jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//		    write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"Element() throws FHIRException;\n");
//		    write("\n");
//
//		    /*
//		     * addXXX(foo) for repeatable primitive
//		     */
//		    jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//		    write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) throws FHIRException;\n");
//		    write("\n");
//
//		    /*
//		     * hasXXX(foo) for repeatable primitive
//		     */
//		    jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//		    write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value)  throws FHIRException;\n");
//		    write("\n");
//		  } else {
//		    if (!definitions.getBaseResources().containsKey(tn)) {
//		      /*
//		       * addXXX() for repeatable composite
//		       */
//		      write(indent+"public "+tn+" add"+getTitle(getElementName(e.getName(), false))+"() throws FHIRException;\n");
//		      write("\n");
//
//		      /*
//		       * addXXX(foo) for repeatable composite
//		       */
//		      write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) throws FHIRException;\n");
//		      write("\n");
//		    } else {
//		      /*
//		       * addXXX(foo) for repeatable composite
//		       */
//		      write(indent+"public "+className+" add"+getTitle(getElementName(e.getName(), false))+"("+tn+" t) throws FHIRException;\n");
//		      write("\n");          
//		    }
//
//		    /*
//		     * getXXXFirstRep() for repeatable element
//		     */
//		    if (!"DomainResource".equals(className)) {
//		      jdoc(indent, "@return The first repetition of repeating field {@link #"+getElementName(e.getName(), true)+"}, creating it if it does not already exist");
//		      write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"FirstRep() throws FHIRException;\n\n");
//		    }
//		  }
//		} else {
//      if (isJavaPrimitive(e) || (e.getTypes().size() == 1 && e.typeCode().startsWith("canonical("))) {
//        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
//        if (isReferenceRefField) {
//          /*
//           * Reference#getReferenceElement is defined differently in BaseReference.java?
//           */
//          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element_() throws FHIRException;\n");
//        } else { 
//          write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"Element() throws FHIRException;\n");
//        }
//        write("\n");
//
//        jdoc(indent, "@return whether there is more than zero values for "+getElementName(e.getName(), false));
//        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"();\n");
//        jdoc(indent, "@return minimum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//        write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Min() throws FHIRException;\n");
//        jdoc(indent, "@return maximum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//        write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max() throws FHIRException;\n");
//
//        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"Element();\n");
//        write("\n");
//        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+"). This is the underlying object with id, value and extensions. The accessor \"get"+getTitle(getElementName(e.getName(), false))+"\" gives direct access to the value");
//        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"Element("+tn+" value) throws FHIRException;\n");
//        write("\n");
//        jdoc(indent, "@return "+e.getDefinition());
//        write(indent+"public "+simpleType+" get"+getTitle(getElementName(e.getName(), false))+"() throws FHIRException;\n");
//        write("\n");
//	      generateSetter(e, indent, className, tn, simpleType);
//
//	      // BigDecimal sugar methods 
//	      if (simpleType.equals("BigDecimal")) {
//          generateSetter(e, indent, className, tn, "long");
//	        generateSetter(e, indent, className, tn, "double");
//	      }
//
//      } else {
//        jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//        write(indent+"public "+tn+" get"+getTitle(getElementName(e.getName(), false))+"() throws FHIRException ;\n");
//        write("\n");
//        if (e.getTypes().size() > 1 && (tn.equals("Type") || !tn.endsWith(".Type"))) {
//          for (TypeRef t : e.getTypes()) {
//            jdoc(indent, "@return {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//            String ttn = getTypename(t);
//            write(indent+"public "+ttn+" get"+getTitle(getElementName(e.getName(), false))+ttn+"() throws FHIRException;\n");
//            write("\n");
//            write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+ttn+"();\n");
//            write("\n");
//          }
//        }
//        jdoc(indent, "@return whether there is more than zero values for "+getElementName(e.getName(), false));
//        write(indent+"public boolean has"+getTitle(getElementName(e.getName(), false))+"();\n");
//        jdoc(indent, "@return minimum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//        write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Min();\n");
//        jdoc(indent, "@return maximum allowed cardinality for "+getElementName(e.getName(), false)+". Note that with patterns, this may be different for the underlying resource");
//        write(indent+"public int get"+getTitle(getElementName(e.getName(), false))+"Max();\n");
//
//        jdoc(indent, "@param value {@link #"+getElementName(e.getName(), true)+"} ("+e.getDefinition()+")");
//        write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+tn+" value) throws FHIRException;\n");
//        write("\n");
//        if (e.getTypes().size() == 1 && e.typeCode().startsWith("Reference(")) {
//          List<String> params = e.getTypes().get(0).getParams();
//          String rn = params.size() == 1 ? params.get(0) : "Resource";
//          if (rn.equals("Any"))
//            rn = "Resource";
//          else if (rn.equals("List"))
//            rn = "ListResource";
//			  }			  
//			}
//		}
//
//	}
//
//  private void generateSetter(ElementDefn e, String indent, String className, String tn, String simpleType) throws IOException {
//    jdoc(indent, "@param value "+e.getDefinition());
//    write(indent+"public "+className+" set"+getTitle(getElementName(e.getName(), false))+"("+simpleType+" value) throws FHIRException;\n");
//    write("\n");
//  }
//
//  public long getHashSum() {
//    return hashSum;
//  }
//
//  public void setInheritedHash(String value) {
//    inheritedHash = value;
//    
//  }
//

}