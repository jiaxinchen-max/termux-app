# Wine 生命周期和诊断

## ADDED Requirements

### Requirement: 清理受限目录并保持失败可重试
清理 SHALL 仅限已授权的应用私有树，SHALL 不跟随符号链接；当前用户持有的目录缺 owner rwx 时 SHALL 在删除时补齐。真实失败 SHALL 保留卸载 pending 并记录具体路径及属性，全部完成才移除标记；目标已不存在 SHALL 按幂等成功处理。

#### Scenario: 当前组件目录权限限制
- WHEN 卸载拥有的组件，子目录缺 owner 读写执行
- THEN 删除恢复必要 owner 权限并完成；其他组件和链接目标不变。

### Requirement: 当前容器与准备状态一致
启动和编辑就绪判断 SHALL 检查当前配置绑定的容器及准备快照。缺失或不一致 SHALL 明确要求通过现有保存流程重新准备，SHALL 不猜测重建、迁移或兼容旧数据。Hangover SHALL 保持 ARM64 Wine 路径。

### Requirement: 诊断按来源覆盖
诊断 SHALL 为注册的任务、事件、日志来源分配有界采集机会，SHALL 优先失败任务并保留关联证据；空依赖文件 SHALL 合并为关系摘要。单来源拥挤 SHALL 不挤掉其他来源，整体条目/字节上限和白名单保持有效。

#### Scenario: 大量准备记录与依赖标记
- WHEN 每种任务来源有数十条记录及空依赖文件
- THEN 组件、RootFS、Prefix、launch 任务/事件/日志均有采集机会，遗漏明确记录。
