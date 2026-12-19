#!/bin/sh
set -eu
[ "${OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED:-}" != YES ] || exit 0
cd "$SRCROOT/.."
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
    JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || true)
    if [ ! -x "$JAVA_HOME/bin/java" ]; then
        JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    fi
fi
if [ ! -x "$JAVA_HOME/bin/java" ]; then
    echo "error: Install a JDK 21 for macOS. See docs/iphone.md." >&2
    exit 1
fi
export JAVA_HOME
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
exec "${GRADLE_EXECUTABLE:-./gradlew}" :composeApp:embedAndSignAppleFrameworkForXcode
