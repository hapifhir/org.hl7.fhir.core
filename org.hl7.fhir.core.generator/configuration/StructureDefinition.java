public String describeType() {
    if ("Extension".equals(getType()))
      return "Extension" ;
    switch (getKind()) {
    case COMPLEXTYPE: return getDerivation() == TypeDerivationRule.CONSTRAINT ? "DataType Constraint" : "DataType" ;
    case LOGICAL: return getDerivation() == TypeDerivationRule.CONSTRAINT ? "Logical Model" : "Logical Model Profile";
    case PRIMITIVETYPE: return getDerivation() == TypeDerivationRule.CONSTRAINT ? "PrimitiveType Constraint" : "PrimitiveType";
    case RESOURCE: return getDerivation() == TypeDerivationRule.CONSTRAINT ? "Resource Profile" : "Resource";
    default:
      return "Definition";
    }
  }


  public String getTypeName() { 
    String t = getType(); 
    return StructureDefinitionKind.LOGICAL.equals(getKind()) && t.contains("/") ? t.substring(t.lastIndexOf("/")+1) : t; 
  } 

  public String getTypeTail() { 
    if (getType().contains("/")) { 
      return getType().substring(getType().lastIndexOf("/")+1); 
    } else { 
      return getType(); 
    } 
  }

  private boolean generatedSnapshot;
  private boolean generatingSnapshot;

  public boolean isGeneratedSnapshot() {
    return generatedSnapshot;
  }

  public void setGeneratedSnapshot(boolean generatedSnapshot) {
    checkNotFrozen();
    this.generatedSnapshot = generatedSnapshot;
  }

  public boolean isGeneratingSnapshot() {
    return generatingSnapshot;
  }

  public void setGeneratingSnapshot(boolean generatingSnapshot) {
    checkNotFrozen();
    this.generatingSnapshot = generatingSnapshot;
  }

  public String getBaseDefinitionNoVersion() {
    String bd = getBaseDefinition();
    if (bd != null && bd.contains("|")) {
      bd = bd.substring(0, bd.indexOf("|"));
    }
    return bd;
  }

  /**
   * The definitions this one is based on: the base definition, and any additional bases (the
   * additional-base extension). Worked out each time it's asked for, so it's always right for the definition as
   * it is, and reading it changes nothing - it's safe on a definition that other threads are reading. The list
   * is the caller's own
   */
  public List<String> getBaseDefinitions() {
    List<String> baseDefinitions = new ArrayList<>();
    baseDefinitions.add(getBaseDefinition());
    for (Extension ex : getExtensionsByUrl(ExtensionDefinitions.EXT_ADDITIONAL_BASE)) {
      if (ex.hasValue() && ex.getValue().hasPrimitiveValue()) {
        baseDefinitions.add(ex.getValue().primitiveValue());
      }
    }
    return baseDefinitions;
  }
