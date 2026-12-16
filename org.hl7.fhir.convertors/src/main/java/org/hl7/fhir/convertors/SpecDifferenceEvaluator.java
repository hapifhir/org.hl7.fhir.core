package org.hl7.fhir.convertors;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.convertors.conv40_50.resources40_50.StructureDefinition40_50;
import org.hl7.fhir.convertors.conv40_50.resources40_50.ValueSet40_50;
import org.hl7.fhir.convertors.conv40_N.resources40_N.StructureDefinition40_N;
import org.hl7.fhir.convertors.conv40_N.resources40_N.ValueSet40_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Bundle.BundleEntryComponent;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.ZipGenerator;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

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


import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

@Slf4j
public class SpecDifferenceEvaluator {


  private IWorkerContext context;
  private final SpecPackage originalR4 = new SpecPackage();
  private final SpecPackage originalR4B = new SpecPackage();
  private final SpecPackage originalR5 = new SpecPackage();
  private final SpecPackage revision = new SpecPackage();

  /** Property renames - indexed by name (optional "o-n-" version prefix) */
  private final Map<String, String> renames = new HashMap<String, String>();
  /** Comments associated with property renames - indexed by new name (optional "o-n-" version prefix) */
  private final Map<String, String> renameComments = new HashMap<String, String>();

  /** Comments added to new properties - indexed by new name (optional "o-n-" version prefix) */
  private final Map<String, String> additionComments = new HashMap<String, String>();

  /** Comments added to changed properties - indexed by new name (optional "o-n-" version prefix) */
  private final Map<String, String> changeComments = new HashMap<String, String>();

  /** Comments added to deleted properties - indexed by old name (optional "o-n-" version prefix) */
  private final Map<String, String> deletionComments = new HashMap<String, String>();
  
  private final List<String> moves = new ArrayList<String>();
  private XhtmlNode tbl;
  private TypeLinkProvider linker;

  public enum CompareFhirVersion {
    R4, R4B, R5
  }
//
//  public static void main(String[] args) throws Exception {
//    SpecDifferenceEvaluator self = new SpecDifferenceEvaluator();
//    self.loadFromIni(new IniFile("C:\\work\\org.hl7.fhir\\build\\source\\fhir.ini"));
////    loadVS2(self.original.valuesets, "C:\\work\\org.hl7.fhir.dstu2.original\\build\\publish\\valuesets.xml");
////    loadVS(self.revision.valuesets, "C:\\work\\org.hl7.fhir.dstu2.original\\build\\publish\\valuesets.xml");
//
//    loadSD4(self.original.getTypes(), "C:\\work\\org.hl7.fhir\\build\\source\\release4\\profiles-types.xml");
//    loadSD(self.revision.getTypes(), "C:\\work\\org.hl7.fhir\\build\\publish\\profiles-types.xml");
//    loadSD4(self.original.getResources(), "C:\\work\\org.hl7.fhir\\build\\source\\release4\\profiles-resources.xml");
//    loadSD(self.revision.getResources(), "C:\\work\\org.hl7.fhir\\build\\publish\\profiles-resources.xml");
//    loadVS4(self.original.getExpansions(), "C:\\work\\org.hl7.fhir\\build\\source\\release4\\expansions.xml");
//    loadVS(self.revision.getExpansions(), "C:\\work\\org.hl7.fhir\\build\\publish\\expansions.xml");
//    loadVS4(self.original.getValuesets(), "C:\\work\\org.hl7.fhir\\build\\source\\release4\\valuesets.xml");
//    loadVS(self.revision.getValuesets(), "C:\\work\\org.hl7.fhir\\build\\publish\\valuesets.xml");
//    StringBuilder b = new StringBuilder();
//    b.append("<html>\r\n");
//    b.append("<head>\r\n");
//    b.append("<link href=\"fhir.css\" rel=\"stylesheet\"/>\r\n");
//    b.append("</head>\r\n");
//    b.append("<body>\r\n");
//    b.append(self.getDiffAsHtml(null));
//    b.append("</body>\r\n");
//    b.append("</html>\r\n");
//    FileUtilities.stringToFile(b.toString(), Utilities.path("[tmp]", "diff.html"));
//  }
//  
  
  public SpecDifferenceEvaluator(IWorkerContext context) {
    super();
    this.context = context;
  }

  private static void loadSD4(Map<String, StructureDefinition> map, String fn) throws FHIRException, IOException {
    org.hl7.fhir.r4.model.Bundle bundle = (org.hl7.fhir.r4.model.Bundle) new org.hl7.fhir.r4.formats.XmlParser().parseFile(fn);
    for (org.hl7.fhir.r4.model.Bundle.BundleEntryComponent be : bundle.getEntry()) {
      if (be.getResource() instanceof org.hl7.fhir.r4.model.StructureDefinition) {
        org.hl7.fhir.r4.model.StructureDefinition sd = (org.hl7.fhir.r4.model.StructureDefinition) be.getResource();
        map.put(sd.getName(), StructureDefinition40_N.convertStructureDefinition(sd));
      }
    }

  }

  private static void loadSD(Map<String, StructureDefinition> map, String fn) throws FHIRFormatError, IOException {
    Bundle bundle = (Bundle) new XmlParser(ModelContext.fullCoreContext()).parseFile(fn);
    for (BundleEntryComponent be : bundle.getEntryList()) {
      if (be.getResource() instanceof StructureDefinition) {
        StructureDefinition sd = (StructureDefinition) be.getResource();
        map.put(sd.getName(), sd);
      }
    }
  }

  private static void loadVS4(Map<String, ValueSet> map, String fn) throws FHIRException, IOException {
    org.hl7.fhir.r4.model.Bundle bundle = (org.hl7.fhir.r4.model.Bundle) new org.hl7.fhir.r4.formats.XmlParser().parseFile(fn);
    for (org.hl7.fhir.r4.model.Bundle.BundleEntryComponent be : bundle.getEntry()) {
      if (be.getResource() instanceof org.hl7.fhir.r4.model.ValueSet) {
        org.hl7.fhir.r4.model.ValueSet sd = (org.hl7.fhir.r4.model.ValueSet) be.getResource();
        map.put(sd.getName(), ValueSet40_N.convertValueSet(sd));
      }
    }
  }

  private static void loadVS(Map<String, ValueSet> map, String fn) throws FHIRFormatError, IOException {
    Bundle bundle = (Bundle) new XmlParser(ModelContext.fullCoreContext()).parseFile(fn);
    for (BundleEntryComponent be : bundle.getEntryList()) {
      if (be.getResource() instanceof ValueSet) {
        ValueSet sd = (ValueSet) be.getResource();
        map.put(sd.getName(), sd);
      }
    }
  }

  public void loadFromIni(IniFile ini) {
    loadFromIni(ini, "r5-changes", null, null);
  }

  // Source/Target Version is only the first character of the version, as the 4/4b have the same configuration
  public void loadFromIni(IniFile ini, String section, String sourceVer, String targetVer) {

    // format of this section in the ini file
    //   oldname=@newname, comment on rename
    //   newname=+comment on addition
    //   oldname=comment on deletion
    // to support cross versioning, the first digit of the version is prepended to the left/right side so the
    // same collections can be used with multiple version pairs

    String[] names = ini.getPropertyNames(section);
    var ruleVersionMapPrefix = "";
    if (sourceVer != null && targetVer != null){
      ruleVersionMapPrefix = sourceVer.substring(0, 1) + "-" + targetVer.substring(0, 1) + "-";
    }

    if (names != null) {
      for (String n : names) {
        String v = ini.getStringProperty(section, n);
        if (!Utilities.noString(v)) {
          if (v.startsWith("@")) {
            String value = v.substring(1);
            String oldName;
            String comment = null;
            if (value.contains(",")) {
                int idx = value.indexOf(",");
                oldName = value.substring(0, idx);
                comment = value.substring(idx + 1);
            } else {
                oldName = value;
            }
            renames.put(ruleVersionMapPrefix + oldName, n);
            if (comment != null && !comment.isEmpty()) {
                renameComments.put(ruleVersionMapPrefix + oldName, comment);
            }
          } else if (v.startsWith("+")) {
            additionComments.put(ruleVersionMapPrefix + n, v.substring(1));
          } else if (v.startsWith("*")) {
            changeComments.put(ruleVersionMapPrefix + n, v.substring(1));
          } else {
            deletionComments.put(ruleVersionMapPrefix + n, v);
          }
        }
      }
    }
  }

  private SpecPackage getPackage(CompareFhirVersion version) {
    switch (version)
    {
      case R4:
        return originalR4;
      case R4B:
        return originalR4B;
      case R5:
        return originalR5;
    }
    return null;
  }

  private String getRuleVersionMapPrefix(StructureDefinition toStructureVersion, CompareFhirVersion fromVersion) {
    String prefix = getRuleFromVersionPrefix(fromVersion);
    return prefix + toStructureVersion.getVersion().substring(0, 1) + '-';
  }

  private String getRuleFromVersionPrefix(CompareFhirVersion fromVersion) {
    String prefix = "";
    if (fromVersion == CompareFhirVersion.R4)
      prefix = "4-";
    else if (fromVersion == CompareFhirVersion.R4B)
      prefix = "4-";
    else if (fromVersion == CompareFhirVersion.R5)
      prefix = "5-";
    return prefix;
  }

  private StructureDefinition getOriginalDefinition(StructureDefinition rev, CompareFhirVersion version) {
    var src = getPackage(version);
    var verMapPrefix = getRuleVersionMapPrefix(rev, version);
    StructureDefinition orig = src.getResources().get(checkRename(verMapPrefix, rev.getName()));
    if (orig == null)
      orig = src.getTypes().get(checkRename(verMapPrefix, rev.getName()));
    return orig;
  }

  public SpecPackage getOriginalR4() {
    return originalR4;
  }

  public SpecPackage getOriginalR4B() {
    return originalR4B;
  }

  public SpecPackage getOriginalR5() {
    return originalR5;
  }

  public SpecPackage getRevision() {
    return revision;
  }

  public void getDiffAsJson(JsonObject json, StructureDefinition rev, CompareFhirVersion version) throws IOException {
    this.linker = null;
    StructureDefinition orig = getOriginalDefinition(rev, version);
    JsonArray types = new JsonArray();
    json.add("types", types);
    types.add(new JsonPrimitive(rev.getName()));
    JsonObject type = new JsonObject();
    json.add(rev.getName(), type);
    if (orig == null)
      type.addProperty("status", "new");
    else {
      start();
      compareJson(type, orig, rev, version);
    }
  }

  public void getDiffAsXml(Document doc, Element xml, StructureDefinition rev, CompareFhirVersion version) throws IOException {
    this.linker = null;
    StructureDefinition orig = getOriginalDefinition(rev, version);
    Element type = doc.createElement("type");
    type.setAttribute("name", rev.getName());
    xml.appendChild(type);
    if (orig == null)
      type.setAttribute("status", "new");
    else {
      start();
      compareXml(doc, type, orig, rev, version);
    }
  }

  public void getDiffAsJson(JsonObject json, CompareFhirVersion version) throws IOException {
    this.linker = null;
    JsonArray types = new JsonArray();
    json.add("types", types);

    for (String s : sorted(revision.getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      types.add(new JsonPrimitive(rev.getName()));
      JsonObject type = new JsonObject();
      json.add(rev.getName(), type);
      if (orig == null) {
        type.addProperty("status", "new");
      } else if (rev.getKind() == StructureDefinitionKind.PRIMITIVETYPE) {
        type.addProperty("status", "no-change");
      } else if (rev.hasDerivation() && orig.hasDerivation() && rev.getDerivation() != orig.getDerivation()) {
        type.addProperty("status", "status-change");
        type.addProperty("past-status", orig.getDerivation().toCode());
        type.addProperty("current-status", rev.getDerivation().toCode());
      } else {
        compareJson(type, orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      if (rev == null) {
        types.add(new JsonPrimitive(orig.getName()));
        JsonObject type = new JsonObject();
        json.add(orig.getName(), type);
        type.addProperty("status", "deleted");
      }
    }

    for (String s : sorted(revision.getResources().keySet())) {
      StructureDefinition rev = revision.getResources().get(s);
      var verMapPrefix = getRuleVersionMapPrefix(rev, version);
      StructureDefinition orig = getPackage(version).getResources().get(checkRename(verMapPrefix, s));
      types.add(new JsonPrimitive(rev.getName()));
      JsonObject type = new JsonObject();
      json.add(rev.getName(), type);
      if (orig == null) {
        type.addProperty("status", "new");
      } else {
        compareJson(type, orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getResources().keySet())) {
      StructureDefinition orig = getPackage(version).getResources().get(s);
      StructureDefinition rev = revision.getResources().get(s);
      if (rev == null) {
        types.add(new JsonPrimitive(orig.getName()));
        JsonObject type = new JsonObject();
        json.add(orig.getName(), type);
        type.addProperty("status", "deleted");
      }
    }
  }

  public void getDiffAsXml(Document doc, Element xml, CompareFhirVersion version) throws IOException {
    this.linker = null;

    for (String s : sorted(revision.getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      Element type = doc.createElement("type");
      type.setAttribute("name", rev.getName());
      xml.appendChild(type);
      if (orig == null) {
        type.setAttribute("status", "new");
      } else if (rev.getKind() == StructureDefinitionKind.PRIMITIVETYPE) {
        type.setAttribute("status", "no-change");
      } else if (rev.hasDerivation() && orig.hasDerivation() && rev.getDerivation() != orig.getDerivation()) {
        type.setAttribute("status", "status-change");
        type.setAttribute("past-status", orig.getDerivation().toCode());
        type.setAttribute("current-status", rev.getDerivation().toCode());
      } else {
        compareXml(doc, type, orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      if (rev == null) {
        Element type = doc.createElement("type");
        type.setAttribute("name", orig.getName());
        xml.appendChild(type);
        type.setAttribute("status", "deleted");
      }
    }

    for (String s : sorted(revision.getResources().keySet())) {
      StructureDefinition rev = revision.getResources().get(s);
      var verMapPrefix = getRuleVersionMapPrefix(rev, version);
      StructureDefinition orig = getPackage(version).getResources().get(checkRename(verMapPrefix, s));
      Element type = doc.createElement("type");
      type.setAttribute("name", rev.getName());
      xml.appendChild(type);
      if (orig == null) {
        type.setAttribute("status", "new");
      } else {
        compareXml(doc, type, orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getResources().keySet())) {
      StructureDefinition orig = getPackage(version).getResources().get(s);
      StructureDefinition rev = revision.getResources().get(s);
      if (rev == null) {
        Element type = doc.createElement("type");
        type.setAttribute("name", orig.getName());
        xml.appendChild(type);
        type.setAttribute("status", "deleted");
      }
    }
  }

  public String getDiffAsHtml(TypeLinkProvider linker, StructureDefinition rev) throws IOException {
    this.linker = linker;

    String r4 = getDiffAsHtml(linker, rev, CompareFhirVersion.R4);
    String r4b = getDiffAsHtml(linker, rev, CompareFhirVersion.R4B);
    String r5 = getDiffAsHtml(linker, rev, CompareFhirVersion.R5);
    String r4x = r4.replace("4.0.1", "X");
    String r4bx = r4b.replace("4.3.0", "X");
    String r5x = r5.replace("5.0.0", "X");

    if (r4x.equals(r4bx) && r4x.equals(r5x)) {
      return "<p><b>Changes from R4, R4B, and R5 to R6</b></p>\r\n"+ r5 + "\r\n<p>See the <a href=\"diff.html\">Full Difference</a> for further information</p>\r\n";      
    } else if (r4x.equals(r4bx)){
      return "<p><b>Changes from R5 to R6</b></p>\r\n"+ r5 + "\r\n<p><b>Changes from R4 and R4B to R6</b></p>\r\n"+ r4 + "\r\n<p>See the <a href=\"diff.html\">Full Difference</a> for further information</p>\r\n";
    } else {
      return "<p><b>Changes from R5 to R6</b></p>\r\n"+ r5 + "\r\n<p><b>Changes from R4B to R6</b></p>\r\n"+ r4b + "\r\n<p><b>Changes from R4 to R6</b></p>\r\n" + r4 + "\r\n<p>See the <a href=\"diff.html\">Full Difference</a> for further information</p>\r\n";
    }
  }

  public String getDiffAsHtml(TypeLinkProvider linker2, StructureDefinition rev, CompareFhirVersion version) throws IOException {
    StructureDefinition orig = getOriginalDefinition(rev, version);
    if (orig == null)
      return "<p>This " + rev.getKind().toCode() + " did not exist in Release "+version.toString()+"</p>";
    else {
      start();
      compare(orig, rev, version);
      return new XhtmlComposer(false, false).compose(tbl) ;
    }
  }

  public String getDiffAsHtml(TypeLinkProvider linker) throws IOException {
    // also inject headings in between
    return "<h3>Differences between R5 and R6</h3>\n" + getDiffAsHtml(linker, CompareFhirVersion.R5)
     + "<h3>Differences between R4B and R6</h3>\n" + getDiffAsHtml(linker, CompareFhirVersion.R4B)
     + "<h3>Differences between R4 and R6</h3>\n" + getDiffAsHtml(linker, CompareFhirVersion.R4);  
  }
  
  public String getDiffAsHtml(TypeLinkProvider linker, CompareFhirVersion version) throws IOException {
    this.linker = linker;
    start();
    var prefixVerDelete = getRuleFromVersionPrefix(version);

    header("Types");
    for (String s : sorted(revision.getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      var verMapPrefix = getRuleVersionMapPrefix(rev, version);
      if (orig == null) {
        markNew(verMapPrefix, rev.getName(), true, false, false);
      } else if (rev.getKind() == StructureDefinitionKind.PRIMITIVETYPE) {
        markNoChanges(rev.getName(), true);
      } else if (rev.hasDerivation() && orig.hasDerivation() && rev.getDerivation() != orig.getDerivation()) {
        markChanged(rev.getName(), "Changed from a " + orig.getDerivation().toCode() + " to a " + rev.getDerivation().toCode(), true);
      } else {
        compare(orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getTypes().keySet())) {
      StructureDefinition orig = getPackage(version).getTypes().get(s);
      StructureDefinition rev = revision.getTypes().get(s);
      if (rev == null)
        markDeleted(prefixVerDelete, orig.getName(), true);
    }

    header("Resources");
    for (String s : sorted(revision.getResources().keySet())) {
      StructureDefinition rev = revision.getResources().get(s);
      var verMapPrefix = getRuleVersionMapPrefix(rev, version);
      StructureDefinition orig = getPackage(version).getResources().get(checkRename(verMapPrefix, s));
      if (orig == null) {
        markNew(verMapPrefix, rev.getName(), true, true, false);
      } else {
        compare(orig, rev, version);
      }
    }
    for (String s : sorted(getPackage(version).getResources().keySet())) {
      StructureDefinition orig = getPackage(version).getResources().get(s);
      StructureDefinition rev = revision.getResources().get(s);
      if (rev == null)
        markDeleted(prefixVerDelete, orig.getName(), true);
    }

    return new XhtmlComposer(false, true).compose(tbl);
  }

  private String checkRename(String versionMapPrefix, String s) {
    if (renames.containsKey(s))
      return renames.get(s);
    else if (renames.containsKey(versionMapPrefix + s))
      return renames.get(versionMapPrefix + s);
    else
      return s;
  }

  private List<String> sorted(Set<String> keys) {
    List<String> list = new ArrayList<String>();
    list.addAll(keys);
    Collections.sort(list);
    return list;
  }

  private void header(String title) {
    tbl.addTag("tr").setAttribute("class", "diff-title").addTag("td").setAttribute("colspan", "2").addText(title);
  }

  private void start() {
    tbl = new XhtmlNode(NodeType.Element, "table");
    tbl.setAttribute("class", "grid");

  }

  private void markNoChanges(String name, boolean item) {
    XhtmlNode tr = tbl.addTag("tr").setAttribute("class", item ? "diff-item" : "diff-entry");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");
    String link = linker == null ? null : linker.getLink(name);
    if (link != null)
      left.addTag("a").setAttribute("href", link).addText(name);
    else
      left.addText(name);
    right.span("opacity: "+HierarchicalTableGenerator.STANDARD_OPACITY, null).addText("(No Changes)");
  }

  private void markChanged(String name, String change, boolean item) {
    XhtmlNode tr = tbl.addTag("tr").setAttribute("class", item ? "diff-item" : "diff-entry");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");
    String link = linker == null ? null : linker.getLink(name);
    if (link != null)
      left.addTag("a").setAttribute("href", link).addText(name);
    else
      left.addText(name);
    right.ul().li().addText(change);
  }

  private void markDeleted(String versionPrefix, String name, boolean item) {
    XhtmlNode tr = tbl.addTag("tr").setAttribute("class", item ? "diff-del-item" : "diff-del");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");
    left.addText(name);

    String comm = null;
    if (deletionComments.containsKey(name))
      comm = deletionComments.get(name);
    if (deletionComments.containsKey(versionPrefix+name))
      comm = deletionComments.get(versionPrefix+name);

    if (comm == null || comm.isEmpty()
    ) {
      right.ul().li().addText("Deleted");
    } else {
      right.ul().li().addText("Deleted ("+comm+")");
    }
  }

  private void markNew(String versionMapPrefix, String name, boolean item, boolean res, boolean mand) {
    XhtmlNode tr = tbl.addTag("tr").setAttribute("class", item ? "diff-new-item" : "diff-new");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");
    String link = linker == null ? null : linker.getLink(name);
    if (link != null)
      left.addTag("a").setAttribute("href", link).addText(name);
    else
      left.addText(name);
    if (!res && mand)
      right.ul().li().b().addText("Added Mandatory Element");
    else
      right.ul().li().addText(res ? "Added Resource" : !name.contains(".") ? "Added Type" : mand ? "Added Mandatory Element " : "Added Element");
    
    // if there are addition comments, also add these too
    if (additionComments.containsKey(name)) {
      String comment = additionComments.get(name);
      if (comment != null && !comment.isEmpty()) {
        right.ul().li().addText(comment);
      }
    }
    if (additionComments.containsKey(versionMapPrefix+name)) {
      String comment = additionComments.get(versionMapPrefix+name);
      if (comment != null && !comment.isEmpty()) {
        right.ul().li().addText(comment);
      }
    }
  }

  private void compare(StructureDefinition orig, StructureDefinition rev, CompareFhirVersion version) {
    moves.clear();
    var origVer = orig.getVersion().substring(0, 1); // e.g. "4"
    var revVer = rev.getVersion().substring(0, 1);   // e.g. "6"
    var verMapPrefix = getRuleVersionMapPrefix(rev, version);

    XhtmlNode tr = tbl.addTag("tr").setAttribute("class", "diff-item");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    String link = linker == null ? null : linker.getLink(rev.getName());
    if (link != null)
      left.addTag("a").setAttribute("href", link).addText(rev.getName());
    else
      left.addText(rev.getName());
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");

    // first, we must match revision elements to old elements
    boolean changed = false;
    if (!orig.getName().equals(rev.getName())) {
      changed = true;
      right.ul().li().addText("Name Changed from " + orig.getName() + " to " + rev.getName());
    }
    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = getMatchingElement(verMapPrefix, rev.getName(), orig.getDifferential().getElementList(), ed);
      if (oed != null) {
        ed.setUserData(UserDataNames.comparison_match, oed);
        oed.setUserData(UserDataNames.comparison_match, ed);
      }
    }

    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = (ElementDefinition) ed.getUserData("match");
      if (oed == null) {
        changed = true;
        markNew(verMapPrefix, ed.getPath(), false, false, ed.getMin() > 0);
      } else
        changed = compareElement(ed, oed, origVer, revVer, version) || changed;
    }

    List<String> dels = new ArrayList<String>();

    for (ElementDefinition ed : orig.getDifferential().getElementList()) {
      if (ed.getUserData("match") == null) {
        changed = true;
        boolean marked = false;
        for (String s : dels)
          if (ed.getPath().startsWith(s + "."))
            marked = true;
        if (!marked) {
          dels.add(ed.getPath());
          markDeleted(verMapPrefix, ed.getPath(), false);
        }
      }
    }

    if (!changed)
      right.ul().li().addText("No Changes");

    for (ElementDefinition ed : rev.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);
    for (ElementDefinition ed : orig.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);

  }

  private ElementDefinition getMatchingElement(String versionMapPrefix, String tn, List<ElementDefinition> list, ElementDefinition target) {
    // now, look for matches by name (ignoring slicing for now)
    String tp = mapPath(versionMapPrefix, tn, target.getPath());
    if (tp.endsWith("[x]"))
      tp = tp.substring(0, tp.length() - 3);
    for (ElementDefinition ed : list) {
      String p = ed.getPath();
      if (p.endsWith("[x]"))
        p = p.substring(0, p.length() - 3);
      if (p.equals(tp))
        return ed;
    }
    return null;
  }

  /**
   * change from rev to original. TODO: make this a config file somewhere?
   *
   * @param tn
   * @return
   */
  private String mapPath(String versionMapPrefix, String tn, String path) {
    if (renames.containsKey(path))
      return renames.get(path);
    if (renames.containsKey(versionMapPrefix + path))
      return renames.get(versionMapPrefix + path);

    for (String r : renames.keySet()) {
      if (path.startsWith(r + "."))
        return renames.get(r) + "." + path.substring(r.length() + 1);
      if (path.startsWith(versionMapPrefix + r + "."))
        return renames.get(versionMapPrefix + r) + "." + path.substring((versionMapPrefix + r).length() + 1);
    }
    return path;
  }

  private String getRenameComment(String versionMapPrefix, String oldPath) {
    if (renameComments.containsKey(oldPath))
      return renameComments.get(oldPath);
    if (renameComments.containsKey(versionMapPrefix + oldPath))
      return renameComments.get(versionMapPrefix + oldPath);
    return null;
  }

  private boolean compareElement(ElementDefinition rev, ElementDefinition orig, String origMajorVer, String revMajorVer, CompareFhirVersion version) {
    XhtmlNode tr = new XhtmlNode(NodeType.Element, "tr");
    XhtmlNode left = tr.addTag("td").setAttribute("class", "diff-left");
    left.addText(rev.getPath());
    XhtmlNode right = tr.addTag("td").setAttribute("class", "diff-right");
    XhtmlNode ul = right.addTag("ul");

    String rn = tail(rev.getPath());
    String on = tail(orig.getPath());
    String rp = head(rev.getPath());
    String op = head(orig.getPath());
    boolean renamed = false;
    if (!rn.equals(on) && rev.getPath().contains(".")) {
      String comment = getRenameComment(origMajorVer + "-" + revMajorVer + "-", rev.getPath());
      String commentSuffix = (comment != null && !comment.isEmpty()) ? " (" + comment.trim() + ")" : "";
      if (rp.equals(op))
        ul.li().tx("Renamed from " + on + " to " + rn + commentSuffix);
      else
        ul.li().tx("Moved from " + orig.getPath() + " to " + rn + commentSuffix);
      renamed = true;
    } else if (!rev.getPath().equals(orig.getPath())) {
      if (!moveAlreadyNoted(revMajorVer + "-" + rev.getPath(), origMajorVer + "-" + orig.getPath())) {
        noteMove(revMajorVer + "-" + rev.getPath(), origMajorVer + "-" + orig.getPath());
        String comment = getRenameComment(origMajorVer + "-" + revMajorVer + "-", rev.getPath());
        String commentSuffix = (comment != null && !comment.isEmpty()) ? " (" + comment.trim() + ")" : "";
        ul.li().tx("Moved from " + head(orig.getPath()) + " to " + head(rev.getPath()) + commentSuffix);
        renamed = true;
      }
    }
    tr.setAttribute("class", renamed ? "diff-changed-item" : "diff-entry");

    if (rev.getMin() != orig.getMin())
      ul.li().tx("Min Cardinality changed from " + orig.getMin() + " to " + rev.getMin());

    if (!rev.getMax().equals(orig.getMax()))
      ul.li().tx("Max Cardinality changed from " + orig.getMax() + " to " + rev.getMax());

    analyseTypes(ul, rev, orig);

    if (hasBindingToNote(rev) || hasBindingToNote(orig)) {
      compareBindings(ul, rev, orig, version);
    }

    if (rev.hasDefaultValue() || orig.hasDefaultValue()) {
      if (!rev.hasDefaultValue())
        ul.li().tx("Default Value " + describeValue(orig.getDefaultValue()) + " removed");
      else if (!orig.hasDefaultValue())
        ul.li().tx("Default Value " + describeValue(rev.getDefaultValue()) + " added");
      else {
        // do not use Base.compare here, because it is subject to type differences
        String s1 = describeValue(orig.getDefaultValue());
        String s2 = describeValue(rev.getDefaultValue());
        if (!s1.equals(s2))
          ul.li().tx("Default Value changed from " + s1 + " to " + s2);
      }
    }

    if (rev.getIsModifier() != orig.getIsModifier()) {
      if (rev.getIsModifier())
        ul.li().tx("Now marked as Modifier");
      else
        ul.li().tx("No longer marked as Modifier");
    }

    // Check if there are any changed comments to include
    String comm = null;
    var versionPrefix = origMajorVer + "-" + revMajorVer + "-";
    var name = rev.getPath();
    if (changeComments.containsKey(name))
      comm = changeComments.get(name);
    if (changeComments.containsKey(versionPrefix+name))
      comm = changeComments.get(versionPrefix+name);
    if (comm != null && !comm.isEmpty()) {
      ul.li().tx(comm);
    }

    if (ul.hasChildren()) {
      tbl.add(tr);
      return true;
    } else {
      return false;
    }
  }

  private void noteMove(String revpath, String origpath) {
    moves.add(revpath + "=" + origpath);
  }

  /** The paths here include the version prefix for which version they apply */
  private boolean moveAlreadyNoted(String revpath, String origpath) {
    if (moves.contains(revpath + "=" + origpath))
      return true;
    if (!revpath.contains(".") || !origpath.contains("."))
      return false;
    return moveAlreadyNoted(head(revpath), head(origpath));
  }

  @SuppressWarnings("rawtypes")
  private String describeValue(DataType v) {
    if (v instanceof PrimitiveType) {
      return "\"" + ((PrimitiveType) v).asStringValue() + "\"";
    }
    return "{complex}";
  }

  private void compareBindings(XhtmlNode ul, ElementDefinition rev, ElementDefinition orig, CompareFhirVersion version) {
    if (!hasBindingToNote(rev)) {
      ul.li().tx("Remove Binding " + describeBinding(orig));
    } else if (!hasBindingToNote(orig)) {
      ul.li().tx("Add Binding " + describeBinding(rev));
    } else {
      compareBindings(ul, rev.getPath(), rev.getBinding(), orig.getBinding(), version, !rev.typeSummary().equals("code"));
    }
  }

  private void compareBindings(XhtmlNode ul, String path, ElementDefinitionBindingComponent rev, ElementDefinitionBindingComponent orig, CompareFhirVersion version, boolean systemMatters) {
    if (rev.getStrength() != orig.getStrength())
      ul.li().tx("Change binding strength from " + orig.getStrength().toCode() + " to " + rev.getStrength().toCode());
    if (!canonicalsMatch(rev.getValueSet(), orig.getValueSet())) {
      XhtmlNode li = ul.li();
      li.tx("Change value set from ");
      describeReference(li, orig.getValueSet(), orig.getValueSetElement());
      li.tx(" to ");
      describeReference(li, rev.getValueSet(), rev.getValueSetElement());
    }
    if (!maxValueSetsMatch(rev, orig)) {
      XhtmlNode li = ul.li();
      li.tx("Change max value set from ");
      describeMax(li, orig);
      li.tx(" to ");
      describeMax(li, rev);
    }
    if (rev.getStrength() == BindingStrength.REQUIRED && orig.getStrength() == BindingStrength.REQUIRED) {
      ValueSet vrev = getValueSet(rev.getValueSet(), revision.getExpansions());
      ValueSet vorig = getValueSet(orig.getValueSet(), getPackage(version).getExpansions());
      XhtmlNode liAdd = new XhtmlNode(NodeType.Element, "li");
      XhtmlNode liDel = new XhtmlNode(NodeType.Element, "li");
      int cAdd = 0;
      int cDel = 0;
      if (vrev != null && vorig != null) {
        cDel = addChangedCodes(vorig.getExpansion().getContainsList(), vrev, systemMatters, liDel);
        cAdd = addChangedCodes(vrev.getExpansion().getContainsList(), vorig, systemMatters, liAdd);
      }
      if (cDel > 0) {
        XhtmlNode li = ul.li();
        li.tx("Remove " + Utilities.pluralize("code", cDel) + " ");
        li.addChildNodes(liDel.getChildNodes());
      }
      if (cAdd > 0) {
        XhtmlNode li = ul.li();
        li.tx("Add " + Utilities.pluralize("code", cAdd) + " ");
        li.addChildNodes(liAdd.getChildNodes());
      }
    }
    if (rev.getStrength() == BindingStrength.EXTENSIBLE && orig.getStrength() == BindingStrength.EXTENSIBLE) {
      ValueSet vrev = getValueSet(rev.getValueSet(), revision.getValuesets());
      ValueSet vorig = getValueSet(orig.getValueSet(), getPackage(version).getValuesets());
      if (vrev != null && vrev.hasCompose() && vrev.getCompose().getIncludeList().size() == 1 && vrev.getCompose().getIncludeFirstRep().hasSystem() &&
        vorig != null && vorig.hasCompose() && vorig.getCompose().getIncludeList().size() == 1 && vorig.getCompose().getIncludeFirstRep().hasSystem()) {
        if (!vorig.getCompose().getIncludeFirstRep().getSystem().equals(vrev.getCompose().getIncludeFirstRep().getSystem())) {
          ul.li().tx("Change code system for extensibly bound codes from \"" + vorig.getCompose().getIncludeFirstRep().getSystem() + "\" to \"" + vrev.getCompose().getIncludeFirstRep().getSystem() + "\"");
        }
      }
    }

  }

  private boolean canonicalsMatch(String url1, String url2) {

    String rvs = VersionUtilities.removeVersionFromCanonical(url1);
    String ovs = VersionUtilities.removeVersionFromCanonical(url2);

    if (rvs == null && ovs == null) {
      return true;
    } else if (rvs == null) {
      return false;
    } else {
     return rvs.equals(ovs);
    }
  }


  private String getMaxValueSet(ElementDefinitionBindingComponent bnd) {
    return ExtensionUtilities.readStringExtension(bnd, ExtensionDefinitions.EXT_MAX_VALUESET);
  }
  
  private boolean hasMaxValueSet(ElementDefinitionBindingComponent bnd) {
    return bnd.hasExtension(ExtensionDefinitions.EXT_MAX_VALUESET);
  }
  
  private void describeMax(XhtmlNode li, ElementDefinitionBindingComponent orig) {
    String ref = getMaxValueSet(orig);
    if (ref == null) {
      li.code().tx("none");
    } else {
      ValueSet vs = context.fetchResource(ValueSet.class, ref, VersionResolutionRules.defaultRule());
      if (vs == null || !vs.hasWebPath()) {
        li.code().tx(ref);
      } else {
        li.ah(vs.getWebPath()).tx(vs.present());
      }
    }
  }


  private boolean maxValueSetsMatch(ElementDefinitionBindingComponent rev, ElementDefinitionBindingComponent orig) {
    boolean rb = hasMaxValueSet(rev);
    boolean ob = hasMaxValueSet(orig);
    if (!rb && !ob)
      return true;
    if (rb != ob)
      return false;
    String rs = getMaxValueSet(rev);
    String os = getMaxValueSet(orig);
    return rs.equals(os);
  }


  private String describeBinding(ElementDefinition orig) {
    if (hasMaxValueSet(orig.getBinding()))
      return "`" + orig.getBinding().getValueSet() + "` (" + orig.getBinding().getStrength().toCode() + "), max =`" + getMaxValueSet(orig.getBinding()) + "`";
    else
      return "`" + orig.getBinding().getValueSet() + "` (" + orig.getBinding().getStrength().toCode() + ")";
  }

  private void describeBinding(JsonObject element, String name, ElementDefinition orig) {
    JsonObject binding = new JsonObject();
    element.add(name, binding);
    binding.addProperty("reference", orig.getBinding().getValueSet());
    binding.addProperty("strength", orig.getBinding().getStrength().toCode());
    if (hasMaxValueSet(orig.getBinding()))
      binding.addProperty("max", getMaxValueSet(orig.getBinding()));
  }

  private void describeBinding(Document doc, Element element, String name, ElementDefinition orig) {
    Element binding = doc.createElement(name);
    element.appendChild(binding);
    binding.setAttribute("reference", orig.getBinding().getValueSet());
    binding.setAttribute("strength", orig.getBinding().getStrength().toCode());
    if (hasMaxValueSet(orig.getBinding()))
      binding.setAttribute("max", getMaxValueSet(orig.getBinding()));
  }

  private void describeReference(XhtmlNode li, String ref, org.hl7.fhir.model.core.Element ctxt) {
    Resource res = context.fetchResource(Resource.class, ref, ExtensionUtilities.getVersionResolutionRules(ctxt));
    if (res != null && res.hasWebPath()) {
      if (res instanceof CanonicalResource) {
        CanonicalResource cr = (CanonicalResource) res;
        li.ah(res.getWebPath()).tx(cr.present());
      } else {
        li.ah(res.getWebPath()).tx(ref);
      }
    } else {
      li.code().tx(ref);
    }
  }

  private ValueSet getValueSet(String ref, List<ValueSet> expansions) {
    if (ref != null) {
      if (Utilities.isAbsoluteUrl(ref)) {
        ref = VersionUtilities.removeVersionFromCanonical(ref);
        for (ValueSet ve : expansions) {
          if (ref.equals(ve.getUrl()))
            return ve;
        }
      } else if (ref.startsWith("ValueSet/")) {
        ref = ref.substring(9);
        for (ValueSet ve : expansions) {
          if (ve.getId().equals(ref))
            return ve;
        }
      }
    }
    return null;
  }

  private String listCodes(ValueSet vs) {
    if (vs.getExpansion().getContainsList().size() > 15)
      return ">15 codes";
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(" | ");
    for (ValueSetExpansionContainsComponent ce : vs.getExpansion().getContainsList()) {
      if (ce.hasCode())
        b.append(ce.getCode());
    }
    return b.toString();
  }

  private boolean hasBindingToNote(ElementDefinition ed) {
    return ed.hasBinding() &&
      (ed.getBinding().getStrength() == BindingStrength.EXTENSIBLE || ed.getBinding().getStrength() == BindingStrength.REQUIRED || hasMaxValueSet(ed.getBinding())) &&
      ed.getBinding().hasValueSet();
  }

  private String tail(String path) {
    return path.contains(".") ? path.substring(path.lastIndexOf(".") + 1) : path;
  }

  private String head(String path) {
    return path.contains(".") ? path.substring(0, path.lastIndexOf(".")) : path;
  }

  private void analyseTypes(XhtmlNode ul, ElementDefinition rev, ElementDefinition orig) {
    if (rev.getTypeList().size() == 1 && orig.getTypeList().size() == 1) {
      String r = describeType(rev.getTypeList().get(0));
      if (Utilities.noString(r) && Utilities.existsInList(rev.getId(), "Element.id"))
        r = "string";
      if (Utilities.noString(r) && Utilities.existsInList(rev.getId(), "Extension.url"))
        r = "uri";
      String o = describeType(orig.getTypeList().get(0));
      if (r == null && o == null) {
        log.info("null @ {}", rev.getPath());
      } else if (o == null) {
        ul.li().tx("Type set to " + r + " (previously unspecified)");
      } else if (r == null) {
        ul.li().tx("Type " + o + " removed (now unspecified)");
      } else if (r.contains("(") && o.contains("(") && r.startsWith(o.substring(0, o.indexOf("(") + 1))) {
        compareParameters(ul, rev.getTypeList().get(0), orig.getTypeList().get(0));
      } else if (!r.equals(o)) {
        ul.li().tx("Type changed from " + o + " to " + r);
      }
    } else {
      CommaSeparatedStringBuilder removed = new CommaSeparatedStringBuilder();
      CommaSeparatedStringBuilder added = new CommaSeparatedStringBuilder();
      CommaSeparatedStringBuilder retargetted = new CommaSeparatedStringBuilder();
      for (TypeRefComponent tr : orig.getTypeList()) {
        if (!hasType(rev.getTypeList(), tr))
          removed.append(describeType(tr));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        if (!hasType(orig.getTypeList(), tr) && !isAbstractType(tr.getWorkingCode()))
          added.append(describeType(tr));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        TypeRefComponent tm = getType(rev.getTypeList(), tr);
        if (tm != null) {
          compareParameters(ul, tr, tm);
        }
      }
      if (added.length() > 0)
        ul.li().tx("Add " + Utilities.pluralize("Type", added.count()) + " " + added);
      if (removed.length() > 0)
        ul.li().tx("Remove " + Utilities.pluralize("Type", removed.count()) + " " + removed);
      if (retargetted.length() > 0)
        ul.li().tx(retargetted.toString());
    }
  }

  private void compareParameters(XhtmlNode ul, TypeRefComponent tr, TypeRefComponent tm) {
    List<String> added = new ArrayList<>();
    List<String> removed = new ArrayList<>();

    for (CanonicalType p : tr.getTargetProfileList()) {
      if (!hasParam(tm, p.asStringValue())) {
        added.add(trimNS(p.asStringValue()));
      }
    }

    for (CanonicalType p : tm.getTargetProfileList()) {
      if (!hasParam(tr, p.asStringValue())) {
        removed.add(trimNS(p.asStringValue()));
      }
    }

    if (!added.isEmpty())
      ul.li().tx("Type " + tr.getWorkingCode() + ": Added Target " + Utilities.pluralize("Type", added.size()) + " " + csv(added));
    if (!removed.isEmpty())
      ul.li().tx("Type " + tr.getWorkingCode() + ": Removed Target " + Utilities.pluralize("Type", removed.size()) + " " + csv(removed));
  }

  private String trimNS(String v) {
    if (v.startsWith("http://hl7.org/fhir/StructureDefinition/"))
      return v.substring(40);
    return v;
  }

  private String csv(List<String> list) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (String s : list)
      b.append(s);
    return b.toString();
  }

  private boolean hasParam(TypeRefComponent tm, String s) {
    for (CanonicalType t : tm.getTargetProfileList())
      if (s.equals(t.asStringValue()))
        return true;
    return false;
  }

  private boolean isAbstractType(String code) {
    return Utilities.existsInList(code, "Element", "BackboneElement");
  }

  private boolean hasType(List<TypeRefComponent> types, TypeRefComponent tr) {
    for (TypeRefComponent t : types) {
      if (t.getWorkingCode().equals(tr.getWorkingCode())) {
        if ((!t.hasProfile() && !tr.hasProfile())) {
          return true;
        }
        boolean found = true;
        for (CanonicalType t1 : tr.getProfileList()) {
          boolean ok = false;
          for (CanonicalType t2 : t.getProfileList()) {
            ok = ok || t2.getValue().equals(t1.getValue());
          }
          found = found && ok;
        }
        return found;
      }
    }
    return false;
  }

  private TypeRefComponent getType(List<TypeRefComponent> types, TypeRefComponent tr) {
    for (TypeRefComponent t : types) {
      if (t.getWorkingCode().equals(tr.getWorkingCode())) {
        return t;
      }
    }
    return null;
  }

  private String describeType(TypeRefComponent tr) {
    if (!tr.hasProfile() && !tr.hasTargetProfile())
      return tr.getWorkingCode();
    else if (Utilities.existsInList(tr.getWorkingCode(), "Reference", "canonical")) {
      StringBuilder b = new StringBuilder(tr.getWorkingCode());
      b.append("(");
      boolean first = true;
      for (UriType u : tr.getTargetProfileList()) {
        if (first)
          first = false;
        else
          b.append(" | ");
        if (u.getValue().startsWith("http://hl7.org/fhir/StructureDefinition/"))
          b.append(u.getValue().substring(40));
        else
          b.append(u.getValue());
      }
      b.append(")");
      return b.toString();
    } else {
      StringBuilder b = new StringBuilder(tr.getWorkingCode());
      if (tr.getProfileList().size() > 0) {
        b.append("(");
        boolean first = true;
        for (UriType u : tr.getProfileList()) {
          if (first)
            first = false;
          else
            b.append(" | ");
          b.append(u.getValue());
        }
        b.append(")");
      }
      return b.toString();
    }
  }

  public void saveR4AsR5(ZipGenerator zip, FhirFormat fmt, CompareFhirVersion version) throws IOException {
    SpecPackage src = getPackage(version);
    for (StructureDefinition t : src.getTypes().values())
      saveResource(zip, t, fmt);
    for (StructureDefinition t : src.getResources().values())
      saveResource(zip, t, fmt);
    for (StructureDefinition t : src.getProfiles().values())
      saveResource(zip, t, fmt);
    for (StructureDefinition t : src.getExtensions().values())
      saveResource(zip, t, fmt);
    for (ValueSet t : src.getValuesets())
      saveResource(zip, t, fmt);
    for (ValueSet t : src.getExpansions())
      saveResource(zip, t, fmt);
  }

  private void saveResource(ZipGenerator zip, Resource t, FhirFormat fmt) throws IOException {
    ByteArrayOutputStream bs = new ByteArrayOutputStream();
    if (fmt == FhirFormat.JSON)
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(bs, t);
    else
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(bs, t);
    zip.addBytes(t.fhirType() + "-" + t.getId() + "." + fmt.getExtension(), bs.toByteArray(), true);
  }

  private void compareJson(JsonObject type, StructureDefinition orig, StructureDefinition rev, CompareFhirVersion version) {
    JsonObject elements = new JsonObject();
    // first, we must match revision elements to old elements
    boolean changed = false;
    if (!orig.getName().equals(rev.getName())) {
      changed = true;
      type.addProperty("old-name", orig.getName());
    }
    var verMapPrefix = getRuleVersionMapPrefix(rev, version);
    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = getMatchingElement(verMapPrefix, rev.getName(), orig.getDifferential().getElementList(), ed);
      if (oed != null) {
        ed.setUserData(UserDataNames.comparison_match, oed);
        oed.setUserData(UserDataNames.comparison_match, ed);
      }
    }

    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = (ElementDefinition) ed.getUserData("match");
      if (oed == null) {
        changed = true;
        JsonObject element = new JsonObject();
        elements.add(ed.getPath(), element);
        element.addProperty("status", "new");
      } else
        changed = compareElementJson(elements, ed, oed, version) || changed;
    }

    List<String> dels = new ArrayList<String>();

    for (ElementDefinition ed : orig.getDifferential().getElementList()) {
      if (ed.getUserData("match") == null) {
        changed = true;
        boolean marked = false;
        for (String s : dels)
          if (ed.getPath().startsWith(s + "."))
            marked = true;
        if (!marked) {
          dels.add(ed.getPath());
          JsonObject element = new JsonObject();
          elements.add(ed.getPath(), element);
          element.addProperty("status", "deleted");
        }
      }
    }

    if (elements.entrySet().size() > 0)
      type.add("elements", elements);

    if (changed)
      type.addProperty("status", "changed");
    else
      type.addProperty("status", "no-change");

    for (ElementDefinition ed : rev.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);
    for (ElementDefinition ed : orig.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);

  }

  private void compareXml(Document doc, Element type, StructureDefinition orig, StructureDefinition rev, CompareFhirVersion version) {
    // first, we must match revision elements to old elements
    boolean changed = false;
    if (!orig.getName().equals(rev.getName())) {
      changed = true;
      type.setAttribute("old-name", orig.getName());
    }
    var verMapPrefix = getRuleVersionMapPrefix(rev, version);
    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = getMatchingElement(verMapPrefix, rev.getName(), orig.getDifferential().getElementList(), ed);
      if (oed != null) {
        ed.setUserData(UserDataNames.comparison_match, oed);
        oed.setUserData(UserDataNames.comparison_match, ed);
      }
    }

    for (ElementDefinition ed : rev.getDifferential().getElementList()) {
      ElementDefinition oed = (ElementDefinition) ed.getUserData("match");
      if (oed == null) {
        changed = true;
        Element element = doc.createElement("element");
        element.setAttribute("path", ed.getPath());
        type.appendChild(element);
        element.setAttribute("status", "new");
      } else
        changed = compareElementXml(doc, type, ed, oed, version) || changed;
    }

    List<String> dels = new ArrayList<String>();

    for (ElementDefinition ed : orig.getDifferential().getElementList()) {
      if (ed.getUserData("match") == null) {
        changed = true;
        boolean marked = false;
        for (String s : dels)
          if (ed.getPath().startsWith(s + "."))
            marked = true;
        if (!marked) {
          dels.add(ed.getPath());
          Element element = doc.createElement("element");
          element.setAttribute("path", ed.getPath());
          type.appendChild(element);
          element.setAttribute("status", "deleted");
        }
      }
    }

    if (changed)
      type.setAttribute("status", "changed");
    else
      type.setAttribute("status", "no-change");

    for (ElementDefinition ed : rev.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);
    for (ElementDefinition ed : orig.getDifferential().getElementList())
      ed.clearUserData(UserDataNames.comparison_match);

  }

  private boolean compareElementJson(JsonObject elements, ElementDefinition rev, ElementDefinition orig, CompareFhirVersion version) {
    JsonObject element = new JsonObject();

    String rn = tail(rev.getPath());
    String on = tail(orig.getPath());

    if (!rn.equals(on) && rev.getPath().contains("."))
      element.addProperty("old-name", on);

    if (rev.getMin() != orig.getMin()) {
      element.addProperty("old-min", orig.getMin());
      element.addProperty("new-min", rev.getMin());
    }

    if (!rev.getMax().equals(orig.getMax())) {
      element.addProperty("old-max", orig.getMax());
      element.addProperty("new-max", rev.getMax());
    }

    analyseTypes(element, rev, orig);

    if (hasBindingToNote(rev) || hasBindingToNote(orig)) {
      compareBindings(element, rev, orig, version);
    }

    if (rev.hasDefaultValue() || orig.hasDefaultValue()) {
      boolean changed = true;
      if (!rev.hasDefaultValue())
        element.addProperty("default", "removed");
      else if (!orig.hasDefaultValue())
        element.addProperty("default", "added");
      else {
        String s1 = describeValue(orig.getDefaultValue());
        String s2 = describeValue(rev.getDefaultValue());
        if (!s1.equals(s2))
          element.addProperty("default", "changed");
        else
          changed = false;
      }
      if (changed) {
        if (orig.hasDefaultValue())
          element.addProperty("old-default", describeValue(orig.getDefaultValue()));
        if (rev.hasDefaultValue())
          element.addProperty("new-default", describeValue(rev.getDefaultValue()));
      }
    }

    if (rev.getIsModifier() != orig.getIsModifier()) {
      if (rev.getIsModifier())
        element.addProperty("modifier", "added");
      else
        element.addProperty("modifier", "removed");
    }

    if (element.entrySet().isEmpty())
      return false;
    else {
      elements.add(rev.getPath(), element);
      return true;
    }
  }

  private boolean compareElementXml(Document doc, Element type, ElementDefinition rev, ElementDefinition orig, CompareFhirVersion version) {
    Element element = doc.createElement("element");

    String rn = tail(rev.getPath());
    String on = tail(orig.getPath());

    if (!rn.equals(on) && rev.getPath().contains("."))
      element.setAttribute("old-name", on);

    if (rev.getMin() != orig.getMin()) {
      element.setAttribute("old-min", Integer.toString(orig.getMin()));
      element.setAttribute("new-min", Integer.toString(rev.getMin()));
    }

    if (!rev.getMax().equals(orig.getMax())) {
      element.setAttribute("old-max", orig.getMax());
      element.setAttribute("new-max", rev.getMax());
    }

    analyseTypes(doc, element, rev, orig);

    if (hasBindingToNote(rev) || hasBindingToNote(orig)) {
      compareBindings(doc, element, rev, orig, version);
    }

    if (rev.hasDefaultValue() || orig.hasDefaultValue()) {
      boolean changed = true;
      if (!rev.hasDefaultValue())
        element.setAttribute("default", "removed");
      else if (!orig.hasDefaultValue())
        element.setAttribute("default", "added");
      else {
        String s1 = describeValue(orig.getDefaultValue());
        String s2 = describeValue(rev.getDefaultValue());
        if (!s1.equals(s2))
          element.setAttribute("default", "changed");
        else
          changed = false;
      }
      if (changed) {
        if (orig.hasDefaultValue())
          element.setAttribute("old-default", describeValue(orig.getDefaultValue()));
        if (rev.hasDefaultValue())
          element.setAttribute("new-default", describeValue(rev.getDefaultValue()));
      }
    }

    if (rev.getIsModifier() != orig.getIsModifier()) {
      if (rev.getIsModifier())
        element.setAttribute("modifier", "added");
      else
        element.setAttribute("modifier", "removed");
    }

    if (element.getAttributes().getLength() == 0 && element.getChildNodes().getLength() == 0)
      return false;
    else {
      element.setAttribute("path", rev.getPath());
      type.appendChild(element);
      return true;
    }
  }

  private void analyseTypes(JsonObject element, ElementDefinition rev, ElementDefinition orig) {
    JsonArray oa = new JsonArray();
    JsonArray ra = new JsonArray();

    if (rev.getTypeList().size() == 1 && orig.getTypeList().size() == 1) {
      String r = describeType(rev.getTypeList().get(0));
      if (Utilities.noString(r) && Utilities.existsInList(rev.getId(), "Element.id", "Extension.url"))
        r = "string";
      String o = describeType(orig.getTypeList().get(0));
      if (Utilities.noString(o) && Utilities.existsInList(orig.getId(), "Element.id", "Extension.url"))
        o = "string";
      if (!o.equals(r)) {
        oa.add(new JsonPrimitive(o));
        ra.add(new JsonPrimitive(r));
      }
    } else {
      for (TypeRefComponent tr : orig.getTypeList()) {
        if (!hasType(rev.getTypeList(), tr))
          oa.add(new JsonPrimitive(describeType(tr)));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        if (!hasType(orig.getTypeList(), tr) && !isAbstractType(tr.getWorkingCode()))
          ra.add(new JsonPrimitive(describeType(tr)));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        TypeRefComponent tm = getType(rev.getTypeList(), tr);
        if (tm != null) {
          compareParameters(element, tr, tm);
        }
      }

    }
    if (oa.size() > 0)
      element.add("removed-types", oa);
    if (ra.size() > 0)
      element.add("added-types", ra);
  }

  private void compareParameters(JsonObject element, TypeRefComponent tr, TypeRefComponent tm) {
    JsonArray added = new JsonArray();
    JsonArray removed = new JsonArray();

    for (CanonicalType p : tr.getTargetProfileList()) {
      if (!hasParam(tm, p.asStringValue())) {
        added.add(new JsonPrimitive(p.asStringValue()));
      }
    }

    for (CanonicalType p : tm.getTargetProfileList()) {
      if (!hasParam(tr, p.asStringValue())) {
        removed.add(new JsonPrimitive(p.asStringValue()));
      }
    }

    if (added.size() > 0)
      element.add(tr.getWorkingCode() + "-target-added", added);
    if (removed.size() > 0)
      element.add(tr.getWorkingCode() + "-target-removed", removed);
  }

  private void analyseTypes(Document doc, Element element, ElementDefinition rev, ElementDefinition orig) {
    if (rev.getTypeList().size() == 1 && orig.getTypeList().size() == 1) {
      String r = describeType(rev.getTypeList().get(0));
      if (Utilities.noString(r) && Utilities.existsInList(rev.getId(), "Element.id", "Extension.url"))
        r = "string";
      String o = describeType(orig.getTypeList().get(0));
      if (Utilities.noString(o) && Utilities.existsInList(orig.getId(), "Element.id", "Extension.url"))
        o = "string";
      if (!o.equals(r)) {
        element.appendChild(makeElementWithAttribute(doc, "removed-type", "name", o));
        element.appendChild(makeElementWithAttribute(doc, "added-type", "name", r));
      }
    } else {
      for (TypeRefComponent tr : orig.getTypeList()) {
        if (!hasType(rev.getTypeList(), tr))
          element.appendChild(makeElementWithAttribute(doc, "removed-type", "name", describeType(tr)));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        if (!hasType(orig.getTypeList(), tr) && !isAbstractType(tr.getWorkingCode()))
          element.appendChild(makeElementWithAttribute(doc, "added-type", "name", describeType(tr)));
      }
      for (TypeRefComponent tr : rev.getTypeList()) {
        TypeRefComponent tm = getType(rev.getTypeList(), tr);
        if (tm != null) {
          compareParameters(doc, element, tr, tm);
        }
      }
    }
  }

  private void compareParameters(Document doc, Element element, TypeRefComponent tr, TypeRefComponent tm) {

    for (CanonicalType p : tr.getTargetProfileList()) {
      if (!hasParam(tm, p.asStringValue())) {
        element.appendChild(makeElementWithAttribute(doc, tr.getWorkingCode() + "-target-added", "name", p.asStringValue()));
      }
    }

    for (CanonicalType p : tm.getTargetProfileList()) {
      if (!hasParam(tr, p.asStringValue())) {
        element.appendChild(makeElementWithAttribute(doc, tr.getWorkingCode() + "-target-removed", "name", p.asStringValue()));
      }
    }
  }

  private Node makeElementWithAttribute(Document doc, String name, String aname, String content) {
    Element e = doc.createElement(name);
    e.setAttribute(aname, content);
    return e;
  }

  private void compareBindings(JsonObject element, ElementDefinition rev, ElementDefinition orig, CompareFhirVersion version) {
    if (!hasBindingToNote(rev)) {
      element.addProperty("binding-status", "removed");
      describeBinding(element, "old-binding", orig);
    } else if (!hasBindingToNote(orig)) {
      element.addProperty("binding-status", "added");
      describeBinding(element, "new-binding", rev);
    } else if (compareBindings(element, rev.getBinding(), orig.getBinding(), version, !rev.typeSummary().equals("code"))) {
      element.addProperty("binding-status", "changed");
      describeBinding(element, "old-binding", orig);
      describeBinding(element, "new-binding", rev);
    }
  }

  private boolean compareBindings(JsonObject element, ElementDefinitionBindingComponent rev, ElementDefinitionBindingComponent orig, CompareFhirVersion version, boolean systemMatters) {
    boolean res = false;
    if (rev.getStrength() != orig.getStrength()) {
      element.addProperty("binding-strength-changed", true);
      res = true;
    }
    if (!Base.compareDeep(rev.getValueSet(), orig.getValueSet(), false)) {
      element.addProperty("binding-valueset-changed", true);
      res = true;
    }
    if (!maxValueSetsMatch(rev, orig)) {
      element.addProperty("max-valueset-changed", true);
      res = true;
    }

    if (rev.getStrength() == BindingStrength.REQUIRED && orig.getStrength() == BindingStrength.REQUIRED) {
      JsonArray oa = new JsonArray();
      JsonArray ra = new JsonArray();
      ValueSet vrev = getValueSet(rev.getValueSet(), revision.getExpansions());
      ValueSet vorig = getValueSet(rev.getValueSet(), getPackage(version).getExpansions());
      if (vrev != null && vorig != null) {
        for (ValueSetExpansionContainsComponent cc : vorig.getExpansion().getContainsList()) {
          if (!hasCode(vrev, cc, systemMatters))
            oa.add(new JsonPrimitive(cc.getCode()));
        }
        for (ValueSetExpansionContainsComponent cc : vrev.getExpansion().getContainsList()) {
          if (!hasCode(vorig, cc, systemMatters))
            ra.add(new JsonPrimitive(cc.getCode()));
        }
      }
      if (oa.size() > 0 || ra.size() > 0) {
        element.addProperty("binding-codes-changed", true);
        res = true;
      }
      if (oa.size() > 0)
        element.add("removed-codes", oa);
      if (ra.size() > 0)
        element.add("added-codes", ra);
    }
    return res;
  }

  private boolean hasCode(ValueSet vs, ValueSetExpansionContainsComponent cc, boolean systemMatters) {
    return hasCode(vs.getExpansion().getContainsList(), cc, systemMatters);
  }

  private boolean hasCode(List<ValueSetExpansionContainsComponent> list, ValueSetExpansionContainsComponent cc, boolean systemMatters) {
    for (ValueSetExpansionContainsComponent ct : list) {
      if ((!systemMatters || ct.getSystem().equals(cc.getSystem())) && ct.hasCode() && ct.getCode().equals(cc.getCode()))
        return true;
      if (ct.hasContains() && hasCode(ct.getContainsList(), cc, systemMatters))
        return true;
    }
    return false;
  }

  private int addChangedCodes(List<ValueSetExpansionContainsComponent> source, ValueSet target, boolean systemMatters, XhtmlNode li) {
    int count = 0;
    for (ValueSetExpansionContainsComponent cc : source) {
      if (cc.hasCode() && !hasCode(target, cc, systemMatters)) {
        li.sep(", ");
        li.code().tx(cc.getCode());
        count++;
      }
      if (cc.hasContains()) {
        count += addChangedCodes(cc.getContainsList(), target, systemMatters, li);
      }
    }
    return count;
  }

  private boolean addChangedCodes(Document doc, Element element, String elementName, List<ValueSetExpansionContainsComponent> source, ValueSet target, boolean systemMatters) {
    boolean changed = false;
    for (ValueSetExpansionContainsComponent cc : source) {
      if (cc.hasCode() && !hasCode(target, cc, systemMatters)) {
        element.appendChild(makeElementWithAttribute(doc, elementName, "code", cc.getCode()));
        changed = true;
      }
      if (cc.hasContains()) {
        changed = addChangedCodes(doc, element, elementName, cc.getContainsList(), target, systemMatters) || changed;
      }
    }
    return changed;
  }

  private void compareBindings(Document doc, Element element, ElementDefinition rev, ElementDefinition orig, CompareFhirVersion version) {
    if (!hasBindingToNote(rev)) {
      element.setAttribute("binding-status", "removed");
      describeBinding(doc, element, "old-binding", orig);
    } else if (!hasBindingToNote(orig)) {
      element.setAttribute("binding-status", "added");
      describeBinding(doc, element, "new-binding", rev);
    } else if (compareBindings(doc, element, rev.getBinding(), orig.getBinding(), version, !rev.typeSummary().equals("code"))) {
      element.setAttribute("binding-status", "changed");
      describeBinding(doc, element, "old-binding", orig);
      describeBinding(doc, element, "new-binding", rev);
    }
  }

  private boolean compareBindings(Document doc, Element element, ElementDefinitionBindingComponent rev, ElementDefinitionBindingComponent orig, CompareFhirVersion version, boolean systemMatters) {
    boolean res = false;
    if (rev.getStrength() != orig.getStrength()) {
      element.setAttribute("binding-strength-changed", "true");
      res = true;
    }
    if (!Base.compareDeep(rev.getValueSet(), orig.getValueSet(), false)) {
      element.setAttribute("binding-valueset-changed", "true");
      res = true;
    }
    if (!maxValueSetsMatch(rev, orig)) {
      element.setAttribute("max-valueset-changed", "true");
      res = true;
    }
    if (rev.getStrength() == BindingStrength.REQUIRED && orig.getStrength() == BindingStrength.REQUIRED) {
      ValueSet vrev = getValueSet(rev.getValueSet(), revision.getExpansions());
      ValueSet vorig = getValueSet(rev.getValueSet(), getPackage(version).getExpansions());
      boolean changed = false;
      if (vrev != null && vorig != null) {
        changed = addChangedCodes(doc, element, "removed-code", vorig.getExpansion().getContainsList(), vrev, systemMatters) || changed;
        changed = addChangedCodes(doc, element, "added-code", vrev.getExpansion().getContainsList(), vorig, systemMatters) || changed;
      }
      if (changed) {
        element.setAttribute("binding-codes-changed", "true");
        res = true;
      }
    }
    return res;
  }
}