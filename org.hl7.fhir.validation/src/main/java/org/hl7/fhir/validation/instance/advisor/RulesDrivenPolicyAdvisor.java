package org.hl7.fhir.validation.instance.advisor;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.validation.IMessagingServices;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidationFrame;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import javax.annotation.Nonnull;

@Slf4j
public class RulesDrivenPolicyAdvisor extends BasePolicyAdvisorForFullValidation {

  private IValidationPolicyAdvisor base;
  
  public RulesDrivenPolicyAdvisor(ReferenceValidationPolicy refpol, Set<String> referencesTo) {
    super(refpol, referencesTo);
    base = null;
  }

  public RulesDrivenPolicyAdvisor(IValidationPolicyAdvisor base) {
    super(base.getReferencePolicy(), base.getCheckReferencesTo());
    this.base = base;
  }

  private class SuppressMessageRule {
    private String id;
    private String path;
    private String[] pathSegments;
    private boolean regex;
    
    protected SuppressMessageRule(@Nonnull String id, String path, boolean regex) {
      super();
      this.id = id;
      this.path = path;
      String[] pathSegments = path.split("\\.");
      this.pathSegments = pathSegments;
      this.regex = regex;
    }

    protected SuppressMessageRule(@Nonnull String id) {
      super();
      this.id = id;
    }

    public boolean matches(@Nonnull String mid, @Nonnull String path, String[] p, Object... theMessageArguments) {
      if (regex) {
        try {
          return stringMatches(id, mid) && regexMatches(this.path, path);
        } catch (TimeoutException e) {
          throw new RuntimeException(e);
        }
      } else {
        return stringMatches(id, mid) && pathMatches(pathSegments, p);
      }
    }
  }
  
  // string matching 

  boolean pathMatches(String[] specifier, String[] actual) {
    if (specifier == null) {
      return true;
    }
    for (int i = 0; i < specifier.length; i++) {
      if (i == actual.length) {
        return false;
      } else if (!pathSegmentMatches(specifier[i], actual[i])) {
        return false;
      }
    }
    if (actual.length > specifier.length) {
      return specifier[specifier.length-1].equals("*");
    } else {
      return true;
    }
  }

  boolean pathSegmentMatches(String specifier, String actual) {
    if ("*".equals(specifier)) {
      return true;
    } else if (!specifier.contains("[")) {
      if (actual.contains("[")) {
        actual = actual.substring(0, actual.indexOf("["));
      }
      return specifier.equals(actual);
    } else {      
      return specifier.equals(actual);
    }
  }

  boolean stringMatches(String specifier, @Nonnull String actual) {
    if (specifier == null) {
      return true;
    } else if (specifier.endsWith("*")) {
      return specifier.substring(0, specifier.length()-1).equalsIgnoreCase(actual.substring(0, Integer.min(specifier.length()-1, actual.length())));      
    } else {
      return specifier.equalsIgnoreCase(actual);
    }
  }
  
  boolean regexMatches(String specifier, @Nonnull String actual) throws TimeoutException {
    if (specifier == null) {
      return true;
    } else {
      return RegexTimeout.matches(actual, specifier);
    }
  }
  
  private List<SuppressMessageRule> suppressMessageRules = new ArrayList<>();
  private int suppressed = 0;

  protected void addSuppressMessageRule(@Nonnull String id, String path, boolean regex) {
    log.debug("SuppressingRule was added for: " + id + " at path " + path + " as regex?: " + regex);
    // check the rule now: a rule that can't be evaluated would otherwise stop the validation at the first message with this id
    if (path == null) {
      throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': no path");
    } else if (regex) {
      String err = RegexTimeout.syntaxError(path);
      if (err != null) {
        throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': the regular expression '" + path + "' is not valid: " + err);
      }
    } else if (!path.isEmpty() && path.replace(".", "").isEmpty()) {
      // a path of dots only has no segments to match
      throw new IllegalArgumentException("Invalid rule for suppressing the message '" + id + "': the path '" + path + "' is not valid");
    }
    suppressMessageRules.add(new SuppressMessageRule(id, path, regex));
  }
  
  protected void addSuppressMessageRule(@Nonnull String id) {
    log.debug("SuppressingRule was added for: " + id);
    suppressMessageRules.add(new SuppressMessageRule(id));
  }
  
  @Override
  public boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    String[] p = path.split("\\.");
    for (SuppressMessageRule rule : suppressMessageRules) {
      boolean isMatch = rule.matches(messageId, path, p, theMessageArguments);
      if (isMatch) {
        log.debug("Suppressed: " + messageId + " at path " + path + " with rule-path: " + rule.path);
        return true;
      }
    }
    if (base != null) {
      return base.isSuppressMessageId(path, messageId, theMessageArguments);
    } else {
      return super.isSuppressMessageId(path, messageId, theMessageArguments);
    }
  }

  
  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    if (base != null) {
      return base.policyForReference(validator, frame, appContext, path, url, destinationType);      
    } else {
      return super.policyForReference(validator, appContext, path, url, destinationType);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext,
                                                      String path,
                                                      String url,
                                                      ReferenceDestinationType destinationType) {
    // the form without the frame: for a caller that has none
    return policyForReference(validator, null, appContext, path, url, destinationType);
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               String path,
                                                               String url) {
    if (base != null) {
      return base.policyForContained(validator, frame, appContext, structure, element, containerType, containerId, containingResourceType, path, url);      
    } else {
      return super.policyForContained(validator, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               String path,
                                                               String url) {
    // the form without the frame: for a caller that has none
    return policyForContained(validator, null, appContext, structure, element, containerType, containerId, containingResourceType, path, url);
  }

  @Override
  public EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
      StructureDefinition type,
      String path) {
    if (base != null) {
      return base.policyForResource(validator, frame, appContext, type, path);      
    } else {
      return super.policyForResource(validator, appContext, type, path);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type,
      String path) {
    // the form without the frame: for a caller that has none
    return policyForResource(validator, null, appContext, type, path);
  }

  @Override
  public EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path) {
    if (base != null) {
      return base.policyForElement(validator, frame, appContext, structure, element, path);      
    } else {
      return super.policyForElement(validator, appContext, structure, element, path);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
                                                      StructureDefinition structure,
                                                      ElementDefinition element,
                                                      String path) {
    // the form without the frame: for a caller that has none
    return policyForElement(validator, null, appContext, structure, element, path);
  }
  
  @Override
  public EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        BindingKind kind,
                                                        AdditionalBindingPurpose purpose,
                                                        ValueSet valueSet,
                                                        List<String> systems) {
    if (base != null) {
      return base.policyForCodedContent(validator, frame, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);      
    } else {
      return super.policyForCodedContent(validator, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        BindingKind kind,
                                                        AdditionalBindingPurpose purpose,
                                                        ValueSet valueSet,
                                                        List<String> systems) {
    // the form without the frame: for a caller that has none
    return policyForCodedContent(validator, null, appContext, stackPath, definition, structure, kind, purpose, valueSet, systems);
  }

  @Override
  public List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, IValidationFrame frame, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        Element resource,
                                                        boolean valid,
                                                        IMessagingServices msgServices,
                                                        List<ValidationMessage> messages) {
    if (base != null) {
      return base.getImpliedProfilesForResource(validator, frame, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);      
    } else {
      return super.getImpliedProfilesForResource(validator, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
                                                        String stackPath,
                                                        ElementDefinition definition,
                                                        StructureDefinition structure,
                                                        Element resource,
                                                        boolean valid,
                                                        IMessagingServices msgServices,
                                                        List<ValidationMessage> messages) {
    // the form without the frame: for a caller that has none
    return getImpliedProfilesForResource(validator, null, appContext, stackPath, definition, structure, resource, valid, msgServices, messages);
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, IValidationFrame frame, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element) {
    if (base != null) {
      return base.policyForSpecialValidation(validator, frame, appContext, rule, stackPath, resource, element);
    } else {
      // the form without the frame, which a subclass may have overridden
      return policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    }
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext,
      SpecialValidationRule rule,
      String stackPath,
      Element resource,
      Element element) {
    if (base != null) {
      return base.policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    } else {
      return super.policyForSpecialValidation(validator, appContext, rule, stackPath, resource, element);
    }
  }

  @Override
  public String relativeDatePlaceHolder() {
    if (base != null) {
      return base.relativeDatePlaceHolder();
    } else {
      return super.relativeDatePlaceHolder();
    }
  }

  
}
