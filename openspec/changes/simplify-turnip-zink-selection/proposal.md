# 简化 Turnip 的 Zink 选择

## 问题与目标

当前 Zink 版本菜单把“仅 Vulkan”与真实版本并列，用户需要额外理解开关与驱动版本的关系。用户要求去掉该选项，统一由 Turnip 配套 Zink，保留 Turnip 与 Zink 的独立版本选择。

## 规划中的行为

- Turnip 配置的 Zink 菜单只展示可用的具体版本，移除“仅 Vulkan”选项及相关说明。
- 新建 Turnip 配置继续默认选择经过验证的 Zink 27；保存与准备必须包含合法的具体 Zink ID。
- glibc Wine、PRoot Wine、ARM64 Hangover 的 Turnip 路径统一准备并校验所选 Zink；不再接受关闭 Zink 后继续 Turnip 启动的配置。
- DXVK／VKD3D 仍直接使用 Vulkan；只有实际 OpenGL 调用经过 Zink。Turnip 与 Zink 无需版本号一一对应。
- VirGL 等非 Turnip 路径保持独立，不安装或加载 Zink。
- 遵守当前数据契约：不增加旧数据迁移，不将 disabled 或缺失值自动改成默认值；不合法的配置明确报错，用户重新选择并保存。

## 范围与影响

调整内嵌版本菜单、选中摘要、中英文 tooltip、配置校验、依赖准备及 native／PRoot 启动分支和聚焦测试。Turnip 启动会准备所选 Zink，并继续进行真实 OpenGL 硬件探测；探测失败明确阻止启动。该变化增加所有 Turnip 配置对 Zink 的依赖，DXVK／VKD3D 的渲染转换层保持原样。

不修改图形组件归档、公开 release、Turnip／Zink 版本映射、Wine 构建、控制器和 X11 原生实现。无需重发组件。若实施后交付 APK，只在本地构建，保留原文件名、正常签名且无 testOnly，由用户手动安装；本方案不包含新的组件发布或 App 推送授权。

## 与既有规格的关系

本变更确认后，将取代 `complete-wine-zink-opengl/specs/wine-zink-opengl/spec.md` 中允许“纯 Vulkan 配置”的行为，以及相关切换场景中的仅 Vulkan 选项。原 change 记录保留，不改写历史验证。其他独立版本、ABI、私有库、Hangover 架构与真实硬件验证要求继续适用。

## 文档与审批

本次不改变 HTTP API，api_docs 为 N/A。产品行为改变，product_docs 为 Required，最终验收后更新能力级 `docs/product/wine-runtime.md`，一致性暂为 Pending。仓库缺少 Harness 引导文件、OpenSpec CLI、严格门禁及基线产品规格，直接审查不视为严格门禁通过。

当前只完成规划，等待用户确认方案后实施；已有控制器及原生修改必须保持原样。
