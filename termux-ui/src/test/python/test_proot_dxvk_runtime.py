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


if __name__ == '__main__':
    unittest.main()
