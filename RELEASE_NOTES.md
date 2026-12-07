## Validator Changes

* Performance: `resolve()` in FHIRPath expressions fetches each resource it finds once per validation (through the fetch cache of the validation, like references), and `ValidationEngine.fetch()` keeps the last 100 resources of the context it converted to the element model (`setFetchCacheMaxSize()`, 0 to keep none) and returns a copy on each call, instead of converting the resource (compose to JSON and parse) every time
* Performance: the OID registry (`oidregistry.csv`) is loaded once, instead of for every `InstanceValidator`; the shared registry is unmodifiable

## Other code changes

* Performance: the serialisers (JSON, XML, RDF) check the model context of the resource or type they compose (`Base.checkModelContext`), instead of walking the whole tree on every compose (`assertModelContext`); the whole tree is checked with an `assert` (`hasConsistentModelContext`), in the test suites
* Version conversion: a `ValueSet.expansion.property` without a `uri` no longer becomes a `uri` sub-extension with no value in R4 and R4B (ext-1), and converting such an extension, as earlier releases wrote it, from R4 to R5+ no longer fails with a NullPointerException
