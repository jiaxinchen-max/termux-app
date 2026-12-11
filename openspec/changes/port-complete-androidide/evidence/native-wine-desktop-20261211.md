# Native Wine 桌面入口 — 2026-12-11

- Wine Native 页面在导入游戏后增加“启动桌面”卡片，网格/列表均可用，PRoot 模式不显示。复用既有图标和卡片样式，长按说明自动准备缺失组件。
- 内部稳定入口 `native-wine-desktop` 使用 RECOMMENDED 默认配置（当前 `glibc_wine_9.3-vanilla`）、共享 Native 容器，重复点击复用配置及已有活动启动任务。内部记录不作为游戏显示/计数，不要求创建或导入 EXE，不改动已有游戏/自定义配置。
- 复用 `LocalGames.createGameDesktopLaunchIntent`、持久启动任务、PrefixSetupTasks/GlibcRuntimeComponentPreparer、日志/停止/X11 会话及 Wine explorer `/desktop` 实现，没有增加另一套桌面启动器。
- 保留入口 `.wine-builtins/desktop` 仅在 Native 后端且 desktopOnly 模式下允许无真实 EXE。Java LaunchSpecFactory 和 Shell 入口均限制此例外，普通游戏的文件存在性和路径边界检查保持。
- 核心安装现状：`install_termux_glibc_runtime.sh` 安装 glibc/runner/归档工具/X11 依赖/字体与 locale 基础库，不含 Wine 组件。新入口依赖既有 prefix 准备流程按需安装缺失的默认 Wine、Box64 和图形组件；未把“核心已安装”等同于“Wine 已安装”。

验证：

- NativeWineDesktopTest 3、WineDisplayPolicyTest 4、GameLibraryRepositoryTest 1、ComponentLaunchContractTest 3，共 11 项通过，覆盖配置幂等/隐藏/保护、默认 Wine 依赖、无 EXE 桌面规格、拒绝普通运行模式、普通游戏仍检查 EXE。
- 真实生产启动脚本配合模拟 Wine/X11 的桌面夹具通过：无虚假 EXE，仅传 `explorer /desktop=shell,1280x720`；将同一保留入口改为普通游戏模式会失败且不调用 Wine。正常游戏 argv/显示夹具也通过，未重复执行完整超时回归。临时 Unix socket 需在沙箱外运行；夹具不构建组件或连接外网。
- emulator-5554 UI 用例 `NativeWineDesktopUiTest#nativeGridAndListOfferDesktopAndDispatchDesktopModeWithoutGameImport` 12.909 秒通过，验证 Native 网格/列表、PRoot 隐藏、真实卡片点击及 desktop=true Intent，内部条目不进入游戏列表。Activity 交接由测试监视器拦截，避免自动下载大型组件；原设置/游戏数据恢复，临时内部记录清理。已查看截图 `/private/tmp/native-wine-desktop/entry.png`。
- 当前模拟器只读探测：glibc loader、默认 Wine 均未安装，因此不声称已看到真实 Wine 桌面或完成实际运行时初始化。本轮实际窗口验收未执行。
- 本地 SDK APK/androidTest 构建通过。签名、zipalign 和非签名载荷一致性校验通过，已保留数据更新安装 emulator-5554。
- 交付 APK 46,623,858 字节，较上版增加 4,096 字节；SHA256 `abeac7cc3b5e4996eabf28971c1cee4ad26ab3f94ec9d90b95ed0acf1253f450`；路径 `build/ide-delivery/termux-app-androidide-arm64-debug.apk`。
- 日志和结构化验证记录：`/private/tmp/native-wine-desktop/`。未构建本地独立 JVM 组件或启动容器，未提交/推送。

后续更新：默认运行组件已按用户要求切换为最高版本，最新交付与验证见 `native-latest-defaults-20261211.md`；上文 APK 哈希及 9.3 默认值为初次入口验证的历史记录。
