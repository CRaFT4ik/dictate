#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
python="${PYTHON:-python3}"
if [[ -z "${VIRTUAL_ENV:-}" ]]; then
    if [[ ! -x "$root/.venv/bin/python" ]]; then
        "$python" -m venv "$root/.venv"
    fi
    python="$root/.venv/bin/python"
fi
exec "$python" "$root/dictate.py" "$@"
