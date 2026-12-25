## Validator Changes

* ValueSet includes and CodeSystem supplements: when the terminology server fails the request for the first code (which is checked on its own, to find out whether the code system can be checked), the include or supplement gets one error saying its concepts have not been validated, with the server's message. The code was reported as invalid, and the rest were still sent to the server in batches

## Other code changes

* no changes
