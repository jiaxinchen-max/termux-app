# 设计

删除工具枚举和面板枚举的 BUILD_ACTIONS 身份，Build 加载已有同步模型和 IdeGradleBuildPlan。恢复旧面板字符串时映射至 BUILD；侧栏固定项读取时映射并去重后持久化，保留其他用户选择。

复用现有 IdeBuildActionsPanel 承载八种操作，布局改为原 Build 的紧凑行：左侧 13sp 文字、两行截断、12dp 水平起始留白，右侧 48dp 执行图标。保留项目/模块分区和模块选择，不显示说明段落和内部任务路径。缺少任务的操作保持禁用，原因通过行的提示提供。按钮 ID 与实际 Plan 回调保持原有契约。

原 chooseGradleTarget 仅服务 Gradle 任务和变体工具，移除 APK 目标分支及跳转 Build Actions 的按钮。Build 使用与原 Build Actions 相同的保存、互斥、同步模型时间戳和 Service 执行路径。后台 Gradle、APK 快照与导出逻辑不改动。

回滚可还原本次宿主 UI 与文案；已迁移的 BUILD 固定项仍在旧版本可用。通过面板八操作、切换模块/禁用状态、旧固定项去重迁移的聚焦测试及宿主编译验证。不安装覆盖用户自行维护的宿主 APK。
