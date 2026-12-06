# 运行摘要

用户以“批准”确认本轮规划及构建／原生生命周期影响后，已完成固定工程向导与资源归属实现、本地验证和直接代码自审。当前等待用户编译安装新 APK 后进行完整交互验收。

已实现五个固定类型：Java CMD、C CMD、C++ CMD、GTK3 C、Qt6 C++。创建时选择语言与运行呈现，Build 保持紧凑动作行并移除可变模式；兼容 v1、未标记 CMake 和活动请求。Java 采用 Gradle application、installDist 后 PTY 执行，不进入 Android 工具链，不要求 Clang／CMake／X11。未新增源码断点调试器。

每个 Linux 构建／Run 和工作区终端标签使用独立原生监督者，subreaper 实际 waitpid 回收，支持宿主进程身份检测、早期取消、TERM→KILL 及完成回执。结束后释放活终端和监听器，只保留有界快照。图形进程清理确认后按身份处理 socket／lock 并释放租约。面板重建只 detach，工作区边界等待 close；清理无法确认则保留 cleanup-pending。日志读取不等待后代持有的 EOF。

验证：55 项聚焦 JVM／Robolectric 测试通过；主机 11 个真实进程／PTY／替身图形场景通过；授权模拟器分别执行打包 ARM64 监督资产与当前源码由 Termux Clang 编译的监督程序，两者各通过 8 个场景，包含 Bash 后台作业／fg／Ctrl-C、宿主退出和连续 15 次回收。Java Gradle 8.7 与 C／C++ CMake 模板真实构建和输入运行通过。四 ABI 监督资产编译、ELF 类型和摘要检查通过。未执行完整 APK 自举构建。

全量 Lint 未通过：termux-ui 488 个、termux-x11 6 个 Error，映射至本轮及保留的未提交修改范围为 0。OpenSpec CLI、基线 specs、权威 Harness 引导与 strict 脚本缺失，未宣称严格门禁通过。真实 GTK／Qt 显示、安装版终端 FD／线程／Surface 计数和完整 Activity／IME／导航生命周期仍待新版 APK 验收。

原有浮窗和控制台未提交改动原样保留，实施前快照和本轮证据位于 `/home/user/workspace/artifacts/linux-project-profiles-20261206/`，详见 `report.md`。用户随后明确授权“推送代码”，本次将提交并推送三轮关联实现。APK 安装和归档尚未执行；产品知识一致性和最终验收保持 Pending。
