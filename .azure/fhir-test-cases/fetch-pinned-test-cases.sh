#!/usr/bin/env bash
# Fetches the fhir-test-cases commit pinned by validator_test_case_commit in pom.xml into $TEMP_DIR/fhir-test-cases,
# for the next step to install into the Maven cache, and checks that its version is validator_test_case_version,
# the version core resolves.
#
# Run from the repository root by setup-and-cache-job-template.yml, with TEMP_DIR set to $(Agent.TempDirectory).
set -euo pipefail
source .azure/fhir-test-cases/common.sh

COMMIT="$(pom_property validator_test_case_commit)"
EXPECTED_VERSION="$(pom_property validator_test_case_version)"
TEST_CASES_DIR="${TEMP_DIR}/fhir-test-cases"
# An empty commit would fetch fhir-test-cases' default branch.
if [ -z "${COMMIT}" ]; then
  echo "##vso[task.logissue type=error]validator_test_case_commit in pom.xml is missing or empty. Set it with .azure/fhir-test-cases/pin.sh."
  exit 1
fi

git init -q "${TEST_CASES_DIR}"
if ! git -C "${TEST_CASES_DIR}" fetch -q --depth 1 "${TEST_CASES_REPO}" "${COMMIT}"; then
  echo "##vso[task.logissue type=error]Could not fetch fhir-test-cases commit '${COMMIT}', set by validator_test_case_commit in pom.xml. Set it with .azure/fhir-test-cases/pin.sh."
  exit 1
fi
git -C "${TEST_CASES_DIR}" checkout -q FETCH_HEAD

VERSION="$(pom_version < "${TEST_CASES_DIR}/pom.xml")"
# Core resolves validator_test_case_version; any other version would silently use the published test cases.
if [ "${VERSION}" != "${EXPECTED_VERSION}" ]; then
  echo "##vso[task.logissue type=error]fhir-test-cases ${COMMIT} is version ${VERSION}, but validator_test_case_version in pom.xml is ${EXPECTED_VERSION}. Set both with .azure/fhir-test-cases/pin.sh."
  exit 1
fi

echo "Using fhir-test-cases ${COMMIT} (version ${VERSION})."
SUMMARY_FILE="${TEMP_DIR}/fhir-test-cases-summary.md"
cat > "${SUMMARY_FILE}" <<EOF
- Commit: [${COMMIT}](https://github.com/FHIR/fhir-test-cases/commit/${COMMIT})
- Version: \`${VERSION}\`
EOF
echo "##vso[task.addattachment type=Distributedtask.Core.Summary;name=fhir-test-cases]${SUMMARY_FILE}"
