package org.hl7.fhir.services.fhirpath;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;

import java.util.List;

/**
 * This interface allows the application making use of a FHIRPathEngine to provide
 * additional services that can be used in the FHIRPath statements. The services fall into
 * two categories: extending the FHIRPath engine with types, constants and functions, and
 * performing work that the FHIRPath engine doesn't know how to do itself
 *
 * Functionality:
 *  * resolveConstant()/resolveConstantType() - register constants
 *  * log() - do something when .log() is used in the FHIRPath statement
 *  * resolveFunction() / checkFunction() / executeFunction() - allow the application to define FHIRPath functions of it's own
 *  * resolveReference() - called when a FHIRPath statement uses 'resolve()' so the host application can attempt to resolve the reference
 *  * resolveValueSet() - called when memberOf() is used
 *  * conformsToProfile() - check that the content conforms to the stated profile. Used by the ValidationEngine - not generally suitable for applications to provide their own interface
 *  * paramIsType() - used when the FHIRPath statement
 *
 *  Note that his used to be called IEvaluationContext in the FHIRPathEngine class, but was renamed
 *  due to a broken interface - see comments at https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/6.6.0
 *
 * Frames and threads: the callbacks made while evaluating an expression (resolveConstant, executeFunction,
 * resolveReference, conformsToProfile and resolveValueSet) each have a version that is also passed the frame of the
 * evaluation (see FHIRPathEngine.FHIRPathEvaluationFrame). The engine calls those versions, and by default they call
 * the versions without the frame. An implementation that evaluates FHIRPath again during a callback should override
 * the frame version and pass the frame on to the engine, so that the evaluation it makes has the same settings, and
 * adds to the same trace log. An engine can be used on more than one thread at once, so if the application uses the
 * engine (or the validator, which calls these through its engine) from more than one thread, the implementation MUST
 * be thread safe: these methods can be called at the same time from different threads, for different evaluations,
 * and what they're passed (appContext, the frame) is what tells those apart.
 *
 * The callbacks made while checking types (resolveConstantType, checkFunction, resolveFunction and paramIsType) must
 * not call back into the engine: by the time they are called, the engine has already checked the parameters, and
 * anything else they need should be worked out by the application before the check
 */

public interface IHostApplicationServices {

  /**
   * A constant reference - e.g. a reference to a name that must be resolved in context.
   *
   * resolveConstant is invoked under 3 different circumstances, which are reflected in the mode parameter:
   *  * an explicit constant of the form %{token}, where the token isn't a known internal constant
   *  * every evaluation of any expression to allow the Host Application to decide whether to interpret the expression as a constant even if it is not explicitly a constant
   *  * at the start of evaluating an expression if the focus provided by the application when invoking the expression is {}
   *
   * The return value is a List<Base> - a collection, though most constants are singleton values
   *
   * note that variables created using defineVariable() in the FHIRPath expressions will not be processed by resolveConstant (or resolveConstantType)
   *
   * @param appContext - application context passed into the FHIRPath engine when first executed
   * @param name - name reference to resolve. if mode = EXPLICIT, the % will NOT be in the name
   * @param mode - what situation the reference comes from - see the documentation for @FHIRPathConstantEvaluationMode
   * @return the value of the constant , or an empty list, though the host application can choose to throw an exception
   */
  public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException;

  /**
   * as resolveConstant(engine, appContext, name, mode), with the frame of the evaluation, to pass to the engine if
   * this evaluates FHIRPath again. The engine calls this; by default, it calls the version without the frame
   */
  public default List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    return resolveConstant(engine, appContext, name, mode);
  }


  /**
   * Compile time support for a constant reference - e.g. a reference to a name that must be resolved in context.
   *
   * resolveConstant is invoked under 3 different circumstances, which are reflected in the mode parameter:
   *  * an explicit constant of the form %{token}, where the token isn't a known internal constant
   *  * every evaluation of any expression to allow the Host Application to decide whether to interpret the expression as a constant even if it is not explicitly a constant
   *  * at the start of evaluating an expression if the focus provided by the application when invoking the expression is {}
   *
   * The return value is a TypeDetails - a collection, though most constants are singleton values
   *
   * note that variables created using defineVariable() in the FHIRPath expressions will not be processed by resolveConstant (or resolveConstantType)
   *
   * @param appContext - application context passed into the FHIRPath engine when first executed
   * @param name - name reference to resolve. if mode = EXPLICIT, the % will NOT be in the name
   * @param mode - what situation the reference comes from - see the documentation for @FHIRPathConstantEvaluationMode
   * @return the type of the constant, or null, though the host application can choose to throw an exception
   */
  public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException;

  /**
   * when the .log() function is called
   *
   * @param argument
   * @param focus
   * @return
   */
  public boolean log(String argument, List<Base> focus);

  // extensibility for functions

  /**
   * @param functionName
   * @return null if the function is not known
   */
  public FHIRPathUtilityClasses.FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName);

  /**
   * Check the function parameters, and throw an error if they are incorrect, or return the type for the function
   *
   * @param functionName
   * @param parameters
   * @return
   */
  public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException;

  /**
   * @param appContext
   * @param functionName
   * @param parameters
   * @return
   */
  public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters);

  /**
   * as executeFunction(engine, appContext, focus, functionName, parameters), with the frame of the evaluation, to
   * pass to the engine if this evaluates FHIRPath again. The engine calls this; by default, it calls the version
   * without the frame
   */
  public default List<Base> executeFunction(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, List<Base> focus, String functionName, List<List<Base>> parameters) {
    return executeFunction(engine, appContext, focus, functionName, parameters);
  }

  /**
   * Implementation of resolve() function. Passed a string/identifier, return matching resource, if one is known - else null
   *
   * The signature of this method was changed as of version 6.8.2+. We could have added another routine, but that
   * would make implementation really difficult where you might resolve either with url or identifier, and you'd still
   * have to make the same amount of changes. If you don't use logical references, just ignore the identifier
   *
   * @param engine - the FHIRPath engine that is the operational context of the request
   * @param appContext - the application provided context when FHIRPath was invoked
   * @param url - the reference (Reference.reference or the value of the canonical)
   * @param identifier - the identifier, if one was present (from Reference.identifier)
   * @param refContext - the object that contained the reference - this can be used to help resolve the reference
   * @return A Base that is the resource being referenced
   * @throws FHIRException
   * @appContext - passed in by the host to the FHIRPathEngine
   */
  public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException;

  /**
   * as resolveReference(engine, appContext, url, identifier, refContext), with the frame of the evaluation, to pass
   * to the engine if this evaluates FHIRPath again. The engine calls this; by default, it calls the version without
   * the frame
   */
  public default Base resolveReference(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, String url, Identifier identifier, Base refContext) throws FHIRException {
    return resolveReference(engine, appContext, url, identifier, refContext);
  }

  /**
   * given an item, return the resource that contains it.
   *
   * You can't tell this from the item itself
   *
   * @param appContext
   * @param item
   * @return
   */
  public Base findContainingResource(Object appContext, Base item);

  /**
   * Use the validator to test whether the item conformsTo the profile or IG identified in URL
   *
   * Note: the IG part is an extension to the definition in the FHIR specification
   *
   * Note also that this method is used between the FHIRPathEngine and the validator, when the FHIRPathEngine is hosted in the validator;
   * in these cases, the validator will handle the call, and conformsToProfile won't be called.
   *
   * @param engine - the engine that this call is on behalf of
   * @param appContext - the appContext passed to the engine
   * @param item - the item to be tested for conformance to the profile or IG
   * @param url - the URL of the profile or IG
   * @return
   * @throws FHIRException
   */
  public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException;

  /**
   * as conformsToProfile(engine, appContext, item, url), with the frame of the evaluation, to pass to the engine if
   * this evaluates FHIRPath again. The engine calls this; by default, it calls the version without the frame
   */
  public default boolean conformsToProfile(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, Base item, String url) throws FHIRException {
    return conformsToProfile(engine, appContext, item, url);
  }

  /*
   * return the value set referenced by the url, which has been used in memberOf()
   */
  public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url);

  /**
   * as resolveValueSet(engine, appContext, url), with the frame of the evaluation. The engine calls this; by
   * default, it calls the version without the frame
   */
  public default ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, FHIRPathEngine.FHIRPathEvaluationFrame frame, String url) {
    return resolveValueSet(engine, appContext, url);
  }

  /**
   * For the moment, there can only be one parameter if it's a type parameter
   *
   * @param name
   * @return true if it's a type parameter
   */
  public boolean paramIsType(String name, int index);
}
