#!/usr/bin/env bash
set -euo pipefail
export DICTATE_HOME="${DICTATE_HOME:-${XDG_DATA_HOME:-$HOME/.local/share}/dictate}"
exec bash "$(dirname -- "$0")/dictate.sh" "$@"
