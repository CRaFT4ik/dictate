"""
Lists the system DLLs a PE binary imports and flags the ones that do not exist
on Windows 7. Pure stdlib — no pefile needed.

    python build\\tools\\check_win7.py <file.exe|file.dll> ...
"""

import struct
import sys
from pathlib import Path

# API sets introduced after Windows 7. A binary importing any of these cannot
# load on 7 at all — the loader fails before any of our code runs.
WIN8_PLUS = {
    "api-ms-win-core-path-l1-1-0.dll",          # Win8: PathCchCombineEx & co.
    "api-ms-win-core-winrt-l1-1-0.dll",
    "api-ms-win-core-synch-l1-2-0.dll",         # WaitOnAddress, Win8
    "api-ms-win-core-libraryloader-l1-2-0.dll",
}


def imported_dlls(path):
    data = Path(path).read_bytes()
    pe = struct.unpack_from("<I", data, 0x3C)[0]
    if data[pe:pe + 4] != b"PE\0\0":
        raise ValueError("not a PE file")

    n_sections, = struct.unpack_from("<H", data, pe + 6)
    opt_size, = struct.unpack_from("<H", data, pe + 20)
    magic, = struct.unpack_from("<H", data, pe + 24)
    dd_off = pe + 24 + (112 if magic == 0x20B else 96)
    import_rva, = struct.unpack_from("<I", data, dd_off + 8)   # entry 1 = imports
    if not import_rva:
        return []

    sections = []
    sec_off = pe + 24 + opt_size
    for i in range(n_sections):
        base = sec_off + i * 40
        vaddr, = struct.unpack_from("<I", data, base + 12)
        vsize, = struct.unpack_from("<I", data, base + 8)
        raw, = struct.unpack_from("<I", data, base + 20)
        sections.append((vaddr, vsize, raw))

    def rva_to_off(rva):
        for vaddr, vsize, raw in sections:
            if vaddr <= rva < vaddr + max(vsize, 1):
                return raw + (rva - vaddr)
        raise ValueError(f"RVA {rva:#x} outside every section")

    names, off = [], rva_to_off(import_rva)
    while True:
        entry = data[off:off + 20]
        if len(entry) < 20 or entry == b"\0" * 20:
            break
        name_rva, = struct.unpack_from("<I", entry, 12)
        if name_rva:
            start = rva_to_off(name_rva)
            names.append(data[start:data.index(b"\0", start)].decode("ascii").lower())
        off += 20
    return sorted(set(names))


exit_code = 0
for target in sys.argv[1:]:
    print(f"\n{target}")
    try:
        dlls = imported_dlls(target)
    except Exception as e:
        print(f"  could not parse: {e}")
        exit_code = 1
        continue
    blockers = [d for d in dlls if d in WIN8_PLUS]
    for d in dlls:
        print(f"  {'!! ' if d in WIN8_PLUS else '   '}{d}")
    if blockers:
        exit_code = 1
        print(f"  -> cannot load on Windows 7: {', '.join(blockers)}")
    else:
        print("  -> no post-Win7 API set imported directly")

sys.exit(exit_code)
