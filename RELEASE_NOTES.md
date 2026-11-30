## Validator Changes

* no changes

## Other code changes

* Consent narrative (R4): no synthetic root row (always "permit") when the root provision has a type, which is the decision of the consent; show R4 dateTime in the summary
* TxTester: scrub the OperationOutcome of a `CodeSystem/$validate-code` error, as is already done for every other operation (`diagnostics` is ignored, as the tx-ecosystem IG says)
