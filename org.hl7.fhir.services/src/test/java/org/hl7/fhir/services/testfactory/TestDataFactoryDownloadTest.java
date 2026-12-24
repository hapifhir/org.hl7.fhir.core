package org.hl7.fhir.services.testfactory;

import org.hl7.fhir.utilities.http.HTTPAuthenticationProviderChain;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

class TestDataFactoryDownloadTest {

  @TempDir
  Path folder;

  @ParameterizedTest
  @ValueSource(ints = {404, 503})
  void aFailedDownloadLeavesTheFileAsItWas(int code) throws IOException {
    Path dest = Files.writeString(folder.resolve("data.db"), "old");

    assertThrows(IOException.class, () -> download(code, "error page", dest));

    assertEquals("old", Files.readString(dest));
    assertOnlyFile(dest);
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 503})
  void aFailedDownloadDoesNotMakeAFile(int code) throws IOException {
    assertThrows(IOException.class, () -> download(code, "error page", folder.resolve("data.db")));

    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(List.of(), files.toList());
    }
  }

  @Test
  void aDownloadReplacesTheFile() throws IOException {
    Path dest = Files.writeString(folder.resolve("data.db"), "old");

    download(200, "new", dest);

    assertEquals("new", Files.readString(dest));
    assertOnlyFile(dest);
  }

  private void assertOnlyFile(Path expected) throws IOException {
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(List.of(expected), files.toList());
    }
  }

  private static void download(int code, String body, Path dest) throws IOException {
    ManagedWebAccessor accessor = new ManagedWebAccessor(List.of("general"), "test", new HTTPAuthenticationProviderChain(List.of())) {
      @Override
      public HTTPResult get(String url, String accept) {
        return new HTTPResult(url, code, "message", "text/plain", body.getBytes(StandardCharsets.UTF_8));
      }
    };
    try (MockedStatic<ManagedWebAccess> webAccess = mockStatic(ManagedWebAccess.class)) {
      webAccess.when(() -> ManagedWebAccess.accessor(any())).thenReturn(accessor);
      TestDataFactory.downloadBaseData("data.db", dest.toFile());
    }
  }
}
