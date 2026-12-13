"""
Minimal PE import-table reader. Pure stdlib — no pefile needed.

Used by check_win7.py (which API sets does a binary need?) and check_crt.py
(which Visual C++ runtime DLLs does the dependency tree need?).
"""

import struct
from pathlib import Path


def imported_dlls(path):
    """Names of the DLLs listed in a PE file's import directory, lowercased."""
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
        vsize, = struct.unpack_from("<I", data, base + 8)
        vaddr, = struct.unpack_from("<I", data, base + 12)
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
