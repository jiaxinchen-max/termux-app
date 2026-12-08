#!/usr/bin/env python3
"""Build/test native Java/XML components over SSH, with no local build fallback."""
import argparse
import hashlib
import io
import json
import pathlib
import re
import shlex
import subprocess
import tempfile
import uuid
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
MODULES = {'java': ['androidide-javac', 'androidide-java-format', 'androidide-api-versions', 'androidide-java-language'],
           'xml': ['androidide-xml-language'], 'tooling': ['androidide-tooling']}
PROJECTS = {'java': {'ide-javac': 'androidide-javac', 'ide-javac-properties': 'androidide-javac/properties-generator',
                     'ide-java-format': 'androidide-java-format', 'ide-api-versions': 'androidide-api-versions', 'ide-java-language': 'androidide-java-language'},
            'xml': {'ide-xml-language': 'androidide-xml-language'},
            'tooling': {'ide-tooling': 'androidide-tooling', 'ide-jaxp': 'androidide-tooling/jaxp'}}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def failure_kind(code, stderr):
    if code != 255:
        return 'Remote builder command failed'
    if 'Host key verification failed' in stderr or 'REMOTE HOST IDENTIFICATION HAS CHANGED' in stderr:
        return 'SSH host-key verification failed; this does not establish builder shutdown'
    if 'Permission denied' in stderr:
        return 'SSH authentication failed; the remote SSH service responded'
    if 'timed out' in stderr:
        return 'This SSH connection attempt timed out; remote readiness remains unconfirmed'
    return 'SSH transport failed; remote readiness remains unconfirmed'


def stage(component, target):
    files = {}
    for name in MODULES[component]:
        directory = ROOT / 'third-party' / name
        lock = json.loads((directory / 'upstream-lock.json').read_text())
        actual = {str(p.relative_to(directory / 'upstream')) for p in (directory / 'upstream').rglob('*') if p.is_file()}
        if actual != set(lock['files']):
            raise ValueError('Upstream inventory differs: ' + name)
        for path, expected in lock['files'].items():
            if sha((directory / 'upstream' / path).read_bytes()) != expected:
                raise ValueError('Upstream source changed: ' + path)
        for path in sorted(directory.rglob('*')):
            relative = path.relative_to(directory)
            if not path.is_file():
                continue
            if relative.parts[0] in ('upstream', 'src', 'licenses', 'dependency-sources') or str(relative) in (
                'build.gradle', 'README.md', 'LICENSE', 'upstream-lock.json', 'tooling-component.properties', 'source-adaptations.json',
                'jaxp/build.gradle', 'formatter-source-adaptation.json',
                'properties-generator/build.gradle', 'dependency-lock.json'
            ) or relative.parts[:2] == ('jaxp', 'src'):
                if path.is_symlink():
                    raise ValueError('Source symlinks are unsupported: ' + str(path))
                files[str(path.relative_to(ROOT))] = path.read_bytes()
    for path in ['tools/ide/linux-subreaper.py', 'gradlew', 'gradlew.bat', 'gradle/wrapper/gradle-wrapper.jar', 'gradle/wrapper/gradle-wrapper.properties']:
        files[path] = (ROOT / path).read_bytes()
    if component == 'xml':
        package_script = ROOT / 'tools/ide/package-xml-component.py'
        files['tools/ide/package-xml-component.py'] = package_script.read_bytes()
    files['settings.gradle'] = ("pluginManagement { repositories { maven { url 'https://maven.aliyun.com/repository/gradle-plugin/' }; maven { url 'https://maven.aliyun.com/repository/public/' }; mavenCentral(); gradlePluginPortal() } }\n" +
        '\n'.join("include ':%s'\nproject(':%s').projectDir = file('third-party/%s')" %
        (name, name, directory) for name, directory in PROJECTS[component].items()) + '\n').encode()
    files['build.gradle'] = (("plugins { id 'org.jetbrains.kotlin.jvm' version '1.9.24' apply false; id 'org.jetbrains.kotlin.kapt' version '1.9.24' apply false }\n" if component in ('java', 'xml', 'tooling') else '')
        + "allprojects { repositories { maven { url 'https://maven.aliyun.com/repository/public/' }; maven { url 'https://maven.aliyun.com/repository/google/' }; mavenCentral(); google() } }\n").encode()
    files['gradle.properties'] = b'org.gradle.jvmargs=-Xmx1536M\norg.gradle.workers.max=2\ncompileSdkVersion=34\nkotlin.compiler.execution.strategy=in-process\n'
    with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as archive:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = (0o100755 if name == 'gradlew' else 0o100644) << 16
            archive.writestr(info, data)


def run(args):
    if not re.fullmatch(r'[A-Za-z0-9_.-]+@[A-Za-z0-9_.-]+', args.host):
        raise ValueError('Expected user@host')
    for value in [args.remote_root, args.jdk_home, args.sdk_home]:
        if not re.fullmatch(r'/[A-Za-z0-9_./-]+', value) or '..' in pathlib.PurePosixPath(value).parts:
            raise ValueError('Invalid remote path')
    options = ['-F', '/dev/null', '-o', 'IPQoS=none', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10', '-o', 'ServerAliveInterval=20',
               '-o', 'StrictHostKeyChecking=yes']
    if args.control_path:
        options += ['-o', 'ControlPath=' + args.control_path]
    if args.known_hosts:
        options += ['-o', 'UserKnownHostsFile=' + args.known_hosts]
    ssh = ['ssh', *options, '-p', str(args.port), args.host]
    scp = ['scp', *(['-O'] if args.legacy_scp else []), '-q', *options, '-P', str(args.port)]

    def remote(script, timeout=45):
        result = subprocess.run(ssh + ['python3 -c ' + shlex.quote(script)], capture_output=True, text=True, timeout=timeout)
        if result.returncode:
            raise RuntimeError(failure_kind(result.returncode, result.stderr) + '; stopped without local fallback.\n'
                               + result.stderr[-4000:] + result.stdout[-4000:])
        return json.loads(result.stdout)

    probe = remote('''import os,sys,shutil,subprocess,json,re
from pathlib import Path
root=Path(%r); jdk=Path(%r)
if sys.platform!='linux': raise SystemExit('Builder must be Linux')
java=jdk/'bin/java'
r=subprocess.run([str(java),'-version'],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,universal_newlines=True)
if r.returncode or not re.search(r'version "17\\.',r.stdout): raise SystemExit('Remote JDK17 is unavailable')
parent=root
while not parent.exists(): parent=parent.parent
free=shutil.disk_usage(str(parent)).free
if free < 3*1024**3: raise SystemExit('Remote builder needs at least 3GiB free disk')
available=next(int(line.split()[1])*1024 for line in Path('/proc/meminfo').read_text().splitlines() if line.startswith('MemAvailable:'))
for limit_file,usage_file in [('/sys/fs/cgroup/memory.max','/sys/fs/cgroup/memory.current'),('/sys/fs/cgroup/memory/memory.limit_in_bytes','/sys/fs/cgroup/memory/memory.usage_in_bytes')]:
 if Path(limit_file).is_file() and Path(usage_file).is_file():
  limit=Path(limit_file).read_text().strip()
  if limit.isdigit(): available=min(available,max(0,int(limit)-int(Path(usage_file).read_text().strip())))
if available < 3*1024**3: raise SystemExit('Remote builder needs at least 3GiB available memory')
print(json.dumps({'jdk':r.stdout.strip(),'free_disk_bytes':free,'available_memory_bytes':available}))
''' % (args.remote_root, args.jdk_home))
    print(json.dumps({'builder': f'{args.host}:{args.port}', 'probe': probe}, indent=2), flush=True)
    if args.probe_only:
        return
    job = args.remote_root.rstrip('/') + '/jobs/' + uuid.uuid4().hex
    component = args.component
    remote('import os,json; os.makedirs(%r); print(json.dumps({"job":%r}))' % (job, job))
    with tempfile.TemporaryDirectory(prefix='ide-remote-upload-') as temporary:
        source = io.BytesIO(); stage(component, source)
        payload = source.getvalue(); source_sha = sha(payload)
        subprocess.run(ssh + ['umask 077; cat > ' + shlex.quote(job + '/source.zip')],
                       input=payload, check=True, timeout=120)
        source.close(); del payload
        if component == 'xml':
            pin = dict(line.split('=', 1) for line in (ROOT / 'third-party/androidide-xml-language/tooling-component.properties').read_text().splitlines() if '=' in line)
            dependency = ROOT / f"build/ide-components/tooling-{pin['sha256']}.jar"
            if dependency.is_file() and dependency.stat().st_size == int(pin['size']) and sha(dependency.read_bytes()) == pin['sha256']:
                subprocess.run(scp + [str(dependency), args.host + ':' + job + '/tooling.jar'], check=True, timeout=120)
        print('Remote job: ' + job, flush=True)
        try:
            result = remote('''import os,json,subprocess,zipfile,hashlib,shutil
from pathlib import Path
job=Path(%r); component=%r; jdk=%r; sdk=%r; test_filters=%r
payload=(job/'source.zip').read_bytes()
if hashlib.sha256(payload).hexdigest()!=%r: raise SystemExit('Source upload checksum mismatch')
source=job/'source'; source.mkdir()
with zipfile.ZipFile(str(job/'source.zip')) as archive:
 for name in archive.namelist():
  if name.startswith('/') or '..' in Path(name).parts: raise SystemExit('Unsafe source entry')
 archive.extractall(str(source))
if component=='java':
 import urllib.request
 module=source/'third-party/androidide-api-versions'
 lock=json.loads((module/'dependency-lock.json').read_text())
 for entry in lock['files']:
  relative=entry.get('path','')
  if not relative.startswith('dependency-sources/'): continue
  if '..' in Path(relative).parts or not entry['url'].startswith('https://repo.maven.apache.org/maven2/'): raise SystemExit('Unsafe dependency source entry')
  target=module/relative
  if target.is_file(): data=target.read_bytes()
  else:
   candidates=list((Path.home()/'.gradle/caches/modules-2/files-2.1').rglob(entry['filename']))
   cached=next((p for p in candidates if hashlib.sha256(p.read_bytes()).hexdigest()==entry['sha256']),None)
   if cached: data=cached.read_bytes()
   else:
    with urllib.request.urlopen(entry['url'],timeout=45) as response: data=response.read(16*1024*1024+1)
  if len(data)>16*1024*1024 or hashlib.sha256(data).hexdigest()!=entry['sha256']: raise SystemExit('Dependency source checksum mismatch')
  target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(data)
if component=='xml' and (job/'tooling.jar').is_file():
 module=source/'third-party/androidide-xml-language'
 pin=dict(line.split('=',1) for line in (module/'tooling-component.properties').read_text().splitlines() if '=' in line)
 data=(job/'tooling.jar').read_bytes()
 if len(data)!=int(pin['size']) or hashlib.sha256(data).hexdigest()!=pin['sha256']: raise SystemExit('Tooling seed checksum mismatch')
 target=module/'build/dependencies/androidide-tooling.jar';target.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(str(job/'tooling.jar'),str(target))
env=dict(os.environ); env.update(ANDROID_HOME=sdk,JAVA_HOME=jdk,PATH=jdk+'/bin:'+env.get('PATH','/usr/bin:/bin'),TERMUX_IDE_REMOTE_BUILD='1',LANG='C.UTF-8',LC_ALL='C.UTF-8')
project_name='ide-tooling' if component=='tooling' else 'ide-'+component+'-language'
command=['sh','gradlew','--no-daemon','--max-workers=2','-Dorg.gradle.jvmargs=-Xmx1536m','-Pkotlin.compiler.execution.strategy=in-process',':'+project_name+':test']
for test_filter in test_filters: command.extend(['--tests',test_filter])
command.extend([':'+project_name+':serverJar','--console=plain'])
with (job/'build.log').open('w') as output:
 code=subprocess.call(['python3',str(source/'tools/ide/linux-subreaper.py'),'--']+command,cwd=str(source),env=env,stdout=output,stderr=subprocess.STDOUT)
if code: raise SystemExit((job/'build.log').read_text()[-12000:])
module='androidide-tooling' if component=='tooling' else 'androidide-'+component+'-language'
build=source/('third-party/'+module+'/build')
jar=build/('server/'+module+'.jar'); data=jar.read_bytes()
result={'component':component,'source_sha256':hashlib.sha256(payload).hexdigest(),'jar_sha256':hashlib.sha256(data).hexdigest(),'jar_bytes':len(data),'job':str(job)}
with zipfile.ZipFile(str(job/'result.zip'),'w',zipfile.ZIP_DEFLATED) as archive:
 archive.write(str(jar),'component.jar'); archive.write(str(job/'build.log'),'build.log')
 for test in sorted((build/'test-results/test').glob('TEST-*.xml')): archive.write(str(test),'tests/'+test.name)
 archive.writestr('result.json',json.dumps(result))
print(json.dumps(result))
''' % (job, component, args.jdk_home, args.sdk_home, args.tests, source_sha), timeout=1800)
        except Exception:
            print('Build stopped. Remote diagnostics retained in ' + job, flush=True)
            raise
        destination = ROOT / 'build/ide-remote' / component
        destination.mkdir(parents=True, exist_ok=True)
        bundle = destination / 'result.zip'
        subprocess.run(scp + [args.host + ':' + job + '/result.zip', str(bundle)], check=True, timeout=120)
        with zipfile.ZipFile(bundle) as archive:
            data = archive.read('component.jar')
            if sha(data) != result['jar_sha256'] or len(data) != result['jar_bytes'] or result['source_sha256'] != source_sha:
                raise ValueError('Remote artifact checksum mismatch')
            import xml.etree.ElementTree as ET
            tests = [ET.fromstring(archive.read(n)) for n in archive.namelist() if n.startswith('tests/') and n.endswith('.xml')]
            totals = {key: sum(int(t.get(key, 0)) for t in tests) for key in ['tests', 'failures', 'errors', 'skipped']}
            if not tests or totals['failures'] or totals['errors']:
                raise ValueError('Missing or failing remote test reports')
            module = 'androidide-tooling' if component == 'tooling' else f'androidide-{component}-language'
            artifact = ROOT / f'third-party/{module}/build/server/{module}.jar'
            artifact.parent.mkdir(parents=True, exist_ok=True)
            artifact.write_bytes(data)
            (destination / 'build.log').write_bytes(archive.read('build.log'))
        result.update(builder=f'{args.host}:{args.port}', jdk=probe['jdk'], tests=totals)
        (destination / 'result.json').write_text(json.dumps(result, indent=2) + '\n')
        print(json.dumps(result, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--component', choices=['java', 'xml', 'tooling'], required=True)
    parser.add_argument('--host', default='builder@120.24.191.156')
    parser.add_argument('--port', type=int, default=6013)
    parser.add_argument('--remote-root', default='/home/builder/ide-component-builder')
    parser.add_argument('--jdk-home', default='/home/builder/ide-component-builder/tools/jdk-17.0.10-corretto')
    parser.add_argument('--sdk-home', default='/home/builder/ide-component-builder/tools/android-sdk')
    parser.add_argument('--control-path')
    parser.add_argument('--known-hosts')
    parser.add_argument('--tests', action='append', default=[], help='Limit component tests to a Gradle class/method pattern')
    parser.add_argument('--legacy-scp', action='store_true', help='Use SCP protocol instead of SFTP for this builder')
    parser.add_argument('--probe-only', action='store_true', help='Check remote readiness without uploading or building')
    args = parser.parse_args()
    try:
        run(args)
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        parser.exit(1, str(error) + '\n')
