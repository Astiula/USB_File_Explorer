#!/bin/bash
set -euo pipefail
app="$1"
mkdir -p screenshots
for family in iPhone iPad; do
    device=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
family=sys.argv[1]
devices=json.load(sys.stdin)["devices"]
for runtime in reversed(list(devices)):
    if ".iOS-" not in runtime: continue
    for device in devices[runtime]:
        if device["name"].startswith(family) and device["isAvailable"]:
            print(device["udid"])
            sys.exit(0)
sys.exit("No available "+family+" simulator")
' "$family")
    echo "Testing $family $device"
    xcrun simctl bootstatus "$device" -b
    xcrun simctl install "$device" "$app"
    xcrun simctl launch "$device" pl.usbexplorer.apple -AppleLanguages '(pl)' -AppleLocale pl_PL
    sleep 12
    xcrun simctl io "$device" screenshot "screenshots/$family.png"
    xcrun simctl terminate "$device" pl.usbexplorer.apple
    xcrun simctl shutdown "$device"
done
