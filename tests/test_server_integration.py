# Copyright (c) 2026 Eldar Timraleev

"""Exercise the real local HTTP service with a cached Whisper model."""

import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import time

import numpy as np
import pytest
import requests

import wav_utils


@pytest.fixture(scope="module")
def running_server(tmp_path_factory):
    cache = Path(os.getenv("HF_HOME", Path.home() / ".cache/huggingface")) / "hub"
    if not any(cache.glob("models--*--faster-whisper-large-v3-turbo/snapshots/*/model.bin")):
        pytest.skip("Whisper large-v3-turbo is not cached")
    home = tmp_path_factory.mktemp("server")
    config = {"backend": "whisper", "model_name": "large-v3-turbo"}
    (home / "voice_key.json").write_text(json.dumps(config), encoding="utf-8")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    url = f"http://127.0.0.1:{port}"
    env = dict(os.environ, DICTATE_HOME=str(home), DICTATE_PORT=str(port),
               DICTATE_HOST="127.0.0.1", DICTATE_LANG="en", HF_HUB_OFFLINE="1", DICTATE_FORCE_CPU="1")
    server = Path(__file__).resolve().parents[1] / "server.py"
    proc = subprocess.Popen([sys.executable, str(server)], env=env)
    try:
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline:
            if proc.poll() is not None:
                pytest.fail(f"server.py exited with code {proc.returncode}")
            try:
                health = requests.get(url + "/health", timeout=2).json()
                assert health == {"ready": True, "backend": "whisper", "model": "large-v3-turbo", "language": "en"}
                break
            except requests.ConnectionError:
                time.sleep(0.5)
        else:
            pytest.fail("Server startup timed out")
        yield url
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()


def test_transcribe_silence(running_server):
    """POST 1 second of silence, assert response shape and duration_sec ≈ 1.0."""
    silence = np.zeros(16000, dtype=np.float32)
    wav_bytes = wav_utils.encode_wav(silence, sample_rate=16000)

    r = requests.post(
        f"{running_server}/transcribe",
        data=wav_bytes,
        headers={"Content-Type": "application/octet-stream"},
        timeout=60,
    )

    assert r.status_code == 200, f"Expected 200, got {r.status_code}: {r.text}"

    body = r.json()
    assert set(body.keys()) == {"text", "words", "duration_sec"}, (
        f"Unexpected response keys: {set(body.keys())}"
    )

    duration_sec = body["duration_sec"]
    assert 0.99 < duration_sec < 1.01, (
        f"duration_sec {duration_sec!r} is outside expected range (0.99, 1.01)"
    )
