package org.hl7.fhir.validation.instance.advisor;

import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;

public class JsonDrivenPolicyAdvisor extends RulesDrivenPolicyAdvisor {

  public JsonDrivenPolicyAdvisor(IValidationPolicyAdvisor base, File source) throws JsonException, IOException {
    super(base);
    load(JsonParser.parseObject(source, true));
  }

  public JsonDrivenPolicyAdvisor(ReferenceValidationPolicy refpol, File source, Set<String> referencesTo) throws JsonException, IOException {
    super(refpol, referencesTo);
    load(JsonParser.parseObject(source));
  }

  public JsonDrivenPolicyAdvisor(IValidationPolicyAdvisor base, String filename, String source) throws JsonException, IOException {
    super(base);
    load(JsonParser.parseObject(source));
  }

  private void load(JsonObject json) throws JsonException, IOException {
    for (JsonElement e : json.forceArray("suppress").getItems()) {
      @Nonnull String s = e.asString();
      if (s.contains("@")) {
        String id = s.substring(0, s.indexOf("@"));
        String path = s.substring(s.indexOf("@")+1);
        boolean regex = false;
        if (path.startsWith("^")) {
          regex = true;
          path = path.substring(1);
        } 
        addSuppressMessageRule(id, path, regex);
      } else {
        addSuppressMessageRule(s);
      }
    }
    int i = 0;
    for (JsonElement e : json.forceArray("rules").getItems()) {
      try {
        if (!e.isJsonObject()) {
          throw new IllegalArgumentException("a rule must be an object");
        }
        loadRule(e.asJsonObject());
      } catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException("Error in advisor file at rules[" + i + "]: " + ex.getMessage(), ex);
      }
      i++;
    }
  }

  /** { "type" : "{kind}", "filters" : [{ "name" : "{filter}", "value" : "{value}" }], "options" : ["{option}"] } */
  private void loadRule(JsonObject rule) {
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
