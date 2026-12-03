package org.hl7.fhir.test.rendering;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.hl7.fhir.model.core.Observation;
import org.hl7.fhir.model.core.Reference;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.renderers.LiquidRenderer;
import org.hl7.fhir.services.renderers.RendererFactory;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.RenderingContext.GenerationRules;
import org.hl7.fhir.services.renderers.utils.RenderingContext.ResourceRendererMode;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class LiquidRendererTest {

  private static final String TEMPLATE = "<div><a name=\"metadata\"> </a><h3 id=\"contents\">Contents</h3>"
      + "<a href=\"#metadata\">Metadata</a> <a href=\"#\">top</a> <a href=\"http://example.org/page.html#metadata\">elsewhere</a> "
      + "<span>{{subject}}</span></div>";

  private static IWorkerContext context;

  @BeforeAll
  public static void setUp() throws IOException {
    context = TestingUtilities.getSharedWorkerContext("5.0.0");
  }

  private String render(String prefix) throws Exception {
    Observation obs = new Observation();
    obs.setId("liquid-prefix");
    obs.setSubject(new Reference(null, "#p1").setDisplay("Patient One"));
    RenderingContext rc = new RenderingContext(context, new RendererFactory(), null, null, "http://hl7.org/fhir", "", null, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);
    rc.setDestDir(Utilities.path("[tmp]", "narrative"));
    rc.setTesting(true);
    if (prefix != null) {
      rc.setUniqueLocalPrefix(prefix);
    }
    XhtmlNode x = new LiquidRenderer(rc, TEMPLATE).buildNarrative(ResourceWrapper.forResource(rc.getContextUtilities(), obs));
    return new XhtmlComposer(false, false).compose(x);
  }

  @Test
  public void testUniqueLocalPrefixApplied() throws Exception {
    String html = render("sv");
    assertTrue(html.contains("name=\"sv-metadata\""), html);
    assertTrue(html.contains("id=\"sv-contents\""), html);
    assertTrue(html.contains("href=\"#sv-metadata\""), html);
    assertTrue(html.contains("href=\"#\""), html);
    assertTrue(html.contains("href=\"http://example.org/page.html#metadata\""), html);
    assertTrue(html.contains("href=\"#sv-p1\""), html);
    assertFalse(html.contains("sv-sv-"), html);
  }

  @Test
  public void testNoPrefixLeavesAnchorsAlone() throws Exception {
    String html = render(null);
    assertTrue(html.contains("name=\"metadata\""), html);
    assertTrue(html.contains("id=\"contents\""), html);
    assertTrue(html.contains("href=\"#metadata\""), html);
    assertTrue(html.contains("href=\"#p1\""), html);
  }
}
