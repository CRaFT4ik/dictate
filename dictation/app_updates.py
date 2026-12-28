"""GitHub release checks for packaged clients. All transfers run off the audio loop."""

import hashlib
import json
import os
from pathlib import Path
import queue
import re
import shutil
import sys
import tempfile
import threading
import time
import webbrowser

from . import app_install, network
from .settings import DICTATE_HOME, ROOT

RELEASES = "https://github.com/CRaFT4ik/dictate/releases"
ASSET = {"win32": "Dictate-windows.zip", "darwin": "Dictate-macos.zip"}.get(sys.platform, "Dictate-linux.tar.gz")


def parse_release(raw, current):
    data = json.loads(raw)
    build, tag = data["build"], data["tag"]
    if type(build) is not int or build < 1 or not re.fullmatch(r"dictate-build-[0-9]+", tag):
        raise ValueError("Invalid release")
    if build <= current:
        return None
    item = data["files"][ASSET]
    size, digest = item["size"], item["sha256"]
    if (type(size) is not int or not 0 < size <= 256 * 1024**2
            or not re.fullmatch("[a-f0-9]{64}", digest)):
        raise ValueError("Invalid asset")
    return build, f"{RELEASES}/download/{tag}/{ASSET}", size, digest


def verified_copy(source, out, release, progress):
    _, _, size, expected = release
    digest = hashlib.sha256()
    total = 0
    last = -1
    while chunk := source.read(128 * 1024):
        total += len(chunk)
        if total > size:
            raise ValueError("Unexpected release size")
        digest.update(chunk)
        out.write(chunk)
        percent = total * 100 // size
        if percent != last:
            progress(percent)
            last = percent
    if total != size or digest.hexdigest() != expected:
        raise ValueError("Corrupt release")


class AppUpdates:
    def __init__(self):
        self.build = int(os.getenv("DICTATE_BUILD") or 0)
        self.target = app_install.destination(ROOT) if self.build else None
        self.dismissed = DICTATE_HOME / "dismissed-build"
        self.error = DICTATE_HOME / "update-failed"
        self.release = None
        self.next_check = 0
        self.events = queue.SimpleQueue()
        self.status = "idle"
        self.percent = 0
        self.helper = None
        self.hidden = False
        if self.target and self.error.exists():
            self.status = "failed"
            self.next_check = time.monotonic() + 43200
            self.error.unlink(missing_ok=True)

    def info(self):
        if not self.target:
            return None
        return dict(build=self.build, status=self.status, percent=self.percent, hidden=self.hidden,
                    next=self.release[0] if self.release else None)

    def action(self, action, proxy):
        if not self.target or self.helper:
            return
        if action == "dismiss" and self.release:
            self.hidden = True
            try:
                self.dismissed.write_text(str(self.release[0]))
            except OSError:
                pass  # The dismissal still applies to this session.
            return
        if action == "website":
            webbrowser.open(RELEASES + "/latest")
            return
        if self.status in ("checking", "downloading", "preparing"):
            return
        if action == "check":
            self.status = "checking"
            self.next_check = time.monotonic() + 43200
        elif action == "download" and self.release:
            self.status, self.percent = "downloading", 0
        elif action == "install" and self.status == "ready":
            self.status = "preparing"
        else:
            return
        threading.Thread(target=self._run, args=(action, proxy, self.release), daemon=True).start()

    def _run(self, action, proxy, release):
        try:
            if action == "check":
                with network.model_network(proxy), network.open_url(RELEASES + "/latest/download/updates.json", 15) as src:
                    result = parse_release(src.read(16385), self.build)
                self.events.put(("available" if result else "current", result))
                return
            cache = DICTATE_HOME / "updates"
            cache.mkdir(parents=True, exist_ok=True)
            package = cache / ASSET
            if action == "download":
                with tempfile.TemporaryDirectory(dir=cache) as tmp:
                    part = Path(tmp) / ASSET
                    with network.model_network(proxy), network.open_url(release[1], 40) as src, part.open("xb") as out:
                        verified_copy(src, out, release, lambda p: self.events.put(("progress", p)))
                    part.replace(package)
                self.events.put(("ready", None))
                return
            # Install from a private snapshot, even if another instance updates its cache.
            with tempfile.TemporaryDirectory(dir=cache) as tmp:
                snapshot = Path(tmp) / ASSET
                with package.open("rb") as src, snapshot.open("xb") as out:
                    verified_copy(src, out, release, lambda _: None)
                staged = app_install.stage(snapshot, self.target)
            try:
                package.unlink(missing_ok=True)
            except OSError:
                pass
            self.events.put(("staged", staged))
        except Exception:
            self.events.put(("failed", None))

    def poll(self, proxy, busy, emit):
        if not self.target or self.helper:
            return
        changed = False
        if not busy and time.monotonic() >= self.next_check and self.status in ("idle", "current", "failed", "available"):
            self.action("check", proxy)
            changed = True
        while not self.events.empty():
            status, data = self.events.get_nowait()
            changed = True
            if status == "progress":
                self.percent = data
                continue
            if status == "staged":
                try:
                    if busy:
                        raise RuntimeError("Dictation active")
                    self.helper = app_install.handoff(data, self.target, self.error)
                    emit("quitForUpdate")
                    return
                except (OSError, RuntimeError):
                    status = "failed"
                finally:
                    if not self.helper:
                        shutil.rmtree(data, ignore_errors=True)
            if status in ("available", "current"):
                self.release = data
                try:
                    self.hidden = bool(data and self.dismissed.read_text().strip() == str(data[0]))
                except (OSError, RuntimeError):
                    self.hidden = False
            self.status = status
        if changed:
            emit("appUpdate", update=self.info())
