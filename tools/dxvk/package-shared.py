#!/usr/bin/env python3
"""Repack the verified Async float fix for the shared Windows-DLL install contract."""
import gzip
import hashlib
import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tarfile
import tempfile


def package(native, output):
    native, output = Path(native).resolve(strict=True), Path(output).absolute()
    if output.exists():
        raise ValueError('Refusing to overwrite output')
    expected = 'c9cd5f69e6f074dce3f1897b1ad2bdcbe8266b3f62d22050f993273478213b4b'
    if hashlib.sha256(native.read_bytes()).hexdigest() != expected:
        raise ValueError('Input is not the verified published Async float fix')
    with tempfile.TemporaryDirectory(prefix='dxvk-shared-package-') as temporary:
        root = Path(temporary)
        nested = root / 'payload.7z'
        with tarfile.open(native) as archive:
            nested.write_bytes(archive.extractfile(
                './glibc/opt/libs/d3d/dxvk-async-1.10.3.7z').read())
        subprocess.run(['7z', 'x', '-y', '-o' + str(root / 'unpacked'), str(nested)],
                       check=True, stdout=subprocess.DEVNULL)
        unpacked = root / 'unpacked'
        payload = {}
        for line in (unpacked / 'SHA256SUMS').read_text().splitlines():
            digest, name = line.split(None, 1)
            path = unpacked / name
            if path.is_symlink() or not path.resolve().is_relative_to(unpacked):
                raise ValueError('Unsafe payload entry')
            data = path.read_bytes()
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError('Payload hash mismatch: ' + name)
            for original, renamed, machine in [('system32/', 'x64/', 0x8664),
                                                ('syswow64/', 'x32/', 0x14c)]:
                if name.startswith(original):
                    offset = struct.unpack_from('<I', data, 0x3c)[0]
                    if data[:2] != b'MZ' or data[offset:offset + 4] != b'PE\0\0' \
                            or struct.unpack_from('<H', data, offset + 4)[0] != machine:
                        raise ValueError('DLL architecture mismatch: ' + name)
                    name = renamed + name[len(original):]
                    break
            payload[name] = data
        if len([p for p in payload if p.endswith('.dll')]) != 12:
            raise ValueError('Incomplete DXVK payload')
        provenance = json.loads(payload['source-provenance.json'])
        if provenance.get('profile_version') != 'v1.10.3-async-float-r1' \
                or provenance.get('float_fix_applied') is not True:
            raise ValueError('Missing float fix provenance')
        payload['SHA256SUMS'] = ''.join(hashlib.sha256(data).hexdigest() + '  ' + name + '\n'
                                       for name, data in sorted(payload.items())).encode()
        # Deterministic PRoot/upstream layout; no ELF libraries or glibc nested archive.
        with output.open('xb') as destination:
            with gzip.GzipFile(filename='', mode='wb', fileobj=destination, mtime=0) as compressed:
                with tarfile.open(fileobj=compressed, mode='w') as archive:
                    for name, data in sorted(payload.items()):
                        entry = tarfile.TarInfo('dxvk_verteck_1.10.3/' + name)
                        entry.size, entry.mode, entry.mtime = len(data), 0o644, 0
                        archive.addfile(entry, io.BytesIO(data))
        return {'filename': output.name, 'size': output.stat().st_size,
                'sha256': hashlib.sha256(output.read_bytes()).hexdigest(),
                'version': provenance['profile_version'], 'dlls': 12,
                'scope': 'Same verified DLLs repackaged; not a PRoot/Hangover game test'}


if __name__ == '__main__':
    print(json.dumps(package(*sys.argv[1:]), indent=2))
