## ADDED Requirements

### Requirement: 完整的构建操作入口

工作区 MUST 提供可发现的 Project / Module Clean、Make、Build、Rebuild 操作，保留构建 APK、通用 Gradle 任务及清除输出。

#### Scenario: 项目操作

- **WHEN** 用户打开构建操作面板
- **THEN** 显示 Project 的四个操作及实际目标任务，覆盖所有支持该操作的已同步模块，去重并使用稳定顺序

#### Scenario: 模块操作

- **WHEN** 用户选择根或嵌套模块
- **THEN** Module 四个操作仅规划该模块任务，允许 Gradle 解析依赖；不存在的任务禁用，不用模糊名称猜测替代

#### Scenario: Make 与 Build

- **WHEN** 执行 Make
- **THEN** Android 模块使用当前同步变体的 assemble，其他模块使用实际 assemble，保留已有输出供增量判断
- **WHEN** 执行 Build
- **THEN** 使用实际 build 任务及 Gradle 定义的检查，不等同于仅构建 APK

### Requirement: Rebuild 的阶段顺序

Rebuild MUST 在同一受监督任务内先完成所选范围全部 Clean，再运行 Build。缺少必要清理任务时拒绝，失败或取消不得启动后续阶段。

#### Scenario: 清理失败或阶段间取消

- **WHEN** Clean 失败或开始 Build 前用户已取消
- **THEN** Build 不运行，作业记录失败或取消，已有日志保留

### Requirement: 执行边界与兼容性

宿主 MUST 在执行时校验模型、时间戳、操作及模块，保存文件并复用取消、日志、任务互斥与恢复。扩展批量参数不得放宽原单任务入口。

#### Scenario: 旧模型或非法请求

- **WHEN** 模型已变化、模块不存在或操作不受支持
- **THEN** 启动任何 Gradle 进程之前拒绝，提示重新同步或选择

#### Scenario: 参数与产物

- **WHEN** 执行包含空格或特殊字符的全限定任务名
- **THEN** 作为独立参数传入，不执行 shell 字符串；批量模式仅接收任务和原有允许的 Gradle 选项
- **WHEN** 通用操作成功
- **THEN** Gradle 产物保留在项目目录；原构建 APK 快照和导出仍通过原入口提供

#### Scenario: 清除日志

- **WHEN** 打开构建日志或运行日志
- **THEN** 工具栏提供清除输出；构建日志清除显示但保留文件，运行日志清空当前缓冲，后续日志继续接收
