package org.hl7.fhir.validation.instance.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class FHIRPathExpressionFixerTest {

  private static final String ELD19 = "path.matches('^[^\\\\s\\\\.,:;\\\\\\'\"\\\\/|?!@#$%&*()\\\\[\\\\]{}]{1,64}(\\\\.[^\\\\s\\\\.,:;\\\\\\'\"\\\\/|?!@#$%&*()\\\\[\\\\]{}]{1,64}(\\\\[x\\\\])?(\\\\:[^\\\\s\\\\.]+)?)*$')";
  private static final String R4_OFFSET = "offset.empty() or (when.exists() and ((when in ('C' | 'CM' | 'CD' | 'CV')).not()))";
  private static final String R4_OFFSET_FIXED = "offset.empty() or (when.exists() and when.select($this in ('C' | 'CM' | 'CD' | 'CV')).allFalse())";
  private static final String REF1_R4 = "reference.startsWith('#').not() or (reference.substring(1).trace('url') in %rootResource.contained.id.trace('ids'))";
  private static final String REF1_R5 = REF1_R4 + " or (reference='#' and %rootResource!=%resource)";
  private static final String REF1_R5_FIXED = "reference.exists() implies (reference = '#/' or " + REF1_R4 + " or (reference='#' and (%rootResource!=%resource or %resource is Provenance)))";
  private static final String PROB = "probability is decimal implies (probability as decimal) <= 100";
  private static final String PROB_FIXED = "(probability.exists() and (probability is decimal)) implies ((probability as decimal) <= 100)";

  static Stream<Arguments> cases() {
    return Stream.of(
      // expression only
      Arguments.of("telecom or endpoint", null, "4.0.1", "telecom.exists() or endpoint.exists()"),
      Arguments.of("telecom or endpoint", "org-1", "5.0.0", "telecom.exists() or endpoint.exists()"),
      Arguments.of("hasValue() or (children().count() > id.count())", "ele-1", "4.0.1", "hasValue() or (children().count() > id.count())"),
      Arguments.of("", "ele-1", "4.0.1", ""),
      // first rule wins for ref-1 (the later R3 variant is shadowed)
      Arguments.of(REF1_R4, "ref-1", "3.0.2", "reference.exists() implies (reference = '#' or reference = '#/' or (" + REF1_R4 + "))"),
      // both published forms of the R5 ref-1 get the same fix, which allows '#' in a Provenance
      Arguments.of(REF1_R5, "ref-1", "5.0.0", REF1_R5_FIXED),
      Arguments.of("reference.exists()  implies (" + REF1_R5 + ")", "ref-1", "5.0.0", REF1_R5_FIXED),
      // first rule wins for name.matches
      Arguments.of("name.matches('[A-Z]([A-Za-z0-9_]){0,254}')", "cnl-0", "5.0.0", "name.exists() implies name.matches('^[A-Z]([A-Za-z0-9_]){0,254}$')"),
      // version dependent
      Arguments.of("x", "opd-3", "5.0.0", "targetProfile.exists() implies (type = 'Reference' or type = 'canonical' or type.memberOf('http://hl7.org/fhir/ValueSet/all-resource-types'))"),
      Arguments.of("x", "opd-3", "4.3.0", "targetProfile.exists() implies (type = 'Reference' or type = 'canonical' or type.memberOf('http://hl7.org/fhir/ValueSet/resource-types'))"),
      Arguments.of("x", "opd-3", "3.0.2", "x"),
      Arguments.of(R4_OFFSET, "tim-9", "4.0.1", R4_OFFSET_FIXED),
      Arguments.of(R4_OFFSET, "tim-9", "5.0.0", R4_OFFSET),
      Arguments.of("x", "eld-19", "4.0.1", ELD19),
      Arguments.of("x", "eld-19", "5.0.0", "x"),
      // que-7 is another rule before R4, and is left alone there
      Arguments.of("hasAnswer.exists() xor answer.exists()", "que-7", "3.0.2", "hasAnswer.exists() xor answer.exists()"),
      Arguments.of("operator = 'exists' implies (answer is Boolean)", "que-7", "4.0.1", "operator = 'exists' implies (answer is boolean)"),
      // per-1 before R5 gets the expression of R5, and inv-1 on Task the same repair
      Arguments.of("start.hasValue().not() or end.hasValue().not() or (start <= end)", "per-1", "4.0.1", "start.hasValue().not() or end.hasValue().not() or (start.lowBoundary() <= end.highBoundary())"),
      Arguments.of("start.empty() or end.empty() or (start <= end)", "per-1", "3.0.2", "start.hasValue().not() or end.hasValue().not() or (start.lowBoundary() <= end.highBoundary())"),
      Arguments.of("lastModified.exists().not() or authoredOn.exists().not() or lastModified >= authoredOn", "inv-1", "5.0.0", "lastModified.exists().not() or authoredOn.exists().not() or lastModified.highBoundary() >= authoredOn.lowBoundary()"),
      // vs-1 is fixed by its text, whatever profile it is in
      Arguments.of("($this as dateTime).toString().length() >= 8", "vs-1", "5.0.0", "$this is dateTime implies $this.toString().length() >= 10"),
      Arguments.of("practitioner or organization or healthcareService or location", "us-core-13", "4.0.1", "practitioner.exists() or organization.exists() or healthcareService.exists() or location.exists()"),
      // key rules
      Arguments.of("htmlChecks()", "txt-2", "4.0.1", "htmlChecks2()"),
      Arguments.of("text.`div`.exists()", "dom-6", "5.0.0", "(%rootResource != $this) or text.`div`.exists()"),
      Arguments.of("probability is decimal implies probability.as(decimal) <= 100", "ras-2", "3.0.2", "probability.empty() or (probability is decimal implies probability.as(decimal) <= 100)"),
      Arguments.of("probability is decimal implies probability.as(decimal) <= 100", null, "3.0.2", "probability is decimal implies probability.as(decimal) <= 100"),
      // precedence between key and expression rules is as per the original if-chain
      Arguments.of(PROB, "txt-2", "4.0.1", PROB_FIXED),
      Arguments.of("telecom or endpoint", "txt-2", "4.0.1", "htmlChecks2()"),
      Arguments.of(REF1_R4, "eld-19", "4.0.1", "reference.exists() implies (reference = '#' or reference = '#/' or (" + REF1_R4 + "))"),
      Arguments.of(R4_OFFSET, "eld-19", "4.0.1", R4_OFFSET_FIXED),
      Arguments.of("telecom or endpoint", "eld-19", "4.0.1", ELD19),
      Arguments.of("telecom or endpoint", "eld-19", "5.0.0", "telecom.exists() or endpoint.exists()"),
      Arguments.of(PROB, "opd-3", "5.0.0", "targetProfile.exists() implies (type = 'Reference' or type = 'canonical' or type.memberOf('http://hl7.org/fhir/ValueSet/all-resource-types'))")
    );
  }

  @ParameterizedTest
  @MethodSource("cases")
  void testFixExpr(String expr, String key, String version, String expected) {
    assertEquals(expected, FHIRPathExpressionFixer.fixExpr(expr, key, version));
  }

  @Test
  void testUnchangedExpressionIsSameInstance() {
    String expr = new String("hasValue() or (children().count() > id.count())");
    assertSame(expr, FHIRPathExpressionFixer.fixExpr(expr, "ele-1", "4.0.1"));
  }

  /** the regex for decimal in R5 was published with a brace too many: it's used without it */
  @Test
  void testDecimalRegex() {
    String regex = FHIRPathExpressionFixer.fixRegex("-?(0|[1-9][0-9]{0,17})(\\.[0-9]{1,17})?([eE][+-]?[0-9]{1,9}})?");
    for (String ok : new String[] {"1", "-1.5", "1e5", "1e05", "1E+02", "1e-05", "1e+0", "1e-0", "1.5E123456789"}) {
      org.junit.jupiter.api.Assertions.assertTrue(ok.matches(regex), ok);
    }
    for (String bad : new String[] {"1e", "1e+", "1e5}", "1.5E1234567890", "01", "1."}) {
      org.junit.jupiter.api.Assertions.assertFalse(bad.matches(regex), bad);
    }
    assertNull(FHIRPathExpressionFixer.fixRegex(null));
    assertEquals("[a-z]+", FHIRPathExpressionFixer.fixRegex("[a-z]+"));
  }

  @Test
  void testNullExpression() {
    assertNull(FHIRPathExpressionFixer.fixExpr(null, "ele-1", "4.0.1"));
    assertEquals("htmlChecks2()", FHIRPathExpressionFixer.fixExpr(null, "txt-2", "4.0.1"));
  }
}
