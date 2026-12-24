#!/usr/bin/env bash
# Runs the tests that need no TV or emulator. Needs a JDK and the Android SDK (platform 34).
set -euo pipefail
cd "$(dirname "$0")/.."
case "$(uname -s)" in Darwin) default_sdk="$HOME/Library/Android/sdk" ;; *) default_sdk="$HOME/Android/Sdk" ;; esac
android_jar="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$default_sdk}}/platforms/android-34/android.jar"
[ -f "$android_jar" ] || { echo "Set ANDROID_HOME and install \"platforms;android-34\"." >&2; exit 1; }
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
find src tests -name '*.java' > "$out/sources.txt"
javac -Xlint:all,-options,-serial,-deprecation -encoding UTF-8 -cp "$android_jar" -d "$out" "@$out/sources.txt"
java -cp "$out:$android_jar" io.github.codemastervy.arcvolume.PlainTests
