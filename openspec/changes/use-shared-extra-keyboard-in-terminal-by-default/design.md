# 设计（待确认）

## 当前实现证据
`TermuxTerminalExtraKeys.sharedPages()`在`applied=false`返回null；`getExtraKeysInfo()`和`sharedRowCount()`回退旧properties。`TermuxActivity`按标记选择旧/新可见性、切换开关与页码恢复；`TermuxUiTerminalActivity`按标记重载旧键盘。公共配置类持久化并监听`applied`；单元及设备测试覆盖了旧确认边界。

## 单一配置来源
移除`ExtraKeyboardPreferences.applied`字段、保存/回滚键列表中的标记、配置指纹及监听键。磁盘上遗留同名键不再读取，无需清理。Terminal适配器始终获取公共活动方案的分页，删除null表示旧模式的分支；空/非法布局按公共解析器既有规则安全处理。构造和刷新流程不再将properties布局作为显示来源，Terminal专用颜色、字号和工具栏尺寸设置保持原用途。

## 交互
Terminal启动直接恢复公共方案下的terminal页码，附加键盘可见性和工具栏切换均使用公共开关。其余宿主继续使用同一配置；页码仍按editor/global_agent/ide_agent/terminal隔离。Terminal始终忽略SAVE/UNDO/REDO/COPY/CUT/SELECT_ALL等编辑器专属动作，避免动作名进入shell；保留终端控制字符、宏、上滑、PASTE/KEYBOARD/DRAWER/SCROLL动作。保留末尾文本输入页、草稿及生命周期清理。取消设置不改变当前公共配置，也不切换配置来源。

## 非目标
不删除用户旧文件；不清理既有IDE迁移流程；不新增或移除手动导入草稿功能；不改变真实命令执行、模型连接或已完成的会话性能优化。

## 验证与风险
新增“无applied、applied=false、旧配置与公共配置冲突时均直接用公共配置”的单测；验证Terminal开关写入公共配置、页码恢复、文本草稿保留、编辑器专属动作不输入shell。同步移除旧测试对applied的断言，保留取消/失败回滚测试。运行受影响模块聚焦单测、主/测试APK构建及diff检查，按原始APK文件名交付。用户安装后用隔离配置在模拟器验证无需确认立即共享、跨宿主刷新、分页/文本页、重建及IME回归；此前6项设备结果仅证明旧候选包。

行为变化是旧Terminal用户首次打开即采用公共布局和开关，用户已明确要求不考虑该历史兼容性。风险是漏删某处条件造成来源混用；源码搜索和旧新配置冲突测试共同检查。回退代码即可恢复先前逻辑，不删除或改写旧配置数据。主APK仍由用户手动安装，测试包更新沿用既有授权；不自动提交、推送或归档。
