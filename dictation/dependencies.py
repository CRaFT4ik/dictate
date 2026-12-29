from collections import deque
import importlib.util
import re
import subprocess
import sys

from . import diagnostics
from .i18n import t


def ensure_deps(deps, label, extra_args=(), *, together=False):
    """Install missing packages from `deps` (list of (import_name, pip_name))."""
    missing = []
    for imp_name, pip_name in deps:
        try:
            if importlib.util.find_spec(imp_name) is None:
                missing.append(pip_name)
        except (ImportError, ValueError, ModuleNotFoundError):
            missing.append(pip_name)
    if not missing:
        return
    if together:
        missing = [package for _, package in deps]
    print(t("deps_installing", label=label, names=" ".join(missing)))
    print(t("deps_wait"), flush=True)
    if sys.platform != "darwin" or not sys.flags.isolated:
        subprocess.check_call([
            sys.executable, "-m", "pip", "install",
            "--disable-pip-version-check", "--no-warn-script-location",
            *extra_args, *missing,
        ])
        return
    diagnostics.log.info("Installing %s packages=%s", label, ", ".join(missing))
    output = deque(maxlen=150)
    with subprocess.Popen([
        sys.executable, "-I", "-m", "pip", "install", "--no-input",
        "--disable-pip-version-check", "--no-warn-script-location",
        "--timeout", "90", "--progress-bar", "off", *extra_args, *missing,
    ], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        text=True, errors="replace") as process:
        for line in process.stdout:
            diagnostics.pip_event(line)
            if not line.startswith(("Collecting ", "Requirement already satisfied:", "  Downloading ", "  Using cached ")):
                output.append(line)
    if process.returncode:
        reason = _pip_error("".join(output), label, process.returncode)
        diagnostics.log.error("pip exit=%d cause=%s", process.returncode,
                              reason if reason.startswith("pip") else "installation failed")
        raise RuntimeError(reason)
    diagnostics.log.info("Installed %s", label)


def _pip_error(stderr, label, code):
    # pip's final "no matching distribution" often follows a network error.
    # Don't put proxy credentials or the full interpreter command in the UI.
    for key, hints in (
        ("pipDisk", ("no space left", "disk quota exceeded")),
        ("pipProxy", ("proxyerror", "socks5", "sockshttp", "socks support", "proxy authentication")),
        ("pipCert", ("certificate_verify_failed", "certificate verify failed")),
        ("pipDNS", ("nameresolutionerror", "nodename nor servname", "name or service not known",
                    "temporary failure in name resolution")),
        ("pipTimeout", ("timed out", "timeout")),
        ("pipNetwork", ("incomplete-download", "incompleteread", "connectionerror", "failed to establish",
                        "connection reset", "remote end closed connection", "connection aborted",
                        "connection refused", "network is unreachable", "broken pipe")),
        ("pipPermission", ("permission denied", "operation not permitted")),
    ):
        if any(hint in stderr.lower() for hint in hints):
            return key
    errors = [line.removeprefix("ERROR: ").strip() for line in stderr.splitlines() if line.startswith("ERROR:")]
    detail = re.sub(r"\S+://\S+", "[URL]", errors[0]) if errors else f"pip ({code})"
    return f"{label} · {detail[:240]}"
