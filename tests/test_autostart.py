"""Login entries must point to persistent launchers, including paths with spaces."""

import plistlib
import sys
from types import SimpleNamespace
from unittest.mock import MagicMock

import pytest

from dictation import autostart


@pytest.mark.parametrize("platform", ["darwin", "linux"])
def test_login_entry(platform, tmp_path, monkeypatch):
    monkeypatch.setattr(autostart, "sys", SimpleNamespace(platform=platform))
    monkeypatch.setenv("HOME", str(tmp_path))
    monkeypatch.setenv("USERPROFILE", str(tmp_path))
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path / "xdg"))
    directory = tmp_path / "My Apps"
    if platform == "darwin":
        app = directory / "Dictate.app"
        root = app / "Contents/Resources"
    else:
        root = directory
    root.mkdir(parents=True)
    (root / "Start-Dictate.sh").touch()
    monkeypatch.setattr(autostart, "ROOT", root)
    assert not autostart.enabled()
    autostart.set_enabled(True)
    autostart.set_enabled(True)
    assert autostart.enabled()
    data = autostart.entry_path().read_bytes()
    if platform == "darwin":
        assert plistlib.loads(data)["ProgramArguments"] == [
            "/usr/bin/open", "-g", str(app), "--args", "--tray"
        ]
    else:
        assert "Exec=" + autostart.desktop_arg(str(root / "Start-Dictate.sh")) in data.decode()
    autostart.set_enabled(False)
    autostart.set_enabled(False)
    assert not autostart.enabled()


def test_windows_login_uses_launcher(monkeypatch):
    registry = MagicMock()
    monkeypatch.setitem(sys.modules, "winreg", registry)
    monkeypatch.setattr(autostart, "sys", SimpleNamespace(platform="win32"))
    monkeypatch.setenv("DICTATE_LAUNCHER", r"C:\My Apps\Dictate.exe")
    autostart.set_enabled(True)
    expected = r'"C:\My Apps\Dictate.exe" --tray'
    assert registry.SetValueEx.call_args.args[-1] == expected
    registry.QueryValueEx.return_value = (expected, registry.REG_SZ)
    assert autostart.enabled()
    autostart.set_enabled(False)
    assert registry.DeleteValue.call_args.args[-1] == "Dictate"
