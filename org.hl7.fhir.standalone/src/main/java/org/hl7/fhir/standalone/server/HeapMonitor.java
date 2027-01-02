package org.hl7.fhir.standalone.server;

import lombok.extern.slf4j.Slf4j;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.function.Supplier;

/**
 * Says whether the heap is getting full, going by what was left in the old generation after it was last garbage
 * collected. How much of the heap is in use at any other time says little: most of that can be garbage.
 *
 * So letting go of something doesn't show until the next collection. To act on the same measurement again before then
 * would be to let go of more and more for no reason, so each measurement is reported once.
 *
 * Thread safe
 */
@Slf4j
class HeapMonitor {

  enum Reading {
    /** there has been no new measurement since the last time */
    NOTHING_NEW,
    OK,
    PRESSURE
  }

  private final double threshold;
  private final Supplier<MemoryUsage> afterCollection;
  private long last = -1;

  /**
   * @param threshold how much of the heap can still be in use after a collection before that's pressure: 0 to 1
   */
  HeapMonitor(double threshold) {
    this(threshold, oldGeneration());
  }

  /** @param afterCollection the use after the last collection, or null if it's not known */
  HeapMonitor(double threshold, Supplier<MemoryUsage> afterCollection) {
    if (!(threshold > 0 && threshold < 1)) {
      throw new IllegalArgumentException("The threshold is a fraction of the heap, not " + threshold);
    }
    this.threshold = threshold;
    this.afterCollection = afterCollection;
  }

  private static Supplier<MemoryUsage> oldGeneration() {
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      // of the pools in the heap, only the old generation (whatever the collector calls it) supports a usage threshold
      if (pool.getType() == MemoryType.HEAP && pool.isUsageThresholdSupported() && pool.getCollectionUsage() != null) {
        return pool::getCollectionUsage;
      }
    }
    log.warn("This garbage collector doesn't say how full the heap is, so contexts won't be closed when memory is short");
    return () -> null;
  }

  synchronized Reading read() {
    MemoryUsage usage = afterCollection.get();
    if (usage == null || usage.getUsed() == 0 || usage.getUsed() == last) { // 0: there hasn't been a collection
      return Reading.NOTHING_NEW;
    }
    last = usage.getUsed();
    long max = usage.getMax() > 0 ? usage.getMax() : Runtime.getRuntime().maxMemory();
    return last > max * threshold ? Reading.PRESSURE : Reading.OK;
  }
}
