/**
   * Sets the value for <b>start</b> () 
   *
     * <p>
     * <b>Definition:</b>
     * The start of the period. The boundary is inclusive. 
     * </p>  
   */
  public Period setStart( Date theDate,  TemporalPrecisionEnum thePrecision) { 
    // through the element setter: it checks the Period isn't frozen and gives the value the model context
    return setStartElement(new DateTimeType(theDate, thePrecision));
  } 

   /**
   * Sets the value for <b>end</b> () 
   *
     * <p>
     * <b>Definition:</b>
     * The end of the period. The boundary is inclusive. 
     * </p>  
   */
  public Period setEnd( Date theDate,  TemporalPrecisionEnum thePrecision) { 
    // through the element setter: it checks the Period isn't frozen and gives the value the model context
    return setEndElement(new DateTimeType(theDate, thePrecision));
  }