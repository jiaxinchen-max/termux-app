# 设计

## 证据
设备 ro.hardware.vulkan=ranchu，GLES 为 Android Emulator OpenGL ES Translator (Apple M1 Pro)，没有 Adreno/KGSL。启动 desktop-eb8262a5-8c56-4036-b77a-0c1658c5fb22 失败；其 prefix-9de162fb-1143-4d78-97f0-28a9777caadc 准备任务 SUCCEEDED。

NativeWineDesktop.ensure 通过 RuntimeProfilePresets.RECOMMENDED 创建隐藏的内部配置；LocalGamesActivity 仅为桌面卡片绑定启动动作。start_termux_box_game.sh 的 Zink 探测失败后退出，start_local_game.sh 将非零状态统一转换为 wine_exit_nonzero。

## 配置入口
在 Wine 页 Native 工具栏的现有菜单体系增加“桌面运行参数”，PRoot 模式隐藏。先复用 NativeWineDesktop.ensure 创建当前契约的桌面元数据，再复用现有 GameRuntimeOptionsView 和导航能力，保持多级菜单、方向与保存行为一致。不要求创建虚假游戏或导入 EXE，不增加第二套编辑表单。内部桌面仍不作为普通游戏显示。

配置只归属 native-wine-desktop。保存使用现有校验和依赖准备机制；Wine、图形驱动、Direct3D 必须是受支持的组合。模拟器候选为 VirGL + WineD3D，需要实施后在设备上验证。其他游戏和 PRoot 配置不随该入口改变。首次初始化预设不作为硬件可用性的保证，仅在新建配置时按用户修订规则选择初始默认值，不在启动失败时自动切换。

## 错误传递
为当前 GLIBC 启动建立任务隔离的图形失败通道，启动前清理当前任务的可再生错误状态。仅允许代码内固定白名单错误码，内层图形准备失败写出错误，外层在该运行非零退出后消费；没有已识别错误时才返回 wine_exit_nonzero。不能扫描任意日志文本决定任务状态，不能读取其他任务的旧错误。取消优先于失败，所有退出路径清理当前临时文件。

## 约束与风险
不绕过图形探测，不用恢复完成状态冒充驱动可用，不自动改变其他配置，不添加旧格式或旧数据兼容。VirGL 的设备 GL 能力和运行库可能产生下一层错误，必须如实记录并按实测处理，不能提前宣布桌面成功。

回滚仅回退本次入口及错误传递代码；无需数据迁移。独立保留现有离线恢复、队列精简和子模块改动。没有保护路径清单，实施前审查实际文件范围。

## 平台识别与默认值
模拟器识别优先于宿主或打包厂商信息；Ranchu、Goldfish、Cuttlefish 及明确模拟器标识归其他设备。物理设备优先使用可读取的 GPU 驱动标识（内核 GPU 信息与系统厂商图形库）；Adreno 或明确 Qualcomm SoC 归高通，Mali/Immortalis 驱动归 Mali，无法确定归其他。不按手机品牌猜 GPU，也不将全部 MediaTek/Exynos 芯片误判为 Mali。识别逻辑和纯默认工厂分开，可注入事实进行确定性测试。

统一创建入口覆盖 NativeWineDesktop、QuickGameImport 新建 Native/PRoot 配置和缺省配置创建处。Hangover 保持 ARM64 Unix 运行时，不添加 Box64 依赖；Direct3D DLL 继续按现有 Windows ABI 校验。显式兼容预设保持其含义，CUSTOM 保留原对象。

## Vortek 与 Zink
目前 Java 与 shell 仅为 Turnip 启用 Zink。修订要求将 Vortek 纳入 Zink 依赖、冻结绑定与启动配置，在 GLIBC 和 PRoot 维持各自正确的库与 socket 路径。复用现有 Zink 有限超时探测；Vortek 先通过实际 Vulkan broker 探测，Zink 再接受对应的 Mali/Immortalis/Vortek 硬件渲染器，同时继续拒绝软件渲染、错误 Mesa 版本和缺失依赖。不得伪造扩展、绕过能力检测或将缺少真实 Mali 设备验证声称为已通过。
