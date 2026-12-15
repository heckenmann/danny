#!/usr/bin/env bash
# Rehearse a v0.1.7 → Danny DEB upgrade in a disposable CI container.
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/smoke-release-posix.sh"

[[ $# == 1 && -s $1 ]] || { smoke_fail 'Expected a candidate DEB'; exit 1; }
candidate=$(realpath "$1")
[[ ${GITHUB_ACTIONS:-} == true && $EUID == 0 ]] || { smoke_fail 'Use a disposable CI container'; exit 1; }
if dpkg-query -W -f='${db:Status-Status}' visual-agent 2>/dev/null | grep -qx installed; then
    smoke_fail 'Expected no preinstalled Visual Agent in the test container'
    exit 1
fi
smoke_repository=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
mkdir -p "$smoke_repository/build"
smoke_work=$(mktemp -d "$smoke_repository/build/visual-agent-smoke.XXXXXXXX")
smoke_app_pid= smoke_display_pid= smoke_installed= smoke_device=
trap smoke_cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
set -m

cd "$smoke_work"
mkdir home xdg-data xdg-config xdg-cache
# Reserve 5 GiB plus room for both archives and apt's replacement staging.
available_kib=$(df -Pk "$smoke_work" | awk 'NR == 2 { print $4 }')
[[ $available_kib =~ ^[0-9]+$ && $available_kib -ge 8388608 ]] || {
    smoke_fail 'Upgrade rehearsal requires at least 8 GiB free'
    exit 1
}
legacy_pkg="$smoke_work/legacy-v0.1.7.deb"
curl --proto '=https' --location --fail --silent --show-error --retry 3 --max-time 180 \
    --output "$legacy_pkg" https://github.com/heckenmann/visual-agent/releases/download/v0.1.7/visual-agent-linux-deb.deb
printf '%s  %s\n' 028a35683a9660020711974e3efcead219fe66bd6343e21b196ddbb9b5bc5621 "$legacy_pkg" | sha256sum --check
[[ $(dpkg-deb --field "$legacy_pkg" Package) == visual-agent ]]
[[ $(dpkg-deb --field "$candidate" Package) == visual-agent ]]
[[ $(dpkg-deb --field "$legacy_pkg" Architecture) == "$(dpkg --print-architecture)" ]]
[[ $(dpkg-deb --field "$candidate" Architecture) == "$(dpkg --print-architecture)" ]]
candidate_version=$(dpkg-deb --field "$candidate" Version)
dpkg --compare-versions "$candidate_version" gt "$(dpkg-deb --field "$legacy_pkg" Version)"

smoke_environment=(
    "HOME=$smoke_work/home" "XDG_DATA_HOME=$smoke_work/xdg-data" "XDG_CONFIG_HOME=$smoke_work/xdg-config"
    "XDG_CACHE_HOME=$smoke_work/xdg-cache"
    "JAVA_TOOL_OPTIONS=-Dvisualagent.startup.auto-start-local=true -Duser.home=\"$smoke_work/home\" -Dlogging.file.name=\"$smoke_work/spring.log\""
)
smoke_start_upgrade_app() {
    env -u JDK_JAVA_OPTIONS -u _JAVA_OPTIONS -u VISUAL_AGENT_SERVER_DATA_ROOT -u VISUAL_AGENT_DB_PATH \
        "${smoke_environment[@]}" "${smoke_command[@]}" > "$smoke_work/application.log" 2>&1 &
    smoke_app_pid=$!
    smoke_wait_ready
}
smoke_stop_upgrade_app() {
    smoke_stop "$smoke_app_pid" Application
    smoke_app_pid=
}

smoke_linux_command deb "$legacy_pkg"
smoke_display
old_data="$smoke_work/xdg-data/Visual Agent/server"
new_data="$smoke_work/xdg-data/Danny/server"
old_config="$smoke_work/xdg-config/Visual Agent"
new_config="$smoke_work/xdg-config/Danny"
db=visual-agent.db.mv.db
marker=.danny-profile-migrated-v1
smoke_start_upgrade_app
[[ -s $old_data/$db && -d $old_data/workspace && ! -e $new_data ]]
smoke_stop_upgrade_app
sha256sum "$old_data/$db" > "$smoke_work/legacy-h2.sha256"
mkdir -p "$old_config"
printf '%s\n' legacy-config-probe > "$old_config/ci-upgrade-probe"
printf '%s\n' legacy-workspace-probe > "$old_data/workspace/ci-upgrade-probe"

smoke_linux_command deb "$candidate"
[[ $(dpkg-query -W -f='${Version}' visual-agent) == "$candidate_version" ]]
smoke_start_upgrade_app
[[ -s $new_data/$db && -f $new_data/$marker && -f $new_config/$marker ]]
cmp "$old_config/ci-upgrade-probe" "$new_config/ci-upgrade-probe"
cmp "$old_data/workspace/ci-upgrade-probe" "$new_data/workspace/ci-upgrade-probe"
smoke_stop_upgrade_app

printf '%s\n' updated-after-upgrade > "$new_config/ci-upgrade-probe"
printf '%s\n' updated-after-upgrade > "$new_data/workspace/ci-upgrade-probe"
smoke_start_upgrade_app
[[ -s $new_data/$db ]]
grep -qxF updated-after-upgrade "$new_config/ci-upgrade-probe"
grep -qxF updated-after-upgrade "$new_data/workspace/ci-upgrade-probe"
smoke_stop_upgrade_app
sha256sum --check "$smoke_work/legacy-h2.sha256"
grep -qxF legacy-config-probe "$old_config/ci-upgrade-probe"
grep -qxF legacy-workspace-probe "$old_data/workspace/ci-upgrade-probe"
printf 'Verified v0.1.7 → %s DEB replacement, profile migration and second launch.\n' "$candidate_version"
