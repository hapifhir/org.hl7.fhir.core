package org.hl7.fhir.standalone.terminology;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.DateTimeType;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * memberOf() against a value set whose code system isn't available (core #2664): the answer comes from the
 * value set's expansion, and it's the same whether the code is a Coding, a code, or a CodeableConcept, and
 * whether memberOf is the function or the operator. When nothing can answer, memberOf is empty, not false.
 *
 * The value sets:
 * - a compose and the expansion made from it (WHO SMART Guidelines style): the expansion answers
 * - only an expansion (a stored expansion, made with the default parameters, so it answers a plain request)
 * - a compose and only part of an expansion (paged): it can't answer, so there's no answer
 * - only a compose: there's no answer
 * - a code system that is available: the usual answers
 * - a code system that is available, and an expansion that disagrees with the compose: the compose overrides it
 * - a compose with a modifier extension (which isn't understood), and an expansion: the expansion answers
 * - a modifier extension outside the compose: the value set can't be used, so there's no answer
 * - a value set that can't be found: there's no answer
 */
class MemberOfExpansionTests {

  private static final String CS_URL = "http://example.org/fhir/CodeSystem/not-loaded";
  private static final String VS_COMPOSE_URL = "http://example.org/fhir/ValueSet/compose-and-expansion";
  private static final String VS_EXPANSION_URL = "http://example.org/fhir/ValueSet/expansion-only";
  private static final String VS_PAGED_URL = "http://example.org/fhir/ValueSet/compose-and-paged-expansion";
  private static final String VS_COMPOSE_ONLY_URL = "http://example.org/fhir/ValueSet/compose-only";
  private static final String KNOWN_CS_URL = "http://example.org/fhir/CodeSystem/loaded";
  private static final String VS_KNOWN_URL = "http://example.org/fhir/ValueSet/loaded";
  private static final String VS_KNOWN_STALE_URL = "http://example.org/fhir/ValueSet/loaded-stale-expansion";
  private static final String VS_COMPOSE_MODIFIER_URL = "http://example.org/fhir/ValueSet/compose-modifier";
  private static final String VS_EXPANSION_MODIFIER_URL = "http://example.org/fhir/ValueSet/expansion-modifier";
  private static final String VS_MISSING_URL = "http://example.org/fhir/ValueSet/not-there";

  private static SimpleWorkerContext ctxt;

  @BeforeAll
  static void setUp() throws Exception {
    ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    ctxt.setCanRunWithoutTerminology(true);

    ValueSet vs = valueSet(VS_COMPOSE_URL);
    vs.getCompose().addInclude().setSystem(CS_URL).addConcept().setCode("c1");
    vs.getCompose().getIncludeFirstRep().addConcept().setCode("c2");
    ctxt.cacheResource(vs);

    ctxt.cacheResource(valueSet(VS_EXPANSION_URL));

    ValueSet paged = valueSet(VS_PAGED_URL);
    paged.getCompose().addInclude().setSystem(CS_URL);
    paged.getExpansion().setTotal(10).setOffset(0);
    ctxt.cacheResource(paged);

    ValueSet composeOnly = new ValueSet();
    composeOnly.setUrl(VS_COMPOSE_ONLY_URL);
    composeOnly.setVersion("1");
    composeOnly.setStatus(PublicationStatus.ACTIVE);
    composeOnly.getCompose().addInclude().setSystem(CS_URL).addConcept().setCode("c1");
    composeOnly.getCompose().getIncludeFirstRep().addConcept().setCode("c2");
    ctxt.cacheResource(composeOnly);

    CodeSystem cs = new CodeSystem();
    cs.setUrl(KNOWN_CS_URL);
    cs.setVersion("1");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("c1").setDisplay("Code 1");
    cs.addConcept().setCode("c2").setDisplay("Code 2");
    cs.addConcept().setCode("c3").setDisplay("Code 3");
    ctxt.cacheResource(cs);
    ValueSet known = new ValueSet();
    known.setUrl(VS_KNOWN_URL);
    known.setVersion("1");
    known.setStatus(PublicationStatus.ACTIVE);
    known.getCompose().addInclude().setSystem(KNOWN_CS_URL).addConcept().setCode("c1");
    known.getCompose().getIncludeFirstRep().addConcept().setCode("c2");
    ctxt.cacheResource(known);

    ValueSet stale = new ValueSet();
    stale.setUrl(VS_KNOWN_STALE_URL);
    stale.setVersion("1");
    stale.setStatus(PublicationStatus.ACTIVE);
    stale.getCompose().addInclude().setSystem(KNOWN_CS_URL).addConcept().setCode("c1");
    stale.getCompose().getIncludeFirstRep().addConcept().setCode("c2");
    stale.getExpansion().setIdentifier("urn:uuid:stale").setTimestampElement(new DateTimeType("2026-01-01"));
    stale.getExpansion().addContains().setSystem(KNOWN_CS_URL).setCode("c1").setDisplay("Code 1");
    stale.getExpansion().addContains().setSystem(KNOWN_CS_URL).setCode("c3").setDisplay("Code 3");
    ctxt.cacheResource(stale);

    ValueSet composeModifier = staleLike(VS_COMPOSE_MODIFIER_URL);
    composeModifier.getCompose().getIncludeFirstRep().addModifierExtension().setUrl("http://example.org/fhir/StructureDefinition/not-understood").setValue(new StringType("x"));
    ctxt.cacheResource(composeModifier);

    ValueSet expansionModifier = staleLike(VS_EXPANSION_MODIFIER_URL);
    expansionModifier.getExpansion().getContainsFirstRep().addModifierExtension().setUrl("http://example.org/fhir/StructureDefinition/not-understood").setValue(new StringType("x"));
    ctxt.cacheResource(expansionModifier);
  }

  // compose: c1, c2 from the code system that is available; expansion: c1, c3
  private static ValueSet staleLike(String url) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setVersion("1");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(KNOWN_CS_URL).addConcept().setCode("c1");
    vs.getCompose().getIncludeFirstRep().addConcept().setCode("c2");
    vs.getExpansion().setIdentifier("urn:uuid:" + url.hashCode()).setTimestampElement(new DateTimeType("2026-01-01"));
    vs.getExpansion().addContains().setSystem(KNOWN_CS_URL).setCode("c1").setDisplay("Code 1");
    vs.getExpansion().addContains().setSystem(KNOWN_CS_URL).setCode("c3").setDisplay("Code 3");
    return vs;
  }

  private static ValueSet valueSet(String url) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setVersion("1");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getExpansion().setIdentifier("urn:uuid:" + url.hashCode()).setTimestampElement(new DateTimeType("2026-01-01"));
    vs.getExpansion().addContains().setSystem(CS_URL).setCode("c1").setDisplay("Code 1");
    vs.getExpansion().addContains().setSystem(CS_URL).setCode("c2").setDisplay("Code 2");
    return vs;
  }

  // the value set, the code system, the code, and memberOf's answer
  private static Stream<Arguments> cases() {
    return Stream.of(
      Arguments.of(VS_COMPOSE_URL, CS_URL, "c1", "true"),
      Arguments.of(VS_COMPOSE_URL, CS_URL, "c2", "true"),
      Arguments.of(VS_COMPOSE_URL, CS_URL, "c3", "false"),
      Arguments.of(VS_EXPANSION_URL, CS_URL, "c1", "true"),
      Arguments.of(VS_EXPANSION_URL, CS_URL, "c2", "true"),
      Arguments.of(VS_EXPANSION_URL, CS_URL, "c3", "false"),
      Arguments.of(VS_PAGED_URL, CS_URL, "c1", "{}"),
      Arguments.of(VS_PAGED_URL, CS_URL, "c3", "{}"),
      Arguments.of(VS_COMPOSE_ONLY_URL, CS_URL, "c1", "{}"),
      Arguments.of(VS_COMPOSE_ONLY_URL, CS_URL, "c3", "{}"),
      Arguments.of(VS_KNOWN_URL, KNOWN_CS_URL, "c1", "true"),
      Arguments.of(VS_KNOWN_URL, KNOWN_CS_URL, "c3", "false"),
      Arguments.of(VS_KNOWN_STALE_URL, KNOWN_CS_URL, "c1", "true"),
      Arguments.of(VS_KNOWN_STALE_URL, KNOWN_CS_URL, "c2", "true"),
      Arguments.of(VS_KNOWN_STALE_URL, KNOWN_CS_URL, "c3", "false"),
      Arguments.of(VS_COMPOSE_MODIFIER_URL, KNOWN_CS_URL, "c1", "true"),
      Arguments.of(VS_COMPOSE_MODIFIER_URL, KNOWN_CS_URL, "c2", "false"),
      Arguments.of(VS_COMPOSE_MODIFIER_URL, KNOWN_CS_URL, "c3", "true"),
      Arguments.of(VS_EXPANSION_MODIFIER_URL, KNOWN_CS_URL, "c1", "{}"),
      Arguments.of(VS_MISSING_URL, CS_URL, "c1", "{}")
    );
  }

  private static String eval(Base focus, String expression) {
    FHIRPathEngine fpe = new FHIRPathEngine(ctxt);
    List<Base> res = fpe.evaluate(focus, fpe.parse(expression));
    return res.isEmpty() ? "{}" : res.size() == 1 ? res.get(0).primitiveValue() : res.toString();
  }

  @ParameterizedTest(name = "Coding {2} in {0}")
  @MethodSource("cases")
  void coding(String vs, String system, String code, String expected) {
    assertEquals(expected, eval(new Coding(system, code, null), "memberOf('" + vs + "')"));
  }

  @ParameterizedTest(name = "code {2} in {0}")
  @MethodSource("cases")
  void code(String vs, String system, String code, String expected) {
    assertEquals(expected, eval(new CodeType(code), "memberOf('" + vs + "')"));
  }

  @ParameterizedTest(name = "CodeableConcept {2} in {0}")
  @MethodSource("cases")
  void codeableConcept(String vs, String system, String code, String expected) {
    assertEquals(expected, eval(new CodeableConcept().addCoding(new Coding(system, code, null)), "memberOf('" + vs + "')"));
  }

  @ParameterizedTest(name = "Coding {2} memberOf {0} (operator)")
  @MethodSource("cases")
  void codingOperator(String vs, String system, String code, String expected) {
    assertEquals(expected, eval(new Coding(system, code, null), "$this memberOf '" + vs + "'"));
  }

  @ParameterizedTest(name = "CodeableConcept {2} memberOf {0} (operator)")
  @MethodSource("cases")
  void codeableConceptOperator(String vs, String system, String code, String expected) {
    assertEquals(expected, eval(new CodeableConcept().addCoding(new Coding(system, code, null)), "$this memberOf '" + vs + "'"));
  }
}
