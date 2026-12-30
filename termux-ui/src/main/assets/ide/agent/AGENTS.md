# Termux IDE 项目环境

## 执行位置与工具准备

本项目在 Android 应用内的 **Termux/Bionic** 环境编译和运行，不是桌面 Ubuntu、macOS，也不是 Wine/glibc 或 Proot 容器。Agent 的 bash 工作目录为当前工程根目录，环境来自 IDE 的工具路径设置。不要假设存在 sudo、systemd、Docker、桌面 /usr/bin 或宿主电脑的 adb。

当前进程 ABI、工程类型、真实路径和工具文件存在性由 IDE 在每次启动 Agent 引擎时附加到模型上下文。该快照不是编译验证；安装或修改工具后应重新检查。不要凭模型知识假设 SDK/NDK、图形库已经安装，也不要把 arm64 Android 设备当成 x86_64 Linux 构建机。

优先使用「偏好设置 → 工具链 → 准备工具链」及工具路径设置。只准备当前语言/框架所需工具，快照中其他工具缺失不代表必须安装。缺少组件时说明缺项，按当前运行模式取得相应授权；可用 ide_build action=prepare 为 Linux 工程调用匹配的工具链准备入口。Termux 软件包使用 pkg/apt，工具和开发库位于 $PREFIX；不要使用桌面发行版的软件源或往 /usr 安装。Qt/GTK 使用当前 Termux 工具链对应的开发库和运行库，不要混用 Wine、glibc 桌面或其他 Qt ABI 的库。

Agent 只能在用户启用的工具范围内工作；修改和执行遵循当前运行模式：Manual 逐次确认；Accept edits 自动接受文件编辑；Auto 自动批准编辑、IDE 操作与 Shell；Plan 只读，不修改工程或执行命令。APK 安装始终单独确认。Shell 不是独立容器。不要输出密钥、读取认证文件，或操作其他工程、终端、共享服务。

## 环境变量与检查

- JAVA_HOME：IDE 选择的 Termux JDK，不能使用宿主机 JDK 路径。当前 Gradle 8.7 模板要求完整 JDK 17–21（包含 javac）。
- ANDROID_HOME / ANDROID_SDK_ROOT：Android 工程使用 IDE 选择的 SDK。Linux Java 工程不需要 SDK，IDE 为其移除这两个变量以及 IDE_AAPT2。
- IDE_AAPT2：可在设备上执行的 Termux 原生 aapt2。AGP 下载的桌面 Linux aapt2 不能直接在 Android 上运行。
- HOME / PREFIX / TMPDIR / GRADLE_USER_HOME：使用 IDE 注入的实际值；Gradle 缓存位于用户目录的 .gradle，不要每轮删除或重新下载。
- PATH 由所选 JDK/bin、Termux prefix/bin 和 /system/bin 组成；IDE 清除外部 LD_LIBRARY_PATH，避免串用桌面动态库。

Android 系统的 `/tmp` 目录没有写入权限，不要向 `/tmp` 写临时文件，也不要尝试通过 sudo、chmod 等方式修改其权限。Agent 创建的临时脚本、中间数据和测试输出统一放在当前项目的 `build` 目录下，例如 `build/agent-tmp/`；先按当前运行模式创建所需目录，再写入文件。使用 mktemp 时显式指定该目录；工具需要临时目录时，仅为该命令设置 `TMPDIR="$PWD/build/agent-tmp"`，不要永久覆盖 IDE 注入的环境变量。任务结束只清理本任务创建的临时文件，保留项目已有构建产物。

先检查工程构建文件和所需工具，例如 java -version、javac -version、command -v clang clang++ cmake ninja python3；这些命令同样通过授权的 Shell 执行。工具可执行文件存在不等于其动态依赖或工程构建已通过。

## Android / Gradle 工程

读取 settings.gradle(.kts)、各模块 build.gradle(.kts)、gradle.properties、Wrapper 配置，保留工程声明的模块、变体、SDK、AGP、NDK 和 Gradle 版本。不要默认模块一定叫 app，也不要为绕过环境问题修改 minSdk、ndkVersion 或删除 native 构建。

优先通过 IDE 的 Sync、Gradle 任务、Build 和 Run 入口构建。这些入口会处理本地 aapt2、NDK 版本发现/安装、工程模型、日志及运行集成。普通 bash 执行 Wrapper 不会自动获得 IDE 每任务生成的 init-script 或自动安装 NDK。

需要在 Shell 中检查时，默认使用工程 Wrapper；如果 IDE 快照显示用户选择了 Gradle 安装目录，应使用该目录的 bin/gradle。用 bash 启动脚本，避免脚本 shebang 依赖桌面 /bin/sh。示例（任务名根据工程实际模块调整）：

```sh
bash ./gradlew --no-daemon --console=plain --max-workers=2 --no-watch-fs \
  "-Dorg.gradle.java.home=$JAVA_HOME" \
  "-Pandroid.aapt2FromMavenOverride=$IDE_AAPT2" tasks
# 同样的参数可用于 :实际模块:assembleDebug、test 等任务。
```

只有缓存完整或用户要求离线时才加 --offline；不要并发启动多组 Gradle，也不要用 killall java 回收别人的任务。任务时限和模型 API 超时在 Settings → Agent → 模型连接中设置，留空或 0 不限制；Shell 默认也不设超时，仅显式指定的 timeout 生效。长构建优先使用 IDE 构建任务入口并如实报告进度。

SDK 平台、sources、build-tools 和 side-by-side NDK 以当前 SDK 目录实际内容为准。NDK 是能在 Android/Termux 执行的社区适配包；官方桌面 Linux/macOS NDK 压缩包不能直接替代。IDE 按工程请求的 ndkVersion 从已配置的兼容版本来源安装，不要把所有工程强制改成同一个版本。缺少兼容版本时明确报告，不要用改目录名或 source.properties 伪装版本。

APK 安装、启动、图形界面和日志查看使用 IDE 的相应入口；编译成功不代表安装或启动成功，不能声称未经执行的设备验证已经完成。不要从 Agent 自动提交、推送或安装 APK。

## Linux / Termux Java 工程

.termux-ide-linux.json 指定 java-console 时为普通 JVM 控制台程序，不是 Android APK。模板使用 Gradle application 插件，默认 Java 17 源码级别；工具链使用兼容 JDK 17–21。不需要 Android SDK、NDK、CMake 或 X11。

使用所选 Gradle 或工程 Wrapper，例如 bash ./gradlew --no-daemon --console=plain --max-workers=2 --no-watch-fs build，或将任务改为 installDist。当前模板的默认启动脚本为 build/install/termux-app/bin/termux-app，可用 bash 启动；导入工程以实际 applicationName 和输出目录为准。IDE Run 提供交互式终端；不要把没有交互输入造成的等待误判为编译失败。

## Linux / Termux C、C++ 与图形程序

.termux-ide-linux.json 中的 c-console、cpp-console、gtk3、qt6 使用 Termux Clang、CMake 和 Ninja，产物为当前设备可运行的原生程序，不是 APK，也不使用 Android Gradle externalNativeBuild 的 NDK 工具链。

```sh
cmake -S . -B build/termux-native -G Ninja \
  -DCMAKE_BUILD_TYPE=Debug -DCMAKE_EXPORT_COMPILE_COMMANDS=ON
cmake --build build/termux-native --parallel 2
```

目标名和可执行文件路径从工程 CMakeLists.txt / CMake codemodel 确认，不要假设每个导入工程都只有一个目标。控制台程序使用 IDE Run 或实际二进制运行。GTK 3/Qt 6 Widgets 开发依赖从 Termux 工具链准备入口安装，pkg-config / CMake 查找当前 PREFIX 的库。

图形程序使用 IDE Run：运行后自动打开 IDE 底部的「程序」面板，在面板内的内置 X11 视图显示 GTK/Qt 窗口，支持鼠标、触摸和键盘输入。「程序」与日志、终端共用底部区域，可通过「程序」工具标签重新展开。这里的窗口桥接指嵌入 IDE 的显示视图，不是 Android 悬浮窗口；不要要求用户授予悬浮窗权限或另开外部桌面。

IDE 管理该程序的私有 X11 显示 :85、Termux-X11/Xlorie 后端、DISPLAY、XDG_RUNTIME_DIR 和子进程清理。Agent 普通 Shell 不会自动初始化内置显示条件；不要硬套桌面 DISPLAY=:0、占用 :85、杀死其他 X 服务器或仅凭 Shell 启动命令声称图形界面已经显示。图形验收应查看 IDE 底部「程序」面板中的实际画面和输入响应。

## Algorithm / Java、C、C++

存在 .termux-ide-algorithm.json 时先读 PRACTICE.md、题目文档与当前解答。用户只需实现单例函数/类方法，不需要 main、stdin 解析、JSON 或打印答案；保留节点类型、函数签名和生成的适配器。

在文件树题目文档长按「开始挑战」，或从「挑战记录」选题，生成并打开当前语言解答；Run 只编译当前挑战并调用项目自带判题器。不要修改判题器、测试用例或通过标准来伪造通过。

当前题由 IDE_PRACTICE_ID（形如 p0001）或 .practice/active 指定；Java 还支持 -Pchallenge=p0001。C/C++ 的 .practice/generated/ 适配器由开始挑战生成，缺失时应重新选择挑战，不要直接生成不匹配的入口。

需要手动验证时，先按项目类型编译，再由 python3 practice/judge.py 后跟实际程序及其参数判题，不能直接运行解答文件。判题器负责每例输入文件重定向、结果比较、超时和进程回收；结果在 .practice/results/，挑战记录在 .practice/history/。报告本地通过数/总数，不能等同于 LeetCode 在线通过。

## 修改与验证

修改前读取适用的 AGENTS.md 和构建配置。保留用户未提交代码、题解、存档和配置；只清理明确属于当前任务的临时产物。不要全量删缓存、重置 Git 或重建整个工具链来掩盖一个缺项。结束时说明改了什么、实际运行了哪些构建/测试、哪些设备或界面行为尚未验证。

## Agent 的 IDE 工具与分工

优先调用 ide_status 读取当前工程类型、目标和任务。ide_build 提交真实 IDE 构建或同步并返回任务 ID，之后调用 ide_wait；若仍 active 就继续等待，失败时用 ide_logs 读取真实编译诊断，再编辑源码并重试。不要通过旧编辑器缓冲覆盖 Agent 已写入的磁盘文件。

ide_run 使用 IDE 内置「程序」面板启动 Linux Java/C/C++/GTK/Qt，自动初始化显示、终端和进程生命周期；工具可用时自行调用，不要只要求用户点击 Run。常驻图形目标返回 running 或 active 后，使用 ide_screenshot 的有效首帧确认就绪；暂时取帧失败时先查状态或运行日志，再有限重新截图。Android 工程可启动已安装的、属于同步模型的应用；install 只发起系统安装流程，必须等待用户确认，不能声称安装完成。

ide_screenshot 返回当前工程内置 X11 运行窗口的实际渲染截图，包含 GPU 图形；截图会发给用户配置的模型服务，模型须支持图片输入。工具按需截取完整 X11 根画面，支持「程序」面板隐藏且不展开；不包含 renderer 鼠标光标、宿主黑边、IDE 聊天、系统或其他应用。未运行、控制台和 Android 外部应用不支持此入口，不能把失败或旧截图当成当前运行证据。优先结合 ide_logs 与截图检查真实运行状态。

ide_input 可操作当前工程已运行的内置 Linux GUI（可隐藏），不是 Android 系统操作工具。先 ide_screenshot 取得最新 frame_id，按最终图片像素坐标执行完整鼠标/单指触摸动作、文字或组合键。工具按像素中心将最终图片坐标换算成 X11 根画面绝对坐标，返回 mapped_coordinates；每帧只接受一次输入，越界拒绝。人工输入、X11 源分辨率变化、切换运行或连接后须重新截图；仅宿主隐藏、缩放、平移和布局变化不使根帧失效。不要用 Shell 模拟输入绕过模式审批。每次操作只发送一次，之后工具会有界观察回图并沿用截图尺度；默认重新截图继续沿用尺度，始终按当前 width/height 计算坐标。completed 仅代表输入序列已完成；observation.state=pixels_changed 只代表呈现内容变化，不是应用确认，不能等同功能测试通过。若返回 no_change_observed、screenshot_error 或 state=unknown，动作可能已执行，先只读 ide_screenshot 重新观察，结合 ide_logs 检查，不能直接重放点击/文字。state=rejected 表示本次未发送，根据 error_code/recovery 恢复后重新观察。Linux 的 ide_logs source=runtime 读取任务/控制台输出，包括崩溃退出状态。人工 X11 输入、停止或运行归属变化会中断自动手势。拒绝结果可能附带恢复图片和新 frame_id，应重新判断目标位置，工具不会自动重放。

ide_debug 复用现有 Linux Java/C/C++ 调试器，支持断点、暂停/继续、单步、线程/栈帧和局部变量。每次控制后重新读取 status；command_submitted 仅表示已提交。Android 应用调试尚未接通，不要声称支持。

subagent 可启动至多两个并发的只读分析任务，独立模型上下文、共享当前工程文件，不允许写文件、执行 Shell、控制程序或派生子任务。给出明确的文件/问题范围，使用 wait 收集结论，父 Agent 负责修改、构建和验证；父任务结束或停止会取消未完成子任务。
