# 设计

## 已核对的实现

- 基线 ff6785e8，与远端 master-x11-submodule-tmp 一致；保持当前 detached checkout，不切换分支，不覆盖已有工作。
- `RuntimeComponentVersionsView.load` 对 ZINK 注入 disabled 行；`GameRuntimeOptionsView` 对该值显示“仅 Vulkan”。
- `ZinkComponents.validateValue/selected/enabled` 同时接受具体版本与 disabled，非 Turnip 通过内部无 Zink 状态隔离。
- `native_runtime_components.sh` 与 `proot_turnip_runtime.sh` 接受 disabled 并跳过 Zink；准备及依赖解析根据 enabled 添加对应组件。
- `ProotPreparedRuntime` 对照冻结的绑定检查所选 Zink，Hangover 使用 guest 原生 ARM64 库，普通 Wine 使用 Box64 包装。

## 选择与当前数据契约

移除 ZINK 菜单人工注入的 disabled 入口；候选继续来自受控目录，显示版本与实际安装状态。摘要只展示具体 Zink 版本或当前配置错误，不保留“仅 Vulkan”标签。

Turnip 的 selected 必须是受支持的具体组件 ID，缺失及 disabled 明确无效，不进行迁移、别名、自动补值或回退。非 Turnip 的内部无 Zink 状态仅用于隔离，不再是可保存的 Turnip 选择；实现可保留内部表示，避免无关重构。

默认新建 Turnip 配置沿用 DEFAULT_ID。切换图形驱动时，现有编辑流程必须让用户保存符合当前驱动契约的配置；切回 Turnip 的新选择流程可明确选择默认候选，但不能在读取或启动非法配置时静默修复历史值。

## 准备与运行

所有 Turnip 配置都把具体 Zink 加入依赖与准备摘要。glibc 的私有安装路径、PRoot ZINK 角色／绑定、准备收据及占用保护保持既有设计。native 与 PRoot Turnip 分支不再以 disabled 跳过依赖校验和真实硬件探测；非法值在修改 prefix／启动 Wine 前明确报错。

VirGL 等路径继续清理前一图形模式的受管理环境，不引入 Zink 依赖、探测或私有 GL 路径。Hangover 沿用 ARM64 原生 GL，不添加外部 Box64；普通 Wine 保持所选 Box64。DXVK／VKD3D 调用 Vulkan 的路径不改为经过 Zink。

## 菜单与文案

保持当前内嵌多级菜单，不创建 Activity、弹窗或额外开关。删除仅 Vulkan 专属资源；Zink tooltip 说明 OpenGL 经 Zink 使用所选 Turnip，DXVK／VKD3D 直接使用 Vulkan。说明进入 tooltip，不新增常驻说明区域。

## 验证和交付

聚焦测试覆盖候选不含 disabled、保存与重读、disabled／缺失被拒绝、两后端依赖及冻结绑定、native／PRoot 启动拒绝非法选择、非 Turnip 隔离和 Hangover 无外部 Box64。测试夹具使用真实候选或明确的非 Turnip 隔离，不以 disabled 逃避必需依赖。

仅当实施完成后运行对应 Java、Python／shell 和本地 APK 构建。复用已验证的组件归档，不改变发布版本、大小、SHA256 或 URL。APK 检查签名、testOnly、资源和源代码范围一致性。UI、游戏或设备未验证如实列明；当前未获重新唤醒小米11指令，不主动唤醒或安装 APK。

## 风险与回滚

移除关闭能力后，仅运行 Vulkan 的用户也必须安装和通过 Zink 探测，这是产品取舍。不同 Turnip 与 Zink 的组合仍需满足 Vulkan／ABI 依赖，不能因统一启用而宣称任意组合兼容。验证失败仍保留组件身份、阶段与原因。

回滚须明确撤销本变更的源码与测试，不更改已发布组件、不自动迁移配置；重新发布或推送另需授权。工作区快照保存于 task-state/simplify-turnip-zink-selection，已有控制器及原生文件不属于本范围。
