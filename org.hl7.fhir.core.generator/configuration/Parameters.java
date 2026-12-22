  public Parameters addParameter(String name, boolean b) {
    addParameter().setName(name).setValue(new BooleanType(b));
    return this;
  }

  public Parameters addParameter(String name, String s) {
    if (s != null)
      addParameter().setName(name).setValue(new StringType(s));
    return this;
  }

  public Parameters addParameter(String name, DataType v) {
    if (v != null)
      addParameter().setName(name).setValue(v);
    return this;
  }

  public Parameters setParameter(String name, boolean b) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name)) {
        p.setValue(new BooleanType(b));
        return this;
      }
    }
    addParameter().setName(name).setValue(new BooleanType(b));
    return this;
  }

  public Parameters setParameter(String name, String s) {
    if (s != null) {
      for (ParametersParameterComponent p : getParameterList()) {
        if (p.getName().equals(name)) {
          p.setValue(new StringType(s));
          return this;
        }
      }
      addParameter().setName(name).setValue(new StringType(s));
    }
    return this;
  }

  public Parameters setParameter(String name, DataType v) {
    if (v != null) {
      for (ParametersParameterComponent p : getParameterList()                                                                                     ) {
        if (p.getName().equals(name)) {
          p.setValue(v);
          return this;
        }
      }
      addParameter().setName(name).setValue(v);
    }
    return this;
  }

  public boolean hasParameterValue(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name) && p.hasValue())
        return true;
    }
    return false;
  }

  public boolean hasParameterValue(String name, String value) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name) && p.hasValue() && value.equals(p.getValue().primitiveValue()))
        return true;
    }
    return false;
  }

  public boolean hasParameter(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name))
        return true;
    }
    return false;
  }

  public DataType getParameterValue(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name))
        return p.getValue();
    }
    return null;
  }

  public ParametersParameterComponent getParameter(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name))
        return p;
    }
    return null;
  }

  public List<DataType> getParameterValues(String name) {
    List<DataType> res = new ArrayList<>();
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name))
        res.add(p.getValue());
    }
    return res;
  }

  public List<ParametersParameterComponent> getParameters(String name) {
    List<ParametersParameterComponent> res = new ArrayList<ParametersParameterComponent>();
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name))
        res.add(p);
    }
    return res;
  }

  public boolean getParameterBool(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name) && p.hasValue() && p.getValue().primitiveValue() != null) {
        if (p.getValue() instanceof BooleanType)
          return ((BooleanType) p.getValue()).booleanValue();
        boolean ok = "true".equals(p.getValue().primitiveValue());
        return ok;
      }
    }
    return false;
  }

  public Parameters addParameter(String name, int i) {
    addParameter().setName(name).setValue(new IntegerType(i));
    return this;
  }


  public void addParameters(Parameters expParameters) {
    checkNotFrozen(); // even when there is nothing to add
    addParameters(expParameters.getParameterList());
  }

  private void addParameters(List<ParametersParameterComponent> parameters) {
    for (ParametersParameterComponent p : parameters) {
      if (!hasParameter(p.getName())) {
        addParameter(p);
      }
    }
  }


  public Parameters setParameter(ParametersParameterComponent t) { //3
    if (t == null)
      return this;
    checkNotFrozen();
    ParametersParameterComponent p = getParameter(t.getName());
    if (p == null) {
      getParameterList().add(t); // the generated list: it checks for frozen, and gives t the model context
    } else {
      p.setValue(t.getValue());
      p.setResource(t.getResource());
      p.getPartList().clear();
      p.getPartList().addAll(t.getPartList());
    }
    return this;
  }


  public String getParameterString(String name) {
    for (ParametersParameterComponent p : getParameterList()) {
      if (p.getName().equals(name)) {
        if (p.getValue() instanceof PrimitiveType)
          return ((PrimitiveType) p.getValue()).primitiveValue();
      }
    }
    return null;
  }

  public void clearParameters(String name) {
    checkNotFrozen(); // even when there is nothing to remove
    getParameterList().removeIf(p -> name.equals(p.getName()));
  }


  public Parameters addCodeParameter(String name, String s) {
    if (s != null)
      addParameter().setName(name).setValue(new CodeType(s));
    return this;
  }

