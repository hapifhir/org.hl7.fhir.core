package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.convertors.factory.*;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionConstraintComponent;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionSnapshotComponent;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.TypeProfileRootMerger;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.IssueMessage;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.utilities.DefinitionNavigator;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.stream.Collectors;
import java.util.*;

/**
 * todo:
 *
 * Update the publisher so that if it sees must-support on an repeating element, it will hint the author that this should be clarified in the must-support documentation, and if it sees a mix of must-support values on slicer and slices, this will become warning. Same for obligations that don't make clear whether they apply to the set or the individual elements. Make an IG parameter so authors can advise the validator that they do, in fact, document this for must-support
 * from FHIR-50391
 */
public class StructureDefinitionValidator extends BaseValidator {

  public class SourcedInvariant {

    private String sd;
    private String ed;
    private String inv;
    protected SourcedInvariant(String sd, String ed, String inv) {
      super();
      this.sd = sd;
      this.ed = ed;
      this.inv = inv;
    }
    public String getSd() {
      return sd;
    }
    public String getEd() {
      return ed;
    }
    public String getInv() {
      return inv;
    }
  }

  public class FhirPathSorter implements Comparator<ExpressionNode> {

    @Override
    public int compare(ExpressionNode arg0, ExpressionNode arg1) {
      return arg0.toString().compareTo(arg1.toString());
    }

  }

  private FHIRPathEngine fpe;
  private boolean wantCheckSnapshotUnchanged;

  public StructureDefinitionValidator(BaseValidator parent, FHIRPathEngine fpe, boolean wantCheckSnapshotUnchanged) {
    super(parent);
    this.fpe = fpe;
    this.wantCheckSnapshotUnchanged = wantCheckSnapshotUnchanged;
  }

  // Base, and the R4 roots Element and Resource, are the only structures with no baseDefinition
  private boolean isRootStructure(String url) {
    return "http://hl7.org/fhir/StructureDefinition/Base".equals(url)
      || "http://hl7.org/fhir/StructureDefinition/Element".equals(url)
      || "http://hl7.org/fhir/StructureDefinition/Resource".equals(url);
  }

  public boolean validateStructureDefinition(ValidationContext valContext, List<ValidationMessage> errors, Element src, NodeStack stack)  {
    boolean ok = true;

    if (src.hasChild("baseDefinition")) {
      String url = src.getNamedChildValue("url");
      String base = src.getNamedChildValue("baseDefinition");
      String last = url;
      StructureDefinition sd = context.fetchResource(StructureDefinition.class, base, VersionResolutionRules.defaultRule());
      Set<String> visited = new HashSet<String>(); // the circle might be among the bases, and not come back to this definition
      while (sd != null) {
        boolean self = url != null && url.equals(sd.getUrl());
        if (self || !visited.add(sd.getVersionedUrl())) {
          ok = false;
          rule(valContext.getFrame(), errors, "2026-01-26", IssueType.UNKNOWN, stack, false, I18nConstants.SD_CIRCULAR_DEFINITION, self ? url : sd.getUrl(), last);
          break;
        }
        last = base;
        base = sd.getBaseDefinition();
        sd = context.fetchResource(StructureDefinition.class, base, ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()));
      }
    }
    StructureDefinition sd = null;
    StructureDefinition base = null;
    String typeName = null;
    boolean experimental = false;
    String url = null;
    try {
      url = src.getNamedChildValue("url", false);

      sd = loadAsSD(src);
      ok = checkExtensionContext(valContext.getFrame(), errors, src, stack) && ok;
      if (!isRootStructure(sd.getUrl())) {
        ok = rule(valContext.getFrame(), errors, "2026-10-27", IssueType.REQUIRED, stack.getLiteralPath(), sd.hasBaseDefinition() && sd.hasDerivation(), I18nConstants.SD_MUST_HAVE_BASE_AND_DERIVATION, sd.getUrl()) && ok;
      }

      List<ElementDefinition> snapshot = sd.getSnapshot().getElementList();
      sd.setSnapshot(null);
      typeName = sd.getTypeName();
      experimental = "true".equals(src.getNamedChildValue("experimental", false));
      base = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()));
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, stack.getLiteralPath(), base != null, I18nConstants.UNABLE_TO_FIND_BASE__FOR_, sd.getBaseDefinition(), "StructureDefinition, so can't check the differential")) {
        ok = rule(valContext.getFrame(), errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !base.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "Structure", base.getSourcePackage() != null ? base.getSourcePackage().getVID() : "??") && ok;
        if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, stack.getLiteralPath(), sd.hasDerivation(), I18nConstants.SD_MUST_HAVE_DERIVATION, sd.getUrl())) {
          checkTypeParameters(valContext.getFrame(), errors, stack, base, sd);
          boolean bok = base.getAbstract() || sd.hasKind() && sd.getKind() == base.getKind();
          ok = rule(valContext.getFrame(), errors, "2022-11-02", IssueType.NOTFOUND, stack.getLiteralPath(), bok, I18nConstants.SD_CONSTRAINED_KIND_NO_MATCH, sd.getKind().toCode(), base.getKind().toCode(), base.getType(), base.getUrl()) && ok;
          if (sd.getDerivation() == TypeDerivationRule.CONSTRAINT) {
            ok = rule(valContext.getFrame(), errors, "2022-11-02", IssueType.NOTFOUND, stack.getLiteralPath(), sd.hasType() && sd.getType().equals(base.getType()), I18nConstants.SD_CONSTRAINED_TYPE_NO_MATCH, sd.getType(), base.getType()) && ok;
            if (!src.hasUserData(UserDataNames.SNAPSHOT_ERRORS)) { // if it does, we've already logged these errors elsewhere
              List<ValidationMessage> msgs = new ArrayList<>();
              ProfileUtilities pu = new ProfileUtilities(context, msgs, null);
              pu.setForPublication(valContext.getFrame().getSettings().isForPublication());
              pu.setXver(xverManager);
              pu.setNewSlicingProcessing(!sd.hasFhirVersion() || VersionUtilities.isR4Plus(sd.getFhirVersion().toCode()));
              pu.generateSnapshot(base, sd, sd.getUrl(), "http://hl7.org/fhir/R4/", sd.getName());
              if (msgs.size() > 0) {
                for (ValidationMessage msg : msgs) {
                  // we need to set the location for the context 
                  String loc = msg.getLocation();
                  if (loc.startsWith("StructureDefinition.")) {
                    msg.setLocation(stack.getLiteralPath()+loc.substring(loc.indexOf(".")));
                  } else {
                    msg.setLocation(stack.getLiteralPath());
                  }
                  errors.add(msg);
                  ok = (!msg.isError()) && ok;
                }
              }
              if (!snapshot.isEmpty() && wantCheckSnapshotUnchanged) {
                int was = snapshot.size();
                int is = sd.getSnapshot().getElementList().size();
                ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, stack.getLiteralPath(), was == is, I18nConstants.SNAPSHOT_EXISTING_PROBLEM, was, is) && ok;
              }
            } else {
              var snap = (StructureDefinitionSnapshotComponent) src.getUserData(UserDataNames.SNAPSHOT_DETAILS);
              sd.setSnapshot(snap);
            }
          } else {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, stack.getLiteralPath(), sd.hasType() && !sd.getType().equals(base.getType()), I18nConstants.SD_SPECIALIZED_TYPE_MATCHES, sd.getType(), base.getType()) && ok;
          }
        } else {
          ok = false;
        }
        if ("constraint".equals(src.getChildValue("derivation"))) {
          ok = rule(valContext.getFrame(), errors, "2022-11-02", IssueType.NOTFOUND, stack.getLiteralPath(), base.getKindElement().primitiveValue().equals(src.getChildValue("kind")), 
              I18nConstants.SD_DERIVATION_KIND_MISMATCH, base.getKindElement().primitiveValue(), src.getChildValue("kind")) && ok;
        }
        warning(valContext.getFrame(), errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), !base.getExperimental() || experimental, I18nConstants.SD_BASE_EXPERIMENTAL, sd.getBaseDefinition());
      }
    } catch (Exception e) {
      if (valContext.getFrame().getSettings().isDebug()) { 
        e.printStackTrace();
      }
      rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.ERROR_GENERATING_SNAPSHOT, e.getMessage());
      ok = false;
    }
    if (sd != null && base != null) {
      try {
        String abstractV = src.getNamedChildValue("abstract");
        if ("true".equals(abstractV)) {
          String burl = src.getNamedChildValue("url");
          if  (burl != null) {
            boolean bok = false;
            for (StructureDefinition sdb : context.fetchResourcesByType(StructureDefinition.class)) {
              if (burl.equals(sdb.getBaseDefinitionNoVersion())) {
                bok = true;
              }
            }
            warning(valContext.getFrame(), errors, "2024-12-31", IssueType.NOTFOUND, stack.getLiteralPath(), bok, I18nConstants.SD_DERIVATION_NO_CONCRETE, typeName);
          }
        }
        List<Element> differentials = src.getChildrenByName("differential");
        // with no differential, there's nothing to say what this definition adds to its base, and the rules about
        // that (what a profile is allowed to change, what an obligation profile can say, and so on) are not applied
        warning(valContext.getFrame(), errors, "2026-12-31", IssueType.INFORMATIONAL, stack.getLiteralPath(),
            !differentials.isEmpty() || !src.hasChild("snapshot", false) || !src.hasChild("baseDefinition", false), I18nConstants.SD_NO_DIFFERENTIAL);
        List<Element> snapshots = src.getChildrenByName("snapshot");
        boolean logical = "logical".equals(src.getNamedChildValue("kind", false));
        boolean constraint = "constraint".equals(src.getNamedChildValue("derivation", false));
        // the differential's elements by id, for the snapshot's checks. null when there's no differential: an empty
        // map is a differential whose elements have no ids
        Map<String, Element> diffById = new HashMap<>();
        Set<String> badSlicings = new HashSet<>(); // see noteBadSlicing
        for (Element differential : differentials) {
          ok = validateElementList(valContext, errors, differential, stack.push(differential, -1, null, null), false, snapshots.size() > 0, sd, typeName, logical, constraint, src.getNamedChildValue("type", false), src.getNamedChildValue("url", false), src.getNamedChildValue("version", false), src.getNamedChildValue("type", false), base, experimental, null, badSlicings) && ok;
          for (Element de : differential.getChildrenByName("element")) {
            String id = de.getNamedChildValue("id", false);
            if (id != null) {
              diffById.put(id, de);
            }
          }
        }
        for (Element snapshotE : snapshots) {
          ok = validateElementList(valContext, errors, snapshotE, stack.push(snapshotE, -1, null, null), true, true, sd, typeName, logical, constraint, src.getNamedChildValue("type", false), src.getNamedChildValue("url", false), src.getNamedChildValue("version", false), src.getNamedChildValue("type", false), base, experimental, differentials.isEmpty() ? null : diffById, badSlicings) && ok;
        }
        if (!(differentials.isEmpty() && snapshots.isEmpty())) {
          ok = checkPossibleValues(valContext.getFrame(), errors, sd, stack.push(snapshots.isEmpty() ? differentials.get(0) : snapshots.get(0), -1, null, null)) && ok;
          ok = checkSlicing(valContext.getFrame(), errors, sd, stack.push(snapshots.isEmpty() ? differentials.get(0) : snapshots.get(0), -1, null, null), badSlicings) && ok;
        }
        // a profile on Observation that fixes a LOINC code: check what it allows against what LOINC says
        if (constraint && "Observation".equals(typeName) && sd.hasSnapshot()) {
          new ObservationProfileValidator(this).checkLoinc(valContext, errors, sd, stack);
        }
        // a profile that fixes SNOMED CT codes: check them against what SNOMED CT says about them
        if (constraint && sd.hasSnapshot() && SnomedProfileValidator.TYPES.contains(typeName)) {
          ok = new SnomedProfileValidator(this).check(valContext, errors, sd, stack) && ok;
        }

        // obligation profile support
        // (the flag as it is published, and the two URLs that it had before that)
        if (src.hasExtension(ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_NEW, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_OLD)) {
          Element ext = src.getExtension(ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_NEW, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_OLD);
          Element value = ext.getNamedChild("value", false);
          if (value != null && "true".equals(value.primitiveValue())) {
            if (rule(valContext.getFrame(), errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), "constraint".equals(src.getNamedChildValue("derivation", false)), I18nConstants.SD_OBGLIGATION_PROFILE_DERIVATION)) {
              if (warning(valContext.getFrame(), errors, "2023-05-27", IssueType.NOTFOUND, stack.getLiteralPath(), base != null, I18nConstants.SD_OBGLIGATION_PROFILE_UKNOWN, src.getNamedChildValue("baseDefinition", false))) {
                for (Element differential : differentials) {
                  ok = validateObligationProfile(valContext.getFrame(), errors, differential, stack.push(differential, -1, null, null), base) && ok;
                }
              }
            } else {
              ok = false;
            }
          }
        }

        List<Element> extensions = src.getChildren("extension");
        int c = 0;
        for (Element extension : extensions) {
          if (Utilities.existsInList(extension.getNamedChildValue("url", false), ExtensionDefinitions.EXT_OBLIGATION_INHERITS_NEW, ExtensionDefinitions.EXT_OBLIGATION_INHERITS_OLD)) {
            ok = validateInheritsObligationProfile(valContext.getFrame(), errors, extension, stack.push(extension, c, null, null), src) && ok;
          }
          c++;
        }

        List<Element> contextInvariants = src.getChildren("contextInvariant");
        c = 0;
        for (Element contextInvariant : contextInvariants) {
          ok = validateContextInvariant(valContext, errors, contextInvariant, src, stack.push(contextInvariant, c, null, null)) && ok;
          c++;
        }

        // if this is defining an extension, make sure that the extension fixed value matches the URL
        String type = src.getNamedChildValue("type", false);
        if ("Extension".equals(type)) {
          String baseD = src.getNamedChildValue("baseDefinition", false);
          if ("http://hl7.org/fhir/StructureDefinition/Extension".equals(baseD) && url != null) {
            String fixedUrl = getFixedValue(src);
            if (rule(valContext.getFrame(), errors, "2023-08-05", IssueType.INVALID, stack.getLiteralPath(), fixedUrl != null, I18nConstants.SD_EXTENSION_URL_MISSING, url)) {
              ok = rule(valContext.getFrame(), errors, "2023-08-05", IssueType.INVALID, stack.getLiteralPath(), url.equals(fixedUrl), I18nConstants.SD_EXTENSION_URL_MISMATCH, url, fixedUrl) && ok;
            } else {
              ok = false;
            }
          }
        }

        if (sd.hasExtension(ExtensionDefinitions.EXT_SD_COMPLIES_WITH_PROFILE)) {
          for (Extension ext : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_COMPLIES_WITH_PROFILE)) {
            String curl = ext.getValue().primitiveValue();
            StructureDefinition auth = context.fetchResource(StructureDefinition.class, curl, ExtensionUtilities.getVersionResolutionRules(ext.getValue()), null, sd);
            if (auth == null) {
              ok = rule(valContext.getFrame(), errors, "2025-03-30", IssueType.INVALID, stack.getLiteralPath(), false, I18nConstants.SD_EXTENSION_COMPLIES_WITH_UNKNOWN, curl) && ok;
            } else {
              List<ValidationMessage> messages = new CompliesWithChecker(context).checkCompliesWith(sd, auth);
              IssueSeverity level = IssueSeverity.INFORMATION;
              for (ValidationMessage vm : messages) {
                level = IssueSeverity.max(level, vm.getLevel());
              }
              if (level == IssueSeverity.ERROR) {
                List<String> msgs = new ArrayList<>();
                for (ValidationMessage vm : messages.stream().filter(vm -> vm.getLevel() == IssueSeverity.ERROR).collect(Collectors.toList())) {
                  msgs.add(vm.getMessage());
                }
                rule(valContext.getFrame(), errors, "2025-03-30", IssueType.INVALID, stack.getLiteralPath(), false, messages, I18nConstants.SD_EXTENSION_COMPLIES_WITH_ERROR, curl,
                  CommaSeparatedStringBuilder.join2(", ", " and ", msgs));
              } else if (level == IssueSeverity.WARNING) {
                List<String> msgs = new ArrayList<>();
                for (ValidationMessage vm : messages.stream().filter(vm -> vm.getLevel() == IssueSeverity.WARNING).collect(Collectors.toList())) {
                  msgs.add(vm.getMessage());
                }
                warning(valContext.getFrame(), errors, "2025-03-30", IssueType.INVALID, stack.getLiteralPath(), false, messages, I18nConstants.SD_EXTENSION_COMPLIES_WITH_WARNING, curl,
                  CommaSeparatedStringBuilder.join2(", ", " and ", msgs));
              }            
            }
          }
        }
      } catch (Exception e) {
        if (valContext.getFrame().getSettings().isDebug()) { 
          e.printStackTrace();
        }
        rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.ERROR_PROCESSING_SNAPSHOT, e.getMessage());
        ok = false;
      }
    }
    return ok;
  }

  private boolean checkTypeParameters(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, StructureDefinition base, StructureDefinition derived) {
    String bt = ExtensionUtilities.readStringExtension(base, ExtensionDefinitions.EXT_TYPE_PARAMETER);
    if (bt == null) {
      return true;
    } else {
      if (rule(frame, errors, "2024-05-29", IssueType.INVALID, stack.getLiteralPath(), derived.hasExtension(ExtensionDefinitions.EXT_TYPE_PARAMETER), I18nConstants.SD_TYPE_PARAMETER_MISSING, base.getVersionedUrl(), bt, derived.getVersionedUrl())) {
        String dt = ExtensionUtilities.readStringExtension(derived, ExtensionDefinitions.EXT_TYPE_PARAMETER);
        StructureDefinition bsd = context.fetchTypeDefinition(bt);
        StructureDefinition dsd = context.fetchTypeDefinition(dt);
        if (rule(frame, errors, "2024-05-29", IssueType.INVALID, stack.getLiteralPath(), bsd != null, I18nConstants.SD_TYPE_PARAMETER_UNKNOWN, base.getVersionedUrl(), bt) && 
            rule(frame, errors, "2024-05-29", IssueType.INVALID, stack.getLiteralPath(), dsd != null, I18nConstants.SD_TYPE_PARAMETER_UNKNOWN, derived.getVersionedUrl(), dt)) {
          StructureDefinition t = dsd;
          Set<StructureDefinition> seen = newSeenSet();
          while (t != bsd && t != null) {
            t = fetchBaseOnce(t, seen);
          }
          return rule(frame, errors, "2024-05-29", IssueType.INVALID, stack.getLiteralPath(), t != null, I18nConstants.SD_TYPE_PARAMETER_INVALID, base.getVersionedUrl(), bt, derived.getVersionedUrl(), dt);
        }
      }
      return false;
    }
  }

  private String getFixedValue(Element src) {
    Element list = src.getNamedChild("differential", false);
    if (list == null) {
      // a definition can have only a snapshot: then that is where the value is
      list = src.getNamedChild("snapshot", false);
    }
    if (list != null) {
      for (Element ed : list.getChildrenByName("element")) {
        String path = ed.getNamedChildValue("path", false);
        if ("Extension.url".equals(path)) {
          return ed.getNamedChildValue("fixed", false);
        }
      }
    }
    return null;
  }

  private boolean validateInheritsObligationProfile(ValidationFrame frame, List<ValidationMessage> errors, Element extension, NodeStack stack, Element src) {
    String tgt = extension.getNamedChildValue("value", false);
    if (rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), tgt != null, 
        I18nConstants.SD_OBGLIGATION_INHERITS_PROFILE_NO_TARGET)) {
      StructureDefinition sd = context.fetchResource(StructureDefinition.class, tgt, ElementModelUtilities.getVersionResolutionRules(extension.getNamedChild("value")));
      if (rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), sd != null, 
          I18nConstants.SD_OBGLIGATION_INHERITS_PROFILE_TARGET_NOT_FOUND, tgt))  {
        if (rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), ExtensionUtilities.readBoolExtension(sd, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_NEW, ExtensionDefinitions.EXT_OBLIGATION_PROFILE_FLAG_OLD),
            I18nConstants.SD_OBGLIGATION_INHERITS_PROFILE_NOT_RIGHT_TYPE, tgt)) {
          String base = src.getNamedChildValue("baseDefinition", false);
          if (rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), base != null && base.equals(sd.getBaseDefinition()), 
              I18nConstants.SD_OBGLIGATION_INHERITS_PROFILE_NOT_RIGHT_BASE, tgt, sd.getBaseDefinition(), base)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private boolean validateObligationProfile(ValidationFrame frame, List<ValidationMessage> errors, Element elementList, NodeStack stack, StructureDefinition base) {
    boolean ok = true;
    List<Element> elements = elementList.getChildrenByName("element");
    int cc = 0;
    for (Element element : elements) {
      ok = validateObligationProfileElement(frame, errors, element, stack.push(element, cc, null, null), base) && ok;
      cc++;
    }    
    return ok;
  }

  private boolean validateObligationProfileElement(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack push, StructureDefinition base) {
    // rules: it must exist in the base snapshot 
    // it must only add must-support, obligations and extra bindings
    String id = element.getNamedChildValue("id", false);
    ElementDefinition bd = base.getSnapshot().getElementById(id);
    if (rule(frame, errors, "2023-05-27", IssueType.INVALID, push.getLiteralPath(), bd != null, I18nConstants.SD_OBGLIGATION_PROFILE_UNMATCHED, id, base.getVersionedUrl())) {
      boolean ok = true;
      String name = null;
      int c = 0;
      for (Element child : element.getChildList()) {
        if (child.getName().equals(name)) {
          c++;
        } else {
          name = child.getName();
          c = 0;
        }
        NodeStack stack = push.push(child, c, null, null);
        if (child.getName().equals("extension")) {
          String url = child.getNamedChildValue("url", false);
          if (Utilities.existsInList(url, ExtensionDefinitions.EXT_OBLIGATION_CORE, ExtensionDefinitions.EXT_OBLIGATION_TOOLS)) {
            // this is ok, and it doesn't matter what's in the obligation
          } else {
            ok = false;
            rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), false, 
                I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL, id, child.getName()+"#"+url);
          }
        } else if (child.getName().equals("mustSupport")) {
          // this is ok, and there's nothing to check 
        } else if (child.getName().equals("min")) {
          // this is ok, and what there is to be checked will be checked elsewhere
        } else if (child.getName().equals("max")) {
          // this is ok, and what there is to be checked will be checked elsewhere
        } else if (child.getName().equals("id")) {
          // this is ok (it must have this), and there's nothing to check 
        } else if (child.getName().equals("binding")) {
          if (rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), bd.hasBinding(), 
              I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL_BINDING, id)) {
            ok = validateObligationProfileElementBinding(frame, errors, child, stack, id, bd)  && ok;
          } else {
            ok = false;
          }
        } else if (child.getName().equals("sliceName")) {
          // an obligation on a slice that the base defines: the element has to name the slice, and it can't be a new one
          ok = rule(frame, errors, "2026-12-31", IssueType.INVALID, stack.getLiteralPath(), child.primitiveValue() != null && child.primitiveValue().equals(bd.getSliceName()),
              I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL, id, child.getName()) && ok;
        } else if (child.getName().equals("type")) {
          // obligations can be put on a type: it has to be a type of the base, with nothing but extensions added
          ok = rule(frame, errors, "2026-12-31", IssueType.INVALID, stack.getLiteralPath(), isTypeOfBaseWithOnlyExtensions(child, bd),
              I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL, id, child.getName()) && ok;
        } else if (child.getName().equals("path")) {
          ok = rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), child.primitiveValue().equals(bd.getPath()), 
              I18nConstants.SD_OBGLIGATION_PROFILE_PATH_WRONG, id, child.primitiveValue(), bd.getPath()) && ok;
        } else {
          ok = false;
          rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), false, 
              I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL, id, child.getName());
        }
      }
      return ok;
    } else {
      return false;
    }
  }

  private boolean isTypeOfBaseWithOnlyExtensions(Element type, ElementDefinition bd) {
    String code = type.getNamedChildValue("code", false);
    if (code == null || bd.getType(code) == null) {
      return false;
    }
    for (Element child : type.getChildList()) {
      if (!Utilities.existsInList(child.getName(), "code", "extension", "id")) {
        return false;
      }
    }
    return true;
  }

  private boolean validateObligationProfileElementBinding(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack nstack, String id, ElementDefinition bd) {
    // rules can only have additional bindings 
    boolean ok = true;
    String name = null;
    int c = 0;
    for (Element child : element.getChildList()) {
      if (child.getName().equals(name)) {
        c++;
      } else {
        name = child.getName();
        c = 0;
      }
      NodeStack stack = nstack.push(child, c, null, null);
      if (child.getName().equals("extension")) {
        String url = child.getNamedChildValue("url", false);
        if ("http://hl7.org/fhir/tools/StructureDefinition/additional-binding".equals(url) && !VersionUtilities.isR5Plus(context.getFHIRVersion())) {
          Element purpose = child.getExtension("purpose");
          if (purpose != null) { // should be an error elsewhere
            String code = purpose.getNamedChildValue("value", false);

            ok = rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), !Utilities.existsInList(code, "maximum", "required", "extensible"), 
                I18nConstants.SD_OBGLIGATION_PROFILE_INVALID_BINDING_CODE, id, code) && ok;
          }
        } else {
          ok = false;
          rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), false, 
              I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL, id, child.getName()+"#"+url);
        }
      } else if (child.getName().equals("additional") && VersionUtilities.isR5Plus(context.getFHIRVersion())) {
        String code = child.getNamedChildValue("purpose", false);
        ok = rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), !Utilities.existsInList(code, "maximum", "required", "extensible"), 
            I18nConstants.SD_OBGLIGATION_PROFILE_INVALID_BINDING_CODE, id, code) && ok;
      } else if (child.getName().equals("strength")) {
        // this has to be repeated, and has to be the same as the derivation
        String strengthBase = bd.getBinding().getStrengthElement().asStringValue();
        String strengthDerived = child.primitiveValue();
        ok = rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), strengthBase != null && strengthBase.equals(strengthDerived), 
            I18nConstants.SD_OBGLIGATION_PROFILE_INVALID_BINDING_STRENGTH, id, strengthDerived, strengthBase) && ok;        
      } else {
        ok = false;
        rule(frame, errors, "2023-05-27", IssueType.INVALID, stack.getLiteralPath(), false, 
            I18nConstants.SD_OBGLIGATION_PROFILE_ILLEGAL_ON_BINDING, id, child.getName());
      }
    }
    return ok;
  }

  private boolean checkExtensionContext(ValidationFrame frame, List<ValidationMessage> errors, Element src, NodeStack stack) throws IOException {
    boolean ok = true;
    String type = src.getNamedChildValue("type", false);
    List<Element> eclist = src.getChildren("context");
    List<Element> cilist = src.getChildren("contextInvariant");
    int i = 0;
    for (Element ec : eclist) {
      NodeStack n = stack.push(ec, i, null, null);
      if ("Extension".equals(type)) {
        String ct = null;
        String cv = null; 
        if (VersionUtilities.isR4Plus(context.getFHIRVersion())) {
          ct = ec.getNamedChildValue("type", false);
          cv = ec.getNamedChildValue("expression", false);          
        } else {
          ct = src.getNamedChildValue("contextType", false); /// todo - this doesn't have the right value
          cv = ec.primitiveValue();
        }
        if ("element".equals(ct)) {
          ok = checkElementDefinition(frame, errors, n, ec, cv) && ok;
        }
        if ("element".equals(ct) && "Element".equals(cv)) {
          warning(frame, errors, "2023-04-23", IssueType.BUSINESSRULE, n.getLiteralPath(), false, I18nConstants.SD_CONTEXT_SHOULD_NOT_BE_ELEMENT, cv, src.getNamedChildValue("id", false));
        } else if ("fhirpath".equals(ct)) {        	
          warning(frame, errors, "2023-12-05", IssueType.BUSINESSRULE, n.getLiteralPath(), !isElement(cv), I18nConstants.SD_CONTEXT_SHOULD_NOT_BE_FHIRPATH, cv, src.getNamedChildValue("id", false));
        }
      } else if (!hasJsonName(src)) { // special case: if there's a json name, it can be used as an extension
        ok = rule(frame, errors, "2023-04-23", IssueType.INVALID, n.getLiteralPath(), false, I18nConstants.SD_NO_CONTEXT_WHEN_NOT_EXTENSION, type) && ok;
      }
      i++;
    }
    i = 0;
    for (Element ci : cilist) {
      NodeStack n = stack.push(ci, i, null, null);
      if ("Extension".equals(type)) {

      } else {
        ok = rule(frame, errors, "2023-04-23", IssueType.INVALID, n.getLiteralPath(), false, I18nConstants.SD_NO_CONTEXT_INV_WHEN_NOT_EXTENSION, type) && ok;
      }
      i++;
    }
    return ok;
  }

  private boolean hasElementWithId(StructureDefinition sd, String id) {
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (id.equals(ed.getId())) {
        return true;
      }
    }
    return false;
  }

  private boolean checkElementDefinition(ValidationFrame frame, List<ValidationMessage> errors, NodeStack n, Element ec, String path) throws IOException {
    boolean ok = true;
    String startVer;
    String endVer;
    Element ext = ec.getExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
    if (ext != null && ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START)) {
      startVer = ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START);
    } else {
      startVer = frame.getSettings().getMinVersion();
      if (startVer == null) {
        startVer = context.getFHIRVersion();
      }
    }

    if (ext != null && ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END)) {
      endVer = ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END);
    } else {
      endVer = frame.getSettings().getMaxVersion();
      if (endVer == null) {
        endVer = context.getFHIRVersion();
      }
    }
    List<String> versionList = VersionUtilities.iterateCorePublishedVersions(startVer, endVer);
    for (String v : versionList) {
      IWorkerContext ctxt = validator().getContextForVersion(v);
      try {
        String pp = (path.contains("#") ? path.substring(path.indexOf("#") + 1) : path);
        String[] p = pp.split("\\.");
        String url = path.contains("#") ? path.substring(0, path.indexOf("#")) : "http://hl7.org/fhir/StructureDefinition/" + p[0];

        StructureDefinition sd = ctxt.fetchResource(StructureDefinition.class, url, VersionResolutionRules.defaultRule());
        if (sd == null && url.equals("http://hl7.org/fhir/StructureDefinition/CanonicalResource")) {
          // this is a hack for the fact that CanonicalResource wasn't properly defined in R3-R5
          sd = ctxt.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/CodeSystem", VersionResolutionRules.defaultRule());
          pp = pp.replace("CanonicalResource", "CodeSystem");
          String[] pCanonical = pp.split("\\.");
          p = pCanonical;
        }
        if (sd == null && url.equals("http://hl7.org/fhir/StructureDefinition/MetadataResource")) {
          // this is a hack for the fact that MetadataResource wasn't properly defined in R3-R5
          sd = ctxt.fetchResource(StructureDefinition.class, "http://hl7.org/fhir/StructureDefinition/PlanDefinition", VersionResolutionRules.defaultRule());
          pp = pp.replace("MetadataResource", "PlanDefinition");
          String[] pMetadata = pp.split("\\.");
          p = pMetadata;
        }
        if (sd == null) {
          ok = false;
          rule(frame, errors, "2025-07-25", IssueType.INVALID, n.getLiteralPath(), false, versionList.size() == 1 ? I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND : I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND_VER, path, ctxt.getFHIRVersion());
        } else if (path.contains("#") && hasElementWithId(sd, pp)) {
          // an element id in the profile, which can have slice names in it (Observation.component:SystolicBP)
        } else {
          DefinitionNavigator dn = new DefinitionNavigator(ctxt, sd, false, true);
          for (int i = 1; i < p.length; i++) {
            if (dn != null) {
              dn = dn.childByName(p[i]);
            }
          }
          if (dn == null) {
            ok = false;
            rule(frame, errors, "2025-07-25", IssueType.INVALID, n.getLiteralPath(), false, versionList.size() == 1 ? I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND : I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND_VER, path, ctxt.getFHIRVersion());
          }
        }
      } catch (Exception e) {
        ok = false;
        rule(frame, errors, "2025-07-25", IssueType.INVALID, n.getLiteralPath(), false, versionList.size() == 1 ? I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND : I18nConstants.SD_CONTEXT_SHOULD_ELEMENT_NOT_FOUND_VER, path, ctxt.getFHIRVersion());
      }
    }
    return ok;
  }

  private boolean hasJsonName(Element sd) {
    Element rootDefn = null;
    if (sd.hasChild("snapshot")) {
      Element snapshot = sd.getNamedChild("snapshot");
      if (snapshot.hasChildren("element")) {
        rootDefn = snapshot.getChildren("element").get(0);
      }
    }
    if (rootDefn == null && sd.hasChild("differential")) {
      Element differential = sd.getNamedChild("differential");
      if (differential.hasChildren("element")) {
        rootDefn = differential.getChildren("element").get(0);
      }
    }
    if (rootDefn != null) {
      return rootDefn.hasExtension(ExtensionDefinitions.EXT_JSON_NAME, ExtensionDefinitions.EXT_JSON_NAME_DEPRECATED);
    } else {
      return false;
    }
  }

  private boolean isElement(String cv) {
    String tn = cv.contains(".") ? cv.substring(0, cv.indexOf(".")) : cv;
    StructureDefinition sd = context.fetchTypeDefinition(tn);
    if (sd != null) {
      return sd.getSnapshot().getElementByPath(cv) != null;
    } else {
      return false;
    }
  }

  /** the slicing on this element has a discriminator that isn't valid. That's reported, and the slices aren't checked against it (see checkSliceGroup) */
  private void noteBadSlicing(Set<String> badSlicings, Element element) {
    String id = element.getNamedChildValue("id", false);
    if (id != null) {
      badSlicings.add(id);
    }
  }

  private boolean validateElementList(ValidationContext valContext, List<ValidationMessage> errors, Element elementList, NodeStack stack, boolean snapshot, boolean hasSnapshot, StructureDefinition sd, String typeName, boolean logical, boolean constraint, String rootPath, 
      String profileUrl, String profileVersion, String profileType, StructureDefinition base, boolean experimental, Map<String, Element> diffById, Set<String> badSlicings) {
    Map<String, SourcedInvariant> invariantMap = new HashMap<>();
    boolean ok = true;
    List<Element> elements = elementList.getChildrenByName("element");
    int cc = 0;
    for (Element element : elements) {
      ok = validateElementDefinition(valContext, errors, elements, element, stack.push(element, cc, null, null), snapshot, hasSnapshot, sd, typeName, logical, constraint, invariantMap, rootPath, profileUrl, profileVersion, profileType, base, experimental, diffById, badSlicings) && ok;
      cc++;
    }    
    return ok;
  }

  private boolean validateElementDefinition(ValidationContext valContext, List<ValidationMessage> errors, List<Element> elements, Element element, NodeStack stack, boolean snapshot, boolean hasSnapshot, StructureDefinition sd, String typeName, boolean logical, boolean constraint, Map<String, SourcedInvariant> invariantMap, String rootPath, String profileUrl, String profileVersion, String profileType, StructureDefinition base, boolean experimental, Map<String, Element> diffById, Set<String> badSlicings) {
    boolean ok = true;
    boolean typeMustSupport = false;
    String path = element.getNamedChildValue("path", false);
    if (path == null) {
      throw new FHIRException("Unable to process Element: no path provided");
    }
    ok = rule(valContext.getFrame(), errors, "2022-11-02", IssueType.NOTFOUND, stack.getLiteralPath(), typeName == null || path.equals(typeName) || path.startsWith(typeName+"."), I18nConstants.SD_PATH_TYPE_MISMATCH, typeName, path) && ok;
    if (!snapshot) {
      ok = rule(valContext.getFrame(), errors, "2023-01-17", IssueType.INVALID, stack.getLiteralPath(), path.contains(".") || !element.hasChild("slicing", false), I18nConstants.SD_NO_SLICING_ON_ROOT, path) && ok;
    }
    ok = rule(valContext.getFrame(), errors, "2023-05-22", IssueType.NOTFOUND, stack.getLiteralPath(), snapshot || !constraint || !element.hasChild("meaningWhenMissing", false) || meaningWhenMissingAllowed(element), I18nConstants.SD_ELEMENT_NOT_IN_CONSTRAINT, "meaningWhenMissing", path) && ok;
    // not for logical models: their paths can have characters that an id can't have, so the ids can't follow the paths
    if (!snapshot && constraint && !logical && VersionUtilities.isR4Plus(context.getFHIRVersion())) {
      ok = checkElementId(valContext.getFrame(), errors, stack, element, path) && ok;
    }
    if (!snapshot && !path.contains(".")) {
      ok = validateRootElement(valContext.getFrame(), errors, element, stack, path, logical, constraint, "Extension".equals(typeName), base) && ok;
    }
    // in a constraint, the snapshot generator checks the differential against the base (including the types)
    if (path.contains(".") && (snapshot || !constraint)) {
      ok = checkChildIsDefinedByType(valContext.getFrame(), errors, elements, element, stack, path) && ok;
    }

    List<Element> types = element.getChildrenByName("type");
    Set<String> typeCodes = new HashSet<>();
    Set<String> characteristics = new HashSet<>();
    boolean characteristicsValid = false;
    Map<String, Set<String>> typeCharacteristics = new LinkedHashMap<>();
    if (!path.contains(".")) {
      typeCodes.add(path); // root is type
      addCharacteristics(characteristics, path);
      characteristicsValid = true;
    }
    
    if (element.hasChild("slicing")) {
      Element slicing = element.getNamedChild("slicing");
      NodeStack sStack = stack.push(slicing, -1, null, null);
      
      // validating slicing. 
      // slicing can only be present if base cardinality > 1, but we can't always know that on the differential - though we can look it up 
      String tn = path.contains(".") ? path.substring(0, path.indexOf(".")) : path;
      StructureDefinition tsd = context.fetchTypeDefinition(tn);
      ElementDefinition ted = null;
      if (tsd != null) {
        ted = tsd.getSnapshot().getElementByPath(path);
        if (ted != null) {
          ok = rule(valContext.getFrame(), errors, "2022-11-02", IssueType.NOTFOUND, sStack, canSlice(ted), I18nConstants.SD_PATH_NO_SLICING, path) && ok;
        }
      }
      int i = 0;
      for (Element discriminator : slicing.getChildren("discriminator")) {
        NodeStack dStack = sStack.push(discriminator, i, null, null);
        String type = discriminator.getNamedChildValue("type");        
        if (VersionUtilities.isR5Plus(context.getFHIRVersion())) {
          warning(valContext.getFrame(), errors, "2024-11-06", IssueType.BUSINESSRULE, dStack, !"pattern".equals(type), I18nConstants.SD_PATH_SLICING_DEPRECATED_R5, type);
        } else {
          hint(valContext.getFrame(), errors, "2024-11-06", IssueType.BUSINESSRULE, dStack, !"pattern".equals(type), I18nConstants.SD_PATH_SLICING_DEPRECATED, type);
        }
        String pathExp = discriminator.getNamedChildValue("path");
        if (ted != null) {
          TypeDetails td = getTypesForElement(elements, element, tn, tsd.getUrl());
          if (!td.isEmpty()) {
            List<IssueMessage> warnings = new ArrayList<IssueMessage>();
            try {
              FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = valContext.getFHIRPathFrame(fpe);
              TypeDetails eval = fpe.checkOnTypes(null, fpFrame, "Resource", tn, td, fpe.parse(fpFrame, pathExp), warnings, true); // appInfo must be null (or a ValidationContext): there are no external constants in discriminator paths
              if (eval.isEmpty()) {
                ok = rule(valContext.getFrame(), errors, "2024-11-06", IssueType.INVALID, dStack, false, I18nConstants.SD_PATH_NOT_VALID, pathExp, path) && ok;
                noteBadSlicing(badSlicings, element);
              } 
            } catch (Exception e) {
                ok = rule(valContext.getFrame(), errors, "2024-11-06", IssueType.INVALID, dStack, false, I18nConstants.SD_PATH_ERROR, pathExp, path, e.getMessage()) && ok;
                noteBadSlicing(badSlicings, element);
            }
          }
        }
        i++;
      }
    }

    if (!snapshot && constraint && base != null && element.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC)) {
      // a type-specifier decides how an instance is read, so it belongs to the definition of the type. A profile can
      // replace the type of one that the base has (with a type derived from it: the snapshot generator checks that),
      // but where the element it constrains has none, it can't have any
      ElementDefinition bed = base.getSnapshot().getElementById(element.getNamedChildValue("id"));
      if (bed == null) {
        bed = base.getSnapshot().getElementByPath(path);
      }
      ok = rule(valContext.getFrame(), errors, "2026-12-16", IssueType.BUSINESSRULE, stack, bed == null || bed.hasExtension(ExtensionDefinitions.EXT_TYPE_SPEC),
        I18nConstants.SD_TYPE_SPEC_NOT_IN_BASE, path, base.getVersionedUrl()) && ok;
    }

    if (!snapshot && (element.hasChild("fixed") || element.hasChild("pattern")) && base != null) {
      ElementDefinition ed = getDefinitionFromBase(base, element.getNamedChildValue("id"), element.getNamedChildValue("path"));
      if (ed != null && (ed.hasFixed() || ed.hasPattern())) {
        if (ed.hasFixed()) {
          Element fixed = element.getNamedChild("fixed");
          if (fixed != null) {
            NodeStack fn = stack.push(fixed, 0, null, null);            
            if (rule(valContext.getFrame(), errors, "2024-03-26", IssueType.INVALID, fn, fixed.fhirType().equals(ed.getFixed().fhirType()), I18nConstants.SD_ELEMENT_FIXED_WRONG_TYPE, ed.getFixed().fhirType(), fixed.fhirType())) {
              ok = ((org.hl7.fhir.validation.instance.InstanceValidator) parent).checkFixedValue(valContext.getFrame(), errors, path, fixed, ed.getFixed(), base.getVersionedUrl(), "fixed", element, false, context.formatMessage(I18nConstants.SD_ELEMENT_REASON_DERIVED, base.getVersionedUrl())) && ok;

            } else {
              ok = false;
            }
          }
        } else {
          // the base has a pattern: this element can repeat it, add to it, or have a fixed value that contains it 
          String vname = element.hasChild("pattern", false) ? "pattern" : "fixed";
          Element value = element.getNamedChild(vname, false);
          if (value != null) {
            NodeStack fn = stack.push(value, 0, null, null);  
            if (rule(valContext.getFrame(), errors, "2024-03-26", IssueType.INVALID, fn, value.fhirType().equals(ed.getPattern().fhirType()), I18nConstants.SD_ELEMENT_PATTERN_WRONG_TYPE, ed.getPattern().fhirType(), value.fhirType())) {
              ok = ((org.hl7.fhir.validation.instance.InstanceValidator) parent).checkFixedValue(valContext.getFrame(), errors, path, value, ed.getPattern(), base.getVersionedUrl(), vname, element, true, context.formatMessage(I18nConstants.SD_ELEMENT_REASON_DERIVED_PATTERN, base.getVersionedUrl())) && ok;
            } else {
              ok = false;
            }
          }
        }
      }
    }
    for (Element type : types) {
      if (hasMustSupportExtension(type)) {
        typeMustSupport = true;
      }
      String tc = type.getChildValue("code");
      if (type.hasExtension(ExtensionDefinitions.EXT_FHIR_TYPE)) {
        Base tcv = type.getExtensionValue(ExtensionDefinitions.EXT_FHIR_TYPE);
        if (tcv != null) {
          tc = tcv.primitiveValue();
        }
      }
      if (Utilities.noString(tc) && type.hasChild("code", false)) {
        if (VersionUtilities.isR4Plus(context.getFHIRVersion())) {
          ok = rule(valContext.getFrame(), errors, "2023-03-16", IssueType.INVALID, stack.getLiteralPath(), false, I18nConstants.SD_NO_TYPE_CODE_ON_CODE, path, sd.getId()) && ok;
        }
      }
      if (!Utilities.noString(tc)) {
        typeCodes.add(tc);
        Set<String> tcharacteristics = new HashSet<>();
        StructureDefinition tsd = context.fetchTypeDefinition(tc);
        if (tsd != null) {
          checkTypeParameters(valContext.getFrame(), errors, stack, type, tc, tsd, path, sd);
          characteristicsValid = true;
          if (tsd.hasExtension(ExtensionDefinitions.EXT_TYPE_CHARACTERISTICS)) {        
            for (Extension ext : tsd.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_CHARACTERISTICS)) {
              tcharacteristics.add(ext.getValue().primitiveValue());
            }
          } else {
            // nothing specified, so infer from known types
            addCharacteristics(tcharacteristics, tc);
          }
          characteristics.addAll(tcharacteristics);
          typeCharacteristics.put(tc, tcharacteristics);
          if (type.hasChildren("targetProfile")) {
            ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), tcharacteristics.contains("has-target") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "targetProfile", tc) && ok;
          }
        }
        // check the stated profile - must be a constraint on the type 
        if (snapshot || sd != null) {
          ok = validateElementType(valContext.getFrame(), errors, type, stack.push(type, -1, null, null), sd, path, logical) && ok;
        }
      }
    }
    if (typeMustSupport) {
      if (snapshot) {
        warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), "true".equals(element.getChildValue("mustSupport")), I18nConstants.SD_NESTED_MUST_SUPPORT_SNAPSHOT, path);
      } else {
        hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), hasSnapshot || "true".equals(element.getChildValue("mustSupport")), I18nConstants.SD_NESTED_MUST_SUPPORT_DIFF, path);        
      }
    }
    // in a type slice, the constraints that only make sense for some types might have been inherited from the unsliced element
    // (older snapshot generators copied them into every type slice, including the implied ones). They only apply to the types
    // that can have them, so on a type slice they're only an error when the differential states them on the slice
    boolean typeSlice = snapshot && diffById != null && element.hasChild("sliceName", false) && path.endsWith("[x]");
    Element diffElement = typeSlice ? diffById.get(element.getNamedChildValue("id", false)) : null;
    if (element.hasChild("binding", false)) {
      boolean checkBinding = statedOnSlice(typeSlice, diffElement, "binding", false);
      if (!typeCodes.isEmpty() && characteristicsValid && checkBinding) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("can-bind") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "Binding", typeCodes) && ok;
      }
      Element binding = element.getNamedChild("binding", false);
      ok = validateBinding(valContext.getFrame(), errors, binding, stack.push(binding, -1, null, null), typeCodes, snapshot, path, experimental, sd, checkBinding) && ok;
    } else {
      // this is a good idea but there's plenty of cases where the rule isn't met; maybe one day it's worth investing the time to exclude these cases and bring this rule back
      //      String bt = boundType(typeCodes);
      //      hint(errors, UNKNOWN_DATE_TIME, IssueType.BUSINESSRULE, stack.getLiteralPath(), !snapshot || bt == null, I18nConstants.SD_ED_SHOULD_BIND, element.getNamedChildValue("path", false), bt);              
    }
    if (!typeCodes.isEmpty() && characteristicsValid) {
      if (element.hasChild("maxLength", false) && statedOnSlice(typeSlice, diffElement, "maxLength", false)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("has-length") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "MaxLength", typeCodes) && ok;      
      }
      if (element.hasExtension(ExtensionDefinitions.EXT_MIN_LENGTH) && statedOnSlice(typeSlice, diffElement, ExtensionDefinitions.EXT_MIN_LENGTH, true)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("has-length") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "MinLength Extension", typeCodes) && ok;      
      }
      if (element.hasChild("minValue", false) && statedOnSlice(typeSlice, diffElement, "minValue", false)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("has-range") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "MinValue", typeCodes) && ok;      
      }
      if (element.hasChild("maxValue", false) && statedOnSlice(typeSlice, diffElement, "maxValue", false)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("has-range") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "MaxValue", typeCodes) && ok;      
      }
      if (element.hasExtension(ExtensionDefinitions.EXT_MAX_DECIMALS) && statedOnSlice(typeSlice, diffElement, ExtensionDefinitions.EXT_MAX_DECIMALS, true)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("is-continuous") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "Max Decimal Places Extension", typeCodes) && ok;      
      }
      if (element.hasExtension(ExtensionDefinitions.EXT_MAX_SIZE) && statedOnSlice(typeSlice, diffElement, ExtensionDefinitions.EXT_MAX_SIZE, true)) {
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), characteristics.contains("has-size") , I18nConstants.SD_ILLEGAL_CHARACTERISTICS, "Max Size", typeCodes) && ok;      
      }
    }
    if (snapshot && element.hasChild("slicing", false) && isTypeSlicing(element.getNamedChild("slicing", false)) && typeCharacteristics.size() > 1) {
      // the constraints on a type slicer apply to all its slices, but the ones that only make sense for some types don't do anything for the others.
      // Like the slices, only what the differential states is reported: a constraint inherited from the base (e.g. the binding on a
      // choice element in a core resource) isn't something this profile did (#2699)
      Element slicerDiff = diffById == null || diffById.isEmpty() ? null : diffById.get(element.getNamedChildValue("id", false));
      boolean anyDiff = diffById != null && !diffById.isEmpty();
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasChild("binding", false) && statedOnSlicer(anyDiff, slicerDiff, "binding", false), "can-bind", "Binding");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasChild("maxLength", false) && statedOnSlicer(anyDiff, slicerDiff, "maxLength", false), "has-length", "MaxLength");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasExtension(ExtensionDefinitions.EXT_MIN_LENGTH) && statedOnSlicer(anyDiff, slicerDiff, ExtensionDefinitions.EXT_MIN_LENGTH, true), "has-length", "MinLength Extension");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasChild("minValue", false) && statedOnSlicer(anyDiff, slicerDiff, "minValue", false), "has-range", "MinValue");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasChild("maxValue", false) && statedOnSlicer(anyDiff, slicerDiff, "maxValue", false), "has-range", "MaxValue");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasExtension(ExtensionDefinitions.EXT_MAX_DECIMALS) && statedOnSlicer(anyDiff, slicerDiff, ExtensionDefinitions.EXT_MAX_DECIMALS, true), "is-continuous", "Max Decimal Places Extension");
      checkTypeSlicerConstraint(valContext.getFrame(), errors, stack, path, typeCharacteristics, element.hasExtension(ExtensionDefinitions.EXT_MAX_SIZE) && statedOnSlicer(anyDiff, slicerDiff, ExtensionDefinitions.EXT_MAX_SIZE, true), "has-size", "Max Size");
    }
    // in a snapshot, we validate that fixedValue, pattern, and defaultValue, if present, are all of the right type
    if (snapshot && (element.getIdBase() != null) && (element.getIdBase().contains("."))) {
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), !typeCodes.isEmpty() || element.hasChild("contentReference", false), I18nConstants.SD_NO_TYPES_OR_CONTENTREF, element.getIdBase())) {     
        // if we see fixed[x] or pattern[x] applied to a repeating element, we'll give the user a hint
        boolean repeating = !Utilities.existsInList(element.getChildValue("max"), "0", "1");

        Element v = element.getNamedChild("defaultValue", false);
        if (v != null) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), typeCodes.contains(v.fhirType()), I18nConstants.SD_VALUE_TYPE_IILEGAL, element.getIdBase(), "defaultValue", v.fhirType(), typeCodes) && ok;
        }
        v = element.getNamedChild("fixed", false);
        if (v != null) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), typeCodes.contains(v.fhirType()), I18nConstants.SD_VALUE_TYPE_IILEGAL, element.getIdBase(), "fixed", v.fhirType(), typeCodes) && ok;
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), !repeating, I18nConstants.SD_VALUE_TYPE_REPEAT_HINT, element.getIdBase(), "fixed");
          if (context.isPrimitiveType(v.fhirType())) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), !repeating, I18nConstants.SD_VALUE_TYPE_REPEAT_WARNING_DOTNET, element.getIdBase(), "fixed");
          } else {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), false, I18nConstants.SD_VALUE_COMPLEX_FIXED, v.fhirType());            
          }
        }
        v = element.getNamedChild("pattern", false);
        if (v != null) {
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), typeCodes.contains(v.fhirType()), I18nConstants.SD_VALUE_TYPE_IILEGAL, element.getIdBase(), "pattern", v.fhirType(), typeCodes) && ok;
          hint(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), !repeating, I18nConstants.SD_VALUE_TYPE_REPEAT_HINT, element.getIdBase(), "pattern");
          if (context.isPrimitiveType(v.fhirType())) {
            warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.push(v, -1, null, null).getLiteralPath(), !repeating, I18nConstants.SD_VALUE_TYPE_REPEAT_WARNING_DOTNET, element.getIdBase(), "pattern");
          }
        }
      } else {
        ok = false;
      }
      // if we see fixed[x] or pattern[x] applied to a repeating element, we'll give the user a hint
    }
    if (element.hasExtension(ExtensionDefinitions.EXT_CONTENT_PROFILE) && checkContentReferenceProfileHere(element, snapshot, diffById)) {
      ok = validateContentReferenceProfile(valContext.getFrame(), errors, element, stack, sd, path) && ok;
    }
    List<Element> constraints = element.getChildrenByName("constraint");
    int cc = 0;
    for (Element invariant : constraints) {
      NodeStack istack = stack.push(invariant, cc, null, null);
      ok = validateElementDefinitionInvariant(valContext, errors, invariant, istack, invariantMap, elements, element, element.getNamedChildValue("path", false), rootPath, profileUrl, profileVersion, profileType, snapshot, base, sd) && ok;
      // the regexes in the expression: in the differential, or in the snapshot when there isn't one (so each is checked once). Unlike the
      // type checking, this needs no context, so it's done for a differential too
      if (!snapshot || diffById == null) {
        checkInvariantRegexes(valContext.getFrame(), errors, invariant, istack, profileUrl, profileVersion);
      }
      cc++;
    }    
    // the prohibitions on defaultValue[x], fixed[x], pattern[x], minValue[x] and maxValue[x] in the interpretation table are not enforced (FHIR-60569)
    if (snapshot) {
      if (constraint) {
        if (path.contains(".")) {
          // nothing
        } else {
          ok = prohibited(valContext.getFrame(), errors, stack, "constraint", element, "sliceName", "slicing", "requirements", "nameReference", "meaningWhenMissing", "example", "maxLength") && ok;
        }
      } else {
        if (path.contains(".")) {
          ok = required(valContext.getFrame(), errors, stack,  "specialization", element, "min", "max") && ok;
          ok = prohibited(valContext.getFrame(), errors, stack,  "specialization", element, "sliceName" /* allowed in element on .extension "slicing", */) && ok; // "maxLength" - was prohibited, but it's used like this in the core spec.
        } else {
          ok = prohibited(valContext.getFrame(), errors, stack,  "specialization", element, "sliceName", "slicing", "requirements", "nameReference", "example"/*, "maxLength"*/) && ok;
        }      
      }
    }
    return ok;
  }


  /**
   * Check for value ranges and slice cardinalities that no instance can meet. The rules on a slicer apply to all its
   * slices, but they are not repeated in the slices, so an element in a slice is checked together with the matching
   * elements on the slicer(s)
   */
  private boolean checkPossibleValues(ValidationFrame frame, List<ValidationMessage> errors, StructureDefinition sd, NodeStack stack) {
    boolean ok = true;
    Map<String, ElementDefinition> byId = new HashMap<>();
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (ed.hasId()) {
        byId.put(ed.getId(), ed);
      }
    }
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (!ed.hasId()) {
        continue;
      }
      // value range: the highest minimum and the lowest maximum across the element and its slicer equivalents
      List<ElementDefinition> rules = new ArrayList<>();
      rules.add(ed);
      for (String id : slicerEquivalents(ed.getId())) {
        if (byId.containsKey(id)) {
          rules.add(byId.get(id));
        }
      }
      ElementDefinition lower = null;
      ElementDefinition upper = null;
      for (ElementDefinition r : rules) {
        if (r.hasMinValue() && (lower == null || isGreater(r.getMinValue(), lower.getMinValue()))) {
          lower = r;
        }
        if (r.hasMaxValue() && (upper == null || isGreater(upper.getMaxValue(), r.getMaxValue()))) {
          upper = r;
        }
      }
      if (lower != null && upper != null) {
        ok = rule(frame, errors, "2026-09-29", IssueType.BUSINESSRULE, stack, !isGreater(lower.getMinValue(), upper.getMaxValue()), I18nConstants.SD_VALUE_RANGE_EMPTY,
          ed.getId(), lower.getMinValue().primitiveValue(), lower.getId(), upper.getMaxValue().primitiveValue(), upper.getId()) && ok;
      }
      // cardinality: the highest min and the lowest max across the element and its slicer equivalents. The cardinality
      // of a slice itself is about that slice, and the cardinality of the slicer is about all the slices together (see
      // below), so for a slice, only its own cardinality counts
      ElementDefinition minFrom = ed;
      ElementDefinition maxFrom = ed;
      if (!tail(ed.getId()).contains(":")) {
        for (ElementDefinition r : rules) {
          if (r.hasMin() && r.getMin() > minFrom.getMin()) {
            minFrom = r;
          }
          if (r.hasMax() && !"*".equals(r.getMax()) && ("*".equals(maxFrom.getMax()) || !maxFrom.hasMax() || r.getMaxAsInt() < maxFrom.getMaxAsInt())) {
            maxFrom = r;
          }
        }
      }
      if (minFrom.hasMin() && maxFrom.hasMax() && !"*".equals(maxFrom.getMax()) && !sliceExceedsSlicer(ed, byId)) {
        ok = rule(frame, errors, "2026-09-29", IssueType.BUSINESSRULE, stack, minFrom.getMin() <= maxFrom.getMaxAsInt(), I18nConstants.SD_CARDINALITY_EMPTY,
          ed.getId(), minFrom.getMin(), minFrom.getId(), maxFrom.getMax(), maxFrom.getId()) && ok;
      }
      // slice cardinality: the slices together must fit within the slicer, and the reslices of a slice (phone/work, phone/home)
      // within the slice that they reslice (phone), whether or not it has a slicing of its own
      boolean slice = tail(ed.getId()).contains(":");
      if ((ed.hasSlicing() || slice) && !"*".equals(ed.getMax()) && ed.hasMax()) {
        int total = 0;
        String prefix = ed.getId() + (slice ? "/" : ":");
        for (ElementDefinition t : sd.getSnapshot().getElementList()) {
          if (t.hasId() && t.getId().startsWith(prefix) && !t.getId().substring(prefix.length()).contains(".") && !t.getId().substring(prefix.length()).contains("/")) {
            total = total + t.getMin();
          }
        }
        ok = rule(frame, errors, "2026-09-29", IssueType.BUSINESSRULE, stack, total <= ed.getMaxAsInt(), I18nConstants.SD_SLICE_MIN_EXCEEDS_SLICER_MAX, ed.getId(), total, ed.getMax()) && ok;
      }
    }
    return ok;
  }

  private static final String DEFAULT_SLICE_NAME = org.hl7.fhir.validation.instance.InstanceValidator.DEFAULT_SLICE_NAME;
  private static final String SLICE_RULE_DATE = "2026-12-30";

  /** what the checks on the slices in a snapshot work with */
  private static class SliceChecks {
    private ValidationFrame frame;
    private List<ValidationMessage> errors;
    private StructureDefinition sd;
    private NodeStack stack; // for the list of elements (the snapshot, or the differential) that the messages are located in
    private Map<String, Element> elements = new HashMap<>(); // the elements in that list that have ids, by id
    private Map<String, Integer> indexes = new HashMap<>(); // and where they are in it
    private Set<String> diffIds; // the ids of the elements in the differential. null: it has no ids, and there's nothing to go by
    private Set<String> badSlicings; // the ids of the elements with a slicing that has a discriminator path that is already reported
  }

  /**
   * Check the slices in the snapshot for what the snapshot generator doesn't look at, and that would otherwise only be found
   * when content is validated - if it's found at all:
   * 
   * - a default slice (@default) is for the content that is in none of the other slices of a closed slicing. Anywhere else,
   *   it is ignored when content is validated. It has no values for the discriminators, and it isn't resliced
   * - a slice needs a value for a discriminator that it can be matched by, and two slices can't have the same values 
   * - when the slicing is closed, the slices have to allow as many repetitions as the slicer requires
   * - a slicing that is openAtEnd has to be ordered
   * 
   * The reslices of a slice (phone/work and phone/home, of phone) are checked the way that they are matched: by the slicing 
   * of the slice that they reslice if it has one, and by the slicing of the slicer if it doesn't.
   * 
   * The snapshot has everything that the profile inherits, and a problem in that is for the profile that it comes from: the 
   * author of this one can't fix it. So a slice is only reported if the differential has something for it, or for what is in it
   */
  private boolean checkSlicing(ValidationFrame frame, List<ValidationMessage> errors, StructureDefinition sd, NodeStack stack, Set<String> badSlicings) {
    SliceChecks c = new SliceChecks();
    c.frame = frame;
    c.errors = errors;
    c.sd = sd;
    c.stack = stack;
    c.badSlicings = badSlicings;
    int index = 0;
    for (Element e : stack.getElement().getChildrenByName("element")) {
      String id = e.getNamedChildValue("id", false);
      if (id != null && !c.elements.containsKey(id)) {
        c.elements.put(id, e);
        c.indexes.put(id, index);
      }
      index++;
    }
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      if (ed.hasId()) {
        if (c.diffIds == null) {
          c.diffIds = new HashSet<>();
        }
        c.diffIds.add(ed.getId());
      }
    }

    boolean ok = true;
    List<ElementDefinition> list = sd.getSnapshot().getElementList();
    for (int i = 0; i < list.size(); i++) {
      ElementDefinition slicer = list.get(i);
      if (!slicer.hasSlicing() || !slicer.hasPath() || !inDifferential(c, slicer)) {
        continue;
      }
      // openAtEnd requires that the slices are ordered. This is checked in the snapshot, since a differential can say one of the two 
      // and inherit the other 
      if (slicer.getSlicing().getRules() == ElementDefinition.SlicingRules.OPENATEND) {
        ok = sliceRule(c, slicer, slicer.getSlicing().getOrdered(), I18nConstants.SD_SLICING_OPENATEND_NOT_ORDERED, describe(slicer)) && ok;
      }
      if (slicer.hasSliceName()) {
        continue;
      }
      List<ElementDefinition> slices = slicesOf(list, i);
      if (slices.isEmpty()) {
        continue;
      }
      checkSliceNameCase(c, slicer, slices);
      ok = checkDefaultSlice(c, slicer, slices) && ok;
      ok = checkSliceGroup(c, slicer, slicer, slices, resliceGroup(slices, null)) && ok;
      for (ElementDefinition slice : slices) {
        List<ElementDefinition> reslices = resliceGroup(slices, slice.getSliceName());
        if (!reslices.isEmpty() && !DEFAULT_SLICE_NAME.equals(slice.getSliceName())) {
          // matched as the instance validator matches them: by the slicing of the slice, with its reslices, if it has a slicing
          if (slice.hasSlicing()) {
            ok = checkSliceGroup(c, slice, slice, allReslices(slices, slice.getSliceName()), reslices) && ok;
            ok = checkReslicesInSlice(c, slicer, slice, reslices) && ok;
          } else {
            ok = checkSliceGroup(c, slice, slicer, slices, reslices) && ok;
          }
        }
      }
    }
    return ok;
  }

  /** true if the differential has an element for this one, or for anything in it (including its slices) */
  private boolean inDifferential(SliceChecks c, ElementDefinition ed) {
    if (c.diffIds == null || !ed.hasId()) {
      return true;
    }
    String id = ed.getId();
    for (String d : c.diffIds) {
      if (d.startsWith(id) && (d.length() == id.length() || d.charAt(id.length()) == '.' || d.charAt(id.length()) == ':' || d.charAt(id.length()) == '/')) {
        return true;
      }
    }
    return false;
  }

  /** true if the differential has an element for this one itself */
  private boolean statedInDifferential(SliceChecks c, ElementDefinition ed) {
    return c.diffIds == null || !ed.hasId() || c.diffIds.contains(ed.getId());
  }

  // the messages are located at the element they are about, if it is in the list of elements that is being reported on 
  private boolean sliceRule(SliceChecks c, ElementDefinition at, boolean pass, String msg, Object... args) {
    Element e = at.hasId() ? c.elements.get(at.getId()) : null;
    if (e == null) {
      return rule(c.frame, c.errors, SLICE_RULE_DATE, IssueType.BUSINESSRULE, c.stack, pass, msg, args);
    }
    return rule(c.frame, c.errors, SLICE_RULE_DATE, IssueType.BUSINESSRULE, e.line(), e.col(), c.stack.getLiteralPath() + ".element[" + c.indexes.get(at.getId()) + "]", pass, msg, args);
  }

  private void sliceWarning(SliceChecks c, ElementDefinition at, IssueType type, String msg, Object... args) {
    Element e = at.hasId() ? c.elements.get(at.getId()) : null;
    if (e == null) {
      warning(c.frame, c.errors, SLICE_RULE_DATE, type, c.stack, false, msg, args);
    } else {
      warning(c.frame, c.errors, SLICE_RULE_DATE, type, e.line(), e.col(), c.stack.getLiteralPath() + ".element[" + c.indexes.get(at.getId()) + "]", false, msg, args);
    }
  }

  private void sliceHint(SliceChecks c, ElementDefinition at, boolean pass, String msg, Object... args) {
    Element e = at.hasId() ? c.elements.get(at.getId()) : null;
    if (e == null) {
      hint(c.frame, c.errors, SLICE_RULE_DATE, IssueType.BUSINESSRULE, c.stack, pass, msg, args);
    } else {
      hint(c.frame, c.errors, SLICE_RULE_DATE, IssueType.BUSINESSRULE, e.line(), e.col(), c.stack.getLiteralPath() + ".element[" + c.indexes.get(at.getId()) + "]", pass, msg, args);
    }
  }

  /** the slices of the slicer at index, at any depth of reslicing: the elements with the same path, in the same parent */
  private List<ElementDefinition> slicesOf(List<ElementDefinition> list, int index) {
    List<ElementDefinition> res = new ArrayList<>();
    String path = list.get(index).getPath();
    for (int i = index + 1; i < list.size(); i++) {
      ElementDefinition t = list.get(i);
      if (!t.hasPath() || !(t.getPath().equals(path) || t.getPath().startsWith(path + "."))) {
        break;
      }
      if (t.getPath().equals(path)) {
        if (!t.hasSliceName()) {
          break; 
        }
        res.add(t);
      }
    }
    return res;
  }

  /** the slices that are the reslices of the named slice (not the reslices of those). No name: the slices that are not reslices */
  private List<ElementDefinition> resliceGroup(List<ElementDefinition> slices, String name) {
    List<ElementDefinition> res = new ArrayList<>();
    for (ElementDefinition t : slices) {
      String n = t.getSliceName();
      String parent = n.contains("/") ? n.substring(0, n.lastIndexOf("/")) : null;
      if (name == null ? parent == null : name.equals(parent)) {
        res.add(t);
      }
    }
    return res;
  }

  /** the reslices of the named slice, at any depth (see InstanceValidator.reslicesOf) */
  private List<ElementDefinition> allReslices(List<ElementDefinition> slices, String name) {
    List<ElementDefinition> res = new ArrayList<>();
    for (ElementDefinition t : slices) {
      if (t.getSliceName().startsWith(name + "/")) {
        res.add(t);
      }
    }
    return res;
  }

  /**
   * Slice names are case sensitive, so two slices whose names differ only by case are different slices. That's easy
   * for people to get wrong, and the names (and the element ids made from them) can't be told apart by anything that
   * matches them without regard to case, so it gets a warning. (The same name twice is an error in the snapshot)
   */
  private void checkSliceNameCase(SliceChecks c, ElementDefinition slicer, List<ElementDefinition> slices) {
    boolean all = statedInDifferential(c, slicer);
    Map<String, ElementDefinition> names = new HashMap<>();
    for (ElementDefinition slice : slices) {
      ElementDefinition other = names.putIfAbsent(slice.getSliceName().toLowerCase(Locale.ROOT), slice);
      if (other != null && !other.getSliceName().equals(slice.getSliceName()) && (all || inDifferential(c, slice) || inDifferential(c, other))) {
        sliceWarning(c, slice, IssueType.BUSINESSRULE, I18nConstants.SD_SLICE_NAMES_DIFFER_BY_CASE, describe(other), describe(slice));
      }
    }
  }

  private boolean checkDefaultSlice(SliceChecks c, ElementDefinition slicer, List<ElementDefinition> slices) {
    boolean ok = true;
    for (ElementDefinition slice : slices) {
      String name = slice.getSliceName();
      if (!statedInDifferential(c, slicer) && !inDifferential(c, slice)) {
        continue;
      }
      if (name.startsWith(DEFAULT_SLICE_NAME + "/")) {
        ok = sliceRule(c, slice, false, I18nConstants.SD_SLICE_DEFAULT_RESLICED, sliceId(slicer, DEFAULT_SLICE_NAME)) && ok;
      } else if (name.equals(DEFAULT_SLICE_NAME)) {
        ok = sliceRule(c, slice, !slice.hasSlicing(), I18nConstants.SD_SLICE_DEFAULT_RESLICED, describe(slice)) && ok;
        if (isTypeSlicing(slicer.getSlicing())) {
          ok = sliceRule(c, slice, false, I18nConstants.SD_SLICE_DEFAULT_TYPE_SLICING, describe(slice), describe(slicer)) && ok;
        } else {
          ok = sliceRule(c, slice, slicer.getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED, I18nConstants.SD_SLICE_DEFAULT_NOT_CLOSED, 
              describe(slice), describe(slicer), slicer.getSlicing().hasRules() ? slicer.getSlicing().getRules().toCode() : "none") && ok;
          // a fixed value or a pattern for a discriminator, other than one that the slicer has for all its slices. A binding or a type
          // on the element is not a value: the default slice has those whether it states anything or not (the system of a ContactPoint)
          for (ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent discriminator : slicer.getSlicing().getDiscriminatorList()) {
            if (discriminator.getType() == ElementDefinition.DiscriminatorType.VALUE || discriminator.getType() == ElementDefinition.DiscriminatorType.PATTERN) {
              DataType own = discriminatorValue(c, slice, discriminator);
              DataType all = own == null ? null : discriminatorValue(c, slicer, discriminator);
              ok = sliceRule(c, slice, own == null || (all != null && Base.compareDeep(own, all, false)), I18nConstants.SD_SLICE_DEFAULT_HAS_DISCRIMINATOR, 
                  describe(slice), describe(slicer), describeDiscriminators(slicer.getSlicing())) && ok;
            }
          }
        }
      }
    }
    return ok;
  }

  /**
   * A set of slices that are matched together: the slices of a slicer, or the reslices of a slice.
   * 
   * @param owner the slicer, or the slice that is resliced: the slices are its slices
   * @param slicer the element with the slicing that the slices are matched by: owner, unless owner is a slice with no slicing
   * @param slicerSlices the slices that the instance validator matches with (the slices of the slicer; for a slice with a slicing, its reslices)
   * @param slices the slices to check
   */
  private boolean checkSliceGroup(SliceChecks c, ElementDefinition owner, ElementDefinition slicer, List<ElementDefinition> slicerSlices, List<ElementDefinition> slices) {
    boolean ok = true;
    boolean all = statedInDifferential(c, owner) || statedInDifferential(c, slicer);
    ElementDefinition.ElementDefinitionSlicingComponent slicing = slicer.getSlicing();
    // closed: everything is in one of the slices, so they have to allow what is required. The default slice is one of them
    if (owner.hasSlicing() && owner.getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED && owner.getMin() > 0) {
      int total = 0;
      boolean limited = true;
      boolean report = all;
      for (ElementDefinition slice : slices) {
        report = report || inDifferential(c, slice);
        if (!slice.hasMax() || "*".equals(slice.getMax()) || !Utilities.isInteger(slice.getMax())) {
          limited = false;
        } else {
          total = total + slice.getMaxAsInt();
        }
      }
      if (limited && report) {
        ok = sliceRule(c, owner, total >= owner.getMin(), I18nConstants.SD_SLICE_CLOSED_MAX_BELOW_MIN, describe(owner), total, owner.getMin()) && ok;
      }
    }
    if (!slicing.hasDiscriminator()) {
      // content is matched to these slices by checking it against each of them (see InstanceValidator.conformsToSlice), and there are
      // no values for discriminators to look at here
      return ok; 
    }
    if (slicer.hasId() && c.badSlicings.contains(slicer.getId())) {
      return ok; // a discriminator that is not valid is reported for the slicing, and none of the slices can be matched by it 
    }
    Map<String, ElementDefinition> expressions = new HashMap<>();
    List<ElementDefinition> matched = new ArrayList<>();
    for (ElementDefinition slice : slices) {
      if (DEFAULT_SLICE_NAME.equals(slice.getSliceName()) || !typeProfilesKnown(slice)) {
        continue; // nothing is matched to the default slice. A profile that isn't known is reported for the type
      }
      boolean report = all || inDifferential(c, slice);
      String expression = null;
      try {
        expression = ((org.hl7.fhir.validation.instance.InstanceValidator) parent).sliceExpression(c.frame, slice.getPath(), slicer, slicerSlices, slice, c.sd, c.sd);
      } catch (FHIRException e) {
        if (report) {
          // this is what stops any content for the slicer from being validated at all (SLICING_CANNOT_BE_EVALUATED)
          ok = sliceRule(c, slice, false, I18nConstants.SD_SLICE_NOT_MATCHABLE, describe(slice), e.getMessage()) && ok;
        }
        continue;
      } catch (RuntimeException e) {
        if (report && e.getMessage() != null) {
          sliceWarning(c, slice, IssueType.EXCEPTION, I18nConstants.SD_SLICE_CHECK_FAILED, describe(slice), e.getMessage());
        } else if (report) {
          sliceWarning(c, slice, IssueType.EXCEPTION, I18nConstants.SD_SLICE_CHECK_FAILED_NO_DETAIL, describe(slice));
        }
        continue;
      }
      matched.add(slice);
      // a slice that is prohibited is not somewhere that content can be, and several of them can be prohibited the same way (the 
      // snapshot generator does that itself, for the type slices of the types that a profile no longer allows)
      if (expression != null && !"0".equals(slice.getMax())) {
        ElementDefinition other = expressions.putIfAbsent(expression, slice);
        if (other != null && (report || inDifferential(c, other))) {
          // anything in both of them is an error when it is validated (VALIDATION_VAL_PROFILE_MATCHMULTIPLE)
          if (owner != slicer) {
            ok = sliceRule(c, slice, false, I18nConstants.SD_RESLICE_SAME_DISCRIMINATOR, describe(other), describe(slice), describe(owner), describe(slicer), describeDiscriminators(slicing)) && ok;
          } else {
            ok = sliceRule(c, slice, false, I18nConstants.SD_SLICE_SAME_DISCRIMINATOR, describe(other), describe(slice), describeDiscriminators(slicing)) && ok;
          }
        }
      }
    }
    checkDecimalDiscriminators(c, all, slicing, matched);
    return ok;
  }

  /**
   * A decimal that a slice is matched by is matched as it is written: 2.5 is not 2.50. Two slices with the same number, 
   * written differently, are different slices, which may not be what was meant
   */
  private void checkDecimalDiscriminators(SliceChecks c, boolean all, ElementDefinition.ElementDefinitionSlicingComponent slicing, List<ElementDefinition> slices) {
    for (ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent discriminator : slicing.getDiscriminatorList()) {
      if (discriminator.getType() != ElementDefinition.DiscriminatorType.VALUE && discriminator.getType() != ElementDefinition.DiscriminatorType.PATTERN) {
        continue;
      }
      List<ElementDefinition> seen = new ArrayList<>();
      List<String> values = new ArrayList<>();
      for (ElementDefinition slice : slices) {
        DataType value = discriminatorValue(c, slice, discriminator);
        if (value == null) {
          continue;
        }
        if (!(value instanceof DecimalType) || !Utilities.isDecimal(value.primitiveValue(), true)) {
          break; // the slices all have the same type for the discriminator
        }
        java.math.BigDecimal d = new java.math.BigDecimal(value.primitiveValue());
        for (int i = 0; i < seen.size(); i++) {
          if (all || inDifferential(c, slice) || inDifferential(c, seen.get(i))) {
            sliceHint(c, slice, values.get(i).equals(value.primitiveValue()) || new java.math.BigDecimal(values.get(i)).compareTo(d) != 0, 
                I18nConstants.SD_SLICE_DECIMAL_PRECISION, describe(seen.get(i)), describe(slice), discriminator.getPath(), values.get(i), value.primitiveValue());
          }
        }
        seen.add(slice);
        values.add(value.primitiveValue());
      }
    }
  }

  /** the fixed value or the pattern that a slice has for a discriminator, if it has one */
  private DataType discriminatorValue(SliceChecks c, ElementDefinition slice, ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent discriminator) {
    try {
      for (ElementDefinition criteria : ((org.hl7.fhir.validation.instance.InstanceValidator) parent).discriminatorCriteria(c.frame, slice, discriminator, c.sd)) {
        if (criteria.hasFixed()) {
          return criteria.getFixed();
        }
        if (criteria.hasPattern()) {
          return criteria.getPattern();
        }
      }
    } catch (Exception e) {
      // it's reported when the slice is checked
    }
    return null;
  }

  /**
   * Content is in a reslice (phone/work) if it is in the slice that is resliced (phone), by the discriminators of the slicer, 
   * and then it's matched by the discriminators of that slice. So if a reslice has another value for a discriminator of the 
   * slicer than the slice it reslices has, nothing can be in it 
   */
  private boolean checkReslicesInSlice(SliceChecks c, ElementDefinition slicer, ElementDefinition slice, List<ElementDefinition> reslices) {
    boolean ok = true;
    for (ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent discriminator : slicer.getSlicing().getDiscriminatorList()) {
      if (discriminator.getType() != ElementDefinition.DiscriminatorType.VALUE && discriminator.getType() != ElementDefinition.DiscriminatorType.PATTERN) {
        continue;
      }
      DataType value = discriminatorValue(c, slice, discriminator);
      if (value == null) {
        continue;
      }
      for (ElementDefinition reslice : reslices) {
        if (!statedInDifferential(c, slice) && !inDifferential(c, reslice)) {
          continue;
        }
        DataType rvalue = discriminatorValue(c, reslice, discriminator);
        if (rvalue != null && value.isPrimitive() && rvalue.isPrimitive()) {
          ok = sliceRule(c, reslice, Utilities.stringsEqual(value.primitiveValue(), rvalue.primitiveValue()), I18nConstants.SD_RESLICE_CONTRADICTS, 
              describe(reslice), describe(slice), discriminator.getPath(), rvalue.primitiveValue(), value.primitiveValue()) && ok;
        }
      }
    }
    return ok;
  }

  private boolean typeProfilesKnown(ElementDefinition slice) {
    for (TypeRefComponent tr : slice.getTypeList()) {
      for (CanonicalType p : tr.getProfileList()) {
        if (context.fetchResource(StructureDefinition.class, p.getValue(), ExtensionUtilities.getVersionResolutionRules(p)) == null) {
          return false;
        }
      }
    }
    return true;
  }

  private String describe(ElementDefinition ed) {
    return ed.hasId() ? ed.getId() : ed.hasSliceName() ? sliceId(ed, ed.getSliceName()) : ed.getPath();
  }

  private String sliceId(ElementDefinition ed, String sliceName) {
    String id = ed.hasId() ? ed.getId() : ed.getPath();
    String t = tail(id);
    return (t.contains(":") ? id.substring(0, id.length() - t.length()) + t.substring(0, t.indexOf(":")) : id) + ":" + sliceName;
  }

  private String describeDiscriminators(ElementDefinition.ElementDefinitionSlicingComponent slicing) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
    for (ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent d : slicing.getDiscriminatorList()) {
      b.append((d.hasType() ? d.getType().toCode() : "?") + ":" + d.getPath());
    }
    return b.toString();
  }

  private boolean isTypeSlicing(ElementDefinition.ElementDefinitionSlicingComponent slicing) {
    for (ElementDefinition.ElementDefinitionSlicingDiscriminatorComponent d : slicing.getDiscriminatorList()) {
      if (d.getType() == ElementDefinition.DiscriminatorType.TYPE && "$this".equals(d.getPath())) {
        return true;
      }
    }
    return false;
  }

  /**
   * The id of an element in a differential is its path, with the name of the slice added to each name that is in a slice
   * (Patient.identifier:mrn.value). The snapshot generator goes by the ids to work out which slice a rule is for when the 
   * differential has no element for the slice itself, and it only does that where the id follows the path. Where it doesn't, 
   * nothing is said, and the rule is applied by the path and the position alone - which can be to the unsliced element
   */
  private boolean checkElementId(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element element, String path) {
    String id = element.getNamedChildValue("id", false);
    if (id == null) {
      return true;
    }
    boolean ok = true;
    List<String> idNames = splitNames(id);
    List<String> pathNames = splitNames(path);
    boolean matches = idNames.size() == pathNames.size();
    for (int i = 0; matches && i < idNames.size(); i++) {
      String n = idNames.get(i);
      if (n.contains(":")) {
        n = n.substring(0, n.indexOf(":"));
      }
      // the names have to be the same, as they do for the snapshot generator (SnapshotGenerationPreProcessor.impliedSliceElement):
      // a choice that is named for one of its types in one of them and not in the other (value[x] / valueQuantity) doesn't match
      matches = n.equals(pathNames.get(i));
    }
    if (!warning(frame, errors, "2026-12-30", IssueType.INVALID, stack, matches, I18nConstants.SD_ELEMENT_ID_PATH_MISMATCH, id, path)) {
      return ok;
    }
    String last = idNames.get(idNames.size() - 1);
    String idSlice = last.contains(":") ? last.substring(last.indexOf(":") + 1) : null;
    String sliceName = element.getNamedChildValue("sliceName", false);
    if (idSlice != null && sliceName != null) {
      ok = rule(frame, errors, "2026-12-30", IssueType.INVALID, stack, idSlice.equals(sliceName), I18nConstants.SD_ELEMENT_ID_SLICENAME_MISMATCH, id, idSlice, sliceName) && ok;
    } else if (idSlice != null) {
      warning(frame, errors, "2026-12-30", IssueType.INVALID, stack, false, I18nConstants.SD_ELEMENT_ID_NO_SLICENAME, id, idSlice);
    } else if (sliceName != null) {
      warning(frame, errors, "2026-12-30", IssueType.INVALID, stack, false, I18nConstants.SD_ELEMENT_SLICENAME_NOT_IN_ID, id, sliceName);
    }
    return ok;
  }

  /** the names in a path or an id, which are separated by dots */
  private List<String> splitNames(String s) {
    List<String> res = new ArrayList<>();
    int start = 0;
    int dot = s.indexOf('.');
    while (dot >= 0) {
      res.add(s.substring(start, dot));
      start = dot + 1;
      dot = s.indexOf('.', start);
    }
    res.add(s.substring(start));
    return res;
  }

  /**
   * A slice whose minimum is more than its slicer's maximum: the slicer check (SD_SLICE_MIN_EXCEEDS_SLICER_MAX) reports
   * that, so it isn't reported again for the slice (whose maximum is usually just the slicer's maximum anyway)
   */
  private boolean sliceExceedsSlicer(ElementDefinition ed, Map<String, ElementDefinition> byId) {
    String t = tail(ed.getId());
    if (!t.contains(":") || !ed.hasMin()) {
      return false;
    }
    String id = ed.getId();
    String slicerId = t.contains("/") ? id.substring(0, id.lastIndexOf("/")) : id.substring(0, id.lastIndexOf(":"));
    ElementDefinition slicer = byId.get(slicerId);
    return slicer != null && slicer.hasSlicing() && slicer.hasMax() && !"*".equals(slicer.getMax()) && ed.getMin() > slicer.getMaxAsInt();
  }

  private String tail(String id) {
    return id.contains(".") ? id.substring(id.lastIndexOf(".") + 1) : id;
  }

  private boolean isGreater(DataType v1, DataType v2) {
    Integer c = TypeProfileRootMerger.compareValues(v1, v2);
    return c != null && c > 0;
  }

  /**
   * the ids of the elements on the slicer(s) that correspond to this element in a slice (e.g. for
   * Observation.component:a.value[x], Observation.component.value[x])
   */
  private Set<String> slicerEquivalents(String id) {
    Set<String> res = new HashSet<>();
    if (id.contains(":")) {
      String[] parts = id.split("\\.");
      for (int i = 0; i < parts.length; i++) {
        if (parts[i].contains(":")) {
          String[] np = parts.clone();
          np[i] = np[i].substring(0, np[i].indexOf(":"));
          String nid = String.join(".", np);
          res.add(nid);
          res.addAll(slicerEquivalents(nid));
        }
      }
    }
    return res;
  }

  private boolean prohibited(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String mode, Element element, String... names) {
    boolean ok = true;
    for (String name : names) {
      List<Element> c = element.getChildren(name);
      ok = rule(frame, errors, "2025-03-01", IssueType.EXCEPTION, stack, c.isEmpty(), I18nConstants.SD_TABLE_PROHIBITED, name, element.getNamedChildValue("path"), mode) && ok; 
    }
    return ok;
  }

  private boolean required(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String mode, Element element, String... names) {
    boolean ok = true;
    for (String name : names) {
      List<Element> c = element.getChildren(name);
      ok = rule(frame, errors, "2025-03-01", IssueType.EXCEPTION, stack, !c.isEmpty(), I18nConstants.SD_TABLE_REQUIRED, name, element.getNamedChildValue("path"), mode) && ok; 
    }
    return ok;
  }

  private boolean canSlice(ElementDefinition ted) {
    return !("1".equals(ted.getMax())) || ted.getPath().contains("[x]");
  }

  private boolean checkTypeParameters(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element typeE, String tc, StructureDefinition tsd, String path, StructureDefinition sd) {
    boolean ok = true;
    if (tsd.hasExtension(ExtensionDefinitions.EXT_TYPE_PARAMETER)) {
      List<Element> extensions = typeE.getChildrenByName("extension");
      for (Extension ext : tsd.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_PARAMETER)) {
        String name = ext.getExtensionString("name");
        String type = ext.getExtensionString("type");
        StructureDefinition psd = context.fetchTypeDefinition(type);
        if (psd != null && name != null) {
          boolean found = false;
          for (Element e : extensions) {
            if (ExtensionDefinitions.EXT_TYPE_PARAMETER.equals(e.getNamedChildValue("url"))) {
              if (!e.hasExtension("name")) {
                rule(frame, errors, "2024-12-31", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.SD_TYPE_PARAMETER_UNKNOWN, tc, "no name");
              } else {
                String ename = e.getExtensionValue("name").primitiveValue();
                if (name.equals(ename)) {
                  found = true;
                  String etype = e.getExtensionValue("type").primitiveValue();
                  for (Extension ex : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_PARAMETER)) {
                    String tn = ex.getExtensionString("name");
                    if (tn != null && tn.equals(etype)) {
                      etype = ex.getExtensionString("type");
                      break;
                    }
                  }
                  StructureDefinition esd = context.fetchTypeDefinition(etype);
                  if (rule(frame, errors, "2024-05-29", IssueType.BUSINESSRULE, stack.getLiteralPath(), esd != null, I18nConstants.SD_TYPE_PARAMETER_UNKNOWN, tc, etype)) {
                    StructureDefinition t = esd;
                    Set<StructureDefinition> seen = newSeenSet();
                    while (t != null && t != psd) {
                      t = fetchBaseOnce(t, seen);
                    }
                    ok = rule(frame, errors, "2024-05-29", IssueType.BUSINESSRULE, stack.getLiteralPath(), t != null, I18nConstants.SD_TYPE_PARAMETER_INVALID_REF, tc, etype, tsd.getVersionedUrl(), name, type) && ok;
                    if (t != null) {
                      if (!sd.getAbstract() && esd.getAbstract()) {
                        warning(frame, errors, "2024-05-29", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.SD_TYPE_PARAMETER_ABSTRACT_WARNING, tc, etype, tsd.getVersionedUrl(), name, type);
                      }
                    }
                  } else {
                    ok = false;
                  }
                }              
              }
            }
          }
          ok = rule(frame, errors, "2024-05-29", IssueType.BUSINESSRULE, stack.getLiteralPath(), found, I18nConstants.SD_TYPE_PARAM_NOT_SPECIFIED, tc, tsd.getVersionedUrl(), name, path) && ok;
        }
      }
    }    
    return ok;
  }

  private ElementDefinition getDefinitionFromBase(StructureDefinition base, String id, String path) {
    ElementDefinition ed = null;
    if (id != null) {
      ed = base.getSnapshot().getElementById(id);
    }
    if (path != null) {
      ed = base.getSnapshot().getElementById(path);
    }
    return ed;
  }

  /**
   * contentReferenceProfile is checked once for each distinct value on an element: on the differential
   * element that states it, and on the snapshot element if it has a different or inherited value.
   */
  private boolean checkContentReferenceProfileHere(Element element, boolean snapshot, Map<String, Element> diffById) {
    if (!snapshot) {
      return true;
    }
    Element diff = diffById == null ? null : diffById.get(element.getNamedChildValue("id", false));
    Element diffExtension = diff == null ? null : diff.getExtension(ExtensionDefinitions.EXT_CONTENT_PROFILE);
    return diffExtension == null || !Objects.equals(diffExtension.getNamedChildValue("value", false),
        element.getExtension(ExtensionDefinitions.EXT_CONTENT_PROFILE).getNamedChildValue("value", false));
  }

  /**
   * The value is a canonical URL for a profile, followed by '#' and the id of an element in that profile.
   * A value without the canonical is not resolved against this profile: it is an error, as are a profile
   * or an element that cannot be found. The instance validator reports the same problems when it meets
   * the element in an instance, but they are problems of the profile and belong here, reported once.
   */
  private boolean validateContentReferenceProfile(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack, StructureDefinition sd, String path) {
    Element extension = element.getExtension(ExtensionDefinitions.EXT_CONTENT_PROFILE);
    NodeStack eStack = stack.push(extension, element.getChildrenByName("extension").indexOf(extension), null, null);
    Element value = extension.getNamedChild("value", false);
    String reference = value == null ? null : value.primitiveValue();
    String id = element.getNamedChildValue("id", false);
    if (id == null) {
      id = path;
    }
    int separator = reference == null ? -1 : reference.indexOf('#');
    if (separator <= 0 || separator == reference.length() - 1) {
      return rule(frame, errors, "2026-10-16", IssueType.INVALID, eStack, false, I18nConstants.CONTENT_REFERENCE_PROFILE_INVALID, reference, id, sd.getVersionedUrl());
    }
    String url = reference.substring(0, separator);
    StructureDefinition target;
    if (url.equals(sd.getUrl()) || url.equals(sd.getVersionedUrl())) {
      // the profile being validated is not necessarily in the context
      target = sd;
    } else {
      target = context.fetchResource(StructureDefinition.class, url, ElementModelUtilities.getVersionResolutionRules(value));
    }
    if (target == null) {
      return rule(frame, errors, "2026-10-16", IssueType.NOTFOUND, eStack, false, I18nConstants.CONTENT_REFERENCE_PROFILE_UNKNOWN_PROFILE, reference, id, sd.getVersionedUrl(), url);
    }
    if (!target.hasSnapshot()) {
      // nothing to look the element up in; a missing snapshot is reported elsewhere
      return true;
    }
    String eid = reference.substring(separator + 1);
    return rule(frame, errors, "2026-10-16", IssueType.NOTFOUND, eStack, target.getSnapshot().getElementById(eid) != null, I18nConstants.CONTENT_REFERENCE_PROFILE_UNKNOWN_ELEMENT, reference, id, sd.getVersionedUrl(), eid, target.getVersionedUrl());
  }

  /** the regexes in an invariant's expression (one this profile defines: one from elsewhere is checked where it comes from) */
  private void checkInvariantRegexes(ValidationFrame frame, List<ValidationMessage> errors, Element invariant, NodeStack stack, String profileUrl, String profileVersion) {
    String expression = invariant.getNamedChildValue("expression", false);
    String source = invariant.getNamedChildValue("source", false);
    if (Utilities.noString(expression) || !(Utilities.noString(source) || matchesCanonical(source, profileUrl, profileVersion))) {
      return;
    }
    ExpressionNode node;
    try {
      node = fpe.parse(frame.newFHIRPathFrame(fpe), expression);
    } catch (Exception e) {
      return; // an expression that doesn't parse is reported where it's checked
    }
    checkFHIRPathRegexes(frame, errors, stack, node);
  }

  private boolean validateElementDefinitionInvariant(ValidationContext valContext, List<ValidationMessage> errors, Element invariant, NodeStack stack, Map<String, SourcedInvariant> invariantMap, List<Element> elements, Element element, 
      String path, String rootPath, String profileUrl, String profileVersion, String profileType, boolean snapshot, StructureDefinition base, StructureDefinition sdThis) {
    boolean ok = true;
    String key = invariant.getNamedChildValue("key", false); 
    String expression = invariant.getNamedChildValue("expression", false);
    String source = invariant.getNamedChildValue("source", false);
    if (warning(valContext.getFrame(), errors, "2023-06-19", IssueType.INFORMATIONAL, stack, !Utilities.noString(key), I18nConstants.ED_INVARIANT_NO_KEY)) {
      if (hint(valContext.getFrame(), errors, "2023-06-19", IssueType.INFORMATIONAL, stack, !Utilities.noString(expression) || VersionUtilities.isR5Plus(context.getFHIRVersion()), I18nConstants.ED_INVARIANT_NO_EXPRESSION, key)) { // not for R5 - there's an invariant
        if (snapshot) {// we just don't have enough information to figure out the context in a differential
          if (!Utilities.noString(expression)) {
            if (invariantMap.containsKey(key)) {
              // it's legal - and common - for a list of elements to contain the same invariant more than once, but it's not valid if it's not always the same 
              ok = rule(valContext.getFrame(), errors, "2023-06-19", IssueType.INVALID, stack, expression.equals(invariantMap.get(key).getInv()) || "ele-1".equals(key), I18nConstants.ED_INVARIANT_EXPRESSION_CONFLICT, key, expression, invariantMap.get(key).getInv());
            } else {
              invariantMap.put(key, new SourcedInvariant(profileUrl, path, expression));
            }
            if (Utilities.noString(source) || (source.equals(profileUrl))) { // no need to revalidate FHIRPath from elsewhere 
              try {
                // we have to figure out the context, and we might be in type slicing. 
                String exp = expression;
                Element te = element;
                TypeDetails types = getTypesForElement(elements, te, profileType, profileUrl);
                while (types.isEmpty() && te != null) {
                  Element oldte = te;
                  te = getParent(elements, te);
                  if (te != null) {
                    exp = tail(oldte, te)+".all("+exp+")";
                    types = getTypesForElement(elements, te, profileType, profileUrl);
                  }
                }
                if (types.isEmpty()) {
                  // we got to the root before finding anything typed
                  types.addType(elements.get(0).getNamedChildValue("path", false));
                }
        
                List<IssueMessage> warnings = new ArrayList<>();
                FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = valContext.getFHIRPathFrame(fpe);
                ExpressionNode node = fpe.parse(fpFrame, exp);
                if (Utilities.existsInList(rootPath, context.getResourceNames())) {
                  fpe.checkOnTypes(valContext, fpFrame, "Resource", rootPath, types, node, warnings);
                } else {
                  StructureDefinition sd = context.fetchTypeDefinition(rootPath);
                  if (sd != null && sd.getKind() == StructureDefinitionKind.RESOURCE) {
                    fpe.checkOnTypes(valContext, fpFrame, "Resource", rootPath, types, node, warnings);
                  } else if (sd != null && sd.getKind() == StructureDefinitionKind.LOGICAL) {
                    String tn = ExtensionUtilities.readStringExtension(sd, ExtensionDefinitions.EXT_LOGICAL_CONTAINER);
                    fpe.checkOnTypes(valContext, fpFrame, "Resource", tn == null ? rootPath : tn, types, node, warnings);
                  } else {
                    fpe.checkOnTypes(valContext, fpFrame, "Resource", "DomainResource", types, node, warnings);
                  }
                }
                for (IssueMessage s : warnings) {
                  warning(valContext.getFrame(), errors, "2023-07-27", IssueType.BUSINESSRULE, stack, s.getId(), false, key+": "+s.getMessage());
                }
              } catch (Exception e) {
                if (valContext.getFrame().getSettings().isDebug()) {
                  e.printStackTrace();
                }
                String id = determineId(stack.getLiteralPath(), invariant);
                if (id == null) {
                  ok = rule(valContext.getFrame(), errors, "2023-06-19", IssueType.INVALID, stack, false, I18nConstants.ED_INVARIANT_EXPRESSION_ERROR, key, expression, e.getMessage()) && ok;
                } else {
                  ok = rule(valContext.getFrame(), errors, "2023-06-19", IssueType.INVALID, stack, false, I18nConstants.ED_INVARIANT_EXPRESSION_ERROR_WITH_ID, key, expression, e.getMessage(), id) && ok;
                }
              }         
            }        
          }
        } else {   
          // the source can name another profile, but only if this profile imposes that profile - and then the invariant really has to be the same one
          boolean imposed = source != null && !matchesCanonical(source, profileUrl, profileVersion) && isInImposeList(source, sdThis);
          if (rule(valContext.getFrame(), errors, "2023-07-27", IssueType.INVALID, stack, source == null || matchesCanonical(source, profileUrl, profileVersion) || imposed, I18nConstants.ED_INVARIANT_DIFF_NO_SOURCE, key, source, profileUrl)) {
            if (imposed) {
              ok = checkImposedInvariant(valContext.getFrame(), errors, stack, key, expression, source) && ok;
            }
            SourcedInvariant inv = findInvariantInBase(base, key);
            if (inv == null) {
              // not a key of what this is derived from. If another type or resource of the specification has the key
              // with another expression, the key is not unique: that matters for what is published, and is otherwise
              // something for the author to know
              SourcedInvariant other = findInvariantInOtherStructures(key);
              if (other != null && !other.getInv().equals(expression)) {
                if (valContext.getFrame().getSettings().isForPublication()) {
                  inv = other;
                } else {
                  warning(valContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, stack, false, I18nConstants.ED_INVARIANT_KEY_ALREADY_USED, key, other.getSd(), other.getInv());
                }
              }
            }
            if (rule(valContext.getFrame(), errors, "2023-07-27", IssueType.INVALID, stack, inv == null || inv.getInv().equals(expression), I18nConstants.ED_INVARIANT_KEY_ALREADY_USED, key, inv == null ? "??" : inv.getSd(), inv == null  ? "??" : inv.getInv())) {
              if (invariantMap.containsKey(key)) { 
                SourcedInvariant src = invariantMap.get(key);
                ok = rule(valContext.getFrame(), errors, "2023-07-27", IssueType.INVALID, stack, expression.equals(src.getInv()), I18nConstants.ED_INVARIANT_KEY_ALREADY_USED, key, src.getEd(), src.getInv()) && ok;
                
              } else {
                invariantMap.put(key, new SourcedInvariant(profileUrl, path, expression));
              }
            } else {
              ok = false;
            }
          } else {
            ok = false;
          }

        }
      }
    }
    return ok;
  }

  /**
   * Is source one of the profiles that sd imposes (structuredefinition-imposeProfile)? If it is, then an
   * invariant in sd is allowed to name it as the source of the invariant
   */
  private boolean isInImposeList(String source, StructureDefinition sd) {
    if (source == null || sd == null) {
      return false;
    }
    for (Extension ex : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_IMPOSE_PROFILE)) {
      if (ex.hasValueCanonicalType() && matchesImposedCanonical(source, ex.getValueCanonicalType().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  /**
   * The source and the imposed canonical may each carry a version, or not. They match if the URLs are the
   * same and they don't state different versions
   */
  private boolean matchesImposedCanonical(String source, String imposed) {
    if (imposed == null) {
      return false;
    }
    CanonicalPair src = CanonicalPair.of(source);
    CanonicalPair imp = CanonicalPair.of(imposed);
    if (!src.getUrl().equals(imp.getUrl())) {
      return false;
    }
    return !src.hasVersion() || !imp.hasVersion() || src.getVersion().equals(imp.getVersion());
  }

  /**
   * The invariant names an imposed profile as its source. That's legal, but the invariant it names really has
   * to be the invariant that's defined over there - otherwise the traceability the source provides is a lie
   */
  private boolean checkImposedInvariant(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String key, String expression, String source) {
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, source, VersionResolutionRules.defaultRule());
    if (sd == null) {
      warning(frame, errors, "2026-09-09", IssueType.NOTFOUND, stack, false, I18nConstants.ED_INVARIANT_IMPOSE_NOT_FOUND, key, source);
      return true;
    }
    ElementDefinitionConstraintComponent inv = findInvariantInImposedProfile(sd, key);
    if (inv == null) {
      return rule(frame, errors, "2026-09-09", IssueType.INVALID, stack, false, I18nConstants.ED_INVARIANT_IMPOSE_NOT_DEFINED, key, source);
    }
    if (Utilities.noString(expression) || !inv.hasExpression()) {
      return true; // nothing to compare
    }
    return rule(frame, errors, "2026-09-09", IssueType.INVALID, stack, expression.equals(inv.getExpression()), I18nConstants.ED_INVARIANT_IMPOSE_DIFFERENT, key, source, inv.getExpression(), expression);
  }

  private ElementDefinitionConstraintComponent findInvariantInImposedProfile(StructureDefinition sd, String key) {
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
        if (key.equals(inv.getKey())) {
          return inv;
        }
      }
    }
    for (ElementDefinition ed : sd.getDifferential().getElementList()) {
      for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
        if (key.equals(inv.getKey())) {
          return inv;
        }
      }
    }
    return null;
  }

  private boolean matchesCanonical(String source, String profileUrl, String profileVersion) {
    return source.equals(profileUrl) || (profileVersion != null && source.equals(profileUrl+"|"+profileVersion));
  }

  private boolean validateContextInvariant(ValidationContext valContext, List<ValidationMessage> errors, Element invariant, Element sd, NodeStack stack) {
    boolean ok = true;
    String expression = invariant.getValue();
    if (!Utilities.noString(expression)) {
      // we have to figure out the context, and we might be in type slicing. 
      String exp = expression;
      List<String> types = listTypeContexts(sd);
      if (types.size() == 0) {
        hint(valContext.getFrame(), errors, "2023-10-31", IssueType.INFORMATIONAL, stack, false, I18nConstants.UNABLE_TO_DETERMINE_TYPE_CONTEXT_INV, listContexts(sd));
      } else 
        try {
          List<IssueMessage> warnings = new ArrayList<>();
          FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = valContext.getFHIRPathFrame(fpe);
          ExpressionNode node = fpe.parse(fpFrame, exp);
          fpe.checkOnTypes(valContext, fpFrame, "Resource", "DomainResource", types, node, warnings);
          checkFHIRPathRegexes(valContext.getFrame(), errors, stack, node);
          for (IssueMessage s : warnings) {
            warning(valContext.getFrame(), errors, "2023-07-27", IssueType.BUSINESSRULE, stack, s.getId(), false, s.getMessage());
          }
        } catch (Exception e) {
          if (valContext.getFrame().getSettings().isDebug()) {
            e.printStackTrace();
          }
          ok = rule(valContext.getFrame(), errors, "2023-06-19", IssueType.INVALID, stack, false, I18nConstants.ED_CONTEXT_INVARIANT_EXPRESSION_ERROR, expression, e.getMessage()) && ok;
        }
    }        
    return ok;
  }

  private Object listContexts(Element sd) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (Element e : sd.getChildren("context")) {
      b.append(e.getNamedChildValue("type", false)+"="+e.getNamedChildValue("expression", false));
    }
    return b.toString();
  }

  private List<String> listTypeContexts(Element sd) {
    List<String> types = new ArrayList<>();
    for (Element e : sd.getChildren("context")) {
      switch (e.getNamedChildValue("type", false)) {
      case "fhirpath" :
        break;
      case "element" :
        types.add(e.getNamedChildValue("expression", false));
        break;
      case "extension" :
        // this isn't defined?
        types.add(e.getNamedChildValue("Extension", false));
        types.add(e.getNamedChildValue("Extension.value", false));
        break;
      default:
      }
    }
    return types;
  }

  private SourcedInvariant findInvariantInBase(StructureDefinition base, String key) {
    if (base != null) {
      for (ElementDefinition ed : base.getSnapshot().getElementList()) {
        for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
          if (key.equals(inv.getKey())) {
            return new SourcedInvariant(base.getVersionedUrl(), ed.getPath(), inv.getExpression());
          }
        }
      }
    }
    return null;
  }

  private SourcedInvariant findInvariantInOtherStructures(String key) {
    for (StructureDefinition sd : StructureDefinitionUtilities.allBaseStructures(context)) {
      for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
        for (ElementDefinitionConstraintComponent inv : ed.getConstraintList()) {
          if (key.equals(inv.getKey())) {
            return new SourcedInvariant(sd.getVersionedUrl(), ed.getPath(), inv.getExpression());
          }
        }
      }   
    }
    return null;
  }


  private boolean typesHaveInvariant(Map<String, String> invMap, String key, String expression) {
    if (invMap.containsKey(key)) {
      return !expression.equals(invMap.get(key));
    } else {
      return false;
    }
  }

  private String tail(Element te, Element newte) {
    String p = te.getNamedChildValue("path", false);
    String pn = newte.getNamedChildValue("path", false);
    return p.substring(pn.length()+1);
  }

  private Element getParent(List<Element> elements, Element te) {
    int i = elements.indexOf(te) - 1;
    String path = te.getNamedChildValue("path", false);
    while (i >= 0) {
      String p = elements.get(i).getNamedChildValue("path", false);
      if (path.startsWith(p+".")) {
        return elements.get(i);
      }
      i--;
    }
    return null;
  }

  private TypeDetails getTypesForElement(List<Element> elements, Element element, String profileType, String profileUrl) {
    TypeDetails types = new TypeDetails(CollectionStatus.SINGLETON);
    if (element.hasChild("path", false) && !element.getNamedChildValue("path", false).contains(".")) {
      String t = element.getNamedChildValue("path", false);
      if (profileType.equals(t)) {
        types.addType(profileType, profileUrl);
      } else if (profileType.endsWith("/"+t)) {
        types.addType(profileType, profileUrl);
      } else {
        throw new Error("Error: this should not happen: '"+t+"' vs '"+profileType+"'?");
      }      
    } else {
      for (Element tr : element.getChildrenByName("type")) {
        String t = tr.getNamedChildValue("code", false);
        if (t.startsWith("http://hl7.org/fhirpath")) {
          t = tr.getExtensionValue("http://hl7.org/fhir/StructureDefinition/structuredefinition-fhir-type").primitiveValue();
        }
        if (t != null) {
          if (isAbstractType(t) && hasChildren(element, elements) ) {
            if (!Utilities.isAbsoluteUrl(profileType)) {
              types.addType(profileUrl+ "#"+element.getNamedChildValue("path", false));
            } else {
              types.addType(profileType+"#"+element.getNamedChildValue("path", false));              
            }
          } else {
            types.addType(t);
          }
        }
      }
    }
    return types;
  }

  /**
   * true if any element after this one in the list (before the list leaves this element) is a descendant of it.
   * Slices of the element itself have the same path, so they're skipped over, and their children count
   */
  private boolean hasChildren(Element element, List<Element> elements) {
    String path = element.getNamedChildValue("path", false);
    for (int i = elements.indexOf(element) + 1; i > 0 && i < elements.size(); i++) {
      String p = elements.get(i).getNamedChildValue("path", false);
      if (p == null || !(p.equals(path) || p.startsWith(path+"."))) {
        return false;
      }
      if (!p.equals(path)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The children of an element are interpreted in light of the element's type. If the type is abstract (BackboneElement,
   * Element, Base etc), the children define a new anonymous type, so they can be anything. If the type is concrete,
   * the children are an anonymous profile on that type, so they can only be elements that the type already defines
   */
  private boolean checkChildIsDefinedByType(ValidationFrame frame, List<ValidationMessage> errors, List<Element> elements, Element element, NodeStack stack, String path) {
    Element parent = getParent(elements, element);
    String name = tail(path);
    if (parent == null || !path.equals(parent.getNamedChildValue("path", false)+"."+name)) {
      return true; // the parent isn't in the list (a gap in a differential), so there's no type to check against here
    }
    List<StructureDefinition> types = new ArrayList<>();
    for (Element type : parent.getChildrenByName("type")) {
      String tc = type.getChildValue("code");
      if (type.hasExtension(ExtensionDefinitions.EXT_FHIR_TYPE)) {
        Base tcv = type.getExtensionValue(ExtensionDefinitions.EXT_FHIR_TYPE);
        if (tcv != null) {
          tc = tcv.primitiveValue();
        }
      }
      if (Utilities.noString(tc)) {
        return true;
      }
      StructureDefinition tsd = context.fetchTypeDefinition(tc);
      if (tsd == null || tsd.getAbstract()) {
        return true; // unknown types are reported elsewhere; abstract types mean the children are an anonymous type
      }
      types.add(tsd);
    }
    List<String> missing = new ArrayList<>();
    for (StructureDefinition tsd : types) {
      Boolean defined = typeDefinesChild(tsd, name, 0);
      if (defined == null) {
        hint(frame, errors, "2026-10-07", IssueType.INFORMATIONAL, stack.getLiteralPath(), false, I18nConstants.SD_CHILD_TYPE_UNCHECKABLE, path, tsd.getVersionedUrl());
      } else if (!defined) {
        missing.add(tsd.getTypeName());
      }
    }
    return rule(frame, errors, "2026-10-07", IssueType.INVALID, stack.getLiteralPath(), missing.isEmpty(), I18nConstants.SD_CHILD_NOT_IN_TYPE, path, CommaSeparatedStringBuilder.join(", ", missing), parent.getNamedChildValue("path", false));
  }

  /**
   * true if the type defines an element with this name, false if it doesn't, null if that can't be determined
   */
  private Boolean typeDefinesChild(StructureDefinition tsd, String name, int depth) {
    if (depth > 20) {
      return null; // a circular chain of base definitions
    }
    List<ElementDefinition> list = tsd.hasSnapshot() ? tsd.getSnapshot().getElementList() : tsd.getDifferential().getElementList();
    if (!list.isEmpty()) {
      String root = list.get(0).getPath();
      if (root.contains(".")) {
        root = root.substring(0, root.indexOf("."));
      }
      for (ElementDefinition ed : list) {
        String p = ed.getPath();
        if (p.startsWith(root+".") && p.indexOf('.', root.length()+1) < 0) {
          String n = p.substring(root.length()+1);
          if (n.equals(name)) {
            return true;
          }
          // a type specific name for a choice element e.g. valueQuantity for value[x]
          if (n.endsWith("[x]")) {
            String stem = n.substring(0, n.length()-3);
            if (name.length() > stem.length() && name.startsWith(stem) && Character.isUpperCase(name.charAt(stem.length()))) {
              return true;
            }
          }
        }
      }
    }
    if (tsd.hasSnapshot()) {
      return false;
    }
    // no snapshot: the differential only has what is new or changed, so the element might be inherited from the base
    if (!tsd.hasBaseDefinition()) {
      return null;
    }
    StructureDefinition bsd = context.fetchResource(StructureDefinition.class, tsd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(tsd.getBaseDefinitionElement()));
    return bsd == null ? null : typeDefinesChild(bsd, name, depth+1);
  }

  private boolean isAbstractType(String t) {
    StructureDefinition sd = context.fetchTypeDefinition(t);
    return sd != null && sd.getAbstract();
  }

  /**
   * The root element of a structure describes the type (or the resource), not its use in some context, so
   * some properties of ElementDefinition make no sense on it. This is checked on the differential, since
   * that's what authors write (and snapshot generation drops most of these from a profile anyway)
   */
  private boolean validateRootElement(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack, String path, boolean logical, boolean constraint, boolean extension, StructureDefinition base) {
    boolean ok = true;
    // never possible: there's nothing before the root for a contentReference to point to, and whether
    // an element is allowed to appear can't depend on its own content
    ok = validateRootProhibited(frame, errors, element, stack, path, "contentReference") && ok;
    ok = validateRootProhibited(frame, errors, element, stack, path, "condition") && ok;
    if (!logical) {
      // these are about the meaning of an element in context, which a type doesn't have (except in a logical model).
      // meaningWhenMissing is allowed on an extension (what it means when the extension is absent), and in
      // a profile it's already reported by SD_ELEMENT_NOT_IN_CONSTRAINT
      if (!extension && !constraint) {
        ok = validateRootProhibited(frame, errors, element, stack, path, "meaningWhenMissing") && ok;
      }
      ok = validateRootProhibited(frame, errors, element, stack, path, "orderMeaning") && ok;
    }
    // isModifier, isModifierReason and isSummary can only be defined by a specialization; a profile
    // can't change them from the base. Extensions are the exception: a modifier extension says so on its root
    if (constraint && !extension && base != null && base.hasSnapshot() && !base.getSnapshot().getElementList().isEmpty()) {
      ElementDefinition baseRoot = base.getSnapshot().getElementList().get(0);
      ok = validateRootUnchanged(frame, errors, element, stack, path, "isModifier", baseRoot.hasIsModifierElement() ? baseRoot.getIsModifierElement().primitiveValue() : null, "false") && ok;
      ok = validateRootUnchanged(frame, errors, element, stack, path, "isModifierReason", baseRoot.hasIsModifierReasonElement() ? baseRoot.getIsModifierReasonElement().primitiveValue() : null, null) && ok;
      ok = validateRootUnchanged(frame, errors, element, stack, path, "isSummary", baseRoot.hasIsSummaryElement() ? baseRoot.getIsSummaryElement().primitiveValue() : null, "false") && ok;
    }
    return ok;
  }

  private boolean validateRootProhibited(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack, String path, String name) {
    return rule(frame, errors, "2026-09-25", IssueType.INVALID, stack.getLiteralPath(), !element.hasChild(name, false), I18nConstants.SD_ROOT_PROHIBITED, name, path);
  }

  /**
   * @param baseValue the value on the root of the base structure, or null if it has none
   * @param defaultValue what no value means (for the booleans, false - so isModifier = false in a profile is not a change)
   */
  private boolean validateRootUnchanged(ValidationFrame frame, List<ValidationMessage> errors, Element element, NodeStack stack, String path, String name, String baseValue, String defaultValue) {
    if (!element.hasChild(name, false)) {
      return true;
    }
    String value = element.getNamedChildValue(name, false);
    String effectiveBase = baseValue != null ? baseValue : defaultValue;
    return rule(frame, errors, "2026-09-25", IssueType.INVALID, stack.getLiteralPath(), value != null && value.equals(effectiveBase), I18nConstants.SD_ROOT_CHANGED, name, path, value, baseValue != null ? baseValue : "(none)");
  }

  private boolean meaningWhenMissingAllowed(Element element) {
    // allowed to use meaningWhenMissing on the root of an element to say what it means when the extension
    // is not present.
    String path = element.getNamedChildValue("path", false);
    return path != null && ("Extension".equals(path) || (path.endsWith(".extension")));
  }

  private boolean addCharacteristics(Set<String> set, String tc) {
    ProfileUtilities.addKnownTypeCharacteristics(set, tc);
    return true;
  }

  private boolean statedOnSlice(boolean typeSlice, Element diffElement, String name, boolean extension) {
    if (!typeSlice) {
      return true;
    }
    if (diffElement == null) {
      return false; // e.g. an implied type slice
    }
    return extension ? diffElement.hasExtension(name) : diffElement.hasChild(name, false);
  }

  /**
   * whether the differential states the constraint on a type slicer. When the structure has no differential at all,
   * there's no telling what's inherited, so it's taken as stated
   */
  private boolean statedOnSlicer(boolean anyDiff, Element slicerDiff, String name, boolean extension) {
    if (!anyDiff) {
      return true;
    }
    if (slicerDiff == null) {
      return false;
    }
    return extension ? slicerDiff.hasExtension(name) : slicerDiff.hasChild(name, false);
  }

  private boolean isTypeSlicing(Element slicing) {
    for (Element discriminator : slicing.getChildren("discriminator")) {
      if ("type".equals(discriminator.getNamedChildValue("type", false)) && "$this".equals(discriminator.getNamedChildValue("path", false))) {
        return true;
      }
    }
    return false;
  }

  private void checkTypeSlicerConstraint(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String path, Map<String, Set<String>> typeCharacteristics, boolean present, String characteristic, String name) {
    if (present) {
      List<String> without = new ArrayList<>();
      for (Map.Entry<String, Set<String>> e : typeCharacteristics.entrySet()) {
        if (!e.getValue().contains(characteristic)) {
          without.add(e.getKey());
        }
      }
      if (!without.isEmpty() && without.size() < typeCharacteristics.size()) {
        hint(frame, errors, "2026-09-30", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.SD_TYPE_SLICER_PARTIAL_CONSTRAINT, name, path, CommaSeparatedStringBuilder.join(", ", without));
      }
    }
  }

  private String boundType(Set<String> typeCodes) {
    for (String tc : typeCodes) {
      if (Utilities.existsInList(tc, "code", "Coding", "CodeableConcept", "Quantity", "CodeableReference")) {
        return tc;
      }
    }
    return null;
  }

  private String bindableType(Set<String> typeCodes) {
    String ret = boundType(typeCodes);
    if (ret != null) {
      return ret;
    }
    for (String tc : typeCodes) {
      if (Utilities.existsInList(tc, "string", "uri", "CodeableConcept", "Quantity", "CodeableReference")) {
        return tc;
      }
      Set<String> tchars = ProfileUtilities.getTypeCharacteristics(context, tc);
      if (tchars != null && tchars.contains("can-bind")) {
        return tc;
      }
      StructureDefinition sd = context.fetchTypeDefinition(tc);
      Set<StructureDefinition> seen = newSeenSet();
      while (sd != null) {
        if (sd.hasExtension(ExtensionDefinitions.EXT_BINDING_STYLE)) {
          return tc;          
        }
        for (Extension ext : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_CHARACTERISTICS)) {
          if ("can-bind".equals(ext.getValue().primitiveValue())) {
            return tc;
          }
        }
        if (Utilities.existsInList(sd.getType(), "string", "uri", "CodeableConcept", "Quantity", "CodeableReference")) {
          return tc;
        }
        sd = fetchBaseOnce(sd, seen);
      }
    }
    return null;
  }

  private boolean validateBinding(ValidationFrame frame, List<ValidationMessage> errors, Element binding, NodeStack stack, Set<String> typeCodes, boolean snapshot, String path, boolean experimental, StructureDefinition profile, boolean checkBindable) {
    boolean ok = true;
    if (checkBindable && bindableType(typeCodes) == null) {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !snapshot, I18nConstants.SD_ED_BIND_NO_BINDABLE, path, typeCodes.toString()) && ok;
    } 
    if (!snapshot) {
      Set<String> bindables = getListofBindableTypes(typeCodes);    
      hint(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), bindables.size() <= 1, I18nConstants.SD_ED_BIND_MULTIPLE_TYPES, path, typeCodes.toString());
    }

    if (binding.hasChild("valueSet", false)) {
      Element valueSet = binding.getNamedChild("valueSet", false);
      String ref = valueSet.hasPrimitiveValue() ? valueSet.primitiveValue() : valueSet.getNamedChildValue("reference", false);
      if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !snapshot || ref != null, I18nConstants.SD_ED_SHOULD_BIND_WITH_VS, path)) {
        Resource vs = isFragment(ref) ? findContained(profile, ref) : context.findTxResource(Resource.class, ref, ElementModelUtilities.getVersionResolutionRules(valueSet));

        // just because we can't resolve it directly doesn't mean that terminology server can't. Check with it
        // (but not for a contained value set: that's in the profile, or nowhere)

        if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs != null || (!isFragment(ref) && serverSupportsValueSet(ref)), I18nConstants.SD_ED_BIND_UNKNOWN_VS, path, ref)) {
          if (vs != null) {
            ok = rule(frame, errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !vs.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "ValueSet", vs.getSourcePackage() != null ? vs.getSourcePackage().getVID() : "??") && ok;
            if (rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs instanceof ValueSet, I18nConstants.SD_ED_BIND_NOT_VS, path, ref, vs.fhirType())) {
              ValueSet vsr = (ValueSet) vs;
              if (!"example".equals(binding.getNamedChildValue("strength"))) {
                warning(frame, errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), !vsr.getExperimental() || experimental, I18nConstants.SD_ED_EXPERIMENTAL_BINDING, path, ref);
              }
            } else {
              ok = false;
            }
          }
        }
        warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !"http://loinc.org/vs".equals(ref), I18nConstants.SD_ED_BIND_ALL_LOINC_CODES, ref);
        warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !"http://snomed.info/sct?fhir_vs".equals(ref), I18nConstants.SD_ED_BIND_ALLSCT_CODES, ref);
        warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !"http://hl7.org/fhir/ValueSet/cpt-all".equals(ref), I18nConstants.SD_ED_BIND_ALL_CPT_CODES, ref);
      }
    } 
    if (binding.hasChildren("additional")) {
      int i = 0;
      for (Element ab : binding.getChildren("additional")) {
         ok = validateAdditionalBinding(frame, errors, ab, stack.push(ab, i, null, null), snapshot, path, experimental, profile) && ok;
         i++;
      }
    }
    if (binding.hasExtension(ExtensionDefinitions.EXT_BINDING_ADDITIONAL)) {
      int i = 0;
      for (Element ab : binding.getChildren("extension")) {
        String url = ab.getNamedChildValue("url");
        if (ExtensionDefinitions.EXT_BINDING_ADDITIONAL.equals(url)) {
           ok = validateAdditionalBindingExtension(frame, errors, ab, stack.push(ab, i, null, null), snapshot, path, experimental, profile) && ok;
        }
        i++;
      }      
    }
    return ok;
  }
  
  /** whether the reference is to a resource contained in the resource that makes it (#id) */
  private boolean isFragment(String ref) {
    return ref != null && ref.startsWith("#");
  }

  /**
   * The resource contained in the profile that a fragment reference (#id) is to, if there is one: a contained
   * resource is in the resource that refers to it, and nowhere else - not in the context, nor on a terminology server
   */
  private Resource findContained(StructureDefinition profile, String ref) {
    if (profile != null) {
      for (Resource c : profile.getContainedList()) {
        if (ref.substring(1).equals(c.getIdBase())) {
          return c;
        }
      }
    }
    return null;
  }

  private boolean validateAdditionalBinding(ValidationFrame frame, List<ValidationMessage> errors, Element binding, NodeStack stack, boolean snapshot, String path, boolean experimental, StructureDefinition profile) {
    boolean ok = true;

    if (binding.hasChild("valueSet", false)) {
      Element valueSet = binding.getNamedChild("valueSet", false);
      String ref = valueSet.hasPrimitiveValue() ? valueSet.primitiveValue() : valueSet.getNamedChildValue("reference", false);
      if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !snapshot || ref != null, I18nConstants.SD_ED_SHOULD_BIND_WITH_VS, path)) {
        Resource vs = isFragment(ref) ? findContained(profile, ref) : context.fetchResource(Resource.class, ref, ElementModelUtilities.getVersionResolutionRules(valueSet));

        // just because we can't resolve it directly doesn't mean that terminology server can't. Check with it
        // (but not for a contained value set: that's in the profile, or nowhere)

        if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs != null || (!isFragment(ref) && serverSupportsValueSet(ref)), I18nConstants.SD_ED_BIND_UNKNOWN_VS, path, ref)) {
          if (vs != null) {
            ok = rule(frame, errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !vs.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "ValueSet", vs.getSourcePackage() != null ? vs.getSourcePackage().getVID() : "??") && ok;
            if (rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs instanceof ValueSet, I18nConstants.SD_ED_BIND_NOT_VS, path, ref, vs.fhirType())) {
              ValueSet vsr = (ValueSet) vs;
              warning(frame, errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), !vsr.getExperimental() || experimental, I18nConstants.SD_ED_EXPERIMENTAL_BINDING, path, ref);
            } else {
              ok = false;
            }
          }
        }
      }
    } 
    if (binding.hasChildren("usage")) {
      for (Element usage : binding.getChildren("usage")) {
        // warning(errors, "2024-09-20", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, "test");    
        // TODO
      }
    }
    return ok;
  }

  private boolean validateAdditionalBindingExtension(ValidationFrame frame, List<ValidationMessage> errors, Element binding, NodeStack stack, boolean snapshot, String path, boolean experimental, StructureDefinition profile) {
    boolean ok = true;

    if (binding.hasExtension("valueSet")) {
      Element valueSet = binding.getExtension("valueSet");
      Element vv = valueSet.getNamedChild("value");
      String ref = vv.hasPrimitiveValue() ? vv.primitiveValue() : vv.getNamedChildValue("reference", false);
      if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), !snapshot || ref != null, I18nConstants.SD_ED_SHOULD_BIND_WITH_VS, path)) {
        Resource vs = isFragment(ref) ? findContained(profile, ref) : context.fetchResource(Resource.class, ref, ElementModelUtilities.getVersionResolutionRules(vv));

        // just because we can't resolve it directly doesn't mean that terminology server can't. Check with it
        // (but not for a contained value set: that's in the profile, or nowhere)

        if (warning(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs != null || (!isFragment(ref) && serverSupportsValueSet(ref)), I18nConstants.SD_ED_BIND_UNKNOWN_VS, path, ref)) {
          if (vs != null) {
            if (rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), vs instanceof ValueSet, I18nConstants.SD_ED_BIND_NOT_VS, path, ref, vs.fhirType())) {              
              ValueSet vsr = (ValueSet) vs;
              warning(frame, errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), !vsr.getExperimental() || experimental, I18nConstants.SD_ED_EXPERIMENTAL_BINDING, path, ref);
            } else {
              ok = false;
            }
          }
        }
      }
    } 
    if (binding.hasExtension("usage")) {
      int i = 0;
      for (Element usage : binding.getChildren("extension")) {
        String url = usage.getNamedChildValue("url");
        if ("usage".equals(url)) {
          Element uv = usage.getNamedChild("value");  
          ok = validateAdditionalBindingUsage(frame, errors, uv, stack.push(uv, -1, null, null), path, profile) && ok;
        }
        i++;
      }      
    }
    return ok;
  }

  private boolean validateAdditionalBindingUsage(ValidationFrame frame, List<ValidationMessage> errors, Element usage, NodeStack stack, String path, StructureDefinition profile) {
    boolean ok = true;
    Element cc = usage.getNamedChild("code");
    if (cc != null) {
      String system = cc.getNamedChildValue("system");
      String code = cc.getNamedChildValue("code");
      if (system != null && system.equals(profile.getUrl())) {
        ElementDefinition ed = profile.getDifferential().getElementByPath(code);
        if (ed == null) {
          ed = profile.getSnapshot().getElementByPath(code);          
        }
        if (ed == null) {
          ok = false;
          rule(frame, errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.SD_ED_ADDITIONAL_BINDING_USAGE_INVALID_ELEMENT, system, code);
        } else {
          if (usage.hasChild("value")) {
            String t = usage.getNamedChild("value").fhirType();
            ok = rule(frame, errors, "2024-09-20", IssueType.BUSINESSRULE, stack.getLiteralPath(), "CodeableConcept".equals(t), I18nConstants.SD_ED_ADDITIONAL_BINDING_USAGE_INVALID_TYPE, t, "CodeableConcept") && ok;
          }
        }
      } else {
        hint(frame, errors, "2024-09-17", IssueType.BUSINESSRULE, stack.getLiteralPath(), false, I18nConstants.SD_ED_ADDITIONAL_BINDING_USAGE_UNKNOWN, system, code);
      }
    }
    return ok;
  }
  
  private Set<String> getListofBindableTypes(Set<String> types) {
    Set<String> res = new HashSet<>();
    for (String s : types) {
      if (Utilities.existsInList(s, "code", "string", "url", "uri", "Coding", "CodeableConcept", "Quantity", "CodeableReference")) {
        res.add(s);
      }
    }
    return res;
  }

  private boolean serverSupportsValueSet(String ref) {
    ValidationResult vr = context.validateCode(new ValidationOptions(FhirPublication.R5).withCheckValueSetOnly().withNoClient(), new Coding("http://loinc.org", "5792-7", null), new ValueSet().setUrl(ref));
    return vr.getErrorClass() == null || vr.getErrorClass() == TerminologyServiceErrorClass.UNKNOWN;
  }

  private boolean validateElementType(ValidationFrame frame, List<ValidationMessage> errors, Element type, NodeStack stack, StructureDefinition sd, String path, boolean logical) {
    boolean ok = true;
    String code = type.getNamedChildValue("code", false);
    if (code == null && path != null) {
      code = getTypeCodeFromSD(sd, path);
    } else {
      Set<String> types = getTypeCodesFromSD(sd, path);
      ok = rulePlural(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), types.isEmpty() || types.contains(code), types.size(), I18nConstants.SD_ED_TYPE_PROFILE_WRONG_TYPE, code, types.toString(), sd.getVersionedUrl());
    }
    if (code != null) {
      List<Element> profiles = type.getChildrenByName("profile");
      if (VersionUtilities.isR2Ver(context.getFHIRVersion()) || VersionUtilities.isR2BVer(context.getFHIRVersion()) ) {
        for (Element profile : profiles) {
          ok = validateProfileTypeOrTarget(frame, errors, profile, code, stack.push(profile, -1, null, null), path) && ok;
        }

      } else {
        for (Element profile : profiles) {
          ok = validateTypeProfile(frame, errors, profile, code, stack.push(profile, -1, null, null), path, sd) && ok;
        }
        profiles = type.getChildrenByName("targetProfile");
        for (Element profile : profiles) {
          if (isForThisVersion(profile)) {
            ok = validateTargetProfile(frame, errors, profile, code, stack.push(profile, -1, null, null), path, logical) && ok;
          } else {
            // e.g. Media, which only exists in R4/R4B: it can't be resolved in this version
            validateTargetProfileInOtherVersions(frame, errors, profile, stack.push(profile, -1, null, null));
          }
        }
      }
    }
    return ok;
  }

  private boolean validateProfileTypeOrTarget(ValidationFrame frame, List<ValidationMessage> errors, Element profile, String code, NodeStack stack, String path) {
    boolean ok = true;
    String p = profile.primitiveValue();
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, p, ElementModelUtilities.getVersionResolutionRules(profile));
    BooleanHolder errored = new BooleanHolder();
    if (code.equals("Reference")) {
      if (warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd != null, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p)) {
        ok = rule(frame, errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !sd.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "Structure", sd.getSourcePackage() != null ? sd.getSourcePackage().getVID() : "??") && ok;
        StructureDefinition t = determineBaseType(sd);
        if (t == null) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_NOTYPE, p) && ok;
        } else {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd.getKind() == StructureDefinitionKind.RESOURCE, I18nConstants.SD_ED_TYPE_PROFILE_WRONG, p, t, code, path) && ok;
        }
      }
    } else {
      if (sd == null ) {
        sd = getXverExt(frame, errors, stack.getLiteralPath(), profile, p, errored);
      }
      if (warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd != null, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p)) {
        ok = rule(frame, errors, "2025-07-15", IssueType.BUSINESSRULE, stack.getLiteralPath(), !sd.hasUserData(UserDataNames.RESOURCE_INTERNAL_USE_ONLY), I18nConstants.RESOURCE_INTERNAL_USE_ONLY, "Structure", sd.getSourcePackage() != null ? sd.getSourcePackage().getVID() : "??") && ok;
        StructureDefinition t = determineBaseType(sd);
        if (t == null) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_NOTYPE, p) && ok;
        } else {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), isInstanceOf(t, code), I18nConstants.SD_ED_TYPE_PROFILE_WRONG, p, t, code, path) && ok;
          if (t.getType().equals("Extension")) {
            boolean isModifierDefinition = checkIsModifierExtension(sd);
            boolean isModifierContext = path.endsWith(".modifierExtension");
            if (isModifierDefinition) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), isModifierContext, I18nConstants.SD_ED_TYPE_PROFILE_NOT_MODIFIER, p, t, code, path) && ok;            
            } else {
              ok =rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), !isModifierContext, I18nConstants.SD_ED_TYPE_PROFILE_IS_MODIFIER, p, t, code, path) && ok;
            }          
          }
        }
      }      
    }
    return ok;
  }

  private String getTypeCodeFromSD(StructureDefinition sd, String path) {
    ElementDefinition ed = null;
    for (ElementDefinition t : sd.getSnapshot().getElementList()) {
      if (t.hasPath() && t.getPath().equals(path)) {
        if (ed == null) {
          ed = t;
        } else {
          return null; // more than one match, we don't know which is which
        }
      }
    }
    return ed != null && ed.getTypeList().size() == 1 ? ed.getTypeFirstRep().getCode() : null;
  }

  private Set<String> getTypeCodesFromSD(StructureDefinition sd, String path) {
    Set<String> codes = new HashSet<>();
    for (ElementDefinition t : sd.getSnapshot().getElementList()) {
      if (t.hasPath() && t.getPath().equals(path)) {
        for (TypeRefComponent tr : t.getTypeList()) {
          codes.add(tr.getCode());
        }
      }
    }
    return codes;
  }

  private boolean validateTypeProfile(ValidationFrame frame, List<ValidationMessage> errors, Element profile, String code, NodeStack stack, String path, StructureDefinition source) {
    boolean ok = true;
    String p = profile.primitiveValue();
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, p, ElementModelUtilities.getVersionResolutionRules(profile));
    BooleanHolder errored = new BooleanHolder();
    if (sd == null ) {
      sd = getXverExt(frame, errors, stack.getLiteralPath(), profile, p, errored);
    }
    if (warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd != null, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p)) {
      StructureDefinition t = determineBaseType(sd);
      if (t == null) {
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_NOTYPE, p) && ok;
      } else if (!isInstanceOf(t, code)) {
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_WRONG, p, t, code, path) && ok;
      } else {
        if (t.getType().equals("Extension")) {
          checkDefinitionStatus(frame, errors, profile, path, sd, source, context.formatMessage(I18nConstants.MSG_DEPENDS_ON_EXTENSION));
          boolean isModifierDefinition = checkIsModifierExtension(sd);
          boolean isModifierContext = path.endsWith(".modifierExtension");
          if (isModifierDefinition) {
            ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), isModifierContext, I18nConstants.SD_ED_TYPE_PROFILE_NOT_MODIFIER, p, t, code, path) && ok;            
          } else {
            ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), !isModifierContext, I18nConstants.SD_ED_TYPE_PROFILE_IS_MODIFIER, p, t, code, path) && ok;
          }          
        } else {
          checkDefinitionStatus(frame, errors, profile, path, sd, source, context.formatMessage(I18nConstants.MSG_DEPENDS_ON_PROFILE));
        }
      }
    }
    return ok;
  }

  private boolean checkIsModifierExtension(StructureDefinition t) {
    return t.getSnapshot().getElementFirstRep().getIsModifier();
  }

  /**
   * a target profile marked with version-specific-use that doesn't apply to this version of FHIR: all
   * that can be checked is that it exists in (at least one of) the versions it does apply to
   */
  private void validateTargetProfileInOtherVersions(ValidationFrame frame, List<ValidationMessage> errors, Element profile, NodeStack stack) {
    String p = profile.primitiveValue();
    Element ext = profile.getExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
    String endVer = ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END) ? ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END) : null;
    String startVer = ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START) ? ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START) : null;
    if (endVer == null) {
      endVer = frame.getSettings().getMaxVersion() != null ? frame.getSettings().getMaxVersion() : startVer;
    }
    if (startVer == null) {
      startVer = frame.getSettings().getMinVersion() != null ? frame.getSettings().getMinVersion() : endVer;
    }
    if (startVer == null || endVer == null) {
      return;
    }
    boolean found = false;
    for (String v : VersionUtilities.iterateCorePublishedVersions(startVer, endVer)) {
      try {
        IWorkerContext ctxt = validator().getContextForVersion(v);
        if (ctxt.fetchResource(StructureDefinition.class, p, ElementModelUtilities.getVersionResolutionRules(profile)) != null) {
          found = true;
          break;
        }
      } catch (Exception e) {
        // can't load that version: nothing to check against
        found = true;
      }
    }
    warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), found, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p);
  }

  private boolean validateTargetProfile(ValidationFrame frame, List<ValidationMessage> errors, Element profile, String code, NodeStack stack, String path, boolean logical) {
    boolean ok = true;
    String p = profile.primitiveValue();
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, p, ElementModelUtilities.getVersionResolutionRules(profile));
    if (code.equals("Reference") || code.equals("CodeableReference")) {
      if (warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd != null, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p)) {
        StructureDefinition t = determineBaseType(sd);
        if (t == null) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_NOTYPE, p) && ok;
        } else {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), (sd.getKind() == StructureDefinitionKind.RESOURCE) || (logical && isReferenceableTarget(t)), I18nConstants.SD_ED_TYPE_PROFILE_WRONG_TARGET, p, t, code, path, "Resource") && ok;
        }
      }
    } else if (code.equals("canonical")) {
      if (warning(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), sd != null, I18nConstants.SD_ED_TYPE_PROFILE_UNKNOWN, p)) {
        StructureDefinition t = determineBaseType(sd);
        if (t == null) {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_PROFILE_NOTYPE, p) && ok;
        } else {
          ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), Utilities.existsInList(t.getType(), "Resource", "CanonicalResource") || context.typeServices().isCanonicalResource(t.getType()), I18nConstants.SD_ED_TYPE_PROFILE_WRONG_TARGET, p, t, code, path, "Canonical Resource") && ok;
        }  
      }
    } else {
      ok = rule(frame, errors, NO_RULE_DATE, IssueType.EXCEPTION, stack.getLiteralPath(), false, I18nConstants.SD_ED_TYPE_NO_TARGET_PROFILE, code) && ok;
    }
    return ok;
  }

  private boolean isReferenceableTarget(StructureDefinition t) {
    for (Extension ext : t.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_CHARACTERISTICS)) {
      if (ext.hasValue()) { 
        String c = ext.getValue().primitiveValue();
        if ("can-be-target".equals(c)) {
          return true;
        }
      }
    }
    if (ExtensionUtilities.readBoolExtension(t,  ExtensionDefinitions.EXT_LOGICAL_TARGET)) {
      return true;
    }
    return false;
  }

  private boolean isInstanceOf(StructureDefinition sd, String code) {
    Set<StructureDefinition> seen = newSeenSet();
    while (sd != null) {
      if (sd.getType().equals(code)) {
        return true;
      }
      if (sd.getUrl().equals(code)) {
        return true;
      }
      sd = sd.hasBaseDefinition() ? fetchBaseOnce(sd, seen) : null;
      if (!(VersionUtilities.isR2Ver(context.getFHIRVersion()) || VersionUtilities.isR2BVer(context.getFHIRVersion())) && sd != null && !sd.getAbstract() && sd.getKind() != StructureDefinitionKind.LOGICAL) {
        sd = null;
      }
    }

    return false;
  }

  private Set<StructureDefinition> newSeenSet() {
    return Collections.newSetFromMap(new IdentityHashMap<StructureDefinition, Boolean>());
  }

  /**
   * The base of a definition, for the loops here that go up through the bases - or null if there's no base, it isn't
   * known, or it's one that this loop has been at already: the bases of a set of definitions can form a circle
   * (that's an error in them, which is reported where they are validated), and the loop would never end
   */
  private StructureDefinition fetchBaseOnce(StructureDefinition sd, Set<StructureDefinition> seen) {
    seen.add(sd);
    StructureDefinition base = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()));
    return base == null || seen.contains(base) ? null : base;
  }

  private StructureDefinition determineBaseType(StructureDefinition sd) {
    Set<StructureDefinition> seen = newSeenSet();
    while (sd != null && sd.getDerivation() == TypeDerivationRule.CONSTRAINT) {
      sd = fetchBaseOnce(sd, seen);
    }
    return sd;
  }

  private boolean hasMustSupportExtension(Element type) {
    if ("true".equals(getExtensionValue(type, ExtensionDefinitions.EXT_MUST_SUPPORT))) {
      return true;
    }
    List<Element> profiles = type.getChildrenByName("profile");
    for (Element profile : profiles) {
      if ("true".equals(getExtensionValue(profile, ExtensionDefinitions.EXT_MUST_SUPPORT))) {
        return true;
      }
    }
    profiles = type.getChildrenByName("targetProfile");
    for (Element profile : profiles) {
      if ("true".equals(getExtensionValue(profile, ExtensionDefinitions.EXT_MUST_SUPPORT))) {
        return true;
      }
    }
    return false;
  }

  private String getExtensionValue(Element element, String url) {
    List<Element> extensions = element.getChildrenByName("extension");
    for (Element extension : extensions) {
      if (url.equals(extension.getNamedChildValue("url", false))) {
        return extension.getNamedChildValue("value", false);
      }
    }
    return null;
  }

  private StructureDefinition loadAsSD(Element src) throws FHIRException, IOException {
    ByteArrayOutputStream bs = new ByteArrayOutputStream();
    Manager.compose(context, src, bs, FhirFormat.JSON, OutputStyle.NORMAL, null);
    if (VersionUtilities.isR2Ver(context.getFHIRVersion())) {
      org.hl7.fhir.dstu2.model.Resource r2 = new org.hl7.fhir.dstu2.formats.JsonParser().parse(bs.toByteArray());
      return (StructureDefinition) VersionConvertorFactory_10_N.convertResource(r2);
    }
    if (VersionUtilities.isR2BVer(context.getFHIRVersion())) {
      org.hl7.fhir.dstu2016may.model.Resource r2b = new org.hl7.fhir.dstu2016may.formats.JsonParser().parse(bs.toByteArray());
      return (StructureDefinition) VersionConvertorFactory_14_N.convertResource(r2b);
    }
    if (VersionUtilities.isR3Ver(context.getFHIRVersion())) {
      org.hl7.fhir.dstu3.model.Resource r3 = new org.hl7.fhir.dstu3.formats.JsonParser().parse(bs.toByteArray());
      return (StructureDefinition) VersionConvertorFactory_30_N.convertResource(r3);
    }
    if (VersionUtilities.isR4Ver(context.getFHIRVersion())) {
      org.hl7.fhir.r4.model.Resource r4 = new org.hl7.fhir.r4.formats.JsonParser().parse(bs.toByteArray());
      return (StructureDefinition) VersionConvertorFactory_40_N.convertResource(r4);
    }
    if (VersionUtilities.isR4Ver(context.getFHIRVersion())) {
      org.hl7.fhir.r5.model.Resource r5 = new org.hl7.fhir.r5.formats.JsonParser().parse(bs.toByteArray());
      return (StructureDefinition) VersionConvertorFactory_50_N.convertResource(r5);
    }
    return (StructureDefinition) new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).parse(bs.toByteArray());
  }

}
