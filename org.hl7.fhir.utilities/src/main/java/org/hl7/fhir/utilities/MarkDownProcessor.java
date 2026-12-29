package org.hl7.fhir.utilities;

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



import com.github.rjeschke.txtmark.Configuration;
import com.github.rjeschke.txtmark.Processor;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.SourceSpan;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.DefaultUrlSanitizer;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.UrlSanitizer;
import org.commonmark.renderer.text.TextContentRenderer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MarkDownProcessor {

  public enum Dialect {DARING_FIREBALL, COMMON_MARK};
  
  private Dialect dialect;
  
  
  public MarkDownProcessor(Dialect dialect) {
    super();
    this.dialect = dialect;
  }


  public String process(String source, String context) {
    if (source == null) {
      return null;
    }
    if ("".equals(source)) {
      return "";
    }
    switch (dialect) {
    case DARING_FIREBALL : 
      return Processor.process(source, Configuration.builder().enableSafeMode().enablePanicMode().build()); 
    case COMMON_MARK : return processCommonMark(preProcess(source)); 
    default: throw new Error("Unknown Markdown Dialect: "+dialect.toString()+" at "+context); 
    }
  }

  /**
   * Returns true if this is intended to be processed as markdown
   * 
   * this is guess, based on textual analysis of the content. 
   * 
   * Uses of this routine:
   *   In general, the main use of this is to decide to escape the string so erroneous markdown processing doesn't munge characters
   *   If it's a plain string, and it's being put into something that's markdown, then you should escape the content
   *   If it's markdown, but you're not sure whether to process it as markdown
   *   
   * The underlying problem is that markdown processing plain strings is problematic because some technical characters might 
   * get lost. So it's good to escape them... but if it's meant to be markdown, then it'll get trashed. 
   * 
   * This method works by looking for character patterns that are unlikely to occur outside markdown - but it's still only unlikely
   *  
   * @param content
   * @return
   */
  // todo: dialect dependency?
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  public boolean isProbablyMarkdown(String content, boolean mdIfParagrapghs) {
    if (content == null) {
      return false;
    }
    if (mdIfParagrapghs && content.contains("\n")) {
      return true;
    }
    //simple character class split; safe
    String[] lines = content.split("\\r?\\n");
    for (String s : lines) {
      if (s.startsWith("* ") || isHeading(s) || s.startsWith("1. ") || s.startsWith("    ")) {
        return true;
      }
      if (s.contains("```") || s.contains("~~~") || s.contains("[[[")) {
        return true;
      }
      if (hasLink(s)) {
        return true;
      }
      if (hasTextSpecial(s, '*') || hasTextSpecial(s, '_') ) {
        return true;
      }
    }
      
    return false;
  }
  
  private boolean isHeading(String s) {
    if (s.length() > 7 && s.startsWith("###### ") && !Character.isWhitespace(s.charAt(7))) {
      return true;
    }
    if (s.length() > 6 && s.startsWith("##### ") && !Character.isWhitespace(s.charAt(6))) {
      return true;
    }
    if (s.length() > 5 && s.startsWith("#### ") && !Character.isWhitespace(s.charAt(5))) {
      return true;
    }
    if (s.length() > 4 && s.startsWith("### ") && !Character.isWhitespace(s.charAt(4))) {
      return true;
    }
    if (s.length() > 3 && s.startsWith("## ") && !Character.isWhitespace(s.charAt(3))) {
      return true;
    }
    //
    // not sure about this one. # [string] is something that could easily arise in non-markdown, 
    // so this appearing isn't enough to call it markdown
    //
//    if (s.length() > 2 && s.startsWith("# ") && !Character.isWhitespace(s.charAt(2))) {
//      return true;
//    }
    return false;
  }


  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "Pattern <[a-z]+:\\S+> is safe for use")
  private boolean hasLink(String s) {
    int left = -1;
    int mid = -1;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '[') {
        mid = -1;
        left = i;
      } else if (left > -1 && i < s.length()-1 && c == ']' && s.charAt(i+1) == '(') {
        mid = i;
      } else if (left > -1 && c == ']') {
        left = -1;
      } else if (left > -1 && mid > -1 && c == ')') {
        return true;
      } else if (mid > -1 && c == '[' || c == ']' || (c == '(' && i > mid+1)) {
        left = -1;
        mid = -1;
      }
    }

    // Detect autolinks, which should start with a scheme, followed by a colon, followed by some content. Whitespace
    // is not allowed and for practical purposes, the scheme is considered to consist of lowercase ASCII characters
    // only.
    // Pattern <[a-z]+:\S+> is safe for use
    Pattern autolinkPattern = Pattern.compile("<[a-z]+:\\S+>");
    Matcher autolinkMatcher = autolinkPattern.matcher(s);
    return autolinkMatcher.find();
  }


  private boolean hasTextSpecial(String s, char c) {
    boolean second = false;
    for (int i = 0; i < s.length(); i++) {
      char prev = i == 0 ? ' ' : s.charAt(i-1);
      char next = i < s.length() - 1 ? s.charAt(i+1) : ' ';
      if (s.charAt(i) != c) {
        // nothing
      } else if (second) {
        if (Character.isWhitespace(next) && (isPunctation(prev) || Character.isLetterOrDigit(prev))) {
          return true;
        }
        second = false;        
      } else {
        if (Character.isWhitespace(prev) && (isPunctation(next) || Character.isLetterOrDigit(next))) {
          second = true;
        }            
      }
    }
    return false;
  }


  private boolean isPunctation(char ch) {
    return Utilities.existsInList(ch, '.', ',', '!', '?');
  }


  /**
   * This deals with a painful problem created by the intersection of previous publishing processes 
   * and the way commonmark specifies that < is handled in content. For control reasons, the FHIR specification does 
   * not allow raw html tags in the markdown 
   * 
   * This check finds any raw html tag and prepends \ to it so that it renders as a < (e.g. gets escaped in the output
   * HTML)
   * 
   * This is public to enable testing (not for direct use otherwise)
   * 
   * @param source
   * @return
   */
  public static String preProcess(String source) {
    // Escape (prepend \ to) every < that isn't escaped already and that starts a tag as a browser reads one: '<' or '</',
    // an ASCII letter, then anything but whitespace, / and > (<a:b, <x_y and <x.y are tags), ended by whitespace, / or >
    // (<br/> and <img/src=x onerror=...> are tags). Also every '<!' and '<?' (comments, declarations, CDATA sections and
    // processing instructions). A < is escaped when it follows an odd number of backslashes (\\<img> is a backslash and
    // then a tag). Autolinks (<http://hl7.org>, <someone@example.org>) aren't html. Done with a scan, not a regex, to count
    // the backslashes.
    // Not in code (`List<String>`, fenced and indented code blocks): a \ is literal there, so it would show, and a < in
    // code is shown as text anyway. Which < are in code is only known once the markdown is parsed, so escape them all
    // first, then parse that (in which there's no html left to hide code from the parser) and take the \ out of code
    StringBuilder b = new StringBuilder(source.length() + 16);
    List<Integer> added = new ArrayList<>(); // where each added \ is, in b
    // a tag name runs to the next whitespace, / or >: so a tag can start anywhere before the last of them
    int lastEnd = -1;
    for (int i = source.length() - 1; i >= 0 && lastEnd < 0; i--) {
      char c = source.charAt(i);
      if (isHtmlWhitespace(c) || c == '/' || c == '>') {
        lastEnd = i;
      }
    }
    int backslashes = 0;
    for (int i = 0; i < source.length(); i++) {
      char c = source.charAt(i);
      if (c == '<' && backslashes % 2 == 0 && startsHtml(source, i, lastEnd) && !isAutolink(source, i)) {
        added.add(b.length());
        b.append('\\');
      }
      backslashes = c == '\\' ? backslashes + 1 : 0;
      b.append(c);
    }
    if (added.isEmpty()) {
      return source;
    }
    String escaped = b.toString();
    boolean[] inCode = codeCharacters(escaped);
    StringBuilder r = new StringBuilder(escaped.length());
    int last = 0;
    for (int i : added) {
      r.append(escaped, last, i);
      if (!inCode[i]) {
        r.append('\\');
      }
      last = i + 1;
    }
    r.append(escaped, last, escaped.length());
    // taking a \ out can change the parse: a line that starts with <script>, <div>, <!-- etc can end a paragraph, so
    // in `a(line break)<script>...` it isn't in the code span after all, but html. If there's any html, keep every \
    String result = r.toString();
    return hasHtml(result) ? escaped : result;
  }

  /**
   * The first html in the markdown, as CommonMark reads it (an html block or inline html: a tag, comment, declaration,
   * CDATA section or processing instruction), or null if there's none. This is narrower than what preProcess() escapes:
   * that also escapes text a browser would read as a tag but CommonMark doesn't (e.g. <patient|user|system>), which a
   * markdown renderer shows as text anyway
   */
  public static String firstHtml(String markdown) {
    if (markdown == null || markdown.indexOf('<') < 0) {
      return null;
    }
    Node html = firstHtmlNode(Parser.builder().extensions(Collections.singleton(TablesExtension.create())).build().parse(markdown));
    if (html instanceof HtmlBlock) {
      return ((HtmlBlock) html).getLiteral();
    }
    return html == null ? null : ((HtmlInline) html).getLiteral();
  }

  private static boolean hasHtml(String markdown) {
    return firstHtmlNode(Parser.builder().extensions(Collections.singleton(TablesExtension.create())).build().parse(markdown)) != null;
  }

  /**
   * The first html block or inline html in the document (in document order), or null. This walks the nodes in a loop,
   * not with a visitor: a visitor recurses for each level of nesting, and markdown from content that is validated can
   * nest thousands of lists or block quotes in each other (which ends in a StackOverflowError)
   */
  private static Node firstHtmlNode(Node document) {
    Node node = document;
    while (node != null) {
      if (node instanceof HtmlBlock || node instanceof HtmlInline) {
        return node;
      }
      if (node.getFirstChild() != null) {
        node = node.getFirstChild();
      } else {
        while (node != null && node != document && node.getNext() == null) {
          node = node.getParent();
        }
        node = node == null || node == document ? null : node.getNext();
      }
    }
    return null;
  }

  /**
   * which characters of the markdown are in code: code spans, and fenced and indented code blocks (parsed as process()
   * parses it)
   */
  private static boolean[] codeCharacters(String markdown) {
    boolean[] result = new boolean[markdown.length()];
    // where each line starts, as the parser counts lines (\n, \r\n or \r)
    List<Integer> lineStarts = new ArrayList<>();
    lineStarts.add(0);
    for (int i = 0; i < markdown.length(); i++) {
      char c = markdown.charAt(i);
      if (c == '\n' || (c == '\r' && (i + 1 == markdown.length() || markdown.charAt(i + 1) != '\n'))) {
        lineStarts.add(i + 1);
      }
    }
    Parser parser = Parser.builder().extensions(Collections.singleton(TablesExtension.create()))
      .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build();
    parser.parse(markdown).accept(new AbstractVisitor() {
      @Override
      public void visit(Code code) {
        mark(code);
      }
      @Override
      public void visit(FencedCodeBlock code) {
        mark(code);
      }
      @Override
      public void visit(IndentedCodeBlock code) {
        mark(code);
      }
      private void mark(Node node) {
        for (SourceSpan span : node.getSourceSpans()) {
          if (span.getLineIndex() < lineStarts.size()) {
            int start = lineStarts.get(span.getLineIndex()) + span.getColumnIndex();
            for (int k = start; k < start + span.getLength() && k < result.length; k++) {
              result[k] = true;
            }
          }
        }
      }
    });
    return result;
  }

  /**
   * whether the < at i starts a tag (as a browser reads it: a letter, then anything up to whitespace, / or >, the last of
   * which is at lastEnd), a comment, a declaration or a processing instruction
   */
  private static boolean startsHtml(String s, int i, int lastEnd) {
    int j = i + 1;
    if (j < s.length() && (s.charAt(j) == '!' || s.charAt(j) == '?')) {
      return true;
    }
    if (j < s.length() && s.charAt(j) == '/') {
      j++;
    }
    return j < s.length() && isAsciiLetter(s.charAt(j)) && lastEnd > j;
  }

  /**
   * whether the < at i starts a CommonMark autolink: <scheme:...> (a scheme of 2 to 32 characters) or <local@domain>,
   * neither with spaces or < in it. (The scan stops at the first space or <, so the text is only read once over)
   */
  private static boolean isAutolink(String s, int i) {
    int end = -1;
    for (int k = i + 1; k < s.length() && end < 0; k++) {
      char c = s.charAt(k);
      if (c == '>') {
        end = k;
      } else if (c <= ' ' || c == '<' || c == 0x7F) {
        return false;
      }
    }
    if (end < 0) {
      return false;
    }
    String content = s.substring(i + 1, end);
    // a renderer that passes html through (e.g. kramdown) only takes the common schemes and email addresses as
    // autolinks: anything else is a tag to it, and after a / it reads attributes (<ab:c/onclick=alert(1)>). Without a /
    // (or whitespace, which an autolink can't have) a tag can't have attributes (<urn:oid:1.2.3>)
    if (content.indexOf('/') >= 0 && !hasCommonScheme(content)) {
      return false;
    }
    int colon = content.indexOf(':');
    if (colon >= 2 && colon <= 32 && isAsciiLetter(content.charAt(0))) {
      boolean ok = true;
      for (int k = 1; k < colon && ok; k++) {
        char c = content.charAt(k);
        ok = isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '+' || c == '.' || c == '-';
      }
      if (ok) {
        return true;
      }
    }
    int at = content.indexOf('@');
    if (at > 0 && at < content.length() - 1) {
      for (int k = 0; k < content.length(); k++) {
        char c = content.charAt(k);
        boolean local = k < at && (isAsciiLetter(c) || (c >= '0' && c <= '9') || ".!#$%&'*+/=?^_`{|}~-".indexOf(c) >= 0);
        boolean domain = k > at && (isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '-' || c == '.');
        if (k != at && !local && !domain) {
          return false;
        }
      }
      return true;
    }
    return false;
  }

  private static boolean hasCommonScheme(String url) {
    String u = url.toLowerCase(java.util.Locale.ROOT);
    return u.startsWith("http:") || u.startsWith("https:") || u.startsWith("ftp:") || u.startsWith("ftps:") || u.startsWith("mailto:");
  }

  private static boolean isAsciiLetter(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
  }

  private static boolean isHtmlWhitespace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
  }

  private String processCommonMark(String source) {
    return renderCommonMark(source, SCRIPT_URL_SANITIZER);
  }

  /**
   * for process(): drops link and image urls that run script (javascript:, vbscript:) and links to data: urls other
   * than (non-svg) images, and keeps everything else (relative urls, http:, urn:, tel: etc). (markdownToSafeHtml only keeps a few schemes.) The
   * scheme is read as a browser reads it: case doesn't matter, and tabs, line breaks and leading spaces are ignored
   */
  private static final UrlSanitizer SCRIPT_URL_SANITIZER = new UrlSanitizer() {
    @Override
    public String sanitizeLinkUrl(String url) {
      String scheme = scheme(url);
      if ("data".equals(scheme)) {
        return isRasterImageData(url) ? url : "";
      }
      return "javascript".equals(scheme) || "vbscript".equals(scheme) ? "" : url;
    }

    /**
     * a link to a data: url only if it's an image, so it shows the image: not an svg, which can run script when it's
     * opened as a page, and nothing else (data:text/html is a page that runs script)
     */
    private boolean isRasterImageData(String url) {
      StringBuilder b = new StringBuilder();
      boolean afterColon = false;
      for (int i = 0; i < url.length(); i++) {
        char c = url.charAt(i);
        if (!afterColon) {
          afterColon = c == ':';
        } else if (c == ';' || c == ',') {
          break;
        } else if (c > ' ') {
          b.append(asciiLowerCase(c));
        }
      }
      String type = b.toString();
      return type.startsWith("image/") && !type.startsWith("image/svg");
    }

    @Override
    public String sanitizeImageUrl(String url) {
      String scheme = scheme(url);
      return "javascript".equals(scheme) || "vbscript".equals(scheme) ? "" : url;
    }

    private String scheme(String url) {
      StringBuilder b = new StringBuilder();
      for (int i = 0; i < url.length(); i++) {
        char c = url.charAt(i);
        if (c == ':') {
          return b.toString();
        }
        if (c > ' ') {
          if (!(isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.')) {
            return null; // a / ? or # first: relative
          }
          b.append(asciiLowerCase(c));
        }
      }
      return null;
    }
  };

  private static char asciiLowerCase(char c) {
    return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
  }

  /**
   * CommonMark (with tables) to html, with any html in the source escaped (shown as text). If there's a sanitizer, the
   * urls of links and images go through it
   */
  private static String renderCommonMark(String source, UrlSanitizer sanitizer) {
    Set<Extension> extensions = Collections.singleton(TablesExtension.create());
    Parser parser = Parser.builder().extensions(extensions).build();
    Node document = parser.parse(source);
    if (sanitizer != null) {
      document.accept(new AbstractVisitor() {
        @Override
        public void visit(Link link) {
          link.setDestination(sanitizer.sanitizeLinkUrl(link.getDestination()));
          visitChildren(link);
        }
        @Override
        public void visit(Image image) {
          image.setDestination(sanitizer.sanitizeImageUrl(image.getDestination()));
          visitChildren(image);
        }
      });
    }
    HtmlRenderer renderer = HtmlRenderer.builder().escapeHtml(true).extensions(extensions).build();
    String html = renderer.render(document);
    return html.replace("<table>", "<table class=\"grid\">");
  }


  public static boolean isSimpleMarkdown(String description) {
    return !description.contains("\n");
  }
  
  public static String makeStringSafeAsMarkdown(String content) {
    StringBuilder b = new StringBuilder();
    for (char c : content.toCharArray()) {
      if (isEscableMarkdownChar(c)) {
        b.append('\\');
      }
      b.append(c);
    }
    return b.toString();
  }
  
  private static boolean isEscableMarkdownChar(char c) {
    switch (c) {
    case '*':
    case '&':
    case '#':
    case '[':
    case '>':
    case '<':
    case '`':
      return true;  
    default: 
      return false;
    }
  }

  public static String makeMarkdownForString(String content) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < content.length(); i++) {
      char c = content.charAt(i);
      if (c != '\\' || i == content.length() - 1 || !isEscableMarkdownChar(content.charAt(i+1))) {
        b.append(c);
      }
    }
    return b.toString();
  }

  /**
   * markdown to html for content that is inserted into pages by scripts in the browser, where nothing checks
   * the html after it's generated: CommonMark, with any html in the source escaped (shown as text), and only
   * links (and images) to relative urls or http:, https:, mailto: and ftp: urls; anything else (e.g. javascript:)
   * is dropped. There's no way in CommonMark to add attributes (e.g. event handlers) to the html it generates
   */
  public static String markdownToSafeHtml(String source) {
    if (source == null) {
      return "";
    }
    // not HtmlRenderer.sanitizeUrls, which also marks every link rel="nofollow"
    return renderCommonMark(source, new DefaultUrlSanitizer(List.of("http", "https", "mailto", "ftp"))).trim();
  }

  /**
   * the markdown for a code span that shows the text as it is: if there are backticks in it, the ones around it have to be
   * a longer run than any of them, and a space separates them from one at the start or the end (it isn't shown)
   */
  public static String codeSpan(String text) {
    if (Utilities.noString(text)) {
      return "";
    }
    int longest = 0;
    int run = 0;
    for (char ch : text.toCharArray()) {
      run = ch == '`' ? run + 1 : 0;
      longest = Math.max(longest, run);
    }
    String fence = "`".repeat(longest + 1);
    String pad = text.startsWith("`") || text.endsWith("`") ? " " : "";
    return fence + pad + text + pad + fence;
  }

  public static String markdownToPlainText(String source) {
    if (source == null) {
      return "";
    }
    Set<Extension> extensions = Collections.singleton(TablesExtension.create());
    Parser parser = Parser.builder().extensions(extensions).build();
    Node document = parser.parse(source);
    TextContentRenderer renderer = TextContentRenderer.builder().stripNewlines(true).extensions(extensions).build();
    String text = renderer.render(document);
    return text;  
  }
}