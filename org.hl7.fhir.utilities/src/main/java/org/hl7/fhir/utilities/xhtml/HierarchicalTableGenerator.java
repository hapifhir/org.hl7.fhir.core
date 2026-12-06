package org.hl7.fhir.utilities.xhtml;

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

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.*;

import javax.imageio.ImageIO;

import lombok.Getter;
import lombok.Setter;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.i18n.RenderingI18nContext;

public class HierarchicalTableGenerator {
  public static final String RED_BACKGROUND_COLOR = "#B60000";
  public static final String TRANSLATABLE_BACKGROUND_COLOR = "#ffd1fb";
  public static final String STANDARD_OPACITY = "0.50";

  public enum BackgroundColorCode {
    COLOR_DIFFERENT,
    COLOR_NO_CELL_LEFT,
    COLOR_NO_CELL_RIGHT,
    COLOR_NO_ROW_LEFT,
    COLOR_NO_ROW_RIGHT;

    public String toCode() {
      switch (this) {
        case COLOR_DIFFERENT -> { return "xhtCellColorDifferent"; }
        case COLOR_NO_CELL_LEFT -> { return "xhtCellColorNoCellLeft"; }
        case COLOR_NO_CELL_RIGHT -> { return "xhtCellColorNoCellRight"; }
        case COLOR_NO_ROW_LEFT -> { return "xhtCellColorNoRowLeft"; }
        case COLOR_NO_ROW_RIGHT -> { return "xhtCellColorNoRowRight"; }
      }
      return null;
    }
    public String toColor() {
      switch (this) {
        case COLOR_DIFFERENT -> { return "#f0b3ff"; }
        case COLOR_NO_CELL_LEFT -> { return "#ffff4d"; }
        case COLOR_NO_CELL_RIGHT -> { return "#ffcc33"; }
        case COLOR_NO_ROW_LEFT -> { return "#ffffb3"; }
        case COLOR_NO_ROW_RIGHT -> { return "#ffecb3"; }
      }
      return null;
    }
  }

  public enum TableGenerationMode {
    XML, XHTML
  }

  // used in older versions, where translation is not set up
  public static final String TEXT_ICON_REFERENCE = "Reference to another Resource";
  public static final String TEXT_ICON_PRIMITIVE = "Primitive Data Type";
  public static final String TEXT_ICON_KEY = "JSON Key Value";
  public static final String TEXT_ICON_DATATYPE = "Data Type";
  public static final String TEXT_ICON_RESOURCE = "Resource";
  public static final String TEXT_ICON_ELEMENT = "Element";
  public static final String TEXT_ICON_OBJECT_BOX = "Object";
  public static final String TEXT_ICON_REUSE = "Reference to another Element";
  public static final String TEXT_ICON_EXTENSION = "Extension";
  public static final String TEXT_ICON_CHOICE = "Choice of Types";
  public static final String TEXT_ICON_SLICE = "Slice Definition";
  public static final String TEXT_ICON_SLICE_ITEM = "Slice Item";
  public static final String TEXT_ICON_FIXED = "Fixed Value";
  public static final String TEXT_ICON_EXTENSION_SIMPLE = "Simple Extension";
  public static final String TEXT_ICON_PROFILE = "Profile";
  public static final String TEXT_ICON_EXTENSION_COMPLEX = "Complex Extension";

  public static final int NEW_REGULAR = 0;
  public static final int CONTINUE_REGULAR = 1;
  public static final int NEW_SLICER = 2;
  public static final int CONTINUE_SLICER = 3;
  public static final int NEW_SLICE = 4;
  public static final int CONTINUE_SLICE = 5;
  private static final String BACKGROUND_ALT_COLOR = "#F7F7F7";
  public static boolean ACTIVE_TABLES = false;
  /**
   * Whether the output must have no inline scripts or event handlers. Off by default: tables (and copy buttons) use inline
   * scripts and event handlers, as they always have. The IG publisher turns it on: its pages can't have inline scripts or
   * event handlers (their content security policy refuses them), so they get data- attributes instead (data-fhir-ht-table
   * and data-fhir-ht-filters, data-fhir-ht-col-toggles, data-fhir-table-init, and data-fhir-action for what a click or
   * typing does), and its own script (fhir-publisher-scripts.js) acts on those
   */
  public static boolean NO_INLINE_SCRIPTS = false;

  /**
   * Make an element do something when it's clicked, typed in or loaded: the event handler attribute (event, e.g. onClick)
   * with inlineJs, or, with NO_INLINE_SCRIPTS, data-fhir-* attributes, which fhir-publisher-scripts.js acts on.
   * dataAttributes are pairs: the name (after data-fhir-) and the value
   */
  public static void scriptHook(XhtmlNode node, String event, String inlineJs, String... dataAttributes) {
    if (NO_INLINE_SCRIPTS) {
      for (int i = 0; i + 1 < dataAttributes.length; i += 2) {
        node.setAttribute("data-fhir-" + dataAttributes[i], dataAttributes[i + 1]);
      }
    } else {
      node.setAttribute(event, inlineJs);
    }
  }

  /**
   * A JavaScript string literal (in single quotes) for the value: anything but an ASCII letter or digit, a space or one of
   * -_.:/#[]= is written as \\uXXXX, so the literal can't be ended early by a quote, a backslash or a line break, and can't
   * end a script element (no </script>) or an attribute
   */
  public static String jsString(String value) {
    StringBuilder b = new StringBuilder("'");
    for (char c : value.toCharArray()) {
      if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || " -_.:/#[]=".indexOf(c) >= 0) {
        b.append(c);
      } else {
        b.append(String.format("\\u%04X", (int) c));
      }
    }
    return b.append("'").toString();
  }
  public static String uuid = UUIDUtilities.makeUuidLC();
  private static Set<String> KNOWN_ROLES = Set.of("binding", "constraint", "obligation");;

  public enum TextAlignment {
    LEFT, CENTER, RIGHT;  
  }
  
  private static Map<String, String> files = new HashMap<String, String>();

  private class Counter {
    private int count = -1;
    private void row() {
      count++;
    }
    private boolean isOdd() {
      return count % 2 == 1;
    }
  }
  public class Piece {
    private String tag;
    private String reference;
    private String text;
    private String hint;
    private Set<String> classList;
    private String style;
    private String tagImg;
    private Map<String, String> attributes;
    private XhtmlNodeList children;
    @Getter @Setter private boolean underived;
    // a short symbolic code (e.g. S, ?!, \u03A3) whose hint is its meaning; screen readers get the hint instead of the symbol
    private boolean symbol;
    
    public Piece(String tag) {
      super();
      this.tag = tag;
    }
    
    public Piece(String reference, String text, String hint) {
      super();
      this.reference = reference;
      this.text = text;
      this.hint = hint;
    }
    public Piece(String role, String tag) {
      super();
      this.tag = tag;
      this.setRole(role);
    }
    
    public Piece(String role, String reference, String text, String hint) {
      super();
      this.reference = reference;
      this.text = text;
      this.hint = hint;
      this.setRole(role);
    }
    public String getReference() {
      return reference;
    }
    public void setReference(String value) {
      reference = value;
    }
    public String getText() {
      return text;
    }
    public String getHint() {
      return hint;
    }

    public String getTag() {
      return tag;
    }

    public String getStyle() {
      return style;
    }

    public String getRole() {
      if (attributes == null) {
        return null;
      } else {
        @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
        //single literal character split
        String[] classes = attributes.get("class").split("\\ ");
        for (String clazz : classes) {
          if (KNOWN_ROLES.contains(clazz)) {
            return clazz;
          }
        }
        return null;
      }
    }

    public Piece setTag(String tag) {
      this.tag = tag;
      return this;
    }

    public Piece setText(String text) {
      this.text = text;
      return this;
    }

    public void setHint(String hint) {
      this.hint = hint;
    }

    public void setRole(String role) {
      if (!KNOWN_ROLES.contains(role)) {
        throw new Error("Unknown role "+role);
      }
      setClass(role);
    }

    public Piece setClass(String role) {
      if (attributes == null) {
        attributes = new HashMap<String, String>();
      }
      if (attributes.containsKey("class")) {
        attributes.put("class", attributes.get("class") + " "+ role);
      } else {
        attributes.put("class", role);
      }
      return this;
    }

    public Piece addStyleXHTOK(String style) {
      if (this.style != null)
        this.style = this.style+"; "+style;
      else
        this.style = style;
      return this;
    }

    public Piece addNamedStyle(String clss, String style) {
      if (!noUseCssClasses) {
        if (classList == null) {
          classList = new HashSet<>();
        }
        classList.add(clss);
      } else {
        addStyleXHTOK(style);
      }
      return this;
    }
    public Piece styleAsBold() {
      addNamedStyle("xhtPieceBold", "font-weight: bold");
      return this;
    }

    public Piece styleAsItalic() {
      addNamedStyle("xhtPieceItalic", "font-style: italic");
      return this;
    }

    public Piece styleAsCode() {
      addNamedStyle("xhtPieceCode", "padding: 2px 4px; color: #005c00; background-color: #f9f2f4; white-space: nowrap; border-radius: 4px");
      return this;
    }

    public Piece styleAsPre() {
      addNamedStyle("xhtPiecePre", "white-space: pre; font-family: courier");
      return this;
    }

    public Piece styleAsDeEmphasized() {
      addNamedStyle("xhtPieceDeEmphasized", "opacity: "+STANDARD_OPACITY);
      return this;
    }

    public Piece styleAsStrikeout() {
      addNamedStyle("xhtPieceStrikeout", "text-decoration: line-through");
      return this;
    }

    public Piece styleAsDarkGreen() {
      addNamedStyle("xhtPieceDarkGreen", "color: darkgreen");
      return this;
    }
    public Piece styleAsBaseLine() {
      addNamedStyle("xhtPieceBaseline", "vertical-align: baseline");
      return this;
    }


    public void addToHint(String text) {
      if (this.hint == null)
        this.hint = text;
      else
        this.hint += (this.hint.endsWith(".") || this.hint.endsWith("?") ? " " : ". ")+text;
    }
    
    public boolean hasChildren() {
      return children != null && !children.isEmpty();
    }

    public XhtmlNodeList getChildren() {
      if (children == null)
        children = new XhtmlNodeList();
      return children;
    }

    public Piece addHtml(XhtmlNode x) {
      getChildren().add(x);
      return this;
    }
    
    public Piece attr(String name, String value) {
      if (attributes == null) {
        attributes = new HashMap<>();
      }
      attributes.put(name, value);
      return this;
    }

    public String getTagImg() {
      return tagImg;
    }

    public Piece setTagImg(String tagImg) {
      this.tagImg = tagImg;
      return this;
    }

    public boolean hasAttributes() {
      return attributes != null && attributes.size() > 0;
    }

  }
  
  public class Cell {
    private List<Piece> pieces = new ArrayList<HierarchicalTableGenerator.Piece>();
    // private String cellStyle;
    @Getter protected BackgroundColorCode backgroundColor;
    @Getter protected boolean leftLine;
    @Getter protected boolean rightLine;
    @Getter protected String minWidth;

    protected int span = 1;
    private boolean innerTable; // if you want a multiline left cell, you have to set this to true
    private TextAlignment alignment = TextAlignment.LEFT;
    private String id;
    private Map<String, String> attributes; // extra attributes for the td/th (e.g. data-col, for showing and hiding columns)
 
    public Cell() {
      
    }
    public Cell(String prefix, String reference, String text, String hint, String suffix) {
      super();
      if (!Utilities.noString(prefix))
        pieces.add(new Piece(null, prefix, null));
      pieces.add(new Piece(reference, text, hint));
      if (!Utilities.noString(suffix))
        pieces.add(new Piece(null, suffix, null));
    }
    public List<Piece> getPieces() {
      return pieces;
    }
    public Cell addPiece(Piece piece) {
      pieces.add(piece);
      return this;
    }
    
    public Cell addMarkdown(String md) {
      return addMarkdown(md, null);
    }
    
    public Cell addMarkdown(String md, String style) {
      if (!Utilities.noString(md)) {
        try {
          Parser parser = Parser.builder().build();
          Node document = parser.parse(md);
          HtmlRenderer renderer = HtmlRenderer.builder().sanitizeUrls(true).escapeHtml(true).build();
          String html = renderer.render(document);  
          pieces.addAll(htmlToParagraphPieces(html, style, null));
        } catch (Exception e) {
          e.printStackTrace();
        }
      }
      return this;
    }
    
    public Cell addMarkdownNoPara(String md) {
      return addMarkdownNoPara(md, null, null);
    }

    public Cell addMarkdownNoPara(String md, String style, String clss) {
      try {
        Parser parser = Parser.builder().build();
        Node document = parser.parse(md);
        HtmlRenderer renderer = HtmlRenderer.builder().sanitizeUrls(true).escapeHtml(true).build();
        String html = renderer.render(document);
        pieces.addAll(htmlToParagraphPieces(html, style, clss));
      } catch (Exception e) {
        e.printStackTrace();
      }
      return this;
    }

    public Cell addMarkdownNoParaWithRole(String role, String md, String style, String clss) {
      try {
        Parser parser = Parser.builder().build();
        Node document = parser.parse(md);
        HtmlRenderer renderer = HtmlRenderer.builder().sanitizeUrls(true).escapeHtml(true).build();
        String html = renderer.render(document);
        List<Piece> hp = htmlToParagraphPieces(html, style, clss);
        // Trim unwanted trailing line-breaks
        while (!hp.isEmpty() && hp.get(hp.size()-1).getTag() != null && hp.get(hp.size()-1).getTag().equals("br"))
          hp.remove(hp.size()-1);
        for (Piece p : hp) {
          p.setRole(role);
        }
        pieces.addAll(hp);
      } catch (Exception e) {
        e.printStackTrace();
      }
      return this;
    }

    private List<Piece> htmlToParagraphPieces(String html, String style, String clss)  {
      List<Piece> myPieces = new ArrayList<Piece>();
      try {
        XhtmlNode node = new XhtmlParser().parseFragment("<html>"+html+"</html>");
        boolean first = true;
        for (XhtmlNode c : node.getChildNodes()) {
          if (first) {
            first = false;
          } else {
            myPieces.add(new Piece("br"));
            myPieces.add(new Piece("br"));
          }
          if (c.getNodeType() == NodeType.Text) {
            if (!StringUtils.isWhitespace(c.getContent()))
              addNode(myPieces, c, style, clss);
          } else if ("p".equals(c.getName())) {
            for (XhtmlNode g : c.getChildNodes()) {
              addNode(myPieces, g, style, clss);
            }
          } else {
            Piece x = new Piece(c.getName());
            x.getChildren().addAll(c.getChildNodes());
            if (style != null) {
              x.addStyleXHTOK(style);
            }
            myPieces.add(x);
          }
        }
      } catch (Exception e) {
        throw new FHIRException("Exception parsing html: "+e.getMessage()+" for "+html, e);
      }

      return myPieces;
    }

    private List<Piece> htmlFormattingToPieces(String html) throws IOException, FHIRException {
      List<Piece> myPieces = new ArrayList<Piece>();
      if (html.contains(("<"))) {
        XhtmlNode node = new XhtmlParser().parseFragment("<p>"+html+"</p>");
        for (XhtmlNode c : node.getChildNodes()) {
          addNode(myPieces, c, null, null);
        }
      } else
        myPieces.add(new Piece(null, html, null));        
      return myPieces;
    }
    
    private void addNode(List<Piece> list, XhtmlNode c, String style, String clss) {
      if (c.getNodeType() == NodeType.Text)
        list.add(styleIt(new Piece(null, c.getContent(), null), style, clss));
      else if (c.getNodeType() == NodeType.Element) {
        if (c.getName().equals("a")) {
          list.add(styleIt(new Piece(c.getAttribute("href"), c.allText(), c.getAttribute("title")), style, clss));
        } else if (c.getName().equals("b") || c.getName().equals("em") || c.getName().equals("strong")) {
          list.add(styleIt(new Piece(null, c.allText(), null).styleAsBold(), style, clss));
        } else if (c.getName().equals("code")) {
          list.add(styleIt(new Piece(null, c.allText(), null).styleAsCode(), style, clss));
        } else if (c.getName().equals("i")) {
          list.add(styleIt(new Piece(null, c.allText(), null).styleAsItalic(), style, clss));
        } else if (c.getName().equals("pre")) {
          Piece p = styleIt(new Piece(c.getName()).styleAsPre(), style, clss);
          list.add(p);
          p.getChildren().addAll(c.getChildNodes());
        } else if (c.getName().equals("ul") || c.getName().equals("ol")) {
          Piece p = styleIt(new Piece(c.getName()), style, clss);
          list.add(p);
          p.getChildren().addAll(c.getChildNodes());
        } else if (c.getName().equals("i")) {
          list.add(styleIt(new Piece(null, c.allText(), null).styleAsItalic(), style, clss));
        } else if (c.getName().equals("h1")||c.getName().equals("h2")||c.getName().equals("h3")||c.getName().equals("h4")) {
          Piece p = styleIt(new Piece(c.getName()), style, clss);
          list.add(p);
          p.getChildren().addAll(c.getChildNodes());
        } else if (c.getName().equals("br")) {
          list.add(styleIt(new Piece(c.getName()), style, clss));
        } else {
          throw new Error("Not handled yet: "+c.getName());
        }
      } else
        throw new Error("Unhandled type "+c.getNodeType().toString());
    }

    private Piece styleIt(Piece piece, String style, String clss) {
      if (style != null) {
        piece.addStyleXHTOK(style);
      }
      if (clss != null) {
        piece.setClass(clss);
      }
      return piece;
    }

    public Cell addStyle(String style) {
      for (Piece p : pieces)
        p.addStyleXHTOK(style);
      return this;
    }
    
//    public Cell addCellStyleHTX(String style) {
//      if (cellStyle == null) {
//        cellStyle = style;
//      } else {
//        cellStyle = cellStyle+"; "+style;
//      }
//      return this;
//    }
    
    public void addToHint(String text) {
      for (Piece p : pieces)
        p.addToHint(text);            
    }
    public Piece addStyledText(String hint, String alt, String fgColor, String bgColor, String link, boolean border) {
      Piece p = new Piece(link, alt, hint);
      p.symbol = true;
      p.addStyleXHTOK("padding-left: 3px");
      p.addStyleXHTOK("padding-right: 3px");
      if (border) {
        p.addStyleXHTOK("border: 1px grey solid");
        p.styleAsBold();
      }
      if (fgColor != null) {
        p.addStyleXHTOK("color: "+fgColor);
        p.addStyleXHTOK("background-color: "+bgColor);
      } else {
        p.addStyleXHTOK("color: black");
        p.addStyleXHTOK("background-color: "+(bgColor != null ? bgColor : "white"));
      }
      pieces.add(p);
      return p;
    }
    public Piece addText(String text) {
      Piece p = new Piece(null, text, null);
      pieces.add(p);
      return p;
    }
    public String text() {
      StringBuilder b = new StringBuilder();
      for (Piece p : pieces)
        b.append(p.text);
      return b.toString();
    }
    @Override
    public String toString() {
      if (span != 1) {
        return text()+" {"+span+"}";
      } else {
        return text();
      }
    }
//    public Cell setStyleHTX(String value) {
//      cellStyle = value;
//      return this;
//    }
    
    public Cell span(int value) {
      span = value;
      return this;
    }
    public Cell center() {
      alignment = TextAlignment.CENTER;
      return this;
    }
    
    public String getId() {
      return id;
    }
    public void setId(String id) {
      this.id = id;
    }
    public Piece addImg(String icon, String hint, String link) {
      Piece p = new Piece("img");
      p.attr("src", icon);
      p.hint = hint;
      p.reference = link;
      pieces.add(p);
      return p;
    }
    public void addXhtml(XhtmlNode div) {
      Piece p = new Piece(null);
      pieces.add(p);
      p.children = div.childNodes;
    }
    public boolean isInnerTable() {
      return innerTable;
    }
    public void setInnerTable(boolean innerTable) {
      this.innerTable = innerTable;
    }

    public XhtmlNode xhtmlRoot() {
      Piece p = new Piece(null);
      getPieces().add(p);
      XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
      p.children = div.getChildNodes();
      return div;
    }

    public Cell setBackgroundColor(BackgroundColorCode backgroundColor) {
      this.backgroundColor = backgroundColor;
      return this;
    }

    public Cell setLeftLine(boolean leftLine) {
      this.leftLine = leftLine;
      return this;
    }

    public Cell setRightLine(boolean rightLine) {
      this.rightLine = rightLine;
      return this;
    }

    public Cell setMinWidth(String minWidth) {
      this.minWidth = minWidth;
      return this;
    }

    /**
     * an extra attribute to put on the cell's td/th element
     */
    public Cell addAttribute(String name, String value) {
      if (attributes == null) {
        attributes = new HashMap<>();
      }
      attributes.put(name, value);
      return this;
    }
  }

  public class Title extends Cell {
    private int width;
    private boolean filter;
    private Map<String, String> checkboxes = new HashMap<String, String>();
    private String anchor;

    public Title(String prefix, String reference, String text, String hint, String suffix, int width) {
      super(prefix, reference, text, hint, suffix);
      this.width = width;
    }

    public Title(String prefix, String reference, String text, String hint, String suffix, int width, int span) {
      super(prefix, reference, text, hint, suffix);
      this.width = width;
      this.span = span;
    }

//    public Title setStyleHTX(String value) {
//      super.setStyleHTX(value);
//      return this;
//    }

    public boolean isFilter() {
      return filter;
    }

    public void setFilter(boolean filter) {
      this.filter = filter;
    }

    public Map<String, String> getCheckboxes() {
      return checkboxes;
    }

    public void setCheckboxes(Map<String, String> checkboxes) {
      this.checkboxes = checkboxes;
    }


    public Title setBackgroundColor(BackgroundColorCode backgroundColor) {
      this.backgroundColor = backgroundColor;
      return this;
    }

    public Title setLeftLine(boolean leftLine) {
      this.leftLine = leftLine;
      return this;
    }

    public Title setRightLine(boolean rightLine) {
      this.rightLine = rightLine;
      return this;
    }

    public Title setMinWidth(String minWidth) {
      this.minWidth = minWidth;
      return this;
    }

    /**
     * an anchor on the column heading, so that other content can link to the column. Unlike row anchors,
     * this is not given the generator's unique local prefix - the caller is responsible for it being unique
     */
    public String getAnchor() {
      return anchor;
    }

    public Title setAnchor(String anchor) {
      this.anchor = anchor;
      return this;
    }
  }
  
  public class Row {
    private List<Row> subRows = new ArrayList<HierarchicalTableGenerator.Row>();
    private List<Cell> cells = new ArrayList<HierarchicalTableGenerator.Cell>();
    private String icon;
    private String anchor;
    private String hint;
    private String color;
    private int lineColor; // no CSS impact
    private String id;
    private boolean transparent;
    private boolean topLineSilver;
    private boolean partnerRow;
    
    public List<Row> getSubRows() {
      return subRows;
    }
    public List<Cell> getCells() {
      return cells;
    }
    public String getIcon() {
      return icon;
    }
    public void setIcon(String icon, String hint) {
      this.icon = icon;
      this.hint = hint;
    }
    public String getAnchor() {
      return anchor;
    }
    public void setAnchor(String anchor) {
      this.anchor = anchor;
    }
    public String getHint() {
      return hint;
    }
    public String getColor() {
      return color;
    }
    public void setColor(String color) {
      this.color = color;
    }
    public int getLineColor() {
      return lineColor;
    }
    public void setLineColor(int lineColor) {
      assert lineColor >= 0;
      assert lineColor <= 2;
      this.lineColor = lineColor;
    }
    public String getId() {
      return id;
    }
    public void setId(String id) {
      this.id = id;
    }
    public boolean isTransparent() {
      return transparent;
    }
    public void setTransparent(boolean transparent) {
      this.transparent = transparent;
    }
    public String text() {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (Cell c : cells) {
        b.append(c.text());
      }
      return b.toString();
    }
    public boolean isTopLineSilver() {
      return topLineSilver;
    }
    public void setTopLineSilver(boolean topLineSilver) {
      this.topLineSilver = topLineSilver;
    }
    
  }

  public static class ColumnToggle {
    private String key;
    private String label;
    public ColumnToggle(String key, String label) {
      this.key = key;
      this.label = label;
    }
    public String getKey() {
      return key;
    }
    public String getLabel() {
      return label;
    }
  }

  public class TableModel {
    private String id;
    private boolean active;
    private List<Title> titles = new ArrayList<HierarchicalTableGenerator.Title>();
    private List<Row> rows = new ArrayList<HierarchicalTableGenerator.Row>();
    private String docoRef;
    private String docoImg;
    private boolean alternating;
    private boolean showHeadings = true;
    private boolean border = false;
    // each row header carries the (visually hidden) path of its ancestors, joined with this, so that screen reader
    // users get the hierarchy that the tree lines show. Element tables use "." (paths); set to null to turn this off
    private String hierarchySeparator = " / ";
    private String label; // accessible name for the table (aria-label)
    private List<ColumnToggle> columnToggles = new ArrayList<>();
    private String columnToggleLabel;
        
    /**
     * a column the user can show or hide with a checkbox above the table (active tables only). Every cell in the 
     * column must have the attribute data-col with the key as its value. The state is stored in local storage by 
     * key, so all the tables on a web site that use the same key share it
     */
    public void addColumnToggle(String key, String label) {
      columnToggles.add(new ColumnToggle(key, label));
    }

    public List<ColumnToggle> getColumnToggles() {
      return columnToggles;
    }

    public String getColumnToggleLabel() {
      return columnToggleLabel;
    }

    public void setColumnToggleLabel(String columnToggleLabel) {
      this.columnToggleLabel = columnToggleLabel;
    }

    public TableModel(String id, boolean active) {
      super();
      this.id = id;
      this.active = active;
    }
    public List<Title> getTitles() {
      return titles;
    }
    public List<Row> getRows() {
      return rows;
    }
    public String getDocoRef() {
      return docoRef;
    }
    public String getDocoImg() {
      return docoImg;
    }
    public void setDocoRef(String docoRef) {
      this.docoRef = docoRef;
    }
    public void setDocoImg(String docoImg) {
      this.docoImg = docoImg;
    }
    public String getId() {
      return id;
    }
    
    public void setId(String id) {
      this.id = id;
    }
    public boolean isActive() {
      return active && ACTIVE_TABLES;
    }
    public boolean isAlternating() {
      return alternating;
    }
    public void setAlternating(boolean alternating) {
      this.alternating = alternating;
    }
    public boolean isShowHeadings() {
      return showHeadings;
    }
    public void setShowHeadings(boolean showHeadings) {
      this.showHeadings = showHeadings;
    }
    public boolean isBorder() {
      return border;
    }
    public void setBorder(boolean border) {
      this.border = border;
    }
    public String getHierarchySeparator() {
      return hierarchySeparator;
    }
    public void setHierarchySeparator(String hierarchySeparator) {
      this.hierarchySeparator = hierarchySeparator;
    }
    public String getLabel() {
      return label;
    }
    public void setLabel(String label) {
      this.label = label;
    }
    
  }


  private String dest;
  private boolean makeTargets;
  private String defPath = "";
  @Getter @Setter private boolean noUseCssClasses = false;

  /**
   * There are circumstances where the table has to present in the absence of a stable supporting infrastructure.
   * and the file paths cannot be guaranteed. For these reasons, you can tell the builder to inline all the graphics
   * (all the styles are inlined anyway, since the table fbuiler has even less control over the styling
   *  
   */
  private boolean inLineGraphics;  
  
  private TableGenerationMode mode;
  private RenderingI18nContext i18n;
  private String uniqueLocalPrefix;
  // whether local (#...) links in cells get the unique prefix too. Only right when they point at
  // anchors this generator made (row anchors). Callers whose links point at anchors they named
  // themselves (e.g. through the RenderingContext) turn this off
  private boolean prefixLocalHrefs = true;
  private boolean treelines = true;

  /** standard 'visually hidden' styling: present for screen readers, not shown */
  public static final String SR_ONLY_STYLE = "position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0";

  public HierarchicalTableGenerator(RenderingI18nContext i18n) {
    super();
    this.i18n = i18n;
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String uniqueLocalPrefix) {
    super();
    this.i18n = i18n;
    this.uniqueLocalPrefix = uniqueLocalPrefix;
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String dest, boolean inlineGraphics) {
    super();
    this.i18n = i18n;
    this.dest = dest;
    this.inLineGraphics = inlineGraphics;
    this.makeTargets = true;
    checkSetup();
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String dest, boolean inlineGraphics, String uniqueLocalPrefix) {
    super();
    this.i18n = i18n;
    this.dest = dest;
    this.inLineGraphics = inlineGraphics;
    this.makeTargets = true;
    this.uniqueLocalPrefix = uniqueLocalPrefix;
    checkSetup();
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String dest, boolean inlineGraphics, boolean makeTargets, String defPath, String uniqueLocalPrefix) {
    super();
    this.i18n = i18n;
    this.dest = dest;
    this.inLineGraphics = inlineGraphics;
    this.makeTargets = makeTargets;
    this.defPath = defPath;
    this.uniqueLocalPrefix = uniqueLocalPrefix;
    checkSetup();
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String dest, boolean inlineGraphics, boolean makeTargets, String uniqueLocalPrefix) {
    super();
    this.i18n = i18n;
    this.dest = dest;
    this.inLineGraphics = inlineGraphics;
    this.makeTargets = makeTargets;
    this.uniqueLocalPrefix = uniqueLocalPrefix;
    checkSetup();
  }

  public HierarchicalTableGenerator(RenderingI18nContext i18n, String dest, boolean inlineGraphics, boolean makeTargets) {
    super();
    this.i18n = i18n;
    this.dest = dest;
    this.inLineGraphics = inlineGraphics;
    this.makeTargets = makeTargets;
    checkSetup();
  }

  private void checkSetup() {
    if (dest == null) {
      throw new Error("what");
    }
  }

  public String getDefPath() {
    return defPath;
  }

  public TableModel initNormalTable(String prefix, boolean isLogical, boolean alternating, String id, boolean isActive, TableGenerationMode mode) throws IOException {
    this.mode = mode;
    
    TableModel model = new TableModel(id, isActive);
    model.setHierarchySeparator(".");
    
    model.setAlternating(alternating);
    if (mode == TableGenerationMode.XML) {
      model.setDocoImg(help16AsData());     
    } else {
      model.setDocoImg(Utilities.pathURL(ManagedWebAccess.makeSecureRef(prefix), "help16.png"));
    }
    model.setDocoRef(Utilities.pathURL("https://build.fhir.org/ig/FHIR/ig-guidance", "readingIgs.html#table-views"));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_NAME), i18n.formatPhrase(RenderingI18nContext.GENERAL_LOGICAL_NAME), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_FLAGS), i18n.formatPhrase(RenderingI18nContext.SD_HEAD_FLAGS_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_CARD), i18n.formatPhrase(RenderingI18nContext.SD_HEAD_CARD_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_TYPE), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_TYPE_DESC), null, 100));
    Title t = new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_DESC_CONST), i18n.formatPhrase(RenderingI18nContext.SD_HEAD_DESC_DESC), null, 0);
    t.setFilter(true);
    t.checkboxes.put(i18n.formatPhrase(RenderingI18nContext.GENERAL_OBLIGATIONS), "obligation");
    t.checkboxes.put(i18n.formatPhrase(RenderingI18nContext.GENERAL_CONSTRAINTS), "constraint");
    t.checkboxes.put(i18n.formatPhrase(RenderingI18nContext.GENERAL_BINDINGS), "binding");
    model.getTitles().add(t);
    if (isLogical) {
      model.getTitles().add(new Title(null, prefix+"structuredefinition.html#logical", "Implemented As", "How this logical data item is implemented in a concrete resource", null, 0));
    }
    return model;
  }


  public TableModel initComparisonTable(String prefix, String id) throws IOException {
    TableModel model = new TableModel(id, true);
    model.setHierarchySeparator(".");
    
    model.setAlternating(true);
    if (mode == TableGenerationMode.XML) {
      model.setDocoImg(help16AsData());    
    } else {
      model.setDocoImg(Utilities.pathURL(ManagedWebAccess.makeSecureRef(prefix), "help16.png"));
    }
    model.setDocoRef(Utilities.pathURL(ManagedWebAccess.makeSecureRef(prefix), "formats.html#table"));    
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_NAME), i18n.formatPhrase(RenderingI18nContext.GENERAL_LOGICAL_NAME), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_FLAGS_L), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_FLAGS_L_DESC), null, 0).setLeftLine(true));//.setStyleHTX("border-left: 1px grey solid"));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_CARD_L), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_CARD_L_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_TYPE_L), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_TYPE_L_DESC), null, 100));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_DESC_L), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_DESC_L_DESC), null, 0).setRightLine(true));//.setStyleHTX("border-right: 1px grey solid"));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_FLAGS_R), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_FLAGS_R_DESC), null, 0).setLeftLine(true));//.setStyleHTX("border-left: 1px grey solid"));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_CARD_R), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_CARD_R_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_TYPE_R), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_TYPE_R_DESC), null, 100));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_DESC_R), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_DESC_R_DESC), null, 0).setRightLine(true));//.setStyleHTX("border-right: 1px grey solid"));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_COMMENTS), i18n.formatPhrase(RenderingI18nContext.SD_COMP_HEAD_COMP_DESC), null, 0));
    return model;
  }



  public TableModel initGridTable(String prefix, String id) {
    TableModel model = new TableModel(id, false);
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_NAME), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_NAME_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_CARD), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_CARD_DESC), null, 0));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.GENERAL_TYPE), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_TYPE_DESC), null, 100));
    model.getTitles().add(new Title(null, model.getDocoRef(), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_DESC), i18n.formatPhrase(RenderingI18nContext.SD_GRID_HEAD_DESC_DESC), null, 0));
    
    return model;
  }


  public String treeFilterJS(String mid, Map<String, String> checkboxes) {
    String js= "  // "+uuid+"\n";
    
    for (String s : Utilities.sorted(checkboxes.keySet())) {
      String id = "cb"+mid+"-"+checkboxes.get(s);
      js += "document.getElementById("+jsString(id)+").checked = 'false' != localStorage.getItem("+jsString("ht-table-states-"+checkboxes.get(s))+");\n";
      js += "filterDesc(document.getElementById("+jsString(mid)+"), "+jsString(checkboxes.get(s))+", document.getElementById("+jsString(id)+").checked, document.getElementById("+jsString("pp"+mid)+"));\n";
    }

    return js;
  }

  public XhtmlNode generate(TableModel model, String imagePath, boolean border, Set<String> outputTracker) throws IOException, FHIRException  {
    checkModel(model);
    boolean script = false;
    Map<String, String> checkboxes = null;
    for (Title t : model.getTitles()) {
      script = script || t.isFilter() || t.getCheckboxes().size() > 0;
      if (t.getCheckboxes().size() > 0) {
        checkboxes  = t.getCheckboxes();
      }
    }
    XhtmlNode table = new XhtmlNode(NodeType.Element, "table").setAttribute("border", border ? "1" : "0").setAttribute("cellspacing", "0").setAttribute("cellpadding", "0");
    if (model.active) {
      table.setAttribute("fhir", "generated-heirarchy"); // deprecated - will be removed once everyone has dealt with the change
      table.setAttribute("data-fhir", "generated-heirarchy");
    }
    if (model.isActive()) {      
      table.setAttribute("id", model.getId());
    }
    if (!Utilities.noString(model.getLabel()) && model.isActive()) {
      table.setAttribute("aria-label", model.getLabel());
    }
    if (model.isBorder()) {
      if (!noUseCssClasses) {
        table.clss("xhtTableBorder2");
      } else {
        table.style("border: 2px black solid; font-size: 11px; font-family: verdana; vertical-align: top;");
      }
    } else {
      if (!noUseCssClasses) {
        table.clss("xhtTableBorder" + (border ? "1" : "0"));
      } else {
        table.style("border: " + (border ? "1" : "0") + "px #F0F0F0 solid; font-size: 11px; font-family: verdana; vertical-align: top;");
      }
    }
    if (model.isShowHeadings()) {
      XhtmlNode tr = table.addTag("tr");
      if (model.active) {
        tr.setAttribute("fhir", "generated-heirarchy"); // deprecated - will be removed once everyone has dealt with the change
        tr.setAttribute("data-fhir", "generated-heirarchy");
      }
      if (!noUseCssClasses) {
        tr.clss("xhtRowBorder" + (border ? "2" : "1"));
      } else {
        tr.style("border: " + Integer.toString(1 + (border ? 1 : 0)) + "px #F0F0F0 solid; font-size: 11px; font-family: verdana; vertical-align: top");
      }
      XhtmlNode tc = null;
      for (Title t : model.getTitles()) {
        tc = renderCell(tr, t, "th", null, null, null, false, null, "white", 0, imagePath, border, outputTracker, model, null, true, model.active && t.isFilter(), model.getId(), t.getCheckboxes(), null);
        tc.setAttribute("scope", "col");
        if (makeTargets && !Utilities.noString(t.getAnchor())) {
          tc.addTag("a").setAttribute("name", nmTokenize(t.getAnchor())).addText(" ");
        }
        if (t.width != 0)
          tc.style("width: "+Integer.toString(t.width)+"px");
      }
      if (tc != null && model.getDocoRef() != null) {
        XhtmlNode a = tc.addTag("span").style("float: right").addTag("a").setAttribute("title", "Legend for this format").setAttribute("href", model.getDocoRef());
        if (mode == TableGenerationMode.XHTML) {
          a.setAttribute("no-external", "true"); // deprecated - will be removed once everyone has dealt with the change
          a.setAttribute("data-no-external", "true");
        }
        XhtmlNode img = a.addTag("img");
        img.setAttribute("alt", "doco").style("background-color: inherit").setAttribute("src", model.getDocoImg());
        if (model.isActive()) {
          scriptHook(img, "onLoad", "fhirTableInit(this)", "table-init", "true"); // fhir-publisher-scripts.js calls fhirTableInit for it
        }
      }
    }
    if (!model.isShowHeadings()) {
      // no visible header row, but screen readers still need the column headers: emit them visually hidden.
      // The text is positioned off-layout and the cells have no padding or border, so the row collapses to nothing
      XhtmlNode tr = table.addTag("tr");
      for (Title t : model.getTitles()) {
        XhtmlNode th = tr.addTag("th");
        th.setAttribute("scope", "col");
        th.style("padding: 0; border: 0; height: 0; line-height: 0");
        th.span().attribute("class", "sr-only").style(SR_ONLY_STYLE).tx(plainText(t));
      }
    }
    Counter counter = new Counter();
    for (Row r : model.getRows()) {
      renderRow(table, r, 0, new ArrayList<Integer>(), imagePath, border, outputTracker, counter, model, new ArrayList<String>());
    }
    if (model.getDocoRef() != null) {
      XhtmlNode tr = table.addTag("tr");
      if (model.active) {
        tr.setAttribute("fhir", "generated-heirarchy"); // deprecated - will be removed once everyone has dealt with the change
        tr.setAttribute("data-fhir", "generated-heirarchy");
      }
      XhtmlNode tc = tr.addTag("td");
      tc.setAttribute("class", "hierarchy");
      tc.setAttribute("colspan", Integer.toString(model.getTitles().size()));
      tc.addTag("br");
      XhtmlNode a = tc.addTag("a").setAttribute("title", i18n.formatPhrase(RenderingI18nContext.SD_LEGEND)).setAttribute("href", model.getDocoRef());
      if (model.getDocoImg() != null)
        a.addTag("img").setAttribute("alt", "doco").style("background-color: inherit").setAttribute("src", model.getDocoImg());
      a.addText(" "+i18n.formatPhrase(RenderingI18nContext.SD_DOCO));
    }
    if (model.active && script) {
      if (NO_INLINE_SCRIPTS) {
        table.setAttribute("data-fhir-ht-table", model.getId());
        table.setAttribute("data-fhir-ht-filters", String.join(" ", Utilities.sorted(checkboxes.values())));
      } else {
        table.addTag("script").setAttribute("type", "text/javascript").tx(treeFilterJS(model.getId(), checkboxes));
      }
    }
    if (model.active && !model.getColumnToggles().isEmpty()) {
      return addColumnToggles(model, table);
    }
    return table;
  }

  /**
   * A horizontal list of checkboxes above the table, one for each column that can be shown or hidden. All columns
   * are shown by default; the state of each checkbox is kept in local storage (ht-col-[key]) so that it is shared 
   * across all the tables on the site, and the checkboxes for the same key on the same page are kept in sync
   */
  private XhtmlNode addColumnToggles(TableModel model, XhtmlNode table) {
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode fs = div.addTag("fieldset");
    fs.setAttribute("id", "ct"+model.getId());
    if (NO_INLINE_SCRIPTS) {
      fs.setAttribute("data-fhir-ht-col-toggles", "true");
    }
    fs.style("border: none; padding: 0; margin: 0 0 4px 0; font-size: 11px; font-family: verdana");
    XhtmlNode lg = fs.addTag("legend");
    lg.style("float: left; padding: 0 6px 0 0; font-weight: bold");
    lg.tx(model.getColumnToggleLabel() == null ? i18n.formatPhrase(RenderingI18nContext.GENERAL_SHOW) : model.getColumnToggleLabel());
    for (ColumnToggle ct : model.getColumnToggles()) {
      XhtmlNode lbl = fs.addTag("label");
      lbl.style("margin-right: 12px; white-space: nowrap");
      XhtmlNode input = lbl.addTag("input");
      input.setAttribute("type", "checkbox");
      input.setAttribute("checked", "checked");
      input.setAttribute("data-col-toggle", ct.getKey());
      scriptHook(input, "onClick", "htColToggle(this)", "action", "ht-col-toggle");
      lbl.tx(" "+ct.getLabel());
    }
    div.addChildNode(table);
    if (!NO_INLINE_SCRIPTS) {
      div.addTag("script").setAttribute("type", "text/javascript").tx(columnToggleJS(model.getId()));
    }
    return div;
  }

  private String columnToggleJS(String mid) {
    StringBuilder b = new StringBuilder();
    b.append("  // "+uuid+"\n");
    b.append("if (typeof htColToggle === 'undefined') {\n");
    b.append("  window.htColApply = function(k, show) {\n");
    b.append("    document.querySelectorAll('[data-col=\"'+k+'\"]').forEach(function(c) { c.style.display = show ? '' : 'none'; });\n");
    b.append("    document.querySelectorAll('input[data-col-toggle=\"'+k+'\"]').forEach(function(c) { c.checked = show; });\n");
    b.append("  };\n");
    b.append("  window.htColToggle = function(cb) {\n");
    b.append("    var k = cb.getAttribute('data-col-toggle');\n");
    b.append("    try { if (cb.checked) { localStorage.removeItem('ht-col-'+k); } else { localStorage.setItem('ht-col-'+k, 'false'); } } catch (e) { }\n");
    b.append("    htColApply(k, cb.checked);\n");
    b.append("  };\n");
    b.append("}\n");
    b.append("document.querySelectorAll("+jsString("#ct"+mid+" input[data-col-toggle]")+").forEach(function(cb) {\n");
    b.append("  var k = cb.getAttribute('data-col-toggle');\n");
    b.append("  var s = null;\n");
    b.append("  try { s = localStorage.getItem('ht-col-'+k); } catch (e) { }\n");
    b.append("  if (s === 'false') { htColApply(k, false); }\n");
    b.append("});\n");
    return b.toString();
  }


  private void renderRow(XhtmlNode table, Row r, int indent, List<Integer> indents, String imagePath, boolean border, Set<String> outputTracker, Counter counter, TableModel model, List<String> path) throws IOException  {
    if (!r.partnerRow) {
      counter.row();
    }
    XhtmlNode tr = table.addTag("tr");
    if (model.active) {
      tr.setAttribute("fhir", "generated-heirarchy"); // deprecated - will be removed once everyone has dealt with the change
      tr.setAttribute("data-fhir", "generated-heirarchy");
    }
    
    String color = "white";
    String colorClass = "xhtRowEven";
    boolean useColor = false;
    if (r.getColor() != null) {
      color = r.getColor();
      useColor = true;
    } else if (model.isAlternating()  && counter.isOdd()) {
      color = BACKGROUND_ALT_COLOR;
      colorClass = "xhtRowOdd";
    }
    
    String lineStyle = r.isTopLineSilver() ? "; border-top: 1px solid silver" : "";

    if (!noUseCssClasses) {
      tr.clssList((border ? "xhtRowBorder1" : "xhtRowBorder0"), colorClass, r.isTopLineSilver() ? "xhtRowTopSilver " : null, r.isTransparent() ? "xhtRowGreyedOut" : null);
      if (useColor) {
        tr.style("background-color: " + color);
      }
    } else {
      tr.style("border: " + (border ? "1" : "0") + "px #F0F0F0 solid; padding:0px; vertical-align: top; background-color: " + color + (r.isTransparent() ? "; opacity: " + STANDARD_OPACITY : "") + lineStyle);
    }
    if (model.isActive()) {
      tr.setAttribute("id", r.getId());
    }
    // screen readers: the first cell is the row header, and (where the table has a notion of path)
    // it carries the ancestor path, since the tree lines that show the hierarchy are decorative
    String srPrefix = model.getHierarchySeparator() != null && !path.isEmpty() ? String.join(model.getHierarchySeparator(), path) + model.getHierarchySeparator() : null;
    boolean first = true;
    for (Cell t : r.getCells()) {
      XhtmlNode tc = renderCell(tr, t, "td", first ? r.getIcon() : null, first ? r.getHint() : null, first ? indents : null, !r.getSubRows().isEmpty(), first ? r.getAnchor() : null, color, r.getLineColor(), imagePath, border, outputTracker, model, r, first, false, model.getId(), null, first ? srPrefix : null);
      if (model.active && first) {
        tc.setAttribute("role", "rowheader");
      }
      first = false;
    }
    table.addText("\r\n");
    
    List<String> childPath = path;
    if (model.getHierarchySeparator() != null) {
      String name = r.getCells().isEmpty() ? null : plainText(r.getCells().get(0));
      if (!Utilities.noString(name)) {
        childPath = new ArrayList<>(path);
        childPath.add(name);
      }
    }
    for (int i = 0; i < r.getSubRows().size(); i++) {
      Row c = r.getSubRows().get(i);
      List<Integer> ind = new ArrayList<Integer>();
      ind.addAll(indents);
      if (i == r.getSubRows().size() - 1) {
        ind.add(r.getLineColor()*2);
      } else {
        ind.add(r.getLineColor()*2+1);
      }
      renderRow(table, c, indent+1, ind, imagePath, border, outputTracker, counter, model, childPath);
    }
  }

  private String plainText(Cell c) {
    StringBuilder b = new StringBuilder();
    for (Piece p : c.getPieces()) {
      if (p.getText() != null && !p.symbol) {
        b.append(p.getText());
      }
    }
    return b.toString().trim();
  }


  private XhtmlNode renderCell(XhtmlNode tr, Cell c, String name, String icon, String hint, List<Integer> indents, boolean hasChildren, String anchor, String color, int lineColor, String imagePath, boolean border, Set<String> outputTracker, TableModel table, Row row, boolean suppressExternals, boolean filter, String mid, Map<String, String> checkboxes, String srPrefix) throws IOException  {
    XhtmlNode tc = tr.addTag(name);
    tc.setAttribute("class", "hierarchy");
    if (c.span > 1) {
      tc.colspan(Integer.toString(c.span));
    }
    if (c.attributes != null) {
      for (String n : Utilities.sorted(c.attributes.keySet())) {
        tc.setAttribute(n, c.attributes.get(n));
      }
    }
    if (c.getId() != null) {
      tc.setAttribute("id", c.getId());
    }    
    String lineStyle = row != null && row.isTopLineSilver() ? "padding-top: 3px; padding-bottom: 3px" : null;
    String lineClass = row != null && row.isTopLineSilver() ? "xhtRowTopSilver" : null;

    XhtmlNode itc = tc;
    XhtmlNode itr = null;
    if (c.innerTable) {
      itr = tc.table("none", true).tr();
      itc = itr.td();
    }

    if (indents != null) {
      itc.addTag("img").setAttribute("src", srcFor(imagePath, "tbl_spacer.png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
      Set<String> styles = new HashSet<>();
      // the hierarchy column doesn't wrap (the tree lines are a background image); the other columns do
      if (!noUseCssClasses) {
        tc.clssList(border ? "xhtCellBorder1" : "xhtCellBorder0",
          "xhtCellNoWrap",
          lineClass,
          c.backgroundColor == null ? null : c.backgroundColor.toCode(),
          c.leftLine ? "xhtCellLeftLine" : null,
          c.rightLine ? "xhtCellRightLine" : null);
      } else {
        styles.add("vertical-align: top");
        styles.add("border: "+(border ? "1" : "0")+"px #F0F0F0 solid");
        // one padding declaration: styles are sorted, so a separate padding-top would land before the shorthand and be lost
        styles.add(lineStyle != null ? "padding: 3px 4px 3px 4px" : "padding: 0px 4px 0px 4px");
        styles.add("text-align : var(--ig-left,left)");
        styles.add("white-space: nowrap");
        if (c.backgroundColor != null) {
          styles.add("background-color: "+c.backgroundColor.toColor());
        } else {
          styles.add("background-color: "+color);
        }
        if (c.leftLine) {
          styles.add("border-left: 1px grey solid");
        }
        if (c.rightLine) {
          styles.add("border-right: 1px grey solid");
        }
      }
      styles.add(treelines ? "background-image: url("+imagePath+checkExists(indents, hasChildren, lineColor, outputTracker)+")" : null);
      if (c.minWidth != null) {
        styles.add("min-width: "+c.minWidth);
      }
      tc.style(joinStyles(styles));
      for (int i = 0; i < indents.size()-1; i++) {
        switch (indents.get(i)) {
          case NEW_REGULAR:
          case NEW_SLICER:
          case NEW_SLICE:
            itc.addTag("img").setAttribute("src", srcFor(imagePath, "tbl_blank.png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
            break;
          case CONTINUE_REGULAR:
            itc.addTag("img").setAttribute("src", srcFor(imagePath, "tbl_vline.png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
            break;
          case CONTINUE_SLICER:
            itc.addTag("img").setAttribute("src", srcFor(imagePath, "tbl_vline_slicer.png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
            break;
          case CONTINUE_SLICE:
            itc.addTag("img").setAttribute("src", srcFor(imagePath, "tbl_vline_slice.png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
            break;
          default:
            throw new Error("Unrecognized indent level: " + indents.get(i));
        }
      }
      if (!indents.isEmpty()) {
        String sfx = table.isActive() && hasChildren ? "-open" : "";
        XhtmlNode img = itc.addTag("img");
        switch (indents.get(indents.size()-1)) {
        case NEW_REGULAR:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin_end"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        case NEW_SLICER:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin_end_slicer"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        case NEW_SLICE:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin_end_slice"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        case CONTINUE_REGULAR:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        case CONTINUE_SLICER:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin_slicer"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        case CONTINUE_SLICE:
          img.setAttribute("src", srcFor(imagePath, "tbl_vjoin_slice"+sfx+".png")).style("background-color: inherit").setAttribute("class", "hierarchy").setAttribute("alt", "");
          break;
        default:
          throw new Error("Unrecognized indent level: " + indents.get(indents.size()-1));
        }
        if (table.isActive() && hasChildren) {
          scriptHook(img, "onClick", "tableRowAction(this)", "action", "ht-row");
        }
      }
    }
    else {

      Set<String> styles = new HashSet<>();
      if (!noUseCssClasses) {
        tc.clssList(border ? "xhtCellBorder1" : "xhtCellBorder0",
          lineClass,
          c.backgroundColor == null ? null : c.backgroundColor.toCode(),
          c.leftLine ? "xhtCellLeftLine" : null,
          c.rightLine ? "xhtCellRightLine" : null);
      } else {
        styles.add("vertical-align: top");
        styles.add("border: "+(border ? "1" : "0")+"px #F0F0F0 solid");
        // one padding declaration: styles are sorted, so a separate padding-top would land before the shorthand and be lost
        styles.add(lineStyle != null ? "padding: 3px 4px 3px 4px" : "padding: 0px 4px 0px 4px");
        styles.add("text-align : var(--ig-left,left)");
        if (c.backgroundColor != null) {
          styles.add("background-color: "+c.backgroundColor.toColor());
        } else {
          styles.add("background-color: "+color);
        }
        if (c.leftLine) {
          styles.add("border-left: 1px grey solid");
        }
        if (c.rightLine) {
          styles.add("border-right: 1px grey solid");
        }
      }
      if (c.minWidth != null) {
        styles.add("min-width: "+c.minWidth);
      }
      tc.style(joinStyles(styles));
    }
    if (c.innerTable) {
      itc = itr.td();
    }
    if (!Utilities.noString(icon)) {
      // decorative for screen readers: the type column says the same thing
      XhtmlNode img = itc.addTag("img").setAttribute("alt", "").setAttribute("src", srcFor(imagePath, icon)).setAttribute("class", "hierarchy").style("background-color: "+color+"; background-color: inherit");
      if (hint != null)
        img.setAttribute("title", hint);
      itc.addText(" ");
    }
    if (srPrefix != null) {
      itc.span().attribute("class", "sr-only").style(SR_ONLY_STYLE).tx(srPrefix);
    }
    for (Piece p : c.pieces) {
      if (!Utilities.noString(p.getTag())) {
        XhtmlNode tag = itc.addTag(p.getTag());
        applyPieceAttributes(tag, p);
        addStyle(tag, p);
        if (p.hasChildren()) {
          tag.addChildNodes(p.getChildren());
        }
      } else if (!Utilities.noString(p.getReference())) {
        XhtmlNode a = addStyle(itc.addTag("a"), p);
        applyPieceAttributes(a, p);
        a.setAttribute("href", prefixLocalHrefs ? prefixLocalHref(p.getReference()) : p.getReference());
        if (mode == TableGenerationMode.XHTML && suppressExternals) {
          a.setAttribute("no-external", "true"); // deprecated - will be removed once everyone has dealt with the change
          a.setAttribute("data-no-external", "true");
        }
        if (!Utilities.noString(p.getHint()) && p.symbol && table.active) {
          a.setAttribute("aria-label", p.getHint());
        }
        if (p.getText() != null) {
          a.addText(p.getText());
        } else {
          a.addChildren(p.getChildren());
        }
        if (p.getTagImg() != null) {
          a.tx(" ");
          a.img(p.getTagImg(), null);
        }
        
        if (p.hasChildren()) {
          itc.addChildNodes(p.getChildren());
        }
      } else { 
        if (!Utilities.noString(p.getHint()) || p.hasAttributes()) {
          XhtmlNode s = addStyle(itc.addTag("span"), p);
          applyPieceAttributes(s, p);
          s.addText(p.getText());
          if (p.symbol && !Utilities.noString(p.getHint())) {
            if (table.active) {
              s.setAttribute("aria-hidden", "true");
            }
            itc.span().attribute("class", "sr-only").style(SR_ONLY_STYLE).tx(" "+p.getHint()+(p.getHint().endsWith(".") ? " " : ". "));
          }
        } else if (p.getStyle() != null || p.classList != null) {
          XhtmlNode s = addStyle(itc.addTag("span"), p);
          applyPieceAttributes(s, p);
          s.addText(p.getText());
        } else {
          itc.addText(p.getText());
        }
        if (p.hasChildren()) {
          itc.addChildNodes(p.getChildren());
        }
        if (p.getTagImg() != null) {
          itc.tx(" ");
          itc.img(p.getTagImg(), null);
        }
      }
    }
    if (makeTargets && !Utilities.noString(anchor)) {
      tc.addTag("a").setAttribute("name", prefixAnchor(nmTokenize(anchor))).addText(" ");
    }
    if (filter) {
      itc.nbsp();itc.nbsp();itc.nbsp();itc.nbsp();
      XhtmlNode span = itc.span();
      span.style("font-weight: normal");
      span.tx("Filter: ");
      XhtmlNode input = span.input("filter",  "filter","text", null, 10);
      input.style("border: 1px #F0F0F0 solid; background-color: rgb(254, 254, 231);");
      input.setAttribute("aria-label", "Filter");
      scriptHook(input, "onInput", "filterTree(document.getElementById("+jsString(mid)+"), event.target.value)", "action", "ht-filter", "table", mid);
      if (checkboxes != null) {
        span.tx(" ");
        // a real button, so the filter panel can be opened from the keyboard (Tab to it, Enter or Space);
        // styled so it looks exactly like the bare icon it replaces. showPanel is given the button to position
        // the panel against. No aria-expanded: the template's script doesn't maintain it, and a stale value is worse than none
        XhtmlNode btn = span.addTag("button");
        btn.setAttribute("type", "button");
        btn.setAttribute("aria-label", "Filters");
        btn.setAttribute("title", "Filters");
        btn.setAttribute("aria-controls", "pp"+mid);
        btn.style("background: none; border: 0; padding: 0; margin: 0; cursor: pointer");
        scriptHook(btn, "onClick", "showPanel(this, document.getElementById("+jsString(mid)+"), document.getElementById("+jsString("pp"+mid)+"))", "action", "ht-filter-panel", "table", mid);
        btn.img("tree-filter.png", ""); // decorative: the button carries the name
        XhtmlNode popupPanel = span.div();
        popupPanel.attribute("id", "pp"+mid);
        popupPanel.style("display: none; position: fixed; opacity : 1.0; background-color: rgb(254, 254, 231); border: 1px solid #ccc; padding: 10px; "+
            "boxShadow: 0 2px 5px rgba(0,0,0,0.2); zIndex: 1000; borderRadius: 4px");
        for (String s : Utilities.sorted(checkboxes.keySet())) {
          String v = checkboxes.get(s);
          XhtmlNode lbl = popupPanel.addTag("label");
          lbl.tx(s);
          lbl.tx(" ");
          input = lbl.input(v, v, "checkbox", null, 1);
          input.setAttribute("id", "cb"+mid+"-"+checkboxes.get(s));
          input.setAttribute("checked", "true");
          scriptHook(input, "onClick", "filterDesc(document.getElementById("+jsString(mid)+"), "+jsString(v)+",event.target.checked, document.getElementById("+jsString("pp"+mid)+"))",
              "action", "ht-filter-desc", "table", mid, "value", v);
          popupPanel.br();
        }
      }
    }
    return tc;
  }

  private static String joinStyles(Set<String> styles) {
    return CommaSeparatedStringBuilder.join("; ", Utilities.sorted(styles));
  }


  /**
   * this is used to generate a simplified form while reusing all the massive amount of code that goes into the generation of the table
   *
   * no heirarchy, no headings, no border
   */
  public XhtmlNode generateAttributeTable(TableModel model, String imagePath, boolean border, Set<String> outputTracker) throws IOException, FHIRException  {
    checkModel(model);
    boolean script = false;
    XhtmlNode table = new XhtmlNode(NodeType.Element, "table").setAttribute("border", (border ? "1" : "0")).setAttribute("cellspacing", "0").setAttribute("cellpadding", "0");
    Counter counter = new Counter();
    for (Row r : model.getRows().get(0).getSubRows()) {
      renderAttributeRow(table, r, 0, imagePath, border, outputTracker, counter, model);
    }
    return table;
  }


  private void renderAttributeRow(XhtmlNode table, Row r, int indent, String imagePath, boolean border, Set<String> outputTracker, Counter counter, TableModel model) throws IOException  {
    if (!r.partnerRow) {
      counter.row();
    }
    XhtmlNode tr = table.addTag("tr");
    String color = "white";
    String colorClass = "xhtRowEven";
    boolean useColor = false;
    if (r.getColor() != null) {
      color = r.getColor();
      useColor= true;
    } else if (model.isAlternating()  && counter.isOdd()) {
      color = BACKGROUND_ALT_COLOR;
      colorClass = "xhtRowOdd";
    }

    if (!noUseCssClasses) {
      tr.clssList((border ? "xhtRowBorder1" : "xhtRowBorder0"), colorClass, r.isTopLineSilver() ? "xhtRowTopSilver " : null, r.isTransparent() ? "xhtRowGreyedOut" : null);
      if (useColor) {
        tr.style("background-color: " + color);
      }
    } else {
      String lineStyle = r.isTopLineSilver() ? "; border-top: 1px solid silver" : "";
      tr.style("border: " + (border ? "1" : "0") + "px #F0F0F0 solid; padding:0px; vertical-align: top; background-color: " + color + (r.isTransparent() ? "; opacity: " + STANDARD_OPACITY : "") + lineStyle);
    }
    boolean first = true;
    for (Cell t : r.getCells()) {
      renderCell(tr, t, "td", first ? r.getIcon() : null, first ? r.getHint() : null, null, !r.getSubRows().isEmpty(), first ? r.getAnchor() : null, color, r.getLineColor(), imagePath, border, outputTracker, model, r, first, false, model.getId(), null, null);
      first = false;
    }
    table.addText("\r\n");
  }



  /**
   * Copies a piece's classes, attributes and hint (as title) onto the node it renders to.
   * A "class" in the piece's attributes is merged with its classList, not overwritten by it (or vice versa).
   */
  // StringUtils.split splits on whitespace without a regex; the check is textual and can't tell it from String.split
  @SuppressWarnings("checkstyle:stringImplicitPatternUsage")
  private void applyPieceAttributes(XhtmlNode node, Piece p) {
    Set<String> classes = new LinkedHashSet<>();
    if (p.classList != null) {
      classes.addAll(p.classList);
    }
    if (p.attributes != null) {
      for (Map.Entry<String, String> e : p.attributes.entrySet()) {
        if ("class".equals(e.getKey())) {
          if (e.getValue() != null) {
            classes.addAll(Arrays.asList(StringUtils.split(e.getValue())));
          }
        } else {
          node.setAttribute(e.getKey(), e.getValue());
        }
      }
    }
    if (!classes.isEmpty()) {
      node.setAttribute("class", CommaSeparatedStringBuilder.join(" ", classes));
    }
    if (!Utilities.noString(p.getHint())) {
      node.setAttribute("title", p.getHint());
    }
  }

  private XhtmlNode addStyle(XhtmlNode node, Piece p) {
    if (p.getStyle() != null)
      node.style(p.getStyle());
    return node;
  }

  private String nmTokenize(String anchor) {
    return anchor.replace("[", "_").replace("]", "_");
  }
  
  private String srcFor(String corePrefix, String filename) throws IOException {
    if (!treelines && filename.startsWith("tbl")) {
      if (filename.contains("-open")) {
        filename = "tbl-open.png";
      } else if (filename.contains("-closed")) {
        filename = "tbl-closed.png";
      } else {
        filename = "tbl_blank.png";
      }
    }
    if (inLineGraphics) {
      if (files.containsKey(filename))
        return files.get(filename);
      StringBuilder b = new StringBuilder();
      b.append("data:image/png;base64,");
      byte[] bytes;
      File file = ManagedFileAccess.file(Utilities.path(dest, filename));
      if (!file.exists()) // because sometime this is called real early before the files exist. it will be built again later because of this
        bytes = new byte[0]; 
      else
        bytes = FileUtils.readFileToByteArray(file);
      b.append(new String(Base64.encodeBase64(bytes)));
      //      files.put(filename, b.toString());
      return b.toString();
    } else {
      return Utilities.pathURL(corePrefix, filename);
    }
  }

  public static String help16AsData() throws IOException {
    ClassLoader classLoader = HierarchicalTableGenerator.class.getClassLoader();
    InputStream help = classLoader.getResourceAsStream("help16.png");
    StringBuilder b = new StringBuilder();
    b.append("data:image/png;base64,");
    byte[] bytes = FileUtilities.streamToBytes(help);
    b.append(new String(Base64.encodeBase64(bytes)));
    return b.toString();
  }
  
  private void checkModel(TableModel model) throws FHIRException  {
    check(!model.getTitles().isEmpty(), "Must have titles");
    int tc = 0;
    for (Cell c : model.getTitles()) {
      check(c);
      tc = tc + c.span;
    }
    int i = 0;
    for (Row r : model.getRows()) { 
      check(r, "rows", tc, "", i, model.getRows().size());
      i++;
    }
  }


  private void check(Cell c) throws FHIRException  {  
    boolean hasText = false;
    for (Piece p : c.pieces)
      if (!Utilities.noString(p.getText()))
        hasText = true;
    check(hasText, "Title cells must have text");    
  }


  private void check(Row r, String string, int size, String path, int index, int total) throws FHIRException  {
    String id = Integer.toString(index)+".";
    if (total <= 26) {
      char c = (char) ('a'+index);
      id = Character.toString(c);
    }
    path = path + id;
    // the row id is hierarchical on purpose: fhir-table-scripts.js finds a row's descendants with
    // row.id.startsWith(parent.id) to expand/collapse the tree, so it can't just be the element
    // path. But several of these tables appear on one page, so it has to carry the generator's
    // unique prefix as well, or every table on the page issues the same ids (a, aa, ab, ...)
    r.setId(prefixAnchor(path));
    int tc = 0;
    for (Cell c : r.getCells()) {
      tc = tc + c.span;
    }
    if (tc != size) {
      check(tc == size, "All rows must have the same number of columns as the titles  ("+Integer.toString(size)+") but row "+path+" doesn't - it has "+tc+" ("+(r.getCells().size() > 0 ? "??" : r.text())+"): "+r.getCells());      
    }
    int i = 0;
    for (Row c : r.getSubRows()) {
      check(c, "rows", size, path, i, r.getSubRows().size());
      i++;
    }
  }


  private String checkExists(List<Integer> indents, boolean hasChildren, int lineColor, Set<String> outputTracker) throws IOException  {
    String filename = makeName(indents);
    
    StringBuilder b = new StringBuilder();
    if (inLineGraphics) {
      if (files.containsKey(filename))
        return files.get(filename);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      genImage(indents, hasChildren, lineColor, bytes);
      b.append("data:image/png;base64,");
      byte[] encodeBase64 = Base64.encodeBase64(bytes.toByteArray());
      b.append(new String(encodeBase64));
      files.put(filename, b.toString());
      return b.toString();
    } else if (treelines) {
      b.append("tbl_bck");
      for (Integer i : indents)
        b.append(Integer.toString(i));
      int indent = lineColor*2 + (hasChildren?1:0);
      b.append(Integer.toString(indent));
      b.append(".png");
      String file = Utilities.path(dest, b.toString());
      if (!ManagedFileAccess.file(file).exists()) {
        File newFile = ManagedFileAccess.file(file);
        if (newFile.getParentFile() == null) {
          throw new Error("No source directory provided. ("+file+")");
        } else {
          newFile.getParentFile().mkdirs();
        }
        newFile.createNewFile();
        FileOutputStream stream = ManagedFileAccess.outStream(file);
        try {
          genImage(indents, hasChildren, lineColor, stream);
          if (outputTracker!=null)
            outputTracker.add(file);
        } finally {
          stream.close();
        }
      }
      return b.toString();
    } else {
      return "tbl_bck0.png";
    }
  }


  private void genImage(List<Integer> indents, boolean hasChildren, int lineColor, OutputStream stream) throws IOException {
    BufferedImage bi = new BufferedImage(800, 2, BufferedImage.TYPE_INT_ARGB);
    // i have no idea why this works to make these pixels transparent. It defies logic. 
    // But this combination of INT_ARGB and filling with grey magically worked when nothing else did. So it stays as is.
    Color grey = new Color(99,99,99,0); 
    for (int i = 0; i < 800; i++) {
      bi.setRGB(i, 0, grey.getRGB());
      bi.setRGB(i, 1, grey.getRGB());
    }
    Color black = new Color(0, 0, 0);
    Color green = new Color(14,209,69);
    Color gold = new Color(212,168,21);
    for (int i = 0; i < indents.size(); i++) {
      int indent = indents.get(i).intValue();
      if (indent == CONTINUE_REGULAR)
        bi.setRGB(12+(i*16), 0, black.getRGB());
      else if (indent == CONTINUE_SLICER)
        bi.setRGB(12+(i*16), 0, green.getRGB());
      else if (indent == CONTINUE_SLICE)
        bi.setRGB(12+(i*16), 0, gold.getRGB());
    }
    if (hasChildren) {
      if (lineColor==0)
        bi.setRGB(12+(indents.size()*16), 0, black.getRGB());
      else if (lineColor==1)
        bi.setRGB(12+(indents.size()*16), 0, green.getRGB());
      else if (lineColor==2)
        bi.setRGB(12+(indents.size()*16), 0, gold.getRGB());
    }
    ImageIO.write(bi, "PNG", stream);
  }

  private String makeName(List<Integer> indents) {
    StringBuilder b = new StringBuilder();
    b.append("indents:");
    for (Integer i : indents)
      b.append(Integer.toString(i));
    return b.toString();
  }

  private void check(boolean check, String message) throws FHIRException  {
    if (!check)
      throw new FHIRException(message);
  }

  public void emptyRow(TableModel model, int cellCount) {
    Row r = new Row();
    model.rows.add(r);
    for (int i = 0; i < cellCount; i++) {
      r.getCells().add(new Cell());
    }
  }
  

  public String getUniqueLocalPrefix() {
    return uniqueLocalPrefix;
  }

  public void setUniqueLocalPrefix(String uniqueLocalPrefix) {
    if (Utilities.noString(uniqueLocalPrefix)) {
      throw new Error("what?");
    }
    this.uniqueLocalPrefix = uniqueLocalPrefix;
  }

  public String prefixAnchor(String anchor) {
    return Utilities.noString(uniqueLocalPrefix) ? anchor : uniqueLocalPrefix+"-" + anchor;
  }

  public String prefixLocalHref(String url) {
    if (url == null || Utilities.noString(uniqueLocalPrefix) || !url.startsWith("#")) {
      return url;
    }
    return "#"+uniqueLocalPrefix+"-"+url.substring(1);
  }

  public boolean isPrefixLocalHrefs() {
    return prefixLocalHrefs;
  }

  public void setPrefixLocalHrefs(boolean prefixLocalHrefs) {
    this.prefixLocalHrefs = prefixLocalHrefs;
  }

  public boolean isTreelines() {
    return treelines;
  }

  public void setTreelines(boolean treelines) {
    this.treelines = treelines;
  }

  public static void forTesting() {
    uuid = "d5a880ec-5909-47f0-8053-be62dc5dc2b0";
  }
  
}