#!/usr/bin/env python3
"""PE loader-content invariants and the build-time slimming transaction."""
import importlib.util
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('slimmer', HERE / 'native-wine-vulkan/slim-wine-runtime.py')
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


def fixture(arch=0x8664, debug=True, padding=0):
    names = ['.text', '.rdata', '.pdata', '.xdata', '.reloc', '.bss'] + (['.debug'] if debug else [])
    optional_size = 240 if arch == 0x8664 else 224
    directory = 112 if arch == 0x8664 else 96
    data = bytearray(1024 + 512 * sum(n != '.bss' for n in names))
    data[:2] = b'MZ'
    data[64:81] = b'Wine builtin DLL\0'
    struct.pack_into('<I', data, 60, 128)
    data[128:132] = b'PE\0\0'
    struct.pack_into('<HHIIIHH', data, 132, arch, len(names), 123, 0, 0, optional_size, 0x22)
    opt = 152
    struct.pack_into('<H', data, opt, 0x20b if arch == 0x8664 else 0x10b)
    struct.pack_into('<I', data, opt + 16, 4096)
    struct.pack_into('<II', data, opt + 32, 4096, 512)
    struct.pack_into('<II', data, opt + 56, (len(names) + 1) * 4096, 1024)
    struct.pack_into('<I', data, opt + directory - 4, 16)
    for index, rva in ((1, 8192), (3, 12288), (5, 20480)):
        struct.pack_into('<II', data, opt + directory + 8 * index, rva, 16)
    pointer = 1024
    for i, name in enumerate(names):
        header = opt + optional_size + 40 * i
        data[header:header + len(name)] = name.encode()
        size = 0 if name == '.bss' else 512
        flags = 0x60000020 if name == '.text' else 0x40000040
        struct.pack_into('<IIIIIIHHI', data, header + 8, 16, (i + 1) * 4096, size,
                         pointer if size else 0, 0, 0, 0, 0, flags)
        if size:
            data[pointer:pointer + 16] = bytes([i + 1]) * 16
            if name == '.text':
                data[pointer + 16:pointer + 512] = bytes([padding]) * 496
            pointer += size
    return bytes(data)


class PEInvariantsTest(unittest.TestCase):
    def test_both_architectures_preserve_all_runtime_sections_and_padding(self):
        for arch in (0x14c, 0x8664):
            with self.subTest(arch=arch):
                source = fixture(arch)
                output = m.validate_transform(source, fixture(arch, debug=False, padding=0xcc))
                a, b = m.parse_pe(source), m.parse_pe(output)
                self.assertEqual(a['stub'], b['stub'])
                self.assertLess(len(output), len(source))
                for name in ('.text', '.rdata', '.pdata', '.xdata', '.reloc', '.bss'):
                    self.assertEqual(a['sections'][name]['data'], b['sections'][name]['data'])

    def test_builtin_marker_corruption_rejected(self):
        candidate = bytearray(fixture(debug=False)); candidate[64] = 0
        with self.assertRaisesRegex(ValueError, 'stub_changed'):
            m.validate_transform(fixture(), candidate)

    def test_instruction_corruption_rejected_even_with_padding_change(self):
        candidate = bytearray(fixture(debug=False, padding=0xcc)); candidate[1024] ^= 1
        with self.assertRaisesRegex(ValueError, 'runtime_bytes_changed'):
            m.validate_transform(fixture(), candidate)

    def test_import_export_or_unwind_bytes_cannot_change(self):
        for name in ('.rdata', '.pdata', '.xdata', '.reloc'):
            candidate = bytearray(fixture(debug=False))
            pointer = m.parse_pe(candidate)['sections'][name]['pointer']; candidate[pointer] ^= 1
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, 'runtime_bytes_changed'):
                m.validate_transform(fixture(), candidate)

    def test_missing_runtime_section_rejected(self):
        candidate = bytearray(fixture(debug=False))
        offset = 152 + 240 + 2 * 40
        candidate[offset:offset + 8] = b'.other\0\0'
        with self.assertRaisesRegex(ValueError, 'runtime_sections_changed'):
            m.validate_transform(fixture(), candidate)

    def test_data_directory_entrypoint_and_runtime_flags_protected(self):
        for offset in (152 + 112 + 8, 152 + 16, 128 + 22):
            candidate = bytearray(fixture(debug=False)); candidate[offset] ^= 1
            with self.subTest(offset=offset), self.assertRaises(ValueError):
                m.validate_transform(fixture(), candidate)

    def test_wrong_image_size_rejected(self):
        candidate = bytearray(fixture(debug=False)); struct.pack_into('<I', candidate, 152 + 56, 4096)
        with self.assertRaisesRegex(ValueError, 'image_size_invalid'):
            m.validate_transform(fixture(), candidate)

    def test_truncation_signed_input_and_overlapping_sections_rejected(self):
        with self.assertRaises(ValueError):
            m.parse_pe(fixture()[:100])
        signed = bytearray(fixture()); struct.pack_into('<II', signed, 152 + 112 + 4 * 8, 1024, 32)
        with self.assertRaisesRegex(ValueError, 'signed_pe_not_supported'):
            m.parse_pe(signed)
        overlapping = bytearray(fixture()); struct.pack_into('<I', overlapping, 152 + 240 + 40 + 20, 1024)
        with self.assertRaisesRegex(ValueError, 'overlap'):
            m.parse_pe(overlapping)


class SlimTreeTest(unittest.TestCase):
    def test_only_development_files_removed_and_source_untouched(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); source = root / 'source'; source.mkdir()
            (source / 'include').mkdir(); (source / 'include/wine.h').write_text('development header')
            pe = source / 'lib/wine/i386-windows/ntdll.dll'; pe.parent.mkdir(parents=True); pe.write_bytes(fixture(0x14c))
            pe.chmod(0o755)
            for name in ('winepulse.drv', 'font.ttf', 'light.msstyles', 'wfm.exe'):
                (source / name).write_bytes(b'runtime resource')
            bitmap_font = bytearray(132); bitmap_font[:2] = b'MZ'
            struct.pack_into('<I', bitmap_font, 60, 128); bitmap_font[128:132] = b'NE\x05\x01'
            (source / 'bitmap.fon').write_bytes(bitmap_font)
            (source / 'alias').symlink_to('winepulse.drv')
            target = root / 'stripped.pe'; target.write_bytes(fixture(0x14c, debug=False, padding=0xcc))
            tool = root / 'llvm-strip'
            tool.write_text('#!' + sys.executable + '\nimport sys,shutil\n'
                            'if "--version" in sys.argv: print("LLVM fixture tool")\n'
                            'else: shutil.copyfile(' + repr(str(target)) + ',sys.argv[-1])\n')
            tool.chmod(0o755)
            result = m.slim(source, root / 'candidate', tool, root / 'report.json')
            self.assertFalse((root / 'candidate/include').exists())
            self.assertTrue((source / 'include/wine.h').is_file())
            self.assertEqual(pe.read_bytes(), fixture(0x14c))
            self.assertEqual((root / 'candidate/lib/wine/i386-windows/ntdll.dll').stat().st_mode, pe.stat().st_mode)
            self.assertTrue((root / 'candidate/alias').is_symlink())
            for name in ('winepulse.drv', 'font.ttf', 'light.msstyles', 'wfm.exe'):
                self.assertEqual((root / 'candidate' / name).read_bytes(), b'runtime resource')
            self.assertEqual((root / 'candidate/bitmap.fon').read_bytes(), bitmap_font)
            self.assertEqual(len(result['pe_files']), 1)
            self.assertLess(result['after_bytes'], result['before_bytes'])
            self.assertEqual(json.loads((root / 'report.json').read_text())['pe_files'][0]['runtime_sections_identical'], True)

    def test_gnu_strip_rejected_before_copying_tree(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); (root / 'source').mkdir(); tool = root / 'strip'
            tool.write_text('#!/bin/sh\necho "GNU strip"\n'); tool.chmod(0o755)
            with self.assertRaisesRegex(ValueError, 'llvm_strip_required'):
                m.slim(root / 'source', root / 'candidate', tool, root / 'report.json')
            self.assertFalse((root / 'candidate').exists())

    def test_build_rejects_gnu_strip_before_starting_compilation(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); source = root / 'source'; source.mkdir()
            (source / 'VERSION').write_text('Wine version 10.0\n')
            tool = root / 'strip'; tool.write_text('#!/bin/sh\necho "GNU strip"\n'); tool.chmod(0o755)
            result = subprocess.run(['bash', str(HERE / 'native-wine-vulkan/build-wine10.sh'),
                                     str(source), str(root / 'build')],
                                    env=dict(os.environ, WINE_PE_STRIP=str(tool)), capture_output=True, text=True)
            self.assertEqual(result.returncode, 64)
            self.assertIn('LLVM strip required', result.stderr)
            self.assertFalse((root / 'build').exists())


if __name__ == '__main__':
    unittest.main()
