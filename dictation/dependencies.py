import importlib.util
import subprocess
import sys

from .i18n import t


def ensure_deps(deps, label, extra_args=()):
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
    print(t("deps_installing", label=label, names=" ".join(missing)))
    print(t("deps_wait"), flush=True)
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        *extra_args, *missing,
    ])
