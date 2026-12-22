"""Execute the production PE validator and complete custom DXVK import in isolation."""
import hashlib
import os
from pathlib import Path
import shlex
import struct
import subprocess
import tarfile
import tempfile
import unittest

ASSETS = Path(__file__).resolve().parents[2] / 'main/assets/local-games'


def pe(machine):
    data = bytearray(128)
    data[:2] = b'MZ'
    struct.pack_into('<I', data, 60, 64)
    data[64:68] = b'PE\0\0'
    struct.pack_into('<H', data, 68, machine)
    struct.pack_into('<H', data, 86, 0x2000)
    return data


class ProotDxvkRuntimeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def pair(self, name, machine):
        folder = self.root / name
        folder.mkdir(parents=True, exist_ok=True)
        for dll in ('d3d11.dll', 'dxgi.dll', 'd3d9.dll'):
            (folder / dll).write_bytes(pe(machine))
        return folder

    def validate(self, folder, bits, translator, expected):
        command = '. ' + shlex.quote(str(ASSETS / 'proot_dxvk_runtime.sh')) + '\n'
        command += f'proot_dxvk_validate_directory {shlex.quote(str(folder))} {bits} {translator}\n'
        result = subprocess.run(['sh', '-c', command], text=True, capture_output=True, timeout=10)
        if expected:
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual(expected, result.stdout.strip())
        else:
            self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)

    def test_x64_x86_work_with_both_translators(self):
        for name, machine, bits in [('x64', 0x8664, 64), ('x32', 0x14c, 32)]:
            folder = self.pair(name, machine)
            for translator in ('box64', 'hangover'):
                self.validate(folder, bits, translator, 'x64' if bits == 64 else 'x86')

    def test_arm64ec_arm64x_require_hangover(self):
        for machine in (0xa641, 0xa64e):
            folder = self.pair(str(machine), machine)
            self.validate(folder, 64, 'hangover', 'arm64ec')
            self.validate(folder, 64, 'box64', None)

    def test_ordinary_arm64_is_rejected(self):
        self.validate(self.pair('arm64', 0xaa64), 64, 'hangover', None)

    def test_bad_pe_offsets_truncation_and_non_dll_are_rejected(self):
        folder = self.pair('bad', 0x8664)
        for corruption in ('offset', 'truncated', 'signature', 'not_dll'):
            data = pe(0x8664)
            if corruption == 'offset': struct.pack_into('<I', data, 60, 0xffffffff)
            if corruption == 'truncated': data = data[:72]
            if corruption == 'signature': data[64] = 0
            if corruption == 'not_dll': data[87] = 0
            (folder / 'd3d11.dll').write_bytes(data)
            self.validate(folder, 64, 'hangover', None)

    def test_missing_mixed_and_symlinked_dlls_are_rejected(self):
        folder = self.pair('mixed', 0x8664)
        (folder / 'dxgi.dll').unlink()
        self.validate(folder, 64, 'hangover', None)
        (folder / 'dxgi.dll').write_bytes(pe(0x14c))
        self.validate(folder, 64, 'hangover', None)
        target = self.root / 'external.dll'
        target.write_bytes(pe(0x8664))
        (folder / 'dxgi.dll').unlink()
        (folder / 'dxgi.dll').symlink_to(target)
        self.validate(folder, 64, 'hangover', None)

    def import_archive(self, high, low='x32', second_high=None, expected=True):
        content = self.root / 'payload'
        for name, machine in [(high[0], high[1]), (low, 0x14c)] + ([second_high] if second_high else []):
            self.pair('payload/release/' + name, machine)
        front = self.root / 'files/front'
        specs = front / 'runtime/custom-install/specs'
        specs.mkdir(parents=True)
        archive = front / 'payload.tar.gz'
        with tarfile.open(archive, 'w:gz') as output:
            output.add(content / 'release', arcname='release')
        digest = hashlib.sha256(archive.read_bytes()).hexdigest()
        guest = self.root / 'files/usr/var/lib/proot-distro/games-shared-rootfs/rootfs'
        for relative in ('usr/bin/env', 'usr/bin/wine', 'etc/wine-runtime.properties'):
            file = guest / relative
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text('fixture')
            file.chmod(0o700)
        spec = specs / 'import.properties'
        spec.write_text('\n'.join([
            'schemaVersion=1', 'taskId=import', 'kind=dxvk', 'runtimeBackend=rootfs_proot',
            'runtimeTranslator=none', 'componentId=custom-dxvk-probe', 'payloadPath=' + str(archive),
            'payloadKind=dxvk-tree', 'payloadSha256=' + digest,
            'eventsPath=' + str(front / 'events.jsonl'), 'logPath=' + str(front / 'install.log'), '']))
        result = subprocess.run(['sh', str(ASSETS / 'install_custom_rootfs_component.sh'), str(spec)],
                                text=True, capture_output=True, timeout=15)
        package = front / 'components/install/custom-dxvk-probe'
        if expected:
            self.assertEqual(0, result.returncode, result.stdout + result.stderr + (front / 'install.log').read_text())
            active = (package / 'active.properties').read_text()
            self.assertIn('active=1-' + digest, active)
            dest = package / 'versions' / ('1-' + digest)
            for name, machine in [high, (low, 0x14c)] + ([second_high] if second_high else []):
                normalized = 'x32' if name == 'x86' else name
                self.assertEqual(bytes(pe(machine)), (dest / normalized / 'd3d11.dll').read_bytes())
            self.assertTrue((dest / '.wine-component.properties').is_file())
        else:
            self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertFalse((package / 'active.properties').exists())

    def test_import_existing_x64_x86_archive(self):
        self.import_archive(('x64', 0x8664), low='x86')

    def test_import_combined_arm64ec_and_x64_without_losing_either(self):
        self.import_archive(('arm64ec', 0xa641), second_high=('x64', 0x8664))

    def test_import_arm64x_under_arm64ec_name(self):
        self.import_archive(('arm64ec', 0xa64e))

    def test_import_rejects_ordinary_arm64_before_publication(self):
        self.import_archive(('arm64ec', 0xaa64), expected=False)


class HangoverD3dRestorationTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.guest = self.root / 'guest'
        self.prefix = self.root / 'prefix'
        self.sources = {}
        for source, target, machine in [('aarch64-windows', 'system32', 0xaa64),
                                        ('i386-windows', 'syswow64', 0x14c)]:
            folder = self.guest / 'usr/lib/wine' / source
            folder.mkdir(parents=True)
            (self.prefix / 'drive_c/windows' / target).mkdir(parents=True)
            for name in ('wined3d', 'ddraw', 'd3d9', 'd3d11', 'dxgi'):
                blob = bytes(pe(machine)) + b'Wine builtin DLL\0' + name.encode()
                (folder / (name + '.dll')).write_bytes(blob)
                self.sources[target, name] = blob
        self.dxvk_id = 'shared-dxvk-gplasync-2.7.1-1'
        self.dxvk = self.guest / 'opt/games-runtime' / self.dxvk_id
        for target, machine in [('system32', 0x8664), ('syswow64', 0x14c)]:
            folder = self.dxvk / target
            folder.mkdir(parents=True)
            for name in ('d3d9', 'd3d11', 'dxgi'):
                (folder / (name + '.dll')).write_bytes(bytes(pe(machine)) + b'DXVK')
        # Execute the real launcher's entire D3D activation block, including its
        # source prechecks, cleanup, builtin restoration and DXVK overlay.
        launcher = (ASSETS / 'start_rootfs_game.sh').read_text()
        self.activation = 'clear_rootfs_dx_dlls() {' + launcher.split(
            'clear_rootfs_dx_dlls() {', 1)[1].split('\napply_rootfs_game_options', 1)[0]

    def activate(self, wrapper=None, translator='hangover', custom='', expected=True):
        script = f'''set -u
. {shlex.quote(str(ASSETS / 'proot_dxvk_runtime.sh'))}
RUNTIME_TRANSLATOR={shlex.quote(translator)}
SELECTED_CUSTOM_WINE_ROOT={shlex.quote(custom)}
PREFIX_PATH={shlex.quote(str(self.prefix))}
LOG_PATH={shlex.quote(str(self.root / 'launch.log'))}
DX_WRAPPER={shlex.quote(wrapper or self.dxvk_id)}
rootfs_component_host() {{ printf '%s%s\\n' {shlex.quote(str(self.guest))} "$1"; }}
terminal_failure() {{ printf '%s\\n' "$1" >&2; exit 7; }}
''' + self.activation + '\nprintf "%s\\n" "$WINEDLLOVERRIDES"\n'
        result = subprocess.run(['sh', '-c', script], text=True, capture_output=True, timeout=15)
        if expected:
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        else:
            self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        return result

    def target(self, arch, name):
        return self.prefix / 'drive_c/windows' / arch / (name + '.dll')

    def test_dxvk_keeps_same_wine_builtin_dependencies_and_overlays_both_arches(self):
        result = self.activate()
        self.assertIn('ddraw,wined3d=b', result.stdout)
        for arch in ('system32', 'syswow64'):
            for name in ('wined3d', 'ddraw'):
                self.assertEqual(self.sources[arch, name], self.target(arch, name).read_bytes())
            for name in ('d3d9', 'd3d11', 'dxgi'):
                self.assertEqual((self.dxvk / arch / (name + '.dll')).read_bytes(),
                                 self.target(arch, name).read_bytes())

    def test_switch_back_to_builtin_then_dxvk_again(self):
        self.activate()
        self.activate(wrapper='rootfs-wined3d')
        for (arch, name), blob in self.sources.items():
            self.assertEqual(blob, self.target(arch, name).read_bytes())
        self.activate()
        self.assertEqual(self.sources['syswow64', 'wined3d'],
                         self.target('syswow64', 'wined3d').read_bytes())

    def test_invalid_sources_preserve_existing_prefix_before_cleanup(self):
        source = self.guest / 'usr/lib/wine/i386-windows/wined3d.dll'
        valid = source.read_bytes()
        for corruption in ('missing', 'symlink', 'wrong_machine', 'bad_header', 'not_dll'):
            with self.subTest(corruption=corruption):
                if source.exists() or source.is_symlink():
                    source.unlink()
                if corruption == 'symlink':
                    outside = self.root / 'external.dll'
                    outside.write_bytes(valid)
                    source.symlink_to(outside)
                elif corruption == 'wrong_machine':
                    source.write_bytes(pe(0x8664))
                elif corruption == 'bad_header':
                    source.write_bytes(b'broken')
                elif corruption == 'not_dll':
                    data = pe(0x14c)
                    data[87] = 0
                    source.write_bytes(data)
                for arch in ('system32', 'syswow64'):
                    self.target(arch, 'd3d9').write_bytes(b'existing D3D')
                result = self.activate(expected=False)
                self.assertIn('hangover_builtin_d3d_invalid', result.stderr)
                for arch in ('system32', 'syswow64'):
                    self.assertEqual(b'existing D3D', self.target(arch, 'd3d9').read_bytes())

    def test_wrong_arm64_source_is_rejected_before_cleanup(self):
        (self.guest / 'usr/lib/wine/aarch64-windows/d3d11.dll').write_bytes(pe(0x8664))
        self.target('syswow64', 'wined3d').write_bytes(b'keep')
        self.activate(expected=False)
        self.assertEqual(b'keep', self.target('syswow64', 'wined3d').read_bytes())

    def test_selected_custom_wine_is_used_instead_of_builtin_rootfs(self):
        custom = '/opt/custom-wine/custom-wine-selected'
        target = self.guest / custom.lstrip('/')
        target.parent.mkdir(parents=True)
        (self.guest / 'usr').rename(target)
        self.activate(custom=custom)
        self.assertEqual(self.sources['system32', 'wined3d'],
                         self.target('system32', 'wined3d').read_bytes())

    def test_target_symlinks_are_unlinked_without_changing_their_source(self):
        outside = self.root / 'unrelated.dll'
        outside.write_bytes(b'untouched')
        self.target('syswow64', 'wined3d').symlink_to(outside)
        self.activate()
        self.assertFalse(self.target('syswow64', 'wined3d').is_symlink())
        self.assertEqual(b'untouched', outside.read_bytes())

    def test_box64_does_not_require_or_copy_hangover_builtins(self):
        (self.guest / 'usr').rename(self.guest / 'unavailable')
        self.target('syswow64', 'wined3d').write_bytes(b'previous D3D layer')
        self.activate(translator='box64')
        self.assertFalse(self.target('syswow64', 'wined3d').exists())
        self.assertEqual((self.dxvk / 'system32/d3d11.dll').read_bytes(),
                         self.target('system32', 'd3d11').read_bytes())


if __name__ == '__main__':
    unittest.main()
