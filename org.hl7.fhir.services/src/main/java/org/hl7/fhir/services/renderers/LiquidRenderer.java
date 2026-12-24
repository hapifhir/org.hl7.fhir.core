package org.hl7.fhir.services.renderers;

import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.DataType;
import org.hl7.fhir.model.utilities.EOperationOutcome;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.liquid.LiquidEngine;
import org.hl7.fhir.services.liquid.LiquidEngine.ILiquidRenderingSupport;
import org.hl7.fhir.services.liquid.LiquidEngine.LiquidDocument;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.UUIDUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;

import java.io.IOException;
import java.io.UnsupportedEncodingException;


public class LiquidRenderer extends ResourceRenderer implements ILiquidRenderingSupport {

  private String liquidTemplate;
  private RenderingContext noPrefixContext;

  private class LiquidRendererContext {
    private RenderingStatus status;
    private ResourceWrapper resource;
    protected LiquidRendererContext(RenderingStatus status, ResourceWrapper resource) {
      super();
      this.status = status;
      this.resource = resource;
    }
    
  }
  
  public LiquidRenderer(RenderingContext context, String liquidTemplate) { 
    super(context); 
    this.liquidTemplate = liquidTemplate;
  } 
   
  @Override
  public String buildSummary(ResourceWrapper r) throws UnsupportedEncodingException, IOException {
    return canonicalTitle(r);
  }

  /**
   * This class provides an implementation of the ILiquidEngineIncludeResolver that makes use of the
   * template provider available in the rendering context to support resolving includes.
   */
  private class LiquidRendererIncludeResolver implements LiquidEngine.ILiquidEngineIncludeResolver {
    public LiquidRendererIncludeResolver(RenderingContext context) {
      this.context = context;
    }

    private RenderingContext context;

    @Override
    public String fetchInclude(LiquidEngine engine, String name) {
      return context.getTemplateProvider().findTemplate(context, name);
    }
  }
  
  @Override
  public void buildNarrative(RenderingStatus status, XhtmlNode x, ResourceWrapper r) throws FHIRFormatError, DefinitionException, IOException, FHIRException, EOperationOutcome {
    LiquidEngine engine = new LiquidEngine(context.getWorker(), context.getServices());
    XhtmlNode xn;
    String html = null;
    try {
      engine.setIncludeResolver(new LiquidRendererIncludeResolver(context));
      engine.setRenderingSupport(this);
      LiquidDocument doc = engine.parse(liquidTemplate, "template");
      html = engine.evaluate(doc, r.getBase(), new LiquidRendererContext(status, r));
      xn = new XhtmlParser().parseFragment(html);
      if (!x.getName().equals("div"))
        throw new FHIRException("Error in template: Root element is not 'div'");
      if (context.getUniqueLocalPrefix() != null) {
        prefixLocalAnchors(xn);
      }
    } catch (FHIRException | IOException e) {
      if (html == null) {
        xn = new XhtmlNode(NodeType.Element, "div");
        xn.para().b().style("color: maroon").tx("Exception generating Narrative: " + e.getMessage());

      } else {
        String fn = Utilities.path("[tmp]", "liquid-"+UUIDUtilities.makeUuidLC()+".html");
        FileUtilities.stringToFile(html, fn);
        xn = new XhtmlNode(NodeType.Element, "div");
        xn.para().b().style("color: maroon").tx("Exception parsing generated Narrative (see "+fn+"): " + e.getMessage());
      }
    }
    x.addChildNodes(xn.getChildNodes());
    status.setExtensions(true);
  }

  private void prefixLocalAnchors(XhtmlNode node) {
    if (node.getNodeType() == NodeType.Element) {
      if (node.hasAttribute("id")) {
        node.setAttribute("id", context.prefixAnchor(node.getAttribute("id")));
      }
      if (("a".equals(node.getName()) || "map".equals(node.getName())) && node.hasAttribute("name")) {
        node.setAttribute("name", context.prefixAnchor(node.getAttribute("name")));
      }
      String headers = node.getAttribute("headers");
      if (headers != null) {
        StringBuilder b = new StringBuilder();
        // the ids can be separated by any whitespace, not only a space
        for (String id : Utilities.simpleSplit(headers.replace('\t', ' ').replace('\r', ' ').replace('\n', ' '), " ")) {
          if (!id.isEmpty()) {
            b.append(b.length() == 0 ? "" : " ").append(context.prefixAnchor(id));
          }
        }
        node.setAttribute("headers", b.toString());
      }
      String href = node.getAttribute("href");
      if (href != null && href.length() > 1 && href.startsWith("#")) {
        node.setAttribute("href", context.prefixLocalHref(href));
      }
      // an image refers to its map by the map's name
      String usemap = node.getAttribute("usemap");
      if (usemap != null && usemap.length() > 1 && usemap.startsWith("#")) {
        node.setAttribute("usemap", context.prefixLocalHref(usemap));
      }
    }
    if (node.hasChildren()) {
      for (XhtmlNode child : node.getChildNodes()) {
        prefixLocalAnchors(child);
      }
    }
  }

  public RendererType getRendererType() {
    return RendererType.LIQUID;
  }

  @Override
  public String renderForLiquid(Object appContext, Base base) throws FHIRException {
    try {
      LiquidRendererContext ctxt = (LiquidRendererContext) appContext;
      ResourceWrapper r = null;
      if (base instanceof Element) {
        r = ResourceWrapper.forType(context.getContextUtilities(), (Element) base);
      } else if (base instanceof DataType) {
        r = ResourceWrapper.forType(context.getContextUtilities(), (DataType) base);        
      } else {
        return base.toString(); 
      }
      XhtmlNode x = new XhtmlNode(NodeType.Element, "div"); 
      RenderingContext prefixedContext = context;
      if (context.getUniqueLocalPrefix() != null) {
        // the template output is prefixed as a whole, so data types rendered into it must not be prefixed already
        if (noPrefixContext == null) {
          noPrefixContext = context.withUniqueLocalPrefix(null);
        }
        context = noPrefixContext;
      }
      try {
        renderDataType(ctxt.status, x, r);
      } finally {
        context = prefixedContext;
      }
      String res = new XhtmlComposer(true).compose(x);
      res = res.substring(5);
      if (res.length() < 6) {
        return "";
      } else {
        return res.substring(0, res.length()-6);
      }
    } catch (FHIRFormatError e) {
      throw new FHIRException(e);
    } catch (IOException e) {
      throw new FHIRException(e);
    }
  }

}
