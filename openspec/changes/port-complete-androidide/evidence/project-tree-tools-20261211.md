# 项目树工具栏 — 2026-12-11

- 项目文件树顶部新增：定位当前文件、全部展开、全部收起。18dp 线条图标，30×32dp 点击区，中英文 tooltip；其他项目工具不显示此栏。
- 定位展开当前文件的父目录并滚动到对应行；项目外文件/依赖源码禁用定位。
- 全部展开沿用每页 500 行和“更多”入口；保留符号链接边界及循环保护。定位最多自动加载 5000 行，超过时提示手动加载。
- 全部收起回到项目根节点；配置重建保留展开/收起模式。

验证：

- `IdeWorkbenchInteractionTest.projectTree*`：2 项通过，覆盖多层展开、分页、循环/越界链接、首屏之外定位、收起状态重建、切换工具隐藏栏。
- `IdeProjectTreeUiTest#treeToolbarRevealsExpandsAndCollapsesWithoutLeavingProject`：本地 emulator-5554，`OK (1 test)`，20.682 秒。验证按钮显示与 tooltip、定位滚动、多层展开、收起、重建；只创建/清理临时工程并恢复设置。
- arm64 APK 已保留数据更新安装。签名与此前交付一致，zipalign 及签名前后非签名载荷一致性检查通过。
- APK：46,946,531 字节，较上一交付增加 8,437 字节；无新增组件载荷。
- SHA256：`036111608e5ce3d87645f17e4b08d2857e97c7f9a75dc14daf7e1163e1854798`。
- 交付：`build/ide-delivery/termux-app-androidide-arm64-debug.apk`。
- 本轮日志、报告与已检查截图：`/private/tmp/ide-project-tree/`。
