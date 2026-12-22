# Zink 实现、发布与本地 APK 审查

## 结论

已批准范围内的组件、配置、菜单和启动链路完成，直接源码和发布接入审查无开放 MUST_FIX。用户已明确批准发布组件，并纠正最终 APK 必须本地构建。组件、组件库索引和 APK 内置索引现均已发布／接入；App 代码按授权精确提交，App 推送未获本变更授权。

## 构建、发布与载荷

- 先清理与 APK 无关的本地组件构建遗留，释放 4,931,432,448 字节（约 4.6 GiB）；保留源码、已有 APK、Gradle/SDK/NDK 缓存，清理后可用约 7.3 GiB。
- 120.24.191.156:6013 用于 Mesa、libxcb 和 Windows 样例等组件编译。此前远端 APK 仅为候选；本次最终交付重新在本地运行 Gradle assembleDebug 成功。
- 组件 mesa-zink-27.0.0-devel-20261129-r1.tar.xz 为 5,903,020 字节，展开 30,226,227 字节、65 个普通文件，无软／硬链接。SHA256 为 553643c35e6e6686a18c62024bce5238a6226d24b01a175687265e96cbc70014。
- 来源 lfdevs/mesa-for-android-container 提交 406c855703729224ee9eb2cbe9334f687167f99d，Mesa 27.0.0-devel，ARM64 GLIBC，最低 GLIBC 2.38；禁用 LLVM，启用 GLX、EGL、GLVND。
- Turnip ICD 独立选择。私有公共依赖、许可证、构建信息和逐文件摘要随包提供；native libxcb 使用 Termux X11 套接字路径，PRoot 使用标准 Linux libxcb。
- 组件已发布至 jiaxinchen-max/termux-app-packages 的 wine-zink-20261222-r1 开发版 release，匿名完整 GET 返回 200，大小和 SHA256 相符。发布不覆盖其他组件。
- 组件库 catalog-v1.json、repository/index-v1.json 各从 67 增至 68 项，提交 e64f473 已推送 main，公开 raw 索引已核验。App 内置索引从 82 增至 83 项；除生成时间和新增 Zink 条目外，原有条目保持一致。
- 最终 APK 保留 termux-app_apt-android-7-debug_arm64-v8a.apk，54,477,077 字节（约 52 MiB），SHA256 458c464529cbae8de58d61ad7eb7e25585c88203c7d2c366cda1aecdb060a00c。签名正常，无 testOnly，十个打包脚本／索引与作用域源码一致。X11 原生库复用已核验基线（99951e096974d753be4a34a5cbbe995436b61a0d28f8fe074be509b445a753ae），未混入原有原生修改。
- APK 下载服务完整 GET 的 Content-Type 为 application/vnd.android.package-archive，附件文件名保持原名，大小和 SHA256 相符。平台代理未登录请求返回 401，不能宣称匿名公开下载验证通过；同步 artifacts 安装包供用户下载、手动安装。

## 实际验证

Java 聚焦回归 45 项，41 通过、4 项因缺少外部 VirGL/WineD3D 资源跳过；真实 Zink 归档安装、取消、重试和发布失败恢复测试实际通过。新增正式索引测试验证精确大小、SHA256、两后端候选和 Zink/Turnip 身份区分。Python／shell 共 79 项通过。

小米11（M2102K1C，Android 13，Adreno 660）在真实 Termux 应用上下文执行，不用 adb run-as 的 SELinux 上下文替代应用结果。

| 后端 | Turnip v6.5 | Turnip v6.6 |
| --- | --- | --- |
| glibc Wine 10 + Box64 0.4.4 | PE32/PE64 WGL、WineD3D 全部通过 | PE32/PE64 WGL、WineD3D 全部通过 |
| PRoot Wine 10 + Box64 0.4.4 | PE32/PE64 WGL、WineD3D 全部通过 | PE32/PE64 WGL、WineD3D 全部通过 |
| ARM64 Hangover 11.16 | PE32/PE64 WGL、WineD3D 全部通过 | PE32/PE64 WGL、WineD3D 全部通过 |

合计 24 个 Windows 样例均呈现 12 帧并正常退出，WGL renderer 为 Zink / Turnip Adreno 660，实际 Mesa 为 27.0.0-devel；不同 ABI 报告 OpenGL 4.3 或 4.6，不统一宣称 4.6。Hangover v6.5 去掉所有外部 Wine／Box64 绑定仍通过。原生 GLX、实际发布脚本的载荷校验、启用和有限时硬件探测均通过。

## 审查与工作区隔离

审查覆盖身份与保存、内嵌菜单、下载提取和原子发布、PRoot 精确绑定、运行占用保护、环境清理、Box64／Hangover 架构分离、私有 GLX/EGL 依赖、探测超时与所有权清理、构建制包来源，以及发布后的索引和聚焦测试。未新增旧数据迁移、旧目录／字段兼容或历史版本回退。

15 个预先修改的受跟踪文件在排除本变更后与原始摘要一致。构建和提交使用同一作用域覆盖层，排除既有控制器行和已有原生工作；不使用 git add .。

## 未验证与验收边界

未安装新 APK，横竖屏新菜单、有／无桌面的实际游戏及 Proton 两后端设备执行尚未验证。样例结果不代表任意游戏兼容。按用户要求已退出小米11 App 并熄屏，本轮不重新唤醒。仓库缺少 Harness 引导、严格门禁、OpenSpec CLI 与基线产品规格，严格门禁为 Unavailable。产品文档一致性和最终验收保持 Pending，未归档。
