"""Process resource readings. Importable — no side effects at import time."""

import ctypes
import os
import subprocess


class _MemCounters(ctypes.Structure):
    _fields_ = [("cb", ctypes.c_ulong), ("PageFaultCount", ctypes.c_ulong),
                ("PeakWorkingSetSize", ctypes.c_size_t),
                ("WorkingSetSize", ctypes.c_size_t),
                ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                ("PagefileUsage", ctypes.c_size_t),
                ("PeakPagefileUsage", ctypes.c_size_t)]


_psapi = ctypes.WinDLL("psapi", use_last_error=True)
_psapi.GetProcessMemoryInfo.argtypes = [ctypes.c_void_p,
                                        ctypes.POINTER(_MemCounters),
                                        ctypes.c_ulong]
_psapi.GetProcessMemoryInfo.restype = ctypes.c_int

CURRENT_PROCESS = ctypes.c_void_p(-1)   # must be pointer-width, not int


def memory_mb():
    """(current, peak) working set in MB — what Task Manager shows as memory."""
    m = _MemCounters()
    m.cb = ctypes.sizeof(m)
    if not _psapi.GetProcessMemoryInfo(CURRENT_PROCESS, ctypes.byref(m), m.cb):
        raise ctypes.WinError(ctypes.get_last_error())
    return m.WorkingSetSize / 2**20, m.PeakWorkingSetSize / 2**20


def vram_mb():
    """Video memory this process holds, per nvidia-smi. '[N/A]' on WDDM drivers."""
    try:
        out = subprocess.run(
            ["nvidia-smi", "--query-compute-apps=pid,used_memory",
             "--format=csv,noheader,nounits"],
            capture_output=True, text=True, timeout=15).stdout
    except Exception:
        return "?"
    for line in out.splitlines():
        pid, _, used = line.partition(",")
        if pid.strip() == str(os.getpid()):
            return used.strip()
    return "0"
