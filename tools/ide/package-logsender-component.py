#!/usr/bin/env python3
"""Package a remotely built AAR and its complete corresponding source; never compile/upload."""
from pathlib import Path
import argparse,hashlib,io,json,zipfile
ROOT=Path(__file__).resolve().parents[2];MODULE=ROOT/'third-party/androidide-logsender'
def sha(data):return hashlib.sha256(data).hexdigest()
def package(version):
    binary=(MODULE/'build/first.aar').read_bytes();remote=json.loads((MODULE/'build/result.json').read_text());digest=sha(binary)
    assert digest==remote['sha256'] and len(binary)==remote['bytes'] and remote['source_reproduction_identical']
    output=MODULE/'build/delivery';output.mkdir(parents=True,exist_ok=True)
    name='androidide-logsender-'+digest+'.aar';(output/name).write_bytes(binary)
    source='androidide-logsender-source-'+digest+'.zip';stream=io.BytesIO()
    files={str(p.relative_to(ROOT)):p.read_bytes() for p in sorted(MODULE.rglob('*')) if p.is_file() and 'build' not in p.relative_to(MODULE).parts}
    for tool in ['tools/ide/linux-subreaper.py','tools/ide/package-logsender-component.py']:files[tool]=(ROOT/tool).read_bytes()
    with zipfile.ZipFile(stream,'w',zipfile.ZIP_DEFLATED) as archive:
        for path,data in sorted(files.items()):
            item=zipfile.ZipInfo(path,(1980,1,1,0,0,0));item.compress_type=zipfile.ZIP_DEFLATED;item.external_attr=0o100644<<16;archive.writestr(item,data)
    (output/source).write_bytes(stream.getvalue());config='logsender-'+digest+'.properties'
    pin='schemaVersion=1\nprotocol=1\nversion='+str(version)+'\nurl=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/'+name+'\nsize='+str(len(binary))+'\nsha256='+digest+'\n'
    (output/config).write_text(pin);target=ROOT/'termux-ui/src/main/assets/ide/logsender/component.properties';target.parent.mkdir(exist_ok=True);target.write_text(pin)
    meta=dict(component=name,sha256=digest,bytes=len(binary),source=source,source_sha256=sha(stream.getvalue()),source_bytes=len(stream.getvalue()),configuration=config,configuration_bytes=len(pin.encode()),configuration_sha256=sha(pin.encode()),remote_build=remote,public_delivery_pending=True)
    (output/'logsender-component.json').write_text(json.dumps(meta,indent=2)+'\n');print(json.dumps(meta,indent=2))
if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--version',type=int,default=1)
    args=parser.parse_args()
    if args.version<1:parser.error('Version must be positive')
    package(args.version)
