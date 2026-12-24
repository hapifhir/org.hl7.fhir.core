package org.hl7.fhir.standalone.context;

import org.hl7.fhir.convertors.loaders.loaderRN.NullLoaderKnowledgeProviderRN;
import org.hl7.fhir.convertors.loaders.loaderRN.R4ToRNLoader;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.PackageResourceLoader;
import org.hl7.fhir.utilities.npm.NpmPackage.PackageResourceInformation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PackageResourceLoaderTests {

  private static final String R4_CODE_SYSTEM = """
    {
      "resourceType": "CodeSystem",
      "id": "test",
      "url": "http://example.org/CodeSystem/test",
      "status": "active",
      "content": "complete",
      "concept": [{
        "code": "a",
        "designation": [{ "use": { "system": "http://example.org/use", "code": "u" }, "value": "A" }],
        "concept": [{ "code": "a1", "display": "A1" }]
      }]
    }
    """;

  @Test
  void aConvertedResourceIsLoadedWithTheModelContextOfTheWorkerContext(@TempDir Path folder) throws IOException {
    Path file = Files.writeString(folder.resolve("CodeSystem-test.json"), R4_CODE_SYSTEM);
    PackageResourceInformation info = mock(PackageResourceInformation.class);
    when(info.getResourceType()).thenReturn("CodeSystem");
    when(info.getFilename()).thenReturn(file.toString());

    SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    R4ToRNLoader loader = new R4ToRNLoader(context.getModelContext(), Set.of("CodeSystem"), new NullLoaderKnowledgeProviderRN(), "4.0.1");
    PackageInformation pi = new PackageInformation("test.package", "1.0.0", "4.0.1", new Date());

    CodeSystem cs = (CodeSystem) new PackageResourceLoader(info, loader, pi, context).getResource();

    assertEquals("a1", cs.getConceptFirstRep().getConceptFirstRep().getCode());
    assertTrue(cs.hasConsistentModelContext(context.getModelContext()));
  }
}
