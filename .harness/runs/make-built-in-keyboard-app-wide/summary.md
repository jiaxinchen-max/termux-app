# 应用全局键盘及主设置入口已实施，等待设备验收

已修复上轮把入口只加在旧Termux SettingsActivity的问题：实际底部导航主设置LocalGamesActivity现显示“键盘”子菜单，包含全局键盘模式（内置／系统）、内置键盘设置、原附加键盘配置。旧设置与IDE入口进入同一菜单；主设置内进入时逐级返回，从旧设置／IDE进入时返回原宿主。SettingsPage只在末尾追加，保留旧状态兼容。游戏运行菜单仍仅有打开／收起键盘，无设置快捷入口。

既有底部中英／九宫格键区、按Window的应用级宿主、终端／桌面／Wine／IDE／文件浏览器及Dialog输入接入保留。模式沿用同一全局偏好，附加键盘仍需确认保存；内置布局详情不重复模式项，重置不改变模式。

本轮115项聚焦测试通过（floating-ime 86、termux-ui 21、app 8），Lint 0错误／7警告，主APK编译通过。实际主设置Activity的中文菜单NativeGraphics渲染已直接检查，导航、模式、附加配置确认／取消、重建与返回有实际View及状态断言。原文件名／原签名／非testOnly、全部232个静态资产及原生库与上一包一致、下载完整GET的类型／ZIP标记／字节数／SHA256均通过。最新证据位于build/agent-tmp/unify-keyboard-settings-menu/。

设备安装由用户手动进行，新APK实机验收Pending；产品文档与一致性Pending，未归档、未执行Git提交推送。Harness引导／openspec CLI／strict脚本缺失，Unavailable；远端核对被Connector的github.com配置阻断，没有声称远端一致。当前detached HEAD和既有未提交改动保留。
