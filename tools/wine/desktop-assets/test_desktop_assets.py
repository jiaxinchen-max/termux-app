#!/usr/bin/env python3
"""Fresh C-drive packaging/restore and launch theme behavior; no old-data migration."""
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import shlex
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[3]
DISTRIBUTION = ROOT / 'distribution/termux-app-packages'
ASSETS = ROOT / 'termux-ui/src/main/assets/local-games'
PREFIXES = DISTRIBUTION / 'native-prefix-assets'


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


builder = module('desktop_builder', Path(__file__).with_name('build.py'))
desktop = builder.desktop
sys.path.insert(0, str(ASSETS))
restore = module('restore_prefix', ASSETS / 'restore_wine_prefix.py')


class DesktopPrefixTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.temp.cleanup)
        cls.base = Path(cls.temp.name)
        cls.inputs = cls.base / 'inputs'
        cls.inputs.mkdir()
        cls.resources = json.loads(desktop.RESOURCES.read_text())
        with tarfile.open(PREFIXES / 'glibc_wine_10.0/delta.tgz') as archive:
            for entry in cls.resources['files']:
                (cls.inputs / entry['name']).write_bytes(archive.extractfile(entry['target']).read())

    def test_all_five_bundles_embed_exact_resources_and_user_shortcuts(self):
        for wine in desktop.SUPPORTED:
            with self.subTest(wine=wine):
                metadata, delta, records, _, _ = builder.load(PREFIXES / wine, wine)
                expected_user = 'steamuser' if 'proton' in wine else 'root'
                self.assertEqual(metadata['windowsUser'], expected_user)
                for entry in self.resources['files']:
                    self.assertEqual(desktop.sha(delta[entry['target']]), entry['sha256'])
                    self.assertEqual(len(delta[entry['target']]), entry['size'])
                    self.assertNotIn('source', records[entry['target']])
                    self.assertNotIn('sourceRoot', records[entry['target']])
                theme = self.resources['files'][1]['target']
                self.assertEqual([name for name in records if name.lower() == theme], [theme])
                paths = metadata['provenance']['desktopResources']['shortcuts']
                for kind, path in paths.items():
                    self.assertIn('/users/' + expected_user + '/', path)
                    self.assertIn('/Desktop/' if kind == 'desktop' else '/Start Menu/Programs/', path)
                    self.assertEqual(desktop.sha(delta[path]), self.resources['shortcutSha256'])
                    self.assertIn(desktop.TARGET.encode('utf-16le'), delta[path])
                for theme in ('light', 'dark'):
                    data = delta['drive_c/windows/termux-desktop-' + theme + '.reg']
                    self.assertEqual(desktop.sha(data), self.resources[theme + 'RegistrySha256'])

    def test_default_theme_and_colors_survive_duplicate_registry_sections(self):
        for wine in desktop.SUPPORTED:
            _, delta, _, _, _ = builder.load(PREFIXES / wine, wine)
            for hive in ('user.reg', 'userdef.reg'):
                registry = delta[hive].decode()
                self.assertEqual(desktop.registry_string(registry, desktop.THEME_KEY, 'DllName'),
                                 r'C:\windows\resources\themes\light\light.msstyles')
                self.assertEqual(desktop.registry_string(registry, desktop.THEME_KEY, 'ThemeActive'), '1')
                self.assertEqual(desktop.registry_string(registry, desktop.COLORS_KEY, 'Window'), '255 255 255')
                self.assertNotIn('"Window"="55 55 55"', registry)
                current = None
                color_values = []
                for line in registry.splitlines():
                    header = desktop.section_name(line)
                    if header is not None:
                        current = header
                    elif current == desktop.COLORS_KEY and line.startswith('"Window"='):
                        color_values.append(line)
                self.assertEqual(color_values, ['"Window"="255 255 255"'])

    def test_index_archive_and_apk_bundle_bindings_match(self):
        index = json.loads((ROOT / 'termux-ui/src/main/assets/termux-app-packages/index-v1.json').read_text())
        self.assertNotIn('native_wine_desktop_assets', [d['id'] for d in index['packages']])
        descriptors = {d['id']: d for d in index['packages']}
        with tempfile.TemporaryDirectory() as work:
            for wine in desktop.SUPPORTED:
                source = PREFIXES / wine
                metadata = json.loads((source / 'bundle.json').read_text())
                self.assertEqual((source / 'bundle.json').read_bytes(),
                                 (ASSETS / 'native-prefix' / wine / 'bundle.json').read_bytes())
                archive = Path(work) / (wine + '.tar.gz')
                details = builder.packager.package(source, archive)
                descriptor = descriptors[metadata['prefixComponentId']]
                self.assertEqual((descriptor['size'], descriptor['sha256']), (details['bytes'], details['sha256']))
                self.assertEqual(descriptor['version'], metadata['prefixComponentVersion'])

    def test_all_five_restore_fresh_and_after_clean_removal_using_production_restorer(self):
        # Immutable runtime files are small stand-ins; real desktop bytes come directly
        # from delta.tgz. This checks the actual copier/source routing, not Wine execution.
        with tempfile.TemporaryDirectory() as work:
            work = Path(work)
            rootfs = work / 'usr/glibc'
            rootfs.mkdir(parents=True)
            for wine in desktop.SUPPORTED:
                metadata, delta, records, _, _ = builder.load(PREFIXES / wine, wine)
                assets = work / ('assets-' + wine)
                shutil.copytree(PREFIXES / wine, assets)
                (assets / '.wine-component.properties').write_text(
                    'schemaVersion=1\npackageName=' + metadata['prefixComponentId'] +
                    '\nversion=' + str(metadata['prefixComponentVersion']) + '\n')
                wine_root = rootfs / wine
                wine_root.mkdir()
                for name in metadata['wineRuntimeFiles']:
                    path = wine_root / name
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(b'runtime fixture')
                for record in records.values():
                    if 'source' in record:
                        path = (wine_root if record['sourceRoot'] == 'wine' else rootfs) / record['source']
                        path.parent.mkdir(parents=True, exist_ok=True)
                        path.write_bytes(b'source fixture')
                destination = work / ('prefix-' + wine)
                for attempt in range(2):
                    with self.subTest(wine=wine, fresh_install=attempt):
                        restore.restore(rootfs, assets, destination, 'a' * 64, 'fixture', wine,
                                        wine_root, 'glibc_termux_box', 'b' * 64)
                        for entry in self.resources['files']:
                            self.assertEqual((destination / entry['target']).read_bytes(),
                                             (self.inputs / entry['name']).read_bytes())
                        for path in metadata['provenance']['desktopResources']['shortcuts'].values():
                            self.assertEqual((destination / path).read_bytes(), desktop.shortcut())
                        self.assertFalse((destination / '.games-runtime/desktop-assets.json').exists())
                        self.assertEqual(os.readlink(destination / 'dosdevices/c:'), '../drive_c')
                        self.assertEqual((destination / 'drive_c/windows/system32/ntdll.dll').read_bytes(), b'source fixture')
                    shutil.rmtree(destination)

    def test_rebuild_is_byte_reproducible_without_another_version_bump(self):
        with tempfile.TemporaryDirectory() as work:
            output = Path(work) / 'rebuilt'
            builder.build(self.inputs, output)
            for wine in desktop.SUPPORTED:
                for name in ('bundle.json', 'manifest.json', 'delta.tgz'):
                    self.assertEqual((PREFIXES / wine / name).read_bytes(),
                                     (output / 'prefix-assets' / wine / name).read_bytes())

    def test_malformed_attachment_rejected_before_records_mutated(self):
        with tempfile.TemporaryDirectory() as work:
            inputs = Path(work)
            for entry in self.resources['files']:
                shutil.copyfile(self.inputs / entry['name'], inputs / entry['name'])
            (inputs / 'light.msstyles').write_bytes(b'invalid theme')
            _, delta, records, _, _ = builder.load(PREFIXES / 'glibc_wine_10.0', 'glibc_wine_10.0')
            before = copy.deepcopy((delta, records))
            with self.assertRaisesRegex(ValueError, 'desktop_attachment_mismatch'):
                desktop.apply(delta, records, inputs)
            self.assertEqual((delta, records), before)

    def test_corrupt_input_bundle_and_unsupported_arch_rejected(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work) / 'bundle'
            shutil.copytree(PREFIXES / 'glibc_wine_10.0', target)
            manifest = target / 'manifest.json'
            manifest.write_text(manifest.read_text() + ' ')
            with self.assertRaisesRegex(ValueError, 'source_bundle_hash_mismatch'):
                builder.load(target, 'glibc_wine_10.0')
            metadata = json.loads((target / 'bundle.json').read_text())
            metadata['peMachine'] = 0xaa64
            (target / 'bundle.json').write_text(json.dumps(metadata))
            with self.assertRaisesRegex(ValueError, 'unsupported_desktop_bundle'):
                builder.load(target, 'glibc_wine_10.0')

    def test_unsafe_windows_shell_folder_rejected(self):
        _, delta, records, _, _ = builder.load(PREFIXES / 'glibc_wine_10.0', 'glibc_wine_10.0')
        delta['user.reg'] = delta['user.reg'].replace(b'C:\\\\users', b'C:\\\\..\\\\users')
        with self.assertRaisesRegex(ValueError, 'desktop_shell_folder_invalid'):
            desktop.apply(delta, records, self.inputs)

    def test_launcher_imports_light_and_dark_from_c_drive(self):
        with tempfile.TemporaryDirectory(prefix='wine prefix ') as work:
            prefix = Path(work)
            windows = prefix / 'drive_c/windows'
            windows.mkdir(parents=True)
            for theme in ('light', 'dark'):
                (windows / ('termux-desktop-' + theme + '.reg')).write_bytes(desktop.theme_reg(theme))
            for theme in ('', 'light', 'dark'):
                env = dict(os.environ, WINEPREFIX=str(prefix), GAMES_WINE_THEME=theme,
                           TERMUX_BOX_WINE_PACKAGE='glibc_wine_10.0')
                code = '. ' + shlex.quote(str(ASSETS / 'native_wine_desktop.sh')) + '\n'
                code += 'run_container_wine() { printf "%s\\n" "$@"; }; apply_native_wine_theme'
                result = subprocess.run(['sh', '-eu', '-c', code], env=env, capture_output=True, text=True)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.splitlines(), ['reg', 'import',
                                 'C:\\windows\\termux-desktop-' + (theme or 'light') + '.reg'])
            code = '. ' + shlex.quote(str(ASSETS / 'native_wine_desktop.sh')) + '\n'
            code += 'run_container_wine() { return 5; }; apply_native_wine_theme'
            result = subprocess.run(['sh', '-eu', '-c', code], env=env, capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn('native_desktop_theme_apply_failed', result.stdout)

    def test_arm_and_custom_wine_do_not_require_desktop_files(self):
        for wine in ('rootfs_hangover_11.16', 'glibc_hangover', 'custom-wine-native'):
            env = dict(os.environ, TERMUX_BOX_WINE_PACKAGE=wine)
            env.pop('GAMES_WINE_THEME', None)
            code = '. ' + shlex.quote(str(ASSETS / 'native_wine_desktop.sh')) + '\n'
            code += 'run_container_wine() { exit 99; }; apply_native_wine_theme'
            result = subprocess.run(['sh', '-eu', '-c', code], env=env, capture_output=True, text=True)
            self.assertEqual(result.returncode, 0, result.stderr)

    def test_full_native_packager_calls_same_desktop_builder(self):
        native = module('native_prefix_packager', DISTRIBUTION / 'package-native-wine-prefix.py')
        def pe(machine):
            data = bytearray(128)
            data[:2] = b'MZ'
            struct.pack_into('<I', data, 60, 64)
            data[64:68] = b'PE\0\0'
            struct.pack_into('<H', data, 68, machine)
            return bytes(data)
        selected = {'bin/wine64': b'loader', 'bin/wineserver': b'server',
                    'lib/wine/x86_64-windows/ntdll.dll': pe(0x8664),
                    'lib/wine/i386-windows/ntdll.dll': pe(0x14c)}
        fonts = {name: b'font' for name in ('share/fonts/NotoSansCJK-Regular.ttc', 'share/fonts/NotoSerifCJK-Regular.ttc')}
        empty_reg = b'Windows Registry Editor Version 5.00\n'
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode='w:xz') as archive:
            info = tarfile.TarInfo('Fonts/marlett.ttf'); info.size = 4
            archive.addfile(info, io.BytesIO(b'font'))
        scripts = {'opt/prefix/' + hive: empty_reg for hive in ('system.reg', 'fix-services.reg', 'user.reg')}
        scripts['opt/prefix/fix-fonts.tar.xz'] = buf.getvalue()
        descriptor = dict(id='glibc_wine_10.0', version=1, sha256='d' * 64)
        dependency = dict(sha256='f' * 64)
        with tempfile.TemporaryDirectory() as work:
            output = Path(work) / 'result'
            with patch.object(native, 'archive_files', side_effect=[selected, fonts, scripts, {}]):
                metadata = native.build(DISTRIBUTION / 'prefix-assets/prefix-wine10-wow64',
                    None, descriptor, None, dependency, output, None, dependency, None, dependency,
                    self.inputs, prefix_component_version=3)
            _, delta, records, _, _ = builder.load(output, 'glibc_wine_10.0')
            self.assertIn('desktopResources', metadata['provenance'])
            for entry in self.resources['files']:
                self.assertEqual(desktop.sha(delta[entry['target']]), entry['sha256'])
                self.assertNotIn('source', records[entry['target']])


if __name__ == '__main__':
    unittest.main(verbosity=2)
