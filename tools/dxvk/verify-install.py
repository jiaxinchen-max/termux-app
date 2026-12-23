#!/usr/bin/env python3
"""Exercise a built native bundle through the shipped launcher's real unpack/copy path.

Run where bash and 7z are available. No Wine, Android GPU or existing prefix is used.
Usage: verify-install.py component.tar.xz native_runtime_components.sh
"""
import hashlib
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import tarfile
import tempfile

archive, runtime = (Path(p).resolve(strict=True) for p in sys.argv[1:])
digest = lambda p: hashlib.sha256(p.read_bytes()).hexdigest()
with tempfile.TemporaryDirectory(prefix='dxvk-native-install-') as name:
    root = Path(name)
    usr = root / 'files/usr'
    usr.mkdir(parents=True)
    with tarfile.open(archive) as source:
        for entry in source.getmembers():
            p = Path(entry.name)
            if p.is_absolute() or '..' in p.parts or not (entry.isfile() or entry.isdir()):
                raise ValueError('Unsafe native archive entry')
            dest = usr / p
            if entry.isdir():
                dest.mkdir(parents=True, exist_ok=True)
            else:
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(source.extractfile(entry).read())
    nested = usr / 'glibc/opt/libs/d3d/dxvk-async-1.10.3.7z'
    assert nested.is_file(), 'Launcher input archive missing: ' + str(nested.relative_to(usr))
    prefix = root / 'prefix'
    for arch in ['system32', 'syswow64']:
        (prefix / 'drive_c/windows' / arch).mkdir(parents=True)
    env = dict(os.environ, TERMUX_GLIBC_DIR=str(usr / 'glibc'),
               TERMUX_OPT_DIR=str(usr / 'glibc/opt'), WINEPREFIX=str(prefix),
               TERMUX_BOX_DXWRAPPER='native-dxvk-async-1.10.3')
    command = ['bash', '-c', 'set -eu; . "$1"; apply_native_dx_component', 'verify-dxvk', str(runtime)]
    for _ in range(2):
        subprocess.run(command, env=env, check=True)
    component = usr / 'glibc/components/native-dxvk-async-1.10.3'
    assert (component / '.unpacked').is_file()
    checks = (component / 'SHA256SUMS').read_text().splitlines()
    assert len(checks) == 15
    for line in checks:
        expected, relative = line.split(None, 1)
        assert digest(component / relative) == expected
    dlls = {}
    for arch, machine, d3d9_hash in [
        ('system32', 0x8664, 'de6659c853cce60978a3e067b8456692780412b3f7527e536fe18fe8c51e152d'),
        ('syswow64', 0x014c, '52945367c8c966f152883851e5e0fcd450b1e4864c91b4dfbbecf1ff489f6e0c')]:
        assert len(list((prefix / 'drive_c/windows' / arch).glob('*.dll'))) == 6
        for dll in ['d3d10', 'd3d10_1', 'd3d10core', 'd3d11', 'd3d9', 'dxgi']:
            relative = arch + '/' + dll + '.dll'
            target = prefix / 'drive_c/windows' / relative
            assert target.read_bytes() == (component / relative).read_bytes()
            data = target.read_bytes()
            offset = struct.unpack_from('<I', data, 0x3c)[0]
            assert data[:2] == b'MZ' and data[offset:offset + 4] == b'PE\0\0'
            assert struct.unpack_from('<H', data, offset + 4)[0] == machine
            dlls[relative] = digest(target)
        assert digest(prefix / 'drive_c/windows' / arch / 'd3d9.dll') == d3d9_hash
    print(json.dumps({'status': 'Passed_RealNativeUnpackAndPrefixCopy',
                      'archiveSha256': digest(archive), 'archiveBytes': archive.stat().st_size,
                      'runtimeScriptSha256': digest(runtime), 'activations': 2,
                      'innerHashesChecked': len(checks), 'dlls': dlls,
                      'scope': 'Nested installation/launch payload; not a GPU or game test'}, indent=2))
