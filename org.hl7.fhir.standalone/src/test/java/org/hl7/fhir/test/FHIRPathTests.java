package org.hl7.fhir.test;


import org.apache.commons.lang3.NotImplementedException;
import org.fhir.ucum.UcumException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.*;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.ValidatedFragment;
import org.hl7.fhir.services.fhirpath.BaseHostServices;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.terminology.TerminologyFunctions;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.tests.FHIRPathTypeWarnings;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.stream.Stream;
import java.util.*;
import javax.xml.parsers.ParserConfigurationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;


public class FHIRPathTests {

  public enum TestResultType {OK, SYNTAX, SEMANTICS, EXECUTION}

  public class FHIRPathTestEvaluationServices extends BaseHostServices {

    public FHIRPathTestEvaluationServices(IWorkerContext context) throws IOException {
      super(context);

      registerFunction(new TerminologyFunctions.ExpandFunction());
      registerFunction(new TerminologyFunctions.ValidateVSFunction());
      registerFunction(new TerminologyFunctions.TranslateFunction());
    }

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      return super.resolveConstant(engine, appContext, name, mode);
    }

    @Override
    public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      return super.resolveConstantType(engine, appContext, name, mode);
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      return false;
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
      throw new NotImplementedException("Not done yet (FHIRPathTestEvaluationServices.resolveReference)");
    }

    @Override
    public Base findContainingResource(Object appContext, Base item) {
      return null;
    }

    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
      if (url.equals("http://hl7.org/fhir/StructureDefinition/Patient"))
        return true;
      if (url.equals("http://hl7.org/fhir/StructureDefinition/Person"))
        return false;
      throw new FHIRException("unknown profile " + url);

    }

    @Override
    public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
      return context.fetchResource(ValueSet.class, url, VersionResolutionRules.defaultRule());
    }

    @Override
    public boolean paramIsType(String name, int index) {
      return false;
    }
  }

  private static FHIRPathEngine fp;
  // the static type warnings each test should produce (#2644): tests-fhir-r6-warnings.xml
  private static FHIRPathTypeWarnings typeWarnings;
  // the hacker group is running (see hacker()): its tests have no recorded type warnings
  private static boolean hackerRun;
  private final Map<String, Base> resources = new HashMap<String, Base>();
  private static SimpleWorkerContext context;
  private static TimeZone originalTimeZone;

  @BeforeAll
  static void setUp() throws Exception {
    originalTimeZone = TimeZone.getDefault();
    typeWarnings = FHIRPathTypeWarnings.load("r6");
    context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    if (!context.hasPackage("hl7.cda.us.ccda", null)) {
      FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
      NpmPackage npm = pcm.loadPackage("hl7.cda.uv.core", "2.0?");
      context.loadFromPackage(npm, null);
      npm = pcm.loadPackage("hl7.cda.us.ccda", "current");
      context.loadFromPackage(npm, null);
    }
    if (fp == null) {
      fp = new FHIRPathEngine(context);
    }
  }

  @AfterAll
  static void tearDown() {
    // test() changes it. A date without a timezone is read in the default one, so leaving it changed breaks tests
    // that run after these and compare dates (e.g. SnapShotGenerationTests)
    TimeZone.setDefault(originalTimeZone);
    context = null;
    fp = null;
  }

  private static List<String> messages(List<FHIRPathEngine.IssueMessage> list) {
    List<String> res = new ArrayList<>();
    for (FHIRPathEngine.IssueMessage m : list) {
      res.add(m.getMessage());
    }
    return res;
  }

  /**
   * The hacker group in tests-fhir-r6.xml - expressions written to break engines - is wrapped in a hacker element, so
   * that data() (and other runners) don't see it
   */
  /**
   * The input file's content: the file is read and closed (a stream left open for each test, and there are thousands,
   * runs out of file handles)
   */
  private static java.io.InputStream inputStream(String version, String input) throws IOException {
    try (java.io.InputStream in = TestingUtilities.loadTestResourceStream(version, input)) {
      return new java.io.ByteArrayInputStream(in.readAllBytes());
    }
  }

  public static Stream<Arguments> hackerData() throws ParserConfigurationException, SAXException, IOException {
    Document dom = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r6", "fhirpath", "tests-fhir-r6.xml"));
    List<Element> list = new ArrayList<Element>();
    List<Element> hackers = new ArrayList<Element>();
    XMLUtil.getNamedChildren(dom.getDocumentElement(), "hacker", hackers);
    for (Element h : hackers) {
      List<Element> groups = new ArrayList<Element>();
      XMLUtil.getNamedChildren(h, "group", groups);
      for (Element g : groups) {
        XMLUtil.getNamedChildren(g, "test", list);
      }
    }
    List<Arguments> objects = new ArrayList<>();
    for (Element e : list) {
      objects.add(Arguments.of(e.getAttribute("name"), e, "object"));
    }
    return objects.stream();
  }

  /**
   * Each hacker test must stop quickly, with a one second time limit, and a hard timeout in case it doesn't. A test with
   * an answer that stops at the time limit instead passes too (on a slow machine). Run on the generated classes only
   */
  @ParameterizedTest(name = "{index}: hacker {0}")
  @MethodSource("hackerData")
  void hacker(String name, Element test, String model) {
    long was = fp.getMaxExecutionMillis();
    fp.setMaxExecutionMillis(1000);
    hackerRun = true;
    try {
      Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () -> {
        try {
          test(name, test, model);
        } catch (org.opentest4j.AssertionFailedError e) {
          if (e.getMessage() == null || !e.getMessage().contains("didn't finish within")) {
            throw e;
          }
        }
      }, "the hacker test "+name+" didn't finish");
    } finally {
      hackerRun = false;
      fp.setMaxExecutionMillis(was);
    }
  }

  public static Stream<Arguments> data() throws ParserConfigurationException, SAXException, IOException {
    Document dom = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r6", "fhirpath", "tests-fhir-r6.xml"));

    List<Element> list = new ArrayList<Element>();
    List<Element> groups = new ArrayList<Element>();
    XMLUtil.getNamedChildren(dom.getDocumentElement(), "group", groups);
    for (Element g : groups) {
      XMLUtil.getNamedChildren(g, "test", list);
      XMLUtil.getNamedChildren(g, "modeTest", list);
    }

    List<Arguments> objects = new ArrayList<>();
    for (Element e : list) {
      for (String model : modelsFor(e)) {
        objects.add(Arguments.of(getName(e) + " [" + model + "]", e, model));
      }
    }

    return objects.stream();
  }

  private static Object getName(Element e) {
    String s = e.getAttribute("name");
    Element p = (Element) e.getParentNode();
    int ndx = 0;
    for (int i = 0; i < p.getChildNodes().getLength(); i++) {
      Node c = p.getChildNodes().item(i);
      if (c == e) {
        break;
      } else if (c instanceof Element) {
        ndx++;
      }
    }
    if (Utilities.noString(s)) {
      s = "?? - G " + p.getAttribute("name") + "[" + Integer.toString(ndx + 1) + "]";
    } else {
      s = s + " - G " + p.getAttribute("name") + "[" + Integer.toString(ndx + 1) + "]";
    }
    return s;
  }

  /**
   * Every test with an input runs against both models: the generated classes ("object") and the element model
   * ("element", what the validator uses). mode="element" runs against the element model only, and a CDA test, or a
   * test with no input, runs once
   */
  private static List<String> modelsFor(Element test) {
    String mode = testMode(test);
    if (Utilities.noString(test.getAttribute("inputfile")) || "cda".equals(mode)) {
      return Arrays.asList("-");
    } else if ("element".equals(mode)) {
      return Arrays.asList("element");
    } else {
      return Arrays.asList("object", "element");
    }
  }

  /** an outcome value as the tests write it: fp gives the FHIRPath form (with the @ on dates and times) */
  private static String fpv(Base b, boolean fp) {
    if (b instanceof PrimitiveType) {
      return fp ? ((PrimitiveType) b).fpValue() : ((PrimitiveType) b).asStringValue();
    }
    String v = b.primitiveValue();
    if (fp && b.hasType("date", "dateTime", "instant")) {
      return "@" + v;
    } else if (fp && b.hasType("time")) {
      return "@T" + v;
    }
    return v;
  }

  private static boolean isQuantity(Base b) {
    return b instanceof Quantity || b.hasType("Quantity", "Age", "Duration", "Distance", "Count", "SimpleQuantity", "MoneyQuantity");
  }

  @SuppressWarnings("deprecation")
  @ParameterizedTest(name = "{index}: file {0}")
  @MethodSource("data")
  public void test(String name, Element test, String model) throws FileNotFoundException, IOException, FHIRException, FHIRException, UcumException {
    // Setting timezone for this test. Grahame is in UTC+11, Travis is in GMT, and I'm here in Toronto, Canada with
    // all my time based tests failing locally...
    TimeZone.setDefault(TimeZone.getTimeZone("UTC+1100"));

    fp.setHostServices(new FHIRPathTestEvaluationServices(this.context));
    String input = test.getAttribute("inputfile");
    String expression = XMLUtil.getNamedChild(test, "expression").getTextContent();
    TestResultType fail = TestResultType.OK;
    if ("syntax".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.SYNTAX;
    } else if ("semantic".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.SEMANTICS;      
    } else if ("execution".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.EXECUTION;      
    };
    String mode = testMode(test);
    fp.setAllowPolymorphicNames("lenient/polymorphics".equals(mode));
    // context: a FHIRPath expression evaluated first, as a preparatory filter; the test expression is evaluated on its (single) result
    // contextType: the type(s) to use as the focus when checking the expression - overrides context for type checking
    String context = test.getAttribute("context");
    String contextType = test.getAttribute("contextType");
    boolean skipStaticCheck = false;
    if ("true".equals(test.getAttribute("skipStaticCheck")))
      skipStaticCheck = true;
    Base res = null;

    List<Base> outcome = new ArrayList<Base>();

    System.out.println(name);

    // the check's type warnings, and the evaluation's trace log, are kept on the frame they use
    FHIRPathEngine.FHIRPathEvaluationFrame frame = new FHIRPathEngine.FHIRPathEvaluationFrame(fp.getSettings());
    ExpressionNode node = null;
    try {
      node = fp.parse(expression);
      Assertions.assertTrue(fail != TestResultType.SYNTAX, String.format("Expected exception didn't occur parsing %s", expression));
    } catch (Exception e) {
      System.out.println("Parsing Error: "+e.getMessage());
      Assertions.assertTrue(fail == TestResultType.SYNTAX, String.format("Unexpected exception parsing %s: " + e.getMessage(), expression));
    }
    
    if (node != null) {
      if (!Utilities.noString(input)) {
        res = resources.get(input);
        if (res == null) {
          if ("cda".equals(mode)) {
            res = Manager.makeParser(fp.getWorker(), FhirFormat.XML).parseSingle(inputStream("r6", input), null);
          } else if (input.endsWith(".json")) {
            res = new JsonParser(this.context.getModelContext()).parse(inputStream("r6", input));
          } else {
            res = new XmlParser(this.context.getModelContext()).parse(inputStream("r6", input));
          }
          resources.put(input, res);
        }        
      }
      
      if (!skipStaticCheck) {
        try {
          String rt = res == null ? null : res.fhirType();
          if (!Utilities.noString(contextType)) {
            fp.checkOnTypes(res, frame, rt, rt, Arrays.asList(contextType.split("\\|")), node, new ArrayList<>());
          } else if (!Utilities.noString(context)) {
            fp.check(res, frame, rt, rt, context, node);
          } else if (res == null) {
            fp.check(null, frame, null, null, node);
          } else {
            fp.check(res, frame, rt, rt, rt, node);
          }
          if (!hackerRun) {
            Assertions.assertEquals(typeWarnings.expected(test.getAttribute("name")), messages(frame.getTypeWarnings()), "The type warnings checking '"+expression+"' (tests-fhir-r6-warnings.xml)");
          }
          Assertions.assertTrue(fail != TestResultType.SEMANTICS, String.format("Expected exception didn't occur checking %s", expression));
        } catch (Exception e) {
          System.out.println("Checking Error: "+e.getMessage());
          Assertions.assertTrue(fail == TestResultType.SEMANTICS, "Unexpected exception checking '"+expression+"': " + e.getMessage());
          node = null;
        }
      }
    }
    
    if (node != null) {
      try {
        if ("element".equals(model)) {
          List<ValidatedFragment> e = Manager.parse(fp.getWorker(), inputStream("r6", input), input.endsWith(".json") ? FhirFormat.JSON : FhirFormat.XML);
          outcome = evaluateInContext(frame, e.get(0).getElement(), context, node);
        } else {
          outcome = evaluateInContext(frame, res, context, node);
        }
        Assertions.assertTrue(fail == TestResultType.OK, String.format("Expected exception didn't occur executing %s", expression));
      } catch (Exception e) {
        System.out.println("Execution Error: "+e.getMessage());
        Assertions.assertTrue(fail == TestResultType.EXECUTION, String.format("Unexpected exception executing %s: " + e.getMessage(), expression));
        node = null;
      }
    }

    if (!frame.getTraceLog().isEmpty()) {
      System.out.println(name);
      System.out.println(frame.getTraceLog());
    }

    if (node != null) {
      if ("true".equals(test.getAttribute("predicate"))) {
        boolean ok = fp.convertToBoolean(outcome);
        outcome.clear();
        outcome.add(new BooleanType(ok));
      }

      List<Element> expected = new ArrayList<Element>();
      XMLUtil.getNamedChildren(test, "output", expected);
      assertEquals(expected.size(), outcome.size(), String.format("Expected %d objects but found %d for expression %s", expected.size(), outcome.size(), expression));
      if ("false".equals(test.getAttribute("ordered"))) {
        for (int i = 0; i < Math.min(outcome.size(), expected.size()); i++) {
          String tn = outcome.get(i).fhirType();
          String s;
          if (isQuantity(outcome.get(i))) {
            s = fp.convertToString(outcome.get(i));
          } else {
            s = fpv(outcome.get(i), false);
          }
          boolean found = false;
          for (Element e : expected) {
            if ((Utilities.noString(e.getAttribute("type")) || e.getAttribute("type").equals(tn)) &&
                (Utilities.noString(e.getTextContent()) || e.getTextContent().equals(s))) {
              found = true;
            }
          }
          Assertions.assertTrue(found, String.format("Outcome %d: Value %s of type %s not expected for %s", i, s, tn, expression));
        }
      } else {
        for (int i = 0; i < Math.min(outcome.size(), expected.size()); i++) {
          String tn = expected.get(i).getAttribute("type");
          if (!Utilities.noString(tn)) {
            assertEquals(tn, outcome.get(i).fhirType(), String.format("Outcome %d: Type should be %s but was %s", i, tn, outcome.get(i).fhirType()));
          }
          String v = expected.get(i).getTextContent();
          if (!Utilities.noString(v)) {
            if (isQuantity(outcome.get(i))) {
              Quantity q = fp.parseQuantityString(v);
              Assertions.assertTrue(outcome.get(i).equalsDeep(q), String.format("Outcome %d: Value should be %s but was %s", i, v, outcome.get(i).toString()));
            } else {
              Assertions.assertTrue((outcome.get(i) instanceof PrimitiveType || outcome.get(i).isPrimitive()), String.format("Outcome %d: Value should be a primitive type but was %s", i, outcome.get(i).fhirType()));
              if (!(v.equals(fpv(outcome.get(i), true)))) {
                System.out.println(name);
                System.out.println(String.format("Outcome %d: Value should be %s but was %s for expression %s", i, v, fpv(outcome.get(i), true), expression));
              }
              assertEquals(v, fpv(outcome.get(i), true), String.format("Outcome %d: Value should be %s but was %s for expression %s", i, v, fpv(outcome.get(i), true), expression));
            }
          }
        }
      }
    }
  }

  /**
   * the test's mode, or else its group's. A group with mode="custom" holds tests of functions that aren't
   * part of FHIRPath (see the group's description) - this engine implements them, so it runs them
   */
  private static String testMode(Element test) {
    if (test.hasAttribute("mode")) {
      return test.getAttribute("mode");
    }
    Node p = test.getParentNode();
    return p instanceof Element && ((Element) p).hasAttribute("mode") ? ((Element) p).getAttribute("mode") : null;
  }

  /**
   * if the test specifies a context, evaluate that first as a preparatory filter, and then evaluate the
   * expression against the single item it selects (it's an error in the test if it selects zero, or more than one)
   */
  private List<Base> evaluateInContext(FHIRPathEngine.FHIRPathEvaluationFrame frame, Base root, String context, ExpressionNode node) {
    if (Utilities.noString(context)) {
      return fp.evaluate(null, frame, root, node);
    }
    List<Base> focus = fp.evaluate(null, frame, root, fp.parse(context));
    if (focus.size() != 1) {
      Assertions.fail(String.format("Context '%s' selected %d items, but must select exactly one", context, focus.size()));
    }
    return fp.evaluate(null, frame, root, root, focus.get(0), node);
  }

  @Test
  @DisplayName("resolveConstant returns a list of Base")
  public void resolveConstantReturnsList() throws IOException {
    final String DUMMY_CONSTANT_1 = "dummyConstant1";
    final String DUMMY_CONSTANT_2 = "dummyConstant2";
    fp.setHostServices(new FHIRPathTestEvaluationServices(context) {
      @Override
      public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {

        return Arrays.asList(
          new StringType(DUMMY_CONSTANT_1).noExtensions(),
          new StringType(DUMMY_CONSTANT_2).noExtensions());
      }
    });

    ExpressionNode expressionNode = fp.parse("%dummyConstant");

    List<Base> result = fp.evaluate(null, expressionNode);
    assertEquals(2, result.size());
    assertEquals(DUMMY_CONSTANT_1, result.get(0).primitiveValue());
    assertEquals(DUMMY_CONSTANT_2, result.get(1).primitiveValue());
  }

  @Test
  public void testEvaluate_Id() {
    Patient input = new Patient();
    input.setId(new IdType("http://base/Patient/123/_history/222"));
    List<Base> results = fp.evaluate(input, "Patient.id");
    assertEquals(1, results.size());
    assertEquals("123", results.get(0).toString());
  }

  @Test
  public void testEvaluate_ToStringOnDateValue() {
    Patient input = new Patient();
    var dtv = new DateType("2024");
    input.setBirthDateElement(dtv);
    List<Base> results = fp.evaluate(input, "Patient.birthDate.toString()");
    assertEquals(1, results.size());
    assertEquals("2024", results.get(0).toString());
  }

  @Test
  public void testEvaluate_ToStringOnExtensionOnlyValue() {
    Patient input = new Patient();
    var dtv = new DateType();
    input.setBirthDateElement(dtv);
    List<Base> results = fp.evaluate(input, "Patient.birthDate.toString()");
    assertEquals(0, results.size());
  }

  // join() on an empty input collection must return an empty collection, not an
  // empty string (FHIRPath: "If the input is empty, the result is empty").
  @Test
  public void testEvaluate_JoinOnEmptyInput() {
    Patient input = new Patient();
    List<Base> results = fp.evaluate(input, "Patient.name.given.join(',')");
    assertEquals(0, results.size());
  }

  @Test
  public void testEvaluate_JoinOnNonEmptyInput() {
    Patient input = new Patient();
    input.addName().addGiven("g1").addGiven("g2");
    List<Base> results = fp.evaluate(input, "Patient.name.given.join(',')");
    assertEquals(1, results.size());
    assertEquals("g1,g2", results.get(0).primitiveValue());
  }

  // split() returns an ordered collection of strings, so first() on its result is legal.
  // Typing it as a singleton raised a spurious FHIRPATH_NOT_A_COLLECTION warning (#2640).
  @Test
  public void testCheck_SplitIsAnOrderedCollection() throws Exception {
    TypeDetails focus = new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    TypeDetails td = fp.checkOnTypes(null, "Resource", "string", focus, fp.parse("'fr-BE'.split('-')"), new ArrayList<>());
    assertEquals(CollectionStatus.ORDERED, td.getCollectionStatus());
  }

  @Test
  public void testCheck_FirstOnSplitIsNotReportedAsNotACollection() throws Exception {
    TypeDetails focus = new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    List<FHIRPathEngine.IssueMessage> warnings = new ArrayList<>();
    fp.checkOnTypes(null, "Resource", "string", focus, fp.parse("'fr-BE'.split('-').first().lower()"), warnings);
    for (FHIRPathEngine.IssueMessage w : warnings) {
      assertNotEquals("FHIRPATH_NOT_A_COLLECTION", w.getId());
    }
  }

  @Test
  public void testEvaluate_FirstOnSplit() throws Exception {
    List<Base> results = fp.evaluate(new Patient(), "'fr-BE'.split('-').first().lower()");
    assertEquals(1, results.size());
    assertEquals("fr", results.get(0).primitiveValue());
  }
}
