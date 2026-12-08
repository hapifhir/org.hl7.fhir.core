package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;



/**
 * R4B has the draft EvidenceVariable that went into R5, with characteristic; R6 replaced characteristic with
 * definition, constraint, dataStorage etc. So, as for R4 (EvidenceVariable40_N): the shared elements are copied,
 * the R4B elements R6 doesn't have are 4.3 extensions in R6, and the R6 elements R4B doesn't have are 5.0 and 6.0
 * extensions in R4B. handling (an R4B code, an R6 CodeableConcept) and category (R6 adds Reference(Group) values)
 * are mapped here
 */
public class EvidenceVariable43_N {

  // the same element in R4B and R6
  private static final String[] SAME = {"url", "identifier", "version", "name", "title", "shortTitle", "status", "date", "description", "note", "useContext",
    "publisher", "contact", "author", "editor", "reviewer", "endorser", "actual"};
  // R4B elements that R6 doesn't have: 4.3 extensions in R6
  private static final String[] R4B_ONLY = {"subtitle", "relatedArtifact", "characteristicCombination", "characteristic"};
  // R6 elements that R4B doesn't have: 5.0 and 6.0 extensions in R4B
  private static final String[] V5 = {"versionAlgorithm", "experimental", "purpose", "copyright", "copyrightLabel", "approvalDate", "lastReviewDate", "effectivePeriod"};
  private static final String[] V6 = {"citeAs", "recorder", "relatesTo", "definition", "definitionModifier", "conditional", "classifier", "dataStorage", "timing",
    "period", "constraint", "missingDataMeaning", "unacceptableDataHandling"};

  // an R6 handling that isn't one of the R4B codes
  private static final String HANDLING_URL = CrossVersionElements43_N.url("EvidenceVariable", "6.0", "handling");
  // an R6 category value that's a Reference(Group), which R4B doesn't allow
  private static final String CATEGORY_VALUE_URL = CrossVersionElements43_N.url("EvidenceVariable.category", "6.0", "value");

  public static org.hl7.fhir.model.core.EvidenceVariable convertEvidenceVariable(org.hl7.fhir.r4b.model.EvidenceVariable src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.EvidenceVariable tgt = new org.hl7.fhir.model.core.EvidenceVariable();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt,
      CrossVersionElements43_N.urls("EvidenceVariable", "5.0", V5, CrossVersionElements43_N.urls("EvidenceVariable", "6.0", V6, HANDLING_URL)));
    CrossVersionElements43_N.copySameElements(src, tgt, SAME);
    CrossVersionElements43_N.r4bElementsToExtensions(src, "EvidenceVariable", tgt.getExtension(), R4B_ONLY);
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", V5);
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", V6);
    if (src.hasExtension(HANDLING_URL))
      tgt.setHandling(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept((org.hl7.fhir.r4b.model.CodeableConcept) src.getExtensionByUrl(HANDLING_URL).getValue()));
    else if (src.hasHandling())
      tgt.setHandling(Evidence43_N.convertHandlingCode(src.getHandlingElement()));
    for (org.hl7.fhir.r4b.model.EvidenceVariable.EvidenceVariableCategoryComponent t : src.getCategory())
      tgt.getCategoryList().add(convertEvidenceVariableCategoryComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.EvidenceVariable convertEvidenceVariable(org.hl7.fhir.model.core.EvidenceVariable src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.EvidenceVariable tgt = new org.hl7.fhir.r4b.model.EvidenceVariable();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls("EvidenceVariable", "4.3", R4B_ONLY));
    CrossVersionElements43_N.copySameElements(src, tgt, SAME);
    CrossVersionElements43_N.extensionsToR4BElements(src.getExtension(), tgt, "EvidenceVariable", R4B_ONLY);
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", V5);
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "6.0", V6);
    if (src.hasHandling()) {
      org.hl7.fhir.r4b.model.Enumeration<org.hl7.fhir.r4b.model.Enumerations.EvidenceVariableHandling> h = Evidence43_N.convertHandlingCode(src.getHandling());
      if (h != null && h.getValue() != null)
        tgt.setHandlingElement(h);
      else
        tgt.addExtension(HANDLING_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getHandling()));
    }
    for (org.hl7.fhir.model.core.EvidenceVariable.EvidenceVariableCategoryComponent t : src.getCategoryList())
      tgt.getCategory().add(convertEvidenceVariableCategoryComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.EvidenceVariable.EvidenceVariableCategoryComponent convertEvidenceVariableCategoryComponent(org.hl7.fhir.r4b.model.EvidenceVariable.EvidenceVariableCategoryComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.EvidenceVariable.EvidenceVariableCategoryComponent tgt = new org.hl7.fhir.model.core.EvidenceVariable.EvidenceVariableCategoryComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, CATEGORY_VALUE_URL);
    if (src.hasName())
      tgt.setNameElement(String43_N.convertString(src.getNameElement()));
    if (src.hasExtension(CATEGORY_VALUE_URL))
      tgt.setValue(Reference43_N.convertReference((org.hl7.fhir.r4b.model.Reference) src.getExtensionByUrl(CATEGORY_VALUE_URL).getValue()));
    else if (src.hasValue())
      tgt.setValue(ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getValue()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.EvidenceVariable.EvidenceVariableCategoryComponent convertEvidenceVariableCategoryComponent(org.hl7.fhir.model.core.EvidenceVariable.EvidenceVariableCategoryComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.EvidenceVariable.EvidenceVariableCategoryComponent tgt = new org.hl7.fhir.r4b.model.EvidenceVariable.EvidenceVariableCategoryComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasName())
      tgt.setNameElement(String43_N.convertString(src.getNameElement()));
    if (src.hasValueReference())
      tgt.addExtension(CATEGORY_VALUE_URL, Reference43_N.convertReference(src.getValueReference()));
    else if (src.hasValue())
      tgt.setValue(ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getValue()));
    return tgt;
  }
}
