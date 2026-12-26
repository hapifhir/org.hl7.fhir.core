package org.hl7.fhir.services.context;

import java.util.List;
import java.util.Set;

public interface IContextTypeServices {

  /**
   * @return a list of the resource names defined for this version (sorted alphabetically)
   */
  public List<String> getResourceNames();

  /**
   *
   * @return a set of the resource names defined for this version (don't change it)
   */
  public Set<String> getResourceNamesAsSet();

  /**
   * return whether type is primitive type. This is called a lot, and needs a high performance implementation
   * @param type
   * @return
   */
  public boolean isPrimitiveType(String type);

  /**
   * return whether type is data type. This is called a lot, and needs a high performance implementation
   * @param type
   * @return
   */
  public boolean isDataType(String type);

  /**
   * @param type the name of a type
   * @return whether it's a resource type: a concrete one that the context has a definition for, or an abstract one
   *   defined in the FHIR specification (Resource, DomainResource...)
   */
  public boolean isResource(String type);

  /**
   * @param type the name of a type
   * @return whether resources of the type are canonical resources: the type specializes CanonicalResource, or says
   *   that it implements it. For versions of FHIR before R5, the known list for the version counts too
   */
  public boolean isCanonicalResource(String type);

  /**
   * @return the names of the concrete resource types that are canonical resources (see isCanonicalResource), sorted
   *   alphabetically (don't change it)
   */
  public List<String> getCanonicalResourceNames();

  /**
   * @return the names of the concrete resource types that the context has definitions for: the resources that
   *   aren't abstract, sorted alphabetically (don't change it)
   */
  public List<String> getConcreteResourceNames();

  /**
   * @return the names of the concrete resource types, as a set (don't change it)
   */
  public Set<String> getConcreteResourceNamesAsSet();
}
