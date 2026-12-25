package org.hl7.fhir.validation.cli.picocli.commands;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.r5.terminologies.JurisdictionUtilities;
import org.hl7.fhir.utilities.TimeTracker;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.cli.picocli.options.*;
import org.hl7.fhir.validation.service.ValidationService;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.hl7.fhir.validation.service.model.ValidationEngineParameters;
import picocli.CommandLine;

import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;

@Slf4j
public abstract class ValidationEngineCommand extends ValidationServiceCommand {

  @CommandLine.ArgGroup(validate = false, heading = "Validation Engine Options%n")
  ValidationEngineOptions validationEngineOptions = new ValidationEngineOptions();

  @CommandLine.ArgGroup(validate = false, heading = "Translation Override Options%n")
  TranslationOverrideOptions translationOverrideOptions = new TranslationOverrideOptions();

  protected ValidationEngineParameters getValidationEngineParameters() {

    ValidationEngineOptionsConvertor convertor = new ValidationEngineOptionsConvertor();
    ValidationEngineParameters validationEngineParameters = convertor.convert(validationEngineOptions);

    // See LocaleOptions. This is set globally
    validationEngineParameters.setLocale(Locale.getDefault());

    log.trace(validationEngineParameters.toString().replace(", ", ", \n"));

    return validationEngineParameters;
  }

  /**
   * Checks the command's own parameters. Called before the validation engine is loaded, which is
   * slow, so that a bad parameter is reported straight away.
   *
   * @return null if the parameters are fine, otherwise a message saying what is wrong
   */
  protected String checkParameters() {
    return null;
  }

  @Override
  public Integer call() {
    String problem = checkParameters();
    if (problem != null) {
      log.error(problem);
      return 1;
    }

    // Install any editor-supplied PO overlays before anything else loads — the
    // validation engine and message bundles latch on first access.
    translationOverrideOptions.applyIfRequested();

    TimeTracker timeTracker = new TimeTracker();
    TimeTracker.Session timeTrackerSession = timeTracker.start("Loading");

    ValidationEngine validationEngine = null;
    try {
      validationEngine = getValidationEngine(timeTracker);
    } catch (Exception e) {
      log.error("Unable to load validationEngine.", e);
      return 1;
    }
    timeTrackerSession.end();
    Integer result;
    try {
      result = call(getValidationService(), validationEngine);
    } finally {
      // The command is what "an action" means for the CLI, so this is where the terminology
      // cache gets written: every subcommand that owns an engine comes through here, and the
      // cache's own timer is only a backstop between such points. In the finally block because
      // a run that fell over still learned whatever it learned before it did, and there is no
      // reason to make the next run ask for all of it again.
      validationEngine.saveTerminologyCache();
      // for working out what to load and generate up front: run with -Dfhir.sd-census=true
      if ("true".equals(System.getProperty("fhir.sd-census"))) {
        log.info(validationEngine.getContext().structureDefinitionCensus().report());
      }
    }
    log.info("Done. " + timeTracker.report()+". Max Memory = "+ Utilities.describeSize(Runtime.getRuntime().maxMemory()));
    return result;
  }

  public boolean inferFhirVersion() {
    return false;
  }

  public abstract InstanceValidatorParameters getInstanceValidatorParameters();

  public abstract List<String> getSources();

  protected abstract Integer call(@Nonnull ValidationService validationService, @Nonnull ValidationEngine validationEngine);

  private ValidationEngine getValidationEngine(TimeTracker timeTracker) throws Exception {
    ValidationEngineParameters validationEngineParameters = getValidationEngineParameters();
    if (inferFhirVersion()) {
      validationEngineParameters.setInferFhirVersion(Boolean.TRUE);
    }

    List<String> sources = getSources();
    if (validationEngineOptions.fhirVersion == null) {
      validationEngineOptions.fhirVersion = getValidationService().determineVersion(validationEngineParameters.getIgs(), sources, validationEngineParameters.isRecursive(), validationEngineParameters.isInferFhirVersion());
    }

    validationEngineParameters.setStatedFHIRVersion(validationEngineOptions.fhirVersion);

    InstanceValidatorParameters instanceValidatorParameters = getInstanceValidatorParameters();
    if (instanceValidatorParameters != null) {
      log.info("  Locale: "+ Locale.getDefault().getDisplayCountry()+"/"+Locale.getDefault().getCountry());
      if (instanceValidatorParameters.getJurisdiction() == null) {
        log.info("  Jurisdiction: None specified (locale = "+Locale.getDefault().getCountry()+")");
        log.info("  Note that exceptions and validation failures may happen in the absence of a locale");
      } else {
        log.info("  Jurisdiction: "+ JurisdictionUtilities.displayJurisdiction(instanceValidatorParameters.getJurisdiction()));
      }
      log.trace(instanceValidatorParameters.toString().replace(", ", ", \n"));
    }

    log.info("Loading");
    final String definitions = "dev".equals(validationEngineOptions.fhirVersion) ? "hl7.fhir.r5.core#current" : VersionUtilities.packageForVersion(validationEngineOptions.fhirVersion) + "#" + VersionUtilities.getCurrentVersion(validationEngineOptions.fhirVersion);
    return getValidationService().initializeValidator(validationEngineParameters, instanceValidatorParameters, definitions, timeTracker, sources);
  }
}
