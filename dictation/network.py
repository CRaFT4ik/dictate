"""Network settings for model downloads, updates and their pip dependencies."""

import os
import sys
import threading
import urllib.request
from contextlib import contextmanager
from urllib.parse import urlsplit

from .dependencies import ensure_deps

_lock = threading.Lock()
_proxy = ""


def normalize_proxy(value):
    if not isinstance(value, str):
        raise ValueError("invalidProxy")
    value = value.strip()
    if not value:
        return ""
    if any(c.isspace() or c in "?#\\" for c in value):
        raise ValueError("invalidProxy")
    try:
        url = urlsplit(value if "://" in value else "socks5h://" + value)
        if (url.scheme not in ("socks5", "socks5h") or not url.hostname
                or not url.port or url.path not in ("", "/")):
            raise ValueError
    except ValueError:
        raise ValueError("invalidProxy") from None
    return "socks5h://" + url.netloc


def _reset_hub(disable_xet):
    # Hub clients cache their proxy at creation. Native Xet transfers do not
    # consistently honor SOCKS, so use HTTP downloads when a proxy is set.
    http = sys.modules.get("huggingface_hub.utils._http")
    if http and hasattr(http, "close_session"):
        http.close_session()
    constants = sys.modules.get("huggingface_hub.constants")
    if constants:
        constants.HF_HUB_DISABLE_XET = disable_xet


@contextmanager
def model_network(proxy):
    global _proxy
    # pip and Hugging Face read process-wide variables, including in child
    # processes and download threads. Serialize background checks with loads.
    with _lock:
        if not proxy:
            yield
            return
        proxy = normalize_proxy(proxy)
        ensure_deps([("requests", "requests"), ("socks", "PySocks"),
                     ("socksio", "socksio")], "SOCKS5")
        env = {key: proxy for key in ("http_proxy", "https_proxy", "HTTP_PROXY",
                                       "HTTPS_PROXY", "PIP_PROXY")}
        env.update(no_proxy="", NO_PROXY="", HF_HUB_DISABLE_XET="1")
        original = {key: os.getenv(key) for key in env}
        constants = sys.modules.get("huggingface_hub.constants")
        old_xet = getattr(constants, "HF_HUB_DISABLE_XET",
                          (original["HF_HUB_DISABLE_XET"] or "").upper() in ("1", "TRUE", "YES", "ON"))
        try:
            _proxy = proxy
            os.environ.update(env)
            _reset_hub(True)
            yield
        finally:
            _proxy = ""
            for key, value in original.items():
                if value is None:
                    os.environ.pop(key, None)
                else:
                    os.environ[key] = value
            _reset_hub(old_xet)


@contextmanager
def open_url(url, timeout):
    if not _proxy or urlsplit(url).scheme not in ("http", "https"):
        request = urllib.request.Request(url, headers={"User-Agent": "Dictate/1.0"})
        with urllib.request.urlopen(request, timeout=timeout) as response:
            yield response
        return

    import requests

    with requests.get(url, stream=True, timeout=timeout,
                      proxies={"https": _proxy, "http": _proxy}) as response:
        response.raise_for_status()
        response.raw.decode_content = True
        yield response.raw
