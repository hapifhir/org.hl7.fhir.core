<!---
 ____________________
|                    |
|  N  O  T  I  C  E  |
|____________________|

Please maintain this README.md as a linkable document, as other documentation may link back to it. The following sections should appear consistently in all updates to this document to maintain linkability:

## Building this Project
## Releases
## CI/CD
## Maintenance

--->

# HAPI FHIR - HL7 FHIR Core Artifacts
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/hapifhir/org.hl7.fhir.core/badge)](https://scorecard.dev/viewer/?uri=github.com/hapifhir/org.hl7.fhir.core) [![CodeQL](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/codeql.yml/badge.svg)](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/codeql.yml) [![OWASP Security Scans](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/owasp.yml/badge.svg)](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/owasp.yml) [![Trivy Security Scans](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/trivy.yml/badge.svg)](https://github.com/hapifhir/org.hl7.fhir.core/actions/workflows/trivy.yml)


|                        CI Status (master)                        |                   Current Release                    |           Snapshot           |
|:----------------------------------------------------------------:|:----------------------------------------------------:|:----------------------------:|
| [![Build Status][Badge-BuildPipeline]][Link-AzureMasterPipeline] | [![Badge-maven-release-core]][Link-GithubZipRelease] | ![Badge-maven-snapshot-core] |

This java project provides:

* A Java library containing object handling code for the FHIR specification.
* Useful FHIR utilities, including the FHIR Validator

This code is used in all [HAPI](https://github.com/hapifhir/hapi-fhir) servers and clients. It also provides the HL7 maintained
FHIR Validator, both as a library and as a standalone CLI application. In addition, this
is the core code for the HL7 maintained [IG publisher]((https://github.com/HL7/fhir-ig-publisher/))
and FHIR [main build publisher](https://github.com/HL7/kindling). As such, this code is considered an authoritatively
correct implementation of the core FHIR specification that it implements.

The following is an overview of modules used in this project:

* **org.fhir.fhir.utilities**: Shared code used by all the other projects - including the internationalization code
* **org.fhir.fhir.r5**: Object models and utilities for R5
* **org.hl7.fhir.r4b**: Object models and utilities for R4B (only the FHIRPath code is maintained)
* **org.hl7.fhir.r4**: Object models and utilities for R4 (only the FHIRPath code is maintained)
* **org.hl7.fhir.dstu3**: Object models and utilities for STU3 (only the FHIRPath code is maintained)
* **org.fhir.fhir.dstu2**: Object models and utilities for STU2 (deprecated and scheduled for removal)
* **org.hl7.fhir.dstu2016may**: Object models and utilities for an early STU3 candidate still used by some implementers (only the FHIRPath code is maintained)
* **org.fhir.fhir.convertors**: Code to convert between versions, and other version independence code - uses all the above projects
* **org.fhir.fhir.validation**: The FHIR Java validator (note: based on R5 internally, but validates all the above versions)
* **org.fhir.fhir.validation.cli**: Holder project for releasing the FHIR validator as a single fat jar

There are three additional modules that contain experimental code for support of FHIR R6 which are not yet
suitable for production use:

* **org.hl7.fhir.model**: Object models for the R6 candidate (will change regularly as new R6 candidates are released, and we start working with the R6 code)
* **org.hl7.fhir.services**: Utilities for working with the R6 code
* **org.hl7.fhir.standalone**: Worker context, terminology services and test infrastructure for running the R6 code in a single process

Note: these packages will be it, going forward - future versions post R6 will be folded into the code in these modules.

### Maintenance Status

Not all of the code in this project is actively maintained.

For the versions before R5 - STU2, the early STU3 candidate, STU3, R4 and R4B - only the FHIRPath
implementation is maintained. The object models and the other utilities in those modules are still built and
released, and they still work, but they are not being kept up to date with the specifications or with the rest
of this project.

The intention is that all the maintained code moves to the R6 modules as soon as that is practical, and that
**org.hl7.fhir.r5** joins the older modules at that point. No date has been set for this. If you are starting
something new, or deciding where your dependencies should sit, that is the direction to plan for.

### Thread Safety

The R6 modules are divided along a threading contract, and this is part of why the code was split up this way:

* **org.hl7.fhir.model** and **org.hl7.fhir.services** are expected to be thread safe. Resources, and the
  utilities and renderers that work on them, may be shared between threads. So anything cached on a resource -
  including anything put in `userData` - has to be published safely, and derived state must not be accumulated
  into a shared mutable collection.
* **org.hl7.fhir.standalone** is not thread safe, and is not meant to be. The worker context, the canonical
  resource manager and the terminology services in it assume a single thread, and do things such as loading a
  resource lazily and deriving from it on first use.

One precondition goes with this: snapshots must be generated before multi-threaded use begins. Snapshot
generation writes derived state onto the definitions it processes, so it is not safe to generate a snapshot
while other threads are reading that definition.


## Additional Resources

The R5 object model can be extended with *additional resources* - resources defined by an incubator IG
rather than the base specification (for example the resources in the FHIR Testing IG). See
[Registering Additional Resources in R5](additional-resources-r5.md) for how to generate code for them,
register them with the parsers, and load their definitions into the worker context.

## Internationalization

This project implements internationalization for its user tools and utilities for several locales using a combination of [GNU PO](https://www.gnu.org/software/gettext/manual/html_node/PO-Files.html) and [Java Properties](https://docs.oracle.com/javase/tutorial/i18n/resbundle/propfile.html) files.

Translation from the core library's original English locale to other supported locales is an ongoing process.
See [Translation Status](https://fhir.github.io/translation-utils/) for current details.

See [Localizing FHIR tools](org.hl7.fhir.utilities/README.md) for the translation workflow,
plural forms, generator commands, runtime previews, and verification before contributing changes.


## Building this Project

### Prerequisites

This project uses [Java](https://www.java.com) (minumum version 17), [Apache Maven](http://maven.apache.org), and [Lombok](https://projectlombok.org/) to build. You can find detailed instructions on setting up this project in your IDE [here](https://hl7.github.io/docs/core/getting-started).

### Build Commands

To build and add artifacts to your local Maven repository:

```
mvn install
```

To skip unit tests:
```
mvn -Dmaven.test.skip install
```
> **Note:** If you're on Windows and use PowerShell, The `-` needs to be escaped with a backtick (`)
> ```
> mvn `-Dmaven.test.skip install
> ```

To clean and rebuild the terminology server caches:

_clean_
```
mvn clean -Dfhir.txcache.clean=true
```

_rebuild_
```
mvn test -Dfhir.txcache.rebuild=true
```

_The source contains cached terminology server responses for testing. If the expected responses have changed in any way,
this cache should be cleaned and rebuilt with the above so that subsequent `mvn test` calls will have the most current
responses cached._

To build only the validator_cli jar locally:
```
mvn clean package -Dmaven.test.skip=true --projects org.hl7.fhir.validation.cli --no-transfer-progress
cp org.hl7.fhir.validation.cli/target/org.hl7.fhir.validation.cli*-SNAPSHOT.jar ./validator_cli.jar
```

_This will produce `./validator_cli.jar` in the project root directory._

### SpotBugs

This project uses the [SpotBugs Maven plugin](https://spotbugs.github.io/spotbugs-maven-plugin/) for static analysis. The analysis settings (`threshold` and `maxRank`) are set in the root `pom.xml`. SpotBugs analyzes compiled classes. The `SPOTBUGS` profile binds the analysis to the `compile` phase.

Every whole-project command below uses the `SPOTBUGS` profile (`-P SPOTBUGS`) and runs to `package`. `org.hl7.fhir.validation.cli` depends on other modules' test-jars, which are only built at `package` and aren't published to the snapshot repository. A `compile`-only build works only if an earlier `mvn install` already put them in your local Maven repository. `org.hl7.fhir.validation.cli` also unpacks all of its dependencies into `target/classes` to build its fat jar, during `package`, `verify` and `install`. If those classes are there, SpotBugs loads them all and times out. The profile makes SpotBugs analyze a copy of the module's own classes instead.

To fail the build at the first module that has issues matching the `pom.xml` configuration, as a build gate:
```
mvn package -P SPOTBUGS
```
_The profile binds `spotbugs:check` to the `compile` phase and sets `skipTests`, so tests are compiled but don't run. A failing module causes every module that depends on it to be skipped, so this shows whether there are any issues, not a full list._

To run SpotBugs on the whole project, list every issue, and then fail the build if any module has issues:
```
mvn package -P SPOTBUGS -Dspotbugs.failOnError=false
mvn spotbugs:verify
```
_The first command analyzes every module and lists the issues found without failing. The second reads those results and fails the build if any module has issues. Running `spotbugs:check` on its own would stop at the first failing module, and every module depends on `org.hl7.fhir.utilities`, so `--fail-at-end` doesn't help._

To produce a human-readable HTML report of all issues, regardless of the `pom.xml` threshold, without failing the build:
```
mvn package -P SPOTBUGS -Dspotbugs.failOnError=false -Dspotbugs.htmlOutput=true -Dspotbugs.threshold=Low -Dspotbugs.maxRank=20
```
_This produces a report for each module in `<module>/target/reports/spotbugs.html`, and a combined report for the whole project in `org.hl7.fhir.report/target/reports/spotbugs.html`._

To run SpotBugs on a single module, first install the project so the module's dependencies resolve from your local Maven repository:
```
mvn install -Dmaven.test.skip
mvn compile spotbugs:check -pl org.hl7.fhir.r5
```

To limit analysis to a single class or package:
```
mvn compile spotbugs:check -pl org.hl7.fhir.r5 -Dspotbugs.onlyAnalyze=org.hl7.fhir.r5.fhirpath.FHIRLexer
mvn compile spotbugs:check -pl org.hl7.fhir.r5 "-Dspotbugs.onlyAnalyze=org.hl7.fhir.r5.fhirpath.*"
```

To browse results in the SpotBugs GUI, run an analysis first. The GUI shows the results of the most recent run, so only issues that passed that run's threshold appear:
```
mvn compile spotbugs:spotbugs -pl org.hl7.fhir.r5 -Dspotbugs.threshold=Low -Dspotbugs.maxRank=20
mvn spotbugs:gui -pl org.hl7.fhir.r5
```

#### Regex usage detector

The `org.hl7.fhir.spotbugs` module contains a custom SpotBugs detector, `RegexUsageDetector`, which the `SPOTBUGS` profile loads into every analysis. It reports calls that compile a regular expression, so that each regular expression in main sources is reviewed for correctness and for catastrophic backtracking. The module is a build-time tool and isn't deployed.

| Bug type | Reported calls |
|---|---|
| `REGEX_EXPLICIT_PATTERN_USAGE` | `Pattern.compile` and `Pattern.matches` |
| `REGEX_IMPLICIT_STRING_USAGE` | `String.matches`, `String.replaceAll`, `String.replaceFirst` and `String.split` |
| `REGEX_UTILS_USAGE` | Apache Commons `RegExUtils` and `org.hl7.fhir.utilities.regex.RegexUtils` |

`String.split` isn't reported when its argument is a constant that the JDK splits without compiling a pattern. That's a single character that isn't one of `.$|()[{^?*+\`, such as `","`, or a backslash followed by a character that isn't a letter or digit, such as `"\\."`.

Once a regular expression has been reviewed, suppress the finding on the narrowest element possible, with a justification that says why the regular expression is safe:
```java
@SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "anchored, fixed-width, safe")
private static final Pattern YEAR = Pattern.compile("^\\d{4}$");
```
- A call in a static field initializer is reported against that field, so the suppression goes on the field.
- A call in a lambda body is reported against the method that contains the lambda, so the suppression goes on that method. If the method is overloaded, the finding stays on the synthetic lambda method and needs a class-level suppression.
- Suppressions on local variables have no effect, because local variable annotations aren't kept in class files. Put them on the enclosing method instead.

Regular expressions used in more than one place belong in `org.hl7.fhir.utilities.regex.RegexConstants`. Review each constant there, and record the review in a comment above it, such as `//bounded quantifiers throughout, no nested repetition, safe`. A call site that uses only a `RegexConstants` constant can then use this standard justification:
```java
@SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "Regex sourced from known RegexConstants; reviewed in RegexConstants")
public static boolean isValidId(String tail) {
  return tail.matches(RegexConstants.ID_REGEX);
}
```
If a constant is combined with other input, for example by concatenation, the call site needs its own review and its own justification.

> **Note:** As with the build commands above, PowerShell users need to escape each `-D` with a backtick.

### Spotless

The `SPOTLESS` profile applies source code standards with the [Spotless Maven plugin](https://github.com/diffplug/spotless/tree/main/plugin-maven). In `.java` files it enforces LF line endings, removes unused imports, and orders imports as hapi-fhir does: other imports, then `java` and `javax`, then static imports. Spotless isn't bound to a build phase, so it only runs when you call one of its goals.

Always give the profile (`-P SPOTLESS`). Without it, `mvn spotless:apply` runs with the settings the hapi-fhir parent pom brings, not these, so it doesn't fix what the check reports. When the check fails, Spotless itself says "Run 'mvn spotless:apply' to fix these violations": it means the command below, with the profile.

To apply the standards to the whole project, or to a single module:
```
mvn spotless:apply -P SPOTLESS
mvn spotless:apply -P SPOTLESS -pl org.hl7.fhir.r4
```

To report files that don't meet the standards, without changing them:
```
mvn spotless:check -P SPOTLESS
```

The [Spotless workflow](.github/workflows/spotless.yml) runs this check, and the one for the core generator, on every pull request.

`org.hl7.fhir.core.generator` isn't a module of the root pom, so run Spotless for it separately. This also covers its templates in `configuration/` and `add-ons-config*/`:
```
mvn -f org.hl7.fhir.core.generator/pom.xml spotless:apply -P SPOTLESS
```

Generated code is included. The code generators write LF line endings, so regenerating doesn't undo the standard.

### Using Claude Code

This repository includes shared Claude Code configuration: [CLAUDE.md](CLAUDE.md) and the [.claude/](.claude/) folder ([review skills](.claude/skills/), a [reviewer agent](.claude/agents/fhir-core-reviewer.md), and [path-specific rules](.claude/rules/)). It's picked up automatically when you run `claude` in the repo, and by the Claude Code desktop app, web app and IDE extensions. Other AI coding tools may read only CLAUDE.md, if they read it at all.

The setup assumes you have:

- the GitHub CLI (`gh`) installed and logged in. The review skills use it to read PRs and search code.
- [recheck](https://makenowjust-labs.github.io/recheck/), for the [regex safety check](.claude/skills/regex/). On any OS, run `gh release download v5.0.0-beta.2 --repo makenowjust-labs/recheck --pattern recheck.jar --dir "$HOME/.recheck"`. It runs on the Java 17 that the build already needs. The skill also uses a native `recheck` binary if one is on your `PATH`.
- ideally, local checkouts of fhir-ig-publisher, fhir-test-cases, kindling and validator-wrapper (and hapi-fhir if you have it), so the reviewing agents can check for downstream use. Claude asks before searching hapi-fhir, because it's very large. The checkouts can be anywhere, because Claude finds them by git remote. Without them, the reviewing agents use `gh search code`, which is slower and less complete.

The review skills ask which model to use and recommend Opus. The reviewer agent always runs at high effort, so reviews use a fair amount of your usage. See [.claude/README.md](.claude/README.md) for the skills, the optional permission settings, and how to use [/pre-pr-review](.claude/skills/pre-pr-review/SKILL.md) before opening a PR.

## Releases

The built binary for the FHIR command-line validator is released through [GitHub releases][Link-GithubReleases] and can be downloaded directly [here][Link-GithubZipRelease]. For instructions on using this validator visit the [FHIR Validator Confluence page][Link-ConfluenceValidator].

All build artifacts are published on [Maven Central][Link-MavenCentral].

### Current Versions

|          Artifact           |                                  Release                                   |                Snapshot                |
|:---------------------------:|:--------------------------------------------------------------------------:|:--------------------------------------:|
|      org.hl7.fhir.core      |           [![Badge-maven-release-core]][Link-maven-release-core]           |      ![Badge-maven-snapshot-core]      |
|   org.hl7.fhir.convertors   |     [![Badge-maven-release-convertors]][Link-maven-release-convertors]     |   ![Badge-maven-snapshot-convertors]   |
|     org.hl7.fhir.dstu2      |          [![Badge-maven-release-dstu2]][Link-maven-release-dstu2]          |     ![Badge-maven-snapshot-dstu2]      |
|  org.hl7.fhir.dstu2016may   |    [![Badge-maven-release-dstu2016may]][Link-maven-release-dstu2016may]    |  ![Badge-maven-snapshot-dstu2016may]   |
|     org.hl7.fhir.dstu3      |          [![Badge-maven-release-dstu3]][Link-maven-release-dstu3]          |     ![Badge-maven-snapshot-dstu3]      |
| org.hl7.fhir.dstu3.support  |  [![Badge-maven-release-dstu3-support]][Link-maven-release-dstu3-support]  | ![Badge-maven-snapshot-dstu3-support]  |
|     org.hl7.fhir.model      |          [![Badge-maven-release-model]][Link-maven-release-model]          |     ![Badge-maven-snapshot-model]      |
|       org.hl7.fhir.r4       |             [![Badge-maven-release-r4]][Link-maven-release-r4]             |       ![Badge-maven-snapshot-r4]       |
|      org.hl7.fhir.r4b       |            [![Badge-maven-release-r4b]][Link-maven-release-r4b]            |      ![Badge-maven-snapshot-r4b]       |
|       org.hl7.fhir.r5       |             [![Badge-maven-release-r5]][Link-maven-release-r5]             |       ![Badge-maven-snapshot-r5]       |
|    org.hl7.fhir.support     |        [![Badge-maven-release-support]][Link-maven-release-support]        |    ![Badge-maven-snapshot-support]     |
|   org.hl7.fhir.utilities    |      [![Badge-maven-release-utilities]][Link-maven-release-utilities]      |   ![Badge-maven-snapshot-utilities]    |
|   org.hl7.fhir.validation   |     [![Badge-maven-release-validation]][Link-maven-release-validation]     |   ![Badge-maven-snapshot-validation]   |


To use the most recent SNAPSHOT builds of these artifacts in your project will need to add the following repository to your `pom.xml` or `build.gradle.kts` file.

###### pom.xml
```xml
<repository>
  <name>Central Portal Snapshots</name>
  <id>central-portal-snapshots</id>
  <url>https://central.sonatype.com/repository/maven-snapshots/</url>
  <releases>
    <enabled>false</enabled>
  </releases>
  <snapshots>
    <enabled>true</enabled>
  </snapshots>
</repository>
```
###### build.gradle.kts

```kts
repositories {
    maven {
        name = "Central Portal Snapshots"
        url = URI("https://central.sonatype.com/repository/maven-snapshots/")

        content {
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.utilities")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.dstu2")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.dstu2016may")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.dstu3")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.dstu3.support")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.model")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.r4")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.r4b")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.r5")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.support")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.convertors")
            includeModule("ca.uhn.hapi.fhir", "org.hl7.fhir.validation")
        }
    }
}
```

After adding the necessary repositories, you can include the libraries as follows:

##### org.hl7.fhir.validation
###### Maven
```xml
<dependency>
    <groupId>ca.uhn.hapi.fhir</groupId>
    <artifactId>org.hl7.fhir.validation</artifactId>
    <version>(latest version)</version>
</dependency>
```

###### Gradle
```groovy
compile group: 'ca.uhn.hapi.fhir', name: 'org.hl7.fhir.validation', version: '(latest version)'
```

##### org.hl7.fhir.dstu2
###### Maven
```xml
<dependency>
    <groupId>ca.uhn.hapi.fhir</groupId>
    <artifactId>hapi-fhir-structures-dstu2</artifactId>
    <version>(latest version)</version>
</dependency>
```

###### Gradle
```groovy
compile group: 'ca.uhn.hapi.fhir', name: 'hapi-fhir-structures-dstu2', version: '(latest version)'
```

##### org.hl7.fhir.dstu3
###### Maven
```xml
<dependency>
    <groupId>ca.uhn.hapi.fhir</groupId>
    <artifactId>hapi-fhir-structures-dstu3</artifactId>
    <version>(latest version)</version>
</dependency>
```

###### Gradle
```groovy
compile group: 'ca.uhn.hapi.fhir', name: 'hapi-fhir-structures-dstu3', version: '(latest version)'
```

##### org.hl7.fhir.r4
###### Maven
```xml
<dependency>
    <groupId>ca.uhn.hapi.fhir</groupId>
    <artifactId>hapi-fhir-structures-r4</artifactId>
    <version>(latest version)</version>
</dependency>
```

###### Gradle
```groovy
compile group: 'ca.uhn.hapi.fhir', name: 'hapi-fhir-structures-r4', version: '(latest version)'
```

##### org.hl7.fhir.r5
###### Maven
```xml
<dependency>
    <groupId>ca.uhn.hapi.fhir</groupId>
    <artifactId>hapi-fhir-structures-r5</artifactId>
    <version>(latest version)</version>
</dependency>
```

###### Gradle
```groovy
compile group: 'ca.uhn.hapi.fhir', name: 'hapi-fhir-structures-r5', version: '(latest version)'
```
## CI/CD

All integration and delivery done on Azure pipelines. Azure project can be viewed [here][Link-AzureProject].

* **Pull Request Pipeline** is automatically run for every Pull Request to ensure that the project can be built via maven. [[Azure Pipeline]][Link-AzurePullRequestPipeline] [[source]](pull-request-pipeline.yml)
* **Master Branch Pipeline** is automatically run whenever code is merged to the master branch and builds the SNAPSHOT binaries distributed to OSSRH [[Azure Pipeline]][Link-AzureMasterPipeline][[source]](master-branch-pipeline.yml)
* **Release Branch Pipeline** is run manually whenever a release is ready to be made. It builds the [release binaries](#releases), distributes them to artifact repositories and sends release notifications. [[Azure Pipeline]][Link-AzureReleasePipeline][[source]](release-branch-pipeline.yml)

The pull request and master branch pipelines test against the fhir-test-cases commit pinned by `validator_test_case_commit` in [pom.xml](pom.xml), built from source, and not against the latest fhir-test-cases snapshot, so new test cases reach core's builds only when core pins them. To change test cases along with core:

1. Push the test cases to a branch of [fhir-test-cases](https://github.com/FHIR/fhir-test-cases), and pin it in the core pull request with `.azure/fhir-test-cases/pin.sh <branch>`, which sets `validator_test_case_commit` and `validator_test_case_version`. The tests run against that commit, but the pull request pipeline fails until it is on fhir-test-cases master.
2. Merge the fhir-test-cases pull request with a merge commit, so the pinned commit stays in master's history, and rerun the core pull request pipeline.
3. Merge the core pull request.

`.azure/fhir-test-cases/pin.sh` with no argument pins the head of fhir-test-cases master. Local builds still resolve the fhir-test-cases snapshot from Maven.

A brief overview of our publishing process is [here][Link-Publishing].

For more detailed instructions on cutting a release, please read [the wiki][Link-PublishingRelease]

## Maintenance

Have you found an issue? Do you have a feature request? Great! Submit it [here][Link-GithubIssues] and we'll try to fix it as soon as possible.

This project is maintained by [Grahame Grieve][Link-grahameGithub], [James Agnew][Link-jamesGithub], [David Otasek][Link-davidGithub], and [Mark Iantorno][Link-markGithub] on behalf of the FHIR community.


[Link-ConfluenceValidator]: https://confluence.hl7.org/display/FHIR/Using+the+FHIR+Validator

[Link-SnapshotPipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_build/latest?definitionId=17&branchName=master

[Link-AzureProject]: https://dev.azure.com/fhir-pipelines/fhir-core-library
[Link-AzureMasterPipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_build/latest?definitionId=29&branchName=master
[Link-AzurePullRequestPipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_build?definitionId=31
[Link-AzureReleasePipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_build?definitionId=30

[Link-MavenCentral]: https://central.sonatype.org/
[Link-davidGithub]: https://github.com/dotasek
[Link-grahameGithub]: https://github.com/grahamegrieve
[Link-jamesGithub]: https://github.com/jamesagnew
[Link-markGithub]: https://github.com/markiantorno
[Link-PublishingRelease]: https://hl7.github.io/docs/ci-cd-building-release
[Link-Publishing]: https://hl7.github.io/docs/ci-cd-publishing-binaries
[Link-GithubIssues]: https://github.com/hapifhir/org.hl7.fhir.core/issues
[Link-GithubReleases]: https://github.com/hapifhir/org.hl7.fhir.core/releases
[Link-GithubZipRelease]: https://github.com/hapifhir/org.hl7.fhir.core/releases/latest/download/validator_cli.jar

[Badge-BuildPipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_apis/build/status/Master%20Branch%20Pipeline?branchName=master
[Badge-SnapshotPipeline]: https://dev.azure.com/fhir-pipelines/fhir-core-library/_apis/build/status/Module%20SNAPSHOT%20Publisher?branchName=master

<!--- Maven Release Links --->
[Link-maven-release-core]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.core
[Link-maven-release-convertors]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.convertors
[Link-maven-release-dstu2]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.dstu2
[Link-maven-release-dstu2016may]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.dstu2016may
[Link-maven-release-dstu3]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.dstu3
[Link-maven-release-dstu3-support]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.dstu3.support
[Link-maven-release-model]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.model
[Link-maven-release-r4]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.r4
[Link-maven-release-r4b]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.r4b
[Link-maven-release-r5]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.r5
[Link-maven-release-support]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.support
[Link-maven-release-utilities]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.utilities
[Link-maven-release-validation]: https://central.sonatype.com/artifact/ca.uhn.hapi.fhir/org.hl7.fhir.validation

<!--- Maven Release Badges --->
[Badge-maven-release-core]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.core%2Fmaven-metadata.xml
[Badge-maven-release-convertors]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.convertors%2Fmaven-metadata.xml
[Badge-maven-release-dstu2]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu2%2Fmaven-metadata.xml
[Badge-maven-release-dstu2016may]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu2016may%2Fmaven-metadata.xml
[Badge-maven-release-dstu3]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu3%2Fmaven-metadata.xml
[Badge-maven-release-dstu3-support]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu3.support%2Fmaven-metadata.xml
[Badge-maven-release-model]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.model%2Fmaven-metadata.xml
[Badge-maven-release-r4]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r4%2Fmaven-metadata.xml
[Badge-maven-release-r4b]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r4b%2Fmaven-metadata.xml
[Badge-maven-release-r5]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r5%2Fmaven-metadata.xml
[Badge-maven-release-support]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.support%2Fmaven-metadata.xml
[Badge-maven-release-utilities]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.utilities%2Fmaven-metadata.xml
[Badge-maven-release-validation]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.validation%2Fmaven-metadata.xml

<!--- Maven SNAPSHOT badges --->
[Badge-maven-snapshot-core]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.core%2Fmaven-metadata.xml
[Badge-maven-snapshot-convertors]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.convertors%2Fmaven-metadata.xml
[Badge-maven-snapshot-dstu2]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu2%2Fmaven-metadata.xml
[Badge-maven-snapshot-dstu2016may]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu2016may%2Fmaven-metadata.xml
[Badge-maven-snapshot-dstu3]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu3%2Fmaven-metadata.xml
[Badge-maven-snapshot-dstu3-support]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.dstu3.support%2Fmaven-metadata.xml
[Badge-maven-snapshot-model]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.model%2Fmaven-metadata.xml
[Badge-maven-snapshot-r4]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r4%2Fmaven-metadata.xml
[Badge-maven-snapshot-r4b]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r4b%2Fmaven-metadata.xml
[Badge-maven-snapshot-r5]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.r5%2Fmaven-metadata.xml
[Badge-maven-snapshot-support]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.support%2Fmaven-metadata.xml
[Badge-maven-snapshot-utilities]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.utilities%2Fmaven-metadata.xml
[Badge-maven-snapshot-validation]: https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fca%2Fuhn%2Fhapi%2Ffhir%2Forg.hl7.fhir.validation%2Fmaven-metadata.xml
