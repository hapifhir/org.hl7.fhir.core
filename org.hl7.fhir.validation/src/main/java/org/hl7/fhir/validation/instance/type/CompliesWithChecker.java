package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.ElementDefinition.*;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.TerminologyUtilities;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.terminology.ExpansionOptions;
import org.hl7.fhir.services.terminology.ITerminologyClientManager;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.services.utilities.DefinitionNavigator;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.UUIDUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class CompliesWithChecker {

  private IWorkerContext context;
  private String id;

  public CompliesWithChecker(IWorkerContext context) {
    super();
    this.context = context;
    this.id = UUIDUtilities.makeUuidLC();
  }

  public List<ValidationMessage> checkCompliesWith(StructureDefinition claimee, StructureDefinition authority) throws IOException {
    List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
    
    DefinitionNavigator claimeeNavigator = new DefinitionNavigator(context, claimee, false, true);
    DefinitionNavigator authorityNavigator = new DefinitionNavigator(context, authority, false, true);

    String claimeePath = claimee.getType();
    if (!claimeePath.equals(authority.getType())) {
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_WRONG_TYPE, claimeePath, authority.getType()), IssueSeverity.ERROR));
    } else {
      checkCompliesWith(messages, claimeePath, claimeeNavigator, authorityNavigator, false);
    }
    return messages;
  }

  private void checkCompliesWith(List<ValidationMessage> messages, String claimeePath, DefinitionNavigator claimeeNavigator, DefinitionNavigator authorityNavigator, boolean isSlice) throws IOException {
    ElementDefinition claimeeElement = claimeeNavigator.current();
    ElementDefinition authorityElement = authorityNavigator.current();
    if (checkElementComplies(messages, claimeePath, claimeeElement, authorityElement, claimeeNavigator.getStructure(), authorityNavigator.getStructure(), isSlice)) {

      // if the type and children are the same on both sides, we can stop checking 
      if (!typesIdentical(claimeeElement, authorityElement) || claimeeNavigator.hasInlineChildren() || authorityNavigator.hasInlineChildren()) {
        // in principle, there is always children, but if the profile 
        // doesn't walk into them, and there's more than one type, the 
        // 
        for (int i = 0; i < authorityNavigator.children().size(); i++) {
          DefinitionNavigator authorityChild = authorityNavigator.children().get(i);
          checkCompilesWith(messages, claimeePath, claimeeNavigator, authorityChild);
        }
      }
    }
  }

  private void checkCompilesWith(List<ValidationMessage> messages, String claimeePath, DefinitionNavigator claimeeNavigator, DefinitionNavigator authorityChild) throws IOException {
    DefinitionNavigator claimeeChild = claimeeNavigator.childByName(authorityChild.current().getName());
    String claimeePathInner = claimeePath+"."+authorityChild.current().getName();
    if (claimeeChild == null) {
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePathInner, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_MISSING, authorityChild.globalPath()), IssueSeverity.ERROR));
    } else if (authorityChild.sliced() || claimeeChild.sliced()) {
      if (!claimeeChild.hasSlices()) {
        if (authorityChild.hasSlices()) {
          // do we care? if the authority slicing is closed, or any are mandatory
          boolean wecare = authorityChild.current().getSlicing().getRules() == SlicingRules.CLOSED;
          for (DefinitionNavigator anSlice : authorityChild.slices()) {
            wecare = wecare || anSlice.current().getMin() > 0;
          }
          if (wecare) {
            messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePathInner,
              context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_UNSLICED, claimeePathInner), IssueSeverity.ERROR));
          }
        } 
        checkCompliesWith(messages, claimeePathInner, claimeeChild, authorityChild, false);
     } else if (!authorityChild.hasSlices()) {
        for (DefinitionNavigator cc : claimeeChild.slices()) {
          checkCompliesWith(messages, claimeePathInner+":"+claimeeChild.current().getSliceName(), cc, authorityChild, true);
        }
      } else {
        checkByDiscriminator(messages, authorityChild, claimeePathInner, claimeeChild);
      }
    } else {
      checkCompliesWith(messages, claimeePathInner, claimeeChild, authorityChild, false);
    }
  }

  private void checkByDiscriminator(List<ValidationMessage> messages, DefinitionNavigator authorityChild, String claimeePath, DefinitionNavigator claimeeChild) throws IOException {
    List<ElementDefinitionSlicingDiscriminatorComponent> discriminators = new ArrayList<>();
    if (slicingCompliesWith(messages, claimeePath, authorityChild.current(), claimeeChild.current(), discriminators)) {
      List<DefinitionNavigator> processed = new ArrayList<DefinitionNavigator>();
      for (DefinitionNavigator authoritySlice : authorityChild.slices()) {
        String slicePath = claimeePath +":"+authoritySlice.current().getSliceName();
        List<DiscriminatorData> discriminatorValues = new ArrayList<>();
        List<DefinitionNavigator> cnSlices = findMatchingSlices(messages, claimeePath, slicePath, claimeeChild.slices(), discriminators, authoritySlice, discriminatorValues);
        if (cnSlices.isEmpty() && authoritySlice.current().getSlicing().getRules() != SlicingRules.CLOSED) {
          // if it's closed, then we just don't have any. But if it's not closed, we need the slice
          // because we don't know what constraints the authoritySlice is going to make. It's possible it won't
          // make any - it just exists and does nothing but then why does it exist?
          if (hasAnyConstraints(authoritySlice)) {
            messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath,
              context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_NO_SLICE, slicePath, discriminatorsToString(discriminators),
                valuesToString(discriminatorValues)), IssueSeverity.ERROR));
          }
        }
        for (DefinitionNavigator claimeeSlice : cnSlices) {
          slicePath = claimeePath +":"+claimeeSlice.current().getSliceName();
          if (!processed.contains(claimeeSlice)) {
            // it's weird if it does - is that a problem?
            processed.add(claimeeSlice);
          }
          checkCompliesWith(messages, slicePath, claimeeSlice, authoritySlice, false);
        }
      }
      for (DefinitionNavigator cnSlice : claimeeChild.slices()) {
        if (!processed.contains(cnSlice)) {
          if (authorityChild.current().getSlicing().getRules() != SlicingRules.OPEN) {
            messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath,
                context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_EXTRA_SLICE, claimeePath, cnSlice.current().getSliceName()), IssueSeverity.ERROR));
          }
          String slicePath = claimeePath +":"+cnSlice.current().getSliceName();
          checkCompliesWith(messages, slicePath, cnSlice, authorityChild, true);
        }
      }
    }
  }

  /**
   * Return true if definitionNavigator has any constraints.
   *
   * @param authoritySlice the definitionNavigator to check
   *
   * @implNote for now, we just expect that it does, and return true. There's some weird condition where
   * the slice might exist for no reason - that would actually be ok. but determining that this
   * is the case is not simple, and since it's a weird corner case, why spend the effort?
   */
  private boolean hasAnyConstraints(DefinitionNavigator authoritySlice) {
    return true;
  }

  private Object discriminatorsToString(List<ElementDefinitionSlicingDiscriminatorComponent> discriminators) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder("|"); 
    for (ElementDefinitionSlicingDiscriminatorComponent dt : discriminators) {
      b.append(dt.getType().toCode()+":"+dt.getPath());
    }
    return b.toString();
  }

  private String valuesToString(List<DiscriminatorData> diffValues) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder("|"); 
    for (DiscriminatorData dt : diffValues) {
      if (dt != null) {
        b.append(dt.describe());
      }
    }
    return b.toString();
  }

  private List<DefinitionNavigator> findMatchingSlices(List<ValidationMessage> messages, String claimeePath, String slicePath, List<DefinitionNavigator> slices, List<ElementDefinitionSlicingDiscriminatorComponent> discriminators, DefinitionNavigator anSlice, List<DiscriminatorData> discriminatorValues) {
    List<DefinitionNavigator> list = new ArrayList<DefinitionNavigator>();
    for (ElementDefinitionSlicingDiscriminatorComponent ad : discriminators) {
      // first, determine the values for each of the discriminators in the authority slice
      discriminatorValues.add(getDisciminatorValue(messages, claimeePath, slicePath, anSlice, ad));
    }
    for (DefinitionNavigator slice : slices) {
      List<DiscriminatorData> values = new ArrayList<>();
      for (ElementDefinitionSlicingDiscriminatorComponent ad : discriminators) {
        // first, determine the values for each of the discriminators in the authority slice
        values.add(getDisciminatorValue(messages, claimeePath, slicePath, slice, ad));
      }
      boolean ok = true;
      for (int i = 0; i < discriminators.size(); i++) {
        if (!isMatch(discriminators.get(i), discriminatorValues.get(i), values.get(i))) {
          ok = false;
          break;
        }
      }
      if (ok) {
        list.add(slice);
      }
    }
    return list;
  }

  private boolean isMatch(ElementDefinitionSlicingDiscriminatorComponent discriminator, DiscriminatorData dt1, DiscriminatorData dt2) {
    if (dt1 == null) {
      return dt2 == null;
    } else if (dt2 == null) {
      return false;
    } else {
      switch (discriminator.getType()) {
      case EXISTS: return false;
      case NULL: return false;
      case POSITION: return false;
      case PROFILE: 
        StructureDefinition sd1 = context.fetchResource(StructureDefinition.class, dt1.value.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(dt1.value));
        StructureDefinition sd2 = context.fetchResource(StructureDefinition.class, dt2.value.primitiveValue(), ExtensionUtilities.getVersionResolutionRules(dt2.value));
        if (sd1 == null || sd2 == null) {
          return false;
        }
        for (Extension ex : sd2.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_COMPLIES_WITH_PROFILE)) {
          String url = ex.getValue().primitiveValue();
          if (url != null) {
            StructureDefinition sde = sd1;
            while (sde != null) {
              if (url.equals(sde.getUrl()) || url.equals(sde.getVersionedUrl())) {
                return true;
              }
              sde = context.fetchResource(StructureDefinition.class, sde.getBaseDefinition(), ExtensionUtilities.getVersionResolutionRules(sde.getBaseDefinitionElement()));
            }
          }
        }
        for (Extension ex : sd2.getExtensionsByUrl(ExtensionDefinitions.EXT_SD_IMPOSE_PROFILE)) {
          String url = ex.getValue().primitiveValue();
          if (url != null) {
            StructureDefinition sde = sd1;
            while (sde != null) {
              if (url.equals(sde.getUrl()) || url.equals(sde.getVersionedUrl())) {
                return true;
              }
              sde = context.fetchResource(StructureDefinition.class, sde.getBaseDefinition(),  ExtensionUtilities.getVersionResolutionRules(sde.getBaseDefinitionElement()));
            }
          }
        }
        StructureDefinition sde = sd1;
        while (sde != null) {
          if (sd2.getVersionedUrl().equals(sde.getVersionedUrl())) {
            return true;
          }
          sde = context.fetchResource(StructureDefinition.class, sde.getBaseDefinition(),  ExtensionUtilities.getVersionResolutionRules(sde.getBaseDefinitionElement()));
        }
        return false;
      case TYPE: return dt1.value.primitiveValue().equals(dt2.value.primitiveValue());
      case PATTERN:
        if (dt1.value != null && dt2.value != null) {
          return dt1.value.equalsDeep(dt2.value); // todo: revise this?
        } else if (dt1.vs != null && dt2.vs != null) {
          return ValueSetUtilities.expansionsOverlap(dt1.vs, dt2.vs);
        } else {
          return false;
        }
      case VALUE:
        if (dt1.value != null && dt2.value != null) {
          return dt1.value.equalsDeep(dt2.value);
        } else if (dt1.vs != null && dt2.vs != null) {
          return ValueSetUtilities.expansionsOverlap(dt1.vs, dt2.vs);
        } else {
          return false;
        }
      default:
        return false;
      
      }
    }
  }

  private DiscriminatorData getDisciminatorValue(List<ValidationMessage> messages, String claimeePath, String slicePath, DefinitionNavigator authoritySlice, ElementDefinitionSlicingDiscriminatorComponent authorityDiscriminator) {
    switch (authorityDiscriminator.getType()) {
    case EXISTS: return new DiscriminatorData(getExistsDiscriminatorValue(authoritySlice, authorityDiscriminator.getPath()));
    case NULL:throw new FHIRException("Discriminator type 'Null' Not supported yet");
    case POSITION:throw new FHIRException("Discriminator type 'Position' Not supported yet");
    case PROFILE: return new DiscriminatorData(getProfileDiscriminatorValue(authoritySlice, authorityDiscriminator.getPath()));
    case TYPE: return new DiscriminatorData(getTypeDiscriminatorValue(authoritySlice, authorityDiscriminator.getPath()));
    case PATTERN:
    case VALUE: return getValueDiscriminatorValue(messages, claimeePath, slicePath, authoritySlice, authorityDiscriminator.getPath());
    default:
      throw new FHIRException("Not supported yet");    
    }
  }

  private DataType getProfileDiscriminatorValue(DefinitionNavigator authoritySlice, String authorityPath) {
    DefinitionNavigator pathDN = getByPath(authoritySlice, authorityPath);
    if (pathDN == null) {
      return null;
    }
    ElementDefinition ed = pathDN.current();
    if (!ed.hasType() || !ed.getTypeFirstRep().hasProfile()) {
      return null;
    } else {
      return new CanonicalType(ed.getTypeFirstRep().getProfileList().get(0).asStringValue());
    }
  }

  private DataType getExistsDiscriminatorValue(DefinitionNavigator authoritySlice, String authorityPath) {
    DefinitionNavigator pathDN = getByPath(authoritySlice, authorityPath);
    if (pathDN == null) {
      return null;
    }
    ElementDefinition ed = pathDN.current();
    DataType dt = new BooleanType("1".equals(ed.getMax()));
    return dt;
  }

  private DataType getTypeDiscriminatorValue(DefinitionNavigator authoritySlice, String authorityPath) {
    DefinitionNavigator pathDN = getByPath(authoritySlice, authorityPath);
    if (pathDN == null) {
      return null;
    }
    ElementDefinition ed = pathDN.current();
    DataType dt = new StringType(ed.typeSummary());
    return dt;
  }
  
  private DiscriminatorData getValueDiscriminatorValue(List<ValidationMessage> messages, String claimeePath, String slicePath, DefinitionNavigator authoritySlice, String authorityPath) {
    DefinitionNavigator pathDN = getByPath(authoritySlice, authorityPath);
    if (pathDN == null) {
      return null;
    }
    ElementDefinition ed = pathDN.current();
    DataType dt = ed.hasFixed() ? ed.getFixed() : ed.getPattern();
    if (dt != null) {
      return new DiscriminatorData(dt);
    }
    if (dt == null && ed.hasBinding() && ed.getBinding().getStrength() == BindingStrength.REQUIRED) {
      ValueSetExpansionOutcome exp = context.expandVS(new ExpansionOptions().withHierarchical(false), ed.getBinding().getValueSet());
      if (exp.isOk()) {
        return new DiscriminatorData(exp.getValueset());
      } else {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, slicePath,
          context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_NO_EXPAND, ed.getBinding().getValueSet(), exp.getError()), IssueSeverity.WARNING));
        return null;
      }
    }
    messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath,
       context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_NO_VALUE, slicePath), IssueSeverity.ERROR));
    return null;
  }

  private DefinitionNavigator getByPath(DefinitionNavigator focus, String claimeePath) {
    String segment = claimeePath.contains(".") ? claimeePath.substring(0, claimeePath.indexOf(".")) : claimeePath;
    if ("$this".equals(segment)) {
      return focus;
    }
    DefinitionNavigator p = focus.childByName(segment);
    if (p != null && claimeePath.contains(".")) {
      return getByPath(p, claimeePath.substring(claimeePath.indexOf(".")+1)); 
    } else {
      // we might need to look at the profile pointed to from the type

      return p;
    }
  }

  private boolean slicingCompliesWith(List<ValidationMessage> messages, String claimeePath, ElementDefinition authority, ElementDefinition claimee, List<ElementDefinitionSlicingDiscriminatorComponent> discriminators) {
    // the child must be sliced the same as the authority
    if (!(authority.getSlicing().getRules() == SlicingRules.OPEN || claimee.getSlicing().getRules() == authority.getSlicing().getRules())) {
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_RULES, claimeePath, authority.getSlicing().getRules().toCode(), claimee.getSlicing().getRules().toCode()), IssueSeverity.ERROR));
      return false;
    } else if (authority.getSlicing().getOrdered() && !claimee.getSlicing().getOrdered()) {
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_ORDER, claimeePath), IssueSeverity.ERROR));      
      return false;
    } else {
      // every discriminator that the authority has, the child has to have. The order of discriminators doesn't matter
      for (ElementDefinitionSlicingDiscriminatorComponent ad : authority.getSlicing().getDiscriminatorList()) {
        discriminators.add(ad);
        ElementDefinitionSlicingDiscriminatorComponent cd = null;
        for (ElementDefinitionSlicingDiscriminatorComponent t : claimee.getSlicing().getDiscriminatorList()) {
          if (t.getType() == ad.getType() && t.getPath().equals(ad.getPath())) {
            cd = t;
          }
        }
        if (cd == null) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_SLICING_DISCRIMINATOR, claimeePath, ad.getType(), ad.getPath()), IssueSeverity.ERROR));
          return false;
        }
      }
      return true;
    }
  }

  /** whether the class of the value (or one it extends) has a toString() of its own, rather than the one Object has */
  private static boolean hasOwnToString(org.hl7.fhir.model.Base value) {
    try {
      return value.getClass().getMethod("toString").getDeclaringClass() != Object.class;
    } catch (NoSuchMethodException e) {
      return false; // every class has one
    }
  }

  /**
   * a compact rendering of a fixed value, pattern or other value for messages: the primitive value, or the properties that have values
   */
  private static String describeValue(org.hl7.fhir.model.Base value) {
    if (value == null) {
      return "null";
    }
    if (value.isPrimitive()) {
      return value.hasPrimitiveValue() ? value.primitiveValue() : "";
    }
    // the types that describe themselves (CodeableConcept, Coding, Quantity...) keep their own form. The others have
    // the toString() of Object, which says nothing
    if (hasOwnToString(value)) {
      String s = value.toString();
      if (s != null) {
        return s;
      }
    }
    StringBuilder b = new StringBuilder();
    for (Property p : value.getChildren()) {
      if (p.hasValues()) {
        b.append(b.length() == 0 ? "" : ", ").append(p.getName()).append(": ");
        if (p.getValues().size() == 1) {
          b.append(describeValue(p.getValues().get(0)));
        } else {
          b.append("[");
          for (int i = 0; i < p.getValues().size(); i++) {
            b.append(i == 0 ? "" : ", ").append(describeValue(p.getValues().get(i)));
          }
          b.append("]");
        }
      }
    }
    return "{" + b.toString() + "}";
  }

  private boolean checkElementComplies(List<ValidationMessage> messages, String claimeePath, ElementDefinition claimee, ElementDefinition authority, StructureDefinition claimeeProfile, StructureDefinition authorityProfile, boolean inSlice) throws IOException {
    boolean doInner = true;
    if (!inSlice) {
      if (authority.getMin() > claimee.getMin()) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "min", authority.getMin(), claimee.getMin(), claimee.getId()), IssueSeverity.ERROR));
      }
    }
    if (authority.getMaxAsInt() < claimee.getMaxAsInt()) {
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "max", authority.getMax(), claimee.getMax(), claimee.getId()), IssueSeverity.ERROR));
    }
    if (authority.hasFixed()) {
      if (!claimee.hasFixed()) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "fixed", describeValue(authority.getFixed()), null,claimee.getId()), IssueSeverity.ERROR));
      } else if (!compliesWith(authority.getFixed(), claimee.getFixed())) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "fixed", describeValue(authority.getFixed()), describeValue(claimee.getFixed()),claimee.getId()), IssueSeverity.ERROR));
      }
    } else if (authority.hasPattern()) {
      if (!claimee.hasFixed() && !claimee.hasPattern()) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "pattern", describeValue(authority.getPattern()), null,claimee.getId()), IssueSeverity.ERROR));
      } else if (claimee.hasFixed()) {
        if (!compliesWith(authority.getPattern(), claimee.getFixed())) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "pattern", describeValue(authority.getPattern()), describeValue(claimee.getFixed()),claimee.getId()), IssueSeverity.ERROR));
        }
      } else { // if (claimee.hasPattern())
        if (!compliesWith(authority.getPattern(), claimee.getPattern())) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "pattern", describeValue(authority.getPattern()), describeValue(claimee.getPattern()),claimee.getId()), IssueSeverity.ERROR));
        }
      }
    }
    if (!"Resource.id".equals(claimee.getBase().getPath())) { // tricky... there's definitional problems with Resource.id for legacy reasons, but whatever issues there are aren't due to anything the profile did
      for (TypeRefComponent tr : claimee.getTypeList()) {
        if (!hasType(tr, authority.getTypeList())) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_BAD_TYPE, tr.getWorkingCode()), IssueSeverity.ERROR));        
        }
        doInner = false;
      }
    }
    if (authority.hasMinValue()) {
      if (notGreaterThan(authority.getMinValue(), claimee.getMinValue())) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "minValue", describeValue(authority.getMinValue()), describeValue(claimee.getMinValue()),claimee.getId()), IssueSeverity.ERROR));
      }
    }
    if (authority.hasMaxValue()) {
      if (notLessThan(authority.getMaxValue(), claimee.getMaxValue())) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "maxValue", describeValue(authority.getMaxValue()), describeValue(claimee.getMaxValue()),claimee.getId()), IssueSeverity.ERROR));
      }
    }
    if (authority.hasMaxLength()) {
      if (authority.getMaxLength() < claimee.getMaxLength()) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "maxLength", Integer.toString(authority.getMaxLength()), Integer.toString(claimee.getMaxLength()),claimee.getId()), IssueSeverity.ERROR));
      }
    }
    if (authority.hasMustHaveValue()) {
      if (authority.getMustHaveValue() && !claimee.getMustHaveValue()) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "mustHaveValue", authority.getMustHaveValue(), claimee.getMustHaveValue(), claimee.getId()), IssueSeverity.ERROR));
      }
    }
    if (authority.hasValueAlternatives()) {
      for (CanonicalType ct : claimee.getValueAlternativesList()) {
        if (!hasCanonical(ct, authority.getValueAlternativesList())) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_BAD_ELEMENT, "valueAlternatives", ct.toString()), IssueSeverity.ERROR));
        }
      }
    }
    for (ElementDefinitionConstraintComponent cc : authority.getConstraintList()) {
      if (cc.getSeverity() == ConstraintSeverity.ERROR) {
        if (!hasConstraint(cc, claimee.getConstraintList())) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_MISSING_ELEMENT, "constraint", cc.getExpression()), IssueSeverity.ERROR));
        }        
      }
    }

    if (authority.hasBinding() && authority.getBinding().hasValueSet() && (authority.getBinding().getStrength() == BindingStrength.REQUIRED || authority.getBinding().getStrength() == BindingStrength.EXTENSIBLE)) {
      if (!claimee.hasBinding()) {
        if (isBindableType(claimee)) {
          messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "binding", authority.getBinding().getValueSet(), "null", claimee.getId()), IssueSeverity.ERROR));
        }
      } else if (claimee.getBinding().getStrength() != BindingStrength.REQUIRED && claimee.getBinding().getStrength() != BindingStrength.EXTENSIBLE) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "binding.strength", authority.getBinding().getStrength(), claimee.getBinding().getStrength(), claimee.getId()), IssueSeverity.ERROR));
      } else if (claimee.getBinding().getStrength() == BindingStrength.EXTENSIBLE && authority.getBinding().getStrength() == BindingStrength.REQUIRED) {
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NOT_VALID, "binding.strength", authority.getBinding().getStrength(), claimee.getBinding().getStrength(), claimee.getId()), IssueSeverity.ERROR));
      } else if (!claimee.getBinding().getValueSet().equals(authority.getBinding().getValueSet())) {
        ValueSet cVS = context.fetchResource(ValueSet.class, claimee.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(claimee.getBinding().getValueSetElement()), null, claimeeProfile);
        ValueSet aVS = context.fetchResource(ValueSet.class, authority.getBinding().getValueSet(), ExtensionUtilities.getVersionResolutionRules(authority.getBinding().getValueSetElement()), null, authorityProfile);
        if (aVS == null || cVS == null) {
          if (aVS == null) {
            messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NO_VS, authority.getBinding().getValueSet()), IssueSeverity.WARNING));
          } else {
            messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NO_VS, claimee.getBinding().getValueSet()), IssueSeverity.WARNING));
          }
        } else {
          if (sameValueSets(cVS, aVS)) {
            // no message
          } else {
            ITerminologyClientManager terminologyClientManager = context.getTerminologyClientManager();
            ITerminologyClientN client = terminologyClientManager != null ? terminologyClientManager.getMasterClient() : null;
            if (client != null && TerminologyUtilities.supportsOperation(client.getCapabilitiesStatement(), "ValueSet", "$compare")) {
              Parameters params = client.getValueSetRelationship(cVS, aVS);
              throw new Error("not done yet");
            } else {
              ValueSetExpansionOutcome cExp = context.expandVS(cVS, true, false);
              ValueSetExpansionOutcome aExp = context.expandVS(aVS, true, false);
              if (!cExp.isOk() || !aExp.isOk()) {
                if (!aExp.isOk()) {
                  messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NO_VS_EXP, aVS.getVersionedUrl(), aExp.getError()), IssueSeverity.WARNING));
                }
                if (!cExp.isOk()) {
                  messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NO_VS_EXP, cVS.getVersionedUrl(), cExp.getError()), IssueSeverity.WARNING));
                }
              } else {
                Set<String> wrong = ValueSetUtilities.checkExpansionSubset(aExp.getValueset(), cExp.getValueset());
                if (!wrong.isEmpty()) {
                  messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.BUSINESSRULE, claimeePath, context.formatMessage(I18nConstants.PROFILE_COMPLIES_WITH_NO_VS_NO, cVS.getVersionedUrl(), aVS.getVersionedUrl(),
                    CommaSeparatedStringBuilder.joinToLimit(", ", 5, "etc", wrong)), claimee.getBinding().getStrength() == BindingStrength.REQUIRED ? IssueSeverity.ERROR : IssueSeverity.WARNING));
                }
              }
            }
          }
        }
      }
    }
    return doInner;
  }

  private boolean sameValueSets(ValueSet claimeeVS, ValueSet authorityVS) {
    return claimeeVS.getVersionedUrl() != null && claimeeVS.getVersionedUrl().equals(authorityVS.getVersionedUrl());
  }

  private boolean isBindableType(ElementDefinition c) {
    for (TypeRefComponent t : c.getTypeList()) {
      if (isBindableType(t.getWorkingCode())) {
        return true;
      }
    }
    return false;
  }

  private boolean isBindableType(String type) {
    if (Utilities.existsInList(type, "CodeableConcept", "Coding", "code", "CodeableReference", "string", "uri", "Quantity")) {
      return true;
    }
    StructureDefinition sd = context.fetchTypeDefinition(type);
    if (sd == null) {
      return false;
    }
    for (Extension ex : sd.getExtensionsByUrl(ExtensionDefinitions.EXT_TYPE_CHARACTERISTICS)) {
      if ("can-bind".equals(ex.getValue().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  private boolean typesIdentical(ElementDefinition c, ElementDefinition a) {
    if (c.getTypeList().size() != a.getTypeList().size()) {
      return false;
    }
    for (TypeRefComponent ct : c.getTypeList()) {
      TypeRefComponent at = getType(a.getTypeList(), ct.getCode());
      if (at == null || !at.equalsDeep(ct)) {
        return false;
      }
    }
    return true;
  }

  private TypeRefComponent getType(List<TypeRefComponent> types, String code) {
    for (TypeRefComponent t : types) {
      if (code.equals(t.getCode())) {
        return t;
      }
    }
    return null;
  }

  private boolean hasConstraint(ElementDefinitionConstraintComponent cc, List<ElementDefinitionConstraintComponent> list) {
    for (ElementDefinitionConstraintComponent  t : list) {
      if (t.getSeverity() == ConstraintSeverity.ERROR && t.getExpression().equals(cc.getExpression())) {
        return true;
      }
    }
    return false;
  }

  private boolean hasCanonical(CanonicalType ct, List<CanonicalType> list) {
    for (CanonicalType t : list) {
      if (t.hasValue() && t.getValue().equals(ct.getValue())) {
        return true;
      }
    }
    return false;
  }

  private boolean notLessThan(DataType v1, DataType v2) {
    if (v2 == null) {
      return true;
    }
    if (!v1.fhirType().equals(v2.fhirType())) {
      return true;
    }
    switch (v1.fhirType()) {
    case "date" :
    case "dateTime":
    case "instant":
      return !((DateTimeType) v1).before((DateTimeType) v2);
    case "time":
      return v1.primitiveValue().compareTo(v2.primitiveValue()) >= 0;
    case "decimal":
      return ((DecimalType) v1).compareTo((DecimalType) v2) >= 0;
    case "integer":
    case "integer64":
    case "positiveInt":
    case "unsignedInt":
      int i1 = Integer.parseInt(v1.toString());
      int i2 = Integer.parseInt(v2.toString());
      return i1 >= i2; 
    case "Quantity":
      Quantity q1 = (Quantity) v1;
      Quantity q2 = (Quantity) v2;
      
    default: 
      return true;
    }
  }

  private boolean notGreaterThan(DataType minValue, DataType minValue2) {
    // TODO Auto-generated method stub
    return false;
  }

  private boolean hasType(TypeRefComponent tr, List<TypeRefComponent> types) {
    for (TypeRefComponent t : types) {
      if (t.getWorkingCode().equals(tr.getWorkingCode())) {
        boolean ok = t.getVersioning() == tr.getVersioning();
        // we don't care about profile - that's the whole point, we just go ehad and check that
//        for (CanonicalType ct : tr.getProfile()) {
//          if (!t.hasProfile(ct.asStringValue())) {
//            ok = false;
//          }
//        }
        // todo: we have to check that the targets are compatible
//        for (CanonicalType ct : tr.getTargetProfile()) {
//          if (!t.hasTargetProfile(ct.asStringValue())) {
//            ok = false;
//          }
//        }
        if (ok) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean compliesWith(DataType authority, DataType test) {
    if (!authority.fhirType().equals(test.fhirType())) {
      return false;
    }
    if (authority.isPrimitive()) {
      if (!authority.primitiveValue().equals(test.primitiveValue())) {
        return false;
      }
    } 
    for (Property p : authority.getChildren()) {
      if (p.hasValues()) {
        Property pt = test.getNamedProperty(p.getName(), true);
        if (p.getValues().size() > pt.getValues().size()) {
          return false;
        } else {
          for (int i = 0; i < pt.getValues().size(); i++) {
            DataType v = (DataType) p.getValues().get(i);
            DataType vt = (DataType) pt.getValues().get(i);
            if (!compliesWith(v, vt)) {
              return false;
            }
          }
        }
      }      
    }
    return true;
  }

  private static class DiscriminatorData {
    private ValueSet vs;
    private DataType value;

    public DiscriminatorData(DataType value) {
      this.value = value;
    }

    public DiscriminatorData(ValueSet vs) {
      this.vs = vs;
    }

    public String describe() {
      if (value != null) {
        return describeValue(value);
      } else {
        return vs.present();
      }
    }
  }
}
