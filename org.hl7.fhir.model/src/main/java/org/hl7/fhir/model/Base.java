package org.hl7.fhir.model;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, \
  are permitted provided that the following conditions are met:
  
   * Redistributions of source code must retain the above copyright notice, this \
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, \
     this list of conditions and the following disclaimer in the documentation \
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS \"AS IS\" AND \
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED \
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. \
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, \
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT \
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR \
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, \
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) \
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE \
  POSSIBILITY OF SUCH DAMAGE.
  */

import ca.uhn.fhir.model.api.IElement;
import lombok.Getter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;

import java.io.Serializable;
import java.util.*;

/**
 * Base class that sits below all FHIR Objects
 *
 * <h2>Threads: anything shared must be frozen</h2>
 *
 * You can use Base derived objects across threads in four different ways:
 * <ol>
 * <li>write, read, etc on one thread at a time - this is perfectly safe</li>
 * <li>write in one thread, copy the object, and then share it with other threads, each with their own copy</li>
 * <li>write in one thread and read in more than one thread at a time - with a major caveat, see below</li>
 * <li>write in one thread, freeze the object, and then share it with other threads</li>
 * </ol>
 *
 * The problem with the second model is that the reader functions getX() of various kinds do some
 * lazy construction. Writing to the objects in one thread and then sharing them for reading is safe
 * <b>if and only if</b> you do not use the getters that perform lazy construction.
 *
 * <p>In practice this means: check hasX() before any use of any getX() variant.
 *
 * <p>Note: this is hard to do; the objects want you to just use getX(), and they work the way they work for
 * compatibility with previous FHIR versions R2-R5, and it's easiest to use these getters.
 *
 * <p>If you freeze the object before sharing, then the getters do not perform lazy construction, or they do it
 * in a thread-safe fashion. For this reason, it is highly recommended to freeze the objects before reading
 * them in a multi-threaded fashion.
 *
 * <h3>Freezing: Details</h3>
 * Unless every reader keeps to the hasX() rule above, an object (or tree) that more than one thread uses must 
 * be frozen (freeze()) before any other thread can see it. Ramifications:
 * <ul>
 * <li><b>Reading an unfrozen object through its getters is not thread safe.</b> Getters write: getX() creates a missing element 
 *   (when Configuration.doAutoCreate()), getXList() creates a missing list, and getXFirstRep() adds an 
 *   element to an empty list. Two threads reading the same unfrozen object can each add a first element, 
 *   or one can see a list while the other is adding to it. Reading is not "obviously safe", so a tree 
 *   that is shared because it's only read (a cached conformance resource, say) should still be frozen.</li>
 * <li><b>Freeze before sharing, not after.</b> Freezing doesn't wait for, undo or detect a change already 
 *   under way in another thread: once a second thread can see the tree, it's too late to freeze it.</li>
 * <li><b>Share it with a safe handoff.</b> Freezing doesn't publish the tree. Hand it to other threads in a 
 *   way that makes everything written before the handoff visible to them: starting the thread, submitting 
 *   to an executor, a concurrent collection, a lock, or a volatile or final field. Do that after freeze(), 
 *   and the other threads see both the content and the frozen state.</li>
 * <li><b>Frozen getters never write.</b> On a frozen object, getX() for a missing element returns a 
 *   detached, empty, frozen element, getXList() for a missing list returns an empty list that isn't 
 *   stored, and getXFirstRep() on an empty list returns a detached frozen element. So reading code works 
 *   unchanged, but each such call allocates: in hot paths, test hasX() first. The detached element isn't 
 *   part of the tree, so two calls return different objects.</li>
 * <li><b>Every change throws IllegalStateException</b> ("This X is frozen and cannot be changed"): setters, 
 *   addX(), the list operations of getXList() (including on the empty list above), setProperty(), 
 *   makeProperty() (even when the child exists: it says the caller is about to write), addChild(), 
 *   removeChild(), and copyValues() into a frozen target. Writing through a getter (getX().setY(..)) 
 *   throws too, instead of losing the change on a detached element.</li>
 * <li><b>The model context is frozen with the content</b>: see freeze(). Make it consistent first.</li>
 * <li><b>Freezing reaches what forEachChild() reaches.</b> An object that sits in more than one tree is 
 *   frozen in all of them. Objects held in user data are not part of the tree, and aren't frozen.</li>
 * <li><b>User data stays writable</b> after freeze(): it's a thread safe side channel (a ConcurrentHashMap). 
 *   freezeUserData() closes it too.</li>
 * <li><b>Format comments and validation information are frozen with the content</b>: addFormatCommentsPre(), 
 *   addFormatCommentsPost(), copyFormatComments() and addDefinition() throw IllegalStateException, and on a 
 *   frozen object getFormatCommentsPre() and getFormatCommentsPost() return unmodifiable lists.</li>
 * <li><b>Not covered by freezing:</b> the resource that a reference points to (BaseReference.getResource(): it's 
 *   not part of the tree), the bytes in the array that Base64BinaryType.getValue() returns, and whether the
 *   entries of getValidationInfo() say valid (which is safe to set on a shared tree). Don't change the others on a shared tree. Nor are lists, iterators 
 *   and maps obtained from the XHTML of a narrative before it was frozen (see XhtmlNode.freeze()).</li>
 * <li><b>Dates</b>: getValue() on a frozen date type returns a copy of its Date. But a Date that was passed to 
 *   setValue(), or got from getValue(), before the object was frozen is the one it holds: don't change it.</li>
 * <li><b>To change a shared tree</b>, don't unfreeze it (other threads may be reading it): copy() it (the 
 *   copy isn't frozen), change the copy, freeze the copy, and publish it in place of the original. 
 *   unfreeze() is only for a tree no other thread can see any more.</li>
 * <li><b>Java serialisation doesn't carry the frozen state</b>: a deserialised tree is unfrozen.</li>
 * </ul>
 * Nothing in the model backs this up for an unfrozen object: the getters take no lock, and neither the 
 * fields nor the frozen flags are volatile. Freezing first, and the safe handoff, are what make sharing 
 * work. (User data is the exception: its map is safe to use from several threads)
 */
public abstract class Base implements Serializable, IBase, IElement {

  //region class members

  /**
   * 1. context
   *
   * This might be null, in which case no context has been provided, and no version information is available
   *
   * Note that the model context isn't Serializable, so although Base is, a tree that has a model context 
   * can't be Java serialised (it fails with NotSerializableException). If you think that's a problem, 
   * discuss it on https://chat.fhir.org/#narrow/channel/179167-hapi
    */
  @Getter protected IModelContext modelContext;

  /**
   * 2. Freezing support.
   *
   * The object can be frozen (thread-safe support). Once frozen, any changes are rejected. See the class 
   * documentation: anything shared between threads must be frozen first.
   *
   * That includes the modelContext: it is frozen with the content (see freeze())
   *
   * Note that a frozen object can be unfrozen
   *
   * Transient: freezing isn't serialised (PrimitiveType is Externalizable and writes only its value, 
   * so it couldn't be carried consistently). A deserialised tree is unfrozen
   *
   * Not volatile: it's set before the object is shared, and the handoff makes it visible to other threads
   */
  @Getter private transient boolean frozen;

  /**
   * freezing the userData is a choice; it's a thread safe side channel. Transient, as frozen is
   */
  @Getter private transient boolean userDataFrozen;

  /**
   * 3. User data. User appended data items - allow users to add extra information to the class
   */
  /**
   * user data. Thread safe: the map is a ConcurrentHashMap, created lazily with a compare-and-set so that two threads
   * creating it at the same time can't each build their own map and lose the other's entries. Note that a
   * ConcurrentHashMap can't hold null values - setting a null value removes the entry
   */
  private transient volatile Map<String, Object> userData;

  /**
   * Stored in place of a null value, which a ConcurrentHashMap can't hold: setUserData(name, null) leaves
   * hasUserData(name) true (and getUserData(name) null), as it always has in R4 (HAPI depends on that)
   */
  private static final Object NULL_USER_DATA = new Object();

  @SuppressWarnings("rawtypes")
  private static final java.util.concurrent.atomic.AtomicReferenceFieldUpdater<Base, Map> USER_DATA =
      java.util.concurrent.atomic.AtomicReferenceFieldUpdater.newUpdater(Base.class, Map.class, "userData");

  /**
   * 4. Post Validation Definition information. The list is never changed once it's here: adding to it replaces it
   * with a longer one (see addDefinition), so it can be read while another thread adds to it
   */
  private transient volatile List<ValidationInformation> validationInfo;
  @SuppressWarnings("rawtypes")
  private static final java.util.concurrent.atomic.AtomicReferenceFieldUpdater<Base, List> VALIDATION_INFO =
      java.util.concurrent.atomic.AtomicReferenceFieldUpdater.newUpdater(Base.class, List.class, "validationInfo");

  /**
   * 5. comment support - some formats carry comments, and they are captured here
   */
  private List<String> formatCommentsPre;
  private List<String> formatCommentsPost;

  //endregion

  //region version/context

  public Base() {
    this.modelContext = null;
  }

  public Base(IModelContext modelContext) {
    this.modelContext = modelContext;
  }

  /**
   * Set the model context. Adoption only: an instance without a context can be given one, and 
   * re-asserting the same context is a (fast) no-op, but changing an existing context throws. 
   * The generated classes override this to cascade the context to all their children - the 
   * early return also cuts that recursion off, since a subtree whose root already carries the 
   * context is assumed to be consistent (assertModelContext exists to check that assumption)
   */
  public void setModelContext(IModelContext modelContext) {
    if (this.modelContext == modelContext) {
      return;
    }
    if (modelContext == null) {
      return; // FIXME: really?
    }
    checkModelContextNotFrozen(modelContext);
    if (this.modelContext != null && !this.modelContext.isCompatibleModelContext(modelContext)) {
      throw new FHIRException("Attempt to change the model context of an instance that already has one ("+describeContext(this.modelContext)+" -> "+describeContext(modelContext)+")");
    }
    this.modelContext = modelContext;
  }

  /**
   * Impose the given model context on this object and everything below it, regardless of what 
   * contexts the tree carries now - the escape hatch from setModelContext's adoption-only rule, 
   * for moving a tree (or a subtree extracted from another tree) between contexts, or giving a 
   * context-free tree one retrospectively. Passing null detaches the tree from its context 
   * entirely, ready for re-adoption elsewhere. Deliberately walks every node with no shortcuts, 
   * since the tree may be in a mixed state
   */
  public void changeModelContext(IModelContext modelContext) {
    // a frozen node anywhere in the tree stops the change before anything is changed, not part way down
    checkNoFrozenModelContext(modelContext);
    imposeModelContext(modelContext);
  }

  private void checkNoFrozenModelContext(IModelContext modelContext) {
    checkModelContextNotFrozen(modelContext);
    forEachChild((parent, name, index, child) -> {
      child.checkNoFrozenModelContext(modelContext);
      return false;
    });
  }

  private void imposeModelContext(IModelContext modelContext) {
    this.modelContext = modelContext;
    forEachChild((parent, name, index, child) -> {
      child.imposeModelContext(modelContext);
      return false;
    });
  }

  /**
   * A frozen object's model context is frozen with it (see freeze()). The message names the 
   * context problem: the usual cause is a tree that wasn't given a consistent context before it was frozen
   */
  private void checkModelContextNotFrozen(IModelContext newContext) {
    if (frozen) {
      throw new IllegalStateException("The model context of a frozen "+fhirType()+" cannot be changed ("+describeContext(this.modelContext)+" -> "+describeContext(newContext)+"): a tree's model context must be consistent before it is frozen");
    }
  }

  /**
   * Check that every node in the tree below this one carries the same model context as this 
   * one (including a uniformly null context), throwing FHIRException at the first mismatch, 
   * with the path to the offending element. Nodes with no context adopt it. This is the 
   * coherence invariant that the constructors, setters, BaseList, and setModelContext cascades 
   * are meant to maintain. It walks the whole tree, but with forEachChild(), which costs little 
   * next to (say) composing the tree
   */
  public void assertModelContext() throws FHIRException {
    assertModelContext(modelContext);
  }

  /**
   * as assertModelContext(), but also requires that the tree's context IS the given one. 
   *
   * If this throws, the nodes that were visited before the mismatch have already adopted the context (the same 
   * is true of setModelContext()): use hasConsistentModelContext() to check a tree without changing it
   */
  public void assertModelContext(IModelContext expected) throws FHIRException {
    checkTree(expected, true);
  }

  /**
   * Whether every node in the tree (this one included) carries the given context, or one 
   * compatible with it. Unlike assertModelContext(), this has no side effects: a node with no 
   * context is a mismatch, not adopted. Walks the whole tree, see assertModelContext()
   */
  public boolean hasConsistentModelContext(IModelContext expected) {
    return findModelContextMismatch(expected) == null;
  }

  /** the message for the first node that doesn't carry the given context, or null. No side effects */
  private String findModelContextMismatch(IModelContext expected) {
    try {
      checkTree(expected, false);
      return null;
    } catch (FHIRException e) {
      return e.getMessage();
    }
  }

  /**
   * The check the serialisers make before composing: as assertModelContext(expected), but for this
   * node only - an instance without a context adopts the expected one (setModelContext cascades it),
   * an instance with an incompatible context is rejected. The tree below is kept consistent with its
   * root by the constructors, setters, BaseList and the setModelContext cascades, so walking it on 
   * every compose (assertModelContext) is wasted work. That invariant is checked with an assert 
   * (hasConsistentModelContext): it costs nothing in production, but runs in the test suites
   */
  public void checkModelContext(IModelContext expected) throws FHIRException {
    if (expected == null) {
      return;
    }
    if (this.modelContext == null) {
      setModelContext(expected);
    } else if (this.modelContext != expected && !this.modelContext.isCompatibleModelContext(expected)) {
      throw new FHIRException("Model context mismatch at "+fhirType()+": expected "+describeContext(expected)+" but found "+describeContext(this.modelContext));
    }
    assert hasConsistentModelContext(expected) : findModelContextMismatch(expected);
  }

  /**
   * @param adopt whether a node without a context adopts the expected one (assertModelContext), or is 
   *   a mismatch (hasConsistentModelContext, which must not have side effects)
   */
  private void checkTree(IModelContext expected, boolean adopt) throws FHIRException {
    if (expected == null) {
      return;
    }
    try {
      new ModelContextChecker(expected, adopt).check(this);
    } catch (ModelContextMismatch e) {
      if (e.frozen) {
        throw new FHIRException("Model context mismatch at "+fhirType()+e.getPath()+": expected "+describeContext(expected)+" but found no context on a frozen node, which can't adopt one: a tree's model context must be consistent before it is frozen");
      }
      throw new FHIRException("Model context mismatch at "+fhirType()+e.getPath()+": expected "+describeContext(expected)+" but found "+describeContext(e.found));
    }
  }

  /**
   * One instance per check of a tree. The path to a node is only built if there is a 
   * mismatch: the exception collects it on the way back up
   */
  private static class ModelContextChecker implements IModelObjectVisitor {
    private final IModelContext expected;
    private final boolean adopt;

    private ModelContextChecker(IModelContext expected, boolean adopt) {
      this.expected = expected;
      this.adopt = adopt;
    }

    private void check(Base node) {
      if (node.modelContext == null) {
        if (!adopt) {
          throw new ModelContextMismatch(null);
        }
        if (node.frozen) {
          // a frozen node's context is frozen with it (see freeze())
          throw new ModelContextMismatch(null, true);
        }
        node.modelContext = expected;
      } else if (node.modelContext != expected && !node.modelContext.isCompatibleModelContext(expected)) {
        throw new ModelContextMismatch(node.modelContext);
      }
      node.forEachChild(this);
    }

    @Override
    public boolean visit(Base parent, String name, int index, Base child) {
      try {
        check(child);
      } catch (ModelContextMismatch e) {
        e.segments.add(index == -1 ? "."+name : "."+name+"["+index+"]");
        throw e;
      }
      return false;
    }
  }

  private static class ModelContextMismatch extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final transient IModelContext found;
    private final List<String> segments = new ArrayList<>(); // innermost first
    private final boolean frozen; // the node has no context, and can't adopt one because it's frozen

    private ModelContextMismatch(IModelContext found) {
      this(found, false);
    }

    private ModelContextMismatch(IModelContext found, boolean frozen) {
      super(null, null, false, false); // control flow only - no stack trace
      this.found = found;
      this.frozen = frozen;
    }

    private String getPath() {
      StringBuilder b = new StringBuilder();
      for (int i = segments.size() - 1; i >= 0; i--) {
        b.append(segments.get(i));
      }
      return b.toString();
    }
  }

  private static String describeContext(IModelContext modelContext) {
    return modelContext == null ? "no context" : modelContext.describeContext();
  }

  /**
   * The core FHIR version in use, from the model context (null if no context was provided). 
   * These classes are versionless: they represent R6 and everything after it, with elements 
   * added over time and marked (on the property definitions) with the versions they apply to. 
   * So this is not "the version this object was compiled for" - it is the version of the 
   * package the instance is being used against, which determines which of the defined 
   * elements are actually applicable
   */
  public String getFHIRVersion() {
    return modelContext == null ? Constants.VERSION : modelContext.getFHIRVersion();
  }
  //endregion

  //region Freezing

  /**
   * Freeze an object - and all it's contained objects
   *
   * Do this before any other thread can see the object: see the class documentation for what freezing 
   * guarantees and what it doesn't.
   *
   * Note that if an object lives in more than one tree, it's frozen in all of them.
   *
   * Freezing fixes the model context too: changing it is no more thread safe than changing the content. 
   * So a frozen node that has no model context can't adopt one, and setModelContext, changeModelContext, 
   * checkModelContext and assertModelContext throw rather than change a frozen node's context. That means 
   * writing the content (which checks the context, and adopts the parser's context where there is none) 
   * may fail if the tree doesn't have a consistent model context. It's up to the host application to make 
   * the tree's model context consistent before freezing it: give the tree a context (e.g. 
   * assertModelContext(context), or changeModelContext(context)), then freeze it
   */
  public void freeze() {
    applyFreezing(Freezing.CONTENT);
  }

  /**
   * Unfreeze an object - and all it's contained objects
   *
   * Note that if an object lives in more than one tree, it's unfrozen in all of them.
   *
   * this routine should be used with real care; typically, once an object is frozen,
   * it's never safe to unfreeze it
   */
  public void unfreeze() {
    applyFreezing(Freezing.NONE);
  }

  /**
   * Freeze an object's userData - and all it's contained objects
   *
   * This freezes the objects too (as freeze() does): it doesn't make sense to freeze the user data 
   * of objects that can still be changed. Freezing the user data is a separate decision from 
   * freezing the objects, so freeze() alone leaves the user data open, as a thread safe side channel
   *
   * Note that if an object lives in more than one tree, it's userData frozen in all of them.
   */
  public void freezeUserData() {
    applyFreezing(Freezing.CONTENT_AND_USER_DATA);
  }

  /** What freeze(), freezeUserData() and unfreeze() ask of each object in the tree */
  protected enum Freezing {
    /** unfreeze(): nothing is frozen */
    NONE,
    /** freeze(): the content is frozen. The user data stays as it was */
    CONTENT,
    /** freezeUserData(): both are frozen */
    CONTENT_AND_USER_DATA
  }

  /**
   * Freeze or unfreeze this object and everything in it. freeze(), freezeUserData() and unfreeze() all come through 
   * here, for every object in the tree, so a class that holds something forEachChild() doesn't reach overrides this 
   * one method (see XhtmlType)
   */
  protected void applyFreezing(Freezing freezing) {
    this.frozen = freezing != Freezing.NONE;
    if (freezing != Freezing.CONTENT) {
      this.userDataFrozen = freezing == Freezing.CONTENT_AND_USER_DATA;
    }
    forEachChild((parent, name, index, child) -> {
      child.applyFreezing(freezing);
      return false;
    });
  }

  protected void checkNotFrozen() {
    if (frozen) {
      throw new IllegalStateException("This "+fhirType()+" is frozen and cannot be changed");
    }
  }

  //endregion

  //region User Data
  /**
   * The named user data item, or null if it is absent or was set to null (hasUserData tells those apart)
   */
  public Object getUserData(String name) {
    Map<String, Object> ud = userData;
    if (ud == null)
      return null;
    Object v = ud.get(name);
    return v == NULL_USER_DATA ? null : v;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> userDataForWrite() {
    checkUserDataNotFrozen();
    Map<String, Object> ud = userData;
    if (ud == null) {
      USER_DATA.compareAndSet(this, null, new java.util.concurrent.ConcurrentHashMap<String, Object>());
      ud = userData; // either ours, or the one another thread got in first with
    }
    return ud;
  }

  private void checkUserDataNotFrozen() {
    if (userDataFrozen) {
      throw new IllegalStateException("The user data of this "+fhirType()+" is frozen and cannot be changed");
    }
  }

  /**
   * Set the named user data item, replacing any existing value. A null value is kept as a value:
   * the name stays present, so hasUserData(name) is true and getUserData(name) returns null (clearUserData(name) removes it)
   */
  public void setUserData(String name, Object value) {
    checkUserDataNotFrozen();
    userDataForWrite().put(name, value == null ? NULL_USER_DATA : value);
  }

  /** remove the named user data item, if present */
  public void clearUserData(String name) {
    checkUserDataNotFrozen();
    Map<String, Object> ud = userData;
    if (ud != null)
      ud.remove(name);
  }

  /**
   * Clear all user Data
   */
  public void clearUserData() {
    checkUserDataNotFrozen();
    userData  = null;
  }

  /** set the named user data item If Not Null: a null value leaves any existing entry untouched */
  public void setUserDataINN(String name, Object value) {
    if (value == null)
      return;
    checkUserDataNotFrozen();
    userDataForWrite().put(name, value);
  }

  /**
   * True if the named user data item is present - including when it was set to null (setUserData(name, null))
   */
  public boolean hasUserData(String name) {
    Map<String, Object> ud = userData;
    return ud != null && ud.containsKey(name);
  }

  /**
   * The named user data item as a String (toString() for anything else), or null if it is absent or was set to null
   */
	public String getUserString(String name) {
    Object ud = getUserData(name);
    if (ud == null)
      return null;
    if (ud instanceof String)
      return (String) ud;
    return ud.toString();
  }

  /**
   * The named user data item as an int (it must be an Integer), or 0 if it is absent or was set to null
   */
  public int getUserInt(String name) {
    Object v = getUserData(name);
    return v == null ? 0 : (Integer) v;
  }

  /** merge the other object's user data into this one - shared names are overwritten, others are kept */
  public void copyUserData(Base other) {
    // one copy of the other's entries, not names then values: a name removed by another thread in between
    // would otherwise arrive here as 'set to null'. Through getUserDataSnapshot(), not other.userData: a
    // subclass (e.g. a version adaptor) may keep its user data somewhere else
    Map<String, Object> src = other.getUserDataSnapshot();
    if (!src.isEmpty()) {
      Map<String, Object> ud = userDataForWrite();
      for (Map.Entry<String, Object> e : src.entrySet()) {
        ud.put(e.getKey(), e.getValue() == null ? NULL_USER_DATA : e.getValue());
      }
    }
  }

  /**
   * A copy of this object's user data: each name with its value, or null for a name set to null. Each entry
   * is one that was present together (other threads may change the user data while it is copied, so the
   * copy as a whole may mix earlier and later entries). A subclass that keeps its user data somewhere else
   * overrides this along with the other accessors
   */
  public Map<String, Object> getUserDataSnapshot() {
    Map<String, Object> res = new HashMap<>();
    Map<String, Object> ud = userData;
    if (ud != null) {
      for (Map.Entry<String, Object> e : ud.entrySet()) {
        res.put(e.getKey(), e.getValue() == NULL_USER_DATA ? null : e.getValue());
      }
    }
    return res;
  }

  public Set<String> getUserDataNames() {
    Set<String> set = new HashSet<>();
    Map<String, Object> ud = userData;
    if (ud != null) {
      set.addAll(ud.keySet());
    }
    return set;
  }

  //endregion

  //region Format Comments

  // technically, format comments are not subject to freezing.
  // we could make them so, but the yield for this seems small;
  // their only use is round-tripping. (well, except that it's not; so this is a todo)

  /** true if any source-format comments (XML/JSON comments captured by the parsers for round-tripping) are present */
  public boolean hasFormatComment() {
    return hasFormatCommentPre() || hasFormatCommentPost();
  }
  
  /** true if there are comments that appeared before this element in the source */
  public boolean hasFormatCommentPre() {
    return formatCommentsPre != null && !formatCommentsPre.isEmpty();
  }
  
  /** true if there are comments that appeared after this element in the source (only relevant at the end of a set of children) */
  public boolean hasFormatCommentPost() {
    return formatCommentsPost != null && !formatCommentsPost.isEmpty();
  }
  
  /**
   * the comments that appeared before this element in the source (never null - created on demand). A frozen 
   * object that has none gets an empty, unmodifiable list that isn't stored: reading a frozen object never 
   * writes it (see the class documentation). Use hasFormatCommentPre() to test without allocating
   */
  public List<String> getFormatCommentsPre() {
    List<String> l = formatCommentsPre;
    if (l == null) {
      if (frozen) {
        return Collections.emptyList();
      }
      l = new ArrayList<String>();
      formatCommentsPre = l;
    }
    return frozen ? Collections.unmodifiableList(l) : l;
  }
  
  /** the comments that appeared after this element in the source: as for getFormatCommentsPre() */
  public List<String> getFormatCommentsPost() {
    List<String> l = formatCommentsPost;
    if (l == null) {
      if (frozen) {
        return Collections.emptyList();
      }
      l = new ArrayList<String>();
      formatCommentsPost = l;
    }
    return frozen ? Collections.unmodifiableList(l) : l;
  }  

  /** replace this object's format comments (before and after it) with the other object's */
  public void copyFormatComments(Base other) {
    checkNotFrozen();
    formatCommentsPre = other.formatCommentsPre == null ? null : new ArrayList<>(other.formatCommentsPre);
    formatCommentsPost = other.formatCommentsPost == null ? null : new ArrayList<>(other.formatCommentsPost);
  }
  

  /** append the given comments (if any) to the pre-element comments */
  public void addFormatCommentsPre(List<String> comments) {
    checkNotFrozen();
    if (comments != null && !comments.isEmpty()) {
      getFormatCommentsPre().addAll(comments); 
    }    
  }

  /** append the given comments (if any) to the post-element comments */
  public void addFormatCommentsPost(List<String> comments) {
    checkNotFrozen();
    if (comments != null && !comments.isEmpty()) {
      getFormatCommentsPost().addAll(comments); 
    }    
  }

  //endregion

  //region simplified direct access

  /**
   * @return the FHIR type name of the instance (not the java class name). For anonymous types 
   *   (inner backbone elements), it is the path, e.g. Patient.contact
   */
  public abstract String fhirType() ;

  /**
   * Note that this is potentially misleading on ElementDefinition that has a 'type'
   * property - don't mistakenly use this thinking it's going to look at ElementDefinition.type
   *
   * @param name - fhir type name
   * @return- true if it 'has' this type (including by specialization)
   */
  public boolean hasType(String... name) {
    String t = fhirType();
    for (String n : name) {
      if (n.equalsIgnoreCase(t))
        return true;
      if (n.contains(".")) {
        String[] p = Utilities.simpleSplit(n, ".");
        if (p.length == 2 && Utilities.existsInList(p[0], "FHIR", "CDA") && p[1].equalsIgnoreCase(t))
          return true;
      }
    }
    return false;
  }

  /** true if this is a resource (including contained/bundled ones), as opposed to a data type or element */
  public boolean isResource() {
    return false;
  }


  /**
   * @return true if the data type is a primitive type and might have a primitive value
   *   (which will be accessed as a string, irrespective of the stated value)
   */
  public boolean isPrimitive() {
    return false;
  }

  /**
   * @return true if the type is primitive, and there's value (e.g. no Data-Absent-Reason extension etc)
   */
  public boolean hasPrimitiveValue() {
    return primitiveValue() != null;
  }

  /**
   * @return true if the type is primitive, and there could be a value (irrespective of whether it's present e.g. no Data-Absent-Reason extension etc)
   */
  public boolean canHavePrimitiveValue() {
    return false;
  }

  /**
   * @return the primitive value if there is one, as a string irrespective of the actual type (e.g. dates converted to their FHIR string representation)
   *    return null if the value is not a primitive or there is no value (might be extensions instead)
   */
  public String primitiveValue() {
    return null;
  }
  /**
   * @return true if the type is boolean, and the primitive value can only be 'true' or 'false'
   */
  public boolean isBooleanPrimitive() {
    return false;
  }

  /**
   * @return true if the type is date|dateTime|instant, and the primitive value is a date/time of some precision
   */
  public boolean isDateTime() {
    return false;
  }

  /**
   * @return the date/time value if there is one, or null
   */
  public BaseDateTimeType dateTimeValue() {
    return null;
  }

  /**
   * true if this element has no content: no value, no children with content, no id, no 
   * extensions. Base-level features (user data, format comments, validation info) don't count 
   * as content. Overridden by the generated classes.
   */
  public boolean isEmpty() {
    return true; // things on base does not count
  }

  /**
   * true if this implementation navigates its children via metadata (definitions) rather than 
   * generated code - i.e. the element model, where child names and types come from a 
   * StructureDefinition at runtime. Affects which operand drives deep equality (see 
   * compareDeep) - the outcomes are the same either way
   */
  public boolean isMetadataBased() {
    return false;
  }

  /**
   * If this object navigates by metadata (i.e. it is an element model Element), produce the
   * equivalent typed object, else null. The element model lives in org.hl7.fhir.services, which
   * the model classes cannot see, so this is the hook they reach it through (and it is why
   * TypeConvertor can convert an element model tree to a type - see castToType)
   */
  public DataType asType() {
    return null;
  }

  /**
   * If this object can present itself as a coding, return that view of it, else null. The element
   * model does this for Coding and Quantity, and for code elements with a required binding (by
   * expanding the value set to find the system). Same hook arrangement as asType()
   */
  public ICoding getAsICoding() {
    return null;
  }

  /** the xhtml content if this is an xhtml node (Narrative.div's value), else null */
  public XhtmlNode getXhtml() {
    return null;
  }

  /** set the xhtml content if this is an xhtml node; anything else throws */
  public Base setXhtml(XhtmlNode node) {
    throw new FHIRException("This node does not support xhtml");
  }

  /**
   * the id of this instance, whatever kind it is: the element id for elements and data types, 
   * Resource.id for resources. Exists so that code can work with ids without knowing which kind 
   * of object it's holding (and to implement the HAPI interfaces)
   */
  public abstract String getIdBase();

  /** set the id of this instance - see getIdBase() */
  public abstract void setIdBase(String value);

  //endregion

  //region Property Based Access

  /**
   * Supports iterating the children elements in some generic processor or browser
   * All defined children will be listed, even if they have no value on this instance
   *
   * Note that the actual content of primitive or xhtml elements is not iterated explicitly.
   * To find these, the processing code must recognise the element as a primitive, and use @link primitiveValue
   *
   * @return an immutable list of all the children defined for this element
   */
  public List<Property> getChildren() {
    List<Property> result = new ArrayList<Property>();
    listChildren(result);
    return Collections.unmodifiableList(result);
  }
  /**
   * Return the named child as a Property, or null if the name is unknown. Matches choice 
   * properties by their "[x]" name given the bare stem (asking for "value" finds "value[x]"). 
   * Note: implemented as a scan over listChildren(), so it builds every Property to find one - 
   * prefer getNamedProperty where performance matters.
   */
  public Property getChildByName(String name) {
    List<Property> children = new ArrayList<Property>();
    listChildren(children);
    for (Property c : children)
      if (c.getName().equals(name) || c.getName().equals(name+"[x]")) {
        return c;
      }
    return null;
  }

  /**
   * Add a Property for every defined child of this type to the list, whether or not it has a 
   * value on this instance. The machinery behind getChildren(); overridden by the generated 
   * classes (this base implementation contributes nothing - Base itself has no elements).
   */
  protected void listChildren(List<Property> result) {
    // nothing
  }

  /**
   * Call visitor.visit() for each value of each child element of this object (but not their 
   * children), in the same order as listChildren() - but only for values that are present, and 
   * without building a Property for each element. Overridden by the generated classes (this 
   * base implementation contributes nothing - Base itself has no elements). 
   * 
   * A class that overrides listChildren() must override this as well, and call 
   * super.visitChildren() where listChildren() calls super.listChildren(). Callers don't call 
   * this directly: they use forEachChild(), which falls back to listChildren() for any class 
   * that doesn't (see visitsAllChildren())
   */
  protected void visitChildren(IModelObjectVisitor visitor) {
    // nothing
  }

  /**
   * Call visitor.visit() for each child value of this object (not their children) - see 
   * visitChildren() and IModelObjectVisitor
   */
  public void forEachChild(IModelObjectVisitor visitor) {
    if (VISITS_ALL_CHILDREN.get(getClass())) {
      visitChildren(visitor);
    } else {
      visitChildrenFromList(visitor);
    }
  }

  /**
   * Call visitor.visit() for every descendant of this object, depth first: each child, then 
   * (if visit() returned true) its descendants, then the next child
   */
  public void visitDescendants(IModelObjectVisitor visitor) {
    forEachChild(new DescendantVisitor(visitor));
  }

  private static class DescendantVisitor implements IModelObjectVisitor {
    private final IModelObjectVisitor visitor;

    private DescendantVisitor(IModelObjectVisitor visitor) {
      this.visitor = visitor;
    }

    @Override
    public boolean visit(Base parent, String name, int index, Base child) {
      if (visitor.visit(parent, name, index, child)) {
        child.forEachChild(this);
      }
      return false;
    }
  }

  /**
   * the slow way, for classes whose visitChildren() is incomplete: walk listChildren()
   */
  private void visitChildrenFromList(IModelObjectVisitor visitor) {
    List<Property> children = new ArrayList<Property>();
    listChildren(children);
    for (Property c : children) {
      int i = 0;
      for (Base b : c.getValues()) {
        if (b != null) {
          visitor.visit(this, c.getName(), c.isList() ? i : -1, b);
        }
        i++;
      }
    }
  }

  private static final ClassValue<Boolean> VISITS_ALL_CHILDREN = new ClassValue<Boolean>() {
    @Override
    protected Boolean computeValue(Class<?> type) {
      return visitsAllChildren(type);
    }
  };

  /**
   * Whether visitChildren() reaches all the children that listChildren() lists, for instances of 
   * the given class: true unless some class between it and Base overrides listChildren() without 
   * also overriding visitChildren() - a hand-written class, or one generated before 
   * visitChildren() existed. forEachChild() uses listChildren() for such a class. (public for 
   * the tests that check the generated classes)
   */
  public static boolean visitsAllChildren(Class<?> type) {
    for (Class<?> c = type; c != null && c != Base.class; c = c.getSuperclass()) {
      if (declaresMethod(c, "listChildren", List.class) && !declaresMethod(c, "visitChildren", IModelObjectVisitor.class)) {
        return false;
      }
    }
    return true;
  }

  private static boolean declaresMethod(Class<?> c, String name, Class<?> paramType) {
    try {
      c.getDeclaredMethod(name, paramType);
      return true;
    } catch (NoSuchMethodException e) {
      return false;
    }
  }

  /**
   * Return the current values of the named child as an immutable list, never containing nulls 
   * (and never null itself - no values is an empty list). "*" returns the values of all children. 
   * Unknown names return an empty list when checkValid is false, and throw when it is true.
   */
  public List<Base> getChildValues(String name, boolean checkValid) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (name.equals("*")) {
      forEachChild((parent, n, index, child) -> {
        result.add(child);
        return false;
      });
    } else {
      Base[] values = getNamedValue(name, checkValid);
      if (values != null)
        for (Base b : values)
          if (b != null)
            result.add(b);
    }
    return Collections.unmodifiableList(result);
  }

  /**
   * Return the single value of the named child: null if there is no value, the value if there 
   * is one, and an Error if there are several - for children the caller knows to be singular. 
   * Unknown names return null when checkValid is false, and throw when it is true.
   */
  public Base getSingleChildValue(String name, boolean checkValid) {
    List<Base> values = getChildValues(name, checkValid);
    if (values.size() > 1) {
      throw new FHIRException("Too many values for " + name + " found - only one allowed");
    } else {
      return values.isEmpty() ? null : values.get(0);
    }
  }


  /**
   * Return the named child as a Property - the property's definitional metadata plus its current 
   * value(s). Choice properties answer to both the "[x]" name and the type-suffixed names 
   * (e.g. "value[x]" and "valueQuantity"). Unknown names return null when _checkValid is false, 
   * and throw when it is true. Overridden by the generated classes.
   */
  public Property getNamedProperty(String _name, boolean _checkValid) throws FHIRException {
    if (_checkValid)
      throw new FHIRException("Attempt to read invalid property '"+_name+"' on type "+fhirType());
    return null;
  }
  /**
   * Return the current value(s) of the named child - just the values, no metadata (see 
   * getNamedProperty for that). Choice properties answer to the bare stem only (e.g. "value", 
   * not "value[x]" or "valueQuantity"). Unknown names return null when checkValid is false, and 
   * throw when it is true. Overridden by the generated classes.
   */
  public Base[] getNamedValue(String name, boolean checkValid) throws FHIRException {
    if (checkValid)
      throw new FHIRException("Attempt to read invalid property '"+name+"' on type "+fhirType());
    return null;
  }

  /**
   * Create a new, empty instance of the named child, add it to this object, and return it. 
   * Only works for complex types: lists append the new instance, and singletons are set to it, 
   * replacing any existing value. Primitive-typed properties throw regardless of cardinality 
   * (use setProperty or the typed setters), as do abstract types (e.g. contained resources). 
   * Choice properties use the type-suffixed name (e.g. "valueQuantity", not "value[x]"). 
   * Overridden by the generated classes; throws for unknown names.
   */
  public Base addChild(String name) throws FHIRException {
    throw new FHIRException("Attempt to add child with unknown name "+name);
  }

  /**
   * The list a generated getXList() returns for a property this type inherits from an interface (e.g.
   * CanonicalResource) but doesn't implement: always empty, and any change throws an UnsupportedOperationException, as
   * the property's setters and adders do, rather than going into a list that nothing keeps
   */
  protected <T> List<T> unimplementedList(String property) {
    final String message = "The resource type \""+fhirType()+"\" does not implement the property \""+property+"\"";
    return new AbstractList<T>() {
      @Override
      public T get(int index) {
        throw new IndexOutOfBoundsException("Index: "+index+", Size: 0");
      }

      @Override
      public int size() {
        return 0;
      }

      @Override
      public T set(int index, T element) {
        throw new UnsupportedOperationException(message);
      }

      @Override
      public void add(int index, T element) {
        throw new UnsupportedOperationException(message);
      }

      @Override
      public T remove(int index) {
        throw new UnsupportedOperationException(message);
      }
    };
  }

  /**
   * Return the named child, creating it if necessary: existing values (or, for lists, a newly 
   * appended element) are returned rather than replaced - unlike addChild, which always makes a 
   * new instance. Primitives return their element (a primitive stands in for its own "value"). 
   * Throws for unknown names and for children that cannot be made (e.g. abstract resources).
   * Overridden by the generated classes.
   * <p>
   * This is a write operation: the caller is going to change what it gets back. So on a frozen object it
   * throws IllegalStateException, even when the child already exists and nothing would be created. To read a
   * child, use getChildValues() or getNamedProperty()
   */
  public Base makeProperty(String name) throws FHIRException {
    throw new FHIRException("Attempt to make an invalid property '"+name+"' on type "+fhirType());
  }

  /**
   * Set the named child to the given value, casting it to the property's type (an exception if 
   * it cannot be cast). For a list property the value is appended, not substituted. Choice 
   * properties use the "[x]" form of the name. Overridden by the generated classes; throws for 
   * unknown names.
   */
  public Base setProperty(String name, Base value) throws FHIRException {
    throw new FHIRException("Attempt to set unknown property "+name);
  }

  /**
   * Remove the given value from the named child. Same matching rule as List.remove: for lists, 
   * the matching (by equals) element is removed; for singletons, the property is cleared if it 
   * holds the given value. Passing null clears a singleton unconditionally. No effect if the 
   * value isn't found. Overridden by the generated classes; throws for unknown names.
   */
  public void removeChild(String name, Base value) throws FHIRException {
    throw new FHIRException("Attempt to remove child with unknown name "+name);
  }


  //endregion

  //region equality testing

  /**
   * Full structural equality: subclasses compare every child element recursively (complex and 
   * primitive), including element ids and extensions - even extensions on primitives. Not object 
   * identity; the Base-level features (user data etc.) are not compared. This base implementation 
   * only checks for null.
   */
	public boolean equalsDeep(Base other) {
	  return other != null;
  }

  /**
   * Local value equality: subclasses compare only the primitive values held directly by this 
   * element. Complex children are ignored entirely, and primitives are compared by value alone 
   * (extensions and ids don't count). Answers "is this element itself the same?" where equalsDeep 
   * answers "is this whole subtree the same?". This base implementation only checks for null.
   */
	public boolean equalsShallow(Base other) {
	  return other != null;
  }

  /** true if the list is effectively absent: null, empty, or a single empty element */
  private static boolean noList(List<? extends Base> list) {
    return list == null || list.isEmpty() || (list.size() == 1 && list.get(0).isEmpty());
  }

  /** null-safe string equality (both null == equal) */
  public static boolean equals(String v1, String v2) {
    if (v1 == null && v2 == null)
      return true;
    else if (v1 == null || v2 == null)
      return false;
    else
      return v1.equals(v2);
  }

  /** string comparison; if allowNull, absent (null or empty) on both sides counts as equal */
  public static boolean compareDeep(String s1, String s2, boolean allowNull) {
    if (allowNull) {
      boolean noLeft = s1 == null || Utilities.noString(s1);
      boolean noRight = s2 == null || Utilities.noString(s2);
      if (noLeft && noRight) {
        return true;
      }
    }
    if (s1 == null || s2 == null)
      return false;
    return s1.equals(s2);   
  }

  /** xhtml comparison via XhtmlNode.equalsDeep; if allowNull, null on both sides counts as equal */
  public static boolean compareDeep(XhtmlNode div1, XhtmlNode div2, boolean allowNull) {
    if (div1 == null && div2 == null && allowNull)
      return true;
    if (div1 == null || div2 == null)
      return false;
    return div1 == div2 || div1.equalsDeep(div2);
  }

  /** ordered pairwise value-only comparison of primitive lists (see compareValues); sizes must match */
  public static boolean compareValues(List<? extends PrimitiveType> e1, List<? extends PrimitiveType> e2, boolean allowNull) {
    if (e1 == null && e2 == null && allowNull)
      return true;
    if (e1 == null || e2 == null)
      return false;
    if (e1.size() != e2.size())
      return false;
    for (int i = 0; i < e1.size(); i++) {
      if (!compareValues(e1.get(i), e2.get(i), allowNull))
        return false;
    }
    return true;
  }

  /** 
   * value-only comparison of two primitives (same class + same value, via equalsShallow; 
   * extensions and ids ignored); if allowNull, missing or empty on both sides counts as equal 
   */
  public static boolean compareValues(PrimitiveType e1, PrimitiveType e2, boolean allowNull) {
    boolean noLeft = e1 == null || e1.isEmpty();
    boolean noRight = e2 == null || e2.isEmpty();
    if (noLeft && noRight && allowNull) {
      return true;
    }
    if (noLeft != noRight)
      return false;
    return e1.equalsShallow(e2);
  }

  /** ordered pairwise deep comparison of lists (see compareDeep); if allowNull, effectively-absent lists on both sides count as equal */
  public static boolean compareDeep(List<? extends Base> e1, List<? extends Base> e2, boolean allowNull) {
		if (noList(e1) && noList(e2) && allowNull)
			return true;
		if (noList(e1) || noList(e2))
			return false;
		if (e1.size() != e2.size())
			return false;
		for (int i = 0; i < e1.size(); i++) {
			if (!compareDeep(e1.get(i), e2.get(i), allowNull))
				return false;
		}
		return true;
	}
	
  /** 
   * full deep comparison of two elements via equalsDeep; if allowNull, empty on both sides counts 
   * as equal. When exactly one side is metadata-based, evaluation is delegated to that side (the 
   * outcome must be the same either way; this just keeps debugging deterministic) 
   */
  public static boolean compareDeep(Base e1, Base e2, boolean allowNull) {
		if (allowNull) {
			boolean noLeft = e1 == null || e1.isEmpty();
			boolean noRight = e2 == null || e2.isEmpty();
			if (noLeft && noRight) {
			return true;
			}
		}
		if (e1 == null || e2 == null)
			return false;
    if (e1 == e2) {
      return true;
    }
		if (e2.isMetadataBased() && !e1.isMetadataBased()) // respect existing order for debugging consistency; outcome must be the same either way
			return e2.equalsDeep(e1);
		else
		return e1.equalsDeep(e2);
	}


  //endregion

  //region clone/copy

  /** the Base-level features that copy() can carry over to the clone - the element content itself is always copied */
  public enum CopyObjectOptions { USER_DATA, COMMENTS, VALIDATION_INFO}
  public static final EnumSet<CopyObjectOptions> COPY_DATA = EnumSet.of(CopyObjectOptions.USER_DATA);
  public static final EnumSet<CopyObjectOptions> COPY_NOTHING = EnumSet.noneOf(CopyObjectOptions.class);
  public static final EnumSet<CopyObjectOptions> COPY_ALL = EnumSet.of(CopyObjectOptions.USER_DATA, CopyObjectOptions.COMMENTS, CopyObjectOptions.VALIDATION_INFO);

  /**
   * Produce a deep copy of this object: all element content, recursively. The options say which 
   * Base-level features (user data, format comments, validation info) travel with it - use the 
   * COPY_* constants for the common cases. Implemented by the generated classes.
   */
  public abstract Base copy(EnumSet<CopyObjectOptions> options); //

  /**
   * Copy this object's content onto dst, the same as copyValues, but with one signature all the
   * way down the hierarchy so that a call made through a Base reference reaches the leaf type.
   * copyValues takes a different argument type at every level, so a call bound through Base
   * would stop at Base.copyValues; each override of this casts dst to its own type to pick the
   * right one
   */
  public void assignValues(Base dst, EnumSet<CopyObjectOptions> options) {
    copyValues((Base) dst, options);
  }

  /**
   * Copy this object's content onto dst: this implementation copies the option-selected 
   * Base-level features; the generated overrides copy their element content (passing the 
   * options down to every child they copy) and call super
   */
  public void copyValues(Base dst, EnumSet<CopyObjectOptions> options) {
    // the generated overrides call super first, so this rejects a frozen dst before anything is copied onto it
    dst.checkNotFrozen();
    if (options.contains(CopyObjectOptions.USER_DATA)) {
      dst.checkUserDataNotFrozen();
    }
    dst.setModelContext(modelContext); // no-op on the normal path (copy() constructs dst with this context); adopts a fresh dst; throws rather than corrupting a dst that belongs to a different context
    if (options.contains(CopyObjectOptions.USER_DATA)) {
      Map<String, Object> ud = userData;
      if (ud != null) {
        dst.userData = new java.util.concurrent.ConcurrentHashMap<>(ud);
      } else {
        dst.userData = null;
      }
    }
    if (options.contains(CopyObjectOptions.COMMENTS)) {
      if (formatCommentsPost != null) {
        dst.formatCommentsPost = new ArrayList<>();
        dst.formatCommentsPost.addAll(formatCommentsPost);
      } else {
        dst.formatCommentsPost = null;
      }
      if (formatCommentsPre != null) {
        dst.formatCommentsPre = new ArrayList<>();
        dst.formatCommentsPre.addAll(formatCommentsPre);
      } else {
        dst.formatCommentsPre = null;
      }
    }
    if (options.contains(CopyObjectOptions.VALIDATION_INFO)) {
      dst.validationInfo = validationInfo; // the list is never changed, so it can be shared (as its entries always were)
    }
  }

  //endregion

  //region Validation Information

  // The record of what the validator found when it validated this element: which definitions (of which profiles)
  // it matched the element to, and whether the element is valid against each. It's kept here, on the content, so
  // that whoever has the content afterwards can process it (FHIRPath's slice() function, scoring, rendering).
  //
  // This is the one thing the validator writes to content that other threads may be reading or validating at the
  // same time, so it is thread safe: the list is replaced, never changed, when an entry is added, an entry's
  // definitions never change, and its validity is a volatile field. There is one entry for a given structure,
  // definition and mode however many times (or from however many threads) the element is validated against it,
  // and its validity is what the validation that finished last found.

  /** true if the validator has recorded any definition matches on this element */
  public boolean hasValidationInfo() {
    return validationInfo != null;
  }

  /**
   * The definitions the validator matched this element to (or null if there are none). Being
   * listed doesn't mean the element conforms - check isValid on the entries; some entries are
   * noted in the course of slice matching. The list can't be modified, and it doesn't change:
   * if the validator adds an entry, a later call returns a new list.
   * <p>
   * <b>This is built up over every validation of the content, not just the last one.</b> Each time the
   * validator validates this element it adds the definitions it matched that aren't already here, and sets
   * whether the element is valid on the ones it checked. Nothing is ever taken out. So what is here is
   * everything any validation has matched the element to, against any profile, and an entry that the
   * latest validation didn't reach still says what an earlier one found.
   * <p>
   * <b>The validation settings can change what is recorded</b>: which profiles the content is validated
   * against, and whether it's found to be valid (what is checked, and how strictly, depends on the
   * settings). Entries from validations with different settings are not told apart here.
   * <p>
   * How to manage that is for the application: this is only as meaningful as the set of validations that
   * built it. An application that validates content once, or always the same way, can read it as is. One
   * that validates the same content in different ways, and needs to know which validation an entry came
   * from, should read this after each validation, or validate a copy (copies don't carry this unless
   * they're asked to)
   */
  public List<ValidationInformation> getValidationInfo() {
    return validationInfo;
  }

  /** the recorded definition matches that come from the given profile (matched by instance identity) */
  public List<ValidationInformation>  getValidationInfoForProfile(StructureDefinition profile) {
    List<ValidationInformation> ret = new ArrayList<ValidationInformation>();
    List<ValidationInformation> list = validationInfo;
    if (list != null) {
      for (ValidationInformation v : list) {
        if (v.getStructure() == profile) {
          ret.add(v);
        }
      }
    }
    return ret;
  }

  /**
   * Record that the validator matched this element to the given definition. Registering the
   * same structure/definition/mode again returns the existing record rather than duplicating it,
   * and that includes two threads registering it at the same time: they get the same record
   */
  public ValidationInformation addDefinition(StructureDefinition structure, ElementDefinition defn, ValidationInformation.ValidationMode mode) {
    checkNotFrozen();
    ValidationInformation vi = null;
    while (true) {
      List<ValidationInformation> list = validationInfo;
      if (list != null) {
        for (ValidationInformation t : list) {
          if (t.getStructure() == structure && t.getDefinition() == defn && t.getReason() == mode.getReason() && t.getSource() == mode.getSource()) {
            return t;
          }
        }
      }
      if (vi == null) {
        vi = new ValidationInformation(structure, defn, mode);
      }
      List<ValidationInformation> longer = new ArrayList<>(list == null ? 1 : list.size() + 1);
      if (list != null) {
        longer.addAll(list);
      }
      longer.add(vi);
      if (VALIDATION_INFO.compareAndSet(this, list, Collections.unmodifiableList(longer))) {
        return vi;
      }
      // another thread added an entry in the meantime: look again, as it may be this one
    }
  }

  /** true if the validator has matched this element to at least one definition, and it is valid against all of them */
  public boolean isValid() {
    List<ValidationInformation> list = validationInfo;
    if (list == null) {
      return false;
    } else {
      boolean valid = true;
      for (ValidationInformation t : list) {
        if (!t.isValid()) {
          valid = false;
        }
      }
      return valid;
    }
  }

  /** true if the validator has already recorded a match of this element to the given definition (used to break validation cycles) */
  public boolean hasValidated(StructureDefinition sd, ElementDefinition ed) {
    List<ValidationInformation> list = validationInfo;
    if (list != null) {
      for (ValidationInformation vi : list) {
        if (vi.getDefinition()  == ed && vi.getStructure() == sd) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * true if the validator matched this element to the named slice in the profile (matched by instance identity).
   * This is what FHIRPath's slice() function asks
   */
  public boolean hasSlice(StructureDefinition sd, String sliceName) {
    List<ValidationInformation> list = validationInfo;
    if (list != null) {
      for (ValidationInformation vi : list) {
        if (vi.getStructure() == sd && vi.getDefinition() != null && sliceName.equals(vi.getDefinition().getSliceName())) {
          return true;
        }
      }
    }
    return false;
  }

  //endregion

}
