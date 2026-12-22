package org.hl7.fhir.validation;

import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Identifier;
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

  // both null if resolve() is left to the transformer services
  private final InstanceValidator validator;
  private final ValidationFrame frame;

  public ValidatingFHIRPathHostServices(StructureMapTools structureMapTools) {
    this(structureMapTools, null, null);
  }

  public ValidatingFHIRPathHostServices(StructureMapTools structureMapTools, InstanceValidator validator, ValidationFrame frame) {
    super(structureMapTools);
    this.validator = validator;
    this.frame = frame;
  }

  /**
   * give the tools host services that can validate. Returns the tools
   */
  public static StructureMapTools attachTo(StructureMapTools tools) {
    return tools.setHostServices(new ValidatingFHIRPathHostServices(tools));
  }

  /**
   * give the tools host services that can validate, and resolve references as the validator does. Call
   * validator.prepareForResolve() on the source of the transform first. Returns the tools
   */
  public static StructureMapTools attachTo(StructureMapTools tools, InstanceValidator validator, ValidationFrame frame) {
    return tools.setHostServices(new ValidatingFHIRPathHostServices(tools, validator, frame));
  }

  @Override
  public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
    if (validator == null) {
      return super.resolveReference(engine, appContext, url, identifier, refContext);
    }
    return validator.resolveReference(frame, engine, url, identifier, refContext);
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
