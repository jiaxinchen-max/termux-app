# 编辑器折叠与仓库清理 — 2026-12-11

## 编辑器折叠

- 行号左侧的小箭头切换多行代码/方法/类及注释块的折叠；多行块注释（含 JavaDoc）和 XML 注释默认折叠。代码编辑设置提供代码折叠、默认折叠注释两个开关。
- Java/C/C++ 等大括号语言复用现有 `IdeSyntaxTokens` 和 `IdeJavaBlocks`；支持 C++ raw string，避免字符串内伪注释/大括号制造折叠。默认仅首次打开折叠注释，手动展开后不会在语法刷新时自动重折叠。
- 固定 Sora `ce8de8e1af88abacf807068ecedf7b9b2521aa15` 无现成隐藏行接口。宿主同包桥接 `IdeFoldLayout` 包装原生 Layout，继续使用原始 Content、UTF-16 位置、行号、撤销和排版；未改动 Sora 上游固定源码，也未引入新的编辑器或文本投影副本。
- 跳转和选区端点进入隐藏行时先展开；上下移动跳过隐藏行。字号/换行重建布局时重新挂接。折叠本身不产生文本改动或撤销记录。
- 多于 512 KiB 或过多区域时不提供折叠；只绘制可见行箭头。XML 当前提供注释折叠，不声称支持 XML 元素或 Python 缩进块折叠。

## 清理

- 跨全部 APK 依赖模块运行 Android Lint `UnusedResources`/`UnusedIds`：1,634 个初始候选，再用源码、测试、资产字符串引用交叉过滤并迭代消除孤立引用链。
- 移除 337 个无引用资源名，覆盖 558 个语言/密度/明暗变体或条目、98 个资源文件，共 113,826 字节源码；保留动态通知图标、X11 动态字符串、上游固定资源及共享 API。
- 移除已退出主布局的 `DisplaySlidingWindow`、无调用的 `SimpleLocationService`、`ScanLimit`；删除仅旧滑动控件使用的 nineoldandroids JAR 和依赖声明。`FileUtilsTests` 从正式源码移到 androidTest，避免打进 APK。
- 未移除只因文件名而误报的 `LorieViewRuntimeSupport`：该文件包含仍在使用的其他类型。保留 Algorithm 的 `IO.java` 模板、共享公共 API、用户数据、历史证据、现有本地配置和 7 个脏 X11 C++ 子模块。
- 字符串条目采用字节区间删除，保留其余 XML 实体、转义和许可注释。清理范围内可确认无引用的剩余候选为零；未把 Lint 报告当作动态资源可删除的证明。

## 验证与交付

- 29 项宿主测试全部通过：折叠 4、Sora 生命周期/撤销 5、词法 5、sticky scroll 6、编辑器设置 9。换行几何使用 Robolectric 原生字体模式；旧图形模拟模式不能正确完成该长行布局，不将其当作设备结果。
- 本地 SDK 宿主 APK/androidTest 构建及迁移后 `termux-shared:compileDebugAndroidTestJavaWithJavac` 通过，Sora 上游源校验通过。
- emulator-5554 实际触摸用例 `IdeEditorFoldingUiTest#realGutterFoldsJavaAndNativeWithoutChangingSourceAndNavigationRevealsBody`：10.563 秒，`OK (1 test)`。覆盖 Java/C++ 注释默认折叠、箭头点击、方法折叠、跳转展开、换行、撤销、文件内容不变。临时工程清理，设置恢复。已检查截图。
- 同一 arm64 debug 签名/ZIP 对齐口径：46,962,915 → 46,619,762 字节，包含折叠功能后净减 343,153 字节（约 335.1 KiB）。DEX 减少 45,856、res 减少 149,226、resources.arsc 减少 138,584 字节，其余为签名目录变化；必需 bootstrap/X11/动态组件未删。
- APK SHA256：`e0bb0882ee7dfd1f167e4ad33b02baca4f1176d1db885067beec2b1c8fdb52e5`。签名、zipalign、非签名载荷一致性通过，已保留数据更新安装。交付 `build/ide-delivery/termux-app-androidide-arm64-debug.apk`。
- Lint 报告、逐轮清理清单、原始测试日志与截图保留于 `/private/tmp/ide-fold-cleanup/`；摘要见同名 JSON。
