"""Install the actual release into a disposable location on its target OS."""

from pathlib import Path
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from dictation import app_install


def check(archive):
    with tempfile.TemporaryDirectory() as work:
        root = Path(work).resolve()
        name = {"darwin": "Dictate.app", "win32": "Dictate.exe"}.get(sys.platform, "Dictate")
        target = root / name
        if sys.platform == "win32":
            target.write_bytes(b"old")
        else:
            target.mkdir()
            (target / "old").touch()

        def validate(installed):
            if sys.platform == "darwin":
                subprocess.run(["codesign", "--verify", "--strict", installed], check=True)
                assert (installed / "Contents/Resources/dictation/app_install.py").is_file()
            elif sys.platform == "win32":
                with installed.open("rb") as f:
                    assert f.read(2) == b"MZ"
            else:
                assert (installed / "dictation/app_install.py").is_file()
                assert (installed / "old").exists()
                subprocess.run([installed / "Start-Dictate.sh", "--help"], cwd=installed, check=True)

        def fail_launch(installed):
            validate(installed)
            raise OSError("simulated launch failure")

        staged = app_install.stage(archive, target)
        try:
            app_install.replace(staged, target, fail_launch)
        except OSError as error:
            if str(error) != "simulated launch failure":
                raise
        else:
            raise AssertionError("Expected rollback")
        if sys.platform == "win32":
            assert target.read_bytes() == b"old"
        else:
            assert (target / "old").exists()
            assert not (target / "dictate-ui").exists()
        app_install.replace(app_install.stage(archive, target), target, validate)


if __name__ == "__main__":
    check(Path(sys.argv[1]).resolve())
