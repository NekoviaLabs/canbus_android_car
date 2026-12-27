import tkinter as tk
from tkinter import ttk, messagebox
import time
import usb.backend.libusb1 as usb_backend
import libusb_package
_backend = libusb_package.get_libusb1_backend()
if _backend is None:
    raise RuntimeError("libusb backend unavailable")
usb_backend.get_backend = lambda *args, **kwargs: _backend
import can
import serial
from serial.tools import list_ports

root=tk.Tk()
root.title("Nekovia CAN Tester v0.1.6 — bench only")
root.geometry("850x720")
bus=uart=timer=auto=active=None
bar=ttk.Frame(root); bar.pack(fill="x",padx=10,pady=8)
rate=tk.StringVar(value="125000")
ttk.Combobox(bar,textvariable=rate,values=["125000","250000","500000"],width=9,state="readonly").pack(side="left")
log=tk.Text(root,height=16,state="disabled")
def write(s):
    log.configure(state="normal"); log.insert("end",time.strftime("%H:%M:%S")+f".{int(time.time()*1000)%1000:03d} "+s+"\n"); log.see("end"); log.configure(state="disabled")
def connect(confirmed=False):
    global bus
    if bus: return
    if 'firmware_busy' in globals() and firmware_busy(): return
    if not confirmed and not messagebox.askyesno("Стенд","Подтвердите подключение только к отдельному стенду, не к автомобилю."): return
    try:
        bus=can.Bus(interface="gs_usb",channel=0,bitrate=int(rate.get())); write("CAN connected")
    except Exception as e: write(str(e))
def tx(i,d):
    if 'firmware_busy' in globals() and firmware_busy(): raise RuntimeError('Firmware operation in progress')
    if bus is None: raise RuntimeError("Подключите CAN")
    bus.send(can.Message(arbitration_id=i,data=d,is_extended_id=False),timeout=.1)
    write(f'TX {i:03X} {bytes(d).hex(" ").upper()}')
def release():
    global timer,active
    if timer is not None: root.after_cancel(timer); timer=None
    old=active; active=None
    if old:
        try: tx(old[0],bytes(8))
        except Exception as e: write(str(e))
def tick():
    global timer
    timer=None
    if active:
        try:
            tx(*active)
            timer=root.after(int(interval.get()),tick)
        except Exception as e:
            write(str(e)); release()
def press(i,d):
    global active
    release()
    if bus:
        active=(i,d); tick()
def stop():
    global auto
    if auto is not None: root.after_cancel(auto); auto=None
    release()
def disconnect():
    global bus
    stop()
    was_connected=bus is not None
    if bus:
        old=bus; bus=None
        try: old.shutdown()
        except Exception as e: write(str(e))
        write("CAN disconnected")
    return was_connected
ttk.Button(bar,text="Подключить CAN",command=connect).pack(side="left")
ttk.Button(bar,text="Отключить",command=disconnect).pack(side="left")
keys=ttk.LabelFrame(root,text="Кнопки: удерживайте мышью"); keys.pack(fill="x",padx=10,pady=5)
interval=tk.StringVar(value="20"); hold=tk.StringVar(value="150")
ttk.Label(keys,text="CAN период, мс").grid(row=0,column=0)
ttk.Combobox(keys,textvariable=interval,values=["10","20","50","100"],state="readonly",width=8).grid(row=0,column=1)
ttk.Label(keys,text="Автотест, мс").grid(row=0,column=2)
ttk.Combobox(keys,textvariable=hold,values=["150","500","1000","2000"],state="readonly",width=8).grid(row=0,column=3)
plus=bytes([0,16,0,128,0,0,0,0]); minus=bytes([0,16,0,126,0,0,0,0])
def bind_key(label,row,col,frame):
    b=ttk.Button(keys,text=label); b.grid(row=row,column=col,sticky="ew")
    def down(event):
        stop(); press(*frame()); return "break"
    def up(event):
        release(); return "break"
    b.bind("<ButtonPress-1>",down); b.bind("<ButtonRelease-1>",up)
    b.bind("<Leave>",up)
bind_key("Громкость +",1,0,lambda:(0x3c8,plus))
bind_key("Громкость −",1,1,lambda:(0x3c8,minus))
idx=tk.StringVar(value="1"); val=tk.StringVar(value="01")
ttk.Combobox(keys,textvariable=idx,values=["1","5","4","3","2","0","6"],state="readonly",width=5).grid(row=2,column=0)
ttk.Combobox(keys,textvariable=val,values=["01","02","04","08","10","20","40","80"],state="readonly",width=5).grid(row=2,column=1)
def rawkey():
    d=bytearray(8); d[int(idx.get())]=int(val.get(),16); return 0x4ac,bytes(d)
bind_key("Тест 4AC",2,2,rawkey)
def cycle(n=0):
    global auto
    auto=None
    if not bus:return
    press(0x3c8,[plus,minus][n%2])
    def end():
        global auto
        release(); auto=root.after(500,lambda:cycle(n+1))
    auto=root.after(int(hold.get()),end)
def start():
    stop(); cycle()
ttk.Button(keys,text="Автотест +/−",command=start).grid(row=1,column=2)
ttk.Button(keys,text="Стоп",command=stop).grid(row=1,column=3)
manual=ttk.LabelFrame(root,text="Ручная передача"); manual.pack(fill="x",padx=10,pady=5)
idv=tk.StringVar(value="558"); data=tk.StringVar(value="00 00 41 00 00 00 00 00")
ttk.Entry(manual,textvariable=idv,width=8).pack(side="left")
ttk.Entry(manual,textvariable=data,width=32).pack(side="left")
def manualsend():
    try:
        i=int(idv.get(),16); d=bytes.fromhex(data.get())
        if not 0<=i<=0x7ff or len(d)>8: raise ValueError("Invalid standard CAN frame")
        tx(i,d)
    except Exception as e: write(str(e))
ttk.Button(manual,text="Отправить HEX",command=manualsend).pack(side="left")
u=ttk.Frame(root); u.pack(fill="x",padx=10,pady=5)
port=tk.StringVar(); ports=ttk.Combobox(u,textvariable=port,width=12); ports.pack(side="left")
def refresh(): ports["values"]=[p.device for p in list_ports.comports()]
def uartopen():
    global uart
    if uart: uart.close(); uart=None; return
    try: uart=serial.Serial(port.get(),38400,timeout=0); write("UART connected 38400")
    except Exception as e: write(str(e))
ttk.Button(u,text="COM обновить",command=refresh).pack(side="left")
ttk.Button(u,text="UART подключить / отключить",command=uartopen).pack(side="left")
refresh()
logbar=ttk.Frame(root); logbar.pack(fill="x",padx=10)
def copy_log(all_text=False):
    try:
        value=log.get("1.0","end-1c") if all_text else log.get("sel.first","sel.last")
    except tk.TclError:
        value=log.get("1.0","end-1c")
    if value:
        root.clipboard_clear(); root.clipboard_append(value)
    return "break"
def clear_log():
    log.configure(state="normal"); log.delete("1.0","end"); log.configure(state="disabled")
ttk.Button(logbar,text="Копировать журнал",command=lambda:copy_log(True)).pack(side="left")
ttk.Button(logbar,text="Очистить журнал",command=clear_log).pack(side="left")
def select_log(event=None):
    log.tag_add("sel","1.0","end-1c"); return "break"
log.bind("<Control-c>",lambda e:copy_log())
log.bind("<Control-Insert>",lambda e:copy_log())
log.bind("<Control-a>",select_log)
log.bind("<Button-1>",lambda e:log.focus_set(),add="+")
menu=tk.Menu(log,tearoff=False)
menu.add_command(label="Копировать",command=copy_log)
menu.add_command(label="Копировать всё",command=lambda:copy_log(True))
menu.add_command(label="Выделить всё",command=select_log)
menu.add_command(label="Очистить",command=clear_log)
def log_menu(event):
    try: menu.tk_popup(event.x_root,event.y_root)
    finally: menu.grab_release()
log.bind("<Button-3>",log_menu)
log.pack(fill="both",expand=True,padx=10,pady=5)
def poll():
    global uart
    if bus:
        try:
            for _ in range(32):
                m=bus.recv(timeout=0)
                if m is None: break
                write(f'RX {m.arbitration_id:X} {m.data.hex(" ").upper()}')
        except Exception as e: write(str(e)); disconnect()
    if uart:
        try:
            d=uart.read(4096)
            if d: write("UART RX "+d.hex(" ").upper())
        except Exception as e: write(str(e)); uart.close(); uart=None
    root.after(50,poll)
def close():
    disconnect()
    if uart: uart.close()
    root.destroy()
from firmware_ui import add_firmware_panel
firmware_busy=add_firmware_panel(root,log,write,stop,lambda: uart is not None,lambda: port.get(),lambda: connect(True))
from config_ui import open_config
ttk.Button(bar,text='Настройки STM32',command=lambda:open_config(root,write,firmware_busy,lambda:port.get() if uart else None)).pack(side='left')
def safe_close():
    if firmware_busy(): return
    close()
root.protocol("WM_DELETE_WINDOW",safe_close)
root.bind("<Unmap>",lambda e: stop() if e.widget==root else None)
root.after(50,poll); root.mainloop()
