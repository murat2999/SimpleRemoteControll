import ctypes, io, os, pathlib, queue, socket, threading, tkinter as tk
from tkinter import messagebox
import mss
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
s.bind(("0.0.0.0", PORT))
s.listen()
tk.Label(root, text=f"Listening on port {PORT}.\nClose this window to stop.", padx=40, pady=30).pack()

def poll():
    if not asks.empty():
        ip, done, answer = asks.get()
        answer.append(messagebox.askyesno("New device", f"Allow {ip} to control this PC?", default="no"))
        done.set()
    root.after(200, poll)

threading.Thread(target=serve, args=(s,), daemon=True).start()
poll()
root.mainloop()
