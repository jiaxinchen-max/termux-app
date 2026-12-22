"""Execute the shipped Zink environment, payload and hardware-probe boundaries."""
import hashlib
import os
from pathlib import Path
import shlex
import subprocess
import tempfile
import unittest

ASSETS = Path(__file__).resolve().parents[2] / 'main/assets/local-games'
ZINK = 'mesa-zink-27.0.0-devel-20261129-r1'

class ZinkRuntimeTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / 'usr/tmp').mkdir(parents=True)
        self.payload = self.root / 'client'
        for name in ['lib/libGL.so.1', 'lib/libgallium-27.0.0-devel.so',
                     'lib/dri/zink_dri.so', 'lib/libvulkan.so.1', 'native/lib/libxcb.so.1',
                     'lib/libGLX_mesa.so.0', 'lib/libEGL_mesa.so.0', 'lib/libEGL.so.1',
                     'lib/libGLX.so.0', 'lib/libOpenGL.so.0', 'lib/libGLdispatch.so.0',
                     'share/glvnd/egl_vendor.d/50_mesa.json',
                     'share/build.properties', 'share/licenses/mesa.txt']:
            f = self.payload / name
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_bytes(b'fixture')
        self.manifest()

    def manifest(self):
        files = sorted(p for p in self.payload.rglob('*') if p.is_file() and p.name != 'SHA256SUMS')
        (self.payload / 'SHA256SUMS').write_text(''.join(
            f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.relative_to(self.payload)}\n' for p in files))

    def run_shell(self, body, ok=True, timeout=4):
        header = f'''set -eu
. {shlex.quote(str(ASSETS / 'zink_runtime.sh'))}
TERMUX_FILES_DIR={shlex.quote(str(self.root))}
TEST_PAYLOAD={shlex.quote(str(self.payload))}
TEST_ID={shlex.quote(ZINK)}
'''
        result = subprocess.run(['sh', '-c', header + body], text=True, capture_output=True, timeout=timeout)
        if ok:
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        else:
            self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        return result

    def test_private_client_variables_never_reach_host_and_hangover_has_no_box64(self):
        for translator in ('box64', 'hangover'):
            result = self.run_shell(f'''
zink_clear_environment
export VK_DRIVER_FILES=/selected/turnip.json
zink_activate "$TEST_ID" "$TEST_PAYLOAD" {translator}
[ -z "${{GALLIUM_DRIVER+x}}" ] && [ -z "${{BOX64_LIBGL+x}}" ]
zink_run_client sh -ec '
 [ "$GALLIUM_DRIVER" = zink ]
 [ "$MESA_LOADER_DRIVER_OVERRIDE" = zink ]
 [ "$LIBGL_ALWAYS_SOFTWARE" = 0 ]
 [ "$VK_DRIVER_FILES" = /selected/turnip.json ]
 [ "$LIBGL_DRIVERS_PATH" = "{self.payload}/lib/dri" ]
 [ "$__EGL_VENDOR_LIBRARY_FILENAMES" = "{self.payload}/share/glvnd/egl_vendor.d/50_mesa.json" ]
 {('[ "$BOX64_LIBGL" = "' + str(self.payload) + '/lib/libGL.so.1" ]') if translator == 'box64' else '[ -z "${BOX64_LIBGL+x}" ]'}
 [ -z "${{LD_LIBRARY_PATH+x}}" ]'
[ -z "${{GALLIUM_DRIVER+x}}" ]
''')
            self.assertIn('translator=' + translator, result.stdout)

    def test_mode_change_removes_all_owned_paths_including_previous_component_root(self):
        self.run_shell('''
export GALLIUM_DRIVER=virpipe BOX64_LIBGL=/previous/libGL.so.1 LIBGL_DRIVERS_PATH=/previous/dri
export VK_DRIVER_FILES=/previous/icd LIBGL_KOPPER_DRI2=true NATIVE_GL_LIBRARY_PATH=/previous
zink_activate "$TEST_ID" "$TEST_PAYLOAD" box64
zink_clear_environment
[ "$ZINK_RUNTIME_ENABLED" = 0 ]
for name in GALLIUM_DRIVER BOX64_LIBGL LIBGL_DRIVERS_PATH VK_DRIVER_FILES LIBGL_KOPPER_DRI2 NATIVE_GL_LIBRARY_PATH ZINK_RUNTIME_ROOT ZINK_RUNTIME_TRANSLATOR; do
 eval '[ -z "${'"$name"'+x}" ]'
done
zink_run_client sh -ec '[ -z "${GALLIUM_DRIVER+x}" ]'
''')

    def test_real_manifest_detects_missing_or_corrupt_dependency(self):
        self.run_shell('zink_check_payload "$TEST_PAYLOAD"')
        library = self.payload / 'lib/libvulkan.so.1'
        library.write_bytes(b'damaged')
        self.run_shell('zink_check_payload "$TEST_PAYLOAD"', False)
        library.unlink()
        self.run_shell('zink_check_payload "$TEST_PAYLOAD"', False)

    def test_manifest_path_escape_and_symlink_are_rejected(self):
        manifest = self.payload / 'SHA256SUMS'
        manifest.write_text('a' * 64 + '  lib/../../outside\n')
        self.run_shell('zink_check_payload "$TEST_PAYLOAD"', False)
        self.manifest()
        library = self.payload / 'lib/libGL.so.1'
        library.unlink()
        library.symlink_to(self.payload / 'lib/libvulkan.so.1')
        self.run_shell('zink_check_payload "$TEST_PAYLOAD"', False)

    def test_probe_requires_both_zink_and_hardware_gpu_and_cleans_temporary_output(self):
        for renderer, good in [
                ('zink Vulkan 1.4(Adreno (TM) 660 (MESA_TURNIP))', True),
                ('zink (freedreno Adreno 660)', True),
                ('zink (llvmpipe LLVM 20)', False),
                ('zink (lavapipe)', False), ('llvmpipe', False), ('Adreno 660', False)]:
            result = self.run_shell('probe() { printf "%s\\n" ' + shlex.quote('OpenGL renderer string: ' + renderer)
                + ' "OpenGL version string: 4.6 Mesa 27.0.0-devel"; }\n'
                'zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe', good)
            self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))
            if not good:
                self.assertIn('zink_hardware_renderer_mismatch', result.stderr)
            self.assertIn(renderer, (self.root / 'probe.log').read_text())

    def test_matching_gpu_with_guest_mesa_version_is_not_the_selected_client(self):
        result = self.run_shell('''probe() {
 echo 'OpenGL renderer string: zink (Adreno 660)'
 echo 'OpenGL version string: 4.6 Mesa 26.0.8'
}
zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe
''', False)
        self.assertIn('zink_client_version_mismatch', result.stderr)
        self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))

    def test_failed_context_is_not_reported_as_hardware_success(self):
        result = self.run_shell('probe() { echo no-context >&2; return 8; }\nzink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe', False)
        self.assertIn('zink_context_probe_failed', result.stderr)
        self.assertIn('no-context', (self.root / 'probe.log').read_text())
        self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))

    def test_disabled_native_vulkan_does_not_read_zink_payload_or_probe_gl(self):
        self.run_shell(f'''
. {shlex.quote(str(ASSETS / 'native_runtime_components.sh'))}
TERMUX_GLIBC_DIR="$TERMUX_FILES_DIR/glibc"
TERMUX_OPT_DIR="$TERMUX_FILES_DIR/opt"
TERMUX_BOX_GRAPHICS_DRIVER=native-turnip-v6.5
GAMES_ZINK_COMPONENT_ID=disabled
WINEPREFIX="$TERMUX_FILES_DIR/prefix"
NATIVE_TURNIP_ROOT="$TERMUX_GLIBC_DIR/components/$TERMUX_BOX_GRAPHICS_DRIVER"
mkdir -p "$NATIVE_TURNIP_ROOT/lib"
printf fixture > "$NATIVE_TURNIP_ROOT/lib/libvulkan_freedreno.so"
native_unpack_archive() {{ :; }}
zink_check_payload() {{ exit 88; }}
zink_probe_renderer() {{ exit 89; }}
apply_native_graphics_component
[ "$ZINK_RUNTIME_ENABLED" = 0 ] && [ -z "${{BOX64_LIBGL+x}}" ]
''')

if __name__ == '__main__':
    unittest.main()
