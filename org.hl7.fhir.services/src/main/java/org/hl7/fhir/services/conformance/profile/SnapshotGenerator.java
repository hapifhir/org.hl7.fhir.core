package org.hl7.fhir.services.conformance.profile;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.TargetPageSet;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.context.IWorkerContextManager;
import org.hl7.fhir.services.context.IWorkerContextManager.ISnapshotGenerator;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Generates the snapshot for a structure definition that doesn't have one, working in the context it's given. This is
 * what a context uses to fill out the snapshots of the definitions it holds (see
 * IWorkerContextManager.getSnapshotGenerator()), and it's the one implementation: a host that has something to say
 * about how snapshots are built - the IG publisher, with its pages - registers one that carries its settings.
 *
 * It's immutable, and it keeps nothing between calls, so one instance can be shared by a context and its copies, and
 * called from several threads at once (each working in its own context: a definition that's getting a snapshot is not
 * shared yet).
 */
@Slf4j
public class SnapshotGenerator implements ISnapshotGenerator {

  private final List<String> suppressedMappings;
  private final Set<String> localFileNames;
  private final List<TargetPageSet> targetPageSets;

  public SnapshotGenerator() {
    this(null, null, null);
  }

  /**
   * @param suppressedMappings the uris of the mappings that are left out of the snapshots (may be null)
   * @param localFileNames the names of the pages of the host's own content (may be null). See ProfileUtilities.setLocalFileNames()
   * @param targetPageSets the pages of the other things that links might be to (may be null). See ProfileUtilities.getTargetPageSets()
   */
  public SnapshotGenerator(Collection<String> suppressedMappings, Collection<String> localFileNames, Collection<TargetPageSet> targetPageSets) {
    this.suppressedMappings = suppressedMappings == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(suppressedMappings));
    this.localFileNames = localFileNames == null ? null : Collections.unmodifiableSet(new HashSet<>(localFileNames));
    this.targetPageSets = targetPageSets == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(targetPageSets));
  }

  public List<String> getSuppressedMappings() {
    return suppressedMappings;
  }

  public Set<String> getLocalFileNames() {
    return localFileNames;
  }

  public List<TargetPageSet> getTargetPageSets() {
    return targetPageSets;
  }

  /**
   * Generate the snapshot for a definition using whatever generator the context has (see
   * IWorkerContextManager.getSnapshotGenerator()). If it doesn't have one, nothing happens: the definition has whatever
   * snapshot it came with. Nothing happens for a frozen definition either (which is every definition that a sealed
   * context holds - see IWorkerContext.isSealed())
   *
   * This is for a definition that the caller has just made, or one that came from a context that isn't sealed. A context
   * that's being sealed fills out all the snapshots itself.
   */
  public static void generate(IWorkerContext context, StructureDefinition profile) throws DefinitionException, FHIRException {
    if (profile == null || profile.isFrozen()) {
      return;
    }
    IWorkerContextManager manager = context.getManager();
    ISnapshotGenerator generator = manager == null ? null : manager.getSnapshotGenerator();
    if (generator != null) {
      generator.generateSnapshot(context, profile);
    }
  }

  @Override
  public void generateSnapshot(IWorkerContext context, StructureDefinition p) throws DefinitionException, FHIRException {
    if (p.isFrozen()) {
      // it can't be changed, so it has whatever snapshot it's going to have. A context that freezes its definitions
      // generates their snapshots first (see IWorkerContext.isSealed())
      return;
    }
    if ((!p.hasSnapshot() || isProfileNeedsRegenerate(p))) {
      if (!p.hasBaseDefinition())
        throw new DefinitionException(context.formatMessage(I18nConstants.PROFILE___HAS_NO_BASE_AND_NO_SNAPSHOT, p.getName(), p.getUrl()));
      checkBasesWithoutSnapshot(context, p);
      StructureDefinition sd = context.fetchResource(StructureDefinition.class, p.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(p.getBaseDefinitionElement()), null, p);
      if (sd == null && "http://hl7.org/fhir/StructureDefinition/Base".equals(p.getBaseDefinitionNoVersion())) {
        sd = ProfileUtilities.makeBaseDefinition(p.getFhirVersion());
      }
      if (sd == null) {
        throw new DefinitionException(context.formatMessage(I18nConstants.PROFILE___BASE__COULD_NOT_BE_RESOLVED, p.getName(), p.getUrl(), p.getBaseDefinition()));
      }
      List<ValidationMessage> msgs = new ArrayList<ValidationMessage>();
      List<String> errors = new ArrayList<String>();
      ProfileUtilities pu = new ProfileUtilities(context, msgs, null);
      pu.setAutoFixSliceNames(true);
      pu.setThrowException(false);
      pu.setForPublication(context.isForPublication());
      pu.setSuppressedMappings(suppressedMappings);
      pu.setLocalFileNames(localFileNames);
      pu.getTargetPageSets().addAll(targetPageSets);
      pu.setXver(xverFor(context));
      // an element with no path (or an empty one) can't be placed, and sorting the differential would just leave it
      // out: the profile would then be used without what that element says. So it's refused here, before anything
      // is generated, and the profile has no snapshot
      for (org.hl7.fhir.model.core.ElementDefinition ed : p.getDifferential().getElementList()) {
        if (!ed.hasPath() || ed.getPath().isEmpty()) {
          throw new DefinitionException(context.formatMessage(I18nConstants.NO_PATH_ON_ELEMENT_IN_DIFFERENTIAL_IN_, p.getUrl()));
        }
      }
      if (sd.getDerivation() == TypeDerivationRule.CONSTRAINT) {
        pu.sortDifferential(sd, p, p.getUrl(), errors, true);
      }
      pu.setDebug(false);
      for (String err : errors) {
        msgs.add(new ValidationMessage(Source.ProfileValidator, IssueType.EXCEPTION, p.getWebPath(), "Error sorting Differential: " + err, ValidationMessage.IssueSeverity.ERROR));
      }
      pu.generateSnapshot(sd, p, p.getUrl(), sd.getUserString(UserDataNames.render_webroot), p.getName());
      for (ValidationMessage msg : msgs) {
        if ((!ProfileUtilities.isSuppressIgnorableExceptions() && msg.getLevel() == ValidationMessage.IssueSeverity.ERROR) || msg.getLevel() == ValidationMessage.IssueSeverity.FATAL) {
          if (!msg.isIgnorableError()) {
            throw new DefinitionException(context.formatMessage(I18nConstants.PROFILE___ELEMENT__ERROR_GENERATING_SNAPSHOT_, p.getName(), p.getUrl(), msg.getLocation(), msg.getMessage()));
          } else if (!(p.hasSourcePackage() && p.getSourcePackage().isCore())) {
            // not for a profile from a core package: the snapshot is generated anyway, and no one reading the log can
            // do anything about the profile (e.g. example-composition, which is published without a snapshot, and
            // whose slices add up to more than the minimum of the element they slice)
            log.error(context.formatMessage(I18nConstants.PROFILE___ELEMENT__ERROR_GENERATING_SNAPSHOT_, p.getName(), p.getUrl(), msg.getLocation(), msg.getMessage()));
          }
        }
      }
      if (!p.hasSnapshot())
        throw new FHIRException(context.formatMessage(I18nConstants.PROFILE___ERROR_GENERATING_SNAPSHOT, p.getName(), p.getUrl()));
    }
    p.setGeneratedSnapshot(true);
  }

  // The most profiles without a snapshot that can be based on each other. Real chains of profiles have a handful of
  // steps (and most of those have a snapshot already); each step here is some levels of recursion
  private static final int MAX_BASES_WITHOUT_SNAPSHOT = 100;

  /**
   * A base that has no snapshot gets one when it's fetched, inside the generation of the snapshot of the profile that is
   * based on it. So a profile that is based on itself - directly, or by way of other profiles - would never get there
   * (it ends in a StackOverflowError), and so would a very long chain of profiles without snapshots. This follows the
   * bases without generating anything (fetchResourceRaw), and reports a circle or a chain that is too long
   */
  private void checkBasesWithoutSnapshot(IWorkerContext context, StructureDefinition p) throws DefinitionException {
    List<StructureDefinition> seen = new ArrayList<>();
    List<String> urls = new ArrayList<>();
    StructureDefinition sd = p;
    do {
      for (StructureDefinition s : seen) {
        if (s == sd) {
          throw new DefinitionException(context.formatMessage(I18nConstants.CIRCULAR_SNAPSHOT_REFERENCES_DETECTED_CANNOT_GENERATE_SNAPSHOT_STACK__, urls.toString()));
        }
      }
      seen.add(sd);
      urls.add(sd.getVersionedUrl());
      if (seen.size() > MAX_BASES_WITHOUT_SNAPSHOT) {
        throw new DefinitionException(context.formatMessage(I18nConstants.SNAPSHOT_BASE_CHAIN_TOO_LONG, p.getVersionedUrl(), MAX_BASES_WITHOUT_SNAPSHOT));
      }
      sd = sd.hasBaseDefinition() ? context.fetchResourceRaw(StructureDefinition.class, sd.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sd.getBaseDefinitionElement())) : null;
    } while (sd != null && !sd.hasSnapshot());
  }

  // work around the fact that some Implementation guides were published with old snapshot generators that left invalid snapshots behind.
  private boolean isProfileNeedsRegenerate(StructureDefinition p) {
    boolean needs = !p.hasUserData(UserDataNames.SNAPSHOT_regeneration_tracker) && Utilities.existsInList(p.getUrl(), "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaireresponse");
    if (needs) {
      p.setUserData(UserDataNames.SNAPSHOT_regeneration_tracker, "yes");
    }
    return needs;
  }

  /**
   * The cross-version extension manager for a context. It parses the cross-version path lists it's asked about, so one
   * is kept with the context (as a stored analysis, where the context can store one) and used for every snapshot,
   * not made again for each. It can be shared between threads
   */
  private static XVerExtensionManager xverFor(IWorkerContext context) {
    if (!context.canStoreAnalysis()) {
      return XVerExtensionManagerFactory.createExtensionManager(context);
    }
    Object stored = context.retrieveAnalysis(XVerExtensionManager.class);
    if (stored instanceof XVerExtensionManager) {
      return (XVerExtensionManager) stored;
    }
    long version = context.getDefinitionsVersion(); // before it's made: see storeAnalysis()
    XVerExtensionManager xver = XVerExtensionManagerFactory.createExtensionManager(context);
    context.storeAnalysis(XVerExtensionManager.class, xver, version);
    return xver;
  }
}
