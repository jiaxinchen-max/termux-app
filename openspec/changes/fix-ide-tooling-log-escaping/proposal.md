# 修复 IDE 同步日志中的 JSON 转义

## 问题与目标

Gradle 同步接收 `client/logOutput` 和 `client/logMessage` 时，对 JSON 参数调用 `String.valueOf`，把参数再次序列化。Android JSON 会把正常路径显示成 `\/data\/data`，换行、引号等也带上转义和 JSON 外壳。实际文件路径正常，问题发生在日志写入前。

按用户“按照你发现的原因修复这个问题”的确认，在宿主接收处提取原始字符串再写日志。同步日志的显示、复制及导出应保留真实路径、换行、引号、中文和有意义的反斜杠。

## 范围与兼容性

处理单参数数组中的 `logOutput` 字符串及 `logMessage` 对象的 `message` 字段，兼容直接字符串/对象形式；结构化消息保留可读的级别和标签。错误形状忽略，不能再序列化回日志。没有末尾换行时补一个换行，已有 LF、CRLF 或 CR 不重复添加。

仅修改宿主 `IdeToolingLog`、`IdeBuildService` 回调和聚焦测试。不修改发布组件、RPC 协议、构建字节流或历史任务文件，不做全局反斜杠替换。修复后的日志由新同步产生。

## 风险与回滚

主要风险是误删合法转义、重复空行、丢失结构化信息或改变日志轮转。使用类型检查和原始字符串写入、保留现有 2 MiB 双文件轮转与 IO 错误处理，并以真实 RPC 帧到文件的回归测试验证。回滚本变更的 Java 修改即可恢复旧接收逻辑，无数据迁移。

## 文档与审批

无 HTTP 契约变化，`api_docs: N/A`。用户可见日志发生变化，`product_docs: Required`，目标 `docs/product/android-development.md`，验收前一致性保持 Pending。用户已确认上述已诊断修复；不包含本次 Git 提交、推送、部署或归档授权。

仓库缺少 Harness 权威规则及脚本、OpenSpec CLI 和 baseline specs，以文件记录规划、直接审查和实际测试，不声称完整 Harness 通过。
