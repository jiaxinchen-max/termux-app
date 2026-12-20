# 游戏封面适配与运行截图裁剪

用户明确批准规划后完成实施。网格、列表、启动面板和编辑页统一完整等比显示；自动 EXE 图标与占位保留留白，手动封面不二次裁切。

运行侧滑菜单“操作 → 截取画面设为封面”复用 X11 Surface 截帧，避免 Android 菜单、键盘及虚拟控制器叠层；支持卡片／原图／自由裁剪、拖动、缩放、重置、取消与事务保存。编辑层隔离游戏输入，重建使用私有临时文件和归一化选择恢复，任务结束及取消清理；失败保留旧封面。记录原子更新避免覆盖游戏最新字段或复活已删除记录，游戏结束的最近游玩时间更新同样保留封面。

57 项聚焦测试全部通过，横竖屏真实 View 树渲染已检查。APK 编译成功，验证原文件名、原签名、无 testOnly、仅 arm64、ZIP 完整性、新功能类入包及 16 KiB／4 字节对齐；复用未修改的 native 输出并核对五个共享库和 Wine 归档均与前包一致。最终重新打包消除增量 ZIP 废弃区域，逐条目确认与已测试构建的内容完全一致。

最终包为 `termux-app_apt-android-7-debug_arm64-v8a.apk`，48,488,186 字节，SHA256 为 `3fb8ac60b6ef81402839835541a3980d81aae3523089d6d61db3825ee5451d97`。交付目录为 workspace 下 `artifacts/game-cover/`。详细测试、签名和文件核对记录见同目录台账 `verification.json`，原始构建日志与渲染图见 `build/agent-tmp/game-cover-planning/`。

模拟器用户 Agent 会话未被打断，未安装 APK。真实 X11 Surface 截帧及 GLIBC／PRoot、桌面开关组合需用户手动安装后验收，不声称设备闭环通过。未提交或推送，保留 detached checkout 与无关文件。

本地缺少 Harness 引导、严格脚本、保护策略、OpenSpec CLI 及基线 specs；严格门禁保持 Unavailable。API 文档 N/A，产品文档 Required；用户最终验收前产品一致性保持 Pending，不归档。
