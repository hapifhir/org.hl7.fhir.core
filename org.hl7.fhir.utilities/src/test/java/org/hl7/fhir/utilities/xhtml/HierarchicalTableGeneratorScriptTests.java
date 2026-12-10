package org.hl7.fhir.utilities.xhtml;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.hl7.fhir.utilities.i18n.RenderingI18nContext;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator.Cell;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator.Row;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator.TableGenerationMode;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator.TableModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What an active table does in the browser: by default, inline scripts and event handlers, with the values in them
 * escaped; with NO_INLINE_SCRIPTS (the IG publisher), only data-fhir-* attributes, which fhir-publisher-scripts.js
 * reads. That's a contract with the script, so it's pinned here
 */
class HierarchicalTableGeneratorScriptTests {

  @TempDir
  Path dir; // the generator writes its background images here

  @AfterEach
  void resetInlineScripts() {
    HierarchicalTableGenerator.NO_INLINE_SCRIPTS = false; // JVM-wide settings: don't leave them for other tests
    HierarchicalTableGenerator.ACTIVE_TABLES = false;
  }

  private XhtmlNode render(String id, String extraCheckbox) throws Exception {
    HierarchicalTableGenerator.ACTIVE_TABLES = true; // rows that open and close, and the legend's table init
    HierarchicalTableGenerator gen = new HierarchicalTableGenerator(new RenderingI18nContext(), dir.toString(), false);
    TableModel model = gen.initNormalTable("", false, true, id, true, TableGenerationMode.XHTML);
    if (extraCheckbox != null) {
      model.getTitles().get(model.getTitles().size() - 1).getCheckboxes().put("Extra", extraCheckbox);
    }
    model.addColumnToggle("flags", "Flags");
    Row parent = gen.new Row();
    parent.setIcon("icon_element.gif", "element");
    for (int i = 0; i < model.getTitles().size(); i++) {
      parent.getCells().add(gen.new Cell(null, null, i == 0 ? "parent" : "", null, null));
    }
    Row child = gen.new Row();
    child.setIcon("icon_element.gif", "element");
    for (int i = 0; i < model.getTitles().size(); i++) {
      child.getCells().add(gen.new Cell(null, null, i == 0 ? "child" : "", null, null));
    }
    Row grandchild = gen.new Row();
    grandchild.setIcon("icon_element.gif", "element");
    for (int i = 0; i < model.getTitles().size(); i++) {
      grandchild.getCells().add(gen.new Cell(null, null, i == 0 ? "grandchild" : "", null, null));
    }
    child.getSubRows().add(grandchild);
    parent.getSubRows().add(child);
    model.getRows().add(parent);
    return gen.generate(model, "", false, null);
  }

  private static void collect(XhtmlNode x, List<XhtmlNode> elements) {
    if (x.getNodeType() == NodeType.Element) {
      elements.add(x);
    }
    if (x.hasChildren()) {
      for (XhtmlNode c : x.getChildNodes()) {
        collect(c, elements);
      }
    }
  }

  private static List<XhtmlNode> elements(XhtmlNode x) {
    List<XhtmlNode> res = new ArrayList<>();
    collect(x, res);
    return res;
  }

  private static XhtmlNode withAttribute(XhtmlNode x, String name, String value) {
    for (XhtmlNode e : elements(x)) {
      if (value.equals(e.getAttribute(name))) {
        return e;
      }
    }
    return null;
  }

  @Test
  void testDataAttributesWithoutInlineScripts() throws Exception {
    HierarchicalTableGenerator.NO_INLINE_SCRIPTS = true;
    XhtmlNode x = render("tbl", null);
    for (XhtmlNode e : elements(x)) {
      Assertions.assertNotEquals("script", e.getName(), "no script elements");
      for (String a : e.getAttributes().keySet()) {
        Assertions.assertFalse(a.toLowerCase().startsWith("on"), "no event handlers, but <" + e.getName() + "> has " + a);
      }
    }
    XhtmlNode table = withAttribute(x, "data-fhir-ht-table", "tbl");
    Assertions.assertNotNull(table);
    Assertions.assertEquals("binding constraint obligation", table.getAttribute("data-fhir-ht-filters"));
    Assertions.assertNotNull(withAttribute(x, "data-fhir-ht-col-toggles", "true"));
    Assertions.assertNotNull(withAttribute(x, "data-fhir-table-init", "true"));
    Assertions.assertNotNull(withAttribute(x, "data-fhir-action", "ht-col-toggle"));
    Assertions.assertNotNull(withAttribute(x, "data-fhir-action", "ht-row"));
    Assertions.assertEquals("tbl", withAttribute(x, "data-fhir-action", "ht-filter").getAttribute("data-fhir-table"));
    Assertions.assertEquals("tbl", withAttribute(x, "data-fhir-action", "ht-filter-panel").getAttribute("data-fhir-table"));
    XhtmlNode cb = withAttribute(x, "data-fhir-value", "binding");
    Assertions.assertNotNull(cb);
    Assertions.assertEquals("ht-filter-desc", cb.getAttribute("data-fhir-action"));
    Assertions.assertEquals("tbl", cb.getAttribute("data-fhir-table"));
  }

  @Test
  void testInlineScriptsAsBefore() throws Exception {
    XhtmlNode x = render("tbl", null);
    Assertions.assertNotNull(withAttribute(x, "onClick", "filterDesc(document.getElementById('tbl'), 'binding',event.target.checked, document.getElementById('pptbl'))"));
    Assertions.assertNotNull(withAttribute(x, "onInput", "filterTree(document.getElementById('tbl'), event.target.value)"));
    Assertions.assertNotNull(withAttribute(x, "onClick", "tableRowAction(this)"));
    Assertions.assertNotNull(withAttribute(x, "onLoad", "fhirTableInit(this)"));
    for (XhtmlNode e : elements(x)) {
      Assertions.assertFalse(e.getAttributes().keySet().stream().anyMatch(a -> a.startsWith("data-fhir-")), "no data-fhir- attributes inline");
    }
  }

  /** ids and checkbox values go into JavaScript strings: they're escaped, in event handlers and in the script */
  @Test
  void testInlineScriptValuesAreEscaped() throws Exception {
    XhtmlNode x = render("t'1</script>", "a'b\\");
    XhtmlNode cb = withAttribute(x, "name", "a'b\\");
    Assertions.assertNotNull(cb);
    Assertions.assertEquals("filterDesc(document.getElementById('t\\u00271\\u003C/script\\u003E'), 'a\\u0027b\\u005C',event.target.checked, document.getElementById('ppt\\u00271\\u003C/script\\u003E'))",
        cb.getAttribute("onClick"));
    for (XhtmlNode e : elements(x)) {
      if ("script".equals(e.getName())) {
        String js = e.allText();
        Assertions.assertFalse(js.contains("</script"), js);
        Assertions.assertFalse(js.contains("t'1"), js);
      }
    }
  }

  @Test
  void testJsString() {
    Assertions.assertEquals("'tbl-1_a.b:c/d#e[f=g] h'", HierarchicalTableGenerator.jsString("tbl-1_a.b:c/d#e[f=g] h"));
    Assertions.assertEquals("'\\u0027\\u0022\\u005C\\u000A\\u003C\\u0026\\u2028'", HierarchicalTableGenerator.jsString("'\"\\\n<&\u2028"));
  }
}
