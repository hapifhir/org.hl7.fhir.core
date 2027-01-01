package org.hl7.fhir.services.context;

import java.util.List;
import java.util.Set;

/**
 * The questions that are asked of a context about the types it has definitions for: which names are resources,
 * primitive types, data types, canonical resources. They are asked very often, so an implementation answers them
 * from an index, not by going through the definitions.
 *
 * <h2>Changes in 7.0.12 (towards a worker context that threads can share)</h2>
 * <ul>
 * <li>This interface is new. A context provides it with IWorkerContext.typeServices()</li>
 * <li>getResourceNames(), getResourceNamesAsSet(), isPrimitiveType() and isDataType() moved here from IWorkerContext,
 *   where they are deprecated for removal</li>
 * <li>isResource(), isCanonicalResource() and getCanonicalResourceNames() moved here from ContextUtilities, which is
 *   deprecated. They are answered from the definitions the context has now: nothing is kept that goes stale when a
 *   definition is added</li>
 * <li>getConcreteResourceNames() and getConcreteResourceNamesAsSet() are new</li>
 * <li>What is returned must not be changed. In a sealed context (see IWorkerContext.isSealed()) all of this is meant
 *   to be safe to ask from any thread</li>
 * </ul>
 */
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
   * @param type the name of a type
   * @return whether resources of the type are metadata resources: the type says that it implements MetadataResource
   *   (directly, or through what it is based on or implements). For versions of FHIR before R5, where no definition
   *   says so, the known list (VersionUtilities.getMetadataResourceNames) counts too
   */
  public boolean isMetadataResource(String type);

  /**
   * @return the names of the concrete resource types that are metadata resources (see isMetadataResource), sorted
   *   alphabetically (don't change it)
   */
  public List<String> getMetadataResourceNames();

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
