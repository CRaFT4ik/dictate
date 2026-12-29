"""Private, bounded diagnostics for the packaged macOS worker."""

import logging
from logging.handlers import RotatingFileHandler
import os
from pathlib import Path
import platform
import re
import sys
import traceback

log = logging.getLogger("dictate.worker")
log.propagate = False
log.addHandler(logging.NullHandler())


class _PrivateLog(RotatingFileHandler):
    def _open(self):
        return open(self.baseFilename, self.mode, encoding="utf-8",
                    opener=lambda path, flags: os.open(path, flags | os.O_NOFOLLOW, 0o600))


def start():
    try:
        folder = Path.home() / "Library/Logs/Dictate"
        folder.mkdir(parents=True, mode=0o700, exist_ok=True)
        handler = _PrivateLog(folder / "Dictate.log", maxBytes=512 * 1024, backupCount=1)
    except OSError:
        return  # Diagnostics must not prevent startup.
    handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(message)s"))
    log.addHandler(handler)
    log.setLevel(logging.INFO)
    log.info("Worker started macOS=%s arch=%s Python=%s",
             platform.mac_ver()[0], platform.machine(), sys.version.split()[0])


def failure(stage, exc):
    # Messages, source lines and locals can contain dictated text or credentials.
    frames = " > ".join(f"{Path(frame.f_code.co_filename).name}:{line}:{frame.f_code.co_name}"
                        for frame, line in traceback.walk_tb(exc.__traceback__))
    log.error("%s failed: %s errno=%s %s", stage, type(exc).__name__, getattr(exc, "errno", None), frames)


# Extract diagnostic fields instead of copying pip output, which can include
# private index URLs, signed query strings, local paths and proxy credentials.
_NETWORK = re.compile(
    r"ReadTimeoutError|ConnectTimeoutError|TimeoutError|ProxyError|SSLError|NetworkConnectionError|"
    r"ConnectionResetError|ConnectionRefusedError|NewConnectionError|ProtocolError|"
    r"NameResolutionError|IncompleteRead|incomplete-download|certificate_verify_failed|"
    r"nodename nor servname provided|name or service not known|temporary failure in name resolution|"
    r"connection (?:reset|refused|aborted)|network is unreachable|operation timed out|"
    r"read timed out|broken pipe|remote end closed connection|no matching distribution|"
    r"Errno -?\d+|(?:HTTP(?: error)?|status code) [45]\d\d|"
    r"(?:files\.pythonhosted\.org|pypi\.org)|(?:\d+(?:\.\d+)? [kMGT]?B/\d+(?:\.\d+)? [kMGT]?B)",
    re.I,
)


def pip_event(line):
    package = re.match(r"\s*(Collecting|Downloading|Using cached)\s+([\w.-]+)(?=\s|[<>=\[]|$)", line)
    if package:
        log.info("pip %s %s", package[1], package[2][:160])
    elif fields := list(dict.fromkeys(_NETWORK.findall(line))):
        log.warning("pip %s", " ".join(fields)[:300])
