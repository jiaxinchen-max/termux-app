> 历史记录：此前整体禁止 Hangover 使用 x64 DXVK 的判断已由 `complete-hangover-dxvk-readiness` 修正；此文件其余内容保留原轮次证据，不代表本轮验证。

# 验证记录

- 基线：018b2ad0daa430fde10d684cc998019fdb986262，与修复开始时 origin/master-x11-submodule-tmp 一致。
- 聚焦 Java：108 条通过，0 失败、0 跳过；覆盖真实原始归档提取、版本选择、冻结绑定、准备就绪、Hangover/Box64 架构与启动命令。其中原聚焦套件 106 条、补充 GameRuntimeBackendTest 后端回归 2 条，均已通过；详见 java-results.json 与 backend-regression-results.json。
- Python/shell：19 条通过；检查 ICD guest 路径、环境清理、错误 ELF/API、receipt 哈希、符号链接、选错版本、guest loader 参数以及 Hangover 设置命令。
- 原始资源：6 个 SHA256 与内置索引一致；生产提取器处理全部归档，提取 ARM64 驱动且保留原嵌套 7z 字节。既有 15 个 OpenGL 资源提取回归同时通过。
- 真机/模拟器：6×2 次 guest loader --list 全部成功。小米 11 的 6 个驱动在 Ubuntu PRoot 内均实际枚举 Turnip Adreno 660；没有以宿主 glibc 探针替代 proot。
- Hangover 实机二进制：winex11、win32u、winevulkan Unix 模块均 AArch64；保留 libvulkan 与 Xlib Vulkan 调用符号。
- APK：assembleDebug 成功，沿用文件名，testOnly=false，与 Gradle 输出相同 signer、16KiB 对齐，压缩整理前后应用载荷逐字节一致。未安装到设备。
- 设备测试只使用自有临时目录；探针文件已清理，未修改用户游戏容器或 prefix。
- git diff --check 与改动 shell 语法校验通过。

## 限制

本轮没有安装候选 APK；新菜单实际点击、X11 surface、Wine 游戏完整渲染/声音仍待用户手动安装验收。小米 11 测试时没有运行中的 X11 socket，未声称 GLX/Zink 游戏画面已通过。

OpenSpec CLI 与仓库 Harness 脚本缺失，严格门禁 Unavailable，未伪记为通过。原生 X11 产物复用；没有修改已有脏 native 子模块。产品知识一致性 Pending，未写入 canonical 文档、归档、发布组件或推送。
