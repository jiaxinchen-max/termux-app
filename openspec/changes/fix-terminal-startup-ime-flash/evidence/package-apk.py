from pathlib import Path
import zipfile,re,subprocess,os,json,hashlib
repo=Path.cwd();work=repo/'build/agent-tmp/terminal-startup-ime';sdk=Path(os.environ['ANDROID_SDK_ROOT'])/'build-tools/35.0.0'
source=repo/'app/build/intermediates/apk/debug/termux-app_apt-android-7-debug_arm64-v8a.apk'
raw=work/'compact-unsigned.apk';aligned=work/'compact-aligned.apk'
# Remove only obsolete ZIP entries/padding and old signing records; every app payload remains identical.
with zipfile.ZipFile(source) as src,zipfile.ZipFile(raw,'w') as out:
 for info in src.infolist():
  if info.filename=='META-INF/MANIFEST.MF' or re.fullmatch(r'META-INF/[^/]+\.(SF|RSA|DSA|EC)',info.filename,re.I):continue
  out.writestr(info,src.read(info.filename))
subprocess.run([str(sdk/'zipalign'),'-P','16','-f','4',str(raw),str(aligned)],check=True)
text=(repo/'app/build.gradle').read_text();password=re.search(r"storePassword '([^']+)'",text).group(1);alias=re.search(r"keyAlias '([^']+)'",text).group(1)
env=os.environ.copy();env['NETWORK_APK_KEY_PASSWORD']=password
artifact=Path('/home/user/workspace/artifacts/terminal-startup-ime')/source.name;artifact.parent.mkdir(parents=True,exist_ok=True)
subprocess.run([str(sdk/'apksigner'),'sign','--ks',str(repo/'app/testkey_untrusted.jks'),'--ks-key-alias',alias,'--ks-pass','env:NETWORK_APK_KEY_PASSWORD','--key-pass','env:NETWORK_APK_KEY_PASSWORD','--v4-signing-enabled','false','--out',str(artifact),str(aligned)],env=env,check=True)
def verify(args,name):
 r=subprocess.run([str(sdk/args[0])]+[str(x) for x in args[1:]],capture_output=True,text=True);(work/name).write_text(r.stdout+r.stderr);r.check_returncode();return r.stdout
cert=verify(['apksigner','verify','--verbose','--print-certs',artifact],'apk-signature.log')
assert 'b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1' in cert
verify(['zipalign','-c','-P','16','4',artifact],'apk-alignment.log')
manifest=verify(['aapt','dump','xmltree',artifact,'AndroidManifest.xml'],'apk-manifest.log')
assert 'android:testOnly' not in manifest or re.search(r'android:testOnly[^\n]*0x0\b',manifest)
for component in ('com.termux.ui.activity.NetworkFileBrowserActivity','com.termux.ui.service.NetworkTransferService'):
 assert component in manifest
sha=lambda b:hashlib.sha256(b).hexdigest()
with zipfile.ZipFile(source) as src,zipfile.ZipFile(artifact) as out:
 assert out.testzip() is None
 for entry in out.namelist():
  if entry.startswith('META-INF/') and (entry.endswith(('.SF','.RSA','.DSA','.EC')) or entry=='META-INF/MANIFEST.MF'):continue
  assert out.read(entry)==src.read(entry),entry
 data=b''.join(out.read(n) for n in out.namelist() if n.endswith('.dex'))
 for cls in ('SftpFileClient','FtpFileClient','SmbFileClient','NetworkFileBrowserActivity','NetworkTransferService'):assert cls.encode() in data,cls
 assert out.read('assets/licenses/network-file-browser.txt')==(repo/'termux-ui/src/main/assets/licenses/network-file-browser.txt').read_bytes()
proof={'filename':artifact.name,'artifact':str(artifact),'bytes':artifact.stat().st_size,'sha256':sha(artifact.read_bytes()),'signer_sha256':'b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1','same_signer_as_prior':True,'testOnly':False,'zip_integrity':'Verified','zip_alignment':'16KiB / 4 bytes Verified','payload_equivalence_to_gradle_apk':'All app entries byte-identical','before_compaction_bytes':source.stat().st_size,'padding_reclaimed_bytes':source.stat().st_size-artifact.stat().st_size,'native':'Existing X11 native output reused; terminal and keyboard Java freshly compiled','installed_on_device':False}
(work/'apk-proof.json').write_text(json.dumps(proof,ensure_ascii=False,indent=2)+'\n');print(json.dumps(proof,ensure_ascii=False,indent=2))
