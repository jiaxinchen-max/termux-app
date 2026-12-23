# 直接扩展现有 Vortek 的设计

## 一、基线和修订理由

应用基线为 `643ecbcec8ce753a77a001ec469f8ae52eff2eac`，已核对远端 `master-x11-submodule-tmp` 相同，保持当前 detached HEAD 和已有工作。继续沿用变更 ID，但本版替代上一版整库叠加设计。

功能对照和源码散列见 `evidence/source-research.json`。上游参考 `leegao/bionic-vulkan-wrapper@c8baafbd4f4835ca103acb55ec3ac13642b6b7e3`（正式版 v0.0.5r5）。现有 Vortek 已有 CPU BC1～BC5 解码、ShaderInspector、扩展规避和局部 Vulkan 扩展实现。真正的移植对象是 BC6H／BC7、GPU 计算解码及两个专项 shader pass，不能仅凭功能类别同名就认为实现完全相同，也不能把已有功能列为全新能力。

## 二、现有链路与职责保持

链路保持为 Wine／DXVK → 现有 glibc Vortek 客户端 → Android Vortek 服务端 → 系统 Vulkan／厂商驱动。继续使用固定 `b1730c5def9b575672e671aee11d79ae7adc63d1` 客户端和 termux-v1 协议；不改变请求码、序列化、ring buffer 和 socket 契约。

主要修改集中在 `third_party/vortek/vortekrenderer` 的纹理解码、格式查询、ShaderInspector 和必要 native 构建配置。Activity 和既有 Vortek 菜单不新增模式或入口；Service、组件安装、准备收据、PRoot 绑定及 shell 不增加新的宿主 Wrapper 依赖。相关现有流程只做验证，确有必要的改动须给出直接原因。

三种 Wine 通过同一 Android 服务端受益：glibc／普通 PRoot Wine 保持现有 Box64 路径，Hangover 保持 ARM64 loader／Wine，不添加外部 Box64。不修改输入、键盘、控制器、缩放和游戏 Activity 退出行为，不丢弃已有改动。

## 三、逐格式纹理解码

当前 `texture_decoder.c:isCanDecompressFormat` 及 `bc_decoder.h` 只覆盖 BC1～BC5；`texture_decoder.h` 将输出统一为 B8G8R8A8_UNORM，不能直接用同样输出承接 BC6H HDR。

为每种原格式记录实际目标格式、每像素大小、符号／颜色空间、解码算法和资源状态。BC6H_UFLOAT／SFLOAT 保留半浮点 HDR，不能截断为 8 位颜色；BC7_UNORM／SRGB 区分存储和采样颜色空间。格式查询、图像创建、视图、拷贝、缓存和释放须使用同一个映射，不能只给枚举表增加两个 case。

按实际格式查询决定原生支持，不只用全局 textureCompressionBC 判断。原生支持的格式保留原生；缺少原生支持的格式由已实现算法处理。优先补齐有参考数据可验证的 CPU BC6H／BC7，再在同一解码器中接入计算着色器。整个纹理路径始终只有一个解码责任，不存在串联两套 CPU／GPU 解码。

GPU 路径先验证队列 compute 能力、目标格式、存储图像和资源条件。首轮只在可以正确执行并同步的路径启用，不在不支持 compute 的 transfer-only 队列直接 dispatch。GPU 和现有提交顺序、图像布局、访问屏障、资源所有权及生命周期必须明确。条件不足时选择本版本已定义的 CPU 解码属于算法选择；已经开始执行后出现失败应报告错误，不做无法保证状态正确的重试。

测试覆盖 BC1～BC7、4×4 边缘外的非整块尺寸、行距／偏移、mipmap、array layer、局部上传和缓存。BC6H 使用 HDR／负值样例并验证误差范围；BC7 检查 alpha 和 sRGB 采样结果。不得只看首帧出画面就称解码正确。

## 四、专项 SPIR-V 修正

复用现有 ShaderInspector，不另建整个 Vulkan 包装层。对照上游 `fix_mali_spec_composite_constants` 和 `add_optimization_barriers` 的实现，仅移植对应 pass 和最小依赖，保留作者及许可证。现有顶点格式、输入输出和 Mali／DXVK 处理与新增 pass 的顺序需要样例验证，防止重复改写。

复合特化常量修正按受影响 Mali 驱动条件应用；优化屏障参考上游 Mali／Qualcomm 条件并核实适用范围。记录 driverID、engineName／version、pass 触发和结果；保留未触发的原始路径。pass 失败须有明确错误，不悄悄使用不完整改写结果。

自定义 SPIRV-Tools 候选固定为 `leegao/SPIRV-Tools@20a5b4305f22d94f78281d7fd9a185ae89590d4f`，构建前核实定制 pass、SPIRV-Headers 及全部传递依赖的版本、来源和 ABI。必要静态依赖在组件编译机构建，本地 CMake 链接并真实重编 Xlorie。尚未证明该组合能编译，必须记录真实结果，不能复制来源不明的静态库。记录 native／APK 体积差异，移除无关工具、调试数据和整个 Mesa 的打包需求。

## 五、能力声明与失败边界

既有 `checkDeviceFeatures` 会强制声明若干能力，`disableUnsupportedDeviceFeatures` 再关闭底层不支持的请求。不能简单沿用“硬件缺少就拒绝”，因为 BC 等功能有仿真；也不能将所有强制声明都视为已经完整仿真。

本次对直接触及的纹理／shader 能力建立“原生／已实现仿真／有语义损失的兼容处理／未实现”对应表。只有原生或语义完整且覆盖当前路径的仿真可以满足对应需求。现有受验证仿真不能因改为仅看原生查询而被误拦截；删除 ClipDistance 输出、跳过 geometry stage 等不作为等价实现移植。不照搬上游全部强制 feature 标志，也不把无关的所有 Vulkan 特性重写扩大为本轮范围。

全套 BC 特性声明必须与实际可处理格式契约一致，查询、创建和上传不能互相矛盾。无法处理且游戏确实需要的格式／功能明确返回具体错误；不虚构 shaderInt64／robustness2，不自动换 DXVK、Turnip、VirGL 或软件驱动。现有 DXVK 2.x 预检不在缺少逐版本证据时随意放宽。

## 六、资源、日志与构建

新增解码图像、缓冲、shader module、pipeline、descriptor、内存、fence 等沿用当前 VkContext／device 生命周期，初始化失败、取消、vkDestroyDevice 和客户端断开均须完整释放。真实 Xorg 中的 AHardwareBuffer、映射和 FD 生命周期作回归，不因功能移植顺带重写 broker 提供者架构。

日志沿现有 Wine／X11 诊断导出，记录 GPU／驱动、程序 engine 信息、纹理原／目标格式、原生／CPU／GPU 责任、pass 触发和失败阶段，不记录凭据。不增加常驻 UI 说明或无必要设置；技术细节留在日志。

APK 本地真实重编 native 后构建，不能复用禁用 CMake 并注入旧 libXlorie 的历史脚本。保留 `termux-app_apt-android-7-debug_arm64-v8a.apk`、正常签名、无 testOnly，用户手动安装。由于不新增运行时 Wrapper 组件，本次无对应组件发布／安装任务；若最终必须升级现有客户端或新增运行时载荷，先更新规划，不能静默扩大范围。

## 七、验证与设备边界

先执行可编译运行的 CPU 解码参考样例、专项 SPIR-V 样例／验证器、GPU 与 CPU 输出对照、故障和资源释放测试，再进行三种 Wine 实际呈现。现有客户端协议、脚本及 DXVK 能力检查作相关回归，不把结构性文本匹配当成算法验证。

小米11为 Adreno660，用于原有 BC 路径、GPU 解码接入、适用 shader pass、三种 Wine 的 PE32／PE64 呈现、退出和再次启动。Mali专项pass和性能结论需要真实Mali设备；缺少设备时保持待验证，不用小米11结果证明Mali收益。未改变shaderInt64／robustness2等能力时，不承诺新DXVK／VKD3D版本通过。

## 八、受保护范围、回滚及文档

仓库规定的 protected-path policy 文件和编号缺失，不编造 policy ID。当前受保护范围缩小为 Vortek 解码／shader／有效能力查询、必要的上下文资源清理和 CMake／静态依赖构建。风险为格式精度、shader语义、GPU同步、ABI及native体积，通过上述参考样例和真机回归验证。本轮具体规划和该受保护范围已获用户确认。

回滚本次局部源码和构建配置，重编native，结束本次隔离进程并删除测试目录；不改用户容器和游戏，不重置已有子模块改动，不增加旧数据兼容。

无HTTP合同变化。最终验收后将已验证的Vortek格式覆盖、shader修正、设备边界和诊断写入`docs/product/wine-runtime.md`，当前一致性Pending。缺少Harness引导、verify.sh、OpenSpec CLI和基线规格，严格门禁为Unavailable；规划直接自查不是独立评审或设备验证。
