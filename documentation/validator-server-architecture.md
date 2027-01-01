# Validator server architecture (proposed)

How a multi-user validation server is proposed to be built around the thread-safe R6 worker context. The context classes exist
(`org.hl7.fhir.standalone.server`); nothing uses them yet. The server that exists now is described in
[validator-server.md](validator-server.md): it has one engine, and handles one request at a time.

The server is an API only. The web UI moves elsewhere, probably to FHIRsmith.

## The request

A client asks for one resource, or a batch of resources, to be validated. Either way the request has:

| Part | Where it goes |
| --- | --- |
| FHIR version | chooses the `ServerBaseContext` |
| package list | the context |
| language, expansion parameters | the context (`ServerContextSettings`) |
| other validation options | the session (`ValidatorSettings`) |
| profiles | each call to `validate()` |

Everything in a batch is validated with the same packages, settings and profiles.

## The parts

| Part | Lifetime | Shared by | What it is |
| --- | --- | --- | --- |
| `ServerPackageManager` | server | everything | Loaded packages: frozen, with snapshots. Preloaded ones stay; others are unloaded when over a size limit and not in use |
| `ServerBaseContext` | server | everything for one FHIR version | The core definitions, terminology servers and cache. Worker contexts are made from it |
| `ServerContextCache` | server | everything | The open worker contexts. Hands out leases, limits how many there are, and closes the least used when memory is short |
| `ServerWorkerContext` | until the cache closes it | requests with the same version, packages, language and expansion parameters | A sealed context. If only the language or expansion parameters differ, it's copied from one that's open |
| `InstanceValidator` | request | the threads of the request | Made on the leased context, given its services (fetcher, policy advisor), then sealed |
| `ValidatorSession` | request | the threads of the request | The settings, and what has been fetched and looked up |
| `ValidationFrame` | one resource | nothing: one thread | The messages and working state of one call to `validate()` |

Nothing that belongs to a request is kept on anything that lives longer than the request.

## Handling a request

1. Parse the request, and acquire a lease on a context. If all the contexts stay in use for too long, this fails with a
   `BusyException`: return 503.
2. Find the profiles in the context. If one isn't there, return a 4xx.
3. Make the validator, seal it, and make the session.
4. Validate (below).
5. Close the session, then the lease, whatever happened.

```java
try (ServerContextCache.Lease lease = cache.acquire(base, packages, contextSettings)) {
  InstanceValidator validator = makeValidator(lease.getContext()); // with its services, and sealed
  ValidatorSession session = new ValidatorSession(validatorSettings);
  try {
    // one frame for each resource
  } finally {
    session.close();
  }
}
```

**A single resource:** one validator, one session and one frame, on the request's own thread. The response is an
`OperationOutcome`.

**A batch:** one validator and one session, with a frame and a thread for each resource. The response is a `Bundle` of
`OperationOutcome` resources, in the order of the request.

The resources in a batch can refer to each other. So that what resolves doesn't depend on which thread gets there first,
they're all loaded before any of them is validated:

1. Parse every resource. If two have the same type and id, refuse the whole batch with a 4xx that says which: a reference
   to them could resolve to either.
2. Put each one that has an id into the session's fetch cache, as `Type/id`: where the validator looks for the target of a
   reference before it asks the fetcher.
3. Start the threads. Each validates the element tree that was parsed in step 1, and doesn't parse it again: the
   validator puts what it validates into the cache too, and this way that changes nothing.

Only a reference that is exactly `Type/id` finds its target like this, and only where the validator follows references:
the policy advisor decides that.

- The lease and session are closed once every thread has finished, including when one fails or the client has gone.
- If a resource can't be validated (it can't be parsed, say), its own outcome says so. The others are still validated,
  but references to it don't resolve.
- How many threads run at once, over all requests, is a server setting. The others wait their turn.
- A thread in a batch doesn't acquire a context: it uses the one that the request has. Acquiring a second while holding
  one could leave requests waiting for each other.

## Rules for thread safety

- The context is sealed, then the validator, before any other thread starts.
- The settings don't change once the session is in use.
- The fetcher and policy advisor are called from every thread, so they have to be thread safe.
  `StandAloneValidatorFetcher` isn't, and it loads packages into its engine's context. The server needs its own.
- No service adds anything to a context: other requests are using it.

## To be decided

1. **Status warnings in a batch.** By default a warning such as "depends on a deprecated definition" is given once in a
   session, so only one of the outcomes would have it, and which one varies. Turning `statusWarningsOncePerSession` off
   gives each outcome its own.
2. **How a batch is submitted.** A `Bundle` can itself be the resource to validate, so a batch needs its own endpoint or
   wrapper.
3. **Packages found to be needed during validation.** The context can't change, so the likely answer is to stop, release
   it, and start again with the package added to the list.
4. **Reusing validators.** What it costs to make one for each request hasn't been measured. If it's too much, one could be
   kept with each context, but then its services couldn't belong to a request.
5. **The other operations** (FHIRPath, snapshots, narrative, conversion...). They can lease a context in the same way.
   `/loadIG`, which changes what every later request sees, is replaced by the package list.
6. **Limits** on request size, batch size and time. Who may use the server is left to the front end.

## Before it can go live

- Test leases and copies against a live terminology server: sharing the connections, and releasing them.
- Write a fetcher and policy advisor that are thread safe.
- Run batches with the same resources, some of which refer to each other, on one thread and on many, and check that the
  outcomes are the same.
