package org.hl7.fhir.r5.utils.client.network;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.r5.model.Bundle;
import org.hl7.fhir.r5.model.Resource;
import org.hl7.fhir.r5.utils.client.EFhirClientException;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.http.HTTPRequest;

import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class Client {

  public static final String DEFAULT_CHARSET = "UTF-8";
  private static final long DEFAULT_TIMEOUT = 5000;
  @Getter @Setter
  private volatile ToolingClientLogger logger;

  @Setter @Getter
  private long timeout = DEFAULT_TIMEOUT;

  @Setter @Getter
  private String base;

  public <T extends Resource> ResourceRequest<T> issueOptionsRequest(URI optionsUri,
                                                                     String resourceFormat,
                                                                     String message,
                                                                     long timeout) throws IOException {
    HTTPRequest request = new HTTPRequest()
      .withUrl(optionsUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.OPTIONS);
    return executeFhirRequest(request, resourceFormat, Collections.emptyList(), message, timeout);
  }

  public <T extends Resource> ResourceRequest<T> issueGetResourceRequest(URI resourceUri,
                                                                         String resourceFormat,
                                                                         Iterable<HTTPHeader> headers,
                                                                         String message,
                                                                         long timeout) throws IOException {
    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.GET);

    return executeFhirRequest(request, resourceFormat, headers, message, timeout);
  }

  public <T extends Resource> ResourceRequest<T> issuePutRequest(URI resourceUri,
                                                                 byte[] payload,
                                                                 String resourceFormat,
                                                                 String message,
                                                                 long timeout) throws IOException {
    return issuePutRequest(resourceUri, payload, resourceFormat, Collections.emptyList(), message, timeout);
  }

  public <T extends Resource> ResourceRequest<T> issuePutRequest(URI resourceUri,
                                                                 byte[] payload,
                                                                 String resourceFormat,
                                                                 Iterable<HTTPHeader> headers,
                                                                 String message,
                                                                 long timeout) throws IOException {
    if (payload == null) throw new EFhirClientException(0, "PUT requests require a non-null payload");

    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.PUT)
      .withBody(payload)
      .withContentType(getContentTypeWithDefaultCharset(resourceFormat));

    return executeFhirRequest(request, resourceFormat, headers, message, timeout);
  }

  public <T extends Resource> ResourceRequest<T> issuePostRequest(URI resourceUri,
                                                                  byte[] payload,
                                                                  String resourceFormat,
                                                                  String message,
                                                                  long timeout) throws IOException {
    return issuePostRequest(resourceUri, payload, resourceFormat, Collections.emptyList(), message, timeout);
  }

  public <T extends Resource> ResourceRequest<T> issuePostRequest(URI resourceUri,
                                                                  byte[] payload,
                                                                  String resourceFormat,
                                                                  Iterable<HTTPHeader> headers,
                                                                  String message,
                                                                  long timeout) throws IOException {
    if (payload == null) throw new EFhirClientException(0, "POST requests require a non-null payload");

    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.POST)
      .withBody(payload)
      .withContentType(getContentTypeWithDefaultCharset(resourceFormat));

    return executeFhirRequest(request, resourceFormat, headers, message, timeout);
  }

  public boolean issueDeleteRequest(URI resourceUri) throws IOException {
    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.DELETE);
    return executeFhirRequest(request, null, Collections.emptyList(), null, timeout).isSuccessfulRequest();
  }

  /** a search, with no client headers: use the overload that takes the headers */
  public Bundle issueGetFeedRequest(URI resourceUri, String resourceFormat) throws IOException {
    return issueGetFeedRequest(resourceUri, resourceFormat, Collections.emptyList());
  }

  /** a search, or another GET that returns a Bundle, with the client's headers (cache id, request id, languages...) */
  public Bundle issueGetFeedRequest(URI resourceUri, String resourceFormat, Iterable<HTTPHeader> headers) throws IOException {
    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.GET);
    return executeBundleRequest(request, resourceFormat, headers, null, timeout);
  }

  public Bundle issuePostFeedRequest(URI resourceUri,
                                     Map<String, String> parameters,
                                     String resourceName,
                                     Resource resource,
                                     String resourceFormat) throws IOException {
    String boundary = "----WebKitFormBoundarykbMUo6H8QaUnYtRy";
    byte[] payload = ByteUtils.encodeFormSubmission(parameters, resourceName, resource, boundary);

    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.POST)
      .withBody(payload)
      .withContentType(getContentTypeWithDefaultCharset(resourceFormat));
    return executeBundleRequest(request, resourceFormat, Collections.emptyList(), null, timeout);
  }

  public Bundle postBatchRequest(URI resourceUri,
                                 byte[] payload,
                                 String resourceFormat,
                                 Iterable<HTTPHeader> headers,
                                 String message,
                                 int timeout) throws IOException {
    if (payload == null) throw new EFhirClientException(0, "POST requests require a non-null payload");

    HTTPRequest request = new HTTPRequest()
      .withUrl(resourceUri.toURL())
      .withMethod(HTTPRequest.HttpMethod.POST)
      .withBody(payload)
      .withContentType(getContentTypeWithDefaultCharset(resourceFormat));
    return executeBundleRequest(request, resourceFormat, headers, message, timeout);
  }

  private static String getContentTypeWithDefaultCharset(String resourceFormat) {
    return resourceFormat + ";charset=" + DEFAULT_CHARSET;
  }

  public <T extends Resource> Bundle executeBundleRequest(HTTPRequest request,
                                                          String resourceFormat,
                                                          Iterable<HTTPHeader> headers,
                                                          String message,
                                                          long timeout) throws IOException {
    return new FhirRequestBuilder(request, base)
      .withLogger(logger)
      .withResourceFormat(resourceFormat)
      .withMessage(message)
      .withHeaders(headers == null ? Collections.emptyList() : headers)
      .withTimeout(timeout, TimeUnit.MILLISECONDS)
      .executeAsBatch();
  }

  public <T extends Resource> ResourceRequest<T> executeFhirRequest(HTTPRequest request,
                                                                    String resourceFormat,
                                                                    Iterable<HTTPHeader> headers,
                                                                    String message,
                                                                    long timeout) throws IOException {
    return new FhirRequestBuilder(request, base)
      .withLogger(logger)
      .withResourceFormat(resourceFormat)
      .withMessage(message)
      .withHeaders(headers == null ? Collections.emptyList() : headers)
      .withTimeout(timeout, TimeUnit.MILLISECONDS)
      .execute();
  }
}
