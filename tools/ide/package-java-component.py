#!/usr/bin/env python3
"""Package a rebuilt native Java component and its standalone corresponding source; never uploads."""
import argparse
import hashlib
import json
import pathlib
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
MODULES = ("androidide-javac", "androidide-java-format", "androidide-api-versions", "androidide-java-language")
REPRODUCTION_IMAGE = "amazoncorretto@sha256:70bc16a8e1473da4efff24782c83abe02af73f63fc2c2e36936e7a2342ffdb90"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def package(destination, update_pin, version=17):
    if version < 1:
        raise ValueError("Component version must be positive")
    jar = ROOT / "third-party/androidide-java-language/build/server/androidide-java-language.jar"
    payload = jar.read_bytes()
    with zipfile.ZipFile(jar) as archive:
        if "Termux-Java-Language-Protocol: 1" not in archive.read("META-INF/MANIFEST.MF").decode():
            raise ValueError("Unexpected Java language protocol")
        for name in archive.namelist():
            if name.endswith(".class") and int.from_bytes(archive.read(name)[6:8], "big") > 61:
                raise ValueError(f"Class requires a newer JVM than JDK17: {name}")
    digest = sha(payload)
    destination.mkdir(parents=True, exist_ok=True)
    filename = f"androidide-java-language-{digest}.jar"
    (destination / filename).write_bytes(payload)
    pin = (f"schemaVersion=1\nprotocol=1\nversion={version}\n"
           f"url=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/{filename}\n"
           f"size={len(payload)}\nsha256={digest}\n")
    (destination / f"java-language-{digest}.properties").write_text(pin)
    files = {}
    for module in MODULES:
        directory = ROOT / "third-party" / module
        lock = json.loads((directory / "upstream-lock.json").read_text())
        for name, expected in lock["files"].items():
            path = directory / "upstream" / name
            if sha(path.read_bytes()) != expected:
                raise ValueError(f"Pinned source changed: {path}")
        dependency_lock = directory / "dependency-lock.json"
        if dependency_lock.is_file():
            for entry in json.loads(dependency_lock.read_text())["files"]:
                if "path" in entry and sha((directory / entry["path"]).read_bytes()) != entry["sha256"]:
                    raise ValueError("Pinned dependency source/license changed: " + entry["path"])
        for path in sorted(directory.rglob("*")):
            if not path.is_file():
                continue
            relative = path.relative_to(directory)
            if relative.parts[0] in ("upstream", "src", "licenses", "dependency-sources") or str(relative) in (
                "build.gradle", "README.md", "LICENSE", "upstream-lock.json", "source-adaptations.json",
                "formatter-source-adaptation.json", "dependency-lock.json", "properties-generator/build.gradle"
            ):
                files[str(path.relative_to(ROOT))] = path.read_bytes()
    for name in ("tools/ide/linux-subreaper.py", "gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"):
        files[name] = (ROOT / name).read_bytes()
    projects = {"ide-javac": "androidide-javac", "ide-javac-properties": "androidide-javac/properties-generator",
                "ide-java-format": "androidide-java-format", "ide-api-versions": "androidide-api-versions", "ide-java-language": "androidide-java-language"}
    files["settings.gradle"] = ("pluginManagement { repositories { maven { url 'https://maven.aliyun.com/repository/gradle-plugin/' }; maven { url 'https://maven.aliyun.com/repository/public/' }; gradlePluginPortal(); mavenCentral() } }\n" + "\n".join(
        f"include ':{name}'\nproject(':{name}').projectDir = file('third-party/{path}')" for name, path in projects.items()
    )).encode() + b"\n"
    files["build.gradle"] = b"plugins { id 'org.jetbrains.kotlin.jvm' version '1.9.24' apply false }\nallprojects { repositories { maven { url 'https://maven.aliyun.com/repository/public/' }; maven { url 'https://maven.aliyun.com/repository/google/' }; mavenCentral(); google() } }\n"
    files["gradle.properties"] = b"org.gradle.jvmargs=-Xmx1536M\norg.gradle.workers.max=2\nkotlin.compiler.execution.strategy=in-process\ncompileSdkVersion=34\n"
    files["README.md"] = (
        "# Native AndroidIDE Java component\n\n"
        "Requires JDK 17. On the Linux builder run `TERMUX_IDE_REMOTE_BUILD=1 python3 tools/ide/linux-subreaper.py -- sh gradlew --no-daemon :ide-java-language:serverJar`.\n"
        "Byte-identical release reproduction uses Amazon Corretto 17.0.10+7 and Gradle 8.7.\n"
        f"Pinned Linux builder image: `{REPRODUCTION_IMAGE}`.\n"
        "A different JDK patch version may produce different bytecode. Always build in a clean source directory.\n"
        "To run tests, use `:ide-java-language:test` with the same command. To include the Android platform test,\n"
        "set ANDROID_HOME to an SDK with platforms/android-34/android.jar; otherwise that test is skipped.\n"
        "No Android Gradle plugin, AndroidIDE checkout, local Maven repository, or prebuilt component is required.\n"
        "Original compiler, formatter, visitors, API parser and message generator revisions/hashes are in each module's upstream-lock.json.\n"
        "The API parser uses Kotlin 1.9.24; its runtime hash, source JAR and Apache2.0 notices are included in androidide-api-versions.\n"
        "Native compiler sources retain their original GPLv2 + Classpath Exception and GPLv3 notices;\n"
        "the Google formatter retains Apache2.0. See module LICENSE files and compiler licenses/.\n"
        f"\nComponent SHA256: {digest}\n"
    ).encode()
    archive_name = f"androidide-java-language-source-{digest}.zip"
    with zipfile.ZipFile(destination / archive_name, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, content in sorted(files.items()):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = (0o100755 if name == "gradlew" else 0o100644) << 16
            archive.writestr(info, content)
    with zipfile.ZipFile(destination / archive_name) as archive:
        for module in MODULES:
            lock = json.loads((ROOT / "third-party" / module / "upstream-lock.json").read_text())
            for name, expected in lock["files"].items():
                if sha(archive.read(f"third-party/{module}/upstream/{name}")) != expected:
                    raise ValueError(f"Source archive mismatch: {module}/{name}")
    metadata = {"component": filename, "bytes": len(payload), "sha256": digest,
                "reproduction_jdk": "Amazon Corretto 17.0.10+7", "reproduction_image": REPRODUCTION_IMAGE,
                "source": archive_name, "source_bytes": (destination / archive_name).stat().st_size,
                "source_sha256": sha((destination / archive_name).read_bytes()), "pinned_source_files": sum(
                    len(json.loads((ROOT / "third-party" / module / "upstream-lock.json").read_text())["files"]) for module in MODULES)}
    (destination / "java-component.json").write_text(json.dumps(metadata, indent=2) + "\n")
    if update_pin:
        asset = ROOT / "termux-ui/src/main/assets/ide/java/component.properties"
        asset.parent.mkdir(parents=True, exist_ok=True)
        temporary = asset.with_suffix(".properties.tmp")
        temporary.write_text(pin)
        temporary.replace(asset)
    print(json.dumps(metadata, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--destination", type=pathlib.Path, default=ROOT / "third-party/androidide-java-language/build/delivery")
    parser.add_argument("--version", type=int, default=17)
    parser.add_argument("--update-pin", action="store_true")
    args = parser.parse_args()
    package(args.destination, args.update_pin, args.version)
