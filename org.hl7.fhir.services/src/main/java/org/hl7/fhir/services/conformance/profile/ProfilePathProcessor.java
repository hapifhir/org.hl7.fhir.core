package org.hl7.fhir.services.conformance.profile;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.With;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.DiscriminatorType;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionSlicingComponent;
import org.hl7.fhir.model.core.ElementDefinition.SlicingRules;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.conformance.ElementRedirection;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;

import java.util.*;

@AllArgsConstructor(access = AccessLevel.PRIVATE)

@Slf4j
public class ProfilePathProcessor {

  /**
   * The code contains a fix for an issue that was reported where slices that are being defined don't inherit 
   * properties from the slice. This is a reference to this text in the profiling documentation:
   * 
   * > That is, the first element in a slice group must contain a slicing property that defines the discriminator 
   * > for all members of the group. It also contains the unconstrained definition of the element that is sliced, 
   * > potentially including children of the unconstrained element, if there are any
   * 
   * APPLY_PROPERTIES_FROM_SLICER = true will mean that this code works that way (though there is some interpretational questions 
   * around the meaning of this text)
   * 
   * But the community decided not to apply this fix in practice, and to change(/clarify) the text above, so the 
   * fix is not enabled. See discussion at 
   * https://chat.fhir.org/#narrow/channel/179252-IG-creation/topic/Slices.20not.20inheriting.20preferred.20bindings.20from.20root
   * 
   */
  private static final boolean APPLY_PROPERTIES_FROM_SLICER = false;
  

  @Getter
  protected final ProfileUtilities profileUtilities;

  @Getter
  @With
  final String debugIndent;

  @Getter
  @With
  final StructureDefinition.StructureDefinitionSnapshotComponent result;

  @Getter
  @With
  final StructureDefinition.StructureDefinitionDifferentialComponent differential;

  @Getter
  @With
  final int baseLimit;

  @Getter
  @With
  final int diffLimit;

  @Getter
  @With
  final String url;

  @Getter
  @With
  final String webUrl;

  @Getter
  @With
  final String profileName;

  @Getter
  @With
  final String contextPathSource;

  @Getter
  @With
  final String contextPathTarget;

  @Getter
  @With
  final boolean trimDifferential;

  @Getter
  @With
  final List<ElementRedirection> redirector;

  @Getter
  @With
  final StructureDefinition sourceStructureDefinition;

  @Getter
  @With
  final StructureDefinition derived;

  @Getter
  @With
  final PathSlicingParams slicing;

  /** the obligation profiles that the profile whose snapshot is being generated inherits from. Never changed */
  @Getter
  @With
  final List<StructureDefinition> obligationProfiles;


  private ProfilePathProcessor(
    ProfileUtilities profileUtilities
  ) {
    this.profileUtilities = profileUtilities;
    debugIndent = "";
    this.result = null;
    this.differential = null;
    this.baseLimit = 0;
    this.diffLimit = 0;
    this.url = null;
    this.webUrl = null;
    this.profileName = null;
    this.contextPathSource = null;
    this.contextPathTarget = null;
    this.trimDifferential = false;
    this.redirector = null;
    this.sourceStructureDefinition = null;
    this.derived = null;
    this.slicing = null;
    this.obligationProfiles = null;
  }

  public static ProfilePathProcessor getInstance(ProfileUtilities profileUtilities) {
    return new ProfilePathProcessor(profileUtilities);
  }

  public ProfilePathProcessor incrementDebugIndent() {
    return this.withDebugIndent(this.debugIndent + " ".repeat(2));
  }


  protected static void processPaths(ProfileUtilities profileUtilities, StructureDefinition base, StructureDefinition derived, String url, String webUrl, StructureDefinition.StructureDefinitionDifferentialComponent differential, StructureDefinition.StructureDefinitionSnapshotComponent baseSnapshot, MappingAssistant mapHelper, List<StructureDefinition> obligationProfiles) {

    ProfilePathProcessorState cursors = new ProfilePathProcessorState(
      base,
      baseSnapshot,
      0,
      0,
      base.getUrl(),
      null);


    getInstance(profileUtilities)
      .withResult(derived.getSnapshot())
      .withDifferential(differential)
      .withBaseLimit(baseSnapshot.getElementList().size() - 1)
      .withDiffLimit(differential.hasElement() ? differential.getElementList().size() - 1 : -1)
      .withUrl(url)
      .withWebUrl(webUrl)
      .withProfileName(derived.present())
      .withContextPathSource(null)
      .withContextPathTarget(null)
      .withTrimDifferential(false)
      .withRedirector(new ArrayList<ElementRedirection>())
      .withSourceStructureDefinition(base)
      .withDerived(derived)
      .withSlicing(new PathSlicingParams())
      .withObligationProfiles(obligationProfiles)
        .processPaths(cursors, mapHelper, null);

  }

  /**
   * @param cursors
   * @param mapHelper
   * @throws DefinitionException, FHIRException
   * @throws Exception
   */
  private ElementDefinition processPaths(final ProfilePathProcessorState cursors, MappingAssistant mapHelper, ElementDefinition slicerElement) throws FHIRException {
    debugProcessPathsEntry(cursors);
    ElementDefinition res = null;
    List<TypeSlice> typeList = new ArrayList<>();
    boolean first = true;

    // just repeat processing entries until we run out of our allowed scope (1st entry, the allowed scope is all the entries)
    while (cursors.baseCursor <= baseLimit && cursors.baseCursor < cursors.base.getElementList().size()) {
      // get the current focus of the base, and decide what to do
      ElementDefinition currentBase = cursors.base.getElementList().get(cursors.baseCursor);
      String currentBasePath = profileUtilities.fixedPathSource(getContextPathSource(), currentBase.getPath(), getRedirector());
      debugProcessPathsIteration(cursors, currentBasePath);
      checkDiffAssignedAndCursor(cursors);
      List<ElementDefinition> diffMatches = profileUtilities.getDiffMatches(getDifferential(), currentBasePath, cursors.diffCursor, diffLimit, getProfileName()); // get a list of matching elements in scope

      int dc = cursors.diffCursor;
      // in the simple case, source is not sliced. A slice that has a slicing is resliced: that slicing is for its reslices, which
      // are its siblings, and they are dealt with by the slicer, so the slice itself is a simple case too 
      if (!currentBase.hasSlicing() || currentBase.hasSliceName() || currentBasePath.equals(getSlicing().getPath())) {
        ElementDefinition currentRes = processSimplePath(currentBase, currentBasePath, diffMatches, typeList, cursors, mapHelper, first ? slicerElement : null, first);
        if (res == null) {
          res = currentRes;
        }
      } else {
        processPathWithSlicedBase(currentBase, currentBasePath, diffMatches, typeList, cursors, mapHelper);
      }
      // GDG 28-July 2025. this change is for the sd-nested-ext text case
      // In general, if there's a diffmatch, then once it's processed, the cursor should advance
      // to account for it being 'used'. But some of the code paths above don't. And the code paths are
      // complicated. I wrote this expecting it to blow up some existing test cases, but it didn't.
      // I think it only matters when there's inner content, and the content is missed because the diffCursor
      // hasn't increased. But actually, it worked just fine to not change any existing test case, and fix
      // sd-nested-ext. Now maybe we should chase down each of those code paths, and figure out where they
      // should increment the diffCursor, but that's pretty difficult. Since this *works*, I'm going with this
      // but it might be something that needs revisiting if other complex slicing with inner matches arises
      if (diffMatches.size() > 0) {
        if (dc == cursors.diffCursor) {
          cursors.diffCursor = cursors.diffCursor + diffMatches.size();
        }
      }
      first = false;
    }

    checkAllElementsOK();
    return res;
  }

  private void checkAllElementsOK() {
    int i = 0;
    for (ElementDefinition e : getResult().getElementList()) {
      i++;
      if (e.hasMinElement() && e.getMinElement().getValue() == null)
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.NULL_MIN));
    }
  }

  private void checkDiffAssignedAndCursor(ProfilePathProcessorState cursors) {
//    int i = 0;
//    List<ElementDefinition> list = getDifferential().getElementList();
//    for (ElementDefinition ed : list) {
//      boolean assigned = ed.hasUserData(UserDataNames.UD_DERIVATION_POINTER);
//      if (i < cursors.diffCursor) {
//        if (!assigned) {
//          throw new Error("what?");
//        }
//      } else if (i > cursors.diffCursor) {
//        if (assigned) {
//          throw new Error("what!?");
//        }
//      }
//      i++;
//    }

  }

  private void debugProcessPathsIteration(ProfilePathProcessorState cursors, String currentBasePath) {
    if (profileUtilities.isDebug()) {
      log.debug(getDebugIndent() + " - " + currentBasePath + ": "+
          "base = " + cursors.baseCursor + " (" + profileUtilities.descED(cursors.base.getElementList(), cursors.baseCursor) + ") to " + getBaseLimit() +" (" + profileUtilities.descED(cursors.base.getElementList(), getBaseLimit()) + "), "+
          "diff = " + cursors.diffCursor + " (" + profileUtilities.descED(getDifferential().getElementList(), cursors.diffCursor) + ") to " + getDiffLimit() + " (" + profileUtilities.descED(getDifferential().getElementList(), getDiffLimit()) + ") " +
        "(slicingDone = " + getSlicing().isDone() + ") (diffpath= " + (getDifferential().getElementList().size() > cursors.diffCursor ? getDifferential().getElementList().get(cursors.diffCursor).getPath() : "n/a") + ")");
      String path = cursors.diffCursor >=0 && cursors.diffCursor < getDifferential().getElementList().size() ? getDifferential().getElementList().get(cursors.diffCursor).present() : null;
    }

  }

  private void debugProcessPathsEntry(ProfilePathProcessorState cursors) {
    if (profileUtilities.isDebug()) {
      log.debug(getDebugIndent() + "PP @ " + cursors.resultPathBase + " / " + getContextPathSource() + " : base = " + cursors.baseCursor + " to " + getBaseLimit() + ", diff = " + cursors.diffCursor + " to " + getDiffLimit() + " (slicing = " + getSlicing().isDone() + ", k " + (getRedirector() == null ? "null" : getRedirector().toString()) + ")");
    }
  }


  public ElementDefinition processSimplePath(
    final ElementDefinition currentBase,
    final String currentBasePath,
    final List<ElementDefinition> diffMatches,
    final List<TypeSlice> typeList,
    final ProfilePathProcessorState cursors, MappingAssistant mapHelper, ElementDefinition slicerElement) throws FHIRException {
    return processSimplePath(currentBase, currentBasePath, diffMatches, typeList, cursors, mapHelper, slicerElement, true);
  }

  public ElementDefinition processSimplePath(
    final ElementDefinition currentBase,
    final String currentBasePath,
    final List<ElementDefinition> diffMatches,
    final List<TypeSlice> typeList,
    final ProfilePathProcessorState cursors, MappingAssistant mapHelper, ElementDefinition slicerElement, boolean first) throws FHIRException {
    ElementDefinition res = null;

    // the differential doesn't say anything about this item
    // so we just copy it in
    if (diffMatches.isEmpty())
      processSimplePathWithEmptyDiffMatches(currentBase, currentBasePath, diffMatches, cursors, mapHelper);
      // one matching element in the differential
    else if (oneMatchingElementInDifferential(getSlicing().isDone() && first, currentBasePath, diffMatches)) // slicing done applies to the slice itself, not its children
      res = processSimplePathWithOneMatchingElementInDifferential(currentBase, currentBasePath, diffMatches, cursors, mapHelper, slicerElement);
    else if (profileUtilities.diffsConstrainTypes(diffMatches, currentBasePath, typeList))
      processSimplePathWhereDiffsConstrainTypes(currentBasePath, diffMatches, typeList, cursors, mapHelper);
    else
      processSimplePathDefault(currentBase, currentBasePath, diffMatches, cursors, mapHelper);


    return res;
  }

  private void processSimplePathDefault(ElementDefinition currentBase, String currentBasePath, List<ElementDefinition> diffMatches, ProfilePathProcessorState cursors, MappingAssistant mapHelper) {
    // ok, the differential slices the item. Let's check our pre-conditions to ensure that this is correct
    if (!profileUtilities.unbounded(currentBase) && !(profileUtilities.isSlicedToOneOnly(diffMatches.get(0)) || profileUtilities.isTypeSlicing(diffMatches.get(0))))
      // you can only slice an element that doesn't repeat if the sum total of your slices is limited to 1
      // (but you might do that in order to split up constraints by type)
      throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ATTEMPT_TO_A_SLICE_AN_ELEMENT_THAT_DOES_NOT_REPEAT__FROM__IN_, currentBase.getPath(), currentBase.getPath(), cursors.contextName, diffMatches.get(0).getId(), profileUtilities.sliceNames(diffMatches)));
    if (!diffMatches.get(0).hasSlicing() && !profileUtilities.isExtension(currentBase)) // well, the diff has set up a slice, but hasn't defined it. this is an error
      throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.DIFFERENTIAL_DOES_NOT_HAVE_A_SLICE__B_OF_____IN_PROFILE_, currentBase.getPath(), cursors.baseCursor, getBaseLimit(), cursors.diffCursor, getDiffLimit(), getUrl(), currentBasePath));

    // well, if it passed those preconditions then we slice the dest.
    // The first of the elements in the differential is the slicer, unless it's a slice. A slice of an extension that has a slicing
    // is being resliced: its slicing used to be taken for the slicing of the slicer, which lost the slicing by url, and the
    // slice lost its own. The slicer is sliced by url, as always, and the slicing stays on the slice (see setSliceSlicing).
    // Anything other than an extension has no slicing but the one the slice has, and that is still taken for the slicer
    boolean slicerInDiff = diffMatches.get(0).hasSlicing() && !(diffMatches.get(0).hasSliceName() && profileUtilities.isExtension(currentBase));
    int start = 0;
    int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
//          if (diffMatches.size() > 1 && diffMatches.get(0).hasSlicing() && differential.getElementList().indexOf(diffMatches.get(1)) > differential.getElementList().indexOf(diffMatches.get(0))+1) {
    ElementDefinition slicerElement;
    StructureDefinition slicerSource;
    if (diffMatches.size() > 1 && slicerInDiff && (newBaseLimit > cursors.baseCursor || (diffMatches.size() > 1 ? getDifferential().getElementList().indexOf(diffMatches.get(1)) : -1) > (diffMatches.size() > 0 ? getDifferential().getElementList().indexOf(diffMatches.get(0)) : -1) + 1)) { // there's a default set before the slices
      int newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(0));
      int newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
      ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor, cursors.contextName, cursors.resultPathBase);
      ElementDefinition e = this
        .incrementDebugIndent()
        .withBaseLimit(newBaseLimit)
        .withDiffLimit(newDiffLimit)
        .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, 0)).withSlicing(new PathSlicingParams(true, null, null))
        .processPaths(ncursors, mapHelper, null);
      if (e == null)
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.DID_NOT_FIND_SINGLE_SLICE_, diffMatches.get(0).getPath()));
      e.setSlicing(diffMatches.get(0).getSlicing());
      slicerElement = setPath(e, currentBasePath);
      start++;
    } else {
      // we're just going to accept the differential slicing at face value
      ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), currentBase.copy(Base.COPY_DATA), cursors.baseSource, true);
      outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
      profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());

      if (!slicerInDiff) {
        outcome.setSlicing(profileUtilities.makeExtensionSlicing());
        outcome.setUserData(UserDataNames.SNAPSHOT_auto_added_slicing, true);
        // a slice with a slicing of its own is being resliced, and the differential has to show both slicings, as it does
        // when the base is sliced already (see processPathWithSlicedBase): an error, and the generation goes on (#2596)
        checkSliceSlicingsHaveSlicer(diffMatches, outcome.getSlicing());
      } else {
        outcome.setSlicing(diffMatches.get(0).getSlicing().copy(Base.COPY_DATA));
        for (int i = 1; i < diffMatches.size(); i++) {
          if (diffMatches.get(i).hasSlicing()) {
            if (!slicingMatches(diffMatches.get(0).getSlicing(), diffMatches.get(i).getSlicing())) {
              // a different slicing on a slice doesn't change the slicing that the slice is part of: it says how the slice is resliced
              // (FHIR-60572). That's kept in the snapshot (see setSliceSlicing), and it does nothing until the slice has reslices
              // (see ProfileUtilities.checkSliceSlicings)
              if (!diffMatches.get(i).hasSliceName()) {
                profileUtilities.getMessages().add(new ValidationMessage(Source.InstanceValidator, ValidationMessage.IssueType.BUSINESSRULE, diffMatches.get(0).getPath(),
                  profileUtilities.getContext().formatMessage(I18nConstants.ATTEMPT_TO_CHANGE_SLICING, diffMatches.get(0).getId(), slicingSummary(diffMatches.get(0).getSlicing()), diffMatches.get(i).getId(), slicingSummary(diffMatches.get(i).getSlicing())),
                  IssueSeverity.ERROR));
              }
            } else {
              profileUtilities.getMessages().add(new ValidationMessage(Source.InstanceValidator, ValidationMessage.IssueType.BUSINESSRULE, diffMatches.get(0).getPath(),
                profileUtilities.getContext().formatMessage(I18nConstants.SLICING_RESTATED_REDUNDANTLY, diffMatches.get(0).getId(), slicingSummary(diffMatches.get(0).getSlicing()), diffMatches.get(i).getId()),
                IssueSeverity.INFORMATION));

            }
          }
        }
      }
      if (cursors.resultPathBase != null) {
        if (!outcome.getPath().startsWith(cursors.resultPathBase))
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
      }
      debugCheck(outcome);
      addToResult(outcome);
      slicerElement = setPath(outcome, currentBasePath);

      // differential - if the first one in the list has a name, we'll process it. Else we'll treat it as the base definition of the slice.
      if (!diffMatches.get(0).hasSliceName()) {
        // a data type profile on the slicer: merge the constraints on its root (before the differential, which overrides both)
        Map<String, String> typeProfileStatus = new HashMap<>();
        StructureDefinition typeProfileForRoot = getTypeProfileForRootMerge(diffMatches.get(0), currentBase);
        if (typeProfileForRoot != null) {
          mergeTypeProfileRoot(outcome, typeProfileForRoot, getProfileName() + "." + outcome.getPath(), typeProfileStatus);
        }
        profileUtilities.updateFromDefinition(outcome, diffMatches.get(0), getProfileName(), isTrimDifferential(), getUrl(), getSourceStructureDefinition(), getDerived(), diffPath(diffMatches.get(0)), mapHelper, false, getObligationProfiles());
        markTypeProfileConstraints(outcome, currentBase, typeProfileStatus);
        if (!outcome.hasContentReference() && !outcome.hasType() && outcome.getPath().contains(".")) {
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.NOT_DONE_YET));
        }
        if (profileUtilities.hasInnerDiffMatches(getDifferential(), currentBasePath, cursors.diffCursor, getDiffLimit(), cursors.base.getElementList(), false)) {
          if (baseHasChildren(cursors.base, currentBase)) { // not a new type here
            if (cursors.diffCursor == 0) {
              throw new DefinitionException("Error: The profile has slicing at the root ('"+currentBase.getPath()+"'), which is illegal");
            } else {
              throw new DefinitionException("This situation is not yet handled (constrain slicing to 1..1 and fix base slice for inline structure - please report issue to grahame@fhir.org along with a test case that reproduces this error (@ " + currentBasePath + " | " + currentBase.getPath() + ")");
            }
          } else {
            StructureDefinition dt = profileUtilities.getTypeForElement(getDifferential(), cursors.diffCursor, getProfileName(), diffMatches, outcome, getWebUrl(), getDerived());
            cursors.contextName = dt.getUrl();
            cursors.diffCursor++;
            start = cursors.diffCursor;
            while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), currentBasePath + "."))
              cursors.diffCursor++;
            cursors.diffCursor--;

            this.incrementDebugIndent()
              .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
              .withDiffLimit(cursors.diffCursor)
              .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
              .withContextPathSource(currentBasePath)
              .withContextPathTarget(outcome.getPath()).withSlicing(new PathSlicingParams())     /* starting again on the data type, but skip the root */
              .processPaths(new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
                cursors.contextName, cursors.resultPathBase), mapHelper, slicerElement);
          }
        } else {
          if (currentBase.hasContentReference() && !baseHasChildren(cursors.base, currentBase)) {
            // we have to dump the content of the redirect type inline here at this point.
            int bstart = resolveContentReference(cursors.base, currentBase);
            int bend = profileUtilities.findEndOfElementNoSlices(cursors.base, bstart);
            for (int i = bstart + 1; i <= bend; i++) {
              ElementDefinition src = cursors.base.getElementList().get(i);
              outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), src.copy(Base.COPY_DATA), cursors.baseSource, true);
              outcome.setId(null);
              String path = outcome.getPath();
              path = fixForRedirect(path, currentBase.getPath(), currentBase.getContentReference().substring(currentBase.getContentReference().indexOf("#") + 1));
              outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), path, getRedirector(), getContextPathSource()));
              profileUtilities.updateFromBase(outcome, src, getSourceStructureDefinition().getUrl());
              ProfileUtilities.markExtensions(outcome, false, cursors.baseSource);
              debugCheck(outcome);
              addToResult(outcome);
            }
          }
        }
        start++;
        // result.getElementList().remove(result.getElementList().size()-1);
      } else
        profileUtilities.checkExtensionDoco(outcome);
    }
    // now, for each entry in the diff matches, we're going to process the base item
    // our processing scope for base is all the children of the current path
    int newDiffCursor = cursors.diffCursor;
    int newDiffLimit = cursors.diffCursor;
    for (int i = start; i < diffMatches.size(); i++) {
      // our processing scope for the differential is the item in the list, and all the items before the next one in the list
      newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(i));
      newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);

      // now we process the base scope repeatedly for each instance of the item in the differential list

      ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor, cursors.contextName, cursors.resultPathBase);
      this.incrementDebugIndent()
        .withBaseLimit(newBaseLimit)
        .withDiffLimit(newDiffLimit)
        .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, i))
        .withSlicing(new PathSlicingParams(true, slicerElement, null).withDiffs(diffMatches))
        .processPaths(ncursors, mapHelper, slicerElement);
      if (profileUtilities.isExtension(currentBase)) {
        checkNewExtensionSlice(diffMatches.get(i), diffMatches.get(i).getTypeList());
      }
    }
    // ok, done with that - next in the base list
    cursors.baseCursor = newBaseLimit + 1;
    cursors.diffCursor = newDiffLimit + 1;
  }

  private ElementDefinition setPath(ElementDefinition ed, String path) {
    ed.setId(null);
    return ed;
  }

  private String fixForRedirect(String path, String rootPath, String redirect) {
    return path.replace(redirect, rootPath);
  }

  private int resolveContentReference(StructureDefinition.StructureDefinitionSnapshotComponent base, ElementDefinition currentBase) {
    String path = currentBase.getContentReference().substring(currentBase.getContentReference().indexOf("#") + 1);

    // work backwards and find the nearest case
    // Important: we must find the base element, not a slice (slices have the same path as their base)
    int res = base.getElementList().indexOf(currentBase) - 1;
    while (res >= 0) {
      ElementDefinition ed = base.getElementList().get(res);
      if (path.equals(ed.getPath()) && !ed.hasSliceName()) {
        return res;
      }
      res--;
    }
    return -1;
  }

  /**
   * a new extension slice must identify the extension, either by a profile, or by fixing the url in the
   * differential. If it doesn't, it's usually because the author has named a slice that is defined on the
   * slicer, expecting it to be copied into the slice. The rules on a slicer apply to all its slices, but
   * the slices defined on the slicer are not slices of the slices, so this is an error
   */
  private void checkNewExtensionSlice(ElementDefinition slice, List<TypeRefComponent> types) {
    if (!slice.hasSliceName() || slice.getSliceName().contains("/")) {
      return; // a reslice is identified by the slice it reslices
    }
    for (TypeRefComponent tr : types) {
      if (tr.hasProfile()) {
        return;
      }
    }
    int start = differential.getElementList().indexOf(slice);
    int end = profileUtilities.findEndOfElement(differential, start);
    for (int i = start + 1; i <= end && i < differential.getElementList().size(); i++) {
      ElementDefinition ed = differential.getElementList().get(i);
      if (ed.getPath().equals(slice.getPath() + ".url") && (ed.hasFixed() || ed.hasPattern())) {
        return;
      }
    }
    CanonicalType extProfile = profiledExtensionFor(slice);
    if (extProfile != null) {
      // the sub-extensions are defined by the profile of the extension, and this isn't one of them. If the profile can't be found, that's reported elsewhere
      StructureDefinition esd = profileUtilities.getContext().fetchResource(StructureDefinition.class, extProfile.getValue(), ExtensionUtilities.getVersionResolutionRules(extProfile));
      if (esd != null) {
        profileUtilities.getMessages().add(new ValidationMessage(Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, diffPath(slice),
          profileUtilities.getContext().formatMessage(I18nConstants.SNAPSHOT_EXTENSION_SLICE_NOT_IN_EXTENSION, slice.getId(), esd.getVersionedUrl()), IssueSeverity.ERROR));
      }
      return;
    }
    String slicerSlice = findSlicerSlice(slice.getId());
    String msg = slicerSlice != null ?
      profileUtilities.getContext().formatMessage(I18nConstants.SNAPSHOT_EXTENSION_SLICE_ON_SLICER, slice.getId(), slicerSlice) :
      profileUtilities.getContext().formatMessage(I18nConstants.SNAPSHOT_EXTENSION_SLICE_UNIDENTIFIED, slice.hasId() ? slice.getId() : slice.getPath() + ":" + slice.getSliceName());
    profileUtilities.getMessages().add(new ValidationMessage(Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, diffPath(slice), msg, IssueSeverity.ERROR));
  }

  /**
   * if the slice is a sub-extension of an extension that has a profile, the profile of that extension
   */
  private CanonicalType profiledExtensionFor(ElementDefinition slice) {
    if (!slice.hasId() || !slice.getId().contains(".")) {
      return null;
    }
    String pid = slice.getId().substring(0, slice.getId().lastIndexOf("."));
    for (ElementDefinition ed : differential.getElementList()) {
      if (pid.equals(ed.getId())) {
        for (TypeRefComponent tr : ed.getTypeList()) {
          if ("Extension".equals(tr.getWorkingCode()) && tr.hasProfile()) {
            return tr.getProfileList().get(0);
          }
        }
        return null;
      }
    }
    return null;
  }

  /**
   * given the id of an element inside a slice, look for the element with the same id on the slicer in the
   * differential (e.g. for Patient.identifier:MRN.extension:validDate, Patient.identifier.extension:validDate)
   */
  private String findSlicerSlice(String id) {
    if (id == null) {
      return null;
    }
    String[] parts = id.split("\\.");
    for (int i = parts.length - 2; i >= 0; i--) {
      if (parts[i].contains(":")) {
        String[] np = parts.clone();
        np[i] = np[i].substring(0, np[i].indexOf(":"));
        String nid = String.join(".", np);
        for (ElementDefinition ed : differential.getElementList()) {
          if (nid.equals(ed.getId())) {
            return nid;
          }
        }
      }
    }
    return null;
  }

  private String diffPath(ElementDefinition ed) {
    // the index in the differential of the profile. This differential is a copy of that one, and elements may have been
    // added to it (see SnapshotGenerationPreProcessor): they are not counted, and one of them gets the index of what follows it
    int index = 0;
    boolean copy = false;
    for (ElementDefinition t : differential.getElementList()) {
      if (t.hasUserData(UserDataNames.SNAPSHOT_diff_source)) {
        copy = true;
        break;
      }
    }
    if (!copy) {
      return "StructureDefinition.differential.element[" + differential.getElementList().indexOf(ed) + "]";
    }
    for (ElementDefinition t : differential.getElementList()) {
      if (t == ed) {
        break;
      }
      if (t.hasUserData(UserDataNames.SNAPSHOT_diff_source)) {
        index++;
      }
    }
    return "StructureDefinition.differential.element[" + index + "]";
  }

  private String slicingSummary(ElementDefinitionSlicingComponent s) {
    return s.toString();
  }

  /**
   * A slice can be sliced again (re-slicing): the slicing on the slice says how its reslices (phone/work, phone/home)
   * are told apart, so it is kept in the snapshot. The slicing comes from the inherited slice and/or from the slice in
   * the differential. A slicing on a slice that only restates the slicing of its slicer is not a re-slicing, and it is
   * dropped. Anything else on the element is not a slice, and has no slicing here.
   */
  private void setSliceSlicing(ElementDefinition outcome, ElementDefinition inheritedSlice, ElementDefinition diffSlice) {
    outcome.setSlicing(null);
    boolean fromBase = inheritedSlice != null && inheritedSlice.hasSlicing();
    boolean fromDiff = diffSlice != null && diffSlice.hasSliceName() && diffSlice.hasSlicing();
    if (!fromBase && !fromDiff) {
      return;
    }
    ElementDefinitionSlicingComponent slicerSlicing = null;
    for (ElementDefinition ed : getResult().getElementList()) {
      if (ed.getPath().equals(outcome.getPath()) && !ed.hasSliceName() && ed.hasSlicing()) {
        slicerSlicing = ed.getSlicing(); // the last one is the slicer of this slice
      }
    }
    if (fromBase && !restatesSlicing(slicerSlicing, inheritedSlice.getSlicing())) {
      outcome.setSlicing(inheritedSlice.getSlicing().copy(Base.COPY_DATA));
    }
    if (fromDiff && !restatesSlicing(slicerSlicing, diffSlice.getSlicing())) {
      if (!outcome.hasSlicing()) {
        outcome.setSlicing(diffSlice.getSlicing().copy(Base.COPY_DATA));
      } else {
        // the slice is resliced in the base, and the differential has a slicing for it too. It can only add to the one it
        // inherits, the same as for the slicing of a slicer. If it doesn't, that's an error, and the inherited one stands
        ElementDefinitionSlicingComponent dSlice = diffSlice.getSlicing();
        ElementDefinitionSlicingComponent bSlice = outcome.getSlicing();
        String problem = null;
        if (dSlice.hasOrderedElement() && bSlice.hasOrderedElement() && !profileUtilities.orderMatches(dSlice.getOrderedElement(), bSlice.getOrderedElement())) {
          problem = I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___ORDER___;
        } else if (!profileUtilities.discriminatorMatches(dSlice.getDiscriminatorList(), bSlice.getDiscriminatorList())) {
          problem = I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___DISCIMINATOR___;
        } else if (!profileUtilities.ruleMatches(dSlice.getRules(), bSlice.getRules())) {
          problem = I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___RULE___;
        }
        if (problem == null) {
          profileUtilities.updateFromSlicing(outcome.getSlicing(), dSlice);
        } else {
          profileUtilities.addMessage(new ValidationMessage(ValidationMessage.Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, diffPath(diffSlice),
              profileUtilities.getContext().formatMessage(problem, ProfileUtilities.summarizeSlicing(dSlice), ProfileUtilities.summarizeSlicing(bSlice), diffSlice.getId(), getUrl()), ValidationMessage.IssueSeverity.ERROR));
        }
      }
    }
  }

  /**
   * a slice element that the differential doesn't have, added for the rules it has for what is in the slice (see
   * SnapshotGenerationPreProcessor.insertImpliedSliceElements): the slice has to exist already 
   */
  private void checkNotImpliedSlice(ElementDefinition diffItem) {
    if (diffItem.hasUserData(UserDataNames.SNAPSHOT_IMPLIED_SLICE)) {
      // an error, and the generation goes on (#2596): the slice is made as a new slice, with nothing but its name
      profileUtilities.addMessage(new ValidationMessage(ValidationMessage.Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, "StructureDefinition.differential",
          profileUtilities.getContext().formatMessage(I18nConstants.SLICE_IMPLIED_NOT_FOUND, diffItem.getId(), getUrl()), ValidationMessage.IssueSeverity.ERROR));
    }
  }

  /**
   * for a new reslice (phone/work): the slice that it reslices (phone), from the snapshot so far, which it is built from. If 
   * there's no such slice, that's an error, and the generation goes on (#2596): the reslice is made as any other new slice is 
   */
  private ElementDefinition findReslicedSlice(ElementDefinition diffItem, String id, String lid) {
    profileUtilities.generateIds(getResult().getElementList(), getUrl(), getSourceStructureDefinition().getType(), getSourceStructureDefinition());
    String baseId = id.substring(0, id.length() - lid.length()) + lid.substring(0, lid.lastIndexOf("/")); // phone/work/day reslices phone/work
    ElementDefinition resliced = profileUtilities.getById(getResult().getElementList(), baseId);
    if (resliced == null) {
      profileUtilities.addMessage(new ValidationMessage(ValidationMessage.Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, diffPath(diffItem),
          profileUtilities.getContext().formatMessage(I18nConstants.SLICE_RESLICE_NO_PARENT, id, baseId, getUrl()), ValidationMessage.IssueSeverity.ERROR));
    }
    return resliced;
  }

  /**
   * The differential doesn't have the slicer, and a slice has a slicing that isn't the slicing of the slicer: it is being 
   * resliced, and the differential has to show both slicings. That's an error, and the generation goes on (#2596), with the
   * slicing kept as the reslicing of the slice (see setSliceSlicing). The slicer is named by the id that it has to be 
   * given: the id of the slice, without the name of the slice (the element in the base has no slice in its id)
   */
  private void checkSliceSlicingsHaveSlicer(List<ElementDefinition> diffMatches, ElementDefinitionSlicingComponent slicerSlicing) {
    for (ElementDefinition slice : diffMatches) {
      if (slice.hasSliceName() && slice.hasSlicing() && !slicingMatches(slicerSlicing, slice.getSlicing())) {
        String slicerId = slice.getPath();
        if (slice.hasId() && slice.getId().lastIndexOf(':') > slice.getId().lastIndexOf('.')) {
          slicerId = slice.getId().substring(0, slice.getId().lastIndexOf(':'));
        }
        profileUtilities.addMessage(new ValidationMessage(ValidationMessage.Source.ProfileValidator, ValidationMessage.IssueType.BUSINESSRULE, diffPath(slice),
            profileUtilities.getContext().formatMessage(I18nConstants.SLICE_SLICING_WITHOUT_SLICER, slice.getId(), ProfileUtilities.summarizeSlicing(slice.getSlicing()), 
                slicerId, ProfileUtilities.summarizeSlicing(slicerSlicing), getUrl()), ValidationMessage.IssueSeverity.ERROR));
      }
    }
  }

  private boolean restatesSlicing(ElementDefinitionSlicingComponent slicerSlicing, ElementDefinitionSlicingComponent slicing) {
    return slicerSlicing != null && slicingMatches(slicerSlicing, slicing);
  }

  private boolean slicingMatches(ElementDefinitionSlicingComponent s1, ElementDefinitionSlicingComponent s2) {
    if ((!s1.hasOrdered() && s2.hasOrdered()) || (s1.hasOrdered() && s2.hasOrdered() && !Base.compareDeep(s1.getOrderedElement(), s2.getOrderedElement(), false))) {
      return false;
    }
    if ((!s1.hasRules() && s2.hasRules()) || (s1.hasRules() && s2.hasRules() && !Base.compareDeep(s1.getRulesElement(), s2.getRulesElement(), false))) {
      return false;
    }
    return Base.compareDeep(s1.getDiscriminatorList(), s2.getDiscriminatorList(), false);
  }

  private void processSimplePathWhereDiffsConstrainTypes(String currentBasePath, List<ElementDefinition> diffMatches, List<TypeSlice> typeList, ProfilePathProcessorState cursors, MappingAssistant mapHelper) {
    ElementDefinition impliedSliceBase = cursors.base.getElementList().get(cursors.baseCursor); // implied type slices are built from this, not from the slicer
    int start = 0;
    int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
    int newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(0));
    ElementDefinition elementToRemove = null;
    boolean shortCut = !typeList.isEmpty() && typeList.get(0).getType() != null;
    // we come here whether they are sliced in the diff, or whether the short cut is used.
    String path = diffMatches.get(0).getPath();
    if (shortCut) {
      // this is the short cut method, we've just dived in and specified a type slice.
      // in R3 (and unpatched R4, as a workaround right now...
      if (!VersionUtilities.isR4Plus(profileUtilities.getContext().getFHIRVersion()) || !profileUtilities.isNewSlicingProcessing()) { // newSlicingProcessing is a work around for editorial loop dependency
        // we insert a cloned element with the right types at the start of the diffMatches
        ElementDefinition ed = new ElementDefinition();
        ed.setPath(profileUtilities.determineTypeSlicePath(path, currentBasePath));
        for (TypeSlice ts : typeList)
          ed.addType().setCode(ts.getType());
        ed.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
        ed.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
        ed.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED);
        ed.getSlicing().setOrdered(false);
        diffMatches.add(0, ed);
        getDifferential().getElementList().add(newDiffCursor, ed);
        elementToRemove = ed;
      } else {
        // as of R4, this changed; if there's no slice, there's no constraint on the slice types, only one the type.
        // so the element we insert specifies no types (= all types) allowed in the base, not just the listed type.
        // see also discussion here: https://chat.fhir.org/#narrow/stream/179177-conformance/topic/Slicing.20a.20non-repeating.20element
        ElementDefinition ed = new ElementDefinition();
        ed.setPath(profileUtilities.determineTypeSlicePath(path, currentBasePath));
        ed.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
        ed.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
        ed.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED);
        ed.getSlicing().setOrdered(false);
        diffMatches.add(0, ed);
        getDifferential().getElementList().add(newDiffCursor, ed);
        elementToRemove = ed;
      }
    } else { // if it's not a short cut, then the path has to be correct
      String t1 = currentBasePath.substring(currentBasePath.lastIndexOf(".") + 1);
      String t2 = path.substring(path.lastIndexOf(".") + 1);
      if (!t1.equals(t2)) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ED_PATH_WRONG_TYPE_MATCH, path.replace(t2, t1), path));
      }

    }
    int newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
    // the first element is setting up the slicing

    if (diffMatches.get(0).getSlicing().hasOrdered()) {
      if (diffMatches.get(0).getSlicing().getOrdered()) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGORDERED__TRUE, currentBasePath, getUrl()));
      }
    }
    if (diffMatches.get(0).getSlicing().hasDiscriminator()) {
      if (diffMatches.get(0).getSlicing().getDiscriminatorList().size() != 1) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORCOUNT__1, currentBasePath, getUrl()));
      }
      if (diffMatches.get(0).getSlicing().getDiscriminatorFirstRep().getType() != ElementDefinition.DiscriminatorType.TYPE) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORTYPE__TYPE, currentBasePath, getUrl()));
      }
      if (!"$this".equals(diffMatches.get(0).getSlicing().getDiscriminatorFirstRep().getPath())) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORPATH__THIS, currentBasePath, getUrl()));
      }
    }
    // check the slice names too while we're at it...
    for (TypeSlice ts : typeList) {
      if (ts.getType() != null) {
        String tn = profileUtilities.rootName(currentBasePath) + Utilities.capitalize(ts.getType());
        if (!ts.defn.hasSliceName()) {
          ts.defn.setSliceName(tn);
        } else if (!ts.defn.getSliceName().equals(tn)) {
          if (profileUtilities.isAutoFixSliceNames()) {
            ts.defn.setSliceName(tn);
          } else {
            throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_NAME_MUST_BE__BUT_IS_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.getSliceName()));
          }
        }
        if (!ts.defn.hasType()) {
          ts.defn.addType().setCode(ts.type);
        } else if (ts.defn.getTypeList().size() > 1) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_FOR_TYPE__HAS_MORE_THAN_ONE_TYPE_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.typeSummary()));
        } else if (!ts.defn.getTypeList().get(0).getCode().equals(ts.type)) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_FOR_TYPE__HAS_WRONG_TYPE_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.typeSummary()));
        }
      }
    }

    // ok passed the checks.
    // copy the root diff, and then process any children it has
    ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor, cursors.contextName, cursors.resultPathBase);
    ElementDefinition elementDefinition =
      this
        .incrementDebugIndent()
        .withBaseLimit(newBaseLimit)
        .withDiffLimit(newDiffLimit)
        .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, 0))
        .withSlicing(new PathSlicingParams(true, null, null))
        .processPaths(ncursors, mapHelper, null);
    if (elementDefinition == null)
      throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.DID_NOT_FIND_TYPE_ROOT_, path));
    // now set up slicing on the e (cause it was wiped by what we called.
    elementDefinition.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
    elementDefinition.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
    elementDefinition.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED); // type slicing is always closed; the differential might call it open, but that just means it's not constraining the slices it doesn't mention
    elementDefinition.getSlicing().setOrdered(false);
    ElementDefinition slicerElement = elementDefinition.copy(Base.COPY_DATA);
    if (elementDefinition.getTypeList().size() > 1) {
      slicerElement.setMin(0);
    }

    start++;

    String fixedType = null;
    // now process the siblings, which should each be type constrained - and may also have their own children
    // now we process the base scope repeatedly for each instance of the item in the differential list
    for (int i = start; i < diffMatches.size(); i++) {
      // our processing scope for the differential is the item in the list, and all the items before the next one in the list
      if (diffMatches.get(i).getMin() > 0) {
        if (diffMatches.size() > i + 1) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.INVALID_SLICING__THERE_IS_MORE_THAN_ONE_TYPE_SLICE_AT__BUT_ONE_OF_THEM__HAS_MIN__1_SO_THE_OTHER_SLICES_CANNOT_EXIST, diffMatches.get(i).getPath(), diffMatches.get(i).getSliceName()));
        } else {
          elementDefinition.setMin(1);
        }
        fixedType = profileUtilities.determineFixedType(diffMatches, fixedType, i);
      }
      newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(i));
      newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
      ProfilePathProcessorState ncursors2 = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor, cursors.contextName, cursors.resultPathBase);
      ElementDefinition typeSliceElement =
        this
          .incrementDebugIndent()
          .withBaseLimit(newBaseLimit)
          .withDiffLimit(newDiffLimit)
          .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, i))
          .withSlicing(new PathSlicingParams(true, elementDefinition, null).withDiffs(diffMatches))
          .processPaths(ncursors2, mapHelper, slicerElement);
      // no min reset here: a type slice the differential doesn't give a min to already has min 0, from the slicer
      // (when there's more than one type), and resetting it lost a min the differential stated - but only when the
      // slicing entry was written out (#2586, see the tsmin tests)
    }
    if (elementToRemove != null) {
      getDifferential().getElementList().remove(elementToRemove);
      newDiffLimit--;
    }
    if (fixedType != null) {
      for (Iterator<ElementDefinition.TypeRefComponent> iter = elementDefinition.getTypeList().iterator(); iter.hasNext(); ) {
        ElementDefinition.TypeRefComponent tr = iter.next();
        if (!tr.getCode().equals(fixedType)) {
          iter.remove();
        }
      }
    }
    if (!"0".equals(elementDefinition.getMax())) {
      // check that there's a slice for each allowed types
      Set<String> allowedTypes = profileUtilities.getListOfTypes(elementDefinition);
      for (TypeSlice t : typeList) {
        if (t.type != null) {
          allowedTypes.remove(t.type);
        } else if (t.getDefn().hasSliceName() && t.getDefn().getTypeList().size() == 1) {
          allowedTypes.remove(t.getDefn().getTypeList().get(0).getCode());
        }
      }
      if (!allowedTypes.isEmpty()) {
        if (currentBasePath.contains("xtension.value") && shortCut) {
          for (Iterator<ElementDefinition.TypeRefComponent> iter = elementDefinition.getTypeList().iterator(); iter.hasNext(); ) {
            ElementDefinition.TypeRefComponent tr = iter.next();
            if (allowedTypes.contains(tr.getCode())) {
              iter.remove();
            }
          }
        } else {
          addImpliedTypeSlices(elementDefinition, impliedSliceBase, cursors.baseSource, currentBasePath, allowedTypes);
        }
      }
    }
    // ok, done with that - next in the base list
    cursors.baseCursor = newBaseLimit + 1;
    cursors.diffCursor = newDiffLimit + 1;
  }

  /**
   * The differential is walking into an element (path) without type slicing it - its rows from start to end
   * (exclusive) are the element's children. If the element has more than one type (other than just Reference),
   * the only children it can constrain are its extensions: extension and modifierExtension, and anything under them.
   * Anything else needs the element restricted to one type, or sliced by type, first.
   * <p>
   * If wantThrowExceptions, that's a DefinitionException, otherwise it's an error, and the snapshot is still generated
   * (the children it's about won't be in it). Either way, the generic 'No match found' error isn't also given for
   * those children (#2596)
   */
  private void checkWalkIntoMultipleTypes(ElementDefinition outcome, String path, int start, int end) {
    if (outcome.getTypeList().size() < 2) {
      return;
    }
    boolean nonReference = false;
    for (ElementDefinition.TypeRefComponent t : outcome.getTypeList()) {
      if (!"Reference".equals(t.getWorkingCode())) {
        nonReference = true;
      }
    }
    if (!nonReference) {
      return;
    }
    int first = -1;
    for (int i = start; i < end && i < getDifferential().getElementList().size(); i++) {
      ElementDefinition ed = getDifferential().getElementList().get(i);
      if (!isExtensionChild(ed.getPath(), path)) {
        ed.setUserData(UserDataNames.SNAPSHOT_DIFF_ERROR_REPORTED, true);
        if (first == -1) {
          first = i;
        }
      }
    }
    if (first > -1) {
      String msg = profileUtilities.getContext().formatMessage(I18nConstants._HAS_CHILDREN__AND_MULTIPLE_TYPES__IN_PROFILE_, path, getDifferential().getElementList().get(first).getPath(), ProfileUtilities.typeCode(outcome.getTypeList()), getProfileName());
      profileUtilities.addMessage(new ValidationMessage(Source.ProfileValidator, ValidationMessage.IssueType.STRUCTURE, "StructureDefinition.differential.element["+first+"]", msg, IssueSeverity.ERROR));
    }
  }

  /**
   * whether childPath is extension or modifierExtension of the element at path, or under one of them. For a choice
   * element, the children may use the type specific name (value[x] -> valueQuantity.extension)
   */
  private boolean isExtensionChild(String childPath, String path) {
    String rest = null;
    if (childPath.startsWith(path + ".")) {
      rest = childPath.substring(path.length() + 1);
    } else if (path.endsWith("[x]")) {
      String stem = path.substring(0, path.length() - 3);
      if (childPath.startsWith(stem) && childPath.indexOf(".", stem.length()) > -1) {
        rest = childPath.substring(childPath.indexOf(".", stem.length()) + 1);
      }
    }
    if (rest == null) {
      return false;
    }
    return Utilities.existsInList(rest, "extension", "modifierExtension") || rest.startsWith("extension.") || rest.startsWith("modifierExtension.");
  }

  private ElementDefinition processSimplePathWithOneMatchingElementInDifferential(ElementDefinition currentBase, String currentBasePath, List<ElementDefinition> diffMatches, ProfilePathProcessorState cursors, MappingAssistant mapHelper, ElementDefinition slicerElement) {
    boolean fromSlicer = slicerElement != null;
    ElementDefinition res;
    ElementDefinition template = null;
    StructureDefinition templateSD = null;
    Map<String, String> typeProfileStatus = new HashMap<>(); // how much of each type profile's root has been merged into this element
    if (diffMatches.get(0).hasType() && "Reference".equals(diffMatches.get(0).getTypeList().get(0).getWorkingCode()) && !profileUtilities.isValidType(diffMatches.get(0).getTypeList().get(0), currentBase)) {
      if (!ProfileUtilities.isSuppressIgnorableExceptions()) {
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.VALIDATION_VAL_ILLEGAL_TYPE_CONSTRAINT, getUrl(), diffMatches.get(0).getPath(), diffMatches.get(0).getTypeList().get(0), currentBase.typeSummary()));
      }
    }
    String id = diffMatches.get(0).getId();
    String lid = profileUtilities.tail(id);
    boolean inheritedSlice = currentBase.hasSliceName() && currentBase.getSliceName().equals(diffMatches.get(0).getSliceName());
    if (!inheritedSlice) {
      checkNotImpliedSlice(diffMatches.get(0));
    }
    if (lid.contains("/") && !inheritedSlice) {
      // a new reslice: the template is the slice it reslices, from the snapshot so far. An inherited reslice is built
      // from itself, like any other inherited slice - building it from its parent slice lost its own cardinality 
      template = findReslicedSlice(diffMatches.get(0), id, lid); // if there isn't one, it's made as any other new slice is
      templateSD = template == null ? null : getSourceStructureDefinition();
    } else if (diffMatches.get(0).hasType()
      && diffMatches.get(0).getTypeList().size() == 1
      && diffMatches.get(0).getTypeList().get(0).hasProfile()
      && !"Reference".equals(diffMatches.get(0).getTypeList().get(0).getWorkingCode())
      && !(currentBase.getTypeList().get(0).hasProfile() && currentBase.getTypeList().get(0).getProfileList().get(0).primitiveValue().equals(diffMatches.get(0).getTypeList().get(0).getProfileList().get(0).primitiveValue()))) {
      CanonicalType firstTypeProfile = diffMatches.get(0).getTypeList().get(0).getProfileList().get(0);
      StructureDefinition firstTypeStructureDefinition = profileUtilities.getContext().fetchResource(StructureDefinition.class, firstTypeProfile.getValue(),
        ExtensionUtilities.getVersionResolutionRules(firstTypeProfile));
      XVerExtensionManager xver = profileUtilities.getXver();
      if (firstTypeStructureDefinition == null && xver.matchingUrl(firstTypeProfile.getValue())) {
        switch (xver.status(firstTypeProfile.getValue())) {
          case BadVersion:
            throw new FHIRException("Reference to invalid version in extension url " + firstTypeProfile.getValue());
          case Invalid:
            throw new FHIRException("Reference to invalid extension " + firstTypeProfile.getValue());
          case Unknown:
            throw new FHIRException("Reference to unknown extension " + firstTypeProfile.getValue());
          case Valid:
            firstTypeStructureDefinition = xver.getDefinition(firstTypeProfile.getValue());
            profileUtilities.generateSnapshot(profileUtilities.getContext().fetchTypeDefinition("Extension"), firstTypeStructureDefinition, firstTypeStructureDefinition.getUrl(), getWebUrl(), firstTypeStructureDefinition.getName());
        }
      }
      if (firstTypeStructureDefinition != null) {
        if (!firstTypeStructureDefinition.isGeneratingSnapshot()) { // can't do this check while generating
          if (!profileUtilities.isMatchingType(firstTypeStructureDefinition, diffMatches.get(0).getTypeList(), firstTypeProfile.getExtensionString(ExtensionDefinitions.EXT_PROFILE_ELEMENT))) {
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.VALIDATION_VAL_PROFILE_WRONGTYPE2, firstTypeStructureDefinition.getUrl(), diffMatches.get(0).getPath(), firstTypeStructureDefinition.getType(), firstTypeProfile.getValue(), diffMatches.get(0).getTypeList().get(0).getWorkingCode()));
          }
        }
        if (firstTypeStructureDefinition.isGeneratingSnapshot()) {
          // this is a special case, because we're only going to access the first element, and we can rely on the fact that it's already populated.
          // but we check anyway
          if (firstTypeStructureDefinition.getSnapshot().getElementFirstRep().isEmpty()) {
            throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ATTEMPT_TO_USE_A_SNAPSHOT_ON_PROFILE__AS__BEFORE_IT_IS_GENERATED, firstTypeStructureDefinition.getUrl(), "Source for first element"));
          }
        } else if (!firstTypeStructureDefinition.hasSnapshot()) {
          StructureDefinition sdb = profileUtilities.getContext().fetchResource(StructureDefinition.class, firstTypeStructureDefinition.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(firstTypeStructureDefinition.getBaseDefinitionElement()));
          if (sdb == null)
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNABLE_TO_FIND_BASE__FOR_, firstTypeStructureDefinition.getBaseDefinition(), firstTypeStructureDefinition.getUrl()));
          profileUtilities.checkNotGenerating(sdb, "an extension base");
          profileUtilities.generateSnapshot(sdb, firstTypeStructureDefinition, firstTypeStructureDefinition.getUrl(), (sdb.hasWebPath()) ? Utilities.extractBaseUrl(sdb.getWebPath()) : getWebUrl(), firstTypeStructureDefinition.getName());
        }
        ElementDefinition src;
        StructureDefinition srcSD = null;
        if (firstTypeProfile.hasExtension(ExtensionDefinitions.EXT_PROFILE_ELEMENT)) {
          src = null;
          String eid = firstTypeProfile.getExtensionString(ExtensionDefinitions.EXT_PROFILE_ELEMENT);
          for (ElementDefinition t : firstTypeStructureDefinition.getSnapshot().getElementList()) {
            if (eid.equals(t.getId())) {
              src = t;
              srcSD = firstTypeStructureDefinition;
            }
          }
          if (src == null) {
            if (firstTypeStructureDefinition.isGeneratingSnapshot()) {
              log.info("At this time the reference to " + eid + " cannot be handled - consult Grahame Grieve");
            } else if (Utilities.existsInList(currentBase.typeSummary(), "Extension", "Resource")) {
              throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNABLE_TO_FIND_ELEMENT__IN_, eid, firstTypeProfile.getValue()));
            }
          }
        } else {
          if (firstTypeStructureDefinition.getSnapshot().getElementList().isEmpty()) {
            throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.SNAPSHOT_IS_EMPTY, firstTypeStructureDefinition.getVersionedUrl(), "Source for first element"));
          } else {
            src = firstTypeStructureDefinition.getSnapshot().getElementList().get(0).copy(Base.COPY_DATA);
            srcSD = firstTypeStructureDefinition;
            if (!src.getPath().contains(".") && firstTypeStructureDefinition.getKind() == StructureDefinitionKind.RESOURCE) {
              // we can't migrate the constraints in this case, because the sense of %resource changes when the root resource
              // is treated as an element. The validator will enforce the constraint
              src.getConstraintList().clear(); // 
            }
          }
        }
        if (Utilities.existsInList(currentBase.typeSummary(), "Extension", "Resource")) {
          template = merge(src, slicerElement).setPath(currentBase.getPath());
          templateSD = srcSD;
          if (firstTypeStructureDefinition.getKind() == StructureDefinitionKind.RESOURCE) {
            // the root of a resource profile is used, but not its invariants (see above)
            typeProfileStatus.put(canonicalWithoutVersion(firstTypeProfile.getValue()), "partial");
          }
          template.setSliceName(null);
          // temporary work around
          if (!"Extension".equals(diffMatches.get(0).getTypeList().get(0).getCode())) {
            template.setMin(currentBase.getMin());
            template.setMax(currentBase.getMax());
          }
        }
      }
    }
    if (template == null) {
      if (!APPLY_PROPERTIES_FROM_SLICER || slicerElement == null || currentBase.hasContentReference()) {
        template = currentBase.copy(Base.COPY_DATA);
        templateSD = cursors.baseSource;
      } else {
        template = slicerElement.copy(Base.COPY_DATA);
        templateSD = cursors.baseSource;
        template.setPath(currentBase.getPath());
      }
    } else {
      // some of what's in currentBase overrides template
      template = profileUtilities.fillOutFromBase(template, APPLY_PROPERTIES_FROM_SLICER && slicerElement != null ? slicerElement : currentBase);
    }

    ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), template, templateSD, true);
    outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));

    res = outcome;
    profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
    if (diffMatches.get(0).hasSliceName()) {
      template = merge(currentBase, slicerElement);
      template = profileUtilities.updateURLs(getUrl(), getWebUrl(), template, cursors.baseSource, true);
      template.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), template.getPath(), getRedirector(), getContextPathSource()));

      checkToSeeIfSlicingExists(diffMatches.get(0), template);
      outcome.setSliceName(diffMatches.get(0).getSliceName());
      if (!diffMatches.get(0).hasMin()) {
        if ((slicing.elementDefinition == null || slicing.elementDefinition.getSlicing().getRules() != ElementDefinition.SlicingRules.CLOSED) && !currentBase.hasSliceName()) {
          if (!currentBasePath.endsWith("xtension.value[x]")) { // hack work around for problems with snapshots in official releases
            outcome.setMin(0);
          }
        } else if (slicing.elementDefinition != null && slicing.elementDefinition.getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED && slicing.slices.size() > 1) {
          // we have multiple slices, they share the min cardinality between them
          outcome.setMin(0);
        }
      }
    }
    ProfileUtilities.markExtensions(outcome, false, templateSD);
    StructureDefinition typeProfileForRoot = getTypeProfileForRootMerge(diffMatches.get(0), currentBase);
    if (typeProfileForRoot != null) {
      // the constraints on the root of the data type profile apply to this element too. This happens before the
      // differential is applied, since the differential overrides both the base and the type profile
      mergeTypeProfileRoot(outcome, typeProfileForRoot, getProfileName() + "." + outcome.getPath(), typeProfileStatus);
    }
    if (inheritedSlice) {
      outcome.setUserData(UserDataNames.SNAPSHOT_INHERITED_INLINE_EXTENSION, true); // constraining an existing slice - see checkExtensionDoco
    }
    profileUtilities.updateFromDefinition(outcome, diffMatches.get(0), getProfileName(), isTrimDifferential(), getUrl(), getSourceStructureDefinition(), getDerived(), diffPath(diffMatches.get(0)), mapHelper, fromSlicer, getObligationProfiles());
    outcome.clearUserData(UserDataNames.SNAPSHOT_INHERITED_INLINE_EXTENSION);
    markTypeProfileConstraints(outcome, currentBase, typeProfileStatus);
//          if (outcome.getPath().endsWith("[x]") && outcome.getTypeList().size() == 1 && !outcome.getTypeList().get(0).getCode().equals("*") && !diffMatches.get(0).hasSlicing()) // if the base profile allows multiple types, but the profile only allows one, rename it
//            outcome.setPath(outcome.getPath().substring(0, outcome.getPath().length()-3)+Utilities.capitalize(outcome.getTypeList().get(0).getCode()));
    if (!APPLY_PROPERTIES_FROM_SLICER && slicerElement != null && outcome.getMaxAsInt() > slicerElement.getMaxAsInt()) {
      outcome.setMaxElement(slicerElement.getMaxElement());
    }
    setSliceSlicing(outcome, currentBase.hasSliceName() ? currentBase : null, diffMatches.get(0));
    if (cursors.resultPathBase == null)
      cursors.resultPathBase = outcome.getPath();
    else if (!outcome.getPath().startsWith(cursors.resultPathBase))
      throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
    debugCheck(outcome);
    addToResult(outcome);
    cursors.baseCursor++;
    cursors.diffCursor = getDifferential().getElementList().indexOf(diffMatches.get(0)) + 1;
    if (getDiffLimit() >= cursors.diffCursor && outcome.getPath().contains(".") && (profileUtilities.isDataType(outcome.getTypeList()) || profileUtilities.isBaseResource(outcome.getTypeList()) || outcome.hasContentReference())) {  // don't want to do this for the root, since that's base, and we're already processing it
      if (profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), diffMatches.get(0).getPath() + ".") && !profileUtilities.baseWalksInto(cursors.base.getElementList(), cursors.baseCursor)) {
        if (outcome.getTypeList().size() > 1) {
          if (outcome.getPath().endsWith("[x]") && !diffMatches.get(0).getPath().endsWith("[x]")) {
            String en = profileUtilities.tail(outcome.getPath());
            String tn = profileUtilities.tail(diffMatches.get(0).getPath());
            String t = tn.substring(en.length() - 3);
            if (profileUtilities.isPrimitive(Utilities.uncapitalize(t)))
              t = Utilities.uncapitalize(t);
            List<ElementDefinition.TypeRefComponent> ntr = profileUtilities.getByTypeName(outcome.getTypeList(), t); // keep any additional information
            if (ntr.isEmpty())
              ntr.add(new ElementDefinition.TypeRefComponent().setCode(t));
            outcome.getTypeList().clear();
            outcome.getTypeList().addAll(ntr);
          }
        }
        int start = cursors.diffCursor;
        while (cursors.diffCursor <= getDiffLimit() && getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), diffMatches.get(0).getPath() + "."))
          cursors.diffCursor++;
        checkWalkIntoMultipleTypes(outcome, diffMatches.get(0).getPath(), start, cursors.diffCursor);
        if (outcome.hasContentReference()) {
          ProfileUtilities.ElementDefinitionResolution target = profileUtilities.getElementById(getSourceStructureDefinition(), cursors.base.getElementList(), outcome.getContentReferenceElement());
          if (target == null)
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNABLE_TO_RESOLVE_REFERENCE_TO_, outcome.getContentReference()));
          profileUtilities.replaceFromContentReference(outcome, target.getElement());
          if (target.getSource() != getSourceStructureDefinition()) {
            var base = target.getSource().getSnapshot();
            int newBaseCursor = base.getElementList().indexOf(target.getElement()) + 1;
            int newBaseLimit = newBaseCursor;
            while (newBaseLimit < base.getElementList().size() && base.getElementList().get(newBaseLimit).getPath().startsWith(target.getElement().getPath() + "."))
              newBaseLimit++;

            ProfilePathProcessorState ncursors = new ProfilePathProcessorState(target.getSource(), base, newBaseCursor, start - 1, cursors.contextName, cursors.resultPathBase);
            this
              .incrementDebugIndent()
              .withBaseLimit(newBaseLimit - 1)
              .withDiffLimit(cursors.diffCursor - 1)
              .withContextPathSource(target.getElement().getPath())
              .withContextPathTarget(diffMatches.get(0).getPath()).withRedirector(profileUtilities.redirectorStack(getRedirector(), outcome, currentBasePath))
              .withSourceStructureDefinition(target.getSource())
              .withSlicing(new PathSlicingParams())
              .processPaths(ncursors, mapHelper, null);
          } else {
            final int newBaseCursor = cursors.base.getElementList().indexOf(target.getElement()) + 1;
            int newBaseLimit = newBaseCursor;
            while (newBaseLimit < cursors.base.getElementList().size() && cursors.base.getElementList().get(newBaseLimit).getPath().startsWith(target.getElement().getPath() + "."))
              newBaseLimit++;

            ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, newBaseCursor, start - 1, cursors.contextName, cursors.resultPathBase);
            this
              .incrementDebugIndent()
              .withBaseLimit(newBaseLimit - 1)
              .withDiffLimit(cursors.diffCursor - 1)
              .withContextPathSource(target.getElement().getPath())
              .withContextPathTarget(diffMatches.get(0).getPath())
              .withRedirector(profileUtilities.redirectorStack(getRedirector(), outcome, currentBasePath))
              .withSlicing(new PathSlicingParams())
              .processPaths(ncursors, mapHelper, null);
          }
        } else {
          StructureDefinition dt = null;
          TypeRefComponent tr = null;
          if (outcome.getTypeList().size() > 1) {
            Set<String> types = new HashSet<>();
            for (TypeRefComponent t : outcome.getTypeList()) {
              types.add(t.getCode());
            }
            if (types.size() == 1) {
              tr = outcome.getTypeFirstRep();
            } else {
              dt = profileUtilities.getProfileForDataType("Element");
            }
          } else {
            tr = outcome.getTypeFirstRep();
          }
          if (dt == null) {
            if (tr.getProfileList().size() > 1) {
              dt = profileUtilities.getContext().fetchTypeDefinition(tr.getWorkingCode());
            } else {
              dt = profileUtilities.getProfileForDataType(tr, getWebUrl(), getDerived());
            }
          }
          if (dt == null)
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants._HAS_CHILDREN__FOR_TYPE__IN_PROFILE__BUT_CANT_FIND_TYPE, diffMatches.isEmpty() ? "??" : diffMatches.get(0).getPath(), getDifferential().getElementList().get(cursors.diffCursor).getPath(), ProfileUtilities.typeCode(outcome.getTypeList()), getProfileName()));
          cursors.contextName = dt.getUrl();

          this
            .incrementDebugIndent()
            .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
            .withDiffLimit(cursors.diffCursor - 1)
            .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
            .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, 0))
            .withContextPathSource(diffMatches.get(0).getPath()).withContextPathTarget(outcome.getPath()).withRedirector(new ArrayList<ElementRedirection>())
            .withSlicing(new PathSlicingParams()).  /* starting again on the data type, but skip the root */
            processPaths(new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
            cursors.contextName, cursors.resultPathBase), mapHelper, null);
        }
      }
    }
    return res;
  }

  /**
   * If the differential element gives the element a data type profile (and the base doesn't already have it),
   * return that profile, with a snapshot, so its root can be merged into the element. Otherwise null
   */
  private StructureDefinition getTypeProfileForRootMerge(ElementDefinition diffItem, ElementDefinition base) {
    if (diffItem.getTypeList().size() != 1 || diffItem.getTypeList().get(0).getProfileList().size() != 1) {
      return null;
    }
    CanonicalType profile = diffItem.getTypeList().get(0).getProfileList().get(0);
    if (profile.hasExtension(ExtensionDefinitions.EXT_PROFILE_ELEMENT)) {
      return null;
    }
    if (baseHasProfile(base, profile.getValue())) {
      return null; // already in the base, so already merged
    }
    StructureDefinition sd = profileUtilities.getContext().fetchResource(StructureDefinition.class, profile.getValue(), ExtensionUtilities.getVersionResolutionRules(profile));
    if (sd == null || !isDataTypeProfile(sd)) {
      return null;
    }
    if (!sd.hasSnapshot() && !sd.isGeneratingSnapshot()) {
      StructureDefinition sdb = profileUtilities.getContext().fetchResource(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement()));
      if (sdb == null) {
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNABLE_TO_FIND_BASE__FOR_, sd.getBaseDefinition(), sd.getUrl()));
      }
      profileUtilities.checkNotGenerating(sdb, "a data type profile base");
      profileUtilities.generateSnapshot(sdb, sd, sd.getUrl(), (sdb.hasWebPath()) ? Utilities.extractBaseUrl(sdb.getWebPath()) : getWebUrl(), sd.getName());
    }
    return sd.getSnapshot().getElementList().isEmpty() ? null : sd;
  }

  private void mergeTypeProfileRoot(ElementDefinition outcome, StructureDefinition typeProfile, String path, Map<String, String> typeProfileStatus) {
    ElementDefinition before = outcome.copy(Base.COPY_DATA);
    TypeProfileRootMerger merger = new TypeProfileRootMerger(profileUtilities.getContext());
    List<ValidationMessage> msgs = merger.merge(outcome, typeProfile, path);
    for (ValidationMessage vm : msgs) {
      profileUtilities.addMessage(vm);
    }
    // anything reported means something wasn't merged (a conflict, or a value that couldn't be compared), and the
    // merger may also have left something out (e.g. a different required binding). If it left something out and
    // nothing at all was merged, then none of the type profile's root is represented in the element
    String status;
    if (msgs.isEmpty() && merger.isComplete()) {
      status = "full";
    } else if (msgs.isEmpty() && Base.compareDeep(before, outcome, false)) {
      status = "none";
    } else {
      status = "partial";
    }
    typeProfileStatus.put(canonicalWithoutVersion(typeProfile.getUrl()), status);
  }

  /**
   * Record, on each type profile of the element (other than extensions), how much of its root has been merged into
   * the element (see ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS): what was done here, or else what was done in
   * the base if the profile came from there, or else nothing ('none')
   */
  private void markTypeProfileConstraints(ElementDefinition outcome, ElementDefinition base, Map<String, String> typeProfileStatus) {
    for (TypeRefComponent tr : outcome.getTypeList()) {
      if ("Extension".equals(tr.getWorkingCode())) {
        continue;
      }
      for (CanonicalType ct : tr.getProfileList()) {
        if (!ct.hasExtension(ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS)) {
          String url = canonicalWithoutVersion(ct.getValue());
          String status;
          if (typeProfileStatus.containsKey(url)) {
            status = typeProfileStatus.get(url);
          } else {
            CanonicalType bct = findProfile(base, url);
            // from the base: whatever was recorded there (possibly nothing, e.g. core definitions)
            status = bct != null ? bct.getExtensionString(ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS) : "none";
          }
          if (status != null) {
            ct.addExtension(ExtensionDefinitions.EXT_TYPE_PROFILE_CONSTRAINTS, new CodeType(status));
          }
        }
      }
    }
  }

  private CanonicalType findProfile(ElementDefinition base, String url) {
    if (base != null) {
      for (TypeRefComponent tr : base.getTypeList()) {
        for (CanonicalType ct : tr.getProfileList()) {
          if (url != null && url.equals(canonicalWithoutVersion(ct.getValue()))) {
            return ct;
          }
        }
      }
    }
    return null;
  }

  /**
   * true if the base element already has this type profile. The version is ignored: a base loaded from another
   * version of FHIR carries versioned canonicals (e.g. SimpleQuantity|4.0.1) where the differential usually doesn't
   */
  private boolean baseHasProfile(ElementDefinition base, String profile) {
    String p = canonicalWithoutVersion(profile);
    for (TypeRefComponent tr : base.getTypeList()) {
      for (CanonicalType ct : tr.getProfileList()) {
        if (p != null && p.equals(canonicalWithoutVersion(ct.getValue()))) {
          return true;
        }
      }
    }
    return false;
  }

  private String canonicalWithoutVersion(String url) {
    return url == null || !url.contains("|") ? url : url.substring(0, url.indexOf("|"));
  }

  /**
   * true if this is a profile on a data type (not an extension, a resource or a logical model), so the
   * constraints on its root get merged into the element that uses it
   */
  private boolean isDataTypeProfile(StructureDefinition sd) {
    return (sd.getKind() == StructureDefinitionKind.COMPLEXTYPE || sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE)
        && sd.getDerivation() == StructureDefinition.TypeDerivationRule.CONSTRAINT
        && !"Extension".equals(sd.getType());
  }

  private ElementDefinition merge(ElementDefinition src, ElementDefinition slicer) {
    if (slicer != null && APPLY_PROPERTIES_FROM_SLICER) {
      ElementDefinition res = slicer.copy(Base.COPY_DATA);
      if (src.getMin() > res.getMin()) {
        res.setMinElement(src.getMinElement().copy(Base.COPY_DATA));
      }
      if (src.getMaxAsInt() < res.getMaxAsInt()) {
        res.setMaxElement(src.getMaxElement());
      }
      return res;
    } else {
      return src.copy(Base.COPY_DATA);
    }
  }

  private void checkToSeeIfSlicingExists(ElementDefinition ed, ElementDefinition template) {
    List<ElementDefinition> ss = result.getElementList();
    int i = ss.size() - 1;
    ElementDefinition m = null;

    while (i >= 0) {
      ElementDefinition t = ss.get(i);
      if (pathsMatch(t.getPath(), ed.getPath())) {
        if (t.hasSlicing() || t.hasSliceName() || t.getPath().endsWith("[x]")) {
          m = t;
          break;
        }
      }
      // stop once we've gone back above the level of ed. This has to compare depth, not length: the children of a
      // choice element (e.g. value[x].id) can have shorter paths than the renamed choice (valueQuantity), and stopping
      // there missed the slicer that was already added, so a second one was added
      if (pathDepth(t.getPath()) < pathDepth(ed.getPath())) {
        break;
      }
      i--;
    }
    if (m == null) {
      if (template.getPath().endsWith(".extension")) {
        template.getSlicing().setRules(SlicingRules.OPEN);
        template.getSlicing().setOrdered(false);
        template.getSlicing().addDiscriminator().setType(DiscriminatorType.VALUE).setPath("url");
        addToResult(template);
      } else if (isJumpingIntoTypeSlicing(ed, template)) {
        template.getSlicing().setRules(SlicingRules.CLOSED);
        template.getSlicing().setOrdered(false);
        template.getSlicing().addDiscriminator().setType(DiscriminatorType.TYPE).setPath("$this");
        addToResult(template);
//        log.error("checkToSeeIfSlicingExists: "+ed.getPath()+":"+ed.getSliceName()+" is not sliced");
      }
    }
  }

  private int pathDepth(String path) {
    return Utilities.charCount(path, '.');
  }

  private boolean isJumpingIntoTypeSlicing(ElementDefinition ed, ElementDefinition template) {
    return template.getPath().endsWith("[x]") && !template.hasSliceName() && !template.hasSlicing() && ed.hasSliceName() && ed.getTypeList().size() > 0;
  }

  private boolean pathsMatch(String path1, String path2) {
    String[] p1 = path1.split("\\.");
    String[] p2 = path2.split("\\.");
    if (p1.length != p2.length) {
      return false;
    }
    for (int i = 0; i < p1.length; i++) {
      String pp1 = p1[i];
      String pp2 = p2[i];
      if (!pp1.equals(pp2)) {
        if (pp1.endsWith("[x]")) {
          if (!pp2.startsWith(pp1.substring(0, pp1.length() - 3))) {
            return false;
          }
        } else if (pp2.endsWith("[x]")) {
          if (!pp1.startsWith(pp2.substring(0, pp2.length() - 3))) {
            return false;
          }

        } else {
          return false;
        }
      }
    }
    return true;
  }

  private int indexOfFirstNonChild(StructureDefinition.StructureDefinitionSnapshotComponent base, ElementDefinition currentBase, int i, int baseLimit) {
    int index = base.getElementList().indexOf(currentBase);
    if (index == -1) {
      return baseLimit + 1; // though this is an error condition
    } else if (index == baseLimit - 1) {
      return baseLimit + 1; // should be baseLimit?
    } else {
      index++;
      while (index < baseLimit && index < base.getElementList().size()) {
        String path = base.getElementList().get(index).getPath();
        if (!path.startsWith(currentBase.getPath() + ".")) {
          return index+1;
        }
        index++;
      }
      return baseLimit + 1; // hould be baseLimit?
    }
  }

  private boolean baseHasChildren(StructureDefinition.StructureDefinitionSnapshotComponent base, ElementDefinition ed) {
    int index = base.getElementList().indexOf(ed);
    if (index == -1 || index >= base.getElementList().size()-1)
      return false;
    String p = base.getElementList().get(index+1).getPath();
    return isChildOf(p, ed.getPath());
  }


  private boolean isChildOf(String sub, String focus) {
    if (focus.endsWith("[x]")) {
      focus = focus.substring(0, focus.length()-3);
      return sub.startsWith(focus);
    } else 
      return sub.startsWith(focus+".");
  }


  private void processSimplePathWithEmptyDiffMatches(ElementDefinition currentBase, String currentBasePath, List<ElementDefinition> diffMatches, ProfilePathProcessorState cursors, MappingAssistant mapHelper) {
    ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), currentBase.copy(Base.COPY_DATA), cursors.baseSource, true);
    outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
    profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
    profileUtilities.updateConstraintSources(outcome, getSourceStructureDefinition().getUrl());
    profileUtilities.checkExtensions(outcome);
    ProfileUtilities.markExtensions(outcome, false, cursors.baseSource);
    profileUtilities.updateFromObligationProfiles(outcome, getObligationProfiles());
    profileUtilities.updateURLs(url, webUrl, outcome, cursors.baseSource, true);
    profileUtilities.markDerived(outcome);
    if (cursors.resultPathBase == null)
      cursors.resultPathBase = outcome.getPath();
    else if (!outcome.getPath().startsWith(cursors.resultPathBase))
      throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH__OUTCOMEGETPATH___RESULTPATHBASE__, outcome.getPath(), cursors.resultPathBase));
    debugCheck(outcome);
    addToResult(outcome);
    if (profileUtilities.hasInnerDiffMatches(getDifferential(), currentBasePath, cursors.diffCursor, diffLimit, cursors.base.getElementList(), true)) {
      // well, the profile walks into this, so we need to as well
      // did we implicitly step into a new type?
      if (baseHasChildren(cursors.base, currentBase)) { // not a new type here
        int newBaseLimit = cursors.baseCursor+1;
        while (newBaseLimit < cursors.base.getElementList().size() && cursors.base.getElementList().get(newBaseLimit).getPath().startsWith(cursors.base.getElementList().get(cursors.baseCursor).getPath() + ".")) {
          newBaseLimit++;
        }

        ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor + 1, cursors.diffCursor, cursors.contextName, cursors.resultPathBase);
        this.incrementDebugIndent()
          .withSlicing(new PathSlicingParams())
          .withBaseLimit(newBaseLimit-1)
          .processPaths(ncursors, mapHelper, null);//TODO - fix
        cursors.baseCursor = newBaseLimit-1; // indexOfFirstNonChild(cursors.base, currentBase, cursors.baseCursor + 1, baseLimit) - 1; // will get +1 below
        cursors.diffCursor = ncursors.diffCursor;
      } else {
        if (outcome.getTypeList().size() == 0 && !outcome.hasContentReference()) {
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants._HAS_NO_CHILDREN__AND_NO_TYPES_IN_PROFILE_, currentBasePath, getDifferential().getElementList().get(cursors.diffCursor).getPath(), getProfileName()));
        }
        if (!profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), currentBasePath + ".")) {
          cursors.diffCursor++;
        }
        int start = cursors.diffCursor;
        while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), currentBasePath + "."))
          cursors.diffCursor++;
        checkWalkIntoMultipleTypes(outcome, currentBasePath, start, cursors.diffCursor);
        if (outcome.hasContentReference()) {
          ProfileUtilities.ElementDefinitionResolution tgt = profileUtilities.getElementById(getSourceStructureDefinition(), cursors.base.getElementList(), outcome.getContentReferenceElement());
          if (tgt == null)
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNABLE_TO_RESOLVE_REFERENCE_TO_, outcome.getContentReference()));
          profileUtilities.replaceFromContentReference(outcome, tgt.getElement());
          if (tgt.getSource() != getSourceStructureDefinition()) {
            cursors.base = tgt.getSource().getSnapshot();
            int newBaseCursor = cursors.base.getElementList().indexOf(tgt.getElement()) + 1;
            int newBaseLimit = newBaseCursor;
            while (newBaseLimit < cursors.base.getElementList().size() && cursors.base.getElementList().get(newBaseLimit).getPath().startsWith(tgt.getElement().getPath() + "."))
              newBaseLimit++;

              ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, newBaseCursor, start - 1, cursors.contextName, cursors.resultPathBase);
              this
                .incrementDebugIndent()
                .withBaseLimit(newBaseLimit - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withContextPathSource(tgt.getElement().getPath())
                .withContextPathTarget(diffMatches.get(0).getPath())
                .withRedirector(profileUtilities.redirectorStack(getRedirector(), outcome, currentBasePath))
                .withSourceStructureDefinition(tgt.getSource())
                .withSlicing(new PathSlicingParams())
                .processPaths(ncursors, mapHelper, null);
          } else {
            int newBaseCursor = cursors.base.getElementList().indexOf(tgt.getElement()) + 1;
            int newBaseLimit = newBaseCursor;
            while (newBaseLimit < cursors.base.getElementList().size() && cursors.base.getElementList().get(newBaseLimit).getPath().startsWith(tgt.getElement().getPath() + "."))
              newBaseLimit++;

              ProfilePathProcessorState ncursors = new ProfilePathProcessorState(cursors.baseSource, cursors.base, newBaseCursor, start, cursors.contextName, cursors.resultPathBase);
              this
                .incrementDebugIndent()
                .withBaseLimit(newBaseLimit - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withContextPathSource(tgt.getElement().getPath())
                .withContextPathTarget(outcome.getPath())
                .withRedirector(profileUtilities.redirectorStack(getRedirector(), outcome, currentBasePath)).withSlicing(new PathSlicingParams())
                .processPaths(ncursors, mapHelper, null);
          }
        } else {
          StructureDefinition dt = outcome.getTypeList().size() > 1 ? profileUtilities.getContext().fetchTypeDefinition("Element") : profileUtilities.getProfileForDataType(outcome.getTypeList().get(0), getWebUrl(), getDerived());
          if (dt == null) {
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNKNOWN_TYPE__AT_, outcome.getTypeList().get(0), currentBasePath));
          }
          cursors.contextName = dt.getUrl();
          if (getRedirector() == null || getRedirector().isEmpty()) {
            /* starting again on the data type, but skip the root */
            ProfilePathProcessorState ncursors = new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
                      cursors.contextName, cursors.resultPathBase);
              this
                .incrementDebugIndent()
                .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
                .withContextPathSource(currentBasePath)
                .withContextPathTarget(outcome.getPath())
                .withSlicing(new PathSlicingParams())
                .processPaths(ncursors, mapHelper, null);
          } else {
            ProfilePathProcessorState ncursors2 =    /* starting again on the data type, but skip the root */
                new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
                    cursors.contextName, cursors.resultPathBase);
              this
                .incrementDebugIndent()
                .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
                .withContextPathSource(currentBasePath)
                .withContextPathTarget( outcome.getPath())
                .withRedirector(profileUtilities.redirectorStack(getRedirector(), currentBase, currentBasePath)).withSlicing(new PathSlicingParams())
                .processPaths(ncursors2, mapHelper, null);
          }
        }
      }
    }
    cursors.baseCursor++;
  }

  private void processPathWithSlicedBase(
    ElementDefinition currentBase,
    String currentBasePath,
    List<ElementDefinition> diffMatches, List<TypeSlice> typeList,
    final ProfilePathProcessorState cursors, MappingAssistant mapHelper
  ) {
    // the item is already sliced in the base profile.
    // here's the rules
    //  1. irrespective of whether the slicing is ordered or not, the definition order must be maintained
    //  2. slice element names have to match.
    //  3. new slices must be introduced at the end
    // corallory: you can't re-slice existing slices. is that ok?

    // we're going to need this:
    String path = currentBase.getPath();

    if (diffMatches.isEmpty()) {
      processPathWithSlicedBaseAndEmptyDiffMatches(currentBase, currentBasePath, diffMatches, cursors, path, mapHelper);
    }
    else if (profileUtilities.diffsConstrainTypes(diffMatches, currentBasePath, typeList))
    {
      processPathWithSlicedBaseWhereDiffsConstrainTypes(currentBasePath, diffMatches, typeList, cursors, mapHelper);
    }
    else
    {
      processPathWithSlicedBaseDefault(currentBase, currentBasePath, diffMatches, cursors, path, mapHelper);
    }
  }

  private void processPathWithSlicedBaseDefault(ElementDefinition currentBase, String currentBasePath, List<ElementDefinition> diffMatches, ProfilePathProcessorState cursors, String path, MappingAssistant mapHelper) {
    // first - check that the slicing is ok
    boolean closed = currentBase.getSlicing().getRules() == ElementDefinition.SlicingRules.CLOSED;
    int diffpos = 0;
    // the first of the elements in the differential is the slicer, unless it's a slice. A slice with a slicing used to be taken
    // for the slicer, and its slicing for the slicing of the slicer
    boolean slicerInDiff = !diffMatches.get(0).hasSliceName();
    if (!slicerInDiff) {
      // the differential doesn't restate the slicer. A slice that restates the slicing of the slicer says nothing, and nothing is
      // said about it. A slice with any other slicing is being resliced, wherever it comes in the slices. Reslicing is confusing
      // enough that the differential has to show both slicings: that's an error, and the generation goes on (#2596), with the
      // slicing kept as the reslicing of the slice (see setSliceSlicing)
      checkSliceSlicingsHaveSlicer(diffMatches, currentBase.getSlicing());
    }
    if (slicerInDiff && diffMatches.get(0).hasSlicing()) { // it might be null if the differential doesn't want to say anything about slicing
//            if (!isExtension)
//              diffpos++; // if there's a slice on the first, we'll ignore any content it has
      ElementDefinition.ElementDefinitionSlicingComponent dSlice = diffMatches.get(0).getSlicing();
      ElementDefinition.ElementDefinitionSlicingComponent bSlice = currentBase.getSlicing();
      if (dSlice.hasOrderedElement() && bSlice.hasOrderedElement() && !profileUtilities.orderMatches(dSlice.getOrderedElement(), bSlice.getOrderedElement()))
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___ORDER___, ProfileUtilities.summarizeSlicing(dSlice), ProfileUtilities.summarizeSlicing(bSlice), path, cursors.contextName));
      if (!profileUtilities.discriminatorMatches(dSlice.getDiscriminatorList(), bSlice.getDiscriminatorList()))
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___DISCIMINATOR___, ProfileUtilities.summarizeSlicing(dSlice), ProfileUtilities.summarizeSlicing(bSlice), path, url));
      if (!currentBase.isChoice() && !profileUtilities.ruleMatches(dSlice.getRules(), bSlice.getRules()))
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.SLICING_RULES_ON_DIFFERENTIAL__DO_NOT_MATCH_THOSE_ON_BASE___RULE___, ProfileUtilities.summarizeSlicing(dSlice), ProfileUtilities.summarizeSlicing(bSlice), path, cursors.contextName));
    }
    ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), currentBase.copy(Base.COPY_DATA), cursors.baseSource, true);
    outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
    profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
    if (slicerInDiff) {
      profileUtilities.updateFromSlicing(outcome.getSlicing(), diffMatches.get(0).getSlicing());
      // a data type profile on the slicer (if it isn't already in the base): merge the constraints on its root (before the differential)
      Map<String, String> typeProfileStatus = new HashMap<>();
      StructureDefinition typeProfileForRoot = getTypeProfileForRootMerge(diffMatches.get(0), currentBase);
      if (typeProfileForRoot != null) {
        mergeTypeProfileRoot(outcome, typeProfileForRoot, getProfileName() + "." + outcome.getPath(), typeProfileStatus);
      }
      profileUtilities.updateFromDefinition(outcome, diffMatches.get(0), getProfileName(), closed, getUrl(), getSourceStructureDefinition(), getDerived(), diffPath(diffMatches.get(0)), mapHelper, false, getObligationProfiles()); // if there's no slice, we don't want to update the unsliced description
      markTypeProfileConstraints(outcome, currentBase, typeProfileStatus);
    } else {
      outcome.setUserData(UserDataNames.SNAPSHOT_auto_added_slicing, true);
    }
    
    ProfileUtilities.markExtensions(outcome, false, cursors.baseSource);
    debugCheck(outcome);
    addToResult(outcome);

    if (!diffMatches.get(0).hasSliceName()) { // it's not real content, just the slice
      diffpos++;
    }
    if (profileUtilities.hasInnerDiffMatches(getDifferential(), currentBasePath, cursors.diffCursor, getDiffLimit(), cursors.base.getElementList(), false)) {
      int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
      int ndx = getDifferential().getElementList().indexOf(diffMatches.get(0));
      int newDiffCursor = ndx + (slicerInDiff && diffMatches.get(0).hasSlicing() ? 1 : 0);
      int newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), ndx);
      if (newBaseLimit == cursors.baseCursor) {
        if (cursors.base.getElementList().get(cursors.baseCursor).getTypeList().size() != 1) {
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.DIFFERENTIAL_WALKS_INTO____BUT_THE_BASE_DOES_NOT_AND_THERE_IS_NOT_A_SINGLE_FIXED_TYPE_THE_TYPE_IS__THIS_IS_NOT_HANDLED_YET, currentBasePath, diffMatches.get(0).toString(), cursors.base.getElementList().get(cursors.baseCursor).typeSummary()));
        }
        StructureDefinition dt = profileUtilities.getProfileForDataType(cursors.base.getElementList().get(cursors.baseCursor).getTypeList().get(0), getWebUrl(), getDerived());
        if (dt == null) {
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.UNKNOWN_TYPE__AT_, outcome.getTypeList().get(0), diffMatches.get(0).getPath()));
        }
        cursors.contextName = dt.getUrl();
        while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), currentBasePath + "."))
          cursors.diffCursor++;
          ProfilePathProcessorState nc = new ProfilePathProcessorState(dt, dt.getSnapshot(), 1, newDiffCursor, cursors.contextName, cursors.resultPathBase);
          this
            .incrementDebugIndent()
            .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
            .withDiffLimit(newDiffLimit)
            .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
            .withContextPathSource(currentBasePath).withContextPathTarget(outcome.getPath())
            // a new structure (the data type), so a content reference we came through doesn't apply in it. Inheriting the
            // redirection mapped the data type's paths back onto the element we came from, and recursed forever (fhir-ig-publisher#1299)
            .withRedirector(new ArrayList<ElementRedirection>())
            .withSlicing(new PathSlicingParams())
            .processPaths(nc, mapHelper, null);
      } else {
        ProfilePathProcessorState nc = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor + 1, newDiffCursor,
            cursors.contextName, cursors.resultPathBase);
          this
            .incrementDebugIndent()
            .withBaseLimit(newBaseLimit)
            .withDiffLimit(newDiffLimit)
            .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, 0))
            .withSlicing(new PathSlicingParams())
            .processPaths(nc, mapHelper, null);
      }
//            throw new Error("Not done yet");
//          } else if (currentBase.getTypeList().get(0).getCode().equals("BackboneElement") && diffMatches.size() > 0 && diffMatches.get(0).hasSliceName()) {
    } else if (!currentBase.getTypeList().isEmpty() && currentBase.getTypeList().get(0).getCode().equals("BackboneElement")) {
      // We need to copy children of the backbone element before we start messing around with slices
      int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
      for (int i = cursors.baseCursor + 1; i <= newBaseLimit; i++) {
        outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), cursors.base.getElementList().get(i).copy(Base.COPY_DATA), cursors.baseSource, true);
        outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
        ProfileUtilities.markExtensions(outcome, false, sourceStructureDefinition);
        debugCheck(outcome);
        addToResult(outcome);
      }
    }

    // now, we have two lists, base and diff. we're going to work through base, looking for matches in diff.
    List<ElementDefinition> baseMatches = profileUtilities.getSiblings(cursors.base.getElementList(), currentBase);
    for (int baseIndex = 0; baseIndex < baseMatches.size(); baseIndex++) {
      ElementDefinition baseItem = baseMatches.get(baseIndex);
      cursors.baseCursor = cursors.base.getElementList().indexOf(baseItem);
      outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), baseItem.copy(Base.COPY_DATA), cursors.baseSource, true);
      profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
      outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
      setSliceSlicing(outcome, baseItem.hasSliceName() ? baseItem : null, null);
      ProfileUtilities.markExtensions(outcome, false, sourceStructureDefinition);
      if (!outcome.getPath().startsWith(cursors.resultPathBase))
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
      if (diffpos < diffMatches.size() && diffMatches.get(diffpos).hasSliceName() && diffMatches.get(diffpos).getSliceName().equals(outcome.getSliceName())) {
        // if there's a diff, we update the outcome with diff
        // no? updateFromDefinition(outcome, diffMatches.get(diffpos), profileName, closed, url);
        //then process any children
        int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
        int newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(diffpos));
        int newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
        // now we process the base scope repeatedly for each instance of the item in the differential list
        ProfilePathProcessorState nc = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor, cursors.contextName, cursors.resultPathBase);
          this
            .incrementDebugIndent()
            .withBaseLimit(newBaseLimit)
            .withDiffLimit(newDiffLimit)
            .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, diffpos))
            .withTrimDifferential(closed)
            .withSlicing(new PathSlicingParams(true, null, null))
            .processPaths(nc, mapHelper, null);
        // ok, done with that - now set the cursors for if this is the end
        cursors.baseCursor = newBaseLimit;
        cursors.diffCursor = newDiffLimit + 1;
        diffpos++;
      } else {
        debugCheck(outcome);
        addToResult(outcome);
        cursors.baseCursor++;
        // just copy any children on the base
        while (cursors.baseCursor < cursors.base.getElementList().size() && cursors.base.getElementList().get(cursors.baseCursor).getPath().startsWith(path) && !cursors.base.getElementList().get(cursors.baseCursor).getPath().equals(path)) {
          outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), cursors.base.getElementList().get(cursors.baseCursor).copy(Base.COPY_DATA), cursors.baseSource, true);
          outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
          if (!outcome.getPath().startsWith(cursors.resultPathBase))
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
          outcome.setUserData(UserDataNames.SNAPSHOT_BASE_PATH, outcome.getPath());
          outcome.setUserData(UserDataNames.SNAPSHOT_BASE_MODEL, getSourceStructureDefinition().getUrl());
          ProfileUtilities.markExtensions(outcome, false, sourceStructureDefinition);
          debugCheck(outcome);
          addToResult(outcome);
          cursors.baseCursor++;
        }
        //Lloyd - add this for test T15
        cursors.baseCursor--;
      }
      // new reslices of an inherited slice come straight after that slice and its inherited reslices, before the next
      // inherited sibling. Under a closed slicing they are left to the check below, which rejects them
      if (!closed && isLastOfSliceGroup(baseMatches, baseIndex)) {
        String group = sliceGroup(baseItem.getSliceName());
        while (diffpos < diffMatches.size() && isNewResliceOf(diffMatches.get(diffpos), group, baseMatches)) {
          processNewSlice(diffMatches.get(diffpos), currentBase, currentBasePath, cursors, mapHelper);
          diffpos++;
        }
      }
    }
    // finally, we process any remaining entries in diff, which are new (and which are only allowed if the base wasn't closed
    if (closed && diffpos < diffMatches.size()) {
      // this is a problem, unless we're on a polymorhpic type and we're going to constrain a slice that actually implicitly exists
      if (!currentBase.getPath().endsWith("[x]")) {
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.THE_BASE_SNAPSHOT_MARKS_A_SLICING_AS_CLOSED_BUT_THE_DIFFERENTIAL_TRIES_TO_EXTEND_IT_IN__AT__, getProfileName(), path, currentBasePath));
      }
    }
    if (diffpos != diffMatches.size()) {
      while (diffpos < diffMatches.size()) {
        ElementDefinition diffItem = diffMatches.get(diffpos);
        for (ElementDefinition baseItem : baseMatches)
          if (baseItem.getSliceName().equals(diffItem.getSliceName()))
            throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.NAMED_ITEMS_ARE_OUT_OF_ORDER_IN_THE_SLICE));

        processNewSlice(diffItem, currentBase, currentBasePath, cursors, mapHelper);
        diffpos++;
      }
    }
    cursors.baseCursor++;
  }

  /**
   * Builds a new slice from the differential and adds it, with its children, to the result. A reslice (phone/work) is
   * built from its parent slice (phone), which must already be in the result; any other new slice is built from what
   * the inherited slices were built from (see findSliceTemplate)
   */
  private void processNewSlice(ElementDefinition diffItem, ElementDefinition currentBase, String currentBasePath, ProfilePathProcessorState cursors, MappingAssistant mapHelper) {
    checkNotImpliedSlice(diffItem);
    String id = diffItem.getId();
    String lid = profileUtilities.tail(id);
    ElementDefinition template = currentBase;
    StructureDefinition templateSD = cursors.baseSource;
    SliceTemplate sliceTemplate = null;
    ElementDefinition resliced = lid.contains("/") ? findReslicedSlice(diffItem, id, lid) : null;
    if (resliced != null) {
      template = resliced;
      templateSD = getSourceStructureDefinition();
    } else {
      // the new slice is built from what the other slices were built from, not from the slicer (see findSliceTemplate)
      sliceTemplate = findSliceTemplate(cursors.baseSource, currentBase);
      if (sliceTemplate != null) {
        template = sliceTemplate.ed;
        templateSD = sliceTemplate.sd;
      }
    }
    ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), template.copy(Base.COPY_DATA), templateSD, true);
    if (sliceTemplate != null) {
      outcome.setPath(currentBase.getPath());
      outcome.setId(currentBase.getId());
      outcome.setSliceName(null);
    }
    //            outcome = updateURLs(url, diffItem.copy());
    outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
    profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
    setSliceSlicing(outcome, null, diffItem); // not from the template: for a reslice, that's the slice it reslices
    outcome.setMin(0); // we're in a slice, so it's only a mandatory if it's explicitly marked so
    if (!outcome.getPath().startsWith(cursors.resultPathBase))
      throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
    ProfileUtilities.markExtensions(outcome, false, sourceStructureDefinition);
    debugCheck(outcome);
    addToResult(outcome);
    // a data type profile on the new slice: merge the constraints on its root (before the differential, which overrides both)
    Map<String, String> typeProfileStatus = new HashMap<>();
    StructureDefinition typeProfileForRoot = getTypeProfileForRootMerge(diffItem, template);
    if (typeProfileForRoot != null) {
      mergeTypeProfileRoot(outcome, typeProfileForRoot, getProfileName() + "." + outcome.getPath() + ":" + diffItem.getSliceName(), typeProfileStatus);
    }
    profileUtilities.updateFromDefinition(outcome, diffItem, getProfileName(), isTrimDifferential(), getUrl(), getSourceStructureDefinition(), getDerived(), diffPath(diffItem), mapHelper, false, getObligationProfiles());
    if (profileUtilities.isExtension(currentBase)) {
      checkNewExtensionSlice(diffItem, outcome.getTypeList());
    }
    
    // do we need to pick up constraints from the type? (for data type profiles, that was done above)
    List<String> profiles = new ArrayList<>();
    for (TypeRefComponent tr : outcome.getTypeList()) {
      for (CanonicalType ct : tr.getProfileList()) {
        profiles.add(ct.getValueAsString());
      }
    }
    if (profiles.size() == 1) {
      StructureDefinition sdt = profileUtilities.getContext().fetchResource(StructureDefinition.class, profiles.get(0), VersionResolutionRules.defaultRule());
      if (sdt != null && !isDataTypeProfile(sdt)) {
        if (sdt.getKind() == StructureDefinitionKind.RESOURCE) {
          typeProfileStatus.put(canonicalWithoutVersion(profiles.get(0)), "partial"); // only the cardinality
        }
        ElementDefinition edt = sdt.getSnapshot().getElementFirstRep();
        if (edt.isMandatory() && !outcome.isMandatory()) {
          outcome.setMin(edt.getMin());
        }
        if (!edt.repeats() && outcome.repeats()) {
          outcome.setMax(edt.getMax());
        }
        // todo: should we consider other constraints?
        // throw new Error("Not handled yet: "+sdt.getVersionedUrl()+" / "+outcome.getPath()+":"+outcome.getSliceName());
      }
    }
    // more than one profile: any of them may apply, so nothing is merged (marked 'none' below)
    markTypeProfileConstraints(outcome, template, typeProfileStatus);
    cursors.diffCursor = getDifferential().getElementList().indexOf(diffItem) + 1;        
    // a new slice of a content reference has no type unless the differential states one. The differential can walk into it
    // either way, as it can in the profile that introduced the slicing, if the element that it refers to is found
    ProfileUtilities.ElementDefinitionResolution contentReferenceTarget = findContentReferenceTarget(sliceTemplate, currentBase);
    if ((!outcome.getTypeList().isEmpty() || contentReferenceTarget != null) && (/*outcome.getTypeList().get(0).getCode().equals("Extension") || */getDifferential().getElementList().size() > cursors.diffCursor) && outcome.getPath().contains(".")/* && isDataType(outcome.getTypeList())*/) {  // don't want to do this for the root, since that's base, and we're already processing it
      if (!profileUtilities.baseWalksInto(cursors.base.getElementList(), cursors.baseCursor)) {
        if (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), diffItem.getPath() + ".")) {
          if (outcome.getTypeList().size() > 1)
            for (ElementDefinition.TypeRefComponent t : outcome.getTypeList()) {
              if (!t.getCode().equals("Reference"))
                throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants._HAS_CHILDREN__AND_MULTIPLE_TYPES__IN_PROFILE_, diffItem.getPath(), getDifferential().getElementList().get(cursors.diffCursor).getPath(), ProfileUtilities.typeCode(outcome.getTypeList()), getProfileName()));
            }
          if (outcome.getTypeList().isEmpty() || Utilities.existsInList(outcome.getTypeList().get(0).getCode(), "Base", "Element", "BackboneElement")) {
            // the children come from the same place as the slice itself (see findSliceTemplate), if that's the same structure.
            // If the template is a content reference, the children are those of the element it refers to
            StructureDefinition childSource = cursors.baseSource;
            StructureDefinition.StructureDefinitionSnapshotComponent childBase = cursors.base;
            ElementDefinition childParent = currentBase;
            String contextPathSource = cursors.base.getElementList().get(0).getPath();
            String contextPathTarget = contextPathSource;
            boolean viaContentReference = false;
            if (sliceTemplate != null && sliceTemplate.ed.getPath().equals(currentBase.getPath())) {
              if (!hasChildren(sliceTemplate) && sliceTemplate.ed.hasContentReference()) {
                if (contentReferenceTarget != null) {
                  childSource = contentReferenceTarget.getSource();
                  childBase = contentReferenceTarget.getSource().getSnapshot();
                  childParent = contentReferenceTarget.getElement();
                  contextPathSource = contentReferenceTarget.getElement().getPath();
                  contextPathTarget = currentBase.getPath();
                  viaContentReference = true;
                  // the slice is expanded, so it takes the type and the invariants of the element it refers to in place of the
                  // content reference, like a slice in the profile that introduced the slicing
                  // (see processSimplePathWithOneMatchingElementInDifferential)
                  profileUtilities.replaceFromContentReference(outcome, contentReferenceTarget.getElement());
                }
              } else {
                childSource = sliceTemplate.sd;
                childBase = sliceTemplate.sd.getSnapshot();
                childParent = sliceTemplate.ed;
              }
            }
            int baseStart = childBase.getElementList().indexOf(childParent) + 1;
            int baseMax = baseStart + 1;
            while (baseMax < childBase.getElementList().size() && childBase.getElementList().get(baseMax).getPath().startsWith(childParent.getPath() + "."))
              baseMax++;
            int start = cursors.diffCursor;
            while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), diffItem.getPath() + "."))
              cursors.diffCursor++;
            ProfilePathProcessorState nc = new ProfilePathProcessorState(childSource, childBase, baseStart, start,
                cursors.contextName, cursors.resultPathBase);
            ProfilePathProcessor childProcessor = this.incrementDebugIndent().withBaseLimit(baseMax - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withProfileName(getProfileName() + profileUtilities.pathTail(List.of(diffItem), 0))
                .withContextPathSource(contextPathSource)
                .withContextPathTarget(contextPathTarget)
                .withSlicing(new PathSlicingParams());
            if (viaContentReference) {
              childProcessor = childProcessor.withRedirector(profileUtilities.redirectorStack(getRedirector(), outcome, currentBasePath));
            }
            if (childSource != getSourceStructureDefinition()) {
              childProcessor = childProcessor.withSourceStructureDefinition(childSource);
            }
            childProcessor.processPaths(nc, mapHelper, null);
          } else {
            StructureDefinition dt = profileUtilities.getProfileForDataType(outcome.getTypeList().get(0), getWebUrl(), getDerived());
            //                if (t.getCode().equals("Extension") && t.hasProfile() && !t.getProfileList().contains(":")) {
            // lloydfix                  dt =
            //                }
            if (dt == null)
              throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants._HAS_CHILDREN__FOR_TYPE__IN_PROFILE__BUT_CANT_FIND_TYPE, diffItem.getPath(), getDifferential().getElementList().get(cursors.diffCursor).getPath(), ProfileUtilities.typeCode(outcome.getTypeList()), getProfileName()));
            cursors.contextName = dt.getUrl();
            int start = cursors.diffCursor;
            while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), diffItem.getPath() + "."))
              cursors.diffCursor++;
            /* starting again on the data type, but skip the root */
            ProfilePathProcessorState nc = new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
                cursors.contextName, cursors.resultPathBase);
              this
                .incrementDebugIndent()
                .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
                .withDiffLimit(cursors.diffCursor - 1)
                .withWebUrl(profileUtilities.getWebUrl(dt, getWebUrl()))
                .withProfileName(getProfileName() + profileUtilities.pathTail(List.of(diffItem), 0))
                .withContextPathSource(diffItem.getPath()).withContextPathTarget(outcome.getPath())
                // The content-reference redirection has already been applied to these paths.
                .withRedirector(new ArrayList<ElementRedirection>()).withSlicing(new PathSlicingParams())
                .processPaths(nc, mapHelper, null);
          }
        }
      }
    }
    // if the slice is still a content reference, it can't have the type that the differential states for it (eld-5)
    if (outcome.hasContentReference() && outcome.hasType()) {
      outcome.getTypeList().clear();
    }
  }

  /**
   * The element that a new slice refers to, if the element that the slice is built from (see findSliceTemplate) is a
   * content reference with no children of its own. Returns null if it isn't, or if that element can't be found
   */
  private ProfileUtilities.ElementDefinitionResolution findContentReferenceTarget(SliceTemplate sliceTemplate, ElementDefinition currentBase) {
    if (sliceTemplate == null || !sliceTemplate.ed.getPath().equals(currentBase.getPath()) || !sliceTemplate.ed.hasContentReference() || hasChildren(sliceTemplate)) {
      return null;
    }
    return profileUtilities.getElementById(sliceTemplate.sd, sliceTemplate.sd.getSnapshot().getElementList(), sliceTemplate.ed.getContentReferenceElement());
  }

  /**
   * True if the element has children in the snapshot that it comes from
   */
  private boolean hasChildren(SliceTemplate sliceTemplate) {
    List<ElementDefinition> list = sliceTemplate.sd.getSnapshot().getElementList();
    int index = list.indexOf(sliceTemplate.ed);
    return index + 1 < list.size() && list.get(index + 1).getPath().startsWith(sliceTemplate.ed.getPath() + ".");
  }

  /**
   * True if the inherited slice at index is the last of its slice group: the slice itself and its inherited reslices,
   * which follow it directly
   */
  private boolean isLastOfSliceGroup(List<ElementDefinition> baseMatches, int index) {
    if (index + 1 >= baseMatches.size()) {
      return true;
    }
    String group = sliceGroup(baseMatches.get(index).getSliceName());
    return group == null || !group.equals(sliceGroup(baseMatches.get(index + 1).getSliceName()));
  }

  /**
   * The slice a slice name belongs to: phone for phone, phone/work and phone/work/mobile
   */
  private String sliceGroup(String sliceName) {
    if (sliceName == null) {
      return null;
    }
    return sliceName.contains("/") ? sliceName.substring(0, sliceName.indexOf("/")) : sliceName;
  }

  /**
   * True if the differential element is a reslice of the given inherited slice group that the base doesn't have yet
   */
  private boolean isNewResliceOf(ElementDefinition diffItem, String group, List<ElementDefinition> baseMatches) {
    if (group == null || !diffItem.hasSliceName() || !diffItem.getSliceName().startsWith(group + "/")) {
      return false;
    }
    for (ElementDefinition baseItem : baseMatches) {
      if (diffItem.getSliceName().equals(baseItem.getSliceName())) {
        return false;
      }
    }
    return true;
  }

  /**
   * The element that the slices of an inherited slicer are built from. The rules on a slicer apply to all its
   * slices, but they aren't copied into them, so the profile that introduced the slicing built its slices from the
   * element as it was before the slicing (see processSimplePathDefault). A slice added in a derived profile has to
   * be built from that same element, not from the slicer, or else it would pick up the slicer's rules when the
   * other slices don't. It's found by walking back through the base definitions until the element isn't sliced.
   * Returns null if it can't be found (e.g. a base has no snapshot), and then the slicer is used as it always was
   */
  private SliceTemplate findSliceTemplate(StructureDefinition sd, ElementDefinition slicer) {
    if (sd == null || !sd.hasSnapshot() || !sd.getSnapshot().getElementList().contains(slicer) || !slicer.hasId()) {
      return null;
    }
    StructureDefinition csd = sd;
    ElementDefinition ced = slicer;
    int depth = 0;
    while (ced.hasSlicing()) {
      if (csd.getDerivation() != TypeDerivationRule.CONSTRAINT) {
        return new SliceTemplate(csd, ced); // the slicing is part of the definition of the type itself
      }
      if (!csd.hasBaseDefinition() || depth++ > 50) {
        return null;
      }
      StructureDefinition psd = profileUtilities.getContext().fetchResource(StructureDefinition.class, csd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(csd.getBaseDefinitionElement()));
      SliceTemplate st = findElementById(psd, ced.getId(), 0);
      if (st == null) {
        return null;
      }
      csd = st.sd;
      ced = st.ed;
    }
    return new SliceTemplate(csd, ced);
  }

  /**
   * Find the element with the given id in the snapshot of sd. If it's not there, the element is inside a slice or a
   * data type that was introduced by the derived profile, and it was built from the unsliced element, which might
   * itself be in the snapshot of the data type (or data type profile)
   */
  private SliceTemplate findElementById(StructureDefinition sd, String id, int depth) {
    if (sd == null || !sd.hasSnapshot() || depth > 10) {
      return null;
    }
    List<ElementDefinition> list = sd.getSnapshot().getElementList();
    ElementDefinition ed = profileUtilities.getById(list, id);
    if (ed != null) {
      return new SliceTemplate(sd, ed);
    }
    String uid = unslicedId(id);
    ed = profileUtilities.getById(list, uid);
    if (ed != null) {
      return new SliceTemplate(sd, ed);
    }
    String[] parts = uid.split("\\."); //single literal character split
    for (int i = parts.length - 1; i > 0; i--) {
      ElementDefinition ped = profileUtilities.getById(list, String.join(".", Arrays.copyOfRange(parts, 0, i)));
      if (ped != null) {
        if (ped.getTypeList().size() != 1 || ped.getTypeList().get(0).getProfileList().size() > 1 || ped.hasContentReference()) {
          return null;
        }
        TypeRefComponent tr = ped.getTypeList().get(0);
        StructureDefinition tsd = tr.hasProfile()
          ? profileUtilities.getContext().fetchResource(StructureDefinition.class, tr.getProfileList().get(0).getValue(), ExtensionUtilities.getVersionResolutionRules(tr.getProfileList().get(0)))
          : profileUtilities.getContext().fetchTypeDefinition(tr.getWorkingCode());
        if (tsd == null) {
          return null;
        }
        return findElementById(tsd, tsd.getType() + "." + String.join(".", Arrays.copyOfRange(parts, i, parts.length)), depth + 1);
      }
    }
    return null;
  }

  private String unslicedId(String id) {
    StringBuilder b = new StringBuilder();
    for (String p : id.split("\\.")) { //single literal character split
      if (b.length() > 0) {
        b.append(".");
      }
      b.append(p.contains(":") ? p.substring(0, p.indexOf(":")) : p);
    }
    return b.toString();
  }

  private static class SliceTemplate {
    private final StructureDefinition sd;
    private final ElementDefinition ed;

    private SliceTemplate(StructureDefinition sd, ElementDefinition ed) {
      this.sd = sd;
      this.ed = ed;
    }
  }

  /**
   * Type slicing is always closed. When the slices don't cover every type that the element still allows, an
   * empty slice is added for each remaining type, so that closing the slicing doesn't exclude them. These
   * slices add no constraints of their own - each is a copy of the base element (not the slicer - the rules on
   * the slicer apply to all the slices anyway) restricted to the one type the slicer allows - and they are marked with ExtensionDefinitions.EXT_IMPLIED_TYPE_SLICE so that renderers can leave them out.
   * They are not inherited as such: when a profile is derived from this one, they're regenerated for
   * whatever types are still uncovered (see processPathWithSlicedBaseWhereDiffsConstrainTypes)
   */
  private void addImpliedTypeSlices(ElementDefinition slicer, ElementDefinition base, StructureDefinition baseSD, String currentBasePath, Set<String> missingTypes) {
    for (TypeRefComponent tr : slicer.getTypeList()) {
      if (missingTypes.contains(tr.getCode())) {
        ElementDefinition slice = profileUtilities.updateURLs(getUrl(), getWebUrl(), base.copy(Base.COPY_DATA), baseSD, true);
        profileUtilities.updateFromBase(slice, base, getSourceStructureDefinition().getUrl());
        slice.setPath(slicer.getPath());
        slice.setSlicing(null);
        slice.setSliceName(profileUtilities.rootName(currentBasePath) + Utilities.capitalize(tr.getCode()));
        if (slicer.hasId()) {
          slice.setId(slicer.getId() + ":" + slice.getSliceName());
        }
        slice.setMin(0);
        slice.getTypeList().clear();
        slice.getTypeList().add(tr.copy(Base.COPY_DATA));
        // the constraints on the base element that don't make sense for this type don't apply to it (e.g. a binding on a boolean)
        profileUtilities.removeInapplicableTypeConstraints(slice, true);
        slice.addExtension(ExtensionDefinitions.EXT_IMPLIED_TYPE_SLICE, new BooleanType(true));
        addToResult(slice);
      }
    }
  }

  public static boolean isImpliedTypeSlice(ElementDefinition ed) {
    return ed.hasExtension(ExtensionDefinitions.EXT_IMPLIED_TYPE_SLICE);
  }

  private boolean addToResult(ElementDefinition outcome) {    
    return getResult().getElementList().add(outcome);
  }

  private void debugCheck(ElementDefinition outcome) {
    if (outcome.getPath().startsWith("List.") && "http://nictiz.nl/fhir/StructureDefinition/Bundle-MedicationOverview".equals(url)) {
      log.debug("wrong!");
    }
  }

  private void processPathWithSlicedBaseWhereDiffsConstrainTypes(String currentBasePath, List<ElementDefinition> diffMatches, List<TypeSlice> typeList, ProfilePathProcessorState cursors, MappingAssistant mapHelper) {
    ElementDefinition impliedSliceBase = cursors.base.getElementList().get(cursors.baseCursor); // implied type slices are built from this, not from the slicer
    SliceTemplate impliedSliceTemplate = findSliceTemplate(cursors.baseSource, impliedSliceBase); // the base element is the inherited slicer - use what its slices were built from
    if (impliedSliceTemplate != null) {
      impliedSliceBase = impliedSliceTemplate.ed;
    }
    int start = 0;
    int newBaseLimit = profileUtilities.findEndOfElement(cursors.base, cursors.baseCursor);
    int newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(0));
    ElementDefinition elementToRemove = null;
    boolean shortCut = (!typeList.isEmpty() && typeList.get(0).type != null) || (diffMatches.get(0).hasSliceName() && !diffMatches.get(0).hasSlicing());
    // we come here whether they are sliced in the diff, or whether the short cut is used.
    if (shortCut) {
      // this is the short cut method, we've just dived in and specified a type slice.
      // in R3 (and unpatched R4, as a workaround right now...
      if (!VersionUtilities.isR4Plus(profileUtilities.getContext().getFHIRVersion()) || !profileUtilities.isNewSlicingProcessing()) { // newSlicingProcessing is a work around for editorial loop dependency
        // we insert a cloned element with the right types at the start of the diffMatches
        ElementDefinition ed = new ElementDefinition();
        ed.setPath(profileUtilities.determineTypeSlicePath(diffMatches.get(0).getPath(), currentBasePath));
        for (TypeSlice ts : typeList)
          ed.addType().setCode(ts.type);
        ed.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
        ed.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
        ed.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED);
        ed.getSlicing().setOrdered(false);
        diffMatches.add(0, ed);
        getDifferential().getElementList().add(newDiffCursor, ed);
        elementToRemove = ed;
      } else {
        // as of R4, this changed; if there's no slice, there's no constraint on the slice types, only one the type.
        // so the element we insert specifies no types (= all types) allowed in the base, not just the listed type.
        // see also discussion here: https://chat.fhir.org/#narrow/stream/179177-conformance/topic/Slicing.20a.20non-repeating.20element
        ElementDefinition ed = new ElementDefinition();
        ed.setPath(profileUtilities.determineTypeSlicePath(diffMatches.get(0).getPath(), currentBasePath));
        ed.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
        ed.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
        ed.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED);
        ed.getSlicing().setOrdered(false);
        diffMatches.add(0, ed);
        getDifferential().getElementList().add(newDiffCursor, ed);
        elementToRemove = ed;
      }
    }
    int newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
    // the first element is setting up the slicing

    if (diffMatches.get(0).getSlicing().hasOrdered()) {
      if (diffMatches.get(0).getSlicing().getOrdered()) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGORDERED__TRUE, currentBasePath, getUrl()));
      }
    }
    if (diffMatches.get(0).getSlicing().hasDiscriminator()) {
      if (diffMatches.get(0).getSlicing().getDiscriminatorList().size() != 1) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORCOUNT__1, currentBasePath, getUrl()));
      }
      if (diffMatches.get(0).getSlicing().getDiscriminatorFirstRep().getType() != ElementDefinition.DiscriminatorType.TYPE) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORTYPE__TYPE, currentBasePath, getUrl()));
      }
      if (!"$this".equals(diffMatches.get(0).getSlicing().getDiscriminatorFirstRep().getPath())) {
        throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__IN__TYPE_SLICING_WITH_SLICINGDISCRIMINATORPATH__THIS, currentBasePath, getUrl()));
      }
    }
    // check the slice names too while we're at it...
    for (TypeSlice ts : typeList) {
      if (ts.type != null) {
        String tn = profileUtilities.rootName(currentBasePath) + Utilities.capitalize(ts.type);
        if (!ts.defn.hasSliceName()) {
          ts.defn.setSliceName(tn);
        } else if (!ts.defn.getSliceName().equals(tn)) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_NAME_MUST_BE__BUT_IS_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.getSliceName()));
        }
        if (!ts.defn.hasType()) {
          ts.defn.addType().setCode(ts.type);
        } else if (ts.defn.getTypeList().size() > 1) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_FOR_TYPE__HAS_MORE_THAN_ONE_TYPE_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.typeSummary()));
        } else if (!ts.defn.getTypeList().get(0).getCode().equals(ts.type)) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.ERROR_AT_PATH__SLICE_FOR_TYPE__HAS_WRONG_TYPE_, (!Utilities.noString(getContextPathSource()) ? getContextPathSource() : currentBasePath), tn, ts.defn.typeSummary()));
        }
      }
    }

    // ok passed the checks.
    // copy the root diff, and then process any children it has
    ProfilePathProcessorState nc = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor, newDiffCursor,
        cursors.contextName, cursors.resultPathBase);
    ElementDefinition e =
      this
        .incrementDebugIndent()
        .withBaseLimit(newBaseLimit)
        .withDiffLimit(newDiffLimit)
        .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches,0))
        .withSlicing(new PathSlicingParams(true, null, currentBasePath))
        .processPaths(nc, mapHelper, null);
    if (e == null)
      throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.DID_NOT_FIND_TYPE_ROOT_, diffMatches.get(0).getPath()));
    // now set up slicing on the e (cause it was wiped by what we called.
    e.setSlicing(new ElementDefinition.ElementDefinitionSlicingComponent());
    e.getSlicing().addDiscriminator().setType(ElementDefinition.DiscriminatorType.TYPE).setPath("$this");
    e.getSlicing().setRules(ElementDefinition.SlicingRules.CLOSED); // type slicing is always closed; the differential might call it open, but that just means it's not constraining the slices it doesn't mention
    e.getSlicing().setOrdered(false);
    start++;

    String fixedType = null;
    List<BaseTypeSlice> baseSlices = profileUtilities.findBaseSlices(cursors.base, cursors.baseCursor);
    // implied type slices in the base are not inherited as such - they're regenerated below for whatever types are still uncovered
    List<BaseTypeSlice> realSlices = new ArrayList<>();
    Set<String> coveredTypes = new HashSet<>();
    for (BaseTypeSlice bs : baseSlices) {
      if (!isImpliedTypeSlice(bs.getDefn())) {
        realSlices.add(bs);
        if (bs.getType() != null) {
          coveredTypes.add(bs.getType());
        }
      }
    }
    // now process the siblings, which should each be type constrained - and may also have their own children. they may match existing slices
    // now we process the base scope repeatedly for each instance of the item in the differential list
    for (int i = start; i < diffMatches.size(); i++) {
      String type = profileUtilities.determineFixedType(diffMatches, fixedType, i);
      // our processing scope for the differential is the item in the list, and all the items before the next one in the list
      if (diffMatches.get(i).getMin() > 0) {
        if (diffMatches.size() > i + 1) {
          throw new FHIRException(profileUtilities.getContext().formatMessage(I18nConstants.INVALID_SLICING__THERE_IS_MORE_THAN_ONE_TYPE_SLICE_AT__BUT_ONE_OF_THEM__HAS_MIN__1_SO_THE_OTHER_SLICES_CANNOT_EXIST, diffMatches.get(i).getPath(), diffMatches.get(i).getSliceName()));
        }
        fixedType = type;
      }
      newDiffCursor = getDifferential().getElementList().indexOf(diffMatches.get(i));
      newDiffLimit = profileUtilities.findEndOfElement(getDifferential(), newDiffCursor);
      int sStart = cursors.baseCursor;
      int sEnd = newBaseLimit;
      if (type != null) {
        coveredTypes.add(type);
      }
      BaseTypeSlice bs = profileUtilities.chooseMatchingBaseSlice(realSlices, type);
      if (bs != null) {
        sStart = bs.getStart();
        sEnd = bs.getEnd();
        bs.setHandled(true);
      }
      ProfilePathProcessorState nc2 = new ProfilePathProcessorState(cursors.baseSource, cursors.base, sStart, newDiffCursor, cursors.contextName, cursors.resultPathBase);
      StructureDefinition sliceSource = null;
      if (bs == null && impliedSliceTemplate != null && impliedSliceTemplate.ed.getPath().equals(cursors.base.getElementList().get(cursors.baseCursor).getPath())) {
        // a new slice: it's built from what the other slices were built from, not from the slicer (see findSliceTemplate)
        int ti = impliedSliceTemplate.sd.getSnapshot().getElementList().indexOf(impliedSliceTemplate.ed);
        nc2 = new ProfilePathProcessorState(impliedSliceTemplate.sd, impliedSliceTemplate.sd.getSnapshot(), ti, newDiffCursor, cursors.contextName, cursors.resultPathBase);
        sEnd = profileUtilities.findEndOfElement(impliedSliceTemplate.sd.getSnapshot(), ti);
        sliceSource = impliedSliceTemplate.sd;
      }
      ProfilePathProcessor sliceProcessor = this
          .incrementDebugIndent()
          .withBaseLimit(sEnd)
          .withDiffLimit(newDiffLimit)
          .withProfileName(getProfileName() + profileUtilities.pathTail(diffMatches, i))
          .withSlicing(new PathSlicingParams(true, e, currentBasePath));
      if (sliceSource != null && sliceSource != getSourceStructureDefinition()) {
        sliceProcessor = sliceProcessor.withSourceStructureDefinition(sliceSource);
      }
      sliceProcessor.processPaths(nc2, mapHelper, null);
    }
    if (elementToRemove != null) {
      getDifferential().getElementList().remove(elementToRemove);
      newDiffLimit--;
    }
    if (fixedType != null) {
      for (Iterator<ElementDefinition.TypeRefComponent> iter = e.getTypeList().iterator(); iter.hasNext(); ) {
        ElementDefinition.TypeRefComponent tr = iter.next();
        if (!tr.getCode().equals(fixedType)) {
          iter.remove();
        }
      }
    }
    for (BaseTypeSlice bs : realSlices) {
      if (!bs.isHandled()) {
        // ok we gimme up a fake differential that says nothing, and run that against the slice.
        StructureDefinition.StructureDefinitionDifferentialComponent fakeDiff = new StructureDefinition.StructureDefinitionDifferentialComponent();
        fakeDiff.getElementFirstRep().setPath(bs.getDefn().getPath());
        ProfilePathProcessorState nc3 = new ProfilePathProcessorState(cursors.baseSource, cursors.base, bs.getStart(), 0, cursors.contextName, cursors.resultPathBase);
          this
            .incrementDebugIndent()
            .withDifferential(fakeDiff)
            .withBaseLimit(bs.getEnd())
            .withDiffLimit(0)
            .withProfileName(getProfileName() + profileUtilities.tail(bs.getDefn().getPath())).withSlicing(new PathSlicingParams(true, e, currentBasePath))
            .processPaths(nc3, mapHelper, null);

      }
    }
    if (!"0".equals(e.getMax())) {
      Set<String> missingTypes = profileUtilities.getListOfTypes(e);
      missingTypes.removeAll(coveredTypes);
      addImpliedTypeSlices(e, impliedSliceBase, impliedSliceTemplate != null ? impliedSliceTemplate.sd : cursors.baseSource, currentBasePath, missingTypes);
    }
    // ok, done with that - next in the base list. A base snapshot from an older generator can have a type slicer with
    // no slices under it (no implied type slices), and then the slicer's own scope is what has been dealt with (#2662)
    cursors.baseCursor = baseSlices.isEmpty() ? newBaseLimit + 1 : baseSlices.get(baseSlices.size() - 1).getEnd() + 1;
    cursors.diffCursor = newDiffLimit + 1;
    //throw new Error("not done yet - slicing / types @ "+cpath);
  }

  private void processPathWithSlicedBaseAndEmptyDiffMatches(ElementDefinition currentBase, String currentBasePath, List<ElementDefinition> diffMatches, ProfilePathProcessorState cursors, String path, MappingAssistant mapHelper) {
    if (profileUtilities.hasInnerDiffMatches(getDifferential(), path, cursors.diffCursor, getDiffLimit(), cursors.base.getElementList(), true)) {
      // so we just copy it in
      ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), currentBase.copy(Base.COPY_DATA), cursors.baseSource, true);
      outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
      profileUtilities.updateFromBase(outcome, currentBase, getSourceStructureDefinition().getUrl());
      profileUtilities.markDerived(outcome);
      if (cursors.resultPathBase == null)
        cursors.resultPathBase = outcome.getPath();
      else if (!outcome.getPath().startsWith(cursors.resultPathBase))
        throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH));
      debugCheck(outcome);
      addToResult(outcome);
      // the profile walks into this, so we need to as well
      // did we implicitly step into a new type?
      if (baseHasChildren(cursors.base, currentBase)) { // not a new type here
        ProfilePathProcessorState nc = new ProfilePathProcessorState(cursors.baseSource, cursors.base, cursors.baseCursor + 1, cursors.diffCursor, cursors.contextName, cursors.resultPathBase);
          this
            .incrementDebugIndent()
            .withSlicing(new PathSlicingParams())
            .processPaths(nc, mapHelper, null);
        cursors.baseCursor = indexOfFirstNonChild(cursors.base, currentBase, cursors.baseCursor, getBaseLimit());
      } else {
        StructureDefinition dt = profileUtilities.getTypeForElement(getDifferential(), cursors.diffCursor, getProfileName(), diffMatches, outcome, getWebUrl(), getDerived());
        cursors.contextName = dt.getUrl();
        int start = cursors.diffCursor;
        if (getDifferential().getElementList().get(cursors.diffCursor).getPath().equals(currentBasePath)) {
          cursors.diffCursor++;
        }
        while (getDifferential().getElementList().size() > cursors.diffCursor && profileUtilities.pathStartsWith(getDifferential().getElementList().get(cursors.diffCursor).getPath(), currentBasePath + ".")) {
          cursors.diffCursor++;
        }
        if (cursors.diffCursor > start) {
          /* starting again on the data type, but skip the root */
          ProfilePathProcessorState nc2 = new ProfilePathProcessorState(dt, dt.getSnapshot(), 1 /* starting again on the data type, but skip the root */, start,
              cursors.contextName, cursors.resultPathBase);
            this
              .incrementDebugIndent()
              .withBaseLimit(dt.getSnapshot().getElementList().size() - 1)
              .withDiffLimit(cursors.diffCursor - 1)
              .withWebUrl( profileUtilities.getWebUrl(dt, getWebUrl()))
              .withContextPathSource(currentBasePath)
              .withContextPathTarget(outcome.getPath()).withSlicing(new PathSlicingParams())
              .processPaths(nc2, mapHelper, null);
        }
      }
      cursors.baseCursor++;
    }
    else {
      // the differential doesn't say anything about this item
      // copy across the currentbase, and all of its children and siblings
      while (cursors.baseCursor < cursors.base.getElementList().size() && cursors.base.getElementList().get(cursors.baseCursor).getPath().startsWith(path)) {
        ElementDefinition outcome = profileUtilities.updateURLs(getUrl(), getWebUrl(), cursors.base.getElementList().get(cursors.baseCursor).copy(Base.COPY_DATA), cursors.baseSource, true);
        outcome.setPath(profileUtilities.fixedPathDest(getContextPathTarget(), outcome.getPath(), getRedirector(), getContextPathSource()));
        if (!outcome.getPath().startsWith(cursors.resultPathBase))
          throw new DefinitionException(profileUtilities.getContext().formatMessage(I18nConstants.ADDING_WRONG_PATH_IN_PROFILE___VS_, getProfileName(), outcome.getPath(), cursors.resultPathBase));
        debugCheck(outcome);
        ProfileUtilities.markExtensions(outcome, false, sourceStructureDefinition);
        // (the obligations that the profile inherits for this element: it is not in the differential, but it gets them all the same)
        profileUtilities.updateFromObligationProfiles(outcome, getObligationProfiles());
        addToResult(outcome); // so we just copy it in
        outcome.setUserData(UserDataNames.SNAPSHOT_BASE_MODEL, getSourceStructureDefinition().getUrl());
        outcome.setUserData(UserDataNames.SNAPSHOT_BASE_PATH, cursors.resultPathBase);
        cursors.baseCursor++;
      }
    }
  }

  private boolean oneMatchingElementInDifferential(boolean slicingDone, String path, List<ElementDefinition> diffMatches) {
    if (diffMatches.size() != 1) {
      return false;
    }
    if (slicingDone) {
      return true;
    }
    if (profileUtilities.isImplicitSlicing(diffMatches.get(0), path)) {
      return false;
    }
    return !(diffMatches.get(0).hasSlicing()
      || (profileUtilities.isExtension(diffMatches.get(0))
      && diffMatches.get(0).hasSliceName()));
  }


}
