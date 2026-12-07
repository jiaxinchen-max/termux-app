## ADDED Requirements

### Requirement: 准备工具链包含调试基础依赖

用户主动准备工具链时，系统 MUST 将缺失 GDB、Bash、提供 mkfifo 的 coreutils 与现有缺失包合并到同一次安装请求；已有可用工具 MUST 复用，不重复下载。系统 MUST 在准备成功前验证这些命令可执行并可加载。

#### Scenario: 部分调试依赖缺失

- **WHEN** 已有编译与 SDK 工具，但 GDB 或 mkfifo 缺失
- **THEN** 安装 gdb 或 coreutils 对应包，并在同一安装流程内补齐其他缺失包；校验成功后才完成

#### Scenario: 重复准备完整工具链

- **WHEN** 所有工具和 SDK 均满足条件
- **THEN** 不调用包安装或 SDK 下载，检查通过后复用

#### Scenario: 安装或探测失败

- **WHEN** apt 返回失败、安装后仍缺工具，或 GDB/Bash/mkfifo 无法加载
- **THEN** prepare 返回非零，准确报告缺失或失败项，不显示准备完成且不继续不必要的 SDK 下载

### Requirement: 提前确认 Java 调试模块

prepare 和 check MUST 确认所选 JDK 为兼容的 17–21、具有 java 与 javac，并能加载 jdk.jdi；APK 内置调试助手 MUST 继续复用。

#### Scenario: 自动 JDK 不完整

- **WHEN** 未设置自定义 JDK，现有 Java 缺失、版本不兼容、缺 javac 或 jdk.jdi
- **THEN** prepare 补装 OpenJDK 17，重新解析安装目录并复查；不能成功则失败

#### Scenario: 自定义 JDK 不支持调试

- **WHEN** 用户设置的自定义 JDK 不满足完整调试 JDK 条件
- **THEN** 明确提示更换或修复所选 JDK，保留选择并失败，不静默覆盖

### Requirement: 准备与检测结果真实且保持构建兼容

工具链检测 MUST 报告调试依赖缺失并返回失败。普通 Build/Gradle 任务 MUST 保留原有前置条件；不在 Debug 或查看工程时自动安装包。

#### Scenario: 旧安装缺少 GDB

- **WHEN** 用户执行检测工具链
- **THEN** 检测不误报全部就绪，并提示通过准备工具链补齐
- **WHEN** 用户仅执行已满足原条件的普通 Gradle 构建
- **THEN** 不因缺少 GDB/JDI 阻止该构建

#### Scenario: 安装前提示

- **WHEN** 用户打开准备工具链确认窗口
- **THEN** 中英文文案均说明将补齐调试依赖，保留已有复用、磁盘空间和 SDK 许可说明
