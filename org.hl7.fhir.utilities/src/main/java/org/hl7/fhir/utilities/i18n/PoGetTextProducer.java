package org.hl7.fhir.utilities.i18n;

import org.hl7.fhir.utilities.Utilities;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class PoGetTextProducer extends LanguageFileProducer {

  private int filecount;
  private boolean incLangInFilename;
  private String srcLang;

  public PoGetTextProducer(String rootFolder, String folderName, boolean useLangFolder) {
    super(rootFolder, folderName, useLangFolder);
  }

  public PoGetTextProducer() {
    super();
  }

  public PoGetTextProducer(String srcLang) {
    super();
    this.srcLang = srcLang;
  }

  @Override
  public LanguageProducerSession startSession(String id, String baseLang) throws IOException {
    return new POGetTextProducerSession(id, baseLang);
  }

  @Override
  public void finish() {
    // nothing
  }

  public class POGetTextProducerSession extends LanguageProducerSession {

    public POGetTextProducerSession(String id, String baseLang) {
      super (id, baseLang);
    }

    @Override
    public LanguageProducerLanguageSession forLang(String targetLang) {
      return new POGetTextLanguageProducerLanguageSession(id, baseLang, targetLang);
    }

    @Override
    public void finish() throws IOException {
      // nothing
    }
  }

  public class POGetTextLanguageProducerLanguageSession extends LanguageProducerLanguageSession {

    POSource source = new POSource();

    public POGetTextLanguageProducerLanguageSession(String id, String baseLang, String targetLang) {
      super(id, baseLang, targetLang);
    }

    @Override
    public void finish() throws IOException {
      source.savePOFile(getFileName(id, baseLang, targetLang), 1, 0);
      filecount++;
    }


    @Override
    public void entry(TextUnit unit) {
      POObject po = new POObject(unit.getId(), escapePoString(unit.getSrcText()), escapePoString(unit.getTgtText()));
      po.setComment(unit.getContext());
      source.getPOObjects().add(po);
    }

  }


  @Override
  public int fileCount() {
    return filecount;
  }

  @Override
  public List<TranslationUnit> loadSource(InputStream source) throws IOException {
    List<TranslationUnit> list = new ArrayList<>();
    POSource polist = POSource.loadPOFile(source, true);
    for (POObject po : polist.getPOObjects()) {
      TranslationUnit tu = new TranslationUnit(srcLang == null ? polist.getLang() : srcLang, po.getId(), null, po.getMsgid(), po.getMsgstr().isEmpty() ? null : po.getMsgstrFirst());
      if (tu.getId() != null) {
        list.add(tu);
      }
    }
    return list;
  }

  private String getFileName(String id, String baseLang, String targetLang) throws IOException {
    return Utilities.path(getRootFolder(), isUseLangFolder() ? targetLang : ".",  getFolderName(), id+(incLangInFilename ? "-"+baseLang+"-"+targetLang+".po" : ""));
  }

  public boolean isIncLangInFilename() {
    return incLangInFilename;
  }

  public void setIncLangInFilename(boolean incLangInFilename) {
    this.incLangInFilename = incLangInFilename;
  }

  protected void ln(StringBuilder po, String line) {
    po.append(line+"\r\n");  
  }
  
  @Override
  public void produce(String id, String baseLang, String targetLang, List<TranslationUnit> translations, String filename) throws IOException {
    POSource source = new POSource();
    
    for (TranslationUnit unit : translations) {
      POObject po = new POObject(unit.getId(), escapePoString(unit.getSrcText()), escapePoString(unit.getTgtText()));
      po.setComment(unit.getContext());
      po.setOldMsgId(escapePoString(unit.getOriginal()));
      source.getPOObjects().add(po);
    }
    source.savePOFile(getFileName(id, baseLang, targetLang)+".po", 1, 0);      
  }

  // POSource's legacy writer expects PO-escaped text. Encode once at the export boundary.
  private static String escapePoString(String value) {
    if (value == null) {
      return null;
    }
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
      case '\n': result.append("\\n"); break;
      case '\r': result.append("\\r"); break;
      case '\t': result.append("\\t"); break;
      case '\b': result.append("\\b"); break;
      case '\f': result.append("\\f"); break;
      case 7: result.append("\\a"); break;
      case 11: result.append("\\v"); break;
      case '\\': result.append("\\\\"); break;
      case '"': result.append("\\\""); break;
      default: result.append(c);
      }
    }
    return result.toString();
  }

  private String stripEoln(String s) {
    if (s == null) {
      return "";
    }
    s = s.replace("\r\n\r\n", " ").replace("\n\n", " ").replace("\r\r", " ");
    s = s.replace("\r\n", " ").replace("\n", " ").replace("\r", " ");
//    // yes, the double escaping is intentional here - it appears necessary
//    s = s.replace("\\r\\n\\r\\n", " ").replace("\\n\\n", " ").replace("\\r\\r", " ");
//    s = s.replace("\\r\\n", " ").replace("\\n", " ").replace("\\r", " ");
    return s;
  }

  

}
