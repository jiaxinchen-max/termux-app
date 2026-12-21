# proot 图形驱动

## ADDED Requirements

### Requirement: 可安装并选择独立 Turnip 版本
系统必须向 proot Wine 与 Hangover 提供核验过的 Turnip 版本，并将所选版本冻结为容器私有绑定。
#### Scenario: 多版本共存
- **WHEN** 两个容器选择不同版本
- **THEN** 每个容器的 ICD 必须指向自己的 guest 绑定，不能覆盖 guest /usr 或其他版本。

### Requirement: 区分 Wine 宿主架构
系统必须按 translator 使用驱动链路。
#### Scenario: Hangover
- **WHEN** 选择 Hangover 与 Turnip
- **THEN** 使用 ARM64 Wine 和 guest 原生 Vulkan loader，不依赖独立 Box64；DXVK 必须按 Windows DLL ABI 校验并选择 ARM64EC 或 x64 与 x86 配对，不得加载其他 Wine 的 Unix 模块或普通 ARM64 DLL。该约束由 `complete-hangover-dxvk-readiness` 修正。
#### Scenario: 普通 Wine 与 Proton
- **WHEN** 选择普通 Wine/Proton 与 Turnip/DXVK
- **THEN** 冻结所选 Box64、Wine、DXVK 和 ARM64 驱动，保留原有 DLL 分架构安装。

### Requirement: 不伪装成功或隐式回退
#### Scenario: 驱动错误
- **WHEN** 所选库缺失、ELF 架构错误、依赖缺失、ICD 版本非法或挂载身份不一致
- **THEN** 准备或启动必须报明确错误，不回退到 VirGL、软件渲染或其他 Turnip。
