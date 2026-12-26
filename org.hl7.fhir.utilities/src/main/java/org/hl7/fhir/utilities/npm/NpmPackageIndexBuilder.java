package org.hl7.fhir.utilities.npm;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * This class builds the .index.json for a package 
 * <br/>
 * it also builds the .oids.json that goes with the .index.json: the OIDs of the resources in the package that have
 * them, which is how a resource is found by its OID without loading every resource to look (see buildOids())
 * 
 * @author grahame
 *
 */
@Slf4j
public class NpmPackageIndexBuilder {

  private static final JsonFactory JSON_FACTORY = new JsonFactory(); // reuse across all seeFile calls
  // the root properties that are indexed, in the order they appear in each .index.json entry (after the filename)
  private static final List<String> INDEXED_PROPERTIES = List.of("resourceType", "id", "url", "version", "kind", "type", "supplements", "content", "valueSet", "derivation");

  public static final Integer CURRENT_INDEX_VERSION = 2;
  public static final Integer CURRENT_OIDS_VERSION = 3;
  public static final String OIDS_FILENAME = ".oids.json";
  private static final String OID_PREFIX = "urn:oid:";
  private JsonObject index;
  private JsonArray files;
  private JsonObject oidFiles;
  private JsonObject oidUris;

  /**
   * @deprecated use start(): there's no .index.db any more, so there's nothing to do with the name of it
   */
  @Deprecated
  public void start(String filename) {
    start();
  }

  public void start() {
    index = new JsonObject();
    index.add("index-version", CURRENT_INDEX_VERSION);
    files = new JsonArray();
    index.add("files", files);
    oidFiles = new JsonObject();
    oidUris = new JsonObject();
  }

  public boolean seeFile(String name, byte[] content) {
    if (name.endsWith(".json")) {
      /* We are only interested in some primitive properties at the root of the JSON file.
       * We can then use a streaming parser to get the values of these properties instead of parsing the whole file and
       * allocating memory for everything in it.
       *
       * Only primitive values are indexed. A root property with one of these names but a complex value (e.g.
       * Media.type, DocumentReference.content) is skipped along with everything inside it, so that properties
       * of nested objects (e.g. Media.content.id) are never mistaken for root properties.
       */
      Map<String, String> values = new HashMap<>();
      List<String> identifiers = new ArrayList<>(); // Resource.identifier.value
      List<Map<String, String>> uniqueIds = new ArrayList<>(); // NamingSystem.uniqueId
      try (final var parser = JSON_FACTORY.createParser(content)) {
        if (parser.nextToken() != JsonToken.START_OBJECT) {
          return true;
        }
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
          String fieldName = parser.currentName();
          JsonToken value = parser.nextToken();
          if (value == JsonToken.START_ARRAY && "identifier".equals(fieldName)) {
            for (Map<String, String> id : readObjects(parser)) {
              if (id.containsKey("value")) {
                identifiers.add(id.get("value"));
              }
            }
          } else if (value == JsonToken.START_OBJECT && "identifier".equals(fieldName)) {
            // in DSTU2, 2016May and STU3, some resources (e.g. CodeSystem) have a single identifier, not a list of them
            Map<String, String> id = readObject(parser);
            if (id.containsKey("value")) {
              identifiers.add(id.get("value"));
            }
          } else if (value == JsonToken.START_ARRAY && "uniqueId".equals(fieldName)) {
            uniqueIds.addAll(readObjects(parser));
          } else if (value == JsonToken.START_OBJECT || value == JsonToken.START_ARRAY) {
            parser.skipChildren();
          } else if (value != JsonToken.VALUE_NULL && INDEXED_PROPERTIES.contains(fieldName) && !values.containsKey(fieldName)) {
            values.put(fieldName, parser.getText());
          }
        }
      } catch (Exception e) {
        if (name.contains("openapi")) {
          return false;
        }
        return true;
      }

      if (!values.containsKey("resourceType")) {
        // We haven't seen a 'resourceType' property, it's not a FHIR resource
        return true;
      }

      // the entry is only built once the file has been read successfully
      final var fi = new JsonObject();
      fi.add("filename", name);
      for (String n : INDEXED_PROPERTIES) {
        if (values.containsKey(n)) {
          fi.add(n, values.get(n));
        }
      }
      files.add(fi);
      seeOids(name, values, identifiers, uniqueIds);
    }
    return true;
  }

  /**
   * Reads the array that the parser is at the start of, for the objects in it: the primitive properties of each (what's
   * inside them is skipped)
   */
  private List<Map<String, String>> readObjects(com.fasterxml.jackson.core.JsonParser parser) throws IOException {
    List<Map<String, String>> res = new ArrayList<>();
    JsonToken t = parser.nextToken();
    while (t != null && t != JsonToken.END_ARRAY) {
      if (t == JsonToken.START_OBJECT) {
        res.add(readObject(parser));
      } else if (t == JsonToken.START_ARRAY) {
        parser.skipChildren();
      }
      t = parser.nextToken();
    }
    return res;
  }

  /**
   * Reads the object that the parser is at the start of, for its primitive properties (what's inside its complex
   * properties is skipped)
   */
  private Map<String, String> readObject(com.fasterxml.jackson.core.JsonParser parser) throws IOException {
    Map<String, String> obj = new HashMap<>();
    while (parser.nextToken() == JsonToken.FIELD_NAME) {
      String n = parser.currentName();
      JsonToken v = parser.nextToken();
      if (v == JsonToken.START_OBJECT || v == JsonToken.START_ARRAY) {
        parser.skipChildren();
      } else if (v != JsonToken.VALUE_NULL && !obj.containsKey(n)) {
        obj.put(n, parser.getText());
      }
    }
    return obj;
  }

  /**
   * The OIDs of a resource. All that goes in the .oids.json is what the .index.json doesn't have: for a file, its OIDs.
   *
   * For most resources, an OID is an identifier with the value urn:oid:[oid] (or a url that is one), and it's the OID
   * of the resource. A NamingSystem is different: its OIDs are not its own, they belong to what the naming system
   * describes, which is known by the URI that is another of its unique ids. So for a naming system, that URI is
   * recorded as well (and a naming system that has no URI has nothing to say)
   */
  private void seeOids(String name, Map<String, String> values, List<String> identifiers, List<Map<String, String>> uniqueIds) {
    // a file that is seen again replaces what was seen for it before, whether or not it has OIDs this time
    oidFiles.remove(name);
    oidUris.remove(name);
    String url = values.get("url");
    String uri = null;
    List<String> oids = new ArrayList<>();
    boolean ns = "NamingSystem".equals(values.get("resourceType"));
    if (ns) {
      for (Map<String, String> id : uniqueIds) {
        String v = id.get("value");
        if (v == null) {
          continue;
        }
        if ("oid".equals(id.get("type"))) {
          addOid(oids, v);
        } else if ("uri".equals(id.get("type")) && (uri == null || "true".equals(id.get("preferred")))) {
          uri = v;
        }
      }
    } else {
      if (url != null && url.startsWith(OID_PREFIX)) {
        addOid(oids, url.substring(OID_PREFIX.length()));
      }
      for (String v : identifiers) {
        if (v.startsWith(OID_PREFIX)) {
          addOid(oids, v.substring(OID_PREFIX.length()));
        }
      }
    }
    if (oids.isEmpty() || (ns ? uri == null : url == null)) {
      return;
    }
    JsonArray arr = new JsonArray();
    for (String oid : oids) {
      arr.add(oid);
    }
    oidFiles.add(name, arr);
    if (ns) {
      oidUris.add(name, uri);
    }
  }

  private void addOid(List<String> oids, String oid) {
    if (!oid.isEmpty() && !oids.contains(oid)) {
      oids.add(oid);
    }
  }

  /**
   * The content of the .oids.json for the files seen. It goes with the .index.json, and has only what that doesn't:
   * <ul>
   *   <li>files: for each file that has OIDs, the OIDs (filename : [oid, ...])</li>
   *   <li>uris: for each of those that is a NamingSystem, the URI that its OIDs stand for (filename : uri)</li>
   * </ul>
   * This can be called before or after build(), and more than once
   */
  public String buildOids() {
    JsonObject oids = new JsonObject();
    oids.add("oids-version", CURRENT_OIDS_VERSION);
    oids.add("files", oidFiles);
    oids.add("uris", oidUris);
    return JsonParser.compose(oids, true);
  }

  public String build() {
    String res = JsonParser.compose(index, true);
    index = null;
    files = null;
    // the OIDs are kept until start() is called again, so that buildOids() works after build() too
    return res;
  }
  
//  private Map<String, List<String>> types = new HashMap<>();
//  private Map<String, String> canonicalMap = new HashMap<>();


  public void executeWithStatus(String folder) throws IOException {
    log.info("Indexing Package "+folder+" ... ");
    execute(folder);
    log.info("Indexing Package "+folder+ " done");
  }
  
  public void execute(String folder) throws IOException {
    if (existsFolder(folder, "package")) {
      folder = Utilities.path(folder, "package"); 
    }
    if (!existsFile(folder, "package.json")) {
      throw new FHIRException("Not a proper package? (can't find package.json)");
    }
    start();
    File dir = ManagedFileAccess.file(folder);
    for (File f : dir.listFiles()) {
      seeFile(f.getName(), FileUtilities.fileToBytes(f));
    }
    FileUtilities.stringToFile(buildOids(), Utilities.path(folder, OIDS_FILENAME));
    FileUtilities.stringToFile(build(), Utilities.path(folder, ".index.json"));
  }

  private boolean existsFolder(String... args) throws IOException {
    File f = ManagedFileAccess.file(Utilities.path(args));
    return f.exists() && f.isDirectory();
  }

  private boolean existsFile(String... args) throws IOException {
    File f = ManagedFileAccess.file(Utilities.path(args));
    return f.exists() && !f.isDirectory();
  }

  public static void main(String[] args) throws IOException {
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r4.core");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r4.examples");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r4.expansions");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r4.elements");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r3.core");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r3.examples");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r3.expansions");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r3.elements");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2b.core");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2b.examples");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2b.expansions");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2.core");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2.examples");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2.expansions");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.r2.elements");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.test.data\\fhir.test.data.r2");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.test.data\\fhir.test.data.r3");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.test.data\\fhir.test.data.r4");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.tx.support\\fhir.tx.support.r2");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.tx.support\\fhir.tx.support.r3");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\fhir.tx.support\\fhir.tx.support.r4");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.core#1.0.2");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.core#1.4.0");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.core#3.0.2");
    new NpmPackageIndexBuilder().executeWithStatus("C:\\work\\org.hl7.fhir\\packages\\hl7.fhir.rX\\hl7.fhir.core#4.0.1");
  }

}