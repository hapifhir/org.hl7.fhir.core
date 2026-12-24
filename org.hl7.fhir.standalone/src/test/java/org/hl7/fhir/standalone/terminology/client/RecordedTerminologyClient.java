package org.hl7.fhir.standalone.terminology.client;

import java.net.URISyntaxException;

import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.settings.FhirSettings;

/**
 * For tests whose answers are recorded in the txCache: connecting needs no server while the recorded capabilities are fresh (24 hours from checkout)
 */
public class RecordedTerminologyClient extends TerminologyClientR6 {

  private RecordedTerminologyClient(SimpleWorkerContext context, String userAgent) throws URISyntaxException {
    super(context.getModelContext(), "tx-server", "https://tx-dev.fhir.org/r5", userAgent);
  }

  public static void connect(SimpleWorkerContext context, String userAgent) throws URISyntaxException {
    context.connectToTSServer(new TerminologyClientR6Factory(), new RecordedTerminologyClient(context, userAgent), FhirSettings.getTxEcosystem());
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
