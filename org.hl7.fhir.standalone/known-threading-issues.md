# Known threading issues

Problems that have been found and not fixed yet, where code that's meant to be thread safe isn't. When you find one that
isn't going to be fixed straight away, describe it here: where it is, how it's shared, what goes wrong, and how to fix it.

See "Thread Safety" in readme.md for what this module, `org.hl7.fhir.services` and `org.hl7.fhir.model` are expected
to guarantee.

## 1. A set that can't all be added is left partly added

- **Where:** `BaseWorkerContext.addAsSet()`, which adds a package, or a set of resources, to a sealed context.
- **The problem:** the set is added holding the lock, so that no one sees part of it. But if one of the resources is
  refused part way through (a duplicate, in a context that doesn't allow them), the ones before it stay, and other threads
  then see part of the set.
- **How to fix it:** check that the whole set can be added before adding any of it (as
  `CanonicalResourceManager.seeAll()` does), or drop what was added.

## 2. Two caches that use one folder can lose each other's entries

- **Where:** `TerminologyCache`: `servers.ini`, `vs-externals.json` and `cs-externals.json`.
- **The problem:** each cache writes these from what it has in memory. Two caches on the same folder, in one process or
  in two, don't know what the other has added, so one can drop the other's entries, or give two servers the same id.
  Copies of a context aren't affected, since they share one cache.
- **How to avoid it:** use one cache for a folder, and share it between contexts (`initTxCache(TerminologyCache)`).

## 3. Some settings are static

- **Where:** `BaseWorkerContext.allowedToIterateTerminologyResources`, `TerminologyCache.maxCacheSize` and
  `cacheErrors`, and `TerminologyClientContext.allowNonConformantServers`, `canAllowNonConformantServers` and
  `canUseCacheId`.
- **The problem:** they apply to every context in the process, and some aren't volatile, so a change may not be seen by
  threads that are already running.
- **How to avoid it:** set them once, before any context is shared. To fix it, make them settings of the object they
  are about, as was done for `TerminologyCache.noCaching`.

## Fixed

`ContextUtilities.allStructures()`, which filled its list as it went, and `ContextUtilities.oidCache`, a plain `HashMap`,
were listed here. Both are fixed in the R6 code (see `StructureDefinitionUtilities.allStructures()` and `OIDServices`). The
R5 code still has both, and keeps them: it's for a single thread.
