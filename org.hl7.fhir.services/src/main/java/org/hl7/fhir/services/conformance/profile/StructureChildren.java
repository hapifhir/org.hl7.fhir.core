package org.hl7.fhir.services.conformance.profile;

import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Property;
import org.hl7.fhir.utilities.i18n.I18nConstants;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the definitions in a context say the children of an element are: for an element of a structure definition,
 * the definitions of its children (the "child map"), and the properties that the element model parsers make from
 * them. Working these out means walking the snapshot, and following content references and types, and they are
 * asked for once per element parsed, and once per element per profile validated, so they are worked out once and
 * kept.
 * <p>
 * There is one of these for a context. The context holds it (as an analysis: see IWorkerContext.storeAnalysis), so
 * everything that uses the context shares it, and the context discards it whenever its definitions change. Get it
 * with {@link #of(IWorkerContext)} each time it's needed - don't keep it.
 * <p>
 * <b>Threads.</b> It's thread safe. Any number of threads can ask at once, and nothing is locked while an answer is
 * worked out, so two threads that ask for the same thing at the same time may both do the work. Only one of the
 * answers is kept, and both threads are given that one: for a given question, everyone gets the same objects.
 * <p>
 * <b>Scope.</b> Answers are kept by the url and version of the structure definition, not by the object. So a
 * structure definition that isn't the one the context has for that url (a copy that has been changed, or one that
 * is still being built) must not be asked about here if its children could differ. That was already so when
 * ProfileUtilities kept these itself, for as long as one ProfileUtilities was used.
 */
public class StructureChildren {

  /**
   * The StructureChildren for the context: the one the context holds, if it holds one, and otherwise a new one,
   * which the context is asked to hold. (A context that can't hold an analysis gets a new one every time, and so
   * nothing is remembered for it)
   */
  public static StructureChildren of(IWorkerContext context) {
    boolean canStore = context.canStoreAnalysis();
    Object stored = canStore ? context.retrieveAnalysis(StructureChildren.class) : null;
    if (stored instanceof StructureChildren) {
      return (StructureChildren) stored;
    }
    long version = context.getDefinitionsVersion();
    StructureChildren res = new StructureChildren(context);
    if (canStore) {
      context.storeAnalysis(StructureChildren.class, res, version);
      // another thread may have stored one at the same time: use whichever one the context has now
      stored = context.retrieveAnalysis(StructureChildren.class);
      if (stored instanceof StructureChildren) {
        return (StructureChildren) stored;
      }
    }
    return res;
  }

  private final IWorkerContext context;
  private final Map<String, SourcedChildDefinitions> childMaps = new ConcurrentHashMap<>();
  private final Map<String, PropertyList> propertyLists = new ConcurrentHashMap<>();
  // for resolving a profile (see findProfile): made when first needed, which is not often
  private volatile ProfileUtilities resolver;

  private StructureChildren(IWorkerContext context) {
    this.context = context;
  }

  // ------------------------------------------------------------------------------------------
  // child maps
  // ------------------------------------------------------------------------------------------

  /**
   * The definitions of the children of the element in the profile.
   *
   * @param chaseTypes if the element has no children in the profile, whether to return the children of its type
   * @param type if the types are being chased, and the element has more than one, the type to use. Can be null
   */
  public SourcedChildDefinitions getChildMap(StructureDefinition profile, ElementDefinition element, boolean chaseTypes, String type) throws DefinitionException {
    String cacheKey = "cm."+profile.getVersionedUrl()+"#"+(element.hasId() ? element.getId() : element.getPath())+"."+chaseTypes+(type == null ? "" : "/"+type);
    SourcedChildDefinitions cached = childMaps.get(cacheKey);
    if (cached != null) {
      return cached;
    }
    StructureDefinition src = profile;
    List<ElementDefinition> res = new ArrayList<ElementDefinition>();
    List<ElementDefinition> elements = profile.getSnapshot().getElementList();
    int iOffs = elements.indexOf(element) + 1;
    boolean walksIntoElement = elements.size() > iOffs && elements.get(iOffs).getPath().startsWith(element.getPath());
    if (element.getContentReference() != null && !walksIntoElement) {
      List<ElementDefinition> list = null;
      String id = null;
      if (element.getContentReference().startsWith("#")) {
        // internal reference
        id = element.getContentReference().substring(1);
        list = profile.getSnapshot().getElementList();
      } else if (element.getContentReference().contains("#")) {
        // external reference
        String ref = element.getContentReference();
        StructureDefinition sd = findProfile(element.getContentReferenceElement(), profile);
        if (sd == null) {
          throw new DefinitionException("unable to process contentReference '"+element.getContentReference()+"' on element '"+element.getId()+"'");
        }
        src = sd;
        list = sd.getSnapshot().getElementList();
        id = ref.substring(ref.indexOf("#")+1);
      } else {
        throw new DefinitionException("unable to process contentReference '"+element.getContentReference()+"' on element '"+element.getId()+"'");
      }

      for (ElementDefinition e : list) {
        if (id.equals(e.getId()))
          return getChildMap(src, e, true, null);
      }
      throw new DefinitionException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_NAME_REFERENCE__AT_PATH_, element.getContentReference(), element.getPath()));

    } else {
      String path = element.getPath();
      for (int index = elements.indexOf(element) + 1; index < elements.size(); index++) {
        ElementDefinition e = elements.get(index);
        if (e.getPath().startsWith(path + ".")) {
          // We only want direct children, not all descendants
          if (!e.getPath().substring(path.length()+1).contains("."))
            res.add(e);
        } else
          break;
      }
      if (res.isEmpty() && chaseTypes) {
        // we've got no in-line children. Some consumers of this routine will figure this out for themselves but most just want to walk into
        // the type children.
        src = null;
        if (type != null) {
          src = context.fetchTypeDefinition(type);
        } else if (element.getTypeList().isEmpty()) {
          throw new DefinitionException("No defined children and no type information on element '"+element.getId()+"'");
        } else if (element.getTypeList().size() > 1) {
          // this is a problem. There's two separate but related issues
          // the first is what's going on here - the profile has walked into an element without fixing the type
          //   this might be ok - maybe it's just going to constrain extensions for all types, though this is generally a bad idea
          //   but if that's all it's doing, we'll just pretend we have an element. Only, it's not really an element so that might
          //   blow up on us later in mystifying ways. We'll have to wear it though, because there's profiles out there that do this
          // the second problem is whether this should be some common descendent of Element - I'm not clear about that
          //   left as a problem for the future.
          //
          // this is what the code was prior to 2025-08-27:
          //   throw new DefinitionException("No defined children and multiple possible types '"+element.typeSummary()+"' on element '"+element.getId()+"'");
          src = context.fetchTypeDefinition("Element");
        } else if (element.getTypeList().get(0).getProfileList().size() > 1) {
          throw new DefinitionException("No defined children and multiple possible type profiles '"+element.typeSummary()+"' on element '"+element.getId()+"'");
        } else if (element.getTypeList().get(0).hasProfile()) {
          src = findProfile(element.getTypeList().get(0).getProfileList().get(0), profile);
          if (src == null) {
            throw new DefinitionException("No defined children and unknown type profile '"+element.typeSummary()+"' on element '"+element.getId()+"'");
          }
        } else {
          src = context.fetchTypeDefinition(element.getTypeList().get(0).getWorkingCode());
          if (src == null) {
            throw new DefinitionException("No defined children and unknown type '"+element.typeSummary()+"' on element '"+element.getId()+"'");
          }
        }
        SourcedChildDefinitions scd  = getChildMap(src, src.getSnapshot().getElementFirstRep(), false, null);
        res = scd.getList();
      }
      SourcedChildDefinitions result  = new SourcedChildDefinitions(src, res);
      // not computeIfAbsent: this method calls itself while working out an entry, which a ConcurrentHashMap doesn't
      // allow. Two threads may both work out the same entry, and then they both get the one that was kept
      SourcedChildDefinitions existing = childMaps.putIfAbsent(cacheKey, result);
      return existing != null ? existing : result;
    }
  }

  // ------------------------------------------------------------------------------------------
  // property lists (for the element model: see Property.getChildProperties)
  // ------------------------------------------------------------------------------------------

  /**
   * The properties of the children of an element, as the element model works them out (Property.getChildProperties),
   * with the same properties in the order that the XML parser wants them in. It can't be changed
   */
  public static final class PropertyList extends AbstractList<Property> implements RandomAccess {
    // sort properties according to their name longest first, so .requestOrganizationReference comes
    // first before .request[x], and therefore the longer property names get evaluated first
    private static final Comparator<Property> LONGEST_NAME_FIRST = new Comparator<Property>() {
      @Override
      public int compare(Property o1, Property o2) {
        return o2.getName().length() - o1.getName().length();
      }
    };

    private final Property[] items;
    private final List<Property> longestNameFirst;

    private PropertyList(List<Property> list) {
      items = list.toArray(new Property[0]);
      List<Property> sorted = new ArrayList<Property>(list);
      Collections.sort(sorted, LONGEST_NAME_FIRST);
      longestNameFirst = Collections.unmodifiableList(sorted);
    }

    @Override
    public Property get(int index) {
      return items[index];
    }

    @Override
    public int size() {
      return items.length;
    }

    /** the same properties, longest name first (the order doesn't depend on what is being matched) */
    public List<Property> longestNameFirst() {
      return longestNameFirst;
    }
  }

  /**
   * The properties in the list, longest name first: the order that the XML parser has to try them in. A list from
   * {@link #getProperties(String)} already knows; any other list is sorted (a copy of it)
   */
  public static List<Property> longestNameFirst(List<Property> properties) {
    if (properties instanceof PropertyList) {
      return ((PropertyList) properties).longestNameFirst();
    }
    List<Property> sorted = new ArrayList<Property>(properties);
    Collections.sort(sorted, PropertyList.LONGEST_NAME_FIRST);
    return sorted;
  }

  /**
   * @return the properties that have been kept under this key, or null
   */
  public List<Property> getProperties(String key) {
    return propertyLists.get(key);
  }

  /**
   * Keep the properties under this key - unless another thread has kept some under it in the meantime.
   *
   * @return the list that is kept under the key: use this, not the list that was passed in
   */
  public List<Property> keepProperties(String key, List<Property> properties) {
    PropertyList list = new PropertyList(properties);
    PropertyList existing = propertyLists.putIfAbsent(key, list);
    return existing != null ? existing : list;
  }

  // ------------------------------------------------------------------------------------------
  // resolving profiles
  // ------------------------------------------------------------------------------------------

  /**
   * Resolve a reference to a profile, as ProfileUtilities.findProfile does for a ProfileUtilities that has the
   * context's own parameters (its expansion parameters, which is where the default, forced and checked profile
   * versions come from). What's kept here has to be the same whoever asks, so it's always resolved that way
   */
  public StructureDefinition findProfile(UriType ref, Resource source) {
    return resolver().findProfile(ref, source);
  }

  /** as {@link #findProfile(UriType, Resource)}, for a url as a string */
  public StructureDefinition findProfileStr(String ref, Resource source) {
    return resolver().findProfileStr(ref, source);
  }

  private ProfileUtilities resolver() {
    ProfileUtilities res = resolver;
    if (res == null) {
      // two threads may each make one; they do the same job, and one of them is kept
      res = new ProfileUtilities(context, null, null);
      resolver = res;
    }
    return res;
  }

}
