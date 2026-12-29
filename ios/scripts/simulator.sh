#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
udid=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; print(next(d["udid"] for devices in json.load(sys.stdin)["devices"].values() for d in devices if "iPhone" in d["name"]))')
app=build/derived/Build/Products/Debug-iphonesimulator/Dictate.app
id=io.github.craft4ik.dictate
test -f "$app/PlugIns/DictateKeyboard.appex/DictateKeyboard"
xcrun simctl bootstatus "$udid" -b
trap 'xcrun simctl shutdown "$udid"' EXIT
xcrun simctl install "$udid" "$app"
xcrun simctl launch "$udid" "$id" -AppleLanguages '(ru)'
sleep 8
xcrun simctl io "$udid" screenshot build/launch.png
xcrun simctl terminate "$udid" "$id"
container=$(xcrun simctl get_app_container "$udid" "$id" data)
docs="$container/Documents"
models="$container/Library/Application Support/Models"
xcrun simctl privacy "$udid" grant microphone "$id"

check_voice() {
  local model=$1 expected=$2
  local mode=--restore
  if [[ "$expected" == zero ]]; then
    mode=--download
    curl -fsSL --retry 3 https://raw.githubusercontent.com/alphacep/vosk-api/62eff59f481bed86f32c16f0b5748902fee6a8f6/python/example/test.wav -o "$docs/sample.wav"
    echo "dcfea5712c43a43ba7ae8083afb39d36993e5a69c46e88b68aaa72b65cb615bb  $docs/sample.wav" | shasum -a 256 -c -
  else
    # Match the durable state after a process exit during extraction.
    local pending="$models/.pending-$model.tar.bz2"
    mkdir -p "$models/.stage-$model"
    echo partial > "$models/.stage-$model/encoder.int8.onnx"
    curl -fsSL --retry 3 "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$model.tar.bz2" -o "$pending"
    tar xjOf "$pending" "$model/test_wavs/example.wav" > "$docs/sample.wav"
    echo "d8aaaa18a5098d7c6de0595ae7ac1e64cacd0d4022af3595213bdaf23be77e69  $docs/sample.wav" | shasum -a 256 -c -
  fi
  xcrun simctl launch "$udid" "$id" --check-voice "$mode" -model "$model" -setup done -AppleLanguages '(ru)'
  for ((n=0;n<360;n++)); do
    [[ -e "$docs/result.txt" ]] && break
    sleep 1
  done
  xcrun simctl io "$udid" screenshot "build/$expected.png"
  if ! grep -iq "^Note: .*$expected" "$docs/result.txt"; then
    tail -n 10 "$container/Library/Caches/Dictate.log" || true
    cat "$docs/result.txt" || true
    exit 1
  fi
  cat "$docs/result.txt"
  xcrun simctl terminate "$udid" "$id"
  rm "$docs/result.txt" "$docs/sample.wav"
}
check_voice sherpa-onnx-nemo-streaming-fast-conformer-transducer-en-480ms-int8 zero
check_voice sherpa-onnx-nemo-transducer-punct-giga-am-v3-russian-2025-12-16 похвал
