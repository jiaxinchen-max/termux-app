"""Execute the shipped Zink environment, payload and hardware-probe boundaries."""
from pathlib import Path
import os
import shlex
import signal
import subprocess
import tempfile
import time
import unittest
from zink_fixture import ZINK_ID, VORTEK_ZINK_ID, make_zink_payload, refresh_manifest

ASSETS = Path(__file__).resolve().parents[2] / 'main/assets/local-games'
ZINK = ZINK_ID

class ZinkRuntimeTest(unittest.TestCase):
    def test_cancelled_probe_removes_its_temporary_output(self):
        marker = self.root / 'probe-started'
        script = f'''. {shlex.quote(str(ASSETS / 'zink_runtime.sh'))}
TERMUX_FILES_DIR={shlex.quote(str(self.root))}
probe() {{ sleep 30 & child=$!; touch {shlex.quote(str(marker))}; wait "$child"; }}
zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe
'''
        process = subprocess.Popen(['sh', '-c', script], start_new_session=True,
                                   stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        try:
            deadline = time.monotonic() + 3
            while not marker.exists() and time.monotonic() < deadline:
                time.sleep(.01)
            self.assertTrue(marker.exists())
            os.killpg(process.pid, signal.SIGTERM)
            process.communicate(timeout=3)
            self.assertNotEqual(0, process.returncode)
            self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))
        finally:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.communicate()

    def test_zero_exit_without_a_context_is_classified_before_renderer_matching(self):
        result = self.run_shell('''
probe() { printf '%s\\n' 'glx: failed to create drisw screen' 'failed to load driver: zink' 'name of display: :0'; }
GAMES_GRAPHICS_FAILURE_FILE="$TERMUX_FILES_DIR/graphics.error"
zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe
''', False)
        self.assertIn('zink_context_probe_failed', result.stderr)
        self.assertEqual('zink_context_probe_failed\n', (self.root / 'graphics.error').read_text())
        self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))

    def test_vortek_uses_its_fixed_version_and_lazy_descriptors_only_in_the_child(self):
        result = self.run_shell(f'''
VORTEK_RUNTIME_ENABLED=1
ZINK_DESCRIPTORS=db
zink_activate {VORTEK_ZINK_ID} "$TEST_PAYLOAD" hangover
[ "$ZINK_DESCRIPTORS" = db ]
vortek_client_environment() {{ :; }}
zink_run_client sh -ec '[ "$ZINK_DESCRIPTORS" = lazy ] && [ -z "${{BOX64_LIBGL+x}}" ]'
probe() {{ printf '%s\\n' 'OpenGL renderer string: zink (Vortek (Mali-G78))' 'OpenGL version string: 4.6 Mesa 24.1.7'; }}
zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe
''')
        self.assertIn('component=' + VORTEK_ZINK_ID, result.stdout)
        self.run_shell(f'VORTEK_RUNTIME_ENABLED=1; zink_activate {ZINK_ID} "$TEST_PAYLOAD" box64', False)
        self.run_shell(f'zink_activate {VORTEK_ZINK_ID} "$TEST_PAYLOAD" box64', False)

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / 'usr/tmp').mkdir(parents=True)
        self.payload = self.root / 'client'
        make_zink_payload(self.payload)

    def manifest(self):
        refresh_manifest(self.payload)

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

    def test_mali_is_accepted_only_through_vortek_and_software_is_always_rejected(self):
        for renderer in ('Mali-G78', 'Immortalis-G720', 'Vortek (Mali-G78)', 'Vortek (llvmpipe)'):
            for vortek in (0, 1):
                result = self.run_shell(f'VORTEK_RUNTIME_ENABLED={vortek}\n'
                    'probe() { printf "%s\\n" ' + shlex.quote('OpenGL renderer string: zink (' + renderer + ')')
                    + ' "OpenGL version string: 4.6 Mesa 27.0.0-devel"; }\n'
                    'zink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe', bool(vortek and 'llvmpipe' not in renderer))
                if result.returncode:
                    self.assertIn('zink_hardware_renderer_mismatch', result.stderr)

    def test_graphics_failure_channel_is_whitelisted_first_failure_only_and_task_local(self):
        self.run_shell('''
export GAMES_GRAPHICS_FAILURE_FILE="$TERMUX_FILES_DIR/task-one.error"
graphics_record_failure arbitrary-log-text
[ ! -e "$GAMES_GRAPHICS_FAILURE_FILE" ]
graphics_record_failure zink_context_probe_failed
graphics_record_failure virgl_renderer_mismatch
[ "$(graphics_read_failure "$GAMES_GRAPHICS_FAILURE_FILE")" = zink_context_probe_failed ]
! graphics_read_failure "$TERMUX_FILES_DIR/task-two.error"
printf 'zink_context_probe_failed\nforged\n' > "$GAMES_GRAPHICS_FAILURE_FILE"
! graphics_read_failure "$GAMES_GRAPHICS_FAILURE_FILE"
rm "$GAMES_GRAPHICS_FAILURE_FILE"
ln -s "$TERMUX_FILES_DIR/outside" "$GAMES_GRAPHICS_FAILURE_FILE"
graphics_record_failure zink_selection_required
[ ! -e "$TERMUX_FILES_DIR/outside" ]
! graphics_read_failure "$GAMES_GRAPHICS_FAILURE_FILE"
''')

    def test_failed_context_is_not_reported_as_hardware_success(self):
        result = self.run_shell('probe() { echo no-context >&2; return 8; }\nzink_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe', False)
        self.assertIn('zink_context_probe_failed', result.stderr)
        self.assertIn('no-context', (self.root / 'probe.log').read_text())
        self.assertFalse(list((self.root / 'usr/tmp').glob('.games-zink-probe.*')))

    def test_native_missing_disabled_and_unknown_zink_fail_before_unpack_or_prefix_write(self):
        for driver in ('native-turnip-v6.5', 'custom-turnip-fixture'):
            for selection, error in (('', 'required'), ('disabled', 'invalid'), ('unknown', 'invalid')):
                with self.subTest(driver=driver, selection=selection):
                    result = self.run_shell(f'''
. {shlex.quote(str(ASSETS / 'native_runtime_components.sh'))}
TERMUX_GLIBC_DIR="$TERMUX_FILES_DIR/glibc"
TERMUX_OPT_DIR="$TERMUX_FILES_DIR/opt"
TERMUX_BOX_GRAPHICS_DRIVER={driver}
GAMES_ZINK_COMPONENT_ID={shlex.quote(selection)}
WINEPREFIX="$TERMUX_FILES_DIR/prefix"
native_unpack_archive() {{ exit 88; }}
native_require_custom_receipt() {{ exit 89; }}
apply_native_graphics_component
''', False)
                    self.assertIn('zink_selection_' + error, result.stderr)
                    self.assertFalse((self.root / 'prefix').exists())
                    self.assertFalse((self.root / 'glibc').exists())

if __name__ == '__main__':
    unittest.main()
