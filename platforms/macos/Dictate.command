#!/usr/bin/env bash
set -euo pipefail
export DICTATE_HOME="${DICTATE_HOME:-$HOME/Library/Application Support/Dictate}"
exec bash "$(dirname -- "$0")/dictate.sh" "$@"
