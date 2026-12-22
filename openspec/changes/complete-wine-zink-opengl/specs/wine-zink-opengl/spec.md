# Wine 的 Zink / OpenGL 支持

## ADDED Requirements

### Requirement: OpenGL 与 Vulkan 的选择分别表达

系统必须在现有内嵌多级菜单中分别表达 Turnip 的 Vulkan 驱动版本和 Zink 的 OpenGL 实现版本，显示真实安装状态，保存精确组件身份。新建 Turnip 配置使用经过验证的 Zink 默认值，并允许用户显式选择仅 Vulkan。

#### Scenario: 重新进入配置
- **WHEN** 用户保存指定 Zink 与 Turnip 版本并重新打开编辑页
- **THEN** 两个版本分别保持原选择，菜单状态与实际安装一致，不新起版本选择 Activity。

#### Scenario: 纯 Vulkan 配置
- **WHEN** 用户明确选择仅 Vulkan 并使用 DXVK / VKD3D
- **THEN** 准备与启动不得要求 Zink，也不得执行 Zink 探测；界面不宣称此配置提供 OpenGL 加速。

#### Scenario: Direct3D 层与原生 OpenGL 并用
- **WHEN** 配置启用 Zink，同时选择 DXVK / VKD3D
- **THEN** Direct3D 层直接走 Vulkan，游戏的原生 OpenGL 调用仍可走 Zink，不能因为选择 DXVK 而禁用 Zink。

### Requirement: 组件具备可验证的 ABI 与依赖闭包

系统必须使用来源、版本、许可证、大小和摘要明确的 Zink 组件，校验目标 ABI、GLIBC 符号、静态与动态加载依赖以及真实驱动模块布局，不以文件名或环境变量断言支持。

#### Scenario: 错误或不完整载荷
- **WHEN** 候选为 Bionic、错误架构、过高 GLIBC 需求或缺少 GLX / Gallium 依赖
- **THEN** 安装或准备明确失败，保留具体缺件与加载原因，不登记已就绪，不加载另一个版本。

#### Scenario: 两后端共用资源
- **WHEN** 计划用同一归档供 glibc 与 PRoot 使用
- **THEN** 必须先证明两个环境的 ABI、依赖闭包和实际加载均满足要求，否则分别提供对应资源。

### Requirement: 安装版本可以共存和独立维护

系统必须为每个 Zink 组件保存独立安装目录、受控收据与运行引用，下载提取具备边界校验、取消、原子发布和失败重试。

#### Scenario: 重装或卸载单一版本
- **WHEN** 用户维护版本 A，设备同时安装版本 B
- **THEN** 只处理 A 拥有的安装源、运行副本、收据、缓存与绑定，不修改 B、Wine prefix 或全局 Mesa；运行中占用须先提示停止。

#### Scenario: 安装被取消
- **WHEN** 解压、校验或发布前收到取消或发生错误
- **THEN** 清理当前 staging，保留先前有效安装，显示真实状态，下次可以重试。

### Requirement: 各 Wine 架构实际加载选定 Zink

系统必须分别实现 glibc Box64、PRoot Box64 与 Hangover 的真实 OpenGL 加载路径；Turnip 与 Zink 分别指向当前所选组件，不覆盖全局 Mesa 或 guest /usr。

#### Scenario: glibc 或 PRoot 普通 Wine
- **WHEN** 使用 Box64 Wine / Proton 启动直接调用 OpenGL 的游戏
- **THEN** 使用对应 ARM64 客户端与所选 Box64 包装链路，Windows 位数与 Unix 库架构分别校验，实际依赖不串入 VirGL 或其他版本。

#### Scenario: Hangover
- **WHEN** 使用 Hangover 启动 OpenGL 程序
- **THEN** 使用 guest 原生 ARM64 Wine / OpenGL 路径，不为此启动 Box64 或设置 Box64 专属 OpenGL 映射，不替换为其他 Wine 的 Unix 模块。

#### Scenario: 切换图形实现
- **WHEN** 用户在 Zink、VirGL、仅 Vulkan 或另一个 Zink 版本之间切换
- **THEN** 清理前一选择的受管理环境和绑定，实际加载本次选择，宿主 Bionic 服务与工具不继承 GLIBC 私有库路径。

### Requirement: Wine 的 WGL 能力和真实硬件渲染均有证据

启用 Zink 时，系统必须使用同一库路径与所选 ICD 创建真实 OpenGL 上下文，识别到 Zink 和目标硬件 GPU；交付还必须验证对应 Wine 的 Windows WGL 呈现及 WineD3D OpenGL 路径。

#### Scenario: Wine 自身缺少 OpenGL 支持
- **WHEN** 原生 GL 探测成功但所选 Wine 缺少 WGL / OpenGL 能力
- **THEN** 记录 Wine 组件阶段失败，修正该组件并重新验证，不能以 opengl32.dll 存在或 glxinfo 通过宣称可运行。

#### Scenario: 软件渲染或上下文失败
- **WHEN** 探测超时、上下文失败，或实际 renderer 为 llvmpipe / lavapipe / softpipe
- **THEN** 启动明确失败并保留组件身份、依赖、版本和失败阶段，不自动切换其他驱动或伪报硬件加速。

#### Scenario: 真实 Windows OpenGL 样例
- **WHEN** 验证支持对应 ABI 的 PE32 / PE64 样例
- **THEN** 样例实际创建 WGL 上下文、呈现帧并正常退出，同时记录实际 vendor、renderer 和版本；仅原生 GLX 通过不能替代该结果。

### Requirement: 诊断和当前数据契约明确

系统必须将安装、准备、库加载、真实渲染与进程错误纳入现有日志导出；本次不添加旧数据迁移、旧字段／目录识别或历史状态兜底。

#### Scenario: 配置不完整
- **WHEN** 当前配置缺少必需的 Zink 选择或准备身份不匹配
- **THEN** 提示按当前契约重新保存／准备，不能猜测旧字段或沿用未选择的全局实现。

#### Scenario: 结果尚未验证
- **WHEN** 只有静态校验、脚本测试或 APK 构建通过
- **THEN** 只报告对应层次的结果，设备、Wine WGL 与真实游戏未验证的部分保持待验证。
