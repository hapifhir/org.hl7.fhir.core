package org.hl7.fhir.standalone.terminology.expansion;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.utilities.regex.RegexTimeout;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;


public class RegexFilter extends ConceptFilter {

  private String regex;
  // When everything this filter is asked has to be done by (System.nanoTime()). Each evaluation has its own limit (see
  // RegexTimeout), but an expression that is merely slow on every code of a large code system would otherwise go on for
  // as long as the code system does. It's checked here, on the thread that is walking the code system, so that when the
  // time is up the walk has stopped: nothing is left running that goes on changing the expansion
  private final long deadlineNanos;
  
  protected RegexFilter(List<String> allErrors, String regex, int timeoutSeconds) {
    super(allErrors);
    this.regex = regex;
    this.deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
  }

  @Override
  public boolean includeConcept(CodeSystem cs, ConceptDefinitionComponent def) {
    if (System.nanoTime() - deadlineNanos > 0) {
      throw new FHIRException("Regex filter evaluation timed out");
    }
    try {
      boolean matches = RegexTimeout.matches(def.getCode(), regex);
     return matches;
    } catch (TimeoutException e) {
      throw failFilter("The regex filter '"+regex+"' took too long to evaluate against code '"+def.getCode()+"'");
    } catch (RuntimeException e) {
      // RegexTimeout wraps evaluation failures (e.g. an invalid pattern) in a RuntimeException
      throw fail("Error evaluating the regex filter '"+regex+"' against code '"+def.getCode()+"': "+e.getMessage());
    }
  }
}
