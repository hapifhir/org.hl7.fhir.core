package org.hl7.fhir.services.fhirpath;

import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.fhir.ucum.Decimal;
import org.fhir.ucum.Pair;
import org.fhir.ucum.UcumException;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.*;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities.SourcedChildDefinitions;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.ObjectConverter;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Function;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Kind;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Operation;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.ClassTypeInfo;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FHIRConstant;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.TypedElementDefinition;
import org.hl7.fhir.services.fhirpath.TypeDetails.ProfiledType;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.utilities.MergedList.MergeNode;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.fhirpath.FHIRPathDateArithmetic;
import org.hl7.fhir.utilities.fhirpath.FHIRPathDates;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.regex.RegexConstants;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;
import org.hl7.fhir.utilities.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Base64;
import java.util.concurrent.TimeoutException;
import java.util.*;
import javax.annotation.Nullable;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.

  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:

 * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
 * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.

  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.

 */


/**
 * The FHIRPath engine: parses FHIRPath expressions, checks their types, and evaluates them.
 *
 * <h2>Threads</h2>
 *
 * An engine can be used on more than one thread at once, as long as every use passes its own
 * {@link FHIRPathEvaluationFrame}: the overloads of parse, check, checkOnTypes, evaluate, evaluateToBoolean,
 * evaluateToString and evaluateDefinition that take one. A frame has its own copy of the settings, the type warnings
 * of its last check, and a trace log, which the application clears when it chooses. A frame is for one thread: don't
 * share it between threads. The engine passes the frame to the host application services when it calls them during
 * an evaluation (see IHostApplicationServices).
 *
 * <p>The settings on the engine itself (getSettings(), and the setters such as setAllowPolymorphicNames,
 * setLegacyMode or setMaxExecutionMillis) only exist for legacy, single threaded use. The methods that don't take a
 * frame make a new one from the engine's settings for each call. They are not safe to use in multi-threaded mode:
 * don't use them, or change the engine's settings, once threads are using the engine. Make each thread's frame from
 * settings that don't change after that (for example, a copy made when the engine was set up).
 *
 * <p>The engine's other properties - the host application services (setHostServices) and the debug tracer
 * (setTracer) - are used by every evaluation. In multi-threaded mode they can't be changed once use has started:
 * set them first, then share the engine. The host application services must themselves be safe to call from more
 * than one thread.
 *
 * @author Grahame Grieve
 *
 */
@Slf4j
public class FHIRPathEngine {
  // bounds the parser's recursion, so that a hostile or broken expression - e.g. "(".repeat(4000) - gets a
  // parse error, not a StackOverflowError. Real expressions don't go much deeper than 15-20
  private static final int MAX_PARSE_DEPTH = 100;
  private static final int MAX_OPERATOR_CHAIN = 1000;
  /** the most rounds repeat() can go: each round adds what the expression finds for the items the last one added */
  public static final int MAX_REPEAT_ROUNDS = 1000;
  /** the longest an evaluation can take (ms): an expression comes from content (e.g. an invariant), and can be written so it doesn't end */
  public static final long MAX_EXECUTION_MILLIS = 60000;

  public static class FHIRPathAnalysis {
    private Set<String> primitiveTypes = new HashSet<String>();
    private Map<String, StructureDefinition> allTypes = new HashMap<String, StructureDefinition>();
    /** the FHIR type names, by their lower case form (see fhirTypeName) */
    private Map<String, String> fhirTypeNamesByLowerCase = new HashMap<>();
    /** every specialization in the context, for finding a type's descendants (see addTypeAndDescendents) */
    private List<StructureDefinition> specializations;
    /** for each type, the types it is or specialises, as is() finds them (see typeAncestors) */
    private Map<String, Set<String>> ancestors = new java.util.concurrent.ConcurrentHashMap<>();
    /** the same, but not going past a primitive type, as as() and ofType() find them */
    private Map<String, Set<String>> ancestorsToPrimitive = new java.util.concurrent.ConcurrentHashMap<>();
    /** type names in is, as and ofType, as resolveTypeName resolves them ("" for no such type), keyed by whether
     * type names are case insensitive and the name */
    private Map<String, String> resolvedTypeNames = new java.util.concurrent.ConcurrentHashMap<>();
  }

  public interface IDebugTracer {
    /**
     * When an expression node is evaluated during execution
     *
     * @param argument
     * @param focus
     * @return
     */
    public void traceExpression(ExecutionContext context, List<Base> focus, List<Base> result, ExpressionNode exp);

    /**
     * When an Operation expression node is evaluated during execution
     *
     * @param argument
     * @param focus
     * @return
     */
    public void traceOperationExpression(ExecutionContext context, List<Base> focus, List<Base> result, ExpressionNode exp);
  }

  public class ExtensionDefinition {
    private boolean root;
    private StructureDefinition sd;
    private ElementDefinition ed;

    public ExtensionDefinition(boolean root, StructureDefinition sd, ElementDefinition ed) {
      super();
      this.root = root;
      this.sd = sd;
      this.ed = ed;
    }

    public boolean isRoot() {
      return root;
    }

    public StructureDefinition getSd() {
      return sd;
    }

    public ElementDefinition getEd() {
      return ed;
    }

  }

  public class IssueMessage {

    private String message;
    private String id;
    
    public IssueMessage(String message, String id) {
      this.message = message;
      this.id = id;
    }

    public String getMessage() {
      return message;
    }

    public String getId() {
      return id;
    }

  }

  /**
   * Settings for the FHIRPath engine. Some are about how the engine is being used (SQL on FHIR, the terminology
   * service options), and the others allow variations from FHIRPath, for content
   * written for older engines or older versions of FHIR. The engine has a getter and a setter for each of them too
   *
   * Threading: you can share the FHIRPathEngineSettings across threads, as long as you don't change any settings.
   *  Note that each frame makes its own copy of the settings
   */
  public static class FHIRPathEngineSettings {
    /**
     * FHIRPath says that a choice element such as Observation.value[x] is named with a plain `value`, but authors find
     * it easy to write Observation.valueString. If this is false (the default), that's an error; if it's true, it's read
     * as (Observation.value as String)
     */
    @Getter @Setter private boolean allowPolymorphicNames;

    /**
     * Whether the string functions (contains(), startsWith(), endsWith(), indexOf(), length(), lower(), upper(),
     * toChars(), matches(), matchesFull(), replace() and replaceMatches()) also work on a focus that isn't a string, by
     * converting it to one first. FHIRPath says they only work on strings. False by default
     */
    @Getter @Setter private boolean doImplicitStringConversion;

    /**
     * FHIRPath says that what `as` and as() apply to must be a single item. If this is true, it can be a collection,
     * which they filter (like ofType()). The engine sets this to true when it's made for a version of FHIR before R5,
     * because content for those versions assumes it
     */
    @Getter @Setter private boolean doNotEnforceAsSingletonRule;

    /**
     * Whether FHIR type names in is, as and ofType match whatever their case: String is FHIR.string, as is FHIR.sTRING
     * (see resolveTypeName). Off by default, as FHIRPath says: type names are case sensitive, and an unqualified name
     * that isn't a FHIR type is a System type. This is for content written for engines that didn't do that - it
     * won't work with other FHIRPath engines. It has no other effect
     */
    @Getter @Setter private boolean fhirPathTypesCaseInsensitive;

    /**
     * Whether an expression can call a function that neither FHIRPath nor the host application services know. If this
     * is false (the default), parsing the expression fails
     */
    @Getter @Setter private boolean allowUknownFunctions;

    /**
     * Some R2 and R3 constraints assume that != is true when one side is empty, where FHIRPath says the result is
     * empty. If this is true, != works that way; set it when running constraints from R2 or R3. That is its only
     * effect, and it might be renamed in the future
     */
    @Getter @Setter private boolean legacyMode;

    /**
     * How long matches() and matchesFull() can run a regex for before it is stopped, in milliseconds
     */
    @Getter @Setter private long regexTimeoutMillis = 500;

    /**
     * How long an evaluation can take, in milliseconds (MAX_EXECUTION_MILLIS unless set). An expression comes from
     * content (an invariant, say), and can be written so that it doesn't end
     */
    @Getter @Setter private long maxExecutionMillis = MAX_EXECUTION_MILLIS;

    /**
     * The engine asks the host application services about a name that isn't an element, in case it's an implicit
     * constant. If this is true, it asks them first, and a constant they know hides any element with that name
     */
    @Getter @Setter private boolean checkWithHostServicesBeforeHand;

    /**
     * FHIRPath strings are in single quotes. If this is true, double quotes can be used as well, as some
     * implementations allow
     */
    @Getter @Setter private boolean allowDoubleQuotes;

    /**
     * Turn this on when checking expressions for SQL on FHIR: then the type check warns when a choice element is used
     * without ofType() (a column needs a single type), and when ofType() is used on something that isn't a choice
     */
    @Getter @Setter private boolean emitSQLonFHIRWarning;

    /**
     * The terminology service options passed to the server for the terminology operations the engine needs, in memberOf(),
     * entryIn() and resourcesIn()
     */
    @Getter @Setter private ValidationOptions terminologyServiceOptions = new ValidationOptions(FhirPublication.R5);

    /**
     * @deprecated this has never had any effect. Liquid uses the lexer's liquid mode (FHIRLexer.setLiquidMode)
     */
    @Deprecated(forRemoval = true) @Getter @Setter private boolean liquidMode;

    /**
     * Build a settings object with the right default options for the given version of FHIR.
     *
     * @param version
     * @return
     */
    public static FHIRPathEngineSettings forVersion(String version) {
      FHIRPathEngineSettings res = new FHIRPathEngineSettings();
      if (!VersionUtilities.isR5Plus(version)) {
        res.doNotEnforceAsSingletonRule = true;
      }
      return res;
    }

    /**
     * @return a copy of these settings, that changes to these settings don't affect. The terminology service options
     *   are copied too
     */
    public FHIRPathEngineSettings copy() {
      FHIRPathEngineSettings res = new FHIRPathEngineSettings();
      res.allowPolymorphicNames = allowPolymorphicNames;
      res.doImplicitStringConversion = doImplicitStringConversion;
      res.doNotEnforceAsSingletonRule = doNotEnforceAsSingletonRule;
      res.fhirPathTypesCaseInsensitive = fhirPathTypesCaseInsensitive;
      res.allowUknownFunctions = allowUknownFunctions;
      res.legacyMode = legacyMode;
      res.regexTimeoutMillis = regexTimeoutMillis;
      res.maxExecutionMillis = maxExecutionMillis;
      res.checkWithHostServicesBeforeHand = checkWithHostServicesBeforeHand;
      res.allowDoubleQuotes = allowDoubleQuotes;
      res.emitSQLonFHIRWarning = emitSQLonFHIRWarning;
      res.terminologyServiceOptions = terminologyServiceOptions.copy();
      res.liquidMode = liquidMode;
      return res;
    }
  }

  /**
   * A single thread context for use of the FHIRPathEngine.
   *
   * A frame is intended for a single use of the FHIRPathEngine
   * but can be reused. Note that 'single use' would assume at least
   * parse, check, execute, but there are other ways to make use of the engine
   *
   * A frame cannot be shared between concurrent uses of the FHIRPathEngine
   * and is intended for use in a single thread.
   *
   * Note that the frame makes its own copy of the settings and they are
   * immutable after construction (not changed in the engine, and not visible
   * outside, unless you play games with reflection). The location is the frame's,
   * not a setting: it's where the expression is, and can change between uses
   */
  public static class FHIRPathEvaluationFrame {
    private final FHIRPathEngineSettings settings;
    /**
     * If this has a value, it is added to every error message, to help a user find the expression when it is in some
     * bigger document
     */
    @Getter @Setter private String location;
    private List<IssueMessage> typeWarnings = new ArrayList<>();
    private final StringBuilder traceLog = new StringBuilder();

    /**
     * Construct a Frame, and make a copy of the settings
     * @param settings
     */
    public FHIRPathEvaluationFrame(FHIRPathEngineSettings settings) {
      this.settings = settings.copy();
    }

    /**
     * @return the type warnings from the last check() or checkOnTypes() that used this frame: each one starts with none
     */
    public List<IssueMessage> getTypeWarnings() {
      return Collections.unmodifiableList(typeWarnings);
    }

    /**
     * @return what trace() has logged in the evaluations that used this frame since it was made or last cleared ("" if
     *   nothing). The engine never clears it - an evaluation can be inside another one (a host application service
     *   can evaluate FHIRPath again with the same frame) - so the application decides when to, with clearTraceLog().
     *   The log is cut at the string limit of the run that fills it, and then ends with an ellipsis, and nothing more
     *   is added until it's cleared
     */
    public String getTraceLog() {
      return traceLog.toString();
    }

    /**
     * Empties the trace log (see getTraceLog)
     */
    public void clearTraceLog() {
      traceLog.setLength(0);
    }
  }

  private enum Equality { Null, True, False }
  
  private IWorkerContext worker;
  private IHostApplicationServices hostServices;
  private IDebugTracer tracer;
  private final FHIRPathAnalysis analysis;
  private ProfileUtilities profileUtilities;

  /**
   * Default Settings for the FHIRPathEngine
   */
  @Getter private final FHIRPathEngineSettings settings;
  /** the location for the frames the methods without a frame make (see setLocation): legacy, single-threaded use only */
  private String location;

  /**
   * @param worker - used when validating paths (@check), and used doing value set membership when executing tests (once that's defined)
   */
  public FHIRPathEngine(IWorkerContext worker) {
    this(worker, new ProfileUtilities(worker, null, null));
  }

  public FHIRPathEngine(IWorkerContext worker, ProfileUtilities utilities) {
    super();
    this.worker = worker;
    profileUtilities = utilities;
    boolean canStore = worker.canStoreAnalysis();
    FHIRPathAnalysis a = canStore ? (FHIRPathAnalysis) worker.retrieveAnalysis(this.getClass()) : null;
    if (a == null) {
      long definitionsVersion = canStore ? worker.getDefinitionsVersion() : 0;
      a = new FHIRPathAnalysis();
      a.specializations = Collections.unmodifiableList(worker.fetchSpecializations());
      for (StructureDefinition sd : a.specializations) {
        if (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION && sd.getKind() != StructureDefinitionKind.LOGICAL) {
          a.allTypes.put(sd.getName(), sd);
          if (sd.hasType()) {
            a.fhirTypeNamesByLowerCase.putIfAbsent(sd.getType().toLowerCase(java.util.Locale.ROOT), sd.getType());
          }
        }
        if (sd.getDerivation() == TypeDerivationRule.SPECIALIZATION && sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE) {
          a.primitiveTypes.add(sd.getName());
        }
      }
      if (canStore) {
        // shared by every engine on this context, so worth building it all now; otherwise (the analysis is this
        // engine's alone) each type is worked out when it is first asked about (typeAncestors)
        buildTypeHierarchy(a);
        worker.storeAnalysis(this.getClass(), a, definitionsVersion);
      }
    }
    analysis = a;
    settings = FHIRPathEngineSettings.forVersion(worker.getFHIRVersion());
  }

  // --- 3 methods to override in children -------------------------------------------------------
  // if you don't override, it falls through to the using the base reference implementation 
  // HAPI overrides to these to support extending the base model

  public IHostApplicationServices getHostServices() {
    return hostServices;
  }


  public void setHostServices(IHostApplicationServices constantResolver) {
    this.hostServices = constantResolver;
  }

  public IDebugTracer getTracer() {
    return tracer;
  }

  public void setTracer(IDebugTracer tracer) {
    this.tracer = tracer;
  }


  /**
   * Given an item, return all the children that conform to the pattern described in name
   * 
   * Possible patterns:
   *  - a simple name (which may be the base of a name with [] e.g. value[x])
   *  - a name with a type replacement e.g. valueCodeableConcept
   *  - * which means all children
   *  - ** which means all descendants
   *
   *  thbis would be removed as unused, except that it's protected - something out there uses it?
   * @param item
   * @param name
   * @param result
   * @throws FHIRException 
   */
  @Deprecated
  protected void getChildrenByName(Base item, String name, List<Base> result) throws FHIRException {
    getChildrenByName(legacyFrame(), item, name, result);
  }

  private void getChildrenByName(FHIRPathEvaluationFrame frame, Base item, String name, List<Base> result) throws FHIRException {
    String tn = null;
    if (frame.settings.allowPolymorphicNames) {
      // we'll look to see whether we have a polymorphic name 
      for (Property p : item.getChildren()) {
        if (p.getName().endsWith("[x]")) {
          String n = p.getName().substring(0, p.getName().length()-3);
          if (name.startsWith(n)) {
            tn = name.substring(n.length());
            name = n;
            break;            
          }
        }
      }
    }
    // getChildValues, not getNamedValue: getNamedValue is the raw per-element switch generated
    // onto each class, and it does not implement the "*" wildcard that children() and
    // descendants() pass in here. getChildValues is the accessor that does (and it filters
    // nulls, and never returns null itself)
    for (Base v : item.getChildValues(name, false)) {
      if (tn == null || v.fhirType().equalsIgnoreCase(tn)) {
        result.add(filterIdType(v));
      }
    }
  }

  private Base filterIdType(Base v) {
    if (v instanceof IIdType) {
      return (Base) ((IIdType) v).toUnqualifiedVersionless().withResourceType(null);
    }
    return v;
  }
// --- public API -------------------------------------------------------
  /**
   * Parse a path for later use using execute
   * 
   * @param path
   * @return
   * @throws PathEngineException 
   * @throws Exception
   */
  public ExpressionNode parse(String path) throws FHIRLexerException {
    return parse(path, null);
  }

  public ExpressionNode parse(FHIRPathEvaluationFrame frame, String path) throws FHIRLexerException {
    return parse(frame, path, null);
  }

  public ExpressionNode parse(String path, String name) throws FHIRLexerException {
    return parse(legacyFrame(), path, name);
  }

  public ExpressionNode parse(FHIRPathEvaluationFrame frame, String path, String name) throws FHIRLexerException {
    FHIRLexer lexer = new FHIRLexer(path, name, false, frame.settings.allowDoubleQuotes);
    if (lexer.done()) {
      throw lexer.error("Path cannot be empty");
    }
    ExpressionNode result = parseExpression(frame, lexer, true, 0);
    if (!lexer.done()) {
      throw lexer.error("Premature ExpressionNode termination at unexpected token \""+lexer.getCurrent()+"\"");
    }
    result.check();
    return result;    
  }

  public static class ExpressionNodeWithOffset {
    private int offset;
    private ExpressionNode node;
    public ExpressionNodeWithOffset(int offset, ExpressionNode node) {
      super();
      this.offset = offset;
      this.node = node;
    }
    public int getOffset() {
      return offset;
    }
    public ExpressionNode getNode() {
      return node;
    }

  }

  /**
   * Parse a path for later use using execute, but allow the path to be part of some other syntax (e.g. a Liquid expression)
   *
   * @param lexer
   * @return
   * @throws FHIRLexerException
   */
  public ExpressionNodeWithOffset parsePartialExpression(FHIRLexer lexer) throws FHIRLexerException {
    return parsePartialExpression(legacyFrame(), lexer);
  }
  /**
   * Parse a path for later use using execute, but allow the path to be part of some other syntax (e.g. a Liquid expression)
   * 
   * @param lexer
   * @return
   * @throws FHIRLexerException
   */
  public ExpressionNodeWithOffset parsePartialExpression(FHIRPathEvaluationFrame frame, FHIRLexer lexer) throws FHIRLexerException {
    if (lexer.done()) {
      throw lexer.error("Path cannot be empty");
    }
    ExpressionNode result = parseExpression(frame, lexer, true, 0);
    result.check();
    return new ExpressionNodeWithOffset(lexer.getCurrentStart(), result);    
  }

  /**
   * Parse a path for later use using execute
   *
   * @param path
   * @return
   * @throws PathEngineException
   * @throws Exception
   */
  public ExpressionNodeWithOffset parsePartial(String path, int i) throws FHIRLexerException {
    return parsePartial(legacyFrame(), path, i);
  }
  /**
   * Parse a path for later use using execute
   * 
   * @param path
   * @return
   * @throws PathEngineException 
   * @throws Exception
   */
  public ExpressionNodeWithOffset parsePartial(FHIRPathEvaluationFrame frame, String path, int i) throws FHIRLexerException {
    FHIRLexer lexer = new FHIRLexer(path, i, frame.settings.allowDoubleQuotes);
    if (lexer.done()) {
      throw lexer.error("Path cannot be empty");
    }
    ExpressionNode result = parseExpression(frame, lexer, true, 0);
    result.check();
    return new ExpressionNodeWithOffset(lexer.getCurrentStart(), result);    
  }

  /**
   * Parse a path that is part of some other syntax
   *
   * @return
   * @throws PathEngineException
   * @throws Exception
   */
  public ExpressionNode parse(FHIRLexer lexer) throws FHIRLexerException {
    return parse(legacyFrame(), lexer);
  }
  /**
   * Parse a path that is part of some other syntax
   *  
   * @return
   * @throws PathEngineException 
   * @throws Exception
   */
  public ExpressionNode parse(FHIRPathEvaluationFrame frame, FHIRLexer lexer) throws FHIRLexerException {
    ExpressionNode result = parseExpression(frame, lexer, true, 0);
    result.check();
    return result;    
  }

  /**
   * check that paths referred to in the ExpressionNode are valid
   * 
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   * 
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   * 
   * @param context - the logical type against which this path is applied
   * @throws DefinitionException
   * @throws PathEngineException 
   * @if the path is not valid
   */
  public TypeDetails check(Object appContext, String rootResourceType, String resourceType, String context, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, resourceType, context, expr);
  }

  /**
   * check that paths referred to in the ExpressionNode are valid
   *
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   *
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   *
   * @param context - the logical type against which this path is applied
   * @throws DefinitionException
   * @throws PathEngineException
   * @if the path is not valid
   */
  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, String context, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, frame, rootResourceType, resourceType, context, expr, null);
  }

  /**
   * check that paths referred to in the ExpressionNode are valid
   *
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   *
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   *
   * @param context - the logical type against which this path is applied
   * @throws DefinitionException
   * @throws PathEngineException
   * @if the path is not valid
   */
  public TypeDetails check(Object appContext, String rootResourceType, String resourceType, String context, ExpressionNode expr, Set<ElementDefinition> elementDependencies) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, resourceType, context, expr, elementDependencies);
}
  /**
   * check that paths referred to in the ExpressionNode are valid
   *
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   *
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   *
   * @param context - the logical type against which this path is applied
   * @throws DefinitionException
   * @throws PathEngineException
   * @if the path is not valid
   */
  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, String context, ExpressionNode expr, Set<ElementDefinition> elementDependencies) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();

    // if context is a path that refers to a type, do that conversion now
    TypeDetails types;
    if (context == null) {
      types = null; // this is a special case; the first path reference will have to resolve to something in the context
    } else if (!context.contains(".")) {
      StructureDefinition sd = worker.fetchTypeDefinition(context);
      if (sd == null) {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT, context);
      }
      types = new TypeDetails(CollectionStatus.SINGLETON, sd.getUrl());
    } else {
      String ctxt = context.substring(0, context.indexOf('.'));
      if (Utilities.isAbsoluteUrl(resourceType)) {
        ctxt = resourceType; //.substring(0, resourceType.lastIndexOf("/")+1)+ctxt;
      }
      StructureDefinition sd = StructureDefinitionUtilities.findType(worker, ctxt);
      if (sd == null) {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT, context);
      }
      List<ElementDefinitionMatch> edl = getElementDefinition(frame, sd, context, true, expr);
      if (edl.size() == 0) {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT_ELEMENT, context);
      }
      if (edl.size() > 1) {
        throw new Error("Not handled here yet");
      }
      ElementDefinitionMatch ed = edl.get(0);
      if (ed.fixedType != null) {
        types = new TypeDetails(CollectionStatus.SINGLETON, ed.fixedType);
      } else if (ed.getDefinition().getTypeList().isEmpty() || isAbstractType(ed.getDefinition().getTypeList())) {
        types = new TypeDetails(CollectionStatus.SINGLETON, ctxt + "#" + context);
      } else {
        types = new TypeDetails(CollectionStatus.SINGLETON);
        for (TypeRefComponent t : ed.getDefinition().getTypeList()) {
          types.addType(t.getCode());
        }
      }
    }

    return executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, resourceType, types, types, limitsFor(frame, appContext)), types, expr, elementDependencies, true, false, expr);
  }

  /**
   * check that paths referred to in the ExpressionNode are valid
   *
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   *
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   *
   * @param context - the logical type against which this path is applied
   * @throws DefinitionException
   * @throws PathEngineException
   * @if the path is not valid
   */
  public TypeDetails checkOnTypes(Object appContext, String rootResourceType, String resourceType, List<String> typeList, ExpressionNode expr, List<IssueMessage> warnings) throws FHIRLexerException, PathEngineException, DefinitionException {
    return checkOnTypes(appContext, legacyFrame(), rootResourceType, resourceType, typeList, expr, warnings);
  }
    /**
     * check that paths referred to in the ExpressionNode are valid
     *
     * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
     *
     * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
     *
     * @param context - the logical type against which this path is applied
     * @throws DefinitionException
     * @throws PathEngineException
     * @if the path is not valid
     */
  public TypeDetails checkOnTypes(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, List<String> typeList, ExpressionNode expr, List<IssueMessage> warnings) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();

    // if context is a path that refers to a type, do that conversion now 
    TypeDetails types = new TypeDetails(CollectionStatus.SINGLETON);
    for (String t : typeList) {
      if (!t.contains(".")) {
        StructureDefinition sd = worker.fetchTypeDefinition(t);
        if (sd == null) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT, t);        
        }
        types.addType(sd.getUrl());
      } else {
        boolean checkTypeName = false;
        String ctxt = null;
        if (t.contains("#")) {
          ctxt = t.substring(0, t.indexOf('#'));
          t = t.substring(t.indexOf('#')+1);
        } else if (Utilities.isAbsoluteUrl(t)) {
          ctxt = t;
          t = ctxt.substring(ctxt.lastIndexOf("/")+1);
          checkTypeName = true;
        } else {
          ctxt = t.substring(0, t.indexOf('.'));
        }
        StructureDefinition sd = StructureDefinitionUtilities.findType(worker, ctxt);
        if (sd == null) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT, t);
        }
        String tn = checkTypeName ? sd.getSnapshot().getElementFirstRep().getPath() : t;          

        List<ElementDefinitionMatch> edl = getElementDefinition(frame, sd, tn, true, expr);
        if (edl.size() == 0) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT_ELEMENT, t);
        }
        if (edl.size() > 1) {
          throw new Error("not handled here either");
        }
        ElementDefinitionMatch ed = edl.get(0);
        if (ed.fixedType != null) { 
          types.addType(ed.fixedType);
        } else if (ed.getDefinition().getTypeList().isEmpty() || isAbstractType(ed.getDefinition().getTypeList())) { 
          types.addType(sd.getType()+"#"+t);
        } else {
          for (TypeRefComponent tt : ed.getDefinition().getTypeList()) { 
            types.addType(tt.getCode());
          }
        }
      }
    }
    TypeDetails res = executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, resourceType, types, types, limitsFor(frame, appContext)), types, expr, null, true, false, expr);
    warnings.addAll(frame.typeWarnings);
    return res;
  }

  public TypeDetails checkOnTypes(Object appContext, String rootResourceType, String resourceType, TypeDetails types, ExpressionNode expr, List<IssueMessage> warnings) throws FHIRLexerException, PathEngineException, DefinitionException {
    return checkOnTypes(appContext, legacyFrame(), rootResourceType, resourceType, types, expr, warnings);
  }

  public TypeDetails checkOnTypes(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, TypeDetails types, ExpressionNode expr, List<IssueMessage> warnings) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();
    TypeDetails res = executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, resourceType, types, types, limitsFor(frame, appContext)), types, expr, null, true, false, expr);
    warnings.addAll(frame.typeWarnings);
    return res;
  }

  public TypeDetails checkOnTypes(Object appContext, String rootResourceType, String resourceType, TypeDetails types, ExpressionNode expr, List<IssueMessage> warnings, boolean canBeNone) throws FHIRLexerException, PathEngineException, DefinitionException {
    return checkOnTypes(appContext, legacyFrame(), rootResourceType, resourceType, types, expr, warnings, canBeNone);
  }
  public TypeDetails checkOnTypes(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, TypeDetails types, ExpressionNode expr, List<IssueMessage> warnings, boolean canBeNone) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();
    TypeDetails res = executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, resourceType, types, types, limitsFor(frame, appContext)), types, expr, null, true, canBeNone, expr);
    warnings.addAll(frame.typeWarnings);
    return res;
  }
  /**
   * check that paths referred to in the ExpressionNode are valid
   *
   * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
   *
   * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
   *
   * @throws DefinitionException
   * @throws PathEngineException
   * @if the path is not valid
   */
  public TypeDetails check(Object appContext, String rootResourceType, String resourceType, List<String> resourceTypes, ExpressionNode expr, Set<ElementDefinition> elementDependencies) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, resourceType, resourceTypes, expr, elementDependencies);
  }
    /**
     * check that paths referred to in the ExpressionNode are valid
     *
     * xPathStartsWithValueRef is a hack work around for the fact that FHIR Path sometimes needs a different starting point than the xpath
     *
     * returns a list of the possible types that might be returned by executing the ExpressionNode against a particular context
     *
     * @throws DefinitionException
     * @throws PathEngineException
     * @if the path is not valid
     */
  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, List<String> resourceTypes, ExpressionNode expr, Set<ElementDefinition> elementDependencies) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();

    // if context is a path that refers to a type, do that conversion now 
    TypeDetails types = null;
    for (String rt : resourceTypes) {
      if (types == null) {
        types = new TypeDetails(CollectionStatus.SINGLETON, rt);
      } else {
        types.addType(rt);
      }
    }

    return executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, resourceType, types, types, limitsFor(frame, appContext)), types, expr, elementDependencies, true, false, expr);
  }

  private FHIRException makeExceptionPlural(FHIRPathEvaluationFrame frame, Integer num, ExpressionNode holder, String constName, Object... args) {
    String fmt = worker.formatMessagePlural(num, constName, args);
    if (frame.location != null) {
      fmt = fmt + " "+worker.formatMessagePlural(num, I18nConstants.FHIRPATH_LOCATION, frame.location);
    }
    if (holder != null) {      
       return new PathEngineException(fmt, constName, holder.getStart(), holder.toString());
    } else {
      return new PathEngineException(fmt, constName);
    }
  }
  
  private FHIRException makeException(FHIRPathEvaluationFrame frame, ExpressionNode holder, String constName, Object... args) {
    String fmt = worker.formatMessage(constName, args);
    if (frame.location != null) {
      fmt = fmt + " "+worker.formatMessage(I18nConstants.FHIRPATH_LOCATION, frame.location);
    }
    if (holder != null) {      
       return new PathEngineException(fmt, constName, holder.getStart(), holder.toString());
    } else {
      return new PathEngineException(fmt, constName);
    }
  }

  public TypeDetails check(Object appContext, String rootResourceType, StructureDefinition sd, String context, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, sd, context, expr);
  }
  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, StructureDefinition sd, String context, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();
    // if context is a path that refers to a type, do that conversion now 
    TypeDetails types; 
    if (!context.contains(".")) {
      types = new TypeDetails(CollectionStatus.SINGLETON, sd.getUrl());
    } else {
      List<ElementDefinitionMatch> edl = getElementDefinition(frame, sd, context, true, expr);
      if (edl.size() == 0) {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT_ELEMENT, context);
      }
      if (edl.size() > 1) {
        throw new Error("Unhandled case?");
      }
      ElementDefinitionMatch ed = edl.get(0);
      if (ed.fixedType != null) { 
        types = new TypeDetails(CollectionStatus.SINGLETON, ed.fixedType);
      } else if (ed.getDefinition().getTypeList().isEmpty() || isAbstractType(ed.getDefinition().getTypeList())) { 
        types = new TypeDetails(CollectionStatus.SINGLETON, sd.getUrl()+"#"+context);
      } else {
        types = new TypeDetails(CollectionStatus.SINGLETON);
        for (TypeRefComponent t : ed.getDefinition().getTypeList()) { 
          types.addType(t.getCode());
        }
      }
    }

    return executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, sd.getUrl(), types, types, limitsFor(frame, appContext)), types, expr, null, true, false, expr);
  }

  public TypeDetails check(Object appContext, String rootResourceType, StructureDefinition sd, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, sd, expr);
  }

  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, StructureDefinition sd, ExpressionNode expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();
    // if context is a path that refers to a type, do that conversion now 
    TypeDetails types = null; // this is a special case; the first path reference will have to resolve to something in the context
    return executeType(new ExecutionTypeContext(frame, appContext, rootResourceType, sd == null ? null : sd.getUrl(), null, types, limitsFor(frame, appContext)), types, expr, null, true, false, expr);
  }

  public TypeDetails check(Object appContext, String rootResourceType, String resourceType, String context, String expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    return check(appContext, legacyFrame(), rootResourceType, resourceType, context, expr);
  }
  public TypeDetails check(Object appContext, FHIRPathEvaluationFrame frame, String rootResourceType, String resourceType, String context, String expr) throws FHIRLexerException, PathEngineException, DefinitionException {
    frame.typeWarnings.clear();
    return check(appContext, frame, rootResourceType, resourceType, context, parse(frame, expr));
  }

  private @Nullable Integer compareDateTimeElements(Base theL, Base theR, boolean theEquivalenceTest) {
    DateTimeType left = theL instanceof DateTimeType ? (DateTimeType) theL : new DateTimeType(theL.primitiveValue()); 
    DateTimeType right = theR instanceof DateTimeType ? (DateTimeType) theR : new DateTimeType(theR.primitiveValue()); 

    if (theEquivalenceTest) {
      return left.equalsUsingFhirPathRules(right) == Boolean.TRUE ? 0 : 1;
    }

    // compareTimes needs both values in UTC: convert copies, because left and right can be values in the resource
    if (left.getPrecision().ordinal() > TemporalPrecisionEnum.DAY.ordinal()) {
      left = utcCopy(left);
    }
    if (right.getPrecision().ordinal() > TemporalPrecisionEnum.DAY.ordinal()) {
      right = utcCopy(right);
    }
    return BaseDateTimeType.compareTimes(left, right, null);
  }

  private DateTimeType utcCopy(DateTimeType value) {
    DateTimeType copy = new DateTimeType();
    copy.setValue(value.getValue());
    copy.setPrecision(value.getPrecision());
    copy.setTimeZoneZulu(true);
    return copy;
  }

  private Integer compareTimeElements(Base theL, Base theR, boolean theEquivalenceTest) {
    TimeType left = theL instanceof TimeType ? (TimeType) theL : new TimeType(theL.primitiveValue()); 
    TimeType right = theR instanceof TimeType ? (TimeType) theR : new TimeType(theR.primitiveValue()); 

    if (left.getHour() < right.getHour()) {
      return -1;
    } else if (left.getHour() > right.getHour()) {
      return 1;
      // hour is not a valid precision 
      //    } else if (dateLeft.getPrecision() == TemporalPrecisionEnum.YEAR && dateRight.getPrecision() == TemporalPrecisionEnum.YEAR) {
      //      return 0;
      //    } else if (dateLeft.getPrecision() == TemporalPrecisionEnum.HOUR || dateRight.getPrecision() == TemporalPrecisionEnum.HOUR) {
      //      return null;
    }

    if (left.getMinute() < right.getMinute()) {
      return -1;
    } else if (left.getMinute() > right.getMinute()) {
      return 1;
    } else if (left.getPrecision() == TemporalPrecisionEnum.MINUTE && right.getPrecision() == TemporalPrecisionEnum.MINUTE) {
      return 0;
    } else if (left.getPrecision() == TemporalPrecisionEnum.MINUTE || right.getPrecision() == TemporalPrecisionEnum.MINUTE) {
      return null;
    }

    if (left.getSecond() < right.getSecond()) {
      return -1;
    } else if (left.getSecond() > right.getSecond()) {
      return 1;
    } else {
      return 0;
    }

  }


  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param ExpressionNode - the parsed ExpressionNode statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Base base, ExpressionNode ExpressionNode) throws FHIRException {
    return evaluate(null, legacyFrame(), base, ExpressionNode);
  }


  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param ExpressionNode - the parsed ExpressionNode statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Object appContext, Base base, ExpressionNode ExpressionNode) throws FHIRException {
    return evaluate(appContext, legacyFrame(), base, ExpressionNode);
  }

  /**
   * evaluate a path and return the matching elements
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param ExpressionNode - the parsed ExpressionNode statement to use
   */
  public List<Base> evaluate(Object appContext, FHIRPathEvaluationFrame frame, Base base, ExpressionNode ExpressionNode) throws FHIRException {
    Base resource = base != null && base.isResource() ? base : null;
    return evaluate(appContext, frame, resource, resource, base, ExpressionNode, null);
  }
  
  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Base base, String path) throws FHIRException {
    return evaluate(null, legacyFrame(), base, path);
  }

  /**
   * evaluate a path and return the matching elements
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   */
  public List<Base> evaluate(Object appContext, FHIRPathEvaluationFrame frame, Base base, String path) throws FHIRException {
    return evaluate(appContext, frame, base, parse(frame, path));
  }

  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param ExpressionNode - the parsed ExpressionNode statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Object appContext, Resource focusResource, Resource rootResource, Base base, ExpressionNode ExpressionNode) throws FHIRException {
    return evaluate(appContext, legacyFrame(), focusResource, rootResource, base, ExpressionNode, null);
  }

  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param expressionNode - the parsed ExpressionNode statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Object appContext, Base focusResource, Base rootResource, Base base, ExpressionNode expressionNode) throws FHIRException {
    return evaluate(appContext, legacyFrame(), focusResource, rootResource, base, expressionNode, null);
  }

  /**
   * evaluate a path and return the matching elements
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param expressionNode - the parsed ExpressionNode statement to use
   */
  public List<Base> evaluate(Object appContext, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, ExpressionNode expressionNode) throws FHIRException {
    return evaluate(appContext, frame, focusResource, rootResource, base, expressionNode, null);
  }

  /**
   * evaluate a path with a set of variables already in scope, and return the matching elements.
   *
   * <p>The variables are visible to the expression as %name, exactly as if they had been introduced
   * by defineVariable(). This is for callers that have their own notion of named variables to make
   * available - e.g. the Questionnaire 'variable' extension, whose variables are in scope for the
   * expressions in the Questionnaire that declares them.
   *
   * @param base - the object against which the path is being evaluated
   * @param expressionNode - the parsed ExpressionNode statement to use
   * @param variables - variables to define before evaluation; may be null
   */
  public List<Base> evaluate(Object appContext, Base focusResource, Base rootResource, Base base, ExpressionNode expressionNode, Map<String, List<Base>> variables) throws FHIRException {
    return evaluate(appContext, legacyFrame(), focusResource, rootResource, base, expressionNode, variables);
  }

  /**
   * evaluate a path with a set of variables already in scope, and return the matching elements (see above)
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param variables - variables to define before evaluation; may be null
   */
  public List<Base> evaluate(Object appContext, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, ExpressionNode expressionNode, Map<String, List<Base>> variables) throws FHIRException {
    List<Base> list = new ArrayList<Base>();
    if (base != null) {
      list.add(base);
    }
    ExecutionContext context = new ExecutionContext(frame, appContext, focusResource, rootResource, base, base, null);
    if (variables != null) {
      for (Map.Entry<String, List<Base>> e : variables.entrySet()) {
        context.setDefinedVariable(e.getKey(), e.getValue());
      }
    }
    return execute(context, list, expressionNode, true);
  }

  /**
   * evaluate a path and return the matching elements
   * 
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public List<Base> evaluate(Object appContext, Resource focusResource, Resource rootResource, Base base, String path) throws FHIRException {
    return evaluate(appContext, legacyFrame(), focusResource, rootResource, base, path);
  }

  /**
   * evaluate a path and return the matching elements
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   */
  public List<Base> evaluate(Object appContext, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, String path) throws FHIRException {
    return evaluate(appContext, frame, focusResource, rootResource, base, parse(frame, path), null);
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   * 
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public boolean evaluateToBoolean(Resource focusResource, Resource rootResource, Base base, String path) throws FHIRException {
    return convertToBoolean(evaluate(null, focusResource, rootResource, base, path));
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   * 
   * @param base - the object against which the path is being evaluated
   * @return
   * @throws FHIRException 
   * @
   */
  public boolean evaluateToBoolean(Resource focusResource, Resource rootResource, Base base, ExpressionNode node) throws FHIRException {
    return convertToBoolean(evaluate(null, focusResource, rootResource, base, node));
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   * 
   * @param appInfo - application context
   * @param base - the object against which the path is being evaluated
   * @return
   * @throws FHIRException 
   * @
   */
  public boolean evaluateToBoolean(Object appInfo, Resource focusResource, Resource rootResource, Base base, ExpressionNode node) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, focusResource, rootResource, base, node));
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   * 
   * @param base - the object against which the path is being evaluated
   * @return
   * @throws FHIRException 
   * @
   */
  public boolean evaluateToBoolean(Object appInfo, Base focusResource, Base rootResource, Base base, ExpressionNode node) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, focusResource, rootResource, base, node));
  }

  /**
   * evaluate a path with a set of variables already in scope, and return true or false
   *
   * @param base - the object against which the path is being evaluated
   * @param variables - variables to define before evaluation; may be null
   */
  public boolean evaluateToBoolean(Object appInfo, Base focusResource, Base rootResource, Base base, ExpressionNode node, Map<String, List<Base>> variables) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, focusResource, rootResource, base, node, variables));
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   */
  public boolean evaluateToBoolean(Object appInfo, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, String path) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, frame, focusResource, rootResource, base, path));
  }

  /**
   * evaluate a path and return true or false (e.g. for an invariant)
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param node - the parsed expression to use
   */
  public boolean evaluateToBoolean(Object appInfo, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, ExpressionNode node) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, frame, focusResource, rootResource, base, node));
  }

  /**
   * evaluate a path with a set of variables already in scope, and return true or false
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param variables - variables to define before evaluation; may be null
   */
  public boolean evaluateToBoolean(Object appInfo, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, ExpressionNode node, Map<String, List<Base>> variables) throws FHIRException {
    return convertToBoolean(evaluate(appInfo, frame, focusResource, rootResource, base, node, variables));
  }

  /**
   * evaluate a path and a string containing the outcome (for display)
   * 
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   * @return
   * @throws FHIRException 
   * @
   */
  public String evaluateToString(Base base, String path) throws FHIRException {
    return convertToString(evaluate(base, path));
  }

  /**
   * evaluate a path and return a string describing the outcome
   *
   * @param frame - the settings to use, and where the trace log goes
   * @param base - the object against which the path is being evaluated
   * @param path - the FHIR Path statement to use
   */
  public String evaluateToString(Object appInfo, FHIRPathEvaluationFrame frame, Base base, String path) throws FHIRException {
    return convertToString(frame, evaluate(appInfo, frame, base, path));
  }

  public String evaluateToString(Object appInfo, Base focusResource, Base rootResource, Base base, ExpressionNode node) throws FHIRException {
    return evaluateToString(appInfo, legacyFrame(), focusResource, rootResource, base, node);
  }

  /**
   * evaluate a path and return a string describing the outcome
   *
   * @param frame - the settings to use, and where the trace log goes
   */
  public String evaluateToString(Object appInfo, FHIRPathEvaluationFrame frame, Base focusResource, Base rootResource, Base base, ExpressionNode node) throws FHIRException {
    // the string the run makes is limited as the strings it makes along the way are
    return convertToString(frame, evaluate(appInfo, frame, focusResource, rootResource, base, node), limitsFor(frame, appInfo).getMaxStringLength());
  }

  /**
   * worker routine for converting a set of objects to a string representation
   * 
   * @param items - result from @evaluate
   * @return
   */
  public String convertToString(List<Base> items) {
    return convertToString(items, org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_STRING_LENGTH);
  }

  public String convertToString(FHIRPathEvaluationFrame frame, List<Base> items) {
    return convertToString(frame, items, org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_STRING_LENGTH);
  }

  /**
   * as convertToString(items), but no more than maxLength characters (0 or less: no limit): a collection of strings can
   * add up to far more than any one of them
   */
  public String convertToString(List<Base> items, int maxLength) {
    return convertToString(legacyFrame(), items, maxLength);
  }

  public String convertToString(FHIRPathEvaluationFrame frame, List<Base> items, int maxLength) {
    StringBuilder b = new StringBuilder();
    boolean first = true;
    for (Base item : items) {
      if (first)  {
        first = false;
      } else {
        b.append(',');
      }

      b.append(convertToString(item));
      if (maxLength > 0 && b.length() > maxLength) {
        throw makeException(frame, null, I18nConstants.FHIRPATH_STRING_TOO_LONG, Integer.toString(maxLength));
      }
    }
    return b.toString();
  }

  public String convertToString(Base item) {
    if (item instanceof IIdType) {
      return ((IIdType)item).getIdPart();
    } else if (item.isPrimitive()) {
      return item.primitiveValue();
    } else if (item.fhirType().equals("Quantity")) {
      Quantity q = makeQuantity(item);
      if (q.hasUnit() && Utilities.existsInList(q.getUnit(), "year", "years", "month", "months", "week", "weeks", "day", "days", "hour", "hours", "minute", "minutes", "second", "seconds", "millisecond", "milliseconds")
          && (!q.hasSystem() || q.getSystem().equals("http://unitsofmeasure.org"))) {
        return (q.hasValue() ? decimalToString(q.getValue()) : "")+" "+q.getUnit();
      }
      if ("http://unitsofmeasure.org".equals(q.getSystem())) {
        String u = "'"+q.getCode()+"'";
        return (q.hasValue() ? decimalToString(q.getValue()) : "")+" "+u;
      } else {
        // not a FHIRPath Quantity (no UCUM code): its value, and its unit as text
        return ((q.hasValue() ? decimalToString(q.getValue()) : "")+(q.hasUnit() ? " "+q.getUnit() : "")).trim();
      }
    } else
      return item.toString();
  }

  /**
   * worker routine for converting a set of objects to a boolean representation (for invariants)
   * 
   * @param items - result from @evaluate
   * @return
   */
  public boolean convertToBoolean(List<Base> items) {
    if (items == null) {
      return false;
    } else if (items.size() == 1 && items.get(0) instanceof BooleanType) {
      return ((BooleanType) items.get(0)).getValue();
    } else if (items.size() == 1 && items.get(0).isBooleanPrimitive()) { // element model
      return Boolean.valueOf(items.get(0).primitiveValue());
    } else { 
      return items.size() > 0;
    }
  }


  /**
   * Adds what trace() was given to the log (unless the host takes it). The log is limited to the run's string limit:
   * past that, it ends with an ellipsis and nothing more is added. Each item is no longer than the limit, but there
   * can be very many of them, and trace() can be called for each item of a big collection
   */
  private void addToLog(ExecutionContext context, String name, List<Base> contents) {
    if (hostServices == null || !hostServices.log(name, contents)) {
      StringBuilder traceLog = context.frame.traceLog;
      int max = context.getExecutionLimits().getMaxStringLength();
      if (logIsFull(traceLog, max)) {
        return;
      }
      if (traceLog.length() > 0) {
        traceLog.append("; ");
      }
      traceLog.append(name);
      traceLog.append(": ");
      boolean first = true;
      for (Base b : contents) {
        if (logIsFull(traceLog, max)) {
          return;
        }
        if (first) {
          first = false;
        } else {
          traceLog.append(",");
        }
        traceLog.append(convertToString(b));
      }
      logIsFull(traceLog, max);
    }
  }

  /** Whether the log has reached the string limit (max; 0 or less: none). When it first does, it's cut there and ends with an ellipsis */
  private static boolean logIsFull(StringBuilder log, int max) {
    if (max <= 0 || log.length() < max) {
      return false;
    }
    if (log.length() > max || log.charAt(max - 1) != '\u2026') {
      log.setLength(max - 1);
      log.append('\u2026');
    }
    return true;
  }

  public class ExecutionContext extends org.hl7.fhir.utilities.LimitedExecutionContext {
    private Object appInfo;
    private Base focusResource;
    private Base rootResource;
    private Base context;
    private Base thisItem;
    private List<Base> total;
    private int index;
    private Map<String, List<Base>> definedVariables;
    private final FHIRPathEvaluationFrame frame;

    public ExecutionContext(Object appInfo, Base resource, Base rootResource, Base context, Base thisItem) {
      this(legacyFrame(), appInfo, resource, rootResource, context, thisItem, null);
    }

    /** limits: the run's, for a context within a run; null to take them from the app context, or make new ones */
    private ExecutionContext(FHIRPathEvaluationFrame frame, Object appInfo, Base resource, Base rootResource, Base context, Base thisItem, org.hl7.fhir.utilities.ExecutionLimits limits) {
      super(limits != null ? limits : FHIRPathEngine.this.limitsFor(frame, appInfo));
      this.frame = frame;
      this.appInfo = appInfo;
      this.context = context;
      this.focusResource = resource; 
      this.rootResource = rootResource; 
      this.thisItem = thisItem;
      this.index = 0;
    }
    public Base getFocusResource() {
      return focusResource;
    }
    public Base getRootResource() {
      return rootResource;
    }
    public Base getThisItem() {
      return thisItem;
    }
    public List<Base> getTotal() {
      return total;
    }

    public void next() {
      index++;
    }
    public Base getIndex() {
      return new IntegerType(index).noExtensions();
    }

    public ExecutionContext setIndex(int i) {
      index = i;
      return this;
    }

    public boolean hasDefinedVariable(String name) {
      return definedVariables != null && definedVariables.containsKey(name);
    }

    public List<Base> getDefinedVariable(String name) {
      return definedVariables == null ? makeNull() : definedVariables.get(name);
    }

    public void setDefinedVariable(String name, List<Base> value) {
      if (isSystemVariable(name))
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_REDEFINE_VARIABLE, name), I18nConstants.FHIRPATH_REDEFINE_VARIABLE);

      if (definedVariables == null) {
        definedVariables = new HashMap<String, List<Base>>();
      } else {
        if (definedVariables.containsKey(name)) {
          // Can't do this, so throw an error
          throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_REDEFINE_VARIABLE, name), I18nConstants.FHIRPATH_REDEFINE_VARIABLE);
        }
      }

      definedVariables.put(name, value);
    }
  }

  private static class ExecutionTypeContext extends org.hl7.fhir.utilities.LimitedExecutionContext {
    private Object appInfo; 
    private String resource;
    private TypeDetails context;
    private TypeDetails thisItem;
    private TypeDetails total;
    private Map<String, TypeDetails> definedVariables;
    private String rootResource;
    private FHIRPathEvaluationFrame frame;

    public ExecutionTypeContext(FHIRPathEvaluationFrame frame, Object appInfo, String rootResource, String resource, TypeDetails context, TypeDetails thisItem, org.hl7.fhir.utilities.ExecutionLimits limits) {
      super(limits);
      this.frame = frame;
      this.appInfo = appInfo;
      this.rootResource = rootResource;
      this.resource = resource;
      this.context = context;
      this.thisItem = thisItem;

    }
    public String getResource() {
      return resource;
    }
    public TypeDetails getThisItem() {
      return thisItem;
    }

    public boolean hasDefinedVariable(String name) {
      return definedVariables != null && definedVariables.containsKey(name);
    }

    public TypeDetails getDefinedVariable(String name) {
      return definedVariables == null ? null : definedVariables.get(name);
    }

    public void setDefinedVariable(String name, TypeDetails value) {
      if (isSystemVariable(name))
        throw new PathEngineException("Redefine of variable "+name, I18nConstants.FHIRPATH_REDEFINE_VARIABLE);

      if (definedVariables == null) {
        definedVariables = new HashMap<String, TypeDetails>();
      } else {
        if (definedVariables.containsKey(name)) {
          // Can't do this, so throw an error
          throw new PathEngineException("Redefine of variable "+name, I18nConstants.FHIRPATH_REDEFINE_VARIABLE);
        }
      }

      definedVariables.put(name, value);
    }
  }

  private ExpressionNode parseExpression(FHIRPathEvaluationFrame frame, FHIRLexer lexer, boolean proximal, int depth) throws FHIRLexerException {
    if (depth > MAX_PARSE_DEPTH) {
      throw lexer.error("The expression is nested too deeply (more than "+MAX_PARSE_DEPTH+" levels)");
    }
    ExpressionNode result = new ExpressionNode(lexer.nextId());
    ExpressionNode wrapper = null;
    SourceLocation c = lexer.getCurrentStartLocation().copy();
    result.setStart(lexer.getCurrentStartLocation().copy());
    // special: +/- represents a unary operation at this point, but cannot be a feature of the lexer, since that's not always true.
    // so we back correct for both +/- and as part of a numeric constant below.

    // special: +/- represents a unary operation at this point, but cannot be a feature of the lexer, since that's not always true.
    // so we back correct for both +/- and as part of a numeric constant below.
    if (Utilities.existsInList(lexer.getCurrent(), "-", "+")) {
      wrapper = new ExpressionNode(lexer.nextId());
      wrapper.setKind(Kind.Unary);
      wrapper.setOperation(Operation.fromCode(lexer.take()));
      wrapper.setStart(lexer.getCurrentLocation().copy());
      wrapper.setProximal(proximal);
    }

    if (lexer.getCurrent() == null) {
      throw lexer.error("Expression terminated unexpectedly");
    } else if (lexer.isConstant()) {
      boolean isString = lexer.isStringConstant();
      if (!isString && (lexer.getCurrent().startsWith("-") || lexer.getCurrent().startsWith("+"))) {
        // the grammar says that this is a unary operation; it affects the correct processing order of the inner operations
        wrapper = new ExpressionNode(lexer.nextId());
        wrapper.setKind(Kind.Unary);
        wrapper.setOperation(Operation.fromCode(lexer.getCurrent().substring(0, 1)));
        wrapper.setProximal(proximal);
        wrapper.setStart(lexer.getCurrentLocation().copy());
        String unsigned = lexer.getCurrent().substring(1);
        if (unsigned.isEmpty() || unsigned.charAt(0) < '0' || unsigned.charAt(0) > '9') {
          throw lexer.error("Found "+lexer.getCurrent()+" expecting a number");
        }
        lexer.setCurrent(unsigned);
      }
      result.setEnd(lexer.getCurrentLocation().copy());
      result.setConstant(processConstant(lexer));
      result.setKind(Kind.Constant);
      if (!isString && !lexer.done() && (result.getConstant() instanceof IntegerType || result.getConstant() instanceof DecimalType) && (lexer.isStringConstant() || lexer.hasToken("year", "years", "month", "months", "week", "weeks", "day", "days", "hour", "hours", "minute", "minutes", "second", "seconds", "millisecond", "milliseconds"))) {
        // it's a quantity
        String ucum = null;
        String unit = null;
        if (lexer.hasToken("year", "years", "month", "months", "week", "weeks", "day", "days", "hour", "hours", "minute", "minutes", "second", "seconds", "millisecond", "milliseconds")) {
          String s = lexer.take();
          unit = s;
          if (s.equals("year") || s.equals("years")) {
            // this is not the UCUM year
          } else if (s.equals("month") || s.equals("months")) {
            // this is not the UCUM month
          } else if (s.equals("week") || s.equals("weeks")) {
            ucum = "wk";
          } else if (s.equals("day") || s.equals("days")) {
            ucum = "d";
          } else if (s.equals("hour") || s.equals("hours")) {
            ucum = "h";
          } else if (s.equals("minute") || s.equals("minutes")) {
            ucum = "min";
          } else if (s.equals("second") || s.equals("seconds")) {
            ucum = "s";
          } else { // (s.equals("millisecond") || s.equals("milliseconds"))
            ucum = "ms";
          } 
        } else {
          result.setEnd(lexer.getCurrentLocation().copy());
          ucum = lexer.readConstant("units");
        }
        // a quantity literal is a System.Quantity, as the engine's other quantities are
        result.setConstant(new Quantity().setValue(new BigDecimal(result.getConstant().primitiveValue())).setUnit(unit == null ? ucum : unit).setSystem(ucum == null ? null : "http://unitsofmeasure.org").setCode(ucum).noExtensions());
      }
      if (result.getConstant() != null) { // null: {}
        // a parsed expression is shared: it's cached, and evaluated by many callers, maybe on more than one thread, and
        // evaluating a literal returns this object, not a copy of it
        result.getConstant().freeze();
      }
    } else if ("(".equals(lexer.getCurrent())) {
      lexer.next();
      result.setKind(Kind.Group);
      result.setGroup(parseExpression(frame, lexer, true, depth + 1));
      if (!")".equals(lexer.getCurrent())) {
        throw lexer.error("Found "+lexer.getCurrent()+" expecting a \")\"");
      }
      result.setEnd(lexer.getCurrentLocation().copy());
      lexer.next();
    } else {
      if (!lexer.isToken() && !lexer.getCurrent().startsWith("`")) {
        throw lexer.error("Found "+lexer.getCurrent()+" expecting a token name");
      }
      if (lexer.isFixedName()) {
        result.setEnd(lexer.getCurrentLocation().copy());
        result.setName(lexer.readFixedName("Path Name"));
        if (Utilities.noString(result.getName())) {
          throw lexer.error("Found `` expecting a name: there is nothing between the backticks");
        }
      } else {
        result.setEnd(lexer.getCurrentLocation().copy());
        result.setName(lexer.take());
      }
      if (!result.checkName()) {
        throw lexer.error("Found "+result.getName()+" expecting a valid token name");
      }
      if ("(".equals(lexer.getCurrent())) {
        Function f = Function.fromCode(result.getName());
        FunctionDetails details = null;
        if (f == null) {
          if (hostServices != null) {
            details = hostServices.resolveFunction(this, result.getName());
          }
          if (details == null && !frame.settings.allowUknownFunctions) {
            throw lexer.error("The name "+result.getName()+" is not a known function name");
          }
          f = Function.Custom;
        }
        result.setKind(Kind.Function);
        result.setFunction(f);
        lexer.next();
        while (!")".equals(lexer.getCurrent())) { 
          result.getParameters().add(parseExpression(frame, lexer, true, depth + 1));
          if (",".equals(lexer.getCurrent())) {
            lexer.next();
          } else if (!")".equals(lexer.getCurrent())) {
            throw lexer.error("The token "+lexer.getCurrent()+" is not expected here - either a \",\" or a \")\" expected");
          }
        }
        lexer.next();
        checkParameters(lexer, c, result, details);
      } else {
        result.setKind(Kind.Name);
      }
    }
    ExpressionNode focus = result;
    if ("[".equals(lexer.getCurrent())) {
      ExpressionNode item = new ExpressionNode(lexer.nextId());
      item.setKind(Kind.Function);
      item.setFunction(Function.Item);
      item.setStart(lexer.getCurrentStartLocation().copy());
      lexer.next();
      item.getParameters().add(parseExpression(frame, lexer, true, depth + 1));
      if (!"]".equals(lexer.getCurrent())) {
        throw lexer.error("The token "+lexer.getCurrent()+" is not expected here - a \"]\" expected");
      }
      item.setEnd(lexer.getCurrentLocation().copy());
      lexer.next();
      result.setInner(item);
      focus = item;
    }
    if (".".equals(lexer.getCurrent())) {
      lexer.next();
      focus.setInner(parseExpression(frame, lexer, false, depth + 1));
    }
    if (wrapper != null && proximal && lexer.isOp()) {
      // a sign applies to its operand, not to the operators after it: -1 + 2 is (-1) + 2, not -(1 + 2). So the unary
      // (0 - 1) is made one value before the operators are read, and their precedence can't take it apart
      wrapper.setOpNext(result);
      result.setProximal(false);
      ExpressionNode group = newGroup(lexer, wrapper);
      group.setStart(wrapper.getStart());
      group.setEnd(result.getEnd());
      result = group;
      wrapper = null;
    }
    result.setProximal(proximal);
    if (proximal) {
      // the operators apply to the whole expression so far, not to an indexer on it (name[0].family = 'x')
      focus = result;
      int operators = 0;
      while (lexer.isOp()) {
        if (++operators > MAX_OPERATOR_CHAIN) {
          // a chain of operators is parsed in a loop, not nested, so MAX_PARSE_DEPTH doesn't limit it, but checking and
          // evaluating it recurse along it: a very long one (1 + 1 + 1 + ...) overflows the stack
          throw lexer.error("The expression has too many operators in a row (more than "+MAX_OPERATOR_CHAIN+")");
        }
        focus.setOperation(Operation.fromCode(lexer.getCurrent()));
        focus.setOpStart(lexer.getCurrentStartLocation().copy());
        focus.setOpEnd(lexer.getCurrentLocation().copy());
        lexer.next();
        focus.setOpNext(parseExpression(frame, lexer, false, depth + 1));
        focus = focus.getOpNext();
      }
      result = organisePrecedence(lexer, result);
    }
    if (wrapper != null) {
      wrapper.setOpNext(result);
      result.setProximal(false);
      result = wrapper;
      if (!proximal) {
        // the operand of another operator (5 * -2): the unary (0 - 2) has to stay one value, or the operator
        // precedence would make it 5 * 0 - 2
        ExpressionNode group = newGroup(lexer, wrapper);
        group.setStart(wrapper.getStart());
        group.setEnd(wrapper.getOpNext().getEnd());
        result = group;
      }
    }
    return result;
  }

  private ExpressionNode organisePrecedence(FHIRLexer lexer, ExpressionNode node) {
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Times, Operation.DivideBy, Operation.Div, Operation.Mod)); 
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Plus, Operation.Minus, Operation.Concatenate));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Is, Operation.As));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Union)); 
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.LessThan, Operation.Greater, Operation.LessOrEqual, Operation.GreaterOrEqual));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Equals, Operation.Equivalent, Operation.NotEquals, Operation.NotEquivalent));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.In, Operation.Contains, Operation.MemberOf));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.And));
    node = gatherPrecedence(lexer, node, EnumSet.of(Operation.Xor, Operation.Or));
    // last: implies
    return node;
  }
   

  private ExpressionNode gatherPrecedence(FHIRLexer lexer, ExpressionNode start, EnumSet<Operation> ops) {
    //	  work : boolean;
    //	  focus, node, group : ExpressionNode;

    assert(start.isProximal());

    // is there anything to do?
    boolean work = false;
    ExpressionNode focus = start.getOpNext();
    if (ops.contains(start.getOperation())) {
      while (focus != null && focus.getOperation() != null) {
        work = work || !ops.contains(focus.getOperation());
        focus = focus.getOpNext();
      }
    } else {
      while (focus != null && focus.getOperation() != null) {
        work = work || ops.contains(focus.getOperation());
        focus = focus.getOpNext();
      }
    }  
    if (!work) {
      return start;
    }

    // entry point: tricky
    ExpressionNode group;
    if (ops.contains(start.getOperation())) {
      group = newGroup(lexer, start);
      group.setProximal(true);
      focus = start;
      start = group;
    } else {
      ExpressionNode node = start;

      focus = node.getOpNext();
      while (!ops.contains(focus.getOperation())) {
        node = focus;
        focus = focus.getOpNext();
      }
      group = newGroup(lexer, focus);
      node.setOpNext(group);
    }

    // now, at this point:
    //   group is the group we are adding to, it already has a .group property filled out.
    //   focus points at the group.group
    do {
      // run until we find the end of the sequence
      while (ops.contains(focus.getOperation())) {
        focus = focus.getOpNext();
      }
      if (focus.getOperation() != null) {
        group.setOperation(focus.getOperation());
        group.setOpNext(focus.getOpNext());
        group.setOpStart(focus.getOpStart());
        group.setOpEnd(focus.getOpEnd());
        focus.setOperation(null);
        focus.setOpNext(null);
        // now look for another sequence, and start it
        ExpressionNode node = group;
        focus = group.getOpNext();
        if (focus != null) { 
          while (focus != null && !ops.contains(focus.getOperation())) {
            node = focus;
            focus = focus.getOpNext();
          }
          if (focus != null) { // && (focus.Operation in Ops) - must be true 
            group = newGroup(lexer, focus);
            node.setOpNext(group);
          }
        }
      }
    }
    while (focus != null && focus.getOperation() != null);
    return start;
  }


  private ExpressionNode newGroup(FHIRLexer lexer, ExpressionNode next) {
    ExpressionNode result = new ExpressionNode(lexer.nextId());
    result.setKind(Kind.Group);
    result.setGroup(next);
    result.getGroup().setProximal(true);
    return result;
  }

  private Base processConstant(FHIRLexer lexer) throws FHIRLexerException {
    if (lexer.isStringConstant()) {
      return new StringType(processConstantString(lexer.take(), lexer)).noExtensions();
    } else if (Utilities.isInteger(lexer.getCurrent())) {
      return new IntegerType(lexer.take()).noExtensions();
    } else if (Utilities.isDecimal(lexer.getCurrent(), false)) {
      return new DecimalType(lexer.take()).noExtensions();
    } else if (Utilities.existsInList(lexer.getCurrent(), "true", "false")) {
      return new BooleanType(lexer.take()).noExtensions();
    } else if (lexer.getCurrent().equals("{}")) {
      lexer.take();
      return null;
    } else if (lexer.getCurrent().startsWith("%") || lexer.getCurrent().startsWith("@")) {
      return new FHIRConstant(lexer.take());
    } else {
      throw lexer.error("Invalid Constant "+lexer.getCurrent());
    }
  }

  //  procedure CheckParamCount(c : integer);
  //  begin
  //    if exp.Parameters.Count <> c then
  //      raise lexer.error('The function "'+exp.name+'" requires '+inttostr(c)+' parameters', offset);
  //  end;

  private boolean checkParamCount(FHIRLexer lexer, SourceLocation location, ExpressionNode exp, int count) throws FHIRLexerException {
    if (exp.getParameters().size() != count) {
      throw lexer.error("The function \""+exp.getName()+"\" requires "+Integer.toString(count)+" parameters", location.toString(), location);
    }
    return true;
  }

  private boolean checkParamCount(FHIRLexer lexer, SourceLocation location, ExpressionNode exp, int countMin, int countMax) throws FHIRLexerException {
    if (exp.getParameters().size() < countMin || exp.getParameters().size() > countMax) {
      throw lexer.error("The function \""+exp.getName()+"\" requires between "+Integer.toString(countMin)+" and "+Integer.toString(countMax)+" parameters", location.toString(), location);
    }
    return true;
  }

  private boolean checkParamCountOneOf(FHIRLexer lexer, SourceLocation location, ExpressionNode exp, int count1, int count2) throws FHIRLexerException {
    if (exp.getParameters().size() != count1 && exp.getParameters().size() != count2) {
      throw lexer.error("The function \""+exp.getName()+"\" requires "+Integer.toString(count1)+" or "+Integer.toString(count2)+" parameters", location.toString(), location);
    }
    return true;
  }

  private boolean checkParameters(FHIRLexer lexer, SourceLocation location, ExpressionNode exp, FunctionDetails details) throws FHIRLexerException {
    switch (exp.getFunction()) {
    case Empty: return checkParamCount(lexer, location, exp, 0);
    case Not: return checkParamCount(lexer, location, exp, 0);
    case Exists: return checkParamCount(lexer, location, exp, 0, 1);
    case SubsetOf: return checkParamCount(lexer, location, exp, 1);
    case SupersetOf: return checkParamCount(lexer, location, exp, 1);
    case IsDistinct: return checkParamCount(lexer, location, exp, 0);
    case Distinct: return checkParamCount(lexer, location, exp, 0);
    case Count: return checkParamCount(lexer, location, exp, 0);
    case Where: return checkParamCount(lexer, location, exp, 1);
    case Select: return checkParamCount(lexer, location, exp, 1);
    case All: return checkParamCount(lexer, location, exp, 0, 1);
    case Repeat: return checkParamCount(lexer, location, exp, 1);
    case Aggregate: return checkParamCount(lexer, location, exp, 1, 2);
    case Item: return checkParamCount(lexer, location, exp, 1);
    case As: return checkParamCount(lexer, location, exp, 1);
    case OfType: return checkParamCount(lexer, location, exp, 1);
    case Type: return checkParamCount(lexer, location, exp, 0);
    case Is: return checkParamCount(lexer, location, exp, 1);
    case Single: return checkParamCount(lexer, location, exp, 0);
    case First: return checkParamCount(lexer, location, exp, 0);
    case Last: return checkParamCount(lexer, location, exp, 0);
    case Tail: return checkParamCount(lexer, location, exp, 0);
    case Skip: return checkParamCount(lexer, location, exp, 1);
    case Take: return checkParamCount(lexer, location, exp, 1);
    case Union: return checkParamCount(lexer, location, exp, 1);
    case Combine: return checkParamCount(lexer, location, exp, 1);
    case Intersect: return checkParamCount(lexer, location, exp, 1);
    case Exclude: return checkParamCount(lexer, location, exp, 1);
    case Iif: return checkParamCount(lexer, location, exp, 2,3);
    case Lower: return checkParamCount(lexer, location, exp, 0);
    case Upper: return checkParamCount(lexer, location, exp, 0);
    case ToChars: return checkParamCount(lexer, location, exp, 0);
    case IndexOf : return checkParamCount(lexer, location, exp, 1);
    case Substring: return checkParamCount(lexer, location, exp, 1, 2);
    case StartsWith: return checkParamCount(lexer, location, exp, 1);
    case EndsWith: return checkParamCount(lexer, location, exp, 1);
    case Matches: return checkParamCount(lexer, location, exp, 1);
    case MatchesFull: return checkParamCount(lexer, location, exp, 1);
    case ReplaceMatches: return checkParamCount(lexer, location, exp, 2);
    case Contains: return checkParamCount(lexer, location, exp, 1);
    case Replace: return checkParamCount(lexer, location, exp, 2);
    case Length: return checkParamCount(lexer, location, exp, 0);
    case Children: return checkParamCount(lexer, location, exp, 0);
    case Descendants: return checkParamCount(lexer, location, exp, 0);
    case MemberOf: return checkParamCount(lexer, location, exp, 1);
    case Trace: return checkParamCount(lexer, location, exp, 1, 2);
    case DefineVariable: return checkParamCount(lexer, location, exp, 1, 2);
    case Check: return checkParamCount(lexer, location, exp, 2);
    case Today: return checkParamCount(lexer, location, exp, 0);
    case Now: return checkParamCount(lexer, location, exp, 0);
    case Resolve: return checkParamCount(lexer, location, exp, 0);
    case Extension: return checkParamCount(lexer, location, exp, 1);
    case AllFalse: return checkParamCount(lexer, location, exp, 0);
    case AnyFalse: return checkParamCount(lexer, location, exp, 0);
    case AllTrue: return checkParamCount(lexer, location, exp, 0);
    case AnyTrue: return checkParamCount(lexer, location, exp, 0);
    case HasValue: return checkParamCount(lexer, location, exp, 0);
    case Encode: return checkParamCount(lexer, location, exp, 1);
    case Decode: return checkParamCount(lexer, location, exp, 1);
    case Escape: return checkParamCount(lexer, location, exp, 1);
    case Unescape: return checkParamCount(lexer, location, exp, 1);
    case Trim: return checkParamCount(lexer, location, exp, 0);
    case Split: return checkParamCount(lexer, location, exp, 1);
    case Join: return checkParamCount(lexer, location, exp, 0, 1);    
    case HtmlChecks1: return checkParamCount(lexer, location, exp, 0);
    case HtmlChecks2: return checkParamCount(lexer, location, exp, 0);
    case Comparable: return checkParamCount(lexer, location, exp, 1);
    case ToInteger: return checkParamCount(lexer, location, exp, 0);
    case ToDecimal: return checkParamCount(lexer, location, exp, 0);
    case ToString: return checkParamCount(lexer, location, exp, 0);
    case ToQuantity: return checkParamCount(lexer, location, exp, 0); // this has an optional unit parameter
    case ToBoolean: return checkParamCount(lexer, location, exp, 0);
    case ToDate: return checkParamCount(lexer, location, exp, 0);
    case ToDateTime: return checkParamCount(lexer, location, exp, 0);
    case ToTime: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToInteger: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToDecimal: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToString: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToQuantity: return checkParamCount(lexer, location, exp, 0); // this has an optional unit parameter
    case ConvertsToBoolean: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToDateTime: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToDate: return checkParamCount(lexer, location, exp, 0);
    case ConvertsToTime: return checkParamCount(lexer, location, exp, 0);
    case ConformsTo: return checkParamCount(lexer, location, exp, 1);
    case Round: return checkParamCount(lexer, location, exp, 0, 1); 
    case Sqrt: return checkParamCount(lexer, location, exp, 0); 
    case Abs: return checkParamCount(lexer, location, exp, 0);
    case Ceiling:  return checkParamCount(lexer, location, exp, 0);
    case Exp:  return checkParamCount(lexer, location, exp, 0);
    case Floor:  return checkParamCount(lexer, location, exp, 0);
    case Ln:  return checkParamCount(lexer, location, exp, 0);
    case Log:  return checkParamCount(lexer, location, exp, 1);
    case Power:  return checkParamCount(lexer, location, exp, 1);
    case Truncate: return checkParamCount(lexer, location, exp, 0);
    case Sort: return checkParamCount(lexer, location, exp, 0, 10);
    case Coalesce: return checkParamCount(lexer, location, exp, 1, Integer.MAX_VALUE); // un-bounded number of parameters
    case LowBoundary: return checkParamCount(lexer, location, exp, 0, 1);
    case HighBoundary: return checkParamCount(lexer, location, exp, 0, 1);
    case Precision: return checkParamCount(lexer, location, exp, 0);
    case hasTemplateIdOf: return checkParamCount(lexer, location, exp, 1);
      case Debug: return checkParamCount(lexer, location, exp, 0, 1);
      case Section: return checkParamCountOneOf(lexer, location, exp, 2, 4);
      case Entry: return checkParamCountOneOf(lexer, location, exp, 2, 4);
      case EntryIn: return checkParamCountOneOf(lexer, location, exp, 1, 3);
      case Resources: return checkParamCount(lexer, location, exp, 2, 3);
      case ResourcesIn: return checkParamCount(lexer, location, exp, 1, 2);
      case SameSubject: return checkParamCount(lexer, location, exp, 0, 1);
      case HasCoding: return checkParamCount(lexer, location, exp, 2, 3);
      case IsKnown: return checkParamCount(lexer, location, exp, 0);
      case HasData: return checkParamCount(lexer, location, exp, 0);
    case Custom: if (details != null) {
        return checkParamCount(lexer, location, exp, details.getMinParameters(), details.getMaxParameters());
      }
    }
    return false;
  }

  /**
   * The limits of an evaluation: those of the app context, if it's the context of a run of another engine (Liquid's,
   * when Liquid runs FHIRPath), so that the whole run has one budget; otherwise new ones, from the frame's settings
   */
  private org.hl7.fhir.utilities.ExecutionLimits limitsFor(FHIRPathEvaluationFrame frame, Object appInfo) {
    org.hl7.fhir.utilities.ExecutionLimits limits = org.hl7.fhir.utilities.LimitedExecutionContext.limitsOf(appInfo);
    if (limits == null) {
      return makeExecutionLimits(frame.settings);
    }
    // an evaluation in a run that's under way: the clock is read now (once per evaluation), so one that starts after
    // the run is out of time is refused at once, not some checks later (see ExecutionLimits.isOutOfTime)
    limits.isOutOfTimeNow();
    return limits;
  }

  /** a budget for a run, from this engine's settings (Liquid makes the budget for a template's run with this) */
  public org.hl7.fhir.utilities.ExecutionLimits makeExecutionLimits() {
    return makeExecutionLimits(settings);
  }

  private static org.hl7.fhir.utilities.ExecutionLimits makeExecutionLimits(FHIRPathEngineSettings settings) {
    return new org.hl7.fhir.utilities.ExecutionLimits(settings.maxExecutionMillis, org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_DEPTH,
        org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_ITEMS, org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_STRING_LENGTH);
  }

  /**
   * Checks the run's budget: the time, and the size of a collection being made (null if there isn't one). Called as
   * each expression starts and ends, and in loops that can run long or make big collections without evaluating
   * anything (distinct(), union(), subsetOf()...)
   */
  private void checkLimits(ExecutionContext context, ExpressionNode exp, List<Base> list) {
    checkLimits(context, exp, list, 1);
  }

  /**
   * As checkLimits(context, exp, list), for a step that does this much work: in a loop that compares each item with
   * the items of another list (distinct(), ~, union()...), the size of that other list. The clock is read once per so
   * many comparisons, rather than once per so many items of the outer loop, which, with big lists, could be hundreds
   * of millions of comparisons apart
   */
  private void checkLimits(ExecutionContext context, ExpressionNode exp, List<Base> list, int work) {
    org.hl7.fhir.utilities.ExecutionLimits limits = context.getExecutionLimits();
    if (limits.isOutOfTime(work)) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_TIMEOUT, limits.maxSeconds());
    }
    if (list != null && limits.isTooManyItems(list.size())) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_TOO_MANY_ITEMS, Integer.toString(limits.getMaxItems()));
    }
  }

  /**
   * The type check of an expression has a time limit, like running it: working out the type of descendants() means
   * going through every element of every type it can find inside the focus, and for a type that can contain resources
   * that's the whole model, every time descendants() is used
   */
  private void checkTypeLimits(FHIRPathEvaluationFrame frame, org.hl7.fhir.utilities.ExecutionLimits limits, ExpressionNode exp) {
    if (limits.isOutOfTime()) {
      throw makeException(frame, exp, I18nConstants.FHIRPATH_CHECK_TIMEOUT, limits.maxSeconds());
    }
  }

  /** checks the length of a string about to be made (+, &, replace() - each can double a string) */
  private void checkLength(ExecutionContext context, ExpressionNode exp, long length) {
    if (context.getExecutionLimits().isTooLong(length)) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_STRING_TOO_LONG, Integer.toString(context.getExecutionLimits().getMaxStringLength()));
    }
  }

  /** the strings a function made mustn't be too long */
  private List<Base> checkLengths(ExecutionContext context, ExpressionNode exp, List<Base> result) {
    for (Base b : result) {
      String v = b.primitiveValue();
      if (v != null) {
        checkLength(context, exp, v.length());
      }
    }
    return result;
  }

  /** how long f.replace(t, r) will be, without making it */
  private static long replacedLength(String f, String t, String r) {
    if (t.isEmpty()) {
      return f.length() + (long) (f.length() + 1) * r.length();
    }
    long count = 0;
    int i = f.indexOf(t);
    while (i >= 0) {
      count++;
      i = f.indexOf(t, i + t.length());
    }
    return f.length() + count * (r.length() - t.length());
  }

  private List<Base> execute(ExecutionContext inContext, List<Base> focus, ExpressionNode exp, boolean atEntry) throws FHIRException {
    checkLimits(inContext, exp, null);
    ExecutionContext context = contextForParameter(inContext);
    List<Base> work = new ArrayList<Base>();
    switch (exp.getKind()) {
    case Unary:
      work.add(new IntegerType(0).noExtensions());
      break;
    case Name:
      if (atEntry && exp.getName().equals("$this")) {
        work.add(context.getThisItem());
      } else if (atEntry && exp.getName().equals("$total")) {
        // (outside aggregate() there is no total: empty)
        if (context.getTotal() != null) {
          work.addAll(context.getTotal());
        }
      } else if (atEntry && exp.getName().equals("$index")) {
        work.add(context.getIndex());
      } else {
        for (Base item : focus) {
          List<Base> outcome = execute(context, item, exp, atEntry);
          for (Base base : outcome) {
            if (base != null) {
              work.add(base);
            }
          }
        }     
      }
      traceExpression(focus, exp, context, work);
      break;
    case Function:
      List<Base> work2 = evaluateFunction(context, focus, exp);
      work.addAll(work2);
      traceExpression(focus, exp, context, work);
      break;
    case Constant:
      work.addAll(resolveConstant(context, exp.getConstant(), FHIRPathConstantEvaluationMode.EXPLICIT, exp));
      traceExpression(focus, exp, context, work);
      break;
    case Group:
      work2 = execute(context, focus, exp.getGroup(), atEntry);
      work.addAll(work2);
      break;
    }

    if (exp.getInner() != null) {
      work = execute(context, work, exp.getInner(), false);
    }

    if (exp.isProximal() && exp.getOperation() != null) {
      ExpressionNode next = exp.getOpNext();
      ExpressionNode last = exp;
      while (next != null) {
        context = contextForParameter(inContext);
        List<Base> work2 = preOperate(context, work, last.getOperation(), exp);
        if (work2 != null) {
          work = work2;
        }
        else if (last.getOperation() == Operation.Is || last.getOperation() == Operation.As) {
          work2 = executeTypeName(context, focus, next, false);
          work = operate(context, work, last.getOperation(), work2, last);
          if (tracer != null) { tracer.traceOperationExpression(context, focus, work, last); }
        } else {
          work2 = execute(context, focus, next, true);
          work = operate(context, work, last.getOperation(), work2, last);
          if (tracer != null) { tracer.traceOperationExpression(context, focus, work, last); }
        }
        last = next;
        next = next.getOpNext();
      }
    }
    checkLimits(context, exp, work);
    return work;
  }

  private void traceExpression(List<Base> focus, ExpressionNode exp, ExecutionContext context, List<Base> work) {
    if (tracer == null) { return; }
    tracer.traceExpression(context, focus, work, exp);
  }

  private List<Base> executeTypeName(ExecutionContext context, List<Base> focus, ExpressionNode next, boolean atEntry) {
    List<Base> result = new ArrayList<Base>();
    if (next.getInner() != null) {
      result.add(new StringType(next.getName()+"."+next.getInner().getName()).noExtensions());
    } else { 
      result.add(new StringType(next.getName()).noExtensions());
    }
    return result;
  }


  private List<Base> preOperate(ExecutionContext context, List<Base> left, Operation operation, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0) {
      return null;
    }
    switch (operation) {
    case And:
      return isBoolean(left, false) ? makeBoolean(false) : null;
    case Or:
      return isBoolean(left, true) ? makeBoolean(true) : null;
    case Implies:
      Equality v = asBool(context, left, expr); 
      return v == Equality.False ? makeBoolean(true) : null;
    default: 
      return null;
    }
  }

  private List<Base> makeBoolean(boolean b) {
    List<Base> res = new ArrayList<Base>();
    res.add(new BooleanType(b).noExtensions());
    return res;
  }

  public static Quantity makeQuantity(Base base) {
    if (base == null) {
      return null;
    }
    if (base instanceof Quantity) {
      return (Quantity) base;
    }
    if (base instanceof org.hl7.fhir.services.elementmodel.Element) {
      return ObjectConverter.readAsQuantity((org.hl7.fhir.services.elementmodel.Element) base);
    }
    return null;
  }

  public static Identifier makeIdentifier(Base base) {
    if (base == null) {
      return null;
    }
    if (base instanceof Identifier) {
      return (Identifier) base;
    }
    if (base instanceof org.hl7.fhir.services.elementmodel.Element) {
      return ObjectConverter.readAsIdentifier((org.hl7.fhir.services.elementmodel.Element) base);
    }
    return null;
  }

  private List<Base> makeNull() {
    List<Base> res = new ArrayList<Base>();
    return res;
  }

  /**
   * A FHIR primitive can have extensions but no value (e.g. when the data-absent-reason extension is used).
   * Such an element is present in the tree - so exists() is true - but it has no value in the FHIRPath type
   * system, so anything that needs the value gets nothing (see hasValue() and getValue() in the FHIR spec)
   *
   * @param list the focus or an operand
   * @return true if the list is a single primitive that has no value
   */
  private boolean hasNoPrimitiveValue(List<Base> list) {
    return list.size() == 1 && list.get(0).isPrimitive() && list.get(0).primitiveValue() == null;
  }

  private TypeDetails executeTypeName(ExecutionTypeContext context, TypeDetails focus, ExpressionNode exp, boolean atEntry) throws PathEngineException, DefinitionException {
    return new TypeDetails(CollectionStatus.SINGLETON, exp.getName());
  }

  private TypeDetails executeType(ExecutionTypeContext inContext, TypeDetails focus, ExpressionNode exp, Set<ElementDefinition> elementDependencies, boolean atEntry, boolean canBeNone, ExpressionNode container) throws PathEngineException, DefinitionException {
    ExecutionTypeContext context = contextForParameter(inContext);
    checkTypeLimits(context.frame, context.getExecutionLimits(), exp);
    TypeDetails result = new TypeDetails(null);
    switch (exp.getKind()) {
    case Name:
      if (atEntry && exp.getName().equals("$this")) {
        result.update(context.getThisItem());
      } else if (atEntry && exp.getName().equals("$total")) {
        result.update(anything(CollectionStatus.UNORDERED));
      } else if (atEntry && exp.getName().equals("$index")) {
        result.addType(TypeDetails.FP_Integer);
      } else if (atEntry && focus == null) {
        TypeDetails ctxtType = executeContextType(context, exp.getName(), exp, FHIRPathConstantEvaluationMode.NOVALUE);
        if (ctxtType != null) {
          result.update(ctxtType);
        } else if (!canBeNone) { // the host services don't know the name, and there's no focus to look for it in
          throw makeException(inContext.frame, exp, I18nConstants.FHIRPATH_UNKNOWN_NAME, exp.getName(), "(none)");
        }
      } else {
        for (String s : focus.getTypes()) {
          result.update(executeType(s, exp, atEntry, focus, elementDependencies, inContext));
        }
        if (result.hasNoTypes()) {
          if (!canBeNone) { 
            throw makeException(inContext.frame, exp, I18nConstants.FHIRPATH_UNKNOWN_NAME, exp.getName(), focus.describe());
          } else {
            // return result;
          }
        }
      }
      doSQLOnFHIRCheck(inContext, result, exp);
      break;
    case Function:
      result.update(evaluateFunctionType(context, focus, exp, elementDependencies, container));
      break;
    case Unary:
      result.addType(TypeDetails.FP_Integer);
      result.addType(TypeDetails.FP_Decimal);
      result.addType(TypeDetails.FP_Quantity);
      break;
    case Constant:
      result.update(resolveConstantType(context, exp.getConstant(), exp, FHIRPathConstantEvaluationMode.EXPLICIT));
      break;
    case Group:
      result.update(executeType(context, focus, exp.getGroup(), elementDependencies, atEntry, canBeNone, exp));
    }
    if (exp.getTypes() == null) {
      exp.setTypesIfAbsent(result.copy()); // a copy: the caller can change result
    }

    if (exp.getInner() != null) {
      result = executeType(context, result, exp.getInner(), elementDependencies, false, false, exp);
    }

    if (exp.isProximal() && exp.getOperation() != null) {
      ExpressionNode next = exp.getOpNext();
      ExpressionNode last = exp;
      // type guards: in a chain of and / or / implies, an operand only matters for some of the types $this
      // might have (e.g. $this is dateTime implies ...). see TypeGuard
      Set<String> guardSubject = isLogicalOperation(exp.getOperation()) ? typeGuardSubject(inContext) : null;
      TypeGuard guard = guardSubject == null ? null : typeGuardForOperand(exp, guardSubject, focus);
      while (next != null) {
        context = contextForParameter(inContext);
        TypeDetails work;
        if (last.getOperation() == Operation.Is || last.getOperation() == Operation.As) {
          work = executeTypeName(context, focus, next, atEntry);
        } else {
          Set<String> narrowed = guardSubject == null ? null : narrowedTypesForOperand(last.getOperation(), guard, guardSubject);
          if (narrowed == null) {
            work = executeType(context, focus, next, elementDependencies, atEntry, canBeNone, exp);
          } else if (narrowed.isEmpty()) {
            // the operand can't affect the outcome for any type $this might have, so it's not type checked
            work = new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
          } else {
            TypeDetails nThis = narrowTypes(context.thisItem, narrowed);
            work = executeType(changeThis(context, nThis), isSameTypes(focus, context.thisItem) ? nThis : focus, next, elementDependencies, atEntry, canBeNone, exp);
          }
        }
        result = operateTypes(context, result, last.getOperation(), work, last);
        if (guardSubject != null) {
          guard = combineTypeGuards(last.getOperation(), guard, typeGuardForOperand(next, guardSubject, focus), guardSubject);
        }
        last = next;
        next = next.getOpNext();
      }
      if (exp.getOpTypes() == null) {
        exp.setOpTypesIfAbsent(result.copy()); // a copy: the caller can change result
      }
    }
    return result;
  }

  /**
   * Type guards. When a boolean expression tests the type of $this (e.g. $this is dateTime, $this.is(dateTime),
   * (...).not() of those, and combinations of them with and / or / implies), then the other operand of an
   * and / or / implies, or the branches of an iif(), can only affect the outcome for some of the types that $this
   * might have, so they are only type checked against those types:
   *
   *   A implies B, A and B, iif(A, B, ..) : B is checked against the types $this can have when A is true
   *   A or B, iif(A, .., B)                : B is checked against the types $this can have when A is false
   *
   * We don't assume short-circuit evaluation (FHIRPath allows it but doesn't require it) - the point is that B can't
   * change the outcome for the other types, whether or not it is evaluated. If there are no types left, B is not
   * checked at all.
   *
   * whenTrue / whenFalse are the types $this can have when the expression is true / false. A null TypeGuard
   * means 'nothing known' i.e. all the types $this can have, either way
   */
  private static class TypeGuard {
    private final Set<String> whenTrue;
    private final Set<String> whenFalse;

    private TypeGuard(Set<String> whenTrue, Set<String> whenFalse) {
      this.whenTrue = whenTrue;
      this.whenFalse = whenFalse;
    }

    private TypeGuard not() {
      return new TypeGuard(whenFalse, whenTrue);
    }
  }

  private enum TypeRelationship { IS_A, SUPERTYPE, UNRELATED, UNKNOWN }

  private boolean isLogicalOperation(Operation op) {
    return op == Operation.And || op == Operation.Or || op == Operation.Xor || op == Operation.Implies;
  }

  /**
   * the types of $this that type guards can narrow, or null if there's nothing to narrow.
   * Only a singleton - for a collection, 'is' is false because of the cardinality, not the type
   */
  private Set<String> typeGuardSubject(ExecutionTypeContext context) {
    TypeDetails thisItem = context.thisItem;
    if (thisItem == null || thisItem.hasNoTypes() || thisItem.getCollectionStatus() != CollectionStatus.SINGLETON) {
      return null;
    }
    return thisItem.getTypes();
  }

  private boolean isSameTypes(TypeDetails focus, TypeDetails thisItem) {
    return focus != null && thisItem != null && (focus == thisItem || focus.getTypes().equals(thisItem.getTypes()));
  }

  /**
   * @return the types to check the operand after 'op' against, or null if no narrowing applies
   */
  private Set<String> narrowedTypesForOperand(Operation op, TypeGuard guard, Set<String> subject) {
    if (guard == null) {
      return null;
    }
    switch (op) {
    case And:
    case Implies:
      return guard.whenTrue;
    case Or:
      return guard.whenFalse;
    default:
      return null;
    }
  }

  private TypeGuard combineTypeGuards(Operation op, TypeGuard left, TypeGuard right, Set<String> subject) {
    if (left == null && right == null) {
      return null;
    }
    Set<String> lt = left == null ? subject : left.whenTrue;
    Set<String> lf = left == null ? subject : left.whenFalse;
    Set<String> rt = right == null ? subject : right.whenTrue;
    Set<String> rf = right == null ? subject : right.whenFalse;
    switch (op) {
    case And:
      return new TypeGuard(intersectTypes(lt, rt), unionTypes(lf, rf));
    case Or:
      return new TypeGuard(unionTypes(lt, rt), intersectTypes(lf, rf));
    case Implies:
      return new TypeGuard(unionTypes(lf, rt), intersectTypes(lt, rf));
    default:
      return null;
    }
  }

  private Set<String> intersectTypes(Set<String> left, Set<String> right) {
    Set<String> res = new HashSet<>(left);
    res.retainAll(right);
    return res;
  }

  private Set<String> unionTypes(Set<String> left, Set<String> right) {
    Set<String> res = new HashSet<>(left);
    res.addAll(right);
    return res;
  }

  /**
   * what the expression node (including its inner chain and operator chain, if it's proximal) tells us about the type of $this
   */
  private TypeGuard typeGuardForNode(ExpressionNode node, Set<String> subject, TypeDetails focus) {
    if (node.isProximal() && node.getOperation() != null && node.getOpNext() != null) {
      if (node.getOperation() == Operation.Is) {
        // $this is X - Is binds tighter than anything logical, so the whole chain is just this
        if (isThis(node) && node.getOpNext().getOperation() == null) {
          return typeGuardForIs(node.getOpNext(), subject);
        }
        return null;
      }
      if (!isLogicalOperation(node.getOperation())) {
        return null;
      }
      TypeGuard guard = typeGuardForOperand(node, subject, focus);
      ExpressionNode last = node;
      ExpressionNode next = node.getOpNext();
      while (next != null) {
        if (!isLogicalOperation(last.getOperation())) {
          return null;
        }
        guard = combineTypeGuards(last.getOperation(), guard, typeGuardForOperand(next, subject, focus), subject);
        last = next;
        next = next.getOpNext();
      }
      return guard;
    } else {
      return typeGuardForOperand(node, subject, focus);
    }
  }

  /**
   * what the node tells us about the type of $this, ignoring any operation that follows it
   */
  private TypeGuard typeGuardForOperand(ExpressionNode node, Set<String> subject, TypeDetails focus) {
    TypeGuard guard;
    boolean isSubject; // true if the value of the node so far is $this itself
    ExpressionNode inner = node.getInner();
    if (node.getKind() == Kind.Group) {
      guard = typeGuardForNode(node.getGroup(), subject, focus);
      isSubject = false;
      if (guard == null) {
        return null;
      }
    } else if (node.getKind() == Kind.Name && "$this".equals(node.getName())) {
      guard = null;
      isSubject = true;
    } else if (node.getKind() == Kind.Function && node.getFunction() == Function.Is && isSameTypes(focus, new TypeDetails(CollectionStatus.SINGLETON, subject))) {
      // is(X) with an implied focus that is $this
      guard = typeGuardForIs(node.getParameters().get(0), subject);
      isSubject = false;
      if (guard == null) {
        return null;
      }
    } else {
      return null;
    }
    while (inner != null) {
      if (isSubject && inner.getKind() == Kind.Function && inner.getFunction() == Function.Is) {
        guard = typeGuardForIs(inner.getParameters().get(0), subject);
        isSubject = false;
        if (guard == null) {
          return null;
        }
      } else if (!isSubject && inner.getKind() == Kind.Function && inner.getFunction() == Function.Not) {
        guard = guard.not();
      } else {
        return null;
      }
      inner = inner.getInner();
    }
    return isSubject ? null : guard;
  }

  private boolean isThis(ExpressionNode node) {
    return node.getKind() == Kind.Name && "$this".equals(node.getName()) && node.getInner() == null;
  }

  private TypeGuard typeGuardForIs(ExpressionNode typeNode, Set<String> subject) {
    String tn;
    if (typeNode.getKind() != Kind.Name) {
      return null;
    } else if (typeNode.getInner() == null) {
      tn = typeNode.getName();
    } else if ("FHIR".equals(typeNode.getName()) && typeNode.getInner().getInner() == null) {
      tn = typeNode.getInner().getName();
    } else {
      return null; // System types etc - not worth it for now
    }
    Set<String> whenTrue = new HashSet<>();
    Set<String> whenFalse = new HashSet<>();
    for (String t : subject) {
      switch (typeRelationship(t, tn)) {
      case IS_A:
        whenTrue.add(t);
        break;
      case SUPERTYPE:
        whenTrue.add(ProfiledType.ns(tn));
        whenFalse.add(t);
        break;
      case UNRELATED:
        whenFalse.add(t);
        break;
      default:
        return null;
      }
    }
    return new TypeGuard(whenTrue, whenFalse);
  }

  /**
   * @param type a type uri from TypeDetails
   * @param tn the name of a FHIR type
   * @return IS_A if type is tn or a specialization of it, SUPERTYPE if tn is a specialization of type
   */
  private TypeRelationship typeRelationship(String type, String tn) {
    if (!type.startsWith(TypeDetails.FHIR_NS) || type.contains("#")) {
      return TypeRelationship.UNKNOWN;
    }
    String n = type.substring(TypeDetails.FHIR_NS.length());
    if (n.equals(tn)) {
      return TypeRelationship.IS_A;
    }
    Set<String> nAncestors = typeAncestors(analysis, n, true);
    Set<String> tnAncestors = typeAncestors(analysis, tn, true);
    if (nAncestors == null || tnAncestors == null) {
      return TypeRelationship.UNKNOWN;
    }
    if (nAncestors.contains(tn)) {
      return TypeRelationship.IS_A;
    }
    if (tnAncestors.contains(n)) {
      return TypeRelationship.SUPERTYPE;
    }
    return TypeRelationship.UNRELATED;
  }

  /**
   * @return the subset of types (keeping profiles and bindings) that are in the narrowed set, plus any types in the narrowed set that aren't (more specialised types)
   */
  private TypeDetails narrowTypes(TypeDetails types, Set<String> narrowed) {
    TypeDetails res = new TypeDetails(types.getCollectionStatus());
    for (ProfiledType pt : types.getProfiledTypes()) {
      if (narrowed.contains(pt.getUri())) {
        res.addType(pt);
      }
    }
    for (String t : narrowed) {
      if (!res.getTypes().contains(t)) {
        res.addType(t);
      }
    }
    res.addTargets(types.getTargets());
    return res;
  }

  private void doSQLOnFHIRCheck(ExecutionTypeContext context, TypeDetails focus, ExpressionNode expr) {
    if (context.frame.settings.emitSQLonFHIRWarning) {
      // special Logic for SQL-on-FHIR:
      if (focus.isChoice()) {
        if (expr.getInner() == null || expr.getInner().getFunction() != Function.OfType) {
          context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_CHOICE_NO_TYPE_SPECIFIER, expr.toString()), I18nConstants.FHIRPATH_CHOICE_NO_TYPE_SPECIFIER));
        }
      } else if (expr.getInner() != null && expr.getInner().getFunction() == Function.OfType) {
        context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_CHOICE_SPURIOUS_TYPE_SPECIFIER, expr.toString()), I18nConstants.FHIRPATH_CHOICE_SPURIOUS_TYPE_SPECIFIER));
      }
    }
  }
  private List<Base> resolveConstant(ExecutionContext context, Base constant, FHIRPathConstantEvaluationMode mode, ExpressionNode expr) throws PathEngineException {
    if (constant == null) {
      return new ArrayList<Base>();
    }
    if (!(constant instanceof FHIRConstant)) {
      return new ArrayList<Base>(Arrays.asList(constant));
    }
    FHIRConstant c = (FHIRConstant) constant;
    if (c.getValue().startsWith("%")) {
      String varName = c.getValue().substring(1);
      if (context.hasDefinedVariable(varName)) {
        return context.getDefinedVariable(varName);
      }
      return resolveConstant(context, c.getValue(), mode, expr);
    } else if (c.getValue().startsWith("@")) {
      Base date = processDateConstant(context, c.getValue().substring(1), expr);
      // (a time that there isn't - @T25:00 - is no value: empty)
      return date == null ? new ArrayList<Base>() : new ArrayList<Base>(Arrays.asList(date));
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONSTANT, c.getValue());
    }
  }

  /**
   * The result of lowBoundary() or highBoundary() on a date or dateTime, as a dateTime. A boundary to the hour or
   * the minute can't be made into a dateTime directly (FHIR has no dateTime that stops at the hour or the minute),
   * so anything with a time is made the way a constant in an expression is
   */
  private Base dateBoundary(ExecutionContext context, ExpressionNode expr, String value) {
    if (value.contains("T")) {
      return processDateConstant(context, value, expr);
    }
    return new DateTimeType(value).noExtensions();
  }

  private Base processDateConstant(ExecutionContext context, String value, ExpressionNode expr) throws PathEngineException {
    String date = null;
    String time = null;
    String tz = null;

    TemporalPrecisionEnum temp = null;

    if (value.startsWith("T")) {
      time = value.substring(1);
    } else if (!value.contains("T")) {
      date = value;
    } else {
      String[] p = value.split("T");
      date = p[0];
      if (p.length > 1) {
        time = p[1];
      }
    }

    if (time != null) {
      int i = time.indexOf("-");
      if (i == -1) {
        i = time.indexOf("+");
      }
      if (i == -1) {
        i = time.indexOf("Z");
      }
      if (i > -1) {
        tz = time.substring(i);
        time = time.substring(0, i);
      }

      if (!isTimeOfDay(time)) {
        return null;
      }
      if (time.length() == 2) {
        time = time+":00:00";
        temp = TemporalPrecisionEnum.MINUTE;
      } else if (time.length() == 5) {
        temp = TemporalPrecisionEnum.MINUTE;
        time = time+":00";
      } else if (time.contains(".")) {
        temp = TemporalPrecisionEnum.MILLI;
      } else {
        temp = TemporalPrecisionEnum.SECOND;
      }
    }

    if (date == null) {
      if (tz != null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONTEXT, value);
      } else {
        TimeType tt = new TimeType(time);
        tt.setPrecision(temp);
        return tt.noExtensions();
      }
    } else if (time != null) {
      DateTimeType dt = new DateTimeType(date+"T"+time+(tz == null ? "" : tz));
      dt.setPrecision(temp);
      return dt.noExtensions();
    } else { 
      return new DateType(date).noExtensions();
    }
  }

  /**
   * Whether the time part of a date/time literal (hh, hh:mm, hh:mm:ss or hh:mm:ss.fff) is a time of day: up to
   * 23:59:59.999, or with 60 for the seconds (a leap second). What isn't in one of these forms is left to the caller, as before
   */
  private static boolean isTimeOfDay(String time) {
    String[] parts = time.split(":", -1);
    if (parts.length > 3) {
      return true;
    }
    int[] max = { 23, 59, 60 }; // (60: a leap second, as FHIR allows in time, dateTime and instant)
    for (int i = 0; i < parts.length; i++) {
      String part = parts[i];
      if (i == 2 && part.indexOf('.') >= 0) {
        part = part.substring(0, part.indexOf('.'));
      }
      if (part.length() != 2 || !Character.isDigit(part.charAt(0)) || !Character.isDigit(part.charAt(1))) {
        return true;
      }
      if (Integer.parseInt(part) > max[i]) {
        return false;
      }
    }
    return true;
  }

  static boolean isSystemVariable(String name){
    if (name.equals("sct"))
      return true;
    if (name.equals("loinc"))
      return true;
    if (name.equals("ucum"))
      return true;
    if (name.equals("resource"))
      return true;
    if (name.equals("rootResource"))
      return true;
    if (name.equals("context"))
      return true;
    return false;
  }

  private List<Base> resolveConstant(ExecutionContext context, String s, FHIRPathConstantEvaluationMode mode, ExpressionNode expr) throws PathEngineException {
    if (s.equals("%sct")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://snomed.info/sct").noExtensions()));
    } else if (s.equals("%loinc")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://loinc.org").noExtensions()));
    } else if (s.equals("%ucum")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://unitsofmeasure.org").noExtensions()));
    } else if (s.equals("%resource")) {
      if (context.focusResource == null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANNOT_USE, "%resource", "no focus resource");
      }
      return new ArrayList<Base>(Arrays.asList(context.focusResource));
    } else if (s.equals("%rootResource")) {
      if (context.rootResource == null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANNOT_USE, "%rootResource", "no focus rootResource");
      }
      return new ArrayList<Base>(Arrays.asList(context.rootResource));
    } else if (s.equals("%context")) {
      return new ArrayList<Base>(Arrays.asList(context.context));
    } else if (s.equals("%us-zip")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("[0-9]{5}(-[0-9]{4}){0,1}").noExtensions()));
    } else if (s.startsWith("%`vs-")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://hl7.org/fhir/ValueSet/"+s.substring(5, s.length()-1)+"").noExtensions()));
    } else if (s.startsWith("%`cs-")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://hl7.org/fhir/"+s.substring(5, s.length()-1)+"").noExtensions()));
    } else if (s.startsWith("%`ext-")) {
      return new ArrayList<Base>(Arrays.asList(new StringType("http://hl7.org/fhir/StructureDefinition/"+s.substring(6, s.length()-1)).noExtensions()));
    } else if (hostServices == null) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONSTANT, s);
    } else {
      return hostServices.resolveConstant(this, context.appInfo, context.frame, mode == FHIRPathConstantEvaluationMode.EXPLICIT ? s.substring(1) : s, mode);
    }
  }


  private String processConstantString(String s, FHIRLexer lexer) throws FHIRLexerException {
    StringBuilder b = new StringBuilder();
    int i = 1;
    while (i < s.length()-1) {
      char ch = s.charAt(i);
      if (ch == '\\') {
        i++;
        switch (s.charAt(i)) {
        case 't': 
          b.append('\t');
          break;
        case 'r':
          b.append('\r');
          break;
        case 'n': 
          b.append('\n');
          break;
        case 'f': 
          b.append('\f');
          break;
        case '\'':
          b.append('\'');
          break;
        case '"':
          b.append('"');
          break;
        case '`':
          b.append('`');
          break;
        case '\\': 
          b.append('\\');
          break;
        case '/': 
          b.append('/');
          break;
        case 'u':
          i++;
          String hex = s.substring(i, Math.min(i+4, s.length()-1));
          if (hex.length() != 4 || !hex.chars().allMatch(c -> c < 128 && Character.digit(c, 16) >= 0)) {
            throw lexer.error("Invalid FHIRPath unicode escape \\u"+hex);
          }
          int uc = Integer.parseInt(hex, 16);
          b.append(Character.toString(uc));
          i = i + 3;
          break;
        default:
          throw lexer.error("Unknown FHIRPath character escape \\"+s.charAt(i));
        }
        i++;
      } else {
        b.append(ch);
        i++;
      }
    }
    return b.toString();
  }


  private List<Base> operate(ExecutionContext context, List<Base> left, Operation operation, List<Base> right, ExpressionNode holder) throws FHIRException {
    switch (operation) {
    case Equals: return opEquals(left, right, holder);
    case Equivalent: return opEquivalent(context, left, right, holder);
    case NotEquals: return opNotEquals(context, left, right, holder);
    case NotEquivalent: return opNotEquivalent(context, left, right, holder);
    case LessThan: return opLessThan(context, left, right, holder);
    case Greater: return opGreater(context, left, right, holder);
    case LessOrEqual: return opLessOrEqual(context, left, right, holder);
    case GreaterOrEqual: return opGreaterOrEqual(context, left, right, holder);
    case Union: return opUnion(context, left, right, holder);
    case In: return opIn(context, left, right, holder);
    case MemberOf: return opMemberOf(context, left, right, holder);
    case Contains: return opContains(context, left, right, holder);
    case Or:  return opOr(context, left, right, holder);
    case And:  return opAnd(context, left, right, holder);
    case Xor: return opXor(context, left, right, holder);
    case Implies: return opImplies(context, left, right, holder);
    case Plus: return opPlus(context, left, right, holder);
    case Times: return opTimes(context, left, right, holder);
    case Minus: return opMinus(context, left, right, holder);
    case Concatenate: return opConcatenate(context, left, right, holder);
    case DivideBy: return opDivideBy(context, left, right, holder);
    case Div: return opDiv(context, left, right, holder);
    case Mod: return opMod(context, left, right, holder);
    case Is: return opIs(context, left, right, holder);
    case As: return opAs(context, left, right, holder);
    default: 
      throw new Error("Not Done Yet: "+operation.toCode());
    }
  }

  private List<Base> opAs(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) {
    List<Base> result = new ArrayList<>();
    if (right.size() != 1) {
      return result;
    } else {
      String tn = convertToString(context.frame, right);
      if (resolveTypeName(context.frame, tn) == null) {
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_INVALID_TYPE, tn), I18nConstants.FHIRPATH_INVALID_TYPE);
      }
      if (!context.frame.settings.doNotEnforceAsSingletonRule && left.size() > 1) {
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_AS_COLLECTION, left.size(), expr.toString()), I18nConstants.FHIRPATH_AS_COLLECTION); 
      }
      String rtn = resolveTypeName(context.frame, tn);
      for (Base nextLeft : left) {
        if (isOfResolvedType(nextLeft, rtn, false)) {
          result.add(nextLeft);
        }
      }
    }
    return result;
  }

  // the types the System model has (FHIRPath's own types)
  private static final List<String> SYSTEM_TYPE_NAMES = Arrays.asList("Boolean", "String", "Integer", "Long", "Decimal", "Date",
    "DateTime", "Time", "Quantity", "SimpleTypeInfo", "ClassInfo", "ListTypeInfo", "TupleTypeInfo");

  /**
   * Resolves a type name in is, as or ofType (the operator or the function). A qualified name (System.X, FHIR.x,
   * CDA.x) names its model. An unqualified name is a type of the context's model (FHIR) if there is one, and
   * otherwise a System type: Quantity is FHIR.Quantity, String is System.String. Type names are case sensitive,
   * unless fhirPathTypesCaseInsensitive is set: then a FHIR type name matches whatever its case, so String is
   * FHIR.string (and doesn't fall through to System), and so is FHIR.sTRING
   *
   * Worked out once for each name, as the definitions don't change while the analysis is in use (from #2834)
   *
   * @return the qualified name (System.X, FHIR.x, CDA.x), or null if there's no such type
   */
  private String resolveTypeName(FHIRPathEvaluationFrame frame, String tn) {
    if (tn == null) {
      return null;
    }
    String key = (frame.settings.fhirPathTypesCaseInsensitive ? "i:" : "s:") + tn;
    String res = analysis.resolvedTypeNames.get(key);
    if (res == null) {
      res = resolveTypeNameUncached(frame, tn);
      if (res == null) {
        res = "";
      }
      analysis.resolvedTypeNames.putIfAbsent(key, res);
    }
    return res.isEmpty() ? null : res;
  }

  private String resolveTypeNameUncached(FHIRPathEvaluationFrame frame, String tn) {
    int i = tn.indexOf('.');
    if (i < 0) {
      String f = fhirTypeName(frame, tn);
      if (f != null) {
        return "FHIR." + f;
      }
      return SYSTEM_TYPE_NAMES.contains(tn) ? "System." + tn : null;
    }
    String ns = tn.substring(0, i);
    String n = tn.substring(i + 1);
    if ("System".equals(ns)) {
      return SYSTEM_TYPE_NAMES.contains(n) ? tn : null;
    } else if ("FHIR".equals(ns)) {
      String f = fhirTypeName(frame, n);
      return f == null ? null : "FHIR." + f;
    } else if ("CDA".equals(ns)) {
      return isKnownType(tn) ? tn : null;
    } else {
      return null;
    }
  }

  /** The FHIR type with the name n (whatever its case, if fhirPathTypesCaseInsensitive is set), or null */
  private String fhirTypeName(FHIRPathEvaluationFrame frame, String n) {
    if (Utilities.noString(n) || n.contains(".")) {
      return null;
    }
    try {
      StructureDefinition sd = worker.fetchTypeDefinition(n);
      if (sd != null && n.equals(sd.getType())) {
        return n;
      }
    } catch (Exception e) {
      // not a type
    }
    if (!frame.settings.fhirPathTypesCaseInsensitive) {
      return null;
    }
    return analysis.fhirTypeNamesByLowerCase.get(n.toLowerCase(java.util.Locale.ROOT));
  }

  /**
   * Works out, once for the definitions in the context, the types each type is or specialises (see typeAncestors).
   * Only when the analysis is stored in the context and shared. A type whose definition can't be fetched is left out,
   * and tried again when it's asked about
   */
  private void buildTypeHierarchy(FHIRPathAnalysis a) {
    for (StructureDefinition t : a.specializations) {
      String type = t.getType();
      if (type == null || a.ancestors.containsKey(type)) {
        continue;
      }
      try {
        typeAncestors(a, type, true);
      } catch (Exception e) {
        // left out (see above)
      }
    }
  }

  /**
   * The types a type is or specialises, as is(), as() and ofType() decide it: the type's definition, then up its
   * base definitions. These are the base types, so they're fetched directly: choosing between competing profiles
   * (ProfileUtilities.findProfile) doesn't apply. Worked out once per type, and kept in the analysis
   *
   * @param throughPrimitives whether to go on past a primitive type (is()) or stop at it (as(), ofType())
   * @return null if there's no definition for the type
   */
  private Set<String> typeAncestors(FHIRPathAnalysis a, String type, boolean throughPrimitives) {
    Set<String> known = (throughPrimitives ? a.ancestors : a.ancestorsToPrimitive).get(type);
    if (known != null) {
      return known;
    }
    // not computeIfAbsent: fetching a definition can come back into this engine
    Set<String> all = new HashSet<>();
    Set<String> toPrimitive = new HashSet<>();
    Set<String> seen = new HashSet<>();
    boolean pastPrimitive = false;
    StructureDefinition sd = worker.fetchTypeDefinitionRaw(type);
    while (sd != null && seen.add(sd.getUrl() + "|" + sd.getVersion())) {
      all.add(sd.getType());
      if (!pastPrimitive) {
        toPrimitive.add(sd.getType());
        pastPrimitive = sd.getKind() == StructureDefinitionKind.PRIMITIVETYPE;
      }
      sd = fetchBaseType(sd);
    }
    if (all.isEmpty()) {
      return null;
    }
    a.ancestors.putIfAbsent(type, Collections.unmodifiableSet(all));
    a.ancestorsToPrimitive.putIfAbsent(type, Collections.unmodifiableSet(toPrimitive));
    return (throughPrimitives ? a.ancestors : a.ancestorsToPrimitive).get(type);
  }

  /**
   * The definition a base type's definition specialises, fetched directly (see typeAncestors)
   */
  private StructureDefinition fetchBaseType(StructureDefinition sd) {
    return sd.hasBaseDefinition() ? worker.fetchResourceRaw(StructureDefinition.class, sd.getBaseDefinition(), VersionResolutionRules.defaultRule()) : null;
  }

  /**
   * Whether an item is of a type resolved by resolveTypeName, as ofType() and as decide it: a System type is a
   * System value of that type; a FHIR type is content of that type, or of a type derived from it (not going through
   * primitive types, unless throughPrimitives, as is does)
   */
  private boolean isOfResolvedType(Base b, String rtn, boolean throughPrimitives) {
    if (rtn.startsWith("System.")) {
      return ClassTypeInfo.isSystemValue(b) && b.hasType(rtn.substring(7));
    }
    String tnp;
    if (rtn.startsWith("FHIR.")) {
      tnp = rtn.substring(5);
    } else if (rtn.startsWith("CDA.")) {
      tnp = Utilities.pathURL(Constants.NS_CDA_ROOT, "StructureDefinition", rtn.substring(4));
    } else {
      return false;
    }
    if (ClassTypeInfo.isSystemValue(b)) {
      return false; // a System value isn't of a FHIR type
    }
    if (b.fhirType().equals(tnp)) {
      return true;
    }
    Set<String> known = typeAncestors(analysis, b.fhirType(), throughPrimitives);
    return known != null && known.contains(tnp);
  }

  private boolean isKnownType(String tn) {
    if (!tn.contains(".")) {
      if (Utilities.existsInList(tn, "String", "Boolean", "Integer", "Decimal", "Quantity", "DateTime", "Time", "SimpleTypeInfo", "ClassInfo")) {
        return true;
      }
      try {
        return worker.fetchTypeDefinition(tn) != null;
      } catch (Exception e) {
        return false;
      }
    }
    String[] t = tn.split("\\.");
    if (t.length != 2) {
      return false;
    }
    if ("System".equals(t[0])) {
      return Utilities.existsInList(t[1], "String", "Boolean", "Integer", "Decimal", "Quantity", "DateTime", "Time", "SimpleTypeInfo", "ClassInfo");
    } else if ("FHIR".equals(t[0])) {      
      try {
        return worker.fetchTypeDefinition(t[1]) != null;
      } catch (Exception e) {
        return false;
      }
    } else if ("CDA".equals(t[0])) {      
      try {
        return worker.fetchTypeDefinition(Utilities.pathURL(Constants.NS_CDA_ROOT, "StructureDefinition", t[1])) != null;
      } catch (Exception e) {
        return false;
      }
    } else {
      return false;
    }
  }

  private List<Base> opIs(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    if (left.size() == 0 || right.size() == 0) {
    } else if (left.size() != 1 || right.size() != 1) 
      result.add(new BooleanType(false).noExtensions());
    else {
      String tn = convertToString(context.frame, right);
      String rtn = resolveTypeName(context.frame, tn);
      Base b = left.get(0);
      boolean is;
      if (rtn == null) {
        is = false;
      } else if (rtn.startsWith("System.")) {
        is = ClassTypeInfo.isSystemValue(b) && Utilities.capitalize(b.fhirType()).equals(rtn.substring(7));
      } else {
        is = !ClassTypeInfo.isSystemValue(b) && isOfResolvedType(b, rtn, true);
      }
      result.add(new BooleanType(is).noExtensions());
    }
    return result;
  }


  private void checkCardinalityForComparabilitySame(ExecutionTypeContext context, TypeDetails left, Operation operation, TypeDetails right, ExpressionNode expr) {
    if (left.isList() && !right.isList()) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_LEFT, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_LEFT));
    } else if (!left.isList() && right.isList()) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_RIGHT, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_RIGHT));
    }
  }

  private void checkCardinalityForSingle(ExecutionTypeContext context, TypeDetails left, Operation operation, TypeDetails right, ExpressionNode expr) {
    if (left.isList()) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_LEFT, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_LEFT));
    } 
    if (right.isList()) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_RIGHT, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_OPERATION_RIGHT));
    }
  }
  
  private enum ArithmeticCategory { INTEGER, DECIMAL, STRING, BOOLEAN, DATE, DATETIME, TIME, QUANTITY, OTHER, UNKNOWN }

  /**
   * The type of the result of an arithmetic operator (+ - * / div mod &), from the possible types of its operands:
   * the pairings that can go together, as the operators allow when the expression is run. If none can (and the types
   * of both sides are known), the expression is an error: 1 + 'a', 'a' - 'b', true * 2. An operand of an abstract type,
   * a logical model, or a type that can't be found could be anything, so it's never an error
   */
  private TypeDetails arithmeticTypes(TypeDetails left, Operation operation, TypeDetails right, ExpressionNode expr) {
    TypeDetails result = new TypeDetails(CollectionStatus.SINGLETON);
    if (expr.getKind() == Kind.Unary) {
      // a sign (-x is 0 - x): the type of its operand. Not checked: sort() takes a sign on anything (descending)
      for (String t : right.getTypes()) {
        result.addType(t);
      }
      return result;
    }
    if (left.hasNoTypes() || right.hasNoTypes()) {
      if (operation == Operation.Concatenate) {
        result.addType(TypeDetails.FP_String);
      }
      return result;
    }
    boolean unknown = false;
    boolean dates = true;
    for (String lt : left.getTypes()) {
      ArithmeticCategory lc = arithmeticCategory(lt);
      dates = dates && (lc == ArithmeticCategory.DATE || lc == ArithmeticCategory.DATETIME);
      for (String rt : right.getTypes()) {
        ArithmeticCategory rc = arithmeticCategory(rt);
        if (lc == ArithmeticCategory.UNKNOWN || rc == ArithmeticCategory.UNKNOWN) {
          unknown = true;
        } else {
          String t = arithmeticResultType(operation, lc, rc, lt);
          if (t != null) {
            result.addType(t);
          }
        }
      }
    }
    if (result.hasNoTypes() && !unknown) {
      if (dates && operation == Operation.Plus) {
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_ARITHMETIC_PLUS, right.getType(), left.getType()), I18nConstants.FHIRPATH_ARITHMETIC_PLUS, expr.getOpStart(), expr.toString());
      } else if (dates && operation == Operation.Minus) {
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_ARITHMETIC_MINUS, right.getType(), left.getType()), I18nConstants.FHIRPATH_ARITHMETIC_MINUS, expr.getOpStart(), expr.toString());
      } else {
        throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_OP_INCOMPATIBLE, operation.toCode(), left.describe(), right.describe()), I18nConstants.FHIRPATH_OP_INCOMPATIBLE, expr.getOpStart(), expr.toString());
      }
    }
    if (operation == Operation.Concatenate) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    }
    return result;
  }

  /** the result of an operator on a pair of operand categories (the type of the left side, for date arithmetic), or null if they can't go together */
  private String arithmeticResultType(Operation operation, ArithmeticCategory l, ArithmeticCategory r, String leftType) {
    boolean ln = l == ArithmeticCategory.INTEGER || l == ArithmeticCategory.DECIMAL;
    boolean rn = r == ArithmeticCategory.INTEGER || r == ArithmeticCategory.DECIMAL;
    boolean ints = l == ArithmeticCategory.INTEGER && r == ArithmeticCategory.INTEGER;
    // a Quantity with a Quantity or a number (which is a Quantity with a unit of '1')
    boolean qty = (l == ArithmeticCategory.QUANTITY || ln) && (r == ArithmeticCategory.QUANTITY || rn) && (l == ArithmeticCategory.QUANTITY || r == ArithmeticCategory.QUANTITY);
    boolean dateArithmetic = (l == ArithmeticCategory.DATE || l == ArithmeticCategory.DATETIME || l == ArithmeticCategory.TIME) && r == ArithmeticCategory.QUANTITY;
    switch (operation) {
    case Plus:
      if (l == ArithmeticCategory.STRING && r == ArithmeticCategory.STRING) {
        return TypeDetails.FP_String;
      }
      return ints ? TypeDetails.FP_Integer : ln && rn ? TypeDetails.FP_Decimal : qty ? TypeDetails.FP_Quantity : dateArithmetic ? leftType : null;
    case Minus:
      return ints ? TypeDetails.FP_Integer : ln && rn ? TypeDetails.FP_Decimal : qty ? TypeDetails.FP_Quantity : dateArithmetic ? leftType : null;
    case Times:
      return ints ? TypeDetails.FP_Integer : ln && rn ? TypeDetails.FP_Decimal : qty ? TypeDetails.FP_Quantity : null;
    case DivideBy:
      return ln && rn ? TypeDetails.FP_Decimal : qty ? TypeDetails.FP_Quantity : null;
    case Div:
    case Mod:
      return ints ? TypeDetails.FP_Integer : ln && rn ? TypeDetails.FP_Decimal : null;
    case Concatenate:
      return l == ArithmeticCategory.STRING && r == ArithmeticCategory.STRING ? TypeDetails.FP_String : null;
    default:
      return null;
    }
  }

  /** what an operand type is, for arithmetic */
  private ArithmeticCategory arithmeticCategory(String type) {
    if (type.startsWith(TypeDetails.FP_NS)) {
      String sn = type.substring(TypeDetails.FP_NS.length());
      // (System.Integer, or Integer in R4B)
      switch (sn.startsWith("System.") ? sn.substring(7) : sn) {
      case "Integer": return ArithmeticCategory.INTEGER;
      case "Decimal": return ArithmeticCategory.DECIMAL;
      case "String": return ArithmeticCategory.STRING;
      case "Boolean": return ArithmeticCategory.BOOLEAN;
      case "Date": return ArithmeticCategory.DATE;
      case "DateTime": return ArithmeticCategory.DATETIME;
      case "Time": return ArithmeticCategory.TIME;
      case "Quantity": return ArithmeticCategory.QUANTITY;
      case "Long": return ArithmeticCategory.UNKNOWN;
      default: return ArithmeticCategory.OTHER;
      }
    }
    if (type.contains("#")) {
      return ArithmeticCategory.OTHER; // an element defined in a type or a resource
    }
    StructureDefinition sd;
    try {
      sd = Utilities.isAbsoluteUrl(type) ? worker.fetchResource(StructureDefinition.class, type) : worker.fetchTypeDefinition(type);
    } catch (Exception e) {
      sd = null;
    }
    if (sd == null || sd.getKind() == StructureDefinitionKind.LOGICAL || sd.getAbstract() || !sd.hasType()) {
      return ArithmeticCategory.UNKNOWN;
    }
    String n = sd.getType();
    if (Utilities.existsInList(n, "integer", "positiveInt", "unsignedInt")) {
      return ArithmeticCategory.INTEGER;
    } else if ("decimal".equals(n)) {
      return ArithmeticCategory.DECIMAL;
    } else if (Utilities.existsInList(n, "string", "uri", "code", "oid", "id", "uuid", "sid", "markdown", "base64Binary", "canonical", "url", "xhtml")) {
      return ArithmeticCategory.STRING;
    } else if ("boolean".equals(n)) {
      return ArithmeticCategory.BOOLEAN;
    } else if ("date".equals(n)) {
      return ArithmeticCategory.DATE;
    } else if (Utilities.existsInList(n, "dateTime", "instant")) {
      return ArithmeticCategory.DATETIME;
    } else if ("time".equals(n)) {
      return ArithmeticCategory.TIME;
    } else if (Utilities.existsInList(n, "Quantity", "Age", "Duration", "Distance", "Count", "SimpleQuantity", "MoneyQuantity")) {
      return ArithmeticCategory.QUANTITY;
    } else if ("integer64".equals(n)) {
      return ArithmeticCategory.UNKNOWN;
    } else {
      return ArithmeticCategory.OTHER;
    }
  }

  private TypeDetails operateTypes(ExecutionTypeContext context, TypeDetails left, Operation operation, TypeDetails right, ExpressionNode expr) {
    switch (operation) {
    case Equals: 
      checkCardinalityForComparabilitySame(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Equivalent: 
      checkCardinalityForComparabilitySame(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case NotEquals: 
      checkCardinalityForComparabilitySame(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case NotEquivalent: 
      checkCardinalityForComparabilitySame(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case LessThan: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Greater: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case LessOrEqual: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case GreaterOrEqual: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Is: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case As: 
      checkCardinalityForSingle(context, left, operation, right, expr);
      TypeDetails td = new TypeDetails(CollectionStatus.SINGLETON, right.getTypes());
      if (td.typesHaveTargets()) {
        td.addTargets(left.getTargets());
      }
      return td;
    case Union: return left.union(right);
    case Or: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case And: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Xor: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Implies : return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Times:
    case DivideBy:
    case Concatenate:
    case Plus:
    case Minus:
    case Div:
    case Mod:
      checkCardinalityForSingle(context, left, operation, right, expr);
      return arithmeticTypes(left, operation, right, expr);
    case In: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case MemberOf: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Contains: return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    default: 
      return null;
    }
  }


  private List<Base> opEquals(List<Base> left, List<Base> right, ExpressionNode expr) {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }

    if (left.size() != right.size()) {
      return makeBoolean(false);
    }

    boolean res = true;
    boolean nil = false;
    for (int i = 0; i < left.size(); i++) {
      Boolean eq = doEquals(left.get(i), right.get(i));
      if (eq == null) {
        nil = true;
      } else if (eq == false) { 
        res = false;
        break;
      }
    }
    if (!res) {
      return makeBoolean(res);
    } else if (nil) {
      return new ArrayList<Base>();
    } else {
      return makeBoolean(res);
    }
  }

  private List<Base> opNotEquals(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) {
    if (!context.frame.settings.legacyMode && (left.size() == 0 || right.size() == 0)) {
      return new ArrayList<Base>();
    }

    if (left.size() != right.size()) {
      return makeBoolean(true);
    }

    // A != B is (A = B).not(): the collections are not equal as soon as one pair of items is not equal
    boolean different = false;
    boolean nil = false;
    for (int i = 0; i < left.size(); i++) {
      Boolean eq = doEquals(left.get(i), right.get(i));
      if (eq == null) {
        nil = true;
      } else if (eq == false) { 
        different = true;
        break;
      }
    }
    if (different) {
      return makeBoolean(true);
    } else if (nil) {
      return new ArrayList<Base>();
    } else {
      return makeBoolean(false);
    }
  }

  private String removeTrailingZeros(String s) {
    if (Utilities.noString(s))
      return "";
    // only zeros after the decimal point can go: 1.50 is 1.5 and 1.0 is 1, but 100 is not 1.
    // Leave exponent forms alone
    if (s.indexOf('.') < 0 || s.indexOf('e') >= 0 || s.indexOf('E') >= 0)
      return s;
    int i = s.length()-1;
    while (i >= 0 && s.charAt(i) == '0')
      i--;
    if (i >= 0 && s.charAt(i) == '.')
      i--;
    return s.substring(0, i+1);
  }

  private boolean decEqual(String left, String right) {
    // compared as numbers: 1.0 = 1, -0.0 = 0. A huge exponent is compared as text, as it was before
    if (left != null && right != null && isNormalSizeDecimal(left) && isNormalSizeDecimal(right)) {
      try {
        return new BigDecimal(left).compareTo(new BigDecimal(right)) == 0;
      } catch (NumberFormatException e) {
        // not both numbers: compare as text
      }
    }
    left = removeTrailingZeros(left);
    right = removeTrailingZeros(right);
    return left.equals(right);
  }

  private Boolean datesEqual(BaseDateTimeType left, BaseDateTimeType right) {
    return left.equalsUsingFhirPathRules(right);
  }

  /**
   * The value as a Quantity, for = and ~ with the other value: a Quantity is one, and when the other value is a
   * Quantity, a number converts implicitly to a Quantity with the unit '1' (so 1 = 1 '1', and 1 is not 1 'mg')
   */
  private Quantity quantityForEquality(Base value, Base other) {
    Quantity q = makeQuantity(value);
    if (q != null) {
      return q;
    }
    if (makeQuantity(other) != null && value.isPrimitive() && value.hasType("integer", "positiveInt", "unsignedInt", "integer64", "decimal")
        && value.primitiveValue() != null && isNormalSizeDecimal(value.primitiveValue())) {
      try {
        return new Quantity().setValue(new BigDecimal(value.primitiveValue())).setSystem("http://unitsofmeasure.org").setCode("1").setUnit("1");
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return null;
  }

  private Boolean doEquals(Base left, Base right) {
    var lq = quantityForEquality(left, right);
    var rq = quantityForEquality(right, left);
    if (lq instanceof Quantity && rq instanceof Quantity) {
      return qtyEqual(lq, rq);
    } else if ((left.isPrimitive() || left.hasPrimitiveValue()) != (right.isPrimitive() || right.hasPrimitiveValue())) {
      // a primitive and a complex value are different types, so they are not equal: = is false and
      // != is true. A logical model type with a value (e.g. CDA ST) counts as primitive here
      return false;
    } else if (left.isPrimitive() && right.isPrimitive() && !equalityFamily(left).equals(equalityFamily(right))) {
      // values are only equal if they are of the same type, or one converts implicitly to the type of the other
      // (Integer to Decimal, Date to DateTime). A String converts to nothing implicitly: 1 = '1' is false
      return false;
    } else if (left.hasType("date", "dateTime", "instant", "time") && right.hasType("date", "dateTime", "instant", "time")
        && (left.primitiveValue() == null || right.primitiveValue() == null)) {
      // a date or time with no value (an extension in its place, say): nothing to compare, as for < and >
      return null;
    } else if (left.hasType("time") && right.hasType("time")) {
      // by hour, minute and second, as < and > compare them: 10:30:00 is 10:30:00.0. Different precisions
      // (10:30 and 10:30:00) can't be compared: empty
      Integer i = compareTimeElements(left, right, false);
      return i == null ? null : i == 0;
    } else if (left.hasType("date", "dateTime", "instant") && right.hasType("date", "dateTime", "instant")) { 
      // a dateTime is used as it is: its string can have minute precision, which the parser rejects
      var leftDate = left instanceof DateTimeType ? (DateTimeType) left : new DateTimeType(left.primitiveValue());
      var rightDate = right instanceof DateTimeType ? (DateTimeType) right : new DateTimeType(right.primitiveValue());
      return datesEqual(leftDate, rightDate);
    } else if (left.hasType("decimal") || right.hasType("decimal")) { 
      return decEqual(left.primitiveValue(), right.primitiveValue());
    } else if (left.isPrimitive() && right.isPrimitive()) {
      return Base.equals(left.primitiveValue(), right.primitiveValue());
    } else {
      return Base.compareDeep(left, right, false);
    }
  }

  private boolean doEquivalent(Base left, Base right) throws PathEngineException {
    var lq = quantityForEquality(left, right);
    var rq = quantityForEquality(right, left);
    if (lq instanceof Quantity && rq instanceof Quantity) {
      return qtyEquivalent(lq, rq);
    }
    if (left.hasType("integer") && right.hasType("integer")) {
      return doEquals(left, right);
    }
    if (left.hasType("boolean") && right.hasType("boolean")) {
      return doEquals(left, right);
    }
    if (left.hasType("integer", "decimal", "unsignedInt", "positiveInt") && right.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      return Utilities.equivalentNumber(left.primitiveValue(), right.primitiveValue());
    }
    if (left.hasType("time") && right.hasType("time")) {
      // times that differ in precision are not equivalent
      Integer i = left.primitiveValue() == null || right.primitiveValue() == null ? null : compareTimeElements(left, right, true);
      return i != null && i == 0;
    }
    if (left.hasType("date", "dateTime", "time", "instant") && right.hasType("date", "dateTime", "time", "instant")) {
      Integer i = compareDateTimeElements(left, right, true);
      if (i == null) {
        i = 0;
      }
      return i == 0;
    }
    if (left.hasType(FHIR_TYPES_STRING) && right.hasType(FHIR_TYPES_STRING)) {
      return Utilities.equivalent(convertToString(left), convertToString(right));
    }
    if (left.isPrimitive() && right.isPrimitive()) {
      // (as for equality: values of types that don't convert to one another are not equivalent)
      return equalityFamily(left).equals(equalityFamily(right)) && Utilities.equivalent(left.primitiveValue(), right.primitiveValue());
    }
    if (!left.isPrimitive() && !right.isPrimitive()) {
      MergedList<Property> props = new MergedList<Property>(left.getChildren(), right.getChildren(), new Property.PropertyMatcher());
      for (MergeNode<Property> t : props) {
        if (t.hasLeft() && t.hasRight()) {
          if (t.getLeft().hasValues() && t.getRight().hasValues()) {
            MergedList<Base> values = new MergedList<Base>(t.getLeft().getValues(), t.getRight().getValues());
            for (MergeNode<Base> v : values) {
              if (v.hasLeft() && v.hasRight()) {
                if (!doEquivalent(v.getLeft(), v.getRight())) {
                  return false;
                }
              } else if (v.hasLeft() || v.hasRight()) {
                return false;
              }            
            }
          } else if (t.getLeft().hasValues() || t.getRight().hasValues()) {
            return false;
          }
        } else {
          return false;
        }
      }
      return true;
    } else {
      return false;
    }      
  }

  private Boolean qtyEqual(Quantity left, Quantity right) {
    if (!left.hasValue() && !right.hasValue()) {
      return true;
    }
    if (!left.hasValue() || !right.hasValue()) {
      return null;
    }
    if (worker.getUcumService() != null) {
      Pair dl = qtyToCanonicalPair(left);
      Pair dr = qtyToCanonicalPair(right);
      if (dl != null && dr != null) {
        if (dl.getCode().equals(dr.getCode())) {
          return doEquals(new DecimalType(dl.getValue().asDecimal()), new DecimalType(dr.getValue().asDecimal()));          
        } else {
          return false;
        }
      }
    }
    if (left.hasCode() || right.hasCode()) {
      if (!(left.hasCode() && right.hasCode()) || !left.getCode().equals(right.getCode())) {
        return null;
      }
    } else if (left.hasUnit() || right.hasUnit()) {
      if (!(left.hasUnit() && right.hasUnit()) || !calendarUnit(left.getUnit()).equals(calendarUnit(right.getUnit()))) { // (1 year is 1 years)
        return null;
      }
    }
    return doEquals(new DecimalType(left.getValue()), new DecimalType(right.getValue()));
  }

  private Pair qtyToCanonicalPair(Quantity q) {
    // a Quantity with no code has no UCUM unit (its unit is only display text): it isn't the unit '1'
    if (!"http://unitsofmeasure.org".equals(q.getSystem()) || q.getCode() == null || !isNormalSizeDecimal(q.getValue())) {
      return null;
    }
    try {
      Pair p = new Pair(new Decimal(q.getValue().toPlainString()), q.getCode());
      Pair c = worker.getUcumService().getCanonicalForm(p);
      return c;
    } catch (UcumException e) {
      return null;
    }
  }

  private Base pairToQty(Pair p) {
    return new Quantity().setValue(new BigDecimal(p.getValue().toString())).setSystem("http://unitsofmeasure.org").setCode(Utilities.noString(p.getCode()) ? "1" : p.getCode()).setUnit(Utilities.noString(p.getCode()) ? "1" : p.getCode()).noExtensions();
  }


  private Pair qtyToPair(Quantity q) {
    if (!"http://unitsofmeasure.org".equals(q.getSystem())) {
      return null;
    }
    try {
      return new Pair(new Decimal(q.getValue().toPlainString()), q.getCode());
    } catch (UcumException e) {
      return null;
    }
  }


  private Boolean qtyEquivalent(Quantity left, Quantity right) throws PathEngineException {
    if (!left.hasValue() && !right.hasValue()) {
      return true;
    }
    if (!left.hasValue() || !right.hasValue()) {
      return false;
    }
    // for equivalence, the calendar durations year and month match the UCUM units 'a' and 'mo'
    left = calendarDurationAsUcum(left);
    right = calendarDurationAsUcum(right);
    if (worker.getUcumService() != null) {
      Pair dl = qtyToCanonicalPair(left);
      Pair dr = qtyToCanonicalPair(right);
      if (dl != null && dr != null) {
        if (dl.getCode().equals(dr.getCode())) {
          return doEquivalent(new DecimalType(dl.getValue().asDecimal()), new DecimalType(dr.getValue().asDecimal()));          
        } else {
          return false;
        }
      }
    }
    if (left.hasCode() || right.hasCode()) {
      if (!(left.hasCode() && right.hasCode()) || !left.getCode().equals(right.getCode())) {
        return false;
      }
    } else if (left.hasUnit() || right.hasUnit()) {
      if (!(left.hasUnit() && right.hasUnit()) || !calendarUnit(left.getUnit()).equals(calendarUnit(right.getUnit()))) { // (1 year is 1 years)
        return false;
      }
    }
    return doEquivalent(new DecimalType(left.getValue()), new DecimalType(right.getValue()));
  }

  private Quantity calendarDurationAsUcum(Quantity q) {
    if (q.hasCode() || !q.hasUnit() || (q.hasSystem() && !"http://unitsofmeasure.org".equals(q.getSystem()))) {
      return q;
    }
    if (Utilities.existsInList(q.getUnit(), "year", "years")) {
      return new Quantity().setValue(q.getValue()).setUnit(q.getUnit()).setSystem("http://unitsofmeasure.org").setCode("a");
    }
    if (Utilities.existsInList(q.getUnit(), "month", "months")) {
      return new Quantity().setValue(q.getValue()).setUnit(q.getUnit()).setSystem("http://unitsofmeasure.org").setCode("mo");
    }
    return q;
  }



  private List<Base> opEquivalent(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() != right.size()) {
      return makeBoolean(false);
    }

    boolean res = true;
    for (int i = 0; i < left.size(); i++) {
      checkLimits(context, expr, null, right.size());
      boolean found = false;
      for (int j = 0; j < right.size(); j++) {
        if (doEquivalent(left.get(i), right.get(j))) {
          found = true;
          break;
        }
      }
      if (!found) {
        res = false;
        break;
      }
    }
    return makeBoolean(res);
  }

  private List<Base> opNotEquivalent(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() != right.size()) {
      return makeBoolean(true);
    }

    boolean res = true;
    for (int i = 0; i < left.size(); i++) {
      checkLimits(context, expr, null, right.size());
      boolean found = false;
      for (int j = 0; j < right.size(); j++) {
        if (doEquivalent(left.get(i), right.get(j))) {
          found = true;
          break;
        }
      }
      if (!found) {
        res = false;
        break;
      }
    }
    return makeBoolean(!res);
  }

  private final static String[] FHIR_TYPES_STRING = new String[] {"string", "uri", "code", "oid", "id", "uuid", "sid", "markdown", "base64Binary", "canonical", "url", "xhtml"};

  // null when the quantities can't be compared: different dimensions, or different units that can't be converted
  private Integer compareQuantities(Base left, Base right) {
    Quantity lq = makeQuantity(left);
    Quantity rq = makeQuantity(right);
    if (lq == null || rq == null || !lq.hasValue() || !rq.hasValue()) {
      return null;
    }
    if (sameUnit(lq, rq)) {
      return lq.getValue().compareTo(rq.getValue());
    }
    // only values of a normal size are converted to canonical units
    if (worker.getUcumService() != null && isNormalSizeDecimal(lq.getValue()) && isNormalSizeDecimal(rq.getValue())) {
      Pair dl = qtyToCanonicalPair(lq);
      Pair dr = qtyToCanonicalPair(rq);
      if (dl != null && dr != null && dl.getCode().equals(dr.getCode())) {
        return dl.getValue().comparesTo(dr.getValue());
      }
    }
    return null;
  }

  // A decimal with this many digits, or an exponent this large (either way), is never written out in full or handed to
  // the UCUM library (which works on plain digits): 1e999999999 is a billion digits long. Arithmetic, rounding and
  // boundaries on such a value give empty, quantities holding one are not converted to canonical units, and toString()
  // keeps the exponent
  private static final int MAX_DECIMAL_SIZE = 1000;

  /** a precision argument: one that isn't a number an int can hold is -1, which is out of range */
  private static int precisionValue(String s) {
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /**
   * Whether a decimal is small enough to be written out in full, or handed to UCUM: one with a great many digits, or a
   * very large exponent (1e2000000000), is not
   */
  public static boolean isNormalSizeDecimal(BigDecimal value) {
    return value == null || (value.precision() < MAX_DECIMAL_SIZE && Math.abs((long) value.scale()) < MAX_DECIMAL_SIZE);
  }

  private boolean isNormalSizeDecimal(Base value) {
    return isNormalSizeDecimal(value.primitiveValue());
  }

  private boolean isNormalSizeDecimal(String s) {
    if (s == null) {
      return true;
    }
    if (s.length() > MAX_DECIMAL_SIZE + 20) {
      return false; // too long to be a normal size decimal - and too long to parse quickly (it's quadratic)
    }
    try {
      return isNormalSizeDecimal(new BigDecimal(s));
    } catch (NumberFormatException e) {
      return true; // not a decimal: whatever handles it reports the problem
    }
  }

  private String decimalToString(BigDecimal value) {
    return isNormalSizeDecimal(value) ? value.toPlainString() : value.toString();
  }

  private static boolean isQuantityValue(Base b) {
    return b instanceof Quantity || b.hasType("Quantity", "Age", "Duration", "Distance", "Count", "SimpleQuantity", "MoneyQuantity");
  }

  /**
   * + or - with a Quantity on one side, and a Quantity or a plain number on the other. A number is a Quantity with a
   * unit of '1' (which is how a sign works on a Quantity too: -x is 0 - x)
   */
  private static boolean isQuantityArithmetic(Base l, Base r) {
    return (isQuantityValue(l) || isQuantityValue(r)) && (isQuantityValue(l) || l.hasType("integer", "decimal"))
      && (isQuantityValue(r) || r.hasType("integer", "decimal"));
  }

  /** a Quantity, or a number as a Quantity with a unit of '1' (null for a number too big to work with) */
  private Quantity asArithmeticQuantity(Base b) {
    if (isQuantityValue(b)) {
      return makeQuantity(b);
    }
    if (!isNormalSizeDecimal(b)) {
      return null;
    }
    return new Quantity().setValue(new BigDecimal(b.primitiveValue())).setSystem("http://unitsofmeasure.org").setCode("1");
  }

  /** a unit of '1', or none at all: in + and -, that many of the other side's unit (see addQuantities) */
  private static boolean isPlastic(Quantity q) {
    return (!q.hasCode() && !q.hasUnit()) || ("1".equals(q.getCode()) && (!q.hasSystem() || "http://unitsofmeasure.org".equals(q.getSystem())));
  }

  /** a UCUM unit with no dimension: '%', '10*3', an annotation ('{tablets}') */
  private boolean hasNoDimension(Quantity q) {
    if (worker.getUcumService() == null || !q.hasCode() || !"http://unitsofmeasure.org".equals(q.getSystem())) {
      return false;
    }
    try {
      String units = worker.getUcumService().getCanonicalUnits(q.getCode());
      return Utilities.noString(units) || "1".equals(units); // (the library gives "" for no dimension)
    } catch (UcumException e) {
      return false;
    }
  }

  /**
   * The unit of a System.Quantity: the UCUM code ('mg', and 'd' for days), or the unit it has (a calendar year or month)
   * (Addition and subtraction of two Quantities written with the same calendar keyword, and scaling one, keep the
   * keyword: see calendarKeyword)
   */
  private static String systemUnit(Quantity q) {
    if (q.hasCode() && (!q.hasSystem() || "http://unitsofmeasure.org".equals(q.getSystem()))) {
      return q.getCode();
    }
    return q.getUnit();
  }

  /** a new System.Quantity: the value, in the unit of the template */
  private static Quantity systemQuantity(BigDecimal value, Quantity unitOf) {
    Quantity q = new Quantity().setValue(value).setUnit(systemUnit(unitOf)).setSystem(unitOf.getSystem()).setCode(unitOf.getCode());
    q.noExtensions();
    return q;
  }

  /**
   * The calendar duration keyword the Quantity was written with, plural (3 days, 1 year: 'days', 'years'), or null. For
   * week and less, the keyword is the UCUM unit (1 day = 1 'd'); only how it's written differs. When there's a code,
   * the code decides: the unit is only the keyword if the code is the keyword's own UCUM unit (a resource's
   * {2, 'years', UCUM 'a'} is 2 'a', not 2 calendar years)
   */
  private static String calendarKeyword(Quantity q) {
    if (!q.hasUnit() || !Utilities.existsInList(q.getUnit(), "year", "years", "month", "months", "week", "weeks", "day", "days", "hour", "hours", "minute", "minutes", "second", "seconds", "millisecond", "milliseconds")) {
      return null;
    }
    String keyword = q.getUnit().endsWith("s") ? q.getUnit() : q.getUnit() + "s";
    if (q.hasCode()) {
      if (q.hasSystem() && !"http://unitsofmeasure.org".equals(q.getSystem())) {
        return null;
      }
      String ucum;
      switch (keyword) {
      case "weeks": ucum = "wk"; break;
      case "days": ucum = "d"; break;
      case "hours": ucum = "h"; break;
      case "minutes": ucum = "min"; break;
      case "seconds": ucum = "s"; break;
      case "milliseconds": ucum = "ms"; break;
      default: ucum = null; // year and month: the calendar ones have no code (UCUM 'a' and 'mo' aren't them)
      }
      if (!q.getCode().equals(ucum)) {
        return null;
      }
    }
    return keyword;
  }

  /** "year" or "month" for a calendar year or month (which isn't a UCUM unit), or null */
  private static String calendarYearOrMonth(Quantity q) {
    if (q.hasCode() || !q.hasUnit()) {
      return null;
    }
    if (Utilities.existsInList(q.getUnit(), "year", "years")) {
      return "year";
    }
    if (Utilities.existsInList(q.getUnit(), "month", "months")) {
      return "month";
    }
    return null;
  }

  /**
   * left + right, or left - right (subtract). FHIRPath 6.6: the dimensions have to be the same, not the units, and the
   * result is in the more granular unit of the two (3 'm' + 3 'cm' is 303 'cm'). The calendar durations from week to
   * millisecond are the UCUM units; year and month only go with each other (a calendar year is 12 calendar months),
   * not with the UCUM 'a' and 'mo', or with the definite durations. Quantities with different dimensions, or a unit that
   * isn't valid, give null (empty). A plain number, or a unit of '1', is plastic (see above). The result is a
   * System.Quantity
   */
  private Quantity addQuantities(Quantity left, Quantity right, boolean subtract) {
    if (!left.hasValue() || !right.hasValue() || !isNormalSizeDecimal(left.getValue()) || !isNormalSizeDecimal(right.getValue())) {
      return null;
    }
    BigDecimal rv = subtract ? right.getValue().negate() : right.getValue();
    // a plain number, or a unit of '1', is plastic: it's that many of the other side's unit (1 'mg' + 1 is 2 'mg'),
    // unless the other side has no dimension either, when it's UCUM, and 1 is 100% (5 '%' + 1 is 105 '%')
    if (isPlastic(left)) {
      left = new Quantity().setValue(left.getValue()).setSystem("http://unitsofmeasure.org").setCode("1");
    }
    if (isPlastic(right)) {
      right = new Quantity().setValue(right.getValue()).setSystem("http://unitsofmeasure.org").setCode("1");
    }
    if (isPlastic(left) != isPlastic(right) && !hasNoDimension(isPlastic(left) ? right : left)) {
      return systemQuantity(left.getValue().add(rv), isPlastic(left) ? right : left);
    }
    if (sameUnit(left, right)) {
      // both written with the same calendar keyword (4 days + 1 day): the result keeps it, plural (5 days). Otherwise
      // (4 days + 1 'd'), the UCUM unit
      String lk = calendarKeyword(left);
      Quantity res = systemQuantity(left.getValue().add(rv), left);
      if (lk != null && lk.equals(calendarKeyword(right))) {
        res.setUnit(lk);
      }
      return res;
    }
    String lc = calendarYearOrMonth(left);
    String rc = calendarYearOrMonth(right);
    if (lc != null || rc != null) {
      if (lc == null || rc == null) {
        return null;
      }
      // one is years, the other months (the same unit was done above): in months
      return "month".equals(lc)
        ? systemQuantity(left.getValue().add(rv.multiply(BigDecimal.valueOf(12))), left)
        : systemQuantity(left.getValue().multiply(BigDecimal.valueOf(12)).add(rv), right);
    }
    if (worker.getUcumService() == null || !left.hasCode() || !right.hasCode()
        || !"http://unitsofmeasure.org".equals(left.getSystem()) || !"http://unitsofmeasure.org".equals(right.getSystem())) {
      return null;
    }
    try {
      Pair lu = worker.getUcumService().getCanonicalForm(new Pair(new Decimal(1), left.getCode()));
      Pair ru = worker.getUcumService().getCanonicalForm(new Pair(new Decimal(1), right.getCode()));
      if (lu == null || ru == null || !lu.getCode().equals(ru.getCode())) {
        return null; // different dimensions
      }
      int c = lu.getValue().comparesTo(ru.getValue());
      if (c == 0) {
        // the same size ('{tablets}' and '1'): nothing to convert. In the unit that isn't '1', if one isn't
        return systemQuantity(left.getValue().add(rv), isPlastic(left) ? right : left);
      }
      // the more granular unit is the one with the smaller canonical value (1 cm is less than 1 m)
      if (c < 0) {
        BigDecimal r = tidyConversion(new BigDecimal(worker.getUcumService().convert(new Decimal(rv.toPlainString()), right.getCode(), left.getCode()).asDecimal()));
        return systemQuantity(left.getValue().add(r), left);
      } else {
        BigDecimal l = tidyConversion(new BigDecimal(worker.getUcumService().convert(new Decimal(left.getValue().toPlainString()), left.getCode(), right.getCode()).asDecimal()));
        return systemQuantity(l.add(rv), right);
      }
    } catch (UcumException | NumberFormatException e) {
      return null; // a unit that isn't valid
    }
  }

  /**
   * a converted value without the trailing zeros the conversion adds (1 'wk' is 7 'd', not 7.0 'd'; 0.25 '1' is 25 '%',
   * not 25.00 '%')
   */
  private static BigDecimal tidyConversion(BigDecimal value) {
    BigDecimal t = value.stripTrailingZeros();
    return t.scale() < 0 ? t.setScale(0) : t;
  }

  /**
   * q * n or q / n (a Quantity and a plain number, or a unit of '1'): the value is scaled, in the Quantity's own unit
   * (2 * 3 'mg' is 6 'mg', not 0.006 'g'). Null (empty) for a divisor of 0
   */
  private Quantity scaleQuantity(Quantity q, BigDecimal by, boolean divide) {
    try {
      Decimal v = new Decimal(q.getValue().toPlainString());
      Decimal b = new Decimal(by.toPlainString());
      if (divide && b.isZero()) {
        return null;
      }
      Quantity res = systemQuantity(new BigDecimal((divide ? v.divide(b) : v.multiply(b)).asDecimal()), q);
      if (calendarKeyword(q) != null) {
        res.setUnit(calendarKeyword(q)); // in its own unit: 2 * 3 days is 6 days
      }
      return res;
    } catch (UcumException | NumberFormatException e) {
      return null;
    }
  }

  private boolean sameUnit(Quantity left, Quantity right) {
    // with a code on either side, the codes decide: a unit with no code (a resource Quantity's display text, 'mg') is
    // not the UCUM unit 'mg' - as for equality. Units are only compared when neither has a code (tablets and tablets,
    // or the calendar year and month)
    if (left.hasCode() || right.hasCode()) {
      return left.hasCode() && right.hasCode() && left.getCode().equals(right.getCode());
    }
    String lu = calendarUnit(left.getUnit());
    String ru = calendarUnit(right.getUnit());
    return lu == null ? ru == null : lu.equals(ru);
  }

  /**
   * Whether the value converts to a FHIRPath Quantity: a number does, and a Quantity (FHIR or System) does if its
   * unit is a UCUM code, or it has no code and its unit is a calendar duration keyword. A FHIR Quantity with a unit
   * that is only text, with no unit at all, or with a code from another system, does not
   */
  private boolean isFHIRPathQuantity(Base b) {
    if (!isQuantityValue(b)) {
      return true;
    }
    Quantity q = makeQuantity(b);
    if (q == null) {
      return false;
    }
    if (q.hasCode()) {
      return !q.hasSystem() || "http://unitsofmeasure.org".equals(q.getSystem());
    }
    if (!q.hasUnit()) {
      return true; // no unit and no code: it counts as '1' (see isPlastic)
    }
    return q.hasUnit() && Utilities.existsInList(q.getUnit(), "year", "years", "month", "months", "week", "weeks", "day", "days", "hour", "hours",
      "minute", "minutes", "second", "seconds", "millisecond", "milliseconds");
  }

  private String calendarUnit(String unit) {
    if (Utilities.existsInList(unit, "years", "months", "weeks", "days", "hours", "minutes", "seconds", "milliseconds")) {
      return unit.substring(0, unit.length() - 1);
    }
    return unit;
  }

  private List<Base> opLessThan(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    if (left.size() == 0 || right.size() == 0) 
      return new ArrayList<Base>();
    if (hasNoPrimitiveValue(left) || hasNoPrimitiveValue(right)) {
      return makeNull();
    }

    if (left.size() == 1 && right.size() == 1 && left.get(0).isPrimitive() && right.get(0).isPrimitive()) {
      Base l = left.get(0);
      Base r = right.get(0);
      if (l.hasType(FHIR_TYPES_STRING) && r.hasType(FHIR_TYPES_STRING)) { 
        return makeBoolean(l.primitiveValue().compareTo(r.primitiveValue()) < 0);
      } else if (l.hasType("integer", "decimal", "unsignedInt", "positiveInt") && r.hasType("integer", "decimal", "unsignedInt", "positiveInt")) { 
        return makeBoolean(Double.valueOf(l.primitiveValue()) < Double.valueOf(r.primitiveValue()));
      } else if ((l.hasType("date", "dateTime", "instant")) && (r.hasType("date", "dateTime", "instant"))) {
        Integer i = compareDateTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i < 0);
        }
      } else if ((l.hasType("time")) && (r.hasType("time"))) { 
        Integer i = compareTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i < 0);
        }
      } else {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANT_COMPARE, l.fhirType(), r.fhirType());
      }
    } else if (left.size() == 1 && right.size() == 1 && left.get(0).fhirType().equals("Quantity") && right.get(0).fhirType().equals("Quantity") ) {
      Integer c = compareQuantities(left.get(0), right.get(0));
      return c == null ? makeNull() : makeBoolean(c < 0);
    }
    return new ArrayList<Base>();
  }

  private List<Base> opGreater(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    if (left.size() == 0 || right.size() == 0) 
      return new ArrayList<Base>();
    if (hasNoPrimitiveValue(left) || hasNoPrimitiveValue(right)) {
      return makeNull();
    }
    if (left.size() == 1 && right.size() == 1 && left.get(0).isPrimitive() && right.get(0).isPrimitive()) {
      Base l = left.get(0);
      Base r = right.get(0);
      if (l.hasType(FHIR_TYPES_STRING) && r.hasType(FHIR_TYPES_STRING)) {
        return makeBoolean(l.primitiveValue().compareTo(r.primitiveValue()) > 0);
      } else if ((l.hasType("integer", "decimal", "unsignedInt", "positiveInt")) && (r.hasType("integer", "decimal", "unsignedInt", "positiveInt"))) { 
        return makeBoolean(Double.valueOf(l.primitiveValue()) > Double.valueOf(r.primitiveValue()));
      } else if ((l.hasType("date", "dateTime", "instant")) && (r.hasType("date", "dateTime", "instant"))) {
        Integer i = compareDateTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i > 0); 
        }
      } else if ((l.hasType("time")) && (r.hasType("time"))) { 
        Integer i = compareTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i > 0);
        }
      } else {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANT_COMPARE, l.fhirType(), r.fhirType());
      }
    } else if (left.size() == 1 && right.size() == 1 && left.get(0).fhirType().equals("Quantity") && right.get(0).fhirType().equals("Quantity") ) {
      Integer c = compareQuantities(left.get(0), right.get(0));
      return c == null ? makeNull() : makeBoolean(c > 0);
    }
    return new ArrayList<Base>();
  }

  private List<Base> opLessOrEqual(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (hasNoPrimitiveValue(left) || hasNoPrimitiveValue(right)) {
      return makeNull();
    }
    if (left.size() == 1 && right.size() == 1 && left.get(0).isPrimitive() && right.get(0).isPrimitive()) {
      Base l = left.get(0);
      Base r = right.get(0);
      if (l.hasType(FHIR_TYPES_STRING) && r.hasType(FHIR_TYPES_STRING)) { 
        return makeBoolean(l.primitiveValue().compareTo(r.primitiveValue()) <= 0);
      } else if ((l.hasType("integer", "decimal", "unsignedInt", "positiveInt")) && (r.hasType("integer", "decimal", "unsignedInt", "positiveInt"))) { 
        return makeBoolean(Double.valueOf(l.primitiveValue()) <= Double.valueOf(r.primitiveValue()));
      } else if ((l.hasType("date", "dateTime", "instant")) && (r.hasType("date", "dateTime", "instant"))) {
        Integer i = compareDateTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i <= 0);
        }
      } else if ((l.hasType("time")) && (r.hasType("time"))) {
        Integer i = compareTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i <= 0);
        }
      } else {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANT_COMPARE, l.fhirType(), r.fhirType());
      }
    } else if (left.size() == 1 && right.size() == 1 && left.get(0).fhirType().equals("Quantity") && right.get(0).fhirType().equals("Quantity") ) {
      Integer c = compareQuantities(left.get(0), right.get(0));
      return c == null ? makeNull() : makeBoolean(c <= 0);
    }
    return new ArrayList<Base>();
  }

  private List<Base> opGreaterOrEqual(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (hasNoPrimitiveValue(left) || hasNoPrimitiveValue(right)) {
      return makeNull();
    }
    if (left.size() == 1 && right.size() == 1 && left.get(0).isPrimitive() && right.get(0).isPrimitive()) {
      Base l = left.get(0);
      Base r = right.get(0);
      if (l.hasType(FHIR_TYPES_STRING) && r.hasType(FHIR_TYPES_STRING)) { 
        return makeBoolean(l.primitiveValue().compareTo(r.primitiveValue()) >= 0);
      } else if ((l.hasType("integer", "decimal", "unsignedInt", "positiveInt")) && (r.hasType("integer", "decimal", "unsignedInt", "positiveInt"))) { 
        return makeBoolean(Double.valueOf(l.primitiveValue()) >= Double.valueOf(r.primitiveValue()));
      } else if ((l.hasType("date", "dateTime", "instant")) && (r.hasType("date", "dateTime", "instant"))) {
        Integer i = compareDateTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i >= 0);
        }
      } else if ((l.hasType("time")) && (r.hasType("time"))) {
        Integer i = compareTimeElements(l, r, false);
        if (i == null) {
          return makeNull();
        } else {
          return makeBoolean(i >= 0);
        }
      } else {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANT_COMPARE, l.fhirType(), r.fhirType());
      }
    } else if (left.size() == 1 && right.size() == 1 && left.get(0).fhirType().equals("Quantity") && right.get(0).fhirType().equals("Quantity") ) {
      Integer c = compareQuantities(left.get(0), right.get(0));
      return c == null ? makeNull() : makeBoolean(c >= 0);
    }
    return new ArrayList<Base>();
  }

  private List<Base> opMemberOf(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    String url = right.get(0).primitiveValue();
    ValueSet vs = hostServices != null ? hostServices.resolveValueSet(this, context.appInfo, context.frame, url) : worker.findTxResource(ValueSet.class, url, VersionResolutionRules.defaultRule());
    if (vs == null) {
      // no value set, no answer
      return new ArrayList<Base>();
    }
    // true if any of them is a member; otherwise, if it couldn't be determined for any of them, there's no answer
    boolean unknown = false;
    for (Base l : left) {
      checkLimits(context, expr, null);
      Boolean member = membership(context, l, vs);
      if (member == null) {
        unknown = true;
      } else if (member) {
        return makeBoolean(true);
      }
    }
    return unknown ? new ArrayList<Base>() : makeBoolean(false);
  }

  /**
   * Whether the value is in the value set: true or false, or null if that couldn't be determined - the code
   * system isn't available (and the value set's expansion can't say), no terminology server could be asked,
   * and so on (#2664). memberOf() is empty then, not false. A value that isn't a code, Coding or
   * CodeableConcept is never a member
   */
  private Boolean membership(ExecutionContext context, Base l, ValueSet vs) {
    ValidationResult vr;
    // the question is whether the code is in the value set: a display that isn't right is a warning, and doesn't
    // make the answer false
    ValidationOptions options = context.frame.settings.terminologyServiceOptions.copy().setDisplayWarningMode(true);
    if (Utilities.existsInList(l.fhirType(), "code", "string", "uri")) {
      vr = worker.validateCode(options.withGuessSystem(), TypeConvertor.castToCoding(l), vs);
    } else if (l.fhirType().equals("Coding")) {
      vr = worker.validateCode(options, TypeConvertor.castToCoding(l), vs);
    } else if (l.fhirType().equals("CodeableConcept")) {
      // a CodeableConcept is in the value set if any of its codings is: each is asked about on its own, so that
      // a coding that isn't valid doesn't hide one that is in the value set
      boolean unknown = false;
      for (Coding c : TypeConvertor.castToCodeableConcept(l).getCodingList()) {
        Boolean member = membership(context, c, vs);
        if (member == null) {
          unknown = true;
        } else if (member) {
          return true;
        }
      }
      return unknown ? null : false;
    } else {
      return false;
    }
    if (vr == null) {
      return null;
    }
    TerminologyServiceErrorClass ec = vr.getErrorClass();
    if (ec == TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS) {
      // the code wasn't checked: it needed a server
      return null;
    }
    if (vr.isOk()) {
      return true;
    }
    if ((ec != null && (ec.isInfrastructure() || EnumSet.of(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED,
        TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED_VERSION, TerminologyServiceErrorClass.INTERNAL_ERROR,
        TerminologyServiceErrorClass.TOO_COSTLY, TerminologyServiceErrorClass.VALUESET_UNKNOWN).contains(ec))) || (vr.getUnknownSystems() != null && !vr.getUnknownSystems().isEmpty())) {
      return null;
    }
    return false;
  }

  private List<Base> opIn(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws FHIRException {
    if (left.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (right.size() == 0) { 
      return makeBoolean(false);
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "in", convertToString(context.frame, left));
    }
    boolean ans = true;
    for (Base l : left) {
      boolean f = false;
      for (Base r : right) {
        Boolean eq = doEquals(l, r);
        if (eq != null && eq == true) {
          f = true;
          break;
        }
      }
      if (!f) {
        ans = false;
        break;
      }
    }
    return makeBoolean(ans);
  }

  private List<Base> opContains(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) {
    if (right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (left.size() == 0) { 
      return makeBoolean(false);
    }
    boolean ans = true;
    for (Base r : right) {
      checkLimits(context, expr, null, left.size());
      boolean f = false;
      for (Base l : left) {
        Boolean eq = doEquals(l, r);
        if (eq != null && eq == true) {
          f = true;
          break;
        }
      }
      if (!f) {
        ans = false;
        break;
      }
    }
    return makeBoolean(ans);
  }

  private List<Base> opPlus(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "+", convertToString(context.frame, left));
    }
    if (!left.get(0).isPrimitive() && !isQuantityValue(left.get(0))) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "+", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "+");
    }
    if (!right.get(0).isPrimitive() &&  !((left.get(0).isDateTime() || left.get(0).hasType("date", "dateTime", "instant", "time") || left.get(0).hasType("integer", "decimal") || left.get(0).hasType("Quantity")) && right.get(0).hasType("Quantity"))) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "+", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }
    if (isQuantityArithmetic(l, r)) {
      Quantity lq = asArithmeticQuantity(l);
      Quantity rq = asArithmeticQuantity(r);
      if (lq != null && rq != null) {
        addIfNotNull(result, addQuantities(lq, rq, false));
      }
    } else if (l.hasType(FHIR_TYPES_STRING) && r.hasType(FHIR_TYPES_STRING)) { 
      checkLength(context, expr, (long) l.primitiveValue().length() + r.primitiveValue().length());
      result.add(new StringType(l.primitiveValue() + r.primitiveValue()).noExtensions());
    } else if (l.hasType("integer") && r.hasType("integer")) { 
      long v = (long) Integer.parseInt(l.primitiveValue()) + Integer.parseInt(r.primitiveValue());
      if (inIntRange(v)) {
        result.add(new IntegerType((int) v).noExtensions());
      } // else it overflowed (FHIRPath integers are 32 bit): the result is empty
    } else if (l.hasType("decimal", "integer") && r.hasType("decimal", "integer")) {
      if (isNormalSizeDecimal(l) && isNormalSizeDecimal(r)) {
        result.add(new DecimalType(new BigDecimal(l.primitiveValue()).add(new BigDecimal(r.primitiveValue()))).noExtensions());
      }
    } else if (l.hasType("date") && r.hasType("Quantity")) {
      DateType dl = l instanceof DateType ? (DateType) l : new DateType(l.primitiveValue());
      var rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        addIfNotNull(result, dateAdd(dl, rq, false, expr));
      }
    } else if ((l.isDateTime() || l.hasType("dateTime") || l.hasType("instant")) && r.hasType("Quantity")) {
      DateTimeType dl = l instanceof DateTimeType ? (DateTimeType) l : new DateTimeType(l.primitiveValue());
      var rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        addIfNotNull(result, dateAdd(dl, rq, false, expr));
      }
    } else if (l.hasType("time") && r.hasType("Quantity")) {
      TimeType dl = l instanceof TimeType ? (TimeType) l : new TimeType(l.primitiveValue());
      var rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        var rdt = timeAdd(dl, rq, false, expr);
        addIfNotNull(result, rdt); // we only want the time part
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "+", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }

  private static boolean inIntRange(long value) {
    return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
  }

  private static void addIfNotNull(List<Base> result, Base value) {
    if (value != null) {
      result.add(value);
    }
  }

  private BaseDateTimeType dateAdd(BaseDateTimeType d, Quantity q, boolean negate, ExpressionNode holder) {
    // worked out on the text of the value (FHIRPathDateArithmetic), so that the result has the time zone offset
    // and the precision of the value, and never the time zone of this system
    String value = d.getValueAsString();
    if (value == null || q == null || q.getValue() == null) {
      return null;
    }
    boolean date = d instanceof DateType;
    String res = dateArithmetic(date ? FHIRPathDateArithmetic.Kind.DATE : FHIRPathDateArithmetic.Kind.DATETIME, value, q, negate, holder);
    if (res == null) {
      return null; // no result
    }
    if (res.contains("T")) {
      return (BaseDateTimeType) processDateConstant(null, res, holder);
    }
    return (BaseDateTimeType) (date ? new DateType(res) : new DateTimeType(res)).noExtensions();
  }

  private TimeType timeAdd(TimeType d, Quantity q, boolean negate, ExpressionNode holder) {
    String value = d.getValue();
    if (value == null || q == null || q.getValue() == null) {
      return null;
    }
    if (d.getPrecision() == TemporalPrecisionEnum.MINUTE && value.length() > 5) {
      value = value.substring(0, 5); // a time to the minute is kept with seconds of 00
    }
    String res = dateArithmetic(FHIRPathDateArithmetic.Kind.TIME, value, q, negate, holder);
    return res == null ? null : (TimeType) processDateConstant(null, "T"+res, holder);
  }

  /** the value plus (or minus) the quantity, as FHIRPathDateArithmetic has it; null for no result */
  private String dateArithmetic(FHIRPathDateArithmetic.Kind kind, String value, Quantity q, boolean negate, ExpressionNode holder) {
    String unit = q.hasCode() ? q.getCode() : q.getUnit();
    try {
      return FHIRPathDateArithmetic.add(kind, value, q.getValue(), unit, negate);
    } catch (FHIRPathDateArithmetic.DefiniteDurationException e) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_ARITHMETIC_QTY, unit), I18nConstants.FHIRPATH_ARITHMETIC_QTY, holder.getOpStart(), holder.toString());
    } catch (FHIRPathDateArithmetic.UnitNotAllowedException e) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_ARITHMETIC_UNIT_TYPE, unit, kind == FHIRPathDateArithmetic.Kind.DATE ? "Date" : kind == FHIRPathDateArithmetic.Kind.TIME ? "Time" : "DateTime"), I18nConstants.FHIRPATH_ARITHMETIC_UNIT_TYPE, holder.getOpStart(), holder.toString());
    } catch (FHIRPathDateArithmetic.UnknownUnitException e) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_ARITHMETIC_UNIT, unit), I18nConstants.FHIRPATH_ARITHMETIC_UNIT, holder.getOpStart(), holder.toString());
    }
  }


  private List<Base> opTimes(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) {
      return new ArrayList<Base>();
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "*", convertToString(context.frame, left));
    }
    var lq = makeQuantity(left.get(0));
    if (!left.get(0).isPrimitive() && !(lq instanceof Quantity)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "*", left.get(0).fhirType());
    }
    var rq = makeQuantity(right.get(0));
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "*");
    }
    if (!right.get(0).isPrimitive() && !(rq instanceof Quantity)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "*", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }

    if (l.hasType("integer") && r.hasType("integer")) { 
      long v = (long) Integer.parseInt(l.primitiveValue()) * Integer.parseInt(r.primitiveValue());
      if (inIntRange(v)) {
        result.add(new IntegerType((int) v).noExtensions());
      } // else it overflowed (FHIRPath integers are 32 bit): the result is empty
    } else if (l.hasType("decimal", "integer") && r.hasType("decimal", "integer")) {
      if (isNormalSizeDecimal(l) && isNormalSizeDecimal(r)) {
        result.add(new DecimalType(new BigDecimal(l.primitiveValue()).multiply(new BigDecimal(r.primitiveValue()))).noExtensions());
      }
    } else if (isQuantityArithmetic(l, r) && (lq = asArithmeticQuantity(l)) != null && (rq = asArithmeticQuantity(r)) != null && worker.getUcumService() != null) {
      if (!isNormalSizeDecimal(lq.getValue()) || !isNormalSizeDecimal(rq.getValue())) {
        return result;
      }
      if (isPlastic(asArithmeticQuantity(l)) || isPlastic(asArithmeticQuantity(r))) {
        // n * q: scaled, in q's unit
        boolean lp = isPlastic(asArithmeticQuantity(l));
        addIfNotNull(result, scaleQuantity(lp ? asArithmeticQuantity(r) : asArithmeticQuantity(l), (lp ? asArithmeticQuantity(l) : asArithmeticQuantity(r)).getValue(), false));
        return result;
      }
      Pair pl = qtyToPair(lq);
      Pair pr = qtyToPair(rq);
      if (pl == null || pr == null) {
        // a quantity whose unit is not a UCUM unit does not convert to a FHIRPath quantity: no result
        return result;
      }
      Pair p;
      try {
        p = worker.getUcumService().multiply(pl, pr);
        result.add(pairToQty(p));
      } catch (UcumException e) {
        throw new PathEngineException(e.getMessage(), null, expr.getOpStart(), expr.toString(), e); // #TODO: i18n
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "*", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }


  private List<Base> opConcatenate(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "&", convertToString(context.frame, left));
    }
    if (left.size() > 0 && !left.get(0).hasType(FHIR_TYPES_STRING)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "&", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "&");
    }
    if (right.size() > 0 && !right.get(0).hasType(FHIR_TYPES_STRING)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "&", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    String l = left.size() == 0 ? "" : left.get(0).primitiveValue();
    String r = right.size() == 0 ? "" : right.get(0).primitiveValue();
    checkLength(context, expr, (long) l.length() + r.length());
    result.add(new StringType(l + r).noExtensions());
    return result;
  }

  private List<Base> opUnion(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    for (Base item : left) {
      checkLimits(context, expr, result, result.size());
      if (!doContains(result, item)) {
        result.add(item);
      }
    }
    for (Base item : right) {
      checkLimits(context, expr, result, result.size());
      if (!doContains(result, item)) {
        result.add(item);
      }
    }
    return result;
  }

  private boolean doContains(List<Base> list, Base item) {
    for (Base test : list) {
      Boolean eq = doEquals(test, item);
      if (eq != null && eq == true) {
        return true;
      }
    }
    return false;
  }


  private List<Base> opAnd(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    Equality l = asBool(context, left, expr);
    Equality r = asBool(context, right, expr);
    switch (l) {
    case False: return makeBoolean(false);
    case Null:
      if (r == Equality.False) {
        return makeBoolean(false);
      } else {
        return makeNull();
      }
    case True:
      switch (r) {
      case False: return makeBoolean(false);
      case Null: return makeNull();
      case True: return makeBoolean(true);
      }
    }
    return makeNull();
  }

  private boolean isBoolean(List<Base> list, boolean b) {
    return list.size() == 1 && list.get(0) instanceof BooleanType && ((BooleanType) list.get(0)).booleanValue() == b;
  }

  private List<Base> opOr(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    Equality l = asBool(context, left, expr);
    Equality r = asBool(context, right, expr);
    switch (l) {
    case True: return makeBoolean(true);
    case Null:
      if (r == Equality.True) {
        return makeBoolean(true);
      } else {
        return makeNull();
      }
    case False:
      switch (r) {
      case False: return makeBoolean(false);
      case Null: return makeNull();
      case True: return makeBoolean(true);
      }
    }
    return makeNull();
  }

  private List<Base> opXor(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    Equality l = asBool(context, left, expr);
    Equality r = asBool(context, right, expr);
    switch (l) {
    case True: 
      switch (r) {
      case False: return makeBoolean(true);
      case True: return makeBoolean(false);
      case Null: return makeNull();
      }
    case Null:
      return makeNull();
    case False:
      switch (r) {
      case False: return makeBoolean(false);
      case True: return makeBoolean(true);
      case Null: return makeNull();
      }
    }
    return makeNull();
  }

  private List<Base> opImplies(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    Equality eq = asBool(context, left, expr);
    if (eq == Equality.False) { 
      return makeBoolean(true);
    } else if (right.size() == 0) {
      return makeNull();
    } else switch (asBool(context, right, expr)) {
    case False: return eq == Equality.Null ? makeNull() : makeBoolean(false);
    case Null: return makeNull();
    case True: return makeBoolean(true);
    }
    return makeNull();
  }


  private List<Base> opMinus(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "-", convertToString(context.frame, left));
    }
    if (!left.get(0).isPrimitive() && !left.get(0).hasType("Quantity")) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "-", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "-");
    }
    if (!right.get(0).isPrimitive() &&  !((left.get(0).isDateTime() || left.get(0).hasType("date", "dateTime", "instant", "time") || left.get(0).hasType("integer", "decimal") || left.get(0).hasType("Quantity")) && right.get(0).hasType("Quantity"))) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "-", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }

    if (isQuantityArithmetic(l, r)) {
      Quantity lq = asArithmeticQuantity(l);
      Quantity rq = asArithmeticQuantity(r);
      if (lq != null && rq != null) {
        addIfNotNull(result, addQuantities(lq, rq, true));
      }
    } else if (l.hasType("integer") && r.hasType("integer")) { 
      long v = (long) Integer.parseInt(l.primitiveValue()) - Integer.parseInt(r.primitiveValue());
      if (inIntRange(v)) {
        result.add(new IntegerType((int) v).noExtensions());
      } // else it overflowed (FHIRPath integers are 32 bit): the result is empty
    } else if (l.hasType("decimal", "integer") && r.hasType("decimal", "integer")) { 
      if (isNormalSizeDecimal(l) && isNormalSizeDecimal(r)) {
        result.add(new DecimalType(new BigDecimal(l.primitiveValue()).subtract(new BigDecimal(r.primitiveValue()))).noExtensions());
      }
    } else if (l.hasType("date") && r.hasType("Quantity")) {
      DateType dl = l instanceof DateType ? (DateType) l : new DateType(l.primitiveValue()); 
      Quantity rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        addIfNotNull(result, dateAdd(dl, rq, true, expr));
      }
    } else if ((l.isDateTime() || l.hasType("dateTime") || l.hasType("instant")) && r.hasType("Quantity")) {
      DateTimeType dl = l instanceof DateTimeType ? (DateTimeType) l : new DateTimeType(l.primitiveValue()); 
      Quantity rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        addIfNotNull(result, dateAdd(dl, rq, true, expr));
      }
    } else if (l.hasType("time") && r.hasType("Quantity")) {
      TimeType dl = l instanceof TimeType ? (TimeType) l : new TimeType(l.primitiveValue()); 
      Quantity rq = makeQuantity(r);
      if (isNormalSizeDecimal(rq.getValue())) {
        var rdt = timeAdd(dl, rq, true, expr);
        addIfNotNull(result, rdt); // we only want the time part
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "-", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }

  private List<Base> opDivideBy(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) {
      return new ArrayList<Base>();
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "/", convertToString(context.frame, left));
    }
    var lq = makeQuantity(left.get(0));
    if (!left.get(0).isPrimitive() && !(lq instanceof Quantity)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "/", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "/");
    }
    var rq = makeQuantity(right.get(0));
    if (!right.get(0).isPrimitive() && !(rq instanceof Quantity)) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "/", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }

    if (l.hasType("integer", "decimal", "unsignedInt", "positiveInt") && r.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      if (!isNormalSizeDecimal(l) || !isNormalSizeDecimal(r)) {
        return result;
      }
      Decimal d1;
      try {
        d1 = new Decimal(l.primitiveValue());
        Decimal d2 = new Decimal(r.primitiveValue());
        if (!d2.isZero()) {
          result.add(new DecimalType(d1.divide(d2).asDecimal()).noExtensions());
        }
      } catch (UcumException e) {
        // just return nothing
      }
    } else if (isQuantityArithmetic(l, r) && (lq = asArithmeticQuantity(l)) != null && (rq = asArithmeticQuantity(r)) != null && worker.getUcumService() != null) {
      if (!isNormalSizeDecimal(lq.getValue()) || !isNormalSizeDecimal(rq.getValue())) {
        return result;
      }
      if (isPlastic(asArithmeticQuantity(r))) {
        // q / n: scaled, in q's unit
        addIfNotNull(result, scaleQuantity(asArithmeticQuantity(l), asArithmeticQuantity(r).getValue(), true));
        return result;
      }
      Pair pl = qtyToPair(lq);
      Pair pr = qtyToPair(rq);
      if (pl == null || pr == null) {
        // a quantity whose unit is not a UCUM unit does not convert to a FHIRPath quantity: no result
        return result;
      }
      Pair p;
      try {
        p = worker.getUcumService().divideBy(pl, pr);
        result.add(pairToQty(p));
      } catch (UcumException e) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "/", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }

  private List<Base> opDiv(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) { 
      return new ArrayList<Base>();
    }
    if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "div", convertToString(context.frame, left));
    }
    if (!left.get(0).isPrimitive()) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "div", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "div");
    }
    if (!right.get(0).isPrimitive()) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "div", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }

    if (l.hasType("integer") && r.hasType("integer")) {
      int divisor = Integer.parseInt(r.primitiveValue());
      int dividend = Integer.parseInt(l.primitiveValue());
      // -2147483648 div -1 is the one quotient that doesn't fit: no result, as for a decimal quotient too big for an Integer
      if (divisor != 0 && !(dividend == Integer.MIN_VALUE && divisor == -1)) {
        result.add(new IntegerType(dividend / divisor).noExtensions());
      }
    } else if (l.hasType("decimal", "integer") && r.hasType("decimal", "integer")) {
      if (!isNormalSizeDecimal(l) || !isNormalSizeDecimal(r)) {
        return result;
      }
      try {
        BigDecimal d1 = new BigDecimal(l.primitiveValue());
        BigDecimal d2 = new BigDecimal(r.primitiveValue());
        if (d2.signum() != 0) {
          // truncated division: the quotient is truncated toward zero (5.5 div 0.7 is 7), not rounded
          result.add(new IntegerType(d1.divideToIntegralValue(d2).intValueExact()).noExtensions());
        }
      } catch (NumberFormatException | ArithmeticException e) {
        // not a number, or a quotient too big for an Integer: just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "div", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }

  private List<Base> opMod(ExecutionContext context, List<Base> left, List<Base> right, ExpressionNode expr) throws PathEngineException {
    if (left.size() == 0 || right.size() == 0) {
      return new ArrayList<Base>();
    } if (left.size() > 1) {
      throw makeExceptionPlural(context.frame, left.size(), expr, I18nConstants.FHIRPATH_LEFT_VALUE, "mod", convertToString(context.frame, left));
    }
    if (!left.get(0).isPrimitive()) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_LEFT_VALUE_WRONG_TYPE, "mod", left.get(0).fhirType());
    }
    if (right.size() > 1) {
      throw makeExceptionPlural(context.frame, right.size(), expr, I18nConstants.FHIRPATH_RIGHT_VALUE, "mod");
    }
    if (!right.get(0).isPrimitive()) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_RIGHT_VALUE_WRONG_TYPE, "mod", right.get(0).fhirType());
    }

    List<Base> result = new ArrayList<Base>();
    Base l = left.get(0);
    Base r = right.get(0);
    if (isQuantityArithmetic(l, r) && (!isFHIRPathQuantity(l) || !isFHIRPathQuantity(r))) {
      // a Quantity whose unit is not a UCUM unit (or a calendar duration) does not convert to a FHIRPath Quantity:
      // there is nothing to calculate with
      return result;
    }

    if (l.hasType("integer") && r.hasType("integer")) { 
      int modulus = Integer.parseInt(r.primitiveValue());
      if (modulus != 0) {
        result.add(new IntegerType(Integer.parseInt(l.primitiveValue()) % modulus).noExtensions());
      }
    } else if (l.hasType("decimal", "integer") && r.hasType("decimal", "integer")) {
      if (!isNormalSizeDecimal(l) || !isNormalSizeDecimal(r)) {
        return result;
      }
      try {
        BigDecimal d1 = new BigDecimal(l.primitiveValue());
        BigDecimal d2 = new BigDecimal(r.primitiveValue());
        if (d2.signum() != 0) {
          // the remainder of truncated division, so it has the sign of the dividend (5.5 mod 0.7 is 0.6, -5.5 mod 0.7
          // is -0.6). BigDecimal has no negative zero, so 1.0 mod 1 is 0.0
          result.add(new DecimalType(d1.remainder(d2)).noExtensions());
        }
      } catch (NumberFormatException | ArithmeticException e) {
        // not a number: just return nothing (as div does)
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_OP_INCOMPATIBLE, "mod", left.get(0).fhirType(), right.get(0).fhirType());
    }
    return result;
  }


  private TypeDetails resolveConstantType(ExecutionTypeContext context, Base constant, ExpressionNode expr, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    if (constant instanceof BooleanType) { 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    } else if (constant instanceof IntegerType) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);
    } else if (constant instanceof DecimalType) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);
    } else if (constant instanceof FHIRConstant) {
      return resolveConstantType(context, ((FHIRConstant) constant).getValue(), expr, mode);
    } else if (constant == null) {
      return new TypeDetails(CollectionStatus.SINGLETON);      
    } else 
    {
      var q = makeQuantity(constant);
      if (q instanceof Quantity) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Quantity);
      } else {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
      }
    }
  }

  private TypeDetails resolveConstantType(ExecutionTypeContext context, String s, ExpressionNode expr, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    if (s.startsWith("@")) {
      if (s.startsWith("@T")) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Time);
      } else {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);
      }
    } else if (s.equals("%sct")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.equals("%loinc")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.equals("%ucum")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.equals("%resource")) {
      if (context.resource == null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANNOT_USE, "%resource", "no focus resource");
      }
      return new TypeDetails(CollectionStatus.SINGLETON, context.resource);
    } else if (s.equals("%rootResource")) {
      if (context.rootResource == null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CANNOT_USE, "%rootResource", "no focus rootResource");
      }
      return new TypeDetails(CollectionStatus.SINGLETON, context.rootResource);
    } else if (s.equals("%context")) {
      return context.context;
    } else if (s.equals("%map-codes")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.equals("%us-zip")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.startsWith("%`vs-")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.startsWith("%`cs-")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (s.startsWith("%`ext-")) {
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    } else if (hostServices == null) {
      String varName = s.substring(1);
      if (context.hasDefinedVariable(varName))
        return context.getDefinedVariable(varName);
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONSTANT, s);
    } else {
      String varName = s.substring(1);
      if (context.hasDefinedVariable(varName))
        return context.getDefinedVariable(varName);
      TypeDetails v = hostServices.resolveConstantType(this, context.appInfo, mode == FHIRPathConstantEvaluationMode.EXPLICIT ? s.substring(1) : s, mode);
      if (v == null) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNKNOWN_CONSTANT, s); 
      } else {
        return v;
      }
    }
  }

  private List<Base> execute(ExecutionContext context, Base item, ExpressionNode exp, boolean atEntry) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (atEntry && context.appInfo != null && hostServices != null && context.frame.settings.checkWithHostServicesBeforeHand) {
      // we'll see if the name matches a constant known by the context.
      List<Base> temp = hostServices.resolveConstant(this, context.appInfo, context.frame, exp.getName(), FHIRPathConstantEvaluationMode.IMPLICIT_BEFORE);
      if (!temp.isEmpty()) {
        result.addAll(temp);
        return result;
      }
    }
    if (atEntry && exp.getName() != null && Character.isUpperCase(exp.getName().charAt(0))) {// special case for start up
      StructureDefinition sd = worker.fetchTypeDefinition(item.fhirType());
      if (sd == null) {
        // logical model
        if (exp.getName().equals(item.fhirType())) {
          result.add(item);          
        }
      } else {
        while (sd != null) {
          if (sd.getType().equals(exp.getName()) || sd.getTypeTail().equals(exp.getName())) {  
            result.add(item);
            break;
          }
          sd = fetchBaseType(sd);
        }
      }
    } else {
      getChildrenByName(context.frame, item, exp.getName(), result);
    }
    if (atEntry && context.appInfo != null && hostServices != null && result.isEmpty()) {
      // well, we didn't get a match on the name - we'll see if the name matches a constant known by the context.
      // (if the name does match, and the user wants to get the constant value, they'll have to try harder...
      result.addAll(hostServices.resolveConstant(this, context.appInfo, context.frame, exp.getName(), FHIRPathConstantEvaluationMode.IMPLICIT_AFTER));
    }
    return result;
  }	

  private String getParent(String rn) {
    return null;
  }

  private TypeDetails executeContextType(ExecutionTypeContext context, String name, ExpressionNode expr, FHIRPathConstantEvaluationMode mode) throws PathEngineException, DefinitionException {
    if (hostServices == null) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_HO_HOST_SERVICES, "Context Reference");
    }
    return hostServices.resolveConstantType(this, context.appInfo, name, mode);
  }

  private TypeDetails executeType(String type, ExpressionNode exp, boolean atEntry, TypeDetails focus, Set<ElementDefinition> elementDependencies, ExecutionTypeContext inContext) throws PathEngineException, DefinitionException {
    if (atEntry && inContext.appInfo != null && hostServices != null && inContext.frame.settings.checkWithHostServicesBeforeHand) {
      // we'll see if the name matches a constant known by the context.
      TypeDetails td = hostServices.resolveConstantType(this, inContext.appInfo, exp.getName(), FHIRPathConstantEvaluationMode.IMPLICIT_BEFORE);
      if (td != null && !td.hasNoTypes()) {
        return td;
      }
    }
    if (atEntry && Character.isUpperCase(exp.getName().charAt(0)) && (hashTail(type).equals(exp.getName()) || isAncestor(type, exp.getName()) )) { // special case for start up
      return new TypeDetails(CollectionStatus.SINGLETON, type);
    }

    TypeDetails result = new TypeDetails(focus.getCollectionStatus());
    getChildTypesByName(inContext.frame, type, exp.getName(), result, exp, focus, elementDependencies, inContext.getExecutionLimits());
    if (atEntry && inContext.appInfo != null && hostServices != null && result.hasNoTypes()) {
      // well, we didn't get a match on the name - we'll see if the name matches a constant known by the context.
      // (if the name does match, and the user wants to get the constant value, they'll have to try harder...
      TypeDetails td = hostServices.resolveConstantType(this, inContext.appInfo, exp.getName(), FHIRPathConstantEvaluationMode.IMPLICIT_AFTER);
      if (td != null && !td.hasNoTypes()) {
        return td;
      }
    }
    return result;
  }


  private boolean isAncestor(String wanted, String stated) {
    try {
      StructureDefinition sd = worker.fetchTypeDefinition(wanted);
      while (sd != null) {
        if (stated.equals(sd.getTypeName())) {
          return true;
        }
        sd = fetchBaseType(sd);
      }
      return false;
    } catch (Exception e) { 
      return false;
    }
  }

  private String hashTail(String type) {
    return type.contains("#") ? "" : type.substring(type.lastIndexOf("/")+1);
  }

  private void evaluateParameters(ExecutionTypeContext context, TypeDetails focus, ExpressionNode exp, Set<ElementDefinition> elementDependencies, List<TypeDetails> paramTypes, boolean canBeNone) {
    for (ExpressionNode exprParam : exp.getParameters()) {
      if (hasExpressionParameter(exp)) {
        var newContext = changeThis(context, focus);
        paramTypes.add(executeType(newContext, newContext.thisItem, exprParam, elementDependencies, true, canBeNone, exp));
      } else {
        paramTypes.add(executeType(context, context.thisItem, exprParam, elementDependencies, true, canBeNone, exp));
      }
    }
  }

  /**
   * as for evaluateParameters, but the true and otherwise branches are checked against the types $this can
   * have when the criterion is true and false respectively (see TypeGuard)
   */
  private void evaluateIifParameters(ExecutionTypeContext context, TypeDetails focus, ExpressionNode exp, Set<ElementDefinition> elementDependencies, List<TypeDetails> paramTypes) {
    ExecutionTypeContext newContext = changeThis(context, focus);
    ExpressionNode criterion = exp.getParameters().get(0);
    paramTypes.add(executeType(newContext, newContext.thisItem, criterion, elementDependencies, true, false, exp));
    Set<String> subject = typeGuardSubject(newContext);
    TypeGuard guard = subject == null ? null : typeGuardForNode(criterion, subject, newContext.thisItem);
    for (int i = 1; i < exp.getParameters().size(); i++) {
      Set<String> narrowed = guard == null ? null : i == 1 ? guard.whenTrue : guard.whenFalse;
      if (narrowed == null) {
        paramTypes.add(executeType(newContext, newContext.thisItem, exp.getParameters().get(i), elementDependencies, true, false, exp));
      } else if (narrowed.isEmpty()) {
        // this branch can't be taken, so it's not type checked, and contributes no types
        paramTypes.add(new TypeDetails(CollectionStatus.SINGLETON));
      } else {
        ExecutionTypeContext nContext = changeThis(newContext, narrowTypes(newContext.thisItem, narrowed));
        paramTypes.add(executeType(nContext, nContext.thisItem, exp.getParameters().get(i), elementDependencies, true, false, exp));
      }
    }
  }

  @SuppressWarnings("unchecked")
  private TypeDetails evaluateFunctionType(ExecutionTypeContext context, TypeDetails focus, ExpressionNode exp, Set<ElementDefinition> elementDependencies,  ExpressionNode container) throws PathEngineException, DefinitionException {
    List<TypeDetails> paramTypes = new ArrayList<TypeDetails>();
    if (exp.getFunction() == Function.Is || exp.getFunction() == Function.As || exp.getFunction() == Function.OfType || (exp.getFunction() == Function.Custom && hostServices.paramIsType(exp.getName(), 0))) {
      paramTypes.add(new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
    } else if (exp.getFunction() == Function.Repeat && exp.getParameters().size() == 1) {
      TypeDetails base = TypeDetails.empty();
      TypeDetails lFocus = focus;
      boolean changed = false;
      do {
        paramTypes.clear(); // the types of this round: evaluateParameters() adds to the list
        evaluateParameters(context, lFocus, exp, elementDependencies, paramTypes, true);
        changed = false;
        if (!base.contains(paramTypes.get(0))) {
          base.addTypes(paramTypes.get(0));
          lFocus = base;
          // go around again only if that made a difference. An expression with no types (e.g. on {}) has no collection status,
          // so base never contains() it, and the loop would not end
          changed = base.contains(paramTypes.get(0));
        }
      } while (changed);
      paramTypes.clear();
      paramTypes.add(base);
    } else if (exp.getFunction() == Function.Iif) {
      evaluateIifParameters(context, focus, exp, elementDependencies, paramTypes);
    } else if (exp.getFunction() == Function.Where || exp.getFunction() == Function.Select || exp.getFunction() == Function.Exists || 
        exp.getFunction() == Function.All || exp.getFunction() == Function.AllTrue || exp.getFunction() == Function.AnyTrue 
        || exp.getFunction() == Function.AllFalse || exp.getFunction() == Function.AnyFalse) {
      evaluateParameters(context, focus.toSingleton(), exp, elementDependencies, paramTypes, false);
    } else {
      evaluateParameters(context, focus, exp, elementDependencies, paramTypes, false);
    }
    if (exp.getFunction() == Function.First || exp.getFunction() == Function.Last || exp.getFunction() == Function.Tail || exp.getFunction() == Function.Skip || exp.getFunction() == Function.Take) {
      if (focus.getCollectionStatus() == CollectionStatus.SINGLETON) {
        context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_NOT_A_COLLECTION, container.toString()), I18nConstants.FHIRPATH_NOT_A_COLLECTION));

      }
    }
    switch (exp.getFunction()) {
    case Empty : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Not : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Exists : { 
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    }
    case SubsetOf : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, comparableTypes(focus.toUnordered()));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case SupersetOf : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, comparableTypes(focus));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case IsDistinct : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Distinct : 
      return focus;
    case Count : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);
    case Where : 
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean));
      // special case: where the focus is Reference, and the parameter to where is resolve() "is", we will suck up the target types
      if (focus.hasType("Reference")) {
        boolean canRestrictTargets = !exp.getParameters().isEmpty();
        List<String> targets = new ArrayList<>();
        if (canRestrictTargets) {
          ExpressionNode p = exp.getParameters().get(0);
          if (p.getKind() == Kind.Function && p.getName().equals("resolve") && p.getOperation() == Operation.Is) {
            targets.add(p.getOpNext().getName());
          } else {
            canRestrictTargets = false;
          }
        }
        if (canRestrictTargets) {
          TypeDetails td = focus.copy();
          if (td.getTargets() != null) {
            td.getTargets().clear();
          }
          for (String t : targets) {
            td.addTarget(t);
          }
          return td;
        } else {
          return focus;
        }
      } else {
        return focus;
      }
    case Select : 
      return paramTypes.get(0);
    case All : 
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Repeat : 
      return paramTypes.get(0); 
    case Aggregate : 
      return anything(focus.getCollectionStatus());
    case Item : {
      checkOrdered(context, focus, "item", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      return focus.toSingleton(); 
    }
    case As : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      String tn = checkType(context, focus, exp);
      TypeDetails td = new TypeDetails(CollectionStatus.SINGLETON, tn);
      if (td.typesHaveTargets()) {
        td.addTargets(focus.getTargets());
      }
      return td;
    }
    case OfType : { 
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      String tn = checkType(context, focus, exp);
      TypeDetails td = new TypeDetails(CollectionStatus.SINGLETON, tn);
      if (td.typesHaveTargets()) {
        td.addTargets(focus.getTargets());
      }
      return td;
    }
    case Type : { 
      boolean s = false;
      boolean c = false;
      for (ProfiledType pt : focus.getProfiledTypes()) {
        s = s || pt.isSystemType();
        c = c || !pt.isSystemType();
      }
      if (s && c) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_SimpleTypeInfo, TypeDetails.FP_ClassInfo);
      } else if (s) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_SimpleTypeInfo);
      } else {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_ClassInfo);
      }
    }
    case Is : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case Single :
      return focus.toSingleton();
    case First : {
      checkOrdered(context, focus, "first", exp);
      return focus.toSingleton();
    }
    case Last : {
      checkOrdered(context, focus, "last", exp);
      return focus.toSingleton();
    }
    case Tail : {
      checkOrdered(context, focus, "tail", exp);
      return focus;
    }
    case Skip : {
      checkOrdered(context, focus, "skip", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      return focus;
    }
    case Take : {
      checkOrdered(context, focus, "take", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      return focus;
    }
    case Union : {
      return focus.union(paramTypes.get(0));
    }
    case Combine : {
      return focus.union(paramTypes.get(0));
    }
    case Intersect : {
      return focus.intersect(paramTypes.get(0));
    }
    case Exclude : {
      return focus;
    }
    case Iif : {
      TypeDetails types = new TypeDetails(null);
      checkSingleton(context, focus, "iif", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean));
      types.update(paramTypes.get(1));
      if (paramTypes.size() > 2) {
        types.update(paramTypes.get(2));
      }
      return types;
    }
    case Lower : {
      checkContextString(context, focus, "lower", exp, true);
      checkSingleton(context, focus, "lower", exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String); 
    }
    case Upper : {
      checkContextString(context, focus, "upper", exp, true);
      checkSingleton(context, focus, "upper", exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String); 
    }
    case ToChars : {
      checkContextString(context, focus, "toChars", exp, true);
      checkSingleton(context, focus, "toChars", exp);
      return new TypeDetails(CollectionStatus.ORDERED, TypeDetails.FP_String); 
    }
    case IndexOf : {
      checkContextString(context, focus, "indexOf", exp, true);
      checkSingleton(context, focus, "indexOf", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer); 
    }
    case Substring : {
      checkContextString(context, focus, "subString", exp, true);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String); 
    }
    case StartsWith : {
      checkContextString(context, focus, "startsWith", exp, true);
      checkSingleton(context, focus, "startsWith", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case EndsWith : {
      checkContextString(context, focus, "endsWith", exp, true);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case Matches : {
      checkContextString(context, focus, "matches", exp, true);
      checkSingleton(context, focus, "matches", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case MatchesFull : {
      checkContextString(context, focus, "matches", exp, true);
      checkSingleton(context, focus, "matches", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean); 
    }
    case ReplaceMatches : {
      checkContextString(context, focus, "replaceMatches", exp, true);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String); 
    }
    case Contains : {
      checkContextString(context, focus, "contains", exp, true);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    }
    case Replace : {
      checkContextString(context, focus, "replace", exp, true);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    }
    case Length : { 
      checkContextPrimitive(context, focus, "length", false, exp);
      checkSingleton(context, focus, "length", exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);
    }
    case Children : 
      return childTypes(context.frame, focus, "*", exp, context.getExecutionLimits());
    case Descendants : 
      return childTypes(context.frame, focus, "**", exp, context.getExecutionLimits());
    case MemberOf : {
      checkContextCoded(context, focus, "memberOf", exp);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    }
    case Trace : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return focus; 
    }
    case DefineVariable : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.UNORDERED, TypeDetails.FP_String));
      // set the type of the variable
      // Actually evaluate the value of the first parameter (to get the name of the variable if possible)
      // and if have that, set it into the context
      ExpressionNode p = exp.getParameters().get(0);
      if (p.getKind() == Kind.Constant && p.getConstant() != null) {
        String varName = exp.getParameters().get(0).getConstant().primitiveValue();
        if (varName != null) {
          if (paramTypes.size() > 1)
            context.setDefinedVariable(varName, paramTypes.get(1));
          else
            context.setDefinedVariable(varName, focus);
        }
      } else {
        // this variable is not a constant, so we can't analyze what name it could have
      }
      return focus; 
    }
    case Check : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return focus; 
    }
    case Today : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);
    case Now : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);
    case Resolve : {
      checkContextReference(context, focus, "resolve", exp);
      return new TypeDetails(focus.getCollectionStatus(), "Resource"); 
    }
    case Extension : {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      ExpressionNode p = exp.getParameters().get(0);
      if (p.getKind() == Kind.Constant && p.getConstant() != null) {
        String url = exp.getParameters().get(0).getConstant().primitiveValue();
        if (!Utilities.isAbsoluteUrl(url) && focus.hasType("Extension")) {
          TypeDetails res = new TypeDetails(CollectionStatus.ORDERED);
          List<String> profiles = focus.getProfiles("Extension");
          if (profiles != null) {
            for (String pt : profiles) {
              String extn = pt.contains("#") ? pt.substring(0, pt.indexOf("#")) : pt;
              String subExtn = pt.contains("#") ? pt.substring(0, pt.indexOf("#")) : null;
              StructureDefinition sd = profileUtilities.findProfileStr(extn, null); // source doesn't matter looking up extensions
              if (sd != null) {
                String id = subExtn == null ? "Extension.extension:"+url : subExtn+".extension:"+url;
                ElementDefinition ed = sd.getSnapshot().getElementById(id);
                if (ed != null) {
                  res.addType("Extension", sd.getUrl()+"#"+id);
                }
              }
            }
          }
          if (res.isEmpty()) {
            context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_UNKNOWN_EXTENSION, url), I18nConstants.FHIRPATH_UNKNOWN_EXTENSION));
          } else {
            return res;
          }
        } else {
          ExtensionDefinition ed = findExtensionDefinition(focus, url);
          if (ed != null) {
            return new TypeDetails(CollectionStatus.ORDERED, new ProfiledType(ed.sd.getUrl()));
          } else {
            context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_UNKNOWN_EXTENSION, url), I18nConstants.FHIRPATH_UNKNOWN_EXTENSION));
          }
        }
        return new TypeDetails(CollectionStatus.ORDERED, "Extension");
      }
      // the url isn't a constant, so which extensions isn't known, but they are extensions
      return new TypeDetails(CollectionStatus.ORDERED, "Extension");
    }
    case AnyTrue: 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case AllTrue: 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case AnyFalse: 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case AllFalse: 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case HasValue : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case HtmlChecks1 : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case HtmlChecks2 : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Comparable : 
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    case Encode:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case Decode:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case Escape:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case Unescape:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case Trim:
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case Split:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.ORDERED, TypeDetails.FP_String);
    case Join:
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    case ToInteger : {
      checkContextPrimitive(context, focus, "toInteger", true, exp);
      checkSingleton(context, focus, "toInteger", exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);
    }
    case ToDecimal : {
      checkContextPrimitive(context, focus, "toDecimal", true, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);
    }
    case ToString : {
      checkContextPrimitive(context, focus, "toString", true, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String);
    }
    case ToQuantity : {
      checkContextPrimitive(context, focus, "toQuantity", true, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Quantity);
    }
    case ToBoolean : {
      checkContextPrimitive(context, focus, "toBoolean", false, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    }
    case ToDate : {
      checkContextPrimitive(context, focus, "toDate", false, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);
    }
    case ToDateTime : {
      checkContextPrimitive(context, focus, "ToDateTime", false, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);
    }
    case ToTime : {
      checkContextPrimitive(context, focus, "ToTime", false, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Time);
    }
    case ConvertsToString : 
    case ConvertsToQuantity :{
      checkContextPrimitive(context, focus, exp.getFunction().toCode(), true, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    } 
    case ConvertsToInteger : 
    case ConvertsToDecimal : 
    case ConvertsToDateTime : 
    case ConvertsToDate : 
    case ConvertsToTime : 
    case ConvertsToBoolean : {
      checkContextPrimitive(context, focus, exp.getFunction().toCode(), false, exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
    }
    case ConformsTo: {
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);       
    }
    case Abs : {
      checkContextNumerical(context, focus, "abs", exp);
      return new TypeDetails(CollectionStatus.SINGLETON, focus.getTypes());       
    }
    case Sort :
      return new TypeDetails(CollectionStatus.ORDERED, focus.getTypes());       
    case Coalesce : {
      TypeDetails types = new TypeDetails(null);
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes);
      for (var t : paramTypes) {
        types.update(t);
      }
      return types;
    }
    case Truncate :
    case Floor : 
    case Ceiling : {
      checkContextDecimal(context, focus, exp.getFunction().toCode(), exp);
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);       
    }  

    case Round :{
      checkContextDecimal(context, focus, "round", exp);
      if (paramTypes.size() > 0) {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      }
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);       
    } 

    case Exp : 
    case Ln : 
    case Sqrt : {
      checkContextNumerical(context, focus, exp.getFunction().toCode(), exp);      
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);       
    }
    case Log :  {
      checkContextNumerical(context, focus, exp.getFunction().toCode(), exp);      
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_NUMBERS));
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);       
    }
    case Power : {
      checkContextNumerical(context, focus, exp.getFunction().toCode(), exp);      
      checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_NUMBERS));
      return new TypeDetails(CollectionStatus.SINGLETON, focus.getTypes());       
    }

    case LowBoundary:
    case HighBoundary: {
      checkContextContinuous(context, focus, exp.getFunction().toCode(), exp, true);      
      if (paramTypes.size() > 0) {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer));
      }
      if ((focus.hasType("date") || focus.hasType("datetime") || focus.hasType("instant"))) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal, TypeDetails.FP_DateTime);       
      } else if ((focus.hasType("time"))) {
          return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Time, TypeDetails.FP_Time);       
      } else if (focus.hasType("decimal") || focus.hasType("integer")) {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Decimal);       
      } else {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_DateTime);       
      }
    }
    case Precision: {
      checkContextContinuous(context, focus, exp.getFunction().toCode(), exp, false);      
      return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer);       
    }
      case hasTemplateIdOf: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
      }
      case Debug: {
        return focus;
      }
      case Section: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.ORDERED, TypeDetails.FHIR_NS+"Composition#Composition.section");
      }
      case Entry: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.ORDERED, "Resource");
      }
      case EntryIn: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Integer, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.ORDERED, "Resource");
      }
      case Resources: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.ORDERED, documentResourceType(exp, 2));
      }
      case ResourcesIn: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
        return new TypeDetails(CollectionStatus.ORDERED, documentResourceType(exp, 1));
      }
      case SameSubject: {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
      }
      case IsKnown:
      case HasData: {
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
      }
      case HasCoding: {
        checkParamTypes(context, exp, exp.getFunction().toCode(), paramTypes, new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String), new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String),
          new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_String));
        if (!focus.hasNoTypes() && !focus.hasType(worker, "Coding") && !focus.hasType(worker, "CodeableConcept")) {
          throw makeException(context.frame, exp, I18nConstants.FHIRPATH_DOC_CODING_ONLY, exp.getFunction().toCode(), focus.describe());
        }
        return new TypeDetails(CollectionStatus.SINGLETON, TypeDetails.FP_Boolean);
      }
    case Custom : {
      return hostServices.checkFunction(this, context.appInfo,exp.getName(), focus, paramTypes);
    }
    default:
      break;
    }
    throw new Error("not Implemented yet");
  }

  private ExtensionDefinition findExtensionDefinition(TypeDetails focus, String url) {
    if (Utilities.isAbsoluteUrl(url)) {
      StructureDefinition sd = profileUtilities.findProfileStr(url, null);
      if (sd == null) {
        return null;
      } else {
        return new ExtensionDefinition(true, sd, sd.getSnapshot().getElementFirstRep());
      }
    }
    StructureDefinition sd = profileUtilities.findProfileStr(focus.getType(), null);
    if (sd != null) {
      for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
        if (ed.hasFixed() && url.equals(ed.getFixed().primitiveValue())) {
          return new ExtensionDefinition(false, sd, ed);
        }
      }
    }
    return null;
  }

  private String checkType(ExecutionTypeContext context, TypeDetails focus, ExpressionNode exp) {
    String tn;
    if (exp.getParameters().get(0).getInner() != null) {
      tn = exp.getParameters().get(0).getName()+"."+exp.getParameters().get(0).getInner().getName();
    } else {
      tn = exp.getParameters().get(0).getName();
    }
    // resolved as is, as and ofType resolve it (resolveTypeName): an unknown name is left as a FHIR type name
    String rtn = resolveTypeName(context.frame, tn);
    tn = rtn != null ? rtn : tn.contains(".") ? tn : "FHIR." + tn;
    if (tn.startsWith("System.")) {
      tn = TypeDetails.FP_NS + tn; // as TypeDetails names System types (http://hl7.org/fhirpath/System.String)
    } else if (tn.startsWith("FHIR.")) {
      tn = Utilities.pathURL(Constants.NS_FHIR_ROOT, "StructureDefinition", tn.substring(5));
    } else if (tn.startsWith("CDA.")) {
      tn = Utilities.pathURL(Constants.NS_CDA_ROOT, "StructureDefinition", tn.substring(4));
    }
    
    if (typeCastIsImpossible(focus, tn)) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_OFTYPE_IMPOSSIBLE, focus.describeMin(), tn, exp.toString()), I18nConstants.FHIRPATH_OFTYPE_IMPOSSIBLE));
    }
    return tn;
  }

  private boolean typeCastIsImpossible(TypeDetails focus, String tn) {
    for (ProfiledType pt : focus.getProfiledTypes()) {
      if (!pt.hasProfiles()) { // get back to this later
        String purl = tn;
        while (purl != null && !purl.equals(pt.getUri())) {
          StructureDefinition sd = profileUtilities.findProfileStr(purl, null); // #TODO: fix up TypeDetails to track down the soruce of the profiled Types
          purl = sd == null ? null : sd.getBaseDefinitionNoVersion();
        }
        if (purl != null) {
          return false;
        }
      }
    }
    return !focus.hasType(tn);
  }

  private boolean hasExpressionParameter(ExpressionNode exp) {
    if (exp.getFunction() == Function.Sort) {
      return true;
    }
    if (exp.getFunction() == Function.Iif) {
      return true;
    }
    
    if (exp.getFunction() == Function.Where || exp.getFunction() == Function.Exists || exp.getFunction() == Function.All || exp.getFunction() == Function.Select || exp.getFunction() == Function.Repeat || exp.getFunction() == Function.Aggregate)
      return true;
    Set<Function> functionsWithExpressionParameter = Set.of(Function.Trace, Function.DefineVariable);
    if (functionsWithExpressionParameter.contains(exp.getFunction()))
      return true;
    return false;
  }


  /**
   * The types the parameter of subsetOf() or supersetOf() can have: the types of the focus, and the System types they
   * are (a code is a System.String). The items are compared with FHIRPath equality, which compares them as those, so
   * Patient.gender.supersetOf('male') is as good as 'male'.subsetOf(Patient.gender)
   */
  private TypeDetails comparableTypes(TypeDetails focus) {
    TypeDetails res = focus.copy();
    for (String t : focus.getTypes()) {
      for (String st : new String[] {TypeDetails.FP_String, TypeDetails.FP_Boolean, TypeDetails.FP_Integer, TypeDetails.FP_Decimal,
          TypeDetails.FP_DateTime, TypeDetails.FP_Time, TypeDetails.FP_Quantity}) {
        if (new TypeDetails(CollectionStatus.SINGLETON, st).hasType(worker, t)) {
          res.addType(new ProfiledType(st));
        }
      }
    }
    return res;
  }

  private void checkParamTypes(ExecutionTypeContext context, ExpressionNode expr, String funcName,List<TypeDetails> paramTypes, TypeDetails... typeSet) throws PathEngineException {
    int i = 0;
    for (TypeDetails pt : typeSet) {
      if (i == paramTypes.size()) {
        return;
      }
      TypeDetails actual = paramTypes.get(i);
      i++;
      for (String a : actual.getTypes()) {
        if (!pt.hasType(worker, a)) {
          throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, funcName, i, a, pt.toString());
        }
      }
      if (actual.getCollectionStatus() != CollectionStatus.SINGLETON && pt.getCollectionStatus() == CollectionStatus.SINGLETON) {
        context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_PARAMETER, funcName, i, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_PARAMETER));
      }
    }
  }

  private void checkSingleton(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (focus.getCollectionStatus() != CollectionStatus.SINGLETON) {
      context.frame.typeWarnings.add(new IssueMessage(worker.formatMessage(I18nConstants.FHIRPATH_COLLECTION_STATUS_CONTEXT, name, expr.toString()), I18nConstants.FHIRPATH_COLLECTION_STATUS_CONTEXT));
    }
  }

  private void checkOrdered(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (focus.getCollectionStatus() == CollectionStatus.UNORDERED) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_ORDERED_ONLY, name);
    }
  }

  private void checkContextReference(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (!focus.hasType(worker, "string") && !focus.hasType(worker, "uri") && !focus.hasType(worker, "url") && !focus.hasType(worker, "Reference") && !focus.hasType(worker, "canonical")) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_REFERENCE_ONLY, name, focus.describe());
    }
  }


  private void checkContextCoded(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (!focus.hasType(worker, "string") && !focus.hasType(worker, "code") && !focus.hasType(worker, "uri") && !focus.hasType(worker, "Coding") && !focus.hasType(worker, "CodeableConcept")) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CODED_ONLY, name, focus.describe());
    }
  }


  private void checkContextString(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr, boolean sing) throws PathEngineException {
    if (!focus.hasNoTypes() && !focus.hasType(worker, "string") && !focus.hasType(worker, "code") && !focus.hasType(worker, "uri") && !focus.hasType(worker, "url") && !focus.hasType(worker, "canonical") && !focus.hasType(worker, "id")) {
      throw makeException(context.frame, expr, sing ? I18nConstants.FHIRPATH_STRING_SING_ONLY : I18nConstants.FHIRPATH_STRING_ORD_ONLY, name, focus.describe());
    }
  }


  private void checkContextPrimitive(ExecutionTypeContext context, TypeDetails focus, String name, boolean canQty, ExpressionNode expr) throws PathEngineException {
    if (!focus.hasNoTypes()) {
      if (canQty) {
        if (!focus.hasType(analysis.primitiveTypes) && !focus.hasType("Quantity")) {
          throw makeExceptionPlural(context.frame, focus.getTypes().size(), expr, I18nConstants.FHIRPATH_PRIMITIVE_ONLY, name, focus.describe(), "Quantity, "+analysis.primitiveTypes.toString());
        }
      } else if (!focus.hasType(analysis.primitiveTypes)) {
        throw makeExceptionPlural(context.frame, focus.getTypes().size(), expr, I18nConstants.FHIRPATH_PRIMITIVE_ONLY, name, focus.describe(), analysis.primitiveTypes.toString());
      }
    }
  }

  private void checkContextNumerical(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (!focus.hasNoTypes() && !focus.hasType("integer")  && !focus.hasType("decimal") && !focus.hasType("Quantity")) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NUMERICAL_ONLY, name, focus.describe());
    }    
  }

  private void checkContextDecimal(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr) throws PathEngineException {
    if (!focus.hasNoTypes() && !focus.hasType("decimal") && !focus.hasType("integer")) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_DECIMAL_ONLY, name, focus.describe());
    }    
  }

  private void checkContextContinuous(ExecutionTypeContext context, TypeDetails focus, String name, ExpressionNode expr, boolean allowInteger) throws PathEngineException {
    if (!focus.hasNoTypes() && !focus.hasType("decimal") && !focus.hasType("date") && !focus.hasType("dateTime") && !focus.hasType("time") && !focus.hasType("Quantity") && !(allowInteger && focus.hasType("integer"))) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CONTINUOUS_ONLY, name, focus.describe());
    }    
  }

  private TypeDetails childTypes(FHIRPathEvaluationFrame frame, TypeDetails focus, String mask, ExpressionNode expr, org.hl7.fhir.utilities.ExecutionLimits limits) throws PathEngineException, DefinitionException {
    TypeDetails result = new TypeDetails(CollectionStatus.UNORDERED);
    for (String f : focus.getTypes()) {
      getChildTypesByName(frame, f, mask, result, expr, null, null, limits);
    }
    return result;
  }

  private TypeDetails anything(CollectionStatus status) {
    return new TypeDetails(status, analysis.allTypes.keySet());
  }

  //	private boolean isPrimitiveType(String s) {
  //		return s.equals("boolean") || s.equals("integer") || s.equals("decimal") || s.equals("base64Binary") || s.equals("instant") || s.equals("string") || s.equals("uri") || s.equals("date") || s.equals("dateTime") || s.equals("time") || s.equals("code") || s.equals("oid") || s.equals("id") || s.equals("unsignedInt") || s.equals("positiveInt") || s.equals("markdown");
  //	}

  private List<Base> evaluateFunction(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    switch (exp.getFunction()) {
    case Empty : return funcEmpty(context, focus, exp);
    case Not : return funcNot(context, focus, exp);
    case Exists : return funcExists(context, focus, exp);
    case SubsetOf : return funcSubsetOf(context, focus, exp);
    case SupersetOf : return funcSupersetOf(context, focus, exp);
    case IsDistinct : return funcIsDistinct(context, focus, exp);
    case Distinct : return funcDistinct(context, focus, exp);
    case Count : return funcCount(context, focus, exp);
    case Where : return funcWhere(context, focus, exp);
    case Select : return funcSelect(context, focus, exp);
    case All : return funcAll(context, focus, exp);
    case Repeat : return funcRepeat(context, focus, exp);
    case Aggregate : return funcAggregate(context, focus, exp);
    case Item : return funcItem(context, focus, exp);
    case As : return funcAs(context, focus, exp);
    case OfType : return funcOfType(context, focus, exp);
    case Type : return funcType(context, focus, exp);
    case Is : return funcIs(context, focus, exp);
    case Single : return funcSingle(context, focus, exp);
    case First : return funcFirst(context, focus, exp);
    case Last : return funcLast(context, focus, exp);
    case Tail : return funcTail(context, focus, exp);
    case Skip : return funcSkip(context, focus, exp);
    case Take : return funcTake(context, focus, exp);
    case Union : return funcUnion(context, focus, exp);
    case Combine : return funcCombine(context, focus, exp);
    case Intersect : return funcIntersect(context, focus, exp);
    case Exclude : return funcExclude(context, focus, exp);
    case Iif : return funcIif(context, focus, exp);
    case Lower : return funcLower(context, focus, exp);
    case Upper : return funcUpper(context, focus, exp);
    case ToChars : return funcToChars(context, focus, exp);
    case IndexOf : return funcIndexOf(context, focus, exp);
    case Substring : return funcSubstring(context, focus, exp);
    case StartsWith : return funcStartsWith(context, focus, exp);
    case EndsWith : return funcEndsWith(context, focus, exp);
    case Matches : return funcMatches(context, focus, exp);
    case MatchesFull : return funcMatchesFull(context, focus, exp);
    case ReplaceMatches : return funcReplaceMatches(context, focus, exp);
    case Contains : return funcContains(context, focus, exp);
    case Replace : return funcReplace(context, focus, exp);
    case Length : return funcLength(context, focus, exp);
    case Children : return funcChildren(context, focus, exp);
    case Descendants : return funcDescendants(context, focus, exp);
    case MemberOf : return funcMemberOf(context, focus, exp);
    case Trace : return funcTrace(context, focus, exp);
    case DefineVariable : return funcDefineVariable(context, focus, exp);
    case Check : return funcCheck(context, focus, exp);
    case Today : return funcToday(context, focus, exp);
    case Now : return funcNow(context, focus, exp);
    case Resolve : return funcResolve(context, focus, exp);
    case Extension : return funcExtension(context, focus, exp);
    case AnyFalse: return funcAnyFalse(context, focus, exp);
    case AllFalse: return funcAllFalse(context, focus, exp);
    case AnyTrue: return funcAnyTrue(context, focus, exp);
    case AllTrue: return funcAllTrue(context, focus, exp);
    case HasValue : return funcHasValue(context, focus, exp);
    case Encode : return checkLengths(context, exp, funcEncode(context, focus, exp));
    case Decode : return funcDecode(context, focus, exp);
    case Escape : return checkLengths(context, exp, funcEscape(context, focus, exp));
    case Unescape : return checkLengths(context, exp, funcUnescape(context, focus, exp));
    case Trim : return funcTrim(context, focus, exp);
    case Split : return funcSplit(context, focus, exp);
    case Join : return funcJoin(context, focus, exp); 
    case HtmlChecks1 : return funcHtmlChecks1(context, focus, exp);
    case HtmlChecks2 : return funcHtmlChecks2(context, focus, exp);
    case Comparable : return funcComparable(context, focus, exp);
    case ToInteger : return funcToInteger(context, focus, exp);
    case ToDecimal : return funcToDecimal(context, focus, exp);
    case ToString : return funcToString(context, focus, exp);
    case ToBoolean : return funcToBoolean(context, focus, exp);
    case ToQuantity : return funcToQuantity(context, focus, exp);
    case ToDate : return funcToDate(context, focus, exp);
    case ToDateTime : return funcToDateTime(context, focus, exp);
    case ToTime : return funcToTime(context, focus, exp);
    case ConvertsToInteger : return funcIsInteger(context, focus, exp);
    case ConvertsToDecimal : return funcIsDecimal(context, focus, exp);
    case ConvertsToString : return funcIsString(context, focus, exp);
    case ConvertsToBoolean : return funcIsBoolean(context, focus, exp);
    case ConvertsToQuantity : return funcIsQuantity(context, focus, exp);
    case ConvertsToDateTime : return funcIsDateTime(context, focus, exp);
    case ConvertsToDate : return funcIsDate(context, focus, exp);
    case ConvertsToTime : return funcIsTime(context, focus, exp);
    case ConformsTo : return funcConformsTo(context, focus, exp);
    case Round : return funcRound(context, focus, exp); 
    case Sqrt : return funcSqrt(context, focus, exp); 
    case Abs : return funcAbs(context, focus, exp); 
    case Ceiling : return funcCeiling(context, focus, exp); 
    case Exp : return funcExp(context, focus, exp); 
    case Floor : return funcFloor(context, focus, exp); 
    case Ln : return funcLn(context, focus, exp); 
    case Log : return funcLog(context, focus, exp); 
    case Power : return funcPower(context, focus, exp); 
    case Truncate : return funcTruncate(context, focus, exp);
    case Sort : return funcSort(context, focus, exp);
    case Coalesce: return funcCoalesce(context, focus, exp);
    case LowBoundary : return funcLowBoundary(context, focus, exp);
    case HighBoundary : return funcHighBoundary(context, focus, exp);
    case Precision : return funcPrecision(context, focus, exp);
    case hasTemplateIdOf: return funcHasTemplateIdOf(context, focus, exp);
      case Debug: return funcDebug(context, focus, exp);
      case Section: return funcSection(context, focus, exp);
      case Entry: return funcEntry(context, focus, exp);
      case EntryIn: return funcEntryIn(context, focus, exp);
      case Resources: return funcResources(context, focus, exp);
      case ResourcesIn: return funcResourcesIn(context, focus, exp);
      case SameSubject: return funcSameSubject(context, focus, exp);
      case HasCoding: return funcHasCoding(context, focus, exp);
      case IsKnown: return funcIsKnown(context, focus, exp);
      case HasData: return funcHasData(context, focus, exp);


    case Custom: { 
      List<List<Base>> params = new ArrayList<List<Base>>();
      if (hostServices.paramIsType( exp.getName(), 0)) {
        if (exp.getParameters().size() > 0) {
          String tn;
          if (exp.getParameters().get(0).getInner() != null) {
            tn = exp.getParameters().get(0).getName()+"."+exp.getParameters().get(0).getInner().getName();
          } else {
            tn = "FHIR."+exp.getParameters().get(0).getName();
          }
          List<Base> p = new ArrayList<>();
          p.add(new CodeType(tn));
          params.add(p);
        }
      } else {
        for (ExpressionNode p : exp.getParameters()) {
          params.add(execute(context, baseToList(context.thisItem), p, true));
        }
      }
      return hostServices.executeFunction(this, context.appInfo, context.frame, focus, exp.getName(), params);
    }
    default:
      throw new Error("not Implemented yet");
    }
  }

  private List<Base> funcHasTemplateIdOf(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    StructureDefinition sd = this.profileUtilities.findProfileStr(sw, null); // no source for tracking CDA refs
    if (focus.size() == 1 && sd != null) {
      boolean found = false;
      for (Identifier id : sd.getIdentifierList()) {
        if (id.getValue().startsWith("urn:hl7ii:")) {   
          String[] p = id.getValue().split("\\:");
          if (p.length == 4) {
            found = found || hasTemplateId(focus.get(0), p[2], p[3]);
          }
        } else if (id.getValue().startsWith("urn:oid:")) {
          found = found || hasTemplateId(focus.get(0), id.getValue().substring(8));          
        }
      }
      result.add(new BooleanType(found).noExtensions());
    }
    return result;
  }

  private boolean hasTemplateId(Base base, String rv) {
    List<Base> templateIds = base.getChildValues("templateId", false);
    for (Base templateId : templateIds) {
      Base root = templateId.getSingleChildValue("root", false);
      Base extension = templateId.getSingleChildValue("extension", false);
      if (extension == null && root != null && rv.equals(root.primitiveValue())) {
        return true;
      }
    }    
    return false;
  }

  private boolean hasTemplateId(Base base, String rv, String ev) {
    List<Base> templateIds = base.getChildValues("templateId", false);
    for (Base templateId : templateIds) {
      Base root = templateId.getSingleChildValue("root", false);
      Base extension = templateId.getSingleChildValue("extension", false);
      if (extension != null && ev.equals(extension.primitiveValue()) && root != null && rv.equals(root.primitiveValue())) {
        return true;
      }
    }    
    return false;
  }
  
  private List<Base> funcSqrt(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "sqrt", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(Math.sqrt(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "sqrt", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }


  /** The integer that the text is, or null if it isn't one that fits an Integer */
  private static Integer asInt(String s) {
    try {
      return s == null ? null : Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Whether the text is an integer as FHIRPath writes one: an optional sign, and digits (0-9 only) */
  private static boolean isIntegerText(String s) {
    return isNumberText(s, false);
  }

  /** Whether the text is a decimal as FHIRPath writes one: an optional sign, digits, and optionally . and digits. No exponent */
  private static boolean isDecimalText(String s) {
    return isNumberText(s, true);
  }

  private static boolean isNumberText(String s, boolean fraction) {
    if (s == null) {
      return false;
    }
    int i = s.startsWith("+") || s.startsWith("-") ? 1 : 0;
    int digits = 0;
    while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
      i++;
      digits++;
    }
    if (digits == 0) {
      return false;
    }
    if (fraction && i < s.length() && s.charAt(i) == '.') {
      i++;
      digits = 0;
      while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
        i++;
        digits++;
      }
      if (digits == 0) {
        return false;
      }
    }
    return i == s.length();
  }

  /** What toBoolean() makes of a string (the table in the specification), or null */
  private static Boolean stringToBoolean(String s) {
    if (s == null) {
      return null;
    }
    String v = s.toLowerCase(java.util.Locale.ROOT);
    if (Utilities.existsInList(v, "true", "t", "yes", "y", "1", "1.0")) {
      return true;
    } else if (Utilities.existsInList(v, "false", "f", "no", "n", "0", "0.0")) {
      return false;
    } else {
      return null;
    }
  }

  /**
   * The item as one of the classes that the conversion functions test for (BooleanType, IntegerType and so on), so
   * that a value in a resource that is being validated (an Element) is converted as a literal of its type is, and
   * as the same value in the generated classes is. Anything else is returned as it is
   */
  private Base asSystemPrimitive(Base item) {
    if (item == null || !item.isPrimitive() || item.primitiveValue() == null) {
      return item;
    }
    String v = item.primitiveValue();
    try {
      if (item.hasType("boolean")) {
        return item instanceof BooleanType ? item : new BooleanType(v).noExtensions();
      } else if (item.hasType("integer", "unsignedInt", "positiveInt")) {
        return item instanceof IntegerType ? item : new IntegerType(v).noExtensions();
      } else if (item.hasType("decimal")) {
        return item instanceof DecimalType || !isNormalSizeDecimal(v) ? item : new DecimalType(v).noExtensions();
      } else if (item.hasType("date")) {
        return item instanceof DateType ? item : new DateType(v).noExtensions();
      } else if (item.hasType("dateTime", "instant")) {
        return item instanceof DateTimeType ? item : new DateTimeType(v).noExtensions();
      } else if (item.hasType("time")) {
        return item instanceof TimeType ? item : new TimeType(v).noExtensions();
      } else if (item.hasType(FHIR_TYPES_STRING)) {
        return item instanceof StringType ? item : new StringType(v).noExtensions();
      }
    } catch (Exception e) {
      // not a value of its type: left as it is
    }
    return item;
  }

  /** The focus of a conversion function, with a single item as asSystemPrimitive() has it */
  private List<Base> asSystemPrimitives(List<Base> focus) {
    if (focus.size() != 1) {
      return focus;
    }
    Base item = asSystemPrimitive(focus.get(0));
    return item == focus.get(0) ? focus : new ArrayList<Base>(Arrays.asList(item));
  }

  private List<Base> funcAbs(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "abs", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Integer whole = base.hasType("integer", "unsignedInt", "positiveInt") ? asInt(base.primitiveValue()) : null;
      if (whole != null && whole != Integer.MIN_VALUE) {
        // the absolute value of an Integer is an Integer
        result.add(new IntegerType(Math.abs(whole)).noExtensions());
        return result;
      }
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(Math.abs(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }
    } else if (base.hasType("Quantity")) {
      Quantity qty = makeQuantity(base);
      result.add(qty.copy(Base.COPY_NOTHING).setValue(qty.getValue().abs()));
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "abs", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }


  private List<Base> funcCeiling(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "ceiling", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Double d = Double.parseDouble(base.primitiveValue());
      try {result.add(new IntegerType((int) Math.ceil(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "ceiling", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }

  private List<Base> funcFloor(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "floor", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new IntegerType((int) Math.floor(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "floor", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }


  private List<Base> funcExp(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() > 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "exp", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(Math.exp(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }

    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "exp", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;  
  }


  private List<Base> funcLn(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "ln", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(Math.log(d)).noExtensions());
      } catch (Exception e) {
        // just return nothing
      }        
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "ln", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }


  private List<Base> funcLog(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "log", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
      if (n1.size() == 0) {
        // no base, so we just return nothing (as per the spec)
        return new ArrayList<Base>();
      }
      if (n1.size() != 1) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "log", "0", "Multiple Values", "integer or decimal");
      }
      Double e = Double.parseDouble(n1.get(0).primitiveValue());
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(customLog(e, d)).noExtensions());
      } catch (Exception ex) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "log", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }

  private static double customLog(double base, double logNumber) {
    return Math.log(logNumber) / Math.log(base);
  }

  private List<Base> funcPower(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "power", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
      if (n1.size() == 0) {
        // no base, so we just return nothing (as per the spec)
        return new ArrayList<Base>();
      }
      if (n1.size() != 1) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "power", "0", "Multiple Values", "integer or decimal");
      }
      Integer whole = base.hasType("integer", "unsignedInt", "positiveInt") ? asInt(base.primitiveValue()) : null;
      Integer wholeExp = n1.get(0).hasType("integer", "unsignedInt", "positiveInt") ? asInt(n1.get(0).primitiveValue()) : null;
      if (whole != null && wholeExp != null && wholeExp >= 0) {
        // an Integer to the power of an Integer is an Integer (if it is too big for one: no result)
        if (whole == 0 || whole == 1 || whole == -1) {
          // these never get too big, whatever the exponent: the sign of -1 goes by whether the exponent is odd
          int r = whole == 0 ? (wholeExp == 0 ? 1 : 0) : (whole == 1 || wholeExp % 2 == 0) ? 1 : -1;
          result.add(new IntegerType(r).noExtensions());
        } else {
          try {
            // (anything else to a power over 64 is too big, so the exponent needn't be any bigger than that)
            result.add(new IntegerType(java.math.BigInteger.valueOf(whole).pow(Math.min(wholeExp, 64)).intValueExact()).noExtensions());
          } catch (ArithmeticException ex) {
            // too big for an Integer: no result
          }
        }
        return result;
      }
      Double e = Double.parseDouble(n1.get(0).primitiveValue());
      Double d = Double.parseDouble(base.primitiveValue());
      try {
        result.add(new DecimalType(Math.pow(d, e)).noExtensions());
      } catch (Exception ex) {
        // just return nothing
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "power", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }

  private List<Base> funcTruncate(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "truncate", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      String s = base.primitiveValue();
      if (s.contains(".")) {
        s = s.substring(0, s.indexOf("."));
      }
      try {
        // through int, so that the value is normalised: '-0' is 0
        result.add(new IntegerType(Integer.parseInt(s)).noExtensions());
      } catch (NumberFormatException e) {
        // too big for an Integer: no result
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "truncate", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }

  private List<Base> funcLowBoundary(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return makeNull();
    }
    if (focus.size() > 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "lowBoundary", focus.size());
    }
    Integer precision = null;
    if (expr.getParameters().size() > 0) {
      List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
      if (n1.size() != 1) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "lowBoundary", "0", "Multiple Values", "integer");
      }
      precision = Integer.parseInt(n1.get(0).primitiveValue());
    }
    
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    
    if (base.hasType("decimal")) {
      if ((precision == null || (precision >= 0 && precision < 17)) && isNormalSizeDecimal(base)) {
        result.add(new DecimalType(Utilities.lowBoundaryForDecimal(base.primitiveValue(), precision == null ? 8 : precision)).noExtensions());
      }
    } else if (base.hasType("integer")) {
      if (precision == null || (precision >= 0 && precision < 17)) {
        result.add(new DecimalType(Utilities.lowBoundaryForDecimal(base.primitiveValue(), precision == null ? 8 : precision)).noExtensions());
      }
    } else if (base.hasType("date")) {
      result.add(dateBoundary(context, expr, DateTimeUtil.lowBoundaryForDate(base.primitiveValue(), precision == null ? 8 : precision)));
    } else if (base.hasType("dateTime")) {
      result.add(dateBoundary(context, expr, DateTimeUtil.lowBoundaryForDate(base.primitiveValue(), precision == null ? 17 : precision)));
    } else if (base.hasType("time")) {
      result.add(new TimeType(DateTimeUtil.lowBoundaryForTime(base.primitiveValue(), precision == null ? 9 : precision)).noExtensions());
    } else if (base.hasType("Quantity")) {
      String value = getNamedValue(base, "value");
      if ((precision == null || (precision >= 0 && precision < 17)) && isNormalSizeDecimal(value)) {
        Base v = base.copy(Base.COPY_NOTHING);
        v.setProperty("value", new DecimalType(Utilities.lowBoundaryForDecimal(value, precision == null ? 8 : precision)));
        result.add(v);
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "lowBoundary", "(focus)", base.fhirType(), "decimal or date");
    }
    return result;
  }
  
  private List<Base> funcHighBoundary(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return makeNull();
    }
    if (focus.size() > 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "highBoundary", focus.size());
    }
    Integer precision = null;
    if (expr.getParameters().size() > 0) {
      List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
      if (n1.size() != 1) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "lowBoundary", "0", "Multiple Values", "integer");
      }
      precision = Integer.parseInt(n1.get(0).primitiveValue());
    }
    
    
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("decimal")) {
      if ((precision == null || (precision >= 0 && precision < 17)) && isNormalSizeDecimal(base)) {
        result.add(new DecimalType(Utilities.highBoundaryForDecimal(base.primitiveValue(), precision == null ? 8 : precision)).noExtensions());
      }
    } else if (base.hasType("integer")) {
      if (precision == null || (precision >= 0 && precision < 17)) {
        result.add(new DecimalType(Utilities.highBoundaryForDecimal(base.primitiveValue(), precision == null ? 8 : precision)).noExtensions());
      }
    } else if (base.hasType("date")) {
      result.add(dateBoundary(context, expr, DateTimeUtil.highBoundaryForDate(base.primitiveValue(), precision == null ? 8 : precision)));
    } else if (base.hasType("dateTime")) {
      result.add(dateBoundary(context, expr, DateTimeUtil.highBoundaryForDate(base.primitiveValue(), precision == null ? 17 : precision)));
    } else if (base.hasType("time")) {
      result.add(new TimeType(DateTimeUtil.highBoundaryForTime(base.primitiveValue(), precision == null ? 9 : precision)).noExtensions());
    } else if (base.hasType("Quantity")) {
      String value = getNamedValue(base, "value");
      if ((precision == null || (precision >= 0 && precision < 17)) && isNormalSizeDecimal(value)) {
        Base v = base.copy(Base.COPY_NOTHING);
        v.setProperty("value", new DecimalType(Utilities.highBoundaryForDecimal(value, precision == null ? 8 : precision)));
        result.add(v);
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "highBoundary", "(focus)", base.fhirType(), "decimal or date");
    }
    return result;
  }
  
  private List<Base> funcPrecision(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "highBoundary", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("decimal")) {
      result.add(new IntegerType(Utilities.getDecimalPrecision(base.primitiveValue())).noExtensions());
    } else if (base.hasType("date") || base.hasType("dateTime")) {
      result.add(new IntegerType(DateTimeUtil.getDatePrecision(base.primitiveValue())).noExtensions());
    } else if (base.hasType("time")) {
      result.add(new IntegerType(DateTimeUtil.getTimePrecision(base.primitiveValue())).noExtensions());
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "precision", "(focus)", base.fhirType(), "decimal or date");
    }
    return result;
  }

  private List<Base> funcRound(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    if (focus.size() == 0) {
      return new ArrayList<Base>();
    }
    if (focus.size() != 1) {
      throw makeExceptionPlural(context.frame, focus.size(), expr, I18nConstants.FHIRPATH_FOCUS, "round", focus.size());
    }
    Base base = focus.get(0);
    List<Base> result = new ArrayList<Base>();
    if (base.hasType("integer", "decimal", "unsignedInt", "positiveInt")) {
      int i = 0;
      if (expr.getParameters().size() == 1) {
        List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
        if (n1.size() != 1) {
          throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "round", "0", "Multiple Values", "integer");
        }
        i = precisionValue(n1.get(0).primitiveValue());
      }
      BigDecimal  d = new BigDecimal (base.primitiveValue());
      // the precision is how many digits there will be: a huge one is as bad as a huge decimal (GHSA-994m-hm9j-92v9)
      if (i >= 0 && i < MAX_DECIMAL_SIZE && isNormalSizeDecimal(d)) {
        result.add(new DecimalType(d.setScale(i, RoundingMode.HALF_UP)).noExtensions());
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_WRONG_PARAM_TYPE, "round", "(focus)", base.fhirType(), "integer or decimal");
    }
    return result;
  }

  private List<Base> funcDebug(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    String name = "<anonymous>";
    if (expr.getParameters().size() == 1) {
      List<Base> n1 = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
      if (!n1.isEmpty()) {
        name =convertToString(context.frame, n1);
      }
    }
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
    for (Base base : focus) {
      b.append(base.fhirType()+":"+convertToString(base));
    }
    log.info("Debug Point '"+name+"': "+b.toString());
    return focus;
  }

  // --- document functions: see DocumentFunctions --------------------------------------------

  /** the document functions, checking the run's limits as they go */
  private DocumentFunctions documentFunctions(ExecutionContext context, ExpressionNode expr) {
    return new DocumentFunctions(this, () -> checkLimits(context, expr, null), () -> checkLimitsNow(context, expr));
  }

  /** As checkLimits(), but reads the clock now: before a call to the host or the terminology server, which may take a while */
  private void checkLimitsNow(ExecutionContext context, ExpressionNode exp) {
    org.hl7.fhir.utilities.ExecutionLimits limits = context.getExecutionLimits();
    if (limits.isOutOfTimeNow()) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_TIMEOUT, limits.maxSeconds());
    }
  }

  /** the value of a parameter, or null if there aren't that many */
  private List<Base> docParam(ExecutionContext context, ExpressionNode expr, int index) {
    return expr.getParameters().size() > index ? execute(context, baseToList(context.thisItem), expr.getParameters().get(index), true) : null;
  }

  /** the values of all the parameters given */
  private List<List<Base>> docParams(ExecutionContext context, ExpressionNode expr) {
    List<List<Base>> result = new ArrayList<>();
    for (int i = 0; i < expr.getParameters().size(); i++) {
      result.add(docParam(context, expr, i));
    }
    return result;
  }

  /** a parameter's value from docParams(), or null if there aren't that many */
  private static List<Base> docParam(List<List<Base>> params, int index) {
    return params.size() > index ? params.get(index) : null;
  }

  /** the type resources() or resourcesIn() returns: the type parameter, when it's a literal */
  private String documentResourceType(ExpressionNode exp, int index) {
    if (exp.getParameters().size() > index) {
      ExpressionNode p = exp.getParameters().get(index);
      if (p.getKind() == Kind.Constant && p.getInner() == null && p.getConstant() != null && DocumentFunctions.isTypeName(p.getConstant().primitiveValue())
          && worker.getResourceNames().contains(p.getConstant().primitiveValue())) {
        return p.getConstant().primitiveValue();
      }
    }
    return "Resource";
  }

  private List<Base> funcSection(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    return df.section(focus, df.string(docParam(p, 0)), df.string(docParam(p, 1)),
      df.bounds("section", docParam(p, 2), docParam(p, 3), DocumentFunctions.Bounds.ONE));
  }

  private List<Base> funcEntry(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    return df.entry(context.appInfo, context.rootResource, context.focusResource, focus, df.string(docParam(p, 0)), df.string(docParam(p, 1)),
      df.bounds("entry", docParam(p, 2), docParam(p, 3), DocumentFunctions.Bounds.ANY));
  }

  private List<Base> funcEntryIn(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    String vs = df.valueSet("entryIn", docParam(p, 0));
    return df.entryIn(context.appInfo, context.frame.settings.terminologyServiceOptions, context.rootResource, context.focusResource, focus, "entryIn", vs,
      df.bounds("entryIn", docParam(p, 1), docParam(p, 2), DocumentFunctions.Bounds.ANY));
  }

  private List<Base> funcResources(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    return df.resources(context.rootResource, context.focusResource, focus, df.string(docParam(p, 0)), df.string(docParam(p, 1)),
      df.resourceType("resources", docParam(p, 2)));
  }

  private List<Base> funcResourcesIn(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    String vs = df.valueSet("resourcesIn", docParam(p, 0));
    return df.resourcesIn(context.appInfo, context.frame.settings.terminologyServiceOptions, context.rootResource, context.focusResource, focus, "resourcesIn", vs,
      df.resourceType("resourcesIn", docParam(p, 1)));
  }

  private List<Base> funcSameSubject(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    Boolean same = documentFunctions(context, expr).sameSubject(context.rootResource, context.focusResource, focus, docParam(context, expr, 0));
    return same == null ? new ArrayList<Base>() : makeBoolean(same);
  }

  private List<Base> funcIsKnown(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    Boolean known = documentFunctions(context, expr).isKnown(context.rootResource, context.focusResource, focus);
    return known == null ? new ArrayList<Base>() : makeBoolean(known);
  }

  private List<Base> funcHasData(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    Boolean has = documentFunctions(context, expr).hasData(context.rootResource, context.focusResource, focus);
    return has == null ? new ArrayList<Base>() : makeBoolean(has);
  }

  private List<Base> funcHasCoding(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<List<Base>> p = docParams(context, expr);
    if (DocumentFunctions.anyCollection(p)) {
      return new ArrayList<Base>();
    }
    DocumentFunctions df = documentFunctions(context, expr);
    Boolean has = df.hasCoding(focus, df.string(docParam(p, 0)), df.string(docParam(p, 1)), df.string(docParam(p, 2)));
    return has == null ? new ArrayList<Base>() : makeBoolean(has);
  }

  private static final char[] HEX_ARRAY = "0123456789ABCDEF".toCharArray();
  public static String bytesToHex(byte[] bytes) {
    char[] hexChars = new char[bytes.length * 2];
    for (int j = 0; j < bytes.length; j++) {
      int v = bytes[j] & 0xFF;
      hexChars[j * 2] = HEX_ARRAY[v >>> 4];
      hexChars[j * 2 + 1] = HEX_ARRAY[v & 0x0F];
    }
    return new String(hexChars);
  }

  public static byte[] hexStringToByteArray(String s) {
    int len = s.length();
    byte[] data = new byte[len / 2];
    for (int i = 0; i < len; i += 2) {
      data[i / 2] = (byte) ((Character.digit(s.charAt(i), 16) << 4) + Character.digit(s.charAt(i+1), 16));
    }
    return data;
  }

  private List<Base> funcEncode(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String param = nl.get(0).primitiveValue();

    List<Base> result = new ArrayList<Base>();

    if (focus.size() == 1 && focus.get(0).primitiveValue() != null) {
      String cnt = focus.get(0).primitiveValue();
      if ("hex".equals(param)) {
        result.add(new StringType(bytesToHex(cnt.getBytes(java.nio.charset.StandardCharsets.UTF_8))).noExtensions());        
      } else if ("base64".equals(param)) {
        Base64.Encoder enc = Base64.getEncoder();
        result.add(new StringType(enc.encodeToString(cnt.getBytes(java.nio.charset.StandardCharsets.UTF_8))).noExtensions());
      } else if ("urlbase64".equals(param)) {
        Base64.Encoder enc = Base64.getUrlEncoder();
        result.add(new StringType(enc.encodeToString(cnt.getBytes(java.nio.charset.StandardCharsets.UTF_8))).noExtensions());
      }
    }
    return result;	
  }

  private List<Base> funcDecode(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String param = nl.get(0).primitiveValue();

    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && focus.get(0).primitiveValue() != null) {
      String cnt = focus.get(0).primitiveValue();
      if ("hex".equals(param)) {
        result.add(new StringType(new String(hexStringToByteArray(cnt), java.nio.charset.StandardCharsets.UTF_8)).noExtensions());        
      } else if ("base64".equals(param)) {
        result.add(new StringType(new String(Utilities.decodeBase64(cnt, true), java.nio.charset.StandardCharsets.UTF_8)).noExtensions());
      } else if ("urlbase64".equals(param)) {
        Base64.Decoder enc = Base64.getUrlDecoder();
        result.add(new StringType(new String(enc.decode(cnt), java.nio.charset.StandardCharsets.UTF_8)).noExtensions());
      }
    }
    return result;  
  }

  private List<Base> funcEscape(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String param = nl.get(0).primitiveValue();

    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && focus.get(0).primitiveValue() != null) {
      String cnt = focus.get(0).primitiveValue();
      if ("html".equals(param)) {
        result.add(new StringType(Utilities.escapeXml(cnt)).noExtensions());        
      } else if ("json".equals(param)) {
        result.add(new StringType(Utilities.escapeJson(cnt)).noExtensions());        
      } else if ("url".equals(param)) {
        result.add(new StringType(Utilities.URLEncode(cnt)).noExtensions());        
      } else if ("md".equals(param)) {
        result.add(new StringType(MarkDownProcessor.makeStringSafeAsMarkdown(cnt)).noExtensions());        
      }
    }

    return result;  
  }

  private List<Base> funcUnescape(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String param = nl.get(0).primitiveValue();

    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && focus.get(0).primitiveValue() != null) {
      String cnt = focus.get(0).primitiveValue();
      if ("html".equals(param)) {
        result.add(new StringType(Utilities.unescapeXml(cnt)).noExtensions());        
      } else if ("json".equals(param)) {
        result.add(new StringType(Utilities.unescapeJson(cnt)).noExtensions());        
      } else if ("url".equals(param)) {
        result.add(new StringType(Utilities.URLDecode(cnt)).noExtensions());        
      } else if ("md".equals(param)) {
        result.add(new StringType(MarkDownProcessor.makeMarkdownForString(cnt)).noExtensions());        
      }
    }

    return result;  
  }

  private List<Base> funcTrim(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && focus.get(0).primitiveValue() != null) {
      String cnt = focus.get(0).primitiveValue();
      result.add(new StringType(cnt.trim()).noExtensions());
    }
    return result;  
  }

  private List<Base> funcSplit(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String param = nl.get(0).primitiveValue();

    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1) {
      String cnt = focus.get(0).primitiveValue();
      String[] sl = Utilities.simpleSplit(cnt, param);
      for (String s : sl) {
        result.add(new StringType(s).noExtensions());
      }
    }
    return result;  
  }

  private List<Base> funcJoin(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    // FHIRPath: "If the input is empty, the result is empty".
    if (focus.isEmpty()) {
      return new ArrayList<Base>();
    }
    List<Base> nl = exp.getParameters().size() > 0 ? execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true) : new ArrayList<Base>();
    String param = "";
    String param2 = "";
    if (exp.getParameters().size() > 0) {
      param = nl.get(0).primitiveValue();
      param2 = param;
      if (exp.getParameters().size() == 2) {
        nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(1), true);
        param2 = nl.get(0).primitiveValue();
      }
    }
    
    List<Base> result = new ArrayList<Base>();
    long length = 0;
    for (Base i : focus) {
      String v = i.primitiveValue();
      length = length + (v == null ? 0 : v.length()) + Math.max(param == null ? 0 : param.length(), param2 == null ? 0 : param2.length());
    }
    checkLength(context, exp, length);
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(param, param2);
    for (Base i : focus) {
      b.append(i.primitiveValue());    
    }
    result.add(new StringType(b.toString()).noExtensions());
    return result;  
  }

  private List<Base> funcHtmlChecks1(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    if (focus.size() != 1) {
      return new ArrayList<Base>();
    }
    Base n = focus.get(0);
    XhtmlNode x;
    if (n.getXhtml() != null)
      x = n.getXhtml();
    else if (n instanceof StringType || (n.isPrimitive() && "string".equals(n.fhirType()))) {
      try {
        x = new XhtmlParser().parseFragment("<div xmlns=\"http://www.w3.org/1999/xhtml\">"+n.primitiveValue()+"</div>");
      } catch (Exception e) {
        return makeBoolean(false);  
      }
    } else
      return new ArrayList<Base>();
    if (x == null) {
      return makeBoolean(false);                
    }
    boolean ok = checkHtmlNames(x, true);
    if (ok && VersionUtilities.isR6Plus(this.worker.getFHIRVersion())) {
      ok = checkForContent(x);
    }
    return makeBoolean(ok);    
  }

  private List<Base> funcHtmlChecks2(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    // todo: actually check the HTML
    if (focus.size() != 1) {
      return makeBoolean(false);          
    }
    XhtmlNode x = focus.get(0).getXhtml();
    if (x == null) {
      return makeBoolean(false);                
    }
    return makeBoolean(checkForContent(x));    
  }

  private boolean checkForContent(XhtmlNode x) {
    if ((x.getNodeType() == NodeType.Text && !Utilities.noString(x.getContent().trim())) || (x.getNodeType() == NodeType.Element && "img".equals(x.getName()))) {
      return true;
    }
    for (XhtmlNode c : x.getChildNodes()) {
      if (checkForContent(c)) {
        return true;
      }
    }
    return false;
  }

  private List<Base> funcComparable(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    // Undocumented what this should do if the input collection is empty
    // if (focus.size() == 0) {
    //   return new ArrayList<Base>();
    // }
    if (focus.size() != 1 || !(focus.get(0).fhirType().equals("Quantity"))) {
      return makeBoolean(false);          
    }
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    if (nl.size() != 1 || !(nl.get(0).fhirType().equals("Quantity"))) {
      return makeBoolean(false);          
    }
    String s1 = getNamedValue(focus.get(0), "system");
    String u1 = getNamedValue(focus.get(0), "code");
    String s2 = getNamedValue(nl.get(0), "system");
    String u2 = getNamedValue(nl.get(0), "code");
    
    if (s1 == null || s2 == null || !s1.equals(s2)) {
      return makeBoolean(false);                
    }
    if (u1 == null || u2 == null) {
      return makeBoolean(false);                
    }
    if (u1.equals(u2)) {
      return makeBoolean(true);
    }
    if (s1.equals("http://unitsofmeasure.org") && worker.getUcumService() != null) {
      try {
        return makeBoolean(worker.getUcumService().isComparable(u1, u2));
      } catch (UcumException e) {
        return makeBoolean(false);  
      }  
    } else {
      return makeBoolean(false);  
    }
  }


  private String getNamedValue(Base base, String name) {
    Property p = base.getChildByName(name);
    if (p != null && p.hasValues() && p.getValues().size() == 1) {
      return p.getValues().get(0).primitiveValue();
    }
    return null;
  }

  private boolean checkHtmlNames(XhtmlNode node, boolean block) {
    if (node.getNodeType() == NodeType.Comment) {
      if (node.getContent().startsWith("DOCTYPE"))
        return false;
    }
    if (node.getNodeType() == NodeType.Element) {
      if (block) {
        if (!Utilities.existsInList(node.getName(),
            "p", "br", "div", "h1", "h2", "h3", "h4", "h5", "h6", "a", "span", "b", "em", "i", "strong",
            "small", "big", "tt", "small", "dfn", "q", "var", "abbr", "acronym", "cite", "blockquote", "hr", "address", "bdo", "kbd", "q", "sub", "sup",
            "ul", "ol", "li", "dl", "dt", "dd", "pre", "table", "caption", "colgroup", "col", "thead", "tr", "tfoot", "tbody", "th", "td",
            "code", "samp", "img", "map", "area")) {
          return false;
        }        
      } else {
        if (!Utilities.existsInList(node.getName(),
            "a", "span", "b", "em", "i", "strong", "small", "big", "small", "q", "var", "abbr", "acronym", "cite", "kbd", "q", "sub", "sup", "code", "samp", "img", "map", "area", "br", "tt", "dfn", "bdo")) {
          return false;
        }
      }
      for (String an : node.getAttributes().keySet()) {
        boolean ok = an.startsWith("xmlns") || Utilities.existsInList(an,
            "title", "style", "class", "id", "lang", "xml:lang", "xml:space", "dir", "accesskey", "tabindex",
            // tables
            "span", "width", "align", "valign", "char", "charoff", "abbr", "axis", "headers", "scope", "rowspan", "colspan") ||

            Utilities.existsInList(node.getName() + "." + an, "a.href", "a.name", "img.src", "img.border", "div.xmlns", "blockquote.cite", "q.cite",
                "a.charset", "a.type", "a.name", "a.href", "a.hreflang", "a.rel", "a.rev", "a.shape", "a.coords", "img.src",
                "img.alt", "img.longdesc", "img.height", "img.width", "img.usemap", "img.ismap", "map.name", "area.shape",
                "area.coords", "area.href", "area.nohref", "area.alt", "table.summary", "table.width", "table.border",
                "table.frame", "table.rules", "table.cellspacing", "table.cellpadding", "pre.space", "td.nowrap", "th.nowrap"
                );
        if (!ok) {
          return false;
        }
      }
      for (XhtmlNode c : node.getChildNodes()) {
        if (!checkHtmlNames(c, block && !"p".equals(node.getName()))) { // a p can only contain inline content
          return false;
        }
      }
    }
    return true;
  }

  private List<Base> funcAll(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    int index = 0; // $index: the position of the item in the focus
    List<Base> result = new ArrayList<Base>();
    if (exp.getParameters().size() == 1) {
      List<Base> pc = new ArrayList<Base>();
      boolean all = true;
      for (Base item : focus) {
        pc.clear();
        pc.add(item);
        Equality eq = asBool(context, execute(changeThis(context, item).setIndex(index++), pc, exp.getParameters().get(0), true), exp);
        if (eq != Equality.True) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    } else {// (exp.getParameters().size() == 0) {
      boolean all = true;
      for (Base item : focus) {
        Equality eq = asBool(item, true);
        if (eq != Equality.True) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    }
    return result;
  }


  private ExecutionContext changeThis(ExecutionContext context, Base newThis) {
    ExecutionContext newContext = new ExecutionContext(context.frame, context.appInfo, context.focusResource, context.rootResource, context.context, newThis, context.getExecutionLimits());
    // append all of the defined variables from the context into the new context
    if (context.definedVariables != null) {
      for (String s : context.definedVariables.keySet()) {
        newContext.setDefinedVariable(s, context.definedVariables.get(s));
      }
    }
    return newContext;
  }

  private ExecutionContext contextForParameter(ExecutionContext context) {
    ExecutionContext newContext = new ExecutionContext(context.frame, context.appInfo, context.focusResource, context.rootResource, context.context, context.thisItem, context.getExecutionLimits());
    newContext.total = context.total;
    newContext.index = context.index;
    // append all of the defined variables from the context into the new context
    if (context.definedVariables != null) {
      for (String s : context.definedVariables.keySet()) {
        newContext.setDefinedVariable(s, context.definedVariables.get(s));
      }
    }
    return newContext;
  }

  private ExecutionTypeContext changeThis(ExecutionTypeContext context, TypeDetails newThis) {
    ExecutionTypeContext newContext = new ExecutionTypeContext(context.frame, context.appInfo, context.rootResource, context.resource, context.context, newThis, context.getExecutionLimits());
    // append all of the defined variables from the context into the new context
    if (context.definedVariables != null) {
      for (String s : context.definedVariables.keySet()) {
        newContext.setDefinedVariable(s, context.definedVariables.get(s));
      }
    }
    return newContext;
  }

  private ExecutionTypeContext contextForParameter(ExecutionTypeContext context) {
    ExecutionTypeContext newContext = new ExecutionTypeContext(context.frame, context.appInfo, context.rootResource, context.resource, context.context, context.thisItem, context.getExecutionLimits());
    // append all of the defined variables from the context into the new context
    if (context.definedVariables != null) {
      for (String s : context.definedVariables.keySet()) {
        newContext.setDefinedVariable(s, context.definedVariables.get(s));
      }
    }
    return newContext;
  }

  private List<Base> funcNow(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    result.add(DateTimeType.now().noExtensions());
    return result;
  }


  private List<Base> funcToday(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    result.add(new DateType(new Date(), TemporalPrecisionEnum.DAY).noExtensions());
    return result;
  }


  private List<Base> funcMemberOf(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    if (nl.size() != 1 || focus.size() != 1) {
      return new ArrayList<Base>();
    }

    String url = nl.get(0).primitiveValue();
    ValueSet vs = hostServices != null ? hostServices.resolveValueSet(this, context.appInfo, context.frame, url) : worker.findTxResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRulesBase(nl.get(0)));
    if (vs == null) {
      return new ArrayList<Base>();
    }
    Base l = focus.get(0);
    if (!Utilities.existsInList(l.fhirType(), "code", "string", "uri", "Coding", "CodeableConcept")) {
      return new ArrayList<Base>();
    }
    Boolean member = membership(context, l, vs);
    return member == null ? new ArrayList<Base>() : makeBoolean(member);
  }


  private List<Base> funcDescendants(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> current = new ArrayList<Base>();
    current.addAll(focus);
    List<Base> added = new ArrayList<Base>();
    boolean more = true;
    while (more) {
      added.clear();
      for (Base item : current) {
        getChildrenByName(context.frame, item, "*", added);
        checkLimits(context, exp, added);
      }
      more = !added.isEmpty();
      result.addAll(added);
      checkLimits(context, exp, result);
      current.clear();
      current.addAll(added);
    }
    return result;
  }


  private List<Base> funcChildren(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    for (Base b : focus) {
      getChildrenByName(context.frame, b, "*", result);
    }
    return result;
  }


  private List<Base> funcReplace(ExecutionContext context, List<Base> focus, ExpressionNode expr) throws FHIRException, PathEngineException {
    List<Base> result = new ArrayList<Base>();
    List<Base> tB = execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true);
    String t = convertToString(context.frame, tB);
    List<Base> rB = execute(context, baseToList(context.thisItem), expr.getParameters().get(1), true);
    String r = convertToString(context.frame, rB);

    if (focus.size() == 0 || tB.size() == 0 || rB.size() == 0) {
      //
    } else if (focus.size() == 1) {
      if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
        String f = convertToString(focus.get(0));
        if (Utilities.noString(f)) {
          result.add(new StringType("").noExtensions());
        } else {
          checkLength(context, expr, replacedLength(f, t, r));
          String n = f.replace(t, r);
          result.add(new StringType(n).noExtensions());
        }
      }
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NO_COLLECTION, "replace", focus.size());
    }
    return result;
  }


  private List<Base> funcReplaceMatches(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> regexB = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String regex = convertToString(context.frame, regexB);
    List<Base> replB = execute(context, baseToList(context.thisItem), exp.getParameters().get(1), true);
    String repl = convertToString(context.frame, replB);

    if (focus.size() == 0 || regexB.size() == 0 || replB.size() == 0) {
      // no-op
    } else if (focus.size() == 1 && !Utilities.noString(regex)) {
      String f = convertToString(focus.get(0));
      if ((focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) && f != null) {
        try {
          String replaced = RegexTimeout.replaceAllWithLimit(f, regex, repl, context.getExecutionLimits().getMaxStringLength());
          if (replaced == null) {
            throw makeException(context.frame, exp, I18nConstants.FHIRPATH_STRING_TOO_LONG, Integer.toString(context.getExecutionLimits().getMaxStringLength()));
          }
          result.add(new StringType(replaced).noExtensions());
        } catch (TimeoutException te) {
          throw new FHIRException("Timeout evaluating regex: " + regex, te);
        }
      }
    } else {
      result.add(new StringType(convertToString(focus.get(0))).noExtensions());
    }
    return result;
  }


  private List<Base> funcEndsWith(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    if (focus.size() == 0) {
      //
    } else if (swb.size() == 0) {
      //
    } else if (Utilities.noString(sw)) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
      String s = convertToString(focus.get(0));
      if (focus.size() == 1 && !Utilities.noString(sw) && s != null) {
        result.add(new BooleanType(s.endsWith(sw)).noExtensions());
      } else {
        result.add(new BooleanType(false).noExtensions());
      }
    }
    return result;
  }


  private List<Base> funcToString(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    for (Base item : focus) {
      // only primitives and Quantity can be converted to a string; anything else is {}
      if (item.isPrimitive() || "Quantity".equals(item.fhirType())) {
        String value = convertToString(item);
        if (value != null)
          result.add(new StringType(value).noExtensions());
      }
    }

    if (result.size() > 1) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_NO_COLLECTION, "toString", result.size());
    }
    return result;
  }

  private List<Base> funcToBoolean(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    focus = asSystemPrimitives(focus);
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1) {
      if (focus.get(0) instanceof BooleanType) {
        result.add(focus.get(0));
      } else if (focus.get(0) instanceof IntegerType) {
        int i = Integer.parseInt(focus.get(0).primitiveValue());
        if (i == 0) {
          result.add(new BooleanType(false).noExtensions());
        } else if (i == 1) {
          result.add(new BooleanType(true).noExtensions());
        }
      } else if (focus.get(0) instanceof DecimalType) {
        if (((DecimalType) focus.get(0)).getValue().compareTo(BigDecimal.ZERO) == 0) {
          result.add(new BooleanType(false).noExtensions());
        } else if (((DecimalType) focus.get(0)).getValue().compareTo(BigDecimal.ONE) == 0) {
          result.add(new BooleanType(true).noExtensions());
        }
      } else if (focus.get(0) instanceof StringType) {
        Boolean bv = stringToBoolean(focus.get(0).primitiveValue());
        if (bv != null) {
          result.add(new BooleanType(bv).noExtensions());
        }
      }
    }
    return result;
  }

  private List<Base> funcToQuantity(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    focus = asSystemPrimitives(focus);
    // THIS DOESN'T APPEAR TO BE PROCESSING THE UNITS
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1) {
      var qty = makeQuantity(focus.get(0));
      if (qty instanceof Quantity) {
        result.add(qty);
      } else if (focus.get(0) instanceof StringType) {
        Quantity q = parseQuantityString(focus.get(0).primitiveValue());
        if (q != null) {
          result.add(q.noExtensions());
        }
      } else if (focus.get(0) instanceof IntegerType) {
        result.add(new Quantity().setValue(new BigDecimal(focus.get(0).primitiveValue())).setSystem("http://unitsofmeasure.org").setCode("1").setUnit("1").noExtensions());
      } else if (focus.get(0) instanceof DecimalType) {
        result.add(new Quantity().setValue(new BigDecimal(focus.get(0).primitiveValue())).setSystem("http://unitsofmeasure.org").setCode("1").setUnit("1").noExtensions());
      }
    }
    return result;
  }

  /**
   * Implements FHIRPath toDateTime() - see https://hl7.org/fhirpath/#todatetime-datetime
   *
   * If the input collection contains a single item, this function returns:
   *   - the item itself if it is a DateTime
   *   - a DateTime built from a Date (a date is a valid datetime)
   *   - a DateTime parsed from a String, if that string matches the FHIRPath
   *     datetime format. Partial dates of the form YYYY, YYYY-MM and YYYY-MM-DD
   *     are accepted.
   *
   * If the input collection is empty, the result is empty.
   * If the input collection contains more than one item, an error is signalled.
   */
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known RegexConstants; reviewed in RegexConstants")
  private List<Base> funcToDateTime(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    focus = asSystemPrimitives(focus);
    List<Base> result = new ArrayList<Base>();
    if (focus.size() > 1) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NO_COLLECTION, "toDateTime", focus.size());
    }
    if (focus.size() == 0) {
      return result;
    }
    Base item = focus.get(0);
    if (item instanceof DateTimeType) {
      result.add(item);
    } else if (item instanceof DateType) {
      // a date is a valid datetime
      result.add(new DateTimeType(((DateType) item).getValueAsString()).noExtensions());
    } else if (item instanceof StringType) {
      String s = convertToString(item);

      //non-overlapping alternation with bounded optional groups, safe
      boolean isMatch = s != null && s.matches(RegexConstants.DATE_TIME_REGEX);
      if (isMatch) {
        try {
          result.add(new DateTimeType(s).noExtensions());
        } catch (Exception e) {
          // String matched the syntactic regex but the calendar value is not
          // valid (e.g. 2024-02-30) - return empty per spec.
        }
      }
    }
    return result;
  }

  private List<Base> funcToTime(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    //  List<Base> result = new ArrayList<Base>();
    //  result.add(new BooleanType(convertToBoolean(focus)).noExtensions());
    //  return result;
    throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NOT_IMPLEMENTED, "toTime");
  }


  private List<Base> funcToDecimal(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    String s = convertToString(context.frame, focus);
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && focus.get(0).hasType("decimal", "integer", "unsignedInt", "positiveInt") && focus.get(0).primitiveValue() != null && isNormalSizeDecimal(s)) {
      // already a number, however it is written (1e3 is a decimal, though it's not text that converts to one)
      result.add(new DecimalType(focus.get(0).primitiveValue()).noExtensions());
      return result;
    }
    if (isDecimalText(s) && isNormalSizeDecimal(s)) {
      result.add(new DecimalType(s).noExtensions());
    }
    if ("true".equals(s)) {
      result.add(new DecimalType(1).noExtensions());
    }
    if ("false".equals(s)) {
      result.add(new DecimalType(0).noExtensions());
    }
    return result;
  }


  private List<Base> funcIif(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    if (focus.size() > 1) {
      throw makeException(context.frame, exp, I18nConstants.FHIRPATH_NO_COLLECTION, "iif", focus.size());    
    }
    
    List<Base> n1 = execute(focus.isEmpty() ? context : changeThis(context, focus.get(0)), focus, exp.getParameters().get(0), true);
    Equality v = asBool(context, n1, exp);
    if (v == Equality.True) {
      return execute(context, focus, exp.getParameters().get(1), true);
    } else if (exp.getParameters().size() < 3) {
      return new ArrayList<Base>();
    } else {
      return execute(context, focus, exp.getParameters().get(2), true);
    }
  }


  private List<Base> funcTake(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> n1 = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    if (n1.isEmpty()) {
      return new ArrayList<Base>();
    }
    int i1 = Integer.parseInt(n1.get(0).primitiveValue());

    List<Base> result = new ArrayList<Base>();
    for (int i = 0; i < Math.min(focus.size(), i1); i++) {
      result.add(focus.get(i));
    }
    return result;
  }


  private List<Base> funcUnion(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    for (Base item : focus) {
      checkLimits(context, exp, result, result.size());
      if (!doContains(result, item)) {
        result.add(item);
      }
    }
    for (Base item : execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true)) {
      checkLimits(context, exp, result, result.size());
      if (!doContains(result, item)) {
        result.add(item);
      }
    }
    return result;
  }

  private List<Base> funcCombine(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    for (Base item : focus) {
      result.add(item);
    }
    for (Base item : execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true)) {
      result.add(item);
    }
    return result;
  }

  private List<Base> funcIntersect(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> other = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);

    for (Base item : focus) {
      checkLimits(context, exp, result, result.size() + other.size());
      if (!doContains(result, item) && doContains(other, item)) {
        result.add(item);
      }
    }
    return result;    
  }

  private List<Base> funcExclude(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> other = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);

    for (Base item : focus) {
      checkLimits(context, exp, result, other.size());
      if (!doContains(other, item)) {
        result.add(item);
      }
    }
    return result;
  }


  private List<Base> funcSingle(ExecutionContext context, List<Base> focus, ExpressionNode expr) throws PathEngineException {
    if (focus.size() <= 1) {
      // (no items: empty)
      return focus;
    }
    throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NO_COLLECTION, "single", focus.size());
  }


  private List<Base> funcIs(ExecutionContext context, List<Base> focus, ExpressionNode expr) throws PathEngineException {
    if (focus.size() == 0 || focus.size() > 1) {
      return makeNull();
    }
    String ns = null;
    String n = null;

    ExpressionNode texp = expr.getParameters().get(0);
    if (texp.getKind() != Kind.Name) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_PARAM_WRONG, texp.getKind(), "0", "is");
    }
    if (texp.getInner() != null && texp.getInner().getKind() != Kind.Name) {
        throw makeException(context.frame, expr, I18nConstants.FHIRPATH_PARAM_WRONG, texp.getKind(), "1", "is");
    }
    String rtn = resolveTypeName(context.frame, texp.getInner() != null ? texp.getName() + "." + texp.getInner().getName() : texp.getName());
    if (rtn == null) {
      return makeBoolean(false);
    }
    ns = rtn.substring(0, rtn.indexOf("."));
    n = rtn.substring(rtn.indexOf(".") + 1);
    if (ns.equals("System")) {
      if (focus.get(0) instanceof Resource) {
        return makeBoolean(false);
      }
      if (ClassTypeInfo.isSystemValue(focus.get(0))) {
        String t = Utilities.capitalize(focus.get(0).fhirType());
        if (n.equals(t)) {
          return makeBoolean(true);
        }
        if ("Date".equals(t) && n.equals("DateTime")) {
          return makeBoolean(true);
        } else { 
          return makeBoolean(false);
        }
      } else {
        return makeBoolean(false);
      }
    } else if (ns.equals("FHIR")) {
      if (ClassTypeInfo.isSystemValue(focus.get(0))) {
        return makeBoolean(false); // a System value isn't of a FHIR type (FHIR.string is not System.String)
      }
      return makeBoolean(isOfResolvedType(focus.get(0), rtn, true));
    } else { 
      return makeBoolean(false);
    }
  }


  private List<Base> funcAs(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    String tn;
    if (expr.getParameters().get(0).getInner() != null) {
      tn = expr.getParameters().get(0).getName()+"."+expr.getParameters().get(0).getInner().getName();
    } else {
      tn = expr.getParameters().get(0).getName();
    }
    String rtn = resolveTypeName(context.frame, tn);
    if (rtn == null) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_INVALID_TYPE, tn), I18nConstants.FHIRPATH_INVALID_TYPE);
    }
    tn = rtn;
    if (!context.frame.settings.doNotEnforceAsSingletonRule && focus.size() > 1) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_AS_COLLECTION, focus.size(), expr.toString()), I18nConstants.FHIRPATH_AS_COLLECTION); 
    }
    
    for (Base b : focus) {
      if (tn.startsWith("System.")) {
        if (ClassTypeInfo.isSystemValue(b)) { 
          if (b.hasType(tn.substring(7))) {
            result.add(b);
          }
        }

      } else if (tn.startsWith("FHIR.") && isOfResolvedType(b, tn, false)) {
        result.add(b);
      }
    }
    return result;
  }
  

  private List<Base> funcOfType(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    String tn;
    if (expr.getParameters().get(0).getInner() != null) {
      tn = expr.getParameters().get(0).getName()+"."+expr.getParameters().get(0).getInner().getName();
    } else {
      tn = expr.getParameters().get(0).getName();
    }
    String rtn = resolveTypeName(context.frame, tn);
    if (rtn == null) {
      throw new PathEngineException(worker.formatMessage(I18nConstants.FHIRPATH_INVALID_TYPE, tn), I18nConstants.FHIRPATH_INVALID_TYPE); 
    }
    tn = rtn;

    
    for (Base b : focus) {
      if (isOfResolvedType(b, tn, false)) {
        result.add(b);
      }
    }
    return result;
  }

  private List<Base> funcType(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    for (Base item : focus) {
      result.add(new ClassTypeInfo(item));
    }
    return result;
  }


  private List<Base> funcRepeat(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> current = new ArrayList<Base>();
    current.addAll(focus);
    List<Base> added = new ArrayList<Base>();
    boolean more = true;
    int rounds = 0;
    while (more) {
      rounds++;
      if (rounds > MAX_REPEAT_ROUNDS) {
        throw makeException(context.frame, exp, I18nConstants.FHIRPATH_REPEAT_TOO_MANY_ROUNDS, Integer.toString(MAX_REPEAT_ROUNDS));
      }
      added.clear();
      List<Base> pc = new ArrayList<Base>();
      for (Base item : current) {
        pc.clear();
        pc.add(item);
        added.addAll(execute(changeThis(context, item), pc, exp.getParameters().get(0), true));
        checkLimits(context, exp, added);
      }
      more = false;
      current.clear();
      for (Base b : added) {
        checkLimits(context, exp, result, result.size());
        boolean isnew = true;
        for (Base t : result) {
          if (b.equalsDeep(t)) {
            isnew = false;
            break;
          }
        }
        if (isnew) {
          result.add(b);
          current.add(b);
          more = true;
        }
      }
    }
    return result;
  }


  private List<Base> funcAggregate(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> total = new ArrayList<Base>();
    if (exp.parameterCount() > 1) {
      total = execute(context, focus, exp.getParameters().get(1), false);
    }

    List<Base> pc = new ArrayList<Base>();
    for (Base item : focus) {
      ExecutionContext c = changeThis(context, item);
      c.total = total;
      c.next();
      total = execute(c, pc, exp.getParameters().get(0), true);
    }
    return total;
  }



  private List<Base> funcIsDistinct(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    if (focus.size() < 1) {
      return makeBoolean(true);
    }
    if (focus.size() == 1) {
      return makeBoolean(true);
    }
    List<String> keys = equalityKeys(focus);
    if (keys != null) {
      return makeBoolean(new HashSet<>(keys).size() == keys.size());
    }

    boolean distinct = true;
    for (int i = 0; i < focus.size(); i++) {
      checkLimits(context, exp, null, focus.size() - i);
      for (int j = i+1; j < focus.size(); j++) {
        Boolean eq = doEquals(focus.get(j), focus.get(i));
        if (eq == null) {
          return new ArrayList<Base>();
        } else if (eq == true) {
          distinct = false;
          break;
        }
      }
    }
    return makeBoolean(distinct);
  }


  /**
   * The types that a primitive value can be equal to values of: its own, and those that convert implicitly to it
   * or that it converts implicitly to (https://hl7.org/fhirpath/#conversion): the numbers (Integer converts to
   * Decimal), the dates (Date converts to DateTime), Time, Boolean, and String - all the FHIR types that are
   * strings in FHIRPath, and anything else that has a value
   */
  private static String equalityFamily(Base b) {
    if (b.hasType("boolean")) {
      return "boolean";
    } else if (b.hasType("integer", "positiveInt", "unsignedInt", "integer64", "decimal")) {
      return "number";
    } else if (b.hasType("date", "dateTime", "instant")) {
      return "date";
    } else if (b.hasType("time")) {
      return "time";
    } else {
      return "string";
    }
  }

  /**
   * isDistinct() and distinct() compare every pair of items with doEquals(), which is slow for big collections. When every
   * item is a primitive with a value that isn't a date or a quantity, doEquals() compares the primitive values as they are,
   * or, if either is a decimal, as numbers (decEqual()). Then two items are equal exactly when the keys returned here are
   * equal: a decimal's key is its number written canonically (1e2, 100.0 and 100 are all 100), and the collection has to go
   * pair by pair if it has a decimal and any other item whose text isn't already its canonical number (e.g. the string
   * '1.0', which equals the decimal 1 but not the string '1'), or a decimal too big to compare as a number
   *
   * @return a key for each item, or null if the items have to be compared pair by pair
   */
  private List<String> equalityKeys(List<Base> focus) {
    List<String> keys = new ArrayList<>(focus.size());
    boolean hasDecimal = false;
    for (Base b : focus) {
      // (a time is compared by its parts, like the dates: 10:30:00 equals 10:30:00.0)
      if (b == null || !b.isPrimitive() || makeQuantity(b) != null || b.hasType("date", "dateTime", "instant", "time")) {
        return null;
      }
      String v = b.primitiveValue();
      if (v == null) {
        return null;
      }
      if (b.hasType("decimal")) {
        hasDecimal = true;
        v = canonicalNumber(v);
        if (v == null) {
          return null;
        }
      }
      keys.add(v);
    }
    if (hasDecimal) {
      for (int i = 0; i < focus.size(); i++) {
        String v = keys.get(i);
        if (!focus.get(i).hasType("decimal")) {
          String n = canonicalNumber(v);
          if ((n != null && !n.equals(v)) || !removeTrailingZeros(v).equals(v)) {
            return null;
          }
        }
      }
    }
    // values of types that don't convert to one another are not equal, whatever their text: 1 and '1' are two values
    for (int i = 0; i < focus.size(); i++) {
      keys.set(i, equalityFamily(focus.get(i)) + ":" + keys.get(i));
    }
    return keys;
  }

  /** the number written canonically (no exponent, no trailing zeros, no negative zero), or null if it isn't a number of a normal size */
  private String canonicalNumber(String v) {
    if (!isNormalSizeDecimal(v)) {
      return null;
    }
    try {
      BigDecimal d = new BigDecimal(v);
      return d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString();
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private List<Base> funcSupersetOf(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> target = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);

    boolean valid = true;
    for (Base item : target) {
      checkLimits(context, exp, null, focus.size());
      boolean found = false;
      for (Base t : focus) {
        // FHIRPath equality, as in, contains, intersect etc use: a string and a code with the same value are equal
        if (Boolean.TRUE.equals(doEquals(item, t))) {
          found = true;
          break;
        }
      }
      if (!found) {
        valid = false;
        break;
      }
    }
    List<Base> result = new ArrayList<Base>();
    result.add(new BooleanType(valid).noExtensions());
    return result;
  }


  private List<Base> funcSubsetOf(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> target = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);

    boolean valid = true;
    for (Base item : focus) {
      checkLimits(context, exp, null, target.size());
      boolean found = false;
      for (Base t : target) {
        // FHIRPath equality, as in, contains, intersect etc use: a string and a code with the same value are equal
        if (Boolean.TRUE.equals(doEquals(item, t))) {
          found = true;
          break;
        }
      }
      if (!found) {
        valid = false;
        break;
      }
    }
    List<Base> result = new ArrayList<Base>();
    result.add(new BooleanType(valid).noExtensions());
    return result;
  }


  private List<Base> funcExists(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    int index = 0; // $index: the position of the item in the focus
    List<Base> result = new ArrayList<Base>();
    boolean empty = true;
    List<Base> pc = new ArrayList<Base>();
    for (Base f : focus) {
      if (exp.getParameters().size() == 1) {
        pc.clear();
        pc.add(f);
        Equality v = asBool(context, execute(changeThis(context, f).setIndex(index++), pc, exp.getParameters().get(0), true), exp);
        if (v == Equality.True) {
          empty = false;
        }
      } else if (isPresent(f)) {
        empty = false;
      }
    }
    result.add(new BooleanType(!empty).noExtensions());
    return result;
  }

  private List<Base> funcResolve(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    for (Base item : focus) {
      checkLimits(context, exp, null);
      Base refContext = item;
      String url = null;
      Identifier id = null;

      if (item.fhirType().equals("Reference")) {
        refContext = item;
        Property p = item.getChildByName("reference");
        if (p != null && p.hasValues()) {
          url = convertToString(p.getValues().get(0));
        }
        p = item.getChildByName("identifier");
        if (p != null && p.hasValues()) {
          id = makeIdentifier(p.getValues().get(0));
        }
      } else if (item.isPrimitive()) {
        url = item.primitiveValue();
        refContext = item;
      }

      if (url != null || id != null) {
        Base res = null;
        if (url != null && url.startsWith("#")) {
          String t = url.substring(1);
          Base containingResource = hostServices.findContainingResource(context.appInfo, item); // this turns out to be complicated
          if (containingResource == null) {
            containingResource = context.getRootResource();
          }
          Property p = containingResource.getChildByName("contained");
          if (p != null) {
            for (Base c : p.getValues()) {
              if (t.equals(c.getIdBase())) {
                res = c;
                break;
              }
            }
          }
        } else if (hostServices != null) {
          try {
            res = hostServices.resolveReference(this, context.appInfo, context.frame, url, id, refContext);
          } catch (Exception e) {
            res = null;
          }
        }
        if (res != null) {
          result.add(res);
        }
      }
    }

    return result;
  }

  private List<Base> funcExtension(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String url = nl.get(0).primitiveValue();

    for (Base item : focus) {
      List<Base> ext = new ArrayList<Base>();
      getChildrenByName(context.frame, item, "extension", ext);
      getChildrenByName(context.frame, item, "modifierExtension", ext);
      for (Base ex : ext) {
        List<Base> vl = new ArrayList<Base>();
        getChildrenByName(context.frame, ex, "url", vl);
        if (convertToString(context.frame, vl).equals(url)) {
          result.add(ex);
        }
      }
    }
    return result;
  }

  private List<Base> funcAllFalse(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (exp.getParameters().size() == 1) {
      boolean all = true;
      List<Base> pc = new ArrayList<Base>();
      for (Base item : focus) {
        pc.clear();
        pc.add(item);
        List<Base> res = execute(context, pc, exp.getParameters().get(0), true);
        Equality v = asBool(context, res, exp);
        if (v != Equality.False) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    } else { 
      boolean all = true;
      for (Base item : focus) {
        if (!canConvertToBoolean(item)) {
          throw new FHIRException("Unable to convert '"+convertToString(item)+"' to a boolean");
        }

        Equality v = asBool(item, true);
        if (v != Equality.False) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    }
    return result;
  }

  private List<Base> funcAnyFalse(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (exp.getParameters().size() == 1) {
      boolean any = false;
      List<Base> pc = new ArrayList<Base>();
      for (Base item : focus) {
        pc.clear();
        pc.add(item);
        List<Base> res = execute(context, pc, exp.getParameters().get(0), true);
        Equality v = asBool(context, res, exp);
        if (v == Equality.False) {
          any = true;
          break;
        }
      }
      result.add(new BooleanType(any).noExtensions());
    } else {
      boolean any = false;
      for (Base item : focus) {
        if (!canConvertToBoolean(item)) {
          throw new FHIRException("Unable to convert '"+convertToString(item)+"' to a boolean");
        }

        Equality v = asBool(item, true);
        if (v == Equality.False) {
          any = true;
          break;
        }
      }
      result.add(new BooleanType(any).noExtensions());
    }
    return result;
  }

  private List<Base> funcAllTrue(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (exp.getParameters().size() == 1) {
      boolean all = true;
      List<Base> pc = new ArrayList<Base>();
      for (Base item : focus) {
        pc.clear();
        pc.add(item);
        List<Base> res = execute(context, pc, exp.getParameters().get(0), true);
        Equality v = asBool(context, res, exp);
        if (v != Equality.True) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    } else { 
      boolean all = true;
      for (Base item : focus) {
        if (!canConvertToBoolean(item)) {
          throw new FHIRException("Unable to convert '"+convertToString(item)+"' to a boolean");
        }
        Equality v = asBool(item, true);
        if (v != Equality.True) {
          all = false;
          break;
        }
      }
      result.add(new BooleanType(all).noExtensions());
    }
    return result;
  }

  private List<Base> funcAnyTrue(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (exp.getParameters().size() == 1) {
      boolean any = false;
      List<Base> pc = new ArrayList<Base>();
      for (Base item : focus) {
        pc.clear();
        pc.add(item);
        List<Base> res = execute(context, pc, exp.getParameters().get(0), true);
        Equality v = asBool(context, res, exp);
        if (v == Equality.True) {
          any = true;
          break;
        }
      }
      result.add(new BooleanType(any).noExtensions());
    } else {
      boolean any = false;
      for (Base item : focus) {
        if (!canConvertToBoolean(item)) {
          throw new FHIRException("Unable to convert '"+convertToString(item)+"' to a boolean");
        }

        Equality v = asBool(item, true);
        if (v == Equality.True) {
          any = true;
          break;
        }
      }
      result.add(new BooleanType(any).noExtensions());
    }
    return result;
  }

  private boolean canConvertToBoolean(Base item) {
    return (item.isBooleanPrimitive());
  }

  private List<Base> funcTrace(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> nl = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String name = nl.get(0).primitiveValue();
    if (exp.getParameters().size() == 2) {
      List<Base> n2 = execute(context, baseToList(context.thisItem), exp.getParameters().get(1), true);
      addToLog(context, name, n2);
    } else { 
      addToLog(context, name, focus);
    }
    return focus;
  }

  private List<Base> funcDefineVariable(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> nl = execute(context, focus, exp.getParameters().get(0), true);
    String name = nl.get(0).primitiveValue();
    List<Base> value;
    if (exp.getParameters().size() == 2) {
      value = execute(context, focus, exp.getParameters().get(1), true);
    } else {
      value = focus;
    }
    // stash the variable into the context
    context.setDefinedVariable(name, value);
    return focus;
  }

  private List<Base> funcCheck(ExecutionContext context, List<Base> focus, ExpressionNode expr) throws FHIRException {
    List<Base> n1 = execute(context, focus, expr.getParameters().get(0), true);
    if (!convertToBoolean(n1)) {
      List<Base> n2 = execute(context, focus, expr.getParameters().get(1), true);
      String name = n2.get(0).primitiveValue();
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_CHECK_FAILED, name);
    }
    return focus;
  }

  private List<Base> funcDistinct(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    if (focus.size() <= 1) {
      return focus;
    }
    List<String> keys = equalityKeys(focus);
    if (keys != null) {
      // the loop below keeps the last of a set of equal items, so walk backwards to keep the same ones, in the same order
      Set<String> seen = new HashSet<>();
      List<Base> result = new ArrayList<Base>();
      for (int i = focus.size() - 1; i >= 0; i--) {
        if (seen.add(keys.get(i))) {
          result.add(focus.get(i));
        }
      }
      Collections.reverse(result);
      return result;
    }

    List<Base> result = new ArrayList<Base>();
    for (int i = 0; i < focus.size(); i++) {
      boolean found = false;
      checkLimits(context, exp, null, focus.size() - i);
      for (int j = i+1; j < focus.size(); j++) {
        Boolean eq = doEquals(focus.get(j), focus.get(i));
        if (eq == null)
          return new ArrayList<Base>();
        else if (eq == true) {
          found = true;
          break;
        }
      }
      if (!found) {
        result.add(focus.get(i));
      }
    }
    return result;
  }

  private List<Base> funcMatches(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    if (focus.size() == 0 || swb.size() == 0 || Utilities.noString(sw)) {
      // nothing to match, or nothing to match it with: empty
    } else if (focus.size() == 1) {
      if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
        String st = convertToString(focus.get(0));
        if (Utilities.noString(st)) {
          // an empty string: empty
        } else {
          boolean ok;
          try {
            ok = RegexTimeout.find(st, "(?s)" + sw, context.frame.settings.regexTimeoutMillis);
          } catch (TimeoutException e) {
            throw new FHIRException("Timeout evaluating regex: " + sw, e);
          }
          result.add(new BooleanType(ok).noExtensions());
        }
      }
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcMatchesFull(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    // (the same rules as matches() for what there is nothing to say about)
    if (focus.size() == 0 || swb.size() == 0 || Utilities.noString(sw)) {
      // nothing to match, or nothing to match it with: empty
    } else if (focus.size() == 1) {
      if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
        String st = convertToString(focus.get(0));
        if (Utilities.noString(st)) {
          // an empty string: empty
        } else {
          boolean ok;
          try {
            ok = RegexTimeout.matches(st, "(?s)" + sw, context.frame.settings.regexTimeoutMillis);
          } catch (TimeoutException e) {
            throw new FHIRException("Timeout evaluating regex: " + sw, e);
          }
          result.add(new BooleanType(ok).noExtensions());
        }
      }
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcContains(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    if (focus.size() != 1) {
      //
    } else if (swb.size() != 1) {
        //
    } else if (Utilities.noString(sw)) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
      String st = convertToString(focus.get(0));
      if (Utilities.noString(st)) {
        result.add(new BooleanType(false).noExtensions());
      } else {
        result.add(new BooleanType(st.contains(sw)).noExtensions());
      }
    } 
    return result;
  }

  private List<Base> baseToList(Base b) {
    List<Base> res = new ArrayList<>();
    res.add(b);
    return res;
  }

  private List<Base> funcLength(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion)) {
      String s = convertToString(focus.get(0));
      if (s != null) {
        result.add(new IntegerType(s.length()).noExtensions());
      }
    }
    return result;
  }

  private List<Base> funcHasValue(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1) {
      // only something with a primitive value has a value. For a complex type convertToString() gives
      // toString(), which is never blank, so every complex item claimed to have one; but a logical
      // model type (e.g. CDA ST) can carry a value without being a FHIR primitive
      Base b = focus.get(0);
      String s = b.isPrimitive() ? convertToString(b) : b.hasPrimitiveValue() ? b.primitiveValue() : null;
      result.add(new BooleanType(!Utilities.noString(s)).noExtensions());
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcStartsWith(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);

    if (focus.size() == 0) {
      // no result
    } else if (swb.size() == 0) {
      // no result
    } else if (Utilities.noString(sw)) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
      String s = convertToString(focus.get(0));
      if (s == null) {
        result.add(new BooleanType(false).noExtensions());
      } else {
        result.add(new BooleanType(s.startsWith(sw)).noExtensions());
      }
    }
    return result;
  }

  private List<Base> funcLower(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion)) {
      String s = convertToString(focus.get(0));
      if (!Utilities.noString(s)) { 
        result.add(new StringType(s.toLowerCase()).noExtensions());
      }
    }
    return result;
  }

  private List<Base> funcUpper(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion)) {
      String s = convertToString(focus.get(0));
      if (!Utilities.noString(s)) { 
        result.add(new StringType(s.toUpperCase()).noExtensions());
      }
    }
    return result;
  }

  private List<Base> funcToChars(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 1 && (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion)) {
      String s = convertToString(focus.get(0));
      if (s != null) {
        for (char c : s.toCharArray()) {  
          result.add(new StringType(String.valueOf(c)).noExtensions());
        }
      }
    }
    return result;
  }

  private List<Base> funcIndexOf(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 0) { 
      // no result, and don't need to do anything (including evaluate the parameter)
      return result;
    }

    List<Base> swb = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    String sw = convertToString(context.frame, swb);
    if (swb.size() == 0) {
      // no result
    } else if (Utilities.noString(sw)) {
      result.add(new IntegerType(0).noExtensions());
    } else if (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion) {
      String s = convertToString(focus.get(0));
      if (s == null) {
        result.add(new IntegerType(0).noExtensions());
      } else {
        result.add(new IntegerType(s.indexOf(sw)).noExtensions());
      }
    }
    return result;
  }

  private List<Base> funcSubstring(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() == 0) {
      // if there is no focus, then we don't need to do anything (including evaluate the parameter(s))
      return result;
    }

    List<Base> n1 = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    if (n1.size() == 0) {
      // the start parameter is not present, so return an empty list)
      return result;
    }
    int i1 = Integer.parseInt(n1.get(0).primitiveValue());
    int i2 = -1;
    if (exp.parameterCount() == 2) {
      List<Base> n2 = execute(context, baseToList(context.thisItem), exp.getParameters().get(1), true);
      if (n2.isEmpty()) {
        // an empty length is the same as no length
        i2 = Integer.MAX_VALUE;
      } else if (!n2.get(0).isPrimitive() || !Utilities.isInteger(n2.get(0).primitiveValue())) {
        return new ArrayList<Base>();
      } else {
        i2 = Integer.parseInt(n2.get(0).primitiveValue());
      }
    }

    if (focus.size() == 1 && (focus.get(0).hasType(FHIR_TYPES_STRING) || context.frame.settings.doImplicitStringConversion)) {
      String sw = convertToString(focus.get(0));
      String s;
      if (sw == null || i1 < 0 || i1 >= sw.length()) {
        return new ArrayList<Base>();
      }
      if (exp.parameterCount() == 2) {
        s = sw.substring(i1, i1 + Math.max(0, Math.min(i2, sw.length() - i1)));
      } else {
        s = sw.substring(i1);
      }
      result.add(new StringType(s).noExtensions());
    }
    return result;
  }

  private List<Base> funcToInteger(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    String s = convertToString(context.frame, focus);
    List<Base> result = new ArrayList<Base>();
    if (isIntegerText(s)) {
      try {
        // through int, so that the value is normalised: '-0' is 0, '007' is 7
        result.add(new IntegerType(Integer.parseInt(s)).noExtensions());
      } catch (NumberFormatException e) {
        // too big for an Integer: no result
      }
    } else if ("true".equals(s)) {
      result.add(new IntegerType(1).noExtensions());
    } else if ("false".equals(s)) {
      result.add(new IntegerType(0).noExtensions());
    }
    return result;
  }

  private List<Base> funcIsInteger(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof IntegerType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof BooleanType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof StringType) {
      result.add(new BooleanType(isIntegerText(convertToString(focus.get(0))) && asInt(convertToString(focus.get(0))) != null).noExtensions());
    } else { 
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcIsBoolean(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof IntegerType) {
      result.add(new BooleanType(((IntegerType) focus.get(0)).getValue() >= 0 && ((IntegerType) focus.get(0)).getValue() <= 1).noExtensions());
    } else if (focus.get(0) instanceof DecimalType) {
      result.add(new BooleanType(((DecimalType) focus.get(0)).getValue().compareTo(BigDecimal.ZERO) == 0 || ((DecimalType) focus.get(0)).getValue().compareTo(BigDecimal.ONE) == 0).noExtensions());
    } else if (focus.get(0) instanceof BooleanType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof StringType) {
      String s = convertToString(focus.get(0));
      result.add(new BooleanType(stringToBoolean(s) != null).noExtensions());
    } else { 
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known RegexConstants; reviewed in RegexConstants")
  private List<Base> funcIsDateTime(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof DateTimeType || focus.get(0) instanceof DateType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof StringType) {
      String s = convertToString(focus.get(0));
      result.add(new BooleanType(s != null && s.matches
          (RegexConstants.DATE_TIME_REGEX)).noExtensions());
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcIsDate(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else {
      result.add(new BooleanType(asFHIRPathDate(focus.get(0)) != null).noExtensions());
    }
    return result;
  }

  private List<Base> funcToDate(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() > 1) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_NO_COLLECTION, "toDate", focus.size());
    }
    if (focus.size() == 1) {
      String s = asFHIRPathDate(focus.get(0));
      if (s != null) {
        result.add(new DateType(s).noExtensions());
      }
    }
    return result;
  }

  /**
   * The item as a FHIRPath date string, or null if it isn't one and can't be converted to one: a date
   * as it is, the date part of a dateTime or instant (the timezone is not applied), or a string in the
   * form YYYY[-MM[-DD]] that is a real date. Works on the type name and the primitive value, so the
   * element model and the generated classes are treated the same way
   */
  private String asFHIRPathDate(Base item) {
    if (item.hasType("date")) {
      return FHIRPathDates.isDate(item.primitiveValue()) ? item.primitiveValue() : null;
    } else if (item.hasType("dateTime", "instant")) {
      return FHIRPathDates.datePart(item.primitiveValue());
    } else if (item.hasType(FHIR_TYPES_STRING)) {
      return FHIRPathDates.isDate(item.primitiveValue()) ? item.primitiveValue() : null;
    } else {
      return null;
    }
  }

  private List<Base> funcConformsTo(ExecutionContext context, List<Base> focus, ExpressionNode expr) throws FHIRException {
    if (hostServices == null) {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_HO_HOST_SERVICES, "conformsTo");
    }
    List<Base> result = new ArrayList<Base>();
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else {
      String url = convertToString(context.frame, execute(context, baseToList(context.thisItem), expr.getParameters().get(0), true));
      result.add(new BooleanType(hostServices.conformsToProfile(this, context.appInfo, context.frame, focus.get(0), url)).noExtensions());
    }
    return result;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "non-overlapping alternation with bounded optional groups, safe")
  private List<Base> funcIsTime(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof TimeType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof StringType) {
      String s = convertToString(focus.get(0));
      result.add(new BooleanType(s != null && s.matches
          ("(T)?([01][0-9]|2[0-3])(:[0-5][0-9](:([0-5][0-9]|60))?)?(\\.[0-9]+)?(Z|(\\+|-)((0[0-9]|1[0-3]):[0-5][0-9]|14:00))?")).noExtensions());
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcIsString(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (!(focus.get(0) instanceof DateTimeType) && !(focus.get(0) instanceof TimeType)) {
      result.add(new BooleanType(true).noExtensions());
    } else { 
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  private List<Base> funcIsQuantity(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    // also not checking the optional parameter for units
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof IntegerType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof DecimalType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (makeQuantity(focus.get(0)) instanceof Quantity) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof BooleanType) {
      result.add(new BooleanType(true).noExtensions());
    } else  if (focus.get(0) instanceof StringType) {
      Quantity q = parseQuantityString(focus.get(0).primitiveValue());
      result.add(new BooleanType(q != null).noExtensions());
    } else {
      result.add(new BooleanType(false).noExtensions());
    }
    return result;
  }

  public Quantity parseQuantityString(String s) {
    if (s == null) {
      return null;
    }
    s = s.trim();
    if (s.contains(" ")) {
      String v = s.substring(0, s.indexOf(" ")).trim();
      s = s.substring(s.indexOf(" ")).trim();
      if (!isDecimalText(v) || !isNormalSizeDecimal(v)) {
        return null;
      }
      if (s.length() >= 2 && s.startsWith("'") && s.endsWith("'")) {
        return Quantity.fromUcum(v, s.substring(1, s.length()-1)).setUnit(s.substring(1, s.length()-1));
      }
      if (s.equals("year") || s.equals("years")) {
        // the UCUM year: until the committee decides what a calendar year from a string is, it keeps the unit it
        // parsed to, so that it prints as 1 'a' (which re-parses to the same value), not as 1 year
        return Quantity.fromUcum(v, "a").setUnit("a");
      } else if (s.equals("month") || s.equals("months")) {
        return Quantity.fromUcum(v, "mo").setUnit("mo"); // (as for year)
      } else if (s.equals("week") || s.equals("weeks")) {
        return Quantity.fromUcum(v, "wk").setUnit(s);
      } else if (s.equals("day") || s.equals("days")) {
        return Quantity.fromUcum(v, "d").setUnit(s);
      } else if (s.equals("hour") || s.equals("hours")) {
        return Quantity.fromUcum(v, "h").setUnit(s);
      } else if (s.equals("minute") || s.equals("minutes")) {
        return Quantity.fromUcum(v, "min").setUnit(s);
      } else if (s.equals("second") || s.equals("seconds")) {
        return Quantity.fromUcum(v, "s").setUnit(s);
      } else if (s.equals("millisecond") || s.equals("milliseconds")) {
        return Quantity.fromUcum(v, "ms").setUnit(s);
      } else {
        return null;
      } 
    } else {
      if (isDecimalText(s) && isNormalSizeDecimal(s)) {
        return new Quantity().setValue(new BigDecimal(s)).setSystem("http://unitsofmeasure.org").setCode("1").setUnit("1");
      } else {
        return null;
      } 
    }
  }


  private List<Base> funcIsDecimal(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.isEmpty()) {
      return result; // nothing to convert: empty
    }
    focus = asSystemPrimitives(focus);
    if (focus.size() != 1) {
      result.add(new BooleanType(false).noExtensions());
    } else if (focus.get(0) instanceof IntegerType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof BooleanType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof DecimalType) {
      result.add(new BooleanType(true).noExtensions());
    } else if (focus.get(0) instanceof StringType) {
      result.add(new BooleanType(isDecimalText(convertToString(focus.get(0))) && isNormalSizeDecimal(convertToString(focus.get(0)))).noExtensions());
    } else {
      result.add(new BooleanType(false).noExtensions());
    } 
    return result;
  }

  private List<Base> funcCount(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    result.add(new IntegerType(focus.size()).noExtensions());
    return result;
  }

  private List<Base> funcSkip(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> n1 = execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true);
    if (n1.isEmpty()) {
      return new ArrayList<Base>();
    }
    int i1 = Integer.parseInt(n1.get(0).primitiveValue());

    List<Base> result = new ArrayList<Base>();
    for (int i = Math.max(i1, 0); i < focus.size(); i++) {
      result.add(focus.get(i));
    } 
    return result;
  }

  private List<Base> funcTail(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    for (int i = 1; i < focus.size(); i++) {
      result.add(focus.get(i));
    } 
    return result;
  }


  private class FHIRPathBaseSorter implements Comparator<Base> {

    private ExecutionContext context;
    private ExpressionNode expr;

    public FHIRPathBaseSorter(IWorkerContext worker, ExecutionContext context, ExpressionNode expr) {
      this.context = context;
      this.expr = expr;
    }

    @Override
    public int compare(Base o1, Base o2) {
      // each comparison is charged to the run's clock: sort() without criteria compares n log n times, and nothing
      // else would check the limits while it does
      checkLimits(context, expr, null);
      if (expr.getParameters().size() == 0) {
        // natural sort order
        return compareNatural(o1, o2, null);
      }
      for (ExpressionNode p : expr.getParameters()) {
        boolean reversed = false;
        ExpressionNode pf = p;
        if (pf.getKind() == Kind.Unary) {
          reversed = true;
          pf = pf.getOpNext();
        }
        Base b1 = executeExpression(o1, pf);  
        Base b2 = executeExpression(o2, pf);
        int res = compareNatural(b1, b2, pf.toString());
        if (res != 0) {
          return reversed ? -res : res;
        }
      }    
      return 0;
    }

    private Base executeExpression(Base b, ExpressionNode pf) {
      List<Base> focus = new ArrayList<Base>();
      focus.add(b);
      focus = execute(changeThis(context, b), focus, pf, true);
      if (focus.size() == 0) {
        return null;
      } else if (focus.size() > 1) {
        throw new FHIRException(worker.formatMessage(I18nConstants.FHIRPATH_MUTIPLE_VALUES_IN_SORT, pf.toString()));
      } else {
        return focus.get(0);
      }
    }

    private int compareNatural(Base o1, Base o2, String sorter) {
      if (o1 == null && o2 == null) {
        return 0;
      }
      if (o1 == null) {
        return 1;
      }
      if (o2 == null) {
        return -1;
      }
      
      if (!isComparableTypes(o1.fhirType(), o2.fhirType())) {
        throw new FHIRException(worker.formatMessage(sorter == null ? I18nConstants.FHIRPATH_MUTIPLE_SORT_TYPE_PROBLEM_NATURAL : I18nConstants.FHIRPATH_MUTIPLE_SORT_TYPE_PROBLEM, o1.fhirType(), o2.fhirType(), sorter));
      }
      String s1 = o1.primitiveValue();
      String s2 = o2.primitiveValue();
      if (Utilities.existsInList(o1.fhirType(), "integer", "unsignedInt", "positiveInt", "integer64")) {
        return Integer.compare(Integer.parseInt(s1),Integer.parseInt(s2));
      } else if (Utilities.existsInList(o1.fhirType(), "decimal")) {
        return Double.compare(Double.parseDouble(s1),Double.parseDouble(s2));
      } else if (Utilities.existsInList(o1.fhirType(), "boolean")) {
        return s2.compareTo(s1); // order is deliberately reverse
      } else {
        return s1.compareTo(s2); // order is deliberately reverse
      }
    }

    private boolean isComparableTypes(String t1, String t2) {
      if (!Utilities.existsInList(t1, "integer", "unsignedInt", "positiveInt", "decimal", "boolean", "date", "dateTime", "time", "instant", "string", "code", "url", "uri", "uuid", "oid", "canonical", "integer64")) {
        return false;
      }
      if (!Utilities.existsInList(t2, "integer", "unsignedInt", "positiveInt", "decimal", "boolean", "date", "dateTime", "time", "instant", "string", "code", "url", "uri", "uuid", "oid", "canonical", "integer64")) {
        return false;
      }
      if (Utilities.existsInList(t1, "integer", "unsignedInt", "positiveInt", "integer64") && Utilities.existsInList(t2, "integer", "unsignedInt", "positiveInt", "integer64")) {
        return true;
      }
      if (Utilities.existsInList(t1, "boolean") && Utilities.existsInList(t2, "boolean")) {
        return true;
      }
      if (Utilities.existsInList(t1, "decimal") && Utilities.existsInList(t2, "decimal")) {
        return true;
      }
      if (Utilities.existsInList(t1, "time") && Utilities.existsInList(t2, "time")) {
        return true;
      }
      if (Utilities.existsInList(t1, "date", "dateTime", "instant") && Utilities.existsInList(t2, "date", "dateTime", "instant")) {
        return true;
      }
      if (Utilities.existsInList(t1, "string", "code", "url", "uri", "uuid", "oid", "canonical") && Utilities.existsInList(t2, "string", "code", "url", "uri", "uuid", "oid", "canonical")) {
        return true;
      }
      return false;
    }

  }

  private List<Base> funcSort(ExecutionContext context, List<Base> focus, ExpressionNode expr) {
    List<Base> result = new ArrayList<Base>();
    result.addAll(focus);
    Collections.sort(result, new FHIRPathBaseSorter(this.getWorker(), context, expr));
    return result;  
  }

  
  private List<Base> funcLast(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() > 0) {
      result.add(focus.get(focus.size()-1));
    } 
    return result;
  }

  private List<Base> funcFirst(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    if (focus.size() > 0) {
      result.add(focus.get(0));
    } 
    return result;
  }


  private List<Base> funcWhere(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    int index = 0; // $index: the position of the item in the focus
    List<Base> result = new ArrayList<Base>();
    List<Base> pc = new ArrayList<Base>();
    for (Base item : focus) {
      pc.clear();
      pc.add(item);
      Equality v = asBool(context, execute(changeThis(context, item).setIndex(index++), pc, exp.getParameters().get(0), true), exp);
      if (v == Equality.True) {
        result.add(item);
      } 
    }
    return result;
  }

  private List<Base> funcSelect(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    List<Base> pc = new ArrayList<Base>();
    int i = 0;
    for (Base item : focus) {
      pc.clear();
      pc.add(item);
      result.addAll(execute(changeThis(context, item).setIndex(i), pc, exp.getParameters().get(0), true));
      checkLimits(context, exp, result);
      i++;
    }
    return result;
  }

  private List<Base> funcCoalesce(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    // iterate over all the parameters, and return the first one that has a value
    for (ExpressionNode p : exp.getParameters()) {
      List<Base> pc = execute(context, focus, p, true);
      if (pc.size() > 0) {
        return pc;
      }
    }

    // no result from any of the parameters, so return an empty list
    List<Base> result = new ArrayList<Base>();
    return result;
  }

  private List<Base> funcItem(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws FHIRException {
    List<Base> result = new ArrayList<Base>();
    String s = convertToString(context.frame, execute(context, baseToList(context.thisItem), exp.getParameters().get(0), true));
    if (Utilities.isInteger(s) && Integer.parseInt(s) >= 0 && Integer.parseInt(s) < focus.size()) {
      result.add(focus.get(Integer.parseInt(s)));
    } 
    return result;
  }

  /**
   * Whether an item counts for exists() and empty(). An element with no value and no children does not: the
   * model makes elements when they are asked for, so one may be there that the content never had (and an element
   * must have a value or children: ele-1). A resource is never made that way, and no rule says it has to have
   * content, so a resource that is there counts, whatever is in it
   */
  private boolean isPresent(Base item) {
    if (item == null) {
      return false;
    }
    if (item.isResource()) {
      return true;
    }
    return !item.isEmpty();
  }

  private List<Base> funcEmpty(ExecutionContext context, List<Base> focus, ExpressionNode exp) {
    List<Base> result = new ArrayList<Base>();
    boolean empty = true;
    for (Base f : focus) {
      if (isPresent(f)) {
        empty = false;
        break;
      }
    }
    result.add(new BooleanType(empty).noExtensions());
    return result;
  }

  private List<Base> funcNot(ExecutionContext context, List<Base> focus, ExpressionNode exp) throws PathEngineException {
    List<Base> result = new ArrayList<Base>();  
    Equality v = asBool(context, focus, exp);
    if (v != Equality.Null) {
      result.add(new BooleanType(v != Equality.True).noExtensions());
    } 
    return result;
  }

  private class ElementDefinitionMatch {
    private ElementDefinition definition;
    private ElementDefinition sourceDefinition; // if there was a content reference
    private String fixedType;
    public ElementDefinitionMatch(ElementDefinition definition, String fixedType) {
      super();
      this.definition = definition;
      this.fixedType = fixedType;
    }
    public ElementDefinition getDefinition() {
      return definition;
    }
    public ElementDefinition getSourceDefinition() {
      return sourceDefinition;
    }
    public String getFixedType() {
      return fixedType;
    }

  }

  private void getChildTypesByName(FHIRPathEvaluationFrame frame, String type, String name, TypeDetails result, ExpressionNode expr, TypeDetails focus, Set<ElementDefinition> elementDependencies, org.hl7.fhir.utilities.ExecutionLimits limits) throws PathEngineException, DefinitionException {
    checkTypeLimits(frame, limits, expr);
    if (Utilities.noString(type)) {
      throw makeException(frame, expr, I18nConstants.FHIRPATH_NO_TYPE, "", "getChildTypesByName");
    } 
    if (type.equals("http://hl7.org/fhir/StructureDefinition/xhtml")) {
      return;
    }
    if (type.equals(TypeDetails.FP_Quantity)) {
      // a System.Quantity has a value and a unit (the UCUM code, or a calendar duration keyword: see systemUnit)
      if ("value".equals(name)) {
        result.addType(TypeDetails.FP_Decimal);
      } else if ("unit".equals(name)) {
        result.addType(TypeDetails.FP_String);
      }
      return;
    }     

    if (type.equals(TypeDetails.FP_SimpleTypeInfo)) { 
      getSimpleTypeChildTypesByName(name, result);
    } else if (type.equals(TypeDetails.FP_ClassInfo)) { 
      getClassInfoChildTypesByName(name, result);
    } else {
      if (type.startsWith(Constants.NS_SYSTEM_TYPE)) {
        return;
      } 
      
      String url = null;
      if (type.contains("#")) {
        url = type.substring(0, type.indexOf("#"));
      } else {
        url = type;
      }
      String tail = "";
      StructureDefinition sd = worker.fetchTypeDefinition(url);
      if (sd == null) {
        sd = profileUtilities.findProfileStr(url, null); // #TODO: add version correctness here. It's not version correct as is
      }
      if (sd == null) {
        if (url.startsWith(TypeDetails.FP_NS)) {
          return;
        } else {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_TYPE, url, "getChildTypesByName#1");          
        }
      }
      List<StructureDefinition> sdl = new ArrayList<StructureDefinition>();
      ElementDefinitionMatch m = null;
      if (type.contains("#")) {
        List<ElementDefinitionMatch> list = getElementDefinition(frame, sd, type.substring(type.indexOf("#")+1), false, expr);
        m = list.size() == 1 ? list.get(0) : null;
      }
      if (m != null && hasDataType(m.definition)) {
        if (m.fixedType != null)  {
          StructureDefinition dt = profileUtilities.findProfileStr(ProfileUtilities.sdNs(m.fixedType, null), sd);
          if (dt == null) {
            throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_TYPE, ProfileUtilities.sdNs(m.fixedType, null), "getChildTypesByName#2");
          }
          sdl.add(dt);
        } else
          for (TypeRefComponent t : m.definition.getTypeList()) {
            StructureDefinition dt = profileUtilities.findProfileStr(ProfileUtilities.sdNs(t.getCode(), null), null); // #TODO: Version correctness
            if (dt == null) {
              throw makeException(frame, expr, I18nConstants.FHIRPATH_UNKNOWN_TYPE, ProfileUtilities.sdNs(t.getCode(), null), "getChildTypesByName#3");
            }
            addTypeAndDescendents(sdl, dt, analysis.specializations);
            // also add any descendant types
          }
      } else {
        addTypeAndDescendents(sdl, sd, analysis.specializations);
        if (type.contains("#")) {
          tail = type.substring(type.indexOf("#")+1);
          if (tail.contains(".")) {
            tail = tail.substring(tail.indexOf("."));
          } else {
            tail = "";
          }
        }
      }

      for (StructureDefinition sdi : sdl) {
        String path = sdi.getSnapshot().getElementList().get(0).getPath()+tail+".";
        if (name.equals("**")) {
          assert(result.getCollectionStatus() == CollectionStatus.UNORDERED);
          for (ElementDefinition ed : sdi.getSnapshot().getElementList()) {
            checkTypeLimits(frame, limits, expr);
            if (ed.getPath().startsWith(path)) {
              if (ed.hasContentReference()) {
                String cpath = ed.getContentReference();
                if (!cpath.startsWith("#")) {
                  if (!cpath.contains("#")) {
                    throw new PathEngineException("ContentReference doesn't contain a #: "+cpath);
                  }
                  cpath = cpath.substring(cpath.indexOf("#"));
                }
                String tn = sdi.getType()+cpath;
                if (!result.hasType(worker, tn)) {
                  if (elementDependencies != null) {
                    elementDependencies.add(ed);
                  }
                  getChildTypesByName(frame, result.addType(tn), "**", result, expr, null, elementDependencies, limits);
                }
              } else {
                for (TypeRefComponent t : ed.getTypeList()) {
                  if (t.hasCode() && t.getCodeElement().hasValue()) {
                    String tn = null;
                    if (Utilities.existsInList(t.getCode(), "Element", "BackboneElement", "Base") || StructureDefinitionUtilities.isAbstractType(worker, t.getCode())) {
                      tn = sdi.getType()+"#"+ed.getPath();
                    } else {
                      tn = t.getCode();
                    }
                    if (t.getCode().equals("Resource")) {
                      for (String rn : worker.getResourceNames()) {
                        if (!result.hasType(worker, rn)) {
                          if (elementDependencies != null) {
                            elementDependencies.add(ed);
                          }
                          getChildTypesByName(frame, result.addType(rn), "**", result, expr, null, elementDependencies, limits);
                        }                  
                      }
                    } else if (!result.hasType(worker, tn)) {
                      if (elementDependencies != null) {
                        elementDependencies.add(ed);
                      }
                      getChildTypesByName(frame, result.addType(tn), "**", result, expr, null, elementDependencies, limits);
                    }
                  }
                }
              }
            }
          }      
        } else if (name.equals("*")) {
          assert(result.getCollectionStatus() == CollectionStatus.UNORDERED);
          for (ElementDefinition ed : sdi.getSnapshot().getElementList()) {
            if (ed.getPath().startsWith(path) && !ed.getPath().substring(path.length()).contains("."))
              for (TypeRefComponent t : ed.getTypeList()) {
                if (Utilities.noString(t.getCode())) { // Element.id or Extension.url
                  if (elementDependencies != null) {
                    elementDependencies.add(ed);
                  }
                  result.addType(TypeDetails.FP_String);
                } else if (t.getCode().equals("Element") || t.getCode().equals("BackboneElement")) {
                  if (elementDependencies != null) {
                    elementDependencies.add(ed);
                  }
                  result.addType(sdi.getType()+"#"+ed.getPath());
                } else if (t.getCode().equals("Resource")) {
                  if (elementDependencies != null) {
                    elementDependencies.add(ed);
                  }
                  result.addTypes(worker.getResourceNames());
                } else {
                  if (elementDependencies != null) {
                    elementDependencies.add(ed);
                  }
                  result.addType(t.getCode());
                  copyTargetProfiles(ed, t, focus, result);
                }
              }
          }
        } else {
          path = sdi.getSnapshot().getElementList().get(0).getPath()+tail+"."+name;

          List<ElementDefinitionMatch> edl = getElementDefinition(frame, sdi, path, frame.settings.allowPolymorphicNames, expr);
          for (ElementDefinitionMatch ed : edl) {
            if (ed.getDefinition().isChoice()) {
              result.setChoice(true);
            }
            if (!Utilities.noString(ed.getFixedType())) {
              if (elementDependencies != null) {
                elementDependencies.add(ed.definition);
              }
              result.addType(ed.getFixedType());
            } else if (ed.getSourceDefinition() != null) {
              ProfiledType pt = new ProfiledType(sdi.getType()+"#"+ed.definition.getPath());
              result.addType(ed.getSourceDefinition().unbounded() ? CollectionStatus.ORDERED : CollectionStatus.SINGLETON, pt);
            } else {
              for (TypeRefComponent t : ed.getDefinition().getTypeList()) {
                if (Utilities.noString(t.getCode())) {
                  if (Utilities.existsInList(ed.getDefinition().getId(), "Element.id", "Extension.url") || Utilities.existsInList(ed.getDefinition().getBase().getPath(), "Resource.id", "Element.id", "Extension.url")) { 
                    if (elementDependencies != null) {
                      elementDependencies.add(ed.definition);
                    }
                    result.addType(TypeDetails.FP_String);
                  }
                  break; // throw new PathEngineException("Illegal reference to primitive value attribute @ "+path);
                }

                ProfiledType pt = null;
                if (t.getCode().equals("Element") || t.getCode().equals("BackboneElement") || isAbstractType(t.getCode())) {
                  pt = new ProfiledType(sdi.getUrl()+"#"+path);
                } else if (t.getCode().equals("Resource")) {
                  if (elementDependencies != null) {
                    elementDependencies.add(ed.definition);
                  }
                  result.addTypes(worker.getResourceNames());
                } else {
                  pt = new ProfiledType(t.getWorkingCode());
                }
                if (pt != null) {
                  if (t.hasProfile()) {
                    pt.addProfiles(t.getProfileList());
                  }
                  if (ed.getDefinition().hasBinding()) {
                    pt.addBinding(ed.getDefinition().getBinding());
                  }
                  if (elementDependencies != null) {
                    elementDependencies.add(ed.definition);
                  }
                  result.addType(ed.definition.unbounded() ? CollectionStatus.ORDERED : CollectionStatus.SINGLETON, pt);
                  copyTargetProfiles(ed.getDefinition(), t, focus, result);
                }
              }
            }
          }
        }
      }
    }
  }

  private void copyTargetProfiles(ElementDefinition ed, TypeRefComponent t, TypeDetails focus, TypeDetails result) {
    if (t.hasTargetProfile()) {
      for (CanonicalType u : t.getTargetProfileList()) {
        result.addTarget(u.primitiveValue());
      }
    } else if (focus != null && focus.hasType("CodeableReference") && ed.getPath().endsWith(".reference") && focus.getTargets() != null) { // special case, targets are on parent
      for (String s : focus.getTargets()) {
        result.addTarget(s);
      }
    }
  }

  private void addTypeAndDescendents(List<StructureDefinition> sdl, StructureDefinition dt, List<StructureDefinition> types) {
    sdl.add(dt);
    for (StructureDefinition sd : types) {
      if (sd.hasBaseDefinition() && sd.getBaseDefinitionNoVersion().equals(dt.getUrl()) && sd.getDerivation() == TypeDerivationRule.SPECIALIZATION) {
        addTypeAndDescendents(sdl, sd, types);
      }
    }  
  }

  private void getClassInfoChildTypesByName(String name, TypeDetails result) {
    if (name.equals("namespace")) {
      result.addType(TypeDetails.FP_String);
    }
    if (name.equals("name")) {
      result.addType(TypeDetails.FP_String);
    }
  }


  private void getSimpleTypeChildTypesByName(String name, TypeDetails result) {
    if (name.equals("namespace")) {
      result.addType(TypeDetails.FP_String);
    }
    if (name.equals("name")) {
      result.addType(TypeDetails.FP_String);
    }
  }


  public List<ElementDefinitionMatch> getElementDefinition(StructureDefinition sd, String path, boolean allowTypedName, ExpressionNode expr) throws PathEngineException {
    return getElementDefinition(legacyFrame(), sd, path, allowTypedName, expr);
  }

  private List<ElementDefinitionMatch> getElementDefinition(FHIRPathEvaluationFrame frame, StructureDefinition sd, String path, boolean allowTypedName, ExpressionNode expr) throws PathEngineException {
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (ed.getPath().equals(path)) {
        if (ed.hasContentReference()) {
          ElementDefinitionMatch res = getElementDefinitionById(sd, ed.getContentReference());
          if (res == null) {
            throw new PathEngineException("Unable to find "+ed.getContentReference()+" in "+sd.getUrl());
          } else {
            res.sourceDefinition = ed;
          }
          return ml(res);
        } else {
          return ml(new ElementDefinitionMatch(ed, null));
        }
      }
      if (ed.getPath().endsWith("[x]") && path.startsWith(ed.getPath().substring(0, ed.getPath().length()-3)) && path.length() == ed.getPath().length()-3) {
        return ml(new ElementDefinitionMatch(ed, null));
      }
      if (allowTypedName && ed.getPath().endsWith("[x]") && path.startsWith(ed.getPath().substring(0, ed.getPath().length()-3)) && path.length() > ed.getPath().length()-3) {
        String s = Utilities.uncapitalize(path.substring(ed.getPath().length()-3));
        if (analysis.primitiveTypes.contains(s)) {
          return ml(new ElementDefinitionMatch(ed, s));
        } else {
          return ml(new ElementDefinitionMatch(ed, path.substring(ed.getPath().length()-3)));
        }
      }
      if (ed.getPath().contains(".") && path.startsWith(ed.getPath()+".") && (ed.getTypeList().size() > 0) && !isAbstractType(ed.getTypeList())) {
        // now we walk into the type.
        if (ed.getTypeList().size() > 1) { // if there's more than one type, the test above would fail this, but we can get here with CDA
          List<ElementDefinitionMatch> list = new ArrayList<>();
          // for each type, does it have the next node in the path? 
          for (TypeRefComponent tr : ed.getTypeList()) {
            StructureDefinition nsd = profileUtilities.findProfileStr(ProfileUtilities.sdNs(tr.getCode(), null), sd);
            if (nsd == null) { 
              throw makeException(frame, expr, I18nConstants.FHIRPATH_NO_TYPE, ed.getTypeList().get(0).getCode(), "getElementDefinition");
            }
            List<ElementDefinitionMatch> edl = getElementDefinition(frame, nsd, nsd.getId()+path.substring(ed.getPath().length()), allowTypedName, expr);
            list.addAll(edl);
          }
          return list;
        }
        StructureDefinition nsd = profileUtilities.findProfileStr(ProfileUtilities.sdNs(ed.getTypeList().get(0).getCode(), null), sd);
        if (nsd == null) { 
          throw makeException(frame, expr, I18nConstants.FHIRPATH_NO_TYPE, ed.getTypeList().get(0).getCode(), "getElementDefinition");
        }
        return getElementDefinition(frame, nsd, nsd.getId()+path.substring(ed.getPath().length()), allowTypedName, expr);
      }
      if (ed.hasContentReference() && path.startsWith(ed.getPath()+".")) {
        ElementDefinitionMatch m = getElementDefinitionById(sd, ed.getContentReference());
        if (m == null) {
          throw new PathEngineException("Unable to find path "+path+" with a content reference of "+ed.getContentReference()+" in "+sd.getUrl());          
        } else {
          List<ElementDefinitionMatch> res = getElementDefinition(frame, sd, m.definition.getPath()+path.substring(ed.getPath().length()), allowTypedName, expr);
          // the path continues past the element that holds the content reference, so the match is a child of the
          // referenced element and keeps its own cardinality; sourceDefinition is only for the referring element itself
          return res;
        }
      }
    }
    return ml(null);
  }

  private List<ElementDefinitionMatch> ml(ElementDefinitionMatch item) {
    List<ElementDefinitionMatch> list = new ArrayList<>();
    if (item != null) {
      list.add(item);
    }
    return list;
  }

  private boolean isAbstractType(List<TypeRefComponent> list) {
    if (list.size() != 1) {
      return false;
    } else {
      return isAbstractType(list.get(0).getCode());
    }
  }

  private boolean isAbstractType(String code) {
    StructureDefinition sd = worker.fetchTypeDefinition(code);
    return sd != null && sd.getAbstract() && sd.getKind() != StructureDefinitionKind.RESOURCE;
  }

  
  private boolean hasType(ElementDefinition ed, String s) {
    for (TypeRefComponent t : ed.getTypeList()) {
      if (s.equalsIgnoreCase(t.getCode())) {
        return true;
      }
    }
    return false;
  }

  private boolean hasDataType(ElementDefinition ed) {
    return ed.hasType() && !(ed.getTypeList().get(0).getCode().equals("Element") || ed.getTypeList().get(0).getCode().equals("BackboneElement") || isAbstractType(ed.getTypeList().get(0).getCode()));
  }

  private ElementDefinitionMatch getElementDefinitionById(StructureDefinition sd, String ref) {
    StructureDefinition sdt = sd; 
    Set<StructureDefinition> sdtSeen = new HashSet<>(); // bases that go round in a circle end the search
    while (sdt != null && sdtSeen.add(sdt)) {
      if (ref.startsWith(sdt.getUrl()+"#")) {
        ref = ref.replace(sdt.getUrl()+"#", "#");
        break;
      }
      sdt = profileUtilities.findProfile(sdt.getBaseDefinitionElement(), sdt);
    }
    for (ElementDefinition ed : sd.getSnapshot().getElementList()) {
      if (ref.equals("#"+ed.getId())) {
        return new ElementDefinitionMatch(ed, null);
      }
    }
    return null;
  }

  /** given an element definition in a profile, what element contains the differentiating fixed 
   * for the element, given the differentiating expression. The expression is only allowed to 
   * use a subset of FHIRPath
   * 
   * @param profile
   * @param element
   * @return
   * @throws PathEngineException 
   * @throws DefinitionException 
   */
  public TypedElementDefinition evaluateDefinition(ExpressionNode expr, StructureDefinition profile, TypedElementDefinition element, StructureDefinition source, boolean dontWalkIntoReferences) throws DefinitionException {
    return evaluateDefinition(legacyFrame(), expr, profile, element, source, dontWalkIntoReferences);
  }

  /**
   * as evaluateDefinition(expr, profile, element, source, dontWalkIntoReferences), with the settings of the frame
   */
  public TypedElementDefinition evaluateDefinition(FHIRPathEvaluationFrame frame, ExpressionNode expr, StructureDefinition profile, TypedElementDefinition element, StructureDefinition source, boolean dontWalkIntoReferences) throws DefinitionException {
    StructureDefinition sd = profile;
    TypedElementDefinition focus = null;
    boolean okToNotResolve = false;

    if (expr.getKind() == Kind.Name) {
      // a slice that has a slicing is resliced: the slicing is for its reslices, and the slice is still the element to look in
      if (element.getElement().hasSlicing() && !element.getElement().hasSliceName()) {
        ElementDefinition slice = pickMandatorySlice(sd, element.getElement());
        if (slice == null) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_NAME_ALREADY_SLICED, element.getElement().getId());
        }
        element = new TypedElementDefinition(slice);
      }

      if (expr.getName().equals("$this")) {
        focus = element;
      } else { 
        SourcedChildDefinitions childDefinitions;
        childDefinitions = profileUtilities.getChildMap(sd, element.getElement(), false);
        // if that's empty, get the children of the type
        if (childDefinitions.getList().isEmpty()) {

          sd = fetchStructureByType(frame, element, expr);
          if (sd == null) {
            throw makeException(frame, expr, I18nConstants.FHIRPATH_RESOLVE_DISCRIMINATOR_CANT_FIND, element.getElement().getTypeList().get(0).getProfileList(), element.getElement().getId());
          }
          childDefinitions = profileUtilities.getChildMap(sd, sd.getSnapshot().getElementFirstRep(), false);
        }
        for (ElementDefinition t : childDefinitions.getList()) {
          if (tailMatches(t, expr.getName()) && (!t.hasSlicing() || t.hasSliceName())) { // not the slicer. A slice that has a slicing is resliced, and it's a slice like any other; // GG: slicing is a problem here. This is for an exetnsion with a fixed value (type slicing) 
            focus = new TypedElementDefinition(t);
            break;
          }
        }
      }
    } else if (expr.getKind() == Kind.Function) {
      if ("resolve".equals(expr.getName())) {
        if (element.getTypes().size() == 0) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_RESOLVE_NO_TYPE, element.getElement().getId());
        }
        if (element.getTypes().size() > 1) {
          throw makeExceptionPlural(frame, element.getTypes().size(), expr, I18nConstants.FHIRPATH_DISCRIMINATOR_RESOLVE_MULTIPLE_TYPES, element.getElement().getId());
        }
        if (!element.getTypes().get(0).hasTarget()) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_RESOLVE_NOT_REFERENCE, element.getElement().getId(), element.getElement().getTypeList().get(0).getCode()+")");
        }
        if (element.getTypes().get(0).getTargetProfileList().isEmpty()) {
          // not the plural message: it has no text for one, which is what some languages use for none
          throw makeException(frame, expr, I18nConstants.FHIRPATH_RESOLVE_DISCRIMINATOR_NO_TARGETS, element.getElement().getId());
        }
        if (element.getTypes().get(0).getTargetProfileList().size() != 1) {
          throw makeExceptionPlural(frame, element.getTypes().get(0).getTargetProfileList().size(), expr, I18nConstants.FHIRPATH_RESOLVE_DISCRIMINATOR_NO_TARGET, element.getElement().getId());
        }
        sd = profileUtilities.findProfile(element.getTypes().get(0).getTargetProfileList().get(0), profile);
        if (sd == null) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_RESOLVE_DISCRIMINATOR_CANT_FIND, element.getTypes().get(0).getTargetProfileList(), element.getElement().getId());
        }
        if (!sd.hasSnapshot()) {
          throw makeException(frame, expr, I18nConstants.SNAPSHOT_IS_EMPTY, sd.getUrl());
        }
        focus = new TypedElementDefinition(sd.getSnapshot().getElementFirstRep());
      } else if ("extension".equals(expr.getName())) {
        if (expr.getParameters().size() != 1 || expr.getParameters().get(0).getConstant() == null) {
          // the parameter has to be the url of the extension, as a constant
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_CANT_FIND, expr.toString(), source.getUrl(), element.getElement().getId(), profile.getUrl());
        }
        String targetUrl = expr.getParameters().get(0).getConstant().primitiveValue();
        SourcedChildDefinitions childDefinitions = profileUtilities.getChildMap(sd, element.getElement(), true);
        for (ElementDefinition t : childDefinitions.getList()) {
          if (t.getPath().endsWith(".extension") && t.hasSliceName()) {
            StructureDefinition exsd = (t.getTypeList() == null || t.getTypeList().isEmpty() || t.getTypeList().get(0).getProfileList().isEmpty()) ?
                null : profileUtilities.findProfile(t.getTypeList().get(0).getProfileList().get(0), profile);
            // up the bases to the one that is derived from Extension itself. Bases that go round in a circle never get there
            Set<StructureDefinition> exsdSeen = new HashSet<>();
            while (exsd != null && !"http://hl7.org/fhir/StructureDefinition/Extension".equals(exsd.getBaseDefinitionNoVersion())) {
              if (!exsdSeen.add(exsd)) {
                exsd = null;
                break;
              }
              exsd = profileUtilities.findProfile(exsd.getBaseDefinitionElement(), exsd);
            }
            if (exsd != null && exsd.getUrl().equals(targetUrl)) {
              if (profileUtilities.getChildMap(sd, t, false).getList().isEmpty()) {
                sd = exsd;
              }
              focus = new TypedElementDefinition(t);
              break;
            }
          }
        }
        if (focus == null) { 
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_CANT_FIND_EXTENSION, expr.toString(), targetUrl, element.getElement().getId(), sd.getUrl());
        }
      } else if ("ofType".equals(expr.getName())) {
        if (!element.getElement().hasType()) {
          throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_TYPE_NONE, element.getElement().getId());
        }
        List<String> atn = new ArrayList<>();
        for (TypeRefComponent tr : element.getTypes()) {
          if (!tr.hasCode()) {
            throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_NO_CODE, element.getElement().getId());
          }
          atn.add(tr.getCode());
        }
        String stn = expr.getParameters().get(0).getName();  
        okToNotResolve = true;
        if ((atn.contains(stn))) {
          if (element.getTypes().size() > 1) {
            focus = new TypedElementDefinition( element.getSrc(), element.getElement(), stn);
          } else {
            focus = element;
          }
        }
      } else {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_BAD_NAME, expr.getName());
      }
    } else if (expr.getKind() == Kind.Group) {
      throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_BAD_SYNTAX_GROUP, expr.toString());
    } else if (expr.getKind() == Kind.Constant) {
      throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_BAD_SYNTAX_CONST);
    }

    if (focus == null) { 
      if (okToNotResolve) {
        return null;
      } else {
        throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_CANT_FIND, expr.toString(), source.getUrl(), element.getElement().getId(), profile.getUrl());
      }
    } else {
      // gdg 26-02-2022. If we're walking towards a resolve() and we're on a reference, and  we try to walk into the reference
      // then we don't do that. .resolve() is allowed on the Reference.reference, but the target of the reference will be defined
      // on the Reference, not the reference.reference.
      ExpressionNode next = expr.getInner();
      if (dontWalkIntoReferences && focus.hasType("Reference") && next != null && next.getKind() == Kind.Name && next.getName().equals("reference")) {
        next = next.getInner();
      }
      if (next == null) {
        return focus;
      } else {
        return evaluateDefinition(frame, next, sd, focus, profile, dontWalkIntoReferences);
      }
    }
  }

  private ElementDefinition pickMandatorySlice(StructureDefinition sd, ElementDefinition element) throws DefinitionException {
    List<ElementDefinition> list = profileUtilities.getSliceList(sd, element);
    for (ElementDefinition ed : list) {
      if (ed.getMin() > 0) {
        return ed;
      }
    }
    return null;
  }


  private StructureDefinition fetchStructureByType(FHIRPathEvaluationFrame frame, TypedElementDefinition ed, ExpressionNode expr) throws DefinitionException {
    if (ed.getTypes().size() == 0) {
      throw makeException(frame, expr, I18nConstants.FHIRPATH_DISCRIMINATOR_NOTYPE, ed.getElement().getId());
    }
    if (ed.getTypes().size() > 1) {
      throw makeExceptionPlural(frame, ed.getTypes().size(), expr, I18nConstants.FHIRPATH_DISCRIMINATOR_MULTIPLE_TYPES, ed.getElement().getId());
    }
    if (ed.getTypes().get(0).getProfileList().size() > 1) {
      throw makeExceptionPlural(frame, ed.getTypes().get(0).getProfileList().size(), expr, I18nConstants.FHIRPATH_DISCRIMINATOR_MULTIPLE_PROFILES, ed.getElement().getId());
    }
    if (ed.getTypes().get(0).hasProfile()) { 
      return profileUtilities.findProfile(ed.getTypes().get(0).getProfileList().get(0), ed.getSrc());
    } else {
      return profileUtilities.findProfileStr(ProfileUtilities.sdNs(ed.getTypes().get(0).getCode(), null), ed.getSrc());
    }
  }


  private boolean tailMatches(ElementDefinition t, String d) {
    String tail = tailDot(t.getPath());
    if (d.contains("[")) {
      return tail.startsWith(d.substring(0, d.indexOf('[')));
    } else if (tail.equals(d)) {
      return true;
    } else if (t.getTypeList().size() == 1 && t.getTypeList().get(0).getCode() != null && t.getPath() != null && t.getPath().toUpperCase().endsWith(t.getTypeList().get(0).getCode().toUpperCase())) {
      return tail.startsWith(d);
    } else if (t.getPath().endsWith("[x]") && tail.startsWith(d)) {
      return true;
    }
    return false;
  }

  private String tailDot(String path) {
    return path.substring(path.lastIndexOf(".") + 1);
  }

  private Equality asBool(ExecutionContext context, List<Base> items, ExpressionNode expr) throws PathEngineException {
    if (items.size() == 0) {
      return Equality.Null;
    } else if (items.size() == 1 && items.get(0).isBooleanPrimitive()) {
      return asBool(items.get(0), true);
    } else if (items.size() == 1) {
      return Equality.True; 
    } else {
      throw makeException(context.frame, expr, I18nConstants.FHIRPATH_UNABLE_BOOLEAN, convertToString(context.frame, items));
    }
  }

  private Equality asBoolFromInt(String s) {
    try {
      int i = Integer.parseInt(s);
      switch (i) {
      case 0: return Equality.False;
      case 1: return Equality.True;
      default: return Equality.Null;
      }
    } catch (Exception e) {
      return Equality.Null;
    }
  }

  private Equality asBoolFromDec(String s) {
    try {
      BigDecimal d = new BigDecimal(s);
      if (d.compareTo(BigDecimal.ZERO) == 0) { 
        return Equality.False;
      } else if (d.compareTo(BigDecimal.ONE) == 0) { 
        return Equality.True;
      } else {
        return Equality.Null;
      }
    } catch (Exception e) {
      return Equality.Null;
    }
  }

  private Equality asBool(Base item, boolean narrow) {
    if (item instanceof BooleanType) { 
      return boolToTriState(((BooleanType) item).booleanValue());
    } else if (item.isBooleanPrimitive()) {
      if (Utilities.existsInList(item.primitiveValue(), "true")) {
        return Equality.True;
      } else if (Utilities.existsInList(item.primitiveValue(), "false")) {
        return Equality.False;
      } else { 
        return Equality.Null;
      }
    } else if (narrow) {
      return Equality.False;
    } else if (item instanceof IntegerType || Utilities.existsInList(item.fhirType(), "integer", "positiveint", "unsignedInt")) {
      return asBoolFromInt(item.primitiveValue());
    } else if (item instanceof DecimalType || Utilities.existsInList(item.fhirType(), "decimal")) {
      return asBoolFromDec(item.primitiveValue());
    } else if (Utilities.existsInList(item.fhirType(), FHIR_TYPES_STRING)) {
      if (Utilities.existsInList(item.primitiveValue(), "true", "t", "yes", "y")) {
        return Equality.True;
      } else if (Utilities.existsInList(item.primitiveValue(), "false", "f", "no", "n")) {
        return Equality.False;
      } else if (Utilities.isInteger(item.primitiveValue())) {
        return asBoolFromInt(item.primitiveValue());
      } else if (Utilities.isDecimal(item.primitiveValue(), true)) {
        return asBoolFromDec(item.primitiveValue());
      } else {
        return Equality.Null;
      }
    } 
    return Equality.Null;
  }

  private Equality boolToTriState(boolean b) {
    return b ? Equality.True : Equality.False;
  }


  public IWorkerContext getWorker() {
    return worker;
  }

  public ProfileUtilities getProfileUtilities() {
    return profileUtilities;
  }

  // --- settings: each one is a setting in FHIRPathEngineSettings (see getSettings()) ------------------------------

  /**
   * FHIRPath says that a choice element such as Observation.value[x] is named with a plain `value`, but authors find
   * it easy to write Observation.valueString. If this is false (the default), that's an error; if it's true, it's read
   * as (Observation.value as String)
   */
  public boolean isAllowPolymorphicNames() {
    return settings.isAllowPolymorphicNames();
  }

  /**
   * FHIRPath says that a choice element such as Observation.value[x] is named with a plain `value`, but authors find
   * it easy to write Observation.valueString. If this is false (the default), that's an error; if it's true, it's read
   * as (Observation.value as String)
   */
  public void setAllowPolymorphicNames(boolean allowPolymorphicNames) {
    settings.setAllowPolymorphicNames(allowPolymorphicNames);
  }

  /**
   * Whether the string functions (contains(), startsWith(), endsWith(), indexOf(), length(), lower(), upper(),
   * toChars(), matches(), matchesFull(), replace() and replaceMatches()) also work on a focus that isn't a string, by
   * converting it to one first. FHIRPath says they only work on strings. False by default
   */
  public boolean isDoImplicitStringConversion() {
    return settings.isDoImplicitStringConversion();
  }

  /**
   * Whether the string functions (contains(), startsWith(), endsWith(), indexOf(), length(), lower(), upper(),
   * toChars(), matches(), matchesFull(), replace() and replaceMatches()) also work on a focus that isn't a string, by
   * converting it to one first. FHIRPath says they only work on strings. False by default
   */
  public void setDoImplicitStringConversion(boolean doImplicitStringConversion) {
    settings.setDoImplicitStringConversion(doImplicitStringConversion);
  }

  /**
   * FHIRPath says that what `as` and as() apply to must be a single item. If this is true, it can be a collection,
   * which they filter (like ofType()). The engine sets this to true when it's made for a version of FHIR before R5,
   * because content for those versions assumes it
   */
  public boolean isDoNotEnforceAsSingletonRule() {
    return settings.isDoNotEnforceAsSingletonRule();
  }

  /**
   * FHIRPath says that what `as` and as() apply to must be a single item. If this is true, it can be a collection,
   * which they filter (like ofType()). The engine sets this to true when it's made for a version of FHIR before R5,
   * because content for those versions assumes it
   */
  public void setDoNotEnforceAsSingletonRule(boolean doNotEnforceAsSingletonRule) {
    settings.setDoNotEnforceAsSingletonRule(doNotEnforceAsSingletonRule);
  }

  /**
   * Whether FHIR type names in is, as and ofType match whatever their case: String is FHIR.string, as is FHIR.sTRING
   * (see resolveTypeName). Off by default, as FHIRPath says: type names are case sensitive, and an unqualified name
   * that isn't a FHIR type is a System type. This is for content written for engines that didn't do that - it
   * won't work with other FHIRPath engines. It has no other effect
   */
  public boolean isFhirPathTypesCaseInsensitive() {
    return settings.isFhirPathTypesCaseInsensitive();
  }

  /**
   * Whether FHIR type names in is, as and ofType match whatever their case: String is FHIR.string, as is FHIR.sTRING
   * (see resolveTypeName). Off by default, as FHIRPath says: type names are case sensitive, and an unqualified name
   * that isn't a FHIR type is a System type. This is for content written for engines that didn't do that - it
   * won't work with other FHIRPath engines. It has no other effect
   */
  public void setFhirPathTypesCaseInsensitive(boolean fhirPathTypesCaseInsensitive) {
    settings.setFhirPathTypesCaseInsensitive(fhirPathTypesCaseInsensitive);
  }

  /** @deprecated use isFhirPathTypesCaseInsensitive */
  @Deprecated
  public boolean isDoNotEnforceAsCaseSensitive() {
    return settings.isFhirPathTypesCaseInsensitive();
  }

  /** @deprecated use setFhirPathTypesCaseInsensitive */
  @Deprecated
  public void setDoNotEnforceAsCaseSensitive(boolean doNotEnforceAsCaseSensitive) {
    settings.setFhirPathTypesCaseInsensitive(doNotEnforceAsCaseSensitive);
  }

  /**
   * Whether an expression can call a function that neither FHIRPath nor the host application services know. If this
   * is false (the default), parsing the expression fails
   */
  public boolean isAllowUknownFunctions() {
    return settings.isAllowUknownFunctions();
  }

  /**
   * Whether an expression can call a function that neither FHIRPath nor the host application services know. If this
   * is false (the default), parsing the expression fails
   */
  public void setAllowUknownFunctions(boolean allowUknownFunctions) {
    settings.setAllowUknownFunctions(allowUknownFunctions);
  }

  /**
   * Some R2 and R3 constraints assume that != is true when one side is empty, where FHIRPath says the result is
   * empty. If this is true, != works that way; set it when running constraints from R2 or R3. That is its only
   * effect, and it might be renamed in the future
   */
  public boolean isLegacyMode() {
    return settings.isLegacyMode();
  }

  /**
   * Some R2 and R3 constraints assume that != is true when one side is empty, where FHIRPath says the result is
   * empty. If this is true, != works that way; set it when running constraints from R2 or R3. That is its only
   * effect, and it might be renamed in the future
   */
  public void setLegacyMode(boolean legacyMode) {
    settings.setLegacyMode(legacyMode);
  }

  /**
   * If this has a value, it is added to every error message, to help a user find the expression when it is in some
   * bigger document
   */
  public String getLocation() {
    return location;
  }

  /**
   * If this has a value, it is added to every error message, to help a user find the expression when it is in some
   * bigger document
   */
  public void setLocation(String location) {
    this.location = location;
  }

  /**
   * A frame for the methods that don't take one: the engine's settings, and the engine's location. For legacy,
   * single-threaded use only (see the class javadoc)
   */
  private FHIRPathEvaluationFrame legacyFrame() {
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(settings);
    frame.location = location;
    return frame;
  }

  /**
   * How long matches() and matchesFull() can run a regex for before it is stopped, in milliseconds
   */
  public long getRegexTimeoutMillis() {
    return settings.getRegexTimeoutMillis();
  }

  /**
   * How long matches() and matchesFull() can run a regex for before it is stopped, in milliseconds
   */
  public void setRegexTimeoutMillis(long regexTimeoutMillis) {
    settings.setRegexTimeoutMillis(regexTimeoutMillis);
  }

  /**
   * The engine asks the host application services about a name that isn't an element, in case it's an implicit
   * constant. If this is true, it asks them first, and a constant they know hides any element with that name
   */
  public boolean isCheckWithHostServicesBeforeHand() {
    return settings.isCheckWithHostServicesBeforeHand();
  }

  /**
   * The engine asks the host application services about a name that isn't an element, in case it's an implicit
   * constant. If this is true, it asks them first, and a constant they know hides any element with that name
   */
  public void setCheckWithHostServicesBeforeHand(boolean checkWithHostServicesBeforeHand) {
    settings.setCheckWithHostServicesBeforeHand(checkWithHostServicesBeforeHand);
  }

  /**
   * FHIRPath strings are in single quotes. If this is true, double quotes can be used as well, as some
   * implementations allow
   */
  public boolean isAllowDoubleQuotes() {
    return settings.isAllowDoubleQuotes();
  }

  /**
   * FHIRPath strings are in single quotes. If this is true, double quotes can be used as well, as some
   * implementations allow
   */
  public void setAllowDoubleQuotes(boolean allowDoubleQuotes) {
    settings.setAllowDoubleQuotes(allowDoubleQuotes);
  }

  /**
   * Turn this on when checking expressions for SQL on FHIR: then the type check warns when a choice element is used
   * without ofType() (a column needs a single type), and when ofType() is used on something that isn't a choice
   */
  public boolean isEmitSQLonFHIRWarning() {
    return settings.isEmitSQLonFHIRWarning();
  }

  /**
   * Turn this on when checking expressions for SQL on FHIR: then the type check warns when a choice element is used
   * without ofType() (a column needs a single type), and when ofType() is used on something that isn't a choice
   */
  public void setEmitSQLonFHIRWarning(boolean emitSQLonFHIRWarning) {
    settings.setEmitSQLonFHIRWarning(emitSQLonFHIRWarning);
  }

  /**
   * The terminology service options passed to the server for the terminology operations the engine needs, in memberOf(),
   * entryIn() and resourcesIn()
   */
  public ValidationOptions getTerminologyServiceOptions() {
    return settings.getTerminologyServiceOptions();
  }

  /**
   * The terminology service options passed to the server for the terminology operations the engine needs, in memberOf(),
   * entryIn() and resourcesIn()
   */
  public void setTerminologyServiceOptions(ValidationOptions terminologyServiceOptions) {
    settings.setTerminologyServiceOptions(terminologyServiceOptions);
  }

  /**
   * @deprecated this has never had any effect. Liquid uses the lexer's liquid mode (FHIRLexer.setLiquidMode)
   */
  @Deprecated(forRemoval = true)
  @SuppressWarnings("removal")
  public boolean isLiquidMode() {
    return settings.isLiquidMode();
  }

  /**
   * @deprecated this has never had any effect. Liquid uses the lexer's liquid mode (FHIRLexer.setLiquidMode)
   */
  @Deprecated(forRemoval = true)
  @SuppressWarnings("removal")
  public void setLiquidMode(boolean liquidMode) {
    settings.setLiquidMode(liquidMode);
  }

  /**
   * How long an evaluation can take, in milliseconds (MAX_EXECUTION_MILLIS unless set). An expression comes from
   * content (an invariant, say), and can be written so that it doesn't end
   */
  public long getMaxExecutionMillis() {
    return settings.getMaxExecutionMillis();
  }

  /**
   * How long an evaluation can take, in milliseconds (MAX_EXECUTION_MILLIS unless set). An expression comes from
   * content (an invariant, say), and can be written so that it doesn't end
   */
  public void setMaxExecutionMillis(long maxExecutionMillis) {
    settings.setMaxExecutionMillis(maxExecutionMillis);
  }

}
