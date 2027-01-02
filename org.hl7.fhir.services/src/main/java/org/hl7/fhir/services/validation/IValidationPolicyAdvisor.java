package org.hl7.fhir.services.validation;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;



/**
 * NOTE: the first parameter of several of these methods is an IResourceValidator: the validator that is
 * making the call. IResourceValidator is the validator's old interface, and it is deprecated: it is how an
 * implementation reaches the validator's settings when the validator was created the old way (with its own
 * settings and session), and it throws if the validator wasn't. Implementations written for the current API
 * should not use it: what a call needs to know is in its other parameters. It can be null, when the call
 * doesn't come from a validator
 * <p>
 * <b>Threads.</b> The validator has one of these, and every call to validate() calls it, on whatever thread that
 * call is running. So if the application uses the validator from more than one thread, the implementation MUST be
 * thread safe: its methods can be called at the same time from different threads, for different calls. What a
 * method is passed (the application's context object, the path, the element) is what tells the calls apart; an
 * implementation must not keep anything about "the current call" in its own fields. An application that only
 * ever validates on one thread doesn't need a thread safe implementation
 * <p>
 * Nor may the advice change while validation is running: an advisor that can be reconfigured has to be
 * configured before the validator is used
 * <p>
 * <b>The frame.</b> Each method that the validator calls while it validates has two forms: one that is also passed
 * the frame of the call it is being made for (an IValidationFrame, after the validator), and the older one without
 * it. The validator always calls the form with the frame. By default that form just calls the older one, so an
 * implementation that doesn't need the frame implements the older form and nothing else; one that does need it
 * overrides the form with the frame. In both, appContext is the object that the application put in the frame
 * (IValidationFrame.getAppContext()) - never anything of the validator's own
 */
public interface IValidationPolicyAdvisor {



  public enum ReferenceDestinationType {
    CONTAINED, // the reference points to a contained resource in the resource being validated
    INTERNAL,  // the reference points to another resource in the scope of what is being validated  
    EXTERNAL;  // the reference points outside what is being validated. 
    // Note that at the point this is called, the validator has not tried to see whether the reference 
    // is resolvable based on the resources made available to it

    public String toCode() {
      switch (this) {
      case CONTAINED: return "contained";
      case EXTERNAL: return "external";
      case INTERNAL: return "internal";
      }
      return null;
    }
  }

  public IValidationPolicyAdvisor getPolicyAdvisor();
  public IValidationPolicyAdvisor setPolicyAdvisor(IValidationPolicyAdvisor policyAdvisor);

  /** 
   * Internal use, for chaining advisors - if you define an implementation, you return the default policy.
   * Usually, this is the policy for the operating policy advisor in place before your implementation is 
   * registered, so keep a reference to that and pass the value through
   * 
   * @return
   */
  ReferenceValidationPolicy getReferencePolicy();

  /**
   * a list of servers for which the ReferenceValidationPolicy will be CHECK_VALID.
   * if the reference is to a server not in this list, getReferencePolicy() applies
   */
  Set<String> getCheckReferencesTo();

  /**
   * @deprecated implement/override {@link #isSuppressMessageId(String, String, Object...)} instead
   *
   * @param path - the current path of the element
   * @param messageId - the message id (from messages.properties)
   * @return true if the validator should ignore the message
   */
  @Deprecated
  default boolean isSuppressMessageId(String path, String messageId) {
    return false;
  }

  /**
   * Return true if the validation message for this message id should not be reported
   *
   * Note that this is generally a pretty blunt instrument. E.g. you might want to suppress
   * errors associated with a particular code system, but this can only suppress errors associated
   * with all code systems
   *
   * The default implementation delegates to {@link #isSuppressMessageId(String, String)} for
   * backwards compatibility with implementations written before the message arguments were added
   *
   * @param path - the current path of the element
   * @param messageId - the message id (from messages.properties)
   * @param theMessageArguments - the arguments that will be used to format the message
   * @return true if the validator should ignore the message
   */
  default boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    return isSuppressMessageId(path, messageId);
  }

  /**
   * Whether to try validating a reference, and if so, how much validation to apply
   * 
   * @param validator
   * @param appContext What was originally provided from the app for it's context
   * @param path Path that led us to this resource.
   * @param url Url of the profile the container resource is being validated against.
   * @return {@link ReferenceValidationPolicy}
   */
  ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext,
      String path,
      String url,
      ReferenceDestinationType destinationType);

  /**
   * whether to validate a contained resource. Note that if there's a reference to the
   * contained resource (and there should be), then the policyForReference will override
   * this value (e.g. if the result of policyForReference is CHECK_VALID, then the 
   * resource will be validated, irrespective of the value of policyForContained)
   * 
   * //TODO pass through the actual containing Element as opposed to the type, id
   * @param validator
   * @param appContext What was originally provided from the app for it's context
   * @param containerType Type of the resources that contains the resource being validated
   * @param containerId Id of the resources that contains the resource being validated
   * @param containingResourceType Type of the resource that will be validated (BUNDLE_ENTRY, BUNDLE_OUTCOME, CONTAINED_RESOURCE, PARAMETER)
   * @param path Path that led us to this resource.
   * @param url Url of the profile the container resource is being validated against.
   * @return {@link ReferenceValidationPolicy}
   */
  ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                        StructureDefinition structure,
                                                        ElementDefinition element,
                                                        String containerType,
                                                        String containerId,
                                                        Element.SpecialElement containingResourceType,
                                                        String path,
                                                        String url);


  public enum ResourceValidationAction {
    BaseType,
    StatedProfiles,
    MetaProfiles
  }

  EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type,
      String path);

  public enum ElementValidationAction {
    Cardinality, // though you can't stop slice matching cardinality checks from happening 
    Invariants, 
    Bindings,
    AdditionalBindings,
    StatusCheck, // the status of the definition the element uses (e.g. an extension that is deprecated or withdrawn)
    Fixed // fixed values and patterns. Note that slice matching uses fixed values and patterns irrespective of this
  }

  EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
      StructureDefinition structure,
      ElementDefinition element,
      String path);

  public enum AdditionalBindingPurpose {
    Minimum,
    Required,
    Extensible,
    Current,
    Preferred,
    Ui,
    Maximum,
    Candidate,
    CurrentExtensible,
    BestPractice,
    Open,
    Starter,
    Component
  }

  public enum CodedContentValidationAction {
    VSCheck,  
    NotFound, 
    InvalidCode,
    InvalidDisplay,
    CannotInfer,
    CodeRule,
    VSInvalid,
    StatusCheck
  }

  /**
   * Called before validating a concept in an instance against the terminology sub-system
   * 
   * There's two reasons to use this policy advisor feature:
   *   - save time by not calling the terminology server for validation that don't bring value to the context calling the validation
   *   - suppressing known issues from being listed as a problem
   *   
   * Note that the terminology subsystem has two parts: a mini-terminology server running inside the 
   * validator, and then calling out to an external terminology service (usually tx.fhir.org, though you
   * run your own local copy of this - see https://confluence.hl7.org/display/FHIR/Running+your+own+copy+of+tx.fhir.org).
   * You can't tell which subsystem will handle the terminology validation directly from the content provided here which
   * subsystem will be called - you'll haev to investigate based on your set up. (matters, since it makes a huge performance 
   * difference, though it also depends on caching, and the impact of caching is also not known at this point)
   *   
   * @param validator
   * @param appContext What was originally provided from the app for it's context
   * @param stackPath The current path for the stack. Note that the because of cross-references and FHIRPath conformsTo() statements, the stack can wind through the content unpredictably. 
   * @param definition the definition being validated against (might be useful: ElementDefinition.base.path, ElementDefinition.type, ElementDefinition.binding
   * @param structure The structure definition that contains the element definition being validated against (may be from the base spec, may be from a profile)
   * @param kind The part of the binding being validated: the binding itself, its max value set, or an additional binding (then the purpose says which)
   * @param valueSet The value set for the binding part that's being validated 
   * @param systems A list of canonical URls (including versions if known) of the systems in the instance that's being validated. Note that if a plain code is being validated, then there'll be no known system when this is called (systems will be empty, not null) 
   * @return {@link CodedContentValidationPolicy}
   */
  EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
      String stackPath,
      ElementDefinition definition,
      StructureDefinition structure,
      BindingKind kind,
      AdditionalBindingPurpose purpose,
      ValueSet valueSet,
      List<String> systems);

  public enum SpecialValidationAction {
    CHECK_RULE, IGNORE_RULE
  }

  public enum SpecialValidationRule {
    CODESYSTEM_METADATA_CHECKS, // check code system metadata - including count, hierarchy, etc
    CODESYSTEM_SUPPLEMENT_CHECKS, // check supplement integrity
    CODESYSTEM_VALUESET_CHECKS, // check that the designated value set actually is the right value set
    CODESYSTEM_PROPERTY_CHECKS, // check that the properties are defined properly
    CODESYSTEM_DESIGNATION_CHECKS, // check that concept designations (element = concept) 
    VALUESET_METADATA_CHECKS, // check the value set metadata (element = include/exclude)
    VALUESET_SYSTEM_CHECKS, // check that value set against the system definition (element = include/exclude) 
    VALUESET_IMPORT_CHECKS  // check the value set imports (element = include/exclude)
  }

  /**
   * This routine gives control over the execution of the advanced validator functionality that applies to particular kinds of resources
   * 
   * @param validator
   * @param appContext What was originally provided from the app for it's context
   * @param rule The rule that is to be executed (actually often a group of checks)
   * @param stackPath The current path for the stack. Note that the because of cross-references and FHIRPath conformsTo() statements, the stack can wind through the content unpredictably.
   * @param resource The resource that is being checked
   * @param element The element that is being checked (if relevant for the rule)
   * @return whether to execute the rule or not 
   */
  SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element);

  /**
   * This is called after a resource has been validated against the base structure, 
   * but before it's validated against any profiles specified in .meta.profile or in the parameters. 
   * This can be used to determine what additional profiles should be applied, for instance
   * those derived from the http://hl7.org/fhir/tools/StructureDefinition/profile-mapping extension
   *  
   * Note that the resource is an elementModel resource, not an IBaseResource. This is less convenient to 
   * read values from, but is the way the internals of the validator works (e.g. the version of the resource 
   * might be any version from R2-R6)
   * 
   * The base implementation applies the mandatory vital signs to observations that have LOINC or SNOMED CT
   * codes that indicate that they are vital signs. Note that these profiles are not optional; all vital sign resources 
   * are required to conform to them. For this reason, if you're providing your own policy advisor, you should
   * keep a reference to the default one, or call BasePolicyAdvisorForFullValidation directly. You can choose not to,
   * but if you do, you are allowing for resources that deviate from the FHIR specification (in a way that the 
   * community considers clinically unsafe, since it means that software (probably) will miss vital signs for 
   * patients).
   * 
   * @param validator
   * @param appContext What was originally provided from the app for it's context
   * @param stackPath The current path for the stack. Note that the because of cross-references and FHIRPath conformsTo() statements, the stack can wind through the content unpredictably. 
   * @param definition the definition being validated against (might be useful: ElementDefinition.base.path, ElementDefinition.type, ElementDefinition.binding
   * @param structure The structure definition that contains the element definition being validated against (may be from the base spec, may be from a profile)
   * @param resource The actual resource (as an element model) so that the implementation can inspect the values in order to decide what profiles to apply 
   * @param valid true if the resource is so far considered valid
   * @param messages all the validation messages. Implementations can inspect this, but the real purpose is to populate the messages with information messages explaining why profiles were (or weren't) applied
   * @return
   */
  List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
      String stackPath,
      ElementDefinition definition,
      StructureDefinition structure,
      Element resource,
      boolean valid,
      IMessagingServices msgServices,
      List<ValidationMessage> messages);


  // ------------------------------------------------------------------------------------------
  // The forms with the frame: these are the ones the validator calls. See the class documentation
  // ------------------------------------------------------------------------------------------

  /** as policyForReference without the frame, for the call that the frame is for */
  default ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
      String path,
      String url,
      ReferenceDestinationType destinationType) {
    return policyForReference(validator, appContext, path, url, destinationType);
  }

  /** as policyForContained without the frame, for the call that the frame is for */
  default ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        StructureDefinition structure,
                                                        ElementDefinition element,
                                                        String containerType,
                                                        String containerId,
                                                        Element.SpecialElement containingResourceType,
                                                        String path,
                                                        String url) {
    return policyForContained(validator, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  /** as policyForResource without the frame, for the call that the frame is for */
  default EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition type,
      String path) {
    return policyForResource(validator, appContext, type, path);
  }

  /** as policyForElement without the frame, for the call that the frame is for */
  default EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure,
      ElementDefinition element,
      String path) {
    return policyForElement(validator, appContext, structure, element, path);
  }

  /** as policyForCodedContent without the frame, for the call that the frame is for */
  default EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, IValidationFrame frame, Object appContext,
      String stackPath,
      ElementDefinition definition,
      StructureDefinition structure,
      BindingKind kind,
      AdditionalBindingPurpose purpose,
      ValueSet valueSet,
      List<String> systems) {
    return policyForCodedContent(validator, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  /** as policyForSpecialValidation without the frame, for the call that the frame is for */
  default SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, IValidationFrame frame, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element) {
    return policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
  }

  /** as getImpliedProfilesForResource without the frame, for the call that the frame is for */
  default List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
      String stackPath,
      ElementDefinition definition,
      StructureDefinition structure,
      Element resource,
      boolean valid,
      IMessagingServices msgServices,
      List<ValidationMessage> messages) {
    return getImpliedProfilesForResource(validator, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
  }

  /**
   * Whether to try validating a reference, and if so, how much validation to apply. As the form without the
   * profile, but the validator also says which element in which profile the reference is being validated against,
   * and it asks about every reference: the ones to contained resources and to other resources in what is being
   * validated as well as the ones that point outside it.
   *
   * By default, references to contained resources and to other resources in what is being validated are fully
   * validated (CHECK_VALID), and the form without the profile decides the others.
   *
   * @param structure the profile the reference is being validated against (may be the base definition of a resource). Null if not known
   * @param element the element in the profile. Null if not known
   * @param path Path that led us to this reference.
   * @param url the reference itself
   * @param destinationType where the reference points
   */
  default ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure,
      ElementDefinition element,
      String path,
      String url,
      ReferenceDestinationType destinationType) {
    if (destinationType == ReferenceDestinationType.CONTAINED || destinationType == ReferenceDestinationType.INTERNAL) {
      return ReferenceValidationPolicy.CHECK_VALID;
    } else {
      return policyForReference(validator, frame, appContext, path, url, destinationType);
    }
  }

  /**
   * Whether to validate a resource that is inside another resource. As the form without the resource, but the
   * validator also provides the resource itself, so that the decision can depend on its type, its id or its content
   *
   * @param resource the contained resource (as an element model)
   */
  default ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        StructureDefinition structure,
                                                        ElementDefinition element,
                                                        String containerType,
                                                        String containerId,
                                                        Element.SpecialElement containingResourceType,
                                                        Element resource,
                                                        String path,
                                                        String url) {
    return policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  public enum InvariantValidationAction {
    CHECK,   // evaluate the invariant, and report a failure at the severity the invariant has
    WARNING, // evaluate the invariant, but report a failure as a warning if the invariant makes it an error
    SKIP     // don't evaluate the invariant
  }

  /**
   * Called before the validator evaluates an invariant on an element
   *
   * @param structure the profile that is being validated against (may be the base definition of a resource)
   * @param element the element in the profile that the invariant is on
   * @param path the path of the element the invariant is evaluated on
   * @param key the key of the invariant (ElementDefinition.constraint.key)
   * @return whether to evaluate the invariant, and how to report it if it fails
   */
  default InvariantValidationAction policyForInvariant(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure,
      ElementDefinition element,
      String path,
      String key) {
    return InvariantValidationAction.CHECK;
  }

  /**
   * A few validator messages include date/time values that are relative to the current date/time. This method controls whether these values are shown
   * or replaced by some arbitrary placeholder (e.g. "XXX") to allow for automated tested frameworks
   * @return a value to use, or null to use the real value
   */
  String relativeDatePlaceHolder();
}