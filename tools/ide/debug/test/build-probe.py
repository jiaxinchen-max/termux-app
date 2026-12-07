#!/usr/bin/env python3
"""Build the actual ART FIFO clients for device probes, without installing an APK."""
import os
import shutil
import subprocess
import sys
from pathlib import Path

repo = Path(__file__).resolve().parents[4]
sdk = Path(os.environ['ANDROID_HOME'])
out = Path(sys.argv[1]).resolve()
out.mkdir(parents=True, exist_ok=True)
classes = out / 'classes'
# A failed compilation must never leave a previous executable probe in place.
(out / 'classes.dex').unlink(missing_ok=True)
shutil.rmtree(classes, ignore_errors=True)
classes.mkdir()
cache = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle')))
annotations = sorted((cache / 'caches/modules-2/files-2.1/androidx.annotation/annotation').rglob('*.jar'))
if not annotations:
    raise SystemExit('Resolve termux-ui Gradle dependencies first: androidx.annotation is missing')
platform = sdk / 'platforms/android-34/android.jar'
sources = [repo / 'termux-ui/src/main/java/com/termux/ui/ide' / name for name in
           ['IdeDebugPipe.java', 'IdeDebugBackend.java', 'IdeJdiBackend.java', 'IdeGdbBackend.java', 'IdeMi.java']]
sources += sorted((repo / 'tools/ide/debug/common').rglob('*.java'))
sources += sorted((repo / 'tools/ide/debug/test').rglob('*.java'))
subprocess.run(['javac', '-source', '8', '-target', '8', '-g', '-cp',
                str(platform) + os.pathsep + str(annotations[-1]), '-d', str(classes)] +
               [str(p) for p in sources], check=True)
subprocess.run(['jar', 'cf', str(out / 'probe.jar'), '-C', str(classes), '.'], check=True)
subprocess.run([str(sdk / 'build-tools/35.0.0/d8'), '--min-api', '26', '--lib', str(platform),
                '--output', str(out), str(out / 'probe.jar')], check=True)
