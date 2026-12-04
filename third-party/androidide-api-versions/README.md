# AndroidIDE API versions parser

Compiles seven pinned AndroidIDE xml/utils Kotlin sources in generated copies only. The upstream parser, registry and models run inside the optional Java language JVM service, not the host APK. No SDK dependency.

Adaptations: JDK StAX instead of relocated JAXP, ordinary integer maps, explicit registry instead of global Lookup/ServiceLoader, silent logging, disabled DTD/external entities, bounded/cancellable input and parser events, deterministic reader close. See source-adaptations.json.

Limits: API XML 16 MiB, 2 million parser events, interrupted parsing fails promptly. Missing/malformed databases do not disable completions; only symbols proven to originate in the selected android.jar receive metadata. Type/member versions are merged; JVM descriptors come from native javac Types.SignatureGenerator. Projects and unrelated JARs cannot borrow platform metadata.

Kotlin stdlib 1.9.24 and transitive JetBrains annotations are SHA256 pinned in dependency-lock.json. Kotlin Apache2.0 license and NOTICE are included in runtime META-INF; stdlib corresponding sources live in dependency-sources only and are excluded from runtime JARs. Upstream AndroidIDE GPLv3 license remains in LICENSE.

Remote JDK17/Gradle8.7 only: python3 tools/ide/linux-subreaper.py -- sh gradlew --offline --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process :ide-api-versions:test :ide-java-language:serverJar
