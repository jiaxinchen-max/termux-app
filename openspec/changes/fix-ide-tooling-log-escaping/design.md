# 设计：在同步日志接收边界提取文本

## 证据与现状

已用锁定发布的 tooling JAR 发送实际通知，交给生产 `IdeToolingRpc` 和 Android API 34 的 JSON 实现解析，复现 `String.valueOf(params)` 写入转义路径。诊断证据位于工作区 `artifacts/ide-log-path-escaping/`。`logOutput` 参数是单元素字符串数组，`logMessage` 是包含 `level`、`tag`、`message` 的对象。

## 接收与持久化

在 `IdeToolingLog.notification(method, params)` 中仅识别两种通知。若参数为数组，要求长度恰为一并取出首项。`logOutput` 要求字符串；`logMessage` 要求对象且 `message` 为字符串。可选字符串级别、标签输出为 `D/Gradle: 正文`；仅有一项时输出 `D: 正文` 或 `Gradle: 正文`，无可用元数据时仅输出正文。未知方法、空值、类型错误均忽略。

不再次解码正文，不替换字符。正文原有末尾 LF 或 CR 保留；没有时增加 LF；显式空正文产生一行。UTF-8 编码后一次调用已有同步 `write`，与 stderr 共用的并发和轮转边界不变。服务回调委托该方法，发生 IO 异常仍销毁子进程。

## 模块边界

Activity、任务状态、日志显示与导出均读取相同持久日志，无需修改。Service 只改变 RPC 日志回调；shell、X11、输入、存储位置、下载组件和工具链版本均无变更。原始 stderr 字节写入路径保持原样，历史日志不迁移。无已登记保护路径变更；权威保护规则缺失，限制修改为上述 Java 与测试文件。

## 验证与回滚

回归测试覆盖 Unix/Windows 路径、真实和字面换行、引号、中文、合法反斜杠、换行边界、结构化元数据、错误参数，以及真实 RPC 帧解析到输出文件。继续执行轮转、RPC 及导出测试。使用 Android JSON 和锁定发布组件重复原诊断链路，直接比对修复后文件字节。尝试 strict 命令并记录缺失，不以本地测试代替完整 Harness 或设备验证。回滚局限于本变更 Java 修改，无配置或组件回滚。
