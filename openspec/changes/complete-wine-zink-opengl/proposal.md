# 补齐 Wine 的 Zink / OpenGL 硬件加速

## 问题与目标

用户需要运行直接依赖 OpenGL 的老游戏。当前 glibc Wine / Proton 选用 Turnip 时仅配置 Vulkan ICD，缺少完整的 Zink 组件、私有库加载与真实渲染验证。PRoot Wine / Hangover 虽设置了 Zink 环境变量，但这不能证明 OpenGL 库、Wine 的 WGL 能力及实际硬件渲染链路可用。

本次补齐可选择、可安装、可维护、可验证的 OpenGL → Zink → Vulkan → Turnip 链路，覆盖 glibc Wine / Proton、PRoot Box64 Wine / Proton 和 ARM64 Hangover。除直接使用 OpenGL 的游戏外，验证 WineD3D 经 OpenGL 的路径。DXVK / VKD3D 仍直接使用 Vulkan，不能误认为必须经过 Zink。

## 用户可见行为

运行参数 → 通用 → 图形驱动使用现有内嵌多级菜单：进入「Turnip / Zink」后分别选择「Vulkan 驱动（Turnip）」和「OpenGL（Zink）」。Zink 显示真实版本、后端适用范围、安装状态及安装／重装／卸载入口；保留显式「仅 Vulkan」选择，避免纯 Vulkan 配置被强加 OpenGL 依赖。新建 Turnip 配置默认搭配经验证的 Zink；用户显式选择仅 Vulkan 时清楚标明未启用 OpenGL 加速。

Zink 不替代 Turnip，不与任一 Mesa / Turnip 版本号强制一一对应。候选组合按目标 ABI、依赖闭包、Vulkan 扩展和设备验证结果确定。启用后，直接 OpenGL 程序和使用 OpenGL 后端的 WineD3D 均使用实际所选 Zink 库；同一配置中的 DXVK / VKD3D 继续走所选 Turnip。

无法加载所选库、Wine 缺少 WGL 支持、创建上下文失败或出现意外软件渲染时，提供可定位的阶段与原因，不假报成功，不自动切换其他驱动。帮助说明进入 tooltip，错误、进度与确认信息直接显示。

## 范围与非目标

范围包括资源来源核验与必要制包、组件索引与安装维护、配置与多级菜单、glibc / PRoot 库加载、Hangover 架构处理、准备与启动诊断、聚焦回归和 APK 验证。若最终 Wine 组件确实缺少 OpenGL / WGL，则需修正该版本构建并重新核验组件，而非仅判断 DLL 文件是否存在。

不改变桌面模块的渲染设置，不引入新的输入、控制器或 X11 原生改动。不承诺任意 GPU、任意 OpenGL 扩展或所有老游戏兼容。不为了本功能新增旧数据迁移、旧目录识别、旧字段兼容或失败后历史版本兜底；配置按当前契约保存和准备。当前操作的取消、失败重试与安全清理必须完整实现。

## 风险与回滚

主要风险是 Bionic / GLIBC 混用、不同 GLIBC 基线不兼容、Mesa 私有库串版、Box64 包装链路与 Hangover 原生 ARM64 链路混淆，以及仅宿主 glxinfo 成功但 Wine 内 OpenGL 不可用。通过静态 ABI 与依赖检查、真实 GLX / WGL 上下文和分架构样例验证控制风险。

新资源使用独立版本目录；不覆盖全局 Mesa / Turnip 或其他组件。失败提取只清理当前 staging，卸载只清理该组件拥有的文件与收据。代码回滚仅撤销本变更；发布回滚需单独授权并还原对应索引与资产登记，不增加运行期自动回退。

## 规划与授权边界

基线 HEAD 与远端 master-x11-submodule-tmp 均为 5d19957a39513a4ee8d34d4ed5cb59b4845a9076，保持当前 detached HEAD 检出。现有控制器改动与原生子模块修改全部保留。

api_docs 为 N/A：不新增或修改 HTTP API 契约。product_docs 为 Required：最终验收后创建或维护 docs/product/wine-runtime.md，描述 OpenGL / Vulkan 分工、Zink / Turnip 选择、后端架构和失败诊断；当前一致性为 Pending。

本轮只生成中文规划与直接审查，等待用户确认后修改业务代码。组件公开发布、Git 推送和设备安装不因规划生成而获授权。APK 保持 termux-app_apt-android-7-debug_arm64-v8a.apk，禁止 testOnly，由用户手动安装。

仓库缺少 Harness 引导文件、严格验证脚本、OpenSpec CLI、基线 specs 和产品文档索引；手工规划及直接审查不等同于严格门禁通过。
