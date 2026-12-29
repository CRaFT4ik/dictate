"""
Builds Dictate.exe.

    python build.py            # download vendor files if missing, then build
    python build.py --clean    # also wipe dist/ and the PyInstaller work dir

Requires PyInstaller, Cargo and a 64-bit Windows Python (any version — the exe carries
its own embeddable interpreter, so the build Python is only a packaging tool).
"""

import argparse
import os
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
VENDOR = ROOT / "vendor"
PROJECT = ROOT.parents[1]
DOCS = ROOT / "docs"
DIST = ROOT / "dist"
WORK = ROOT / "build_tmp"

PY_VERSION = "3.12.10"          # keep in sync with bootstrap.PY_VERSION
PY_ZIP = f"python-{PY_VERSION}-embed-amd64.zip"

DOWNLOADS = {
    PY_ZIP: f"https://www.python.org/ftp/python/{PY_VERSION}/{PY_ZIP}",
    "get-pip.py": "https://bootstrap.pypa.io/get-pip.py",
}

# Visual C++ runtime, deployed app-local next to the interpreter.
#
# The embeddable Python ships vcruntime140.dll and vcruntime140_1.dll, which is
# enough for Python and pip, but not msvcp140.dll — the C++ standard library that
# ctranslate2, onnxruntime and torch all link against. A developer machine has it
# in System32 because the redistributable is installed; a clean Windows 10 does
# not, and torch dies with "Error loading c10.dll or one of its dependencies".
#
# The first five entries were found by tools/check_crt.py; the rest are siblings
# from the same redistributable, included because a future wheel may want them.
# Taken from System32 of the build machine — for a public release prefer the copies
# under VC\Redist\MSVC\<ver>\x64\Microsoft.VC143.CRT\.
VCRT_FILES = (
    "msvcp140.dll",                 # ctranslate2, torch, 40 modules
    "msvcp140_1.dll",               # onnxruntime
    "msvcp140_atomic_wait.dll",     # torch_python
    "vcruntime140_threads.dll",     # torch_cpu
    "vcomp140.dll",                 # OpenMP: scikit-learn and friends
    "msvcp140_2.dll",
    "msvcp140_codecvt_ids.dll",
    "concrt140.dll",
)
SYSTEM32 = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32"

EXCLUDES = [
    "PIL", "numpy", "tkinter", "unittest", "test", "lib2to3", "pydoc_data",
    "sqlite3", "xmlrpc", "distutils", "setuptools", "pip",
]


def fetch():
    VENDOR.mkdir(parents=True, exist_ok=True)
    for name, url in DOWNLOADS.items():
        dst = VENDOR / name
        if dst.exists() and dst.stat().st_size > 0:
            print(f"  have {name} ({dst.stat().st_size / 1024:.0f} KB)")
            continue
        print(f"  downloading {name} <- {url}")
        tmp = dst.with_suffix(dst.suffix + ".part")
        urllib.request.urlretrieve(url, tmp)
        tmp.replace(dst)
        print(f"  saved {name} ({dst.stat().st_size / 1024:.0f} KB)")

    collect_vcrt()


def collect_vcrt():
    """Copy the app-local Visual C++ runtime out of System32."""
    out = VENDOR / "vcrt"
    out.mkdir(parents=True, exist_ok=True)
    missing, total = [], 0
    for name in VCRT_FILES:
        src = SYSTEM32 / name
        if not src.exists():
            missing.append(name)
            continue
        dst = out / name
        if not dst.exists() or dst.stat().st_size != src.stat().st_size:
            shutil.copyfile(src, dst)
        total += dst.stat().st_size
    if missing:
        raise SystemExit(
            "Visual C++ runtime files not found in System32:\n  "
            + "\n  ".join(missing)
            + "\nInstall the VC++ redistributable on the build machine:\n"
              "  https://aka.ms/vs/17/release/vc_redist.x64.exe"
        )
    print(f"  vcrt: {len(VCRT_FILES)} files ({total / 1024:.0f} KB)")


def build(clean):
    if clean:
        for d in (DIST, WORK):
            shutil.rmtree(d, ignore_errors=True)

    subprocess.run([sys.executable, PROJECT / "native/build.py", "desktop"], check=True)
    ui = PROJECT / "ui"
    subprocess.run(["cargo", "build", "--locked", "--release"], cwd=ui, check=True)
    data = [
        ui / "target/release/dictate-ui.exe",
        VENDOR / PY_ZIP,
        VENDOR / "get-pip.py",
        ROOT / "microphone.ico",
        PROJECT / "dictate.py",
        PROJECT / "LICENSE",
        PROJECT / "LICENSE-APACHE-2.0.txt",
        PROJECT / "THIRD-PARTY-NOTICES.txt",
        PROJECT / "hallucinations.txt",
    ]
    missing = [str(p) for p in data if not p.exists()]
    if missing:
        raise SystemExit("Missing build inputs:\n  " + "\n  ".join(missing))

    vcrt = sorted((VENDOR / "vcrt").glob("*.dll"))
    if len(vcrt) != len(VCRT_FILES):
        raise SystemExit(f"expected {len(VCRT_FILES)} vcrt files, found {len(vcrt)}")

    cmd = [
        sys.executable, "-m", "PyInstaller",
        "--onefile", "--windowed", "--icon", str(ROOT / "microphone.ico"), "--noupx", "--clean", "--noconfirm",
        "--name", "Dictate",
        "--distpath", str(DIST),
        "--workpath", str(WORK),
        "--specpath", str(WORK),
    ]
    for p in data:
        cmd += ["--add-data", f"{p};."]
    cmd += ["--add-data", f"{PROJECT / 'dictation/dictate_asr.dll'};dictation"]
    for module in sorted((PROJECT / "dictation").glob("*.py")):
        cmd += ["--add-data", f"{module};dictation"]
    for p in vcrt:
        cmd += ["--add-data", f"{p};vcrt"]
    for m in EXCLUDES:
        cmd += ["--exclude-module", m]
    cmd.append(str(ROOT / "bootstrap.py"))

    print("\n" + " ".join(cmd) + "\n")
    subprocess.check_call(cmd, cwd=ROOT)

    # Ship the end-user note beside the exe. It lives in docs/ so that
    # --clean, which wipes dist/, cannot eat it.
    shutil.copyfile(ui / "fonts/Manrope-OFL.txt", DIST / "Manrope-OFL.txt")
    shutil.copyfile(PROJECT / "LICENSE", DIST / "LICENSE.txt")
    shutil.copyfile(PROJECT / "LICENSE-APACHE-2.0.txt", DIST / "LICENSE-APACHE-2.0.txt")
    shutil.copyfile(PROJECT / "THIRD-PARTY-NOTICES.txt", DIST / "THIRD-PARTY-NOTICES.txt")
    for note in DOCS.glob("*.txt"):
        shutil.copyfile(note, DIST / note.name)

    exe = DIST / "Dictate.exe"
    print(f"\nBuilt {exe}  ({exe.stat().st_size / 2**20:.1f} MB)")

    archive = make_archive(exe)
    print(f"Ready to send: {archive}  ({archive.stat().st_size / 2**20:.1f} MB)")


def make_archive(exe):
    """A zip holding the exe and the note — the thing you actually hand over.

    Zipping matters: Gmail and most corporate filters reject a bare .exe, and the
    archive keeps the instructions attached to the program instead of relying on
    the sender to remember them.
    """
    archive = DIST / "Dictate.zip"
    if archive.exists():
        archive.unlink()
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.write(exe, exe.name)
        for note in sorted(DIST.glob("*.txt")):
            zf.write(note, note.name)
    return archive


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--clean", action="store_true")
    args = ap.parse_args()
    print("Vendor files:")
    fetch()
    build(args.clean)
