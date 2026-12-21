"""Shared packaging for the 64 KiB STM32F103C8 target."""
import argparse
import pathlib
import struct
import zlib

BASE = 0x08000000
APP = 0x08002000
META = 0x0800FC00
END = 0x08010000
SETTINGS = 0x0800F400
CAPACITY = SETTINGS - APP
MAGIC = 0x43414E31
PACKAGE_MAGIC = b"CANFW2C8"
HEADER = struct.Struct("<8sIII")  # magic, profile, size, CRC32
PROFILE_MAGIC = b"NEKPRF2!"
DEFAULT_PROFILE = 0x4C520001

def get_profile(app):
    pos = app.find(PROFILE_MAGIC)
    if pos < 0 or pos + 12 > len(app) or app.find(PROFILE_MAGIC, pos+1) >= 0:
        raise ValueError("Missing or ambiguous compiled profile descriptor")
    profile, = struct.unpack_from("<I", app, pos+8)
    if not 0x10000000 <= profile <= 0xFFFFFFFF:
        raise ValueError("Invalid compiled profile")
    return profile

def crc(data):
    return zlib.crc32(data) & 0xFFFFFFFF

def check_app(app):
    if not 8 <= len(app) <= CAPACITY:
        raise ValueError(f"Application size must be 8..{CAPACITY} bytes")
    sp, pc = struct.unpack_from("<II", app)
    if not (0x20000000 < sp <= 0x20005000 and sp % 8 == 0):
        raise ValueError("Invalid initial stack pointer")
    if not (pc & 1 and APP <= (pc & ~1) < APP + len(app)):
        raise ValueError("Reset vector is outside application; link at 0x08002000")

def package(app):
    check_app(app)
    return HEADER.pack(PACKAGE_MAGIC, get_profile(app), len(app), crc(app)) + app

def unpack(data):
    if len(data) < HEADER.size:
        raise ValueError("Truncated package")
    magic, profile, size, checksum = HEADER.unpack_from(data)
    app = data[HEADER.size:]
    if magic != PACKAGE_MAGIC or size != len(app) or crc(app) != checksum:
        raise ValueError("Wrong target, length or CRC32")
    check_app(app)
    if get_profile(app) != profile:
        raise ValueError("Package profile does not match compiled application")
    return app

def factory(boot, app):
    check_app(app)
    if not 8 <= len(boot) <= APP - BASE:
        raise ValueError("Bootloader exceeds its 8 KiB slot")
    sp, pc = struct.unpack_from("<II", boot)
    if not (0x20000000 < sp <= 0x20005000 and sp % 8 == 0 and pc & 1 and BASE <= (pc & ~1) < BASE+len(boot)):
        raise ValueError("Invalid bootloader vector")
    get_profile(app)  # Factory image must carry an application profile descriptor.
    result = bytearray(b"\xff" * (END - BASE))
    result[:len(boot)] = boot
    result[APP-BASE:APP-BASE+len(app)] = app
    struct.pack_into("<III", result, META-BASE, MAGIC, len(app), crc(app))
    return result

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app", type=pathlib.Path, required=True)
    parser.add_argument("--boot", type=pathlib.Path)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    args = parser.parse_args()
    app = args.app.read_bytes()
    data = factory(args.boot.read_bytes(), app) if args.boot else package(app)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(data)
    print(f"{args.out}: {len(data)} bytes; application CRC32={crc(app):08X}")

if __name__ == "__main__":
    main()
