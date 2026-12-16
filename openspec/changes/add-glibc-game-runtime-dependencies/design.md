# glibc 游戏运行依赖安装设计

## 当前实现与缺口

`install_termux_glibc_runtime.sh` 已按两次索引更新、glibc 仓库、基础工具、X11/字体和 locale 的顺序安装与验证。现有网络流程未安装现场补齐的四个包。`TermuxRuntimeComponentProbe` 的 termux-glibc 分支与 `RuntimeEnvironmentStatus.glibcState()` 也未核验它们。

## 依赖与文件映射

| 直接依赖 | glibc/lib 下的核验文件 | 用途 |
| --- | --- | --- |
| vulkan-icd-loader-glibc | libvulkan.so、libvulkan.so.1 | 为 Wine/图形驱动提供 Vulkan loader |
| libxshmfence-glibc | libxshmfence.so.1 | 图形驱动依赖的 X11 同步库 |
| libpulse-glibc | libpulse.so.0 | Wine/Box64 到宿主 PulseAudio 的客户端 |
| alsa-lib-glibc | libasound.so.2 | Wine/Box64 的 ALSA 客户端依赖 |

上述包名与文件路径已由小米 11 的 dpkg 安装记录、包文件清单验证。只加入直接依赖，由包管理器安装 dbus、编解码等传递依赖。不另启 PulseAudio，不替换既有 Android 输出服务。补齐 ALSA 库不表示自动完成任意 ALSA 路由配置。

## 安装与校验

在现有 glibc/X11 网络依赖阶段加入四个包，复用 `run` 的日志与退出码处理。包命令失败立即发布 FAILED。成功后、locale 处理前，逐一核验上述五个文件为非空普通文件。跟随合法官方符号链接，断链视为缺失；不接受目录和空文件，不通过手工创建链接模拟安装成功。失败日志指出缺少或无效的库文件，不发布 SUCCEEDED。

宿主组件探针对同样五个库使用既有非空文件语义。运行环境状态保留原有基础标记判定：完全没有基础安装仍为 NOT_READY；有基础但缺新增依赖为 INCOMPLETE；全部既有前提及新增库满足才为 READY。旧用户通过既有网络安装入口补齐，不在启动或状态查询时联网安装。

## 工程边界

| 边界 | 处理 |
| --- | --- |
| Activity、界面 | 复用现有就绪状态显示与安装入口，不新增控件 |
| Service、任务 | 沿用安装任务及 SUCCEEDED/FAILED，不操作运行中游戏 |
| Shell | 仅修改 glibc 核心网络安装脚本，不修改游戏启动脚本 |
| X11、输入、音频服务 | 不修改服务生命周期、端口、图形选择和输入行为 |
| 存储 | 由官方包管理器管理 glibc 路径，不移动 prefix、存档和游戏文件 |
| 组件下载 | 既有 Termux glibc 仓库，未新增 HTTP 产品接口或外部资产 |
| 产品知识 | 验收后记录核心运行依赖及旧安装补齐行为，当前 Pending |

## 验证

扩展现有生产脚本执行测试，覆盖每个包失败、每个核验库缺失/空文件/目录/断链、合法符号链接与完整成功。验证失败不继续 locale 或发布成功；保留原有索引、工具和 locale 回归。

扩展宿主能力与界面状态单测，覆盖五个文件的缺失/损坏及补齐恢复，并更新受影响测试夹具；验证两端一致。运行相关 JVM 测试、Shell 语法检查和 Android Java 编译。测试临时文件统一使用项目 build/agent-tmp。设备实际补包后恢复声音是依赖选择证据，不能冒充修改后 APK 首次网络安装验收；设备安装另行授权。

## 受保护路径、风险与回滚

本方案明确包含 `termux-ui/src/main/assets/local-games/install_termux_glibc_runtime.sh` 安装资产脚本，其影响是新增官方 glibc 包与更严格的就绪检查。当前 policy inventory 缺失，不能虚构 policy id；本方案的人工确认须覆盖此脚本及两个只读探针。验证采用隔离包管理器夹具，不在测试中执行真实安装。回滚仅撤销本 change 代码，保留已安装包，不自动卸载或改变运行中游戏。
