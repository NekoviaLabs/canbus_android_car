import tkinter as tk
from tkinter import ttk, messagebox
from serial.tools import list_ports
import serial, urllib.request, json, re, threading, queue, hashlib, sys, time
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from update import update, hello
from image import unpack, get_profile

API="https://api.github.com/repos/NekoviaLabs/canbus_android_car/releases?per_page=100"
PREFIX="https://github.com/NekoviaLabs/canbus_android_car/releases/download/"
PAT=re.compile(r"Nekovia-CANBUS-F103C8-([0-9A-Fa-f]{8})-([0-9]+\.[0-9]+\.[0-9]+)\.canfw")
def fetch(url,limit):
    with urllib.request.urlopen(urllib.request.Request(url,headers={"User-Agent":"Nekovia-CAN-Tester"}),timeout=30) as r:
        data=r.read(limit+1)
    if len(data)>limit: raise ValueError("Download too large")
    return data

def add_firmware_panel(root,log,write,disconnect,uart_busy,uart_port,restore_can):
    panel=ttk.LabelFrame(root,text="Прошивка STM32 через CH340 — 115200")
    panel.pack(fill="x",padx=10,pady=5,before=log)
    selected=tk.StringVar(); com=tk.StringVar(); status=tk.StringVar(value="Выберите COM загрузчика")
    combo=ttk.Combobox(panel,textvariable=selected,state="readonly",width=65)
    combo.grid(row=0,column=0,columnspan=3,sticky="ew")
    ports=ttk.Combobox(panel,textvariable=com,state="readonly",width=12)
    ports.grid(row=1,column=0,sticky="w")
    assets={}; events=queue.Queue(); busy=False; resume=False
    def refresh_ports():
        ports["values"]=[p.device for p in list_ports.comports()]
    def work(fn):
        nonlocal busy
        if busy:return
        busy=True
        for b in buttons:b.configure(state="disabled")
        def run():
            try: fn()
            except Exception as e: events.put(("error",str(e)))
            finally: events.put(("done",None))
        threading.Thread(target=run,daemon=True).start()
    def load():
        def job():
            found={}
            for release in json.loads(fetch(API,4_000_000)):
                if release.get("draft"):continue
                for a in release.get("assets",[]):
                    m=PAT.fullmatch(a["name"])
                    if m and a["browser_download_url"].startswith(PREFIX):
                        found[release["tag_name"]+" | "+a["name"]]=a
            events.put(("assets",found))
        work(job)
    def open_port(p):
        ser=serial.Serial(port=None,baudrate=115200,timeout=.2,write_timeout=3)
        ser.port=p; ser.dtr=False; ser.rts=False; ser.open()
        return ser
    def info():
        p=com.get()
        if not p or uart_busy() and p==uart_port():return messagebox.showerror("COM","Выберите свободный COM загрузчика")
        def job():
            with open_port(p) as ser:
                time.sleep(.2); events.put(("log",hello(ser)))
        work(job)
    def flash():
        nonlocal resume
        p=com.get(); a=assets.get(selected.get())
        if not p or not a or uart_busy() and p==uart_port():return messagebox.showerror("Прошивка","Выберите файл и свободный COM загрузчика")
        if not messagebox.askyesno("Стенд","Установить "+a["name"]+"? Только на отключённом от автомобиля стенде. Разрешено понижение версии. Не отключайте USB."):return
        recovery=messagebox.askyesno("Восстановление","Если модуль уже в BOOT v1: подтвердить исходный профиль 4C520001? Выбирайте Да только для этого адаптера.")
        disconnect()
        resume=False
        def job():
            package=fetch(a["browser_download_url"],200000)
            if len(package)!=a["size"]:raise ValueError("Size mismatch")
            digest=a.get("digest")
            if digest and digest!="sha256:"+hashlib.sha256(package).hexdigest():raise ValueError("SHA256 mismatch")
            profile=get_profile(unpack(package))
            if profile!=int(PAT.fullmatch(a["name"]).group(1),16):raise ValueError("Profile mismatch")
            with open_port(p) as ser:
                time.sleep(.2)
                result=update(ser,package,progress=lambda s:events.put(("log",s)),confirm_legacy="4C520001" if recovery else None)
            events.put(("log","Установка завершена: "+result))
        work(job)
    buttons=[ttk.Button(panel,text="GitHub: обновить список",command=load),ttk.Button(panel,text="COM обновить",command=refresh_ports),ttk.Button(panel,text="Версия STM32",command=info),ttk.Button(panel,text="Установить",command=flash)]
    buttons[0].grid(row=0,column=3); buttons[1].grid(row=1,column=1); buttons[2].grid(row=1,column=2); buttons[3].grid(row=1,column=3)
    ttk.Label(panel,textvariable=status).grid(row=2,column=0,columnspan=4,sticky="w")
    def poll():
        nonlocal busy, resume
        while not events.empty():
            kind,value=events.get()
            if kind=="assets":
                assets.clear(); assets.update(value); combo["values"]=list(assets)
                if assets:combo.current(0)
                status.set("Найдено прошивок: "+str(len(assets)))
            elif kind=="log":write(value); status.set(value)
            elif kind=="error":write(value); status.set("Ошибка: "+value); messagebox.showerror("Прошивка",value)
            elif kind=="done":
                busy=False
                if resume:
                    resume=False
                    restore_can()
                for b in buttons:b.configure(state="normal")
        root.after(100,poll)
    refresh_ports(); root.after(100,poll)
    return lambda:busy
