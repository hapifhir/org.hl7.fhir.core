package org.hl7.fhir.validation;

import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fml.FHIRPathHostServices;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.instance.InstanceValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * The FHIRPath host services for StructureMapTools, with a validator, so that conformsTo() works in
 * the FHIRPath expressions in a map. Use it wherever a StructureMapTools is created to run transforms:
 *
 *   StructureMapTools tools = ValidatingFHIRPathHostServices.attachTo(new StructureMapTools(context, services));
 *
 * The validation it does is a new validation, with its own frame; it isn't part of any validation
 * that the transform is being run from.
 */
public class ValidatingFHIRPathHostServices extends FHIRPathHostServices {

  public ValidatingFHIRPathHostServices(StructureMapTools structureMapTools) {
    super(structureMapTools);
  }

  /**
   * give the tools host services that can validate. Returns the tools
   */
  public static StructureMapTools attachTo(StructureMapTools tools) {
    return tools.setHostServices(new ValidatingFHIRPathHostServices(tools));
  }

  @Override
  public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
    InstanceValidator val = new InstanceValidator(engine.getWorker(), null, null);
    List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
    if (item instanceof Resource) {
      val.validate(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), appContext, valerrors), (Resource) item, url);
      return noErrorValidationMessages(valerrors);
    }
    if (item instanceof Element) {
      val.validate(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), appContext, valerrors), null, (Element) item, url);
      return noErrorValidationMessages(valerrors);
    }
    throw new NotImplementedException("Not done yet (ValidatingFHIRPathHostServices.conformsToProfile), when item is not element or not resource");
  }

  private boolean noErrorValidationMessages(List<ValidationMessage> valerrors) {
    boolean ok = true;
    for (ValidationMessage v : valerrors)
      ok = ok && !v.getLevel().isError();
    return ok;
  }
}
