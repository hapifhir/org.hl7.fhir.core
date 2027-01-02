package org.hl7.fhir.validation.instance.advisor;

import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.model.JsonProperty;
import org.hl7.fhir.utilities.json.parser.JsonParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * An advisor file in JSON (JSON5: comments are allowed). See documentation/advisor-framework.md
 */
public class JsonDrivenPolicyAdvisor extends RulesDrivenPolicyAdvisor {

  public JsonDrivenPolicyAdvisor(IValidationPolicyAdvisor base, File source) throws JsonException, IOException {
    super(base);
    load(source.getName(), JsonParser.parseObject(source, true));
  }

  public JsonDrivenPolicyAdvisor(ReferenceValidationPolicy refpol, File source, Set<String> referencesTo) throws JsonException, IOException {
    super(refpol, referencesTo);
    load(source.getName(), JsonParser.parseObject(source, true));
  }

  public JsonDrivenPolicyAdvisor(IValidationPolicyAdvisor base, String filename, String source) throws JsonException, IOException {
    super(base);
    load(filename, JsonParser.parseObject(source, true));
  }

  private void load(String filename, JsonObject json) {
    String name = filename == null ? "" : " " + filename;
    try {
      checkProperties(json, "the advisor file", "suppress", "rules", "comment");
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("Error in advisor file" + name + ": " + ex.getMessage(), ex);
    }
    int i = 0;
    for (JsonElement e : array(json, "suppress", name)) {
      try {
        if (!e.isJsonString()) {
          throw new IllegalArgumentException("a message to suppress must be a string");
        }
        addSuppression(e.asString());
      } catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException("Error in advisor file" + name + " at suppress[" + i + "]: " + ex.getMessage(), ex);
      }
      i++;
    }
    i = 0;
    for (JsonElement e : array(json, "rules", name)) {
      try {
        if (!e.isJsonObject()) {
          throw new IllegalArgumentException("a rule must be an object");
        }
        loadRule(e.asJsonObject());
      } catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException("Error in advisor file" + name + " at rules[" + i + "]: " + ex.getMessage(), ex);
      }
      i++;
    }
  }

  private List<JsonElement> array(JsonObject json, String property, String name) {
    if (!json.has(property)) {
      return new ArrayList<>();
    }
    if (!json.get(property).isJsonArray()) {
      throw new IllegalArgumentException("Error in advisor file" + name + ": '" + property + "' must be an array");
    }
    return json.getJsonArray(property).getItems();
  }

  /** a property that isn't known is most likely a known one misspelt, and ignoring it would change what the rule does */
  private void checkProperties(JsonObject object, String what, String... names) {
    for (JsonProperty p : object.getProperties()) {
      if (!Utilities.existsInList(p.getName(), names)) {
        throw new IllegalArgumentException("unknown property '" + p.getName() + "' in " + what + " (expected " + String.join(", ", names) + ")");
      }
    }
  }

  /** { "type" : "{kind}", "filters" : [{ "name" : "{filter}", "value" : "{value}" }], "options" : ["{option}"] } */
  private void loadRule(JsonObject rule) {
    checkProperties(rule, "a rule", "type", "filters", "options", "comment");
    String kind = rule.asString("type");
    if (kind == null) {
      throw new IllegalArgumentException("a rule must have a type");
    }
    List<String> filters = new ArrayList<>();
    if (rule.has("filters")) {
      if (!rule.get("filters").isJsonArray()) {
        throw new IllegalArgumentException("the filters of the " + kind + " rule must be an array");
      }
      for (JsonElement f : rule.getJsonArray("filters").getItems()) {
        if (!f.isJsonObject()) {
          throw new IllegalArgumentException("a filter of the " + kind + " rule must be an object with a name and a value");
        }
        checkProperties(f.asJsonObject(), "a filter of the " + kind + " rule", "name", "value");
        filters.add(f.asJsonObject().asString("name"));
        filters.add(f.asJsonObject().asString("value"));
      }
    }
    List<String> options = new ArrayList<>();
    if (rule.has("options")) {
      if (!rule.get("options").isJsonArray()) {
        throw new IllegalArgumentException("the options of the " + kind + " rule must be an array");
      }
      for (JsonElement o : rule.getJsonArray("options").getItems()) {
        options.add(o.isJsonString() ? o.asString() : null);
      }
    }
    addRule(kind, filters, options);
  }

}
