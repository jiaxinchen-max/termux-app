# Optional original AGP resource merger v3

Uses AGP sdk-common 31.6.1 ResourceMerger/ResourceSet with locked dependencies and corresponding sources/licenses. Independent implementation, build, tests and source reproduction run only on Linux builder 6022, without the Android SDK. The host uses a size/SHA/protocol-pinned on-demand Termux JVM JAR.

JSON-RPC resources/metadata, resources/merge and resources/shutdown retain protocol 1. Ordered source-set groups contain equal-priority resource roots. Each resource maps to immutable XML text, or exactly {base64: canonical-RFC4648-data} for opaque binary images. The original AGP validates resource names and chooses overlays/qualifiers; no alternate merger or image decoder is implemented. Supported source folders are values/layout/drawable/color/mipmap; binary PNG, JPEG, WebP and nine-patch are limited to drawable/mipmap. Pixel dimensions and static-image admission belong to the optional SDK plugin before native AAPT2 compilation.

Limits: 16 groups, 64 roots, 128 input files, XML 64KiB/file and 1MiB combined, binary 1MiB/file, all input bytes 4MiB, output JSON 6MiB. DTD/entities, invalid paths, extra binary fields and noncanonical base64 are rejected. Values remain original AGP per-configuration merged chunks; selected file resources preserve source text or binary bytes. Ordinary styles replace whole styles; declare-styleable retains original merge rules. All API configurations are retained for the separate SDK/AAPT matcher.

Use JDK17, Gradle8.7 and tools/linux-subreaper.py; build with --offline --no-daemon --max-workers=2 test serverJar, then tools/package-component.py. runtime-lock.json verifies library JARs; corresponding-sources/lock.json verifies full source artifacts. No credentials or binary delivery cache are included in the source ZIP. Own wrapper GPL-3.0-or-later; dependencies retain their individual licenses. No project code, APK build or SDK installation occurs in this service.


## Local font resources v4
Original AGP ResourceSet/ResourceMerger selects opaque local TTF/OTF bytes and font-family XML, preserving original source-set priority, same-priority duplicates and qualifiers. No font decoder, renderer or alternate merge algorithm is introduced. Font validity, direct local family references and provider restrictions belong to the Android SDK renderer. The transport retains 1MiB binary / 64KiB XML / aggregate limits and canonical base64. fontResources=source-set-v1. Source/collection/WOFF types outside this scope are rejected.


## AGP-ordered dependency resources v5
The bounded group protocol adds an optional strict boolean dependency, passed directly to original ResourceSet.setFromDependency. The SDK host adapter obtains low-to-high ResourceSet ordering from the project's AGP8.6.1 DependencyResourcesComputer.compute(false,null,renderscriptGeneratedResDir); this JVM engine neither discovers paths nor sorts or guesses dependency graphs. Missing markers preserve v4 behavior. Dependency output existence, symlink rejection, read-only path admission, snapshot budgets and fresh model checks remain host responsibilities. The service still reads only supplied immutable snapshots and has no SDK dependency. dependencyResources=agp-ordered-inputs-v1. This does not implement merged Manifest, custom view classes, framework/library theme inheritance or namespaces.
