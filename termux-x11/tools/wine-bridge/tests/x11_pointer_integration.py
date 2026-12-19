#!/usr/bin/env python3
"""Exercise program-only Wine via real X11/XTest events, without a desktop or WM."""
import argparse
import ctypes as C
import ctypes.util
import json
import os
from pathlib import Path
import subprocess
import time
from integration import Session, wait_for, windows


def foreground(args, directory, stop, hwnd):
    result = directory / f'focus-{time.monotonic_ns()}'
    subprocess.run([args.wine, str(args.probe), windows(result), windows(stop), 'inspect', str(hwnd)],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
    return int(next(line.split('=', 1)[1] for line in result.read_text().splitlines()
                    if line.startswith('foreground=')))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--wine', required=True)
    parser.add_argument('--bridge', required=True, type=Path)
    parser.add_argument('--probe', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    args.bridge = args.bridge.resolve(); args.probe = args.probe.resolve()
    x = C.CDLL(ctypes.util.find_library('X11'))
    xt = C.CDLL(ctypes.util.find_library('Xtst'))
    x.XOpenDisplay.argtypes = [C.c_char_p]; x.XOpenDisplay.restype = C.c_void_p
    x.XCloseDisplay.argtypes = [C.c_void_p]
    x.XSync.argtypes = [C.c_void_p, C.c_int]
    x.XKeysymToKeycode.argtypes = [C.c_void_p, C.c_ulong]; x.XKeysymToKeycode.restype = C.c_uint
    xt.XTestFakeMotionEvent.argtypes = [C.c_void_p,C.c_int,C.c_int,C.c_int,C.c_ulong]
    xt.XTestFakeButtonEvent.argtypes = [C.c_void_p,C.c_uint,C.c_int,C.c_ulong]
    xt.XTestFakeKeyEvent.argtypes = [C.c_void_p,C.c_uint,C.c_int,C.c_ulong]
    display = x.XOpenDisplay(os.environ['DISPLAY'].encode())
    assert display, 'Isolated X display required'
    results = []
    try:
        for mode in ('child', 'inactive'):
            session = Session(args, mode=mode, options=('/borderless','1024x768'))
            print('mode', mode, 'fixture', session.directory, flush=True)
            try:
                wait_for(lambda: 'borderless applied' in (session.directory/'bridge.log').read_text(), 'program-only placement')
                # With no desktop/WM the bridge must activate even an initially inactive program.
                wait_for(lambda: any(line.startswith('focused=') for line in session.text().splitlines()),
                         'program-only startup foreground focus', seconds=3)
                xt.XTestFakeMotionEvent(display,0,300,200,0); x.XSync(display,0)
                xt.XTestFakeButtonEvent(display,1,1,0); x.XSync(display,0); time.sleep(.08)
                xt.XTestFakeButtonEvent(display,1,0,0); x.XSync(display,0)
                key = x.XKeysymToKeycode(display,ord('a'))
                xt.XTestFakeKeyEvent(display,key,1,0); x.XSync(display,0)
                xt.XTestFakeKeyEvent(display,key,0,0); x.XSync(display,0)
                wait_for(lambda: all(line in session.text() for line in
                    ('mouse-down\n','mouse-up\n','mouse-foreground=1\n','key-down=65\n','key-up=65\n')),
                    'X11 mouse and keyboard in program-only mode')
                results.append({'mode':mode,'input':'XTest','events':session.text(),'fixture':str(session.directory)})
            finally:
                session.close()
        # Exercise the guards while startup activation attempts are still pending,
        # not only after a main window has already consumed its activation budget.
        for blocker in ('external', 'dialog'):
            unrelated = None
            session = None
            try:
                if blocker == 'external':
                    import tempfile
                    directory = Path(tempfile.mkdtemp(prefix='wb-focus-'))
                    other_log, other_stop = directory / 'events', directory / 'stop'
                    unrelated = subprocess.Popen([args.wine, str(args.probe), windows(other_log),
                        windows(other_stop), 'child'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    hwnd = int(wait_for(lambda: next((line.split('=', 1)[1] for line in
                        other_log.read_text().splitlines() if line.startswith('hwnd=')), None)
                        if other_log.exists() else None, 'external foreground window'))
                    wait_for(lambda: foreground(args, directory, other_stop, hwnd) == hwnd,
                             'external startup focus')
                session = Session(args, mode='inactive', options=('/borderless', '1024x768'))
                if blocker == 'dialog':
                    wait_for(lambda: 'hwnd=' in session.text(), 'inactive parent')
                    Path(str(session.stop) + '.dialog').touch()
                    line = wait_for(lambda: next((line for line in session.text().splitlines()
                        if line.startswith('dialog-geometry=')), None), 'startup modal')
                    hwnd = int(line.split('=', 1)[1].split(',')[1])
                wait_for(lambda: 'borderless applied' in (session.directory/'bridge.log').read_text(),
                         'placement with foreground blocker')
                time.sleep(3)
                assert foreground(args, session.directory, session.stop, hwnd) == hwnd, blocker
                results.append({'mode': 'inactive', 'foreground_guard': blocker,
                                'fixture': str(session.directory)})
            finally:
                if session is not None:
                    session.close()
                if unrelated is not None:
                    other_stop.touch()
                    unrelated.wait(timeout=10)
    finally:
        x.XCloseDisplay(display)
    args.output.write_text(json.dumps({'passed':results},indent=2)+'\n')
    print(f'{len(results)} X11 program-only input scenarios passed')


if __name__ == '__main__':
    main()
