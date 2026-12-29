"""Connect to the local HTTP service, starting it on demand."""

import os
import subprocess
import sys
import time

from .dependencies import ensure_deps
from .settings import ROOT
from .i18n import t


def connect(backend, model_name, speech=None, preferences=()):
    ensure_deps([("requests", "requests")], "client")
    import requests
    from wav_utils import encode_wav

    url = "http://127.0.0.1:" + os.getenv("DICTATE_PORT", "7531")
    process = None
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        try:
            response = requests.get(url + "/health", timeout=1)
            response.raise_for_status()
            health = response.json()
            if health.get("ready"):
                if (health.get("backend"), health.get("model")) != (backend, model_name):
                    raise RuntimeError("The running server uses a different model. Restart server.py.")
                if speech and "language" in health and health["language"] != speech:
                    raise RuntimeError(t("server_language", actual=health["language"], wanted=speech))
                if backend == "tinyasr" and speech == "auto":
                    from .catalog import tiny_plan
                    wanted = list(tiny_plan(model_name, preferences))
                    if health.get("languages") != wanted:
                        raise RuntimeError(t("server_language", actual=", ".join(health.get("languages", [])),
                                             wanted=", ".join(wanted)))
                break
        except requests.ConnectionError:
            if process is None:
                command = [sys.executable, str(ROOT / "server.py")]
                if "--gpu" in sys.argv:
                    command.append("--gpu")
                process = subprocess.Popen(command)
        except requests.Timeout:
            pass
        if process is not None and process.poll() is not None:
            raise RuntimeError(f"server.py exited with code {process.returncode}")
        time.sleep(1)
    else:
        raise TimeoutError("Server was not ready after 120 seconds")

    def recognize(audio, prev_text=""):
        try:
            response = requests.post(url + "/transcribe", data=encode_wav(audio), timeout=60)
            response.raise_for_status()
            return response.json()["text"]
        except requests.RequestException as exc:
            print(f"Transcription failed: {exc}", file=sys.stderr)
            return ""

    return recognize
