package org.hl7.fhir.utilities.xhtml;

import lombok.Getter;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public class XhtmlNodeList extends XhtmlFluent implements List<XhtmlNode>, java.io.Serializable {

  private static final long serialVersionUID = 1L;
  private List<XhtmlNode> list = new ArrayList<>();
  private boolean inPara;
  private boolean inLink;
  // not serialised and not volatile: see XhtmlNode.frozen
  @Getter private transient boolean frozen;


  public boolean isInPara() {
    return inPara;
  }

  public void setInPara(boolean inPara) {
    checkNotFrozen();
    this.inPara = inPara;
  }

  public boolean isInLink() {
    return inLink;
  }

  public void setInLink(boolean inLink) {
    checkNotFrozen();
    this.inLink = inLink;
  }
  

  private XhtmlNode makeTag(String name) {
//  if (inPara && name.equals("p")) {
//  throw new FHIRException("nested Para");
//}
//if (inLink && name.equals("a")) {
//  throw new FHIRException("Nested Link");
//}
    checkNotFrozen();
    XhtmlNode node = new XhtmlNode(NodeType.Element);
    node.setName(name);
    if (isInPara() || name.equals("p")) {
      node.getChildNodes().setInPara(true);
    }
    if (isInLink() || name.equals("a")) {
      node.getChildNodes().setInLink(true);
    }
    if (Utilities.existsInList(name, "b", "big", "i", "small", "tt", "abbr", "acronym", "cite", "code", "dfn", "em", "kbd", "strong", "samp", "var", "a", "bdo", "br", "img", "map", "object", "q", "script", "span", "sub", "sup", " button", "input", "label", "select", "textarea")) {
      node.notPretty();
    }        
    return node;
  }
  
  public XhtmlNode addTag(String name) {
    XhtmlNode node = makeTag(name);
    add(node);
    return node;
  }
  
  public XhtmlNode addTag(int index, String name) {
    XhtmlNode node = makeTag(name);
    add(index, node);
    return node;
  }
  
  public XhtmlNode addText(String content) {
    if (content != null) {
      XhtmlNode node = new XhtmlNode(NodeType.Text);
      node.setContent(content);
      add(node);
      return node;
    } else {
      return null;
    }
  }

  public XhtmlNode addTextWithWhitespace(String content) {
    String s = list.get(list.size() -1).allText();
    if (s != null && !Character.isWhitespace(s.charAt(s.length()-1))) {
      addText(" ");
    }
    return addText(content);
  }

  @Override
  public int size() {
    return list.size();
  }

  @Override
  public boolean isEmpty() {
    return list.isEmpty();
  }

  @Override
  public boolean contains(Object o) {
    return list.contains(o);
  }

  @Override
  public Iterator<XhtmlNode> iterator() {
    // a frozen list's iterators and sub lists are read only, so they can't be used to change it
    return frozen ? Collections.unmodifiableList(list).iterator() : list.iterator();
  }

  @Override
  public Object[] toArray() {
    return list.toArray();
  }

  @Override
  public <T> T[] toArray(T[] a) {
    return list.toArray(a);
  }

  @Override
  public boolean add(XhtmlNode e) {
    checkNotFrozen();
    return list.add(e);
  }

  @Override
  public boolean remove(Object o) {
    checkNotFrozen();
    return list.remove(o);
  }

  @Override
  public boolean containsAll(Collection<?> c) {
    return list.containsAll(c);
  }

  @Override
  public boolean addAll(Collection<? extends XhtmlNode> c) {
    checkNotFrozen();
    return list.addAll(c);
  }

  @Override
  public boolean addAll(int index, Collection<? extends XhtmlNode> c) {
    checkNotFrozen();
    return list.addAll(index, c);
  }

  @Override
  public boolean removeAll(Collection<?> c) {
    checkNotFrozen();
    return list.removeAll(c);
  }

  @Override
  public boolean retainAll(Collection<?> c) {
    checkNotFrozen();
    return list.retainAll(c);
  }

  @Override
  public void clear() {
    checkNotFrozen();
    list.clear();
  }

  @Override
  public XhtmlNode get(int index) {
    return list.get(index);
  }

  @Override
  public XhtmlNode set(int index, XhtmlNode element) {
    checkNotFrozen();
    return list.set(index, element);
  }

  @Override
  public void add(int index, XhtmlNode element) {
    checkNotFrozen();
    list.add(index, element);
  }

  @Override
  public XhtmlNode remove(int index) {
    checkNotFrozen();
    return list.remove(index);
  }

  @Override
  public int indexOf(Object o) {
    return list.indexOf(o);
  }

  @Override
  public int lastIndexOf(Object o) {
    return list.lastIndexOf(o);
  }

  @Override
  public ListIterator<XhtmlNode> listIterator() {
    return frozen ? Collections.unmodifiableList(list).listIterator() : list.listIterator();
  }

  @Override
  public ListIterator<XhtmlNode> listIterator(int index) {
    return frozen ? Collections.unmodifiableList(list).listIterator(index) : list.listIterator(index);
  }

  @Override
  public List<XhtmlNode> subList(int fromIndex, int toIndex) {
    return frozen ? Collections.unmodifiableList(list).subList(fromIndex, toIndex) : list.subList(fromIndex, toIndex);
  }

  // the List defaults would go through the iterators: overridden so a frozen list fails as the other changes do
  @Override
  public boolean removeIf(Predicate<? super XhtmlNode> filter) {
    checkNotFrozen();
    return list.removeIf(filter);
  }

  @Override
  public void replaceAll(UnaryOperator<XhtmlNode> operator) {
    checkNotFrozen();
    list.replaceAll(operator);
  }

  @Override
  public void sort(Comparator<? super XhtmlNode> c) {
    checkNotFrozen();
    list.sort(c);
  }


  @Override
  protected void addChildren(XhtmlNodeList childNodes) {
    checkNotFrozen();
    this.addAll(childNodes);
  }

  @Override
  protected void addChild(XhtmlNode childNode) {
    checkNotFrozen();
    this.add(childNode);
  }

  protected int indexOfNode(XhtmlNode node) {
    return indexOf(node);
  }

  // freezing
  private void checkNotFrozen() {
    if (frozen) {
      throw new IllegalStateException("Attempt to modify frozen node");
    }
  }

  /** see XhtmlNode.freeze(): iterators and sub lists that were obtained before this aren't checked */
  public void freeze() {
    frozen = true;
    for (var node : list) {
      node.freeze();
    }
  }

  /** unfreezes the nodes too, wherever else they are: see the warning on XhtmlNode.unfreeze() */
  public void unfreeze() {
    frozen = false;
    for (var node : list) {
      node.unfreeze();
    }
  }

}