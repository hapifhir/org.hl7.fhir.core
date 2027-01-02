package org.hl7.fhir.model.utilities;

import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.ValueSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The version of SNOMED CT that an implicit SNOMED CT value set is for: from its url, and from the
 * expansion parameters
 */
class ImplicitValueSetsTests {

  private static final String SCT = "http://snomed.info/sct";
  private static final String US = SCT+"/731000124108";
  private static final String US_DATED = US+"/version/20250301";
  private static final String AU = SCT+"/32506021000036107";

  private Parameters params(String name, String version) {
    Parameters p = new Parameters();
    if (name != null) {
      p.addParameter(name, new CanonicalType(SCT+"|"+version));
    }
    return p;
  }

  private void check(Parameters p, String url, String expectedUrl, String expectedVersion) {
    ValueSet vs = new ImplicitValueSets(p).generateImplicitValueSet(url);
    assertNotNull(vs);
    assertEquals(expectedUrl, vs.getUrl());
    assertEquals(expectedVersion, vs.getVersion());
    assertEquals(SCT, vs.getCompose().getIncludeFirstRep().getSystem());
    assertEquals(expectedVersion, vs.getCompose().getIncludeFirstRep().getVersion());
    assertEquals(expectedVersion, new ImplicitValueSets(p).versionForSCTValueSet(url));
  }

  @Test
  void testNoEdition() {
    check(params(null, null), SCT+"?fhir_vs", SCT+"?fhir_vs", null);
    check(null, SCT+"?fhir_vs=isa/64572001", SCT+"?fhir_vs=isa/64572001", null);
  }

  @Test
  void testSystemVersionIsNotPutOnTheValueSet() {
    // the server applies system-version to an include with no version
    check(params("system-version", US), SCT+"?fhir_vs", SCT+"?fhir_vs", null);
  }

  @Test
  void testEditionInUrl() {
    check(params(null, null), US+"?fhir_vs", US+"?fhir_vs", US);
    check(params(null, null), US+"?fhir_vs=isa/64572001", US+"?fhir_vs=isa/64572001", US);
    check(params(null, null), US+"?fhir_vs=refset", US+"?fhir_vs=refset", US);
    check(params(null, null), US+"?fhir_vs=refset/734138000", US+"?fhir_vs=refset/734138000", US);
    check(params(null, null), US_DATED+"?fhir_vs", US_DATED+"?fhir_vs", US_DATED);
  }

  @Test
  void testVersionAfterUrl() {
    check(params(null, null), SCT+"?fhir_vs|"+US, SCT+"?fhir_vs", US);
    check(params(null, null), SCT+"?fhir_vs=isa/64572001|"+US_DATED, SCT+"?fhir_vs=isa/64572001", US_DATED);
    // the url says which edition, whatever comes after it
    check(params(null, null), US+"?fhir_vs|"+AU, US+"?fhir_vs", US);
  }

  @Test
  void testSystemVersionOfTheSameEdition() {
    check(params("system-version", US_DATED), US+"?fhir_vs", US+"?fhir_vs", US_DATED);
    check(params("system-version", AU), US+"?fhir_vs", US+"?fhir_vs", US);
    // 7310001241080 is another edition, not a version of 731000124108
    check(params("system-version", US+"0"), US+"?fhir_vs", US+"?fhir_vs", US);
  }

  @Test
  void testForceSystemVersion() {
    check(params("force-system-version", AU), US+"?fhir_vs", US+"?fhir_vs", AU);
    check(params("force-system-version", AU), SCT+"?fhir_vs=isa/64572001", SCT+"?fhir_vs=isa/64572001", AU);
    Parameters p = params("system-version", US_DATED);
    p.addParameter("force-system-version", new CanonicalType(SCT+"|"+AU));
    check(p, US+"?fhir_vs", US+"?fhir_vs", AU);
  }

  @Test
  void testCallerVersion() {
    ImplicitValueSets ivs = new ImplicitValueSets(params(null, null));
    assertEquals(AU, ivs.generateImplicitValueSet(SCT+"?fhir_vs", AU).getCompose().getIncludeFirstRep().getVersion());
    assertEquals(US, ivs.generateImplicitValueSet(US+"?fhir_vs", AU).getCompose().getIncludeFirstRep().getVersion());
  }

  private void checkEcl(String url, String expectedUrl, String expectedVersion, String expectedEcl) {
    check(params(null, null), url, expectedUrl, expectedVersion);
    ValueSet vs = new ImplicitValueSets(null).generateImplicitValueSet(url);
    assertEquals(1, vs.getCompose().getIncludeFirstRep().getFilterList().size());
    assertEquals("constraint", vs.getCompose().getIncludeFirstRep().getFilterFirstRep().getProperty());
    assertEquals("=", vs.getCompose().getIncludeFirstRep().getFilterFirstRep().getOp().toCode());
    assertEquals(expectedEcl, vs.getCompose().getIncludeFirstRep().getFilterFirstRep().getValue());
  }

  @Test
  void testExpressionConstraint() {
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002", SCT+"?fhir_vs=ecl/<<365581002", null, "<<365581002");
    checkEcl(SCT+"?fhir_vs=ecl/%3C%3C365581002", SCT+"?fhir_vs=ecl/%3C%3C365581002", null, "<<365581002");
    checkEcl(SCT+"?fhir_vs=ecl/%3C%20404684003%20%3A%20363698007%20%3D%20%3C%3C%2039057004", SCT+"?fhir_vs=ecl/%3C%20404684003%20%3A%20363698007%20%3D%20%3C%3C%2039057004", null, "< 404684003 : 363698007 = << 39057004");
    checkEcl(US+"?fhir_vs=ecl/<<365581002", US+"?fhir_vs=ecl/<<365581002", US, "<<365581002");
    // a + is not a space, and what isn't validly escaped is used as it is
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002:[1..3]363698007=#+3", SCT+"?fhir_vs=ecl/<<365581002:[1..3]363698007=#+3", null, "<<365581002:[1..3]363698007=#+3");
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002%ZZ", SCT+"?fhir_vs=ecl/<<365581002%ZZ", null, "<<365581002%ZZ");
  }

  @Test
  void testExpressionConstraintWithTerms() {
    // the | around a term is not the start of a version
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002 |Finding of marital status|", SCT+"?fhir_vs=ecl/<<365581002 |Finding of marital status|", null, "<<365581002 |Finding of marital status|");
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002 |Finding of marital status||"+US_DATED, SCT+"?fhir_vs=ecl/<<365581002 |Finding of marital status|", US_DATED, "<<365581002 |Finding of marital status|");
    checkEcl(SCT+"?fhir_vs=ecl/<<365581002|"+US, SCT+"?fhir_vs=ecl/<<365581002", US, "<<365581002");
  }

  @Test
  void testNoExpressionConstraint() {
    ImplicitValueSets ivs = new ImplicitValueSets(params(null, null));
    assertNull(ivs.generateImplicitValueSet(SCT+"?fhir_vs=ecl/"));
    assertNull(ivs.generateImplicitValueSet(SCT+"?fhir_vs=ecl/%20%20"));
  }

  @Test
  void testNotAValueSet() {
    ImplicitValueSets ivs = new ImplicitValueSets(params(null, null));
    assertNull(ivs.generateImplicitValueSet(SCT));
    assertNull(ivs.generateImplicitValueSet(US+"?fhir_vs=unknown"));
    assertFalse(ivs.isImplicitSCTValueSet(US));
  }
}
