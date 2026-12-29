package org.hl7.fhir.utilities.validation;

import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonObject;

import java.io.IOException;

/**
 * What the validator needs from the application to check digital signatures.
 * <p>
 * <b>Threads.</b> The validator has one of these, and every call to validate() that checks a signature calls it, on
 * whatever thread that call is running. So if the application uses the validator from more than one thread, the
 * implementation MUST be thread safe. An application that only ever validates on one thread doesn't need a thread
 * safe implementation
 */
public interface IDigitalSignatureServices {

  JsonObject fetchJWKS(String address) throws JsonException, IOException;
}
