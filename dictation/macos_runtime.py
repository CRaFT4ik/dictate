"""Retire obsolete, private Dictate interpreters after a successful launch."""

import fcntl
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys


def _is_runtime(path):
    # Older builds have no ownership marker. Match the private distribution
    # layout as well as the full archive digest before touching any directory.
    packages = path / "lib/python3.12/site-packages"
    return (
        re.fullmatch(r"python-[0-9a-f]{64}", path.name.removeprefix(".retired-"))
        and not path.is_symlink()
        and (path / "BUILD").is_file()
        and (path / "bin/python3.12").is_file()
        and (packages / "copykitten").is_dir()
        and (packages / "sherpa_onnx").is_dir()
    )


def cleanup_runtimes():
    current = Path(sys.executable).resolve().parents[1]
    home = Path(os.environ["DICTATE_HOME"]).resolve()
    if current.parent != home or not _is_runtime(current):
        return
    try:
        # The Rust launcher holds this lock from extraction through spawn.
        # ps also covers workers from older builds without the lock protocol.
        with (home / ".runtime.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            processes = subprocess.check_output(
                ["/bin/ps", "-axww", "-o", "command="], timeout=5
            )
            if os.fsencode(current.name) not in processes:
                return
            for path in home.glob(".retired-python-*"):
                if _is_runtime(path):
                    shutil.rmtree(path)
            for path in home.glob("python-*"):
                if path == current or not _is_runtime(path) or os.fsencode(path.name) in processes:
                    continue
                retired = home / (".retired-" + path.name)
                path.rename(retired)
                shutil.rmtree(retired)
    except (OSError, subprocess.SubprocessError) as error:
        print(f"Dictate runtime cleanup: {error}", file=sys.stderr)
