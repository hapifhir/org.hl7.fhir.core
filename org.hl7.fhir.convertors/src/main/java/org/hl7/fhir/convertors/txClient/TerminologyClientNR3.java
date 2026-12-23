package org.hl7.fhir.convertors.txClient;

import org.hl7.fhir.convertors.conv30_50.resources30_50.TerminologyCapabilities30_50;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_30_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.dstu3.model.Resource;
import org.hl7.fhir.dstu3.support.utils.client.EFhirClientException;
import org.hl7.fhir.dstu3.support.utils.client.FHIRToolingClient;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.client.ClientHeaders;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.ResourceFormat;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.ITerminologyRequestIdProvider;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.http.HTTPHeader;

import java.io.IOException;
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

/**
 * A client for an R3 terminology server, for the R6 worker context.
 * <p>
 * Set it up, then share it: once it is frozen (freeze(), which a terminology client manager does to every client
 * it owns) its client headers, format, languages and request id provider can't be changed - the setters throw an
 * IllegalStateException. The cache id, user agent, logger and timeout factor still can.
 * See ITerminologyClientN
 */
public class TerminologyClientNR3 implements ITerminologyClientN {

  private final FHIRToolingClient client; // todo: use the R2 client
  // replaced, never changed: see addClientHeader
  private volatile ClientHeaders clientHeaders;
  private String id;
  private IModelContext context;

  public TerminologyClientNR3(IModelContext context, String id, String address, String userAgent) throws URISyntaxException {
    client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(new ClientHeaders());
    this.id = id;
    this.context = context;
  }

  @Override
  public String getId() {
    return id;
  }

  public TerminologyClientNR3(String id, String address, String userAgent, ClientHeaders clientHeaders) throws URISyntaxException {
    client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(clientHeaders);
    this.id = id;
  }

  public EnumSet<FhirPublication> supportableVersions() {
    return client.supportableVersions();
  }
  
  public void setAllowedVersions(EnumSet<FhirPublication> versions) {
   client.setAllowedVersions(versions);
  }
  
  public EnumSet<FhirPublication> getAllowedVersions() {
    return client.getAllowedVersions();
  }
  
  public FhirPublication getActualVersion() {
    return client.getActualVersion();
  }
  
  @Override
  public TerminologyCapabilities getTerminologyCapabilities() throws FHIRException {
    try {
      // via the factory, not TerminologyCapabilities50_N directly: the generated converters read
      // their VersionConvertor out of a ThreadLocal that only the factory sets up, so calling one
      // directly NPEs in copyDomainResource
      return (TerminologyCapabilities) VersionConvertorFactory_50_N.convertResource(
        TerminologyCapabilities30_50.convertTerminologyCapabilities(client.getTerminologyCapabilities()));
    } catch (FHIRException e) {
      throw withStatus(e);
    }
  }

  @Override
  public String getAddress() {
    return client.getAddress();
  }

  @Override
  public ValueSet expandValueset(ValueSet vs, Parameters p) throws FHIRException {
    // vs is null when p names the value set by url, because the server has it
    org.hl7.fhir.dstu3.model.ValueSet vs2 = vs == null ? null : (org.hl7.fhir.dstu3.model.ValueSet) VersionConvertorFactory_30_N.convertResource(vs);
    org.hl7.fhir.dstu3.model.Parameters p2 = p == null ? null : (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(p);
    try {
      vs2 = client.expandValueset(vs2, p2); // todo: second parameter
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
    return (ValueSet) VersionConvertorFactory_30_N.convertResource(vs2);
  }

  @Override
  public Parameters validateCS(Parameters pin) throws FHIRException {
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pin);
    p2 = operate(org.hl7.fhir.dstu3.model.CodeSystem.class, "validate-code", p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(p2);
  }

  @Override
  public Parameters validateVS(Parameters pin) throws FHIRException {
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pin);
    p2 = operate(org.hl7.fhir.dstu3.model.ValueSet.class, "validate-code", p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(p2);
  }

  @Override
  public Parameters cacheControl(CacheControlMode mode, Parameters body) throws FHIRException, IOException {
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(body == null ? new Parameters() : body);
    org.hl7.fhir.dstu3.model.Parameters r = client.operateSystem("cache-control", "mode=" + mode.toCode(), p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(r);
  }

  @Override
  public Parameters batchValidateCS(Parameters pin) throws FHIRException {
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pin);
    p2 = operate(org.hl7.fhir.dstu3.model.CodeSystem.class, "batch-validate-code", p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(p2);
  }

  @Override
  public Parameters batchValidateVS(Parameters pin) throws FHIRException {
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pin);
    p2 = operate(org.hl7.fhir.dstu3.model.ValueSet.class, "batch-validate-code", p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(p2);
  }

  @Override
  public ITerminologyClientN setTimeoutFactor(int i) {
    client.setTimeoutFactor(i);
    return this;
  }
  
  @Override
  public ToolingClientLogger getLogger() {
    return client.getLogger();
  }

  @Override
  public ITerminologyClientN setLogger(ToolingClientLogger txLog) {
    client.setLogger(txLog);
    return this;
  }

  @Override
  public ITerminologyClientN setFormat(ResourceFormat fmt) throws FHIRException {
    if (fmt == ResourceFormat.RESOURCE_XML) {
      this.client.setPreferredResourceFormat(org.hl7.fhir.dstu3.support.utils.client.ResourceFormat.RESOURCE_XML);
    } else {
      this.client.setPreferredResourceFormat(org.hl7.fhir.dstu3.support.utils.client.ResourceFormat.RESOURCE_JSON);
    }
    return this;
  }

  @Override
  public ITerminologyClientN setRequestIdProvider(ITerminologyRequestIdProvider provider) throws FHIRException {
    client.setRequestIdProvider(provider);
    return this;
  }

  @Override
  public CapabilityStatement getCapabilitiesStatementQuick() throws FHIRException {
    return (CapabilityStatement) VersionConvertorFactory_30_N.convertResource(client.getCapabilitiesStatementQuick());
  }

  @Override
  public CapabilityStatement getCapabilitiesStatement() throws FHIRException {
    try {
      return (CapabilityStatement) VersionConvertorFactory_30_N.convertResource(client.getCapabilitiesStatement());
    } catch (FHIRException e) {
      throw withStatus(e);
    }
  }

  @Override
  public Parameters lookupCode(Map<String, String> params) throws FHIRException {
    try {
      return (Parameters) VersionConvertorFactory_30_N.convertResource(client.lookupCode(params));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public Parameters lookupCode(Parameters params) throws FHIRException {
    try {
      return (Parameters) VersionConvertorFactory_30_N.convertResource(client.lookupCode((org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(params)));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public Bundle batch(Bundle batch) {
    try {
      return (Bundle) VersionConvertorFactory_30_N.convertResource(client.transaction((org.hl7.fhir.dstu3.model.Bundle) VersionConvertorFactory_30_N.convertResource(batch)));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public CanonicalResource read(String type, String id) {
    Class<Resource> t;
    try {
      t = (Class<Resource>) Class.forName("org.hl7.fhir.dstu3.model." + type);// todo: do we have to deal with any resource renaming? Use cases are limited...
    } catch (ClassNotFoundException e) {
      throw new FHIRException("Unable to fetch resources of type " + type + " in R2");
    }
    Resource r3;
    try {
      r3 = client.read(t, id);
    } catch (FHIRException e) {
      // what the server said is in the cause
      if (e.getCause() instanceof EFhirClientException) {
        throw callerError((EFhirClientException) e.getCause());
      }
      throw e;
    }
    if (r3 == null) {
      throw new FHIRException("Unable to fetch resource " + Utilities.pathURL(getAddress(), type, id));
    }
    org.hl7.fhir.model.core.Resource rN = VersionConvertorFactory_30_N.convertResource(r3);
    if (rN == null) {
      throw new FHIRException("Unable to convert resource " + Utilities.pathURL(getAddress(), type, id) + " to R5 (internal representation)");
    }
    if (!(rN instanceof CanonicalResource)) {
      throw new FHIRException("Unable to convert resource " + Utilities.pathURL(getAddress(), type, id) + " to R5 canonical resource (internal representation)");
    }
    return (CanonicalResource) rN;
  }

  @Override
  public Iterable<HTTPHeader> getClientHeaders() {
    return clientHeaders.headers();
  }

  @Override
  public ITerminologyClientN setClientHeaders(ClientHeaders clientHeaders) {
    // the client refuses if it is frozen, so ask it first
    this.client.setClientHeaders(clientHeaders == null ? null : clientHeaders.headers());
    this.clientHeaders = clientHeaders == null ? new ClientHeaders() : new ClientHeaders(clientHeaders.headers());
    this.client.setVersionInMimeTypes(true);
    return this;
  }

  @Override
  public ITerminologyClientN addClientHeader(HTTPHeader header) {
    ClientHeaders current = this.clientHeaders;
    ClientHeaders next = current == null ? new ClientHeaders() : new ClientHeaders(current.headers());
    next.addHeader(header);
    // the client refuses if it is frozen, so ask it first
    this.client.setClientHeaders(next.headers());
    this.clientHeaders = next;
    return this;
  }

  @Override
  public ITerminologyClientN setCacheId(String cacheId) {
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
  public ITerminologyClientN setUserAgent(String userAgent) {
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
  public ITerminologyClientN setAcceptLanguage(String lang) {
    client.setAcceptLanguage(lang);
    return this;
  }
  
  @Override
  public ITerminologyClientN setContentLanguage(String lang) {
    client.setContentLanguage(lang);
    return this;
  }
  
  @Override
  public int getUseCount() {
    return client.getUseCount();
  }

  @Override
  public Bundle search(String type, String criteria) {
    try {
      org.hl7.fhir.dstu3.model.Bundle result = client.search(type, criteria);
      return result == null ? null : (Bundle) VersionConvertorFactory_30_N.convertResource(result);
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  private <T extends Resource> org.hl7.fhir.dstu3.model.Parameters operate(Class<T> type, String name, org.hl7.fhir.dstu3.model.Parameters params) {
    try {
      return client.operateType(type, name, params);
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  /**
   * The error in the exception the callers know, whatever the server's version: they need the HTTP status (e.g. a 404 is
   * an unknown code) and what the server said (e.g. that it no longer has the client's cache, so the client starts a
   * new one)
   */
  private static org.hl7.fhir.services.client.EFhirClientException callerError(EFhirClientException e) {
    if (!e.getServerErrors().isEmpty()) {
      return new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), (OperationOutcome) VersionConvertorFactory_30_N.convertResource(e.getServerErrors().get(0)), e);
    } else {
      return new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
    }
  }

  /**
   * A failure to read what the server says about itself, with the HTTP status among its causes, in the exception the
   * caller knows (if there was a response), to tell a server that is unavailable from one that answered
   */
  private static FHIRException withStatus(FHIRException e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof EFhirClientException && ((EFhirClientException) t).getCode() > 0) {
        return new FHIRException(e.getMessage(), new org.hl7.fhir.services.client.EFhirClientException(((EFhirClientException) t).getCode(), e.getMessage(), e));
      }
    }
    return e;
  }

  @Override
  public Parameters subsumes(Parameters pin) throws FHIRException { 
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pin);
    p2 = operate(org.hl7.fhir.dstu3.model.CodeSystem.class, "subsumes", p2);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(p2);
  }

  public Parameters getValueSetRelationship(ValueSet vsThis, ValueSet vsOther) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("thisValueSet").setResource(vsThis);
    pIn.addParameter().setName("otherValueSet").setResource(vsOther);
    pIn.addParameter().setName("diagnostics").setValue(new BooleanType(true));
    org.hl7.fhir.dstu3.model.Parameters p2 = (org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(pIn);
    return (Parameters) VersionConvertorFactory_30_N.convertResource(client.operateType(org.hl7.fhir.dstu3.model.ValueSet.class, "compare", p2));
  }

  @Override
  public Parameters translate(Parameters params) throws FHIRException {
    try {
      return (Parameters) VersionConvertorFactory_30_N.convertResource(client.transform((org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(params)));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public Parameters doCompare(Parameters params) throws FHIRException {
    try {
      return (Parameters) VersionConvertorFactory_30_N.convertResource(client.doCompare((org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(params)));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public ConceptMap closure(Parameters params) throws FHIRException {
    try {
      return (ConceptMap) VersionConvertorFactory_30_N.convertResource(client.closure((org.hl7.fhir.dstu3.model.Parameters) VersionConvertorFactory_30_N.convertResource(params)));
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

  @Override
  public void setConversionLogger(ITerminologyConversionLogger logger) {
    // TODO Auto-generated method stub
    
  }

  @Override
  public OperationOutcome validateResource(org.hl7.fhir.model.core.Resource res) {
    try {
      Resource r2 = VersionConvertorFactory_30_N.convertResource(res);
      Resource p2 = client.validate(r2, null);
      return (OperationOutcome) VersionConvertorFactory_30_N.convertResource(p2);
    } catch (EFhirClientException e) {
      throw callerError(e);
    }
  }

}