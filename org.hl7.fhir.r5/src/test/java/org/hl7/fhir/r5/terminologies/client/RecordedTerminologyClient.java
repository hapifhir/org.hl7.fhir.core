package org.hl7.fhir.r5.terminologies.client;

import java.net.URISyntaxException;

import org.hl7.fhir.r5.context.SimpleWorkerContext;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.model.CapabilityStatement;
import org.hl7.fhir.r5.model.Extension;
import org.hl7.fhir.r5.model.StringType;
import org.hl7.fhir.utilities.settings.FhirSettings;

/**
 * For tests whose answers are recorded in the txCache: connecting needs no server while the recorded capabilities are fresh (24 hours from checkout)
 */
public class RecordedTerminologyClient extends TerminologyClient5R5 {

  private RecordedTerminologyClient(String userAgent) throws URISyntaxException {
    super("tx-server", "https://tx-dev.fhir.org/r5", userAgent);
  }

  public static void connect(SimpleWorkerContext context, String userAgent) throws URISyntaxException {
    context.connectToTSServer(new TerminologyClientR5Factory(), new RecordedTerminologyClient(userAgent), FhirSettings.getTxEcosystem());
  }

  @Override
  public CapabilityStatement getCapabilitiesStatement() {
    CapabilityStatement statement = new CapabilityStatement();
    statement.addExtension(feature(ExtensionDefinitions.FEATURE_TX_TEST_VERSION, TerminologyClientContext.MIN_TEST_VERSION));
    statement.addExtension(feature(ExtensionDefinitions.FEATURE_TX_CS_PARAMS, "true"));
    return statement;
  }

  private static Extension feature(String definition, String value) {
    Extension feature = new Extension(ExtensionDefinitions.EXT_FEATURE);
    feature.addExtension("definition", new StringType(definition));
    feature.addExtension("value", new StringType(value));
    return feature;
  }
}
