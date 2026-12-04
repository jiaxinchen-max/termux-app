# IDE 构建入口

## MODIFIED Requirements

### Requirement: 构建操作使用唯一 Build 入口
工具栏、更多菜单和固定项选择应仅提供 Build，不再提供独立 Build Actions。

#### Scenario: 升级已有布局
- 当固定项或恢复面板使用旧 BUILD_ACTIONS 身份
- 则映射为 BUILD，两个身份同时存在时只保留一个 Build，并保留其他固定项

### Requirement: Build 使用紧凑操作行
Build 应以左侧文字、右侧执行图标的原有格式，提供 Project 和当前 Module 的 Clean、Make、Build、Rebuild，不显示原 Gradle 目标列表和大段说明。

#### Scenario: 切换并执行模块操作
- 当用户选择另一模块后点击执行图标
- 则使用该模块的现有构建计划，缺少所需任务时禁用操作
- 并且先保存编辑文档，继续使用现有同步模型、互斥、取消和日志机制
