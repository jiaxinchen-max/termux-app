# 实现与验证

基线：`e9926a9ccf2a605d3108dd282e60e56e99a6005d`，与实施前远端 `master-x11-submodule-tmp` 一致；保留原detached checkout和其他工作。

## 实现

- `DxvkFamily` 与共享版本页的家族参数将游戏菜单拆为 DXVK / DXVK GPL Async；版本标题、在线候选、Host变体、自定义记录和当前选中保持家族一致。新导入通过稳定ID前缀保存家族，不升级已有schema或改写旧ID；旧async保留DXVK，旧GPL Async标识继续可见。两个入口仍写同一个dxWrapper，保留GLIBC/PRoot及VirGL兼容限制。
- `wine-bridge` 的无桌面分支在根进程确实结束、所属Job连续1500ms只剩可证明位于Windows system32/syswow64的白名单辅助进程后结束Job；其他游戏后代、无窗口/最小化程序、非系统目录同名程序或身份不明的进程继续等待。普通桌面模式保持等待全部Job进程。根进程退出码保留。
- `GameSessionActivity` 依据冻结配置处理无桌面终态，关闭遗留退出确认并幂等结束；前台回游戏库，后台只finish，不抢前台。任务结果和日志保留；不以X11断连或窗口消失代替终态。
- 按用户最新修正，Mesa27资源显示为 `Turnip v6.6`；原 `native-turnip-v6.5` 的完整索引条目、Host名称映射及显示优先级恢复基线行为。新版在索引、版本映射与Host/选中摘要统一显示；资源ID、profileValue、归档文件、URL、大小和SHA均未改变。

## 定位证据与范围

手机只读检查时没有运行中的游戏；最近一条任务已SUCCEEDED，另外两条为CANCELLED，因此不能宣称在该手机现场复现本次退出缺陷。隔离主机Wine使用真实explorer辅助进程复现：根探针返回47，而旧桥接等待Job无法结束。相同最终探针下，基线程序测试仍在10秒等待后超时，新桥接结束并保留47、验证该Job内explorer已退出。原始设备日志只留在ignored build目录，未纳入Git。

测试中第一次使用640×480辅助桌面影响了复用prefix的后续鼠标绝对坐标基准；最终探针统一为1024×768，并使用全新的隔离主机prefix重跑所有相关套件。生产输入代码未因该测试环境问题改变。

## 最终验证

| 验证 | 结果 |
| --- | --- |
| Java（家族分类/资源映射、真实菜单View和版本Activity、运行页完成行为、既有版本策略和SessionOpenPolicy） | 20项通过，无失败/错误/跳过 |
| 通用Wine桥接 | 13项通过 |
| 无边框窗口/客户区保留 | 11项通过 |
| X11/XTest真实输入 | 4项通过 |
| 无桌面进程结束/辅助残留/正常桌面/派生/隐藏/伪装辅助程序 | 6项通过 |
| 相同探针运行基线 | 复现辅助进程导致无限等待；预期超时失败 |
| APK | assembleDebug成功；原文件名、arm64 native、原签名、无testOnly；PE与索引资源逐字节匹配 |
| 组件交付身份 | 仅 Mesa27 的 displayName/versionName 改为 Turnip v6.6，其余整个索引与基线逐项相同 |
| diff格式 | git diff --check通过 |

APK：`termux-app_apt-android-7-debug_arm64-v8a.apk`，55893175字节，SHA256 `c4291c70b8a6e832138122764a21656f22a99a8163ccbeeaaba51b5a3ef503ab`。
桥接PE：`d19bef36def11546b170eac75f8c0f9736cea3d8fc19be4da5d0a1b3cc34904f`；由当前Windows C源码重编。Android native C未修改，编译通过本地init脚本复用既有arm64 libXlorie.so；Android CMake未重跑。

可携带的脱敏套件结果与APK核对记录见同目录JSON；完整日志位于本地ignored `build/agent-tmp/wine-menus-exit/`。构建命令使用该目录的apk.gradle和 `:termux-ui:testDebugUnitTest` 指定五个测试类、`:app:assembleDebug`。

本轮仅修正展示命名，重新运行上述20项Java回归并重新编译核对APK；Wine桥接源码/PE未修改，沿用前一轮34项主机Wine/X11验证证据。

## 待验收

新APK未安装到手机。菜单布局、实际古剑奇谭2正常退出/崩溃、切后台及GLIBC/PRoot/Hangover各运行时仍待用户手动安装后验证，不能以主机Wine通过替代。产品文档一致性仍Pending；不归档。仓库缺少Harness严格门禁、引导文件、OpenSpec CLI与基线specs，strict-run为Unavailable。评审为直接自审，未声明独立评审。
