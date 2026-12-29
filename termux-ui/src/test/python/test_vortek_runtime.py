"""Execute Vortek's payload admission, namespace and renderer failure boundaries."""
from pathlib import Path
import hashlib
import os
import shlex
import signal
import socket
import subprocess
import tempfile
import time
import unittest
from zink_fixture import VORTEK_ZINK_ID as ZINK_ID, make_zink_payload, write_dependency_loader

ASSETS = Path(__file__).resolve().parents[2] / 'main/assets/local-games'
ID = 'shared-vortek-client-r4'

class VortekRuntimeTest(unittest.TestCase):
    def test_native_probe_owns_its_display_without_profile_override(self):
        source = (ASSETS / 'start_termux_box_game.sh').read_text()
        function = source[source.index('native_probe_vortek() {'):]
        function = function[:function.index('\n    }') + 6]
        body = function + r'''
TERMUX_BOX_DXWRAPPER=dxvk_verteck_1.10.3
NATIVE_GLIBC_LOADER=/selected/loader
NATIVE_GL_LIBRARY_PATH=/selected/lib
VORTEK_RUNTIME_HOST_ROOT=/selected/vortek
vortek_probe_option() { printf '%s' --zink; }
zink_run_client() {
    test "$DISPLAY" = :0 || exit 92
    test "$1" = timeout && test "$2" = 20 || exit 93
    test "$5" = /selected/lib && test "$6" = /selected/vortek/bin/vortek-probe || exit 94
    test "$7" = --zink || exit 95
    sh -c 'test "$DISPLAY" = :0' || exit 96
}
unset DISPLAY
native_probe_vortek
DISPLAY=:99; export DISPLAY
native_probe_vortek
test "$DISPLAY" = :99
'''
        result = subprocess.run(['sh', '-ec', body], capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_cancelled_probe_removes_its_temporary_output(self):
        sock = socket.socket(socket.AF_UNIX)
        sock.bind(str(self.root / 'broker'))
        self.addCleanup(sock.close)
        marker = self.root / 'probe-started'
        script = f'''. {shlex.quote(str(ASSETS / 'vortek_runtime.sh'))}
TERMUX_FILES_DIR={shlex.quote(str(self.root))}
TERMUX_VULKAN_BROKER_SOCKET={shlex.quote(str(self.root / 'broker'))}
probe() {{ sleep 30 & child=$!; touch {shlex.quote(str(marker))}; wait "$child"; }}
vortek_probe_renderer "$TERMUX_FILES_DIR/probe.log" probe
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
            self.assertFalse(list((self.root / 'usr/tmp').glob('.games-vortek-probe.*')))
        finally:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.communicate()

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / 'usr/tmp').mkdir(parents=True)
        self.payload = self.root / 'client'
        for name in ('lib/libvulkan_vortek.so', 'bin/vortek-probe'):
            path = self.payload / name
            path.parent.mkdir(parents=True, exist_ok=True)
            elf = bytearray(64)
            elf[:6] = bytes.fromhex('7f454c460201')
            elf[18:20] = bytes.fromhex('b700')
            path.write_bytes(elf)
        (self.payload / 'LICENSE').write_text('LGPL-2.1')
        (self.payload / 'build.properties').write_text('commit=b1730c5def9b575672e671aee11d79ae7adc63d1\nprotocol=termux-v1\nclientRevision=4\nloaderInterface=5\narchitecture=aarch64\nlibc=glibc\n')
        self.manifest()

    def manifest(self):
        (self.payload / 'SHA256SUMS').write_text(''.join(
            hashlib.sha256((self.payload / n).read_bytes()).hexdigest() + '  ' + n + '\n'
            for n in ('lib/libvulkan_vortek.so', 'bin/vortek-probe', 'build.properties', 'LICENSE')))

    def run_shell(self, body, ok=True):
        header = f'''set -eu
. {shlex.quote(str(ASSETS / 'zink_runtime.sh'))}
. {shlex.quote(str(ASSETS / 'vortek_runtime.sh'))}
TERMUX_FILES_DIR={shlex.quote(str(self.root))}
PAYLOAD={shlex.quote(str(self.payload))}
'''
        result = subprocess.run(['sh', '-c', header + body], capture_output=True, text=True, timeout=4)
        self.assertEqual(ok, result.returncode == 0, result.stdout + result.stderr)
        return result

    def test_integrity_and_abi_are_required_even_with_refreshed_manifest(self):
        self.run_shell('vortek_check_payload "$PAYLOAD"')
        lib = self.payload / 'lib/libvulkan_vortek.so'
        lib.write_bytes(lib.read_bytes() + b'tampered')
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)
        elf = bytearray(lib.read_bytes()); elf[18] = 62; lib.write_bytes(elf)
        self.manifest()
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)

    def test_manifest_links_missing_files_duplicate_and_protocol_are_rejected(self):
        sums = self.payload / 'SHA256SUMS'
        good = sums.read_text()
        sums.write_text(good + good.splitlines()[0] + '\n')
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)
        sums.write_text(good.replace('bin/vortek-probe', '../outside'))
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)
        sums.write_text(good)
        extra = self.payload / 'unlisted'
        extra.write_text('unlisted')
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)
        extra.unlink()
        metadata = self.payload / 'build.properties'
        metadata.write_text(metadata.read_text().replace('termux-v1', 'latest'))
        self.manifest()
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)
        lib = self.payload / 'lib/libvulkan_vortek.so'; lib.unlink(); lib.symlink_to(self.payload / 'bin/vortek-probe')
        self.run_shell('vortek_check_payload "$PAYLOAD"', False)

    def test_child_socket_translation_and_switch_cleanup_leave_host_unchanged(self):
        self.run_shell('''
export TERMUX_VULKAN_BROKER_SOCKET=/host/tmp/.vortek/V0
VORTEK_RUNTIME_ENABLED=1
VORTEK_RUNTIME_CLIENT_SOCKET=/tmp/.vortek/V0
zink_run_client sh -ec '[ "$TERMUX_VULKAN_BROKER_SOCKET" = /tmp/.vortek/V0 ]'
[ "$TERMUX_VULKAN_BROKER_SOCKET" = /host/tmp/.vortek/V0 ]
zink_clear_environment
[ "${VORTEK_RUNTIME_ENABLED:-0}" = 0 ]
[ -z "${VORTEK_RUNTIME_CLIENT_SOCKET+x}" ]
[ "$TERMUX_VULKAN_BROKER_SOCKET" = /host/tmp/.vortek/V0 ]
''')

    def test_native_configures_zink_with_vortek_icd_and_preserves_host_socket(self):
        components = self.root / 'glibc/components'
        import shutil
        shutil.copytree(self.payload, components / ID)
        make_zink_payload(components / ZINK_ID, ZINK_ID)
        loader = self.root / 'loader'
        write_dependency_loader(loader)
        self.run_shell(f'''
. {shlex.quote(str(ASSETS / 'native_runtime_components.sh'))}
TERMUX_GLIBC_DIR="$TERMUX_FILES_DIR/glibc"
TERMUX_OPT_DIR="$TERMUX_FILES_DIR/opt"
TERMUX_BOX_GRAPHICS_DRIVER={ID}
TERMUX_BOX_DXWRAPPER=shared-dxvk-verteck-1.10.3
GAMES_ZINK_COMPONENT_ID={ZINK_ID}
NATIVE_GLIBC_LOADER="$TERMUX_FILES_DIR/loader"
WINEPREFIX="$TERMUX_FILES_DIR/prefix"
mkdir -p "$WINEPREFIX"
X_SERVER_BACKEND=legacy
export TERMUX_VULKAN_BROKER_SOCKET=/host/broker
apply_native_graphics_component
[ "$VORTEK_RUNTIME_ENABLED" = 1 ]
[ "$ZINK_RUNTIME_ENABLED" = 1 ]
[ "$VK_DRIVER_FILES" = "$WINEPREFIX/termux-boxmeta/vortek-icd.json" ]
case "$NATIVE_GL_LIBRARY_PATH" in *{ZINK_ID}/native/lib:*{ZINK_ID}/lib:*{ID}/lib:*) ;; *) exit 1 ;; esac
zink_run_client sh -ec '[ "$GALLIUM_DRIVER" = zink ] && [ "$TERMUX_VULKAN_BROKER_SOCKET" = /host/broker ]'
[ -z "${{GALLIUM_DRIVER+x}}" ]
''')

    def test_proot_binds_zink_without_native_xcb_and_hangover_never_sets_box64_libgl(self):
        make_zink_payload(self.root / 'zink', ZINK_ID)
        for translator in ('box64', 'hangover'):
            self.run_shell(f'''
GRAPHICS_DRIVER={ID}
DX_WRAPPER=shared-dxvk-verteck-1.10.3
GAMES_ZINK_COMPONENT_ID={ZINK_ID}
PROOT_BINDING_ROLES=' VORTEK ZINK '
RUNTIME_TRANSLATOR={translator}
PREFIX_PATH="$TERMUX_FILES_DIR/prefix"
GUEST_PREFIX=/root/.wine
mkdir -p "$PREFIX_PATH"
X_SERVER_BACKEND=legacy
export TERMUX_VULKAN_BROKER_SOCKET=/host/tmp/.vortek/V0
proot_binding_host_path() {{
 case "$1" in */{ID}) printf '%s' "$PAYLOAD";; */{ZINK_ID}) printf '%s' "$TERMUX_FILES_DIR/zink";; *) return 1;; esac
}}
vortek_proot_configure
[ "$VK_DRIVER_FILES" = /root/.wine/termux-boxmeta/vortek-icd.json ]
[ "$GUEST_GL_LIBRARY_PATH" = /opt/games-runtime/{ZINK_ID}/lib:/opt/games-runtime/{ID}/lib:/usr/lib/aarch64-linux-gnu ]
zink_run_client sh -ec '
 [ "$TERMUX_VULKAN_BROKER_SOCKET" = /tmp/.vortek/V0 ]
 [ "$GALLIUM_DRIVER" = zink ]
 {('[ -z "${BOX64_LIBGL+x}" ]') if translator == 'hangover' else '[ "$BOX64_LIBGL" = /opt/games-runtime/' + ZINK_ID + '/lib/libGL.so.1 ]'}'
[ "$TERMUX_VULKAN_BROKER_SOCKET" = /host/tmp/.vortek/V0 ]
[ -z "${{GALLIUM_DRIVER+x}}" ]
''')

    def test_wined3d_and_unknown_xserver_fail_before_launch(self):
        for dx in ('wined3d', 'rootfs-wined3d', 'shared-wined3d-10.0'):
            self.run_shell('vortek_require_combination ' + shlex.quote(dx), False)
        self.run_shell('X_SERVER_BACKEND=xlorie; vortek_require_combination shared-dxvk-2.7.1', False)
        self.run_shell('X_SERVER_BACKEND=legacy; vortek_require_combination shared-dxvk-2.7.1')

    def test_external_xserver_requires_matched_executable_bridge_and_protocol(self):
        command = 'X_SERVER_BACKEND=libxserver; vortek_require_combination shared-dxvk-2.7.1'
        self.run_shell(command, False)
        for relative in ('bin/Xlorie', 'lib/libtermux-render.so',
                         'share/libxserver/protocol-version', 'share/termux-render/protocol-version'):
            path = self.root / 'usr' / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('3\n' if relative.endswith('protocol-version') else 'fixture')
            if relative.startswith('bin/'): path.chmod(0o700)
        self.run_shell(command)
        (self.root / 'usr/share/termux-render/protocol-version').write_text('1\n')
        self.run_shell(command, False)

    def test_invalid_marker_and_failed_shared_parser_never_fall_back(self):
        command = f'SCRIPT_DIR={shlex.quote(str(self.root))}; vortek_require_combination shared-dxvk-2.7.1'
        self.run_shell(command)
        marker = self.root / 'x-server-backend'
        for content in ('', 'unknown\n', 'libxserver\nlegacy\n'):
            marker.write_text(content)
            self.run_shell(command, False)
        self.run_shell('x_server_backend() { return 1; }; vortek_require_combination shared-dxvk-2.7.1', False)

    def test_dxvk_capability_probe_follows_the_selected_version_without_downgrade(self):
        for component in ('shared-dxvk-2.7.1', 'shared-dxvk-3.2.1',
                          'shared-dxvk-gplasync-2.7.1-1', 'native-dxvk-async-2.0',
                          'native-dxvk-gplasync-2.3', 'rootfs_dxvk_3.1'):
            self.run_shell(f'[ "$(vortek_probe_option {component})" = --zink-dxvk2 ]')
        for component in ('native-dxvk-async-1.10.3', 'custom-dxvk-1234'):
            self.run_shell(f'[ "$(vortek_probe_option {component})" = --zink ]')

    def test_icd_is_private_atomic_and_refuses_symlinks(self):
        prefix = self.root / 'prefix'; prefix.mkdir()
        self.run_shell(f'vortek_write_icd {prefix} /opt/games-runtime/{ID}')
        import json
        icd = prefix / 'termux-boxmeta/vortek-icd.json'
        self.assertEqual(f'/opt/games-runtime/{ID}/lib/libvulkan_vortek.so', json.loads(icd.read_text())['ICD']['library_path'])
        icd.unlink(); icd.symlink_to(self.root / 'outside')
        self.run_shell(f'vortek_write_icd {prefix} /library', False)
        self.assertFalse((self.root / 'outside').exists())

    def test_probe_rejects_socket_only_incomplete_output_and_software(self):
        sock = socket.socket(socket.AF_UNIX); sock.bind(str(self.root / 'broker')); self.addCleanup(sock.close)
        header = f'TERMUX_VULKAN_BROKER_SOCKET={self.root}/broker\n'
        log = self.root / 'probe.log'
        self.run_shell(header + f'vortek_probe_renderer {log} true', False)
        self.run_shell(header + f'vortek_probe_renderer {log} false', False)
        probe = self.root / 'probe'; probe.write_text('''#!/bin/sh
printf '%s\\n' 'VORTEK_XCB_PRESENT_OK frames=1' 'VORTEK_PROBE_OK' 'VORTEK_DEVICE_MEMORY_SUBMIT_OK' 'Vortek: protocol=termux-v1 client=b1730c5-r4' 'Vortek device: Vortek (Adreno 660)'
'''); probe.chmod(0o700)
        self.run_shell(header + f'vortek_probe_renderer {log} {probe}')
        valid = probe.read_text()
        probe.write_text(valid.replace('VORTEK_XCB_PRESENT_OK frames=1', 'XCB_NOT_TESTED'))
        self.run_shell(header + f'vortek_probe_renderer {log} {probe}', False)
        probe.write_text(valid.replace('Vortek device: Vortek (Adreno 660)', 'llvmpipe'))
        self.run_shell(header + f'vortek_probe_renderer {log} {probe}', False)

if __name__ == '__main__': unittest.main()
