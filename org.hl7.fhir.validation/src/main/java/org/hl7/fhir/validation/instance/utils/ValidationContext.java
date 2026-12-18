package org.hl7.fhir.validation.instance.utils;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.util.*;

public class ValidationContext {

  public static final String INTERNAL_REFERENCES_NAME = "internal.references";

  // the frame for the call to the validator that this context is part of. Contexts made from this one get the
  // same frame. There's always a frame; it's where the application's context object is
  private final ValidationFrame frame;

  // the version we are currently validating for right now
  // not implemented yet - this is the forerunner of a major upgrade to the validator
  private String version;

  // the resource we are actually validating right now
  private Element resource; 
  // the resource that is the scope of id resolution - either the same as resource, or the resource the contains that resource. This can only be one level deep.
  private Element rootResource;
  private Element groupingResource; // either a bundle or a parameters that holds the rootResource (for reference resolution)

  private StructureDefinition profile; // the profile that contains the content being validated

  private boolean checkSpecials = true;
  private Map<String, List<ValidationMessage>> sliceRecords;
  private Set<String> internalRefs;
  private boolean matchetype;
  // the FHIRPath frame of the evaluation this validation is inside (an invariant that uses conformsTo(), say), or null.
  // Contexts made from this one get it too, so everything evaluated in the nested validation adds to the outer
  // evaluation's trace log
  private FHIRPathEvaluationFrame fhirPathFrame;

  public ValidationContext(ValidationFrame frame) {
    if (frame == null) {
      throw new Error("A ValidationContext must have a ValidationFrame");
    }
    this.frame = frame;
  }

  public ValidationContext(ValidationFrame frame, Element element) {
    this(frame);
    this.resource = element;
    this.rootResource = element;
    this.internalRefs = setupInternalRefs(element);
    check();

    // no groupingResource (Bundle or Parameters)
    dump("creating");
  }

  private Set<String> setupInternalRefs(Element element) {
    Set<String> res = (Set<String>) element.getUserData(INTERNAL_REFERENCES_NAME);
    if (res == null) {
      res = new HashSet<String>();
      element.setUserData(INTERNAL_REFERENCES_NAME, res);       
    }
    return res;
  }

  private void check() {
    if (!rootResource.hasParentForValidator()) {
      throw new Error("No parent on root resource");
    }
  }

  public ValidationContext(ValidationFrame frame, Element element, Element root) {
    this(frame);
    this.resource = element;
    this.rootResource = root;
    this.internalRefs = setupInternalRefs(element);
    check();
    // no groupingResource (Bundle or Parameters)
    dump("creating");
  }

  public ValidationContext(ValidationFrame frame, Element element, Element root, Element groupingResource) {
    this(frame);
    this.resource = element;
    this.rootResource = root;
    this.groupingResource = groupingResource;
    this.internalRefs = setupInternalRefs(element);
    check();
    dump("creating");
  }

  /**
   * the application's context object. It's held on the frame
   */
  public Object getAppContext() {
    return frame.getAppContext();
  }

  public ValidationFrame getFrame() {
    return frame;
  }

  public ValidationContext setResource(Element resource) {
    this.resource = resource;
    return this;
  }

  public Element getRootResource() {
    return rootResource;
  }

  public ValidationContext setRootResource(Element rootResource) {
    this.rootResource = rootResource;
    dump("setting root resource");
    return this;
  }

  public Element getGroupingResource() {
    return groupingResource;
  }

  public StructureDefinition getProfile() {
    return profile;
  }

  public ValidationContext setProfile(StructureDefinition profile) {
    this.profile = profile;
    return this;
  }

  public Map<String, List<ValidationMessage>> getSliceRecords() {
    return sliceRecords;
  }

  public ValidationContext setSliceRecords(Map<String, List<ValidationMessage>> sliceRecords) {
    this.sliceRecords = sliceRecords;
    return this;
  }

  public boolean isCheckSpecials() {
    return checkSpecials;
  }

  public void setCheckSpecials(boolean checkSpecials) {
    this.checkSpecials = checkSpecials;
  }

  public Element getResource() {
    return resource;
  }

  public void sliceNotes(String url, List<ValidationMessage> record) {
    if (sliceRecords != null) {  
      sliceRecords.put(url, record);
    }
  }

  public ValidationContext forContained(Element element) {
    ValidationContext res = new ValidationContext(frame);
    res.rootResource = resource;
    res.resource = element;
    res.profile = profile;
    res.groupingResource = groupingResource;
    res.version = version;      
    res.matchetype = matchetype;
    res.internalRefs = setupInternalRefs(element);
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forContained");
    return res;
  }

  public ValidationContext forEntry(Element element, Element groupingResource) {
    ValidationContext res = new ValidationContext(frame);
    res.rootResource = element;
    res.resource = element;
    res.profile = profile;
    res.groupingResource = groupingResource;
    res.version = version;  
    res.matchetype = matchetype;
    res.internalRefs = setupInternalRefs(element);
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forEntry");
    return res;
  }

  public ValidationContext forProfile(StructureDefinition profile) {
    ValidationContext res = new ValidationContext(frame);
    res.resource = resource;
    res.rootResource = rootResource;
    res.profile = profile;
    res.version = version;  
    res.matchetype = matchetype;
    res.groupingResource = groupingResource;
    res.internalRefs = internalRefs;
    res.sliceRecords = sliceRecords != null ? sliceRecords : new HashMap<String, List<ValidationMessage>>();
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forProfile "+profile.getUrl());
    return res;
  }

  public ValidationContext forLocalReference(StructureDefinition profile, Element resource) {
    ValidationContext res = new ValidationContext(frame);
    res.resource = resource;
    res.rootResource = resource;
    res.profile = profile;
    res.groupingResource = groupingResource;
    res.checkSpecials = false;  
    res.matchetype = matchetype;
    res.internalRefs = setupInternalRefs(resource);
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forLocalReference "+profile.getUrl());
    res.version = version;
    return res;
  }

  private void dump(String ctxt) {
    // DO NOTHING
  }

  public ValidationContext forRemoteReference(StructureDefinition profile, Element resource) {
    ValidationContext res = new ValidationContext(frame);
    res.resource = resource;
    res.rootResource = resource;
    res.profile = profile;
    res.groupingResource = null;
    res.checkSpecials = false;
    res.version = version;  
    res.matchetype = matchetype;
    res.internalRefs = setupInternalRefs(resource);
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forRemoteReference "+profile.getUrl());
    return res;
  }

  public ValidationContext forSlicing() {
    ValidationContext res = new ValidationContext(frame);
    res.resource = resource;
    res.rootResource = rootResource;
    res.groupingResource = groupingResource;
    res.profile = profile;
    res.checkSpecials = false;
    res.version = version;  
    res.matchetype = matchetype;
    res.internalRefs = internalRefs;
    res.sliceRecords = new HashMap<String, List<ValidationMessage>>();
    res.fhirPathFrame = fhirPathFrame;
    res.dump("forSlicing");
    return res;
  }

  public String getVersion() {
    return version;
  }

  public ValidationContext setVersion(String version) {
    this.version = version;
    return this;
  }

  public Set<String> getInternalRefs() {
    return internalRefs;
  }

  /**
   * The FHIRPath frame for one use of the engine: the frame of the evaluation this validation is inside, if it is
   * inside one, so that what it logs adds to that one's trace log; otherwise a new frame for this call (see
   * ValidationFrame.newFHIRPathFrame)
   */
  public FHIRPathEvaluationFrame getFHIRPathFrame(FHIRPathEngine engine) {
    return fhirPathFrame != null ? fhirPathFrame : frame.newFHIRPathFrame(engine);
  }

  /**
   * For a validation inside a FHIRPath evaluation (conformsTo()): the evaluation's frame
   */
  public ValidationContext setFHIRPathFrame(FHIRPathEvaluationFrame fhirPathFrame) {
    this.fhirPathFrame = fhirPathFrame;
    return this;
  }

  public boolean isMatchetype() {
    return matchetype;
  }

  public void setMatchetype(boolean matchetype) {
    this.matchetype = matchetype;
  }


}