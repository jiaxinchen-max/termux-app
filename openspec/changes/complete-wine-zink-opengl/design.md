# Wine Zink / OpenGL 接入设计

## 一、现状与依据

1. native_runtime_components.sh 的 Turnip 分支只生成当前 prefix 的 Vulkan ICD，并清除 GALLIUM_DRIVER、BOX64_LIBGL 和私有 GL 库路径；VirGL 分支才明确选择 libGL。
2. proot_turnip_runtime.sh 设置 GALLIUM_DRIVER=zink 与 MESA_LOADER_DRIVER_OVERRIDE=zink，但依赖与身份检查围绕 ARM64 Vulkan ICD；缺少 Zink 组件选择和真实 OpenGL 探测。
3. GameRuntimeOptionsView 的图形菜单只有 Turnip、VirGL 及 PRoot LLVMpipe。OpenGLComponents 与 OpenGLComponentExtractor 当前处理 WineD3D、VirGL 客户端和服务端，不处理独立 Zink。
4. PRoot 根文件系统资源清单记录 Mesa OpenGL 相关包，但清单和环境变量不能代替 Wine 内 WGL 创建结果。既有图形拆包脚本也没有发布独立 Zink 候选。
5. 既有 change-local 规格用于理解当前能力；其中要求兼容旧数据的条款不适用于本次。当前 AGENTS.md 明确禁止新增历史兼容。基线 specs 与能力文档尚不存在。

## 二、配置和菜单

沿用运行参数内嵌页面，不新起 Activity、不引入模式弹窗：

运行参数 → 通用 → 图形驱动 → Turnip / Zink

- Vulkan 驱动（Turnip）：复用现有版本候选与维护流程。
- OpenGL（Zink）：仅 Vulkan／经验证的 Zink 版本。

graphicsDriver 继续保存精确 Turnip ID。新增受控配置键 GAMES_ZINK_COMPONENT_ID，值为精确 Zink ID 或明确的 disabled；领域访问器、保存校验、准备摘要和启动输入统一解释，不作为任意环境命令执行。新配置的 Turnip 预设选择经过验证的 Zink 默认版本；新建、编辑保存、重复打开和切换后端均按当前契约生成完整选择。缺少必要选择时提示重新保存／准备，不读取旧别名或猜测旧目录，不进行数据迁移。

选择 VirGL 或显式 LLVMpipe 时不得应用 Zink 私有库与状态；选择仅 Vulkan 时不安装或探测 Zink，不改变 DXVK / VKD3D 的 Vulkan 链路。启用 Zink 时无论 Direct3D 层是否为 WineD3D，都允许游戏实际使用 OpenGL；不能以选择 DXVK 为由禁用游戏的原生 OpenGL。

独立 WineD3D 的 Windows DLL 架构约束保持有效；Hangover 的内置 ARM64 / ARM64EC 路径不可套用普通 x86-64 Wine 的 Unix 模块。该功能不扩展未经验证的独立 WineD3D DLL 支持范围。

## 三、资源、ABI 与版本

新增明确的 Zink 客户端角色和精确版本目录。候选可以来自可追溯的上游 Mesa 构建或本项目可复现构建，实施时固定真实来源、提交／版本、构建选项、许可证、文件名、大小、SHA256 与目标 ABI。先核验候选载荷，再登记正式索引；不得用未发布 URL 或未经核验的包占位。

首批交付必须为每条目标后端提供至少一套通过验收的 Zink 库组合，不能只发布菜单或只复用已有环境变量。优先复用实际验证可用的资源；若现有包不满足目标 GLIBC、GLX 或 WGL 路径，就按对应环境构建。开发版保留 devel 等标识，不伪装成稳定版。不承诺任意 Zink 与任意 Turnip 均能搭配。

glibc Wine 的 ARM64 Mesa 客户端由 Box64 的原生 OpenGL 包装使用；Hangover 使用 guest 原生 ARM64 客户端；普通 PRoot Wine 的 x86-64 Unix 调用经过所选 Box64 包装。Windows PE32 / PE64 与 Unix ELF 位数分开判断，不能从 Windows 游戏位数推导要复制同位数 Unix 库。若某版本需要额外 Unix ABI，必须显式提供和验证，不隐式套用 ARM64 包。

同一 ARM64 归档只有在两种 GLIBC 环境的符号版本、动态加载器、完整依赖和实际加载验证均通过后才允许复用；否则使用后端明确区分的组件身份与构建。Android/Bionic 的 mesa 不能直接当作 glibc Zink 客户端。

载荷按真实构建登记 libGL／GLVND、GLX、Gallium Zink、libglapi／私有依赖以及必要 DRI 路径；Mesa 版本可能将 Zink 集成在 libgallium 中，不能硬编码必须存在 zink_dri.so。以该包的封闭清单验证。DT_RPATH、RUNPATH、SONAME、GLIBC 符号、NEEDED 与 dlopen 驱动模块共同纳入检查。

## 四、安装、存储与维护

复用现有组件下载、受控格式提取、取消和原子发布机制。保存规范化布局与可追溯收据，拒绝路径逃逸、链接越界、错误 ABI、截断文件及不完整的驱动依赖。glibc 基础安装按需补齐所需公共依赖；PRoot 最小根不假设有 apt / dpkg，也不在启动时交互安装包。

不可变安装源沿用组件 ID／修订／摘要目录；glibc 运行副本位于 $PREFIX/glibc/components/<zink-id>/，PRoot 绑定到 /opt/games-runtime/<zink-id>/。Zink 与 Turnip 分开绑定和记录身份，不覆盖 guest /usr 或全局 libGL。准备配方必须包含所选 Zink 的精确身份、依赖和必要诊断工具，配置变化后正确重新准备。

安装 A、B 后可分别选择与维护。失败或取消保留当前有效安装，重试从干净 staging 开始，不留下假安装状态。显式重装刷新当前组件绑定；卸载清理其安装源、运行副本、收据和拥有的缓存，保留其他 ID 及 Wine prefix。运行中使用的版本不能被维护操作删除。这里的失败恢复只针对本次操作，不是旧数据兼容。

## 五、启动库加载

glibc 启动同时配置所选 ARM64 客户端的 loader library-path、需要的 DRI／GLVND 路径及 Box64 OpenGL 映射；不得仍加载全局 VirGL 或其他 Mesa 私有 libglapi。Turnip ICD 继续指向本配置所选版本，Zink 使用该 ICD 创建 Vulkan 设备。

PRoot 冻结 Zink 独立绑定，使用 guest 路径和 guest ARM64 loader 验证依赖。Box64 Wine 走对应原生 OpenGL 包装；Hangover 不附加 Box64 或 BOX64_LIBGL，使用其原生 ARM64 WGL / OpenGL 路径。不能复用别的 Wine 的 winex11、opengl32 Unix 模块来伪造支持。

所有链路在启动前按选择清理受管理的 VirGL、Zink、软件渲染及私有库变量，再设置唯一选择；仅作用于 Wine 子进程，不污染 Bionic 服务、解压工具或宿主包管理器。VirGL ↔ Zink、Zink A ↔ B、Zink ↔ 仅 Vulkan 以及两个后端切换都不得串库。

## 六、Wine 能力与真实渲染探测

准备时核验最终 Wine / Proton 的实际 OpenGL / WGL 构建能力与同包 Unix 模块，不以存在 opengl32.dll、winex11.drv 或 libGL 文件作为成功依据。确认缺少支持时修正对应组件构建、验证并形成候选；组件发布仍遵守单独授权边界。

启用 Zink 后，X11 就绪再在相同 loader、库路径、ICD 下创建真实 GLX 上下文，记录 vendor、renderer、OpenGL 版本以及客户端、Turnip、Wine 和 translator 的精确身份。硬件模式必须识别到 Zink 与实际目标 GPU，并拒绝 llvmpipe、lavapipe、softpipe 等意外软件路径，不能仅检查 renderer 包含 zink。

宿主／guest 原生 GL 探测通过后仍需使用对应 Wine 执行 Windows OpenGL 样例：PE32 与 PE64（按 Wine 实际支持 ABI）创建 WGL 上下文、交换帧并退出。直接 OpenGL 样例是主要验收；另用 WineD3D OpenGL 后端样例验证 D3D → OpenGL 路径。记录实际游戏结果，样例通过不能写成所有老游戏已修复。

探测设定超时，失败提供组件缺失、动态库依赖、Wine WGL 缺失、上下文创建、软件渲染或进程退出等具体阶段。诊断走既有安装／准备／启动日志，并纳入已有日志导出。只清理当前探测和会话拥有的进程／临时文件，不修改输入、控制器或 X11 原生实现。

## 七、边界与风险管理

Activity 仅处理内嵌菜单与当前配置；Service 继续管理异步准备／运行任务；组件安装器负责资源校验及原子发布；shell 负责精确库环境、真实探测和退出清理；X11 复用既有会话服务。存储权限、网络协议、输入事件和用户游戏文件均无需改变。

可能涉及的风险路径为组件身份／索引、提取与发布、PRoot 绑定、Wine 构建／制包、启动脚本和任务日志。仓库保护策略文件缺失，policy id 记录为 Unavailable，不伪造路径审批。当前仅修改规划；实施确认须覆盖上述已列范围，额外涉及权限、签名、全局库覆盖或 X11 原生修改时重新说明影响。

回滚只撤销本变更实现与候选登记，不执行用户数据迁移或运行期回退。组件安装原子性负责中断安全。远端资产变更应保留可审计清单并在单独发布授权后执行；不删除未拥有资源。

## 八、验证与交付

覆盖：菜单与状态持久化；Zink / Turnip 独立选择；ABI／依赖／归档错误与取消；安装／重装／卸载；两后端私有路径；Hangover 原生执行；图形模式切换；纯 Vulkan 不依赖 Zink；原生 GL、Wine WGL、WineD3D 与实际游戏的分层结果。

先跑聚焦 Java／Python／shell 回归，再构建 APK，校验原文件名、正常签名及无 testOnly。设备优先使用小米11验证 Adreno / KGSL，覆盖 glibc Wine、PRoot Wine 和 Hangover，横竖屏菜单及有／无桌面路径均需记录；不可用的设备或组合标为未验证，不以模拟器软件渲染证明硬件通过。APK 由用户手动安装。

当前仅做规划，未执行本变更测试、制包或设备验收。Harness / OpenSpec 工具缺失，严格门禁状态为 Unavailable，最终产品文档一致性和归档仍待用户验收。
