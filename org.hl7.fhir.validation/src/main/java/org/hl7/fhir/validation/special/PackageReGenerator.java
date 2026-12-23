package org.hl7.fhir.validation.special;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.convertors.txClient.TerminologyClientFactory;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementDocumentComponent;
import org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementRestComponent;
import org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementRestResourceComponent;
import org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementRestResourceOperationComponent;
import org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementRestResourceSearchParamComponent;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingAdditionalComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.OperationDefinition.OperationDefinitionParameterComponent;
import org.hl7.fhir.model.core.SearchParameter.SearchParameterComponentComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.r5.utils.NPMPackageGenerator;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.IgLoader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Given a package id, and an expansion parameters, 
 * get a list of all the value sets in the package, optionally with expansions. 
 * Parameters:
 *
 * - scope: this ig | all igs | all igs + core
 * - expansions: true | false
 * - output type: folder | zip | tgz
 */
@Slf4j
public class PackageReGenerator {

  public static class TerminologyResourceEntry {
    public ValueSet valueSet;
    public Set<String> sources = new HashSet<>();
    public String error;
  }

  // public static void main(String[] args) throws Exception {

    // new PackageReGenerator()
      // .addPackage("hl7.fhir.us.davinci-alerts")
      // .setJson(true)
      // .setOutputType(ExpansionPackageGeneratorOutputType.TGZ)
      // .setOutput("/Users/grahamegrieve/temp/vs-output.tgz")
      // .generateExpansionPackage();
  // }

  public enum ExpansionPackageGeneratorOutputType {
    FOLDER, ZIP, TGZ
  }

  public enum ExpansionPackageGeneratorScope {
    IG_ONLY, ALL_IGS, EVERYTHING
  }

  private boolean includeConformsTo;
  private List<String> packages = new ArrayList<String>();
  private Parameters expansionParameters = new Parameters();
  private ExpansionPackageGeneratorScope scope = ExpansionPackageGeneratorScope.EVERYTHING;
  private String output;
  private ExpansionPackageGeneratorOutputType outputType;
  private boolean hierarchical;
  private boolean json;
  private IWorkerContext context;
  private String npmId;
  private List<String> ignoreList = new ArrayList<>();
  private FHIRPathEngine pathEngine;
  private List<CanonicalResource> includeList = new ArrayList<>();
  @Getter @Setter private boolean verbose = true;
  private int fileUniquenessCounter = 0;

  public PackageReGenerator() {
    super();
  }

  public PackageReGenerator setIncludeConformsTo(boolean includeConformsTo) {
    this.includeConformsTo = includeConformsTo;
    return this;
  }


  public PackageReGenerator setIgnoreList(List<String> ignoreList) {
    this.ignoreList = ignoreList;
    return this;
  }

  public PackageReGenerator setIncludeList(List<CanonicalResource> includeList) {
    this.includeList = includeList;
    return this;
  }


  public PackageReGenerator addPackage(String packageId) {
    addPackages(List.of(packageId));
    return this;
  }

  public PackageReGenerator addPackages(List<String> packageIds) {
    packages.addAll(packageIds);
    return this;
  }

  public Parameters getExpansionParameters() {
    return expansionParameters;
  }

  public PackageReGenerator setExpansionParameters(Parameters expansionParameters) {
    this.expansionParameters = expansionParameters;
    return this;
  }

  public ExpansionPackageGeneratorScope getScope() {
    return scope;
  }

  public PackageReGenerator setScope(ExpansionPackageGeneratorScope scope) {
    this.scope = scope;
    return this;
  }

  public String getOutput() {
    return output;
  }

  public PackageReGenerator setOutput(String output) {
    this.output = output;
    return this;
  }

  public ExpansionPackageGeneratorOutputType getOutputType() {
    return outputType;
  }

  public PackageReGenerator setOutputType(ExpansionPackageGeneratorOutputType outputType) {
    this.outputType = outputType;
    return this;
  }

  public boolean isHierarchical() {
    return hierarchical;
  }

  public PackageReGenerator setHierarchical(boolean hierarchical) {
    this.hierarchical = hierarchical;
    return this;
  }

  public boolean isJson() {
    return json;
  }

  public PackageReGenerator setJson(boolean json) {
    this.json = json;
    return this;
  }


  public IWorkerContext getContext() {
    return context;
  }

  public PackageReGenerator setContext(IWorkerContext context) {
    this.context = context;
    return this;
  }


  public String getNpmId() {
    return npmId;
  }

  public PackageReGenerator setNpmId(String npmId) {
    this.npmId = npmId;
    return this;
  }


  private ContextUtilities cu;

  private Set<String> sourcePackages = new HashSet<>();
  private Map<String, TerminologyResourceEntry> entries = new HashMap<>();
  private Set<String> modeParams;
  @Getter
  private List<CanonicalResource> resources = new ArrayList<>();
  private Set<String> set = new HashSet<>();

  public void generateCombinedPackage(NpmPackage source) throws IOException {

    pathEngine = new FHIRPathEngine(context);
    if (cu == null) {
      cu = new ContextUtilities(context);
    }
    List<NpmPackage> list = new ArrayList<>();
    list.add(source);
    generateExpansionPackageInner(list);
  }

  public void generateExpansionPackage() throws IOException {
    var list = load();
    generateExpansionPackageInner(list);
  }

  public void generateExpansionPackageInner(List<NpmPackage> list) throws IOException {
    if (output == null) {
      throw new Error("No output");
    }

    for (NpmPackage npm : list) {
      if (modeParams.contains("api")) {
        if (verbose) log.info("Processing CapabilityStatements");
        for (String res : npm.listResources("CapabilityStatement")) {
          CapabilityStatement cs = (CapabilityStatement) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          cs.setSourcePackage(new PackageInformation(npm));
          processResource(cs);
        }
        if (verbose) log.info("Processing OperationDefinitions");
        for (String res : npm.listResources("OperationDefinition")) {
          OperationDefinition op = (OperationDefinition) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          op.setSourcePackage(new PackageInformation(npm));
          processResource(op);
        }
        if (verbose) log.info("Processing SearchParameters");
        for (String res : npm.listResources("SearchParameter")) {
          SearchParameter sp = (SearchParameter) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          sp.setSourcePackage(new PackageInformation(npm));
          processResource(sp);
        }
      }
      if (modeParams.contains("tx")) {
        if (verbose) log.info("Processing CodeSystems");
        for (String res : npm.listResources("CodeSystem")) {
          CodeSystem cs = (CodeSystem) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          cs.setSourcePackage(new PackageInformation(npm));
          processResource(cs);
        }
        if (verbose) log.info("Processing ValueSets");
        for (String res : npm.listResources("ValueSet")) {
          ValueSet vs = (ValueSet) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          vs.setSourcePackage(new PackageInformation(npm));
          processResource(vs);
        }
        if (verbose) log.info("Processing NamingSystems");
        for (String res : npm.listResources("NamingSystem")) {
          NamingSystem ns = (NamingSystem) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          ns.setSourcePackage(new PackageInformation(npm));
          processResource(ns);
        }
      }
      if (modeParams.contains("cnt")) {
        if (verbose) log.info("Processing StructureDefinitions");
        for (String res : npm.listResources("StructureDefinition")) {
          StructureDefinition sd = (StructureDefinition) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
          sd.setSourcePackage(new PackageInformation(npm));
          processResource(sd);
        }
      }
      if (verbose) log.info("Processing Bindings");
      for (String res : npm.listResources("StructureDefinition")) {
        StructureDefinition sd = (StructureDefinition) new JsonParser(context.getModelContext()).parse(npm.loadResource(res));
        processSD(sd, npm.id());
      }

      for (CanonicalResource res : includeList) {
        processResource(res);
      }
      if (modeParams.contains("expansions")) {
        if (verbose) log.info("Generating Expansions");
        for (String n : Utilities.sorted(entries.keySet())) {
          TerminologyResourceEntry e = entries.get(n);
          try {
            if (verbose) log.info("Generating Expansion for "+n+" ... ");
            ValueSetExpansionOutcome exp = context.expandVS(e.valueSet, true, hierarchical);
            ValueSet vs = e.valueSet.copy(Base.COPY_DATA); // it's frozen
            if (exp.isOk()) {
              vs.setExpansion(exp.getValueset().getExpansion().copy(Base.COPY_DATA));
              e.valueSet = vs;
              if (verbose) log.info("Generated Expansion for "+n);
            } else {
              vs.setExpansion(null);
              e.valueSet = vs;
              e.error = exp.getError();
              log.warn("Expanding "+e.valueSet.getVersionedUrl()+": "+exp.getError());
            }
          } catch (Exception ex) {
            log.warn("Error= "+ex.getMessage());
            e.error = ex.getMessage();
          }
        }
        // Merge expanded ValueSets into the resources list, replacing any existing copies
        for (TerminologyResourceEntry e : entries.values()) {
          resources.removeIf(r -> r instanceof ValueSet && r.getVersionedUrl().equals(e.valueSet.getVersionedUrl()));
          resources.add(e.valueSet);
        }
      }
    }

    switch (outputType) {
      case FOLDER:
        produceFolder();
        break;
      case TGZ:
        producePackage();
        break;
      case ZIP:
        produceZip();
        break;
      default:
        break;
    }
    log.info("Done");
  }

  private void processResource(CanonicalResource res) {
    if (res == null)
      return;
    if(ignoreList.contains(res.getUrl()))
      return;

    if (set.contains(res.getVersionedUrl())) {
      return;
    }
    set.add(res.getVersionedUrl());

    if (scope == ExpansionPackageGeneratorScope.EVERYTHING || !isCore(res.getSourcePackage())) {
      resources.add(res);
      if (res.hasSourcePackage()) {
        sourcePackages.add(res.getSourcePackage().getVID());
      }
      if (modeParams.contains("pin")) {
        processBase(res, res, res.fhirType());
      }
      if (scope != ExpansionPackageGeneratorScope.IG_ONLY) {
        chaseDependencies(res);
      }
    }
  }

  private boolean isCore(PackageInformation spi) {
    if (spi == null) {
      return true;
    }
    String pi = spi.getId();
    if (VersionUtilities.isCorePackage(pi)) {
      return true;
    }
    return Utilities.existsInList(pi, "hl7.terminology");
  }

  private void chaseDependencies(CanonicalResource res) {
    if (res instanceof CodeSystem) {
      chaseDependenciesCS((CodeSystem) res);
    }
    if (res instanceof ValueSet) {
      chaseDependenciesVS((ValueSet) res);
    }
    if (res instanceof StructureDefinition) {
      chaseDependenciesSD((StructureDefinition) res);
    }

    if (res instanceof CapabilityStatement) {
      chaseDependenciesCS((CapabilityStatement) res);
    }
    if (res instanceof OperationDefinition) {
      chaseDependenciesOD((OperationDefinition) res);
    }
    if (res instanceof SearchParameter) {
      chaseDependenciesSP((SearchParameter) res);
    }
  }

  private void chaseDependenciesCS(CodeSystem cs) {
    if (cs.hasSupplements()) {
      processResource(context.fetchResource(CodeSystem.class, cs.getSupplements(), ExtensionUtilities.getVersionResolutionRules(cs.getSupplementsElement())));
    }
    List<CodeSystem> supplements = (List<CodeSystem>) cs.getUserData(UserDataNames.CS_SUPPLEMENT_LIST);
    if (supplements != null) {
      for (CodeSystem sup : supplements) {
        processResource(sup);
      }
    }
  }

  private void chaseDependenciesVS(ValueSet vs) {
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      chaseDependenciesVS(inc, vs);
    }
    for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
      chaseDependenciesVS(inc, vs);
    }
  }

  private void chaseDependenciesVS(ConceptSetComponent inc, ValueSet vs) {
    for (CanonicalType c : inc.getValueSetList()) {
      processResource(context.fetchResource(ValueSet.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
    }
    processResource(context.fetchSupplementedCodeSystem(inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), inc.getVersion(), null, vs));
  }

  private void chaseDependenciesSD(StructureDefinition sd) {
    if (sd.hasBaseDefinition()) {
      processResource(context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement())));
    }
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (ed.getBinding().hasValueSet()) {
        processResource(context.fetchResource(ValueSet.class, ed.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(ed.getBinding().getValueSetElement())));
        for (ElementDefinitionBindingAdditionalComponent adb : ed.getBinding().getAdditionalList()) {
          processResource(context.fetchResource(ValueSet.class, adb.getValueSet(), ExtensionUtilities.getVersionResolutionRules(adb.getValueSetElement())));
        }
      }
      for (TypeRefComponent tr : ed.getTypeList()) {
        if (Utilities.isAbsoluteUrl(tr.getCode())) {
          processResource(context.fetchResource(StructureDefinition.class, tr.getCode(), ExtensionUtilities.getVersionResolutionRules(tr.getCodeElement())));
        }
        for (CanonicalType c : tr.getProfileList()) {
          processResource((CanonicalResource) context.fetchResource(Resource.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
        }
        for (CanonicalType c : tr.getTargetProfileList()) {
          processResource((CanonicalResource) context.fetchResource(Resource.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
        }
      }
      if (includeConformsTo) {
        for (ElementDefinition.ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
          pathEngine.setAllowUknownFunctions(true);
          if (inv.hasExpression()) {
            try {
              ExpressionNode node = pathEngine.parse(inv.getExpression());
              processExpression(node);
            } catch (Exception e) {
              log.error("Error in FHIRPath expression: "+inv.getExpression()+" ("+e.getMessage()+")");
            }
          }
          pathEngine.setAllowUknownFunctions(false);
        }
      }
    }
  }

  private void processExpression(ExpressionNode node) {
    if (node != null) {
      if (node.getFunction() == ExpressionNode.Function.ConformsTo || node.getFunction() == ExpressionNode.Function.MemberOf) {
        Base c = getConstantParam(node);
        if (c != null) {
          processResource((CanonicalResource) context.fetchResource(Resource.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRulesBase(c)));
        }
      }
      processExpression(node.getInner());
      processExpression(node.getGroup());
      processExpression(node.getOpNext());
      if(node.getParameters() != null) {
        for (ExpressionNode p : node.getParameters()) {
          processExpression(p);
        }
      }
    }
  }

  private Base getConstantParam(ExpressionNode node) {
    if (!node.getParameters().isEmpty()) {
      List<Base> list = pathEngine.evaluate(null, node.getParameters().get(0));
      return list.isEmpty() ? null : list.get(0);
    }
    return null;
  }

  private void chaseDependenciesCS(CapabilityStatement cs) {
    for (CanonicalType c : cs.getInstantiatesList()) {
      processResource(context.fetchResource(CapabilityStatement.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
    }
    for (CanonicalType c : cs.getImportsList()) {
      processResource(context.fetchResource(CapabilityStatement.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
    }
    for (CanonicalType c : cs.getImplementationGuideList()) {
      processResource(context.fetchResource(CapabilityStatement.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
    }
    for (CapabilityStatementRestComponent r : cs.getRestList()) {
      for (CapabilityStatementRestResourceComponent rr : r.getResourceList()) {
        if (rr.hasProfile()) {
          processResource(context.fetchResource(StructureDefinition.class, rr.getProfile(), ExtensionUtilities.getVersionResolutionRules(rr.getProfileElement())));
        }
        for (CanonicalType c : rr.getSupportedProfileList()) {
          processResource(context.fetchResource(StructureDefinition.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
        }
        for (CapabilityStatementRestResourceSearchParamComponent sp : rr.getSearchParamList()) {
          if (sp.hasDefinition()) {
            processResource(context.fetchResource(SearchParameter.class, sp.getDefinition(), ExtensionUtilities.getVersionResolutionRules(sp.getDefinitionElement())));
          }
        }
        for (CapabilityStatementRestResourceOperationComponent od : rr.getOperationList()) {
          if (od.hasDefinition()) {
            processResource(context.fetchResource(OperationDefinition.class, od.getDefinition(), ExtensionUtilities.getVersionResolutionRules(od.getDefinitionElement())));
          }
        }
      }
      for (CapabilityStatementRestResourceSearchParamComponent sp : r.getSearchParamList()) {
        if (sp.hasDefinition()) {
          processResource(context.fetchResource(SearchParameter.class, sp.getDefinition(), ExtensionUtilities.getVersionResolutionRules(sp.getDefinitionElement())));
        }
      }
      for (CapabilityStatementRestResourceOperationComponent od : r.getOperationList()) {
        if (od.hasDefinition()) {
          processResource(context.fetchResource(OperationDefinition.class, od.getDefinition(), ExtensionUtilities.getVersionResolutionRules(od.getDefinitionElement())));
        }
      }
    }
    for (CapabilityStatementDocumentComponent doc : cs.getDocumentList()) {
      if (doc.hasProfile()) {
        processResource(context.fetchResource(StructureDefinition.class, doc.getProfile(), ExtensionUtilities.getVersionResolutionRules(doc.getProfileElement())));
      }
    }
  }

  private void chaseDependenciesOD(OperationDefinition od) {
    if (od.hasBase()) {
      processResource(context.fetchResource(SearchParameter.class, od.getBase(), ExtensionUtilities.getVersionResolutionRules(od.getBaseElement())));
    }
    if (od.hasInputProfile()) {
      processResource(context.fetchResource(StructureDefinition.class, od.getInputProfile(), ExtensionUtilities.getVersionResolutionRules(od.getInputProfileElement())));
    }
    if (od.hasOutputProfile()) {
      processResource(context.fetchResource(StructureDefinition.class, od.getOutputProfile(), ExtensionUtilities.getVersionResolutionRules(od.getOutputProfileElement())));
    }
    for (OperationDefinitionParameterComponent p : od.getParameterList()) {
      for (CanonicalType c : p.getTargetProfileList()) {
        processResource(context.fetchResource(StructureDefinition.class, c.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(c)));
      }

      if (p.getBinding().hasValueSet()) {
        processResource(context.fetchResource(ValueSet.class, p.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(p.getBinding().getValueSetElement())));
      }
    }
  }

  private void chaseDependenciesSP(SearchParameter sp) {
    if (sp.hasDerivedFrom()) {
      processResource(context.fetchResource(SearchParameter.class, sp.getDerivedFrom(), ExtensionUtilities.getVersionResolutionRules(sp.getDerivedFromElement())));
    }
    for (SearchParameterComponentComponent c : sp.getComponentList()) {
      if (c.hasDefinition()) {
        processResource(context.fetchResource(SearchParameter.class, c.getDefinition(), ExtensionUtilities.getVersionResolutionRules(c.getDefinitionElement())));
      }
    }
  }

  private void processBase(CanonicalResource src, Base b, String path) {
    for (Property p : b.getChildren()) {
      for (Base v : p.getValues()) {
        processBase(src, v,  path+"."+p.getName());
      }
    }
    if (b instanceof CanonicalType) {
      CanonicalType ct = (CanonicalType) b;
      if (!ct.hasVersion()) {
        Resource res = context.fetchResource(Resource.class, ct.getValue(), ExtensionUtilities.getVersionResolutionRules(ct), null, src);
        if (res != null && res instanceof CanonicalResource) {
          CanonicalResource cr = (CanonicalResource) res;
          ct.addVersion(cr.getVersion());
        }
      }
    }
    if (b instanceof ConceptSetComponent) {
      ConceptSetComponent cs = (ConceptSetComponent) b;
      if (!cs.hasVersion()) {
        Resource res = context.fetchResource(Resource.class, cs.getSystem(), ExtensionUtilities.getVersionResolutionRules(cs), null, src);
        if (res != null && res instanceof CodeSystem) {
          CodeSystem cst = (CodeSystem) res;
          // ignore not real code systems
          if (cst.getContent() == Enumerations.CodeSystemContentMode.COMPLETE || cst.getContent() == Enumerations.CodeSystemContentMode.FRAGMENT) {
            cs.setVersion(cst.getVersion());
          }
        }
      }
    }
  }

  private String resourceFileName(CanonicalResource cr) {
    String name;
    if (cr instanceof ValueSet) {
      name = "ValueSet-" + cr.getIdBase() + (json ? ".json" : ".xml");
    } else {
      name = cr.fhirType() + "-" + cr.getIdBase() + (cr.hasVersion() ? "-" + tokenise(cr.getVersion()) : "") + (json ? ".json" : ".xml");
    }
    if (name.length() > 90) {
      name = name.substring(0, 84)+(++fileUniquenessCounter)+ (json ? ".json" : ".xml");
    }
    return name;
  }

  private void produceZip() throws IOException {
    log.info("Producing Output in Zip "+output);
    ZipGenerator zip = new ZipGenerator(output);
    Set<String> names = new HashSet<>();
    names.add("manifest");
    if (json) {
      zip.addBytes("manifest.json", new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(expansionParameters), false);
    } else {
      zip.addBytes("manifest.xml", new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(expansionParameters), false);
    }

    for (CanonicalResource cr : resources) {
      zip.addBytes(resourceFileName(cr), composeResource(cr), false);
    }
    zip.close();
  }

  private void producePackage() throws FHIRException, IOException {
    log.info("Producing Output Package in "+output);
    JsonObject j = new JsonObject();
    String id = npmId == null ? "custom.generated" : npmId.contains("#") ? npmId.substring(0, npmId.indexOf("#")) : npmId;
    String ver = npmId  != null && npmId.contains("#") ? npmId.substring(npmId.indexOf("#")+1) : "0.1.0";
    j.add("name", id);
    j.add("version",ver);
    j.add("tools-version", 3);
    j.add("type", "Conformance");
    j.forceArray("fhirVersions").add(context.getFHIRVersion());
    for (String pid : sourcePackages) {
      j.forceArray("sourcePackages").add(pid);
    }
    j.forceObject("dependencies").add(VersionUtilities.packageForVersion(context.getFHIRVersion()), context.getFHIRVersion());

    NPMPackageGenerator gen = new NPMPackageGenerator(output, j, new Date(), true);

    Set<String> names = new HashSet<>();
    names.add("manifest");
    if (json) {
      gen.addFile("package", "manifest.json", new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(expansionParameters));
    } else {
      gen.addFile("package", "manifest.xml", new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(expansionParameters));
    }
    for (CanonicalResource cr : resources) {
      gen.addFile("package", resourceFileName(cr), composeResource(cr));
    }
    gen.finish();
  }

  private String tokenise(String version) {
    if (version == null)
      return "";
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < version.length(); i++) {
      char c = version.charAt(i);
      if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-') {
        b.append(c);
      } else {
        // skip
      }
    }
    return b.toString();
  }

  private void produceFolder() throws IOException {
    log.info("Producing Output in folder "+output);
    checkOutputFolderCanBeCleared(output);
    FileUtilities.createDirectory(output);
    FileUtilities.clearDirectory(output);
    Set<String> names = new HashSet<>();
    names.add("manifest");
    if (json) {
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(Utilities.path(output, "manifest.json"), expansionParameters);
    } else {
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(Utilities.path(output, "manifest.xml"), expansionParameters);
    }
    for (CanonicalResource cr : resources) {
      FileUtilities.bytesToFile(composeResource(cr), Utilities.path(output, resourceFileName(cr)));
    }
  }


  /**
   * The output folder is emptied before the output is written. That's only safe if it's empty already, or holds the
   * output of an earlier run, and nothing else: a manifest (a Parameters resource), and files named as the resources
   * are (Type-id.json or .xml), with no folders. Anything else was put there by something else
   */
  static void checkOutputFolderCanBeCleared(String output) throws IOException {
    File folder = ManagedFileAccess.file(output);
    String[] existing = folder.list();
    if (existing == null || existing.length == 0) {
      return;
    }
    String problem = null;
    File manifest = null;
    for (String name : existing) {
      File f = ManagedFileAccess.file(Utilities.path(output, name));
      if (Utilities.existsInList(name, "manifest.json", "manifest.xml")) {
        manifest = f;
      } else if (f.isDirectory()) {
        problem = "it has a folder in it ("+name+")";
      } else if (!looksLikeOutputFileName(name)) {
        problem = "it has a file that isn't output ("+name+")";
      }
      if (problem != null) {
        break;
      }
    }
    if (problem == null && manifest == null) {
      problem = "there's no manifest.json or manifest.xml";
    }
    if (problem == null && (manifest.isDirectory() || !isParameters(manifest))) {
      problem = "the manifest isn't a Parameters resource";
    }
    if (problem != null) {
      throw new IOException("The output folder "+output+" isn't empty, and doesn't look like the output of an earlier run ("+problem+"), so it won't be cleared. Choose an empty or new folder");
    }
  }

  /** whether name is a name that {@link #resourceFileName} could give a file: [Type]-[something].json or .xml */
  private static boolean looksLikeOutputFileName(String name) {
    if (!name.endsWith(".json") && !name.endsWith(".xml")) {
      return false;
    }
    int i = name.indexOf('-');
    if (i < 1 || i == name.lastIndexOf('.') - 1 || !Character.isUpperCase(name.charAt(0))) {
      return false;
    }
    for (int j = 0; j < i; j++) {
      if (!Character.isLetter(name.charAt(j))) {
        return false;
      }
    }
    return true;
  }

  /** whether the manifest an earlier run wrote is a Parameters resource, going by the start of it */
  private static boolean isParameters(File manifest) throws IOException {
    byte[] start = new byte[1024];
    int n;
    try (InputStream in = ManagedFileAccess.inStream(manifest)) {
      n = in.readNBytes(start, 0, start.length);
    }
    String s = new String(start, 0, n, StandardCharsets.UTF_8);
    return manifest.getName().endsWith(".json")
      ? s.replace(" ", "").contains("\"resourceType\":\"Parameters\"")
      : s.contains("<Parameters");
  }

  private byte[] composeResource(CanonicalResource cr) throws IOException {
    if (json) {
      return new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(cr);
    } else {
      return new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeBytes(cr);
    }
  }

  private void processSD(StructureDefinition sd, String packageId) {
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      if (ed.hasBinding() && ed.getBinding().hasValueSet()) {
        processValueSet(ed.getBinding().getValueSetElement(), packageId+":"+sd.getVersionedUrl()+"#"+ed.getId());
      }
    }
    if (scope != ExpansionPackageGeneratorScope.IG_ONLY && sd.getBaseDefinition() != null) {
      StructureDefinition bsd = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(),
        ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()), null, sd);
      if (bsd != null) {
        if (!bsd.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition") || scope == ExpansionPackageGeneratorScope.EVERYTHING) {
          processSD(bsd, bsd.getSourcePackage().getVID());
        }
      }
    }
  }


  private void processValueSet(UriType valueSet, String source) {
    String url = cu.pinValueSet(valueSet.primitiveValue());
    ValueSet vs = context.fetchResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRules(valueSet));
    if (vs != null) {
      TerminologyResourceEntry e = entries.get(vs.getVersionedUrl());
      if (e == null) {
        e = new TerminologyResourceEntry();
        e.sources.add(source);
        e.valueSet = vs;
        entries.put(vs.getVersionedUrl(), e);
        source = vs.getSourcePackage() != null ? vs.getSourcePackage().getVID()+":"+vs.getVersionedUrl() : null;
        for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
          for (CanonicalType v : inc.getValueSetList()) {
            if (v.hasValue()) {
              processValueSet(v, source);
            }
          }
        }
        for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
          for (CanonicalType v : inc.getValueSetList()) {
            if (v.hasValue()) {
              processValueSet(v, source);
            }
          }
        }
      } else {
        e.sources.add(source);
      }

    } else {
      log.info("Unable to resolve value set "+valueSet);
    }

  }

  private List<NpmPackage> load() throws IOException {
    List<NpmPackage> list = new ArrayList<NpmPackage>();
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    for (String packageId : packages) {
      NpmPackage npm = pcm.loadPackage(packageId);
      if (context == null) {
        String v = npm.fhirVersion();
        NpmPackage core = pcm.loadPackage(VersionUtilities.packageForVersion(v));
        NpmPackage tho = pcm.loadPackage("hl7.terminology");
        log.info("Load FHIR from "+core.name()+"#"+core.version());
        SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).withAllowLoadingDuplicates(true).fromPackage(core);
        TerminologyClientFactory factory = new TerminologyClientFactory(ctxt.getFHIRVersion());
        ctxt.connectToTSServer(factory, "https://tx.fhir.org", ctxt.getUserAgent(), null, FhirSettings.getTxEcosystem());
        var loader = new IgLoader(pcm, ctxt, ctxt.getFHIRVersion());
        loader.loadPackage(tho, true);
        loader.loadPackage(npm, true);
        context = ctxt;
        context.getManager().setExpansionParameters(expansionParameters);

        loader.loadPackage(npm, true);
      } else {
        var loader = new IgLoader(pcm, (SimpleWorkerContext) context, context.getFHIRVersion());
        loader.loadPackage(npm, true);
      }
      list.add(npm);
    }
    pathEngine = new FHIRPathEngine(context);
    if (cu == null) {
      cu = new ContextUtilities(context);
    }
    return list;
  }

  public PackageReGenerator setModes(Set<String> modeParams) {
    this.modeParams = modeParams;
    return this;
  }

}