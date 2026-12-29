"""Regression tests that need neither a GPU nor a microphone."""

import hashlib
import subprocess
import sys
import tarfile
from types import SimpleNamespace

import numpy as np
import pytest

import build
from dictation import engine, model_cache, model_updates
from dictation.filtering import HallucinationFilter
from dictation.settings import HALLUC_FILE
from server import create_app
from wav_utils import encode_wav


def test_sherpa_update_only_replaces_changed_files(tmp_path, monkeypatch):
    monkeypatch.delenv("HF_HUB_OFFLINE", raising=False)
    monkeypatch.setattr(model_cache, "model_dirs", lambda: [tmp_path])
    root = tmp_path / "gigaam-v3-sherpa"
    root.mkdir()
    digest = hashlib.sha256(b"old").hexdigest()
    monkeypatch.setattr(engine, "SHERPA_FILES", {"weights": (3, digest), "tokens": (3, digest)})
    for name in engine.SHERPA_FILES:
        (root / name).write_bytes(b"old")
    (root / ".verified").write_text(engine._sherpa_expected_stamp())
    assets = [{"name": n, "size": 3, "digest": "sha256:" + digest} for n in engine.SHERPA_FILES]
    monkeypatch.setattr(model_updates, "_metadata", lambda url: {"assets": assets})
    assert model_updates.check("sherpa", "test") is None
    assets[1]["digest"] = "sha256:" + hashlib.sha256(b"new").hexdigest()
    plan = model_updates.check("sherpa", "test")
    assert engine.installed_sherpa() == root
    monkeypatch.setattr(engine, "SHERPA_BASE_URL", tmp_path.as_uri())
    (tmp_path / "tokens").write_bytes(b"bad")
    with pytest.raises(RuntimeError, match="checksum"):
        model_updates.install(plan)
    assert engine.installed_sherpa() == root
    (tmp_path / "tokens").write_bytes(b"new")
    model_updates.install(plan)
    updated = engine.installed_sherpa()
    assert (updated / "tokens").read_bytes() == b"new"
    assert (updated / "weights").read_bytes() == b"old"
    assert model_updates.check("sherpa", "test") is None


@pytest.mark.parametrize("target, launcher", [
    ("linux", "Start-Dictate.sh"),
    ("macos", "Dictate.command"),
])
def test_unix_package(tmp_path, monkeypatch, target, launcher):
    monkeypatch.setattr(build, "DIST", tmp_path)
    with tarfile.open(build.build_unix(target)) as archive:
        names = archive.getnames()
        for filename in (launcher, "dictate.sh"):
            entry = archive.getmember("Dictate/" + filename)
            assert entry.mode & 0o111
            assert b"\r" not in archive.extractfile(entry).read()
        assert len(names) == len(set(names))
        assert "Dictate/platforms/windows/microphone.ico" in names
        assert "Dictate/ui/src/main.rs" in names
        assert "Dictate/ui/fonts/Manrope-OFL.txt" in names
        assert "Dictate/voice_key.json" not in names
        assert "Dictate/dictation/engine.py" in names
        assert "Dictate/hallucinations.txt" in names
        for member in archive:
            if member.name.endswith(".py"):
                compile(archive.extractfile(member).read(), member.name, "exec")


def test_isolated_entrypoint(tmp_path):
    result = subprocess.run(
        [sys.executable, "-I", build.ROOT / "dictate.py", "--help"],
        cwd=tmp_path, check=True, text=True, capture_output=True,
    )
    assert "--rebind" in result.stdout


def test_gpu_fallback(monkeypatch):
    attempted = []

    def loader(name, device):
        attempted.append(device)
        if device == "cuda":
            raise RuntimeError("unavailable")
        return object()

    monkeypatch.setattr(engine, "ensure_deps", lambda *args: None)
    monkeypatch.setattr(engine, "has_nvidia_gpu", lambda: True)
    monkeypatch.setattr(engine, "_enable_nvidia_dlls", lambda: None)
    monkeypatch.setattr(engine.model_cache, "whisper", lambda name, status: name)
    monkeypatch.setattr(engine, "_load_whisper", loader)
    model = engine.load_model("whisper", "test")
    assert attempted == ["cuda", "cpu"]
    assert model.device == "cpu"
    assert not engine._gpu_for("sherpa", True)
    assert not engine._gpu_for("gigaam", None)
    assert engine._gpu_for("gigaam", True)


def test_remote_client_checks_language_within_a_single_tinyasr_pack(monkeypatch):
    import requests
    from dictation import remote

    server = create_app(SimpleNamespace(backend="tinyasr", speech="ru"), "en-ru-uk", None)
    health = server.test_client().get("/health").json
    assert health["language"] == "ru"
    response = SimpleNamespace(raise_for_status=lambda: None, json=lambda: health)
    monkeypatch.setattr(remote, "ensure_deps", lambda *_: None)
    monkeypatch.setattr(requests, "get", lambda *args, **kwargs: response)
    assert callable(remote.connect("tinyasr", "en-ru-uk", "ru"))
    with pytest.raises(RuntimeError, match="server.py"):
        remote.connect("tinyasr", "en-ru-uk", "en")


def test_android_contract():
    model = SimpleNamespace(backend="sherpa", recognize=lambda audio: "Спасибо за просмотр! Реальный текст.")
    client = create_app(model, "test", HallucinationFilter(HALLUC_FILE)).test_client()
    assert client.get("/health").json == {"ready": True, "backend": "sherpa", "model": "test"}
    assert client.post("/transcribe", data=b"bad").status_code == 400
    wav = encode_wav(np.zeros(8000, dtype=np.float32))
    assert client.post("/transcribe", data=wav).json == {
        "text": "Реальный текст.", "words": 2, "duration_sec": 0.5,
    }
