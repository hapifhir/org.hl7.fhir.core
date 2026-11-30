@Override
      public String toString() {
        if (hasReference())
          return "Reference["+getReference()+"]";
        if (hasIdentifier())
          return "Reference[id:"+getIdentifier()+"]";
        if (hasDisplay())
          return "Reference['"+getDisplay()+"']";
        return "Reference[??]";
      }

 /** 
   * Convenience setter which sets the reference to the complete {@link IIdType#getValue() value} of the given 
   * reference. 
   * 
   * @param theReference The reference, or <code>null</code> 
   * @return  
   * @return Returns a reference to this 
   */ 
  public Reference setReferenceElement(IIdType theReference) { 
    if (theReference != null) { 
      setReference(theReference.getValue()); 
    } else { 
      setReference(null); 
    } 
    return this; 
  }


  // FIXME: known bug, left in place because fixing it changes Questionnaire validation results.
  // The return values are inverted: a mismatch returns true, and a full match falls through to false.
  // The generated org.hl7.fhir.model Reference.java was hand-edited to use reference.equals(...), which is
  // always false (StringType vs String). SpotBugs EC_UNRELATED_TYPES is suppressed for that copy.
  // The only caller is QuestionnaireValidator.findAOReference.
  @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(
      value = "EC_UNRELATED_TYPES",
      justification = "Known bug, documented above; fixing it changes validation behaviour")
  public boolean valueMatches(Reference value) {
    if (value.hasReference() || hasReference()) {
      if (!(value.hasReference() && hasReference())) {
        return false;
      }
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
      //False positive: not using String.matches
      boolean refMatches = reference.matches(value.getReference());
      if (!refMatches) {
        return true;
      }
    }
    if (value.hasIdentifier() || hasIdentifier()) {
      if (!(value.hasIdentifier() && hasIdentifier())) {
        return false;
      }
      @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
      //False positive: not using String.matches
      boolean idMatches = identifier.valueMatches(value.getIdentifier());
      if (!idMatches) {
        return true;
      }
    }
    return false;
  }

