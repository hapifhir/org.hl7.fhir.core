package org.hl7.fhir.utilities.npm;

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


import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipParameters;
import org.apache.commons.lang3.Validate;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.model.JsonProperty;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.npm.PackageGenerator.PackageType;
import org.hl7.fhir.utilities.regex.RegexUtils;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.text.Normalizer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.*;
import javax.annotation.Nonnull;

/**
 * info and loader for a package 
 * 
 * Packages may exist on disk in the cache, or purely in memory when they are loaded on the fly
 * 
 * Packages are contained in subfolders (see the package spec). The FHIR resources will be in "package"
 * 
 * @author Grahame Grieve
 *
 */
@Slf4j
public class NpmPackage {


  public interface ITransformingLoader {

    byte[] load(File f);

  }

  public class PackageResourceInformationSorter implements Comparator<PackageResourceInformation> {
    @Override
    public int compare(PackageResourceInformation o1, PackageResourceInformation o2) {
      return o1.filename.compareTo(o2.filename);
    }
  }
  
  public class PackageResourceInformation {
    private final String id;
    private final String resourceType;
    private final String url;
    private final String version;
    private final String filename;
    private final String supplements;
    private final String stype;
    private final String derivation;
    private final String content;
    private final String kind;
    private List<String> oids = Collections.emptyList();
    private String oidUri;
    
    /**
     * @param oidIndex the .oids.json of the folder that the file is in (see NpmPackageFolder.oidIndex()), or null
     */
    public PackageResourceInformation(String root, JsonObject fi, JsonObject oidIndex) throws IOException {
      this(root, fi);
      if (oidIndex != null) {
        String name = fi.asString("filename");
        JsonObject files = oidIndex.getJsonObject("files");
        if (files != null && files.has(name)) {
          oids = Collections.unmodifiableList(files.getStrings(name));
          JsonObject uris = oidIndex.getJsonObject("uris");
          oidUri = uris == null ? null : uris.asString(name);
        }
      }
    }

    public PackageResourceInformation(String root, JsonObject fi) throws IOException {
      super();
      id = fi.asString("id");
      resourceType = fi.asString("resourceType");
      url = fi.asString("url");
      version = fi.asString("version");
      filename = Utilities.path(root, fi.asString("filename"));
      supplements = fi.asString("supplements");
      stype = fi.asString("type");
      derivation = fi.asString("derivation");
      content = fi.asString("content");
      kind = fi.asString("kind");
    }
    /**
     * @return the kind of the resource (for the kinds of resource that have one)
     */
    public String getKind() {
      return kind;
    }
    /**
     * @return the OIDs of the resource: the values of its identifiers that are urn:oid:[oid], and its url if it is one.
     *   For a NamingSystem, they are the OIDs of what it describes, which is identified by getOidUri()
     */
    public List<String> getOids() {
      return oids;
    }
    /**
     * @return for a NamingSystem that has OIDs, the URI that they stand for
     */
    public String getOidUri() {
      return oidUri;
    }
    public String getId() {
      return id;
    }
    public String getResourceType() {
      return resourceType;
    }
    public String getStatedType() {
      return stype;
    }
    public String getUrl() {
      return url;
    }
    public String getVersion() {
      return version;
    }
    public String getFilename() {
      return filename;
    }
    public String getSupplements() {
      return supplements;
    }
    public boolean hasId() {
      return !Utilities.noString(id);
    }
    public String getDerivation() {
      return derivation;
    }
    public String getContent() {
      return content;
    }
    
  }
  public class IndexVersionSorter implements Comparator<JsonObject> {

    @Override
    public int compare(JsonObject o0, JsonObject o1) {
      String v0 = o0.asString("version"); 
      String v1 = o1.asString("version"); 
      return v0.compareTo(v1);
    }
  }

  public static class PackagedResourceFile {
    @Getter
    private final String folder;
    @Getter
    private final String filename;
    @Getter
    private final String resourceType;
    @Getter
    private final boolean example;
    protected PackagedResourceFile(String folder, String filename, String resourceType, boolean example) {
      super();
      this.folder = folder;
      this.filename = filename;
      this.resourceType = resourceType;
      this.example = example;
    }

    public static class Sorter implements Comparator<PackagedResourceFile> {

      @Override
      public int compare(PackagedResourceFile o1, PackagedResourceFile o2) {
        int res = o1.folder.compareTo(o2.folder);
        if (res == 0) {
          res = o1.filename.compareTo(o2.filename);
        }
        return res;
      }
      
    }
  }
  
  @SuppressFBWarnings(value = "REGEX_UTILS_USAGE", justification = "anchored start char, character class suffix, safe")
  public static boolean isValidName(String pid) {
    return RegexUtils.splitRegexMatch(pid, "\\.", "[a-z][a-zA-Z0-9\\-]*", 2, -1);
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored segments, safe")
  public static boolean isValidVersion(String ver) {
    return ver.matches("^[0-9]+\\.[0-9]+\\.[0-9]+$");
  }

  public static boolean isValidNameWithVersion(String name, boolean optionalVersion) {
    if (name == null || name.isEmpty()) {
      return false;
    }
    if (name.contains("#")) {
      String n = name.substring(0, name.indexOf("#"));
      String v = name.substring(name.indexOf("#") + 1);
      if (v == null || v.isEmpty()) {
        return isValidName(n) && optionalVersion;
      } else {
        return isValidName(n) && (isValidVersion(v) || Utilities.existsInList(v, "current", "dev"));
      }
    } else {
      return isValidName(name) && optionalVersion;
    }
  }

  public class NpmPackageFolder {
    private final String folderName;
    private Map<String, List<String>> types;
    private Map<String, byte[]> content;
    private JsonObject cachedIndex;
    private JsonObject cachedOidIndex;
    private File folder;

    public NpmPackageFolder(String folderName) {
      super();
      this.folderName = folderName;
      if (!minimalMemory) {
        types = new HashMap<>();
        content = new HashMap<>();
      }
    }

    private String fn(String name) throws IOException {
      return Utilities.path(folder.getAbsolutePath(), name);
    }

    public Map<String, List<String>> getTypes() throws JsonException, IOException {
      if (minimalMemory) {
        Map<String, List<String>> typeMap = new HashMap<>();
        readIndex(JsonParser.parseObjectFromFile(fn(".index.json")), typeMap);
        return typeMap;
      } else {
        return types;
      }
    }

    public String getFolderName() {
      return folderName;
    }

    public String getFolderPath() {
      return folder == null ? null : folder.getAbsolutePath();
    }
    
    public boolean readIndex(JsonObject index, Map<String, List<String>> typeMap) {
      if (!index.has("index-version") || (index.asInteger("index-version") != NpmPackageIndexBuilder.CURRENT_INDEX_VERSION)) {
        return false;
      }
      if (!minimalMemory) {
        this.cachedIndex = index;
      }
      for (JsonObject file : index.getJsonObjects("files")) {
        String type = file.asString("resourceType");
        String name = file.asString("filename");
        if (!typeMap.containsKey(type))
          typeMap.put(type, new ArrayList<>());
        typeMap.get(type).add(name);
      }
      return true;
    }

    public List<String> listFiles() {
      List<String> res = new ArrayList<>();
      if (folder != null) {
        if (folder.exists()) {
          for (File f : folder.listFiles()) {
            if (!f.isDirectory() && !Utilities.existsInList(f.getName(), "package.json", ".index.json", ".index.db", ".oids.json", ".oids.db")) {
              res.add(f.getName());
            }
          }
        }
      } else {
        for (String s : content.keySet()) {
          if (!Utilities.existsInList(s, "package.json", ".index.json", ".index.db", ".oids.json", ".oids.db")) {
            res.add(s);
          }
        }
      }
      Collections.sort(res);
      return res;
    }

    public Map<String, byte[]> getContent() {
      assert !minimalMemory;
      
      return content;
    }

    public byte[] fetchFile(String file) throws IOException {
      if (folder != null) {
        File f = ManagedFileAccess.file(Utilities.path(folder.getAbsolutePath(), file));
        if (f.exists()) {
          return FileUtilities.fileToBytes(f);
        } else {
          return null;
        }
      } else {
        return content.get(file);
      }
    }

    public ByteProvider getProvider(String file) throws IOException {
      if (folder != null) {
        File f = ManagedFileAccess.file(Utilities.path(folder.getAbsolutePath(), file));
        if (f.exists()) {
          return ByteProvider.forFile(f);
        } else {
          return null;
        }
      } else {
        return ByteProvider.forBytes(content.get(file));
      }
    }

    public boolean hasFile(String file) throws IOException {
      if (folder != null) {
        return ManagedFileAccess.file(Utilities.path(folder.getAbsolutePath(), file)).exists();
      } else {
        return content.containsKey(file);
      }

    }

    public String dump() {
      return folderName + " ("+ (folder == null ? "null" : folder.toString())+")"+(minimalMemory ? "" : " | " + (cachedIndex != null) + " | " + content.size() + " | " + types.size());
    }

    public void removeFile(String n) throws IOException {
      if (folder != null) {
        ManagedFileAccess.file(Utilities.path(folder.getAbsolutePath(), n)).delete();
      } else {
        content.remove(n);
      }
      clearOidIndex();
      changedByLoader = true;      
    }

    public JsonObject index() throws IOException {
      if (cachedIndex != null) {
        return cachedIndex;
      } else if (folder == null) {
        return null;
      } else {
        File ij = ManagedFileAccess.file(fn(".index.json"));
        if (ij.exists()) {
          return JsonParser.parseObject(ij);
        } else {
          return null;
        }
      }
    }
    /**
     * The OIDs of the resources in this folder (see NpmPackageIndexBuilder.buildOids()). For a folder on disk, this is
     * read from the .oids.json in the folder. If there isn't one, or it's not the current version, or it can't be read,
     * it's built from the files in the folder, and saved there for next time, if it can be.
     *
     * For a folder in memory (a package read from a .tgz), it's always built from the files: like the .index.json, the
     * .oids.json that came in the package is not trusted to describe them
     */
    public synchronized JsonObject oidIndex() throws IOException {
      if (cachedOidIndex != null) {
        return cachedOidIndex;
      }
      JsonObject res = null;
      if (folder != null) {
        try {
          File ij = ManagedFileAccess.file(fn(NpmPackageIndexBuilder.OIDS_FILENAME));
          if (ij.exists()) {
            res = JsonParser.parseObject(FileUtilities.fileToBytes(ij));
            if (!res.has("oids-version") || !NpmPackageIndexBuilder.CURRENT_OIDS_VERSION.equals(res.asInteger("oids-version"))) {
              res = null;
            }
          }
        } catch (Exception e) {
          res = null; // it's built again
        }
      }
      boolean saved = res != null;
      if (res == null) {
        NpmPackageIndexBuilder indexer = new NpmPackageIndexBuilder();
        indexer.start();
        for (String file : listFiles()) {
          // only the .json files are indexed, so nothing else is read
          if (file.endsWith(".json")) {
            byte[] cnt = null;
            try {
              cnt = fetchFile(file);
            } catch (InvalidPathException e) {
              // a file name that java can't decode in the character set of the host: indexFolder reports it.
              // A file that can't be read is an IOException, and the index isn't built (or saved) without it
            }
            if (cnt != null) {
              indexer.seeFile(file, cnt);
            }
          }
        }
        String json = indexer.buildOids();
        res = JsonParser.parseObject(json);
        if (folder != null && folder.exists()) {
          try {
            FileUtilities.stringToFile(json, fn(NpmPackageIndexBuilder.OIDS_FILENAME));
            saved = true;
          } catch (Exception e) {
            log.warn("Unable to save the OID index "+folder.getAbsolutePath()+File.separator+NpmPackageIndexBuilder.OIDS_FILENAME+": "+e.getMessage());
          }
        }
      }
      // an index that isn't in the folder is kept even in minimal memory mode: otherwise every file in the folder
      // would be read again (and the failure to save it logged again) each time it's asked for
      if (!minimalMemory || !saved) {
        cachedOidIndex = res;
      }
      return res;
    }

    private synchronized void setOidIndex(JsonObject oidIndex) {
      cachedOidIndex = oidIndex;
    }

    /**
     * The files in the folder have changed, so the OID index is read or built again the next time it's needed
     */
    private synchronized void clearOidIndex() {
      cachedOidIndex = null;
    }

      /**
       * The resource with the given type and id, or null if it's not in this folder. Also null if there's 
       * no index in memory (in minimal memory mode, or if the folder's index couldn't be read)
       */
      public InputStream getResource(String type, String id) throws IOException {
        if (cachedIndex == null) {
          return null;
        }
        for (JsonObject res : cachedIndex.getJsonObjects("files")) {
          if (type.equals(res.asString("resourceType")) && id.equals(res.asString("id"))) {
            // fetchFile goes through ManagedFileAccess, and also works for packages loaded into memory from a tgz (no folder)
            byte[] cnt = fetchFile(res.asString("filename"));
            return cnt == null ? null : new ByteArrayInputStream(cnt);
          }
        }
        return null;
      }
  }


  private String path;
  private JsonObject npm;
  private final Map<String, NpmPackageFolder> folders = new HashMap<>();
  private boolean changedByLoader; // internal qa only!
  private Map<String, Object> userData;
  private boolean minimalMemory;
  private int size;
  private boolean warned = false;
  private static boolean loadCustomResources;
  /**
   * The default limit on what a package may decompress to: 1.5 GB. The largest real package is
   * us.nlm.vsac#0.18.0, 1.25 GB decompressed (Nov 2026); anything more is refused as soon as it passes this, so a
   * decompression bomb can't exhaust memory or disk. FHIRsmith uses the same limit
   */
  public static final long DEFAULT_MAX_LOAD_SIZE = 1536L * 1024 * 1024;
  private static long defaultMaxLoadSize = DEFAULT_MAX_LOAD_SIZE; // 0 = no limit
  private long maxLoadSize = defaultMaxLoadSize;
  private boolean allowDuplicateNames;

  /**
   * Constructor
   */
  private NpmPackage() {
    super();
  }

  /**
   * Factory method that parses a package from an extracted folder
   */
  public static NpmPackage fromFolder(String path) throws IOException {
    return fromFolder(path, true);
  }

  public static NpmPackage fromFolder(String path, boolean checkIndexed) throws IOException {
    NpmPackage res = new NpmPackage();
    res.loadFiles(path, ManagedFileAccess.file(path));
    if (checkIndexed) {
     res.checkIndexed(path);
    }
    return res;
  }

  /**
   * Factory method that parses a package from an extracted folder
   */
  public static NpmPackage fromFolderMinimal(String path) throws IOException {
    return fromFolderMinimal(path, true);
  }

  public static NpmPackage fromFolderMinimal(String path, boolean checkIndexed) throws IOException {
    NpmPackage res = new NpmPackage();
    res.minimalMemory = true;
    res.loadFiles(path, ManagedFileAccess.file(path));
    if (checkIndexed) {
    res.checkIndexed(path);}
    return res;
  }

  /**
   * Factory method that starts a new empty package using the given PackageGenerator to create the manifest
   */
  public static NpmPackage empty(PackageGenerator thePackageGenerator) {
    NpmPackage retVal = new NpmPackage();
    retVal.npm = PackageHacker.fixPackageOnLoad(thePackageGenerator.getRootJsonObject());
    return retVal;
  }

  /**
   * Factory method that starts a new empty package using the given PackageGenerator to create the manifest
   */
  public static NpmPackage empty() {
    NpmPackage retVal = new NpmPackage();
    return retVal;
  }

  public Map<String, Object> getUserData() {
    if (userData == null) {
      userData = new HashMap<>();
    }
    return userData;
  }

  public void loadFiles(String path, File source, String... exemptions) throws IOException {
    this.npm = PackageHacker.fixPackageOnLoad(JsonParser.parseObject(FileUtilities.fileToString(Utilities.path(path, "package", "package.json"))));
    this.path = path;

    File dir = ManagedFileAccess.file(path);
    for (File f : dir.listFiles()) {
      if (!isInternalExemptFile(f) && !Utilities.existsInList(f.getName(), exemptions)) {
        if (f.isDirectory()) {
          String d = f.getName();
          if (!d.equals("package")) {
            d = Utilities.path("package", d);
          }
          File ij = ManagedFileAccess.file(Utilities.path(f.getAbsolutePath(), ".index.json"));
          NpmPackageFolder folder = this.new NpmPackageFolder(d);
          folder.folder = f;
          this.folders.put(d, folder);
          if (ij.exists() || !minimalMemory) {
            if (!minimalMemory) {
              try {
                if (!ij.exists() || !folder.readIndex(JsonParser.parseObject(ij), folder.getTypes())) {
                  indexFolder(folder.getFolderName(), folder);
                }
              } catch (Exception e) {
                throw new IOException("Error parsing "+ij.getAbsolutePath()+": "+e.getMessage(), e);
              }
            }
          }
          loadSubFolders(dir.getAbsolutePath(), f);

        } else {
          NpmPackageFolder folder = this.new NpmPackageFolder(Utilities.path("package", "$root"));
          folder.folder = dir;
          this.folders.put(Utilities.path("package", "$root"), folder);        
        }
      }
    }
  }

  public static boolean isInternalExemptFile(File f) {
    return Utilities.existsInList(f.getName(), ".git", ".svn", ".DS_Store") || Utilities.existsInList(f.getName(), "package-list.json") ||
        Utilities.endsWithInList(f.getName(), ".tgz");
  }

  private void loadSubFolders(String rootPath, File dir) throws IOException {
    for (File f : dir.listFiles()) {
      if (f.isDirectory()) {
        // "del" is not a valid package folder. us.nlm.vsac#0.18.0 shipped one by mistake, and without
        // this every context that loads that package also registers the ~14.8k superseded ValueSets in
        // it, alongside - and competing with - the real ones
        if ((!"custom".equals(f.getName()) || loadCustomResources) && !"del".equals(f.getName())) {
          String d = f.getAbsolutePath().substring(rootPath.length()+1);
          if (!d.startsWith("package")) {
            d = Utilities.path("package", d);
          }
          NpmPackageFolder folder = this.new NpmPackageFolder(d);
          folder.folder = f;
          this.folders.put(d, folder);
          File ij = ManagedFileAccess.file(Utilities.path(f.getAbsolutePath(), ".index.json"));
          if (ij.exists() || !minimalMemory) {
            try {
              if (!ij.exists() || !folder.readIndex(JsonParser.parseObject(ij), folder.getTypes())) {
                indexFolder(folder.getFolderName(), folder);
              }
            } catch (Exception e) {
              throw new IOException("Error parsing "+ij.getAbsolutePath()+": "+e.getMessage(), e);
            }
          }
          loadSubFolders(rootPath, f); 
        }
      }
    }    
  }

  public static NpmPackage fromFolder(String folder, PackageType defType, String... exemptions) throws IOException {
    NpmPackage res = new NpmPackage();
    res.loadFiles(folder, ManagedFileAccess.file(folder), exemptions);
    if (!res.folders.containsKey("package")) {
      res.folders.put("package", res.new NpmPackageFolder("package"));
    }
    if (!res.folders.get("package").hasFile("package.json") && defType != null) {
      FileUtilities.stringToFile("{ \"type\" : \""+defType.getCode()+"\"}", Utilities.path(res.folders.get("package").folder.getAbsolutePath(), "package.json"));
    }
    res.npm = PackageHacker.fixPackageOnLoad(JsonParser.parseObject(new String(res.folders.get("package").fetchFile("package.json"))));
    return res;
  }

  private static final int BUFFER_SIZE = 1024;

  public static @Nonnull NpmPackage fromPackage(InputStream tgz) throws IOException {
    return fromPackage(tgz, null, false);
  }

  public static NpmPackage fromPackage(InputStream tgz, String desc) throws IOException {
    return fromPackage(tgz, desc, false);
  }

  public static NpmPackage fromPackage(InputStream tgz, String desc, boolean progress) throws IOException {
    NpmPackage res = new NpmPackage();
    res.readStream(tgz, desc, progress);
    return res;
  }

  /**
   * Load a package, enforcing the given limit on the total decompressed size of the package
   * (in bytes, 0 = no limit) instead of the default limit (see {@link #setDefaultMaxLoadSize(long)})
   */
  public static NpmPackage fromPackage(InputStream tgz, String desc, boolean progress, long maxLoadSize) throws IOException {
    NpmPackage res = new NpmPackage();
    res.maxLoadSize = maxLoadSize;
    res.readStream(tgz, desc, progress);
    return res;
  }

  /**
   * Load a package, taking it even if it has more than one file of the same name (keeping the first, except in the
   * examples folder, where the last is kept, as it is when not lenient) - see
   * {@link #readTgz(InputStream, String, long, boolean, TgzEntryHandler)}. For the XIG only
   */
  public static NpmPackage fromPackageAllowingDuplicateNames(InputStream tgz, String desc) throws IOException {
    NpmPackage res = new NpmPackage();
    res.allowDuplicateNames = true;
    res.readStream(tgz, desc, false);
    return res;
  }

  public static NpmPackage extractFromTgz(InputStream tgz, String desc, String tempDir, boolean minimal) throws IOException {
    return extractFromTgz(tgz, desc, tempDir, minimal, false);
  }

  /**
   * The file, beside the package folder in an extracted package, that says that the package was extracted leniently
   * (allowDuplicateNames) and that files were skipped: a reader that isn't lenient must not use it (see
   * {@link FilesystemPackageCacheManager}). It lists the names that were skipped
   */
  public static final String DUPLICATE_NAMES_MARKER = "duplicate-names-skipped.txt";

  /**
   * see {@link #readTgz(InputStream, String, long, boolean, TgzEntryHandler)} for allowDuplicateNames. If files were
   * skipped, the names are written to {@link #DUPLICATE_NAMES_MARKER} in tempDir
   */
  public static NpmPackage extractFromTgz(InputStream tgz, String desc, String tempDir, boolean minimal, boolean allowDuplicateNames) throws IOException {
    FileUtilities.createDirectory(tempDir);
    List<String> skipped = new ArrayList<>();

    // no instance yet, so only the default limit applies here
    long size = readTgz(tgz, desc, defaultMaxLoadSize, allowDuplicateNames, new TgzEntryHandler() {
      @Override
      public void folder(String name) throws IOException {
        if (!Utilities.noString(name)) {
          FileUtilities.createDirectory(Utilities.path(tempDir, name.substring(0, name.length()-1)));
        }
      }

      @Override
      public void file(String name, InputStream content) throws IOException {
        String filename = Utilities.path(tempDir, name);
        FileUtilities.createDirectory(FileUtilities.getDirectoryForFile(filename));
        try (OutputStream dst = new BufferedOutputStream(ManagedFileAccess.outStream(filename), BUFFER_SIZE)) {
          content.transferTo(dst);
        }
      }

      @Override
      public void skipped(String name) {
        skipped.add(name);
      }
    });
    if (!skipped.isEmpty()) {
      FileUtilities.stringToFile(String.join("\n", skipped) + "\n", Utilities.path(tempDir, DUPLICATE_NAMES_MARKER));
    }
    try {
      NpmPackage npm = NpmPackage.fromFolderMinimal(tempDir);
      npm.setSize((int) Math.min(size, Integer.MAX_VALUE));
      if (!minimal) {
        npm.checkIndexed(desc);
      }
      return npm;
    } catch (Exception e) {
      throw new IOException("Error parsing "+(desc == null ? "" : desc+"#")+"package/package.json: "+e.getMessage(), e);
    } 
  }

  /**
   * Creates a TarArchiveInputStream using ISO_8859_1 encoding. ISO_8859_1 has a 1:1 byte-to-character mapping, so
   * all raw bytes from entry names are preserved — avoiding the NioZipEncoding UTF-8 mode behavior (Apache Commons
   * Compress 1.27.1+) of silently replacing invalid UTF-8 sequences with '?'. Use
   * {@link #getEntryName(TarArchiveEntry)} to retrieve entry names, which will attempt UTF-8 decoding on the raw
   * bytes and fall back to the ISO_8859_1 result only when the bytes are not valid UTF-8.
   *
   * @param gzipIn a gzip input stream
   * @return a tar input stream
   */
  // Created by claude-sonnet-4-6
  public static @Nonnull TarArchiveInputStream getTarArchiveInputStream(GzipCompressorInputStream gzipIn) {
    return new TarArchiveInputStream(gzipIn, StandardCharsets.ISO_8859_1.name());
  }

  /**
   * Returns the name of a tar entry decoded as UTF-8 when possible, falling back to ISO_8859_1. Because
   * {@link #getTarArchiveInputStream} reads with ISO_8859_1, the name bytes are preserved 1:1 as character values.
   * This method re-encodes those characters as ISO_8859_1 bytes and attempts strict UTF-8 decoding; if the bytes
   * form a valid UTF-8 sequence the UTF-8 string is returned, otherwise the original ISO_8859_1 string is returned.
   *
   * @param entry a tar archive entry
   * @return the entry name decoded as UTF-8 if valid, otherwise as ISO_8859_1
   */
  // Created by claude-sonnet-4-6
  public static String getEntryName(TarArchiveEntry entry) {
    String name = entry.getName();
    byte[] bytes = name.getBytes(StandardCharsets.ISO_8859_1);
    try {
      return StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString();
    } catch (CharacterCodingException e) {
      return name;
    }
  }

  public void readStream(InputStream tgz, String desc, boolean progress) throws IOException {
    NpmPackageReadLogger readLogger = new NpmPackageReadLogger(progress);
    readTgz(tgz, desc, maxLoadSize, allowDuplicateNames, new TgzEntryHandler() {
      private boolean haveLoggedDotSlashPrefixWarning = false;

      @Override
      public void folder(String name) {
        String dir = name.substring(0, name.length()-1);
        // If resource paths in the TGZ file are prefixed with "./", be tolerant
        // and strip that
        if (dir.startsWith("./")) {
          if (!haveLoggedDotSlashPrefixWarning) {
            log.warn("The NPM file contains resource paths that are prefixed with \"./\". This is invalid and should be corrected in the source package.");
            haveLoggedDotSlashPrefixWarning = true;
          }
          dir = dir.substring(2);
        }
        if (dir.startsWith("package/")) {
          dir = dir.substring(8);
        }
        folders.put(dir, new NpmPackageFolder(dir));
        readLogger.entry(name);
      }

      @Override
      public void file(String name, InputStream content) throws IOException {
        loadFile(name, content.readAllBytes());
        readLogger.entry(name);
      }
    });
    NpmPackageFolder packageFolder = folders.get("package");
    Validate.notNull(packageFolder, "Package folder not found in NPM file");
    byte[] packageJsonBytes = packageFolder.fetchFile("package.json");
    Validate.notNull(packageJsonBytes, "package/package.json not found in NPM file");
    try {
      npm = PackageHacker.fixPackageOnLoad(JsonParser.parseObject(packageJsonBytes));
    } catch (Exception e) {
      throw new IOException("Error parsing "+(desc == null ? "" : desc+"#")+"package/package.json: "+e.getMessage(), e);
    }
    checkIndexed(desc);
  }

  /**
   * The name a file in a package is compared by, to find two files with the same name. A
   * package with two is refused: readers don't agree which copy wins (this class keeps the
   * last, a reader that stops at the first one it wants keeps the first), so a package with two
   * package.json files could be one package to one reader and another package to another.
   * <p/>
   * Names that are different strings but the same file to some reader or file system count as
   * the same: \ is /, runs of / are one, . segments and leading / are dropped (./package/x and
   * package//x are package/x), Unicode is NFC (macOS file systems don't tell NFC and NFD apart),
   * and case is ignored (macOS and Windows file systems don't tell Package.json from
   * package.json). FHIRsmith (library/package-names.js) normalises the same way.
   */
  public static String entryNameKey(String name) {
    return normalisedEntryName(name).toLowerCase(Locale.ROOT);
  }

  /** entryNameKey, but keeping the case */
  private static String normalisedEntryName(String name) {
    String n = Normalizer.normalize(name, Normalizer.Form.NFC).replace('\\', '/');
    StringBuilder b = new StringBuilder();
    for (String s : pathSegments(n)) {
      if (!s.isEmpty() && !s.equals(".")) {
        if (b.length() > 0) {
          b.append('/');
        }
        b.append(s);
      }
    }
    return b.toString();
  }

  /**
   * A package is refused if any entry's name has a .. segment, with / or \ as the separator:
   * unpacked, it names a file outside the package, or outside the folder it claims to be in.
   * FHIRsmith (library/package-names.js) refuses the same names
   */
  public static void checkEntryPath(String name) throws IOException {
    for (String s : pathSegments(name.replace('\\', '/'))) {
      if ("..".equals(s)) {
        throw new IOException("Entry with an illegal name: " + name);
      }
    }
  }

  /** the segments of a name split on / (empty segments included), without using a regex */
  private static List<String> pathSegments(String name) {
    List<String> res = new ArrayList<>();
    int start = 0;
    int i = name.indexOf('/');
    while (i >= 0) {
      res.add(name.substring(start, i));
      start = i + 1;
      i = name.indexOf('/', start);
    }
    res.add(name.substring(start));
    return res;
  }

  /** What {@link #readTgz} hands the entries of a package to, in the order they are in the package */
  public interface TgzEntryHandler {
    /** a folder entry: the name ends with '/' */
    void folder(String name) throws IOException;

    /**
     * a file entry. Reading content takes the file's bytes from the package, and throws an IOException if that takes
     * what has been decompressed past the limit. Content doesn't need to be closed, and can't be read once this returns
     */
    void file(String name, InputStream content) throws IOException;

    /**
     * a file that was skipped: a second file of a name that a reader that isn't lenient would refuse (see
     * readTgz's allowDuplicateNames)
     */
    default void skipped(String name) throws IOException {
      // nothing
    }
  }

  /**
   * Reads a package (a tgz), entry by entry. This is where all the readers of packages refuse what they refuse: a
   * name with a .. segment ({@link #checkEntryPath}), two files of the same name ({@link #checkDuplicateName}), and
   * more than maxLoadSize decompressed ({@link #checkLoadedSize}; 0 = no limit)
   *
   * @return how many bytes the files decompressed to
   */
  public static long readTgz(InputStream tgz, String desc, long maxLoadSize, TgzEntryHandler handler) throws IOException {
    return readTgz(tgz, desc, maxLoadSize, false, handler);
  }

  /**
   * As {@link #readTgz(InputStream, String, long, TgzEntryHandler)}, but if allowDuplicateNames is true, a repeat of a
   * name that {@link #checkDuplicateName} would refuse is skipped instead of refused, so the first file of the name is
   * the one the handler gets; it's logged, and the handler is told about it ({@link TgzEntryHandler#skipped}). A
   * repeat that is allowed anyway (in the examples folder) is handed on, as when not lenient, so the last is the one used.
   * This is for tools that survey everything published (the XIG), where taking a broken package as best we can
   * matters more than refusing it. Other readers should refuse. A skipped file still counts towards maxLoadSize: it's
   * decompressed to get past it
   */
  public static long readTgz(InputStream tgz, String desc, long maxLoadSize, boolean allowDuplicateNames, TgzEntryHandler handler) throws IOException {
    GzipCompressorInputStream gzipIn;
    try {
      gzipIn = new GzipCompressorInputStream(tgz);
    } catch (Exception e) {
      throw new IOException("Error reading "+(desc == null ? "package" : desc)+": "+e.getMessage(), e);
    }
    Map<String, String> names = new HashMap<>();
    long[] loadedSize = {0};
    try (TarArchiveInputStream tarIn = getTarArchiveInputStream(gzipIn)) {
      TarArchiveEntry entry;
      while ((entry = tarIn.getNextEntry()) != null) {
        String name = getEntryName(entry);
        checkEntryPath(name);
        if (entry.isDirectory()) {
          handler.folder(name);
        } else {
          NameCheck check = checkName(names, name, desc, allowDuplicateNames);
          if (check == NameCheck.SKIP_REFUSED) {
            loadedSize[0] = loadedSize[0] + Math.max(0, entry.getSize());
            checkLoadedSize(loadedSize[0], maxLoadSize, desc);
            log.warn("Package "+(desc == null ? "" : desc+" ")+"has more than one file named "+name+" (or names that are the same file to some systems); ignoring all but the first");
            handler.skipped(name);
            continue;
          }
          handler.file(name, new FilterInputStream(tarIn) {
            @Override
            public int read() throws IOException {
              int b = super.read();
              if (b != -1) {
                count(1);
              }
              return b;
            }

            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
              int n = super.read(buf, off, len);
              if (n > 0) {
                count(n);
              }
              return n;
            }

            private void count(int n) throws IOException {
              loadedSize[0] = loadedSize[0] + n;
              checkLoadedSize(loadedSize[0], maxLoadSize, desc);
            }

            @Override
            public void close() {
              // the tar stream carries on to the next entry
            }
          });
        }
      }
    }
    return loadedSize[0];
  }

  /**
   * Refuses a file whose name (see {@link #entryNameKey}) is already in names, which is keyed by entryNameKey. Except
   * two examples (in {@link #EXAMPLE_FOLDERS}) of exactly the same name - case and all: which of them a reader ends up
   * with doesn't matter, and published packages have them (de.basisprofil.r4#0.9.13 has two
   * package/examples/Example-observation-bmi.json). Names that differ in case are still refused there: unpacked onto a
   * file system that ignores case, they're one file, and the package cache refuses a name whose case doesn't match
   */
  public static void checkDuplicateName(Map<String, String> names, String name, String desc) throws IOException {
    checkName(names, name, desc, false);
  }

  /** what readTgz does with a file: hand it on, or skip it (a repeat of a name that would be refused, when lenient) */
  private enum NameCheck { ACCEPT, SKIP_REFUSED }

  /**
   * Adds name to names (keyed by {@link #entryNameKey}), and says what to do with the file. Not lenient: ACCEPT, or an
   * IOException for a name that {@link #checkDuplicateName} refuses. Lenient: ACCEPT for the first file of a name, and
   * for a repeat that is allowed (the examples folder), as when not lenient, so that the last is the one that is used
   * either way; SKIP_REFUSED for a repeat that would have been refused, so the first of those is the one that is used
   */
  private static NameCheck checkName(Map<String, String> names, String name, String desc, boolean lenient) throws IOException {
    String key = entryNameKey(name);
    String earlier = names.putIfAbsent(key, name);
    if (earlier == null) {
      return NameCheck.ACCEPT;
    }
    boolean allowed = isAllowedDuplicate(key, earlier, name);
    if (allowed) {
      // (an allowed repeat is handed on, lenient or not: the last is the one that is used, the same either way)
      return NameCheck.ACCEPT;
    }
    if (lenient) {
      return NameCheck.SKIP_REFUSED;
    }
    throw new IOException("Refusing to load the package "+(desc == null ? "" : desc+" ")+"- "+(earlier.equals(name)
      ? "it has more than one file named "+name
      : "it has files named "+earlier+" and "+name+", which are the same file to some systems"));
  }

  private static boolean isAllowedDuplicate(String key, String earlier, String name) {
    return isInExampleFolder(key) && normalisedEntryName(earlier).equals(normalisedEntryName(name));
  }

  /** whether a file (its entryNameKey) is in one of the example folders, or a folder in one */
  private static boolean isInExampleFolder(String key) {
    for (String f : EXAMPLE_FOLDERS) {
      if (key.startsWith("package/" + f + "/")) {
        return true;
      }
    }
    return false;
  }

  /** Refuses a package once what has been decompressed passes maxLoadSize (0 = no limit) */
  public static void checkLoadedSize(long loadedSize, long maxLoadSize, String desc) throws IOException {
    if (maxLoadSize > 0 && loadedSize > maxLoadSize) {
      throw new IOException("Refusing to load the package "+(desc == null ? "" : desc+" ")+"- the decompressed size exceeds the limit of "+maxLoadSize+" bytes");
    }
  }

  public void loadFile(String n, byte[] data) throws IOException {
    if (n.startsWith("./")) {
      n = n.substring(2);
    }
    // work around a bug:
    n = n.replace("//", "/");
    String dir = n.contains("/") ? n.substring(0, n.lastIndexOf("/")) : "$root";
    if (dir.startsWith("package/")) {
      dir = dir.substring(8);
    }
    n = n.substring(n.lastIndexOf("/")+1);
    NpmPackageFolder index = folders.get(dir);
    if (index == null) {
      index = new NpmPackageFolder(dir);
      folders.put(dir, index);
    }
    index.content.put(n, data);
    index.clearOidIndex();
  }

  public boolean isIndexed() throws IOException {
    for (NpmPackageFolder folder : folders.values()) {
      if (folder.index() == null) {
        return false;
      }
    }
    return true;
  }


  public void checkIndexed(String path) throws IOException {
    for (NpmPackageFolder folder : folders.values()) {
      JsonObject index = folder.index();
      if (index == null) {
        indexFolder(path, folder);
      }  
    }
  }

  public void buildIndexes(String path) throws IOException {
    for (NpmPackageFolder folder : folders.values()) {
      indexFolder(path, folder);
    }
  }

  /**
   * Create a package .index.json file for a package folder.
   * <p>
   * See <a href="https://hl7.org/fhir/packages.html#2.1.10.4">the FHIR specification</a> for details on .index.json
   * format and usage.
   *
   * @param path
   * @param folder
   * @throws FileNotFoundException
   * @throws IOException
   */
  public void indexFolder(String path, NpmPackageFolder folder) throws IOException {
    List<String> remove = new ArrayList<>();
    NpmPackageIndexBuilder indexer = new NpmPackageIndexBuilder();
    indexer.start();
    for (String file : folder.listFiles()) {
      // a file name that java can't decode in the character set of the host can't be opened by the name
      // it is listed with (and the path may not even be valid): say so, and carry on with the other files
      byte[] content = null;
      String problem = "the file can't be found by this name";
      try {
        content = folder.fetchFile(file);
      } catch (InvalidPathException e) {
        // only this: a file that can't be read is an IOException, and the index isn't built (or saved) without it
        problem = e.getMessage();
      }
      if (content == null) {
        log.warn("Unable to read the file "+file+" in "+(path == null ? "" : path+"#")+"package/"+folder.folderName+" (ignored): "+problem);
        continue;
      }
      if (!indexer.seeFile(file, content)) {
        remove.add(file);
      }
    }
    for (String n : remove) {
      folder.removeFile(n);
    }
    String oidsJson = indexer.buildOids();
    String json = indexer.build();
    
    try {
      if (!minimalMemory) {
        folder.readIndex(JsonParser.parseObject(json), folder.getTypes());
        folder.setOidIndex(JsonParser.parseObject(oidsJson));
      }
      if (folder.folder != null) {
        FileUtilities.stringToFile(oidsJson, Utilities.path(folder.folder.getAbsolutePath(), NpmPackageIndexBuilder.OIDS_FILENAME));
        FileUtilities.stringToFile(json, Utilities.path(folder.folder.getAbsolutePath(), ".index.json"));
      }
    } catch (Exception e) {
      FileUtilities.stringToFile(json, Utilities.path("[tmp]", ".index.json"));
      throw new IOException("Error parsing "+(path == null ? "" : path+"#")+"package/"+folder.folderName+"/.index.json: "+e.getMessage(), e);
    }
  }


  public static NpmPackage fromZip(InputStream stream, boolean dropRootFolder, String desc) throws IOException {
    NpmPackage res = new NpmPackage();
    long loadedSize = 0;
    ZipInputStream zip = new ZipInputStream(stream);
    ZipEntry ze;
    Map<String, String> names = new HashMap<>();
    while ((ze = zip.getNextEntry()) != null) {
      // as for tgz packages: no entry name may have a .. segment. Unpacked, content/../scripts/ant.xml is written
      // over scripts/ant.xml, but the list of files unpacked still says content/../scripts/ant.xml
      checkEntryPath(ze.getName());
      if (!ze.isDirectory()) {
        checkDuplicateName(names, ze.getName(), desc);
      }
      int size;
      byte[] buffer = new byte[2048];

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      BufferedOutputStream bos = new BufferedOutputStream(bytes, buffer.length);

      while ((size = zip.read(buffer, 0, buffer.length)) != -1) {
        bos.write(buffer, 0, size);
        loadedSize = loadedSize + size;
        checkLoadedSize(loadedSize, res.maxLoadSize, desc);
      }
      bos.flush();
      bos.close();
      if (bytes.size() > 0) {
        if (dropRootFolder) {
          res.loadFile(ze.getName().substring(ze.getName().indexOf("/")+1), bytes.toByteArray());
        } else {
          res.loadFile(ze.getName(), bytes.toByteArray());
        }
      }
      zip.closeEntry();
    }
    zip.close();         
    try {
      res.npm = PackageHacker.fixPackageOnLoad(JsonParser.parseObject(res.folders.get("package").fetchFile("package.json")));
    } catch (Exception e) {
      throw new IOException("Error parsing "+(desc == null ? "" : desc+"#")+"package/package.json: "+e.getMessage(), e);
    }
    res.checkIndexed(desc);
    return res;
  }


  /**
   * Accessing the contents of the package - get a list of files in a subfolder of the package 
   *
   * @param folder
   * @return
   * @throws IOException 
   */
  public List<String> list(String folder) throws IOException {
    List<String> res = new ArrayList<String>();
    if (folders.containsKey(folder)) {
      for (String s : folders.get(folder).listFiles()) {
        if (!s.startsWith(".")) {
          res.add(s);
        }
      }
    } else if (folders.containsKey(Utilities.path("package", folder))) {
      for (String s : folders.get(Utilities.path("package", folder)).listFiles()) {
        if (!s.startsWith(".")) {
          res.add(s);
        }
      }
    }
    return res;
  }

  public List<String> listResources(String... types) throws IOException {
    return listResources(Utilities.stringSet(types));
  }
  
  public List<String>listResourcesInFolder(String folder, String... types) throws IOException {
    return listResourcesInFolder(folder, Utilities.stringSet(types));
  }
  
  public List<String> listResources(Set<String> types) throws IOException {
    return listResourcesInFolder("package", types);
  }
  
  public List<String> listResourcesInFolder(String folderName, Set<String> types) throws IOException {
    List<String> res = new ArrayList<String>();
    NpmPackageFolder folder = folders.get(folderName);
    if (types.isEmpty()) {
      for (String s : folder.types.keySet()) {
        if (folder.types.containsKey(s)) {
          res.addAll(folder.types.get(s));
        }
      }
    } else {
      for (String s : types) {
        if (folder.types.containsKey(s)) {
          res.addAll(folder.types.get(s));
        }
      }
    }
    Collections.sort(res);
    return res;
  }

  public List<PackagedResourceFile> listAllResources(Collection<String> types) throws IOException {
    List<PackagedResourceFile> res = new ArrayList<PackagedResourceFile>();
    for (NpmPackageFolder folder : folders.values()) {
      if (!folder.getFolderName().startsWith("tests")) {
        if (types.size() == 0) {
          for (String s : folder.types.keySet()) {
            if (folder.types.containsKey(s)) {
              for (String n : folder.types.get(s)) {
                res.add(new PackagedResourceFile(folder.folderName, n, s, isExampleFolder(folder.getFolderName())));
              }
            }
          }
        } else {
          for (String s : types) {
            if (folder.types.containsKey(s)) {
              for (String n : folder.types.get(s)) {
                res.add(new PackagedResourceFile(folder.folderName, n, s, isExampleFolder(folder.getFolderName())));
              }
            }
          }
        }
      }
    }
    Collections.sort(res, new PackagedResourceFile.Sorter());
    return res;
  }

  public List<PackagedResourceFile> listAllResources() {
    List<PackagedResourceFile> res = new ArrayList<PackagedResourceFile>();
    for (NpmPackageFolder folder : folders.values()) {
      if (!folder.getFolderName().startsWith("tests") && !folder.getFolderName().startsWith("data")) {
        for (String s : folder.types.keySet()) {
          if (folder.types.containsKey(s)) {
            for (String n : folder.types.get(s)) {
              res.add(new PackagedResourceFile(folder.folderName, n, s, isExampleFolder(folder.getFolderName())));
            }
          }
        }
      }
    }
    Collections.sort(res, new PackagedResourceFile.Sorter());
    return res;
  }

  public List<PackageResourceInformation> listIndexedResources(String... types) throws IOException {
    return listIndexedResources(Utilities.stringSet(types));
  }
  
  public List<PackageResourceInformation> listIndexedResources(Set<String> types) throws IOException {
    List<PackageResourceInformation> res = new ArrayList<PackageResourceInformation>();
    for (NpmPackageFolder folder : folders.values()) {
      JsonObject index = folder.index();
      if (index != null) {
        JsonObject oidIndex = folder.oidIndex();
        for (JsonObject fi : index.getJsonObjects("files")) {
          if (types.contains(fi.asString("resourceType")) || types.isEmpty()) {
            res.add(new PackageResourceInformation(folder.folder == null ? "@"+folder.getFolderName() : folder.folder.getAbsolutePath(), fi, oidIndex));
          }
        }
      }
    } 
    //    Collections.sort(res, new PackageResourceInformationSorter());
    return res;
  }

  /**
   * use the name from listResources()
   * 
   * @param file
   * @return
   * @throws IOException
   */
  public InputStream loadResource(String file) throws IOException {
    NpmPackageFolder folder = folders.get("package");
    return new ByteArrayInputStream(folder.fetchFile(file));
  }

  /**
   * get a stream that contains the contents of a resource in the base folder, by it's canonical URL
   * 
   * @param canonical - the canonical URL of the resource (exact match only)
   * @return null if it is not found
   * @throws IOException
   */
  public InputStream loadByCanonical(String canonical) throws IOException {
    return loadByCanonicalVersion("package", canonical, null);    
  }
  
  /**
   * get a stream that contains the contents of a resource in the nominated folder, by it's canonical URL
   * 
   * @param folder - one of the folders in the package (main folder is "package")
   * @param canonical - the canonical URL of the resource (exact match only)
   * @return null if it is not found
   * @throws IOException
   */
  public InputStream loadByCanonical(String folder, String canonical) throws IOException {
    return loadByCanonicalVersion(folder, canonical, null);    
  }
    
  /**
   * get a stream that contains the contents of a resource in the base folder, by it's canonical URL
   * 
   * @param canonical - the canonical URL of the resource (exact match only)
   * @param version - the specified version (or null if the most recent)
   * 
   * @return null if it is not found
   * @throws IOException
   */
  public InputStream loadByCanonicalVersion(String canonical, String version) throws IOException {
    return loadByCanonicalVersion("package", canonical, version);
  }
  
  /**
   * get a stream that contains the contents of a resource in the nominated folder, by it's canonical URL
   * 
   * @param folder - one of the folders in the package (main folder is "package")
   * @param canonical - the canonical URL of the resource (exact match only)
   * @param version - the specified version (or null if the most recent)
   * 
   * @return null if it is not found
   * @throws IOException
   */
  public InputStream loadByCanonicalVersion(String folder, String canonical, String version) throws IOException {
    NpmPackageFolder f = folders.get(folder);
    List<JsonObject> matches = new ArrayList<>();
    for (JsonObject file : f.index().getJsonObjects("files")) {
      if (canonical.equals(file.asString("url"))) {
        if (version != null && version.equals(file.asString("version"))) {
          return load("package", file.asString("filename"));
        } else if (version == null) {
          matches.add(file);
        }
      }
      if (matches.size() > 0) {
        if (matches.size() == 1) {
          return load("package", matches.get(0).asString("filename"));          
        } else {
          Collections.sort(matches, new IndexVersionSorter());
          return load("package", matches.get(matches.size()-1).asString("filename"));          
        }
      }
    }
    return null;        
  }
    
  /**
   * get a stream that contains the contents of one of the files in the base package
   * 
   * @param file
   * @return
   * @throws IOException
   */
  public InputStream load(String file) throws IOException {
    return load("package", file);
  }
  
  /**
   * get a stream that contains the contents of one of the files in a folder
   * 
   * @param folder
   * @param file
   * @return
   * @throws IOException
   */
  public InputStream load(String folder, String file) throws IOException {
    NpmPackageFolder f = folders.get(folder);
    if (f == null) {
      f = folders.get(Utilities.path("package", folder));
    }
    if (f != null && f.hasFile(file)) {
      return new ByteArrayInputStream(f.fetchFile(file));
    } else {
      throw new IOException("Unable to find the file "+folder+"/"+file+" in the package "+name());
    }
  }

  /**
   * get a stream that contains the contents of one of the files in a folder
   * 
   * @param folder
   * @param file
   * @return
   * @throws IOException
   */
  public ByteProvider getProvider(String folder, String file) throws IOException {
    NpmPackageFolder f = folders.get(folder);
    if (f == null) {
      f = folders.get(Utilities.path("package", folder));
    }
    if (f != null && f.hasFile(file)) {
      return f.getProvider(file);
    } else {
      throw new IOException("Unable to find the file "+folder+"/"+file+" in the package "+name());
    }
  }

  
  public boolean hasFile(String folder, String file) throws IOException {
    NpmPackageFolder f = folders.get(folder);
    if (f == null) {
      f = folders.get(Utilities.path("package", folder));
    }
    return f != null && f.hasFile(file);
  }


  /**
   * Handle to the package json file
   * 
   * @return
   */
  public JsonObject getNpm() {
    return npm;
  }

  /**
   *  should only use this when npm == null
   * 
   * @param npm
   */
  public void setNpm(JsonObject npm) {
    this.npm = PackageHacker.fixPackageOnLoad(npm);
  }

  /**
   * convenience method for getting the package name
   * @return
   */
  public String name() {
    return npm.asString("name");
  }

  /**
   * convenience method for getting the package id (which in NPM language is the same as the name)
   * @return
   */
  public String id() {
    return npm.asString("name");
  }

  public String date() {
    return npm.asString("date");
  }

  public String canonical() {
    return npm.asString("canonical");
  }

  /**
   * convenience method for getting the package version
   * @return
   */
  public String version() {
    return npm.asString("version");
  }

  /**
   * convenience method for getting the package fhir version
   * @return
   */
  public String fhirVersion() {
    if ("hl7.fhir.core".equals(npm.asString("name")))
      return npm.asString("version");
    else if (
        Utilities.existsInList(npm.asString("type"), "fhir.core", "fhir.examples") &&
        Utilities.startsWithInList( npm.asString("name"), "hl7.fhir.r3.", "hl7.fhir.r4.", "hl7.fhir.r4b.", "hl7.fhir.r5.", "hl7.fhir.r6.")) {
      return npm.asString("version");
    } else {
      JsonObject dep = null;
      if (npm.hasObject("dependencies")) {
        dep = npm.getJsonObject("dependencies");
        if (dep != null) {
          for (JsonProperty e : dep.getProperties()) {
            if (Utilities.existsInList(e.getName(), "hl7.fhir.r2.core", "hl7.fhir.r2b.core", "hl7.fhir.r3.core",
              "hl7.fhir.r4.core", "hl7.fhir.r4b.core", "hl7.fhir.r5.core",  "hl7.fhir.r6.core"))
              return e.getValue().asString();
            if (Utilities.existsInList(e.getName(), "hl7.fhir.core")) // while all packages are updated
              return e.getValue().asString();
          }
        }
      }
      if (npm.hasArray("fhirVersions")) {
        JsonArray e = npm.getJsonArray("fhirVersions");
        if (e.size() > 0) {
          return e.getItems().get(0).asString();
        }
      }
      if (dep != null) {
        // legacy simplifier support:
        if (dep.has("simplifier.core.r4"))
          return "4.0";
        if (dep.has("simplifier.core.r3"))
          return "3.0";
        if (dep.has("simplifier.core.r2"))
          return "2.0";
      }
      if (npm.hasArray("fhir-version-list")) { // what older packages have instead of fhirVersions
        JsonArray e = npm.getJsonArray("fhir-version-list");
        if (e.size() > 0) {
          return e.getItems().get(0).asString();
        }
      }
      throw new FHIRException("no core dependency or FHIR Version found in the Package definition for " + npm.asString("name") + "#" + npm.asString("version"));
    }
  }

  public String summary() {
    if (path != null)
      return path;
    else
      return "memory";
  }

  public boolean isType(PackageType template) {
    return template.getCode().equals(type()) || template.getOldCode().equals(type()) ;
  }

  public String type() {
    return npm.asString("type");
  }

  public String description() {
    return npm.asString("description");
  }

  public String getPath() {
    return path;
  }

  public List<String> dependencies() {
    List<String> res = new ArrayList<>();
    if (npm.has("dependencies")) {
      for (JsonProperty e : npm.getJsonObject("dependencies").getProperties()) {
        res.add(e.getName()+"#"+e.getValue().asString());
      }
    }
    return res;
  }

  public String homepage() {
    return npm.asString("homepage");
  }

  public String url() {
    return npm.asString("url");
  }


  public String title() {
    return npm.asString("title");
  }

  public String toolsVersion() {
    return npm.asString("tools-version");
  }

  public String license() {
    return npm.asString("license");
  }

  //  /**
  //   * only for use by the package manager itself
  //   * 
  //   * @param path
  //   */
  //  public void setPath(String path) {
  //    this.path = path;
  //  }

  public String getWebLocation() {
    if (npm.hasPrimitive("url")) {
      return PackageHacker.fixPackageUrl(npm.asString("url"));
    } else {
      return npm.asString("canonical");
    }
  }

  public InputStream loadResource(String type, String id) throws IOException {
    NpmPackageFolder f = folders.get("package");
    JsonArray files = f.index().getJsonArray("files");
    for (JsonElement e : files.getItems()) {
      JsonObject i = (JsonObject) e;
      if (type.equals(i.asString("resourceType")) && id.equals(i.asString("id"))) {
        return load("package", i.asString("filename"));
      }
    }
    return null;
  }

  public InputStream loadExampleResource(String type, String id) throws IOException {
    for (String folderName : EXAMPLE_FOLDERS) {
      NpmPackageFolder f = findFolder(folderName);
      if (f != null && f.index() != null) {
        JsonArray files = f.index().getJsonArray("files");
        for (JsonElement e : files.getItems()) {
          JsonObject i = (JsonObject) e;
          if (type.equals(i.asString("resourceType")) && id.equals(i.asString("id"))) {
            return load(folderName, i.asString("filename"));
          }
        }
      }
    }
    return null;
  }

  /**
   * The names of the folders that examples are found in. The package spec says 'examples', and 
   * that's what new packages are written with, but the IG publisher wrote 'example' for years 
   * (see fhir-ig-publisher#1373), so wherever we look for examples, we look in both
   */
  public static final List<String> EXAMPLE_FOLDERS = Collections.unmodifiableList(Arrays.asList("examples", "example"));

  /**
   * whether a folder (as named in getFolders() - with or without the leading 'package/') is one 
   * of the example folders
   */
  public static boolean isExampleFolder(String folderName) {
    if (folderName == null) {
      return false;
    }
    String n = folderName;
    if (n.startsWith("package/") || n.startsWith("package\\")) {
      n = n.substring(8);
    }
    return EXAMPLE_FOLDERS.contains(n);
  }

  /**
   * the names of the files in the example folder(s) - 'examples' and/or 'example' (see EXAMPLE_FOLDERS)
   */
  public List<String> listExamples() throws IOException {
    Set<String> res = new LinkedHashSet<>();
    for (String folderName : EXAMPLE_FOLDERS) {
      res.addAll(list(folderName));
    }
    return new ArrayList<>(res);
  }

  /**
   * load a file from the example folder(s) - 'examples' or 'example' (see EXAMPLE_FOLDERS)
   */
  public InputStream loadExample(String file) throws IOException {
    for (String folderName : EXAMPLE_FOLDERS) {
      if (hasFile(folderName, file)) {
        return load(folderName, file);
      }
    }
    throw new IOException("Unable to find the example "+file+" in the package "+name());
  }

  private NpmPackageFolder findFolder(String folderName) {
    NpmPackageFolder f = folders.get(folderName);
    if (f == null) {
      f = folders.get("package/"+folderName);
    }
    if (f == null) {
      f = folders.get("package\\"+folderName);
    }
    return f;
  }

  /** special case when playing around inside the package **/
  public Map<String, NpmPackageFolder> getFolders() {
    return folders;
  }

  public void save(File directory) throws IOException {
    assert !minimalMemory;
    File dir = ManagedFileAccess.file(Utilities.path(directory.getAbsolutePath(), name()));
    if (!dir.exists()) {
      FileUtilities.createDirectory(dir.getAbsolutePath());
    } else {
      FileUtilities.clearDirectory(dir.getAbsolutePath());
    }
    
    for (NpmPackageFolder folder : folders.values()) {
      String n = folder.folderName;

      File pd = ManagedFileAccess.file(Utilities.path(dir.getAbsolutePath(), n));
      if (!pd.exists()) {
        FileUtilities.createDirectory(pd.getAbsolutePath());
      }
      NpmPackageIndexBuilder indexer = new NpmPackageIndexBuilder();
      indexer.start();
      for (String s : folder.content.keySet()) {
        byte[] b = folder.content.get(s);
        indexer.seeFile(s, b);
        if (!s.equals(".index.json") && !s.equals(".index.db") && !s.equals(NpmPackageIndexBuilder.OIDS_FILENAME) && !s.equals("package.json")) {
          FileUtilities.bytesToFile(b, Utilities.path(dir.getAbsolutePath(), n, s));
        }
      }
      FileUtilities.bytesToFile(indexer.buildOids().getBytes(StandardCharsets.UTF_8), Utilities.path(dir.getAbsolutePath(), n, NpmPackageIndexBuilder.OIDS_FILENAME));
      byte[] cnt = indexer.build().getBytes(StandardCharsets.UTF_8);
      FileUtilities.bytesToFile(cnt, Utilities.path(dir.getAbsolutePath(), n, ".index.json"));
    }
    byte[] cnt = FileUtilities.stringToBytes(JsonParser.compose(npm, true));
    FileUtilities.bytesToFile(cnt, Utilities.path(dir.getAbsolutePath(), "package", "package.json"));
  }
  
  public void save(OutputStream stream) throws IOException {
    assert !minimalMemory;
    TarArchiveOutputStream tar;
//    ByteArrayOutputStream OutputStream;
//    BufferedOutputStream bufferedOutputStream;
    GzipCompressorOutputStream gzipOutputStream;

//    OutputStream = new ByteArrayOutputStream();
//    bufferedOutputStream = new BufferedOutputStream(OutputStream);
    GzipParameters gp = new GzipParameters();
    gp.setCompressionLevel(Deflater.BEST_COMPRESSION);
    gzipOutputStream = new GzipCompressorOutputStream(stream, gp);
    tar = new TarArchiveOutputStream(gzipOutputStream);


    for (NpmPackageFolder folder : folders.values()) {
      String n = folder.folderName;
      if (!"package".equals(n) && !(n.startsWith("package/") || n.startsWith("package\\"))) {
        n = "package/"+n;
      }
      NpmPackageIndexBuilder indexer = new NpmPackageIndexBuilder();
      indexer.start();
      for (String s : folder.content.keySet()) {
        byte[] b = folder.content.get(s);
        String name = n+"/"+s;
        if (b == null) {
          log.warn(name+" is null");
        } else {
          indexer.seeFile(s, b);
          if (!s.equals(".index.json") && !s.equals(".index.db") && !s.equals(NpmPackageIndexBuilder.OIDS_FILENAME) && !s.equals("package.json")) {
            TarArchiveEntry entry = new TarArchiveEntry(name);
            entry.setSize(b.length);
            tar.putArchiveEntry(entry);
            tar.write(b);
            tar.closeArchiveEntry();
          }
        }
      }
      byte[] cnt = indexer.buildOids().getBytes(StandardCharsets.UTF_8);
      TarArchiveEntry entry = new TarArchiveEntry(n+"/"+NpmPackageIndexBuilder.OIDS_FILENAME);
      entry.setSize(cnt.length);
      tar.putArchiveEntry(entry);
      tar.write(cnt);
      tar.closeArchiveEntry();
      cnt = indexer.build().getBytes(StandardCharsets.UTF_8);
      entry = new TarArchiveEntry(n+"/.index.json");
      entry.setSize(cnt.length);
      tar.putArchiveEntry(entry);
      tar.write(cnt);
      tar.closeArchiveEntry();
    }
    byte[] cnt = FileUtilities.stringToBytes(JsonParser.compose(npm, true));
    TarArchiveEntry entry = new TarArchiveEntry("package/package.json");
    entry.setSize(cnt.length);
    tar.putArchiveEntry(entry);
    tar.write(cnt);
    tar.closeArchiveEntry();

    tar.finish();
    tar.close();
    gzipOutputStream.close();
//    bufferedOutputStream.close();
//    OutputStream.close();
//    byte[] b = OutputStream.toByteArray();
//    stream.write(b);
  }

  /**
   * Keys are resource type names, values are filenames
   */
  public Map<String, List<String>> getTypes() {
    return folders.get("package").types;
  }

  public String fhirVersionList() {
    if (npm.has("fhirVersions")) {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      if (npm.hasArray("fhirVersions")) {
        for (String n : npm.getJsonArray("fhirVersions").asStrings()) {
          b.append(n);
        }
      }
      if (npm.hasPrimitive("fhirVersions")) {
        b.append(npm.asString("fhirVersions"));
      }
      return b.toString();
    } else
      return "";
  }

  public String dependencySummary() {
    if (npm.has("dependencies")) {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
      for (JsonProperty e : npm.getJsonObject("dependencies").getProperties()) {
        b.append(e.getName()+"#"+e.getValue().asString());
      }
      return b.toString();
    } else
      return "";
  }

  public void unPack(String dir) throws IOException {
    unPack (dir, false, new ArrayList<>());
  }

  public void unPackWithAppend(String dir, List<String> files) throws IOException {
    unPack (dir, true, files);
  }

  public void unPack(String dir, boolean withAppend) throws IOException {
    unPack (dir, withAppend, new ArrayList<>());
  }
  
  public void unPack(String dir, boolean withAppend, List<String> files) throws IOException {
    assert !minimalMemory;
    
    for (NpmPackageFolder folder : folders.values()) {
      String dn = folder.getFolderName();
      if (!dn.equals("package") && (dn.startsWith("package/") || dn.startsWith("package\\"))) {
        dn = dn.substring(8);
      }
      if (dn.equals("$root")) {
        dn = dir;
      } else {
         dn = Utilities.path(dir, dn);
      }
      FileUtilities.createDirectory(dn);
      for (String s : folder.listFiles()) {
        String fn = Utilities.path(dn, s);
        File f = ManagedFileAccess.file(fn);
        if (withAppend && f.getName().startsWith("_append.")) {
          String appendFn = Utilities.path(dn, s.substring(8));
          f = ManagedFileAccess.file(appendFn);
          files.add(f.getAbsolutePath());
          if (f.exists())
            FileUtilities.appendBytesToFile(folder.fetchFile(s), appendFn);        
          else
            FileUtilities.bytesToFile(folder.fetchFile(s), appendFn);        
        } else
          files.add(f.getAbsolutePath());
          FileUtilities.bytesToFile(folder.fetchFile(s), fn);
      }      
    }
  }

  public void clearFolder(String folderName) {
    NpmPackageFolder folder = folders.get(folderName);
    folder.content.clear();
    folder.types.clear();    
    folder.clearOidIndex();
  }

  public void deleteFolder(String folderName) {
    folders.remove(folderName);
  }

  public void addFile(String folderName, String name, byte[] cnt, String type) {
    assert !minimalMemory;
    
    if (!folders.containsKey(folderName)) {
      folders.put(folderName, new NpmPackageFolder(folderName));
    }
    NpmPackageFolder folder = folders.get(folderName);
    folder.content.put(name, cnt);
    folder.clearOidIndex();
    if (!folder.types.containsKey(type))
      folder.types.put(type, new ArrayList<>());
    folder.types.get(type).add(name);
    if ("package".equals(folderName) && "package.json".equals(name)) {
      try {
        npm = PackageHacker.fixPackageOnLoad(JsonParser.parseObject(cnt));
      } catch (IOException e) {
      }
    }
  }

  public void loadAllFiles() throws IOException {
    for (String folder : folders.keySet()) {
      NpmPackageFolder pf = folders.get(folder);
      String p = folder.contains("$") ? path : Utilities.path(path, folder);
      File file = ManagedFileAccess.file(p);
      if (file.exists()) {
        for (File f : file.listFiles()) {
          if (!f.isDirectory() && !isInternalExemptFile(f)) {
            pf.getContent().put(f.getName(), FileUtilities.fileToBytes(f));
          }
        }
      }
    }
  }

  public void loadAllFiles(ITransformingLoader loader) throws IOException {
    for (String folder : folders.keySet()) {
      NpmPackageFolder pf = folders.get(folder);
      String p = folder.contains("$") ? path : Utilities.path(path, folder);
      for (File f : ManagedFileAccess.file(p).listFiles()) {
        if (!f.isDirectory() && !isInternalExemptFile(f)) {
          pf.getContent().put(f.getName(), loader.load(f));
        }
      }
    }
  }

  public boolean isChangedByLoader() {
    return changedByLoader;
  }

  public boolean isCore() {
    return Utilities.existsInList(npm.asString("type"), "fhir.core", "Core");
  }

  public boolean isCoreExamples() {
    return name().startsWith("hl7.fhir.r") && name().endsWith(".examples");
  }
  
  
  public boolean isTx() {
    return npm.asString("name").startsWith("hl7.terminology");
  }

  public boolean hasCanonical(String url) throws IOException {
    if (url == null) {
      return false;
    }
    String u = url.contains("|") ?  url.substring(0, url.indexOf("|")) : url;
    String v = url.contains("|") ?  url.substring(url.indexOf("|")+1) : null;
    NpmPackageFolder folder = folders.get("package");
    if (folder != null) {
      for (JsonObject o : folder.index().getJsonObjects("files")) {
        if (u.equals(o.asString("url"))) {
          if (v == null || v.equals(o.asString("version"))) {
            return true;
          }
        }
      }
    }
    return false;
  }

  public boolean canLazyLoad() throws IOException {
    for (NpmPackageFolder folder : folders.values()) {
      if (folder.folder == null) {        
        return false;
      }
    }
    if (Utilities.existsInList(name(), "fhir.test.data.r2", "fhir.test.data.r3", "fhir.test.data.r4", "fhir.tx.support.r2", "fhir.tx.support.r3", "fhir.tx.support.r4", "us.nlm.vsac")) {
      return true;
    }
    if (npm.asBoolean("lazy-load")) {
      return true;
    }
    return hasFile("other", "spec.internals") || folders.get("package").cachedIndex != null;
  }

  public boolean isNotForPublication() {
    return npm.asBoolean("notForPublication");
 }

  public InputStream load(PackageResourceInformation p) throws IOException {
    if (p.filename.startsWith("@")) {
      String[] pl = p.filename.substring(1).split("\\/");
      return new ByteArrayInputStream(folders.get(pl[0]).content.get(pl[1]));
    } else {
      return ManagedFileAccess.inStream(p.filename);
    }
  }

  public Date dateAsDate() {
    try {
      String d = date();
      if (d == null) {
        switch (name()) {
        case "hl7.fhir.r2.core":  d = "20151024000000"; break;
        case "hl7.fhir.r2b.core": d = "20160330000000"; break;
        case "hl7.fhir.r3.core":  d = "20191024000000"; break;
        case "hl7.fhir.r4.core":  d = "20191030000000"; break;
        case "hl7.fhir.r4b.core": d = "202112200000000"; break;
        case "hl7.fhir.r5.core":  d = "20211219000000"; break;
        default:
          return new Date();
        }
      }
      return new SimpleDateFormat("yyyyMMddHHmmss").parse(d);
    } catch (ParseException e) {
      // this really really shouldn't happen
      return new Date();
    }
  }

  public static NpmPackage fromUrl(String source) throws IOException {
    HTTPResult res = ManagedWebAccess.get(Arrays.asList("npm-package", "fhir-package"), source+"?nocache=" + System.currentTimeMillis());
    res.checkThrowException();
    return fromPackage(new ByteArrayInputStream(res.getContent()));
  }

  @Override
  public String toString() {
    return "NpmPackage "+name()+"#"+version()+" [path=" + path + "]";
  }

  public String getFilePath(String d) throws IOException {
    return Utilities.path(path, "package", d);
  }

  public boolean isMinimalMemory() {
    return minimalMemory;
  }

  public int getSize() {
    return size;
  }

  public void setSize(int size) {
    this.size = size;
  }

  public boolean isWarned() {
    return warned;
  }

  public void setWarned(boolean warned) {
    this.warned = warned;
  }

  public String vid() {
    return id()+"#"+version();
  }

  /**
   * The default limit on the total decompressed size of a package being loaded, in bytes
   * (0 = no limit). It is {@link #DEFAULT_MAX_LOAD_SIZE} (1.5 GB) unless it is changed; it guards
   * against decompression bombs, so only set it to 0 where every package is trusted. Applies to packages
   * loaded after it is set; can be overridden per package instance (see
   * {@link #fromPackage(InputStream, String, boolean, long)})
   */
  public static long getDefaultMaxLoadSize() {
    return defaultMaxLoadSize;
  }

  public static void setDefaultMaxLoadSize(long value) {
    defaultMaxLoadSize = value;
  }

  /**
   * The limit on the total decompressed size of this package when it is loaded, in bytes
   * (0 = no limit). Initialised from {@link #getDefaultMaxLoadSize()}; only relevant if
   * set before the package content is read
   */
  public long getMaxLoadSize() {
    return maxLoadSize;
  }

  public void setMaxLoadSize(long maxLoadSize) {
    this.maxLoadSize = maxLoadSize;
  }

  public static boolean isLoadCustomResources() {
    return loadCustomResources;
  }

  public static void setLoadCustomResources(boolean loadCustomResources) {
    NpmPackage.loadCustomResources = loadCustomResources;
  }

  public LocalDate dateAsLocalDate() {
    String date = date();
    String d = date.substring(0, 4)+"-"+date.substring(4, 6)+"-"+date.substring(6, 8);
    return LocalDate.parse(d);
  }

}