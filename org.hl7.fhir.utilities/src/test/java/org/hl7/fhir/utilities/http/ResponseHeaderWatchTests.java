package org.hl7.fhir.utilities.http;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResponseHeaderWatchTests {

  private static final List<HTTPHeader> WITH_ID = List.of(new HTTPHeader("X-Cache-Id", "c1"));
  private static final List<HTTPHeader> WITHOUT_ID = List.of(new HTTPHeader("Accept", "application/fhir+json"));

  private static List<HTTPHeader> added(String value) {
    return List.of(new HTTPHeader("x-cache-added", value));
  }

  @Test
  void keepsTheValueFromTheLastAnswerToARequestWithTheRequestHeader() {
    try (ResponseHeaderWatch watch = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
      assertFalse(watch.isAnswered());
      ResponseHeaderWatch.answered(WITH_ID, added("false"));
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      // a request without the cache id doesn't count
      ResponseHeaderWatch.answered(WITHOUT_ID, added("false"));
      assertTrue(watch.isAnswered());
      assertEquals("true", watch.getValue(), "the names are matched ignoring case");
    }
  }

  @Test
  void anAnswerWithoutTheResponseHeaderHasNoValue() {
    try (ResponseHeaderWatch watch = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      ResponseHeaderWatch.answered(WITH_ID, List.of());
      assertTrue(watch.isAnswered());
      assertNull(watch.getValue(), "the last answer is the one that counts");
    }
  }

  @Test
  void watchesNest_andAnswersWithNoWatchOpenAreIgnored() {
    ResponseHeaderWatch.answered(WITH_ID, added("true"));
    try (ResponseHeaderWatch outer = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
      try (ResponseHeaderWatch inner = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
        ResponseHeaderWatch.answered(WITH_ID, added("true"));
        assertEquals("true", inner.getValue());
      }
      assertFalse(outer.isAnswered(), "the inner watch hid it");
      ResponseHeaderWatch.answered(WITH_ID, added("false"));
      assertEquals("false", outer.getValue());
    }
  }

  @Test
  void anotherThreadsAnswersDontCount() throws Exception {
    try (ResponseHeaderWatch watch = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
      CompletableFuture.runAsync(() -> ResponseHeaderWatch.answered(WITH_ID, added("true"))).get();
      assertFalse(watch.isAnswered());
    }
  }

  @Test
  void anAnswerToARequestWithAnotherValueDoesntCount() {
    try (ResponseHeaderWatch watch = ResponseHeaderWatch.open("X-Cache-Id", "c2", "X-Cache-Added")) {
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      assertFalse(watch.isAnswered());
    }
    try (ResponseHeaderWatch watch = ResponseHeaderWatch.open("X-Cache-Id", null, "X-Cache-Added")) {
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      ResponseHeaderWatch.answered(WITHOUT_ID, added("true"));
      assertFalse(watch.isAnswered(), "no value, so no request has it");
    }
  }

  @Test
  void aWatchClosedOutOfOrderDoesntComeBack() {
    try (ResponseHeaderWatch first = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added")) {
      ResponseHeaderWatch second = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added");
      ResponseHeaderWatch third = ResponseHeaderWatch.open("X-Cache-Id", "c1", "X-Cache-Added");
      second.close();
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      assertTrue(third.isAnswered(), "it is still the open one");
      third.close();
      ResponseHeaderWatch.answered(WITH_ID, added("true"));
      assertFalse(second.isAnswered());
      assertTrue(first.isAnswered());
    }
  }
}
