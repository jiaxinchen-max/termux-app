# 离线组件包适配交付状态

用户“适配”授权范围内实现完成。设置→核心组件→离线组件包，通过 SAF 选择当前格式 7z 或 ZIP/ZIP64，私有快照、宿主索引交叉验证、全部载荷流式校验后确认安装。支持前台进度、首错停止、取消、保留成功项、内容指纹验证后重试、中断恢复及定向清理；无网络回退。批量安装与宿主激活分离，不改游戏配置或创建容器。

全部 85 个原始组件未去重、未重打。实际 1,973,413,789 字节实心 7z 已在编译机用本次 Java 解码代码及原生 7z 完整验证，85 项载荷共 2,017,210,496 字节，逐项 SHA-256 通过；Java 堆限制 128 MiB，256 MiB 字典在原生子进程中。未将全量包拉回本地。

60 项 Java 聚焦回归、5 项 Python 工具测试通过，包含真实实心 7z、ZIP64、损坏/越界、无下载和无激活、部分成功重试、损坏文件重装、取消/中断、系统文件锁、横竖屏设置入口、离线 PRoot 镜像复用。APK 本地 assembleDebug 成功，原名原签名、无 testOnly；238 个 assets 及 6 个 native 文件与前包逐字节相同。大小 55513251 字节，比前包增加 32768 字节；SHA-256 `2866a12963ae2dd87b69aee4384b25dfa2a9f6e000c29290971f5a18d8d0cf0f`。

本包覆盖 APK 固化运行索引，不含独立 IDE、apt/npm 和 Termux 基础解压工具。缺少工具时明确停止，不自动联网安装。空间预算覆盖快照、全部原始归档和当前项预留，但最终展开量仍须逐项检查。

APK：`/home/user/workspace/artifacts/add-offline-component-bundle-install/termux-app_apt-android-7-debug_arm64-v8a.apk`。真机需用户手动安装，断网代表组件安装、GLIBC/普通 PRoot/Hangover 实际启动及后台恢复 Pending。直接代码自审无未解决 MUST_FIX。Harness 基础设施及 OpenSpec CLI 缺失，strict gate Unavailable。未提交推送、外部发布、自动设备安装或归档；产品文档一致性等待用户验收。
