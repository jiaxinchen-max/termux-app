# 实现直接审查

审查方式：当前工作树源码、差异和聚焦回归直接自审；没有使用独立代理，也不冒称独立审核。

- `ComponentMenuCatalog` 与共用 Java 资源覆盖当前 85 项和 18 个叶子，Python 严格核对索引全集。`RuntimeComponentVersions`、`DxvkFamily` 与分类契约测试约束候选一致性。
- `OfflineBundleManifest.parse/select` 只接受 schema 2 和可信分类路径；未知/重复选择、旧 schema/平铺路径、Wine 关联项缺失均被阻断。
- `OfflineBundleArchive.inspect/stage` 保留归档元数据、安全、取消和资源边界。inspect 只保存清单；ZIP 跳过未选载荷；7z 顺序消费而只保存所选载荷。完整/子集生产读取器与原生 85 项逐项哈希均已通过。
- `OfflineBundleRunner.execute` 在安装前校验冻结集合及所有所选载荷，工具和空间只围绕该集合检查；原有安装循环继续逐项先卸载再安装、Wine 先于 prefix、首错停止。未选组件 sentinel、故障和强制重试行为有回归覆盖。
- `OfflineBundleStore.updateSelection` 与执行预留共用锁，活动/冻结任务禁止 UI 写入；Activity 与 Service 拷贝集合。页面采用原设置层级，无额外 Activity，半选、返回、重建及保存有 Robolectric 覆盖。修正页面销毁时取消排队保存的问题，改为有序完成写入。
- APK 本地构建，原文件名与签名，无 testOnly；逐项验证压缩前后未压缩内容相同，并验证分类资源和索引真实进入 APK。

没有未解决 MUST_FIX。设备只检测到旧版模拟器，按授权约束未自动安装新 APK，实装验证 Pending；strict gate 因基础文件与 CLI 缺失为 Unavailable。既有 Wine 精简修改和 7 个 dirty X11 子模块保持原样；未暂存、提交、推送或发布 GitHub。
