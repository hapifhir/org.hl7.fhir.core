## Warning

This code is experimental, and subject to further changes as 
R6 itself is developed, and as we start to test and work with
this code. 

## Thread Safety

This module is thread safe, and is maintained that way: once a worker context has been sealed
(`BaseWorkerContext.seal()`), any number of threads can use it at once. This is new, and still being
bedded down. If something goes wrong when several threads use a context, treat it as a bug, and report it.

What that depends on:

* **Set up first, then share.** Until it's sealed, a context is for one thread. That's when to load packages,
  set the locale and the terminology server, and change resources. Sealing generates the missing snapshots and
  freezes what's loaded. After that, the configuration can't be changed. There are a few exceptions, such as the
  expansion parameters and whether there's a terminology server.
* **What a sealed context hands out is frozen.** Copy a resource to change it. A package, or a set of resources
  that depend on each other, can still be added, and other threads see all of it or none of it.
* **A copy of a sealed context isn't sealed.** It's for one thread until it's sealed too.

When changing code in this module:

* Guard shared state. Publish what's worked out once it's finished, not while it's being filled.
* Never hold a lock while doing something slow: loading a resource, asking a server, or generating a snapshot.
  Find what you need under the lock, let go, then load it (see `lock` in `BaseWorkerContext`).
* Keep an analysis with `storeAnalysis(class, analysis, version)`, with the definitions version from before
  you started working it out.
* Don't add static settings that can be changed: several contexts can be in use in one process.
* Test it with more than one thread (see `ContextLockTests` and `WorkerContextConcurrencyTests`).

The model and the code that works on it (`org.hl7.fhir.model` and `org.hl7.fhir.services`) are expected to be
thread safe too. See "Thread Safety" in the top level README.md. Problems that are known and not fixed yet are in
[known-threading-issues.md](known-threading-issues.md).
