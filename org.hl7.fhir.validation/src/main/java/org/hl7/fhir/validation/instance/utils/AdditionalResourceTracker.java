package org.hl7.fhir.validation.instance.utils;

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

import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The approved additional resources from the ig-registry: resource type names that are legal even though they are not
 * defined in the base specification. A validator has one of these, shared by every call on it.
 *
 * The registry is read from the network the first time it's needed, once, whether or not that works: if it can't be
 * read, nothing is known for the life of the tracker, and the caller can't tell whether an unknown type is a valid
 * additional resource. The tracker also remembers whether that has been reported, so that it's reported once.
 *
 * Thread safe: threads that ask while the registry is being read wait for the one that is reading it, and they all
 * get the same answer.
 */
public class AdditionalResourceTracker {

  public static final String REGISTRY = "https://fhir.github.io/ig-registry/additional-resources.json";

  /** what reading the registry came to: the names, or null if it couldn't be read. Never changed once made */
  private static class Outcome {
    private final Set<String> names;

    private Outcome(Set<String> names) {
      this.names = names;
    }
  }

  private final Object lock = new Object();
  private volatile Outcome outcome; // null until the registry has been tried
  private final AtomicBoolean warned = new AtomicBoolean(false);

  /**
   * @return whether the registry could be read. Reads it, if it hasn't been tried yet
   */
  public boolean isAvailable() {
    return outcome().names != null;
  }

  /**
   * @return whether the name is an approved additional resource. false if the registry couldn't be read (see
   *   isAvailable()). Reads the registry, if it hasn't been tried yet
   */
  public boolean isApproved(String name) {
    Set<String> names = outcome().names;
    return names != null && names.contains(name);
  }

  /**
   * For reporting that the registry couldn't be read, once for the life of the tracker
   *
   * @return true the first time this is called, on whatever thread, and false every time after that
   */
  public boolean firstWarning() {
    return warned.compareAndSet(false, true);
  }

  private Outcome outcome() {
    Outcome o = outcome;
    if (o == null) {
      synchronized (lock) {
        o = outcome;
        if (o == null) {
          o = new Outcome(load());
          outcome = o;
        }
      }
    }
    return o;
  }

  /** the names in the registry, or null if it can't be read */
  private Set<String> load() {
    try {
      JsonObject json = JsonParser.parseObjectFromUrl(REGISTRY);
      Set<String> names = new HashSet<>();
      for (JsonObject concept : json.getJsonObjects("concept")) {
        if (concept.has("code")) {
          names.add(concept.asString("code"));
        }
      }
      return Collections.unmodifiableSet(names);
    } catch (Exception ex) {
      return null;
    }
  }
}
