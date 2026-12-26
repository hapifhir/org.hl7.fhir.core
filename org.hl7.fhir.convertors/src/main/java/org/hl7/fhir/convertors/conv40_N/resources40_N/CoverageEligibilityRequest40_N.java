package org.hl7.fhir.convertors.conv40_N.resources40_N;

import org.hl7.fhir.convertors.context.ConversionContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.CodeableConcept40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Identifier40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Money40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.SimpleQuantity40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Boolean40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.DateTime40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.PositiveInt40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.String40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.CrossVersionElements40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Reference40_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Enumeration;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.r4.model.CoverageEligibilityRequest;

import java.util.stream.Collectors;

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

public class CoverageEligibilityRequest40_N {

  public static org.hl7.fhir.model.core.CoverageEligibilityRequest convertCoverageEligibilityRequest(org.hl7.fhir.r4.model.CoverageEligibilityRequest src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CoverageEligibilityRequest tgt = new org.hl7.fhir.model.core.CoverageEligibilityRequest();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyDomainResource(src, tgt, CrossVersionElements40_N.urls("CoverageEligibilityRequest", "5.0", new String[] {"event"}, CrossVersionElements40_N.urls("CoverageEligibilityRequest", "6.0", new String[] {"statusReason"})));
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "5.0", "event");
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "6.0", "statusReason");
    for (org.hl7.fhir.r4.model.Identifier t : src.getIdentifier())
      tgt.addIdentifier(Identifier40_N.convertIdentifier(t));
    if (src.hasStatus())
      tgt.setStatusElement(CrossVersionElements40_N.toR6Code(src.getStatusElement(), convertEligibilityRequestStatus(src.getStatusElement()), src.fhirType(), "status"));
    if (src.hasPriority())
      tgt.setPriority(CodeableConcept40_N.convertCodeableConcept(src.getPriority()));
    tgt.setPurposeList(src.getPurpose().stream()
      .map(CoverageEligibilityRequest40_N::convertEligibilityRequestPurpose)
      .filter(java.util.Objects::nonNull)
      .collect(Collectors.toList()));
    if (src.hasPatient())
      tgt.setPatient(Reference40_N.convertReference(src.getPatient()));
    // the types R4 and R6 allow differ: a value of a type the other version doesn't allow is an extension
    CrossVersionElements40_N.choiceToR6(src, src.getExtension(), src.fhirType(), "serviced", tgt, tgt.getExtension());
    if (src.hasCreated())
      tgt.setCreatedElement(DateTime40_N.convertDateTime(src.getCreatedElement()));
    if (src.hasEnterer())
      tgt.setEnterer(Reference40_N.convertReference(src.getEnterer()));
    if (src.hasProvider())
      tgt.setProvider(Reference40_N.convertReference(src.getProvider()));
    if (src.hasInsurer())
      tgt.setInsurer(Reference40_N.convertReference(src.getInsurer()));
    if (src.hasFacility())
      tgt.setFacility(Reference40_N.convertReference(src.getFacility()));
    for (org.hl7.fhir.r4.model.CoverageEligibilityRequest.SupportingInformationComponent t : src.getSupportingInfo())
      tgt.addSupportingInfo(convertSupportingInformationComponent(t));
    for (org.hl7.fhir.r4.model.CoverageEligibilityRequest.InsuranceComponent t : src.getInsurance())
      tgt.addInsurance(convertInsuranceComponent(t));
    for (org.hl7.fhir.r4.model.CoverageEligibilityRequest.DetailsComponent t : src.getItem())
      tgt.addItem(convertDetailsComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CoverageEligibilityRequest convertCoverageEligibilityRequest(org.hl7.fhir.model.core.CoverageEligibilityRequest src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.CoverageEligibilityRequest tgt = new org.hl7.fhir.r4.model.CoverageEligibilityRequest();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyDomainResource(src, tgt);
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "5.0", "event");
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "6.0", "statusReason");
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList())
      tgt.addIdentifier(Identifier40_N.convertIdentifier(t));
    if (src.hasStatus())
      tgt.setStatusElement(CrossVersionElements40_N.toR4Code(src.getStatusElement(), convertEligibilityRequestStatus(src.getStatusElement()), src.fhirType(), "status"));
    if (src.hasPriority())
      tgt.setPriority(CodeableConcept40_N.convertCodeableConcept(src.getPriority()));
    tgt.setPurpose(src.getPurposeList().stream()
      .map(CoverageEligibilityRequest40_N::convertEligibilityRequestPurpose)
      .filter(java.util.Objects::nonNull)
      .collect(Collectors.toList()));
    if (src.hasPatient())
      tgt.setPatient(Reference40_N.convertReference(src.getPatient()));
    CrossVersionElements40_N.choiceToR4(src, src.getExtension(), src.fhirType(), "serviced", tgt, tgt.getExtension());
    if (src.hasCreated())
      tgt.setCreatedElement(DateTime40_N.convertDateTime(src.getCreatedElement()));
    if (src.hasEnterer())
      tgt.setEnterer(Reference40_N.convertReference(src.getEnterer()));
    if (src.hasProvider())
      tgt.setProvider(Reference40_N.convertReference(src.getProvider()));
    if (src.hasInsurer())
      tgt.setInsurer(Reference40_N.convertReference(src.getInsurer()));
    if (src.hasFacility())
      tgt.setFacility(Reference40_N.convertReference(src.getFacility()));
    for (org.hl7.fhir.model.core.CoverageEligibilityRequest.SupportingInformationComponent t : src.getSupportingInfoList())
      tgt.addSupportingInfo(convertSupportingInformationComponent(t));
    for (org.hl7.fhir.model.core.CoverageEligibilityRequest.InsuranceComponent t : src.getInsuranceList())
      tgt.addInsurance(convertInsuranceComponent(t));
    for (org.hl7.fhir.model.core.CoverageEligibilityRequest.DetailsComponent t : src.getItemList())
      tgt.addItem(convertDetailsComponent(t));
    return tgt;
  }

  static public org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.Enumerations.FinancialResourceStatusCodes> convertEligibilityRequestStatus(org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.CoverageEligibilityRequest.EligibilityRequestStatus> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      Enumeration<Enumerations.FinancialResourceStatusCodes> tgt = new Enumeration<>(new Enumerations.FinancialResourceStatusCodesEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case ACTIVE:
                  tgt.setValue(Enumerations.FinancialResourceStatusCodes.ACTIVE);
                  break;
              case CANCELLED:
                  tgt.setValue(Enumerations.FinancialResourceStatusCodes.CANCELLED);
                  break;
              case DRAFT:
                  tgt.setValue(Enumerations.FinancialResourceStatusCodes.DRAFT);
                  break;
              case ENTEREDINERROR:
                  tgt.setValue(Enumerations.FinancialResourceStatusCodes.ENTEREDINERROR);
                  break;
              default:
                  tgt.setValue(Enumerations.FinancialResourceStatusCodes.NULL);
                  break;
          }
      }
      return tgt;
  }

  static public org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.CoverageEligibilityRequest.EligibilityRequestStatus> convertEligibilityRequestStatus(org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.Enumerations.FinancialResourceStatusCodes> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      org.hl7.fhir.r4.model.Enumeration<CoverageEligibilityRequest.EligibilityRequestStatus> tgt = new org.hl7.fhir.r4.model.Enumeration<>(new CoverageEligibilityRequest.EligibilityRequestStatusEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case ACTIVE:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestStatus.ACTIVE);
                  break;
              case CANCELLED:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestStatus.CANCELLED);
                  break;
              case DRAFT:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestStatus.DRAFT);
                  break;
              case ENTEREDINERROR:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestStatus.ENTEREDINERROR);
                  break;
              default:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestStatus.NULL);
                  break;
          }
      }
      return tgt;
  }

  static public org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose> convertEligibilityRequestPurpose(org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.CoverageEligibilityRequest.EligibilityRequestPurpose> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      Enumeration<org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose> tgt = new Enumeration<>(new org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case AUTHREQUIREMENTS:
                  tgt.setValue(org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.AUTHREQUIREMENTS);
                  break;
              case BENEFITS:
                  tgt.setValue(org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.BENEFITS);
                  break;
              case DISCOVERY:
                  tgt.setValue(org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.DISCOVERY);
                  break;
              case VALIDATION:
                  tgt.setValue(org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.VALIDATION);
                  break;
              default:
                  tgt.setValue(org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.NULL);
                  break;
          }
      }
      return tgt;
  }

  static public org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.CoverageEligibilityRequest.EligibilityRequestPurpose> convertEligibilityRequestPurpose(org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      org.hl7.fhir.r4.model.Enumeration<CoverageEligibilityRequest.EligibilityRequestPurpose> tgt = new org.hl7.fhir.r4.model.Enumeration<>(new CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case AUTHREQUIREMENTS:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestPurpose.AUTHREQUIREMENTS);
                  break;
              case BENEFITS:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestPurpose.BENEFITS);
                  break;
              case DISCOVERY:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestPurpose.DISCOVERY);
                  break;
              case VALIDATION:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestPurpose.VALIDATION);
                  break;
              default:
                  tgt.setValue(CoverageEligibilityRequest.EligibilityRequestPurpose.NULL);
                  break;
          }
      }
      return tgt;
  }

  public static org.hl7.fhir.model.core.CoverageEligibilityRequest.SupportingInformationComponent convertSupportingInformationComponent(org.hl7.fhir.r4.model.CoverageEligibilityRequest.SupportingInformationComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CoverageEligibilityRequest.SupportingInformationComponent tgt = new org.hl7.fhir.model.core.CoverageEligibilityRequest.SupportingInformationComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasSequence())
      tgt.setSequenceElement(PositiveInt40_N.convertPositiveInt(src.getSequenceElement()));
    if (src.hasInformation())
      tgt.setInformation(Reference40_N.convertReference(src.getInformation()));
    if (src.hasAppliesToAll())
      tgt.setAppliesToAllElement(Boolean40_N.convertBoolean(src.getAppliesToAllElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CoverageEligibilityRequest.SupportingInformationComponent convertSupportingInformationComponent(org.hl7.fhir.model.core.CoverageEligibilityRequest.SupportingInformationComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.CoverageEligibilityRequest.SupportingInformationComponent tgt = new org.hl7.fhir.r4.model.CoverageEligibilityRequest.SupportingInformationComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasSequence())
      tgt.setSequenceElement(PositiveInt40_N.convertPositiveInt(src.getSequenceElement()));
    if (src.hasInformation())
      tgt.setInformation(Reference40_N.convertReference(src.getInformation()));
    if (src.hasAppliesToAll())
      tgt.setAppliesToAllElement(Boolean40_N.convertBoolean(src.getAppliesToAllElement()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.CoverageEligibilityRequest.InsuranceComponent convertInsuranceComponent(org.hl7.fhir.r4.model.CoverageEligibilityRequest.InsuranceComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CoverageEligibilityRequest.InsuranceComponent tgt = new org.hl7.fhir.model.core.CoverageEligibilityRequest.InsuranceComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasFocal())
      tgt.setFocalElement(Boolean40_N.convertBoolean(src.getFocalElement()));
    if (src.hasCoverage())
      tgt.setCoverage(Reference40_N.convertReference(src.getCoverage()));
    if (src.hasBusinessArrangement())
      tgt.setBusinessArrangementElement(String40_N.convertString(src.getBusinessArrangementElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CoverageEligibilityRequest.InsuranceComponent convertInsuranceComponent(org.hl7.fhir.model.core.CoverageEligibilityRequest.InsuranceComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.CoverageEligibilityRequest.InsuranceComponent tgt = new org.hl7.fhir.r4.model.CoverageEligibilityRequest.InsuranceComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasFocal())
      tgt.setFocalElement(Boolean40_N.convertBoolean(src.getFocalElement()));
    if (src.hasCoverage())
      tgt.setCoverage(Reference40_N.convertReference(src.getCoverage()));
    if (src.hasBusinessArrangement())
      tgt.setBusinessArrangementElement(String40_N.convertString(src.getBusinessArrangementElement()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.CoverageEligibilityRequest.DetailsComponent convertDetailsComponent(org.hl7.fhir.r4.model.CoverageEligibilityRequest.DetailsComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CoverageEligibilityRequest.DetailsComponent tgt = new org.hl7.fhir.model.core.CoverageEligibilityRequest.DetailsComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    for (org.hl7.fhir.r4.model.PositiveIntType t : src.getSupportingInfoSequence())
      tgt.getSupportingInfoSequenceList().add(PositiveInt40_N.convertPositiveInt(t));
    if (src.hasCategory())
      tgt.setCategory(CodeableConcept40_N.convertCodeableConcept(src.getCategory()));
    if (src.hasProductOrService())
      tgt.setProductOrService(CodeableConcept40_N.convertCodeableConcept(src.getProductOrService()));
    for (org.hl7.fhir.r4.model.CodeableConcept t : src.getModifier())
      tgt.addModifier(CodeableConcept40_N.convertCodeableConcept(t));
    if (src.hasProvider())
      tgt.setProvider(Reference40_N.convertReference(src.getProvider()));
    if (src.hasQuantity())
      tgt.setQuantity(SimpleQuantity40_N.convertSimpleQuantity(src.getQuantity()));
    if (src.hasUnitPrice())
      tgt.setUnitPrice(Money40_N.convertMoney(src.getUnitPrice()));
    if (src.hasFacility())
      tgt.setFacility(Reference40_N.convertReference(src.getFacility()));
    for (org.hl7.fhir.r4.model.CoverageEligibilityRequest.DiagnosisComponent t : src.getDiagnosis())
      tgt.addDiagnosis(convertDiagnosisComponent(t));
    for (org.hl7.fhir.r4.model.Reference t : src.getDetail()) tgt.addDetail(Reference40_N.convertReference(t));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CoverageEligibilityRequest.DetailsComponent convertDetailsComponent(org.hl7.fhir.model.core.CoverageEligibilityRequest.DetailsComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.CoverageEligibilityRequest.DetailsComponent tgt = new org.hl7.fhir.r4.model.CoverageEligibilityRequest.DetailsComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    for (org.hl7.fhir.model.core.PositiveIntType t : src.getSupportingInfoSequenceList())
      tgt.getSupportingInfoSequence().add(PositiveInt40_N.convertPositiveInt(t));
    if (src.hasCategory())
      tgt.setCategory(CodeableConcept40_N.convertCodeableConcept(src.getCategory()));
    if (src.hasProductOrService())
      tgt.setProductOrService(CodeableConcept40_N.convertCodeableConcept(src.getProductOrService()));
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getModifierList())
      tgt.addModifier(CodeableConcept40_N.convertCodeableConcept(t));
    if (src.hasProvider())
      tgt.setProvider(Reference40_N.convertReference(src.getProvider()));
    if (src.hasQuantity())
      tgt.setQuantity(SimpleQuantity40_N.convertSimpleQuantity(src.getQuantity()));
    if (src.hasUnitPrice())
      tgt.setUnitPrice(Money40_N.convertMoney(src.getUnitPrice()));
    if (src.hasFacility())
      tgt.setFacility(Reference40_N.convertReference(src.getFacility()));
    for (org.hl7.fhir.model.core.CoverageEligibilityRequest.DiagnosisComponent t : src.getDiagnosisList())
      tgt.addDiagnosis(convertDiagnosisComponent(t));
    for (org.hl7.fhir.model.core.Reference t : src.getDetailList()) tgt.addDetail(Reference40_N.convertReference(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.CoverageEligibilityRequest.DiagnosisComponent convertDiagnosisComponent(org.hl7.fhir.r4.model.CoverageEligibilityRequest.DiagnosisComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CoverageEligibilityRequest.DiagnosisComponent tgt = new org.hl7.fhir.model.core.CoverageEligibilityRequest.DiagnosisComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasDiagnosis())
      tgt.setDiagnosis(CodeableConcept40_N.convertChoiceToCodeableReference(src.getDiagnosis()));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CoverageEligibilityRequest.DiagnosisComponent convertDiagnosisComponent(org.hl7.fhir.model.core.CoverageEligibilityRequest.DiagnosisComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.CoverageEligibilityRequest.DiagnosisComponent tgt = new org.hl7.fhir.r4.model.CoverageEligibilityRequest.DiagnosisComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasDiagnosis())
      tgt.setDiagnosis(CodeableConcept40_N.convertCodeableReferenceToChoice(src.getDiagnosis()));
    return tgt;
  }
}