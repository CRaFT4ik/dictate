"""Use small local archives. Never replace a live installation."""

import hashlib
import io
import json
from pathlib import Path
import sys
import tarfile
import zipfile

import pytest

from dictation import app_install, app_updates


def feed(payload, build=22):
    asset = {"sha256": hashlib.sha256(payload).hexdigest(), "size": len(payload)}
    return json.dumps({"tag": "dictate-build-100", "build": build, "files": {app_updates.ASSET: asset}})


def test_offer_only_newer_builds_from_the_canonical_asset():
    raw = feed(b"release")
    assert app_updates.parse_release(raw, 22) is None
    assert app_updates.parse_release(raw, 23) is None
    build, url, *_ = app_updates.parse_release(raw, 21)
    assert build == 22
    assert url == f"{app_updates.RELEASES}/download/dictate-build-100/{app_updates.ASSET}"
    with pytest.raises(ValueError):
        app_updates.parse_release(raw.replace("dictate-build-100", "../other"), 21)


@pytest.mark.parametrize("actual", [b"cut", b"release!", b"Release"])
def test_mismatched_download_never_accepted(actual):
    release = app_updates.parse_release(feed(b"release"), 21)
    with pytest.raises(ValueError):
        app_updates.verified_copy(io.BytesIO(actual), io.BytesIO(), release, lambda _: None)


def linux_archive(tmp_path, extra=None):
    archive = tmp_path / "build.tar.gz"
    with tarfile.open(archive, "w:gz") as out:
        for name in ["dictate-ui", "Start-Dictate.sh", "dictate.sh", "dictation/test.py", *([extra] if extra else [])]:
            item = tarfile.TarInfo("Dictate/" + name)
            item.size, item.mode = 3, 0o755
            out.addfile(item, io.BytesIO(b"new"))
    return archive


def test_replace_only_distributed_files_and_rollback_on_launch_error(tmp_path, monkeypatch):
    monkeypatch.setattr(sys, "platform", "linux")
    app = tmp_path / "Dictate"
    app.mkdir()
    (app / "dictate-ui").write_bytes(b"old")
    (app / "history.json").write_bytes(b"history")
    directory = app_install.stage(linux_archive(tmp_path), app)

    def fail(_):
        assert (app / "dictate-ui").read_bytes() == b"new"
        raise OSError("launch failed")

    with pytest.raises(OSError):
        app_install.replace(directory, app, fail)
    assert (app / "dictate-ui").read_bytes() == b"old"
    assert not (app / "dictate.sh").exists()
    assert (app / "history.json").read_bytes() == b"history"


def test_reject_unsafe_archive_before_replacement(tmp_path, monkeypatch):
    monkeypatch.setattr(sys, "platform", "linux")
    with pytest.raises(ValueError):
        app_install.stage(linux_archive(tmp_path, "../../escaped"), tmp_path / "Dictate")
    assert not (tmp_path / "escaped").exists()


def test_windows_update_keeps_original_exe_name_and_neighbours(tmp_path, monkeypatch):
    monkeypatch.setattr(sys, "platform", "win32")
    exe = tmp_path / "Renamed.exe"
    exe.write_bytes(b"old")
    archive = tmp_path / "Dictate-windows.zip"
    with zipfile.ZipFile(archive, "w") as file:
        file.writestr("Dictate.exe", b"new")
        file.writestr("other.exe", b"ignored")
    directory = app_install.stage(archive, exe)
    launched = []
    app_install.replace(directory, exe, launched.append)
    assert launched == [exe] and exe.read_bytes() == b"new"
    assert not (tmp_path / "other.exe").exists()
