# Localizing FHIR tools

This module supplies translated validation messages and rendering phrases to the FHIR
Validator and other tools that use the core library, including the IG Publisher.
The examples below use Czech (`cs`). Run shell commands from the core repository root.

## Files and responsibilities

Paths in this table are relative to [src/main/resources](src/main/resources).

| File | Purpose | How to maintain it |
| --- | --- | --- |
| `Messages.properties` | English validation messages | Developers maintain the English source and corresponding `I18nConstants` constants. |
| `rendering-phrases.properties` | English labels, explanatory text, and narrative phrases | Developers maintain the English source and corresponding `RenderingI18nContext` constants. |
| `source/validator-messages-cs.po` | Czech validation translations | Generate the entry structure, then edit the translations. |
| `source/rendering-phrases-cs.po` | Czech rendering translations | Generate the entry structure, then edit the translations. |
| `Messages_cs.properties` | Validation translations loaded by Java | Generate from the PO file; maintain its first-line plural mapping when adding or correcting a locale. |
| `rendering-phrases_cs.properties` | Rendering translations loaded by Java | Generate from the PO file; maintain its first-line plural mapping when adding or correcting a locale. |
| `translations-control.ini` | Languages processed by the generator and the number of PO plural forms | Maintain when adding a locale or correcting its plural configuration. |

The regular runtime loads the translated `.properties` resources packaged in the JAR.
Editing a `.po` file alone does not update those resources. Runtime PO overrides are
available for previewing translations, as described below.

These bundles translate library messages and generated narratives. They do not translate
every command-line message, log entry, terminology designation, or piece of authored IG
content. A consuming application may also maintain its own translation bundles.

## Update an existing translation

1. Update the local core, IG Publisher, and FHIRsmith checkouts used for generation.
2. Run `POGenerator` to synchronize PO entries with the current English properties.
   It adds new entries, removes entries absent from the source, marks changed translations
   as outdated, and updates generated properties.
3. Translate empty `msgstr` values and review translations marked with `!!`.
   Fill every applicable plural form, including missing forms in otherwise translated entries.
4. Run `POGenerator` again to produce the final translated `.properties` files.
5. Verify the generated files and actual output, then commit both the PO sources and
   generated properties.

The English `.properties` files are authoritative for entry identifiers and source wording.
Let the generator maintain `msgid`, `msgid_plural`, `msgctxt`, reference comments, and ordering;
edit `msgstr` and `msgstr[n]` for translation.

Some English properties contain only a placeholder, such as `{0}`. The generator
deliberately skips those entries because they do not contain translatable wording.
Generated `-- no content: do not translate ... --` text is also a technical placeholder,
not an untranslated phrase: leave its translation empty, while translating any real
plural alternatives belonging to the same entry.

## Run the generator

Use JDK 17 or newer and the repository's Maven wrapper. `POGenerator` requires three
existing checkout directories, in this order:

| Argument | Checkout | Use |
| --- | --- | --- |
| `core` | `org.hl7.fhir.core` | Read English messages and Java constants; write PO and translated properties files. |
| `igpub` | `fhir-ig-publisher` | Read Java code to find uses of the constants. |
| `fhirsmith` | FHIRsmith | Read JavaScript code to find uses of message identifiers. |

Replace the example paths with your checkout locations. Quote each path inside
`exec.args` if it contains spaces.

```bash
./mvnw -pl org.hl7.fhir.utilities compile \
  org.codehaus.mojo:exec-maven-plugin:java \
  -Dexec.mainClass=org.hl7.fhir.utilities.i18n.POGenerator \
  -Dexec.args="/path/to/org.hl7.fhir.core /path/to/fhir-ig-publisher /path/to/FHIRsmith"
```

For help, use the same command with `-Dexec.args="-help"`.
In an IDE, run `org.hl7.fhir.utilities.i18n.POGenerator` with the utilities module's
classpath and the three paths as program arguments.

The command processes **all languages** listed in `translations-control.ini`, as well
as the English PO files. It has no locale-selection argument. Review the complete diff
after running it. The generator checks consistency before writing translation files;
if that check fails, resolve the reported source/constant inconsistencies and rerun it.
Look for `Finished` in the output rather than relying solely on the process exit code.

Implementation: [POGenerator.java](src/main/java/org/hl7/fhir/utilities/i18n/POGenerator.java).

## Plural forms and the properties headers

The first line of each translated properties file defines how PO indexes map to runtime
plural suffixes. For Czech, the two headers must be:

```properties
# InstanceValidator = one,few,other
```

```properties
# Rendering = one,few,other
```

`InstanceValidator` and `Rendering` describe the message bundles. The generator reads
the comma-separated list after `=` and preserves the header when rewriting the file.
Although the line starts with `#`, it is metadata used by the translation tools.

For the integer counts used by the core plural formatter:

| PO index | Suffix | Czech counts | Example |
| --- | --- | --- | --- |
| `msgstr[0]` | `one` | 1 | `1 člen` |
| `msgstr[1]` | `few` | 2, 3, 4 | `2 členové` |
| `msgstr[2]` | `other` | 0 and 5 or more | `0 členů`, `5 členů`, `21 členů` |

The corresponding `translations-control.ini` entry is `cs=3`. This number controls the
number of PO forms; the properties header controls their order and runtime names.
Both settings must agree with the translations. For example, `one,other` would map
`msgstr[1]` to `_other` and omit the third form, even if the PO file contains all three.

At runtime, `I18nBase` uses ICU rules for the selected locale to choose a suffix.
Category names are language-specific: `many` does not simply mean a large count.
In Czech it covers decimal quantities, while whole numbers such as 5 use `other`.
The current core plural formatter accepts `Integer`, so Czech uses the three categories
above. Do not copy another language's plural header without checking its ICU rules.

## Translation rules

- Preserve parameter indexes such as `{0}` and `{1}`. Their positions in a sentence may
  change, but each form must retain the parameters used by its English counterpart.
- Preserve FHIR element names, code values, URLs, and HTML structure unless the source
  explicitly identifies them as text to translate.
- Use UTF-8. Escape quotes inside PO strings as `\"`.
- Messages use Java `MessageFormat`: a literal apostrophe must be doubled (`''`).
  For example, preserve `''{0}''` when quoting a substituted value.
- An `!!` prefix marks a translation whose English source changed. Review the new source,
  correct or confirm the translation, then remove the prefix. Do not merely remove the
  marker without reviewing the wording.
- A singular form can use different parameters from its plural source. Validate
  `msgstr[0]` against `msgid`, and the remaining forms against `msgid_plural`.

## Add a language

1. Choose a locale tag and use the established filename convention: for example,
   `validator-messages-cs.po` and `rendering-phrases-cs.po`. Regional PO filenames use
   underscores, such as `pt_BR`; CLI locale tags use BCP 47 hyphens, such as `pt-BR`.
2. Add the language and PO plural count to `translations-control.ini`.
3. Create both translated `.properties` files with the correct first-line plural mapping.
   The generator reads these existing headers; it does not infer the order from the locale.
4. Run the generator to create the PO entries, translate them, and regenerate properties.
5. Add the locale to `I18nCoverageTest` when including it in the coverage report, and
   verify actual plural selection for that locale.

## Preview and verify

Select Czech messages with the validator's `-locale` option:

```bash
java -jar validator_cli.jar patient.json -locale cs
```

`-language` serves a different purpose: it selects the language for validating coding
display text when the resource does not specify a language. Use `-locale` for tool messages.
In library code, set the relevant validation or rendering context's locale explicitly,
for example with `setLocale(Locale.forLanguageTag("cs"))`.

A validator built from code supporting PO overrides can load work-in-progress translations:

```bash
java -jar validator_cli.jar patient.json -locale cs \
  -po org.hl7.fhir.utilities/src/main/resources/source/validator-messages-cs.po \
  -po org.hl7.fhir.utilities/src/main/resources/source/rendering-phrases-cs.po \
  -po-stale-handling warn
```

`-po` is repeatable. `-po-dir` loads PO files from a directory. Stale handling can be
`include` (default), `exclude` (fall back to English), or `warn` (include and log).
The loader uses the plural mapping from the properties resources **inside the JAR**.
Editing a local properties header will not fix an older JAR's mapping; rebuild the tool
when changing those headers. Use a matching tool build when checking the final result.

Before contributing translations:

1. Check for empty real translations and unresolved `!!` markers. Confirm all applicable
   plural indexes are present and nonempty.
2. Compare parameters, links, and markup with the English source. Verify PO parsing and
   Java `MessageFormat` formatting, including apostrophes and non-ASCII characters.
3. Exercise counts 0, 1, 2, 4, 5, and 21 in Czech, plus representative validation failures
   and rendered narratives. Reading the PO file alone does not verify runtime suffix mapping.
4. Run relevant utilities tests, for example:

   ```bash
   ./mvnw -pl org.hl7.fhir.utilities \
     -Dtest=I18nBaseTest,I18nBaseDefaultLocaleFallbackTest,RuntimePOLoaderTest test
   ```

5. Generate a coverage report if needed:

   ```bash
   ./mvnw -pl org.hl7.fhir.utilities \
     -Dtest=I18nCoverageTest#testPhraseCoverage test
   ```

   The test prints CSV by default; `I18N_COVERAGE_FILE` selects an output file. Coverage
   measures generated properties, not PO completeness or translation quality. The current
   test uses the source locale's plural suffixes while inspecting translated bundles, so
   it is not a check that every target-language plural category has been translated.

6. Review `git diff` and include the translated PO sources, generated properties, and any
   intentional configuration changes. Preserve the existing line-ending conventions.

## What happens after a commit or push?

The checked-in Maven and CI configuration does not run `POGenerator` automatically.
Run it before contributing translation changes; a normal build packages the existing
properties resources.

The [master pipeline](../master-branch-pipeline.yml) runs a coverage job after pushes
to `master`. It updates `i18n-coverage.csv` and `i18n-coverage-table.png`; it does not
regenerate the PO or properties files.

[transifex.yml](../transifex.yml) declares PO paths for Transifex integration. It does
not invoke `POGenerator`. Automation configured outside this repository must be checked
separately.
