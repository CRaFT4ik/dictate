"""Local desktop entry point."""

if __name__ == "__main__":
    import sys
    from pathlib import Path

    # Embedded Windows Python uses ._pth isolation and omits the script directory.
    if sys.flags.isolated:
        sys.path.insert(0, str(Path(__file__).resolve().parent))

    from dictation.cli import run
    run()
