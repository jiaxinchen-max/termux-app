# 设计

## 一、能力与失败链路
Vortek 的普通探针应用未指定 Zink engineName，不能替代使用 mesa zink 引擎名时的扩展视图。增加可诊断的同引擎需求探测，分别记录底层设备版本、桥接后版本、有效扩展和实际查询的 feature。枚举扩展不能替代对应 feature、命令和序列化实现验证。

Zink 27 精确源码为 lfdevs/mesa-for-android-container@406c855703729224ee9eb2cbe9334f687167f99d，其 maintenance5 与 nullDescriptor 为硬需求；当前设备探测缺少对应扩展，且固定 Vortek 协议没有 maintenance5 的序列化实现。不以删除硬校验、虚报 feature 或替换 renderer 字符串解决。

## 二、Vortek 专用 Zink 候选
拟新增 mesa-zink-vortek-24.1.7-20261228-r1。Mesa 固定到 mesa-24.1.7 对应提交 c096106587dda93e7d80ebef08a61702556c14a9（公开镜像 chaotic-cx/mesa-mirror）。构建前补充源码归档散列及许可证输入。该版本未强制 maintenance5/dynamic_rendering，nullDescriptor 仅影响 descriptor-buffer 模式，存在实际传统 descriptor 实现。选用 lazy 路径，不能仅凭这项静态差异宣称设备已支持。

保留现有私有 GLX/EGL/GLVND、ARM64 XCB、最小 GLIBC 和清单验证原则。按组件描述明确版本、源码提交及必需载荷，移除校验器对唯一 libgallium-27 文件名的假定，不接受任意组件或任意库。候选组件构建失败或实际 GLX 无法创建时继续记录失败，不回退软件渲染或其他图形后端。

Turnip 默认及允许组合保持现有 Zink 27；Vortek 默认及允许组合使用专用候选。菜单展示、保存校验、依赖解析、离线组件目录、glibc 目录和 PRoot bind 使用同一描述。切换后端时在当前编辑草稿选择对应默认，保存时完整校验；不运行历史数据修复，不静默改写已保存配置，不增加修正参数中间页面。不扩大现有 WineD3D 支持范围。

## 三、ICD 与服务端版本契约
拟构建 shared-vortek-client-r2，不覆盖原 r1 归档。保持 b1730c5 固定源、请求编号、ring 和 serializer 协议；新客户端补充 vk_icdGetPhysicalDeviceProcAddr，按 loader 所给上限协商 min(interface, 5)，遵循 interface 5 对 Vulkan 1.0 与 1.1+ 实例请求的规范语义。不能只把协商结果从 3 改为 5。

vkEnumerateInstanceVersion 使用原生 loader 版本和桥接已实现版本的有效上限；设备 properties.apiVersion 使用真实设备版本与桥接有效上限的交集。properties2 的相关查询结果一致，不以固定 1.3 覆盖低版本设备。高版本应用实例请求按照 Vulkan 1.1+ 规范处理，不能把“应用请求版本高于物理设备版本”一概拒绝。

同引擎探测验证 Zink 所见的能力及命令可用性，未实现的扩展不开放。若新增行为必须改变 wire 格式或扩大仿真范围，暂停该部分并补充设计，不临时放行。

## 四、共用启动与错误分类
保留宿主 Bionic 服务与 GLIBC 客户端环境隔离。组件版本决定私有库、预期 Mesa 版本和绑定目录，glibc、PRoot Wine、Hangover 复用相同规则，Hangover 不增加外部 Box64。

探针返回非零，或输出不存在有效 OpenGL 上下文的必要字段，统一记为 zink_context_probe_failed；创建上下文后确实用了错误 renderer 或软件 renderer 才记 zink_hardware_renderer_mismatch；预期组件与实际 Mesa 版本不一致记 zink_client_version_mismatch。日志保留原始失败阶段及选定组件，临时探针文件在成功、失败、超时和取消后自动清理。保持固定错误码白名单，不将工具输出直接当错误码执行或展示为可信指令。

## 五、验证与风险
聚焦测试覆盖 ICD 协商边界和函数派发、原生低版本不得被抬高、同引擎能力视图、GLX 返回零但失败、错误 renderer、Mesa 版本错配、依赖绑定和进程环境隔离。候选的 ABI、动态依赖、构建元数据、完整清单和源码许可必须通过审计；编译机按已给代理构建组件，本地重编修改后的 Android native 和 APK，校验签名及无 testOnly。

先以固定 glibc Wine 10 + Vortek + DXVK verteck 1.10.3 验证 GLX、实际游戏画面和退出再启动，分别验证内置及 libxserver。达到后再测 PRoot Wine 和 ARM64 Hangover。Turnip v6.6/v6.5 + 原 Zink 27 作对照。Mali 无设备则明确未验证，不以小米 11 代替。

原生/JNI/客户端配方属于高影响范围：错误版本协商、派发、资源生命周期和私有库污染可能使应用崩溃。实现前保存逐文件基线，只撤销本 change 的差异；保留现有 libxserver/Vortek 呈现改动和 dirty 子模块。真机临时配置逐字节恢复；发布候选或安装 APK 另需授权。本仓库缺少 Harness bootstrap、verify.sh 和 OpenSpec CLI，替代检查须如实记录，不能写 strict-run 通过。

## 六、已批准的 XCB WSI 实现补充
三次原生栈确认 Zink 调用空的 vkCreateXcbSurfaceKHR。客户端新增 XCB 创建及呈现查询，使用真实连接、有效 TrueColor visual、窗口属性及原生 graphics 队列判断；surface 沿用现有 XID 表示和 broker 交换链路径。分配失败返回明确错误，surface 销毁沿用 VkObject 生命周期。通用 surface 支持查询同步检查队列，避免无条件为真。
broker 将已实现的 surface/Xlib/XCB 扩展与 Android 原生扩展隔离，实例创建时消费这些桌面扩展。实例枚举独立按原生数量分配，过滤后再按调用方容量返回，数量查询不写输出，容量不足返回 VK_INCOMPLETE，传播原生错误，避免越界。
启动前 --zink 探针必须覆盖 XCB 扩展和函数入口、创建真实窗口/surface/交换链及一帧呈现，手动呈现测试覆盖十二帧；缺入口报明确需求错误，清理所有已创建资源。仍须执行真实 GLX 探针，不能用 WSI 成功代替游戏验收。候选 r3 不覆盖 r2；发布索引仅在新发布授权后应用真实 URL 和校验和。

## 七、r3真机失败的继续修复
1. glibc的Vortek、GLX与Wine客户端统一使用当前受控显示地址DISPLAY=:0，不依赖profile额外环境。
2. libxserver的GPU上传使用Glamor实际FBO状态判断可绘制目标。上游glamor_get_pixmap_texture只接受GLAMOR_TEXTURE_ONLY，而根窗口是有效的GLAMOR_TEXTURE_DRM，因此不能用该函数返回0判定GPU不可用。保留GPU导入和CopyArea，错误按阶段有界记录，禁止失败后转CPU。
3. 内置共享状态使用ASharedMemory_getSize验证当前Android共享内存对象的实际长度；memfd和ashmem均用其当前API契约。小米11独立探针确认请求1050008字节时fstat为0，Android接口返回1050008。缓冲区FD长度校验同样使用正确的共享内存接口，仍校验长度/偏移和最大限制。不是放松或删除有效性验证。新增具体失败阶段日志，不以重连退避掩盖协议失败。
4. 呈现测试在最后一帧后通过一次有界Acquire消费同交换链的延迟错误，使用Fence完成同步；读取真实XCB/Xlib窗口像素核对已清屏颜色后才能打印呈现OK。覆盖后台拒绝、最后一帧拒绝、未就绪、像素不符和资源清理，不把初始化buffer首帧当实际游戏画面。
5. 逐文件基线在presentation-repair/baseline；仅回滚本轮差异。新增宿主行为测试，在指定编译机构建组件候选，本地编译APK所用原生代码。先glibc两个后端真实游戏验收，通过后才继续PRoot/Hangover。新APK安装及发布遵循各自授权；当前只做候选。strict gate仍不可用。
