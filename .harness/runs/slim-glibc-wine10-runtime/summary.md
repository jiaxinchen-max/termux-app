# GLIBC Wine 10 精简与发布交付

用户已批准精简方案，并明确追加授权“直接发布到组件库，然后更新app”。Wine 10 正式包从 311,828,080 字节降到 58,091,256 字节（-81.37%），展开从 1,542,815,227 降为 441,821,336 字节。移除开发头文件、PE 调试信息与 COFF 开发符号，保留全部双架构运行模块、图形、声音、字体、主题、文件管理器及许可证，没有去重。最终文件名、组件 ID、安装根和 URL 不变。

Wine v3 与 prefix v4 已原地发布，两份组件库索引同一提交启用；两份资产均完整匿名下载，核对魔数、大小、SHA256。原始包先备份核验，临时上传资源已清理。当前发布清单与说明单独更新，历史来源记录保留；组件库当前提交为 `74de728b47b268fad62f417df7f07722453b54cc`。

App 正式索引、内置 bundle 与 prefix 构建输入同步。51 项 Python 回归、1,509 个 PE 保留内容及独立校验和、完整归档与生产 prefix 恢复已通过；本轮 27 项 Java 回归全部通过。本地 assembleDebug 成功，交付 APK 55,529,730 字节，原文件名和签名，无 testOnly。整理 APK 压缩格式保留全部 2,754 项有效内容；新索引及 bundle 与源码逐字节匹配。公开下载链接完整 GET 核对 MIME、ZIP 魔数、大小和 SHA256 通过。

小米11此前大文件传输超时，本轮没有安装 APK 或执行精简 Wine 的任何设备运行测试；双架构启动、Vulkan/OpenGL、目标游戏与声音仍未验证。缺少 Harness 引导文件与 strict-run，状态仍为 Unavailable。此前 APK 交付时尚未重建旧离线全量恢复包；本次编译机重打包结果见下。

安装本轮 APK 后，对 GLIBC Wine 10 执行组件重装才能替换已有的大包；当前 WineComponentCleanup 会同时清理对应环境资源和 prefix，后续按新索引准备。设备由用户手动安装。App 仓库未暂存、提交或推送，7 个既有 dirty X11 子模块未还原或推送；产品文档最终一致性与归档仍待用户验收及单独授权。

APK 下载：https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/91962ae4fa1442088241bff4120383b2.apk

APK SHA256：`0dc4f64fe14cfcdd38279d309dda667554ee8ccb9d44b1e07bd888f3464e6f00`

## 编译机离线恢复包重打包（2026-12-24）

按用户“编译机上的组件库清理掉重新打包一下”授权，使用当前 APK 索引重建完整 85 项运行组件包。仅 Wine 10 更新为 v3（58,091,256 字节）及 prefix 更新为 v4；其余 83 项重新校验后复用。清除旧 Wine/prefix 缓存，所有载荷原样保留，无去重或内部归档重打。

最终路径：`120.24.191.156:6013:/home/builder/offline-components/20261224/termux-components-offline-all-20261224.7z`。LZMA2 实心 7z、256 MiB 字典；大小 1,719,540,220 字节，比旧包减少 253,873,569 字节（12.86%）。SHA256：`87eb5826a86a3cf029d694efc2e97510a1ae8d3822aad445f78ead0814ada48b`。

85 项下载缓存、ZIP 中转校验、7z 完整解包逐项 SHA256 及当前 App 生产 Java 读取器恢复全部通过。读取器 JAR 中 59 个生产类与当前 APK 编译输出逐字节一致；`VERIFIED components=85 payloadBytes=1763469946`，退出码 0。最终缓存恰好对应当前索引，ZIP 中转包、压缩探针及验证临时目录已清理，无 `.part`，全部任务锁已释放。原生组件/游戏设备运行没有新增验证；Harness strict gate 仍为 Unavailable。

证据：`offline-repack-verification.json`。没有新增 APK、提交推送或设备安装。
