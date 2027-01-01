package org.hl7.fhir.services.conformance.profile;

import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Property;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.utilities.i18n.I18nConstants;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;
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
 * <b>Scope.</b> An answer is found by the url and version of the structure definition, but it is only used for the
 * same structure definition object, and the same element definition object, that it was worked out for. So a
 * structure definition that isn't the one that was asked about before - a copy, one that is still being built, one
 * that has been given a new snapshot - gets an answer of its own, which then takes the place of the one that was
 * kept. A structure definition with no url is never kept: there's nothing to find it by.
 * <p>
 * <b>Size.</b> What is kept is bounded by the definitions: there is at most one child map for each element of each
 * structure definition (for each way of asking), and one property list for each element and each type that the
 * definitions allow there. Nothing that comes from the content being parsed or validated (an element name, an
 * xsi:type) is part of what an answer is kept under unless the definitions make the answer depend on it.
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
    if (!canStore) {
      return new StructureChildren(context);
    }
    // storing one replaces the one that the context has. So only one thread at a time looks and then stores: otherwise
    // two threads that both find nothing each store their own, and the one that stored first goes on to use something
    // that the context no longer has, and that nobody else will ever be given. Nothing else happens while this is held,
    // and it's only got to when the context has none (once, and then once each time its definitions change)
    synchronized (CREATE_LOCK) {
      stored = context.retrieveAnalysis(StructureChildren.class);
      if (stored instanceof StructureChildren) {
        return (StructureChildren) stored;
      }
      long version = context.getDefinitionsVersion();
      StructureChildren res = new StructureChildren(context);
      // if the definitions have changed since the version was read, it isn't stored, and it's just for this caller
      context.storeAnalysis(StructureChildren.class, res, version);
      return res;
    }
  }

  private static final Object CREATE_LOCK = new Object();

  private final IWorkerContext context;
  private final Map<String, ChildMapEntry> childMaps = new ConcurrentHashMap<>();
  private final Map<String, PropertyListEntry> propertyLists = new ConcurrentHashMap<>();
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
    return getChildMap(profile, element, chaseTypes, type, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  /**
   * @param followed the elements whose contentReference has been followed to get here, to catch a reference that leads back to one of them
   */
  private SourcedChildDefinitions getChildMap(StructureDefinition profile, ElementDefinition element, boolean chaseTypes, String type, Set<ElementDefinition> followed) throws DefinitionException {
    // a structure definition with no url (the JSON parser makes one to wrap a bare data type) has nothing to be found by
    String cacheKey = !profile.hasUrl() ? null : "cm."+profile.getVersionedUrl()+"#"+(element.hasId() ? element.getId() : element.getPath())+"."+chaseTypes+(type == null ? "" : "/"+type);
    if (cacheKey != null) {
      ChildMapEntry cached = childMaps.get(cacheKey);
      if (cached != null && cached.isFor(profile, element)) {
        return cached.children;
      }
    }
    StructureDefinition src = profile;
    List<ElementDefinition> res = new ArrayList<ElementDefinition>();
    List<ElementDefinition> elements = profile.getSnapshot().getElementList();
    int iOffs = elements.indexOf(element) + 1;
    // an element with no path (or one that follows it) is broken, and has no children here: see the check on the paths below
    String nextPath = elements.size() > iOffs ? elements.get(iOffs).getPath() : null;
    boolean walksIntoElement = nextPath != null && element.getPath() != null && nextPath.startsWith(element.getPath());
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
        if (id.equals(e.getId())) {
          if (e == element || (id.equals(element.getId()) && src.hasUrl() && src.getVersionedUrl().equals(profile.getVersionedUrl()))) {
            // the element refers to itself for its content: it has no children, and asking again would never end
            throw new DefinitionException("The contentReference '"+element.getContentReference()+"' on element '"+element.getId()+"' refers to the element itself");
          }
          if (!followed.add(element) || followed.contains(e)) {
            // ... and so would elements that refer to each other (a to b, and b to a)
            throw new DefinitionException("The contentReference '"+element.getContentReference()+"' on element '"+element.getId()+"' leads back to an element that refers to it");
          }
          return getChildMap(src, e, true, null, followed);
        }
      }
      throw new DefinitionException(context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_NAME_REFERENCE__AT_PATH_, element.getContentReference(), element.getPath()));

    } else {
      String path = element.getPath();
      for (int index = elements.indexOf(element) + 1; index < elements.size(); index++) {
        ElementDefinition e = elements.get(index);
        if (e.getPath() != null && path != null && e.getPath().startsWith(path + ".")) {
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
      if (cacheKey == null) {
        return result;
      }
      // not computeIfAbsent: this method calls itself while working out an entry, which a ConcurrentHashMap doesn't
      // allow. Two threads may both work out the same entry, and then they both get the one that was kept
      ChildMapEntry mine = new ChildMapEntry(profile, element, result);
      ChildMapEntry existing = childMaps.putIfAbsent(cacheKey, mine);
      if (existing == null) {
        return result;
      } else if (existing.isFor(profile, element)) {
        return existing.children;
      } else {
        // what was kept is for another structure definition object with this url, or for this one before its snapshot
        // was replaced. This is the one being used now, so it's the one to keep
        childMaps.put(cacheKey, mine);
        return result;
      }
    }
  }

  /** a child map, and the objects it was worked out for: it's only an answer for those (see the class documentation) */
  private static final class ChildMapEntry {
    private final StructureDefinition profile;
    private final ElementDefinition element;
    private final SourcedChildDefinitions children;

    private ChildMapEntry(StructureDefinition profile, ElementDefinition element, SourcedChildDefinitions children) {
      this.profile = profile;
      this.element = element;
      this.children = children;
    }

    private boolean isFor(StructureDefinition profile, ElementDefinition element) {
      return this.profile == profile && this.element == element;
    }
  }

  /** how many child maps are being kept. For testing */
  public int childMapCount() {
    return childMaps.size();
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
   * getProperties or keepProperties already knows; any other list is sorted (a copy of it)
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
   * @param key what the properties are kept under. Null if they can't be kept (see Property.getChildProperties)
   * @return the properties that have been kept under this key for this element of this structure definition, or null
   */
  public List<Property> getProperties(String key, StructureDefinition structure, ElementDefinition definition) {
    if (key == null) {
      return null;
    }
    PropertyListEntry entry = propertyLists.get(key);
    return entry != null && entry.isFor(structure, definition) ? entry.list : null;
  }

  /**
   * Keep the properties under this key, for this element of this structure definition - unless another thread has
   * kept some for it in the meantime.
   *
   * @param key what the properties are kept under. Null if they can't be kept
   * @return the list to use, not the list that was passed in: the one that is kept, if one is
   */
  public List<Property> keepProperties(String key, StructureDefinition structure, ElementDefinition definition, List<Property> properties) {
    PropertyListEntry mine = new PropertyListEntry(structure, definition, new PropertyList(properties));
    if (key == null) {
      return mine.list;
    }
    PropertyListEntry existing = propertyLists.putIfAbsent(key, mine);
    if (existing == null) {
      return mine.list;
    } else if (existing.isFor(structure, definition)) {
      return existing.list;
    } else {
      // as for a child map: what was kept is for other objects, and these are the ones being used now
      propertyLists.put(key, mine);
      return mine.list;
    }
  }

  /** a property list, and the objects it was worked out for: it's only an answer for those */
  private static final class PropertyListEntry {
    private final StructureDefinition structure;
    private final ElementDefinition definition;
    private final PropertyList list;

    private PropertyListEntry(StructureDefinition structure, ElementDefinition definition, PropertyList list) {
      this.structure = structure;
      this.definition = definition;
      this.list = list;
    }

    private boolean isFor(StructureDefinition structure, ElementDefinition definition) {
      return this.structure == structure && this.definition == definition;
    }
  }

  /** how many property lists are being kept. For testing */
  public int propertyListCount() {
    return propertyLists.size();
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
      // two threads may each make one; they do the same job, and one of them is kept. It's used from every thread,
      // so it's given everything it would otherwise make or change on first use, before anyone else can see it
      res = new ProfileUtilities(context, null, null);
      // the context's parameters, as they are now (the context drops this object if they change), and frozen, so
      // that reading them from several threads changes nothing
      Parameters parameters = context.getExpansionParameters();
      if (parameters != null && !parameters.isFrozen()) {
        if (parameters.getModelContext() == null) {
          parameters.setModelContext(context.getModelContext());
        }
        parameters.freeze();
      }
      res.setParameters(parameters);
      res.setXver(xverFor(context));
      resolver = res;
    }
    return res;
  }

  /** the cross-version extension manager for the context: the one the context holds, if it holds one (as SnapshotGenerator does) */
  private static XVerExtensionManager xverFor(IWorkerContext context) {
    if (!context.canStoreAnalysis()) {
      return XVerExtensionManagerFactory.createExtensionManager(context);
    }
    Object stored = context.retrieveAnalysis(XVerExtensionManager.class);
    if (stored instanceof XVerExtensionManager) {
      return (XVerExtensionManager) stored;
    }
    long version = context.getDefinitionsVersion(); // before it's made: see storeAnalysis()
    XVerExtensionManager xver = XVerExtensionManagerFactory.createExtensionManager(context);
    context.storeAnalysis(XVerExtensionManager.class, xver, version);
    return xver;
  }

}
