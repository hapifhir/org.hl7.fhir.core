package org.hl7.fhir.services.sql;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Base64;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.*;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;


/**
 * How to use the Runner:
 * 
 * create a resource, and fill out:
 *   the context (supports the FHIRPathEngine)
 *   a store that handles the output 
 *   a tracker - if you want
 *   
 * Once it's created, you either run it as a batch, or in trickle mode
 * 
 *   (1) Batch Mode
 *   
 *    * provide a provider 
 *    * call execute() with a ViewDefinition
 *    * wait... (watch with an observer if you want to track progress)
 *   
 *   (2) Trickle Mode
 *    * call 'prepare', and keep the WorkContext that's returned
 *    * each time there's a resource to process, call processResource and pass in the workContext and the resource
 *    * when done, call finish(WorkContext)
 */


@Slf4j
public class Runner implements IHostApplicationServices {
  
  public interface IRunnerObserver {
    public void handleRow(Base resource, int total, int cursor);
  }
  
  public class WorkContext {
    private JsonObject vd;
    private Store store;
    protected WorkContext(JsonObject vd) {
      super();
      this.vd = vd;
    }

  }

  /**
   * The evaluation scope threaded through select recursion, and the appContext
   * handed to the FHIRPath engine. It is immutable, so a nested scope cannot
   * disturb its parent, and the row index that reaches resolveConstant always
   * belongs to the select currently being evaluated. It also carries the resource
   * being processed, which getReferenceKey() hands to the provider so that references
   * that only make sense relative to it (contained #id references, or references
   * inside a Bundle) can be resolved.
   */
  private static class ExecutionContext extends org.hl7.fhir.utilities.LimitedExecutionContext {
    private final JsonObject vd;
    private final Base rootResource;
    private final int rowIndex;

    private ExecutionContext(JsonObject vd, Base rootResource, int rowIndex, org.hl7.fhir.utilities.ExecutionLimits limits) {
      super(limits);
      this.vd = vd;
      this.rootResource = rootResource;
      this.rowIndex = rowIndex;
    }

    private ExecutionContext withRowIndex(int rowIndex) {
      return new ExecutionContext(vd, rootResource, rowIndex, getExecutionLimits());
    }
  }

  private IWorkerContext context;
  private Provider provider;
  private Storage storage;
  private IRunnerObserver observer;
  private List<String> prohibitedNames = new ArrayList<String>();
  private FHIRPathEngine fpe;

  private String resourceName;
  private String resourceType;
  private List<ValidationMessage> issues;
  private int resCount;

  /**
   * Cap on the nesting depth of the repeat directive, protecting against cyclical repeat
   * paths such as $this. Far deeper than any real FHIR resource nests.
   */
  private int maxRepeatDepth = 100;

  /**
   * Cap on the number of nodes a repeat directive may collect, protecting against repeat
   * paths whose output grows exponentially with nesting depth, such as descendants().
   */
  private int maxRepeatNodes = 100000;


  public IWorkerContext getContext() {
    return context;
  }
  public void setContext(IWorkerContext context) {
    this.context = context;
  }

  public Provider getProvider() {
    return provider;
  }
  public void setProvider(Provider provider) {
    this.provider = provider;
  }

  public Storage getStorage() {
    return storage;
  }
  public void setStorage(Storage storage) {
    this.storage = storage;
  }

  /**
   * The maximum nesting depth the repeat directive will traverse. Raising it increases
   * the risk of deep, cyclical recursion.
   *
   * @param maxRepeatDepth the maximum nesting depth; must be at least 1
   */
  public void setMaxRepeatDepth(int maxRepeatDepth) {
    if (maxRepeatDepth < 1) {
      throw new IllegalArgumentException("maxRepeatDepth must be at least 1");
    }
    this.maxRepeatDepth = maxRepeatDepth;
  }

  /**
   * The maximum number of nodes a repeat directive may collect. Raising it increases the
   * risk of unbounded time and memory consumption.
   *
   * @param maxRepeatNodes the maximum number of nodes; must be at least 1
   */
  public void setMaxRepeatNodes(int maxRepeatNodes) {
    if (maxRepeatNodes < 1) {
      throw new IllegalArgumentException("maxRepeatNodes must be at least 1");
    }
    this.maxRepeatNodes = maxRepeatNodes;
  }

  /**
   * Cap on the number of rows one resource can make: each forEach multiplies the rows by the number of items it
   * iterates, so a few nested ones can make millions of rows from one resource, and run out of memory
   */
  private int maxRows = 100000;

  /**
   * The longest processing one resource can take (ms), including the FHIRPath it runs
   */
  private long maxExecutionMillis = org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_MILLIS;

  public int getMaxRows() {
    return maxRows;
  }

  /**
   * The maximum number of rows one resource can make
   *
   * @param maxRows the maximum number of rows; must be at least 1
   */
  public void setMaxRows(int maxRows) {
    if (maxRows < 1) {
      throw new IllegalArgumentException("maxRows must be at least 1");
    }
    this.maxRows = maxRows;
  }

  public long getMaxExecutionMillis() {
    return maxExecutionMillis;
  }

  /**
   * The longest processing one resource can take (ms); 0 or less is no limit
   */
  public void setMaxExecutionMillis(long maxExecutionMillis) {
    this.maxExecutionMillis = maxExecutionMillis;
  }

  /**
   * Checks the budget of the resource being processed: the time (which the FHIRPath it runs shares), and how many rows
   * it has made
   */
  private void checkLimits(ExecutionContext ctx, int rowCount) {
    org.hl7.fhir.utilities.ExecutionLimits limits = ctx.getExecutionLimits();
    if (limits.isOutOfTime()) {
      throw new FHIRException("ViewDefinition processing of a resource didn't finish within " + limits.maxSeconds() + " seconds");
    }
    if (rowCount > maxRows) {
      throw new FHIRException("ViewDefinition produced more than " + maxRows
          + " rows for one resource; constrain the forEach expressions or raise the configured limit");
    }
  }

  public List<String> getProhibitedNames() {
    return prohibitedNames;
  }

  public void execute(JsonObject viewDefinition) {
    execute("$", viewDefinition);
  }

  public void execute(String path, JsonObject viewDefinition) {
    WorkContext wc = prepare(path, viewDefinition);
    try {
      evaluate(wc);
    } finally {
      finish(wc);
    }
  }

  private void evaluate(WorkContext wc) {
    List<Base> data = provider.fetch(resourceName);

    int i = 0;
    for (Base b : data) {
      if (observer != null) {
        observer.handleRow(b, data.size(), i);
      }
      processResource(wc.vd, wc.store, b);
      i++;
    }
  }

  public WorkContext prepare(String path, JsonObject viewDefinition) {
    WorkContext wc = new WorkContext(viewDefinition);
    if (context == null) {
      throw new FHIRException("No context provided");
    }
    fpe = new FHIRPathEngine(context);
    fpe.setMaxExecutionMillis(maxExecutionMillis);
    fpe.setHostServices(this);
    fpe.setEmitSQLonFHIRWarning(true);
    if (viewDefinition == null) {
      throw new FHIRException("No viewDefinition provided");
    }
    if (provider == null) {
      throw new FHIRException("No provider provided");
    }
    if (storage == null) {
      throw new FHIRException("No storage provided");
    }
    Validator validator = new Validator(context, fpe, prohibitedNames, storage.supportsArrays(), storage.supportsComplexTypes(), storage.needsName());
    validator.checkViewDefinition(path, viewDefinition);
    issues = validator.getIssues();
    validator.dump();
    validator.check();
    resourceName = validator.getResourceName();
    resourceType = validator.getResourceType();
    wc.store = storage.createStore(wc.vd.asString("name"), (List<Column>) wc.vd.getUserData(UserDataNames.db_columns));
    return wc;
  }
  
  public void processResource(WorkContext wc, Base b) {
    if (observer != null) {
      observer.handleRow(b, -1, resCount);
    }
    processResource(wc.vd, wc.store, b);
    resCount++;
    wc.store.flush();
  }
  
  private void processResource(JsonObject vd, Store store, Base b) {
    // Spec, "Process a Resource" step 1: a resource of another type emits nothing. Batch mode
    // fetches by type, but trickle mode hands over whatever the caller has.
    if (!resourceType.equals(typeOf(b))) {
      return;
    }
    // The resource is row 0 of its own scope: %rowIndex is 0 until a select
    // starts iterating.
    // each resource has a budget of its own (a run over many resources can rightly take a long time), which the
    // FHIRPath it runs shares: ctx is the app context the FHIRPath engine is given
    ExecutionContext ctx = new ExecutionContext(vd, b, 0, fpe.makeExecutionLimits());
    boolean ok = true;
    for (JsonObject w : vd.getJsonObjects("where")) {
      String expr = w.asString("path");
      ExpressionNode node = fpe.parse(expr);
      boolean pass = fpe.evaluateToBoolean(ctx, b, b, b, node);
      if (!pass) {
        ok = false;
        break;
      }
    }
    if (ok) {
      List<List<Cell>> rows = new ArrayList<>();
      rows.add(new ArrayList<Cell>());

      for (JsonObject select : vd.getJsonObjects("select")) {
        executeSelect(ctx, select, b, rows);
      }
      for (List<Cell> row : rows) {
        storage.addRow(store, row);
      }
    }
  }

  /**
   * The type of a resource or logical model instance, in the form that StructureDefinition.type
   * takes: a name for a type in the FHIR namespace and a URL for any other. An element model
   * instance takes it from its definition, because fhirType() gives the name that the parser gave
   * the root element, which for a logical model depends upon the format it was parsed from.
   */
  private static String typeOf(Base b) {
    return b instanceof Element ? ((Element) b).getProperty().getStructure().getType() : b.fhirType();
  }
  
  public void finish(WorkContext wc) {
    storage.finish(wc.store);
  }

  private void executeSelect(ExecutionContext ctx, JsonObject select, Base b, List<List<Cell>> rows) {
    List<Base> focus = new ArrayList<>();

    // An iterating select opens a new %rowIndex scope, numbering the elements
    // it produces. A select without one leaves the enclosing scope in place.
    boolean iterates = true;
    if (select.has("forEach")) {
      focus.addAll(executeForEach(ctx, select, b));
    } else if (select.has("forEachOrNull")) {
      focus.addAll(executeForEachOrNull(ctx, select, b));
      // Emit one synthetic null row when the iterated collection is empty, so
      // that %rowIndex still resolves to 0 and other paths yield null cells.
      if (focus.isEmpty()) {
        focus.add(null);
      }
    } else if (select.has("repeat")) {
      // The index runs over the flattened traversal, not over each level of it.
      focus.addAll(executeRepeat(ctx, select, b));
    } else {
      iterates = false;
      focus.add(b);
    }

    List<List<Cell>> tempRows = new ArrayList<>();
    tempRows.addAll(rows);
    rows.clear();

    int idx = 0;
    for (Base f : focus) {
      // the rows so far, and the copies of the pending rows this item is about to add
      checkLimits(ctx, rows.size() + tempRows.size());
      ExecutionContext fctx = iterates ? ctx.withRowIndex(idx) : ctx;
      List<List<Cell>> rowsToAdd = cloneRows(tempRows);

      for (JsonObject column : select.getJsonObjects("column")) {
        executeColumn(fctx, column, f, rowsToAdd);
      }

      // For the synthetic null row produced by an empty forEachOrNull, do
      // not descend into nested selects or unions: they would clear the
      // pending rows and add nothing back, swallowing the null row. Instead
      // ensure every column declared anywhere under this select (including
      // nested selects and unionAll branches) is present with a null cell.
      if (f != null) {
        for (JsonObject sub : select.getJsonObjects("select")) {
          executeSelect(fctx, sub, f, rowsToAdd);
        }

        executeUnionAll(fctx, select.getJsonObjects("unionAll"), f, rowsToAdd);
      } else {
        @SuppressWarnings("unchecked")
        List<Column> allColumns = (List<Column>) select.getUserData(UserDataNames.db_columns);
        if (allColumns != null) {
          for (List<Cell> row : rowsToAdd) {
            for (Column c : allColumns) {
              if (cell(row, c.getName()) == null) {
                row.add(new Cell(c));
              }
            }
          }
        }
      }

      rows.addAll(rowsToAdd);
      checkLimits(ctx, rows.size());
      idx++;
    }
  }

  private void executeUnionAll(ExecutionContext ctx, List<JsonObject> unionList,  Base b, List<List<Cell>> rows) {
    if (unionList.isEmpty()) {
      return;
    }
    List<List<Cell>> sourceRows = new ArrayList<>();
    sourceRows.addAll(rows);
    rows.clear();

    for (JsonObject union : unionList) {
      List<List<Cell>> tempRows = new ArrayList<>();
      tempRows.addAll(sourceRows);
      executeSelect(ctx, union, b, tempRows);
      rows.addAll(tempRows);
      checkLimits(ctx, rows.size());
    }
  }

  private List<List<Cell>> cloneRows(List<List<Cell>> rows) {
    List<List<Cell>> list = new ArrayList<>();
    for (List<Cell> row : rows) {
      list.add(cloneRow(row));
    }
    return list;
  }

  private List<Cell> cloneRow(List<Cell> cells) {
    List<Cell> list = new ArrayList<>();
    for (Cell cell : cells) {
      list.add(cell.copy());
    }
    return list;
  }

  private List<Base> executeForEach(ExecutionContext ctx, JsonObject focus, Base b) {
    ExpressionNode n = (ExpressionNode) focus.getUserData(UserDataNames.db_forEach);
    List<Base> result = new ArrayList<>();
    result.addAll(fpe.evaluate(ctx, b, n));
    return result;
  }

  private List<Base> executeForEachOrNull(ExecutionContext ctx, JsonObject focus, Base b) {
    ExpressionNode n = (ExpressionNode) focus.getUserData(UserDataNames.db_forEachOrNull);
    List<Base> result = new ArrayList<>();
    result.addAll(fpe.evaluate(ctx, b, n));
    return result;
  }

  @SuppressWarnings("unchecked")
  private List<Base> executeRepeat(ExecutionContext ctx, JsonObject focus, Base b) {
    List<ExpressionNode> nodes = (List<ExpressionNode>) focus.getUserData(UserDataNames.db_repeat);
    List<Base> result = new ArrayList<>();
    if (nodes != null && b != null) {
      expandRepeat(ctx, b, nodes, result, 0);
    }
    return result;
  }

  /**
   * Collects the nodes matched by the repeat directive, depth-first. The root node is
   * not included; a node reached by more than one path is added once per path, matching
   * the spec algorithm and the reference implementation.
   *
   * <p>Recursion is bounded so that a cyclical path such as $this stops with a
   * FHIRException (an Exception, which callers catch) rather than a StackOverflowError,
   * and an expression whose output grows exponentially with nesting depth, such as
   * descendants(), cannot consume unbounded time and memory.
   *
   * @param ctx the evaluation context threaded through the select recursion
   * @param b the node whose children are being visited
   * @param nodes the repeat path expressions
   * @param result the nodes collected so far
   * @param depth the nesting depth of b below the repeat root
   * @throws FHIRException when the depth or node limit is hit
   */
  private void expandRepeat(ExecutionContext ctx, Base b, List<ExpressionNode> nodes, List<Base> result, int depth) {
    if (depth >= maxRepeatDepth) {
      throw new FHIRException("ViewDefinition repeat reached the maximum nesting depth of " + maxRepeatDepth
          + "; the repeat expressions are likely cyclical (for example, a path that matches its own result)");
    }
    for (ExpressionNode node : nodes) {
      for (Base child : fpe.evaluate(ctx, b, node)) {
        checkLimits(ctx, 0);
        if (result.size() >= maxRepeatNodes) {
          throw new FHIRException("ViewDefinition repeat produced more than " + maxRepeatNodes
              + " nodes; constrain the repeat expressions or raise the configured limit");
        }
        result.add(child);
        expandRepeat(ctx, child, nodes, result, depth + 1);
      }
    }
  }

  private void executeColumn(ExecutionContext ctx, JsonObject column, Base b, List<List<Cell>> rows) {
    ExpressionNode n = (ExpressionNode) column.getUserData(UserDataNames.db_path);
    // Evaluate even when b is null: this is the synthetic null row produced by
    // an empty forEachOrNull. The engine tolerates a null base; %rowIndex still
    // resolves via resolveConstant, and field navigation yields the empty list.
    List<Base> bl2 = new ArrayList<>(fpe.evaluate(ctx, b, n));
    // a column's values go in every row: a collection column can put a lot of values in a lot of rows
    org.hl7.fhir.utilities.ExecutionLimits limits = ctx.getExecutionLimits();
    long cells = (long) rows.size() * bl2.size();
    if (limits.getMaxItems() > 0 && cells > limits.getMaxItems()) {
      throw new FHIRException("ViewDefinition produced more than " + limits.getMaxItems() + " values in a column");
    }
    Column col = (Column) column.getUserData(UserDataNames.db_column);
    if (col == null) {
      log.error("Error");
    } else {
      for (List<Cell> row : rows) {
        Cell c = cell(row, col.getName());
        if (c == null) {
          c = new Cell(col);
          row.add(c);
        }      
        if (!bl2.isEmpty()) {
          if (bl2.size() + c.getValues().size() > 1) {
            // this is a problem if collection != true or if the storage can't deal with it 
            // though this should've been picked up before now - but there are circumstances where it wouldn't be
            if (!c.getColumn().isColl()) {
              throw new FHIRException("The column "+c.getColumn().getName()+" is not allowed multiple values, but at least one row has multiple values");
            }
          }
          for (Base b2 : bl2) {
            c.getValues().add(genValue(c.getColumn(), b2));
          }
        }
      }
    }
  }


  private Value genValue(Column column, Base b) {
    if (column.getKind() == null) {
      throw new FHIRException("Attempt to add a type "+b.fhirType()+" to an unknown column type (null) for column "+column.getName()); // can't happen
    }
    switch (column.getKind()) {
    case Binary:
      if (b instanceof Base64BinaryType) {
        Base64BinaryType bb = (Base64BinaryType) b;
        return Value.makeBinary(bb.primitiveValue(), bb.getValue());
      } else if (b.isBooleanPrimitive()) { // ElementModel
        return Value.makeBinary(b.primitiveValue(), Base64.decodeBase64(b.primitiveValue()));
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to a binary column for column "+column.getName());
      }
    case Boolean:
      if (b instanceof BooleanType) {
        BooleanType bb = (BooleanType) b;
        return Value.makeBoolean(bb.primitiveValue(), bb.booleanValue());
      } else if (b.isBooleanPrimitive()) { // ElementModel
        return Value.makeBoolean(b.primitiveValue(), "true".equals(b.primitiveValue()));
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to a boolean column for column "+column.getName());
      }
    case Complex:
      if (b.isPrimitive()) {
        throw new FHIRException("Attempt to add a primitive type "+b.fhirType()+" to a complex column for column "+column.getName());
      } else {
        return Value.makeComplex(b);
      }
    case DateTime:
      if (b instanceof BaseDateTimeType) {
        BaseDateTimeType d = (BaseDateTimeType) b;
        return Value.makeDate(d.primitiveValue(), d.getValue());
      } else if (b.isPrimitive() && Utilities.existsInList(b.fhirType(), "date", "dateTime", "instant")) {
        // ElementModel does not override isDateTime() / dateTimeValue(); reconstruct via the model class.
        DateTimeType d = new DateTimeType(b.primitiveValue());
        return Value.makeDate(d.primitiveValue(), d.getValue());
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to a dateTime column for column "+column.getName());
      }
    case Decimal:
      if (b instanceof DecimalType) {
        DecimalType d = (DecimalType) b;
        return Value.makeDecimal(d.primitiveValue(), d.getValue());
      } else if (b.isPrimitive()) { // ElementModel
        return Value.makeDecimal(b.primitiveValue(), new BigDecimal(b.primitiveValue()));
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to a decimal column for column "+column.getName());
      }
    case Integer:
      // integer64 is not an IntegerType; both are 64-bit safe in the Value.
      if (b instanceof IntegerType) {
        IntegerType i = (IntegerType) b;
        return Value.makeInteger(i.primitiveValue(), i.getValue().longValue());
      } else if (b instanceof Integer64Type) {
        Integer64Type i = (Integer64Type) b;
        return Value.makeInteger(i.primitiveValue(), i.getValue());
      } else if (b.isPrimitive()) { // ElementModel
        return Value.makeInteger(b.primitiveValue(), Long.valueOf(b.primitiveValue()));
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to an integer column for column "+column.getName());
      }
    case String: 
      if (b.isPrimitive()) {
        return Value.makeString(b.primitiveValue());
      } else {
        throw new FHIRException("Attempt to add a complex type "+b.fhirType()+" to a string column for column "+column.getName());
      }
    case Time:
      if (b.fhirType().equals("time")) {
        return Value.makeString(b.primitiveValue());
      } else {
        throw new FHIRException("Attempt to add a type "+b.fhirType()+" to a time column for column "+column.getName());
      }
    default:
      throw new FHIRException("Attempt to add a type "+b.fhirType()+" to an unknown column type for column "+column.getName());
    }
  }

  private Column column(String columnName, List<Column> columns) {
    for (Column t : columns) {
      if (t.getName().equalsIgnoreCase(columnName)) {
        return t;
      }
    }
    return null;
  }

  private Cell cell(List<Cell> cells, String columnName) {
    for (Cell t : cells) {
      if (t.getColumn().getName().equalsIgnoreCase(columnName)) {
        return t;
      }
    }
    return null;
  }

  @Override
  public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    List<Base> list = new ArrayList<Base>();
    if (mode == FHIRPathConstantEvaluationMode.EXPLICIT) {
      // %rowIndex - in R5, FHIRPathEngine strips the leading '%' for EXPLICIT
      // mode before calling host services.
      if ("rowIndex".equals(name)) {
        list.add(new IntegerType(rowIndexOf(appContext)));
        return list;
      }
      JsonObject vd = viewDefinitionOf(appContext);
      JsonObject constant = vd == null ? null : findConstant(vd, name);
      if (constant != null) {
        Base b = (Base) constant.getUserData(UserDataNames.db_value);
        if (b != null) {
          list.add(b);
        }
      }
    }
    return list;
  }

  @Override
  public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    if (mode == FHIRPathConstantEvaluationMode.EXPLICIT) {
      // %rowIndex - integer singleton sourced from the runner's iteration state.
      if ("rowIndex".equals(name)) {
        return new TypeDetails(CollectionStatus.SINGLETON, "integer");
      }
      JsonObject vd = viewDefinitionOf(appContext);
      if (vd != null) {
        JsonObject constant = findConstant(vd, name);
        if (constant != null) {
          Base b = (Base) constant.getUserData(UserDataNames.db_value);
          if (b != null) {
            return new TypeDetails(CollectionStatus.SINGLETON, b.fhirType());
          }
        }
      } else if (appContext instanceof Element) {
        Element evd = (Element) appContext;
        Element constant = findConstant(evd, name);
        if (constant != null) {
          Element v = constant.getNamedChild("value");
          if (v != null) {
            return new TypeDetails(CollectionStatus.SINGLETON, v.fhirType());
          }
        }
      }
    }
    return null;
  }

  /**
   * The Runner supplies an ExecutionContext as the FHIRPath appContext, but the
   * Validator checks expressions with the bare ViewDefinition, so both forms
   * reach the host service callbacks.
   */
  private JsonObject viewDefinitionOf(Object appContext) {
    if (appContext instanceof ExecutionContext) {
      return ((ExecutionContext) appContext).vd;
    } else if (appContext instanceof JsonObject) {
      return (JsonObject) appContext;
    } else {
      return null;
    }
  }

  private Base rootResourceOf(Object appContext) {
    return appContext instanceof ExecutionContext ? ((ExecutionContext) appContext).rootResource : null;
  }

  private int rowIndexOf(Object appContext) {
    return appContext instanceof ExecutionContext ? ((ExecutionContext) appContext).rowIndex : 0;
  }

  private JsonObject findConstant(JsonObject vd, String name) {
    for (JsonObject o : vd.getJsonObjects("constant")) {
      if (name.equals(o.asString("name"))) {
        return o;
      }
    }
    return null;
  }

  private Element findConstant(Element vd, String name) {
    for (Element o : vd.getChildren("constant")) {
      if (name.equals(o.getNamedChildValue("name"))) {
        return o;
      }
    }
    return null;
  }
  
  // The FHIRPath features below need services (a reference resolver, a terminology server, a
  // profile validator, a trace sink) this runner does not have. Using one is a failure of the
  // view, reported as a FHIRException the caller can handle - never as a java.lang.Error.

  @Override
  public boolean log(String argument, List<Base> focus) {
    throw new FHIRException("The SQL on FHIR runner does not support the FHIRPath function trace()");
  }

  @Override
  public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
    switch (functionName) {
    case "getResourceKey" : return new FunctionDetails("Unique Key for resource", 0, 0);
    case "getReferenceKey" : return new FunctionDetails("Unique Key for resource that is the target of the reference", 0, 1);
    default:  return null;
    }
  }
  @Override
  public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {
    switch (functionName) {
    case "getResourceKey" : return new TypeDetails(CollectionStatus.SINGLETON, "string");
    case "getReferenceKey" : return new TypeDetails(CollectionStatus.SINGLETON, "string");
    default: throw new FHIRException("Unknown function "+functionName);
    }
  }

  @Override
  public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
    switch (functionName) {
    case "getResourceKey" : return executeResourceKey(focus);
    case "getReferenceKey" : return executeReferenceKey(rootResourceOf(appContext), focus, parameters);
    default: throw new FHIRException("Unknown function "+functionName);
    }
  }

  private List<Base> executeResourceKey(List<Base> focus) {
    List<Base> base = new ArrayList<Base>();
    if (focus.size() == 1) {
      Base res = focus.get(0);
      if (!res.hasUserData(UserDataNames.Storage_key)) {
        String key = storage.getKeyForSourceResource(res);
        if (key == null) {
          throw new FHIRException("Unidentified resource: "+res.fhirType()+"/"+res.getIdBase());
        } else {
          res.setUserData(UserDataNames.Storage_key, key);
        }
      }
      base.add(new StringType(res.getUserString(UserDataNames.Storage_key)));
    }
    return base;
  }

  private List<Base> executeReferenceKey(Base rootResource, List<Base> focus, List<List<Base>> parameters) {
    String rt = null;
    if (parameters.size() > 0) {
      rt = parameters.get(0).get(0).primitiveValue();
      if (rt.startsWith("FHIR.")) {
        rt = rt.substring(5);
      }
    }
    List<Base> base = new ArrayList<Base>();
    if (focus.size() == 1) {
      Base res = focus.get(0);
      String ref = null;
      if (res.fhirType().equals("Reference")) {
        ref = getRef(res);
      } else if (res.isPrimitive()) {
        ref = res.primitiveValue();
      } else {
        throw new FHIRException("Unable to generate a reference key based on a "+res.fhirType());
      }
      if (ref !=  null) {
        Base target = provider.resolveReference(rootResource, ref, rt);
        if (target != null) {
          // The cache slot has to be per type specifier, not one slot on the Reference: the same
          // Reference can be asked for getReferenceKey(), getReferenceKey(Patient) and
          // getReferenceKey(Observation) in one view, and those do not all resolve to the same
          // target - or to a target at all. A single slot returned whichever key was calculated
          // first for all of them
          String slot = rt == null ? UserDataNames.Storage_key : UserDataNames.Storage_key+"."+rt;
          if (!res.hasUserData(slot)) {
            String key = storage.getKeyForTargetResource(target);
            if (key == null) {
              throw new FHIRException("Unidentified resource: "+target.fhirType()+"/"+target.getIdBase());
            } else {
              res.setUserData(slot, key);
            }
          }
          base.add(new StringType(res.getUserString(slot)));
        }
      }
    }
    return base;
  }

  private String getRef(Base res) {
    Property prop = res.getChildByName("reference");
    if (prop != null && prop.getValues().size() == 1) {
      return prop.getValues().get(0).primitiveValue();
    }
    return null;
  }

  @Override
  public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier id, Base refContext) throws FHIRException {
    throw new FHIRException("The SQL on FHIR runner does not support the FHIRPath function resolve()");
  }

  @Override
  public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
    throw new FHIRException("The SQL on FHIR runner does not support the FHIRPath function conformsTo()");
  }

  @Override
  public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
    throw new FHIRException("The SQL on FHIR runner does not support the FHIRPath function memberOf()");
  }
  @Override
  public boolean paramIsType(String name, int index) {
    return "getReferenceKey".equals(name);
  }
  public List<ValidationMessage> getIssues() {
    return issues;
  }


  public Base findContainingResource(Object appContext, Base item) {
    return null;
  }
}
