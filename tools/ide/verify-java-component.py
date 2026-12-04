#!/usr/bin/env python3
"""Rebuild/test a delivery's corresponding source and require identical JAR bytes."""
import argparse
import hashlib
import json
import pathlib
import subprocess
import shutil
import tempfile
import zipfile
import sys
import os


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify(delivery, offline, report_file, component="java", tooling=None, build_only=False):
    metadata = json.loads((delivery / f"{component}-component.json").read_text())
    for name, checksum, size in (("component", "sha256", "bytes"), ("source", "source_sha256", "source_bytes")):
        filename = metadata[name]
        if pathlib.Path(filename).name != filename:
            raise ValueError("Invalid delivery filename")
        path = delivery / filename
        if path.stat().st_size != metadata[size] or digest(path) != metadata[checksum]:
            raise ValueError(f"Delivery checksum/size mismatch: {filename}")
    report = {"source_sha256": metadata["source_sha256"], "expected_sha256": metadata["sha256"]}
    with tempfile.TemporaryDirectory(prefix="ide-java-source-") as temporary:
        source = pathlib.Path(temporary)
        with zipfile.ZipFile(delivery / metadata["source"]) as archive:
            for name in archive.namelist():
                if pathlib.PurePosixPath(name).is_absolute() or ".." in pathlib.PurePosixPath(name).parts:
                    raise ValueError("Unsafe source archive path")
            archive.extractall(source)
        if tooling:
            if component != "xml" or digest(tooling) != metadata["tooling_sha256"]:
                raise ValueError("Unexpected tooling dependency")
            target = source / "third-party/androidide-xml-language/build/dependencies/androidide-tooling.jar"
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(tooling, target)
        command = ["sh", "gradlew", "--no-daemon", "--max-workers=2", "-Dorg.gradle.jvmargs=-Xmx1536m",
                   "-Pkotlin.compiler.execution.strategy=in-process", "--console=plain"]
        if offline:
            command.append("--offline")
        project_name = "ide-tooling" if component == "tooling" else f"ide-{component}-language"
        command += ([f":{project_name}:test"] if not build_only else []) + [f":{project_name}:serverJar"]
        report["tests_rerun"] = not build_only
        result = subprocess.run([sys.executable, str(pathlib.Path(__file__).with_name("linux-subreaper.py")), "--"] + command, cwd=source)
        report["build_exit"] = result.returncode
        if result.returncode == 0:
            module = "androidide-tooling" if component == "tooling" else f"androidide-{component}-language"
            jar = source / f"third-party/{module}/build/server/{module}.jar"
            report["rebuilt_sha256"] = digest(jar)
        report["identical"] = report.get("rebuilt_sha256") == metadata["sha256"]
    if report_file:
        report_file.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))
    return 0 if report["identical"] else 1


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--component", choices=("java", "xml", "tooling"), default="java")
    parser.add_argument("--delivery", type=pathlib.Path)
    parser.add_argument("--tooling", type=pathlib.Path, help="Verified published tooling JAR for an offline XML build")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--build-only", action="store_true", help="Reproduce artifact without rerunning already verified component tests")
    parser.add_argument("--report", type=pathlib.Path)
    args = parser.parse_args()
    if sys.platform != 'linux' or os.environ.get('TERMUX_IDE_REMOTE_BUILD') != '1':
        raise SystemExit('Component source builds run only on the remote Linux builder; local VM/container fallback is forbidden.')
    module = "androidide-tooling" if args.component == "tooling" else f"androidide-{args.component}-language"
    delivery = args.delivery or pathlib.Path(__file__).resolve().parents[2] / f"third-party/{module}/build/delivery"
    raise SystemExit(verify(delivery, args.offline, args.report, args.component, args.tooling, args.build_only))
