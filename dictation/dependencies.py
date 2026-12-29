import importlib.util
import re
import subprocess
import sys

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
    result = subprocess.run([
        sys.executable, "-I", "-m", "pip", "install", "--no-input",
        "--disable-pip-version-check", "--no-warn-script-location",
        "--timeout", "90", "--progress-bar", "off", *extra_args, *missing,
    ], stdin=subprocess.DEVNULL, capture_output=True, text=True, errors="replace")
    if result.returncode:
        raise RuntimeError(_pip_error(result.stderr, label, result.returncode))


def _pip_error(stderr, label, code):
    # pip's final "no matching distribution" often follows a network error.
    # Don't put proxy credentials or the full interpreter command in the UI.
    for key, hints in (
        ("pipDisk", ("no space left", "disk quota exceeded")),
        ("pipProxy", ("proxyerror", "socks", "proxy authentication")),
        ("pipCert", ("certificate_verify_failed", "certificate verify failed")),
        ("pipNetwork", ("timed out", "timeout", "connectionerror", "failed to establish", "connection reset")),
        ("pipPermission", ("permission denied", "operation not permitted")),
    ):
        if any(hint in stderr.lower() for hint in hints):
            return key
    errors = [line.removeprefix("ERROR: ").strip() for line in stderr.splitlines() if line.startswith("ERROR:")]
    detail = re.sub(r"\S+://\S+", "[URL]", errors[0]) if errors else f"pip ({code})"
    return f"{label} · {detail[:240]}"
