# Hangover 的内置 D3D 依赖

## ADDED Requirements

### Requirement: D3D 切换后保留所选 Hangover 的内置依赖
系统必须在启动选择的 D3D 层前恢复当前 Hangover 的内置 D3D 文件，不能把清理 prefix 等同于内置模块仍可被加载。
#### Scenario: 使用 DXVK
- **WHEN** Hangover 启动 DXVK 或 GPLAsync
- **THEN** system32 从同一 Wine 的 aarch64-windows 恢复内置文件、syswow64 从 i386-windows 恢复，再覆盖所选 DXVK 的文件；wined3d.dll 保持可加载。
#### Scenario: 再次启动或切回内置 WineD3D
- **WHEN** 上一次运行或第三方 D3D 层已替换目标文件
- **THEN** 清理后重新提供当前 Wine 对应内置文件，不保留其他 Wine 或错误架构的实现。
#### Scenario: 源不完整或架构错误
- **WHEN** 所选 Hangover 缺失必需的 wined3d.dll、源文件损坏、架构错误或是符号链接
- **THEN** 在删除 prefix 内现有 D3D 文件之前报错，不复制其他 Wine 的文件兜底。
#### Scenario: 普通 proot Wine 与 glibc
- **WHEN** 使用 Box64/FEX 或 glibc Wine
- **THEN** 本次恢复逻辑不介入其架构与组件选择。
