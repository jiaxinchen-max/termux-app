# 将悬浮键盘内置到 Termux

## 背景与待确认范围

用户希望直接把代码集成到 termux-app，因为该键盘主要供 Termux 使用。已有独立输入法已交付，但需要单独安装并在系统启用。建议将范围调整为 App 内置悬浮键盘：随主 APK 打包，游戏／X11 和 Termux 终端中由现有键盘入口直接打开，不要求安装、启用或选中独立系统输入法。

这是对已交付“独立通用系统 IME”的产品接入方式调整，本提案仅作规划；实施前按仓库 AGENTS.md 确认 proposal/design/specs/tasks。前一变更及未验收状态保留，不自动归档或宣称新方案已实现。若仍要求在其他应用使用系统输入法，需要另行确认是否保留同包 IME 入口；本次建议范围不默认增加该能力。

## 拟实现结果

- 将现有 floating-ime 的键盘 UI、离线拼音、候选、输入会话、功能键和布局记忆抽成 Android library，由主应用的 UI 层使用，复用已验证的实现和测试。
- 游戏／X11 和终端键盘入口打开 App 自身的悬浮面板；宿主内编辑框可通过标准 InputConnection 适配。保留明确的系统键盘入口，用户可按需切换，不修改系统默认输入法。
- 悬浮面板仅覆盖自身区域，不改变游戏显示 Surface 尺寸、分辨率和鼠标映射；底部停靠作为显式选项，宿主保留纵横比，不通过唤起系统 IME 实现。
- 一次安装主 APK 即可使用，不新增独立启动图标、系统 IME 选择步骤或悬浮窗授权。保留中文／英文／数字／符号、Esc/Tab/方向/F1–F12、Ctrl/Alt/Shift、拖动缩放／透明度／收起与布局记忆。
- 交付主 APK，沿用当前文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`、签名和非 testOnly 方式；不自动安装、停用设备输入法或推送。

## 依据与影响

现游戏入口位于 GameSessionActivity.configureControlCenter，调用 X11SessionView.toggleKeyboard，后者经运行控制器使用系统 InputMethodManager。X11 已有直接 UTF-8 与 KeyEvent 发送能力，终端已有 InputConnection 实现，可复用输入逻辑而无需新写拼音引擎。主应用当前 compileSdk 34、minSdk 21、targetSdk 28，本次不升级全局 SDK。

主 APK 将增加词库和当前 ABI 原生库，交付时用实际产物对比增量；不能承诺保持原体积。合并后键盘与宿主共享应用权限，不能沿用独立 APK 的“应用无网络权限”说法；键盘代码本身不发网络请求、不记录输入历史，App 既有权限不增加。

api_docs 为 N/A：无 HTTP 契约变化。product_docs Required，拟在验收后维护 docs/product/floating-keyboard.md，产品一致性 Pending。缺少 Harness 引导、strict verify 和基线规格，不能宣称严格门禁通过。已有游戏封面等改动保留，本次不提交、推送或切换分支。

## 回滚

恢复现有系统键盘入口，移除内置面板及新增依赖；不清理游戏、容器、终端和已有输入法数据，不自动卸载独立 APK。
