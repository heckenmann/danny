#!/usr/bin/env bash
# Measure full and selected native runtime variants in an isolated CI checkout.
set -euo pipefail
: "${RUNNER_TEMP:?run only on the dedicated benchmark runner}"
module_file=modules/desktop/packaging/runtime-modules.txt
desktop=modules/desktop/build.gradle.kts
build=modules/desktop/build/compose/binaries/main
target=$1
package_task=$2
extension=$3
jdk=$JAVA_HOME
if [[ $target == win-x64 ]]; then
    jdk=$(cygpath -u "$jdk")
    temp=$(cygpath -u "$RUNNER_TEMP")
else
    temp=$RUNNER_TEMP
fi
work=$(mktemp -d "$temp/danny-runtime-audit.XXXXXXXX")
trap 'cp "$work/desktop.gradle.kts" "$desktop"; cp "$work/runtime-modules.txt" "$module_file"' EXIT
cp "$desktop" "$work/desktop.gradle.kts"
cp "$module_file" "$work/runtime-modules.txt"

prepare_full_variant() {
    # Substitute only the Compose root list in the disposable checkout.
    for archive in "$jdk"/jmods/*.jmod; do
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


measure_variant() {
    local variant=$1 bundle runtime suffix= package
    case $target in
        mac-*)
            bundle="$build/app/Danny.app"
            runtime="$bundle/Contents/runtime/Contents/Home"
            ;;
        win-*)
            bundle="$build/app/Danny"
            runtime="$bundle/runtime"
            suffix=.exe
            ;;
        *) printf 'Unsupported target: %s\n' "$target" >&2; return 1 ;;
    esac
    "$runtime/bin/keytool$suffix" -list -cacerts -storepass changeit > "$work/$variant-keytool.txt"
    # Compose's format-specific DMG/MSI outputs differ from the custom Linux directory.
    package=$(find "$build/$extension" -maxdepth 1 -type f -name "*.$extension")
    if [[ ! -f $package ]]; then
        printf 'Expected one %s package in %s\n' "$extension" "$build/$extension" >&2
        return 1
    fi
    printf 'runtime-audit %s %s modules %s\n' "$target" "$variant" "$(wc -l < "$module_file")"
    pwsh -NoLogo -NoProfile -File scripts/runtime-audit-startup.ps1 \
        -Target "$target" -Variant "$variant" -Bundle "$bundle" -Runtime "$runtime" -Package "$package" -Work "$work"
    mkdir "$work/$variant"
    mv "$bundle" "$work/$variant/"
    if [[ $variant == selected ]]; then
        cp "$package" "$work/selected/danny.$extension"
    fi
}

for variant in selected full; do
    if [[ $variant == full ]]; then
        prepare_full_variant
        rm -rf "$build"
    fi
    for target_task in verifyNativeDistributionLauncher "$package_task"; do
        ./gradlew --no-daemon --no-configuration-cache ":desktop:$target_task"
    done
    measure_variant "$variant"
done
if [[ $target == win-x64 ]]; then
    work=$(cygpath -w "$work")
fi
pwsh -NoLogo -NoProfile -File scripts/runtime-audit-startup.ps1 -Target "$target" -Work "$work" -Measure

if [[ $target == win-x64 ]]; then
    # Unlike the timing probe, run the real installed-package smoke without a system JDK.
    pwsh -NoLogo -NoProfile -File scripts/smoke-release-windows.ps1 -Kind msi -Artifact "$work/selected/danny.msi"
else
    bash scripts/smoke-release-posix.sh macos dmg "$work/selected/danny.dmg"
fi
