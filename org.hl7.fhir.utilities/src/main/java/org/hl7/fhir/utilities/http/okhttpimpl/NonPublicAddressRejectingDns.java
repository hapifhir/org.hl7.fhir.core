package org.hl7.fhir.utilities.http.okhttpimpl;

import lombok.EqualsAndHashCode;
import okhttp3.Dns;
import org.hl7.fhir.utilities.http.ManagedWebAccessUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;


/**
 * An OkHttp {@link Dns} that validates every resolved address against the SSRF policy in
 * {@link ManagedWebAccessUtils}, and returns exactly those validated addresses.
 * <p>
 * OkHttp connects only to the {@link InetAddress} instances a {@link Dns} returns from
 * {@link #lookup(String)} - it never re-resolves the hostname itself. Validating here, rather
 * than resolving separately up front and discarding the result, means the address checked is
 * always the address connected to, closing the DNS-rebinding window that exists when
 * validation and connection perform independent lookups.
 * <p>
 * This is only invoked for genuine hostnames. OkHttp's route selection recognizes literal IP
 * hosts (including non-canonical forms such as {@code 2130706433} or {@code 127.1}) and
 * short-circuits to {@code InetAddress.getByName(host)} without ever calling this
 * class - callers must validate those separately, e.g. via
 * {@link ManagedWebAccessUtils#throwExceptionIfLiteralIpAndNonPublicAddress(String)}.
 * <p>
 * OkHttp also resolves the hostname of an HTTP proxy through this class. The proxy is chosen by whoever runs the
 * JVM, not by the content being processed, so the hostnames given to {@link #NonPublicAddressRejectingDns(Set)} may
 * resolve to non-public addresses. {@link Dns} isn't told whether a hostname is the proxy's or the request's, so a
 * caller must not pass the host of the request itself.
 * <p>
 * Instances with the same proxy hostnames are equal, because OkHttp only reuses a pooled connection if the
 * {@link Dns} is equal.
 */
@EqualsAndHashCode
public class NonPublicAddressRejectingDns implements Dns {

  private final Set<String> proxyHostnames;

  public NonPublicAddressRejectingDns() {
    this(Set.of());
  }

  /**
   * @param proxyHostnames the hostnames, exactly as OkHttp looks them up, that are not checked
   */
  public NonPublicAddressRejectingDns(@Nonnull Set<String> proxyHostnames) {
    this.proxyHostnames = Set.copyOf(proxyHostnames);
  }

  @Override
  public @Nonnull List<InetAddress> lookup(@Nonnull String hostname) throws UnknownHostException {
    List<InetAddress> addresses = Dns.SYSTEM.lookup(hostname);

    if (proxyHostnames.contains(hostname)) {
      return addresses;
    }

      for (InetAddress address : addresses) {
        try {
          ManagedWebAccessUtils.throwExceptionIfNonPublicAddress(address, hostname);
        } catch (IOException e) {
          throw (UnknownHostException) new UnknownHostException(e.getMessage()).initCause(e);
        }
      }

    return addresses;
  }
}
