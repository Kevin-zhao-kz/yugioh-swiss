#!/bin/sh
ROOT="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-$ROOT/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$ROOT/tools/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
exec "$ROOT/tools/gradle-8.5/bin/gradle" "$@"
