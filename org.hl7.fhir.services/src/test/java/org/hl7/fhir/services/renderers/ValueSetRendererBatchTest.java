package org.hl7.fhir.services.renderers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.RenderingContext.GenerationRules;
import org.hl7.fhir.services.renderers.utils.RenderingContext.ResourceRendererMode;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;

/**
 * The codes of an include that only the server can look up go to it in batches of 1000: a last batch of fewer
 * than 1000 codes is looked up too, rather than failing the lookup of all of them
 */
class ValueSetRendererBatchTest {

  @Test
  void codesThatAreNotAMultipleOfTheBatchSizeAreAllLookedUp() throws Exception {
    IWorkerContext worker = mock(IWorkerContext.class);
    doAnswer(inv -> {
      for (CodingValidationRequest t : (List<CodingValidationRequest>) inv.getArgument(1)) {
        ConceptDefinitionComponent cd = new ConceptDefinitionComponent().setCode(t.getCoding().getCode()).setDisplay("Display of " + t.getCoding().getCode());
        t.setResult(new ValidationResult(t.getCoding().getSystem(), null, cd, cd.getDisplay()));
      }
      return null;
    }).when(worker).validateCodeBatch(nullable(ValidationOptions.class), anyList(), nullable(ValueSet.class));
    RenderingContext rc = new RenderingContext(worker, null, null, null, "http://hl7.org/fhir", "", Locale.ENGLISH, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);

    ValueSet source = new ValueSet();
    source.setUrl("http://example.org/ValueSet/big");
    ConceptSetComponent inc = new ConceptSetComponent().setSystem("http://hl7.org/fhir/sid/icd-10");
    for (int i = 0; i < 1500; i++) {
      inc.addConcept().setCode("C" + i);
    }

    Method m = ValueSetRenderer.class.getDeclaredMethod("getConceptsForCodes", CodeSystem.class, ConceptSetComponent.class, ValueSet.class, int.class);
    m.setAccessible(true);
    Map<String, ConceptDefinitionComponent> results = (Map<String, ConceptDefinitionComponent>) m.invoke(new ValueSetRenderer(rc), null, inc, source, 0);

    assertNotNull(results);
    assertEquals(1500, results.size());
    assertEquals("Display of C1499", results.get("C1499").getDisplay());
    verify(worker, times(2)).validateCodeBatch(nullable(ValidationOptions.class), anyList(), nullable(ValueSet.class));
  }
}
