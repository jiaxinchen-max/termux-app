# Wine Vulkan 与新版 Turnip 的实现设计

## 已核实的加载链

游戏 D3D9 → DXVK 2.3 → Wine Vulkan/Winex11 → Box64 包装的 glibc Vulkan loader → 所选 Turnip ICD → KGSL/Adreno 660 → Termux:X11。

`native_runtime_components.sh` 按配置选择驱动，向 prefix 的 `termux-boxmeta/turnip-icd.json` 写入绝对组件路径，并同时设置 `VK_DRIVER_FILES`、`VK_ICD_FILENAMES`。当前 JSON 固定 `api_version=1.3.255`。修改此数字不会增加实际设备特性。

Wine 10.0 图形模块的设备/远端成品摘要均为 `a25478b3e7b21444db0e9a1cc8ba0386c5976408de99c68fa87fd6222439edf4`。远端源码按 `SONAME_LIBVULKAN` 编译真实或空实现，configure 检查 loader 的 `vkGetInstanceProcAddr` 与 SONAME。现存历史脚本没有 `--with-vulkan` 强制条件；原 configure 日志未找到，不能断言当时缺失的具体开发包或仅凭旧 header 版本解释构建缺陷。

## 一、Wine 重建与发布前检查

以 6013 上 `/home/builder/wine-glibc-build/` 的 Wine 10.0 原始源码和补丁为输入，在新的 `idap-wine-vulkan-<run-id>` 工作目录重建，保持 Ubuntu 18.04 的 Unix ABI 基线、WoW64 布局、既有 Termux 路径和内存补丁。核验源码与补丁摘要，保存编译器版本、配置参数及构建日志。不能直接运行会删除既有 BUILD_DIR 的历史脚本。

构建显式使用 `--with-vulkan`，验证参与最终包的构建目录 `config.h` 确实定义 `SONAME_LIBVULKAN="libvulkan.so.1"`，并检查实际 `winex11.so`、`winevulkan.so`、32/64 位 PE 模块及导出/导入关系。不能以出现 `winevulkan.dll` 文件作为启用证据，也不能混用 Wine 9.3 的图形 DLL。依赖开发文件只放新 sysroot 或构建目录，不用全局 apt 升级修复共享环境。

打包前检查 x86_64 Unix ELF、i386/x86_64 PE、完整 WoW64 文件集、GLIBC 符号需求及 Box64 兼容性。候选完整包通过已有 custom Wine 导入流程验证，正式目录准备 `glibc_wine_10.0` 新 revision，不覆盖旧下载资产，不更改 prefix 的 Wine ID。正式网络索引只有在获得发布授权、真实资产下载及摘要验证后才能启用；未发布时保留候选包和待发布索引，不能把不可下载的地址写成已就绪组件。

## 二、Turnip 交叉构建

固定 `lfdevs/mesa-for-android-container@406c855703729224ee9eb2cbe9334f687167f99d`（27.0.0-devel 发布标签），记录源码、许可证、所用补丁、Meson 参数、工具链与依赖摘要。该提交已经核验具有 `freedreno-kmds=kgsl`、X11 WSI 和 Vulkan 1.4 ICD 生成逻辑。不能用 main 分支替代：当前 main 的 VERSION 与该发布标签不同。

在指定远端的新目录使用 Linux/AArch64/glibc 目标 sysroot，启用 Turnip、KGSL 和 X11；禁用不需要的 Gallium、LLVM、媒体及其他 GPU 后端以减少依赖。编译器、pkg-config、链接器搜索严格指向目标 sysroot，避免混入 x86_64 或 Bionic 库。6013 已登录；6022/7022 从当前环境直连超时。6013 保存有可读的 Debian 13 交叉构建 rootfs 和 GCC 14 AArch64 工具链；只在确认其可用于隔离交叉构建后使用，不改既有 rootfs。若缺依赖，仅在新的可写 overlay/sysroot 准备，不能改宿主共享包或启动本地替代容器。

建立独立目录项 `native-turnip-mesa-27.0.0-20261129-r1`。包至少包含驱动、对应 ICD 模板、版本/源码/目标 libc/内核后端元数据和许可证。构建阶段枚举所有 DT_NEEDED、GLIBC/GLIBCXX 版本及 RPATH/RUNPATH：已由 glibc 核心提供的库明确列为前置依赖；新增依赖优先通过官方 glibc 包管理器补齐，必要的私有库仅在组件目录内按明确白名单打包和加载。禁止捆绑另一套 libc、动态加载器或全局覆盖 `glibc/lib`。无法满足依赖时安装/启动报告不兼容，不静默使用旧驱动。

现有 custom Turnip 导入只保留单个 `.so`，不能假设打包更多依赖就会自动安装。候选优先构建成使用已声明 glibc 依赖的单驱动包；如确需私有依赖，须在本批准范围内同步扩展导入、收据校验和组件专用加载路径，拒绝 Bionic/错误架构及缺失依赖，而不是丢弃依赖后报告成功。

## 三、运行时选择与版本协商

- 在 `GlibcTermuxBoxBackend` 和 shell 的明确白名单中注册新 ID，保持旧 ID 的 `.7z` 加载方式；新目录项通过既有安全安装和运行时激活流程映射到独立组件目录。
- 新包携带的 ICD 元数据只接受明确 schema、限定的 API 版本格式和组件内驱动路径，禁止任意环境指令。最终 ICD 路径由启动脚本生成，不能照搬上游构建机绝对路径。
- 旧驱动保留既有 API 元数据兼容值；新驱动使用自身经过验证的元数据。日志同时记录 Wine、loader、驱动组件与真实 Vulkan/DXVK 设备信息。loader 目前为 1.3.301；是否能协商更高版本须实测，目标首先是满足既有 DXVK 2.3，不能因 ICD 标注 1.4 就宣称当前完整链路支持 1.4。
- 失效收据、库依赖失败、无 Vulkan Wine 和不支持的设备分别报告阶段与错误。不能为了通过预检修改用户文件或强制选用全局驱动。
- 首轮不改 DXVK，避免同时引入 Wine/DXVK 版本要求变化。若同场景仍黑地板，保存结果继续定位着色器、深度格式、游戏设置和已知修复；此时不能把该游戏问题标为已解决。

## 四、验证顺序

1. 隔离执行生产选择/安装脚本，验证新旧驱动映射、依赖失败、ICD 元数据、收据和失败不激活；补齐真实边界测试，不仅断言源码字符串。
2. 复核远端成品 ELF/PE、Vulkan 配置和依赖闭包；在设备独立目录用 glibc loader 运行候选 Vulkan 探针，实际创建 instance、枚举 Adreno 660 并创建 X11 surface/交换链。
3. 使用新建 Wine 测试 prefix 和完整候选 Wine 跑最小 Vulkan/D3D9 程序，证明 Wine 10.0 的真实桥接路径恢复，保存 loader 和 DXVK 日志；不修改原 prefix。
4. 经本方案确认授权的候选组件侧载和测试，停止测试启动的进程；测试前记录游戏配置和 prefix，涉及写入先备份。先 Wine 9.3+旧驱动作为基线，再 Wine 9.3+新驱动观察图形差异，最后候选 Wine 10.0+新驱动。相同存档、分辨率、视角与设置下截图；检验地板、光照、画面稳定、鼠标点击和声音，切回 Mesa24.1 验证版本切换。
5. 运行相关 JVM 单测、shell 语法检查、Android Java 编译和 arm64 APK 组装/签名与资产核对。当前已知 X11 原生构建限制若仍存在必须单独报告，复用旧原生库不等于全量原生源码构建通过。

所有中间文件写项目 `build/agent-tmp/wine-vulkan-upgrade/` 或远端新工作目录，构建产生的临时文件也指向各自 build 目录；不使用 `/tmp`。凭据只在本次连接内存中使用，不存入源码、日志或构建清单。用户交付包和 APK 放 `artifacts/`，构建证据留在仓库 build/ledger。

## 工程边界、保护路径与版本切换

| 边界 | 处理 |
| --- | --- |
| Activity/UI | 复用已有驱动和 Wine 版本选择，不新增常驻说明；新项显示真实 Mesa 版本 |
| Service/任务 | 沿用下载、验证、激活和启动状态，不中断用户未授权的运行任务 |
| shell | 修改明确的 Native 组件选择、加载、诊断；仅必要时补依赖安装/探针 |
| X11/输入/音频 | 不修改 X11 服务器源码或输入音频协议；设备测试覆盖回归 |
| 存储 | 新组件隔离、候选 prefix 独立，保留游戏、旧组件和存档 |
| 下载 | 继续验证大小、摘要与安全解包；新资产真实可下载后才进入正式索引 |
| 文档 | 无 HTTP API 变化；产品兼容性文档验收后更新，一致性 Pending |

待实现可能涉及：`termux-ui/scripts/` 下新增构建/验证配方；`native_runtime_components.sh`、`start_termux_box_game.sh`、`install_custom_glibc_wine_component.sh` 的 Native 范围；`GlibcTermuxBoxBackend`、`RuntimeProfilePresets`、组件激活/探针；`termux-app-packages/index-v1.json`；必要时 `install_termux_glibc_runtime.sh` 与一致探针、相关测试。未发现可用 protected-path policy，不能虚构 policy id；规划确认须明确包含这些安装/启动脚本和索引，超出此范围先补方案。

风险为开发版驱动回归、依赖或 Box64 包装差异、Wine/游戏行为变化。用户确认不考虑回退；本变更不新增备份、自动恢复或专门的回退操作，只保留常规版本选择能力并保护 prefix。新默认驱动仅在设备验证通过、资产发布有效后启用。任何未完成的设备、网络安装、全量构建或严格门禁都保持未验证状态。
