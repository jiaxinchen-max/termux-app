# AndroidIDE Gradle tooling 源码移植

来源：https://github.com/jiaxinchen-max/AndroidIDE ，提交 77ee1a315f34b9ed74a9da94f94a0dc276f72ff6。
`upstream-lock.json` 固定十个模块的 2316 个原始源文件与 SHA256；原文件不修改；source-adaptations.json 明确记录三处服务接口/实现的扩展，在远程生成编译视图时应用，任一匹配不唯一即失败。
保留 GPLv3 及各文件自己的版权和许可声明。

构建适配位于本目录 build.gradle 和 jaxp/build.gradle：

- 将 tooling/api/model/events/impl/builder-model-impl、utilities/shared、logging/logger、xml/dom
  合并编译为独立 JVM 服务，JAXP 源码单独按 Java8 编译。
- BuildInfo 从原始模板生成，版本是移植来源信息，不改变宿主 APK 版本。
- JVM 服务使用原版 logback 1.5.3，而非 Android 专用 logback-core；未引入第二个 Application、
  原 ToolsManager、原 Termux 或 idestats。
- `:ide-tooling:serverJar` 输出 `androidide-tooling.jar`，由 `:ide-tooling:componentBundle` 生成按需下载组件。主 APK 仅保留固定 SHA256/大小/协议/URL 的清单和许可证，不包含 JAR。
  下载后在私有目录原子安装，该 jar 只由 Termux native JDK 运行，不进入 ART/D8，不提高宿主 minSdk21。
- 类路径、SDK、变体、资源等来自原 Gradle 模型接口，不解析 build.gradle 猜测结果。
- 宿主负责有界 stdio、客户端回调、任务日志、取消、shutdown 和私有任务进程组回收。
- 不依赖 artifacts 目录、本地 Maven、独立 AndroidIDE checkout 或预编译组件。

此组件接入仅完成项目模型同步的基础链路，不等于 Java/XML 语言服务及设计器完整移植。

组件仓库发布标签：`jiaxinchen-max/termux-app-packages/releases/tag/ide-components`。
重建并发布组件时，应同步 `termux-ui/src/main/assets/ide/tooling/component.properties`，
校验公开下载内容与清单一致，再构建/发布宿主。普通 APK 构建不会上传组件或从远端获取 JAR。

新增 android/getSelectedSourceSets 从原 AGP v2 BasicAndroidProject/BasicVariant 导出当前 main artifact 的实际 SourceProvider，包含 main、低至高优先级的单独 flavor、组合 flavor、build type 和 variant；不导出 androidTest/unitTest/testFixtures。宿主据此消费自定义 Java/Kotlin/res 目录，旧的 main-only 缓存必须重新同步。上游原始文件及锁不变，生成过程和组件测试仅在6022执行。

XML 与模板使用宿主 Tooling 组件的共享配置。APK 校验两个组件构建时固定的依赖摘要，复用同一私有缓存。

远程构建：tools/ide/remote-component.py --component tooling --control-path <已认证socket> --known-hosts <已核验文件>。设置ANDROID_HOME指向包含platforms/android-34/android.jar的SDK；组件本身不打包SDK。独立对应源码包含Gradle Wrapper、原始源码锁及适配JSON，可在Linux/JDK17执行 :ide-tooling:test :ide-tooling:serverJar。


## Generated resource source-set group (v4)

The existing android/getSelectedSourceSets result now includes a marked synthetic DefaultSourceProvider for the selected main artifact's generatedResourceFolders. The original AGP model supplies paths; no folder guessing, SDK installation or generation task runs here. Matching AGP8.6.1 DependencyResourcesComputer/DefaultSourcesProviderImpl/SourcesImpl semantics, all generated roots share equal priority, after main/flavor/build-type and before a dedicated variant source provider when present. Empty generated roots add no group, missing outputs remain model paths. Java/Kotlin directories are empty; ideGeneratedResources=true distinguishes the resource-only adapter group from named source sets. Original upstream bytes remain unchanged; the two changes are explicit generated-source adaptations. Existing original ResourceSet/ResourceMerger consumes the grouping. This does not add dependency resources or merged Manifest support.

## Gradle model compatibility (v5)

The Tooling API launcher retains the original stdout for JSON-RPC. JVM stdout is redirected to stderr before connecting to Gradle so Wrapper installation diagnostics reach the job log even on a cold cache.
Only the additive ModelBuilderParameter interface comes from the AGP 8.11.1 builder-model source artifact. The rest of the server uses the original builder-model 8.5.0 ABI. The server sets additionalArtifactsInModel explicitly while retaining the existing main variant dependency query.
Source: com.android.tools.build:builder-model:8.11.1:sources, archive SHA-256 c8241595af017db81c4cac5b655779e1bdef42c5a297311d884fb4b9797c1571. Interface SHA-256 cf7fb91838162bfb7fd3b81e691b7fecee4eeb3668b96d0d57dbcd3ce38a698a. Apache-2.0.
