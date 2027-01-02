package org.hl7.fhir.services.validation.constants;




public enum BindingKind {
  /**
   * The primary binding e.g. ElementDefinition.binding.valueSet
   */
  PRIMARY,
  
  /**
   * The max value set
   */
  MAX_VS,
  
  /**
   * An additional binding (ElementDefinition.binding.additional). Which one is given by its purpose
   */
  ADDITIONAL;

}
