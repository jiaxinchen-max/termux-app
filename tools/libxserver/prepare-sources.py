#!/usr/bin/env python3
"""Prepare isolated r9 + approved patches + canonical App bridge inputs."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tarfile

SOURCE_SHA = '77a9e1385187353a74e4772382abdc59a338100ed3e22824e52321643b83ccc7'
SOURCE_COMMIT = 'ebf4a76b8e0f24c69a820c1043dc11f9cb92c39b'
parser = argparse.ArgumentParser()
parser.add_argument('--archive', type=Path, required=True)
parser.add_argument('--root', type=Path, required=True)
args = parser.parse_args()
repo = Path(__file__).resolve().parents[2]
if hashlib.sha256(args.archive.read_bytes()).hexdigest() != SOURCE_SHA:
    raise SystemExit('r9 source checksum mismatch')
source = args.root / 'src'
if source.exists():
    raise SystemExit('Refusing to overwrite existing source input; choose a fresh isolated root')
source.mkdir(parents=True)
with tarfile.open(args.archive) as archive:
    archive.extractall(source, filter='data')
(source / ('xserver-' + SOURCE_COMMIT)).rename(source / 'xserver')
subprocess.run(['patch', '--batch', '--fuzz=0', '-p1', '-i',
    str(repo / 'tools/libxserver/patches/0001-libxserver-parity.patch')],
    cwd=source / 'xserver', check=True)
subprocess.run(['patch', '--batch', '--fuzz=0', '-p1', '-i',
    str(repo / 'tools/libxserver/patches/0002-root-capture.patch')],
    cwd=source / 'xserver', check=True)
shutil.copytree(repo / 'termux-render/src/main/cpp', source / 'cpp')
shutil.copy2(repo / 'tools/libxserver/src/window-rpc.c', source / 'xserver/hw/lorie/window-rpc.c')
if (source / 'xserver/hw/lorie/stylus.c').read_bytes() != (repo / 'termux-x11/src/main/cpp/lorie/stylus.c').read_bytes():
    raise SystemExit('Stylus source drift: regenerate the external source patch')
(args.root / 'source-pin.txt').write_text(f'xserver={SOURCE_COMMIT}\narchive_sha256={SOURCE_SHA}\nprotocol=3\n')
print(source)
