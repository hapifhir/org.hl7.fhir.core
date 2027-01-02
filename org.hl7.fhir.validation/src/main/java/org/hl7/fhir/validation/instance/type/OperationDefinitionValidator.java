package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.DataType;
import org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent;
import org.hl7.fhir.model.core.OperationDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.utilities.DefinitionNavigator;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.util.ArrayList;
import java.util.List;

public class OperationDefinitionValidator extends BaseValidator {

  private FHIRPathEngine fpe;

  public OperationDefinitionValidator(BaseValidator parent, FHIRPathEngine fpe) {
    super (parent);
    this.fpe = fpe;
  }
  
  public boolean validateOperationDefinition(ValidationContext valContext, List<ValidationMessage> errors, Element od, NodeStack stack) {
    boolean ok = true;

    if (od.hasChild("base")) {
      String url = od.getNamedChildValue("url");
      String base = od.getNamedChildValue("base");
      String last = url;
      OperationDefinition opDef = context.fetchResource(OperationDefinition.class, base, ElementModelUtilities.getVersionResolutionRules(od.getNamedChild("url")));
      java.util.Set<String> visited = new java.util.HashSet<String>(); // the circle might be among the bases, and not come back to this definition
      while (opDef != null) {
        boolean self = url != null && url.equals(opDef.getUrl());
        if (self || !visited.add(opDef.getVersionedUrl())) {
          ok = false;
          rule(valContext.getFrame(), errors, "2026-01-26", IssueType.UNKNOWN, stack, false, I18nConstants.OPDEF_CIRCULAR_DEFINITION, self ? url : opDef.getUrl(), last);
          break;
        }
        last = base;
        base = opDef.getBase();
        opDef = context.fetchResource(OperationDefinition.class, base, ExtensionUtilities.getVersionResolutionRules(opDef.getBaseElement()));
      }
    }
    if (od.hasChild("inputProfile")) {
      ok = validateProfile(valContext.getFrame(), errors, stack.push(od.getNamedChild("inputProfile"), -1, null, null), od, od.getNamedChild("inputProfile"), "in") && ok;
    }
    if (od.hasChild("outputProfile")) {
      ok = validateProfile(valContext.getFrame(), errors, stack.push(od.getNamedChild("outputProfile"), -1, null, null), od, od.getNamedChild("outputProfile"), "out") && ok;
    }

    return ok;
  }

  private boolean validateProfile(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element od, Element url, String use) {
    boolean  ok = true;
    StructureDefinition sdt = context.fetchResource(StructureDefinition.class, url.primitiveValue(), ElementModelUtilities.getVersionResolutionRules(url));
    if (rule(frame, errors, "2025-04-08", IssueType.UNKNOWN, stack, sdt != null, I18nConstants.OPDEF_PROFILE_NOT_FOUND, use, url) &&
        rule(frame, errors, "2025-04-08", IssueType.INVALID, stack, "Parameters".equals(sdt.getType()), I18nConstants.OPDEF_PROFILE_NOT_PARAMETERS, use, url)) {
      DefinitionNavigator profile = new DefinitionNavigator(context, sdt, false, true);
      List<Element> params = od.getChildren("parameter");
      List<Element> matched = new ArrayList<Element>();
      if (profile.childByName("parameter") != null && profile.childByName("parameter").hasSlices()) {
        for (DefinitionNavigator slice : profile.childByName("parameter").slices()) {
          DefinitionNavigator nameSlice = slice.childByName("name");
          if (rule(frame, errors, "2025-04-08", IssueType.UNKNOWN, stack, nameSlice != null, I18nConstants.OPDEF_PROFILE_NO_SLICE, use, slice.current().getSliceName())) {
            DataType name = nameSlice.current().hasFixed() ? nameSlice.current().getFixed() : nameSlice.current().getPattern();
            if (rule(frame, errors, "2025-04-08", IssueType.UNKNOWN, stack, name != null, I18nConstants.OPDEF_PROFILE_NO_FIXED, use, slice.current().getSliceName())) {
              String paramName = name.primitiveValue();
              Element param = getParamByName(params, paramName, use);
              if (param == null) {
                warning(frame, errors, "2025-04-08", IssueType.UNKNOWN, stack, false, I18nConstants.OPDEF_PROFILE_NOT_IN_PARAM, use, paramName, sdt.getVersionedUrl());
              } else {
                matched.add(param);
                NodeStack nsp = stack.push(param, params.indexOf(param), null, null);
                ok = compareParameterDefinitions(frame, errors, nsp, use, paramName, slice, param, sdt) && ok;
              }
            } else {
              ok = false;
            }
          } else {
            ok = false;
          }
        }
      }
      int i = 0;
      for (Element p : params) {
        if (!matched.contains(p) && use.equals(p.getNamedChildValue("use"))) {
          NodeStack nsp = stack.push(p, i, null, null);
          warning(frame, errors, "2025-04-08", IssueType.UNKNOWN, nsp, false, I18nConstants.OPDEF_PROFILE_NOT_IN_PROFILE, use, p.getNamedChildValue("name"));
        }
        i++;
      }
    } else {
      ok = false;
    }
    return ok;
  }

  private boolean compareParameterDefinitions(ValidationFrame frame, List<ValidationMessage> errors, NodeStack nsp, String use, String paramName, DefinitionNavigator slice, Element param, StructureDefinition sdt) {
    boolean ok = true;
    int minParam = Utilities.parseInt(param.getNamedChildValue("min"), -1);
    int minProfile = slice.current().getMin();
    if (minParam > -1) {
      ok = rule(frame, errors, "2025-04-08", IssueType.UNKNOWN, nsp, minParam == minProfile, I18nConstants.OPDEF_PROFILE_NOT_VALUE_MISMATCH, use, paramName, "min", param.getNamedChildValue("min"), slice.current().getMin(), sdt) && ok;
    }
    int maxParam = parseMax(param.getNamedChildValue("max"));
    int maxProfile =  parseMax(slice.current().getMax());
    if (maxParam > -1 && maxProfile > -1) {
      ok = rule(frame, errors, "2025-04-08", IssueType.UNKNOWN, nsp, maxParam == maxProfile, I18nConstants.OPDEF_PROFILE_NOT_VALUE_MISMATCH, use, paramName, "max", param.getNamedChildValue("max"), slice.current().getMax(), sdt) && ok;
    }
    
    List<String> allowedTypes = new ArrayList<>();
    if (param.hasExtension(ExtensionDefinitions.EXT_ALLOWED_TYPE)) {
      for (Element ex : param.getExtensions(ExtensionDefinitions.EXT_ALLOWED_TYPE)) {
        allowedTypes.add(ex.getNamedChildValue("value"));
      }
    } else if (param.hasChildren("allowedType")) {
      for (Element at : param.getChildren("allowedType")) {
        allowedTypes.add(at.primitiveValue());
      }      
    } else if (param.hasChild("type")) {
      allowedTypes.add(param.getNamedChildValue("type"));
    }
    
    List<String> allowedTargets = new ArrayList<>();
    for (Element at : param.getChildren("targetProfile")) {
      allowedTargets.add(at.primitiveValue());
    } 
    List<String> profileTypes = new ArrayList<>();
    List<String> profileTargets = new ArrayList<>();
    DefinitionNavigator valueDefn = slice.childByName("value");
    DefinitionNavigator resDefn = slice.childByName("resource");
    DefinitionNavigator partDefn = slice.childByName("part");
    if (valueDefn != null && isUsed(valueDefn, resDefn, partDefn)) {
      for (TypeRefComponent tr : valueDefn.current().getTypeList()) {
        String t = tr.getWorkingCode();
        profileTypes.add(t);
        ok = rule(frame, errors, "2025-04-08", IssueType.INVALID, nsp, allowedTypes.contains(t), I18nConstants.OPDEF_PROFILE_TYPE_NOT_IN_PARAMS, use, paramName, t, presentProfilesList(allowedTypes), sdt.getVersionedUrl()) && ok;
        for (CanonicalType ct : tr.getTargetProfileList()) {
          profileTargets.add(ct.asStringValue());
        }
      }
    }
    if (resDefn != null && isUsed(resDefn, valueDefn, partDefn)) {
      for (TypeRefComponent tr : resDefn.current().getTypeList()) {
        String t = tr.getWorkingCode();
        profileTypes.add(t);
        for (CanonicalType ct : tr.getTargetProfileList()) {
          profileTargets.add(ct.asStringValue());
        }
        ok = rule(frame, errors, "2025-04-08", IssueType.INVALID, nsp, allowedTypes.contains(t), I18nConstants.OPDEF_PROFILE_TYPE_NOT_IN_PARAMS, use, paramName, t, presentProfilesList(allowedTypes), sdt.getVersionedUrl()) && ok;
      }
    }
    for (String t : allowedTypes) {
      ok = rule(frame, errors, "2025-04-08", IssueType.INVALID, nsp, profileTypes.contains(t), I18nConstants.OPDEF_PROFILE_TYPE_NOT_IN_PROFILE, use, paramName, t, presentProfilesList(profileTypes), sdt.getVersionedUrl()) && ok;        
    }

    for (String t : allowedTargets) {
      ok = rule(frame, errors, "2025-04-08", IssueType.INVALID, nsp, profileTargets.contains(t), I18nConstants.OPDEF_PROFILE_PROFILE_NOT_IN_PROFILE, use, paramName, t, presentProfilesList(profileTargets), sdt.getVersionedUrl()) && ok;        
    }
    
    String paramType = param.getNamedChildValue("type");
    if (paramType!=null && !paramType.equals("Element")) {
      // If the type is Element, then it's a polymorphic type and target profiles can't be declared in the operation because doing so
      // would violate opd-3: 'A targetProfile can only be specified for parameters of type Reference or Canonical'
      // Therefore, we can't check.  (Also, the parameter could be a mix of Reference and canonical, and each could have different targets.)
      for (String t : profileTargets) {
        ok = rule(frame, errors, "2025-04-08", IssueType.INVALID, nsp, allowedTargets.contains(t), I18nConstants.OPDEF_PROFILE_PROFILE_NOT_IN_PARAMS, use, paramName, t, presentProfilesList(allowedTargets), sdt.getVersionedUrl()) && ok;        
      }
    }

//    type / allowedType / extension
//    targetProfile
//    binding
//    
    // toodo later - part
    return ok;
  }

  private Object presentProfilesList(List<String> list) {
    if (list.isEmpty()) {
      return "(none)";
    } else {
      return CommaSeparatedStringBuilder.join2(",", " and ", Utilities.sorted(list));
    }
  }

  private boolean isUsed(DefinitionNavigator focus, DefinitionNavigator other1, DefinitionNavigator other2) {
    if ("0".equals(focus.current().getMax())) {
      return false;
    }
    if (other1.current().getMin() > 0) {
      return false;
    }
    if (other2.current().getMin() > 0) {
      return false;
    }
    return true;
  }

  private int parseMax(String max) {
    if ("*".equals(max)) {
      return Integer.MAX_VALUE;
    } else {
      return Utilities.parseInt(max, -1);
    }
  }

  private Element getParamByName(List<Element> params, String paramName, String use) {
    for (Element p : params) {
      if (paramName.equals(p.getNamedChildValue("name")) && use.equals(p.getNamedChildValue("use"))) {
        return p;
      }
    }
    return null;
  }


}
