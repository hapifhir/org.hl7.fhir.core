## Validator Changes

* Performance: `resolve()` in FHIRPath expressions fetches each resource it finds once per validation (through the fetch cache of the validation, like references), and `ValidationEngine.fetch()` keeps the last 100 resources of the context it converted to the element model (`setFetchCacheMaxSize()`, 0 to keep none) and returns a copy on each call, instead of converting the resource (compose to JSON and parse) every time
* Performance: the OID registry (`oidregistry.csv`) is loaded once, instead of for every `InstanceValidator`; the shared registry is unmodifiable
* Signatures (R6 signing Provenances): an information message for each entry left out of what the signatures cover (the entries holding signing Provenances, with or without a signature of their own); a signature header with a critical parameter the validator doesn't process is reported as such (`BUNDLE_SIGNATURE_CRIT_UNKNOWN`), not as a signature that didn't verify, and `b64` is processed for Ed25519 as for RSA and EC; a counter-signature target that is the fullUrl of more than one entry, or a target with no reference, is an error
* A '#/' reference (the Bundle) only resolves as the target of a Provenance that is an entry in the Bundle (a signing Provenance)
* The check for html in markdown (`TYPE_SPECIFIC_CHECKS_DT_MARKDOWN_HTML`) finds tags as a browser reads them: self-closing ones (`<br/>`), names with other characters in them (`<a:b>`, `<x_y>`, `<x.y>`), and a tag after an escaped backslash (`\\<img>`). Markdown with these now gets the warning (or error). An escaped `\<!` or `\<?` is no longer reported
* XHTML in narratives: the parser reads html as a browser does when it checks what a browser would run (end tags, quoted attribute values, raw text and RCDATA elements, svg/math, character references without a ';', Windows-1252 references, duplicate attributes), and reports xhtml that an XML reader and a browser read differently. Narratives that relied on the old reading may get new errors

## Other code changes

* Generated narrative: URLs in href and src (and other URL attributes) are percent-encoded where they have characters a URL can't contain, instead of being written as they are
* HierarchicalTableGenerator: `NO_INLINE_SCRIPTS` (default false; the IG publisher sets it) writes `data-fhir-ht-*` attributes for the IG's script instead of inline event handlers
* The canonical xhtml form (for signatures) writes a tab, line feed or carriage return as `&#x9;`, `&#xA;` or `&#xD;` (it left out the '&'), so a signature over narrative with these characters made before this change won't verify
* ManagedWebAccess: the User-Agent always ends with `fhir-core/<version>`
* MimeType.parseList: a comma inside a quoted parameter value doesn't split the list
* FHIRPath: adding or subtracting two quantities written with the same calendar keyword keeps it (4 days + 1 day is 5 days, not 5 'd'), as does scaling one; '1 year'.toQuantity() (and month) keeps the UCUM unit it parses to ('a'), so it prints as 1 'a' and re-parses to the same value; a quantity with a unit but no code (unit text only) is compared with, or added to, another only if neither has a code and their units are the same, so 10 'mg' (unit text only) is no longer equal to 10 'mg' (UCUM)
* ManagedWebAccess.addServerDetails: put the details of a server (a token a tool is given as it runs) ahead of those from fhir-settings.json, leaving the other settings as they are
* Messages: TX_SPECIAL_CODE_SYSTEM_SENT, for a terminology server that refuses a code system it supports itself sent as a tx-resource
* Performance: the serialisers (JSON, XML, RDF) check the model context of the resource or type they compose (`Base.checkModelContext`), instead of walking the whole tree on every compose (`assertModelContext`); the whole tree is checked with an `assert` (`hasConsistentModelContext`), in the test suites
