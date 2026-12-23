# Vortek 差异移植规格

## 新增需求

### Requirement：直接复用现有Vortek链路
系统必须在现有Android Vortek服务端内补充缺失功能，保持系统Vulkan、既有图形菜单和固定glibc客户端协议。

#### Scenario：三种Wine运行
- 当glibc Wine、普通PRoot Wine或ARM64 Hangover使用现有Vortek
- 则从同一服务端获得新增能力，不要求新Wrapper模式或新Android运行时组件；Hangover不添加外部Box64。

### Requirement：BC6H和BC7仿真正确性
系统必须在设备缺少对应原生格式时提供经验证的BC6H／BC7解码，并保留现有BC1～BC5路径；每个格式的查询、创建、采样及释放保持一致。

#### Scenario：HDR和颜色空间
- 当使用BC6H有符号／无符号或BC7线性／sRGB纹理
- 则解码保留HDR／符号／alpha／颜色空间，不能将BC6H统一转换成8位颜色；边缘、行距、mipmap、array和局部上传与参考结果一致。

#### Scenario：原生支持
- 当设备原生支持当前格式
- 则优先使用该格式原生路径，不额外解码。

### Requirement：GPU解码路径按真实条件执行
系统必须在队列和资源条件满足时使用已验证的计算解码，每次上传只有一个解码责任，顺序、布局、同步和生命周期正确。

#### Scenario：GPU或CPU算法选择
- 当GPU路径条件满足或不满足
- 则分别使用已验证GPU算法或本版本明确实现的CPU算法，不在不支持compute的队列dispatch，不切换用户图形后端或D3D组件。

#### Scenario：失败和停止
- 当初始化失败、运行错误、取消、断连或device销毁
- 则报告具体阶段并完整释放本次资源，不以状态不明的重试冒充成功。

### Requirement：专项shader修正融入现有Inspector
系统必须复用已有ShaderInspector，按驱动及应用条件应用缺少的复合特化常量修正和优化屏障，并保留来源与许可。

#### Scenario：触发及未触发
- 当命中或没有命中适用驱动／shader条件
- 则分别执行经过验证的pass或维持原路径，和已有改写不冲突；日志能确认pass及结果，失败不冒充成功。

### Requirement：能力判定考虑真实仿真
系统必须区分原生能力、已实现仿真、有语义损失的兼容处理及未实现功能，不能只看原生feature就拒绝已有仿真，也不能靠声明支持放行缺失实现。

#### Scenario：原生缺少但仿真具备
- 当底层缺少某格式或功能，但当前路径具备完整且经验证的仿真
- 则允许通过对应仿真执行，不因原生缺少而一律阻断。

#### Scenario：两条路径均不满足
- 当游戏必需能力没有原生支持也没有对应完整仿真
- 则明确指出缺失能力，不仅修改版本或feature标志、不自动降级DXVK或更换图形后端。

### Requirement：验证与构建证据如实
系统必须记录GPU、有效路径、纹理格式、shader修正及失败阶段，并分别记录三种Wine和不同GPU的验证边界。

#### Scenario：小米11与Mali
- 当在Adreno660小米11完成回归但没有Mali设备证据
- 则只报告小米11结果，Mali专项效果和性能保持待验证。

#### Scenario：APK交付
- 当交付本变更APK
- 则本地实际重编所改native，保留原名、正常签名且无testOnly，由用户手动安装；代码推送另循明确授权。

## 范围边界
不新增整库Wrapper运行时或模式选择，不修改固定RPC／ring buffer，不开放Vortek的OpenGL／WineD3D／Zink，不移植实验性BCn→ETC2有损转码或仅声明支持的伪功能，不考虑旧数据兼容。缺失Harness严格门禁不得写为通过。

## BC1～BC5 上传修复增补需求

### Requirement：无共享 FD 的合格 GPU 上传
系统必须在满足现有 GPU 执行约束时对 BC1～BC5 使用计算解码，不要求其源 buffer 具有共享 FD，且不破坏已有 BC6/7 与 CPU 格式语义。

#### Scenario：GPU 生成压缩块
- 当支持 compute 的 primary 命令在没有有效应用 compute 状态需保留时从无共享 FD 的 buffer 上传 BC1～BC5
- 则在原命令位置读取源内容并正确解码；遵循原始同步和资源生命周期，不在录制时提前读 CPU 数据。

#### Scenario：颜色与符号
- 当 BC1 RGB/RGBA、BC2/3 alpha、BC4/5 SNORM 或 sRGB 上传包含边缘、行距、mip 和非零偏移
- 则结果与现有 CPU 参考一致，负值不丢失、sRGB 不重复线性化，边缘工作组无 barrier 分歧。

### Requirement：上传失败诊断可定位
系统必须区分输出内存分配／映射、源跟踪／范围与 GPU 记录失败；日志有界且不包含凭据。

#### Scenario：相同 Vulkan 错误码
- 当输出映射失败或 CPU 源缺失均返回 -5
- 则日志分别提供具体失败阶段，而非只打印同一个错误码。

### Requirement：区分图形状态与有效计算状态
系统必须仅以有效应用compute状态阻止会覆盖该状态的内部解码，保留图形状态和真实同步。

#### Scenario：图形常量之后的BC3上传
- 当图形stage push constants后上传无FD、GPU写入的storage buffer中的BC3
- 则满足其他GPU条件时正确解码，后续绘制仍读取原图形常量／pipeline／descriptor，不能转入不安全CPU读取。

#### Scenario：二级命令后的无效状态
- 当primary执行secondary使旧compute状态失效，之后上传BC3
- 则不因旧占用标记拒绝GPU解码，同时保留secondary错误和资源生命周期追踪。

#### Scenario：有效compute状态
- 当应用已绑定compute pipeline、compute descriptor／push descriptor或写compute常量，且尚未被secondary失效
- 则不能直接覆盖该状态，记录具体原因；reset／begin后清除原因，transfer-only和simultaneous约束保持。

## 单环境呈现修复增补（修订五，已批准）

### Requirement：AHB能力检测与实际像素格式一致
系统必须按实际RGBX缓冲区的颜色通道及不透明alpha判定能力；只有真实分配、CPU写入、EGL导入、有效FBO和GL读回成功且像素一致才允许AHB，不可用情况保留既有legacy结果，成功和失败均完整清理临时资源。

#### Scenario：小米11正确RGBX像素
- 当检测向RGBX写入小端整数0xAABBCCDD并通过GL_RGBA读取
- 则0xFFBBCCDD应视为正确结果，不因与BGRA式0xAADDCCBB不同就误启用legacy；另一个坐标的非对称颜色也必须符合实际通道。

#### Scenario：真实能力失败
- 当分配、锁定、EGL导入、context／surface、FBO、GL执行或像素核对任一步失败
- 则检测不得允许AHB，不强制通过、不删除呈现保护；完整释放本次临时资源并保留失败日志。

### Requirement：先在一个环境验收再推广
修复必须先通过固定glibc Wine 10 + Vortek r1 + DXVK 1.10.3-async的真实游戏画面、退出和再次启动验收，然后依次验证普通PRoot Wine及ARM64 Hangover。

#### Scenario：glibc仍黑屏
- 当仅独立测试通过或任务状态RUNNING／firstFrame存在，而实际游戏仍黑屏
- 则glibc验收仍失败，继续当前环境诊断，不把修复宣称为PRoot／Hangover已验证。

修订五授权记录：用户以“批准”确认上述具体方案及renderer.c检测函数新增受保护范围；开始实施。未授权暂存、提交、推送或自动安装APK。

#### Scenario：显式选择legacy
- 当调用方因当前-legacy-drawing参数已显式请求legacy
- 则即使硬件检测通过也保留该设置，不强制改用AHB。

## 颜色边界修复增补（修订六，已批准）

### Requirement：按来源内容约定转换颜色
系统必须区分Vortek原生Vulkan采样颜色和普通Xorg像素内容，在GPU拷贝边界正确编码为目标Xorg缓冲，再通过既有上屏转换恢复原颜色，不能仅凭AHB存储格式等同判断来源语义。

#### Scenario：Vulkan颜色进入RGBX Xorg目标
- 当规范RGBA采样中的红、蓝或非对称RGB颜色通过本地队列拷贝至Xorg RGBX目标
- 则最终显示/读回与原颜色一致，alpha不因RGBX的X字节受污染，非零偏移和部分矩形外内容保持正确。

#### Scenario：普通Xorg及任务槽交替复用
- 当普通Xorg与原生Vulkan两类任务交替复用同一队列槽或重复呈现
- 则每个生产入口都重写来源标记，两类路径各自正确，普通Xorg不因修复Vortek发生红蓝反转；同步和引用生命周期不变。

### Requirement：内部任务结构与完整验收边界明确
本地Xorg/renderer任务结构允许随当前APK同步更新，固定Vortek客户端请求协议与其ring buffer保持不变，不增加旧结构/旧数据兼容。

#### Scenario：有画面但颜色错误
- 当glibc实际App已显示主菜单且退出/再次启动正常，但颜色仍错误或未验证3D关卡
- 则记录已通过与未通过项目，整体验收保持未通过，不推进PRoot/Hangover，不用隔离颜色对照替代完整游戏回归。

修订六授权记录：用户以“批准执行”确认本节方案及新增受保护范围，开始实施及真机独立回归、本地APK构建；未授权暂存、提交、推送或自动安装APK。

## 黑地面与D3D9浮点修正增补（修订七，规划中待确认）

### Requirement：旧版DXVK保持明确的D3D9指数浮点语义
候选DXVK1.10.3必须按固定上游修复，在启用快速D3D9浮点仿真时对Exp/ExpP结果作有限最大值限制，保留Strict/Disabled及既有Async行为；不虚报Vulkan能力，不对其他应用的Vulkan shader全局修改指数语义。

#### Scenario：指数溢出污染后续绘制
- 当运行期输入使Exp/ExpP产生溢出并参与后续零乘或颜色计算
- 则候选DLL必须在有条件的有限最大值修正后得到符合D3D9语义的结果；相同基线旧DLL须先在实际绘制回归中复现失败，有限值及未启用路径的对照不得退化。

### Requirement：组件与实际App验收可追溯
构建必须固定DXVK源码、匹配1.10.3的Async补丁和局部回移来源，校验PE32/PE64及打包安装路径。既有组件ID和归档文件名保持，索引版本和散列精确指向当前载荷，不增加旧数据迁移、历史路径别名或兜底。

#### Scenario：同场景黑地面对照
- 当Vortek与Turnip6.6在DXVK1.10.3均进入游戏但地面发黑
- 则不能把菜单正常或独立纹理解码通过写成整体验收成功；必须在当前glibc环境用候选组件加载同一存档验证地面/人物、颜色/方向/比例、退出和再次启动，全部通过后才推进PRoot与ARM64 Hangover。

#### Scenario：候选修复未改变现场
- 当指数回归通过而游戏依然发黑
- 则仍记录完整App验收失败，保留DLL散列、驱动和存档证据，再定位实际原因，不将上游相似截图等同于当前根因已证实。

## DXVK 2.3.1 专项兼容增补（修订八，已确认）

### Requirement：较新版兼容通过真实替代实现
D3D9 专项构建必须保留官方 2.3.1 的古剑二浮点语义，并按实际能力选择 robustness2 和真实零资源，不伪造设备支持位。普通 DXVK 构建保留原有要求。专项构建不得对外提供未经支持的 D3D10/11/12 能力。

#### Scenario：设备没有空描述符
- 当专项 D3D9 构建运行在 nullDescriptor=false 的设备
- 则受支持的空采样纹理、常量及顶点输入使用已初始化的真实零资源，未实现的描述符类型明确失败，不能向驱动提交无效空句柄。

#### Scenario：其他必要特性缺失
- 当设备没有 dynamicRendering、synchronization2、timelineSemaphore 等当前必需能力
- 则探针和候选 DLL 记录精确缺项与错误，不将 API 版本、扩展名称或“假设支持”当作验证成功。

### Requirement：构建、交付和单环境验收可追溯
固定源码/依赖提交及散列，远端构建 PE32/PE64，验证补丁可重复应用、普通/专项构建边界和实际 DLL，先在 glibc Wine10 + Vortek 验证后续场景、退出和再次启动。不做旧数据兼容，不覆盖未授权组件，不自动发布或安装 APK。

## 修订九实施状态

用户已授权恢复修订七的 DXVK 1.10.3-async 浮点补丁；上述旧版指数语义、同构建旧/新对照、归档命名和 glibc 优先验收要求继续有效。修订八新版 DXVK 在 Vortek 上真实能力检查失败，不是本轮交付路径。正式组件索引与发布等待对应授权，未通过的实际游戏与 Mali 验证不得写成通过。
