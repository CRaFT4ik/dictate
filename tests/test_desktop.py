"""Regression tests that need neither a GPU nor a microphone."""

import subprocess
import sys
import tarfile
from types import SimpleNamespace

import numpy as np
import pytest

import build
from dictation import engine
from dictation.filtering import HallucinationFilter
from dictation.settings import HALLUC_FILE
from server import create_app
from wav_utils import encode_wav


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
    monkeypatch.setattr(engine, "_load_whisper", loader)
    model = engine.load_model("whisper", "test")
    assert attempted == ["cuda", "cpu"]
    assert model.device == "cpu"
    assert not engine._gpu_for("sherpa", True)
    assert not engine._gpu_for("gigaam", None)
    assert engine._gpu_for("gigaam", True)


def test_android_contract():
    model = SimpleNamespace(backend="sherpa", recognize=lambda audio: "Спасибо за просмотр! Реальный текст.")
    client = create_app(model, "test", HallucinationFilter(HALLUC_FILE)).test_client()
    assert client.get("/health").json == {"ready": True, "backend": "sherpa", "model": "test"}
    assert client.post("/transcribe", data=b"bad").status_code == 400
    wav = encode_wav(np.zeros(8000, dtype=np.float32))
    assert client.post("/transcribe", data=wav).json == {
        "text": "Реальный текст.", "words": 2, "duration_sec": 0.5,
    }
