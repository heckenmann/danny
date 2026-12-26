#!/usr/bin/env bash
# Drive the real GTK file chooser through the XDG desktop portal on an isolated CI display.
set -euo pipefail

[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]]
: "${DBUS_SESSION_BUS_ADDRESS:?Run within a dedicated D-Bus session}"
: "${DISPLAY:?Run on a dedicated X11 display}"
: "${RUNNER_TEMP:?}"
export LC_ALL=C.UTF-8 GDK_BACKEND=x11
fixture=$(mktemp -d "$RUNNER_TEMP/danny-native-folder.XXXXXXXX")
gradle_pid=
cleanup() {
  if [[ -n "$gradle_pid" ]]; then
    kill "$gradle_pid" 2>/dev/null || true
    wait "$gradle_pid" 2>/dev/null || true
  fi
  rmdir -- "$fixture/selected" "$fixture" 2>/dev/null || true
}
trap cleanup EXIT
mkdir -- "$fixture/selected"
export DANNY_NATIVE_LINUX_FOLDER_SMOKE=true
export DANNY_NATIVE_FOLDER_FIXTURE="$fixture"
export DANNY_NATIVE_FOLDER_TITLE="Danny folder smoke $(tr -d '-' < /proc/sys/kernel/random/uuid)"

gdbus call --session --timeout 20 --dest org.freedesktop.DBus \
  --object-path /org/freedesktop/DBus --method org.freedesktop.DBus.StartServiceByName \
  org.freedesktop.impl.portal.desktop.gtk 0 >/dev/null
gdbus call --session --timeout 20 --dest org.freedesktop.portal.Desktop \
  --object-path /org/freedesktop/portal/desktop \
  --method org.freedesktop.DBus.Properties.Get org.freedesktop.portal.FileChooser version >/dev/null
# DBus activation is allowed, but a Swing fallback is not a successful Linux smoke.
gtk_pid=$(gdbus call --session --timeout 5 --dest org.freedesktop.DBus \
  --object-path /org/freedesktop/DBus --method org.freedesktop.DBus.GetConnectionUnixProcessID \
  org.freedesktop.impl.portal.desktop.gtk | sed -n 's/^(uint32 \([0-9][0-9]*\),)$/\1/p')
[[ "$gtk_pid" =~ ^[0-9]+$ ]]

gradle :ui:test --tests '*LinuxNativeDirectoryPickerSmokeTest' --rerun --no-daemon --max-workers=2 -PtestMaxParallelForks=1 &
gradle_pid=$!
find_dialog() {
  local phase=$1 windows= wid attempt
  for (( attempt=0; attempt<2400; attempt++ )); do
    if windows=$(xdotool search --onlyvisible --all --pid "$gtk_pid" --name "^${DANNY_NATIVE_FOLDER_TITLE} ${phase}$"); then
      break
    fi
    kill -0 "$gradle_pid" 2>/dev/null || break
    sleep 0.25
  done
  if [[ -z "$windows" ]]; then
    printf 'The GTK folder dialog did not appear during %s.\n' "$phase" >&2
    return 1
  fi
  IFS= read -r wid <<< "$windows"
  [[ "$wid" =~ ^[0-9]+$ ]]
  timeout 5s xdotool windowactivate --sync "$wid"
  [[ $(xdotool getactivewindow) == "$wid" ]]
}
find_dialog cancel
# Activate the GTK Cancel control, not a window-manager dismissal or synthetic dialog close.
xdotool key --clearmodifiers alt+c
find_dialog select
xdotool key --clearmodifiers ctrl+l
xdotool type --clearmodifiers "$fixture/selected"
xdotool key --clearmodifiers Return
result=0
wait "$gradle_pid" || result=$?
gradle_pid=
(( result == 0 )) || exit "$result"
report=modules/ui/build/test-results/test/TEST-de.heckenmann.danny.ui.directories.LinuxNativeDirectoryPickerSmokeTest.xml
for outcome in 'tests="1"' 'skipped="0"' 'failures="0"' 'errors="0"'; do grep -q "$outcome" "$report"; done
