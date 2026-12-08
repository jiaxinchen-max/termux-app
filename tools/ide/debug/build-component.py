#!/usr/bin/env python3
"""Build and package the optional Linux Java debugger bridge on the component builder."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[3]
DEBUG = ROOT / "tools/ide/debug"
RELEASE = "https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/"
MANIFEST = (
    b"Manifest-Version: 1.0\r\nMain-Class: com.termux.ide.debug.DebugAgent\r\n"
    b"Termux-Debug-Agent-Protocol: 1\r\n\r\n"
)


def archive(target, files):
    with ZipFile(target, "w") as archive_file:
        for name, data in sorted(files.items()):
            entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.compress_type = ZIP_DEFLATED
            entry.external_attr = 0o100644 << 16
            archive_file.writestr(entry, data)


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def build(destination):
    if sys.platform != "linux" or os.environ.get("TERMUX_IDE_REMOTE_BUILD") != "1":
        raise SystemExit("The Java debugger bridge must be built on the remote Linux builder")
    java_home = Path(os.environ["JAVA_HOME"])
    javac, java = java_home / "bin/javac", java_home / "bin/java"
    javac_version = subprocess.check_output([str(javac), "-version"], universal_newlines=True).strip()
    if not javac_version.startswith("javac 17."):
        raise SystemExit("Java debugger bridge requires JDK 17")
    sources = sorted([*(DEBUG / "src").rglob("*.java"), *(DEBUG / "common").rglob("*.java")])
    destination.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temporary:
        classes = Path(temporary) / "classes"
        classes.mkdir()
        subprocess.run([str(javac), "--release", "17", "-encoding", "UTF-8", "-d", str(classes),
                        *(str(path) for path in sources)],
                       check=True, timeout=60)
        jar = Path(temporary) / "debug-agent.jar"
        archive(jar, {"META-INF/MANIFEST.MF": MANIFEST, "LICENSE.md": (ROOT / "LICENSE.md").read_bytes(),
                      **{path.relative_to(classes).as_posix(): path.read_bytes()
                         for path in classes.rglob("*.class")}})
        hello = subprocess.run([str(java), "--add-modules", "jdk.jdi", "-jar", str(jar)], input=b"",
                               stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True, timeout=15).stdout
        if int.from_bytes(hello[:4], "big") != len(hello) - 4 or hello[4:] != b"MA==\taGVsbG8=\tMQ==":
            raise RuntimeError("Unexpected debugger protocol handshake")
        digest = sha(jar)
        name = f"ide-debug-agent-{digest}.jar"
        binary = destination / name
        binary.write_bytes(jar.read_bytes())
    source = destination / f"ide-debug-agent-source-{digest}.zip"
    corresponding_sources = {
        path.relative_to(ROOT).as_posix(): path.read_bytes()
        for path in [*sources, ROOT / "LICENSE.md", Path(__file__).resolve()]
    }
    corresponding_sources["README.md"] = (
        b"On the Linux builder with JAVA_HOME pointing to JDK 17, run:\n"
        b"TERMUX_IDE_REMOTE_BUILD=1 python3 tools/ide/debug/build-component.py --destination delivery\n"
    )
    archive(source, corresponding_sources)
    pin = destination / f"debug-agent-{digest}.properties"
    pin.write_text(f"schemaVersion=1\nprotocol=1\nversion=1\nurl={RELEASE}{name}\n"
                   f"size={binary.stat().st_size}\nsha256={digest}\n")
    report = dict(component=name, bytes=binary.stat().st_size, sha256=digest,
                  source=source.name, source_bytes=source.stat().st_size, source_sha256=sha(source),
                  pin=pin.name, pin_bytes=pin.stat().st_size, pin_sha256=sha(pin),
                  jdk=javac_version, protocol_handshake=True)
    (destination / "debug-component.json").write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--destination", type=Path, required=True)
    build(parser.parse_args().destination)
