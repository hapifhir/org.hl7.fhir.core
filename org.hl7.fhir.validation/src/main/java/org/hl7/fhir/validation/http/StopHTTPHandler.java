package org.hl7.fhir.validation.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;

import java.io.IOException;

/**
 * Handler for validating resources
 */
class StopHTTPHandler extends BaseHTTPHandler implements HttpHandler {

  private final FhirValidatorHttpService fhirValidatorHttpService;

  public StopHTTPHandler(IModelContext context, FhirValidatorHttpService fhirValidatorHttpService) {
    super(context);
    this.fhirValidatorHttpService = fhirValidatorHttpService;
  }

  @Override
  public void handle(HttpExchange exchange) throws IOException {
    if (!"POST".equals(exchange.getRequestMethod())) {
      sendResponse(exchange, 405, "Method not allowed", "text/plain");
      return;
    }
    if (!requireDeclaredType(exchange)) {
      return;
    }

    try {
      OperationOutcome outcome = OperationOutcomeUtilities.createSuccess("Stopping");
      sendOperationOutcome(exchange, 200, outcome, getAcceptHeader(exchange));
      // Stop the server on a separate thread after a brief delay
      new Thread(() -> {
        try {
          Thread.sleep(100); // Give time for response to be sent
        } catch (InterruptedException e) {
          // ignore
        }
        fhirValidatorHttpService.stop();
        System.exit(0); // Exit the JVM
      }).start();
    } catch (Exception e) {
      OperationOutcome outcome = OperationOutcomeUtilities.createError("Testing failed: " + e.getMessage());
      sendOperationOutcome(exchange, 500, outcome, getAcceptHeader(exchange));
    }
  }
}
