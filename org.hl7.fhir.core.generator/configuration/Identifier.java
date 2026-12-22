
  public boolean valueMatches(Identifier other) {
    boolean result = hasSystem() && hasValue() && getSystem().equals(other.getSystem()) && getValue().equals(other.getValue());
    return result;
  }