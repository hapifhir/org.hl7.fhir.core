package org.hl7.fhir.utilities.json.model;

public class JsonNull extends JsonPrimitive {
  
  public JsonElementType type() {
    return JsonElementType.NULL;
  }

  @Override
  public String getValue() {
    return "null";
  }
  
  @Override
  public String toString() {
    return getValue();
  }
    
  @Override
  protected JsonElement copy(JsonElement other, boolean copyUserData) {
    return super.copy(other, copyUserData);
  }
  
  @Override
  protected JsonElement make() {
    return new JsonNull();
  }
}
