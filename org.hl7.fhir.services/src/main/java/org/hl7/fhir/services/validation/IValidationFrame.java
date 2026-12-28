package org.hl7.fhir.services.validation;

import java.util.List;

import org.hl7.fhir.utilities.validation.ValidationMessage;

/**
 * The call to the validator that a callback is being made for, as the services that an application gives the
 * validator see it (IValidationPolicyAdvisor, IValidatorResourceFetcher): the methods of those interfaces that take
 * a frame are passed one of these.
 * <p>
 * It is the validator's ValidationFrame (org.hl7.fhir.validation.ValidationFrame), which is where the settings and
 * the session of the call are. Those aren't visible from here, so an implementation that needs them casts this to
 * ValidationFrame. What is here is what can be said without them.
 * <p>
 * A frame belongs to one call, and is used by one thread. An implementation that is called from more than one
 * thread at once is given a different frame by each: this is how it tells the calls apart.
 */
public interface IValidationFrame {

  /**
   * Whatever the application put in the frame to be passed back to it. The validator doesn't look at it. Can be null
   */
  Object getAppContext();

  /**
   * The list the validator adds the messages of this call to
   */
  List<ValidationMessage> getErrors();

  /**
   * Identifies this call. Unique, and the same for the life of the frame
   */
  String getExecutionId();

  /**
   * True if the application said that what is being validated is an example
   */
  boolean isExample();

}
