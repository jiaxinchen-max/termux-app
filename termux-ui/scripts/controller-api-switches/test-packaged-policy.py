#!/usr/bin/env python3
"""Run the production GamepadApiPolicy DEX and its desugared library on Android.

No APK installation, app launch, or application-data writes. Only an isolated
temporary shell-owned DEX archive is pushed, executed by ART, and removed.
"""
import argparse
from functools import lru_cache
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import struct
import subprocess
import uuid
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('apk', type=Path)
parser.add_argument('output', type=Path)
parser.add_argument('--adb-host')
parser.add_argument('--adb-port', default='5037')
parser.add_argument('--serial', required=True)
parser.add_argument('--expect-newkeyset-failure', action='store_true')
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
sdk = Path(os.environ.get('ANDROID_SDK_ROOT', os.environ.get('ANDROID_HOME', '')))
jdk = Path(os.environ.get('JAVA_17_HOME', os.environ.get('JAVA_HOME', '')))
adb = [str(sdk / 'platform-tools/adb')]
if args.adb_host:
    adb += ['-H', args.adb_host]
adb += ['-P', args.adb_port, '-s', args.serial]
probe_class = 'PackagedGamepadPolicyProbe'
source = args.output / (probe_class + '.java')
source.write_text(r'''
import java.lang.reflect.*;
import java.util.*;

public final class PackagedGamepadPolicyProbe {
    private static Object policy;
    private static Object call(String name, Class<?>[] types, Object... values) throws Exception {
        Method method = policy.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(policy, values);
    }
    private static boolean register(int port, boolean api, boolean notify) throws Exception {
        return (Boolean) call("register", new Class<?>[]{int.class, boolean.class, boolean.class}, port, api, notify);
    }
    private static boolean allows(int port) throws Exception {
        return (Boolean) call("allows", new Class<?>[]{int.class}, port);
    }
    private static Set<Integer> subscriptions() throws Exception {
        Set<Integer> ports = new HashSet<>();
        for (Object port : (Iterable<?>) call("subscribedPorts", new Class<?>[0])) ports.add((Integer) port);
        return ports;
    }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Packaged policy lifecycle mismatch");
    }
    public static void main(String[] args) throws Exception {
        Constructor<?> ctor = Class.forName("com.termux.x11.controller.winhandler.GamepadApiPolicy").getDeclaredConstructor();
        ctor.setAccessible(true);
        policy = ctor.newInstance();
        check(register(7948, false, true));
        check(register(7948, false, true));
        check(register(7948, false, false));
        check(subscriptions().equals(Collections.singleton(7948)));
        register(40000, false, false);
        call("remove", new Class<?>[]{int.class}, 40000);
        check(subscriptions().equals(Collections.singleton(7948)));
        call("setEnabled", new Class<?>[]{boolean.class, boolean.class}, true, false);
        check(!allows(7948));
        register(7948, false, false);
        check(subscriptions().equals(Collections.singleton(7948)));
        call("setEnabled", new Class<?>[]{boolean.class, boolean.class}, false, true);
        check(allows(7948));
        call("remove", new Class<?>[]{int.class}, 7948);
        check(subscriptions().isEmpty() && !allows(7948));
        check(register(7948, false, true));
        call("clear", new Class<?>[0]);
        check(subscriptions().isEmpty() && !allows(7948));
        System.out.println("PACKAGED_GAMEPAD_POLICY_OK: constructor, duplicate/query, API toggle, release, reacquire, bridge stop");
    }
}
''')


def definitions(dex):
    """Read class_def descriptors, rather than matching mere DEX references."""
    assert dex[:4] == b'dex\n'
    _, strings = struct.unpack_from('<II', dex, 56)
    _, types = struct.unpack_from('<II', dex, 64)
    count, classes = struct.unpack_from('<II', dex, 96)

    @lru_cache(None)
    def descriptor(index):
        string_index, = struct.unpack_from('<I', dex, types + index * 4)
        offset, = struct.unpack_from('<I', dex, strings + string_index * 4)
        while dex[offset] & 0x80:
            offset += 1
        offset += 1
        return dex[offset:dex.index(b'\0', offset)].decode('utf-8')

    return [descriptor(struct.unpack_from('<I', dex, classes + i * 32)[0]) for i in range(count)]


subprocess.run([str(jdk / 'bin/javac'), '--release', '8', str(source)], check=True)
probe = args.output / 'probe.zip'
subprocess.run([str(sdk / 'build-tools/35.0.0/d8'), '--min-api', '26', '--output', str(probe),
                str(source.with_suffix('.class'))], check=True)
archive = args.output / 'packaged-policy.zip'
included = []
with zipfile.ZipFile(args.apk) as apk, zipfile.ZipFile(probe) as helper, \
        zipfile.ZipFile(archive, 'w', compression=zipfile.ZIP_DEFLATED) as out:
    for name in apk.namelist():
        if not re.fullmatch(r'classes\d*\.dex', name):
            continue
        data = apk.read(name)
        classes = definitions(data)
        if 'Lcom/termux/x11/controller/winhandler/GamepadApiPolicy;' in classes or any(c.startswith('Lj$/') for c in classes):
            index = len(included) + 1
            out.writestr('classes' + (str(index) if index > 1 else '') + '.dex', data)
            included.append({'entry': name, 'sha256': hashlib.sha256(data).hexdigest()})
    assert len(included) >= 2, 'Expected production policy and desugared-library DEX'
    out.writestr('classes' + str(len(included) + 1) + '.dex', helper.read('classes.dex'))

remote = '/data/local/tmp/termux-gamepad-policy-' + uuid.uuid4().hex[:12]
try:
    subprocess.run(adb + ['shell', 'mkdir -p ' + shlex.quote(remote)], check=True, timeout=30)
    subprocess.run(adb + ['push', str(archive), remote + '/probe.zip'], check=True, timeout=120)
    result = subprocess.run(adb + ['shell', '/apex/com.android.art/bin/dalvikvm64 -cp ' +
                                  shlex.quote(remote + '/probe.zip') + ' ' + probe_class],
                            text=True, capture_output=True, timeout=45)
    log = result.stdout + result.stderr
    (args.output / 'device-run.log').write_text(log)
    if args.expect_newkeyset_failure:
        assert result.returncode != 0 and 'NoSuchMethodError' in log and 'newKeySet' in log, log
        status = 'Reproduced_PackagedNewKeySetCrash'
    else:
        assert result.returncode == 0 and 'PACKAGED_GAMEPAD_POLICY_OK' in log, log
        status = 'Passed_ActualPackagedDexOnAndroid'
    evidence = {'status': status, 'serial': args.serial, 'apk_sha256': hashlib.sha256(args.apk.read_bytes()).hexdigest(),
                'packaged_dex': included, 'exit_code': result.returncode, 'apk_installed': False,
                'app_data_modified': False, 'limitation': 'Standalone ART process; does not verify game activity or game input'}
    (args.output / 'result.json').write_text(json.dumps(evidence, indent=2) + '\n')
    print(status, flush=True)
    print(log, flush=True)
finally:
    subprocess.run(adb + ['shell', 'rm -f ' + shlex.quote(remote + '/probe.zip') +
                         ' && rmdir ' + shlex.quote(remote)], check=True, timeout=30)
