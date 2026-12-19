"""CH340 updater for the custom bootloader (Windows/Linux bench tool)."""
import argparse
import pathlib
import time
from image import unpack, crc

class UpdateError(RuntimeError):
    pass

def send(port, command):
    port.write((command+"\n").encode("ascii"))
    port.flush()

def response(port, accept, timeout=5):
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        msg=port.readline().decode("ascii", errors="replace").strip()
        if msg.startswith("ERR "):
            raise UpdateError(msg)
        if accept(msg):
            return msg
    raise UpdateError("Timeout waiting for device")

def transact(port, command, expected="OK", timeout=5):
    send(port,command)
    return response(port,lambda s:s==expected,timeout)

def hello(port):
    port.reset_input_buffer()
    send(port,"HELLO")
    return response(port,lambda s:s.startswith("APP F103C8 ") or s=="BOOT F103C8 1")

def update(port, package, pause=time.sleep, progress=print):
    app=unpack(package)  # Reject corrupt/wrong-layout files before sending anything.
    info=hello(port)
    progress(info)
    if info.startswith("APP "):
        transact(port,"BOOT F103C8","OK RESET")
        pause(.5)
        if hello(port)!="BOOT F103C8 1":
            raise UpdateError("Device did not enter bootloader")
    transact(port,f"BEGIN F103C8 {len(app):X} {crc(app):08X}",timeout=15)
    for offset in range(0,len(app),128):
        transact(port,f"DATA {offset:X} {app[offset:offset+128].hex()}")
        if offset % 4096 == 0:
            progress(f"{offset}/{len(app)} bytes")
    transact(port,"END",timeout=10)
    transact(port,"RUN")
    pause(3.0) # startup window plus application init
    result=hello(port)
    if not result.startswith("APP F103C8 "):
        raise UpdateError("Image verified but application handshake failed")
    progress(result)
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port",required=True)
    parser.add_argument("firmware",type=pathlib.Path,nargs="?")
    parser.add_argument("--info",action="store_true")
    args=parser.parse_args()
    if args.info == bool(args.firmware):
        parser.error("Choose --info or a firmware file")
    import serial
    try:
        # Keep DTR/RTS inactive; exact board auto-reset wiring remains to be confirmed.
        port=serial.Serial(port=None,baudrate=115200,timeout=.2,write_timeout=3)
        port.port=args.port
        port.dtr=False; port.rts=False; port.open()
        with port:
            time.sleep(.2)
            if args.info:
                print(hello(port))
            else:
                update(port,args.firmware.read_bytes())
    except (OSError,ValueError,serial.SerialException,UpdateError) as err:
        parser.exit(1,f"Update failed: {err}\nIf interrupted, reconnect and restart with the same package.\n")

if __name__=="__main__":
    main()
