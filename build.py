"""Build a desktop distribution from the shared source tree."""

import argparse
import os
from pathlib import Path
import subprocess
import sys
import tarfile

ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"


def build_unix(target):
    """Package scripts with Unix permissions even when building on Windows."""
    files = [
        "dictate.py", "dictate.sh", "server.py", "client.py", "wav_utils.py",
        "hallucinations.txt", "LICENSE", "requirements.txt", "README.md",
        "README.ru.md", "ARCHITECTURE.md",
    ]
    files.extend(f"dictation/{p.name}" for p in sorted((ROOT / "dictation").glob("*.py")))
    launcher = "Dictate.command" if target == "macos" else "Start-Dictate.sh"
    DIST.mkdir(exist_ok=True)
    artifact = DIST / f"Dictate-{target}.tar.gz"
    with tarfile.open(artifact, "w:gz") as archive:
        for name in files + [f"platforms/{target}/{launcher}"]:
            source = ROOT / name
            destination = launcher if name.startswith("platforms/") else name
            info = archive.gettarinfo(str(source), "Dictate/" + destination)
            info.mode = 0o755 if name.endswith((".sh", ".command")) else 0o644
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            with source.open("rb") as stream:
                archive.addfile(info, stream)
    return artifact


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=["windows", "linux", "macos"])
    target = parser.parse_args().target
    if target == "windows":
        if os.name != "nt":
            parser.error("Build the EXE on Windows with 64-bit Python.")
        subprocess.run([sys.executable, ROOT / "platforms/windows/build.py"], check=True)
    else:
        print(build_unix(target))


if __name__ == "__main__":
    main()
