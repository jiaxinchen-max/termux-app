# Turnip 统一配套 Zink

## MODIFIED Requirements

### Requirement: OpenGL 与 Vulkan 版本分别表达

Turnip 与 Zink 必须独立选择具体版本。Zink 菜单不得包含“仅 Vulkan”、disabled 或任何关闭 Zink 的候选；新建 Turnip 配置默认选择已验证的 Zink 版本，显示真实安装状态，保持内嵌多级导航。

#### Scenario: 选择及保存
- **WHEN** 用户在 glibc 或 PRoot 的 Turnip 配置中打开 Zink 菜单并保存具体版本
- **THEN** 菜单仅展示具体版本，保存和重新进入后保持精确身份，不新起版本选择 Activity。

#### Scenario: 非法关闭值
- **WHEN** Turnip 配置的 Zink 值为 disabled、缺失或未知身份
- **THEN** 保存或准备明确失败，不自动赋默认值、不迁移、不按纯 Vulkan 继续启动。

### Requirement: Turnip 准备包括所选 Zink

系统必须在 glibc Wine、PRoot Wine 和 ARM64 Hangover 的 Turnip 路径中，准备、校验并加载所选 Zink 的私有依赖及对应绑定，保留真实硬件探测和失败诊断。

#### Scenario: Direct3D 使用 Vulkan
- **WHEN** Turnip 配置选择 DXVK 或 VKD3D
- **THEN** 准备所选 Zink，Direct3D 层仍直接使用 Vulkan，实际 OpenGL 调用使用 Zink；不改变两者的接口分工。

#### Scenario: ARM64 Hangover
- **WHEN** 使用 Hangover 的 Turnip 配置
- **THEN** Zink 走 guest ARM64 原生库，不能新增外部 Box64 依赖或借用普通 Wine 的 Unix 模块。

#### Scenario: 非 Turnip 图形路径
- **WHEN** 当前图形驱动为 VirGL 等非 Turnip 实现
- **THEN** 不准备或加载 Zink，也不继承其私有库路径和环境。

#### Scenario: 必需依赖或上下文失败
- **WHEN** 所选 Zink 缺失、绑定不匹配、依赖损坏或硬件 OpenGL 探测失败
- **THEN** 明确阻止启动并保留具体错误，不自动关闭 Zink、切换版本或软件渲染。

## 规格替代说明

本变更替代原 change 中“OpenGL 与 Vulkan 的选择分别表达”要求下的“纯 Vulkan 配置”场景，取消 Turnip 明确选择仅 Vulkan、跳过 Zink 安装及探测的能力。无需版本号一一对应、独立组件维护、安全安装、运行环境隔离与真实硬件验证的其他要求继续生效。
