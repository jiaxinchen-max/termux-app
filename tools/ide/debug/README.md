# IDE 调试桥

JDI 辅助进程由本仓源码构建（仓库许可证），仅运行于 Termux JDK 17 或更新版本；不在 Android VM 中加载 `com.sun.jdi`，不随 APK 分发 JDK 或 GDB。使用系统已安装工具，缺失时显示依赖诊断，不静默下载。

`./gradlew :termux-ui:generateIdeDebugAssets` 构建可重复 Jar 和 SHA-256；宿主复制时复核摘要。`common` 中的版本 1 协议为有界长度帧及 Base64 字段，程序输出单独经过 PTY。

本机调试需要 GDB/MI2（当前实测 Termux gdb 18.1-1）、Clang/CMake 或具备 jdk.jdi 的 JDK（当前实测 17.0.21.1）。GTK3/Qt6 沿用工程既有 X11 依赖和显示租约。本轮只支持这五类 Linux 工程，Android 项目调试延期。

`test/BackendProbe.java` 在 ART 上直接运行生产 FIFO 后端，`test/probe-fifo.py` 在真实 PTY 和当前 supervisor 下运行目标，检查断点、三种步进、过期暂停、输入、停止以及 wait 回执；用于协议集成验证，不能替代新 APK 的触屏、旋转和图形 Surface 验收。先用 SDK javac/d8 编译探针，再将探针、当前调试桥及 supervisor 复制到专属 Termux 临时目录；测试完成仅清理该目录和自己的进程。

复现协议探针（在仓库根目录，SDK 的 `ANDROID_HOME` 和已解析的 Gradle 缓存可用）：

```sh
./gradlew :termux-ui:generateIdeDebugAssets
python3 tools/ide/debug/test/build-probe.py /tmp/ide-debug-probe
```

将输出 `classes.dex`（Android 15 上设为只读）、当前 helper Jar、当前 ABI supervisor 及对应脚本放进测试专属 Termux 目录。`probe-fifo.py <目录> 20` 运行 Java／本机循环；第三个参数 `ctrlc` 验证真实终端 Ctrl-C；`probe-graphics.py <目录>` 编译并调试 GTK／Qt 控件回调，继续后核对输出及显示清理。探针中定义的样例须保留调用断点行（Java 第 9 行、本机第 8 行）；样例包含 `twice`、局部变量 `value=7`，输入 `hello` 后输出 `14:hello`。可另加 `pair.number=42` 和 `values={11,23,47}` 检查字段／数组展开。图形脚本自带样例源码，需要已安装框架、Termux:X11 和 `linux-run.sh`／`linux-window`，只使用未被占用的私有 :85。

当前验收状态见本轮 OpenSpec 的 `implementation.md`。ART 上运行宿主协议探针不代表提供 Android 项目调试。
