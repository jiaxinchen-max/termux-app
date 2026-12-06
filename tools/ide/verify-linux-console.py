#!/usr/bin/env python3
"""Exercise the production console runner through real controlling PTYs, with no X11."""
import errno
import fcntl
import json
import os
from pathlib import Path
import pty
import re
import select
import shutil
import signal
import struct
import subprocess
import tempfile
import termios
import time


def runner_source(repo):
    source = (repo / 'termux-ui/src/main/java/com/termux/ui/ide/IdeProcessIdentity.java').read_text()
    constant = re.search(r'CONSOLE_RUNNER_SCRIPT = (.*?);\n', source, re.S).group(1)
    return ''.join(json.loads('"' + value + '"') for value in re.findall(r'"((?:\\.|[^"\\])*)"', constant))


class Run:
    def __init__(self, directory, runner, program):
        self.directory = directory
        self.output = b''
        self.pid, self.fd = pty.fork()
        self.finished = False
        if self.pid == 0:
            os.chdir(directory)
            os.environ['IDE_JOB_DIR'] = str(directory)
            os.environ['TERM'] = 'xterm-256color'
            os.environ.pop('DISPLAY', None)
            os.environ.pop('WAYLAND_DISPLAY', None)
            os.execvp('bash', ['bash', str(runner), str(program)])

    def read_until(self, expected, timeout=6):
        deadline = time.monotonic() + timeout
        while expected not in self.output and time.monotonic() < deadline:
            if select.select([self.fd], [], [], .1)[0]:
                try:
                    part = os.read(self.fd, 65536)
                except OSError as error:
                    if error.errno == errno.EIO:
                        break
                    raise
                if not part:
                    break
                self.output += part
        assert expected in self.output, (expected, self.output)
        return self.output

    def wait(self, timeout=7):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            pid, status = os.waitpid(self.pid, os.WNOHANG)
            if pid:
                self.finished = True
                return os.waitstatus_to_exitcode(status)
            time.sleep(.02)
        raise AssertionError('console process did not finish')

    def close(self):
        if not self.finished:
            try:
                os.killpg(self.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            os.waitpid(self.pid, 0)
        os.close(self.fd)


def verify(repo):
    with tempfile.TemporaryDirectory(prefix='ide console verify ') as temporary:
        root = Path(temporary)
        runner = root / 'runner.sh'
        runner.write_text(runner_source(repo))
        subprocess.run(['bash', '-n', str(runner)], check=True)
        # Compile the actual offline console template, independent of GUI packages.
        template = repo / 'termux-ui/src/main/assets/ide/linux/console'
        subprocess.run(['cmake', '-S', str(template), '-B', str(root / 'template-build'), '-G', 'Ninja'], check=True, stdout=subprocess.DEVNULL)
        subprocess.run(['cmake', '--build', str(root / 'template-build')], check=True, stdout=subprocess.DEVNULL)
        program = root / 'program with spaces'
        source = root / 'probe.c'
        source.write_text(r'''#include <stdio.h>
#include <unistd.h>
#include <sys/ioctl.h>
int main(void) {
  char line[80]; struct winsize size;
  printf("tty=%d%d%d\n\033[31mready\033[0m\n", isatty(0), isatty(1), isatty(2)); fflush(stdout);
  if (!fgets(line, sizeof(line), stdin)) return 4;
  ioctl(0, TIOCGWINSZ, &size);
  printf("size=%dx%d\nstdout=%s", size.ws_col, size.ws_row, line);
  fprintf(stderr, "stderr=visible\n"); return 7;
}
''')
        compiler = shutil.which('cc') or shutil.which('clang')
        subprocess.run([compiler, '-Wall', '-Wextra', '-Werror', str(source), '-o', str(program)], check=True)
        run = Run(root, runner, program)
        try:
            run.read_until(b'ready')
            assert b'tty=111' in run.output
            assert b'\x1b[31m' in run.output
            # Window recreation/reattachment is view-only; resizing the existing PTY keeps the PID.
            fcntl.ioctl(run.fd, termios.TIOCSWINSZ, struct.pack('HHHH', 30, 100, 0, 0))
            os.write(run.fd, b'Ada\n')
            run.read_until(b'stderr=visible')
            assert b'stdout=Ada' in run.output and b'size=100x30' in run.output
            assert run.wait() == 7
        finally:
            run.close()
        print('PASS: controlling PTY, stdin, stdout/stderr, ANSI, argv spaces, resize, exit=7')
        run = Run(root, runner, program)
        try:
            run.read_until(b'ready')
            os.write(run.fd, b'\x04')
            assert run.wait() == 4
        finally:
            run.close()
        print('PASS: terminal EOF reaches stdin, exit=4')
        run = Run(root, runner, program)
        try:
            run.read_until(b'ready')
            os.write(run.fd, b'\x03')
            assert run.wait() == 130
        finally:
            run.close()
        print('PASS: Ctrl-C reaches foreground program, exit=130')
        run = Run(root, runner, root / 'template-build/hello')
        try:
            run.read_until(b'Enter your name:')
            os.write(run.fd, b'Termux\n')
            run.read_until(b'Hello, Termux')
            assert run.wait() == 0
        finally:
            run.close()
        print('PASS: actual Console C template builds and runs interactively, exit=0')
        stubborn = root / 'stubborn program'
        stubborn.write_text('#!' + shutil.which('bash') + '\ntrap "" TERM HUP\nsleep 60 &\nprintf "%s" "$!" > "$IDE_JOB_DIR/child"\necho stubborn-ready\nwait\n')
        stubborn.chmod(0o700)
        unrelated = subprocess.Popen(['sleep', '60'])
        run = Run(root, runner, stubborn)
        try:
            run.read_until(b'stubborn-ready')
            pid = int((root / 'pid').read_text())
            assert pid == run.pid and os.getpgid(pid) == pid and os.getsid(pid) == pid
            command = Path('/proc') / str(pid) / 'cmdline'
            assert str(runner).encode() in command.read_bytes().split(b'\0')
            child = int((root / 'child').read_text())
            os.killpg(pid, signal.SIGTERM)
            time.sleep(.1)
            assert os.getsid(pid) == pid  # Leader remains available for checked KILL fallback.
            os.killpg(pid, signal.SIGKILL)
            assert run.wait() == -signal.SIGKILL
            child_stat = Path('/proc') / str(child) / 'stat'
            if child_stat.exists():
                assert child_stat.read_text().split(') ')[1].split()[0] == 'Z'
            assert unrelated.poll() is None
        finally:
            run.close()
            unrelated.kill()
            unrelated.wait()
        print('PASS: TERM/KILL stops private process group including stubborn child; unrelated process survives')
    print('PASS: all 5 console PTY integration scenarios')


if __name__ == '__main__':
    verify(Path(__file__).resolve().parents[2])
