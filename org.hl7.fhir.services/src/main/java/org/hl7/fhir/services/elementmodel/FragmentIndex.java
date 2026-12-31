package org.hl7.fhir.services.elementmodel;

import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything a fragment reference (#id) could resolve to inside an element: every element id and every narrative
 * anchor below it, by name.
 * <p>
 * A fragment is looked up once per reference, and a resource (or worse, a bundle) can hold a great many references,
 * so rather than walk the tree looking for one fragment at a time, the tree is walked once and everything in it is
 * indexed.
 * <p>
 * The index is built in the constructor and never changes after that, so it can be read from any number of threads.
 * It describes the content of the element at the time it was built: it is only good for as long as that content
 * doesn't change (which is what a ValidatorSession promises, and that is where the validator keeps these)
 */
public class FragmentIndex {

  /**
   * The kinds of thing a fragment reference (#id) can find. They're not all counted by all the callers - a
   * narrative anchor name is a legitimate target for a link in the narrative, but not for a Reference
   */
  public enum FragmentMatchKind { ELEMENT_ID, XHTML_ID, XHTML_NAME }

  /**
   * One place a fragment reference matched: what kind of match it is, where it is (a path relative to the
   * element the index was built for) and, for an id on an element, the element itself
   */
  public static class FragmentMatch {
    private final FragmentMatchKind kind;
    private final String path;
    private final Element element;

    protected FragmentMatch(FragmentMatchKind kind, String path, Element element) {
      this.kind = kind;
      this.path = path;
      this.element = element;
    }

    public FragmentMatchKind getKind() {
      return kind;
    }

    public String getPath() {
      return path;
    }

    public Element getElement() {
      return element;
    }
  }

  private static final List<FragmentMatch> NONE = List.of();

  private final Map<String, List<FragmentMatch>> index = new HashMap<String, List<FragmentMatch>>();

  public FragmentIndex(Element element) {
    indexFragments(element, "");
    for (Map.Entry<String, List<FragmentMatch>> e : index.entrySet()) {
      e.setValue(List.copyOf(e.getValue()));
    }
  }

  /**
   * Everywhere the fragment could resolve to, in document order. The list can't be modified.
   */
  public List<FragmentMatch> find(String fragment) {
    List<FragmentMatch> res = index.get(fragment);
    if (res == null) {
      // as a browser looks for it: as written, and then percent-decoded (generated hrefs are escaped, so #a%20b is
      // the anchor "a b")
      String decoded = Utilities.percentDecode(fragment);
      if (!decoded.equals(fragment)) {
        res = index.get(decoded);
      }
    }
    return res == null ? NONE : res;
  }

  private void indexFragments(Element element, String path) {
    if (element.getIdBase() != null) {
      add(element.getIdBase(), new FragmentMatch(FragmentMatchKind.ELEMENT_ID, path+"/id", element));
    }
    if (element.getXhtml() != null) {
      indexXhtmlFragments(element.getXhtml(), path+"/");
    }
    if (element.hasChildren()) {
      for (Element child : element.getChildList()) {
        indexFragments(child, path+"/"+child.getName());
      }
    }
  }

  private void indexXhtmlFragments(XhtmlNode x, String path) {
    if (x.getNodeType() == NodeType.Element) {
      if (x.getAttribute("id") != null) {
        add(x.getAttribute("id"), new FragmentMatch(FragmentMatchKind.XHTML_ID, path+"@id", null));
      }
      // (an anchor with the same id and name is one target, not two)
      if ("a".equals(x.getName()) && x.getAttribute("name") != null && !x.getAttribute("name").equals(x.getAttribute("id"))) {
        add(x.getAttribute("name"), new FragmentMatch(FragmentMatchKind.XHTML_NAME, path+"@name", null));
      }
      if (x.hasChildren()) {
        for (int i = 0; i < x.getChildNodes().size(); i++) {
          XhtmlNode child = x.getChildNodes().get(i);
          String cn = child.getPathName();
          int total = x.countByPathName(child);
          int ndx = x.indexByPathName(child);
          indexXhtmlFragments(child, path + cn + (total > 1 ? "[" + ndx + "]" : "") + "/");
        }
      }
    }
  }

  private void add(String fragment, FragmentMatch match) {
    List<FragmentMatch> list = index.get(fragment);
    if (list == null) {
      list = new ArrayList<FragmentMatch>();
      index.put(fragment, list);
    }
    list.add(match);
  }

}
