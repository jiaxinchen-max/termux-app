"""Filesystem fixtures for shell selection tests; no native ARM64 code is executed."""
import hashlib

ZINK_ID = 'mesa-zink-27.0.0-devel-20261129-r1'
VORTEK_ZINK_ID = 'mesa-zink-vortek-24.1.7-20261228-r1'


def make_zink_payload(root, component=ZINK_ID):
    elf = bytearray(64)
    elf[:6] = b'\x7fELF\x02\x01'
    elf[18:20] = b'\xb7\0'
    for name in ('lib/libGL.so.1',
                 'lib/dri/zink_dri.so', 'lib/libvulkan.so.1', 'native/lib/libxcb.so.1',
                 'lib/libGLX_mesa.so.0', 'lib/libEGL_mesa.so.0', 'lib/libEGL.so.1',
                 'lib/libGLX.so.0', 'lib/libOpenGL.so.0', 'lib/libGLdispatch.so.0',
                 'share/glvnd/egl_vendor.d/50_mesa.json', 'share/build.properties',
                 'share/licenses/mesa.txt', 'share/licenses/native-libxcb.txt'):
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(elf if '/lib/' in '/' + name or name.startswith('lib/') else b'fixture')
    if component == ZINK_ID:
        (root / 'lib/libgallium-27.0.0-devel.so').write_bytes(elf)
    refresh_manifest(root)


def refresh_manifest(root):
    files = sorted(p for p in root.rglob('*') if p.is_file() and p.name != 'SHA256SUMS')
    (root / 'SHA256SUMS').write_text(''.join(
        f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.relative_to(root)}\n' for p in files))


def write_dependency_loader(path):
    """Only emulate --list; running Wine or any other command still fails the test."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text('''#!/bin/sh
if [ "$#" = 4 ] && [ "$1" = --library-path ] && [ "$3" = --list ] && [ -s "$4" ]; then
    exit 0
fi
echo forbidden-wine-execution >&2
exit 99
''')
    path.chmod(0o700)
