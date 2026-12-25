Christmas 2026 Release

## Functional changes to the validator

* Regexes in content are checked (the regex extension, and the patterns of matches(), matchesFull() and replaceMatches() in invariants, search parameters, ViewDefinitions and value set filters): a warning for a regex that can backtrack catastrophically (ReDoS), or that uses features the common regex engines read differently. The regex is never run. The R4 base64Binary type's own regex gets this warning
* Status of what a resource depends on (profiles, extensions, value sets, code systems): what is said depends on the status of both. Draft content can depend on draft and active content; active on active; withdrawn or retired on anything; deprecated on anything but draft, withdrawn or retired; and only experimental content can depend on experimental content. Draft and experimental dependencies are hints when validating for publication
* Status of dependencies: the standard draft status of the cross-version extensions is not reported, draft warnings can be suppressed for a package (the IG publisher's suppress-draft-warnings-for-package), and an example can use experimental content
* Extensions: version 5.4.1 of the extensions pack is loaded by default (was 5.2.0), the validator's own copies of extensions the pack defines are gone, and an extension that has been replaced gets a warning that names its replacement
* ImplementationGuide.global is ignored: resources are no longer validated against the global profiles of the IGs that are loaded
* LOINC document (scale Doc) codes in Observation: a string or markdown value is taken to be the text of the report (a hint if it is one short line); any other type is still a warning. Profiles that fix a Doc code are treated the same way
* References to contained resources (#id) in bindings and in ValueSet includes are resolved in the resource itself, not on the terminology server
* ValueSet: a code enumerated more than once in the includes is a warning, or an error if the displays differ; and a designation that gives the code system's display is checked
* Signatures: a patient notes section is only left out of what is signed if it is a section of the Composition itself with the title 'Patient's Comments' (a proposal for discussion), and a warning says it isn't covered; a hint says when a certificate has not itself been validated; signatures and counter-signatures that are not checked are reported as such
* ViewDefinition: column names that differ only in case are duplicates, and a constant with no name or a view name with no value no longer crashes the validator
* XHTML: nested text elements get one message for the outermost element, not one each; and the entities a DOCTYPE declares can only add a limited amount of text to a narrative
* FHIRPath type checking: an element reached through a contentReference keeps its own cardinality (no more spurious "inherently a collection" warnings)
* Named-element extensions (CDS Hooks and other logical models) are reported to the host as uses of the extension's definition, so the IG publisher counts them as examples
* Terminology servers: when a server can't answer, the result is a server error, not "the code is not in the value set", and a failure is forgotten after 10 minutes rather than lasting as long as the validator runs. The terminology cache has a new version, so existing caches are cleared when first used
* HTTP: a request to a server that answered with an error is not sent again, and "Unable to resolve package id" says why each package server failed
* AI code/text checks: the Claude and ChatGPT prompts work again
* Performance: the check that contained resources are referred to (dom-3) is quick when many refer to each other; FHIRPath type tests and comparing an element with itself are faster (#2834); and the results of invariants are released when a validation ends (about 350MB in a large IG build)
* The Czech translations of the validator messages and rendering phrases are complete

## Changes to the code

* The InstanceValidator and its supporting infrastructure have been reorganised so that the validator can be used in a multi-threaded environment (work in progress: the FHIRPath engine and the terminology layer are not there yet). **If you validate through the ValidationEngine (as the command line validator, validator-wrapper and most applications do), nothing changes for you**, apart from the removal of ValidationControl. See the breaking changes below if you use the InstanceValidator directly
* Thread safety: R6 model objects can be frozen (freeze() on Base) and then shared between threads; the terminology clients, the client loggers, the terminology cache and the JSON object model (org.hl7.fhir.utilities.json) are thread safe; and the terminology cache files are read and written without holding the worker context's lock
* Terminology services: supplements apply to the value sets a value set imports, and have the case sensitivity of the code system they supplement; a supplement with the url of its code system is an error; `is-not-a` on an unknown code selects nothing; 'code' is accepted for 'concept' in hierarchy filters; an exclude with a version only applies to that version; and a stored expansion is used when an imported value set isn't available
* Value set expansion: where a value set gives its own display for a code, the code system's display always comes with it as a designation
* Terminology client: value sets are sent to the server without narrative, and without their expansion when the server won't use it; a batch of codes is sent with its value set, code systems and supplements, as a single code is; and value sets that import each other no longer cause a StackOverflowError
* Terminology cache: the local definitions that decide an answer are part of its key, so contexts that have loaded different packages can share a cache, and loading a resource no longer drops cached answers
* Choosing a terminology server: the choice follows the expansion parameters (such as the SNOMED CT edition) and the display language, in copies of a context too, and is remembered for that version; a server that fails, or doesn't support a code system, is asked again after 10 minutes
* Terminology server cache: the client recovers when the server loses its cache, when a cache can't be started, and when the answer to a big upload is lost
* A worker context can start from what its terminology cache has recorded about a terminology server, without contacting it (getTxClientManager().setUseRecordedMetadata(true); off by default)
* Snapshot generation: a type-specifier in a differential replaces the base's for the same condition when its type is derived from the base's (others are ignored with a warning); and slices added to an inherited slicing of a content reference are expanded like the inherited slices
* Version conversion R5 <-> R6: 22 more resource types are converted, the R5 and R6 examples round trip, and Bundle.signature survives the round trip (also R4 and R4B). A `ValueSet.expansion.property` without a `uri` converts to R4 and R4B and back
* Rendering: CapabilityStatement implementation guide headings are h2 (fhir-ig-publisher#1514); narratives from Liquid templates use the unique local prefix (#2927); a [[[link]]] in markdown that can't be resolved is shown as code, and doesn't stop the rendering
* JSON (element model): extensions in logical models with the named-elements style are written with their own cardinality (max 1 is not an array)
* Parsers: the placeholder narrative written when narrative is suppressed can be read back; composing XHTML no longer adds line breaks to the node being composed
* SQL on FHIR: a valueInteger64 constant in a ViewDefinition is a string, as in FHIR JSON
* Packages: hl7.terminology is treated as an HL7 Terminology package, like hl7.terminology.r4; a package cache folder that can't be created is reported as such; a request to a package server that gets no answer is tried once more; and files on a Windows mapped network drive can be read
* Model fixes (R5 and R6): Tuple.copy(), XhtmlType.copy(), Base.copyFormatComments(), Base.isValid(), Base.getValidationInfoForProfile(), BackboneElement.removeExtension() and ExtensionUtilities.getExtensionFloat() do what they say
* R6 model: regenerated, with the extensions from hl7.fhir.uv.extensions#5.4.1 and the tools classes from hl7.fhir.uv.tools#1.3.1
* Test data generation: a failed download of the base test data is no longer kept and used
* Build: Java source has LF line endings, enforced by spotless; a SpotBugs detector reports the use of regexes

## Breaking changes to the objects

Validator:

* ValidationControl is gone (use the advisor framework): getValidationControl() and setValidationControl() on the ValidationEngine, and getValidationControl() and checkMsgId() on the validator
* InstanceValidator: the existing constructor (context, host services, cross-version manager, session, settings), its setters, getters and validate() methods, and the IResourceValidator interface still work, from one thread at a time, but are deprecated. The new way is the constructor without session and settings, and a ValidationFrame passed to each validate() call (settings, session, application context and the message list). The two can't be mixed on one validator
* ValidationEngine.getValidator(format) returns a validator made the new way, with its settings in ValidationEngine.getValidatorSettings(); getValidator(format, parameters) returns one made the old way, and is deprecated
* Removed: InstanceValidator.getImplementationGuides(), the public field InstanceValidator.testMode (use isTestMode() / setTestMode()), ResourceValidationAction.GlobalProfiles, and a number of public InstanceValidator methods that were steps of the validation are now private
* Renamed: exampleOK is CheckCodeSystemExampleContent, and ValidatorSettings.allowExamples is allowExamplesInReferences
* New: ValidatorSettings.signaturesIgnorePatientComments, ValidationOptions.suppressedDraftPackages and ValidationOptions.example (the validator's terminology operations use ValidationFrame.getTxOptions())

Terminology and HTTP:

* The retry count is gone: setRetryCount / setClientRetryCount on the FHIR and terminology clients, RetryInterceptor, and getClientRetryCount / setClientRetryCount on IWorkerContext (R4B, R5 and R6) - implementations that override them must delete them
* Terminology clients can be frozen (freeze()), and a terminology client manager freezes the clients it owns: after that, changing the headers, format, languages, request id provider or timeouts throws an IllegalStateException. The server cache id is no longer a client header: use setCacheId()
* ToolingClientLogger: logRequest() returns the id of the log entry, and logResponse() and logFailure() take it. HTMLClientLogger and TextClientLogger are in org.hl7.fhir.utilities; the copies in org.hl7.fhir.services.utilities are gone, and those in the r4b and r5 context packages are deprecated
* TerminologyCache: invalidate(), invalidateRemoved(), captureDependencies(), setDependencyResolver() and CacheToken.setDependencies() are gone, with findExpansionDependencies(), findValidationDependencies() and txDependencyState() on BaseWorkerContext; store() is private
* TerminologyClientManager.getServerMap() and getInternalLog(), and getCodeSystemsUsed() on the worker context, return copies: use clearInternalLog() to empty the log
* Terminology client errors are the caller's version of EFhirClientException, with the HTTP status, for all operations
* fetchSupplementedCodeSystem() fails when what it finds is a supplement
* FHIRToolingClient (R4): Client.postBatchRequest() has a new parameter for the client headers

R6 model and services (org.hl7.fhir.model, .services, .standalone):

* Frozen objects: what the terminology cache returns (expansions, capabilities, fetched value sets and code systems), the Parameters given to setExpansionParameters(), and literals returned by a FHIRPath evaluation are frozen. Code that changes them must copy() them first
* The list for a property that a resource doesn't implement (e.g. getJurisdictionList() on Group) refuses changes with an UnsupportedOperationException, as its setters do (they threw an Error)
* getUserDataNames() returns a copy (use clearUserData() to remove user data); getUserDataSnapshot() is new
* The constants for experimental search parameters are gone (Bundle example-constraint, Patient part-agree), and the CDSHooksResponse card indicator code 'error' is now 'critical'
* ExtensionUtilities follows version 5.4.1 of the extensions pack: the RenderingEngineViewHintsExt methods, and setSDStandardsStatus() / getSDStandardsStatus() for code system concepts, are gone; getLargeValue() is getLargeValueFloat() and getLargeValueLong(); the EnteredInErrorStatus1 methods are EnteredInErrorStatus1String and EnteredInErrorStatus1Code
* A copy of a resource has the original's web path and source package: code that makes a different resource from a copy should set or clear the web path
