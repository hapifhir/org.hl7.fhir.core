package org.hl7.fhir.validation.service;

import org.hl7.fhir.services.validation.IResourceValidator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Element.SpecialElement;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Element.SpecialElement;
import org.hl7.fhir.services.validation.IMessagingServices;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.instance.advisor.BasePolicyAdvisorForFullValidation;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DisabledValidationPolicyAdvisor implements IValidationPolicyAdvisor {

  private IValidationPolicyAdvisor policyAdvisor = new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS, null);

  @Override
  public ReferenceValidationPolicy getReferencePolicy() {
    return ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS;
  }

  @Override
  public Set<String> getCheckReferencesTo() {
    return new HashSet<>();
  }

  @Override
  public boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    return policyAdvisor.isSuppressMessageId(path, messageId, theMessageArguments);
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                               StructureDefinition structure, ElementDefinition element, String containerType, String containerId,
                                                               SpecialElement containingResourceType, String path, String url) {
    return policyAdvisor.policyForContained(validator, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  @Override
  public EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type, String path) {
    return policyAdvisor.policyForResource(validator, appContext, type, path);
  }

  @Override
  public EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
      StructureDefinition structure, ElementDefinition element, String path) {
    return policyAdvisor.policyForElement(validator, appContext, structure, element, path);
  }

  @Override
  public EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
      String stackPath, ElementDefinition definition, StructureDefinition structure, BindingKind kind,
      AdditionalBindingPurpose purpose, ValueSet valueSet, List<String> systems) {
    return policyAdvisor.policyForCodedContent(validator, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  @Override
  public List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
                                                                 String stackPath, ElementDefinition definition, StructureDefinition structure, Element resource, boolean valid,
                                                                 IMessagingServices msgServices, List<ValidationMessage> messages) {
    return policyAdvisor.getImpliedProfilesForResource(validator, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
  }

  @Override
  public String relativeDatePlaceHolder() {
    return null;
  }

  public IValidationPolicyAdvisor getPolicyAdvisor() {
    return policyAdvisor;
  }

  public IValidationPolicyAdvisor setPolicyAdvisor(IValidationPolicyAdvisor policyAdvisor) {
    this.policyAdvisor = policyAdvisor;
    return this;
  }

  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    return ReferenceValidationPolicy.IGNORE;
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext, SpecialValidationRule rule, String stackPath, Element resource, Element element) {
    return policyAdvisor.policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
  }
}
