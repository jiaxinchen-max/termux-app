"""Exercise frozen mounts, ICDs and architecture-specific launch environments."""
import base64,json,os,shlex,subprocess,tempfile,unittest
from pathlib import Path
from zink_fixture import ZINK_ID, make_zink_payload
ASSETS=Path(__file__).resolve().parents[2]/'main/assets/local-games'
class ProotTurnipRuntimeTest(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.root=Path(self.tmp.name)
  self.id='native-turnip-v6.5';self.version=self.root/'front/components/install'/self.id/'versions/one'
  (self.version/'lib').mkdir(parents=True)
  self.lib=self.version/'lib/libvulkan_freedreno.so';elf=bytearray(64);elf[:6]=b'\x7fELF\x02\x01';elf[18:20]=b'\xb7\0';self.lib.write_bytes(elf)
  (self.version/'lib/vulkan-api-version').write_text('1.3.255\n')
  (self.version/'.wine-component.properties').write_text(f'schemaVersion=1\npackageName={self.id}\nversion=1\nsha256={"a"*64}\n')
  self.zink_version=self.root/'front/components/install'/ZINK_ID/'versions/one'
  make_zink_payload(self.zink_version)
  (self.zink_version/'.wine-component.properties').write_text(f'schemaVersion=1\npackageName={ZINK_ID}\nversion=1\nsha256={"b"*64}\n')
 def binding(self):
  body='proot_binding_field bindingCount 2\n'
  for index,(id,version,sha,content,role) in enumerate(((self.id,self.version,'a'*64,'lib','TURNIP'),(ZINK_ID,self.zink_version,'b'*64,'','ZINK'))):
   fields={'componentId':id,'version':'1','sha256':sha,'versionDirectory':str(version),'contentRelativePath':content,'guestTarget':f'/opt/games-runtime/{id}'+('/'+content if content else ''),'role':role,'revision':'1'}
   for k,v in fields.items(): body+=f'proot_binding_field binding.{index}.{k} {shlex.quote(base64.b64encode(v.encode()).decode())}\n'
  return body+'proot_bindings_complete\n'
 def run_sh(self,body,ok=True):
  s=f'''set -eu
TERMUX_FILES_DIR={shlex.quote(str(self.root))}
PREFIX_PATH="$TERMUX_FILES_DIR/prefix"
GUEST_PREFIX=/mnt/games/prefix
GRAPHICS_DRIVER={self.id}
GAMES_ZINK_COMPONENT_ID={ZINK_ID}
. {shlex.quote(str(ASSETS/"zink_runtime.sh"))}
. {shlex.quote(str(ASSETS/'proot_component_bindings.sh'))}
. {shlex.quote(str(ASSETS/'proot_turnip_runtime.sh'))}
'''+self.binding()+body
  r=subprocess.run(['sh','-c',s],text=True,capture_output=True,timeout=10)
  if ok:self.assertEqual(0,r.returncode,r.stdout+r.stderr)
  else:self.assertNotEqual(0,r.returncode,r.stdout+r.stderr)
  return r
 def test_hangover_uses_guest_icd_without_box64_override(self):
  self.run_sh('''RUNTIME_TRANSLATOR=hangover
export BOX64_VULKAN=/bad LIBGL_ALWAYS_SOFTWARE=1 VTEST_SOCKET_NAME=/bad GALLIUM_DRIVER=virpipe
proot_configure_turnip
[ -z "${BOX64_VULKAN+x}" ] && [ -z "${LIBGL_ALWAYS_SOFTWARE+x}" ]
[ -z "${GALLIUM_DRIVER+x}" ]
[ "$ZINK_RUNTIME_ENABLED" = 1 ]
zink_run_client sh -ec '[ "$GALLIUM_DRIVER" = zink ] && [ -z "${BOX64_LIBGL+x}" ]'
[ "$VK_DRIVER_FILES" = /mnt/games/prefix/termux-boxmeta/turnip-icd.json ]
[ "$VK_DRIVER_FILES" = "$VK_ICD_FILENAMES" ]
''')
  x=json.loads((self.root/'prefix/termux-boxmeta/turnip-icd.json').read_text())
  self.assertEqual(f'/opt/games-runtime/{self.id}/lib/libvulkan_freedreno.so',x['ICD']['library_path'])
 def test_box64_uses_native_loader_and_its_own_library_search(self):
  self.run_sh('RUNTIME_TRANSLATOR=box64\nGUEST_BOX64_LIBRARY_PATH=/opt/wine/lib\nproot_configure_turnip\n[ "$GUEST_BOX64_LIBRARY_PATH" = /opt/wine/lib ]\n')
 def test_missing_disabled_and_unknown_zink_reject_before_prefix_write(self):
  for value,error in (('', 'required'), ('disabled', 'invalid'), ('unknown', 'invalid')):
   with self.subTest(value=value):
    result=self.run_sh(f'RUNTIME_TRANSLATOR=hangover\nGAMES_ZINK_COMPONENT_ID={shlex.quote(value)}\nproot_configure_turnip\n',False)
    self.assertIn('zink_selection_'+error,result.stderr)
    self.assertFalse((self.root/'prefix').exists())
 def test_selected_zink_requires_frozen_role_and_matching_payload(self):
  result=self.run_sh("RUNTIME_TRANSLATOR=box64\nPROOT_BINDING_ROLES=' TURNIP '\nproot_configure_turnip\n",False)
  self.assertIn('zink_binding_missing',result.stderr)
  (self.zink_version/'lib/libGL.so.1').write_bytes(b'damaged')
  result=self.run_sh('RUNTIME_TRANSLATOR=hangover\nproot_configure_turnip\n',False)
  self.assertIn('zink_payload_invalid',result.stderr)
 def test_wrong_architecture_is_rejected_before_icd_write(self):
  elf=bytearray(self.lib.read_bytes());elf[18:20]=b'\x3e\0';self.lib.write_bytes(elf)
  self.run_sh('RUNTIME_TRANSLATOR=hangover\nproot_configure_turnip\n',False)
  self.assertFalse((self.root/'prefix/termux-boxmeta/turnip-icd.json').exists())
 def test_bad_api_cannot_enter_generated_json(self):
  (self.version/'lib/vulkan-api-version').write_text('1.4.1"bad')
  self.run_sh('RUNTIME_TRANSLATOR=box64\nproot_configure_turnip\n',False)
 def test_symlinked_icd_is_not_overwritten(self):
  target=self.root/'keep';target.write_text('keep');folder=self.root/'prefix/termux-boxmeta';folder.mkdir(parents=True)
  (folder/'turnip-icd.json').symlink_to(target)
  self.run_sh('RUNTIME_TRANSLATOR=box64\nproot_configure_turnip\n',False)
  self.assertEqual('keep',target.read_text())
 def test_other_driver_cannot_satisfy_selection(self):
  self.run_sh('RUNTIME_TRANSLATOR=box64\nGRAPHICS_DRIVER=native-turnip-v5\nproot_configure_turnip\n',False)
 def test_receipt_hash_must_match_frozen_binding(self):
  (self.version/'.wine-component.properties').write_text(f'schemaVersion=1\npackageName={self.id}\nversion=1\nsha256={"b"*64}\n')
  self.run_sh('RUNTIME_TRANSLATOR=box64\nproot_configure_turnip\n',False)
 def test_probe_executes_guest_loader_with_frozen_mount(self):
  fake=self.root/'proot';fake.write_text('#!/bin/sh\nprintf "%s\\n" "$@" > '+shlex.quote(str(self.root/'argv'))+'\n');fake.chmod(0o700)
  self.run_sh(f'PROOT_BIN={shlex.quote(str(fake))}\n(proot_probe_turnip_dependencies /rootfs /opt/games-runtime/{self.id}/lib)\n')
  args=(self.root/'argv').read_text().splitlines()
  self.assertIn(str(self.version/'lib')+f':/opt/games-runtime/{self.id}/lib',args)
  self.assertIn('/lib/ld-linux-aarch64.so.1',args);self.assertEqual('--list',args[-2])
 def test_hangover_registry_operations_execute_native_wine_not_empty_guest_argument(self):
  source=(ASSETS/'start_rootfs_game.sh').read_text()
  function='run_rootfs_wine() {'+source.split('run_rootfs_wine() {',1)[1].split('\n}',1)[0]+'\n}\n'
  for translator,command,wine,expected in [
   ('hangover','/usr/bin/wine','','/usr/bin/wine\nreg\nadd\n'),
   ('box64','/opt/box64/bin/box64','/opt/wine/bin/wine64','/opt/box64/bin/box64\n/opt/wine/bin/wine64\nreg\nadd\n')]:
   body=function+f'RUNTIME_TRANSLATOR={translator}\nGUEST_COMMAND={command}\nGUEST_WINE={wine}\n'
   body+="run_game_session() { printf '%s\\n' \"$@\"; }\nrun_rootfs_wine reg add\n"
   result=subprocess.run(['sh','-c',body],text=True,capture_output=True,timeout=5)
   self.assertEqual(0,result.returncode,result.stderr);self.assertEqual(expected,result.stdout)
if __name__=='__main__':unittest.main()
