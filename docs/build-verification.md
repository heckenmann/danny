# Build verification

Run `./gradlew check` for the canonical project quality gate. The named groups
below are entry points for targeted checks, not replacements for the full gate.
Individual failed tasks keep their file, module, or rule-specific diagnostics.

| Domain | Entry point | Existing rules retained |
| --- | --- | --- |
| Architecture | `architectureCheck` | Explicit project dependencies, compiled module links, Reactor isolation and autonomous Reactor contracts, application desktop API boundary |
| Kotlin source | `sourceQualityCheck` | KtLint formatting, KDoc, effective lines per file, unused declarations, production suppression policy |
| Build consistency | `buildConsistencyCheck` | Generated branding, centralized versions, JDK/toolchain and KtLint/compiler compatibility |
| Documentation | `documentationCheck` | Use-case consistency |
| Behavioral and coverage | `check`, `test` | All existing module checks and tests, release integration checks, 80% aggregate line coverage |
| Packaging | `verifyPackages`, platform and release workflow | Executable JAR and platform-specific launcher/package checks, with the existing platform restrictions |

The authoritative module allowlist is in `ModuleArchitecture.kt` in the
[build logic](../build-logic/src/main/kotlin/de/heckenmann/danny/buildlogic/ModuleArchitecture.kt). In particular, UI depends on the protocol rather than
application implementation, and desktop is the composition layer. Add or
update a focused verification task, then attach it to the relevant domain;
keep module-local entry points in module `check` when needed. Add a regression
test before replacing an enforcement mechanism.

Platform-specific packaging stays separate; the ordinary module checks retain
their existing distribution metadata checks.

## Shared build conventions

Root toolchain verification, test coverage aggregation, KtLint verification, and the
shared Detekt setup live in `build-logic`. The JVM plugin configures the shared Java
release and checks the configured JDK, actual compiler and test launcher. The coverage
plugin runs the existing module tests once and gives the report and the blocking
80% line check the same filtered classes. The module-level `danny.test-conventions`
plugin continues to own headless test defaults.

### Build configuration ownership and audit

Settings owns module registration, plugin resolution and release-version setup;
the version catalog owns toolchain, bytecode, dependency and plugin pins. Each
module still owns its plugins, dependency declarations and source sets. Root
`check`, `build` and `verifyPackages` remain the project entry points.

| Responsibility before extraction | Owner after extraction | Stable contract |
| --- | --- | --- |
| Root JVM toolchain and verification wiring | `danny.jvm-verification` | Shared Java release; compiler and test-launcher verification |
| Root test aggregation and coverage configuration | `danny.coverage-aggregation` | Existing 17 test modules, four output exclusions, 80% line threshold |
| Root lint aggregation and compiler guard | `danny.ktlint-verification` | `ktlintCheck`, `verifyKtlintCompilerCompatibility` |
| Repeated Detekt version configuration | `danny.detekt-conventions` | Catalog version, existing task names and analysis scopes |
| Platform-specific package tasks | Desktop module | Existing `verifyPackages` delegation, Compose and jpackage entry points |
| Version output, root branding and cross-project inventory | Root build | Existing task names and report paths; no duplicate plugin or inventory |

Keep project-wide lifecycle orchestration in the root. Preserve the existing
settings-level version check and typed branding task rather than moving them
into new wrappers. Native packaging and the architecture/source policy remain
separate work; this extraction does not relax either.

Task configuration in the new plugins uses lazy registrations and task
providers. The existing reporting tasks intentionally resolve classpaths
during task execution, not configuration. They still capture Gradle project
state in their task actions, and the inventory workflow explicitly disables
the configuration cache; do not treat successful ordinary CI as evidence that
the configuration cache is supported. Preserve the verification commands in
`.github/workflows/test.yml` and the inventory matrix in
`.github/workflows/license-inventory.yml`.

### Verification evidence

The conventions candidate passed `tasks --all`, `build`, `ktlintCheck check test`,
`verifyPackages`, both release-tool test suites and all four license inventory
jobs in [GitHub Actions](https://github.com/heckenmann/danny/actions/runs/50599500175).
A diagnostic `check --dry-run --configuration-cache` found 49 problems across
test tasks, Kotlin compiler compatibility checks, and existing application
metadata and source-policy checks. Configuration cache remains off; enabling
it is a separate change and must not weaken these checks.

The observed Gradle verification took 6m26s before and 8m50s after, with the
same counts of executed and cached tasks in those runs. Both runs already had
up-to-date build logic at the start of verification. These independent CI
samples do not isolate configuration time or establish a performance trend.

## Test execution and coverage

A normal Gradle test run, locally or in CI, runs four isolated application TLS test classes in
`:application:isolatedJupiterTest`. A single JVM runs eligible classes concurrently, while test methods
within a class remain sequential. The JUnit pool is capped at four threads and uses at most half the
configured Gradle worker budget, rounded down to at least one thread. Other application tests keep
their existing Gradle fork policy. Compose UI and native tests do not adopt this Jupiter pool.

Explicit Gradle `--tests` invocations retain the existing selection in `:application:test`, including
the isolated classes, without adding the unrequested suite. Normal runs combine both application
JaCoCo files in module and root coverage reporting and verification.

To benchmark changes, use repeated warm runs at the same commit, JDK, Gradle worker and fork limits.
Compare elapsed time, memory pressure, and test identities across both application reports to detect
omitted or duplicate tests.

## Architecture checks

`verifyModuleDependencies` checks the exact declared production Gradle edges.
`verifyCompiledArchitecture` uses ArchUnit on production class outputs to verify
actual JVM dependencies, including signatures, inheritance, annotations and code
references. It permits links through the declared transitive graph (for example,
UI uses protocol and its exported model and task types; application composes
providers and tools). UI still cannot link to Spring or backend packages.
The compiled check intentionally does not reject unused imports, comments or
plain strings: they are not JVM links. Regression tests run through the same
architecture gate. Keep the module graph and fixtures in sync when adding a
layer. `ProductName.kt` is deliberately compiled into both `:model-core` and
`:release-tools`; it keeps both owning modules in the analysis. All other
classes still require a unique owner.

Scoped Detekt import policies report Kotlin imports through `ForbiddenImport`. The same
architecture tasks retain the previous source policy for references outside reported imports,
including fully qualified names. The explicit dependency graph, Reactor classpaths and
server execution restrictions are checked separately. The desktop gRPC source rule runs
through Detekt; \`verifyModuleDependencies\` still checks the Gradle graph and invokes the
transport rule. The desktop API check also scans the same Java, properties, Markdown and root
build scripts as before.

## Kotlin source policies

The Desktop API and 300-effective-line checks include the implementation source roots
mapped to \`:provider-standard\` and \`:tool-standard\`, not only their aggregators.
The 300-effective-line limit uses the existing counting algorithm.
The `locAndPackageSizeCheck` entry point remains available. The autonomous Reactor gate combines
the existing scoped source checks with Detekt's type-resolved `ForbiddenMethodCall` in the
application's production analysis. Tests, other modules, and non-autonomous application code do not
gain this typed rule.

## Centralized Gradle versions

\`verifyCentralizedVersions\` runs the Detekt source policy on the same module
\`build.gradle.kts\` scripts, rejecting inline plugin, dependency, and project versions.
It does not replace Gradle's checks of resolved versions, dependencies, or toolchains.

## Kotlin file headers

Start each handwritten Kotlin source (`.kt`) with this ordinary block comment,
before file annotations, the package declaration or imports:

```kotlin
/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */
```

This records the repository's MIT terms and provenance without duplicating
declaration KDoc. Keep purpose, behavior and regression explanations next to the
declarations they describe. Do not overwrite an existing third-party notice;
keep third-party and generated sources in their designated directories.

Run `./gradlew verifyKotlinFileHeaders` directly or through `check`. The
Detekt task scans all first-party Kotlin sources, including tests and build logic,
not only files changed in the current branch. It skips build output, generated,
vendor, vendored, and third-party directories and Gradle/IDE metadata. It does
not enforce prose or inspect KDoc.

## Kotlin complexity (Detekt)

The root `check` runs one Detekt analysis. Use `./gradlew :detekt` to run it on its own.
KtLint still checks formatting. The Detekt configuration is in
[`config/detekt/complexity.yml`](../config/detekt/complexity.yml).

- Scope: handwritten `.kt` files in the main and test Kotlin source sets of the application
  and Gradle subprojects. Build outputs, included build tooling and directories named
  `generated` are outside this source scan.
- Limits: cyclomatic complexity **14**, nested block depth **4**, and method length **60**.
  Compose uses the same limits; review of the inventory found substantive nesting and
  branching as well as long composables, so there is no blanket UI exemption.
- The Checkstyle report is at `build/reports/detekt/complexity.xml`. GitHub retains it as
  `detekt-complexity-report` when available. It includes the path, line and rule for new findings.

The [checked-in baseline](../config/detekt/complexity-baseline.xml) records only existing
findings: 96 cyclomatic complexity, 8 nested block depth, and 168 long methods on
the initial JDK 27 run. No manual suppressions were introduced. When fixing a finding,
remove its matching entry from the baseline and run `./gradlew check`. Do not regenerate the
baseline to make an unrelated change pass. If a deliberately reviewed rollout or rule
change needs a new baseline, use `./gradlew :detektBaseline` locally and inspect the XML
diff against the report before committing. CI does not regenerate the baseline.

## Public Kotlin KDoc (Detekt)

Detekt checks public classes, interfaces, objects, and functions in handwritten production
Kotlin, including default-public and nested declarations. It reads declaration visibility,
so private constructor properties do not hide public classes. Non-public declarations,
function overrides, test sources, and generated files are excluded from these KDoc rules.
Add KDoc to the declaration rather than adding a suppression or a baseline entry. Run
`./gradlew :detekt` to check locally. KtLint still handles formatting.

## Data-class KDoc (Detekt)

Detekt checks every handwritten Kotlin `data class` declaration and every property it
declares directly in production and test source sets. Each class needs a non-blank English
KDoc summary, including internal data classes. Each property needs its own non-blank English
description, either as a matching `@property` entry in the class KDoc or as KDoc directly
above the property. Class summaries do not document properties, and property tags do not
replace the class summary. Ordinary comments, empty tags, and tags for other properties do
not satisfy the rule. Generated sources are excluded from the Detekt source set. The rule
is blocking in `./gradlew check`. Run `./gradlew :detekt` locally to inspect findings.
