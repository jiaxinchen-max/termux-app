# 修复 Linux 运行生命周期与统一设计器布局

用户在装机验证后明确要求修复两项 P2 问题，并让 GTK/Qt 设计器布局尽量与 Android Designer 一致、减少大按钮。本次需求及实施范围由该指令确认。

范围：任务活跃状态变化时更新工作区 Stop；Linux 运行页在 X11 连接覆盖 Intent 后旋转仍保留运行身份并附着原任务；设计器采用紧凑 Code/Split/Preview、图标工具栏、可折叠层级树及响应式分栏，保留现有草稿、属性、拖放、历史、应用/取消行为。

不改共享 X11 协议、项目文件格式、进程所有权、签名或权限。启动时单次 ANR 原因未定，不能声称本次覆盖修复。无 HTTP 契约变化，api_docs 为 N/A；product_docs 为 Required，目标 docs/product/android-development.md，最终用户验收前保持 Pending。Git 操作、设备安装及归档不包含在本轮修复授权中。
