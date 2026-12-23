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


def prepare(work):
    work = Path(work)
    if not work.is_absolute() or work.exists():
        raise ValueError("a new absolute work directory is required")
    work.mkdir(parents=True)
    inputs = work / "inputs"
    inputs.mkdir()
    manifest = json.loads((RECIPE / "sources.json").read_text())
    for item in manifest["sources"]:
        archive = inputs / (item["name"] + ".tar.gz")
        # Offline inputs are useful on the designated component builder.
        cached = RECIPE / "inputs" / archive.name
        data = cached.read_bytes() if cached.exists() else urllib.request.urlopen(item["url"], timeout=60).read()
        if hashlib.sha256(data).hexdigest() != item["sha256"]:
            raise ValueError("source digest mismatch: " + item["name"])
        archive.write_bytes(data)
        extract(archive, work / item["destination"])
    patch = RECIPE / "patches/0001-d3d9-real-compatibility-resources.patch"
    command = ["patch", "-p1", "--batch", "--fuzz=0", "--forward", "-i", str(patch)]
    subprocess.run(command + ["--dry-run"], cwd=work / "source", check=True)
    subprocess.run(command, cwd=work / "source", check=True)
    manifest["patch_sha256"] = hashlib.sha256(patch.read_bytes()).hexdigest()
    (work / "source-provenance.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: prepare.py NEW_ABSOLUTE_WORK_DIRECTORY")
    prepare(sys.argv[1])
