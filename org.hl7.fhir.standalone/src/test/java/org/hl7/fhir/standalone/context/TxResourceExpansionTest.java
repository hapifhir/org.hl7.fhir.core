package org.hl7.fhir.standalone.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import java.util.stream.Stream;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A value set sent as a tx-resource goes without its expansion when the server won't use it: it has a compose,
 * and the server lists every code system the compose names. Otherwise (a code system the server doesn't list, no
 * compose, or the server's capabilities not known) the expansion may be what the server answers from, and goes too
 */
class TxResourceExpansionTest {

  private static final String RXNORM = "http://www.nlm.nih.gov/research/umls/rxnorm";
  private static final String LOCAL = "http://example.org/fhir/CodeSystem/local";
  private static final String VS_URL = "http://example.org/fhir/ValueSet/test";
  private static final String IMPORTED_VS_URL = "http://example.org/fhir/ValueSet/imported";

  static Stream<Arguments> cases() {
    return Stream.of(
      // what the imported value set's compose includes, whether it has one, whether the server's capabilities are known,
      // and whether the expansion is sent
      Arguments.of(RXNORM, true, true, false),
      Arguments.of(RXNORM + "|05052025", true, true, false),
      Arguments.of(LOCAL, true, true, true),
      Arguments.of(RXNORM, false, true, true),
      Arguments.of(RXNORM, true, false, true));
  }

  @ParameterizedTest
  @MethodSource("cases")
  void theExpansionGoesOnlyWhenTheServerMightUseIt(String include, boolean compose, boolean capsKnown, boolean expansionSent) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    ValueSet imported = valueSet(IMPORTED_VS_URL);
    if (compose) {
      String[] parts = include.split("\\|");
      imported.getCompose().addInclude().setSystem(parts[0]).setVersion(parts.length > 1 ? parts[1] : null);
    }
    imported.getExpansion().setIdentifier("urn:uuid:1").addContains().setSystem(RXNORM).setCode("860975");
    ctxt.cacheResource(imported);
    ValueSet vs = valueSet(VS_URL);
    vs.getCompose().addInclude().addValueSet(IMPORTED_VS_URL);

    TerminologyClientContext tc = mock(TerminologyClientContext.class);
    doReturn(false).when(tc).usingCache();
    doReturn(capsKnown ? new TerminologyCapabilities() : null).when(tc).getTxCapabilities();
    doReturn(false).when(tc).supportsSystem(anyString());
    doReturn(true).when(tc).supportsSystem(RXNORM);
    Parameters pin = new Parameters();
    ctxt.addServerValidationParameters(null, tc, vs, pin, new ValidationOptions());

    ValueSet sent = (ValueSet) pin.getParameters("tx-resource").get(0).getResource();
    assertEquals(IMPORTED_VS_URL, sent.getUrl());
    assertEquals(expansionSent, sent.hasExpansion());
    assertEquals(compose, sent.hasCompose());
    // what the context holds keeps its expansion
    assertTrue(ctxt.fetchResource(ValueSet.class, IMPORTED_VS_URL).hasExpansion());
    assertFalse(expansionSent && sent != imported && !sent.equalsDeep(imported));
  }

  private ValueSet valueSet(String url) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setStatus(PublicationStatus.ACTIVE);
    return vs;
  }
}
