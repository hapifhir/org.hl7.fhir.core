
  /**
   * Read-only access to the extensions, for code that only searches them. Unlike
   * getExtensionList() this does not create (and store) an empty BaseList when there are none,
   * which both allocates and mutates elements that callers treat as read-only.
   */
  public List<Extension> getExtensionsForRead() {
    return this.extensionList == null ? java.util.Collections.<Extension>emptyList() : this.extensionList;
  }
 @Override
  public String getIdBase() {
    return getId();
  }
  
  @Override
  public void setIdBase(String value) {
    setId(value);
  }
  
  public void addExtension(String url, DataType value) {
    checkNotFrozen();
    if (disallowExtensions)
      throw new Error("Extensions are not allowed in this context");
    Extension ex = new Extension();
    ex.setUrl(url);
    ex.setValue(value);
    getExtensionList().add(ex);    
  }

 
  /**
   * Returns an extension if one (and only one) matches the given URL.
   * 
   * Note: BackbdoneElements override this to look in matching Modifier Extensions too
   * 
   * @param theUrl The URL. Must not be blank or null.
   * @return the matching extension, or null
   */
   public Extension getExtensionByUrl(String theUrl) {
     org.apache.commons.lang3.Validate.notBlank(theUrl, "theUrl must not be blank or null");
     ArrayList<Extension> retVal = new ArrayList<Extension>();
     for (Extension next : getExtensionsForRead()) {
       if (theUrl.equals(next.getUrl())) {
         retVal.add(next);
       }
     }
     if (retVal.size() == 0)
       return null;
     else {
       org.apache.commons.lang3.Validate.isTrue(retVal.size() == 1, "Url "+theUrl+" must have only one match");
       return retVal.get(0);
     }
   }
  
   /**
    * Remove any extensions that match (by given URL).
    * 
    * Note: BackbdoneElements override this to remove from Modifier Extensions too
    * 
    * @param theUrl The URL. Must not be blank or null.
    */
   public void removeExtension(String theUrl) {
     checkNotFrozen();
     for (int i = getExtensionList().size()-1; i >= 0; i--) {
       if (theUrl.equals(getExtensionList().get(i).getUrl()))
         getExtensionList().remove(i);
     }
   }
   
   /**
    * This is used in the FHIRPath engine to record that no extensions are allowed for this item in the context in which it is used.
    * todo: enforce this....
    */
    private boolean disallowExtensions;

    public boolean isDisallowExtensions() {
      return disallowExtensions;
    }

    public Element setDisallowExtensions(boolean disallowExtensions) {
      checkNotFrozen();
      this.disallowExtensions = disallowExtensions;
      return this;
    }

    public Element noExtensions() {
      checkNotFrozen();
      this.disallowExtensions = true;
      return this;
    }
  
   /**
    * Returns an unmodifiable list containing all extensions on this element which 
    * match the given URL.
    * 
    * Note: BackbdoneElements override this to add matching Modifier Extensions too
    * 
    * @param theUrl The URL. Must not be blank or null.
    * @return an unmodifiable list containing all extensions on this element which match the given URL
    */
   public List<Extension> getExtensionsByUrl(String theUrl) {
     if (theUrl == null) {
       throw new NullPointerException("theUrl must not be null");
     } else if (theUrl.length() == 0) {
       throw new IllegalArgumentException("theUrl must not be empty");
     }
     ArrayList<Extension> retVal = new ArrayList<>();
     for (Extension next : getExtensionsForRead()) {
       if (theUrl.equals(next.getUrl())) {
         retVal.add(next);
       }
     }
     return java.util.Collections.unmodifiableList(retVal);
   }
   
   /**
    * Returns an true if this element has an extension that matchs the given URL.
    * 
    * Note: BackbdoneElements override this to check Modifier Extensions too
    * 
    * @param theUrl The URL. Must not be blank or null.
    */
   /**
    * Returns an extension if one (and only one) matches one of the given URLs.
    * 
    * Note: BackboneElements override this to look in matching Modifier Extensions too
    * 
    * @param theUrls One or more URLs to match. Must not be blank or null.
    * @return the matching extension, or null
    */
   public Extension getExtensionByUrl(String... theUrls) {
     ArrayList<Extension> retVal = new ArrayList<Extension>();
     for (Extension next : getExtensionsForRead()) {
       if (Utilities.existsInList(next.getUrl(), theUrls)) {
         retVal.add(next);
       }
     }
     if (retVal.size() == 0)
       return null;
     else {
       org.apache.commons.lang3.Validate.isTrue(retVal.size() == 1, "Url "+String.join(",", theUrls)+" must have only one match");
       return retVal.get(0);
     }
   }

   /**
    * Returns true if this element has an extension that matches one of the given URLs.
    * 
    * Note: BackboneElements override this to check Modifier Extensions too
    */
   public boolean hasExtension(String... theUrls) {
     for (Extension next : getExtensionsForRead()) {
       if (Utilities.existsInList(next.getUrl(), theUrls)) {
         return true;
       }
     }
     return false;
   }

   /**
    * Returns true if this element has the given extension (by deep comparison)
    */
   public boolean hasExtension(Extension ext) {
     if (hasExtension()) {
       for (Extension t : getExtensionList()) {
         if (Base.compareDeep(t, ext, false)) {
           return true;
         }
       }
     }
     return false;
   }

   /**
    * Returns the value as a string of the first extension found for any of the given URLs (in the order given)
    */
   public String getExtensionString(String... theUrls) throws FHIRException {
     // Select ordinary extensions only; hasExtension can also match modifiers.
     for (String url : theUrls) {
       for (Extension next : getExtensionsForRead()) {
         if (url.equals(next.getUrl())) {
           return getExtensionString(url);
         }
       }
     }
     return null;
   }

   public boolean hasExtension(String theUrl) {
     for (Extension next : getExtensionsForRead()) {
       if (theUrl.equals(next.getUrl())) {
         return true;
       }
     }
     return false;
   }

   /**
    * Returns the value as a string if this element has only one extension that matches the given URL, and that can be converted to a string.
    * 
    * Note: BackbdoneElements override this to check Modifier Extensions too
    * 
    * @param theUrl The URL. Must not be blank or null.
    */

   /**
    * The single extension matching the URL, or null if there is none. Scans in place rather
    * than building a list, because getExtensionString is on hot paths (getWorkingCode calls it
    * for every FHIRPath System.* type reference). Subclasses that also expose modifier
    * extensions override this alongside getExtensionsByUrl.
    */
   protected Extension getSingleExtensionByUrl(String theUrl) throws FHIRException {
     if (theUrl == null) {
       throw new NullPointerException("theUrl must not be null");
     } else if (theUrl.length() == 0) {
       throw new IllegalArgumentException("theUrl must not be empty");
     }
     return soleExtension(getExtensionsForRead(), theUrl, null);
   }

   /**
    * @param found an extension already matched by a caller scanning another list, or null
    */
   protected static Extension soleExtension(List<Extension> list, String theUrl, Extension found) throws FHIRException {
     for (Extension next : list) {
       if (theUrl.equals(next.getUrl())) {
         if (found != null) {
           throw new FHIRException("Multiple matching extensions found for extension '"+theUrl+"'");
         }
         found = next;
       }
     }
     return found;
   }

   public String getExtensionString(String theUrl) throws FHIRException {
     Extension ext = getSingleExtensionByUrl(theUrl);
     if (ext == null)
       return null;
     if (ext.getValue() == null) // an extension with only an id or extensions of its own
       return null;
     if (!ext.getValue().isPrimitive())
       throw new FHIRException("Extension '"+theUrl+"' could not be converted to a string");
     return ext.getValue().primitiveValue();
   }


  public StandardsStatus getStandardsStatus() {
    return ExtensionUtilities.getStandardsStatus(this);
  }

   public FhirPublication getFHIRPublicationVersion() {
     return FhirPublication.R6;
   }


   public void copyExtensions(org.hl7.fhir.model.core.Element src, String... urls) {
     for (Extension e : src.getExtensionList()) {
       if (Utilities.existsInList(e.getUrl(), urls)) {
         addExtension(e.copy(Base.COPY_DATA));
       }
     }
   }

   public void copyNewExtensions(org.hl7.fhir.model.core.Element src, String... urls) {
     for (Extension e : src.getExtensionList()) {
       if (Utilities.existsInList(e.getUrl(), urls)) {
         boolean exists = false;
         for (Extension next : getExtensionsForRead()) {
           if (e.getUrl().equals(next.getUrl())) {
             exists = true;
             break;
           }
         }
         if (!exists) {
           addExtension(e.copy(Base.COPY_DATA));
         }
       }
     }
   }

   

  // required to implement the HAPI cross-version interface IBaseHasExtensions (fixed method name)
  @Override
  public List<Extension> getExtension() {
    return getExtensionList();
  }

   public List<Extension> getExtensionsByUrl(String... theUrls) {
     ArrayList<Extension> retVal = new ArrayList<>();

     for (Extension next : getExtensionsForRead()) {
       if (Utilities.existsInList(next.getUrl(), theUrls)) {
         retVal.add(next);
       }
     }
     return java.util.Collections.unmodifiableList(retVal);
   }


  public Base getExtensionValue(String... theUrls) {

    for (Extension next : getExtensionsForRead()) {
      if (Utilities.existsInList(next.getUrl(), theUrls)) {
        return next.getValue();
      }
    }
    return null;
  }


  public void setStandardsStatus(StandardsStatus status, String thisVersion) {
    ExtensionUtilities.setStandardsStatus(this, status, null, thisVersion);
  }
