#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p Vendor build
fetch() {
  local url=$1 file=$2 digest=$3
  curl -fsSL --retry 3 "$url" -o "$file"
  echo "$digest  $file" | shasum -a 256 -c -
}
if [[ ! -x Vendor/xcodegen/bin/xcodegen ]]; then
  fetch https://github.com/yonaskolb/XcodeGen/releases/download/2.49.1/xcodegen.zip build/gen.zip 85a9fc411a8d0c1679093b9cd56f6cc4d6b360758eb8a0819cc730e10730f63b
  unzip -qo build/gen.zip -d Vendor
  rm build/gen.zip
fi
if [[ ! -f Vendor/1.12.39.ready ]]; then
  fetch https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.39/sherpa-onnx-v1.12.39-ios-no-tts.tar.bz2 build/runtime.tar.bz2 475fb9015a4af51132cd158df0e06497b0ff072c288ee97b2f22c386dc41b39f
  tar -xjf build/runtime.tar.bz2 -C build
  cp -R build/build-ios-no-tts/. Vendor/
  find build/build-ios-no-tts -depth -delete
  touch Vendor/1.12.39.ready
  rm build/runtime.tar.bz2
fi
python3 ../native/build.py ios
python3 scripts/resources.py
xcrun swift scripts/icon.swift
Vendor/xcodegen/bin/xcodegen generate
