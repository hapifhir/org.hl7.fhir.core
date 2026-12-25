package org.hl7.fhir.services.conformance.profile;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Element;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.ElementDefinitionMappingComponent;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionMappingComponent;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.utilities.*;

import java.util.*;


public class MappingAssistant {


  public enum MappingMergeModeOption {
    DUPLICATE, // if there's more than one mapping for the same URI, just keep them all
    IGNORE, // if there's more than one, keep the first 
    OVERWRITE, // if there's more than one, keep the last 
    APPEND, // if there's more than one, append them with ';' 
  }
  
  private MappingMergeModeOption mappingMergeMode = MappingMergeModeOption.APPEND;
  private StructureDefinition base;
  private StructureDefinition derived;
  
  private List<StructureDefinitionMappingComponent> masterList= new ArrayList<StructureDefinition.StructureDefinitionMappingComponent>();
  private Map<String, String> renames = new HashMap<>();
  private String version;
  private List<String> suppressedMappings= new ArrayList<>();
  
  public MappingAssistant(MappingMergeModeOption mappingMergeMode, StructureDefinition base, StructureDefinition derived, String version, List<String> suppressedMappings) {
    this.mappingMergeMode = mappingMergeMode;
    this.base = base;
    this.derived = derived;
    this.version = version;
    if (suppressedMappings != null) {
      this.suppressedMappings = suppressedMappings;
    }
    
    // figure out where we're going to be: 
    // mappings declared in derived get priority; we do not change them either 
    for (StructureDefinitionMappingComponent m : derived.getMappingList()) {
      masterList.add(m);
      if (!isSuppressed(m)) {
        m.setUserData(UserDataNames.mappings_inherited, true);
      }
    }
    
    // now, look at the base profile. If mappings in there match one in the derived, then we use that, otherwise, we add it to the list 
    for (StructureDefinitionMappingComponent m : base.getMappingList()) {
      if (notExcluded(m)) {
        StructureDefinitionMappingComponent md = findMatchInDerived(m);
        if (md == null) {
          if (nameExists(m.getIdentity())) {
            int i = 1;
            String n = m.getIdentity() + i;
            while (nameExists(n)) {
              i++;
              n = m.getIdentity() + i;
            }
            renames.put(m.getIdentity(), n);
            masterList.add(m.copy(Base.COPY_DATA).setIdentity(n));
          } else {
            masterList.add(m.copy(Base.COPY_DATA));
          }
        } else {
          if (!md.hasName() && m.hasName()) {
            md.setName(m.getName());
          }
          if (!md.hasUri() && m.hasUri()) {
            md.setUri(m.getUri());
          }
          if (!md.hasComment() && m.hasComment()) {
            md.setComment(m.getComment());
          }
          if (m.hasIdentity() && !m.getIdentity().equals(md.getIdentity())) {
            renames.put(m.getIdentity(), md.getIdentity());
          }
        }
      }
    }
  }

  private boolean notExcluded(StructureDefinitionMappingComponent m) {
    if (!m.hasUri()) {
      return true;
    }
    return !Utilities.existsInList(m.getUri(), suppressedMappings);
  }

  
  private boolean nameExists(String n) {
    for (StructureDefinitionMappingComponent md : masterList) {
      if (n != null && n.equals(md.getIdentity())) {
        return true;
      }      
    }
    return false;
  }

  private StructureDefinitionMappingComponent findMatchInDerived(StructureDefinitionMappingComponent m) {
    for (StructureDefinitionMappingComponent md : derived.getMappingList()) {
      // if the URIs match, they match, irregardless of anything else
      if (md.hasUri() && m.hasUri() && md.getUri().equals(m.getUri())) {
        return md;
      }
      // if the codes match
      if (md.hasIdentity() && m.hasIdentity() && md.getIdentity().equals(m.getIdentity())) {
        // the names have to match if present
        if (!md.hasName() || !m.hasName() || md.getName().equals(m.getName())) {
          return md;
        }
      }
      
    }
    return null;
  }

  public void update() {

    Set<StructureDefinitionMappingComponent> usedList= new HashSet<StructureDefinition.StructureDefinitionMappingComponent>();
    for (ElementDefinition ed : derived.getSnapshot().getElementList()) {
      for (ElementDefinitionMappingComponent m : ed.getMappingList()) {
        StructureDefinitionMappingComponent def = findDefinition(m.getIdentity());
        // Check the declaration we have already resolved, not the element's own
        // identity: a renamed identity is never in the base profile's declarations,
        // so looking it up there dropped the renamed mapping from the output.
        if (def != null && notExcluded(def)) {
          usedList.add(def);
        } else {
          // not sure what to do?
        }
      }
    }
    
    derived.getMappingList().clear();
    for (StructureDefinitionMappingComponent t : masterList) {
      if (usedList.contains(t) || t.hasUserData(UserDataNames.mappings_inherited)) {
        derived.getMappingList().add(t);
      }
    }
  }


  /**
   * base is the differential's element and derived is the element inherited from the base profile (the caller
   * reverses them - see ProfileUtilities.updateFromDefinition).
   * <p>
   * A differential mapping that carries the elementdefinition-suppress extension is not added to the snapshot,
   * and it removes the inherited mapping it matches: the same identity and map. If the inherited map is a list
   * that was appended to (see compareMaps), just that entry is removed from the list (#2669)
   */
  public void merge(ElementDefinition base, ElementDefinition derived) {
    List<ElementDefinitionMappingComponent> suppressed = new ArrayList<>();
    for (ElementDefinitionMappingComponent m : base.getMappingList()) {
      if (isSuppressed(m)) {
        suppressed.add(m);
      }
    }
    List<ElementDefinitionMappingComponent> list = new ArrayList<>();
    addMappings(list, base.getMappingList(), renames);
    if (derived.hasMapping()) {
      addMappings(list, suppressed.isEmpty() ? derived.getMappingList() : removeSuppressed(derived.getMappingList(), suppressed), null);
    }
    derived.setMappingList(list);
    
    // trim anything
    for (ElementDefinitionMappingComponent m : base.getMappingList()) {
      if (m.hasMap() && !m.isFrozen() && !m.getMap().equals(m.getMap().trim())) {
        m.setMap(m.getMap().trim());
      }
    }

  }

  private List<ElementDefinitionMappingComponent> removeSuppressed(List<ElementDefinitionMappingComponent> inherited, List<ElementDefinitionMappingComponent> suppressed) {
    List<ElementDefinitionMappingComponent> res = new ArrayList<>();
    for (ElementDefinitionMappingComponent m : inherited) {
      ElementDefinitionMappingComponent r = m;
      for (ElementDefinitionMappingComponent s : suppressed) {
        // s names a mapping the derived profile declares. r is the base's - compare it as the derived profile knows
        // it: renamed (to the derived profile's identity for the same mapping, or away from an identity the derived
        // profile uses for a different one), and only by its own identity if it isn't renamed
        if (r != null && s.hasMap() && r.hasMap() && java.util.Objects.equals(s.getIdentity(), renames.getOrDefault(r.getIdentity(), r.getIdentity()))) {
          String sm = s.getMap().trim();
          if (sm.equals(r.getMap().trim())) {
            r = null;
          } else {
            List<String> parts = CSVReader.splitString(r.getMap());
            if (parts.size() > 1 && parts.contains(sm)) {
              CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(",");
              for (String p : parts) {
                if (!p.equals(sm)) {
                  b.append(p);
                }
              }
              r = r.copy(Base.COPY_DATA);
              r.setMap(b.toString());
            }
          }
        }
      }
      if (r != null) {
        res.add(r);
      }
    }
    return res;
  }

  private void addMappings(List<ElementDefinitionMappingComponent> destination, List<ElementDefinitionMappingComponent> source, Map<String, String> renames2) {
    for (ElementDefinitionMappingComponent s : source) {
      if (!isSuppressed(s)) {
        String name = s.getIdentity();
        if (!isSuppressed(name)) {
          if (renames2 != null && renames2.containsKey(name)) {
            name = renames2.get(name);
          }

          boolean found = false;
          for (ElementDefinitionMappingComponent d : destination) {
            if (compareMaps(name, s, d)) {
              found = true;
              d.setUserData(UserDataNames.SNAPSHOT_DERIVATION_EQUALS, true);
              break;
            }
          }
          if (!found) {
            // The mapping can belong to the definition that is being derived from (an inherited element shares what
            // it wasn't given a copy of), which is shared, and frozen if the context is sealed: then it's a copy that
            // goes into the snapshot
            ElementDefinitionMappingComponent m = s.isFrozen() ? s.copy(Base.COPY_DATA) : s;
            if (!java.util.Objects.equals(name, m.getIdentity())) {
              m.setIdentity(name);
            }
            destination.add(m);
          }
        }
      }
    }
  }

  private boolean isSuppressed(String name) {
    StructureDefinitionMappingComponent m = findDefinition(name);
    return m != null && isSuppressed(m);
  }

  private boolean isSuppressed(Element s) {
    return ExtensionUtilities.readBoolExtension(s, ExtensionDefinitions.EXT_ED_SUPPRESS);
  }

  private StructureDefinitionMappingComponent findDefinition(String name) {
    for (StructureDefinitionMappingComponent t : masterList) {
      if (name != null && name.equals(t.getIdentity())) { // identity is required, but may be missing in invalid content
        return t;
      }
    }
    return null;
  }

  private boolean compareMaps(String name, ElementDefinitionMappingComponent s, ElementDefinitionMappingComponent d) {
    
    if (java.util.Objects.equals(d.getIdentity(), name) && java.util.Objects.equals(d.getMap(), s.getMap())) {
      return true;
    }
    if (VersionUtilities.isR5Plus(version)) {
      if (java.util.Objects.equals(d.getIdentity(), name)) {
        switch (mappingMergeMode) {
        case APPEND:
          if (!Utilities.splitStrings(d.getMap(), "\\,").contains(s.getMap())) {
            d.setMap(mergeMaps(d.getMap(), s.getMap()));
          }
          return true;
        case DUPLICATE:
          return false;
        case IGNORE:
          d.setMap(s.getMap());
          return true;
        case OVERWRITE:
          return true;
        default:
          return false;
        }
      } else {
        return false;
      }
    } else {
      return false;
    }
  }

  private String mergeMaps(String map, String map2) {
    List<String> csv1 = CSVReader.splitString(map);
    List<String> csv2 = CSVReader.splitString(map2);
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(",");
    for (String s : csv1) {
      b.append(s);
    }
    for (String s : csv2) {
      if (!csv1.contains(s)) {
        b.append(s);
      }
    }
    return b.toString();
  }

}
