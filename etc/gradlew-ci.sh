#!/usr/bin/env bash
#
# Run Gradle with settings that fit a small machine.
#
# Why this exists: `gradle.properties` asks for `-Xmx6g`, but CI containers and
# small VMs often cap the whole cgroup at 4 GiB. The Gradle daemon then gets
# OOM-killed mid-compile and Gradle reports the confusing
#
#   "Gradle build daemon disappeared unexpectedly"
#
# with no compiler error at all. This wrapper keeps the same Gradle, only with
# a heap that fits, one worker, and the Kotlin compiler inside the Gradle JVM
# (so a second 6 GiB Kotlin daemon is never started).
#
#   ./etc/gradlew-ci.sh :compileDebugKotlin
#   GRADLE_HEAP=1500m ./etc/gradlew-ci.sh :assembleDebug
#   GRADLE_WORKERS=2 ./etc/gradlew-ci.sh :compileDebugKotlin
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS_DIR="${SOLINA_BUILD_TOOLS:-$HOME/.cache/solina-build}"

export JAVA_HOME="${JAVA_HOME:-$TOOLS_DIR/jdk}"
export ANDROID_HOME="${ANDROID_HOME:-$TOOLS_DIR/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [ ! -x "$JAVA_HOME/bin/java" ]; then
    echo "No JDK at $JAVA_HOME — run ./etc/setup-build-env.sh first." >&2
    exit 1
fi

exec "$ROOT/gradlew" \
    --no-daemon \
    --console=plain \
    --max-workers="${GRADLE_WORKERS:-1}" \
    -Dorg.gradle.parallel=false \
    -Dorg.gradle.jvmargs="-Xmx${GRADLE_HEAP:-2400m} -Dfile.encoding=UTF-8" \
    -Dkotlin.compiler.execution.strategy=in-process \
    "$@"
