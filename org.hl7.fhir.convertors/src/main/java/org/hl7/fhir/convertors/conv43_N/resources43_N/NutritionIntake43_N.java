package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;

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

/**
 * NutritionIntake is new in R5, so R4B has nothing for it: like the other new resources, it's a Basic with the code
 * http://hl7.org/fhir/fhir-types#NutritionIntake. identifier and subject map to Basic's; everything else is a
 * cross-version extension (5.0, except nutritionItem, which is new in R6)
 */
public class NutritionIntake43_N {

  public static final String TYPE_SYSTEM = "http://hl7.org/fhir/fhir-types";
  public static final String TYPE_CODE = "NutritionIntake";

  private static final String[] V5 = {"basedOn", "partOf", "status", "statusReason", "code", "encounter", "occurrence", "recorded", "reported",
    "performer", "location", "derivedFrom", "reason", "note"};
  private static final String[] V6 = {"nutritionItem"};

  public static boolean isNutritionIntake(org.hl7.fhir.r4b.model.Basic src) {
    return src.getCode().hasCoding(TYPE_SYSTEM, TYPE_CODE);
  }

  public static org.hl7.fhir.model.core.NutritionIntake convertNutritionIntake(org.hl7.fhir.r4b.model.Basic src) throws FHIRException {
    if (src == null)
      return null;
    if (!isNutritionIntake(src)) {
      throw new FHIRException("Error in logic: this basic resource is not a NutritionIntake");
    }
    org.hl7.fhir.model.core.NutritionIntake tgt = new org.hl7.fhir.model.core.NutritionIntake();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt,
      CrossVersionElements43_N.urls("NutritionIntake", "5.0", V5, CrossVersionElements43_N.urls("NutritionIntake", "6.0", V6)));
    for (org.hl7.fhir.r4b.model.Identifier t : src.getIdentifier())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", V5);
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", V6);
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Basic convertNutritionIntake(org.hl7.fhir.model.core.NutritionIntake src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Basic tgt = new org.hl7.fhir.r4b.model.Basic();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt);
    tgt.getCode().addCoding().setSystem(TYPE_SYSTEM).setCode(TYPE_CODE);
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", V5);
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "6.0", V6);
    return tgt;
  }
}
