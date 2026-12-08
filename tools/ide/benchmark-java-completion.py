#!/usr/bin/env python3
"""Compare the same completion requests under the Termux JVM on an existing device."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import select
import signal
import subprocess
import tempfile
import time

JAVA_OPTIONS = ("-Xmx512m", "-XX:TieredStopAtLevel=1", "-Dfile.encoding=UTF-8")
MAX_FRAME = 16 * 1024 * 1024


def response(stream, deadline):
    header = bytearray()
    fd = stream.fileno()
    while not header.endswith(b"\r\n\r\n"):
        header.extend(read(fd, 1, deadline))
        if len(header) > 1024:
            raise ValueError("Overlong language response header")
    length = int(header.decode("ascii").split(": ", 1)[1])
    if not 0 < length <= MAX_FRAME:
        raise ValueError("Invalid language response length")
    payload = bytearray()
    while len(payload) < length:
        payload.extend(read(fd, min(65536, length - len(payload)), deadline))
    return json.loads(payload)


def read(fd, size, deadline):
    remaining = deadline - time.monotonic()
    if remaining <= 0 or not select.select([fd], [], [], remaining)[0]:
        raise TimeoutError("Language response timed out")
    data = os.read(fd, size)
    if not data:
        raise EOFError("Java worker exited before sending a full response")
    return data


def record(**fields):
    print(json.dumps(fields, sort_keys=True), flush=True)


def benchmark(java, jar, android, scratch):
    source = scratch / "src"
    source.mkdir()
    file = str(source / "Use.java")
    with (scratch / "worker.log").open("wb") as errors:
        worker = subprocess.Popen([str(java), *JAVA_OPTIONS, "-jar", str(jar)],
                                  cwd=scratch, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                  stderr=errors)
        request_id = 0

        def call(method, params):
            nonlocal request_id
            request_id += 1
            payload = json.dumps(dict(jsonrpc="2.0", id=request_id, method=method, params=params)).encode()
            started = time.monotonic()
            worker.stdin.write(f"Content-Length: {len(payload)}\r\n\r\n".encode() + payload)
            worker.stdin.flush()
            result = response(worker.stdout, started + 90)
            if result.get("id") != request_id or "error" in result:
                raise ValueError(result)
            return result["result"], round((time.monotonic() - started) * 1000, 2)

        def complete(label, text, identifier, expected=None):
            offset = text.index(identifier) + len(identifier)
            module = dict(sources=[str(source)], classpaths=[], bootClasspaths=[str(android)],
                          sourceVersion="17", type="Android")
            result, elapsed = call("language/complete",
                                   dict(module=module, file=file, text=text, version=request_id + 1,
                                        projectIdentity="completion-benchmark", offset=offset, documents=[],
                                        allowStaticMemberCompletion=True, reuseCompiler=True))
            choices = result["completions"]
            names = [choice["name"] for choice in choices]
            if expected and expected not in names:
                raise ValueError(f"{label} is missing {expected}: {names}")
            record(event="completion", label=label, ms=elapsed, count=len(names), sample=names[:6],
                   cache_hit=result.get("compilationCacheHit"), index_pending=result.get("completionIndexPending"))
            return result

        try:
            metadata, elapsed = call("language/metadata", None)
            record(event="metadata", ms=elapsed, index=metadata.get("completionIndex"))
            member = "class Use { void sample() { System.out.pr } }"
            complete("member-first", member, "System.out.pr", "print")
            complete("member-repeat", member, "System.out.pr", "print")
            complete("member-edited", member.replace(".pr", ".pri"), "System.out.pri", "print")
            class_name = "class Use { ArrayL value; }"
            complete("class-first", class_name, "ArrayL", "ArrayList")
            complete("class-repeat", class_name, "ArrayL", "ArrayList")
            complete("class-edited", class_name.replace("ArrayL", "ArrayLi"), "ArrayLi", "ArrayList")
            if metadata.get("completionIndex") == "background-static-v1":
                deadline = time.monotonic() + 65
                while True:
                    result = complete("static-refresh",
                                      'class Use { Object sample() { return requireNonN("x"); } }', "requireNonN")
                    if not result.get("completionIndexPending"):
                        if not any((c.get("importEdit") or {}).get("name") == "java.util.Objects.requireNonNull"
                                   for c in result["completions"]):
                            raise ValueError("Ready index lacks requireNonNull static import")
                        break
                    if time.monotonic() >= deadline:
                        raise TimeoutError("Static completion index did not become ready")
                    time.sleep(0.5)
            call("language/shutdown", None)
            worker.stdin.close()
            status = worker.wait(timeout=5)
            if status:
                raise RuntimeError(f"Java worker exited with status {status}")
        finally:
            if worker.poll() is None:
                worker.kill()
                worker.wait(timeout=2)
            record(event="reaped", exit=worker.returncode)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", type=Path, required=True)
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--sha256", required=True)
    parser.add_argument("--android-jar", type=Path, required=True)
    parser.add_argument("--temp-dir", type=Path, required=True)
    args = parser.parse_args()
    jar, android, java = (path.resolve(strict=True) for path in (args.jar, args.android_jar, args.java))
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    if digest != args.sha256:
        raise ValueError("Java worker SHA256 does not match")
    record(event="inputs", java=str(java), options=JAVA_OPTIONS, jar_sha256=digest,
           android_sha256=hashlib.sha256(android.read_bytes()).hexdigest())
    with tempfile.TemporaryDirectory(prefix="java-completion-", dir=args.temp_dir.resolve()) as directory:
        benchmark(java, jar, android, Path(directory))
    record(event="cleanup", exists=Path(directory).exists())


if __name__ == "__main__":
    def interrupted(_signum, _frame):
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, interrupted)
    main()
