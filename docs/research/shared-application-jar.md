# One application JAR for native packaging

## Decision

Do not replace the four current executable release JARs with one of those JARs unchanged. The current build selects a platform-specific runtime, and native packaging does not consume the executable Boot JAR. A universal Boot JAR is a separate possibility, not a proven drop-in replacement. The smallest build-sharing candidate is the native Linux application image for the three Linux formats. A later, broader step could reuse verified JVM module JARs and resolve native inputs on each target.

## Current build

- [UI dependencies](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/modules/ui/build.gradle.kts#L23-L27) use `compose.desktop.currentOs`. [The pinned Compose 1.13.0 plugin](https://github.com/JetBrains/compose-multiplatform/blob/v1.13.0/gradle-plugins/compose/src/main/kotlin/org/jetbrains/compose/ComposePlugin.kt) selects the current OS and architecture dependency.
- [The desktop Boot JAR](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/modules/desktop/build.gradle.kts#L615-L641) embeds the resolved desktop runtime classpath and packaged legal texts. The [release workflow](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/.github/workflows/release.yml#L99-L200) builds it with `stageReleaseJar` on four target runners. This task stages the executable JAR; it does not feed `createDistributable`.
- [The native application image](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/modules/desktop/build.gradle.kts#L370-L487) comes from Compose with target-specific launcher settings, icons, a trimmed JDK, and legal resources from the exact JDK. [DEB and RPM packaging](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/modules/desktop/build.gradle.kts#L561-L611) pass that image to `jpackage`; [AppImage staging](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/modules/desktop/build.gradle.kts#L810-L852) also consumes it. DMG/MSI still need their target OS and tooling. Any signing or notarization must stay at the target packaging boundary and cover the actual packaged bytes.
- The [release workflow](https://github.com/heckenmann/danny/blob/2302988b569e487fbfe27dadd6937ac3a8acc255/.github/workflows/release.yml#L199-L242) collects runtime inventory and original notices from the native package image. A shared input must not get substituted for that per-target evidence or for any smoke test.

## Reproducible validation

Use the [published v0.1.7 release](https://github.com/heckenmann/danny/releases/tag/v0.1.7). The files retain the old project name. The release API identifies four executable JARs, each with a distinct SHA-256 digest and size (375.6–377.7 MB, decimal). To separate content from ZIP timestamps or filenames, download the Linux x64, Windows x64 and Intel macOS JARs and inspect the nested runtime inputs:

```bash
# Compare published JARs and their platform-specific runtime dependencies.
set -euo pipefail
for target in linux-x64 windows-x64 macos-x64; do
  asset="visual-agent-${target}-jar.jar"
  curl -fsSL "https://github.com/heckenmann/danny/releases/download/v0.1.7/$asset" -o "$asset"
  sha256sum "$asset"
  unzip -Z1 "$asset" | grep '^BOOT-INF/lib/skiko-awt-runtime-'
done
```

The three downloaded files matched the release metadata (`fb1fc9367fa0…` for Linux, `b9a229353b9c…` for Windows, `64368b55a38c…` for Intel macOS). The Apple Silicon size and digest above are from release metadata, not a local archive inspection. Each inspected JAR contains `skiko-awt-runtime-<target>-0.156.1.jar`, with a Linux `.so`, Windows `.dll` or macOS `.dylib` respectively. All three also contain `skiko-awt-runtime-all-0.156.1.jar`, which has binaries for all three operating systems. Each of the three target-specific binaries is byte-identical to its counterpart in the all-platform dependency. That makes a deliberate all-platform artifact worth testing, but does not show that removing the selected runtime leaves Spring Boot's classloader, native extraction or licensing unchanged.

The nested `agent-core`, `model-core` and `task-core` JARs had identical complete SHA-256 values across those two builds. The `ui`, `application` and `protocol` JARs did not; comparing their inner entries isolated the observed payload differences to CRLF versus LF in 1, 172 and 16 resources respectively, with no different paths. Normalization was for diagnosis only. A shared compile job must explicitly choose and verify canonical input line endings rather than assume that Windows and Linux checkouts produce identical bytes. No native package was built or modified for this comparison.

## Smallest useful follow-up

1. **Reuse the Linux application image first.** Build it once for the exact release commit, version, architecture and pinned JDK, then consume it for DEB, RPM and AppImage. Preserve executable modes and symlinks in a tar archive if it moves across jobs. Keep format-specific steps and verify parity of launchers, runtime, legal inventories and installed smoke tests. Benchmark this against three independent builds before adding artifact transfer to the critical path. A roughly 376 MB Boot JAR copy per target would add significant transfer and is not the input these jobs currently need.
2. **If multi-OS compilation still dominates, test shared JVM inputs, not shared native packages.** Build a small manifest of candidate JVM JARs once and pin commit, version, compiler/toolchain, path, size and SHA-256 for each entry. A consumer must download artifacts from the same workflow run, verify the manifest against the requested commit and release version, match every hash before use, and fail closed on missing or unexpected entries. Keep the platform runtime dependency graph, JDK, icons, launchers, resources and legal evidence on the target runner.
3. **Evaluate a universal executable JAR separately.** Use the all-platform runtime once, verify the resolved dependency set and extracted native library for all four targets, then smoke-test the exact same SHA-256 on Linux x64, Windows x64 and both macOS architectures. Also compare cold and warm runs: producer time, transfer bytes and time, consumer time, total critical path and package/inventory parity. No wall-clock savings or cross-platform universal-JAR launch parity are claimed in this research.

No release workflow, packaging, publication, signing, or smoke test behavior changes in this investigation.
