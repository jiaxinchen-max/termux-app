#!/usr/bin/env python3
"""Execute production driver selection and parse hostile/native ELF fixtures."""
import importlib.util
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest

ASSETS = Path(__file__).resolve().parents[1] / 'src/main/assets/local-games'
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'src/test/python'))
from zink_fixture import ZINK_ID, make_zink_payload, write_dependency_loader
spec = importlib.util.spec_from_file_location('turnip', ASSETS / 'validate_turnip_component.py')
turnip = importlib.util.module_from_spec(spec)
spec.loader.exec_module(turnip)
NEW = 'native-turnip-mesa-27.0.0-20261129-r1'
OLD = 'native-turnip-v6.5'
TMP = Path(__file__).resolve().parents[2] / 'build/agent-tmp/wine-vulkan-upgrade/tests'
TMP.mkdir(parents=True, exist_ok=True)


class NativeTurnipTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=TMP)
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        for component in (OLD, NEW):
            base = self.root / 'components' / component
            (base / 'lib').mkdir(parents=True)
            (base / '.unpacked').touch()
            (base / 'lib/libvulkan_freedreno.so').write_bytes(b'selected-library')
            archive = self.root / 'opt/libs/mesa' / (component[7:] + '.7z')
            archive.parent.mkdir(parents=True, exist_ok=True)
            archive.write_bytes(b'catalog-archive')
        self.metadata = self.root / 'components' / NEW / 'lib/vulkan-api-version'
        self.metadata.write_text('1.4.335\n')
        make_zink_payload(self.root / 'components' / ZINK_ID)
        write_dependency_loader(self.root / 'loader')

    def select(self, selection, commands=''):
        return subprocess.run(['sh', '-ec', '. "${1%/*}/zink_runtime.sh"; . "$1"; apply_native_graphics_component; ' + commands,
                               'test', str(ASSETS / 'native_runtime_components.sh')],
                              env=dict(os.environ, TERMUX_GLIBC_DIR=str(self.root),
                                       TERMUX_OPT_DIR=str(self.root / 'opt'),
                                       TERMUX_BOX_GRAPHICS_DRIVER=selection, GAMES_ZINK_COMPONENT_ID=ZINK_ID,
                                       NATIVE_GLIBC_LOADER=str(self.root / 'loader'),
                                       WINEPREFIX=str(self.root / 'prefix')),
                              capture_output=True, text=True)

    def test_switching_versions_updates_same_prefix_without_overwriting_driver(self):
        for component, api in ((NEW, '1.4.335'), (OLD, '1.3.255'), (NEW, '1.4.335')):
            result = self.select(component, 'test "$VK_DRIVER_FILES" = "$VK_ICD_FILENAMES"')
            self.assertEqual(0, result.returncode, result.stderr)
            icd = json.loads((self.root / 'prefix/termux-boxmeta/turnip-icd.json').read_text())['ICD']
            self.assertEqual(api, icd['api_version'])
            self.assertEqual(str(self.root / 'components' / component / 'lib/libvulkan_freedreno.so'), icd['library_path'])
            self.assertIn(component, result.stdout)
            self.assertIn('OpenGL Zink: component=' + ZINK_ID, result.stdout)
        self.assertEqual(b'selected-library', (self.root / 'components' / OLD / 'lib/libvulkan_freedreno.so').read_bytes())

    def test_new_version_requires_metadata(self):
        self.metadata.unlink()
        result = self.select(NEW)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('turnip_api_metadata_missing', result.stderr)
        self.assertFalse((self.root / 'prefix/termux-boxmeta/turnip-icd.json').exists())

    def test_invalid_metadata_never_executes_or_publishes(self):
        marker = self.root / 'executed'
        for value in ('1.4.1;touch ' + str(marker), '1.4.1\n1.3.1', '', '2.0.0', '1.4.1"', '1.4.' + '0' * 20):
            with self.subTest(value=value):
                self.metadata.write_text(value)
                result = self.select(NEW)
                self.assertNotEqual(0, result.returncode)
                self.assertIn('turnip_api_metadata_invalid', result.stderr)
        self.assertFalse(marker.exists())

    def test_symlinked_metadata_is_rejected(self):
        target = self.root / 'untrusted'
        target.write_text('1.4.335')
        self.metadata.unlink()
        self.metadata.symlink_to(target)
        self.assertIn('turnip_api_metadata_invalid', self.select(NEW).stderr)

    def test_missing_selected_library_does_not_load_mesa24(self):
        (self.metadata.parent / 'libvulkan_freedreno.so').unlink()
        result = self.select(NEW)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('turnip_selected_library_missing', result.stderr)

    def test_unknown_driver_is_not_guessed(self):
        self.assertIn('renderer_unsupported', self.select('native-turnip-latest').stderr)


class ElfValidationTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=TMP)
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.binary = self.root / 'libvulkan_freedreno.so'
        for name in ('libc.so.6', 'libz.so.1', 'libandroid.so'):
            (self.root / name).write_bytes(b'system-library-fixture')

    def elf(self, needed=('libc.so.6', 'libz.so.1'), machine=183, runpath=None):
        data = bytearray(1024)
        data[:7] = b'\x7fELF\x02\x01\x01'
        struct.pack_into('<HH', data, 16, 3, machine)
        struct.pack_into('<Q', data, 32, 64)
        struct.pack_into('<HH', data, 54, 56, 2)
        strings = bytearray(b'\0')
        tags = []
        for name in needed:
            tags.append((1, len(strings)))
            strings.extend(name.encode() + b'\0')
        if runpath is not None:
            tags.append((29, len(strings)))
            strings.extend(runpath.encode() + b'\0')
        tags.extend(((5, 512), (10, len(strings)), (0, 0)))
        struct.pack_into('<IIQQQQQQ', data, 64, 1, 4, 0, 0, 0, len(data), len(data), 4096)
        struct.pack_into('<IIQQQQQQ', data, 120, 2, 4, 176, 176, 0, len(tags) * 16, len(tags) * 16, 8)
        for i, tag in enumerate(tags):
            struct.pack_into('<qQ', data, 176 + i * 16, *tag)
        data[512:512 + len(strings)] = strings
        self.binary.write_bytes(data)
        return data

    def test_glibc_shared_library_with_available_dependencies(self):
        self.elf()
        self.assertEqual(['libc.so.6', 'libz.so.1'], turnip.validate(self.binary, self.root))

    def test_bionic_and_wrong_architecture_rejected(self):
        for needed, machine in ((('libc.so',), 183), (('libc.so.6', 'libandroid.so'), 183), (('libc.so.6',), 62)):
            self.elf(needed, machine)
            with self.assertRaises(ValueError):
                turnip.validate(self.binary, self.root)

    def test_missing_or_empty_dependency_rejected(self):
        self.elf()
        (self.root / 'libz.so.1').unlink()
        with self.assertRaisesRegex(ValueError, 'dependency_missing:libz.so.1'):
            turnip.validate(self.binary, self.root)
        (self.root / 'libz.so.1').touch()
        with self.assertRaisesRegex(ValueError, 'dependency_missing:libz.so.1'):
            turnip.validate(self.binary, self.root)

    def test_dependency_path_and_search_path_rejected(self):
        self.elf(('libc.so.6', '/other/libevil.so'))
        with self.assertRaisesRegex(ValueError, 'dependency_name_invalid'):
            turnip.validate(self.binary, self.root)
        self.elf(runpath='/build/host/lib')
        with self.assertRaisesRegex(ValueError, 'search_path_not_supported'):
            turnip.validate(self.binary, self.root)

    def test_truncated_and_out_of_bounds_elf_rejected(self):
        data = self.elf()
        for invalid in (data[:30], data[:200], data[:700]):
            self.binary.write_bytes(invalid)
            with self.assertRaises(ValueError):
                turnip.validate(self.binary, self.root)

    def test_metadata_uses_same_bounded_format_as_selector(self):
        self.elf()
        meta = self.root / 'vulkan-api-version'
        for value in ('1.4.335\n', '1.3.255'):
            meta.write_text(value)
            turnip.validate(self.binary, self.root)
        for value in ('1.4.1\n1.3.1', '1.4.1;id', '1.4.' + '0' * 20):
            meta.write_text(value)
            with self.assertRaisesRegex(ValueError, 'metadata_invalid'):
                turnip.validate(self.binary, self.root)


if __name__ == '__main__':
    unittest.main()
