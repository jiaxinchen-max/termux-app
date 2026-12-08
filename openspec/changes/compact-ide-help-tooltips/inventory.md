# IDE 说明文案收敛清单

本清单基于当前未提交工作树；仅列实际渲染路径，未引用的旧字符串不重新放入页面。实施时逐项核对动态状态和中英文资源，不按字符串名字批量删除。

| 页面/入口 | 当前证据 | 拟保留的直接内容 | 说明归属 |
| --- | --- | --- | --- |
| 1. 欢迎页 | `IdeWelcomeView` 的 `ide_welcome_subtitle` 独立行 | IDE 品牌、动作、最近项目和空态 | 品牌或欢迎标题 tooltip |
| 2. Android 新建向导 | `IdeTemplateWizard` 的 `ide_template_profile` 固定说明 | 模板/参数名称、选值与验证错误 | 模板选择标签；参数说明逐项附字段标签 |
| 3. Linux 新建向导 | `IdeLinuxProjectWizard.render()` 的 profile/dependencies 段落 | 当前语言/界面类型短标签、名称输入 | 类型标签 tooltip，随选择更新 |
| 4. Linux Build | `IdeLinuxBuildPanel` 单独 profile summary | 构建目标、动作名称和选择 | 目标标签 tooltip；不改目标持久化 |
| 5. 当前文件搜索 | `IdeEditorSearch` 的 regexHint/groupHint 行 | 查询、替换、选项和匹配/错误状态 | 正则/捕获组开关标签 tooltip |
| 6. 工程搜索 | `IdeProjectSearchPanel` 的 regexHint 与状态解释拼接 | 查询、替换预览、匹配/跳过数量、真实错误 | 正则/捕获组选项 tooltip |
| 7. 模型索引 | `IdeIndexPanel` 的 summary 混合数量与范围解释 | 模块/问题数量、列表与错误 | 查询/索引标题 tooltip；移除说明尾句 |
| 8. 编辑器设置 | `IdeEditorSettingsDialog` 的11处 summary label | 选项名称、当前值、确认/取消/重置 | 各自开关或字段标签 tooltip；不挂到可编辑文本长按上 |
| 9. Gradle/XML 格式设置 | `IdeActivity.showGradlePreferences()` 的 scanHelp；XML options content | 设置名称与当前值 | Scan 开关及格式相关标签 tooltip |
| 10. 克隆、重命名及代码生成弹窗 | `IdeActivity` 的 git_help、project_rename_summary、8类生成说明 | 输入字段、实际预览、目标路径、操作后果与校验错误 | 相应标题/标签/既有预览控件 tooltip；必要确认信息直接显示 |
| 11. 运行/调试/终端空态 | `IdeActivity` 的 programEmpty、`IdeDebugPanel` 的 debug_empty；检查终端空态 | 简短无会话状态，真实运行/退出/调试状态 | 顶部 Run/Debug 与相关面板标题 tooltip |
| 12. 应用运行日志 | `IdeRunLogPanel` 的帮助 overlay 与 run_logs_scope | 过滤、日志正文、会话/断开/丢弃计数 | 注入选项/面板标题 tooltip；提示不替换输出区 |
| 13. Android/Linux 设计器 | `IdeLayoutDesigner` 的元数据/预览警告；`IdeLinuxUiDesigner` 默认 approximate/drop | 当前选择、主题/资源状态、真实解析/兼容失败及用户设计内容 | 静态预览范围/操作指引放预览或工具栏 tooltip；不吞掉实时错误，不覆盖拖拽长按 |

工具链安装页继续显示必要进度、输出、失败和确认信息，不额外插入引导段落。扫描到的 unused `ide_designer_scope` 等仅核对引用，不能为迁移 tooltip 新建无用入口。关于页的许可证文本保留。
