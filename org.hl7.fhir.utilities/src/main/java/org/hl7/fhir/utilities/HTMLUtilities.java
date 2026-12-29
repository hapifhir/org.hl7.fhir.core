package org.hl7.fhir.utilities;

import java.util.Locale;
import java.util.Set;

public class HTMLUtilities {

  private HTMLUtilities() {
    throw new UnsupportedOperationException("This utility class should not be instantiated");
  }

  public static boolean containsHtmlTags(String input) {
    int tagStart = input.indexOf("<");
    while (tagStart > -1) {
      input = input.substring(tagStart+1);
      tagStart = input.indexOf("<");
      int tagEnd = input.indexOf(">");
      // the > comes before the next <, or there is no next < (the last tag in the string, or the only one)
      if (tagEnd > -1 && (tagStart == -1 || tagEnd < tagStart)) {
        String tagContent = input.substring(0, tagEnd);
        if (looksLikeHtmlTag(tagContent)) {
          return true;
        }
      }
    }
    return false;
  }

  // the names of the HTML elements (and svg and math, which bring their own elements with them)
  private static final Set<String> HTML_ELEMENTS = Set.of(
    "a", "abbr", "address", "area", "article", "aside", "audio", "b", "base", "bdi", "bdo", "blockquote", "body", "br", "button",
    "canvas", "caption", "cite", "code", "col", "colgroup", "data", "datalist", "dd", "del", "details", "dfn", "dialog", "div",
    "dl", "dt", "em", "embed", "fieldset", "figcaption", "figure", "font", "footer", "form", "frame", "frameset", "h1", "h2", "h3",
    "h4", "h5", "h6", "head", "header", "hgroup", "hr", "html", "i", "iframe", "img", "input", "ins", "kbd", "label", "legend",
    "li", "link", "main", "map", "mark", "marquee", "math", "menu", "meta", "meter", "nav", "noscript", "object", "ol", "optgroup",
    "option", "output", "p", "param", "picture", "pre", "progress", "q", "rp", "rt", "ruby", "s", "samp", "script", "search",
    "section", "select", "slot", "small", "source", "span", "strike", "strong", "style", "sub", "summary", "sup", "svg", "table",
    "tbody", "td", "template", "textarea", "tfoot", "th", "thead", "time", "title", "tr", "track", "tt", "u", "ul", "var", "video", "wbr");

  // the attributes that HTML allows without a value
  private static final Set<String> BOOLEAN_ATTRIBUTES = Set.of(
    "allowfullscreen", "async", "autofocus", "autoplay", "checked", "controls", "default", "defer", "disabled", "formnovalidate",
    "hidden", "inert", "ismap", "itemscope", "loop", "multiple", "muted", "nomodule", "novalidate", "open", "playsinline",
    "readonly", "required", "reversed", "selected");

  // the elements that matter just by being there, whatever their attributes: they run or style what follows, or change
  // how what follows is read
  private static final Set<String> ELEMENTS_UNSAFE_BY_PRESENCE = Set.of(
    "script", "style", "svg", "math", "iframe", "frame", "frameset", "object", "embed", "template", "noscript", "textarea",
    "title", "plaintext", "xmp", "noembed", "noframes");

  /**
   * Whether what is between a &lt; and the next &gt; is the inside of an HTML start tag: a name, and then attributes.
   *
   * Text has &lt; and &gt; for other reasons ("x&lt;y and z&gt;w"), so a name followed by words is not enough:
   * <ul>
   *  <li>with no attributes, the name has to be the name of an HTML element (&lt;div&gt;, &lt;br/&gt;, not &lt;y&gt;)</li>
   *  <li>with words after the name that are not attributes HTML defines without a value (&lt;b and c&gt;), it's text - unless
   *    the element is one that matters just by being there (&lt;script x&gt;)</li>
   *  <li>with an attribute that has a value, any name will do, whatever else is there (&lt;x onclick=...&gt;, &lt;img x src=...&gt;:
   *    a browser runs that whatever the element is)</li>
   * </ul>
   * A browser is forgiving about what it takes as an attribute, so nothing odd in the attributes makes this give up:
   * it reads on, in case an attribute with a value follows.
   */
  private static boolean looksLikeHtmlTag(String tagContent) {
    if (tagContent.isEmpty() || !Character.isLetter(tagContent.charAt(0))) {
      return false;
    }
    int len = tagContent.length();
    int pos = 1;
    while (pos < len && (Character.isLetterOrDigit(tagContent.charAt(pos)) || tagContent.charAt(pos) == '_' || tagContent.charAt(pos) == '-')) {
      pos++;
    }
    String name = tagContent.substring(0, pos).toLowerCase(Locale.ROOT);
    if (pos < len && !Character.isWhitespace(tagContent.charAt(pos)) && tagContent.charAt(pos) != '/') {
      return false;
    }
    boolean hasValuedAttribute = false;
    boolean hasOtherWords = false;
    while (pos < len) {
      char ch = tagContent.charAt(pos);
      if (Character.isWhitespace(ch) || ch == '/') {
        // a / ends the tag (<br/>), and anywhere else a browser reads it as a space (<img/src=x>)
        pos++;
      } else {
        int attrStart = pos;
        if (tagContent.charAt(pos) == '=') {
          pos++; // an = where a name starts is part of the name, to a browser
        }
        while (pos < len && !Character.isWhitespace(tagContent.charAt(pos)) && tagContent.charAt(pos) != '=' && tagContent.charAt(pos) != '/') {
          pos++;
        }
        String attr = tagContent.substring(attrStart, pos).toLowerCase(Locale.ROOT);
        int afterName = pos;
        while (pos < len && Character.isWhitespace(tagContent.charAt(pos))) {
          pos++;
        }
        if (pos < len && tagContent.charAt(pos) == '=') {
          pos++;
          while (pos < len && Character.isWhitespace(tagContent.charAt(pos))) {
            pos++;
          }
          char q = pos == len ? ' ' : tagContent.charAt(pos);
          if (pos == len) {
            // an = with no value: still an attribute with a (empty) value
          } else if (q == '"' || q == '\'') {
            int close = tagContent.indexOf(q, pos + 1);
            // no closing quote: the value has a > in it, which is where what we were given ends
            pos = close == -1 ? len : close + 1;
          } else {
            while (pos < len && !Character.isWhitespace(tagContent.charAt(pos))) {
              pos++;
            }
          }
          hasValuedAttribute = true;
        } else {
          pos = afterName;
          if (!BOOLEAN_ATTRIBUTES.contains(attr)) {
            hasOtherWords = true; // a word that isn't an attribute. Read on: an attribute with a value may follow
          }
        }
      }
    }
    if (hasValuedAttribute) {
      return true;
    }
    return hasOtherWords ? ELEMENTS_UNSAFE_BY_PRESENCE.contains(name) : HTML_ELEMENTS.contains(name);
  }
}
