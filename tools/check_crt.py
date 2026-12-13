"""
Scans a tree of .dll/.pyd files and reports which Visual C++ runtime DLLs they
need, and which of those the bundled Python runtime does not already ship.

    python build\\tools\\check_crt.py %LOCALAPPDATA%\\Dictate\\runtime

This is the check that would have caught the "msvcp140.dll missing" failure
before shipping: a dev machine has the redistributable installed, a clean
Windows 10 does not.
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from pe_imports import imported_dlls  # noqa: E402

CRT_PREFIXES = ("msvcp", "vcruntime", "concrt", "vcomp", "msvcr", "vcamp")

# Part of Windows itself since forever, never redistributed.
OS_PROVIDED = {"msvcrt.dll"}


def main(root):
    root = Path(root)
    shipped = {p.name.lower() for p in root.glob("*.dll")}
    # delvewheel-repaired wheels (numpy, pandas, scipy, av) vendor their own
    # hash-suffixed copies into a sibling <package>.libs directory.
    for libs in root.rglob("*.libs"):
        if libs.is_dir():
            shipped |= {p.name.lower() for p in libs.glob("*.dll")}
    shipped |= OS_PROVIDED
    needed = {}

    for f in root.rglob("*"):
        if f.suffix.lower() not in (".dll", ".pyd") or not f.is_file():
            continue
        try:
            deps = imported_dlls(f)
        except Exception:
            continue
        for d in deps:
            if d.startswith(CRT_PREFIXES):
                needed.setdefault(d, []).append(f.relative_to(root))

    print(f"Runtime dir : {root}")
    print(f"Ships next to python.exe: "
          f"{', '.join(sorted(p.name.lower() for p in root.glob('*.dll')))}\n")

    missing = []
    for dll in sorted(needed):
        users = needed[dll]
        if dll in OS_PROVIDED:
            mark = "os     "
        elif dll in shipped:
            mark = "ok     "
        else:
            mark = "MISSING"
            missing.append(dll)
        print(f"  [{mark}] {dll}  <- {len(users)} file(s), e.g. {users[0]}")

    if missing:
        print(f"\nNot shipped with the runtime: {', '.join(missing)}")
        print("On a machine without the VC++ redistributable these fail to load.")
        return 1
    print("\nEvery required CRT DLL is shipped alongside the interpreter.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "."))
