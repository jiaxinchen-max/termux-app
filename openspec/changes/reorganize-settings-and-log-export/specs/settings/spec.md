# 设置能力变更

## ADDED Requirements

### Requirement: 设置按能力分组
系统 SHALL 提供输入输出、日志和高级分类；高级菜单 SHALL 按运行模式、标签页、主题、屏幕方向排列。

#### Scenario: 访问输入设置
- **WHEN** 用户打开输入输出
- **THEN** 可访问键盘和 XServer；返回遵循父级，横屏高亮输入输出分类。

#### Scenario: 配置标签
- **WHEN** 用户打开高级中的标签页
- **THEN** 可配置 Wine、桌面、IDE、文件标签。

### Requirement: 日志等级单选
系统 SHALL 默认使用 Debug（所有日志），提供 Debug、Info、Warn、Error 单选实色弹窗，点选立即保存；导出 SHALL 过滤低于阈值的日志且保留状态元数据。

#### Scenario: 选择 Error
- **WHEN** 用户选中 Error
- **THEN** 关闭弹窗并持久化选项，低等级日志不进入导出。

### Requirement: 导出等待期间锁定操作
系统 SHALL 在选择保存位置后执行后台采集/保存，显示转圈并阻止应用内操作与返回。

#### Scenario: 用户取消保存位置选择
- **WHEN** 用户取消系统选择器
- **THEN** 不采集日志、不创建临时 ZIP，恢复空闲。

#### Scenario: 旋转及终止
- **WHEN** 导出期间旋转或任务结束
- **THEN** 旋转不重复导出，成功/失败均清理临时文件并恢复操作。
