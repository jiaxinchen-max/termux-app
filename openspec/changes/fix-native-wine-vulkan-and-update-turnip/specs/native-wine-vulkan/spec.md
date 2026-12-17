## ADDED Requirements

### Requirement: Wine 组件交付必须包含真实 Vulkan 支持

系统 SHALL 在交付修订的 Native Wine 10.0 前验证最终 WoW64 包的 Unix 图形模块具有真实 Vulkan 实现，且与同包 winevulkan、32/64 位 PE 模块版本一致。

#### Scenario: 构建环境缺少 Vulkan 前提
- **WHEN** Vulkan loader 的开发文件或必要配置缺失
- **THEN** 构建明确失败，不生成可发布的 Wine 组件
- **AND** 不能以存在 winevulkan.dll 文件作为通过依据

#### Scenario: 从修订 Wine 启动 Vulkan 程序
- **WHEN** 在兼容的 glibc、Box64、Turnip 与 X11 环境中选择修订组件
- **THEN** 程序能够通过该 Wine 组件枚举 GPU 并创建可呈现表面
- **AND** 验证证据包含实际 Wine/驱动版本及创建结果

### Requirement: 新 Turnip 具有独立身份和真实兼容性检查

系统 SHALL 提供有真实 Mesa 版本和固定来源的 AArch64/glibc/KGSL Turnip，使用独立组件目录，验证目标 ABI 和依赖后方可激活。

#### Scenario: 选择新驱动
- **WHEN** 用户在 Native 配置中选择新 Turnip
- **THEN** 安装与启动使用对应独立组件
- **AND** 日志和实际 Vulkan 枚举能够关联组件与真实版本
- **AND** 原 v6.5 组件未被覆盖

#### Scenario: 驱动不兼容或依赖缺失
- **WHEN** 驱动是 Bionic、错误架构或存在无法满足的运行依赖
- **THEN** 系统报告具体失败阶段，不标记可用
- **AND** 不静默改用全局库或另一版本驱动

### Requirement: ICD 与 Vulkan 能力按实际链路协商

系统 SHALL 从可信组件元数据生成当前 prefix 的 ICD 路径，并以真实 loader/驱动/设备协商结果判断能力，不能靠提高 JSON 中 API 版本模拟支持。

#### Scenario: 新旧组件交替选择
- **WHEN** 用户选择不同版本驱动
- **THEN** 生成的 ICD 指向当前组件自己的驱动库
- **AND** 新组件使用其合法元数据，Mesa24.1 保留既有兼容元数据
- **AND** 全局共享 ICD 不被覆盖

#### Scenario: 元数据包含非法值
- **WHEN** 路径越界、API 版本格式错误或收据不合法
- **THEN** 生成/激活失败并显示错误，不执行元数据中的任意指令

### Requirement: 现有游戏配置与按需版本切换保持可用

系统 SHALL 保留现有配置所选 Wine/驱动和 prefix，不因新默认值或新 revision 的出现自动迁移用户游戏。

#### Scenario: 更新后打开原游戏
- **WHEN** 原配置仍指定 Wine 9.3 与 native-turnip-v6.5
- **THEN** 继续使用原选择，存档与 prefix 保持

#### Scenario: 按需启用 Mesa 24.1
- **WHEN** 用户在配置中选择 Mesa 24.1 或新 Turnip
- **THEN** 下次启动使用所选驱动，不需要重建或清空游戏 prefix
- **AND** 不新增回退、备份或自动恢复机制

### Requirement: 兼容性结论有对应层次的验证

系统 SHALL 分别记录构建、GPU 枚举、表面呈现、D3D9 和实际游戏的验证结果，不把前一层通过描述为后一层已修复。

#### Scenario: GPU 枚举成功但黑地板未改善
- **WHEN** 新驱动能运行 Vulkan，但同场景《古剑奇谭二》仍有黑地板
- **THEN** 记录图形链路通过与游戏问题仍未解决
- **AND** 保留版本选择和截图日志，不声称游戏修复完成

#### Scenario: 正式下载资产尚未发布
- **WHEN** 本地候选已构建但没有可验证的正式下载地址
- **THEN** 交付候选与待发布清单，不启用不可下载的正式组件项或新默认值
