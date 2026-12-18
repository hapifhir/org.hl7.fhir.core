package org.hl7.fhir.test;

import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.conformance.profile.BindingResolution;
import org.hl7.fhir.services.conformance.profile.ProfileKnowledgeProvider;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.AllowUnknownProfile;
import org.hl7.fhir.services.conformance.profile.SnapshotGenerationPreProcessor;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.xver.XVerExtensionManagerNew;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.renderers.RendererFactory;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.RenderingContext.GenerationRules;
import org.hl7.fhir.services.renderers.utils.RenderingContext.ResourceRendererMode;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestPackageLoader;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import javax.xml.parsers.ParserConfigurationException;

public class SnapShotGenerationTests {
  
  public enum TestFetchMode {
    INPUT,
    OUTPUT,
    INCLUDE
  }

  public static class Rule {
    private String description;
    private String expression;

    public Rule(String description, String expression) {
      super();
      this.description = description;
      this.expression = expression;
    }

    public Rule(Element rule) {
      super();
      this.description = rule.getAttribute("text");
      this.expression = rule.getAttribute("fhirpath");
    }

    public String getDescription() {
      return description;
    }

    public String getExpression() {
      return expression;
    }

  }

  public static class TestDetails {
    private String id;
    private String include;
    private String register;
    private String regex;
    private boolean gen;
    private boolean sort;
    private boolean fail;
    private boolean newSliceProcessing;
    private boolean debug;
    private boolean forPublication;

    private List<Rule> rules = new ArrayList<>();
    private StructureDefinition source;
    private List<StructureDefinition> included = new ArrayList<>();
    private StructureDefinition expected;
    private StructureDefinition output;
    public AllowUnknownProfile allow;
    private boolean json;
    private boolean sourceJson;

    public TestDetails(Element test) {
      super();
      gen = "true".equals(test.getAttribute("gen"));
      sort = "true".equals(test.getAttribute("sort"));
      fail = "true".equals(test.getAttribute("fail"));
      newSliceProcessing = !"false".equals(test.getAttribute("new-slice-processing"));
      debug = "true".equals(test.getAttribute("debug"));
      forPublication = "true".equals(test.getAttribute("for-publication"));

      id = test.getAttribute("id");
      include = test.getAttribute("include");
      register = test.getAttribute("register");
      regex = test.getAttribute("regex");
      Element rule = XMLUtil.getFirstChild(test);
      while (rule != null && rule.getNodeName().equals("rule")) {
        rules.add(new Rule(rule));
        rule = XMLUtil.getNextSibling(rule);
      }
      String aa = test.getAttribute("allow");
      if (Utilities.noString(aa)) {
        allow = AllowUnknownProfile.ALL_TYPES;
      } else if ("no-extensions".equals(aa)) {
        allow = AllowUnknownProfile.NON_EXTENSIONS;
      } else if ("none".equals(aa)) {
        allow = AllowUnknownProfile.NONE;
      } else {
        allow = AllowUnknownProfile.ALL_TYPES;
      }
    }

    public String getId() {
      return id;
    }

    public boolean isSort() {
      return sort;
    }

    public boolean isGen() {
      return gen;
    }

    public String getInclude() {
      return include;
    }

    public boolean isFail() {
      return fail;
    }

    public List<StructureDefinition> getIncluded() {
      return included;
    }

    public List<Rule> getRules() {
      return rules;
    }

    public StructureDefinition getSource() {
      return source;
    }

    public void setSource(StructureDefinition source) {
      this.source = source;
    }

    public StructureDefinition getExpected() {
      return expected;
    }

    public void setExpected(StructureDefinition expected) {
      this.expected = expected;
    }

    public StructureDefinition getOutput() {
      return output;
    }

    public void setOutput(StructureDefinition output) {
      this.output = output;
    }

    public void load() throws FHIRFormatError, FileNotFoundException, IOException {
      if (TestingUtilities.findTestResource("r6", "snapshot-generation", id + "-input.json")) {
        sourceJson = true;
        source = (StructureDefinition) new JsonParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", id + "-input.json"));
      } else {
        sourceJson = false;
        source = (StructureDefinition) new XmlParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", id + "-input.xml"));
      }
      if (!fail) {
        if (TestingUtilities.findTestResource("r6", "snapshot-generation", id + "-expected.json")) {
          json = true;
          expected = (StructureDefinition) new JsonParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", id + "-expected.json"));
        } else {
          expected = (StructureDefinition) new XmlParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", id + "-expected.xml"));
        }
      }
      if (!Utilities.noString(include))
        included.add((StructureDefinition) new XmlParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", include + ".xml")));
      if (!Utilities.noString(register)) {
        for (String s : register.split("\\,")) {
          if (TestingUtilities.findTestResource("r6", "snapshot-generation", s + ".xml")) {
            included.add((StructureDefinition) new XmlParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", s + ".xml")));
          } else {
            included.add((StructureDefinition) new JsonParser(testContext.getModelContext()).parse(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", s + ".json")));
          }
        }
      }
    }

    public boolean isNewSliceProcessing() {
      return newSliceProcessing;
    }

    public boolean isForPublication() {
      return forPublication;
    }

    public boolean isDebug() {
      return debug;
    }
  }

  public class TestPKP implements ProfileKnowledgeProvider {

    @Override
    public boolean isDatatype(String name) {
      StructureDefinition sd = testContext.fetchTypeDefinition(name);
      return (sd != null) && (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) && (sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE || sd.getKind() == StructureDefinitionKind.COMPLEXTYPE);
    }


    @Override
    public boolean isPrimitiveType(String name) {
      StructureDefinition sd = testContext.fetchTypeDefinition(name);
      return (sd != null) && (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) && (sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE);
    }

    @Override
    public boolean isResource(String typeSimple) {
      StructureDefinition sd = testContext.fetchTypeDefinition(typeSimple);
      return (sd != null) && (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) && (sd.getKind() == StructureDefinitionKind.RESOURCE);
    }

    @Override
    public boolean hasLinkFor(String typeSimple) {
      return isDatatype(typeSimple);
    }

    @Override
    public String getLinkFor(String corePath, String typeSimple) {
      return Utilities.pathURL(corePath, "datatypes.html#" + typeSimple);
    }

    @Override
    public BindingResolution resolveBinding(StructureDefinition def, ElementDefinitionBindingComponent binding, String path) throws FHIRException {
      BindingResolution br = new BindingResolution();
      br.url = path + "/something.html";
      br.display = "something";
      return br;
    }

    @Override
    public BindingResolution resolveBinding(StructureDefinition def, String url, String path, org.hl7.fhir.model.core.Element ctxt) throws FHIRException {
      BindingResolution br = new BindingResolution();
      br.url = path + "/something.html";
      br.display = "something";
      return br;
    }

    @Override
    public String getLinkForProfile(StructureDefinition profile, String url) {
      StructureDefinition sd = testContext.fetchResource(StructureDefinition.class, url, VersionResolutionRules.defaultRule());
      if (sd == null)
        return url + "|" + url;
      else
        return sd.getId() + ".html|" + sd.present();
    }

    @Override
    public boolean prependLinks() {
      return false;
    }

    @Override
    public String getLinkForUrl(String corePath, String s) {
      // TODO Auto-generated method stub
      return null;
    }


    @Override
    public String getCanonicalForDefaultContext() {
      // TODO Auto-generated method stub
      return null;
    }


    @Override
    public String getDefinitionsName(Resource r) {
      // TODO Auto-generated method stub
      return null;
    }

  }

  private static class SnapShotGenerationTestsContext implements IHostApplicationServices {
    public List<TestDetails> tests = new ArrayList<>();
    private IWorkerContext testContext;

    public SnapShotGenerationTestsContext(IWorkerContext testContext) {
      super();
      this.testContext = testContext;
    }

    public Resource fetchFixture(String id) {
      TestFetchMode mode = TestFetchMode.INPUT;
      if (id.equals("patient"))
        return testContext.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/Patient", VersionResolutionRules.defaultRule());
      if (id.equals("valueset"))
        return testContext.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/ValueSet", VersionResolutionRules.defaultRule());
      if (id.equals("organization"))
        return testContext.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/Organization", VersionResolutionRules.defaultRule());
      if (id.equals("operationoutcome"))
        return testContext.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/OperationOutcome", VersionResolutionRules.defaultRule());
      if (id.equals("parameters"))
        return testContext.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/Parameters", VersionResolutionRules.defaultRule());

      // test ids can contain dashes (e.g. tsis-shortcut), so the mode is whatever follows the last dash
      if (id.endsWith("-output")) {
        id = id.substring(0, id.length() - "-output".length());
        mode = TestFetchMode.OUTPUT;
      } else if (id.endsWith("-include")) {
        id = id.substring(0, id.length() - "-include".length());
        mode = TestFetchMode.INCLUDE;
      }
      for (TestDetails td : tests) {
        if (td.getId().equals(id))
          switch (mode) {
            case INPUT:
              return td.getSource();
            case OUTPUT:
              if (td.getOutput() == null)
                throw new FHIRException("Not generated yet");
              else
                return td.getOutput();
            case INCLUDE:
              return td.getIncluded().get(0);
            default:
              throw new FHIRException("Not done yet");
          }
      }
      return null;
    }

    // FHIRPath methods
    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      throw new Error("Not implemented yet");
    }

    @Override
    public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      throw new Error("Not implemented yet");
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      System.out.println(argument + ": " + fp.convertToString(focus));
      return true;
    }

    @Override
    public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
      if ("fixture".equals(functionName))
        return new FunctionDetails("Access a fixture defined in the testing context", 0, 1);
      return null;
    }

    @Override
    public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {
      if ("fixture".equals(functionName))
        return new TypeDetails(CollectionStatus.SINGLETON, testContext.getResourceNamesAsSet());
      return null;
    }

    @Override
    public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
      if ("fixture".equals(functionName)) {
        String id = fp.convertToString(parameters.get(0));
        Resource res = fetchFixture(id);
        if (res != null) {
          List<Base> list = new ArrayList<Base>();
          list.add(res);
          return list;
        }
        throw new Error("Could not resolve " + id);
      }
      throw new Error("Not implemented yet");
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) {
      // TODO Auto-generated method stub
      return null;
    }

    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
      // TODO
//      IResourceValidator val = testContext.newValidator();
//      List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
//      if (item instanceof Resource) {
//        val.validate(appContext, valerrors, (Resource) item, url);
//        boolean ok = true;
//        for (ValidationMessage v : valerrors)
//          ok = ok && v.getLevel().isError();
//        return ok;
//      }
      throw new NotImplementedException("Not done yet (IGPublisherHostServices.SnapShotGenerationTestsContext), when item is element");
    }

    public StructureDefinition getByUrl(String url) {
      if (url == null)
        return null;
      for (TestDetails t : tests) {
        if (t.expected != null && url.equals(t.expected.getUrl()))
          return t.expected;
        for (StructureDefinition sd : t.included) {
          if (url.equals(sd.getUrl()))
            return sd;
        }
      }
      return null;
    }

    @Override
    public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
      throw new Error("Not implemented yet");
    }

    @Override
    public boolean paramIsType(String name, int index) {
      return false;
    }


    public Base findContainingResource(Object appContext, Base item) {
      return null;
    }


  }

  private static FHIRPathEngine fp;
  private List<ValidationMessage> messages;
  private static IWorkerContext testContext;

  @AfterAll
  public static void tearDown()  {
    fp = null;
    testContext = null;
  }

  @BeforeAll
  static void setUp() throws FHIRException, IOException {
    testContext = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    fp = new FHIRPathEngine(testContext);
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    NpmPackage npm = pcm.loadPackage("hl7.fhir.uv.sdc");
    System.out.println("loading SDC "+npm.version());
    testContext.getManager().loadFromPackage(npm, null);
  }
  
  public static Stream<Arguments> data() throws ParserConfigurationException, IOException, FHIRFormatError, SAXException {
    SnapShotGenerationTestsContext context = new SnapShotGenerationTestsContext(testContext);
    Document tests = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r6", "snapshot-generation", "manifest.xml"));
    Element test = XMLUtil.getFirstChild(tests.getDocumentElement());
    List<Arguments> objects = new ArrayList<>();
    while (test != null && test.getNodeName().equals("test")) {
      TestDetails t = new TestDetails(test);
      context.tests.add(t);
      t.load();
      objects.add(Arguments.of(t.getId(), t, context));
      test = XMLUtil.getNextSibling(test);
    }
    return objects.stream();
  }

  @SuppressWarnings("deprecation")
  @ParameterizedTest(name = "{index}: file {0}")
  @MethodSource("data")
  public void test(String id, TestDetails test, SnapShotGenerationTestsContext context) throws Exception {
    fp.setHostServices(context);
    messages = new ArrayList<ValidationMessage>();

    System.out.println("---- "+id+" -----------------------------------------");
    if (test.isFail()) {
      boolean failed = true;
      try {
        if (test.isGen())
          testGen(true, test, context);
        else
          testSort(test, context);
        failed = false;
      } catch (Throwable e) {
        System.out.println("Error running test: " + e.getMessage());
        if (!Utilities.noString(test.regex)) {
          Assertions.assertTrue(e.getMessage().matches(test.regex), "correct error message");
        } else if ("Should have failed".equals(e.getMessage())) {
          throw e;
        } else {
        }
      }
      Assertions.assertTrue(failed, "Should have failed");
    } else if (test.isGen())
      testGen(false, test, context);
    else
      testSort(test, context);
    for (Rule r : test.getRules()) {
      StructureDefinition sdn = new StructureDefinition();
      boolean ok = fp.evaluateToBoolean(sdn, sdn, sdn, r.expression);
      Assertions.assertTrue(ok, r.description);
    }
  }

  private void testSort(TestDetails test, SnapShotGenerationTestsContext context) throws DefinitionException, FHIRException, IOException {
    StructureDefinition base = getSD(test.getSource().getBaseDefinition(), context);
    test.setOutput(test.getSource().copy(Base.COPY_DATA));
    ProfileUtilities pu = new ProfileUtilities(testContext, null, null);
    pu.setIds(test.getSource(), false);
    List<String> errors = new ArrayList<String>();
    pu.sortDifferential(base, test.getOutput(), test.getOutput().getUrl(), errors, false);
    if (!errors.isEmpty())
      throw new FHIRException(errors.get(0));
//    IOUtils.copy(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", test.getId() + "-expected.xml"), ManagedFileAccess.outStream(TestingUtilities.tempFile("snapshot", test.getId() + "-expected.xml")));
    new XmlParser(testContext.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(TestingUtilities.tempFile("snapshot", test.getId() + "-expected.xml"), test.getOutput());
    Assertions.assertTrue(test.expected.equalsDeep(test.output), "Output does not match expected");
  }

  private void testGen(boolean fail, TestDetails test, SnapShotGenerationTestsContext context) throws Exception {
    FileUtilities.createDirectory(Utilities.path("[tmp]", "snapshot", "input"));
    
    System.out.println("Loaded Packages: "+ ((SimpleWorkerContext) testContext).loadedPackageSummary());

    if (!Utilities.noString(test.register)) {
      List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
      ProfileUtilities pu = new ProfileUtilities(testContext, messages, null);
      pu.setNewSlicingProcessing(true);
      pu.setAllowUnknownProfile(test.allow);
      for (StructureDefinition sd : test.included) {
        pu.setIds(sd, false);
      }
      for (StructureDefinition sd : test.included) {
        if (!testContext.hasResource(StructureDefinition.class, sd.getUrl(), sd.getVersion(), sd)) {
          testContext.getManager().cacheResource(sd);
        }
      }
      StructureDefinition base = testContext.fetchResource(StructureDefinition.class, test.included.get(0).getBaseDefinition(),
        ExtensionUtilities.getVersionResolutionRules(test.included.get(0).getBaseDefinitionElement()));
      if (base != null) {
        pu.generateSnapshot(base, test.included.get(0), test.included.get(0).getUrl(), "http://test.org/profile", test.included.get(0).getName());
      }
      int ec = 0;
      for (ValidationMessage vm : messages) {
        if (vm.getLevel() == IssueSeverity.ERROR) {
          System.out.println(vm.summary());
          ec++;
        }
      }
      if (ec > 0)
        throw new FHIRException("register gen failed: " + messages.toString());
    }
    StructureDefinition base = getSD(test.getSource().getBaseDefinition(), context);
    if (!base.getUrl().equals(test.getSource().getBaseDefinition()) && !base.getVersionedUrl().equals(test.getSource().getBaseDefinition()))
      throw new Exception("URL mismatch on base: " + base.getUrl() + " wanting " + test.getSource().getBaseDefinition());

    StructureDefinition output = test.getSource().copy(Base.COPY_DATA);
    ProfileUtilities pu = new ProfileUtilities(testContext, messages, new TestPKP());
    pu.setNewSlicingProcessing(test.isNewSliceProcessing());
    pu.setThrowException(false);
    pu.setDebug(test.isDebug());
    pu.setForPublication(test.isForPublication());
    pu.setIds(test.getSource(), false);
    pu.setAllowUnknownProfile(test.allow);
    // the package based cross-version extensions (there are no r6 packages yet, so the r5 ones)
    for (String pid : Utilities.strings("hl7.fhir.uv.xver-r3.r5", "hl7.fhir.uv.xver-r4.r5")) {
      if (!testContext.hasPackage(pid, XVerExtensionManagerNew.XVER_VERSION_RELEASE)) {
        NpmPackage npm = new FilesystemPackageCacheManager.Builder().build().loadPackage(pid, XVerExtensionManagerNew.XVER_VERSION_RELEASE);
        testContext.getManager().loadFromPackage(npm, new TestPackageLoader(Utilities.stringSet("StructureDefinition"),testContext));
      }
    }
    pu.setXver(new XVerExtensionManagerNew(testContext));
    if (test.isSort()) {
      List<String> errors = new ArrayList<String>();
      int lastCount = output.getDifferential().getElementList().size();
      pu.sortDifferential(base, output, test.getSource().getName(), errors, false);
      if (errors.size() > 0)
        throw new FHIRException("Sort failed: " + errors.toString());
    }
    StructureDefinition sdc = test.getSource().copy(Base.COPY_DATA);
    new SnapshotGenerationPreProcessor(pu).process(sdc.getDifferential(), sdc);
    if (test.sourceJson) {
      new JsonParser(testContext.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(Utilities.path("[tmp]", "snapshot", "input", test.id + "-input.json"), sdc);
    } else {
      new XmlParser(testContext.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(Utilities.path("[tmp]", "snapshot", "input", test.id + "-input.xml"), sdc);
    }


    List<ValidationMessage> ml = new ArrayList<>();
    try {
      messages.clear();
      pu.generateSnapshot(base, output, test.getSource().getUrl(), "http://test.org/profile", test.getSource().getName());
      for (ValidationMessage vm : messages) {
        if (vm.getLevel() == IssueSeverity.ERROR) {
          System.out.println(vm.summary());
          ml.add(vm);
        }
      }
    } catch (Throwable e) {
      System.out.println("\r\nException: " + e.getMessage());
      throw e;
    }
    if (output.getDifferential().hasElement()) {
      RenderingContext rc = new RenderingContext(testContext, new RendererFactory(), null, null, "http://hl7.org/fhir", "", null, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);
      rc.setDestDir(Utilities.path("[tmp]", "snapshot"));
      rc.setProfileUtilities(new ProfileUtilities(testContext, null, new TestPKP()));
      new RendererFactory().factory(output, rc).renderResource(ResourceWrapper.forResource(rc.getContextUtilities(), output));
    }
    // we just generated it - but we don't care what it is here, just that there's no exceptions (though we need it for the rules)
    Narrative txt = output.getText();
    output.setText(null);
    if (!fail) {
      test.output = output;
      testContext.getManager().cacheResource(output);
      File dst = ManagedFileAccess.file(TestingUtilities.tempFile("snapshot", test.getId() + "-expected" + (test.json ? ".json" : ".xml")));
      if (dst.exists()) {
        dst.delete();
      }
//      IOUtils.copy(TestingUtilities.loadTestResourceStream("r6", "snapshot-generation", test.getId() + "-expected.xml"), ManagedFileAccess.outStream(dst));
      if (test.json) {
        new JsonParser(testContext.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(dst.getAbsolutePath(), output);
      } else {
        new XmlParser(testContext.getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeFile(dst.getAbsolutePath(), output);
      }
      StructureDefinition t1 = test.expected.copy(Base.COPY_DATA);
      t1.setText(null);
      StructureDefinition t2 = test.output.copy(Base.COPY_DATA);
      t2.setText(null);

      boolean structureDefinitionEquality = t1.equalsDeep(t2);
      if (!structureDefinitionEquality) {
        System.out.println("Encountered unexpected change in diff in structure definition");
//        DiffUtils.testDiff(dst.getAbsolutePath(), actualFilePath);
      }

      if (!structureDefinitionEquality) {
        System.out.println("snapshot test "+test.id+" failed: " + new JsonParser(testContext.getModelContext()).composeString(t1));
        System.out.println("t1: " + new JsonParser(testContext.getModelContext()).composeString(t1));
        System.out.println("t2: " + new JsonParser(testContext.getModelContext()).composeString(t2));
      }
      Assertions.assertTrue(structureDefinitionEquality, "Output for "+test.id+" does not match expected");
    }
    if (ml.size() > 0) {
      throw new FHIRException("Snapshot Generation failed for "+test.getSource().getUrl()+": " + ml.toString());
    }
    output.setText(txt);
  }

  private StructureDefinition getSD(String url, SnapShotGenerationTestsContext context) throws DefinitionException, FHIRException, IOException {
    StructureDefinition sd = context.getByUrl(url);
    if (sd == null) {
      sd = testContext.fetchResource(StructureDefinition.class, url, VersionResolutionRules.defaultRule());
    } 
    if (sd == null) {
      if (url.contains("|")) {
        url = url.substring(0, url.indexOf("|"));
      }
      throw new DefinitionException("Unable to find profile "+url+". Known versions = "+testContext.fetchResourceVersions(StructureDefinition.class, url));
    }
    if (!sd.hasSnapshot()) {
      StructureDefinition base = getSD(sd.getBaseDefinition(), context);
      ProfileUtilities pu = new ProfileUtilities(testContext, messages, new TestPKP());
      pu.setNewSlicingProcessing(true);
      List<String> errors = new ArrayList<String>();
      pu.sortDifferential(base, sd, url, errors, false);
      if (!errors.isEmpty())
        throw new FHIRException(errors.get(0));
      pu.setIds(sd, false);
      pu.generateSnapshot(base, sd, sd.getUrl(), "http://test.org/profile", sd.getName());
    }
    return sd;
  }
}