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

## Linux static and runtime-only experiments

Using the verified Linux DEB above and Zulu `27.0.1.0.3+1` (Linux x64 SDK archive SHA-256 `c128817926e4eebb30868b6ba082028f493afa716e459e34049bde0ab49a9829`), run from the extracted `lib/app` directory:

```bash
cp=$(printf '%s:' ./*.jar)
"$SDK/bin/jdeps" --multi-release 27 --ignore-missing-deps --class-path "${cp%:}" \
  --print-module-deps ./*-0.1.7-*.jar
```

The 15 project archives, with all 284 package archives on the classpath, returned:
`java.base,java.compiler,java.desktop,java.instrument,java.net.http,java.prefs,java.rmi,java.scripting,java.security.jgss,java.sql.rowset,jdk.jfr,jdk.management,jdk.net,jdk.security.auth,jdk.unsupported`.
Directly making every original archive a root failed on a JPMS descriptor requiring `org.reactivestreams`; a second classpath-only scan of all archives, on temporary copies omitting only `module-info.class` entries, reproduced the same list. No distributed archives were modified. The linked closure of the static roots lacked `jdk.crypto.ec`, `jdk.jartool` and `jdk.internal.opt` compared with the packaged module inventory. Do not equate this with safe removal: security providers can be selected dynamically; the JAR tooling module still needs a feature-level audit, and `jdk.internal.opt` enters alongside it in this experiment.

For a **runtime-only** comparison, use the same SDK and flags in separate output directories:

```bash
"$SDK/bin/jlink" --module-path "$SDK/jmods" --strip-debug --no-header-files \
  --no-man-pages --add-modules "$MODULE_ROOTS" --output "$OUTPUT"
du --apparent-size -sb "$OUTPUT"
```

| Roots | Modules | Apparent bytes |
| --- | ---: | ---: |
| `ALL-MODULE-PATH` | 65 | 180,833,670 |
| Gradle's 16 configured modules plus `java.desktop` | 26 | 100,277,687 |

That is **80,555,983 bytes less (44.55%)** in this single Linux runtime-only comparison. With only the explicit Gradle roots the independent image had 24 modules, missing `java.desktop` and `java.datatransfer`; adding `java.desktop` reproduced the released 26-module set exactly. This does not reproduce the full packaging path or the addition of the copied keytool. It says nothing about installed package size, launch latency or other hosts.

## Paired Linux DEB repack

This is a historical artifact experiment, not a run of the current production package job. The input was the same SHA-256-verified `v0.1.7` amd64 DEB. Both variants used its unchanged application payload, the same pinned SDK, matching link flags and a copy of the exact same SDK `keytool`. Only the runtime subtree was substituted. Debian 13 x86-64, GNU apparent bytes, `dpkg-deb` 1.22.22, gzip level 1 in both runs:

| Metric | All 65 modules | Selected 26 modules | Reduction |
| --- | ---: | ---: | ---: |
| Runtime | 180,833,670 | 100,277,687 | 80,555,983 (44.55%) |
| Unpacked application tree | 528,074,175 | 447,518,192 | 80,555,983 (15.25%) |
| Repacked DEB | 346,341,932 | 311,428,890 | 34,913,042 (10.08%) |

To repeat, extract the package and control metadata with `dpkg-deb -R`, then use two independent trees. Replace `opt/visual-agent/lib/runtime` with each of the two images built by the command above, add `"$SDK/bin/keytool"` to both images, normalize runtime timestamps to the same `SOURCE_DATE_EPOCH` (1797177600 here), and use `dpkg-deb --root-owner-group -Zgzip -z1 --build TREE OUTPUT.deb` for both. Both outputs report the same package name, version and architecture. These experimental outputs were not installed, signed or published. Their compression intentionally differs from the original release. The Xvfb process could not establish a display socket in the isolated Linux runner, so no UI-ready measurement was accepted.

In a separate disposable Linux probe, the pinned SDK's `jdk.crypto.ec.jmod` contained a module descriptor and legal notices, but no provider implementation. The 25-module image built without that module still reported `SunEC` and generated and reread an EC P-256 PKCS#12 key using bundled `keytool`. It saved only 54,367 apparent bytes versus the 26-module image. This is specific to the pinned JDK and not a platform or application compatibility proof. Keep the module in the shipped inventory for now. `jmod describe` separately confirms that `jdk.jartool` supplies the JAR `ToolProvider` and requires `jdk.internal.opt`; keep both until the app's packaging and tooling uses are verified.

## Paired Linux production-task benchmark

An [isolated Ubuntu x64 job](https://github.com/heckenmann/danny/actions/runs/50204547671/job/154833700411) built the same source revision with the pinned SDK and existing package tasks, using the expected 26-module selection and an explicitly configured 65-module full baseline. The three packaging tasks ran separately, as in release CI. Neither variant was published.

| Measurement | Full | Selected | Reduction |
| --- | ---: | ---: | ---: |
| runtime-bytes | 180,483,382 | 100,215,151 | 44.47% |
| app-image-bytes | 527,809,314 | 447,541,083 | 15.21% |
| deb-bytes | 301,640,730 | 279,788,074 | 7.24% |
| rpm-bytes | 301,831,119 | 279,936,493 | 7.25% |
| AppImage-bytes | 327,084,536 | 298,252,792 | 8.81% |

The native app-image launcher reached `DANNY_DESKTOP_READY` and created its isolated workspace in all 12 launches. On one Xvfb session, the two builds alternated using three clean profiles each, immediately followed by a launch with each same profile. The launcher used the bundled `libjvm.so`. Raw seconds, in order within each cell:

| Profile | Full | Selected | Median full / selected |
| --- | --- | --- | --- |
| Fresh | 13.023, 12.481, 13.021 | 14.784, 12.493, 12.497 | 13.021 / 12.497 |
| Reused | 11.977, 11.948, 11.986 | 11.735, 12.007, 11.740 | 11.977 / 11.740 |

The timing differences are small relative to spread and polling resolution; do not claim a startup improvement. Fresh-profile runs do not mean a cold OS cache. This is native app-image launch evidence, not an installed-package smoke result.

## Paired macOS and Windows production-task benchmark

The [corrected native matrix](https://github.com/heckenmann/danny/actions/runs/50251648086) built both variants from revision `a64a3e942e5e6d62d5e3261698860c9ec107ff85` on macOS Intel (macos-15-intel), macOS Apple Silicon (macos-latest) and Windows x64 (windows-latest) with Azul `27.0.1.0.3+1`. The two variants differ only in the module selection and its expected inventory. Both passed the native verifier and bundled keytool. Full images retained 65 modules on macOS and 66 on Windows; selected images retained 26. The app-image and runtime figures sum regular file sizes, excluding links, unlike Linux's apparent-size measurement.

| Target | Measurement | Full (bytes) | Selected (bytes) | Saved |
| --- | --- | ---: | ---: | ---: |
| mac-x64 | Runtime | 171,845,399 | 92,786,725 | 79,058,674 (46.01%) |
| mac-x64 | App image | 483,472,776 | 404,414,102 | 79,058,674 (16.35%) |
| mac-x64 | DMG/MSI | 346,839,235 | 312,059,540 | 34,779,695 (10.03%) |
| mac-arm64 | Runtime | 170,502,691 | 91,246,779 | 79,255,912 (46.48%) |
| mac-arm64 | App image | 481,620,948 | 402,320,915 | 79,300,033 (16.47%) |
| mac-arm64 | DMG/MSI | 344,853,630 | 310,050,399 | 34,803,231 (10.09%) |
| win-x64 | Runtime | 169,074,264 | 87,526,304 | 81,547,960 (48.23%) |
| win-x64 | App image | 511,139,238 | 429,591,278 | 81,547,960 (15.95%) |
| win-x64 | DMG/MSI | 334,039,702 | 300,991,244 | 33,048,458 (9.89%) |

Each target passed twelve launches of the native app image, alternating builds. The process reached `DANNY_DESKTOP_READY`, created the isolated workspace and loaded the bundled JVM (DLL path in the owned process tree on Windows, dylib path on macOS). Each launch reads its own logs even when it reuses a profile. Do not mix in timings from the earlier macOS run, whose reused-profile launches could see a previous ready marker. Raw seconds:

| Target | Profile | Full | Selected | Median full / selected |
| --- | --- | --- | --- | --- |
| mac-x64 | Fresh | 23.222, 22.470, 37.468 | 32.722, 24.345, 22.553 | 23.222 / 24.345 |
| mac-x64 | Reused | 19.588, 28.407, 19.672 | 26.769, 34.145, 19.888 | 19.672 / 26.769 |
| mac-arm64 | Fresh | 21.858, 20.212, 17.630 | 29.765, 17.682, 19.804 | 20.212 / 19.804 |
| mac-arm64 | Reused | 21.211, 13.869, 16.425 | 23.681, 26.907, 17.898 | 16.425 / 23.681 |
| win-x64 | Fresh | 11.720, 15.150, 9.660 | 10.458, 8.956, 9.286 | 11.720 / 9.286 |
| win-x64 | Reused | 10.485, 10.444, 8.879 | 10.083, 8.538, 8.562 | 10.444 / 8.562 |

The selected image was faster in this small Windows sample but not on both Mac architectures. There is no consistent cross-platform startup improvement. Fresh-profile and reused-profile starts are application-level controls; the hosted runners' OS caches were not flushed or measured.

After the app-image benchmark, the standard smoke scripts passed on the selected [Intel DMG](https://github.com/heckenmann/danny/actions/runs/50251648086/job/154988207178), [Apple Silicon DMG](https://github.com/heckenmann/danny/actions/runs/50251648086/job/154988207013), and [Windows MSI](https://github.com/heckenmann/danny/actions/runs/50251648086/job/154988207249). The DMG tests mount read-only and use the bundled launcher; the MSI test installs and launches with external Java removed from the launcher environment and verifies an orderly shutdown. These checks are separate from the timings above.

To reproduce, use the [audit revision's scripts and workflow](https://github.com/heckenmann/danny/tree/a64a3e942e5e6d62d5e3261698860c9ec107ff85). With the pinned SDK and Gradle wrapper on each matching native runner, run `bash scripts/runtime-audit-probe.sh mac-x64 packageDmg dmg`, substituting `mac-arm64` for Apple Silicon or `win-x64 packageMsi msi` on Windows. The script requires the disposable runner's `RUNNER_TEMP` and uses `pwsh`; it modifies a temporary checkout for the full variant and restores the manifest and build file before exit. The [Linux benchmark revision and workflow](https://github.com/heckenmann/danny/actions/runs/50204547671) retain the separate Linux harness.

## Module retention decision

Keep all 26 modules with the pinned JDK. The full packaged classpath scan above provides positive static evidence for the roots marked *static* below. A category identifies the surface to exercise if reconsidering a root, not a claim that the smoke exercised every capability.

| Configured root | Evidence and reason to retain |
| --- | --- |
| `java.compiler` | Static reference to compiler/language-model APIs in the shipped graph. This does not show that Danny invokes a Java compiler; removal needs an application and dependency-feature test. |
| `java.instrument` | Static instrumentation API references; a normal launch does not prove that agent or instrumentation-dependent paths are optional. |
| `java.net.http` | Static Java HTTP client references. Provider communication must remain available, including TLS. |
| `java.prefs` | Static Preferences API references. Keep Java desktop preference access, which may be platform-specific. |
| `java.rmi` | Static RMI API references. A desktop-ready smoke is not evidence that all management and remote-service paths can run without it. |
| `java.scripting` | Static scripting API references. Remove only after exercising script engine discovery and supported script-tool paths. |
| `java.security.jgss` | Static GSS API references; preserve authentication and provider paths not exercised by basic HTTPS or launch tests. |
| `java.sql` | Transitively required by the observed `java.sql.rowset` root. Preserve the SQL/JDBC types used by the bundled graph; Flyway/H2 also need the database paths exercised. |
| `java.sql.rowset` | Static RowSet API references. Launch plus isolated database creation exercises only part of the database stack. |
| `jdk.crypto.ec` | Not required by the Linux static closure. The pinned Linux SDK's module is descriptor/legal only and the EC keytool check passed without it locally. The small space saving does not justify changing portability or provider assumptions across SDK updates. |
| `jdk.jfr` | Static Flight Recorder API references. Recording and diagnostics were not separately exercised, so the baseline does not justify pruning it. |
| `jdk.jartool` | Not required by the static scan. The pinned descriptor exposes the JAR ToolProvider, which can be discovered dynamically. Retain it and its `jdk.internal.opt` dependency until packaged tool lookup is covered. |
| `jdk.management` | Static JDK management-extension references. Keep the diagnostics APIs even when not invoked by startup. |
| `jdk.net` | Static extended JDK networking API references. Keep platform-specific socket functionality; smoke tests do not cover every network path. |
| `jdk.security.auth` | Static JDK authentication API references. Keep the auth implementations available beyond the startup path. |
| `jdk.unsupported` | Static references to JDK compatibility APIs. Native and reflective dependency paths require separate proof before removing it. |

The shipped closure also includes `java.desktop` and `java.datatransfer`, even though the Gradle DSL does not list them explicitly. The static graph includes `java.desktop`, and the native launch smoke exercises the Compose desktop and bundled JVM path. The launch tests do not guarantee coverage of every Skiko/JNI, font, rendering or clipboard path. Likewise, static analysis cannot rule out reflection, Spring service loading, database drivers or TLS/crypto providers. The tested choice is to preserve the existing configuration and lock the observed inventory, not to assert an absolute minimum.

## Verification paths

The selected Linux builds passed the existing package smoke scripts on [DEB (Ubuntu 24.04)](https://github.com/heckenmann/danny/actions/runs/50260620822/job/155023110365), [AppImage (Ubuntu 24.04)](https://github.com/heckenmann/danny/actions/runs/50260620822/job/155023110382), and [RPM (Fedora)](https://github.com/heckenmann/danny/actions/runs/50260620822/job/155023110339). All three jobs verified Java was not on the container path. DEB and RPM were installed through their package managers; AppImage ran directly. All reached readiness and created their isolated H2 database. Together with the two DMGs and MSI above, this covers all six native artifacts. Nothing was published.

Run `./gradlew :desktop:verifyNativeDistributionLauncher` on each target to compare the bundled runtime's module metadata with `modules/desktop/packaging/runtime-modules.txt`. This retains existing launcher, copied keytool and source legal-material checks. The `:release-tools:releaseIntegrationTest` fixture verifies that replacing a module while retaining `java.base` reports both the missing and unexpected modules. After a toolchain or module-selection change, reverify all four targets, refresh the inventory intentionally, and rerun the six existing package smokes without system Java. Do not treat the inventory check as coverage for individual application features.

The selected runtime reduces native package sizes by 7.24% to 10.09% against the matched full-module baseline, with no consistent launch-time improvement. Retain the current module selection, native packaging and standalone platform JARs. No change to release workflows or publication is required.
