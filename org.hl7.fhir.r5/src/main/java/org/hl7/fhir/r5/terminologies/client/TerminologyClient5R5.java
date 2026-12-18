package org.hl7.fhir.r5.terminologies.client;

import java.net.URISyntaxException;
import java.util.EnumSet;
import java.util.Map;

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


import java.io.IOException;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.utils.client.FHIRToolingClient;
import org.hl7.fhir.r5.utils.client.ResourceFormat;
import org.hl7.fhir.r5.utils.client.network.ClientHeaders;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.ITerminologyRequestIdProvider;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.http.HTTPHeader;

/**
 * A client for an R5 terminology server, for the R5 worker context.
 * <p>
 * Set it up, then share it: once it is frozen (freeze(), which a terminology client manager does to every client
 * it owns) its client headers, format, languages and request id provider can't be changed - the setters throw an
 * IllegalStateException. The cache id, user agent, logger, retry count and timeout factor still can.
 * See ITerminologyClient5
 */
public class TerminologyClient5R5 implements ITerminologyClient5 {

  public static class TerminologyClientR5Factory implements ITerminologyClientFactory5 {

    @Override
    public ITerminologyClient5 makeClientR5(String id, String url, String userAgent, ToolingClientLogger logger) throws URISyntaxException {
      return new TerminologyClient5R5(id, checkEndsWith("/r5", url), userAgent);
    }

    private String checkEndsWith(String term, String url) {
      if (url.endsWith(term))
        return url;
      if (Utilities.isTxFhirOrgServer(url)) {
        return Utilities.pathURL(url, term);
      }
      return url;
    }

    @Override
    public String getVersion() {
      return "5.0.0";
    }
  }

  private final FHIRToolingClient client;
  // replaced, never changed: see addClientHeader
  private volatile ClientHeaders clientHeaders;
  private String id;

  public TerminologyClient5R5(String id, String address, String userAgent) throws URISyntaxException {
    this.client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(new ClientHeaders());
    this.id = id;
  }

  @Override
  public String getId() {
    return id;
  }

  public TerminologyClient5R5(String id, String address, String userAgent, ClientHeaders clientHeaders) throws URISyntaxException {
    this.client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(clientHeaders);
    this.id = id;
  }

  public EnumSet<FhirPublication> supportableVersions() {
    // todo
    return EnumSet.range(FhirPublication.STU3, FhirPublication.R5);
  }
  
  public void setAllowedVersions(EnumSet<FhirPublication> versions) {
    // todo
  }
  
  public EnumSet<FhirPublication> getAllowedVersions() {
    return null; // todo
  }
  
  public FhirPublication getActualVersion() {
    return FhirPublication.R5;
  }
  
  
  @Override
  public TerminologyCapabilities getTerminologyCapabilities() {
    return client.getTerminologyCapabilities();
  }

  @Override
  public String getAddress() {
    return client.getAddress();
  }

  @Override
  public ValueSet expandValueset(ValueSet vs, Parameters p) {
    return client.expandValueset(vs, p);
  }

  @Override
  public Parameters validateCS(Parameters pin) {
    return client.operateType(CodeSystem.class, "validate-code", pin);
  }

  @Override
  public Parameters batchValidateCS(Parameters pin) {
    return client.operateType(CodeSystem.class, "batch-validate-code", pin);
  }

  @Override
  public Parameters subsumes(Parameters pin) {
    return client.operateType(CodeSystem.class, "subsumes", pin);
  }

  public Parameters getValueSetRelationship(ValueSet vsThis, ValueSet vsOther) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("thisValueSet").setResource(vsThis);
    pIn.addParameter().setName("otherValueSet").setResource(vsOther);
    pIn.addParameter().setName("diagnostics").setValue(new BooleanType(true));
    return client.operateType(ValueSet.class, "compare", pIn);
  }


  @Override
  public Parameters validateVS(Parameters pin) {
    return client.operateType(ValueSet.class, "validate-code", pin);
  }

  @Override
  public Parameters batchValidateVS(Parameters pin) {
    return client.operateType(ValueSet.class, "batch-validate-code", pin);
  }

  @Override
  public Parameters cacheControl(CacheControlMode mode, Parameters body) throws FHIRException, IOException {
    return client.operateSystem("cache-control", "mode=" + mode.toCode(), body);
  }

  @Override
  public ITerminologyClient5 setTimeoutFactor(int i) {
    client.setTimeoutFactor(i);
    return this;
  }

  @Override
  public ToolingClientLogger getLogger() {
    return client.getLogger();
  }
  
  @Override
  public ITerminologyClient5 setLogger(ToolingClientLogger txLog) {
    client.setLogger(txLog);
    return this;
  }

  @Override
  public CapabilityStatement getCapabilitiesStatementQuick() {
    return client.getCapabilitiesStatementQuick();
  }

  @Override
  public CapabilityStatement getCapabilitiesStatement() {
    return client.getCapabilitiesStatement();
  }

  @Override
  public Parameters lookupCode(Map<String, String> params) {
    return client.lookupCode(params);
  }

  @Override
  public Parameters lookupCode(Parameters params) {
    return client.lookupCode(params);
  }

  @Override
  public ITerminologyClient5 setRetryCount(int retryCount) throws FHIRException {
    client.setRetryCount(retryCount);
    return this;
  }

  @Override
  public ITerminologyClient5 setFormat(ResourceFormat fmt) throws FHIRException {
    this.client.setPreferredResourceFormat(fmt);
    return this;
  }

  @Override
  public ITerminologyClient5 setRequestIdProvider(ITerminologyRequestIdProvider provider) throws FHIRException {
    this.client.setRequestIdProvider(provider);
    return this;
  }

  @Override
  public int getRetryCount() throws FHIRException {
    return client.getRetryCount();
  }

  @Override
  public Bundle batch(Bundle batch) {
    return client.transaction(batch);
  }

  @Override
  public CanonicalResource read(String type, String id) {
    Class<Resource> t;
    try {
      t = (Class<Resource>) Class.forName("org.hl7.fhir.r5.model." + type);// todo: do we have to deal with any resource renaming? Use cases are limited...
    } catch (ClassNotFoundException e) {
      throw new FHIRException("Unable to fetch resources of type " + type + " in R5");
    }
    org.hl7.fhir.r5.model.Resource r5 = client.read(t, id);
    if (r5 == null) {
      throw new FHIRException("Unable to convert resource " + Utilities.pathURL(getAddress(), type, id) + " to R5 (internal representation)");
    }
    if (!(r5 instanceof CanonicalResource)) {
      throw new FHIRException("Unable to convert resource " + Utilities.pathURL(getAddress(), type, id) + " to R5 canonical resource (internal representation)");
    }
    return (CanonicalResource) r5;
  }

  @Override
  public Iterable<HTTPHeader> getClientHeaders() {
    return clientHeaders.headers();
  }

  @Override
  public ITerminologyClient5 setClientHeaders(ClientHeaders clientHeaders) {
    // the client refuses if it is frozen, so ask it first
    this.client.setClientHeaders(clientHeaders == null ? null : clientHeaders.headers());
    this.clientHeaders = clientHeaders == null ? new ClientHeaders() : new ClientHeaders(clientHeaders.headers());
    this.client.setVersionInMimeTypes(true);
    return this;
  }

  @Override
  public ITerminologyClient5 addClientHeader(HTTPHeader header) {
    ClientHeaders current = this.clientHeaders;
    ClientHeaders next = current == null ? new ClientHeaders() : new ClientHeaders(current.headers());
    next.addHeader(header);
    // the client refuses if it is frozen, so ask it first
    this.client.setClientHeaders(next.headers());
    this.clientHeaders = next;
    return this;
  }

  @Override
  public ITerminologyClient5 setCacheId(String cacheId) {
    client.setCacheId(cacheId);
    return this;
  }

  @Override
  public String getCacheId() {
    return client.getCacheId();
  }

  @Override
  public void freeze() {
    client.freeze();
  }

  @Override
  public boolean isFrozen() {
    return client.isFrozen();
  }

  @Override
  public ITerminologyClient5 setUserAgent(String userAgent) {
    client.setUserAgent(userAgent);
    return this;
  }

  @Override
  public String getUserAgent() {
    return client.getUserAgent();
  }

  @Override
  public String getServerVersion() {
    return client.getServerVersion();
  }

  @Override
  public ITerminologyClient5 setAcceptLanguage(String lang) {
    client.setAcceptLanguage(lang);
    return this;
  }
  
  @Override
  public ITerminologyClient5 setContentLanguage(String lang) {
    client.setContentLanguage(lang);
    return this;
  }
  
  @Override
  public int getUseCount() {
    return client.getUseCount();
  }

  public static ITerminologyClientFactory5 factory() {
    return new TerminologyClientR5Factory();
  }

  @Override
  public Bundle search(String type, String criteria) {
    return client.search(type, criteria);
  }

  @Override
  public Parameters translate(Parameters params) throws FHIRException {
    return client.translate(params);
  }

  @Override
  public Parameters doCompare(Parameters params) throws FHIRException {
    return client.doCompare(params);
  }

  @Override
  public void setConversionLogger(ITerminologyConversionLogger logger) {
    // TODO Auto-generated method stub
    
  }

  public OperationOutcome validateResource(Resource res) {
    return client.validate(res, res.getId());
  }
}