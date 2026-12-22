package org.hl7.fhir.r5.test;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.context.IWorkerContext;
import org.hl7.fhir.r5.context.SimpleWorkerContext;
import org.hl7.fhir.r5.elementmodel.Manager;
import org.hl7.fhir.r5.elementmodel.Manager.FhirFormat;
import org.hl7.fhir.r5.fhirpath.BaseHostServices;
import org.hl7.fhir.r5.fhirpath.ExpressionNode;
import org.hl7.fhir.r5.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine.FHIRPathEngineSettings;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.r5.fhirpath.FHIRPathFunctionDefinition;
import org.hl7.fhir.r5.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.r5.fhirpath.TypeDetails;
import org.hl7.fhir.r5.formats.JsonParser;
import org.hl7.fhir.r5.formats.XmlParser;
import org.hl7.fhir.r5.model.Base;
import org.hl7.fhir.r5.model.Identifier;
import org.hl7.fhir.r5.model.StringType;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.test.utils.TestingUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Many threads using one engine at once, each with its own frames, must get exactly what one thread gets.
 *
 * The cases are the FHIRPath test cases (tests-fhir-r5.xml), on both models, plus a few that call back into the
 * engine from a host function. First each case is run on one thread, and what it gives is recorded: the type the
 * check gives and its warnings (or its error), and the evaluation's result, in full, and trace log (or its error).
 * Then, in each round, a new engine on a new context - so that every cache starts empty: the context's analysis,
 * ProfileUtilities' child maps, the expression nodes' types, the element model's name indexes - is shared by many
 * threads (more than there are processors), started together. They share the parsed expressions and the input
 * resources too. Each thread runs every case, in its own random order, with its own frames, and half the threads
 * have different settings (FHIR type names that ignore case), so that a frame picking up another's settings shows.
 * Every difference from the recorded result is a failure, as is a thread that doesn't finish (a deadlock).
 *
 * Passing doesn't prove there are no races - only that none showed. To run it harder:
 * -Dfhirpath.concurrency.rounds=200 -Dfhirpath.concurrency.threads=64
 */
class FHIRPathConcurrencyTests {

  private static final int ROUNDS = Integer.getInteger("fhirpath.concurrency.rounds", 2);
  private static final int THREADS = Integer.getInteger("fhirpath.concurrency.threads", Math.max(16, Runtime.getRuntime().availableProcessors() * 2));
  /** how long a round may take before it's taken to be stuck */
  private static final long ROUND_TIMEOUT_MINUTES = 10;
  /** the number of differences reported (all of them are counted) */
  private static final int REPORT_LIMIT = 25;
  /** the settings variants: 0 is as the engine is made, 1 has FHIR type names that ignore case */
  private static final int VARIANTS = 2;

  private static SimpleWorkerContext sharedContext;
  private static List<TestCase> cases;
  /** what one thread gets: [variant][case] */
  private static String[][] expected;

  /** a case: one test, on one model */
  private static class TestCase {
    private final String name;
    private final String expression;
    private final String input;
    private final String model; // object, element, or - (no input)
    private final String context;
    private final String contextType;
    private final boolean skipCheck;
    private final boolean polymorphics;

    private TestCase(String name, String expression, String input, String model, String context, String contextType, boolean skipCheck, boolean polymorphics) {
      this.name = name;
      this.expression = expression;
      this.input = input;
      this.model = model;
      this.context = context;
      this.contextType = contextType;
      this.skipCheck = skipCheck;
      this.polymorphics = polymorphics;
    }
  }

  /** an engine, and what the cases run on, for one round: all made on one thread, then shared */
  private static class Round {
    private final FHIRPathEngine engine;
    private final ExpressionNode[] nodes;
    private final Map<String, Base> objects = new HashMap<>();
    private final Map<String, Base> elements = new HashMap<>();

    private Round() throws IOException {
      SimpleWorkerContext context = new SimpleWorkerContext(sharedContext);
      engine = new FHIRPathEngine(context);
      engine.setHostServices(new ConcurrencyHostServices(context));
      FHIRPathEvaluationFrame frame = frameFor(engine, 0, false);
      nodes = new ExpressionNode[cases.size()];
      for (int i = 0; i < cases.size(); i++) {
        TestCase tc = cases.get(i);
        nodes[i] = engine.parse(frame, tc.expression);
        if (!Utilities.noString(tc.input)) {
          if (!objects.containsKey(tc.input)) {
            objects.put(tc.input, tc.input.endsWith(".json")
                ? new JsonParser().parse(inputStream(tc.input))
                : new XmlParser().parse(inputStream(tc.input)));
          }
          if ("element".equals(tc.model) && !elements.containsKey(tc.input)) {
            elements.put(tc.input, Manager.parse(context, inputStream(tc.input), tc.input.endsWith(".json") ? FhirFormat.JSON : FhirFormat.XML).get(0).getElement());
          }
        }
      }
    }
  }

  @BeforeAll
  static void setUp() throws Exception {
    // as FHIRPathTests does: the dates in the expected outputs assume it
    TimeZone.setDefault(TimeZone.getTimeZone("UTC+1100"));
    sharedContext = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    cases = loadCases();
    Round round = new Round();
    expected = new String[VARIANTS][cases.size()];
    for (int v = 0; v < VARIANTS; v++) {
      FHIRPathEvaluationFrame[] frames = framesFor(round.engine, v);
      for (int i = 0; i < cases.size(); i++) {
        expected[v][i] = run(round, frames, i);
      }
    }
  }

  @Test
  void manyThreadsGetWhatOneThreadGets() throws Exception {
    System.out.println("FHIRPath concurrency: " + cases.size() + " cases, " + THREADS + " threads, " + ROUNDS + " rounds");
    List<String> differences = new ArrayList<>();
    int count = 0;
    for (int r = 0; r < ROUNDS; r++) {
      Round round = new Round();
      ConcurrentLinkedQueue<String> found = new ConcurrentLinkedQueue<>();
      CountDownLatch start = new CountDownLatch(1);
      ExecutorService executor = Executors.newFixedThreadPool(THREADS);
      List<Thread> threads = Collections.synchronizedList(new ArrayList<>());
      try {
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
          final int variant = t % VARIANTS;
          final long seed = ((long) r << 32) + t;
          futures.add(executor.submit(() -> {
            threads.add(Thread.currentThread());
            FHIRPathEvaluationFrame[] frames = framesFor(round.engine, variant);
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < cases.size(); i++) {
              order.add(i);
            }
            Collections.shuffle(order, new Random(seed));
            start.await();
            for (int i : order) {
              String got = run(round, frames, i);
              if (!got.equals(expected[variant][i])) {
                found.add(cases.get(i).name + " (variant " + variant + ", seed " + seed + "):\n  expected: " + expected[variant][i] + "\n  got:      " + got);
              }
            }
            return null;
          }));
        }
        start.countDown();
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(ROUND_TIMEOUT_MINUTES);
        for (Future<?> f : futures) {
          try {
            f.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
          } catch (TimeoutException e) {
            Assertions.fail("Round " + r + " didn't finish in " + ROUND_TIMEOUT_MINUTES + " minutes (a deadlock?):\n" + stacks(threads));
          }
        }
      } finally {
        executor.shutdownNow();
      }
      count += found.size();
      for (String s : found) {
        if (differences.size() < REPORT_LIMIT) {
          differences.add("round " + r + ": " + s);
        }
      }
    }
    Assertions.assertEquals(0, count, count + " results differed from one thread's. The first ones:\n" + String.join("\n", differences));
  }

  // --- running a case ---------------------------------------------------------------------------------

  /**
   * What the case gives: the check's type and warnings (or error), then the evaluation's result and trace log (or
   * error). As FHIRPathTests does, a case whose check fails isn't evaluated
   */
  private static String run(Round round, FHIRPathEvaluationFrame[] frames, int index) {
    TestCase tc = cases.get(index);
    FHIRPathEngine fp = round.engine;
    FHIRPathEvaluationFrame frame = frames[tc.polymorphics ? 1 : 0];
    ExpressionNode node = round.nodes[index];
    Base res = Utilities.noString(tc.input) ? null : round.objects.get(tc.input);
    StringBuilder b = new StringBuilder();
    if (!tc.skipCheck) {
      try {
        String rt = res == null ? null : res.fhirType();
        TypeDetails td;
        if (!Utilities.noString(tc.contextType)) {
          td = fp.checkOnTypes(res, frame, rt, rt, Arrays.asList(tc.contextType.split("\\|")), node, new ArrayList<>());
        } else if (!Utilities.noString(tc.context)) {
          td = fp.check(res, frame, rt, rt, tc.context, node);
        } else if (res == null) {
          td = fp.check(null, frame, null, null, node);
        } else {
          td = fp.check(res, frame, rt, rt, rt, node);
        }
        b.append("check: ").append(td == null ? "null" : td.describe());
        for (FHIRPathEngine.IssueMessage m : frame.getTypeWarnings()) {
          b.append(" | ").append(m.getMessage());
        }
      } catch (Exception e) {
        return b.append("check error: ").append(error(e)).toString();
      }
    }
    Base root = "element".equals(tc.model) ? round.elements.get(tc.input) : res;
    frame.clearTraceLog();
    try {
      List<Base> outcome;
      if (Utilities.noString(tc.context)) {
        outcome = fp.evaluate(null, frame, root, node);
      } else {
        List<Base> focus = fp.evaluate(null, frame, root, fp.parse(frame, tc.context));
        if (focus.size() != 1) {
          return b.append("; context selected ").append(focus.size()).toString();
        }
        outcome = fp.evaluate(null, frame, root, root, focus.get(0), node);
      }
      b.append("; result:");
      for (Base item : outcome) {
        b.append(' ');
        describe(b, item, 0);
      }
    } catch (Exception e) {
      b.append("; evaluation error: ").append(error(e));
    }
    return b.append("; log: ").append(frame.getTraceLog()).toString();
  }

  private static String error(Exception e) {
    return e.getClass().getSimpleName() + ": " + e.getMessage();
  }

  /** an item, in full: its type, and its value or its children (a few levels deep) */
  private static void describe(StringBuilder b, Base item, int depth) {
    b.append(item.fhirType());
    if (item.isPrimitive()) {
      b.append('=').append(item.primitiveValue());
    }
    if (depth < 4 && !item.isPrimitive()) {
      b.append('{');
      if (item instanceof org.hl7.fhir.r5.elementmodel.Element e) {
        if (e.hasChildren()) {
          for (org.hl7.fhir.r5.elementmodel.Element child : e.getChildren()) {
            b.append(child.getName()).append(':');
            describe(b, child, depth + 1);
            b.append(',');
          }
        }
      } else {
        for (org.hl7.fhir.r5.model.Property p : item.children()) {
          for (Base child : p.getValues()) {
            b.append(p.getName()).append(':');
            describe(b, child, depth + 1);
            b.append(',');
          }
        }
      }
      b.append('}');
    }
  }

  /** a thread's frames for a settings variant: [0] as the variant is, [1] with polymorphic names allowed */
  private static FHIRPathEvaluationFrame[] framesFor(FHIRPathEngine engine, int variant) {
    return new FHIRPathEvaluationFrame[] { frameFor(engine, variant, false), frameFor(engine, variant, true) };
  }

  private static FHIRPathEvaluationFrame frameFor(FHIRPathEngine engine, int variant, boolean polymorphics) {
    FHIRPathEngineSettings settings = engine.getSettings().copy();
    settings.setFhirPathTypesCaseInsensitive(variant == 1);
    settings.setAllowPolymorphicNames(polymorphics);
    // a run that is slow because the machine is busy mustn't give a different answer: no time limits that matter
    settings.setMaxExecutionMillis(TimeUnit.MINUTES.toMillis(ROUND_TIMEOUT_MINUTES));
    settings.setRegexTimeoutMillis(TimeUnit.MINUTES.toMillis(1));
    return new FHIRPathEvaluationFrame(settings);
  }

  private static String stacks(List<Thread> threads) {
    StringBuilder b = new StringBuilder();
    synchronized (threads) {
      for (Thread t : threads) {
        b.append(t.getName()).append(" (").append(t.getState()).append(")\n");
        for (StackTraceElement e : t.getStackTrace()) {
          b.append("    at ").append(e).append('\n');
        }
      }
    }
    return b.toString();
  }

  // --- the cases --------------------------------------------------------------------------------------

  /**
   * The tests in tests-fhir-r5.xml's groups (not the hacker group), on each model, as FHIRPathTests runs them, less
   * the ones whose answer isn't fixed (now(), today(), timeOfDay()), the ones that use the terminology server, the
   * CDA ones (they need the CDA packages), and the syntax errors (nothing is shared until an expression parses).
   * Plus the cases that call back into the engine, through the host's nested() function
   */
  private static List<TestCase> loadCases() throws Exception {
    Document dom = XMLUtil.parseToDom(TestingUtilities.loadTestResource("r5", "fhirpath", "tests-fhir-r5.xml"));
    List<Element> tests = new ArrayList<>();
    List<Element> groups = new ArrayList<>();
    XMLUtil.getNamedChildren(dom.getDocumentElement(), "group", groups);
    for (Element g : groups) {
      XMLUtil.getNamedChildren(g, "test", tests);
      XMLUtil.getNamedChildren(g, "modeTest", tests);
    }
    List<TestCase> res = new ArrayList<>();
    for (Element test : tests) {
      Element exp = XMLUtil.getNamedChild(test, "expression");
      String expression = exp.getTextContent();
      String mode = testMode(test);
      if ("syntax".equals(exp.getAttribute("invalid")) || "cda".equals(mode) || unfixedOrTerminology(expression)) {
        continue;
      }
      String input = test.getAttribute("inputfile");
      List<String> models = Utilities.noString(input) ? Arrays.asList("-") : "element".equals(mode) ? Arrays.asList("element") : Arrays.asList("object", "element");
      for (String model : models) {
        res.add(new TestCase(test.getAttribute("name") + " [" + model + "]", expression, input, model, test.getAttribute("context"),
            test.getAttribute("contextType"), "true".equals(test.getAttribute("skipStaticCheck")), "lenient/polymorphics".equals(mode)));
      }
    }
    res.add(new TestCase("nested", "nested().trace('after')", null, "-", null, null, false, false));
    res.add(new TestCase("nested twice", "nested().trace('between') | nested().trace('last')", null, "-", null, null, false, false));
    res.add(new TestCase("nested on input", "Patient.name.given.first().trace('given') | nested()", "patient-example.xml", "object", null, null, false, false));
    return res;
  }

  private static boolean unfixedOrTerminology(String expression) {
    for (String s : new String[] { "now()", "today()", "timeOfDay()", "memberOf(", "%terminologies", "expand(", "validateVS(", "translate(", "subsumes", "lookup(" }) {
      if (expression.contains(s)) {
        return true;
      }
    }
    return false;
  }

  private static String testMode(Element test) {
    if (test.hasAttribute("mode")) {
      return test.getAttribute("mode");
    }
    Node p = test.getParentNode();
    return p instanceof Element && ((Element) p).hasAttribute("mode") ? ((Element) p).getAttribute("mode") : null;
  }

  private static InputStream inputStream(String input) throws IOException {
    try (InputStream in = TestingUtilities.loadTestResourceStream("r5", input)) {
      return new java.io.ByteArrayInputStream(in.readAllBytes());
    }
  }

  // --- the host ---------------------------------------------------------------------------------------

  /** as FHIRPathTests' host (without the terminology functions), plus nested(); safe to share between threads */
  private static class ConcurrencyHostServices extends BaseHostServices {

    private ConcurrencyHostServices(IWorkerContext context) {
      super(context);
      registerFunction(new NestingFunction());
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      return false;
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
      throw new FHIRException("Not done (resolveReference)");
    }

    @Override
    public Base findContainingResource(Object appContext, Base item) {
      return null;
    }

    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
      if (url.equals("http://hl7.org/fhir/StructureDefinition/Patient")) {
        return true;
      }
      if (url.equals("http://hl7.org/fhir/StructureDefinition/Person")) {
        return false;
      }
      throw new FHIRException("unknown profile " + url);
    }

    @Override
    public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
      return null;
    }

    @Override
    public boolean paramIsType(String name, int index) {
      return false;
    }
  }

  /** nested(): evaluates FHIRPath again, with the frame of the evaluation that called it, which adds to its trace log */
  private static class NestingFunction extends FHIRPathFunctionDefinition {
    @Override
    public String name() {
      return "nested";
    }

    @Override
    public FunctionDetails details() {
      return new FunctionDetails("evaluates FHIRPath again", 0, 0);
    }

    @Override
    public TypeDetails check(FHIRPathEngine engine, Object appContext, TypeDetails focus, List<TypeDetails> parameters) {
      return new TypeDetails(CollectionStatus.SINGLETON, "string");
    }

    @Override
    public List<Base> execute(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, List<Base> focus, List<List<Base>> parameters) {
      return engine.evaluate(appContext, frame, new StringType("inner"), "trace('during')");
    }

    @Override
    public List<Base> execute(FHIRPathEngine engine, Object appContext, List<Base> focus, List<List<Base>> parameters) {
      throw new Error("BaseHostServices should call the version with the frame");
    }
  }
}
