#!/usr/bin/env python3
"""Exercise the actual private-display adapter against Xvfb and real Xlib windows."""
import os
from pathlib import Path
import select
import subprocess
import tempfile
import time

repo = Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory(prefix="ide-linux-window-") as directory:
    work = Path(directory)
    for name, source in [
        ("adapter", repo / "termux-ui/src/main/assets/ide/linux-window.c"),
        ("client", repo / "termux-ui/src/test/resources/ide/linux-window-client.c"),
    ]:
        subprocess.run(["cc", "-std=c11", "-Wall", "-Wextra", "-Werror", str(source), "-lX11", "-o", str(work / name)], check=True)
    read_fd, write_fd = os.pipe()
    server = subprocess.Popen(["Xvfb", "-displayfd", str(write_fd), "-screen", "0", "1280x720x24", "-nolisten", "tcp"], pass_fds=(write_fd,))
    os.close(write_fd)
    adapter = None
    try:
        assert select.select([read_fd], [], [], 10)[0], "Xvfb startup timed out"
        display = os.read(read_fd, 32).decode().strip()
        assert display.isdecimal(), "No private Xvfb display"
        env = dict(os.environ, DISPLAY=":" + display)
        geometry = str(work / "geometry")
        adapter = subprocess.Popen([str(work / "adapter"), geometry], env=env)
        subprocess.run([str(work / "client"), geometry], env=env, check=True, timeout=20)
        subprocess.run([str(work / "client"), geometry, "oversized"], env=env, check=True, timeout=5)
        assert adapter.wait(timeout=5) == 65, "Oversized windows must fail explicitly instead of cropping"
        Path(geometry + ".ready").unlink()
        adapter = subprocess.Popen([str(work / "adapter"), geometry], env=env)
        deadline = time.monotonic() + 5
        while not Path(geometry + ".ready").exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        assert Path(geometry + ".ready").exists(), "Adapter restart timed out"
        adapter.terminate()
        assert adapter.wait(timeout=5) == 0
        assert server.poll() is None, "Adapter stopped a display it does not own"
        print("Passed: oversized windows rejected; adapter shutdown leaves the display alive")
    finally:
        os.close(read_fd)
        if adapter is not None and adapter.poll() is None:
            adapter.kill()
            adapter.wait(timeout=5)
        server.terminate()
        server.wait(timeout=5)
