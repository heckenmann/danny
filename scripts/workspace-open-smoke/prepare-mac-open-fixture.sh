#!/usr/bin/env bash
# Build and register two isolated macOS test apps for a synthetic, non-user document type.
set -euo pipefail
[[ "$(uname -s)" == Darwin && "${GITHUB_ACTIONS:-}" == true ]]
here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
mkdir -p "$HOME/Applications"
root=$(mktemp -d "$HOME/Applications/danny-open-smoke.XXXXXX")
register=/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister
rollback_fixture() {
  local result=$?
  if [[ "$result" -ne 0 ]]; then
    for bundle in "$root"/DannySmoke{First,Second}.app; do
      [[ ! -d "$bundle" ]] || "$register" -u "$bundle" >&2 || true
    done
    rm -rf -- "$root"
  fi
}
trap rollback_fixture EXIT
xcrun swiftc "$here/OpenSmokeApp.swift" -o "$root/OpenSmokeApp"
file="$root/Synthetic document with spaces.txt"
printf 'Synthetic platform fixture\n' > "$file"
default_before=$("$root/OpenSmokeApp" --default-handler "$file")
for name in DannySmokeFirst DannySmokeSecond; do
  bundle="$root/$name.app"
  mkdir -p "$bundle/Contents/MacOS"
  cp "$root/OpenSmokeApp" "$bundle/Contents/MacOS/OpenSmokeApp"
  cat > "$bundle/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleExecutable</key><string>OpenSmokeApp</string>
  <key>CFBundleIdentifier</key><string>de.heckenmann.danny.smoke.$name</string>
  <key>CFBundleName</key><string>$name</string>
  <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
  <key>CFBundleVersion</key><string>1</string>
  <key>LSUIElement</key><true/>
  <key>CFBundleDocumentTypes</key><array><dict>
    <key>CFBundleTypeName</key><string>Danny open smoke fixture</string>
    <key>CFBundleTypeRole</key><string>Viewer</string>
    <key>LSHandlerRank</key><string>Alternate</string>
    <key>LSItemContentTypes</key><array><string>public.plain-text</string></array>
  </dict></array>
</dict></plist>
PLIST
  plutil -lint "$bundle/Contents/Info.plist" >&2
  codesign --force --sign - "$bundle" >&2
  "$root/OpenSmokeApp" --register-fixture "$bundle"
done
"$root/OpenSmokeApp" --verify-fixtures "$file" "$root/DannySmokeFirst.app" "$root/DannySmokeSecond.app"
default_after=$("$root/OpenSmokeApp" --default-handler "$file")
if [[ "$default_before" != "$default_after" ]]; then
  printf '%s\n' 'Registering the alternate test apps changed the plain-text default.' >&2
  exit 1
fi
printf '%s\n' "$root"
