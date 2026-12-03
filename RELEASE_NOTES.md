## Validator Changes

* Fix NullPointerException when an advisor file is used together with `-disable-default-resource-fetcher`
* Terminology: value set filters on `notSelectable`, `status`, `inactive` and `deprecated` work whether or not the code system declares these properties (unless it uses one of those codes for a property of its own). `$expand`, `$validate-code` and the filters all use one set of rules for whether a concept is inactive or deprecated, and what its status is; these look at every property, so property order no longer matters. `not-in` is no longer treated as `in`, and `exists` is supported on the code system's own properties
* Terminology: code systems that aren't case sensitive - a value set may list a code, or name it in a filter, in a different case from the code system, and a code may be validated in a different case. The expansion uses the code system's case
* Terminology: `system-version` or `force-system-version` given twice for one code system with different versions is now an error (FHIRsmith #456)
* Terminology: a Coding with a system but no code is reported as "No code provided", instead of as an unknown code system, unless the system is a value set or other resource (#2894)
* Terminology: expansion and validation skip parameters, extensions and `alternateCode` properties that have no value, instead of failing with a NullPointerException (#2903, #2909)
* SNOMED CT medication codes: product name concepts (e.g. AMT v4 trade products) are accepted as Medication / MedicationStatement codes, and `SCT_MEDICATION_WRONG` is now a warning, not an error
* Bundle: the fullUrl / id / canonical issues are reported at the entry they are about, not at `entry[0]`
* MeasureReport: when the Measure group has a linkId, the group is matched by linkId; group ids are only compared when it doesn't, and an id mismatch has its own message (#2912)
* Parameters: a `Parameters.parameter` without a name no longer stops validation (#2890)
* FHIRPath: `extension()` is typed as a collection, not a singleton, in every version - this may raise new warnings on invariants that treat `extension('x')` as a single item. Also fix the type names of specialised primitives (`System.String`), restricting reference targets when there's no target list, and `extension()` with a url that isn't a constant
* FHIRPath `htmlChecks()` (txt-1): a `p` may only contain inline content - the check never applied before, so narratives with a `p`, table, list etc. inside a `p` now fail txt-1. `br`, `tt`, `dfn` and `bdo` are allowed as inline content. OperationDefinition narrative no longer puts a `pre` inside a `p`
* Snapshot generation: handle types that refer to themselves, such as a logical model with an element of its own type (#2895)
* TxTester: scrub the OperationOutcome of a `CodeSystem/$validate-code` error, as is already done for every other operation (`diagnostics` is ignored, as the tx-ecosystem IG says)

## Other code changes

* stop comparing every new validation message with all earlier ones when merging and de-duplicating messages - on large bundles this was about half the validation time (#2911)
* Validation performance: precompile the date / time / url / whitespace patterns, and only run the FHIRPath re-parse check in debug mode
* Consent narrative (R4): no synthetic root row (always "permit") when the root provision has a type, which is the decision of the consent; show R4 dateTime in the summary
* Terminology client: an `$expand` of a value set the server's cache (cache-id) already has - sent by an earlier `$expand` or `$validate-code` - names it by url and version instead of sending it again, as `$validate-code` already did. A server may refuse a big value set sent again (FHIRsmith: `cacheResendMaxConcepts`)
* R4 <-> R6 convertors (conv40_N): elements are converted with their own ids and extensions across datatypes and resources; enumerations decide which codes they can hold without catching exceptions; a resource in an R4 extension fails clearly; add the round-trip test manifest. Add DeviceDefinition to the R4 / R5 <-> R6 resource convertors (#2861)
* ManagedFileAccess: add `isLimitedToAllowedPaths()` and `addAllowedPath(s)` (which widen an existing limit), and make `setAllowedPaths` synchronized
* RenderingContext: add `setAnchors` (r5 and R6) so a host can track the anchors a rendering took (#2868)
* Rendering: references that resolve to a web location with no resource no longer fail in DiagnosticReport, Requirements and resource rendering; Questionnaire `answerValueSet` is only rendered when it has a value
* Accept-Language: entries a server can't read are dropped (RFC 9110), with a syntax check for language tags (RFC 5646)
* Turtle: parse empty string literals (`""` and `''`) and long literals that start with quotes (#2906, #2908)
* OIDUtilities: fix the ICD-9-CM and NCI Thesaurus entries in the OID-URI mapping (#2905)
* JsonObject.asInstant: read the month of a date, not the minutes (#2897)
* JsonCreatorDirect (R4B): writing a value when no object or array is open no longer fails
* StandardsStatus.WITHDRAWN.toCode() returns `withdrawn`, not `Withdrawn`; fix `hh` / `mm` date pattern mistakes
* Tests: validator test cases are read as suites (fhir-test-cases 1.9.0), and new tests that terminology clients only send a server's credentials to that server
