#!/usr/bin/env bash
# Clones the fhir-test-cases branch matching this build's source branch, if one exists, checks that its
# version equals validator_test_case_version in pom.xml, and sets TEST_CASES_BRANCH for the install step.
#
# Run from the repository root by setup-and-cache-job-template.yml. Expected environment:
#   PR_SOURCE_BRANCH     $(System.PullRequest.SourceBranch)
#   PR_IS_FORK           $(System.PullRequest.IsFork)
#   BUILD_SOURCE_BRANCH  $(Build.SourceBranch), refs/heads/<branch>, or refs/pull/<n>/merge on a manual run of a PR
#   TEMP_DIR             $(Agent.TempDirectory)
#   MAVEN_REPO           $(MAVEN_CACHE_FOLDER)
set -euo pipefail

TEST_CASES_REPO="https://github.com/FHIR/fhir-test-cases.git"
CORE_REPO="https://github.com/hapifhir/org.hl7.fhir.core.git"
# Committer branch naming patterns only, e.g. 2026-12-gg-... or do-20261201-...
DATED_BRANCH_PATTERN='(^|-)20[0-9]{2}-?[0-9]{2}'

# Azure passes undefined macros through literally, e.g. '$(System.PullRequest.SourceBranch)' on manual runs.
defined() {
  case "$1" in
    '$('*) echo "" ;;
    *) echo "$1" ;;
  esac
}

PR_BRANCH="$(defined "${PR_SOURCE_BRANCH:-}")"
IS_FORK="$(defined "${PR_IS_FORK:-}")"

if [ -n "${PR_BRANCH}" ]; then
  # Azure gives the bare branch name for GitHub PRs; strip refs/heads/ in case it is ever a full ref.
  BRANCH="${PR_BRANCH#refs/heads/}"
elif [[ "${BUILD_SOURCE_BRANCH:-}" =~ ^refs/pull/([0-9]+)/(merge|head)$ ]]; then
  # Manual run queued on a PR ref: Azure sets no System.PullRequest.* variables, so find the core branch whose
  # head commit is the PR's head commit. A PR from a fork has no such branch in the core repo.
  PR_NUMBER="${BASH_REMATCH[1]}"
  PR_HEAD_SHA="$(git ls-remote "${CORE_REPO}" "refs/pull/${PR_NUMBER}/head" | cut -f1)"
  CANDIDATES="$(git ls-remote --heads "${CORE_REPO}" \
    | awk -v sha="${PR_HEAD_SHA}" '$1 == sha { sub("^refs/heads/", "", $2); print $2 }')"
  if [ -z "${PR_HEAD_SHA}" ] || [ -z "${CANDIDATES}" ]; then
    echo "Could not find the source branch of PR #${PR_NUMBER} in org.hl7.fhir.core; using released fhir-test-cases."
    exit 0
  fi
  if [ "$(echo "${CANDIDATES}" | wc -l)" -gt 1 ]; then
    CANDIDATES="$(echo "${CANDIDATES}" | grep -E "${DATED_BRANCH_PATTERN}" || true)"
  fi
  if [ -z "${CANDIDATES}" ] || [ "$(echo "${CANDIDATES}" | wc -l)" -gt 1 ]; then
    echo "Could not pick a single source branch for PR #${PR_NUMBER} at ${PR_HEAD_SHA}; using released fhir-test-cases."
    exit 0
  fi
  BRANCH="${CANDIDATES}"
  echo "PR #${PR_NUMBER} resolved to source branch '${BRANCH}'."
else
  # Manual or other non-PR run: Build.SourceBranch is refs/heads/<branch>.
  BRANCH="${BUILD_SOURCE_BRANCH#refs/heads/}"
fi

if [ "${IS_FORK}" = "True" ]; then
  echo "Pull request is from a fork; using released fhir-test-cases."
  exit 0
fi

if [[ "${BRANCH}" == refs/* ]] || ! [[ "${BRANCH}" =~ ${DATED_BRANCH_PATTERN} ]]; then
  echo "Branch '${BRANCH}' is not a dated committer branch; using released fhir-test-cases."
  exit 0
fi

if ! git ls-remote --exit-code --heads "${TEST_CASES_REPO}" "refs/heads/${BRANCH}" > /dev/null; then
  echo "No fhir-test-cases branch named '${BRANCH}'; using released fhir-test-cases."
  exit 0
fi

TEST_CASES_DIR="${TEMP_DIR}/fhir-test-cases"
git clone --depth 1 --branch "${BRANCH}" "${TEST_CASES_REPO}" "${TEST_CASES_DIR}"
TEST_CASES_COMMIT="$(git -C "${TEST_CASES_DIR}" rev-parse HEAD)"

mvn_evaluate() {
  mvn --batch-mode -q -N -Dmaven.repo.local="${MAVEN_REPO}" help:evaluate -DforceStdout -f "$1" -Dexpression="$2"
}
TEST_CASES_VERSION="$(mvn_evaluate "${TEST_CASES_DIR}/pom.xml" project.version)"
EXPECTED_VERSION="$(mvn_evaluate pom.xml validator_test_case_version)"

# Core resolves validator_test_case_version; any other version would silently use the published test cases.
if [ "${TEST_CASES_VERSION}" != "${EXPECTED_VERSION}" ]; then
  echo "##vso[task.logissue type=error]fhir-test-cases branch '${BRANCH}' is version ${TEST_CASES_VERSION}, but validator_test_case_version in pom.xml is ${EXPECTED_VERSION}."
  exit 1
fi

echo "##vso[task.logissue type=warning]Using fhir-test-cases branch '${BRANCH}' at ${TEST_CASES_COMMIT} (version ${TEST_CASES_VERSION})."

SUMMARY_FILE="${TEMP_DIR}/fhir-test-cases-summary.md"
cat > "${SUMMARY_FILE}" <<EOF
- Branch: \`${BRANCH}\`
- Commit: [${TEST_CASES_COMMIT}](https://github.com/FHIR/fhir-test-cases/commit/${TEST_CASES_COMMIT})
- Version: \`${TEST_CASES_VERSION}\`
EOF
echo "##vso[task.addattachment type=Distributedtask.Core.Summary;name=fhir-test-cases branch]${SUMMARY_FILE}"

echo "##vso[task.setvariable variable=TEST_CASES_BRANCH]${BRANCH}"
