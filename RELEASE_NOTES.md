## Validator Changes

* no changes

## Other code changes

* Package cache: a cache folder that can't be created or read is reported as such when the cache is set up ("The package cache folder ... doesn't exist, and couldn't be created"), instead of a NullPointerException ("Cannot read the array length") at its first use. The IG publisher's ci-build mode uses the system cache, /var/lib/.fhir/packages, which a user may not be allowed to create
* Rendering: CapabilityStatement: the headings for the implementation guides it supports (SHALL, SHOULD and MAY) are h2, like the REST, messaging and document sections beside them. They were h3 under the title, which the IG publisher leaves out, so on IG pages they came out a level too deep (fhir-ig-publisher#1514)
