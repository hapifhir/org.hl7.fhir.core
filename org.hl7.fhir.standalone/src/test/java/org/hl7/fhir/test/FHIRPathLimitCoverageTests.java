package org.hl7.fhir.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.Bundle.BundleType;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Composition;
import org.hl7.fhir.model.core.Observation;
import org.hl7.fhir.model.core.Patient;
import org.hl7.fhir.model.core.Reference;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Function;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Operation;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.ExecutionLimits;
import org.hl7.fhir.utilities.LimitedExecutionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Every FHIRPath function and operator has a decision recorded here about how the run's {@link ExecutionLimits} apply to
 * it. A function or operator added to {@link Function} or {@link Operation} without one fails
 * {@link #everyFunctionHasADecision()} or {@link #everyOperationHasADecision()}, so whoever adds it has to decide.
 * <p/>
 * The checks in FHIRPathEngine.execute(), before and after every node, cover most of the work an expression does. A
 * function needs checks of its own only when it does a lot of work, or makes a lot, inside one call. Each decision is
 * one of these:
 * <ul>
 *   <li>{@link TooManyItems}: the function can make a big collection. Under a small item limit, the expression fails
 *   with the items limit</li>
 *   <li>{@link TooLong}: the function can make a long string. Under a small string limit, the expression fails with
 *   the string limit</li>
 *   <li>{@link ChargesWork}: the function does a lot of work in one call (it compares every item with every other, or
 *   loops over a document for each item). Its loops have to charge that work to the run's clock, so the expression has
 *   to charge at least a minimum number of units of work. This is counted rather than timed, so it doesn't depend on
 *   how fast the machine is. The checks in execute() alone charge very little (see
 *   {@link #theChecksInExecuteAloneChargeLittleWork()}), so only checks inside the function's loops can reach the
 *   minimum</li>
 *   <li>{@link LogLimited}: the function adds to the trace log. Under a small string limit, the log stops growing at
 *   that limit (the expression doesn't fail: the log is only for diagnosis)</li>
 *   <li>{@link Exempt}: the function doesn't need checks of its own, for the reason given</li>
 * </ul>
 */
class FHIRPathLimitCoverageTests {

  /** the item limit for the TooManyItems cases */
  private static final int ITEM_LIMIT = 100;
  /** the string limit for the TooLong and LogLimited cases */
  private static final int STRING_LIMIT = 100;
  /** how many items there are in the collections the ChargesWork cases use (identifiers, and sections and entries in the document) */
  private static final int N = 1000;
  /**
   * The least work a function that compares every item with every other has to charge, with N items. These functions
   * do between N²/2 and 2N² comparisons, and the checks in execute() alone charge a few units of work
   */
  private static final long QUADRATIC = (long) N * N / 4;

  /** a string of 75 characters: under STRING_LIMIT, but two of them aren't */
  private static final String SEVENTY_FIVE = "'" + "a".repeat(75) + "'";
  /** a string of 150 characters, which makes more than ITEM_LIMIT items when split into characters */
  private static final String ONE_HUNDRED_FIFTY = "'" + "a".repeat(150) + "'";

  // the reasons a function or operator doesn't need checks of its own

  private static final String SCALAR = "Works on one item, or does a fixed amount of work: the checks in execute(), before it and on its result, are enough";
  private static final String LINEAR = "One pass over its input, and its result is no bigger than its input and arguments: the checks in execute(), "
      + "before it and on its result, are enough";
  private static final String PREDICATE = "Evaluates its arguments through execute() (once for each item, if it loops), and execute() checks "
      + "the limits each time";
  private static final String NOT_LONGER = "Makes a string no longer than its input (or a fixed multiple of it, for a single item), and its input "
      + "has already been checked";
  private static final String REGEX = "Limited by RegexTimeout's own timeout (regexTimeoutMillis), not by the run's budget. Each call is "
      + "limited, and execute() checks the run's limits between calls";
  private static final String HOST = "Calls the host or the terminology server, and checks the run's limits before each call. Testing "
      + "this needs a host";
  private static final String DOCUMENT_TX = "Loops over the document's entries, checking the run's limits as it goes, and reads the clock "
      + "before each call to the terminology server. Testing this needs a terminology server";
  private static final String DOCUMENT_ONE = "Works on one item: at most a pass over its document, and its loops check the run's limits";
  private static final String CUSTOM = "Implemented by the host (IHostApplicationServices.executeFunction): its limits are the host's "
      + "responsibility";
  private static final String INDEXER = "Isn't called by name: it's the [n] indexer, which picks one item";

  private sealed interface Coverage permits TooManyItems, TooLong, ChargesWork, LogLimited, Exempt {}

  private record TooManyItems(String expression) implements Coverage {}

  private record TooLong(String expression) implements Coverage {}

  /** the expression is evaluated on the patient with N identifiers, or on the document with N sections and entries */
  private record ChargesWork(String expression, long minimum, boolean onDocument) implements Coverage {}

  private record LogLimited(String expression) implements Coverage {}

  private record Exempt(String reason) implements Coverage {}

  private static final Map<Function, Coverage> FUNCTIONS = new EnumMap<>(Function.class);
  private static final Map<Operation, Coverage> OPERATIONS = new EnumMap<>(Operation.class);

  static {
    // these compare every item with every other: their loops have to charge the work to the clock (distinct() and
    // isDistinct() compare primitives by their equality keys, in one pass: complex values are compared pair-wise)
    function(Function.Distinct, work("identifier.distinct()"));
    function(Function.IsDistinct, work("identifier.isDistinct()"));
    function(Function.SubsetOf, work("identifier.value.subsetOf(%rootResource.identifier.value)"));
    function(Function.SupersetOf, work("identifier.value.supersetOf(%rootResource.identifier.value)"));
    function(Function.Union, work("identifier.value.union(%rootResource.identifier.value)"));
    function(Function.Intersect, work("identifier.value.intersect(%rootResource.identifier.value)"));
    function(Function.Exclude, work("identifier.value.exclude(%rootResource.identifier.value)"));
    // each round compares what it found with everything found so far
    function(Function.Repeat, work("identifier.value.repeat($this)"));
    // n log n comparisons
    function(Function.Sort, work("identifier.value.sort()", N));

    // these loop over a document for each item
    function(Function.Section, documentWork("section('http://example.org/sections', 's1', 0, '*').count()"));
    function(Function.Entry, documentWork("section('http://example.org/sections', 's1', 0, '*').entry('http://loinc.org', 'x').count()"));
    function(Function.Resources, documentWork("resources('http://loinc.org', 'x').count()"));
    function(Function.HasCoding, documentWork("entry.resource.code.hasCoding('http://loinc.org', 'x')"));
    exempt(DOCUMENT_TX, Function.EntryIn, Function.ResourcesIn);
    exempt(DOCUMENT_ONE, Function.SameSubject, Function.IsKnown, Function.HasData);

    // these can make a collection bigger than what they start with
    function(Function.Select, items("identifier.select(value | system)"));
    function(Function.Combine, items("identifier.value.combine(%rootResource.identifier.system)"));
    function(Function.Children, items("identifier.children()"));
    function(Function.Descendants, items("descendants()"));
    function(Function.ToChars, items(ONE_HUNDRED_FIFTY + ".toChars()"));
    function(Function.Split, items("'" + "a,".repeat(150) + "'.split(',')"));

    // these can make a string longer than what they start with
    function(Function.Join, tooLong(SEVENTY_FIVE + ".toChars().join('-')"));
    function(Function.Replace, tooLong("'aaaaaaaaaa'.replace('a', 'bbbbbbbbbbbb')"));
    function(Function.ReplaceMatches, tooLong("'aaaaaaaaaa'.replaceMatches('(?:)', 'bbbbbbbbbb')"));
    function(Function.Encode, tooLong(SEVENTY_FIVE + ".encode('hex')"));
    function(Function.Escape, tooLong("'" + "<".repeat(30) + "'.escape('html')"));

    // adds to the trace log: every identifier, for every identifier
    function(Function.Trace, new LogLimited("identifier.select(%rootResource.identifier.value.trace('ids'))"));

    // doesn't need checks of its own
    exempt(PREDICATE, Function.Where, Function.All, Function.Exists, Function.Aggregate, Function.Iif, Function.Coalesce,
        Function.Check, Function.DefineVariable);
    exempt(LINEAR, Function.Empty, Function.Not, Function.Count, Function.As, Function.Is, Function.OfType, Function.Type,
        Function.Tail, Function.Skip, Function.Take, Function.Extension, Function.AllFalse, Function.AnyFalse, Function.AllTrue,
        Function.AnyTrue, Function.HtmlChecks1, Function.HtmlChecks2, Function.Debug);
    exempt(SCALAR, Function.Single, Function.First, Function.Last, Function.IndexOf, Function.StartsWith, Function.EndsWith,
        Function.Contains, Function.Length, Function.Today, Function.Now, Function.HasValue, Function.Comparable,
        Function.hasTemplateIdOf, Function.ConvertsToBoolean, Function.ConvertsToInteger, Function.ConvertsToString,
        Function.ConvertsToDecimal, Function.ConvertsToQuantity, Function.ConvertsToDateTime, Function.ConvertsToDate,
        Function.ConvertsToTime, Function.ToBoolean, Function.ToInteger, Function.ToString, Function.ToDecimal,
        Function.ToQuantity, Function.ToDateTime, Function.ToDate, Function.ToTime, Function.Round, Function.Sqrt, Function.Abs,
        Function.Ceiling, Function.Exp, Function.Floor, Function.Ln, Function.Log, Function.Power, Function.Truncate,
        Function.LowBoundary, Function.HighBoundary, Function.Precision);
    exempt(NOT_LONGER, Function.Upper, Function.Lower, Function.Substring, Function.Trim, Function.Decode, Function.Unescape);
    exempt(REGEX, Function.Matches, Function.MatchesFull);
    exempt(HOST, Function.Resolve, Function.MemberOf, Function.ConformsTo);
    exempt(CUSTOM, Function.Custom);
    exempt(INDEXER, Function.Item);

    // operators that compare every item with every other
    operation(Operation.Union, work("identifier.value | %rootResource.identifier.value"));
    operation(Operation.Equivalent, work("identifier.value ~ %rootResource.identifier.value"));
    operation(Operation.NotEquivalent, work("identifier.value !~ %rootResource.identifier.value"));
    operation(Operation.Contains, work("identifier.value contains %rootResource.identifier.value"));

    // operators that make strings
    operation(Operation.Plus, tooLong(SEVENTY_FIVE + " + " + SEVENTY_FIVE));
    operation(Operation.Concatenate, tooLong(SEVENTY_FIVE + " & " + SEVENTY_FIVE));

    // operators that don't need checks of their own
    operation(Operation.MemberOf, new Exempt(HOST));
    operation(Operation.In, new Exempt("Its left side has to be a single item, so it's one pass over its right side"));
    operation(Operation.Equals, new Exempt("Compares the two collections item by item, in order: one pass"));
    operation(Operation.NotEquals, new Exempt("Compares the two collections item by item, in order: one pass"));
    for (Operation o : List.of(Operation.LessThan, Operation.Greater, Operation.LessOrEqual, Operation.GreaterOrEqual, Operation.Is,
        Operation.As, Operation.Or, Operation.And, Operation.Xor, Operation.Implies, Operation.Times, Operation.DivideBy,
        Operation.Minus, Operation.Div, Operation.Mod)) {
      operation(o, new Exempt(SCALAR));
    }
  }

  private static TooManyItems items(String expression) {
    return new TooManyItems(expression);
  }

  private static TooLong tooLong(String expression) {
    return new TooLong(expression);
  }

  private static ChargesWork work(String expression) {
    return new ChargesWork(expression, QUADRATIC, false);
  }

  private static ChargesWork work(String expression, long minimum) {
    return new ChargesWork(expression, minimum, false);
  }

  /** a document function, on the document: it loops over the N sections or entries, so it has to charge at least N */
  private static ChargesWork documentWork(String expression) {
    return new ChargesWork(expression, N, true);
  }

  private static void function(Function f, Coverage coverage) {
    if (FUNCTIONS.put(f, coverage) != null) {
      throw new IllegalStateException("Two decisions for the function " + f);
    }
  }

  private static void exempt(String reason, Function... functions) {
    for (Function f : functions) {
      function(f, new Exempt(reason));
    }
  }

  private static void operation(Operation o, Coverage coverage) {
    if (OPERATIONS.put(o, coverage) != null) {
      throw new IllegalStateException("Two decisions for the operator " + o);
    }
  }

  /** a budget that counts the work charged to its clock, and has no limits */
  private static final class CountingLimits extends ExecutionLimits {
    private long work;

    CountingLimits() {
      super(0, 0, 0, 0);
    }

    @Override
    public boolean isOutOfTime(long workUnit) {
      work += Math.max(workUnit, 1);
      return super.isOutOfTime(workUnit);
    }

    @Override
    public boolean isOutOfTimeNow() {
      work++;
      return super.isOutOfTimeNow();
    }

    long getWork() {
      return work;
    }
  }

  private static FHIRPathEngine fp;
  /** a patient with N identifiers, each with a different value */
  private static Patient big;
  /** a patient with 60 identifiers, each with a system and a value: under ITEM_LIMIT, but their system and value together aren't */
  private static Patient small;
  /** a document with N sections, each with an entry: an Observation, whose code is a CodeableConcept */
  private static Bundle document;

  @BeforeAll
  static void setUp() throws IOException {
    fp = new FHIRPathEngine(new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing());
    big = new Patient();
    for (int i = 0; i < N; i++) {
      big.addIdentifier().setValue("id" + i);
    }
    small = new Patient();
    for (int i = 0; i < 60; i++) {
      small.addIdentifier().setSystem("http://example.org/ids").setValue("id" + i);
    }
    document = new Bundle();
    document.setType(BundleType.DOCUMENT);
    Composition comp = new Composition();
    comp.setId("comp");
    document.addEntry().setFullUrl("http://example.org/fhir/Composition/comp").setResource(comp);
    for (int i = 0; i < N; i++) {
      Observation obs = new Observation();
      obs.setId("o" + i);
      obs.setCode(new CodeableConcept().addCoding(new Coding("http://loinc.org", "1234-5", null)));
      document.addEntry().setFullUrl("http://example.org/fhir/Observation/o" + i).setResource(obs);
      comp.addSection().setCode(new CodeableConcept().addCoding(new Coding("http://example.org/sections", "s1", null)))
        .addEntry(new Reference().setReference("Observation/o" + i));
    }
  }

  private static LimitedExecutionContext run(ExecutionLimits limits) {
    return new LimitedExecutionContext(limits) {};
  }

  private static List<Base> evaluate(LimitedExecutionContext run, Resource resource, String expression) {
    return fp.evaluate(run, resource, resource, resource, fp.parse(expression));
  }

  /** as evaluate(run, resource, expression), with the frame the trace log goes to */
  private static List<Base> evaluate(LimitedExecutionContext run, FHIRPathEngine.FHIRPathEvaluationFrame frame, Resource resource, String expression) {
    return fp.evaluate(run, frame, resource, resource, resource, fp.parse(expression));
  }

  @Test
  void everyFunctionHasADecision() {
    List<Function> missing = Arrays.stream(Function.values()).filter(f -> !FUNCTIONS.containsKey(f)).toList();
    assertTrue(missing.isEmpty(), "No decision about execution limits for the functions " + missing
        + ": add each to FUNCTIONS, with a case that shows its limit applies, or the reason it doesn't need one");
  }

  @Test
  void everyOperationHasADecision() {
    List<Operation> missing = Arrays.stream(Operation.values()).filter(o -> !OPERATIONS.containsKey(o)).toList();
    assertTrue(missing.isEmpty(), "No decision about execution limits for the operators " + missing
        + ": add each to OPERATIONS, with a case that shows its limit applies, or the reason it doesn't need one");
  }

  /** if the checks in execute() charged anything like the ChargesWork minimums, those cases would prove nothing */
  @Test
  void theChecksInExecuteAloneChargeLittleWork() {
    CountingLimits limits = new CountingLimits();
    evaluate(run(limits), big, "identifier.value.count()");
    assertTrue(limits.getWork() < N, "a linear expression charged " + limits.getWork() + " units of work");
    limits = new CountingLimits();
    evaluate(run(limits), document, "entry.count()");
    assertTrue(limits.getWork() < N, "a linear expression on the document charged " + limits.getWork() + " units of work");
  }

  static Stream<Arguments> cases() {
    Stream<Arguments> functions = FUNCTIONS.entrySet().stream()
        .filter(e -> !(e.getValue() instanceof Exempt))
        .map(e -> Arguments.of("function " + e.getKey(), e.getValue()));
    Stream<Arguments> operations = OPERATIONS.entrySet().stream()
        .filter(e -> !(e.getValue() instanceof Exempt))
        .map(e -> Arguments.of("operator " + e.getKey(), e.getValue()));
    return Stream.concat(functions, operations);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void theLimitsApply(String name, Coverage coverage) {
    if (coverage instanceof TooManyItems c) {
      LimitedExecutionContext run = run(new ExecutionLimits(0, 0, ITEM_LIMIT, 0));
      FHIRException e = assertThrows(FHIRException.class, () -> evaluate(run, small, c.expression()),
          name + " made more than " + ITEM_LIMIT + " items without failing");
      assertTrue(e.getMessage().contains("more than " + ITEM_LIMIT + " items"), e.getMessage());
    } else if (coverage instanceof TooLong c) {
      LimitedExecutionContext run = run(new ExecutionLimits(0, 0, 0, STRING_LIMIT));
      FHIRException e = assertThrows(FHIRException.class, () -> evaluate(run, small, c.expression()),
          name + " made a string of more than " + STRING_LIMIT + " characters without failing");
      assertTrue(e.getMessage().contains("string of more than " + STRING_LIMIT), e.getMessage());
    } else if (coverage instanceof ChargesWork c) {
      CountingLimits limits = new CountingLimits();
      evaluate(run(limits), c.onDocument() ? document : big, c.expression());
      assertTrue(limits.getWork() >= c.minimum(), name + " charged " + limits.getWork() + " units of work to the clock, and should "
          + "have charged at least " + c.minimum() + ": do its loops call checkLimits with the work they do?");
    } else if (coverage instanceof LogLimited c) {
      LimitedExecutionContext run = run(new ExecutionLimits(0, 0, 0, STRING_LIMIT));
      FHIRPathEngine.FHIRPathEvaluationFrame frame = new FHIRPathEngine.FHIRPathEvaluationFrame(fp.getSettings());
      assertDoesNotThrow(() -> evaluate(run, frame, small, c.expression()));
      String log = frame.getTraceLog();
      assertTrue(log.length() > 0 && log.length() <= STRING_LIMIT, name + " made a log of " + log.length() + " characters");
      assertTrue(log.endsWith("…"), "the log should end with an ellipsis, where it was cut: " + log);
    }
  }
}
