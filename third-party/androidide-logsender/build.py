#!/usr/bin/env python3
"""Deterministically compile the injected Android client only on remote Linux."""
import argparse, hashlib, io, json, os, subprocess, sys, tempfile, zipfile
from pathlib import Path
ROOT=Path(__file__).resolve().parent

def archive(files):
    stream=io.BytesIO()
    with zipfile.ZipFile(stream,'w',zipfile.ZIP_DEFLATED) as output:
        for name,data in sorted(files.items()):
            entry=zipfile.ZipInfo(name,(1980,1,1,0,0,0));entry.compress_type=zipfile.ZIP_DEFLATED;entry.external_attr=0o100644<<16;output.writestr(entry,data)
    return stream.getvalue()

def build(sdk,jdk,output):
    if sys.platform!='linux' or os.environ.get('TERMUX_IDE_REMOTE_BUILD')!='1':raise SystemExit('LogSender compilation requires remote Linux; no local fallback')
    lock=json.loads((ROOT/'upstream-lock.json').read_text())
    for path,sha in lock['files'].items():
        if hashlib.sha256((ROOT/'upstream'/path).read_bytes()).hexdigest()!=sha:raise SystemExit('Upstream reference changed: '+path)
    with tempfile.TemporaryDirectory(prefix='ide-logsender-') as directory:
        classes=Path(directory)
        subprocess.run([str(jdk/'bin/javac'),'--release','8','-g:none','-proc:none','-encoding','UTF-8','-classpath',str(sdk/'platforms/android-34/android.jar'),'-d',str(classes),*[str(p) for p in sorted((ROOT/'src').rglob('*.java'))]],check=True)
        jar=archive({str(p.relative_to(classes)):p.read_bytes() for p in classes.rglob('*.class')})
    payload=archive({'AndroidManifest.xml':(ROOT/'AndroidManifest.xml').read_bytes(),'classes.jar':jar,'R.txt':b'','proguard.txt':b'-keep class com.termux.ide.logsender.** { *; }\n','META-INF/MANIFEST.MF':b'Manifest-Version: 1.0\r\nTermux-LogSender-Protocol: 1\r\n\r\n','META-INF/LICENSE.txt':(ROOT/'LICENSE').read_bytes(),'META-INF/NOTICE.txt':(ROOT/'NOTICE.txt').read_bytes()})
    output.parent.mkdir(parents=True,exist_ok=True);output.write_bytes(payload);print(json.dumps(dict(bytes=len(payload),sha256=hashlib.sha256(payload).hexdigest())))

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--sdk',type=Path,required=True);p.add_argument('--jdk',type=Path,required=True);p.add_argument('--output',type=Path,required=True);a=p.parse_args();build(a.sdk,a.jdk,a.output)
