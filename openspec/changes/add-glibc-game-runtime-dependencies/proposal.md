# 补齐 glibc 核心组件的游戏运行依赖

## 背景与证据

小米 11 的 Native Wine/Box64 环境曾因缺少 glibc Vulkan loader、X11 同步库和音频客户端库影响游戏运行。设备包管理记录确认此前手工安装 `vulkan-icd-loader-glibc`、`libxshmfence-glibc`；本轮安装 `libpulse-glibc`、`alsa-lib-glibc` 后用户确认《古剑奇谭二》恢复声音，现场也出现了 PulseAudio 播放流。这些库未纳入当前核心组件网络安装脚本，新设备可能重复遇到缺包。

## 目标与用户可见行为

- 核心组件 glibc 的既有网络安装流程自动安装上述四个直接依赖，传递依赖由官方包管理器处理。
- 安装成功必须验证对应 glibc 库为非空普通文件，正常指向文件的官方符号链接可以通过；缺失、空文件、目录和断链不能通过。
- 安装器、宿主组件能力探针和运行环境就绪状态保持一致；旧安装缺库时显示未完整就绪，通过现有手动网络安装入口补齐。

## 范围与边界

修改 `install_termux_glibc_runtime.sh`、`TermuxRuntimeComponentProbe`、`RuntimeEnvironmentStatus` 及相关聚焦测试。沿用当前软件源、安装任务和错误状态；不固定现场包版本，不逐个硬编码传递依赖，不引入第三方下载或 Bionic 库替代，不更改 Wine/Box64/图形组件选择、PRoot、游戏 prefix 或正在运行的服务。当前用户请求不授权提交、推送、设备安装或归档。

## 兼容性、风险与回滚

已有完整安装继续可用；旧安装若缺新增必需库会从就绪变为不完整。网络或包安装失败仍走现有失败流程，不自动卸载包或重建 prefix。系统库存在只证明依赖完整，不等于任意游戏兼容。回滚撤销本 change 的安装清单和探针变动；已安装的软件包保留，避免破坏其他客户端。

## 文档与实施门禁

HTTP 契约无变更，`api_docs: N/A`。产品兼容性与安装行为有变化，`product_docs: Required`，验收后更新 `docs/product/runtime-components.md`；当前该文档缺失，规划为验收后建立或按届时能力文档结构归并，一致性保持 Pending。

按工作区 AGENTS.md 的要求，proposal/design/specs/tasks 确认后再编辑业务代码。本 checkout 缺少 Harness 引导、protected-path policy、严格校验脚本、baseline specs 和 OpenSpec CLI；本次手工规划不代表这些门禁已通过。
