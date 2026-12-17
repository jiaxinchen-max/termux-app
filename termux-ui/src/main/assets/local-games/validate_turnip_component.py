#!/usr/bin/env python3
"""Validate a native glibc Turnip ELF without executing archive code."""
import pathlib
import re
import struct
import sys


def validate(binary, library_root):
    if pathlib.Path(binary).stat().st_size > 128 * 1024 * 1024:
        raise ValueError('turnip_binary_too_large')
    data = pathlib.Path(binary).read_bytes()
    if len(data) < 64 or data[:7] != b'\x7fELF\x02\x01\x01':
        raise ValueError('turnip_not_elf64_le')
    if struct.unpack_from('<HH', data, 16) != (3, 183):
        raise ValueError('turnip_not_aarch64_shared_library')
    phoff = struct.unpack_from('<Q', data, 32)[0]
    phsize, phnum = struct.unpack_from('<HH', data, 54)
    if phsize != 56 or not 1 <= phnum <= 1024 or phoff + phnum * phsize > len(data):
        raise ValueError('turnip_elf_program_headers_invalid')
    loads, dynamics = [], []
    for i in range(phnum):
        kind, _, offset, vaddr, _, size, _, _ = struct.unpack_from('<IIQQQQQQ', data, phoff + i * phsize)
        if offset + size > len(data):
            raise ValueError('turnip_elf_segment_invalid')
        if kind == 1:
            loads.append((vaddr, size, offset))
        elif kind == 2:
            dynamics.append((offset, size))
    if len(dynamics) != 1:
        raise ValueError('turnip_elf_dynamic_invalid')
    offset, size = dynamics[0]
    tags = []
    terminated = False
    for i in range(offset, offset + size - 15, 16):
        tag, value = struct.unpack_from('<qQ', data, i)
        if tag == 0:
            terminated = True
            break
        tags.append((tag, value))
    if not terminated:
        raise ValueError('turnip_elf_dynamic_unterminated')
    strings = [v for t, v in tags if t == 5]
    lengths = [v for t, v in tags if t == 10]
    if len(strings) != 1 or len(lengths) != 1:
        raise ValueError('turnip_elf_strings_invalid')
    address, length = strings[0], lengths[0]
    segments = [(off + address - start) for start, span, off in loads
                if start <= address and address + length <= start + span]
    if len(segments) != 1:
        raise ValueError('turnip_elf_strings_outside_segment')
    base = segments[0]

    def string(index):
        if index >= length:
            raise ValueError('turnip_elf_string_outside_table')
        end = data.find(b'\0', base + index, base + length)
        if end < 0:
            raise ValueError('turnip_elf_string_unterminated')
        return data[base + index:end].decode('ascii')

    needed = [string(v) for t, v in tags if t == 1]
    if 'libc.so.6' not in needed:
        raise ValueError('turnip_glibc_required_bionic_not_supported')
    for name in needed:
        if not re.fullmatch(r'lib[A-Za-z0-9_+.-]+\.so(?:\.[0-9]+)*', name):
            raise ValueError('turnip_dependency_name_invalid')
        if name in ('libc.so', 'liblog.so', 'libandroid.so', 'libdl.so', 'libm.so'):
            raise ValueError('turnip_bionic_dependency_not_supported')
        target = pathlib.Path(library_root) / name
        if not target.is_file() or target.stat().st_size == 0:
            raise ValueError('turnip_dependency_missing:' + name)
    if any(string(v) for t, v in tags if t in (15, 29)):
        raise ValueError('turnip_library_search_path_not_supported')
    metadata = pathlib.Path(binary).with_name('vulkan-api-version')
    if metadata.exists() or metadata.is_symlink():
        if metadata.is_symlink() or not metadata.is_file() or metadata.stat().st_size > 16:
            raise ValueError('turnip_api_metadata_invalid')
        value = metadata.read_text(encoding='ascii').rstrip('\n')
        if not re.fullmatch(r'1\.[0-4]\.[0-9]{1,5}', value):
            raise ValueError('turnip_api_metadata_invalid')
    return needed


if __name__ == '__main__':
    try:
        dependencies = validate(sys.argv[1], sys.argv[2])
        print('Turnip glibc dependencies: ' + ', '.join(dependencies))
    except (ValueError, OSError, UnicodeError, struct.error, IndexError) as exc:
        print(str(exc), file=sys.stderr)
        sys.exit(64)
