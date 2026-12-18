package org.hl7.fhir.validation.profile;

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


import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.hl7.fhir.validation.ValidationFrame;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

import javax.annotation.Nonnull;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionConstraintComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidatorSettings;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import javax.annotation.Nonnull;

public class ProfileValidator extends BaseValidator {

  private boolean checkAggregation = false;
  private boolean allowDoubleQuotesInFHIRPath = false;
  private FHIRPathEngine fpe;

  @Override
  protected Source messageSource() {
    return Source.ProfileValidator; // working with StructureDefinitions
  }

  public ProfileValidator(IWorkerContext context, XVerExtensionManager xverManager) {
    super(context, xverManager);
    fpe = new FHIRPathEngine(context);
    fpe.setAllowDoubleQuotes(allowDoubleQuotesInFHIRPath);
  }

  @Deprecated(forRemoval = true)
  private ValidatorSettings singleThreadSettings;
  @Deprecated(forRemoval = true)
  private ValidatorSession singleThreadSession;

  /**
   * The constructor from before the validator was made thread safe: the settings and the session are kept, and used
   * by validate(profile, forBuild). Use ProfileValidator(context, xverManager) and validate(frame, profile, forBuild)
   */
  @Deprecated(forRemoval = true)
  public ProfileValidator(IWorkerContext context, @Nonnull ValidatorSettings settings, XVerExtensionManager xverManager, ValidatorSession session) {
    this(context, xverManager);
    singleThreadSettings = settings;
    singleThreadSession = session != null ? session : new ValidatorSession();
  }

  /**
   * Only for a validator made with the deprecated constructor
   */
  @Deprecated(forRemoval = true)
  public List<ValidationMessage> validate(StructureDefinition profile, boolean forBuild) {
    if (singleThreadSettings == null) {
      throw new IllegalStateException("This ProfileValidator was not created with settings: use validate(frame, profile, forBuild)");
    }
    return validate(new ValidationFrame(singleThreadSettings, singleThreadSession, new ArrayList<>()), profile, forBuild);
  }

  public boolean isCheckAggregation() {
    return checkAggregation;
  }

  public void setCheckAggregation(boolean checkAggregation) {
    this.checkAggregation = checkAggregation;
  }

  public boolean isAllowDoubleQuotesInFHIRPath() {
    return allowDoubleQuotesInFHIRPath;
  }

  public void setAllowDoubleQuotesInFHIRPath(boolean allowDoubleQuotesInFHIRPath) {
    this.allowDoubleQuotesInFHIRPath = allowDoubleQuotesInFHIRPath;
  }

  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, IssueType type, String path, boolean b, String msg) {
    String rn = path.contains(".") ? path.substring(0, path.indexOf(".")) : path;
    return super.ruleHtml(frame, errors, NO_RULE_DATE, type, path, b, msg, "<a href=\""+(rn.toLowerCase())+".html\">"+rn+"</a>: "+Utilities.escapeXml(msg));
  }

  public List<ValidationMessage> validate(ValidationFrame frame, StructureDefinition profile, boolean forBuild) {
    List<ValidationMessage> errors = new ArrayList<ValidationMessage>();
    
    // must have a FHIR version- GF#3160
    String s = (profile.getKind() == StructureDefinitionKind.LOGICAL) ? "Logical Models" : "Profiles";
    warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getUrl(), profile.hasFhirVersion(), s+" SHOULD state the FHIR Version on which they are based");
    warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getUrl(), profile.hasVersion(), s+" SHOULD state their own version");
    
    // extensions must be defined
    for (ElementDefinition ec : profile.getDifferential().getElementList())
      checkExtensions(frame, profile, errors, "differential", ec);
    rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, profile.getId(), profile.hasSnapshot(), "missing Snapshot at "+profile.getName()+"."+profile.getName());
    for (ElementDefinition ec : profile.getSnapshot().getElementList()) 
      checkExtensions(frame, profile, errors, "snapshot", ec);

    if (rule(frame, errors, NO_RULE_DATE, IssueType.STRUCTURE, profile.getId(), profile.hasSnapshot(), "A snapshot is required")) {
      Hashtable<String, ElementDefinition> snapshotElements = new Hashtable<String, ElementDefinition>();
      for (ElementDefinition ed : profile.getSnapshot().getElementList()) {
        snapshotElements.put(ed.getId(), ed);
        for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
          if (forBuild) {
            if (!inExemptList(inv.getKey())) {
//              if (rule(errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId()+"::"+ed.getPath()+"::"+inv.getKey(), inv.hasExpression(), "The invariant has no FHIR Path expression ("+inv.getXpath()+")")) {
//                try {
//                  fpe.check(null, profile.getType(), ed.getPath(), inv.getExpression()); // , inv.hasXpath() && inv.getXpath().startsWith("@value")
//                } catch (Exception e) {
//                  // rule(errors, UNKNOWN_DATE_TIME, IssueType.STRUCTURE, profile.getId()+"::"+ed.getPath()+"::"+inv.getId(), false, e.getMessage());
//                }
//              } 
            }
          }
        }
      }
      if (snapshotElements != null) {
        for (ElementDefinition diffElement : profile.getDifferential().getElementList()) {
          if (diffElement == null)
            throw new Error("Diff Element is null - this is not an expected thing");
          ElementDefinition snapElement = snapshotElements.get(diffElement.getId());
          if (snapElement!=null) { // Happens with profiles in the main build - should be able to fix once snapshot generation is fixed - Lloyd
            if (checkAggregation) {
              for (TypeRefComponent type : snapElement.getTypeList()) {
                if ("http://hl7.org/fhir/Reference".equals(type.getWorkingCode()) || "http://hl7.org/fhir/canonical".equals(type.getWorkingCode())) {
                  warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, diffElement.getId(), type.hasAggregation(), "Elements with type Reference or canonical should declare aggregation");
                }
              }
            }
          }
        }
      }
    }
    return errors;
  }

  // these are special cases
  private boolean inExemptList(String key) {
    return key.startsWith("txt-");
  }

  private boolean checkExtensions(ValidationFrame frame, StructureDefinition profile, List<ValidationMessage> errors, String kind, ElementDefinition ec) {
    if (!ec.getTypeList().isEmpty() && "Extension".equals(ec.getTypeList().get(0).getWorkingCode()) && ec.getTypeList().get(0).hasProfile()) {
      String url = ec.getTypeList().get(0).getProfileList().get(0).getValue();
      StructureDefinition defn = context.fetchResource(StructureDefinition.class, url, ExtensionUtilities.getVersionResolutionRules(ec.getTypeList().get(0).getProfileList().get(0)));
      if (defn == null) {
        defn = getXverExt(frame, profile, errors, url);
      }
      return rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId(), defn != null, "Unable to find Extension '"+url+"' referenced at "+profile.getUrl()+" "+kind+" "+ec.getPath()+" ("+ec.getSliceName()+")");
    } else {
      return true;
    }
  }

 
}