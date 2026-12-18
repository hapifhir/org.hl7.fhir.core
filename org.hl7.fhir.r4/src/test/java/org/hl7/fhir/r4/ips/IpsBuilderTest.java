package org.hl7.fhir.r4.ips;

import org.hl7.fhir.r4.formats.IParser.OutputStyle;
import org.hl7.fhir.r4.formats.JsonParser;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.utils.client.FHIRToolingClient;
import org.hl7.fhir.utilities.Utilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class IpsBuilderTest {

  @Test
  @Tag("excludedInSurefire")
  @DisplayName("Test IPS Generation")
  void testIpsGeneration() throws URISyntaxException {
    assertDoesNotThrow(() -> {
      FHIRToolingClient server = new FHIRToolingClient("https://hl7auconnectathon.salessbx.smiledigitalhealth.com/fhir-request", "FHIR-Validator");
      Bundle bnd = IPSBuilder.generateIPS(server, "wang-li");
      new JsonParser().setOutputStyle(OutputStyle.PRETTY).composeFile(Utilities.path("[tmp]", "ips-gen.json"), bnd);
    });
  }

}
