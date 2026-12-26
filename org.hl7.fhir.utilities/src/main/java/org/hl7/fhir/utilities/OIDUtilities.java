package org.hl7.fhir.utilities;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.regex.RegexUtils;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.

  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:

 * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
 * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.

  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.

 */



public class OIDUtilities {

  // Simple class to hold OID information - immutable, the registry is shared by all instances
  public static class OIDInfo {
    private final String oid;
    private final String name;
    private final String codeSystem;
    private final Integer type;

    public OIDInfo(String oid, Integer type, String name, String codeSystem) {
      this.oid = oid;
      this.type = type;
      this.name = name;
      this.codeSystem = codeSystem;
    }

    public String getOid() { return oid; }

    public String getName() { return name; }

    public String getCodeSystem() { return codeSystem; }

    public Integer getType() { return type; }

    @Override
    public String toString() {
      return "OID: " + oid + 
          ", Name: " + name + 
          ", CodeSystem: " + codeSystem + 
          ", Type: " + type;
    }
  }


  /**
   * The OID registry (oidregistry.csv), loaded once: the validator creates an OIDUtilities for every
   * InstanceValidator, and parsing the registry takes milliseconds. It is unmodifiable, and so are its entries
   */
  private static Map<String, OIDInfo> registry;

  private final Map<String, OIDInfo> oidMap;


  public OIDUtilities() {
    oidMap = getRegistry();
  }

  private static synchronized Map<String, OIDInfo> getRegistry() throws FHIRException {
    if (registry == null) {
      registry = Collections.unmodifiableMap(loadOIDsFromCSV());
    }
    return registry;
  }

  private static Map<String, OIDInfo> loadOIDsFromCSV() throws FHIRException {
    Map<String, OIDInfo> oidMap = new HashMap<>();
    try {

      try (InputStream inputStream = OIDUtilities.class.getClassLoader().getResourceAsStream("oidregistry.csv");
          BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {

        String line;
        boolean isHeaderProcessed = false;

        while ((line = reader.readLine()) != null) {
          if (!isHeaderProcessed) {
            // Skip header line
            isHeaderProcessed = true;
          } else {
            String[] parts = line.split(",");
            if (parts.length >= 4) {
              OIDInfo info = new OIDInfo(parts[0].trim(), Integer.parseInt(parts[1].trim()), parts[2].trim(), parts[3].trim());

              // Add to map with OID as key
              oidMap.put(info.getOid(), info);
            }
          }
        }
      }
    } catch (Exception e) {
      throw new FHIRException(e);
    }
    return oidMap;
  }

  /*
  2.16.840.1.113883.3.72.5.2 - NIST owns this
  2.16.840.1.113883.4.6 - National Provider Identifier
  2.16.840.1.113883.6.21 - UB92
  2.16.840.1.113883.6.69 - NDC
   */

  private static final Map<String, String> KNOWN_CODE_SYSTEM_OIDS = buildKnownCodeSystemOids();

  private static Map<String, String> buildKnownCodeSystemOids() {
    Map<String, String> map = new java.util.LinkedHashMap<>();
    map.put("2.16.840.1.113883.6.96", "http://snomed.info/sct");
    map.put("2.16.840.1.113883.6.1", "http://loinc.org");
    map.put("2.16.840.1.113883.6.8", "http://unitsofmeasure.org");
    map.put("2.16.840.1.113883.6.3", "http://hl7.org/fhir/sid/icd-10");
    map.put("2.16.840.1.113883.6.42", "http://hl7.org/fhir/sid/icd-9");
    map.put("2.16.840.1.113883.6.104", "http://hl7.org/fhir/sid/icd-9-cm");
    map.put("2.16.840.1.113883.6.103", "http://hl7.org/fhir/sid/icd-9-cm");
    map.put("2.16.840.1.113883.6.73", "http://www.whocc.no/atc");
    map.put("2.16.840.1.113883.3.26.1.1", "http://ncicb.nci.nih.gov/xml/owl/EVS/Thesaurus.owl");
    map.put("2.16.840.1.113883.3.26.1.1.1", "http://ncicb.nci.nih.gov/xml/owl/EVS/Thesaurus.owl");
    map.put("2.16.840.1.113883.6.88", "http://www.nlm.nih.gov/research/umls/rxnorm");
    map.put("2.16.840.1.113883.6.59", "http://hl7.org/fhir/sid/cvx");
    map.put("2.16.840.1.113883.12.292", "http://hl7.org/fhir/sid/cvx");
    map.put("2.16.840.1.113883.6.12", "http://www.ama-assn.org/go/cpt");
    return Collections.unmodifiableMap(map);
  }

  /**
   * @return the OIDs of the code systems that are known whatever is loaded, and the URIs they are known by in FHIR
   */
  public static Map<String, String> knownCodeSystemOids() {
    return KNOWN_CODE_SYSTEM_OIDS;
  }

  public static String getUriForOid(String r) {
    if (r == null) {
      return null;
    }
    return KNOWN_CODE_SYSTEM_OIDS.get(r);
  }

  public static String oidTail(String id) {
    if (id == null || !id.contains("."))
      return id;
    return id.substring(id.lastIndexOf(".") + 1);
  }

  public static String oidRoot(String id) {
    if (id == null || !id.contains("."))
      return id;
    return id.substring(0, id.indexOf("."));
  }

  @SuppressFBWarnings(value = "REGEX_UTILS_USAGE", justification = "non-overlapping alternation, safe")
  public static boolean isValidOID(String oid) {
    // First arc must be a single digit 0, 1, or 2 per OID spec
    if (oid.length() < 2 || oid.charAt(0) < '0' || oid.charAt(0) > '2' || oid.charAt(1) != '.') {
      return false;
    }
    return RegexUtils.splitRegexMatch(oid, "\\.", "(0|[1-9][0-9]*)", 2, -1);
  }

  public boolean isKnownOID(String url) {
    if (url == null || !url.startsWith("urn:oid:") ) {
      return false;
    } else {
      return oidMap.containsKey(url.substring(8));
    }
  }
}