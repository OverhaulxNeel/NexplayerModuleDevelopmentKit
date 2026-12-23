#!/bin/bash
# Build nexmodule-api.jar (contract v1) with javac + android.jar.
# Compile-only for module makers: never bundle these classes into
# a module dex — the host provides them via its classloader.
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_JAR="${ANDROID_JAR:-}"
if [ -z "$ANDROID_JAR" ] && [ -n "${ANDROID_HOME:-}" ]; then
    ANDROID_JAR="$(ls "$ANDROID_HOME"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$ANDROID_JAR" ] || [ ! -f "$ANDROID_JAR" ]; then
    echo "error: android.jar not found; set ANDROID_HOME or ANDROID_JAR" >&2
    exit 1
fi
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"

rm -rf build
mkdir -p build/classes build/libs
"$JAVAC" -encoding UTF-8 -cp "$ANDROID_JAR" -d build/classes \
    src/main/java/neel/nex/player/modules/host/ModuleHost.java \
    src/main/java/neel/nex/player/modules/host/NexModule.java \
    src/main/java/neel/nex/player/modules/host/NexModulePlayerControls.java \
    src/main/java/neel/nex/player/modules/host/NexModuleBrowser.java \
    src/main/java/neel/nex/player/modules/host/NexModuleSettings.java
"$JAR" --create --file build/libs/nexmodule-api.jar -C build/classes .
echo "built build/libs/nexmodule-api.jar (android.jar: $ANDROID_JAR)"
"$JAR" --list --file build/libs/nexmodule-api.jar
