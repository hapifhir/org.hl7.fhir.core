package org.hl7.fhir.conformance.profile;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.conformance.profile.StructureChildren;
import org.hl7.fhir.services.elementmodel.Property;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What StructureChildren keeps for a context, and what it must not: an answer is only for the objects it was worked
 * out for, nothing from the content being parsed is kept unless the answer depends on it, and it all goes when the
 * definitions change
 */
class StructureChildrenTests {

  /** a context of its own for the test (a copy of the shared one), so that what it keeps starts empty */
  private static SimpleWorkerContext context() throws Exception {
    return new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
  }

  private static ElementDefinition element(StructureDefinition sd, String path) {
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (path.equals(ed.getPath())) {
        return ed;
      }
    }
    throw new Error("no element " + path);
  }

  private static List<String> paths(SourcedChildDefinitions children) {
    List<String> res = new ArrayList<>();
    for (ElementDefinition ed : children.getList()) {
      res.add(ed.getPath());
    }
    return res;
  }

  /** a structure definition with no url, as the JSON parser makes to wrap a bare data type */
  private static StructureDefinition wrapper(String type) {
    StructureDefinition sd = new StructureDefinition();
    sd.setType("Wrapper");
    sd.getSnapshot().addElement().setPath("Wrapper");
    sd.getSnapshot().addElement().setPath("Wrapper.value").addType().setCode(type);
    return sd;
  }

  @Test
  void theContextHoldsOne() throws Exception {
    SimpleWorkerContext context = context();
    assertSame(StructureChildren.of(context), StructureChildren.of(context));
    // and another context has another
    assertNotSame(StructureChildren.of(context), StructureChildren.of(context()));
  }

  @Test
  void anAnswerIsWorkedOutOnce() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    SourcedChildDefinitions first = sc.getChildMap(patient, element(patient, "Patient"), false, null);
    assertTrue(paths(first).contains("Patient.gender"));
    int kept = sc.childMapCount();
    assertSame(first, sc.getChildMap(patient, element(patient, "Patient"), false, null));
    assertEquals(kept, sc.childMapCount());
  }

  @Test
  void itIsDroppedWhenTheDefinitionsChange() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren before = StructureChildren.of(context);
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/structure-children-test");
    context.cacheResource(vs);
    StructureChildren after = StructureChildren.of(context);
    assertNotSame(before, after);

    // which version of a profile a reference resolves to comes from the expansion parameters
    context.setExpansionParameters(new Parameters());
    assertNotSame(after, StructureChildren.of(context));
  }

  @Test
  void aCopyOfAStructureGetsItsOwnAnswer() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    // the same url, but not the same children
    StructureDefinition copy = patient.copy(Base.COPY_DATA);
    copy.getSnapshot().getElementList().remove(element(copy, "Patient.gender"));

    SourcedChildDefinitions forPatient = sc.getChildMap(patient, element(patient, "Patient"), false, null);
    SourcedChildDefinitions forCopy = sc.getChildMap(copy, element(copy, "Patient"), false, null);
    assertTrue(paths(forPatient).contains("Patient.gender"));
    assertFalse(paths(forCopy).contains("Patient.gender"));
    // the elements are the copy's own, not the ones that were kept for the context's
    assertSame(element(copy, "Patient.name"), forCopy.getList().get(paths(forCopy).indexOf("Patient.name")));
    // and the context's still gets its own, whichever was asked about last
    assertTrue(paths(sc.getChildMap(patient, element(patient, "Patient"), false, null)).contains("Patient.gender"));
    assertFalse(paths(sc.getChildMap(copy, element(copy, "Patient"), false, null)).contains("Patient.gender"));
  }

  @Test
  void aNewSnapshotGetsANewAnswer() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition sd = context.fetchTypeDefinition("Patient").copy(Base.COPY_DATA);
    assertTrue(paths(sc.getChildMap(sd, element(sd, "Patient"), false, null)).contains("Patient.gender"));

    // the same object gets a new snapshot, as when one is generated again
    sd.setSnapshot(sd.getSnapshot().copy(Base.COPY_DATA));
    sd.getSnapshot().getElementList().remove(element(sd, "Patient.gender"));
    SourcedChildDefinitions again = sc.getChildMap(sd, element(sd, "Patient"), false, null);
    assertFalse(paths(again).contains("Patient.gender"));
    assertFalse(again.getList().isEmpty());
    // and that one is kept now
    assertSame(again, sc.getChildMap(sd, element(sd, "Patient"), false, null));
  }

  @Test
  void aStructureWithNoUrlIsNotKept() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition address = wrapper("Address");
    StructureDefinition age = wrapper("Age");
    int maps = sc.childMapCount();
    int lists = sc.propertyListCount();

    assertSame(element(address, "Wrapper.value"), sc.getChildMap(address, element(address, "Wrapper"), false, null).getList().get(0));
    assertSame(element(age, "Wrapper.value"), sc.getChildMap(age, element(age, "Wrapper"), false, null).getList().get(0));
    assertEquals(maps, sc.childMapCount());

    // and the same for the properties the element model makes from them: the second wrapper doesn't get the first's
    List<Property> forAddress = new Property(context, element(address, "Wrapper"), address).getChildProperties("Wrapper", null);
    List<Property> forAge = new Property(context, element(age, "Wrapper"), age).getChildProperties("Wrapper", null);
    assertEquals("Address", forAddress.get(0).getDefinition().getTypeFirstRep().getCode());
    assertEquals("Age", forAge.get(0).getDefinition().getTypeFirstRep().getCode());
    assertEquals(lists, sc.propertyListCount());
  }

  @Test
  void theTypeAskedForIsPartOfTheAnswer() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition observation = context.fetchTypeDefinition("Observation");
    ElementDefinition value = element(observation, "Observation.value[x]");
    SourcedChildDefinitions quantity = sc.getChildMap(observation, value, true, "Quantity");
    SourcedChildDefinitions period = sc.getChildMap(observation, value, true, "Period");
    assertEquals("Quantity", quantity.getSource().getType());
    assertEquals("Period", period.getSource().getType());
    assertTrue(paths(quantity).contains("Quantity.unit"));
    assertTrue(paths(period).contains("Period.start"));
    // each is kept, and they stay apart
    assertSame(quantity, sc.getChildMap(observation, value, true, "Quantity"));
    assertSame(period, sc.getChildMap(observation, value, true, "Period"));
  }

  @Test
  void everyoneGetsTheSameProperties() throws Exception {
    SimpleWorkerContext context = context();
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    // two parses each start from a Property of their own
    List<Property> one = new Property(context, element(patient, "Patient"), patient).getChildProperties("Patient", null);
    List<Property> two = new Property(context, element(patient, "Patient"), patient).getChildProperties("Patient", null);
    assertSame(one, two);
    // the XML parser's order goes with the list
    List<Property> sorted = StructureChildren.longestNameFirst(one);
    assertSame(sorted, StructureChildren.longestNameFirst(two));
    assertEquals(one.size(), sorted.size());
    for (int i = 1; i < sorted.size(); i++) {
      assertTrue(sorted.get(i - 1).getName().length() >= sorted.get(i).getName().length());
    }
  }

  @Test
  void aStatedTypeThatIsNotUsedIsNotKept() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    Property property = new Property(context, element(patient, "Patient"), patient);
    List<Property> plain = property.getChildProperties("Patient", null);
    int kept = sc.propertyListCount();
    // an xsi:type on an element that isn't polymorphic changes nothing, whatever the document says it is: every
    // one of these is the same answer, and nothing more is kept for them
    for (int i = 0; i < 200; i++) {
      assertSame(plain, property.getChildProperties("Patient", "made-up-type-" + i));
    }
    assertEquals(kept, sc.propertyListCount());
  }

  @Test
  void theNameMattersForAChoice() throws Exception {
    SimpleWorkerContext context = context();
    StructureChildren sc = StructureChildren.of(context);
    StructureDefinition observation = context.fetchTypeDefinition("Observation");
    Property value = null;
    for (Property p : new Property(context, element(observation, "Observation"), observation).getChildProperties("Observation", null)) {
      if ("value[x]".equals(p.getName())) {
        value = p;
      }
    }
    assertNotNull(value);
    List<String> quantity = names(value.getChildProperties("valueQuantity", null));
    List<String> period = names(value.getChildProperties("valuePeriod", null));
    assertTrue(quantity.contains("unit"));
    assertTrue(period.contains("start"));
    assertFalse(period.contains("unit"));
    // asked again, each is the one that was kept
    int kept = sc.propertyListCount();
    assertEquals(quantity, names(value.getChildProperties("valueQuantity", null)));
    assertEquals(period, names(value.getChildProperties("valuePeriod", null)));
    assertEquals(kept, sc.propertyListCount());
  }

  private static List<String> names(List<Property> properties) {
    List<String> res = new ArrayList<>();
    for (Property p : properties) {
      res.add(p.getName());
    }
    return res;
  }

  @Test
  void manyThreadsGetTheSameAnswer() throws Exception {
    SimpleWorkerContext context = context();
    context.seal(); // a context that threads share is sealed
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    ElementDefinition root = element(patient, "Patient");
    List<List<Property>> lists = Collections.synchronizedList(new ArrayList<>());
    List<SourcedChildDefinitions> maps = Collections.synchronizedList(new ArrayList<>());
    List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
    List<Thread> threads = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      Thread t = new Thread(() -> {
        try {
          for (int j = 0; j < 50; j++) {
            maps.add(StructureChildren.of(context).getChildMap(patient, root, false, null));
            lists.add(new Property(context, root, patient).getChildProperties("Patient", null));
          }
        } catch (Throwable e) {
          failures.add(e);
        }
      });
      threads.add(t);
      t.start();
    }
    for (Thread t : threads) {
      t.join();
    }
    assertTrue(failures.isEmpty(), failures.toString());
    assertEquals(400, lists.size());
    // whoever got there first, everyone has the same objects
    for (List<Property> l : lists) {
      assertSame(lists.get(0), l);
    }
    for (SourcedChildDefinitions m : maps) {
      assertSame(maps.get(0), m);
    }
  }
}
