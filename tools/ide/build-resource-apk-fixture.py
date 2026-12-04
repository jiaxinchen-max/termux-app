#!/usr/bin/env python3
"""SDK-only, test-only, uninstalled resource archive for the inflater feasibility check."""
import argparse
import hashlib
import json
import pathlib
import subprocess
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', required=True, type=pathlib.Path)
    parser.add_argument('--output', required=True, type=pathlib.Path)
    args = parser.parse_args()
    fixture = ROOT / 'tools/ide/fixtures/resource-inflater'
    aapt = args.sdk / 'build-tools/34.0.0/aapt2'
    platform = args.sdk / 'platforms/android-34/android.jar'
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'resource-inflater-files.json').write_text(json.dumps({p.relative_to(fixture / 'res').as_posix(): p.read_text() for p in sorted((fixture / 'res').rglob('*.xml'))}, ensure_ascii=False, indent=2)+'\n')
    apk = args.output.resolve() / 'resource-inflater.apk'
    with tempfile.TemporaryDirectory(prefix='ide-resource-apk-') as temporary:
        flat = pathlib.Path(temporary) / 'compiled.zip'
        subprocess.run([str(aapt), 'compile', '--dir', str(fixture / 'res'), '-o', str(flat)], check=True)
        subprocess.run([str(aapt), 'link', '-I', str(platform), '--manifest', str(fixture / 'AndroidManifest.xml'), '-o', str(apk), str(flat)], check=True)
    with zipfile.ZipFile(apk) as archive:
        if any(name.endswith('.dex') or name.startswith('lib/') for name in archive.namelist()):
            raise ValueError('Resource fixture must have no executable payload')
    print(json.dumps({'apk': str(apk), 'bytes': apk.stat().st_size, 'sha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'unsigned_uninstalled_resources_only': True}, indent=2))


if __name__ == '__main__':
    main()
