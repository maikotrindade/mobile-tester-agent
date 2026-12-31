#!/usr/bin/env bash
# Builds src/main/resources/device/screen-reader.dex. Run it after changing src/, and commit the result.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
D8="$SDK/build-tools/34.0.0/d8"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

mkdir -p "$OUT/stubs" "$OUT/classes"
javac --release 11 -cp "$ANDROID_JAR" -d "$OUT/stubs" $(find stubs -name '*.java')
javac --release 11 -cp "$ANDROID_JAR:$OUT/stubs" -d "$OUT/classes" src/*.java
"$D8" --release --min-api 26 --lib "$ANDROID_JAR" --classpath "$OUT/stubs" --output "$OUT" "$OUT"/classes/*.class
mkdir -p ../../src/main/resources/device
cp "$OUT/classes.dex" ../../src/main/resources/device/screen-reader.dex
