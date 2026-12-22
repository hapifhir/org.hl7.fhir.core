package org.hl7.fhir.validation.codesystem;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.util.List;

public class GeneralCodeSystemChecker extends CodeSystemChecker {

  public GeneralCodeSystemChecker(IWorkerContext context, XVerExtensionManager xverManager, List<ValidationMessage> errors) {
    super(context, xverManager, errors);
    // TODO Auto-generated constructor stub
  }

}
