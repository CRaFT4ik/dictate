"""Local desktop entry point."""

if __name__ == "__main__":
    import sys
    from pathlib import Path

    # Embedded Windows Python uses ._pth isolation and omits the script directory.
    if sys.flags.isolated:
        sys.path.insert(0, str(Path(__file__).resolve().parent))

    if "--worker" in sys.argv:
        from dictation.studio import run

        run()
    elif any(flag in sys.argv for flag in ("--console", "--help", "-h")):
        from dictation.cli import run

        run()
    else:
        import os
        import subprocess

        root = Path(__file__).resolve().parent
        name = "dictate-ui.exe" if os.name == "nt" else "dictate-ui"
        program = root / name
        if not program.is_file():
            program = root / "ui" / "target" / "release" / name
            if not program.is_file():
                subprocess.run(
                    ["cargo", "build", "--release", "--locked"],
                    cwd=root / "ui",
                    check=True,
                )
        sys.exit(
            subprocess.call(
                [program, sys.executable, root / "dictate.py", *sys.argv[1:]]
            )
        )
