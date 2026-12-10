package org.hl7.fhir.convertors.conv40_N.resources40_N;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.context.ConversionContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.CrossVersionDatatype40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.CrossVersionElements40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.CodeableConcept40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Identifier40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.ContactDetail40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.UsageContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Boolean40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Canonical40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Code40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.DateTime40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.MarkDown40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.String40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Uri40_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalence;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.extensions.ExtensionUtilities;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.Enumerations.ConceptMapRelationship;
import org.hl7.fhir.utilities.CanonicalPair;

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

public class ConceptMap40_N {

  // ConceptMap.group.unmapped.valueSet and .relationship are R5+; R4/R4B have no
  // equivalent, so they travel as cross-version extensions and the round trip is lossless.
  public static final String UNMAPPED_VALUESET_EXTENSION_URL = "http://hl7.org/fhir/5.0/StructureDefinition/extension-ConceptMap.group.unmapped.valueSet";
  public static final String UNMAPPED_RELATIONSHIP_EXTENSION_URL = "http://hl7.org/fhir/5.0/StructureDefinition/extension-ConceptMap.group.unmapped.relationship";

  public static final String IDENTIFIER_EXTENSION_URL = "http://hl7.org/fhir/5.0/StructureDefinition/extension-ConceptMap.identifier"; // the 2nd+ identifiers
  // an R4 'unmatched' target becomes noMap in R6, so its dependsOn and product (if any) go in these on the R6 source element,
  // alongside its comment (ExtensionDefinitions.EXT_CM_NOMAP_COMMENT)
  public static final String NOMAP_DEPENDS_ON_EXTENSION_URL = "http://hl7.org/fhir/4.0/StructureDefinition/extension-ConceptMap.group.element.target.dependsOn";
  public static final String NOMAP_PRODUCT_EXTENSION_URL = "http://hl7.org/fhir/4.0/StructureDefinition/extension-ConceptMap.group.element.target.product";
  // the R5 elements R4 doesn't have. additionalAttribute is handled separately on the way out (see attributeNeedsExtension)
  private static final String[] R5_ELEMENTS_OUT = {"approvalDate", "lastReviewDate", "effectivePeriod", "topic", "author",
    "editor", "reviewer", "endorser", "relatedArtifact", "copyrightLabel", "property"};
  private static final String[] R5_ELEMENTS = {"approvalDate", "lastReviewDate", "effectivePeriod", "topic", "author",
    "editor", "reviewer", "endorser", "relatedArtifact", "copyrightLabel", "property", "additionalAttribute"};
  private static final String TARGET_PATH = "ConceptMap.group.element.target";

  private static final String UNMAPPED_COMMENT_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-ConceptMap.group.unmapped.comment";
  private static final String[] UNMAPPED_IGNORED_EXTENSION_URLS = new String[]{
    UNMAPPED_VALUESET_EXTENSION_URL,
    UNMAPPED_RELATIONSHIP_EXTENSION_URL,
    UNMAPPED_COMMENT_EXTENSION_URL
  };
  private static final String[] TARGET_R5_ELEMENTS = {"property", "valueSet"};
  private static final String[] ELEMENT_EXTENSION_URLS = {
    "http://hl7.org/fhir/5.0/StructureDefinition/extension-ConceptMap.group.element.valueSet",
    "http://hl7.org/fhir/6.0/StructureDefinition/extension-ConceptMap.group.element.comment"
  };

  public static org.hl7.fhir.model.core.ConceptMap convertConceptMap(org.hl7.fhir.r4.model.ConceptMap src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap tgt = new org.hl7.fhir.model.core.ConceptMap();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyDomainResource(src, tgt,
      CrossVersionElements40_N.urls("ConceptMap", "5.0", R5_ELEMENTS, IDENTIFIER_EXTENSION_URL, CrossVersionElements40_N.url("ConceptMap", "6.0", "allowedRelationship")));
    // before the groups, so that the attributes they use are already known
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "5.0", R5_ELEMENTS);
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "6.0", "allowedRelationship");
    if (src.hasUrl())
      tgt.setUrlElement(Uri40_N.convertUri(src.getUrlElement()));
    if (src.hasIdentifier())
      tgt.addIdentifier(Identifier40_N.convertIdentifier(src.getIdentifier()));
    for (org.hl7.fhir.r4.model.Extension ext : src.getExtensionsByUrl(IDENTIFIER_EXTENSION_URL))
      tgt.addIdentifier(Identifier40_N.convertIdentifier((org.hl7.fhir.r4.model.Identifier) ext.getValue()));
    if (src.hasVersion())
      tgt.setVersionElement(String40_N.convertString(src.getVersionElement()));
    if (src.hasName())
      tgt.setNameElement(String40_N.convertString(src.getNameElement()));
    if (src.hasTitle())
      tgt.setTitleElement(String40_N.convertString(src.getTitleElement()));
    if (src.hasStatus())
      tgt.setStatusElement(Enumerations40_N.convertPublicationStatus(src.getStatusElement()));
    if (src.hasExperimental())
      tgt.setExperimentalElement(Boolean40_N.convertBoolean(src.getExperimentalElement()));
    if (src.hasDate())
      tgt.setDateElement(DateTime40_N.convertDateTime(src.getDateElement()));
    if (src.hasPublisher())
      tgt.setPublisherElement(String40_N.convertString(src.getPublisherElement()));
    for (org.hl7.fhir.r4.model.ContactDetail t : src.getContact())
      tgt.addContact(ContactDetail40_N.convertContactDetail(t));
    if (src.hasDescription())
      tgt.setDescriptionElement(MarkDown40_N.convertMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4.model.UsageContext t : src.getUseContext())
      tgt.addUseContext(UsageContext40_N.convertUsageContext(t));
    for (org.hl7.fhir.r4.model.CodeableConcept t : src.getJurisdiction())
      tgt.addJurisdiction(CodeableConcept40_N.convertCodeableConcept(t));
    if (src.hasPurpose())
      tgt.setPurposeElement(MarkDown40_N.convertMarkdown(src.getPurposeElement()));
    if (src.hasCopyright())
      tgt.setCopyrightElement(MarkDown40_N.convertMarkdown(src.getCopyrightElement()));
    if (src.hasSource())
      tgt.setSourceScope(ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getSource()));
    if (src.hasTarget())
      tgt.setTargetScope(ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getTarget()));
    for (org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent t : src.getGroup())
      tgt.addGroup(convertConceptMapGroupComponent(t, tgt));
    CrossVersionElements40_N.newElementsToR6(src.getExtension(), tgt, tgt.getExtension());
    return tgt;
  }

  public static org.hl7.fhir.r4.model.ConceptMap convertConceptMap(org.hl7.fhir.model.core.ConceptMap src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap tgt = new org.hl7.fhir.r4.model.ConceptMap();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyDomainResource(src, tgt);
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "5.0", R5_ELEMENTS_OUT);
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "6.0", "allowedRelationship");
    for (org.hl7.fhir.model.core.ConceptMap.AdditionalAttributeComponent aa : src.getAdditionalAttributeList()) {
      if (attributeNeedsExtension(aa)) {
        tgt.addExtension(CrossVersionDatatype40_N.convertToExtension(CrossVersionElements40_N.url("ConceptMap", "5.0", "additionalAttribute"), aa));
      }
    }
    if (src.hasUrl())
      tgt.setUrlElement(Uri40_N.convertUri(src.getUrlElement()));
    // R4 has only one identifier: the rest go in the cross-version extension
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList()) {
      if (!tgt.hasIdentifier())
        tgt.setIdentifier(Identifier40_N.convertIdentifier(t));
      else
        tgt.addExtension(IDENTIFIER_EXTENSION_URL, Identifier40_N.convertIdentifier(t));
    }
    if (src.hasVersion())
      tgt.setVersionElement(String40_N.convertString(src.getVersionElement()));
    if (src.hasName())
      tgt.setNameElement(String40_N.convertString(src.getNameElement()));
    if (src.hasTitle())
      tgt.setTitleElement(String40_N.convertString(src.getTitleElement()));
    if (src.hasStatus())
      tgt.setStatusElement(Enumerations40_N.convertPublicationStatus(src.getStatusElement()));
    if (src.hasExperimental())
      tgt.setExperimentalElement(Boolean40_N.convertBoolean(src.getExperimentalElement()));
    if (src.hasDate())
      tgt.setDateElement(DateTime40_N.convertDateTime(src.getDateElement()));
    if (src.hasPublisher())
      tgt.setPublisherElement(String40_N.convertString(src.getPublisherElement()));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getContactList())
      tgt.addContact(ContactDetail40_N.convertContactDetail(t));
    if (src.hasDescription())
      tgt.setDescriptionElement(MarkDown40_N.convertMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.UsageContext t : src.getUseContextList())
      tgt.addUseContext(UsageContext40_N.convertUsageContext(t));
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getJurisdictionList())
      tgt.addJurisdiction(CodeableConcept40_N.convertCodeableConcept(t));
    if (src.hasPurpose())
      tgt.setPurposeElement(MarkDown40_N.convertMarkdown(src.getPurposeElement()));
    if (src.hasCopyright())
      tgt.setCopyrightElement(MarkDown40_N.convertMarkdown(src.getCopyrightElement()));
    if (src.hasSourceScope())
      tgt.setSource(ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getSourceScope()));
    if (src.hasTargetScope())
      tgt.setTarget(ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getTargetScope()));
    for (org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent t : src.getGroupList())
      tgt.addGroup(convertConceptMapGroupComponent(t, src));
    CrossVersionElements40_N.newElementsToR4(src, tgt, tgt.getExtension());
    return tgt;
  }

  public static org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent convertConceptMapGroupComponent(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent src, org.hl7.fhir.model.core.ConceptMap tgtMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent tgt = new org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasSource() || src.hasSourceVersion())
      tgt.setSourceElement(convertUriAndVersionToCanonical(src.getSourceElement(), src.getSourceVersionElement(), "sourceVersion"));
    if (src.hasTarget() || src.hasTargetVersion())
      tgt.setTargetElement(convertUriAndVersionToCanonical(src.getTargetElement(), src.getTargetVersionElement(), "targetVersion"));
    for (org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent t : src.getElement())
      tgt.addElement(convertSourceElementComponent(t, tgtMap));
    if (src.hasUnmapped())
      tgt.setUnmapped(convertConceptMapGroupUnmappedComponent(src.getUnmapped()));
    return tgt;
  }

  /**
   * R4 group.source + sourceVersion (or target + targetVersion) to the R6 canonical (url|version). The canonical takes
   * the url's id and extensions; the version's have nowhere to go on it, so if it has any (or if there's a version but
   * no url, which a canonical can't say), the version goes on the canonical whole in a cross-version extension
   * (versionName: sourceVersion or targetVersion), for {@link #convertCanonicalToVersion} on the way back
   */
  private static CanonicalType convertUriAndVersionToCanonical(org.hl7.fhir.r4.model.UriType srcUri, org.hl7.fhir.r4.model.StringType srcVersion, String versionName) {
    if (srcUri == null && srcVersion == null)
      return null;
    org.hl7.fhir.model.core.CanonicalType tgt = new org.hl7.fhir.model.core.CanonicalType();
    if (srcUri != null)
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(srcUri, tgt);
    if (srcUri != null && srcUri.hasValue()) {
      if (srcVersion != null && srcVersion.hasValue()) {
        tgt.setValue(srcUri.getValue() + "|" + srcVersion.getValue());
      } else {
        tgt.setValue(srcUri.getValue());
      }
    }
    if (srcVersion != null && (srcVersion.hasId() || srcVersion.hasExtension() || (srcVersion.hasValue() && (srcUri == null || !srcUri.hasValue()))))
      tgt.addExtension(versionExtensionUrl(versionName), String40_N.convertString(srcVersion));
    return tgt;
  }

  private static String versionExtensionUrl(String versionName) {
    return CrossVersionElements40_N.url("ConceptMap.group", "4.0", versionName);
  }

  /**
   * R6 group.source (or target) to the R4 url: the url part, with the canonical's id and extensions (but not the
   * version's extension, from {@link #convertUriAndVersionToCanonical})
   */
  private static org.hl7.fhir.r4.model.UriType convertCanonicalToUri(org.hl7.fhir.model.core.CanonicalType src, String url, String versionName) {
    org.hl7.fhir.r4.model.UriType tgt = new org.hl7.fhir.r4.model.UriType(url);
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, versionExtensionUrl(versionName));
    return tgt;
  }

  /**
   * R6 group.source (or target) to the R4 version: the version part, or the version kept whole in the cross-version
   * extension by {@link #convertUriAndVersionToCanonical}
   */
  private static org.hl7.fhir.r4.model.StringType convertCanonicalToVersion(org.hl7.fhir.model.core.CanonicalType src, String version, String versionName) {
    org.hl7.fhir.model.core.Extension ext = src.getExtensionByUrl(versionExtensionUrl(versionName));
    if (ext != null && ext.getValue() instanceof org.hl7.fhir.model.core.StringType) {
      org.hl7.fhir.r4.model.StringType tgt = String40_N.convertString((org.hl7.fhir.model.core.StringType) ext.getValue());
      if (!tgt.hasValue() && version != null)
        tgt.setValue(version);
      return tgt;
    }
    return version == null ? null : new org.hl7.fhir.r4.model.StringType(version);
  }

  public static org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent convertConceptMapGroupComponent(org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent src, org.hl7.fhir.model.core.ConceptMap srcMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasSource()) {
      CanonicalPair cp = new CanonicalPair(src.getSource());
      tgt.setSourceElement(convertCanonicalToUri(src.getSourceElement(), cp.getUrl(), "sourceVersion"));
      tgt.setSourceVersionElement(convertCanonicalToVersion(src.getSourceElement(), cp.getVersion(), "sourceVersion"));
    }
    if (src.hasTarget()) {
      CanonicalPair cp = new CanonicalPair(src.getTarget());
      tgt.setTargetElement(convertCanonicalToUri(src.getTargetElement(), cp.getUrl(), "targetVersion"));
      tgt.setTargetVersionElement(convertCanonicalToVersion(src.getTargetElement(), cp.getVersion(), "targetVersion"));
    }
    for (org.hl7.fhir.model.core.ConceptMap.SourceElementComponent t : src.getElementList())
      tgt.addElement(convertSourceElementComponent(t, srcMap));
    if (src.hasUnmapped())
      tgt.setUnmapped(convertConceptMapGroupUnmappedComponent(src.getUnmapped()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.ConceptMap.SourceElementComponent convertSourceElementComponent(org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent src, org.hl7.fhir.model.core.ConceptMap tgtMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap.SourceElementComponent tgt = new org.hl7.fhir.model.core.ConceptMap.SourceElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, ELEMENT_EXTENSION_URLS);
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "5.0", "valueSet");
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "6.0", "comment");
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "5.0", "noMap");
    String noMapUrl = CrossVersionElements40_N.url("ConceptMap.group.element", "5.0", "noMap");
    tgt.getExtension().removeIf(e -> noMapUrl.equals(e.getUrl()));
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    for (org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent t : src.getTarget()) {
      if (t.getEquivalence() == org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalence.UNMATCHED) {
        tgt.setNoMap(true);
        // the unmatched equivalence's id and extensions are noMap's
        ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(t.getEquivalenceElement(), tgt.getNoMapElement());
        if (t.hasComment()) {
          if (tgt.hasExtension(ExtensionDefinitions.EXT_CM_NOMAP_COMMENT)) {
            throw new FHIRException("A source can only have one 'unmatched' relationship. Consider using 'disjoint' ");
          }
          tgt.addExtension(ExtensionDefinitions.EXT_CM_NOMAP_COMMENT, ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(t.getCommentElement()));
        }
        for (org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent oe : t.getDependsOn())
          tgt.addExtension(convertR4OtherElementToExtension(oe, NOMAP_DEPENDS_ON_EXTENSION_URL));
        for (org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent oe : t.getProduct())
          tgt.addExtension(convertR4OtherElementToExtension(oe, NOMAP_PRODUCT_EXTENSION_URL));
      } else {
        tgt.addTarget(convertTargetElementComponent(t, tgtMap));
      }
    }
    return tgt;
  }

  public static org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent convertSourceElementComponent(org.hl7.fhir.model.core.ConceptMap.SourceElementComponent src, org.hl7.fhir.model.core.ConceptMap srcMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, ExtensionDefinitions.EXT_CM_NOMAP_COMMENT, NOMAP_DEPENDS_ON_EXTENSION_URL, NOMAP_PRODUCT_EXTENSION_URL);
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "5.0", "valueSet");
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "6.0", "comment");
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasNoMap() && src.getNoMap() == true) {
      org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent t = new org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent();
      t.setEquivalence(org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalence.UNMATCHED);
      // noMap's id and extensions are the unmatched equivalence's
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src.getNoMapElement(), t.getEquivalenceElement());
      if (src.hasExtension(ExtensionDefinitions.EXT_CM_NOMAP_COMMENT)) {
        t.setCommentElement((org.hl7.fhir.r4.model.StringType) ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getExtensionByUrl(ExtensionDefinitions.EXT_CM_NOMAP_COMMENT).getValue()));
      }
      for (org.hl7.fhir.model.core.Extension ext : src.getExtensionsByUrl(NOMAP_DEPENDS_ON_EXTENSION_URL))
        t.addDependsOn(convertExtensionToR4OtherElement(ext));
      for (org.hl7.fhir.model.core.Extension ext : src.getExtensionsByUrl(NOMAP_PRODUCT_EXTENSION_URL))
        t.addProduct(convertExtensionToR4OtherElement(ext));
      tgt.addTarget(t);
    } else if (src.hasNoMap())
      // noMap = false: R4 has no way to say that
      CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "5.0", "noMap");
    // (R6 doesn't allow targets with noMap = true, but if there are any, they're kept)
    for (org.hl7.fhir.model.core.ConceptMap.TargetElementComponent t : src.getTargetList())
      tgt.addTarget(convertTargetElementComponent(t, srcMap));
    return tgt;
  }

  public static org.hl7.fhir.model.core.ConceptMap.TargetElementComponent convertTargetElementComponent(org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent src, org.hl7.fhir.model.core.ConceptMap tgtMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap.TargetElementComponent tgt = new org.hl7.fhir.model.core.ConceptMap.TargetElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, CrossVersionElements40_N.urls(TARGET_PATH, "5.0", TARGET_R5_ELEMENTS));
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "5.0", TARGET_R5_ELEMENTS);
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasEquivalence())
      tgt.setRelationshipElement(convertConceptMapRelationship(src.getEquivalenceElement(), tgt));
    if (src.hasComment())
      tgt.setCommentElement(String40_N.convertString(src.getCommentElement()));
    for (org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent t : src.getDependsOn())
      tgt.addDependsOn(convertOtherElementComponent(t, tgtMap, TARGET_PATH + ".dependsOn"));
    for (org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent t : src.getProduct())
      tgt.addProduct(convertOtherElementComponent(t, tgtMap, TARGET_PATH + ".product"));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent convertTargetElementComponent(org.hl7.fhir.model.core.ConceptMap.TargetElementComponent src, org.hl7.fhir.model.core.ConceptMap srcMap) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, VersionConvertorConstants.EXT_OLD_CONCEPTMAP_EQUIVALENCE);
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "5.0", TARGET_R5_ELEMENTS);
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasRelationship())
      tgt.setEquivalenceElement(convertConceptMapEquivalence(src.getRelationshipElement(), src));
    else
      tgt.setEquivalence(ConceptMapEquivalence.RELATEDTO);
    if (src.hasComment())
      tgt.setCommentElement(String40_N.convertString(src.getCommentElement()));
    for (org.hl7.fhir.model.core.ConceptMap.OtherElementComponent t : src.getDependsOnList())
      tgt.addDependsOn(convertOtherElementComponent(t, srcMap, TARGET_PATH + ".dependsOn"));
    for (org.hl7.fhir.model.core.ConceptMap.OtherElementComponent t : src.getProductList())
      tgt.addProduct(convertOtherElementComponent(t, srcMap, TARGET_PATH + ".product"));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.Enumeration<ConceptMapEquivalence> convertConceptMapEquivalence(Enumeration<ConceptMapRelationship> src, org.hl7.fhir.model.core.ConceptMap.TargetElementComponent ccm) throws FHIRException {
    if (src == null || src.isEmpty())
      return null;
    org.hl7.fhir.r4.model.Enumeration<ConceptMapEquivalence> tgt = new org.hl7.fhir.r4.model.Enumeration<ConceptMapEquivalence>(new org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalenceEnumFactory());
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (ccm.hasExtension(VersionConvertorConstants.EXT_OLD_CONCEPTMAP_EQUIVALENCE)) {
      tgt.setValueAsString(ccm.getExtensionString(VersionConvertorConstants.EXT_OLD_CONCEPTMAP_EQUIVALENCE));
    } else {
        if (src.getValue() == null) {
            tgt.setValue(null);
        } else {
            switch (src.getValue()) {
                case RELATEDTO:
                    tgt.setValue(ConceptMapEquivalence.RELATEDTO);
                    break;
                case EQUIVALENT:
                    tgt.setValue(ConceptMapEquivalence.EQUIVALENT);
                    break;
                case SOURCEISNARROWERTHANTARGET:
                    tgt.setValue(ConceptMapEquivalence.WIDER);
                    break;
                case SOURCEISBROADERTHANTARGET:
                    tgt.setValue(ConceptMapEquivalence.NARROWER);
                    break;
                case NOTRELATEDTO:
                    tgt.setValue(ConceptMapEquivalence.DISJOINT);
                    break;
                default:
                    tgt.setValue(ConceptMapEquivalence.NULL);
                    break;
            }
        }
    }
    return tgt;
  }

  public static Enumeration<ConceptMapRelationship> convertConceptMapRelationship(org.hl7.fhir.r4.model.Enumeration<ConceptMapEquivalence> src, org.hl7.fhir.model.core.ConceptMap.TargetElementComponent tgtCtxt) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      Enumeration<ConceptMapRelationship> tgt = new Enumeration<ConceptMapRelationship>(new Enumerations.ConceptMapRelationshipEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.getValueAsString() != null && !VersionConvertorConstants.CONCEPTMAP_EQUIVALENCES_KEPT_BY_RELATIONSHIP.contains(src.getValueAsString())) {
      org.hl7.fhir.model.extensions.ExtensionUtilities.setCodeExtensionMod(tgtCtxt, VersionConvertorConstants.EXT_OLD_CONCEPTMAP_EQUIVALENCE, src.getValueAsString());
    }
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case EQUIVALENT:
                  tgt.setValue(ConceptMapRelationship.EQUIVALENT);
                  break;
              case EQUAL:
                  tgt.setValue(ConceptMapRelationship.EQUIVALENT);
                  break;
              case WIDER:
                  tgt.setValue(ConceptMapRelationship.SOURCEISNARROWERTHANTARGET);
                  break;
              case SUBSUMES:
                  tgt.setValue(ConceptMapRelationship.SOURCEISNARROWERTHANTARGET);
                  break;
              case NARROWER:
                  tgt.setValue(ConceptMapRelationship.SOURCEISBROADERTHANTARGET);
                  break;
              case SPECIALIZES:
                  tgt.setValue(ConceptMapRelationship.SOURCEISBROADERTHANTARGET);
                  break;
              case RELATEDTO:
                  tgt.setValue(ConceptMapRelationship.RELATEDTO);
                  break;
              case INEXACT:
                  tgt.setValue(ConceptMapRelationship.RELATEDTO);
                  break;
              case UNMATCHED:
                  tgt.setValue(ConceptMapRelationship.NULL);
                  break;
              case DISJOINT:
                  tgt.setValue(ConceptMapRelationship.NOTRELATEDTO);
                  break;
              default:
                  tgt.setValue(ConceptMapRelationship.NULL);
                  break;
          }
      }
      return tgt;
  }

  public static org.hl7.fhir.model.core.ConceptMap.OtherElementComponent convertOtherElementComponent(org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent src, org.hl7.fhir.model.core.ConceptMap tgtMap, String path) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap.OtherElementComponent tgt = new org.hl7.fhir.model.core.ConceptMap.OtherElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, CrossVersionElements40_N.urls(path, "5.0", new String[] {"value", "valueSet"}));
    if (src.hasProperty()) {
      tgt.setAttribute(attributeCode(tgtMap, src.getProperty()));
      // the property's id and extensions are the attribute's
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src.getPropertyElement(), tgt.getAttributeElement());
    }
    if (src.hasSystem()) {
      // system, value and display are the coding's, each with its id and extensions
      Coding c = new Coding();
      c.setSystemElement(Canonical40_N.convertCanonicalToUri(src.getSystemElement()));
      if (src.hasValueElement())
        c.setCodeElement(convertStringToCode(src.getValueElement()));
      if (src.hasDisplay())
        c.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
      tgt.setValue(c);
    } else if (src.hasValueElement()) {
      tgt.setValue(String40_N.convertString(src.getValueElement()));
    }
    // a value that isn't a string or Coding (code, boolean, Quantity) is carried in the cross-version extension
    CrossVersionElements40_N.extensionsToElementsForPath(src.getExtension(), tgt, path, "5.0", "value", "valueSet");
    return tgt;
  }

  // an R4 string that's an R6 code (OtherElement.value -> Coding.code), with its id and extensions
  private static CodeType convertStringToCode(org.hl7.fhir.r4.model.StringType src) {
    CodeType tgt = new CodeType(src.getValue());
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    return tgt;
  }

  // and the reverse
  private static org.hl7.fhir.r4.model.StringType convertCodeToString(CodeType src) {
    org.hl7.fhir.r4.model.StringType tgt = new org.hl7.fhir.r4.model.StringType(src.getValue());
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    return tgt;
  }

  /**
   * R4 only has the uri of an attribute (OtherElement.property), and on the way back an attribute is created for
   * it with a code made from the tail of the uri (ConceptMap.registerAttribute). So the attribute only needs to
   * go in an extension if it has more than that
   */
  private static boolean attributeNeedsExtension(org.hl7.fhir.model.core.ConceptMap.AdditionalAttributeComponent aa) {
    if (!aa.hasUri() || aa.hasDescription() || aa.hasType() || aa.hasExtension() || aa.hasId()
        || aa.getUriElement().hasId() || aa.getUriElement().hasExtension() || aa.getCodeElement().hasId() || aa.getCodeElement().hasExtension()) {
      return true;
    }
    String uri = aa.getUri();
    String code = (uri.contains("/") ? uri.substring(uri.lastIndexOf("/") + 1) : uri).replace("-", "");
    return !(code.isEmpty() ? "code" : code).equals(aa.getCode());
  }

  /**
   * The code for the attribute R4 identifies by the uri in OtherElement.property: an additionalAttribute that
   * came across from R6 (by its uri, or by its code if it had no uri), or else a new one
   */
  private static String attributeCode(org.hl7.fhir.model.core.ConceptMap tgtMap, String property) {
    for (org.hl7.fhir.model.core.ConceptMap.AdditionalAttributeComponent aa : tgtMap.getAdditionalAttributeList()) {
      if (property.equals(aa.getUri()) || (!aa.hasUri() && property.equals(aa.getCode()))) {
        return aa.getCode();
      }
    }
    return tgtMap.registerAttribute(property);
  }

  public static org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent convertOtherElementComponent(org.hl7.fhir.model.core.ConceptMap.OtherElementComponent src, org.hl7.fhir.model.core.ConceptMap srcMap, String path) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt);
    if (src.hasAttribute()) {
      tgt.setProperty(srcMap.getAttributeUri(src.getAttribute()));
      // the attribute's id and extensions are the property's
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src.getAttributeElement(), tgt.getPropertyElement());
    }

    if (src.hasValueCoding()) {
      // the coding's system, code and display are system, value and display, each with its id and extensions
      Coding c = src.getValueCoding();
      if (c.hasSystem())
        tgt.setSystemElement(Canonical40_N.convertUriToCanonical(c.getSystemElement()));
      if (c.hasCode())
        tgt.setValueElement(convertCodeToString(c.getCodeElement()));
      if (c.hasDisplay())
        tgt.setDisplayElement(String40_N.convertString(c.getDisplayElement()));
      // what R4 has no place for (the coding's own id and extensions, version, userSelected): the whole value is kept
      if (c.hasId() || c.hasExtension() || c.hasVersion() || c.hasUserSelected())
        CrossVersionElements40_N.elementsToExtensionsForPath(src, path, tgt.getExtension(), "5.0", "value");
    } else if (src.hasValue()) {
      if ("string".equals(src.getValue().fhirType())) { // (not instanceof: CodeType is a StringType)
        tgt.setValueElement(String40_N.convertString((StringType) src.getValue()));
      } else {
        tgt.setValue(src.getValue().primitiveValue());
        CrossVersionElements40_N.elementsToExtensionsForPath(src, path, tgt.getExtension(), "5.0", "value");
      }
    }
    CrossVersionElements40_N.elementsToExtensionsForPath(src, path, tgt.getExtension(), "5.0", "valueSet");
    return tgt;
  }

  private static org.hl7.fhir.model.core.Extension convertR4OtherElementToExtension(org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent src, String url) {
    org.hl7.fhir.model.core.Extension tgt = new org.hl7.fhir.model.core.Extension().setUrl(url);
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasProperty())
      tgt.addExtension("property", Uri40_N.convertUri(src.getPropertyElement()));
    if (src.hasSystem())
      tgt.addExtension("system", ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src.getSystemElement()));
    if (src.hasValue())
      tgt.addExtension("value", String40_N.convertString(src.getValueElement()));
    if (src.hasDisplay())
      tgt.addExtension("display", String40_N.convertString(src.getDisplayElement()));
    return tgt;
  }

  private static org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent convertExtensionToR4OtherElement(org.hl7.fhir.model.core.Extension src) {
    org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.OtherElementComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, "property", "system", "value", "display");
    for (org.hl7.fhir.model.core.Extension ext : src.getExtensionList()) {
      switch (ext.getUrl()) {
        case "property": tgt.setPropertyElement(Uri40_N.convertUri((org.hl7.fhir.model.core.UriType) ext.getValue())); break;
        case "system": tgt.setSystemElement((org.hl7.fhir.r4.model.CanonicalType) ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(ext.getValue())); break;
        case "value": tgt.setValueElement(String40_N.convertString((org.hl7.fhir.model.core.StringType) ext.getValue())); break;
        case "display": tgt.setDisplayElement(String40_N.convertString((org.hl7.fhir.model.core.StringType) ext.getValue())); break;
        default: break;
      }
    }
    return tgt;
  }

  public static org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedComponent convertConceptMapGroupUnmappedComponent(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedComponent tgt = new org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, UNMAPPED_IGNORED_EXTENSION_URLS);
    if (src.hasMode())
      tgt.setModeElement(CrossVersionElements40_N.toR6Code(src.getModeElement(), convertConceptMapGroupUnmappedMode(src.getModeElement()), src.fhirType(), "mode"));
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasUrl())
      tgt.setOtherMapElement(Canonical40_N.convertCanonical(src.getUrlElement()));
    if (src.hasExtension(UNMAPPED_VALUESET_EXTENSION_URL))
      tgt.setValueSetElement(Canonical40_N.convertCanonical((org.hl7.fhir.r4.model.CanonicalType) src.getExtensionByUrl(UNMAPPED_VALUESET_EXTENSION_URL).getValue()));
    if (src.hasExtension(UNMAPPED_RELATIONSHIP_EXTENSION_URL)) {
      tgt.setRelationship(ConceptMapRelationship.fromCode(src.getExtensionByUrl(UNMAPPED_RELATIONSHIP_EXTENSION_URL).getValue().primitiveValue()));
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement((org.hl7.fhir.r4.model.Element) src.getExtensionByUrl(UNMAPPED_RELATIONSHIP_EXTENSION_URL).getValue(), tgt.getRelationshipElement());
    }
    CrossVersionElements40_N.extensionsToElements(src.getExtension(), tgt, "6.0", "comment");
    CrossVersionElements40_N.newElementsToR6(src.getExtension(), tgt, tgt.getExtension());
    return tgt;
  }

  public static org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedComponent convertConceptMapGroupUnmappedComponent(org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedComponent tgt = new org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedComponent();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyBackboneElement(src, tgt, UNMAPPED_IGNORED_EXTENSION_URLS);
    if (src.hasMode())
      tgt.setModeElement(CrossVersionElements40_N.toR4Code(src.getModeElement(), convertConceptMapGroupUnmappedMode(src.getModeElement()), src.fhirType(), "mode"));
    if (src.hasCode())
      tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay())
      tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasOtherMap())
      tgt.setUrlElement(Canonical40_N.convertCanonical(src.getOtherMapElement()));
    if (src.hasValueSet())
      tgt.addExtension(UNMAPPED_VALUESET_EXTENSION_URL, Canonical40_N.convertCanonical(src.getValueSetElement()));
    if (src.hasRelationship()) {
      org.hl7.fhir.r4.model.CodeType relationship = new org.hl7.fhir.r4.model.CodeType(src.getRelationship().toCode());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src.getRelationshipElement(), relationship);
      tgt.addExtension(UNMAPPED_RELATIONSHIP_EXTENSION_URL, relationship);
    }
    CrossVersionElements40_N.elementsToExtensions(src, tgt.getExtension(), "6.0", "comment");
    CrossVersionElements40_N.newElementsToR4(src, tgt, tgt.getExtension());
    return tgt;
  }

  static public org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedMode> convertConceptMapGroupUnmappedMode(org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      Enumeration<ConceptMap.ConceptMapGroupUnmappedMode> tgt = new Enumeration<>(new ConceptMap.ConceptMapGroupUnmappedModeEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case PROVIDED:
                  tgt.setValue(ConceptMap.ConceptMapGroupUnmappedMode.USESOURCECODE);
                  break;
              case FIXED:
                  tgt.setValue(ConceptMap.ConceptMapGroupUnmappedMode.FIXED);
                  break;
              case OTHERMAP:
                  tgt.setValue(ConceptMap.ConceptMapGroupUnmappedMode.OTHERMAP);
                  break;
              default:
                  tgt.setValue(ConceptMap.ConceptMapGroupUnmappedMode.NULL);
                  break;
          }
      }
      return tgt;
  }

  static public org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode> convertConceptMapGroupUnmappedMode(org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupUnmappedMode> src) throws FHIRException {
      if (src == null || src.isEmpty())
          return null;
      org.hl7.fhir.r4.model.Enumeration<org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode> tgt = new org.hl7.fhir.r4.model.Enumeration<>(new org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedModeEnumFactory());
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      if (src.getValue() == null) {
          tgt.setValue(null);
      } else {
          switch (src.getValue()) {
              case USESOURCECODE:
                  tgt.setValue(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode.PROVIDED);
                  break;
              case FIXED:
                  tgt.setValue(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode.FIXED);
                  break;
              case OTHERMAP:
                  tgt.setValue(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode.OTHERMAP);
                  break;
              default:
                  tgt.setValue(org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupUnmappedMode.NULL);
                  break;
          }
      }
      return tgt;
  }
}