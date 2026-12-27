import tkinter as tk
from tkinter import ttk, messagebox, filedialog
import serial, time, json, statistics
from serial.tools import list_ports

CODES=[0,1,2,6,35,16]
NAMES=["Не назначена","Громкость +","Громкость −","Предыдущий трек","Следующий трек","Источник / Mode"]

def open_config(root, write, firmware_busy, uart_port):
    if firmware_busy(): return
    win=tk.Toplevel(root); win.title("Настройки STM32"); win.transient(root); win.grab_set()
    ser=None; learning=False; timer=None
    port=tk.StringVar(); adc=tk.StringVar(value="KEY1: —  KEY2: —")
    top=ttk.Frame(win); top.pack(fill="x")
    ports=ttk.Combobox(top,textvariable=port,values=[p.device for p in list_ports.comports()],width=12); ports.pack(side="left")
    def command(cmd, end, timeout=3):
        if ser is None: raise ValueError("Подключите STM32")
        ser.write((cmd+"\n").encode("ascii")); lines=[]; deadline=time.monotonic()+timeout
        while time.monotonic()<deadline:
            line=ser.readline().decode("ascii",errors="replace").strip()
            if not line: continue
            if line.startswith("ERR"): raise ValueError(line)
            lines.append(line)
            if end(line): return lines
        raise TimeoutError(cmd)
    def ok(cmd): return command(cmd,lambda s:s=="OK")
    def guard(fn):
        def run():
            try: fn()
            except Exception as e: write(str(e)); messagebox.showerror("STM32",str(e),parent=win)
        return run
    def connect():
        nonlocal ser
        if ser: return
        if not port.get() or port.get()==uart_port(): raise ValueError("Выберите отдельный COM STM32")
        ser=serial.Serial(port=None,baudrate=115200,timeout=.15,write_timeout=2)
        ser.port=port.get(); ser.dtr=False; ser.rts=False
        try:
            ser.open()
            info=command("HELLO",lambda s:s.startswith(("APP ","BOOT ")))
            if not info[-1].startswith("APP "): raise ValueError("Модуль в загрузчике")
            write(info[-1]); write(command("TARGET",lambda s:s.startswith("TARGET "))[-1]); read()
        except Exception:
            ser.close(); ser=None; raise
    ttk.Button(top,text="Подключить",command=guard(connect)).pack(side="left")
    ttk.Button(top,text="COM обновить",command=lambda:ports.configure(values=[p.device for p in list_ports.comports()])).pack(side="left")
    ttk.Button(top,text="Диагностика",command=guard(lambda:messagebox.showinfo("STATUS",command("STATUS",lambda s:s.startswith("CAN "))[-1],parent=win))).pack(side="left")
    glob=ttk.Frame(win); glob.pack(fill="x")
    k1=tk.BooleanVar(value=True); k2=tk.BooleanVar()
    ttk.Checkbutton(glob,text="KEY1 PB1",variable=k1).pack(side="left")
    ttk.Checkbutton(glob,text="KEY2 PB0",variable=k2).pack(side="left")
    times=[tk.StringVar(value=str(x)) for x in (15,300,100)]
    for label,v in zip(("Дребезг","До повтора","Повтор"),times):
        ttk.Label(glob,text=label).pack(side="left"); ttk.Entry(glob,textvariable=v,width=6).pack(side="left")
    grid=ttk.Frame(win); grid.pack(padx=8,pady=8)
    for j,label in enumerate(("№","Вход","Функция","АЦП","Допуск","Повтор","Обучение")): ttk.Label(grid,text=label).grid(row=0,column=j)
    rows=[]
    def sample():
        return list(map(int,command("KEY ADC",lambda s:s.startswith("ADC "))[-1].split()[1:]))
    def capture(i):
        if not learning: raise ValueError("Включите обучение и удерживайте кнопку")
        ch=int(rows[i][0].get())-1
        values=[]
        for _ in range(7):
            values.append(sample()[ch]); time.sleep(.025)
        rows[i][2].set(str(int(statistics.median(values))))
    for i in range(12):
        ch=tk.StringVar(value="1"); code=tk.StringVar(value=NAMES[0]); center=tk.StringVar(value="0"); tol=tk.StringVar(value="100"); rep=tk.BooleanVar()
        rows.append((ch,code,center,tol,rep))
        ttk.Label(grid,text=str(i+1)).grid(row=i+1,column=0)
        ttk.Combobox(grid,textvariable=ch,values=["1","2"],state="readonly",width=4).grid(row=i+1,column=1)
        ttk.Combobox(grid,textvariable=code,values=NAMES,state="readonly",width=22).grid(row=i+1,column=2)
        ttk.Entry(grid,textvariable=center,width=7).grid(row=i+1,column=3)
        ttk.Entry(grid,textvariable=tol,width=7).grid(row=i+1,column=4)
        ttk.Checkbutton(grid,variable=rep).grid(row=i+1,column=5)
        ttk.Button(grid,text="Захват",command=guard(lambda i=i:capture(i))).grid(row=i+1,column=6)
    def validate(p):
        g=p["global"]; keys=p["keys"]
        if len(g)!=4 or len(keys)!=12 or not all(type(x)==int for x in g): raise ValueError("Формат настроек")
        if not(0<=g[0]<=3 and 5<=g[1]<=150 and 100<=g[2]<=2000 and 50<=g[3]<=1000): raise ValueError("Диапазон таймингов")
        for i,k in enumerate(keys):
            if len(k)!=5 or not all(type(x)==int for x in k): raise ValueError("Формат кнопки")
            ch,c,a,t,r=k
            if ch not in (1,2) or c not in CODES or not 0<=a<=4095 or not 5<=t<=500 or r not in (0,1): raise ValueError("Кнопка "+str(i+1))
            for b in keys[:i]:
                if c and b[1] and ch==b[0] and abs(a-b[2])<=t+b[3]: raise ValueError("Пересечение диапазонов кнопок")
        return p
    def collect():
        return validate({"global":[int(k1.get())+2*int(k2.get()),*[int(v.get()) for v in times]],"keys":[[int(ch.get()),CODES[NAMES.index(c.get())],int(a.get()),int(t.get()),int(r.get())] for ch,c,a,t,r in rows]})
    def apply(p):
        validate(p); g=p["global"]; k1.set(bool(g[0]&1)); k2.set(bool(g[0]&2))
        for v,x in zip(times,g[1:]): v.set(str(x))
        for (ch,c,a,t,r),k in zip(rows,p["keys"]):
            ch.set(str(k[0])); c.set(NAMES[CODES.index(k[1])]); a.set(str(k[2])); t.set(str(k[3])); r.set(bool(k[4]))
    def read():
        lines=command("KEY GET",lambda s:s=="OK GET")
        h=next(s.split() for s in lines if s.startswith("CFG "))
        if h[1]!="1": raise ValueError("Версия конфигурации")
        keys={}
        for line in lines:
            if line.startswith("KEY "):
                a=list(map(int,line.split()[1:]))
                if a[0] in keys: raise ValueError("Повтор слота")
                keys[a[0]]=a[1:]
        apply({"global":list(map(int,h[2:])),"keys":[keys[i] for i in range(12)]})
    def save():
        nonlocal learning
        p=collect()
        if not messagebox.askyesno("STM32","Записать настройки во флеш?",parent=win): return
        ok("KEY BEGIN")
        try:
            ok("KEY GLOBAL "+" ".join(map(str,p["global"])))
            for i,k in enumerate(p["keys"]): ok("KEY SET "+" ".join(map(str,[i,*k])))
            command("KEY SAVE",lambda s:s=="OK SAVE",5)
        except Exception:
            try: ok("KEY CANCEL")
            except Exception: pass
            raise
        finally: learning=False; learnbtn.configure(text="Обучение")
        read(); write("Настройки STM32 сохранены")
    def toggle():
        nonlocal learning
        ok("KEY LEARN "+str(int(not learning))); learning=not learning
        learnbtn.configure(text="Закончить обучение" if learning else "Обучение")
    def poll():
        nonlocal timer
        if ser:
            try:
                a=sample(); adc.set(f"KEY1: {a[0]}    KEY2: {a[1]}")
            except Exception as e: adc.set(str(e))
        timer=win.after(300,poll)
    def export():
        p=collect(); path=filedialog.asksaveasfilename(parent=win,defaultextension=".json")
        if path:
            with open(path,"w",encoding="utf-8") as f: json.dump(p,f,indent=2)
    def imp():
        path=filedialog.askopenfilename(parent=win,filetypes=[("JSON","*.json")])
        if path:
            with open(path,encoding="utf-8") as f: apply(json.load(f))
    bar=ttk.Frame(win); bar.pack(fill="x")
    for label,fn in [("Прочитать",read),("Сохранить",save),("Импорт",imp),("Экспорт",export)]: ttk.Button(bar,text=label,command=guard(fn)).pack(side="left")
    learnbtn=ttk.Button(bar,text="Обучение",command=guard(toggle)); learnbtn.pack(side="left")
    ttk.Label(win,textvariable=adc).pack()
    def close():
        if timer: win.after_cancel(timer)
        if ser:
            if learning:
                try: ok("KEY LEARN 0")
                except Exception: pass
            ser.close()
        win.destroy()
    win.protocol("WM_DELETE_WINDOW",close); poll()
