# 运行记录

已根据用户确认的方案建立规划。首帧前保留启动进度，收到可信首帧并进入运行阶段后以程序名称显示运行状态。

本 checkout 缺少严格门禁，使用聚焦通知与启动事件测试和 Android 构建核对实现。

本地四个测试类共 17 项通过。覆盖等待首帧、按程序名称呈现运行状态、通知点击目标、名称缺失或记录损坏、终止状态和服务重启后的通知恢复。

`:app:assembleDebug` 通过。交付 ARM64 APK，签名与此前 ARM64 包一致，清单无 `testOnly`，6 个原生库与基线逐字节一致。APK SHA-256 为 `fa36fe768bf1de8c7d569b4ac2a12775af5a0b7a7f036a459b2b326d91d01ee4`。

APK 已上传并全量下载回读，摘要匹配。[ARM64 APK](https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/5dd76baef4864839849b8bca41351bdc.apk)

2026-12-30 在小米 11（M2102K1C，Android 14）核对已安装的 `base.apk` SHA-256 与交付包一致。从程序库启动《古剑奇谭二》并观测同一任务 `launch-92e16f5f-b708-4137-ad34-c4c5447f971a`。

- 等待首帧时通知类别为 `progress`，可见进度为 90%。
- 首帧确认后通知类别为 `status`，标题为「古剑奇谭二运行中」，通知无进度字段。任务内部里程碑仍为 95。
- 点击通知回到同一运行任务及活动画面。经 App 退出入口终止测试任务后状态为 `CANCELLED/COMPLETE`，对应运行通知消失。

服务重建由本地 Robolectric 测试覆盖。产品知识一致性仍待最终用户验收。[小米 11 通知截图](https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/9dfd2e345d1847d793db049fca8dc387.jpg)
