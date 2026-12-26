#!/bin/bash
# Compila ProDraw. Usa gli strumenti Android già presenti in "Video Library", senza modificarli.
# Per usarne altri: imposta JAVA_HOME e ANDROID_HOME prima di lanciarlo.
set -e
cd "$(dirname "${BASH_SOURCE[0]}")"
T="$(cd .. && pwd)/Video Library/.toolchain"
export JAVA_HOME="${JAVA_HOME:-$T/jdk}" ANDROID_HOME="${ANDROID_HOME:-$T/sdk}"
[ -d "$T/gradle-home/caches" ] && export GRADLE_RO_DEP_CACHE="$T/gradle-home/caches"
G="$T/gradle/gradle-9.9.4/bin/gradle"; [ -x "$G" ] || G=./gradlew
exec "$G" "${@:-assembleDebug}"
