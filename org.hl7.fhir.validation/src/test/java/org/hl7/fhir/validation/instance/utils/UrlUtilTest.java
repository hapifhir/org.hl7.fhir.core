package org.hl7.fhir.validation.instance.utils;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class UrlUtilTest {
  private IWorkerContext context;

  public UrlUtilTest() {
    context = TestingUtilities.getSharedWorkerContext();
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "data:text/plain,FHIR",
    "data:,Hello%2C%20World%21",
    "data:text/plain;base64,SGVsbG8sIFdvcmxkIQ==",
    "data:text/plain;charset=UTF-8,FHIR",
    "data:application/octet-stream;base64,RkhJUg==",
    "data:application/octet-stream;base64,RkhJUg%3D%3D", // percent encoded padding
    "data:application/octet-stream;base64,Rk%2BJ%2FA==",
    "data:text/plain;base64,SGVsbG8sIFdv%0D%0AcmxkIQ==", // percent encoded line break
    "data:image/svg+xml;base64,PHN2Zy8+#icon",
    "data:image/svg+xml;base64,PHN2Zy8+#xywh=0,0,10,10", // commas in the fragment
    "data:image/svg+xml;base64,PHN2Zy8+#a%20b/c?d",
    "data:image/svg+xml;base64,PHN2Zy8+#", // an empty fragment
    "http://hl7.org/fhir",
    "https://hl7.org/fhir",
    "https://en.wikipedia.org/w/index.php?title=Fast_Healthcare_Interoperability_Resources",
  })
  public void testValidUrl(String url) {
    assertNull(UrlUtil.checkValidUrl(url, context));
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "",
    "data:text/plain", // Actual data is missing
    "data:application/octet-stream;base64", // Actual data is missing
    "data:application/octet-stream;base64,A==", // Improperly padded base64 data
    "data:application/octet-stream;base64,A(B=", // Invalid character in the default encoding
    "data:application/octet-stream;base64,QQ==QQ==", // Padding in the middle
    "data:application/octet-stream;base64,QUJD*",
    "data:application/octet-stream;base64,QUJD%2A",
    "data:application/octet-stream;base64,QUJD%",
    "data:application/octet-stream;base64,%\uFF14\uFF11AAA", // the digits of an escape are ASCII
    "data:application/octet-stream;base64,QUJD#%", // not a fragment
    "data:application/octet-stream;base64,QUJD#%4",
    "data:application/octet-stream;base64,QUJD#a#b",
    "data:application/octet-stream;base64,QUJD#a b",
    "data:application/octet-stream;base64,#icon", // a fragment and no data
    "data:application/octet-stream;base64AAAA", // Missing comma in data URL
  })
  public void testInvalidUrl(String url) {
    assertNotNull(UrlUtil.checkValidUrl(url, context));
  }

}
