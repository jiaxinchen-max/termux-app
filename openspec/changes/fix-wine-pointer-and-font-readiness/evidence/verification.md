# 本地验证与待验收项

本次实现基于 `1da178de40179e50d6571508feebee7161bb02d7`，保持原 detached checkout；没有提交、推送或在设备安装APK。

## 已完成的修复

- 无桌面 `/borderless` 路径：Job所属主窗口首次稳定或替换后，最多三次、间隔750ms尝试启动激活。已有前台/焦点后停止，不抢占模态窗口或无关程序；固定尺寸窗口也进入激活判断。内置 `wine-bridge.exe` 由源码重编，SHA256 `908b91da78696b858a3cc1486dc354fd8c151f98f4687671f3fa907961ffca9c`。
- 输入：移动事件不携带按钮释放；控制器合成点击复用60ms按住/40ms间隔调度，真实按键接管及取消清除旧回调；关闭控制器、暂停和失焦清理两路输入；接通普通视图generic/captured鼠标及覆盖层鼠标透传。
- 字体：按有效注册表语义解析原生/WOW共享链接与多字符串，校验精确必需回退和真实字体，移除shell中已过时的Tahoma字面量判断；启动检查只读，显式修复保持备份、锁和回滚。

## 回归证据

| 验证 | 结果 | 证据 |
| --- | --- | --- |
| Java聚焦回归 | 43项通过，0失败/错误/跳过 | `termux-ui/build/test-results/testDebugUnitTest/TEST-*.xml`，本地 `build/agent-tmp/wine-input-component-switch/java-tests.log` |
| 字体修复Python回归 | 15项通过 | `font-tests.log` |
| Proton prefix字体构建回归 | 8项通过 | `prefix-font-tests.log` |
| 本地游戏启动脚本集成 | 通过 | `native-launch-tests.log` |
| 控制器运行时脚本 | 通过 | `controller-runtime-tests.log` |
| 真实Wine无边框回归 | 10场景通过，包括模态/外部前台、尺寸改变、窗口重建、派生及固定尺寸窗口 | `borderless-after.json` |
| X11/XTest无桌面输入 | 4场景通过：普通/初始不激活窗口启动焦点与点击/键盘，启动阶段模态/外部程序前台保护 | `x11-after.json` |
| 通用Wine桥接集成 | 13场景通过 | `bridge-after.json` |
| 小米11字体新旧对照 | 旧False、新True；system.reg/user.reg及v2/v3 marker内容与mtime不变 | `device-candidate-font-check.txt` |
| APK编译 | `:app:assembleDebug`成功 | `apk-build.log` |
| APK结构 | arm64、原签名、无testOnly、桥接/字体脚本与源码产物一致 | `apk-verification.json` |

除Java XML外，上表简写证据均位于本地忽略目录 `build/agent-tmp/wine-input-component-switch/`，已将摘要和源文件散列记录在本次run中；不将原始设备注册表或日志加入Git。主机Wine测试通过显式路径调用Wine10、MinGW及隔离Xvfb :94，不使用用户prefix。无边框测试原先以50ms探针采样次数判断resize，可能漏过更快的恢复；改为等待新的策略确认并读取实际窗口几何。

旧桥接程序在初始不激活窗口上启动焦点断言失败；普通探针在第一次XTest点击后仍可被激活并收到点击，不能声称所有旧程序都无法点击。本修复针对已证明的启动激活缺口；古剑奇谭2最终根因及效果仍需设备游戏验收。

APK构建复用未修改的既有Android `libXlorie.so` 输出（本地 `apk.gradle` 禁用对应CMake任务）；Windows桥接PE已重新编译。没有改动Android native C代码。

## 交付与限制

安装包保持 `termux-app_apt-android-7-debug_arm64-v8a.apk`，SHA256 `bfbabe0d2c5ec14ad9adaf635c976b8dc2b3a00853a25ccaefeec44d299d2e42`，55,890,759字节。证书SHA256 `b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1`，与上一版一致。

任务10/11待用户安装验收：关闭启动桌面与控制器后点击/拖拽、多种输入模式及切后台、组件往返不再误要求字体修复。尚未在设备执行上述行为，也未验证所有Proton/PRoot/Hangover运行时。产品文档仍Pending，未归档。

仓库缺少Harness引导、严格脚本、OpenSpec CLI和baseline specs，strict-run为Unavailable，不能声明通过。本次仅直接自审，不是独立评审。

## 2026-12-19 缩放坐标偏移重开结果

上一版APK由用户验收失败，本次没有沿用“焦点修复即可”的结论。小米11实测：原生root 1366×768、面板3200×1440、初始视口[319,0][2880,1440]；X11原生光标三点与显示比例一致，原生按下/释放坐标一致。游戏D3D缓冲1164×655，被旧策略调整成1366×768客户区，菜单“设置”可在guest(580,480)打开，却显示在约(683,560)，真实复现命中/画面错位。

通过临时Win32诊断程序将客户区恢复到(0,0)1164×655（不修改prefix DPI、游戏文件或设置），原生光标下的声音/游戏页签可直接用Android tap打开；再用真实Android swipe移动到guest(504,163)，轻点命中光标下“按键”页签。截图及完整诊断日志仅留在ignored build/agent-tmp/wine-pointer-coordinate；脱敏坐标结果在coordinate-device-alignment-result.json。测试程序已删除，本次测试会话已在APP内结束。该对比验证根因及修复方向，不是新版APK已在真机安装的声明。

实现改为保留原客户区，装饰/定位仍受Job及属性归属保护，向Android报告实际client/root；LorieView使用单一root视口等比居中，普通输入/控制器继承该变换。显式缩放也更新相同视口，不另做native隐藏裁剪。模态/外部前台恢复完整root；INIT、停止和旧socket回调隔离，报文校验来源/长度/范围/当前root，心跳补偿恢复。

验证：48条Java回归通过（WinePointerInput14，MouseClickTiming16，GameControllerOptions8，GamePointerOptions7，X11SessionOverrides3），包括实际LorieView回调到TouchInputHandler及controller/native视口一致、显式缩放、停止与报文校验。主机Wine集成13项、无边框/客户区回归11项、真实XTest4项通过。APK assembleDebug成功，原文件名、原签名、仅arm64 native库，无testOnly；PE及字体资源与当前源码逐字节一致，详见coordinate-apk-verification.json。Android native代码未修改，复用了已存在libXlorie.so；Windows PE本次重编。

仍待用户手动覆盖安装新APK，验证最终等比居中显示、普通/控制器多模式、组件切换和其他Wine运行时。未自动安装、提交、推送、归档；严格Harness脚本仍缺失，不能记为通过。
