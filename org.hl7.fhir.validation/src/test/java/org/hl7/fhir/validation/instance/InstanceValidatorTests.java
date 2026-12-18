package org.hl7.fhir.validation.instance;

import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static java.lang.Thread.sleep;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InstanceValidatorTests {

  @Mock
  private IWorkerContext context;

  @Test
  void testCheckCodeOnServerNoStackLocale() throws InstanceValidator.CheckCodeOnServerException {
    when(context.getLocale()).thenReturn(Locale.KOREA);
    NodeStack stack =mock(NodeStack.class);
    testCheckCodeOnServer(stack, "ko-KR");
  }

  @Test
  void testCheckCodeOnServerStackLocale() throws InstanceValidator.CheckCodeOnServerException {
    NodeStack stack =mock(NodeStack.class);
    when(stack.getWorkingLang()).thenReturn("fr-CA");
    testCheckCodeOnServer(stack, "fr-CA");
  }

  private void testCheckCodeOnServer(NodeStack stack, String expectedLocale) throws InstanceValidator.CheckCodeOnServerException {
    when(context.getFHIRVersion()).thenReturn("5.0.1");
    InstanceValidator instanceValidator = new InstanceValidator(context, null, null);


    when(context.validateCode((ValidationOptions) any(ValidationOptions.class), (CodeableConcept) any(CodeableConcept.class), (ValueSet)any(ValueSet.class))).thenReturn(new ValidationResult(ValidationMessage.IssueSeverity.NULL, "Blah!", Collections.emptyList()));

    CodeableConcept codeableConcept = mock(CodeableConcept.class);
    ValueSet valueSet = mock(ValueSet.class);
    instanceValidator.checkCodeOnServer(new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), new ArrayList<>()), stack, valueSet, codeableConcept, null);

    ArgumentCaptor<ValidationOptions> validationOptionsArgumentCaptor = ArgumentCaptor.forClass(ValidationOptions.class);
    verify(context).validateCode(validationOptionsArgumentCaptor.capture(), eq(codeableConcept), eq(valueSet));

    ValidationOptions options = validationOptionsArgumentCaptor.getValue();

    assertEquals(expectedLocale, options.getLanguages().getSource());
  }

  @Test
  void testElementDebug() throws IOException {
    when(context.getFHIRVersion()).thenReturn("5.0.1");
    InstanceValidator instanceValidator = new InstanceValidator(context, null, null);


    Element element = new Element("dummyName");
    Logger mockLogger = mock(Logger.class);
    instanceValidator.debugElement(element, mockLogger);
    verify(mockLogger, times(1)).debug("dummyName" + System.lineSeparator());
  }

  @Test
  void testTimeoutParameter() {
    when(context.getFHIRVersion()).thenReturn("5.0.1");
    final String dummyTimeoutSource = "Dummy Timeout Source";
    final String originalMessage = "Original Message";
    final String dummyTimeoutMessage = "Dummy Timeout Message";
    when(context.formatMessage(I18nConstants.VALIDATION_TIMEOUT_EXCEEDED, 500L, dummyTimeoutSource)).thenReturn(dummyTimeoutMessage);
    InstanceValidator instanceValidator = new InstanceValidator(context, null, null){
      @Override
      protected void clearInternalState(ValidationFrame frame, Element element, List<StructureDefinition> profiles) {
        super.clearInternalState(frame, element, profiles);
        try {
          sleep(1000);
        } catch (InterruptedException e) {
          Assertions.fail();
        }
      }

    };

    ValidatorSettings settings = new ValidatorSettings();
    settings.setTimeout(new ValidationTimeout(500, dummyTimeoutSource));
    List<ValidationMessage> messages = new ArrayList<>();

    messages.add(new ValidationMessage().setMessage(originalMessage));
    Element element = mock(Element.class);
    when(element.hasParentForValidator()).thenReturn(true);
    instanceValidator.validate(new ValidationFrame(settings, new ValidatorSession(), context, messages), null, element, Collections.emptyList());
    assertThat(messages.size()).isEqualTo(2);
    assertThat(messages.get(0).getMessage()).isEqualTo(originalMessage);
    assertThat(messages.get(1).getMessage()).contains(dummyTimeoutMessage);
  }
}