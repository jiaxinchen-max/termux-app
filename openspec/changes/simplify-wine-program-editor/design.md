# Wine 编辑页去重与开关位置设计

## 实现依据

当前竖屏布局 activity_game_detail.xml 的 game_detail_executable 和 game_detail_root_uri 下方依次为三项 TextView 摘要、game_detail_virtual_desktop、错误提示与保存/移除按钮；横屏布局对应结构位于右侧编辑面板。顶部小字当前仅显示主程序和根目录，不宣称其已包含所有启动参数。

GameDetailActivity.renderGame 调用 renderLaunchSummary；该方法仅更新三项摘要。saveDetails 已从 runtimeOptionsView 的草稿 Game 取名称、目录、参数，保存不依赖这些 TextView。桌面开关已接入既有草稿保存、后台与旋转恢复，说明通过 TooltipCompat 展示。

## 拟议结构

竖屏：封面、标题及后端 → 运行参数/存储恢复 → 启动程序 → 高级启动设置卡片。
横屏：左侧保留程序封面及快捷操作；右侧高级启动设置卡片。
卡片内容：主程序小字 → 目录小字 → Wine 虚拟桌面开关 → 按需错误提示 → 保存并准备 → 从程序库移除。

删除 game_detail_name、game_detail_working_directory、game_detail_arguments 及仅用于呈现这三项的 renderLaunchSummary 调用与方法；仅删除确认无其他用途的 import。不得删除仍用于路径校验或其他行为的方法。布局移除后由 ViewBinding 自动更新绑定类，不手改生成代码。

保留主程序和目录现有展示形式、标题名称和运行参数编辑入口；移除重复摘要即可，不新增常驻提示。开关保留 Wine 虚拟桌面标签，开启与关闭行为均沿用现有实现，tooltip 文案不变，专用原生桌面入口仍隐藏无效开关。

## 草稿与兼容性

不得用视图文本重建 Game，不向配置写空名称、目录或参数；继续使用 runtimeOptionsView.getGameForSave 与原回退 Game。保存/放弃、独立/嵌入运行参数、异步加载和重建保持既有语义。PRoot/glibc 仅同步布局，不变更配置格式、组件路径、驱动或 Wine 启动命令。

## 验证与风险

聚焦回归修改原先要求三项 TextView 存在的测试，验证两种后端与两种布局不再包含这些控件，主程序、目录和开关仍在；保留运行参数草稿不被编辑页保存覆盖、桌面开关草稿与重建回归。运行相关聚焦测试并编译 APK，沿用原文件名与签名、不加 testOnly；不能将已有测试通过当成本变更通过。

如需设备安装验证，仍按独立部署授权执行；设计预览只验证浏览器布局与交互，不代替 Android UI 实测。主要风险为 ViewBinding 编译残留及误删草稿保存逻辑。回滚本次布局、Activity 和测试改动即可，不迁移或删除用户数据。

仓库缺少 Harness 引导文件、严格脚本、保护路径清单、基线 specs 与 OpenSpec CLI，不能声称严格门禁通过；不改签名、权限、启动脚本、CI 或下载逻辑。如发现具体保护策略，实施前补齐影响及审批。当前 HEAD 与远端工作分支均为 73eda18415c3576a03b50bb838bccf82588fa5b2，保留现有 checkout 与全部无关改动。
