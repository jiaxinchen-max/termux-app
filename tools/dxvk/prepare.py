#!/usr/bin/env python3
"""Prepare a new, pinned DXVK source tree without touching an existing build."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import urllib.request

RECIPE = Path(__file__).resolve().parent


def extract(archive, destination):
    destination.mkdir(parents=True, exist_ok=True)
    with tarfile.open(archive, "r:gz") as source:
        members = source.getmembers()
        roots = {Path(member.name).parts[0] for member in members}
        if len(roots) != 1:
            raise ValueError("archive must have one source root")
        for member in members:
            path = Path(member.name)
            if path.is_absolute() or ".." in path.parts or not (member.isfile() or member.isdir()):
                raise ValueError("unsafe archive entry: " + member.name)
            relative = Path(*path.parts[1:])
            target = destination / relative
            if member.isdir():
                target.mkdir(parents=True, exist_ok=True)
            else:
                target.parent.mkdir(parents=True, exist_ok=True)
                with source.extractfile(member) as data:
                    target.write_bytes(data.read())
                target.chmod(member.mode & 0o777)


def apply_patch(source, patch):
    command = ["patch", "-p1", "--batch", "--fuzz=0", "--forward", "-i", str(patch)]
    subprocess.run(command + ["--dry-run"], cwd=source, check=True)
    subprocess.run(command, cwd=source, check=True)


def prepare(work, fixed=False):
    work = Path(work)
    if not work.is_absolute() or work.exists():
        raise ValueError("a new absolute work directory is required")
    manifest = json.loads((RECIPE / "sources.json").read_text())
    # Verify all inputs before extracting or patching any source.
    cached = RECIPE / "inputs/dxvk.tar.gz"
    data = cached.read_bytes() if cached.exists() else urllib.request.urlopen(manifest["source"]["url"], timeout=60).read()
    if hashlib.sha256(data).hexdigest() != manifest["source"]["sha256"]:
        raise ValueError("source digest mismatch")
    for item in manifest["patches"]:
        if hashlib.sha256((RECIPE / item["file"]).read_bytes()).hexdigest() != item["sha256"]:
            raise ValueError("patch digest mismatch: " + item["file"])
    work.mkdir(parents=True)
    archive = work / "dxvk.tar.gz"
    archive.write_bytes(data)
    extract(archive, work / "source")
    for item in manifest["patches"][:-1]:
        apply_patch(work / "source", RECIPE / item["file"])
    if fixed:
        apply_patch(work / "source", RECIPE / manifest["patches"][-1]["file"])
    version = "v1.10.3-async-float-r1" if fixed else "v1.10.3-async-control"
    # An extracted source must never inherit a parent checkout's git describe.
    (work / "source/version.h.in").write_text('#pragma once\n#define DXVK_VERSION "' + version + '"\n')
    manifest["profile_version"] = version
    manifest["float_fix_applied"] = fixed
    (work / "source-provenance.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("work")
    parser.add_argument("--fixed", action="store_true")
    args = parser.parse_args()
    prepare(args.work, args.fixed)
