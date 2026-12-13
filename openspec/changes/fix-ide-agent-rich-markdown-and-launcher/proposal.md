# Agent 工具代码、表格与启动名称

## Markdown

手机实际历史中的 C 代码来自 read 工具结果，原先与后续模型文字直接串接，既无代码围栏，也无可靠的 UI 分段。现在使用当前工具事件和 pi 0.73.1 SDK 日志中精确的 toolResult 文本包装代码块；不按角色字符串猜测边界，原始会话和 SDK 上下文不改写。后台有界读取日志，围栏长于正文中已有反引号，后续模型表格不会被吞入代码。

复用 Markwon 4.6.2 官方 ext-tables、syntax-highlight 和 Prism4j 2.0.0，生成有限的常用语法。代码明确使用等宽字体和不透明主题背景；有语言标记时高亮，没有标记时按普通代码保留。表格支持 GFM 表头、对齐和主题边框。

## 启动入口

TerminalLauncher、UiLauncher 和应用名称统一引用 application_name，中文与英文均为 Termux；保留两套原图标与原切换逻辑，移除无用的 Terminal/Desktop 名称资源。

## 测试恢复

一次手机 UI 用例在 ActivityScenario.startActivitySync 超时，原先仅在测试线程内 finally 恢复配置，导致原连接丢失。移除该用例写入用户模型设置的行为，改用注入配置；增加位于 JUnit 超时线程外的恢复规则及持久密文备份。测试清理不删除用户 Keystore。此修复无法找回已经丢失且没有磁盘备份的旧连接配置。
