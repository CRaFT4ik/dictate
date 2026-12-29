"""Exercise the private interpreter and logging in an isolated Mac profile."""

import logging
import os
from types import SimpleNamespace
from unittest.mock import Mock

import pytest

pytest.importorskip("fcntl")
from dictation import dependencies, diagnostics, macos_runtime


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


def test_download_log_privacy_and_rotation(tmp_path, monkeypatch):
    monkeypatch.setenv("HOME", str(tmp_path))
    monkeypatch.setattr(diagnostics, "log", logging.Logger("worker-test"))
    diagnostics.start()
    try:
        retry = ("WARNING: Remote end closed connection without response "
                 "https://alice:secret@files.pythonhosted.org/file?token=private")
        final = "ERROR: No matching distribution found for torch"
        assert dependencies._pip_error(retry + "\n" + final, "PyTorch", 1) == "pipNetwork"
        diagnostics.pip_event(retry)
        diagnostics.pip_event(final)
        try:
            raise OSError("private transcript")
        except OSError as exc:
            diagnostics.failure("Model load", exc)
        path = tmp_path / "Library/Logs/Dictate/Dictate.log"
        text = path.read_text()
        assert "Remote end closed connection" in text and "files.pythonhosted.org" in text
        assert "No matching distribution" in text and "OSError" in text
        assert not any(word in text for word in ("alice", "secret", "private", "transcript"))
        assert path.stat().st_mode & 0o077 == 0
        handler = diagnostics.log.handlers[0]
        handler.maxBytes = 100
        for _ in range(5):
            diagnostics.pip_event(retry)
        assert sorted(p.name for p in path.parent.iterdir()) == ["Dictate.log", "Dictate.log.1"]
    finally:
        for handler in diagnostics.log.handlers:
            handler.close()
