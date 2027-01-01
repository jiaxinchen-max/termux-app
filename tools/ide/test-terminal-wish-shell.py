#!/usr/bin/env python3
"""Exercise the terminal wish Bash hooks with a real PTY."""

import errno
import os
from pathlib import Path
import pty
import select
import signal
import sys
import tempfile
import time


def exercise(bash: str, rc: Path, temp: Path) -> None:
    token = temp.name
    (temp / ".bashrc").write_text("PS1='WISH$ '\nPS2='MORE> '\n")
    pid, fd = pty.fork()
    if not pid:
        os.chdir(temp)
        env = dict(os.environ, HOME=str(temp), PREFIX=str(temp), TERM="xterm-256color",
                   TERMUX_WISH_DIRECTORY=str(temp), PS1="WISH$ ", PS2="MORE> ",
                   LANG="C.UTF-8", LC_ALL="C.UTF-8", INPUTRC="/dev/null")
        os.execve(bash, [bash, "--rcfile", str(rc), "-i"], env)

    def receive(*expected: str) -> str:
        expiry = time.monotonic() + 3
        output = bytearray()
        while time.monotonic() < expiry and select.select([fd], [], [], max(0, expiry - time.monotonic()))[0]:
            try:
                output.extend(os.read(fd, 65536))
            except OSError as error:
                if error.errno != errno.EIO:
                    raise
                break
            text = output.decode(errors="replace")
            if all(part in text for part in expected):
                return text
        raise AssertionError(f"Expected {expected!r}, received {output.decode(errors='replace')!r}")

    def send(value: str, *expected: str) -> str:
        os.write(fd, value.encode())
        return receive(*expected)

    def event(kind: str, prompt: int, value: str = "") -> str:
        return f"\x1b]777;termux-wish;{token};{kind};{prompt};{value}\x07"

    def ready(prompt: int) -> str:
        return event("ready", prompt)

    action = temp / "action"
    try:
        receive(ready(1), "WISH$ ")
        assert os.tcgetpgrp(fd) == pid
        out = send("pwd\r", event("busy", 1), str(temp), ready(2))
        assert "question;" not in out
        first = "看看当前目录各子目录占多少空间"
        send(first + "\r", event("question", 2, first), ready(3))
        second = "du 和 df 有什么区别？"
        send(second + "\r", event("question", 3, second), ready(4))
        out = send("gti status\r", event("busy", 4), ready(5))
        assert "question;" not in out and ("command not found" in out or "No command gti found" in out)
        send("printf '%s\\n' '\r", "MORE> ")
        out = send("中文多行'\r", "\r\n中文多行\r\n", ready(6))
        assert "question;" not in out
        action.write_text('6\nfirst\nprintf "approved\\n"\n')
        out = send("\x1b[?777;2~", event("staged", 6, "first"))
        assert "\rapproved\r\n" not in out
        send("\r", "\rapproved\r\n", ready(7))
        action.write_text('6\nstale\nprintf "unexpected\\n"\n')
        send("\x1b[?777;2~", event("rejected", 7, "stale"))
        send("draft", "draft")
        action.write_text('7\ndraft\nprintf "unexpected\\n"\n')
        out = send("\x1b[?777;2~", event("rejected", 7, "draft"))
        assert "staged;" not in out
        send("\x15read -r value; printf '<%s>\\n' \"$value\"\r", event("busy", 7))
        out = send("这是前台输入\r", "<这是前台输入>", ready(8))
        assert "question;" not in out
        send("sleep 1\r", event("busy", 8))
        deadline = time.monotonic() + 0.7
        while os.tcgetpgrp(fd) == pid and time.monotonic() < deadline:
            time.sleep(0.01)
        assert os.tcgetpgrp(fd) != pid
        receive(ready(9))
        send("exit\r", event("busy", 9), "exit")
    finally:
        os.close(fd)
        try:
            os.kill(pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        os.waitpid(pid, 0)


if __name__ == "__main__":
    bash = sys.argv[1] if len(sys.argv) > 1 else "/bin/bash"
    rc = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else (
        Path(__file__).resolve().parents[2] / "app/src/main/assets/terminal-wish.bash"
    )
    temp_base = sys.argv[3] if len(sys.argv) > 3 else None
    with tempfile.TemporaryDirectory(prefix="terminal-wish-", dir=temp_base) as directory:
        exercise(bash, rc, Path(directory))
    print("Terminal Wish PTY checks passed")
