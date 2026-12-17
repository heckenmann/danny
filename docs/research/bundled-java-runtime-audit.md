# Bundled Java runtime audit

This investigation tracks [#481](https://github.com/heckenmann/danny/issues/481). It uses the existing Compose `createRuntimeImage` and `createDistributable` pipeline, not a second packaging path. The standalone release JARs still require Java and are outside the runtime experiment.

## Observed module inventory

The four license-inventory archives from [run 50115852108](https://github.com/heckenmann/danny/actions/runs/50115852108), revision `1194e1600924c43e30d5d23c3e972fd2800fece0`, contained a `runtime-provenance.properties` report. The reports for Linux x64, Windows x64, macOS x64 and macOS arm64 all recorded Azul `27.0.1.0.3+1` and the same **26 bundled modules**:

- Explicitly configured: `java.compiler`, `java.instrument`, `java.net.http`, `java.prefs`, `java.rmi`, `java.scripting`, `java.security.jgss`, `java.sql`, `java.sql.rowset`, `jdk.crypto.ec`, `jdk.jfr`, `jdk.jartool`, `jdk.management`, `jdk.net`, `jdk.security.auth`, `jdk.unsupported`.
- Present but not explicitly listed in the build: `java.base`, `java.datatransfer`, `java.desktop`, `java.logging`, `java.management`, `java.naming`, `java.security.sasl`, `java.transaction.xa`, `java.xml`, `jdk.internal.opt`.

This checks the delivered images' metadata, not just the list passed to Gradle. On each target, reproduce it with `./gradlew :desktop:verifyNativeDistributionLauncher` and inspect `modules/desktop/build/reports/dependency-license/runtime-provenance.properties`. That task already checks the native launcher, packaged keytool, Java version and exact source legal materials; runtime creation also runs the copied keytool. Do not treat its success alone as proof that any module can be removed.

## Published-package reference, not a controlled benchmark

All six `v0.1.7` native release assets have published byte counts:

| Asset | Bytes |
| --- | ---: |
| `visual-agent-linux-appimage.AppImage` | 298,121,720 |
| `visual-agent-linux-deb.deb` | 279,693,464 |
| `visual-agent-linux-rpm.rpm` | 279,845,474 |
| `visual-agent-macos-arm64.dmg` | 309,788,895 |
| `visual-agent-macos-x64.dmg` | 311,880,811 |
| `visual-agent-windows.msi` | 300,860,176 |

The SHA-256-verified Linux DEB contained an extracted application tree of **447,455,656 apparent bytes** and a bundled runtime tree of **100,215,151 apparent bytes** (GNU `du --apparent-size -sb`). Its runtime metadata matched the 26-module inventory above; retained source metadata identified Azul `27.0.1.0.3+1`. Its bundled `keytool -list -cacerts -storepass changeit` returned a readable trust store with 106 entries. This was an extracted-package check, not an installed-package smoke test or an application startup measurement.

## Validation to complete

1. Run `jdeps` from the exact packaged JDK on the application's code and resolved runtime dependencies. Compare static results with startup, JNI, fonts and UI, service loading/reflective Spring paths, JS or other script tool selection, database providers, TLS/security and keytool. Map every explicit root to evidence. Keep unproven modules, including `java.compiler`, `jdk.jartool` and `jdk.jfr`, unless a controlled feature test justifies removal.
2. On each target, compare the pinned existing image with an explicitly defined unoptimized baseline (same app revision, packaging flags, JDK distribution and update), applying only a module-selection change in the existing pipeline. Record both measured runtime/app-image bytes and final package bytes. Use several launches with a fresh isolated profile and several warmed repeats, timing actual launch to `DANNY_DESKTOP_READY`; report raw values, median and spread. A fresh profile is not a cold OS cache. Record cache state separately; do not infer a benchmark from smoke test duration.
3. Retain the installed package smoke tests and source legal checks. `verifyNativeDistributionLauncher` compares the package's module metadata with `modules/desktop/packaging/runtime-modules.txt` and reports missing and unexpected modules. The release integration fixture exercises replacement of a module while `java.base` remains present. Update the inventory only after revalidating all targets when changing the toolchain or module selection.

No module, installation format, release workflow or published artifact changes at this stage. No startup or package-size savings have been measured.
