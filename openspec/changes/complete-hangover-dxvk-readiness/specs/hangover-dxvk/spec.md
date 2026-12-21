# Hangover DXVK 与组件就绪

## ADDED Requirements

### Requirement: 按 Windows DLL 架构提供 DXVK
系统必须向 Hangover 提供实际兼容的 DXVK 与 GPLAsync，不得因其 Unix Wine 为 ARM64 就整体隐藏。
#### Scenario: Hangover 使用现有共享包
- **WHEN** 选择 Hangover、Turnip 与有效 x64/x86 DXVK
- **THEN** 正确冻结并安装 system32/syswow64，不加入独立 Box64，不修改 Hangover 模拟器选择。
#### Scenario: ARM64EC 优先
- **WHEN** proot 自定义包同时提供完整 arm64ec、x64 和 x32
- **THEN** Hangover 选择 ARM64EC，普通 Wine 选择 x64；只有 ARM64EC 的包不得被普通 Wine 使用。
#### Scenario: 错误架构
- **WHEN** DLL 头、DLL 标志、64/32 位目录或符号链接校验失败
- **THEN** 在复制前明确报错，不隐式换包或改用 WineD3D。

### Requirement: Turnip 真实文件决定就绪
#### Scenario: active 只有嵌套归档
- **WHEN** 准备发现 Turnip 安装记录存在但缺少规范化库或元数据
- **THEN** 通过正常安装链路重新提取并在新目录发布，旧目录及 glibc 原始归档不被修改。
#### Scenario: 子任务假成功
- **WHEN** 安装任务为 INSTALLED 但真实载荷仍不完整
- **THEN** 立即失败，不能误报准备成功、无限重试或等待超时。
