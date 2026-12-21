"""Generate artifact names from the compiled profile and version, never a branch name."""
import argparse
import pathlib
import re
from image import get_profile, factory, package

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--boot",type=pathlib.Path,required=True)
    parser.add_argument("--app",type=pathlib.Path,required=True)
    parser.add_argument("--source",type=pathlib.Path,required=True)
    parser.add_argument("--out",type=pathlib.Path,required=True)
    args=parser.parse_args()
    version=re.findall(r'^#define FW_VERSION "([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})"$',args.source.read_text(),re.M)
    if len(version)!=1: raise ValueError("Exactly one firmware version required")
    app=args.app.read_bytes()
    target=f"F103C8-{get_profile(app):08X}-{version[0]}"
    factory_data=factory(args.boot.read_bytes(),app)
    update_data=package(app)
    args.out.mkdir(parents=True,exist_ok=True)
    (args.out/f"factory-{target}.bin").write_bytes(factory_data)
    (args.out/f"Nekovia-CANBUS-{target}.canfw").write_bytes(update_data)
    print(f"Packaged profile {target}")
if __name__=="__main__": main()
