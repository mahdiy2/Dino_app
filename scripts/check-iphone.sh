#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || true)}"
if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "Install the macOS JDK 21 package and reopen Terminal. See docs/iphone.md." >&2
    exit 1
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
xcodebuild -version
xcrun --sdk iphoneos --show-sdk-version
xcodebuild -project iosApp/SecMessage.xcodeproj -scheme SecMessage -configuration Debug \
    -destination 'generic/platform=iOS' -derivedDataPath "$PWD/build/iphone" \
    CODE_SIGNING_ALLOWED=NO build
app="$PWD/build/iphone/Build/Products/Debug-iphoneos/SecMessage.app"
test -x "$app/SecMessage"
plutil -lint "$app/Info.plist"
test "$(/usr/libexec/PlistBuddy -c 'Print :SecMessageBackendURL' "$app/Info.plist")" = 'http://193.36.73.174/'
test "$(/usr/libexec/PlistBuddy -c 'Print :NSAppTransportSecurity:NSExceptionDomains:193.36.73.174:NSExceptionAllowsInsecureHTTPLoads' "$app/Info.plist")" = true
echo "Unsigned iPhone build passed. Open iosApp/SecMessage.xcodeproj for signing and installation."
