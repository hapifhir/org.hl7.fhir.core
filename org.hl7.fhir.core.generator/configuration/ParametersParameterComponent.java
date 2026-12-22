public String toString() {
    String s = getName() + " = ";
    if (hasValue()) {
      if (getValue().isPrimitive()) {
        s = s + getValue().primitiveValue();
      } else {
        s = s + "["+getValue().fhirType()+"]";
      }
    } else if (hasResource()) {
      s = s + "["+getResource().fhirType()+"]";
    } else {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (ParametersParameterComponent p : getPartList()) {
        b.append(p.getName());
      }
      s = s + "{"+b.toString()+"}";
    }
    return s;
  }

public boolean hasValuePrimitive() {
  return hasValue() && getValue() instanceof PrimitiveType<?>;
}

  public ParametersParameterComponent getPart(String name) {
    for (ParametersParameterComponent t : getPartList()) {
      if (name.equals(t.getName())) {
        return t;
      }
    }
    return null;
  }


  public boolean hasPart(String name) {
    for (ParametersParameterComponent t : getPartList()) {
      if (name.equals(t.getName())) {
        return true;
      }
    }
    return false;
  }
