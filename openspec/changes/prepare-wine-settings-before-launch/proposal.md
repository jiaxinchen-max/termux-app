# Wine 配置保存时完成运行准备

## Why

8055 的 Native 桌面启动在已有 Wine prefix 时仍创建准备任务，随后导入主题注册表。PRoot 校验已有容器后仍会在启动脚本中逐项应用部分 Wine 配置。把可提前完成的工作放进「保存并准备」，缩短再次启动时从点击到首帧的等待。

## What Changes

- 「保存并准备」完成所选运行组件就绪检查、所需初始化，以及可持久化的 Wine 注册表、D/E 盘、DirectX DLL 和输入桥接文件准备。准备完成并核验后才允许启动。保存时使用实际选定的 Wine 与翻译器。
- 已准备且状态匹配的游戏直接启动。每次启动仍需冻结当前启动参数，按需创建当前会话的盘符映射、进程和 X11/音频连接。
- glibc 继续共用现有 prefix 和 C 盘。两个已保存游戏使用不同的 prefix 设置时，切换仅应用实际不同的已准备项目。连续启动同一配置，或在相同设置的游戏间切换，复用已应用状态。
- 新建 Native 默认桌面保留现有的首次自动准备入口。一旦准备完成，按已准备环境启动。普通已保存游戏发现组件或准备结果失效时，走现有「编辑并重新准备」入口。

## Capabilities

### New Capabilities

- `wine-launch-preparation` 约束 Wine 保存准备与启动的边界。当前 OpenSpec baseline 为空，需求与现有 `game-editor-actions` 准入和 Native 默认桌面约定协同。

### Modified Capabilities

## Impact

范围覆盖 Native glibc、PRoot Wine 与 PRoot Hangover 的游戏和桌面。涉及 Android 保存路径、准备服务、启动预检和 shell。组件发布、X11 实现、应用配置表单布局及 HTTP 契约沿用当前范围。按当前数据契约实现，旧版缺少准备凭据的配置通过正常保存重新准备，无历史数据迁移。

共享 prefix 的设置覆盖、写入失败和清理竞态是主要风险。以 prefix 级互斥、配置身份核验和失败后重试约束写入。回滚使用变更前 APK 和启动路径，保留现有 prefix、C 盘与应用配置。产品文档在验收后更新 `docs/product/wine-runtime.md`。
