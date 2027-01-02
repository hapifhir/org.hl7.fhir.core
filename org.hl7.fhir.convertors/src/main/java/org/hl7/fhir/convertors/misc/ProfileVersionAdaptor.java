package org.hl7.fhir.convertors.misc;

import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.ElementDefinition.*;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.utilities.StandardsStatus;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.*;

public class ProfileVersionAdaptor {
  public enum ConversionMessageStatus {
    ERROR, WARNING, NOTE
  }

  public static class ConversionMessage {
    private String message;
    private ConversionMessageStatus status;
    public ConversionMessage(String message, ConversionMessageStatus status) {
      super();
      this.message = message;
      this.status = status;
    }
    public String getMessage() {
      return message;
    }
    public ConversionMessageStatus getStatus() {
      return status;
    } 
  }

  private IWorkerContext sCtxt;
  private IWorkerContext tCtxt;
  private ProfileUtilities tpu;
  private List<StructureDefinition> snapshotQueue = new ArrayList<>();

  public ProfileVersionAdaptor(IWorkerContext sourceContext, IWorkerContext targetContext) {
    super();
    this.sCtxt = sourceContext;
    this.tCtxt = targetContext;
    if (VersionUtilities.versionMatches(sourceContext.getFHIRVersion(), targetContext.getFHIRVersion())) {
      throw new DefinitionException("Cannot convert profile from "+sourceContext.getFHIRVersion()+" to "+targetContext.getFHIRVersion());
    } else if (VersionUtilities.compareVersions(sourceContext.getFHIRVersion(), targetContext.getFHIRVersion()) < 1) {
      throw new DefinitionException("Only converts backwards - cannot do "+sourceContext.getFHIRVersion()+" to "+targetContext.getFHIRVersion());
    }
    tpu = new ProfileUtilities(tCtxt, null, null);

  }

  public StructureDefinition convert(StructureDefinition originalSd, List<ConversionMessage> log) throws FileNotFoundException, IOException {
    if (originalSd.getKind() == StructureDefinition.StructureDefinitionKind.LOGICAL) {
      return convertLogical(originalSd, log);
    }
    if (originalSd.getDerivation() != TypeDerivationRule.CONSTRAINT || !"Extension".equals(originalSd.getType())) {
      return null; // nothing to say right now
    }
    StructureDefinition sd = originalSd.copy(Base.COPY_NOTHING);
    // the copy is leaving the source version's world: impose the target context before any
    // target-context content is added to it (setModelContext only allows adoption, not change)
    sd.changeModelContext(tCtxt.getModelContext());
    convertContext(sd, log);
    if (sd.getContextList().isEmpty()) {
      log.clear();
      log.add(new ConversionMessage("There are no valid contexts for this extension", ConversionMessageStatus.WARNING));
      return null; // didn't convert successfully
    }
    sd.setFhirVersion(Enumerations.FHIRVersion.fromCode(tCtxt.getFHIRVersion()));
    sd.setSnapshot(null);

    // first pass, targetProfiles
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      for (TypeRefComponent td : ed.getTypeList()) {
        List<CanonicalType> toRemove = new ArrayList<CanonicalType>();
        for (CanonicalType c : td.getTargetProfileList()) {
          String tp = ProfileUtilities.isApplicableToVersion(c, tCtxt.getFHIRVersion()) ? getCorrectedProfile(c) : null;
          if (tp == null) {
            log.add(new ConversionMessage("Remove the target profile " + c.getValue() + " from the element " + ed.getIdOrPath(), ConversionMessageStatus.WARNING));
            toRemove.add(c);
          } else if (!tp.equals(c.getValue())) {
            log.add(new ConversionMessage("Change the target profile " + c.getValue() + " to " + tp + " on the element " + ed.getIdOrPath(), ConversionMessageStatus.WARNING));
            c.setValue(tp);
          }
          if (tp != null) {
            // the target applies to the version being produced, so its version range has done its job:
            // e.g. Media, R4B and earlier, is just an ordinary target in the R4B/R4/R3 versions
            c.removeExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
          }
        }
        td.getTargetProfileList().removeAll(toRemove);
      }
    }
    // second pass, unsupported primitive data types
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      for (TypeRefComponent tr : ed.getTypeList()) {
        String mappedDT = getMappedDT(tr.getCode());
        if (mappedDT != null) {
          log.add(new ConversionMessage("Map the type " + tr.getCode() + " to " + mappedDT + " on the element " + ed.getIdOrPath(), ConversionMessageStatus.WARNING));
          tr.setCode(mappedDT);
        }
      }
    }

    // third pass, unsupported complex data types
    ElementDefinition lastExt = null;
    ElementDefinition group = null;

    int i = 0;
    while (i < sd.getDifferential().getElementList().size()) {
      ElementDefinition ed = sd.getDifferential().getElementList().get(i);
      if (ed.getPath().contains(".value")) {
        Map<String, ElementDefinition> children = loadValueChildren(sd.getDifferential(), ed, i);
        if (ed.getTypeList().size() > 1) {
          if (ed.getTypeList().removeIf(tr -> !StructureDefinitionUtilities.isDatatype(tCtxt, tr.getWorkingCode()))) {
            log.add(new ConversionMessage("Remove types from the element " + ed.getIdOrPath(), ConversionMessageStatus.WARNING));
          }
        } else if (ed.getTypeList().size() == 1) {
          TypeRefComponent tr = ed.getTypeFirstRep();
          if (!StructureDefinitionUtilities.isDatatype(tCtxt, tr.getWorkingCode()) || !isValidExtensionType(tr.getWorkingCode())) {
            if (ed.hasBinding()) {
              if (!"CodeableReference".equals(tr.getWorkingCode())) {
                throw new DefinitionException("not handled: Unknown type " + tr.getWorkingCode() + " has a binding");
              }
            }
            ed.getTypeList().clear();
            ed.setMin(0);
            ed.setMax("0");
            if (lastExt == null) {
              // this happens when the extension directly has an unsupported type
              lastExt = new ElementDefinition().setPath("Extension.extension");
              sd.getDifferential().getElementList().add(1, lastExt);
            }
            lastExt.setDefinition(ed.getDefinition());
            lastExt.setShort(ed.getShort());
            lastExt.setMax("*");
            lastExt.getSlicing().setRules(SlicingRules.OPEN).setOrdered(false).addDiscriminator().setType(DiscriminatorType.VALUE).setPath("url");

            StructureDefinition type = sCtxt.fetchTypeDefinition(tr.getCode());
            if (type == null) {
              throw new DefinitionException("unable to find definition for " + tr.getCode());
            }
            log.add(new ConversionMessage("Replace the type " + tr.getCode() + " with a set of extensions for the content of the type along with the _datatype extension", ConversionMessageStatus.WARNING));
            int insPoint = sd.getDifferential().getElementList().indexOf(lastExt);
            int offset = 1;

            // a slice extension for _datatype
            offset = addDatatypeSlice(sd, offset, insPoint, lastExt, tr.getCode());

            // now, a slice extension for each thing in the data type differential
            for (ElementDefinition elementFromType : type.getDifferential().getElementList()) {
              if (elementFromType.getPath().contains(".")) { // skip the root
                ElementDefinition constraintFromExtension = children.get(elementFromType.getPath().substring(elementFromType.getPath().indexOf(".") + 1));
                ElementDefinition base = lastExt;
                int bo = 0;
                int cc = Utilities.charCount(elementFromType.getPath(), '.');
                if (cc > 2) {
                  throw new DefinitionException("type is deeper than 2?");
                } else if (cc == 2) {
                  base = group;
                  bo = 2;
                } else {
                  // nothing
                }
                ElementDefinition newBaseElementDefinition = new ElementDefinition(tCtxt.getModelContext(), base.getPath());
                newBaseElementDefinition.setSliceName(elementFromType.getName());
                if (constraintFromExtension != null) {
                  newBaseElementDefinition.setShortElement(adopt(constraintFromExtension.hasShort() ? constraintFromExtension.getShortElement() : elementFromType.getShortElement()));
                  newBaseElementDefinition.setDefinitionElement(adopt(constraintFromExtension.hasDefinition() ? constraintFromExtension.getDefinitionElement() : elementFromType.getDefinitionElement()));
                  newBaseElementDefinition.setCommentElement(adopt(constraintFromExtension.hasComment() ? constraintFromExtension.getCommentElement() : elementFromType.getCommentElement()));
                  newBaseElementDefinition.setMinElement(adopt(constraintFromExtension.hasMin() ? constraintFromExtension.getMinElement() : elementFromType.getMinElement()));
                  newBaseElementDefinition.setMaxElement(adopt(constraintFromExtension.hasMax() ? constraintFromExtension.getMaxElement() : elementFromType.getMaxElement()));
                } else {
                  newBaseElementDefinition.setShortElement(adopt(elementFromType.getShortElement()));
                  newBaseElementDefinition.setDefinitionElement(adopt(elementFromType.getDefinitionElement()));
                  newBaseElementDefinition.setCommentElement(adopt(elementFromType.getCommentElement()));
                  newBaseElementDefinition.setMinElement(adopt(elementFromType.getMinElement()));
                  newBaseElementDefinition.setMaxElement(adopt(elementFromType.getMaxElement()));
                }

                offset = addDiffElement(sd, insPoint - bo, offset, newBaseElementDefinition);
                // set the extensions to 0
                ElementDefinition newExtensionElementDefinition = new ElementDefinition(tCtxt.getModelContext(), base.getPath() + ".extension");
                newExtensionElementDefinition.setMax("0");
                offset = addDiffElement(sd, insPoint - bo, offset, newExtensionElementDefinition);
                // fix the url 
                ElementDefinition newUrlElementDefinition = new ElementDefinition(tCtxt.getModelContext(), base.getPath() + ".url");
                newUrlElementDefinition.setFixed(new UriType(elementFromType.getName()));
                offset = addDiffElement(sd, insPoint - bo, offset, newUrlElementDefinition);
                // set the value 
                ElementDefinition newValueElementDefinition = new ElementDefinition(tCtxt.getModelContext(), base.getPath() + ".value[x]");
                newValueElementDefinition.setMin(1);
                offset = addDiffElement(sd, insPoint - bo, offset, newValueElementDefinition);
                if (elementFromType.getTypeList().size() == 1 && Utilities.existsInList(elementFromType.getTypeFirstRep().getWorkingCode(), "Element", "BackboneElement")) {
                  newExtensionElementDefinition.setMax("*");
                  newValueElementDefinition.setMin(0);
                  newValueElementDefinition.setMax("0");
                  newValueElementDefinition.getTypeList().clear();
                  group = newExtensionElementDefinition;
                  group.getSlicing().setRules(SlicingRules.OPEN).setOrdered(false).addDiscriminator().setType(DiscriminatorType.VALUE).setPath("url");
                } else {
                  Set<String> types = new HashSet<>();
                  for (TypeRefComponent ttr : (constraintFromExtension != null && constraintFromExtension.hasType() ? constraintFromExtension : elementFromType).getTypeList()) {
                    TypeRefComponent ntr = checkTypeReference(ttr, types);
                    if (ntr != null) {
                      types.add(ntr.getWorkingCode());
                      newValueElementDefinition.addType(ntr);
                    }
                  }
                  if (newValueElementDefinition.getTypeList().isEmpty()) {
                    throw new DefinitionException("No types?");
                  }
                  if (ed.hasBinding() && "concept".equals(elementFromType.getName())) { // codeablereference, we have to move the binding down one
                    newValueElementDefinition.setBinding(adopt(ed.getBinding()));
                  } else {
                    newValueElementDefinition.setBinding(adopt(elementFromType.getBinding()));
                  }
                }
              }
            }
          }
        }
      }
      if (ed.getPath().endsWith(".extension")) {
        lastExt = ed;
      }
      i++;
    }
    if (!log.isEmpty()) {
      if (!sd.hasExtension(ExtensionDefinitions.EXT_FMM_LEVEL) || ExtensionUtilities.readIntegerExtension(sd, ExtensionDefinitions.EXT_FMM_LEVEL, 0) > 2) {
        ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_FMM_LEVEL, "2");
      }
      StandardsStatus code = ExtensionUtilities.getStandardsStatus(sd);
      if (code == StandardsStatus.TRIAL_USE) {
        ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_STANDARDS_STATUS, "draft");
        ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON, "Extensions that have been modified for " + VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion()) + " are still draft while real-world experience is collected");
        log.add(new ConversionMessage("Note: Extensions that have been modified for " + VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion()) + " are still draft while real-world experience is collected", ConversionMessageStatus.NOTE));
      }
    }
    snapshotQueue.add(sd);
    tCtxt.getManager().cacheResource(sd);
    return sd;
  }

  private Map<String, ElementDefinition> loadValueChildren(StructureDefinition.StructureDefinitionDifferentialComponent differential, ElementDefinition ved, int i) {
    Map<String, ElementDefinition> children = new HashMap<>();
    String pathPrefix = ved.getPath();
    i++;
    while (i < differential.getElementList().size() && !differential.getElementList().get(i).getPath().equals(pathPrefix) && differential.getElementList().get(i).getPath().startsWith(pathPrefix)) {
      ElementDefinition ed = differential.getElementList().get(i);
      String childpath = ed.getPath().substring(pathPrefix.length() + 1);
      children.put(childpath, ed);
      differential.getElementList().remove(i);
    }
    return children;
  }

  public void generateSnapshots(List<ConversionMessage> log) {
    for (StructureDefinition sd : snapshotQueue) {
      StructureDefinition base = tCtxt.fetchResource(StructureDefinition.class, sd.getBaseDefinition());
      if (base == null) {
        log.add(new ConversionMessage("Unable to create "+VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion())+" version of "+sd.getVersionedUrl()+" because cannot find StructureDefinition for "+sd.getBaseDefinition()+" for version "+tCtxt.getFHIRVersion(), ConversionMessageStatus.WARNING));
      } else {
        tpu.generateSnapshot(base, sd, sd.getUrl(), "http://hl7.org/" + VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion()) + "/", sd.getName());
      }
    }
  }

  private StructureDefinition convertLogical(StructureDefinition sdSrc, List<ConversionMessage> log) {
    StructureDefinition sd = sdSrc.copy(Base.COPY_NOTHING);
    // the copy is leaving the source version's world: impose the target context before any
    // target-context content is added to it (setModelContext only allows adoption, not change)
    sd.changeModelContext(tCtxt.getModelContext());
    sd.setFhirVersion(Enumerations.FHIRVersion.fromCode(tCtxt.getFHIRVersion()));
    sd.setSnapshot(null);

    // first pass, targetProfiles
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      for (TypeRefComponent td : ed.getTypeList()) {
        List<CanonicalType> toRemove = new ArrayList<CanonicalType>();
        for (CanonicalType c : td.getTargetProfileList()) {
          String tp = ProfileUtilities.isApplicableToVersion(c, tCtxt.getFHIRVersion()) ? getCorrectedProfile(c) : null;
          if (tp == null) {
            log.add(new ConversionMessage("Remove the target profile "+c.getValue()+" from the element "+ed.getIdOrPath(), ConversionMessageStatus.WARNING));
            toRemove.add(c);
          } else if (!tp.equals(c.getValue())) {
            log.add(new ConversionMessage("Change the target profile "+c.getValue()+" to "+tp+" on the element "+ed.getIdOrPath(), ConversionMessageStatus.WARNING));
            c.setValue(tp);
          }
          if (tp != null) {
            // the target applies to the version being produced, so its version range has done its job:
            // e.g. Media, R4B and earlier, is just an ordinary target in the R4B/R4/R3 versions
            c.removeExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
          }
        }
        td.getTargetProfileList().removeAll(toRemove);
      }
    }
    // second pass, unsupported primitive data types
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      for (TypeRefComponent tr : ed.getTypeList()) {
        String mappedDT = getMappedDT(tr.getCode());
        if (mappedDT != null) {
          log.add(new ConversionMessage("Map the type "+tr.getCode()+" to "+mappedDT+" on the element "+ed.getIdOrPath(), ConversionMessageStatus.WARNING));
          tr.setCode(mappedDT);
        }
      }
    }

    // third pass, unsupported complex data types
    for (int i = 0; i < sd.getDifferential().getElementList().size(); i++) {
      ElementDefinition ed = sd.getDifferential().getElementList().get(i);
      if (ed.getTypeList().size() > 1) {
        if (ed.getTypeList().removeIf(tr -> !StructureDefinitionUtilities.isDatatype(tCtxt, tr.getWorkingCode()))) {
          log.add(new ConversionMessage("Remove types from the element " + ed.getIdOrPath(), ConversionMessageStatus.WARNING));
        }
      } else if (ed.getTypeList().size() == 1) {
        TypeRefComponent tr = ed.getTypeFirstRep();
        if (!StructureDefinitionUtilities.isDatatype(tCtxt, tr.getWorkingCode()) && !isValidLogicalType(tr.getWorkingCode())) {
          log.add(new ConversionMessage("Illegal type "+tr.getWorkingCode(), ConversionMessageStatus.ERROR));
          return null;
        }
      }
    }

    if (!log.isEmpty()) {
      if (!sd.hasExtension(ExtensionDefinitions.EXT_FMM_LEVEL) || ExtensionUtilities.readIntegerExtension(sd, ExtensionDefinitions.EXT_FMM_LEVEL, 0) > 2) {
        ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_FMM_LEVEL, "2");
      }
      ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_STANDARDS_STATUS, "draft");
      ExtensionUtilities.setCodeExtension(sd, ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON, "Logical Models that have been modified for "+VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion())+" are still draft while real-world experience is collected");
      log.add(new ConversionMessage("Note: Logical Models that have been modified for "+VersionUtilities.getNameForVersion(tCtxt.getFHIRVersion())+" are still draft while real-world experience is collected", ConversionMessageStatus.NOTE));
    }

    StructureDefinition base = tCtxt.fetchResource(StructureDefinition.class, sd.getBaseDefinition());
    if (base == null) {
      base = sCtxt.fetchResource(StructureDefinition.class, sd.getBaseDefinition());
    }
    if (base == null) {
      throw new FHIRException("Unable to find base for Logical Model from "+sd.getBaseDefinition());
    }
    snapshotQueue.add(sd);
    tCtxt.getManager().cacheResource(sd);
    return sd;
  }

  private boolean isValidLogicalType(String code) {
    StructureDefinition sd = tCtxt.fetchTypeDefinition(code);
    if (sd != null) {
      return true;
    }
    sd = sCtxt.fetchTypeDefinition(code);
    if (sd != null && !sd.getSourcePackage().isCore()) {
      return true;
    }
    return false;
  }

  private int addDatatypeSlice(StructureDefinition sd, int offset, int insPoint, ElementDefinition base, String type) {
    ElementDefinition ned = new ElementDefinition(tCtxt.getModelContext(), base.getPath());
    ned.setSliceName("_datatype");
    ned.setShort("DataType name '"+type+"' from "+VersionUtilities.getNameForVersion(sCtxt.getFHIRVersion()));
    ned.setDefinition(ned.getShort());
    ned.setMin(1);
    ned.setMax("1");
    ned.addType().setCode("Extension").addProfile("http://hl7.org/fhir/StructureDefinition/_datatype");
    offset = addDiffElement(sd, insPoint, offset, ned);
    //    // set the extensions to 0
    //    ElementDefinition need = new ElementDefinition(base.getPath()+".extension");
    //    need.setMax("0");
    //    offset = addDiffElement(sd, insPoint, offset, need);
    //    // fix the url 
    //    ned = new ElementDefinition(base.getPath()+".url");
    //    ned.setFixed(new UriType("http://hl7.org/fhir/StructureDefinition/_datatype"));
    //    offset = addDiffElement(sd, insPoint, offset, ned);
    // set the value 
    ned = new ElementDefinition(tCtxt.getModelContext(), base.getPath()+".value[x]");
    ned.setMin(1);
    offset = addDiffElement(sd, insPoint, offset, ned);
    ned.addType().setCode("string");
    ned.setFixed(new StringType(type));
    return offset;
  }

  private int addDiffElement(StructureDefinition sd, int insPoint, int offset, ElementDefinition ned) {
    sd.getDifferential().getElementList().add(insPoint+offset, ned);
    offset++;
    return offset;
  }

  private boolean isValidExtensionType(String type) {
    StructureDefinition extDef = tCtxt.fetchTypeDefinition("Extension");
    ElementDefinition ed = extDef.getSnapshot().getElementByPath("Extension.value");
    for (TypeRefComponent tr : ed.getTypeList()) {
      if (type.equals(tr.getCode())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Lift a value out of another tree into the profile being built: copy it, so a definition that
   * may be a cached resource in the source context is never aliased into the output, and impose
   * the target context on the copy, since setModelContext only allows adoption, not change.
   */
  @SuppressWarnings("unchecked")
  private <T extends Base> T adopt(T value) {
    if (value == null) {
      return null;
    }
    T res = (T) value.copy(Base.COPY_NOTHING);
    res.changeModelContext(tCtxt.getModelContext());
    return res;
  }

  private TypeRefComponent checkTypeReference(TypeRefComponent tr, Set<String> types) {
    String dt = getMappedDT(tr.getCode());
    if (dt != null) {
      if (types.contains(dt)) {
        return null;
      } else {
        return adopt(tr).setCode(dt);
      }
    } else if (StructureDefinitionUtilities.isDatatype(tCtxt, tr.getWorkingCode())) {
      return adopt(tr);
    } else {
      return null;
    }
  }

  private String getCorrectedProfile(CanonicalType c) {
    StructureDefinition sd = tCtxt.fetchResource(StructureDefinition.class, c.getValue());
    if (sd != null) {
      return c.getValue();
    }
    // or it might be something defined in the IG or it's dependencies
    sd = sCtxt.fetchResource(StructureDefinition.class, c.getValue());
    if (sd != null && !sd.getSourcePackage().isCore()) {
      return c.getValue();
    }
    return null;
  }

  private String getMappedDT(String code) {
    if (VersionUtilities.isR5Plus(tCtxt.getFHIRVersion())) {
      return code;
    }
    if (VersionUtilities.isR4Plus(tCtxt.getFHIRVersion())) {
      switch (code) {
      case "integer64" : return "string";
      default:
        return null;
      }
    }
    if (VersionUtilities.isR3Ver(tCtxt.getFHIRVersion())) {
      switch (code) {
      case "integer64" : return "string";
      case "canonical" : return "uri";
      case "url" : return "uri";
      default:
        return null;
      }
    }
    return null;
  }

  public void convertContext(StructureDefinition sd, List<ConversionMessage> log) {
    List<StructureDefinitionContextComponent> toRemove = new ArrayList<>();
    for (StructureDefinitionContextComponent ctxt : sd.getContextList()) {
      if (ctxt.getType() != null) {
        switch (ctxt.getType()) {
        case ELEMENT:
          // what happens here depends on whether there's version specific mappings.
          // if they're version specific, the context is kept as authored when it applies to the
          // version being produced (and the version range has done its job, so it's removed), and
          // dropped when it doesn't. If it's not version specific, we try guessing.
          if (ctxt.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE)) {
            if (ProfileUtilities.isApplicableToVersion(ctxt, tCtxt.getFHIRVersion())) {
              ctxt.removeExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
            } else {
              log.add(new ConversionMessage("Remove the extension context " + ctxt.getExpression() + " (not for this version)", ConversionMessageStatus.WARNING));
              toRemove.add(ctxt);
            }
          } else {
            String newPath = adaptPath(ctxt.getExpression());
            if (newPath == null) {
              log.add(new ConversionMessage("Remove the extension context " + ctxt.getExpression(), ConversionMessageStatus.WARNING));
              toRemove.add(ctxt);
            } else if (!newPath.equals(ctxt.getExpression())) {
              log.add(new ConversionMessage("Adjust the extension context " + ctxt.getExpression() + " to " + newPath, ConversionMessageStatus.WARNING));
              ctxt.setExpression(newPath);
            }
          }
          break;
        case EXTENSION:
          // nothing. for now
          break;
        case FHIRPATH:
          // nothing. for now ?
          break;
        case NULL:
          break;
        default:
          break;
        }
      }
    }
    sd.getContextList().removeAll(toRemove);
  }

  /**
   * WIP: change a context for an older version, or delete it (= return null)
   *
   * ToDo: Use the Cross-Version infrastructure to make this more intelligent
   *
   * @param path
   * @return
   */
  private String adaptPath(String path) {
    String base = path.contains(".") ? path.substring(0, path.indexOf(".")) : path;
    StructureDefinition sd = tCtxt.fetchTypeDefinition(base);
    if (sd == null) {
      StructureDefinition ssd = sCtxt.fetchTypeDefinition(base);
      if (ssd != null && ssd.getKind() == StructureDefinitionKind.RESOURCE) {
        if ("CanonicalResource".equals(base)) {
          return "CanonicalResource";
        } else {
          return "Basic";
        }
      } else if (ssd != null && ssd.getKind() == StructureDefinitionKind.COMPLEXTYPE) {
        return null;
      } else {
        return null;
      }
    } else {
      ElementDefinition ed = sd.getSnapshot().getElementByPath(base);
      if (ed == null) {
        return null;
      } else {
        return path;
      }
    }
  }

  public SearchParameter convert(SearchParameter resource, List<ConversionMessage> log) {
    SearchParameter res = resource.copy(Base.COPY_NOTHING);
    // the copy is leaving the source version's world: impose the target context before any
    // target-context content is added to it (setModelContext only allows adoption, not change)
    res.changeModelContext(tCtxt.getModelContext());
    // todo: translate resource types
    res.getBaseList().removeIf(t -> {
      String rt = t.asStringValue();
      boolean r = !tCtxt.typeServices().isResource(rt);
      if (r) {
        log.add(new ConversionMessage("Remove search base "+rt, ConversionMessageStatus.WARNING));
      }
      return r;
    }
        );
    return res;
  }

}
