package org.hl7.fhir.r5.utils.client;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
  
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
*/

import lombok.Getter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.model.Bundle;
import org.hl7.fhir.r5.model.OperationOutcome;
import org.hl7.fhir.r5.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r5.model.Resource;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.utils.client.network.ByteUtils;
import org.hl7.fhir.r5.utils.client.network.Client;
import org.hl7.fhir.r5.utils.client.network.ResourceRequest;
import org.hl7.fhir.utilities.FHIRBaseToolingClient;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.http.ManagedWebAccessUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.*;

/**
 * Very Simple RESTful client. This is purely for use in the standalone
 * tools jar packages. It doesn't support many features, only what the tools
 * need.
 * <p>
 * To use, create it with the address of the server and a user agent:
 *
 * <pre><code>
 * FHIRToolingClient fhirClient = new FHIRToolingClient("http://my.fhir.domain/myServiceRoot", "fhir/my-tool");
 * </code></pre>
 * <p>
 * Default Accept and Content-Type headers are application/fhir+xml and application/fhir+json.
 * <p>
 * The format can be changed with setPreferredResourceFormat(), before the client is frozen.
 * If the server's metadata can only be fetched in another format, a client that isn't frozen switches to that format,
 * and a frozen one fails (see getCapabilities).
 * <p>
 * Each request reads the format once, so that its body and its headers agree even if the format changes while it is
 * being built (only possible before the client is frozen).
 * <p>
 * <b>Threads and freezing.</b> A client is set up first, and then used, and it can be used by several threads
 * at once. A client that is shared is frozen (freeze()): after that, every setter of its configuration - the
 * client headers, the format, the languages, the request id provider, the timeouts, the maximum record count,
 * the network client, the address - throws an IllegalStateException. Some things can change at any time,
 * frozen or not: the cache id (setCacheId), which the server issues and can lose while the client is in use,
 * and the user agent, logger and timeout factor, which a worker context passes on to its clients
 * whenever the application sets them. A terminology client manager freezes every client it owns.
 * See FHIRBaseToolingClient
 * <p>
 * TODO Review all sad paths.
 *
 * @author Claude Nanjo
 */
public class FHIRToolingClient extends FHIRBaseToolingClient {

  private static final Logger logger = LoggerFactory.getLogger(FHIRToolingClient.class);

  public static final String DATETIME_FORMAT = "yyyy-MM-dd'T'HH:mm:ssK";
  public static final String DATE_FORMAT = "yyyy-MM-dd";
  public static final String hostKey = "http.proxyHost";
  public static final String portKey = "http.proxyPort";
  private static final int MAX_GET_URL_LENGTH = 2000;

  private String base;
  private ResourceAddress resourceAddress;
  private volatile ResourceFormat preferredResourceFormat;
  private int maxResultSetSize = -1;//_count
  private volatile CapabilityStatement capabilities;
  @Getter
  private volatile Client client = new Client();







  //Pass endpoint for client - URI
  public FHIRToolingClient(String baseServiceUrl, String userAgent) throws URISyntaxException {
    preferredResourceFormat = ResourceFormat.RESOURCE_JSON;
    setUserAgent(userAgent);
    initialize(baseServiceUrl);
  }

  /**
   * The address of the server. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  public void initialize(String baseServiceUrl) throws URISyntaxException {
    checkNotFrozen("address");
    base = baseServiceUrl;
    client.setBase(base);
    resourceAddress = new ResourceAddress(baseServiceUrl);
    this.maxResultSetSize = -1;
  }

  /**
   * The format (JSON or XML) of requests, and the one asked for in responses. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  public void setPreferredResourceFormat(ResourceFormat preferredResourceFormat) {
    checkNotFrozen("format");
    this.preferredResourceFormat = preferredResourceFormat;
  }

  /**
   * The object that makes the HTTP requests (replaced in tests). Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  public void setClient(Client client) {
    checkNotFrozen("network client");
    this.client = client;
  }

  public String getPreferredResourceFormat() {
    return preferredResourceFormat.getHeader();
  }

  public int getMaximumRecordCount() {
    return maxResultSetSize;
  }

  /**
   * The maximum number of results to ask for (_count). Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  public void setMaximumRecordCount(int maxResultSetSize) {
    checkNotFrozen("maximum record count");
    this.maxResultSetSize = maxResultSetSize;
  }

  private static List<ResourceFormat> getResourceFormatsWithPreferredFirst(ResourceFormat preferred) {
    return Stream.concat(
      Arrays.stream(new ResourceFormat[]{preferred}),
      Arrays.stream(ResourceFormat.values()).filter(a -> a != preferred)
    ).collect(Collectors.toList());
  }

  /**
   * Fetch the server's metadata in the preferred format, and if the server won't give it in that format, in each of
   * the other formats in turn. Only a server that answers, but not in the format asked for (a 406 or 415, or an
   * answer that can't be read), is asked again in another format. If the server can't be reached, or answers with
   * any other error, asking again in another format won't help, and the fetch fails (with that error as the
   * cause).
   * <p>
   * A server that can't be found or connected to (its name doesn't resolve, the connection is refused) is tried again
   * a few times first, with a growing pause, in the same format: this is the first request made of a server, it's
   * where a momentary network failure shows up, and without the metadata the server can't be used at all. A server
   * that answers isn't asked again, whatever it answers, and nor is one that timed out.
   * <p>
   * If only another format works, a client that isn't frozen uses that format from then on. A frozen client is
   * shared - other threads are building requests in its format - so its format can't change, and the fetch fails:
   * the format has to be set before the client is shared (a terminology client context fetches the metadata before
   * it freezes its client, so this happens there)
   */
  private <T extends Resource> T getCapabilities(URI resourceUri, String message, String exceptionMessage) throws FHIRException {
    final ResourceFormat preferred = preferredResourceFormat;
    EFhirClientException last = null;
    for (ResourceFormat attemptedResourceFormat : getResourceFormatsWithPreferredFirst(preferred)) {
      T output;
      try {
        output = fetchMetadata(resourceUri, attemptedResourceFormat, message);
      } catch (EFhirClientException e) {
        if (!isFormatProblem(e)) {
          throw new FHIRException(exceptionMessage + ": " + e.getMessage(), e);
        }
        logger.warn("Failed attempt to fetch " + ManagedWebAccessUtils.forLog(resourceUri) + " as " + attemptedResourceFormat.getHeader(), e);
        last = e;
        continue;
      } catch (IOException e) {
        throw new FHIRException(exceptionMessage + ": " + e.getMessage(), e);
      }
      if (attemptedResourceFormat != preferred) {
        if (isFrozen()) {
          throw new FHIRException(exceptionMessage + ": the server only answers in " + attemptedResourceFormat.getHeader()
            + ", and this client is shared, so it can't change from " + preferred.getHeader()
            + ". Set the format (setPreferredResourceFormat) before the client is shared");
        }
        preferredResourceFormat = attemptedResourceFormat;
      }
      return output;
    }
    throw new FHIRException(exceptionMessage + (last == null ? "" : ": " + last.getMessage()), last);
  }

  /**
   * One request for the server's metadata, made again (see ManagedWebAccessUtils.CONNECT_RETRY_PAUSES) while the
   * server can't be found or connected to. Any other failure is the caller's to deal with
   */
  private <T extends Resource> T fetchMetadata(URI resourceUri, ResourceFormat format, String message) throws IOException {
    for (int attempt = 0; ; attempt++) {
      try {
        return (T) client.issueGetResourceRequest(resourceUri,
          withVer(format.getHeader(), "5.0"),
          generateHeaders(false),
          message,
          timeoutNormal).getReference();
      } catch (IOException e) {
        if (attempt >= ManagedWebAccessUtils.CONNECT_RETRY_PAUSES.length || !ManagedWebAccessUtils.isConnectFailure(e)) {
          throw e;
        }
        long pause = ManagedWebAccessUtils.CONNECT_RETRY_PAUSES[attempt];
        logger.warn("Unable to connect to " + ManagedWebAccessUtils.forLog(resourceUri) + " (" + e.getMessage() + "): trying again in " + (pause / 1000) + " seconds");
        try {
          pauseBeforeRetry(pause);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
    }
  }

  /** The wait before the server's metadata is asked for again */
  protected void pauseBeforeRetry(long millis) throws InterruptedException {
    Thread.sleep(millis);
  }

  /**
   * Whether the server answered, but couldn't or wouldn't answer in the format asked for: 406 (Not Acceptable), 415
   * (Unsupported Media Type), or a successful answer that couldn't be read
   */
  private static boolean isFormatProblem(EFhirClientException e) {
    int code = e.getCode();
    return code == 406 || code == 415 || (code >= 200 && code < 300);
  }

  public TerminologyCapabilities getTerminologyCapabilities() {
    TerminologyCapabilities capabilities = null;

    try {
      capabilities = getCapabilities(resourceAddress.resolveMetadataTxCaps(),
        "TerminologyCapabilities",
        "Error fetching the server's terminology capabilities");
    } catch (ClassCastException e) {
      throw new FHIRException("Unexpected response format for Terminology Capability metadata", e);
    }
    return capabilities;
  }

  public CapabilityStatement getCapabilitiesStatement() {
    CapabilityStatement capabilityStatement = null;

      capabilityStatement = getCapabilities(resourceAddress.resolveMetadataUri(false),

        "CapabilitiesStatement", "Error fetching the server's capability statement");
    return capabilityStatement;
  }

  public CapabilityStatement getCapabilitiesStatementQuick() throws EFhirClientException {
    if (capabilities != null) return capabilities;

       capabilities = getCapabilities(resourceAddress.resolveMetadataUri(true),

        "CapabilitiesStatement-Quick",
        "Error fetching the server's capability statement");

    return capabilities;
  }

  public Resource read(String resourceClass, String id) {// TODO Change this to AddressableResource
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<Resource> result = null;
    try {
      result = client.issueGetResourceRequest(resourceAddress.resolveGetUriFromResourceClassAndId(resourceClass, id),
          withVer(fmt, "5.0"), generateHeaders(false), "Read " + resourceClass + "/" + id,
          timeoutNormal);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(),
            (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      throw new FHIRException(e);
    }
    return result.getPayload();
  }

  
  public <T extends Resource> T read(Class<T> resourceClass, String id) {//TODO Change this to AddressableResource
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issueGetResourceRequest(resourceAddress.resolveGetUriFromResourceClassAndId(resourceClass, id),
        withVer(fmt, "5.0"),
        generateHeaders(false),
        "Read " + resourceClass.getName() + "/" + id,
        timeoutNormal);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      throw new FHIRException(e);
    }
    return result.getPayload();
  }

  public <T extends Resource> T vread(Class<T> resourceClass, String id, String version) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issueGetResourceRequest(resourceAddress.resolveGetUriFromResourceClassAndIdAndVersion(resourceClass, id, version),
        withVer(fmt, "5.0"),
        generateHeaders(false),
        "VRead " + resourceClass.getName() + "/" + id + "/?_history/" + version,
        timeoutNormal);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      throw new FHIRException("Error trying to read this version of the resource", e);
    }
    return result.getPayload();
  }

  public <T extends Resource> T getCanonical(Class<T> resourceClass, String canonicalURL) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issueGetResourceRequest(resourceAddress.resolveGetUriFromResourceClassAndCanonical(resourceClass, canonicalURL),
        withVer(fmt, "5.0"),
        generateHeaders(false),
        "Read " + resourceClass.getName() + "?url=" + canonicalURL,
        timeoutNormal);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      handleException(0, "An error has occurred while trying to read this version of the resource", e);
    }
    Bundle bnd = (Bundle) result.getPayload();
    if (bnd.getEntry().size() == 0)
      throw new EFhirClientException(0, "No matching resource found for canonical URL '" + canonicalURL + "'");
    if (bnd.getEntry().size() > 1)
      throw new EFhirClientException(0, "Multiple matching resources found for canonical URL '" + canonicalURL + "'");
    return (T) bnd.getEntry().get(0).getResource();
  }

  public Resource update(Resource resource) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePutRequest(resourceAddress.resolveGetUriFromResourceClassAndId(resource.getClass(), resource.getId()),
        ByteUtils.resourceToByteArray(resource, false, isJson(fmt), false),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "Update " + resource.fhirType() + "/" + resource.getId(),
        timeoutOperation);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      throw new EFhirClientException(0, "An error has occurred while trying to update this resource", e);
    }
    // TODO oe 26.1.2015 could be made nicer if only OperationOutcome locationheader is returned with an operationOutcome would be returned (and not  the resource also) we make another read
    try {
      OperationOutcome operationOutcome = (OperationOutcome) result.getPayload();
      ResourceAddress.ResourceVersionedIdentifier resVersionedIdentifier = ResourceAddress.parseCreateLocation(result.getLocation());
      return this.vread(resource.getClass(), resVersionedIdentifier.getId(), resVersionedIdentifier.getVersionId());
    } catch (ClassCastException e) {
      // if we fall throught we have the correct type already in the create
    }

    return result.getPayload();
  }

  public <T extends Resource> T update(Class<T> resourceClass, T resource, String id) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issuePutRequest(resourceAddress.resolveGetUriFromResourceClassAndId(resourceClass, id),
        ByteUtils.resourceToByteArray(resource, false, isJson(fmt), false),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "Update " + resource.fhirType() + "/" + id,
        timeoutOperation);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      throw new EFhirClientException(0, "An error has occurred while trying to update this resource", e);
    }
    // TODO oe 26.1.2015 could be made nicer if only OperationOutcome	locationheader is returned with an operationOutcome would be returned (and not	the resource also) we make another read
    try {
      OperationOutcome operationOutcome = (OperationOutcome) result.getPayload();
      ResourceAddress.ResourceVersionedIdentifier resVersionedIdentifier = ResourceAddress.parseCreateLocation(result.getLocation());
      return this.vread(resourceClass, resVersionedIdentifier.getId(), resVersionedIdentifier.getVersionId());
    } catch (ClassCastException e) {
      // if we fall through we have the correct type already in the create
    }

    return result.getPayload();
  }

  public <T extends Resource> Parameters operateType(Class<T> resourceClass, String name, Parameters params) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    boolean complex = false;
    for (ParametersParameterComponent p : params.getParameter())
      complex = complex || !(p.getValue() instanceof PrimitiveType);
    String ps = "";
    try {
      if (!complex)
        for (ParametersParameterComponent p : params.getParameter())
          if (p.getValue() instanceof PrimitiveType)
            ps += Utilities.encodeUriParam(p.getName(), ((PrimitiveType) p.getValue()).asStringValue()) + "&";
      ResourceRequest<T> result;
      URI url = resourceAddress.resolveOperationURLFromClass(resourceClass, name, ps);
      if (!complex && url.toString().length() > MAX_GET_URL_LENGTH) {
        // all the parameters are simple, but the URL is too long for a GET, so send them in the body instead
        complex = true;
        url = resourceAddress.resolveOperationURLFromClass(resourceClass, name, "");
      }
      if (complex) {
        byte[] body = ByteUtils.resourceToByteArray(params, false, isJson(fmt), true);
        result = client.issuePostRequest(url, body, withVer(fmt, "5.0"), generateHeaders(true),
            "POST " + resourceClass.getName() + "/$" + name, timeoutLong);
      } else {
        result = client.issueGetResourceRequest(url, withVer(fmt, "5.0"), generateHeaders(false), "GET " + resourceClass.getName() + "/$" + name, timeoutLong);
      }
      throwExceptionIfResultIsUnsuccessful(result);
      if (result.getPayload() instanceof Parameters) {
        return (Parameters) result.getPayload();
      } else {
        Parameters p_out = new Parameters();
        p_out.addParameter().setName("return").setResource(result.getPayload());
        return p_out;
      }
    } catch (Exception e) {
      handleException(0, "Error performing tx5 operation '"+name+": "+e.getMessage()+"' (parameters = \"" + ps+"\")", e);
    }
    return null;
  }

  /**
   * Invoke a system-level (base) operation by POST: &lt;base&gt;/$name?query, with the
   * given Parameters as the body. Used for $cache-control. Any client headers
   * (e.g. x-cache-id) are included via generateHeaders.
   */
  public Parameters operateSystem(String name, String query, Parameters params) throws IOException {
    recordUse();
    String fmt = getPreferredResourceFormat();
    URI url = resourceAddress.getBaseServiceUri().resolve("$" + name + (query == null || query.isEmpty() ? "" : "?" + query));
    byte[] body = ByteUtils.resourceToByteArray(params == null ? new Parameters() : params, false, isJson(fmt), true);
    ResourceRequest<Resource> result = client.issuePostRequest(url, body, withVer(fmt, "5.0"), generateHeaders(true),
        "POST $" + name, timeoutLong);
    throwExceptionIfResultIsUnsuccessful(result);
    if (result.getPayload() instanceof Parameters) {
      return (Parameters) result.getPayload();
    }
    Parameters p_out = new Parameters();
    if (result.getPayload() != null) {
      p_out.addParameter().setName("return").setResource(result.getPayload());
    }
    return p_out;
  }

  private <T extends Resource> void throwExceptionIfResultIsUnsuccessful(ResourceRequest<T> result) {
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), serverErrorMessage(result.getHttpStatus(), (OperationOutcome) result.getPayload()), (OperationOutcome) result.getPayload());
    }
  }

  /**
   * Build a human-readable error message for an unsuccessful server response,
   * folding in the server's OperationOutcome detail text (e.g. the cache-id-unknown
   * message) so it isn't lost behind a bare status code.
   */
  private String serverErrorMessage(int status, OperationOutcome oo) {
    String msg = "Server returned error code " + status;
    if (oo != null && oo.hasIssue()) {
      org.hl7.fhir.r5.model.OperationOutcome.OperationOutcomeIssueComponent iss = oo.getIssueFirstRep();
      String detail = (iss.hasDetails() && iss.getDetails().hasText()) ? iss.getDetails().getText() : iss.getDiagnostics();
      if (detail != null && !detail.isEmpty()) {
        msg = msg + ": " + detail;
      }
    }
    return msg;
  }

  public Bundle transaction(Bundle batch) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    Bundle transactionResult = null;
    try {
      transactionResult = client.postBatchRequest(resourceAddress.getBaseServiceUri(), ByteUtils.resourceToByteArray(batch, false, isJson(fmt), false), withVer(fmt, "5.0"),
          generateHeaders(true),
          "transaction", timeoutOperation + (timeoutEntry * batch.getEntry().size()));
    } catch (Exception e) {
      handleException(0, "An error occurred trying to process this transaction request", e);
    }
    return transactionResult;
  }

  @SuppressWarnings("unchecked")
  public <T extends Resource> OperationOutcome validate(Class<T> resourceClass, T resource, String id) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveValidateUri(resourceClass, id),
        ByteUtils.resourceToByteArray(resource, false, isJson(fmt), false),
        withVer(fmt, "5.0"), generateHeaders(true),
        "POST " + resourceClass.getName() + (id != null ? "/" + id : "") + "/$validate", timeoutLong);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      handleException(0, "An error has occurred while trying to validate this resource", e);
    }
    return (OperationOutcome) result.getPayload();
  }
  
  @SuppressWarnings("unchecked")
  public <T extends Resource> OperationOutcome validate(Resource resource, String id) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<T> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveValidateUri(resource.fhirType(), id),
        ByteUtils.resourceToByteArray(resource, false, isJson(fmt), false),
        withVer(fmt, "5.0"), generateHeaders(true),
        "POST " + resource.fhirType() + (id != null ? "/" + id : "") + "/$validate", timeoutLong);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (Exception e) {
      handleException(0, "An error has occurred while trying to validate this resource", e);
    }
    return (OperationOutcome) result.getPayload();
  }

  /**
   * Helper method to prevent nesting of previously thrown EFhirClientExceptions. If the e param is an instance of
   * EFhirClientException, it will be rethrown. Otherwise, a new EFhirClientException will be thrown with e as the
   * cause.
   *
   * @param code The EFhirClientException code.
   * @param message The EFhirClientException message.
   * @param e The exception.
   * @throws EFhirClientException representing the exception.
   */
  protected void handleException(int code, String message, Exception e) throws EFhirClientException {
    if (e instanceof EFhirClientException) {
      throw (EFhirClientException) e;
    } else {
      throw new EFhirClientException(code, message, e);
    }
  }

  /**
   * Helper method to determine whether desired resource representation
   * is Json or XML.
   *
   * @param format The format
   * @return true if the format is JSON, false otherwise
   */
  protected boolean isJson(String format) {
    boolean isJson = false;
    if (format.toLowerCase().contains("json")) {
      isJson = true;
    }
    return isJson;
  }

  public Bundle fetchFeed(String url) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    Bundle feed = null;
    try {
      feed = client.issueGetFeedRequest(new URI(url), fmt, generateHeaders(false));
    } catch (Exception e) {
      handleException(0, "An error has occurred while trying to read a bundle", e);
    }
    return feed;
  }

  public ValueSet expandValueset(ValueSet source, Parameters expParams) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    Parameters p = expParams == null ? new Parameters() : expParams.copy();
    if (source != null) {
      p.addParameter().setName("valueSet").setResource(source);
    }
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(ValueSet.class, "expand"),
          ByteUtils.resourceToByteArray(p, false, isJson(fmt), true),
          withVer(fmt, "5.0"),
          generateHeaders(true),
          source == null ? "ValueSet/$expand" : "ValueSet/$expand?url=" + source.getUrl(),
          timeoutExpand);
    } catch (IOException e) {
      throw new FHIRException(e);
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return result == null ? null : (ValueSet) result.getPayload();
  }

  private Parameters asParameters(Map<String, String> params) {
    Parameters p = new Parameters();
    for (Map.Entry<String, String> e : params.entrySet()) {
      p.addParameter().setName(e.getKey()).setValue(new StringType(e.getValue()));
    }
    return p;
  }

  public Parameters lookupCode(Map<String, String> params) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    URI url = resourceAddress.resolveOperationUri(CodeSystem.class, "lookup", params);
    if (url.toString().length() > MAX_GET_URL_LENGTH) {
      // too long for a GET, so send the parameters in the body instead
      return lookupCode(asParameters(params));
    }
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issueGetResourceRequest(url,
        withVer(fmt, "5.0"),
        generateHeaders(false),
        "CodeSystem/$lookup",
        timeoutNormal);
    } catch (IOException e) {
      e.printStackTrace();
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return (Parameters) result.getPayload();
  }

  public Parameters lookupCode(Parameters p) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(CodeSystem.class, "lookup"),
          ByteUtils.resourceToByteArray(p, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "CodeSystem/$lookup",
        timeoutNormal);
    } catch (IOException e) {
      e.printStackTrace();
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return (Parameters) result.getPayload();
  }

  public Parameters translate(Parameters p) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(ConceptMap.class, "translate"),
        ByteUtils.resourceToByteArray(p, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "ConceptMap/$translate",
        timeoutNormal);
    } catch (IOException e) {
      e.printStackTrace();
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return (Parameters) result.getPayload();
  }

  public Parameters doCompare(Parameters p) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(ValueSet.class, "compare"),
        ByteUtils.resourceToByteArray(p, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "ValueSet/$compare",
        timeoutNormal);
    } catch (IOException e) {
      e.printStackTrace();
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return (Parameters) result.getPayload();
  }

  public String getAddress() {
    return base;
  }

  /**
   * $closure with the caller's own Parameters (name, concept, version, and whatever else the
   * server supports), for callers that need more than initializeClosure / updateClosure offer.
   */
  public ConceptMap closure(Parameters p) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(null, "closure", new HashMap<String, String>()),
        ByteUtils.resourceToByteArray(p, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "Closure",
        timeoutOperation);
    } catch (IOException e) {
      throw new FHIRException(e);
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
    }
    return (ConceptMap) result.getPayload();
  }

  public ConceptMap initializeClosure(String name) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    Parameters params = new Parameters();
    params.addParameter().setName("name").setValue(new StringType(name));
    ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(null, "closure", new HashMap<String, String>()),
        ByteUtils.resourceToByteArray(params, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "Closure?name=" + name,
        timeoutNormal);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (IOException e) {
      e.printStackTrace();
    }
    return result == null ? null : (ConceptMap) result.getPayload();
  }

  public ConceptMap updateClosure(String name, Coding coding) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    Parameters params = new Parameters();
    params.addParameter().setName("name").setValue(new StringType(name));
    params.addParameter().setName("concept").setValue(coding);
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issuePostRequest(resourceAddress.resolveOperationUri(null, "closure", new HashMap<String, String>()),
        ByteUtils.resourceToByteArray(params, false, isJson(fmt), true),
        withVer(fmt, "5.0"),
        generateHeaders(true),
        "UpdateClosure?name=" + name,
        timeoutOperation);
      if (result.isUnsuccessfulRequest()) {
        throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(), (OperationOutcome) result.getPayload());
      }
    } catch (IOException e) {
      e.printStackTrace();
    }
    return result == null ? null : (ConceptMap) result.getPayload();
  }

  public long getTimeout() {
    return client.getTimeout();
  }

  /**
   * The timeout of the network client. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  public void setTimeout(long timeout) {
    checkNotFrozen("timeout");
    client.setTimeout(timeout);
  }

  public ToolingClientLogger getLogger() {
    return client.getLogger();
  }

  /**
   * Where requests and responses are logged. Can be set at any time, frozen or not: it takes effect for the requests that follow
   */
  public void setLogger(ToolingClientLogger logger) {
    client.setLogger(logger);
  }



  public String getServerVersion() {
    if (capabilities == null) {
      try {
        getCapabilitiesStatementQuick();
      } catch (Throwable e) {
        //#TODO  This is creepy. Shouldn't we report this at some level?
      }
    }
    return capabilities == null ? null : capabilities.getSoftware().getVersion();
  }

  public Bundle search(String type, String criteria) {
    recordUse();
    return fetchFeed(Utilities.pathURL(base, type+criteria));
  }
  
  public <T extends Resource> T fetchResource(Class<T> resourceClass, String id) {
    recordUse();
    String fmt = getPreferredResourceFormat();
    org.hl7.fhir.r5.utils.client.network.ResourceRequest<Resource> result = null;
    try {
      result = client.issueGetResourceRequest(resourceAddress.resolveGetResource(resourceClass, id),
          withVer(fmt, "5.0"), generateHeaders(false), resourceClass.getName()+"/"+id, timeoutNormal);
    } catch (IOException e) {
      throw new FHIRException(e);
    }
    if (result.isUnsuccessfulRequest()) {
      throw new EFhirClientException(result.getHttpStatus(), "Server returned error code " + result.getHttpStatus(),
          (OperationOutcome) result.getPayload());
    }
    return (T) result.getPayload();
  }



}
