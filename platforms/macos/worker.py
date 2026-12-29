"""Entry point for the private interpreter in Dictate.app."""

import json
import os
from pathlib import Path
import sys
import threading

import certifi

sys.path.insert(0, str(Path(__file__).resolve().parent))
os.environ.setdefault("SSL_CERT_FILE", certifi.where())
# The app owns this interpreter. A global pip "user" or "target" setting
# would put packages outside the worker's isolated import path.
os.environ["PIP_CONFIG_FILE"] = os.devnull
os.environ["PIP_USER"] = "0"
for key in ("PIP_TARGET", "PIP_PREFIX", "PIP_REQUIRE_VIRTUALENV"):
    os.environ.pop(key, None)

from dictation import diagnostics, studio
from dictation.macos_runtime import cleanup_runtimes


def microphone_allowed():
    import AVFoundation as av

    device = av.AVCaptureDevice
    if device.authorizationStatusForMediaType_(av.AVMediaTypeAudio) == av.AVAuthorizationStatusNotDetermined:
        answered = threading.Event()
        device.requestAccessForMediaType_completionHandler_(
            av.AVMediaTypeAudio, lambda granted: answered.set()
        )
        answered.wait()
    return device.authorizationStatusForMediaType_(av.AVMediaTypeAudio) == av.AVAuthorizationStatusAuthorized


if __name__ == "__main__":
    if "--smoke-test" in sys.argv:
        import AVFoundation
        import copykitten
        import numpy
        import pip
        import sherpa_onnx
        import sounddevice
        from dictation import engine, macos_input

        assert studio.HALLUC_FILE.is_file()
        assert macos_input.polling_shortcut([{"type": "keyboard", "key": "alt"}])
        cleanup_runtimes()
    else:
        diagnostics.start()
        try:
            allowed = microphone_allowed()
        except Exception as exc:
            diagnostics.failure("Microphone", exc)
            studio.emit("fatal", message=str(exc))
            raise
        if not allowed:
            studio.emit("fatal", message="micPermission")
            for line in sys.stdin:
                if json.loads(line).get("action") == "refreshAccess" and microphone_allowed():
                    break
            else:
                sys.exit(0)
        threading.Thread(target=cleanup_runtimes, daemon=True).start()
        studio.run()
