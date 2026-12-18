package org.hl7.fhir.convertors.txClient;

import org.hl7.fhir.r5.terminologies.client.ITerminologyClient5;
import org.hl7.fhir.r5.terminologies.client.TerminologyClient5R5;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The terminology clients for every server version, as the R5 and R6 worker contexts use them: once a client is
 * frozen (which a terminology client manager does to every client it owns) its configuration can't be changed, and
 * the cache id - which is not one of its headers - still can
 */
class TerminologyClientFreezeTests {

  private static final String ADDRESS = "http://tx.example.org/r4";
  private static final HTTPHeader HEADER = new HTTPHeader("X-Test", "one");
  private static final HTTPHeader OTHER = new HTTPHeader("X-Other", "two");

  static Stream<ITerminologyClient5> clients5() throws URISyntaxException {
    return Stream.of(new TerminologyClient5R5("r5", ADDRESS, "fhir/test"), new TerminologyClient5R4("r4", ADDRESS, "fhir/test"),
        new TerminologyClient5R3("r3", ADDRESS, "fhir/test"));
  }

  static Stream<ITerminologyClientN> clientsN() throws URISyntaxException {
    return Stream.of(new TerminologyClientR6(null, "r6", ADDRESS, "fhir/test"), new TerminologyClientNR5("r5", ADDRESS, "fhir/test", null),
        new TerminologyClientNR4(null, "r4", ADDRESS, "fhir/test"), new TerminologyClientNR3(null, "r3", ADDRESS, "fhir/test"));
  }

  private static List<HTTPHeader> list(Iterable<HTTPHeader> headers) {
    List<HTTPHeader> list = new ArrayList<>();
    headers.forEach(list::add);
    return list;
  }

  @ParameterizedTest
  @MethodSource("clients5")
  void aFrozenR5ContextClientKeepsItsConfiguration(ITerminologyClient5 client) {
    client.addClientHeader(HEADER);
    assertFalse(client.isFrozen());
    client.freeze();
    assertTrue(client.isFrozen());

    assertThrows(IllegalStateException.class, () -> client.addClientHeader(OTHER));
    assertThrows(IllegalStateException.class, () -> client.setClientHeaders(new org.hl7.fhir.r5.utils.client.network.ClientHeaders()));
    assertThrows(IllegalStateException.class, () -> client.setAcceptLanguage("fr"));
    assertThrows(IllegalStateException.class, () -> client.setContentLanguage("fr"));
    assertThrows(IllegalStateException.class, () -> client.setFormat(null));
    assertThrows(IllegalStateException.class, () -> client.setRequestIdProvider(() -> "x"));
    assertEquals(List.of(HEADER), list(client.getClientHeaders()), "a refused change changes nothing");

    assertNull(client.getCacheId());
    assertDoesNotThrow(() -> client.setCacheId("cache-1"));
    assertEquals("cache-1", client.getCacheId());
    assertDoesNotThrow(() -> client.setCacheId(null));
    assertEquals(List.of(HEADER), list(client.getClientHeaders()), "the cache id is not a client header");

    // what a worker context passes on to its clients, whenever the application sets it
    assertDoesNotThrow(() -> client.setUserAgent("fhir/other"));
    assertDoesNotThrow(() -> client.setRetryCount(3));
    assertDoesNotThrow(() -> client.setLogger(null));
    assertDoesNotThrow(() -> client.setTimeoutFactor(2));
  }

  @ParameterizedTest
  @MethodSource("clientsN")
  void aFrozenR6ContextClientKeepsItsConfiguration(ITerminologyClientN client) {
    client.addClientHeader(HEADER);
    assertFalse(client.isFrozen());
    client.freeze();
    assertTrue(client.isFrozen());

    assertThrows(IllegalStateException.class, () -> client.addClientHeader(OTHER));
    assertThrows(IllegalStateException.class, () -> client.setClientHeaders(new org.hl7.fhir.services.client.ClientHeaders()));
    assertThrows(IllegalStateException.class, () -> client.setAcceptLanguage("fr"));
    assertThrows(IllegalStateException.class, () -> client.setContentLanguage("fr"));
    assertThrows(IllegalStateException.class, () -> client.setFormat(null));
    assertThrows(IllegalStateException.class, () -> client.setRequestIdProvider(() -> "x"));
    assertEquals(List.of(HEADER), list(client.getClientHeaders()), "a refused change changes nothing");

    assertNull(client.getCacheId());
    assertDoesNotThrow(() -> client.setCacheId("cache-1"));
    assertEquals("cache-1", client.getCacheId());
    assertDoesNotThrow(() -> client.setCacheId(null));
    assertEquals(List.of(HEADER), list(client.getClientHeaders()), "the cache id is not a client header");

    // what a worker context passes on to its clients, whenever the application sets it
    assertDoesNotThrow(() -> client.setUserAgent("fhir/other"));
    assertDoesNotThrow(() -> client.setRetryCount(3));
    assertDoesNotThrow(() -> client.setLogger(null));
    assertDoesNotThrow(() -> client.setTimeoutFactor(2));
  }
}
