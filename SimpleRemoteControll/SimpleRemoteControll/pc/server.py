import ctypes, io, os, sys, time, pathlib, queue, socket, threading, tkinter as tk
from tkinter import messagebox
import mss
import pystray
from PIL import Image, ImageDraw
from pynput.mouse import Controller as Mouse, Button
from pynput.keyboard import Controller as Keyboard, Key

PORT = 5050
STORE = pathlib.Path.home() / ".simpleremotecontroll_keys"
mouse, kb, asks = Mouse(), Keyboard(), queue.Queue()
KEYS = {"enter": Key.enter, "backspace": Key.backspace, "esc": Key.esc,
        "tab": Key.tab, "win": Key.cmd}

def approved(key, ip):
    if STORE.exists() and key in STORE.read_text().split():
        return True
    done, answer = threading.Event(), []
    asks.put((ip, done, answer))
    done.wait()
    if answer[0]:
        with STORE.open("a") as f:
            f.write(key + "\n")
    return answer[0]

def run(cmd, arg):
    if cmd == "M":
        x, y = arg.split()
        mouse.move(int(x), int(y))
    elif cmd == "C":
        mouse.click(Button.right if arg == "right" else Button.left)
    elif cmd == "S":
        mouse.scroll(0, int(arg))
    elif cmd == "T":
        kb.type(arg)
    elif cmd == "K":
        kb.press(KEYS[arg]); kb.release(KEYS[arg])

def frame(sct):
    mon = sct.monitors[1]  # main screen
    shot = sct.grab(mon)
    img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")
    x, y = mouse.position[0] - mon["left"], mouse.position[1] - mon["top"]
    r = max(6, img.width // 200)  # red dot marks the cursor
    ImageDraw.Draw(img).ellipse((x - r, y - r, x + r, y + r), fill="red", outline="white")
    img.thumbnail((1280, 1280))
    data = io.BytesIO()
    img.save(data, "JPEG", quality=55)
    jpg = data.getvalue()
    return len(jpg).to_bytes(4, "big") + jpg

def handle(conn, ip):
    try:
        with conn, conn.makefile("r", encoding="utf-8") as f, mss.mss() as sct:
            hello = f.readline(200).split()
            if len(hello) != 2 or hello[0] != "HELLO" or not approved(hello[1], ip):
                conn.sendall(b"NO\n")
                return
            conn.sendall(b"OK\n")
            conn.settimeout(60)  # the phone pings every 10 s
            if os.name == "nt":  # no sleep or screen off while connected
                ctypes.windll.kernel32.SetThreadExecutionState(0x80000003)
            while line := f.readline(4000):
                cmd, _, arg = line.rstrip("\n").partition(" ")
                try:
                    if cmd == "F":  # phone asks for the next picture
                        conn.sendall(frame(sct))
                    else:
                        run(cmd, arg)
                except (ValueError, KeyError):
                    pass
    except (OSError, UnicodeError):
        pass

def serve(s):
    while True:
        conn, addr = s.accept()
        threading.Thread(target=handle, args=(conn, addr[0]), daemon=True).start()

root = tk.Tk()
root.title("SimpleRemoteControll")
s = socket.socket()
try:
    s.bind(("0.0.0.0", PORT))
    s.listen()
except OSError:
    root.withdraw()
    messagebox.showinfo("SimpleRemoteControll", "It is already running. Look near the clock.")
    sys.exit()
tk.Label(root, text=f"Listening on port {PORT}.\nClose this window to hide it near the clock.", padx=40, pady=30).pack()

RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
menu_clicks = queue.Queue()

def starts_with_windows(item=None):
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, "SimpleRemoteControll")
        return True
    except OSError:
        return False

def set_startup(on):
    import winreg
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
        if on:
            winreg.SetValueEx(k, "SimpleRemoteControll", 0, winreg.REG_SZ, f'"{sys.executable}"')
        else:
            winreg.DeleteValue(k, "SimpleRemoteControll")

# turn startup on the first time only, so switching it off stays off
first_run = pathlib.Path.home() / ".simpleremotecontroll_startup"
if getattr(sys, "frozen", False) and not first_run.exists():
    set_startup(True)
    first_run.touch()
elif getattr(sys, "frozen", False) and starts_with_windows():
    set_startup(True)  # keeps the path right if the exe was moved

active_flag = pathlib.Path.home() / ".simpleremotecontroll_active"

def toggle_active():
    if active_flag.exists():
        active_flag.unlink()
    else:
        active_flag.touch()

def keep_active():
    while True:
        time.sleep(240)  # every 4 minutes
        if active_flag.exists():
            mouse.move(1, 0)
            mouse.move(-1, 0)
            if os.name == "nt":  # also reset the sleep and screen-off timers
                ctypes.windll.kernel32.SetThreadExecutionState(0x00000003)

threading.Thread(target=keep_active, daemon=True).start()

base = pathlib.Path(getattr(sys, "_MEIPASS", pathlib.Path(__file__).parent))
picture = Image.open(base / "icon.png")
from PIL import ImageTk
window_icon = ImageTk.PhotoImage(picture.resize((64, 64)))
root.iconphoto(True, window_icon)
tray = pystray.Icon("SimpleRemoteControll", picture, "SimpleRemoteControll", pystray.Menu(
    pystray.MenuItem("Show", lambda: menu_clicks.put("show"), default=True),
    pystray.MenuItem("Start with Windows", lambda: set_startup(not starts_with_windows()),
                     checked=starts_with_windows),
    pystray.MenuItem("Keep me active", lambda: toggle_active(),
                     checked=lambda item: active_flag.exists()),
    pystray.MenuItem("Quit", lambda: menu_clicks.put("quit"))))
tray.run_detached()
root.protocol("WM_DELETE_WINDOW", root.withdraw)
root.withdraw()  # start hidden

def poll():
    if not asks.empty():
        ip, done, answer = asks.get()
        root.deiconify()
        answer.append(messagebox.askyesno("New device", f"Allow {ip} to control this PC?", default="no"))
        done.set()
        root.withdraw()
    if not menu_clicks.empty():
        if menu_clicks.get() == "show":
            root.deiconify()
        else:
            tray.stop()
            root.destroy()
            return
    root.after(200, poll)

threading.Thread(target=serve, args=(s,), daemon=True).start()
poll()
root.mainloop()
