#!/usr/bin/env python3
"""Package freshly built Xlorie/bridge; retain unchanged r9 Xorg payload files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--root', type=Path, required=True)
args = parser.parse_args()
root = args.root.resolve()
config = Path(__file__).resolve().parent
prefix = Path('data/data/com.termux/files/usr')
baselines = {}
for line in (config / 'baseline-packages.txt').read_text().splitlines():
    name, digest = line.split()
    path = root / 'baseline-packages' / name
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise SystemExit('Baseline package checksum mismatch: ' + name)
    baselines[name] = path
out = root / 'output'
out.mkdir(exist_ok=True)
manifest = {'release': 'libxserver-21.1.16-r13', 'published': False, 'protocol': 3,
    'xserver_source': 'ebf4a76b8e0f24c69a820c1043dc11f9cb92c39b',
    'scope': 'Xlorie and termux-render rebuilt; unrelated Xorg binaries/data preserved from verified r9 package',
    'packages': []}
for package, previous, version in [('xorg-server','21.1.16-9','21.1.16-13'),('termux-render','0.1.0-1','0.3.0')]:
    target = root / 'packaging' / package
    if target.exists():
        raise SystemExit('Refusing to overwrite existing candidate packaging directory: ' + str(target))
    target.parent.mkdir(exist_ok=True)
    subprocess.run(['dpkg-deb', '-R', str(baselines[f'{package}_{previous}_aarch64.deb']), str(target)], check=True)
    dest = target / prefix
    if package == 'xorg-server':
        shutil.copy2(out / 'Xlorie', dest / 'bin/Xlorie')
        (dest / 'bin/Xlorie').chmod(0o755)
        (dest / 'share/libxserver').mkdir(parents=True, exist_ok=True)
        (dest / 'share/libxserver/protocol-version').write_text('3\n')
    else:
        shutil.copy2(root / 'build-render/libtermux-render.so', dest / 'lib/libtermux-render.so')
        for name in ['termux-render-sample', 'termux-render-sample-cpp']:
            shutil.copy2(root / 'build-render' / name, dest / 'bin' / name)
        for path in (root / 'src/cpp/include').glob('*.h'):
            shutil.copy2(path, dest / 'include/termux/render' / path.name)
        shutil.copy2(root / 'build-render/termux-render.pc', dest / 'lib/pkgconfig/termux-render.pc')
        (dest / 'share/termux-render').mkdir(parents=True, exist_ok=True)
        (dest / 'share/termux-render/protocol-version').write_text('3\n')
    strip = os.environ.get('NDK_BIN', '/home/builder/lib/android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/bin') + '/llvm-strip'
    for name in (['bin/Xlorie'] if package == 'xorg-server' else ['lib/libtermux-render.so','bin/termux-render-sample','bin/termux-render-sample-cpp']):
        subprocess.run([strip, '--strip-unneeded', str(dest / name)], check=True)
    control_path = target / 'DEBIAN/control'
    control = control_path.read_text()
    control = re.sub(r'^Version:.*$', 'Version: ' + version, control, flags=re.M)
    if package == 'xorg-server':
        match = re.search(r'^Depends: (.*)$', control, re.M)
        depends = re.sub(r'termux-render(?: \([^)]*\))?', 'termux-render (>= 0.3.0)', match[1])
        if 'termux-render' not in depends: depends += ', termux-render (>= 0.3.0)'
        for dependency in ['libxdmcp', 'libandroid-stub (>= 30-3)']:
            if dependency.split()[0] not in depends: depends += ', ' + dependency
        control = control[:match.start()] + 'Depends: ' + depends + control[match.end():]
    files = [p for p in target.rglob('*') if p.is_file() and not p.is_symlink() and target / 'DEBIAN' not in p.parents]
    installed = sum((p.stat().st_size + 1023)//1024 for p in files)
    control = re.sub(r'^Installed-Size:.*$', f'Installed-Size: {installed}', control, flags=re.M)
    control_path.write_text(control)
    (target / 'DEBIAN/md5sums').write_text(''.join(
        hashlib.md5(p.read_bytes()).hexdigest() + '  ' + p.relative_to(target).as_posix() + '\n' for p in sorted(files)))
    output = out / f'{package}_{version}_aarch64.deb'
    subprocess.run(['dpkg-deb','--root-owner-group','-Zxz','-z9','-b',str(target),str(output)], check=True)
for name in ['libandroid-stub_30-3_aarch64.deb','libepoxy_1.5.10-6_aarch64.deb','libxshmfence_1.3.3-2_aarch64.deb','gl4es_1.1.7.20260927_aarch64.deb']:
    shutil.copy2(baselines[name], out / name)
manifest['inputs'] = {str(p.relative_to(root)): hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted((root / 'src/cpp').rglob('*')) if p.is_file()}
for p in sorted(out.glob('*.deb')):
    manifest['packages'].append({'name':p.name,'size':p.stat().st_size,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()})
manifest['payload_sha256'] = {name:hashlib.sha256((root / 'packaging' / package / prefix / name).read_bytes()).hexdigest() for package,name in [('xorg-server','bin/Xlorie'),('termux-render','lib/libtermux-render.so')]}
(out / 'publication-manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
print(json.dumps(manifest,indent=2))
