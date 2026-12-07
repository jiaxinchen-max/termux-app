# 调试工具链准备设计

## 当前链路

IdeActivity.confirmPrepareTools 经现有服务调用 assets/ide/toolchain.sh prepare。脚本按缺失文件收集 Termux 包，执行一次 apt-get update 和一次 install，再准备 Android SDK。IdeBuildService/IdeDebugTask 在调试启动时要求 GDB、Bash、mkfifo 与 JDI，但准备脚本尚未形成对应保障。

## 安装与校验

1. prepare 的缺包集合增加 gdb、bash，以及以 bin/mkfifo 为检测入口的 coreutils；通过显式映射避免把 mkfifo 当成包名，保持现有包列表去重和一次安装语义。
2. 增加仅用于 prepare/check 的完整调试 JDK 校验：保留版本 17–21，确认 java、javac 可执行，并实际执行 java --add-modules jdk.jdi -version。可复用的完整 JDK 不触发安装；自动选中的 JDK 不完整时安装 OpenJDK 17 并按现有候选目录与 bin/java 重新解析、重新校验，不能仅因 java 文件存在选中不完整候选。
3. 用户明确选定的自定义 JDK 不满足条件时，保留选择，显示修复条件并失败；不得安装后悄悄改用其他 JDK。
4. Termux 包安装后实际检查 gdb、bash、mkfifo 可执行并能进行版本探测；任一步失败终止 prepare，不能因 SDK 已存在提前成功返回。check 使用同一调试依赖校验并聚合非零状态。
5. check_java 保留普通 Build/Gradle 的原有含义；新调试检查只接 prepare/check，不能使普通构建依赖 GDB。
6. 中英文 prepare 确认文案列出新增工具与 JDI 校验，沿用 SDK 许可和存储提示。

GDB 版本探测与 JDI 模块探测只证明工具及模块可加载，不等于已证明每个设备允许 ptrace 或完成 JDWP 附加；不得把安装完成表述为所有设备真实调试验收。

## 资源与兼容边界

探测进程同步退出，不启动调试目标、X11、桌面或常驻终端。既有 SDK、工具复用与空间不足处理保持；apt 失败或校验失败停止后续下载。复用 Termux 已配置且由 apt 验签的仓库，不新增远程脚本或独立制品来源。

不自动安装 GTK/Qt 框架全套：本次“这些依赖”承接上一轮讨论的 GDB/JDI 和它们的基础命令；既有 GTK/Qt 编译与运行依赖保持原安装方式。

## 风险、验证与回滚

安装脚本涉及设备包管理器，按主动识别风险路径记录；仓库未提供 protected policy，不能虚构其保护规则。影响限于用户主动准备时增加包和提前校验，不改变包源、权限、签名或原生资源生命周期。规划确认前不修改脚本。

以现有 IdeToolchainScriptTest 执行真实脚本和受控命令，覆盖一次合并安装、重复准备免网络、JDK 自动解析、自定义 JDK 拒绝、包管理器与版本探测失败、缺少 JDI、旧构建兼容；资源文案做 XML 解析与差异审阅。保留现有 Android SDK 准备回归。

回滚仅还原本次脚本和资源差异，保留已安装的通用包、SDK、用户工程与 JDK 选择；不运行卸载。新 APK 由用户另行编译安装。本任务不含 Git stage/commit/push 或归档。

## 工具限制

OpenSpec CLI、openspec/specs、docs/product/README.md、四个 Harness 引导文件及严格门禁脚本缺失。以现有变更格式手工写入并直接审阅结构、范围、证据路径；不冒称 CLI 生成、独立审阅或 strict gate 已通过。
