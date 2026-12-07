# 实施与验证记录

规划及列明的风险路径已获本轮用户“批准实施”。用户最新要求“先不用支持安卓项目的调试”，当前范围为五类 Linux 工程。业务实现已落地，验收尚未全部完成；本文记录实现事实与证据，不把设计目标或旧 APK 当成本轮功能已通过的证明。

## 当前实现

- 仅 Linux 工程的工具栏及菜单提供 Debug，面板使用图标控制和可收起的线程、调用栈、变量、断点列表。断点存储于宿主私有目录，支持编辑后行锚点移动、禁用、删除、重建恢复和实际绑定反馈。执行行及异步导航核验暂停代次、源码摘要与草稿。
- 服务拥有唯一调试会话。私有 FIFO 控制通道提供有界帧、命令队列、超时和错误诊断；启动绑定完成前禁止继续／单步，过期变量不回填界面。
- Java 使用仓库自编译、带 SHA-256 的外部 JDI 辅助 Jar。本次 Gradle 调试构建使用独立目录及任务局部初始化脚本，保留源码、行号和局部变量表；仅目标 JVM 注入 JDWP 等待参数。记录源码及分发目录（含依赖 Jar）摘要，在连接后恢复之前重新核验。
- C/C++、GTK3、Qt6 使用 GDB/MI2，独立调试构建和真实可执行文件。无符号目标不能直接运行调试。MI 与 inferior 独立 PTY 分离，监督者桥接标准输入／输出及尺寸变化，恢复外层终端设置，等待所有后代退出后记录清理完成。
- Android 调试整体延期，已移除专属目标／ADB／任务类、设备配置、服务操作、启动／附加流程及专用测试。Android 工程无 Debug 图标、菜单及断点交互；切换回 Linux 后恢复调试入口，保留原快捷项。Linux 会话停止统一结束本会话目标，产物摘要由 Linux 调试任务独立持有。
- 保护既有 Build／Run 路由，不修改共享 JNI、第三方源码、Manifest 或签名发布配置。产品文档保持 Pending。

## 已取得的证据

外部证据目录：`/home/user/workspace/artifacts/ide-source-debugging-20261207/`。

| 项目 | 结果及证据 |
| --- | --- |
| 编译与自动化回归 | `tests-linux-scope-regression.log`：107 项通过，0 失败／错误／跳过；包含真实离线 Gradle 多模块构建、协议非法输入、源码／分发摘要、过期暂停、启动控制竞态、幂等停止、视图重建、断点持久化、Linux／Android 工程入口切换、原 Linux／编辑器及任务状态回归 |
| Java CMD | `jdi-jvm-probe.log`、`cpp-java-expansion.log`；本次 `jdi-linux-scope-host.log` 额外验证收敛后辅助 Jar 的 JVM 断点、三种步进、变量和 PTY 输入输出。既有设备证据为：真实 Termux JVM 断点、三种单步、线程／栈／局部变量、对象／数组展开、暂停、输入及 `14:hello` 输出；未调用对象的 toString |
| C / C++ CMD | `gdb-mi-probe.log`、`art-fifo-20cycles.log`、`cpp-java-expansion.log`、`ctrl-c-debug.log`：实际 GDB/MI、生产 ART FIFO 客户端、独立 PTY、三种单步、结构体／数组、Ctrl-C、暂停继续与停止 |
| GTK / Qt | `graphics-backend.log`：真实控件信号回调命中，三种单步、变量／栈，继续后输出 `CALLBACK=14` 并返回事件循环；停止后监督回执完成，:85 socket／lock 均已释放。此测试通过信号触发控件，不能替代 APK 浮窗触摸验收 |
| 重复清理 | `art-fifo-20cycles.log`：Java 与 C 各 20 次，交替正常退出和暂停时停止，全部 `cleanup=complete`、事件线程归零。后续探针也检查私有 FIFO FD 已关闭；没有宣称 20 次 Surface 循环已完成 |
| 原监督回归 | `supervisor-host.log`、`supervisor-termux.log`：提前取消、忽略 TERM、double fork／setsid、无关进程保护、PTY、Ctrl-C、后台／fg、宿主死亡与重复运行 |
| Lint | `lint-differential.json`、`lint-linux-scope-java-only.log`：变更行无新增问题；全仓已有错误仍在。完整任务另受 X11 CMake 缺少 Bison 阻断，未将屏蔽无关 native 任务的源码检查冒充完整 Lint 通过 |

探针、构建脚本和复现说明在 `tools/ide/debug/`；探针运行当前生产 FIFO 后端，未安装替换 APK。

## 尚未通过的验收

1. **新 IDE APK 的界面／生命周期验收**：未安装新 APK，触屏行侧断点、IME、隐藏／Home／旋转恢复、图形 Surface 及二十轮完整 UI 资源矩阵保持未验收。Robolectric 的视图重建和旧 APK 截图不替代此项。
2. **严格门禁**：当前仓库缺少 OpenSpec CLI、Harness 引导／严格脚本及基线规格，继续如实记录不可执行。

Android 真机协议与安装产物验证已随用户要求延期，不属于本轮验收阻塞；旧探针结果保留在外部证据目录作为历史记录，不用于声称当前支持 Android 调试。

代码直接自审已记录在本轮台账，非独立审阅。用户随后已单独授权 Git 提交并推送到 `master-x11-submodule-tmp`，提交身份取自用户提供令牌对应的 GitHub 账号。APK 安装部署、最终验收、产品文档定稿及归档仍待各自授权和验收。

## 2026-12-07 安装验证后的两项修复

此前用户安装的 `c4e739a9` APK 验证发现：四类原生项目在 GDB 18.1 的彩色 banner 处报 `Invalid MI escape`，Java 调试任务仍在运行而底部显示 `No task`。用户“修复这些问题”已授权本轮修复，当前工作区已完成，尚未提交、推送或安装修复版 APK。

- `IdeMi` 接受 GNU `\e` 并解码 ESC，未知转义和结构错误继续拒绝；GDB 启动加 `--quiet` 和 early-init `set style enabled off`，保留 `--nx --nh` 与 `set auto-load off`。
- Linux runner 在每轮监督回收确认后恢复任务 running；阶段交接在 `JOB_LOCK` 下核验任务 id、Linux 请求、可继续状态和取消标志。普通 Run 和 Debug 共用这一路径，取消、cleanup-pending 及其他任务不能被迟到阶段恢复。
- 任务栏补齐 cleaning／cleanup-pending 的中英文标签，并保留停止入口。修复未修改进程回收、显示租约或终止顺序。

证据目录：`/home/user/workspace/artifacts/ide-debug-repair-20261207/`。修复前两个回归用例确实失败；修复后 13 项定向测试及 114 项相关回归全部通过（无失败、错误或跳过）。真实旧 banner 的 27 条记录（含 3 条 GNU ESC）全部回放通过；模拟器 GDB 新参数探针确认无 banner、style off、auto-load off，12 条新输出均可解析。探针未启动目标，也未替换安装 APK，不能替代 UI 调试验收。

直接自审见 `.harness/runs/add-ide-source-debugging/repair-review.yaml`，非独立审阅。Java／资源 Lint 变更行无新增问题；全仓原有 460 Error、28 Fatal、188 Warning 数量未变。完整 native Lint 仍受缺少 Bison 阻断，Harness strict gate 和 OpenSpec 工具缺失，不宣称完整门禁通过。

本轮源码缺陷已解决，新 APK 的四类原生项目调试与任务栏仍待重编安装后复测。IME 字符准确性、二十轮完整 UI 资源矩阵、最终产品验收与文档一致性继续 Pending；Android 调试仍延期，不归档。
