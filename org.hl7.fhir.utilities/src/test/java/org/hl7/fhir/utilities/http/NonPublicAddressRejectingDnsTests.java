package org.hl7.fhir.utilities.http;

import org.hl7.fhir.utilities.http.okhttpimpl.NonPublicAddressRejectingDns;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.UnknownHostException;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NonPublicAddressRejectingDnsTests {

  static Stream<String> nonPublicLiteralIps() {
    return Stream.of(
      "127.0.0.1",        // loopback
      "10.0.0.1",         // RFC1918 site-local
      "172.16.0.1",       // RFC1918 site-local
      "192.168.0.1",      // RFC1918 site-local
      "169.254.0.1",      // link-local
      "0.0.0.0",          // unspecified / any-local
      "224.0.0.1",        // multicast
      "100.64.0.1",       // carrier-grade NAT
      "::1",              // IPv6 loopback
      "::",               // IPv6 unspecified
      "fd00::1",          // IPv6 unique local address (ULA)
      "fc00::1",          // IPv6 unique local address (ULA, other half of fc00::/7)
      "fe80::1",          // IPv6 link-local
      "ff02::1",          // IPv6 multicast
      "0.1.2.3",          // 0.0.0.0/8 "this network", other than the unspecified address itself
      "64:ff9b::7f00:1",  // NAT64-synthesized address embedding 127.0.0.1
      "2001:2::1",        // benchmarking, in 2001::/23 (IETF protocol assignments)
      "2001:20::1",       // ORCHIDv2, in 2001::/23
      "2001:1ff::1",      // the end of 2001::/23
      "2001:db8::1",      // documentation
      "3fff::1",          // documentation (3fff::/20)
      "3fff:fff::1",      // the end of 3fff::/20
      "169.254.169.254",  // AWS/GCP/Azure IMDS (explicitly blocked, also link-local)
      "192.0.0.192"       // Oracle metadata (explicitly blocked)
    );
  }

  static Stream<String> publicLiteralIps() {
    return Stream.of("8.8.8.8", "1.1.1.1", "2001:4860:4860::8888",
      "2001:200::1"); // the first address after 2001::/23
  }

  @ParameterizedTest
  @MethodSource("nonPublicLiteralIps")
  void throwsForNonPublicAddress(String host) {
    NonPublicAddressRejectingDns dns = new NonPublicAddressRejectingDns();

    assertThatThrownBy(() -> dns.lookup(host))
      .isInstanceOf(UnknownHostException.class)
      .hasMessageContaining("non-public address");
  }

  @ParameterizedTest
  @MethodSource("publicLiteralIps")
  void doesNotThrowForPublicAddress(String host) {
    NonPublicAddressRejectingDns dns = new NonPublicAddressRejectingDns();

    assertThatCode(() -> dns.lookup(host)).doesNotThrowAnyException();
  }

  @Test
  void doesNotThrowForNonPublicAddressOfProxy() {
    NonPublicAddressRejectingDns dns = new NonPublicAddressRejectingDns(Set.of("localhost"));

    assertThatCode(() -> dns.lookup("localhost")).doesNotThrowAnyException();
  }

  @Test
  void throwsForNonPublicAddressOfHostOtherThanProxy() {
    NonPublicAddressRejectingDns dns = new NonPublicAddressRejectingDns(Set.of("proxy.example.org"));

    assertThatThrownBy(() -> dns.lookup("localhost"))
      .isInstanceOf(UnknownHostException.class)
      .hasMessageContaining("non-public address");
  }
}
