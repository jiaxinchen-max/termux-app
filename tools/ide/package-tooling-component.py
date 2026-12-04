#!/usr/bin/env python3
"""Package a remote-built tooling JAR and its corresponding source; never builds or uploads."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / 'third-party/androidide-tooling'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def package(destination, update_pin):
    jar = MODULE / 'build/server/androidide-tooling.jar'
    payload = jar.read_bytes()
    with zipfile.ZipFile(jar) as archive:
        manifest = archive.read('META-INF/MANIFEST.MF').decode().replace('\r\n ', '')
        assert 'Termux-Tooling-Protocol: 1' in manifest
        assert archive.read('META-INF/termux-ide/source-adaptations.json') == (MODULE / 'source-adaptations.json').read_bytes()
        for name in archive.namelist():
            if name.endswith('.class') and int.from_bytes(archive.read(name)[6:8], 'big') > 61:
                raise ValueError('Tooling component requires a newer JVM than JDK17')
    digest = sha(payload)
    destination.mkdir(parents=True, exist_ok=True)
    name = f'androidide-tooling-{digest}.jar'
    (destination / name).write_bytes(payload)
    config = f'tooling-{digest}.properties'
    pin = ('schemaVersion=1\nprotocol=1\nversion=5\n'
           f'url=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/{name}\n'
           f'size={len(payload)}\nsha256={digest}\n')
    (destination / config).write_text(pin)
    spec = importlib.util.spec_from_file_location('remote_component', ROOT / 'tools/ide/remote-component.py')
    remote = importlib.util.module_from_spec(spec); spec.loader.exec_module(remote)
    source = f'androidide-tooling-source-{digest}.zip'
    remote.stage('tooling', destination / source)
    metadata = dict(component=name, bytes=len(payload), sha256=digest, configuration=config,
                    source=source, source_bytes=(destination / source).stat().st_size,
                    source_sha256=sha((destination / source).read_bytes()),
                    pinned_source_files=len(json.loads((MODULE / 'upstream-lock.json').read_text())['files']),
                    source_adaptations_sha256=sha((MODULE / 'source-adaptations.json').read_bytes()),
                    jdk='Corretto17.0.10+7', gradle='8.7', required_sdk='Android SDK platform 34; set ANDROID_HOME')
    (destination / 'tooling-component.json').write_text(json.dumps(metadata, indent=2) + '\n')
    if update_pin:
        (ROOT / 'termux-ui/src/main/assets/ide/tooling/component.properties').write_text(pin)
    print(json.dumps(metadata, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--destination', type=Path, default=MODULE / 'build/delivery')
    parser.add_argument('--update-pin', action='store_true')
    args = parser.parse_args()
    package(args.destination, args.update_pin)
