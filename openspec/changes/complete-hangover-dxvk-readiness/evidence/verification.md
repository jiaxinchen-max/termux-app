# 验证记录

- 聚焦 Java：33 条通过；扩展相关 Java 回归共 143 条通过，0 失败、0 跳过。包括真实 Turnip 归档重新提取、无效成功状态立即失败、有效载荷复用、冻结 ARM64EC 选择和替换刷新、菜单及自定义导入策略、普通 Wine/Box64 和 glibc 相关安装回归。
- Python/shell：28 条通过，其中新增 9 条执行生产 DXVK 校验与完整自定义导入脚本，其他 19 条覆盖原有 OpenGL/Turnip 路径。
- 真实 DXVK：核对索引 SHA 后，DXVK 3.2.1 和 GPLAsync 2.7.1-1 的 x64/x86 文件均通过生产启动校验（Hangover/Box64 各一次）。未加载这些 Windows DLL 执行渲染。
- 小米11：通过 ADB 在 run-as 只读 shell 中执行新校验器，现有 GPLAsync 2.7.1-1 的 x64/x86 配对通过；未安装候选 APK、改动组件、启动游戏或修改游戏 prefix。
- 原始归档：OpenGLComponentExtractorTest 已逐个核验六个 Turnip 归档，规范化库有效，保留供 glibc 使用的原始嵌套 7z 字节不变。
- 自审同步修正一条既有测试：GameRuntimeBackendTest 对 VirGL+DXVK 的错误码预期由旧 virgl_dxvk 改为当前共享校验器返回的 virgl_vulkan；未改变业务错误规则。
- `sh -n` 与 `git diff --check` 通过。
- `.harness/scripts/verify.sh`、仓库 bootstrap 规则及 OpenSpec CLI 缺失，严格门禁标记 Unavailable。

## 待验收

候选 APK 手动安装后的 Hangover/普通 Wine 菜单与完整游戏渲染尚未验证，ARM64EC Windows 实际执行尚未验证。产品文档一致性维持 Pending，未推送、发布资产、部署或归档。

## APK 交付

- `:app:assembleDebug` 成功，保持原文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`。
- `testOnly=false`，与 Gradle 原包相同签名，16 KiB 对齐，压缩封装后所有应用载荷逐项字节相同。
- 复用已有 X11 原生产物，未重新编译原生子模块；本次没有修改原生源码。
- HTTP 下载校验：200、APK MIME、ZIP 文件头、完整体积与 SHA256 全部匹配；详情见 download-proof.json。旧端口空响应，已改用新端口42065并实际完整下载验证。
- APK 未安装到设备，用户手动安装后验收。
