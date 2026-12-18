package org.hl7.fhir.test;

import java.util.List;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.services.fhirpath.FHIRPathFunctionDefinition;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.testfactory.TestDataHostServices;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The frame's trace log is kept until the application clears it, and the engine passes the frame to the host
 * application services, so that a callback that evaluates FHIRPath again adds to the same log
 */
class FHIRPathFrameTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws Exception {
    fp = new FHIRPathEngine(new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext()));
  }

  @Test
  void theTraceLogIsKeptUntilItIsCleared() {
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(fp.getSettings());
    fp.evaluate(null, frame, new StringType("a"), "trace('first')");
    fp.evaluate(null, frame, new StringType("b"), "trace('second')");
    Assertions.assertEquals("first: a; second: b", frame.getTraceLog());
    frame.clearTraceLog();
    Assertions.assertEquals("", frame.getTraceLog());
    fp.evaluate(null, frame, new StringType("c"), "trace('third')");
    Assertions.assertEquals("third: c", frame.getTraceLog());
  }

  @Test
  void aCallbackGetsTheFrameAndCanEvaluateWithIt() {
    FHIRPathEngine engine = new FHIRPathEngine(fp.getWorker());
    engine.setHostServices(new NestingHost());
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(engine.getSettings());
    List<Base> result = engine.evaluate(null, frame, new StringType("outer"), "%nested.trace('after')");
    Assertions.assertEquals(1, result.size());
    Assertions.assertEquals("inner", result.get(0).primitiveValue());
    // the callback's evaluation added to the same log, and the outer one wasn't cleared by it
    Assertions.assertEquals("during: inner; after: inner", frame.getTraceLog());
  }

  @Test
  void aRegisteredFunctionGetsTheFrameAndCanEvaluateWithIt() {
    FHIRPathEngine engine = new FHIRPathEngine(fp.getWorker());
    engine.setHostServices(new TestDataHostServices(fp.getWorker(), null, null, null).registerFunction(new NestingFunction()));
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(engine.getSettings());
    List<Base> result = engine.evaluate(null, frame, new StringType("outer"), "nested().trace('after')");
    Assertions.assertEquals(1, result.size());
    Assertions.assertEquals("inner", result.get(0).primitiveValue());
    Assertions.assertEquals("during: inner; after: inner", frame.getTraceLog());
  }

  /** nested() is worked out by evaluating FHIRPath again, with the frame of the evaluation that called it */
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

  /** %nested is worked out by evaluating FHIRPath again, with the frame of the evaluation that asked for it */
  private static class NestingHost implements IHostApplicationServices {

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      if (mode == FHIRPathConstantEvaluationMode.EXPLICIT && "nested".equals(name)) {
        return engine.evaluate(appContext, frame, new StringType("inner"), "trace('during')");
      }
      return List.of();
    }

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      throw new Error("the engine should call the version with the frame");
    }

    @Override
    public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      return null;
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      return false;
    }

    @Override
    public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
      return null;
    }

    @Override
    public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {
      return null;
    }

    @Override
    public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
      return null;
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
      return null;
    }

    @Override
    public Base findContainingResource(Object appContext, Base item) {
      return null;
    }

    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
      return false;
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
}
