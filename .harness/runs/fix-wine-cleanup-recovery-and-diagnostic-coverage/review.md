# 实施自审

已直接审查本变更的清理边界、目录 owner 权限、句柄身份、符号链接及 dangling link、pending 生命周期、容器记录/配置/翻译器、准备 receipt 与绑定快照、恢复操作入口和诊断预算。没有新增历史迁移或旧格式兜底。真实失败保留 pending，bindings 最后删除，保存准备是容器记录发布入口。

Java NOFOLLOW 权限写入无法处理 mode000，已改为 Android O_PATH 句柄 + fstat 身份核验 + proc/self/fd chmod；不设置 group/other 新权限。宿主测试使用真实 Linux 系统调用适配，Android Java 调用参数/身份变化/errno/句柄释放另有 Robolectric 测试，设备 SELinux 仍待验证。

导出保持只读不跟链；按注册来源轮询并分配字节份额，先采失败任务并关联事件和日志。256 条和 64MiB 总限仍有效，单日志不超过 2MiB。空依赖为最多512条关系摘要。

173 项测试通过，0 失败/错误/跳过；APK 编译、签名、对齐、testOnly 校验和上传回读通过。旧工作区20个普通文件内容未变，共享 orchestrator 仅增加本变更准入判断，controller reset 保留；既有子模块脏状态未改。没有独立 reviewer、没有 Harness 严格验证，不将自审写成独立审查。

## 推送前复核

用户本轮已明确授权提交并推送到 master-x11-submodule-tmp。远端与基线 a03a914295a9e3c5907e3dff9b8145edd122e258 一致，33 个实施/测试/规则文件 SHA256 与验证证据一致。只暂存本变更：共享 orchestrator 仅包含容器准入判断，已有 controller reset 保持未暂存，其他旧改动和子模块状态保留。不包含 APK、构建中间文件或诊断 ZIP。产品文档与归档继续等待验收。
