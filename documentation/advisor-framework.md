# The validator advisor framework

This page describes the advisor framework, which is used to advise the validator which validation rules to enforce.

By default the validator enforces the entire FHIR specification as described (as best it can). Implementers who simply wish to know whether a resource is valid or not should not use the advisor functionality.

The advisor functionality exists to assist implementers who use the validator in pipelines where known issues are tolerated and suppressed. Usually this arises because rules were added in later validator versions after design decisions had been made, and the specific issues cannot be rectified, though there are other reasons.

**Warning**: implementers use the advisor functionality to hide known issues with their resources.

Advisor files are for the validator only. The IG publisher and the FHIR specification build don't read them (they implement the advisor in code, see below).

## Using an advisor file

* On the command line, use the parameter `-advisor-file {filename}`. The file must be a `.json` file (json format) or a `.txt` file (text format), in UTF-8.
* In code, create a `JsonDrivenPolicyAdvisor` or a `TextDrivenPolicyAdvisor` (package `org.hl7.fhir.validation.instance.advisor`) from a file, or from the content of one as a string, and give it to the validator (or the validation engine) with `setPolicyAdvisor()`. Both take the advisor that is already in place as their base: the base advisor decides whatever the file has no rule for.

The file is checked when it is loaded. A rule that can't be used - an unknown kind of rule, filter, option or property, a filter that can't be evaluated, or a value that the filter can never have (e.g. `destination=extern`) - is an error, and the validator does not start.

There are two ways to turn off validation rules:

* suppressing output messages
* controlling what validation runs

## Suppressing output messages

This approach is conceptually simple: the entire validation is executed, and then messages are filtered from the output based on their message id.

The message ids are not usually shown in the validator output; use the command line parameter `-show-message-ids` to show the message ids in the output.

Messages can be suppressed by id, or by id and path (where the path is the element the message is associated with): `{id}@{path}`. The path is matched as described under [Filter matching](#filter-matching) below.

The id is not case sensitive, and it can end with `*` to suppress every message whose id starts with what comes before it (e.g. `TERMINOLOGY_TX_NOVALID_*`). A `*` anywhere else in the id is not a wild card.

Some notes on this approach:

* This turns off all uses of that message id (+ path) - there's no way to be selective about what context they occur in beyond the element path
* The message id is directly tied to the format of the message. For some messages, there are multiple variants of the message, each with their own id, and these all need to be suppressed
* Message ids are stable (including across languages), but sometimes an existing message is improved in some contexts, and new message ids are introduced in later versions
* The underlying validation still happens, even when the messages are suppressed
* For invariants in profiles, the message id is the profile URL and the invariant key, e.g. `http://hl7.org/fhir/StructureDefinition/DomainResource#dom-6`

## Controlling what validation runs

The alternative approach is to control what parts of the validation logic are executed. As each step of the validation process occurs, the validator asks the advisor whether any rules apply at the point it is at, and proceeds as advised.

This approach gives more precise control over the validation, and it can also improve performance, because the validator doesn't execute the validation that is turned off.

Each rule has a kind, a set of filters that decide whether the rule applies in a given context, and a set of options. **The options list what is checked**: anything that is not listed is not checked, and a rule with no options turns off everything that the kind of rule controls.

Rules are evaluated in the order they appear in the file, and the first rule of the right kind that applies (all of its filters match, or it has no filters) is used. If no rule applies, the validator does what it would have done without the file (that is, whatever the base advisor says: usually, check everything).

There are seven kinds of rule:

* `resource`: what to do when validating a resource
* `element`: what to do when validating an element
* `invariant`: what to do when checking an invariant
* `coded`: what to do when validating a coded element (an element with a binding)
* `reference`: what to do when validating a reference to another resource
* `contained`: what to do when validating a resource inside another resource
* `special`: whether to run the additional checks for particular types of resource

### resource

What to do when validating a resource. The validator asks when it validates a resource in its own right: the resource it was given, a contained resource, or a resource in a Bundle or Parameters. (It doesn't ask when it tests a resource against a particular profile, e.g. the target of a reference, or `conformsTo()` in an invariant.)

Filters:

* `path`: the path in/from the validated resource where this resource is found. For the validated resource itself, this is the type of the resource, but for contained/referenced resources etc. this can be a complex path, which starts at the validated resource: `Bundle.entry.resource` (see Filter matching)
* `type`: the type of the resource, e.g. `Patient`
* `structure`: the url, or url|version, of the definition of the type of the resource

Options:

* `base`: validate against the base standard: the definition of the type of the resource, and the additional checks that the validator makes for particular types of resource
* `stated`: validate against the profiles stated in the parameters to the validator
* `meta`: validate against the profiles stated in the meta element

Profiles that apply because of where the resource is (e.g. a profile on Bundle.entry.resource in the profile the Bundle is validated against) always apply.

If the caller asks for profiles and the rule has `base` but not `stated`, the resource is validated against the definition of its type instead.

### element

What to do when validating an element. The validator asks for every element, including the root element of a resource.

Filters:

* `path`: the path in/from the validated resource where this element is found
* `structure`: the url, or url|version, of the applicable profile (may be the base definition of a resource)
* `id`: the element id in the profile

Options:

* `cardinality`: check the element against its stated cardinality. For an extension, this includes how many times its definition allows it on an element
* `invariants`: check the element against its applicable invariants
* `bindings`: check the element against the terminology: its bindings, and that its codes are valid. Without this, no terminology checks are made for the element
* `additional-bindings`: check the element against its additional bindings (only if `bindings` is checked)
* `status`: check the status of the definition the element uses (an extension that is deprecated or withdrawn)
* `fixed`: check the element against its fixed values and patterns

Notes:

* Slicing determination happens irrespective of these options, including the fixed values and patterns that discriminate slices, and the cardinality of slices as they are matched
* The rules don't apply inside `conformsTo()` in an invariant: it tests the content against everything the profile says. To leave out a `conformsTo()` test, skip the invariant that makes it (an `invariant` rule)
* The `element`, `invariant` and `coded` rules do apply when the validator tests content against a profile in order to decide something else: a slice that is discriminated by profile, or the target of a reference. Turning checks off can change the outcome of those tests
* For `cardinality`, the validator asks with the path of the element without an index (e.g. `Observation.status`), since a missing element has no index. A rule that turns off `cardinality` should not have an index in its path
* An element can be validated against more than one profile, and the validator asks for each of them

### invariant

What to do when checking an invariant. The validator asks before it evaluates each invariant on each element (if an `element` rule has not turned invariants off for the element).

Filters:

* `path`: the path in/from the validated resource where this element is found
* `structure`: the url, or url|version, of the applicable profile (may be the base definition of a resource)
* `id`: the element id in the profile
* `key`: the key assigned to the invariant, e.g. `dom-6`

Options:

* `check`: check the invariant
* `warning`: check the invariant, but report a failure as a warning if the invariant makes it an error

A rule with no options means that the invariant is not evaluated.

### coded

What to do when validating coded content: a code, Coding, CodeableConcept, Quantity or CodeableReference (and the coded data types of CDA). The validator asks each time it is about to consult the terminology: for the binding of the element, for the max value set of the binding, for each additional binding, and, when there is no binding to check against, before it checks that the codes are valid in their code systems.

Filters:

* `path`: the path in/from the validated resource where this element is found
* `structure`: the url, or url|version, of the applicable profile (may be the base definition of a resource)
* `id`: the element id in the profile
* `type`: the data type of the element (if the element allows several types, any one of them)
* `binding`: the part of the binding that is being checked: `primary`, `max`, `additional`, or `none` when the codes are checked without a binding
* `kind`: the binding strength: `required`, `extensible`, `preferred` or `example`. For an additional binding, this is its purpose (`maximum`, `minimum`, `required`, `extensible`, `candidate`, `current`, `currentextensible`, `bestpractice`, `open`, `preferred`, `ui`, `starter`, `component`), and a max value set is `required`
* `valueSet`: the url, or url|version, of the value set in the binding
* `system`: a code system in the coded element, with or without its version (note: the system isn't known at the decision point for the `code` datatype). For a CodeableConcept, the filter matches if any of the codings has the system, and the rule then applies to the whole element: the other codings, and the check against the binding

The validator always says which element it is asking about. In the few places where it doesn't know (some of the coded data types of CDA), it doesn't ask, and everything is checked.

Options:

* `vs-check`: check that the code is in the value set named by the binding
* `not-found`: report when the code system (or the version that was asked for) can't be found or isn't supported
* `invalid-code`: check that the code exists in its code system, whatever the value set says
* `invalid-display`: check that the display is valid for the code, in any of the languages allowed
* `cannot-infer`: report when the system can't be worked out for a plain code with no system
* `code-rule`: check the code against the code system's own syntax or grammar rules, such as UCUM or SNOMED CT expressions
* `vs-invalid`: report problems with the value set itself, such as failing to expand, a bad include/exclude, or a missing dependency
* `status`: check the status of the value sets and code systems involved, and flag any that are draft, retired, deprecated or experimental

How the options work:

* A rule with no options means that the terminology is not consulted at all for that check. This is the option that saves time
* With one or more options, the terminology is consulted as usual, and what it reports for the options that are not listed is dropped. (So leaving an option out hides those issues, but doesn't make the validation any faster.) Note that a code that isn't valid is usually not in the value set either, and that is still reported if `vs-check` is listed
* Without both `invalid-code` and `invalid-display`, a code with no system is only checked against the value set
* A rule that is filtered by `valueSet` only applies to the checks against that value set. If the binding is not checked, the validator still checks that the codes are valid, and asks again with no value set (`binding=none`). To turn off all terminology checking for an element, use a `coded` rule with no `valueSet` filter, or an `element` rule without `bindings`
* When a binding that is not required is not checked, its max value set is still checked if it has one, since it is not known whether the code is in the binding. Use a rule with `binding=max` to control that

### reference

What to do when validating a reference. The validator asks about every Reference, and about canonical references.

Filters:

* `path`: the path in/from the validated resource where the reference is found
* `structure`: the url, or url|version, of the applicable profile (may be the base definition of a resource)
* `id`: the element id in the profile
* `url`: the reference itself
* `destination`: where the reference points: `contained` (a contained resource), `internal` (another resource in what is being validated) or `external`

Options:

* `exists`: check that the reference can be resolved
* `type`: check that the reference resolves to something of the correct type
* `valid`: validate the target of the reference against any applicable profiles

`exists` and `type` are orthogonal: `exists` requires that the reference can be resolved, and `type` applies if it can be. `valid` supersedes both: the target can't be valid if it can't be found or its type isn't correct.

If no rule applies, references to contained resources and to other resources in what is being validated are fully validated, and what happens to references that point outside it depends on how the validator is set up (see the `-check-references` family of parameters).

For a canonical reference to a contained resource, the `structure` and `id` filters can't be used.

A canonical reference that doesn't resolve is still reported as a hint when the rule has no `exists`.

When the validator is run with `-disable-default-resource-fetcher`, references that point outside what is being validated are never followed, and `reference` rules are not consulted for them.

### contained

What to do when validating a resource that is inside another resource.

Filters:

* `path`: the path in/from the validated resource where this resource is found
* `kind`: the kind of containment: `contained`, `bundled` (Bundle.entry.resource), `outcome` (Bundle.entry.response.outcome), `issues` (Bundle.issues), `parameter` or `logical`
* `type`: the type of the resource, e.g. `Patient`
* `id`: the id of the resource
* `containerType`: the type of the resource that contains this resource, e.g. `Bundle`
* `containerId`: the id of the resource that contains this resource
* `structure`: the url, or url|version, of the profile that the containing resource is being validated against
* `elementId`: the element id, in that profile, of the element that contains the resource

Options:

* `type`: check that the type of the resource is allowed where it is
* `valid`: validate the resource (which includes checking its type)

A rule with no options means that the resource is not looked at. Note that a contained resource may still be validated as the target of a reference to it, unless a `reference` rule says otherwise.

### special

Whether to run the additional checks that the validator makes for particular types of resource.

Filters:

* `path`: the path in/from the validated resource of the resource or element that is being checked
* `rule`: the name of the group of checks (see below)
* `type`: the type of the resource that is being checked

Options:

* `check`: run the checks

The groups of checks are:

* `CODESYSTEM_METADATA_CHECKS`: code system metadata, including count, hierarchy, etc.
* `CODESYSTEM_SUPPLEMENT_CHECKS`: supplement integrity
* `CODESYSTEM_VALUESET_CHECKS`: that the designated value set actually is the right value set
* `CODESYSTEM_PROPERTY_CHECKS`: that the properties are defined properly
* `CODESYSTEM_DESIGNATION_CHECKS`: concept designations
* `VALUESET_METADATA_CHECKS`: the value set metadata
* `VALUESET_SYSTEM_CHECKS`: the value set against the code system definition
* `VALUESET_IMPORT_CHECKS`: the value sets that the value set imports

## Implementing the advisor in code

The rules in an advisor file are one implementation of `IValidationPolicyAdvisor` (`org.hl7.fhir.services.validation`), which is what the validator asks. An application that hosts the validator can implement the interface itself. Each kind of rule corresponds to one method:

| Kind | Method |
|---|---|
| (suppressed messages) | `isSuppressMessageId` |
| `resource` | `policyForResource` |
| `element` | `policyForElement` |
| `invariant` | `policyForInvariant` |
| `coded` | `policyForCodedContent` |
| `reference` | `policyForReference` |
| `contained` | `policyForContained` |
| `special` | `policyForSpecialValidation` |

An implementation that returns a subset of the actions from `policyForElement`, `policyForCodedContent` or `policyForResource` turns off whatever it leaves out, so an implementation that wants everything checked should return `EnumSet.allOf(...)`, not a list of the actions it knows.

## Formats

There are two supported formats: text, and json.

Each format lists the suppressed messages, and presents a list of rules. For each rule, zero or more filters are provided, and a set of options (which may be empty) is specified.

### Text format

The file is read line by line. Empty lines are ignored, and so are lines that start with `#`, which are comments.

A line that starts with `-` is a suppression statement:

```
- VALIDATION_VAL_STATUS_INCONSISTENT_HINT@CodeSystem.valueSet
- MSG_DEPRECATED # comments are allowed

# comments are allowed here too
- This_element_does_not_match_any_known_slice_
```

On a suppression statement, a comment starts at a `#` that follows a space. (Not at any `#`: message ids for invariants contain one.) On a rule, a comment starts at the first `#` after the `:`.

Any other line is a rule. The line starts with the kind of rule, then the filters in brackets as a list of name=value pairs separated by commas, followed by a `:`, and then zero or more options separated by spaces:

```
element (path=Patient.identifier.*): cardinality invariants # comments
invariant (key=dom-6):
coded (valueSet=http://hl7.org/fhir/ValueSet/languages, kind=preferred):
reference (destination=external): exists type
resource: base stated meta
```

The brackets can be left out if there are no filters. A filter value that contains a comma, a bracket or a double quote, or that starts or ends with a space, is put in double quotes, inside which `\"` is a double quote and `\\` is a backslash:

```
element (id="Patient.extension:race", path="Observation.value.ofType(Quantity)"): invariants
```

### Json format

```json
{
  "suppress" : [
    "VALIDATION_VAL_STATUS_INCONSISTENT_HINT@CodeSystem.valueSet",
    "MSG_DEPRECATED",
    "This_element_does_not_match_any_known_slice_"
  ],
  "rules" : [{
    "type" : "element",
    "filters" : [{
      "name" : "path",
      "value" : "Patient.identifier.*"
    }],
    "options" : ["cardinality", "invariants"]
  }]
}
```

`filters` and `options` can be left out if they are empty. The file and each rule can have a `comment` property, and the file is read as JSON5, so `//` and `/* */` comments are allowed too. Any other property is an error: a misspelt property (`filter` for `filters`) would otherwise change what the rule does.

## Filter matching

Except for the path, filter matching is string based and not case sensitive, using `*` as the wild card for any run of characters. Where a filter is tested against a url|version, it matches if it is the same as the url or as the url|version. Path matching is case sensitive. There are no regular expressions: `*` (and `**` in a path) are the only wild cards, and two rules do the work of an alternative.

In the path, matching is based on segments, broken up by `.`. If a segment in the filter doesn't specify an index, it applies to all occurrences of the element; indexes can be specified as integer offsets, e.g. `Patient.name[0].given`. Within a segment, `*` matches any run of characters (`Observation.value*`), so a segment that is `*` matches any element. If the last segment is `*`, the filter matches everything below as well: `Patient.identifier.*` matches `Patient.identifier[0].system` and `Patient.identifier[1].period.start`, but not `Patient.identifier[0]` itself. A segment that is `**` matches any number of segments, including none: `Bundle.**.extension` matches every extension in the Bundle, and `Patient.**` matches the Patient and everything in it. No selection criteria such as FHIRPath can be used.

The path always starts at the resource that the validator was given. An element of a Patient in a Bundle is `Bundle.entry.resource.name`, not `Patient.name`; to write a rule for an element wherever the resource is, use the `id` filter (the element id in the profile, `Patient.name`) instead of the path. The validator reports the path of a nested resource with a comment that says which resource it is (`Bundle.entry[0].resource/*Patient/example*/.name[0]`); the comment is not part of the path that filters and suppression statements are matched against.

An element with a choice of types has the type in its path in this form: `Observation.value.ofType(Quantity)`, not `Observation.valueQuantity`. In the text format, a value with brackets in it is put in double quotes.

Note that the `contained` rule names its filters differently from the other kinds: `id` is the id of the contained resource, and `elementId` is the element id in the profile.

## Examples

Don't validate the resources in a Bundle of test data, but do check that they are of the right type, and don't check that references to the production server resolve:

```
contained (kind=bundled, containerId=test-data): type
reference (url=https://fhir.example.org/*):
```

Don't check the invariants on Patient.contact, report failures of one invariant in one profile as warnings, and never check dom-6:

```
element (path=Patient.contact): cardinality bindings additional-bindings status fixed
invariant (key=us-core-6, structure=http://hl7.org/fhir/us/core/StructureDefinition/us-core-patient): warning
invariant (key=dom-6):
```

Don't check elements that have a LOINC code (for a CodeableConcept, that is the whole element, whatever other codings it has), don't check codes against the languages value set (they are still checked for validity), and don't report displays that are wrong in elements that have a SNOMED CT code:

```
coded (system=http://loinc.org):
coded (valueSet=http://hl7.org/fhir/ValueSet/languages*):
coded (system=http://snomed.info/sct): vs-check not-found invalid-code cannot-infer code-rule vs-invalid status
```

Only validate the entries in a Bundle against the base standard, not against the profiles they claim, and don't validate Binary resources at all:

```
contained (type=Binary):
resource (path=Bundle.entry.resource): base
```

Don't run any of the additional checks on code systems, and don't check value sets against the code systems they include:

```
special (rule=CODESYSTEM_*):
special (rule=VALUESET_SYSTEM_CHECKS):
```
