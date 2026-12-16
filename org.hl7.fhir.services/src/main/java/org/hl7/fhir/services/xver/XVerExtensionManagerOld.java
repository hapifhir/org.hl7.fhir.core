package org.hl7.fhir.services.xver;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.exceptions.FHIRException;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Property;
import org.hl7.fhir.model.core.BackboneType;
import org.hl7.fhir.model.core.ResourceFactory;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.npm.PackageHacker;

import java.io.IOException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;


public class XVerExtensionManagerOld extends XVerExtensionManager {

  private Map<String, JsonObject> lists = new HashMap<>();

  public XVerExtensionManagerOld(IWorkerContext context) {
    super(context);
  }

  private JsonObject paths(String version, String element) {
    if (lists.containsKey(version)) {
      return lists.get(version);
    }
    String file = "xver-paths-" + version + ".json";
    if (context.hasBinaryKey(file)) {
      try {
        JsonObject paths = JsonParser.parseObject(context.getBinaryForKey(file));
        lists.put(version, paths);
        return paths;
      } catch (IOException e) {
        throw new FHIRException(file, e);
      }
    }
    // Older packages predate the R6 path index. Resolve only real elements of the
    // generated model and feed their metadata into the usual definition builder.
    return "6.0".equals(version) ? modelPaths(element) : null;
  }

  private JsonObject modelPaths(String element) {
    JsonObject paths = new JsonObject();
    String[] parts = element.split("\\.", -1);
    if (parts.length < 2) {
      return paths;
    }
    Base parent;
    try {
      parent = ResourceFactory.createResourceOrType(parts[0]);
    } catch (FHIRException unknownType) {
      return paths;
    }
    for (int i = 1; i < parts.length; i++) {
      Property property = parent.getChildByName(parts[i]);
      if (property == null || Utilities.existsInList(parts[i], "id", "extension", "modifierExtension")) {
        return paths;
      }
      if (i == parts.length - 1) {
        indexProperty(paths, element, parent, property, true);
      } else {
        String type = property.getTypeCode();
        if (type.isEmpty() || type.startsWith("@")) {
          parent = parent.makeProperty(property.getName());
        } else {
          // Some converters carry children of a named backbone type (e.g. DosageDetails).
          try {
            parent = ResourceFactory.createResourceOrType(type);
          } catch (FHIRException unknownType) {
            return paths;
          }
          if (!(parent instanceof BackboneType)) {
            return paths;
          }
        }
      }
    }
    return paths;
  }

  private void indexProperty(JsonObject paths, String path, Base parent, Property property, boolean root) {
    JsonObject entry = new JsonObject();
    paths.add(path, entry);
    String type = property.getTypeCode();
    if (type.startsWith("@") && !root) {
      // Do not recursively expand content references such as ValueSet.compose.include.filter.filter.
      entry.add("ref", type.substring(1));
    } else if (type.isEmpty() || type.startsWith("@")) {
      Base component = parent.makeProperty(property.getName());
      for (Property child : component.getChildren()) {
        if (!Utilities.existsInList(child.getName(), "id", "extension", "modifierExtension")) {
          entry.forceArray("elements").add(child.getName());
          indexProperty(paths, path + "." + child.getName(), component, child, false);
        }
      }
    } else {
      // Keep pipe-separated targets inside Reference(...) together when splitting choices.
      for (String choice : type.split("\\|(?![^()]*\\))")) {
        entry.forceArray("types").add(choice);
      }
    }
  }

  @Override
  public XVerExtensionStatus status(String url) throws FHIRException {
    if (url.length() < 54) {
      return XVerExtensionStatus.Invalid;
    }
    url = url.replace("%5Bx%5D", "[x]");
    String v = url.substring(20, 23);
    String e = url.substring(54);
    JsonObject root = paths(v, e);
    if (root == null) {
      return XVerExtensionStatus.BadVersion;
    }
    JsonObject path = root.getJsonObject(e);
    if (path == null) {
      path = root.getJsonObject(e+"[x]");      
    }
    if (path == null) {
      return XVerExtensionStatus.Unknown;
    }
    if (path.has("elements") || path.has("types")) {
      return XVerExtensionStatus.Valid;
    } else {
      return XVerExtensionStatus.Invalid;
    }
  }

  @Override
  public StructureDefinition getDefinition(String url) {
    url = url.replace("%5Bx%5D", "[x]");
    String verSource = url.substring(20, 23);
    String verTarget = VersionUtilities.getMajMin(context.getFHIRVersion());
    String e = url.substring(54);
    String r = e.contains(".") ? e.substring(0, e.indexOf(".")) : e;
    JsonObject root = paths(verSource, e);
    if (root == null) {
      return null;
    }
    JsonObject path = root.getJsonObject(e);
    if (path == null) {
      path = root.getJsonObject(e+"[x]");
    }
    if (path == null) {
      return null;
    }

    StructureDefinition sd = new StructureDefinition();
    sd.setUserData(XVER_EXT_MARKER, "true");
    sd.setUserData(XVER_VER_MARKER, verSource);
    if (context.getResourceNamesAsSet().contains(r)) {
      sd.setWebPath(Utilities.pathURL(context.getSpecUrl(), r.toLowerCase()+"-definitions.html#"+e));
    } else {
      sd.setWebPath(PackageHacker.fixPackageUrl("https://hl7.org/fhir/versions.html#extensions"));
    }
    sd.setUrl(url);
    sd.setVersion(context.getFHIRVersion());
    sd.setFhirVersion(Enumerations.FHIRVersion.fromCode(context.getFHIRVersion()));
    sd.setKind(StructureDefinition.StructureDefinitionKind.COMPLEXTYPE);
    sd.setType("Extension");
    sd.setDerivation(StructureDefinition.TypeDerivationRule.CONSTRAINT);
    sd.setName("Extension-"+verSource+"-"+e);
    sd.setTitle("Extension Definition for "+e+" for Version "+verSource);
    sd.setStatus(Enumerations.PublicationStatus.ACTIVE);
    sd.setExperimental(false);
    sd.setDate(new Date());
    sd.setPublisher("FHIR Project");
    sd.setPurpose("Defined so the validator can validate cross version extensions (see http://hl7.org/fhir/versions.html#extensions)");
    sd.setAbstract(false);
    sd.addContext().setType(StructureDefinition.ExtensionContextType.ELEMENT).setExpression(head(e));
    sd.setBaseDefinition("http://hl7.org/fhir/StructureDefinition/Extension");
    if (path.has("types")) {
      sd.getDifferential().addElement().setPath("Extension.extension").setMax("0");
      sd.getDifferential().addElement().setPath("Extension.url").setFixed(new UriType(url));
      ElementDefinition val = sd.getDifferential().addElement().setPath("Extension.value[x]").setMin(1);
      populateTypes(path, val, verSource, verTarget);
    } else if (path.has("elements")) {
      for (JsonElement i : path.forceArray("elements").getItems()) {
        String apath = e+"."+i.asString();
        JsonObject elt = root.getJsonObject(apath);
        if (elt != null) {
          genExtensionContents(root, apath, verSource, verTarget, sd, i, elt, "Extension.extension");
        }
      }      
      sd.getDifferential().addElement().setPath("Extension.url").setFixed(new UriType(url));
      sd.getDifferential().addElement().setPath("Extension.value[x]").setMax("0");
    } else {
      throw new FHIRException("Internal error - attempt to define extension for "+url+" when it is invalid");
    }
    if (path.has("modifier") && path.asBoolean("modifier")) {
      ElementDefinition baseDef = new ElementDefinition(context.getModelContext(),"Extension");
      sd.getDifferential().getElementList().add(0, baseDef);
      baseDef.setIsModifier(true);
    }
    return sd;
  }

  private void genExtensionContents(JsonObject root, String apath, String verSource, String verTarget, StructureDefinition sd, JsonElement i, JsonObject elt, String epath) {
    String s = i.asString().replace("[x]", "");
    sd.getDifferential().addElement().setPath(epath).setSliceName(s);
    if (elt.has("types")) {            
      sd.getDifferential().addElement().setPath(epath+".extension").setMax("0");
      sd.getDifferential().addElement().setPath(epath+".url").setFixed(new UriType(s));
      ElementDefinition val = sd.getDifferential().addElement().setPath(epath+".value[x]").setMin(1);
      populateTypes(elt, val, verSource, verTarget);
    } else if (elt.has("elements")) {
      for (JsonElement ic : elt.forceArray("elements").getItems()) { 
        String apathC = apath+"."+ic.asString();
        JsonObject eltC = root.getJsonObject(apathC);
        if (eltC != null) {
          genExtensionContents(root, apathC, verSource, verTarget, sd, ic, eltC, epath+".extension");
        }
      }
      sd.getDifferential().addElement().setPath(epath+".url").setFixed(new UriType(s));
      sd.getDifferential().addElement().setPath(epath+".value[x]").setMax("0");
    } else if (elt.has("ref")) {
      // the content is a problem of context, but the sub-extension still has to be identified
      sd.getDifferential().addElement().setPath(epath+".url").setFixed(new UriType(s));
    } else {
      throw new FHIRException("Internal error - unknown element "+apath);
    }
  }

  private void populateTypes(JsonObject path, ElementDefinition val, String verSource, String verTarget) {
    for (JsonElement i : path.forceArray("types").getItems()) {
      String s = i.asString();
      if (!s.startsWith("!")) {
        if (s.contains("(")) {
          String t = s.substring(0, s.indexOf("("));
          ElementDefinition.TypeRefComponent tr = val.addType().setCode(translateDataType(verTarget, t));
          if (hasTargets(tr.getCode()) ) {
            s = s.substring(t.length()+1);
            String[] pipeTokens = s.substring(0, s.length()-1).split("\\|");
            for (String p : pipeTokens) {
              if ("Any".equals(p)) {
                tr.addTargetProfile("http://hl7.org/fhir/StructureDefinition/Resource");
              } else if (p.contains(",")) {
                String[] commaTokens = p.split("\\,");
                for (String pp : commaTokens) {
                  if (isResource(pp)) {
                    tr.addTargetProfile("http://hl7.org/fhir/StructureDefinition/"+pp);
                  }
                }
              } else if (isResource(p)) {
                tr.addTargetProfile("http://hl7.org/fhir/StructureDefinition/"+p);              
              }
            }
          }
        } else {
          val.addType().setCode(translateDataType(verTarget, s));
        }
      }
    }
  }
  private boolean isResource(String p) {
    return context.getResourceNames().contains(p);
  }

  private boolean hasTargets(String dt) {
    return Utilities.existsInList(dt, "canonical", "Reference", "CodeableReference");
  }

  private String translateDataType(String v, String dt) {
    if (VersionUtilities.versionMatches("1.0.x", v) || VersionUtilities.versionMatches("1.4.x", v)) {
      return translateToR2(dt);
    } else if (VersionUtilities.versionMatches("3.0.x", v)) {
      return translateToR3(dt);
    } else {
      return dt;
    }
  }

  private String translateToR3(String dt) {
    if ("canonical".equals(dt)) {
      return "uri";
    } else if ("url".equals(dt)) {
      return "uri";
    } else {
      return dt;
    }
  }

  private String translateToR2(String dt) {
    if ("canonical".equals(dt)) {
      return "uri";
    } else if ("url".equals(dt)) {
      return "uri";
    } else if ("uuid".equals(dt)) {
      return "id";
    } else {
      return dt;
    }
  }

  private String head(String id) {
    if (id.contains(".")) {
      return id.substring(0, id.lastIndexOf("."));
    } else {
      return id;
    }
  }

}