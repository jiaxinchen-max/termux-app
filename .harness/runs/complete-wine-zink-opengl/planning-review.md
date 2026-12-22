# 直接规划审查

按 expert-reviewer 审查本次 proposal、design、tasks、增量规格与台账，未委托其他 Agent。审查依据包括当前 Wine 启动、组件提取、领域配置、菜单和 PRoot 绑定源码；旧 change-local 规格中的历史兼容要求不沿用。

结论：可提交用户确认，无开放 MUST_FIX。规划已覆盖原生 OpenGL 老游戏、WineD3D、三类 Unix 执行架构、GLIBC / Bionic 隔离、独立组件维护、纯 Vulkan 不强依赖 Zink、现有多级菜单、日志导出和失败清理。

重点检查：不能把设置 GALLIUM_DRIVER=zink 视为接入完成；不能把宿主 glxinfo 通过视为 Wine WGL 可用；不能把包含 Zink 的软件 Vulkan 渲染误认成 Adreno 硬件；不能从 Windows PE32 推断必须放入 ARM32 Unix 库；不能将所有 Mesa 版本都假设为独立 zink_dri.so；不能跨 GLIBC 基线无验证地共用包。以上边界均有设计与可验证任务。

资源候选、真实版本、来源摘要和设备兼容性在实施阶段核验，未声称已有可发布组件；Wine 组件若缺少 OpenGL 构建能力也纳入修复范围。涉及组件与启动的风险路径、验证、回滚和发布授权边界已列明。

限制：缺少 Harness / OpenSpec 工具和基线规格，只做手工直接审查；未运行本变更测试／构建，也未做硬件验证。本结论不是自动门禁通过，不代替用户对规划的确认。
