#!/usr/bin/env python3
"""Verify the native designer subset on Linux without configuring the APK project."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import signal
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

BUILD = """
plugins { id 'java' }
if (System.getProperty('os.name') != 'Linux' || System.getenv('TERMUX_IDE_REMOTE_BUILD') != '1')
    throw new GradleException('Run on the remote Linux builder only')
repositories {
    mavenCentral()
    maven { url 'https://maven.aliyun.com/repository/google/' }
}
dependencies {
    compileOnly files(System.getenv('IDE_DESIGNER_ANDROID_JAR'))
    testImplementation 'junit:junit:4.13.2'
    testImplementation('org.robolectric:robolectric:4.11.1') {
        exclude group: 'org.robolectric', module: 'nativeruntime-dist-compat'
    }
    testImplementation 'org.robolectric:android-all:9-robolectric-4913185-2'
}
sourceSets {
    main.java {
        srcDir new File(System.getenv('IDE_DESIGNER_SOURCE_ROOT'), 'termux-ui/src/main/java')
        include 'com/termux/ui/ide/IdeLayoutDocument.java'
        include 'com/termux/ui/ide/IdeLayoutPreview.java'
        include 'com/termux/ui/ide/IdeRelativeLayoutRules.java'
        include 'com/termux/ui/ide/IdeLayoutResources.java'
        include 'com/termux/ui/ide/IdeLayoutExpansion.java'
        include 'com/termux/ui/ide/IdeLayoutStyles.java'
        include 'com/termux/ui/ide/IdeLayoutTheme.java'
        include 'com/termux/ui/ide/IdeLayoutManifest.java'
    }
    test.java {
        srcDir new File(System.getenv('IDE_DESIGNER_SOURCE_ROOT'), 'termux-ui/src/test/java')
        include 'com/termux/ui/ide/IdeRelativeLayoutTest.java'
    }
}
tasks.withType(Test).configureEach {
    maxParallelForks = 1
    maxHeapSize = '768m'
    jvmArgs '-XX:ActiveProcessorCount=2'
    systemProperty 'robolectric.dependency.repo.url', 'https://repo.maven.apache.org/maven2'
    systemProperty 'robolectric.resourcesMode', 'legacy'
    systemProperty 'robolectric.usePreinstrumentedJars', 'false'
    systemProperty 'robolectric.offline', 'true'
    doFirst {
        def platform = configurations.testRuntimeClasspath.files.find { it.name == 'android-all-9-robolectric-4913185-2.jar' }
        if (platform == null) throw new GradleException('Missing pinned Android JVM runtime')
        systemProperty 'robolectric.dependency.dir', platform.parentFile.absolutePath
        def jars = []
        configurations.testRuntimeClasspath.files.findAll { it.name.endsWith('.aar') }.each { aar ->
            def output = new File(layout.buildDirectory.get().asFile, 'aar-runtime/' + aar.name)
            delete output
            copy { from zipTree(aar); include 'classes.jar'; into output; fileMode = 0644 }
            jars.add(new File(output, 'classes.jar'))
        }
        classpath += files(jars)
    }
}
"""

def main():
    if sys.platform != "linux" or os.environ.get("TERMUX_IDE_REMOTE_BUILD") != "1":
        raise SystemExit("Designer verification runs only on the remote Linux builder")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", required=True, type=Path)
    parser.add_argument("--android-jar", required=True, type=Path)
    parser.add_argument("--work-dir", required=True, type=Path)
    parser.add_argument("--timeout", type=int, default=1200)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    if args.timeout <= 0:
        parser.error("--timeout must be positive")
    root = Path(__file__).resolve().parents[2]
    if not args.gradle.is_file() or not args.android_jar.is_file():
        raise SystemExit("Missing Gradle executable or Android API JAR; no SDK installation is attempted")
    work = args.work_dir.resolve()
    if work == root or root in work.parents:
        raise SystemExit("Keep verification output outside the source tree")
    work.mkdir(parents=True, exist_ok=True)
    # A compile/setup failure must never inherit successful or failed results from an older run.
    reports = work / "build/test-results/test"
    if reports.exists():
        shutil.rmtree(str(reports))
    (work / "settings.gradle").write_text("rootProject.name = 'designer-relative-verification'\n")
    (work / "build.gradle").write_text(BUILD)
    (work / "gradle.properties").write_text(
        "org.gradle.daemon=false\norg.gradle.workers.max=2\n"
        "org.gradle.jvmargs=-Xmx512m -XX:ActiveProcessorCount=2\n")
    env = os.environ.copy()
    env["IDE_DESIGNER_ANDROID_JAR"] = str(args.android_jar.resolve())
    env["IDE_DESIGNER_SOURCE_ROOT"] = str(root)
    command = [sys.executable, str(root / "tools/ide/linux-subreaper.py"), "--",
               str(args.gradle.resolve()), "-p", str(work), "--no-daemon",
               "--max-workers=2", "--console=plain"]
    if args.offline:
        command.append("--offline")
    command += ["test", "--tests", "com.termux.ui.ide.IdeRelativeLayoutTest"]
    timed_out = False
    log = work / "verification.log"
    print("Remote designer verification log: " + str(log), flush=True)
    with log.open("w") as output:
        process = subprocess.Popen(command, env=env, stdout=output, stderr=subprocess.STDOUT)
        def forward(number, frame):
            if process.poll() is None:
                process.send_signal(number)
        previous = {number: signal.signal(number, forward)
                    for number in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)}
        try:
            try:
                code = process.wait(timeout=args.timeout)
            except subprocess.TimeoutExpired:
                timed_out = True
                # Keep the child subreaper alive while it terminates/reaps descendants.
                process.terminate()
                code = process.wait(timeout=30)
        finally:
            for number, handler in previous.items():
                signal.signal(number, handler)
    sources = [
        "termux-ui/src/main/java/com/termux/ui/ide/" + name + ".java"
        for name in ("IdeLayoutDocument", "IdeLayoutPreview", "IdeRelativeLayoutRules", "IdeLayoutDesigner", "IdeLayoutResources", "IdeLayoutExpansion", "IdeLayoutStyles", "IdeLayoutTheme", "IdeLayoutManifest")]
    sources += ["termux-ui/src/test/java/com/termux/ui/ide/IdeRelativeLayoutTest.java",
                "tools/ide/verify-layout-designer.py"]
    summary = {"exit_code": code, "timed_out": timed_out, "apk_build_started": False,
               "source_sha256": {name: hashlib.sha256((root / name).read_bytes()).hexdigest()
                                 for name in sources}, "tests": []}
    for report in sorted((work / "build/test-results/test").glob("TEST-*.xml")):
        suite = ET.parse(str(report)).getroot()
        summary["tests"].append({key: suite.get(key) for key in
                                 ("name", "tests", "failures", "errors", "skipped", "time")})
    (work / "verification.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary, indent=2))
    return 124 if timed_out else code

if __name__ == "__main__":
    raise SystemExit(main())
