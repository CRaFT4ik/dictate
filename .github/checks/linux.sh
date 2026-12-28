#!/usr/bin/env bash
set -euo pipefail
export DICTATE_HOME="$RUNNER_TEMP/profile" GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=1
cd Dictate
./Start-Dictate.sh --help
.venv/bin/python -m pip install -q numpy sounddevice copykitten pynput
.venv/bin/python -c 'from dictation import engine, filtering, desktop'
./Start-Dictate.sh &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
window=$(timeout 45 xdotool search --sync --onlyvisible --name '^Dictate$' | head -1)
sleep 4
kill -0 "$pid"
xdotool getwindowgeometry "$window"
pgrep -af "^.*/WebKitWebProcess " | head -5
