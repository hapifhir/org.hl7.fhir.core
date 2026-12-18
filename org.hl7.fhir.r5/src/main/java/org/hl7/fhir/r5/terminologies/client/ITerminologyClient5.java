package org.hl7.fhir.r5.terminologies.client;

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


import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.utils.client.ResourceFormat;
import org.hl7.fhir.r5.utils.client.network.ClientHeaders;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.http.HTTPHeader;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Map;
import org.hl7.fhir.utilities.ITerminologyRequestIdProvider;

/**
 * A terminology server, as the worker context uses it, whatever version of FHIR the server speaks.
 * <p>
 * <b>Threads and freezing.</b> A client is set up first, and then used, and it is used by every thread that uses
 * the worker context. Its configuration - the client headers, the format, the languages, the request id provider -
 * is set before it is shared, and once it is frozen (freeze()) the setters for those throw an IllegalStateException.
 * A terminology client manager freezes every client it owns, so code that is handed a client by a manager (or by a
 * TerminologyClientContext) can't reconfigure it. What can still be set, at any time and from any thread, is the
 * cache id (setCacheId), which changes while the client is in use, and the user agent, logger, retry count and
 * timeout factor, which the worker context passes on whenever the application sets them. Each setter says which
 * kind it is.
 */
public interface ITerminologyClient5 {
  public enum CacheControlMode {START_CACHE, END_CACHE;

    public String toCode() {
      switch (this) {
        case START_CACHE: return "start";
        case END_CACHE: return "end";
        default: throw new IllegalArgumentException("Unknown cache mode: " + this);
      }
    }
  }
  EnumSet<FhirPublication> supportableVersions();
  void setAllowedVersions(EnumSet<FhirPublication> versions);
  EnumSet<FhirPublication> getAllowedVersions();
  FhirPublication getActualVersion();
  
  String getId();
  String getAddress();
  String getServerVersion();
  TerminologyCapabilities getTerminologyCapabilities() throws FHIRException;
  ValueSet expandValueset(ValueSet vs, Parameters p) throws FHIRException;
  Parameters validateCS(Parameters pin) throws FHIRException;
  Parameters validateVS(Parameters pin) throws FHIRException;
  Parameters batchValidateCS(Parameters pin) throws FHIRException;
  Parameters batchValidateVS(Parameters pin) throws FHIRException;
  Parameters subsumes(Parameters pin) throws FHIRException;
  Parameters getValueSetRelationship(ValueSet vsThis, ValueSet vsOther) throws FHIRException, IOException;
  /**
   * Invoke the system-level $cache-control operation. mode is "start" (create a
   * cache and return its server-issued id in the response Parameters), "end"
   * (release the cache named by the x-cache-id header), or "check". body may carry
   * resources to front-load on start, or be null.
   */
  Parameters cacheControl(CacheControlMode mode, Parameters body) throws FHIRException, IOException;
  /**
   * Multiplies the default timeouts. Can be set at any time, frozen or not: it takes effect for the requests that follow
   */
  ITerminologyClient5 setTimeoutFactor(int i) throws FHIRException;
  ToolingClientLogger getLogger();
  /**
   * Where requests and responses are logged. Can be set at any time, frozen or not: it takes effect for the requests that follow
   */
  ITerminologyClient5 setLogger(ToolingClientLogger txLog) throws FHIRException;
  int getRetryCount() throws FHIRException;
  /**
   * How many times a failed request is tried again. Can be set at any time, frozen or not: it takes effect for the requests that follow
   */
  ITerminologyClient5 setRetryCount(int retryCount) throws FHIRException;
  /**
   * The format (JSON or XML) of requests and responses. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  ITerminologyClient5 setFormat(ResourceFormat fmt) throws FHIRException;
  /**
   * What supplies the X-Request-Id header of each request. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  ITerminologyClient5 setRequestIdProvider(ITerminologyRequestIdProvider provider) throws FHIRException;
  CapabilityStatement getCapabilitiesStatement() throws FHIRException;
  CapabilityStatement getCapabilitiesStatementQuick() throws FHIRException;
  Parameters lookupCode(Map<String, String> params) throws FHIRException;
  Parameters lookupCode(Parameters params) throws FHIRException;
  Parameters translate(Parameters params) throws FHIRException;
  Parameters doCompare(Parameters params) throws FHIRException;
  Bundle batch(Bundle batch);
  CanonicalResource read(String type, String id);
  Iterable<HTTPHeader> getClientHeaders();

  /**
   * Replaces the client headers completely. For use while the client is being set up: once the client is
   * frozen, this throws an IllegalStateException. The cache id is not a client header - see setCacheId
   */
  ITerminologyClient5 setClientHeaders(ClientHeaders clientHeaders);

  /**
   * Adds a single client header, without replacing the rest (setClientHeaders clears any headers added this way).
   * For use while the client is being set up: once the client is frozen, this throws an IllegalStateException
   */
  ITerminologyClient5 addClientHeader(HTTPHeader header);

  /**
   * The id of the cache the server keeps for this client (null for none), sent on every request as the
   * X-Cache-Id header. Unlike the rest of the client's configuration this changes while the client is in use -
   * the server issues the id, and can lose it - so it can be set at any time, from any thread, frozen or not
   */
  ITerminologyClient5 setCacheId(String cacheId);
  String getCacheId();

  /**
   * The client is set up, and is about to be shared between threads: from now on, changing its configuration
   * (headers, format, languages, request id provider) throws an IllegalStateException. The cache id, the user
   * agent, the logger, the retry count and the timeout factor can still be set. A terminology client manager
   * freezes every client it owns
   */
  void freeze();
  boolean isFrozen();

  /**
   * The User-Agent header of every request. Can be set at any time, frozen or not: it takes effect for the requests that follow
   */
  ITerminologyClient5 setUserAgent(String userAgent);
  /**
   * The Accept-Language header of every request. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  ITerminologyClient5 setAcceptLanguage(String lang);
  /**
   * The Content-Language header of every request that has a body. Part of the client's configuration: throws an IllegalStateException once the client is frozen (see freeze())
   */
  ITerminologyClient5 setContentLanguage(String lang);
  String getUserAgent();
  int getUseCount();
  Bundle search(String type, String criteria); 
  
  // internal conversion logging
  public interface ITerminologyConversionLogger {
    void log(String name, String mode, String resourceType, String version, byte[] cnt);
  }
  void setConversionLogger(ITerminologyConversionLogger logger);
  OperationOutcome validateResource(Resource vs);
}