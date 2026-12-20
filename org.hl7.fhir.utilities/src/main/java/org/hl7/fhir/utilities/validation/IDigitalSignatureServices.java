package org.hl7.fhir.utilities.validation;

import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonObject;

import java.io.IOException;

public interface IDigitalSignatureServices {

  JsonObject fetchJWKS(String address) throws JsonException, IOException;
}
