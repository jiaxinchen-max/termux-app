#!/usr/bin/env python3
"""Normalize the pinned Mesa build and its ARM64 non-libc dependency closure."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile

COMPONENT = 'mesa-zink-27.0.0-devel-20261129-r1'
COMMIT = '406c855703729224ee9eb2cbe9334f687167f99d'
VARIANTS = {
    COMPONENT: ('27.0.0-devel', COMMIT, 'https://github.com/lfdevs/mesa-for-android-container'),
    'mesa-zink-vortek-24.1.7-20261228-r1': ('24.1.7', 'c096106587dda93e7d80ebef08a61702556c14a9',
                                         'https://github.com/chaotic-cx/mesa-mirror'),
}
CORE = {'libc.so.6', 'libm.so.6', 'libdl.so.2', 'libpthread.so.0', 'librt.so.1',
        'libresolv.so.2', 'libutil.so.1', 'ld-linux-aarch64.so.1'}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def dynamic(path):
    data = subprocess.check_output(['readelf', '-d', str(path)], text=True)
    return re.findall(r'Shared library: \[(.*?)\]', data)


def package(stage, source, native_xcb_stage, native_xcb_source, output, component=COMPONENT):
    version, commit, source_url = VARIANTS[component]
    if (source / 'VERSION').read_text().strip() != version:
        raise ValueError('source version mismatch')
    if output.exists():
        raise ValueError('output already exists')
    output.mkdir(parents=True)
    lib = output / 'lib'
    lib.mkdir()
    system = Path('/usr/lib/aarch64-linux-gnu')
    stage = stage / 'opt/wine-zink'
    pending = [Path('libGL.so.1'),
               Path('libgbm.so.1'), Path('dri/zink_dri.so'), Path('libvulkan.so.1'),
               Path('libGLX_mesa.so.0'), Path('libEGL_mesa.so.0'), Path('libEGL.so.1'),
               Path('libGLX.so.0'), Path('libOpenGL.so.0'), Path('libGLdispatch.so.0')]
    if component == COMPONENT:
        pending.append(Path('libgallium-27.0.0-devel.so'))
    seen = set()
    origins = {}
    versions = set()
    while pending:
        name = pending.pop(0)
        if str(name) in seen:
            continue
        seen.add(str(name))
        candidate = stage / 'lib' / name
        if not candidate.is_file():
            candidate = system / name
        actual = candidate.resolve(strict=True)
        header = actual.read_bytes()[:20]
        if len(header) != 20 or header[:6] != b'\x7fELF\x02\x01' or header[18:20] != b'\xb7\x00':
            raise ValueError('not ARM64 GLIBC ELF: ' + str(actual))
        needed = dynamic(actual)
        if any(x in needed for x in ('libc.so', 'libandroid.so', 'liblog.so')):
            raise ValueError('Bionic dependency: ' + str(actual))
        target = lib / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(actual, target)
        target.chmod(0o755)
        subprocess.run(['patchelf', '--set-rpath', '$ORIGIN/..' if name.parent != Path('.') else '$ORIGIN', str(target)], check=True)
        origins[str(name)] = str(actual)
        info = subprocess.check_output(['readelf', '-V', str(target)], text=True)
        versions.update(re.findall(r'GLIBC_(\d+\.\d+)', info))
        for dependency in needed:
            if dependency not in CORE:
                pending.append(Path(dependency))
    if any('LLVM' in name for name in seen):
        raise ValueError('unexpected LLVM dependency')
    # Native Termux and PRoot have different X11 socket namespaces. Select the
    # native copy through the loader path; never change the PRoot client.
    native_xcb = native_xcb_stage / 'opt/wine-zink-native-xcb/lib/libxcb.so.1'
    native = output / 'native/lib/libxcb.so.1'
    native.parent.mkdir(parents=True)
    header = native_xcb.read_bytes()[:20]
    if header[:6] != b'\x7fELF\x02\x01' or header[18:20] != b'\xb7\x00':
        raise ValueError('native XCB is not ARM64 ELF')
    socket_prefix = '/data/data/com.termux/files/usr/tmp/.X11-unix/X'
    if socket_prefix.encode() + b'\0' not in native_xcb.read_bytes():
        raise ValueError('native XCB socket adaptation missing')
    if any(name not in CORE and name not in seen for name in dynamic(native_xcb)):
        raise ValueError('native XCB dependency closure incomplete')
    shutil.copyfile(native_xcb.resolve(strict=True), native)
    native.chmod(0o755)
    subprocess.run(['patchelf', '--set-rpath', '$ORIGIN/../../lib', str(native)], check=True)
    versions.update(re.findall(r'GLIBC_(\d+\.\d+)',
        subprocess.check_output(['readelf', '-V', str(native)], text=True)))
    origins['native/lib/libxcb.so.1'] = str(native_xcb)
    licenses = output / 'share/licenses'
    licenses.mkdir(parents=True)
    shutil.copyfile(source / 'docs/license.rst', licenses / 'mesa.txt')
    shutil.copyfile(native_xcb_source / 'COPYING', licenses / 'native-libxcb.txt')
    for origin in sorted(set(origins.values())):
        if str(stage) in origin or str(native_xcb_stage) in origin:
            continue
        result = subprocess.check_output(['dpkg-query', '-S', origin], text=True).strip()
        owner = result.split(': ', 1)[0]
        package_name = owner.split(':', 1)[0]
        copyright_file = Path('/usr/share/doc') / package_name / 'copyright'
        if not copyright_file.is_file():
            raise ValueError('missing dependency license: ' + package_name)
        shutil.copyfile(copyright_file, licenses / (package_name + '.txt'))
    drirc = output / 'share/drirc.d'
    drirc.mkdir()
    drirc_files = ['00-mesa-defaults.conf']
    if component == COMPONENT:
        drirc_files.append('00-zink-defaults.conf')
    for name in drirc_files:
        shutil.copyfile(stage / 'share/drirc.d' / name, drirc / name)
    egl_vendor = output / 'share/glvnd/egl_vendor.d'
    egl_vendor.mkdir(parents=True)
    (egl_vendor / '50_mesa.json').write_text(json.dumps({
        'file_format_version': '1.0.0', 'ICD': {'library_path': 'libEGL_mesa.so.0'}
    }, sort_keys=True) + '\n')
    glibc = max(versions, key=lambda x: tuple(map(int, x.split('.'))))
    properties = dict(componentId=component, architecture='aarch64', libc='glibc',
                      minimumGlibc=glibc, version=version, sourceCommit=commit,
                      source=source_url,
                      galliumDrivers='zink', llvm='disabled', glvnd='enabled', glx='dri', egl='enabled',
                      nativeXcbVersion='1.17.0', nativeXcbSocketPrefix=socket_prefix,
                      nativeXcbSourceSha256='2c69287424c9e2128cb47ffe92171e10417041ec2963bceafb65cb3fcf8f0b85')
    (output / 'share/build.properties').write_text(''.join(f'{k}={v}\n' for k, v in properties.items()))
    files = sorted(p for p in output.rglob('*') if p.is_file())
    (output / 'SHA256SUMS').write_text(''.join(f'{digest(p)}  {p.relative_to(output)}\n' for p in files))
    archive = output.parent / (output.name + '.tar.xz')
    with tarfile.open(archive, 'w:xz', preset=6) as stream:
        for path in sorted(output.rglob('*')):
            info = stream.gettarinfo(str(path), str(path.relative_to(output)))
            info.uid = info.gid = 0
            info.uname = info.gname = ''
            info.mtime = 1795900800
            if path.is_file():
                with path.open('rb') as data:
                    stream.addfile(info, data)
            else:
                stream.addfile(info)
    record = dict(component=component, sourceCommit=commit, minimumGlibc=glibc,
                  size=archive.stat().st_size, sha256=digest(archive), origins=origins,
                  libraries=sorted(seen))
    archive.with_suffix('.json').write_text(json.dumps(record, indent=2) + '\n')
    print(json.dumps({k: v for k, v in record.items() if k != 'origins'}, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--stage', type=Path, required=True)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--native-xcb-stage', type=Path, required=True)
    parser.add_argument('--native-xcb-source', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--component', choices=VARIANTS, default=COMPONENT)
    args = parser.parse_args()
    package(args.stage.resolve(), args.source.resolve(), args.native_xcb_stage.resolve(),
            args.native_xcb_source.resolve(), args.output.resolve(), args.component)
