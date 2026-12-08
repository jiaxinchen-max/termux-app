# AndroidIDE original project templates

Current runtime is an on-demand native JVM component; recipes/assets are not host APK dependencies.

Upstream: jiaxinchen-max/AndroidIDE at `77ee1a315f34b9ed74a9da94f94a0dc276f72ff6`, GPL-3.0-or-later.

75 original Kotlin files, original Permission/constants and six pure AndroidUtils methods are compiled on the Linux builder at port 6013. Original models/constraints/provider and all eight project recipes/assets are used. Android view rendering is replaced only by the small host parameter wizard. See `openspec/changes/port-complete-androidide/evidence/templates-remote-tests.json` for the exact compiled surface and adaptations.

Runtime v3 SHA256: `dca8f17822e222f1fc422d72e0adede5bd3e24eadb6ddb2ee6fc24e544a19df0`, 541529 bytes.

Corresponding source (implementation, unmodified SHA-locked upstream, generation adapter, tests, packaging, licenses and build scripts):
https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/androidide-templates-source-dca8f17822e222f1fc422d72e0adede5bd3e24eadb6ddb2ee6fc24e544a19df0.zip

Reproduction uses Linux/Corretto17.0.10+7/Gradle8.7/Kotlin1.9.24 and the separately published exact dependencies. The host uses its shared Java, XML and Tooling pins for the four-JAR classpath.

Generation profile: AGP8.5.2/Gradle8.7/API34/Java11/Kotlin1.9.24/Compose compiler1.5.14; minimumSdk21..34, Compose Kotlin-only. Template IDs use stable resource keys instead of original random instance UUIDs. Gradle wrapper cb0da675... is Apache2 with full notice/license in each generated project.

Legacy `IdeTemplate.create` remains a fixture factory for existing tests; production New Project uses `IdeTemplateClient` and the original plugin.
