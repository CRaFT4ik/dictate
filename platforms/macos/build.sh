#!/bin/bash
# Build from a Mac checkout using Command Line Tools and per-user dependencies.
set -euo pipefail

if [[ "$(uname -s)" != Darwin ]]; then
    echo "Run this script in Terminal on macOS." >&2
    exit 1
fi

cd "$(dirname "$0")/../.."
tools="$HOME/Library/Caches/Dictate/build-$(uname -m)"
mkdir -p "$tools"

if ! command -v uv >/dev/null; then
    if [[ ! -x "$tools/venv/bin/uv" ]]; then
        xcrun python3 -m venv "$tools/venv"
        "$tools/venv/bin/python" -m pip install uv
    fi
    export PATH="$tools/venv/bin:$PATH"
fi

if ! command -v cargo >/dev/null; then
    case "$(uname -m)" in
        arm64) arch=aarch64 ;;
        x86_64) arch=x86_64 ;;
        *) echo "Unsupported Mac architecture" >&2; exit 1 ;;
    esac
    export CARGO_HOME="$tools/cargo" RUSTUP_HOME="$tools/rustup"
    export PATH="$CARGO_HOME/bin:$PATH"
    if [[ ! -x "$CARGO_HOME/bin/cargo" ]]; then
        url="https://static.rust-lang.org/rustup/dist/$arch-apple-darwin/rustup-init"
        (
            cd "$tools"
            curl -fsSL "$url" -o rustup-init
            curl -fsSL "$url.sha256" -o rustup-init.sha256
            shasum -a 256 -c rustup-init.sha256
            chmod +x rustup-init
            ./rustup-init -y --no-modify-path --default-toolchain none
        )
    fi
    # The standalone ASR build runs before Cargo enters ui/. Set the
    # default only inside Dictate's private toolchain cache.
    if ! rustc --version >/dev/null 2>&1; then
        rustup set profile minimal
        rustup default stable
    fi
fi

# Cargo reads ui/rust-toolchain.toml when build.py runs it in ui/.
uv run --no-project --python 3.12 python build.py macos
open -R "$PWD/dist/Dictate.app"
