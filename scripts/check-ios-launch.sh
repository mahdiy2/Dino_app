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
xcodebuild -project iosApp/SecMessage.xcodeproj -scheme SecMessage -configuration Debug \
    -destination "platform=iOS Simulator,id=$device" -derivedDataPath "$PWD/build/iphone" \
    -parallel-testing-enabled NO -only-testing:SecMessageUITests/MobileLauncherTests/testFreshInstallReachesLogin \
    test
