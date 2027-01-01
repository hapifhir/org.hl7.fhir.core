package org.hl7.fhir.services.fhirpath;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public class FHIRPathUtilityClasses {

  public static class FHIRConstant extends Base {

    private static final long serialVersionUID = -8933773658248269439L;
    private String value;

    public FHIRConstant(String value) {
      this.value = value;
    }

    @Override    
    public String fhirType() {
      return "%constant";
    }

    @Override
    protected void listChildren(List<Property> result) {
    }

    @Override
    public String getIdBase() {
      return null;
    }

    @Override
    public void setIdBase(String value) {
    }

    public String getValue() {
      return value;
    }

    @Override
    public String primitiveValue() {
      return value;
    }

    @Override
    public Base copy(EnumSet<CopyObjectOptions> options) {
      throw new Error("Not Implemented");
    }
    
    public FhirPublication getFHIRPublicationVersion() {
      return FhirPublication.R5; 
    }
  }

  public static class ClassTypeInfo extends Base {
    private static final long serialVersionUID = 4909223114071029317L;
    private Base instance;

    public ClassTypeInfo(Base instance) {
      super();
      this.instance = instance;
    }

    @Override
    public String fhirType() {
      return "ClassInfo";
    }

    /** the type, as it is written in an expression: namespace.name */
    @Override
    public String toString() {
      return getNamespace()+"."+getName();
    }

    @Override
    protected void listChildren(List<Property> result) {
    }

    @Override
    public String getIdBase() {
      return null;
    }

    @Override
    public void setIdBase(String value) {
    }

    @Override
    public Base[] getNamedValue(String name, boolean checkValid) throws FHIRException {
      if (name.equals("name")) {
        return new Base[]{new StringType(getName())};
      } else if (name.equals("namespace")) { 
        return new Base[]{new StringType(getNamespace())};
      } else {
        return super.getNamedValue(name, checkValid);
      }
    }

    /**
     * Whether a value is a FHIRPath System value (a literal, or a value the engine made) rather than FHIR content.
     * Resources and element model nodes are always FHIR content; an element of the generated classes is FHIR
     * content unless it has been marked as not allowing extensions (which is how the engine makes System values)
     */
    public static boolean isSystemValue(Base value) {
      if (value instanceof Resource || value.isResource() || value instanceof org.hl7.fhir.services.elementmodel.Element) {
        return false;
      }
      return !(value instanceof Element) || ((Element) value).isDisallowExtensions();
    }

    private String getNamespace() {
      return isSystemValue(instance) ? "System" : "FHIR";
    }

    private String getName() {
      return isSystemValue(instance) ? Utilities.capitalize(instance.fhirType()) : instance.fhirType();
    }

    @Override
    public Base copy(EnumSet<CopyObjectOptions> options) {
      throw new Error("Not Implemented");
    }

    public FhirPublication getFHIRPublicationVersion() {
      return FhirPublication.R5; 
    }
  }

  public static class TypedElementDefinition {
    private ElementDefinition element;
    private String type;
    private StructureDefinition src;
    public TypedElementDefinition(StructureDefinition src, ElementDefinition element, String type) {
      super();
      this.element = element;
      this.type = type;
      this.src = src;
    }
    public TypedElementDefinition(ElementDefinition element) {
      super();
      this.element = element;
    }
    public ElementDefinition getElement() {
      return element;
    }
    public String getType() {
      return type;
    }
    public List<TypeRefComponent> getTypes() {
      List<TypeRefComponent> res = new ArrayList<ElementDefinition.TypeRefComponent>();
      for (TypeRefComponent tr : element.getTypeList()) {
        if (type == null || type.equals(tr.getCode())) {
          res.add(tr);
        }
      }
      return res;
    }
    public boolean hasType(String tn) {
      if (type != null) {
        return tn.equals(type);
      } else {
        for (TypeRefComponent t : element.getTypeList()) {
          if (tn.equals(t.getCode())) {
            return true;
          }
        }
        return false;
      }
    }
    public StructureDefinition getSrc() {
      return src;
    }
  }
  

  public static class FunctionDetails {
    private String description;
    private int minParameters;
    private int maxParameters;
    public FunctionDetails(String description, int minParameters, int maxParameters) {
      super();
      this.description = description;
      this.minParameters = minParameters;
      this.maxParameters = maxParameters;
    }
    public String getDescription() {
      return description;
    }
    public int getMinParameters() {
      return minParameters;
    }
    public int getMaxParameters() {
      return maxParameters;
    }

  }
}
