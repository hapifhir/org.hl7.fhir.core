# R5 and R6 publication regressions

These six examples come from [FHIR/fhir-test-cases#354](https://github.com/FHIR/fhir-test-cases/pull/354) at `dd3ccd26c860a5c6ed4074f722c0f6687948930b`. They run with the currently pinned test-cases jar.

The Requirements snapshots use the FHIR tools extensions for actor keys, statement actors, categories and SHALL NOT. Imports and partOf retain their structured R6 extensions. The Bundle snapshot carries an R5 signature on R6 meta, following the R4 converter, and restores it on return.

For the full suite, set `FHIR-TEST-CASES` to a checkout containing `conversion/roundtrip50_N` and run `RoundTrip50_NTest`. The local converted snapshots and returned Bundle take precedence over the draft expectations. Every round trip also compares the returned resource directly with its source. Remove the local fixtures and fallback once the pinned test-cases release includes these corrections.
