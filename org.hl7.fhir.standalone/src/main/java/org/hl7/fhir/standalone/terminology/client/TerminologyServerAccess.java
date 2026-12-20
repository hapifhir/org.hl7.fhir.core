package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.utilities.ImplicitValueSets;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationOptions;

import java.util.*;

/**
 * The requests a worker context sends to terminology servers: one method per kind of request, which sends it on the
 * server it's given and turns the response into a result. A failure is thrown to the caller.
 *
 * The caller (BaseWorkerContext) decides whether to use a server, chooses it, combines the answer with what it found
 * locally, and writes the result to the local terminology cache. Everything that goes to a server through the worker
 * context goes through here, so that this is where the requests can be coordinated (see
 * claude/tx-coordination-design.md, 2.7).
 *
 * Holds no state of its own: what it uses of the worker context it reads through the host, each time.
 */
public class TerminologyServerAccess {

  /** What the server access reads from the worker context */
  public interface ITerminologyServerHost {
    ToolingClientLogger getTxLog();

    /** a line in the context's terminology log */
    void txLog(String msg);

    TerminologyClientManager getTerminologyClientManager();

    /** the code systems the context has been asked about (added to) */
    Set<String> getCodeSystemsUsed();

    String formatMessage(String theMessage, Object... theMessageArguments);

    Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, boolean hierarchical);

    void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs);

    void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems);

    ValidationResult processValidationResult(Parameters pOut, String vs, String server);

    Boolean processSubsumesResult(Parameters pOut, String server);

    Map<String, List<String>> processLookupProperties(Parameters pOut, Set<String> properties);
  }

  private final ITerminologyServerHost host;

  public TerminologyServerAccess(ITerminologyServerHost host) {
    this.host = host;
  }

  /** An include expanded on the server tc, as a value set of its own (BaseWorkerContext.expandVS(opCtxt, inc, ...)) */
  public ValueSetExpansionOutcome expandInclude(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, boolean hierarchical, int expandCodesLimit) {
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }
    // the parameters are built inside the request, so that if the server has lost its cache, they
    // are built again with everything in them (see TerminologyClientContext.send)
    ValueSet result = tc.send(again -> {
      Parameters p = host.constructParameters(opCtxt, tc, vs, hierarchical);
      p.addParameter("count", expandCodesLimit);
      p.addParameter("offset", 0);
      // dependent resources are still sent; the cache-id now travels as an HTTP header
      host.addDependentResources(opCtxt, tc, p, vs);
      return tc.getClient().expandValueset(vs, p);
    });
    ValueSetExpansionOutcome res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
    if (res != null && res.getValueset() != null) {
      res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
    }
    return res;
  }

  /** The value set the server tc knows by url expanded there (BaseWorkerContext.expandVS(options, url)) */
  public ValueSetExpansionOutcome expandByUrl(TerminologyClientContext tc, String url, Parameters p) {
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }

    ValueSet result = tc.send(again -> tc.getClient().expandValueset(null, p));
    if (result != null) {
      if (!result.hasUrl()) {
        result.setUrl(url);
      }
      if (!result.hasUrl()) {
        throw new Error(host.formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET_2));
      }
    }
    ValueSetExpansionOutcome res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
    if (res != null && res.getValueset() != null) {
      res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
    }
    return res;
  }

  /** The value set expanded on the server tc (BaseWorkerContext.expandOnServer) */
  public ValueSetExpansionOutcome expand(TerminologyClientContext tc, ValueSet vs, Parameters p) {
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }

    // what the dependent resources add to p is taken off again if the server has lost its cache,
    // and added again with everything in it (see TerminologyClientContext.send)
    final Parameters fp = p;
    final ValueSet fvs = vs;
    List<ParametersParameterComponent> given = new ArrayList<>(fp.getParameterList());
    ValueSet result = tc.send(again -> {
      if (again) {
        fp.getParameterList().clear();
        fp.getParameterList().addAll(given);
      }
      if (ImplicitValueSets.isSentByUrl(fvs)) {
        // the server knows this value set by its url (#2784)
        fp.setParameter("url", new UriType(fvs.getUrl()));
        return tc.getClient().expandValueset(null, fp);
      }
      host.addDependentResources(null, tc, fp, fvs);
      if (tc.isValueSetCached(fvs)) {
        // the server's cache has it from an earlier request (an $expand or a $validate-code sent
        // it), so it goes by its url: a big value set sent again with every expansion is an upload
        // the server doesn't need, and one it may refuse (FHIRsmith: cacheResendMaxConcepts)
        fp.setParameter("url", new UriType(fvs.getUrl()));
        if (fvs.hasVersion()) {
          fp.setParameter("valueSetVersion", new StringType(fvs.getVersion()));
        }
        return tc.getClient().expandValueset(null, fp);
      }
      ValueSet expanded = tc.getClient().expandValueset(fvs, fp);
      // the server keeps the value set an operation names in the cache, as well as the tx-resources
      tc.valueSetCached(fvs);
      return expanded;
    });
    if (result != null) {
      if (!result.hasUrl()) {
        result.setUrl(vs.getUrl());
      }
      if (!result.hasUrl()) {
        throw new Error(host.formatMessage(I18nConstants.NO_URL_IN_EXPAND_VALUE_SET_2));
      }
    }
    return new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
  }

  /**
   * With a value set, the batch goes to ValueSet/$batch-validate-code (with the value set's url at the top
   * level). Without one, each code is validated against its own code system, so the batch goes to
   * CodeSystem/$batch-validate-code - just as the single code path uses CodeSystem/$validate-code when
   * there is no value set. A ValueSet batch with no url is not a valid request, and servers reject it.
   */
  public Parameters validateBatch(TerminologyClientContext tc, Parameters batch, Set<String> systems, int size, boolean againstCodeSystems) {
    host.txLog("$batch validate for " + size + " codes on systems " + systems.toString());
    if (host.getTerminologyClientManager() == null) {
      throw new FHIRException(host.formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
    }
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId();
    }
    Parameters resp = tc.send(again -> againstCodeSystems ? tc.getClient().batchValidateCS(batch) : tc.getClient().batchValidateVS(batch));
    if (resp == null) {
      throw new FHIRException(host.formatMessage(I18nConstants.TX_SERVER_NO_BATCH_RESPONSE));
    }
    int count = resp.getParameters("validation").size();
    if (count != size) {
      throw new FHIRException(host.formatMessage(I18nConstants.TX_SERVER_BATCH_RESPONSE_SIZE, tc.getAddress(), count, size));
    }
    return resp;
  }

  /** $validate-code on the server tc (BaseWorkerContext.validateOnServer2) */
  public ValidationResult validate(TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems) throws FHIRException {

    if (vs != null) {
      for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        host.getCodeSystemsUsed().add(inc.getSystem());
      }
      for (ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
        host.getCodeSystemsUsed().add(inc.getSystem());
      }
    }

    if (tc == null) {
      throw new FHIRException(host.formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
    }
    ToolingClientLogger txLog = host.getTxLog();
    // what the validation parameters add to pin - the value set and its dependent resources, or
    // references to them when the server has them cached - is taken off again if the server has lost
    // its cache, and added again with everything in it (see TerminologyClientContext.send)
    List<ParametersParameterComponent> given = new ArrayList<>(pin.getParameterList());
    Parameters pOut = tc.send(again -> {
      if (again) {
        pin.getParameterList().clear();
        pin.getParameterList().addAll(given);
      }
      host.addServerValidationParameters(null, tc, vs, pin, options, systems);
      if (txLog != null) {
        txLog.clearLastId();
      }
      return vs == null ? tc.getClient().validateCS(pin) : tc.getClient().validateVS(pin);
    });
    return host.processValidationResult(pOut, vs == null ? null : vs.getUrl(), tc.getClient().getAddress());
  }

  /** $subsumes on the server tc: true if parent subsumes child, false if not, null if the answer doesn't say */
  public Boolean subsumes(TerminologyClientContext tc, Coding parent, Coding child) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("codingA").setValue(parent);
    pIn.addParameter().setName("codingB").setValue(child);
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId();
    }
    Parameters pOut = tc.send(again -> tc.getClient().subsumes(pIn));
    return host.processSubsumesResult(pOut, tc.getClient().getAddress());
  }

  /** $lookup on the server tc for the properties of a code (see BaseWorkerContext.lookupProperties) */
  public Map<String, List<String>> lookup(TerminologyClientContext tc, String system, String version, String code, Set<String> properties) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("system").setValue(new UriType(system));
    if (version != null) {
      pIn.addParameter().setName("version").setValue(new StringType(version));
    }
    pIn.addParameter().setName("code").setValue(new CodeType(code));
    for (String p : new TreeSet<>(properties)) {
      pIn.addParameter().setName("property").setValue(new CodeType(p));
    }
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId();
    }
    return host.processLookupProperties(tc.send(again -> tc.getClient().lookupCode(pIn)), properties);
  }

  /** The value set checked by the server tc ($validate on the resource) */
  public OperationOutcome validateTxResource(TerminologyClientContext tc, ValueSet vs) {
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId();
    }
    return tc.send(again -> tc.getClient().validateResource(vs));
  }
}
