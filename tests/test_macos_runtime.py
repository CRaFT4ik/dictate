"""Exercise the bundle cleanup with isolated Application Support directories."""

import os
from types import SimpleNamespace
from unittest.mock import Mock

import pytest

pytest.importorskip("fcntl")
from dictation import macos_runtime


def runtime(home, name):
    path = home / ("python-" + name * 64)
    (path / "bin").mkdir(parents=True)
    (path / "bin/python3.12").touch()
    (path / "BUILD").touch()
    for package in ("copykitten", "sherpa_onnx"):
        (path / "lib/python3.12/site-packages" / package).mkdir(parents=True)
    return path


def test_cleanup_preserves_running_and_unrelated_paths(tmp_path, monkeypatch):
    home = tmp_path / "Application Support/Dictate"
    current, running, old = [runtime(home, char) for char in "abc"]
    other = runtime(tmp_path / "other", "d")
    link = home / other.name
    link.symlink_to(other, target_is_directory=True)
    config = home / "voice_key.json"
    config.touch()
    unrelated = home / ("python-" + "e" * 64)
    unrelated.mkdir()
    monkeypatch.setenv("DICTATE_HOME", str(home))
    monkeypatch.setattr(macos_runtime, "sys", SimpleNamespace(executable=current / "bin/python3.12"))
    ps = Mock(return_value=b"")
    monkeypatch.setattr(macos_runtime.subprocess, "check_output", ps)
    macos_runtime.cleanup_runtimes()
    assert old.exists()  # No trustworthy process list.
    ps.return_value = os.fsencode(f"{current}/bin/python3.12\n{running}/bin/python3.12")
    macos_runtime.cleanup_runtimes()
    assert not old.exists()
    assert all(path.exists() for path in (current, running, config, link, unrelated))
    ps.return_value = os.fsencode(f"{current}/bin/python3.12")
    macos_runtime.cleanup_runtimes()
    assert current.exists() and not running.exists()
