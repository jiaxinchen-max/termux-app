#!/usr/bin/env python3
"""Execute the shipped Native/PRoot DLL switch logic and shared binding parser on host fixtures."""
import base64
import importlib.util
import json
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

PROJECT = Path(__file__).resolve().parents[2]
ASSETS = PROJECT / 'termux-ui/src/main/assets/local-games'
CATALOG = json.loads((PROJECT / 'termux-ui/src/main/assets/termux-app-packages/index-v1.json').read_text())
IDS = [p['id'] for p in CATALOG['packages'] if p['id'].startswith('shared-dxvk-')]


class SharedDxvkShellTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='shared dxvk ')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.prefix = self.root / 'prefix'
        self.glibc = self.root / 'glibc'

    def seed(self, component, marker):
        root = self.glibc / 'components' / component
        for bits in ['x64', 'x32']:
            (root / bits).mkdir(parents=True)
            for dll in ['d3d9', 'd3d11', 'dxgi']:
                (root / bits / (dll + '.dll')).write_text(marker + '-' + bits)
        return root

    def run_native(self, commands):
        return subprocess.run(['sh', '-eu', '-c', '. "$1"\n' + commands,
            'fixture', str(ASSETS / 'native_runtime_components.sh')], text=True,
            capture_output=True, env={**os.environ, 'TERMUX_GLIBC_DIR':str(self.glibc),
                'WINEPREFIX':str(self.prefix)})

    def test_every_catalog_version_installs_both_architectures_and_clears_previous_dlls(self):
        self.assertEqual(19, len(IDS))
        for component in IDS:
            self.seed(component, component)
            result = self.run_native('TERMUX_BOX_DXWRAPPER=' + component + '\napply_native_dx_component')
            self.assertEqual(0, result.returncode, result.stderr)
            for target, bits in [('system32','x64'),('syswow64','x32')]:
                self.assertEqual(component + '-' + bits,
                    (self.prefix / 'drive_c/windows' / target / 'd3d11.dll').read_text())
            (self.prefix / 'drive_c/windows/system32/d3d12.dll').write_text('stale')
            result = self.run_native('TERMUX_BOX_DXWRAPPER=' + component + '\napply_native_dx_component')
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertFalse((self.prefix / 'drive_c/windows/system32/d3d12.dll').exists())

    def test_missing_32_bit_preserves_existing_prefix_and_invalid_id_is_rejected(self):
        component = IDS[0]
        root = self.seed(component, 'new')
        for dll in (root / 'x32').glob('*.dll'):
            dll.unlink()
        existing = self.prefix / 'drive_c/windows/system32/d3d11.dll'
        existing.parent.mkdir(parents=True)
        existing.write_text('old')
        result = self.run_native('TERMUX_BOX_DXWRAPPER=' + component + '\napply_native_dx_component')
        self.assertNotEqual(0, result.returncode)
        self.assertEqual('old', existing.read_text())
        result = self.run_native('TERMUX_BOX_DXWRAPPER=shared-dxvk-9.9\napply_native_dx_component')
        self.assertNotEqual(0, result.returncode)
        self.assertEqual('old', existing.read_text())

    def test_proot_switch_uses_same_64_and_32_bit_payloads(self):
        for component in [IDS[0], next(i for i in IDS if 'gplasync' in i)]:
            root = self.seed(component, component)
            script = '''
. "$ASSET_DIR/proot_dxvk_runtime.sh"
. "$ASSET_DIR/proot_prefix_resources.sh"
RUNTIME_TRANSLATOR=box64
WINE_PACKAGE=rootfs_wine_10.0
LOG_PATH=/dev/null
rootfs_component_host() {
 case "$1" in
  */system32) printf '%s/x64\n' "$PAYLOAD" ;;
  */syswow64) printf '%s/x32\n' "$PAYLOAD" ;;
  *) return 1 ;;
 esac
}
# This fixture checks the selected version and architecture paths. The PE
# validation tests exercise real DLL headers.
proot_dxvk_validate_directory() { printf '%s\n' "$2"; }
wine_resources_publish() { :; }
proot_dx_resources prepare
'''
            result = subprocess.run(['sh', '-eu', '-c', script], text=True, capture_output=True,
                env={**os.environ,'PREFIX_PATH':str(self.prefix),'DX_WRAPPER':component,'PAYLOAD':str(root),'ASSET_DIR':str(ASSETS)})
            self.assertEqual(0,result.returncode,result.stderr)
            self.assertEqual(component+'-x32',(self.prefix/'drive_c/windows/syswow64/d3d11.dll').read_text())
            self.assertEqual(component+'-x64',(self.prefix/'drive_c/windows/system32/d3d11.dll').read_text())

    def test_all_shared_ids_roundtrip_through_real_frozen_binding_parser(self):
        spec = importlib.util.spec_from_file_location('binding_tests', PROJECT/'termux-ui/scripts/test-proot-component-bindings.py')
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        fixture = module.BindingsTest()
        fixture.setUp()
        self.addCleanup(fixture.doCleanups)
        for component in IDS:
            version = fixture.files / 'front/components/install' / component / 'versions/selected'
            version.mkdir(parents=True)
            (version / '.wine-component.properties').write_text(
                'schemaVersion=1\npackageName='+component+'\nversion=1\nsha256='+module.SHA+'\n')
            fields = 'bindingCount=2\n'
            for n, (role,path,target) in enumerate([('DXVK64','x64','system32'),('DXVK32','x32','syswow64')]):
                (version/path).mkdir()
                values=dict(componentId=component,version='1',sha256=module.SHA,versionDirectory=str(version),
                    contentRelativePath=path,guestTarget='/opt/games-runtime/'+component+'/'+target,role=role,revision='1')
                fields+=''.join('binding.'+str(n)+'.'+k+'='+base64.b64encode(v.encode()).decode()+'\n' for k,v in values.items())
            result = fixture.run_fields(fields)
            self.assertEqual(0,result.returncode,result.stderr)
            self.assertIn(str(version/'x32')+':/opt/games-runtime/'+component+'/syswow64',result.stdout)
            self.assertNotEqual(0,fixture.run_fields(fields.replace(base64.b64encode(component.encode()).decode(),base64.b64encode(b'shared-dxvk-9.9').decode())).returncode)


if __name__ == '__main__':
    unittest.main()
