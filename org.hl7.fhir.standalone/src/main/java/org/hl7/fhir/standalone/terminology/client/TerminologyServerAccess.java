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

import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.*;

/**
 * The requests a worker context sends to terminology servers: one method per kind of request, which sends it on the
 * server it's given and turns the response into a result. A failure is thrown to the caller.
 *
 * The caller (BaseWorkerContext) decides whether to use a server, chooses it, combines the answer with what it found
 * locally, and writes the result to the local terminology cache. Everything that goes to a server through the worker
 * context goes through here.
 * <p>
 * Every request goes through the server's {@link ServerCacheCoordinator} (by way of TerminologyClientContext.send).
 * Three kinds can refer to resources the server holds instead of sending them: the expansion of a value set, of an
 * include, and $validate-code. Those are planned requests ({@link #planned}): built from scratch with everything in
 * full for each attempt, the coordinator decides what the server holds, and the parameters are resolved against that
 * just before they are sent. The rest refer to nothing the server holds, and are sent as they are. Either way, what
 * comes back from here is an answer the coordinator accepted, so the caller may store it: a discarded or retried
 * answer never gets that far.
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

    /** see TxRequestBuilder.constructBatchParameters */
    Parameters constructBatchParameters(TerminologyClientContext tc, ValueSet vs, Parameters validations, ValidationOptions options, Set<String> systems);

    Parameters constructParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, boolean hierarchical);

    void addDependentResources(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, Parameters pin, ValueSet vs);

    void addServerValidationParameters(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, Parameters pin, ValidationOptions options, Set<String> systems);

    ValidationResult processValidationResult(Parameters pOut, String vs, String server);

    Boolean processSubsumesResult(Parameters pOut, String server);

    Map<String, List<String>> processLookupProperties(Parameters pOut, Set<String> properties);
  }

  private final ITerminologyServerHost host;

  /**
   * A request whose parameters may name resources the server holds, made through the coordinator: for each attempt,
   * build makes the parameters from scratch (everything in full, the resources the server might hold marked:
   * TxRequestBuilder.mayBeHeld), the coordinator decides which of those the server holds, and call sends the
   * parameters once those are taken out (TxRequestBuilder.resolveHeld). The tx log's last id is cleared just before
   * the send, so that its link is to this request.
   *
   * @param build given the attempt (0 the first time), the request's parameters
   * @param call  sends them
   */
  private <T> T planned(TerminologyClientContext tc, IntFunction<Parameters> build, Function<Parameters, T> call) {
    return planned(tc, build, TxRequestBuilder::resolveHeld, call);
  }

  /** @param resolve takes out of the parameters the resources that go by reference */
  private <T> T planned(TerminologyClientContext tc, IntFunction<Parameters> build, BiConsumer<Parameters, Set<String>> resolve, Function<Parameters, T> call) {
    return tc.send(new ServerCacheCoordinator.Request<T>() {
      private Parameters p;

      @Override
      public Collection<String> prepare(int attempt) {
        p = build.apply(attempt);
        return TxRequestBuilder.heldCandidates(p);
      }

      @Override
      public T send(Set<String> byReference) {
        resolve.accept(p, byReference);
        clearLastId();
        return call.apply(p);
      }
    });
  }

  private void clearLastId() {
    ToolingClientLogger txLog = host.getTxLog();
    if (txLog != null) {
      txLog.clearLastId(); // so that the link is to this request, not to an earlier one if this fails before it's sent
    }
  }

  public TerminologyServerAccess(ITerminologyServerHost host) {
    this.host = host;
  }

  /** An include expanded on the server tc, as a value set of its own (BaseWorkerContext.expandVS(opCtxt, inc, ...)) */
  public ValueSetExpansionOutcome expandInclude(ValueSetProcessBase.TerminologyOperationDetails opCtxt, TerminologyClientContext tc, ValueSet vs, boolean hierarchical, int expandCodesLimit) {
    ToolingClientLogger txLog = host.getTxLog();
    // the include's value set is made for this request, so it is always sent; what it depends on may be held
    ValueSet result = planned(tc, attempt -> {
      Parameters p = host.constructParameters(opCtxt, tc, vs, hierarchical);
      p.addParameter("count", expandCodesLimit);
      p.addParameter("offset", 0);
      host.addDependentResources(opCtxt, tc, p, vs);
      return p;
    }, p -> tc.getClient().expandValueset(vs, p));
    ValueSetExpansionOutcome res = new ValueSetExpansionOutcome(result).setTxLink(txLog == null ? null : txLog.getLastId());
    if (res != null && res.getValueset() != null) {
      res.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, tc.getHost());
    }
    return res;
  }

  /** The value set the server tc knows by url expanded there (BaseWorkerContext.expandVS(options, url)) */
  public ValueSetExpansionOutcome expandByUrl(TerminologyClientContext tc, String url, Parameters p) {
    ToolingClientLogger txLog = host.getTxLog();
    // by url: nothing in it the server might hold
    ValueSet result = tc.send(again -> {
      clearLastId();
      return tc.getClient().expandValueset(null, p);
    });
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
    ValueSet result;
    if (ImplicitValueSets.isSentByUrl(vs)) {
      // the server knows this value set by its url (#2784)
      p.setParameter("url", new UriType(vs.getUrl()));
      result = tc.send(again -> {
        clearLastId();
        return tc.getClient().expandValueset(null, p);
      });
    } else {
      result = tc.send(new ExpandRequest(tc, vs, p));
    }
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
   * $expand of a value set that goes in the request's body (expandValueset(vs, p)), with its tx-resources in p. The
   * value set itself is one the server may hold too: its cache keeps the value set an operation is given as well as the
   * tx-resources. If it does, the value set is named by url (and valueSetVersion) instead: a big value set sent with
   * every expansion is an upload the server doesn't need, and one it may refuse (FHIRsmith: cacheResendMaxConcepts).
   * Each attempt starts again from the parameters the caller gave.
   */
  private class ExpandRequest implements ServerCacheCoordinator.Request<ValueSet> {
    private final TerminologyClientContext tc;
    private final ValueSet vs;
    private final Parameters p;
    private final List<ParametersParameterComponent> given;
    private final String key;

    private ExpandRequest(TerminologyClientContext tc, ValueSet vs, Parameters p) {
      this.tc = tc;
      this.vs = vs;
      this.p = p;
      this.given = new ArrayList<>(p.getParameterList());
      this.key = vs.hasUrl() ? TerminologyClientContext.cacheKey(vs) : null;
    }

    @Override
    public Collection<String> prepare(int attempt) {
      p.getParameterList().clear();
      p.getParameterList().addAll(given);
      host.addDependentResources(null, tc, p, vs);
      Set<String> candidates = TxRequestBuilder.heldCandidates(p);
      if (key != null && tc.mayUseCache()) {
        candidates.add(key);
      }
      return candidates;
    }

    @Override
    public ValueSet send(Set<String> byReference) {
      TxRequestBuilder.resolveHeld(p, byReference);
      clearLastId();
      if (key != null && byReference.contains(key)) {
        p.setParameter("url", new UriType(vs.getUrl()));
        if (vs.hasVersion()) {
          p.setParameter("valueSetVersion", new StringType(vs.getVersion()));
        }
        return tc.getClient().expandValueset(null, p);
      }
      return tc.getClient().expandValueset(vs, p);
    }
  }

  /**
   * With a value set, the batch goes to ValueSet/$batch-validate-code, with the value set and what it depends on at
   * the top level, in full or by reference as the coordinator decides - as for one code (see validate). Without
   * one, each code is validated against its own code system, so the batch goes to CodeSystem/$batch-validate-code -
   * just as the single code path uses CodeSystem/$validate-code when there is no value set. A ValueSet
   * batch with no value set is not a valid request, and servers reject it.
   *
   * @param batch the validations, one for each code: only those. The value set is added here
   * @param vs    the value set to validate against, or null
   * @param size  how many validations there are
   */
  public Parameters validateBatch(TerminologyClientContext tc, Parameters batch, ValueSet vs, ValidationOptions options, Set<String> systems, int size) {
    host.txLog("$batch validate for " + size + " codes on systems " + systems.toString());
    if (host.getTerminologyClientManager() == null) {
      throw new FHIRException(host.formatMessage(I18nConstants.ATTEMPT_TO_USE_TERMINOLOGY_SERVER_WHEN_NO_TERMINOLOGY_SERVER_IS_AVAILABLE));
    }
    Parameters resp;
    if (vs == null) {
      // no tx-resources: nothing the server might hold is decided on
      resp = tc.send(again -> {
        clearLastId();
        return tc.getClient().batchValidateCS(batch);
      });
    } else {
      resp = planned(tc, attempt -> host.constructBatchParameters(tc, vs, batch, options, systems),
        TxRequestBuilder::resolveHeldInBatch, p -> tc.getClient().batchValidateVS(p));
    }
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
    // each attempt starts from the parameters the caller gave, and adds the value set and what it depends on, in full
    // (see planned)
    List<ParametersParameterComponent> given = new ArrayList<>(pin.getParameterList());
    Parameters pOut = planned(tc, attempt -> {
      pin.getParameterList().clear();
      pin.getParameterList().addAll(given);
      host.addServerValidationParameters(null, tc, vs, pin, options, systems);
      return pin;
    }, p -> vs == null ? tc.getClient().validateCS(p) : tc.getClient().validateVS(p));
    return host.processValidationResult(pOut, vs == null ? null : vs.getUrl(), tc.getClient().getAddress());
  }

  /** $subsumes on the server tc: true if parent subsumes child, false if not, null if the answer doesn't say */
  public Boolean subsumes(TerminologyClientContext tc, Coding parent, Coding child) {
    Parameters pIn = new Parameters();
    pIn.addParameter().setName("codingA").setValue(parent);
    pIn.addParameter().setName("codingB").setValue(child);
    Parameters pOut = tc.send(again -> {
      clearLastId();
      return tc.getClient().subsumes(pIn);
    });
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
    return host.processLookupProperties(tc.send(again -> {
      clearLastId();
      return tc.getClient().lookupCode(pIn);
    }), properties);
  }

  /** The value set checked by the server tc ($validate on the resource) */
  public OperationOutcome validateTxResource(TerminologyClientContext tc, ValueSet vs) {
    return tc.send(again -> {
      clearLastId();
      return tc.getClient().validateResource(vs);
    });
  }
}
