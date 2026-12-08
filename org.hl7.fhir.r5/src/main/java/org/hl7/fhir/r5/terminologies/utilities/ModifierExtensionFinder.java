package org.hl7.fhir.r5.terminologies.utilities;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.hl7.fhir.r5.model.BackboneElement;
import org.hl7.fhir.r5.model.BackboneType;
import org.hl7.fhir.r5.model.Base;
import org.hl7.fhir.r5.model.DomainResource;
import org.hl7.fhir.r5.model.Extension;
import org.hl7.fhir.r5.model.Parameters;
import org.hl7.fhir.r5.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r5.model.Property;
import org.hl7.fhir.r5.model.Resource;
import org.hl7.fhir.utilities.UserDataNames;

/**
 * Finds modifier extensions in a terminology resource (or in the parameters of a request). The terminology
 * services understand none, and a modifier extension changes the meaning of what it's on - and there's
 * nowhere in these resources where that doesn't matter - so a resource or a parameter with one can't be used,
 * wherever it is, whether or not the operation reads that element (tx-ecosystem test suite 'modifiers').
 *
 * What a resource was found to have is kept in its user data, so a (large) resource that is used again and
 * again is only walked once
 */
public class ModifierExtensionFinder {

  /**
   * The only implicit rules the terminology services understand: content converted from another FHIR version
   * that left out a code the other version requires
   */
  public static final String IMPLICIT_RULES_UNDERSTOOD = "https://hl7.org/fhir/implicit-rules/omitted-mandatory-interversion-code";

  /**
   * The resource's implicit rules, if it has rules that aren't understood (anything but IMPLICIT_RULES_UNDERSTOOD),
   * else null. Implicit rules may change the meaning of anything in the resource, so a resource with rules that
   * aren't understood can't be used, like one with a modifier extension (tx-ecosystem test suite 'implicit-rules')
   */
  public static String unknownImplicitRules(Resource resource) {
    if (resource == null || !resource.hasImplicitRules() || IMPLICIT_RULES_UNDERSTOOD.equals(resource.getImplicitRules())) {
      return null;
    }
    return resource.getImplicitRules();
  }

  public static class Found {
    private final String path;
    private final String name;
    private final String urls;

    private Found(String path, String name, String urls) {
      this.path = path;
      this.name = name;
      this.urls = urls;
    }

    /** where the modifier extension is: ValueSet.compose.include[0], Parameters.parameter[2] */
    public String getPath() {
      return path;
    }

    /** for a parameter, its name */
    public String getName() {
      return name;
    }

    /** the url(s) of the modifier extension(s), comma separated */
    public String getUrls() {
      return urls;
    }
  }

  /**
   * What's cached on a resource: what was found in it, and the resource it was found in. copy() may copy user
   * data (Base.isCopyUserData, as snapshot generation sets it), and a copy may then be changed - an expansion
   * made from a value set has no compose, say - so the answer only stands for the resource it was worked out for
   */
  private static class Cached {
    private final Resource owner;
    private final Found found;

    private Cached(Resource owner, Found found) {
      this.owner = owner;
      this.found = found;
    }
  }

  /**
   * The first element in the resource with a modifier extension (the resource itself, then its elements, in
   * document order), or null if there is none
   */
  public static Found find(Resource resource) {
    Object cached = resource.getUserData(UserDataNames.tx_modifier_extensions);
    if (cached instanceof Cached && ((Cached) cached).owner == resource) {
      return ((Cached) cached).found;
    }
    Found found = find(resource, resource.fhirType());
    resource.setUserData(UserDataNames.tx_modifier_extensions, new Cached(resource, found));
    return found;
  }

  /**
   * The first parameter (or part) of the request with a modifier extension, or null if there is none. The
   * resources the parameters carry are not looked at here: they are checked as what they are, when they are used
   */
  public static Found findInParameters(Parameters parameters) {
    if (parameters == null) {
      return null;
    }
    int i = 0;
    for (ParametersParameterComponent p : parameters.getParameter()) {
      Found f = findInParameter(p, "Parameters.parameter[" + i + "]");
      if (f != null) {
        return f;
      }
      i++;
    }
    return null;
  }

  private static Found findInParameter(ParametersParameterComponent p, String path) {
    String urls = urls(p.getModifierExtension());
    if (urls != null) {
      return new Found(path, p.getName(), urls);
    }
    if (p.hasValue()) {
      Found f = find(p.getValue(), path + ".value");
      if (f != null) {
        return new Found(f.getPath(), p.getName(), f.getUrls());
      }
    }
    int i = 0;
    for (ParametersParameterComponent part : p.getPart()) {
      Found f = findInParameter(part, path + ".part[" + i + "]");
      if (f != null) {
        return f;
      }
      i++;
    }
    return null;
  }

  private static String urls(List<Extension> modifiers) {
    if (modifiers == null || modifiers.isEmpty()) {
      return null;
    }
    Set<String> urls = new LinkedHashSet<>();
    for (Extension e : modifiers) {
      urls.add(e.getUrl());
    }
    return String.join(", ", urls);
  }

  private static List<Extension> modifiers(Base b) {
    if (b instanceof DomainResource) {
      return ((DomainResource) b).getModifierExtension();
    } else if (b instanceof BackboneElement) {
      return ((BackboneElement) b).getModifierExtension();
    } else if (b instanceof BackboneType) {
      return ((BackboneType) b).getModifierExtension();
    }
    return null;
  }

  private static Found find(Base b, String path) {
    String urls = (b instanceof DomainResource || b instanceof BackboneElement || b instanceof BackboneType) && hasModifiers(b) ? urls(modifiers(b)) : null;
    if (urls != null) {
      return new Found(path, null, urls);
    }
    if (b.isPrimitive()) {
      return null;
    }
    for (Property p : b.children()) {
      // an extension can't have a modifier extension
      if (!p.hasValues() || "extension".equals(p.getName()) || "modifierExtension".equals(p.getName())) {
        continue;
      }
      int i = 0;
      for (Base child : p.getValues()) {
        if (child != null) {
          Found f = find(child, path + "." + p.getName().replace("[x]", "") + (p.isList() ? "[" + i + "]" : ""));
          if (f != null) {
            return f;
          }
        }
        i++;
      }
    }
    return null;
  }

  private static boolean hasModifiers(Base b) {
    return b instanceof DomainResource ? ((DomainResource) b).hasModifierExtension()
      : b instanceof BackboneElement ? ((BackboneElement) b).hasModifierExtension()
      : ((BackboneType) b).hasModifierExtension();
  }
}
