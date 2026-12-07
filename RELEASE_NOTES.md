## Validator Changes

* Performance: `resolve()` in FHIRPath expressions fetches each resource it finds once per validation (through the fetch cache of the validation, like references), and `ValidationEngine.fetch()` keeps the last 100 resources of the context it converted to the element model (`setFetchCacheMaxSize()`, 0 to keep none) and returns a copy on each call, instead of converting the resource (compose to JSON and parse) every time
* Performance: the OID registry (`oidregistry.csv`) is loaded once, instead of for every `InstanceValidator`; the shared registry is unmodifiable
* ViewDefinition: check `resource` against each declared `fhirVersion` rather than the version the validator is running on, and accept a logical model named by the canonical URL of its StructureDefinition (#2873)

## Other code changes

* Performance: the serialisers (JSON, XML, RDF) check the model context of the resource or type they compose (`Base.checkModelContext`), instead of walking the whole tree on every compose (`assertModelContext`); the whole tree is checked with an `assert` (`hasConsistentModelContext`), in the test suites
* SQL on FHIR Runner and Validator (R4, R5 and R6): support views over a logical model named by the canonical URL of its StructureDefinition (#2873)
