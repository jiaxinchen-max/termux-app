#!/usr/bin/env python3
"""Package the already Linux-built original AGP wrapper and its corresponding sources."""
from pathlib import Path
import hashlib,json,shutil,zipfile
root=Path(__file__).resolve().parents[1]
jar=root/'build/server/androidide-resource-merger.jar'
digest=lambda path:hashlib.sha256(path.read_bytes()).hexdigest()
sha=digest(jar);name='resource-merger-v5-'+sha[:12];out=root/'delivery';out.mkdir(exist_ok=True)
shutil.copyfile(jar,out/(name+'.jar'))
pin='schemaVersion=1\nversion=5\nprotocol=1\nsize='+str(jar.stat().st_size)+'\nsha256='+sha+'\nurl=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/'+name+'.jar\n'
(out/(name+'.properties')).write_text(pin)
source=out/(name+'-sources.zip')
with zipfile.ZipFile(source,'w',zipfile.ZIP_DEFLATED) as archive:
 for path in sorted(root.rglob('*')):
  relative=path.relative_to(root)
  if not path.is_file() or relative.parts[0] not in ('src','tools','gradle','corresponding-sources','licenses','build.gradle','settings.gradle','gradlew','gradlew.bat','README.md','LICENSE','runtime-lock.json') or path.suffix=='.log' or relative.as_posix() in ('fat-jar-smoke.json',):continue
  if path.is_symlink():raise ValueError('Symlink in sources')
  info=zipfile.ZipInfo(relative.as_posix(),(1980,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;info.external_attr=(0o100755 if relative.as_posix()=='gradlew' else 0o100644)<<16
  archive.writestr(info,path.read_bytes())
print(json.dumps({'component':name+'.jar','bytes':jar.stat().st_size,'sha256':sha,'source':source.name,'source_bytes':source.stat().st_size,'source_sha256':digest(source),'pin':name+'.properties','pin_bytes':(out/(name+'.properties')).stat().st_size,'pin_sha256':digest(out/(name+'.properties'))},indent=2))
