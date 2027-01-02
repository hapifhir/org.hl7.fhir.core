package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.model.core.SearchParameter;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Kind;
import org.hl7.fhir.services.fhirpath.ExpressionNode.Operation;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.IssueMessage;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class SearchParameterValidator extends BaseValidator {

  public class FhirPathSorter implements Comparator<ExpressionNode> {

    @Override
    public int compare(ExpressionNode arg0, ExpressionNode arg1) {
      return arg0.toString().compareTo(arg1.toString());
    }

  }

  private FHIRPathEngine fpe;

  public SearchParameterValidator(BaseValidator parent, FHIRPathEngine fpe) {
    super (parent);
    this.fpe = fpe;
  }
  
  public boolean validateSearchParameter(ValidationContext valContext, List<ValidationMessage> errors, Element cs, NodeStack stack) {
    boolean ok = true;
//    String url = cs.getNamedChildValue("url");
    String code = cs.getNamedChildValue("code");
    if (code != null) {
      warning(valContext.getFrame(), errors, "2025-02-27", IssueType.INVALID, stack.getLiteralPath(), !code.contains("."), I18nConstants.SEARCHPARAMETER_BAD_CHAR, ".", code);
      warning(valContext.getFrame(), errors, "2025-02-27", IssueType.INVALID, stack.getLiteralPath(), !code.contains("$"), I18nConstants.SEARCHPARAMETER_BAD_CHAR, "$", code);
      warning(valContext.getFrame(), errors, "2025-02-27", IssueType.INVALID, stack.getLiteralPath(), !code.contains("|"), I18nConstants.SEARCHPARAMETER_BAD_CHAR, "|", code);
    }
    if (cs.hasChild("expression", false)) {
      List<String> bases = new ArrayList<>();
      for (Element b : cs.getChildrenByName("base")) {
        if (!isForThisVersion(b)) {
          // e.g. DeviceUseStatement (to R4B) and DeviceUsage (R5 on) on one parameter: only the
          // bases that apply to the version being validated exist in the context
          continue;
        }
        if (b.hasExtension(ExtensionDefinitions.EXT_SEARCH_PARAMETER_BASE)) {
          bases.add(b.getExtensionValue(ExtensionDefinitions.EXT_SEARCH_PARAMETER_BASE).primitiveValue());
        } else {
          bases.add(b.primitiveValue());
        }
      }
      if (!bases.isEmpty()) { // that'd be an error somewhere else
        ok = checkExpression(valContext.getFrame(), errors, stack.push(cs.getNamedChild("expression", false), -1, null, null), cs.getNamedChildValue("expression", false), bases) && ok;
      }
    }
    String master = cs.getNamedChildValue("derivedFrom", false);
    if (!Utilities.noString(master)) {
      SearchParameter sp = context.fetchResource(SearchParameter.class, master, ElementModelUtilities.getVersionResolutionRules(cs.getNamedChild("derivedFrom")));
      if (warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE,stack.getLiteralPath(), sp != null, I18nConstants.SEARCHPARAMETER_NOTFOUND, master)) {
        // base must be in the master list of base
        List<Element> bl = cs.getChildren("base");
        for (Element b : bl) {
          if (!isForThisVersion(b)) {
            continue;
          }
          ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE,stack.getLiteralPath(), sp.hasBase(b.primitiveValue()) || sp.hasBase("Resource") || (sp.hasBase("DomainResource") && isDomainResource(b.primitiveValue())), I18nConstants.SEARCHPARAMETER_BASE_WRONG, master, b.primitiveValue()) && ok;
        }
        ok = rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE,stack.getLiteralPath(), !cs.hasChild("type", false) || sp.getType() == null || sp.getType().toCode().equals(cs.getNamedChildValue("type", false)), I18nConstants.SEARCHPARAMETER_TYPE_WRONG, sp.getType() == null ? null : sp.getType().toCode(), cs.getNamedChildValue("type", false)) && ok;
        if (sp.getExpression() != null && cs.hasChild("expression", false) && !sp.getExpression().equals(cs.getNamedChildValue("expression", false))) {
          List<String> bases = new ArrayList<>();
          for (Element b : cs.getChildren("base")) {
            if (isForThisVersion(b)) {
              bases.add(b.primitiveValue());
            }
          }
          String expThis = canonicalise(valContext.getFrame(), cs.getNamedChildValue("expression", false), bases);
          String expOther = canonicalise(valContext.getFrame(), sp.getExpression(), bases); 
          warning(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE,stack.getLiteralPath(), expThis == null ? expOther == null : expThis.equals(expOther), I18nConstants.SEARCHPARAMETER_EXP_WRONG, master, sp.getExpression(), cs.getNamedChildValue("expression", false));
        }        
      }
    }
    if ("composite".equals(cs.getNamedChildValue("type", false))) {
      List<Element> components = cs.getChildren("component");
      if (rule(valContext.getFrame(), errors, NO_RULE_DATE, IssueType.BUSINESSRULE, stack.getLiteralPath(), components.size() > 1, I18nConstants.SEARCHPARAMETER_MISSING_COMPONENTS)) {
        // todo: check compositions        
      } else {
        ok = false;
      }
      
    }
    return ok;
  }

  private boolean checkExpression(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String expression, List<String> bases) {
    boolean ok = true;
    try {
      List<IssueMessage> warnings = new ArrayList<>();
      FHIRPathEngine.FHIRPathEvaluationFrame fpFrame = frame.newFHIRPathFrame(fpe);
      ExpressionNode node = fpe.parse(fpFrame, expression);
      fpe.checkOnTypes(null, fpFrame, "Resource", bases.size() == 1 ? bases.get(0) : "Resource", bases, node, warnings);
      checkFHIRPathRegexes(frame, errors, stack, node);
      for (IssueMessage m : warnings) {
        warning(frame, errors, "2023-07-27", IssueType.BUSINESSRULE, stack, m.getId(), false, m.getMessage());
      }
    } catch (Exception e) {
      if (frame.getSettings().isDebug()) {
        e.printStackTrace();
      }
      ok = rule(frame, errors, "2023-06-19", IssueType.INVALID, stack, false, I18nConstants.ED_SEARCH_EXPRESSION_ERROR, expression, e.getMessage()) && ok;
    }   
    return ok;
  }

  /** whether the resource type is based on DomainResource (so that a parameter for DomainResource is one for it) */
  private boolean isDomainResource(String type) {
    org.hl7.fhir.model.core.StructureDefinition sd = type == null ? null : context.fetchTypeDefinition(type);
    int guard = 0;
    while (sd != null && guard++ < 10) {
      if ("DomainResource".equals(sd.getType())) {
        return true;
      }
      sd = sd.hasBaseDefinition() ? context.fetchTypeDefinition(sd.getBaseDefinitionNoVersion().substring(sd.getBaseDefinitionNoVersion().lastIndexOf("/") + 1)) : null;
    }
    return false;
  }

  private String canonicalise(ValidationFrame frame, String path, List<String> bases) {
    ExpressionNode exp;
    try {
      exp = fpe.parse(frame.newFHIRPathFrame(fpe), path);
    } catch (Exception e) {
      // the expression can't be parsed (reported elsewhere, if it's the expression of this resource), so it's compared as is
      return path;
    }
    List<ExpressionNode> pass = new ArrayList<>();
    while (exp != null) {
      if ((exp.getKind() != Kind.Name && !(exp.getKind() == Kind.Group && exp.getGroup().getKind() == Kind.Name))) {
        return path;
      }
      if (exp.getOperation() != null && exp.getOperation() != Operation.Union) {
        return path;
      }
      ExpressionNode nexp = exp.getOpNext();
      exp.setOperation(null);
      exp.setOpNext(null);  
      String name = exp.getKind() == Kind.Name ? exp.getName() : exp.getGroup().getName(); 
      if (context.getResourceNames().contains(name)) {
        if (bases.contains(name)) {
          pass.add(exp);
        }
      } else {
        pass.add(exp);
      }     
      exp = nexp; 
    }
    Collections.sort(pass, new FhirPathSorter());
    for (int i = 0; i < pass.size()-1; i++) {
      pass.get(i).setOperation(Operation.Union);
      pass.get(i).setOpNext(pass.get(i+1));
    }
    return pass.size() > 0 ? pass.get(0).toString() : null;
  }

}
