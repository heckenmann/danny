# Bundled Java runtime audit

This investigation tracks [#481](https://github.com/heckenmann/danny/issues/481). It uses the existing Compose `createRuntimeImage` and `createDistributable` pipeline, not a second packaging path. The standalone release JARs still require Java and are outside the runtime experiment.

## Observed module inventory

The four license-inventory archives from [run 50115852108](https://github.com/heckenmann/danny/actions/runs/50115852108), revision `1194e1600924c43e30d5d23c3e972fd2800fece0`, contained a `runtime-provenance.properties` report. The reports for Linux x64, Windows x64, macOS x64 and macOS arm64 all recorded Azul `27.0.1.0.3+1` and the same **26 bundled modules**:

- Explicitly configured: `java.compiler`, `java.instrument`, `java.net.http`, `java.prefs`, `java.rmi`, `java.scripting`, `java.security.jgss`, `java.sql`, `java.sql.rowset`, `jdk.crypto.ec`, `jdk.jfr`, `jdk.jartool`, `jdk.management`, `jdk.net`, `jdk.security.auth`, `jdk.unsupported`.
- Present but not explicitly listed in the build: `java.base`, `java.datatransfer`, `java.desktop`, `java.logging`, `java.management`, `java.naming`, `java.security.sasl`, `java.transaction.xa`, `java.xml`, `jdk.internal.opt`.

This checks the delivered images' metadata, not just the list passed to Gradle. On each target, reproduce it with `./gradlew :desktop:verifyNativeDistributionLauncher` and inspect `modules/desktop/build/reports/dependency-license/runtime-provenance.properties`. That task already checks the native launcher, packaged keytool, Java version and exact source legal materials; runtime creation also runs the copied keytool. Do not treat its success alone as proof that any module can be removed.

## Validation to complete

1. Run `jdeps` from the exact packaged JDK on the application's code and resolved runtime dependencies. Compare static results with startup, JNI, fonts and UI, service loading/reflective Spring paths, JS or other script tool selection, database providers, TLS/security and keytool. Map every explicit root to evidence. Keep unproven modules, including `java.compiler`, `jdk.jartool` and `jdk.jfr`, unless a controlled feature test justifies removal.
2. On each target, compare the pinned existing image with an explicitly defined unoptimized baseline (same app revision, packaging flags, JDK distribution and update), applying only a module-selection change in the existing pipeline. Record both measured runtime/app-image bytes and final package bytes. Use several launches with a fresh isolated profile and several warmed repeats, timing actual launch to `DANNY_DESKTOP_READY`; report raw values, median and spread. A fresh profile is not a cold OS cache. Record cache state separately; do not infer a benchmark from smoke test duration.
3. Retain the installed package smoke tests and source legal checks. Add a repeatable exact inventory comparison to the native verification path and capture negative evidence for missing and extra modules. Re-evaluate the baseline deliberately when a future JDK update changes the linked module set.

No module, installation format, release workflow or published artifact changes at this stage. No startup or package-size savings have been measured.
