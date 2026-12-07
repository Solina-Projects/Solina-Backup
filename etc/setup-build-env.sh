#!/usr/bin/env bash
#
# Solina Backup — reproducible Android build environment.
#
# Installs a JDK and the Android SDK **without root** into a cache directory
# and writes `local.properties` for Gradle. Nothing here touches the project
# tree except `local.properties`, which is git-ignored.
#
#   ./etc/setup-build-env.sh            # install / repair
#   ./etc/gradlew-ci.sh :compileDebugKotlin
#
# Everything is overridable:
#   SOLINA_BUILD_TOOLS  where the tools live   (default: ~/.cache/solina-build)
#   JDK_VERSION         JDK major version      (default: 21)
#   SDK_PLATFORM        platform package       (default: platforms;android-37.1)
#   SDK_BUILD_TOOLS     build-tools package    (default: build-tools;37.0.0)
#
# See Doc/BUILD-ENV.md for the 4 GiB / -Xmx6g trap this machine hits.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS_DIR="${SOLINA_BUILD_TOOLS:-$HOME/.cache/solina-build}"
JDK_VERSION="${JDK_VERSION:-21}"
SDK_PLATFORM="${SDK_PLATFORM:-platforms;android-37.1}"
SDK_BUILD_TOOLS="${SDK_BUILD_TOOLS:-build-tools;37.0.0}"
JDK_DIR="$TOOLS_DIR/jdk"
SDK_DIR="$TOOLS_DIR/android-sdk"
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
JDK_URL="https://api.adoptium.net/v3/binary/latest/${JDK_VERSION}/ga/linux/x64/jdk/hotspot/normal/eclipse"
CMDLINE_URL="${CMDLINE_URL:-https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip}"

say() { printf '\n==> %s\n' "$*"; }

mkdir -p "$TOOLS_DIR"

# ---------------------------------------------------------------- JDK
if [ -x "$JDK_DIR/bin/java" ]; then
    say "JDK already installed: $("$JDK_DIR/bin/java" -version 2>&1 | head -1)"
else
    say "Downloading JDK $JDK_VERSION into $JDK_DIR"
    tmp="$(mktemp -d "$TOOLS_DIR/jdk.XXXXXX")"
    curl -fsSL -o "$tmp/jdk.tar.gz" "$JDK_URL"
    tar xzf "$tmp/jdk.tar.gz" -C "$tmp"
    mv "$tmp"/jdk-* "$JDK_DIR"
    rm -rf "$tmp"
    say "JDK ready: $("$JDK_DIR/bin/java" -version 2>&1 | head -1)"
fi

# ---------------------------------------------------------------- Android SDK
if [ -x "$SDKMANAGER" ]; then
    say "Android command-line tools already installed"
else
    say "Downloading Android command-line tools into $SDK_DIR"
    tmp="$(mktemp -d "$TOOLS_DIR/sdk.XXXXXX")"
    curl -fsSL -o "$tmp/cmdline.zip" "$CMDLINE_URL"
    unzip -q "$tmp/cmdline.zip" -d "$tmp"
    mkdir -p "$SDK_DIR/cmdline-tools"
    mv "$tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
    rm -rf "$tmp"
fi

export JAVA_HOME="$JDK_DIR"
export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"
export PATH="$JAVA_HOME/bin:$PATH"

# `yes` gets SIGPIPE once sdkmanager stops reading; that must not fail the run.
say "Accepting SDK licenses"
set +o pipefail
yes 2>/dev/null | "$SDKMANAGER" --licenses >/dev/null || true
set -o pipefail

say "Installing $SDK_PLATFORM, $SDK_BUILD_TOOLS and platform-tools"
"$SDKMANAGER" "$SDK_PLATFORM" "$SDK_BUILD_TOOLS" "platform-tools" >/dev/null

# ---------------------------------------------------------------- local.properties
props="$ROOT/local.properties"
if [ -f "$props" ] && grep -q "^sdk.dir=$SDK_DIR$" "$props"; then
    say "local.properties already points at $SDK_DIR"
else
    say "Writing $props"
    printf 'sdk.dir=%s\n' "$SDK_DIR" > "$props"
fi

cat <<EOF

Environment ready.

  JAVA_HOME=$JDK_DIR
  ANDROID_HOME=$SDK_DIR

Build with the memory-safe wrapper (see Doc/BUILD-ENV.md):

  ./etc/gradlew-ci.sh :compileDebugKotlin
  ./etc/gradlew-ci.sh :assembleDebug

EOF
