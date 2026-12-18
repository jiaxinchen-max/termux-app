#!/usr/bin/env python3
"""Prepare Mesa's missing GLIBC dependency from a pinned original Debian archive.

No package scripts or archive paths are executed. Only the named AArch64 library
is published; native Termux packages do not provide a GLIBC libsensors package.
"""
import hashlib
import io
import os
from pathlib import Path
import sys
import tarfile
import urllib.request

NAME = "libsensors5_3.6.0-7_arm64.deb"
URL = "https://deb.debian.org/debian/pool/main/l/lm-sensors/" + NAME
SHA256 = "fd5533c6293d881d67e488ad0549c0b0351e1b770037a08018e5e88996cb95dc"


def extract_library(blob):
    if len(blob) != 51228 or hashlib.sha256(blob).hexdigest() != SHA256:
        raise ValueError("virgl_sensors_digest_mismatch")
    if blob[:8] != b"!<arch>\n":
        raise ValueError("virgl_sensors_archive_invalid")
    offset, data = 8, None
    while offset < len(blob):
        header = blob[offset:offset + 60]
        if len(header) != 60 or header[58:60] != b"`\n":
            raise ValueError("virgl_sensors_archive_invalid")
        size = int(header[48:58])
        member = header[:16].strip().rstrip(b"/")
        if member.startswith(b"data.tar"):
            if data is not None:
                raise ValueError("virgl_sensors_archive_duplicate")
            data = blob[offset + 60:offset + 60 + size]
        offset += 60 + size + size % 2
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:*") as archive:
        member = archive.getmember("./usr/lib/aarch64-linux-gnu/libsensors.so.5.0.0")
        if not member.isfile() or member.size > 1024 * 1024:
            raise ValueError("virgl_sensors_library_invalid")
        library = archive.extractfile(member).read()
    if library[:6] != b"\x7fELF\x02\x01" or library[18:20] != b"\xb7\x00":
        raise ValueError("virgl_sensors_architecture_invalid")
    return library


def main():
    root = Path(sys.argv[1])
    target = root / "lib" / "libsensors.so.5"
    # Respect a library maintained by the package manager, including valid symlinks.
    if target.is_file() and target.stat().st_size > 0:
        return
    with urllib.request.urlopen(URL, timeout=30) as response:
        library = extract_library(response.read(51229))
    target.parent.mkdir(parents=True, exist_ok=True)
    stage = target.with_name(target.name + ".stage." + str(os.getpid()))
    try:
        stage.write_bytes(library)
        stage.chmod(0o644)
        os.replace(stage, target)
    finally:
        stage.unlink(missing_ok=True)
    print("Prepared GLIBC libsensors.so.5 from", NAME)


if __name__ == "__main__":
    main()
