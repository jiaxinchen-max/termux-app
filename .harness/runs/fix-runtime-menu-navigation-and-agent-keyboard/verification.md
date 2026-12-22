# 实施与验证记录

## 授权与交付范围

最新用户确认实施并要求完整提交相关修复。本轮提交包含新同页菜单／键盘修复，以及此前获批但遗漏提交的子页面方向和 IDE 留白补丁；未获推送、自动安装或归档授权。安装仍由用户手动进行。本轮未操作手机上的消息、项目或游戏数据。

## 实现

- 抽取 RuntimeComponentVersionsView。两个游戏运行参数宿主直接嵌入版本列表与操作页，独立管理 Activity 只作为同一内容的宿主。移除两个编辑宿主中的组件 ActivityResultLauncher。
- Wine、Box64、Turnip、DXVK 两家族、VKD3D、WineD3D、VirGL 客户端／主机沿用原有后端、翻译器和目录筛选。只有真实系统文档选择器保留必要的外部 Activity。
- 当前 Bundle 保存父路由、请求范围、操作目标、滚动与草稿；返回逐级退回，选择只更改草稿。生命周期暂停刷新、离开取消注册并关闭执行器，已离开页面的权限／异步回调不再触发 UI 操作。不增加旧数据迁移或旧字段兼容。
- 显式点击与自动焦点恢复分别处理。最小化后的显式请求展开现有键区，不重建连接；隐藏后第一次 DOWN 先恢复当前输入策略，再分发原始事件，允许同一输入框重新打开。系统模式与硬件键盘规则保留。
- 十个既有方向声明进入实际 APK；沿用独立游戏方向覆盖。IDE 横屏欢迎页不再固定最小高度、垂直居中或保留大块顶部间距。

## 红绿回归与既有失败

键盘新增用例在修复前于字母键仍隐藏处失败，修复后通过。用 abe7434f 的运行参数及组件 Activity 源码作临时编译输入时，新导航断言在启动组件 Activity 处失败；新实现通过同一断言。只替换验证输入，未覆盖工作区源文件。

最终聚焦回归共 **112 项通过，0 失败／错误／跳过**：floating-ime 23 项、termux-ui 42 项、app 47 项。覆盖两个编辑宿主及独立管理、DXVK 家族隔离、组件范围与 Hangover、版本操作与后台状态、父子返回、系统文档选择器取消／重建、草稿保存／放弃、方向清单和游戏方向覆盖，以及普通输入框的真实触摸分发、最小化／隐藏／目标切换、中文预编辑保留与系统模式。修复一条选择器回归中残留的 Box64 默认 0.2.8 期望，按当前默认 0.4.4 验证。

扩大 app 测试时另有 9 条失败，使用 abe7434f 的原实现和原测试分别复现，未将其记为本次通过；最终聚焦命令显式排除这 9 条，未删除或弱化原用例：

- invalidProfilesAreIsolatedAndImportRemainsAvailableOnBothBackends
- cardOverflowOnlyOffersEditAndRemoveInPortrait
- cardOverflowOnlyOffersEditAndRemoveInLandscape
- preinstalledHangoverStatusRefreshesFromIncompleteToReady
- preparingGameIsStoppedInsteadOfRejectingEditor
- hangoverModesSavePerGameAndSurviveEditorRecreation
- coreSettingsKeepEnvironmentActionsWithoutComponentEntry
- unknownBindingStaysVisibleInBothCollectionsAndRefreshClearsResolvedError
- savingBox64ForOneGameNeverChangesAnotherGamesVersion

不据此声称全仓回归通过。测试 XML 汇总与源码哈希见同目录 verification-evidence.json，完整命令和原始日志位于工作区 task-state/game-menu-and-agent-keyboard。

## APK 与构建来源

编译使用 JDK 17、离线 Gradle、arm64 debug 变体及 -Pandroid.injected.testOnly=false，实际 assembleDebug 成功。为不混入工作区既有控制器补丁，Java 编译和资产输入将相应无关文件固定为 abe7434f 内容，排除其新增未跟踪类和缓存；没有修改或提交这些工作区差异。编译后的两个库均确认没有 GameControllerReadiness／GamepadSession 新类。

X11 不重编原生代码，复用已检查且当前能运行游戏的小米 11 安装包中的 libXlorie.so；最终 APK 对应条目逐字节相同。仅构建期间临时替换生成目录里的该二进制以消除 CMake 与 JNI 合并重复，结束后恢复了原本地生成文件；不修改原生子模块源文件。原生重编不属于本次验证。

文件名、大小和哈希：

- termux-app_apt-android-7-debug_arm64-v8a.apk
- 57918274 字节
- 2af439ca79f517a92af21802b447b0901e23fb61aafebdd46afab85772f1e6c8

最终二进制清单核验十个相关入口的 screenOrientation=behind，未启用 testOnly。apksigner 校验通过，证书 SHA256 与手机现有安装包相同；zipalign -c -P 16 -v 4 通过。与调查时安装包相比没有新增静态资产；三项既有资产差异来自当前基线中的网络文件浏览器许可及先前 Hangover 修复，不属于本次新增资产。

## 验证边界

小米 11 先前实测确实复现最小化后重点击不展开，首次打开及隐藏／重开曾正常；调查安装包缺少相关方向声明。当前新 APK 未安装到手机，实际横屏首帧、系统锁竖屏下编辑／菜单往返与 Agent 各唤起路径均保持 PendingManualInstallation，不能将 Robolectric 或旧包录像当作新包真机通过。

仓库缺失 .harness/scripts/verify.sh、Harness 引导文件和 OpenSpec CLI，严格门禁为 Unavailable。直接源码自查完成，没有独立审查代理。产品文档一致性与最终用户验收仍 Pending，不做归档。今后按用户本次纠正，已授权并完成验证的相关修复必须完整提交、提供提交号，不能遗漏为隐藏的未提交补丁；推送仍需明确授权。
