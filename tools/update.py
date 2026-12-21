"""CH340 updater for the custom bootloader (Windows/Linux bench tool)."""
import argparse
import pathlib
import time
from image import unpack, crc, get_profile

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

def update(port, package, pause=time.sleep, progress=print, confirm_legacy=None, confirm_profile_change=None):
    app=unpack(package)
    profile=get_profile(app)
    expected=f"TARGET F103C8 {profile:08X}"
    def require_target():
        send(port,"TARGET")
        actual=response(port,lambda s:s.startswith("TARGET "))
        if actual!=expected:
            raise UpdateError("Firmware is for a different vehicle/adapter profile")
    info=hello(port)
    progress(info)
    legacy_allowed=(info in
                    ("APP F103C8 0.1.0","APP F103C8 0.1.1","APP F103C8 0.2.0","BOOT F103C8 1")
                    and confirm_legacy==f"{profile:08X}")
    if info.startswith("APP "):
        try:
            send(port,"TARGET")
            actual=response(port,lambda s:s.startswith("TARGET "))
            if actual!=expected:
                import re
                if not re.fullmatch(r"TARGET F103C8 [1-9A-F][0-9A-F]{7}",actual) or confirm_profile_change!=actual.split()[2]:
                    raise UpdateError("Firmware is for a different vehicle/adapter profile; explicit change confirmation required")
                progress(f"WARNING: Changing profile {actual.split()[2]} to {profile:08X}; bench only")
        except UpdateError as e:
            if str(e)!="ERR COMMAND" or not legacy_allowed: raise
        transact(port,"BOOT F103C8","OK RESET")
        pause(.5)
        if hello(port)!="BOOT F103C8 1":
            raise UpdateError("Device did not enter bootloader")
    elif not legacy_allowed:
        raise UpdateError("Target unavailable in boot v1; manual original-profile recovery confirmation required")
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
    require_target()
    progress(result)
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port",required=True)
    parser.add_argument("firmware",type=pathlib.Path,nargs="?")
    parser.add_argument("--info",action="store_true")
    parser.add_argument("--confirm-profile-change",help="Explicitly confirm the CURRENT 8-hex profile before changing vehicle profile on the bench")
    parser.add_argument("--confirm-legacy-profile",help="Confirm the selected 8-hex profile when current ID is unavailable; bench only; never overrides a reported different ID")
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
                update(port,args.firmware.read_bytes(),confirm_legacy=args.confirm_legacy_profile,confirm_profile_change=args.confirm_profile_change)
    except (OSError,ValueError,serial.SerialException,UpdateError) as err:
        parser.exit(1,f"Update failed: {err}\nIf interrupted, reconnect and restart with the same package.\n")

if __name__=="__main__":
    main()
