# WineD3D 与 VirGL 的版本化接入设计

## 一、当前代码证据
- RuntimeComponentVersions / GameRuntimeOptionsView 仅为 Turnip、DXVK 等提供版本入口，WineD3D 和 VirGL 直接保存固定别名。
- CustomRuntimeComponent.Kind 无 WineD3D、VirGL 客户端、服务端分组；不能借用 TURNIP 吞并不同 ABI 和协议。
- ComponentMaintenance.requireManageable 拒绝当前 wined3d / virgl-mesa 聚合组件，且 INSTALL / REINSTALL 也经过该判断。
- TermuxRuntimeComponentProbe 对 virgl-mesa 检查服务端 libvirgl_test_server.so；native_runtime_components.sh 设置 virpipe，却没有精确指定所选客户端 libGL。
- GLIBC 与 PRoot 启动清理列表均遗漏 wined3d.dll、ddraw.dll；切换独立 WineD3D 后必须补齐。
- ComponentDescriptor 现以 .deb 扩展名限定 PRoot；这不能表示 Android/Bionic 宿主资源的角色。
- RuntimeProfile.componentVersions 为「组件 ID → 数字修订号」，不将它改作服务端选择映射。

## 二、组件身份、索引和发布
新增集中策略类声明精确受控 ID、角色、ABI、格式、版本、依赖、后端及协议：
- shared-wined3d-<版本>：双位数 Windows DLL。
- mesa-virgl-18.3.0-devel、mesa-virgl-19.1.8、mesa-virgl-22.1.7、mesa-virgl-24.0.0-devel：AArch64 GLIBC 客户端。
- virglrenderer-host-1.1.0-19、virglrenderer-host-1.1.1-5、virglrenderer-host-1.3.0-3：Android/Bionic AArch64 服务端。前两个资源已镜像；1.3.0-3 使用本轮新核验的官方 virglrenderer-bin 包，实际文件位于 usr/libexec/virglrenderer，不能安装仅有链接的主包后宣称程序已齐全。

既有资源使用发布 wine-opengl-resources-20261218-r1 的原始 URL、大小和 SHA256，不重新打包或变更附件名。1.3.0-3 记录官方原始 URL、APT 索引摘要与下载验证，按同一方式补齐资源登记；若需要上传镜像，使用原始字节并复核公开下载。建立受控宿主角色，不能全局放宽所有 .deb 的后端限制。两份组件库索引与 APK 索引一致后才宣告接入完成；组件库 Git/远端状态的发布须有本轮对应授权，不借用早先推送凭据。
未通过架构、依赖或协议检查的资源保持资料状态，不伪造为可选运行版本。旧 wined3d、virgl、virgl-mesa、rootfs-wined3d、rootfs-virgl-mesa 别名兼容读取，不自动改写已有游戏配置。

## 三、菜单和配置
沿用现有多级页面：
- 运行参数 → 通用 → Direct3D → WineD3D → 跟随 Wine 内置 / 各独立版本。
- 运行参数 → 通用 → 图形驱动 → VirGL → 客户端版本 / 服务端版本 → 候选版本。

版本页复用现有下载、安装状态和维护动作。未安装版本显示安装操作，安装后才标为可用；开发版名称必须保留 devel。帮助及兼容性解释进入 tooltip，实际错误直接显示。
dxWrapper 与 graphicsDriver 保存精确版本 ID；服务端选择放入受控保留配置键 GAMES_VIRGL_RENDERER_ID，由领域访问器校验受控 ID、后端和依赖，现有序列化可兼容。切换后端或非 VirGL 驱动时，不将该键作为任意环境代码执行；非 VirGL 启动忽略它。
VirGL 允许内置或已验证独立 WineD3D，仍拒绝 DXVK/VKD3D。不要扩大本次范围去重构 DXVK 与 VKD3D 的组合模型。

## 四、安全提取与原子安装
按内容魔数识别 7z、zstd tar、Debian ar/data.tar；先校验受控摘要、成员路径、重复条目、链接目标、文件数及展开大小，再在私有 staging 内提取。7z 的 BCJ2 / ARM64 过滤器不能交给不支持的 Java 解码器；复用真实 7z 工具并确认依赖已安装，缺少解码能力时明确报错。子进程必须可取消，命令使用固定参数数组，归档不得决定执行命令。
Debian 包只读取受控数据成员，不运行 preinst/postinst 等脚本，不调用 dpkg 覆盖系统包，不使用归档给出的绝对目标目录。
提取、布局标准化、架构及必需文件检查全部通过后，原子发布版本目录及收据，再更新安装状态。失败和取消保留上一有效版本，不留下已安装假状态。对旧聚合包的维护只操作明确受控成员，不扩大任意组件白名单。

## 五、安装路径与所有权
以 ComponentStoragePaths.getInstallDirectory()/<id>/versions/<修订>-<摘要>/ 为原始安装源，保持现有不可变版本机制。
GLIBC 客户端、WineD3D 发布到 $PREFIX/glibc/components/<id>/；宿主服务端放 $PREFIX/opt/virglrenderer/<id>/，私有库优先且不得污染 GLIBC 加载路径。
PRoot 把选定客户端绑定到 /opt/games-runtime/<id>/lib，把 WineD3D 分别绑定到 /opt/games-runtime/<id>/system32 与 syswow64；Bionic 服务端始终在 Android 宿主运行，不拷入 guest /usr。
重装更新相应冻结绑定；卸载清理此 ID 的安装源、发布树、收据及所属下载缓存。运行中禁止删除正在使用的版本，给出明确提示。其他版本、Wine prefix 和全局 Mesa 不受组件卸载影响。

## 六、WineD3D 激活
发布前检查所有 9 个必要 DLL：d3d8、d3d9、d3d10、d3d10_1、d3d10core、d3d11、dxgi、ddraw、wined3d；system32 必须 AMD64，syswow64 必须 x86。有 d3d12.dll 不代表提供已验证 D3D12 支持，本次不发布该能力。
启动前完成双位数检查，再清理本 prefix 中受控图形 DLL，复制所选版本并设置明确 native override。回到内置时恢复 builtin 选择；切换 DXVK/VKD3D 时也清理 wined3d、ddraw 与所有受控 Direct3D 文件，禁止残留旧实现。兼容现有用户显式 DLL override 的优先级，冲突需要可见提示。
AMD64 独立包仅对适配的 Box64 Wine 开放；Hangover 继续显示可用内置实现，不能将 AMD64 DLL 注入 ARM64 builtin 路径并声称通用。

## 七、VirGL 客户端及服务端启动
客户端单独校验 ELF 位数、AArch64、GLIBC 符号版本、SONAME 及 NEEDED 闭包；各版本私有 libglapi 成套使用，避免与系统或其他 Mesa 串用。缺少 libsensors、libzstd、X11 等依赖时由对应后端准备流程补齐或明确阻断，禁止只看 libGL 文件存在。
设备验证发现上游客户端含优先级高于 library-path 的绝对 DT_RPATH。为落实同包私有 libglapi，安装规范化时仅将 ELF64 动态表中的 DT_RPATH 标签转换为 DT_RUNPATH，保留其字符串偏移、NEEDED、机器码和原始归档字节；有既存 RUNPATH 时不改写。解析必须校验程序头/动态表范围及终止项，完成全部检查后才写入。客户端使用带 runpath1 后缀的新不可变目录，避免复用已缓存的旧布局；旧 RPATH 载荷校验失败并要求重新安装。运行期仍使用明确的私有 library-path，不向 Bionic 工具或服务端导出 GLIBC LD_PRELOAD。
GLIBC 同时配置 native loader 的 library-path 和 Box64 的 libGL 映射；PRoot 使用 guest 中的真实绑定路径与库路径。启动日志记录实际客户端 ID、解析出的 libGL、服务端 ID/路径及协议，不能只设置 GALLIUM_DRIVER=virpipe。
PRoot 设备验证确认 v13 最小镜像刻意移除了 apt/dpkg，但已具备所选客户端的原生依赖。配置准备不调用 guest 包管理器，而通过 loader 的 --list 检查所选私有客户端的真实依赖闭包，缺件则阻断并保留日志。将已核验原始 mesa-demos-glibc 9.0.0 包中的 AArch64 glxinfo 原字节随 APK 携带，保留来源、摘要及许可证；工具发布到宿主 runtime/opengl-tools 并绑定 /opt/games-runtime/diagnostics，不覆盖 guest /usr 或引入 GLIBC 核心依赖。工具纳入准备配方摘要；启动用同一工具创建真实 GLX 上下文。
PRoot 内执行上述原始工具时显式调用 guest `/lib/ld-linux-aarch64.so.1`，保留所选客户端的私有库环境。该工具的 PT_INTERP 为 Termux 专用绝对路径，最小 guest 中没有该加载器；不能因 `--list` 成功就直接执行工具，也不通过额外绑定整套宿主 GLIBC 掩盖此差异。实际启动探测与依赖验证必须使用同一 guest 加载器。
服务端校验 Bionic ELF 与私有库闭包，包括 dlopen 间接加载的 EGL/GLES/GL 实现；仅看 NEEDED 不足以断言依赖完整。保留现有服务端作为兼容入口，不自动替换用户选择。选择独立版本后必须使用该版本二进制，不能仅下载却运行旧路径。
18/19/22 客户端含固定 /data/data/com.termux/files/usr/tmp/.virgl_test 路径。沿用单运行会话约束，PRoot 显式绑定同一 socket 所在目录；支持 VTEST_SOCKET_NAME 的版本可使用受控 socket。路径别名不能代替协议兼容性验证。
以进程存活、socket 可达和真实 GL 上下文/renderer 探测作为就绪标准，设有超时和可定位日志。仅管理本次启动的 PID/socket，退出及失败清理自己的服务，不扩大 pkill 范围。
Winlator 23.1.9 的 .virgl_server、VIRGL_SERVER_PATH 及 Java XServer framebuffer 回调需要专用适配，不进入普通 vtest 候选。现阶段不为它复制一个同名 socket 来假装兼容。

## 八、验证和风险
聚焦覆盖：索引/菜单/保存恢复；格式、越界归档及取消；PE 架构缺件；ELF 错 ABI、依赖缺失；两后端路径；所有图形层切换；单 ID 重装卸载；服务端失败、超时和清理；旧配置。
使用真实已发布压缩包做布局及摘要验证，构建 APK。模拟器/真机验证菜单、安装流程和 GL renderer 输出，记录确切设备与组合；未测游戏不得标为通过。
本仓库缺少 Harness 引导文件、严格门禁脚本、OpenSpec CLI、基线 specs 与 docs/product/README.md；记录 Unavailable，以直接源审查和可运行检查补充，不虚报严格通过。
变更风险涉及组件索引、安装安全策略、进程生命周期、PRoot 绑定及 DLL 所有权；实施确认覆盖此明确范围。无需改签名、权限、Gradle 依赖或原生 XServer。
回滚采用回退本次实现/索引及恢复先前配置；新版本独立目录不覆盖旧版本。若运行探测失败，保留安装诊断并停止该组合，不偷偷切换默认版本。
