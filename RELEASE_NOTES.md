## Validator Changes

* Fix NullPointerException when an advisor file is used together with `-disable-default-resource-fetcher`
* Validator: stop comparing every new validation message with all earlier ones when merging and de-duplicating messages - on large bundles this was about half the validation time (#2911)

## Other code changes

* Consent narrative (R4): no synthetic root row (always "permit") when the root provision has a type, which is the decision of the consent; show R4 dateTime in the summary
* TxTester: scrub the OperationOutcome of a `CodeSystem/$validate-code` error, as is already done for every other operation (`diagnostics` is ignored, as the tx-ecosystem IG says)
