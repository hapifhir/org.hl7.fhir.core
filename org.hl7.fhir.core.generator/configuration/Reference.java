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


  /**
   * @return true if this and value point to the same thing: the same reference, the same identifier, or both.
   * A reference with neither (display only) matches nothing.
   */
  public boolean valueMatches(Reference value) {
    // display only: nothing to match on
    if (!hasReference() && !hasIdentifier()) {
      return false;
    }
    // one has a reference and the other doesn't
    if (hasReference() != value.hasReference()) {
      return false;
    }
    // both have a reference, and they differ
    if (hasReference() && !getReference().equals(value.getReference())) {
      return false;
    }
    // one has an identifier and the other doesn't
    if (hasIdentifier() != value.hasIdentifier()) {
      return false;
    }
    // both have an identifier, and they differ
    if (hasIdentifier() && !getIdentifier().valueMatches(value.getIdentifier())) {
      return false;
    }
    return true;
  }

