# Native 默认最高版本 — 2026-12-11

- 新建配置和缺省回退统一使用目录内同类最高发行版：Wine 10.0、Box64 0.4.4、Turnip 6.5、DXVK GPLAsync 2.3。RECOMMENDED/STABLE/COMPATIBILITY 的默认 Wine 均为 10.0，保留各预设图形/性能差异。
- Wine 默认值按数字版本比较，不受目录顺序、已有旧版安装或资产修订号影响；Proton 单独处理。显式选择的旧版本及已有配置保留。
- Shell 的 Wine/Box64 回退同步更新；维护默认 Box64 时停止对应运行中游戏，旧版 Box64 维护不再误停使用新默认值的游戏。
- 新增目录校验，断言同类无高于默认值的内置组件；目录更新遗漏默认值时测试失败。包含数字排序、旧缓存和显式旧版选择场景。

验证：

- 63 项定向宿主测试通过，APK/androidTest 构建成功。
- 生产启动脚本 Native 桌面夹具通过；Wine/X11 为模拟程序，无真实 EXE，仅允许 desktop 模式使用内置入口。
- emulator-5554 保留数据更新安装成功；NativeWineDesktopUiTest 9.5 秒通过，验证网格/列表入口、PRoot 隐藏、桌面模式 Intent 和新建配置 Wine 10.0；测试恢复设置及临时记录。
- 尚未验证真实 Wine 桌面：模拟器没有 glibc loader/默认 Wine，本轮没有下载运行时，设备测试拦截实际 Activity 交接。
- 交付 APK：46,623,858 字节，本轮体积变化 +0 字节；SHA256 `d7fd3f7d5a128a1f653cf6c26bdeaa0f5df0f66652d64e877a1355ddf75e215f`。签名一致、16 KiB 对齐和非签名载荷一致性检查通过。
- 交付路径：`build/ide-delivery/termux-app-androidide-arm64-debug.apk`；日志 `/private/tmp/native-latest-defaults`。未提交/推送。
