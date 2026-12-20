#!/usr/bin/env python3
"""Assert actual Win32 Unicode EDIT contents. Requires isolated DISPLAY/WINEPREFIX."""
import argparse
import json
from pathlib import Path
import socket
import struct
import subprocess
import tempfile
import time
from integration import wait_for, windows


def packet(code, client, request, epoch=0, total=0, offset=0, window=0, pid=0, units=b''):
    value = bytearray(64)
    struct.pack_into('<BBBBQQIHHQI', value, 0, code, 1, 0, len(units)//2,
                     epoch, client, request, total, offset, window, pid)
    value[40:40+len(units)] = units
    assert len(value) == 64
    return value


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--wine', required=True)
    parser.add_argument('--bridge', required=True, type=Path)
    parser.add_argument('--probe', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    args.bridge = args.bridge.resolve(); args.probe = args.probe.resolve()
    results = []
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as android:
        android.bind(('127.0.0.1', 7947)); android.settimeout(.3)
        client, request = 873625, 0

        def send(value): android.sendto(value, ('127.0.0.1', 7946))

        def receive(code, req):
            deadline = time.monotonic()+5
            while time.monotonic() < deadline:
                try: value, source = android.recvfrom(256)
                except socket.timeout: continue
                assert source == ('127.0.0.1', 7946) and len(value) == 64
                if value[0] == code and struct.unpack_from('<QI', value, 12) == (client, req): return value
            raise AssertionError(f'No reply for command {code}, request {req}')

        def hello():
            nonlocal request
            request += 1
            send(packet(32, client, request))
            response = receive(32, request)
            assert response[2] == 1, list(response)
            return dict(client=client, request=request, epoch=struct.unpack_from('<Q', response, 4)[0],
                        window=struct.unpack_from('<Q', response, 28)[0], pid=struct.unpack_from('<I', response, 36)[0])

        def content(path):
            try:
                return next((line[5:] for line in path.read_text().splitlines() if line.startswith('text=')), None)
            except FileNotFoundError: return None

        def service_present():
            # explorer does not inherit the child's stderr on every Wine build.
            send(packet(32,client,999999))
            deadline=time.monotonic()+.5
            while time.monotonic()<deadline:
                try: value,_=android.recvfrom(256)
                except socket.timeout: return False
                if len(value)==64 and value[0]==32 and struct.unpack_from('<I',value,20)[0]==999999:return True
            return False

        for mode in ('program-only', 'desktop-program', 'desktop-service'):
            directory = Path(tempfile.mkdtemp(prefix='wine-text-'))
            output, stop = directory/'contents', directory/'stop'
            log = (directory/'bridge.log').open('wb')
            child = None
            desktop = f'/desktop=WineText{mode},1024x768'
            if mode == 'program-only':
                command = [str(args.bridge), '/borderless', '1024x768', windows(args.probe), windows(output), windows(stop)]
            elif mode == 'desktop-program':
                command = ['explorer', desktop, windows(args.bridge), windows(args.probe), windows(output), windows(stop)]
            else:
                command = ['explorer', desktop, windows(args.bridge), '/desktop-service']
            process = subprocess.Popen([args.wine, *command], stdout=log, stderr=subprocess.STDOUT)
            try:
                if mode == 'desktop-service':
                    wait_for(service_present, 'desktop bridge startup', seconds=20)
                    child = subprocess.Popen([args.wine, 'explorer', desktop, windows(args.probe), windows(output), windows(stop)],
                                             stdout=log, stderr=subprocess.STDOUT)
                wait_for(lambda: content(output) is not None, 'Unicode editor', seconds=20)
                time.sleep(1)
                transaction = hello()
                text = '中文你好 Test '+('a'*11)+'🙂'+'，继续输入，不丢字。'
                utf16 = text.encode('utf-16-le'); total = len(utf16)//2
                send(packet(33, total=total, **transaction))
                chunks = [(offset, utf16[offset*2:(offset+12)*2]) for offset in range(0, total, 12)]
                for offset, units in reversed(chunks):
                    send(packet(34, total=total, offset=offset, units=units, **transaction))
                    send(packet(34, total=total, offset=offset, units=units, **transaction))
                send(packet(35, **transaction)); assert receive(36, request)[2] == 1
                send(packet(35, **transaction)); assert receive(36, request)[2] == 1
                expected=''.join(f'{int.from_bytes(utf16[i:i+2],"little"):04x}' for i in range(0,len(utf16),2))
                wait_for(lambda: content(output) == expected, 'exact Unicode EDIT value')
                time.sleep(.2); assert content(output) == expected, 'duplicate COMMIT injected twice'
                # Missing data, stale Wine epoch and broken UTF-16 must leave the actual editor untouched.
                transaction = hello();send(packet(33,total=2,**transaction));send(packet(35,**transaction))
                assert receive(36,request)[2] == 2
                transaction = hello();transaction['epoch'] ^= 1
                send(packet(33,total=2,**transaction));assert receive(36,request)[2] == 2
                transaction = hello();send(packet(33,total=1,**transaction))
                send(packet(34,total=1,units=b'\x00\xd8',**transaction));send(packet(35,**transaction))
                assert receive(36,request)[2] == 2
                time.sleep(.2);assert content(output) == expected
                results.append(dict(mode=mode,passed=True,text=text,actual_utf16=content(output),fixture=str(directory),
                                    checks=['real EDIT contents','Chinese/Latin/emoji/punctuation','fragment reorder/duplicates',
                                            'COMMIT idempotence','missing fragment','stale Wine epoch','invalid UTF16']))
            finally:
                stop.touch()
                if child:
                    child.wait(timeout=10)
                if mode == 'desktop-service':
                    send(bytes(64))  # explicit EXIT to this isolated service
                    wait_for(lambda: not service_present(), 'desktop bridge shutdown')
                else:
                    process.wait(timeout=10)
                if process.poll() is None: process.terminate();process.wait(timeout=10)
                log.close()
    args.output.write_text(json.dumps({'passed':results},ensure_ascii=False,indent=2)+'\n')
    print(f'{len(results)} real Wine Unicode EDIT scenarios passed')


if __name__ == '__main__': main()
