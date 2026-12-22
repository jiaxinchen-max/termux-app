# 修复运行参数子菜单、编辑页方向及 Agent 键盘唤起

## 问题与实测依据

用户确认 Hangover 游戏已能正常运行，提出三个界面问题：游戏卡片进入编辑页仍有竖屏到横屏的过渡；DXVK 等版本菜单新开 Activity，未形成同页多级菜单；IDE 的 Agent 输入框点击后不能可靠打开内置键盘。

调查基线与远端 `master-x11-submodule-tmp` 均为 `abe7434fa8de3627b84d7d3d27b66689e2d7d4da`，保持当前 detached checkout。工作区有已批准但未提交的子页面方向补丁及其他控制器改动，本次不覆盖这些差异。

已连接小米 11（M2102K1C，serial=d779997b），App 保存方向为 horizontal，系统自动旋转关闭且系统方向为竖屏，键盘模式为 builtin。已安装 APK 的 SHA256 为 `bee166adb9a7ee8487740bac662df37281e004d6c6a77769399a6bb266878a6b`；其二进制清单中游戏编辑、运行参数与组件版本 Activity 均没有初始方向声明，工作区对应声明已有 `behind`。记录了编辑页进入录像及 Activity 事件，尚未逐帧分析，不将新包的旋转问题记为已修复。

源码确认版本选择由 `GameRuntimeOptionsView.openVersions` 经宿主启动 `RuntimeComponentVersionsActivity`，当前多级菜单只统一了视觉和返回方式，版本层仍跨 Activity。

Agent 输入框首次点击在这台设备上正常弹出内置键盘。另已复现：最小化键盘后再次点击仍聚焦的 Agent 输入框，只有收起条而不展开键区。`AppKeyboard.Host.tap` 用 `isShowing()` 判断已经打开，未区分最小化；控制器也会读取共享 collapsed 状态。该复现是已证实的一条路径，不推断用户报告的其他场景均由同一原因造成。测试后已恢复 collapsed=false 并隐藏键盘，没有发送消息、修改项目或游戏数据。

## 目标（已批准）

1. 普通编辑页首次进入继承已显示的 App 方向，并应用 App 手动方向；最终 APK 必须包含此前已批准的子页面方向声明，不仅检查源码。
2. 在游戏编辑器内，Wine、Box64、Turnip、DXVK、DXVK GPLAsync、VKD3D、WineD3D 与 VirGL 等当前后端支持的版本列表、版本操作页均作为现有多级菜单内部页面，不为浏览或选择版本启动新 Activity。保留独立组件管理入口，复用同一份浏览内容。
3. 显式点击 Agent 输入框时按全局键盘模式打开键盘；内置键盘若仅最小化，展开当前键区。保持正确焦点与输入连接，不把字发给代码编辑器或终端。补测首次进入、重复点击、返回、面板切换与系统模式。

## 范围、风险与边界

方向补丁沿用已批准的 `fix-subpage-orientation-and-ide-spacing` 范围。本次新增确认范围是组件浏览内容的可嵌入重构、同页导航状态和键盘展开语义。保留现有安装、卸载、任务确认与后台任务，不改变 Hangover／普通 Wine 架构、驱动装载、游戏或桌面会话方向。

主要风险为共享组件页抽取时丢失任务状态、草稿和返回位置，以及键盘展开时重复建立连接或丢失预编辑文字。用实际入口回归、任务状态回归及小米 11 手动横屏录屏验证。回滚仅撤销本变更新增导航与展开逻辑，保留此前已批准的方向声明和其他工作区改动。

严格遵守仓库规则：不考虑旧数据，不增加旧格式、旧 Bundle、旧字段或旧目录兼容；仅实现当前契约的状态恢复与失败重试。

## 文档、工具与交付

`api_docs=N/A`，没有 HTTP 契约变化。`product_docs=Required`，验收后维护 `docs/product/library-navigation.md`、`docs/product/wine-runtime.md` 与 `docs/product/ide-workspace.md`；这些能力文档当前缺失，一致性为 Pending。

最新用户已确认实施本次修复，并明确要求完整提交相关修复；本轮完成聚焦测试、代码审查、原文件名 APK 编译和二进制校验后提交。包含此前已批准的子页方向及 IDE 间距补丁。未获推送、自动安装或归档授权，用户手动安装后继续真机验证。仓库 Harness 引导与严格脚本、环境 OpenSpec CLI 均不可用，手工创建规划，不宣称严格门禁通过。
