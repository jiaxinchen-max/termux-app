#!/usr/bin/env python3
"""Link unchanged production queue/draw/buffer code to a real Android GLES test.

Only local ELF symbol visibility is changed in an out-of-tree object copy. The
test uses the production headers and CMake include configuration (no ABI copies).
Usage: build-queue-color-test.py <CMake-build-dir> <test-output-dir>
"""
import hashlib
import json
from pathlib import Path
import shlex
import struct
import subprocess
import sys

root = Path(__file__).resolve().parents[2]
build, out = map(lambda s: Path(s).resolve(), sys.argv[1:])
out.mkdir(parents=True, exist_ok=True)
entry = next(e for e in json.loads((build / 'compile_commands.json').read_text())
             if e['file'].endswith('/lorie/renderer.c'))
args = shlex.split(entry['command'])
compiler = Path(args[0])
renderer = build / 'CMakeFiles/Xlorie.dir/lorie/renderer.c.o'
buffer = build / 'CMakeFiles/Xlorie.dir/lorie/buffer.c.o'
exposed = out / 'renderer-queue-test.o'
symbols = ['rendererApplyPendingGpuCopiesLocked', 'drawRegion', 'state',
           'buffers', 'addedBuffers', 'bufferLock', 'gpuCopyFbo',
           'vertexShaderSrc', 'fragmentShaderSrc', 'fragmentShaderBgraSrc']
subprocess.run([str(compiler.parent / 'llvm-objcopy'),
                *('--globalize-symbol=' + s for s in symbols),
                str(renderer), str(exposed)], check=True)


def allocated_sections(path):
    data = path.read_bytes()
    assert data[:6] == b'\x7fELF\x02\x01', 'Expected little-endian ELF64'
    table = struct.unpack_from('<Q', data, 40)[0]
    size, count, names_index = struct.unpack_from('<HHH', data, 58)
    sections = [struct.unpack_from('<IIQQQQIIQQ', data, table + i * size)
                for i in range(count)]
    names_section = sections[names_index]
    names = data[names_section[4]:names_section[4] + names_section[5]]
    return {names[s[0]:].split(b'\0', 1)[0].decode():
            hashlib.sha256(data[s[4]:s[4] + s[5]]).hexdigest()
            for s in sections if s[2] & 2 and s[1] != 8}


sections = allocated_sections(renderer)
assert sections == allocated_sections(exposed), 'Production code/data changed'
# Reuse target/sysroot/includes/defines, not the production optimization or output.
flags = []
i = 1
while i < len(args):
    a = args[i]
    if a in ('-include', '-isystem'):
        flags.extend(args[i:i + 2]); i += 2; continue
    if a.startswith(('-I', '-D', '--target=', '--sysroot=')):
        flags.append(a)
    i += 1
wrapped = ['AHardwareBuffer_allocate', 'AHardwareBuffer_release',
           'eglCreateImageKHR', 'eglDestroyImageKHR', 'glGenTextures',
           'glDeleteTextures', 'glGenFramebuffers', 'glDeleteFramebuffers']
command = [str(compiler), *flags, '-std=gnu11', '-O0', '-g',
           '-ffunction-sections', '-fdata-sections', '-Wl,--gc-sections',
           *('-Wl,--wrap=' + s for s in wrapped),
           '-I' + str(root / 'termux-x11/src/main/cpp/lorie'),
           str(root / 'termux-x11/tools/renderer/tests/queue_color_test.c'),
           str(exposed), str(buffer), '-landroid', '-lEGL', '-lGLESv2',
           '-llog', '-o', str(out / 'renderer-queue-color-test')]
subprocess.run(command, cwd=entry['directory'], check=True)
(out / 'production-object-proof.json').write_text(json.dumps({
    'renderer_sha256': hashlib.sha256(renderer.read_bytes()).hexdigest(),
    'buffer_sha256': hashlib.sha256(buffer.read_bytes()).hexdigest(),
    'only_symbol_visibility_changed': True, 'allocated_sections': sections,
    'test_scope': 'Actual production queue consumer, buffer registry/import and draw; '
                  'caller publishes entries; Xorg producers and outer fence not invoked',
}, indent=2) + '\n')
