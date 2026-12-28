package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.IssueMessage;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.sql.Column;
import org.hl7.fhir.services.sql.ColumnKind;
import org.hl7.fhir.services.sql.Runner;
import org.hl7.fhir.validation.ValidatorSession;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// see also org.hl7.fhir.r5.utils.sql.Validator
public class ViewDefinitionValidator extends BaseValidator {

  /**
   * What checking the expressions of a ViewDefinition for one FHIR version needs: the context for that version, and
   * a FHIRPath engine of its own that knows the SQL on FHIR functions. It's kept in the session, so every thread
   * that shares the session uses the same one. That's safe because the engine is only used with a FHIRPath frame
   * for each call, and the runner is only asked about constants and functions here, which it answers from what
   * it's passed, not from its own state
   */
  private static class VersionEvaluationContext {
    private final IWorkerContext context;
    private final Runner runner;
    private final FHIRPathEngine fpe;
    public VersionEvaluationContext(IWorkerContext context) {
      this.context = context;
      runner = new Runner();
      runner.setContext(context);

      fpe = new FHIRPathEngine(context); // we need our own customised one
      fpe.setHostServices(runner);
      fpe.setEmitSQLonFHIRWarning(true);
    }
  }

  // for the one ViewDefinition this validator is made to validate: the expressions that have been parsed, by the
  // element they're on and what they're for, so that each is parsed (and a parse error reported) once however many
  // FHIR versions the view is checked for. A failed parse is remembered as null
  private final Map<Element, Map<String, ExpressionNode>> parsedExpressions = new IdentityHashMap<>();

  public ViewDefinitionValidator(BaseValidator parent) {
    super(parent);
  }

  public boolean validateViewDefinition(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, NodeStack stack) throws FHIRException {
    boolean ok = true;
    // (whether the names of the view, its constants and its columns are valid is checked by the sql-name invariant)
    warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, vd.hasChild("name"), I18nConstants.VIEWDEFINITION_SHOULD_HAVE_NAME);

    List<Column> columns = new ArrayList<>(); // the columns of the view, as they're found

    List<VersionEvaluationContext> versions = new ArrayList<>();
    if (vd.hasChildren("fhirVersion")) {
      for (Element v : vd.getChildren("fhirVersion")) {
        String ver = v.primitiveValue();
        if (ver.equals(context.getFHIRVersion())) {
          makeDefaultContext(hostContext.getFrame(), versions);
        } else {
          try {
            makeVersionSpecificContext(hostContext.getFrame(), versions, ver);
          } catch (IOException e) {
            throw new FHIRException(e);
          }
        }
      }
    } else {
      makeDefaultContext(hostContext.getFrame(), versions);
    }

    boolean first = true;
    for (VersionEvaluationContext vec : versions) {
      String vdesc = versions.size() == 1 ? "" : " for version "+VersionUtilities.getNameForVersion(vec.context.getFHIRVersion());

      String resourceName = vd.getNamedChildValue("resource");
      if (resourceName != null) {
        if (rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, context.getResourceNamesAsSet().contains(resourceName), I18nConstants.VIEWDEFINITION_UNKNOWN_RESOURCE, resourceName)) {
          int i = 0;
          for (Element where : vd.getChildren("where")) {
            ok = checkWhere(hostContext, errors, vd, stack.push(where, i, null, null), where, resourceName, vec, vdesc, first) && ok;
            i++;
          }

          TypeDetails t = new TypeDetails(CollectionStatus.SINGLETON, resourceName);
          i = 0;
          for (Element select : vd.getChildren("select")) {
            ok = checkSelect(hostContext, errors, vd, stack.push(select, i, null, null), select, resourceName, t, columns, vec, vdesc, first) && ok;
            i++;
          }
        } 
      } else {
        ok = false;
      }
      first = false;
    }
    // The columns are left on the ViewDefinition for whoever renders it afterwards (see ViewDefinitionRenderer).
    // They're put there once they're complete, as a list that can't be changed, so that they can be read while
    // the same ViewDefinition is validated again (which works out the same columns, and replaces the list)
    vd.setUserData(UserDataNames.db_columns, List.copyOf(columns));
    return ok;
  }

  private void makeVersionSpecificContext(ValidationFrame frame, List<VersionEvaluationContext> versions, String ver) throws FHIRException, IOException {
    // kept under the version as the ViewDefinition gives it, which is what it's looked up by. (It used to be kept
    // under the version of the package that was loaded, so e.g. 4.0 was never found again, and loaded every time)
    String key = ValidatorSession.VIEW_DEFINITION_CONTEXT+"."+ver;
    VersionEvaluationContext vec = (VersionEvaluationContext) frame.getSession().getObjects().get(key);
    if (vec == null) {
      FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
      NpmPackage npm = pcm.loadPackage(VersionUtilities.packageForVersion(ver));
      SimpleWorkerContext context = new SimpleWorkerContext.SimpleWorkerContextBuilder(this.context.getModelContext()).withAllowLoadingDuplicates(true).fromPackage(npm);
      context.seal(); // it's shared by every thread that uses the session
      vec = keep(frame, key, new VersionEvaluationContext(context));
    }
    versions.add(vec);
  }

  private void makeDefaultContext(ValidationFrame frame, List<VersionEvaluationContext> versions) {
    String key = ValidatorSession.VIEW_DEFINITION_CONTEXT+"."+context.getFHIRVersion();
    VersionEvaluationContext vec = (VersionEvaluationContext) frame.getSession().getObjects().get(key);
    if (vec == null) {
      vec = keep(frame, key, new VersionEvaluationContext(context));
    }
    versions.add(vec);
  }

  /** keep the context in the session - unless another thread has put one there in the meantime, when that's the one to use */
  private VersionEvaluationContext keep(ValidationFrame frame, String key, VersionEvaluationContext vec) {
    VersionEvaluationContext existing = (VersionEvaluationContext) frame.getSession().getObjects().putIfAbsent(key, vec);
    return existing == null ? vec : existing;
  }

  private boolean checkSelect(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, NodeStack stack, Element select,
      String resourceName, TypeDetails t, List<Column> columns, VersionEvaluationContext vec, String vdesc, boolean first) {
    boolean ok = true;

    // repeat is 0..*, so it must be tested with hasChildren: hasChild throws once a select lists
    // more than one path.
    if (select.hasChild("forEach")) {
      if (select.hasChild("forEachOrNull") || select.hasChildren("repeat")) {
        rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_ITERATION_CONFLICT);
        ok = false;
      }
      Element e = select.getNamedChild("forEach");
      t = checkForEach(hostContext, errors, vd, select, stack.push(e, -1, null, null), e, resourceName, t, vec, vdesc, first);
    } else if (select.hasChild("forEachOrNull")) {
      if (select.hasChildren("repeat")) {
        rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_ITERATION_CONFLICT);
        ok = false;
      }
      Element e = select.getNamedChild("forEachOrNull");
      t = checkForEachOrNull(hostContext, errors, vd, select, stack.push(e, -1, null, null), e, resourceName, t, vec, vdesc, first);
    } else if (select.hasChildren("repeat")) {
      t = checkRepeat(hostContext, errors, vd, select, stack, resourceName, t, vec, vdesc, first);
    }

    if (t == null) {
      ok = false;
    } else {

      if (select.hasChildren("column")) {      
        int i = 0;
        for (Element e : select.getChildren("column")) {
          ok = checkColumn(hostContext, errors, vd,select, stack.push(e,  i,  null, null), e, resourceName, t, columns, vec, vdesc, first) && ok;
          i++;
        }      
      }     

      if (select.hasChildren("select")) {    
        int i = 0;
        for (Element e : select.getChildren("select")) {
          ok = checkSelect(hostContext, errors, vd, stack.push(e,  i,  null, null), e, resourceName, t, columns, vec, vdesc, first) && ok;
          i++;
        }      
      }     

      if (select.hasChildren("unionAll")) {
        ok = checkUnion(hostContext, errors, vd, select, stack, resourceName, t, columns, vec, vdesc, first) && ok;
      }
      checkColumnNamesUnique(hostContext.getFrame(), errors, stack, columns);
    }
    return ok;
  }


  /**
   * Column names must be unique across the view. The comparison ignores case, as SQL names do on
   * most databases, and as the Runner does.
   */
  private void checkColumnNamesUnique(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, List<Column> columns) {
    Map<String, String> names = new HashMap<>();
    for (Column col : columns) {
      if (col != null) {
        String name = col.getName();
        String key = name.toLowerCase(Locale.ROOT);
        String existing = names.get(key);
        if (existing == null) {
          names.put(key, name);
        } else if (!col.isDuplicateReported()) {
          col.setDuplicateReported(true);
          if (existing.equals(name)) {
            rule(frame, errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_DUPL_COL_NAME, name);
          } else {
            rule(frame, errors, "2026-12-24", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_DUPL_COL_NAME_CASE, name, existing);
          }
        }
      }
    }    
  }

  /**
   * Validates the unionAll branches of a select. Each branch is a select in its own right, whose
   * columns are gathered separately so the branches can be compared: they must agree in column
   * name, kind and collection status. The first branch's columns then join the enclosing select's
   * columns, since the union contributes them to the view's output.
   */
  private boolean checkUnion(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, Element select, NodeStack stack,
      String resourceName, TypeDetails t, List<Column> columns, VersionEvaluationContext vec, String vdesc, boolean first) {
    boolean ok = true;
    List<Element> branches = select.getChildren("unionAll");
    List<List<Column>> branchColumns = new ArrayList<>();
    int i = 0;
    for (Element branch : branches) {
      // Columns are only created on the first version pass; later passes annotate the existing
      // columns, so they work on the enclosing list directly.
      List<Column> cols = first ? new ArrayList<>() : columns;
      ok = checkSelect(hostContext, errors, vd, stack.push(branch, i, null, null), branch, resourceName, t, cols, vec, vdesc, first) && ok;
      branchColumns.add(cols);
      i++;
    }
    warning(hostContext.getFrame(), errors, "2026-09-08", IssueType.BUSINESSRULE, stack, I18nConstants.VIEWDEFINITION_UNION_SINGLE, branches.size() > 1, I18nConstants.VIEWDEFINITION_UNION_SINGLE);
    if (first) {
      List<Column> reference = branchColumns.get(0);
      for (int ic = 1; ic < branchColumns.size(); ic++) {
        String diff = columnDiffs(reference, branchColumns.get(ic));
        ok = rule(hostContext.getFrame(), errors, "2026-09-08", IssueType.INVALID, stack.push(branches.get(ic), ic, null, null), diff == null, I18nConstants.VIEWDEFINITION_UNION_MISMATCH, diff) && ok;
      }
      columns.addAll(reference);
    }
    return ok;
  }

  private String columnDiffs(List<Column> list1, List<Column> list2) {
    if (list1.size() == list2.size()) {
      for (int i = 0; i < list1.size(); i++) {
        if (list1.get(i) == null || list2.get(i) == null) {
          return null; // just suppress any addition errors
        }
        String diff = list1.get(i).diff(list2.get(i));
        if (diff != null) {
          return diff+" at #"+i;
        }
      }
      return null;
    } else {
      return "Column counts differ: "+list1.size()+" vs "+list2.size();
    }
  }

  private boolean checkColumn(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, Element parent, NodeStack stack, Element column, String resourceName, 
      TypeDetails t, List<Column> columns, VersionEvaluationContext vec, String vdesc, boolean first) {
    boolean ok = false;
    String expr = column.getNamedChildValue("path");
    if (expr != null) {
      FHIRPathEvaluationFrame fpFrame = hostContext.getFrame().newFHIRPathFrameForOwnEngine(vec.fpe);
      ExpressionNode n = getParsedExpression(hostContext.getFrame(), fpFrame, column, vec.fpe, expr, errors, stack, UserDataNames.db_path);
      if (n != null) {
        ok = true;
        CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder("; ");
        List<IssueMessage> warnings = new ArrayList<>();
        TypeDetails td = null;
        try {
          td = vec.fpe.checkOnTypes(vd, fpFrame, "Resource", resourceName, t, n, warnings);
        } catch (Exception e) {
          rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.EXCEPTION, stack, false, I18nConstants.VIEWDEFINITION_PATH_ERROR, e.getMessage(), vdesc);
          ok = false;
        }
        if (td != null) {
          for (IssueMessage s : warnings) {
            warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, s.getMessage(), vdesc);
          }
          String columnName = column.getNamedChildValue("name");
          if (columnName == null) {
            List<String> names = n.getDistalNames();
            if (names.size() == 1 && names.get(0) != null) {
              columnName = names.get(0);
              ok = rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, isValidName(columnName), I18nConstants.VIEWDEFINITION_NAME_REQUIRED_HINT, columnName) && ok;
            } else {
              ok = false;
              rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_NAME_REQUIRED);
            }
          }
          if (columnName != null) {
            //            ok = rule(errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_NAME_  REQUIRED) && ok;
            Boolean isColl = null;
            if (column.hasChild("collection")) {
              isColl = "true".equals(column.getNamedChildValue("collection"));
            }
            if (isColl != null && isColl) {
              if (td.getCollectionStatus() == CollectionStatus.SINGLETON) {
                if (!hint(hostContext.getFrame(), errors, "2024-11-14", IssueType.INFORMATIONAL, stack, false, I18nConstants.VIEWDEFINITION_COLLECTION_NOT_NEEDED, expr, columnName)) {
                  b.append(context.formatMessage(I18nConstants.VIEWDEFINITION_COLLECTION_NOT_NEEDED, expr, columnName));
                }
              }
              if (!hint(hostContext.getFrame(), errors, "2024-11-14", IssueType.INFORMATIONAL, stack, false, I18nConstants.VIEWDEFINITION_COLLECTION_NOT_ALWAYS)) {         
                b.append(context.formatMessage(I18nConstants.VIEWDEFINITION_COLLECTION_NOT_ALWAYS));   
              }
            } else if (isColl == null) {
              if (!hint(hostContext.getFrame(), errors, "2024-11-14", IssueType.INFORMATIONAL, stack, td.getCollectionStatus() == CollectionStatus.SINGLETON, I18nConstants.VIEWDEFINITION_COLLECTION_NEEDED1, expr, columnName, vdesc)) {
                b.append(context.formatMessage(I18nConstants.VIEWDEFINITION_COLLECTION_NEEDED1, expr, columnName, vdesc));                          
              }
            } else {
              if (!hint(hostContext.getFrame(), errors, "2024-11-14", IssueType.INFORMATIONAL, stack, td.getCollectionStatus() == CollectionStatus.SINGLETON, I18nConstants.VIEWDEFINITION_COLLECTION_NEEDED1, expr, columnName, vdesc)) {
                b.append(context.formatMessage(I18nConstants.VIEWDEFINITION_COLLECTION_NEEDED2, expr, columnName, vdesc));                          
              }              
            }
            Set<String> types = new HashSet<>();
            if (n.isNullSet()) {
              types.add("null");
            } else {
              // ok collection is sorted
              for (String type : td.getTypes()) {
                types.add(simpleType(type));
              }

              String type = column.getNamedChildValue("type");
              if (type != null) {
                if (td.hasType(type) || familyMatches(type, td)) {
                  types.clear();
                  types.add(simpleType(type));
                } else {
                  ok = rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_TYPE_MISMATCH, expr, type, td.describe(), vdesc) && ok;
                }
              }
            }        
            if (types.size() != 1) {
              ok = rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.INVALID, stack, false, I18nConstants.VIEWDEFINITION_UNABLE_TO_TYPE, td.describe(), vdesc) && ok;
            } else {
              String type = types.iterator().next();
              boolean tok = false;
              if (!isSimpleType(type) && !"null".equals(type)) {
                hint(hostContext.getFrame(), errors, "2024-11-14", IssueType.INFORMATIONAL, stack, false, I18nConstants.VIEWDEFINITION_COMPLEX_TYPE, expr, type, vdesc);    
              } else {
                tok = true;
              }
              if (tok) {
                if (first) {
                  Column col = new Column(columnName, isColl, type, kindForType(type));
                  col.setNotes(b.toString());
                  columns.add(col);
                } else if (b.count() > 0){
                  Column col = null;
                  for (Column c : columns) {
                    if (c.getName().equals(columnName)) {
                      col = c;
                    }
                  }
                  if (col != null) {
                    col.addNote(b.toString());
                  }
                }
              } else {
                ok = false;
              }
            }
          }
        }
      }
    }
    return ok;
  }

  private ColumnKind kindForType(String type) {
    switch (type) {
    case "null": return ColumnKind.Null;
    case "dateTime": return ColumnKind.DateTime;
    case "boolean": return ColumnKind.Boolean;
    case "integer": return ColumnKind.Integer;
    case "decimal": return ColumnKind.Decimal;
    case "string": return ColumnKind.String;
    case "canonical": return ColumnKind.String;
    case "url": return ColumnKind.String;
    case "uri": return ColumnKind.String;
    case "oid": return ColumnKind.String;
    case "uuid": return ColumnKind.String;
    case "id": return ColumnKind.String;
    case "code": return ColumnKind.String;
    case "base64Binary": return ColumnKind.Binary;
    case "time": return ColumnKind.Time;
    default: return ColumnKind.Complex;
    }
  }

  private boolean isSimpleType(String type) {
    return Utilities.existsInList(type, "dateTime", "boolean", "integer", "decimal", "string", "base64Binary", "id", "code", "date", "time", "canonical", "uri", "url");
  }

  private String simpleType(String type) {
    type = type.replace("http://hl7.org/fhirpath/System.", "").replace("http://hl7.org/fhir/StructureDefinition/", "");
    if (Utilities.existsInList(type, "date", "dateTime", "instant", "DateTime")) {
      return "dateTime";
    }
    if (Utilities.existsInList(type, "Boolean", "boolean")) {
      return "boolean";
    }
    if (Utilities.existsInList(type, "Integer", "integer", "integer64", "positiveInt", "unsignedInt")) {
      return "integer";
    }
    if (Utilities.existsInList(type, "Decimal", "decimal")) {
      return "decimal";
    }
    if (Utilities.existsInList(type, "String", "string", "code", "id", "oid", "uri", "url", "uuid", "canonical", "markdown", "sid")) {
      return "string";
    }
    if (Utilities.existsInList(type, "Time", "time")) {
      return "time";
    }
    if (Utilities.existsInList(type, "base64Binary")) {
      return "base64Binary";
    }
    return type;
  }

  /**
   * Returns true when the declared type shares a primitive base family with at least one of the
   * engine-inferred types. This accepts valid declarations of a primitive specialisation (for
   * example 'id') where the computable definitions type the element as its base primitive (for
   * example 'string'), in either direction, while genuine cross-family mismatches still fail.
   */
  private boolean familyMatches(String declaredType, TypeDetails td) {
    String declaredFamily = simpleType(declaredType);
    for (String t : td.getTypes()) {
      if (declaredFamily.equals(simpleType(t))) {
        return true;
      }
    }
    return false;
  }

  private TypeDetails checkForEach(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, Element parent, NodeStack stack, 
      Element expression, String resourceName, TypeDetails t, VersionEvaluationContext vec, String vdesc, boolean first) {
    String expr = expression.primitiveValue();
    if (expr != null) {
      FHIRPathEvaluationFrame fpFrame = hostContext.getFrame().newFHIRPathFrameForOwnEngine(vec.fpe);
      ExpressionNode n = getParsedExpression(hostContext.getFrame(), fpFrame, parent, vec.fpe, expr, errors, stack, UserDataNames.db_forEach);
      if (n != null) {

        List<IssueMessage> warnings = new ArrayList<>();
        TypeDetails td = null;
        try {
          td = vec.fpe.checkOnTypes(vd, fpFrame, "Resource", resourceName, t, n, warnings);
        } catch (Exception e) {        
          rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.EXCEPTION, stack, false, I18nConstants.VIEWDEFINITION_PATH_ERROR, e.getMessage(), vdesc);
          return null;
        }
        if (td != null) {
          for (IssueMessage s : warnings) {
            warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, s.getMessage(), vdesc);
          }
        }
        return td == null ? null : td.toSingleton();
      }
    }
    return null;

  }

  private TypeDetails checkForEachOrNull(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, Element parent, NodeStack stack,
      Element  expression, String resourceName,  TypeDetails t, VersionEvaluationContext vec, String vdesc, boolean first) {
    String expr = expression.primitiveValue();
    if (expr != null) {
      FHIRPathEvaluationFrame fpFrame = hostContext.getFrame().newFHIRPathFrameForOwnEngine(vec.fpe);
      ExpressionNode n = getParsedExpression(hostContext.getFrame(), fpFrame, parent, vec.fpe, expr, errors, stack, UserDataNames.db_forEachOrNull);
      if (n != null) {
        List<IssueMessage> warnings = new ArrayList<>();
        TypeDetails td = null;
        try {
          td = vec.fpe.checkOnTypes(vd, fpFrame, "Resource", resourceName, t, n, warnings);
        } catch (Exception e) {
          rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.EXCEPTION, stack, false, I18nConstants.VIEWDEFINITION_PATH_ERROR, e.getMessage(), vdesc);
          return null;
        }
        if (td != null) {
          for (IssueMessage s : warnings) {
            warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, s.getMessage(), vdesc);
          }
        }
        return td == null ? null : td.toSingleton();
      }
    }
    return null;
  }

  private TypeDetails checkRepeat(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, Element parent, NodeStack stack,
      String resourceName, TypeDetails t, VersionEvaluationContext vec, String vdesc, boolean first) {
    List<Element> repeats = parent.getChildren("repeat");
    TypeDetails result = new TypeDetails(null);
    int i = 0;
    for (Element repeat : repeats) {
      String expr = repeat.primitiveValue();
      if (expr != null) {
        NodeStack repeatStack = stack.push(repeat, i, null, null);
        FHIRPathEvaluationFrame fpFrame = hostContext.getFrame().newFHIRPathFrameForOwnEngine(vec.fpe);
        ExpressionNode n = getParsedExpression(hostContext.getFrame(), fpFrame, repeat, vec.fpe, expr, errors, repeatStack, UserDataNames.db_repeat);
        if (n != null) {
          // Repeat paths are applied recursively to the focus and all yielded
          // descendants, so a path may be invalid on the starting type but
          // valid on a descendant yielded by another sibling path. Type-check
          // errors are recorded as warnings rather than rejected outright.
          List<IssueMessage> warnings = new ArrayList<>();
          TypeDetails td = null;
          try {
            td = vec.fpe.checkOnTypes(vd, fpFrame, "Resource", resourceName, t, n, warnings);
          } catch (Exception e) {
            warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, repeatStack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, e.getMessage(), vdesc);
          }
          if (td != null) {
            result.update(td);
          }
          for (IssueMessage s : warnings) {
            warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, repeatStack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, s.getMessage(), vdesc);
          }
        }
      }
      i++;
    }
    // If no path yielded any types, the runtime will produce no rows. Signal
    // downstream validation to skip type-based checks so they do not fail
    // against an empty type set.
    if (result.hasNoTypes()) {
      return null;
    }
    // Like forEach, each yielded element becomes its own row, so columns and
    // nested selects see a single element rather than the traversed collection.
    return result.toSingleton();
  }

  private boolean checkWhere(ValidationContext hostContext, List<ValidationMessage> errors, Element vd, NodeStack stack, Element where, 
      String resourceName, VersionEvaluationContext vec, String vdesc, boolean first) {
    boolean ok = true;
    String expr = where.getNamedChildValue("path");
    if (expr != null) {
      FHIRPathEvaluationFrame fpFrame = hostContext.getFrame().newFHIRPathFrameForOwnEngine(vec.fpe);
      ExpressionNode n = getParsedExpression(hostContext.getFrame(), fpFrame, where, vec.fpe, expr, errors, stack, UserDataNames.db_path);
      if (n != null) {
        List<String> types = new ArrayList<>();
        List<IssueMessage> warnings = new ArrayList<>();
        types.add(resourceName);
        TypeDetails td = null;
        try {
          td = vec.fpe.checkOnTypes(vd, fpFrame, "Resource", resourceName, types, n, warnings);} 
        catch (Exception e) {
          rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.EXCEPTION, stack, false, I18nConstants.VIEWDEFINITION_PATH_ERROR, e.getMessage(), vdesc);
          ok = false;
        }
        if (td != null) {
          if (td.getCollectionStatus() != CollectionStatus.SINGLETON || td.getTypes().size() != 1 || !td.hasType("boolean")) {
            rule(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_PATH_WRONG_RETURN, expr, td.describe(), vdesc);
            ok = false;
          } else {
            for (IssueMessage s : warnings) {
              warning(hostContext.getFrame(), errors, "2024-11-14", IssueType.BUSINESSRULE, stack, false, I18nConstants.VIEWDEFINITION_PATH_WARNING, s.getMessage(), vdesc);
            }
          }
        }
      }
    }
    return ok;
  }

  private ExpressionNode getParsedExpression(ValidationFrame frame, FHIRPathEvaluationFrame fpFrame, Element focus, FHIRPathEngine fpe, String expr, List<ValidationMessage> errors, NodeStack stack, String udName) {
    Map<String, ExpressionNode> parsed = parsedExpressions.computeIfAbsent(focus, k -> new HashMap<>());
    if (parsed.containsKey(udName)) {
      return parsed.get(udName);
    }

    ExpressionNode n = null;
    try {
      n = fpe.parse(fpFrame, expr);
      checkFHIRPathRegexes(frame, errors, stack, n);
    } catch (Exception e) {
      rule(frame, errors, "2024-11-14", IssueType.EXCEPTION, stack, false, I18nConstants.VIEWDEFINITION_PATH_ERROR, e.getMessage(), "");
    }
    parsed.put(udName, n);
    return n;
  }

  /**
   * The spec's sql-name invariant, for a name that isn't in the resource, so the invariant doesn't check it: an ASCII
   * letter, then ASCII letters, digits and underscores
   */
  private boolean isValidName(String name) {
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
      if (!letter && (i == 0 || !((c >= '0' && c <= '9') || c == '_'))) {
        return false;
      }
    }
    return !name.isEmpty();
  }

}