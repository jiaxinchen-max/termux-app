# 设计

## 一、当前实现与源码基线

当前工作区为 detached HEAD `4826f2366ca16a7699c17b9f206de30ee66353df`，包含上一项已完成的 Zink 菜单提交；远端 `master-x11-submodule-tmp` 为 `ff6785e8be286cefb852b34a2beb8c489d290996`。本轮保持该工作区，不丢弃本地提交、不切换分支、不自动推送。原有修改摘要保存在工作区外 `task-state/integrate-wine-vortek-backend/preexisting-state.json`。

- `xserver.cmake` 已把 broker 与 Vortek 服务端编入 Xlorie；`cmdentrypoint.c` 根据 `TERMUX_VULKAN_BROKER_SOCKET` 或 TMPDIR 建立服务。
- `vortek_backend.c` 加载 Android `libvulkan.so`，属于系统驱动路径；本轮不引入 adrenotools 或另一套 Turnip 加载机制。
- `GlibcTermuxBoxBackend`、`RootfsProotBackend` 与启动脚本只接受既有 Turnip／VirGL／软件组件，菜单与目录没有 Vortek 客户端。
- native 与 PRoot 当前导出的 broker 路径不同，必须以真实 X 服务启动路径为准，使服务端和两种客户端命名空间指向同一 socket。

## 二、固定源码和组件契约

客户端源码固定为 `brunodev85/vortek@b1730c5def9b575672e671aee11d79ae7adc63d1`，保留 LGPL-2.1 许可与来源，提交构建配方及必要补丁。客户端请求码、序列化及 ring buffer 四个文件已与服务端对齐；构建前再次校验这些协议文件，防止仅版本名相似而协议不兼容。

源码补丁只接受非空、长度不超过 sockaddr_un 上限的明确 socket 环境变量，不退回 Winlator 硬编码路径。移除上游 Winlator RUNPATH，组件不依赖 `/data/data/com.winlator`。错误必须包含连接阶段和 errno。客户端初始化、FD 接收、mmap 失败须释放当前持有资源，不能永久等待；连接和探针由任务超时控制。有关健壮性处理不扩展为无关原生重构。

计划组件 ID 为 `shared-vortek-client-r1`，实际发布版本、字节数和 SHA256 在构建后填写，绝不编造索引值。组件含 `lib/libvulkan_vortek.so`、能力／协议元数据、许可证和来源。ARM64 ELF 的依赖、glibc 最低版本和导出 ICD 入口均须检查；远端组件构建使用满足两种目标运行库的 sysroot。无法共用同一 ABI 时明确拆分可选组件并更新规划，不能用链接器路径掩盖缺失依赖。

native 使用所选组件的私有版本目录与生成 ICD；PRoot 使用只读版本绑定 `/opt/games-runtime/<component-id>`，增加明确的 VORTEK 角色。宿主安装位置复用现有组件路径解析器，不能凭猜测拼接到 RootFS 系统目录。组件源、安装目录、启动绑定和准备收据保持相同 ID，卸载沿用组件占用保护和完整清理。

## 三、配置和界面

Vortek 是独立 graphicsDriver 选择。显示名使用 Vortek；tooltip 说明“通过内置 Termux:X11 使用手机系统 Vulkan，兼容性取决于系统驱动”。保留当前多级内嵌菜单及版本安装状态，不弹新 Activity。

保存与准备统一验证 Vortek／D3D／X 服务组合。Vortek 不依赖 Turnip 或 Zink；选择后不沿用 Turnip 的 ICD、私有 GL 库或环境变量。初期允许 DXVK 和 VKD3D 候选，但能否运行取决于实际扩展；OpenGL／WineD3D 组合在准备前明确拒绝。不得把“可保存配置”描述为所有 Vulkan 游戏均兼容。

本轮不调整默认图形后端，不改写已有配置，不增加旧值别名；用户通过菜单明确选择、保存和安装所需组件。

## 四、宿主与客户端运行链路

使用内置 Termux:X11 的真实 broker socket 作为唯一宿主端点。启动 Wine 前验证服务进程、socket 和协议可用；只等待 socket 文件存在不充分。外置 Xlorie 组合在准备前报 `vortek_xserver_unsupported`，不静默替换用户设置。

native 客户端使用宿主绝对路径；PRoot 客户端通过现有宿主 tmp 绑定使用 `/tmp/.vortek/V0`。启动前核对绑定指向真实宿主目录，并禁止连接其他容器／进程遗留的错误端点；若现有 broker 路径或生命周期无法满足此约束，限定修改 cmdentrypoint／broker，记录原因和测试。明确记录超时与错误，不通过旧路径符号链接解决。

ICD 在所选 prefix 的 `termux-boxmeta` 内原子生成，记录具体版本库路径，不覆盖全局 ICD。设置 `VK_DRIVER_FILES` 和 `VK_ICD_FILENAMES`；清理前一个受管理图形分支的 Turnip、Zink、VirGL 和软件强制变量，只处理应用管理的键。切回其他图形分支也须清除 Vortek 专属变量。用户无关环境不得被整体重置。

普通 glibc／PRoot Wine 经所选 Box64 包装宿主 ARM64 `libvulkan.so.1` 并加载 Vortek ICD；不增加不存在的 BOX64_VULKAN 机制。Hangover 使用 guest ARM64 Wine 和 ARM64 Vulkan loader，保持其自身翻译器，不额外启动 Box64，也不注入 x86_64-unix 库。

## 五、硬件能力与失败边界

Vortek 服务端使用系统 Vulkan，并不能增加硬件不存在的 feature／extension。真实探针至少记录 instance／physical device API、设备名、必要扩展和队列属性，再运行 device、内存、提交及 X11 swapchain 呈现。只有 RPC 创建上下文和收到两个共享内存 FD 不足以通过验收。

探测必须经过新打包的真实客户端和目标命名空间；不得以 Android 侧直接调用成功替代 guest ICD 成功。DXVK 2.x／VKD3D 若不满足驱动要求，应输出具体缺失能力；可为测试明确选择已安装的较低要求 DXVK，不自动修改用户选择。软件设备或画面由其他驱动产生时不计为 Vortek 硬件成功。

日志包含 graphicsDriver、组件 ID／版本、Wine 和翻译器、host／guest socket、加载的 ICD 路径、设备及失败阶段，纳入现有诊断导出；不记录密码或凭据。

## 六、小米11验证及 APK

设备已确认 Android 14、Adreno 660、ADB 序列号 d779997b；当前只读检查没有唤醒。获方案确认后可按本次用户指令唤醒并使用无密码上滑解锁，先保存屏幕及运行状态，在独立 Vortek 测试目录测试，不覆盖用户游戏和配置。

验证顺序为：源码／ELF与单测；客户端 Vulkan 与呈现；glibc Wine 的 PE32／PE64 D3D 冒烟；普通 PRoot Wine 同类冒烟；ARM64 Hangover 冒烟；错误组合、退出清理和切换隔离；最后由用户安装本地 APK 后验证菜单选择、安装及实际启动。每项单独记录通过、失败或未执行及原因。设备缺失测试程序或运行库时如实说明，不把一个后端通过推广到其余后端。

本地构建原名 arm64 APK，核验正常签名、无 testOnly、组件索引和脚本。原生库如有变更必须实际重编；保留已有控制器工作，不把其未完成改动混入本次产物。用户手动安装，不执行 adb install。公开组件发布及推送另需明确授权；批准发布前可从隔离测试目录验证同一散列的待发布组件。

## 七、受保护范围、回滚与文档

受保护范围包括组件安装和绑定、Wine 运行时脚本、必要的 Termux:X11 broker／native 接入。风险为命名空间路径不一致、共享内存协议不匹配、系统 Vulkan 扩展不足、共享库 ABI 冲突及退出阻塞；用固定源码、协议检查、真实渲染与错误路径测试控制。

回滚撤销本变更的源码和目录索引，结束本次验证进程并删除本次隔离测试目录；不清理用户容器或游戏，不迁移旧数据，不覆盖已有修改。若已发布组件，撤回或修改公开 release 另需授权，不能静默覆盖同版本资源。

无 HTTP 合同变化。最终验收后再把能力、架构、系统驱动限制及诊断入口写入 `docs/product/wine-runtime.md`；目前只登记计划，consistency 为 Pending。缺失 Harness 严格门禁不得记为通过。

## 八、本轮发布与菜单复核

上传固定散列组件和对应源码后匿名下载核对大小与 SHA256，之后才向组件库现有索引追加条目并同步 APK 内嵌索引。保留两份索引已有的独立内容，不覆盖无关条目。对 glibc／PRoot 的 Zink 版本页执行选择与管理两种场景回归，只显示真实 Zink 版本；不提供“仅 Vulkan”伪组件，不增加历史数据兼容。新 APK 仍由用户手动安装。
