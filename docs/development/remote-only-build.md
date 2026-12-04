# 本地 SDK 与远程组件构建

需要 Android SDK 的宿主构建和设备验证在本地执行。

## 执行位置

- Android 宿主实现、APK 组装、需要 SDK 的单元测试和现有设备验证使用本地 SDK。
- 需要 android.jar/D8 的独立 ART 渲染插件也使用本地 SDK，作为外部载荷打包，不链接进宿主；详见 ide-plugins.md。此例外不适用于独立 JVM 组件。
- 独立 Java/XML/tooling 组件的编译、测试和源码复现在 6013 端口的 Linux 编译机执行。
- 用户于2026-11-30更新：编译机失联后每5分钟重试，持续等待恢复，并继续不依赖该机器的已授权工作；不再因一次失联终止移植。等待按最多60秒分段，不将独立组件构建回退本机或本地容器。
- 7013 专用于 termux-packages；不作为组件构建备用机。不启动本地 Docker、Colima 或 VM。
- 本地 SDK 任务可以消费有固定 SHA256 的远程组件及必需 bootstrap 输入；不取回无关交付 ZIP、源码包或冗余缓存。已有 APK 的下载备份需单独授权。
- 保留源码、既有脏改动和 X11 子模块、历史证据及设备应用/工程数据。不在仓库、脚本或日志中保存密码。

## 构建约束

gradlew 与 settings.gradle 允许本地 Android SDK 任务。gradle/ide-components.gradle 在任务图执行前阻止本地编译、测试或打包独立组件；原生组件任务仅接受 Linux 且 TERMUX_IDE_REMOTE_BUILD=1。本机不得设置该变量绕过限制。

组件缺少产物时取固定预编译资产，不触发 serverJar。用户于2026-11-30授予移植组件及后续版本（含JAR/AAR/DEX、源码ZIP和配置）的持续公开发布授权，目标为jiaxinchen-max/termux-app-packages的ide-components release；历史逐组三资产待审批记录不再构成当前门禁。发布前仍需完成来源/许可、复现和SHA校验，保留旧资产，不覆盖。普通 APK 只校验 embedded API 组件目录，不依赖 Linux-only generateApiCli。

本地调试按实际设备 ABI 构建，Gradle workers 至多2，JVM 堆有界；同时约束 Ninja/Make 并发。避免反复组装所有 ABI、创建 AVD 或下载整套新工具链。使用 adb install -r 保留数据安装，并核对安装摘要、工程和模型。

现有模拟器Instrumentation冷启动时不并行执行本机编译，避免共享CPU导致Android启动超时。若在测试方法开始前退出，先读取`dumpsys activity exit-info com.termux`区分启动ANR与功能断言；保留失败记录，不通过清数据或重建AVD绕过。

现有 arm64 设备可使用 gradle/ide-local-arm64.init.gradle（本轮已验证的配置），配合 --max-workers=2 与有界 JVM 堆。设置 TERMUX_SPLIT_APKS_FOR_DEBUG_BUILDS=0 可避免额外生成其他 ABI 的空壳调试 APK；此配置只适用于 arm64 本地验证，不是全 ABI 交付。

远程 Java 构建经 tools/ide/linux-subreaper.py 监督。超时先向监督进程发 SIGTERM，让其终止并收取后代；禁止外层 subprocess.run(timeout=...) 直接杀死监督进程。此前错误预检新增的1个 Java 僵尸保留审计记录（47→48），未操作容器 PID1。

## 现有远程工作区

/home/builder/ide-component-builder/app-migration/fd1569572bba4869937e5293ec53560b/source

此前完整 APK SDK 下载超时仅是历史环境准备问题，不阻塞无关组件。独立设计器验证的历史入口为 tools/ide/verify-layout-designer.py；后续需要 SDK 的验证优先在本地 Android 工程中执行聚焦测试。
