package org.hl7.fhir.utilities.xhtml;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * A frozen XHTML tree can't be changed: not through its nodes, their attributes, their child lists, or the
 * iterators and views those lists hand out. Reading a frozen node doesn't change it either
 */
class XhtmlNodeFreezeTests {

  /** a div with a paragraph (with a class and some text) and a childless, attribute-less span */
  private static XhtmlNode makeTree() {
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    div.para().clss("intro").tx("Hello");
    div.addTag("span");
    return div;
  }

  private static XhtmlNode para(XhtmlNode div) {
    return div.getChildNodes().get(0);
  }

  private static XhtmlNode span(XhtmlNode div) {
    return div.getChildNodes().get(1);
  }

  private static Arguments change(String name, Consumer<XhtmlNode> change) {
    return Arguments.of(Named.of(name, change));
  }

  static Stream<Arguments> changes() {
    return Stream.of(
      // the node itself
      change("setName", d -> d.setName("section")),
      change("setNodeType", d -> d.setNodeType(NodeType.Document)),
      change("text content", d -> para(d).getChildNodes().get(0).setContent("Bye")),
      change("addTag", d -> d.addTag("b")),
      change("fluent tx", d -> d.tx("more")),
      change("fluent para", d -> span(d).para()),
      change("addText", d -> d.addText("more")),
      change("addComment", d -> d.addComment("note")),
      change("addChildNode", d -> d.addChildNode(new XhtmlNode(NodeType.Element, "b"))),
      change("remove", d -> d.remove(span(d))),
      change("clear", d -> d.clear()),
      change("setValueAsString", d -> d.setValueAsString("<div>other</div>")),
      change("setUserData", d -> d.setUserData("x", "y")),
      change("notPretty", d -> d.notPretty()),
      change("setEmptyExpanded", d -> d.setEmptyExpanded(true)),
      change("setCheckParaTree", d -> d.setCheckParaTree(true)),
      change("sep", d -> d.sep(", ")),
      change("sepBr", d -> d.sepBr()),
      change("startScript", d -> d.startScript("s")),
      // attributes
      change("setAttribute", d -> d.setAttribute("id", "x")),
      change("attribute", d -> d.attribute("id", "x")),
      change("attributeNN", d -> d.attributeNN("id", "x")),
      change("clss", d -> para(d).clss("more")),
      change("markGenerated", d -> d.markGenerated(true)),
      change("getAttributes().put", d -> para(d).getAttributes().put("id", "x")),
      change("getAttributes().remove", d -> para(d).getAttributes().remove("class")),
      change("getAttributes().put, no attributes", d -> span(d).getAttributes().put("id", "x")),
      change("copyAllContent", d -> span(d).copyAllContent(para(d))),
      // the child list and its views
      change("list add", d -> d.getChildNodes().add(new XhtmlNode(NodeType.Element, "b"))),
      change("list add at", d -> d.getChildNodes().add(0, new XhtmlNode(NodeType.Element, "b"))),
      change("list addText", d -> d.getChildNodes().addText("more")),
      change("list addTag", d -> d.getChildNodes().addTag("b")),
      change("list set", d -> d.getChildNodes().set(0, new XhtmlNode(NodeType.Element, "b"))),
      change("list remove", d -> d.getChildNodes().remove(0)),
      change("list remove object", d -> d.getChildNodes().remove(span(d))),
      change("list addAll", d -> d.getChildNodes().addAll(List.of(new XhtmlNode(NodeType.Element, "b")))),
      change("list removeAll", d -> d.getChildNodes().removeAll(List.of(span(d)))),
      change("list retainAll", d -> d.getChildNodes().retainAll(List.of(span(d)))),
      change("list clear", d -> d.getChildNodes().clear()),
      change("list removeIf", d -> d.getChildNodes().removeIf(n -> true)),
      change("list replaceAll", d -> d.getChildNodes().replaceAll(n -> n)),
      change("list sort", d -> d.getChildNodes().sort(Comparator.comparing(XhtmlNode::getName))),
      change("iterator remove", d -> { Iterator<XhtmlNode> i = d.getChildNodes().iterator(); i.next(); i.remove(); }),
      change("listIterator set", d -> { ListIterator<XhtmlNode> i = d.getChildNodes().listIterator(); i.next(); i.set(new XhtmlNode(NodeType.Element, "b")); }),
      change("listIterator add", d -> d.getChildNodes().listIterator(1).add(new XhtmlNode(NodeType.Element, "b"))),
      change("subList clear", d -> d.getChildNodes().subList(0, 1).clear()),
      change("childless node's list add", d -> span(d).getChildNodes().add(new XhtmlNode(NodeType.Element, "b")))
    );
  }

  @ParameterizedTest
  @MethodSource("changes")
  void testFrozenTreeCantBeChanged(Consumer<XhtmlNode> change) {
    XhtmlNode div = makeTree();
    String before = new XhtmlComposer(false).compose(div);
    div.freeze();

    // an IllegalStateException from the frozen checks; an UnsupportedOperationException from the read only views
    Throwable t = Assertions.assertThrows(Throwable.class, () -> change.accept(div));
    Assertions.assertTrue(t instanceof IllegalStateException || t instanceof UnsupportedOperationException, t.toString());
    Assertions.assertEquals(before, new XhtmlComposer(false).compose(div));
  }

  @ParameterizedTest
  @MethodSource("changes")
  void testUnfrozenTreeCanBeChanged(Consumer<XhtmlNode> change) {
    XhtmlNode div = makeTree();
    div.freeze();
    div.unfreeze();
    Assertions.assertDoesNotThrow(() -> change.accept(div));
  }

  @Test
  void testReadingAFrozenNodeDoesntChangeIt() {
    XhtmlNode div = makeTree();
    div.freeze();
    XhtmlNode span = span(div);

    Assertions.assertTrue(span.getChildNodes().isEmpty());
    Assertions.assertTrue(span.getChildNodes().isFrozen());
    Assertions.assertTrue(span.getAttributes().isEmpty());
    Assertions.assertFalse(span.hasChildren());
    Assertions.assertFalse(span.hasAttributes());
    // nothing was created by those reads: each read hands out a new, empty, frozen list
    Assertions.assertNotSame(span.getChildNodes(), span.getChildNodes());

    Assertions.assertEquals("intro", para(div).getAttribute("class"));
    Assertions.assertEquals("Hello", para(div).allText());
  }

  @Test
  void testFreezeReachesTheWholeTree() {
    XhtmlNode div = makeTree();
    div.freeze();
    Assertions.assertTrue(div.isFrozen());
    Assertions.assertTrue(div.getChildNodes().isFrozen());
    Assertions.assertTrue(para(div).isFrozen());
    Assertions.assertTrue(para(div).getChildNodes().get(0).isFrozen());
    Assertions.assertTrue(span(div).isFrozen());

    div.unfreeze();
    Assertions.assertFalse(div.isFrozen());
    Assertions.assertFalse(para(div).getChildNodes().get(0).isFrozen());
  }

  @Test
  void testCopyOfAFrozenTreeCanBeChanged() {
    XhtmlNode div = makeTree();
    div.freeze();
    XhtmlNode copy = div.copy();

    Assertions.assertFalse(copy.isFrozen());
    Assertions.assertTrue(copy.equalsDeep(div));
    copy.para().tx("more");
    para(copy).clss("more");
    span(copy).getChildNodes().add(new XhtmlNode(NodeType.Element, "b"));
    Assertions.assertEquals(3, copy.getChildNodes().size());
    Assertions.assertEquals(2, div.getChildNodes().size());
  }

  /** a div with block elements (which HTML output puts on new lines): a list and a table, after a paragraph */
  private static XhtmlNode makeTreeWithBlocks() {
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    div.para().tx("Intro");
    XhtmlNode ul = div.ul();
    ul.li().tx("one");
    ul.li().tx("two");
    div.addText("text\n");
    XhtmlNode tr = div.table("grid", false).tr();
    tr.td().tx("a");
    tr.td().tx("b");
    return div;
  }

  @Test
  void testComposingHtmlDoesntChangeTheTree() {
    XhtmlNode div = makeTreeWithBlocks();
    XhtmlNode before = div.copy();
    String html = div.toString();
    // new lines before the blocks, other than the first child, those after text that ends a line, and anything in a first child
    Assertions.assertEquals("<div><p>Intro</p>\r\n<ul><li>one</li>\r\n<li>two</li></ul>text\n<table class=\"grid\"><tr><td>a</td><td>b</td></tr></table></div>",
      html.replace(" data-fhir=\"generated\"", "").replace("text&#xA;", "text\n"));
    Assertions.assertTrue(before.equalsDeep(div));
    Assertions.assertEquals(html, div.toString());
  }

  @Test
  void testFrozenTreeComposesAsHtml() throws IOException {
    XhtmlNode div = makeTreeWithBlocks();
    String html = div.toString();
    String list = new XhtmlComposer(XhtmlComposer.HTML).compose(div.getChildNodes());
    div.freeze();
    Assertions.assertEquals(html, div.toString());
    Assertions.assertEquals(list, new XhtmlComposer(XhtmlComposer.HTML).compose(div.getChildNodes()));
  }

  /** a frozen node can be put in a tree that isn't frozen (as renderers do with narratives): it isn't changed */
  @Test
  void testFrozenNodeInAnUnfrozenTree() {
    XhtmlNode bold = new XhtmlNode(NodeType.Element, "b");
    bold.tx("x");
    bold.freeze();
    XhtmlNode p = new XhtmlNode(NodeType.Element);
    p.setCheckParaTree(true);
    p.setName("p");
    p.addChildNode(bold);
    Assertions.assertSame(bold, p.getChildNodes().get(0));
    Assertions.assertFalse(bold.isCheckParaTree());

    XhtmlNode div = makeTree();
    div.freeze();
    Assertions.assertThrows(Error.class, () -> p.addChildNode(div));
  }

  /** as for the model: a deserialised tree is unfrozen */
  @Test
  void testFreezingIsNotSerialised() throws IOException, ClassNotFoundException {
    XhtmlNode div = makeTree();
    div.freeze();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(div);
    }
    XhtmlNode copy;
    try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      copy = (XhtmlNode) in.readObject();
    }
    Assertions.assertTrue(copy.equalsDeep(div));
    Assertions.assertFalse(copy.isFrozen());
    Assertions.assertFalse(copy.getChildNodes().isFrozen());
    Assertions.assertFalse(para(copy).isFrozen());
  }
}
