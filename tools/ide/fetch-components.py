#!/usr/bin/env python3
"""Fetch SHA-pinned published IDE components for host tests; never compiles."""
import hashlib
import os
import pathlib
import tempfile
import re
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]


def properties(path):
    return dict(line.split('=', 1) for line in path.read_text().splitlines()
                if '=' in line and not line.startswith('#'))


def valid(path, pin, protocol):
    if not path.is_file() or path.stat().st_size != int(pin['size']):
        return False
    if hashlib.sha256(path.read_bytes()).hexdigest() != pin['sha256']:
        return False
    with zipfile.ZipFile(path) as archive:
        manifest = archive.read('META-INF/MANIFEST.MF').decode().replace('\r\n ', '')
        return protocol + ': 1' in manifest and ('toolingSha256' not in pin or
            'Termux-Tooling-SHA256: ' + pin['toolingSha256'] in manifest)


def fetch(include_logsender=False, include_resources=False):
    destination = ROOT / 'build/ide-components'
    destination.mkdir(parents=True, exist_ok=True)
    components = [('tooling', 'Termux-Tooling-Protocol'), ('java', 'Termux-Java-Language-Protocol'),
                  ('xml', 'Termux-XML-Language-Protocol')]
    if include_logsender: components.append(('logsender', 'Termux-LogSender-Protocol'))
    if include_resources: components.append(('resources', 'Termux-Resources-Protocol'))
    for name, protocol in components:
        asset = name + '/component.properties'
        pin = properties(ROOT / f'termux-ui/src/main/assets/ide/{asset}')
        if not re.fullmatch('[0-9a-f]{64}', pin['sha256']) or pin.get('schemaVersion') != '1' or pin.get('protocol') != '1':
            raise ValueError('Invalid component pin')
        if not pin['url'].startswith('https://github.com/jiaxinchen-max/termux-app-packages/releases/download/'):
            raise ValueError('Unexpected component source')
        size = int(pin['size'])
        if size < 1 or size > 64 * 1024 * 1024:
            raise ValueError('Invalid component size')
        extension = "aar" if name == "logsender" else "jar"
        target = destination / f"{name}-{pin['sha256']}.{extension}"
        module = {'tooling': 'tooling', 'java': 'java-language', 'xml': 'xml-language', 'logsender': 'logsender', 'resources': 'resource-merger'}[name]
        existing = ROOT / f'third-party/androidide-{module}/build/server/androidide-{module}.jar'
        if name == 'logsender': existing = ROOT / 'third-party/androidide-logsender/build/first.aar'
        if not target.exists() and valid(existing, pin, protocol):
            # Reuse already verified bytes; never invoke a build task to obtain them.
            target.write_bytes(existing.read_bytes())
        if not valid(target, pin, protocol):
            temporary = None
            try:
                with tempfile.NamedTemporaryFile(dir=destination, delete=False) as output:
                    temporary = pathlib.Path(output.name)
                    with urllib.request.urlopen(pin['url'], timeout=60) as response:
                        count = 0
                        while True:
                            data = response.read(32768)
                            if not data:
                                break
                            count += len(data)
                            if count > size:
                                raise ValueError('Component exceeds pinned size')
                            output.write(data)
                if not valid(temporary, pin, protocol):
                    raise ValueError('Component checksum or protocol mismatch')
                os.replace(temporary, target)
            finally:
                if temporary is not None:
                    temporary.unlink(missing_ok=True)
        print(f'{name}: verified {target.stat().st_size} bytes, {pin["sha256"]}')


if __name__ == '__main__':
    import argparse
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--logsender',action='store_true',help='Also fetch the injected Android LogSender AAR for instrumentation tests')
    parser.add_argument('--resources',action='store_true',help='Also fetch the optional resource-merger JVM service for device/SDK checks')
    args=parser.parse_args();fetch(args.logsender,args.resources)
