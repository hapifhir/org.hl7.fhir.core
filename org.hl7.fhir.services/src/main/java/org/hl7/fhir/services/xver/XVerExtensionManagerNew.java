package org.hl7.fhir.services.xver;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;

import java.io.IOException;
import java.util.Map;


public class XVerExtensionManagerNew extends XVerExtensionManager {

  public static final String XVER_VERSION_RELEASE = "0.1.0";
  // filled on first use of each version, by whichever thread gets there first: the context's manager is shared
  private final Map<String, JsonObject> lists = new java.util.concurrent.ConcurrentHashMap<>();

  public XVerExtensionManagerNew(IWorkerContext context) {
    super(context);
  }

  @Override
  public XVerExtensionStatus status(String url) {
    if (url.length() < 54) {
      return XVerExtensionStatus.Invalid;
    }
    String v = url.substring(20, 23);
    if (!Utilities.isDecimal(v, false)) {
      return XVerExtensionStatus.Invalid;
    }
    String targetVersion = VersionUtilities.getNameForVersion(v).toLowerCase();
    if (targetVersion.contains("?")) {
      return XVerExtensionStatus.BadVersion;
    }

    String sourceVersion = VersionUtilities.getNameForVersion(context.getFHIRVersion()).toLowerCase();
    if ("r6".equals(sourceVersion)) {
      // there are no hl7.fhir.uv.xver-*.r6 packages yet: use the r5 ones for now
      sourceVersion = "r5";
    }
    String pid = "hl7.fhir.uv.xver-"+targetVersion+"."+sourceVersion;
    if (!context.hasPackage(pid, XVER_VERSION_RELEASE)) {
      if (!context.getManager().canLoadPackages()) {
        return XVerExtensionStatus.NotAllowed;
      }
      try {
        context.getManager().loadPackage(pid+"#0.1.0");
      } catch (IOException e) {
        return XVerExtensionStatus.BadVersion;
      }
    }
    StructureDefinition sd = context.fetchResource(StructureDefinition.class, url, VersionResolutionRules.defaultRule());
    if (sd == null) {
      // well, it's not an approved extension, but why? We're going to look in the old
      // version stuff to see whether it's a valid element or not - it'll affect the return value.
      if (isValidPath(v, url)) {
        return XVerExtensionStatus.NotAllowed;
      } else {
        return XVerExtensionStatus.Unknown;
      }
    } else {
      return XVerExtensionStatus.Valid;
    }
  }

  private boolean isValidPath(String v, String url) {
    if (!lists.containsKey(v)) {
      if (context.hasBinaryKey("xver-paths-" + v + ".json")) {
        try {
          lists.put(v, JsonParser.parseObject(context.getBinaryForKey("xver-paths-" + v + ".json")));
        } catch (IOException e1) {
          throw new FHIRException(e1);
        }

        url = url.replace("%5Bx%5D", "[x]");
        String e = url.substring(54);
        JsonObject root = lists.get(v);
        JsonObject path = root.getJsonObject(e);
        if (path == null) {
          path = root.getJsonObject(e + "[x]");
        }
        if (path != null) {
          return true;
        }
      }
    }
    return false;
  }


  @Override
  public StructureDefinition getDefinition(String url) {
    return context.fetchResource(StructureDefinition.class, url, VersionResolutionRules.defaultRule());
  }
}
