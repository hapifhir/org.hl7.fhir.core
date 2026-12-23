package org.hl7.fhir.convertors.txClient;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.r5.formats.IParser;
import org.hl7.fhir.r5.utils.client.EFhirClientException;
import org.hl7.fhir.r5.utils.client.FHIRToolingClient;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.ResourceFormat;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.ITerminologyRequestIdProvider;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.http.HTTPHeader;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * A client for an R5 terminology server, for the R6 worker context.
 * <p>
 * Set it up, then share it: once it is frozen (freeze(), which a terminology client manager does to every client
 * it owns) its client headers, format, languages and request id provider can't be changed - the setters throw an
 * IllegalStateException. The cache id, user agent, logger and timeout factor still can.
 * See ITerminologyClientN
 */
public class TerminologyClientNR5 implements ITerminologyClientN {

  public static class TerminologyClientNR5Factory implements ITerminologyClientFactoryN {

    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) throws URISyntaxException {
      return new TerminologyClientNR5(id, checkEndsWith("/r4", url), userAgent, context);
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
      return "4.0.1";
    }
  }

  private final FHIRToolingClient client;
  // replaced, never changed: see addClientHeader
  private volatile org.hl7.fhir.services.client.ClientHeaders clientHeaders;
  private String id;
  private ITerminologyConversionLogger logger;
  private IModelContext context;

  public TerminologyClientNR5(String id, String address, String userAgent, IModelContext context) throws URISyntaxException {
    this.client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(new org.hl7.fhir.services.client.ClientHeaders());
    this.id = id;
    this.context = context;
  }

  public TerminologyClientNR5(String id, String address, String userAgent, org.hl7.fhir.services.client.ClientHeaders clientHeaders, IModelContext context) throws URISyntaxException {
    this.client = new FHIRToolingClient(address, userAgent);
    setClientHeaders(clientHeaders);
    this.id = id;
    this.context = context;
  }

  @Override
  public String getId() {
    return id;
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
  public TerminologyCapabilities getTerminologyCapabilities() throws FHIRException {
    try {
      return (TerminologyCapabilities) convertResource("getTerminologyCapabilities", "response", client.getTerminologyCapabilities());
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
    org.hl7.fhir.r5.model.ValueSet vs2 = vs == null ? null : (org.hl7.fhir.r5.model.ValueSet) convertResource("expandValueset", "request-params", vs);
    org.hl7.fhir.r5.model.Parameters p2 = p == null ? null :  (org.hl7.fhir.r5.model.Parameters) convertResource("expandValueset", "request-body", p);
    try {
      vs2 = client.expandValueset(vs2, p2); // todo: second parameter
      return (ValueSet) convertResource("expandValueset", "response", vs2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() > 0) {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), (OperationOutcome) convertResource("expandValueset", "error", e.getServerErrors().get(0)));
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e); // the cause tells a timeout or network error
      }
    }
  }


  @Override
  public Parameters validateCS(Parameters pin) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("validateCS", "request", pin);
      p2 = client.operateType(org.hl7.fhir.r5.model.CodeSystem.class, "validate-code", p2);
      return (Parameters) convertResource("validateCS", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateCS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }

  @Override
  public Parameters batchValidateCS(Parameters pin) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("validateCS", "request", pin);
      p2 = client.operateType(org.hl7.fhir.r5.model.CodeSystem.class, "batch-validate-code", p2);
      return (Parameters) convertResource("validateCS", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateCS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }



  @Override
  public Parameters subsumes(Parameters pin) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("subsumes", "request", pin);
      p2 = client.operateType(org.hl7.fhir.r5.model.CodeSystem.class, "subsumes", p2);
      return (Parameters) convertResource("subsumes", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("subsumes", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }

  public Parameters getValueSetRelationship(ValueSet vsThis, ValueSet vsOther) throws IOException {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("thisValueSet").setResource(vsThis);
    pIn.addParameter().setName("otherValueSet").setResource(vsOther);
    pIn.addParameter().setName("diagnostics").setValue(new BooleanType(true));
    org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) VersionConvertorFactory_50_N.convertResource(pIn);
    return (Parameters) VersionConvertorFactory_50_N.convertResource(client.operateType(org.hl7.fhir.r5.model.ValueSet.class, "compare", p2));
  }

  @Override
  public Parameters validateVS(Parameters pin) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("validateVS", "request", pin);
      p2 = client.operateType(org.hl7.fhir.r5.model.ValueSet.class, "validate-code", p2);
      return (Parameters) convertResource("validateVS", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateVS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }

  @Override
  public Parameters cacheControl(CacheControlMode mode, Parameters body) throws FHIRException, IOException {
    org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("cacheControl", "request", body == null ? new Parameters() : body);
    org.hl7.fhir.r5.model.Parameters r = client.operateSystem("cache-control", "mode=" + mode.toCode(), p2);
    return (Parameters) convertResource("cacheControl", "response", r);
  }

  @Override
  public Parameters batchValidateVS(Parameters pin) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p2 = (org.hl7.fhir.r5.model.Parameters) convertResource("validateVS", "request", pin);
      p2 = client.operateType(org.hl7.fhir.r5.model.ValueSet.class, "batch-validate-code", p2);
      return (Parameters) convertResource("validateVS", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateVS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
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
      this.client.setPreferredResourceFormat(org.hl7.fhir.r5.utils.client.ResourceFormat.RESOURCE_XML);
    } else {
      this.client.setPreferredResourceFormat(org.hl7.fhir.r5.utils.client.ResourceFormat.RESOURCE_JSON);
    }
    return this;
  }

  @Override
  public ITerminologyClientN setRequestIdProvider(ITerminologyRequestIdProvider provider) throws FHIRException {
    this.client.setRequestIdProvider(provider);
    return this;
  }

  @Override
  public CapabilityStatement getCapabilitiesStatementQuick() throws FHIRException {
    return (CapabilityStatement) convertResource("getCapabilitiesStatementQuick", "response", client.getCapabilitiesStatementQuick());
  }

  @Override
  public CapabilityStatement getCapabilitiesStatement() throws FHIRException {
    try {
      return (CapabilityStatement) convertResource("getCapabilitiesStatement", "response", client.getCapabilitiesStatement());
    } catch (FHIRException e) {
      throw withStatus(e);
    }
  }

  @Override
  public Parameters lookupCode(Map<String, String> params) throws FHIRException {
    return (Parameters) convertResource("lookupCode", "response", client.lookupCode(params));
  }

  @Override
  public Parameters lookupCode(Parameters params) throws FHIRException {
    try {
      return (Parameters) convertResource("lookupCode", "response", client.lookupCode((org.hl7.fhir.r5.model.Parameters) convertResource("lookupCode", "request", params)));
    } catch (org.hl7.fhir.r5.utils.client.EFhirClientException e) {
      List<org.hl7.fhir.r5.model.OperationOutcome> r5 = e.getServerErrors();
      List<OperationOutcome> rN = new ArrayList<OperationOutcome>();
      for (org.hl7.fhir.r5.model.OperationOutcome op : r5) {
        rN.add((OperationOutcome) convertResource("lookupCode", "error", op));
      }
      throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), rN);
    }
  }

  @Override
  public Bundle batch(Bundle batch) {
    org.hl7.fhir.r5.model.Bundle result = client.transaction((org.hl7.fhir.r5.model.Bundle) convertResource("validateBatch", "request", batch));
    return result == null ? null : (Bundle) convertResource("validateBatch", "response", result);
  }

  @Override
  public CanonicalResource read(String type, String id) {
    Class<org.hl7.fhir.r5.model.Resource> t;
    try {
      t = (Class<org.hl7.fhir.r5.model.Resource>) Class.forName("org.hl7.fhir.r5.model." + type);// todo: do we have to deal with any resource renaming? Use cases are limited...
    } catch (ClassNotFoundException e) {
      throw new FHIRException("Unable to fetch resources of type " + type + " in R2");
    }
    org.hl7.fhir.r5.model.Resource r5;
    try {
      r5 = client.read(t, id);
    } catch (FHIRException e) {
      // what the server said is in the cause
      if (e.getCause() instanceof EFhirClientException) {
        EFhirClientException ce = (EFhirClientException) e.getCause();
        if (ce.getServerErrors().size() == 1) {
          throw new org.hl7.fhir.services.client.EFhirClientException(ce.getCode(), ce.getMessage(), (OperationOutcome) convertResource("read", "error", ce.getServerErrors().get(0)), ce);
        }
        throw new org.hl7.fhir.services.client.EFhirClientException(ce.getCode(), ce.getMessage(), ce);
      }
      throw e;
    }
    if (r5 == null) {
      throw new FHIRException("Unable to fetch resource " + Utilities.pathURL(getAddress(), type, id));
    }
    org.hl7.fhir.model.core.Resource rN = convertResource("read", "response", r5);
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
  public ITerminologyClientN setClientHeaders(org.hl7.fhir.services.client.ClientHeaders clientHeaders) {
    // the client refuses if it is frozen, so ask it first
    this.client.setClientHeaders(clientHeaders == null ? null : clientHeaders.headers());
    this.clientHeaders = clientHeaders == null ? new org.hl7.fhir.services.client.ClientHeaders() : new org.hl7.fhir.services.client.ClientHeaders(clientHeaders.headers());
    this.client.setVersionInMimeTypes(true);
    return this;
  }

  @Override
  public ITerminologyClientN addClientHeader(HTTPHeader header) {
    org.hl7.fhir.services.client.ClientHeaders current = this.clientHeaders;
    org.hl7.fhir.services.client.ClientHeaders next = current == null ? new org.hl7.fhir.services.client.ClientHeaders() : new org.hl7.fhir.services.client.ClientHeaders(current.headers());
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
      org.hl7.fhir.r5.model.Bundle result = client.search(type, criteria);
      return result == null ? null : (Bundle) convertResource("search", "response",  result);
    } catch (EFhirClientException e) {
      // as for the other operations: callers see the status code and the server's error, whatever the version
      if (e.getServerErrors().size() == 1) {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), (OperationOutcome) convertResource("search", "error", e.getServerErrors().get(0)), e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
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
  public Parameters translate(Parameters params) throws FHIRException {
    try {
      org.hl7.fhir.r5.model.Parameters p4 = (org.hl7.fhir.r5.model.Parameters) convertResource("translate", "request", params);
      return (Parameters) convertResource("translate", "response", client.translate(p4));
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateVS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }

  @Override
  public Parameters doCompare(Parameters params) throws FHIRException {
    return (Parameters) convertResource("compare", "response", client.doCompare((org.hl7.fhir.r5.model.Parameters) convertResource("compare", "request", params)));
  }

  @Override
  public ConceptMap closure(Parameters params) throws FHIRException {
    return (ConceptMap) convertResource("closure", "response", client.closure((org.hl7.fhir.r5.model.Parameters) convertResource("closure", "request", params)));
  }

  private Resource convertResource(String name, String mode, org.hl7.fhir.r5.model.Resource resource) {
    if (logger != null) {
      try {
        logger.log(name, mode, resource.fhirType(), "r5", new org.hl7.fhir.r5.formats.JsonParser().setOutputStyle(IParser.OutputStyle.PRETTY).composeBytes(resource));
      } catch (IOException e) {
        throw new FHIRException(e);
      }
    }
    Resource res = VersionConvertorFactory_50_N.convertResource(resource);
    if (logger != null) {
      try {
        logger.log(name, mode, resource.fhirType(), "r4", new org.hl7.fhir.model.core.formats.JsonParser(context).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).composeBytes(res));
      } catch (IOException e) {
        throw new FHIRException(e);
      }
    }
    return res;
  }

  private org.hl7.fhir.r5.model.Resource convertResource(String name, String mode, Resource resource) {
    if (logger != null && name != null) {
      try {
        logger.log(name, mode, resource.fhirType(), "r4", new org.hl7.fhir.model.core.formats.JsonParser(context).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).composeBytes(resource));
      } catch (IOException e) {
        throw new FHIRException(e);
      }
    }
    org.hl7.fhir.r5.model.Resource res = VersionConvertorFactory_50_N.convertResource(resource);
    if (logger != null && name != null) {
      try {
        logger.log(name, mode, resource.fhirType(), "r5", new org.hl7.fhir.r5.formats.JsonParser().setOutputStyle(org.hl7.fhir.r5.formats.IParser.OutputStyle.PRETTY).composeBytes(res));
      } catch (IOException e) {
        throw new FHIRException(e);
      }
    }
    return res;
  }

  @Override
  public void setConversionLogger(ITerminologyConversionLogger logger) {
    this.logger = logger;    
  }

  @Override
  public OperationOutcome validateResource(org.hl7.fhir.model.core.Resource res) {
    try {
      org.hl7.fhir.r5.model.Resource r2 = convertResource("validate", "request", res);
      org.hl7.fhir.r5.model.Resource p2 = client.validate(r2, null);
      return (OperationOutcome) convertResource("validateVS", "response", p2);
    } catch (EFhirClientException e) {
      if (e.getServerErrors().size() == 1) {
        OperationOutcome op =  (OperationOutcome) convertResource("validateVS", "error", e.getServerErrors().get(0));
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), op, e);
      } else {
        throw new org.hl7.fhir.services.client.EFhirClientException(e.getCode(), e.getMessage(), e);
      }
    }
  }
  
}