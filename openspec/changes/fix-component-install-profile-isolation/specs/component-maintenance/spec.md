# 组件维护的配置隔离

## ADDED Requirements

### Requirement: 无关启动参数不阻断组件维护

系统 MUST 根据当前配置格式中的组件引用和归属判断维护范围，MUST NOT 在判断是否相关之前强制构造所有游戏的完整可执行启动配置。

#### Scenario: 无关 Turnip 配置的 Zink 值无效

- **WHEN** 安装 Vortek，某个可确认不引用 Vortek 的 Turnip 游戏存在无效 Zink 启动参数
- **THEN** 无效参数本身不阻断 Vortek 占用检查与后续激活；该游戏的启动仍严格拒绝无效参数

### Requirement: 维护投影不得削弱消费者保护

系统 MUST 保留目标组件的活动会话、安装任务和进程保护，MUST NOT 通过忽略读取失败推断组件未被使用。

#### Scenario: 存在目标组件的活动 OpenGL 消费者

- **WHEN** 目标组件仍被相关运行会话使用
- **THEN** 拒绝载荷覆盖，保持现有稳定占用错误及载荷状态

#### Scenario: 活动消费者的归属无法安全排除

- **WHEN** 必要引用元数据不可确认且存在无法安全排除的活动消费者
- **THEN** 明确报告归属或占用错误，不发布目标组件，不静默跳过消费者

#### Scenario: 默认翻译器按运行架构判断

- **WHEN** 判断默认 Box64 消费者，游戏分别使用 glibc Wine、普通 PRoot Wine 或 ARM64 Hangover
- **THEN** 保留各后端真实翻译器依赖，不能把 Hangover 自动视为普通 Box64 Wine

### Requirement: 配置诊断与当前数据契约

系统 MUST 对配置读取失败保留稳定原因与经过校验的配置标识，MUST NOT 输出环境值或凭据，MUST NOT 为本修复引入历史数据兼容、迁移或默认参数修补。

#### Scenario: 无效 Zink 启动配置

- **WHEN** 用户尝试运行含无效 Zink 选择的配置
- **THEN** 启动失败可定位到配置及 Zink 原因；不自动转换或恢复已删除的选项
