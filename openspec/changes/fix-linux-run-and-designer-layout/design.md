# 设计

## 运行缺陷

设备证据位于 artifacts/ide-emulator-verification-20261206/report.md。IdeActivity.refreshTask 更新 nativeBuildActive 但未刷新动作视图，导致返回后 Stop 保留禁用值。只在活跃状态改变时刷新现有工作区动作，覆盖开始、结束与取消，不增加每秒重建工具栏。

X11 接收连接时会通过宿主 setIntent 替换 Activity Intent。运行页使用独立 savedInstanceState 保存并恢复 project/target/request；有效的新运行请求需独立暂存后再触发重建，并在保存状态时写入新身份，避免旧 saved state 覆盖新请求。非业务 Intent 不应被解释为新的 Run。既有持久化请求凭据继续防止重复派发，Activity 重建不重跑已结束任务。

## 设计器布局

沿用 Android Designer 的 42dp 顶栏、轻量 Code/Split/Preview 模式和 40dp 图标工具行、主题色及分隔线。去掉独立 Design/Code/Hierarchy 大按钮行；层级变为图标控制的可折叠树，移动与删除放更多菜单，窄屏隐藏撤销/重做图标后仍能从菜单访问。源码/预览分屏按宽度切为左右或上下；仅源码时隐藏预览工具及层级，状态行显示当前框架/选中对象，详细提示通过点击状态行查看。

模式切换与重建继续持有 Pending 草稿，不丢弃未完成 XML、属性输入或撤销记录；源码不合法时进入预览或分屏须拒绝并保留输入。保留控件面板与长按拖放，应用不直接写盘。

## 验证与回滚

增加真正触发任务轮询的 Stop 状态回归、运行页参数保存/恢复和新请求切换回归、设计器分屏/层级切换及窄屏菜单回归；复用模型、设计器和 Android Designer 测试。修改后进行直接代码审阅与范围 Lint。新版 APK 未安装时，不将旧包操作当作修复装机验收。

回滚仅还原本次 Activity 与设计器修改，保留用户项目和 .ui 文件。无权威保护清单，实际仅改 IDE 本地界面及测试；不修改共享 X11、签名、CI 或权限。缺少严格 Harness 脚本和 OpenSpec CLI，记录实际不可用结果。
