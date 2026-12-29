package org.hl7.fhir.model;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;

/**
 * Post Validation Information
 * Added by the validator during validation, retained for interest: that the content was matched to a definition
 * in a profile, why, and whether it's valid against it (false until the validator has finished checking).
 *
 * What was matched never changes, and valid can be set and read from any thread (see Base.addDefinition)
 *
 */
public class ValidationInformation {

  public enum ValidationReason {
    Validation, MatchingSlice, Expression
  }

  public enum ProfileSource {
    BaseDefinition, ConfigProfile, MetaProfile, ProfileDependency, FromExpression
  }

  public static class ValidationMode {
    private ValidationReason reason;
    private ProfileSource source;
    public ValidationMode(ValidationReason reason, ProfileSource source) {
      super();
      this.reason = reason;
      this.source = source;
    }
    public ValidationReason getReason() {
      return reason;
    }
    public ProfileSource getSource() {
      return source;
    }
    public ValidationMode withSource(ProfileSource source) {
      ValidationMode res = new ValidationMode(reason, source);
      return res;
    }
    public ValidationMode withReason(ValidationReason reason) {
      ValidationMode res = new ValidationMode(reason, source);
      return res;
    }
  }

  private final StructureDefinition structure;
  private final ElementDefinition definition;
  private final ValidationReason reason;
  private final ProfileSource source;
  private volatile boolean valid;

  public ValidationInformation(StructureDefinition structure, ElementDefinition definition, ValidationMode mode) {
    super();
    this.structure = structure;
    this.definition = definition;
    this.reason = mode.reason;
    this.source = mode.source;
  }

  public StructureDefinition getStructure() {
    return structure;
  }

  public ElementDefinition getDefinition() {
    return definition;
  }

  public ValidationReason getReason() {
    return reason;
  }

  public ProfileSource getSource() {
    return source;
  }

  public boolean isValid() {
    return valid;
  }

  public void setValid(boolean valid) {
    this.valid = valid;
  }

}
