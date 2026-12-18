# 保存游戏虚拟控制器输入选项

## 用户问题与当前证据

用户反馈虚拟控制器的触屏、鼠标等选项在下次启动时丢失。当前基线13b4d968与远端master-x11-submodule-tmp一致，保持detached checkout及其他未提交资料。

源码已确认：GameControllerPanel.applyPointerMode和applyShowControls仅调用当前X11SessionView；未通知持久层。GameSessionActivity只保存控制器配置方案和输入API。TouchpadView构造默认TOUCH_SCREEN，InputControlsView默认显示按键；hideInputControls还会把按键可见性恢复为true，resetLockedCursorMode把锁定模式改为TRACK_PAD。GameSessionInteractionPanel保存的X11 touchMode是另一套输入解释方式，不能作为控制器PointerMode互换使用。

本轮为直接源码调查，尚未在设备上切换和重启复现，未修改手机配置或业务代码。

## 规划中的行为

1. 游戏控制器页的触屏、触控板、锁定光标模式及显示触屏按键按gameId独立保存，选择成功后当前会话生效。
2. 同一游戏下次启动、Activity重建及重新启用控制器时恢复已保存选项；不同游戏、桌面、IDE和全局X11设置互不覆盖。
3. 前后台、断开连接或隐藏控制器时仍释放实际光标锁定；这种运行时安全清理不得改写用户保存的模式，重新可交互时恢复。
4. 无历史保存值延用触屏和显示按键的现有默认；保存或应用失败显示现有位置的直接错误提示，不伪报保存成功。

## 文档与范围

仅本地游戏控制器选项和恢复链路，不新增界面、网络接口或组件，不改变Wine、驱动、启动参数、XInput/DInput映射和手柄配置方案格式。HTTP文档N/A；产品文档Required，最终验收后更新能力级docs/product/wine-runtime.md，目前Pending。

本提案、设计、规格、任务待用户确认后实施。严格Harness、Hermes引导、OpenSpec CLI和baseline specs缺失，手工规划并记录缺口，不声称严格门禁通过。本轮无Git操作、部署或APK安装授权。
