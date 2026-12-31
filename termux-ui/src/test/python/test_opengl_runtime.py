"""Exercise launch helpers against real files, processes and Unix sockets."""
import base64
from concurrent.futures import ThreadPoolExecutor
import errno
import importlib.util
import hashlib
import json
import os
from pathlib import Path
import shlex
import socket
import subprocess
import tempfile
import unittest
from unittest.mock import patch

ASSETS=Path(__file__).resolve().parents[2]/'main/assets/local-games'
DLLS='d3d8 d3d9 d3d10 d3d10_1 d3d10core d3d11 dxgi ddraw wined3d'.split()
class OpenGLRuntimeTests(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.files=Path(self.tmp.name)
  (self.files/'usr/tmp').mkdir(parents=True)
 def run_shell(self,body,ok=True):
  pre=f'''set -eu
TERMUX_FILES_DIR={shlex.quote(str(self.files))}
TERMUX_GLIBC_DIR="$TERMUX_FILES_DIR/usr/glibc"
TERMUX_OPT_DIR="$TERMUX_GLIBC_DIR/opt"
WINEPREFIX="$TERMUX_FILES_DIR/prefix"
GAMES_RUNTIME_SCRIPT_DIR={shlex.quote(str(ASSETS))}
. {shlex.quote(str(ASSETS/'opengl_runtime.sh'))}
. {shlex.quote(str(ASSETS/'zink_runtime.sh'))}
. {shlex.quote(str(ASSETS/'native_runtime_components.sh'))}
'''
  r=subprocess.run(['sh','-c',pre+body],text=True,capture_output=True,timeout=25)
  if ok:self.assertEqual(0,r.returncode,r.stdout+r.stderr)
  else:self.assertNotEqual(0,r.returncode,r.stdout+r.stderr)
  return r
 def dlls(self,id):
  p=self.files/'usr/glibc/components'/id
  for bits in ['system32','syswow64']:
   (p/bits).mkdir(parents=True)
   for dll in DLLS:(p/bits/(dll+'.dll')).write_text(id+bits)
  return p
 def test_complete_wined3d_switch_and_builtin_restore(self):
  a=self.dlls('shared-wined3d-10.0');b=self.dlls('shared-wined3d-8.20')
  (a/'system32/d3d12.dll').write_text('unverified')
  self.run_shell('''TERMUX_BOX_DXWRAPPER=shared-wined3d-10.0
apply_native_dx_component
[ "$(cat "$WINEPREFIX/drive_c/windows/syswow64/wined3d.dll")" = shared-wined3d-10.0syswow64 ]
[ ! -e "$WINEPREFIX/drive_c/windows/system32/d3d12.dll" ]
TERMUX_BOX_DXWRAPPER=shared-wined3d-8.20
apply_native_dx_component
[ "$(cat "$WINEPREFIX/drive_c/windows/system32/ddraw.dll")" = shared-wined3d-8.20system32 ]
TERMUX_BOX_DXWRAPPER=wined3d
apply_native_dx_component
[ ! -e "$WINEPREFIX/drive_c/windows/system32/wined3d.dll" ]
[ ! -e "$WINEPREFIX/drive_c/windows/syswow64/ddraw.dll" ]
case "$NATIVE_D3D_OVERRIDES" in *ddraw,wined3d=b*) ;; *) exit 2 ;; esac
''')
 def test_missing_architecture_preserves_existing_prefix(self):
  p=self.dlls('shared-wined3d-10.0');(p/'syswow64/d3d11.dll').unlink()
  d=self.files/'prefix/drive_c/windows/system32';d.mkdir(parents=True);(d/'d3d9.dll').write_text('keep')
  self.run_shell('TERMUX_BOX_DXWRAPPER=shared-wined3d-10.0\napply_native_dx_component\n',False)
  self.assertEqual('keep',(d/'d3d9.dll').read_text())
 def host(self,body):
  p=self.files/'usr/opt/virglrenderer/virglrenderer-host-1.3.0-3/bin/virgl_test_server';p.parent.mkdir(parents=True)
  p.write_text('#!/usr/local/bin/python3\n'+body);p.chmod(0o755)
 def test_selected_host_has_isolated_environment_and_owned_cleanup(self):
  self.host('''import os,socket,sys,time
assert 'GALLIUM_DRIVER' not in os.environ
assert 'LIBGL_ALWAYS_SOFTWARE' not in os.environ
assert '/glibc/' not in os.environ['LD_LIBRARY_PATH']
s=socket.socket(socket.AF_UNIX);s.bind(sys.argv[sys.argv.index('--socket-path')+1]);s.listen()
print('selected server',flush=True)
while True:time.sleep(1)
''')
  self.run_shell('''trap opengl_stop_server EXIT
export GALLIUM_DRIVER=virpipe LIBGL_ALWAYS_SOFTWARE=1 LD_LIBRARY_PATH=/unused/glibc/lib
opengl_start_server virglrenderer-host-1.3.0-3 "$TERMUX_FILES_DIR/server.log"
[ -S "$OPENGL_SOCKET" ]
opengl_stop_server
[ ! -e "$OPENGL_SOCKET" ]
[ ! -e "$OPENGL_LOCK" ]
''')
  self.assertIn('selected server',(self.files/'server.log').read_text())
 def test_unowned_socket_is_preserved(self):
  s=socket.socket(socket.AF_UNIX);self.addCleanup(s.close);p=self.files/'usr/tmp/.virgl_test';s.bind(str(p));s.listen()
  self.run_shell('opengl_start_server virglrenderer-host-1.3.0-3 "$TERMUX_FILES_DIR/log"\n',False)
  self.assertTrue(p.exists());self.assertFalse((p.parent/'.games-vtest.lock').exists())
 def owner_lock(self, pid):
  lock=self.files/'usr/tmp/.games-vtest.lock';lock.mkdir()
  (lock/'pid').write_text(str(pid)+'\n')
  return lock
 def owner_command(self, action, pid=os.getpid()):
  return subprocess.run(['python3',str(ASSETS/'virgl_socket_owner.py'),action,
    str(self.files/'usr/tmp'),str(pid)],text=True,capture_output=True,timeout=5)
 def dead_owner(self):
  process=subprocess.Popen(['true']);process.wait();return process.pid
 def test_stale_socket_and_lock_are_reclaimed_before_server_starts(self):
  path=self.files/'usr/tmp/.virgl_test';self.owner_lock(self.dead_owner())
  with socket.socket(socket.AF_UNIX) as endpoint:
   endpoint.bind(str(path));endpoint.listen()
  self.host('''import socket,sys,time
s=socket.socket(socket.AF_UNIX);s.bind(sys.argv[sys.argv.index('--socket-path')+1]);s.listen()
while True:time.sleep(1)
''')
  self.run_shell('''trap opengl_stop_server EXIT
opengl_start_server virglrenderer-host-1.3.0-3 "$TERMUX_FILES_DIR/log"
[ -S "$OPENGL_SOCKET" ]
''')
  self.assertIn('Recovered stale VirGL socket',(self.files/'log').read_text())
  self.assertFalse(path.exists())
 def test_stale_lock_with_no_socket_may_be_replaced(self):
  lock=self.owner_lock(self.dead_owner())
  result=self.owner_command('claim')
  self.assertEqual(result.returncode,0,result.stderr)
  self.assertEqual(int((lock/'pid').read_text()),os.getpid())
 def test_live_owner_protects_endpoint_even_before_listen(self):
  path=self.files/'usr/tmp/.virgl_test';self.owner_lock(os.getpid())
  with socket.socket(socket.AF_UNIX) as endpoint:
   endpoint.bind(str(path))
   self.assertEqual(self.owner_command('claim').returncode,3)
   self.assertTrue(path.is_socket())
 def test_live_listener_survives_even_when_recorded_owner_exited(self):
  path=self.files/'usr/tmp/.virgl_test';self.owner_lock(self.dead_owner())
  with socket.socket(socket.AF_UNIX) as endpoint:
   endpoint.bind(str(path));endpoint.listen()
   self.assertEqual(self.owner_command('claim').returncode,2)
   self.assertTrue(path.is_socket())
 def test_foreign_socket_file_and_symlink_are_preserved(self):
  path=self.files/'usr/tmp/.virgl_test'
  with socket.socket(socket.AF_UNIX) as endpoint:
   endpoint.bind(str(path))
  self.assertEqual(self.owner_command('claim').returncode,2)
  self.assertTrue(path.is_socket());path.unlink()
  self.owner_lock(self.dead_owner())
  path.write_text('keep')
  self.assertEqual(self.owner_command('claim').returncode,2)
  self.assertEqual(path.read_text(),'keep');path.unlink()
  target=self.files/'unrelated';target.write_text('keep')
  path.symlink_to(target)
  self.assertEqual(self.owner_command('claim').returncode,2)
  self.assertTrue(path.is_symlink());self.assertEqual(target.read_text(),'keep')
 def test_endpoint_replaced_during_probe_is_not_unlinked(self):
  spec=importlib.util.spec_from_file_location('virgl_owner',ASSETS/'virgl_socket_owner.py')
  helper=importlib.util.module_from_spec(spec);spec.loader.exec_module(helper)
  path=self.files/'usr/tmp/.virgl_test'
  with socket.socket(socket.AF_UNIX) as before, socket.socket(socket.AF_UNIX) as after:
   before.bind(str(path))
   def replace(*args):
    path.rename(path.with_name('original'));after.bind(str(path))
    raise ConnectionRefusedError(errno.ECONNREFUSED,'no listener')
   with patch.object(socket.socket,'connect',side_effect=replace):
    with self.assertRaisesRegex(helper.Busy,'endpoint changed'):
     helper.remove_stale_socket(path,path.lstat())
   self.assertTrue(path.is_socket());self.assertNotEqual(path.stat().st_ino,path.with_name('original').stat().st_ino)
 def test_concurrent_claims_have_a_single_owner(self):
  with ThreadPoolExecutor(max_workers=2) as pool:
   results=list(pool.map(self.owner_command,('claim','claim')))
  self.assertEqual(sorted(r.returncode for r in results),[0,3])
 def test_server_crash_releases_lock_and_reports_failure(self):
  self.host('raise SystemExit(7)\n')
  r=self.run_shell('opengl_start_server virglrenderer-host-1.3.0-3 "$TERMUX_FILES_DIR/log"\n',False)
  self.assertIn('virgl_server_exited',r.stderr);self.assertFalse((self.files/'usr/tmp/.games-vtest.lock').exists())
 def test_real_probe_output_rejects_software_fallback(self):
  self.run_shell('''OPENGL_LOG="$TERMUX_FILES_DIR/probe.log"
fake_context() { echo 'OpenGL renderer string: llvmpipe'; }
if opengl_probe_renderer fake_context; then exit 2; fi
actual_context() { echo 'OpenGL renderer string: virgl (Adreno)'; }
opengl_probe_renderer actual_context
''')
 def test_frozen_virgl_client_binding_builds_guest_path_from_receipt(self):
  id='mesa-virgl-24.0.0-devel';version=self.files/'front/components/install'/id/'versions/one';(version/'lib').mkdir(parents=True)
  (version/'.wine-component.properties').write_text(f'schemaVersion=1\npackageName={id}\nversion=1\nsha256={"a"*64}\n')
  fields={'componentId':id,'version':'1','sha256':'a'*64,'versionDirectory':str(version),'contentRelativePath':'lib','guestTarget':f'/opt/games-runtime/{id}/lib','role':'VIRGL_CLIENT','revision':'1'}
  body=f'. {shlex.quote(str(ASSETS/"proot_component_bindings.sh"))}\nproot_binding_field bindingCount 1\n'
  for key,value in fields.items():body+=f'proot_binding_field binding.0.{key} {shlex.quote(base64.b64encode(value.encode()).decode())}\n'
  body+='proot_bindings_complete\n'
  body+=f'[ "$(proot_binding_host_path /opt/games-runtime/{id}/lib/libGL.so.1)" = "{version}/lib/libGL.so.1" ]\n'
  self.run_shell(body)
 def test_pinned_dependency_extracts_only_aarch64_library_and_rejects_tampering(self):
  spec=importlib.util.spec_from_file_location('sensors',ASSETS/'prepare_virgl_sensors.py');m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
  p=Path('/home/user/workspace/.agent-work/wine-opengl-resources/newer-client-research')/m.NAME
  if not p.is_file():self.skipTest('Original pinned fixture not present')
  blob=p.read_bytes();self.assertEqual(b'\x7fELF\x02\x01',m.extract_library(blob)[:6])
  with self.assertRaises(ValueError):m.extract_library(blob[:-1]+b'X')
 def test_minimal_guest_checks_private_client_without_package_manager(self):
  tools=self.files/'diagnostics';tools.mkdir();(tools/'glxinfo').write_text('probe');(tools/'glxinfo').chmod(0o700)
  proot=self.files/'proot'
  proot.write_text('''#!/usr/local/bin/python3
import os,sys
a=sys.argv[1:]
assert '--list' in a and a[-1]=='/opt/games-runtime/diagnostics/glxinfo'
assert a[a.index('--library-path')+1]=='/opt/games-runtime/mesa-virgl-24.0.0-devel/lib:/usr/lib/aarch64-linux-gnu'
assert not any('apt' in s or 'dpkg' in s for s in a)
assert any(s.endswith(':/opt/games-runtime/diagnostics') for s in a)
print('selected client dependency closure checked')
sys.exit(int(os.environ.get('PROBE_STATUS','0')))
''');proot.chmod(0o700)
  body=f'''. {shlex.quote(str(ASSETS/'proot_component_bindings.sh'))}
PROOT_BIN={shlex.quote(str(proot))}
PROOT_COMPONENT_BINDS='/selected/client:/opt/games-runtime/mesa-virgl-24.0.0-devel/lib'
(proot_probe_client_dependencies /minimal/rootfs {shlex.quote(str(tools))})
'''
  self.assertIn('dependency closure checked',self.run_shell(body).stdout)
  self.run_shell('export PROBE_STATUS=127\n'+body,False)
  (tools/'glxinfo').unlink()
  self.run_shell(body,False)
 def test_bundled_guest_probe_matches_reviewed_original_and_abi(self):
  metadata=json.loads((ASSETS/'virgl_glxinfo_source.json').read_text())
  binary=(ASSETS/'virgl_glxinfo_aarch64.bin').read_bytes()
  self.assertEqual(metadata['bytes'],len(binary));self.assertEqual(metadata['sha256'],hashlib.sha256(binary).hexdigest())
  self.assertEqual(b'\x7fELF\x02\x01',binary[:6]);self.assertEqual(b'\xb7\x00',binary[18:20])
  original=Path('/home/user/workspace/.agent-work/wine-opengl-resources/newer-client-research')/metadata['package']
  if original.is_file():self.assertEqual(metadata['archiveSha256'],hashlib.sha256(original.read_bytes()).hexdigest())
if __name__=='__main__':unittest.main()
