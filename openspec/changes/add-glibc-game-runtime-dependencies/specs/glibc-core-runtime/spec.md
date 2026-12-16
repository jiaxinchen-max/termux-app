# glibc 核心组件依赖

## ADDED Requirements

### Requirement: 网络安装补齐已验证的游戏依赖

glibc 核心组件网络安装 MUST 安装 `vulkan-icd-loader-glibc`、`libxshmfence-glibc`、`libpulse-glibc`、`alsa-lib-glibc`，并由现有官方包管理器处理其依赖。

#### Scenario: 新安装或补齐旧安装
- **WHEN** 用户从现有入口执行 glibc 核心组件网络安装
- **THEN** 安装上述四个包及其解析出的依赖，保留既有基础工具、X11 与 locale 准备
- **AND** 不修改用户的 Wine prefix、游戏目录、驱动选择或正在运行的服务

#### Scenario: 包安装失败
- **WHEN** 新增依赖的安装命令失败
- **THEN** 安装任务失败并保留日志，不继续发布核心组件安装成功

### Requirement: 库文件与就绪状态一致

安装器、宿主组件探针和运行环境状态 MUST 验证 glibc/lib 下 `libvulkan.so`、`libvulkan.so.1`、`libxshmfence.so.1`、`libpulse.so.0`、`libasound.so.2` 均解析为非空普通文件，并满足所有既有就绪前提。

#### Scenario: 已有安装缺库
- **WHEN** 基础 glibc 已存在但任一新增核验库缺失、为空、是目录或符号链接已断开
- **THEN** 组件探针不报告可用，环境状态为 INCOMPLETE
- **AND** 安装后验证遇到相同情况时报告失败，不继续 locale 或发布成功

#### Scenario: 官方链接与完整依赖
- **WHEN** 五个文件均为非空普通文件或指向该类文件的有效符号链接，且既有前提全部满足
- **THEN** 允许安装成功、组件可用及环境 READY

#### Scenario: 没有基础安装
- **WHEN** 原有 glibc 基础标记完全不存在
- **THEN** 保留 NOT_READY 状态，不因共享工具或孤立依赖库而报告完整安装

#### Scenario: 查询状态
- **WHEN** 读取组件能力或环境就绪状态
- **THEN** 只读检查文件，不自动联网、安装软件包或重启游戏
