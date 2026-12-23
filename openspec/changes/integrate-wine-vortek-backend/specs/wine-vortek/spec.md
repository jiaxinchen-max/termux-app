# Wine Vortek 图形后端规格

## 新增需求

### 需求：独立图形选择与组合校验

系统必须在内嵌图形驱动菜单提供 Vortek，保留版本和安装状态，使用内置 Termux:X11 及手机系统 Vulkan；不改变默认后端。

#### 场景：选择并保存
- 当用户选择 Vortek 及有效 DXVK／VKD3D 配置并保存
- 则重读仍为该选择，准备列表包含所选 Vortek 客户端，不加入 Turnip、VirGL 或 Zink 依赖。

#### 场景：不支持的组合
- 当 Vortek 配合外置 Xlorie 或未接入的 OpenGL／WineD3D 配置
- 则准备前明确指出不支持的组合，不切换后端、不启动其他渲染器。

### 需求：可追溯、独立且架构正确的组件

系统必须使用固定源码构建的 ARM64 glibc 客户端，校验组件身份、散列、ELF、依赖和协议；安装到独立目录，PRoot 以明确 VORTEK 角色冻结绑定。组件安装与卸载必须使用现有任务和占用保护契约。

#### 场景：协议一致
- 当构建客户端
- 则核对固定上游提交与服务端的请求码、序列化、ring buffer 契约，记录来源、补丁、许可和产物散列。

#### 场景：组件缺失或错误
- 当选中库不存在、安装收据与选择不一致、散列或 ABI 校验失败、依赖不满足
- 则停止准备或启动，诊断包含所选 ID 及具体阶段，不加载其他版本或系统软件驱动。

### 需求：三种 Wine 运行链路

系统必须分别正确接入 glibc Wine、普通 PRoot Wine 和 ARM64 Hangover。

#### 场景：普通 Wine
- 当 glibc 或 PRoot 的 x86_64 Wine 使用 Vortek
- 则由所选 Box64 包装 ARM64 Vulkan loader，加载所选 ARM64 ICD，并连接该会话的内置 X11 broker。

#### 场景：Hangover
- 当 ARM64 Hangover 使用 Vortek
- 则 ARM64 Wine 经 guest ARM64 Vulkan loader 加载 ARM64 ICD，不额外启动 Box64、不注入 x86_64-unix 库。

### 需求：明确的 socket 与会话环境

客户端必须从当前契约接收有效 socket 路径，无 Winlator 路径依赖；PRoot guest 路径必须绑定到实际 host broker。应用管理的图形环境不得污染其他后端。

#### 场景：socket 不可用或路径错误
- 当 broker 未就绪、socket 连接失败、协议失败或目标命名空间不可达
- 则在受控超时内失败并释放当前连接和 FD，记录阶段与错误，不无限等待、不尝试旧路径。

#### 场景：切换驱动
- 当用户在 Vortek 与 Turnip／VirGL 之间重新选择并启动
- 则仅加载本次所选组件和 ICD，不继承前一分支的受管理变量，不改写全局库，不清除无关用户环境。

### 需求：真实能力和呈现

系统必须以目标客户端的真实 Vulkan 调用验证设备能力和 X11 呈现，不伪造系统扩展，不以 socket 握手代替画面。

#### 场景：支持的图形程序
- 当设备真实能力满足所选 DXVK／VKD3D 和测试程序要求
- 则通过 Vortek 完成 device／内存／提交／swapchain，并在游戏运行界面显示实际帧；日志可以确认客户端、设备和驱动来源。

#### 场景：系统驱动能力不足
- 当所选组件需要系统未提供的 Vulkan API、feature 或 extension
- 则输出实际设备能力及缺失要求，不冒报更高能力、不切换到软件或 Turnip。

### 需求：小米11验收和可安装交付

必须分别记录小米11上 glibc Wine、PRoot Wine、Hangover 的真实测试结果；PE32／PE64、DXVK／VKD3D 可用性不得互相替代证明。APK 本地构建、保留原名、正常签名、无 testOnly，用户手动安装后再验收界面。

#### 场景：测试未完成
- 当运行库、测试程序或用户手动安装步骤尚未具备
- 则明确记录未执行和原因，不写为通过，不用一个后端结果代替其他后端。

## 规格替代范围

确认实施后，本变更取代 `add-games-dual-runtime-backends/specs/games-dual-runtime-backends/spec.md` 中对 Vortek 的笼统拒绝。Gladio、其他未接入后端和本规格明确不支持的组合仍拒绝。只执行当前数据契约，不添加旧数据迁移、路径别名或自动回退。

### 需求：版本菜单与正式发布索引
Zink 版本页在 glibc 和 PRoot 的管理、选择场景中必须只提供真实版本，不得生成“仅 Vulkan”伪组件。Vortek 候选必须指向已公开发布且经真实下载验证大小与散列的组件；APK 与组件库中的该条目必须一致。

#### 场景：查看 Zink 与 Vortek 版本
- **当** 用户打开版本菜单
- **那么** Zink 版本页无“仅 Vulkan”条目，Vortek 菜单能找到与真实发布内容一致的 Vortek r1。
