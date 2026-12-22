package org.hl7.fhir.test;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.FileNotFoundException;
import java.io.IOException;

public class FHIRPathParserTests {

  private static FHIRPathEngine fp;
  private static SimpleWorkerContext context;

  @BeforeAll
  public static void setUp() throws FileNotFoundException, FHIRException, IOException {
    context = new SimpleWorkerContext((SimpleWorkerContext) TestingUtilities.getSharedWorkerContext());
    if (fp == null) {
      fp = new FHIRPathEngine(context);
    }
  }

  @AfterAll
  static void tearDown() {
    fp = null;
    context = null;
  }

  @Test
  void testFhirPathParserLexer1() {
    var parseTree = fp.parse("true");
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer2() {
    var parseTree = fp.parse(" true");
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(2, parseTree.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer3() {
    var parseTree = fp.parse("\ntrue");
    Assertions.assertEquals(2, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer4() {
    var parseTree = fp.parse("\n  true");
    Assertions.assertEquals(2, parseTree.getStart().getLine());
    Assertions.assertEquals(3, parseTree.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer5() {
    var parseTree = fp.parse("true and false");
    // the true
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());

    // the and
    Assertions.assertEquals(1, parseTree.getOpStart().getLine());
    Assertions.assertEquals(6, parseTree.getOpStart().getColumn());

    // the false
    var opFalse = parseTree.getOpNext();
    Assertions.assertEquals(1, opFalse.getStart().getLine());
    Assertions.assertEquals(10, opFalse.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer6() {
    var parseTree = fp.parse("true and where(true)");
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());

    Assertions.assertEquals(1, parseTree.getOpStart().getLine());
    Assertions.assertEquals(6, parseTree.getOpStart().getColumn());

    var opWhere = parseTree.getOpNext();
    Assertions.assertEquals(1, opWhere.getStart().getLine());
    Assertions.assertEquals(10, opWhere.getStart().getColumn());

    // Check the where parameters
    var opWhereArg = opWhere.getParameters().get(0);
    Assertions.assertEquals(1, opWhereArg.getStart().getLine());
    Assertions.assertEquals(16, opWhereArg.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer7() {
    var parseTree = fp.parse("true and where(  true)");
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());

    Assertions.assertEquals(1, parseTree.getOpStart().getLine());
    Assertions.assertEquals(6, parseTree.getOpStart().getColumn());

    var opWhere = parseTree.getOpNext();
    Assertions.assertEquals(1, opWhere.getStart().getLine());
    Assertions.assertEquals(10, opWhere.getStart().getColumn());

    // Check the where parameters
    var opWhereArg = opWhere.getParameters().get(0);
    Assertions.assertEquals(1, opWhereArg.getStart().getLine());
    Assertions.assertEquals(18, opWhereArg.getStart().getColumn());
  }

  @Test
  void testFhirPathParserLexer8() {
    var parseTree = fp.parse("true and where(\n  true\n)");
    Assertions.assertEquals(1, parseTree.getStart().getLine());
    Assertions.assertEquals(1, parseTree.getStart().getColumn());

    Assertions.assertEquals(1, parseTree.getOpStart().getLine());
    Assertions.assertEquals(6, parseTree.getOpStart().getColumn());

    var opWhere = parseTree.getOpNext();
    Assertions.assertEquals(1, opWhere.getStart().getLine());
    Assertions.assertEquals(10, opWhere.getStart().getColumn());

    // Check the where parameters
    var opWhereArg = opWhere.getParameters().get(0);
    Assertions.assertEquals(2, opWhereArg.getStart().getLine());
    Assertions.assertEquals(3, opWhereArg.getStart().getColumn());
    Assertions.assertEquals(2, opWhereArg.getEnd().getLine());
    Assertions.assertEquals(7, opWhereArg.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerComplex() {
    var parseTree = fp.parse("\n numerator.where( code=  '[arb\\'U]' )");

    // Check all the line numbering from the parse tree
    // the numerator
    var opNumerator = parseTree;
    Assertions.assertEquals(2, opNumerator.getStart().getLine());
    Assertions.assertEquals(2, opNumerator.getStart().getColumn());

    // the where
    var opWhere = opNumerator.getInner();
    Assertions.assertEquals(2, opWhere.getStart().getLine());
    Assertions.assertEquals(12, opWhere.getStart().getColumn());
    Assertions.assertEquals(2, opWhere.getEnd().getLine());
    Assertions.assertEquals(17, opWhere.getEnd().getColumn());

    // the code
    var opCode = opWhere.getParameters().get(0);
    Assertions.assertEquals(2, opCode.getStart().getLine());
    Assertions.assertEquals(19, opCode.getStart().getColumn());

    // the equality operator
    Assertions.assertEquals(2, opCode.getOpStart().getLine());
    Assertions.assertEquals(23, opCode.getOpStart().getColumn());
    Assertions.assertEquals(2, opCode.getOpEnd().getLine());
    Assertions.assertEquals(24, opCode.getOpEnd().getColumn());

    // the string value
    var opString = opCode.getOpNext();
    Assertions.assertEquals(2, opString.getStart().getLine());
    Assertions.assertEquals(26, opString.getStart().getColumn());
    Assertions.assertEquals(2, opString.getEnd().getLine());
    Assertions.assertEquals(36, opString.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerGroupedOr() {
    var parseTree = fp.parse("id='official' or id='example'");

    // Check all the line numbering from the parse tree
    // the or
    var opOr = parseTree;
    Assertions.assertEquals(1, opOr.getOpStart().getLine());
    Assertions.assertEquals(15, opOr.getOpStart().getColumn());
    Assertions.assertEquals("or", opOr.getOperation().toCode());

    var opLeftEquals = opOr.getGroup();
    var opRightEquals = opOr.getOpNext().getGroup();

    Assertions.assertEquals(1, opLeftEquals.getOpStart().getLine());
    Assertions.assertEquals(3, opLeftEquals.getOpStart().getColumn());
    Assertions.assertEquals("=", opLeftEquals.getOperation().toCode());

    Assertions.assertEquals(1, opRightEquals.getOpStart().getLine());
    Assertions.assertEquals(20, opRightEquals.getOpStart().getColumn());
    Assertions.assertEquals("=", opRightEquals.getOperation().toCode());

    // the left side "id='official'""
    Assertions.assertEquals("id", opLeftEquals.getName());
    var opLeftValue = opLeftEquals.getOpNext();
    Assertions.assertEquals(1, opLeftValue.getStart().getLine());
    Assertions.assertEquals(4, opLeftValue.getStart().getColumn());
    Assertions.assertEquals("official", opLeftValue.getConstant().toString());

    // the right side "id='example'"
    Assertions.assertEquals("id", opRightEquals.getName());
    var opRightValue = opRightEquals.getOpNext();
    Assertions.assertEquals(1, opRightValue.getStart().getLine());
    Assertions.assertEquals(21, opRightValue.getStart().getColumn());
    Assertions.assertEquals("example", opRightValue.getConstant().toString());
  }

  @Test
  void testFhirPathParserLexerIndexer() {
    var parseTree = fp.parse("name [0]  | smile ");

    // Check all the line numbering from the parse tree
    // the name
    var opName = parseTree;
    Assertions.assertEquals(1, opName.getStart().getLine());
    Assertions.assertEquals(1, opName.getStart().getColumn());
    Assertions.assertEquals("name", opName.getName());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Name, opName.getKind());
    Assertions.assertEquals(1, opName.getEnd().getLine());
    Assertions.assertEquals(5, opName.getEnd().getColumn());

    // the indexer
    var opIndexer = opName.getInner();
    Assertions.assertEquals(1, opIndexer.getStart().getLine());
    Assertions.assertEquals(6, opIndexer.getStart().getColumn());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Function.Item, opIndexer.getFunction());
    Assertions.assertEquals(1, opIndexer.getEnd().getLine());
    Assertions.assertEquals(9, opIndexer.getEnd().getColumn());

    // the pipe operator applies to the whole of "name [0]", not to the indexer
    Assertions.assertNull(opIndexer.getOperation());
    Assertions.assertEquals(1, opName.getOpStart().getLine());
    Assertions.assertEquals(11, opName.getOpStart().getColumn());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Operation.Union, opName.getOperation());
    Assertions.assertEquals(1, opName.getOpEnd().getLine());
    Assertions.assertEquals(12, opName.getOpEnd().getColumn());

    // the right side
    var opRight = opName.getOpNext();
    Assertions.assertEquals(1, opRight.getStart().getLine());
    Assertions.assertEquals(13, opRight.getStart().getColumn());
    Assertions.assertEquals("smile", opRight.getName());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Name, opRight.getKind());
    Assertions.assertEquals(1, opRight.getEnd().getLine());
    Assertions.assertEquals(18, opRight.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerOperator() {
    var parseTree = fp.parse("true in true   ");

    // Check all the line numbering from the parse tree
    // the name
    var opLeft = parseTree;
    Assertions.assertEquals(1, opLeft.getStart().getLine());
    Assertions.assertEquals(1, opLeft.getStart().getColumn());
    Assertions.assertEquals("true", opLeft.getConstant().primitiveValue());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, opLeft.getKind());
    Assertions.assertEquals(1, opLeft.getEnd().getLine());
    Assertions.assertEquals(5, opLeft.getEnd().getColumn());

    // the Operator itself
    Assertions.assertEquals(1, opLeft.getOpStart().getLine());
    Assertions.assertEquals(6, opLeft.getOpStart().getColumn());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Operation.In, opLeft.getOperation());
    Assertions.assertEquals(1, opLeft.getOpEnd().getLine());
    Assertions.assertEquals(8, opLeft.getOpEnd().getColumn());

    // the right side
    var opRight = opLeft.getOpNext();
    Assertions.assertEquals(1, opRight.getStart().getLine());
    Assertions.assertEquals(9, opRight.getStart().getColumn());
    Assertions.assertEquals("true", opRight.getConstant().primitiveValue());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, opRight.getKind());
    Assertions.assertEquals(1, opRight.getEnd().getLine());
    Assertions.assertEquals(13, opRight.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerConstantBoolean() {
    var parseTree = fp.parse(" true  ");

    // Check all the line numbering from the parse tree
    // the name
    var constantNode = parseTree;
    Assertions.assertEquals(1, constantNode.getStart().getLine());
    Assertions.assertEquals(2, constantNode.getStart().getColumn());
    Assertions.assertEquals("true", constantNode.getConstant().primitiveValue());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, constantNode.getKind());
    Assertions.assertEquals(1, constantNode.getEnd().getLine());
    Assertions.assertEquals(6, constantNode.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerConstantString() {
    var parseTree = fp.parse(" 'true'  ");

    // Check all the line numbering from the parse tree
    // the name
    var constantNode = parseTree;
    Assertions.assertEquals(1, constantNode.getStart().getLine());
    Assertions.assertEquals(2, constantNode.getStart().getColumn());
    Assertions.assertEquals("true", constantNode.getConstant().primitiveValue());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, constantNode.getKind());
    Assertions.assertEquals(1, constantNode.getEnd().getLine());
    Assertions.assertEquals(8, constantNode.getEnd().getColumn());
  }

  @Test
  void testFhirPathParserLexerConstantQuantity() {
    var parseTree = fp.parse(" 1 'a'  ");

    // Check all the line numbering from the parse tree
    // the name
    var constantNode = parseTree;
    Assertions.assertEquals(1, constantNode.getStart().getLine());
    Assertions.assertEquals(2, constantNode.getStart().getColumn());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, constantNode.getKind());
    Assertions.assertEquals(1, constantNode.getEnd().getLine());
    Assertions.assertEquals(7, constantNode.getEnd().getColumn());
    var quantity = (org.hl7.fhir.model.core.Quantity) constantNode.getConstant();
    Assertions.assertNotNull(quantity);
    Assertions.assertEquals(1.0f, quantity.getValue().floatValue());
    Assertions.assertEquals("a", quantity.getCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {"'abc'", "12", "1.5", "true", "5 'mg'", "3 days", "@2020-01-01", "%resource"})
  void testLiteralsAreFrozen(String expression) {
    Assertions.assertTrue(fp.parse(expression).getConstant().isFrozen());
  }

  @Test
  void testEvaluatingALiteralCannotChangeTheExpression() {
    var string = fp.parse("'abc'");
    var stringResult = (org.hl7.fhir.model.core.StringType) fp.evaluate((org.hl7.fhir.model.Base) null, string).get(0);
    Assertions.assertThrows(IllegalStateException.class, () -> stringResult.setValue("changed"));
    Assertions.assertEquals("abc", fp.evaluate((org.hl7.fhir.model.Base) null, string).get(0).primitiveValue());

    var quantity = fp.parse("5 'mg'");
    var quantityResult = (org.hl7.fhir.model.core.Quantity) fp.evaluate((org.hl7.fhir.model.Base) null, quantity).get(0);
    Assertions.assertThrows(IllegalStateException.class, () -> quantityResult.setCode("g"));
    Assertions.assertThrows(IllegalStateException.class, () -> quantityResult.getValueElement().setValue(6));
    Assertions.assertEquals("5 'mg'", quantity.toString());

    // a copy is the caller's own
    var copy = quantityResult.copy(org.hl7.fhir.model.Base.COPY_NOTHING);
    copy.setCode("g");
    Assertions.assertEquals("mg", quantityResult.getCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "(-5).abs() = 5", "(-(5 'mg')).abs() = 5 'mg'", "5 'mg' + 5 'mg' = 10 'mg'", "2 * 5 'mg' = 10 'mg'", "-(5 'mg') = 0 'mg' - 5 'mg'",
      "(5 'mg').lowBoundary() < 5 'mg'", "(5 'mg').highBoundary() > 5 'mg'", "@2020-01-01 + 3 days = @2020-01-04", "@T10:00:00 + 1 hour = @T11:00:00",
      "'abc'.replace('b', 'x') = 'axc'", "('a' | 'b' | 'a').count() = 2", "'5 \\'mg\\''.toQuantity() = 5 'mg'", "(1 | 2).aggregate($this + $total, 0) = 3",
      "'a'.type().name = 'String'", "(5 'mg').value = 5", "(5 'mg').comparator.empty()"})
  void testOperationsWorkOnFrozenLiterals(String expression) {
    var node = fp.parse(expression);
    // twice: the second evaluation uses the same literals
    Assertions.assertEquals("true", fp.evaluateToString(null, null, null, null, node), expression);
    Assertions.assertEquals("true", fp.evaluateToString(null, null, null, null, node), expression);
  }

  @Test
  void testFhirPathParserLexerConstantBooleanInBrackets() {
    var parseTree = fp.parse(" ( true ) ");

    // Check all the line numbering from the parse tree

    // the group
    var groupNode = parseTree;
    Assertions.assertEquals(1, groupNode.getStart().getLine());
    Assertions.assertEquals(2, groupNode.getStart().getColumn());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Group, groupNode.getKind());
    Assertions.assertEquals(1, groupNode.getEnd().getLine());
    Assertions.assertEquals(10, groupNode.getEnd().getColumn());

    // the name
    var constantNode = groupNode.getGroup();
    Assertions.assertEquals(1, constantNode.getStart().getLine());
    Assertions.assertEquals(4, constantNode.getStart().getColumn());
    Assertions.assertEquals("true", constantNode.getConstant().primitiveValue());
    Assertions.assertEquals(org.hl7.fhir.services.fhirpath.ExpressionNode.Kind.Constant, constantNode.getKind());
    Assertions.assertEquals(1, constantNode.getEnd().getLine());
    Assertions.assertEquals(8, constantNode.getEnd().getColumn());
  }

  @ParameterizedTest
  @ValueSource(strings = {"'\\u'", "'\\u00'", "'\\u004'", "'\\uZZZZ'", "'\\u-041'", "'\\u+041'"})
  void testInvalidUnicodeEscapeIsALexerError(String expression) {
    Assertions.assertThrows(FHIRLexerException.class, () -> fp.parse(expression));
  }

  @ParameterizedTest
  @ValueSource(strings = {"(", "a.", "where(", "a[", "iif(true, "})
  void testDeepNestingIsALexerError(String unit) {
    // 4000 levels would overflow the stack without the parser's depth guard
    String expression = unit.repeat(4000) + "true";
    FHIRLexerException e = Assertions.assertThrows(FHIRLexerException.class, () -> fp.parse(expression));
    Assertions.assertTrue(e.getMessage().contains("nested too deeply"), e.getMessage());
  }

  @Test
  void testModerateNestingIsFine() {
    Assertions.assertNotNull(fp.parse("(".repeat(40) + "true" + ")".repeat(40)));
    Assertions.assertNotNull(fp.parse("a" + ".a".repeat(40)));
  }

  // each of these used to escape the parser as an unchecked runtime exception (NPE / StringIndexOutOfBounds / NumberFormat)
  @ParameterizedTest
  @ValueSource(strings = {"a[1", "a[a", "{", "a {", "%`", "%`abc", "a -", "(--", "(-+", "--5", "/*/", "a /* unfinished"})
  void testMalformedExpressionIsALexerError(String expression) {
    Assertions.assertThrows(FHIRLexerException.class, () -> fp.parse(expression));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "a.where(b = {})", "a /* comment */ .b", "a /**/ .b", "%`vs-x`", "a - 1", "-1", "a[0]"})
  void testNearMissesStillParse(String expression) {
    Assertions.assertNotNull(fp.parse(expression));
  }
}
