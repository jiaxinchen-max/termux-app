#!/usr/bin/env python3
"""Real x64 Wine/XTest regression for mouse/keyboard/gamepad coexistence.

Requires Wine10, Xvfb, MinGW, libX11/libXtst. Uses an isolated prefix and fake
Android UDP peer. Only the test copy's DOS builtin marker is changed to prevent
Wine silently substituting its host builtin DLL. Delivery DLLs remain untouched.
"""
import argparse
import ctypes as C
import ctypes.util
import hashlib
import json
import os
from pathlib import Path
import re
import socket
import struct
import subprocess
import sys
import threading
import time
from types import SimpleNamespace

sys.dont_write_bytecode = True
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--dll', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
parser.add_argument('--prefix', type=Path, required=True, help='Dedicated test prefix only')
parser.add_argument('--wine', default='/usr/lib/wine/wine64')
parser.add_argument('--wineserver', default='/usr/lib/wine/wineserver')
parser.add_argument('--expect-blocked', action='store_true', help='Confirm the known old-DLL counterexample')
args = parser.parse_args()
root = Path(__file__).resolve().parents[3]
out = args.output.resolve(); out.mkdir(parents=True, exist_ok=True)
assert str(args.prefix.resolve()).startswith(str(root/'build/agent-tmp/')), 'Use a scratch test prefix'
sys.path.insert(0, str(root/'termux-x11/tools/wine-bridge/tests'))
from integration import Session, wait_for
payload = args.dll.read_bytes()
assert payload[64:80] == b'Wine builtin DLL'
modified = payload[:64] + payload[64:80].replace(b'builtin', b'native ') + payload[80:]
assert len(payload) == len(modified)
assert all(69 <= i <= 75 for i, (a,b) in enumerate(zip(payload,modified)) if a != b)
(out/'dinput8.dll').write_bytes(modified)
# Record the actual PE export RVA and compare it with the probe's loaded function.
pe, = struct.unpack_from('<I', payload, 60)
section_count, = struct.unpack_from('<H', payload, pe+6)
optional_size, = struct.unpack_from('<H', payload, pe+20)
magic, = struct.unpack_from('<H', payload, pe+24)
assert magic == 0x20b, 'This host test requires an x86_64 PE'
sections = [struct.unpack_from('<IIII', payload, pe+24+optional_size+40*i+8) for i in range(section_count)]
def offset(rva):
    for virtual_size, va, raw_size, raw in sections:
        if va <= rva < va+max(virtual_size,raw_size): return raw+rva-va
    raise AssertionError(rva)
export_rva, = struct.unpack_from('<I', payload, pe+24+112)
exports = offset(export_rva)
count, funcs, names, ordinals = struct.unpack_from('<IIII', payload, exports+24)
expected_rva = None
for i in range(count):
    nrva, = struct.unpack_from('<I', payload, offset(names)+4*i)
    n = offset(nrva)
    if payload[n:payload.index(b'\0',n)] == b'DirectInput8Create':
        ordinal, = struct.unpack_from('<H', payload, offset(ordinals)+2*i)
        expected_rva, = struct.unpack_from('<I', payload, offset(funcs)+4*ordinal)
assert expected_rva
probe = out/'probe.exe'
subprocess.run(['x86_64-w64-mingw32-gcc','-std=c11','-O2','-Wall','-Wextra','-Werror','-municode','-mwindows','-static-libgcc','-Wl,--no-insert-timestamp','-o',str(probe),str(Path(__file__).with_name('shared-input-probe.c')),'-luser32','-ldinput8','-ldxguid'],check=True)
peer = socket.socket(socket.AF_INET,socket.SOCK_DGRAM)
peer.bind(('127.0.0.1',7947));peer.settimeout(.02)
done = threading.Event(); subscriptions = set(); peer_log = []; flood = threading.Event()
def state(button):
    return (bytes([9,1])+struct.pack('<ihbhhhh',3,button,-1,0,0,0,0)).ljust(64,b'\0')
def send_state(button):
    for addr in tuple(subscriptions): peer.sendto(state(button),addr)
def serve():
    while not done.is_set():
        try:
            data,addr=peer.recvfrom(4096)
            if data and data[0] == 8:
                if data[2]: subscriptions.add(addr)
                peer_log.append({'query':list(data[:3]),'port':addr[1]})
                peer.sendto((bytes([8])+struct.pack('<iBi',3,13,4)+b'Test').ljust(64,b'\0'),addr)
            elif data and data[0] == 10:
                subscriptions.discard(addr);peer_log.append({'release':addr[1]})
        except socket.timeout: pass
        except OSError:
            if done.is_set():break
            raise
        if flood.is_set():
            for _ in range(64): send_state(0)
thread = threading.Thread(target=serve,daemon=True);thread.start()
f=(out/'display-number').open('w+');log=(out/'xvfb.log').open('wb')
xvfb=subprocess.Popen(['Xvfb','-displayfd',str(f.fileno()),'-screen','0','1366x768x24','-nolisten','tcp'],pass_fds=(f.fileno(),),stdout=log,stderr=log)
session=None;display=None
results=[]
try:
    def number(): f.seek(0);return f.read().strip()
    display_number=wait_for(number,'Xvfb display')
    os.environ.update(DISPLAY=':'+display_number,WINEPREFIX=str(args.prefix.resolve()),WINEARCH='win64',WINEDEBUG='-all',WINEDLLOVERRIDES='dinput8=n')
    boot=subprocess.run([args.wine,'wineboot','-u'],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=60)
    (out/'wineboot.log').write_bytes(boot.stdout)
    assert boot.returncode == 0
    x=C.CDLL(ctypes.util.find_library('X11'));xt=C.CDLL(ctypes.util.find_library('Xtst'))
    x.XOpenDisplay.argtypes=[C.c_char_p];x.XOpenDisplay.restype=C.c_void_p
    x.XSync.argtypes=[C.c_void_p,C.c_int];x.XCloseDisplay.argtypes=[C.c_void_p]
    x.XKeysymToKeycode.argtypes=[C.c_void_p,C.c_ulong];x.XKeysymToKeycode.restype=C.c_uint
    xt.XTestFakeMotionEvent.argtypes=[C.c_void_p,C.c_int,C.c_int,C.c_int,C.c_ulong]
    xt.XTestFakeButtonEvent.argtypes=[C.c_void_p,C.c_uint,C.c_int,C.c_ulong]
    xt.XTestFakeKeyEvent.argtypes=[C.c_void_p,C.c_uint,C.c_int,C.c_ulong]
    display=x.XOpenDisplay(os.environ['DISPLAY'].encode());assert display
    base=SimpleNamespace(wine=args.wine,bridge=root/'termux-x11/src/main/assets/wine-bridge.exe',probe=probe)
    for use_pad in (False,True):
        session=Session(base,mode='child',extra=('gamepad',) if use_pad else (),options=('/borderless','1366x768'))
        wait_for(lambda:'borderless applied' in (session.directory/'bridge.log').read_text(),'program-only placement')
        wait_for(lambda:'left=0 ' in session.text() and 'key=0' in session.text(),'mouse and keyboard initially idle')
        loaded=re.search(r'create-rva=([0-9a-f]+)',session.text())
        assert loaded and int(loaded[1],16)==expected_rva,'Wine substituted a host DLL'
        if use_pad: assert 'pad-acquire=00000000' in session.text()
        xt.XTestFakeMotionEvent(display,0,300,200,0);x.XSync(display,0)
        widths=(.12,) if args.expect_blocked and use_pad else (.06,.12,.148)
        stages=('idle',) if args.expect_blocked or not use_pad else ('idle','flood','reacquired')
        for stage in stages:
            if stage=='flood': flood.set();time.sleep(.15)
            if stage=='reacquired':
                flood.clear();time.sleep(.3)
                Path(str(session.stop)+'.reacquire').touch()
                wait_for(lambda:'pad-reacquire=00000000' in session.text(),'gamepad reacquisition')
            start=len(session.text())
            for width in widths:
                xt.XTestFakeButtonEvent(display,1,1,0);x.XSync(display,0);time.sleep(width)
                xt.XTestFakeButtonEvent(display,1,0,0);x.XSync(display,0);time.sleep(.2)
            key=x.XKeysymToKeycode(display,ord('a'))
            xt.XTestFakeKeyEvent(display,key,1,0);x.XSync(display,0);time.sleep(.12)
            xt.XTestFakeKeyEvent(display,key,0,0);x.XSync(display,0);time.sleep(.3 if not args.expect_blocked else 2.5)
            events=session.text()[start:]
            expected=not (args.expect_blocked and use_pad)
            assert events.count('left=128 ')==(len(widths) if expected else 0),events
            if expected: assert events.count('left=0 ')==len(widths) and 'key=128' in events and 'key=0' in events,events
            results.append({'gamepad':use_pad,'stage':stage,'widths_ms':[round(w*1000) for w in widths],'events':events})
        if use_pad and not args.expect_blocked:
            flood.clear();time.sleep(.4)
            for button in (1,0,1,0):
                start=len(session.text());send_state(button)
                wait_for(lambda:f'pad={128 if button else 0}\n' in session.text()[start:],'gamepad state delivery')
        flood.clear()
        (out/('pad-events.txt' if use_pad else 'mouse-events.txt')).write_text(session.text())
        (out/('pad-bridge.log' if use_pad else 'mouse-bridge.log')).write_text((session.directory/'bridge.log').read_text())
        session.close();session=None
        wait_for(lambda:not subscriptions,'subscription cleanup')
    report={'status':'OldBlockingReproduced' if args.expect_blocked else 'Passed','dll_sha256':hashlib.sha256(payload).hexdigest(),'test_copy_sha256':hashlib.sha256(modified).hexdigest(),'test_copy_marker_only':True,'expected_create_rva':hex(expected_rva),'cases':results,'peer_log':peer_log,'limitations':'Host x86_64 Wine10 only; does not verify Android/WoW64/Hangover or game.'}
    (out/'result.json').write_text(json.dumps(report,indent=2)+'\n')
    print(report['status'],len(results),'mouse/keyboard coexistence cases; actual export RVA',hex(expected_rva))
finally:
    flood.clear()
    if session:session.close()
    if display:x.XCloseDisplay(display)
    done.set();thread.join(timeout=1);peer.close()
    if 'WINEPREFIX' in os.environ:subprocess.run([args.wineserver,'-k'],timeout=10,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    xvfb.terminate();xvfb.wait(timeout=5);f.close();log.close()
