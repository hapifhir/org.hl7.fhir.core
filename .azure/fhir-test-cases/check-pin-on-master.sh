#!/usr/bin/env bash
# Fails if the fhir-test-cases commit pinned by validator_test_case_commit in pom.xml is not on fhir-test-cases
# master. A pull request can pin a commit on a fhir-test-cases branch while the test cases are being worked on, but
# it isn't ready to merge until that branch is merged, or master would test against test cases that may never land.
#
# Run from the repository root by setup-and-cache-job-template.yml, with TEMP_DIR set to $(Agent.TempDirectory).
set -euo pipefail
source .azure/fhir-test-cases/common.sh

COMMIT="$(pom_property validator_test_case_commit)"

if is_on_test_cases_master "${COMMIT}" "${TEMP_DIR}/fhir-test-cases-history"; then
  echo "fhir-test-cases ${COMMIT} is on fhir-test-cases master."
  exit 0
fi
echo "##vso[task.logissue type=error]fhir-test-cases ${COMMIT}, set by validator_test_case_commit in pom.xml, is not on fhir-test-cases master. Merge its fhir-test-cases pull request with a merge commit, so the commit stays in master's history, and rerun this job, or pin a commit that is on master with .azure/fhir-test-cases/pin.sh."
exit 1
