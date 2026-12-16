package org.hl7.fhir.services.validation;

/**
 * Not used. This interface is empty, and nothing implements it.
 * <p>
 * It was the interface of the validator, and the first parameter of the methods of
 * IValidatorResourceFetcher and IValidationPolicyAdvisor was the validator making the call. The validator
 * no longer holds anything those methods could ask it for: the settings and the session of a call are in
 * its ValidationFrame. The parameter is kept so that existing implementations of those two interfaces keep
 * their method signatures, and for no other reason.
 * <p>
 * <b>The value passed is always null.</b> Implementations must not use it.
 */
public interface IResourceValidator {
}
