#!/usr/bin/env bash
# Pins the fhir-test-cases commit that CI builds and tests against: sets validator_test_case_commit in pom.xml to the
# commit, and validator_test_case_version to that commit's version.
#
#   .azure/fhir-test-cases/pin.sh            the head of fhir-test-cases master
#   .azure/fhir-test-cases/pin.sh <branch>   the head of a fhir-test-cases branch, such as the test cases for a PR
#   .azure/fhir-test-cases/pin.sh <commit>   a full commit id
#
# Needs git and python3.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
source .azure/fhir-test-cases/common.sh

REF="${1:-master}"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "${WORK_DIR}"' EXIT

git init -q "${WORK_DIR}/commit"
git -C "${WORK_DIR}/commit" fetch -q --depth 1 "${TEST_CASES_REPO}" "${REF}"
COMMIT="$(git -C "${WORK_DIR}/commit" rev-parse FETCH_HEAD)"
VERSION="$(git -C "${WORK_DIR}/commit" show FETCH_HEAD:pom.xml | pom_version)"

python3 - "${COMMIT}" "${VERSION}" <<'EOF'
import sys
# On Windows, python3 ends lines with \r\n, and $(...) removes only the \n.
commit, version = sys.argv[1].strip(), sys.argv[2].strip()
with open("pom.xml", encoding="utf-8", newline="") as f:
    pom = f.read()
for name, value in (("validator_test_case_commit", commit), ("validator_test_case_version", version)):
    start = pom.index("<" + name + ">") + len(name) + 2
    end = pom.index("</" + name + ">", start)
    pom = pom[:start] + value + pom[end:]
with open("pom.xml", "w", encoding="utf-8", newline="") as f:
    f.write(pom)
EOF

echo "Pinned fhir-test-cases ${COMMIT} (version ${VERSION}) in pom.xml."
if ! is_on_test_cases_master "${COMMIT}" "${WORK_DIR}/history"; then
  echo "It isn't on fhir-test-cases master yet, so the pull request pipeline fails until it is."
fi
