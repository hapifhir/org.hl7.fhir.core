package org.hl7.fhir.validation.service;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Element.SpecialElement;
import org.hl7.fhir.services.validation.IMessagingServices;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidationFrame;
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
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                               StructureDefinition structure, ElementDefinition element, String containerType, String containerId,
                                                               SpecialElement containingResourceType, String path, String url) {
    return policyAdvisor.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                               StructureDefinition structure, ElementDefinition element, String containerType, String containerId,
                                                               SpecialElement containingResourceType, String path, String url) {
    // the form without the frame: for a caller that has none
    return policyForContained(validator, null, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  @Override
  public EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition type, String path) {
    return policyAdvisor.policyForResource(validator, frame, appContext, type, path);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type, String path) {
    // the form without the frame: for a caller that has none
    return policyForResource(validator, null, appContext, type, path);
  }

  @Override
  public EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure, ElementDefinition element, String path) {
    return policyAdvisor.policyForElement(validator, frame, appContext, structure, element, path);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
      StructureDefinition structure, ElementDefinition element, String path) {
    // the form without the frame: for a caller that has none
    return policyForElement(validator, null, appContext, structure, element, path);
  }

  @Override
  public EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, IValidationFrame frame, Object appContext,
      String stackPath, ElementDefinition definition, StructureDefinition structure, BindingKind kind,
      AdditionalBindingPurpose purpose, ValueSet valueSet, List<String> systems) {
    return policyAdvisor.policyForCodedContent(validator, frame, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
      String stackPath, ElementDefinition definition, StructureDefinition structure, BindingKind kind,
      AdditionalBindingPurpose purpose, ValueSet valueSet, List<String> systems) {
    // the form without the frame: for a caller that has none
    return policyForCodedContent(validator, null, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  @Override
  public List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                                 String stackPath, ElementDefinition definition, StructureDefinition structure, Element resource, boolean valid,
                                                                 IMessagingServices msgServices, List<ValidationMessage> messages) {
    return policyAdvisor.getImpliedProfilesForResource(validator, frame, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
                                                                 String stackPath, ElementDefinition definition, StructureDefinition structure, Element resource, boolean valid,
                                                                 IMessagingServices msgServices, List<ValidationMessage> messages) {
    // the form without the frame: for a caller that has none
    return getImpliedProfilesForResource(validator, null, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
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
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      StructureDefinition structure, ElementDefinition element,
                                                      String path, String url, ReferenceDestinationType destinationType) {
    if (destinationType == ReferenceDestinationType.CONTAINED || destinationType == ReferenceDestinationType.INTERNAL) {
      return policyAdvisor.policyForReference(validator, frame, appContext, structure, element, path, url, destinationType);
    } else {
      // references that point outside what is being validated are not followed
      return policyForReference(validator, frame, appContext, path, url, destinationType);
    }
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure, ElementDefinition element, String containerType, String containerId,
      Element.SpecialElement containingResourceType, Element resource, String path, String url) {
    return policyAdvisor.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, resource, path, url);
  }

  @Override
  public InvariantValidationAction policyForInvariant(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition structure, ElementDefinition element, String path, String key) {
    return policyAdvisor.policyForInvariant(validator, frame, appContext, structure, element, path, key);
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, IValidationFrame frame, Object appContext, SpecialValidationRule rule, String stackPath, Element resource, Element element) {
    return policyAdvisor.policyForSpecialValidation(validator, frame, appContext, rule, stackPath, resource, element);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext, SpecialValidationRule rule, String stackPath, Element resource, Element element) {
    // the form without the frame: for a caller that has none
    return policyForSpecialValidation(validator, null, appContext, rule, stackPath, resource, element);
  }
}
