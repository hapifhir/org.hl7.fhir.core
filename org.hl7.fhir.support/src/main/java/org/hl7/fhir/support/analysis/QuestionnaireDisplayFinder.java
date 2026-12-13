package org.hl7.fhir.support.analysis;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.ParserConfigurationException;

import org.hl7.fhir.convertors.analytics.PackageVisitor;
import org.hl7.fhir.convertors.analytics.PackageVisitor.IPackageVisitorProcessor;
import org.hl7.fhir.convertors.analytics.PackageVisitor.PackageContext;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.NpmPackage.PackagedResourceFile;
import org.hl7.fhir.utilities.npm.PackageServer;
import org.xml.sax.SAXException;

/**
 * Scans all published packages, and all the Questionnaires on hapi.fhir.org/baseR4, for Questionnaires, and checks the displays of item.code and of the codings in
 * their answer options (R3 option.valueCoding, R4+ answerOption.valueCoding, initial values,
 * enableWhen.answerCoding) and in their contained value sets (compose.include.concept and
 * expansion.contains) against the code system.
 *
 * The code system is looked for in the Questionnaire's contained resources, then in the package,
 * then on tx-dev.fhir.org (Questionnaires from the HAPI server have no package, so only contained code
 * systems and tx-dev are used for them). If it isn't found anywhere, the coding is ignored. Codings whose display
 * matches neither the code system display nor any of its designations are written to a CSV file.
 *
 * Works on the raw JSON, so it handles R3 to R6 the same way.
 *
 * Usage: QuestionnaireDisplayFinder [output.csv] (default: [tmp]/questionnaire-displays.csv)
 */
@SuppressWarnings("checkstyle:systemout")
public class QuestionnaireDisplayFinder implements IPackageVisitorProcessor {

  private static final String TX_SERVER = "https://tx-dev.fhir.org/r4";
  private static final String HAPI_SERVER = "https://hapi.fhir.org/baseR4";

  /** displays known for a code: the display, then any designations */
  private static class CodeDisplays {
    private final String display;
    private final Set<String> designations = new HashSet<>();

    private CodeDisplays(String display) {
      this.display = display;
    }

    private boolean matches(String d) {
      String s = d.trim();
      if (display != null && display.trim().equals(s)) {
        return true;
      }
      for (String dd : designations) {
        if (dd.trim().equals(s)) {
          return true;
        }
      }
      return false;
    }
  }

  private static class LocalCodeSystem {
    private final String content;
    private final Map<String, CodeDisplays> codes = new HashMap<>();

    private LocalCodeSystem(JsonObject cs) {
      content = cs.asString("content");
      loadConcepts(cs);
    }

    private void loadConcepts(JsonObject parent) {
      for (JsonObject c : parent.getJsonObjects("concept")) {
        String code = c.asString("code");
        if (code != null) {
          CodeDisplays cd = new CodeDisplays(c.asString("display"));
          for (JsonObject d : c.getJsonObjects("designation")) {
            if (d.asString("value") != null) {
              cd.designations.add(d.asString("value"));
            }
          }
          codes.put(code, cd);
        }
        loadConcepts(c);
      }
    }

    /** true if a code that isn't here isn't in the code system at all */
    private boolean isComplete() {
      return content == null || "complete".equals(content);
    }

    /** true if the concepts here can be trusted at all */
    private boolean hasContent() {
      return content == null || Utilities.existsInList(content, "complete", "fragment", "supplement");
    }
  }

  private static class Issue {
    private final String pid;
    private final String qId;
    private final String qUrl;
    private final String system;
    private final String code;
    private final String vsDisplay;
    private final String csDisplay;

    private Issue(String pid, String qId, String qUrl, String system, String code, String vsDisplay, String csDisplay) {
      this.pid = pid;
      this.qId = qId;
      this.qUrl = qUrl;
      this.system = system;
      this.code = code;
      this.vsDisplay = vsDisplay;
      this.csDisplay = csDisplay;
    }
  }

  /** a display found in a Questionnaire */
  private static class FoundDisplay {
    private final String system;
    private final String code;
    private final String display;

    private FoundDisplay(String system, String code, String display) {
      this.system = system;
      this.code = code;
      this.display = display;
    }

    private String key() {
      return system + "|" + code + "|" + display;
    }
  }

  public static void main(String[] args) throws FHIRException, IOException, ParserConfigurationException, SAXException {
    String output = args.length > 0 ? args[0] : Utilities.path("[tmp]", "questionnaire-displays.csv");
    new QuestionnaireDisplayFinder(output).execute();
  }

  private final String output;
  private final List<Issue> issues = new ArrayList<>();
  private final Set<String> serverSystems = new HashSet<>();
  /** system|code|language -> result; null when the server doesn't know the code */
  private final Map<String, CodeDisplays> serverCache = new HashMap<>();
  private int questionnaireCount;
  private int displayCount;
  private int checkedCount;

  private QuestionnaireDisplayFinder(String output) {
    this.output = output;
  }

  private void execute() throws FHIRException, IOException, ParserConfigurationException, SAXException {
    loadServerSystems();
    scanHapiServer();
    PackageVisitor pv = new PackageVisitor();
    pv.setCorePackages(false);
    pv.setClientPackageServer(PackageServer.primaryServer());
    pv.setResourceTypes("Questionnaire");
    pv.setProcessor(this);
    pv.visitPackages();
    writeCsv();
    System.out.println("Questionnaires: " + questionnaireCount + ", displays: " + displayCount + ", checked: " + checkedCount + ", different: " + issues.size());
    System.out.println("Output: " + output);
  }

  private void loadServerSystems() throws IOException {
    HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), TX_SERVER + "/metadata?mode=terminology", "application/fhir+json");
    res.checkThrowException();
    JsonObject tc = JsonParser.parseObject(res.getContent());
    for (JsonObject cs : tc.getJsonObjects("codeSystem")) {
      if (cs.asString("uri") != null) {
        serverSystems.add(cs.asString("uri"));
      }
    }
    System.out.println(TX_SERVER + " knows " + serverSystems.size() + " code systems");
  }

  // ---- package handling -------------------------------------------------------------------------

  @Override
  public Object startPackage(PackageContext context) throws FHIRException, IOException {
    NpmPackage npm = context.getNpm();
    if (npm == null || npm.listAllResources(Arrays.asList("Questionnaire")).isEmpty()) {
      return null;
    }
    // the package's own code systems, read up front so every Questionnaire can see them
    Map<String, LocalCodeSystem> codeSystems = new HashMap<>();
    for (PackagedResourceFile p : npm.listAllResources(Arrays.asList("CodeSystem"))) {
      try {
        JsonObject cs = JsonParser.parseObject(FileUtilities.streamToBytes(npm.load(p.getFolder(), p.getFilename())));
        String url = cs.asString("url");
        if (url != null && !codeSystems.containsKey(url)) {
          codeSystems.put(url, new LocalCodeSystem(cs));
        }
      } catch (Exception e) {
        System.out.println("Error reading CodeSystem " + p.getFilename() + " in " + context.getPid() + ": " + e.getMessage());
      }
    }
    return codeSystems;
  }

  @SuppressWarnings("unchecked")
  @Override
  public void processResource(PackageContext context, Object clientContext, String type, String id, byte[] content) throws FHIRException, IOException {
    if (clientContext == null || !"Questionnaire".equals(type)) {
      return;
    }
    checkQuestionnaire(context.getPid(), JsonParser.parseObject(content), (Map<String, LocalCodeSystem>) clientContext);
  }

  // ---- HAPI server ------------------------------------------------------------------------------

  /** page through every Questionnaire on the HAPI server; there's no package, so only contained code systems and tx-dev are used */
  private void scanHapiServer() throws IOException {
    String source = "hapi.fhir.org/baseR4";
    String url = HAPI_SERVER + "/Questionnaire?_count=100";
    Map<String, LocalCodeSystem> noPackage = new HashMap<>();
    int page = 0;
    while (url != null) {
      page++;
      JsonObject bundle;
      try {
        HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), url, "application/fhir+json");
        res.checkThrowException();
        bundle = JsonParser.parseObject(res.getContent());
      } catch (Exception e) {
        System.out.println("Error fetching " + url + ": " + e.getMessage() + " - stopping the HAPI scan at page " + page);
        break;
      }
      for (JsonObject entry : bundle.getJsonObjects("entry")) {
        JsonObject q = entry.getJsonObject("resource");
        if (q != null) {
          try {
            checkQuestionnaire(source, q, noPackage);
          } catch (Exception e) {
            System.out.println("Error checking Questionnaire/" + q.asString("id") + " on " + source + ": " + e.getMessage());
          }
        }
      }
      url = null;
      for (JsonObject link : bundle.getJsonObjects("link")) {
        if ("next".equals(link.asString("relation"))) {
          url = link.asString("url");
        }
      }
      System.out.println("HAPI: page " + page + ", " + questionnaireCount + " questionnaires so far");
    }
    writeCsv();
  }

  // ---- Questionnaire checking -------------------------------------------------------------------

  private void checkQuestionnaire(String source, JsonObject q, Map<String, LocalCodeSystem> packageCodeSystems) {
    if (!"Questionnaire".equals(q.asString("resourceType"))) {
      return;
    }
    questionnaireCount++;
    String lang = q.asString("language");

    Map<String, LocalCodeSystem> containedCodeSystems = new HashMap<>();
    List<FoundDisplay> displays = new ArrayList<>();
    for (JsonObject r : q.getJsonObjects("contained")) {
      if ("CodeSystem".equals(r.asString("resourceType"))) {
        LocalCodeSystem cs = new LocalCodeSystem(r);
        if (r.asString("url") != null) {
          containedCodeSystems.put(r.asString("url"), cs);
        }
        if (r.asString("id") != null) {
          containedCodeSystems.put("#" + r.asString("id"), cs);
        }
      } else if ("ValueSet".equals(r.asString("resourceType"))) {
        findValueSetDisplays(r, displays);
      }
    }
    findItemDisplays(q, displays);

    Set<String> done = new HashSet<>();
    for (FoundDisplay fd : displays) {
      if (done.add(fd.key())) {
        displayCount++;
        CodeDisplays cd = resolve(fd.system, fd.code, lang, containedCodeSystems, packageCodeSystems);
        if (cd != null && cd.display != null) {
          checkedCount++;
          if (!cd.matches(fd.display)) {
            issues.add(new Issue(source, q.asString("id"), q.asString("url"), fd.system, fd.code, fd.display, cd.display));
          }
        }
      }
    }
  }

  private void findValueSetDisplays(JsonObject vs, List<FoundDisplay> displays) {
    JsonObject compose = vs.getJsonObject("compose");
    if (compose != null) {
      for (JsonObject inc : compose.getJsonObjects("include")) {
        String system = inc.asString("system");
        if (system != null) {
          for (JsonObject c : inc.getJsonObjects("concept")) {
            addDisplay(displays, system, c);
          }
        }
      }
    }
    JsonObject exp = vs.getJsonObject("expansion");
    if (exp != null) {
      findContainsDisplays(exp, displays);
    }
  }

  private void findContainsDisplays(JsonObject parent, List<FoundDisplay> displays) {
    for (JsonObject c : parent.getJsonObjects("contains")) {
      addDisplay(displays, c.asString("system"), c);
      findContainsDisplays(c, displays);
    }
  }

  private void findItemDisplays(JsonObject parent, List<FoundDisplay> displays) {
    for (JsonObject item : parent.getJsonObjects("item")) {
      for (JsonObject code : item.getJsonObjects("code")) {
        addCoding(displays, code);
      }
      for (JsonObject opt : item.getJsonObjects("answerOption")) { // R4+
        addCoding(displays, opt.getJsonObject("valueCoding"));
      }
      for (JsonObject opt : item.getJsonObjects("option")) { // R3
        addCoding(displays, opt.getJsonObject("valueCoding"));
      }
      for (JsonObject init : item.getJsonObjects("initial")) { // R4+
        addCoding(displays, init.getJsonObject("valueCoding"));
      }
      addCoding(displays, item.getJsonObject("initialCoding")); // R3
      for (JsonObject ew : item.getJsonObjects("enableWhen")) {
        addCoding(displays, ew.getJsonObject("answerCoding"));
      }
      findItemDisplays(item, displays);
    }
  }

  private void addCoding(List<FoundDisplay> displays, JsonObject coding) {
    if (coding != null) {
      addDisplay(displays, coding.asString("system"), coding);
    }
  }

  private void addDisplay(List<FoundDisplay> displays, String system, JsonObject c) {
    String code = c.asString("code");
    String display = c.asString("display");
    if (!Utilities.noString(system) && !Utilities.noString(code) && !Utilities.noString(display)) {
      displays.add(new FoundDisplay(system, code, display));
    }
  }

  // ---- code system resolution -------------------------------------------------------------------

  private CodeDisplays resolve(String system, String code, String lang, Map<String, LocalCodeSystem> contained, Map<String, LocalCodeSystem> pkg) {
    LocalCodeSystem cs = contained.get(system);
    if (cs == null) {
      cs = pkg.get(system);
    }
    if (cs != null && cs.hasContent()) {
      CodeDisplays cd = cs.codes.get(code);
      if (cd != null || cs.isComplete()) {
        return cd;
      }
    }
    return lookupOnServer(system, code, lang);
  }

  private CodeDisplays lookupOnServer(String system, String code, String lang) {
    if (!serverSystems.contains(system)) {
      return null;
    }
    String key = system + "|" + code + "|" + (lang == null ? "" : lang);
    if (serverCache.containsKey(key)) {
      return serverCache.get(key);
    }
    CodeDisplays result = null;
    String url = TX_SERVER + "/CodeSystem/$lookup?system=" + Utilities.URLEncode(system) + "&code=" + Utilities.URLEncode(code) + "&property=designation";
    if (lang != null) {
      url = url + "&displayLanguage=" + Utilities.URLEncode(lang);
    }
    try {
      HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), url, "application/fhir+json");
      if (res.getCode() == 200) {
        result = readLookup(JsonParser.parseObject(res.getContent()));
      }
      // any other response: the server was reached and doesn't know the code; cache that, don't retry
      serverCache.put(key, result);
    } catch (Exception e) {
      // server couldn't be reached; don't cache, so a later lookup can try again
      System.out.println("Error looking up " + system + "#" + code + ": " + e.getMessage());
    }
    return result;
  }

  private CodeDisplays readLookup(JsonObject params) {
    String display = null;
    List<String> designations = new ArrayList<>();
    for (JsonObject p : params.getJsonObjects("parameter")) {
      if ("display".equals(p.asString("name"))) {
        display = p.asString("valueString");
      } else if ("designation".equals(p.asString("name"))) {
        for (JsonObject part : p.getJsonObjects("part")) {
          if ("value".equals(part.asString("name")) && part.asString("valueString") != null) {
            designations.add(part.asString("valueString"));
          }
        }
      }
    }
    CodeDisplays cd = new CodeDisplays(display);
    cd.designations.addAll(designations);
    return cd;
  }

  // ---- output -----------------------------------------------------------------------------------

  @Override
  public void finishPackage(PackageContext context) throws FHIRException, IOException {
    // rewrite the output after each package, so a long run that dies still leaves results
    writeCsv();
  }

  @Override
  public void alreadyVisited(String pid) throws FHIRException, IOException {
  }

  private void writeCsv() throws IOException {
    StringBuilder b = new StringBuilder();
    b.append("Package,Questionnaire Id,Questionnaire URL,System,Code,Value Set Display,Code System Display\r\n");
    for (Issue i : issues) {
      b.append(csv(i.pid)).append(",").append(csv(i.qId)).append(",").append(csv(i.qUrl)).append(",")
        .append(csv(i.system)).append(",").append(csv(i.code)).append(",").append(csv(i.vsDisplay)).append(",")
        .append(csv(i.csDisplay)).append("\r\n");
    }
    FileUtilities.stringToFile(b.toString(), output);
  }

  /**
   * a quoted cell. The content comes from public servers, so a cell that a spreadsheet would read as a formula (one
   * starting with =, +, - or @) gets a leading apostrophe, which makes it text
   */
  private String csv(String s) {
    String cell = Utilities.escapeCSV(s);
    if (cell != null && !cell.isEmpty() && "=+-@".indexOf(cell.charAt(0)) >= 0) {
      cell = "'" + cell;
    }
    return "\"" + cell + "\"";
  }
}
