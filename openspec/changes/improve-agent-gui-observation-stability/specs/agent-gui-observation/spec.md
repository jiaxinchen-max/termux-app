# GUI 观察契约

## ADDED Requirements

### Requirement: 只发送一次并有界观察
系统 MUST 对每次已接受的输入只运行一次事件序列，并在其后异步观察画面，明确区分输入序列完成和呈现像素变化。系统 MUST NOT 以像素变化证明应用确认。

#### Scenario: 延迟文字呈现
- WHEN 输入序列完成后画面暂未变化
- THEN 工具继续有界只读采样，不再次发送文字；超限返回未观察到变化并指引重新截图。

#### Scenario: 取消或截图失败
- WHEN 动作已发送而观察失败或被取消
- THEN 保留原动作状态，报告观察失败，禁止自动重放。

### Requirement: 图片尺度与安全拒绝
系统 MUST 沿用上一张图的有效尺度，并以每张最终图片尺寸解释坐标。系统 MUST 保留当前工程、前台、帧单次消费和人工输入中断限制；错误提供原因和恢复建议。

#### Scenario: 1000 边长连续输入
- WHEN 主动截图使用 max_edge=1000 且布局和压缩限制不变
- THEN 动作回图与默认重新截图继续使用同一边长。

### Requirement: Linux 日志分流
系统 MUST 对 Linux runtime 日志读取所属任务和控制台，而不依赖 Android 工程模型；Android 保留应用归属验证。

#### Scenario: Qt 崩溃后读取日志
- WHEN Linux 任务已结束，调用 ide_logs source=runtime
- THEN 返回该工程的任务诊断和退出状态，不抛出 Android StaleModelException。
