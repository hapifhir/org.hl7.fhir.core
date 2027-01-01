package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.ActorDefinition;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CompartmentDefinition;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.Requirements;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.services.context.IOIDServices;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a sealed context shares with its copies stays as it was, whatever is done to a copy; and what can still be set
 * on a sealed context is still looked after
 */
class SealedContextCopyTests {

  private static final String URL = "http://example.org/CodeSystem/copy-test";

  private SimpleWorkerContext context;

  @BeforeEach
  void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = new SimpleWorkerContext(TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0")));
    context.setAllowLoadingDuplicates(true);
  }

  private static CodeSystem codeSystem(String title) {
    CodeSystem cs = new CodeSystem();
    cs.setId("copy-test");
    cs.setUrl(URL);
    cs.setVersion("1.0.0");
    cs.setTitle(title);
    cs.setContent(org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("a");
    return cs;
  }

  @Test
  void replacingAResourceInACopyLeavesTheSealedOriginalAlone() throws Exception {
    context.cacheResource(codeSystem("original"));
    context.seal();
    CodeSystem original = context.fetchCodeSystem(URL);
    assertTrue(original.isFrozen());

    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertSame(original, copy.fetchCodeSystem(URL), "a copy shares the resources of what it was copied from");
    copy.cacheResource(codeSystem("replacement")); // the same id, url and version
    assertEquals("replacement", copy.fetchCodeSystem(URL).getTitle());
    assertFalse(copy.fetchCodeSystem(URL).isFrozen(), "the copy isn't sealed");

    assertSame(original, context.fetchCodeSystem(URL));
    assertEquals("original", context.fetchCodeSystem(URL).getTitle());

    // and when the copy is sealed too, and then replaces it again
    copy.seal();
    copy.cacheResource(codeSystem("again"));
    assertEquals("again", copy.fetchCodeSystem(URL).getTitle());
    assertTrue(copy.fetchCodeSystem(URL).isFrozen());
    assertEquals("original", context.fetchCodeSystem(URL).getTitle());
  }

  private <T extends CanonicalResource> void checkIsCopied(T r, Class<T> class_) throws Exception {
    String url = "http://example.org/" + r.fhirType() + "/copy-test";
    r.setId("copy-test");
    r.setUrl(url);
    context.cacheResource(r);
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertSame(r, copy.fetchResource(class_, url));
    assertTrue(copy.fetchResourcesByType(class_).contains(r));
  }

  @Test
  void aCopyHasTheActorsCompartmentsAndRequirements() throws Exception {
    checkIsCopied(new ActorDefinition(), ActorDefinition.class);
    checkIsCopied(new CompartmentDefinition(), CompartmentDefinition.class);
    checkIsCopied(new Requirements(), Requirements.class);
  }

  private static String parameter(Parameters p, String name) {
    for (ParametersParameterComponent pp : p.getParameterList()) {
      if (name.equals(pp.getName())) {
        return pp.getValue().primitiveValue();
      }
    }
    return null;
  }

  @Test
  void theDisplayLanguageIsAddedWhenTheExpansionParametersAreReplaced() throws Exception {
    context.setExpansionParameters(new Parameters());
    context.setLocale(Locale.GERMAN);
    context.seal();
    assertEquals("de", parameter(context.getExpansionParameters(), "defaultDisplayLanguage"));

    Parameters replacement = new Parameters();
    replacement.addParameter().setName("other").setValue(new StringType("x"));
    context.setExpansionParameters(replacement);
    assertEquals("de", parameter(context.getExpansionParameters(), "defaultDisplayLanguage"));
    assertEquals("x", parameter(context.getExpansionParameters(), "other"));
    assertNull(parameter(replacement, "defaultDisplayLanguage"), "what was passed in isn't changed");

    // so setting the locale again (the validation engine does, for every validator) changes nothing at all
    Parameters before = context.getExpansionParametersForCacheToken();
    context.setLocale(Locale.GERMAN);
    assertSame(before, context.getExpansionParametersForCacheToken());

    // one that the user set is left alone
    Parameters users = new Parameters();
    users.addParameter().setName("displayLanguage").setValue(new StringType("fr"));
    context.setExpansionParameters(users);
    context.setLocale(Locale.GERMAN);
    assertEquals("fr", parameter(context.getExpansionParameters(), "displayLanguage"));
    assertNull(parameter(context.getExpansionParameters(), "defaultDisplayLanguage"));
  }

  @Test
  void aCodeSystemIsFoundByItsOIDWithOrWithoutThePrefix() {
    CodeSystem cs = codeSystem("oid");
    cs.addIdentifier().setSystem("urn:ietf:rfc:3986").setValue("urn:oid:1.2.840.99999.7.1");
    context.cacheResource(cs);
    assertEquals(URL, IOIDServices.codeSystemForOid(context, "1.2.840.99999.7.1"));
    assertEquals(URL, IOIDServices.codeSystemForOid(context, "urn:oid:1.2.840.99999.7.1"));
    assertNull(IOIDServices.codeSystemForOid(context, "1.2.840.99999.7.2"));
    assertNull(IOIDServices.codeSystemForOid(context, null));
    // a v2 table OID is not the OID of the table's code system, and isn't resolved to it
    assertNull(IOIDServices.codeSystemForOid(context, "2.16.840.1.113883.12.1"));
    // with no context to ask, what is known anyway
    assertEquals("http://loinc.org", IOIDServices.codeSystemForOid(null, "2.16.840.1.113883.6.1"));
    assertEquals("http://loinc.org", IOIDServices.codeSystemForOid(null, "urn:oid:2.16.840.1.113883.6.1"));
    assertNull(IOIDServices.codeSystemForOid(null, "1.2.840.99999.7.1"));
  }
}
