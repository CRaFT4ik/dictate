import ctypes
import subprocess
import time

import pystray
from PIL import Image


def run_in_tray(command, cwd, env, image, title, russian, hidden):
    # Give the worker a real console for interactive input, hidden from creation.
    startup = subprocess.STARTUPINFO()
    # Starting hidden also prevents delegation to a shared Windows Terminal
    # window. Show the dedicated console once the icons are installed.
    startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
    startup.wShowWindow = subprocess.SW_HIDE
    kernel = ctypes.windll.kernel32
    user = ctypes.windll.user32
    kernel.GetConsoleWindow.restype = ctypes.c_void_p
    user.ShowWindow.argtypes = [ctypes.c_void_p, ctypes.c_int]
    user.IsIconic.argtypes = [ctypes.c_void_p]
    user.IsWindowVisible.argtypes = [ctypes.c_void_p]
    user.SetForegroundWindow.argtypes = [ctypes.c_void_p]

    # The console belongs to conhost, which otherwise displays Python's icon.
    user.LoadImageW.restype = ctypes.c_void_p
    user.DestroyIcon.argtypes = [ctypes.c_void_p]
    user.SendMessageW.argtypes = [ctypes.c_void_p, ctypes.c_uint,
                                  ctypes.c_size_t, ctypes.c_void_p]
    icons = []
    with subprocess.Popen(command, cwd=cwd, env=env, startupinfo=startup,
                          creationflags=subprocess.CREATE_NEW_CONSOLE) as child:
        try:
            for _ in range(100):
                if kernel.AttachConsole(child.pid):
                    break
                if child.poll() is not None:
                    raise RuntimeError(f"Dictate exited ({child.returncode})")
                time.sleep(.05)
            else:
                raise ctypes.WinError()
            try:
                hwnd = kernel.GetConsoleWindow()
                kernel.SetConsoleTitleW(title)
                for kind, metric in ((0, 49), (1, 11)):  # ICON_SMALL, ICON_BIG
                    size = user.GetSystemMetrics(metric)
                    handle = user.LoadImageW(None, str(image), 1, size, size, 0x10)
                    if handle:
                        icons.append(handle)
                        if kind and hasattr(kernel, "SetConsoleIcon"):
                            kernel.SetConsoleIcon(ctypes.c_void_p(handle))
                        user.SendMessageW(hwnd, 0x80, kind, handle)  # WM_SETICON
            finally:
                kernel.FreeConsole()
            if not hwnd:
                raise RuntimeError("Console unavailable")

            if not hidden:
                user.ShowWindow(hwnd, 9)
                user.SetForegroundWindow(hwnd)

            def label(item):
                if user.IsWindowVisible(hwnd):
                    return "Скрыть консоль" if russian else "Hide console"
                return "Показать консоль" if russian else "Show console"

            def toggle():
                if user.IsWindowVisible(hwnd):
                    user.ShowWindow(hwnd, 0)
                else:
                    user.ShowWindow(hwnd, 9)
                    user.SetForegroundWindow(hwnd)

            def quit_app():
                child.terminate()

            def monitor(icon):
                try:
                    icon.visible = True
                    while child.poll() is None:
                        if user.IsWindowVisible(hwnd) and user.IsIconic(hwnd):
                            user.ShowWindow(hwnd, 0)  # SW_HIDE removes the taskbar button
                        time.sleep(.12)
                finally:
                    icon.stop()

            menu = pystray.Menu(
                pystray.MenuItem(label, toggle, default=True),
                pystray.MenuItem("Выход" if russian else "Exit", quit_app))
            with Image.open(image) as mic:
                pystray.Icon("Dictate", mic, title, menu).run(setup=monitor)
        finally:
            if child.poll() is None:
                child.terminate()
            for handle in icons:
                user.DestroyIcon(handle)
    return child.returncode
