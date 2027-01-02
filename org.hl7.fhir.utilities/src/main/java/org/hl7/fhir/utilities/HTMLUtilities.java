package org.hl7.fhir.utilities;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class HTMLUtilities {

  private HTMLUtilities() {
    throw new UnsupportedOperationException("This utility class should not be instantiated");
  }

  /**
   * Whether there is an HTML start tag in the text: for each &lt;, what is between it and the next &gt; is looked at,
   * whatever is in between (another &lt; can be inside an attribute value: &lt;img title="&lt;" onerror=...&gt;).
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
   *
   * The time taken is in proportion to the length of the text, whatever is in it.
   */
  public static boolean containsHtmlTags(String input) {
    int tagEnd = -1;
    // a < before this one, with the same >, was read to the end and had no attribute with a value. This one is inside
    // it and is read the same way from its name on, so it has none either, and reading stops at the first word
    boolean noValues = false;
    for (int tagStart = input.indexOf('<'); tagStart > -1; tagStart = input.indexOf('<', tagStart + 1)) {
      if (tagEnd < tagStart) {
        tagEnd = input.indexOf('>', tagStart);
        noValues = false;
        if (tagEnd == -1) {
          return false; // no > after this <, nor after any later one
        }
      }
      int nameEnd = readTagName(input, tagStart + 1, tagEnd);
      if (nameEnd > -1) {
        String name = input.substring(tagStart + 1, nameEnd).toLowerCase(Locale.ROOT);
        Attributes attributes = readAttributes(input, nameEnd, tagEnd, noValues);
        if (attributes == Attributes.VALUED) {
          return true;
        }
        if (attributes == Attributes.OTHER_WORDS ? ELEMENTS_UNSAFE_BY_PRESENCE.contains(name) : HTML_ELEMENTS.contains(name)) {
          return true;
        }
        noValues = true;
      }
    }
    return false;
  }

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

  // the names of the HTML elements: the ones above (svg and math bring their own elements with them), the other
  // current ones, and the old ones that browsers still read
  private static final Set<String> HTML_ELEMENTS = allOf(ELEMENTS_UNSAFE_BY_PRESENCE, Set.of(
    "a", "abbr", "address", "area", "article", "aside", "audio", "b", "base", "bdi", "bdo", "blockquote", "body", "br", "button",
    "canvas", "caption", "cite", "code", "col", "colgroup", "data", "datalist", "dd", "del", "details", "dfn", "dialog", "div",
    "dl", "dt", "em", "fieldset", "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "head", "header",
    "hgroup", "hr", "html", "i", "img", "input", "ins", "kbd", "label", "legend", "li", "link", "main", "map", "mark", "menu",
    "meta", "meter", "nav", "ol", "optgroup", "option", "output", "p", "param", "picture", "pre", "progress", "q", "rp", "rt",
    "ruby", "s", "samp", "search", "section", "select", "slot", "small", "source", "span", "strong", "sub", "summary", "sup",
    "table", "tbody", "td", "tfoot", "th", "thead", "time", "tr", "track", "u", "ul", "var", "video", "wbr",
    // no longer in HTML
    "acronym", "applet", "basefont", "bgsound", "big", "blink", "center", "dir", "font", "image", "isindex", "keygen", "listing",
    "marquee", "menuitem", "multicol", "nextid", "nobr", "rb", "rtc", "spacer", "strike", "tt"));

  private static Set<String> allOf(Set<String> some, Set<String> others) {
    Set<String> all = new HashSet<>(some);
    all.addAll(others);
    return Set.copyOf(all);
  }

  private enum Attributes {
    /** nothing after the name but attributes HTML defines without a value, if anything */
    NONE_OR_BOOLEAN,
    /** a word that isn't an attribute, and no attribute with a value */
    OTHER_WORDS,
    /** an attribute with a value */
    VALUED
  }

  /**
   * @return where the tag name that starts at pos ends, or -1 if what is there is not a name followed by a space, a /
   *   or the end
   */
  private static int readTagName(String s, int pos, int end) {
    if (pos >= end || !Character.isLetter(s.charAt(pos))) {
      return -1;
    }
    pos++;
    while (pos < end && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_' || s.charAt(pos) == '-')) {
      pos++;
    }
    if (pos < end && !Character.isWhitespace(s.charAt(pos)) && s.charAt(pos) != '/') {
      return -1;
    }
    return pos;
  }

  /**
   * Reads what follows the tag name, from pos to end
   *
   * @param noValues there is known to be no attribute with a value, so the first word that isn't an attribute is the answer
   */
  private static Attributes readAttributes(String s, int pos, int end, boolean noValues) {
    boolean hasOtherWords = false;
    while (pos < end) {
      char ch = s.charAt(pos);
      if (Character.isWhitespace(ch) || ch == '/') {
        // a / ends the tag (<br/>), and anywhere else a browser reads it as a space (<img/src=x>)
        pos++;
      } else {
        int attrStart = pos;
        if (ch == '=') {
          pos++; // an = where a name starts is part of the name, to a browser
        }
        while (pos < end && !Character.isWhitespace(s.charAt(pos)) && s.charAt(pos) != '=' && s.charAt(pos) != '/') {
          pos++;
        }
        int afterName = pos;
        while (pos < end && Character.isWhitespace(s.charAt(pos))) {
          pos++;
        }
        if (pos < end && s.charAt(pos) == '=') {
          // whatever the value is, and wherever it ends (a quoted one can have the > in it, which is where end is)
          return Attributes.VALUED;
        }
        pos = afterName;
        if (!BOOLEAN_ATTRIBUTES.contains(s.substring(attrStart, afterName).toLowerCase(Locale.ROOT))) {
          if (noValues) {
            return Attributes.OTHER_WORDS;
          }
          hasOtherWords = true; // a word that isn't an attribute. Read on: an attribute with a value may follow
        }
      }
    }
    return hasOtherWords ? Attributes.OTHER_WORDS : Attributes.NONE_OR_BOOLEAN;
  }
}
