# IDE Qt 工具链准备

## ADDED Requirements

### Requirement: 主动准备应同步不可用标准 Qt 的 OpenSSL 依赖

系统 MUST 在用户主动准备且标准仓库 Qt 运行时不可用时，定向选择 OpenSSL 与 Qt 依赖并真实校验。系统 MUST 保留定制桌面 Qt 的禁止覆盖保护，不执行全量升级，不自动移除包。

#### Scenario: 已安装 Qt 但旧 OpenSSL 无法加载
- **WHEN** uic 因缺少 `libcrypto.so.4` 无法运行，但 Qt 包已安装
- **THEN** 准备流程显式选择 OpenSSL，由 APT 解析兼容依赖；校验通过后才成功。

#### Scenario: 首次安装 Qt 且基础环境 OpenSSL 较旧
- **WHEN** 用户在 Qt 工程中首次准备工具链，尚无 Qt 且存在旧 OpenSSL
- **THEN** 同一安装流程明确选择 Qt、OpenSSL、主题与头文件依赖，安装后执行实际运行校验；不需要手工补包，后续检查及重复准备不再维护包。

#### Scenario: 尚未启用 X11 源
- **WHEN** Qt 准备需要安装仓库依赖且尚未安装 X11 源配置
- **THEN** 先成功刷新索引、安装源配置并再次刷新，再安装 Qt 和 OpenSSL；任一步失败不得继续后续安装。

#### Scenario: 健康环境或仅缺 Vulkan 头文件
- **WHEN** Qt 运行时正常
- **THEN** 健康环境重复准备不访问网络；仅缺 Vulkan 头文件时不为此选择 OpenSSL 或替换 Qt。

#### Scenario: 定制 Qt 不可用
- **WHEN** 版本含 `+termuxkwin` 且 Qt 运行时不可用
- **THEN** 提示从桌面修复，在任何包操作之前失败，不能用标准仓库包覆盖。

#### Scenario: 包维护失败或安装未修复运行时
- **WHEN** 刷新、安装失败，或安装返回成功但 uic 仍不可执行
- **THEN** 准备报告失败，不继续或报告就绪；保留实际失败诊断，不无限重试。

### Requirement: 构建检查应保留真实 Qt 故障信息

系统 MUST 显示缺失文件或 uic 加载失败的实际诊断。普通构建和检查 MUST 不安装或升级依赖。

#### Scenario: 共享库 ABI 缺失
- **WHEN** uic 失败并输出缺少共享库的加载错误
- **THEN** 日志包含 uic 路径和原始缺库信息，同时检查失败且未调用包管理器。
