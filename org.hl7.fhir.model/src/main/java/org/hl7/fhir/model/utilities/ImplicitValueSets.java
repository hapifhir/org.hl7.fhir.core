package org.hl7.fhir.model.utilities;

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

import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;


public class ImplicitValueSets {

  private static final String SCT = "http://snomed.info/sct";

  private Parameters expParameters;

  public ImplicitValueSets(Parameters expParameters) {
    this.expParameters = expParameters;
  }

  public ValueSet generateImplicitValueSet(String url) {
    if (Utilities.noString(url)) {
      return null;
    }
    
    if (url.startsWith("http://snomed.info/sct")) {
      return generateImplicitSnomedValueSet(url, null);
    }
    if (url.startsWith("http://loinc.org/vs")) {
      return generateImplicitLoincValueSet(url, null);
    }
    if (url.equals("http://unitsofmeasure.org/vs")) {
      return allUcumValueSet();
    }
    if (url.equals("http://hl7.org/fhir/ValueSet/mimetypes")) {
      return generateImplicitMimetypesValueSet(url);
    }
    return null;
  }

  public ValueSet generateImplicitValueSet(String url, String version) {
    if (Utilities.noString(url)) {
      return null;
    }

    if (Utilities.noString(version)) {
      return generateImplicitValueSet(url);
    }

    if (url.startsWith("http://snomed.info/sct")) {
      return generateImplicitSnomedValueSet(url, version);
    } else if (url.startsWith("http://loinc.org/vs")) {
      return generateImplicitLoincValueSet(url, version);
    } else {
      return null;
    }
  }

  /**
   * true if vs is an implicit value set generated here that should be passed to a terminology server
   * by its url rather than as a resource, because the compose generated for it isn't portable
   * across servers (LOINC answer lists, #2784)
   */
  public static boolean isSentByUrl(ValueSet vs) {
    return vs != null && vs.hasUserData(UserDataNames.tx_implicit_vs_by_url);
  }

  public boolean isImplicitValueSet(String url) {
    return isImplicitSCTValueSet(url) || isImplicitLoincValueSet(url) || isImplicitUcumValueSet(url) || isImplicitMimeTypesValueSet(url);
  }


  //-- SCT -------------------

  public boolean isImplicitSCTValueSet(String url) {
    return url.startsWith("http://snomed.info/sct") && url.contains("?fhir_vs");
  }

  /**
   * The version of SNOMED CT that the implicit value set with this url (with or without a |version) is for, or null
   * if neither the url nor the expansion parameters fix one: the server then uses its default (which system-version
   * may set)
   */
  public String versionForSCTValueSet(String url) {
    return versionForSCTValueSet(url, null);
  }

  /**
   * In order: force-system-version, whatever the url says. Then the edition or version that the url starts with
   * (http://snomed.info/sct/{edition}[/version/{date}]?fhir_vs...), then a |version after the url, then the version
   * the caller has. A system-version that is a version of that edition is used in place of the edition
   */
  private String versionForSCTValueSet(String url, String version) {
    String forced = fixedVersion("force-system-version", null);
    if (forced != null) {
      return forced;
    }
    int q = url.indexOf("?");
    int pipe = versionSeparator(url);
    if (pipe >= 0 && pipe < url.length() - 1) {
      version = url.substring(pipe+1);
    }
    if (q > SCT.length() + 1 && url.startsWith(SCT+"/")) {
      version = url.substring(0, q);
    }
    if (Utilities.noString(version)) {
      return null;
    }
    String dated = fixedVersion("system-version", version);
    return dated != null ? dated : version;
  }

  /**
   * Where the |version after the url starts, or -1. An expression constraint can have | in it (around a term), so
   * there the version is only what follows the last |, and only if it is a version of SNOMED CT
   */
  private int versionSeparator(String url) {
    int q = url.indexOf("?");
    if (q < 0) {
      return -1;
    }
    if (url.startsWith("fhir_vs=ecl/", q + 1)) {
      int pipe = url.lastIndexOf("|");
      return pipe > q && url.startsWith(SCT+"/", pipe + 1) ? pipe : -1;
    }
    return url.indexOf("|", q);
  }

  /**
   * The version in the first expansion parameter with this name that is for SNOMED CT, and that starts with
   * prefix (if there is one)
   */
  private String fixedVersion(String name, String prefix) {
    if (expParameters != null) {
      for (Parameters.ParametersParameterComponent p : expParameters.getParameterList()) {
        if (name.equals(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null) {
          String v = p.getValue().primitiveValue();
          if (v.startsWith(SCT+"|") && v.length() > SCT.length() + 1) {
            String ver = v.substring(SCT.length() + 1);
            if (prefix == null || ver.equals(prefix) || ver.startsWith(prefix+"/")) {
              return ver;
            }
          }
        }
      }
    }
    return null;
  }

  private ValueSet generateImplicitSnomedValueSet(String url, String version) {
    int q = url.indexOf("?");
    if (q < 0) {
      return null;
    }
    version = versionForSCTValueSet(url, version);
    int pipe = versionSeparator(url);
    if (pipe >= 0) {
      url = url.substring(0, pipe);
    }
    String query = url.substring(q+1);
    if ("fhir_vs".equals(query)) {
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("SCTValueSetAll");
      vs.setTitle("All Codes SCT ValueSet");
      vs.setDescription("Value Set for All SNOMED CT Concepts");
      vs.setCopyright("This value set includes content from SNOMED CT, which is copyright © 2002+ International Health Terminology Standards Development Organisation (SNOMED International), and distributed by agreement between SNOMED International and HL7. Implementer use of SNOMED CT is not covered by this agreement");
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.getCompose().addInclude().setSystem(SCT).setVersion(version);
      vs.setWebPath("https://browser.ihtsdotools.org/");
      return vs;
    } else if (query.startsWith("fhir_vs=isa/")) {
      String sct = query.substring(12);
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("SCTValueSetFor"+sct);
      vs.setTitle("SCT ValueSet for "+sct);
      vs.setDescription("SNOMED CT Concepts that is-a "+sct);
      vs.setCopyright("This value set includes content from SNOMED CT, which is copyright © 2002+ International Health Terminology Standards Development Organisation (SNOMED International), and distributed by agreement between SNOMED International and HL7. Implementer use of SNOMED CT is not covered by this agreement");
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.getCompose().addInclude().setSystem(SCT).setVersion(version).addFilter().setProperty("concept").setOp(Enumerations.FilterOperator.ISA).setValue(sct);
      vs.setWebPath("https://browser.ihtsdotools.org/?perspective=full&conceptId1="+sct);
      return vs;
    } else if (query.equals("fhir_vs=refset")) {
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("SCTReferenceSetList");
      vs.setTitle("SCT Reference Set List");
      vs.setDescription("SNOMED CT Reference Sets");
      vs.setCopyright("This value set includes content from SNOMED CT, which is copyright © 2002+ International Health Terminology Standards Development Organisation (SNOMED International), and distributed by agreement between SNOMED International and HL7. Implementer use of SNOMED CT is not covered by this agreement");
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.getCompose().addInclude().setSystem(SCT).setVersion(version).addFilter().setProperty("concept").setOp(Enumerations.FilterOperator.ISA).setValue("refset-base");
      return vs;
    } else if (query.startsWith("fhir_vs=refset/")) {
      String srt = query.substring(15);
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("SCTRefSet"+srt);
      vs.setTitle("SCT Reference Set "+srt);
      vs.setDescription("SNOMED CT Reference Set "+srt);
      vs.setCopyright("This value set includes content from SNOMED CT, which is copyright © 2002+ International Health Terminology Standards Development Organisation (SNOMED International), and distributed by agreement between SNOMED International and HL7. Implementer use of SNOMED CT is not covered by this agreement");
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.getCompose().addInclude().setSystem(SCT).setVersion(version).addFilter().setProperty("concept").setOp(Enumerations.FilterOperator.IN).setValue(srt);
      vs.setWebPath("https://browser.ihtsdotools.org/?perspective=full&conceptId1="+srt);
      return vs;
    } else if (query.startsWith("fhir_vs=ecl/")) {
      String ecl = decodeEcl(query.substring(12));
      if (Utilities.noString(ecl)) {
        return null;
      }
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("SCTValueSetForECL");
      vs.setTitle("SCT ValueSet for ECL "+ecl);
      vs.setDescription("SNOMED CT Concepts that match the expression constraint "+ecl);
      vs.setCopyright("This value set includes content from SNOMED CT, which is copyright © 2002+ International Health Terminology Standards Development Organisation (SNOMED International), and distributed by agreement between SNOMED International and HL7. Implementer use of SNOMED CT is not covered by this agreement");
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.getCompose().addInclude().setSystem(SCT).setVersion(version).addFilter().setProperty("constraint").setOp(Enumerations.FilterOperator.EQUAL).setValue(ecl);
      return vs;
    } else {
      return null;
    }
  }

  /**
   * The expression constraint in the url, which may or may not be escaped. A + is not a space here, and text
   * that isn't validly escaped is used as it is
   */
  private String decodeEcl(String ecl) {
    try {
      return URLDecoder.decode(ecl.replace("+", "%2B"), StandardCharsets.UTF_8).trim();
    } catch (IllegalArgumentException e) {
      return ecl.trim();
    }
  }

  // -- LOINC -----------------

  public boolean isImplicitLoincValueSet(String url) {
    return url.startsWith("http://loinc.org/vs");
  }

  private ValueSet generateImplicitLoincValueSet(String url, String version) {
    if (url.startsWith("http://loinc.org/vs/LL")) {
      String c = url.substring(20);
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("LOINCAnswers"+c);
      vs.setTitle("LOINC Answer Codes for "+c);
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.setCopyright("This content LOINC® is copyright © 1995 Regenstrief Institute, Inc. and the LOINC Committee, and available at no cost under the license at http://loinc.org/terms-of-use");
      vs.getCompose().addInclude().setSystem("http://loinc.org").addFilter().setProperty("LIST").setOp(Enumerations.FilterOperator.EQUAL).setValue(c);
      vs.setWebPath("https://loinc.org/"+c);
      // the LOINC page defines the answer list value sets by their url, but there's no defined filter
      // for list membership (LIST is tx.fhir.org's), so servers get the url, not this compose (#2784)
      vs.setUserData(UserDataNames.tx_implicit_vs_by_url, true);
      return vs;
    } else if (url.startsWith("http://loinc.org/vs/LP")) {
      String c = url.substring("http://loinc.org/vs/".length());
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setName("LOINCPartList"+c);
      vs.setTitle("LOINC Codes for Part "+c);
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.setCopyright("This content LOINC® is copyright © 1995 Regenstrief Institute, Inc. and the LOINC Committee, and available at no cost under the license at http://loinc.org/terms-of-use");
      vs.getCompose().addInclude().setSystem("http://loinc.org").addFilter().setProperty("ancestor").setOp(Enumerations.FilterOperator.EQUAL).setValue(c);
      vs.setWebPath("https://loinc.org/LP"+c);
      return vs;
    } else if (url.equals("http://loinc.org/vs")) {
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.setName("LOINCCodes");
      vs.setTitle("All LOINC codes");
      vs.setCopyright("This content LOINC® is copyright © 1995 Regenstrief Institute, Inc. and the LOINC Committee, and available at no cost under the license at http://loinc.org/terms-of-use");
      vs.getCompose().addInclude().setSystem("http://loinc.org");
      vs.setWebPath("http://loinc.org/");
      return vs;
    } else if ("http://loinc.org/vs/valid-hl7-attachment-requests".equals(url)) {
      ValueSet vs = new ValueSet();
      vs.setUrl(url);
      vs.setVersion(version);
      vs.setStatus(PublicationStatus.ACTIVE);
      vs.setName("HL7AttachmentRequests");
      vs.setTitle("HL7 Attachment Requests");
      vs.setCopyright("This content LOINC® is copyright © 1995 Regenstrief Institute, Inc. and the LOINC Committee, and available at no cost under the license at http://loinc.org/terms-of-use");
      vs.getCompose().addInclude().setSystem("http://loinc.org").addFilter().setProperty("ValidHL7AttachmentRequest").setOp(Enumerations.FilterOperator.EQUAL).setValue("Y");
      vs.setWebPath("https://loinc.org/attachments/");
      return vs;
    } else {
      return null;
    }
  }

  // -- UCUM ---------

  private boolean isImplicitUcumValueSet(String url) {
    return "http://unitsofmeasure.org/vs".equals(url);
  }

  private ValueSet allUcumValueSet() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://unitsofmeasure.org/vs");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.setName("AllUcumCodes");
    vs.setTitle("All Ucum Codes");
    vs.getCompose().addInclude().setSystem("http://unitsofmeasure.org");
    return vs;
  }

  // -- MIME Types -------

  private boolean isImplicitMimeTypesValueSet(String url) {
    return "http://hl7.org/fhir/ValueSet/mimetypes".equals(url);
  }

  private ValueSet generateImplicitMimetypesValueSet(String theUri) {
    ValueSet valueSet = new ValueSet();
    valueSet.setStatus(PublicationStatus.ACTIVE);
    valueSet.setUrl(theUri);
    valueSet.setDescription("This value set includes all possible codes from BCP-13 (http://tools.ietf.org/html/bcp13)");
    valueSet.getCompose()
      .addInclude().setSystem("urn:ietf:bcp:13");
    return valueSet;
  }


}