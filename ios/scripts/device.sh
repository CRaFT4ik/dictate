#!/bin/bash
set -euo pipefail

if [[ $# != 3 || ! $1 =~ ^[A-Za-z0-9-]+$ || ! $2 =~ ^[A-Z0-9]{10}$ || ! $3 =~ ^[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$ ]]; then
  echo "Usage: ios/scripts/device.sh DEVICE_UDID TEAM_ID BUNDLE_ID" >&2
  echo "Use the UDID from Xcode → Window → Devices and Simulators." >&2
  exit 2
fi
udid=$1
team=$2
bundle=$3
cd "$(dirname "$0")/.."
if [[ $(uname -s) != Darwin ]] || ! xcrun --find devicectl >/dev/null; then
  echo "This command requires macOS and full Xcode." >&2
  exit 1
fi
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
xcrun devicectl device info details --device "$udid" >/dev/null
scripts/prepare.sh
derived=$(mktemp -d "$PWD/build/device.XXXXXXXX")
trap 'rm -rf "$derived"' EXIT
xcodebuild -project Dictate.xcodeproj -scheme Dictate -configuration Release \
  -destination "platform=iOS,id=$udid" -derivedDataPath "$derived" \
  DICTATE_TEAM="$team" DICTATE_ID="$bundle" CODE_SIGN_STYLE=Automatic build
app="$derived/Build/Products/Release-iphoneos/Dictate.app"
codesign --verify --deep --strict "$app"
python3 - "$app" "$bundle" "$team" <<'PY'
import plistlib
import subprocess
import sys
from pathlib import Path

app, bundle, team = sys.argv[1:]
for path, identifier in [(Path(app), bundle), (Path(app) / "PlugIns/DictateKeyboard.appex", bundle + ".keyboard")]:
    info = plistlib.loads((path / "Info.plist").read_bytes())
    signature = plistlib.loads(subprocess.check_output(["codesign", "-d", "--entitlements", "-", str(path)]))
    if info.get("CFBundleIdentifier") != identifier or info.get("DictateID") != bundle:
        sys.exit(f"{path.name} has an unexpected bundle identifier")
    if signature.get("com.apple.developer.team-identifier") != team:
        sys.exit(f"{path.name} is signed by a different team")
    if "group." + bundle not in signature.get("com.apple.security.application-groups", []):
        sys.exit(f"Enable group.{bundle} for {identifier} in Signing & Capabilities")
PY
xcrun devicectl device install app --device "$udid" "$app"
xcrun devicectl device process launch --device "$udid" "$bundle"
