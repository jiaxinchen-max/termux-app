## ADDED Requirements

### Requirement: 同步日志存储原始通知文本

宿主 MUST 从已解析的同步日志通知提取文本，以 UTF-8 写入任务日志，不能将参数 JSON 再次序列化。

#### Scenario: 输出路径与特殊字符

- **WHEN** 收到 `client/logOutput` 的单元素字符串数组或直接字符串
- **THEN** 文件保留原始路径、中文、引号、制表符、真实换行和原本的反斜杠序列，不产生 JSON 数组外壳或额外转义

#### Scenario: 结构化消息

- **WHEN** 收到 `client/logMessage` 的对象或单元素对象数组，且 `message` 为字符串
- **THEN** 存储原始正文，可用字符串 `level` 和 `tag` 保留为可读前缀；不把整个对象写成 JSON

#### Scenario: 行尾

- **WHEN** 文本已有 LF、CRLF 或 CR 结尾
- **THEN** 不再添加换行；无行尾时补 LF，空字符串产生一个空行

#### Scenario: 非日志或无效参数

- **WHEN** 方法未知、数组长度不是一、正文缺失或类型错误
- **THEN** 忽略该通知，不记录 JSON 外壳或抛出解析错误中断同步

### Requirement: 保留日志生命周期边界

本修复 MUST 保留原始 stderr 字节、双文件各 2 MiB 的日志边界和写入错误处理，不回写历史任务日志。

#### Scenario: 新日志与历史任务

- **WHEN** 修复版本执行新的同步任务
- **THEN** 显示及导出使用修复后的持久化文本，历史任务文件内容不变

#### Scenario: 大日志与导出

- **WHEN** 日志触发轮转或导出快照
- **THEN** 沿用现有容量和快照约束，原有轮转、RPC、导出回归测试继续通过
