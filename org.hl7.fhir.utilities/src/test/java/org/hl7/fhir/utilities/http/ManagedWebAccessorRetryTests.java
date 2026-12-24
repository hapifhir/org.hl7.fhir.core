package org.hl7.fhir.utilities.http;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ManagedWebAccessorRetryTests {

  private MockWebServer server;
  private ManagedWebAccessor accessor;

  @BeforeEach
  void setUp() throws IOException {
    server = new MockWebServer();
    server.start();
    accessor = new ManagedWebAccessor(List.of("web"), "dummyAgent", new HTTPAuthenticationProviderChain(List.of())) {
      @Override
      protected boolean isSSRFProtectionEnabled() {
        return false; // the mock server is on localhost
      }
    };
  }

  @AfterEach
  void tearDown() throws IOException {
    server.shutdown();
  }

  static Stream<MockResponse> passingFailures() {
    return Stream.of(
      new MockResponse().setResponseCode(500),
      new MockResponse().setResponseCode(503).setBody("busy"),
      new MockResponse().setBody("cut off part way").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY));
  }

  @ParameterizedTest
  @MethodSource("passingFailures")
  void aPassingFailureIsTriedOnceMore(MockResponse failure) throws IOException {
    server.enqueue(failure);
    server.enqueue(new MockResponse().setBody("content"));

    assertEquals("content", get().getContentAsString());
    assertEquals(2, server.getRequestCount());
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 401, 404, 410})
  void anAnswerThatWontChangeIsNotTriedAgain(int code) {
    server.enqueue(new MockResponse().setResponseCode(code));

    assertThrows(IOException.class, this::get);
    assertEquals(1, server.getRequestCount());
  }

  @Test
  void aFailureThatDoesNotPassIsThrownWithTheFirstOne() {
    server.enqueue(new MockResponse().setResponseCode(503));
    server.enqueue(new MockResponse().setResponseCode(500));

    IOException thrown = assertThrows(IOException.class, this::get);
    assertEquals(500, ((HTTPResultException) thrown.getCause()).httpCode);
    assertEquals(503, ((HTTPResultException) thrown.getSuppressed()[0].getCause()).httpCode);
    assertEquals(2, server.getRequestCount());
  }

  @Test
  void theSameExceptionTwiceIsThrownAsItIs() {
    IOException failure = new IOException("no answer");
    ManagedWebAccessor failing = new ManagedWebAccessor(List.of("web"), "dummyAgent", new HTTPAuthenticationProviderChain(List.of())) {
      @Override
      public HTTPResult get(String url, String accept) throws IOException {
        throw failure;
      }
    };

    assertSame(failure, assertThrows(IOException.class, () -> failing.getWithRetry("http://example.org", null)));
  }

  private HTTPResult get() throws IOException {
    return accessor.getWithRetry(server.url("/file").toString(), null);
  }
}
