# 小米11 libxserver 候选验证（2026-12-28）

当前结论：代理修正后组件安装通过；独立后端的 glibc 桌面、glibc 游戏、Hangover 游戏已有真实画面和部分输入证据。整项功能验收仍为 Pending，不能据此认定剪贴板、手写笔、Vortek 或所有环境均通过。

| 项目 | 结果与证据 |
| --- | --- |
| APK | 设备 APK SHA256 与交付一致，见 `mi11-00-installed-apk-sha256.txt`。 |
| 网络 | 更正为 `192.168.1.5:7897`，小包 HTTP 200、5396 字节、1.564246 秒。仅验证安装脚本导出代理变量，没有修改 Android 全局代理。 |
| 组件 | 原 installer 退出 0；xorg-server 21.1.16-10、termux-render 0.2.0，协议标记均为 2，两个 ELF 载荷哈希与发布物一致，dpkg audit 为空。见 `mi11-22-installed-component-state.txt`。 |
| 设置 | 从 App UI 选择 libxserver，页面和持久化文件一致。见 `mi11-25-selected-libxserver.png`。 |
| 独立 glibc 桌面 | 显示桌面和文件管理器，首帧距任务开始 3328 ms。见 `mi11-31-external-desktop-result.png`、`mi11-38-start-menu.png`。 |
| 独立 glibc 游戏 | 《古剑奇谭二》显示启动动画、主菜单、游戏信息页；方向键改变菜单高亮，触控板轻点打开游戏信息；帧率读数约 57–68，仅为界面观察，非性能基准。见 `mi11-70-native-game-result.png`、`mi11-73-game-keyboard-down.png`、`mi11-76-game-touchpad-click.png`。 |
| 独立 Hangover | Ubuntu 26.04 + Hangover 11.16，显示主菜单和外传选择页，Enter 可确认；首帧距任务开始 2836 ms。见 `mi11-84-hangover-game.properties`、`mi11-87-hangover-keyboard-down.png`、`mi11-88-hangover-keyboard-confirm.png`。没有据此宣称普通 PRoot Wine 也已验证。 |
| 退出重启 | 桌面、glibc 游戏、Hangover 游戏依次经 App 菜单退出，三个任务均 CANCELLED / COMPLETE，最终未见 Xlorie 或 wineserver 残留。当前回到原 Proot 游戏库，后端保留 libxserver；桌面触控模式恢复触控板，未编辑游戏配置。见 `mi11-92-final-task-summary.json`。 |

尚未解决的观察：桌面文件管理器打开后，系统菜单曾对后续按键/点击无预期响应，XTest Escape 也未消除此现象；原因未确定，不能认定为整个独立输入通道失效，也不能记为已修复。游戏中的方向键和触控板点击有独立的成功证据。虚拟手柄方向键未观察到菜单变化，尚未验证其可用性。

内置后端先前任务 `desktop-b0be2db5-85bb-4ea9-bb09-7cebcf068cc8` 无首帧并最终 host_process_lost。Android exit-info 对同一 PID 21070、同一时间 20:41:36.863 记录 reason=3 LOW_MEMORY，见 `mi11-66-app-exit-info.txt`；不是以旧 crash buffer 推断，仍未完成内置后端回归。

未验证：剪贴板双向/清空、Unicode 输入、焦点切换与 View 重建、手写笔硬件、Vortek 窗口 RPC 实际游戏、普通 PRoot Wine、模拟器矩阵及内置后端复测。缺少 Harness strict gate 及最终用户验收，任务不提前勾完，产品一致性不写 Verified。本轮只做设备配置、安装及验证，没有新增业务源码改动、重装 APK、提交或推送。

证据限制：`36-desktop-direct.png` 为截断 PNG，不采用；`78-performance-menu.xml` 在 dump idle 失败后仍为旧层级，不采用；xmessage 的 60 秒测试被辅助脚本 45 秒超时截断，不能作为通过或失败证据。ADB 出现过 protocol fault，未从交付不确定的单次操作下结论。
