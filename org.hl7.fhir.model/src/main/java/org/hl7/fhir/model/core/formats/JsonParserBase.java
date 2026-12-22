package org.hl7.fhir.model.core.formats;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
    
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
 */


/*
Copyright (c) 2011+, HL7, Inc
All rights reserved.

Redistribution and use in source and binary forms, with or without modification, 
are permitted provided that the following conditions are met:

 * Redistributions of source code must retain the above copyright notice, this 
   list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice, 
   this list of conditions and the following disclaimer in the documentation 
   and/or other materials provided with the distribution.
 * Neither the name of HL7 nor the names of its contributors may be used to 
   endorse or promote products derived from this software without specific 
   prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
POSSIBILITY OF SUCH DAMAGE.

*/

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.hl7.fhir.model.IModelContext;
import com.google.gson.*;
import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.utilities.formats.*;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.json.JsonTrackingParser;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.util.regex.Pattern;
import java.util.*;

/**
 * General parser for JSON content. You instantiate an JsonParser of these, but you 
 * actually use parse or parseGeneral defined on this class
 * 
 * The two classes are separated to keep generated and manually maintained code apart.
 */
public abstract class JsonParserBase extends ParserBase implements IParser {

  public JsonParserBase(IModelContext modelContext) {
    super(modelContext);
  }


  @Override
  public ParserType getType() {
	  return ParserType.JSON;
  }

	// private static com.google.gson.JsonParser  parser = new com.google.gson.JsonParser();
  
  // -- in descendent generated code --------------------------------------
  
  abstract protected Resource parseResource(JsonObject json) throws IOException, FHIRFormatError;
  abstract protected DataType parseType(JsonObject json, String type) throws IOException, FHIRFormatError;
  abstract protected DataType parseAnyType(JsonObject json, String type) throws IOException, FHIRFormatError;
  abstract protected DataType parseType(String prefix, JsonObject json) throws IOException, FHIRFormatError;
  abstract protected boolean hasTypeName(JsonObject json, String prefix);
  abstract protected void composeResource(Resource resource) throws IOException;
  abstract protected void composeTypeInner(DataType type) throws IOException;

  /* -- entry points --------------------------------------------------- */

  protected Base parseBase(JsonObject json) throws IOException, FHIRFormatError {
    throw new NotImplementedException("Still to do (for openEHR)");
//    return parseType(json, null);
  }
  /**
   * @throws FHIRFormatError 
   * Parse content that is known to be a resource
   * @throws IOException 
   * @throws  
   */
  @Override
  public Resource parse(InputStream input) throws IOException, FHIRFormatError {
    JsonObject json = loadJson(input);
    return parseResource(json);
  }

  /**
   * parse xml that is known to be a resource, and that has already been read into a JSON object  
   * @throws IOException 
   * @throws FHIRFormatError 
   */
  public Resource parse(JsonObject json) throws FHIRFormatError, IOException {
    return parseResource(json);
  }

  @Override
  public DataType parseType(InputStream input, String type) throws IOException, FHIRFormatError {
    JsonObject json = loadJson(input);
    return parseType(json, type);
  }

  @Override
  public DataType parseAnyType(InputStream input, String type) throws IOException, FHIRFormatError {
    JsonObject json = loadJson(input);
    return parseAnyType(json, type);
  }

  /**
   * Whether the object has a property whose name starts with {@code prefix} or {@code "_" + prefix}.
   * {@code parseType(prefix, json)} and {@code hasTypeName(json, prefix)} only look for properties
   * like that, so when there are none they can stop without trying every type name in turn.
   */
  protected boolean hasPropertyWithPrefix(JsonObject json, String prefix) {
    for (String name : json.keySet()) {
      if (name.startsWith(prefix) || (name.startsWith("_") && name.startsWith(prefix, 1))) {
        return true;
      }
    }
    return false;
  }

  protected JsonObject getJObject(JsonObject parent, String name) throws IOException {
    JsonElement j = parent.get(name);
    if (j == null) { 
      return null;
    }
    if (j instanceof JsonNull) {
      return null;
    }
    if (!(j instanceof JsonObject)) {
      throw new IOException("property "+name+" is a "+j.getClass()+" looking for an object");
    }
    return (JsonObject) j;
  }
  
  protected JsonArray getJArray(JsonObject parent, String name) throws IOException {
    JsonElement j = parent.get(name);
    if (j == null) { 
      return null;
    }
    if (!(j instanceof JsonArray)) {
      throw new IOException("property "+name+" is a "+j.getClass()+" looking for an Array");
    }
    return (JsonArray) j;
  }
  
  /**
   * The object at array[i], where the array is the JSON representation of a repeating complex
   * element, and so is an array of objects
   * <p>
   * A JSON null is legal in an array of primitive values - it is the placeholder that lines a
   * value up with its entry in the matching _name array - but it is never legal in an array of
   * objects, and there is no element that can sensibly be made from it. So it is reported rather
   * than skipped silently, since silently dropping it loses content on a round trip
   */
  protected JsonObject getJsonObjectFromArray(JsonArray array, int i, String name) throws IOException {
    JsonElement e = array.get(i);
    if (e instanceof JsonObject) {
      return (JsonObject) e;
    }
    if (e == null || e instanceof JsonNull) {
      throw new FHIRFormatError("The property "+name+"["+i+"] is null; null is only valid in a list of primitive values, where it pairs a value up with its entry in _"+name);
    }
    throw new FHIRFormatError("The property "+name+"["+i+"] is a "+e.getClass().getSimpleName()+" where an object was expected");
  }
  
  /**
   * Compose a resource to a stream, possibly using pretty presentation for a human reader (used in the spec, for example, but not normally in production)
   * @throws IOException 
   */
  @Override
  public void compose(OutputStream stream, Resource resource) throws IOException {
    resource.checkModelContext(modelContext);
    OutputStreamWriter osw = new OutputStreamWriter(stream, "UTF-8");
    if (style == OutputStyle.CANONICAL) {
      json = new JsonCreatorCanonical(osw);
    } else if (style == OutputStyle.PRETTY) {
      json = new JsonCreatorDirect(osw, true, false);
    } else {
      json = new JsonCreatorDirect(osw, false, false); // use this instead of Gson because this preserves decimal formatting
    }
    json.beginObject();
    composeResource(resource);
    json.endObject();
    json.finish();
    osw.flush();
  }

  protected boolean composeCustomResource(Resource resource) throws IOException {
    CustomResourceHandler handler = modelContext.getContextInformation().getHandler(resource.fhirType());
    if (handler != null) {
      JsonParserBase composer = handler.getFactory().composerJson(modelContext, json);
      composer.composeResource(resource);
      return true;
    } else {
      return false;
    }
  }

  protected boolean composeCustomResource(String name, Resource resource) {
    if (modelContext.getContextInformation().getHandler(resource.fhirType()) != null) {
      throw new Error("Not sorted yet");
      // customResourceHandlers.get(resource.fhirType()).parser().composeResource(name, resource);
      // return true;
    } else {
      return false;
    }
  }

  protected Resource parseCustomResource(String t, JsonObject json) throws FHIRFormatError, IOException {
    CustomResourceHandler handler = modelContext.getContextInformation().getHandler(t);
    if (handler != null) {
      JsonParserBase parser = handler.getFactory().parserJson(modelContext, allowUnknownContent, allowComments);
      return parser.parse(json);
    } else {
      return null;
    }
  }

  /**
   * called at the start of resource dispatch: parse using a custom resource handler that is 
   * registered as overriding the base specification (returns null if there's no such handler)
   */
  protected Resource parseOverridingCustomResource(String t, JsonObject json) throws FHIRFormatError, IOException {
    CustomResourceHandler handler = modelContext.getContextInformation().getHandler(t);
    if (handler != null && handler.isOverridesBase()) {
      JsonParserBase parser = handler.getFactory().parserJson(modelContext, allowUnknownContent, allowComments);
      return parser.parse(json);
    } else {
      return null;
    }
  }

    
  /**
   * Compose a resource using a pre-existing JsonWriter
   * @throws IOException 
   */
  public void compose(JsonCreator writer, Resource resource) throws IOException {
    resource.checkModelContext(modelContext);
    json = writer;
    composeResource(resource);
  }
  
  @Override
  public void compose(OutputStream stream, DataType type, String rootName) throws IOException {
    // a null type is legal here: composeTypeInner() treats it as a no-op and emits an empty
    // object, which is what callers such as the SD renderer's buildJson() rely on for an
    // ElementDefinition.example that carries no value[x]
    if (type != null) {
      type.checkModelContext(modelContext);
    }
    OutputStreamWriter osw = new OutputStreamWriter(stream, "UTF-8");
    if (style == OutputStyle.CANONICAL) {
      json = new JsonCreatorCanonical(osw);
    } else if (style == OutputStyle.PRETTY) {
      json = new JsonCreatorDirect(osw, true, false);
    } else {
      json = new JsonCreatorDirect(osw, false, false); // use this instead of Gson because this preserves decimal formatting
    }
    json.beginObject();
    composeTypeInner(type);
    json.endObject();
    json.finish();
    osw.flush();
  }
  
  /* -- json routines --------------------------------------------------- */

  protected JsonCreator json;
  private boolean htmlPretty;
  
  private JsonObject loadJson(InputStream input) throws JsonSyntaxException, IOException {
    // the GSON parser is the fastest, but the least robust 
    if (allowComments || allowUnknownContent) {
      return JsonTrackingParser.parse(FileUtilities.streamToString(input), null, allowUnknownContent, allowComments);      
    } else {
      return (JsonObject) com.google.gson.JsonParser.parseString(FileUtilities.streamToString(input));
    }
  }
  
  protected void parseElementProperties(JsonObject json, Element e) throws IOException, FHIRFormatError {
    if (json != null && json.has("id"))
      e.setId(json.get("id").getAsString());
    if (!Utilities.noString(e.getId()))
      idMap.put(e.getId(), e);
    if (json.has("fhir_comments") && handleComments) {
      JsonArray array = json.getAsJsonArray("fhir_comments");
      for (int i = 0; i < array.size(); i++) {
        e.getFormatCommentsPre().add(array.get(i).getAsString());
      }
    }
  }
  
  protected XhtmlNode parseXhtml(String value) throws IOException, FHIRFormatError {
    XhtmlParser prsr = new XhtmlParser();
    try {
		return prsr.parse(value, "div").getChildNodes().get(0);
	} catch (FHIRFormatError e) {
		throw new FHIRFormatError(e.getMessage(), e);
	}
  }
  
  protected DomainResource parseDomainResource(JsonObject json) throws FHIRFormatError, IOException {
	  return (DomainResource) parseResource(json);
  }

	protected void writeNull(String name) throws IOException {
		json.nullValue();
	}
	protected void prop(String name, String value) throws IOException {
		if (name != null)
			json.name(name);
		json.value(value);
	}

  protected void prop(String name, Boolean value) throws IOException {
    if (name != null)
      json.name(name);
    json.value(value);
  }

  protected void prop(String name, BigDecimal value) throws IOException {
    if (name != null)
      json.name(name);
    json.value(value);
  }

  protected void propNum(String name, String value) throws IOException {
    if (name != null)
      json.name(name);
    json.valueNum(value);
  }

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "the FHIR decimal grammar; a fixed literal, never user input")
  private static final Pattern JSON_NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

  /**
   * Write a decimal using the literal the parser saw, so that the presented form survives a round
   * trip - 1.0e0 is not silently rewritten as 1.0, nor 1e2 as 1E+2. asStringValue() is the presented
   * form when the parser captured one (see DecimalType.setRepresentation) and BigDecimal.toString()
   * otherwise. Guarded because BigDecimal accepts forms JSON does not (a leading + or .), and those
   * fall back to writing the numeric value. Canonical JSON is unaffected: JsonCreatorCanonical runs
   * both routes through JsonNumberCanonicalizer.
   */
  protected void propDecimal(String name, DecimalType value) throws IOException {
    String s = value.asStringValue();
    if (s != null && JSON_NUMBER.matcher(s).matches()) {
      propNum(name, s);
    } else {
      prop(name, value.getValue());
    }
  }

  protected void prop(String name, Integer value) throws IOException {
    if (name != null)
      json.name(name);
    json.value(value);
  }

	protected void composeXhtml(String name, XhtmlNode html) throws IOException {
		if (!Utilities.noString(xhtmlMessage)) {
      prop(name, "<div xmlns=\"http://www.w3.org/1999/xhtml\"><!-- "+xhtmlMessage+" --></div>");
		} else {
		XhtmlComposer comp = new XhtmlComposer(XhtmlComposer.XML, htmlPretty);
		prop(name, withXhtmlNamespace(html, comp.compose(html)));
		}
	}

	/**
	 * The div must declare the XHTML namespace. If the node doesn't, add the declaration to the composed text
	 * rather than to the node: composing doesn't change what it composes (and a frozen node can't be changed)
	 */
	private String withXhtmlNamespace(XhtmlNode html, String composed) {
		if (html.getNodeType() == NodeType.Element && html.getNsDecl() == null) {
			String start = "<"+html.getName();
			if (composed.startsWith(start) && composed.length() > start.length()) {
				char next = composed.charAt(start.length());
				if (next == ' ' || next == '>' || next == '/') {
					return start+" xmlns=\""+XhtmlComposer.XHTML_NS+"\""+composed.substring(start.length());
				}
			}
		}
		return composed;
	}

	protected void open(String name) throws IOException {
		if (name != null) 
			json.name(name);
		json.beginObject();
	}

	protected void close() throws IOException {
		json.endObject();
	}

	protected void openArray(String name) throws IOException {
		if (name != null) 
			json.name(name);
		json.beginArray();
	}

	protected void closeArray() throws IOException {
		json.endArray();
	}

	protected void openObject(String name) throws IOException {
		if (name != null) 
			json.name(name);
		json.beginObject();
	}

	protected void closeObject() throws IOException {
		json.endObject();
	}

//  protected void composeBinary(String name, Binary element) {
//    if (element != null) {
//      prop("resourceType", "Binary");
//      if (element.getXmlId() != null)
//        prop("id", element.getXmlId());
//      prop("contentType", element.getContentType());
//      prop("content", toString(element.getContent()));
//    }    
//    
//  }

  protected boolean anyHasExtras(List<? extends Element> list) {
    for (Element e : list) {
      if (e.hasExtension() || !Utilities.noString(e.getId()))
        return true;
    }
    return false;
  }

  protected boolean anyHasValue(List<? extends PrimitiveType> list) {
    for (PrimitiveType e : list) {
      if (e.hasValue())
        return true;
    }
    return false;
  }

	protected boolean makeComments(Element element) {
		return handleComments && (style != OutputStyle.CANONICAL) && (element.hasFormatCommentPre() || element.hasFormatCommentPost()); // has..(): reading mustn't create the lists
	}
	
  protected void composeDomainResource(String name, DomainResource e) throws IOException {
	  openObject(name);
	  composeResource(e);
	  close();
	  
  }

  protected abstract void composeType(String prefix, DataType type) throws IOException;

  protected void composeBase(String prefix, Base type) throws IOException {
    throw new NotImplementedException("Still to do (for openEHR)");
    // composeType(prefix, (DataType) type);
  }

  abstract void composeStringCore(String name, StringType value, boolean inArray) throws IOException;

  protected void composeStringCore(String name, IIdType value, boolean inArray) throws IOException {
	  composeStringCore(name, new StringType(value.getValue()), inArray);
  }    

  abstract void composeStringExtras(String name, StringType value, boolean inArray) throws IOException;

  protected void composeStringExtras(String name, IIdType value, boolean inArray) throws IOException {
	  composeStringExtras(name, new StringType(value.getValue()), inArray);
  }    
  
  protected void parseElementProperties(JsonObject theAsJsonObject, IIdType theReferenceElement) throws FHIRFormatError, IOException {
	  parseElementProperties(theAsJsonObject, (Element)theReferenceElement);
  }

  protected void parseElementProperties(JsonObject theAsJsonObject, IdType theReferenceElement) throws FHIRFormatError, IOException {
	  parseElementProperties(theAsJsonObject, (Element)theReferenceElement);
  }


  protected DataType parseNativePrimitive(JsonObject json, String string) {
    throw new NotImplementedException("Still to do (for openEHR)");   
  }
  
  protected void composeNativePrimitive(String string, DataType defaultValue) {
    throw new NotImplementedException("Still to do (for openEHR)");
  }

}