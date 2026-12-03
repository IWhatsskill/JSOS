#!/usr/bin/env bash
# Source this file before building on the VPS:  . tools/env.sh
# It points Gradle at the system Java 21 and the shared Android SDK in
# /opt/android-sdk, and keeps the Gradle home inside the project.
# On another host, set JAVA_HOME / ANDROID_HOME yourself; nothing here is required.
_jsos_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$_jsos_root/.gradle-home}"
export PATH="$JAVA_HOME/bin:$PATH"
unset _jsos_root
