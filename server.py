# Copyright (c) 2026 Eldar Timraleev
"""HTTP recognition for the desktop client and Android."""

import json
import os
import sys

from dictation.dependencies import ensure_deps
from dictation.engine import load_model
from dictation.filtering import HallucinationFilter
from dictation.settings import CONFIG_FILE, FS, HALLUC_FILE


def create_app(recognizer, model_name, filters):
    from flask import Flask, jsonify, request
    from wav_utils import decode_wav

    app = Flask(__name__)

    @app.get("/health")
    def health():
        info = dict(ready=True, backend=recognizer.backend, model=model_name)
        if recognizer.backend in ("tinyasr", "multilingual", "whisper"):
            info["language"] = recognizer.speech
        if recognizer.backend == "tinyasr" and recognizer.speech == "auto":
            info["languages"] = recognizer.model.languages
        return jsonify(info)

    @app.post("/transcribe")
    def transcribe():
        try:
            audio, _ = decode_wav(request.data)
        except ValueError as exc:
            return jsonify(error=str(exc)), 400
        text, _ = filters.check(recognizer.recognize(audio))
        return jsonify(text=text, words=len(text.split()), duration_sec=len(audio) / FS)

    return app


def main():
    try:
        config = json.loads(CONFIG_FILE.read_text(encoding="utf-8"))
        backend, name = config["backend"], config["model_name"]
    except (OSError, ValueError, TypeError, KeyError) as exc:
        raise SystemExit(f"Run dictate.py or client.py to configure {CONFIG_FILE}: {exc}")
    ensure_deps([("numpy", "numpy"), ("flask", "flask")], "server")
    recognizer = load_model(backend, name, speech=config.get("speech_language"),
                            speech_languages=config.get("speech_languages", []), gpu=True if "--gpu" in sys.argv else None)
    app = create_app(recognizer, name, HallucinationFilter(HALLUC_FILE))
    app.run(host=os.getenv("DICTATE_HOST", "127.0.0.1"),
            port=int(os.getenv("DICTATE_PORT", "7531")), threaded=False)


if __name__ == "__main__":
    main()
