package org.hl7.fhir.standalone.terminology.utilities;

import org.apache.commons.collections4.map.PassiveExpiringMap;

import java.util.concurrent.TimeUnit;


/**
 * A capabilities cache whose entries expire. Synchronized: the worker context's threads use it at once, and a
 * PassiveExpiringMap isn't thread safe - even a read changes it, as it removes the entries that have expired. An entry
 * can expire between containsKey() and get(), so a caller that wants the entry should get() it and check for null
 */
public class CommonsTerminologyCapabilitiesCache<V> implements TerminologyCapabilitiesCache<V>{

  private final PassiveExpiringMap<String, V> cache;

  public CommonsTerminologyCapabilitiesCache(long timeToLive, TimeUnit timeUnit) {
    cache = new PassiveExpiringMap<>(timeToLive, timeUnit);
  }

  @Override
  public synchronized boolean containsKey(String key) {
    return cache.containsKey(key);
  }

  @Override
  public synchronized V get(String key) {
    return cache.get(key);
  }

  @Override
  public synchronized V put(String key, V value) {
    return cache.put(key, value);
  }
}
