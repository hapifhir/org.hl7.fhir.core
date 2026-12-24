package org.hl7.fhir.r4b.test;

import org.apache.commons.lang3.NotImplementedException;
import org.fhir.ucum.UcumException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.r4b.elementmodel.Manager;
import org.hl7.fhir.r4b.elementmodel.Manager.FhirFormat;
import org.hl7.fhir.r4b.fhirpath.ExpressionNode;
import org.hl7.fhir.r4b.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.r4b.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r4b.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.r4b.fhirpath.IHostApplicationServices;
import org.hl7.fhir.r4b.fhirpath.TypeDetails;
import org.hl7.fhir.r4b.formats.JsonParser;
import org.hl7.fhir.r4b.formats.XmlParser;
import org.hl7.fhir.r4b.model.*;
import org.hl7.fhir.r4b.test.utils.TestingUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.tests.FHIRPathTypeWarnings;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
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

import static org.junit.Assert.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class FHIRPathTests {

  public enum TestResultType {
    OK, SYNTAX, SEMANTICS, EXECUTION
  }

  public class FHIRPathTestEvaluationServices implements IHostApplicationServices {

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode)
        throws PathEngineException {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.resolveConstant), when item is element");
    }

    @Override
    public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.resolveConstantType), when item is element");
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      return false;
    }

    @Override
    public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.resolveFunction), when item is element (for " + functionName
              + ")");
    }

    @Override
    public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters)
        throws PathEngineException {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.checkFunction), when item is element");
    }

    @Override
    public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName,
        List<List<Base>> parameters) {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.executeFunction), when item is element");
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
      throw new NotImplementedException(
          "Not done yet (FHIRPathTestEvaluationServices.resolveReference), when item is element");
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
      return TestingUtilities.context().fetchResource(ValueSet.class, url);
    }

    @Override
    public boolean paramIsType(String name, int index) {
      return false;
    }

  }

  private static FHIRPathEngine fp;
  // the static type warnings each test should produce (#2644): tests-fhir-r4b-warnings.xml
  private static FHIRPathTypeWarnings typeWarnings;

  private static List<String> messages(List<FHIRPathEngine.IssueMessage> list) {
    List<String> res = new ArrayList<>();
    for (FHIRPathEngine.IssueMessage m : list) {
      res.add(m.getMessage());
    }
    return res;
  }
  // the hacker group is running (see hacker()): its tests have no recorded type warnings
  private static boolean hackerRun;
  private final Map<String, Resource> resources = new HashMap<String, Resource>();
  private static TimeZone originalTimeZone;

  @AfterAll
  static void restoreTimeZone() {
    // test() changes it. A date without a timezone is read in the default one, so leaving it changed can break tests
    // that run after these and compare dates
    TimeZone.setDefault(originalTimeZone);
  }

  @BeforeAll
  public static void setUp() throws Exception {
    originalTimeZone = TimeZone.getDefault();
    typeWarnings = FHIRPathTypeWarnings.load("r4b");
    fp = new FHIRPathEngine(TestingUtilities.context());
  }

  /**
   * The hacker group in tests-fhir-r4b.xml - expressions written to break engines - is wrapped in a hacker element, so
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
    Document dom = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r4b", "fhirpath", "tests-fhir-r4b.xml"));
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
    Document dom = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r4b", "fhirpath", "tests-fhir-r4b.xml"));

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
  public void test(String name, Element test, String model)
      throws FileNotFoundException, IOException, FHIRException, org.hl7.fhir.exceptions.FHIRException, UcumException {
    // Setting timezone for this test. Grahame is in UTC+11, Travis is in GMT, and
    // I'm here in Toronto, Canada with
    // all my time based tests failing locally...
    TimeZone.setDefault(TimeZone.getTimeZone("UTC+1100"));

    fp.setHostServices(new FHIRPathTestEvaluationServices());
    String input = test.getAttribute("inputfile");
    String expression = XMLUtil.getNamedChild(test, "expression").getTextContent();
    TestResultType fail = TestResultType.OK;
    if ("syntax".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.SYNTAX;
    } else if ("semantic".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.SEMANTICS;
    } else if ("execution".equals(XMLUtil.getNamedChild(test, "expression").getAttribute("invalid"))) {
      fail = TestResultType.EXECUTION;
    }
    ;
    String mode = testMode(test);
    fp.setAllowPolymorphicNames("lenient/polymorphics".equals(mode));
    Resource res = null;

    List<Base> outcome = new ArrayList<Base>();
    // context: a FHIRPath expression evaluated first, as a preparatory filter; the test expression is evaluated on its (single) result
    // contextType: the type(s) to use as the focus when checking the expression - overrides context for type checking
    String testContext = test.getAttribute("context");
    String testContextType = test.getAttribute("contextType");

    System.out.println(name);

    // the check's type warnings, and the evaluation's trace log, are kept on the frame they use. The frame copies the
    // engine's settings, so they're set first (the tests evaluate with the singleton rule enforced)
    fp.setDoNotEnforceAsSingletonRule(false);
    FHIRPathEngine.FHIRPathEvaluationFrame frame = new FHIRPathEngine.FHIRPathEvaluationFrame(fp.getSettings());
    ExpressionNode node = null;
    try {
      node = fp.parse(expression);
      Assertions.assertTrue(fail != TestResultType.SYNTAX,
          String.format("Expected exception didn't occur parsing %s", expression));
    } catch (Exception e) {
      System.out.println("Parsing Error: " + e.getMessage());
      Assertions.assertTrue(fail == TestResultType.SYNTAX,
          String.format("Unexpected exception parsing %s: " + e.getMessage(), expression));
    }

    if (node != null) {
      if (!Utilities.noString(input)) {
        res = resources.get(input);
        if (res == null) {
          if (input.endsWith(".json")) {
            res = new JsonParser().parse(inputStream("r4b", input));
          } else {
            res = new XmlParser().parse(inputStream("r4b", input));
          }
          resources.put(input, res);
        }
      }

      try {
        String rt = res == null ? null : res.getResourceType().toString();
        if (!Utilities.noString(testContextType)) {
          fp.checkOnTypes(res, frame, "Resource", rt, Arrays.asList(testContextType.split("\\|")), node, new ArrayList<>());
        } else if (!Utilities.noString(testContext)) {
          fp.check(res, frame, "Resource", rt, testContext, node);
        } else if (res == null) {
          fp.check(null, frame, null, null, node);
        } else {
          fp.check(res, frame, "Resource", rt, rt, node);
        }
        if (!hackerRun) {
          Assertions.assertEquals(typeWarnings.expected(test.getAttribute("name")), messages(frame.getTypeWarnings()), "The type warnings checking '"+expression+"' (tests-fhir-r4b-warnings.xml)");
        }
        Assertions.assertTrue(fail != TestResultType.SEMANTICS,
            String.format("Expected exception didn't occur checking %s", expression));
      } catch (Exception e) {
        System.out.println("Checking Error: " + e.getMessage());
        Assertions.assertTrue(fail == TestResultType.SEMANTICS,
            String.format("Unexpected exception checking %s: " + e.getMessage(), expression));
        node = null;
      }
    }

    if (node != null) {
      try {
        if ("element".equals(model)) {
          org.hl7.fhir.r4b.elementmodel.Element e = Manager.parse(TestingUtilities.context(), inputStream("r4b", input), input.endsWith(".json") ? FhirFormat.JSON : FhirFormat.XML).get(0).getElement();
          outcome = evaluateInContext(frame, e, testContext, node);
        } else {
          outcome = evaluateInContext(frame, res, testContext, node);
        }
        Assertions.assertTrue(fail == TestResultType.OK,
            String.format("Expected exception didn't occur executing %s", expression));
      } catch (Exception e) {
        System.out.println("Execution Error: " + e.getMessage());
        Assertions.assertTrue(fail == TestResultType.EXECUTION,
            String.format("Unexpected exception executing %s: " + e.getMessage(), expression));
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
      Assertions.assertEquals(outcome.size(), expected.size(), String
          .format("Expected %d objects but found %d for expression %s", expected.size(), outcome.size(), expression));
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
            if ((Utilities.noString(e.getAttribute("type")) || e.getAttribute("type").equals(tn))
                && (Utilities.noString(e.getTextContent()) || e.getTextContent().equals(s))) {
              found = true;
            }
          }
          Assertions.assertTrue(found,
              String.format("Outcome %d: Value %s of type %s not expected for %s", i, s, tn, expression));
        }
      } else {
        for (int i = 0; i < Math.min(outcome.size(), expected.size()); i++) {
          String tn = expected.get(i).getAttribute("type");
          if (!Utilities.noString(tn)) {
            Assertions.assertEquals(tn, outcome.get(i).fhirType(),
                String.format("Outcome %d: Type should be %s but was %s", i, tn, outcome.get(i).fhirType()));
          }
          String v = expected.get(i).getTextContent();
          if (!Utilities.noString(v)) {
            if (isQuantity(outcome.get(i))) {
              Quantity q = fp.parseQuantityString(v);
              Assertions.assertTrue(outcome.get(i).equalsDeep(q),
                  String.format("Outcome %d: Value should be %s but was %s", i, v, outcome.get(i).toString()));
            } else {
              Assertions.assertTrue((outcome.get(i) instanceof PrimitiveType || outcome.get(i).isPrimitive()), String
                  .format("Outcome %d: Value should be a primitive type but was %s", i, outcome.get(i).fhirType()));
              if (!(v.equals(fpv(outcome.get(i), true)))) {
                System.out.println(name);
                System.out.println(String.format("Outcome %d: Value should be %s but was %s for expression %s", i, v,
                    fpv(outcome.get(i), true), expression));
              }
              Assertions.assertEquals(v, fpv(outcome.get(i), true),
                  String.format("Outcome %d: Value should be %s but was %s for expression %s", i, v,
                      fpv(outcome.get(i), true), expression));
            }
          }
        }
      }
    }
  }

  /**
   * if the test specifies a context, evaluate that first as a preparatory filter, and then evaluate the
   * expression against the single item it selects (it's an error in the test if it selects zero, or more than one)
   */
  private List<Base> evaluateInContext(FHIRPathEngine.FHIRPathEvaluationFrame frame, Base root, String testContext, ExpressionNode node) {
    if (Utilities.noString(testContext)) {
      return fp.evaluate(null, frame, root, node);
    }
    List<Base> focus = fp.evaluate(null, frame, root, fp.parse(testContext));
    if (focus.size() != 1) {
      Assertions.fail(String.format("Context '%s' selected %d items, but must select exactly one", testContext, focus.size()));
    }
    return fp.evaluate(null, frame, root, root, focus.get(0), node);
  }

  @Test
  @DisplayName("resolveConstant returns a list of Base")
  public void resolveConstantReturnsList() {
    final String DUMMY_CONSTANT_1 = "dummyConstant1";
    final String DUMMY_CONSTANT_2 = "dummyConstant2";
    fp.setHostServices(new FHIRPathTestEvaluationServices() {
      @Override
      public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode)
          throws PathEngineException {

        return Arrays.asList(new StringType(DUMMY_CONSTANT_1).noExtensions(),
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
  public void testEvaluateToString_Id() {
    Patient input = new Patient();
    input.setId(new IdType("http://base/Patient/123/_history/222"));
    String actual = fp.evaluateToString(input, "Patient.id");
    assertEquals("123", actual);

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

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
    "'100'.toDecimal() = 1 | false",
    "'10'.toDecimal() = 1 | false",
    "'100'.toDecimal() = 100 | true",
    "'1.50'.toDecimal() = 1.5 | true",
    "'1.0'.toDecimal() = 1 | true",
  })
  public void testEvaluate_DecimalEquality(String expression, String expected) throws Exception {
    List<Base> results = fp.evaluate(new Patient(), expression);
    assertEquals(1, results.size());
    assertEquals(expected, results.get(0).primitiveValue());
  }
}
