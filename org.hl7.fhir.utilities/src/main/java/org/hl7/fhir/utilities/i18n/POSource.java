package org.hl7.fhir.utilities.i18n;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.hl7.fhir.utilities.i18n.POUtilities.isOutdated;

@Slf4j
public class POSource {

  private String lang;
  private List<POObject> poObjects = new ArrayList<>();
  private List<String> prefixes = new ArrayList<>();

  public String getLang() {
    return lang;
  }

  public List<POObject> getPOObjects() {
    return poObjects;
  }

  public List<String> getPrefixes() {
    return prefixes;
  }

  public static POSource loadPOFile(InputStream source) throws FileNotFoundException, IOException {
    return loadPOFile(source, false);
  }
  
  /**
   * Loads PO strings, optionally decoding escapes and preserving whitespace inside quotes.
   * Decoded strings are for translation import, not for writing back with {@link #savePOFile}.
   * Existing overloads retain the representation used by POGenerator and RuntimePOLoader.
   */
  public static POSource loadPOFile(InputStream source, boolean decodeEscapes) throws IOException {
    return loadPOFile(FileUtilities.streamToLines(source), decodeEscapes);
  }

  public static POSource loadPOFile(String dest) throws FileNotFoundException, IOException {
    return loadPOFile(FileUtilities.fileToLines(ManagedFileAccess.file(dest)));
  }
  
  private static POSource loadPOFile(String[] lines) throws FileNotFoundException, IOException {
    return loadPOFile(lines, false);
  }

  private static POSource loadPOFile(String[] lines, boolean decodeEscapes) throws IOException {
    POSource poSource = new POSource();
    POObject poObject = null;
    int i = 0;
    while (i < lines.length) {
      String line = lines[i];
      if (Utilities.noString(line)) {
        // else 
      } else if (line.startsWith("#:")) {
        if (poObject == null || poObject.getId() != null) {
          poObject = new POObject();
          poSource.poObjects.add(poObject);
        }
        poObject.setId(line.substring(2).trim());
      } else if (line.startsWith("# ") && line.contains(" -> ")) {
        poSource.lang = line.substring(line.indexOf("->")+2).trim();
      } else if (line.startsWith("# ")) {
        if (poObject == null || poObject.getComment() != null) {
          poObject = new POObject();
          poSource.poObjects.add(poObject);
        }
        poObject.setComment(line.substring(1).trim());
        if (poObject.getComment().contains("!!when")) {
          poObject.setOldMsgId(poObject.getComment().substring(poObject.getComment().indexOf("!!when")));
          poObject.setComment(poObject.getComment().substring(0, poObject.getComment().indexOf("!!when")-1));
          poObject.setOldMsgId(poObject.getOldMsgId().substring(poObject.getOldMsgId().indexOf(": ")+2).trim());
          poObject.setOldMsgId(poObject.getOldMsgId().substring(0, poObject.getOldMsgId().length()-1));
        }
      } else if (poObject == null) {
        poSource.prefixes.add(line);
      } else if (line.startsWith("#,")) {
        // retired use of #| because it caused problems with the tools
        String flags = line.substring(2).trim();
        String[] flagParts = flags.split(",");
        for (String flag : flagParts) {
          poObject.getFlags().add(flag.trim());
        }
      } else if (line.startsWith("#|")) {
        // retired use of #| because it caused problems with the tools
        String s = line.substring(2).trim();
        if (s.startsWith("msgid ")) {
          s = readQuotedString(s.substring(6), decodeEscapes);
        }
        while (i < lines.length-1 && lines[i+1].startsWith("\"")) {
          i++;
          s += readQuotedString(lines[i], decodeEscapes);
        }
        poObject.setOldMsgId(s);
      } else if (line.startsWith("msgid ")) {
        String s = readQuotedString(line.substring(5).trim(), decodeEscapes);
        if (s.endsWith("("+poObject.getId()+")")) {
          s = s.substring(0, s.length() - (poObject.getId().length()+3));
        }
        while (i < lines.length-1 && lines[i+1].startsWith("\"")) {
          i++;
          s += readQuotedString(lines[i], decodeEscapes);
        }
        if (poObject.getMsgid() != null) {
          // a second msgid for the same entry: what we read so far was a standard
          // gettext header entry (msgid "" / msgstr "Project-Id-Version: ...") that a
          // translation tool inserted after the entry's comments - discard its msgstr
          // so the header text doesn't become the entry's translation
          poObject.getMsgstr().clear();
        }
        poObject.setMsgid(s);
      } else if (line.startsWith("msgid_plural ")) {
        String s = readQuotedString(line.substring(12).trim(), decodeEscapes);
        while (i < lines.length-1 && lines[i+1].startsWith("\"")) {
          i++;
          s += readQuotedString(lines[i], decodeEscapes);
        }
        poObject.setMsgidPlural(s);
      } else if (line.startsWith("msgstr ")) {
        String s = readQuotedString(line.substring(6).trim(), decodeEscapes);
        while (i < lines.length-1 && lines[i+1].startsWith("\"")) {
          i++;
          s += readQuotedString(lines[i], decodeEscapes);
        }
        poObject.getMsgstr().add(s);
      } else if (line.startsWith("msgctxt ")) {
        // ignore this
      } else if (line.startsWith("msgstr[")) {
        String s = line.substring(7);
        int ii = s.indexOf("]");
        int c = Integer.valueOf(s.substring(0, ii));
        s = readQuotedString(s.substring(ii+1).trim(), decodeEscapes);
        while (i < lines.length-1 && lines[i+1].startsWith("\"")) {
          i++;
          s += readQuotedString(lines[i], decodeEscapes);
        }
        while (isOutdated(s)) {
          s = s.substring(2);
        }
        if (c != poObject.getMsgstr().size()) {
          log.warn("index issue");
        } else { // if (!Utilities.noString(s)) {
          poObject.getMsgstr().add(s);
        }
      } else if (!line.startsWith("#")) {
        log.warn("unknown line: "+line);
      }
      i++;
    }
    return poSource;
  }


  private static String readQuotedString(String value, boolean decodeEscapes) throws IOException {
    if (!decodeEscapes) {
      return POUtilities.trimQuotes(value);
    }
    String quoted = value.trim();
    if (quoted.length() < 2 || !quoted.startsWith("\"") || !quoted.endsWith("\"")) {
      throw new IOException("Expected a quoted PO string: " + value);
    }
    StringBuilder result = new StringBuilder();
    for (int i = 1; i < quoted.length() - 1; i++) {
      char c = quoted.charAt(i);
      if (c != '\\') {
        result.append(c);
        continue;
      }
      if (++i >= quoted.length() - 1) {
        throw new IOException("Incomplete escape in PO string: " + value);
      }
      char escaped = quoted.charAt(i);
      switch (escaped) {
      case 'n': result.append('\n'); break;
      case 'r': result.append('\r'); break;
      case 't': result.append('\t'); break;
      case 'b': result.append('\b'); break;
      case 'f': result.append('\f'); break;
      case 'a': result.append((char) 7); break;
      case 'v': result.append((char) 11); break;
      case '\\': result.append('\\'); break;
      case '"': result.append('"'); break;
      default: throw new IOException("Unsupported PO escape: \\" + escaped);
      }
    }
    return result.toString();
  }

  public int savePOFile(String poFilePath, int numberOfPlurals, int noTrans) throws IOException {
    // source.prefixes.clear();
    
    StringBuilder sb = new StringBuilder();
    for (String prefix : prefixes) {
      sb.append(prefix);
      sb.append("\r\n");
    }
    sb.append("\r\n");
    for (POObject poObject : poObjects) {
      // for POEdit
      if (poObject.getOldMsgId() != null) {
        sb.append("# "+poObject.getComment()+" (!!when last translated was: "+poObject.getOldMsgId()+")\r\n");
      } else {
        sb.append("# "+poObject.getComment()+"\r\n");
      }
      sb.append("#: "+poObject.getId()+"\r\n");
      if (!poObject.getFlags().isEmpty()) {
        sb.append("#, "+ CommaSeparatedStringBuilder.join(",", poObject.getFlags()) + "\r\n");
      }
      if (poObject.isDuplicate()) {
        sb.append("msgctxt \""+poObject.getId()+"\"\r\n");
      } 
      String m = Utilities.noString(poObject.getMsgid()) ? "-- no content: do not translate #"+(++noTrans )+" --" : poObject.getMsgid();
      sb.append("msgid \""+ POUtilities.escapeNonEscapedQuotes(m)+"\"\r\n");
      if (poObject.getMsgidPlural() != null) {
        sb.append("msgid_plural \""+ POUtilities.escapeNonEscapedQuotes(poObject.getMsgidPlural())+"\"\r\n");
        while (poObject.getMsgstr().size() < numberOfPlurals) {
          poObject.getMsgstr().add("");
        }
        for (int i = 0; i < poObject.getMsgstr().size(); i++) {
          String s = poObject.getMsgstr().get(i);
//          if (tfxMode && Utilities.noString(s)) {
//            s = Utilities.noString(i == 0 ? o.msgid : o.msgidPlural) ? "-- no content: do not translate --" : "";
//          }
          sb.append("msgstr["+i+"] \""+ POUtilities.escapeNonEscapedQuotes(s)+"\"\r\n");
        }
      } else {
        if (poObject.getMsgstr().size() == 0) {
          sb.append("msgstr \"\"\r\n");
        } else {
          sb.append("msgstr \""+ POUtilities.escapeNonEscapedQuotes(poObject.getMsgstr().get(0))+"\"\r\n");
        }
      } 
      sb.append("\r\n");
    }
    FileUtilities.stringToFile(sb.toString(), poFilePath);
    return noTrans;
  }

}
