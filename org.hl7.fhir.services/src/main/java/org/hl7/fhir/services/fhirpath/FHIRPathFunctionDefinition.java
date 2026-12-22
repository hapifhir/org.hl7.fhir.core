package org.hl7.fhir.services.fhirpath;

import org.hl7.fhir.model.Base;

import java.util.List;

public abstract class FHIRPathFunctionDefinition {
  public abstract String name();

  public abstract FHIRPathUtilityClasses.FunctionDetails details();

  public abstract TypeDetails check(FHIRPathEngine engine, Object appContext, TypeDetails focus, List<TypeDetails> parameters);

  public abstract List<Base> execute(FHIRPathEngine engine, Object appContext, List<Base> focus, List<List<Base>> parameters);

  /**
   * as execute(engine, appContext, focus, parameters), with the frame of the evaluation, to pass to the engine if the
   * function evaluates FHIRPath again. BaseHostServices calls this; by default, it calls the version without the frame
   */
  public List<Base> execute(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, List<Base> focus, List<List<Base>> parameters) {
    return execute(engine, appContext, focus, parameters);
  }
}
