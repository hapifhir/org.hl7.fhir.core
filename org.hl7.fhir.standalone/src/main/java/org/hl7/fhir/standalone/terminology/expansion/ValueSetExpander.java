package org.hl7.fhir.standalone.terminology.expansion;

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
import lombok.Setter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.exceptions.NoTerminologyServiceException;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionDesignationComponent;
import org.hl7.fhir.model.core.CodeSystem.ConceptPropertyComponent;
import org.hl7.fhir.model.core.CodeSystem.PropertyComponent;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.OperationOutcome.IssueType;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.*;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.ValueSet.*;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.elementmodel.LanguageUtils;
import org.hl7.fhir.services.terminology.OpIssueCode;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.standalone.terminology.providers.CodeSystemProvider;
import org.hl7.fhir.standalone.terminology.providers.CodeSystemProviderExtension;
import org.hl7.fhir.standalone.terminology.utilities.StoredExpansionChecker;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext.TerminologyServiceProtectionException;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.standalone.terminology.validation.VSCheckerException;
import org.hl7.fhir.utilities.i18n.AcceptLanguageHeader;
import org.hl7.fhir.utilities.i18n.AcceptLanguageHeader.LanguagePreference;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.*;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.*;
import javax.annotation.Nonnull;

import static org.apache.commons.lang3.StringUtils.isNotBlank;

/*
 * Copyright (c) 2011+, HL7, Inc
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 * Neither the name of HL7 nor the names of its contributors may be used to
 * endorse or promote products derived from this software without specific
 * prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 * INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 */


public class ValueSetExpander extends ValueSetProcessBase {

  private static final int REGEX_TIMEOUT_LIMIT = 5; // regex filters only get given 5 seconds. Is that enough? to be decided

  private boolean ignoreVersionWhenMatching;
  private boolean ignoreVersionWhenMatchingSet;
  private boolean excludeSpecialCase;

  public class Token {
    private String system;
    private String code;
    public Token(String system, String code) {
      super();
      this.system = system;
      this.code = code;
    }
    public String getSystem() {
      return system;
    }
    public String getCode() {
      return code;
    }
    // a token with no system (designation=es) matches a use code from any system, or a language
    public boolean matches(Coding use) {
      return (system == null || system.equals(use.getSystem())) && code.equals(use.getCode());
    }
    public boolean matchesLang(String language) {
      return (system == null || system.equals("urn:ietf:bcp:47")) && code.equals(language);
    }
  }

  private static final boolean REPORT_VERSION_ANYWAY = true;

  private static final String VS_EXP_IMPORT_ERROR_TOO_COSTLY = null;
  
  private ValueSet focus;
  private int maxExpansionSize = 1000;
  private WorkingContext dwc = new WorkingContext();

  @Getter @Setter
  private boolean noTerminologyServer;
  private boolean copyingExpansion; // addCode: the code is being copied from an expansion
  private boolean includeAbstract = true;
  private boolean debug;
  private boolean reportingOnVersionsInContains;
  private Set<String> sources = new HashSet<>();
  // the supplements the value set that imports this one (and the request) asks for: they apply to this value set's
  // code systems, as a value set's supplements go down to the value sets it imports, but this one doesn't have to
  // use them (see importValueSet)
  private List<String> inheritedSupplements = new ArrayList<>();
  // the supplements this value set asks for itself, and the request's: requiredSupplements, before seeSupplement
  // takes the ones that have been used out of it
  private List<String> askedSupplements = new ArrayList<>();

  private AcceptLanguageHeader langs;
  private List<Token> designations = new ArrayList<>();

  public ValueSetExpander(BaseWorkerContext context, TerminologyOperationContext opContext) {
    super(context, opContext);
  }

  public ValueSetExpander(BaseWorkerContext context, TerminologyOperationContext opContext, List<String> allErrors) {
    super(context, opContext);
    this.allErrors = allErrors;
  }

  public void setMaxExpansionSize(int theMaxExpansionSize) {
    maxExpansionSize = theMaxExpansionSize;
  }
  
  private ValueSetExpansionContainsComponent addCode(WorkingContext wc, String system, String version, String code, String display, String dispLang, ValueSetExpansionContainsComponent parent, List<ConceptDefinitionDesignationComponent> designations, Parameters expParams,
      boolean isAbstract, boolean inactive, List<ValueSet> filters, boolean noInactive, boolean deprecated, List<ValueSetExpansionPropertyComponent> vsProp,
      List<ConceptPropertyComponent> csProps, CodeSystem cs, List<org.hl7.fhir.model.core.ValueSet.ConceptPropertyComponent> expProps,
      List<Extension> csExtList, List<Extension> vsExtList, ValueSetExpansionComponent exp, String vstatus) throws OperationIsTooCostly {
    opContext.deadCheck("addCode"+code);
    
    if (filters != null && !filters.isEmpty() && !filterContainsCode(filters, system, version, code, exp))
      return null;
    if (noInactive && inactive) {
      return null;
    }
    
    ValueSetExpansionContainsComponent n = new ValueSet.ValueSetExpansionContainsComponent();
    n.setSystem(system);
    n.setCode(code);
    n.setVersion(version);
    if (isAbstract) {
      n.setAbstract(true);
    }
    if (inactive) {
      n.setInactive(true);
      // A server that knows a concept is inactive says why. If the code system is more
      // specific (retired, deprecated, ...) that status is used; otherwise the concept is
      // simply inactive, and saying so is not optional - previously a concept marked only
      // with the 'inactive' property got contains.inactive but no status property at all.
      // (a code copied from an expansion that doesn't say why it's inactive is copied as it is)
      if (!copyingExpansion || !Utilities.noString(vstatus)) {
        ValueSetUtilities.addCodeProperty(focus, n, "http://hl7.org/fhir/concept-properties#status", "status",
            Utilities.noString(vstatus) ? "inactive" : vstatus);
      }
    } else if (!Utilities.noString(vstatus) && !Utilities.existsInList(vstatus.toLowerCase(), "active")) {
      ValueSetUtilities.addCodeProperty(focus, n, "http://hl7.org/fhir/concept-properties#status", "status", vstatus);
    } else if (deprecated) {
      ValueSetUtilities.setDeprecated(vsProp, n);
    }
    if (ExtensionUtilities.hasExtension(csExtList, "http://hl7.org/fhir/StructureDefinition/codesystem-label")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#label", "label", copyOf(ExtensionUtilities.getExtensionValue(csExtList, "http://hl7.org/fhir/StructureDefinition/codesystem-label")));
    }
    if (ExtensionUtilities.hasExtension(vsExtList, "http://hl7.org/fhir/StructureDefinition/valueset-label")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#label", "label", copyOf(ExtensionUtilities.getExtensionValue(vsExtList, "http://hl7.org/fhir/StructureDefinition/valueset-label")));
    }
    if (ExtensionUtilities.hasExtension(csExtList, "http://hl7.org/fhir/StructureDefinition/codesystem-conceptOrder")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#order", "order", convertToDecimal(ExtensionUtilities.getExtensionValue(csExtList, "http://hl7.org/fhir/StructureDefinition/codesystem-conceptOrder")));
    }
    if (ExtensionUtilities.hasExtension(vsExtList, "http://hl7.org/fhir/StructureDefinition/valueset-conceptOrder")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#order", "order", convertToDecimal(ExtensionUtilities.getExtensionValue(vsExtList, "http://hl7.org/fhir/StructureDefinition/valueset-conceptOrder")));
    }
    if (ExtensionUtilities.hasExtension(csExtList, "http://hl7.org/fhir/StructureDefinition/itemWeight")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#itemWeight", "weight", copyOf(ExtensionUtilities.getExtensionValue(csExtList, "http://hl7.org/fhir/StructureDefinition/itemWeight")));
    }
    if (ExtensionUtilities.hasExtension(vsExtList, "http://hl7.org/fhir/StructureDefinition/itemWeight")) {
      ValueSetUtilities.addProperty(focus, n, "http://hl7.org/fhir/concept-properties#itemWeight", "weight", copyOf(ExtensionUtilities.getExtensionValue(vsExtList, "http://hl7.org/fhir/StructureDefinition/itemWeight")));
    }
    ExtensionUtilities.copyExtensions(csExtList, n.getExtension(),
        "http://hl7.org/fhir/StructureDefinition/coding-sctdescid", 
        "http://hl7.org/fhir/StructureDefinition/rendering-style", 
        "http://hl7.org/fhir/StructureDefinition/rendering-xhtml",
        "http://hl7.org/fhir/StructureDefinition/codesystem-alternate");

    ExtensionUtilities.copyExtensions(vsExtList, n.getExtension(),
        "http://hl7.org/fhir/StructureDefinition/valueset-supplement", 
        "http://hl7.org/fhir/StructureDefinition/valueset-deprecated",
        "http://hl7.org/fhir/StructureDefinition/valueset-concept-definition",
        "http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status",
        "http://hl7.org/fhir/StructureDefinition/coding-sctdescid", 
        "http://hl7.org/fhir/StructureDefinition/rendering-style", 
        "http://hl7.org/fhir/StructureDefinition/rendering-xhtml");
    
    // display and designations
    ConceptDefinitionDesignationComponent pref = null;
    if (langs == null) {
      n.setDisplay(display);
    } else {
      if (designations == null) {
        designations = new ArrayList<>();
      } else {
        designations = new ArrayList<>(designations); // copy, so we don't mutate the source code system
      }
      // the demoted display goes first in the list, so that it takes precedence over any other designations
      // in the same language (and other servers behave that way - see test language-xform-en-multi-de-hard)
      designations.add(0, new ConceptDefinitionDesignationComponent().setLanguage(dispLang).setValue(display).setUse(new Coding().setSystem("http://terminology.hl7.org/CodeSystem/hl7TermMaintInfra").setCode("preferredForLanguage")));
      pref = findMatchingDesignation(designations);
      if (pref != null) {
        n.setDisplay(pref.getValue());
      }
    }
    boolean langMatches = langs != null && langs.matches(dispLang);
    if (!n.hasDisplay() && display != null && langs != null && (langMatches || Utilities.existsInList(langs.getSource(), "en", "en-US"))) {
      n.setDisplay(display);      
    }

    if (expParams.getParameterBool("includeDesignations") && designations != null) {
      
      for (ConceptDefinitionDesignationComponent t : designations) {
        if (t != pref && (t.hasLanguage() || t.hasUse()) && t.getValue() != null && passesDesignationFilter(t)) {
          ConceptReferenceDesignationComponent d = n.addDesignation();
          if (t.getLanguage() != null) {
            d.setLanguage(t.getLanguage().trim());
          }
          if (t.getValue() != null) {
            d.setValue(t.getValue().trim());
          }
          if (t.getUse() != null) {
            d.setUse(t.getUse().copy(Base.COPY_DATA));
          }
          for (Extension ext : t.getExtension()) {
            if (Utilities.existsInList(ext.getUrl(), "http://hl7.org/fhir/StructureDefinition/coding-sctdescid", "http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status")) {
              d.addExtension(ext.copy(Base.COPY_DATA));
            }
          }
        }
      }
    }
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      if ("property".equals(p.getName())) {
        // '*' means every property the server knows about for this concept - see the definition
        // of ValueSet.compose.property, and of the 'property' expansion parameter
        boolean allProperties = p.hasValue() && "*".equals(p.getValue().primitiveValue());
        if (csProps != null && p.hasValue()) {
          for (ConceptPropertyComponent cp : csProps) {
            if (allProperties || p.getValue().primitiveValue().equals(cp.getCode())) {
              PropertyComponent pd = cs.getProperty(cp.getCode());
              String url = pd == null ? null : pd.getUri();
              if (url == null) {
                if ("definition".equals(cp.getCode())) {
                  url = "http://hl7.org/fhir/concept-properties#definition";
                } else {
                  // ??
                }
              }
              ValueSetUtilities.addPropertyValue(focus, n, url, cp.getCode(), copyOf(cp.getValue())).copyExtensions(cp, "http://hl7.org/fhir/StructureDefinition/alternate-code-use", "http://hl7.org/fhir/StructureDefinition/alternate-code-status");
            }
          }
        }
        if (expProps != null && p.hasValue()) {
          for (org.hl7.fhir.model.core.ValueSet.ConceptPropertyComponent cp : expProps) {
            if (allProperties || p.getValue().primitiveValue().equals(cp.getCode())) {
              String url = null;
              for (ValueSetExpansionPropertyComponent t : vsProp) {
                if (t.hasCode() && t.getCode().equals(cp.getCode())) {
                  url = t.getUri();
                }
              }
              if (url == null) {
                if ("definition".equals(cp.getCode())) {
                  url = "http://hl7.org/fhir/concept-properties#definition";
                } else {
                  // TODO: try looking it up from the code system
                }
              }
              ValueSetUtilities.addPropertyValue(focus, n, url, cp.getCode(), copyOf(cp.getValue())).copyExtensions(cp, "http://hl7.org/fhir/StructureDefinition/alternate-code-use", "http://hl7.org/fhir/StructureDefinition/alternate-code-status");
            }
          }
        }        
      }
    }

    // the request's text filter: by the code, the display, or a designation (StoredExpansionChecker.passesFilter)
    if (expParams.hasParameter("filter")) {
      List<String> names = new ArrayList<>();
      if (n.hasDisplay()) {
        names.add(n.getDisplay());
      }
      if (display != null) {
        names.add(display);
      }
      if (designations != null) {
        for (ConceptDefinitionDesignationComponent d : designations) {
          if (d.getValue() != null) {
            names.add(d.getValue());
          }
        }
      }
      if (!StoredExpansionChecker.passesFilter(expParams.getParameterString("filter"), code, names)) {
        return null;
      }
    }

    String s = key(n);
    if (wc.getExcludeKeys().contains(s)) {
      return null;
    } else if (wc.getMap().containsKey(s)) {
      wc.setCanBeHierarchy(false);
    } else {
      wc.getCodes().add(n);
      wc.getMap().put(s, n);
//      if (wc == dwc && wc.getTotal() > maxExpansionSize) {
//        if (wc.getOffset()+wc.getCount() > 0 && wc.getTotal() > wc.getOffset()+wc.getCount()) {
//          wc.setTotal(-1);
//          throw new EFinished();
//        }
//        throw failCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY, focus.getUrl(), ">" + Integer.toString(maxExpansionSize)));
//      }
    }
    if (wc.isCanBeHierarchy() && parent != null) {
      parent.getContainsList().add(n);
    } else if (!wc.getRootMap().containsKey(s)) {
      wc.getRootMap().put(s, n);
      wc.getRoots().add(n);
    }
    return n;
  }

  /**
   * Where the value set gives its own display for a code it lists, that is the display in the expansion,
   * and the code system's display - the one a Coding made from the expansion uses - is returned with it
   * as a designation (use SNOMED CT 900000000000549004, acceptable). (Not when the value set's display is
   * in another language: then it isn't standing in for the code system's display.)
   */
  private void addCodeSystemDisplay(ValueSetExpansionContainsComponent n, String vsDisplay, String csDisplay, String vsLang, String csLang) {
    if (n == null || Utilities.noString(vsDisplay) || Utilities.noString(csDisplay) || vsDisplay.equals(csDisplay) || !vsDisplay.equals(n.getDisplay())) {
      return;
    }
    String vl = Utilities.noString(vsLang) ? csLang : vsLang;
    if (!Utilities.noString(vl) && !Utilities.noString(csLang) && !vl.equals(csLang)) {
      return;
    }
    for (ConceptReferenceDesignationComponent d : n.getDesignationList()) {
      if (ValueSetUtilities.isCodeSystemDisplay(d) && csDisplay.equals(d.getValue())) {
        return; // already there (a code listed more than once)
      }
    }
    ConceptReferenceDesignationComponent d = new ConceptReferenceDesignationComponent();
    if (!Utilities.noString(csLang)) {
      d.setLanguage(csLang);
    }
    d.setUse(ValueSetUtilities.codeSystemDisplayUse());
    d.setValue(csDisplay);
    n.getDesignationList().add(0, d);
  }

  private String findParamValue(List<ValueSetExpansionParameterComponent> list, String name) {
    for (ValueSetExpansionParameterComponent p : list) {
      if (name.equals(p.getName()) && p.hasValue()) {
        return p.getValue().primitiveValue();
      }
    }
    return null;
  }

  /**
   * The expansion is frozen when it is cached (see ValueSetExpansionOutcome), and everything in it with it. So what
   * comes from a code system, a value set, another expansion or the parameters is copied into it: put in as it is, that
   * part of the resource it came from would be frozen too
   */
  private static DataType copyOf(DataType v) {
    return v == null ? null : v.copy(Base.COPY_DATA);
  }

  private DataType convertToDecimal(DataType v) {
    if (v == null) {
      return null;
    } 
    if (v instanceof DecimalType) {
      return copyOf(v);
    } 
    if (v instanceof IntegerType) {
      return new DecimalType(((IntegerType) v).asStringValue());
    }
    return null;
  }

  private boolean passesDesignationFilter(ConceptDefinitionDesignationComponent d) {
    if (designations.isEmpty()) {
      return true;
    }
    for (Token t : designations) {
      boolean tokenMatchesUse = d.hasUse() && t.matches(d.getUse());
      if (tokenMatchesUse || t.matchesLang(d.getLanguage())) {
        return true;
      }
      for (Coding c : d.getAdditionalUseList()) {
        boolean tokenMatchesCoding = t.matches(c);
        if (tokenMatchesCoding) {
          return true;
        }
      }
    }
    return false;
  }

  private ConceptDefinitionDesignationComponent findMatchingDesignation(List<ConceptDefinitionDesignationComponent> designations) {
    if (langs == null) {
      return null;
    }
    // we have a list of languages in priority order 
    // we have a list of designations in no order 
    // language exact match is preferred
    // display is always preferred
    
    for (LanguagePreference lang : langs.getLangs()) {
      if (lang.getValue() > 0) {
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, false) && LanguageUtils.langsMatchExact(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, false) && LanguageUtils.langsMatch(lang.getLang(), cd.getLanguage())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, false) && LanguageUtils.langsMatch(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, true) && LanguageUtils.langsMatchExact(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, true) && LanguageUtils.langsMatch(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (isDisplay(cd, true) && LanguageUtils.langsMatch(lang.getLang(), cd.getLanguage())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (LanguageUtils.langsMatchExact(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (LanguageUtils.langsMatch(cd.getLanguage(), lang.getLang())) {
            return cd;
          }
        }
        for (ConceptDefinitionDesignationComponent cd : designations) {
          if (LanguageUtils.langsMatch(lang.getLang(), cd.getLanguage())) {
            return cd;
          }
        }
      }
    }
    return null;
  }

  private boolean isDisplay(ConceptDefinitionDesignationComponent cd, boolean def) {
    return (def && !cd.hasUse())
      || (cd.hasUse() && cd.getUse().is("http://terminology.hl7.org/CodeSystem/hl7TermMaintInfra", "preferredForLanguage"))
      || (cd.hasUse() && cd.getUse().is("http://terminology.hl7.org/CodeSystem/designation-usage", "display"));
  }

  private boolean filterContainsCode(List<ValueSet> filters, String system, String version, String code, ValueSetExpansionComponent exp) {
    for (ValueSet vse : filters) {
      checkCanonical(exp, vse, focus);
      if (expansionContainsCode(vse.getExpansion().getContainsList(), system, version, code))
        return true;
    }
    return false;
  }

  private boolean expansionContainsCode(List<ValueSetExpansionContainsComponent> contains, String system, String version, String code) {
    for (ValueSetExpansionContainsComponent cc : contains) {
      if (system.equals(cc.getSystem()) && (version == null || cc.getVersion() == null || version.equals(cc.getVersion())) && code.equals(cc.getCode()))
        return true;
      if (expansionContainsCode(cc.getContainsList(), system, version, code))
        return true;
    }
    return false;
  }

  private ConceptDefinitionDesignationComponent getMatchingLang(List<ConceptDefinitionDesignationComponent> list, AcceptLanguageHeader langs) {
    for (ConceptDefinitionDesignationComponent t : list) {
      if (LanguageUtils.langsMatchExact(langs, t.getLanguage())) {
        return t;
      }
    }
    for (ConceptDefinitionDesignationComponent t : list) {
      if (LanguageUtils.langsMatch(langs, t.getLanguage())) {
        return t;
      }
    }
    return null;
  }

  private void addCodeAndDescendents(WorkingContext wc, ValueSetExpansionContainsComponent focus, ValueSetExpansionContainsComponent parent, Parameters expParams, List<ValueSet> filters, boolean noInactive, List<ValueSetExpansionPropertyComponent> vsProps, ValueSet vsSrc, ValueSetExpansionComponent exp, String langDisplay)  throws FHIRException, OperationIsTooCostly {
    opContext.deadCheck("addCodeAndDescendents");
    focus.checkNoModifiers("Expansion.contains", "expanding");
    ValueSetExpansionContainsComponent np = null;
    for (String code : getCodesForConcept(focus, expParams)) {
      String vstatus = determineStatus(vsSrc, focus);
      copyingExpansion = true;
      ValueSetExpansionContainsComponent t;
      try {
        t = addCode(wc, focus.getSystem(), focus.hasVersion() ? focus.getVersion() : usedVersion(vsSrc.getExpansion(), focus.getSystem()), code, focus.getDisplay(), langDisplay, parent,
             convert(focus.getDesignationList()), expParams, focus.getAbstract(), focus.getInactive(), filters, noInactive, false,
          vsProps, makeCSProps(focus.getExtensionString(ExtensionDefinitions.EXT_DEFINITION), null), null, focus.getPropertyList(), null, focus.getExtension(), exp, vstatus);
      } finally {
        copyingExpansion = false;
      }
      if (np == null) {
        np = t;
      }
    }
    for (ValueSetExpansionContainsComponent c : focus.getContainsList())
      addCodeAndDescendents(wc, c, np, expParams, filters, noInactive, vsProps, vsSrc, exp, langDisplay);
  }

  private String determineStatus(ValueSet vs, ValueSetExpansionContainsComponent focus) {
    String vstatus = ValueSetUtilities.getProperty(vs.getExpansion().getPropertyList(), focus, "status", "http://hl7.org/fhir/concept-properties#status");
    if (vstatus == null) {
      vstatus = focus.getExtensionString(ExtensionDefinitions.EXT_STANDARDS_STATUS);
    }
    return vstatus;
  }

  private String getLang(ValueSet vsSrc) {
    if (vsSrc.hasLanguage()) {
      return vsSrc.getLanguage();
    }
    for (ValueSetExpansionParameterComponent p : vsSrc.getExpansion().getParameterList()) {
      if ("displayLanguage".equals(p.getName()) && p.hasValue()) {
        return p.getValue().primitiveValue();
      }
    }
    return null;
  }

  private List<ConceptPropertyComponent> makeCSProps(String definition, List<ConceptPropertyComponent> list) {
    List<ConceptPropertyComponent> res = new ArrayList<>();
    if (!Utilities.noString(definition)) {
      res.add(new ConceptPropertyComponent(null, "definition", new StringType(definition)));
    }
    if (list != null) {
      res.addAll(list);
    }
    return res;
  }

  private List<String> getCodesForConcept(ValueSetExpansionContainsComponent focus, Parameters expParams) {
    List<String> codes = new ArrayList<>();
    codes.add(focus.getCode());
    for (org.hl7.fhir.model.core.ValueSet.ConceptPropertyComponent p : focus.getPropertyList()) {
      if ("alternateCode".equals(p.getCode()) && (altCodeParams.passes(p.getExtension())) && p.hasValue() && p.getValue().isPrimitive()) {
        codes.add(p.getValue().primitiveValue());        
      }
    }
    return codes;
  }

  private List<ConceptDefinitionDesignationComponent> convert(List<ConceptReferenceDesignationComponent> designations) {
    List<ConceptDefinitionDesignationComponent> list = new ArrayList<ConceptDefinitionDesignationComponent>();
    for (ConceptReferenceDesignationComponent d : designations) {
      ConceptDefinitionDesignationComponent n = new ConceptDefinitionDesignationComponent();
      n.setLanguage(d.getLanguage());
      if (d.hasUse()) {
        n.setUse(d.getUse());
      }
      n.setValue(d.getValue());
      list.add(n);
    }
    return list;
  }

  private void addCodeAndDescendents(WorkingContext wc, CodeSystem cs, String system, String version, ConceptDefinitionComponent def, ValueSetExpansionContainsComponent parent, Parameters expParams, List<ValueSet> filters,
                                     ConceptDefinitionComponent exclusion, ConceptFilter filterFunc, boolean noInactive, List<ValueSetExpansionPropertyComponent> vsProps, List<WorkingContext> otherFilters, ValueSetExpansionComponent exp, int depth)  throws FHIRException, OperationIsTooCostly {
    opContext.deadCheck("addCodeAndDescendents");
    def.checkNoModifiers("Code in Code System", "expanding");
    if (exclusion != null) {
      if (exclusion.getCode().equals(def.getCode()))
        return; // excluded.
    }
    ValueSetExpansionContainsComponent np = null;
    boolean abs = CodeSystemUtilities.isNotSelectable(cs, def);
    boolean inc = CodeSystemUtilities.isInactive(cs, def);
    boolean dep = CodeSystemUtilities.isDeprecated(cs, def, false);
    String vstatus = determineStatus(cs, def);
    if ((includeAbstract || !abs)  && filterFunc.includeConcept(cs, def) && passesOtherFilters(otherFilters, cs, def.getCode())) {
      for (String code : getCodesForConcept(def, expParams)) {
        ValueSetExpansionContainsComponent t = addCode(wc, system, version, code, def.getDisplay(), cs.getLanguage(), parent, withLanguage(cs, def.getDesignationList()), expParams,
          abs, inc, filters, noInactive, dep, vsProps, makeCSProps(def.getDefinition(), def.getPropertyList()), cs,
          null, def.getExtension(), null, exp, vstatus) ;
        if (np == null) {
          np = t;
        }
      }
    }
    if (depth > 0) {
      for (ConceptDefinitionComponent c : def.getConceptList()) {
        addCodeAndDescendents(wc, cs, system, version, c, np, expParams, filters, exclusion, filterFunc, noInactive, vsProps, otherFilters, exp, depth-1);
      }
      if (def.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) def.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK);
        for (ConceptDefinitionComponent c : children)
          addCodeAndDescendents(wc, cs, system, version, c, np, expParams, filters, exclusion, filterFunc, noInactive, vsProps, otherFilters, exp, depth-1);
      }
    }
  }

  private String determineStatus(CodeSystem cs, ConceptDefinitionComponent def) {
    String vstatus = CodeSystemUtilities.getStatus(cs, def);
    if (vstatus == null) {
      vstatus = def.getExtensionString(ExtensionDefinitions.EXT_STANDARDS_STATUS);
    }
    return vstatus;
  }

  private void excludeCodeAndDescendents(WorkingContext wc, CodeSystem cs, String system, String version, ConceptDefinitionComponent def, Parameters expParams, List<ValueSet> filters,
      ConceptDefinitionComponent exclusion, ConceptFilter filterFunc, List<WorkingContext> otherFilters, ValueSetExpansionComponent exp, int depth)  throws FHIRException, OperationIsTooCostly {
    opContext.deadCheck("excludeCodeAndDescendents");
    def.checkNoModifiers("Code in Code System", "expanding");
    if (exclusion != null) {
      if (exclusion.getCode().equals(def.getCode()))
        return; // excluded.
    }
    boolean abs = CodeSystemUtilities.isNotSelectable(cs, def);
    if ((includeAbstract || !abs)  && filterFunc.includeConcept(cs, def) && passesOtherFilters(otherFilters, cs, def.getCode())) {
      for (String code : getCodesForConcept(def, expParams)) {
        if (!(filters != null && !filters.isEmpty() && !filterContainsCode(filters, system, version, code, exp)))
          excludeCode(wc, system, cs.getVersion(), code);
      }
    }
    if (depth > 0) {
      for (ConceptDefinitionComponent c : def.getConceptList()) {
        excludeCodeAndDescendents(wc, cs, system, version, c, expParams, filters, exclusion, filterFunc, otherFilters, exp, depth -1);
      }
      if (def.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) def.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK);
        for (ConceptDefinitionComponent c : children)
          excludeCodeAndDescendents(wc, cs, system, version, c, expParams, filters, exclusion, filterFunc, otherFilters, exp, depth -1);
      }
    }
  }

  private List<String> getCodesForConcept(ConceptDefinitionComponent focus, Parameters expParams) {
    List<String> codes = new ArrayList<>();
    codes.add(focus.getCode());
    for (ConceptPropertyComponent p : focus.getPropertyList()) {
      if ("alternateCode".equals(p.getCode()) && (altCodeParams.passes(p.getExtension())) && p.hasValue() && p.getValue().isPrimitive()) {
        codes.add(p.getValue().primitiveValue());        
      }
    }
    return codes;
  }

  private static boolean hasUse(ConceptPropertyComponent p, List<String> uses) {
    for (Extension ext : p.getExtensionsByUrl(ExtensionDefinitions.EXT_CS_ALTERNATE_USE)) {
      if (ext.hasValueCoding() && Utilities.existsInList(ext.getValueCoding().getCode(), uses)) {
        return true;
      }
    }
    return false;
  }

  

  private void addCodes(ValueSetExpansionComponent expand, List<ValueSetExpansionParameterComponent> params, Parameters expParams, List<ValueSet> filters, boolean noInactive, List<ValueSetExpansionPropertyComponent> vsProps, ValueSet vsSrc, ValueSetExpansionComponent exp) throws OperationIsTooCostly, FHIRException {
    if (expand != null) {
      if (expand.getContainsList().size() > maxExpansionSize)
        throw failAsTooCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY, vsSrc.getUrl(), ">" + Integer.toString(expand.getContainsList().size())));
      for (ValueSetExpansionParameterComponent p : expand.getParameterList()) {
        if (!existsInParams(params, p.getName(), p.getValue()))
          params.add(p);
      }
      
      copyImportContains(expand.getContainsList(), null, expParams, filters, noInactive, vsProps, vsSrc, exp);
    }
  }

  private void excludeCode(WorkingContext wc, String theSystem, String theVersion, String theCode) {

    ValueSetExpansionContainsComponent n = new ValueSet.ValueSetExpansionContainsComponent();
    n.setSystem(theSystem);
    n.setVersion(theVersion);
    n.setCode(theCode);
    String s = key(n);
    wc.getExcludeKeys().add(s);
  }

  private void excludeCodes(WorkingContext wc, ConceptSetComponent exc, Parameters expParams, ValueSetExpansionComponent exp, ValueSet vs, String vspath) throws FHIRException, FileNotFoundException, OperationIsTooCostly, IOException {
    opContext.deadCheck("excludeCodes");
    checkUnknownModifiers(exc, vspath);
    for (int i = 0; i < exc.getFilterList().size(); i++) {
      checkUnknownModifiers(exc.getFilterList().get(i), vspath + ".filter[" + i + "]");
    }
    if (!excludeSpecialCase && exc.hasSystem() && exc.getConceptList().size() == 0 && exc.getFilterList().size() == 0 && exc.getValueSetList().size() == 0) {
      wc.getExcludeSystems().add(exc.getSystem());
      return;
    }
    List<ValueSet> imports = new ArrayList<ValueSet>();
    for (UriType imp : exc.getValueSetList()) {
      imports.add(importValueSetForExclude(wc, imp.getValue(), imp, exp, expParams, false, vs));
    }
    if (!exc.hasSystem()) {
      if (imports.isEmpty()) // though this is not supposed to be the case
        return;
      ValueSet base = imports.get(0);
      checkCanonical(exp, base, focus);
      imports.remove(0);
      checkValueSetModifiers(base, true);
      excludeImport(wc, base.getExpansion(), base.getExpansion().getContainsList(), imports, exp, null);
      return;
    }
    String sv = exc.getSystem() + (exc.hasVersion() ? "#" + exc.getVersion() : "");
    if (dwc.getCountIncompleteSystems().contains(sv)) {
      dwc.setNoTotal(true);
    }

    CodeSystem cs = context.fetchSupplementedCodeSystem(exc.getSystem(), ExtensionUtilities.getVersionResolutionRules(exc), exc.getVersion(), new ArrayList<>(), vs);
    checkCodeSystemModifiers(cs);
    boolean canExpandLocally = cs != null
        && !ValueSetUtilities.isServerSide(exc.getSystem())
        && (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT);
    if (!canExpandLocally) {
      if (cs == null && noTerminologyServer) {
        throw failWithIssue(IssueType.NOTFOUND, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_EXP, exc.getSystem());
      }
      ValueSetExpansionOutcome vse = context.expandVS(new TerminologyOperationDetails(requiredSupplements), exc, false, false);
      ValueSet valueset = vse.getValueset();
      if (valueset == null)
        throw createTerminologyServiceException("Error Expanding ValueSet: " + vse.getError());
      if (valueset.hasUserData(UserDataNames.VS_EXPANSION_SOURCE)) {
        sources.add(valueset.getUserString(UserDataNames.VS_EXPANSION_SOURCE));
      }
      excludeCodes(wc, valueset.getExpansion());
      return;
    }
    UriType u = new UriType(cs.getUrl() + (cs.hasVersion() ? "|"+cs.getVersion() : ""));
    if (!existsInParams(exp.getParameterList(), "used-codesystem", u))
      exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-codesystem").setValue(u));

    if (exc.getValueSetList().isEmpty() && exc.getConceptList().isEmpty() && exc.getFilterList().isEmpty()) {
      for (var cd : cs.getConceptList()) {
        excludeCodeAndDescendents(wc, cs, cs.getUrl(), cs.getVersion(), cd,null, imports, null, new AllConceptsFilter(allErrors), new ArrayList<>(), exp, Integer.MAX_VALUE);
      }
    } else if (exc.getConceptList().isEmpty() && exc.getFilterList().isEmpty()) {
      ValueSet base = imports.get(0);
      checkCanonical(exp, base, focus);
      imports.remove(0);
      checkValueSetModifiers(base, true);
      excludeImport(wc, base.getExpansion(), base.getExpansion().getContainsList(), imports, exp, null);
    }
    for (ConceptReferenceComponent c : exc.getConceptList()) {
      if (imports.isEmpty() || filterContainsCode(imports, exc.getSystem(), exc.getVersion(), c.getCode(), exp)) {
        // excluded as the code system has it (as an include puts it in the expansion): a code
        // system that isn't case sensitive may have the code in another case than the value set
        excludeCode(wc, exc.getSystem(), cs.getVersion(), codeSystemForm(cs, c.getCode()));
      }
    }

    if (exc.getFilterList().size() > 0) {
      if (cs.getContent() == CodeSystemContentMode.FRAGMENT) {
        addFragmentWarning(exp, cs);
      }
      List<WorkingContext> filters = new ArrayList<>();
      for (int i = 1; i < exc.getFilterList().size(); i++) {
        WorkingContext wc1 = new WorkingContext();
        filters.add(wc1);
        processFilter(exc, exp, expParams, null, cs, false, exc.getFilterList().get(i), wc1, null, true, vspath + ".filter[" + i + "]");
      }
      ConceptSetFilterComponent fc = exc.getFilterList().get(0);
      WorkingContext wc1 = dwc;
      processFilter(exc, exp, expParams, imports, cs, false, fc, wc1, filters, true, vspath + ".filter[0]");
    }
  }

  private void excludeImport(WorkingContext wc, ValueSetExpansionComponent src, List<ValueSetExpansionContainsComponent> list, List<ValueSet> imports, ValueSetExpansionComponent exp, String system) {
    opContext.deadCheck("excludeImport");

    for (ValueSetExpansionContainsComponent c : list) {
      c.checkNoModifiers("Imported Expansion in Code System", "expanding");
      if ((imports.isEmpty() || !filterContainsCode(imports, c.getSystem(), c.getVersion(), c.getCode(), exp)) && (system == null || system.equals(c.getSystem()))) {
        excludeImportedCode(wc, src, c);
      }
      excludeImport(wc, src, c.getContainsList(), imports, exp, system);
    }
  }

  private void excludeCodes(WorkingContext wc, ValueSetExpansionComponent expand) {
    opContext.deadCheck("excludeCodes");
    for (ValueSetExpansionContainsComponent c : expand.getContainsList()) {
      excludeImportedCode(wc, expand, c);
    }
  }

  /**
   * Exclude a code taken from another expansion. The exclusion key includes the code system
   * version, but an expansion only reports versions in contains when they differ, so the code
   * usually arrives without one - and would then never match the (versioned) codes being
   * included. In that case the version is taken from the expansion's used-codesystem
   * parameter(s); if it used several versions of the system, the code is excluded in each
   */
  private void excludeImportedCode(WorkingContext wc, ValueSetExpansionComponent src, ValueSetExpansionContainsComponent c) {
    if (c.hasVersion() || src == null) {
      excludeCode(wc, c.getSystem(), c.getVersion(), c.getCode());
      return;
    }
    boolean done = false;
    for (ValueSetExpansionParameterComponent p : src.getParameterList()) {
      if ("used-codesystem".equals(p.getName()) && p.hasValue()) {
        String v = p.getValue().primitiveValue();
        if (v != null && c.getSystem() != null && v.startsWith(c.getSystem() + "|")) {
          excludeCode(wc, c.getSystem(), v.substring(c.getSystem().length() + 1), c.getCode());
          done = true;
        }
      }
    }
    if (!done) {
      excludeCode(wc, c.getSystem(), c.getVersion(), c.getCode());
    }
  }

  /**
   * An expansion only reports versions in contains when they differ, so a code from a server
   * expansion usually arrives without one - and then its key wouldn't match the exclusion keys,
   * which do have versions (see excludeImportedCode). If the expansion used a single version
   * of the code system, that's the version of the code; if it used several, it can't be known
   */
  private String usedVersion(ValueSetExpansionComponent src, String system) {
    String res = null;
    if (src != null && system != null) {
      for (ValueSetExpansionParameterComponent p : src.getParameterList()) {
        if ("used-codesystem".equals(p.getName()) && p.hasValue()) {
          String v = p.getValue().primitiveValue();
          if (v != null && v.startsWith(system + "|")) {
            if (res != null) {
              return null;
            }
            res = v.substring(system.length() + 1);
          }
        }
      }
    }
    return res;
  }

  /**
   * the parameters a server reports about what it did (as opposed to the parameters of the request, which it echoes)
   */
  private boolean isExpansionResultParameter(String name) {
    return name.startsWith("used-") || name.startsWith("warning-") || "version".equals(name);
  }

  private boolean existsInParams(List<ValueSetExpansionParameterComponent> params, String name, DataType value) {
    for (ValueSetExpansionParameterComponent p : params) {
      if (p.getName().equals(name) && PrimitiveType.compareDeep(p.getValue(), value, false)) {
        return true;
      }
    }
    return false;
  }

  public ValueSetExpansionOutcome expand(ValueSet source, Parameters expParams) {
    allErrors.clear();
    try {
      opContext.seeContext(contextName(source));
      
      return expandInternal(source, expParams);
    } catch (NoTerminologyServiceException e) {
      // well, we couldn't expand, so we'll return an interface to a checker that can check membership of the set
      // that might fail too, but it might not, later.
      return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.NOSERVICE, allErrors, false);
    } catch (CodeSystemProviderExtension e) {
      // well, we couldn't expand, so we'll return an interface to a checker that can check membership of the set
      // that might fail too, but it might not, later.
      return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.INTERNAL_ERROR, allErrors, false);
    } catch (TerminologyServiceProtectionException e) {
      if (opContext.isOriginal()) {
        return new ValueSetExpansionOutcome(e.getMessage(), e.getError(), allErrors, false, e.getMsgId(), e.getCode());
      } else {
        throw e;
      }
    } catch (OperationIsTooCostly e) {
      // the tx-issue-type is what a client keys on; the error class only reaches the
      // OperationOutcome as the FHIR issue type, which does not say this was a limit
      return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.TOO_COSTLY, allErrors, false,
          I18nConstants.VALUESET_TOO_COSTLY, OpIssueCode.TooCostly);
    } catch (UnknownValueSetException e) {
      return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.VALUESET_UNKNOWN, allErrors, false);
    } catch (VSCheckerException e) {
      // the failure may well be because of a supplement with the url of the code system
      List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
      if (e.getIssues() != null) {
        issues.addAll(e.getIssues());
      }
      addSameUrlSupplementIssues(issues);
      return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.UNKNOWN, allErrors, issues);
    } catch (TerminologyServiceException e) {
      if (e.getOutcome() != null) {
        return (ValueSetExpansionOutcome) e.getOutcome();
      } else {
        return new ValueSetExpansionOutcome(e.getMessage(), TerminologyServiceErrorClass.UNKNOWN, allErrors, true);
      }
    } catch (Exception e) {
      if (debug) {
        e.printStackTrace();
      }
      return new ValueSetExpansionOutcome(e.getMessage() == null ? e.getClass().getName() : e.getMessage(), TerminologyServiceErrorClass.UNKNOWN, allErrors, e instanceof EFhirClientException || e instanceof TerminologyServiceException);
    }
  }

  public ValueSetExpansionOutcome expandInternal(ValueSet source, Parameters expParams) throws FHIRException, FileNotFoundException, OperationIsTooCostly, IOException, CodeSystemProviderExtension {
    if (expParams == null)
      expParams = makeDefaultExpansion();
    altCodeParams.seeParameters(expParams);
    altCodeParams.seeValueSet(source);
    // A stored expansion is used when the compose can't be (see storedExpansionIsTheAnswer); then a modifier
    // extension in the compose doesn't matter
    boolean useStored = storedExpansionIsTheAnswer(source, noTerminologyServer || context.isNoTerminologyServer(), expParams);
    checkValueSetModifiers(source, useStored);
    focus = source.copy(Base.COPY_NOTHING);
    focus.setIdBase(null);
    focus.setExpansion(new ValueSet.ValueSetExpansionComponent());
    focus.getExpansion().setTimestampElement(DateTimeType.now());
    focus.getExpansion().setIdentifier(Factory.createUUID()); 
    checkCanonical(focus.getExpansion(), focus, focus);
    // the parameters the value set declares have to be in expParams, not just echoed, or they don't take effect
    expParams = mergeComposeParameters(source, expParams);
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      processParameter(p.getName(), p.getValue());
    }
    expParams = checkComposeProperties(source, expParams);
    for (Extension s : focus.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (s.hasValue() && s.getValue().primitiveValue() != null) {
        requiredSupplements.add(s.getValue().primitiveValue());
        askedSupplements.add(s.getValue().primitiveValue());
      }
    }
    if (langs == null && focus.hasLanguage()) {
      langs = new AcceptLanguageHeader(focus.getLanguage(), true);
    }

    // The stored expansion is used as an expansion made with the parameters it records: the request's count,
    // offset, filter, activeOnly, excludeNotForUI and excludeNested are applied to it, and the rest must match
    // (StoredExpansionChecker). If they don't, there's no answer: the request is refused
    if (useStored) {
      StoredExpansionChecker.Problem problem = StoredExpansionChecker.problem(source, StoredExpansionChecker.Request.fromParameters(expParams), true, this::versionsMatch);
      if (problem != null) {
        throw failWithRequestIssue(IssueType.NOTSUPPORTED, OpIssueCode.VSProcessing, null, problem.getMsgId(), problem.params(StoredExpansionChecker.label(source)));
      }
    }
    try {
      if (useStored) {
        handleStored(source.getExpansion(), expParams);
      } else if (source.hasCompose()) {
        //        ExtensionUtilities.stripExtensions(focus.getCompose()); - disabled 23/05/2023 GDG - why was this ever thought to be a good idea?
        handleCompose(source.getCompose(), focus.getExpansion(), expParams, source.getUrl(), focus.getExpansion().getExtension(), source);
      }
    } catch (EFinished e) {
      // nothing - we intended to trap this here
    }

    if (dwc.getCount() > maxExpansionSize && dwc.getOffsetParam() + dwc.getCountParam() == 0) {
      if (dwc.isNoTotal()) {
        throw failAsTooCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY, focus.getVersionedUrl(), ">" + MessageFormat.format("{0,number,#}", maxExpansionSize)));
      } else {
        // the size is known, so say it (as the other servers do); the message id reported is still VALUESET_TOO_COSTLY
        throw failAsTooCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY_COUNT, focus.getVersionedUrl(), MessageFormat.format("{0,number,#}", maxExpansionSize), MessageFormat.format("{0,number,#}", dwc.getCount())));
      }
    } else if (dwc.isCanBeHierarchy() && ((dwc.getCountParam() == 0) || dwc.getCountParam() > dwc.getCodes().size())) {
      for (ValueSetExpansionContainsComponent c : dwc.getRoots()) {
        focus.getExpansion().getContainsList().add(c);
      }
    } else {
      int i = 0;
      int cc = 0;
      for (ValueSetExpansionContainsComponent c : dwc.getCodes()) {
        c.getContainsList().clear(); // make sure any hierarchy is wiped
        if (dwc.getMap().containsKey(key(c)) && (includeAbstract || !c.getAbstract())) { // we may have added abstract codes earlier while we still thought it might be heirarchical, but later we gave up, so now ignore them
          if (dwc.getOffsetParam() == 0 || i >= dwc.getOffsetParam()) {
            focus.getExpansion().getContainsList().add(c);
            cc++;
            if (cc == dwc.getCountParam()) {
              break;
            }
          }
          i++;
        }
      }
    }
    if (dwc.isNoContent()) {
      focus.getExpansion().getContainsList().clear();
    }

    // the properties the expansion declares are the ones the codes it returns use
    Set<String> usedProperties = new HashSet<>();
    propertiesUsed(focus.getExpansion().getContainsList(), usedProperties);
    focus.getExpansion().getPropertyList().removeIf(p -> !usedProperties.contains(p.getCode()));

    if (!reportingOnVersionsInContains) {
      stripVersions(focus.getExpansion().getContainsList());
    }

    if (dwc.hasOffsetParam()) {
      focus.getExpansion().setOffset(dwc.getOffsetParam());
    }
    if (!dwc.isNoTotal()) {
      focus.getExpansion().setTotal(dwc.getStatedTotal());
    }
    List<String> missingSupplements = checkForMissingSupplements();
    if (!missingSupplements.isEmpty()) {
      OperationOutcomeIssueComponent issue = new OperationOutcomeIssueComponent();
      issue.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType("VALUESET_SUPPLEMENT_MISSING"));
      issue.setSeverity(OperationOutcome.IssueSeverity.ERROR);
      issue.setCode(IssueType.BUSINESSRULE);
      issue.getDetails().setText(context.formatMessagePlural(missingSupplements.size(), I18nConstants.VALUESET_SUPPLEMENT_MISSING, CommaSeparatedStringBuilder.build(missingSupplements)));
      issue.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-found", null);
      List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
      issues.add(issue);
      addSameUrlSupplementIssues(issues);
      return new ValueSetExpansionOutcome(issue.getDetails().getText(), TerminologyServiceErrorClass.BUSINESS_RULE, allErrors, issues);
    }
    addExpansionIssues(sameUrlSupplementIssues());
    if (!expParams.hasParameter("includeDefinition") || !expParams.getParameterBool("includeDefinition")) {
      focus.setCompose(null);
      focus.getExtension().clear();
      focus.setPublisher(null);
      focus.setDescription(null);
      focus.setPurpose(null);
      focus.getContactList().clear();
      focus.setCopyright(null);
      focus.setText(null);
    }
    return new ValueSetExpansionOutcome(focus);
  }

  private static Parameters checkComposeProperties(ValueSet source, Parameters expParams) {
    // ValueSet.compose.property names the properties to return "if the client doesn't ask for any
    // particular properties", so it is only consulted when the request named none
    if (source.hasCompose() && !source.getCompose().getPropertyList().isEmpty() && !expParams.hasParameter("property")) {
      expParams = expParams.copy(Base.COPY_NOTHING);
      for (StringType t : source.getCompose().getPropertyList()) {
        expParams.addParameter("property", new StringType(t.getValue()));
      }
    }
    return expParams;
  }

  /**
   * The expansion parameters a value set declares in its compose (valueset-expansion-parameter) are defaults for
   * the expansion: the request's parameters win, as far as they can (see ExpansionParameterRules) - a repeating one
   * adds to the value set's, and any other replaces the value set's value (for a url|version parameter, its value for
   * the same url). Returns expParams unchanged if the value set declares none, else a copy with them added
   */
  private Parameters mergeComposeParameters(ValueSet source, Parameters expParams) {
    List<Extension> exts = source.getCompose().getExtensionsByUrl(ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD);
    if (exts.isEmpty()) {
      return expParams;
    }
    Parameters res = expParams.copy(Base.COPY_NOTHING);
    for (Extension ext : exts) {
      String name = ext.getExtensionString("name");
      Extension value = ext.getExtensionByUrl("value");
      if (name != null && value != null && value.hasValue() && !inRequest(expParams, name, value.getValue().primitiveValue())) {
        res.addParameter().setName(name).setValue(value.getValue().copy(Base.COPY_DATA));
      }
    }
    return res;
  }

  /** whether the request has a parameter that takes the place of this one (see ExpansionParameterRules.replaces) */
  private boolean inRequest(Parameters expParams, String name, String value) {
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      if (ExpansionParameterRules.replaces(p.getName(), p.hasValue() ? p.getValue().primitiveValue() : null, name, value)) {
        return true;
      }
    }
    return false;
  }

  private void processParameter(String name, DataType value) {
    if (value == null || value.primitiveValue() == null) {
      return;
    }
    if (Utilities.existsInList(name, "default-valueset-version")) {
      boolean found = false;
      for (var p : focus.getExpansion().getParameterList()) {
        if (p.getName().equals(name) && p.getValue().primitiveValue().equals(value.primitiveValue())) {
          found = true;
        }
      }
      if (!found) {
        focus.getExpansion().addParameter().setName(name).setValue(new UriType(value.primitiveValue()));
      }
    }
    if (Utilities.existsInList(name, "includeDesignations", "excludeNested", "excludeNotForUI", "activeOnly", "offset", "count")) {
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      if (value instanceof CanonicalType) {
        focus.getExpansion().addParameter().setName(name).setValue(new UriType(value.primitiveValue()));
      } else {
        focus.getExpansion().addParameter().setName(name).setValue(copyOf(value));
      }
    }
    if ("filter".equals(name)) {
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      focus.getExpansion().addParameter().setName(name).setValue(new StringType(value.primitiveValue()));
    }
    if ("versionsMatch".equals(name)) {
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      ignoreVersionWhenMatching = "true".equals(value.primitiveValue());
      ignoreVersionWhenMatchingSet = true;
      if (ignoreVersionWhenMatching) {
        focus.getExpansion().addParameter().setName(name).setValue(new BooleanType(value.primitiveValue()));
      }
    }
    if ("displayLanguage".equals(name)) {
      this.langs = new AcceptLanguageHeader(value.primitiveValue(), true);
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      // echo it back in its normal form - "en,*;q=0", not whatever spacing the request used
      focus.getExpansion().addParameter().setName(name).setValue(new CodeType(this.langs.toParameterValue()));
    }
    if ("designation".equals(name)) {
      // a token: system|code, or a bare code, which matches a designation's language, or its use
      // code from any system (designation=es is the same as urn:ietf:bcp:47|es)
      String[] v = value.primitiveValue().split("\\|");
      if (v.length == 1 && !Utilities.noString(v[0])) {
        this.designations.add(new Token(null, v[0]));
      } else if (v.length != 2 || !Utilities.isAbsoluteUrl(v[0]) || Utilities.noString(v[1])) {
        throw new NoTerminologyServiceException("Unable to understand designation parameter "+value.primitiveValue());
      } else {
        this.designations.add(new Token(v[0], v[1]));
      }
      focus.getExpansion().addParameter().setName(name).setValue(new StringType(value.primitiveValue()));
    }
    if ("offset".equals(name) && value instanceof IntegerType) {
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      focus.getExpansion().addParameter().setName(name).setValue(copyOf(value));
      dwc.setOffsetParam(((IntegerType) value).getValue());
      if (dwc.getOffsetParam() < 0) {
        dwc.setOffsetParam(0);
      }
    }
    if ("count".equals(name)) {
      focus.getExpansion().getParameterList().removeIf(p -> p.getName().equals(name));
      focus.getExpansion().addParameter().setName(name).setValue(copyOf(value));
      dwc.setCountParam(((IntegerType) value).getValue());
      if (dwc.getCountParam() < 0) {
        dwc.setCountParam(0);
      } else if (dwc.getCountParam() == 0) {
        dwc.setNoContent(true);
      }
    }
    if ("useSupplement".equals(name)) {
      requiredSupplements.add(value.primitiveValue());
      askedSupplements.add(value.primitiveValue());
    }
  }
  
  public ValueSetExpansionOutcome doExpand(ValueSet source, Parameters expParams) throws FHIRException, OperationIsTooCostly, FileNotFoundException, IOException, CodeSystemProviderExtension {
    if (expParams == null)
      expParams = makeDefaultExpansion();
    altCodeParams.seeParameters(expParams);
    altCodeParams.seeValueSet(source);
    checkValueSetModifiers(source);
    focus = source.copy(Base.COPY_NOTHING);
    focus.setIdBase(null);
    focus.setExpansion(new ValueSet.ValueSetExpansionComponent());
    focus.getExpansion().setTimestampElement(DateTimeType.now());
    focus.getExpansion().setIdentifier(Factory.createUUID()); 
    checkCanonical(focus.getExpansion(), focus, focus);
    // the parameters the value set declares have to be in expParams, not just echoed, or they don't take effect
    expParams = mergeComposeParameters(source, expParams);
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      processParameter(p.getName(), p.getValue());
    }
    expParams = checkComposeProperties(source, expParams);
    for (Extension s : focus.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (s.hasValue() && s.getValue().primitiveValue() != null) {
        requiredSupplements.add(s.getValue().primitiveValue());
        askedSupplements.add(s.getValue().primitiveValue());
      }
    }
    if (langs == null && focus.hasLanguage()) {
      langs = new AcceptLanguageHeader(focus.getLanguage(), true);
    }

    try {
      if (source.hasCompose()) {
//        ExtensionUtilities.stripExtensions(focus.getCompose()); - disabled 23/05/2023 GDG - why was this ever thought to be a good idea?
        handleCompose(source.getCompose(), focus.getExpansion(), expParams, source.getUrl(), focus.getExpansion().getExtension(), source);
      }
    } catch (EFinished e) {
      // nothing - we intended to trap this here
    }

    if (dwc.getCount() > maxExpansionSize && dwc.getOffsetParam() + dwc.getCountParam() == 0) {
      if (dwc.isNoTotal()) {
        throw failAsTooCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY, focus.getVersionedUrl(), ">" + MessageFormat.format("{0,number,#}", maxExpansionSize)));
      } else {
        // the size is known, so say it (as the other servers do); the message id reported is still VALUESET_TOO_COSTLY
        throw failAsTooCostly(context.formatMessage(I18nConstants.VALUESET_TOO_COSTLY_COUNT, focus.getVersionedUrl(), MessageFormat.format("{0,number,#}", maxExpansionSize), MessageFormat.format("{0,number,#}", dwc.getCount())));
      }
    } else if (dwc.isCanBeHierarchy() && ((dwc.getCountParam() == 0) || dwc.getCountParam() > dwc.getCodes().size())) {
      for (ValueSetExpansionContainsComponent c : dwc.getRoots()) {
        focus.getExpansion().getContainsList().add(c);
      }
    } else {
      int i = 0;
      int cc = 0;
      for (ValueSetExpansionContainsComponent c : dwc.getCodes()) {
        c.getContainsList().clear(); // make sure any hierarchy is wiped
        if (dwc.getMap().containsKey(key(c)) && (includeAbstract || !c.getAbstract())) { // we may have added abstract codes earlier while we still thought it might be heirarchical, but later we gave up, so now ignore them
          if (dwc.getOffsetParam() == 0 || i >= dwc.getOffsetParam()) {
            focus.getExpansion().getContainsList().add(c);
            cc++;
            if (cc == dwc.getCountParam()) {
              break;
            }
          }
          i++;
        }
      }
    }
    if (!reportingOnVersionsInContains) {
      stripVersions(focus.getExpansion().getContainsList());
    }

    if (dwc.hasOffsetParam()) {
      focus.getExpansion().setOffset(dwc.getOffsetParam());
    }
    if (!dwc.isNoTotal()) {
      focus.getExpansion().setTotal(dwc.getStatedTotal());
    }
    if (!requiredSupplements.isEmpty()) {      
      return new ValueSetExpansionOutcome(context.formatMessagePlural(requiredSupplements.size(), I18nConstants.VALUESET_SUPPLEMENT_MISSING, CommaSeparatedStringBuilder.build(requiredSupplements)), TerminologyServiceErrorClass.BUSINESS_RULE, allErrors, false);
    }
    addExpansionIssues(sameUrlSupplementIssues());
    if (!expParams.hasParameter("includeDefinition") || !expParams.getParameterBool("includeDefinition")) {
      focus.setCompose(null);
      focus.getExtension().clear();
      focus.setPublisher(null);
      focus.setDescription(null);
      focus.setPurpose(null);
      focus.getContactList().clear();
      focus.setCopyright(null);
      focus.setText(null);
    }
    return new ValueSetExpansionOutcome(focus);
  }

  /**
   * Issues about the expansion that don't stop it: they go in a contained OperationOutcome,
   * referred to by the expansion-issue extension on the expansion
   */
  private void addExpansionIssues(List<OperationOutcomeIssueComponent> issues) {
    if (issues.isEmpty()) {
      return;
    }
    int n = 1;
    while (hasContained(focus, "oo" + n)) {
      n++;
    }
    OperationOutcome oo = new OperationOutcome(context.getModelContext());
    oo.setId("oo" + n);
    oo.getIssueList().addAll(issues);
    focus.addContained(oo);
    focus.getExpansion().addExtension(ExtensionDefinitions.EXT_EXPANSION_ISSUE, new Reference(context.getModelContext(), "#oo" + n));
  }

  private boolean hasContained(ValueSet vs, String id) {
    for (Resource r : vs.getContainedList()) {
      if (id.equals(r.getIdBase())) {
        return true;
      }
    }
    return false;
  }

  private void stripVersions(List<ValueSetExpansionContainsComponent> contains) {
    for (ValueSetExpansionContainsComponent c : contains) {
      c.setVersion(null);
      stripVersions(c.getContainsList());
    }
  }


  private Parameters makeDefaultExpansion() {
    Parameters res = new Parameters();
    res.addParameter("excludeNested", true);
    res.addParameter("includeDesignations", false);
    return res;
  }

  /**
   * The concept a filter names (is-a Alpha, say): in a code system that isn't case sensitive, the filter may
   * write the code in another case than the code system has it
   */
  private ConceptDefinitionComponent filterConcept(CodeSystem cs, String code) {
    ConceptDefinitionComponent res = getConceptForCode(cs.getConceptList(), code);
    return res != null ? res : findCodeAnyCase(cs, code);
  }

  private ConceptDefinitionComponent getConceptForCode(List<ConceptDefinitionComponent> clist, String code) {
    for (ConceptDefinitionComponent c : clist) {
      if (code.equals(c.getCode()))
        return c;
      ConceptDefinitionComponent v = getConceptForCode(c.getConceptList(), code);
      if (v != null)
        return v;
    }
    return null;
  }

  /**
   * A modifier extension changes the meaning of what it's on: one this expander doesn't know means the value set
   * can't be expanded - a problem with the value set (a 4xx), not with the server
   */
  private void checkUnknownModifiers(BackboneElement e, String path) {
    if (e.hasModifierExtension()) {
      String urls = e.getModifierExtension().stream().map(Extension::getUrl).distinct().collect(java.util.stream.Collectors.joining(", "));
      String msg = context.formatMessage(I18nConstants.VALUESET_MODIFIER_EXTENSION_UNKNOWN, focus == null ? "" : focus.getVersionedUrl(), path, urls);
      List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
      issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.BUSINESSRULE, path, msg, OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_MODIFIER_EXTENSION_UNKNOWN));
      throw new VSCheckerException(msg, issues, TerminologyServiceErrorClass.INTERNAL_ERROR);
    }
  }

  /**
   * The codes of a stored expansion, as handleCompose adds a compose's: the request's filter, activeOnly and
   * excludeNotForUI applied (a code that doesn't pass is left out, and what's under it moves up to its parent);
   * the rest - count, offset, excludeNested, the total - as for any expansion. The parameters it was made with are
   * carried over (what this request sets is this request's), and so are its extensions and property declarations.
   * The codes keep the versions they have. (StoredExpansionChecker has already said it can answer the request)
   */
  private void handleStored(ValueSetExpansionComponent stored, Parameters expParams) throws OperationIsTooCostly {
    ValueSetExpansionComponent exp = focus.getExpansion();
    reportingOnVersionsInContains = true;
    Set<String> own = new HashSet<>();
    own.add("count");
    own.add("offset");
    own.add("filter");
    for (ValueSetExpansionParameterComponent p : exp.getParameterList()) {
      own.add(p.getName());
    }
    for (ValueSetExpansionParameterComponent p : stored.getParameterList()) {
      if (p.hasValue() && !own.contains(p.getName())) {
        exp.getParameterList().add(p.copy(Base.COPY_NOTHING));
      }
      // the supplements it was made with are used: a required one is (StoredExpansionChecker checked it was)
      if ("used-supplement".equals(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null) {
        seeSupplement(p.getValue().primitiveValue());
      }
    }
    for (Extension ext : stored.getExtension()) {
      exp.getExtension().add(ext.copy(Base.COPY_NOTHING));
    }
    // its property declarations: the ones the codes that are returned don't use are trimmed with the rest (expandInternal)
    for (ValueSetExpansionPropertyComponent p : stored.getPropertyList()) {
      exp.getPropertyList().add(p.copy(Base.COPY_NOTHING));
    }
    boolean activeOnly = expParams.getParameterBool("activeOnly");
    boolean excludeNotForUI = expParams.getParameterBool("excludeNotForUI");
    String filter = expParams.hasParameter("filter") ? expParams.getParameterString("filter") : null;
    dwc.setCanBeHierarchy(!expParams.getParameterBool("excludeNested") && dwc.getOffsetParam() == 0);
    includeAbstract = !excludeNotForUI;
    addStored(stored.getContainsList(), null, activeOnly, excludeNotForUI, filter);
  }

  private void propertiesUsed(List<ValueSetExpansionContainsComponent> list, Set<String> used) {
    for (ValueSetExpansionContainsComponent c : list) {
      for (org.hl7.fhir.model.core.ValueSet.ConceptPropertyComponent p : c.getPropertyList()) {
        used.add(p.getCode());
      }
      propertiesUsed(c.getContainsList(), used);
    }
  }

  private void addStored(List<ValueSetExpansionContainsComponent> list, ValueSetExpansionContainsComponent parent, boolean activeOnly, boolean excludeNotForUI, String filter) {
    for (ValueSetExpansionContainsComponent c : list) {
      opContext.deadCheck("addStored");
      ValueSetExpansionContainsComponent under = parent;
      boolean passes = c.hasCode() && !(activeOnly && c.getInactive()) && !(excludeNotForUI && c.getAbstract())
        && StoredExpansionChecker.passesFilter(filter, c);
      if (passes) {
        String k = key(c);
        if (!dwc.getMap().containsKey(k)) {
          ValueSetExpansionContainsComponent n = c.copy(Base.COPY_NOTHING);
          n.getContainsList().clear();
          dwc.getCodes().add(n);
          dwc.getMap().put(k, n);
          if (dwc.isCanBeHierarchy() && parent != null) {
            parent.getContainsList().add(n);
          } else if (!dwc.getRootMap().containsKey(k)) {
            dwc.getRootMap().put(k, n);
            dwc.getRoots().add(n);
          }
          under = n;
        } else {
          dwc.setCanBeHierarchy(false);
        }
      }
      addStored(c.getContainsList(), under, activeOnly, excludeNotForUI, filter);
    }
  }

  private void handleCompose(ValueSetComposeComponent compose, ValueSetExpansionComponent exp, Parameters expParams, String ctxt, List<Extension> extensions, ValueSet valueSet)
      throws OperationIsTooCostly, FileNotFoundException, IOException, FHIRException, CodeSystemProviderExtension {
    compose.checkNoModifiers("ValueSet.compose", "expanding");
    String vspath = "ValueSet.compose";

    // scan first to see if we need to report versions
    reportingOnVersionsInContains = checkForDifferingVersions(compose);

    checkForExclusionVersionSpecialCase(compose, exp);

    // Exclude comes first because we build up a map of things to exclude
    int c = 0;
    for (ConceptSetComponent inc : compose.getExcludeList()) {
      excludeCodes(dwc, inc, expParams, exp, valueSet, vspath+".include["+c+"]");
      c++;
    }
    dwc.setCanBeHierarchy(!expParams.getParameterBool("excludeNested") && dwc.getExcludeKeys().isEmpty() && dwc.getExcludeSystems().isEmpty() && dwc.getOffsetParam() == 0);
    includeAbstract = !expParams.getParameterBool("excludeNotForUI");
    boolean first = true;
    c = 0;
    List<ConceptSetComponent> includes = new ArrayList<>(compose.getIncludeList());
    includes.sort((a, b) -> {
      if (a.getSystem() != null && a.getSystem().equals(b.getSystem())
        && a.hasVersion() && b.hasVersion()) {
        return -VersionUtilities.compareVersionsGeneral(a.getVersion(), b.getVersion());
      }
      return 0;
    });
    for (ConceptSetComponent inc : includes) {
      if (first == true)
        first = false;
      else
        dwc.setCanBeHierarchy(false);
      includeCodes(inc, exp, expParams, dwc.isCanBeHierarchy(), compose.hasInactive() ? !compose.getInactive() : checkNoInActiveFromParam(expParams), extensions, valueSet, vspath+".include["+c+"]");
      c++;
    }
  }

  private boolean checkForDifferingVersions(ValueSetComposeComponent compose) {
    Map<String, String> vlist = new HashMap<>();
    for (ConceptSetComponent inc : compose.getExcludeList()) {
      if (checkForVersionDuplicates(vlist, inc)) {
        return true;
      }
    }
    for (ConceptSetComponent inc : compose.getIncludeList()) {
      if (checkForVersionDuplicates(vlist, inc)) {
        return true;
      }
    }
    return false;
  }

  private boolean checkForVersionDuplicates(Map<String, String> vlist, ConceptSetComponent inc) {
    if (vlist.containsKey(inc.getSystem())) {
      String v = vlist.get(inc.getSystem());
      if ((v == null && inc.getVersion() != null) || (v != null && !v.equals(inc.getVersion()))) {
        return true;
      }
    } else {
      vlist.put(inc.getSystem(), inc.getVersion());
    }
    return false;
  }

  /**
   * returns true if activeOnly = true 
   * @param expParams
   * @return
   */
  private boolean checkNoInActiveFromParam(Parameters expParams) {
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      if (p.getName().equals("activeOnly") && p.hasValue() && p.getValue().primitiveValue() != null) {
        return p.getValueBooleanType().getValue();
      }
    }
    return false;
  }

  private ValueSet importValueSet(WorkingContext wc, String value, Element valueCtxt, ValueSetExpansionComponent exp, Parameters expParams, boolean noInactive, ValueSet valueSet) throws OperationIsTooCostly, TerminologyServiceException, FileNotFoundException, IOException, FHIRFormatError {
    if (value == null)
      throw fail(I18nConstants.VS_EXP_IMPORT_NULL);
    String url = getCu().pinValueSet(value, expParams);
    ValueSet vs = context.findTxResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRulesBase(valueCtxt), null, valueSet);
    if (vs == null) {
      boolean pinned = !url.equals(value);
      String ver = pinned ? url.substring(value.length()+1) : null;
      if (context.fetchResource(CodeSystem.class, url, ExtensionUtilities.getVersionResolutionRulesBase(valueCtxt), null, valueSet) != null) {
        throw failWithUnknownVSException(pinned ? I18nConstants.VS_EXP_IMPORT_CS_PINNED : I18nConstants.VS_EXP_IMPORT_CS, true, value, ver);
      } else  {
        throw failWithUnknownVSException(pinned ? I18nConstants.VS_EXP_IMPORT_UNK_PINNED : I18nConstants.VS_EXP_IMPORT_UNK, true, value, ver);
      }
    }
    checkCanonical(exp, vs, focus);
    expParams = expParams.copy(Base.COPY_NOTHING);
    // the supplements this value set and the request ask for (useSupplement) go down to the imported value set as
    // supplements that apply there, not ones it has to use: it may not have the code system they supplement
    expParams.getParameterList().removeIf(pp -> Utilities.existsInList(pp.getName(), "offset", "count", "useSupplement"));
    if (noInactive) {
      expParams.addParameter("activeOnly", true);
    }
    ValueSetExpander expander = new ValueSetExpander(context, opContext.copy(), allErrors);
    addAllDistinct(expander.inheritedSupplements, supplementsInScope());
    ValueSetExpansionOutcome vso = expander.expand(vs, expParams);
    if (vso.getError() != null) {
      addErrors(vso.getAllErrors());
      // the imported value set's stored expansion can't answer this request: that's the answer for the request
      // as a whole, as the import reports it
      if (isStoredExpansionRefusal(vso)) {
        throw new VSCheckerException(vso.getError(), vso.getIssues(), TerminologyServiceErrorClass.INTERNAL_ERROR);
      }
      if (vso.getErrorClass() == TerminologyServiceErrorClass.VALUESET_UNKNOWN) {  
        throw failWithUnknownVSException(I18nConstants.VS_EXP_IMPORT_ERROR, true, vs.getUrl(), vso.getError());
      } else {
        throw fail(I18nConstants.VS_EXP_IMPORT_ERROR, vs.getUrl(), vso.getError());
      }
    } else if (vso.getValueset() == null) {
      throw fail(I18nConstants.VS_EXP_IMPORT_FAIL, vs.getUrl());
    }
    sources.addAll(expander.sources);
    if (expander.reportingOnVersionsInContains) {
      // the codes of an imported stored expansion keep the versions they have
      reportingOnVersionsInContains = true;
    }
    if (!vs.hasUserData(UserDataNames.CONTAINED_RESOURCE) && (vs.hasVersion() || REPORT_VERSION_ANYWAY)) {
      UriType u = new UriType(vs.getUrl() + (vs.hasVersion() ? "|"+vs.getVersion() : ""));
      if (!existsInParams(exp.getParameterList(), "used-valueset", u))
        exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-valueset").setValue(u));
    }
    ValueSetExpansionComponent evs = vso.getValueset().getExpansion();
    for (Extension ex : evs.getExtension()) {
      if (ex.getUrl().equals(ExtensionDefinitions.EXT_EXP_TOOCOSTLY)) {
        if (ex.getValue() instanceof BooleanType) {
          exp.getExtension().add(new Extension(ExtensionDefinitions.EXT_EXP_TOOCOSTLY).setValue(new CanonicalType(value)));
        } else {
          exp.getExtension().add(ex.copy(Base.COPY_DATA));
        }
      } 
    }
    if (!evs.hasTotal()) {
      // because if there's no total, we can't know if we got everything
      dwc.setNoTotal(true);
    }
    for (ValueSetExpansionParameterComponent p : evs.getParameterList()) {
      if (!existsInParams(exp.getParameterList(), p.getName(), p.getValue()))
        exp.getParameterList().add(p.copy(Base.COPY_DATA));
      // a supplement the imported value set used is used here too (this value set, or the request, may ask for one
      // that only the value sets it imports use)
      if ("used-supplement".equals(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null) {
        seeSupplement(p.getValue().primitiveValue());
      }
    }
    if (isValueSetUnionImports(valueSet)) {
      copyExpansion(wc, evs.getContainsList());
    }
    wc.setCanBeHierarchy(false); // if we're importing a value set, we have to be combining, so we won't try for a hierarchy
    return vso.getValueset();
  }
  


  private boolean isStoredExpansionRefusal(ValueSetExpansionOutcome vso) {
    if (vso.getIssues() != null) {
      for (OperationOutcomeIssueComponent iss : vso.getIssues()) {
        String id = ExtensionUtilities.readStringExtension(iss, ExtensionDefinitions.EXT_ISSUE_MSG_ID);
        if (id != null && id.startsWith("VALUESET_STORED_EXPANSION_")) {
          return true;
        }
      }
    }
    return false;
  }

  private ValueSet importValueSetForExclude(WorkingContext wc, String value, Element valueCtxt, ValueSetExpansionComponent exp, Parameters expParams, boolean noInactive, ValueSet valueSet) throws OperationIsTooCostly, TerminologyServiceException, FileNotFoundException, IOException, FHIRFormatError {
    if (value == null)
      throw fail(I18nConstants.VS_EXP_IMPORT_NULL_X);
    String url = getCu().pinValueSet(value, expParams);
    ValueSet vs = context.findTxResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRules(valueCtxt),null, valueSet);
    if (vs == null) {
      boolean pinned = !url.equals(value);
      String ver = pinned ? url.substring(value.length()+1) : null;
      if (context.fetchResource(CodeSystem.class, url, ExtensionUtilities.getVersionResolutionRules(valueCtxt), null, valueSet) != null) {
        throw fail(pinned ? I18nConstants.VS_EXP_IMPORT_CS_PINNED_X : I18nConstants.VS_EXP_IMPORT_CS_X, value, ver);
      } else  {
        throw fail(pinned ? I18nConstants.VS_EXP_IMPORT_UNK_PINNED_X : I18nConstants.VS_EXP_IMPORT_UNK_X, value, ver);
      }
    }
    checkCanonical(exp, vs, focus);
    if (noInactive) {
      expParams = expParams.copy(Base.COPY_NOTHING);
      expParams.addParameter("activeOnly", true);
    }
    ValueSetExpander expander = new ValueSetExpander(context, opContext.copy(), allErrors);
    ValueSetExpansionOutcome vso = expander.expand(vs, expParams);
    sources.addAll(expander.sources);
    if (expander.reportingOnVersionsInContains) {
      // the codes of an imported stored expansion keep the versions they have
      reportingOnVersionsInContains = true;
    }
    if (vso.getError() != null) {
      addErrors(vso.getAllErrors());
      throw fail(I18nConstants.VS_EXP_IMPORT_ERROR_X, vs.getUrl(), vso.getError());
    } else if (vso.getValueset() == null) {
      throw fail(I18nConstants.VS_EXP_IMPORT_FAIL_X, vs.getUrl());
    }
    
    // a contained value set has a made-up url: it is not reported as used, as for an include
    if (!vs.hasUserData(UserDataNames.CONTAINED_RESOURCE) && (vs.hasVersion() || REPORT_VERSION_ANYWAY)) {
      UriType u = new UriType(vs.getUrl() + (vs.hasVersion() ? "|"+vs.getVersion() : ""));
      if (!existsInParams(exp.getParameterList(), "used-valueset", u))
        exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-valueset").setValue(u));
    }
    for (Extension ex : vso.getValueset().getExpansion().getExtension()) {
      if (ex.getUrl().equals(ExtensionDefinitions.EXT_EXP_TOOCOSTLY)) {
        throw fail(VS_EXP_IMPORT_ERROR_TOO_COSTLY, vs.getUrl());
      } 
    }
    return vso.getValueset();
  }
  
  protected boolean isValueSetUnionImports(ValueSet valueSet) {
    PackageInformation p = valueSet.getSourcePackage();
    if (p != null) {
      return p.getDate().before(new GregorianCalendar(2022, Calendar.MARCH, 31).getTime());
    } else {
      return false;
    }
  }

  public void copyExpansion(WorkingContext wc,List<ValueSetExpansionContainsComponent> list) {
    opContext.deadCheck("copyExpansion");
    for (ValueSetExpansionContainsComponent cc : list) {
       ValueSetExpansionContainsComponent n = new ValueSet.ValueSetExpansionContainsComponent();
       n.setSystem(cc.getSystem());
       n.setCode(cc.getCode());
       n.setAbstract(cc.getAbstract());
       n.setInactive(cc.getInactive());
       n.setDisplay(cc.getDisplay());
       n.getDesignationList().addAll(cc.getDesignationList());

       String s = key(n);
       if (!wc.getMap().containsKey(s) && !wc.getExcludeKeys().contains(s)) {
         wc.getCodes().add(n);
         wc.getMap().put(s, n);
       }
       copyExpansion(wc, cc.getContainsList());
    }
  }

  private void addErrors(List<String> errs) {
    addAllDistinct(allErrors, errs);
  }

  private int copyImportContains(List<ValueSetExpansionContainsComponent> list, ValueSetExpansionContainsComponent parent, Parameters expParams, List<ValueSet> filter, boolean noInactive, List<ValueSetExpansionPropertyComponent> vsProps, ValueSet vsSrc, ValueSetExpansionComponent exp) throws FHIRException, OperationIsTooCostly {
    int count = 0;
    opContext.deadCheck("copyImportContains");
    
    String lang = vsSrc.getLanguage();
    if (lang == null) { 
      lang = findParamValue(vsSrc.getExpansion().getParameterList(), "displayLanguage");
    }
    for (ValueSetExpansionContainsComponent c : list) {
      c.checkNoModifiers("Imported Expansion in Code System", "expanding");
      String vstatus = determineStatus(vsSrc, c);
      copyingExpansion = true;
      ValueSetExpansionContainsComponent np;
      try {
        np = addCode(dwc, c.getSystem(), containsVersion(c, exp), c.getCode(), c.getDisplay(), lang, parent, translateDesignations(c), expParams,
            c.getAbstract(), c.getInactive(), filter, noInactive, false, vsProps, makeCSProps(c.getExtensionString(ExtensionDefinitions.EXT_DEFINITION), null),
        null, c.getPropertyList(), null, c.getExtension(), exp, vstatus);
      } finally {
        copyingExpansion = false;
      }
      if (np != null) {
        count++;
      }
      count = count + copyImportContains(c.getContainsList(), np, expParams, filter, noInactive, vsProps, vsSrc, exp);
    }
    return count;
  }

  private String containsVersion(ValueSetExpansionContainsComponent c, ValueSetExpansionComponent exp) {
    if (c.hasVersion()) {
      return c.getVersion();
    }
    Map<String, String> versionMap = (Map<String, String>) exp.getUserData(UserDataNames.VS_EXPANSION_VERSION_MAP);
    if (versionMap == null) {
      versionMap = new HashMap();
      for (ValueSetExpansionParameterComponent pp : exp.getParameterList()) {
        if ("used-codesystem".equals(pp.getName()) && pp.hasValue()) {
          String pv = pp.getValue().primitiveValue();
          if (pv != null && pv.contains("|")) {
            versionMap.put(pv.substring(0, pv.indexOf("|")), pv.substring(pv.indexOf("|") + 1));
          }
        }
      }
      exp.setUserData(UserDataNames.VS_EXPANSION_VERSION_MAP, versionMap);
    }
    return versionMap.get(c.getSystem());
  }

  private List<ConceptDefinitionDesignationComponent> translateDesignations(ValueSetExpansionContainsComponent c) {
    if (!c.hasDesignation()) {
      return null;
    }
    List<ConceptDefinitionDesignationComponent> list = new ArrayList<>();
    for (ConceptReferenceDesignationComponent d : c.getDesignationList()) {
      ConceptDefinitionDesignationComponent d2 = new ConceptDefinitionDesignationComponent();
      d2.setLanguage(d.getLanguage());
      d2.setUse(d.getUse());
      d2.setAdditionalUseList(d.getAdditionalUseList());
      d2.setValue(d.getValue());
      list.add(d2);
    }
    return list;
  }

  private void includeCodes(ConceptSetComponent inc, ValueSetExpansionComponent exp, Parameters expParams, boolean heirarchical, boolean noInactive, List<Extension> extensions, ValueSet valueSet, String vspath) throws OperationIsTooCostly, FileNotFoundException, IOException, FHIRException, CodeSystemProviderExtension {
    opContext.deadCheck("includeCodes");
    checkUnknownModifiers(inc, vspath);
    for (int i = 0; i < inc.getFilterList().size(); i++) {
      checkUnknownModifiers(inc.getFilterList().get(i), vspath + ".filter[" + i + "]");
    }
    List<ValueSet> imports = new ArrayList<ValueSet>();
    for (CanonicalType imp : inc.getValueSetList()) {
      imports.add(importValueSet(dwc, imp.getValue(), imp, exp, expParams, noInactive, valueSet));
    }

    if (!inc.hasSystem()) {
      if (imports.isEmpty()) // though this is not supposed to be the case
        return;
      ValueSet base = imports.get(0);
      checkCanonical(exp, base, focus);
      imports.remove(0);
      checkValueSetModifiers(base, true);
      copyImportContains(base.getExpansion().getContainsList(), null, expParams, imports, noInactive, base.getExpansion().getPropertyList(), base, exp);
    } else {
      String sv = inc.getSystem()+(inc.hasVersion() ? "#"+inc.getVersion(): "");
      if (dwc.getCountIncompleteSystems().contains(sv)) {
        dwc.setNoTotal(true);
      }
      noteSupplementsWithCodeSystemUrl(inc.getSystem());
      String version = determineVersion(inc.getSystem(), inc.getVersion(), exp, expParams);
      List<String> csSupplements = supplementsForCodeSystem();
      CodeSystem cs = context.fetchSupplementedCodeSystem(inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), version, csSupplements, valueSet);
      if (isSupplementWithCodeSystemUrl(cs)) {
        cs = null; // the supplement's version is not a version of the code system it has the url of
      }
      if (cs != null) {
        checkVersion(inc.getSystem(), cs.getVersion(), exp, expParams);
      }
      if (cs == null && noTerminologyServer) {
        if (version == null) {
          throw failWithIssue(IssueType.NOTFOUND, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_EXP, inc.getSystem());
        } else {
          List<String> versions = new ArrayList<>();
          boolean any = false;
          for (CodeSystem c : context.fetchResourceVersions(CodeSystem.class, inc.getSystem())) {
            // a supplement with the url of the code system: its version is not a version of the code system
            if (!c.hasSupplements()) {
              any = true;
              if (c.hasVersion()) {
                versions.add(c.getVersion());
              }
            }
          }
          if (!any) {
            throw failWithIssue(IssueType.NOTFOUND, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_VERSION_EXP_NONE, inc.getSystem(), version);
          } else {
            Collections.sort(versions);
            throw failWithIssue(IssueType.NOTFOUND, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_VERSION_EXP, inc.getSystem(), version, presentVersionList(versions));
          }
        }
      } else if (ValueSetUtilities.isServerSide(inc.getSystem()) || (cs == null || (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT))) {
        doServerIncludeCodes(inc, heirarchical, exp, imports, expParams, extensions, noInactive, valueSet.getExpansion().getPropertyList());
      } else {
        if (cs.hasUserData(UserDataNames.tx_known_supplements)) {
          String[] supplements = cs.getUserString(UserDataNames.tx_known_supplements).split("\\,");
          for (String s : supplements) {
            seeSupplement(s);
          }
        }
        if (!csSupplements.isEmpty()) {
          List<CodeSystem> additionalSupplements = new ArrayList<>();
          for (String s : csSupplements) {
            CodeSystem scs = context.fetchResource(CodeSystem.class, s, VersionResolutionRules.defaultRule());
            // a versioned CodeSystem.supplements (url|version) has to match too, and a supplement that
            // fetchSupplementedCodeSystem already merged must not be merged again (which would also
            // replace the record of what has been merged with only these ones)
            if (scs != null && CodeSystemUtilities.supplementApplies(scs, cs) && !CodeSystemUtilities.isSupplementMerged(cs, scs)) {
              additionalSupplements.add(scs);
            }
          }
          if (!additionalSupplements.isEmpty()) {
            cs = CodeSystemUtilities.mergeSupplements(cs, additionalSupplements);
          }
        }
        doInternalIncludeCodes(inc, exp, expParams, imports, cs, noInactive, valueSet, vspath);
      }
    }
  }

  /**
   * The supplements that apply to this value set's code systems: the ones it and the request ask for that haven't
   * been used yet (requiredSupplements), and those of the value set that imports it
   */
  private List<String> supplementsForCodeSystem() {
    if (inheritedSupplements.isEmpty()) {
      return requiredSupplements;
    }
    List<String> res = new ArrayList<>(requiredSupplements);
    addAllDistinct(res, inheritedSupplements);
    return res;
  }

  /**
   * The supplements that go down to a value set this one imports: the ones this value set and the request ask for,
   * used or not, and those of the value set that imports this one
   */
  private List<String> supplementsInScope() {
    List<String> res = new ArrayList<>(askedSupplements);
    addAllDistinct(res, inheritedSupplements);
    return res;
  }

  // the server is sent these with the request (addDependentResources), so an answer from the tx cache sees the same ones
  private void seeServerSupplements(ConceptSetComponent inc) {
    if (!requiredSupplements.isEmpty()) {
      TerminologyOperationDetails seen = new TerminologyOperationDetails(requiredSupplements);
      for (CodeSystem supp : context.getSupplementsSentWith(inc)) {
        seen.seeSupplement(supp);
      }
    }
  }

  private void seeSupplement(String s) {
    requiredSupplements.remove(s);
    if (s.contains("|")) {
      s = s.substring(0, s.indexOf("|"));
      requiredSupplements.remove(s);
    }
  }

  private String determineVersion(@Nonnull String system, @Nonnull String version, @Nonnull ValueSetExpansionComponent exp, @Nonnull Parameters expParams) {
    String result = version;
    List<ParametersParameterComponent> rules = new ArrayList<>();
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      if ("force-system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
      if ("system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
    }
    boolean b = false;
    for (ParametersParameterComponent t : rules) {
      if ("force-system-version".equals(t.getName())) {
        String tv = t.getValue().primitiveValue().substring(system.length() + 1);
        if (!b) {
          result = tv;
          b = true;
          if (!hasParam(exp, t.getName(), t.getValue().primitiveValue())) {
            exp.addParameter(t.getName(), new UriType(t.getValue().primitiveValue()));
          }
        } else if (!tv.equals(result)) {
          throw failWithIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.SYSTEM_VERSION_MULTIPLE_OVERRIDE, system, result, tv);
        }
      }
    }
    if (Utilities.noString(result)) {
      b = false;
      for (ParametersParameterComponent t : rules) {
        if ("system-version".equals(t.getName())) {
          String tv = t.getValue().primitiveValue().substring(system.length() + 1);
          if (!b) {
            result = tv;
            b = true;
            if (!hasParam(exp, t.getName(), t.getValue().primitiveValue())) {
              exp.addParameter(t.getName(), new UriType(t.getValue().primitiveValue()));
            }
          } else if (!tv.equals(result)) {
            throw failWithIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.SYSTEM_VERSION_MULTIPLE_DEFAULT, system, result, tv);
          }
        }
      }
    }
    // check-system-version never influences which version of the code system is used: the version
    // is chosen as if it weren't there, and checkVersion then fails if it doesn't match (community
    // decision, Dec 2026: Zulip, Terminology Service Test Cases, 'check-system-version semantics')
    return result;
  }

  private void checkVersion(@Nonnull String system, @Nonnull String version, @Nonnull ValueSetExpansionComponent exp, @Nonnull Parameters expParams) {
    String result = version;
    List<ParametersParameterComponent> rules = new ArrayList<>();
    for (ParametersParameterComponent p : expParams.getParameterList()) {
      if ("check-system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
    }
    for (ParametersParameterComponent t : rules) {
      String tv = t.getValue().primitiveValue().substring(system.length() + 1);
      if (Utilities.noString(result)) {
        result = tv;
        if (!hasParam(exp, t.getName(), t.getValue().primitiveValue())) {
          exp.addParameter(t.getName(), new UriType(t.getValue().primitiveValue()));
        }
      } else if (!versionsMatch(system, result, tv)) {
        throw failWithIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.VALUESET_VERSION_CHECK, system, result, tv);
      }
    }
  }

  private boolean hasParam(ValueSetExpansionComponent exp, String name, String s) {
    for (ValueSetExpansionParameterComponent t : exp.getParameterList()) {
      if (t.getName().equals(name) && t.hasValue() && t.getValue().primitiveValue() != null && t.getValue().primitiveValue().equals(s)) {
        return true;
      }
    }
    return false;
  }

  private void doServerIncludeCodes(ConceptSetComponent inc, boolean heirarchical, ValueSetExpansionComponent exp, List<ValueSet> imports, Parameters expParams, List<Extension> extensions, boolean noInactive, List<ValueSetExpansionPropertyComponent> vsProps) throws FHIRException, CodeSystemProviderExtension, OperationIsTooCostly {
    opContext.deadCheck("doServerIncludeCodes");
    CodeSystemProvider csp = CodeSystemProvider.factory(inc.getSystem());
    if (csp != null) {
      csp.includeCodes(inc, heirarchical, exp, imports, expParams, extensions, noInactive, vsProps);
      return;
    }
    
    ValueSetExpansionOutcome vso = context.expandVS(new TerminologyOperationDetails(requiredSupplements), inc, heirarchical, noInactive);
    if (vso.getError() != null) {
      throw createTerminologyServiceException("Unable to expand imported value set: " + vso.getError(), vso);
    }
    seeServerSupplements(inc);
    ValueSet vs = vso.getValueset();
    if (vs.hasUserData(UserDataNames.VS_EXPANSION_SOURCE)) {
      sources.add(vs.getUserString(UserDataNames.VS_EXPANSION_SOURCE));
    }
    if (vs.hasUrl() && (vs.hasVersion() || REPORT_VERSION_ANYWAY)) { // the value set is our wrapper around a single include, and has no url of its own
      UriType u = new UriType(vs.getUrl() + (vs.hasVersion() ? "|"+vs.getVersion() : ""));
      if (!existsInParams(exp.getParameterList(), "used-valueset", u)) {
        exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-valueset").setValue(u));
      }
    }
    if (vs.getExpansion().hasTotal()) {
      dwc.incExtraCount(vs.getExpansion().getTotal() - countContains(vs.getExpansion().getContainsList()));
      dwc.getCountIncompleteSystems().add(inc.getSystem()+(inc.hasVersion() ? "#"+inc.getVersion(): ""));
    } else {
      dwc.setNoTotal(true);
    }
    for (ValueSetExpansionParameterComponent p : vso.getValueset().getExpansion().getParameterList()) {
      // the value set we sent is just a wrapper around this one include: the parameters the server echoes from
      // that request (excludeNested, count, etc.) aren't inputs to this expansion, so only the results are kept
      if (isExpansionResultParameter(p.getName()) && !existsInParams(exp.getParameterList(), p.getName(), p.getValue())) {
        exp.getParameterList().add(p.copy(Base.COPY_DATA));
      }
    }
    for (Extension ex : vs.getExpansion().getExtension()) {
      if (Utilities.existsInList(ex.getUrl(), ExtensionDefinitions.EXT_EXP_TOOCOSTLY, "http://hl7.org/fhir/StructureDefinition/valueset-unclosed")) {
        if (!ExtensionUtilities.hasExtension(extensions, ex.getUrl())) {
          extensions.add(ex.copy(Base.COPY_DATA));
        }
      }
    }
    for (ValueSetExpansionContainsComponent cc : vs.getExpansion().getContainsList()) {
      addCodeAndDescendents(dwc, cc, null, expParams, imports, noInactive, vsProps, vs, exp, getLang(vs));
    }
  }


  private int countContains(List<ValueSetExpansionContainsComponent> contains) {
    int count = contains.size();
    for (ValueSetExpansionContainsComponent cc : contains) {
      if (cc.hasContains()) {
        count += countContains(cc.getContainsList());
      }
    }
    return count;
  }

  public void doInternalIncludeCodes(ConceptSetComponent inc, ValueSetExpansionComponent exp, Parameters expParams, List<ValueSet> imports, CodeSystem cs, boolean noInactive, Resource vsSrc, String vspath) throws NoTerminologyServiceException, TerminologyServiceException, FHIRException, OperationIsTooCostly {
    opContext.deadCheck("doInternalIncludeCodes");
    if (cs == null) {
      if (context.isNoTerminologyServer())
        throw createTerminologyServiceException("Unable to find code system " + inc.getSystem().toString());
      else
        throw createTerminologyServiceException("Unable to find code system " + inc.getSystem().toString());
    }
    checkCanonical(exp, cs, focus);
    checkCodeSystemModifiers(cs);
    if (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT)
      throw createTerminologyServiceException("Code system " + inc.getSystem().toString() + " is incomplete");
    if (cs.hasVersion() || REPORT_VERSION_ANYWAY) {
      UriType u = new UriType(cs.getUrl() + (cs.hasVersion() ? "|"+cs.getVersion() : ""));
      if (!existsInParams(exp.getParameterList(), "used-codesystem", u))
        exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-codesystem").setValue(u));
      if (cs.hasUserData(UserDataNames.tx_known_supplements)) {
        String[] supplements = cs.getUserString(UserDataNames.tx_known_supplements).split("\\,");
        for (String s : supplements) {
          u = new UriType(s);
          if (!existsInParams(exp.getParameterList(), "used-supplement", u)) {
            exp.getParameterList().add(new ValueSetExpansionParameterComponent().setName("used-supplement").setValue(u));
          }
        }
      }
    }
    if (!dwc.getExcludeSystems().contains(cs.getUrl())) {
      if (inc.getConceptList().size() == 0 && inc.getFilterList().size() == 0) {
        // special case - add all the code system
        for (ConceptDefinitionComponent def : cs.getConceptList()) {
          addCodeAndDescendents(dwc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), null, exp, Integer.MAX_VALUE);
        }
        if (cs.getContent() == CodeSystemContentMode.FRAGMENT) {
          addFragmentWarning(exp, cs);
        }
        if (cs.getContent() == CodeSystemContentMode.EXAMPLE) {
          addExampleWarning(exp, cs);
        }
        if (!CodeSystemUtilities.getReservedCodeSpaces(cs).isEmpty()) {
          addReservedCodeSpaceWarning(exp, cs);
        }
      }

      if (!inc.getConceptList().isEmpty()) {
        dwc.setCanBeHierarchy(false);
        for (ConceptReferenceComponent c : inc.getConceptList()) {
          c.checkNoModifiers("Code in Value Set", "expanding");
          ConceptDefinitionComponent def = CodeSystemUtilities.findCodeOrAltCode(cs.getConceptList(), c.getCode());
          // the code the expansion has: the code system's, when the value set lists it in another case
          // (a code system that isn't case sensitive), otherwise as listed
          String ecode = c.getCode();
          if (def == null) {
            def = findCodeAnyCase(cs, c.getCode());
            if (def != null) {
              ecode = def.getCode();
            }
          }
          if (def == null) {
            // a code in a code space the code system reserves for users to define their own codes: listed, it
            // is in the expansion (with an extension-codes supplement's display, or the code space's default)
            def = CodeSystemUtilities.findReservedCodeConcept(cs, c.getCode());
          }
          boolean inactive = false; // default is true if we're a fragment and
          boolean isAbstract = false;
          if (def == null) {
            if (cs.getContent() == CodeSystemContentMode.FRAGMENT) {
              addFragmentWarning(exp, cs);
            } else if (cs.getContent() == CodeSystemContentMode.EXAMPLE) {
              addExampleWarning(exp, cs);
            } else {
              // the internal terminology server is strict about this: the code system and the value set
              // are expected to agree (terminology versions are controlled more tightly here than in the
              // general ecosystem), so a listed code the code system doesn't have is an error, not a warning
              throw unknownCodeError(I18nConstants.VALUESET_EXPANSION_INCLUDE_UNKNOWN_CODE_ERROR, c.getCode(), cs.getVersionedUrl());
            }
          } else {
            def.checkNoModifiers("Code in Code System", "expanding");
            inactive = CodeSystemUtilities.isInactive(cs, def);
            isAbstract = CodeSystemUtilities.isNotSelectable(cs, def);
            if (isAbstract && !includeAbstract) {
              // excludeNotForUI: a code the value set lists, but that isn't for use in a UI, isn't in the expansion
              continue;
            }
            String vstatus = determineStatus(cs, def);
            ValueSetExpansionContainsComponent n = addCode(dwc, inc.getSystem(), cs.getVersion(), ecode, !Utilities.noString(c.getDisplay()) ? c.getDisplay() : def.getDisplay(), c.hasDisplay() ? vsSrc.getLanguage() : cs.getLanguage(),
              null, mergeDesignations(cs, def, convertDesignations(c.getDesignationList())), expParams, isAbstract, inactive, imports, noInactive, false,
              exp.getPropertyList(), makeCSProps(def.getDefinition(), def.getPropertyList()), cs, null, def.getExtension(), c.getExtension(), exp, vstatus);
            addCodeSystemDisplay(n, c.getDisplay(), def.getDisplay(), vsSrc.getLanguage(), cs.getLanguage());
          }
        }
      }
      if (inc.getFilterList().size() > 0) {
        if (inc.getFilterList().size() > 1) {
          dwc.setCanBeHierarchy(false); // which will be the case if we get around to supporting this
        }
        if (cs.getContent() == CodeSystemContentMode.FRAGMENT) {
          addFragmentWarning(exp, cs);
        }
        List<WorkingContext> filters = new ArrayList<>();
        for (int i = 1; i < inc.getFilterList().size(); i++) {
          WorkingContext wc = new WorkingContext();
          filters.add(wc);
          processFilter(inc, exp, expParams, imports, cs, noInactive, inc.getFilterList().get(i), wc, null, false, vspath + ".filter[" + i + "]");
        }
        ConceptSetFilterComponent fc = inc.getFilterList().get(0);
        WorkingContext wc = dwc;
        processFilter(inc, exp, expParams, imports, cs, noInactive, fc, wc, filters, false, vspath + ".filter[0]");
      }
    }
  }

  /**
   * A code that the value set names (listed, or as the value of a concept filter) isn't in its
   * (complete) code system: the value set can't be expanded. An error, with the issue the client
   * gets (code-invalid / invalid-code), rather than a warning on the expansion
   */
  private VSCheckerException unknownCodeError(String msgId, Object... params) {
    String msg = context.formatMessage(msgId, params);
    List<OperationOutcomeIssueComponent> issues = makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, null, msg, OpIssueCode.InvalidCode, null, msgId);
    return new VSCheckerException(msg, issues, TerminologyServiceErrorClass.PROCESSING);
  }

  /**
   * The value of a concept filter (is-a, descendent-of, child-of) isn't a code in the code system. For an
   * include in a complete code system, that's an error: the value set can't be expanded (see unknownCodeError).
   * Otherwise (an exclude, or a code system that isn't complete) it's what it always was
   */
  private FHIRException unknownFilterCode(ConceptSetComponent inc, CodeSystem cs, ConceptSetFilterComponent fc, boolean exclude) {
    if (!exclude && cs.getContent() == CodeSystemContentMode.COMPLETE) {
      return unknownCodeError(I18nConstants.VALUESET_EXPANSION_FILTER_UNKNOWN_CODE_ERROR, fc.getProperty(), fc.getOp().toCode(), fc.getValue(), cs.getVersionedUrl());
    } else {
      return createTerminologyServiceException("Code '" + fc.getValue() + "' not found in system '" + inc.getSystem() + "'");
    }
  }

  private void processFilter(ConceptSetComponent inc, ValueSetExpansionComponent exp, Parameters expParams, List<ValueSet> imports, CodeSystem cs, boolean noInactive, 
      ConceptSetFilterComponent fc, WorkingContext wc, List<WorkingContext> filters, boolean exclude, String vspath)
      throws OperationIsTooCostly {
    
    if (!fc.hasValue() || fc.getValue() == null) {
      List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
      issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, vspath, context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE,
        cs.getUrl(), fc.getProperty(), fc.getOp().toCode()), OpIssueCode.VSProcessing, null, I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE));
      throw new VSCheckerException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE, cs.getUrl(), fc.getProperty(), fc.getOp().toCode()), issues, TerminologyServiceErrorClass.INTERNAL_ERROR);
    }
    checkFilterRegex(fc, vspath);
    opContext.deadCheck("processFilter");
    if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty()) ) && fc.getOp() == FilterOperator.ISA) {
      // special: all codes in the target code system under the value
      ConceptDefinitionComponent def = filterConcept(cs, fc.getValue());
      if (def == null) {
        throw unknownFilterCode(inc, cs, fc, exclude);
      }
      if (exclude) {
        excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), def, null, imports, null, new AllConceptsFilter(allErrors), filters, exp, Integer.MAX_VALUE);
      } else {
        addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
      }
    } else if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty())) && fc.getOp() == FilterOperator.ISNOTA) {
      // special: all codes in the target code system that are not under the value
      ConceptDefinitionComponent defEx = filterConcept(cs, fc.getValue());
      if (defEx == null) {
        // as for is-a: an unknown code doesn't make is-not-a select everything
        throw unknownFilterCode(inc, cs, fc, exclude);
      }
      for (ConceptDefinitionComponent def : cs.getConceptList()) {
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), def, null, imports, defEx, new AllConceptsFilter(allErrors), filters, exp, Integer.MAX_VALUE);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, defEx, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
        }
      }
    } else if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty())) && fc.getOp() == FilterOperator.DESCENDENTOF) {
      // special: all codes in the target code system under the value
      ConceptDefinitionComponent def = filterConcept(cs, fc.getValue());
      if (def == null) {
        throw unknownFilterCode(inc, cs, fc, exclude);
      }
      for (ConceptDefinitionComponent c : def.getConceptList())
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), c, null, imports, null, new AllConceptsFilter(allErrors), filters, exp, Integer.MAX_VALUE);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), c, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
        }
      if (def.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) def.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK);
        for (ConceptDefinitionComponent c : children) {
          if (exclude) {
            excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), c, null, imports, null, new AllConceptsFilter(allErrors), filters, exp, Integer.MAX_VALUE);
          } else {
            addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), c, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
          }
        }
      }
    } else if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty())) && fc.getOp() == FilterOperator.CHILDOF) {
      // special: all codes in the target code system under the value
      ConceptDefinitionComponent def = filterConcept(cs, fc.getValue());
      if (def == null) {
        throw unknownFilterCode(inc, cs, fc, exclude);
      }
      for (ConceptDefinitionComponent c : def.getConceptList())
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), c, null, imports, null, new AllConceptsFilter(allErrors), filters, exp, 0);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), c, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, 0);
        }
      if (def.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
        List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) def.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK);
        for (ConceptDefinitionComponent c : children) {
          if (exclude) {
            excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), c, null, imports, null, new AllConceptsFilter(allErrors), filters, exp, 0);
          } else {
            addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), c, null, expParams, imports, null, new AllConceptsFilter(allErrors), noInactive, exp.getPropertyList(), filters, exp, 0);
          }
        }
      }
    } else if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty())) && fc.getOp() == FilterOperator.IN) {
      // the listed codes (comma separated) - those the code system has
      dwc.setCanBeHierarchy(false);
      String[] listed = fc.getValue().split("\\,");
      for (String v : listed) {
        ConceptDefinitionComponent def = filterConcept(cs, v.trim());
        if (def != null && passesOtherFilters(filters, cs, def.getCode())) {
          for (String code : getCodesForConcept(def, expParams)) {
            opContext.deadCheck("processFilter-in");
            if (exclude) {
              excludeCode(wc, inc.getSystem(), inc.getVersion(), code);
            } else {
              String vstatus = determineStatus(cs, def);
              addCode(wc, inc.getSystem(), inc.getVersion(), code, def.getDisplay(), cs.getLanguage(), null, withLanguage(cs, def.getDesignationList()), expParams, CodeSystemUtilities.isNotSelectable(cs, def), CodeSystemUtilities.isInactive(cs, def),
                imports, noInactive, false, exp.getPropertyList(), makeCSProps(def.getDefinition(), def.getPropertyList()), cs, null, def.getExtension(), null, exp, vstatus);
            }
          }
        }
      }
    } else if (("concept".equals(fc.getProperty()) || "code".equals(fc.getProperty())) && fc.getOp() == FilterOperator.NOTIN) {
      // every code except the listed ones (comma separated). Their descendants are not excluded, so the
      // result isn't a hierarchy
      dwc.setCanBeHierarchy(false);
      for (ConceptDefinitionComponent def : cs.getConceptList()) {
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), def, null, imports, null, new CodeListFilter(allErrors, fc.getValue()), filters, exp, Integer.MAX_VALUE);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, new CodeListFilter(allErrors, fc.getValue()), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
        }
      }
    } else if ("display".equals(fc.getProperty()) && fc.getOp() == FilterOperator.EQUAL) {
      // gg; note: wtf is this: if the filter is display=v, look up the code 'v', and see if it's display is 'v'?
      dwc.setCanBeHierarchy(false);
      ConceptDefinitionComponent def = filterConcept(cs, fc.getValue());
      if (def != null) {
        if (isNotBlank(def.getDisplay()) && isNotBlank(fc.getValue())) {
          if (def.getDisplay().contains(fc.getValue()) && passesOtherFilters(filters, cs, def.getCode())) {
            for (String code : getCodesForConcept(def, expParams)) {
              opContext.deadCheck("processFilter2");
              if (exclude) {
                excludeCode(wc, inc.getSystem(), inc.getVersion(), code);
              } else {
                String vstatus = determineStatus(cs, def);
                addCode(wc, inc.getSystem(), inc.getVersion(), code, def.getDisplay(), cs.getLanguage(), null, withLanguage(cs, def.getDesignationList()), expParams, CodeSystemUtilities.isNotSelectable(cs, def), CodeSystemUtilities.isInactive(cs, def),
                  imports, noInactive, false, exp.getPropertyList(), makeCSProps(def.getDefinition(), def.getPropertyList()), cs, null, def.getExtension(), null, exp, vstatus);
              }
            }
          }
        }
      }
    } else if (KnownProperties.isKnownProperty(cs, fc.getProperty())) {
      // notSelectable, status, inactive, deprecated have their built-in meaning, whether or not
      // the code system declares them (see KnownProperties) - checked first, as FHIRsmith does
      for (ConceptDefinitionComponent def : cs.getConceptList()) {
        KnownPropertyFilter pf = new KnownPropertyFilter(allErrors, fc, fc.getProperty());
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, imports, null, pf, filters, exp, Integer.MAX_VALUE);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, pf, noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
        }
      }
    } else if (CodeSystemUtilities.isDefinedProperty(cs, fc.getProperty()) || CodeSystemUtilities.redefinesStandardProperty(cs, fc.getProperty())) {
      for (ConceptDefinitionComponent def : cs.getConceptList()) {
        PropertyFilter pf = new PropertyFilter(allErrors, fc, CodeSystemUtilities.getPropertyDefinition(cs, fc.getProperty()));
        if (exclude) {
          excludeCodeAndDescendents(wc, cs, inc.getSystem(), inc.getVersion(), def, null, imports, null, pf, filters, exp, Integer.MAX_VALUE);
        } else {
          addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, pf, noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
        }
      }
    } else if ("code".equals(fc.getProperty()) && fc.getOp() == FilterOperator.REGEX) {
      ExecuteWithTimeout.runWithTimeout(REGEX_TIMEOUT_LIMIT, "Regex filter evaluation", () -> {
        for (ConceptDefinitionComponent def : cs.getConceptList()) {
          if (exclude) {
            excludeCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, imports, null, new RegexFilter(allErrors, fc.getValue()), filters, exp, Integer.MAX_VALUE);
          } else {
            addCodeAndDescendents(wc, cs, inc.getSystem(), cs.getVersion(), def, null, expParams, imports, null, new RegexFilter(allErrors, fc.getValue()), noInactive, exp.getPropertyList(), filters, exp, Integer.MAX_VALUE);
          }
        }
      });
    } else {
      throw fail(I18nConstants.VS_EXP_FILTER_UNK, focus.getVersionedUrl(), fc.getProperty(), fc.getOp());
    }
  }

  /**
   * A designation with no language of its own is in its code system's language (CodeSystem.language), so it
   * goes into the expansion with that language. Returns the list unchanged if there is nothing to fill in,
   * else a new list with copies that have the language. A designation merged in from a supplement that has
   * no language (see CodeSystemUtilities.mergeSupplements) is left alone: its language is unknown
   */
  private List<ConceptDefinitionDesignationComponent> withLanguage(CodeSystem cs, List<ConceptDefinitionDesignationComponent> designations) {
    if (cs == null || !cs.hasLanguage() || designations == null) {
      return designations;
    }
    List<ConceptDefinitionDesignationComponent> res = null;
    for (int i = 0; i < designations.size(); i++) {
      ConceptDefinitionDesignationComponent d = designations.get(i);
      if (!d.hasLanguage() && !d.hasUserData(UserDataNames.tx_designation_no_language)) {
        if (res == null) {
          res = new ArrayList<>(designations);
        }
        ConceptDefinitionDesignationComponent c = d.copy(EnumSet.of(Base.CopyObjectOptions.USER_DATA));
        c.setLanguage(cs.getLanguage());
        res.set(i, c);
      }
    }
    return res == null ? designations : res;
  }

  private List<ConceptDefinitionDesignationComponent> mergeDesignations(CodeSystem cs, ConceptDefinitionComponent def,
      List<ConceptDefinitionDesignationComponent> list) {
    List<ConceptDefinitionDesignationComponent> res = new ArrayList<>();
    if (def != null) {
      res.addAll(withLanguage(cs, def.getDesignationList()));
    }
    res.addAll(list);
    return res;
  }

 

  private void addFragmentWarning(ValueSetExpansionComponent exp, CodeSystem cs) {
    String url = cs.getVersionedUrl();
    for (ValueSetExpansionParameterComponent p : exp.getParameterList()) {
      if ("used-fragment".equals(p.getName()) && p.hasValueUriType() && url.equals(p.getValue().primitiveValue())) {
        return;
      }     
    }
    exp.addParameter().setName("used-fragment").setValue(new UriType(url));
    if (!exp.hasExtension(ExtensionDefinitions.EXT_UNCLOSED)) {
      exp.addExtension(ExtensionDefinitions.EXT_UNCLOSED, new BooleanType(true));
      exp.addExtension(ExtensionDefinitions.EXT_UNCLOSED_REASON, new StringType("This extension is based on a fragment of the code system "+cs.getUrl()));

    }
  }

  // a code system that reserves code spaces for users to define their own codes (codesystem-reservedCodeSpace) has
  // members that an expansion of all of it can't list - $validate-code accepts them - so the expansion isn't closed
  private void addReservedCodeSpaceWarning(ValueSetExpansionComponent exp, CodeSystem cs) {
    if (!exp.hasExtension(ExtensionDefinitions.EXT_UNCLOSED)) {
      exp.addExtension(ExtensionDefinitions.EXT_UNCLOSED, new BooleanType(true));
      exp.addExtension(ExtensionDefinitions.EXT_UNCLOSED_REASON, new StringType("The code system '"+cs.getUrl()+"' reserves code spaces for users to define their own codes, and those codes are not in the expansion"));
    }
  }

  private void addExampleWarning(ValueSetExpansionComponent exp, CodeSystem cs) {
    String url = cs.getVersionedUrl();
    for (ValueSetExpansionParameterComponent p : exp.getParameterList()) {
      if ("example".equals(p.getName()) && p.hasValueUriType() && url.equals(p.getValue().primitiveValue())) { 
        return;
      }     
    }
    exp.addParameter().setName("example").setValue(new UriType(url));
  }
  
  private List<ConceptDefinitionDesignationComponent> convertDesignations(List<ConceptReferenceDesignationComponent> list) {
    List<ConceptDefinitionDesignationComponent> res = new ArrayList<CodeSystem.ConceptDefinitionDesignationComponent>();
    for (ConceptReferenceDesignationComponent t : list) {
      ConceptDefinitionDesignationComponent c = new ConceptDefinitionDesignationComponent();
      c.setLanguage(t.getLanguage());
      if (t.hasUse()) {
        c.setUse(t.getUse());
      }
      c.setValue(t.getValue());
      c.getExtension().addAll(t.getExtension());
      res.add(c);
    }
    return res;
  }

  private String key(String uri, String version, String code) {
    return uri + (ignoreVersionWhenMatching ? "" :  "|" + version) + "#"+code;
  }

  private String key(ValueSetExpansionContainsComponent c) {
    return key(c.getSystem(), c.getVersion(), c.getCode());
  }

  private boolean passesOtherFilters(List<WorkingContext> otherFilters, CodeSystem cs, String code) {
    if (otherFilters == null) {
      return true;
    }
    String key = key(cs.getUrl(), cs.getVersion(), code);
    for (WorkingContext wc : otherFilters) {
      if (!wc.getMap().containsKey(key)) {
        return false;
      }
    }
    return true;
  }

  public boolean isDebug() {
    return debug;
  }

  public ValueSetExpander setDebug(boolean debug) {
    this.debug = debug;
    return this;
  }

  public String getSource() {
    if (sources.isEmpty()) {
      return "internal";
    } else {
      return CommaSeparatedStringBuilder.join(", ", Utilities.sorted(sources));
    }
  }


  // special case: excluding a different version from the include
  private void checkForExclusionVersionSpecialCase(ValueSetComposeComponent compose, ValueSetExpansionComponent expansion) {
    if (ignoreVersionWhenMatching) {
      return;
    }
    List<ConceptSetComponent> includes = compose.getIncludeList();
    List<ConceptSetComponent> excludes = compose.getExcludeList();

    if (!includes.isEmpty() && !excludes.isEmpty()) {
      String system = includes.get(0).getSystem();
      boolean allSameSystem = includes.stream().allMatch(i -> system != null && system.equals(i.getSystem()) && i.hasVersion())
        && excludes.stream().allMatch(e -> system.equals(e.getSystem()) && e.hasVersion());
      boolean noOverlap = includes.stream().noneMatch(i -> excludes.stream().anyMatch(e -> e.hasVersion() && e.getVersion().equals(i.getVersion())));

      if (allSameSystem && noOverlap) {
        excludeSpecialCase = true;
        if (!ignoreVersionWhenMatchingSet) {
          ignoreVersionWhenMatching = true;
          focus.getExpansion().addParameter().setName("versionsMatch").setValue(new BooleanType(true));
        }
      }
    }
  }

}