# Shared by the fhir-test-cases scripts in this folder. Source it from the repository root.

TEST_CASES_REPO="https://github.com/FHIR/fhir-test-cases.git"

# Prints a property from <properties> in this repository's pom.xml.
pom_property() {
  python3 - "$1" <<'EOF'
import sys
import xml.etree.ElementTree as ET
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
value = ET.parse("pom.xml").getroot().find("m:properties/m:" + sys.argv[1], ns)
print("" if value is None or value.text is None else value.text.strip())
EOF
}

# Prints the project version of the pom.xml given on standard input.
pom_version() {
  python3 -c '
import sys
import xml.etree.ElementTree as ET
print(ET.parse(sys.stdin).getroot().find("{http://maven.apache.org/POM/4.0.0}version").text.strip())'
}

# Succeeds if commit $1 is on fhir-test-cases master, and exits the script if the history can't be fetched. $2 is an
# empty folder to fetch the history into: commits only, no trees or files, so it's a few MB.
is_on_test_cases_master() {
  git init -q --bare "$2"
  if ! git -C "$2" fetch -q --filter=tree:0 "${TEST_CASES_REPO}" +refs/heads/master:refs/heads/master; then
    echo "Could not fetch the history of fhir-test-cases master." >&2
    exit 1
  fi
  git -C "$2" merge-base --is-ancestor "$1" master 2> /dev/null
}
