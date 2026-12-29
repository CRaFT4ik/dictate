"""Build a desktop distribution from the shared source tree."""

import argparse
import os
from pathlib import Path
import subprocess
import sys
import tarfile

ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"


def build_unix(target, binary=None):
    """Package scripts with Unix permissions even when building on Windows."""
    files = [
        "dictate.py", "dictate.sh", "server.py", "client.py", "wav_utils.py",
        "hallucinations.txt", "LICENSE", "LICENSE-APACHE-2.0.txt", "THIRD-PARTY-NOTICES.txt", "requirements.txt", "README.md", "ui/fonts/Manrope-OFL.txt",
        "README.ru.md", "ARCHITECTURE.md",
    ]
    files.extend(f"dictation/{p.name}" for p in sorted((ROOT / "dictation").glob("*.py")))
    if binary and target == "linux":
        files.append("dictation/libdictate_asr.so")
    if binary is None:
        files += ["native/build.py", "native/bridge.rs"]
        files += ["ui/rust-toolchain.toml", "ui/Cargo.toml", "ui/Cargo.lock", "platforms/windows/microphone.ico"]
        files.extend(f"ui/fonts/{p.name}" for p in sorted((ROOT / "ui/fonts").glob("*.woff2")))
        files.extend(f"ui/src/{p.name}" for p in sorted((ROOT / "ui/src").iterdir()) if p.is_file())
    launcher = "Dictate.command" if target == "macos" else "Start-Dictate.sh"
    DIST.mkdir(exist_ok=True)
    artifact = DIST / f"Dictate-{target}.tar.gz"
    with tarfile.open(artifact, "w:gz") as archive:
        for name in files + [f"platforms/{target}/{launcher}"]:
            source = ROOT / name
            destination = launcher if name == f"platforms/{target}/{launcher}" else name
            info = archive.gettarinfo(str(source), "Dictate/" + destination)
            info.mode = 0o755 if name.endswith((".sh", ".command")) else 0o644
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            with source.open("rb") as stream:
                archive.addfile(info, stream)
        if binary:
            info = archive.gettarinfo(str(binary), "Dictate/dictate-ui")
            info.mode = 0o755
            with binary.open("rb") as stream:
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
        binary = None
        if (target, sys.platform) in {("linux", "linux"), ("macos", "darwin")}:
            subprocess.run([sys.executable, ROOT / "native/build.py", "desktop"], check=True)
            subprocess.run(["cargo", "build", "--locked", "--release"], cwd=ROOT / "ui", check=True)
            binary = Path(os.environ.get("CARGO_TARGET_DIR", ROOT / "ui/target")) / "release/dictate-ui"
        if target == "macos" and binary:
            from platforms.macos.package import build_app

            print(build_app(binary.resolve(), DIST))
        else:
            print(build_unix(target, binary))


if __name__ == "__main__":
    main()
