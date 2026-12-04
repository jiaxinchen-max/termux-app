#!/usr/bin/env python3
"""Package the thin XML component and standalone corresponding source; never uploads."""
import argparse
import hashlib
import json
import pathlib
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
MODULE = ROOT / "third-party/androidide-xml-language"
IMAGE = "amazoncorretto@sha256:70bc16a8e1473da4efff24782c83abe02af73f63fc2c2e36936e7a2342ffdb90"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def package(destination, update_pin):
    payload = (MODULE / "build/server/androidide-xml-language.jar").read_bytes()
    tooling = dict(line.split("=", 1) for line in (MODULE / "tooling-component.properties").read_text().splitlines() if "=" in line)
    tooling_source = tooling["url"].rsplit("/", 1)[0] + f"/androidide-tooling-source-{tooling['sha256']}.zip"
    with zipfile.ZipFile(MODULE / "build/server/androidide-xml-language.jar") as archive:
        manifest = archive.read("META-INF/MANIFEST.MF").decode().replace("\r\n ", "")
        if "Termux-XML-Language-Protocol: 1" not in manifest or "Termux-Tooling-SHA256: " + tooling["sha256"] not in manifest:
            raise ValueError("Unexpected XML protocol or tooling dependency")
        for name in archive.namelist():
            if name.endswith(".class") and int.from_bytes(archive.read(name)[6:8], "big") > 61:
                raise ValueError("XML component requires a newer JVM than JDK17")
            if name.startswith(("org/eclipse/lemminx/", "mf/", "com/itsaky/androidide/tooling/")):
                raise ValueError("XML thin component must not bundle its tooling dependency")
    digest = sha(payload)
    destination.mkdir(parents=True, exist_ok=True)
    filename = f"androidide-xml-language-{digest}.jar"
    (destination / filename).write_bytes(payload)
    pin = ("schemaVersion=1\nprotocol=1\nversion=6\n"
           f"url=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/{filename}\n"
           f"size={len(payload)}\nsha256={digest}\ntoolingSha256={tooling['sha256']}\n")
    (destination / f"xml-language-{digest}.properties").write_text(pin)
    lock = json.loads((MODULE / "upstream-lock.json").read_text())
    for name, expected in lock["files"].items():
        if sha((MODULE / "upstream" / name).read_bytes()) != expected:
            raise ValueError(f"Pinned XML source changed: {name}")
    files = {}
    for path in sorted(MODULE.rglob("*")):
        if path.is_file() and path.relative_to(MODULE).parts[0] in ("upstream", "src", "licenses", "build.gradle", "README.md", "LICENSE", "upstream-lock.json", "tooling-component.properties", "source-adaptations.json"):
            files[str(path.relative_to(ROOT))] = path.read_bytes()
    for name in ("tools/ide/package-xml-component.py", "tools/ide/linux-subreaper.py", "gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"):
        files[name] = (ROOT / name).read_bytes()
    files["settings.gradle"] = b"pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }\ninclude ':ide-xml-language'\nproject(':ide-xml-language').projectDir = file('third-party/androidide-xml-language')\n"
    files["build.gradle"] = ("plugins { id 'org.jetbrains.kotlin.jvm' version '1.9.24' apply false }\n"
                             "allprojects { repositories { mavenCentral() } }\n").encode()
    files["gradle.properties"] = b"org.gradle.jvmargs=-Xmx2048M\n"
    files["README.md"] = ("# Native AndroidIDE XML formatter and resource completion\n\n"
        "Build/test: `./gradlew :ide-xml-language:test :ide-xml-language:serverJar`. Requires Linux x86_64 and JDK17. Component builds/tests run on the remote builder.\n"
        "Downloads the fixed, separately distributed tooling dependency, validates its SHA/size, then reuses it offline.\n"
        f"Its corresponding source: {tooling_source}\n"
        "No Android SDK, AGP or AndroidIDE checkout required. See module README and original source notices.\n"
        f"Byte-identical release build uses Corretto17.0.10+7, Gradle8.7, clean sources and `{IMAGE}`.\n"
        f"\nComponent SHA256: {digest}\n").encode()
    source_name = f"androidide-xml-language-source-{digest}.zip"
    with zipfile.ZipFile(destination / source_name, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = (0o100755 if name == "gradlew" else 0o100644) << 16
            archive.writestr(info, data)
    metadata = {"component": filename, "bytes": len(payload), "sha256": digest,
                "source": source_name, "source_bytes": (destination / source_name).stat().st_size,
                "source_sha256": sha((destination / source_name).read_bytes()), "tooling_sha256": tooling["sha256"],
                "pinned_source_files": len(lock["files"]), "reproduction_image": IMAGE}
    (destination / "xml-component.json").write_text(json.dumps(metadata, indent=2) + "\n")
    if update_pin:
        asset = ROOT / "termux-ui/src/main/assets/ide/xml/component.properties"
        asset.parent.mkdir(parents=True, exist_ok=True); asset.write_text(pin)
    print(json.dumps(metadata, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--destination", type=pathlib.Path, default=MODULE / "build/delivery")
    parser.add_argument("--update-pin", action="store_true")
    args = parser.parse_args()
    package(args.destination, args.update_pin)
