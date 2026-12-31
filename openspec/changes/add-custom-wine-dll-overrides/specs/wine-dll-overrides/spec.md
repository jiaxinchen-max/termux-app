# Wine DLL 加载顺序

## Purpose

用户可针对单个游戏设置多个自定义 DLL 的加载顺序，并在同一页面维护这些条目。启动 Wine 时，系统将保存的策略应用到指定 DLL。

## ADDED Requirements

### Requirement: 用户可在当前游戏添加并维护自定义 DLL

Function Library MUST 提供新增、编辑和移除自定义 DLL 的操作。每个条目由一个 DLL 模块名和一个受支持的加载顺序组成。条目随当前游戏配置保存。

#### Scenario: 添加入口位于页面最后

- **WHEN** 用户打开 Function Library，或添加、编辑及删除自定义条目
- **THEN** 「添加函数库」（英文 Add Function Library）显示为页面最后一行

#### Scenario: DLL 入口与控制器启停

- **WHEN** 用户查看 Function Library
- **THEN** XInput 和 DirectInput 行提供 DLL 加载顺序，接口启停由运行时「控制器」页提供

#### Scenario: 修复无效的必填输入字段

- **WHEN** 用户编辑当前格式的游戏配置，且 XInput 或 DirectInput 启用字段缺失或无效
- **THEN** 「高级」页显示对应的手动修复项，保存需要用户明确选择合法值
- **AND** 该字段修正后，修复行随即消失

#### Scenario: 添加并保存条目

- **WHEN** 用户在 Function Library 输入 `winhttp.dll`，选择「原生优先，回退内置」，并保存游戏运行配置
- **THEN** 再次打开该游戏的 Function Library 时看到 `WINHTTP` 及所选顺序，编辑弹框同样回显 `WINHTTP`
- **AND** 其他游戏以各自保存的配置显示和启动

#### Scenario: 变更或移除已保存条目

- **WHEN** 用户编辑顺序、重命名或者移除一个条目并保存
- **THEN** 再次打开和后续启动均使用保存后的列表

#### Scenario: 取消修改

- **WHEN** 用户取消弹框，或放弃页面草稿
- **THEN** 状态分别回到本次弹框打开前的草稿，或最近一次保存的配置

#### Scenario: 校验名称

- **WHEN** 用户输入库路径、通配符、包含指令分隔符的名称，或与现有自定义条目同名的 DLL
- **THEN** 显示相应提示并保留输入供修改
- **AND** 重复检查忽略大小写及可选的 `.dll` 后缀

### Requirement: Native、PRoot 和 Hangover 应用已保存的逐 DLL 策略

Native Wine、PRoot Wine 和 Hangover MUST 在启动时从当前游戏配置应用自定义 DLL 加载顺序。自定义策略覆盖同名 DLL 的默认策略。

#### Scenario: 自定义项与固定规则重名

- **WHEN** 用户为属于一个固定规则组的 DLL 设置自定义加载顺序
- **THEN** 该 DLL 在传给 Wine 的最终配置中只有一条有效规则，使用自定义顺序
- **AND** 同组的其他 DLL 使用各自原有规则

#### Scenario: Hangover 控制器库的加载顺序

- **WHEN** 用户为 Hangover 的受管理控制器 DLL 配置纯原生顺序
- **THEN** 编辑时提示该模块支持的顺序，启动校验拦截不合法的已保存值

#### Scenario: 移除自定义项后启动

- **WHEN** 用户移除一个自定义条目并保存，再启动同一游戏
- **THEN** 对应 DLL 恢复使用固定规则或 Wine 默认顺序
