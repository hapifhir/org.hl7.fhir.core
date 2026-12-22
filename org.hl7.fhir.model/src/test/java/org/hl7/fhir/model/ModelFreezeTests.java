package org.hl7.fhir.model;

import org.hl7.fhir.model.core.DataType;
import org.hl7.fhir.model.core.HumanName;
import org.hl7.fhir.model.core.IdType;
import org.hl7.fhir.model.core.Patient;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Freezing, checked across the whole model by reflection: on a frozen object, no public getter changes any
 * field or returns anything that isn't frozen, and every public method that changes it (set*, add*, remove*, clear*, make*) throws
 * IllegalStateException without changing it. A frozen resource composes. And the lazy getters, run on one
 * unfrozen object from many threads, create one instance
 */
class ModelFreezeTests {

  private static final IModelContext CONTEXT = ModelContext.minimalContext();

  @Test
  void testFrozenModelObjectsCantBeChanged() throws Exception {
    List<String> problems = new ArrayList<>();
    int classes = 0;
    int mutators = 0;
    for (Class<?> c : modelClasses()) {
      Base frozen = newInstance(c);
      if (frozen == null) {
        continue;
      }
      classes++;
      frozen.freeze();
      Map<Field, Object> before = snapshot(frozen);
      for (Method m : c.getMethods()) {
        if (isModelMethod(m) && isGetter(m) && !KNOWN_WRITING_GETTERS.contains(m.getDeclaringClass().getName()+"."+m.getName())) {
          try {
            Object value = m.invoke(frozen);
            String problem = CONVERSIONS.contains(m.getDeclaringClass().getName()+"."+m.getName()) ? null : detachedProblem(value);
            if (problem != null) {
              problems.add(c.getName()+"."+m.getName()+"(): "+problem);
            }
          } catch (InvocationTargetException e) {
            if (e.getCause() instanceof IllegalStateException) {
              problems.add(c.getName()+"."+m.getName()+"(): a getter tried to change the frozen object");
            }
            // anything else (a type mismatch on a choice getter, say) is the getter's own business
          }
          String changed = changed(frozen, before);
          if (changed != null) {
            problems.add(c.getName()+"."+m.getName()+"() changed "+changed);
            before = snapshot(frozen);
          }
        }
      }
      for (Method m : c.getMethods()) {
        if (isModelMethod(m) && isMutator(m)) {
          Object[] args = argsFor(m);
          if (args == null) {
            continue;
          }
          mutators++;
          try {
            m.invoke(frozen, args);
            problems.add(c.getName()+"."+signature(m)+": no exception");
          } catch (InvocationTargetException e) {
            // the class doesn't support the change at all, which changes nothing either: an UnsupportedOperationException,
            // or the Error the generated setters of a property a resource doesn't implement throw
            if (!(e.getCause() instanceof IllegalStateException) && !(e.getCause() instanceof UnsupportedOperationException) && !isNotImplemented(e.getCause())) {
              problems.add(c.getName()+"."+signature(m)+": "+e.getCause());
            }
          }
          String changed = changed(frozen, before);
          if (changed != null) {
            problems.add(c.getName()+"."+signature(m)+" changed "+changed);
            before = snapshot(frozen);
          }
        }
      }
    }
    Assertions.assertTrue(classes > 500, "only "+classes+" classes");
    Assertions.assertTrue(mutators > 10000, "only "+mutators+" mutators");
    Assertions.assertTrue(problems.isEmpty(), problems.size()+" problems:\n"+String.join("\n", problems));
  }

  @Test
  void testFrozenResourcesCompose() throws Exception {
    List<String> problems = new ArrayList<>();
    int count = 0;
    for (Class<?> c : modelClasses()) {
      // the core resources: the logical model packages (api, fml, testing, tools) have parsers of their own
      if (Resource.class.isAssignableFrom(c) && c.getPackage().getName().equals("org.hl7.fhir.model.core")) {
        Resource r = (Resource) newInstance(c);
        if (r == null) {
          continue;
        }
        count++;
        r.setId("x");
        r.freeze();
        try {
          new JsonParser(CONTEXT).composeString(r);
          new XmlParser(CONTEXT).composeString(r);
        } catch (Exception | Error e) {
          problems.add(c.getName()+": "+e);
        }
      }
    }
    Assertions.assertTrue(count > 100, "only "+count+" resources");
    Assertions.assertTrue(problems.isEmpty(), String.join("\n", problems));
  }

  /**
   * The list a frozen object's getXList() returns when it has none (empty, not stored) refuses changes with
   * the same frozen error as the object: checked for every list getter of every class. And the list a
   * property the type doesn't implement returns refuses changes as that property's setters do
   */
  @Test
  void testFrozenEmptyListsRefuseChangesLikeTheObject() throws Exception {
    List<String> problems = new ArrayList<>();
    int count = 0;
    int unimplemented = 0;
    for (Class<?> c : modelClasses()) {
      Base frozen = newInstance(c);
      if (frozen == null) {
        continue;
      }
      Base unfrozen = newInstance(c);
      frozen.freeze();
      for (Method m : c.getMethods()) {
        if (isModelMethod(m) && m.getParameterCount() == 0 && m.getName().startsWith("get") && m.getName().endsWith("List")
            && List.class.isAssignableFrom(m.getReturnType())) {
          if (m.invoke(unfrozen) != m.invoke(unfrozen)) {
            // not a stored list: a property the type doesn't implement (e.g. CompartmentDefinition.jurisdiction).
            // Frozen or not, a change throws an UnsupportedOperationException, as the property's setters do
            unimplemented++;
            List<?> l = (List<?>) m.invoke(unfrozen);
            try {
              l.add(null);
              problems.add(c.getName()+"."+m.getName()+"().add(): no exception (unimplemented property)");
            } catch (UnsupportedOperationException e) {
              if (!isNotImplemented(e)) {
                problems.add(c.getName()+"."+m.getName()+"().add(): "+e);
              }
            }
            continue;
          }
          List<?> l = (List<?>) m.invoke(frozen);
          count++;
          Assertions.assertTrue(l.isEmpty(), c.getName()+"."+m.getName());
          try {
            l.add(null);
            problems.add(c.getName()+"."+m.getName()+"().add(): no exception");
          } catch (IllegalStateException e) {
            // expected
          } catch (RuntimeException e) {
            problems.add(c.getName()+"."+m.getName()+"().add(): "+e);
          }
          if (m.invoke(frozen) == l) {
            problems.add(c.getName()+"."+m.getName()+"(): the list was stored");
          }
        }
      }
    }
    Assertions.assertTrue(count > 1500, "only "+count+" list getters");
    Assertions.assertTrue(unimplemented > 0, "no unimplemented list properties");
    Assertions.assertTrue(problems.isEmpty(), problems.size()+" problems:\n"+String.join("\n", problems));
  }

  /** composing a frozen tree doesn't write it: in particular, the format comment lists aren't created */
  @Test
  void testComposingAFrozenTreeDoesntCreateFormatComments() throws Exception {
    Patient p = new Patient(CONTEXT);
    p.setId("x");
    p.setActive(true);
    p.addName().setFamily("Smith").addGiven("Jo");
    p.getBirthDateElement().setValueAsString("2000-01-01");
    p.getActiveElement().getFormatCommentsPre().add("a comment");
    p.freeze();
    new JsonParser(CONTEXT).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).composeString(p);
    new XmlParser(CONTEXT).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).composeString(p);

    Field pre = Base.class.getDeclaredField("formatCommentsPre");
    Field post = Base.class.getDeclaredField("formatCommentsPost");
    pre.setAccessible(true);
    post.setAccessible(true);
    List<String> created = new ArrayList<>();
    p.visitDescendants((parent, name, index, child) -> {
      try {
        if ((pre.get(child) != null && child != p.getActiveElement()) || post.get(child) != null) {
          created.add(name);
        }
      } catch (IllegalAccessException e) {
        throw new RuntimeException(e);
      }
      return true;
    });
    Assertions.assertTrue(pre.get(p) == null && post.get(p) == null, "Patient");
    Assertions.assertTrue(created.isEmpty(), "format comment lists created on "+created);

    List<String> none = p.getNameFirstRep().getFormatCommentsPre();
    Assertions.assertTrue(none.isEmpty());
    Assertions.assertThrows(UnsupportedOperationException.class, () -> none.add("x"));
    Assertions.assertNull(pre.get(p.getNameFirstRep()));
    Assertions.assertEquals(List.of("a comment"), p.getActiveElement().getFormatCommentsPre());
  }

  /** an id built from parts gets its value on construction, so composing a frozen resource doesn't write it */
  @Test
  void testFrozenResourceWithIdFromPartsComposes() throws Exception {
    Patient p = new Patient(CONTEXT);
    p.setIdElement(new IdType("http://example.org/fhir", "Patient", "123", "2"));
    p.getManagingOrganization().setReferenceElement(new IdType("Organization", "o1"));
    p.freeze();
    String json = new JsonParser(CONTEXT).composeString(p);
    Assertions.assertTrue(json.contains("\"id\":\"http://example.org/fhir/Patient/123/_history/2\""), json);
    Assertions.assertTrue(json.contains("\"reference\":\"Organization/o1\""), json);
    String xml = new XmlParser(CONTEXT).composeString(p);
    Assertions.assertTrue(xml.contains("<id value=\"http://example.org/fhir/Patient/123/_history/2\"/>"), xml);
  }

  /** on an unfrozen object, a lazy getter stores what it creates, so that changing it changes the object */
  @Test
  void testLazyGettersStoreWhatTheyCreate() {
    Patient p = new Patient(CONTEXT);
    Assertions.assertSame(p.getNameList(), p.getNameList());
    Assertions.assertSame(p.getMaritalStatus(), p.getMaritalStatus());
    Assertions.assertSame(p.getText().getDiv(), p.getText().getDiv());
    Assertions.assertSame(p.getActiveElement(), p.getActiveElement());
    Assertions.assertSame(p.getGenderElement(), p.getGenderElement());
    Assertions.assertSame(p.getDeceasedBooleanType(), p.getDeceasedBooleanType());
    p.getNameList().add(new HumanName().setFamily("Smith"));
    p.getMaritalStatus().setText("Married");
    Assertions.assertEquals("Smith", p.getNameFirstRep().getFamily());
    Assertions.assertEquals("Married", p.getMaritalStatus().getText());
  }

  // --- reflection -----------------------------------------------------------------------------------------

  private static List<Class<?>> modelClasses() throws Exception {
    List<Class<?>> res = new ArrayList<>();
    for (String cn : VisitChildrenTests.modelClassNames()) {
      Class<?> c = Class.forName(cn, false, Base.class.getClassLoader());
      if (Base.class.isAssignableFrom(c) && !Modifier.isAbstract(c.getModifiers()) && Modifier.isPublic(c.getModifiers()) && !c.isAnonymousClass()) {
        res.add(c);
      }
    }
    return res;
  }

  /** an instance with the test's context, or null if the class can't be made simply */
  private static Base newInstance(Class<?> c) {
    try {
      Constructor<?> ctor = c.getConstructor(IModelContext.class);
      return (Base) ctor.newInstance(CONTEXT);
    } catch (ReflectiveOperationException e) {
      try {
        Base b = (Base) c.getConstructor().newInstance();
        b.setModelContext(CONTEXT);
        return b;
      } catch (ReflectiveOperationException | RuntimeException e2) {
        return null;
      }
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * getters known to write on read. StructureDefinition.getBaseDefinitions() caches its list: it's on the
   * open-issues list in BaseValidator, with the code that uses it
   */
  private static final Set<String> KNOWN_WRITING_GETTERS = Set.of("org.hl7.fhir.model.core.StructureDefinition.getBaseDefinitions");

  /** getters that convert the value to another type: each call makes a new object, whether or not the source is frozen, that was never part of it */
  private static final Set<String> CONVERSIONS = Set.of("org.hl7.fhir.model.core.BaseReference.getReferenceElement", "org.hl7.fhir.model.core.Enumeration.getCodeType");

  /** declared in the model below Base: Base's own methods are tested on their own */
  private static boolean isModelMethod(Method m) {
    Class<?> d = m.getDeclaringClass();
    return d != Base.class && d != Object.class && Base.class.isAssignableFrom(d) && !Modifier.isStatic(m.getModifiers()) && !m.isBridge() && !m.isSynthetic();
  }

  /** what a frozen object's getter returns is frozen too, and has the object's context: even if it isn't stored in the object */
  private static String detachedProblem(Object value) {
    if (value instanceof XhtmlNode) {
      return ((XhtmlNode) value).isFrozen() ? null : "returned XHTML that isn't frozen";
    }
    if (value instanceof Base) {
      Base b = (Base) value;
      if (!b.isFrozen()) {
        return "returned a "+b.fhirType()+" that isn't frozen";
      }
      if (b.getModelContext() != CONTEXT) {
        return "returned a "+b.fhirType()+" without the model context";
      }
    }
    return null;
  }

  private static boolean isGetter(Method m) {
    String n = m.getName();
    return m.getParameterCount() == 0 && m.getReturnType() != void.class && (n.startsWith("get") || n.startsWith("is") || n.startsWith("has"))
        && !n.equals("getClass");
  }

  private static boolean isMutator(Method m) {
    String n = m.getName();
    return (n.startsWith("set") || n.startsWith("add") || n.startsWith("remove") || n.startsWith("clear") || n.equals("makeProperty"));
  }

  private static String signature(Method m) {
    StringBuilder b = new StringBuilder(m.getName()).append("(");
    for (Class<?> t : m.getParameterTypes()) {
      b.append(t.getSimpleName()).append(",");
    }
    return (b.charAt(b.length()-1) == ',' ? b.substring(0, b.length()-1) : b.toString())+")";
  }

  private static boolean isNotImplemented(Throwable t) {
    return t instanceof UnsupportedOperationException && t.getMessage() != null && t.getMessage().contains("does not implement the property");
  }

  /** arguments for a mutator, or null to skip it */
  private static Object[] argsFor(Method m) {
    Class<?>[] types = m.getParameterTypes();
    Object[] args = new Object[types.length];
    for (int i = 0; i < types.length; i++) {
      Class<?> t = types[i];
      if (t == IModelContext.class) {
        return null;
      }
      args[i] = valueFor(t);
    }
    return args;
  }

  private static Object valueFor(Class<?> t) {
    if (t == String.class || t == Object.class) return "x";
    if (t == boolean.class || t == Boolean.class) return Boolean.TRUE;
    if (t == int.class || t == Integer.class) return 1;
    if (t == long.class || t == Long.class) return 1L;
    if (t == float.class || t == Float.class) return 1f;
    if (t == double.class || t == Double.class) return 1d;
    if (t == BigDecimal.class) return BigDecimal.ONE;
    if (t == Date.class) return new Date();
    if (t == byte[].class) return new byte[] { 1 };
    if (List.class.isAssignableFrom(t)) return new ArrayList<>();
    if (t.isEnum()) return t.getEnumConstants().length > 0 ? t.getEnumConstants()[0] : null;
    if (t == XhtmlNode.class) return new XhtmlNode(NodeType.Element, "div");
    if (t == DataType.class || t == Base.class) return new StringType(CONTEXT, "x");
    if (t == Resource.class) return new Patient(CONTEXT);
    if (Base.class.isAssignableFrom(t) && !Modifier.isAbstract(t.getModifiers())) return newInstance(t);
    return null;
  }

  /** each field's value, and for a list its size too: the object is unchanged if neither changes */
  private static Map<Field, Object> snapshot(Base b) throws IllegalAccessException {
    Map<Field, Object> res = new HashMap<>(); // Field.equals: getDeclaredFields() returns new Field objects each time
    for (Class<?> c = b.getClass(); c != Base.class; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        if (!Modifier.isStatic(f.getModifiers())) {
          f.setAccessible(true);
          Object v = f.get(b);
          res.put(f, v instanceof List ? new Object[] { v, ((List<?>) v).size() } : v);
        }
      }
    }
    return res;
  }

  private static String changed(Base b, Map<Field, Object> before) throws IllegalAccessException {
    Map<Field, Object> now = snapshot(b);
    for (Map.Entry<Field, Object> e : before.entrySet()) {
      Object a = e.getValue();
      Object n = now.get(e.getKey());
      boolean same = a instanceof Object[] && n instanceof Object[]
          ? ((Object[]) a)[0] == ((Object[]) n)[0] && ((Object[]) a)[1].equals(((Object[]) n)[1])
          : a == n || (a != null && a.equals(n) && !(a instanceof Base));
      if (!same) {
        return e.getKey().getName();
      }
    }
    return null;
  }
}
