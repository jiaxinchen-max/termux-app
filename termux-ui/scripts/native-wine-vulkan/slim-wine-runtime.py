#!/usr/bin/env python3
"""Build-time only: slim a trusted Wine tree with full PE runtime-byte checks.

Requires LLVM strip; GNU strip destroys Wine's builtin DOS stub. Never use this
tool on a game prefix or on an installed runtime. Python 3.6+ on the builder.
"""
import argparse
import array
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def debug_section(name):
    return name.startswith(('.debug', '.zdebug')) or name in ('.gnu_debuglink', '.gnu_debugaltlink')


def parse_pe(data):
    def number(fmt, offset):
        require(0 <= offset and offset + struct.calcsize(fmt) <= len(data), 'pe_truncated')
        return struct.unpack_from(fmt, data, offset)

    require(data[:2] == b'MZ', 'pe_dos_header_invalid')
    pe = number('<I', 60)[0]
    require(pe >= 81 and data[pe:pe + 4] == b'PE\0\0', 'pe_signature_invalid')
    machine, count, timestamp, symbols, symbol_count, opt_size, flags = number('<HHIIIHH', pe + 4)
    require(machine in (0x14c, 0x8664) and 0 < count <= 96, 'pe_architecture_invalid')
    opt = pe + 24
    magic = number('<H', opt)[0]
    require((machine, magic) in ((0x14c, 0x10b), (0x8664, 0x20b)), 'pe_optional_magic_invalid')
    directory_offset = 112 if magic == 0x20b else 96
    directory_count = number('<I', opt + directory_offset - 4)[0]
    require(directory_count == 16 and opt_size >= directory_offset + 16 * 8, 'pe_directories_invalid')
    table = opt + opt_size
    require(table + count * 40 <= len(data), 'pe_sections_truncated')
    header_size = number('<I', opt + 60)[0]
    require(table + count * 40 <= header_size <= len(data), 'pe_headers_invalid')
    directories = [number('<II', opt + directory_offset + i * 8) for i in range(16)]
    require(directories[4] == (0, 0), 'signed_pe_not_supported')
    strings = b''
    if symbols:
        end = symbols + symbol_count * 18
        string_size = number('<I', end)[0]
        require(string_size >= 4 and end + string_size <= len(data), 'pe_symbols_invalid')
        strings = data[end:end + string_size]
    else:
        require(symbol_count == 0, 'pe_symbols_invalid')
    sections = {}
    ranges = []
    for i in range(count):
        offset = table + i * 40
        raw_name = data[offset:offset + 8].rstrip(b'\0')
        if raw_name.startswith(b'/'):
            require(raw_name[1:].isdigit(), 'pe_section_name_invalid')
            start = int(raw_name[1:])
            require(4 <= start < len(strings) and b'\0' in strings[start:], 'pe_section_name_invalid')
            raw_name = strings[start:].split(b'\0', 1)[0]
        name = raw_name.decode('ascii')
        virtual_size, rva, size, pointer, reloc, lines, reloc_count, line_count, characteristics = number('<IIIIIIHHI', offset + 8)
        require(name and name not in sections, 'pe_duplicate_section')
        require(not reloc and not lines and not reloc_count and not line_count, 'pe_section_auxiliary_unsupported')
        if size:
            require(pointer >= header_size and pointer + size <= len(data), 'pe_section_bounds_invalid')
            require(all(pointer + size <= lo or pointer >= hi for lo, hi in ranges), 'pe_section_overlap')
            ranges.append((pointer, pointer + size))
        sections[name] = dict(virtual_size=virtual_size, rva=rva, size=size,
                              pointer=pointer, characteristics=characteristics,
                              data=data[pointer:pointer + size] if size else b'')
        if debug_section(name):
            require(not characteristics & 0xa0000000, 'executable_or_writable_debug_section')
            for index, (address, length) in enumerate(directories):
                if index != 6 and length:
                    require(address + length <= rva or address >= rva + max(virtual_size, size),
                            'runtime_directory_in_debug_section')
    return dict(stub=data[:pe], machine=machine, timestamp=timestamp, flags=flags,
                optional=data[opt:table], directory_offset=directory_offset,
                checksum_offset=opt + 64, directories=directories, sections=sections, symbols=symbol_count)


def validate_transform(original, transformed):
    """Reject runtime changes; restore only LLVM's rewritten section-end padding."""
    before, after = parse_pe(original), parse_pe(transformed)
    require(after['symbols'] == 0, 'pe_coff_symbols_remaining')
    for key in ('stub', 'machine', 'timestamp'):
        require(before[key] == after[key], 'pe_' + key + '_changed')
    # These three COFF bits describe stripped line/symbol/debug information only.
    require((before['flags'] ^ after['flags']) & ~0x20c == 0, 'pe_runtime_flags_changed')
    a, b = bytearray(before['optional']), bytearray(after['optional'])
    require(len(a) == len(b), 'pe_optional_size_changed')
    # SizeOfImage/SizeOfHeaders and checksum reflect the new on-disk layout.
    a[56:68] = b[56:68] = b'\0' * 12
    debug = before['directory_offset'] + 6 * 8
    require(after['directories'][6] in (before['directories'][6], (0, 0)), 'pe_debug_directory_changed')
    a[debug:debug + 8] = b[debug:debug + 8] = b'\0' * 8
    require(a == b, 'pe_runtime_optional_header_changed')
    expected = {n: s for n, s in before['sections'].items() if not debug_section(n)}
    require(set(after['sections']) == set(expected), 'pe_runtime_sections_changed')
    output = bytearray(transformed)
    for name, source in expected.items():
        target = after['sections'][name]
        for key in ('virtual_size', 'rva', 'size', 'characteristics'):
            require(source[key] == target[key], 'pe_section_metadata_changed:' + name)
        length = source['virtual_size']
        # LLVM fills executable section padding with INT3. Preserve the original
        # padding too, so every retained section is byte-identical, not just code.
        if 0 < length < source['size'] and source['data'][length:] != target['data'][length:]:
            require(source['data'][:length] == target['data'][:length], 'pe_runtime_bytes_changed:' + name)
            start = target['pointer'] + length
            output[start:target['pointer'] + target['size']] = source['data'][length:]
        else:
            require(source['data'] == target['data'], 'pe_runtime_bytes_changed:' + name)
    final = parse_pe(output)
    for name, source in expected.items():
        require(source['data'] == final['sections'][name]['data'], 'pe_runtime_bytes_changed:' + name)
    alignment = struct.unpack_from('<I', final['optional'], 32)[0]
    require(alignment > 0 and alignment & (alignment - 1) == 0, 'pe_alignment_invalid')
    end = max(s['rva'] + max(s['virtual_size'], s['size']) for s in final['sections'].values())
    image_size = struct.unpack_from('<I', final['optional'], 56)[0]
    require(image_size == (end + alignment - 1) // alignment * alignment, 'pe_image_size_invalid')
    require(len(output) <= len(original), 'pe_size_increased')
    # Padding restoration changes the file checksum LLVM computed. Recalculate
    # the PE optional-header checksum after the final byte modification.
    struct.pack_into('<I', output, final['checksum_offset'], 0)
    words = array.array('H', output + (b'\0' if len(output) % 2 else b''))
    if sys.byteorder != 'little':
        words.byteswap()
    checksum = sum(words)
    while checksum >> 16:
        checksum = (checksum & 0xffff) + (checksum >> 16)
    struct.pack_into('<I', output, final['checksum_offset'], checksum + len(output))
    return bytes(output)


def slim(source, destination, strip_tool, report):
    source = Path(source).resolve(strict=True)
    destination = Path(destination).absolute()
    require(not destination.exists() and not destination.is_symlink(), 'candidate_already_exists')
    require(source not in destination.parents and destination not in source.parents, 'candidate_must_be_isolated')
    require(Path(strip_tool).is_absolute(), 'absolute_llvm_strip_required')
    version = subprocess.check_output([str(strip_tool), '--version'], universal_newlines=True)
    require('LLVM' in version, 'llvm_strip_required')
    shutil.copytree(str(source), str(destination), symlinks=True)
    removed = []
    include = destination / 'include'
    if include.exists():
        require(include.is_dir() and not include.is_symlink(), 'include_directory_invalid')
        removed = [dict(path=str(p.relative_to(destination)), bytes=p.stat().st_size,
                        sha256=digest(p.read_bytes())) for p in sorted(include.rglob('*')) if p.is_file()]
        shutil.rmtree(str(include))
    records = []
    for path in sorted(destination.rglob('*')):
        if not path.is_file() or path.is_symlink():
            continue
        relative = path.relative_to(destination)
        original = (source / relative).read_bytes()
        if original[:2] != b'MZ':
            continue
        # Wine's bitmap .fon resources use the NE container, which also starts
        # with MZ. They are runtime fonts, not PE executables or debug material.
        if len(original) >= 64:
            header = struct.unpack_from('<I', original, 60)[0]
            if original[header:header + 2] == b'NE':
                continue
        info = parse_pe(original)
        debug_bytes = sum(s['size'] for n, s in info['sections'].items() if debug_section(n))
        if not debug_bytes and not info['symbols']:
            continue
        # Strip only a temporary sibling. A failed invocation or validation must
        # never replace this candidate file, let alone the original staged tree.
        with tempfile.TemporaryDirectory(prefix='.pe-slim-', dir=str(destination.parent)) as temporary:
            trial = Path(temporary) / path.name
            trial.write_bytes(original)
            subprocess.check_call([str(strip_tool), '--strip-all', str(trial)])
            output = validate_transform(original, trial.read_bytes())
        path.write_bytes(output)
        records.append(dict(path=str(relative), before=len(original), after=len(output),
                            before_sha256=digest(original), sha256=digest(output),
                            removed_debug_section_bytes=debug_bytes, runtime_sections_identical=True,
                            builtin_marker_preserved=original[64:81] == output[64:81]))
    # Compare every non-PE file as well, and forbid any missing runtime path.
    for path in sorted(source.rglob('*')):
        relative = path.relative_to(source)
        if relative.parts[0] == 'include':
            continue
        target = destination / relative
        if path.is_symlink():
            require(target.is_symlink() and os.readlink(str(path)) == os.readlink(str(target)), 'runtime_link_changed')
        elif path.is_file():
            require(target.is_file() and path.stat().st_mode == target.stat().st_mode, 'runtime_file_or_mode_changed')
            if not any(r['path'] == str(relative) for r in records):
                require(path.read_bytes() == target.read_bytes(), 'runtime_file_changed')
    result = dict(tool=version.strip(), source=str(source), destination=str(destination),
                  pe_files=records, excluded_development_files=removed,
                  before_bytes=sum(p.stat().st_size for p in source.rglob('*') if p.is_file()),
                  after_bytes=sum(p.stat().st_size for p in destination.rglob('*') if p.is_file()))
    Path(report).write_text(json.dumps(result, indent=2) + '\n')
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--destination', type=Path, required=True)
    parser.add_argument('--llvm-strip', type=Path, required=True)
    parser.add_argument('--report', type=Path, required=True)
    args = parser.parse_args()
    result = slim(args.source, args.destination, args.llvm_strip, args.report)
    print(json.dumps({k: result[k] for k in ('before_bytes', 'after_bytes')}))
