# 抽取公共附加键盘配置（待确认）

## 背景与目标
附加键盘已用于编辑器和全局/IDE Agent，但开关、方案、布局及分页状态仍由 `IdeEditorSettings`、`termux_ide_editor` 管理，入口仅在IDE；主Terminal另读 `termux.properties`。将附加键盘提升为独立能力，关闭IDE后仍能设置，消费方不再依赖编辑器偏好。

## 规划范围
- 提供公共附加键盘配置、方案与设置对话框，增加全局设置入口；IDE原入口作为同一设置的快捷入口，文案使用“附加键盘”。
- 迁移既有IDE附加键盘开关、布局、自定义/当前方案及编辑器/Agent页码，保留其他编辑器设置；全局Agent与IDE Agent共用公共方案。
- 主Terminal接入公共配置读取边界。升级和迁移本身保持Terminal现有 `termux.properties` 布局和显示行为；用户首次在公共设置明确确认应用后，三端使用公共开关/方案。原properties文件保留，继续提供“读取终端原配置”草稿导入。
- 布局/方案共享，输入动作按宿主适配，页码按编辑器、全局Agent、IDE Agent和Terminal分别保存。迁移时既有Agent页码为两个Agent上下文提供初始值。

## 非目标
编辑器字号、缩进、补全、softKeyboard和visiblePasswordInput仍由IDE管理；不改变成功发送收起IME的行为，不执行终端命令，不清理用户数据，不改变Agent连接与模型参数。

## 兼容性与影响
旧规范 `improve-ide-debug-dock-and-editor-keys` 要求编辑器与Terminal分别保存，本变更明确将其调整为“升级保持旧配置，明确确认公共配置后共享”；须作为本次规划确认的一部分，不能静默改变原规范。新公共设置不得被旧编辑器对话框的整表保存覆盖。

## 文档与接口
无HTTP契约变化，api_docs=N/A。product_docs=Required：验收后更新 `docs/product/android-development.md`，新增能力级 `docs/product/extra-keyboard.md`；本阶段仅规划，不将未验收行为写成当前能力。

## 当前限制
仓库缺少Harness bootstrap/strict脚本、OpenSpec CLI及baseline specs目录，按已有结构手工生成规划并记录缺项，不能声称官方CLI校验通过。保留aa4b047b固定基线与上一变更未提交修改；实施前重新只读核对远端，不擅自换分支或覆盖工作树。
