#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 heckenmann
# SPDX-License-Identifier: MIT
set -euo pipefail

fixture="$(mktemp -d)"
trap 'find "$fixture" -depth -delete' EXIT
export XDG_DATA_HOME="$fixture/data"
export XDG_CONFIG_HOME="$fixture/config"
export DANNY_LINUX_OPEN_SMOKE_FILE="$fixture/Synthetic opening fixture.txt"

mkdir -p "$XDG_DATA_HOME/applications" "$XDG_CONFIG_HOME"
printf 'Synthetic workspace fixture\n' > "$DANNY_LINUX_OPEN_SMOKE_FILE"
cat > "$fixture/receive" <<'SH'
#!/bin/sh
set -eu
marker="$(dirname "$0")/$1.opened"
printf '%s' "$2" > "$marker.tmp"
mv "$marker.tmp" "$marker"
SH
chmod +x "$fixture/receive"
cat > "$fixture/receive-manual" <<'SH'
#!/bin/sh
set -eu
exec "$(dirname "$0")/receive" Manual "$@"
SH
chmod +x "$fixture/receive-manual"

for choice in First Second; do
    cat > "$XDG_DATA_HOME/applications/danny-smoke-$choice.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Danny Smoke $choice
Exec="$fixture/receive" $choice %f
MimeType=text/plain;
Terminal=false
EOF
done
update-desktop-database "$XDG_DATA_HOME/applications"

gradle :desktop:test --rerun --tests '*LinuxWorkspaceNativeOpenSmokeTest' --no-daemon --max-workers=2 -PtestMaxParallelForks=1
report=modules/desktop/build/test-results/test/TEST-de.heckenmann.danny.desktop.LinuxWorkspaceNativeOpenSmokeTest.xml
for outcome in 'tests="1"' 'skipped="0"' 'failures="0"' 'errors="0"'; do grep -q "$outcome" "$report"; done
