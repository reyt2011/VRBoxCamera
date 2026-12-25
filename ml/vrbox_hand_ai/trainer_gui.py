import os
import sys
import subprocess
import threading
import queue
from pathlib import Path
import tkinter as tk
from tkinter import ttk, filedialog, messagebox

def worker():
    import multiprocessing
    multiprocessing.freeze_support()
    import train
    sys.argv = [sys.argv[0]] + sys.argv[2:]
    train.main()

def gui():
    root = tk.Tk()
    root.title("VRBox Hand AI Trainer")
    root.geometry("660x480")
    frame = ttk.Frame(root, padding=14)
    frame.pack(fill="both", expand=True)
    data = tk.StringVar()
    out = tk.StringVar(value=str(Path.home() / "vrbox_hand_ai.pt"))
    epochs = tk.StringVar(value="60")
    batch = tk.StringVar(value="8")
    def field(label, var, browse=None):
        row = ttk.Frame(frame)
        row.pack(fill="x", pady=4)
        ttk.Label(row, text=label, width=18).pack(side="left")
        ttk.Entry(row, textvariable=var).pack(side="left", fill="x", expand=True)
        if browse:
            ttk.Button(row, text="Обзор", command=browse).pack(side="right")
    def pick_data():
        p = filedialog.askopenfilename(filetypes=[("JSON", "*.json")])
        if p: data.set(p)
    def pick_out():
        p = filedialog.asksaveasfilename(defaultextension=".pt", filetypes=[("Checkpoint", "*.pt")])
        if p: out.set(p)
    field("Разметка JSON", data, pick_data)
    field("Файл весов .pt", out, pick_out)
    field("Эпохи", epochs)
    field("Batch size", batch)
    status = tk.StringVar(value="Ожидание")
    ttk.Label(frame, textvariable=status).pack(anchor="w", pady=5)
    log = tk.Text(frame, height=14)
    log.pack(side="bottom", fill="both", expand=True)
    buttons = ttk.Frame(frame)
    buttons.pack(before=log, fill="x", pady=6)
    events = queue.Queue()
    proc = None
    def read(p):
        for line in p.stdout:
            events.put(line)
        events.put(("exit", p.wait()))
    def start():
        nonlocal proc
        if proc and proc.poll() is None: return
        try:
            if not Path(data.get()).is_file() or not out.get():
                raise ValueError("Выбери JSON и файл весов")
            if int(epochs.get()) < 1 or int(batch.get()) < 1:
                raise ValueError("Эпохи и batch должны быть положительными")
            args = ["--annotations", data.get(), "--output", out.get(), "--epochs", epochs.get(),
                    "--batch-size", batch.get(), "--workers", "0"]
            cmd = ([sys.executable, "--train"] if getattr(sys, "frozen", False)
                   else [sys.executable, str(Path(__file__).with_name("trainer_gui.py")), "--train"])
            proc = subprocess.Popen(cmd + args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                    text=True, encoding="utf-8", errors="replace",
                                    env={**os.environ, "PYTHONUNBUFFERED":"1", "PYTHONIOENCODING":"utf-8"},
                                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            status.set("Обучение: CPU или CUDA при наличии")
            log.delete("1.0", "end")
            threading.Thread(target=read, args=(proc,), daemon=True).start()
        except Exception as e:
            messagebox.showerror("Ошибка", str(e))
    def stop():
        if proc and proc.poll() is None:
            proc.terminate()
            status.set("Остановка...")
    ttk.Button(buttons, text="Обучить", command=start).pack(side="left")
    ttk.Button(buttons, text="Остановить", command=stop).pack(side="left", padx=8)
    def poll():
        try:
            while True:
                item = events.get_nowait()
                if isinstance(item, tuple):
                    status.set("Готово" if item[1] == 0 else "Остановлено или ошибка")
                else:
                    log.insert("end", item)
                    log.see("end")
        except queue.Empty:
            pass
        root.after(100, poll)
    def close():
        stop()
        root.destroy()
    root.protocol("WM_DELETE_WINDOW", close)
    poll()
    root.mainloop()

if __name__ == "__main__":
    if "--train" in sys.argv:
        worker()
    else:
        gui()
