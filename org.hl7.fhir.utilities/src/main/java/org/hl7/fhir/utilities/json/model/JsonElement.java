package org.hl7.fhir.utilities.json.model;

import org.hl7.fhir.utilities.json.JsonException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;

public abstract class JsonElement {

  private List<JsonComment> comments;
  private JsonLocationData start;
  private JsonLocationData end;

  /**
   * user data. Thread safe: the map is a ConcurrentHashMap, created lazily with a compare-and-set so that two threads
   * creating it at the same time can't each build their own map and lose the other's entries (as in
   * org.hl7.fhir.model.Base). A ConcurrentHashMap can't hold null values: setting a null value removes the entry,
   * which keeps the old behaviour (hasUserData was already false for a null value)
   */
  private volatile Map<String, Object> userData;

  @SuppressWarnings("rawtypes")
  private static final AtomicReferenceFieldUpdater<JsonElement, Map> USER_DATA =
      AtomicReferenceFieldUpdater.newUpdater(JsonElement.class, Map.class, "userData");

  @SuppressWarnings("unchecked")
  private Map<String, Object> userDataForWrite() {
    Map<String, Object> ud = userData;
    if (ud == null) {
      USER_DATA.compareAndSet(this, null, new ConcurrentHashMap<String, Object>());
      ud = userData; // either ours, or the one another thread got in first with
    }
    return ud;
  }
  
  public abstract JsonElementType type();

  public List<JsonComment> getComments() {
    if (comments == null ) {
      comments = new ArrayList<>();
    }
    return comments;
  }

  public JsonLocationData getStart() {
    return start;
  }

  public void setStart(JsonLocationData start) {
    this.start = start;
  }

  public JsonLocationData getEnd() {
    return end;
  }

  public void setEnd(JsonLocationData end) {
    this.end = end;
  }

  protected void check(boolean test, String msg) throws JsonException {
    if (!test) {
      throw new JsonException(msg);
    }    
  }

  public boolean hasComments() {
    return comments != null && !comments.isEmpty();
  }
  
  /** a deep copy of this element, without the user data */
  public JsonElement deepCopy() {
    return deepCopy(false);
  }

  /**
   * a deep copy of this element: the value, the source locations, the comments and the parser's json5 flags,
   * and, if copyUserData, the user data of this element and of every element in it (each copy gets its own map,
   * the values in it are shared)
   */
  public JsonElement deepCopy(boolean copyUserData) {
    return make().copy(this, copyUserData);
  }
  
  /**
   * Copy other's content onto this (a new element made by make()). This implementation copies what every element
   * has - the source locations, the comments and, if copyUserData, the user data; the subclasses copy their own
   * content (passing copyUserData to the deep copies of their children) and call super
   */
  protected JsonElement copy(JsonElement other, boolean copyUserData) {
    start = other.start == null ? null : other.start.copy();
    end = other.end == null ? null : other.end.copy();
    // the list is copied, the JsonComments in it are shared: nothing changes them once the parser has made them
    // (their source locations, though, are mutable JsonLocationData objects)
    comments = other.comments == null ? null : new ArrayList<>(other.comments);
    if (copyUserData) {
      Map<String, Object> ud = other.userData;
      userData = ud == null ? null : new ConcurrentHashMap<>(ud);
    }
    return this;
  }

  protected abstract JsonElement make();
  
  public boolean isJsonObject() {
    return type() == JsonElementType.OBJECT;
  }
  
  public boolean isJsonArray() {
    return type() == JsonElementType.ARRAY;
  }
  
  public boolean isJsonPrimitive() {
    return isJsonBoolean() || isJsonString() || isJsonNull() || isJsonNumber();
  }

  public boolean isJsonBoolean() {
    return type() == JsonElementType.BOOLEAN;
  }

  public boolean isJsonString() {
    return type() == JsonElementType.STRING;
  }


  public boolean isJsonNumber() {
    return type() == JsonElementType.NUMBER;
  }

  public boolean isJsonNull() {
    return type() == JsonElementType.NULL;
  }

  public JsonObject asJsonObject() {
    return isJsonObject() ? (JsonObject) this : null;
  }

  public JsonArray asJsonArray() {
    return isJsonArray() ? (JsonArray) this : null;
  }
  
  public JsonPrimitive asJsonPrimitive() {
    return isJsonPrimitive() ? (JsonPrimitive) this : null;
  }

  public JsonBoolean asJsonBoolean() {
    return isJsonBoolean() ? (JsonBoolean) this : null;
  }

  public JsonString asJsonString() {
    return isJsonString() ? (JsonString) this : null;
  }

  public JsonNumber asJsonNumber() {
    return isJsonNumber() ? (JsonNumber) this : null;
  }

  public JsonNull asJsonNull() {
    return isJsonNull() ? (JsonNull) this : null;
  }

  public String asString() {
    return isJsonPrimitive() ? ((JsonPrimitive) this).getValue() : null;
  }


  public Object getUserData(String name) {
    Map<String, Object> ud = userData;
    return ud == null ? null : ud.get(name);
  }
  
  /** set the named user data item; a null value removes it */
  public void setUserData(String name, Object value) {
    if (value == null) {
      clearUserData(name);
    } else {
      userDataForWrite().put(name, value);
    }
  }

  public void clearUserData(String name) {
    Map<String, Object> ud = userData;
    if (ud != null)
      ud.remove(name);
  }
 
  /** set the named user data item If Not Null: a null value leaves any existing entry untouched */
  public void setUserDataINN(String name, Object value) {
    if (value != null) {
      userDataForWrite().put(name, value);
    }
  }

  public boolean hasUserData(String name) {
    Map<String, Object> ud = userData;
    return ud != null && ud.containsKey(name);
  }

  public String getUserString(String name) {
    Object ud = getUserData(name);
    if (ud == null)
      return null;
    if (ud instanceof String)
      return (String) ud;
    return ud.toString();
  }

  public int getUserInt(String name) {
    // one read: another thread can clear the entry between a hasUserData and a getUserData
    Object ud = getUserData(name);
    return ud == null ? 0 : (Integer) ud;
  }

  /** merge the other element's user data into this one - shared names are overwritten, others are kept */
  public void copyUserData(JsonElement other) {
    Map<String, Object> oud = other.userData;
    if (oud != null && !oud.isEmpty()) {
      userDataForWrite().putAll(oud);
    }
  }


  
}
