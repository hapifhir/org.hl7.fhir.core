## Validator Changes

* Many fixes from a systematic review of the validator (347 reported issues). The main groups:
* Profiles: the binding and target profiles of a CodeableReference are checked; all the profiles of a type in a choice apply; backbone elements below a contentReference are validated under a profile; a profile in meta.profile for another resource type is an error; imposed profiles are followed all the way
* Fixed values, patterns and slicing: corrected matching for decimals, dates, choices and extensions, and for slices with no discriminator
* References and Bundles: versioned and conditional references, contained resources, fullUrl rules, request vs resource in transactions and batches (operations excepted), link relations as warnings, document subjects
* Data types: whitespace-only values, base64, time fractions, maxLength for all primitives, type-level regexes, dates that are not in the calendar, element ids
* Terminology: codes with no system against a required binding are errors; max value sets and `any` additional bindings; usage contexts; fragments; language matching; SNOMED CT semantic tags come from the terminology server, with a built-in list to fall back on; the LOINC filter `LIST` is deprecated in favour of `answers-for`
* CodeSystem, ValueSet and ConceptMap checks: duplicate codes ignoring case (unless the code system says it is case sensitive), supplement counts, alternate codes stated on both codes, the deprecated `deprecated` property (R5+), unmapped and duplicate mappings
* Extensions: contexts that name a slice or a choice, MetadataResource contexts, recursive contexts, undefined sub-extensions at any depth, and the max of an extension definition is enforced where it is used
* StructureDefinitions: obligation profiles are recognised by the published flag, and can name slices of their base; a constraint key used elsewhere in the specification is a warning (an error for publication); a definition with a snapshot and no differential gets a warning that it can't be fully validated
* Narrative, Questionnaire, Measure and Parameters: valid HTML that was refused is accepted; language and anchor checks; attachment sizes; measure groups, populations and stratifiers matched by id, linkId or code; operation parameter types by FHIR version
* Invariants: corrected replacements for per-1 (before R5), Task inv-1, vs-1, con-3 (R4), que-7 (not before R4), us-core-13 and the R5 decimal regex
* Advisor files (`-advisor-file`): rules that control what validation runs (resource, element, invariant, coded, reference, contained, special) are read from both the text and json formats, and the validator acts on all of them; a file with a rule that can't be used is refused when it is loaded; comments are allowed after a suppression in the text format, and json files are read as JSON5. See documentation/advisor-framework.md
* Advisor files: `*` inside a path segment and `**` for any number of segments; a resource rule without `base` also turns off the checks for particular types of resource in contained resources and Bundle entries
* Advisor rules don't apply inside `conformsTo()`, and the `cardinality` option of an element rule also covers how often an extension's definition allows it
* StructureDefinition: warning for slices whose names differ only by case
* Policy advisor (`IValidationPolicyAdvisor`): new `policyForInvariant`, and forms of `policyForReference` (with the profile and element, asked for contained and internal references too) and `policyForContained` (with the contained resource), all default methods; `ElementValidationAction.Fixed`; more `AdditionalBindingPurpose` values; `policyForContained` is given the type and id of the containing resource

## Other code changes

* FHIRPath (r4, r4b, r5, R6): date and time arithmetic in one shared implementation; Integer power(); times compared by their parts; conversions of strings and empty collections; matches() and matchesFull() agree on empty input
* FHIRPath (dstu2, dstu2016may, dstu3): values of types that don't convert to one another are not equal
* Terminology: the internal validator and expander follow tx.fhir.org for fragments, versions that are not known, property filters, excludes of several value sets and stored expansions
* Snapshot generation: a profile can't lower the minimum of a slice its base defines, nor weaken a binding; slicing rules can be closed but not opened; inherited obligations reach the slices of the base; two profiles that need each other's elements get an error; a one-character definition is kept
* Terminology client: a failed metadata request is tried again while the server can't be reached (so a name that doesn't resolve now takes about 17 seconds to fail), and log lines leave out credentials
* Type services: isMetadataResource() and getMetadataResourceNames()
* Packages: if a specific version of a package isn't found, and one of the package servers failed or couldn't be reached, that is now an error that names the server. Before, another patch release of the package could be installed in its place without saying so. That still happens if all the servers answer that they don't have the version

## Breaking changes

* Advisor files: rule lines and `rules` entries that were ignored before are now acted on, and a file that has a line, rule or property that can't be used stops the validator from starting
* Removed `IValidationPolicyAdvisor` from r4, r4b and r5 (and `getPolicyAdvisor`/`setPolicyAdvisor` from their `IResourceValidator`): the validator only uses `org.hl7.fhir.services.validation.IValidationPolicyAdvisor`
* Removed `CodedContentValidationAction.VSCheckThisCode` (it never had any effect)
* Advisor files: regular expressions (`^`) are no longer supported in suppression paths; use `*` and `**` in the path instead
* `BindingKind.ADDITIONAL`: `policyForCodedContent` is given it for an additional binding (it was `PRIMARY` with a purpose)
* Policy advisors: the validator now acts on everything `policyForResource`, `policyForElement` and `policyForCodedContent` return, and asks `policyForCodedContent` for every coded element. An implementation that returns only some of the actions (rather than `EnumSet.allOf`) turns the others off - including `ElementValidationAction.Fixed`, which is new
* FHIRPath equality (all versions, and so FML and Liquid): `1 = '1'`, `birthDate = '1974-12-25'` and `active = 'true'` are now false. Values are only equal if they are of the same type, or one converts implicitly to the other
* Alternate codes are no longer codes: a code that is only the alternateCode of a concept is not valid, and `includeAlternateCodes` on $expand is ignored. Removed: `CodeSystemUtilities.findCodeOrAltCode`, `ValueSetProcessBase.AlternateCodesProcessingRules`, and the protected `altCodeParams` and `allAltCodes`
* Snapshot generation: weakening any binding, or lowering the minimum of an inherited slice, is now an error (only a change from a required binding was before). Published profiles that do this will report it
* An extension used more often on an element than its definition's max allows is now an error
* `ValidationProcessInfo.isFragment()` and `markFromFragment()` are deprecated for removal
