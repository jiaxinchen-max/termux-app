# 实施验证记录

## 行为与直接审查

OpenGL 组件维护已统一复用 RuntimeEditingStop.game，先取消关联启动任务并强制停止进程树，再由现有事务卸载、安装。删除按历史 PID 或任务状态拒绝重装的特例，不新增进程探测接口、数据兼容或迁移。检查网络重装、离线恢复共用维护入口，真实强停失败会在删除前上抛，终结任务和无 PID 的残留会话仍按规格路径清理。

## 实际验证

- ComponentMutationStopTest：11 个通过，覆盖 Zink、Vortek、VirGL、WineD3D、排队/运行取消、终结记录、无 PID 和强停失败重试。
- RuntimeEditingStopTest：11 个通过。
- ComponentReinstallTransactionTest：9 个通过。
- ComponentInstallerTest：16 个通过，包括强停失败不发布以及再次重试成功。
- OfflineBundleRunnerTest：25 个通过。
- RuntimeProcessKillerTest：7 个通过，包括真实 Linux 顽固进程树强停及无关会话保留。
- 共 79 个测试，0 失败、0 错误、0 跳过。
- 本地 Gradle :app:assembleDebug 通过；ARM64、原签名、无 android:testOnly、ZIP 完整性、zipalign、组件索引与源码一致均通过；最终 DEX 不含旧的 component_in_use_stop_session: 拒绝字符串。

APK 大小 59,801,746 字节，SHA-256 为 `8f441d04adfa9fa40d8760c2134a7d9091f4b0f16c4bfaa5255a705c441e208b`。已对上传链接执行匿名完整 GET：HTTP 200，MIME 为 application/vnd.android.package-archive，59,801,746 字节与 SHA-256 完全匹配。实现提交 `3ad99df902e4292501fdb5de51f419de55bf46c0` 已推送至 `master-x11-submodule-tmp` 并通过 ls-remote 核对，未推送原生子模块。

## 验证限制

新 APK 由用户手动安装，尚未在更新后的手机执行恢复操作。旧 APK 的设备状态修正不能作为本次代码的真机验证。仓库缺少 Harness 引导文件、严格验证脚本和 OpenSpec CLI，因此未执行严格门禁；本次代码审查为直接自审，无独立审查代理。产品文档 docs/product/runtime-components.md 待最终验收后新增并完成一致性维护，当前为 Pending，不归档。
