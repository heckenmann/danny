#!/usr/bin/env bash
# Measure full and selected native runtime variants in an isolated CI checkout.
set -euo pipefail
: "${RUNNER_TEMP:?run only on the dedicated benchmark runner}"
module_file=modules/desktop/packaging/runtime-modules.txt
desktop=modules/desktop/build.gradle.kts
build=modules/desktop/build/compose/binaries/main
work=$(mktemp -d "$RUNNER_TEMP/danny-runtime-audit.XXXXXXXX")
trap 'cp "$work/desktop.gradle.kts" "$desktop"; cp "$work/runtime-modules.txt" "$module_file"' EXIT
cp "$desktop" "$work/desktop.gradle.kts"
cp "$module_file" "$work/runtime-modules.txt"

prepare_full_variant() {
    # Substitute only the Compose root list in the disposable checkout.
    for archive in "$JAVA_HOME"/jmods/*.jmod; do
        module=${archive##*/}
        printf '%s\n' "${module%.jmod}"
    done | LC_ALL=C sort > "$module_file"
    test "$(wc -l < "$module_file")" -gt 26
    awk -v roots="$module_file" '
        /^            modules\($/ {
            matches++
            print
            while ((getline module < roots) > 0) printf "                \"%s\",\n", module
            close(roots)
            skip = 1
            next
        }
        skip && /^            \)$/ { skip = 0 }
        !skip { print }
        END { if (skip || matches != 1) exit 1 }
    ' "$work/desktop.gradle.kts" > "$desktop"
}

measure_package_sizes() {
    local variant=$1 bundle="$build/app/Danny" path
    test -d "$bundle/lib/runtime"
    test -x "$bundle/lib/runtime/bin/keytool"
    "$bundle/lib/runtime/bin/keytool" -list -cacerts -storepass changeit > "$work/$variant-keytool.txt"
    printf 'runtime-audit %s modules %s\n' "$variant" "$(wc -l < "$module_file")"
    printf 'runtime-audit %s runtime-bytes %s\n' "$variant" "$(du --apparent-size -sb "$bundle/lib/runtime" | cut -f1)"
    printf 'runtime-audit %s app-image-bytes %s\n' "$variant" "$(du --apparent-size -sb "$bundle" | cut -f1)"
    for extension in deb rpm AppImage; do
        mapfile -d '' -t packages < <(find "$build/packages" -maxdepth 1 -name "*.$extension" -type f -print0)
        test "${#packages[@]}" -eq 1
        path=${packages[0]}
        printf 'runtime-audit %s %s-bytes %s\n' "$variant" "$extension" "$(stat -c %s "$path")"
    done
    # Retain exactly the existing app image for later alternating startup runs.
    mv "$bundle" "$work/$variant"
}

for variant in selected full; do
    if [[ $variant == full ]]; then
        prepare_full_variant
        # The second source checkout is identical except for the root list and
        # its explicit expected module metadata. Never change the verifier.
        rm -rf "$build"
    fi
    # Release builds each format separately. Putting them in one graph triggers
    # Gradle's overlapping-output validation for the shared package directory.
    for task in verifyAppImageRuntimeInPackage packageLinuxDeb packageLinuxRpm; do
        env -u DISPLAY -u WAYLAND_DISPLAY ./gradlew --no-daemon --no-configuration-cache ":desktop:$task"
    done
    measure_package_sizes "$variant"
done

# Reuse one Xvfb server, alternate variants, and time to the same marker as release smoke.
source scripts/smoke-release-posix.sh
set -m
smoke_app_pid= smoke_display_pid=
smoke_work="$work/display"
mkdir "$smoke_work"
smoke_environment=()
cleanup_probe() {
    local status=$?
    if [[ -n $smoke_app_pid ]]; then smoke_stop "$smoke_app_pid" Application || status=1; fi
    if [[ -n $smoke_display_pid ]]; then smoke_stop "$smoke_display_pid" Xvfb || status=1; fi
    cp "$work/desktop.gradle.kts" "$desktop"
    cp "$work/runtime-modules.txt" "$module_file"
    exit "$status"
}
trap cleanup_probe EXIT
smoke_display
for pair in 'selected full' 'full selected' 'selected full'; do
    read -r -a variants <<< "$pair"
    for variant in "${variants[@]}"; do
        smoke_work=$(mktemp -d "$work/profile.XXXXXXXX")
        mkdir "$smoke_work/home"
        for state in fresh-profile reused-profile; do
            start=${EPOCHREALTIME/./}
            env "${smoke_environment[@]}" \
                HOME="$smoke_work/home" XDG_DATA_HOME="$smoke_work/xdg-data" XDG_CONFIG_HOME="$smoke_work/xdg-config" \
                JAVA_HOME= PATH=/nonexistent \
                "JAVA_TOOL_OPTIONS=-Ddanny.startup.auto-start-local=true -Duser.home=$smoke_work/home -Ddanny.server.data-root=$smoke_work/server-data -Dlogging.file.name=$smoke_work/spring.log" \
                "$work/$variant/bin/Danny" > "$smoke_work/application.log" 2>&1 &
            smoke_app_pid=$!
            if ! smoke_wait_ready; then tail -c 8192 "$smoke_work/application.log"; exit 1; fi
            ready=${EPOCHREALTIME/./}
            smoke_verify_data
            grep -F "$work/$variant/lib/runtime" "/proc/$smoke_app_pid/maps" | grep 'libjvm.so' >/dev/null
            printf 'runtime-audit %s %s us %s\n' "$variant" "$state" "$((10#$ready - 10#$start))"
            smoke_stop "$smoke_app_pid" Application
            smoke_app_pid=
        done
    done
done
