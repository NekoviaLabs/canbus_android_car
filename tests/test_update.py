import pathlib
import struct
import sys
import unittest
from collections import deque
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/"tools"))
import image
import update

def app_bytes(n=301, profile=image.DEFAULT_PROFILE):
    return struct.pack("<II",0x20005000,image.APP+9)+image.PROFILE_MAGIC+struct.pack("<I",profile)+bytes((x%256 for x in range(n-20)))

class MockPort:
    """Host-protocol simulation, not hardware/bootloader execution."""
    def __init__(self, fail_at=None, boot=False, profile=image.DEFAULT_PROFILE, legacy=False):
        self.lines=deque()
        self.boot=boot
        self.commands=[]
        self.data=bytearray()
        self.fail_at=fail_at
        self.profile=profile
        self.legacy=legacy
    def write(self, data):
        command=data.decode().strip()
        self.commands.append(command)
        parts=command.split()
        if command=="HELLO":
            self.lines.append("BOOT F103C8 1" if self.boot else ("APP F103C8 0.2.0" if self.legacy else "APP F103C8 0.3.0"))
        elif command=="TARGET":
            self.lines.append("ERR COMMAND" if self.legacy or self.boot else f"TARGET F103C8 {self.profile:08X}")
        elif command=="BOOT F103C8":
            self.boot=True
            self.lines.append("OK RESET")
        elif parts[0]=="BEGIN":
            assert self.boot
            self.size=int(parts[2],16); self.crc=int(parts[3],16)
            self.lines.append("OK")
        elif parts[0]=="DATA":
            offset=int(parts[1],16)
            if offset==self.fail_at:
                self.lines.append("ERR WRITE"); return
            assert offset==len(self.data)
            self.data.extend(bytes.fromhex(parts[2])); self.lines.append("OK")
        elif command=="END":
            assert len(self.data)==self.size and image.crc(self.data)==self.crc
            self.lines.append("OK")
        elif command=="RUN":
            self.boot=False; self.legacy=False; self.profile=image.get_profile(self.data); self.lines.append("OK")
        else: raise AssertionError(command)
    def flush(self): pass
    def readline(self): return (self.lines.popleft()+"\n").encode() if self.lines else b""
    def reset_input_buffer(self): self.lines.clear()

class Tests(unittest.TestCase):
    def test_roundtrip(self):
        data=app_bytes()
        self.assertEqual(image.unpack(image.package(data)),data)
    def test_crc_damage(self):
        data=bytearray(image.package(app_bytes())); data[-1]^=1
        with self.assertRaises(ValueError): image.unpack(data)
    def test_wrong_vector(self):
        data=struct.pack("<II",0x20005000,0x08000009)+b"\x00"*24
        with self.assertRaises(ValueError): image.package(data)
    def test_too_large(self):
        with self.assertRaises(ValueError): image.package(app_bytes(image.CAPACITY+1))
    def test_factory(self):
        boot=struct.pack("<II",0x20005000,image.BASE+9)+b"hello"
        app=app_bytes(); data=image.factory(boot,app)
        self.assertEqual(len(data),65536)
        self.assertEqual(data[8192:8192+len(app)],app)
        self.assertEqual(struct.unpack_from("<III",data,image.META-image.BASE),(image.MAGIC,len(app),image.crc(app)))
    def test_update(self):
        port=MockPort()
        data=app_bytes()
        self.assertTrue(update.update(port,image.package(data),lambda _:None,lambda _:None).startswith("APP "))
        self.assertEqual(port.data,data)
        self.assertIn("BOOT F103C8",port.commands)
    def test_recovery(self):
        port=MockPort(boot=True)
        update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_legacy="4C520001")
        self.assertNotIn("BOOT F103C8",port.commands)
    def test_write_failure(self):
        port=MockPort(fail_at=128)
        with self.assertRaises(update.UpdateError):
            update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None)
        self.assertNotIn("END",port.commands)
        self.assertNotIn("RUN",port.commands)
    def test_wrong_profile_no_erase(self):
        port=MockPort(profile=0x4C520002)
        with self.assertRaises(update.UpdateError): update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_legacy="4C520001")
        self.assertNotIn("BOOT F103C8",port.commands)
        self.assertFalse(any(c.startswith("BEGIN") for c in port.commands))
    def test_manual_legacy_migration(self):
        port=MockPort(legacy=True)
        update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_legacy="4C520001")
        self.assertTrue(any(c.startswith("BEGIN") for c in port.commands))
    def test_wrong_profile_even_with_confirmation(self):
        port=MockPort(profile=0x4C520002)
        with self.assertRaises(update.UpdateError): update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_legacy="4C520001")
        self.assertFalse(any(c.startswith("BEGIN") for c in port.commands))
    def test_confirmed_profile_change(self):
        port=MockPort(profile=0x4C520002)
        update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_profile_change="4C520002")
        self.assertEqual(port.profile,image.DEFAULT_PROFILE)
    def test_different_source_profile_rejected(self):
        port=MockPort(profile=0x4C520003)
        with self.assertRaises(update.UpdateError): update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None,confirm_profile_change="4C520002")
        self.assertFalse(any(c.startswith("BEGIN") for c in port.commands))
    def test_header_profile_mismatch(self):
        data=bytearray(image.package(app_bytes()))
        struct.pack_into("<I",data,8,0x4C520002)
        with self.assertRaises(ValueError): image.unpack(data)
    def test_legacy_rejected(self):
        port=MockPort(boot=True,legacy=True)
        with self.assertRaises(update.UpdateError): update.update(port,image.package(app_bytes()),lambda _:None,lambda _:None)
        self.assertFalse(any(c.startswith("BEGIN") for c in port.commands))
    def test_invalid_no_erase(self):
        port=MockPort()
        with self.assertRaises(ValueError):
            update.update(port,b"bad",lambda _:None,lambda _:None)
        self.assertEqual(port.commands,[])

if __name__=="__main__": unittest.main()
