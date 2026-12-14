# 设计（待确认）

## 当前证据
- `IdeEditorSettings` 同时加载/保存普通编辑设置与extraKeys、extraKeysLayout、extraKeySchemes。
- `IdeEditorKeysDialog` 保存到上述IDE偏好；`IdeEditorKeysBar` 在确认回调重载，`IdeAgentKeysBar` 监听IDE偏好。
- 编辑器keyboardPage/keyboardPageScheme和Agent的agentKeyboardPage/agentKeyboardPageScheme位于同一IDE偏好文件。
- 主Terminal由 `TermuxTerminalExtraKeys` 读取properties，`TerminalToolbarViewPager` 还包含独立文本输入页；不能将多页键盘替换为单页而丢失原工具栏交互。
- `LocalGamesActivity.renderSettingsRoot` 可承载全局设置入口。`SettingsPage` 使用ordinal持久化，新增枚举必须追加。

## 公共边界
在termux-ui增加 `com.termux.ui.keyboard`，以 `ExtraKeyboardPreferences` 和独立 `termux_extra_keyboard` 偏好文件保存公共开关、方案、布局、schemaVersion及显式应用标记。将通用方案模型、布局解析、分页展示与设置对话框去除IDE配置依赖；编辑器动作执行仍保留编辑器适配层，Terminal使用终端适配层，Agent保留输入框与会话导航适配层。不为改名而移动无关类。

公共布局解析只负责矩阵/分页、尺寸及通用结构校验；不同宿主的动作能力由适配层校验和处理。必须保留既有宏、上滑附加键、修饰键与Terminal特有动作，不将未知动作名称插入正文，不因从IDE抽取而执行shell宏。公共设置仅确认有效草稿时保存，取消和预览不改变输入目标。

## 迁移与并发
只迁移extraKeys、extraKeysLayout、extraKeySchemes及相关分页；不移动softKeyboard等编辑器行为。首次加载采用旧文件只读快照，已存在的新配置优先；一次同步commit写入目标值和版本，成功后才认为迁移完成。失败不写完成标记、不删旧值，可重试。旧文件暂留以支持回退；所有新读写端切换到公共接口，`IdeEditorSettings.save()`彻底移除附加键盘写入，避免旧编辑器快照覆盖公共设置。

迁移是存储整理，不等于用户确认新Terminal布局。独立显式应用标记仅在公共设置“确认”时写入；未确认前Terminal保持properties和原可见性规则。确认后Terminal按公共方案展示，终端样式及原输入页保留，properties文件不改写。用户可在公共设置将终端原配置读为草稿，确认后再应用。损坏新字段分别回退，不覆盖仍有效的其他字段；损坏原配置使用已有安全默认。

分页以宿主+方案ID保存：editor、global_agent、ide_agent、terminal分别维护。原编辑器页码迁移至editor；原共享Agent页码分别初始化两个Agent宿主。切换方案页数不足时夹取合法页；不把瞬时Ctrl/Shift按下状态持久化。

## UI和生命周期
在全局Settings根级增加“附加键盘”入口，即使IDE关闭也可进入；原IDE键盘入口打开同一公共对话框，显示全局影响范围，说明放tooltip。确认后活动键盘通过公共preferences listener刷新，恢复前台时核对配置；关闭时注销listener、停止长按与重复回调，重载不向旧目标发送事件。维持IME避让、输入焦点和Agent发送后收起键盘行为。遵守旧Android宿主最低版本要求，公共入口不得因IDE API26限制不可达。

## 验证、风险与回退
聚焦测试覆盖幂等/失败重试/新配置优先/部分损坏迁移、普通编辑设置保存不回写键盘、跨宿主刷新/页码隔离、Terminal升级前后及明确确认边界、JSON多页适配和文本输入页保留。运行受影响模块单测与主/测试APK编译。模拟器验证IDE关闭后设置、Terminal输入、全局/IDE Agent及编辑器输入、旋转与键盘收起；使用独立fixture保留真实配置。

风险是主Terminal行为兼容与读写并存，必须逐条证明“迁移不覆盖终端，明确确认才应用”。已有聊天性能改动保持，不混入本需求。回退恢复代码并继续读取保留的旧偏好和properties；新公共文件保留以便诊断，不自动卸载或清数据。新主APK仍由用户手动安装，测试包更新沿用已授权范围。严格门禁不可用必须记录，不伪装通过。
