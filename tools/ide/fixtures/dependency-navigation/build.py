#!/usr/bin/env python3
"""Generate the tiny precompiled test repository on remote Linux; no local compiler fallback."""
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile


def archive(files):
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED) as jar:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            jar.writestr(info, data)
    return output.getvalue()


if sys.platform != 'linux' or os.environ.get('TERMUX_IDE_REMOTE_BUILD') != '1':
    raise SystemExit('Generate fixture bytecode only on the remote Linux builder')
root = Path(__file__).resolve().parent
source = (root / 'Api.java').read_bytes()
with tempfile.TemporaryDirectory() as temporary:
    classes = Path(temporary)
    subprocess.run([os.environ['JAVA_HOME'] + '/bin/javac', '--release', '8', '-g:none', '-proc:none', '-d', str(classes), str(root / 'Api.java')], check=True)
    binary = archive({str(p.relative_to(classes)): p.read_bytes() for p in classes.rglob('*.class')})
sources = archive({'fixture/Api.java': source})
pom = b'<project><modelVersion>4.0.0</modelVersion><groupId>fixture</groupId><artifactId>api</artifactId><version>1.0</version></project>\n'
payload = archive({'api-1.0.jar': binary, 'api-1.0-sources.jar': sources, 'api-1.0.pom': pom})
(root / 'dependency-navigation.zip').write_bytes(payload)
print(json.dumps({'source_sha256': hashlib.sha256(source).hexdigest(), 'zip_sha256': hashlib.sha256(payload).hexdigest(), 'bytes': len(payload)}))
