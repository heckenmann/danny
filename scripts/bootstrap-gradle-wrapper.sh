#!/usr/bin/env bash
# Generate the pinned Gradle wrapper JAR without configuring the application build.
set -euo pipefail

version="${1:?expected pinned Gradle version}"
[[ "$version" =~ ^[0-9]+(\.[0-9]+)+$ ]]

temporary_build="$(mktemp -d)"
trap 'rm -rf -- "$temporary_build"' EXIT
mkdir -p "$temporary_build/gradle/wrapper"
cp gradle/wrapper/gradle-wrapper.properties "$temporary_build/gradle/wrapper/"
printf 'rootProject.name = "wrapper-bootstrap"\n' > "$temporary_build/settings.gradle"

gradle --project-dir "$temporary_build" wrapper --gradle-version "$version"
test -s "$temporary_build/gradle/wrapper/gradle-wrapper.jar"
install -m 0644 "$temporary_build/gradle/wrapper/gradle-wrapper.jar" gradle/wrapper/gradle-wrapper.jar
