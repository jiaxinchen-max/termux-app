# Wine 组件菜单与无桌面会话结束体验优化

## 背景与现状

用户要求：将 DXVK 与 DXVK GPL Async 分为两个菜单入口；不启动桌面时游戏结束后自动关闭运行 Activity；图形驱动中的 Mesa 27dev 改成对应 Turnip 名称。

基线为 `e9926a9ccf2a605d3108dd282e60e56e99a6005d`，已核对远端 `master-x11-submodule-tmp` 一致。保持当前 detached checkout，保留其他未跟踪工作。

源码确认 `GameRuntimeOptionsView.renderDxFamily()` 仅一个 DXVK 入口，`RuntimeComponentVersions` 共用 DXVK 类型筛选。`GameSessionActivity.render()` 已在任务终态返回游戏库，因此第二项需要检查游戏进程结束到任务终态的完整链路，不能仅追加一次 finish，也不能先断言是 Activity 问题。Wine 桥接当前等待整个 Job 的活动进程归零。

`NativeTurnipVersions.MESA_27` 和内置组件索引指向 `native-turnip-mesa-27.0.0-20261129-r1`，它是独立的 Mesa 27.0.0-devel Turnip 构建。`native-turnip-v6.5` 则由版本映射注明为 Mesa 24.1-devel；用户最新修正为旧版保持不变，Mesa 27dev 在原 v6.5 基础上递增展示为 Turnip v6.6；该命名为展示别名，不改变底层 Mesa 版本。旧版名称及展示优先级保持基线行为。

## 拟议行为

1. DirectX 菜单并列显示 `DXVK`、`DXVK GPL Async`，各自进入对应版本列表；保留 VKD3D/WineD3D 入口及现有兼容限制。两个分支共用原组件安装机制和单一游戏 DirectX 选择值，保留多级菜单交互。
2. 冻结启动配置为无桌面、非纯桌面任务时，当前游戏及其实际游戏子进程正常退出或崩溃后，完成任务归属的清理并自动关闭该游戏运行 Activity。清除造成无效等待的残留辅助进程，但不得误杀其他任务。正常运行时短暂断连、切后台、Activity 重建或启动器移交给游戏子进程均不得当成退出。
3. 将 Mesa 27dev 在图形版本列表、选中摘要及内置索引中的展示统一为 `Turnip v6.6`，旧版名称保持不变。组件 ID、归档文件名、下载 URL、摘要和已有配置值不变。

## 范围与文档分类

涉及游戏运行参数、公共组件版本选择策略及页面、游戏任务结束链路，以及必要的桥接/脚本和对应测试。GLIBC 与 PRoot 按现有支持矩阵分别验证，不扩大 Hangover 的 DLL/架构兼容范围。

`api_docs: N/A`：无 HTTP 接口契约变化。

`product_docs: Required`：最终用户验收后更新或建立 `docs/product/wine-runtime.md`，并校对现有 `docs/domain/local-game-runtime.md` 中的职责和生命周期约束。当前仅规划，不将待实现行为写成既有产品事实。

用户已批准本方案及实施范围，并最新修正为旧版保持不变、Mesa 27dev 展示为 Turnip v6.6。用户随后明确授权使用前述凭据提交并推送至 master-x11-submodule-tmp；设备安装仍由用户手动执行，组件发布及归档未授权。

## 验证与限制

菜单家族筛选/选中态/旧配置回归、无桌面正常退出及崩溃/启动器派生/辅助进程/后台恢复回归、Turnip 展示与资源标识一致性、聚焦单测及 APK 编译；UI 行为需用户手动安装后在设备验证。仓库缺少 Harness 引导文件、严格门禁脚本、OpenSpec CLI 和基线 specs，相关检查记录为不可执行，不声明通过。
