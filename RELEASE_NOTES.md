## Validator Changes

* Fix NullPointerException when an advisor file is used together with `-disable-default-resource-fetcher`
* Validator: stop comparing every new validation message with all earlier ones when merging and de-duplicating messages - on large bundles this was about half the validation time (#2911)

## Other code changes

* Consent narrative (R4): no synthetic root row (always "permit") when the root provision has a type, which is the decision of the consent; show R4 dateTime in the summary
* Terminology client: an `$expand` of a value set the server's cache (cache-id) already has - sent by an earlier `$expand` or `$validate-code` - names it by url and version instead of sending it again, as `$validate-code` already did. A server may refuse a big value set sent again (FHIRsmith: `cacheResendMaxConcepts`)
* TxTester: scrub the OperationOutcome of a `CodeSystem/$validate-code` error, as is already done for every other operation (`diagnostics` is ignored, as the tx-ecosystem IG says)
