package org.hl7.fhir.convertors.conv50_N.datatypes50_N.special50_N;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.model.CodeableConcept;
import org.hl7.fhir.r5.model.Coding;
import org.hl7.fhir.r5.model.Reference;
import org.hl7.fhir.utilities.Utilities;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * R5 participant (a list, each with a function and an actor), where R6 has recorder and asserter: AllergyIntolerance,
 * Condition and FamilyMemberHistory. The recorder is the actor of the first author, and the asserter that of the first
 * participant with one of the asserter codes. When the participants are more than the way back makes from those two, the
 * convertor also keeps all of them, in order, in 5.0 extensions
 *
 * @param <P> the R5 participant component of the resource
 */
public class Participants50_N<P extends org.hl7.fhir.r5.model.BackboneElement> {

  private static final String SYSTEM = "http://terminology.hl7.org/CodeSystem/provenance-participant-type";
  private static final String[] AUTHOR = {"author"};

  private final Supplier<P> create;
  private final UnaryOperator<P> copy;
  private final Function<P, CodeableConcept> function;
  private final Function<P, Reference> actor;
  private final BiConsumer<P, Reference> setActor;
  private final String asserterDisplay;
  private final String[] asserterCodes;

  /**
   * @param asserterDisplay the display of the first of asserterCodes, which is the one for a new asserter
   */
  public Participants50_N(Supplier<P> create, UnaryOperator<P> copy, Function<P, CodeableConcept> function, Function<P, Reference> actor,
      BiConsumer<P, Reference> setActor, String asserterDisplay, String... asserterCodes) {
    this.create = create;
    this.copy = copy;
    this.function = function;
    this.actor = actor;
    this.setActor = setActor;
    this.asserterDisplay = asserterDisplay;
    this.asserterCodes = asserterCodes;
  }

  /**
   * The participant R6's recorder is made from, or null
   */
  public P recorder(List<P> participants) {
    return first(participants, AUTHOR);
  }

  /**
   * The participant R6's asserter is made from, or null
   */
  public P asserter(List<P> participants) {
    return first(participants, asserterCodes);
  }

  /**
   * The participants for an R6 recorder and asserter (each may be null), when none were kept
   */
  public List<P> make(org.hl7.fhir.model.core.Reference recorder, org.hl7.fhir.model.core.Reference asserter) throws FHIRException {
    List<P> res = new ArrayList<>();
    if (recorder != null)
      res.add(make(AUTHOR, Reference50_N.convertReference(recorder)));
    if (asserter != null)
      res.add(make(asserterCodes, Reference50_N.convertReference(asserter)));
    return res;
  }

  /**
   * The kept participants, with R6's recorder and asserter (each may be null) if those were changed since: only the
   * participant the changed one came from is changed, and the others stay as they are, where they are
   */
  public List<P> update(List<P> kept, org.hl7.fhir.model.core.Reference recorder, org.hl7.fhir.model.core.Reference asserter) throws FHIRException {
    Reference newRecorder = recorder == null ? null : Reference50_N.convertReference(recorder);
    Reference newAsserter = asserter == null ? null : Reference50_N.convertReference(asserter);
    P r = recorder(kept);
    P a = asserter(kept);
    if (isActor(r, newRecorder) && isActor(a, newAsserter))
      return kept;

    List<P> res = new ArrayList<>(kept);
    if (r != null && r == a && newRecorder != null && newAsserter != null && newRecorder.equalsDeep(newAsserter)) {
      // one participant is both, and still is
      res.set(res.indexOf(r), withActor(r, newRecorder));
      return res;
    }
    update(res, newRecorder, AUTHOR, asserterCodes);
    update(res, newAsserter, asserterCodes, AUTHOR);
    return res;
  }

  // make value (or none, if it is null) the actor of the first participant with codes. The first one with otherCodes, and
  // its actor, stay as they are
  private void update(List<P> res, Reference value, String[] codes, String[] otherCodes) {
    P p = first(res, codes);
    if (isActor(p, value))
      return;
    if (p == null) {
      res.add(make(codes, value));
      return;
    }
    int i = res.indexOf(p);
    if (value == null) {
      // a participant with another function too stays, for that one
      P rest = without(p, codes);
      if (function.apply(rest).getCoding().stream().anyMatch(c -> SYSTEM.equals(c.getSystem())))
        res.set(i, rest);
      else
        res.remove(i);
      return;
    }
    P q = res.stream().filter(x -> has(x, codes) && value.equalsDeep(actor.apply(x))).findFirst().orElse(null);
    if (q != null) {
      // one of the others: that is the first one now. Either it moves before p, or p moves after it
      List<P> moved = new ArrayList<>(res);
      moved.remove(q);
      moved.add(i, q);
      if (first(moved, otherCodes) != first(res, otherCodes)) {
        moved = new ArrayList<>(res);
        moved.remove(p);
        moved.add(moved.indexOf(q) + 1, p);
      }
      if (first(moved, codes) == q && first(moved, otherCodes) == first(res, otherCodes)) {
        res.clear();
        res.addAll(moved);
        return;
      }
    }
    if (has(p, otherCodes) || q != null) {
      // p has the other function too, and keeps its actor for that: there is a new participant for this one
      if (q != null)
        replace(res, q, without(q, codes));
      else
        replace(res, p, without(p, codes));
      res.add(codes == AUTHOR || q != null ? i : i + 1, make(codes, value));
    } else {
      res.set(i, withActor(p, value));
    }
  }

  private static <T> void replace(List<T> list, T from, T to) {
    list.set(list.indexOf(from), to);
  }

  private P withActor(P p, Reference value) {
    P res = copy.apply(p);
    setActor.accept(res, value);
    return res;
  }

  private P without(P p, String[] codes) {
    P res = copy.apply(p);
    function.apply(res).getCoding().removeIf(c -> is(c, codes));
    return res;
  }

  private P make(String[] codes, Reference value) {
    P p = create.get();
    function.apply(p).addCoding(SYSTEM, codes[0], codes == AUTHOR ? "Author" : asserterDisplay);
    setActor.accept(p, value);
    return p;
  }

  private P first(List<P> participants, String[] codes) {
    for (P p : participants)
      if (has(p, codes))
        return p;
    return null;
  }

  // whether p has an actor, and a function with one of the codes
  private boolean has(P p, String[] codes) {
    return !actor.apply(p).isEmpty() && function.apply(p).getCoding().stream().anyMatch(c -> is(c, codes));
  }

  private static boolean is(Coding c, String[] codes) {
    return SYSTEM.equals(c.getSystem()) && Utilities.existsInList(c.getCode(), codes);
  }

  private boolean isActor(P p, Reference value) {
    if (p == null || value == null)
      return p == null && value == null;
    return actor.apply(p).equalsDeep(value);
  }
}
