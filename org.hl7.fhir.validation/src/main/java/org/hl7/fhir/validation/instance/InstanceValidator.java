package org.hl7.fhir.validation.instance;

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


import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.NotImplementedException;
import org.apache.commons.lang3.StringUtils;
import org.fhir.ucum.Decimal;
import org.hl7.fhir.exceptions.*;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.model.ValidationInformation;
import org.hl7.fhir.model.ValidationInformation.ValidationMode;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.Enumeration;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.ElementDefinition.*;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.StructureDefinition.*;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.ResourceUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.FormatUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.context.IOIDServices;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Element.SpecialElement;
import org.hl7.fhir.services.elementmodel.FragmentIndex.FragmentMatch;
import org.hl7.fhir.services.elementmodel.FragmentIndex.FragmentMatchKind;
import org.hl7.fhir.services.elementmodel.ParserBase.ValidationPolicy;
import org.hl7.fhir.services.elementmodel.*;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.TypedElementDefinition;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.sql.Validator;
import org.hl7.fhir.services.sql.Validator.TrueFalseOrUnknown;
import org.hl7.fhir.services.terminology.SystemSupportInformation;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.services.validation.*;
import org.hl7.fhir.services.validation.constants.*;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManager.XVerExtensionStatus;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.HL7WorkGroups.HL7WorkGroup;
import org.hl7.fhir.utilities.Utilities.DecimalStatus;
import org.hl7.fhir.utilities.VersionUtilities.VersionURLInfo;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.fhirpath.FHIRPathDates;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResultException;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.IDigitalSignatureServices;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.ValidationFrame.ContentReferenceValidation;
import org.hl7.fhir.validation.ValidationFrame.XhtmlValidationOutcome;
import org.hl7.fhir.validation.ai.CodeAndTextValidationRequest;
import org.hl7.fhir.validation.ai.CodeAndTextValidationResult;
import org.hl7.fhir.validation.ai.CodeAndTextValidator;
import org.hl7.fhir.validation.instance.type.StructureMapValidator.VariableDefn;
import org.hl7.fhir.validation.instance.type.StructureMapValidator.VariableSet;
import org.hl7.fhir.validation.instance.type.*;
import org.hl7.fhir.validation.instance.utils.*;
import org.hl7.fhir.validation.service.model.HtmlInMarkdownCheck;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.hl7.fhir.validation.service.utils.QuestionnaireMode;
import org.hl7.fhir.validation.*;
import org.slf4j.Logger;
import org.w3c.dom.Document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.*;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;


/**
 * Thinking of using this in a java program? Don't!
 * You should use one of the wrappers instead. Either in HAPI, or use ValidationEngine
 *
 * Note that there are portions of this code that are thread safe, or bear the appearance of it,
 * but the validator is very far indeed from being thread safe at this time.
 *
 * @author Grahame Grieve
 */
@Slf4j
public class InstanceValidator extends BaseValidator  implements IResourceValidator {

  public static final String NON_WHITESPACE_REGEX = "\\S+";

  // the validator's own fixed expressions, compiled once: String.matches compiles the expression on every call,
  // and these are checked for every primitive of their type
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "simple character class, safe")
  private static final Pattern NON_WHITESPACE = Pattern.compile(NON_WHITESPACE_REGEX);
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "anchored, non-overlapping alternation; FHIR dateTime format, safe")
  private static final Pattern DATETIME_FORMAT = Pattern.compile("([0-9]([0-9]([0-9][1-9]|[1-9]0)|[1-9]00)|[1-9]000)(-(0[1-9]|1[0-2])(-(0[1-9]|[1-2][0-9]|3[0-1])(T([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]+)?(Z|(\\+|-)((0[0-9]|1[0-3]):[0-5][0-9]|14:00))?)?)?)?");
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "fixed-width, non-overlapping; FHIR time format, safe")
  private static final Pattern TIME_FORMAT = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]+)?");
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "anchored, non-overlapping alternation; FHIR date format, safe")
  private static final Pattern DATE_FORMAT = Pattern.compile("([0-9]([0-9]([0-9][1-9]|[1-9]0)|[1-9]00)|[1-9]000)(-(0[1-9]|1[0-2])(-(0[1-9]|[1-2][0-9]|3[0-1]))?)?");
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "anchored, non-overlapping alternation; FHIR instant format, safe")
  private static final Pattern INSTANT_FORMAT = Pattern.compile("-?[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[1-2][0-9]|3[0-1])T([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]+)?(Z|(\\+|-)((0[0-9]|1[0-3]):[0-5][0-9]|14:00))");
  private final TranslationValidator translationValidator;

  public enum MatchetypeStatus {
    Disallowed, Allowed, Required
  }

  public enum BindingContext {
    BASE, MAXVS, ADDITIONAL
  }

  private static final boolean STACK_TRACE = false;
  private static final boolean SAVE_INTERMEDIARIES = false; // set this to true to get the intermediary formats while we are waiting for a UI around this (ValidationFrame frame, SHC/SHL)
  
  private static final HashSet<String> NO_TX_SYSTEM_EXEMPT = new HashSet<>(Arrays.asList("http://loinc.org", "http://unitsofmeasure.org", "http://hl7.org/fhir/sid/icd-9-cm", "http://snomed.info/sct", "http://www.nlm.nih.gov/research/umls/rxnorm"));
  private static final HashSet<String> NO_HTTPS_LIST = new HashSet<>(Arrays.asList("https://loinc.org", "https://unitsofmeasure.org", "https://snomed.info/sct", "https://www.nlm.nih.gov/research/umls/rxnorm"));
  private static final HashSet<String> EXTENSION_CONTEXT_LIST = new HashSet<>(Arrays.asList("ElementDefinition.example.value", "ElementDefinition.pattern", "ElementDefinition.fixed"));      
  private static final HashSet<String> ID_EXEMPT_LIST = new HashSet<>(Arrays.asList("id", "base64Binary", "markdown"));
  private static final HashSet<String> RESOURCE_X_POINTS = new HashSet<>(Arrays.asList("Bundle.entry.resource", "Bundle.entry.response.outcome", "DomainResource.contained", "Parameters.parameter.resource", "Parameters.parameter.part.resource"));
  
  /**
   * The validator's host services. The engine calls the versions of the evaluation callbacks that take the frame, and
   * they pass it on to the application's host services, so that an evaluation they make adds to the same trace log.
   * The versions without a frame are only for callers outside the engine: they use a frame with the engine's settings
   */
  private class ValidatorHostServices implements IHostApplicationServices {

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      return resolveConstant(engine, appContext, new FHIRPathEvaluationFrame(engine.getSettings()), name, mode);
    }

    @Override
    public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      ValidationContext c = (ValidationContext) appContext;
      if (mode == FHIRPathConstantEvaluationMode.EXPLICIT && "profile".equals(name)) {
        List<Base> b = new ArrayList<>();
        if (c.getProfile() != null) {
          b.add(c.getProfile());
        }
        return b;
      }
      if (externalHostServices != null)
        return externalHostServices.resolveConstant(engine, c.getAppContext(), frame, name, mode);
      else
        return new ArrayList<Base>();
    }

    @Override
    public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
      if (appContext instanceof VariableSet) {
        VariableSet vars = (VariableSet) appContext;
        VariableDefn v = vars.getVariable(name);
        if (v != null && v.hasTypeInfo()) {
          return new TypeDetails(CollectionStatus.SINGLETON, v.getWorkingType());
        } else {
          return null;
        }
      }
      if (!(appContext instanceof ValidationContext)) {
        // the FHIRPath engine now consults the host services for implicit constant names during type
        // checking, using whatever appInfo the caller supplied; if it isn't a ValidationContext, there
        // are no constants to resolve (and returning null beats a ClassCastException swallowed into
        // a validation message)
        return null;
      }
      ValidationContext c = (ValidationContext) appContext;
      if (externalHostServices != null)
        return externalHostServices.resolveConstantType(engine, c.getAppContext(), name, mode);
      else
        return null;
    }

    @Override
    public boolean log(String argument, List<Base> focus) {
      if (externalHostServices != null)
        return externalHostServices.log(argument, focus);
      else
        return false;
    }

    @Override
    public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
      switch (functionName) {
      case "slice": return new FunctionDetails("Returns the given slice as defined in the given structure definition. If in an invariant, First parameter can be %profile - current profile", 2, 2);
      case "getResourceKey" : return new FunctionDetails("Unique Key for resource", 0, 0);
      case "getReferenceKey" : return new FunctionDetails("Unique Key for resource that is the target of the reference", 0, 1);
      default:
        if (externalHostServices != null) {
          return externalHostServices.resolveFunction(engine, functionName);
        } else {
          return null;
        } 
      }
    }

    @Override
    public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {

      switch (functionName) {
      case "slice":
        // todo: check parameters 
        return focus;

      case "getResourceKey" : return new TypeDetails(CollectionStatus.SINGLETON, "string");
      case "getReferenceKey" : return new TypeDetails(CollectionStatus.SINGLETON, "string");
      default: 
        if (externalHostServices != null) {
          return externalHostServices.checkFunction(engine, appContext, functionName, focus, parameters);
        } else {
          throw new Error(context.formatMessage(I18nConstants.NOT_DONE_YET_VALIDATORHOSTSERVICESCHECKFUNCTION));
        }
      }
    }

    @Override
    public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
      return executeFunction(engine, appContext, new FHIRPathEvaluationFrame(engine.getSettings()), focus, functionName, parameters);
    }

    @Override
    public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, List<Base> focus, String functionName, List<List<Base>> parameters) {
      switch (functionName) {
      case "slice": return executeSlice(engine, appContext, focus, parameters);case "getResourceKey" : return executeResourceKey(focus);
      case "getReferenceKey" : return executeReferenceKey(null, focus, parameters);
      default: 
        if (externalHostServices != null) {
          // the application's own context object, as the other callbacks pass it, not the validator's
          Object ac = appContext instanceof ValidationContext ? ((ValidationContext) appContext).getAppContext() : appContext;
          return externalHostServices.executeFunction(engine, ac, frame, focus, functionName, parameters);
        } else {
          throw new Error(context.formatMessage(I18nConstants.NOT_DONE_YET_VALIDATORHOSTSERVICESEXECUTEFUNCTION));
        }
      }
    }


    private List<Base> executeResourceKey(List<Base> focus) {
      List<Base> base = new ArrayList<Base>();
      if (focus.size() == 1) {
        Base res = focus.get(0);
        base.add(new StringType(res.fhirType()+"/"+res.getIdBase()));
      }
      return base;
    }
    
    private List<Base> executeReferenceKey(Base rootResource, List<Base> focus, List<List<Base>> parameters) {
      List<Base> base = new ArrayList<Base>();
      if (focus.size() == 1) {
        Base res = focus.get(0);
        String ref = null;
        if (res.fhirType().equals("Reference")) {
          ref = getRef(res);
        } else if (res.isPrimitive()) {
          ref = res.primitiveValue();
        } else {
          throw new FHIRException("Unable to generate a reference key based on a "+res.fhirType());
        }
        base.add(new StringType(ref));
      }
      return base;
    }

    private String getRef(Base res) {
      Property prop = res.getChildByName("reference");
      if (prop != null && prop.getValues().size() == 1) {
        return prop.getValues().get(0).primitiveValue();
      }
      return null;
    }
    
    private List<Base> executeSlice(FHIRPathEngine engine, Object appContext, List<Base> focus, List<List<Base>> parameters) {
      ValidationContext c = (ValidationContext) appContext;
      
      List<Base> res = new ArrayList<>();
      if (parameters.size() != 2 && !(appContext instanceof ValidationContext)) {
        return res;
      }
      
      StructureDefinition sd = null;
      // if present, first parameter must be a singleton that points to the current profile
      if (parameters.get(0).size() > 1) {
        return res;
      } else if (parameters.get(0).size() == 1) { // if it's there, we have to check it 
        Base b = parameters.get(0).get(0);
        if (b.isPrimitive()) {
          sd = profileUtilities.findProfileStr(b.primitiveValue(), null);
        } else if (b instanceof StructureDefinition) {
          sd = (StructureDefinition) b;
        }
      } else {
        sd = c.getProfile();
      }

      // second parameter must be present 
      if (parameters.get(1).size() != 1) {
        return res;
      }  
      String name = parameters.get(1).get(0).primitiveValue();
      if (!Utilities.noString(name)) {
        for (Base b : focus) {
          if (b instanceof Element) {
            Element e = (Element) b;
            if (e.hasSlice(sd, name)) {
              res.add(e);
            }
          }
        }
      }
      return res;
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
      return resolveReference(engine, appContext, new FHIRPathEvaluationFrame(engine.getSettings()), url, identifier, refContext);
    }

    @Override
    public Base resolveReference(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, String url, Identifier identifier, Base refContext) throws FHIRException {
      ValidationContext c = (ValidationContext) appContext;

      Element resolved = refContext == null ? null : c.getFrame().getSession().getBundleResolutions().get(refContext);
      if (resolved != null) {
        return resolved;
      }

      if (c.getAppContext() instanceof Element) {
        Element element = (Element) c.getAppContext();
        while (element != null) {
          Base res = resolveInBundle(c.getFrame(), url, element);
          if (res != null) {
            return res;
          }
          element = element.getParent();  
        }
      }
      Base res = resolveInBundle(c.getFrame(), url, c.getResource());
      if (res != null) {
        return res;
      }
      Element element = c.getRootResource();
      while (element != null) {
        res = resolveInBundle(c.getFrame(), url, element);
        if (res != null) {
          return res;
        }
        element = element.getParent();  
      }

      if (externalHostServices != null) {
        return externalHostServices.resolveReference(engine, c.getAppContext(), frame, url, identifier, refContext);
      } else if (fetcher != null) {
        // through the fetch cache of the validation, like the reference validation - invariants such as 
        // 'http://.../ConceptMap/x'.resolve() may resolve the same URL many times. Like there, only
        // resources that were found are kept
        Element cached = c.getFrame().getSession().getFetchCache().get(url);
        if (cached != null) {
          return cached;
        }
        try {
          Element fetched = fetcher.fetch(resourceValidator(), c.getFrame(), c.getAppContext(), url);
          if (fetched != null) {
            c.getFrame().getSession().getFetchCache().put(url, fetched);
          }
          return fetched;
        } catch (IOException e) {
          throw new FHIRException(e);
        }
      } else {
        throw new Error(context.formatMessage(I18nConstants.NOT_DONE_YET__RESOLVE__LOCALLY_2, url));
      }
    }

   
    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
      return conformsToProfile(engine, appContext, new FHIRPathEvaluationFrame(engine.getSettings()), item, url);
    }

    /**
     * Validates the item against the profile (or the IG's profiles). The validation is inside the evaluation that
     * called conformsTo(), so it uses that evaluation's frame (see ValidationContext.getFHIRPathFrame): what its
     * invariants log goes into the same trace log
     */
    @Override
    public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, Base item, String url) throws FHIRException {
      ValidationContext ctxt = (ValidationContext) appContext;
      StructureDefinition sd =profileUtilities.findProfileStr(url, null);
      if (sd == null) {
        // an extension to conformsTo() in the FHIR specification: the url can name an implementation guide (by its url or
        // package id, either optionally versioned), meaning that the rules the IG defines for the resource apply to it
        ImplementationGuide ig = igProfileSelector().findImplementationGuide(url);
        if (ig == null) {
          throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_, url));
        }
        return conformsToImplementationGuide(ctxt, frame, item, ig, url);
      }
      return conformsToStructureDefinition(ctxt, frame, item, sd, url);
    }

    /**
     * The item conforms to the IG unless it fails one of the profiles that the IG makes apply to it (see
     * ImplementationGuideProfileSelector) - so with no profiles, it conforms
     */
    private boolean conformsToImplementationGuide(ValidationContext ctxt, FHIRPathEvaluationFrame frame, Base item, ImplementationGuide ig, String url) throws FHIRException {
      Base target = item;
      if (item instanceof Resource) {
        try {
          Element e = new ObjectConverter(context).convert((Resource) item);
          target = e;
        } catch (IOException e1) {
          throw new FHIRException(e1);
        }
      }
      boolean ok = true;
      for (StructureDefinition sd : igProfileSelector().profilesFor(ig, target, ctxt.getFrame().getTxOptions())) {
        ok = conformsToStructureDefinition(ctxt, frame, target, sd, url) && ok;
      }
      return ok;
    }

    private boolean conformsToStructureDefinition(ValidationContext ctxt, FHIRPathEvaluationFrame frame, Base item, StructureDefinition sd, String url) throws FHIRException {
      InstanceValidator self = InstanceValidator.this;
      List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
      ValidationMode mode = new ValidationMode(ValidationInformation.ValidationReason.Expression, ValidationInformation.ProfileSource.FromExpression);
      if (item instanceof Resource) {
        try {
          Element e = new ObjectConverter(context).convert((Resource) item);
          self.validateResource(new ValidationContext(ctxt.getFrame(), e).setFHIRPathFrame(frame), valerrors, e, e, sd, IdStatus.OPTIONAL, new NodeStack(context, null, e, ctxt.getFrame().getSettings().getValidationLanguage()), null,
              mode, false, false);
        } catch (IOException e1) {
          throw new FHIRException(e1);
        }
      } else if (item instanceof Element) {
        Element e = (Element) item;
        if (e.getSpecial() == SpecialElement.CONTAINED) {
          self.validateResource(new ValidationContext(ctxt.getFrame(), e, ctxt.getRootResource(), ctxt.getGroupingResource()).setFHIRPathFrame(frame), valerrors, e, e, sd, IdStatus.OPTIONAL, new NodeStack(context, null, e, ctxt.getFrame().getSettings().getValidationLanguage()), ResourcePercentageLogger.untracked(), mode, false, false);
        } else if (e.getSpecial() != null) {
          // the entry is in the grouping resource (the Bundle) - which is the root when the Bundle is what's being
          // validated, but not when the check is made from inside one of its entries (#2749)
          Element grouping = ctxt.getGroupingResource() != null ? ctxt.getGroupingResource() : ctxt.getRootResource();
          self.validateResource(new ValidationContext(ctxt.getFrame(), e, e, grouping).setFHIRPathFrame(frame), valerrors, e, e, sd, IdStatus.OPTIONAL, new NodeStack(context, null, e, ctxt.getFrame().getSettings().getValidationLanguage()), ResourcePercentageLogger.untracked(), mode, false, false);
        } else {
          self.validateResource(new ValidationContext(ctxt.getFrame(), e).setFHIRPathFrame(frame), valerrors, e, e, sd, IdStatus.OPTIONAL, new NodeStack(context, null, e, ctxt.getFrame().getSettings().getValidationLanguage()), ResourcePercentageLogger.untracked(), mode, false, false);
        }
      } else
        throw new NotImplementedException(context.formatMessage(I18nConstants.NOT_DONE_YET_VALIDATORHOSTSERVICESCONFORMSTOPROFILE_WHEN_ITEM_IS_NOT_AN_ELEMENT));
      boolean ok = true;
      List<ValidationMessage> record = new ArrayList<>();
      for (ValidationMessage v : valerrors) {
        ok = ok && !v.getLevel().isError();
        if (v.getLevel().isError() || v.isSlicingHint()) {
          record.add(v);
        }
      }
      if (!ok && !record.isEmpty()) {
        ctxt.sliceNotes(url, record);
      }
      return ok;
    }

    @Override
    public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
      return resolveValueSet(engine, appContext, new FHIRPathEvaluationFrame(engine.getSettings()), url);
    }

    @Override
    public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, FHIRPathEvaluationFrame frame, String url) {
      ValidationContext c = (ValidationContext) appContext;
      if (c.getProfile() != null && url.startsWith("#")) {
        for (Resource r : c.getProfile().getContained()) {
          if (r.getId().equals(url.substring(1))) {
            if (r instanceof ValueSet)
              return (ValueSet) r;
            else
              throw new FHIRException(context.formatMessage(I18nConstants.REFERENCE__REFERS_TO_A__NOT_A_VALUESET, url, r.fhirType()));
          }
        }
        return null;
      }
      return context.findTxResource(ValueSet.class, ValueSetUtilities.pinValueSet(url, context.getExpansionParameters()), VersionResolutionRules.defaultRule());
    }

    @Override
    public boolean paramIsType(String name, int index) {
      return false;
    }

    @Override
    public Base findContainingResource(Object appContext, Base item) {
      if (item instanceof Element) {
        Element element = (Element) item;
        while (element != null && !(element.isResource() && element.getSpecial() != SpecialElement.CONTAINED)) {
          element = element.getParent();
        }
        if (element != null) {
          return element;
        }
      }
      if (item instanceof Resource) {
        return item;
      }
      // now it gets hard
      return null; // for now
    }
  }
  private FHIRPathEngine fpe;

  public FHIRPathEngine getFHIRPathEngine() {
    return fpe;
  }

  // configuration items


  @Nullable
  @Getter
  private IHostApplicationServices externalHostServices; // code

  private EnableWhenEvaluator myEnableWhenEvaluator = new EnableWhenEvaluator(); // code
  private IValidationProfileUsageTracker tracker;
  private ValidatorHostServices validatorServices; // code
  private ProfileUtilities profileUtilities; // code

  /**
   * works out which profiles an IG makes apply to a resource, for conformsTo() naming an IG. A new one each time: it
   * keeps nothing itself (what it works out about an IG is kept with the context: see ImplementationGuideProfileSelector)
   */
  private ImplementationGuideProfileSelector igProfileSelector() {
    return new ImplementationGuideProfileSelector(context);
  }

  /** the worker contexts loaded for other published versions of FHIR, by major.minor. See getContextForVersion */
  private final Map<String, IWorkerContext> otherVersions = new ConcurrentHashMap<>();

  /**
   * the worker context for a published version of FHIR (major.minor): this one, or one loaded from the
   * core package for that version. Each version is loaded once for the life of this validator, and
   * two threads that ask for the same version at the same time load it once between them. A context
   * loaded here is sealed before anyone gets it, because every call on this validator shares it
   */
  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public IWorkerContext getContextForVersion(String v) throws IOException {
    if (v.equals(VersionUtilities.getMajMin(context.getFHIRVersion()))) { // v is major.minor only
      return context;
    }
    try {
      return otherVersions.computeIfAbsent(v, ver -> {
        try {
          FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
          NpmPackage npm = pcm.loadPackage(VersionUtilities.packageForVersion(ver));
          SimpleWorkerContext vc = new SimpleWorkerContext.SimpleWorkerContextBuilder(context.getModelContext()).withAllowLoadingDuplicates(true)
            .fromPackage(npm, ValidatorUtils.loaderForVersion(context.getModelContext(), ver), false);
          vc.seal();
          return vc;
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      });
    } catch (UncheckedIOException e) {
      throw e.getCause();
    }
  }
  private IDigitalSignatureServices signatureServices; // code
  private OIDUtilities oids; // codes

  public InstanceValidator(@Nonnull IWorkerContext theContext, @Nullable IHostApplicationServices hostServices, @Nullable XVerExtensionManager xverManager) {
    super(theContext, xverManager);
    this.externalHostServices = hostServices;
    this.profileUtilities = profileUtilities == null ? new ProfileUtilities(theContext, null, null) : profileUtilities;
    this.profileUtilities.setXver(xverManager);
    fpe = new FHIRPathEngine(context, this.profileUtilities);
    validatorServices = new ValidatorHostServices();
    fpe.setHostServices(validatorServices);
    if (theContext.getFHIRVersion().startsWith("3.0") || theContext.getFHIRVersion().startsWith("1.0"))
      fpe.setLegacyMode(true);
    fpe.setDoNotEnforceAsSingletonRule(!VersionUtilities.isR5Plus(theContext.getFHIRVersion()));
    oids = new OIDUtilities();
    translationValidator = new TranslationValidator(this);
  }

  /**
   * The translation validator is made once, with this validator (it keeps the expansions it has worked out), and a
   * validator that's made from another takes that one's policy advisor as it is at the time. So it has to be told
   * when the advisor changes - otherwise it goes on using the default one, and what the application's advisor
   * suppresses is still reported for translations
   */
  @Override
  public void setPolicyAdvisor(IValidationPolicyAdvisor advisor) {
    super.setPolicyAdvisor(advisor);
    translationValidator.setPolicyAdvisor(advisor);
  }

  public IValidationProfileUsageTracker getTracker() {
    return this.tracker;
  }

  public InstanceValidator setTracker(IValidationProfileUsageTracker value) {
    checkNotSealed("profile usage tracker");
    this.tracker = value;
    return this;
  }


  /**
   * What trace() logged in a FHIRPath frame since mark (its log's length before the evaluation), as the engine's
   * forLog() gave it: " (...)", or "" if nothing. The frame can be one that an outer evaluation is using (an invariant
   * inside conformsTo()), so only what was added since the mark is this evaluation's (with what anything nested in it
   * logged)
   */
  private static String traceSince(FHIRPathEvaluationFrame fpFrame, int mark) {
    String log = fpFrame.getTraceLog();
    String s = log.substring(Math.min(mark, log.length()));
    if (s.startsWith("; ")) {
      s = s.substring(2);
    }
    return s.isEmpty() ? "" : " (" + s + ")";
  }

  private boolean allowUnknownExtension(ValidationFrame frame, String url) {
    if ((frame.getSettings().isAllowExamplesInReferences() && (url.contains("example.org") || url.contains("acme.com"))) || url.contains("nema.org") || url.startsWith("http://hl7.org/fhir/tools/StructureDefinition/") || url.equals("http://hl7.org/fhir/StructureDefinition/structuredefinition-expression"))
      // Added structuredefinition-expression explicitly because it wasn't defined in the version of the spec it needs to be used with
      return true;
    for (String s : frame.getSettings().getExtensionDomains())
      if (url.startsWith(s))
        return true;
    return frame.getSettings().isAnyExtensionsAllowed();
  }

  private boolean isKnownExtension(ValidationFrame frame, String url) {
    // Added structuredefinition-expression and following extensions explicitly because they weren't defined in the version of the spec they need to be used with
    if ((frame.getSettings().isAllowExamplesInReferences() && (url.contains("example.org") || url.contains("acme.com"))) || url.contains("nema.org") || 
        url.startsWith("http://hl7.org/fhir/tools/StructureDefinition/") || url.equals("http://hl7.org/fhir/StructureDefinition/structuredefinition-expression") ||
        url.equals("http://hl7.org/fhir/StructureDefinition/codesystem-properties-mode"))
      return true;
    for (String s : frame.getSettings().getExtensionDomains())
      if (url.startsWith(s))
        return true;
    return false;
  }


  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, InputStream stream, FhirFormat format) throws FHIRException {
    return validate(frame, stream, format, new ArrayList<>());
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, InputStream stream, FhirFormat format, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    return validate(frame, stream, format, profiles);
  }

  private StructureDefinition getSpecifiedProfile(String profile) {
    StructureDefinition sd =profileUtilities.findProfileStr(profile, null);
    if (sd == null) {
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_LOCATE_THE_PROFILE__IN_ORDER_TO_VALIDATE_AGAINST_IT, profile));
    }
    return sd;
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, InputStream stream, FhirFormat format, List<StructureDefinition> profiles) throws FHIRException {
    ParserBase parser = Manager.makeParser(context, format);
    List<StructureDefinition> logicals = new ArrayList<>();
    for (StructureDefinition sd : profiles) {
      if (sd.getKind() == StructureDefinitionKind.LOGICAL) {
        logicals.add(sd);
      }
    }
    if (logicals.size() > 0) {
      if (rulePlural(frame, frame.getErrors(), NO_RULE_DATE, IssueType.BUSINESSRULE, "Configuration", logicals.size() == 1, logicals.size(), I18nConstants.MULTIPLE_LOGICAL_MODELS, ResourceUtilities.listUrls(logicals))) {
        parser.setLogical(logicals.get(0));              
      } 
    }
    if (parser instanceof XmlParser) {
      ((XmlParser) parser).setAllowXsiLocation(frame.getSettings().isAllowXsiLocation());
    }
    parser.setupValidation(ValidationPolicy.EVERYTHING);
    if (parser instanceof XmlParser) {
      ((XmlParser) parser).setAllowXsiLocation(frame.getSettings().isAllowXsiLocation());
    }
    if (parser instanceof JsonParser) {
      ((JsonParser) parser).setAllowComments(frame.getSettings().isAllowComments());
    }
    parser.setSignatureServices(signatureServices);
    
    long t = System.nanoTime();
    frame.setValidatedContent(null);
    List<ValidatedFragment> validatedContent = null;
    try {
      validatedContent = parser.parse(stream);
    } catch (IOException e1) {
      throw new FHIRException(e1);
    }
    frame.setValidatedContent(validatedContent);
    frame.getTimeTracker().load(t);
    if (validatedContent != null && !validatedContent.isEmpty()) {
      if (SAVE_INTERMEDIARIES) {
        int index = 0;
        for (ValidatedFragment ne : validatedContent) {
          index++;
          saveValidatedContent(ne, index);
        }
      }
      String url = parser.getImpliedProfile();
      if (url != null) {
        StructureDefinition sd =profileUtilities.findProfileStr(url, null); // #TODO fix version references;
        if (sd == null) {
          rule(frame, frame.getErrors(), NO_RULE_DATE, IssueType.NOTFOUND, "Payload", false, "Implied profile "+url+" not known to validator");          
        } else {
          profiles.add(sd);
        }
      }
      List<ValidationMessage> errors = frame.getErrors();
      for (ValidatedFragment ne : validatedContent) {
        // the fragment's list holds its parse errors at this point. The caller gets those first, and then
        // the messages from validating the fragment go to the caller and are copied to the fragment
        errors.addAll(ne.getErrors());
        if (ne.getElement() != null) {
          int mark = errors.size();
          validate(frame, validatedContent.size() > 1 ? ne.path() : null, ne.getElement(), profiles);
          if (errors.size() > mark) {
            ne.getErrors().addAll(new ArrayList<>(errors.subList(mark, errors.size())));
          }
        }
      }
    }
    return (validatedContent == null || validatedContent.isEmpty()) ? null : validatedContent.get(0).getElement(); // todo: this is broken, but fixing it really complicates things elsewhere, so we do this for now
  }

  private void saveValidatedContent(ValidatedFragment ne, int index) {
    String tgt = null;
    try {
      tgt = Utilities.path("[tmp]", "validator", "content");
      FileUtilities.createDirectory(tgt);
      tgt = Utilities.path(tgt, "content-"+index+"-"+ne.getFilename());
      FileUtilities.bytesToFile(ne.getContent(), tgt);
    } catch (Exception e) {
      log.error("Error saving internal content to '"+tgt+"': "+e.getLocalizedMessage());
    }
    
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Resource resource) throws FHIRException {
    return validate(frame, resource, new ArrayList<>());
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Resource resource, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    return validate(frame, resource, profiles);
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Resource resource, List<StructureDefinition> profiles) throws FHIRException {
    long t = System.nanoTime();
    Element e = new ResourceParser(context).parse(resource);
    frame.getTimeTracker().load(t);
    validate(frame, null, e, profiles);
    return e;
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, org.w3c.dom.Element element) throws FHIRException {
    return validate(frame, element, new ArrayList<>());
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, org.w3c.dom.Element element, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    return validate(frame, element, profiles);
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, org.w3c.dom.Element element, List<StructureDefinition> profiles) throws FHIRException {
    XmlParser parser = new XmlParser(context);
    parser.setupValidation(ValidationPolicy.EVERYTHING);
    long t = System.nanoTime();
    Element e;
    try {
      e = parser.parse(frame.getErrors(), element);
    } catch (IOException e1) {
      throw new FHIRException(e1);
    }
    frame.getTimeTracker().load(t);
    if (e != null) {
      validate(frame, null, e, profiles);
    }
    return e;
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Document document) throws FHIRException {
    return validate(frame, document, new ArrayList<>());
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Document document, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    return validate(frame, document, profiles);
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, Document document, List<StructureDefinition> profiles) throws FHIRException {
    XmlParser parser = new XmlParser(context);
    parser.setupValidation(ValidationPolicy.EVERYTHING);
    long t = System.nanoTime();
    Element e;
    try {
      e = parser.parse(frame.getErrors(), document);
    } catch (IOException e1) {
      throw new FHIRException(e1);
    }
    frame.getTimeTracker().load(t);
    if (e != null)
      validate(frame, null, e, profiles);
    return e;
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, JsonObject object) throws FHIRException {
    return validate(frame, object, new ArrayList<>());
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, JsonObject object, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    return validate(frame, object, profiles);
  }

  public org.hl7.fhir.services.elementmodel.Element validate(ValidationFrame frame, JsonObject object, List<StructureDefinition> profiles) throws FHIRException {
    JsonParser parser = new JsonParser(context, new ProfileUtilities(context, null, null, fpe));
    parser.setupValidation(ValidationPolicy.EVERYTHING);
    long t = System.nanoTime();
    Element e = parser.parse(frame.getErrors(), object);
    frame.getTimeTracker().load(t);
    if (e != null)
      validate(frame, null, e, profiles);
    return e;
  }

  public void validate(ValidationFrame frame, String initialPath, Element element) throws FHIRException {
    validate(frame, initialPath, element, new ArrayList<>());
  }

  public void validate(ValidationFrame frame, String initialPath, Element element, String profile) throws FHIRException {
    ArrayList<StructureDefinition> profiles = new ArrayList<>();
    if (profile != null) {
      profiles.add(getSpecifiedProfile(profile));
    }
    validate(frame, initialPath, element, profiles);
  }

  public void validate(ValidationFrame frame, String path, Element element, List<StructureDefinition> profiles) throws FHIRException {
    // this is the main entry point; all the other public entry points end up coming here...
    // so the first thing to do is to clear the internal state
    clearInternalState(frame, element, profiles);
    List<ValidationMessage> errors = frame.getErrors();

    try {
      // If this is already a bounded list, or we're not limiting message size, don't bother wrapping it.
      List<ValidationMessage> sizeLimitedErrors = frame.getSettings().getMaxMessages() == null || errors instanceof BoundedSizeList
        ? errors
        : new BoundedSizeList<>(errors, frame.getSettings().getMaxMessages().getMaxMessages());

      long overallStartTime = System.nanoTime();
      NodeStack stack = new NodeStack(context, null, element, frame.getSettings().getValidationLanguage());
      if (profiles == null || profiles.isEmpty()) {
        validateResource(new ValidationContext(frame, element), sizeLimitedErrors, element, element, null, frame.getSettings().getResourceIdRule(), stack.resetIds(), null, new ValidationMode(ValidationInformation.ValidationReason.Validation, ValidationInformation.ProfileSource.BaseDefinition), false, false);
      } else {
        int i = 0;
        while (i < profiles.size()) {
          StructureDefinition sd = profiles.get(i);
          if (sd.hasExtension(ExtensionDefinitions.EXT_SD_IMPOSE_PROFILE)) {
            for (Extension ext : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_IMPOSE_PROFILE)) {
              StructureDefinition dep = context.fetchResource( StructureDefinition.class, ext.getValue().primitiveValue(), ExtensionUtilities.getVersionResolutionRules(ext.getValue()), null, sd);
              if (dep == null) {
                warning(frame, sizeLimitedErrors, NO_RULE_DATE, IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_DEPENDS_NOT_RESOLVED, ext.getValue().primitiveValue(), sd.getVersionedUrl());
              } else if (!profiles.contains(dep)) {
                profiles.add(dep);
              }
            }
          }
          i++;
        }
        for (StructureDefinition defn : profiles) {
          stack.getIds().clear();
          validateResource(new ValidationContext(frame, element), sizeLimitedErrors, element, element, defn, frame.getSettings().getResourceIdRule(), stack.resetIds(), null, new ValidationMode(ValidationInformation.ValidationReason.Validation, ValidationInformation.ProfileSource.ConfigProfile), false, false);
        }
      }
      if (frame.getSettings().isHintAboutNonMustSupport() && profiles != null && !profiles.isEmpty()) {
        checkElementUsage(frame, sizeLimitedErrors, element, stack);
      }
      sizeLimitedErrors.removeAll(frame.getMessagesToRemove());
      frame.getTimeTracker().overall(overallStartTime);
      validateCodeAndTextWithAI(frame, sizeLimitedErrors, stack);

      if (frame.getSettings().isDebug()) {
        try {
          debugElement(element, log);
        } catch (IOException e) {
         log.error(e.getMessage(), e);
        }
      }
    }
    catch (BoundedSizeList.BoundsExceededException boundsExceededException) {
      // Validation size limit exceeded.
      final String formattedMessage = context.formatMessage(I18nConstants.VALIDATION_MAX_MESSAGES_EXCEEDED, boundsExceededException.getMaxSize(), frame.getSettings().getMaxMessages().getSource());
      ValidationMessage validationMessage = new ValidationMessage(Source.InstanceValidator, IssueType.PROCESSING, element.line(), element.col(), element.getName(),
        formattedMessage, IssueSeverity.WARNING);
      if (errors instanceof BoundedSizeList) {
        // the list given by the caller is bounded itself, so nothing can be added to it
        if (!errors.isEmpty()) {
          errors.set(errors.size() - 1, validationMessage);
        }
      } else {
        // add the note after the messages: replacing the last message could remove the only error
        errors.add(validationMessage);
      }
    }
    catch (TimeoutException te) {
      // Validation time out exceeded
      final String formattedMessage = context.formatMessage(I18nConstants.VALIDATION_TIMEOUT_EXCEEDED, te.getTimeout(), frame.getSettings().getTimeout().getSource());
      ValidationMessage validationMessage = new ValidationMessage(Source.InstanceValidator, IssueType.PROCESSING, element.line(), element.col(), element.getName(),
          formattedMessage, IssueSeverity.WARNING);

      errors.add(validationMessage);
    }
  }

  private void validateCodeAndTextWithAI(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack) {
    if (frame.getSettings().getAiService() == null) {
      return;
    }
    // only the texts found since the last check: a call that validates several fragments checks after each one
    List<CodeAndTextValidationRequest> texts = frame.getTextsToCheck();
    int from = frame.getTextsChecked();
    frame.setTextsChecked(texts.size());
    if (from >= texts.size()) {
      return;
    }
      long aiStartTime = System.nanoTime();
      List<CodeAndTextValidationRequest> list = new ArrayList<>();
      for (CodeAndTextValidationRequest tt : new ArrayList<>(texts.subList(from, texts.size()))) {
        // a copy: these are just for this check, not the validator's own settings (#2850)
        ValidationResult vr = context.validateCode(frame.getTxOptions().copy().setDisplayWarningMode(false).setLanguages(tt.getLang()), tt.getSystem(), null, tt.getCode(), tt.getText());
        if (!vr.isOk()) {
          list.add(tt);
        }
      }
      if (!list.isEmpty()) {
        CodeAndTextValidator ctv = new CodeAndTextValidator(frame.getSettings().getCacheFolder(), frame.getSettings().getAiService());
        List<CodeAndTextValidationResult> results = null;
        try {
          results = ctv.validateCodings(list);
        } catch (Exception e) {
          if (e.getCause() != null && e.getCause() instanceof HTTPResultException) {
            warning(frame, errors, "2025-01-14", IssueType.EXCEPTION, stack, false,
                I18nConstants.VALIDATION_AI_FAILED_LOG, e.getMessage(), ((HTTPResultException)e.getCause()).logPath);
          } else {
            warning(frame, errors, "2025-01-14", IssueType.EXCEPTION, stack, false,
                I18nConstants.VALIDATION_AI_FAILED, e.getMessage());
          }
        }
        if (results != null) {
          for (CodeAndTextValidationResult vr : results) {
            if (!vr.isValid()) {
              warning(frame, errors, "2025-01-14", IssueType.BUSINESSRULE, vr.getRequest().getLocation().line(), vr.getRequest().getLocation().col(), vr.getRequest().getLocation().getLiteralPath(), false,
                  I18nConstants.VALIDATION_AI_TEXT_CODE, vr.getRequest().getCode(), vr.getRequest().getText(), vr.getConfidence(), vr.getExplanation());
            }
          }
        }
      }
      frame.getTimeTracker().ai(aiStartTime);
  }

  protected void clearInternalState(ValidationFrame frame, Element element, List<StructureDefinition> profiles) {
    frame.getSession().getFetchCache().put(element.fhirType() + "/" + element.getIdBase(), element);
    // Start validation time out tracker; set timeout to global setting (default 0 if null)
    frame.getTimeTracker().initializeValidationTimeout(frame.getSettings().getTimeout() == null ? 0 : frame.getSettings().getTimeout().getTimeoutMillis());
  }

  protected void debugElement(Element element, Logger log) throws IOException {
    ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    PrintStream printStream = new PrintStream(outputStream);

    element.printToOutput(printStream);
    log.debug(outputStream.toString());
  }
  private void checkElementUsage(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack) throws TimeoutException {

    frame.getTimeTracker().checkValidationTimeoutExceeded();

    if (element.getPath()==null
      || (element.getName().equals("id")  && !element.getPath().substring(0, element.getPath().length()-3).contains("."))
      || (element.getName().equals("text")  && !element.getPath().substring(0, element.getPath().length()-5).contains(".")))
      return;
    boolean hasFixed = frame.getFixedValueElements().contains(element);
    if (element.getPath().contains(".") && !hasFixed) {
      boolean supported = frame.getMustSupportElements().contains(element);
      hint(frame, errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(), supported || frame.getMustSupportNotUsedElements().contains(element), I18nConstants.MUSTSUPPORT_VAL_MUSTSUPPORT, element.getName(), element.getProperty().getStructure().getVersionedUrl());
      if (!supported)
        return;
    }

    if (element.hasChildren() && !hasFixed) {
      String prevName = "";
      int elementCount = 0;
      for (Element ce : element.getChildList()) {
        if (ce.getName().equals(prevName))
          elementCount++;
        else {
          elementCount = 1;
          prevName = ce.getName();
        }
        // the index in the path starts at 0, and only an element that repeats has one
        checkElementUsage(frame, errors, ce, stack.push(ce, ce.getProperty().isList() ? elementCount - 1 : -1, null, null));
      }
    }
  }

  private boolean check(String v1, String v2) {
    boolean res = v1 == null ? Utilities.noString(v1) : v1.equals(v2);
    return res;
  }

  // public API
  private boolean checkCode(ValidationFrame frame, List<ValidationMessage> errors, Element element, String path, String code, String system, String version, String display, boolean checkDisplay, NodeStack stack, ElementDefinition definition, StructureDefinition profile) throws TerminologyServiceException {
    // there's no binding here: the policy advisor is asked with no value set
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, definition, profile, BindingKind.PRIMARY, null, null, systemsOf(new Coding().setSystem(system).setVersion(version)));
    if (policy.isEmpty()) {
      return true;
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    frame.setCodedPolicy(policy);
    try {
      return checkCodeInner(frame, errors, element, path, code, system, version, display, checkDisplay, stack);
    } finally {
      frame.setCodedPolicy(saved);
    }
  }

  private boolean checkCodeInner(ValidationFrame frame, List<ValidationMessage> errors, Element element, String path, String code, String system, String version, String display, boolean checkDisplay, NodeStack stack) throws TerminologyServiceException {
    boolean ok = true;
    long t = System.nanoTime();
    SystemSupportInformation txSupportInfo = context.getTxSupportInfo(system, version);
    boolean ss = txSupportInfo.isSupported();
    frame.getTimeTracker().tx(t, "ss " + system);
    if (ss) {
      t = System.nanoTime();
      ValidationResult s = checkCodeOnServer(frame, stack, code, system, version, display, checkDisplay, null);
      frame.getTimeTracker().tx(t, "vc " + system + "#" + code + " '" + display + "'");
      if (s == null)
        return true;
      ok = calculateSeverityForTxIssuesAndUpdateErrors(frame, errors, s, element, path, false, null, null) && ok;

      if (s.isOk()) {
        if (s.getMessage() != null && !s.messageIsInIssues()) {
          txWarning(frame, errors, NO_RULE_DATE, s.getTxLink(), s.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, s == null, I18nConstants.TERMINOLOGY_PASSTHROUGH_TX_MESSAGE, s.getMessage(), system, code);
        }
        return ok;
      }
      if (!s.messageIsInIssues()) {
        if (s.getErrorClass() != null && s.getErrorClass().isInfrastructure())
          txWarning(frame, errors, NO_RULE_DATE, s.getTxLink(), s.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, s == null, s.getMessage());
        else if (s.getSeverity() == IssueSeverity.INFORMATION)
          txHint(frame, errors, NO_RULE_DATE, s.getTxLink(), s.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, s == null, s.getMessage());
        else if (s.getSeverity() == IssueSeverity.WARNING)
          txWarning(frame, errors, NO_RULE_DATE, s.getTxLink(), s.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, s == null, s.getMessage());
        else
          return txRule(frame, errors, NO_RULE_DATE, s.getTxLink(), s.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, s == null, I18nConstants.TERMINOLOGY_PASSTHROUGH_TX_MESSAGE, s.getMessage(), system, code) && ok;
      }
      return ok;
    } else if (system.startsWith("http://build.fhir.org") || system.startsWith("https://build.fhir.org")) {
      rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_WRONG_BUILD, system, suggestSystemForBuild(system));
      return false;
    } else if (system.startsWith("http://hl7.org/fhir") || system.startsWith("https://hl7.org/fhir") || system.startsWith("http://www.hl7.org/fhir") || system.startsWith("https://www.hl7.org/fhir")) {
      if (SIDUtilities.isknownCodeSystem(system)) {
        return ok; // else don't check these (for now)
      } else if (system.startsWith("http://hl7.org/fhir/test")) {
        return ok; // we don't validate these
      } else if (system.endsWith(".html")) {
        rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_WRONG_HTML, system, suggestSystemForPage(system));
        return false;
      } else {
        CodeSystem cs = getCodeSystem(frame, system);
        if (rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs != null, I18nConstants.TERMINOLOGY_TX_SYSTEM_UNKNOWN, system)) {
          ConceptDefinitionComponent def = getCodeDefinition(cs, code);
          if (txWarning(frame, errors, NO_RULE_DATE, null, null, IssueType.CODEINVALID, element.line(), element.col(), path+".system", def != null, I18nConstants.UNKNOWN_CODESYSTEM, system, code) && def != null)
            return warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, display == null || display.equals(def.getDisplay()), I18nConstants.TERMINOLOGY_TX_DISPLAY_WRONG, def.getDisplay()) && ok;
        }
        return false;
      }
    } else if (context.isNoTerminologyServer() && NO_TX_SYSTEM_EXEMPT.contains(system)) {
      txWarning(frame, errors, NO_RULE_DATE, null, null, IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.ERROR_VALIDATING_CODE_RUNNING_WITHOUT_TERMINOLOGY_SERVICES, code, system);
      return ok; // no checks in this case
    } else if (startsWithButIsNot(system, "http://snomed.info/sct", "http://loinc.org", "http://unitsofmeasure.org", "http://www.nlm.nih.gov/research/umls/rxnorm")) {
      rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_INVALID, system);
      return false;
    } else if (ValueSetUtilities.isServerSide(system)) {
      warning(frame, errors, "2025-11-28", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_UNSUPPORTED, system, version, txSupportInfo.reason());
      return ok;
    } else {
      try {
        if (context.fetchResourceWithException(ValueSet.class, system, VersionResolutionRules.defaultRule(), null, element.getProperty().getStructure()) != null) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_VALUESET, system) && ok;
          // Lloyd: This error used to prohibit checking for downstream issues, but there are some cases where that checking needs to occur.  Please talk to me before changing the code back.
        }
        boolean done = false;
        if (system.startsWith("https:") && system.length() > 7) {
          String ns = "http:" + system.substring(6);
          CodeSystem cs = getCodeSystem(frame, ns);
          if (cs != null || NO_HTTPS_LIST.contains(system)) {
            rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_HTTPS, system);
            done = true;
          }
        }
        if (!frame.getSettings().isAllowExamplesInReferences() || !Utilities.startsWithInList(system, "http://example.org", "https://example.org")) {
          CodeSystem cs = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule());
          if (cs == null) {
            txHint(frame, errors, NO_RULE_DATE, null, null, IssueType.UNKNOWN, element.line(), element.col(), path+".system", done, I18nConstants.UNKNOWN_CODESYSTEM, system);
          } else if (version != null && context.fetchCodeSystem(system, VersionResolutionRules.defaultRule(), version, null) == null) {
            // the code system is known, but not in the version the coding names: that is why it can't be used, and
            // the check of the code has said so
          } else {
            if (hint(frame, errors, NO_RULE_DATE, IssueType.UNKNOWN, element.line(), element.col(), path,
                cs.getContent() != CodeSystemContentMode.NOTPRESENT, I18nConstants.TERMINOLOGY_TX_SYSTEM_NOT_USABLE, system, cs.getSourcePackage() == null ? "non-package source" : cs.getSourcePackage().getVID())) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.UNKNOWN, element.line(), element.col(), path, false, "Unexpected internal condition - unsupported code system could be supported? (url = {0})", cs.getVersionedUrl()) && ok;
            }
          }
        }
        return ok;
      } catch (Exception e) {
        return ok;
      }
    }
  }

  private Object suggestSystemForPage(String system) {
    if (system.contains("/codesystem-")) {
      String s = system.substring(system.indexOf("/codesystem-")+12);
      String url = "http://hl7.org/fhir/"+s.replace(".html", "");
      if (context.fetchCodeSystem(url, VersionResolutionRules.defaultRule()) != null) {
        return url;
      } else {
        return "{unable to determine intended url}";
      }
    }
    if (system.contains("/valueset-")) {
      String s = system.substring(system.indexOf("/valueset-")+10);
      String url = "http://hl7.org/fhir/"+s.replace(".html", "");
      if (context.fetchCodeSystem(url, VersionResolutionRules.defaultRule()) != null) {
        return url;
      } else {
        return "{unable to determine intended url}";
      }
    }
    return "{unable to determine intended url}";
  }

  private Object suggestSystemForBuild(String system) {
    if (system.contains("/codesystem-")) {
      String s = system.substring(system.indexOf("/codesystem-")+12);
      String url = "http://hl7.org/fhir/"+s.replace(".html", "");
      if (context.fetchCodeSystem(url, VersionResolutionRules.defaultRule()) != null) {
        return url;
      } else {
        return "{unable to determine intended url}";
      }
    }
    if (system.contains("/valueset-")) {
      String s = system.substring(system.indexOf("/valueset-")+10);
      String url = "http://hl7.org/fhir/"+s.replace(".html", "");
      if (context.fetchCodeSystem(url, VersionResolutionRules.defaultRule()) != null) {
        return url;
      } else {
        return "{unable to determine intended url}";
      }
    }
    system = system.replace("https://", "http://");
    if (system.length() < 22) {
      return "{unable to determine intended url}";
    }
    system = "http://hl7.org/fhir/"+system.substring(22).replace(".html", "");
    if (context.fetchCodeSystem(system, VersionResolutionRules.defaultRule()) != null) {
      return system;
    } else {
      return "{unable to determine intended url}";
    }
  }
  
  private boolean startsWithButIsNot(String system, String... uri) {
    for (String s : uri)
      if (!system.equals(s) && system.startsWith(s))
        return true;
    return false;
  }


  private boolean hasErrors(List<ValidationMessage> errors) {
    if (errors != null) {
      for (ValidationMessage vm : errors) {
        if (vm.getLevel() == IssueSeverity.FATAL || vm.getLevel() == IssueSeverity.ERROR) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean checkCodeableConcept(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, CodeableConcept fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".text", focus.getNamedChild("text", false), fixed.getTextElement(), fixedSource, "text", focus, pattern, context) && ok;
    List<Element> codings = new ArrayList<Element>();
    focus.getNamedChildren("coding", codings);
    if (pattern) {
      if (rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, codings.size() >= fixed.getCodingList().size(), I18nConstants.TERMINOLOGY_TX_CODING_COUNT, Integer.toString(fixed.getCodingList().size()), Integer.toString(codings.size()))) {
        for (int i = 0; i < fixed.getCodingList().size(); i++) {
          Coding fixedCoding = fixed.getCodingList().get(i);
          boolean found = false;
          List<ValidationMessage> allErrorsFixed = new ArrayList<>();
          List<ValidationMessage> errorsFixed;
          for (int j = 0; j < codings.size() && !found; ++j) {
            errorsFixed = new ArrayList<>();
            checkFixedValue(frame, errorsFixed, path + ".coding", codings.get(j), fixedCoding, fixedSource, "coding", focus, pattern, context);
            if (!hasErrors(errorsFixed)) {
              found = true;
            } else {
              errorsFixed
                .stream()
                .filter(t -> t.getLevel().ordinal() >= IssueSeverity.ERROR.ordinal())
                .forEach(t -> allErrorsFixed.add(t));
            }
          }
          if (!found) {
            // The argonaut DSTU2 labs profile requires userSelected=false on the category.coding and this
            // needs to produce an understandable error message
//            String message = "Expected CodeableConcept " + (pattern ? "pattern" : "fixed value") + " not found for" +
//              " system: " + fixedCoding.getSystemElement().asStringValue() +
//              " code: " + fixedCoding.getCodeElement().asStringValue() +
//              " display: " + fixedCoding.getDisplayElement().asStringValue();
//            if (fixedCoding.hasUserSelected()) {
//              message += " userSelected: " + fixedCoding.getUserSelected();
//            }
//            message += " - Issues: " + allErrorsFixed;
//            TYPE_CHECKS_PATTERN_CC = The pattern [system {0}, code {1}, and display "{2}"] defined in the profile {3} not found. Issues: {4}
//            TYPE_CHECKS_PATTERN_CC_US = The pattern [system {0}, code {1}, display "{2}" and userSelected {5}] defined in the profile {3} not found. Issues: {4} 
//            TYPE_CHECKS_FIXED_CC = The pattern [system {0}, code {1}, and display "{2}"] defined in the profile {3} not found. Issues: {4}
//            TYPE_CHECKS_FIXED_CC_US = The pattern [system {0}, code {1}, display "{2}" and userSelected {5}] defined in the profile {3} not found. Issues: {4} 

            if (fixedCoding.hasUserSelected() && fixedCoding.getUserSelectedElement().hasValue()) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, false, I18nConstants.TYPE_CHECKS_PATTERN_CC_US,
                  fixedCoding.getSystemElement().asStringValue(), fixedCoding.getCodeElement().asStringValue(), fixedCoding.getDisplayElement().asStringValue(),
                  fixedSource, allErrorsFixed, fixedCoding.getUserSelected()) && ok;
              
            } else {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, false, I18nConstants.TYPE_CHECKS_PATTERN_CC,
                  fixedCoding.getSystemElement().asStringValue(), fixedCoding.getCodeElement().asStringValue(), fixedCoding.getDisplayElement().asStringValue(),
                  fixedSource, allErrorsFixed) && ok;
            }
          }
        }
      } else {
        ok = false;
      }      
    } else {
      if (rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, codings.size() == fixed.getCodingList().size(), I18nConstants.TERMINOLOGY_TX_CODING_COUNT, Integer.toString(fixed.getCodingList().size()), Integer.toString(codings.size()))) {
        for (int i = 0; i < codings.size(); i++)
          ok = checkFixedValue(frame, errors, path + ".coding", codings.get(i), fixed.getCodingList().get(i), fixedSource, "coding", focus, false, context) && ok;
      } else {
        ok = false;
      }
    }
    return ok;
  }

  private boolean checkCodeableConcept(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition theElementCntext, NodeStack stack, BooleanHolder bh) {
    boolean checkDisp = true;
    BooleanHolder checked = new BooleanHolder(false);
    if (!valContext.getFrame().getSettings().isNoTerminologyChecks() && theElementCntext != null && theElementCntext.hasBinding()) {
      ElementDefinitionBindingComponent binding = theElementCntext.getBinding();
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, binding != null, I18nConstants.TERMINOLOGY_TX_BINDING_MISSING, path)) {
        try {
          CodeableConcept cc = ObjectConverter.readAsCodeableConcept(element);
          if (cc.hasText() && cc.hasCoding()) {
            for (Coding c : cc.getCodingList()) {
              recordCodeTextCombo(valContext.getFrame(), stack, theElementCntext.getBase().getPath(), c, cc.getText());
            }
          }
          if (binding.hasValueSet()) {
            String vsRef = binding.getValueSet();
            ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, binding.getValueSetElement(), profile.getUrl(), profile);
            BindingStrength strength = binding.getStrength();
            Extension maxVS = ExtensionUtilities.getExtension(binding, ExtensionDefinitions.EXT_MAX_VALUESET); // the first, if the profile has more than one (getExtensionByUrl would throw)
            
            checkDisp = validateBindingCodeableConcept(valContext, errors, path, element, profile, theElementCntext, stack, bh, checkDisp, checked, cc, binding.getValueSetElement(), valueset, strength, maxVS, true, null, theElementCntext, null);
//          } else if (binding.hasValueSet()) {
//            hint(errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_CANTCHECK);
          } else if (!valContext.getFrame().getSettings().isNoBindingMsgSuppressed()) {
            hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSOURCE, path, profile);
          }
          for (ElementDefinitionBindingAdditionalComponent ab : binding.getAdditionalList()) {
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
            if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.AdditionalBindings) && isTestableBinding(ab) && isInScope(valContext.getFrame(), errors, path, element, ab, profile, stack, b) && !handledAsAnyBinding(valContext, errors, path, element, stack, profile, ab, b.toString())) {
              String vsRef = ab.getValueSet();
              ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, ab.getValueSetElement(), profile.getUrl(), profile);
              BindingStrength strength = convertPurposeToStrength(ab.getPurpose());
              
              checkDisp = validateBindingCodeableConcept(valContext, errors, path, element, profile, null, stack, bh, checkDisp, checked, cc, ab.getValueSetElement(), valueset, strength, null, false, b.toString(), theElementCntext, ab) && checkDisp;
            }
          }
          if (checked.ok()) {
            translationValidator.checkCodeableConcept(valContext.getFrame(), errors, stack, cc);
          }
        } catch (CheckCodeOnServerException e) {
          if (STACK_TRACE) e.getCause().printStackTrace();
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT, e.getCause().getMessage());
        }
      } 
    }
    if (!valContext.getFrame().getSettings().isNoTerminologyChecks() && theElementCntext != null && !checked.ok()) { // no binding check, so we just check the CodeableConcept generally
      try {
        CodeableConcept cc = ObjectConverter.readAsCodeableConcept(element);
        if (cc.hasText() && cc.hasCoding()) {
          for (Coding c : cc.getCodingList()) {
            recordCodeTextCombo(valContext.getFrame(), stack, theElementCntext.getBase().getPath(), c, cc.getText());
          }
        }
        // (with more than one coding, the binding may only have looked at the one it accepted: the others are still checked here)
        boolean baseExtension = isBaseExtension(profile) && cc.getCodingList().size() == 1;
        // there's no binding to check against here: the policy advisor is asked with no value set
        EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = cc.hasCoding() ? codedPolicy(valContext.getFrame(), stack, theElementCntext, profile, BindingKind.PRIMARY, null, null, systemsOf(cc)) : null;
        if (cc.hasCoding() && !policy.isEmpty() && !(baseExtension && valContext.getFrame().getElementsCheckedByBinding().contains(element))) {
          long t = System.nanoTime();
          int count = errors.size();
          EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = valContext.getFrame().getCodedPolicy();
          valContext.getFrame().setCodedPolicy(policy);
          try {
            ValidationResult vr = checkCodeOnServer(valContext.getFrame(), stack, null, cc, null);
            bh.see(calculateSeverityForTxIssuesAndUpdateErrors(valContext.getFrame(), errors, vr, element, path, false, null, null));
          } finally {
            valContext.getFrame().setCodedPolicy(saved);
          }
          if (baseExtension) {
            trackUnboundCodeMessages(valContext.getFrame(), errors, count, element);
          }
          valContext.getFrame().getTimeTracker().tx(t, "vc " + cc.toString());
        }
        // after the server check: TranslationValidator doesn't repeat what the server has already said
        translationValidator.checkCodeableConcept(valContext.getFrame(), errors, stack, cc);
      } catch (CheckCodeOnServerException e) {
        if (STACK_TRACE) e.getCause().printStackTrace();
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT, e.getCause().getMessage());
      }
    }
    return checkDisp;
  }

  private void recordCodeTextCombo(ValidationFrame frame, NodeStack node, String path, Coding c, String text) {
    if (!c.hasDisplay() || !c.getDisplay().equals(text)) {
      int key = (c.getSystem()+"||"+c.getCode()+"||"+text).hashCode();
      if (!frame.getTextsToCheckKeys().contains(key)) {
        frame.getTextsToCheckKeys().add(key);
        frame.getTextsToCheck().add(new CodeAndTextValidationRequest(node, path, node.getWorkingLang() == null ? context.getLocale().toLanguageTag() : node.getWorkingLang(), c.getSystem(), c.getCode(), c.getDisplay(), text));
      }
    }
  }

  private boolean isInScope(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, ElementDefinitionBindingAdditionalComponent ab, StructureDefinition profile, NodeStack stack, CommaSeparatedStringBuilder b) {
    if (ab.getUsageList().isEmpty()) {
      return true;
    }
    boolean ok = true;
    for (UsageContext usage : ab.getUsageList()) {
      if (!isInScope(frame, usage, profile, stack, b)) {
        ok = false;
      }
    }
    if (ok) {
      // a binding that only applies in some contexts has been decided to apply in this one, and that
      // decision comes from outside the resource - either a use context the caller declared, or one
      // matched against the content. Say so, so that the messages it goes on to produce are traceable
      hint(frame, errors, "2026-09-06", IssueType.INFORMATIONAL, element.line(), element.col(), path, false, I18nConstants.BINDING_ADDITIONAL_IN_SCOPE, describeReference(ab.getValueSet()), b.toString());
    }
    return ok;
  }

  private boolean isInScope(ValidationFrame frame, UsageContext usage, StructureDefinition profile, NodeStack stack, CommaSeparatedStringBuilder b) {
    if (isKnownUsage(frame, usage)) {
      // the caller declared this use context - see ValidatorSettings.usageContexts and the -usage parameter
      b.append(context.formatMessage(I18nConstants.BINDING_ADDITIONAL_USAGE, displayCoding(usage.getCode()), display(usage.getValue())));
      return true;
    }
    if (usage.getCode().hasSystem() && (usage.getCode().getSystem().equals(profile.getUrl()) || usage.getCode().getSystem().equals(profile.getVersionedUrl()))) {
      // if it's not a defined usage from external sources, it might match something in the data content
      // the path is a path in a resource: the one the element is in, or one that contains it (a resource in a
      // Bundle, or a contained resource). Each of them is looked at, from the inside out, with paths counted from
      // that resource and not from the root of what is being validated
      for (NodeStack s = stack; s != null; s = s.getParent()) {
        Element resource = s.getElement();
        if (resource == null || !resource.isResource()) {
          continue;
        }
        List<Element> items = findDataValue(resource, usage.getCode().getCode());
        if (usage.getValue() != null && matchesUsage(items, usage.getValue())) {
          b.append(context.formatMessage(I18nConstants.BINDING_ADDITIONAL_USAGE, displayCoding(usage.getCode()), display(usage.getValue())));
          return true;
        }
      }
    }
    return false;
  }

  private String displayCoding(Coding value) {
    return value.getCode();
  }

  private String displayCodeableConcept(CodeableConcept value) {
    for (Coding c : value.getCodingList()) {
      String s = displayCoding(c);
      if (s != null) {
        return s;
      }
    }    
    return value.getText();
  }

  private String display(DataType value) {
    switch (value.fhirType()) {
    case "Coding" : return displayCoding((Coding) value);
    case "CodeableConcept" : return displayCodeableConcept((CodeableConcept) value);
    }
    return value.fhirType();
  }
  
  private boolean matchesUsage(List<Element> items, DataType value) {
    for (Element item : items) {
      if (matchesUsage(item, value)) {
        return true;
      }
    }
    return false;
  }



  private String display(List<Element> items) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (Element item : items) {
      display(b, item);
    }
    return b.toString();
  }

  private void display(CommaSeparatedStringBuilder b, Element item) {
    if (item.isPrimitive()) {
      b.append(item.primitiveValue());
    } else if (item.fhirType().equals("CodeableConcept")) {
      for (Element c : item.getChildren("coding")) {
        b.append(c.getNamedChildValue("code"));
      }
    } else {
      b.append(item.toString());
    }
      
  }

  private boolean matchesUsage(Element item, DataType value) {
    switch (value.fhirType()) {
    case "CodeableConcept": return matchesUsageCodeableConcept(item, (CodeableConcept) value);
    case "Quantity": return false;
    case "Range": return false;
    case "Reference": return false;
    default: return false;
    }
  }

  private boolean matchesUsageCodeableConcept(Element item, CodeableConcept value) {
    switch (item.fhirType()) {
    case "CodeableConcept": return matchesUsageCodeableConceptCodeableConcept(item, value);
    case "Coding": return matchesUsageCodeableConceptCoding(item, value);
    default: return false;
    }
  }

  private boolean matchesUsageCodeableConceptCoding(Element item, CodeableConcept value) {
    String system = item.getNamedChildValue("system");
    String version = item.getNamedChildValue("version");
    String code = item.getNamedChildValue("code");
    // any of the codings of the usage context can be the one
    for (Coding c : value.getCodingList()) {
      if (system == null || !system.equals(c.getSystem())) {
        continue;
      }
      if (code == null || !code.equals(c.getCode())) {
        continue;
      }
      if (c.hasVersion() && (version == null || !version.equals(c.getVersion()))) {
        continue;
      }
      return true;
    }
    return false;
  }

  private boolean matchesUsageCodeableConceptCodeableConcept(Element item, CodeableConcept value) {
    for (Element code : item.getChildren("coding")) {
      if (matchesUsageCodeableConceptCoding(code, value)) {
        return true;
      }
    }
    return false;    
  }

  private List<Element> findDataValue(Element resource, String code) {
    List<Element> items = new ArrayList<Element>();
    if (resource != null) {
      findDataValues(items, resource, resource, code);
    }
    return items;
  }

  /** the path of an element counted from the resource it is in (Observation.category[0]), whatever that resource is in */
  private String pathInResource(Element resource, Element element) {
    String rp = resource.getPath();
    String ep = element.getPath();
    if (rp == null || ep == null || !ep.startsWith(rp)) {
      return null;
    }
    return resource.fhirType() + ep.substring(rp.length());
  }

  private void findDataValues(List<Element> items, Element resource, Element element, String path) {
    String ep = pathInResource(resource, element);
    if (ep == null || path == null) {
      return;
    }
    if (pathMatches(ep, path)) {
      items.add(element);
    } else if (element.hasChildren() && pathIsUnder(ep, path)) {
      for (Element child : element.getChildList()) {
        findDataValues(items, resource, child, path);
      }
    }    
  }

  /** whether the path spec leads through the element with this path: each segment of the path matches, as far as it goes */
  private boolean pathIsUnder(String actualPath, String pathSpec) {
    String[] ap = Utilities.simpleSplit(actualPath, ".");
    String[] ps = Utilities.simpleSplit(pathSpec, ".");
    if (ap.length >= ps.length) {
      return false;
    }
    for (int i = 0; i < ap.length; i++) {
      if (!pathSegmentMatches(ap[i], ps[i])) {
        return false;
      }
    }
    return true;
  }

  private boolean pathMatches(String actualPath, String pathSpec) {
    String[] ap = actualPath.split("\\.");
    String[] ps = pathSpec.split("\\.");
    if (ap.length != ps.length) {
      return false;
    }
    for (int i = 0; i < ap.length; i++) {
      if (!pathSegmentMatches(ap[i], ps[i])) {
        return false;
      }
    }
    return true;
  }

  private boolean pathSegmentMatches(String ap, String ps) {
    if (ps.contains("[")) {
      return ap.equals(ps);
    } else {
      if (ap.contains("[")) {
        ap = ap.substring(0, ap.indexOf("["));
      }
      return ap.equals(ps);
    } 
  }

  /**
   * What the policy advisor wants checked for one part of a binding: the binding itself, its max value set, or one
   * of its additional bindings (or, with no value set, for coded content that is checked without a binding)
   */
  private EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> codedPolicy(ValidationFrame frame, NodeStack stack, ElementDefinition definition, StructureDefinition profile,
      BindingKind kind, IValidationPolicyAdvisor.AdditionalBindingPurpose purpose, ValueSet valueset, List<String> systems) {
    if (definition == null || stack.isNoAdvice()) {
      // the advisor is always told which element it is being asked about. Where that isn't known, everything is checked.
      // And everything is checked in a test that an expression asked for (conformsTo())
      return EnumSet.allOf(IValidationPolicyAdvisor.CodedContentValidationAction.class);
    }
    // an additional binding is one that has a purpose
    return policyAdvisor.policyForCodedContent(resourceValidator(), frame, frame.getAppContext(), stack.getLiteralPath(), definition, profile, purpose != null ? BindingKind.ADDITIONAL : kind, purpose, valueset, systems);
  }

  private List<String> systemsOf(Coding c) {
    List<String> res = new ArrayList<>();
    if (c != null && c.hasSystem()) {
      res.add(c.hasVersion() ? c.getSystem() + "|" + c.getVersion() : c.getSystem());
    }
    return res;
  }

  private List<String> systemsOf(CodeableConcept cc) {
    List<String> res = new ArrayList<>();
    for (Coding c : cc.getCodingList()) {
      res.addAll(systemsOf(c));
    }
    return res;
  }

  /** the purpose of an additional binding, for the policy advisor. Null if it's not an additional binding */
  private IValidationPolicyAdvisor.AdditionalBindingPurpose purposeOf(ElementDefinitionBindingAdditionalComponent ab) {
    if (ab == null) {
      return null;
    }
    if (ab.getPurpose() == null) {
      return IValidationPolicyAdvisor.AdditionalBindingPurpose.Required;
    }
    switch (ab.getPurpose()) {
    case MAXIMUM: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Maximum;
    case MINIMUM: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Minimum;
    case EXTENSIBLE: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Extensible;
    case CANDIDATE: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Candidate;
    case CURRENT: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Current;
    case CURRENTEXTENSIBLE: return IValidationPolicyAdvisor.AdditionalBindingPurpose.CurrentExtensible;
    case BESTPRACTICE: return IValidationPolicyAdvisor.AdditionalBindingPurpose.BestPractice;
    case OPEN: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Open;
    case PREFERRED: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Preferred;
    case UI: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Ui;
    case STARTER: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Starter;
    case COMPONENT: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Component;
    default: return IValidationPolicyAdvisor.AdditionalBindingPurpose.Required;
    }
  }

  private BindingStrength convertPurposeToStrength(AdditionalBindingPurposeVS purpose) {
    switch (purpose) {
    case MAXIMUM: return BindingStrength.REQUIRED;
    case EXTENSIBLE: return BindingStrength.EXTENSIBLE;
    case PREFERRED: return BindingStrength.PREFERRED;
    case REQUIRED: return BindingStrength.REQUIRED;
    default: return null;    
    }
  }

  /**
   * An additional binding with any = true applies to the repeats of the element together: one of them has to conform
   * to it, not each of them. So it is checked once, when the first repeat is validated, against all the repeats, and
   * the other repeats are not checked against it.
   *
   * @return true if the binding is such a binding and has been dealt with here (for this repeat, there is nothing
   *    more to do); false if it is an ordinary binding, to be applied to this element on its own
   */
  private boolean handledAsAnyBinding(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, NodeStack stack,
      StructureDefinition profile, ElementDefinitionBindingAdditionalComponent ab, String usageNote) {
    if (!ab.hasAny() || !ab.getAny() || stack.getParent() == null || stack.getParent().getElement() == null) {
      return false;
    }
    List<Element> repeats = stack.getParent().getElement().getChildrenByName(element.getName());
    if (repeats.size() < 2) {
      return false; // one repeat: it has to conform, as for any binding
    }
    if (repeats.get(0) != element) {
      return true; // done with the first repeat
    }
    ValidationFrame frame = valContext.getFrame();
    BindingStrength strength = convertPurposeToStrength(ab.getPurpose());
    ValueSet valueset = resolveBindingReference(frame, profile, ab.getValueSet(), ab.getValueSetElement(), profile.getUrl(), profile);
    if (valueset == null || frame.getSettings().isNoTerminologyChecks()) {
      return false; // reported (or not checked) as for any binding
    }
    for (Element repeat : repeats) {
      ValidationResult vr;
      try {
        if ("CodeableConcept".equals(repeat.fhirType())) {
          vr = checkCodeOnServer(frame, stack, valueset, ObjectConverter.readAsCodeableConcept(repeat), profile);
        } else if ("Coding".equals(repeat.fhirType())) {
          vr = checkCodeOnServer(frame, stack, valueset, ObjectConverter.readAsCoding(repeat), profile);
        } else if (repeat.isPrimitive() && repeat.primitiveValue() != null) {
          vr = checkCodeOnServer(frame, stack, valueset, repeat.primitiveValue(), frame.getTxOptions());
        } else {
          return false; // not something that is checked this way
        }
      } catch (Exception e) {
        return false; // it couldn't be checked: leave it to the ordinary check of each repeat, which reports why
      }
      if (vr == null || vr.isOk()) {
        return true; // one of them conforms (or there is no answer)
      }
      if (vr.isNoService() || vr.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED || (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure())) {
        return true; // whether this one conforms isn't known, so it can't be said that none does
      }
    }
    String name = path.contains("[") && path.endsWith("]") ? path.substring(0, path.lastIndexOf("[")) : path;
    String ref = describeReference(ab.getValueSet(), valueset, BindingContext.ADDITIONAL, usageNote);
    if (strength == BindingStrength.REQUIRED) {
      rule(frame, errors, "2026-12-31", IssueType.CODEINVALID, element.line(), element.col(), name, false, I18nConstants.TERMINOLOGY_TX_ANY_NONE_REQUIRED, repeats.size(), name, ref);
    } else if (strength == BindingStrength.EXTENSIBLE) {
      if (!frame.getSettings().isNoExtensibleWarnings()) {
        warning(frame, errors, "2026-12-31", IssueType.CODEINVALID, element.line(), element.col(), name, false, I18nConstants.TERMINOLOGY_TX_ANY_NONE_EXTENSIBLE, repeats.size(), name, ref);
      }
    } else {
      hint(frame, errors, "2026-12-31", IssueType.CODEINVALID, element.line(), element.col(), name, false, I18nConstants.TERMINOLOGY_TX_ANY_NONE_PREFERRED, repeats.size(), name, ref);
    }
    return true;
  }

  private boolean isTestableBinding(ElementDefinitionBindingAdditionalComponent ab) {
    return ab.hasValueSet() && convertPurposeToStrength(ab.getPurpose()) != null;
  }

  private boolean validateBindingCodeableConcept(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition definition, NodeStack stack, BooleanHolder bh, boolean checkDisp, BooleanHolder checked,
      CodeableConcept cc, UriType vsRef, ValueSet valueset, BindingStrength strength, Extension maxVS, boolean base, String usageNote, ElementDefinition elementDefn, ElementDefinitionBindingAdditionalComponent ab) throws CheckCodeOnServerException {
    if (valueset == null) {
      // there's nothing to ask the policy advisor about: the missing value set is reported
      return validateBindingCodeableConceptInner(valContext, errors, path, element, profile, definition, stack, bh, checkDisp, checked, cc, vsRef, valueset, strength, maxVS, base, usageNote);
    }
    ValidationFrame frame = valContext.getFrame();
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, elementDefn, profile, BindingKind.PRIMARY, purposeOf(ab), valueset, systemsOf(cc));
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    ElementDefinition savedDefn = frame.getCodedDefinition();
    frame.setCodedPolicy(policy);
    frame.setCodedDefinition(elementDefn);
    try {
      if (policy.isEmpty()) {
        // the binding is not checked, so it's not known whether the content is in it. The max value set is a
        // required binding in its own right (the policy advisor is asked about it separately), so it is checked
        if (maxVS != null && strength != BindingStrength.REQUIRED) {
          bh.see(checkMaxValueSet(frame, errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
        }
        return checkDisp;
      }
      return validateBindingCodeableConceptInner(valContext, errors, path, element, profile, definition, stack, bh, checkDisp, checked, cc, vsRef, valueset, strength, maxVS, base, usageNote);
    } finally {
      frame.setCodedPolicy(saved);
      frame.setCodedDefinition(savedDefn);
    }
  }

  private boolean validateBindingCodeableConceptInner(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition definition, NodeStack stack, BooleanHolder bh, boolean checkDisp, BooleanHolder checked,
      CodeableConcept cc, UriType vsRef, ValueSet valueset, BindingStrength strength, Extension maxVS, boolean base, String usageNote) throws CheckCodeOnServerException {
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(vsRef.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(vsRef));
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(vsRef.primitiveValue()))) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(vsRef.primitiveValue()));
      } else {
        bh.fail();
      }
    } else {
      BindingContext bc = base ? BindingContext.BASE : BindingContext.ADDITIONAL;
      if (!cc.hasCoding()) {
        if (strength == BindingStrength.REQUIRED)
          bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CODE_VALUESET, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote)));
        else if (strength == BindingStrength.EXTENSIBLE) {
          if (maxVS != null)
            bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CODE_VALUESETMAX, describeReference(ExtensionUtilities.readStringFromExtension(maxVS)), valueset.getVersionedUrl()));
          else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings()) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CODE_VALUESET_EXT, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote));
          }
        }
      } else {
        long t = System.nanoTime();

        // Check whether the codes are appropriate for the type of binding we have
        boolean bindingsOk = true;
        // an example binding is not checked, but a maximum value set on it is a required binding all the same
        if (strength == BindingStrength.EXAMPLE && maxVS != null) {
          bh.see(checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
        }
        if (strength != BindingStrength.EXAMPLE) {
          if (strength == BindingStrength.REQUIRED) {
            removeTrackedMessagesForLocation(valContext.getFrame(), errors, element, path);
          }
          boolean atLeastOneSystemIsSupported = false;
          for (Coding nextCoding : cc.getCodingList()) {
            String nextSystem = nextCoding.getSystem();
            if (isNotBlank(nextSystem) && context.getTxSupportInfo(nextSystem, nextCoding.getVersion()).isSupported()) {
              atLeastOneSystemIsSupported = true;
              break;
            }
          }

          if (!atLeastOneSystemIsSupported && strength == BindingStrength.EXAMPLE) {
            // ignore this since we can't validate but it doesn't matter..
          } else {
            checked.set(true);
            ValidationResult vr = checkCodeOnServer(valContext.getFrame(), stack, valueset, cc, profile);
            noteCheckedByBinding(valContext.getFrame(), element, vr, strength);
            bh.see(calculateSeverityForTxIssuesAndUpdateErrors(valContext.getFrame(), errors, vr, element, path, false, vsRef.primitiveValue(), strength));
            if (!vr.isOk()) {
              bindingsOk = false;
              if (vr.getErrorClass() != null && vr.getErrorClass() == TerminologyServiceErrorClass.NOSERVICE) { 
                if (strength == BindingStrength.REQUIRED || (strength == BindingStrength.EXTENSIBLE && maxVS != null)) {
                  txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOSVC_BOUND_REQ, describeReference(vsRef.primitiveValue()));
                } else if (strength == BindingStrength.EXTENSIBLE) {
                  txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOSVC_BOUND_EXT, describeReference(vsRef.primitiveValue()));
                }
              } else if (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure()) {
                if (strength == BindingStrength.REQUIRED)
                  txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_1_CC, describeReference(vsRef.primitiveValue()), vr.getErrorClass().toString());
                else if (strength == BindingStrength.EXTENSIBLE) {
                  if (maxVS != null)
                    bh.see(checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
                  else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings())
                    txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_2_CC, describeReference(vsRef.primitiveValue()), vr.getErrorClass().toString());
                } else if (strength == BindingStrength.PREFERRED) {
                  // the maximum value set is a required binding on top of this one, whatever its strength
                  if (maxVS != null) {
                    bh.see(checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
                  }
                  if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
                    txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_3_CC, describeReference(vsRef.primitiveValue()), vr.getErrorClass().toString());
                  }
                }
              } else if (vr.getErrorClass() != null && vr.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
                // we've already handled the warnings / errors about this, and set the status correctly. We don't need to do anything more?
              } else if (vr.getErrorClass() != TerminologyServiceErrorClass.SERVER_ERROR) { // (should have?) already handled server error
                if (strength == BindingStrength.REQUIRED) {
                  bh.see(txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_1_CC, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), ccSummary(cc)));
                } else if (strength == BindingStrength.EXTENSIBLE) {
                  if (maxVS != null)
                    bh.see(checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
                  if (!valContext.getFrame().getSettings().isNoExtensibleWarnings())
                    txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_2_CC, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), ccSummary(cc));
                } else if (strength == BindingStrength.PREFERRED) {
                  // the maximum value set is a required binding on top of this one, whatever its strength
                  if (maxVS != null) {
                    bh.see(checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(maxVS), cc, stack));
                  }
                  if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
                    txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_3_CC, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), ccSummary(cc));
                  }
                }
              }
            } else if (vr.getMessage() != null) {
              if (vr.getTrimmedMessage() != null) {
                if (vr.getSeverity() == IssueSeverity.INFORMATION) {
                  txHint(valContext.getFrame(), errors, "2023-07-03", vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
                } else {
                  checkDisp = false;
                  txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getTrimmedMessage());
                }
              }
            } else {
              if (strength == BindingStrength.EXTENSIBLE) {
                removeTrackedMessagesForLocation(valContext.getFrame(), errors, element, path);
              }
              checkDisp = false;
            }
          }
          // Then, for any codes that are in code systems we are able
          // to validate, we'll validate that the codes actually exist
          if (bindingsOk && false) {
            for (Coding nextCoding : cc.getCodingList()) {
              bh.see(checkBindings(valContext.getFrame(), errors, path, element, stack, valueset, nextCoding, profile));
            }
          }
          valContext.getFrame().getTimeTracker().tx(t, "vc "+cc.toString());
        }
      }
    }
    return checkDisp;
  }

  // We don't want to create issues about preferred bindings from the base spec, only from derived profiles
  private boolean isBaseBinding(StructureDefinition profile, ElementDefinition definition) {
    if (definition == null) {
      // this means it's an additional binding, and the base spec never puts preferred bindings in additional bindings
      return false;
    }
    String basePath = definition.getPath();
    String baseType = basePath.contains(".") ? basePath.substring(0, basePath.indexOf(".")) : basePath;
    StructureDefinition baseProfile = context.fetchResource(StructureDefinition.class, baseType, VersionResolutionRules.PACKAGE);
    if (baseProfile == null) {
      return false;
    }
    ElementDefinition base = baseProfile.getSnapshot().getElementByPath(basePath);
    return isBaseBinding(base, definition, profile);
  }

  private boolean isBaseBinding(ElementDefinition base, ElementDefinition definition, StructureDefinition profile) {
    if (base == null || !base.hasBinding()) {
      return false;
    }
    ElementDefinitionBindingComponent baseBinding = base.getBinding();
    ElementDefinitionBindingComponent definitionBinding = definition.getBinding();
    if (baseBinding.getStrength() != definitionBinding.getStrength()) {
      return false;
    }
    ValueSet baseVS = context.fetchResource(ValueSet.class, baseBinding.getValueSet(), VersionResolutionRules.PACKAGE);
    ValueSet defnVS = context.fetchResource(ValueSet.class, definitionBinding.getValueSet(), VersionResolutionRules.PACKAGE, null, profile);
    if (baseVS == null || defnVS == null) {
      return false;
    } else {
      return baseVS.getVUrl().equals(defnVS.getVUrl());
    }
  }

  /**
   * For each issue in the validationResult, determine first if it should be ignored, and if not, calculate its severity
   * and add it to the errors list.
   *
   * @param errors a list of validation messages that are errors
   * @param validationResult the validation result containing terminology issues to be evaluated
   * @param element the element being validated
   * @param path the path of the element being validated
   * @param ignoreCantInfer if true, the element will be ignored
   * @param vsurl the value set url
   * @param bindingStrength the binding strength of the code/codeable concept
   * @return true if no errors were added to the errors list, false otherwise
   */
  private boolean calculateSeverityForTxIssuesAndUpdateErrors(ValidationFrame frame, List<ValidationMessage> errors, ValidationResult validationResult, Element element, String path, boolean ignoreCantInfer, String vsurl, BindingStrength bindingStrength) {
    if (validationResult == null) {
      return true;
    }
    boolean noErrorsFound = true;
    for (OperationOutcomeIssueComponent issue : validationResult.getIssues()) {
      if (!isIgnoredTxIssueType(frame, issue, ignoreCantInfer) && !notCheckedForCodedContent(frame, issue)) {
        OperationOutcomeIssueComponent issueWithCalculatedSeverity = getTxIssueWithCalculatedSeverity(frame, issue, bindingStrength, vsurl, validationResult.getUnknownSystems());
        var validationMessage = buildValidationMessage(validationResult.getTxLink(), validationResult.getDiagnostics(), element.line(), element.col(), path, issueWithCalculatedSeverity);
        if (!isSuppressedValidationMessage(validationMessage.getLocation(), validationMessage.getMessageId()) && !hasMessage(errors, validationMessage)) {
          noteContext(frame, validationMessage);
          errors.add(validationMessage);
          if (validationMessage.isError()) {
            noErrorsFound = false;
          }
        }
      }
    }
    return noErrorsFound;
  }

  /**
   * Check if the issueComponent should not be included when evaluating if terminology issues contain errors.
   * <p/>
   * The following tx-issue-types are ignored:
   * <ul>
   * <li>not-in-vs</li>
   * <li>this-code-not-in-vs</li>
   * <li>cannot-infer</li>
   * </ul>
   * Note that cannot-infer is only ignored if ignoreCantInfer is true.
   *
   * @param issueComponent the issue
   * @param ignoreCantInfer if true, ignore
   * @return true if the issue should be ignored when evaluating if terminology issues contain errors, false otherwise
   */
  private boolean isIgnoredTxIssueType(ValidationFrame frame, OperationOutcomeIssueComponent issueComponent, boolean ignoreCantInfer) {
    if (issueComponent.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-in-vs")) {
      return true;
    }
    if (issueComponent.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "this-code-not-in-vs")) {
      return true;
    }
    if (issueComponent.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "cannot-infer") && ignoreCantInfer) {
        return true;
    }
    if (!frame.getSettings().isForPublication() && "MSG_EXPERIMENTAL".equals(ExtensionUtilities.readStringExtension(issueComponent, ExtensionDefinitions.EXT_ISSUE_MSG_ID))) {
      return true;
    }
    return false;
  }

  /**
   * Derive a new issue from the passed issueComponent with appropriate severity.
   * <p/>
   * If the issueComponent has a tx-issue-type of "not-found", the returned value will have an appropriate severity
   * based on bindingStrength. The issueComponent text will also be updated to include the reason for error level
   * severity.
   * <p/>
   * If the issueComponent has a tx-issue-type of "invalid-display" the returned value will have an appropriate severity
   * based on displayWarningMode.
   * <p/>
   * All other issues will be returned unchanged.
   * @param issueComponent the issue component
   * @param bindingStrength the binding strength of the code/codeable concept
   * @return the new issue component with appropriate severity
   */
  /**
   * Whether a not-found issue is about a code system of HL7: one that the terminology service should know, so that
   * not finding it is an error for a required binding. Only the code system counts. The message may name the value
   * set too, and the value sets of HL7 include code systems that aren't HL7's (ISO 4217 for currencies, say).
   *
   * @param text the message of the issue
   * @param vsurl the value set of the binding, if there is one
   * @param unknownSystems the code systems (with or without a version) that the terminology service said it doesn't know
   */
  private boolean namesHL7CodeSystem(String text, String vsurl, Set<String> unknownSystems) {
    if (text == null) {
      return false;
    }
    // the code systems that are not known, if the message names one of them
    boolean named = false;
    if (unknownSystems != null) {
      for (String us : unknownSystems) {
        String system = us.contains("|") ? us.substring(0, us.indexOf("|")) : us;
        if (!system.isEmpty() && text.contains(system)) {
          named = true;
          if (isHL7Url(system)) {
            return true;
          }
        }
      }
    }
    if (named) {
      return false;
    }
    // otherwise, what the message names, other than the value set
    if (vsurl != null) {
      String vs = vsurl.contains("|") ? vsurl.substring(0, vsurl.indexOf("|")) : vsurl;
      if (!vs.isEmpty()) {
        text = text.replace(vs, "");
      }
    }
    return isHL7Url(text);
  }

  private boolean isHL7Url(String text) {
    return text.contains("http://hl7.org/fhir") || text.contains("http://terminology.hl7.org");
  }

  private OperationOutcomeIssueComponent getTxIssueWithCalculatedSeverity(ValidationFrame frame, OperationOutcomeIssueComponent issueComponent, BindingStrength bindingStrength, String vsurl, Set<String> unknownSystems) {
    OperationOutcomeIssueComponent newIssueComponent = issueComponent.copy(Base.COPY_NOTHING);
    if (newIssueComponent.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-found")) {
      // a code system that is known, but has no codes here, is not one that should have been found: whose it is
      // doesn't matter
      String issueId = issueComponent.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID);
      boolean isHL7 = !I18nConstants.UNKNOWN_CODESYSTEM_NO_CONTENT.equals(issueId) && !I18nConstants.UNKNOWN_CODESYSTEM_NEEDS_SERVER.equals(issueId)
        && namesHL7CodeSystem(issueComponent.getDetails().getText(), vsurl, unknownSystems);
      org.hl7.fhir.model.core.OperationOutcome.IssueSeverity notFoundLevel = null;
      String notFoundNote = null;
      if (bindingStrength == null) {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING;
        notFoundNote = null; // "binding=null";
      } else if (bindingStrength == BindingStrength.REQUIRED && isHL7) {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR;
        notFoundNote = "error because this is a required binding to an HL7 code system";
      } else if (bindingStrength == BindingStrength.REQUIRED && frame.getSettings().isUnknownCodeSystemsCauseErrors()) {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR;
        notFoundNote = "error because this is a required binding";
      } else if (bindingStrength == BindingStrength.REQUIRED) {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING;
        notFoundNote = null; // "binding=required";
      } else if (bindingStrength == BindingStrength.EXTENSIBLE) {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING;
        notFoundNote = null; // "binding=extensible";
      } else {
        notFoundLevel = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING;
        notFoundNote = null; // "binding="+bs.toCode();
      }
      // -unknown-codesystems-cause-errors makes it an error whatever severity the terminology service gave it (#2629)
      boolean raise = bindingStrength == BindingStrength.REQUIRED && frame.getSettings().isUnknownCodeSystemsCauseErrors() && notFoundLevel == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR;
      if (notFoundLevel != null && (newIssueComponent.getSeverity().isHigherThan(notFoundLevel) || (raise && newIssueComponent.getSeverity() != notFoundLevel))) { // && (vsurl != null && i.getDetails().getText().contains(vsurl))) {
        newIssueComponent.setSeverity(notFoundLevel);
        if (notFoundNote != null) {
          newIssueComponent.getDetails().setText(newIssueComponent.getDetails().getText() + " (" + notFoundNote + ")");
        }
      }
    }
    if (newIssueComponent.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "invalid-display") && frame.getSettings().isDisplayWarningMode() && newIssueComponent.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR) {
      newIssueComponent.setSeverity(org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING);
    }
    return newIssueComponent;
  }

  private boolean checkBindings(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, NodeStack stack, ValueSet valueset, Coding nextCoding, StructureDefinition profile) {
    boolean ok = true;
    if (isNotBlank(nextCoding.getCode()) && isNotBlank(nextCoding.getSystem()) && context.getTxSupportInfo(nextCoding.getSystem(), nextCoding.getVersion()).isSupported()) {
      ValidationResult vr = checkCodeOnServer(frame, stack, valueset, nextCoding, profile);
      ok = calculateSeverityForTxIssuesAndUpdateErrors(frame, errors, vr, element, path, false, null, null) && ok;

      if (vr.getSeverity() != null && !vr.messageIsInIssues()) {
        if (vr.getSeverity() == IssueSeverity.INFORMATION) {
          txHint(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
        } else if (vr.getSeverity() == IssueSeverity.WARNING) {
          txWarning(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
        } else {
          ok = txRule(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage()) && ok;
        }
      }
    }
    return ok;
  }


  private boolean checkCDACodeableConcept(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition theElementCntext, NodeStack stack, StructureDefinition logical) {
    BooleanHolder ok = new BooleanHolder(true);
    if (!valContext.getFrame().getSettings().isNoTerminologyChecks() && theElementCntext != null && theElementCntext.hasBinding()) {
      try {
        CodeableConcept cc = new CodeableConcept();
        ok.see(convertCDACodeToCodeableConcept(valContext.getFrame(), errors, path, element, logical, cc));
        if (cc.hasText() && cc.hasCoding()) {
          for (Coding c : cc.getCodingList()) {
            recordCodeTextCombo(valContext.getFrame(), stack, theElementCntext.getBase().getPath(), c, cc.getText());
          }
        }
        ElementDefinitionBindingComponent binding = theElementCntext.getBinding();
        if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, binding != null, I18nConstants.TERMINOLOGY_TX_BINDING_MISSING, path)) {
          if (binding.hasValueSet()) {
            String vsRef = binding.getValueSet();
            ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, binding.getValueSetElement(), profile.getUrl(), profile);
            BindingStrength strength = binding.getStrength();
            Extension vsMax = ExtensionUtilities.getExtension(binding, ExtensionDefinitions.EXT_MAX_VALUESET); // the first, if the profile has more than one (getExtensionByUrl would throw)
            
            validateBindingCodeableConcept(valContext, errors, path, element, profile, theElementCntext, stack, ok, false, new BooleanHolder(), cc, binding.getValueSetElement(), valueset, strength, vsMax, true, null, theElementCntext, null);

            // special case: if the logical model has both CodeableConcept and Coding mappings, we'll also check the first coding.
            if (getMapping("http://hl7.org/fhir/terminology-pattern", logical, logical.getSnapshot().getElementFirstRep()).contains("Coding")) {
              ok.see(checkTerminologyCoding(valContext, errors, path, element, profile, theElementCntext, true, true, stack, logical));
            }
//          } else if (binding.hasValueSet()) {
//            hint(errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_CANTCHECK);
          } else if (!valContext.getFrame().getSettings().isNoBindingMsgSuppressed()) {
            hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSOURCE, path, profile);
          }
          for (ElementDefinitionBindingAdditionalComponent ab : binding.getAdditionalList()) {
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
            if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.AdditionalBindings) && isTestableBinding(ab) && isInScope(valContext.getFrame(), errors, path, element, ab, profile, stack, b) && !handledAsAnyBinding(valContext, errors, path, element, stack, profile, ab, b.toString())) {
              String vsRef = ab.getValueSet();
              ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, ab.getValueSetElement(), profile.getUrl(), profile);
              BindingStrength strength = convertPurposeToStrength(ab.getPurpose());
              validateBindingCodeableConcept(valContext, errors, path, element, profile, null, stack, ok, false, new BooleanHolder(), cc, ab.getValueSetElement(), valueset, strength, null, false, b.toString(), theElementCntext, ab);
            }
          }
        }
      } catch (CheckCodeOnServerException e) {
        if (STACK_TRACE) e.getCause().printStackTrace();
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT, e.getCause().getMessage());
      }
    }
    return ok.ok();
  }

  private boolean checkTerminologyCoding(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition theElementCntext, boolean inCodeableConcept, boolean checkDisplay, NodeStack stack, StructureDefinition logical) {
    boolean ok = false;
    Coding c = convertToCoding(element, logical);
    String code = c.getCode();
    String system = c.getSystem();
    String display = c.getDisplay();
    String version = c.getVersion();
    ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, system == null || isCodeSystemReferenceValid(system), I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE) && ok;

    if (system != null && code != null && !valContext.getFrame().getSettings().isNoTerminologyChecks()) {
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, !isValueSet(system), I18nConstants.TERMINOLOGY_TX_SYSTEM_VALUESET2, system) && ok;
      try {
        if (checkCode(valContext.getFrame(), errors, element, path, code, system, version, display, checkDisplay, stack, theElementCntext, profile)) {
          if (theElementCntext != null && theElementCntext.hasBinding()) {
            ElementDefinitionBindingComponent binding = theElementCntext.getBinding();
            if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, binding != null, I18nConstants.TERMINOLOGY_TX_BINDING_MISSING2, path)) {
              if (binding.hasValueSet()) {
                String vsRef = binding.getValueSet();
                ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, binding.getValueSetElement(), profile.getUrl(), profile);
                BindingStrength strength = binding.getStrength();
                Extension vsMax = ExtensionUtilities.getExtension(binding, ExtensionDefinitions.EXT_MAX_VALUESET); // the first, if the profile has more than one (getExtensionByUrl would throw)
                
                ok = validateBindingTerminologyCoding(valContext, errors, path, element, profile, theElementCntext, stack, ok, c, code, system, display, binding.getValueSetElement(), valueset, strength, vsMax, true, null, theElementCntext, null);
              } else if (binding.hasValueSet()) {
                hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_CANTCHECK);
              } else if (!inCodeableConcept && !valContext.getFrame().getSettings().isNoBindingMsgSuppressed()) {
                hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSOURCE, path, profile);
              }
              for (ElementDefinitionBindingAdditionalComponent ab : binding.getAdditionalList()) {
                CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
                if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.AdditionalBindings) && isTestableBinding(ab) && isInScope(valContext.getFrame(), errors, path, element, ab, profile, stack, b) && !handledAsAnyBinding(valContext, errors, path, element, stack, profile, ab, b.toString())) {
                  String vsRef = ab.getValueSet();
                  ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, ab.getValueSetElement(), profile.getUrl(), profile);
                  BindingStrength strength = convertPurposeToStrength(ab.getPurpose());
                  ok = validateBindingTerminologyCoding(valContext, errors, path, element, profile, null, stack, ok, c, code, system, display, ab.getValueSetElement(), valueset, strength, null, true, b.toString(), theElementCntext, ab) && ok;
                }
              }
            }
          }
        } else {
          ok = false;
        }
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODING2, e.getMessage(), e.toString());
        ok = false;
      }
    }
    return ok;
  }

  private boolean validateBindingTerminologyCoding(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element,
      StructureDefinition profile, ElementDefinition definition, NodeStack stack, boolean ok, Coding c, String code, String system, String display,
      UriType vsRef, ValueSet valueset, BindingStrength strength, Extension vsMax, boolean base, String usageNote, ElementDefinition elementDefn, ElementDefinitionBindingAdditionalComponent ab) {
    if (valueset == null) {
      // there's nothing to ask the policy advisor about: the missing value set is reported
      return validateBindingTerminologyCodingInner(valContext, errors, path, element, profile, definition, stack, ok, c, code, system, display, vsRef, valueset, strength, vsMax, base, usageNote);
    }
    ValidationFrame frame = valContext.getFrame();
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, elementDefn, profile, BindingKind.PRIMARY, purposeOf(ab), valueset, systemsOf(c));
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    ElementDefinition savedDefn = frame.getCodedDefinition();
    frame.setCodedPolicy(policy);
    frame.setCodedDefinition(elementDefn);
    try {
      if (policy.isEmpty()) {
        // the binding is not checked, so it's not known whether the content is in it. The max value set is a
        // required binding in its own right (the policy advisor is asked about it separately), so it is checked
        if (vsMax != null && strength != BindingStrength.REQUIRED) {
          ok = checkMaxValueSet(frame, errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
        }
        return ok;
      }
      return validateBindingTerminologyCodingInner(valContext, errors, path, element, profile, definition, stack, ok, c, code, system, display, vsRef, valueset, strength, vsMax, base, usageNote);
    } finally {
      frame.setCodedPolicy(saved);
      frame.setCodedDefinition(savedDefn);
    }
  }

  private boolean validateBindingTerminologyCodingInner(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element,
      StructureDefinition profile, ElementDefinition definition, NodeStack stack, boolean ok, Coding c, String code, String system, String display,
      UriType vsRef, ValueSet valueset, BindingStrength strength, Extension vsMax, boolean base, String usageNote) {
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(vsRef.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(vsRef));
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(vsRef.primitiveValue()))) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(vsRef.primitiveValue()));
      } else {
        ok = false;
      }
    } else {
      BindingContext bc = base ? BindingContext.BASE : BindingContext.ADDITIONAL;
      try {
        long t = System.nanoTime();
        ValidationResult vr = null;
        // an example binding is not checked, but a maximum value set on it is a required binding all the same
        if (strength == BindingStrength.EXAMPLE && vsMax != null) {
          ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
        }
        if (strength != BindingStrength.EXAMPLE) {
          vr = checkCodeOnServer(valContext.getFrame(), stack, valueset, c, profile);
        }
        if (strength == BindingStrength.REQUIRED) {
          removeTrackedMessagesForLocation(valContext.getFrame(), errors, element, path);
        }
        ok = calculateSeverityForTxIssuesAndUpdateErrors(valContext.getFrame(), errors, vr, element, path, false, vsRef.primitiveValue(), strength) && ok;
        valContext.getFrame().getTimeTracker().tx(t, "vc "+system+"#"+code+" '"+display+"'");
        if (vr != null && !vr.isOk()) {
          if (vr.isNoService())
            txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSERVER, codeSummary(system, code));
          else if (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure()) {
            if (strength == BindingStrength.REQUIRED)
              txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_4a, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), vr.getMessage(), codeSummary(system, code));
            else if (strength == BindingStrength.EXTENSIBLE) {
              if (vsMax != null)
                checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack);
              else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings())
                txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_5, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote));
            } else if (strength == BindingStrength.PREFERRED) {
              // the maximum value set is a required binding on top of this one, whatever its strength
              if (vsMax != null) {
                ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
              }
              if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
                txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_6, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote));
              }
            }
          } else if (strength == BindingStrength.REQUIRED)
            ok= txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_4, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), (vr.getMessage() != null ? " (error message = " + vr.getMessage() + ")" : ""), codeSummary(system, code)) && ok;
          else if (strength == BindingStrength.EXTENSIBLE) {
            if (vsMax != null)
              ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
            else
              txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_5, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), (vr.getMessage() != null ? " (error message = " + vr.getMessage() + ")" : ""), codeSummary(system, code));
          } else if (strength == BindingStrength.PREFERRED) {
            // the maximum value set is a required binding on top of this one, whatever its strength
            if (vsMax != null) {
              ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
            }
            if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
              txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_6, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), (vr.getMessage() != null ? " (error message = " + vr.getMessage() + ")" : ""), codeSummary(system, code));
            }
          }
        } else if (vr != null && vr.getMessage() != null){
          if (vr.getSeverity() == IssueSeverity.INFORMATION) {
            txHint(valContext.getFrame(), errors, "2023-07-04", vr.getTxLink(), vr.getDiagnostics(), IssueType.INFORMATIONAL, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_HINT, code, vr.getMessage());
          } else {
            txWarning(valContext.getFrame(), errors, "2023-07-04", vr.getTxLink(), vr.getDiagnostics(), IssueType.INFORMATIONAL, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_WARNING, code, vr.getMessage());
          }
        }
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODING1, e.getMessage());
      }
    }
    return ok;
  }

  private boolean convertCDACodeToCodeableConcept(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition logical, CodeableConcept cc) {
    boolean ok = true;
    cc.setText(element.getNamedChildValue("originalText", false));
    if (element.hasChild("nullFlavor", false)) {
      cc.addExtension("http://hl7.org/fhir/StructureDefinition/iso21090-nullFlavor", new CodeType(element.getNamedChildValue("nullFlavor", false)));
    }
    if (element.hasChild("code", false) || element.hasChild("codeSystem", false)) {
      Coding c = cc.addCoding();
      
      String oid = element.getNamedChildValue("codeSystem", false);
      if (oid != null) {
        c.setSystem("urn:oid:"+oid);
        IOIDServices oidservices = context.oidServices();
        if (hint(frame, errors, "2025-09-28", IssueType.CODEINVALID, element.line(), element.col(), path, context.oidServices() != null, I18nConstants.TERMINOLOGY_TX_NO_OID_SERVICES, oid)) {
          IOIDServices.OIDSummary urls = context.oidServices().urlsForOid(oid, "CodeSystem");
          if (urls.urlCount() == 1) {
            c.setSystem(urls.getUrl());
          } else if (urls.urlCount() == 0) {
            warning(frame, errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_UNKNOWN_OID, oid);
          } else {
            String prefUrl = urls.chooseBestUrl();
            if (prefUrl == null) {
              rule(frame, errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_OID_MULTIPLE_MATCHES, oid, urls.describe());
              ok = false;
            } else {
              c.setSystem(prefUrl);
              warning(frame, errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_OID_MULTIPLE_MATCHES_CHOSEN, oid, prefUrl, urls.describe());
            }
          }
        }
      } else {
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_NO_CODE); 
      }
      
      c.setCode(element.getNamedChildValue("code", false));
      c.setVersion(element.getNamedChildValue("codeSystemVersion", false));
      c.setDisplay(element.getNamedChildValue("displayName", false));
    }
    // todo: translations
    return ok;
  }

  private Coding convertToCoding(Element element, StructureDefinition logical) {
    Coding res = new Coding();
    for (ElementDefinition ed : logical.getSnapshot().getElementList()) {
      if (Utilities.charCount(ed.getPath(), '.') == 1) {
        List<String> maps = getMapping("http://hl7.org/fhir/terminology-pattern", logical, ed);
        for (String m : maps) {
          String name = tail(ed.getPath());
          List<Element> list = new ArrayList<>();
          element.getNamedChildren(name, list);
          if (!list.isEmpty()) {
            if ("Coding.code".equals(m)) {
              res.setCode(list.get(0).primitiveValue());
            } else if ("Coding.system[fmt:OID]".equals(m)) {
              String oid = list.get(0).primitiveValue();
              String url = IOIDServices.codeSystemForOid(context, oid);
              if (url != null) {
                res.setSystem(url);
              } else {
                res.setSystem("urn:oid:" + oid);
              }
            } else if ("Coding.version".equals(m)) {
              res.setVersion(list.get(0).primitiveValue());
            } else if ("Coding.display".equals(m)) {
              res.setDisplay(list.get(0).primitiveValue());
            }
          }
        }
      }
    }
    return res;
  }

  private boolean checkMaxValueSet(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, CodeableConcept cc, NodeStack stack) {
    ValueSet maxVS = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (maxVS == null) {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, cc, stack);
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, frame.getCodedDefinition(), profile, BindingKind.MAX_VS, null, maxVS, systemsOf(cc));
    if (policy.isEmpty()) {
      return true;
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    frame.setCodedPolicy(policy);
    try {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, cc, stack);
    } finally {
      frame.setCodedPolicy(saved);
    }
  }

  private boolean checkMaxValueSetInner(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, CodeableConcept cc, NodeStack stack) {
    boolean ok = true;
    ValueSet valueset = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(maxVSUrl, VersionResolutionRules.defaultRule());
      if (rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(maxVSUrl))) {
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(maxVSUrl));
      } else {
        ok = false;
      }
    } else {
      try {
        long t = System.nanoTime();
        ValidationResult vr = checkCodeOnServer(frame, stack, valueset, cc, profile);
        ok = calculateSeverityForTxIssuesAndUpdateErrors(frame, errors, vr, element, path, false, maxVSUrl, null) && ok;
        frame.getTimeTracker().tx(t, "vc "+cc.toString());
        if (!vr.isOk()) {
          if (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure())
            txWarning(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_7, describeReference(maxVSUrl, valueset, BindingContext.MAXVS, null), vr.getMessage());
          else
            ok = txRule(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_8, describeReference(maxVSUrl, valueset, BindingContext.MAXVS, null), ccSummary(cc)) && ok;
        }
      } catch (CheckCodeOnServerException e) {
        if (STACK_TRACE) e.getCause().printStackTrace();
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT_MAX, e.getCause().getMessage());
      }
    }
    return ok;
  }

//  private String describeValueSet(String url) {
//    ValueSet vs = context.findTxResource(ValueSet.class, url);
//    if (vs != null) {
//      return "'"+vs.present()+"' ("+url+")";
//    } else {
//      return "("+url+")";
//    }
//  }

  private boolean checkMaxValueSet(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, Coding c, NodeStack stack) {
    ValueSet maxVS = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (maxVS == null) {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, c, stack);
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, frame.getCodedDefinition(), profile, BindingKind.MAX_VS, null, maxVS, systemsOf(c));
    if (policy.isEmpty()) {
      return true;
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    frame.setCodedPolicy(policy);
    try {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, c, stack);
    } finally {
      frame.setCodedPolicy(saved);
    }
  }

  private boolean checkMaxValueSetInner(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, Coding c, NodeStack stack) {
    boolean ok = true;
    ValueSet valueset = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(maxVSUrl, VersionResolutionRules.defaultRule());
      if (rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(maxVSUrl))) {
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(maxVSUrl));
      } else {
        ok = false;
      }
    } else {
      try {
        long t = System.nanoTime();
        ValidationResult vr = checkCodeOnServer(frame, stack, valueset, c, profile);
        ok = calculateSeverityForTxIssuesAndUpdateErrors(frame, errors, vr, element, path, false, maxVSUrl, null) && ok;

        frame.getTimeTracker().tx(t, "vc "+c.getSystem()+"#"+c.getCode()+" '"+c.getDisplay()+"'");
        if (!vr.isOk()) {
          if (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure())
            txWarning(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_9, describeReference(maxVSUrl, valueset, BindingContext.MAXVS, null), vr.getMessage(), codeSummary(c.getSystem(), c.getCode()));
          else
            ok = txRule(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_10, describeReference(maxVSUrl, valueset, BindingContext.MAXVS, null), c.getSystem(), c.getCode()) && ok;
        }
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT_MAX, e.getMessage());
      }
    }
    return ok;
  }

  private boolean checkMaxValueSet(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, String value, NodeStack stack) {
    ValueSet maxVS = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (maxVS == null) {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, value, stack);
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, frame.getCodedDefinition(), profile, BindingKind.MAX_VS, null, maxVS, new ArrayList<>());
    if (policy.isEmpty()) {
      return true;
    }
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    frame.setCodedPolicy(policy);
    try {
      return checkMaxValueSetInner(frame, errors, path, element, profile, maxVSUrl, value, stack);
    } finally {
      frame.setCodedPolicy(saved);
    }
  }

  private boolean checkMaxValueSetInner(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, String maxVSUrl, String value, NodeStack stack) {
    boolean ok = true;
    ValueSet valueset = resolveBindingReference(frame, profile, maxVSUrl, null, profile.getUrl(), profile);
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(maxVSUrl, VersionResolutionRules.defaultRule());
      if (rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(maxVSUrl))) {
        warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(maxVSUrl));
      } else {
        ok = false;
      }
    } else {
      try {
        long t = System.nanoTime();
        ValidationResult vr = checkCodeOnServer(frame, stack, valueset, value, frame.getTxOptions());
        ok = calculateSeverityForTxIssuesAndUpdateErrors(frame, errors, vr, element, path, false, maxVSUrl, null) && ok;
        frame.getTimeTracker().tx(t, "vc "+value);
        if (!vr.isOk()) {
          if (vr.getErrorClass() != null && vr.getErrorClass().isInfrastructure())
            txWarning(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_9, describeReference(maxVSUrl, valueset, BindingContext.BASE, null), vr.getMessage(), value);
          else {
            ok = txRule(frame, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_11, describeReference(maxVSUrl, valueset, BindingContext.BASE, null), null, value, vr.getMessage()) && ok;
          }
        }
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
          warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODEABLECONCEPT_MAX, e.getMessage());
      }
    }
    return ok;
  }

  private String ccSummary(CodeableConcept cc) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (Coding c : cc.getCodingList()) {
      b.append(codeSummary(c.getSystem(), c.getCode()));
    }
    return b.toString();
  }

  /** system#code for a message; a code with no system is shown as the code, saying that it has none (not as null#code) */
  private String codeSummary(String system, String code) {
    if (!Utilities.noString(system)) {
      return system + "#" + (code == null ? "" : code);
    } else if (!Utilities.noString(code)) {
      return "'" + code + "' (no system)";
    } else {
      return "(no system or code)";
    }
  }

  private boolean checkCoding(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Coding fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".system", focus.getNamedChild("system", false), fixed.getSystemElement(), fixedSource, "system", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".version", focus.getNamedChild("version", false), fixed.getVersionElement(), fixedSource, "version", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".code", focus.getNamedChild("code", false), fixed.getCodeElement(), fixedSource, "code", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".display", focus.getNamedChild("display", false), fixed.getDisplayElement(), fixedSource, "display", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".userSelected", focus.getNamedChild("userSelected", false), fixed.getUserSelectedElement(), fixedSource, "userSelected", focus, pattern, context) && ok;
    return ok;
  }

  private boolean checkCoding(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition theElementCntext, boolean inCodeableConcept, boolean checkDisplay, NodeStack stack) {
    if (!inCodeableConcept || theElementCntext.hasBinding()) {
      String code = element.getNamedChildValue("code", false);
      String system = element.getNamedChildValue("system", false);
      if (code != null && system == null) {
        // a code with no system has no defined meaning. It can't be a code from a value set, so under a required
        // binding it is an error
        ElementDefinitionBindingComponent b = theElementCntext != null && theElementCntext.hasBinding() ? theElementCntext.getBinding() : null;
        if (!inCodeableConcept && b != null && b.getStrength() == BindingStrength.REQUIRED && b.hasValueSet()) {
          rule(valContext.getFrame(), errors, "2026-12-31", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_NO_CODE_REQUIRED, describeReference(b.getValueSet()));
          return false;
        }
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_NO_CODE); 
      }
      String version = element.getNamedChildValue("version", false);
      String display = element.getNamedChildValue("display", false);
      return checkCodedElement(valContext, errors, path, element, profile, theElementCntext, inCodeableConcept, checkDisplay, stack, code, system, version, display);
    } else {
      return checkCodingSystemIsAbsolute(valContext, errors, path, element);
    }
  }

  /**
   * A coding in a CodeableConcept is checked against the terminology as part of the CodeableConcept, and the rule
   * that Coding.system is an absolute reference was only reported if the terminology check happened to say so -
   * which it doesn't once the system is known to be unsupported, so the error came and went with the order the
   * codes were checked in. So the rule is checked here for every coding, unless the terminology check already
   * reported it for this coding
   */
  private boolean checkCodingSystemIsAbsolute(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element) {
    String system = element.getNamedChildValue("system", false);
    if (system == null || isCodeSystemReferenceValid(system)) {
      return true;
    }
    String systemPath = path + ".system";
    String msg = context.formatMessage(I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE);
    for (ValidationMessage vm : errors) {
      if (systemPath.equals(vm.getLocation()) && msg.equals(vm.getMessage())) {
        return !vm.isError();
      }
    }
    return rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), systemPath, false, I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE);
  }

  private boolean checkCodedElement(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition theElementCntext, boolean inCodeableConcept, boolean checkDisplay, NodeStack stack,
      String theCode, String theSystem, String theVersion, String theDisplay) {
    boolean ok = true;
    BooleanHolder checked = new BooleanHolder(false);

    if (theSystem != null && theCode != null && !valContext.getFrame().getSettings().isNoTerminologyChecks()) {
      try {
        if (theElementCntext != null && theElementCntext.hasBinding()) {
          ElementDefinitionBindingComponent binding = theElementCntext.getBinding();
          if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, binding != null, I18nConstants.TERMINOLOGY_TX_BINDING_MISSING2, path)) {
            try {
              Coding c = ObjectConverter.readAsCoding(element);
              if (binding.hasValueSet()) {
                String vsRef = binding.getValueSet();
                ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, binding.getValueSetElement(), profile.getUrl(), profile);
                BindingStrength strength = binding.getStrength();
                Extension vsMax = ExtensionUtilities.getExtension(binding, ExtensionDefinitions.EXT_MAX_VALUESET); // the first, if the profile has more than one (getExtensionByUrl would throw)
                
                ok = validateBindingCodedElement(valContext, errors, path, element, profile, theElementCntext, stack, theCode, theSystem, ok, checked, c, binding.getValueSetElement(), valueset, strength, vsMax, true, null, theElementCntext, null);
//              } else if (binding.hasValueSet()) {
//                hint(errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_CANTCHECK);
                
              } else if (!inCodeableConcept && !valContext.getFrame().getSettings().isNoBindingMsgSuppressed()) {
                hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSOURCE, path, profile);
              }

              for (ElementDefinitionBindingAdditionalComponent ab : binding.getAdditionalList()) {
                CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
                if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.AdditionalBindings) && isTestableBinding(ab) && isInScope(valContext.getFrame(), errors, path, element, ab, profile, stack, b) && !handledAsAnyBinding(valContext, errors, path, element, stack, profile, ab, b.toString())) {
                  String vsRef = ab.getValueSet();
                  ValueSet valueset = resolveBindingReference(valContext.getFrame(), profile, vsRef, ab.getValueSetElement(), profile.getUrl(), profile);
                  BindingStrength strength = convertPurposeToStrength(ab.getPurpose());
                  
                  ok = validateBindingCodedElement(valContext, errors, path, element, profile, null, stack, theCode, theSystem, ok, checked, c, ab.getValueSetElement(), valueset, strength, null, false, b.toString(), theElementCntext, ab) && ok;
                }
              }
            } catch (Exception e) {
              if (STACK_TRACE) e.printStackTrace();
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODING1, e.getMessage());
            }
          }
        } 
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODING2, e.getMessage(), e.toString());
        ok = false;
      }
      if (!checked.ok()) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, theSystem == null || isCodeSystemReferenceValid(theSystem), I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE) && ok;
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, !isValueSet(theSystem), I18nConstants.TERMINOLOGY_TX_SYSTEM_VALUESET2, theSystem) && ok;
        boolean baseExtension = isBaseExtension(profile);
        if (ok && !(baseExtension && valContext.getFrame().getElementsCheckedByBinding().contains(element))) {
          int count = errors.size();
          ok = checkCode(valContext.getFrame(), errors, element, path, theCode, theSystem, theVersion, theDisplay, checkDisplay, stack, theElementCntext, profile);
          if (baseExtension) {
            trackUnboundCodeMessages(valContext.getFrame(), errors, count, element);
          }
        }
      }
    }
    return ok;
  }

  /**
   * Remember what a check of a code with no binding said about an element, so that it can be withdrawn if a
   * binding checks the element later (see {@link #noteCheckedByBinding})
   */
  private void trackUnboundCodeMessages(ValidationFrame frame, List<ValidationMessage> errors, int from, Element element) {
    for (int i = from; i < errors.size(); i++) {
      frame.getUnboundCodeMessages().add(new TrackedLocationRelatedMessage(element, errors.get(i)));
    }
  }

  /** whether the definition is the base definition of Extension, where the value has no binding */
  private boolean isBaseExtension(StructureDefinition profile) {
    return profile != null && "http://hl7.org/fhir/StructureDefinition/Extension".equals(profile.getUrl());
  }

  /**
   * A binding has checked the code(s) of an element. The value of an extension is validated against the definition
   * of the extension, and also against the base definition of Extension, which has no binding. That check is against
   * the code system alone, in its latest version, where the value set of the binding may name another version, with
   * other displays, or supplements. So once a binding has accepted the code, or the binding is required, what the
   * check against the base definition of Extension said is withdrawn, and it isn't made if it hasn't been yet.
   * This is only for the value of an extension: for other elements a definition with no usable binding (an example
   * binding in the base resource, say) is where the codings a binding doesn't look at are checked
   */
  private void noteCheckedByBinding(ValidationFrame frame, Element element, ValidationResult vr, BindingStrength strength) {
    if (vr == null || !(vr.isOk() || strength == BindingStrength.REQUIRED)) {
      return;
    }
    frame.getElementsCheckedByBinding().add(element);
    List<TrackedLocationRelatedMessage> messages = new ArrayList<>();
    for (TrackedLocationRelatedMessage m : frame.getUnboundCodeMessages()) {
      if (m.getLocation() == element) {
        messages.add(m);
        frame.getMessagesToRemove().add(m.getVmsg());
      }
    }
    frame.getUnboundCodeMessages().removeAll(messages);
  }

  private Element getResource(NodeStack stack) {
    if (stack.getElement().isResource()) {
      return stack.getElement();
    }
    if (stack.getParent() == null) {
      return null;
    }
    return getResource(stack.getParent());
  }

  private boolean validateBindingCodedElement(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element,
      StructureDefinition profile, ElementDefinition definition, NodeStack stack, String theCode, String theSystem, boolean ok, BooleanHolder checked,
      Coding c, UriType vsRef, ValueSet valueset, BindingStrength strength, Extension vsMax, boolean base, String usageNote, ElementDefinition elementDefn, ElementDefinitionBindingAdditionalComponent ab) {
    if (valueset == null) {
      // there's nothing to ask the policy advisor about: the missing value set is reported
      return validateBindingCodedElementInner(valContext, errors, path, element, profile, definition, stack, theCode, theSystem, ok, checked, c, vsRef, valueset, strength, vsMax, base, usageNote);
    }
    ValidationFrame frame = valContext.getFrame();
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = codedPolicy(frame, stack, elementDefn, profile, BindingKind.PRIMARY, purposeOf(ab), valueset, systemsOf(c));
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = frame.getCodedPolicy();
    ElementDefinition savedDefn = frame.getCodedDefinition();
    frame.setCodedPolicy(policy);
    frame.setCodedDefinition(elementDefn);
    try {
      if (policy.isEmpty()) {
        // the binding is not checked, so it's not known whether the content is in it. The max value set is a
        // required binding in its own right (the policy advisor is asked about it separately), so it is checked
        if (vsMax != null && strength != BindingStrength.REQUIRED) {
          ok = checkMaxValueSet(frame, errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
        }
        return ok;
      }
      return validateBindingCodedElementInner(valContext, errors, path, element, profile, definition, stack, theCode, theSystem, ok, checked, c, vsRef, valueset, strength, vsMax, base, usageNote);
    } finally {
      frame.setCodedPolicy(saved);
      frame.setCodedDefinition(savedDefn);
    }
  }

  private boolean validateBindingCodedElementInner(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element,
      StructureDefinition profile, ElementDefinition definition, NodeStack stack, String theCode, String theSystem, boolean ok, BooleanHolder checked,
      Coding c, UriType vsRef, ValueSet valueset, BindingStrength strength, Extension vsMax, boolean base, String usageNote) {
    if (valueset == null) {
      CodeSystem cs = context.fetchCodeSystem(vsRef.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(vsRef));
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(vsRef.primitiveValue()))) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, valueset != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(vsRef.primitiveValue()));
      } else {
        ok = false;
      }
    } else {  
      BindingContext bc = base ? BindingContext.BASE : BindingContext.ADDITIONAL;
      long t = System.nanoTime();
      ValidationResult vr = null;
      // an example binding is not checked, but a maximum value set on it is a required binding all the same
      if (strength == BindingStrength.EXAMPLE && vsMax != null) {
        ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
      }
      if (strength != BindingStrength.EXAMPLE) {
        checked.set(true);
        vr = checkCodeOnServer(valContext.getFrame(), stack, valueset, c, profile);
        noteCheckedByBinding(valContext.getFrame(), element, vr, strength);
      }
      ok = calculateSeverityForTxIssuesAndUpdateErrors(valContext.getFrame(), errors, vr, element, path, strength == BindingStrength.EXTENSIBLE, vsRef.primitiveValue(), strength) && ok;

      valContext.getFrame().getTimeTracker().tx(t, "vc "+c.getSystem()+"#"+c.getCode()+" '"+c.getDisplay()+"'");
      if (strength == BindingStrength.REQUIRED) {
        removeTrackedMessagesForLocation(valContext.getFrame(), errors, element, path);
      }

      if (vr != null && !vr.isOk()) {
        if (vr.isNoService())
          txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_BINDING_NOSERVER, codeSummary(theSystem, theCode));
        else if (vr.getErrorClass() != null && !vr.getErrorClass().isInfrastructure()) {
          if (strength == BindingStrength.REQUIRED) {
            if (vr.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED || vr.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED_VERSION) {
              boolean warned = false;
              for (OperationOutcomeIssueComponent iss : vr.getIssues()) {
                warned = warned || Utilities.existsInList(iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID), "UNKNOWN_CODESYSTEM", "CODESYSTEM_UNSUPPORTED_VERSION");
              }
              if (!warned) {
                String theVersion = determineVersion(theSystem, c.getVersion());
                if (valContext.getFrame().getSettings().isUnknownCodeSystemsCauseErrors()) { // #2629
                  if (theVersion != null) {
                    ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path + ".system", false, I18nConstants.UNKNOWN_CODESYSTEM_VERSION_UNK, theSystem, theVersion) && ok;
                  } else {
                    ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path + ".system", false, I18nConstants.UNKNOWN_CODESYSTEM, theSystem) && ok;
                  }
                } else if (theVersion != null) {
                  txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path + ".system", false, I18nConstants.UNKNOWN_CODESYSTEM_VERSION_UNK, theSystem, theVersion);
                } else {
                  txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path + ".system", false, I18nConstants.UNKNOWN_CODESYSTEM, theSystem);
                }
              }
            } else {
              ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_4a, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), vr.getMessage(), theSystem + "#" + theCode) && ok;
            }
          } else if (strength == BindingStrength.EXTENSIBLE) {
            if (vsMax != null)
              checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack);
            else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings())
              txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_5, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), codeSummary(theSystem, theCode));
          } else if (strength == BindingStrength.PREFERRED) {
            // the maximum value set is a required binding on top of this one, whatever its strength
            if (vsMax != null) {
              ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
            }
            if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
              txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_CONFIRM_6, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), codeSummary(theSystem, theCode));
            }
          }
        } else if (strength == BindingStrength.REQUIRED)
          ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_12, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), getErrorMessage(vr.getMessage()), codeSummary(theSystem, theCode)) && ok;
        else if (strength == BindingStrength.EXTENSIBLE) {
          if (vsMax != null)
            ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
          else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings()) {
            txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_13, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), getErrorMessage(vr.getMessage()), codeSummary(c.getSystem(), c.getCode()));
          }
        } else if (strength == BindingStrength.PREFERRED) {
          // the maximum value set is a required binding on top of this one, whatever its strength
          if (vsMax != null) {
            ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, ExtensionUtilities.readStringFromExtension(vsMax), c, stack) && ok;
          }
          if (!isBaseBinding(profile, definition) || valContext.getFrame().getSettings().isForPublication()) {
            txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_14, describeReference(vsRef.primitiveValue(), valueset, bc, usageNote), getErrorMessage(vr.getMessage()), codeSummary(theSystem, theCode));
          }
        }
      } else if (vr != null && vr.getMessage() != null) {
        if (vr.getSeverity() == IssueSeverity.INFORMATION) {
          txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
        } else {
          txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
        }
      }
    }
    return ok;
  }

  private String determineVersion(String theSystem, String version) {
    if (version != null) {
      return version;
    }
    Parameters expParameters = context.getExpansionParameters();
    if (expParameters != null) {
      for (Parameters.ParametersParameterComponent pp : expParameters.getParameterList()) {
        if (Utilities.existsInList(pp.getName(), "system-version", "force-system-version") && pp.hasValue() && pp.getValue().primitiveValue() != null && pp.getValue().primitiveValue().startsWith(theSystem+"|")) {
          return pp.getValue().primitiveValue().substring(pp.getValue().primitiveValue().indexOf("|")+1);
        }
      }
    }
    return null;
  }

  private boolean isValueSet(String url) {
    try {
      ValueSet vs = context.fetchResourceWithException(ValueSet.class, url, VersionResolutionRules.defaultRule());
      return vs != null;
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Whether the stack is inside the snapshot of a StructureDefinition that has a differential. Things that are reported
   * where they are introduced (a regex) are reported in the differential, and not again in the snapshot, which also has
   * what the profile inherits. A StructureDefinition with only a snapshot is all there is, so it's reported there
   */
  private boolean inDerivedSnapshot(Element resource, NodeStack stack) {
    if (resource == null || !"StructureDefinition".equals(resource.fhirType()) || !resource.hasChild("differential", false)) {
      return false;
    }
    for (NodeStack s = stack; s != null && s.getElement() != resource; s = s.getParent()) {
      if (s.getElement() != null && "snapshot".equals(s.getElement().getName()) && s.getParent() != null && s.getParent().getElement() == resource) {
        return true;
      }
    }
    return false;
  }

  private boolean checkExtension(ValidationContext valContext, List<ValidationMessage> errors, String path, Element resource, Element container, Element element, ElementDefinition def, StructureDefinition profile, NodeStack stack, NodeStack containerStack, String extensionUrl, ResourcePercentageLogger pct, ValidationMode mode) throws FHIRException {
    boolean ok = true;
    String url = element.getNamedChildValue("url", false);
    String vurl = url;
    String u = url.contains("|") ? url.substring(0, url.indexOf("|")) : url;
    boolean isModifier = element.getName().equals("modifierExtension");
    assert def.getIsModifier() == isModifier;
    BooleanHolder errored = new BooleanHolder(false);
    ok = rule(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']",
        valContext.isMatchetype() || !Utilities.existsInList(url, "http://hl7.org/fhir/tools/StructureDefinition/matchetype-optional", 
            "http://hl7.org/fhir/tools/StructureDefinition/matchetype-count", "http://hl7.org/fhir/tools/StructureDefinition/matchetype-value"),
        I18nConstants.RESOURCE_NOT_MATCHETYPE_EXTENSION, url) && ok;
    
    long t = System.nanoTime();
    StructureDefinition ex = Utilities.isAbsoluteUrl(u) ? getExtensionDefinition(valContext.getFrame(), profile, u) : null;
    if (ex == null) {
      ex = getXverExt(valContext.getFrame(), errors, path, element, url, errored);
    } else {
      vurl = ex.getVersionedUrl();
    }
    if (url.contains("|")) {
      if (ex == null) {
        ex = Utilities.isAbsoluteUrl(url) ? getExtensionDefinition(valContext.getFrame(), profile, url) : null;
        if (ex == null) {
          warning(valContext.getFrame(), errors, "2022-12-17", IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXT_VER_URL_NO_MATCH);
        } else {
          ok = rule(valContext.getFrame(), errors, "2022-12-17", IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXT_VER_URL_IGNORE) && ok;
        }      
      } else {
        if (url.equals(ex.getUrl())) { 
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXT_VER_URL_MISLEADING);
        } else if (url.equals(ex.getVersionedUrl())) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXT_VER_URL_NOT_ALLOWED) && ok;
        } else { // 
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXT_VER_URL_REVERSION, ex.getVersion()) && ok;
        }
      }
    }
        
    valContext.getFrame().getTimeTracker().sd(t);
    if (ex == null && !errored.ok()) {
      String replacement = SpecialExtensions.getReplacement(u);
      if (extensionUrl != null && !isAbsolute(url)) {
        if (!extensionUrl.equals(profile.getUrl()) && !isAbsolute(extensionUrl) && "Extension".equals(profile.getType()) && profile.getDerivation() == TypeDerivationRule.CONSTRAINT && subExtensionsAreDefined(profile, def)) {
          // a sub-extension of a sub-extension: it has to be one that the definition has at that place
          ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", hasNestedExtensionSlice(profile, def, url), I18nConstants.EXTENSION_EXT_SUBEXTENSION_INVALID, url, profile.getVersionedUrl()) && ok;
        }
        if (extensionUrl.equals(profile.getUrl())) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", hasExtensionSlice(profile, url), I18nConstants.EXTENSION_EXT_SUBEXTENSION_INVALID, url, profile.getVersionedUrl()) && ok;
        }
      } else if (replacement != null) {
        warning(valContext.getFrame(), errors, "2026-12-20", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.EXTENSION_EXT_REPLACED, u, replacement);
      } else if (SpecialExtensions.isKnownExtension(u)) {
        // known, but there's no definition to check it against
      } else if (org.hl7.fhir.r5.utils.BuildExtensions.allConsts().contains(url)) {
        // nothing
      } else if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, allowUnknownExtension(valContext.getFrame(), url), I18nConstants.EXTENSION_EXT_UNKNOWN_NOTHERE, url)) {
        hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, isKnownExtension(valContext.getFrame(), url), I18nConstants.EXTENSION_EXT_UNKNOWN, url);
      } else {
        ok = false;
      }
    }
    if (ExtensionDefinitions.EXT_REGEX.equals(u) && element.hasChild("value", false) && !inDerivedSnapshot(resource, stack)) {
      // a regex in content: check it is portable, and not malicious, wherever the extension is (FHIRPath's rules for regexes are taken to apply to it too)
      String regex = element.getNamedChild("value", false).primitiveValue();
      if (regex != null) {
        checkRegex(valContext.getFrame(), errors, stack, regex);
      }
    }
    if (ex != null) {
      trackUsage(ex, valContext, element);
      // a definition that has no snapshot (say, its base isn't known), or that isn't the definition of an extension,
      // can't be used to check the extension: that's an error here, and there's nothing else to check
      if (!rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", ex.hasSnapshot(), I18nConstants.VALIDATION_VAL_PROFILE_NOSNAPSHOT, ex.getVersionedUrl())) {
        return false;
      }
      if (!rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", "Extension".equals(ex.getType()), I18nConstants.EXTENSION_EXT_NOT_EXTENSION, ex.getVersionedUrl(), ex.getType())) {
        return false;
      }
      // the definition says how many times the extension can be on an element. In a profile, that's reported in the differential, where
      // it was introduced, and not again in the snapshot - or in the snapshot of every profile derived from it, whose author didn't write it
      ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", inDerivedSnapshot(resource, stack) || !stack.checks(IValidationPolicyAdvisor.ElementValidationAction.Cardinality) || !exceedsExtensionMax(container, element, url, ex),
          I18nConstants.EXTENSION_EXT_MAX_EXCEEDED, ex.getVersionedUrl(), ex.getSnapshot().getElementFirstRep().getMax()) && ok;
      // check internal definitions are coherent
      if (isModifier) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", def.getIsModifier() == isModifier, I18nConstants.EXTENSION_EXT_MODIFIER_MISMATCHY) && ok;
      } else {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", def.getIsModifier() == isModifier, I18nConstants.EXTENSION_EXT_MODIFIER_MISMATCHN) && ok;
      }

      // 1. can this extension be used here?
      ok = checkExtensionContext(errors, resource, container, ex, containerStack, valContext, isModifier) && ok;
      if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.StatusCheck)) {
        ok = checkDefinitionStatus(valContext.getFrame(), errors, element, path, ex, profile, context.formatMessage(I18nConstants.MSG_DEPENDS_ON_EXTENSION)) && ok;
      }

      if (isModifier)
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", ex.getSnapshot().getElementList().get(0).getIsModifier(), I18nConstants.EXTENSION_EXT_MODIFIER_Y, url) && ok;
      else
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path + "[url='" + url + "']", !ex.getSnapshot().getElementList().get(0).getIsModifier(), I18nConstants.EXTENSION_EXT_MODIFIER_N, url) && ok;

      // check the type of the extension:
      ElementDefinition ved = getExtensionValueDefinition(ex);
      Set<String> allowedTypes = listExtensionTypes(ex, ved);
      String actualType = getExtensionType(element);
      if (actualType != null)
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, allowedTypes.contains(actualType), I18nConstants.EXTENSION_EXT_TYPE, url, allowedTypes.toString(), actualType) && ok;
      else if (element.hasChildren("extension")) {
        // just because a value is allowed doesn't mean that it's required.
        if (ved.getMin() > 0) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, allowedTypes.isEmpty(), I18nConstants.EXTENSION_EXT_SIMPLE_WRONG, url) && ok;
        } else {
          // nothing?
//          ok = rule(errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, allowedTypes.isEmpty(), I18nConstants.EXTENSION_EXT_SIMPLE_WRONG, url) && ok;
        }
      } else
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, allowedTypes.isEmpty(), I18nConstants.EXTENSION_EXT_SIMPLE_ABSENT, url) && ok;

      // 3. is the content of the extension valid?
      ok = validateElement(valContext, errors, ex, ex.getSnapshot().getElementList().get(0), null, null, resource, element, "Extension", stack, false, true, url, pct, mode) && ok;

    }
    return ok;
  }

  /**
   * Fetches the definition of an extension by searching within a given profile or globally. This will always return the global version.
   * If the definition is found in both the profile and globally but the versions differ, a message will be logged.
   *
   * @param profile the profile within which to search for the extension definition
   * @param u the URL of the extension definition to be retrieved
   * @return the global extension definition if found, or null if the definition does not exist
   */
  private StructureDefinition getExtensionDefinition(ValidationFrame frame, StructureDefinition profile, String u) {
    StructureDefinition sd1 = profileUtilities.findProfileStr(u, profile);
    StructureDefinition sd2 = profileUtilities.findProfileStr(u, null);
    if (sd1 != null) {
      if (sd2 == null) {
        // this can't happen, but code reviewers pick this up and get upset about the possibility
        log.info("The extension "+u+" from profile "+profile.getVUrl()+" cannot be resolved globally");
        return sd1;
      } else if (!StringUtils.equals(sd1.getVersion(), sd2.getVersion())) {
        if (frame.getSettings().isDebug()) {
          log.info("The extension definition (" + sd1.getVersion() + ") for " + u + " from profile " + profile.getVUrl() + " is different to the latest (" + sd2.getVersion() + "). Using the latest");
        }
      }
    }
    return sd2;
  }

  /** the id of the element that the sub-extensions at the place of the definition are slices of (...extension) */
  private String subExtensionSlicer(ElementDefinition def) {
    if (def == null || !def.hasId() || !def.getId().contains(".extension")) {
      return null;
    }
    String id = def.getId();
    return id.substring(0, id.lastIndexOf(".extension")) + ".extension";
  }

  /** whether the snapshot of the extension definition goes into the place where the element is (so that its slices can be looked for) */
  private boolean subExtensionsAreDefined(StructureDefinition profile, ElementDefinition def) {
    String slicer = subExtensionSlicer(def);
    if (slicer == null || !slicer.startsWith("Extension.extension")) {
      return false;
    }
    for (ElementDefinition ed : profile.getSnapshot().getElementList()) {
      if (slicer.equals(ed.getId())) {
        return true;
      }
    }
    return false;
  }

  /** whether the extension definition has a sub-extension with this url at the place where the element is */
  private boolean hasNestedExtensionSlice(StructureDefinition profile, ElementDefinition def, String url) {
    String prefix = subExtensionSlicer(def) + ":";
    for (ElementDefinition ed : profile.getSnapshot().getElementList()) {
      String id = ed.getId();
      if (id != null && id.startsWith(prefix) && id.endsWith(".url") && !id.substring(prefix.length(), id.length() - 4).contains(".")
          && ed.hasFixed() && url.equals(ed.getFixed().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  /**
   * The cardinality of the root element of the definition of an extension says how often the extension can be on
   * one element. This is whether the element is one too many: there are max or more of them before it
   */
  private boolean exceedsExtensionMax(Element container, Element element, String url, StructureDefinition ex) {
    if (container == null || !ex.getSnapshot().hasElement()) {
      return false;
    }
    String max = ex.getSnapshot().getElementFirstRep().getMax();
    if (max == null || "*".equals(max) || !Utilities.isInteger(max)) {
      return false;
    }
    int limit = Integer.parseInt(max);
    int before = 0;
    for (Element e : container.getChildren(element.getName())) {
      if (e == element) {
        break;
      }
      if (url.equals(e.getNamedChildValue("url", false))) {
        before++;
      }
    }
    return before >= limit;
  }

  private boolean hasExtensionSlice(StructureDefinition profile, String sliceName) {
    for (ElementDefinition ed : profile.getSnapshot().getElementList()) {
      if (ed.getPath().equals("Extension.extension.url") && ed.hasFixed() && sliceName.equals(ed.getFixed().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  private String getExtensionType(Element element) {
    for (Element e : element.getChildList()) {
      if (e.getName().startsWith("value")) {
        String tn = e.getName().substring(5);
        String ltn = Utilities.uncapitalize(tn);
        if (isPrimitiveType(ltn))
          return ltn;
        else
          return tn;
      }
    }
    return null;
  }

  private ElementDefinition getExtensionValueDefinition(StructureDefinition ex) {
    ElementDefinition vd = null;
    for (ElementDefinition ed : ex.getSnapshot().getElementList()) {
      if (ed.getPath().startsWith("Extension.value")) {
        vd = ed;
        break;
      }
    }
    return vd;
  }
  private Set<String> listExtensionTypes(StructureDefinition ex, ElementDefinition vd) {
    Set<String> res = new HashSet<String>();
    if (vd != null && !"0".equals(vd.getMax())) {
      for (TypeRefComponent tr : vd.getTypeList()) {
        res.add(tr.getWorkingCode());
      }
    }
    // special hacks 
    if (ex.getUrl().equals("http://hl7.org/fhir/StructureDefinition/structuredefinition-fhir-type")) {
      res.add("uri");
      res.add("url");
    }
    return res;
  }

  private boolean checkExtensionContext(List<ValidationMessage> errors, Element resource, Element container, StructureDefinition definition, NodeStack stack, ValidationContext valContext, boolean modifier) {
    String applicableVersion = resource.getProperty().getStructure().getFhirVersionElement().primitiveValue();
    String extensionUrl = definition.getUrl();
    String extensionUrlVersioned = definition.getUrl()+(definition.hasVersion() ? " v"+definition.getVersion() : "");


    ElementDefinition ed = stack.getDefinition();
    if (ed != null && "Resource.id".equals(ed.getBase().getPath())) {
      rule(valContext.getFrame(), errors, "2026-05-20", IssueType.BUSINESSRULE, stack, false, I18nConstants.FHIR_RESOURCE_ID_CANT_BE_EXTENDED, extensionUrl);
      return false;
    }
    boolean ok = false;
    Set<String> pset = new HashSet<>();
    CommaSeparatedStringBuilder contexts = new CommaSeparatedStringBuilder();
    pset.add(stripIndexes(stripRefs(stack.getLiteralPath())));
    for (String s : stack.getLogicalPaths()) {
      String p = stripIndexes(s);
      // all extensions are always allowed in ElementDefinition.example.value, and in fixed and pattern values. TODO: determine the logical paths from the path stated in the element definition....
      if (EXTENSION_CONTEXT_LIST.contains(p)) {
        return true;
      }
      pset.add(p);
    }
    List<String> plist = Utilities.sorted(pset);// logical paths are a set, but we want a predictable order for error messages

    // the first, if the definition has more than one (getExtensionByUrl would throw); null if it's only a modifierExtension
    Extension dext = ExtensionUtilities.getExtension(definition, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
    if (dext != null) {
      Extension ext = dext;
      // (a value that is not a version is not a limit: it's an error in the definition of the extension, not here)
      if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START) && VersionUtilities.isSemVer(ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START), true)) {
        String v = ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START);
        ok = rule(valContext.getFrame(), errors, "2025-01-07", IssueType.BUSINESSRULE, container.line(), container.col(), stack.getLiteralPath(), 
            compareVersionsForSpecificUse(VersionUtilities.getMajMin(applicableVersion), v) >= 0,
            I18nConstants.EXTENSION_FHIR_VERSION_EARLIEST, extensionUrl, VersionUtilities.getNameForVersion(v), v, VersionUtilities.getNameForVersion(applicableVersion), applicableVersion) && ok;
      }
      if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END) && VersionUtilities.isSemVer(ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END), true)) {
        String v = ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END);
        ok = rule(valContext.getFrame(), errors, "2025-01-07", IssueType.BUSINESSRULE, container.line(), container.col(), stack.getLiteralPath(), 
            compareVersionsForSpecificUse(VersionUtilities.getMajMin(applicableVersion), v) <= 0,
            I18nConstants.EXTENSION_FHIR_VERSION_LATEST, extensionUrl, VersionUtilities.getNameForVersion(v), v, VersionUtilities.getNameForVersion(applicableVersion), applicableVersion) && ok;
      }
    }
    boolean vv = false;
    for (StructureDefinitionContextComponent ctxt : fixContexts(extensionUrl, definition.getContextList())) {
      if (ok) {
        break;
      }
      boolean cok = true;
      if (ExtensionUtilities.getExtension(ctxt, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE) != null) {
        Extension ext = ExtensionUtilities.getExtension(ctxt, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE); // the first, if there's more than one (getExtensionByUrl would throw)
        vv = true;
        if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START)) {
          String v = ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START);
          cok = compareVersionsForSpecificUse(VersionUtilities.getMajMin(applicableVersion), v) >= 0 && cok;
        }
        if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END)) {
          String v = ExtensionUtilities.readStringExtension(ext, ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END);
          cok = compareVersionsForSpecificUse(VersionUtilities.getMajMin(applicableVersion), v) <= 0 && cok;
        }
      }
      if (cok) {
        if (ctxt.getType() == ExtensionContextType.ELEMENT) {
          String en = ctxt.getExpression();
          String pu = null;
          if (en == null) {
            // nothing? It's an error in the extension definition, but that's properly reported elsewhere 
          } else {
            contexts.append("e:" + en);
            if (en.contains("#")) {
              pu = en.substring(0, en.indexOf("#"));
              en = en.substring(en.indexOf("#")+1);          
            } else {
              //pu = en;
            }
            if (Utilities.existsInList(en, "Element", "Any", "Base")) {
              ok = true;
            } else if (en.equals("Resource") && container.isResource()) {
              ok = true;
            } else if (en.equals("CanonicalResource") && anyIsCanonicalResource(plist)) {
              ok = true;
            } else if (en.equals("MetadataResource") && anyIsMetadataResource(plist)) {
              ok = true;
            } else if (hasElementName(plist, en) && pu == null) {
              ok = true;
            }
          }

          if (!ok) {
            if (checkConformsToProfile(valContext, errors, resource, container, stack, extensionUrl, ctxt.getExpression(), pu, definition)) {
              // the context is an element id in the profile, which can have slice names and [x] in it: the paths
              // have neither, so look at which elements of the profile this element was matched with
              if (pu != null && wasMatchedWith(container, pu, en)) {
                ok = true;
              }
              for (String p : plist) {
                if (ok) {
                  break;
                }
                if (p.equals(en)) {
                  ok = true;
                } else {
                  String pn = p;
                  String pt = "";
                  if (p.contains(".")) {
                    pn = p.substring(0, p.indexOf("."));
                    pt = p.substring(p.indexOf("."));
                  }
                  StructureDefinition sd = context.fetchTypeDefinition(pn);
                  while (sd != null) {
                    if ((sd.getType() + pt).equals(en)) {
                      ok = true;
                      break;
                    }
                    if (sd.getBaseDefinition() != null) {
                      sd =profileUtilities.findProfile(sd.getBaseDefinitionElement(), sd);
                    } else {
                      sd = null;
                    }
                  }
                }
              }
            }
          }
        } else if (ctxt.getType() == ExtensionContextType.EXTENSION) {
          contexts.append("x:" + ctxt.getExpression());
          String ext = null;
          if (stack.getElement().getName().startsWith("value")) {
            NodeStack estack = stack.getParent();
            if (estack != null && estack.getElement().fhirType().equals("Extension")) {
              ext = estack.getElement().getNamedChildValue("url", false);
            }
          } else {
            ext = stack.getElement().getNamedChildValue("url", false);
          }
          if (ctxt.getExpression() != null && ctxt.getExpression().equals(ext)) {
            ok = true;
          } else if (ext != null) {
            plist.add(ext);
          }
        } else if (ctxt.getType() == ExtensionContextType.FHIRPATH) {
          contexts.append("p:" + ctxt.getExpression());
          // The context is all elements that match the FHIRPath query found in the expression.
          ExpressionNode expr = parseExpression(valContext.getFrame(), ctxt, ctxt.getExpression(), false);
          List<Base> res = fpe.evaluate(valContext, valContext.getFHIRPathFrame(fpe), resource, valContext.getRootResource(), resource, expr);
          if (res.contains(container)) {
            ok = true;
          }
        } else {
          throw new Error(context.formatMessage(I18nConstants.UNRECOGNISED_EXTENSION_CONTEXT_, ctxt.getTypeElement().asStringValue()));
        }
      }
    }
    if (!ok) {
      if (definition.hasUserData(XVerExtensionManager.XVER_EXT_MARKER)) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, container.line(), container.col(), stack.getLiteralPath(), false,
            modifier ? I18nConstants.EXTENSION_EXTM_CONTEXT_WRONG_XVER : I18nConstants.EXTENSION_EXTP_CONTEXT_WRONG_XVER, extensionUrlVersioned, contexts.toString(), plist.toString(), definition.getUserString(XVerExtensionManager.XVER_VER_MARKER));
      } else if (vv) {
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, container.line(), container.col(), stack.getLiteralPath(), false,
            modifier ? I18nConstants.EXTENSION_EXTM_CONTEXT_WRONG_VER : I18nConstants.EXTENSION_EXTP_CONTEXT_WRONG_VER, extensionUrlVersioned, contexts.toString(), plist.toString(), definition.getUserString(XVerExtensionManager.XVER_VER_MARKER), applicableVersion);
      } else {
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, container.line(), container.col(), stack.getLiteralPath(), false,
            modifier ? I18nConstants.EXTENSION_EXTM_CONTEXT_WRONG : I18nConstants.EXTENSION_EXTP_CONTEXT_WRONG, extensionUrlVersioned, contexts.toString(), plist.toString(), definition.getUserString(XVerExtensionManager.XVER_VER_MARKER));
      }
      return false;
    } else {
      if (definition.hasContextInvariant()) {
        for (StringType s : definition.getContextInvariantList()) {
          ExpressionNode expr = parseExpression(valContext.getFrame(), s, s.getValue(), false);
          if (!fpe.evaluateToBoolean(valContext, valContext.getFHIRPathFrame(fpe), resource, valContext.getRootResource(), container, expr)) {
            if (definition.hasUserData(XVerExtensionManager.XVER_EXT_MARKER)) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, container.line(), container.col(), stack.getLiteralPath(), false, I18nConstants.PROFILE_EXT_NOT_HERE, extensionUrlVersioned, s.getValue());
              return true;
            } else {
              rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, container.line(), container.col(), stack.getLiteralPath(), false, I18nConstants.PROFILE_EXT_NOT_HERE, extensionUrlVersioned, s.getValue());
              return false;
            }
          }
        }
      }
      return true;
    }
  }

  // parse a FHIRPath expression if it has not already been parsed.
  // note that some FHIRPath expressions for slicing are defined adhoc and are different on different iterations, so they get scoped by expression
  private ExpressionNode parseExpression(ValidationFrame frame, Base ctxt, String expr, boolean scoped) {
    String key = UserDataNames.validator_expression_cache+(scoped ? "|"+expr : "");
    ExpressionNode expression = (ExpressionNode) ctxt.getUserData(key);
    if (expression == null) {
      expression = fpe.parse(frame.newFHIRPathFrame(fpe), expr);
      ctxt.setUserData(key, expression);
    } else {
      // this check ran in production for a few weeks in Nov 2026 and never fired, so it only runs in debug mode now
      // (kept rather than retired, in case something unimagined turns up)
      if (frame.getSettings().isDebug()) {
        ExpressionNode exprNew = fpe.parse(frame.newFHIRPathFrame(fpe), expr);
        if (!exprNew.toString().equals(expression.toString())) {
          throw new Error("The cached FHIRPath expression ["+expression.toString()+"] does not match the current one ["+exprNew.toString()+"], so there is a bug in the caching somewhere");
        }
      }
    }
    return expression;
  }

  private String stripRefs(String literalPath) {
    if (literalPath.contains(".resolve().ofType(")) {
      String s = literalPath.substring(literalPath.lastIndexOf(".resolve().")+18);
      int i = s.indexOf(")");
      s = s.substring(0, i)+s.substring(i+1);
      return s;
    } else {
      return literalPath;
    }
  }

  /** whether validating against the profile matched the element with the element definition that has the id */
  private boolean wasMatchedWith(Element element, String profileUrl, String elementId) {
    for (ValidationInformation vi : element.getValidationInfo()) {
      if (vi.getStructure() != null && vi.getDefinition() != null && elementId.equals(vi.getDefinition().getId())
          && (profileUrl.equals(vi.getStructure().getUrl()) || profileUrl.equals(vi.getStructure().getVersionedUrl()))) {
        return true;
      }
    }
    return false;
  }

  private boolean anyIsCanonicalResource(List<String> paths) {
    for (String p : paths) {
      if (!p.contains(".") && context.typeServices().isCanonicalResource(p)) {
        return true;
      }
    }
    return false;
  }

  private boolean anyIsMetadataResource(List<String> paths) {
    for (String p : paths) {
      if (!p.contains(".") && context.typeServices().isMetadataResource(p)) {
        return true;
      }
    }
    return false;
  }

  private boolean hasElementName(List<String> pathList, String elementName) {
    String[] elementNameParts = elementName.split("\\.");
    for (String path : pathList) {
      if (path.equals(elementName)) {
        return true;
      }
      String[] pathParts = path.split("\\.");
      int pathPartsIndex = 0;
      int elementNamePartsIndex = 0;
      boolean mismatch = false;
      while (pathPartsIndex < pathParts.length && elementNamePartsIndex < elementNameParts.length) {
        var pathPart = pathParts[pathPartsIndex];
        var elementNamePart = elementNameParts[elementNamePartsIndex];
        if (!pathPart.equals(elementNamePart)) {
          if (elementNamePart.endsWith("[x]")) {
            if (pathPart.equals(elementNamePart.substring(0, elementNamePart.length()-3)) && pathPartsIndex < pathParts.length - 1 && pathParts[pathPartsIndex+1].startsWith("ofType(")) {
              pathPartsIndex++;
            } else {
              mismatch = true;
            }
          } else {
            mismatch = true;
          }
        }
        pathPartsIndex++;
        elementNamePartsIndex++;
      }
      if (!mismatch && pathPartsIndex == pathParts.length && elementNamePartsIndex == elementNameParts.length) {
        return true;
      }
      // special case: recursive elements. If elementName refers to an element and that element is the tail of a recursion, and all the following names are the same as the name of the recursion, then this is valid
      // e.g.
      // (the path has to be at least as long as the context: otherwise every element above it matches too)
      if (!mismatch && pathParts.length >= elementNameParts.length) {
        ProfileUtilities.ElementDefinitionResolution defn = profileUtilities.findElementForPath(elementNameParts[0], elementName);
        if (defn != null && defn.getElement().hasContentReference()) {
          boolean isRecursing = true;
          for (int i = elementNameParts.length; i < pathParts.length; i++) {
            if (!defn.getElement().getName().equals(pathParts[i])) {
              isRecursing = false;
              break;
            }
          }
          if (isRecursing) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private boolean checkConformsToProfile(ValidationContext valContext, List<ValidationMessage> errors, Element resource, Element container, NodeStack stack, String extUrl, String expression, String pu, StructureDefinition sdT) {
    if (pu == null) {
      return true;
    }
    if (pu.equals("http://hl7.org/fhir/StructureDefinition/"+resource.fhirType())) {
      return true;
    }
    StructureDefinition sd =profileUtilities.findProfileStr(pu, sdT);
    if (!rule(valContext.getFrame(), errors, "2023-07-03", IssueType.UNKNOWN, container.line(), container.col(), stack.getLiteralPath(), sd != null,I18nConstants.EXTENSION_CONTEXT_UNABLE_TO_FIND_PROFILE, extUrl, expression)) {
      return false;
    } else if (sd.getType().equals(resource.fhirType())) {
      List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
      ValidationMode mode = new ValidationMode(ValidationInformation.ValidationReason.Expression, ValidationInformation.ProfileSource.FromExpression);
      validateResource(new ValidationContext(valContext.getFrame(), resource), valerrors, resource, resource, sd, IdStatus.OPTIONAL, new NodeStack(context, null, resource, valContext.getFrame().getSettings().getValidationLanguage()), ResourcePercentageLogger.untracked(), mode, false, false);
      boolean ok = true;
      List<ValidationMessage> record = new ArrayList<>();
      for (ValidationMessage v : valerrors) {
        ok = ok && !v.getLevel().isError();
        if (v.getLevel().isError() || v.isSlicingHint()) {
          record.add(v);
        }
      }
      return ok;
    } else {
      warning(valContext.getFrame(), errors, "2023-07-03", IssueType.UNKNOWN, container.line(), container.col(), stack.getLiteralPath(), false,
          I18nConstants.EXTENSION_CONTEXT_UNABLE_TO_CHECK_PROFILE, extUrl, expression, pu);
      return true;
    }
  }

  private List<StructureDefinitionContextComponent> fixContexts(String extUrl, List<StructureDefinitionContextComponent> list) {
    // the contexts are adjusted in copies, and it's the copies that are returned: the definition is shared with every
    // other validation, and frozen, if the context is sealed
    List<StructureDefinitionContextComponent> res = new ArrayList<>();
    for (StructureDefinitionContextComponent ctxt : list) {
      res.add(ctxt.copy(Base.COPY_NOTHING));
    }
    if (ExtensionDefinitions.EXT_FHIR_TYPE.equals(extUrl)) {
      res.get(0).setExpression("ElementDefinition.type");
    }
    // the history of this is a mess - see https://jira.hl7.org/browse/FHIR-13328
    // we in practice we will support it in either place, but the specification says on ElementDefinition, not on ElementDefinition.type
    // but this creates validation errors people can't fix all over the place if we don't do this.
    if ("http://hl7.org/fhir/StructureDefinition/regex".equals(extUrl)) {
      StructureDefinitionContextComponent e = new StructureDefinitionContextComponent();
      e.setExpression("ElementDefinition.type");
      e.setType(ExtensionContextType.ELEMENT);
      res.add(e);
    }
    if ("http://hl7.org/fhir/StructureDefinition/structuredefinition-normative-version".equals(extUrl)) {
      res.get(0).setExpression("Element"); // well, it can't be used anywhere but the list of places it can be used is quite long
    }
    if (!VersionUtilities.isThisOrLater("4.6", context.getFHIRVersion(), VersionUtilities.VersionPrecision.MINOR)) {
      if (Utilities.existsInList(extUrl, "http://hl7.org/fhir/StructureDefinition/capabilitystatement-expectation", "http://hl7.org/fhir/StructureDefinition/capabilitystatement-prohibited")) {
        res.get(0).setExpression("Element"); // well, they can't be used anywhere but the list of places they can be used is quite long        
      }
    }
    return res;
  }

  private String stripIndexes(String path) {
    boolean skip = false;
    StringBuilder b = new StringBuilder();
    for (char c : path.toCharArray()) {
      if (skip) {
        if (c == ']') {
          skip = false;
        }
      } else if (c == '[') {
        skip = true;
      } else {
        b.append(c);
      }
    }
    return b.toString();
  }

  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  @SuppressWarnings("rawtypes")
  public boolean checkFixedValue(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, org.hl7.fhir.model.core.Element fixed, String fixedSource, String propName, Element parent, boolean pattern, String context) {
    boolean ok = true;
    if ((fixed == null || fixed.isEmpty()) && focus == null) {
      ; // this is all good
    } else if ((fixed == null || fixed.isEmpty()) && focus != null) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, pattern, I18nConstants.PROFILE_VAL_NOTALLOWED, focus.getName(), (pattern ? "pattern" : "fixed value"));
    } else if (fixed != null && !fixed.isEmpty() && focus == null) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, parent == null ? -1 : parent.line(), parent == null ? -1 : parent.col(), path, false, I18nConstants.PROFILE_VAL_MISSINGELEMENT, propName, fixedSource);
    } else {
      Element source = sourceVersionValue(frame, fixed);
      if (source != null) {
        // the value as it was in the version of the content, compared with the content element by element
        return checkFixedElement(frame, errors, path, focus, source, fixedSource, propName, parent, pattern, context);
      }
      String value = focus.primitiveValue();
      if (fixed instanceof org.hl7.fhir.model.core.BooleanType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.BooleanType) fixed).asStringValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.BooleanType) fixed).asStringValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.IntegerType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.IntegerType) fixed).asStringValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.IntegerType) fixed).asStringValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.DecimalType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.DecimalType) fixed).asStringValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.DecimalType) fixed).asStringValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.Base64BinaryType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.Base64BinaryType) fixed).asStringValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.Base64BinaryType) fixed).asStringValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.InstantType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.InstantType) fixed).primitiveValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.InstantType) fixed).primitiveValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.CodeType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.CodeType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.CodeType) fixed).getValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.Enumeration)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.Enumeration) fixed).asStringValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.Enumeration) fixed).asStringValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.StringType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.StringType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.StringType) fixed).getValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.UriType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.UriType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.UriType) fixed).getValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.DateType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.DateType) fixed).primitiveValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.DateType) fixed).primitiveValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.TimeType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.TimeType) fixed).primitiveValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.TimeType) fixed).primitiveValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.DateTimeType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.DateTimeType) fixed).primitiveValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.DateTimeType) fixed).primitiveValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.OidType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.OidType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.OidType) fixed).getValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.UuidType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.UuidType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.UuidType) fixed).getValue(), context);
      else if (fixed instanceof org.hl7.fhir.model.core.IdType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(((org.hl7.fhir.model.core.IdType) fixed).getValue(), value), I18nConstants._DT_FIXED_WRONG, value, ((org.hl7.fhir.model.core.IdType) fixed).getValue(), context);
      else if (fixed instanceof Quantity)
        ok = checkQuantity(frame, errors, path, focus, (Quantity) fixed, fixedSource, pattern, context) && ok;
      else if (fixed instanceof Identifier)
        ok = checkIdentifier(frame, errors, path, focus, (Identifier) fixed, fixedSource, pattern, context);
      else if (fixed instanceof Coding)
        ok = checkCoding(frame, errors, path, focus, (Coding) fixed, fixedSource, pattern, context);
      else if (fixed instanceof CodeableConcept)
        ok = checkCodeableConcept(frame, errors, path, focus, (CodeableConcept) fixed, fixedSource, pattern, context);
      else if (fixed instanceof Period)
        ok = checkPeriod(frame, errors, path, focus, (Period) fixed, fixedSource, pattern, context);
      else if (fixed instanceof Range)
        ok = checkRange(frame, errors, path, focus, (Range) fixed, fixedSource, pattern, context);
      else if (fixed instanceof Ratio)
        ok = checkRatio(frame, errors, path, focus, (Ratio) fixed, fixedSource, pattern, context);
      else if (fixed instanceof SampledData)
        ok = checkSampledData(frame, errors, path, focus, (SampledData) fixed, fixedSource, pattern, context);
      else if (fixed instanceof Reference)
        ok = checkReference(frame, errors, path, focus, (Reference) fixed, fixedSource, pattern, context);
      else if (fixed instanceof org.hl7.fhir.model.core.PrimitiveType)
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(fixed.primitiveValue(), value), I18nConstants._DT_FIXED_WRONG, value, fixed.primitiveValue(), context);
      else
        ok = checkFixedValueByProperties(frame, errors, path, focus, fixed, fixedSource, pattern, context);
      List<Element> extensions = new ArrayList<Element>();
      focus.getNamedChildren("extension", extensions);
      if (fixed.getExtension().size() == 0) {
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, extensions.size() == 0 || pattern == true, I18nConstants.EXTENSION_EXT_FIXED_BANNED) && ok;
      } else if (rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, pattern ? extensions.size() >= fixed.getExtension().size() : extensions.size() == fixed.getExtension().size(), I18nConstants.EXTENSION_EXT_COUNT_MISMATCH, Integer.toString(fixed.getExtension().size()), Integer.toString(extensions.size()))) {
        for (Extension e : fixed.getExtension()) {
          Element ex = getExtensionByUrl(extensions, e.getUrl());
          if (rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, ex != null, I18nConstants.EXTENSION_EXT_COUNT_NOTFOUND, e.getUrl())) {
            ok = checkFixedValue(frame, errors, path, ex.getNamedChild("value", false), e.getValue(), fixedSource, "extension.value", ex, pattern, context) && ok;
          } else {
            ok = false;
          }
        }
      } else {
        ok = false;
      }
    }
    return ok;
  }

  private boolean checkIdentifier(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, ElementDefinition context) {
    boolean ok = true;
    String system = element.getNamedChildValue("system", false);
    ok = rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, system == null || isIdentifierSystemReferenceValid(system), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_IDENTIFIER_SYSTEM, system) && ok;
    if ("urn:ietf:rfc:3986".equals(system)) {
      String value = element.getNamedChildValue("value", false);
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, value == null || isAbsolute(value), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_IDENTIFIER_IETF_SYSTEM_VALUE, value) && ok; 
    }
    if ("https://tools.ietf.org/html/rfc4122".equals(system)) {
      String value = element.getNamedChildValue("value", false);
      if (value != null) {
        if (value.startsWith("urn:uuid:")) {
          warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_IDENTIFIER_IETF_SYSTEM_WRONG_3, value);
        } else if (UUIDUtilities.isValidUUID(value)) {
          warning(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false,  I18nConstants.TYPE_SPECIFIC_CHECKS_DT_IDENTIFIER_IETF_SYSTEM_WRONG_2, value);
        } else {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_IDENTIFIER_IETF_SYSTEM_WRONG_1, value) && ok;
        }
      }
    }
    return ok;
  }

  /**
   * A fixed value or pattern from a profile that was written in another version of FHIR was converted to this model
   * when it was loaded, and for some types the conversion changes the names and the structure (e.g. in R4, Dosage has
   * asNeededCodeableConcept and maxDosePerPeriod; here it is asNeededFor and safety.dosePerPeriod). The content is still as it
   * was written, so comparing it with the converted value reports elements as missing that are there.
   * 
   * The converters keep the value as it was with the converted value (see SourceVersionValue). If the content is in that
   * version, this is that value, read as content of that version, and it is what the content is compared with.
   * 
   * Not for primitives (the same text in every version), nor for the types that have their own method here: those are
   * the same in every version, and they stay with what they have always done (see SourceVersionValue.isKeptFor, which the
   * converters go by too). null if there's nothing to use
   */
  private Element sourceVersionValue(ValidationFrame frame, org.hl7.fhir.model.core.Element fixed) {
    if (fixed.isPrimitive() || !SourceVersionValue.isKeptFor(fixed.fhirType())) {
      return null;
    }
    Object data = fixed.getUserData(UserDataNames.SOURCE_VERSION_VALUE);
    if (!(data instanceof SourceVersionValue)) {
      return null;
    }
    SourceVersionValue source = (SourceVersionValue) data;
    if (!source.isForVersion(context.getFHIRVersion())) {
      return null;
    }
    // parsed with the context of this session, and kept in the session: the SourceVersionValue is shared with other sessions 
    Map<Object, Object> cache = frame.getSession().getSourceVersionElements();
    Object parsed = cache.get(source);
    if (parsed == null) {
      try {
        parsed = new org.hl7.fhir.services.elementmodel.JsonParser(context).parse(source.getJson(), source.getTypeName());
      } catch (Exception e) {
        log.debug("Unable to read the " + source.getVersion() + " form of a fixed value or pattern of type " + source.getTypeName() + ", so the converted value is used: " + e.getMessage());
        parsed = null;
      }
      if (parsed == null) {
        parsed = Boolean.FALSE; // it can't be read: the converted value is used, and this isn't tried again in this session
      }
      cache.put(source, parsed);
    }
    return parsed instanceof Element ? (Element) parsed : null;
  }

  /**
   * Compare a fixed value or pattern with the content, where both are content of the same version (see sourceVersionValue), 
   * element by element. The rules are those of checkFixedValueByProperties: for a pattern, everything in the pattern must be 
   * found in the content, and the content may have more; a repeating element of the pattern must match one of the repeats in 
   * the content. For a fixed value, the content must have the same elements, in the same order, and nothing else. 
   * Extensions are matched whatever order they are in.
   */
  private boolean checkFixedElement(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Element fixed, String fixedSource, String propName, Element parent, boolean pattern, String context) {
    if (focus == null) {
      return rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, parent == null ? -1 : parent.line(), parent == null ? -1 : parent.col(), path, false, I18nConstants.PROFILE_VAL_MISSINGELEMENT, propName, fixedSource);
    }
    boolean ok = true;
    if (fixed.isPrimitive() && fixed.primitiveValue() != null) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, check(fixed.primitiveValue(), focus.primitiveValue()), I18nConstants._DT_FIXED_WRONG, focus.primitiveValue(), fixed.primitiveValue(), context);
    } else if (fixed.isPrimitive() && !pattern) {
      // a fixed value that has no value, only extensions: the content can't have a value either. A pattern says nothing about it 
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, focus.primitiveValue() == null, I18nConstants.FIXED_VALUE_HAS_NO_VALUE, focus.primitiveValue(), fixedSource);
    }
    Map<String, List<Element>> fixedChildren = new LinkedHashMap<>();
    for (Element child : fixed.getChildList()) {
      if (!"id".equals(child.getName())) {
        fixedChildren.computeIfAbsent(child.getName(), k -> new ArrayList<>()).add(child);
      }
    }
    Set<Element> used = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Map.Entry<String, List<Element>> entry : fixedChildren.entrySet()) {
      String name = entry.getKey();
      List<Element> fixedValues = entry.getValue();
      // by the name as it is in the content: for a choice, that has the type in it (asNeededCodeableConcept). Element.getNamedChildren
      // looks for that only up to a number of children, and then by the name of the choice 
      List<Element> content = new ArrayList<>();
      for (Element child : focus.getChildList()) {
        if (name.equals(child.getName())) {
          content.add(child);
        }
      }
      used.addAll(content);
      String cpath = path + "." + name;
      boolean extension = Utilities.existsInList(name, "extension", "modifierExtension");
      if (!fixedValues.get(0).getProperty().isList()) {
        ok = checkFixedElement(frame, errors, cpath, content.isEmpty() ? null : content.get(0), fixedValues.get(0), fixedSource, name, focus, pattern, context) && ok;
      } else if (!pattern && !rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, content.size() == fixedValues.size(), I18nConstants.FIXED_TYPE_CHECKS_DT_COUNT, 
          Integer.toString(fixedValues.size()), Integer.toString(content.size()), name)) {
        ok = false;
      } else if (pattern || extension) {
        // for a fixed value, each of the repeats in the content is the match for one of the fixed repeats, and not for two of them
        Set<Element> matched = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Element fv : fixedValues) {
          boolean found = false;
          List<ValidationMessage> allErrorsFixed = new ArrayList<>();
          for (int j = 0; j < content.size() && !found; ++j) {
            if (!pattern && matched.contains(content.get(j))) {
              continue;
            }
            List<ValidationMessage> errorsFixed = new ArrayList<>();
            checkFixedElement(frame, errorsFixed, cpath, content.get(j), fv, fixedSource, name, focus, pattern, context);
            if (!hasErrors(errorsFixed)) {
              found = true;
              matched.add(content.get(j));
            } else {
              errorsFixed.stream().filter(t -> t.getLevel().ordinal() >= IssueSeverity.ERROR.ordinal()).forEach(t -> allErrorsFixed.add(t));
            }
          }
          if (!found && extension) {
            ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, false, I18nConstants.EXTENSION_EXT_COUNT_NOTFOUND, fv.getNamedChildValue("url", false)) && ok;
          } else if (!found) {
            ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, false, I18nConstants.PATTERN_CHECK_STRING, 
              fv.isPrimitive() ? fv.primitiveValue() : name, fixedSource, allErrorsFixed) && ok;
          }
        }
      } else {
        for (int i = 0; i < content.size(); i++) {
          ok = checkFixedElement(frame, errors, cpath, content.get(i), fixedValues.get(i), fixedSource, name, focus, pattern, context) && ok;
        }
      }
    }
    if (!pattern) {
      for (Element child : focus.getChildList()) {
        if (!used.contains(child) && !"id".equals(child.getName())) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, child.line(), child.col(), path + "." + child.getName(), false, I18nConstants.FIXED_VALUE_ELEMENT_NOT_ALLOWED, child.getName(), fixedSource) && ok;
        }
      }
    }
    return ok;
  }

  private static final String[] QUANTITY_TYPES = { "Quantity", "Duration", "Age", "Count", "Distance", "SimpleQuantity" };

  /**
   * Compare a fixed value or pattern of a complex type with the content, property by property, for the 
   * types that have no method of their own. For a pattern, everything in the pattern must be found in the 
   * content, and the content may have more; a repeating element of the pattern must match one of the 
   * repeats in the content. For a fixed value, the content must have the same elements, in the same order, 
   * and nothing else. Extensions are left to the caller.
   */
  private boolean checkFixedValueByProperties(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Base fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    Set<Element> used = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Property p : fixed.getChildren()) {
      String name = p.getName();
      if ("id".equals(name) || "extension".equals(name)) {
        continue;
      }
      List<org.hl7.fhir.model.core.Element> fixedValues = new ArrayList<>();
      for (Base v : p.getValues()) {
        if (v instanceof org.hl7.fhir.model.core.Element && !v.isEmpty()) {
          fixedValues.add((org.hl7.fhir.model.core.Element) v);
        }
      }
      if (fixedValues.isEmpty()) {
        continue; // for a fixed value, content that has this element is reported below 
      }
      String contentName = name;
      List<Element> content = new ArrayList<>();
      if (name.endsWith("[x]")) {
        contentName = name.substring(0, name.length() - 3) + Utilities.capitalize(fixedValues.get(0).fhirType());
        focus.getNamedChildren(contentName, content);
        if (content.isEmpty() && Utilities.existsInList(fixedValues.get(0).fhirType(), QUANTITY_TYPES)) {
          // the types that are profiles of Quantity were all Quantity in the early versions (e.g. boundsQuantity in DSTU2,
          // which is boundsDuration in the R6 model that the fixed value is in)
          for (String qt : QUANTITY_TYPES) {
            String alt = name.substring(0, name.length() - 3) + qt;
            focus.getNamedChildren(alt, content);
            if (!content.isEmpty()) {
              contentName = alt;
              break;
            }
          }
        }
      } else {
        focus.getNamedChildren(name, content);
        if (content.isEmpty()) {
          // the fixed value is in the R6 model, and the content might be an earlier version, where 
          // the element was a choice (e.g. Dosage.asNeeded[x])
          String typed = name + Utilities.capitalize(fixedValues.get(0).fhirType());
          focus.getNamedChildren(typed, content);
          if (!content.isEmpty()) {
            contentName = typed;
          }
        }
      }
      used.addAll(content);
      String cpath = path + "." + contentName;
      if (!p.isList()) {
        ok = checkFixedValue(frame, errors, cpath, content.isEmpty() ? null : content.get(0), fixedValues.get(0), fixedSource, contentName, focus, pattern, context) && ok;
      } else if (pattern) {
        for (org.hl7.fhir.model.core.Element fv : fixedValues) {
          boolean found = false;
          List<ValidationMessage> allErrorsFixed = new ArrayList<>();
          for (int j = 0; j < content.size() && !found; ++j) {
            List<ValidationMessage> errorsFixed = new ArrayList<>();
            checkFixedValue(frame, errorsFixed, cpath, content.get(j), fv, fixedSource, contentName, focus, pattern, context);
            if (!hasErrors(errorsFixed)) {
              found = true;
            } else {
              errorsFixed.stream().filter(t -> t.getLevel().ordinal() >= IssueSeverity.ERROR.ordinal()).forEach(t -> allErrorsFixed.add(t));
            }
          }
          if (!found) {
            ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, false, I18nConstants.PATTERN_CHECK_STRING, 
              fv.isPrimitive() ? fv.primitiveValue() : contentName, fixedSource, allErrorsFixed) && ok;
          }
        }
      } else if (rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, focus.line(), focus.col(), path, content.size() == fixedValues.size(), I18nConstants.FIXED_TYPE_CHECKS_DT_COUNT, 
          Integer.toString(fixedValues.size()), Integer.toString(content.size()), contentName)) {
        for (int i = 0; i < content.size(); i++) {
          ok = checkFixedValue(frame, errors, cpath, content.get(i), fixedValues.get(i), fixedSource, contentName, focus, pattern, context) && ok;
        }
      } else {
        ok = false;
      }
    }
    if (!pattern) {
      for (Element child : focus.getChildList()) {
        if (!used.contains(child) && !Utilities.existsInList(child.getName(), "id", "extension")) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.VALUE, child.line(), child.col(), path + "." + child.getName(), false, I18nConstants.FIXED_VALUE_ELEMENT_NOT_ALLOWED, child.getName(), fixedSource) && ok;
        }
      }
    }
    return ok;
  }

  private boolean checkIdentifier(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Identifier fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".use", focus.getNamedChild("use", false), fixed.getUseElement(), fixedSource, "use", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".type", focus.getNamedChild(TYPE, false), fixed.getType(), fixedSource, TYPE, focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".system", focus.getNamedChild("system", false), fixed.getSystemElement(), fixedSource, "system", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".value", focus.getNamedChild("value", false), fixed.getValueElement(), fixedSource, "value", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".period", focus.getNamedChild("period", false), fixed.getPeriod(), fixedSource, "period", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".assigner", focus.getNamedChild("assigner", false), fixed.getAssigner(), fixedSource, "assigner", focus, pattern, context) && ok;
    return ok;
  }

  private boolean checkPeriod(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Period fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".start", focus.getNamedChild("start", false), fixed.getStartElement(), fixedSource, "start", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".end", focus.getNamedChild("end", false), fixed.getEndElement(), fixedSource, "end", focus, pattern, context) && ok;
    return ok;
  }

  /**
   * What the policy advisor wants done with a canonical reference. For one that points outside the resource, it is
   * told which element in which profile the reference is validated against. For one that points to a contained
   * resource, it is asked as it always has been: the default for references to contained resources (validate them)
   * is for references, not for canonicals
   */
  private ReferenceValidationPolicy policyForCanonical(ValidationContext valContext, StructureDefinition profile, ElementDefinition definition, String path, String url,
      IValidationPolicyAdvisor.ReferenceDestinationType refType) {
    if (refType == IValidationPolicyAdvisor.ReferenceDestinationType.EXTERNAL) {
      return policyAdvisor.policyForReference(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), profile, definition, path, url, refType);
    } else {
      return policyAdvisor.policyForReference(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), path, url, refType);
    }
  }

  private boolean checkPrimitive(ValidationContext valContext, List<ValidationMessage> errors, String path, String type, ElementDefinition context, Element e, StructureDefinition profile,
                                 NodeStack node, NodeStack parentNode, Element resource) throws FHIRException {
    boolean ok = true;

    // sanity check. The only children allowed are id and extension, but value might slip through in some circumstances. 
    for (Element child : e.getChildList()) {
      ok = rule(valContext.getFrame(), errors, "2024-02-28", IssueType.INVALID, child.line(), child.col(), path, !"value".equals(child.getName()), I18nConstants.ILLEGAL_PROPERTY, "value") && ok;
    }

    final String elementValue = e.primitiveValue();
    if (isBlank(elementValue)) {
      if (elementValue == null)
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, e.hasChildren(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_VALUEEXT) && ok;
      else if (elementValue.length() == 0)
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, e.hasChildren(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_NOTEMPTY) && ok;
      else if (Utilities.isAllWhitespace(elementValue)) {
        if (!Utilities.existsInList(type, "string", "markdown") || isElementId(context)) {
          // only a string or a markdown can be just white space (and that is not recommended): for every other
          // type, white space is not a value
          ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_WS_INVALID, type) && ok;
        } else if (e.getFormat() == FhirFormat.XML || e.getFormat() == FhirFormat.TURTLE) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, e.line(), e.col(), path, e.hasChildren(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_WS_XML);
        } else {
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, e.line(), e.col(), path, e.hasChildren(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_WS_OTHER);
        }
      }
      if (context.hasBinding() && context.getBinding().getStrength() == BindingStrength.REQUIRED) {
        // if there's a x-version extension, what we say is different
        // todo: should this be a setting?
        Element ex = getCrossVersionExtensionWithCode(e);
        if (ex != null) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, e.line(), e.col(), path, false , I18nConstants.Terminology_TX_Code_ValueSet_XVER_SOURCE, ex.getNamedChildValue("value"), ex.getNamedChildValue("url"));
        } else {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, e.line(), e.col(), path, false, I18nConstants.Terminology_TX_Code_ValueSet_MISSING) && ok;
        }
      }
      ok = rule(valContext.getFrame(), errors, "2023-06-18", IssueType.INVALID, e.line(), e.col(), path, !context.getMustHaveValue(), I18nConstants.PRIMITIVE_MUSTHAVEVALUE_MESSAGE, context.getId(), profile.getVersionedUrl()) && ok;
      if (context.hasValueAlternatives()) {
        boolean found = false;
        CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
        for (CanonicalType ct : context.getValueAlternativesList()) {
          found = found || e.hasExtension(ct.getValue());
          b.append(ct.getValue());
        }
        ok = rulePlural(valContext.getFrame(), errors, "2023-06-18", IssueType.INVALID, e.line(), e.col(), path, found, context.getValueAlternativesList().size(), I18nConstants.PRIMITIVE_VALUE_ALTERNATIVES_MESSAGE, context.getId(), profile.getVersionedUrl(), b.toString()) && ok;
      }
      return ok;
    } else {
      boolean hasBiDiControls = UnicodeUtilities.hasBiDiChars(elementValue);
      if (hasBiDiControls) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, e.line(), e.col(), path, !valContext.getFrame().getSettings().isNoUnicodeBiDiControlChars(), I18nConstants.UNICODE_BIDI_CONTROLS_CHARS_DISALLOWED, UnicodeUtilities.replaceBiDiChars(elementValue))) {
          String msg = UnicodeUtilities.checkUnicodeWellFormed(elementValue);
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, msg == null, I18nConstants.UNICODE_BIDI_CONTROLS_CHARS_MATCH, msg);
        } else {
          ok = false;
        }
      }
      // this runs on every primitive, so only make the set when there's a bad character
      Set<String> badChars = Collections.emptySet();
      for (int i = 0; i < elementValue.length(); i++) {
        char ch = elementValue.charAt(i);
        if (ch < 32 && !(ch == '\r' || ch == '\n' || ch == '\t')) {
          // can't get to here with xml - the parser fails if you try
          if (badChars.isEmpty()) {
            badChars = new HashSet<>();
          }
          badChars.add(Integer.toHexString(ch));
        }
      }
      warningPlural(valContext.getFrame(), errors, "2023-07-26", IssueType.INVALID, e.line(), e.col(), path, badChars.isEmpty(), badChars.size(), I18nConstants.UNICODE_XML_BAD_CHARS, badChars.toString());      
    }
    
    if (valContext.isMatchetype() && elementValue.startsWith("$")) {
      switch (elementValue) {
      case "$semver$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "code"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$url$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "url", "uri", "uuid", "oid", "canonical"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$token$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "code"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$string$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "string"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$date$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "date", "dateTime"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$version$":
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "code"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$id$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "id"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$instant$": 
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "dateTime", "instant"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$uuid$":
        warning(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, Utilities.existsInList(type, "url", "uri", "uuid", "canonical"), I18nConstants.RESOURCE_MATCHETYPE_SUSPECT_TYPE, type, elementValue);
        break;
      case "$$":
        break;
      default:
        if (elementValue.startsWith("$external:")) {

        } else if (elementValue.startsWith("$choice:")) {

        } else if (elementValue.startsWith("$fragments:")) {

        } else {
          rule(valContext.getFrame(), errors, "2025-01-28", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.RESOURCE_MATCHETYPE_UNKNOWN_PATTERN, elementValue);
        }
      }
    } else {
      if (context.hasExtension(ExtensionDefinitions.EXT_MIN_LENGTH) && e.hasPrimitiveValue()) {
        int length = elementValue.length();
        BigDecimal specE = readNumberExtension(context, ExtensionDefinitions.EXT_MIN_LENGTH);
        int spec = specE == null ? 0 : specE.intValue();
        ok = rule(valContext.getFrame(), errors, "2024-11-02", IssueType.INVALID, e.line(), e.col(), path, length >= spec, I18nConstants.PRIMITIVE_TOO_SHORT, length, spec) && ok;
      }
      // the id of an element (not of a resource: that has its own rules) can be any string with no spaces in it
      if (isElementId(context)) {
        ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, e.line(), e.col(), path, !containsWhitespace(elementValue), I18nConstants.ELEMENT_ID_WHITESPACE, elementValue) && ok;
      }
      // maxLength applies to a value of any primitive type
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxLength() || context.getMaxLength() == 0 || elementValue.length() <= context.getMaxLength(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_LENGTH, context.getMaxLength()) && ok;
      String regex = context.getExtensionString(ExtensionDefinitions.EXT_REGEX);
      // there's a messy history here - this extension snhould only be on the element definition itself, but for historical reasons 
      //( see task 13328) it might also be found on one the types: that one is used if the element has none
      if (regex == null) {
        for (TypeRefComponent tr : context.getTypeList()) {
          if (tr.hasExtension(ExtensionDefinitions.EXT_REGEX)) {
            regex = tr.getExtensionString(ExtensionDefinitions.EXT_REGEX);
            break;
          }
        }      
      }
      if (regex != null) {
        try {
          boolean matches = RegexTimeout.matches(elementValue, regex);
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, matches, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_REGEX, elementValue, regex) && ok;
        } catch (java.util.concurrent.TimeoutException te) {
          ok = rule(valContext.getFrame(), errors, "2026-04-30", IssueType.EXCEPTION, e.line(), e.col(), path, false, I18nConstants.REGEX_MATCH_TIMED_OUT, regex) && ok;
        } catch (java.util.regex.PatternSyntaxException pe) {
          // the regex in the definition is not valid
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_REGEX_EXCEPTION, regex, e.fhirType(), pe.getMessage()) && ok;
        }
      }

      if (!"xhtml".equals(type)) {
        if (valContext.getFrame().getSettings().isSecurityChecks()) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !HTMLUtilities.containsHtmlTags(elementValue), I18nConstants.SECURITY_STRING_CONTENT_ERROR) && ok;
        } else if (!"markdown".equals(type)){
          if (parentNode == null || parentNode.getElement() == null || !"Extension".equals(parentNode.getElement().fhirType()) ||
              !ExtensionDefinitions.EXT_XHTML_RENDERING.equals(parentNode.getElement().getNamedChildValue("url"))) {
            hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !HTMLUtilities.containsHtmlTags(elementValue), I18nConstants.SECURITY_STRING_CONTENT_WARNING);
          }
        }
      }


      if (type.equals("boolean")) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, "true".equals(elementValue) || "false".equals(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BOOLEAN_VALUE) && ok;
      }
      if (type.equals("uri") || type.equals("oid") || type.equals("uuid") || type.equals("url") || type.equals("canonical")) {
        String url = elementValue;
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !url.startsWith("oid:"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URI_OID) && ok;
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !url.startsWith("uuid:"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URI_UUID) && ok;
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, url.equals(Utilities.trimWS(url).replace(" ", ""))
            // work around an old invalid example in a core package
            || "http://www.acme.com/identifiers/patient or urn:ietf:rfc:3986 if the Identifier.value itself is a full uri".equals(url), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URI_WS, url) && ok;

        if (type.equals("oid")) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, url.startsWith("urn:oid:"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_OID_START) && ok;
        }
        if (type.equals("uuid")) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, url.startsWith("urn:uuid:"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_UUID_STRAT) && ok;
        }
        if (type.equals("canonical")) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, url.startsWith("#") || Utilities.isAbsoluteUrl(url), I18nConstants.TYPE_SPECIFIC_CHECKS_CANONICAL_ABSOLUTE, url) && ok;        
        }

        if (url.startsWith("urn:uuid:")) {

          String s = url;
          if (s.contains("#")) {
            s = s.substring(0, s.indexOf("#"));
          }
          if (type.equals("canonical") && s.contains("|")) {
            s = s.substring(0, s.lastIndexOf("|")); 
          }
          s = s.substring(9);
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, UUIDUtilities.isValidUUID(s), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_UUID_VALID, s) && ok;
        }
        if (url.startsWith("urn:oid:")) {
          String oidPortion = url.substring(8);
          if ("canonical".equals(type) && oidPortion.contains("|")) {
            oidPortion = oidPortion.substring(0, oidPortion.indexOf("|"));
          }
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path,
              // OIDs roots shorter than 4 chars are almost never valid for namespaces except for 1.3.x
            OIDUtilities.isValidOID(oidPortion) && ((oidPortion.lastIndexOf('.') >= 4 || oidPortion.startsWith("1.3"))),
              I18nConstants.TYPE_SPECIFIC_CHECKS_DT_OID_VALID, oidPortion) && ok;
        }

        if (isCanonicalURLElement(e, node)) {
          // we get to here if this is a defining canonical URL (e.g. CodeSystem.url)
          // the URL must be an IRI if present
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, Utilities.isAbsoluteUrl(url), 
              node.isContained() ? I18nConstants.TYPE_SPECIFIC_CHECKS_CANONICAL_CONTAINED : I18nConstants.TYPE_SPECIFIC_CHECKS_CANONICAL_ABSOLUTE, url) && ok;                  
        } else if (!e.getProperty().getDefinition().getPath().equals("Bundle.entry.fullUrl")) { // we don't check fullUrl here; it's not a reference, it's a definition. It'll get checked as part of checking the bundle
          ok = validateReference(valContext, errors, path, type, context, e, parentNode == null ? null : parentNode.getElement(), url, e, profile) && ok;
        }
      }
      // (the id of a resource has its own check, and the id of an element its own rule: any string with no spaces)
      if (type.equals(ID) && !"Resource.id".equals(context.getBase().getPath()) && !isElementId(context)) {
        // work around an old issue with ElementDefinition.id
        if (!context.getPath().equals("ElementDefinition.id")) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, FormatUtilities.isValidId(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ID_VALID, elementValue) && ok;
        }
      }
      if (type.equalsIgnoreCase("string") && e.hasPrimitiveValue()) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, elementValue.length() > 0, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_NOTEMPTY)) {
          if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !Utilities.isAllWhitespace(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_STRING_WS_ALL, prepWSPresentation(elementValue))) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, Utilities.trimProhibitedWS(elementValue).equals(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_STRING_WS, prepWSPresentation(elementValue));
          }
          if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, elementValue.length() <= 1048576, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_STRING_LENGTH)) {
          } else {
            ok = false;
          }
        } else {
          ok = false;
        }
      }
      if (type.equals("dateTime")) {
        boolean dok = ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path,
            DATETIME_FORMAT.matcher(elementValue).matches(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_VALID, elementValue) && ok;
        if (isCoreDefinition(profile) || (ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES) != null && ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES).contains("tz-for-time"))) {
          dok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !hasTime(elementValue) || hasTimeZone(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_TZ) && dok;
        }
        if (dok) {
          dok = checkMinMaxValueDateTime(valContext.getFrame(), errors, path, context, e, node) && dok;
        }
        if (dok) {
          try {
            // (the date is checked here, by the calendar of ISO 8601, and not by parsing it into the model, whose
            // calendar is not that one for dates before 1582)
            dok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, e.line(), e.col(), path, isCalendarDate(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_NOT_IN_CALENDAR, elementValue) && dok;
            if (isCoreDefinition(profile) || ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES) == null || ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES).contains("year-valid")) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, yearIsValid(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_REASONABLE, elementValue);
            }
          } catch (Exception ex) {
            rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_VALID, ex.getMessage());
            dok = false;
          }
        }
        ok = ok && dok;
      }
      if (type.equals("time")) {
        boolean timeValid = TIME_FORMAT.matcher(elementValue).matches();
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, timeValid, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_TIME_VALID, elementValue) && ok;
        if (ok) {
          try {
            TimeType v = ObjectConverter.readAsTime(e);
            ok = rule(valContext.getFrame(), errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueTimeType() || !context.getMaxValueTimeType().hasValue() || !context.getMaxValueTimeType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, (context.hasMaxValueTimeType() ? context.getMaxValueTimeType().primitiveValue() : "")) && ok;
            ok = rule(valContext.getFrame(), errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMinValueTimeType() || !context.getMinValueTimeType().hasValue() || !context.getMinValueTimeType().after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_LT, (context.hasMinValueTimeType() ? context.getMinValueTimeType().primitiveValue() : "")) && ok;
          } catch (Exception ex) {
            ok = false;
            rule(valContext.getFrame(), errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_TIME_VALID_CAUSE, elementValue, ex.getMessage());
          }
        }
        try {
          new TimeType(elementValue);
        } catch (Exception ex) {
          rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_TIME_VALID, elementValue, ex.getMessage());
          ok = false;
        }
      }
      if (type.equals("date")) {
        boolean dok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, DATE_FORMAT.matcher(elementValue).matches(),
          I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_VALID, elementValue);
        if (dok) {
          dok = checkMinMaxValueDate(valContext.getFrame(), errors, path, context, e, node) && dok;
        }
        if (dok) {
          try {
            dok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, e.line(), e.col(), path, isCalendarDate(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_NOT_IN_CALENDAR, elementValue) && dok;
            if (isCoreDefinition(profile) || (ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES) != null && ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES).contains("year-valid"))) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, yearIsValid(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_REASONABLE, elementValue);
            }
          } catch (Exception ex) {
            rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_VALID, ex.getMessage());
            dok = false;
          }
        }
        ok = ok && dok;
      }
      if (type.equals("base64Binary")) {
        if (isNotBlank(elementValue)) {
          // the content is read once, but what was found is reported every time: the messages of one pass can be dropped
          if (!valContext.getFrame().getBase64Checks().containsKey(e)) {
            valContext.getFrame().getBase64Checks().put(e, Base64Util.checkBase64(elementValue));
            if (Base64Util.base64HasWhitespace(elementValue)) {
              valContext.getFrame().getBase64WithWhitespace().add(e);
            }
          }
          Base64Util.Base64Issue b64 = valContext.getFrame().getBase64Checks().get(e);
          boolean bok = b64 == null;
          if (!bok) {
            String value = elementValue.length() < 100 ? elementValue : "(snip)";
            String why;
            switch (b64.getProblem()) {
            case BAD_CHARACTER: why = this.context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_BAD_CHAR, String.valueOf(b64.getCharacter()), b64.getPosition()); break;
            case PADDING_NOT_AT_END: why = this.context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_PADDING_MIDDLE, b64.getPosition()); break;
            case TOO_MUCH_PADDING: why = this.context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_PADDING_COUNT); break;
            default: why = this.context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_LENGTH, b64.getPosition()); break;
            }
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_VALID, value, why) && ok;
          }
          // (white space is reported whether or not the rest is valid)
          boolean wsok = !valContext.getFrame().getBase64WithWhitespace().contains(e);
          // R5+ says base64Binary content "does not include any whitespace or line feeds, but reading applications
          // should ignore whitespace characters". That is not SHALL NOT, so it's a warning in all versions, but
          // the language is stronger from R5 on
          if (VersionUtilities.isR5Plus(this.context.getFHIRVersion())) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, wsok, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_NO_WS_ERROR);
          } else {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, wsok, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_NO_WS_WARNING);
          }
          BigDecimal maxSize = bok ? readNumberExtension(context, ExtensionDefinitions.EXT_MAX_SIZE) : null; // maxSize is a decimal
          if (maxSize != null) {
            int size = Base64Util.countBase64DecodedBytes(elementValue);
            long def = maxSize.longValue();
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, e.line(), e.col(), path, size <= def, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_BASE64_TOO_LONG, size, def) && ok;
          }
        }
      }
      if (type.equals("integer") || type.equals("unsignedInt") || type.equals("positiveInt")) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, Utilities.isInteger(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_VALID, elementValue)) {
          Integer v = Integer.valueOf(e.getValue());
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueIntegerType() || !context.getMaxValueIntegerType().hasValue() || (context.getMaxValueIntegerType().getValue() >= v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_GT, (context.hasMaxValueIntegerType() ? context.getMaxValueIntegerType().primitiveValue() : "")) && ok;
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !context.hasMinValueIntegerType() || !context.getMinValueIntegerType().hasValue() || (context.getMinValueIntegerType().getValue() <= v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_LT, (context.hasMinValueIntegerType() ? context.getMinValueIntegerType().primitiveValue() : "")) && ok;
          if (type.equals("unsignedInt"))
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, v >= 0, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_LT0) && ok;
          if (type.equals("positiveInt"))
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, v > 0, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_LT1) && ok;
        } else {
          ok = false;
        }
      }
      if (type.equals("integer64")) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, Utilities.isLong(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER64_VALID, elementValue)) {
          Long v = Long.valueOf(e.getValue());
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueInteger64Type() || !context.getMaxValueInteger64Type().hasValue() || (context.getMaxValueInteger64Type().getValue() >= v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_GT, (context.hasMaxValueInteger64Type() ? context.getMaxValueInteger64Type().primitiveValue() : "")) && ok;
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, !context.hasMinValueInteger64Type() || !context.getMinValueInteger64Type().hasValue() || (context.getMinValueInteger64Type().getValue() <= v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INTEGER_LT, (context.hasMinValueInteger64Type() ? context.getMinValueInteger64Type().primitiveValue() : "")) && ok;
        } else {
          ok = false;
        }
      }
      if (type.equals("decimal")) {
        DecimalStatus ds = Utilities.checkDecimal(elementValue, true, false);
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, ds == DecimalStatus.OK || ds == DecimalStatus.RANGE, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_VALID, elementValue)) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.VALUE, e.line(), e.col(), path, ds != DecimalStatus.RANGE, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_RANGE, elementValue);
          try {
            String v = e.getValue(); // compared as a BigDecimal: the UCUM Decimal doesn't read all the forms a FHIR decimal can have (e.g. 1E+3)
            if (context.hasMaxValueDecimalType() && context.getMaxValueDecimalType().hasValue()) {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, checkDecimalMaxValue(v, context.getMaxValueDecimalType().getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_GT, context.getMaxValueDecimalType().primitiveValue()) && ok;
            } else if (context.hasMaxValueIntegerType() && context.getMaxValueIntegerType().hasValue()) {
              // users can also provide a max integer type. It's not clear whether that's actually valid, but we'll check for it anyway
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, checkDecimalMaxValue(v, new BigDecimal(context.getMaxValueIntegerType().getValue())), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_GT, context.getMaxValueIntegerType().primitiveValue()) && ok;
            }

            if (context.hasMinValueDecimalType() && context.getMinValueDecimalType().hasValue()) {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, checkDecimalMinValue(v, context.getMinValueDecimalType().getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_LT, context.getMinValueDecimalType().primitiveValue()) && ok;
            } else if (context.hasMinValueIntegerType() && context.getMinValueIntegerType().hasValue()) {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, checkDecimalMinValue(v, new BigDecimal(context.getMinValueIntegerType().getValue())), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_LT, context.getMinValueIntegerType().primitiveValue()) && ok;
            }
          } catch (Exception ex) {
            // should never happen?
          }
        } else {
          ok = false;
        }

        BigDecimal maxDecimals = readNumberExtension(context, ExtensionDefinitions.EXT_MAX_DECIMALS);
        if (maxDecimals != null) {
          int dp = decimalPlaces(elementValue);
          int def = maxDecimals.intValue();
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, e.line(), e.col(), path, dp <= def, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_CHARS, dp, def) && ok;
        }
      }
      if (type.equals("instant")) {
        boolean dok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path,
            INSTANT_FORMAT.matcher(elementValue).matches(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_REGEX, elementValue);
        if (dok) {
          dok = checkMinMaxValueDateTime(valContext.getFrame(), errors, path, context, e, node) && dok;
        }

        if (dok) {
          try {
            dok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, e.line(), e.col(), path, isCalendarDate(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_NOT_IN_CALENDAR, elementValue) && dok;
            if (isCoreDefinition(profile) || (ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES) != null && ExtensionUtilities.readStringExtension(context, ExtensionDefinitions.EXT_DATE_RULES).contains("year-valid"))) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, yearIsValid(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_REASONABLE, elementValue);
            }
          } catch (Exception ex) {
            rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_INSTANT_VALID, ex.getMessage());
            dok = false;
          }
        }
        ok = ok && dok;
      }

      if (type.equals("code")) {
        // Technically, a code is restricted to string which has at least one character and no leading or trailing whitespace, and where there is no whitespace
        // other than single spaces in the contents
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, passesCodeWhitespaceRules(elementValue), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CODE_WS, elementValue) && ok;
      }

      if (context.hasBinding() && node.checks(IValidationPolicyAdvisor.ElementValidationAction.Bindings)) {
        // special cases
        if ("StructureDefinition.type".equals(context.getPath()) && "http://hl7.org/fhir/StructureDefinition/StructureDefinition".equals(profile.getUrl())) {
          ok = checkTypeValue(valContext.getFrame(), errors, path, e, parentNode.getElement());
        } else {
          ok = checkPrimitiveBinding(valContext, errors, path, type, context, e, profile, node) && ok;
        }
      }

      if (type.equals("markdown") && valContext.getFrame().getSettings().getHtmlInMarkdownCheck() != HtmlInMarkdownCheck.NONE) {
        if (!(path.endsWith(".comment") && parentNode.getElement().getNamedChildValue("path") != null && parentNode.getElement().getNamedChildValue("path").endsWith(".text.div"))) {
          // only html as the markdown's own rules read it: preProcess() also escapes text that a browser would read as a
          // tag but CommonMark doesn't (e.g. SMART scopes, <patient|user|system>/Observation.rs), and that's shown as text
          String html = MarkDownProcessor.firstHtml(elementValue);
          if (html != null) {
            html = html.trim();
            if (!warningOrError(valContext.getFrame(), valContext.getFrame().getSettings().getHtmlInMarkdownCheck() == HtmlInMarkdownCheck.ERROR, errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_MARKDOWN_HTML, html.length() > 2 ? html.substring(0, 2) : html)) {
              ok = (valContext.getFrame().getSettings().getHtmlInMarkdownCheck() != HtmlInMarkdownCheck.ERROR) && ok;
            }
          }
        }
      }
      if (type.equals("xhtml")) {
        XhtmlNode xhtml = e.getXhtml();
        if (xhtml != null) { // if it is null, this is an error already noted in the parsers
          ok = checkXhtml(valContext, errors, path, e, xhtml, node, resource) && ok;
        }
      }

      if (context.hasFixed() && node.checks(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
        ok = checkFixedValue(valContext.getFrame(), errors, path, e, context.getFixed(), profile.getVersionedUrl(), context.getSliceName(), null, false, profile.getVersionedUrl()+"#"+context.getId()) && ok;
      }
      if (context.hasPattern() && node.checks(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
        ok = checkFixedValue(valContext.getFrame(), errors, path, e, context.getPattern(), profile.getVersionedUrl(), context.getSliceName(), null, true, profile.getVersionedUrl()+"#"+context.getId()) && ok;
      }

      if (ok && !ID_EXEMPT_LIST.contains(e.fhirType())) { // ids get checked elsewhere
        String regext = FHIRPathExpressionFixer.fixRegex(getRegexFromType(e.fhirType()));
        if (regext != null) {
          try {
            String ptFmt = null;
            if (e.getProperty().getDefinition().hasExtension(ExtensionDefinitions.EXT_DATE_FORMAT)) {
              ptFmt = convertForDateFormatToExternal(ExtensionUtilities.readStringExtension(e.getProperty().getDefinition(), ExtensionDefinitions.EXT_DATE_FORMAT), elementValue);
            }
            try {
              boolean matches = RegexTimeout.matches(elementValue, regext) || (ptFmt != null && RegexTimeout.matches(ptFmt,regext));
              if (!matches) {
                if (ptFmt == null) {
                  ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, matches, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_REGEX_TYPE, elementValue, e.fhirType(), regext) && ok;
                } else {
                  ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, matches, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_REGEX_TYPE_ALT, elementValue, ptFmt, e.fhirType(), regext) && ok;
                }
              }
            } catch (TimeoutException te) {
              ok = rule(valContext.getFrame(), errors, "2026-04-30", IssueType.EXCEPTION, e.line(), e.col(), path, false, I18nConstants.REGEX_MATCH_TIMED_OUT, regex) && ok;
            }
          } catch (Throwable ex) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_PRIMITIVE_REGEX_EXCEPTION, regext, e.fhirType(), ex.getMessage()) && ok;          
          }
        }
      }
    }
    // for nothing to check
    return ok;
  }

  private Element getCrossVersionExtensionWithCode(Element e) {
    for (Element child : e.getChildList()) {
      if (child.getName().equals("extension") && xverManager.matchingUrl(child.getNamedChildValue("url"))) {
        return child;
      }
    }
    return null;
  }

  private boolean checkMinMaxValueDate(ValidationFrame frame, List<ValidationMessage> errors, String path, ElementDefinition context, Element e, NodeStack node) {
    boolean dok = true;
    try {
      DateTimeType v = ObjectConverter.readAsDateTime(e);
      if (context.hasMaxValue()) {
        if (context.hasMaxValueDateType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMaxValueDateType().hasValue() ||
            !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue()) && dok;
        } else if (context.hasMaxValueQuantity()) {
          Quantity qty = context.getMaxValueQuantity();
          String qtyString = (qty.hasComparator() ? qty.getComparator().toCode() : "") + qty.getValueElement().primitiveValue()+("http://unitsofmeasure.org".equals(qty.getSystem()) ? "" : " "+qty.getSystem() + "#")+qty.getCode();
          if (rule(frame, errors, "2026-04-09", IssueType.INVALID, node, !qty.hasComparator(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_COMP, qtyString) &&
              rule(frame, errors, "2026-04-09", IssueType.INVALID, node, qty.isExactTime(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_VALUE, qtyString)) {
            DateTimeType limit = new DateTimeType(new Date());
            limit.add(qty);
            dok = rule(frame, errors, "2026-04-09", IssueType.INVALID, e.line(), e.col(), path, !limit.before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_GT_MAX, v.getValueAsString(TemporalPrecisionEnum.DAY), qtyString,
              policyAdvisor.relativeDatePlaceHolder() != null ? policyAdvisor.relativeDatePlaceHolder() : limit.getValueAsString(TemporalPrecisionEnum.DAY)) && dok;
          } else {
            dok = false;
          }
        } else {
          warning(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueDateType() ||
            !context.getMaxValueDateType().hasValue() || !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue());
        }
      }
      if (context.hasMinValue()) {
        if (context.hasMinValueDateType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMinValueDateType().hasValue() ||
            !context.getMinValueDateType().after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_LT, context.getMinValueDateType().primitiveValue()) && dok;
        } else if (context.hasMinValueQuantity()) {
          Quantity qty = context.getMinValueQuantity();
          String qtyString = (qty.hasComparator() ? qty.getComparator().toCode() : "") + qty.getValueElement().primitiveValue()+("http://unitsofmeasure.org".equals(qty.getSystem()) ? "" : " "+qty.getSystem() + "#")+qty.getCode();
          if (rule(frame, errors, "2026-04-09", IssueType.INVALID, node, !qty.hasComparator(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_COMP, qtyString) &&
            rule(frame, errors, "2026-04-09", IssueType.INVALID, node, qty.isExactTime(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_VALUE, qtyString)) {
            DateTimeType limit = new DateTimeType(new Date());
            limit.subtract(qty);
            dok = rule(frame, errors, "2026-04-09", IssueType.INVALID, e.line(), e.col(), path, !limit.after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_GT_MIN, v.toString(), qtyString,
              policyAdvisor.relativeDatePlaceHolder() != null ? policyAdvisor.relativeDatePlaceHolder() : limit.getValueAsString(TemporalPrecisionEnum.DAY)) && dok;
          } else {
            dok = false;
          }
        } else {
          warning(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueDateType() || !context.getMaxValueDateType().hasValue() || !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue());
        }
      }
    } catch (Exception ex) {
      dok = false;
      rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATE_VALID, e.primitiveValue());
    }
    return dok;
  }

  private boolean checkMinMaxValueDateTime(ValidationFrame frame, List<ValidationMessage> errors, String path, ElementDefinition context, Element e, NodeStack node) {
    boolean dok = true;
    try {
      DateTimeType v = ObjectConverter.readAsDateTime(e);
      if (context.hasMaxValue()) {
        if (context.hasMaxValueDateTimeType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMaxValueDateTimeType().hasValue() ||
            !context.getMaxValueDateTimeType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateTimeType().primitiveValue()) && dok;
        } else if (context.hasMaxValueDateType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMaxValueDateType().hasValue() ||
            !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue()) && dok;
        } else if (context.hasMaxValueInstantType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMaxValueInstantType().hasValue() ||
            !context.getMaxValueInstantType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueInstantType().primitiveValue()) && dok;
        } else if (context.hasMaxValueQuantity()) {
          Quantity qty = context.getMaxValueQuantity();
          String qtyString = (qty.hasComparator() ? qty.getComparator().toCode() : "") + qty.getValueElement().primitiveValue()+("http://unitsofmeasure.org".equals(qty.getSystem()) ? "" : " "+qty.getSystem() + "#")+qty.getCode();
          if (rule(frame, errors, "2026-04-09", IssueType.INVALID, node, !qty.hasComparator(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_COMP, qtyString) &&
            rule(frame, errors, "2026-04-09", IssueType.INVALID, node, qty.isExactTime(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_VALUE, qtyString)) {
            DateTimeType limit = new DateTimeType(new Date());
            limit.add(qty);
            dok = rule(frame, errors, "2026-04-09", IssueType.INVALID, e.line(), e.col(), path, !limit.before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_GT_MAX, v.getValueAsString(TemporalPrecisionEnum.DAY), qtyString,
              policyAdvisor.relativeDatePlaceHolder() != null ? policyAdvisor.relativeDatePlaceHolder() : limit.getValueAsString(TemporalPrecisionEnum.MILLI)) && dok;
          } else {
            dok = false;
          }
        } else {
          warning(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueDateType() ||
            !context.getMaxValueDateType().hasValue() || !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue());
        }
      }
      if (context.hasMinValue()) {
        if (context.hasMinValueDateTimeType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMinValueDateTimeType().hasValue() ||
            !context.getMinValueDateTimeType().after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_LT, context.getMinValueDateTimeType().primitiveValue()) && dok;
        } else if (context.hasMinValueDateType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMinValueDateType().hasValue() ||
            !context.getMinValueDateType().after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_LT, context.getMinValueDateType().primitiveValue()) && dok;
        } else if (context.hasMinValueInstantType()) {
          dok = rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.getMinValueInstantType().hasValue() ||
            !context.getMinValueInstantType().after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_LT, context.getMinValueInstantType().primitiveValue()) && dok;
        } else if (context.hasMinValueQuantity()) {
          Quantity qty = context.getMinValueQuantity();
          String qtyString = (qty.hasComparator() ? qty.getComparator().toCode() : "") + qty.getValueElement().primitiveValue()+("http://unitsofmeasure.org".equals(qty.getSystem()) ? "" : " "+qty.getSystem() + "#")+qty.getCode();
          if (rule(frame, errors, "2026-04-09", IssueType.INVALID, node, !qty.hasComparator(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_COMP, qtyString) &&
            rule(frame, errors, "2026-04-09", IssueType.INVALID, node, qty.isExactTime(), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_VALUE, qtyString)) {
            DateTimeType limit = new DateTimeType(new Date());
            limit.subtract(qty);
            dok = rule(frame, errors, "2026-04-09", IssueType.INVALID, e.line(), e.col(), path, !limit.after(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_GT_MIN, v.toString(), qtyString,
              policyAdvisor.relativeDatePlaceHolder() != null ? policyAdvisor.relativeDatePlaceHolder() : limit.getValueAsString(TemporalPrecisionEnum.MILLI)) && dok;
          } else {
            dok = false;
          }
        } else {
          warning(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, !context.hasMaxValueDateType() || !context.getMaxValueDateType().hasValue() || !context.getMaxValueDateType().before(v), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DT_GT, context.getMaxValueDateType().primitiveValue());
        }
      }
    } catch (Exception ex) {
      dok = false;
      rule(frame, errors, "2026-02-20", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DATETIME_VALID, e.primitiveValue());
    }
    return dok;
  }

  private String convertForDateFormatToExternal(String fmt, String av) throws FHIRException {
    if ("v3".equals(fmt) || "YYYYMMDDHHMMSS.UUUU[+|-ZZzz]".equals(fmt)) {
      DateTimeType d = new DateTimeType(av);
      return d.getAsV3();
    } else
      throw new FHIRException(context.formatMessage(I18nConstants.UNKNOWN_DATE_FORMAT_, fmt));
  }
  
  private boolean isCoreDefinition(StructureDefinition profile) {
    return profile.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/") && profile.getKind() != StructureDefinitionKind.LOGICAL;
  }

  private String getRegexFromType(String fhirType) {
    StructureDefinition sd = context.fetchTypeDefinition(fhirType);
    if (sd != null) {
      for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
        if (ed.getPath().endsWith(".value")) {
          String regex = ed.getExtensionString(ExtensionDefinitions.EXT_REGEX);
          if (regex != null) {
            return regex;
          }
          for (TypeRefComponent td : ed.getTypeList()) {
            regex = td.getExtensionString(ExtensionDefinitions.EXT_REGEX);
            if (regex != null) {
              return regex;
            }
          }
        }
      }
    }
    return null;
  }

  /** the approved additional resources, for every call on this validator. Thread safe: see AdditionalResourceTracker */
  private final AdditionalResourceTracker additionalResources = new AdditionalResourceTracker();

  private boolean checkTypeValue(ValidationFrame frame, List<ValidationMessage> errors, String path, Element e, Element sd) {
    String v = e.primitiveValue();
    if (v == null) {
      return rule(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.SD_TYPE_MISSING);
    }
    String url = sd.getChildValue("url");
    String d = sd.getChildValue("derivation"); 
    String k = sd.getChildValue("kind"); 
    if (Utilities.isAbsoluteUrl(v)) {
      warning(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, "constraint".equals(d) || ns(v).equals(ns(url)) || ns(v).equals(ns(url).replace("StructureDefinition/", "")), I18nConstants.SD_TYPE_NOT_MATCH_NS, v, url);
      return rule(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, "logical".equals(k), I18nConstants.SD_TYPE_NOT_LOGICAL, v, k);
    } else {
      boolean tok = false;
      for (StructureDefinition t : context.fetchResourcesByType(StructureDefinition.class)) {
        if (t.hasSourcePackage() && t.getSourcePackage().getId().startsWith("hl7.fhir.r") && v.equals(t.getType())) {
          tok = true;
        } else if (v.equals(t.getType())) {
          if (t.hasUserData(UserDataNames.loader_custom_resource)) {
            tok = true;
          }
        }
      }
      if (tok) {
        if (!(("http://hl7.org/fhir/StructureDefinition/"+v).equals(url))) {
          return rule(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, "constraint".equals(d), I18nConstants.SD_TYPE_NOT_DERIVED, v);
        } else {
          return true;
        }
      } else {
        if (additionalResources.isApproved(v)) {
          // v is an approved additional resource (defined in an IG, not the base spec) - not an error
          return true;
        }
        if (!additionalResources.isAvailable() && additionalResources.firstWarning()) {
          // could not read the approved-additional-resources registry, so we cannot verify that v is
          // not a valid additional resource. Warn once; the error below may be a false positive
          warning(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.SD_TYPE_ADDITIONAL_UNCHECKABLE, AdditionalResourceTracker.REGISTRY);
        }
        // not approved, as far as anyone can tell
        return rule(frame, errors, "2022-11-02", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.SD_TYPE_NOT_LOCAL, v);
      }
    }
  }

  private String ns(String url) {
    return url.contains("/") ? url.substring(0, url.lastIndexOf("/")) : url;
  }

  private Object prepWSPresentation(String s) {
    if (Utilities.noString(s)) {
      return "";
    }
    return Utilities.escapeJson(s);
  }

  private boolean validateReference(ValidationContext valContext, List<ValidationMessage> errors, String path, String type, ElementDefinition context, Element e, Element parent, String url, Element urlCtxt, StructureDefinition sd) {
    boolean ok = true;
    boolean internal = false;
    String eurl = parent != null && parent.fhirType().equals("Extension") ? parent.getNamedChildValue("url") : null;
    IValidationPolicyAdvisor.ReferenceDestinationType refType = IValidationPolicyAdvisor.ReferenceDestinationType.EXTERNAL;
    if (url.startsWith("#")) {
      valContext.getInternalRefs().add(url.substring(1));
      refType = IValidationPolicyAdvisor.ReferenceDestinationType.CONTAINED;
      internal = true;
    }
    // now, do we check the URI target?
    if (fetcher != null && !type.equals("uuid")) {
      boolean found;
      if (url.startsWith("#")) {
        List<String> refs = new ArrayList<>();
        int count = countTargetMatches(valContext.getFrame(), valContext.getRootResource(), url.substring(1), true, "$", refs);
        found = count > 0;
      } else {
        found = resolveUrl(valContext, type, context, url, urlCtxt);
        if (found && SIDUtilities.isIncorrectSID(url)) {
          warning(valContext.getFrame(), errors, "2025-08-29", IssueType.INFORMATIONAL, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_SID_INCORRECT, url);
        }
      }
      if (!found && url.startsWith("https:")) { // check to see whether
        String insecureURL = url.replace("https://", "http://");
        if (resolveUrl(valContext, type, context, insecureURL, urlCtxt)) {
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_WRONG_HTTPS, url, insecureURL);
        }
      }
      if (!found) {
        if (internal) {
          boolean extMatters = isExtensionThatMatters(parent);
          if (isNotHardErrorPathForInternal(context.getBase().getPath()) && Utilities.existsInList(type, "uri", "url") && !extMatters) {
            if (valContext.getFrame().getSettings().isForPublication()) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_INTERNAL_WARN, url);
            } else {
              hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_INTERNAL_WARN, url);              
            }
          } else {
            if (valContext.getFrame().getSettings().isForPublication() || Utilities.existsInList(type, "canonical", "Reference") || isHardErrorPathForInternal(context.getBase().getPath()) || extMatters) {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_INTERNAL, url) && ok;
            } else {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_INTERNAL_WARN, url);
            }
          }
        } else if (type.equals("canonical")) {
          if (isExampleUrl(url) && valContext.getFrame().getSettings().isAllowExamplesInReferences()) {
            // nothing - these do need to resolve
          } else {
            ReferenceValidationPolicy rp = policyForCanonical(valContext, sd, context, path, url, refType);
            if (rp == ReferenceValidationPolicy.CHECK_EXISTS || rp == ReferenceValidationPolicy.CHECK_EXISTS_AND_TYPE || internal) {
              ok = warningOrError(valContext.getFrame(), isKnownSpace(url), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_RESOLVE, url) && ok;
            } else if (isExampleUrl(url)) {
              ok = rule(valContext.getFrame(), errors, "2025-04-03", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_EXAMPLE, url) && ok;
            } else {
              hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_RESOLVE, url);
            }
          }
        } else {
          if (isExampleUrl(url) && valContext.getFrame().getSettings().isAllowExamplesInReferences()) {
            // nothing - these do need to resolve
          } else if (isExemptPathForUrlChecking(context, isAbsolute(url), eurl, e, true)) {
            // nothing
          } else if (isKnownSpace(url)) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_RESOLVE, url) && ok;;
          } else if (isExampleUrl(url)) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_EXAMPLE, url) && ok;;
          } else if (isExemptPathForUrlChecking(context, isAbsolute(url), eurl, e, false)) {
            // nothing
          } else if (isHintableElementForUrlChecking(path)) {
            hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_RESOLVE, url);
          } else {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_URL_RESOLVE, url);
          }
        }
      } else {
        if (type.equals("canonical")) {
          ReferenceValidationPolicy rp = policyForCanonical(valContext, sd, context, path, url, refType);
          url = checkManifest(url);
          if (rp == ReferenceValidationPolicy.CHECK_EXISTS_AND_TYPE || rp == ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS || rp == ReferenceValidationPolicy.CHECK_VALID) {
            try {
              Resource r = null;
              if (url.startsWith("#")) {
                r = loadContainedResource(valContext.getFrame(), errors, path, valContext.getRootResource(), url.substring(1), Resource.class);
              }
              if (r == null) {
                r = fetchCanonicalOnce(valContext, url);
              }
              if (r == null) {
                r = this.context.fetchResource(Resource.class, url, ElementModelUtilities.getVersionResolutionRules(urlCtxt));
              }
              if (r == null) {
                warningOrError(valContext.getFrame(), internal, errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, rp != ReferenceValidationPolicy.CHECK_VALID, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_RESOLVE_NC, url);                    
              } else if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, isCorrectCanonicalType(r, context, sd), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_TYPE, url, r.fhirType(),
                  listExpectedCanonicalTypes(context, sd))) {
                if (rp == ReferenceValidationPolicy.CHECK_VALID) {
                  // todo....
                }
                // we resolved one, but if there's no version, check if the reference is potentially ambiguous
                if (!url.contains("|") && r instanceof CanonicalResource) {

                  if (!Utilities.existsInList(context.getBase().getPath(), "ImplementationGuide.dependsOn.uri", "ConceptMap.group.source", "ConceptMap.group.target") &&
                    ElementModelUtilities.getVersionResolutionRules(e) != VersionResolutionRules.LATEST) {
                    // ImplementationGuide.dependsOn.version is mandatory, and ConceptMap is checked in the ConceptMap validator
                    Set<IValidatorResourceFetcher.ResourceVersionInformation> possibleVersions = fetcher.fetchCanonicalResourceVersions(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), url);
                    warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, possibleVersions.size() <= 1, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_CANONICAL_MULTIPLE_POSSIBLE_VERSIONS, 
                        url, ((CanonicalResource) r).getVersion(), CommaSeparatedStringBuilder.join(", ", Utilities.sorted(IValidatorResourceFetcher.ResourceVersionInformation.toStrings(possibleVersions))));
                  }
                }
              } else {
                ok = false;
              }
            } catch (Exception ex) {
              // won't happen 
            }
          }
        }            
      }
    }
    return ok;
  }

  /**
   * Asks the fetcher for the target of a canonical reference, once in a session: the answer (a resource, nothing, or
   * an error) is kept in the session's look-ups, which lookupProfileReference() uses too, so a url that is both a
   * meta.profile and a canonical reference is asked for once.
   *
   * What's fetched here is not added to the context (lookupProfileReference() does that, for the profiles it uses).
   * Two threads that get here at the same time for the same url may both ask the fetcher; the last answer is kept
   */
  private CanonicalResource fetchCanonicalOnce(ValidationContext valContext, String url) throws URISyntaxException {
    Map<String, CanonicalResourceLookupResult> lookups = valContext.getFrame().getSession().getCanonicalLookups();
    CanonicalResourceLookupResult cr = lookups.get(url);
    if (cr != null) {
      if (cr.getError() != null) {
        throw new FHIRException(cr.getError());
      }
      return cr.getResource();
    }
    CanonicalResource r;
    try {
      r = fetcher.fetchCanonicalResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), url);
    } catch (Exception e) {
      lookups.put(url, new CanonicalResourceLookupResult(e.getMessage() == null ? e.getClass().getName() : e.getMessage()));
      throw e;
    }
    lookups.put(url, new CanonicalResourceLookupResult(r));
    return r;
  }

  private boolean resolveUrl(ValidationContext valContext, String type, ElementDefinition context, String url, Element ctxt) {
    try {
      boolean found = isDefinitionURL(url) || (valContext.getFrame().getSettings().isAllowExamplesInReferences() && isExampleUrl(url)) /* || (url.startsWith("http://hl7.org/fhir/tools")) */ || isCommunicationsUrl(url) ||
        SpecialExtensions.isKnownExtension(url) || isXverUrl(url) || SIDUtilities.isKnownSID(url) || isKnownNamespaceUri(url) || isRfcRef(url) || isKnownMappingUri(url) || oids.isKnownOID(url);
      if (!found) {
        return fetcher.resolveURL(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), context.getBase().getPath(), url, ElementModelUtilities.getVersionResolutionRules(ctxt),
          type, type.equals("canonical"), context.getByType(type) != null ? context.getByType(type).getTargetProfileList() : null);
      } else {
        return true;
      }
    } catch (IOException ex) {
       return false;
    }
 }

  private String checkManifest(String url) {
    if (url.contains("|")) {
      return url;
    }
    if (context.getExpansionParameters() != null) {
      for (Parameters.ParametersParameterComponent p : context.getExpansionParameters().getParameterList()) {
        if (Utilities.existsInList(p.getName(), "force-system-version", "force-valueset-version", "force-canonical-version")) {
          String v = p.getValue().primitiveValue();
          if (!Utilities.noString(v) && v.startsWith(url)) {
            return v;
          }
        }
      }
      for (Parameters.ParametersParameterComponent p : context.getExpansionParameters().getParameterList()) {
        if (Utilities.existsInList(p.getName(), "system-version", "default-valueset-version", "default-canonical-version")) {
          String v = p.getValue().primitiveValue();
          if (!Utilities.noString(v) && v.startsWith(url)) {
            return v;
          }
        }
      }
    }
    return url;
  }

  private boolean isExtensionThatMatters(Element element) {
    String url = null;
    while (url == null || !Utilities.isAbsoluteUrl(url)) {
      if (element == null || !element.fhirType().equals("Extension")) {
        return false;
      }
      url = element.getNamedChildValue("url"); 
      element = element.getParent();
    }
      
    return Utilities.existsInList(url, ExtensionDefinitions.EXT_TEXT_LINK);
  }

  private boolean isHardErrorPathForInternal(String path) {
    return Utilities.existsInList(path, "ValueSet.compose.include.system", "ValueSet.compose.exclude.system");
  }

  private boolean isNotHardErrorPathForInternal(String path) {
    return Utilities.existsInList(path, "Meta.source"); // exemption for HAPI
  }

  private boolean isHintableElementForUrlChecking(String path) {
     if (Utilities.endsWithInList(path, ".meta.source")) {
       return true;
     } else {
       return false;
     }
  }

  private boolean isCommunicationsUrl(String url) {
    return Utilities.startsWithInList(url, "tel:", "mailto:", "llp:");
  }

  private boolean isKnownMappingUri(String url) {
    return Utilities.existsInList(url, "urn:hl7-org:v3/mif2", 
        "http://cap.org/ecc", "http://clinicaltrials.gov", "http://fda.gov/UDI", "http://github.com/MDMI/ReferentIndexContent", "http://hl7.org/fhir/auditevent", "http://hl7.org/fhir/composition", 
        "http://hl7.org/fhir/consent", "http://hl7.org/fhir/documentreference", "http://hl7.org/fhir/fivews", "http://hl7.org/fhir/interface", "http://hl7.org/fhir/logical", "http://hl7.org/fhir/object-implementation",
        "http://hl7.org/fhir/provenance", "http://hl7.org/fhir/rr", "http://hl7.org/fhir/w5", "http://hl7.org/fhir/workflow", "http://hl7.org/orim", "http://hl7.org/qidam", "http://hl7.org/v2", "http://hl7.org/v3/cda",
        "http://hl7.org/v3", "http://ietf.org/rfc/2445", "http://ihe.net/data-element-exchange", "http://loinc.org", "http://metadata-standards.org/11179/", "http://ncpdp.org/SCRIPT10_6", "http://nema.org/dicom",
        "http://openehr.org", "http://siframework.org/cqf", "http://siframework.org/ihe-sdc-profile", "http://snomed.info/conceptdomain", "http://snomed.org/attributebinding", "http://w3.org/vcard", 
        "http://www.cda-adc.ca/en/services/cdanet/", "http://www.cdisc.org/define-xml", "http://www.cdisc.org/define-xml", "http://www.healthit.gov/quality-data-model", "http://www.hl7.org/v3/PORX_RM020070UV", 
        "http://www.omg.org/spec/ServD/1.0/", "http://www.pharmacists.ca/", "http://www.w3.org/ns/prov", "https://bridgmodel.nci.nih.gov", "https://dicomstandard.org/current", "https://profiles.ihe.net/ITI/TF/Volume3",
        "https://www.iso.org/obp/ui/#iso:std:iso:11238", "https://www.iso.org/obp/ui/#iso:std:iso:11615", "urn:iso:std:iso:11073:10201", "urn:iso:std:iso:11073:10207", "urn:iso:std:iso:11073:20701", "https://www.isbt128.org/uri/");
  }

  private boolean isRfcRef(String url) {
    return url != null && Utilities.startsWithInList(url, "https://tools.ietf.org/html/rfc", "http://tools.ietf.org/html/rfc") && Utilities.isInteger(url.substring(url.indexOf("rfc")+3));
  }

  private boolean isKnownNamespaceUri(String url) {
    return Utilities.existsInList(url, "urn:hl7-org:v3", "urn:hl7-org:sdtc", "http://unstats.un.org/unsd/methods/m49/m49.htm");
  }

  private boolean isExemptPathForUrlChecking(ElementDefinition context, boolean absolute, String eurl, Element element, boolean exampleStep) {
    if (!context.hasBase()) {
      return false;
    }
    
    if (Utilities.existsInList(eurl, "http://hl7.org/fhir/tools/StructureDefinition/ig-page-name", ExtensionDefinitions.EXT_WEB_SOURCE_OLD, ExtensionDefinitions.EXT_WEB_SOURCE_NEW)) {
      return true;
    }
    if ("Extension.value[x]".equals(context.getBase().getPath())) {
      String ext = null;
      Element p = element.getParent();
      while (!Utilities.isAbsoluteUrl(ext) && p != null) {
        if (p.fhirType().equals("Extension")) {
          ext = p.getNamedChildValue("url");
        }
        p = p.getParent();
      }
      if (ext == null) {
        return true;
      } else {
        
        return Utilities.existsInList(ext, 
            ExtensionDefinitions.EXT_TEXT_LINK,  // we're going to check that elsewhere
            "http://hl7.org/fhir/uv/cql/StructureDefinition/cql-namespaceUri", // we don't need to check this one
            ExtensionDefinitions.EXT_XML_NAMESPACE, ExtensionDefinitions.EXT_XML_NAMESPACE_DEPRECATED // an XML namespace name (or the special value noNamespace), not a reference
            );
      }
    }
    if (exampleStep) {
      return false;
    }
    
    if (absolute) {
      return Utilities.existsInList(context.getBase().getPath(),
          "Coding.system",
          "ImplementationGuide.definition.page.source[x]", "ImplementationGuide.definition.page.name",  "ImplementationGuide.definition.page.name[x]",
          "Requirements.statement.satisfiedBy", "Bundle.entry.request.url",
          "Attachment.url", "Endpoint.address",
          "CapabilityStatement.implementation.url",
          "StructureDefinition.type", "ElementDefinition.fixed[x]", "ElementDefinition.pattern[x]", "ImplementationGuide.dependsOn.uri", "StructureDefinition.mapping.uri",
          "MessageHeader.source.endpoint", "MessageHeader.source.endpoint[x]", "MessageHeader.destination.endpoint", "MessageHeader.destination.endpoint[x]",
          "QuestionnaireResponse.item.definition");
      
    } else {
      return Utilities.existsInList(context.getBase().getPath(),
          "Extension.url", // extension urls are validated elsewhere
         "ImplementationGuide.definition.page.source[x]", "ImplementationGuide.definition.page.name", "ImplementationGuide.definition.page.name[x]",
         "Requirements.statement.satisfiedBy", "Bundle.entry.request.url",  "Endpoint.address",
         "StructureDefinition.type", "ElementDefinition.fixed[x]", "ElementDefinition.pattern[x]"
         );
    }
  }

  private boolean isKnownSpace(String url) {
    return url.startsWith("http://hl7.org/fhir") || url.startsWith("http://terminology.hl7.org/") || url.startsWith("http://fhir.org/guides");
  }

  private Set<String> listExpectedCanonicalTypes(ElementDefinition context, StructureDefinition source) {
    Set<String> res = new HashSet<>();
    TypeRefComponent tr = context.getType("canonical");
    if (tr != null) {
      for (CanonicalType p : tr.getTargetProfileList()) {
        String url = p.getValue();
        StructureDefinition sd = this.profileUtilities.findProfile(p, source);
        if (sd != null) {
          res.add(sd.getType());
        } else {
          if (url != null && url.startsWith("http://hl7.org/fhir/StructureDefinition/")) {
            res.add(url.substring("http://hl7.org/fhir/StructureDefinition/".length()));
          }
        }
      }
    }
    return res;
  }

  private boolean isCorrectCanonicalType(Resource r, ElementDefinition context, StructureDefinition sd) {
    TypeRefComponent tr = context.getType("canonical");
    if (tr != null) {
      for (CanonicalType p : tr.getTargetProfileList()) {
        if (isCorrectCanonicalType(r, p, sd)) {
          return true;
        }
      }
      if (tr.getTargetProfileList().isEmpty()) {
        return true;
      }
    }
    return false;
  }

  private boolean isCorrectCanonicalType(Resource r, CanonicalType p, StructureDefinition sdT) {
    String url = p.getValue();
    String t = null;
    StructureDefinition sd = profileUtilities.findProfile(p, sdT);
    if (sd != null) {
      t = sd.getType();
    } else if (url.startsWith("http://hl7.org/fhir/StructureDefinition/")) {
      t = url.substring("http://hl7.org/fhir/StructureDefinition/".length());
    } else {
      return false;
    }
    return Utilities.existsInList(t, "Resource", "CanonicalResource") || t.equals(r.fhirType());
  }

  private boolean isCanonicalURLElement(Element e, NodeStack parent) {
    if (parent != null && parent.getElement().getName().equals("extension")) {
      String url = parent.getElement().getChildValue("url");
      if (xverManager.status(url) == XVerExtensionStatus.Valid && url.contains("-")) {
        String path = url.substring(url.lastIndexOf("-")+1);
        if (path.contains(".")) {
          String type = path.substring(0, path.indexOf('.'));
          String tail = path.substring(path.indexOf('.')+1);
          if ("url".equals(tail) && context.typeServices().isCanonicalResource(type)) {
            return true;
          }
        }
      }
    }
    if (e.getProperty() == null || e.getProperty().getDefinition() == null) {
      return false;
    }
    String path = e.getProperty().getDefinition().getBase().getPath();
    if (path == null) {
      return false;
    }
    String[] p = path.split("\\.");
    if (p.length != 2) {
      return false;
    }
    if (!"url".equals(p[1])) {
      return false;
    }
    return
      Utilities.existsInList(p[0], "CanonicalResource", "MetadataResource") ||
      context.typeServices().isCanonicalResource(p[0]);
  }

  private boolean isDefinitionURL(String url) {
    return Utilities.existsInList(url,
        
        "http://hl7.org/fhirpath/System.Boolean", "http://hl7.org/fhirpath/System.String", "http://hl7.org/fhirpath/System.Integer", "http://hl7.org/fhirpath/System.Decimal", 
        "http://hl7.org/fhirpath/System.Date", "http://hl7.org/fhirpath/System.Time", "http://hl7.org/fhirpath/System.DateTime", "http://hl7.org/fhirpath/System.Quantity",

        "urn:ietf:bcp:13",

        // (the compartment definitions are not listed here: they are loaded from the core package, and resolve)
        
        "http://hl7.org/fhir/SearchParameter/Resource-filter");
  }

  private boolean checkReferences(ValidationContext valContext, List<ValidationMessage> errors, Element e, String path, String xpath, XhtmlNode node, Element resource) {
    boolean ok = true;
    // area.href is a link just as a.href is: a browser follows it (and runs a javascript: one) when it's clicked
    if (node.getNodeType() == NodeType.Element && Utilities.existsInList(node.getName(), "a", "area") && node.getAttribute("href") != null) {
      String href = node.getAttribute("href");
      if (rule(valContext.getFrame(), errors, "2024-07-20", IssueType.INVALID, e.line(), e.col(), path, !Utilities.noString(href), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_EMPTY_HREF, xpath, Utilities.stripEoln(node.allText()))) {
        if (href.startsWith("#") && !href.equals("#")) {
          String ref = href.substring(1);
          valContext.getInternalRefs().add(ref);
          List<String> refs = new ArrayList<>();
          int count = countTargetMatches(valContext.getFrame(), resource, ref, true, "$", refs);
          if (count == 0) {
            rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_RESOLVE, href, xpath, Utilities.stripEoln(node.allText()).trim());
          } else if (count > 1) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_MULTIPLE_MATCHES, href, xpath, node.allText(), CommaSeparatedStringBuilder.join(", ", refs));
          }
        } else if (isActiveScheme(browserScheme(href))) {
          // checked before anything else looks at the href: a browser runs JavaScript:, " javascript:" or "java\tscript:" as script
          rule(valContext.getFrame(), errors, "2024-07-20", IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_ACTIVE_HREF, href, xpath, Utilities.stripEoln(node.allText()).trim(), browserScheme(href));
          ok = false;
        } else if (href.contains(":") && Utilities.isAbsoluteUrl(href)) {
          String scheme = href.substring(0, href.indexOf(":"));
          if (rule(valContext.getFrame(), errors, "2024-07-20", IssueType.INVALID, e.line(), e.col(), path, !isActiveScheme(scheme), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_ACTIVE_HREF, href, xpath, Utilities.stripEoln(node.allText()).trim(), scheme)) {
            if (rule(valContext.getFrame(), errors, "2024-07-20", IssueType.INVALID, e.line(), e.col(), path, isLiteralScheme(scheme), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_LITERAL_HREF, href, xpath, Utilities.stripEoln(node.allText()).trim(), scheme)) {
              hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, isKnownScheme(scheme), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_UNKNOWN_HREF, href, xpath, node.allText().trim(), scheme);
            } else {
              ok = false;
            }
          } else {
            ok = false;
          }
        } else {
          // we can't validate at this point. Come back and revisit this some time in the future
        }
      }
    }
    if (node.hasChildren()) {
      for (XhtmlNode child : node.getChildNodes()) {
        checkReferences(valContext, errors, e, path, xpath+"/"+child.getName(), child, resource);
      }        
    }
    return ok;
  }
  

  private boolean isActiveScheme(String scheme) {
    return scheme != null && Utilities.existsInList(scheme.toLowerCase(Locale.ROOT), "javascript", "vbscript");
  }

  /**
   * the scheme of an href as a browser reads it, or null if there isn't one. The URL standard strips leading C0 controls
   * and spaces, and removes tabs and newlines from anywhere in the URL, before it finds the scheme; and schemes are case
   * insensitive. So "JavaScript:", " javascript:" and "java&#9;script:" are all javascript
   */
  private String browserScheme(String href) {
    StringBuilder b = new StringBuilder();
    for (char c : href.toCharArray()) {
      if (c == '\t' || c == '\n' || c == '\r' || (b.length() == 0 && c <= ' ')) {
        continue;
      }
      b.append(c);
    }
    int i = b.indexOf(":");
    return i < 0 ? null : b.substring(0, i).toLowerCase(Locale.ROOT);
  }

  private boolean isLiteralScheme(String scheme) {
    return !Utilities.existsInList(scheme, "urn", "cid");
  }

  private boolean isKnownScheme(String scheme) {
    return Utilities.existsInList(scheme, "http", "https", "tel", "mailto", "data");
  }

  protected int countTargetMatches(ValidationFrame frame, Element element, String fragment, boolean checkBundle, String path, List<String> refs) {
    int count = 0;
    for (FragmentMatch match : findFragmentMatches(frame, element, fragment)) {
      count++;
      refs.add(path+match.getPath());
    }
    if (count == 0 && checkBundle) {
      Element e = element.getParent();
      while (e != null) {
        if (e.fhirType().equals("Bundle")) {
          count = count + countTargetMatches(frame, e, fragment, false, path+"/..", refs);
        }
        e = e.getParent();
      }
    }
    return count;
  }
  private boolean checkImageSources(ValidationContext valContext, List<ValidationMessage> errors, Element e, String path, String xpath, XhtmlNode node, Element resource) {
    boolean ok = true;
    if (node.getNodeType() == NodeType.Element && "img".equals(node.getName()) && node.getAttribute("src") != null) {
      String src = node.getAttribute("src");
      if (src.startsWith("#")) {
        String ref = src.substring(1);
        valContext.getInternalRefs().add(ref);
        int count = countFragmentMatches(valContext.getFrame(), resource, ref); // todo (GDG Sept 2026): should this pass in NodeStack?
        if (count == 0) {
          rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_RESOLVE_IMG, src, xpath);
        } else if (count > 1) {
          List<String> refs = new ArrayList<>();
          for (FragmentMatch match : findFragmentMatches(valContext.getFrame(), resource, ref)) {
            if (match.getKind() != FragmentMatchKind.XHTML_NAME) { // as countFragmentMatches() counts them
              refs.add("$"+match.getPath());
            }
          }
          rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, e.line(), e.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_XHTML_MULTIPLE_MATCHES, src, xpath, node.getAttribute("alt") == null ? "" : node.getAttribute("alt"), CommaSeparatedStringBuilder.join(", ", refs));
        }
      } else {
        // we can't validate at this point. Come back and revisit this some time in the future
      }
    }
    if (node.hasChildren()) {
      for (XhtmlNode child : node.getChildNodes()) {
        ok = checkImageSources(valContext, errors, e, path, path+"/"+child.getName(), child, resource) && ok;
      }        
    }
    return ok;
  }

  /**
   * Check a narrative: that the xhtml is legal FHIR xhtml, and that its internal links and images resolve.
   * <p>
   * This walks the whole xhtml tree a dozen times over, and it depends only on the narrative and the resource
   * around it - nothing here looks at the profile or the element definition - but the validator visits the same
   * narrative once per profile. So the outcome is calculated once per validation and replayed for every
   * subsequent profile that reaches the same narrative. The replay puts back both halves of what the check
   * produces: the messages, and the internal references it contributed to the validation context (which is what
   * later tells us whether a contained resource is referenced by anything)
   */
  private boolean checkXhtml(ValidationContext valContext, List<ValidationMessage> errors, String path, Element e, XhtmlNode xhtml, NodeStack node, Element resource) {
    XhtmlValidationOutcome outcome = valContext.getFrame().getXhtmlOutcomes().get(e);
    if (outcome == null || !outcome.isFor(path)) {
      // the same narrative can be checked at more than one path (a resource validated in place and again as the 
      // target of a reference), and the path is in the messages, so a different path means checking it again
      List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
      Set<String> refsBefore = new HashSet<String>(valContext.getInternalRefs());
      boolean ok = new XhtmlValidator(this, messages, node).validate(valContext, e, resource, path, xhtml);
      ok = checkReferences(valContext, messages, e, path, "div", xhtml, resource) && ok;
      ok = checkImageSources(valContext, messages, e, path, "div", xhtml, resource) && ok;
      Set<String> refs = new HashSet<String>(valContext.getInternalRefs());
      refs.removeAll(refsBefore);
      outcome = new XhtmlValidationOutcome(path, ok, messages, refs);
      valContext.getFrame().getXhtmlOutcomes().put(e, outcome);
    } else {
      valContext.getInternalRefs().addAll(outcome.getInternalRefs());
    }
    errors.addAll(outcome.getMessages());
    return outcome.isOk();
  }

  private boolean checkPrimitiveBinding(ValidationContext valContext, List<ValidationMessage> errors, String path, String type, ElementDefinition elementContext, Element element, StructureDefinition profile, NodeStack stack) {
    // We ignore bindings that aren't on string, uri or code
    if (!element.hasPrimitiveValue() || !("code".equals(type) || "string".equals(type) || "uri".equals(type) || "url".equals(type) || "canonical".equals(type))) {
      return true;
    }
    if (valContext.getFrame().getSettings().isNoTerminologyChecks())
      return true;

    boolean ok = true;
    String value = element.primitiveValue();

    // firstly, resolve the value set
    ElementDefinitionBindingComponent binding = elementContext.getBinding();
    
    BooleanHolder bh = new BooleanHolder(ok);
    ValidationResult primary = null;
    if (binding.hasValueSet()) {
      primary = checkPrimitiveBindingValue(valContext, errors, path, elementContext, element, profile, stack, value,
          binding.getValueSet(), binding.getValueSetElement(), binding.getStrength(),
          binding.hasExtension(ExtensionDefinitions.EXT_MAX_VALUESET) ? ExtensionUtilities.readStringExtension(binding, ExtensionDefinitions.EXT_MAX_VALUESET) : null,
          BindingContext.BASE, null, true, null, bh, null);
    } else if (!valContext.getFrame().getSettings().isNoBindingMsgSuppressed()) {
      hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, !type.equals("code"), I18nConstants.TERMINOLOGY_TX_BINDING_NOSOURCE, path, profile);
    }

    // the element's own binding says which code system the value comes from, so an additional
    // binding doesn't have to guess: 'unknown' is administrative-gender#unknown whether or not the
    // additional value set happens to contain it, and asking about a bare code would only produce a
    // spurious "the System URI could not be determined"
    String system = primary == null ? null : primary.getSystem();

    // additional bindings apply to a primitive just as they do to a Coding or CodeableConcept -
    // see the same loop in checkCodedElement. Whether one is in scope may depend on the use contexts
    // the caller declared (-usage), or on the content of the resource
    for (ElementDefinitionBindingAdditionalComponent ab : binding.getAdditionalList()) {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
      if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.AdditionalBindings) && isTestableBinding(ab) && isInScope(valContext.getFrame(), errors, path, element, ab, profile, stack, b) && !handledAsAnyBinding(valContext, errors, path, element, stack, profile, ab, b.toString())) {
        checkPrimitiveBindingValue(valContext, errors, path, elementContext, element, profile, stack, value,
            ab.getValueSet(), ab.getValueSetElement(), convertPurposeToStrength(ab.getPurpose()), null,
            BindingContext.ADDITIONAL, b.toString(), false, system, bh, ab);
      }
    }
    return bh.ok();
  }

  /**
   * R5 and earlier: CapabilityStatement.format is xml | json | ttl | a mime type, but it binds to mimetypes, which
   * can't include xml, json or ttl. Those three are exempt from the mimetypes binding there, and only there: anywhere
   * else bound to mimetypes (Attachment.contentType, say), 'json' isn't a mime type. Any other binding on
   * CapabilityStatement.format (a profile's narrower one, or an additional binding) still applies to them
   */
  private boolean isFormatShortcut(ElementDefinition elementContext, String value, String vsRef) {
    if (VersionUtilities.isR6Plus(context.getFHIRVersion()) || !Utilities.existsInList(value, "xml", "json", "ttl") || vsRef == null) {
      return false;
    }
    String url = vsRef.contains("|") ? vsRef.substring(0, vsRef.indexOf("|")) : vsRef;
    if (!"http://hl7.org/fhir/ValueSet/mimetypes".equals(url)) {
      return false;
    }
    String elementPath = elementContext.getBase().hasPath() ? elementContext.getBase().getPath() : elementContext.getPath();
    return "CapabilityStatement.format".equals(elementPath);
  }

  /**
   * Check a primitive value against one binding: either the element's own binding, or one of its
   * additional bindings.
   *
   * @param vsRef the value set the binding names, and vsRefElement the element it was read from (for version resolution)
   * @param strength the strength to apply - for an additional binding, derived from its purpose
   * @param maxVSUrl the max value set to fall back to when an extensible binding fails; only the primary binding has one
   * @param bc how to describe the binding in messages
   * @param usageNote why an additional binding is in scope, where that came from the resource's content
   * @param primary whether to ask the policy advisor about this binding - as in checkCodedElement, the
   *   advisor is only consulted for the element's own binding
   * @param system the code system the value is known to come from, or null to infer it from the value set
   * @param bh collects whether validation passed
   * @return the result of checking the value against this binding, so that the caller can reuse what it learnt
   */
  private ValidationResult checkPrimitiveBindingValue(ValidationContext valContext, List<ValidationMessage> errors, String path,
      ElementDefinition elementContext, Element element, StructureDefinition profile, NodeStack stack, String value,
      String vsRef, CanonicalType vsRefElement, BindingStrength strength, String maxVSUrl, BindingContext bc, String usageNote, boolean primary,
      String system, BooleanHolder bh, ElementDefinitionBindingAdditionalComponent ab) {
    // the policy advisor is asked once the value set is known; what it says applies until this binding is done with
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> saved = valContext.getFrame().getCodedPolicy();
    ElementDefinition savedDefn = valContext.getFrame().getCodedDefinition();
    valContext.getFrame().setCodedDefinition(elementContext);
    try {
      return checkPrimitiveBindingValueInner(valContext, errors, path, elementContext, element, profile, stack, value, vsRef, vsRefElement, strength, maxVSUrl, bc, usageNote, primary, system, bh, ab);
    } finally {
      valContext.getFrame().setCodedPolicy(saved);
      valContext.getFrame().setCodedDefinition(savedDefn);
    }
  }

  private ValidationResult checkPrimitiveBindingValueInner(ValidationContext valContext, List<ValidationMessage> errors, String path,
      ElementDefinition elementContext, Element element, StructureDefinition profile, NodeStack stack, String value,
      String vsRef, CanonicalType vsRefElement, BindingStrength strength, String maxVSUrl, BindingContext bc, String usageNote, boolean primary,
      String system, BooleanHolder bh, ElementDefinitionBindingAdditionalComponent ab) {
    boolean ok = true;
    if (strength == null) {
      return null;
    }
    if (isFormatShortcut(elementContext, value, vsRef)) {
      return null;
    }
    ValidationResult vr = null;
    ValueSet vs = resolveBindingReference(valContext.getFrame(), profile, vsRef, vsRefElement, profile.getUrl(), profile);
    if (vs == null) { 
      CodeSystem cs = context.fetchCodeSystem(vsRef, ExtensionUtilities.getVersionResolutionRules(vsRefElement));
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, cs == null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND_CS, describeReference(vsRef))) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, vs != null, I18nConstants.TERMINOLOGY_TX_VALUESET_NOTFOUND, describeReference(vsRef));
      } else {
        ok = false;
      }
    } else {
      EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> validationPolicy = codedPolicy(valContext.getFrame(), stack, elementContext, profile, BindingKind.PRIMARY, purposeOf(ab), vs,
          system == null ? new ArrayList<>() : new ArrayList<>(List.of(system)));
      valContext.getFrame().setCodedPolicy(validationPolicy);

      if (!validationPolicy.isEmpty()) {
        long t = System.nanoTime();
        // an example binding is not checked, but a maximum value set on it is a required binding all the same
        if (strength == BindingStrength.EXAMPLE && maxVSUrl != null) {
          ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, maxVSUrl, value, stack) && ok;
        }
        if (strength != BindingStrength.EXAMPLE) {
          try {
            if (system != null) {
              vr = checkCodeOnServer(valContext.getFrame(), stack, vs, new Coding().setSystem(system).setCode(value), profile);
            } else {
              ValidationOptions options = valContext.getFrame().getTxOptions().withGuessSystem();
              if (!validationPolicy.contains(IValidationPolicyAdvisor.CodedContentValidationAction.InvalidCode) && !validationPolicy.contains(IValidationPolicyAdvisor.CodedContentValidationAction.InvalidDisplay)) {
                options = options.withCheckValueSetOnly();
              }
              vr = checkCodeOnServer(valContext.getFrame(), stack, vs, value, options);
            }
          } catch (IllegalArgumentException e) {
            // the value set has content that can't be processed (e.g. an unknown code in an extension). As for a Coding or a
            // CodeableConcept, that's a warning here, and the code is not checked
            if (STACK_TRACE) e.printStackTrace();
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_ERROR_CODE, e.getMessage(), value, describeReference(vsRef));
          }
        }
        ok = calculateSeverityForTxIssuesAndUpdateErrors(valContext.getFrame(), errors, vr, element, path, strength != BindingStrength.REQUIRED, vsRef, strength) && ok;

        valContext.getFrame().getTimeTracker().tx(t, "vc "+value+"");
        if (strength == BindingStrength.REQUIRED) {
          removeTrackedMessagesForLocation(valContext.getFrame(), errors, element, path);
        }
        if (vr != null && !vr.isOk()) {
          if (vr.isNoService()) {
            txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_15, value);
          } else if (vr.getErrorClass() != null && vr.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
            if (strength == BindingStrength.REQUIRED && valContext.getFrame().getSettings().isUnknownCodeSystemsCauseErrors()) { // #2629
              ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage()) && ok;
            } else {
              txWarning(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, vr.getMessage());
            }
          } else if (systemNotInferredForUnknownCodeSystem(vr)) {
            // it isn't known that the code is not in the value set, so that isn't said. With no terminology
            // server, a server is what would resolve it: say so, as for any code that couldn't be validated
            if (context.isNoTerminologyServer()) {
              txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_15, value);
            }
          } else if (strength == BindingStrength.REQUIRED) {
            ok = txRule(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_16, value, describeReference(vsRef, vs, bc, usageNote), getErrorMessage(vr.getMessage())) && ok;
          } else if (strength == BindingStrength.EXTENSIBLE) {
            if (maxVSUrl != null)
              ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, maxVSUrl, value, stack) && ok;
            else if (!valContext.getFrame().getSettings().isNoExtensibleWarnings() && !isOkExtension(value, vs))
              txWarningForLaterRemoval(valContext.getFrame(), element, errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_17, value, describeReference(vsRef, vs, bc, usageNote), getErrorMessage(vr.getMessage()));
          } else if (strength == BindingStrength.PREFERRED) {
            // the maximum value set is a required binding on top of this one, whatever its strength
            if (maxVSUrl != null) {
              ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, maxVSUrl, value, stack) && ok;
            }
            if (!isBaseBinding(profile, elementContext) || valContext.getFrame().getSettings().isForPublication()) {
              txHint(valContext.getFrame(), errors, NO_RULE_DATE, vr.getTxLink(), vr.getDiagnostics(), IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_NOVALID_18, value, describeReference(vsRef, vs, bc, usageNote), getErrorMessage(vr.getMessage()));
            }
          }
        } else if (vr != null && vr.getMessage() != null){
          if (vr.getSeverity() == IssueSeverity.INFORMATION) {
            txHint(valContext.getFrame(), errors, "2023-07-04", vr.getTxLink(), vr.getDiagnostics(), IssueType.INFORMATIONAL, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_HINT, value, vr.getMessage());
          } else {
            txWarning(valContext.getFrame(), errors, "2023-07-04", vr.getTxLink(), vr.getDiagnostics(), IssueType.INFORMATIONAL, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_WARNING, value, vr.getMessage());
          }
        }
      } else if (maxVSUrl != null && strength != BindingStrength.REQUIRED) {
        // the binding is not checked, so it's not known whether the value is in it. The max value set is a
        // required binding in its own right (the policy advisor is asked about it separately), so it is checked
        ok = checkMaxValueSet(valContext.getFrame(), errors, path, element, profile, maxVSUrl, value, stack) && ok;
      }
    }
    bh.see(ok);
    return vr;
  }

  /**
   * Whether codes are checked here before a terminology server is asked. Codes of some code systems (SNOMED CT,
   * LOINC and others: ValueSetUtilities.isServerSide) are left to the server, and so is a CodeableConcept that has
   * one of them - but only if there is a server. With none, what can be checked here still is: the other codings
   * of the CodeableConcept, and whether a code is in a value set that lists its codes
   */
  private boolean checkLocally(boolean serverSide) {
    return !serverSide || context.isNoTerminologyServer();
  }

  /**
   * Whether a code with no system couldn't be checked because the value set includes a code system that isn't
   * known, so that its system can't be inferred. The terminology service refuses that request. The code isn't
   * known to be outside the value set, and the issue that says why has already been reported
   */
  private boolean systemNotInferredForUnknownCodeSystem(ValidationResult vr) {
    for (OperationOutcomeIssueComponent issue : vr.getIssues()) {
      if (I18nConstants.UNABLE_TO_INFER_CODESYSTEM_UNKNOWN_SYSTEM.equals(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID))) {
        return true;
      }
    }
    return false;
  }

  private boolean isOkExtension(String value, ValueSet vs) {
    if ("http://hl7.org/fhir/ValueSet/defined-types".equals(vs.getUrl())) {
      return value.startsWith("http://hl7.org/fhirpath/System.");
    }
    return false;
  }

  private boolean checkQuantity(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Quantity fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".value", focus.getNamedChild("value", false), fixed.getValueElement(), fixedSource, "value", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".comparator", focus.getNamedChild("comparator", false), fixed.getComparatorElement(), fixedSource, "comparator", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".unit", focus.getNamedChild("unit", false), fixed.getUnitElement(), fixedSource, "unit", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".system", focus.getNamedChild("system", false), fixed.getSystemElement(), fixedSource, "system", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".code", focus.getNamedChild("code", false), fixed.getCodeElement(), fixedSource, "code", focus, pattern, context) && ok;
    return ok;
  }

  /**
   * @param type the type of the element: Quantity, or one of the types that specialize it (Age, Count, Distance, Duration)
   */
  private boolean checkQuantity(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition theProfile, ElementDefinition definition, String type, NodeStack theStack) {
    boolean ok = true;
    String value = element.hasChild("value", false) ? element.getNamedChild("value", false).getValue() : null;
    String unit = element.hasChild("unit", false) ? element.getNamedChild("unit", false).getValue() : null;
    String system = element.hasChild("system", false) ? element.getNamedChild("system", false).getValue() : null;
    String code = element.hasChild("code", false) ? element.getNamedChild("code", false).getValue() : null;

    // todo: allowedUnits http://hl7.org/fhir/StructureDefinition/elementdefinition-allowedUnits - codeableConcept, or canonical(ValueSet)
    // todo: http://hl7.org/fhir/StructureDefinition/iso21090-PQ-translation

    BigDecimal maxDecimals = readNumberExtension(definition, ExtensionDefinitions.EXT_MAX_DECIMALS);
    if (!Utilities.noString(value) && maxDecimals != null) {
      int dp = decimalPlaces(value);
      int def = maxDecimals.intValue();
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, dp <= def, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_DECIMAL_CHARS, dp, def) && ok;
    }

    if (system != null || code != null ) {
      // Age, Distance and Duration say what units they can have in a binding on the type itself (the root element of
      // the type's definition), which the elements that have the type don't inherit. It applies unless the element
      // has a binding of its own
      StructureDefinition bindingProfile = theProfile;
      ElementDefinition bindingDefinition = definition;
      if (!definition.hasBinding() && !"Quantity".equals(type)) {
        StructureDefinition typeDefinition = context.fetchTypeDefinition(type);
        if (typeDefinition != null && typeDefinition.hasSnapshot() && typeDefinition.getSnapshot().getElementFirstRep().hasBinding()) {
          bindingProfile = typeDefinition;
          bindingDefinition = typeDefinition.getSnapshot().getElementFirstRep();
        }
      }
      if (theStack.checks(IValidationPolicyAdvisor.ElementValidationAction.Bindings)) {
        ok = checkCodedElement(valContext, errors, path, element, bindingProfile, bindingDefinition, false, false, theStack, code, system, null, unit) && ok;
      }
    }

    if (code != null && "http://unitsofmeasure.org".equals(system)) {
      int b = code.indexOf("{");
      int e = code.indexOf("}");
      if (b >= 0 && e > 0 && b < e) {
        String annotation = code.substring(b, e+1);
        String annotationValue = code.substring(b+1, e);
        if (unit == null) {
          ok = bpCheck(valContext.getFrame(), errors, IssueType.BUSINESSRULE, element.line(), element.col(), path, !code.contains("{"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_UCUM_ANNOTATIONS_NO_UNIT, annotation) && ok;          
        } else if (!unit.toLowerCase().contains(annotationValue.toLowerCase())) {
          ok = bpCheck(valContext.getFrame(), errors, IssueType.BUSINESSRULE, element.line(), element.col(), path, !code.contains("{"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_UCUM_ANNOTATIONS_NOT_IN_UNIT, annotation, unit) && ok;          
        } else {        
          ok = bpCheck(valContext.getFrame(), errors, IssueType.BUSINESSRULE, element.line(), element.col(), path, !code.contains("{"), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_UCUM_ANNOTATIONS, annotation, unit) && ok;
        }
      }
    }

    if (definition.hasMinValue()) {
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(value), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_VALUE_NO_VALUE)) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, definition.getMinValue() instanceof Quantity, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_NO_QTY, definition.getMinValue().fhirType())) {
          Quantity min = definition.getMinValueQuantity();
          if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(min.getSystem()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_MIN_NO_SYSTEM) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(system), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_VALUE_NO_SYSTEM) && 
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, system.equals(min.getSystem()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_SYSTEM_MISMATCH, system, min.getSystem()) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(min.getCode()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_MIN_NO_CODE) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(code), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_VALUE_NO_CODE)) {
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, definition.getMinValueQuantity().getValue() != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_MIN_NO_VALUE)) {
              if (code.equals(min.getCode())) {
                // straight value comparison
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, checkDecimalMinValue(value, min.getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_VALUE_WRONG, system, code, value, min.getValue().toString()) && ok; // the message uses {2} and {3}
              } else if ("http://unitsofmeasure.org".equals(system)) {
                if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, context.getUcumService() != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_NO_UCUM_SVC)) {
                  Decimal v = convertUcumValue(value, code, min.getCode());
                  if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, v != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_MIN_NO_CONVERT, value, code, min.getCode())) {
                    ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, checkDecimalMinValue(v, min.getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_VALUE_WRONG_UCUM, value, code, min.getValue().toString(), min.getCode()) && ok;
                  } else {
                    ok = false;
                  }
                }
              } else {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MIN_CODE_MISMATCH, code, min.getCode());
              }
            } else {
              ok = false;
            }
          }
        } else {
          ok = false;
        }
      }
    }
    
    if (definition.hasMaxValue()) {
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(value), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_VALUE_NO_VALUE)) {
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, definition.getMaxValue() instanceof Quantity, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_NO_QTY, definition.getMaxValue().fhirType())) {
          Quantity max = definition.getMaxValueQuantity();
          if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(max.getSystem()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_MIN_NO_SYSTEM) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(system), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_VALUE_NO_SYSTEM) && 
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, system.equals(max.getSystem()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_SYSTEM_MISMATCH, system, max.getSystem()) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(max.getCode()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_MIN_NO_CODE) &&
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, !Utilities.noString(code), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_VALUE_NO_CODE)) {
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, definition.getMaxValueQuantity().getValue() != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_MIN_NO_VALUE)) {
              if (code.equals(max.getCode())) {
                // straight value comparison
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, checkDecimalMaxValue(value, max.getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_VALUE_WRONG, system, code, value, max.getValue().toString()) && ok; // the message uses {2} and {3}
              } else if ("http://unitsofmeasure.org".equals(system)) {
                if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, context.getUcumService() != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_NO_UCUM_SVC)) {
                  Decimal v = convertUcumValue(value, code, max.getCode());
                  if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, v != null, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_MIN_NO_CONVERT, value, code, max.getCode())) {
                    ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, checkDecimalMaxValue(v, max.getValue()), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_VALUE_WRONG_UCUM, value, code, max.getValue().toString(), max.getCode()) && ok;
                  } else {
                    ok = false;
                  }
                }
              } else {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_QTY_MAX_CODE_MISMATCH, code, max.getCode());
              }
            } else {
              ok = false;
            }
          }
        } else {
          ok = false;
        }
      }
    }
    return ok;
  }
  
  private Decimal convertUcumValue(String value, String code, String minCode) {
    try {
      Decimal v = new Decimal(value);
      return context.getUcumService().convert(v, code, minCode);
    } catch (Exception e) {
      return null;
    }
  }

  private boolean checkDecimalMaxValue(Decimal value, BigDecimal min) {
    try {
      return new BigDecimal(value.asDecimal()).compareTo(min) <= 0;
    } catch (Exception e) {
      return false; // this will be another error somewhere else?
    }
  }

  private boolean checkDecimalMaxValue(String value, BigDecimal min) {
    try {
      return compareDecimal(value, min) <= 0; // not new BigDecimal(value): the text can be any length
    } catch (Exception e) {
      return false; // this will be another error somewhere else
    }
  }

  private boolean checkDecimalMinValue(Decimal value, BigDecimal min) {
    try {
      return new BigDecimal(value.asDecimal()).compareTo(min) >= 0;
    } catch (Exception e) {
      return false; // this will be another error somewhere else?
    }
  }

  private boolean checkDecimalMinValue(String value, BigDecimal min) {
    try {
      return compareDecimal(value, min) >= 0; // not new BigDecimal(value): the text can be any length
    } catch (Exception e) {
      return false; // this will be another error somewhere else
    }
  }

  private boolean checkAttachment(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, StructureDefinition theProfile, ElementDefinition definition, boolean theInCodeableConcept, boolean theCheckDisplayInContext, NodeStack theStack) {
    boolean ok = true;
    long size = -1;
    long max = -1;
    byte[] hash = null;
    String hash64 = null;
    
    // a primitive may be there with extensions and no value (a data-absent-reason, say): there's nothing to check then
    String sz = element.getChildValue("size");
    if (sz != null) {
      if (rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, Utilities.isLong(sz), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_SIZE_INVALID, sz)) {
        size = Long.parseLong(sz);
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, size >= 0, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_SIZE_INVALID, sz) && ok;
      } else {
        ok = false;
      }
    }
    hash64 = element.getChildValue("hash");
    if (hash64 != null) {
      hash = readBase64Data(frame, errors, theStack, "hash", hash64);
      if (hash == null) {
        ok = false;
      }
    }
    BigDecimal maxSize = readNumberExtension(definition, ExtensionDefinitions.EXT_MAX_SIZE); // maxSize is a decimal
    if (maxSize != null) {
      max = maxSize.longValue();
    }

    // getting the content means decoding all of Attachment.data, or fetching Attachment.url; that is done once 
    // (see AttachmentContent) since this element is validated once per profile. The checks below 
    // still run on every pass, since max comes from the profile
    AttachmentContent content = getAttachmentContent(frame, element, size >= 0 || max >= 0 || hash != null);
    if (content.hasFetchError()) {
      warning(frame, errors, "2025-06-25", IssueType.STRUCTURE, theStack, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_FETCH_ERROR,  content.getFetchError());
    }

    if (content.hasNotALink()) {
      hint(frame, errors, "2026-09-03", IssueType.INFORMATIONAL, theStack, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_URL_NOT_A_LINK, content.getNotALink());
    }

    if (content.hasDecodeError()) {
      rule(frame, errors, "2025-06-25", IssueType.STRUCTURE, theStack, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_B64_DECODE_FAIL, "data", content.getDecodeError());
      ok = false;
    }

    warning(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, (element.hasChild("data", false) || element.hasChild("url", false)) || (element.hasChild("contentType", false) || element.hasChild("language", false)), 
        I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_NO_CONTENT);
    
    if (max > -1 && content.hasContent()) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, content.getLength() <= max, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_TOO_LONG, content.getLength(), max) && ok;
    }

    if (size > -1 && content.hasContent()) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, content.getLength() == size, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_SIZE_CORRECT, size, content.getLength()) && ok;
    }

    if (hash != null && content.getSha1() != null) {
      ok = rule(frame, errors, "2025-06-25", IssueType.STRUCTURE, theStack, Arrays.equals(content.getSha1(), hash), I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_HASH_MISMATCH, hash64, Base64.getEncoder().encodeToString(content.getSha1())) && ok;
    }

    return ok;
  }

  private byte[] readBase64Data(ValidationFrame frame, List<ValidationMessage> errors, NodeStack theStack, String name, String b64) {
    try {
      return Utilities.decodeBase64(b64, false);
    } catch (Exception e) {
      rule(frame, errors, "2025-06-25", IssueType.STRUCTURE, theStack, false, I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_B64_DECODE_FAIL, name, e.getMessage());
    }
    return null;
  }

  /**
   * Read the content of an attachment - see {@link AttachmentContent} for what is found, and where it's kept
   *
   * @param needed whether one of the checks actually needs the content. Attachment.data is decoded either way,
   *   since decoding is how we find out that it is not valid, but Attachment.url is only fetched if the content
   *   is needed - a profile validated later may have a maxSize, and then it is fetched at that point
   */
  private AttachmentContent getAttachmentContent(ValidationFrame frame, Element element, boolean needed) {
    AttachmentContent res = frame.getAttachmentContents().get(element);
    if (res != null) {
      return res;
    }
    boolean wantHash = element.hasChild("hash");
    if (element.hasChild("data", false)) {
      res = AttachmentContent.none();
      String b64 = element.getChildValue("data");
      // Note: If the value isn't valid, we're not recording an error here, as the test to the
      // child Base64Binary will catch it and we don't want to log it twice
      if (Base64Util.isValidBase64(b64)) {
        try {
          // this is the one place the whole content is held in memory at once. Decoding it in chunks would
          // avoid that, but only the whole-array decoder checks that nothing follows the padding, and it
          // words the error differently, so the checking is worth more than the memory here. Whitespace
          // is ignored (readers should ignore it), so it makes no difference to the size or the hash
          res = summariseContent(Utilities.decodeBase64(b64, false), wantHash);
        } catch (Exception e) {
          res = AttachmentContent.decodeError(e.getMessage());
        }
      }
    } else if (element.hasChild("url", false)) {
      if (!needed) {
        return AttachmentContent.none(); // not remembered: it may be needed, and fetched, for a later profile
      }
      String url = element.getChildValue("url");
      if (url == null) {
        // the url is there, but has no value - only extensions (a data-absent-reason, say). There's nothing to fetch
        res = AttachmentContent.none();
        frame.getAttachmentContents().put(element, res);
        return res;
      }
      boolean web = url.startsWith("http://") || url.startsWith("https://");
      if (web && fetcher == null) {
        res = AttachmentContent.fetchError(context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_NO_FETCHER, url));
      } else if (!web && url.startsWith("file:") && frame.getSettings().isNoLocalFileContent()) {
        // not read, and the message is the same whatever is (or isn't) at the path
        res = AttachmentContent.fetchError(context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_UNKNOWN_URL_SCHEME, url));
      } else if (web || url.startsWith("file:")) {
        // these are fetched from outside, so the url alone says what the content is, and it's fetched once in the session
        return fetchAttachmentContent(frame, url);
      } else if (isDirectlyAccessibleUrl(url)) {
        res = AttachmentContent.fetchError(context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_UNKNOWN_URL_SCHEME, url));
      } else {
        res = AttachmentContent.notALink(url);
      }
    } else {
      res = AttachmentContent.none();
    }
    frame.getAttachmentContents().put(element, res);
    return res;
  }

  /**
   * Fetch the content of an attachment from an http:, https: or file: url, once in the session. The hash is always
   * calculated, since the next attachment with this url may have a hash to check even if this one doesn't
   */
  private AttachmentContent fetchAttachmentContent(ValidationFrame frame, String url) {
    Map<String, AttachmentContent> cache = frame.getSession().getAttachmentContents();
    AttachmentContent res = cache.get(url);
    if (res == null) {
      try {
        if (url.startsWith("file:")) {
          try (InputStream stream = ManagedFileAccess.inStream(url.substring(5))) {
            res = summariseContent(stream, true);
          }
        } else {
          byte[] cnt = fetcher.fetchRaw(resourceValidator(), frame, url);
          res = cnt == null ? AttachmentContent.none() : summariseContent(cnt, true);
        }
      } catch (Exception e) {
        if (STACK_TRACE) e.printStackTrace();
        res = AttachmentContent.fetchError(context.formatMessage(I18nConstants.TYPE_SPECIFIC_CHECKS_DT_ATT_URL_ERROR, url, e.getMessage()));
      }
      AttachmentContent existing = cache.putIfAbsent(url, res);
      if (existing != null) {
        res = existing;
      }
    }
    return res;
  }

  /**
   * Is this URL something that could be fetched at all, if we knew the scheme?
   *
   * Attachment.url is a url, but it is very often not a locator: a urn:uuid: naming another entry
   * in the same bundle, a cid: into the surrounding package, or a relative reference. Those are
   * perfectly legitimate, and there is nothing to report about them beyond the fact that the
   * content was therefore not checked. An absolute URL with a scheme we do not handle is a
   * different matter - that one is worth a warning, since it could have been fetched.
   */
  private boolean isDirectlyAccessibleUrl(String url) {
    int i = url.indexOf(":");
    if (i < 1) {
      return false; // relative, or a fragment: names the content, does not locate it
    }
    return !Utilities.existsInList(url.substring(0, i).toLowerCase(), "urn", "cid", "mailto", "tel");
  }

  /**
   * Measure the content, and hash it if there's a hash to check it against, reading it in chunks so that a 
   * file attachment is never held in memory in one piece
   */
  private AttachmentContent summariseContent(InputStream stream, boolean wantHash) throws IOException, NoSuchAlgorithmException {
    MessageDigest sha1 = wantHash ? MessageDigest.getInstance("SHA-1") : null;
    byte[] buffer = new byte[8192];
    long length = 0;
    int count = stream.read(buffer);
    while (count > -1) {
      length = length + count;
      if (sha1 != null) {
        sha1.update(buffer, 0, count);
      }
      count = stream.read(buffer);
    }
    return AttachmentContent.content(length, sha1 == null ? null : sha1.digest());
  }

  /**
   * Measure the content, and hash it if there's a hash to check it against. The content is not kept - see 
   * {@link AttachmentContent}
   */
  private AttachmentContent summariseContent(byte[] content, boolean wantHash) throws NoSuchAlgorithmException {
    return AttachmentContent.content(content.length, wantHash ? MessageDigest.getInstance("SHA-1").digest(content) : null);
  }

  // implementation

  private boolean checkRange(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Range fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".low", focus.getNamedChild("low", false), fixed.getLow(), fixedSource, "low", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".high", focus.getNamedChild("high", false), fixed.getHigh(), fixedSource, "high", focus, pattern, context) && ok;
    return ok;
  }

  private boolean checkRatio(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Ratio fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".numerator", focus.getNamedChild("numerator", false), fixed.getNumerator(), fixedSource, "numerator", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".denominator", focus.getNamedChild("denominator", false), fixed.getDenominator(), fixedSource, "denominator", focus, pattern, context) && ok;
    return ok;
  }

  private boolean checkNarrative(ValidationContext valContext, List<ValidationMessage> errors, String path,Element element, Element resource, StructureDefinition profile,
      ElementDefinition definition, String parentType, NodeStack stack, ResourcePercentageLogger pct, ValidationMode vmode) throws FHIRException {
    boolean ok = true;
    XhtmlNode div = element.hasChild("div") ? element.getNamedChild("div").getXhtml() : null;
    if (ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_NARRATIVE_SOURCE_CONTROL) != null) {
      String level = ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_NARRATIVE_SOURCE_CONTROL);
      if (div != null) {
        for (XhtmlNode x : div.getChildNodes()) {
          if (x.hasContent()) {
            if (!hasClass(x.getAttribute("class"), "generated", "boilerplate", "original")) {
              switch (level) {
              case "hint" :
              case "information" :
                hint(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                    false, I18nConstants.XHTML_CONTROL_NO_SOURCE, Utilities.limitString(x.allText(), 30), profile);
                break;
              case "warning" :
                warning(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                    false, I18nConstants.XHTML_CONTROL_NO_SOURCE, Utilities.limitString(x.allText(), 30), profile);
                break;
              case "error" :
                ok = rule(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                    false, I18nConstants.XHTML_CONTROL_NO_SOURCE, Utilities.limitString(x.allText(), 30), profile) && ok;
                break;
              default:
                // not a level this check knows
              }
            }
          }
        }
      }
    }
    if (definition.hasExtension(ExtensionDefinitions.EXT_NARRATIVE_LANGUAGE_CONTROL)) {
      Set<String> langs = new HashSet<>();
      if (div != null) { // no div (or one that couldn't be read): no languages; the missing div is reported by the cardinality check
        for (XhtmlNode node : div.getChildNodes()) {
          if (node.getNodeType() == NodeType.Element && "div".equals(node.getName()) && XhtmlValidator.isLangDiv(node)) {
            langs.add(node.getAttribute("xml:lang"));
          }
        }
      }
      for (Extension ext : definition.getExtensionsByUrl(ExtensionDefinitions.EXT_NARRATIVE_LANGUAGE_CONTROL)) {
        if (ext.hasValue() && ext.getValue().primitiveValue() != null) {
          String code = ext.getValue().primitiveValue();
          switch (code) {
          case "_no" :
            ok = rule(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                langs.isEmpty(), I18nConstants.XHTML_CONTROL_NO_LANGS, CommaSeparatedStringBuilder.join(", ", langs), profile) && ok;
            break;
          case "_yes" :
            ok = rule(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                !langs.isEmpty(), I18nConstants.XHTML_CONTROL_LANGS_REQUIRED, CommaSeparatedStringBuilder.join(", ", langs), profile) && ok;
            break;
          case "_resource" :
            String rl = resource.getNamedChildValue("language");
            if (langs.isEmpty()) {
              warning(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                  !langs.isEmpty(), rl == null ? I18nConstants.XHTML_CONTROL_LANGS_NONE_NO_DEFAULT : I18nConstants.XHTML_CONTROL_LANGS_NONE, rl, profile);
            } else if (rl == null) {
              warning(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                  !langs.isEmpty(), I18nConstants.XHTML_CONTROL_LANGS_NO_DEFAULT, CommaSeparatedStringBuilder.join(", ", langs), profile);

            } else {
              ok = rule(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                langs.contains(rl), I18nConstants.XHTML_CONTROL_LANGS_REQUIRED_DEF, rl, CommaSeparatedStringBuilder.join(", ", langs), profile) && ok;
            }
            break;
         default :
            if (langs.isEmpty()) {
              warning(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                  !langs.isEmpty(), I18nConstants.XHTML_CONTROL_LANGS_NONE2, code, profile);
            } else {
              ok = rule(valContext.getFrame(), errors, "2025-06-07", IssueType.BUSINESSRULE, element.line(), element.col(), path,
                langs.contains(code), I18nConstants.XHTML_CONTROL_LANGS_REQUIRED_LANG, code, CommaSeparatedStringBuilder.join(", ", langs), profile) && ok;
            }
          }
        }
      }
    }
    if (element.hasExtension(ExtensionDefinitions.EXT_TEXT_LINK)) {
      if (div == null) {
        ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.STRUCTURE, element.line(), element.col(), path,
            !Utilities.noString(element.getNamedChildValue("display", false)), I18nConstants.TEXT_LINK_NO_DIV) && ok;      
      } else for (Element ex : element.getExtensions(ExtensionDefinitions.EXT_TEXT_LINK)) {
        NodeStack estack = stack.push(ex, ex.getIndex(), definition, definition);
        for (Element htmlid : ex.getExtensions("htmlid")) {
          String id = htmlid.getNamedChildValue("value");
          if (id != null && !divHasId(div, id)) {
            ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.STRUCTURE, element.line(), element.col(), path,
                !Utilities.noString(element.getNamedChildValue("display", false)), I18nConstants.TEXT_LINK_NO_ID, id) && ok;
          }
        }
        String data = ex.getExtensionString("data");
        String type = null;
        if (data == null) {
          ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.STRUCTURE, element.line(), element.col(), path,
              !Utilities.noString(element.getNamedChildValue("display", false)), I18nConstants.TEXT_LINK_NO_DATA) && ok;            
        } else if (data.startsWith("#")) {
          String idref = data.substring(1);
          List<Element> matches = getFragmentMatches(valContext.getFrame(), resource, idref, stack);

          if (matches.size() == 0) {
            ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.NOTFOUND, stack, false, I18nConstants.TEXT_LINK_DATA_NOT_FOUND, data) && ok;                
          } else {
            if (matches.size() > 1) {
              ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.INVALID, stack, false, I18nConstants.TEXT_LINK_DATA_MULTIPLE_MATCHES, data) && ok;
            }
            type = matches.get(0).fhirType();
          } 
        } else {
          String fragment = null;
          String url = null;
          if (data.contains("#")) {
            url = data.substring(0, data.indexOf("#"));
            fragment = data.substring(data.indexOf("#")+1);
          } else {
            url = data;
          }
          List<Element> matches = getUrlMatches(resource, url, stack);
          if (matches.size() == 0) {
            ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.NOTFOUND, stack, false, I18nConstants.TEXT_LINK_DATA_NOT_FOUND, data) && ok;                
          } else {
            if (matches.size() > 1) {
              ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.INVALID, stack, false, I18nConstants.TEXT_LINK_DATA_MULTIPLE_MATCHES, data) && ok;
            }
            type = matches.get(0).fhirType();
            if (fragment != null) {
              matches = getFragmentMatches(valContext.getFrame(), matches.get(0), fragment, stack);
              if (matches.size() == 0) {
                ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.NOTFOUND, stack, false, I18nConstants.TEXT_LINK_DATA_NOT_FOUND, data) && ok;                
              } else {
                if (matches.size() > 1) {
                  ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.INVALID, stack, false, I18nConstants.TEXT_LINK_DATA_MULTIPLE_MATCHES, data) && ok;
                }
                type = matches.get(0).fhirType();
              } 
            }
          } 
        }
        if (ex.hasExtension("selector")) {
          String expression = ex.getExtensionString("selector");
          try {
            ExpressionNode expr = parseExpression(valContext.getFrame(), ex, expression, false);
            if (type != null) {
              // checkOnTypes, not check: check doesn't hand back the warnings about the types
              List<FHIRPathEngine.IssueMessage> warnings = new ArrayList<>();
              fpe.checkOnTypes(null, valContext.getFHIRPathFrame(fpe), resource.fhirType(), resource.fhirType(), Collections.singletonList(type), expr, warnings);
              for (FHIRPathEngine.IssueMessage w : warnings) {
                warning(valContext.getFrame(), errors, "2026-12-29", IssueType.INVALID, stack, false, I18nConstants.TEXT_LINK_SELECTOR_WARNING, expression, w.getMessage());
              }
            }
          } catch (Exception e) {
            ok = rule(valContext.getFrame(), errors, "2025-05-17", IssueType.INVALID, stack, false, I18nConstants.TEXT_LINK_SELECTOR_INVALID, expression, e.getMessage()) && ok;            
          }
        }
      }
    }
      /*

    Complex Extension: Used to denote which portions of the narrative are linked to (usually, generated from) structured data in resources. This information might be used in several different ways, including translating and regenerating narrative in applications that are using/presenting the narrative.

    html: string: The id attribute on an element in the xhtml narrative
    data: uri: The id attribute on a resource element (#{id}, relative#{id} or https://absolute#{id})
    selector: string: FHIRPath that selects a subset of the identified data. This sub-extension exists because in some circumstances, the specific data items are in resources where the constructor of the narrative can't introduce specific ids on the relevent elements
    */
    return ok;
  }

  private boolean hasClass(String clss, String string, String string2, String string3) {
    if (clss == null) {
      return false;
    }
    // any one of the classes of the node may be the one that says what its source is
    for (String s : clss.split("\\ ")) {
      if (Utilities.existsInList(s, string, string2, string3)) {
        return true;
      }
    }
    return false;
  }
  private boolean divHasId(XhtmlNode node, String id) {
    if (node.hasAttribute("id") && id.equals(node.getAttribute("id"))) {
      return true;
    }
    for (XhtmlNode c : node.getChildNodes()) {
      if (divHasId(c, id)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The binding and the target profiles of an element of type CodeableReference are stated on the element, and apply
   * to its concept and its reference respectively. (The two children are also validated as what the data type
   * defines them to be: a CodeableConcept with no binding, and a Reference to any resource)
   */
  private boolean checkCodeableReference(ValidationContext valContext, List<ValidationMessage> errors, boolean checkBindings, String path, Element element,
      StructureDefinition profile, ElementDefinition definition, String parentType, NodeStack stack, ResourcePercentageLogger pct, ValidationMode mode) {
    boolean ok = true;
    Element concept = element.getNamedChild("concept", false);
    if (concept != null && definition.hasBinding()) {
      BooleanHolder bh = new BooleanHolder();
      if (checkBindings) {
        NodeStack conceptStack = stack.push(concept, -1, null, null);
        conceptStack.setElementPolicy(stack.getElementPolicy());
        checkCodeableConcept(valContext, errors, path + ".concept", concept, profile, definition, conceptStack, bh);
        ok = bh.ok() && ok;
      }
    }
    Element reference = element.getNamedChild("reference", false);
    TypeRefComponent type = definition.getType("CodeableReference");
    if (reference != null && type != null && (type.hasTargetProfile() || type.hasVersioning())) {
      // the checks of a reference read the rules from a type Reference: say the same thing that way
      ElementDefinition asReference = new ElementDefinition();
      asReference.setId(definition.getId());
      asReference.setPath(definition.getPath());
      asReference.setBase(definition.getBase());
      TypeRefComponent rt = asReference.addType();
      rt.setCode("Reference");
      for (CanonicalType tp : type.getTargetProfileList()) {
        rt.getTargetProfileList().add(tp);
      }
      if (type.hasVersioning()) {
        rt.setVersioning(type.getVersioning());
      }
      for (Enumeration<ElementDefinition.AggregationMode> a : type.getAggregationList()) {
        rt.getAggregationList().add(a);
      }
      ok = checkReference(valContext, errors, path + ".reference", reference, profile, asReference, parentType, stack.push(reference, -1, null, null), pct, mode) && ok;
    }
    return ok;
  }

  private boolean checkReference(ValidationContext valContext,
                                 List<ValidationMessage> errors,
                                 String path,
                                 Element element,
                                 StructureDefinition profile,
                                 ElementDefinition container,
                                 String parentType,
                              NodeStack stack, ResourcePercentageLogger pct, ValidationMode vmode) throws FHIRException {
    boolean ok = true;
    Reference reference = ObjectConverter.readAsReference(element);

    String ref = reference.getReference();
    if (Utilities.noString(ref)) {
      if (!path.contains("element.pattern")) { // this business rule doesn't apply to patterns
        // (a reference that says why there is nothing in it - a data-absent-reason or a null flavor, on the Reference
        // or on its reference - is not expected to have a display)
        if (Utilities.noString(reference.getIdentifier().getSystem()) && Utilities.noString(reference.getIdentifier().getValue()) && !saysWhyDataIsMissing(element)) {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path,
            !Utilities.noString(element.getNamedChildValue("display", false)), I18nConstants.REFERENCE_REF_NODISPLAY);
        }
        // a reference with no url (an identifier, usually): the type it states is all that says what it refers to
        if (reference.hasType() && container != null && container.getType("Reference") != null) {
          return checkStatedReferenceType(valContext, errors, path, element, profile, container, reference);
        }
      }
      return true;
    } else if (Utilities.existsInList(ref, "http://tools.ietf.org/html/bcp47")) {
      // special known URLs that can't be validated but are known to be valid
      return true;
    } else {
      boolean refIsNonWhitespace = NON_WHITESPACE.matcher(ref).matches();
      ok = rule(valContext.getFrame(), errors, "2025-05-07", IssueType.INVALID, element.line(), element.col(), path, refIsNonWhitespace, I18nConstants.REFERENCE_REF_INVALID_REF, ref) && ok;
    }

    boolean refHasNoWhitespace = NON_WHITESPACE.matcher(ref).matches();
    if (refHasNoWhitespace) {
      warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, !isSuspiciousReference(valContext.getFrame(), ref), I18nConstants.REFERENCE_REF_SUSPICIOUS, ref);
    }

    BooleanHolder bh = new BooleanHolder();
    ResolvedReference we = localResolve(valContext.getFrame(), ref, stack, errors, path, valContext.getRootResource(), valContext.getGroupingResource(), element, bh);
    ok = bh.ok() && ok;
    IValidationPolicyAdvisor.ReferenceDestinationType refType;
    if (ref.startsWith("#")) {
      valContext.getInternalRefs().add(ref.substring(1));
      refType = IValidationPolicyAdvisor.ReferenceDestinationType.CONTAINED;
    } else {
      if (we == null) {
        refType = IValidationPolicyAdvisor.ReferenceDestinationType.EXTERNAL;
      } else {
        refType = IValidationPolicyAdvisor.ReferenceDestinationType.INTERNAL;
      }
    }
    boolean conditional = ref.contains("?") && context.getResourceNamesAsSet().contains(ref.substring(0, ref.indexOf("?")));
    // ElementDefinition.type.versioning: the profile can say that the reference has to be to a specific version of
    // the target, or that it must not be. That is about references by URL: a reference to a contained resource, a
    // conditional reference or a urn: has no version to give
    ElementDefinition.ReferenceVersionRules versioning = versioningRule(container);
    if (versioning != null && !ref.startsWith("#") && !conditional && !ref.startsWith("urn:")) {
      boolean versioned = ref.contains("/_history/");
      if (versioning == ElementDefinition.ReferenceVersionRules.SPECIFIC) {
        ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.BUSINESSRULE, element.line(), element.col(), path, versioned, I18nConstants.REFERENCE_REF_VERSION_REQUIRED, ref) && ok;
      } else if (versioning == ElementDefinition.ReferenceVersionRules.INDEPENDENT) {
        ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.BUSINESSRULE, element.line(), element.col(), path, !versioned, I18nConstants.REFERENCE_REF_VERSION_PROHIBITED, ref) && ok;
      }
    }
    // the policy advisor is asked about every reference. Unless it says otherwise, references to contained resources
    // and to other resources in what is being validated are fully validated
    ReferenceValidationPolicy pol = policyAdvisor.policyForReference(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), profile, container, path, ref, refType);

    if (conditional) {
      boolean test = isSearchUrl(context, ref);
          //("^\\?([\\w-]+(=[\\w-]*)?(&[\\w-]+(=[\\w-]*)?)*)?$"),
      ok = rule(valContext.getFrame(), errors, "2023-02-20", IssueType.INVALID, element.line(), element.col(), path, test, I18nConstants.REFERENCE_REF_QUERY_INVALID, ref) && ok;
      ok = rule(valContext.getFrame(), errors, "2026-09-03", IssueType.INVALID, element.line(), element.col(), path, inTransaction(valContext), I18nConstants.REFERENCE_REF_QUERY_NOT_TRANSACTION, ref) && ok;
    } else if (pol.checkExists()) {
      if (we == null) {
        if (refType != IValidationPolicyAdvisor.ReferenceDestinationType.CONTAINED) {
          if (fetcher == null) {
            throw new FHIRException(context.formatMessage(I18nConstants.RESOURCE_RESOLUTION_SERVICES_NOT_PROVIDED));
          } else {
            Element ext = null;
            Map<String, Element> fetchCache = valContext.getFrame().getSession().getFetchCache();
            // null in the cache: it couldn't be resolved before. So containsKey() before get(), or a resource another thread adds in between looks like that null
            if (fetchCache.containsKey(ref)) {
              ext = fetchCache.get(ref);
            } else {
              try {
                ext = fetcher.fetch(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), ref);
              } catch (Exception e) {
                if (STACK_TRACE) e.printStackTrace();
                ext = null;

                // it's probably an error, but here we're just giving the user information about why resolution failed
                hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), path,
                  false, I18nConstants.REFERENCE_RESOLUTION_FAILED, ref, e.getClass().getName(), e.getMessage());

              }
              if (ext != null) {
                valContext.getFrame().getSession().getFetchCache().put(ref, ext);
              }
            }
            we = ext == null ? null : makeExternalRef(valContext.getFrame(), ext, path);
          }
        }
      }
      boolean rok = (valContext.getFrame().getSettings().isAllowExamplesInReferences() && (ref.contains("example.org") || ref.contains("acme.com")))
        || (we != null || pol == ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS);
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, rok, I18nConstants.REFERENCE_REF_CANTRESOLVE, ref) && ok;
    }

    String ft;
    if (we != null) {
      ft = we.getType();
    } else if (conditional) {
      // a conditional reference names its type before the '?', and conditional is only true
      // because that name is a known resource type. Parsing it as a path instead splits on the
      // '/'s inside the search parameter values, which is nonsense (see #2474)
      ft = ref.substring(0, ref.indexOf("?"));
    } else {
      ft = tryParse(valContext.getFrame(), ref);
    }

    if (reference.hasType()) { // R4 onwards...
      // the type has to match the specified
      ok = checkStatedReferenceType(valContext, errors, path, element, profile, container, reference) && ok;
      // the type has to match the actual
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path,
        ft == null || ft.equals(reference.getType()), I18nConstants.REFERENCE_REF_BADTARGETTYPE, reference.getType(), ft) && ok;
    }

    if (we != null && pol.checkType()) {
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, ft != null,
        I18nConstants.REFERENCE_REF_NOTYPE)) {
        // we validate as much as we can. First, can we infer a type from the profile?
        boolean rok = false;
        TypeRefComponent type = getReferenceTypeRef(container.getTypeList());
        if (type.hasTargetProfile() && !type.hasTargetProfile("http://hl7.org/fhir/StructureDefinition/Resource")) {
          Set<String> types = new HashSet<>();
          List<StructureDefinition> profiles = new ArrayList<>();
          for (UriType u : type.getTargetProfileList()) {
            if (!u.hasValue()) {
              continue; // a targetProfile with only an id or extensions names no profile
            }
            StructureDefinition sd = resolveProfile(valContext.getFrame(), profile, u);
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, sd != null,
              I18nConstants.REFERENCE_REF_CANTRESOLVEPROFILE, u.getValue())) {
              types.add(sd.getType());
              if (ft.equals(sd.getType())) {
                rok = true;
                profiles.add(sd);
              }
            } else {
              ok = false;
            }
          }
          if (!pol.checkValid()) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, profiles.size() > 0,
              I18nConstants.REFERENCE_REF_CANTMATCHTYPE, ref, StringUtils.join("; ", sorted(type.getTargetProfileList()))) && ok;
          } else {
            Map<StructureDefinition, List<ValidationMessage>> badProfiles = new LinkedHashMap<>();
            Map<StructureDefinition, List<ValidationMessage>> goodProfiles = new LinkedHashMap<>();
            int goodCount = 0;
            for (StructureDefinition pr : profiles) {
              List<ValidationMessage> profileErrors = new ArrayList<ValidationMessage>();
              validateResource(we.valContext(valContext, pr), profileErrors, we.getResource(), we.getFocus(), pr,
                IdStatus.OPTIONAL, we.getStack().resetIds(), ResourcePercentageLogger.untracked(), vmode.withReason(ValidationInformation.ValidationReason.MatchingSlice), true, false);
              if (!hasErrors(profileErrors)) {
                goodCount++;
                goodProfiles.put(pr, profileErrors);
                trackUsage(pr, valContext, element);
              } else {
                badProfiles.put(pr, profileErrors);
              }
            }
            if (goodCount == 1) {
              if (valContext.getFrame().getSettings().isShowMessagesFromReferences()) {
                for (ValidationMessage vm : goodProfiles.values().iterator().next()) {
                  if (!errors.contains(vm)) {
                    errors.add(vm);
                    ok = !vm.isError() && ok; // a warning or hint about the target is not a failure of the reference
                  }
                }
              }

            } else if (goodProfiles.size() == 0) {
              if (!valContext.getFrame().getSettings().isShowMessagesFromReferences()) {
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, areAllBaseProfiles(profiles),
                  I18nConstants.REFERENCE_REF_CANTMATCHCHOICE, ref, asList(type.getTargetProfileList())) && ok;
                for (StructureDefinition sd : badProfiles.keySet()) {
                  slicingHint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false, false, 
                    context.formatMessage(I18nConstants.DETAILS_FOR__MATCHING_AGAINST_PROFILE_, ref, sd.getVersionedUrl()), 
                    errorSummaryForSlicingAsHtml(badProfiles.get(sd)), badProfiles.get(sd));
                }
              } else {
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, profiles.size() == 1,
                  I18nConstants.REFERENCE_REF_CANTMATCHCHOICE, ref, asList(type.getTargetProfileList())) && ok;
                for (List<ValidationMessage> messages : badProfiles.values()) {
                  for (ValidationMessage vm : messages) {
                    if (!errors.contains(vm)) {
                      errors.add(vm);
                      ok = !vm.isError() && ok;
                    }
                  }
                }
              }
            } else {
              if (!valContext.getFrame().getSettings().isShowMessagesFromReferences()) {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false,
                  I18nConstants.REFERENCE_REF_MULTIPLEMATCHES, ref, asListByUrl(goodProfiles.keySet()));
                for (StructureDefinition sd : badProfiles.keySet()) {
                  slicingHint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false,
                    false,  context.formatMessage(I18nConstants.DETAILS_FOR__MATCHING_AGAINST_PROFILE_, ref, sd.getVersionedUrl()),
                      errorSummaryForSlicingAsHtml(badProfiles.get(sd)), badProfiles.get(sd));
                }
              } else {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false,
                  I18nConstants.REFERENCE_REF_MULTIPLEMATCHES, ref, asListByUrl(goodProfiles.keySet()));
                for (List<ValidationMessage> messages : goodProfiles.values()) {
                  for (ValidationMessage vm : messages) {
                    if (!errors.contains(vm)) {
                      errors.add(vm);
                      ok = !vm.isError() && ok;
                    }
                  }
                }
              }
            }
          }
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, rok,
            I18nConstants.REFERENCE_REF_BADTARGETTYPE, ft, types.toString()) && ok;
        }
        if (type.hasAggregation() && !valContext.getFrame().isNoCheckAggregation()) {
          boolean modeOk = false;
          CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
          boolean anyMode = false;
          for (Enumeration<AggregationMode> mode : type.getAggregationList()) {
            if (mode.getValue() == null) {
              continue; // an aggregation with no value (only an id or extensions) says nothing
            }
            anyMode = true;
            b.append(mode.getCode());
            if (mode.getValue().equals(AggregationMode.CONTAINED) && refType == IValidationPolicyAdvisor.ReferenceDestinationType.CONTAINED) {
              modeOk = true;
            } else if (mode.getValue().equals(AggregationMode.BUNDLED)) {
              // are we enforcing bundle references?
              boolean inBundle = stack.isInBundle();
              boolean enforceBundleAggregation = inBundle || ( valContext.getFrame().getSettings().getEnforceAggregationOutsideBundles() != null ? valContext.getFrame().getSettings().getEnforceAggregationOutsideBundles() : !VersionUtilities.isR5Plus(context.getFHIRVersion()));
              if (!enforceBundleAggregation || refType == IValidationPolicyAdvisor.ReferenceDestinationType.INTERNAL) {
                modeOk = true;
              }
            } else if (mode.getValue().equals(AggregationMode.REFERENCED) && (refType != IValidationPolicyAdvisor.ReferenceDestinationType.CONTAINED)) {
              modeOk = true;
            }
          }
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, modeOk || !anyMode,
            I18nConstants.REFERENCE_REF_AGGREGATION, refType.toCode(), b.toString()) && ok;
        }
      }
    }
    if (we == null) {
      TypeRefComponent type = getReferenceTypeRef(container.getTypeList());
      boolean okToRef = !type.hasAggregation() || type.hasAggregation(AggregationMode.REFERENCED);
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, okToRef, I18nConstants.REFERENCE_REF_NOTFOUND_BUNDLE, ref) && ok;
    }
    if (we == null && ft != null && valContext.getFrame().getSettings().isAssumeValidRestReferences()) {
      // if we == null, we inferred ft from the reference. if we are told to treat this as gospel
      TypeRefComponent type = getReferenceTypeRef(container.getTypeList());
      Set<String> types = new HashSet<>();
      StructureDefinition sdFT = profileUtilities.findProfileStr("http://hl7.org/fhir/StructureDefinition/"+ft, profile);
      boolean rok = false;
      for (CanonicalType tp : type.getTargetProfileList()) {
        StructureDefinition sd =profileUtilities.findProfile(tp, profile);
        if (sd != null) {
          types.add(sd.getType());
          StructureDefinition sdF = sdFT;
          while (sdF != null) {
            if (sdF.getType().equals(sd.getType())) {
              rok = true;
              break;
            }
            sdF = sdF.hasBaseDefinition() ?profileUtilities.findProfile(sdF.getBaseDefinitionElement(), sdF) : null;
          }
        }
      }
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, types.isEmpty() || rok,
        I18nConstants.REFERENCE_REF_BADTARGETTYPE2, ft, ref, types) && ok;

    }
    if (pol == ReferenceValidationPolicy.CHECK_VALID) {
      // todo....
    }
    
    // todo: if the content is a resource, check that Reference.type is describing a resource
    return ok;
  }

  private List<String> sorted(List<CanonicalType> list) {
    List<String> res = new ArrayList<String>();
    for (CanonicalType ct : list) {
      res.add(ct.asStringValue());
    }
    Collections.sort(res);
     return res;
  }

  private boolean isSuspiciousReference(ValidationFrame frame, String url) {
    if (!frame.getSettings().isAssumeValidRestReferences() || url == null || Utilities.isAbsoluteUrl(url) || url.startsWith("#")) {
      return false;
    }
    String[] parts = url.split("\\/");
    if (parts.length == 2 && context.getResourceNames().contains(parts[0]) && Utilities.isValidId(parts[1])) {
      return false;
    }
    if (parts.length == 4 && context.getResourceNames().contains(parts[0]) && Utilities.isValidId(parts[1]) && "_history".equals(parts[2]) && Utilities.isValidId(parts[3])) {
      return false;
    }
    return true;
  }

  private String asListByUrl(Collection<StructureDefinition> coll) {
    List<StructureDefinition> list = new ArrayList<>();
    list.addAll(coll);
    Collections.sort(list, new StructureDefinitionSorterByUrl());
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (StructureDefinition sd : list) {
      b.append(sd.getVersionedUrl());
    }
    return b.toString();
  }

  private String asList(Collection<CanonicalType> coll) {
    List<CanonicalType> list = new ArrayList<>();
    list.addAll(coll);
    Collections.sort(list, new CanonicalTypeSorter());
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (CanonicalType c : list) {
      b.append(c.getValue());
    }
    return b.toString();
  }

  private boolean areAllBaseProfiles(List<StructureDefinition> profiles) {
    for (StructureDefinition sd : profiles) {
      // a base definition is the definition of the type itself (what the target fails against one is reported
      // at the target). A profile - one of the specification's own, such as vitalsigns, included - is not one
      if (sd.getDerivation() == TypeDerivationRule.CONSTRAINT) {
        return false;
      }
    }
    return true;
  }

  private String errorSummaryForSlicing(List<ValidationMessage> list) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ValidationMessage vm : list) {
      if (vm.getLevel() == IssueSeverity.ERROR || vm.getLevel() == IssueSeverity.FATAL || vm.isSlicingHint()) {
        b.append(vm.getLocation() + ": " + vm.getMessage());
      }
    }
    return b.toString();
  }

  private String errorSummaryForSlicingAsHtml(List<ValidationMessage> list) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ValidationMessage vm : list) {
      if (vm.isSlicingHint()) {
        b.append("<li>" + vm.getLocation() + ": " + vm.getSliceHtml() + "</li>");
      } else if (vm.getLevel() == IssueSeverity.ERROR || vm.getLevel() == IssueSeverity.FATAL) {
        b.append("<li>" + vm.getLocation() + ": " + vm.getHtml() + "</li>");
      }
    }
    return "<ul>" + b.toString() + "</ul>";
  }

  private boolean isCritical(List<ValidationMessage> list) {
    for (ValidationMessage vm : list) {
      if (vm.isSlicingHint() && vm.isCriticalSignpost()) {
        return true;
      }
    }
    return false;
  }
  
  private TypeRefComponent getReferenceTypeRef(List<TypeRefComponent> types) {
    for (TypeRefComponent tr : types) {
      if ("Reference".equals(tr.getCode())) {
        return tr;
      }
    }
    return null;
  }

  /**
   * Conditional references are only defined for transactions - see https://hl7.org/fhir/http.html#trules.
   * Anywhere else there is nothing for the server to resolve the search against, so a search URL in
   * Reference.reference is an error rather than a reference (see #2474).
   */
  private boolean inTransaction(ValidationContext valContext) {
    for (Element e : new Element[] {valContext.getGroupingResource(), valContext.getRootResource(), valContext.getResource()}) {
      if (e != null && "Bundle".equals(e.fhirType())) {
        return "transaction".equals(e.getNamedChildValue("type", false));
      }
    }
    return false;
  }

  private String checkResourceType(ValidationFrame frame, String type) {
    if (Utilities.noString(type)) {
      // no caller should ask for this, but if one does, don't ask the context for
      // "http://hl7.org/fhir/StructureDefinition/" - not every context survives it (see #2474)
      return null;
    }
    long t = System.nanoTime();
    try {
      // the name of a resource type: a part of a URL that is the name of a data type (id, code, date...) says
      // nothing about what the URL refers to
      StructureDefinition sd = context.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/" + type, VersionResolutionRules.defaultRule());
      if (sd != null && sd.getKind() == StructureDefinitionKind.RESOURCE)
        return type;
      else
        return null;
    } finally {
      frame.getTimeTracker().sd(t);
    }
  }

  private boolean checkSampledData(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, SampledData fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".origin", focus.getNamedChild("origin", false), fixed.getOrigin(), fixedSource, "origin", focus, pattern, context) && ok;
    if (VersionUtilities.isR5Plus(this.context.getFHIRVersion())) {
      ok = checkFixedValue(frame, errors, path + ".interval", focus.getNamedChild("interval", false), fixed.getIntervalElement(), fixedSource, "interval", focus, pattern, context) && ok;
      ok = checkFixedValue(frame, errors, path + ".intervalUnit", focus.getNamedChild("intervalUnit", false), fixed.getIntervalUnitElement(), fixedSource, "intervalUnit", focus, pattern, context) && ok;
      ok = checkFixedValue(frame, errors, path + ".codeMap", focus.getNamedChild("codeMap", false), fixed.getCodeMapElement(), fixedSource, "codeMap", focus, pattern, context) && ok;
      ok = checkFixedValue(frame, errors, path + ".offsets", focus.getNamedChild("offsets", false), fixed.getOffsetsElement(), fixedSource, "offsets", focus, pattern, context) && ok;
    } else {
      ok = checkFixedValue(frame, errors, path + ".period", focus.getNamedChild("period", false), fixed.getIntervalElement(), fixedSource, "period", focus, pattern, context) && ok;
    }
    ok = checkFixedValue(frame, errors, path + ".factor", focus.getNamedChild("factor", false), fixed.getFactorElement(), fixedSource, "factor", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".lowerLimit", focus.getNamedChild("lowerLimit", false), fixed.getLowerLimitElement(), fixedSource, "lowerLimit", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".upperLimit", focus.getNamedChild("upperLimit", false), fixed.getUpperLimitElement(), fixedSource, "upperLimit", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".dimensions", focus.getNamedChild("dimensions", false), fixed.getDimensionsElement(), fixedSource, "dimensions", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".data", focus.getNamedChild("data", false), fixed.getDataElement(), fixedSource, "data", focus, pattern, context) && ok;
    return ok;
  }

  private boolean checkReference(ValidationFrame frame, List<ValidationMessage> errors, String path, Element focus, Reference fixed, String fixedSource, boolean pattern, String context) {
    boolean ok = true;
    ok = checkFixedValue(frame, errors, path + ".reference", focus.getNamedChild("reference", false), fixed.getReferenceElement_(), fixedSource, "reference", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".type", focus.getNamedChild("type", false), fixed.getTypeElement(), fixedSource, "type", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".identifier", focus.getNamedChild("identifier", false), fixed.getIdentifier(), fixedSource, "identifier", focus, pattern, context) && ok;
    ok = checkFixedValue(frame, errors, path + ".display", focus.getNamedChild("display", false), fixed.getDisplayElement(), fixedSource, "display", focus, pattern, context) && ok;
    return ok;
  }

  private boolean codeinExpansion(ValueSetExpansionContainsComponent cnt, String system, String code) {
    for (ValueSetExpansionContainsComponent c : cnt.getContainsList()) {
      if (code.equals(c.getCode()) && system.equals(c.getSystem().toString()))
        return true;
      if (codeinExpansion(c, system, code))
        return true;
    }
    return false;
  }

  private boolean codeInExpansion(ValueSet vs, String system, String code) {
    for (ValueSetExpansionContainsComponent c : vs.getExpansion().getContainsList()) {
      if (code.equals(c.getCode()) && (system == null || system.equals(c.getSystem())))
        return true;
      if (codeinExpansion(c, system, code))
        return true;
    }
    return false;
  }

  private String describeReference(String reference, CanonicalResource target, BindingContext ctxt, String usageNote) {
    if (reference == null && target == null)
      return "null";
    String res = null;
    if (reference == null) {
      res = target.getVersionedUrl();
    } else if (target == null) {
      res = reference;
    } else {
      String uref = reference.contains("|") ? reference.substring(0, reference.lastIndexOf("|")) : reference;
      String vref = reference.contains("|") ? reference.substring(reference.lastIndexOf("|")+1) : null;
      if (uref.equals(target.getUrl()) && (vref == null || vref.equals(target.getVersion()))) {
        res = "'"+target.present()+"' ("+target.getVersionedUrl()+")";
      } else {
        res =  reference + "(which actually refers to '"+target.present()+"' (" + target.getVersionedUrl() + "))";
      }
    }
    switch (ctxt) {
    case ADDITIONAL: return context.formatMessage(Utilities.noString(usageNote) ? I18nConstants.BINDING_ADDITIONAL_D : I18nConstants.BINDING_ADDITIONAL_UC, res, usageNote);
    case MAXVS: return context.formatMessage(I18nConstants.BINDING_MAX, res);
    default: return res;
    }
  }

  private String describeTypes(List<TypeRefComponent> types) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (TypeRefComponent t : types) {
      b.append(t.getWorkingCode());
    }
    return b.toString();
  }

  protected ElementDefinition findElement(StructureDefinition profile, String name) {
    for (ElementDefinition c : profile.getSnapshot().getElementList()) {
      if (c.getPath().equals(name)) {
        return c;
      }
    }
    return null;
  }

  private ConceptDefinitionComponent getCodeDefinition(ConceptDefinitionComponent c, String code) {
    if (code.equals(c.getCode()))
      return c;
    for (ConceptDefinitionComponent g : c.getConceptList()) {
      ConceptDefinitionComponent r = getCodeDefinition(g, code);
      if (r != null)
        return r;
    }
    return null;
  }

  private ConceptDefinitionComponent getCodeDefinition(CodeSystem cs, String code) {
    for (ConceptDefinitionComponent c : cs.getConceptList()) {
      ConceptDefinitionComponent r = getCodeDefinition(c, code);
      if (r != null)
        return r;
    }
    return null;
  }

  private IndexedElement getContainedById(Element container, String id) {
    List<Element> contained = new ArrayList<Element>();
    container.getNamedChildren("contained", contained);
    for (int i = 0; i < contained.size(); i++) {
      Element we = contained.get(i);
      if (id.equals(we.getNamedChildValue(ID, false))) {
        return new IndexedElement(i, we, null);
      }
    }
    return null;
  }

  public IWorkerContext getContext() {
    return context;
  }

  private List<ElementDefinition> getCriteriaForDiscriminator(ValidationFrame frame, String path, ElementDefinition element, String discriminator, StructureDefinition profile, boolean removeResolve, StructureDefinition srcProfile) throws FHIRException {
    return getCriteriaForDiscriminator(frame, path, element, discriminator, profile, removeResolve, srcProfile, null);
  }

  /** the number of profiles that the types of the element name */
  private int typeProfileCount(ElementDefinition element) {
    int count = 0;
    for (TypeRefComponent type : element.getTypeList()) {
      count = count + type.getProfileList().size();
    }
    return count;
  }

  /**
   * The elements that have the values for a discriminator of a slice: in the profile itself, and then in each of the
   * profiles that the type of the slice names.
   * 
   * Where the type names more than one profile, content only has to conform to one of them, so what the profiles have 
   * are alternatives, not things that all apply. They are put in alternatives if there is one, one for each profile 
   * that has something, and not in the list that is returned. And the look in the profile itself is allowed to fail: 
   * it can only say what one profile has, and refuses when there are several
   */
  private List<ElementDefinition> getCriteriaForDiscriminator(ValidationFrame frame, String path, ElementDefinition element, String discriminator, StructureDefinition profile, boolean removeResolve, StructureDefinition srcProfile, 
      List<ElementDefinition> alternatives) throws FHIRException {
    boolean severalProfiles = typeProfileCount(element) > 1;
    List<ElementDefinition> elements = new ArrayList<ElementDefinition>();
    if ("value".equals(discriminator) && element.hasFixed()) {
      elements.add(element);
      return elements;
    }

    boolean dontFollowReference = false;
    
    if (removeResolve) {  // if we're doing profile slicing, we don't want to walk into the last resolve.. we need the profile on the source not the target
      if (discriminator.equals("resolve()")) {
        elements.add(element);
        return elements;
      }
      if (discriminator.endsWith(".resolve()")) {
        discriminator = discriminator.substring(0, discriminator.length() - 10);
        dontFollowReference = true;
      }
    }

    TypedElementDefinition ted = null;
    String fp = FHIRPathExpressionFixer.fixExpr(discriminator, null, context.getFHIRVersion());
    ExpressionNode expr = null;
    try {
      expr = parseExpression(frame, element, fp, true);
    } catch (Exception e) {
      if (STACK_TRACE) e.printStackTrace();
      throw new FHIRException(context.formatMessage(I18nConstants.DISCRIMINATOR_BAD_PATH, e.getMessage(), fp), e);
    }
    long t2 = System.nanoTime();
    try {
      ted = fpe.evaluateDefinition(frame.newFHIRPathFrame(fpe), expr, profile, new TypedElementDefinition(element), srcProfile, dontFollowReference);
    } catch (FHIRException e) {
      if (!severalProfiles) {
        throw e;
      }
      ted = null; // each of the profiles is looked in below
    }
    frame.getTimeTracker().sd(t2);
    if (ted != null)
      elements.add(ted.getElement());

    for (TypeRefComponent type : element.getTypeList()) {
      for (CanonicalType p : type.getProfileList()) {
        String id = p.hasExtension(ExtensionDefinitions.EXT_PROFILE_ELEMENT) ? p.getExtensionString(ExtensionDefinitions.EXT_PROFILE_ELEMENT) : null;
        StructureDefinition sd =profileUtilities.findProfile(p, profile);
        if (sd == null)
          throw new DefinitionException(context.formatMessage(I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p));
        profile = sd;
        if (id == null)
          element = sd.getSnapshot().getElementFirstRep();
        else {
          element = null;
          for (ElementDefinition t : sd.getSnapshot().getElementList()) {
            if (id.equals(t.getId()))
              element = t;
          }
          if (element == null)
            throw new DefinitionException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_ELEMENT__IN_PROFILE_, id, p));
        }
        expr = parseExpression(frame, type, fp, true);
        t2 = System.nanoTime();
        ted = fpe.evaluateDefinition(frame.newFHIRPathFrame(fpe), expr, profile, new TypedElementDefinition(element), srcProfile, dontFollowReference);
        frame.getTimeTracker().sd(t2);
        if (ted != null) {
          if (severalProfiles && alternatives != null) {
            alternatives.add(ted.getElement());
          } else {
            elements.add(ted.getElement());
          }
        }
      }
    }
    return elements;
  }


  private Element getExtensionByUrl(List<Element> extensions, String urlSimple) {
    for (Element e : extensions) {
      if (urlSimple.equals(e.getNamedChildValue("url", false)))
        return e;
    }
    return null;
  }


  private StructureDefinition getProfileForType(ValidationFrame frame, String type, List<TypeRefComponent> list, StructureDefinition src) {
    for (TypeRefComponent tr : list) {
      String url = tr.getWorkingCode();
      if (!Utilities.isAbsoluteUrl(url))
        url = "http://hl7.org/fhir/StructureDefinition/" + url;
      long t = System.nanoTime();
      StructureDefinition sd =profileUtilities.findProfileStr(url, src);
      frame.getTimeTracker().sd(t);
      if (sd != null && (sd.getTypeTail().equals(type) || sd.getUrl().equals(type)) && sd.hasSnapshot()) {
        return sd;
      }
      if (sd != null && (sd.getAbstract() || sd.getUrl().startsWith(Constants.NS_CDA_ROOT))) {
        StructureDefinition sdt = context.fetchTypeDefinition(type);
        StructureDefinition tt = sdt;
        while (tt != null) {
          if (sd.getUrl().equals(tt.getBaseDefinitionNoVersion())) {
            return sdt;
          }
          tt =profileUtilities.findProfile(tt.getBaseDefinitionElement(), src);
        }
      }
    }
    return null;
  }

  private Element getValueForDiscriminator(ValidationFrame frame, Object appContext, List<ValidationMessage> errors, Element element, String discriminator, ElementDefinition criteria, NodeStack stack, BooleanHolder bh) throws FHIRException, IOException {
    String p = stack.getLiteralPath() + "." + element.getName();
    Element focus = element;
    String[] dlist = discriminator.split("\\.");
    for (String d : dlist) {
      if (focus.fhirType().equals("Reference") && d.equals("reference")) {
        String url = focus.getChildValue("reference");
        if (Utilities.noString(url))
          throw new FHIRException(context.formatMessage(I18nConstants.NO_REFERENCE_RESOLVING_DISCRIMINATOR__FROM_, discriminator, element.getProperty().getName()));
        // Note that we use the passed in stack here. This might be a problem if the discriminator is deep enough?
        Element target = resolve(frame, appContext, url, stack, errors, p, bh);
        if (target == null)
          throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_FIND_RESOURCE__AT__RESOLVING_DISCRIMINATOR__FROM_, url, d, discriminator, element.getProperty().getName()));
        focus = target;
      } else if (d.equals("value") && focus.isPrimitive()) {
        return focus;
      } else {
        List<Element> children = focus.getChildren(d);
        if (children.isEmpty())
          throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_FIND__RESOLVING_DISCRIMINATOR__FROM_, d, discriminator, element.getProperty().getName()));
        if (children.size() > 1)
          throw new FHIRException(context.formatMessage(I18nConstants.FOUND__ITEMS_FOR__RESOLVING_DISCRIMINATOR__FROM_, Integer.toString(children.size()), d, discriminator, element.getProperty().getName()));
        focus = children.get(0);
        p = p + "." + d;
      }
    }
    return focus;
  }

  private CodeSystem getCodeSystem(ValidationFrame frame, String system) {
    long t = System.nanoTime();
    try {
      return context.fetchCodeSystem(system, VersionResolutionRules.defaultRule());
    } finally {
      frame.getTimeTracker().tx(t, "cs "+system);
    }
  }

  private boolean hasTime(String fmt) {
    return fmt.contains("T");
  }

  private boolean hasTimeZone(String fmt) {
    return fmt.length() > 10 && (fmt.substring(10).contains("-") || fmt.substring(10).contains("+") || fmt.substring(10).contains("Z"));
  }

  private boolean isAbsolute(String uri) {
    String protocol = null;
    String tail = null;
    if (uri.contains(":")) {
      protocol = uri.substring(0, uri.indexOf(":"));
      tail = uri.substring(uri.indexOf(":")+1);
    }
    if (Utilities.isToken(protocol)) {
      if ("file".equals(protocol)) {
        return tail.startsWith("/") || tail.contains(":");
      } else {
        return true;
      }
    } else {
      return false;
    }
  }

  private boolean isCodeSystemReferenceValid(String uri) {
    return isSystemReferenceValid(uri);    
  }

  private boolean isIdentifierSystemReferenceValid(String uri) {
    return isSystemReferenceValid(uri) || uri.startsWith("ldap:");
  }

  private boolean isSystemReferenceValid(String uri) {
    return uri.startsWith("http:") || uri.startsWith("https:") || uri.startsWith("urn:");
  }

  private boolean isParametersEntry(String path) {
    String[] parts = path.split("\\.");
    return parts.length > 2 && parts[parts.length - 1].equals(RESOURCE) && (pathEntryHasName(parts[parts.length - 2], "parameter") || pathEntryHasName(parts[parts.length - 2], "part"));
  }

  private boolean isBundleEntry(String path) {
    String[] parts = path.split("\\.");
    return parts.length > 2 && parts[parts.length - 1].equals(RESOURCE) && pathEntryHasName(parts[parts.length - 2], ENTRY);
  }

  private boolean isBundleOutcome(String path) {
    String[] parts = path.split("\\.");
    return parts.length > 2 && parts[parts.length - 1].equals("outcome") && pathEntryHasName(parts[parts.length - 2], "response");
  }


  private static boolean pathEntryHasName(String thePathEntry, String theName) {
    if (thePathEntry.equals(theName)) {
      return true;
    }
    if (thePathEntry.length() >= theName.length() + 3) {
      if (thePathEntry.startsWith(theName)) {
        if (thePathEntry.charAt(theName.length()) == '[') {
          return true;
        }
      }
    }
    return false;
  }

  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public boolean isPrimitiveType(String code) {
    return context.isPrimitiveType(code);
  }

  private String getErrorMessage(String message) {
     return message != null ? " (error message = " + message + ")" : "";
  }

  private boolean nameMatches(String name, String tail, ElementDefinition ed) {
    if (tail == null) { // an element definition with no path
      return false;
    }
    if (tail.endsWith("[x]")) {
      String prefix = tail.substring(0, tail.length() - 3);
      // the rest of the name has to be a type: participantEffectiveDescription is not participantEffective[x] (#2771)
      return name.startsWith(prefix) && isChoiceTypeSuffix(name.substring(prefix.length()), ed);
    } else {
      return name.equals(tail);
    }
  }

  /**
   * whether the rest of the name of a choice element (after the [x] prefix) names a type: one of the
   * element's own types, or any FHIR data type (a type the element doesn't allow still matches, so that
   * it's reported as the wrong type, not an unknown element)
   */
  private boolean isChoiceTypeSuffix(String rest, ElementDefinition ed) {
    if (rest.isEmpty()) {
      return true; // not a valid name, but that's reported elsewhere
    }
    if (ed != null) {
      for (TypeRefComponent t : ed.getTypeList()) {
        String code = t.getWorkingCode();
        if (code != null && rest.equals(Utilities.capitalize(code.contains("/") ? code.substring(code.lastIndexOf("/") + 1) : code))) {
          return true;
        }
      }
    }
    return context.isPrimitiveType(Utilities.uncapitalize(rest)) || context.isDataType(rest);
  }

  private boolean passesCodeWhitespaceRules(String v) {
    if (!Utilities.trimWS(v).equals(v))
      return false;
    boolean lastWasSpace = true;
    for (char c : v.toCharArray()) {
      if (c == ' ') {
        if (lastWasSpace)
          return false;
        else
          lastWasSpace = true;
      } else if (Utilities.isWhitespace(c))
        return false;
      else
        lastWasSpace = false;
    }
    return true;
  }

  /**
   * The Provenance that the element is the target of, when that Provenance is the resource of an entry of a Bundle
   * (where a signing Provenance is - see the signatures page); null for any other element
   */
  private Element signingProvenanceInBundle(Element source) {
    Element provenance = source == null ? null : source.getParent();
    Element entry = provenance == null ? null : provenance.getParent();
    Element bundle = entry == null ? null : entry.getParent();
    if ("target".equals(source == null ? null : source.getName()) && provenance != null && "Provenance".equals(provenance.fhirType())
        && provenance.getSpecial() == SpecialElement.BUNDLE_ENTRY && bundle != null && bundle.getProperty().isResource() && "Bundle".equals(bundle.fhirType())) {
      return provenance;
    }
    return null;
  }

  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public ResolvedReference localResolve(ValidationFrame frame, String ref, NodeStack stack, List<ValidationMessage> errors, String path, Element rootResource, Element groupingResource, Element source, BooleanHolder bh) {
    if ("#/".equals(ref) || "#".equals(ref)) {
      // in the target of a signing Provenance (see the signatures page) - Provenance.target, in a Provenance that is
      // itself the resource of an entry of a Bundle - '#/' is the Bundle, and '#' the Provenance itself (it signs
      // itself as well as the Bundle). Anywhere else (a contained resource, another element), '#/' doesn't resolve,
      // and '#' is the container resource, as below
      Element provenance = signingProvenanceInBundle(source);
      if (provenance != null) {
        Element target = "#".equals(ref) ? provenance : provenance.getParent().getParent();
        ResolvedReference rr = new ResolvedReference();
        rr.setResource(target);
        rr.setFocus(target);
        rr.setExternal(false);
        rr.setStack(new NodeStack(context, target, target.fhirType(), frame.getSettings().getValidationLanguage()));
        return rr;
      }
      if ("#/".equals(ref)) {
        return null;
      }
    }
    if (ref.startsWith("#")) {
      // work back through the parent list, tracking the stack as we go 
      // really, there should only be one level for this (contained resources cannot contain
      // contained resources), but we'll leave that to some other code to worry about
      boolean wasContained = false;
      Element focus = stack.getElement();
      NodeStack nstack = stack;
      while (focus != null) {
        if (focus.getProperty().isResource()) {
          // ok, we'll try to find the contained reference
          if (ref.equals("#") && focus.getSpecial() != SpecialElement.CONTAINED && wasContained) {
            ResolvedReference rr = new ResolvedReference();
            rr.setResource(focus);
            rr.setFocus(focus);
            rr.setExternal(false);
            rr.setStack(nstack);
            return rr;            
          }
          if (focus.getSpecial() == SpecialElement.CONTAINED) {
            wasContained = true;
          }
          IndexedElement res = getContainedById(focus, ref.substring(1));
          if (res != null) {
            ResolvedReference rr = new ResolvedReference();
            rr.setResource(focus);
            rr.setFocus(res.getMatch());
            rr.setExternal(false);
            rr.setStack(nstack.push(res.getMatch(), res.getIndex(), res.getMatch().getProperty().getDefinition(), res.getMatch().getProperty().getDefinition()));
            rr.getStack().pathComment(res.getMatch().fhirType()+"/"+res.getMatch().getIdBase());
            return rr;
          }
        }
        if (focus.getSpecial() == SpecialElement.BUNDLE_ENTRY || focus.getSpecial() == SpecialElement.PARAMETER) {
          return null; // we don't try to resolve contained references across this boundary
        }
        focus = focus.getParent();
        nstack = nstack.getParent();
        if (focus != null && nstack == null) {
          // we have run off the bottom of the stack, need to fake something
          nstack = new NodeStack(context, focus, focus.fhirType(), frame.getSettings().getValidationLanguage());
        }
      }
      return null;
    } else {
      // work back through the parent list - if any of them are bundles, try to resolve
      // the resource in the bundle
      
      // 2024-04-05 - must work through the element parents not the stack parents, as the stack is not necessarily reflective of the full parent list
      Element focus = stack.getElement();
      String fullUrl = null; // we're going to try to work this out as we go up
      while (focus != null) {
        // track the stack while we can
        if (focus.getSpecial() == SpecialElement.BUNDLE_ENTRY && fullUrl == null && focus != null && focus.getParent() != null && focus.getParent().getName().equals(ENTRY)) {
          String type = focus.getParent().getParent().getChildValue(TYPE);
          fullUrl = focus.getParent().getChildValue(FULL_URL); // we don't try to resolve contained references across this boundary
          if (fullUrl == null) {
            bh.see(rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, focus.getParent().line(), focus.getParent().col(), focus.getParent().getPath(),
              Utilities.existsInList(type, "batch", "transaction", "batch-response", "transaction-response") || fullUrl != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOFULLURL));
          }
        }
        if (BUNDLE.equals(focus.getType())) {
          String type = focus.getChildValue(TYPE);
          IndexedElement res = getFromBundle(frame, focus, ref, fullUrl, errors, path, type, Utilities.existsInList(type, "transaction", "batch"), bh);
          if (res == null) {
            return null;
          } else {
            ResolvedReference rr = new ResolvedReference();
            rr.setResource(res.getMatch());
            rr.setFocus(res.getMatch());
            rr.setExternal(false);
            rr.setStack(new NodeStack(context, null, res.getMatch(), frame.getSettings().getValidationLanguage()));
            rr.setVia(stack);
            rr.getStack().pathComment(rr.getResource().fhirType()+"/"+rr.getResource().getIdBase());
            return rr;
          }
        }
        if (focus.getSpecial() == SpecialElement.PARAMETER && focus.getParent() != null) {
          NodeStack tgt = findInParams(findParameters(focus), ref, stack);
          if (tgt != null) {
            ResolvedReference rr = new ResolvedReference();
            rr.setResource(tgt.getElement());
            rr.setFocus(tgt.getElement());
            rr.setExternal(false);
            rr.setStack(tgt);
            rr.getStack().pathComment(tgt.getElement().fhirType()+"/"+tgt.getElement().getIdBase());
            return rr;            
          }
        }
        focus = focus.getParent();
      }
      // we can get here if we got called via FHIRPath conformsTo which breaks the stack continuity.
      if (groupingResource != null && BUNDLE.equals(groupingResource.fhirType())) { // it could also be a Parameters resource - that case isn't handled yet
        String type = groupingResource.getChildValue(TYPE);
        Element entry = getEntryForSource(frame, groupingResource, source);
        fullUrl = entry.getChildValue(FULL_URL);
        IndexedElement res = getFromBundle(frame, groupingResource, ref, fullUrl, errors, path, type, Utilities.existsInList(type, "transaction", "batch"), bh);
        if (res == null) {
          return null;
        } else {
          ResolvedReference rr = new ResolvedReference();
          rr.setResource(res.getMatch());
          rr.setFocus(res.getMatch());
          rr.setExternal(false);
          rr.setStack(new NodeStack(context, null, rootResource, frame.getSettings().getValidationLanguage()).push(res.getEntry(), res.getIndex(), res.getEntry().getProperty().getDefinition(),
              res.getEntry().getProperty().getDefinition()).push(res.getMatch(), -1,
                  res.getMatch().getProperty().getDefinition(), res.getMatch().getProperty().getDefinition()));
          rr.getStack().pathComment(rr.getResource().fhirType()+"/"+rr.getResource().getIdBase());
          return rr;
        }
      }
    }
    return null;
  }

  private Element findParameters(Element focus) {
    while (focus != null) {
      if ("Parameters".equals(focus.fhirType())) {
        return focus;
      }
      focus = focus.getParent();
    }
    return null;
  }

  private NodeStack findInParams(Element params, String ref, NodeStack stack) {
    if (params == null) {
      return null;
    }
    int i = 0;
    for (Element child : params.getChildren("parameter")) {
      NodeStack p = stack.push(child, i, child.getProperty().getDefinition(), child.getProperty().getDefinition());
      if (child.hasChild("resource", false)) {
        Element res = child.getNamedChild("resource", false);
        if ((res.fhirType()+"/"+res.getIdBase()).equals(ref)) {
          return p.push(res, -1, res.getProperty().getDefinition(), res.getProperty().getDefinition());
        }
      }
      NodeStack pc = findInParamParts(p, child, ref);
      if (pc != null) {
        return pc;
      }
      i++;
    }
    return null;
  }

  private NodeStack findInParamParts(NodeStack pp, Element param, String ref) {
    int i = 0;
    for (Element child : param.getChildren("part")) {
      NodeStack p = pp.push(child, i, child.getProperty().getDefinition(), child.getProperty().getDefinition());
      if (child.hasChild("resource", false)) {
        Element res = child.getNamedChild("resource", false);
        if ((res.fhirType()+"/"+res.getIdBase()).equals(ref)) {
          return p.push(res, -1, res.getProperty().getDefinition(), res.getProperty().getDefinition());
        }
      }
      NodeStack pc = findInParamParts(p, child, ref);
      if (pc != null) {
        return pc;
      }
      i++;
    }
    return null;
  }

  private Element getEntryForSource(ValidationFrame frame, Element bundle, Element element) {
    return BundleIndex.forBundle(frame.getSession(), bundle).getEntryForElement(element);
  }

  private ResolvedReference makeExternalRef(ValidationFrame frame, Element external, String path) {
    ResolvedReference res = new ResolvedReference();
    res.setResource(external);
    res.setFocus(external);
    res.setExternal(true);
    res.setStack(new NodeStack(context, external, path, frame.getSettings().getValidationLanguage()));
    return res;
  }


  private Element resolve(ValidationFrame frame, Object appContext, String ref, NodeStack stack, List<ValidationMessage> errors, String path, BooleanHolder bh) throws IOException, FHIRException {
    Element local = localResolve(frame, ref, stack, errors, path, null, null, null, bh).getFocus();
    if (local != null)
      return local;
    if (fetcher == null)
      return null;
    Map<String, Element> fetchCache = frame.getSession().getFetchCache();
    // null in the cache: it couldn't be resolved before. So containsKey() before get(), or a resource another thread adds in between looks like that null
    if (fetchCache.containsKey(ref)) {
      return fetchCache.get(ref);
    }
    Element res = fetcher.fetch(resourceValidator(), frame, appContext, ref);
    fetchCache.put(ref, res);
    return res;
  }

  private ElementDefinition resolveNameReference(StructureDefinitionSnapshotComponent snapshot, String contentReference) {
    for (ElementDefinition ed : snapshot.getElementList())
      if (contentReference.equals("#" + ed.getId()))
        return ed;
    return null;
  }

  private StructureDefinition resolveProfile(ValidationFrame frame, StructureDefinition profile, UriType pr) {
    if (pr.primitiveValue().startsWith("#")) {
      for (Resource r : profile.getContained()) {
        if (r.getId().equals(pr.primitiveValue().substring(1)) && r instanceof StructureDefinition)
          return (StructureDefinition) r;
      }
      return null;
    } else {
      long t = System.nanoTime();
      StructureDefinition fr = profileUtilities.findProfile(pr, profile);
      frame.getTimeTracker().sd(t);
      return fr;
    }
  }

  private ElementDefinition resolveType(ValidationFrame frame, String type, List<TypeRefComponent> list, StructureDefinition sdT) {
    for (TypeRefComponent tr : list) {
      String url = tr.getWorkingCode();
      if (!Utilities.isAbsoluteUrl(url))
        url = "http://hl7.org/fhir/StructureDefinition/" + url;
      long t = System.nanoTime();
      StructureDefinition sd = profileUtilities.findProfileStr(url, sdT);
      frame.getTimeTracker().sd(t);
      if (sd != null && (sd.getType().equals(type) || sd.getUrl().equals(type)) && sd.hasSnapshot())
        return sd.getSnapshot().getElementList().get(0);
      if (sd != null) {
        StructureDefinition sdt = context.fetchTypeDefinition(type);
        if (inheritsFrom(sdt, sd) && sdt.hasSnapshot()) {
          return sdt.getSnapshot().getElementList().get(0);
        }        
      }
    }
    return null;
  }

  private boolean inheritsFrom(StructureDefinition sdt, StructureDefinition sd) {
    while (sdt != null) {
      if (sdt == sd) {
        return true;
      }
      sdt =profileUtilities.findProfile(sdt.getBaseDefinitionElement(), sd);
    }
    return false;
  }



  /**
   * @param element - the candidate that might be in the slice
   * @param path    - for reporting any errors. the XPath for the element
   * @param slicer  - the definition of how slicing is determined
   * @param ed      - the slice for which to test membership
   * @param errors
   * @param stack
   * @param srcProfile 
   * @return
   * @throws DefinitionException
   * @throws DefinitionException
   * @throws IOException
   * @throws FHIRException
   */
  private boolean sliceMatches(ValidationContext valContext, Element element, String path, ElementDefinition slicer, List<ElementDefinition> slicerSlices, ElementDefinition ed, StructureDefinition profile, List<ValidationMessage> errors, List<ValidationMessage> sliceInfo, NodeStack stack, StructureDefinition srcProfile, SliceTrial sliceTrial, ElementInfo elementInfo) throws DefinitionException, FHIRException {
    if (!slicer.getSlicing().hasDiscriminator()) {
      return conformsToSlice(valContext, element, path, slicer, ed, profile, sliceInfo, stack, sliceTrial, elementInfo);
    }

    ExpressionNode n = (ExpressionNode) ed.getUserData(UserDataNames.validator_slice_expression_cache);
    if (n == null) {
      long t = System.nanoTime();
      String expression = sliceExpression(valContext.getFrame(), path, slicer, slicerSlices, ed, profile, srcProfile);
      if (expression == null) {
        // a position discriminator: the slices before this one have a fixed size, and the position of the element says which slice it is in 
        int offset = 0;
        for (ElementDefinition ts : slicerSlices) {
          if (ts == ed) {
            break;
          }
          offset = offset + ts.getMin();
        }
        int maxPos = (ed.getMax().equals("*") ? Integer.MAX_VALUE : offset + Integer.parseInt(ed.getMax()));
        int position = path.endsWith("]") ? Integer.parseInt(path.substring(path.lastIndexOf("[")+1).replace("]", "")) : 0;
        return position >= offset && position < maxPos;
      }

      try {
        n = parseExpression(valContext.getFrame(), slicer, FHIRPathExpressionFixer.fixExpr(expression, null, context.getFHIRVersion()), true);
      } catch (FHIRLexerException e) {
        if (STACK_TRACE) e.printStackTrace();
        throw new FHIRException(context.formatMessage(I18nConstants.PROBLEM_PROCESSING_EXPRESSION__IN_PROFILE__PATH__, expression, profile.getVersionedUrl(), path, e.getMessage()));
      }
      valContext.getFrame().getTimeTracker().fpe(t);
      log.trace("slice "+ed.getSliceName()+" rules = "+n.toString());
      ed.setUserData(UserDataNames.validator_slice_expression_cache, n);
    } else {
    }

    ValidationContext shc = valContext.forSlicing();
    boolean pass = evaluateSlicingExpression(shc, element, path, profile, n);
    log.trace("    element "+element.getPath()+(pass ? "matches" : "does not match"));
    if (!pass) {
      slicingHint(valContext.getFrame(), sliceInfo, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false, isProfile(slicer), (context.formatMessage(I18nConstants.DOES_NOT_MATCH_SLICE_, ed.getSliceName(), n.toString().substring(8).trim())), "discriminator = " + Utilities.escapeXml(n.toString()), null);
      for (String url : shc.getSliceRecords().keySet()) {
        StructureDefinition sdt =profileUtilities.findProfileStr(url, profile);
        slicingHint(valContext.getFrame(), sliceInfo, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false, isProfile(slicer), 
          context.formatMessage(I18nConstants.DETAILS_FOR__MATCHING_AGAINST_PROFILE_, stack.getLiteralPath(), sdt == null ?  url : sdt.getVersionedUrl()),
          context.formatMessage(I18nConstants.PROFILE__DOES_NOT_MATCH_FOR__BECAUSE_OF_THE_FOLLOWING_PROFILE_ISSUES__,
              url,
              stack.getLiteralPath(), errorSummaryForSlicingAsHtml(shc.getSliceRecords().get(url))), shc.getSliceRecords().get(url));
      }
    }
    return pass;
  }

  /**
   * The FHIRPath expression that says whether an element is in a slice, built from the discriminators of the slicer and the 
   * values that the slice has for them. null if the slicing is by position, which is not done by an expression.
   * 
   * This throws an exception if the slice can't be matched: it has no value for any of the discriminators, or what it 
   * has can't be used. That's found when content is validated, and the profile validator uses this to find it in the
   * profile itself (see StructureDefinitionValidator)
   * 
   * @param path - of the content, for reporting any errors
   * @param slicer - the definition of how slicing is determined (for a reslice, the slice that is resliced)
   * @param slicerSlices - the slices of the slicer
   * @param ed - the slice
   */
  public String sliceExpression(ValidationFrame frame, String path, ElementDefinition slicer, List<ElementDefinition> slicerSlices, ElementDefinition ed, StructureDefinition profile, StructureDefinition srcProfile) throws DefinitionException, FHIRException {
    // GG: this approach is flawed because it treats discriminators individually rather than collectively
    StringBuilder expression = new StringBuilder("true");
    boolean anyFound = false;
    Set<String> discriminators = new HashSet<>();
    for (ElementDefinitionSlicingDiscriminatorComponent s : slicer.getSlicing().getDiscriminatorList()) {
      String discriminator = s.getPath();
      discriminators.add(discriminator);

      List<ElementDefinition> alternatives = new ArrayList<>();
      List<ElementDefinition> criteriaElements = getCriteriaForDiscriminator(frame, path, ed, discriminator, profile, s.getType() == DiscriminatorType.PROFILE, srcProfile, alternatives);
      boolean found = false;
      for (ElementDefinition criteriaElement : criteriaElements) {
        found = true;
        if ("0".equals(criteriaElement.getMax()) && criteriaElement != ed) {
          // the element that the discriminator names is prohibited in this slice, so what is in the slice doesn't have it. Not when
          // that element is the slice itself ($this): a slice that is prohibited is still matched by what it has for the discriminator,
          // and then what is matched to it is an error. With this, nothing was matched to it, and the content was accepted
          expression.append(" and " + discriminator + ".empty()");            
        } else if (s.getType() == DiscriminatorType.TYPE) {
          if (!criteriaElement.getPath().contains("[") && discriminator.contains("[")) {
            discriminator = discriminator.substring(0, discriminator.indexOf('['));
            String lastNode = tail(discriminator);
            String type = makeTypeForFHIRPath(criteriaElement.getPath()).substring(lastNode.length());
            expression.append(" and " + discriminator + " is " + type);
          } else if (!criteriaElement.hasType() || criteriaElement.getTypeList().size() == 1) {
            String type = null;
            if (discriminator.contains("["))
              discriminator = discriminator.substring(0, discriminator.indexOf('['));
            if (criteriaElement.hasType()) {
              type = makeTypeForFHIRPath(criteriaElement.getTypeList().get(0).getWorkingCode());
            } else if (!criteriaElement.getPath().contains(".")) {
              type = makeTypeForFHIRPath(criteriaElement.getPath());
            } else {
              throw new DefinitionException(context.formatMessage(I18nConstants.DISCRIMINATOR__IS_BASED_ON_TYPE_BUT_SLICE__IN__HAS_NO_TYPES, discriminator, ed.getId(), profile.getVersionedUrl()));
            }
            expression.append(" and " + discriminator + " is " + type);
          } else if (criteriaElement.getTypeList().size() > 1) {
            CommaSeparatedStringBuilder cb = new CommaSeparatedStringBuilder(" or ");
            for (TypeRefComponent tr : criteriaElement.getTypeList()) {
              String type = makeTypeForFHIRPath(tr.getWorkingCode());
              cb.append(discriminator + " is " + type);
            }
            expression.append(" and (" + cb.toString()+")");
          } else
            throw new DefinitionException(context.formatMessage(I18nConstants.DISCRIMINATOR__IS_BASED_ON_TYPE_BUT_SLICE__IN__HAS_NO_TYPES, discriminator, ed.getId(), profile.getVersionedUrl()));
        } else if (s.getType() == DiscriminatorType.PROFILE) {
          if (criteriaElement.getTypeList().size() == 0) {
            throw new DefinitionException(context.formatMessage(I18nConstants.PROFILE_BASED_DISCRIMINATORS_MUST_HAVE_A_TYPE__IN_PROFILE_, criteriaElement.getId(), profile.getVersionedUrl()));
          }
          List<CanonicalType> list = new ArrayList<>();
          boolean ref = discriminator.endsWith(".resolve()") || discriminator.equals("resolve()");
          for (TypeRefComponent tr : criteriaElement.getTypeList()) {
            list.addAll(ref ? tr.getTargetProfileList() : tr.getProfileList()); 
          }
          if (list.size() == 0) {
            // we don't have to find something 
            // throw new DefinitionException(context.formatMessage(I18nConstants.PROFILE_BASED_DISCRIMINATORS_MUST_HAVE_A_TYPE_WITH_A_PROFILE__IN_PROFILE_, criteriaElement.getId(), profile.getVersionedUrl()));
          } else if (list.size() > 1) {
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(" or ");
            for (CanonicalType c : list) {
              b.append(discriminator + ".conformsTo('" + c.getValue() + "')");
            }
            expression.append(" and (" + b + ")");
          } else {
            expression.append(" and " + discriminator + ".conformsTo('" + list.get(0).getValue() + "')");
          }
        } else if (s.getType() == DiscriminatorType.EXISTS) {
          if (criteriaElement.hasMin() && criteriaElement.getMin() >= 1) {
            expression.append(" and (" + discriminator + ".exists())");
          } else if (criteriaElement.hasMax() && criteriaElement.getMax().equals("0")) {
            expression.append(" and (" + discriminator + ".exists().not())");
          } else {
            throw new FHIRException(context.formatMessage(I18nConstants.DISCRIMINATOR__IS_BASED_ON_ELEMENT_EXISTENCE_BUT_SLICE__NEITHER_SETS_MIN1_OR_MAX0, discriminator, ed.getId()));
          }
        } else if (s.getType() == DiscriminatorType.POSITION) {
          // we don't evaluate this one using FHIRPath, and it can't share 
          if (slicer.getSlicing().getDiscriminatorList().size() != 1) {
            throw new DefinitionException(context.formatMessagePlural(slicer.getSlicing().getDiscriminatorList().size(), I18nConstants.Could_not_match_discriminator_for_slice_in_profile, discriminators, ed.getId(), profile.getVersionedUrl(), discriminators));
          } else {
            for (ElementDefinition ts : slicerSlices) {
              if (ts == ed) {
                break;
              } else if (!ts.getMax().equals(Integer.toString(ts.getMin()))) {
                throw new DefinitionException(context.formatMessagePlural(slicer.getSlicing().getDiscriminatorList().size(), I18nConstants.Could_not_match_discriminator_for_slice_in_profile, discriminators, ed.getId(), profile.getVersionedUrl(), discriminators));                  
              }
            }
            return null; // matched by position, not by an expression
          }                        
        } else if (criteriaElement.hasFixed()) {
          buildFixedExpression(ed, expression, discriminator, criteriaElement);
        } else if (criteriaElement.hasPattern()) {
          buildPattternExpression(ed, expression, discriminator, criteriaElement);
        } else if (criteriaElement.hasBinding() && criteriaElement.getBinding().hasStrength() && criteriaElement.getBinding().getStrength().equals(BindingStrength.REQUIRED) && criteriaElement.getBinding().hasValueSet()) {
          expression.append(" and (" + discriminator + " memberOf '" + criteriaElement.getBinding().getValueSet() + "')");
        } else {
          found = false;
        }
        if (found)
          break;
      }
      if (!found && (s.getType() == DiscriminatorType.VALUE || s.getType() == DiscriminatorType.PATTERN) && alternatives.size() > 1 && alternatives.size() == typeProfileCount(ed)) {
        // the type of the slice names several profiles, and content has to conform to one of them: it's in the slice if it
        // has the value that any one of them has for the discriminator. If one of them has no value for it, the discriminator
        // can't say whether content is in the slice, and it's as if there were nothing for it 
        List<String> options = new ArrayList<>();
        for (ElementDefinition alternative : alternatives) {
          StringBuilder option = new StringBuilder("true");
          if (alternative.hasFixed()) {
            buildFixedExpression(ed, option, discriminator, alternative);
          } else if (alternative.hasPattern()) {
            buildPattternExpression(ed, option, discriminator, alternative);
          } else if (alternative.hasBinding() && alternative.getBinding().hasStrength() && alternative.getBinding().getStrength().equals(BindingStrength.REQUIRED) && alternative.getBinding().hasValueSet()) {
            option.append(" and (" + discriminator + " memberOf '" + alternative.getBinding().getValueSet() + "')");
          } else {
            options = null;
            break;
          }
          options.add(option.toString());
        }
        if (options != null) {
          expression.append(" and ((" + String.join(") or (", options) + "))");
          found = true;
        }
      }
      if (!found && (s.getType() == DiscriminatorType.VALUE || s.getType() == DiscriminatorType.PATTERN)) {
        // the element that the discriminator names has no value, but the slice (or something else above that element) might 
        // have a fixed value or a pattern that has a value for it
        ElementDefinition enclosing = enclosingDiscriminatorValue(frame, path, ed, s.getPath(), profile, srcProfile);
        if (enclosing != null) {
          if (enclosing.hasFixed()) {
            buildFixedExpression(ed, expression, s.getPath(), enclosing);
          } else {
            buildPattternExpression(ed, expression, s.getPath(), enclosing);
          }
          found = true;
        }
      }
      if (found)
        anyFound = true;
    }
    if (!anyFound) {
        throw new DefinitionException(context.formatMessagePlural(slicer.getSlicing().getDiscriminatorList().size(), I18nConstants.Could_not_match_discriminator_for_slice_in_profile, 
            CommaSeparatedStringBuilder.join("|", discriminators), ed.getId(), profile.getVersionedUrl(), discriminators));
    }
    return expression.toString();
  }

  /**
   * A slice can say what it has for a discriminator with a fixed value or a pattern on the element that the discriminator names 
   * (Patient.identifier:mrn.system, fixed to a uri), or with one on an element above that, which has a value for it: the slice 
   * itself (Patient.identifier:mrn, with a pattern for an Identifier that has a system), or anything between the two. This looks 
   * for the second, starting with the element that is closest to the one that the discriminator names. 
   * 
   * Only for a discriminator that is a path of names (system, type.coding), and only where the value has exactly one thing at the
   * path. Returns an element with that as its fixed value or its pattern, as it was on the element it was found on, or null
   */
  private ElementDefinition enclosingDiscriminatorValue(ValidationFrame frame, String path, ElementDefinition slice, String discriminator, StructureDefinition profile, StructureDefinition srcProfile) {
    if (discriminator == null) {
      return null;
    }
    List<String> names = new ArrayList<>();
    int start = 0;
    for (int i = 0; i <= discriminator.length(); i++) {
      if (i == discriminator.length() || discriminator.charAt(i) == '.') {
        if (i == start) {
          return null;
        }
        names.add(discriminator.substring(start, i));
        start = i + 1;
      } else if (!Character.isLetterOrDigit(discriminator.charAt(i))) {
        return null; // $this, or a function: not a path of names
      }
    }
    for (int depth = names.size() - 1; depth >= 0; depth--) {
      // the element that the first [depth] names lead to. None of them: the slice itself
      ElementDefinition enclosing = slice;
      if (depth > 0) {
        try {
          List<ElementDefinition> list = getCriteriaForDiscriminator(frame, path, slice, String.join(".", names.subList(0, depth)), profile, false, srcProfile, null);
          enclosing = list.isEmpty() ? null : list.get(0);
        } catch (FHIRException e) {
          enclosing = null;
        }
      }
      if (enclosing == null || !(enclosing.hasFixed() || enclosing.hasPattern())) {
        continue;
      }
      Base value = enclosing.hasFixed() ? enclosing.getFixed() : enclosing.getPattern();
      for (int i = depth; i < names.size() && value != null; i++) {
        value = singleChild(value, names.get(i));
      }
      if (value instanceof DataType && !value.isEmpty()) {
        ElementDefinition res = new ElementDefinition();
        res.setPath(slice.getPath() + "." + discriminator);
        if (enclosing.hasFixed()) {
          res.setFixed((DataType) value);
        } else {
          res.setPattern((DataType) value);
        }
        return res;
      }
    }
    return null;
  }

  /** the value of the named child, if there is exactly one. A choice is named without its type (value) */
  private Base singleChild(Base value, String name) {
    for (String n : new String[] { name, name + "[x]" }) {
      try {
        Property p = value.getChildByName(n);
        if (p != null && p.hasValues()) {
          return p.getValues().size() == 1 ? p.getValues().get(0) : null;
        }
      } catch (Exception e) {
        // not a child of this type
      }
    }
    return null;
  }

  /**
   * the elements that a slice has for a discriminator, which have the values that the discriminator is matched by: in the
   * profile itself, and in the profiles of the type(s) of the slice, and then what a fixed value or a pattern above the
   * element has for it (see enclosingDiscriminatorValue). For the profile validator
   */
  public List<ElementDefinition> discriminatorCriteria(ValidationFrame frame, ElementDefinition slice, ElementDefinitionSlicingDiscriminatorComponent discriminator, StructureDefinition profile) throws FHIRException {
    List<ElementDefinition> res = new ArrayList<>(getCriteriaForDiscriminator(frame, slice.getPath(), slice, discriminator.getPath(), profile, discriminator.getType() == DiscriminatorType.PROFILE, profile));
    if (discriminator.getType() == DiscriminatorType.VALUE || discriminator.getType() == DiscriminatorType.PATTERN) {
      boolean hasValue = false;
      for (ElementDefinition t : res) {
        hasValue = hasValue || t.hasFixed() || t.hasPattern();
      }
      if (!hasValue) {
        // as for sliceExpression: the value can be in a fixed value or a pattern on the slice, or on something else above the element
        ElementDefinition enclosing = enclosingDiscriminatorValue(frame, slice.getPath(), slice, discriminator.getPath(), profile, profile);
        if (enclosing != null) {
          res.add(enclosing);
        }
      }
    }
    return res;
  }

  private String makeTypeForFHIRPath(String type) {
    if (Utilities.isAbsoluteUrl(type)) {
      if (type.startsWith("http://hl7.org/fhir/StructureDefinition/")) {
        return typeTail(type);
      } else if (type.startsWith("http://hl7.org/cda/stds/core/StructureDefinition/")) {
        String tt = typeTail(type);
        if (tt.contains("-")) {
          tt = '`'+tt.replace("-", "_")+'`';
        }
        return "CDA."+tt; 
      } else {
        return typeTail(type); // todo?
      }
    } else {
      String ptype = type.substring(0, 1).toLowerCase() + type.substring(1);
      if (context.isPrimitiveType(ptype)) {
        return ptype;        
      } else {
        return type;
      }
    }
  }

  private String typeTail(String type) {
    return type.contains("/") ? type.substring(type.lastIndexOf("/")+1) : type;
  }

  private boolean isBaseDefinition(String url) {
    boolean b = url.startsWith("http://hl7.org/fhir/") && !url.substring(40).contains("/");
    return b;
  }

  private boolean isProfile(ElementDefinition slicer) {
    if (slicer == null || !slicer.hasSlicing()) {
      return false;
    }
    for (ElementDefinitionSlicingDiscriminatorComponent t : slicer.getSlicing().getDiscriminatorList()) {
      if (t.getType() == DiscriminatorType.PROFILE) {
        return true;
      }
    }
    return false;
  }

  private boolean evaluateSlicingExpression(ValidationContext valContext, Element element, String path, StructureDefinition profile, ExpressionNode n) throws FHIRException {
    boolean pass;
    try {
      long t = System.nanoTime();
      ValidationContext sliceContext = valContext.forProfile(profile);
      pass = fpe.evaluateToBoolean(sliceContext, sliceContext.getFHIRPathFrame(fpe), valContext.getResource(), valContext.getRootResource(), element, n);
      valContext.getFrame().getTimeTracker().fpe(t);
    } catch (Exception ex) {
      if (STACK_TRACE) ex.printStackTrace();
      throw new FHIRException(context.formatMessage(I18nConstants.PROBLEM_EVALUATING_SLICING_EXPRESSION_FOR_ELEMENT_IN_PROFILE__PATH__FHIRPATH___, profile.getVersionedUrl(), path, n, ex.getMessage()));
    }
    return pass;
  }

  private void buildPattternExpression(ElementDefinition ed, StringBuilder expression, String discriminator, ElementDefinition criteriaElement) throws DefinitionException {
    DataType pattern = criteriaElement.getPattern();
    if (pattern instanceof CodeableConcept) {
      CodeableConcept cc = (CodeableConcept) pattern;
      expression.append(" and ");
      buildCodeableConceptExpression(ed, expression, discriminator, cc);
    } else if (pattern instanceof Coding) {
      Coding c = (Coding) pattern;
      expression.append(" and ");
      buildCodingExpression(ed, expression, discriminator, c);
    } else if (pattern instanceof BooleanType || pattern instanceof IntegerType || pattern instanceof DecimalType) {
      expression.append(" and ");
      buildPrimitiveExpression(ed, expression, discriminator, pattern, false);
    } else if (pattern instanceof PrimitiveType) {
      expression.append(" and ");
      buildPrimitiveExpression(ed, expression, discriminator, pattern, true);
    } else if (pattern instanceof Identifier) {
      Identifier ii = (Identifier) pattern;
      expression.append(" and ");
      buildIdentifierExpression(ed, expression, discriminator, ii);
    } else if (pattern instanceof HumanName) {
      HumanName name = (HumanName) pattern;
      expression.append(" and ");
      buildHumanNameExpression(ed, expression, discriminator, name);
    } else if (pattern instanceof Address) {
      Address add = (Address) pattern;
      expression.append(" and ");
      buildAddressExpression(ed, expression, discriminator, add);
    } else {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_FIXED_PATTERN_TYPE_FOR_DISCRIMINATOR_FOR_SLICE__, discriminator, ed.getId(), pattern.fhirType()));
    }
  }

  private void buildIdentifierExpression(ElementDefinition ed, StringBuilder expression, String discriminator, Identifier ii)
    throws DefinitionException {
    if (ii.hasExtension())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    boolean first = true;
    expression.append(discriminator + ".where(");
    if (ii.hasSystem()) {
      first = false;
      expression.append("system = " + fhirPathString(ii.getSystem()));
    }
    if (ii.hasValue()) {
      if (first)
        first = false;
      else
        expression.append(" and ");
      expression.append("value = " + fhirPathString(ii.getValue()));
    }
    if (ii.hasUse()) {
      if (first)
        first = false;
      else
        expression.append(" and ");
      expression.append("use = " + fhirPathString(ii.getUse().toCode()));
    }
    if (ii.hasType()) {
      if (first)
        first = false;
      else
        expression.append(" and ");
      buildCodeableConceptExpression(ed, expression, TYPE, ii.getType());
    }
    if (first) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_NO_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), ii.fhirType()));
    }
    expression.append(").exists()");
  }

  private void buildHumanNameExpression(ElementDefinition ed, StringBuilder expression, String discriminator, HumanName name) throws DefinitionException {
    if (name.hasExtension())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    boolean first = true;
    expression.append(discriminator + ".where(");
    if (name.hasUse()) {
      first = false;
      expression.append("use = " + fhirPathString(name.getUse().toCode()));
    }
    if (name.hasText()) {
      if (first)
        first = false;
      else
        expression.append(" and ");
      expression.append("text = " + fhirPathString(name.getText()));
    }
    if (name.hasFamily()) {
      if (first)
        first = false;
      else
        expression.append(" and ");
      expression.append("family = " + fhirPathString(name.getFamily()));
    }
    if (name.hasGiven()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), name.fhirType(), "given"));
    }
    if (name.hasPrefix()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), name.fhirType(), "prefix"));
    }
    if (name.hasSuffix()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), name.fhirType(), "suffix"));
    }
    if (name.hasPeriod()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), name.fhirType(), "period"));
    }
    if (first) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_NO_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), name.fhirType()));
    }

    expression.append(").exists()");
  }

  private void buildAddressExpression(ElementDefinition ed, StringBuilder expression, String discriminator, Address add) throws DefinitionException {
    if (add.hasExtension()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    }
    boolean first = true;
    expression.append(discriminator + ".where(");
    if (add.hasUse()) {
      first = false;
      expression.append("use = " + fhirPathString(add.getUse().toCode()));
    }
    if (add.hasType()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("type = " + fhirPathString(add.getType().toCode()));
    }
    if (add.hasText()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("text = " + fhirPathString(add.getText()));
    }
    if (add.hasCity()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("city = " + fhirPathString(add.getCity()));
    }
    if (add.hasDistrict()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("district = " + fhirPathString(add.getDistrict()));
    }
    if (add.hasState()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("state = " + fhirPathString(add.getState()));
    }
    if (add.hasPostalCode()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("postalCode = " + fhirPathString(add.getPostalCode()));
    }
    if (add.hasCountry()) {
      if (first) first = false; else expression.append(" and ");
      expression.append("country = " + fhirPathString(add.getCountry()));
    }       
    if (add.hasLine()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), add.fhirType(), "line"));
    }
    if (add.hasPeriod()) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), add.fhirType(), "period"));
    }
    if (first) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_NO_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), add.fhirType()));
    }
    expression.append(").exists()");
  }

  private void buildCodeableConceptExpression(ElementDefinition ed, StringBuilder expression, String discriminator, CodeableConcept cc)
    throws DefinitionException {
    if (cc.hasText())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__USING_TEXT__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    if (!cc.hasCoding())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__MUST_HAVE_AT_LEAST_ONE_CODING__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    if (cc.hasExtension())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    boolean firstCoding = true;
    for (Coding c : cc.getCodingList()) {
      if (c.hasExtension())
        throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
      if (firstCoding) firstCoding = false;
      else expression.append(" and ");
      expression.append(discriminator + ".coding.where(");
      boolean first = true;
      if (c.hasSystem()) {
        first = false;
        expression.append("system = " + fhirPathString(c.getSystem()));
      }
      if (c.hasVersion()) {
        if (first) first = false;
        else expression.append(" and ");
        expression.append("version = " + fhirPathString(c.getVersion()));
      }
      if (c.hasCode()) {
        if (first) first = false;
        else expression.append(" and ");
        expression.append("code = " + fhirPathString(c.getCode()));
      }
      if (c.hasDisplay()) {
        if (first) first = false;
        else expression.append(" and ");
        expression.append("display = " + fhirPathString(c.getDisplay()));
      }
      if (c.hasUserSelected() && c.getUserSelectedElement().hasValue()) {
        if (first) first = false;
        else expression.append(" and ");
        expression.append("userSelected = " + c.getUserSelected());
      }
      if (first) {
        throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_NO_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), cc.fhirType()));
      }
      expression.append(").exists()");
    }
  }

  private void buildCodingExpression(ElementDefinition ed, StringBuilder expression, String discriminator, Coding c)
    throws DefinitionException {
    if (c.hasExtension())
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
    expression.append(discriminator + ".where(");
    boolean first = true;
    if (c.hasSystem()) {
      first = false;
      expression.append("system = " + fhirPathString(c.getSystem()));
    }
    if (c.hasVersion()) {
      if (first) first = false;
      else expression.append(" and ");
      expression.append("version = " + fhirPathString(c.getVersion()));
    }
    if (c.hasCode()) {
      if (first) first = false;
      else expression.append(" and ");
      expression.append("code = " + fhirPathString(c.getCode()));
    }
    if (c.hasDisplay()) {
      if (first) first = false;
      else expression.append(" and ");
      expression.append("display = " + fhirPathString(c.getDisplay()));
    }
    if (c.hasUserSelected() && c.getUserSelectedElement().hasValue()) {
      if (first) first = false;
      else expression.append(" and ");
      expression.append("userSelected = " + c.getUserSelected());
    }
    if (first) {
      throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_IDENTIFIER_PATTERN_NO_PROPERTY_NOT_SUPPORTED_FOR_DISCRIMINATOR_FOR_SLICE, discriminator, ed.getId(), c.fhirType()));
    }
    expression.append(").exists()");
  }

  private void buildPrimitiveExpression(ElementDefinition ed, StringBuilder expression, String discriminator, DataType p, boolean quotes) throws DefinitionException {
      if (p.hasExtension())
        throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_CODEABLECONCEPT_PATTERN__EXTENSIONS_ARE_NOT_ALLOWED__FOR_DISCRIMINATOR_FOR_SLICE_, discriminator, ed.getId()));
      if (p instanceof DecimalType) {
        expression.append(fhirPathDecimalMatch(discriminator, (DecimalType) p));
        return;
      }
      if (quotes) {        
        expression.append(discriminator + ".where(value = " + fhirPathString(p.primitiveValue()));
      } else {
        expression.append(discriminator + ".where(value = " + p.primitiveValue() + "");
      }
      expression.append(").exists()");
    }

  private void buildFixedExpression(ElementDefinition ed, StringBuilder expression, String discriminator, ElementDefinition criteriaElement) throws DefinitionException {
    DataType fixed = criteriaElement.getFixed();
    if (fixed instanceof CodeableConcept) {
      CodeableConcept cc = (CodeableConcept) fixed;
      expression.append(" and ");
      buildCodeableConceptExpression(ed, expression, discriminator, cc);
    } else if (fixed instanceof Identifier) {
      Identifier ii = (Identifier) fixed;
      expression.append(" and ");
      buildIdentifierExpression(ed, expression, discriminator, ii);
    } else if (fixed instanceof Coding) {
      Coding c = (Coding) fixed;
      expression.append(" and ");
      buildCodingExpression(ed, expression, discriminator, c);
    } else {
      expression.append(" and (");
      if (fixed instanceof StringType) {
        expression.append(fhirPathString(fixed.primitiveValue()));
      } else if (fixed instanceof UriType) {
        expression.append(fhirPathString(((UriType) fixed).asStringValue()));
      } else if (fixed instanceof IntegerType) {
        expression.append(((IntegerType) fixed).asStringValue());
      } else if (fixed instanceof DecimalType) {
        expression.append("true) and " + fhirPathDecimalMatch(discriminator, (DecimalType) fixed));
        return;
      } else if (fixed instanceof BooleanType) {
        expression.append(((BooleanType) fixed).asStringValue());
      } else
        throw new DefinitionException(context.formatMessage(I18nConstants.UNSUPPORTED_FIXED_VALUE_TYPE_FOR_DISCRIMINATOR_FOR_SLICE__, discriminator, ed.getId(), fixed.getClass().getName()));
      expression.append(" in " + discriminator + ")");
    }
  }

  /**
   * a FHIRPath test that one of the values of the discriminator is the decimal value from a profile, as text: a fixed value
   * or a pattern for a decimal is an exact character match (2.5 is not 2.50, and 1e3 is not 1000), and an element that isn't an
   * exact match is not in the slice. So the values are compared as text, not as numbers - which also means that it doesn't
   * matter how large or how precise the value is
   */
  private String fhirPathDecimalMatch(String discriminator, DecimalType d) {
    return "(" + fhirPathString(d.primitiveValue()) + " in " + discriminator + ".select($this.toString()))";
  }

  /** a FHIRPath string literal for a value from a profile, quoted and escaped (#2867) */
  private String fhirPathString(String s) {
    return "'" + Utilities.escapeFhirPathString(s) + "'";
  }

  private StructureDefinition getResourceSpecialization(StructureDefinition defn) {
    Set<String> visited = new HashSet<>();
    StructureDefinition sd = defn;
    while (sd != null && sd.getDerivation() == TypeDerivationRule.CONSTRAINT && sd.hasBaseDefinition() && visited.add(sd.getVersionedUrl())) {
      sd = profileUtilities.findProfile(sd.getBaseDefinitionElement(), sd);
    }
    return sd == null ? defn : sd;
  }

  // checkSpecials = we're only going to run these tests if we are actually validating this content (as opposed to we looked it up)
  private boolean start(ValidationContext valContext, List<ValidationMessage> errors, Element resource, Element element, StructureDefinition defn, NodeStack stack, ResourcePercentageLogger pct, ValidationMode mode, boolean fromContained) throws FHIRException, TimeoutException {
    // messages raised here but outside a profile (e.g. about meta.profile itself) belong to the profile this starts with
    valContext.getFrame().pushValidationContext(defn.getVersionedUrl());
    try {
      return startInProfile(valContext, errors, resource, element, defn, stack, pct, mode, fromContained);
    } finally {
      valContext.getFrame().popValidationContext();
    }
  }

  private boolean startInProfile(ValidationContext valContext, List<ValidationMessage> errors, Element resource, Element element, StructureDefinition defn, NodeStack stack, ResourcePercentageLogger pct, ValidationMode mode, boolean fromContained) throws FHIRException, TimeoutException {

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    boolean ok = !hasErrors(errors);

    // resourceDefinition names the definition of the resource itself, so for a profile check it against the
    // specialization that the profile constrains, not against the profile
    StructureDefinition resourceDefn = getResourceSpecialization(defn);

    // what the policy advisor wants checked for this resource. It is only asked when the resource itself is being
    // validated: when the resource is tested against a profile (a slice, a reference target, conformsTo()), the
    // test is against that profile
    boolean validating = mode.getReason() == ValidationInformation.ValidationReason.Validation;
    EnumSet<IValidationPolicyAdvisor.ResourceValidationAction> resourcePolicy = validating
        ? policyAdvisor.policyForResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), resourceDefn, stack.getLiteralPath())
        : EnumSet.allOf(IValidationPolicyAdvisor.ResourceValidationAction.class);
    boolean validateDefn;
    if (defn.getDerivation() != TypeDerivationRule.CONSTRAINT) {
      validateDefn = resourcePolicy.contains(IValidationPolicyAdvisor.ResourceValidationAction.BaseType);
    } else {
      // a profile that the caller asked for. Profiles that come from anywhere else (the profile of the resource
      // that contains this one, say) always apply
      validateDefn = mode.getSource() != ValidationInformation.ProfileSource.ConfigProfile || resourcePolicy.contains(IValidationPolicyAdvisor.ResourceValidationAction.StatedProfiles);
    }
    if (ExtensionUtilities.readBoolExtension(resourceDefn, ExtensionDefinitions.EXT_ADDITIONAL_RESOURCE) && resourceDefn.getDerivation() == TypeDerivationRule.SPECIALIZATION) {
      if (Utilities.noString(element.getResourceDefinition())) {
        rule(valContext.getFrame(), errors, "2025-09-30", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.VALIDATION_ADDITIONAL_RESOURCE_ABSENT, resourceDefn.getVersionedUrl());
        ok = false;
      } else if (!element.getResourceDefinition().equals(resourceDefn.getVersionedUrl())) {
        rule(valContext.getFrame(), errors, "2025-09-30", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), element.getResourceDefinition() == null, I18nConstants.VALIDATION_ADDITIONAL_RESOURCE_WRONG, element.getResourceDefinition(), resourceDefn.getVersionedUrl());
        ok = false;
      }
    } else {
      if (!Utilities.noString(element.getResourceDefinition()) && !element.getResourceDefinition().equals(resourceDefn.getVersionedUrl())) {
        rule(valContext.getFrame(), errors, "2025-09-30", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), element.getResourceDefinition() == null, I18nConstants.VALIDATION_ADDITIONAL_RESOURCE_NO_WRONG, element.getResourceDefinition(), resourceDefn.getVersionedUrl());
        ok = false;
      } else {
        warning(valContext.getFrame(), errors, "2025-09-30", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), Utilities.noString(element.getResourceDefinition()), I18nConstants.VALIDATION_ADDITIONAL_RESOURCE_NO, element.getResourceDefinition());
      }
    }
    checkLang(resource, stack);
    if (valContext.getFrame().getSettings().isCrumbTrails()) {
      signpost(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(), I18nConstants.VALIDATION_VAL_PROFILE_SIGNPOST, defn.getVersionedUrl());
    }
    boolean pctOwned = false;
    int elementCount = pct == null ? resource.countDescendents() : 0; // don't count if we don't need to
    if (pct == null) { 
      // this method is reentrant, but also the right place to tell the user what is going on if it's the root. 
      // if we're not at the root, we don't report progress
      pctOwned = true;
      pct = new ResourcePercentageLogger(log, elementCount, resource.fhirType(), defn.getVersionedUrl(), valContext.getFrame().getSettings().isLogProgress());
    }
    if (BUNDLE.equals(element.fhirType())) {
      // index the bundle entries as soon as we see the bundle - everything that navigates the bundle uses the index
      BundleIndex.startBuilding(valContext.getFrame().getSession(), element);
      log.debug("Resolve Bundle Entries "+valContext.getFrame().time());
      resolveBundleReferences(valContext.getFrame(), element);
    }
    if (validateDefn) {
      // the checks that are specific to the type of the resource are part of validating it against its type
      ok = startInner(valContext, errors, resource, element, defn, stack, valContext.isCheckSpecials() && resourcePolicy.contains(IValidationPolicyAdvisor.ResourceValidationAction.BaseType), pct, mode, fromContained) && ok;
    } else if (defn.getDerivation() == TypeDerivationRule.CONSTRAINT && resourcePolicy.contains(IValidationPolicyAdvisor.ResourceValidationAction.BaseType)
        && valContext.getFrame().noteValidatedAgainstTypeOnly(element)) {
      // the profile that the caller asked for is not checked, but the resource is still validated against its
      // type: once, however many profiles the caller asked for
      ok = startInner(valContext, errors, resource, element, resourceDefn, stack, valContext.isCheckSpecials(), pct, mode.withSource(ValidationInformation.ProfileSource.BaseDefinition), fromContained) && ok;
    }
    if (pctOwned) {
      pct.done();
    }

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();
 
    if (validateDefn) {
      ok = validateImposedProfiles(valContext, errors, resource, element, defn, stack, stack.getLiteralPath(), pctOwned, elementCount, pct, mode, fromContained, new HashSet<>()) && ok;
    }
  
  
    // The profiles the resource declares (meta.profile) are applied when the resource itself is validated. When it
    // is only being tested against a profile - whether the target of a reference conforms to an allowed profile,
    // whether a resource fits a slice, or conformsTo() in an expression - what matters is that profile alone: an
    // error against a profile of its own is reported at the resource, and is not a failure of that test
    Element meta = validating && resourcePolicy.contains(IValidationPolicyAdvisor.ResourceValidationAction.MetaProfiles) ? element.getNamedChild(META, false) : null;
    if (meta != null) {
      List<Element> profiles = new ArrayList<Element>();
      meta.getNamedChildren("profile", profiles);
      int i = 0;
      for (Element profile : profiles) {
        if (profile.primitiveValue() == null) {
          // a meta.profile item with no value (e.g. only extensions) names no profile to validate against
          warning(valContext.getFrame(), errors, "2026-10-28", IssueType.STRUCTURE, profile.line(), profile.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_NO_VALUE, i);
          i++;
          continue;
        }
        StructureDefinition sd = profileUtilities.findProfileStr(profile.primitiveValue(), defn);
        if (!defn.getUrl().equals(profile.primitiveValue())) {
          // is this a version specific reference? 
          VersionURLInfo vu = VersionUtilities.parseVersionUrl(profile.primitiveValue());
          if (vu != null) {
            if (xverManager != null && xverManager.matchingUrl(profile.primitiveValue())) {
              // a cross-version extension has no place here at all
              ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.STRUCTURE, profile.line(), profile.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_XVER_NOT_ALLOWED, profile.primitiveValue()) && ok;
            } else if (!VersionUtilities.versionMatches(vu.getVersion()+".*", context.getFHIRVersion())) {
              hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_OTHER_VERSION, vu.getVersion());
            } else if (vu.getUrl().equals(defn.getUrl())) {
              hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_THIS_VERSION_OK);              
            } else {
              // a URL with the FHIR version in it is how a resource says which version it is, with the definition of its own
              // type. It is not a way to refer to a profile
              ok = rule(valContext.getFrame(), errors, "2026-12-31", IssueType.STRUCTURE, profile.line(), profile.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_VERSION_URL_NOT_PROFILE, profile.primitiveValue(), vu.getUrl()) && ok;
            }
          } else {
            if (sd == null) {
              // we'll try fetching it directly from it's source, but this is likely to fail later even if the resolution succeeds
              if (fetcher == null) {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN, profile.primitiveValue());
              } else if (!fetcher.fetchesCanonicalResource(resourceValidator(), valContext.getFrame(), profile.primitiveValue())) {
                warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN_NOT_POLICY, profile.primitiveValue());                
              } else {
                sd = lookupProfileReference(valContext, errors, element, stack, i, profile, sd);
              }
            }
            if (sd != null && !rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, profile.line(), profile.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]",
                profileIsForType(sd, element), I18nConstants.VALIDATION_VAL_PROFILE_WRONGTYPE, sd.getType(), element.fhirType(), sd.getVersionedUrl())) {
              // a profile for another type of resource: nothing in it applies to this one
              ok = false;
              sd = null;
            }
            if (sd != null) {
              if (valContext.getFrame().getSettings().isCrumbTrails()) {
                signpost(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(), I18nConstants.VALIDATION_VAL_PROFILE_SIGNPOST_META, sd.getVersionedUrl());
              }
              stack.resetIds();
              if (pctOwned) {
                pct = new ResourcePercentageLogger(log, elementCount, resource.fhirType(), sd.getUrl(), valContext.getFrame().getSettings().isLogProgress());
              }
              ok = startInner(valContext, errors, resource, element, sd, stack, false, pct, mode.withSource(ValidationInformation.ProfileSource.MetaProfile), fromContained) && ok;
              if (pctOwned) {
                pct.done();
              }
              ok = validateImposedProfiles(valContext, errors, resource, element, sd, stack, stack.getLiteralPath() + ".meta.profile[" + i + "]", pctOwned, elementCount, pct, mode, fromContained, new HashSet<>()) && ok;
            }
          }
        }
        i++;
      }
    }
    return ok;
  }

  /** whether a profile can be applied to the resource: it is for its type, or for one of the abstract types above it */
  private boolean profileIsForType(StructureDefinition sd, Element element) {
    return checkResourceName(sd, element.fhirType(), element.getFormat()) || Utilities.existsInList(sd.getType(), "Resource", "DomainResource")
        || sd.getKind() != StructureDefinitionKind.RESOURCE;
  }

  /**
   * Validate the resource against the profiles that a profile imposes (structuredefinition-imposeProfile), and
   * against those that they impose in turn, each of them once
   */
  private boolean validateImposedProfiles(ValidationContext valContext, List<ValidationMessage> errors, Element resource, Element element, StructureDefinition source,
      NodeStack stack, String messagePath, boolean pctOwned, int elementCount, ResourcePercentageLogger pct, ValidationMode mode, boolean fromContained, Set<String> seen) throws TimeoutException {
    boolean ok = true;
    seen.add(source.getVersionedUrl());
    for (Extension ext : source.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_IMPOSE_PROFILE)) {
      StructureDefinition sdi = profileUtilities.findProfile(ext.getValueUriType(), source);
      if (sdi == null) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, element.line(), element.col(), messagePath, false, I18nConstants.VALIDATION_VAL_PROFILE_DEPENDS_NOT_RESOLVED, ext.getValue().primitiveValue(), source.getVersionedUrl());
      } else if (seen.add(sdi.getVersionedUrl())) {
        if (!rule(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, element.line(), element.col(), messagePath,
            profileIsForType(sdi, element), I18nConstants.VALIDATION_VAL_PROFILE_WRONGTYPE, sdi.getType(), element.fhirType(), sdi.getVersionedUrl())) {
          ok = false;
          continue;
        }
        if (valContext.getFrame().getSettings().isCrumbTrails()) {
          signpost(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(), I18nConstants.VALIDATION_VAL_PROFILE_SIGNPOST_DEP, sdi.getUrl(), source.getVersionedUrl());
        }
        stack.resetIds();
        ResourcePercentageLogger p = pctOwned ? new ResourcePercentageLogger(log, elementCount, resource.fhirType(), sdi.getUrl(), valContext.getFrame().getSettings().isLogProgress()) : pct;
        ok = startInner(valContext, errors, resource, element, sdi, stack, false, p, mode.withSource(ValidationInformation.ProfileSource.ProfileDependency), fromContained) && ok;
        if (pctOwned) {
          p.done();
        }
        valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();
        ok = validateImposedProfiles(valContext, errors, resource, element, sdi, stack, messagePath, pctOwned, elementCount, pct, mode, fromContained, seen) && ok;
      }
    }
    return ok;
  }

  private StructureDefinition lookupProfileReference(ValidationContext valContext, List<ValidationMessage> errors, Element element, NodeStack stack,
      int i, Element profile, StructureDefinition sd) {
    String url = profile.primitiveValue();
    CanonicalResourceLookupResult cr = valContext.getFrame().getSession().getCanonicalLookups().get(url);
    if (cr != null) {
      if (cr.getError() != null) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN_ERROR, url, cr.getError());                
      } else {
        sd = cr.getResource() instanceof StructureDefinition ? (StructureDefinition) cr.getResource() : null;
        if (sd != null) {
          // a canonical reference may have fetched it (see fetchCanonicalOnce), and that doesn't add it to the context
          StructureDefinition known = addToContext(sd);
          if (known != sd) {
            sd = known;
            valContext.getFrame().getSession().getCanonicalLookups().put(url, new CanonicalResourceLookupResult(sd));
          }
        }
      }
    } else {
      boolean fetched = false;
      try {
        sd = (StructureDefinition) fetcher.fetchCanonicalResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), url);
        fetched = true;
      } catch (Exception e) {
        if (STACK_TRACE) { e.printStackTrace(); }
        valContext.getFrame().getSession().getCanonicalLookups().put(url, new CanonicalResourceLookupResult(e.getMessage()));
        if (e.getMessage() != null && e.getMessage().startsWith("java.net.UnknownHostException:")) {
          try {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN_ERROR_NETWORK, profile.primitiveValue(), new URI(url.contains("|") ? url.substring(0, url.indexOf("|")) : url).getHost());
          } catch (URISyntaxException e1) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN_ERROR_NETWORK, profile.primitiveValue(), "??");
          }
        } else {
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath() + ".meta.profile[" + i + "]", false, I18nConstants.VALIDATION_VAL_PROFILE_UNKNOWN_ERROR, profile.primitiveValue(), e.getMessage());
        }
      }
      // Only if the context doesn't have it already: another call (with a session of its own) may have fetched it at
      // the same time, and then the one that got there first is the one that's used, by this call too
      if (sd != null) {
        sd = addToContext(sd);
      }
      if (fetched) {
        valContext.getFrame().getSession().getCanonicalLookups().put(url, new CanonicalResourceLookupResult(sd));
      }
    }
    return sd;
  }

  /**
   * Resolve the references in the bundle (and in the bundles inside it) that are to other entries, once in the
   * session. The resolutions are worked out here first, and only then given to the session and the bundle marked as
   * done there - so another thread never finds a bundle marked as done whose resolutions aren't all there. (Two
   * threads that get here at the same time for the same bundle both do the work, and get the same answers)
   */
  private void resolveBundleReferences(ValidationFrame frame, Element bundle) throws TimeoutException {
    ValidatorSession session = frame.getSession();
    if (!session.getBundlesResolved().contains(bundle)) {
      Map<Element, Element> resolutions = new IdentityHashMap<>();
      List<Element> done = new ArrayList<>();
      resolveBundleReferences(frame, bundle, new ArrayList<Element>(), resolutions, done);
      session.getBundleResolutions().putAll(resolutions);
      session.getBundlesResolved().addAll(done);
    }
  }

  private void resolveBundleReferences(ValidationFrame frame, Element element, List<Element> bundles, Map<Element, Element> resolutions, List<Element> done) throws TimeoutException {
    frame.getTimeTracker().checkValidationTimeoutExceeded();
    if (!frame.getSession().getBundlesResolved().contains(element)) {
      done.add(element);
      List<Element> list = new ArrayList<Element>();
      list.addAll(bundles);
      list.add(0, element);
      List<Element> entries = element.getChildrenByName(ENTRY);
      for (Element entry : entries) {
        String fu = entry.getChildValue(FULL_URL);
        Element r = entry.getNamedChild(RESOURCE, false);
        if (r != null) {
          resolveBundleReferencesInResource(frame, list, r, fu, resolutions, done);
        }
      }
    }
  }

  private void resolveBundleReferencesInResource(ValidationFrame frame, List<Element> bundles, Element r, String fu, Map<Element, Element> resolutions, List<Element> done) throws TimeoutException {
    frame.getTimeTracker().checkValidationTimeoutExceeded();
    if (BUNDLE.equals(r.fhirType())) {
      resolveBundleReferences(frame, r, bundles, resolutions, done);
    } else {
      for (Element child : r.getChildList()) {
        resolveBundleReferencesForElement(frame, bundles, r, fu, child, resolutions);
      }
    }
  }

  private void resolveBundleReferencesForElement(ValidationFrame frame, List<Element> bundles, Element resource, String fu, Element element, Map<Element, Element> resolutions) {
    if ("Reference".equals(element.fhirType())) {
      String ref = element.getChildValue("reference");
      if (!Utilities.noString(ref)) {
        for (Element bundle : bundles) {
          Element tgt = resolveInBundle(frame, bundle, ref, fu, resource.fhirType(), resource.getIdBase(), null, null, null, element, false, false);
          if (tgt != null) {
            Element target = tgt.getNamedChild(RESOURCE, false);
            if (target != null) { // an entry with no resource: leave it to the other resolution paths
              resolutions.put(element, target);
            }
            return;
          }
        }
      }
    } else {
      for (Element child : element.getChildList()) {
        resolveBundleReferencesForElement(frame, bundles, resource, fu, child, resolutions);
      }
    }
  }

  private void addMessagesReplaceExistingIfMoreSevere(ValidationFrame frame, List<ValidationMessage> errors, List<ValidationMessage> newErrors) {
    frame.getMessagePositionIndexes().addMessagesReplaceExistingIfMoreSevere(errors, newErrors);
  }


  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public boolean startInner(ValidationContext valContext, List<ValidationMessage> errors, Element resource, Element element, StructureDefinition defn, NodeStack stack, boolean checkSpecials, ResourcePercentageLogger pct, ValidationMode mode, boolean fromContained) throws TimeoutException {
    // the first piece of business is to see if we've validated this resource against this profile before.
    // if we have (*or if we still are*), then we'll just return our existing errors

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    // the profile being validated is noted on every message raised while it is. Profiles nest
    // (dependencies, contained resources, bundle entries), so this is a stack
    valContext.getFrame().pushValidationContext(defn.getVersionedUrl());
    try {
      boolean ok = true;
      ResourceValidationTracker resTracker = getResourceTracker(valContext.getFrame(), element);
      List<ValidationMessage> cachedErrors = resTracker.getOutcomes(defn);
      if (cachedErrors != null) {
        for (ValidationMessage vm : cachedErrors) {
          if (!errors.contains(vm)) {
            errors.add(vm);
            ok = vm.getLevel() != IssueSeverity.ERROR && vm.getLevel() != IssueSeverity.FATAL && ok; 
          }
        }
        return ok;
      }
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), defn.hasSnapshot(), I18nConstants.VALIDATION_VAL_PROFILE_NOSNAPSHOT, defn.getVersionedUrl())) {
        List<ValidationMessage> localErrors = new ArrayList<ValidationMessage>();
        resTracker.startValidating(defn);
        trackUsage(defn, valContext, element);
        boolean finished = false;
        try {
          // the root of the resource: what the policy advisor wants checked for it is on the stack while it is validated
          EnumSet<IValidationPolicyAdvisor.ElementValidationAction> stackPolicy = stack.getElementPolicy();
          stack.setElementPolicy(elementPolicy(valContext, stack, defn, defn.getSnapshot().getElementList().get(0), stack.getLiteralPath()));
          try {
            ok = validateElement(valContext, localErrors, defn, defn.getSnapshot().getElementList().get(0), null, null, resource, element, element.getName(), stack, false, true, null, pct, mode) && ok;
          } finally {
            stack.setElementPolicy(stackPolicy);
          }
          finished = true;
        }
        catch (TimeoutException te) {
          // Intercept exception to allow processing of any localErrors
          addMessagesReplaceExistingIfMoreSevere(valContext.getFrame(), errors, localErrors);
          throw new TimeoutException(te, valContext.getFrame().getSettings().getTimeout().getTimeoutMillis());
        }
        finally {
          if (!finished) {
            // don't leave the record of a validation in process behind: the rest of the call would take it as a validation that found nothing
            resTracker.abandonValidating(defn);
          }
        }
        resTracker.storeOutcomes(defn, localErrors);
        addMessagesReplaceExistingIfMoreSevere(valContext.getFrame(), errors, localErrors);
      } else {
        ok = false;
      }
      if (checkSpecials) {      
        ok = checkSpecials(valContext, errors, element, stack, checkSpecials, pct, mode, fromContained, ok) && ok;
        ok = validateResourceRules(valContext.getFrame(), errors, element, stack) && ok;
      }
      return ok;
    } finally {
      valContext.getFrame().popValidationContext();
    }
  }

  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public boolean checkSpecials(ValidationContext valContext, List<ValidationMessage> errors, Element element, NodeStack stack, boolean checkSpecials, ResourcePercentageLogger pct, ValidationMode mode, boolean contained, boolean isOk) {
    boolean ok = true;

    // first, does the policy advisor have profiles it wants us to check? 
    List<StructureDefinition> profiles = policyAdvisor.getImpliedProfilesForResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), stack.getLiteralPath(), 
        element.getProperty().getDefinition(), element.getProperty().getStructure(), element, isOk,
        (errs, ruleDate, type, line, col, path, msg, args) -> signpost(valContext.getFrame(), errs, ruleDate, type, line, col, path, msg, args), errors);
    for (StructureDefinition sd : profiles) {
      ok = startInner(valContext, errors, element, element, sd, stack, false, pct, mode, false) && ok;
    }

    long t = System.nanoTime();
    try {
      if (context.typeServices().isCanonicalResource(element.getType())) {
        Base base = element.getExtensionValue(ExtensionDefinitions.EXT_STANDARDS_STATUS);
        String standardsStatus = base != null && base.isPrimitive() ? base.primitiveValue() : null;
        String status = element.getNamedChildValue("status", false);
        if (!Utilities.noString(status) && !Utilities.noString(standardsStatus)) {
          if (warning(valContext.getFrame(), errors, "2023-08-14", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), statusCodesConsistent(status, standardsStatus), I18nConstants.VALIDATION_VAL_STATUS_INCONSISTENT, status, standardsStatus)) {
            hint(valContext.getFrame(), errors, "2023-08-14", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), statusCodesDeeplyConsistent(status, standardsStatus), I18nConstants.VALIDATION_VAL_STATUS_INCONSISTENT_HINT, status, standardsStatus);          
          }
        }
        if (element.getNamedChildValue("description") != null && !"deprecated".equals(standardsStatus)) {
          hint(valContext.getFrame(), errors, "2023-08-14", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), !element.getNamedChildValue("description").toLowerCase().contains("deprecated"), "Resource is not deprecated, but the description mentions deprecated - check whether it should be deprecated");
        }
        if (valContext.getFrame().getSettings().isNoExperimentalContent()) {
          String exp = element.getNamedChildValue("experimental");
          ok = rule(valContext.getFrame(), errors, "2024-09-17", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), !"true".equals(exp), I18nConstants.VALIDATION_NO_EXPERIMENTAL_CONTENT) && ok;
        }
        
        if (isHL7Org(element) && !isExample(valContext)) {
          ok = checkPublisherConsistency(valContext, errors, element, stack, contained) && ok;  
        }
        String version = element.getNamedChildValue("version");
        if (!Utilities.noString(version)) {
          warning(valContext.getFrame(), errors, "2024-10-18", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), !version.contains("#"), I18nConstants.VALIDATION_VAL_VERSION_NOHASH, version);
        }        
      }
      // SNOMED CT codes against what SNOMED CT says about them - at the base, whatever the profiles
      ok = new SnomedResourceValidator(this).validate(valContext, errors, element, stack) && ok;
      // negation codes (No known allergy...) that are refuted, or have reactions
      new NegationValidator(this).validate(valContext, errors, element, stack);
      if (element.getType().equals(BUNDLE)) {
        return new BundleValidator(this, valContext.getFrame().getSettings().getServerBase()).validateBundle(valContext, errors, element, stack, checkSpecials, pct, mode) && ok;
      } else if (element.getType().equals("Observation")) {
        return new ObservationValidator(this).validateObservation(valContext, errors, element, stack, pct, mode) && ok;
      } else if (element.getType().equals("Questionnaire")) {
        return new QuestionnaireValidator(this, myEnableWhenEvaluator, fpe, valContext.getFrame().getSettings().getQuestionnaireMode()).validateQuestionannaire(valContext, errors, element, element, stack) && ok;
      } else if (element.getType().equals("QuestionnaireResponse")) {
        return new QuestionnaireValidator(this, myEnableWhenEvaluator, fpe, valContext.getFrame().getSettings().getQuestionnaireMode()).validateQuestionannaireResponse(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("Measure")) {
        return new MeasureValidator(this).validateMeasure(valContext, errors, element, stack) && ok;      
      } else if (element.getType().equals("MeasureReport")) {
        return new MeasureValidator(this).validateMeasureReport(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("CapabilityStatement")) {
        return validateCapabilityStatement(valContext.getFrame(), errors, element, stack) && ok;
      } else if (element.getType().equals("CodeSystem")) {
        return new CodeSystemValidator(this).validateCodeSystem(valContext, errors, element, stack, valContext.getFrame().getTxOptions().withLanguage(stack.getWorkingLang())) && ok;
      } else if (element.getType().equals("ConceptMap")) {
        return new ConceptMapValidator(this).validateConceptMap(valContext, errors, element, stack, valContext.getFrame().getTxOptions().withLanguage(stack.getWorkingLang())) && ok;
      } else if (element.getType().equals("OperationDefinition")) {
        return new OperationDefinitionValidator(this, fpe).validateOperationDefinition(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("SearchParameter")) {
        return new SearchParameterValidator(this, fpe).validateSearchParameter(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("StructureDefinition")) {
        return new StructureDefinitionValidator(this, fpe, valContext.getFrame().getSettings().isWantCheckSnapshotUnchanged()).validateStructureDefinition(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("StructureMap")) {
        return new StructureMapValidator(this, fpe, profileUtilities).validateStructureMap(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("ValueSet")) {
        return new ValueSetValidator(this).validateValueSet(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("ViewDefinition")) {
        return new ViewDefinitionValidator(this).validateViewDefinition(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("Parameters")) {
        return new ParametersValidator(this).validateParameters(valContext, errors, element, stack) && ok;
      } else if (element.getType().equals("ImplementationGuide")) {
        return new ImplementationGuideValidator(this).validateImplementationGuide(valContext, errors, element, stack) && ok;
      } else if ("http://hl7.org/fhir/uv/sql-on-fhir/StructureDefinition/ViewDefinition".equals(element.getProperty().getStructure().getUrl())) {
        if (element.getNativeObject() != null && element.getNativeObject() instanceof JsonObject) {
          // the check writes user data into the JSON, and copies of an element share it (e.g. the copies
          // that ValidationEngine.fetch() returns), so it works on its own copy
          JsonObject json = ((JsonObject) element.getNativeObject()).deepCopy();
          Validator sqlv = new Validator(context, fpe, new ArrayList<>(), TrueFalseOrUnknown.UNKNOWN, TrueFalseOrUnknown.UNKNOWN, TrueFalseOrUnknown.UNKNOWN);
          sqlv.checkViewDefinition(stack.getLiteralPath(), json);
          errors.addAll(sqlv.getIssues());
          ok = sqlv.isOk() && ok;
        } 
        return ok;        
      } else {
        return ok;
      }
    } finally {
      valContext.getFrame().getTimeTracker().spec(t);
    }
  }

  private boolean checkPublisherConsistency(ValidationContext valContext, List<ValidationMessage> errors, Element element, NodeStack stack, boolean contained) {

    boolean ok = true;
    String pub = element.getNamedChildValue("publisher", false);
    
    ok = rule(valContext.getFrame(), errors, "2024-08-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), element.getExtensions(ExtensionDefinitions.EXT_WORKGROUP).size() <= 1, I18nConstants.VALIDATION_HL7_PUBLISHER_MULTIPLE_WGS) && ok;
    Base wgT = element.getExtensionValue(ExtensionDefinitions.EXT_WORKGROUP);
    String wg = wgT == null ? null : wgT.primitiveValue();
    String url = element.getNamedChildValue("url");

    if (contained && wg == null) {
      Element container = valContext.getRootResource();
      if (container != null && container.hasExtension(ExtensionDefinitions.EXT_WORKGROUP)) {
        // container already specified the HL7 WG, so we don't need to test
        // but we're still going to test pub if it exists
        if (pub != null) {
          wgT = container.getExtensionValue(ExtensionDefinitions.EXT_WORKGROUP);
          wg = wgT == null ? null : wgT.primitiveValue();
          HL7WorkGroup wgd = wg == null ? null : HL7WorkGroups.find(wg);
          if (wgd != null) {
            String rpub = "HL7 International / "+wgd.getName();
            ok = rpub.equals(pub);
            if (!ok && wgd.getName2() != null) {
              ok = ("HL7 International / "+wgd.getName2()).equals(pub);
              warningOrError(valContext.getFrame(), pub.contains("/"), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), ok, I18nConstants.VALIDATION_HL7_PUBLISHER_MISMATCH2, wg, rpub, "HL7 International / "+wgd.getName2(), pub);
            } else {
              warningOrError(valContext.getFrame(), pub.contains("/"), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), ok, I18nConstants.VALIDATION_HL7_PUBLISHER_MISMATCH, wg, rpub, pub);
            }
          }          
        }
        return ok;
      }
    }

    List<String> urls = new ArrayList<>();
    for (Element c : element.getChildren("contact")) {      
      for (Element t : c.getChildren("telecom")) {
        if ("url".equals(t.getNamedChildValue("system", false)) && t.getNamedChildValue("value", false) != null) {
          urls.add(t.getNamedChildValue("value", false));
        }
      }
    }

    if (rule(valContext.getFrame(), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), wg != null || url.contains("http://hl7.org/fhir/sid") || !valContext.getFrame().getSettings().isForPublication(), I18nConstants.VALIDATION_HL7_WG_NEEDED, ExtensionDefinitions.EXT_WORKGROUP)) {
      if (wg != null) {
        HL7WorkGroup wgd = HL7WorkGroups.find(wg);      
        if (rule(valContext.getFrame(), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), wgd != null, I18nConstants.VALIDATION_HL7_WG_UNKNOWN, wg)) {
          String rpub = "HL7 International / "+wgd.getName();
          if (warning(valContext.getFrame(), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), pub != null, I18nConstants.VALIDATION_HL7_PUBLISHER_MISSING, wg, rpub)) {
            // (its own flag: an earlier failure must not stop the second name of the work group from matching)
            boolean pubOk = rpub.equals(pub);
            if (!pubOk && wgd.getName2() != null) {
              pubOk = ("HL7 International / "+wgd.getName2()).equals(pub);
              warningOrError(valContext.getFrame(), pub.contains("/"), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), pubOk, I18nConstants.VALIDATION_HL7_PUBLISHER_MISMATCH2, wg, rpub, "HL7 International / "+wgd.getName2(), pub);
            } else {
              warningOrError(valContext.getFrame(), pub.contains("/"), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), pubOk, I18nConstants.VALIDATION_HL7_PUBLISHER_MISMATCH, wg, rpub, pub);
            }
            ok = pubOk && ok;
          }
          if (!Utilities.startsWithInList( wgd.getLink(), urls)) {
            warning(valContext.getFrame(), errors, "2023-09-15", IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.VALIDATION_HL7_WG_URL, wg, wgd.getLink());
          }
          return ok;
        }      
      } else {
        return ok; // HL7 sid.
      }
    }
    return ok;
  }

  private boolean statusCodesConsistent(String status, String standardsStatus) {
    switch (standardsStatus) {
    case "draft": return Utilities.existsInList(status, "draft");
    case "normative": return Utilities.existsInList(status, "active");
    case "trial-use": return Utilities.existsInList(status, "draft", "active");
    case "informative": return Utilities.existsInList(status, "draft", "active", "retired");
    case "deprecated": return Utilities.existsInList(status, "retired");
    case "withdrawn": return Utilities.existsInList(status, "retired");
    case "external": return Utilities.existsInList(status, "draft", "active", "retired");
    }
    return true;
  }

  private boolean statusCodesDeeplyConsistent(String status, String standardsStatus) {
    switch (standardsStatus) {
    case "draft": return Utilities.existsInList(status, "draft");
    case "normative": return Utilities.existsInList(status, "active");
    case "trial-use": return Utilities.existsInList(status, "active");
    case "informative": return Utilities.existsInList(status, "draft", "active");
    case "deprecated": return Utilities.existsInList(status, "retired");
    case "withdrawn": return Utilities.existsInList(status, "retired");
    case "external": return Utilities.existsInList(status, "draft", "active");
    }
    return true;
  }

  private ResourceValidationTracker getResourceTracker(ValidationFrame frame, Element element) {
    ResourceValidationTracker res = frame.getResourceTrackers().get(element);
    if (res == null) {
      res = new ResourceValidationTracker();
      frame.getResourceTrackers().put(element, res);
    }
    return res;
  }

  private void checkLang(Element resource, NodeStack stack) {
    String lang = resource.getNamedChildValueSingle("language", false); // if language is repeated, that's reported when the cardinality is checked
    if (!Utilities.noString(lang))
      stack.setWorkingLang(lang);
  }

  private boolean validateResourceRules(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack) {
    boolean ok= true;
    String lang = element.getNamedChildValueSingle("language", false);
    Element text = element.getNamedChildSingle("text", false);
    if (text != null) {
      Element div = text.getNamedChild("div", false);
      if (lang != null && div != null) {
        XhtmlNode xhtml = div.getXhtml();
        if (xhtml != null) {
          String l = xhtml.getAttribute("lang");
          String xl = xhtml.getAttribute("xml:lang");
          if (l == null && xl == null && allChildrenAreLangDivs(xhtml)) {
            // (the section in the language of the resource, if there is one: a narrative can have sections in several languages)
            XhtmlNode ld = langDivFor(xhtml, lang);
            if (ld != null) { // no language div at all when the children have no content (e.g. only <hr/>)
              l = ld.getAttribute("lang");
              xl = ld.getAttribute("xml:lang");
            }
          }
          if (l == null && xl == null) {
            warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, div.line(), div.col(), stack.getLiteralPath(), false, I18nConstants.LANGUAGE_XHTML_LANG_MISSING1);
          } else {
            if (l == null) {
              warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, div.line(), div.col(), stack.getLiteralPath(), false, I18nConstants.LANGUAGE_XHTML_LANG_MISSING2);
            } else if (!l.equalsIgnoreCase(lang)) { // language tags are not case sensitive
              warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, div.line(), div.col(), stack.getLiteralPath(), false, I18nConstants.LANGUAGE_XHTML_LANG_DIFFERENT1, lang, l);
            }
            if (xl == null) {
              warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, div.line(), div.col(), stack.getLiteralPath(), false, I18nConstants.LANGUAGE_XHTML_LANG_MISSING3);
            } else if (!xl.equalsIgnoreCase(lang) && !xl.equalsIgnoreCase(l)) {
              warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, div.line(), div.col(), stack.getLiteralPath(), false, I18nConstants.LANGUAGE_XHTML_LANG_DIFFERENT2, lang, xl);
            }
          }
        }
      }
    }
    // security tags are a set (system|code)
    Element meta = element.getNamedChild(META, false);
    if (meta != null) {
      Set<String> tags = new HashSet<>();
      List<Element> list = new ArrayList<>();
      meta.getNamedChildren("security", list);
      int i = 0;
      for (Element e : list) {
        String s = e.getNamedChildValue("system", false) + "#" + e.getNamedChildValue("code", false);
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, e.line(), e.col(), stack.getLiteralPath() + ".meta.security[" + Integer.toString(i) + "]", !tags.contains(s), I18nConstants.META_RES_SECURITY_DUPLICATE, s) && ok;
        tags.add(s);
        i++;
      }
    }
    return ok;
  }

  /** the language section that is in the language (ignoring case), or else the first language section */
  private XhtmlNode langDivFor(XhtmlNode xhtml, String lang) {
    for (XhtmlNode n : xhtml.getChildNodes()) {
      if (XhtmlValidator.isLangDiv(n) && (lang.equalsIgnoreCase(n.getAttribute("lang")) || lang.equalsIgnoreCase(n.getAttribute("xml:lang")))) {
        return n;
      }
    }
    return firstLangDiv(xhtml);
  }

  private XhtmlNode firstLangDiv(XhtmlNode xhtml) {
    for (XhtmlNode n : xhtml.getChildNodes()) {
      if (XhtmlValidator.isLangDiv(n)) {
        return n;
      }
    }
    return null;
  }

  private boolean allChildrenAreLangDivs(XhtmlNode xhtml) {
    for (XhtmlNode n : xhtml.getChildNodes()) {
      if (!XhtmlValidator.isLangDiv(n) && n.hasContent()) {
        return false;
      }
    }
    return xhtml.getChildNodes().size() > 0;
  }
  private boolean validateCapabilityStatement(ValidationFrame frame, List<ValidationMessage> errors, Element cs, NodeStack stack) {
    boolean ok = true;
    int iRest = 0;
    for (Element rest : cs.getChildrenByName("rest")) {
      int iResource = 0;
      for (Element resource : rest.getChildrenByName(RESOURCE)) {
        int iSP = 0;
        for (Element searchParam : resource.getChildrenByName("searchParam")) {
          String ref = searchParam.getChildValue("definition");
          String type = searchParam.getChildValue(TYPE);
          if (!Utilities.noString(ref)) {
            SearchParameter sp = context.fetchResource(SearchParameter.class, ref, ElementModelUtilities.getVersionResolutionRules(searchParam.getNamedChild("definition")));
            if (sp != null) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, searchParam.line(), searchParam.col(), stack.getLiteralPath() + ".rest[" + iRest + "].resource[" + iResource + "].searchParam[" + iSP + "]",
                sp.getType().toCode().equals(type), I18nConstants.CAPABALITYSTATEMENT_CS_SP_WRONGTYPE, sp.getVersionedUrl(), sp.getType().toCode(), type) && ok;
            }
          }
          iSP++;
        }
        iResource++;
      }
      iRest++;
    }
    return ok;
  }
 
  private boolean validateContains(ValidationContext valContext, List<ValidationMessage> errors, String path,
                                   ElementDefinition child, ElementDefinition context, Element resource,
                                   Element element, NodeStack stack, IdStatus idstatus, StructureDefinition parentProfile, ResourcePercentageLogger pct, ValidationMode mode) throws FHIRException {
    boolean ok = true;

    if (element.isNull()) {
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), ExtensionUtilities.readBooleanExtension(child, ExtensionDefinitions.EXT_JSON_NULLABLE),
          I18nConstants.ELEMENT_CANNOT_BE_NULL)) {
        // nothing else to validate?
      } else {
        ok = false;
      }

    } else {
      SpecialElement special = element.getSpecial();

      ContainedReferenceValidationPolicy containedValidationPolicy = policyAdvisor.policyForContained(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), parentProfile, child,
          resource == null ? null : resource.fhirType(), resource == null ? null : resource.getIdBase(), special, element, path, parentProfile.getUrl());

      if (containedValidationPolicy.ignore()) {
        return ok;
      }

      String resourceName = element.getType();
      TypeRefComponent typeForResource = null;
      CommaSeparatedStringBuilder bt = new CommaSeparatedStringBuilder();

      // Iterate through all possible types
      for (TypeRefComponent type : child.getTypeList()) {
        bt.append(type.getCode());
        if (type.getCode().equals("Resource") || type.getCode().equals(resourceName) ) {
          typeForResource = type;
          break;
        }
      }

      stack.pathComment(resourceName+"/"+element.getIdBase());

      if (typeForResource == null) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(),
            false, I18nConstants.BUNDLE_BUNDLE_ENTRY_TYPE, resourceName, bt.toString()) && ok;
      } else if (isValidResourceType(resourceName, typeForResource, parentProfile)) {
        if (containedValidationPolicy.checkValid()) {
          // special case: resource wrapper is reset if we're crossing a bundle boundary, but not otherwise
          ValidationContext hc = null;
          if (special == SpecialElement.BUNDLE_ENTRY || special == SpecialElement.BUNDLE_OUTCOME || special == SpecialElement.BUNDLE_ISSUES || special == SpecialElement.PARAMETER) {
            resource = element;
            assert Utilities.existsInList(valContext.getResource().fhirType(), "Bundle", "Parameters") : "Containing Resource is "+valContext.getResource().fhirType()+", expected Bundle or Parameters at "+stack.getLiteralPath();
            hc = valContext.forEntry(element, valContext.getResource()); // root becomes the grouping resource (should be either bundle or parameters)
          } else {
            hc = valContext.forContained(element);
          }

          if (special == SpecialElement.CONTAINED) {
            if (valContext.getFrame().getContainedIdsChecked().add(element)) {
              String id = element.getNamedChildValue("id");
              if (id == null) {
                // this is an error already handled
              } else {
                if (stack.getIds().containsKey("!"+id)) {
                  ok = rule(valContext.getFrame(), errors, "2025-01-28", IssueType.DUPLICATE, element.line(), element.col(), stack.getLiteralPath(),
                      false, I18nConstants.RESOURCE_DUPLICATE_CONTAINED_ID, id) && ok;
                }
                stack.getIds().put("!"+id, element);
              }
            }
          }
          stack.resetIds();
          if (special != null) {
            switch (special) {
            case BUNDLE_ENTRY:
            case BUNDLE_OUTCOME:
            case BUNDLE_ISSUES:
            case PARAMETER:
              idstatus = IdStatus.OPTIONAL;
              break;
            case CONTAINED:
              stack.setContained(true);
              // a contained resource needs an id so that it can be referred to. One that refers to the resource
              // that contains it (#) is tied to it that way, and doesn't need one (though it may have one)
              idstatus = refersToContainer(element) ? IdStatus.OPTIONAL : IdStatus.REQUIRED;
              break;
            default:
              break;
            }
          }
          
          // the checks that are specific to the type of the resource are part of validating it against its type,
          // so they aren't made if the policy advisor says not to do that
          if (checksBaseType(hc, element, stack, mode)) {
            checkSpecials(valContext, errors, element, stack, ok, pct, mode, true, ok);
          }

          // the profile for this resource doesn't come from the caller, whatever the profile of the resource
          // that it is in came from
          mode = mode.withSource(typeForResource.getProfileList().isEmpty() ? ValidationInformation.ProfileSource.BaseDefinition : ValidationInformation.ProfileSource.ProfileDependency);

          if (typeForResource.getProfileList().size() == 1) {
            long t = System.nanoTime();
            StructureDefinition profile = this.profileUtilities.findProfile(typeForResource.getProfileList().get(0), parentProfile);
            valContext.getFrame().getTimeTracker().sd(t);
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(),
                profile != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOPROFILE_EXPL, special == null ? "??" : special.toHuman(), resourceName, typeForResource.getProfileList().get(0).asStringValue())) {
              trackUsage(profile, valContext, element);
              ok = validateResource(hc, errors, resource, element, profile, idstatus, stack, pct, mode, false, special == SpecialElement.CONTAINED) && ok;
            } else {
              ok = false;
            }
          } else if (typeForResource.getProfileList().isEmpty()) {
            long t = System.nanoTime();
            StructureDefinition profile = this.profileUtilities.findProfileStr("http://hl7.org/fhir/StructureDefinition/" + resourceName, parentProfile);
            valContext.getFrame().getTimeTracker().sd(t);
            trackUsage(profile, valContext, element);
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(),
                profile != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOPROFILE_TYPE, special == null ? "??" : special.toHuman(), resourceName)) {
              ok = validateResource(hc, errors, resource, element, profile, idstatus, stack, pct, mode, false, special == SpecialElement.CONTAINED) && ok;
            } else {
              ok = false;
            }
          } else {
            // it has to conform to one of them
            // iterate them in order, if none of them are valid, then report errors 
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
            CommaSeparatedStringBuilder bm = new CommaSeparatedStringBuilder();
            List<List<ValidationMessage>> errorsList = new ArrayList<>();
            int matched = 0;
            for (CanonicalType u : typeForResource.getProfileList()) {              
              b.append(u.asStringValue());
              long t = System.nanoTime();
              StructureDefinition profile = this.profileUtilities.findProfile(u, parentProfile);
              valContext.getFrame().getTimeTracker().sd(t);
              if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(),
                  profile != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOPROFILE_TYPE, special == null ? "??" : special.toHuman(), u.asStringValue())) {
                trackUsage(profile, valContext, element);
                List<ValidationMessage> perrors = new ArrayList<>();
                errorsList.add(perrors);
                if (validateResource(hc, perrors, resource, element, profile, idstatus, stack, pct, mode, false, special == SpecialElement.CONTAINED)) {
                  bm.append(u.asStringValue());
                  matched++;
                } else {
                  CommaSeparatedStringBuilder bb = new CommaSeparatedStringBuilder();
                  int errorCount = 0;
                  for (ValidationMessage vm : perrors) {
                    bb.append(vm.summary());
                    if (vm.isError()) {
                      errorCount++;
                    }
                  }
                  if (errorCount == 0) {
                     throw new Error("failed to validate, but no errors. profile = " + profile.getVersionedUrl() + ", issues = " + bb.toString());
                  }
                }
              } else {
                errorsList.add(null); // keep errorsList in step with the profile list; the unknown profile has been reported above
                ok = false;
              }
            }
            String specialName = special == null ? "??" : special.toHuman();
            if (rule(valContext.getFrame(), errors, "2023-09-07", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(),
                matched > 0, I18nConstants.BUNDLE_BUNDLE_ENTRY_MULTIPLE_PROFILES_NO_MATCH, "", specialName, typeForResource.getCode(), b.toString())) {
              hint(valContext.getFrame(), errors, "2023-09-07", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), matched == 1, I18nConstants.BUNDLE_BUNDLE_ENTRY_MULTIPLE_PROFILES_MULTIPLE_MATCHES, "", specialName, typeForResource.getCode(), bm.toString());
            } else {
              ok = false;
              for (int i = 0; i < typeForResource.getProfileList().size(); i++) {
                if (errorsList.get(i) != null) {
                  hint(valContext.getFrame(), errors, "2023-09-07", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(),
                    matched > 0, I18nConstants.BUNDLE_BUNDLE_ENTRY_MULTIPLE_PROFILES_NO_MATCH_REASON, "", specialName, typeForResource.getProfileList().get(i).asStringValue(), summariseErrors(errorsList.get(i)));
                }
              }
            }
          }
        }
      } else {
        List<String> types = new ArrayList<>();
        for (UriType u : typeForResource.getProfileList()) {
          StructureDefinition sd = this.profileUtilities.findProfile(u, parentProfile);
          if (sd != null && !types.contains(sd.getType())) {
            types.add(sd.getType());
          }
        }
        if (types.size() == 1) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(),
              false, I18nConstants.BUNDLE_BUNDLE_ENTRY_TYPE2, resourceName, types.get(0)) && ok;
          
        } else {
          ok = rulePlural(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(),
              false, types.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_TYPE3, resourceName, types) && ok;
        }
      }
    }
    return ok;
  }

  private String summariseErrors(List<ValidationMessage> list) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ", " and ");
    for (ValidationMessage vm : list ) {
      if (vm.isError()) {
        b.append(vm.getMessage());
      }
    }
    return b.toString();
  }

  private boolean isValidResourceType(String type, TypeRefComponent def, StructureDefinition sdSrc) {
    if (!def.hasProfile() && def.getCode().equals("Resource")) {
      return true;
    }
    if (def.getCode().equals(type)) {
      return true;
    }
    List<StructureDefinition> list = new ArrayList<>();
    for (UriType u : def.getProfileList()) {
      StructureDefinition sdt = profileUtilities.findProfile(u, sdSrc);
      if (sdt != null) {
        list.add(sdt);
      }
    }

    StructureDefinition sdt = context.fetchTypeDefinition(type);
    while (sdt != null) {
      if (def.getWorkingCode().equals("Resource")) {
        for (StructureDefinition sd : list) {
          if (sd.getUrl().equals(sdt.getUrl())) {
            return true;
          }
          if (sd.getType().equals(sdt.getType())) {
            return true;
          }
        }
      }
      sdt = profileUtilities.findProfile(sdt.getBaseDefinitionElement(), sdt);
    }
    return false;
  }


  private boolean validateElement(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile, ElementDefinition definition, StructureDefinition cprofile, ElementDefinition context,
                                  Element resource, Element element, String actualType, NodeStack stack, boolean inCodeableConcept, boolean checkDisplayInContext, String extensionUrl, ResourcePercentageLogger pct, ValidationMode mode) throws FHIRException, TimeoutException {

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    boolean ok = true;
    
    pct.seeElement(element);
    
    String id = element.getChildValue("id");
    if (!Utilities.noString(id)) {
      if (stack.getIds().containsKey(id) && stack.getIds().get(id) != element) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.DUPLICATE_ID, id) && ok;
      }
      if (!stack.isResetPoint()) {
        stack.getIds().put(id, element);
      }
    }
    if (definition.getPath().equals("StructureDefinition.snapshot")) {
      // work around a known issue in the spec, that ids are duplicated in snapshot and differential 
      stack.resetIds();
    }
    ValidationInformation vi = element.addDefinition(profile, definition, mode);
    if (!definition.getPath().contains(".") && isCdaStyle(profile)) {
      // so that a templateId that names the profile that's already being validated isn't validated again (see below)
      valContext.getFrame().startValidatingRoot(element, definition);
    }
    
    if (definition.getFixed() != null && stack.checks(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
      ok = checkFixedValue(valContext.getFrame(), errors, stack.getLiteralPath(), element, definition.getFixed(), profile.getVersionedUrl(), definition.getSliceName(), null, false, profile.getVersionedUrl()+"#"+definition.getId()) && ok;
    } 
    if (definition.getPattern() != null && stack.checks(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
      ok = checkFixedValue(valContext.getFrame(), errors, stack.getLiteralPath(), element, definition.getPattern(), profile.getVersionedUrl(), definition.getSliceName(), null, true, profile.getVersionedUrl()+"#"+definition.getId()) && ok;
    }
    
    // get the list of direct defined children, including slices
    SourcedChildDefinitions childDefinitions = profileUtilities.getChildMap(profile, definition, false);
    if (childDefinitions.getList().isEmpty()) {
      if (actualType == null) {
        vi.setValid(false);
        return false; // there'll be an error elsewhere in this case, and we're going to stop.
      }
      childDefinitions = getActualTypeChildren(valContext, element, actualType, profile);
    } else if (definition.getTypeList().size() > 1) {
      // this only happens when the profile constrains the abstract children but leaves the choice open.
      if (actualType == null) {
        vi.setValid(false);
        return false; // there'll be an error elsewhere in this case, and we're going to stop.
      }
      SourcedChildDefinitions typeChildDefinitions = getActualTypeChildren(valContext, element, actualType, profile);
      // what were going to do is merge them - the type is not allowed to constrain things that the child definitions already do (well, if it does, it'll be ignored)
      childDefinitions = mergeChildLists(childDefinitions, typeChildDefinitions, definition.getPath(), actualType);
    }

    List<ElementInfo> children = listChildren(element, stack);
    BooleanHolder bh = new BooleanHolder();
    SliceTrial sliceTrial = new SliceTrial(definition, resource, element, actualType, inCodeableConcept, checkDisplayInContext, extensionUrl, pct, mode);
    List<String> problematicPaths = assignChildren(valContext, errors, profile, element, resource, stack, childDefinitions, children, bh, sliceTrial);
    ok = bh.ok() && ok;
    // record what each child was matched to now, before any of them is validated, so that an invariant that asks
    // which slice an element is in (slice()) gets the answer for all of them
    for (ElementInfo ei : children) {
      if (ei.getDefinition() != null) {
        ei.getElement().addDefinition(profile, ei.getDefinition(), mode);
      }
    }

    ok = checkCardinalities(valContext, valContext.getFrame(), errors, profile, element, stack, childDefinitions, children, problematicPaths) && ok;
    // 4. check order if any slices are ordered. (todo)
        
    // 5. inspect each child for validity
    for (ElementInfo ei : children) {
      ok = checkChild(valContext, errors, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, ei, extensionUrl, pct, mode) && ok;
    }

    // check type invariants (after we've sliced the children)
    if (stack.checks(IValidationPolicyAdvisor.ElementValidationAction.Invariants)) {
      ok = checkInvariants(valContext, errors, profile, definition, resource, element, stack, false) && ok;
    }

    // Snapshot expansion can replace a contentReference with BackboneElement while
    // retaining contentReferenceProfile. Apply these additional constraints in both
    // representations, without replacing the constraints on the referencing element.
    if (definition.hasExtension(ExtensionDefinitions.EXT_CONTENT_PROFILE)) {
      ok = validateContentReferenceProfile(valContext, errors, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, extensionUrl, pct, mode) && ok;
    }
    
    vi.setValid(ok);    

    if (!definition.getPath().contains(".") && isCdaStyle(profile)) {
      List<Element> templates = element.getChildren("templateId");
      for (Element t : templates) {
        String tid = t.hasChild("extension", false) ? "urn:hl7ii:"+t.getChildValue("root")+ ":"+t.getChildValue("extension") : "urn:oid:"+t.getChildValue("root");
        StructureDefinition sd = StructureDefinitionUtilities.fetchProfileByIdentifier(this.context, tid);
        if (sd == null) {
          hint(valContext.getFrame(), errors, "2023-10-20", IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), false, t.hasChild("extension", false) ? I18nConstants.CDA_UNKNOWN_TEMPLATE_EXT : I18nConstants.CDA_UNKNOWN_TEMPLATE, t.getChildValue("root"), t.getChildValue("extension"));
        } else {
          ElementDefinition ed = sd.getSnapshot().getElementFirstRep();
          // once in a call, which is also what stops a template that names itself going round for ever. This is asked
          // of the frame, not of the validation information on the element: that is kept from one call to the next,
          // and other threads add to it, so it can't say what this call has done
          if (valContext.getFrame().startValidatingRoot(element, ed)) {
            signpost(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, element.line(), element.col(), stack.getLiteralPath(), I18nConstants.VALIDATION_VAL_PROFILE_SIGNPOST, sd.getVersionedUrl());
            ok = validateElement(valContext, errors, sd, ed, null, null, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, extensionUrl, pct, mode) && ok;
          }
        }
      }
    }      
    
    return ok;
  }

  /**
   * The element has been validated against its own definition. When that definition carries
   * contentReferenceProfile, validate the element against the referenced definition as well, so
   * that both sets of constraints apply. A reference that cannot be resolved is a problem in the
   * profile. StructureDefinitionValidator reports it against the profile; here it is reported against
   * the element instead of stopping the validation, for profiles that were only loaded.
   */
  private boolean validateContentReferenceProfile(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile, ElementDefinition definition, Element resource, Element element,
                                                   String actualType, NodeStack stack, boolean inCodeableConcept, boolean checkDisplayInContext, String extensionUrl, ResourcePercentageLogger pct, ValidationMode mode) throws FHIRException, TimeoutException {
    String reference = ExtensionUtilities.readStringExtension(definition, ExtensionDefinitions.EXT_CONTENT_PROFILE);
    // a canonical URL for the profile, followed by '#' and the element id. A value without the
    // canonical is not resolved against the current profile: it is invalid
    int separator = reference == null ? -1 : reference.indexOf('#');
    if (separator <= 0 || separator == reference.length() - 1) {
      return rule(valContext.getFrame(), errors, "2026-10-15", IssueType.INVALID, stack, false, I18nConstants.CONTENT_REFERENCE_PROFILE_INVALID, reference, definition.getId(), profile.getVersionedUrl());
    }
    String url = reference.substring(0, separator);
    StructureDefinition targetProfile = url.equals(profile.getUrl()) || url.equals(profile.getVersionedUrl()) ? profile : profileUtilities.findProfileStr(url, profile);
    if (targetProfile == null) {
      return rule(valContext.getFrame(), errors, "2026-10-15", IssueType.NOTFOUND, stack, false, I18nConstants.CONTENT_REFERENCE_PROFILE_UNKNOWN_PROFILE, reference, definition.getId(), profile.getVersionedUrl(), url);
    }
    String id = reference.substring(separator + 1);
    ElementDefinition target = targetProfile.getSnapshot().getElementById(id);
    if (target == null) {
      return rule(valContext.getFrame(), errors, "2026-10-15", IssueType.NOTFOUND, stack, false, I18nConstants.CONTENT_REFERENCE_PROFILE_UNKNOWN_ELEMENT, reference, definition.getId(), profile.getVersionedUrl(), id, targetProfile.getVersionedUrl());
    }
    // Only an active reference chain is a cycle. A completed validation may have failed
    // in another profile candidate (with its own error list), or in an earlier execution.
    ContentReferenceValidation source = new ContentReferenceValidation(element, profile, definition);
    boolean added = valContext.getFrame().getActiveContentReferenceValidations().add(source);
    try {
      if (valContext.getFrame().getActiveContentReferenceValidations().contains(new ContentReferenceValidation(element, targetProfile, target))) {
        return true;
      }
      return validateElement(valContext, errors, targetProfile, target, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, extensionUrl, pct, mode);
    } finally {
      if (added) {
        valContext.getFrame().getActiveContentReferenceValidations().remove(source);
      }
    }
  }


  private SourcedChildDefinitions mergeChildLists(SourcedChildDefinitions source, SourcedChildDefinitions additional, String masterPath, String typePath) {
    SourcedChildDefinitions res = new SourcedChildDefinitions(additional.getSource(), new ArrayList<>());
    res.getList().addAll(source.getList());
    for (ElementDefinition ed : additional.getList()) {
      boolean inMaster = false;
      for (ElementDefinition t : source.getList()) {
        String tp = masterPath + ed.getPath().substring(typePath.length());
        if (t.getPath().equals(tp)) {
          inMaster = true;
        }
      }
      if (!inMaster) {
        res.getList().add(ed);
      }
    }
    return res;
  }

  // todo: the element definition in context might assign a constrained profile for the type?
  private SourcedChildDefinitions getActualTypeChildren(ValidationContext valContext, Element element, String actualType, StructureDefinition src) {
    SourcedChildDefinitions childDefinitions;
    StructureDefinition dt = null;
    if (isAbsolute(actualType))
      dt = this.profileUtilities.findProfileStr(actualType, src);
    else
      dt = this.profileUtilities.findProfileStr("http://hl7.org/fhir/StructureDefinition/" + actualType, src);
    if (dt == null)
      throw new DefinitionException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_ACTUAL_TYPE_, actualType));
    trackUsage(dt, valContext, element);

    childDefinitions = profileUtilities.getChildMap(dt, dt.getSnapshot().getElementList().get(0), false);
    return childDefinitions;
  }

  private boolean checkChild(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile, ElementDefinition definition,
                            Element resource, Element element, String actualType, NodeStack stack, boolean inCodeableConcept, boolean checkDisplayInContext, ElementInfo ei, String extensionUrl, ResourcePercentageLogger pct, ValidationMode mode)
    throws FHIRException, DefinitionException {
    boolean ok = true;

    if (ei.getDefinition() != null && ei.getSlice() != null) {
      log.debug(Utilities.padLeft("", ' ', stack.depth())+ "Check "+ei.getPath()+" against both "+ei.getDefinition().getId()+" and "+ei.getSlice().getId());
    }
    if (ei.getDefinition() != null) {
      log.debug(Utilities.padLeft("", ' ', stack.depth())+ "Check "+ei.getPath()+" against defn "+ei.getDefinition().getId()+" from "+profile.getVersionedUrl()+valContext.getFrame().time());
      ok = checkChildByDefinition(valContext, errors, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, ei, extensionUrl, ei.getDefinition(), false, pct, mode) && ok;
    }
    for (ElementDefinition resliced : ei.getReslicedSlices()) {
      log.debug(Utilities.padLeft("", ' ', stack.depth())+ "Check "+ei.getPath()+" against resliced slice "+resliced.getId()+valContext.getFrame().time());
      ok = checkChildByDefinition(valContext, errors, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, ei, extensionUrl, resliced, false, pct, mode) && ok;
    }
    if (ei.getSlice() != null) {

      log.debug(Utilities.padLeft("", ' ', stack.depth())+ "Check "+ei.getPath()+" against slice "+ei.getSlice().getId()+valContext.getFrame().time());
      ok = checkChildByDefinition(valContext, errors, profile, definition, resource, element, actualType, stack, inCodeableConcept, checkDisplayInContext, ei, extensionUrl, ei.getSlice(), true, pct, mode) && ok;
    }
    return ok;
  }

  private boolean checkChildByDefinition(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile,
                                        ElementDefinition definition, Element resource, Element element, String actualType, NodeStack stack, boolean inCodeableConcept,
                                        boolean checkDisplayInContext, ElementInfo ei, String extensionUrl, ElementDefinition checkDefn, boolean isSlice, ResourcePercentageLogger pct, ValidationMode mode) throws TimeoutException {

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    // the definition of the child can come from another structure than the profile: below an element with a
    // contentReference to it (in a derived profile, Questionnaire.item.item refers to Questionnaire.item of the
    // base). What is below the child is then defined in that structure too, so it's the one to go on with:
    // the profile has no such element, and looking in it finds no children, and nothing would be checked
    if (ei.getStructure() != null && ei.getStructure() != profile && checkDefn != null
        && !profile.getSnapshot().getElementList().contains(checkDefn) && ei.getStructure().getSnapshot().getElementList().contains(checkDefn)) {
      profile = ei.getStructure();
    }

    boolean ok = true;
    List<String> profiles = new ArrayList<String>();
    String type = null;
    String typeName = null;
    ElementDefinition typeDefn = null;
    if (valContext.getFrame().getSettings().isHintAboutNonMustSupport()) {
      checkMustSupport(valContext.getFrame(), profile, ei);
    }
    long s = System.currentTimeMillis();

    ValidationInformation vi = ei.getElement().addDefinition(profile, ei.getDefinition(), mode);

    boolean hasType = checkDefn.getTypeList().size() > 0;
    boolean isAbstract = hasType && Utilities.existsInList(checkDefn.getTypeList().get(0).getWorkingCode(), "Element", "BackboneElement");
    boolean isChoice = checkDefn.getTypeList().size() > 1 || (hasType && "*".equals(checkDefn.getTypeList().get(0).getWorkingCode()));
    boolean isCDAChoice = profile.getUrl().startsWith(Constants.NS_CDA_ROOT) && ei.getElement().getExplicitType() != null;
    
    if (hasType && !isChoice && !isAbstract && !isCDAChoice) {
      type = checkDefn.getTypeList().get(0).getWorkingCode();
      typeName = type;
      if (Utilities.isAbsoluteUrl(type)) {
        StructureDefinition sdt = context.fetchTypeDefinition(type);
        if (sdt != null) {
          typeName = sdt.getTypeName();
        }
      }
      String stype = ei.getElement().fhirType();
      if (stype == null || !stype.equals(type)) {
        if (checkDefn.isChoice()) {
          if (extensionUrl != null && !isAbsolute(extensionUrl)) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), ei.getPath(), false, I18nConstants.EXTENSION_PROF_TYPE, profile.getVersionedUrl(), type, stype) && ok;
          } else if (!isAbstractType(type) && !"Extension".equals(profile.getType())) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), ei.getPath(), stype.equals(typeName), I18nConstants.EXTENSION_PROF_TYPE, profile.getVersionedUrl(), type, stype) && ok;                  
         }
        } else if (!isAbstractType(type)) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), ei.getPath(), stype.equals(typeName) || 
            (Utilities.existsInList(type, "string", "id") && Utilities.existsInList(stype, "string", "id")), // work around a r4 problem with id/string
            I18nConstants.EXTENSION_PROF_TYPE, profile.getVersionedUrl(), type, stype) && ok;
        } else if (!isResource(type)) {
          type = stype;
          typeName = type;
        } else {
          // this will be sorted out in contains ...
        }
      }

      // Excluding reference is a kludge to get around versioning issues
      if (checkDefn.getTypeList().get(0).hasProfile()) {
        for (CanonicalType p : checkDefn.getTypeList().get(0).getProfileList()) {
          if (p.hasValue()) {
            profiles.add(p.getValue());
          }
        }
      }
    } else if (checkDefn.getTypeList().size() == 1 && "*".equals(checkDefn.getTypeList().get(0).getWorkingCode())) {
      String prefix = tail(checkDefn.getPath());
      assert prefix.endsWith("[x]");
      type = ei.getName().substring(prefix.length() - 3);
      typeName = type;
      if (isPrimitiveType(type)) {
        type = Utilities.uncapitalize(type);
        typeName = type;
      }
      if (checkDefn.getTypeList().get(0).hasProfile()) {
        for (CanonicalType p : checkDefn.getTypeList().get(0).getProfileList()) {
          if (p.hasValue()) {
            profiles.add(p.getValue());
          }
        }
      }
    } else if (checkDefn.getTypeList().size() > 1 || isCDAChoice) {

      String prefix = tail(checkDefn.getPath());
      assert typesAreAllReference(checkDefn.getTypeList()) || isCDAChoice|| checkDefn.hasRepresentation(PropertyRepresentation.TYPEATTR) || prefix.endsWith("[x]") || isResourceAndTypes(checkDefn) : "Multiple Types allowed, but name is wrong @ "+checkDefn.getPath()+": "+checkDefn.typeSummaryVB();

      if (isCDAChoice) {
        type = ei.getElement().getExplicitType();
        typeName = type;
      } else if (checkDefn.hasRepresentation(PropertyRepresentation.TYPEATTR)) {
        type = ei.getElement().getType();
        typeName = type;
      } else if (ei.getElement().isResource()) {
        type = ei.getElement().fhirType();
        typeName = type;            
      } else {
        if (prefix.endsWith("[x]")) { // if it doesn't, that's an error in the definition, and no type will match
          prefix = prefix.substring(0, prefix.length() - 3);
        }
        for (TypeRefComponent t : checkDefn.getTypeList())
          if ((prefix + Utilities.capitalize(t.getWorkingCode())).equals(ei.getName())) {
            type = t.getWorkingCode();
            typeName = type;
            // all the profiles of the type: the content has to conform to one of them (as for an element with one type).
            // Reference used to be left out here, from when an STU3 definition had a type for each target, with a
            // profile each. The conversion from STU3 now makes those one type, as it is from R4 on
            for (CanonicalType tp : t.getProfileList()) {
              if (tp.hasValue()) {
                profiles.add(tp.getValue());
              }
            }
          }
      }
      if (type == null) {
        TypeRefComponent trc = checkDefn.getTypeList().get(0);
        // (an element that is only ever a reference. For a choice - value[x] - the name says what the type is, and a
        // name that is none of the types allowed is not a Reference just because that is the first of them)
        if (trc.getWorkingCode().equals("Reference") && !checkDefn.getPath().endsWith("[x]")) {
          type = "Reference";
          typeName = type;
        } else
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), stack.getLiteralPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_NOTYPE, ei.getName(), describeTypes(checkDefn.getTypeList())) && ok;
      }
    } else if (checkDefn.getContentReference() != null) {
      typeDefn = resolveNameReference(profile.getSnapshot(), checkDefn.getContentReference());
      
    } else if (checkDefn.getTypeList().size() == 1 && ("Element".equals(checkDefn.getTypeList().get(0).getWorkingCode()) || "BackboneElement".equals(checkDefn.getTypeList().get(0).getWorkingCode()))) {
      if (checkDefn.getTypeList().get(0).hasProfile() && checkDefn.getTypeList().get(0).getProfileList().get(0).hasValue()) {
        CanonicalType pu = checkDefn.getTypeList().get(0).getProfileList().get(0);
        if (pu.hasExtension(ExtensionDefinitions.EXT_PROFILE_ELEMENT))
          profiles.add(pu.getValue() + "#" + pu.getExtensionString(ExtensionDefinitions.EXT_PROFILE_ELEMENT));
        else
          profiles.add(pu.getValue());
      }
    }

    if (type != null) {
      if (type.startsWith("@")) {
        checkDefn = findElement(profile, type.substring(1));
        if (isSlice) {
          ei.setSlice(ei.getDefinition());
        } else {
          // ei.definition = ei.definition;            
        }
        type = null;
        typeName = type;
      }
    }
    NodeStack localStack = stack.push(ei.getElement(), "*".equals(ei.getDefinition().getBase().getMax()) && ei.getCount() == -1 ? 0 : ei.getCount(), checkDefn, type == null ? typeDefn : resolveType(valContext.getFrame(), type, checkDefn.getTypeList(), profile));

    log.debug("  check " + localStack.getLiteralPath()+" against "+ei.getDefinition().getId()+" in profile "+profile.getVersionedUrl()+valContext.getFrame().time());

    EnumSet<IValidationPolicyAdvisor.ElementValidationAction> actionSet = elementPolicy(valContext, localStack, profile, ei.getDefinition(), localStack.getLiteralPath());
    // the checks that are made when the content of the element is validated find the advice on the stack
    localStack.setElementPolicy(actionSet);
    
    String localStackLiteralPath = localStack.getLiteralPath();
    String eiPath = ei.getPath();
    if (!eiPath.equals(localStackLiteralPath)) {
      assert (eiPath.equals(localStackLiteralPath)) : "ei.path: " + ei.getPath() + "  -  localStack.getLiteralPath: " + localStackLiteralPath;
    }
    boolean thisIsCodeableConcept = false;
    String thisExtension = null;
    boolean checkDisplay = true;

    // SpecialElement special = ei.getElement().getSpecial();
    // this used to say
    //   if (special == SpecialElement.BUNDLE_ENTRY || special == SpecialElement.BUNDLE_OUTCOME || special == SpecialElement.BUNDLE_ISSUES || special == SpecialElement.PARAMETER) {
    //      ok = checkInvariants(valContext, errors, profile, typeDefn != null ? typeDefn : checkDefn, ei.getElement(), ei.getElement(), localStack, false) && ok;
    // but this isn't correct - when the invariant is on the element, the invariant is in the context of the resource that contains the element.
    // changed 18-Jul 2023 - see https://chat.fhir.org/#narrow/stream/179266-fhirpath/topic/FHIRPath.20.25resource.20variable
    if (actionSet.contains(IValidationPolicyAdvisor.ElementValidationAction.Invariants)) {
      ok = checkInvariants(valContext, errors, profile, typeDefn != null ? typeDefn : checkDefn, resource, ei.getElement(), localStack, false) && ok;
    }
    
    boolean checkBindings = actionSet.contains(IValidationPolicyAdvisor.ElementValidationAction.Bindings);
    boolean elementValidated = false;
    if (type != null) {
      if (isPrimitiveType(type)) {
        ok = checkPrimitive(valContext, errors, ei.getPath(), type, checkDefn, ei.getElement(), profile, localStack, stack, valContext.getRootResource()) && ok;
      } else {
        if (checkDefn.hasFixed() && actionSet.contains(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
          ok = checkFixedValue(valContext.getFrame(), errors, ei.getPath(), ei.getElement(), checkDefn.getFixed(), profile.getVersionedUrl(), checkDefn.getSliceName(), null, false, profile.getVersionedUrl()+"#"+definition.getId()) && ok;
        }
        if (checkDefn.hasPattern() && actionSet.contains(IValidationPolicyAdvisor.ElementValidationAction.Fixed)) {
          ok = checkFixedValue(valContext.getFrame(), errors, ei.getPath(), ei.getElement(), checkDefn.getPattern(), profile.getVersionedUrl(), checkDefn.getSliceName(), null, true, profile.getVersionedUrl()+"#"+definition.getId()) && ok;
        }
      }
      if (type.equals("Identifier")) {
        ok = checkIdentifier(valContext.getFrame(), errors, ei.getPath(), ei.getElement(), checkDefn) && ok;
      } else if (type.equals("Coding")) {
        if (checkBindings) {
          ok = checkCoding(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, inCodeableConcept, checkDisplayInContext, localStack) && ok;
        }
      } else if (Utilities.existsInList(type, QUANTITY_TYPES)) { // Quantity, and the types that specialize it
        ok = checkQuantity(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, type, localStack) && ok;
      } else if (type.equals("Attachment")) {
        ok = checkAttachment(valContext.getFrame(), errors, ei.getPath(), ei.getElement(), profile, checkDefn, inCodeableConcept, checkDisplayInContext, localStack) && ok;
      } else if (type.equals("CodeableConcept")) {
        if (checkBindings) {
          BooleanHolder bh = new BooleanHolder();
          checkDisplay = checkCodeableConcept(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, localStack, bh);
          ok = bh.ok() && ok;
        }
        thisIsCodeableConcept = true;
      } else if (type.equals("Narrative")) {
        ok = checkNarrative(valContext, errors, ei.getPath(), ei.getElement(), resource, profile, checkDefn, actualType, localStack, pct, mode) && ok;
      } else if (type.equals("Reference")) {
        ok = checkReference(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, actualType, localStack, pct, mode) && ok;
      } else if (type.equals("CodeableReference")) {
        ok = checkCodeableReference(valContext, errors, checkBindings, ei.getPath(), ei.getElement(), profile, checkDefn, actualType, localStack, pct, mode) && ok;
        // We only check extensions if we're not in a complex extension or if the element we're dealing with is not defined as part of that complex extension
      } else if (type.equals("Extension")) {
        Element eurl = ei.getElement().getNamedChild("url", false);
        ElementDefinition containerDefn = stack.getDefinition();
        if (containerDefn != null && containerDefn.hasRepresentation(PropertyRepresentation.XMLATTR)) {
          // ElementDefinition.representation: no extensions are allowed on an element represented as an XML attribute, in any serialization (Element.id, Extension.url).
          // This is reported for any extension, whether or not its url resolves, and the other checks go on as for any extension.
          // at the extension's own path, with a text that does not depend on which definition (base type or profile) was used, so that visiting the element twice reports it once
          rule(valContext.getFrame(), errors, "2026-12-25", IssueType.BUSINESSRULE, ei.line(), ei.col(), ei.getPath(), false, I18nConstants.EXTENSION_NOT_ALLOWED_ON_XML_ATTRIBUTE, eurl == null ? "" : eurl.primitiveValue());
          ok = false;
        }
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.getPath(), eurl != null, I18nConstants.EXTENSION_EXT_URL_NOTFOUND)) {
          String url = eurl.primitiveValue();
          thisExtension = url;
          if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.getPath(), !Utilities.noString(url), I18nConstants.EXTENSION_EXT_URL_NOTFOUND)) {
            if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.getPath(), (extensionUrl != null) || Utilities.isAbsoluteUrl(url), I18nConstants.EXTENSION_EXT_URL_ABSOLUTE)) {
              ok = checkExtension(valContext, errors, ei.getPath(), resource, element, ei.getElement(), checkDefn, profile, localStack, stack, extensionUrl, pct, mode) && ok;
            } else {
              ok = false;
            }
          } else {
            ok = false;
          }
        } else {
          ok = false;
        }
      } else if (type.equals("Resource") || isResource(type)) {
        ok = validateContains(valContext, errors, ei.getPath(), checkDefn, definition, resource, ei.getElement(),
          localStack, idStatusForEntry(element, ei), profile, pct, mode) && ok; // if
        elementValidated = true;
      } else if (Utilities.isAbsoluteUrl(type)) {
        StructureDefinition defn = context.fetchTypeDefinition(type);
        if (defn != null && defn.hasExtension(ExtensionDefinitions.EXT_BINDING_STYLE)) {
          String style = ExtensionUtilities.readStringExtension(defn, ExtensionDefinitions.EXT_BINDING_STYLE);
          if ("CDA".equals(style)) {
            if (!ei.getElement().hasChild("nullFlavor", false)) {
              if (!checkBindings) {
                // the policy advisor said not to check the bindings of this element
              } else if (cdaTypeIs(defn, "CS")) {
                ok = checkCDACodeSimple(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, localStack, defn) && ok;              
              } else if (cdaTypeIs(defn, "CV") || cdaTypeIs(defn, "PQ")) {
                ok = checkCDACoding(valContext, errors, ei.getPath(), cdaTypeIs(defn, "PQ"), ei.getElement(), profile, checkDefn, localStack, defn, inCodeableConcept, checkDisplayInContext) && ok;
              } else if (cdaTypeIs(defn, "CD") || cdaTypeIs(defn, "CE")) {
                ok = checkCDACodeableConcept(valContext, errors, ei.getPath(), ei.getElement(), profile, checkDefn, localStack, defn) && ok;
                thisIsCodeableConcept = true;
              }
            }
          }
        }
      }
    } else {
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), localStack.getLiteralPath(), checkDefn != null, I18nConstants.VALIDATION_VAL_CONTENT_UNKNOWN, ei.getName())) {
        ok = validateElement(valContext, errors, profile, checkDefn, null, null, resource, ei.getElement(), type, localStack, false, true, null, pct, mode) && ok;
      } else {
        ok = false;
      }
    }
    StructureDefinition p = null;
    String tail = null;
    if (profiles.isEmpty()) {
      if (type != null) {
        p = getProfileForType(valContext.getFrame(), type, checkDefn.getTypeList(), profile);

        // If dealing with a primitive type, then we need to check the current child against
        // the invariants (constraints) on the current element, because otherwise it only gets
        // checked against the primary type's invariants: LLoyd
        //if (p.getKind() == StructureDefinitionKind.PRIMITIVETYPE) {
        //  checkInvariants(valContext, errors, ei.path, profile, ei.definition, null, null, resource, ei.element);
        //}

        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), p != null, I18nConstants.VALIDATION_VAL_NOTYPE, type) && ok;
      }
    } else if (profiles.size() == 1) {
      String url = profiles.get(0);
      if (url.contains("#")) {
        tail = url.substring(url.indexOf("#") + 1);
        url = url.substring(0, url.indexOf("#"));
      }
      p = this.profileUtilities.findProfileStr(url, profile);
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), p != null, I18nConstants.VALIDATION_VAL_UNKNOWN_PROFILE, profiles.get(0)) && ok;
    } else {
      elementValidated = true;
      HashMap<String, List<ValidationMessage>> goodProfiles = new HashMap<String, List<ValidationMessage>>();
      HashMap<String, List<ValidationMessage>> badProfiles = new HashMap<String, List<ValidationMessage>>();
      for (String typeProfile : profiles) {
        String url = typeProfile;
        tail = null;
        if (url.contains("#")) {
          tail = url.substring(url.indexOf("#") + 1);
          url = url.substring(0, url.indexOf("#"));
        }
        p = this.profileUtilities.findProfileStr(typeProfile, profile);
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), p != null, I18nConstants.VALIDATION_VAL_UNKNOWN_PROFILE, typeProfile)
          && rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), p.getSnapshot().hasElement(), I18nConstants.VALIDATION_VAL_PROFILE_NOSNAPSHOT, typeProfile)) {
          List<ValidationMessage> profileErrors = new ArrayList<ValidationMessage>();
          validateElement(valContext, profileErrors, p, getElementByTail(p, tail), profile, checkDefn, resource, ei.getElement(), type, localStack, thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode); // we don't track ok here
          if (hasErrors(profileErrors))
            badProfiles.put(typeProfile, profileErrors);
          else
            goodProfiles.put(typeProfile, profileErrors);
        } else {
          ok = false;
        }
      }
      if (goodProfiles.size() == 1) {
        errors.addAll(goodProfiles.values().iterator().next());
      } else if (goodProfiles.size() == 0) {
        Collections.sort(profiles);
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_NOMATCH, CommaSeparatedStringBuilder.join(", ", profiles)) && ok;
        for (String m : badProfiles.keySet()) {
          p = this.profileUtilities.findProfileStr(m, profile);
          for (ValidationMessage message : badProfiles.get(m)) {
            message.setMessage(message.getMessage() + " (validating against " + p.getUrl() + (p.hasVersion() ? "|" + p.getVersion() : "") + " [" + p.getName() + "])");
            errors.add(message);
          }
        }
      } else {
        warningPlural(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, ei.line(), ei.col(), ei.getPath(), false, goodProfiles.size(), I18nConstants.VALIDATION_VAL_PROFILE_MULTIPLEMATCHES, ResourceUtilities.listStrings(goodProfiles.keySet(), true));
        for (String m : goodProfiles.keySet()) {
          p = this.profileUtilities.findProfileStr(m, profile);
          for (ValidationMessage message : goodProfiles.get(m)) {
            message.setMessage(message.getMessage() + " (validating against " + p.getUrl() + (p.hasVersion() ? "|" + p.getVersion() : "") + " [" + p.getName() + "])");
            errors.add(message);
          }
        }
      }
    }
    if (p != null) {
      if (!p.getSnapshot().hasElement()) {
        rule(valContext.getFrame(), errors, null, IssueType.INVALID, stack, false, I18nConstants.SNAPSHOT_IS_EMPTY, p.getVersionedUrl());
      } else {
        trackUsage(p, valContext, element);

        if (!elementValidated) {
          if (ei.getElement().getSpecial() == SpecialElement.BUNDLE_ENTRY || ei.getElement().getSpecial() == SpecialElement.BUNDLE_OUTCOME || ei.getElement().getSpecial() == SpecialElement.BUNDLE_ISSUES || ei.getElement().getSpecial() == SpecialElement.PARAMETER)
            ok = validateElement(valContext, errors, p, getElementByTail(p, tail), profile, checkDefn, ei.getElement(), ei.getElement(), type, localStack.resetIds(), thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode) && ok;
          else
            ok = validateElement(valContext, errors, p, getElementByTail(p, tail), profile, checkDefn, resource, ei.getElement(), type, localStack, thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode) && ok;
        }
        int index = profile.getSnapshot().getElementList().indexOf(checkDefn);
        if (index < profile.getSnapshot().getElementList().size() - 1) {
          String nextPath = profile.getSnapshot().getElementList().get(index + 1).getPath();
          if (!nextPath.equals(checkDefn.getPath()) && nextPath.startsWith(checkDefn.getPath())) {
            if (ei.getElement().getSpecial() == SpecialElement.BUNDLE_ENTRY || ei.getElement().getSpecial() == SpecialElement.BUNDLE_OUTCOME || ei.getElement().getSpecial() == SpecialElement.BUNDLE_ISSUES || ei.getElement().getSpecial() == SpecialElement.PARAMETER) {
              ok = validateElement(valContext.forEntry(ei.getElement(), null), errors, profile, checkDefn, null, null, ei.getElement(), ei.getElement(), type, localStack, thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode) && ok;
            } else if (ei.getElement().getSpecial() == SpecialElement.CONTAINED) {
              ok = validateElement(valContext.forContained(ei.getElement()), errors, profile, checkDefn, null, null, ei.getElement(), ei.getElement(), type, localStack, thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode) && ok;
            } else {
              ok = validateElement(valContext, errors, profile, checkDefn, null, null, resource, ei.getElement(), type, localStack, thisIsCodeableConcept, checkDisplay, thisExtension, pct, mode) && ok;
            }
          }
        }
      }
    }
    vi.setValid(ok);
    return ok;
  }

  private boolean cdaTypeIs(StructureDefinition defn, String type) {
    return ("http://hl7.org/cda/stds/core/StructureDefinition/"+type).equals(defn.getUrl());
  }

  private boolean checkCDACoding(ValidationContext valContext, List<ValidationMessage> errors, String path, boolean isPQ, Element element, StructureDefinition profile, ElementDefinition checkDefn, NodeStack stack, StructureDefinition defn, boolean inCodeableConcept, boolean checkDisplay) {
    boolean ok = true;
    String system = null;
    String code = element.getNamedChildValue(isPQ ? "unit" : "code", false);
    String oid = isPQ ? "2.16.840.1.113883.6.8" : element.getNamedChildValue("codeSystem", false);
    if (oid != null) {
      if (hint(valContext.getFrame(), errors, "2025-09-28", IssueType.CODEINVALID, element.line(), element.col(), path, context.oidServices() != null, I18nConstants.TERMINOLOGY_TX_NO_OID_SERVICES, oid)) {
        IOIDServices.OIDSummary urls = context.oidServices().urlsForOid(oid, "CodeSystem");
        system = "urn:oid:" + oid;
        if (urls.urlCount() == 1) {
          system = urls.getUrl();
        } else if (urls.urlCount() == 0) {
          warning(valContext.getFrame(), errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_UNKNOWN_OID, oid);
        } else {
          String prefUrl = urls.chooseBestUrl();
          if (prefUrl == null) {
            rule(valContext.getFrame(), errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_OID_MULTIPLE_MATCHES, oid, urls.describe());
            ok = false;
          } else {
            system = prefUrl;
            warning(valContext.getFrame(), errors, "2023-10-11", IssueType.CODEINVALID, element.line(), element.col(), path, false, I18nConstants.TERMINOLOGY_TX_OID_MULTIPLE_MATCHES_CHOSEN, oid, prefUrl, urls.describe());
          }
        }
      }
    } else {
      warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.CODEINVALID, element.line(), element.col(), path, code == null, I18nConstants.TERMINOLOGY_TX_SYSTEM_NO_CODE);      
    }
    
    String version = element.getNamedChildValue("codeSystemVersion", false);
    String display = element.getNamedChildValue("displayName", false);
    return checkCodedElement(valContext, errors, path, element, profile, checkDefn, inCodeableConcept, checkDisplay, stack, code, system, version, display) && ok;
  }

  private boolean checkCDACodeSimple(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element, StructureDefinition profile, ElementDefinition checkDefn, NodeStack stack, StructureDefinition defn) {
    if (element.hasChild("code", false)) {
      return checkPrimitiveBinding(valContext, errors, path, "code", checkDefn, element.getNamedChild("code", false), profile, stack);
    } else {
      return false;
    }
  }

  private boolean isAbstractType(String type) {
    StructureDefinition sd = context.fetchTypeDefinition(type);
    return sd != null && sd.getAbstract();
  }

  private boolean isResourceAndTypes(ElementDefinition ed) {
    if (!RESOURCE_X_POINTS.contains(ed.getBase().getPath())) {
      return false;
    }
    for (TypeRefComponent tr : ed.getTypeList()) {
      if (!isResource(tr.getCode())) {
        return false;
      }
    }
    return true;
  }

  private boolean isResource(String type) {
    StructureDefinition sd = context.fetchTypeDefinition(type);
    return sd != null && sd.getKind().equals(StructureDefinitionKind.RESOURCE);
  }

  private void trackUsage(StructureDefinition profile, ValidationContext valContext, Element element) {
    if (tracker != null) {
      tracker.recordProfileUsage(profile, valContext.getAppContext(), element);
    }
  }

  private boolean hasMapping(String url, StructureDefinition defn, ElementDefinition elem) {
    String id = null;
    for (StructureDefinitionMappingComponent m : defn.getMappingList()) {
      if (url.equals(m.getUri())) {
        id = m.getIdentity();
        break;
      }
    }
    if (id != null) {
      for (ElementDefinitionMappingComponent m : elem.getMappingList()) {
        if (id.equals(m.getIdentity())) {
          return true;
        }
      }

    }
    return false;
  }

  private List<String> getMapping(String url, StructureDefinition defn, ElementDefinition elem) {
    List<String> res = new ArrayList<>();
    String id = null;
    for (StructureDefinitionMappingComponent m : defn.getMappingList()) {
      if (url.equals(m.getUri())) {
        id = m.getIdentity();
        break;
      }
    }
    if (id != null) {
      for (ElementDefinitionMappingComponent m : elem.getMappingList()) {
        if (id.equals(m.getIdentity())) {
          res.add(m.getMap());
        }
      }
    }
    return res;
  }

  /**
   * Note, for the hint about elements that aren't must-support (see checkElementUsage, which runs once everything
   * has been validated), what this profile says about the element. Only called when that hint is wanted
   */
  private void checkMustSupport(ValidationFrame frame, StructureDefinition profile, ElementInfo ei) {
    // whether the profile uses must-support at all is a fact about the profile, so it's kept with it
    String usesMustSupport = profile.getUserString(UserDataNames.validator_uses_must_support);
    if (usesMustSupport == null) {
      usesMustSupport = "N";
      for (ElementDefinition pe : profile.getSnapshot().getElementList()) {
        if (pe.getMustSupport()) {
          usesMustSupport = "Y";
          break;
        }
      }
      profile.setUserData(UserDataNames.validator_uses_must_support, usesMustSupport);
    }
    // the rules on a slicer (including must-support) apply to all its slices, but they're not repeated in the slices
    boolean mustSupport = ei.getDefinition().getMustSupport() || (ei.getSlice() != null && ei.getSlice().getMustSupport());
    if (mustSupport) {
      frame.getMustSupportElements().add(ei.getElement());
    } else if (!usesMustSupport.equals("Y") && !frame.getMustSupportElements().contains(ei.getElement())) {
      frame.getMustSupportNotUsedElements().add(ei.getElement());
    }
    if (ei.getDefinition().hasFixed() || ei.getDefinition().hasPattern()) {
      frame.getFixedValueElements().add(ei.getElement());
    }
  }

  /** whether the policy advisor wants the cardinality of a child element checked. It is only asked if there is a problem to report */
  private boolean checksCardinality(ValidationContext valContext, StructureDefinition profile, ElementDefinition ed, NodeStack stack) {
    String name = ed.getPath().contains(".") ? ed.getPath().substring(ed.getPath().lastIndexOf(".") + 1) : ed.getPath();
    return elementPolicy(valContext, stack, profile, ed, stack.getLiteralPath() + "." + name).contains(IValidationPolicyAdvisor.ElementValidationAction.Cardinality);
  }

  /** whether the policy advisor wants a resource validated against its type (it is only asked when the resource itself is being validated) */
  public boolean checksBaseType(ValidationContext valContext, Element resource, NodeStack stack, ValidationMode mode) {
    StructureDefinition type = resource.getProperty().getStructure();
    if (type == null || mode.getReason() != ValidationInformation.ValidationReason.Validation) {
      return true;
    }
    return policyAdvisor.policyForResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), getResourceSpecialization(type), stack.getLiteralPath())
        .contains(IValidationPolicyAdvisor.ResourceValidationAction.BaseType);
  }

  /**
   * What the policy advisor wants checked for an element. It isn't asked in a test that an expression asked for
   * (conformsTo()): that checks everything the profile says
   */
  private EnumSet<IValidationPolicyAdvisor.ElementValidationAction> elementPolicy(ValidationContext valContext, NodeStack stack, StructureDefinition profile, ElementDefinition ed, String path) {
    if (stack.isNoAdvice()) {
      return EnumSet.allOf(IValidationPolicyAdvisor.ElementValidationAction.class);
    }
    return policyAdvisor.policyForElement(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), profile, ed, path);
  }

  private boolean checkCardinalities(ValidationContext valContext, ValidationFrame frame, List<ValidationMessage> errors, StructureDefinition profile, Element element, NodeStack stack,
      SourcedChildDefinitions childDefinitions, List<ElementInfo> children, List<String> problematicPaths) throws DefinitionException, TimeoutException {

    frame.getTimeTracker().checkValidationTimeoutExceeded();

    boolean ok = true;
    // 3. report any definitions that have a cardinality problem
    for (ElementDefinition ed : childDefinitions.getList()) {
      if (isDefaultSlice(ed) && !isClosedSlicing(slicerOf(childDefinitions.getList(), ed))) {
        continue; // a default slice is only allowed when the slicing is closed. Anywhere else, it is ignored
      }
      if (!ed.hasRepresentation(PropertyRepresentation.XHTML) && !ed.hasRepresentation(PropertyRepresentation.XMLTEXT)) { // xhtml.value is XMLText in <R3
        int count = 0;
        List<ElementDefinition> slices = null;
        if (ed.hasSlicing() && !ed.hasSliceName()) {
          slices = profileUtilities.getSliceList(profile, ed);
        }
        for (ElementInfo ei : children) {
          if (ei.getDefinition() == ed || idsMatch(ei.getDefinition(), ed)) {
            count++;
          } else if (isResliceOf(ei.getDefinition(), ed)) {
            count++; // an element in a reslice (phone/work) is in the slice that is resliced (phone) too
          } else if (slices != null) {
            for (ElementDefinition sed : slices) {
              if (ei.getDefinition() == sed || idsMatch(ei.getDefinition(), sed)) {
                count++;
                break;
              }
            }
          }
        }
        if (ed.hasMinElement() && ed.getMinElement().hasValue() && ed.getMin() > 0) { // (min with no value: getMin() would fail)
          if (problematicPaths.contains(ed.getPath()))
            hintPlural(frame, errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, element.line(), element.col(), stack.getLiteralPath(), count >= ed.getMin(), count, I18nConstants.VALIDATION_VAL_PROFILE_NOCHECKMIN, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), Integer.toString(ed.getMin()));
          else {
            if (count < ed.getMin() && checksCardinality(valContext, profile, ed, stack)) {
              if (isObservationMagicValue(profile, ed)) {                
                ok = rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_MINIMUM_MAGIC, ed.getSliceName(), getFixedLOINCCode(ed, profile), profile.getVersionedUrl()) && ok;
              } else if (!ed.hasSliceName()) {
                ok = rulePlural(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), false, count, I18nConstants.VALIDATION_VAL_PROFILE_MINIMUM, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), ed.getMin()) && ok;
              } else if (ed.isProfiledExtension()) {
                String url = ed.getTypeFirstRep().getProfileList().get(0).getValue();
                StructureDefinition sd = profileUtilities.findProfile(ed.getTypeFirstRep().getProfileList().get(0), profile);
                if (sd != null) {
                  ElementDefinition eu = sd.getSnapshot().getElementByPath("Extension.url");
                  if (eu != null && eu.hasFixed() && eu.getFixed().primitiveValue() != null) {
                    url = eu.getFixed().primitiveValue();
                  } else if (sd.getUrl() != null) {
                    url = sd.getUrl();
                  }
                }
                ok = rulePlural(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), false, ed.getMin(), I18nConstants.VALIDATION_VAL_PROFILE_MINIMUM_SLICE_EXT, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), count, url) && ok;
              } else {
                ok = rulePlural(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), false, ed.getMin(), I18nConstants.VALIDATION_VAL_PROFILE_MINIMUM_SLICE, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), count) && ok;
              }
            }
          }
        }
        if (ed.getMax() != null && !ed.getMax().equals("*")) {
          if (problematicPaths.contains(ed.getPath())) {
            hintPlural(frame, errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, element.line(), element.col(), stack.getLiteralPath(), count <= Integer.parseInt(ed.getMax()), count, I18nConstants.VALIDATION_VAL_PROFILE_NOCHECKMAX, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), ed.getMax());
          } else if (count > Integer.parseInt(ed.getMax()) && checksCardinality(valContext, profile, ed, stack)) {
            ok = rulePlural(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), stack.getLiteralPath(), false, count, I18nConstants.VALIDATION_VAL_PROFILE_MAXIMUM, profile.getVersionedUrl(), ed.getPath(), ed.getId(), ed.getSliceName(),ed.getLabel(), stack.getLiteralPath(), ed.getMax(), Integer.toString(count)) && ok;
          }
        }
      }
    }
    return ok;
  }

  private boolean idsMatch(ElementDefinition ed1, ElementDefinition ed2) {
    return ed1 != null && ed2 != null && ed1.hasId() && ed2.hasId() && ed1.getId().equals(ed2.getId());
  }

  private String getFixedLOINCCode(ElementDefinition ed, StructureDefinition profile) {
    if (ed.hasFixedCoding() && "http://loinc.org".equals(ed.getFixedCoding().getSystem())) {
      return ed.getFixedCoding().getCode();      
    }
    SourcedChildDefinitions children = profileUtilities.getChildMap(profile, ed, true);
    if (children != null) {
      for (ElementDefinition t : children.getList()) {
        if (t.getPath().endsWith(".code") && t.hasFixed()) {
          return t.getFixed().primitiveValue();
        }
      }
    }
    return "??";
  }

  private boolean isObservationMagicValue(StructureDefinition profile, ElementDefinition ed) {
    if (profile.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/") && ed.hasSliceName() && ed.getPath().equals("Observation.code.coding")) {
      return true;
    }
    return false;
  }

  private List<String> assignChildren(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile, Element element, Element resource,
    NodeStack stack, SourcedChildDefinitions childDefinitions, List<ElementInfo> children, BooleanHolder bh, SliceTrial sliceTrial) throws DefinitionException {
    // 2. assign children to a definition
    // for each definition, for each child, check whether it belongs in the slice
    ElementDefinition slicer = null;
    List<ElementDefinition> slicerSlices = null;
    
    List<String> problematicPaths = new ArrayList<String>();
    if ("named-elements".equals(element.getProperty().getExtensionStyle())) {
      // there's no children to iterate. Instead we iterate the elements, checking that they're ok
      // there must be a child - and only one - with 
      ElementDefinition ed = null;
      for (ElementDefinition t : childDefinitions.getList()) {
        if ("named-elements".equals(t.getExtensionString(ExtensionDefinitions.EXT_EXTENSION_STYLE_NEW, ExtensionDefinitions.EXT_EXTENSION_STYLE_DEPRECATED))) {
          ed = t;
        }
      }
      if (ed == null) {
        bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, stack, false, I18nConstants.VALIDATION_VAL_NAMED_EXTENSIONS_NOT_FOUND, childDefinitions.getSource().getVersionedUrl()));        
      } else {
        for (ElementInfo ei : children) {
          Set<String> contexts = new HashSet<>();
          if (!namedExtensionTypeIsOk(ei.getElement().getProperty(), ed)) {
            bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, stack, false, I18nConstants.VALIDATION_VAL_NAMED_EXTENSIONS_BAD_TYPE, 
                childDefinitions.getSource().getVersionedUrl(), ed.getPath(), ed.typeSummary(), ei.getElement().getProperty().getStructure().getType()));                    
          } else if (!namedExtensionContextIsOk(errors, stack, ei.getElement().getProperty(), profile, stack.getLogicalPaths(), contexts)) {
            bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, stack, false, I18nConstants.VALIDATION_VAL_NAMED_EXTENSIONS_BAD_CONTEXT, 
                ei.getElement().getProperty().getStructure().getVersionedUrl(), ed.getPath(), CommaSeparatedStringBuilder.join(",", Utilities.sorted(contexts)),
                CommaSeparatedStringBuilder.join(",", Utilities.sorted(stack.getLogicalPaths()))));                    
          } else {
            if (ei.getElement().getProperty().getStructure().getContextList().isEmpty()) {
              warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, stack, false, I18nConstants.VALIDATION_VAL_NAMED_EXTENSIONS_NO_CONTEXT, ei.getElement().getProperty().getStructure().getVersionedUrl());
            }
            ei.setDefinition(ei.getElement().getProperty().getStructure(), ei.getElement().getProperty().getDefinition());
            // the named extension is validated against its own definition: that's a use of it (the IG publisher counts examples so)
            trackUsage(ei.getElement().getProperty().getStructure(), valContext, ei.getElement());
          }
        }
      }        
    } else {
      boolean unsupportedSlicing = false;
      String slicingPath = null;
      int sliceOffset = 0;
      for (int i = 0; i < childDefinitions.getList().size(); i++) {
        ElementDefinition ed = childDefinitions.getList().get(i);
        boolean childUnsupportedSlicing = false;
        boolean process = true;
        if (ed.hasSlicing() && !ed.getSlicing().getOrdered()) {
          slicingPath = ed.getPath();
        } else if (slicingPath != null && ed.getPath().equals(slicingPath)) {
          ; // nothing
        } else if (slicingPath != null && !ed.getPath().startsWith(slicingPath)) {
          slicingPath = null;
        }
        // where are we with slicing. A slice that has a slicing is resliced: the slicing is for its reslices (see matchSlice), and it is still a slice of the slicer
        if (ed.hasSlicing() && !ed.hasSliceName()) {
          if (slicer != null && slicer.getPath().equals(ed.getPath())) {
            String errorContext = "profile " + profile.getVersionedUrl();
            if (resource.hasChild(ID, false) && !resource.getChildValue(ID).isEmpty()) {
              errorContext += "; instance " + resource.getChildValue("id");
            }
            throw new DefinitionException(context.formatMessage(I18nConstants.SLICE_ENCOUNTERED_MIDWAY_THROUGH_SET_PATH___ID___, slicer.getPath(), slicer.getId(), errorContext));
          }
          slicer = ed;
          process = false;
          sliceOffset = i;
          slicerSlices = new ArrayList<>();
          for (int j = i+1; j < childDefinitions.getList().size(); j++) {
            if (ed.getPath().equals(childDefinitions.getList().get(j).getPath())) {
              slicerSlices.add(childDefinitions.getList().get(j));
            }
          }
        } else if (slicer != null && !slicer.getPath().equals(ed.getPath())) {
          slicer = null;
          slicerSlices = null;
        }

        for (ElementInfo ei : children) {
          if (ei.getSliceInfo() == null) {
            ei.setSliceInfo(new ArrayList<>());
          }
          unsupportedSlicing = matchSlice(valContext, errors, ei.getSliceInfo(), profile, stack, slicer, slicerSlices, unsupportedSlicing, problematicPaths, sliceOffset, i, childDefinitions.getSource(), ed, childUnsupportedSlicing, ei, bh, sliceTrial);
        }
      }
      if (!unsupportedSlicing) {
        for (ElementInfo ei : children) {
          assignDefaultSlice(childDefinitions, ei);
        }
      }
      int last = -1;
      ElementInfo lastei = null;
      int lastSlice = -1;
      for (ElementInfo ei : children) {
        String sliceInfo = "";
        if (slicer != null) {
          sliceInfo = " (slice: " + slicer.getPath() + ")";
        }
        if (!unsupportedSlicing) {
          if (ei.isAdditionalSlice() && ei.getDefinition() != null) {
            // openAtEnd requires that the slicing is ordered. If it isn't, that is an error in the profile, which is reported when the
            // profile is validated (SD_SLICING_OPENATEND_NOT_ORDERED), and for content, the slicing is treated as open 
            if (ei.getDefinition().getSlicing().getRules() == ElementDefinition.SlicingRules.OPEN ||
                ei.getDefinition().getSlicing().getRules() == ElementDefinition.SlicingRules.OPENATEND && (!ei.getDefinition().getSlicing().getOrdered() || isAfterTheSlices(children, ei))) {
              if (!ignoreSlicingHint(ei.getDefinition(), profile) && !isGenericExtensionInExtensionDefinition(valContext.getFrame(), ei, profile)) { 
                slicingHint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, ei.line(), ei.col(), ei.getPath(), false, isProfile(slicer) || isCritical(ei.getSliceInfo()), 
                    context.formatMessage(I18nConstants.THIS_ELEMENT_DOES_NOT_MATCH_ANY_KNOWN_SLICE_,
                        profile == null ? "" : "defined in the profile " + profile.getVersionedUrl()),
                    context.formatMessage(I18nConstants.THIS_ELEMENT_DOES_NOT_MATCH_ANY_KNOWN_SLICE_, profile == null ? "" : context.formatMessage(I18nConstants.DEFINED_IN_THE_PROFILE) + " "+profile.getVersionedUrl()) + errorSummaryForSlicingAsHtml(ei.getSliceInfo()),
                    ei.getSliceInfo(), I18nConstants.THIS_ELEMENT_DOES_NOT_MATCH_ANY_KNOWN_SLICE_);
              }
            } else if (ei.getDefinition().getSlicing().getRules() == ElementDefinition.SlicingRules.OPENATEND) {
              // content that is in no slice is only allowed at the end, and something that is in a slice comes after this
              bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.line(), ei.col(), ei.getPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_NOTSLICE_ATEND, 
                  (profile == null ? "" : "defined in the profile " + profile.getVersionedUrl()), errorSummaryForSlicing(ei.getSliceInfo())));
            } else if (ei.getDefinition().getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED) {
              bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.line(), ei.col(), ei.getPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_NOTSLICE, (profile == null ? "" : "defined in the profile " + profile.getVersionedUrl()), errorSummaryForSlicing(ei.getSliceInfo())));
            }
          } else {
            // Don't raise this if we're in an abstract profile, like Resource
            if (!childDefinitions.getSource().getAbstract()) {
              bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTSUPPORTED, ei.line(), ei.col(), ei.getPath(), (ei.getDefinition() != null), I18nConstants.VALIDATION_VAL_PROFILE_NOTALLOWED, profile.getVersionedUrl()));
            }
          }
        }
        // an element in a slice that is resliced, where the reslicing is closed, has to be in one of the reslices. A slice that has
        // a slicing and no reslices isn't resliced: the slicing has no effect, whatever its rules are
        if (!unsupportedSlicing && ei.getDefinition() != null && ei.getDefinition().hasSliceName() && ei.getDefinition().hasSlicing() 
            && ei.getDefinition().getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED && !reslicesOf(childDefinitions.getList(), ei.getDefinition()).isEmpty()) {
          bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.line(), ei.col(), ei.getPath(), false, I18nConstants.VALIDATION_VAL_PROFILE_NOTRESLICE, 
              ei.getDefinition().getSliceName(), profile.getVersionedUrl(), errorSummaryForSlicing(ei.getSliceInfo())));
        }
        // TODO: Should get the order of elements correct when parsing elements that are XML attributes vs. elements
        boolean isXmlAttr = false;
        if (ei.getDefinition() != null) {
          for (Enumeration<PropertyRepresentation> r : ei.getDefinition().getRepresentationList()) {
            if (r.getValue() == PropertyRepresentation.XMLATTR) {
              isXmlAttr = true;
              break;
            }
          }
        }

        if (!ExtensionUtilities.readBoolExtension(profile, "http://hl7.org/fhir/StructureDefinition/structuredefinition-xml-no-order", "http://hl7.org/fhir/tools/StructureDefinition/xml-no-order")) {
          boolean bok = (ei.getDefinition() == null) || (ei.getIndex() >= last) || isXmlAttr || ei.getElement().isIgnorePropertyOrder();
          bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.line(), ei.col(), ei.getPath(), bok, I18nConstants.VALIDATION_VAL_PROFILE_OUTOFORDER, profile.getVersionedUrl(), ei.getName(), lastei == null ? "(null)" : lastei.getName()));
        }
        if (ei.getSlice() != null && ei.getIndex() == last && ei.getSlice().getSlicing().getOrdered()) {
          bh.see(rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, ei.line(), ei.col(), ei.getPath(), (ei.getDefinition() == null) || (ei.getSliceindex() >= lastSlice) || isXmlAttr, I18nConstants.VALIDATION_VAL_PROFILE_SLICEORDER, profile.getVersionedUrl(), ei.getName()));
        }
        int previous = last;
        if (ei.getDefinition() == null || !isXmlAttr) {
          last = ei.getIndex();
          lastei = ei;
        }
        if (ei.getSlice() != null) {
          lastSlice = ei.getSliceindex();
        } else if (ei.getIndex() != previous) {
          lastSlice = -1;
        } // else it is content of the same slicing that is in no slice: the slices after it still have to follow the slices before it
      }
    }
    return problematicPaths;
  }


  private boolean namedExtensionContextIsOk(List<ValidationMessage> errors, NodeStack stack, org.hl7.fhir.services.elementmodel.Property property, StructureDefinition ctxtProfile, Set<String> logicalPaths, Set<String> contexts) {
    StructureDefinition sd = property.getStructure();
    if (!sd.hasContext()) {
      return true;
    }
    for (StructureDefinitionContextComponent ctxt : sd.getContextList()) {
      switch (ctxt.getType()) {
      case ELEMENT:
        String exp = ctxt.getExpression();
        if (exp.contains("#")) {
          String u = exp.substring(0, exp.indexOf("#"));
          if (!u.equals(ctxtProfile.getUrl())) {
            break;
          }
          exp = exp.substring(exp.indexOf("#")+1);
        }
        contexts.add("element:"+exp);
        for (String lp : logicalPaths) {
          if (lp.equals(exp)) { // (the path, without the profile that it is in)
            return true;
          }
        }
        break;
      case EXTENSION:
        contexts.add("extension:"+ctxt.getExpression());
        break;
      case FHIRPATH:
        contexts.add("fhirpath:"+ctxt.getExpression());
        break;
      default:
        contexts.add("?:"+ctxt.getExpression());
        break;      
      }
    }      
    return false;
  }

  private boolean namedExtensionTypeIsOk(org.hl7.fhir.services.elementmodel.Property property, ElementDefinition ed) {
    StructureDefinition sd = property.getStructure();
    while (sd != null) {
      for (TypeRefComponent tr : ed.getTypeList()) {
        if (typesMatch(tr, sd)) {
          return true; 
        }
      }
      sd =profileUtilities.findProfile(sd.getBaseDefinitionElement(), sd);
    }   
    // special case: Base
    for (TypeRefComponent tr : ed.getTypeList()) {
      if (Utilities.existsInList(tr.getWorkingCode(), "Base", "http://hl7.org/fhir/StructureDefinition/Base")) {
        return true; 
      }
    }
    return false;
  }

  private boolean typesMatch(TypeRefComponent tr, StructureDefinition sd) {
    return Utilities.existsInList(tr.getWorkingCode(), sd.getUrl(), sd.getVersionedUrl());
  }

  private boolean ignoreSlicingHint(ElementDefinition definition, StructureDefinition profile) {
    if (profile != null && profile.getUrl().startsWith("http://hl7.org/fhir/StructureDefinition/") && "Observation.code.coding".equals(definition.getPath())) {
      return true;
    }
    return false;
  }

  /**
   * An extension that is allowed anywhere (context Element or Extension) can appear inside a complex
   * extension without being one of its named slices. When we're validating against the extension
   * definition itself (not a profile on it), it isn't useful to tell the user it doesn't match a slice:
   * whether the extension is allowed there is checked separately, when the extension itself is validated.
   */
  private boolean isGenericExtensionInExtensionDefinition(ValidationFrame frame, ElementInfo ei, StructureDefinition profile) {
    if (profile == null || !"Extension".equals(profile.getType()) || profile.getDerivation() != TypeDerivationRule.CONSTRAINT
        || !"http://hl7.org/fhir/StructureDefinition/Extension".equals(profile.getBaseDefinitionNoVersion())) {
      return false;
    }
    Element e = ei.getElement();
    if (e == null || !"Extension".equals(e.fhirType())) {
      return false;
    }
    String url = e.getNamedChildValue("url", false);
    if (url == null || !Utilities.isAbsoluteUrl(url)) {
      return false;
    }
    String u = url.contains("|") ? url.substring(0, url.indexOf("|")) : url;
    StructureDefinition ex = getExtensionDefinition(frame, profile, u);
    if (ex == null) {
      return false;
    }
    for (StructureDefinitionContextComponent ctxt : ex.getContextList()) {
      if (ctxt.getType() == ExtensionContextType.ELEMENT && ctxt.hasExpression()) {
        String en = ctxt.getExpression();
        if (en.contains("#")) {
          en = en.substring(en.indexOf("#")+1);
        }
        if (Utilities.existsInList(en, "Element", "Extension")) {
          return true;
        }
      }
    }
    return false;
  }

  private List<ElementInfo> listChildren(Element element, NodeStack stack) {
    // 1. List the children, and remember their exact path (convenience)
    List<ElementInfo> children = new ArrayList<ElementInfo>();
    ChildIterator iter = new ChildIterator(this, stack.getLiteralPath(), element);
    while (iter.next()) {
      children.add(new ElementInfo(iter.name(), iter.element(), iter.path(), iter.count()));
    }
    return children;
  }

  private boolean checkInvariants(ValidationContext valContext, List<ValidationMessage> errors, StructureDefinition profile, ElementDefinition definition, Element resource, Element element, NodeStack stack, boolean onlyNonInherited) throws FHIRException {
    return checkInvariants(valContext, errors, stack.getLiteralPath(), profile, definition, null, null, resource, element, onlyNonInherited, !stack.isNoAdvice());
  }

  private boolean matchSlice(ValidationContext valContext, List<ValidationMessage> errors, List<ValidationMessage> sliceInfo, StructureDefinition profile, NodeStack stack,
    ElementDefinition slicer, List<ElementDefinition> slicerSlices, boolean unsupportedSlicing, List<String> problematicPaths, int sliceOffset, int i, StructureDefinition sd, ElementDefinition elementDefinition,
    boolean childUnsupportedSlicing, ElementInfo elementInfo, BooleanHolder bh, SliceTrial sliceTrial) {
    boolean match = false;
    if (slicer == null || slicer == elementDefinition) {
      String elementDefinitionName;
      // (both the extension and the older one that it replaced, as the parser reads both: see Property.getJsonName())
      if (elementDefinition.hasExtension(ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED))
        elementDefinitionName = ExtensionUtilities.readStringExtension(elementDefinition, ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED);
      else
        elementDefinitionName = tail(elementDefinition.getPath());
      match = nameMatches(elementInfo.getName(), elementDefinitionName, elementDefinition);
    } else {
      // the default slice has no values for the discriminators, and nothing is matched to it: see assignDefaultSlice 
      if (!isDefaultSlice(elementDefinition) && nameMatches(elementInfo.getName(), tail(elementDefinition.getPath()), elementDefinition))
        try {
          ElementDefinition resliced = reslicedSlice(slicerSlices, elementDefinition);
          if (resliced == null) {
            match = sliceMatches(valContext, elementInfo.getElement(), elementInfo.getPath(), slicer, slicerSlices, elementDefinition, profile, errors, sliceInfo, stack, profile, sliceTrial, elementInfo);
          } else {
            // a reslice (phone/work) of a slice that says how it is resliced: the element has to be in that slice (phone), which was
            // decided by the discriminators of its slicer, and then it's matched by the discriminators of that slice 
            match = isInSlice(elementInfo.getDefinition(), resliced) && 
                sliceMatches(valContext, elementInfo.getElement(), elementInfo.getPath(), resliced, reslicesOf(slicerSlices, resliced), elementDefinition, profile, errors, sliceInfo, stack, profile, sliceTrial, elementInfo);
          }
          if (match) {
            elementInfo.setSlice(slicer);

            // Since a defined slice was found, this is not an additional (undefined) slice.
            elementInfo.setAdditionalSlice(false);
          } else if (elementInfo.getSlice() == null) {
            // if the specified slice is undefined, keep track of the fact this is an additional (undefined) slice, but only if a slice wasn't found previously
            elementInfo.setAdditionalSlice(true);
          }
        } catch (FHIRException e) {
          rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.PROCESSING, elementInfo.line(), elementInfo.col(), elementInfo.getPath(), false,  I18nConstants.SLICING_CANNOT_BE_EVALUATED, e.getMessage());
          bh.fail();
          unsupportedSlicing = true;
          childUnsupportedSlicing = true;
        }
    }
    if (match) {
      boolean update = true;
      boolean isOk = elementInfo.getDefinition() == null || elementInfo.getDefinition() == slicer || (elementInfo.getDefinition().getPath().endsWith("[x]") && elementDefinition.getPath().startsWith(elementInfo.getDefinition().getPath().replace("[x]", "")));
      if (!isOk) {
        // is this a subslice? then we put it in as a replacement
        String existingName = elementInfo.getDefinition() == null || !elementInfo.getDefinition().hasSliceName() ? null : elementInfo.getDefinition().getSliceName();
        String matchingName = elementDefinition.hasSliceName() ? elementDefinition.getSliceName() : null;
        if (existingName != null && matchingName != null) {
          // the rules of the slice that is resliced still apply to the element (see checkChild)
          if (matchingName.startsWith(existingName+"/")) {
            isOk = true;
            elementInfo.getReslicedSlices().add(elementInfo.getDefinition());
          } else if (existingName.startsWith(matchingName+"/")) {
            update = false;
            isOk = true;
            elementInfo.getReslicedSlices().add(elementDefinition);
          }
        }
      }
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, elementInfo.line(), elementInfo.col(), elementInfo.getPath(), isOk, I18nConstants.VALIDATION_VAL_PROFILE_MATCHMULTIPLE, profile.getVersionedUrl(), (elementInfo.getDefinition() == null || !elementInfo.getDefinition().hasSliceName() ? "" : elementInfo.getDefinition().getSliceName()), (elementDefinition.hasSliceName() ? elementDefinition.getSliceName() : ""))) {
        if (update) {
          elementInfo.setDefinition(sd, elementDefinition);
          if (elementInfo.getSlice() == null) {
            elementInfo.setIndex(i);
          } else {
            elementInfo.setIndex(sliceOffset);
            elementInfo.setSliceindex(i - (sliceOffset + 1));
          }
        }
      } else {
        bh.fail();
      }
    } else if (childUnsupportedSlicing) {
      problematicPaths.add(elementDefinition.getPath());
    }
    return unsupportedSlicing;
  }

  /**
   * for content that is in no slice, where the slicing is openAtEnd: true if nothing after it is in a slice of that
   * slicing. Content that is in no slice is only allowed at the end
   */
  private boolean isAfterTheSlices(List<ElementInfo> children, ElementInfo ei) {
    boolean after = false;
    for (ElementInfo t : children) {
      if (t == ei) {
        after = true;
      } else if (after && t.getSlice() == ei.getDefinition()) {
        return false;
      }
    }
    return true;
  }

  /**
   * What it takes to check an element against a slice while the slices are being matched (see conformsToSlice): what
   * validateElement was given for the element that the slicing is in
   */
  private static class SliceTrial {
    private final ElementDefinition definition;
    private final Element resource;
    private final Element parent;
    private final String actualType;
    private final boolean inCodeableConcept;
    private final boolean checkDisplayInContext;
    private final String extensionUrl;
    private final ResourcePercentageLogger pct;
    private final ValidationMode mode;

    SliceTrial(ElementDefinition definition, Element resource, Element parent, String actualType, boolean inCodeableConcept, boolean checkDisplayInContext, String extensionUrl, ResourcePercentageLogger pct, ValidationMode mode) {
      this.definition = definition;
      this.resource = resource;
      this.parent = parent;
      this.actualType = actualType;
      this.inCodeableConcept = inCodeableConcept;
      this.checkDisplayInContext = checkDisplayInContext;
      this.extensionUrl = extensionUrl;
      this.pct = pct;
      this.mode = mode;
    }
  }

  /**
   * A slicing doesn't have to have a discriminator. Without one, the only way to tell which slice an element is in is to
   * check it against the slice: it is in the slice if it meets all the rules of the slice, and of everything in it. (The
   * specification says so, and that this is hard to do, and so discouraged.) 
   * 
   * The element is checked against the slice as it would be if it had been matched to it, into a list of its own. If that
   * has no errors, it's in the slice. This is done on the element itself, so it records that the element was checked 
   * against the slice whether or not it is in it, as trying an element against each of the profiles for a type does 
   */
  private boolean conformsToSlice(ValidationContext valContext, Element element, String path, ElementDefinition slicer, ElementDefinition slice, StructureDefinition profile, 
      List<ValidationMessage> sliceInfo, NodeStack stack, SliceTrial sliceTrial, ElementInfo elementInfo) {
    if (sliceTrial == null || elementInfo == null) {
      return false;
    }
    ElementInfo trial = new ElementInfo(elementInfo.getName(), element, path, elementInfo.getCount());
    trial.setDefinition(profile, slice);
    List<ValidationMessage> trialErrors = new ArrayList<>();
    checkChildByDefinition(valContext, trialErrors, profile, sliceTrial.definition, sliceTrial.resource, sliceTrial.parent, sliceTrial.actualType, stack, sliceTrial.inCodeableConcept, 
        sliceTrial.checkDisplayInContext, trial, sliceTrial.extensionUrl, slice, false, sliceTrial.pct, sliceTrial.mode);
    List<ValidationMessage> problems = new ArrayList<>();
    for (ValidationMessage vm : trialErrors) {
      if (vm.getLevel().ordinal() >= IssueSeverity.ERROR.ordinal()) {
        problems.add(vm);
      }
    }
    if (problems.isEmpty()) {
      return true;
    }
    slicingHint(valContext.getFrame(), sliceInfo, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, false, isProfile(slicer), 
        context.formatMessage(I18nConstants.DOES_NOT_CONFORM_TO_SLICE_, slice.getSliceName(), errorSummaryForSlicing(problems)), 
        context.formatMessage(I18nConstants.DOES_NOT_CONFORM_TO_SLICE_, Utilities.escapeXml(slice.getSliceName()), errorSummaryForSlicingAsHtml(problems)), problems);
    return false;
  }

  public static final String DEFAULT_SLICE_NAME = "@default";

  /**
   * The default slice: the slice with the name @default, which has the rules for the content that is in none of the other
   * slices. It's only allowed when the slicing is closed, and it has no values for the discriminators
   */
  private boolean isDefaultSlice(ElementDefinition ed) {
    return DEFAULT_SLICE_NAME.equals(ed.getSliceName());
  }

  private boolean isClosedSlicing(ElementDefinition slicer) {
    return slicer != null && slicer.hasSlicing() && slicer.getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED;
  }

  /** the element that slice is a slice of: the last one before it in the list with the same path, that is not a slice */
  private ElementDefinition slicerOf(List<ElementDefinition> list, ElementDefinition slice) {
    ElementDefinition slicer = null;
    for (ElementDefinition t : list) {
      if (t == slice) {
        break;
      }
      if (t.getPath().equals(slice.getPath()) && !t.hasSliceName()) {
        slicer = t;
      }
    }
    return slicer;
  }

  /**
   * If the element is in none of the slices of a closed slicing, and the slicing has a default slice, it is in that slice.
   * This is done once all the other slices have been matched. When the slicing isn't closed, the default slice is ignored
   */
  private void assignDefaultSlice(SourcedChildDefinitions childDefinitions, ElementInfo ei) {
    ElementDefinition slicer = ei.getDefinition();
    if (slicer == null || slicer.hasSliceName() || !isClosedSlicing(slicer)) {
      return;
    }
    List<ElementDefinition> list = childDefinitions.getList();
    int slicerIndex = list.indexOf(slicer);
    for (int i = slicerIndex + 1; slicerIndex >= 0 && i < list.size(); i++) {
      ElementDefinition t = list.get(i);
      if (t.getPath().equals(slicer.getPath()) && isDefaultSlice(t)) {
        ei.setDefinition(childDefinitions.getSource(), t);
        ei.setSlice(slicer);
        ei.setAdditionalSlice(false);
        ei.setIndex(slicerIndex);
        ei.setSliceindex(i - (slicerIndex + 1));
        return;
      }
    }
  }

  /**
   * for a reslice (phone/work): the slice it reslices (phone), if that slice has a slicing of its own. If it doesn't
   * (snapshots used to leave it out), the reslice is matched like any other slice of the slicer
   */
  private ElementDefinition reslicedSlice(List<ElementDefinition> slicerSlices, ElementDefinition slice) {
    if (slicerSlices == null || !slice.hasSliceName() || !slice.getSliceName().contains("/")) {
      return null;
    }
    String name = slice.getSliceName().substring(0, slice.getSliceName().lastIndexOf("/"));
    for (ElementDefinition t : slicerSlices) {
      if (name.equals(t.getSliceName())) {
        return t.hasSlicing() ? t : null;
      }
    }
    return null;
  }

  private List<ElementDefinition> reslicesOf(List<ElementDefinition> slicerSlices, ElementDefinition slice) {
    List<ElementDefinition> res = new ArrayList<>();
    for (ElementDefinition t : slicerSlices) {
      if (isResliceOf(t, slice)) {
        res.add(t);
      }
    }
    return res;
  }

  /** true if definition is a reslice, at any depth, of slice (phone/work or phone/work/x of phone) */
  private boolean isResliceOf(ElementDefinition definition, ElementDefinition slice) {
    return definition != null && definition.hasSliceName() && slice.hasSliceName() && definition.getPath().equals(slice.getPath()) 
        && definition.getSliceName().startsWith(slice.getSliceName() + "/");
  }

  private boolean isInSlice(ElementDefinition definition, ElementDefinition slice) {
    return definition == slice || isResliceOf(definition, slice);
  }

  private String slicingSummary(ElementDefinitionSlicingComponent slicing) {
    StringBuilder b = new StringBuilder();
    b.append('[');
    boolean first = true;
    for (ElementDefinitionSlicingDiscriminatorComponent t : slicing.getDiscriminatorList()) {
      if (first) first = false; else b.append(","); 
      b.append(t.getType().toCode());
      b.append(":");
      b.append(t.getPath());
    }
    b.append(']');
    b.append(slicing.getOrdered() ? ";ordered" : "");
    b.append(slicing.getRules().toString());
    return b.toString();
  }

  private ElementDefinition getElementByTail(StructureDefinition p, String tail) throws DefinitionException {
    if (tail == null && !p.getSnapshot().getElementList().isEmpty())
      return p.getSnapshot().getElementList().get(0);
    for (ElementDefinition t : p.getSnapshot().getElementList()) {
      if (tail.equals(t.getId()))
        return t;
    }
    throw new DefinitionException(context.formatMessage(I18nConstants.UNABLE_TO_FIND_ELEMENT_WITH_ID_, tail));
  }

  /**
   * Reference.type says what kind of resource the reference is to. It has to be one that the element allows -
   * whether the reference is by url, or only by identifier, when it is all there is to say what the target is
   */
  private boolean checkStatedReferenceType(ValidationContext valContext, List<ValidationMessage> errors, String path, Element element,
      StructureDefinition profile, ElementDefinition container, Reference reference) {
    boolean ok = true;
    String tu = isAbsolute(reference.getType()) ? reference.getType() : "http://hl7.org/fhir/StructureDefinition/" + reference.getType();
    TypeRefComponent containerType = container.getType("Reference");
    if (!containerType.hasTargetProfile(tu)
      && !containerType.hasTargetProfile("http://hl7.org/fhir/StructureDefinition/Resource")
      && !containerType.getTargetProfileList().isEmpty()
    ) {
      boolean matchingResource = false;
      for (CanonicalType target : containerType.getTargetProfileList()) {
        StructureDefinition sd = resolveProfile(valContext.getFrame(), profile, target);
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, element.line(), element.col(), path, sd != null,
            I18nConstants.REFERENCE_REF_CANTRESOLVEPROFILE, target.asStringValue())) {
          if (("http://hl7.org/fhir/StructureDefinition/" + sd.getType()).equals(tu)) {
            matchingResource = true;
            break;
          }
        } else {
          ok = false;
        }
      }
      ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.STRUCTURE, element.line(), element.col(), path, matchingResource,
        I18nConstants.REFERENCE_REF_WRONGTARGET, reference.getType(), container.getType("Reference").getTargetProfileList()) && ok;

    }
    return ok;
  }

  /** whether a Reference, or its reference, has one of the extensions that say why data is missing */
  private boolean saysWhyDataIsMissing(Element reference) {
    if (reference.hasExtension(ExtensionDefinitions.EXT_DAR) || reference.hasExtension(ExtensionDefinitions.EXT_NF)) {
      return true;
    }
    Element ref = reference.getNamedChild("reference", false);
    return ref != null && (ref.hasExtension(ExtensionDefinitions.EXT_DAR) || ref.hasExtension(ExtensionDefinitions.EXT_NF));
  }

  /** what the definition says about versions for a Reference (type.versioning), or null if it says nothing */
  private ElementDefinition.ReferenceVersionRules versioningRule(ElementDefinition ed) {
    if (ed != null) {
      for (TypeRefComponent tr : ed.getTypeList()) {
        if (tr.hasVersioning() && Utilities.existsInList(tr.getWorkingCode(), "Reference", "CodeableReference")) {
          return tr.getVersioning();
        }
      }
    }
    return null;
  }

  /** whether something in the (contained) resource has a reference to "#", the resource that contains it */
  private boolean refersToContainer(Element element) {
    for (Element child : element.getChildList()) {
      if ("reference".equals(child.getName()) && child.isPrimitive() && "#".equals(child.primitiveValue())) {
        return true;
      }
      if (child.hasChildren() && refersToContainer(child)) {
        return true;
      }
    }
    return false;
  }

  private IdStatus idStatusForEntry(Element ep, ElementInfo ei) {
    if (ei.getDefinition().hasExtension(ExtensionDefinitions.EXT_ID_EXPECTATION)) {
      return IdStatus.fromCode(ExtensionUtilities.readStringExtension(ei.getDefinition(),ExtensionDefinitions.EXT_ID_EXPECTATION));
    } else if (isBundleEntry(ei.getPath())) {
      Element req = ep.getNamedChild("request", false);
      Element resp = ep.getNamedChild("response", false);
      Element fullUrl = ep.getNamedChild(FULL_URL, false);
      Element method = null;
      Element url = null;
      if (req != null) {
        method = req.getNamedChild("method", false);
        url = req.getNamedChild("url", false);
      }
      if (resp != null) {
        return IdStatus.OPTIONAL;
      }
      if (method == null) {
        if (fullUrl == null || fullUrl.primitiveValue() == null)
          return IdStatus.REQUIRED;
        else if (fullUrl.primitiveValue().startsWith("urn:uuid:") || fullUrl.primitiveValue().startsWith("urn:oid:"))
          return IdStatus.OPTIONAL;
        else
          return IdStatus.REQUIRED;
      } else {
        String s = method.primitiveValue();
        if ("PUT".equals(s)) {
          if (url == null)
            return IdStatus.REQUIRED;
          else
            return IdStatus.OPTIONAL; // or maybe prohibited? not clear
        } else if ("POST".equals(s))
          return IdStatus.OPTIONAL; // this should be prohibited, but see task 9102
        else // actually, we should never get to here; a bundle entry with method get/delete should not have a resource
          return IdStatus.OPTIONAL;
      }
    } else if (isParametersEntry(ei.getPath()) || isBundleOutcome(ei.getPath()))
      return IdStatus.OPTIONAL;
    else
      return IdStatus.REQUIRED;
  }

  private boolean checkInvariants(ValidationContext valContext, List<ValidationMessage> errors, String path, StructureDefinition profile, ElementDefinition ed, String typename, String typeProfile, Element resource, Element element, boolean onlyNonInherited, boolean askAdvisor) throws FHIRException, TimeoutException {

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    if (valContext.getFrame().getSettings().isNoInvariantChecks()) {
      return true;
    }
    
    boolean ok = true;
    for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
      if (inv.hasExpression() && (!onlyNonInherited || !inv.hasSource() || (!isInheritedProfile(profile, inv.getSource()) && !isInheritedProfile(ed.getTypeList(), inv.getSource(), profile)) )) {
        // the advisor isn't asked in a test that an expression asked for (conformsTo()): every invariant is checked there
        IValidationPolicyAdvisor.InvariantValidationAction action = askAdvisor
            ? policyAdvisor.policyForInvariant(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), profile, ed, path, inv.getKey())
            : IValidationPolicyAdvisor.InvariantValidationAction.CHECK;
        if (action == IValidationPolicyAdvisor.InvariantValidationAction.SKIP) {
          continue;
        }
        // We key based on inv.expression rather than inv.key because expressions can change in derived profiles and aren't guaranteed to be consistent across profiles.
        String fixedExpr = FHIRPathExpressionFixer.fixExpr(inv.getExpression(), inv.getKey(), context.getFHIRVersion());
        ValidationFrame.ExecutedInvariant key = new ValidationFrame.ExecutedInvariant(fixedExpr, inv.getSeverity());
        Map<ValidationFrame.ExecutedInvariant, List<ValidationMessage>> invMap = valContext.getFrame().getExecutedInvariants(element);
        List<ValidationMessage> invErrors = invMap.get(key);
        if (invErrors == null) {
          invErrors = new ArrayList<ValidationMessage>();
          invMap.put(key, invErrors);
          boolean passed = checkInvariant(valContext, invErrors, path, profile, resource, element, inv);
          ok = (passed || action == IValidationPolicyAdvisor.InvariantValidationAction.WARNING) && ok;
        } else if (action != IValidationPolicyAdvisor.InvariantValidationAction.WARNING) {
          // the invariant was evaluated before, when the advice may have been to report a failure as a warning
          for (ValidationMessage vm : invErrors) {
            ok = !vm.isError() && ok;
          }
        }
        if (action == IValidationPolicyAdvisor.InvariantValidationAction.WARNING) {
          // the policy advisor said to report a failure as a warning. (The messages are kept as they are for the
          // next time the invariant turns up for this element, when the advice may be different)
          for (ValidationMessage vm : invErrors) {
            if (!vm.isError()) {
              errors.add(vm);
            } else if (doingWarnings(valContext.getFrame())) {
              errors.add(asWarning(valContext.getFrame(), vm));
            }
          }
        } else {
          errors.addAll(invErrors);
        }
      }
    }
    return ok;
  }

  private ValidationMessage asWarning(ValidationFrame frame, ValidationMessage vm) {
    ValidationMessage res = new ValidationMessage(vm.getSource(), vm.getType(), vm.getLine(), vm.getCol(), vm.getLocation(), vm.getMessage(), IssueSeverity.WARNING);
    res.setMessageId(vm.getMessageId());
    res.setInvId(vm.getInvId());
    noteContext(frame, res);
    return res;
  }

  private boolean isInheritedProfile(List<TypeRefComponent> types, String source, StructureDefinition sdT) {
    for (TypeRefComponent type : types) {
      for (CanonicalType c : type.getProfileList()) {
        StructureDefinition sd =profileUtilities.findProfile(c, sdT);
        if (sd != null) {
          if (sd.getUrl().equals(source)) {
            return true;
          }
          if (isInheritedProfile(sd, source)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private boolean isInheritedProfile(StructureDefinition profile, String source) {
    if (source.equals(profile.getUrl())) {
      return false;
    }
    while (profile != null) {
      profile =profileUtilities.findProfile(profile.getBaseDefinitionElement(), profile);
      if (profile != null) {
        if (source.equals(profile.getUrl())) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean checkInvariant(ValidationContext valContext, List<ValidationMessage> errors, String path, StructureDefinition profile, Element resource, Element element, ElementDefinitionConstraintComponent inv) throws FHIRException {
    if (IsExemptInvariant(path, element, inv)) {
      return true;
    }
    boolean ok = true;
    // we don't allow dom-3 to execute - it takes too long (and is wrong).
    // instead, we enforce it in code 
    if ("dom-3".equals(inv.getKey())) {
      return true;
    }
    ExpressionNode n = (ExpressionNode) inv.getUserData(UserDataNames.validator_expression_cache);
    if (n == null) {
      long t = System.nanoTime();
      try {
        String expr = FHIRPathExpressionFixer.fixExpr(inv.getExpression(), inv.getKey(), context.getFHIRVersion());
        n = fpe.parse(valContext.getFrame().newFHIRPathFrame(fpe), expr);
      } catch (FHIRException e) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, false, I18nConstants.PROBLEM_PROCESSING_EXPRESSION__IN_PROFILE__PATH__, inv.getExpression(), profile.getVersionedUrl(), path, e.getMessage()) && ok;
        return false;
      }
      valContext.getFrame().getTimeTracker().fpe(t);
      inv.setUserData(UserDataNames.validator_expression_cache, n);
    }
    
    valContext.setProfile(profile);

    boolean invOK;
    String msg;
    try {
      long t = System.nanoTime();
      FHIRPathEvaluationFrame fpFrame = valContext.getFHIRPathFrame(fpe);
      int mark = fpFrame.getTraceLog().length();
      invOK = fpe.evaluateToBoolean(valContext, fpFrame, resource, valContext.getRootResource(), element, n);
      valContext.getFrame().getTimeTracker().fpe(t);
      msg = traceSince(fpFrame, mark);
    } catch (Exception ex) {
      invOK = false;
      msg = /*ex.getClass().getName()+": "+*/ ex.getMessage();
      if (valContext.getFrame().getSettings().isDebug()) {
          ex.printStackTrace();
      }
    }
    if (!invOK) {
      // what's added to the end of the message: whatever the evaluation logged with trace() (or why it failed, if it
      // threw), and then the invariant, if that's wanted - each of them once. What was logged is added as it is
      // (the validator's own, for ref-1, is written to read on from the message), after a space if it hasn't got one
      String log = msg;
      msg = "";
      if (!Utilities.noString(log)) {
        msg = Character.isWhitespace(log.charAt(0)) ? log : " " + log;
      }
      if (valContext.getFrame().getSettings().isWantInvariantInMessage()) {
        msg = msg + " (inv = " + n.toString() + ")";
      }
      String msgId = null;
      String mSrc = valContext.getFrame().getSettings().isForPublication() ? inv.getHuman() + " ("+inv.getExpression()+")" : inv.getHuman();
      String id = determineId(path, element);
      if (inv.hasSource()) {
        if (id != null) {
          msg = context.formatMessage(I18nConstants.INV_FAILED_ID_SOURCE, inv.getKey(), mSrc, id, inv.getSource()) + msg;
        } else {
          msg = context.formatMessage(I18nConstants.INV_FAILED_SOURCE, inv.getKey(), mSrc, inv.getSource()) + msg;
        }
        msgId = inv.getSource()+"#"+inv.getKey();
      } else {
        if (id != null) {
          msg = context.formatMessage(I18nConstants.INV_FAILED_ID, inv.getKey(), mSrc, id) + msg;
        } else {
          msg = context.formatMessage(I18nConstants.INV_FAILED, inv.getKey(), mSrc) + msg;
        }
        msgId = profile.getUrl()+"#"+inv.getKey();
      }
      String invId = (inv.hasSource() ? inv.getSource() : profile.getUrl()) + "#"+inv.getKey();
      
      if (inv.hasExtension(ExtensionDefinitions.EXT_BEST_PRACTICE) &&
        Boolean.TRUE.equals(ExtensionUtilities.readBooleanExtension(inv, ExtensionDefinitions.EXT_BEST_PRACTICE))) {
        msg = msg +" (Best Practice Recommendation)";
        if (valContext.getFrame().getSettings().getBpWarnings() == BestPracticeWarningLevel.Hint)
          hintInv(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, invOK, msg, invId, msgId);
        else if (/*bpWarnings == null || */ valContext.getFrame().getSettings().getBpWarnings() == BestPracticeWarningLevel.Warning)
          warningInv(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, invOK, msg, invId, msgId);
        else if (valContext.getFrame().getSettings().getBpWarnings() == BestPracticeWarningLevel.Error)
          ok = ruleInv(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, invOK, msg, invId, msgId) && ok;
      } else if (inv.getSeverity() == ConstraintSeverity.ERROR) {
        ok = ruleInv(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, invOK, msg, invId, msgId) && ok;
      } else if (inv.getSeverity() == ConstraintSeverity.WARNING) {
        warningInv(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVARIANT, element.line(), element.col(), path, invOK, msg, invId, msgId);
      }
    }
    return ok;
  }

  private boolean IsExemptInvariant(String path, Element element, ElementDefinitionConstraintComponent inv) {
    if ("eld-24".equals(inv.getKey())) {
      String p = element.getNamedChildValue("path", false);
      return (p != null) && ((p.endsWith("xtension.url") || p.endsWith(".id")));
    }
    return false;
  }

  /*
   * The actual base entry point for internal use (re-entrant)
   */
  private boolean validateResource(ValidationContext valContext, List<ValidationMessage> errors, Element resource,
                                   Element element, StructureDefinition defn, IdStatus idstatus, NodeStack stack, ResourcePercentageLogger pct, ValidationMode mode, boolean forReference, boolean fromContained) throws FHIRException, TimeoutException {

    valContext.getFrame().getTimeTracker().checkValidationTimeoutExceeded();

    boolean ok = true;    
    // check here if we call validation policy here, and then change it to the new interface
    assert stack != null;
    assert resource != null;
    boolean rok = true;
    if (mode.getReason() == ValidationInformation.ValidationReason.Expression) {
      // a test that an expression asked for (conformsTo()) checks what the profile says: the policy advisor's rules
      // for elements, invariants and coded content don't apply in it. (It is made with a stack of its own)
      stack.setNoAdvice(true);
    }
    String resourceName = element.getType(); // todo: consider namespace...?

    if (defn == null) {
      long t = System.nanoTime();
      defn = element.getProperty().getStructure();
      if (defn == null)
        defn =profileUtilities.findProfileStr("http://hl7.org/fhir/StructureDefinition/" + resourceName, defn);
      valContext.getFrame().getTimeTracker().sd(t);
      //check exists
      rok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.addToLiteralPath(resourceName),
        defn != null, I18nConstants.VALIDATION_VAL_PROFILE_NODEFINITION, resourceName);
      ok = rok && ok;
    }

    // special case: we have a bundle, and the profile is not for a bundle. We'll try the first entry instead
    if (!typeMatchesDefn(resourceName, defn) && resourceName.equals(BUNDLE)) {
      NodeStack first = getFirstEntry(stack);
      if (first != null && typeMatchesDefn(first.getElement().getType(), defn)) {
        element = first.getElement();
        stack = first;
        resourceName = element.getType(); // todo: consider namespace...?
        idstatus = IdStatus.OPTIONAL; // why?
      }
      // todo: validate everything in this bundle.
    }
    if (rok) {
      // todo: not clear what we should do with regard to logical models - should they have ids? Should we check anything?
      if (element.getProperty().getStructure().getKind() != StructureDefinitionKind.LOGICAL) {
        if (idstatus == IdStatus.REQUIRED && (element.getNamedChild(ID, false) == null)) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.RESOURCE_RES_ID_MISSING) && ok;
        } else if (idstatus == IdStatus.PROHIBITED && (element.getNamedChild(ID, false) != null)) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), false, I18nConstants.RESOURCE_RES_ID_PROHIBITED) && ok;
        }
        if (element.getNamedChild(ID, false) != null) {
          Element eid = element.getNamedChild(ID, false);
          if (eid.getProperty() != null && eid.getProperty().getDefinition() != null && eid.getProperty().getDefinition().getBase().getPath().equals("Resource.id")) {
            NodeStack ns = stack.push(eid, -1, eid.getProperty().getDefinition(), null);
            if (eid.primitiveValue() != null && eid.primitiveValue().length() > 64) {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, eid.line(), eid.col(), ns.getLiteralPath(), false, I18nConstants.RESOURCE_RES_ID_MALFORMED_LENGTH, Integer.toString(eid.primitiveValue().length())) && ok;
            } else {
              ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, eid.line(), eid.col(), ns.getLiteralPath(), FormatUtilities.isValidId(eid.primitiveValue()), I18nConstants.RESOURCE_RES_ID_MALFORMED_CHARS, eid.primitiveValue()) && ok;
            }
          }
        }
      }
      boolean isMatcheType = false;
      if (element.hasExtension("http://hl7.org/fhir/tools/StructureDefinition/matchetype")) {
        Element ext = element.getExtension("http://hl7.org/fhir/tools/StructureDefinition/matchetype");
        isMatcheType = Utilities.existsInList(ext.getNamedChildValue("value"), "partial", "complete", "true");
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), valContext.getFrame().getSettings().getMatchetypeStatus() != MatchetypeStatus.Disallowed, I18nConstants.RESOURCE_MATCHETYPE_DISALLOWED) && ok;        
      } else {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), valContext.getFrame().getSettings().getMatchetypeStatus() != MatchetypeStatus.Required, I18nConstants.RESOURCE_MATCHETYPE_REQUIRED) && ok;        
      }
      valContext.setMatchetype(isMatcheType);
      
      // validate
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), stack.getLiteralPath(), checkResourceName(defn, resourceName, element.getFormat()), I18nConstants.VALIDATION_VAL_PROFILE_WRONGTYPE,
          defn.getType(), resourceName, defn.getVersionedUrl())) {
        ok = start(valContext, errors, element, element, defn, stack, pct, mode, fromContained) && ok; // root is both definition and type
      } else {
        ok = false;
      }
      if (!forReference) {
        // last step: check that all contained resources are referenced or reference #
        ok = checkContainedReferences(valContext, errors, element, stack) && ok;
      }
    }
    if (valContext.getFrame().getSettings().isTestMode() && ok == hasErrors(errors)) {
      throw new Error("ok is wrong. ok = "+ok+", errors = "+errorIds(stack.getLiteralPath(), ok, errors));
    }
    return ok;
  }

  private boolean checkContainedReferences(ValidationContext valContext, List<ValidationMessage> errors, Element element, NodeStack stack) {
    boolean ok = true;
    Set<String> baseRefs = valContext.getFrame().findInternalReferences(element);
    if (baseRefs == null) {
      // element is not the resource the context was made for (a Bundle validated against a profile for its first entry:
      // see validateResource), so the references found in it were collected in the context's set
      baseRefs = valContext.getInternalRefs() != null ? valContext.getInternalRefs() : new HashSet<>();
    }
    List<Element> containedList = element.getChildrenByName("contained");
    if (!containedList.isEmpty()) {
      boolean allDone = true;
      for (Element contained : containedList) {
        allDone = allDone && valContext.getFrame().findInternalReferences(contained) != null;
      }
      if (allDone) {
        // We collected all the internal references in sets on the resource and the contained resources
        Set<Element> referenced = findReferencedContained(valContext.getFrame(), baseRefs, containedList);
        int i = 0;
        for (Element contained : containedList) {
          ok = checkContainedReferences(valContext.getFrame(), errors, stack, ok, referenced, i, contained);
          i++;
        }
      }
    }
    return ok;
  }

  private boolean checkContainedReferences(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, boolean ok,
      Set<Element> referenced, int i, Element contained) {
    NodeStack n = stack.push(contained, i, null, null);
    boolean found = referenced.contains(contained);

    ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, n, found, I18nConstants.CONTAINED_ORPHAN_DOM3, contained.getIdBase()) && ok;
    return ok;
  }

  /**
   * The contained resources that dom-3 accepts: the base resource refers to them, or they refer to the base resource, or
   * another contained resource that dom-3 accepts refers to them.
   *
   * This is worked out once for all the contained resources, and each one is only looked at once. Following the links back
   * from each contained resource separately takes exponential time when many of them refer to each other
   */
  private Set<Element> findReferencedContained(ValidationFrame frame, Set<String> baseRefs, List<Element> containedList) {
    Map<String, List<Element>> byId = new HashMap<>(); // a list, because the ids might not be unique
    Set<Element> found = Collections.newSetFromMap(new IdentityHashMap<>());
    Deque<Element> todo = new ArrayDeque<>();
    for (Element c : containedList) {
      byId.computeIfAbsent(c.getIdBase(), k -> new ArrayList<>()).add(c);
      if (baseRefs.contains(c.getIdBase()) || frame.findInternalReferences(c).contains("")) {
        found.add(c);
        todo.add(c);
      }
    }
    while (!todo.isEmpty()) {
      for (String ref : frame.findInternalReferences(todo.remove())) {
        List<Element> list = byId.remove(ref); // so that the ones with the same id are only looked at once
        if (list != null) {
          for (Element c : list) {
            if (found.add(c)) {
              todo.add(c);
            }
          }
        }
      }
    }
    return found;
  }

  private boolean checkResourceName(StructureDefinition defn, String resourceName, FhirFormat format) {
    if (resourceName.equals(defn.getType())) {
      return true;
    } 
    if (defn.getType() != null && resourceName.equals(defn.getTypeTail())) {
      return true;
    }
    if (format == FhirFormat.XML) {
      String xn = ExtensionUtilities.readStringExtension(defn, ExtensionDefinitions.EXT_XML_NAME);
      if (resourceName.equals(xn)) {
        return true;
      }
    }
    return false;
  }

  private String errorIds(String path, boolean ok, List<ValidationMessage> errors) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ValidationMessage vm : errors) {
      if (vm.isError()) {
        b.append(vm.getMessageId());
      }
    }
    return b.toString();
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from StructureDefinition type; FHIR type names are safe identifiers")
  private boolean typeMatchesDefn(String name, StructureDefinition defn) {
    if (defn.getKind() == StructureDefinitionKind.LOGICAL) {
      return name.equals(defn.getType()) || name.equals(defn.getName()) || name.equals(defn.getId());
    } else {
      //Regex sourced from StructureDefinition type; FHIR type names are safe identifiers
      boolean nameMatchesType = defn.getType() != null && name.matches(defn.getType());
      return nameMatchesType;
    }
  }

  private NodeStack getFirstEntry(NodeStack bundle) {
    List<Element> list = new ArrayList<Element>();
    bundle.getElement().getNamedChildren(ENTRY, list);
    if (list.isEmpty())
      return null;
    Element resource = list.get(0).getNamedChild(RESOURCE, false);
    if (resource == null)
      return null;
    else {
      NodeStack entry = bundle.push(list.get(0), 0, list.get(0).getProperty().getDefinition(), list.get(0).getProperty().getDefinition());
      return entry.push(resource, -1, resource.getProperty().getDefinition(), context.fetchTypeDefinition(resource.fhirType()).getSnapshot().getElementFirstRep());
    }
  }

  private boolean valueMatchesCriteria(ValidationFrame frame, Element value, ElementDefinition criteria, StructureDefinition profile) throws FHIRException {
    if (criteria.hasFixed()) {
      List<ValidationMessage> msgs = new ArrayList<ValidationMessage>();
      checkFixedValue(frame, msgs, "{virtual}", value, criteria.getFixed(), profile.getVersionedUrl(), "value", null, false, profile.getVersionedUrl()+"#"+criteria.getId());
      return msgs.size() == 0;
    } else if (criteria.hasBinding() && criteria.getBinding().getStrength() == BindingStrength.REQUIRED && criteria.getBinding().hasValueSet()) {
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SLICE_MATCHING__SLICE_MATCHING_BY_VALUE_SET_NOT_DONE));
    } else {
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SLICE_MATCHING__NO_FIXED_VALUE_OR_REQUIRED_VALUE_SET));
    }
  }

  /**
   * Whether the date of a date, dateTime or instant (that has the right format) is a date of the calendar. FHIR
   * dates follow ISO 8601, which uses the Gregorian calendar for every year, also for the years before it was
   * introduced: 1500 is not a leap year
   */
  private boolean isCalendarDate(String v) {
    if (v == null || v.length() < 10) {
      return true; // a year, or a year and a month: the format has checked those
    }
    int year = Utilities.parseInt(v.substring(0, 4), -1);
    int month = Utilities.parseInt(v.substring(5, 7), -1);
    int day = Utilities.parseInt(v.substring(8, 10), -1);
    return year >= 0 && month >= 1 && month <= 12 && day >= 1 && day <= FHIRPathDates.daysInMonth(year, month);
  }

  /** whether the definition is that of the id of an element (Element.id), and not of a resource */
  private boolean isElementId(ElementDefinition ed) {
    return ed != null && ed.hasBase() && "Element.id".equals(ed.getBase().getPath());
  }

  private boolean containsWhitespace(String v) {
    for (int i = 0; i < v.length(); i++) {
      if (Character.isWhitespace(v.charAt(i))) {
        return true;
      }
    }
    return false;
  }

  private boolean yearIsValid(String v) {
    if (v == null) {
      return false;
    }
    try {
      int i = Integer.parseInt(v.substring(0, Math.min(4, v.length())));
      return i >= 1800 && i <= thisYear() + 80;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private int thisYear() {
    return Calendar.getInstance().get(Calendar.YEAR);
  }

  private String tail(String path) {
    return path.substring(path.lastIndexOf(".") + 1);
  }

  private String tryParse(ValidationFrame frame, String ref) {
    String[] parts = ref.split("\\/");
    switch (parts.length) {
      case 0: // "/" or "//": split() drops the trailing empty parts, so nothing is left
      case 1:
        return null;
      case 2:
        return checkResourceType(frame, parts[0]);
      default:
        if (parts[parts.length - 2].equals("_history") && parts.length >= 4)
          return checkResourceType(frame, parts[parts.length - 4]);
        else
          return checkResourceType(frame, parts[parts.length - 2]);
    }
  }

  private boolean typesAreAllReference(List<TypeRefComponent> theType) {
    for (TypeRefComponent typeRefComponent : theType) {
      if (typeRefComponent.getCode().equals("Reference") == false) {
        return false;
      }
    }
    return true;
  }


  ValidationResult checkCodeOnServer(ValidationFrame frame, NodeStack stack, ValueSet vs, String value, ValidationOptions options) {
    String lang = getValidationOptionsLanguage(frame, stack);
    return checkForInactive(filterOutSpecials(stack.getLiteralPath(), vs, context.validateCode(options.withLanguage(lang), value, vs)), new CodeType(value));
  }

  static class CheckCodeOnServerException extends Exception {
    public CheckCodeOnServerException(Exception e) {
      super(e);
    }
  }

  // public only because the type validators, which are in other packages, call it. Not part of the validator's API
  public String getValidationOptionsLanguage(ValidationFrame frame, NodeStack stack) {
    if (stack.getWorkingLang() != null) {
      return stack.getWorkingLang();
    }
    if (frame.getSettings().getValidationLanguage() != null) {
      return frame.getSettings().getValidationLanguage();
    }
    if (context.getExpansionParameters() != null) {
      DataType lang = context.getExpansionParameters().getParameterValue("displayLanguage");
      if (lang != null) {
        return lang.primitiveValue();
      }
    }
    if (context.getLocale() != null) {
      return context.getLocale().toLanguageTag();
    }
    return Locale.US.toLanguageTag();
  }
  // no delay on this one? 
  ValidationResult checkCodeOnServer(ValidationFrame frame, NodeStack stack, String code, String system, String version, String display, boolean checkDisplay, StructureDefinition profile) {
    String lang = getValidationOptionsLanguage(frame, stack);
    return checkForInactive(filterOutSpecials(stack.getLiteralPath(), null, context.validateCode(frame.getTxOptions().withLanguage(lang).withExternalSource(profile), system, version, code, checkDisplay ? display : null)), new Coding(system, version, code, display));
  }

  ValidationResult checkCodeOnServer(ValidationFrame frame, NodeStack stack, ValueSet valueset, Coding c, StructureDefinition profile) {
    String lang = getValidationOptionsLanguage(frame, stack);
    return checkForInactive(filterOutSpecials(stack.getLiteralPath(), valueset, context.validateCode(frame.getTxOptions().withLanguage(lang).withExternalSource(profile).withUseClient(checkLocally(ValueSetUtilities.isServerSide(c))), c, valueset)), c);
  }

  ValidationResult checkCodeOnServer(ValidationFrame frame, NodeStack stack, ValueSet valueset, CodeableConcept cc, StructureDefinition profile) throws CheckCodeOnServerException {
    try {
      String lang = getValidationOptionsLanguage(frame, stack);
      return checkForInactive(filterOutSpecials(stack.getLiteralPath(), valueset, context.validateCode(frame.getTxOptions().withLanguage(lang).withExternalSource(profile).withUseClient(checkLocally(ValueSetUtilities.hasServerSide(cc))), cc, valueset)), cc);
    } catch (Exception e) {
      throw new CheckCodeOnServerException(e);
    }
  }

  private ValidationResult filterOutSpecials(String path, ValueSet vs, ValidationResult vr) {
    // this is where we hack around problems in the infrastructure that lead to technically correct errors
    // but that are wrong to the validator user
    
    // first case: the type value set is wrong for primitive special types
    for (OperationOutcomeIssueComponent iss : vr.getIssues()) {
      if (iss.hasDetails() && iss.getDetails().hasText() && iss.getDetails().getText().startsWith("Unable to resolve system - value set expansion has no matches for code 'http://hl7.org/fhirpath/System")) {
        return new ValidationResult("http://hl7.org/fhirpath/System", null, null, null);
      }
    }
    
    return vr; 
    
  }
  
  private ValidationResult checkForInactive(ValidationResult res, DataType coded) {
    if (res == null) { // #TODO
      return res;
    }
    return res;
//    if (!res.isInactive()) {
//      return res;
//    }
//    for (OperationOutcomeIssueComponent iss : res.getIssues()) {
//      if (iss.getDetails().getText().contains("not active")) {
//        return res;
//      }
//    }
//    org.hl7.fhir.model.core.OperationOutcome.IssueSeverity lvl = org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION;
//    var status = "not active";
//    if (res.getStatus() != null) {
//      status = res.getStatus();
//    }
//    String code = res.getCode();
//    var op = new OperationOutcomeIssueComponent(lvl, org.hl7.fhir.model.core.OperationOutcome.IssueType.INVALID);
//    String msgId = null;
//    if (code != null) {
//      msgId = res.isOk() ? I18nConstants.STATUS_CODE_WARNING_CODE : I18nConstants.STATUS_CODE_HINT_CODE;
//    } else {
//      msgId = res.isOk() ? I18nConstants.STATUS_CODE_WARNING : I18nConstants.STATUS_CODE_HINT;
//    }
//    op.getDetails().setText(context.formatMessage(msgId, status, code));
//    if (res.getServer() != null) {
//      op.addExtension(ExtensionDefinitions.EXT_ISSUE_SERVER, new UrlType(res.getServer()));
//    }
//    if (coded instanceof CodeType) {
//      op.addExpression(coded.fhirType());
//      op.addLocation(coded.fhirType());
//    } else if (coded instanceof Coding) {
//      op.addExpression(coded.fhirType()+".code");
//      op.addLocation(coded.fhirType()+".code");
//    } else if (coded instanceof CodeableConcept) {
//      CodeableConcept cc = (CodeableConcept) coded;
//      if (cc.getCoding().size() == 1) {
//        op.addExpression(coded.fhirType()+".coding[0].code");
//        op.addLocation(coded.fhirType()+".coding[0].code");
//      } else {
//        op.addExpression(coded.fhirType());
//        op.addLocation(coded.fhirType());
//      }
//    }
//    res.getIssues().add(op);
//    return res;
  }



 

  private boolean isExample(ValidationContext valContext) {
    return valContext.getFrame().isExample();
  }

  public IDigitalSignatureServices getSignatureServices() {
    return signatureServices;
  }

  public void setSignatureServices(IDigitalSignatureServices signatureServices) {
    checkNotSealed("signature services");
    this.signatureServices = signatureServices;
  }

  public IValidatorResourceFetcher getFetcher() {
    return this.fetcher;
  }

  public InstanceValidator setFetcher(IValidatorResourceFetcher value) {
    checkNotSealed("fetcher");
    this.fetcher = value;
    return this;
  }

//------- Deprecated interface to the InstanceValidator --------------------------
  /*
  This is fully functional if you are using the Instance Validator from a single thread.
  The explicit thread-safe API above is preferred (though thread-safety is a work in progress)
  and maybe deleted in the future
   */
  private ValidationFrame singleThreadFrame = null;
  private boolean singleThreadExecuting = false;
  private ValidatorSession singleThreadSession = null;
  private ValidatorSettings singleThreadSettings = null;
  private boolean singleThreadNoCheckAggregation;
  private boolean singleThreadExample;
  private ValidationTimeTracker singleThreadTimeTracker = new ValidationTimeTracker();

  @Deprecated(forRemoval = true)
  public List<ValidatedFragment> validatedContent;

  private void checkSettings() {
    if (singleThreadSettings == null) {
      throw new FHIRException("Cannot mix modes on the InstanceValidator - attempt to use the settings but the validator was not created the old way ");
    }
  }

  private void checkSession() {
    if (singleThreadSession == null) {
      throw new FHIRException("Cannot mix modes on the InstanceValidator - attempt to use the session but the validator was not created the old way ");
    }
  }

  private boolean isCdaStyle(StructureDefinition profile) {
    return profile.hasExtension(ExtensionDefinitions.EXT_PROFILE_STYLE) && "cda".equals(ExtensionUtilities.readStringExtension(profile, ExtensionDefinitions.EXT_PROFILE_STYLE));
  }

  private ValidationFrame makeFrame(Object context, List<ValidationMessage> errors) {
    if (singleThreadExecuting) {
      throw new FHIRException("Attempt to reenter running Validator - this is not allowed");
    }
    checkSettings();
    checkSession();
    // as before the refactor: the resources seen and fetched, and what was worked out about them (attachment
    // content, bundle and fragment indexes), are forgotten at the start of each call. The profile lookups and the
    // status warnings last as long as the validator, as they always did
    singleThreadSession.forgetContent();
    singleThreadFrame = new ValidationFrame(singleThreadSession, context, errors);
    singleThreadFrame.setNoCheckAggregation(singleThreadNoCheckAggregation);
    singleThreadFrame.setExample(singleThreadExample);
    singleThreadTimeTracker = singleThreadFrame.getTimeTracker();
    singleThreadExecuting = true;
    return singleThreadFrame;
  }

  private void closeFrame() {
    singleThreadExecuting = false;
    validatedContent = singleThreadFrame.getValidatedContent();
    // we don't clear the frame - it remains to old information for us
  }

  @Deprecated(forRemoval = true)
  public long timeNoTX() {
    return (singleThreadTimeTracker.getOverall() - singleThreadTimeTracker.getTxTime()) / 1000000;
  }

  @Deprecated(forRemoval = true)
  public String reportTimes() {
    String s = String.format("Times (ms): overall = %d, tx = %d, sd = %d, load = %d, fpe = %d, spec = %d, ai = %d",
      singleThreadTimeTracker.getOverall() / 1000000, singleThreadTimeTracker.getTxTime() / 1000000, singleThreadTimeTracker.getSdTime() / 1000000,
      singleThreadTimeTracker.getLoadTime() / 1000000, singleThreadTimeTracker.getFpeTime() / 1000000, singleThreadTimeTracker.getSpecTime() / 1000000, singleThreadTimeTracker.getAiTime() / 1000000);
    singleThreadTimeTracker.reset();
    return s;
  }

  @Deprecated(forRemoval = true)
  public String reportTimesShort() {
    String s = String.format("%d:%d:%d",
      singleThreadTimeTracker.getOverall() / 1000000, singleThreadTimeTracker.getTxTime() / 1000000,
      (singleThreadTimeTracker.getOverall() - singleThreadTimeTracker.getTxTime()) / 1000000);
    singleThreadTimeTracker.reset();
    return s;
  }

  @Deprecated(forRemoval = true)
  public void resetTimes() {
    singleThreadTimeTracker.reset();
  }

  @Deprecated(forRemoval = true)
  public List<CodeAndTextValidationRequest> getTextsToCheck() {
    return singleThreadFrame == null ? new ArrayList<>() : singleThreadFrame.getTextsToCheck();
  }

  /**
   * The definitions (url:STATUS - DEPRECATED, WITHDRAWN, RETIRED, Experimental) whose status this validator has
   * already reported, so that each is reported only once. It's shared with the validators this one creates.
   * <p>
   * This is the live set, not a copy: a caller that reuses the outcome of an earlier validation instead of validating
   * again (e.g. the IG publisher's -rapido mode) adds what that validation reported, so it isn't reported a second time
   */
  @Deprecated(forRemoval = true)
  public Set<String> getStatusWarnings() {
    return singleThreadSession == null ? new HashSet<>() : singleThreadSession.getStatusWarnings();
  }

  @Deprecated(forRemoval = true)
  public void validate(Object context, List<ValidationMessage> errors, String initialPath, org.hl7.fhir.services.elementmodel.Element element) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      validate(frame, initialPath, element);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public void validate(Object context, List<ValidationMessage> errors, String initialPath, org.hl7.fhir.services.elementmodel.Element element, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      validate(frame, initialPath, element, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public void validate(Object context, List<ValidationMessage> errors, String initialPath, org.hl7.fhir.services.elementmodel.Element element, List<StructureDefinition> profiles) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      validate(frame, initialPath, element, profiles);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, InputStream stream, FhirFormat format) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, stream, format);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, InputStream stream, FhirFormat format, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, stream, format, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, InputStream stream, FhirFormat format, List<StructureDefinition> profiles) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, stream, format, profiles);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.hl7.fhir.model.core.Resource resource) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, resource);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.hl7.fhir.model.core.Resource resource, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, resource, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.hl7.fhir.model.core.Resource resource, List<StructureDefinition> profiles) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, resource, profiles);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Element element) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, element);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Element element, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, element, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Element element, List<StructureDefinition> profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, element, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Document document) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, document);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Document document, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, document, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, org.w3c.dom.Document document, List<StructureDefinition> profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, document, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, JsonObject object) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, object);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, JsonObject object, String profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, object, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public org.hl7.fhir.services.elementmodel.Element validate(Object context, List<ValidationMessage> errors, JsonObject object, List<StructureDefinition> profile) throws FHIRException {
    ValidationFrame frame = makeFrame(context, errors);
    try {
      return validate(frame, object, profile);
    } finally {
      closeFrame();
    }
  }

  @Deprecated(forRemoval = true)
  public InstanceValidator(@Nonnull IWorkerContext theContext, @Nullable IHostApplicationServices hostServices, @Nullable XVerExtensionManager xverManager, @Nullable ValidatorSession session, @Nonnull ValidatorSettings settings) {
    this(theContext, hostServices, xverManager);
    if (session != null && session.getSettings() != settings) {
      throw new IllegalArgumentException("The session was not created with the settings that were passed with it");
    }
    // as before the refactor: a validator created with no session makes its own
    singleThreadSession = session != null ? session : new ValidatorSession(settings);
    singleThreadSettings = settings;
  }

  @Deprecated(forRemoval = true)
  public void initializeFromParameters(InstanceValidatorParameters parameters) {
    checkSettings();
    singleThreadSettings.initializeFromParameters(parameters);
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isNoExtensibleWarnings() {
    checkSettings();
    return singleThreadSettings.isNoExtensibleWarnings();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setNoExtensibleWarnings(boolean noExtensibleWarnings) {
    checkSettings();
    singleThreadSettings.setNoExtensibleWarnings(noExtensibleWarnings);
    return this;
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isShowMessagesFromReferences() {
    checkSettings();
    return singleThreadSettings.isShowMessagesFromReferences();
  }

  @Deprecated(forRemoval = true)
  @Override
  public void setShowMessagesFromReferences(boolean showMessagesFromReferences) {
    checkSettings();
    singleThreadSettings.setShowMessagesFromReferences(showMessagesFromReferences);
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isNoInvariantChecks() {
    checkSettings();
    return singleThreadSettings.isNoInvariantChecks();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setNoInvariantChecks(boolean value) {
    checkSettings();
    singleThreadSettings.setNoInvariantChecks(value);
    return this;
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isWantInvariantInMessage() {
    checkSettings();
    return singleThreadSettings.isWantInvariantInMessage();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setWantInvariantInMessage(boolean wantInvariantInMessage) {
    checkSettings();
    singleThreadSettings.setWantInvariantInMessage(wantInvariantInMessage);
    return this;
  }

  @Deprecated(forRemoval = true)
  public boolean isHintAboutNonMustSupport() {
    checkSettings();
    return singleThreadSettings.isHintAboutNonMustSupport();
  }

  @Deprecated(forRemoval = true)
  public void setHintAboutNonMustSupport(boolean hintAboutNonMustSupport) {
    checkSettings();
    singleThreadSettings.setHintAboutNonMustSupport(hintAboutNonMustSupport);
  }

  @Deprecated(forRemoval = true)
  public boolean isAssumeValidRestReferences() {
    checkSettings();
    return singleThreadSettings.isAssumeValidRestReferences();
  }

  /**
   * Infer the resource type of an unresolved RESTful reference (Patient/123) from its URL. This does not turn off
   * checking that references resolve - that's the reference policy (setPolicyAdvisor). See
   * InstanceValidatorParameters.assumeValidRestReferences
   */
  @Deprecated(forRemoval = true)
  public void setAssumeValidRestReferences(boolean value) {
    checkSettings();
    singleThreadSettings.setAssumeValidRestReferences(value);
  }

  @Deprecated(forRemoval = true)
  public Boolean getEnforceAggregationOutsideBundles() {
    checkSettings();
    return singleThreadSettings.getEnforceAggregationOutsideBundles();
  }

  @Deprecated(forRemoval = true)
  public void setEnforceAggregationOutsideBundles(Boolean value) {
    checkSettings();
    singleThreadSettings.setEnforceAggregationOutsideBundles(value);
  }

  @Deprecated(forRemoval = true)
  public boolean isAllowComments() {
    checkSettings();
    return singleThreadSettings.isAllowComments();
  }

  @Deprecated(forRemoval = true)
  public void setAllowComments(boolean allowComments) {
    checkSettings();
    singleThreadSettings.setAllowComments(allowComments);
  }

  @Deprecated(forRemoval = true)
  public boolean isCrumbTrails() {
    checkSettings();
    return singleThreadSettings.isCrumbTrails();
  }

  @Deprecated(forRemoval = true)
  public void setCrumbTrails(boolean crumbTrails) {
    checkSettings();
    singleThreadSettings.setCrumbTrails(crumbTrails);
  }

  @Deprecated(forRemoval = true)
  public boolean isDoImplicitFHIRPathStringConversion() {
    checkSettings();
    return singleThreadSettings.isDoImplicitFHIRPathStringConversion();
  }

  @Deprecated(forRemoval = true)
  public void setDoImplicitFHIRPathStringConversion(boolean doImplicitFHIRPathStringConversion) {
    checkSettings();
    singleThreadSettings.setDoImplicitFHIRPathStringConversion(doImplicitFHIRPathStringConversion);
  }

  /**
   * Whether FHIR type names in FHIRPath is, as and ofType match whatever their case (String is FHIR.string): see
   * FHIRPathEngine.setFhirPathTypesCaseInsensitive. Strongly discouraged - other FHIRPath engines won't do this
   */
  @Deprecated(forRemoval = true)
  public boolean isFhirPathTypesCaseInsensitive() {
    checkSettings();
    return singleThreadSettings.isFhirPathTypesCaseInsensitive();
  }

  @Deprecated(forRemoval = true)
  public void setFhirPathTypesCaseInsensitive(boolean fhirPathTypesCaseInsensitive) {
    checkSettings();
    singleThreadSettings.setFhirPathTypesCaseInsensitive(fhirPathTypesCaseInsensitive);
  }

  @Deprecated(forRemoval = true)
  public List<String> getExtensionDomains() {
    checkSettings();
    return singleThreadSettings.getExtensionDomains();
  }

  @Deprecated(forRemoval = true)
  public boolean isAnyExtensionsAllowed() {
    checkSettings();
    return singleThreadSettings.isAnyExtensionsAllowed();
  }

  @Deprecated(forRemoval = true)
  public boolean isErrorForUnknownProfiles() {
    checkSettings();
    return singleThreadSettings.isErrorForUnknownProfiles();
  }

  @Deprecated(forRemoval = true)
  public void setErrorForUnknownProfiles(boolean errorForUnknownProfiles) {
    checkSettings();
    singleThreadSettings.setErrorForUnknownProfiles(errorForUnknownProfiles);
  }

  @Deprecated(forRemoval = true)
  public boolean isSuppressLoincSnomedMessages() {
    checkSettings();
    return singleThreadSettings.isSuppressLoincSnomedMessages();
  }

  @Deprecated(forRemoval = true)
  public void setAnyExtensionsAllowed(boolean anyExtensionsAllowed) {
    checkSettings();
    singleThreadSettings.setAnyExtensionsAllowed(anyExtensionsAllowed);
  }

  @Deprecated(forRemoval = true)
  public void setSuppressLoincSnomedMessages(boolean suppressLoincSnomedMessages) {
    checkSettings();
    singleThreadSettings.setSuppressLoincSnomedMessages(suppressLoincSnomedMessages);
  }

  @Deprecated(forRemoval = true)
  public IdStatus getResourceIdRule() {
    checkSettings();
    return singleThreadSettings.getResourceIdRule();
  }

  @Deprecated(forRemoval = true)
  public void setResourceIdRule(IdStatus resourceIdRule) {
    checkSettings();
    singleThreadSettings.setResourceIdRule(resourceIdRule);
  }

  @Deprecated(forRemoval = true)
  public boolean isNoBindingMsgSuppressed() {
    checkSettings();
    return singleThreadSettings.isNoBindingMsgSuppressed();
  }

  @Deprecated(forRemoval = true)
  public IResourceValidator setNoBindingMsgSuppressed(boolean noBindingMsgSuppressed) {
    checkSettings();
    singleThreadSettings.setNoBindingMsgSuppressed(noBindingMsgSuppressed);
    return this;
  }

  @Deprecated(forRemoval = true)
  public boolean isNoTerminologyChecks() {
    checkSettings();
    return singleThreadSettings.isNoTerminologyChecks();
  }

  @Deprecated(forRemoval = true)
  public IResourceValidator setNoTerminologyChecks(boolean noTerminologyChecks) {
    checkSettings();
    singleThreadSettings.setNoTerminologyChecks(noTerminologyChecks);
    return this;
  }

  @Deprecated(forRemoval = true)
  public boolean isSecurityChecks() {
    checkSettings();
    return singleThreadSettings.isSecurityChecks();
  }

  @Deprecated(forRemoval = true)
  public void setSecurityChecks(boolean securityChecks) {
    checkSettings();
    singleThreadSettings.setSecurityChecks(securityChecks);
  }

  @Deprecated(forRemoval = true)
  @Override
  public List<BundleValidationRule> getBundleValidationRules() {
    checkSettings();
    return singleThreadSettings.getBundleValidationRules();
  }

  @Deprecated(forRemoval = true)
  public boolean isNoCheckAggregation() {
    checkSettings();
    return singleThreadNoCheckAggregation;
  }

  @Deprecated(forRemoval = true)
  public void setNoCheckAggregation(boolean noCheckAggregation) {
    this.singleThreadNoCheckAggregation = noCheckAggregation;
  }

  @Deprecated(forRemoval = true)
  public boolean isAllowDoubleQuotesInFHIRPath() {
    checkSettings();
    return singleThreadSettings.isAllowDoubleQuotesInFHIRPath();
  }

  @Deprecated(forRemoval = true)
  public void setAllowDoubleQuotesInFHIRPath(boolean allowDoubleQuotesInFHIRPath) {
    checkSettings();
    singleThreadSettings.setAllowDoubleQuotesInFHIRPath(allowDoubleQuotesInFHIRPath);
  }

  @Deprecated(forRemoval = true)
  public void setQuestionnaireMode(QuestionnaireMode questionnaireMode) {
    checkSettings();
    singleThreadSettings.setQuestionnaireMode(questionnaireMode);
  }

  @Deprecated(forRemoval = true)
  public QuestionnaireMode getQuestionnaireMode() {
    checkSettings();
    return singleThreadSettings.getQuestionnaireMode();
  }

  @Deprecated(forRemoval = true)
  public boolean isWantCheckSnapshotUnchanged() {
    checkSettings();
    return singleThreadSettings.isWantCheckSnapshotUnchanged();
  }

  @Deprecated(forRemoval = true)
  public void setWantCheckSnapshotUnchanged(boolean wantCheckSnapshotUnchanged) {
    checkSettings();
    singleThreadSettings.setWantCheckSnapshotUnchanged(wantCheckSnapshotUnchanged);
  }

  @Deprecated(forRemoval = true)
  public boolean isNoUnicodeBiDiControlChars() {
    checkSettings();
    return singleThreadSettings.isNoUnicodeBiDiControlChars();
  }

  @Deprecated(forRemoval = true)
  public void setNoUnicodeBiDiControlChars(boolean noUnicodeBiDiControlChars) {
    checkSettings();
    singleThreadSettings.setNoUnicodeBiDiControlChars(noUnicodeBiDiControlChars);
  }

  @Deprecated(forRemoval = true)
  public HtmlInMarkdownCheck getHtmlInMarkdownCheck() {
    checkSettings();
    return singleThreadSettings.getHtmlInMarkdownCheck();
  }

  @Deprecated(forRemoval = true)
  public void setHtmlInMarkdownCheck(HtmlInMarkdownCheck htmlInMarkdownCheck) {
    checkSettings();
    singleThreadSettings.setHtmlInMarkdownCheck(htmlInMarkdownCheck);
  }

  @Deprecated(forRemoval = true)
  public boolean isLogProgress() {
    checkSettings();
    return singleThreadSettings.isLogProgress();
  }

  @Deprecated(forRemoval = true)
  public void setLogProgress(boolean logProgress) {
    checkSettings();
    singleThreadSettings.setLogProgress(logProgress);
  }

  @Deprecated(forRemoval = true)
  public boolean isTestMode() {
    checkSettings();
    return singleThreadSettings.isTestMode();
  }

  @Deprecated(forRemoval = true)
  public void setTestMode(boolean testMode) {
    checkSettings();
    singleThreadSettings.setTestMode(testMode);
  }

  @Deprecated(forRemoval = true)
  public boolean isExample() {
    checkSettings();
    return singleThreadExample;
  }

  @Deprecated(forRemoval = true)
  public IResourceValidator setExample(boolean example) {
    checkSettings();
    singleThreadExample = example;
    return this;
  }

  @Deprecated(forRemoval = true)
  public boolean isUnknownCodeSystemsCauseErrors() {
    checkSettings();
    return singleThreadSettings.isUnknownCodeSystemsCauseErrors();
  }

  @Deprecated(forRemoval = true)
  public void setUnknownCodeSystemsCauseErrors(boolean unknownCodeSystemsCauseErrors) {
    checkSettings();
    singleThreadSettings.setUnknownCodeSystemsCauseErrors(unknownCodeSystemsCauseErrors);
  }

  @Deprecated(forRemoval = true)
  public boolean isNoExperimentalContent() {
    checkSettings();
    return singleThreadSettings.isNoExperimentalContent();
  }

  @Deprecated(forRemoval = true)
  public void setNoExperimentalContent(boolean noExperimentalContent) {
    checkSettings();
    singleThreadSettings.setNoExperimentalContent(noExperimentalContent);
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isForPublication() {
    checkSettings();
    return singleThreadSettings.isForPublication();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setForPublication(boolean forPublication) {
    checkSettings();
    singleThreadSettings.setForPublication(forPublication);
    return this;
  }

  @Deprecated(forRemoval = true)
  @Override
  public List<UsageContext> getUsageContexts() {
    checkSettings();
    return singleThreadSettings.getUsageContexts();
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isWarnOnDraftOrExperimental() {
    checkSettings();
    return singleThreadSettings.isWarnOnDraftOrExperimental();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setWarnOnDraftOrExperimental(boolean warnOnDraftOrExperimental) {
    checkSettings();
    singleThreadSettings.setWarnOnDraftOrExperimental(warnOnDraftOrExperimental);
    return this;
  }

  @Deprecated(forRemoval = true)
  @Override
  public boolean isAllowExamples() {
    checkSettings();
    return singleThreadSettings.isAllowExamplesInReferences();
  }

  @Deprecated(forRemoval = true)
  @Override
  public void setAllowExamples(boolean value) {
    checkSettings();
    singleThreadSettings.setAllowExamplesInReferences(value);
  }

  @Deprecated(forRemoval = true)
  @Override
  public Coding getJurisdiction() {
    checkSettings();
    return singleThreadSettings.getJurisdiction();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setJurisdiction(Coding jurisdiction) {
    checkSettings();
    singleThreadSettings.setJurisdiction(jurisdiction);
    return this;
  }

  @Deprecated(forRemoval = true)
  public String getAIService() {
    checkSettings();
    return singleThreadSettings.getAiService();
  }

  @Deprecated(forRemoval = true)
  public void setAIService(String aiService) {
    checkSettings();
    singleThreadSettings.setAiService(aiService);
  }

  @Deprecated(forRemoval = true)
  public String getCacheFolder() {
    checkSettings();
    return singleThreadSettings.getCacheFolder();
  }

  @Deprecated(forRemoval = true)
  public void setCacheFolder(String cacheFolder) {
    checkSettings();
    singleThreadSettings.setCacheFolder(cacheFolder);
  }

  @Deprecated(forRemoval = true)
  public MatchetypeStatus getMatchetypeStatus() {
    checkSettings();
    return singleThreadSettings.getMatchetypeStatus();
  }

  @Deprecated(forRemoval = true)
  public void setMatchetypeStatus(MatchetypeStatus matchetypeStatus) {
    checkSettings();
    singleThreadSettings.setMatchetypeStatus(matchetypeStatus);
  }

  @Deprecated(forRemoval = true)
  @Override
  public BestPracticeWarningLevel getBestPracticeWarningLevel() {
    checkSettings();
    return singleThreadSettings.getBpWarnings();
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator setBestPracticeWarningLevel(BestPracticeWarningLevel value) {
    checkSettings();
    singleThreadSettings.setBpWarnings(value);
    return this;
  }

  @Deprecated(forRemoval = true)
  public boolean isAllowXsiLocation() {
    checkSettings();
    return singleThreadSettings.isAllowXsiLocation();
  }

  @Deprecated(forRemoval = true)
  public void setAllowXsiLocation(boolean allowXsiLocation) {
    checkSettings();
    singleThreadSettings.setAllowXsiLocation(allowXsiLocation);
  }

  @Deprecated(forRemoval = true)
  public ValidatorSettings getSettings() {
    checkSettings();
    return singleThreadSettings;
  }

}
