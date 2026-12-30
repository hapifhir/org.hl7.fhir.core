package org.hl7.fhir.validation.instance.type;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.core.ValueSet.ConceptSetComponent;
import org.hl7.fhir.model.core.ValueSet.ValueSetExpansionContainsComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.fml.StructureMap.*;
import org.hl7.fhir.model.utilities.ConceptMapUtilities;
import org.hl7.fhir.model.utilities.StructureMapUtilities;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.fml.ResolvedGroup;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
public class StructureMapValidator extends BaseValidator {

  public class ElementDefinitionSource {
    private StructureDefinition sd;
    private ElementDefinition ed;
    protected ElementDefinitionSource(StructureDefinition sd, ElementDefinition ed) {
      super();
      this.sd = sd;
      this.ed = ed;
    }
    public StructureDefinition getSd() {
      return sd;
    }
    public ElementDefinition getEd() {
      return ed;
    }
    
  }

  public class RuleInformation {

    int maxCount = 1;
    String defVariable;
    
    public void seeCardinality(int max) {
      if (max == Integer.MAX_VALUE || maxCount == Integer.MAX_VALUE) {
        maxCount = Integer.MAX_VALUE;
      } else {
        maxCount = maxCount * max;
      }      
    }

    public boolean isList() {
      return maxCount > 1;
    }

    public int getMaxCount() {
      return maxCount;
    }

    public String getDefVariable() {
      return defVariable;
    }

    public void setDefVariable(String defVariable) {
      this.defVariable = defVariable;
    }
  }

  public class VariableDefn {

    private String name;
    private String mode;
    private int max;
    private StructureDefinition sd;
    private ElementDefinition ed;
    private String type;
    private boolean constant;
    
    
    protected VariableDefn(String name, String mode) {
      super();
      this.name = name;
      this.mode = mode;
    }

    public VariableDefn setType(int max, StructureDefinition sd, ElementDefinition ed, String type) {
      this.max = max;
      this.sd = sd;
      this.ed = ed;
      this.type = type;
      return this;
    }

    public String getName() {
      return name;
    }

    public String getMode() {
      return mode;
    }

    public VariableDefn copy() {
      VariableDefn n = new VariableDefn(name, mode);
      n.max = max;
      n.sd = sd;
      n.ed = ed;
      n.type = type;
      n.constant = constant;
      return n;
    }

    public boolean hasTypeInfo() {
      return sd != null;
    }

    public int getMax() {
      return max;
    }

    public StructureDefinition getSd() {
      return sd;
    }

    public ElementDefinition getEd() {
      return ed;
    }

    public String getType() {
      return type;
    }

    public void setType(String type) {
      this.type = type;
    }

    public String getWorkingType() {
      if (type != null) {
        if (ed != null) {
          for (TypeRefComponent td : ed.getTypeList()) {
            StructureDefinition sd = context.fetchTypeDefinition(td.getWorkingCode());
            if (sd != null && sd.getType().equals(type)) {
              return td.getWorkingCode();
            }
          }
        }
        return type;
      }
      if (ed != null) {
        if (!ed.getPath().contains(".")) {
          return ed.getPath();
        } else if (isAbstractType(ed.getTypeList())) {
          return sd.getUrl()+"#"+ed.getPath();
        } else if (ed.getTypeList().size() == 1) {
          return ed.getTypeList().get(0).getWorkingCode();
        }
      }
      return null;
    }

    public String summary() {
      return name+" : "+getWorkingType()+" ("+mode+")";
    }

    public boolean matches(VariableDefn other) {
      if (!(name.equals(other.name) && mode.equals(other.mode))) {
        return false;
      }
      if (sd == null && other.sd == null) {
        return true;
      } else if (sd == null || other.sd == null) {
        return false;
      }
      return sd.getUrl().equals(other.sd.getUrl()) && ed.getPath().equals(other.ed.getPath()) && Utilities.stringsEqual(type, other.type);
    }

    @Override
    public String toString() {
      return summary();
    }

    public String getVersion() {
      return VersionUtilities.getNameForVersion(sd.getFhirVersion().toCode());
    }

    public String sdSummary() {
      if (sd == null) {
        return "null";
      } else if (!sd.hasUrl()) {
        return "??";
      } else {
        return sd.getVersionedUrl();        
      }
    }

    public void copyType(VariableDefn source) {
      this.max = source.max;
      this.sd = source.sd;
      this.ed = source.ed;
      this.type = source.type;
    }

  }

  public class VariableSet {

    private List<VariableDefn> list = new ArrayList<>();
    
    public boolean hasVariable(String name) {
      for (VariableDefn v : list) {
        if (name.equals(v.getName())) {
          return true;
        }
      }
      return false;
    }

    public boolean hasVariable(String name, boolean source) {
      for (VariableDefn v : list) {
        if (name.equals(v.getName()) && source == ("source".equals(v.getMode()))) {
          return true;
        }
      }
      return false;
    }

    public VariableDefn add(String name, String mode) {
      list.removeIf(item -> item.getName().equals(name) && item.getMode().equals(mode));
      VariableDefn v = new VariableDefn(name, mode);
      list.add(v);
      return v;
    }
//
//    public void add(VariableDefn v) {
//      list.removeIf(item -> item.getName().equals(v.getName()) && item.getMode().equals(v.getMode()));
//      list.add(v);      
//    }
//    
    public VariableSet copy() {
      VariableSet set = new VariableSet();
      for (VariableDefn v : list) {
        set.list.add(v.copy());
      }
      return set;
    }

    public VariableDefn getVariable(String name, boolean source) {
      if (name == null) {
        return null; // the map names no variable (e.g. a parameter with no value)
      }
      for (VariableDefn v : list) {
        if (name.equals(v.getName()) && source == ("source".equals(v.getMode()))) {
          return v;
        }
      }
      return null;
    }

    /** the source variable, target variable, or constant with this name: the order the mapping engine uses */
    public VariableDefn getVariable(String name) {
      VariableDefn source = getVariable(name, SOURCE);
      if (source != null && !source.constant) {
        return source;
      }
      VariableDefn target = getVariable(name, TARGET);
      return target != null ? target : source;
    }

    public void add(String pname, VariableDefn v) {
      VariableDefn vn = v.copy();
      vn.name = pname;
      list.add(vn);
    }

    public String summary() {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (VariableDefn v : list) {
        b.append(v.summary());
      }
      return b.toString();
    }

    public boolean matches(VariableSet other) {
      if (list.size() != other.list.size()) {
        return false;
      }
      for (int i = 0; i < list.size(); i++) {
        boolean itemMatches = list.get(i).matches(other.list.get(i));
        if (!itemMatches) {
          return false;
        }
      }
      return true;
    }
  }

  private static final boolean SOURCE = true;
  private static final boolean TARGET = false;

  private FHIRPathEngine fpe;
  private ProfileUtilities profileUtilities;
  private List<StructureMap> imports = new ArrayList<>();
  // for the one map this validator is made to validate: the groups that have been validated, and the types of the
  // parameters of a group as its callers pass them (for a group that doesn't state its own)
  private final Set<Element> validatedGroups = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Map<Element, VariableSet> groupParameters = new IdentityHashMap<>();

  public StructureMapValidator(BaseValidator parent, FHIRPathEngine fpe, ProfileUtilities profileUtilities) {
    super(parent);
    this.fpe = fpe;
    this.profileUtilities = profileUtilities;
  }
  
  public boolean isAbstractType(List<TypeRefComponent> list) {
      if (list.size() != 1) {
        return false;
      } else {
        StructureDefinition sd = context.fetchTypeDefinition(list.get(0).getCode());
        return sd != null && sd.getAbstract();
      }

  }

  public boolean validateStructureMap(ValidationContext valContext, List<ValidationMessage> errors, Element src, NodeStack stack)  {
    boolean ok = true;

    List<Element> imports = src.getChildrenByName("import");
    int cc = 0;
    for (Element import_ : imports) {
      ok = validateImport(valContext.getFrame(), errors, src, import_, stack.push(import_, cc, null, null), cc) && ok;
      cc++;
    }
    
    // Evaluate any constant (let) variables defined in the structure map
    VariableSet constantVars = new VariableSet();
    List<Element> constants = src.getChildrenByName("const");
    for (Element constant : constants) {
      // Process each constant as needed
      String name = constant.getChildValue("name");
      String value = constant.getChildValue("value");
      VariableDefn v = null;
      TypeDetails td = null;
      String type = null;

      // validate the constant properties
      if (name == null || name.isEmpty()) {
        ok = rule(valContext.getFrame(), errors, "2026-09-01", IssueType.INVALID, constant.line(), constant.col(), stack.getLiteralPath(), false, I18nConstants.SM_CONSTANT_NAME_MISSING) && ok;
      } else {
        v = constantVars.add(name, "source");
        v.constant = true;
      }
      if (value == null || value.isEmpty()) {
        ok = rule(valContext.getFrame(), errors, "2026-09-01", IssueType.INVALID, constant.line(), constant.col(), stack.getLiteralPath(), false, I18nConstants.SM_CONSTANT_VALUE_MISSING, name) && ok;
      } else {
        // Determine the datatype of the constant value using FHIRPath
        try {
          FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = valContext.getFHIRPathFrame(fpe);
          td = fpe.check(constantVars, fpFrame, (String)null, (String)null, (String)null, fpe.parse(fpFrame, value));
          if (td.getTypes().size() == 1) {
            type = TypeDetails.FhirTypeName(td.getType());
            if (type != null && td.getType().startsWith(TypeDetails.FP_NS)) {
              StructureDefinition sdt = this.context.fetchTypeDefinition(type);
              if (sdt != null) {
                type = sdt.getType();
              }
            }
            if (type == null) {
              // An inference limitation does not make an otherwise valid expression invalid.
              hint(valContext.getFrame(), errors, "2026-09-01", IssueType.VALUE, constant.line(), constant.col(), stack.getLiteralPath(), false, I18nConstants.SM_CONSTANT_TYPE_UNDETERMINED, name, value);
            }
            if (v != null && type != null) {
              int max = td.getCollectionStatus() == org.hl7.fhir.services.fhirpath.ExpressionNode.CollectionStatus.SINGLETON ? 1 : Integer.MAX_VALUE;
              // a constant can be used as a rule source context, which navigates from its element definition,
              // so it needs one: the root element of its type, as for any other typed variable
              StructureDefinition csd = this.context.fetchTypeDefinition(type);
              if (csd != null) {
                v.setType(max, csd, csd.getSnapshot().getElementFirstRep(), type);
              }
            }
          }
        } catch (FHIRLexerException | PathEngineException | DefinitionException e) {
          ok = rule(valContext.getFrame(), errors, "2026-09-01", IssueType.VALUE, constant.line(), constant.col(), stack.getLiteralPath(), false, I18nConstants.SM_CONSTANT_TYPE_UNDETERMINED, name, value) && ok;
        }
      }
    }

    List<String> grpNames = new ArrayList<>();
    List<Element> groups = src.getChildrenByName("group");
    // we iterate the groups repeatedly, validating them if they have stated types or found types, until nothing happens
    boolean fired = false;
    do {
      fired = false;
      cc = 0;
      for (Element group : groups) {
        if (!validatedGroups.contains(group)) {
          if (hasInputTypes(group) || groupParameters.containsKey(group)) {
            validatedGroups.add(group);
            fired = true;
            ok = validateGroup(valContext, errors, src, group, stack.push(group, cc, null, null), grpNames, constantVars) && ok;
          }
        }
        cc++;
      }            
    } while (fired);
    
    cc = 0;
    for (Element group : groups) {
      if (!validatedGroups.contains(group)) {
        hint(valContext.getFrame(), errors, "2023-03-01", IssueType.INFORMATIONAL, group.line(), group.col(), stack.push(group, cc, null, null).getLiteralPath(), ok, I18nConstants.SM_ORPHAN_GROUP, group.getChildValue("name"));
        ok = validateGroup(valContext, errors, src, group, stack.push(group, cc, null, null), grpNames, constantVars) && ok;
      }
      cc++;
    }            
    return ok;
  }

  private boolean hasInputTypes(Element group) {
    List<Element> inputs = group.getChildrenByName("input");
    for (Element input : inputs) {
      if (!input.hasChild("type", false)) {
        return false;
      }
    }
    return true;
  }

  private boolean validateImport(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element import_, NodeStack stack, int index) {
    String url = import_.primitiveValue();
    if (url == null) {
      // an import item with no value (e.g. only extensions) names no map to resolve
      warning(frame, errors, "2026-10-31", IssueType.STRUCTURE, import_.line(), import_.col(), stack.getLiteralPath(), false, I18nConstants.SM_IMPORT_NO_VALUE, index);
      return true;
    }
    boolean ok = false;
    StructureMap map = context.fetchResource(StructureMap.class, url, ElementModelUtilities.getVersionResolutionRules(import_));
    if (map != null) {
      imports.add(map);
      ok = true;
    } else if (url.contains("*")) {
      List<StructureMap> maps = StructureMapTools.listMaps(context, url);
      ok = !maps.isEmpty();
      imports.addAll(maps);
    }
    warning(frame, errors, "2023-03-01", IssueType.INVALID, import_.line(), import_.col(), stack.getLiteralPath(), ok, I18nConstants.SM_IMPORT_NOT_FOUND, url);
    return true;
  }

  private boolean validateGroup(ValidationContext valContext, List<ValidationMessage> errors, Element src, Element group, NodeStack stack, List<String> grpNames, VariableSet constantVars) {
    String name = group.getChildValue("name");
    boolean ok = rule(valContext.getFrame(), errors, "2023-03-01", IssueType.INVALID, group.line(), group.col(), stack.getLiteralPath(), idIsValid(name), I18nConstants.SM_NAME_INVALID, name);
    if (rule(valContext.getFrame(), errors, "2023-03-01", IssueType.INVALID, group.line(), group.col(), stack.getLiteralPath(), !grpNames.contains(name), I18nConstants.SM_GROUP_NAME_DUPLICATE, name)) {
      grpNames.add(name);
    }
    
    Element extend = group.getNamedChild("extends", false);
    if (extend != null) {
      ResolvedGroup grp = resolveGroup(extend.primitiveValue(), src);
      if (rule(valContext.getFrame(), errors, "2023-03-01", IssueType.NOTSUPPORTED, extend.line(), extend.col(), stack.push(extend, -1, null, null).getLiteralPath(), grp != null, I18nConstants.SM_RULEGROUP_NOT_FOUND, extend.primitiveValue())) {
        // check inputs 
      } else {
        ok = false;
      }
    }
    
    // clone the constant variables for the group's source variables, so that any constant variables defined in the group don't affect other groups
    VariableSet variables = constantVars.copy();
    VariableSet pvars = groupParameters.get(group);

    // first, load all the inputs
    List<Element> inputs = group.getChildrenByName("input");
    List<Element> structures = src.getChildrenByName("structure");
    int cc = 0;
    for (Element input : inputs) {
      ok = validateInput(valContext, errors, src, group, input, stack.push(input, cc, null, null), structures, variables, pvars) && ok;
      cc++;
    }      
    
    // now check the rules.  
    List<Element> rules = group.getChildrenByName("rule");
    cc = 0;
    for (Element rule : rules) {
      ok = validateRule(valContext.getFrame(), errors, src, group, rule, stack.push(rule, cc, null, null), variables) && ok;
      cc++;
    }              
    
    return ok;
  }

  private ResolvedGroup resolveGroup(String grpName, Element src) {
    if (grpName == null) {
      return null;
    }
    List<Element> groups = src.getChildrenByName("group");
    for (Element group : groups) {
      String name = group.getChildValue("name");
      if (grpName.equals(name)) {
        return new ResolvedGroup(null, makeGroupComponent(group));
      } 
    }  
    for (StructureMap map : imports) {
      for (StructureMapGroupComponent grp : map.getGroupList()) {
        if (grpName.equals(grp.getName())) {
          return new ResolvedGroup(map, grp);
        }
      }
    }
    return null;
  }

  private StructureMapGroupComponent makeGroupComponent(Element group) {
    StructureMapGroupComponent grp = new StructureMapGroupComponent();
    grp.setUserData(UserDataNames.map_source, group);
    grp.setName(group.getChildValue("name"));
    List<Element> inputs = group.getChildrenByName("input");
    for (Element input : inputs) {
      StructureMapGroupInputComponent inp = grp.addInput();
      inp.setName(input.getChildValue("name"));
      inp.setType(input.getChildValue("type"));
      try {
        inp.setMode(StructureMapInputModeVS.fromCode(input.getChildValue("mode")));
      } catch (Exception e) {
        // nothing; will be an error elsewhere
      }
    }
    return grp;
  }

  private boolean validateInput(ValidationContext valContext, List<ValidationMessage> errors, Element src, Element group, Element input, NodeStack stack, List<Element> structures, VariableSet variables, VariableSet pvars) {
    boolean ok = false;
    String gname = group.getChildValue("name"); 
    String name = input.getChildValue("name"); 
    String mode = input.getChildValue("mode"); 
    String type = input.getChildValue("type");
    VariableDefn pv = null;
    if (type == null && pvars != null) {
      pv = pvars.getVariable(name, mode.equals("source")); 
      if (pv != null) {
        type = pv.getWorkingType();
      } else {
        pv = pvars.getVariable(name, mode.equals("target")); // target can become source
        if (pv != null) {
          type = pv.getWorkingType();
        }
      }
    }

    if (rule(valContext.getFrame(), errors, "2023-03-01", IssueType.NOTSUPPORTED, input.line(), input.col(), stack.getLiteralPath(), idIsValid(name), I18nConstants.SM_NAME_INVALID, name) &&  // the name {0} is not valid)
        rule(valContext.getFrame(), errors, "2023-03-01", IssueType.DUPLICATE, input.line(), input.col(), stack.getLiteralPath(), !variables.hasVariable(name), I18nConstants.SM_GROUP_INPUT_DUPLICATE, name)) {  // the name {0} is not valid)      
      VariableDefn v = variables.add(name, mode);
      if (rule(valContext.getFrame(), errors, "2023-03-01", IssueType.INVALID, input.line(), input.col(), stack.getLiteralPath(), Utilities.existsInList(mode, "source", "target"), I18nConstants.SM_GROUP_INPUT_MODE_INVALID, name, mode) && // the group parameter {0} mode {1} isn't valid
          warning(valContext.getFrame(), errors, "2023-03-01", IssueType.NOTSUPPORTED, input.line(), input.col(), stack.getLiteralPath(), type != null, I18nConstants.SM_GROUP_INPUT_NO_TYPE, name, gname)) { // the group parameter {0} has no type, so the paths cannot be validated
        String smode = null;
        StructureDefinition sd = null;
        ElementDefinition ed = null;
        if (pv != null) {
          sd = pv.getSd();
          ed = pv.getEd();
        } else {
          Element structure = findStructure(structures, type);
          if (structure != null) {
            smode = structure.getChildValue("mode");
            String url = structure.getChildValue("url");
            sd = context.fetchResource(StructureDefinition.class, url, ElementModelUtilities.getVersionResolutionRules(structure.getNamedChild("url")));
            if (sd == null) {
              try {
                sd = (StructureDefinition) fetcher.fetchCanonicalResource(resourceValidator(), valContext.getFrame(), valContext.getAppContext(), url);
              } catch (Exception e) {
                // nothing?
              }
            }
            if (sd == null) {              
              warning(valContext.getFrame(), errors, "2023-03-01", IssueType.INVALID, input.line(), input.col(), stack.getLiteralPath(), sd != null, I18nConstants.SM_GROUP_INPUT_TYPE_UNKNOWN_STRUCTURE, type, url);
            }
          } else if (type != null) {
            sd = context.fetchTypeDefinition(type);
            if (sd == null) {              
              rule(valContext.getFrame(), errors, "2023-03-01", IssueType.INVALID, input.line(), input.col(), stack.getLiteralPath(), sd != null, I18nConstants.SM_GROUP_INPUT_TYPE_UNKNOWN_TYPE, type);
            }
          } else {
            rule(valContext.getFrame(), errors, "2023-03-01", IssueType.NOTSUPPORTED, input.line(), input.col(), stack.getLiteralPath(), structure != null, I18nConstants.SM_GROUP_INPUT_TYPE_NOT_DECLARED, type);
            ok = false;
          }
          if (sd != null) {
            ed = sd.getSnapshot().getElementFirstRep();
          }
        }
        if (rule(valContext.getFrame(), errors, "2023-03-01", IssueType.NOTSUPPORTED, input.line(), input.col(), stack.getLiteralPath(), smode == null || mode.equals(smode) || (smode.equals("target") && mode.equals("source")), I18nConstants.SM_GROUP_INPUT_MODE_MISMATCH, type, mode, smode)) { // the type {0} has mode {1} which doesn't match the structure definition {2}
          v.setType(1, sd, ed, null);
          ok = true;
        }
      }
    }
    return ok;
  }

  private Element findStructure(List<Element> structures, String type) {
    for (Element structure : structures ) {
      String t = structure.getChildValue("alias");
      if (type.equals(t)) {
        return structure;
      }
    }
    return null;
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored, simple character class, safe")
  private boolean idIsValid(String name) {
    //anchored, simple character class, safe
    boolean validId = name != null && name.matches("[a-zA-Z][a-zA-Z0-9]*");
    return validId;
  }

  private boolean validateRule(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element group, Element rule, NodeStack stack, VariableSet variables) {
    String name = rule.getChildValue("name");
    boolean ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, rule.line(), rule.col(), stack.getLiteralPath(), name != null && Utilities.isValidId(name), I18nConstants.SM_NAME_INVALID, name);
    RuleInformation ruleInfo = new RuleInformation();
    // process the sources
    VariableSet lvars = variables.copy();
    List<Element> sources = rule.getChildrenByName("source");
    int cc = 0;
    for (Element source : sources) {
      ok = validateRuleSource(frame, errors, src, group, rule, source, stack.push(source, cc, null, null), lvars, ruleInfo, cc) && ok;
      cc++;
    }
    // process the targets
    List<Element> targets = rule.getChildrenByName("target");
    cc = 0;
    for (Element target : targets) {
      ok = validateRuleTarget(frame, errors, src, group, rule, target, stack.push(target, cc, null, null), lvars, ruleInfo) && ok;
      cc++;
    }
    
    // process the nested rules
    List<Element> rules = rule.getChildrenByName("rule");
    cc = 0;
    for (Element child : rules) {
      ok = validateRule(frame, errors, src, group, child, stack.push(child, cc, null, null), lvars) && ok;
      cc++;
    }
    // todo: check dependents
    List<Element> dependents = rule.getChildrenByName("dependent");
    cc = 0;
    for (Element dependent : dependents) {
      ok = validateDependent(frame, errors, src, group, dependent, stack.push(dependent, cc, null, null), lvars) && ok;
      cc++;
    }
    return ok;
  }

  private boolean validateRuleSource(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element group, Element rule, Element source, NodeStack stack, VariableSet variables, RuleInformation ruleInfo, int loopCounter) {
    String context = source.getChildValue("context");
    if (loopCounter > 0) {
      ruleInfo.setDefVariable(null);
    }
    boolean ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), idIsValid(context), I18nConstants.SM_NAME_INVALID, context) &&
        rule(frame, errors, "2023-03-01", IssueType.UNKNOWN, source.line(), source.col(), stack.getLiteralPath(), variables.hasVariable(context, SOURCE), I18nConstants.SM_SOURCE_CONTEXT_UNKNOWN, context);
    if (ok) {
      VariableDefn v = variables.getVariable(context, SOURCE);
      if (v.hasTypeInfo()) { // if it doesn't, that's already an issue elsewhere 
        // check type
        // check defaultValue
        // check element
        List<Element> elements = getPathElements(source, true);
        if (!elements.isEmpty()) {
          String variable = source.getChildValue("variable");
          VariableDefn vn = null;
          if (hint(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), variable != null, I18nConstants.SM_RULE_SOURCE_UNASSIGNED)) {
            if (rule(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), idIsValid(variable), I18nConstants.SM_NAME_INVALID, variable)) {
              vn = variables.add(variable, v.getMode()); // may overwrite
              if (loopCounter == 0) {
                ruleInfo.setDefVariable(variable);
              }
            } else {
              ok = false;
            }
          }            
          
          VariableDefn resolved = resolveElementPath(frame, errors, elements, stack, v, true);
          if (resolved != null) {
            String path = resolved.getEd().getPath();
            String type = source.getChildValue("type");
            if (type != null) {
              ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), hasType(resolved.getEd(), type), I18nConstants.SM_SOURCE_TYPE_INVALID, type, path, resolved.getEd().typeSummary()) && ok;
            }
            String min = source.getChildValue("min");
            hint(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), min == null || isMoreOrEqual(min, v.getEd().getMin()), I18nConstants.SM_RULE_SOURCE_MIN_REDUNDANT, min, v.getEd().getMin());

            int existingMax = resolved.getMax();
            String max = source.getChildValue("max");
            int iMax = readMax(max, existingMax);
            warning(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), iMax <= existingMax, I18nConstants.SM_RULE_SOURCE_MAX_REDUNDANT, max, v.getMax());
            if (Utilities.existsInList(source.getChildValue("listMode"), "first", "last", "only_one")) {
              iMax = Math.min(iMax, 1);
            }
            ruleInfo.seeCardinality(iMax);

            if (vn != null) {
              vn.setType(iMax, resolved.getSd(), resolved.getEd(), type); // may overwrite
            }
          } else {
            ok = false;
          }
          // check condition
          // check check
        } else {
          String variable = source.getChildValue("variable");
          VariableDefn vn = null;
          if (hint(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), variable != null, I18nConstants.SM_RULE_SOURCE_UNASSIGNED)) {
            if (rule(frame, errors, "2023-03-01", IssueType.INVALID, source.line(), source.col(), stack.getLiteralPath(), idIsValid(variable), I18nConstants.SM_NAME_INVALID, variable)) {
              vn = variables.add(variable, v.getMode()); // may overwrite
              vn.copyType(v);
              if (loopCounter == 0) {
                ruleInfo.setDefVariable(variable);
              }
            } else {
              ok = false;
            }
          }
        }
      } else {
        String variable = source.getChildValue("variable");
        if (variable != null) {
          variables.add(variable, v.getMode()); // may overwrite

        }      
      }
    } 
    return ok;
  }

  private boolean hasType(ElementDefinition ed, String type) {
    for (TypeRefComponent td : ed.getTypeList()) {
      StructureDefinition sd = context.fetchTypeDefinition(td.getWorkingCode());
      if (sd != null && type.equals(sd.getType())) {
        return true;
      }
      StructureDefinition sdt = context.fetchTypeDefinition(type);
      while (sdt != null) {
        if (sd != null && sdt.getType().equals(sd.getType())) {
          return true;
        }
        sdt = context.fetchResource(StructureDefinition.class, sdt.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sdt.getBaseDefinitionElement()));
      }
    }
    return false;
  }

  private List<Element> getPathElements(Element component, boolean source) {
    List<Element> elements = new ArrayList<>(component.getChildrenByName("element"));
    if (VersionUtilities.isR5Ver(context.getFHIRVersion())) {
      String url = source
          ? org.hl7.fhir.r5.utils.structuremap.StructureMapUtilities.SOURCE_ELEMENT_EXTENSION
          : org.hl7.fhir.r5.utils.structuremap.StructureMapUtilities.TARGET_ELEMENT_EXTENSION;
      for (Element extension : component.getChildrenByName("extension")) {
        if (url.equals(extension.getChildValue("url"))) {
          Element value = extension.getNamedChild("valueString");
          if (value != null) {
            elements.add(value);
          }
        }
      }
    }
    return elements;
  }

  private VariableDefn resolveElementPath(ValidationFrame frame, List<ValidationMessage> errors, List<Element> elements, NodeStack stack,
      VariableDefn variable, boolean source) {
    VariableDefn resolved = variable.copy();
    String path = variable.getEd().getPath();
    List<String> names = new ArrayList<>();
    for (int i = 0; i < elements.size(); i++) {
      Element segment = elements.get(i);
      String name = segment.primitiveValue();
      names.add(name);
      path += "." + name;
      NodeStack segmentStack = stack.push(segment, i, null, null);
      List<ElementDefinitionSource> matches = getElementDefinitions(resolved.getSd(), resolved.getEd(), resolved.getType(), name);
      if (!rule(frame, errors, "2026-09-30", IssueType.INVALID, segment.line(), segment.col(), segmentStack.getLiteralPath(), !matches.isEmpty(),
          source ? I18nConstants.SM_SOURCE_PATH_INVALID : I18nConstants.SM_TARGET_PATH_INVALID, variable.getName(), String.join(".", names), path)) {
        return null;
      }
      if (!warning(frame, errors, "2026-09-30", IssueType.INVALID, segment.line(), segment.col(), segmentStack.getLiteralPath(),
          matches.size() == 1 || (!source && isElementandSlicing(matches)), I18nConstants.SM_TARGET_PATH_MULTIPLE_MATCHES,
          variable.getName(), String.join(".", names), path, render(matches))) {
        return null;
      }
      ElementDefinitionSource match = matches.get(0);
      if (!source && i < elements.size() - 1) {
        if (!rule(frame, errors, "2026-09-30", IssueType.INVALID, segment.line(), segment.col(), segmentStack.getLiteralPath(),
            match.getEd().getTypeList().size() == 1
                && !context.isPrimitiveType(match.getEd().getTypeFirstRep().getWorkingCode()),
            I18nConstants.SM_TARGET_PATH_TYPE_INVALID, path, match.getEd().typeSummary())) {
          return null;
        }
      }
      int max = source ? multiplyCardinality(resolved.getMax(), match.getEd().getMax()) : resolved.getMax();
      resolved.setType(max, match.getSd(), match.getEd(), null);
    }
    return resolved;
  }

  private int readMax(String max, int existingMax) {
    if (max == null || !Utilities.isInteger(max)) {
      return existingMax;
    } else {
      return Integer.parseInt(max);
    }
  }

  private int multiplyCardinality(int max, String max2) {
    if (max == Integer.MAX_VALUE || "*".equals(max2)) {
      return Integer.MAX_VALUE;
    } else {
      return max * Integer.parseInt(max2);
    }
  }

  private boolean validateRuleTarget(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element group, Element rule, Element target, NodeStack stack, VariableSet variables, RuleInformation ruleInfo) {
    String context = target.getChildValue("context");
    String variable = target.getChildValue("variable");
    String transform = target.getChildValue("transform");
    List<Element> params = target.getChildren("parameter");
    boolean ok = true;
    VariableDefn outputVariable = null;
    VariableDefn contextVariable = null;
    ElementDefinitionSource targetElement = null;
    String initialType = null;

    // Stage 1: resolve the target context, path, variable, and initial expected type.
    if (context == null) {
      if (variable != null) {
        if (rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), idIsValid(variable), I18nConstants.SM_NAME_INVALID, variable)) {
          outputVariable = variables.add(variable, "target"); // may overwrite
        } else {
          ok = false;
        }
      }
    } else {
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), idIsValid(context), I18nConstants.SM_NAME_INVALID, context) &&
          rule(frame, errors, "2023-03-01", IssueType.UNKNOWN, target.line(), target.col(), stack.getLiteralPath(), variables.hasVariable(context, TARGET), I18nConstants.SM_TARGET_CONTEXT_UNKNOWN, context);
      if (ok) {
        contextVariable = variables.getVariable(context, TARGET);
        // the variable is declared even if the type of its context isn't known: nested rules can use it
        if (variable != null) {
          if (rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), idIsValid(variable), I18nConstants.SM_NAME_INVALID, variable)) {
            outputVariable = variables.add(variable, contextVariable.getMode()); // may overwrite
          } else {
            ok = false;
          }
        }
      }
      if (contextVariable != null && contextVariable.hasTypeInfo()) {
        String listMode = target.getChildValue("listMode");
        String listRuleId = target.getChildValue("listRuleId");
        warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), listRuleId == null || "share".equals(listMode), I18nConstants.SM_LIST_RULE_ID_ONLY_WHEN_SHARE);
        if (!ruleInfo.isList()) {
          warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), listMode == null, I18nConstants.SM_NO_LIST_MODE_NEEDED);
          warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), listRuleId == null, I18nConstants.SM_NO_LIST_RULE_ID_NEEDED);
        }

        List<Element> elements = getPathElements(target, false);
        if (!elements.isEmpty()) {
          VariableDefn resolved = resolveElementPath(frame, errors, elements, stack, contextVariable, false);
          if (resolved != null) {
            targetElement = new ElementDefinitionSource(resolved.getSd(), resolved.getEd());
            if (transform == null) {
              transform = "create"; // implied
              rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 0, I18nConstants.SM_TARGET_NO_TRANSFORM_NO_CHECKED, transform);
            }
            if (targetElement.getEd().getTypeList().size() == 1) {
              initialType = targetElement.getEd().getTypeFirstRep().getWorkingCode();
            } else {
              initialType = inferType(ruleInfo, variables, rule, transform, params);
            }
          } else {
            ok = false;
          }
        }
      }
    }

    // Stage 2: validate the transform and determine its result type.
    if (context == null || targetElement != null) {
      TransformValidationResult transformResult = validateTargetTransform(frame, errors, src, target, stack, variables, transform, params, contextVariable, targetElement, initialType);
      ok = transformResult.ok && ok;
      boolean implicitCopy = targetElement != null && "create".equals(transform) && params.isEmpty()
          && StructureMapUtilities.AUTO_VAR_NAME.equals(variable)
          && StructureMapUtilities.AUTO_VAR_NAME.equals(ruleInfo.getDefVariable());
      if (implicitCopy && (initialType == null || targetElement.getEd().getTypeList().size() == 1)) {
        VariableDefn sourceVariable = variables.getVariable(ruleInfo.getDefVariable(), SOURCE);
        if (sourceVariable != null && sourceVariable.hasTypeInfo()) {
          List<String> types = sourceVariable.getType() == null ? listTypes(sourceVariable.getEd().getTypeList())
              : Collections.singletonList(sourceVariable.getType());
          for (String type : types) {
            ok = rule(frame, errors, "2026-09-30", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(),
                hasType(targetElement.getEd(), type), I18nConstants.SM_TARGET_TYPE_INVALID,
                type, targetElement.getEd().getPath(), targetElement.getEd().typeSummary()) && ok;
          }
          if (types.size() == 1) {
            transformResult.type = types.get(0);
          } else if (outputVariable != null) {
            outputVariable.setType(ruleInfo.getMaxCount(), targetElement.getSd(), targetElement.getEd(), null);
          }
        } else {
          implicitCopy = false;
        }
      }

      // Stage 3: apply the result type to the output variable.
      if (outputVariable != null && transformResult.type != null) {
        if (targetElement == null || ProfileUtilities.isResourceBoundary(targetElement.getEd())) {
          StructureDefinition typeDefinition = this.context.fetchTypeDefinition(transformResult.type);
          String messageId = targetElement == null ? I18nConstants.SM_TARGET_TYPE_UNKNOWN : I18nConstants.SM_TARGET_TRANSFORM_TYPE_UNKNOWN;
          if (rule(frame, errors, "2023-07-30", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), typeDefinition != null, messageId, transformResult.type)) {
            outputVariable.setType(ruleInfo.getMaxCount(), typeDefinition, typeDefinition.getSnapshot().getElementFirstRep(), null);
          } else if (targetElement == null) {
            ok = false;
          } else {
            outputVariable.setType(ruleInfo.getMaxCount(), targetElement.getSd(), targetElement.getEd(), transformResult.type);
          }
        } else {
          outputVariable.setType(ruleInfo.getMaxCount(), targetElement.getSd(), targetElement.getEd(), transformResult.type);
        }
      }
      if (targetElement != null && targetElement.getEd().getTypeList().size() > 1) {
        warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), transformResult.type != null || implicitCopy, I18nConstants.SM_TARGET_TYPE_MULTIPLE_POSSIBLE, targetElement.getEd().typeSummary());
      }
    }
    return ok;
  }

  private static class TransformValidationResult {
    private boolean ok;
    private String type;

    private TransformValidationResult(boolean ok, String type) {
      this.ok = ok;
      this.type = type;
    }
  }

  private TransformValidationResult validateTargetTransform(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element target, NodeStack stack, VariableSet variables,
      String transform, List<Element> params, VariableDefn contextVariable, ElementDefinitionSource targetElement, String initialType) {
    boolean ok = true;
    String type = initialType;
    if (transform == null) {
      warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), false, I18nConstants.SM_TARGET_TRANSFORM_NOT_CHECKED, transform);
      return new TransformValidationResult(true, type);
    }
    switch (transform) {
    case "create":
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() < 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "0", "1", params.size());
      if (params.size() == 1) {
        type = params.get(0).getChildValue("value");
        if (!Utilities.isAbsoluteUrl(type)) {
          type = resolveType(type, "target", src);
          if (!Utilities.isAbsoluteUrl(type)) {
            StructureDefinition typeDefinition = this.context.fetchTypeDefinition(type);
            if (typeDefinition != null) {
              type = typeDefinition.getType();
            }
          }
        }
        warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), type != null, I18nConstants.SM_TARGET_TRANSFORM_TYPE_UNPROCESSIBLE, transform);
      }
      break;
    case "copy":
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() < 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "0", "1", params.size());
      if (params.size() == 1) {
        type = copyParamType(getParamValue(params, 0), variables);
        warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), type != null, I18nConstants.SM_TARGET_TRANSFORM_TYPE_UNPROCESSIBLE, transform);
      }
      break;
    case "reference":
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 1, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "1", "1", params.size());
      type = "string";
      break;
    case "evaluate":
      ok = validateEvaluateTransform(frame, errors, target, stack, variables, params, contextVariable);
      if (ok) {
        type = inferEvaluateType(frame, variables, params, contextVariable);
      }
      break;
    case "cc":
      ok = rule(frame, errors, "2023-05-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() >= 1 && params.size() <= 3, I18nConstants.SM_TARGET_TRANSFORM_MISSING_PARAMS, transform);
      if (params.size() == 1) {
        ok = checkParamExistsOrPrimitive(frame, errors, getParamValue(params, 0), transform, "text", target, variables, stack, ok, true);
      } else {
        ok = checkParamExistsOrPrimitive(frame, errors, getParamValue(params, 0), transform, "system", target, variables, stack, ok, true);
        ok = checkParamExistsOrPrimitive(frame, errors, getParamValue(params, 1), transform, "code", target, variables, stack, ok, true);
        ok = checkParamExistsOrPrimitive(frame, errors, getParamValue(params, 2), transform, "display", target, variables, stack, ok, false);
      }
      type = "CodeableConcept";
      break;
    case "append":
      ok = rule(frame, errors, "2023-05-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), !params.isEmpty(), I18nConstants.SM_TARGET_TRANSFORM_MISSING_PARAMS, transform);
      for (int i = 0; i < params.size(); i++) {
        ok = checkParamExistsOrPrimitive(frame, errors, getParamValue(params, i), transform, "parameter "+i, target, variables, stack, ok, false);
      }
      type = "string";
      break;
    case "uuid":
      ok = rule(frame, errors, "2023-05-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.isEmpty(), I18nConstants.SM_TARGET_TRANSFORM_MISSING_PARAMS, transform);
      type = "string";
      break;
    case "translate":
      ok = validateTranslateTransform(frame, errors, src, target, stack, variables, params, contextVariable, targetElement);
      break;
    case "truncate":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "2", "2", params.size());
      ok = checkTransformParam(frame, errors, getParamValue(params, 0), transform, "source", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 1), transform, "length", target, variables, stack, ok, true);
      type = "string";
      break;
    case "cast":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 1 || params.size() == 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "1", "2", params.size());
      ok = checkTransformParam(frame, errors, getParamValue(params, 0), transform, "source", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 1), transform, "type", target, variables, stack, ok, false);
      break;
    case "c":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 2 || params.size() == 3, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "2", "3", params.size());
      ok = checkTransformParam(frame, errors, getParamValue(params, 0), transform, "system", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 1), transform, "code", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 2), transform, "display", target, variables, stack, ok, false);
      type = "Coding";
      break;
    case "cp":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 1 || params.size() == 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "1", "2", params.size());
      for (int i = 0; i < params.size(); i++) {
        ok = checkTransformParam(frame, errors, getParamValue(params, i), transform, "parameter "+i, target, variables, stack, ok, true);
      }
      type = "ContactPoint";
      break;
    case "id":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 2 || params.size() == 3, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "2", "3", params.size());
      ok = checkTransformParam(frame, errors, getParamValue(params, 0), transform, "system", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 1), transform, "value", target, variables, stack, ok, true);
      ok = checkTransformParam(frame, errors, getParamValue(params, 2), transform, "type", target, variables, stack, ok, false);
      type = "Identifier";
      break;
    case "qty":
      ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 1 || params.size() == 2 || params.size() == 4, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, transform, "1", "2 or 4", params.size());
      for (int i = 0; i < params.size(); i++) {
        ok = checkTransformParam(frame, errors, getParamValue(params, i), transform, "parameter "+i, target, variables, stack, ok, true);
      }
      type = "Quantity";
      break;
    default:
      warning(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), false, I18nConstants.SM_TARGET_TRANSFORM_NOT_CHECKED, transform);
    }
    return new TransformValidationResult(ok, type);
  }

  /**
   * The type of the value that copy(x) copies: for a variable, the variable's type (if it is
   * known, and single); for a literal, the literal's type. Null if it can't be determined
   */
  private String copyParamType(Element value, VariableSet variables) {
    if (value == null) {
      return null;
    }
    if (!"id".equals(value.fhirType())) {
      return value.fhirType();
    }
    VariableDefn v = variables.getVariable(value.primitiveValue(), true);
    if (v == null) {
      v = variables.getVariable(value.primitiveValue(), false);
    }
    if (v == null || !v.hasTypeInfo()) {
      return null;
    }
    if (v.getType() != null) {
      return v.getType();
    }
    return v.getEd() != null && v.getEd().getTypeList().size() == 1 ? v.getEd().getTypeFirstRep().getWorkingCode() : null;
  }

  private Element getParamValue(List<Element> params, int index) {
    return params.size() > index ? params.get(index).getNamedChild("value", false) : null;
  }

  private boolean validateEvaluateTransform(ValidationFrame frame, List<ValidationMessage> errors, Element target, NodeStack stack, VariableSet variables, List<Element> params, VariableDefn contextVariable) {
    boolean ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 1 || params.size() == 2, I18nConstants.SM_TARGET_TRANSFORM_PARAM_COUNT_RANGE, "evaluate", "1", "2", params.size());
    if (ok) {
      Element expression = params.get(params.size() - 1);
      String value = expression.getChildValue("value");
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, expression.line(), expression.col(), stack.getLiteralPath(), value != null, I18nConstants.SM_TARGET_TRANSFORM_PARAM_UNPROCESSIBLE, Integer.toString(params.size() - 1), params.size());
      if (ok) {
        try {
          if (params.size() == 2) {
            // the first parameter is the context to actually use for the evaluation
            contextVariable = variables.getVariable(params.get(0).getChildValue("value"));
          }
          checkEvaluateExpression(frame, variables, expression, value, contextVariable);
        } catch (Exception e) {
          ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, expression.line(), expression.col(), stack.getLiteralPath(), false, I18nConstants.SM_TARGET_TRANSFORM_EXPRESSION_ERROR, e.getMessage());
        }
      }
    }
    return ok;
  }

  private String inferEvaluateType(ValidationFrame frame, VariableSet variables, List<Element> params, VariableDefn contextVariable) {
    try {
      Element expression = params.get(params.size() - 1);
      TypeDetails details = checkEvaluateExpression(frame, variables, expression, expression.getChildValue("value"), contextVariable);
      if (details != null && details.getTypes().size() == 1) {
        String type = TypeDetails.FhirTypeName(details.getType());
        if (type != null && details.getType().startsWith(TypeDetails.FP_NS)) {
          StructureDefinition typeDefinition = this.context.fetchTypeDefinition(type);
          if (typeDefinition != null) {
            type = typeDefinition.getType();
          }
        }
        return type;
      }
    } catch (Exception e) {
      // The validation pass has already reported this expression error.
    }
    return null;
  }

  /** the type of the expression, or null if the type of its context isn't known */
  private TypeDetails checkEvaluateExpression(ValidationFrame frame, VariableSet variables, Element expression, String value, VariableDefn contextVariable) throws Exception {
    FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = frame.newFHIRPathFrame(fpe);
    fpFrame.setLocation(expression.getPath());
    if (contextVariable != null && !contextVariable.hasTypeInfo()) {
      fpe.parse(fpFrame, value); // the type of the context isn't known, so only the syntax can be checked
      return null;
    }
    if (contextVariable == null) {
      return fpe.check(variables, fpFrame, (String) null, (String) null, (String) null, fpe.parse(fpFrame, value));
    }
    return fpe.check(variables, fpFrame, null, contextVariable.getSd().getUrl(), contextVariable.getEd().getPath(), fpe.parse(fpFrame, value));
  }

  private boolean validateTranslateTransform(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element target, NodeStack stack, VariableSet variables, List<Element> params,
      VariableDefn contextVariable, ElementDefinitionSource targetElement) {
    boolean ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), params.size() == 3, I18nConstants.SM_TARGET_TRANSFORM_MISSING_PARAMS, "translate");
    Element source = getParamValue(params, 0);
    Element map = getParamValue(params, 1);
    Element mode = getParamValue(params, 2);
    VariableDefn sourceVariable = null;
    if (rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), source != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_NO_PARAM, "source")) {
      if ("id".equals(source.fhirType())) {
        sourceVariable = variables.getVariable(source.getValue(), true);
        ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), sourceVariable != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_UNKNOWN_SOURCE, source.getValue()) && ok;
      }
    } else {
      ok = false;
    }
    if (rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), map != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_NO_PARAM, "map_uri")) {
      String reference = map.getValue();
      ConceptMap conceptMap;
      if (reference.startsWith("#")) {
        conceptMap = (ConceptMap) loadContainedResource(frame, errors, stack.getLiteralPath(), src, reference.substring(1), ConceptMap.class);
        ok = rule(frame, errors, "2023-03-01", IssueType.NOTFOUND, target.line(), target.col(), stack.getLiteralPath(), conceptMap != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_CM_NOT_FOUND, reference) && ok;
      } else {
        conceptMap = this.context.fetchResource(ConceptMap.class, reference, ElementModelUtilities.getVersionResolutionRules(map));
        warning(frame, errors, "2023-03-01", IssueType.NOTFOUND, target.line(), target.col(), stack.getLiteralPath(), conceptMap != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_CM_NOT_FOUND, reference);
      }
      if (conceptMap != null && ((contextVariable != null && contextVariable.hasTypeInfo()) || (sourceVariable != null && sourceVariable.hasTypeInfo()))) {
        ok = checkConceptMap(frame, errors, target.line(), target.col(), stack.getLiteralPath(), conceptMap, sourceVariable == null ? null : sourceVariable.getEd(), targetElement == null ? null : targetElement.getEd()) && ok;
      }
    } else {
      ok = false;
    }
    if (mode != null) {
      String modeCode = mode.getValue();
      ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), Utilities.existsInList(modeCode, "code", "system", "display", "Coding", "CodeableConcept"), I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_CM_BAD_MODE, modeCode) && ok;
    }
    return ok;
  }

  private boolean checkParamExistsOrPrimitive(ValidationFrame frame, List<ValidationMessage> errors, Element e, String transform, String parameterName, Element target, VariableSet variables, NodeStack stack, boolean ok, boolean mandatory) {
    if (!mandatory && e == null) {
      return ok;
    } else if (rule(frame, errors, "2023-05-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), e != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_NO_PARAM, parameterName)) {
      if ("id".equals(e.fhirType())) {
        VariableDefn sv = variables.getVariable(e.getValue(), true);
        if (sv == null) {
          // the variable could also be in an output parameter
          sv = variables.getVariable(e.getValue(), false);
        }
        ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), sv != null, I18nConstants.SM_TARGET_TRANSFORM_OP_UNKNOWN_SOURCE, transform, parameterName, e.getValue()) && ok;
      } else {
        ok = rule(frame, errors, "2023-03-01", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), e.isPrimitive(), I18nConstants.SM_TARGET_TRANSFORM_OP_INVALID_TYPE, transform, parameterName, e.fhirType()) && ok;
      }
      return ok;
    } else {
      return false;
    }
 
  }

  private boolean checkTransformParam(ValidationFrame frame, List<ValidationMessage> errors, Element e, String transform, String parameterName, Element target, VariableSet variables, NodeStack stack, boolean ok, boolean mandatory) {
    if (!mandatory && e == null) {
      return ok;
    } else if (rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), e != null, I18nConstants.SM_TARGET_TRANSFORM_TRANSLATE_NO_PARAM, parameterName)) {
      if ("id".equals(e.fhirType())) {
        VariableDefn sv = variables.getVariable(e.getValue(), true);
        if (sv == null) {
          // the variable could also be in an output parameter
          sv = variables.getVariable(e.getValue(), false);
        }
        ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), sv != null, I18nConstants.SM_TARGET_TRANSFORM_OP_UNKNOWN_SOURCE, transform, parameterName, e.getValue()) && ok;
      } else {
        ok = rule(frame, errors, "2026-08-31", IssueType.INVALID, target.line(), target.col(), stack.getLiteralPath(), e.isPrimitive(), I18nConstants.SM_TARGET_TRANSFORM_OP_INVALID_TYPE, transform, parameterName, e.fhirType()) && ok;
      }
      return ok;
    } else {
      return false;
    }
  }

  private boolean isElementandSlicing(List<ElementDefinitionSource> els) {
    if (els.size()== 0) {
      return false;
    }
    String path = els.get(0).getEd().getPath();
    for (int i = 1; i < els.size(); i++ ) {
      if (!els.get(i).getEd().hasSliceName() || !els.get(i).getEd().getPath().equals(path)) {
        return false;
      }
    }
    return true;
  }

  private boolean checkConceptMap(ValidationFrame frame, List<ValidationMessage> errors, int line, int col, String literalPath, ConceptMap cm, ElementDefinition srcED, ElementDefinition tgtED) { 
    boolean ok = true;
    ValueSet srcVS = null;
    if (srcED != null) {
      if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, srcED.getBinding().hasValueSet() && srcED.getBinding().getStrength() == BindingStrength.REQUIRED, I18nConstants.SM_TARGET_TRANSLATE_BINDING_SOURCE)) {
        srcVS = context.findTxResource(ValueSet.class, srcED.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(srcED.getBinding().getValueSetElement()));
        if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, srcVS != null, I18nConstants.SM_TARGET_TRANSLATE_BINDING_VS_SOURCE, srcED.getBinding().getValueSet())) {
          ValueSetExpansionOutcome vse = context.expandVS(srcVS, true, false);
          if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, vse.isOk(), I18nConstants.SM_TARGET_TRANSLATE_BINDING_VSE_SOURCE, vse.getError())) {
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
            for (ValueSetExpansionContainsComponent c : vse.getValueset().getExpansion().getContainsList()) {
              if (!ConceptMapUtilities.hasMappingForSource(cm, c.getSystem(), c.getVersion(), c.getCode())) {
                b.append(c.getCode());
              }
            }
            if (b.count() > 0) {
              warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, false, I18nConstants.SM_TARGET_TRANSLATE_BINDING_SOURCE_UNMAPPED, b.toString());
            }
          }          
        }        
      }
    }
    if (tgtED != null) {
      if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, tgtED.getBinding().hasValueSet() && tgtED.getBinding().getStrength() == BindingStrength.REQUIRED, I18nConstants.SM_TARGET_TRANSLATE_BINDING_TARGET)) {
        ValueSet vs = context.findTxResource(ValueSet.class, tgtED.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(tgtED.getBinding().getValueSetElement()));
        if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, vs != null, I18nConstants.SM_TARGET_TRANSLATE_BINDING_VS_TARGET, tgtED.getBinding().getValueSet())) {
          ValueSetExpansionOutcome vse = context.expandVS(vs, true, false);
          if (warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, vse.isOk(), I18nConstants.SM_TARGET_TRANSLATE_BINDING_VSE_TARGET, vse.getError())) {
            List<String> systems = new ArrayList<>();
            if (srcVS != null) {
              for (ConceptSetComponent  inc : srcVS.getCompose().getIncludeList()) {
                systems.add(inc.getSystem());
              }
            }
            List<Coding> codes = ConceptMapUtilities.listTargets(cm, systems);
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
            for (Coding code : codes) {
              if (!ValueSetUtilities.hasCodeInExpansion(vse.getValueset(), code)) {
                b.append(code.getCode());
              }
            }
            if (b.count() > 0) {
              warning(frame, errors, "2023-03-01", IssueType.INVALID, line, col, literalPath, false, I18nConstants.SM_TARGET_TRANSLATE_BINDING_TARGET_WRONG, b.toString());
            }
          }          
        }        
      }
    }
    return ok;
  }

  private String inferType(RuleInformation ruleInfo, VariableSet variables, Element rule, String transform, List<Element> params) {
    // under some special conditions, we can infer what the type will be:
    //  * there's a nominated default variable 
    //  * that variable has as single type
    //  * there's a create/copy with no param
    //  * there's a single dependent rule with name = StructureMapUtilities.DEF_GROUP_NAME
    //  * there's a default type group for the type of the source type 
    // otherwise, we can't know the target type. 
    
    if (ruleInfo.getDefVariable() != null && Utilities.existsInList(transform, "create", "copy") && params.isEmpty()) {
      VariableDefn v = variables.getVariable(ruleInfo.getDefVariable(), SOURCE);
      if (v != null && v.getEd() != null  && (v.getEd().getTypeList().size() == 1 || v.getType() != null)) {
        List<Element> dependents = rule.getChildrenByName("dependent");
        String type = v.getType() != null ? getTypeFromDefn(v.getEd(), v.getType()) : v.getEd().getTypeFirstRep().getWorkingCode();
        if (dependents.size() == 1 && StructureMapUtilities.DEF_GROUP_NAME.equals(dependents.get(0).getChildValue("name"))) {
          // now, we look for a default group.
          // todo: look in this source
          // now look through the inputs
          for (StructureMap map : imports) {
            for (StructureMapGroupComponent grp : map.getGroupList()) {
              if (grp.getTypeMode() != StructureMapGroupTypeModeVS.NULL && grp.getInputList().size() == 2) {
                String grpType = getTypeForGroupInput(map, grp, grp.getInputList().get(0));
                if (sameTypes(type, grpType)) {
                  String tgtType = getTypeForGroupInput(map, grp, grp.getInputList().get(1));
                  if (tgtType != null) {
                    return tgtType;
                  }
                }
              }
            }
          }
        } else if (dependents.size() == 0) {
          for (StructureMap map : imports) {
            for (StructureMapGroupComponent grp : map.getGroupList()) {
              if (grp.getTypeMode() == StructureMapGroupTypeModeVS.TYPEANDTYPES && grp.getInputList().size() == 2) {
                String grpType = getTypeForGroupInput(map, grp, grp.getInputList().get(0));
                if (sameTypes(type, grpType)) {
                  String tgtType = getTypeForGroupInput(map, grp, grp.getInputList().get(1));
                  if (tgtType != null) {
                    return tgtType;
                  }
                }
              }
            }
          }
          
        }
      }
    }
    return null;
  }

  private String getTypeFromDefn(ElementDefinition ed, String type) {
    for (TypeRefComponent td : ed.getTypeList()) {
      StructureDefinition sd = context.fetchTypeDefinition(td.getWorkingCode());
      if (sd != null && type.equals(sd.getType())) {
        return td.getWorkingCode();
      }
    }
    return type;
  }

  private boolean sameTypes(String type1, String type2) {
    if (type1 == null || type2 == null) {
      return false;
    }
    if (!Utilities.isAbsoluteUrl(type1)) {
      type1 = "http://hl7.org/fhir/StructureDefinition/"+type1;
    }
    if (!Utilities.isAbsoluteUrl(type2)) {
      type2 = "http://hl7.org/fhir/StructureDefinition/"+type2;
    }
    return type1.equals(type2);
  }

  private String getTypeForGroupInput(StructureMap map, StructureMapGroupComponent grp,  StructureMapGroupInputComponent input) {
    if (input == null) {
      return null;
    }
    String type = input.getType();
    if (type == null) {
      return null;
    }
    StructureMapModelModeVS mode = input.getMode() == StructureMapInputModeVS.SOURCE ? StructureMapModelModeVS.SOURCE : StructureMapModelModeVS.TARGET;
    for (StructureMapStructureComponent st : map.getStructureList()) {
      if (type.equals(st.getAlias()) && mode == st.getMode()) {
        return st.getUrl();
      }
    }
    return type;
  }

  private List<String> listTypes(List<TypeRefComponent> types) {
    List<String> res = new ArrayList<>();
    for (TypeRefComponent td : types) {
      res.add(td.getWorkingCode());
    }
    Collections.sort(res);
    return res;
  }

  private String render(List<ElementDefinitionSource> list) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ElementDefinitionSource t : list) {
      b.append(t.getEd().getId());
    }
    return b.toString();
  }

  private List<ElementDefinitionSource> getElementDefinitions(StructureDefinition sd, ElementDefinition ed, String type, String element) {
    List<ElementDefinitionSource> result = new ArrayList<>();
    List<ElementDefinition> children = profileUtilities.getChildList(sd, ed);
    if (children == null || children.isEmpty()) {
      getElementDefinitionChildrenFromTypes(result, ed, type, element);
    } else {
      for (ElementDefinition t : children) {
        if (t.getNameBase().equals(element)) {
          if (t.hasContentReference()) {
            String url = t.getContentReference().substring(0, t.getContentReference().indexOf("#"));
            String path = t.getContentReference().substring(t.getContentReference().indexOf("#")+1);
            StructureDefinition sdt = "".equals(url) || url.equals(sd.getUrl()) ? sd : context.fetchResource(StructureDefinition.class, url,
              ExtensionUtilities.getVersionResolutionRules(t.getContentReferenceElement()));
            if (sdt == null) {
              throw new Error("Unable to resolve "+url);
            } else {
              ElementDefinition t2 = sdt.getSnapshot().getElementByPath(path);
              if (t2 == null) {
                t2 = sdt.getSnapshot().getElementById(path);
              }
              if (t2 == null) {
                throw new Error("Unable to resolve "+path+" in "+url);
              } else {
                result.add(new ElementDefinitionSource(sdt, t2));
              }
            }
          } else {
            result.add(new ElementDefinitionSource(sd, t));
          }
        }
      }
    }
    return result;
  }

  private void getElementDefinitionChildrenFromTypes(List<ElementDefinitionSource> result, ElementDefinition ed, String type, String element) {
    for (TypeRefComponent td : ed.getTypeList()) {
      String tn = td.getWorkingCode();
      StructureDefinition sdt = context.fetchTypeDefinition(tn);
      if (sdt != null) {
        if (isSpecialisation(sdt, type)) {
          addElementsToResult(result, type, element, tn, context.fetchTypeDefinition(type));
        } else {
          addElementsToResult(result, type, element, tn, sdt);
        }
      }
    }
  }

  private void addElementsToResult(List<ElementDefinitionSource> result, String type, String element, String tn, StructureDefinition sdt) {
    if (type == null || typeMatches(tn, type) || (sdt != null && sdt.getType().equals(type))) {
      if (sdt != null) {
        for (ElementDefinition t : sdt.getSnapshot().getElementList()) {
          if (Utilities.charCount(t.getPath(), '.') == 1 && t.getNameBase().equals(element)) {
            result.add(new ElementDefinitionSource(sdt, t));
          }
        }
      } else {
        log.info("Unable to find type " + type);
      }
    }
  }

  private boolean isSpecialisation(StructureDefinition sdt, String type) {
    StructureDefinition t = context.fetchTypeDefinition(type);
    while (t != null) {
      if (t == sdt) {
        return true;
      }
      t = context.fetchResource(StructureDefinition.class, t.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(t.getBaseDefinitionElement()));
    }
    return false;
  }

  private boolean isLessOrEqual(String value, String limit) {
    if (Utilities.isInteger(value) || !Utilities.isInteger(limit)) {
      int v = Integer.parseInt(value);
      int l = Integer.parseInt(limit);
      return v <= l;
    }
    return true; // no issue in this case
  }

  private boolean isMoreOrEqual(String value, int limit) {
    if (Utilities.isInteger(value)) {
      int v = Integer.parseInt(value);
      return v >= limit;
    }
    return true; // no issue in this case
  }


  private boolean validateDependent(ValidationFrame frame, List<ValidationMessage> errors, Element src, Element group, Element dependent, NodeStack stack, VariableSet variables) {
    boolean ok = true;
    String name = dependent.getChildValue("name");
    if (StructureMapUtilities.DEF_GROUP_NAME.equals(name)) {
      VariableDefn srcVar = variables.getVariable(StructureMapUtilities.AUTO_VAR_NAME, true);
      VariableDefn tgtVar = variables.getVariable(StructureMapUtilities.AUTO_VAR_NAME, false);
      if (srcVar != null && srcVar.hasTypeInfo() && tgtVar != null && tgtVar.hasTypeInfo()) {
        String srcType = srcVar.getWorkingType();
        String tgtType = tgtVar.getWorkingType();
        if (rule(frame, errors, "2023-03-01", IssueType.NOTFOUND, dependent.line(), dependent.col(), stack.getLiteralPath(), srcType != null, I18nConstants.SM_SOURCE_TYPE_NOT_FOUND) &&
            rule(frame, errors, "2023-03-01", IssueType.NOTFOUND, dependent.line(), dependent.col(), stack.getLiteralPath(), tgtType != null, I18nConstants.SM_TARGET_TYPE_NOT_FOUND)) {
          StructureMapGroupComponent grp = findDefaultGroup(src, srcType, srcVar.sd.getUrl(), tgtType, tgtVar.sd.getUrl());
          ok = rule(frame, errors, "2023-03-01", IssueType.NOTFOUND, dependent.line(), dependent.col(), stack.getLiteralPath(), grp != null, I18nConstants.SM_MATCHING_RULEGROUP_NOT_FOUND, 
                  srcType+" ("+srcVar.sdSummary()+")", tgtType+" ("+tgtVar.sdSummary()+")") && ok;
        } else {
          ok = false;
        }      
      }
    } else {
      ResolvedGroup grp = resolveGroup(name, src);
      if (rule(frame, errors, "2023-03-01", IssueType.NOTFOUND, dependent.line(), dependent.col(), stack.getLiteralPath(), grp != null, I18nConstants.SM_RULEGROUP_NOT_FOUND, name)) {
        List<Element> params = dependent.getChildren(VersionUtilities.isR5Plus(context.getFHIRVersion()) ? "parameter" : "variable");
        if (rule(frame, errors, "2023-03-01", IssueType.INVALID, dependent.line(), dependent.col(), stack.getLiteralPath(), params.size() == grp.getTargetGroup().getInputList().size(), I18nConstants.SM_RULEGROUP_PARAM_COUNT_MISMATCH, name, params.size(), grp.getTargetGroup().getInputList().size())) {
          VariableSet lvars = new VariableSet();
          int cc = 0;
          for (Element param : params) {
            NodeStack pstack = stack.push(param, cc, null, null);
            StructureMapGroupInputComponent input = grp.getTargetGroup().getInputList().get(cc);
            String iType = resolveType(grp, input, src);
            String pname = input.getName();
            if (input.getMode() == null) {
              // the input has no mode (1..1, reported by the cardinality check), so there is nothing to match the parameter against
              ok = false;
              cc++;
              continue;
            }
            VariableDefn v = getParameter(errors, param, pstack, variables, input.getMode());
            if (v == null && input.getMode() == StructureMapInputModeVS.SOURCE) {
              // target can transition to the source
              v = getParameter(errors, param, pstack, variables, StructureMapInputModeVS.TARGET);
            }

            if (rule(frame, errors, "2023-06-27", IssueType.INVALID, param.line(), param.col(), pstack.getLiteralPath(), v != null, I18nConstants.SM_DEPENDENT_PARAM_NOT_FOUND, pname, input.getMode().toCode(), variables.summary())) {
              if (rule(frame, errors, "2023-03-01", IssueType.INVALID, param.line(), param.col(), pstack.getLiteralPath(),
                    v.mode.equals(input.getMode().toCode()) || (v.mode.equals("target") && input.getMode() == StructureMapInputModeVS.SOURCE), I18nConstants.SM_DEPENDENT_PARAM_MODE_MISMATCH, param.getChildValue("name"), v.mode, input.getMode().toCode(), grp.getTargetGroup().getName()) &&
                rule(frame, errors, "2023-03-01", IssueType.INVALID, param.line(), param.col(), pstack.getLiteralPath(), typesMatch(v, iType), I18nConstants.SM_DEPENDENT_PARAM_TYPE_MISMATCH, 
                    pname, v.summary(), input.getType(), grp.getTargetGroup().getName(), input.getType(), grp.getTargetMap() == null ? "$this" : grp.getTargetMap().getVersionedUrl())) {
                lvars.add(pname, v);  
              } else {
                ok = false;
              }
            } else {
              ok = false;
            }
            cc++;
          }
          if (ok && grp.getTargetGroup().hasUserData(UserDataNames.map_source)) {
            Element g = (Element) grp.getTargetGroup().getUserData(UserDataNames.map_source);
            if (groupParameters.containsKey(g)) {
              VariableSet pvars = groupParameters.get(g);
              boolean pvarsMatchLvars = pvars.matches(lvars);
              warning(frame, errors, "2023-03-01", IssueType.INVALID, dependent.line(), dependent.col(), stack.getLiteralPath(), pvarsMatchLvars, I18nConstants.SM_DEPENDENT_PARAM_TYPE_MISMATCH_DUPLICATE, grp.getTargetGroup().getName(), pvars.summary(), lvars.summary());
            } else {
              groupParameters.put(g, lvars);
            }
          }
        }
      } else {
        ok = false;
      }
    }
    return ok;
  }

  private String resolveType(ResolvedGroup grp, StructureMapGroupInputComponent input, Element map) {
    if (grp.getTargetMap() == null) {
      List<Element> structures = map.getChildrenByName("structure");
      for (Element structure : structures) {
        String alias = structure.getChildValue("alias");
        if (alias != null && alias.equals(input.getType())) {
          return structure.getChildValue("url");
        }
      }      
    } else {
      for (StructureMapStructureComponent struc : grp.getTargetMap().getStructureList()) {
        if (struc.hasAlias() && struc.getAlias().equals(input.getType())) {
          return struc.getUrl();
        }
      }
    }
    return input.getType();
  }

  private String resolveType(String type, String mode, Element map) {
    List<Element> structures = map.getChildrenByName("structure");
    for (Element structure : structures) {
      String alias = structure.getChildValue("alias");
      if ((alias != null && alias.equals(type)) && (mode == null || mode.equals(structure.getNamedChildValue("mode", false)))) {
        return structure.getChildValue("url");
      }
    }      

    return type;
  }
  
  private StructureMapGroupComponent findDefaultGroup(Element src, String srcType, String srcUrl, String tgtType, String tgtUrl) {    
    List<Element> groups = src.getChildrenByName("group");
    for (Element group : groups) {
      if (Utilities.existsInList(group.getChildValue("typeMode"), "types", "type-and-types")) {
        List<Element> inputs = group.getChildrenByName("input");
        if (inputs.size() == 2 && "source".equals(inputs.get(0).getChildValue("mode")) && "target".equals(inputs.get(1).getChildValue("mode"))) {
          String srcT = resolveInputType(src, inputs.get(0));
          String tgtT = resolveInputType(src, inputs.get(1));
          if (sameTypes(srcT, srcType) && sameTypes(tgtT, tgtType) || sameTypes(srcT, srcUrl) && sameTypes(tgtT, tgtUrl)) {
            return makeGroupComponent(group);
          }
        }
      }
    }
    for (StructureMap map : imports) {
      for (StructureMapGroupComponent grp : map.getGroupList()) {
        if ((grp.getTypeMode() == StructureMapGroupTypeModeVS.TYPES || grp.getTypeMode() == StructureMapGroupTypeModeVS.TYPEANDTYPES) &&
            grp.getInputList().size() == 2 && grp.getInputList().get(0).getMode() == StructureMapInputModeVS.SOURCE && grp.getInputList().get(1).getMode() == StructureMapInputModeVS.TARGET) {
          String srcT = resolveInputType(map, grp.getInputList().get(0));
          String tgtT = resolveInputType(map, grp.getInputList().get(1));
          if (sameTypes(srcT, srcType) && sameTypes(tgtT, tgtType) || sameTypes(srcT, srcUrl) && sameTypes(tgtT, tgtUrl)) {
            return grp;
          }
        }
      }
    }
    return null;
  }


  private String resolveInputType(StructureMap map, StructureMapGroupInputComponent input) {
    String type = input.getType();
    if (type == null) {
      return null;
    }
    for (StructureMapStructureComponent structure : map.getStructureList()) {
      if (type.equals(structure.getAlias())) {
        return structure.getUrl();
      }
    }
    StructureDefinition sd = context.fetchTypeDefinition(type);
    return sd == null ? null : sd.getUrl();
  }

  private String resolveInputType(Element src, Element input) {
    String type = input.getChildValue("type");
    if (type == null) {
      return null;
    }
    for (Element structure : src.getChildren("structure")) { // the structures (and their aliases) are on the map
      if (type.equals(structure.getChildValue("alias"))) {
        return structure.getChildValue("url");
      }
    }
    StructureDefinition sd = context.fetchTypeDefinition(type);
    return sd == null ? null : sd.getUrl();
  }

  private boolean typesMatch(VariableDefn v, String type) {
    if (type == null || !v.hasTypeInfo()) {
      return true;
    } else if (v.getSd().getUrl().equals(type) || v.getSd().getType().equals(type)) {
      return true;
    } else if (v.getType() != null && v.getType().equals(type)) {
      return true;
    } else {
      for (TypeRefComponent tr : v.getEd().getTypeList()) {
        if (typeMatches(type, tr.getWorkingCode())) {
          return true;
        }
      }
      StructureDefinition tsd = context.fetchTypeDefinition(type);
      if (tsd == null) {
        return false;
      }
      StructureDefinition sd = context.fetchTypeDefinition(v.getType());
      while (sd != null) {
        if (sd.getUrl().equals(tsd.getUrl())) {
          return true;
        }
        sd = context.fetchTypeDefinition(sd.getBaseDefinition());
      }
      return false;
    }
  }

  private boolean typeMatches(String t1, String t2) {
    if (!Utilities.isAbsoluteUrl(t1)) {
      t1 = "http://hl7.org/fhir/StructureDefinition/"+t1;
    }
    if (!Utilities.isAbsoluteUrl(t2)) {
      t2 = "http://hl7.org/fhir/StructureDefinition/"+t2;
    }
    return t1.equals(t2);
  }

  private VariableDefn getParameter(List<ValidationMessage> errors, Element param, NodeStack pstack, VariableSet variables, StructureMapInputModeVS mode) {
    if (VersionUtilities.isR5Plus(context.getFHIRVersion())) {
      Element v = param.getNamedChild("value", false);
      if (v.fhirType().equals("id")) {
        return variables.getVariable(v.primitiveValue(), mode == StructureMapInputModeVS.SOURCE);
      } else {
        String type = v.fhirType();
        StructureDefinition sd = context.fetchTypeDefinition(type);
        return new VariableDefn("$", "source").setType(1, sd, sd.getSnapshot().getElementFirstRep(), null);
      }
    } else {
      return variables.getVariable(param.primitiveValue(), mode == StructureMapInputModeVS.SOURCE);
    }
  }

}
