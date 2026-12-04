#!/usr/bin/env python3
"""Exercise a prebuilt XML service against a real SDK. Remote Linux only."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time


def verify(args):
    checks = []
    inventories = []
    timings = []
    ns = 'xmlns:a="http://schemas.android.com/apk/res/android"'
    with tempfile.TemporaryDirectory(prefix='ide-xml-sdk-') as tmp:
        root = Path(tmp)
        res = root / 'res'
        (res / 'layout').mkdir(parents=True)
        (res / 'values').mkdir()
        values = res / 'values/strings.xml'
        values.write_text('<resources><string name="disk">original</string></resources>')
        def complete(marked, name='res/layout/main.xml', cached=True):
            source = root / name
            source.write_text('<unchanged/>')
            params = dict(file=str(source), text=marked.replace('¦', ''), offset=marked.index('¦'), version=37,
                          projectIdentity='real-sdk', documents=[dict(file=str(values), text='<resources><string name="unsaved">draft</string></resources>')],
                          module=dict(resources=[str(res)], bootClasspaths=[str(args.platform / 'android.jar')]))
            if cached:
                params['sdkCacheDirectory'] = str(root / 'sdk-cache')
            request = json.dumps(dict(jsonrpc='2.0', id=1, method='xml/complete', params=params)).encode()
            frame = b'Content-Length: ' + str(len(request)).encode() + b'\r\n\r\n' + request
            started = time.monotonic()
            run = subprocess.run([str(args.java), '-Xmx512m', '-cp', str(args.component) + ':' + str(args.tooling), 'com.termux.ide.xml.Main'],
                                 input=frame, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=90)
            if run.returncode:
                raise RuntimeError(run.stderr.decode()[-4000:])
            response = json.loads(run.stdout.split(b'\r\n\r\n', 1)[1])
            assert 'error' not in response, response
            result = response['result']
            assert result['version'] == 37 and result['projectIdentity'] == 'real-sdk' and result['file'] == str(source)
            assert source.read_text() == '<unchanged/>'
            assert values.read_text() == '<resources><string name="disk">original</string></resources>'
            if 'inventory' in result:
                inventory = result['inventory']
                if cached:
                    inventories.append(inventory)
                timings.append(dict(cached=cached, elapsed_ms=round((time.monotonic() - started) * 1000),
                                    state=inventory.get('sdkCache'), name=name))
            return {item['name']: item for item in result['completions']}
        def check(label, marked, expected, name='res/layout/main.xml'):
            actual = complete(marked, name)
            baseline = complete(marked, name, cached=False)
            assert actual == baseline, (label, 'cached/uncached completion mismatch')
            assert set(expected) <= actual.keys(), (label, expected, list(actual)[:40], inventories[-1:])
            checks.append(label)
        check('sdk-widget', '<Text¦/>', ['TextView'])
        check('inherited-view-attribute', f'<TextView {ns} a:vis¦/>', ['a:visibility'])
        check('parent-layout-attribute', f'<LinearLayout {ns}><TextView a:layout_w¦/></LinearLayout>', ['a:layout_weight', 'a:layout_width'])
        check('real-enum', f'<LinearLayout {ns} a:orientation="ver¦"/>', ['vertical'])
        check('real-boolean', f'<TextView {ns} a:enabled="tr¦"/>', ['true'])
        check('real-flags', f'<TextView {ns} a:gravity="top|cen¦"/>', ['center', 'center_horizontal', 'center_vertical'])
        check('unsaved-resource', f'<TextView {ns} a:text="@string/un¦"/>', ['@string/unsaved'])
        check('layout-id', f'<LinearLayout {ns}><TextView a:id="@+id/button" a:nextFocusDown="@id/b¦"/></LinearLayout>', ['@id/button'])
        check('platform-resource', f'<TextView {ns} a:text="@android:string/ok¦"/>', ['@android:string/ok'])
        check('manifest-tag', '<manifest><uses-per¦/></manifest>', ['uses-permission'], 'AndroidManifest.xml')
        check('manifest-attribute', f'<manifest {ns}><application><activity a:exp¦/></application></manifest>', ['a:exported'], 'AndroidManifest.xml')
        check('manifest-boolean', f'<manifest {ns}><application><activity a:exported="tr¦"/></application></manifest>', ['true'], 'AndroidManifest.xml')
        assert inventories[0]['sdkCache'] == 'miss', inventories
        assert all(item['sdkCache'] == 'hit' for item in inventories[1:]), inventories
        assert not list((root / 'sdk-cache').glob('*.tmp'))
        report = dict(component_sha256=hashlib.sha256(args.component.read_bytes()).hexdigest(), platform=str(args.platform),
                      checks=checks, inventories=inventories, timings=timings,
                      separate_jvm_per_request=True, cached_uncached_results_identical=True)
        if args.report:
            args.report.write_text(json.dumps(report, indent=2) + '\n')
        print(json.dumps(report, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ['platform', 'component', 'tooling', 'java']:
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    if sys.platform != 'linux' or os.environ.get('TERMUX_IDE_REMOTE_BUILD') != '1':
        raise SystemExit('XML component verification runs only on the remote Linux builder.')
    verify(args)
