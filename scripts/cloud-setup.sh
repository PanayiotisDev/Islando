#!/usr/bin/env bash
# Installs the Android SDK in a Linux cloud session, for tests and builds there.
# Needs network access to dl.google.com. Safe to run again.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-$HOME/android-sdk}"
manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$manager" ]; then
  tmp="$(mktemp -d)"
  curl -fsSL -o "$tmp/tools.zip" \
    https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
  unzip -q "$tmp/tools.zip" -d "$tmp"
  mkdir -p "$sdk/cmdline-tools"
  mv "$tmp/cmdline-tools" "$sdk/cmdline-tools/latest"
  rm -rf "$tmp"
fi
(yes || true) | "$manager" --sdk_root="$sdk" --licenses > /dev/null
"$manager" --sdk_root="$sdk" "platforms;android-36" "build-tools;36.0.0" > /dev/null
echo "sdk.dir=$sdk" > local.properties
echo "Android SDK ready in $sdk"
