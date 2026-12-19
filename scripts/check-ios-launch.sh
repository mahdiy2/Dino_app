#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
phones = [(tuple(map(int, runtime.rsplit("iOS-", 1)[1].split("-"))), device["udid"])
          for runtime, devices in json.load(sys.stdin)["devices"].items()
          if ".iOS-" in runtime
          for device in devices if device["name"].startswith("iPhone")]
if not phones:
    sys.exit("Install an iPhone simulator runtime in Xcode Settings > Components.")
print(max(phones)[1])
')
build=(xcodebuild -project iosApp/SecMessage.xcodeproj -scheme SecMessage -configuration Debug \
    -destination "platform=iOS Simulator,id=$device" -derivedDataPath "$PWD/build/iphone" \
    -parallel-testing-enabled NO -only-testing:SecMessageUITests/MobileLauncherTests/testFreshInstallReachesLogin)
"${build[@]}" build-for-testing
if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
    # Return compiler memory to the simulator on a small hosted runner.
    ./gradlew --stop
    (
        until pid=$(pgrep -x SecMessage | head -1) && [[ -n "$pid" ]]; do sleep 2; done
        sleep 35
        sample "$pid" 3 -file "$RUNNER_TEMP/launch-sample.txt" || true
    ) &
    monitor=$!
    trap 'kill "$monitor" 2>/dev/null || true' EXIT
fi
"${build[@]}" test-without-building
