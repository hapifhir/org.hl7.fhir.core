package org.hl7.fhir.test.rendering;

import java.time.ZoneId;

import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.services.renderers.RendererFactory;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.RenderingContext.GenerationRules;
import org.hl7.fhir.services.renderers.utils.RenderingContext.ResourceRendererMode;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xhtml.HierarchicalTableGenerator;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The copy buttons on a code system's concepts: an inline handler with the text escaped as a JavaScript string, or, with
 * no inline scripts (the IG publisher), data-fhir-action="copy" and the text in data-fhir-text
 */
class CodeSystemClipboardTests {

  private static final String CODE = "a'b\"c";
  private static final String DISPLAY = "x</script>y";

  @AfterEach
  void resetInlineScripts() {
    HierarchicalTableGenerator.NO_INLINE_SCRIPTS = false;
  }

  private XhtmlNode render() throws Exception {
    CodeSystem cs = new CodeSystem();
    cs.setId("clipboard");
    cs.setUrl("http://example.org/cs");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode(CODE).setDisplay(DISPLAY);
    RenderingContext rc = new RenderingContext(TestingUtilities.getSharedWorkerContext("5.0.0"), new RendererFactory(), null, null, "http://hl7.org/fhir", "", null, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);
    rc.setDestDir(Utilities.path("[tmp]", "narrative"));
    rc.setLocale(new java.util.Locale("en", "AU"));
    rc.setTimeZoneId(ZoneId.of("Australia/Sydney"));
    rc.setTesting(true);
    rc.setCopyButton(true);
    return new RendererFactory().factory(cs, rc).buildNarrative(ResourceWrapper.forResource(rc.getContextUtilities(), cs));
  }

  private static XhtmlNode find(XhtmlNode x, String attribute) {
    if (x.getNodeType() == NodeType.Element && x.getAttribute(attribute) != null) {
      return x;
    }
    if (x.hasChildren()) {
      for (XhtmlNode c : x.getChildNodes()) {
        XhtmlNode r = find(c, attribute);
        if (r != null) {
          return r;
        }
      }
    }
    return null;
  }

  @Test
  void testInlineCopyIsEscaped() throws Exception {
    XhtmlNode span = find(render(), "onClick");
    Assertions.assertNotNull(span);
    String js = span.getAttribute("onClick");
    Assertions.assertTrue(js.startsWith("navigator.clipboard.writeText('"), js);
    Assertions.assertFalse(js.substring("navigator.clipboard.writeText('".length(), js.length() - 3).matches("(?s).*['\"<>\\n].*"), js); // (?s): or a second line break hides what follows it
    Assertions.assertTrue(js.contains("a\\u0027b"), js);
  }

  @Test
  void testCopyWithoutInlineScripts() throws Exception {
    HierarchicalTableGenerator.NO_INLINE_SCRIPTS = true;
    XhtmlNode x = render();
    Assertions.assertNull(find(x, "onClick"));
    XhtmlNode span = find(x, "data-fhir-text");
    Assertions.assertNotNull(span);
    Assertions.assertEquals("copy", span.getAttribute("data-fhir-action"));
    Assertions.assertTrue(span.getAttribute("data-fhir-text").startsWith("<system value=\"http://example.org/cs\"/>\n"), span.getAttribute("data-fhir-text"));
  }
}
