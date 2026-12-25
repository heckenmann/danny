#!/usr/bin/env bash
# Prove cache reuse for unrelated UI edits and invalidation for packaging edits in CI.
set -euo pipefail
probe_dir="$(mktemp -d)"
ui_source="modules/ui/src/main/kotlin/de/heckenmann/danny/ui/files/ComposeFilesPanel.kt"
release_input="modules/desktop/build.gradle.kts"
cp "$ui_source" "$probe_dir/ui.kt"
cp "$release_input" "$probe_dir/release.kts"
trap 'cp "$probe_dir/ui.kt" "$ui_source"; cp "$probe_dir/release.kts" "$release_input"; rm -rf "$probe_dir"' EXIT

run_probe() {
  env -u DISPLAY -u WAYLAND_DISPLAY ./gradlew :release-tools:releaseIntegrationTest \
    --build-cache --no-daemon --parallel --max-workers=2 --console=plain | tee "$1"
}

printf '\n// Unrelated UI source cache probe.\n' >> "$ui_source"
run_probe "$probe_dir/unrelated.log"
grep -Ex '> Task :release-tools:releaseIntegrationTest (UP-TO-DATE|FROM-CACHE)' "$probe_dir/unrelated.log"
cp "$probe_dir/ui.kt" "$ui_source"

printf '\n// Relevant packaging input cache probe.\n' >> "$release_input"
run_probe "$probe_dir/relevant.log"
grep -Fx '> Task :release-tools:releaseIntegrationTest' "$probe_dir/relevant.log"
if grep -Eq '^> Task :release-tools:releaseIntegrationTest (UP-TO-DATE|FROM-CACHE|SKIPPED|NO-SOURCE)$' "$probe_dir/relevant.log"; then
  exit 1
fi
