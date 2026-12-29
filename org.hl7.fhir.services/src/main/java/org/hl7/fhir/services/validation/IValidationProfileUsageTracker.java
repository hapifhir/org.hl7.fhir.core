package org.hl7.fhir.services.validation;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.elementmodel.Element;

/**
 * Told by the validator each time it finds that a resource conforms to a profile.
 * <p>
 * <b>Threads.</b> The validator has one of these, and every call to validate() calls it, on whatever thread that
 * call is running. So if the application uses the validator from more than one thread, the implementation MUST be
 * thread safe: its methods can be called at the same time from different threads, for different calls. What a
 * method is passed (the application's context object, the path, the element) is what tells the calls apart; an
 * implementation must not keep anything about "the current call" in its own fields. An application that only
 * ever validates on one thread doesn't need a thread safe implementation
 */
public interface IValidationProfileUsageTracker {
  void recordProfileUsage(StructureDefinition profile, Object appContext, Element element);
}
