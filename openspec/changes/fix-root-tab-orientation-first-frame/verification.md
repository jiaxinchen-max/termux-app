# 本次提交验证记录

本次同时交付 `compact-wine-desktop-landscape-toolbar` 与 `fix-root-tab-orientation-first-frame`。源码在已验证版本基础上未漂移。

- 聚焦回归共 76 项通过，0 失败、0 错误、0 跳过：termux-ui 44 项，app 32 项。
- app 中原有文件及桌面场景的 30 项使用临时 API 30 子类复用。原 API 28 主题颜色选择器加载失败仍未修复，不能宣称 API 28 整组通过。
- 更新后的 7 项方向回归在旧实现有 4 项失败，补修后全部通过。
- APK 构建成功；二进制清单中五个根 Activity 均声明 `screenOrientation="behind"`，无 testOnly，签名及 16KiB ZIP 对齐通过。
- APK 文件名保持 `termux-app_apt-android-7-debug_arm64-v8a.apk`，SHA256：`c484c1a5e76a77d9eb3b2b17baf7261e830a41019cc5d84f86aee3ffdca8bb71`。
- 与上一交付包相比，236 项静态资产及 6 项原生库逐字节相同；Java 和资源已重新编译，X11 原生输出复用。
- 小米 11 已复现上一包的首帧固定旋转循环依赖；新包等待用户手动安装复核，不能将旧包录像作为新包通过证据。
- 实施采用直接源码自查。Harness 严格脚本及 OpenSpec CLI 缺失，严格门禁未运行，产品一致性 Pending，未归档。

本地原始日志及哈希位于 `build/agent-tmp/root-tab-orientation-first-frame/device-followup/`；这些可再生产物及 APK 不纳入 Git。
