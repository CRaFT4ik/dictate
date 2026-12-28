"""Stage a verified desktop build and replace it only after the worker exits."""

import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
import zipfile


def destination(root):
    if sys.platform == "win32":
        launcher = os.environ.get("DICTATE_LAUNCHER")
        return Path(launcher).resolve() if launcher else None
    if sys.platform == "darwin":
        app = root.parents[1]
        return app if app.suffix == ".app" and root == app / "Contents/Resources" else None
    if sys.platform.startswith("linux") and (root / "Start-Dictate.sh").is_file() and (root / "dictate-ui").is_file():
        return root
    return None


def stage(archive, target):
    """Use a sibling directory so renames stay on the same filesystem."""
    directory = Path(tempfile.mkdtemp(prefix=".dictate-update-", dir=target.parent))
    try:
        if sys.platform == "win32":
            with zipfile.ZipFile(archive) as source, source.open("Dictate.exe") as exe:
                with (directory / "Dictate.exe").open("xb") as out:
                    shutil.copyfileobj(exe, out)
        elif sys.platform == "darwin":
            subprocess.run(["/usr/bin/ditto", "-x", "-k", archive, directory], check=True)
            app = directory / "Dictate.app"
            if app.is_symlink() or not (app / "Contents/MacOS/Dictate").is_file():
                raise ValueError("Invalid bundle")
            subprocess.run(["/usr/bin/codesign", "--verify", "--strict", app], check=True)
        else:
            with tarfile.open(archive, "r:gz") as source:
                total = 0
                for item in source:
                    path = Path(item.name)
                    if (not item.isfile() or not path.parts or path.parts[0] != "Dictate"
                            or any(p.startswith(".") for p in path.parts)):
                        raise ValueError("Unsafe release entry")
                    total += item.size
                    if total > 512 * 1024**2:
                        raise ValueError("Oversized release")
                    dest = directory / path
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    with source.extractfile(item) as src, dest.open("xb") as out:
                        shutil.copyfileobj(src, out)
                    dest.chmod(0o755 if item.mode & 0o111 else 0o644)
            for name in ("Start-Dictate.sh", "dictate-ui", "dictate.sh"):
                if not os.access(directory / "Dictate" / name, os.X_OK):
                    raise ValueError("Incomplete Linux release")
        return directory
    except Exception:
        shutil.rmtree(directory, ignore_errors=True)
        raise


def replace(directory, target, launch):
    """Back up only files replaced by the package. Keep profiles and virtualenvs."""
    if sys.platform in ("win32", "darwin"):
        entries = [(directory / ("Dictate.exe" if sys.platform == "win32" else "Dictate.app"), target)]
    else:
        root = directory / "Dictate"
        entries = [(p, target / p.relative_to(root)) for p in root.rglob("*") if p.is_file()]
    backup = directory / "backup"
    backup.mkdir()
    changed = []
    try:
        for index, (source, dest) in enumerate(entries):
            if dest.is_symlink() or dest.parent.resolve() != dest.parent:
                raise ValueError("Installation contains a symlink")
            if dest.exists() and dest.is_dir() != source.is_dir():
                raise ValueError("Unexpected installation entry")
            dest.parent.mkdir(parents=True, exist_ok=True)
            previous = backup / str(index) if dest.exists() else None
            if previous:
                # The Windows bootstrapper exits after the UI process.
                for attempt in range(101):
                    try:
                        dest.rename(previous)
                        break
                    except PermissionError:
                        if sys.platform != "win32" or attempt == 100:
                            raise
                        time.sleep(.1)
            changed.append((source, dest, previous))
            source.rename(dest)
        launch(target)
    except Exception:
        for source, dest, previous in reversed(changed):
            if dest.exists():
                dest.rename(source)
            if previous:
                previous.rename(dest)
        raise


def reopen(target):
    env = os.environ.copy()
    env.pop("DICTATE_BUILD", None)
    if sys.platform == "darwin":
        subprocess.run(["/usr/bin/open", "-n", target], check=True, env=env)
    else:
        env["PYINSTALLER_RESET_ENVIRONMENT"] = "1"
        command = target if sys.platform == "win32" else target / "Start-Dictate.sh"
        subprocess.Popen([str(command)], cwd=command.parent, env=env, stdin=subprocess.DEVNULL,
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def handoff(directory, target, error_file):
    # The worker owns the write end of the pipe until the native shell stops it.
    helper = directory / "install.py"
    shutil.copyfile(__file__, helper)
    return subprocess.Popen(
        [sys.executable, "-I", str(helper), str(target), str(error_file)],
        cwd=target.parent, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
        start_new_session=os.name != "nt",
    )


if __name__ == "__main__":
    stage_dir = Path(__file__).resolve().parent
    target, error_file = map(Path, sys.argv[1:])
    if (not stage_dir.name.startswith(".dictate-update-") or stage_dir.parent != target.parent
            or Path(__file__).name != "install.py" or not target.is_absolute()):
        raise SystemExit("Invalid installation directory")
    sys.stdin.buffer.read()
    try:
        replace(stage_dir, target, reopen)
    except Exception:
        error_file.touch()
        if target.exists():
            reopen(target)
    finally:
        # Keep backups if the OS prevented restoration.
        backup = stage_dir / "backup"
        if not error_file.exists() or not backup.exists() or not any(backup.iterdir()):
            shutil.rmtree(stage_dir, ignore_errors=True)
