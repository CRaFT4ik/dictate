"""Build a Finder-launchable app with a private, relocatable CPython runtime."""

import hashlib
import os
import plistlib
import shutil
import subprocess
import tarfile
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def prepare_interpreter(stage):
    # Reuse uv's relocatable CPython even when build.py runs under another
    # Python (e.g. actions/setup-python). Never install packages into its base.
    found = subprocess.run(
        ["uv", "python", "find", "--system", "--managed-python", "--no-project", "cpython@3.12"],
        capture_output=True, text=True,
    )
    if found.returncode:
        # A clean CI runner has no managed interpreter. Keep the download
        # inside the same disposable system temp directory as the runtime.
        installs = stage / "interpreters"
        subprocess.run(["uv", "python", "install", "3.12", "--no-bin",
                        "--install-dir", installs], check=True)
        python = next(installs.glob("cpython-3.12.*/bin/python3.12"))
        (python.parents[1] / "lib/python3.12/EXTERNALLY-MANAGED").unlink(missing_ok=True)
        return python
    source = Path(found.stdout.strip()).resolve().parents[1]
    prefix = stage / "python"
    python = prefix / "bin/python3.12"
    python.parent.mkdir(parents=True)
    shutil.copy2(source / "BUILD", prefix / "BUILD")
    shutil.copy2(source / "bin/python3.12", python)
    for folder in ("include", "lib", "share"):
        shutil.copytree(source / folder, prefix / folder, symlinks=True,
                        ignore=shutil.ignore_patterns("site-packages", "__pycache__", "EXTERNALLY-MANAGED"))
    (prefix / "lib/python3.12/site-packages").mkdir()
    return python


def runtime(resources, stage):
    python = prepare_interpreter(stage)
    prefix = python.parents[1]
    subprocess.run(["uv", "pip", "install", "--python", python, "--no-cache",
                    "pip", "certifi", "requests[socks]", "socksio",
                    "numpy", "sounddevice", "copykitten", "pyobjc-framework-Cocoa",
                    "pyobjc-framework-AVFoundation", "sherpa-onnx"], check=True)
    archive = resources / "python.tar.gz"
    with tarfile.open(archive, "w:gz", compresslevel=1) as tar:
        tar.add(prefix, arcname=".")
    with archive.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    (resources / "runtime-id").write_text(digest)


def icon(resources, stage):
    icons = stage / "Dictate.iconset"
    icons.mkdir()
    source = ROOT / "platforms/windows/microphone.ico"
    for size in (16, 32, 128, 256, 512):
        for scale in (1, 2):
            suffix = "@2x" if scale == 2 else ""
            output = icons / f"icon_{size}x{size}{suffix}.png"
            pixels = str(size * scale)
            subprocess.run(["sips", "-s", "format", "png", "-z", pixels, pixels,
                            source, "--out", output], check=True, stdout=subprocess.DEVNULL)
    subprocess.run(["iconutil", "-c", "icns", icons,
                    "-o", resources / "Dictate.icns"], check=True)


def build_app(binary, dist):
    dist.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dist) as directory:
        stage = Path(directory)
        app = stage / "Dictate.app"
        contents = app / "Contents"
        resources = contents / "Resources"
        resources.mkdir(parents=True)
        (contents / "MacOS").mkdir()
        shutil.copy2(binary, contents / "MacOS/Dictate")
        info = dict(
            CFBundleExecutable="Dictate", CFBundleName="Dictate",
            CFBundleIdentifier="io.github.craft4ik.dictate", CFBundlePackageType="APPL",
            CFBundleVersion=os.getenv("DICTATE_BUILD", "1"), CFBundleShortVersionString="0.1.0",
            CFBundleIconFile="Dictate.icns", LSMinimumSystemVersion="13.0",
            NSHighResolutionCapable=True, LSUIElement=True,
            NSMicrophoneUsageDescription="Dictate records speech for local transcription.",
        )
        (contents / "Info.plist").write_bytes(plistlib.dumps(info))
        for name in ("platforms/macos/worker.py", "wav_utils.py", "hallucinations.txt", "LICENSE",
                     "LICENSE-APACHE-2.0.txt", "THIRD-PARTY-NOTICES.txt", "ui/fonts/Manrope-OFL.txt"):
            shutil.copy2(ROOT / name, resources)
        (resources / "dictation").mkdir()
        for module in (ROOT / "dictation").glob("*.py"):
            shutil.copy2(module, resources / "dictation")
        icon(resources, stage)
        # Keep interpreter links and package installation on the Mac's
        # temporary filesystem, even if the checkout is on a shared volume.
        with tempfile.TemporaryDirectory(prefix="dictate-python-") as scratch:
            runtime(resources, Path(scratch))
        identity = os.getenv("DICTATE_SIGN_IDENTITY") or "-"
        library = resources / "dictation/libdictate_asr.dylib"
        shutil.copy2(ROOT / "dictation" / library.name, library)
        subprocess.run(["codesign", "--force", "--sign", identity, library], check=True)
        subprocess.run(["codesign", "--force", "--sign", identity, app], check=True)
        subprocess.run(["codesign", "--verify", "--strict", app], check=True)
        archive = stage / "Dictate-macos.zip"
        subprocess.run(["ditto", "-c", "-k", "--keepParent", app, archive], check=True)
        unpacked = stage / "unpacked"
        subprocess.run(["ditto", "-x", "-k", archive, unpacked], check=True)
        replacement = unpacked / app.name
        subprocess.run(["codesign", "--verify", "--strict", replacement], check=True)

        subprocess.run([replacement / "Contents/MacOS/Dictate", "--check-paste-events"], check=True)

        # Keep the previous app until both the archive and extracted copy pass.
        target = dist / app.name
        previous = stage / "previous.app"
        if target.exists():
            target.rename(previous)
        try:
            replacement.rename(target)
            archive.replace(dist / archive.name)
        except OSError:
            if target.exists():
                target.rename(replacement)
            if previous.exists():
                previous.rename(target)
            raise
        return target
