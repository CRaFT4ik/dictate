import os


def console_focused():
    """True when our own console window is in the foreground.

    The `keyboard` hooks are global, so without this check any K or M typed in
    another application during the startup countdown silently drops the user into
    hotkey setup — and whatever they were typing becomes the new hotkey.
    """
    try:
        import ctypes
        # HWNDs are pointer-width; the default c_int restype would truncate them.
        get_console = ctypes.windll.kernel32.GetConsoleWindow
        get_foreground = ctypes.windll.user32.GetForegroundWindow
        get_console.restype = ctypes.c_void_p
        get_foreground.restype = ctypes.c_void_p
        console = get_console()
        if not console:
            return True          # no console to compare against; do not block
        return get_foreground() == console
    except Exception:
        return True


def show_tray_console():
    if os.name == "nt" and os.getenv("DICTATE_TRAY"):
        import ctypes
        kernel = ctypes.windll.kernel32
        kernel.GetConsoleWindow.restype = ctypes.c_void_p
        ctypes.windll.user32.ShowWindow(ctypes.c_void_p(kernel.GetConsoleWindow()), 9)
