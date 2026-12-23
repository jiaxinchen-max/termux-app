# Wine 接入 Vortek 图形后端

## 目标

用户要求把仓库已有的 Vortek 能力接入 Wine，并用小米11验证。当前 Termux:X11 已编入 Android Vortek 服务端，但 Wine 图形菜单、组件目录、依赖准备和启动脚本尚未形成可用链路。本次新增真正可选、可安装、可启动、可诊断的独立 Vortek 后端。

## 规划中的行为

- 在现有内嵌图形驱动菜单增加 Vortek，使用手机系统 Vulkan；与 Turnip、VirGL 并列，不新建 Activity、不新增常驻说明区域。
- 从固定上游源码构建 ARM64 glibc Vortek 客户端，消除 Winlator 硬编码路径，通过明确传入的 socket 连接本 App 的 Termux:X11。组件使用独立 ID 与安装目录，不覆盖其他图形库。
- 接入 glibc Wine、普通 PRoot Wine 和 ARM64 Hangover。普通 Wine 继续由 Box64 包装原生 Vulkan；Hangover 使用 ARM64 原生客户端，不添加外部 Box64。
- 准备、安装、冻结绑定、启动、运行日志及卸载均识别所选 Vortek 组件。缺失组件、错误 ABI、协议不符、socket 不可用、系统驱动缺少 Vulkan 能力时明确失败，不自动改用 Turnip、VirGL 或软件渲染。
- 本轮首先支持 DXVK／VKD3D 经 Vortek 使用 Vulkan。Vortek 的 OpenGL／WineD3D／Zink 组合本轮不开放；不能因为现有 Turnip 配有 Zink 就声称 Vortek 也已支持。
- 小米11验证包含真实客户端 Vulkan 调用、X11 窗口呈现和 Wine 程序出画面。握手通过不能代替渲染通过；不同 Wine 架构和 D3D 版本分别记录。

## 已确认的可行性与边界

上游 `brunodev85/vortek` 的固定提交 `b1730c5def9b575672e671aee11d79ae7adc63d1`，其请求码、序列化、ring buffer 头文件和实现与仓库服务端对应文件在规范化换行后逐一相同。最新客户端已有不同协议，不直接使用。仍需实现后验证完整 RPC、内存和呈现流程，源码相同不等于设备通过。

小米11已通过远端 ADB 连通，Android 14、Adreno 660；本轮只进行了只读检查，未唤醒、启动游戏或安装 APK。系统声明的 Vulkan feature 不能代表所有 DXVK／VKD3D 版本都受支持，实测以真实 Vulkan 属性与扩展为准，不伪造高版本能力。

只接入内置 Termux:X11 的 Vortek 服务。外置 Xlorie 没有经本次核实的对应服务，选择不支持的组合时提前报错，不替用户切换 X 服务。

## 实施和交付范围

修改 Wine 图形选择、组件元数据及构建脚本、配置和依赖校验、PRoot 绑定与准备收据、native／PRoot 启动、必要的 broker 接入以及聚焦测试。先在远端编译机构建客户端组件，在本地构建 APK；若需要修改原生服务端，必须重编并核对 APK 内实际二进制，不能复用旧库冒充。

APK 保持 `termux-app_apt-android-7-debug_arm64-v8a.apk`，正常签名、无 testOnly，由用户手动安装。设备可先用隔离目录部署测试组件和探针；新 APK 的菜单验收等待用户手动安装后执行。公开组件发布、代码推送不由本规划代为授权。

不考虑旧数据：不迁移旧图形值、不接受旧路径别名、不补造安装收据、不对历史配置静默修复。保留当前已有的控制器和 X11 未提交修改。

## 文档、审核与确认

无 HTTP 合同变化，`api_docs: N/A`。新增用户可见能力，`product_docs: Required`，目标为能力级 `docs/product/wine-runtime.md`，最终验收前一致性保持 Pending。

变更将取代 `add-games-dual-runtime-backends` 中“拒绝 Vortek”这一特定场景；Gladio 和其他未接入后端继续拒绝。仓库缺少规定的 Harness 引导文件、严格校验脚本、OpenSpec CLI 和基线规格，直接源码与文档审查不记作严格门禁通过。

本阶段仅新增规划与研究证据。按照工作区 AGENTS.md 的 Stage 1/2 确认要求，用户确认具体方案和受保护范围后再改业务代码。

## 2026-12-23 交付补充

用户明确要求修复菜单残留的“仅 Vulkan”、发布组件库并本地编译 APK。当前源码已删除该伪选项，本轮增加实际版本页回归证据并确认最终 APK 使用当前菜单。授权范围包括 Vortek 二进制及对应源码发布、组件库索引提交推送、APK 内嵌索引同步和本地构建；本轮不包含应用代码提交推送。
