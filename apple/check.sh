#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
xcrun --sdk macosx swiftc -swift-version 5 Explorer/NTFS.swift Explorer/Storage.swift Tests/main.swift -o "$work/check"
fixtures="$PWD/../tests/fixtures.py"
cd "$work"
python3 "$fixtures"
./check
