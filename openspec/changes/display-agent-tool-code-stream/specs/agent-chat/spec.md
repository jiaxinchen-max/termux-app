## ADDED Requirements

### Requirement: 工具代码实时可见
对write和edit工具调用，用户必须在文件执行前看见已收到的代码参数，所有运行模式共用同一显示能力。

#### Scenario: 自动接受编辑生成长代码
- **WHEN** 模型分片生成write.content或edit.edits[].oldText/newText（含SDK接受的旧版顶层字段）
- **THEN** 同一调用的代码预览以稳定消息逐步更新，生成时默认展开，完成后可折叠
- **AND** 手动收起或展开必须在后续更新中保留，生成预览不等于执行成功。

#### Scenario: 工具调用中断或失败
- **WHEN** 用户取消、连接错误或工具失败
- **THEN** 已显示的代码保留，生成状态终止，不宣称文件修改成功。

### Requirement: 历史代码预览可恢复
#### Scenario: 重开含文件修改的会话
- **WHEN** SDK journal包含write/edit调用参数和结果
- **THEN** 会话恢复可折叠的代码预览及执行结果，自然文本和思考边界不变，不改写journal。

### Requirement: 不因预览扩大工具授权
#### Scenario: 各模式接受相同代码流
- **WHEN** 当前为manual、accept_edits或auto
- **THEN** 预览内容相同，执行仍遵循原有审批；分片不能提前触发文件修改。


### Requirement: 正式edit参数完整显示
#### Scenario: 单次调用修改同文件多处
- **WHEN** SDK生成`edits`数组或其可解析JSON字符串，包含多对oldText/newText
- **THEN** 同一调用保留一个稳定代码气泡，各处修改的前后内容按原顺序展示，完成后及历史重开结果一致
- **AND** 保留既有顶层字段支持，空字符串视为合法删除或插入，缺失内容明确提示，不显示空的修改标题作为完成预览。
