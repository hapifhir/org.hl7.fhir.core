---
name: regex
description: Uses locally installed regex tools to test regular expressions for common issues such as catastrophic backtracking. Use when a regex is mentioned in a prompt or modified in the current branch.
---

# Regex Skill

Regexes need to be both safe and correct. They should not be vulnerable to catastrophic backtracking, and care should be taken to ensure that if they need to match entire strings, they are designed to match the entire string. Several useful tools for this are included in the subsections of this skill.

## OpenSSF guide

The following guide should be used to evaluate regular expressions from a security standpoint: https://best.openssf.org/Correctly-Using-Regular-Expressions

## Owasp description of Catastrophic Backtracking

The following guide should be used to evaluate regular expressions for catastrophic backtracking:
https://owasp.org/www-community/attacks/Regular_expression_Denial_of_Service_-_ReDoS

## recheck command line

Use recheck (https://makenowjust-labs.github.io/recheck/) to evaluate a regex for catastrophic backtracking.

### Find recheck

1. If `recheck` is on `PATH`, use `recheck`.
2. Otherwise, if `$HOME/.recheck/recheck.jar` exists, use `java -jar "$HOME/.recheck/recheck.jar"`.
3. Otherwise, tell the user that recheck isn't installed and give them the install command below. Don't install it yourself.

### Install

The recommended install works on any OS. It needs Java 17+ and `gh`, which this project already uses:

```shell
gh release download v5.0.0-beta.2 --repo makenowjust-labs/recheck --pattern recheck.jar --dir "$HOME/.recheck"
```

Use 5.0.0-beta.2 or later, because the stable 4.x releases have no Java dialect.

A native binary starts faster, in about 20 ms instead of about 1 s. To use one, download the asset for your platform from the same release and put it on `PATH` as `recheck`. The assets are `recheck-linux-x64`, `recheck-linux-arm64`, `recheck-macos-x64`, `recheck-macos-arm64` and `recheck-windows-x64.exe`.

### Run

```shell
recheck --dialect=java '/myregex/'
```

- The pattern is a `/.../flags` literal. Escape any unescaped `/` in the regex as `\/`.
- recheck checks with find semantics. If the Java code calls `String.matches()` or `Matcher.matches()`, check `^(?:myregex)$` instead.
- Add `--json` for machine-readable output. It includes the attack string, as `attack.pumps` and `attack.suffix`.
- Keep the default `--checker=auto`. `automaton` can time out or give up on back-references, and `fuzz` can miss real attacks.

The output gives a `Status` (`safe`, `vulnerable` or `unknown`), a `Complexity`, an attack string and a hotspot that marks the problem part of the regex.

### Reading the results for Java

- `vulnerable` with polynomial complexity is reliable.
- `vulnerable` with exponential complexity is usually real, but JDK 9+ memoisation often makes it polynomial instead. Alternation inside a loop, such as `(a|aa)+` or `(\s|\h)+`, is often linear on the JDK.
  - To confirm, time the attack string on the JDK with the pump repeated to 10,000 or more characters.
  - The recheck attack string is only about 30 characters long, which is too short to show polynomial growth.
- `safe` means there is no time blow-up. It says nothing about `StackOverflowError` from repeated groups, so also apply the SonarQube check below.
- Don't use `--runtime-attack-timeout` with the Java dialect. It only runs the short attack strings, so it refutes real attacks and reports them as `safe (fuzz)`.

## SonarQube rule for catastrophic backtracking

SonarQube evaluates regexs using the following project: https://github.com/SonarSource/sonar-java/ 

In particular, the logic in java-checks/src/main/java/org/sonar/java/checks/regex/RegexStackOverflowCheck.java is used to evaluate if a regex is potentially vulnerable.

## Java-specific checks in this repo

- Prefer the existing `org.hl7.fhir.utilities.regex.RegexTimeout` helper when evaluating a regex that comes from user content, such as a CodeSystem or profile. Check whether the timeout applies per call, and how many times the regex is evaluated per input.
- `String.split(regex)` drops trailing empty strings. Use `split(regex, -1)` when an empty last field matters.
- `matches()` anchors the whole string; `find()` doesn't. Check which one the code needs.

## SpotBugs regex usage detector

SpotBugs reports every call that compiles a regex (`REGEX_EXPLICIT_PATTERN_USAGE`, `REGEX_IMPLICIT_STRING_USAGE`, `REGEX_UTILS_USAGE`), and the SpotBugs workflow fails on any that aren't suppressed. Read the "Regex usage detector" section of `README.md` for where a suppression goes and for the `RegexConstants` convention.

When adding or reviewing a suppression:
- Review the regex with this skill first. The justification must say why that regex is safe, and must match the regex the call actually uses.
- Put the suppression on the narrowest element that works. Suppressions on local variables have no effect.
- Prefer an existing `RegexConstants` constant to a new inline regex. The standard `RegexConstants` justification is only valid if the pattern is purely that constant, and if the constant has a review comment in `RegexConstants`.
- Remove suppressions that no longer cover a regex call.
