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

## 九、BC1～BC5 GPU 上传增补设计（已批准）

以 `d12fee412443e80558d4c5391b02639f05651074` 为本轮实现基线，使用固定上游 s3tc shader 的工作组读取／解码算法，按当前 bcdec 输出约定适配整数插值、BC4/5 SNORM 与 sRGB 编码字节。新增第三个 pipeline，沿用现有布局及私有 input/output buffer；BC6/7 的 LUT 和管线不变。所有边缘 invocation 必须先到达 barrier，不能提前退出。

在输出分配／绑定／映射、源查找／范围、GPU 记录及提交前 CPU 映射处记录具体阶段、格式、资源大小、队列能力及错误，重复错误有界。先验证错误注入可以区分同为 -5 的两种失败。GPU 路径读取源 buffer 的原位置拷贝，使用 transfer→compute→transfer 屏障；无需共享 FD，不扩大应用 buffer usage。

保留 primary、非 simultaneous、支持 compute、没有有效应用 compute 状态需保留的约束（具体状态规则见第十节）；不在 transfer-only 队列 dispatch。按现场日志决定队列问题是否需要后续单独规划，不添加无法保证时序的提前 CPU 读回。GPU 参考测试必须以无 FD／GPU 写源、非零 offset、行距、mip、非整块边缘与重复提交证明修复，CPU arrays/3D 和 BC6/7 保持回归。真实 Mali 结论仍待设备验证。

本地重编 native 与原名 APK，确认签名和无 testOnly；不直接安装 APK。可执行独立测试在小米11运行。新 APK 的完整 App Wine 验收如需用户安装则如实留待安装后验证，不用独立测试冒充实际游戏通过。

## 十、修复图形／计算状态误判

图形和计算bind point及push constant stage分开跟踪。请求处理器只在stageFlags包含COMPUTE时标记常量占用，保持现有vertex附带fragment转发规则。compute pipeline、descriptor sets、push descriptor分别记录原因位，不能用“只要用过常量”阻断纹理上传。

vkCmdExecuteCommands完成后二级命令使主命令已有状态失效，清除主命令旧compute占用原因；次级资源／错误仍递归追踪，不将二级命令内有效状态当成可继承主状态。后续真正compute绑定继续标记占用。真实绘制回归已证实原compute push constants会破坏先前图形常量，单纯区分stage不足。将BC1～7解码参数移到每个job私有的只读uniform buffer（binding 3，std140，48字节），内部不再写应用push constants。参数在录制时固定，随job释放，重复提交不修改；保留图形pipeline／descriptor，避免全量应用状态重放。

不实现任意应用compute状态的保存重放，不取消实际有效compute状态保护，不放宽transfer-only、simultaneous和secondary内部GPU解码约束。CPU storage源禁止规则不变。失败日志记录原因位以区分pipeline、descriptor、push constants和push descriptor；不宣称已追溯旧日志的具体来源。

新增真实Vulkan回归必须经过生产序列化器与请求处理器，包含图形push后BC3无FD/GPU写storage源、secondary执行后上传、解码后的图形颜色回读及实际compute状态的拒绝／清理；至少先观察旧实现失败。主机与Adreno660独立验证通过仍不能代替用户手动安装新APK后的三种Wine App验收。风险为错误清除有效状态，回滚局部状态修改并本地重编，不更改手机已安装库或游戏数据。

## 十一、单环境呈现诊断与RGBX检测修复（修订五，已批准）

### 证据与边界

最新APK散列939e221abadfcf5bf3461bb17c7fd4b6b013340a535cb2e099481c9c625bdbb1已由用户安装。glibc现场纹理上传未再出现此前观察到的-8，但仍黑屏。Xorg呈现入口断点确认legacyDrawing阻断，不能将其描述为解码无限循环。rendererTestCapabilities当前分配AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM，CPU小端写0xAABBCCDD得到R=DD、G=CC、B=BB、X=AA。以GL_RGBA读取应为字节DD CC BB FF，即0xFFBBCCDD；现有0xAADDCCBB预期不匹配当前格式。原函数与纠正预期的隔离版本在同一小米11得到legacy=1和legacy=0，RGBX生产usage、RGBA对照分别得到正确像素。证据见运行台账evidence/state-fix-native-app-validation.json。

### 最小实施

1. 在rendererTestCapabilities保持实际root使用的RGBX格式，定义对应的不透明alpha和颜色通道预期，使用不对称颜色防止红蓝互换漏检。初始化为检测未通过，只有分配、CPU写入、EGL导入、context／surface、完整FBO及无GL错误的读回全部满足时允许AHB；真实失败仍启用既有legacy处理。
2. 检测usage与实际root所需GPU_SAMPLED_IMAGE、GPU_FRAMEBUFFER和CPU读写一致；验证实际AHB描述、行距并通过两个非对称坐标／颜色检查读回。失败和成功均释放本函数创建的纹理、FBO、EGLImage、临时surface/context及AHB，并不污染后续EGL配置。
3. 不修改InitOutput.c的呈现保护或Vortek协议；不设置TERMUX_X11_FORCE_AHARDWAREBUFFER作为产品修复。若确实不支持AHB，仍拒绝无实现的Vortek呈现，不能伪报画面已显示。本轮不引入legacy FD读回后端。
4. 颜色通道、上下方向、窗口偏移和同步以真实游戏和渲染样例检查。若显示后存在其他错误，保持glibc现场诊断，不直接把未经验证的修复推广到另外两个环境。

### 受保护范围、验证和回滚

新增业务路径仅termux-x11/src/main/cpp/lorie/renderer.c:rendererTestCapabilities及直接测试。对AHB／EGL／GLES失败注入与资源释放进行聚焦测试，并在小米11执行真实RGBX写入／读回和呈现测试；本地重编native及原名正常签名、无testOnly APK，由用户手动安装。第一验收门槛固定glibc Wine 10 + Vortek r1 + DXVK 1.10.3-async，必须看到游戏画面并验证退出／再次启动，RUNNING、firstFrame、独立测试通过均不替代游戏验收。此门槛通过后才进行普通PRoot Wine，再进行保持ARM64链路、无外部Box64的Hangover。

回滚只撤销本节新增检测与测试并重新编译，不重置已有解码／shader工作和脏子模块，不修改用户游戏。没有历史数据迁移或兼容处理。当前测试配置只从本轮运行前的备份恢复，属于测试收尾。新增路径和本节方案已由用户以“批准”确认，授权记录见运行台账。严格Harness门禁仍Unavailable。

修订五授权记录：用户以“批准”确认上述具体方案及renderer.c检测函数新增受保护范围；开始实施。未授权暂存、提交、推送或自动安装APK。

实施自查补充：保持当前输入参数中显式请求的legacy状态；检测通过只纠正自动能力判断，不覆盖用户-legacy-drawing设置。

## 十二、Vulkan至Xorg的颜色边界（修订六，已批准）

### 已核实结果

RGBX修复版已安装。固定glibc组合两次均进入主菜单，App退出后可再次启动；实际画面红蓝反转，不能判为验收通过，3D关卡未验证。两次任务分别为launch-045c4ca0-9941-4b28-9b1a-b6e31d8bbc7a和launch-5ce059d3-b98a-45bf-b921-15d23e32b56b，退出均为CANCELLED/COMPLETE。PRoot/Hangover未测试；本轮七份profile测试前后字节一致。

现有isRgba只表示缓冲存储格式，不表示内容来自Xorg字节还是规范Vulkan颜色。Vortek原生RGBA采样经当前needsSwizzle=false写入RGBX，最终root绘制使用.bgra；普通Xorg BGR字节存入RGBX时，该最终转换又是必需的。不能全局更改isRgba或取消最终转换。真机隔离对照直接调用生产drawRegion/createProgram和原shader，只有符号可见性变化，函数及shader分配节字节不变；它覆盖实际AHB/绘制/读回，但没有执行生产拷贝队列，因此后续必须补齐真实队列测试。

### 设计与新增路径

1. 在lorie.h:LorieGpuCopyEntry增加明确的来源像素约定。InitOutput.c:lorieTryScheduleGpuCopy每次发布任务都显式标为普通Xorg pixmap；lorieVulkanBrokerPresentWindowBuffer每次都显式标为原生Vulkan颜色。复用槽位也必须覆盖标记，不依赖初始零值。
2. renderer.c:rendererApplyPendingGpuCopiesLocked保留普通Xorg拷贝现有转换规则；对于原生Vulkan颜色，以目标Xorg缓冲的存储格式完成一次必要的编码转换，使随后的既有root上屏得到原颜色。Vulkan RGBA/BGRA在GL采样时均为规范RGBA语义，不能再按源存储格式简单异或。
3. 保持rectangle、offset、stride、同步/fence、完成serial和资源引用流程；不改rendererTestCapabilities、全局isRgba、最终root/cursor shader调用、呈现保护或外部Vortek请求协议。只扩展APK内部Xorg至renderer的共享任务结构，明确其布局有变化，不能宣称所有共享结构均未变化。
4. 两个进程随当前APK共同编译并重新启动，不支持混用不同版本结构，不增加版本迁移或历史兜底。保留此前解码、shader与脏子模块工作，不改Wine/控制器/组件资产。

### 验证、风险和回滚

先用真实生产队列消费与绘制对象复现当前颜色失败，再覆盖Vulkan RGBA/BGRA至受支持Xorg目标、普通Xorg内容、两类来源交替复用同一队列槽、非零偏移、部分矩形、非对称颜色/坐标和重复帧。完整记录实际支持的AHB格式，设备不支持的格式不冒充通过。校验未涉及像素保持不变、源/目标及临时对象完整释放，原32项能力检测回归通过。保留同步与生命周期回归，不用文字断言代替执行。

本地实际重编Xorg和renderer再打包，核验包内新库、原签名、无testOnly及体积/静态资产差异；由用户手动安装。固定glibc组合检查主菜单/3D场景、颜色/方向/比例、退出和再次启动，全部通过后才依次推广PRoot与ARM64 Hangover；不修改客户端或发布新组件。未获Git推送授权。

主要风险是来源标记未重置导致槽复用串色、共享结构两端偏移不一致，以及错误修改普通Xorg/Turnip颜色。回滚只撤销本节任务标记与转换修改及对应测试，共同重编APK两端；不回退已验证RGBX能力修复，不触碰用户游戏。不考虑旧数据兼容。api_docs=N/A（无HTTP合同）；product_docs Required/Pending，验收后更新docs/product/wine-runtime.md。Harness严格门禁仍Unavailable。新增范围与本节方案已由用户“批准执行”确认。

修订六授权记录：用户以“批准执行”确认本节方案及新增受保护范围，开始实施及真机独立回归、本地APK构建；未授权暂存、提交、推送或自动安装APK。

## 十三、黑地面专项诊断与DXVK最小回移（修订七，规划中）

### 已确认与待证明

当前安装包SHA-256为5400c75540bf4368c8ba101de6007966ed9635f65ddb7f2893cd76aec5addea7。Vortek任务launch-97dd12fa-5295-4a8d-b8b9-afa729d6ae7b进入实际3D但黑地面；Turnip6.6对照任务launch-bbd68408-d3de-41ee-b4c7-803d225d6df4使用同一DXVK1.10.3-async、Wine10、1366x768及存档同样发黑。两者经App退出均CANCELLED/COMPLETE。不存在新鲜日志中的BC上传失败或device-loss证据，亦不能凭日志未报错排除全部驱动问题。

上游https://github.com/doitsujin/dxvk/issues/3838的截图与现场场景、可见模型/黑色区域高度吻合。PR3839只修改src/dxso/dxso_compiler.cpp的Exp/ExpP，合并提交为e9a0fec5b3f03c460a8945a6599c99374d6ea614。1.10.3基线e4fd5e9e8d335e8a2c0814829207cbd421f7e40e尚无该修正。该证据支持优先验证浮点溢出假设，不能替代实际候选DLL红绿对照。

后续对照任务launch-9a2823ed-0e1d-482e-a5ae-ad66a59ff21e保持Turnip6.6，改为GPLAsync2.7.1-1，实际同一3D场景的地面/人物/室内物件正常，退出CANCELLED/COMPLETE。新鲜启动stdout为DXVK v2.7.1-1-gplasync，prefix的syswow64/d3d9.dll与所选组件x32/d3d9.dll散列同为a2cd6841e102f37189527c118ec416fa5071ac4d3120762973d9a0c6c5fd067e；游戏目录旧日志仍为1.10.3，已明确排除其作为该例版本证据。该对照未证明单个补丁的充分性。

### 候选实现及新增受保护范围

1. 在tools/dxvk/保存来源清单、最小补丁及可复现构建入口。使用官方1.10.3固定提交，Async取Sporif/dxvk-async提交80435d945a2a03cc5a5bd773be63a5a351182a4f中的dxvk-async-af418dc.patch（其README明确匹配1.10.2～1.10.3，散列14e9011b9aa40fe3dcc7a248735eec717a525aa2866e2bba5fd6fa5662c3dec0）；不得误用该提交中面向更新DXVK的dxvk-async.patch。保留许可与精确工具链、构建参数及PE32/PE64载荷清单。
2. 仅按上游条件在D3D9FloatEmulation::Enabled下为Exp和旧shader模型ExpP结果加入NMin(FLT_MAX)，不更改Strict/Disabled路径，不补报Vulkan能力、不切换组件或同步算法。先核验来源和补丁实际应用差异；不做全局SPIR-V指数改写。
3. 新增直接浮点绘制回归，输入须在运行期传入避免常量折叠；覆盖有限值、指数溢出及后续零乘、scalar/vector和相关ExpP掩码，保留负值、颜色、已有纹理及呈现对照。对同构建基线旧DLL与新DLL运行，要求旧版复现、新版纠正且其他对照不退化。实际DLL日志、散列及编译器产物必须与测试一致。
4. 组件在用户指定远端编译机构建。进入发布阶段前审查归档结构、DLL架构及实际加载路径；既有native-dxvk-async-1.10.3的ID和native-dxvk-async-1.10.3.tar.xz文件名保持，组件版本/字节数/散列更新，不发布第二个伪装旧版本的新菜单入口。索引位于termux-ui/src/main/assets/termux-app-packages/index-v1.json；发布仍须对应授权，不把规划确认冒充Git推送或公开发布授权。
5. 优先在当前glibc环境验证候选组件，实际App加载相同存档、观察地面和人物并完成退出/重启。通过后再按既定顺序PRoot、ARM64 Hangover。需要APK时本地构建、原名/原签名/无testOnly，由用户手动安装。

### 风险、失败边界与回滚

风险是旧编译器语义、Async来源匹配或32/64位包布局错误，以及把其他黑地面原因误当成同一问题。仅增加有上游依据的条件修正，未证实场景修复前不发布成功结论；若候选仍失败，保留现场和回归数据，不扩展到driver/shader全局处理。回滚撤销本次DXVK补丁/构建和对应组件索引，保留此前Vortek及renderer工作，不重置子模块或删除游戏。诊断设备只恢复本轮测试改动，不增加产品历史数据恢复逻辑。无HTTP变更，产品一致性Pending，严格门禁Unavailable；新增范围待用户确认后才实施。

## 十四、DXVK 2.3.1 的 D3D9 专项兼容实现（修订八，已确认）

以官方 2.3.1 固定提交为唯一构建基线，使用独立、默认关闭的构建开关，必须同时关闭 D3D10/D3D11/DXGI 的对外 DLL 构建。该开关仅为当前 D3D9 适配方案服务，不把设备特性上报改为 true，不宣称 D3D11/12 兼容。普通构建保持原版强制条件。

专项构建允许按实际支持启用 robustness2；不支持 nullDescriptor 时，为 D3D9 的 sampled/combined image、uniform buffer 和 vertex buffer 绑定真实零资源。零纹理使用正确视图维度与显式初始化，初始化在后续使用之前完成；资源持有到 device 销毁。不支持而且未实现替代的 storage/texel 描述符必须明确失败，不能继续提交无效 NULL 句柄。保留 DXSO 对相对常量读取的边界选择及浮点 Exp 修正；缓冲对齐使用实际查询的有效值，不制造 robustness2 能力。

同步、内存模型、dynamicRendering/synchronization2/hostQueryReset/timelineSemaphore 等其他必需条件保留并增加精确失败日志。专项能力探针实际查询并尝试创建 Vulkan 设备。若发现这些条件缺失，记录对应返回值及真实边界，不借假设将测试判为通过；扩大到 Vulkan 1.3 指令仿真前另行形成具体设计。

新增受保护范围限定 tools/wine/dxvk-vortek 下固定来源、补丁、构建和测试，不修改正式安装包和组件索引、不变更 Vortek RPC。组件构建在远端；本地仅执行验证与整理交付。风险为零资源初始化同步、维度或整数/浮点返回错误、32/64 位构建及低层能力假设错误；回滚仅撤销本修订新增工具和候选载荷，保留此前所有修改。api_docs=N/A；product_docs Required/Pending；严格门禁缺失仍为 Unavailable。

## 十五、恢复旧版浮点补丁路线（修订九，已授权）

沿用第十三节已审查的精确基线和单补丁设计。用户本次“那就给1.13打补丁吧”按上下文解析为 DXVK 1.10.3-async，并已告知版本含义；无另一个未经确认的 1.13 发行版替换。仅新增 tools/dxvk 下来源、补丁、构建、行为回归，现有 tools/wine/dxvk-vortek 2.3.1 实验和此前 renderer/decoder 脏工作全部保留。

候选使用可识别构建版本 1.10.3-async-float-r1，对照为同源 1.10.3-async-control；实际回移只涉及 DXSO Exp/ExpP 和构建版本标识。通过运行期 shader constants 输入有限值、溢出、零乘以及旧 shader 掩码，比较旧/新 DLL 的 GPU 颜色读回，记录 enabled/strict/disabled 边界；不能把仅编译或清屏通过当作修复通过。游戏验证先 glibc，其他环境遵守原有顺序。

受保护影响范围、风险、回滚沿用第十三节；实验版本名用于诊断，不新增正式组件 ID/菜单。没有发布、推送、自动安装授权。当前 HEAD 和实际远端均 d12fee412443e80558d4c5391b02639f05651074。

### 修订九发布契约细化

原地更新保持当前 native 组件安装协议：外层 tar.xz 内保留 glibc/opt/libs/d3d/dxvk-async-1.10.3.7z；Java 安装器发布到主前缀后，生产 native_unpack_archive 解出 system32/syswow64，再由 apply_native_dx_component 复制入所选 Wine prefix。安装验证必须从外层包执行完整解包与生产脚本复制并核对最终 DLL，不得仅凭候选 DLL 的游戏实测推定包可安装。该要求是当前契约正确性，不提供历史数据兼容。
