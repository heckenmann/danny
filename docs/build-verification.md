# Build verification

Run `./gradlew check` for the canonical project quality gate. The named groups
below are entry points for targeted checks, not replacements for the full gate.
Individual failed tasks keep their file, module, or rule-specific diagnostics.

| Domain | Entry point | Existing rules retained |
| --- | --- | --- |
| Architecture | `architectureCheck` | Explicit project dependencies, Reactor isolation and autonomous Reactor contracts, application desktop API boundary |
| Kotlin source | `sourceQualityCheck` | KtLint formatting, KDoc, effective lines per file, unused declarations, production suppression policy |
| Build consistency | `buildConsistencyCheck` | Generated branding, centralized versions, JDK/toolchain and KtLint/compiler compatibility |
| Documentation | `documentationCheck` | Use-case consistency |
| Behavioral and coverage | `check`, `test` | All existing module checks and tests, release integration checks, 80% aggregate line coverage |
| Packaging | `verifyPackages`, platform and release workflow | Executable JAR and platform-specific launcher/package checks, with the existing platform restrictions |

The authoritative dependency allowlist is in `verifyModuleDependencies` in
the root build. In particular, UI depends on the protocol rather than
application implementation, and desktop is the composition layer. Add or
update a focused verification task, then attach it to the relevant domain;
keep module-local entry points in module `check` when needed. Add a regression
test before replacing an enforcement mechanism.

Platform-specific packaging stays separate; the ordinary module checks retain
their existing distribution metadata checks. The current source-based
architecture and Kotlin policy implementations are unchanged by this wiring.
