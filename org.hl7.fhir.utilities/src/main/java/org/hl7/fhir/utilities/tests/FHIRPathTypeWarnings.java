package org.hl7.fhir.utilities.tests;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.ParserConfigurationException;

import org.hl7.fhir.utilities.xml.XMLUtil;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

/**
 * The static type warnings that the tests in a FHIRPath test suite (fhir-test-cases {v}/fhirpath/tests-fhir-{v}.xml)
 * should produce when they're checked, from the suite's companion file, tests-fhir-{v}-warnings.xml (core #2644): for
 * each named test, the warnings it should produce, as text. A test that isn't listed should produce none.
 */
public class FHIRPathTypeWarnings {

  private final Map<String, List<String>> warnings = new HashMap<>();

  /** @param version the suite: r4, r4b, r5, r6 */
  public static FHIRPathTypeWarnings load(String version) throws IOException, ParserConfigurationException, SAXException {
    return new FHIRPathTypeWarnings(BaseTestingUtilities.loadTestResource(version, "fhirpath", "tests-fhir-" + version + "-warnings.xml"));
  }

  public FHIRPathTypeWarnings(String xml) throws IOException, ParserConfigurationException, SAXException {
    for (Element test = XMLUtil.getFirstChild(XMLUtil.parseToDom(xml).getDocumentElement()); test != null; test = XMLUtil.getNextSibling(test)) {
      List<String> list = new ArrayList<>();
      for (Element w = XMLUtil.getFirstChild(test); w != null; w = XMLUtil.getNextSibling(w)) {
        list.add(w.getTextContent());
      }
      warnings.put(test.getAttribute("name"), list);
    }
  }

  /** The warnings the named test should produce (none, if it isn't listed) */
  public List<String> expected(String testName) {
    return warnings.getOrDefault(testName, new ArrayList<>());
  }
}
