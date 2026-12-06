#!/usr/bin/env python3
"""Real-process acceptance tests. Run the same file on Linux and native Termux."""
import argparse, ctypes, errno, json, os, pathlib, pty, re, select, shutil, signal, subprocess, sys, tempfile, time


def birth(pid):
    return pathlib.Path('/proc/%d/stat' % pid).read_text().rsplit(')', 1)[1].split()[19]


def wait_for(test, timeout=25):
    until = time.monotonic() + timeout
    while time.monotonic() < until:
        if test(): return
        time.sleep(.025)
    raise AssertionError('timed out')


def has_pid(path):
    try: return path.read_text().strip().isdigit()
    except FileNotFoundError: return False


def gone(pid):
    return not pathlib.Path('/proc/%d' % pid).exists()


def run(helper, graphics=None):
    ctypes.CDLL(None).prctl(36, 1, 0, 0, 0)  # test harness also reaps the owner-death supervisor
    results = []
    active = []
    def report(message):
        results.append(message)
        print(message, flush=True)
    with tempfile.TemporaryDirectory(prefix='ide-supervisor-') as temporary:
        base = pathlib.Path(temporary)
        unrelated = subprocess.Popen([sys.executable, '-c', 'import time;time.sleep(120)'])
        try:
            def start(label, code, pty_mode=False):
                job = base / label;job.mkdir()
                command = [helper, str(os.getpid()), birth(os.getpid()), str(job), '--', sys.executable, '-c', code, str(job)]
                if pty_mode:
                    pid, fd = pty.fork()
                    if not pid: os.execv(helper, command)
                    return job, pid, fd
                process=subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
                active.append(process)
                return job, process

            job=base/'early-cancel';job.mkdir();(job/'supervisor.cancel').touch()
            proc=subprocess.Popen([helper,str(os.getpid()),birth(os.getpid()),str(job),'--',sys.executable,'-c',"raise RuntimeError('must not execute')"],stdout=subprocess.PIPE,stderr=subprocess.STDOUT);active.append(proc)
            assert proc.communicate(timeout=25)[0]==b'' and proc.returncode==143
            assert 'cleanup=complete' in (job/'supervisor.result').read_text()
            report('cancel before readiness prevents program execution')

            # The main exits before an orphan that detached from its original session.
            job, proc = start('normal', '''import os,sys,time,pathlib
p=os.fork()
if p==0:
 os.setsid();pathlib.Path(sys.argv[1]+'/child').write_text(str(os.getpid()));time.sleep(120);os._exit(0)
while not pathlib.Path(sys.argv[1]+'/child').exists() or not pathlib.Path(sys.argv[1]+'/child').read_text().strip():time.sleep(.01)
sys.exit(7)''')
            assert proc.communicate(timeout=25)[0] == b'' and proc.returncode == 7
            wait_for(lambda: gone(int((job/'child').read_text())))
            assert 'cleanup=complete' in (job/'supervisor.result').read_text()
            report('normal exit reaps detached background descendant, preserving exit 7')

            job, proc = start('stop', '''import os,sys,time,pathlib,signal
signal.signal(signal.SIGTERM,signal.SIG_IGN)
p=os.fork()
if p==0:
 os.setsid()
 if os.fork():os._exit(0)
 pathlib.Path(sys.argv[1]+'/grandchild').write_text(str(os.getpid()))
while True:time.sleep(1)''')
            wait_for(lambda: has_pid(job/'grandchild'))
            grandchild = int((job/'grandchild').read_text())
            (job/'supervisor.cancel').touch();(job/'supervisor.cancel').touch()
            proc.communicate(timeout=25)
            wait_for(lambda: gone(grandchild))
            assert proc.returncode == 137 and unrelated.poll() is None
            report('repeated Stop escalates ignored TERM; double-fork descendant reaped; unrelated process alive')

            job, pid, fd = start('pty', '''import os,sys,signal
assert os.isatty(0) and os.tcgetpgrp(0)==os.getpgrp()
print('READY',flush=True)
print('Hello '+input(),flush=True)
print('ERR',file=sys.stderr,flush=True)
sys.exit(4)''', True)
            output=b''
            until=time.monotonic()+25
            while b'READY' not in output and time.monotonic()<until:
                if select.select([fd],[],[],.2)[0]:output+=os.read(fd,8192)
            assert b'READY' in output, output
            os.write(fd,b'world\n')
            while True:
                try:
                    chunk=os.read(fd,8192)
                    if not chunk:break
                    output+=chunk
                except OSError as ex:
                    if ex.errno==errno.EIO:break
                    raise
            os.close(fd);_,status=os.waitpid(pid,0)
            assert os.waitstatus_to_exitcode(status)==4 and b'Hello world' in output and b'ERR' in output,output
            report('PTY foreground group, stdin, stdout, stderr and exit 4')

            job, pid, fd = start('interrupt', "import time;print('READY',flush=True);time.sleep(120)", True)
            ready=b''
            while b'READY' not in ready:
                assert select.select([fd],[],[],25)[0];ready+=os.read(fd,8192)
            os.write(fd,b'\x03')
            until=time.monotonic()+25
            while True:
                found,status=os.waitpid(pid,os.WNOHANG)
                if found:break
                assert time.monotonic()<until
                if select.select([fd],[],[],.05)[0]:
                    try:os.read(fd,8192)
                    except OSError:pass
            os.close(fd);assert os.waitstatus_to_exitcode(status)==130
            report('Ctrl-C reaches foreground application and preserves exit 130')

            # An interactive shell must be able to foreground a background job,
            # receive the terminal back after Ctrl-C, and then exit normally.
            job=base/'shell-jobs';job.mkdir();bash=shutil.which('bash');assert bash
            pid,fd=pty.fork()
            if not pid:
                os.environ['PS1']='IDE-SHELL> '
                os.execv(helper,[helper,str(os.getppid()),birth(os.getppid()),str(job),'--',bash,'--noprofile','--norc','-i'])
            data=b''
            def read_until(test):
                nonlocal data
                until=time.monotonic()+25
                while not test():
                    assert time.monotonic()<until, data
                    if select.select([fd],[],[],.1)[0]:data+=os.read(fd,8192)
            read_until(lambda:b'IDE-SHELL> ' in data)
            os.write(fd,b"sleep 120 &\nprintf 'BACKGROUND_PID=%s\\n' \"$!\"\nfg\n")
            read_until(lambda:re.search(rb'BACKGROUND_PID=([0-9]+)',data) is not None)
            background=int(re.search(rb'BACKGROUND_PID=([0-9]+)',data).group(1))
            wait_for(lambda:os.tcgetpgrp(fd)==background)
            data=b'';os.write(fd,b'\x03')
            read_until(lambda:b'IDE-SHELL> ' in data)
            os.write(fd,b'exit 9\n')
            read_until(lambda:b'exit\r\n' in data)
            _,status=os.waitpid(pid,0);os.close(fd)
            assert os.waitstatus_to_exitcode(status)==9 and gone(background),data
            assert 'cleanup=complete' in (job/'supervisor.result').read_text()
            report('interactive Bash background/fg/Ctrl-C returns terminal control and reaps jobs')

            job=base/'owner-death';job.mkdir()
            owner_code='''import os,sys,pathlib,subprocess,time
job=pathlib.Path(sys.argv[2]);stat=pathlib.Path('/proc/%d/stat'%os.getpid()).read_text().rsplit(')',1)[1].split()[19]
p=subprocess.Popen([sys.argv[1],str(os.getpid()),stat,str(job),'--',sys.executable,'-c',"import os,sys,time,pathlib;pathlib.Path(sys.argv[1]+'/child').write_text(str(os.getpid()));time.sleep(120)",str(job)],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
(job/'supervisor').write_text(str(p.pid))
time.sleep(120)'''
            owner=subprocess.Popen([sys.executable,'-c',owner_code,helper,str(job)]);active.append(owner)
            wait_for(lambda:has_pid(job/'child'))
            child=int((job/'child').read_text());sup=int((job/'supervisor').read_text())
            owner.kill();owner.wait()
            wait_for(lambda:(job/'supervisor.result').exists())
            _,status=os.waitpid(sup,0)
            assert os.waitstatus_to_exitcode(status)==143
            wait_for(lambda:gone(child))
            report('Android-style owner process death triggers cleanup and complete reap')

            for i in range(15):
                job,proc=start('repeat-%d'%i,'pass')
                assert proc.communicate(timeout=20)[0]==b'' and proc.returncode==0
                assert 'cleanup=complete' in (job/'supervisor.result').read_text()
            assert unrelated.poll() is None
            report('15 repeated runs complete with no remaining owned processes')
            if graphics:
                prefix=base/'usr';(prefix/'bin').mkdir(parents=True);(prefix/'tmp/.X11-unix').mkdir(parents=True)
                def executable(path,text):
                    path.write_text(text);path.chmod(0o700)
                bash=shutil.which('bash')
                executable(prefix/'bin/termux-x11', '#!'+sys.executable+'\nimport os,socket,time,signal,sys\ns=socket.socket(socket.AF_UNIX);s.bind(os.environ["PREFIX"]+"/tmp/.X11-unix/X85")\nsignal.signal(signal.SIGTERM,lambda *_:sys.exit(0))\ntime.sleep(120)\n')
                executable(prefix/'bin/dbus-run-session','#!'+bash+'\nshift\nexec "$@"\n')
                for scenario in ['stop','adapter-failed','occupied']:
                    job=base/('graphics-'+scenario);job.mkdir()
                    executable(job/'linux-window','#!'+bash+'\n'+('exit 12\n' if scenario=='adapter-failed' else 'touch "$1.ready"\nexec sleep 120\n'))
                    application=job/'application'
                    executable(application,'#!'+bash+'\nsetsid sleep 120 &\necho $! > "$IDE_JOB_DIR/app-child"\necho program-started\nsleep 120\n')
                    socket=prefix/'tmp/.X11-unix/X85'
                    if scenario=='occupied':socket.write_text('unrelated display')
                    environment=os.environ.copy();environment.update(PREFIX=str(prefix),HOME=str(base),IDE_JOB_DIR=str(job),IDE_LINUX_DISPLAY='640x480',PATH=str(prefix/'bin')+':'+os.environ['PATH'])
                    with (job/'log').open('wb') as log:
                        proc=subprocess.Popen([helper,str(os.getpid()),birth(os.getpid()),str(job),'--',bash,graphics,str(application)],env=environment,stdout=log,stderr=subprocess.STDOUT);active.append(proc)
                        if scenario=='stop':
                            wait_for(lambda:has_pid(job/'app-child'))
                            child=int((job/'app-child').read_text());proc.terminate()
                        proc.wait(timeout=25)
                    if scenario=='stop':assert proc.returncode==143;wait_for(lambda:gone(child))
                    elif scenario=='adapter-failed':assert proc.returncode==70;assert not (job/'app-child').exists()
                    else:assert proc.returncode==73
                    assert ('cleanup=complete' in (job/'supervisor.result').read_text()) and unrelated.poll() is None
                    if scenario=='occupied':assert socket.read_text()=='unrelated display';socket.unlink()
                    else:assert not socket.exists()
                    report('graphics '+scenario+': process reap, owned socket cleanup and unrelated display protection')
        finally:
            for child in active:
                if child.poll() is None: child.terminate()
                try: child.communicate(timeout=25)
                except subprocess.TimeoutExpired:
                    child.kill();child.communicate(timeout=25)
            unrelated.terminate();unrelated.wait()
    print(json.dumps({'passed':len(results),'scenarios':results},ensure_ascii=False,indent=2))

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('supervisor');parser.add_argument('--graphics');args=parser.parse_args()
    run(os.path.abspath(args.supervisor),os.path.abspath(args.graphics) if args.graphics else None)
