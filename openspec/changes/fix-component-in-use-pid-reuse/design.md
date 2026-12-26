# 设计

## 调用链与实施

离线恢复经 `OfflineBundleRunner`、`ComponentReinstallTransaction.prepare` 进入 `ComponentMutationStop.stop`，网络重装与卸载也复用维护入口。删除 OpenGL 的占用拒绝分支，对每个引用组件的运行配置调用已有 `RuntimeEditingStop.game`。

该流程在锁内先写取消标记并将未终结启动任务置为 CANCELLED，再以容器前缀、启动/安装规格路径调用 `forceStopRuntimeProcesses`；宿主现有 `RuntimeProcessKiller` 按同 UID 和会话路径识别进程及后代、发送强制终止信号并等待退出。终结记录也参与残留进程清理，但不重写记录，不使用历史 PID 判断是否允许重装。随后停止相关自定义组件安装任务，清理组件路径关联进程，由原事务执行卸载、安装。

保持关联范围：同容器共用 Wine 前缀的会话会一起停止，无关会话及其他 App 不应被终止。保留现有 active Wine 安装互斥；真正强停失败应上抛，调用方不得删除组件。失败后再次重装会重新执行强停和事务，不做旧数据兜底。

## 验证

回归覆盖：Zink、Vortek、VirGL、WineD3D 的强停；排队及运行中任务取消；终结任务的过期 PID 和无 PID 不阻断清理；强停错误传播及重试；无关组件不受影响；PRoot Wine 与 ARM Hangover 区别。结合现有真实 Linux 顽固进程树测试和重装事务测试，验证强停、卸载、安装顺序。

APK 在本地构建，校验 ARM64、原签名、无 testOnly、ZIP 完整性和索引。新 APK 未由用户安装前，设备验证标记为待验证。

## 风险、回滚与授权

重装将终止相关游戏，未保存的游戏进度可能丢失；这是用户明确要求的行为。回滚为本提交的反向补丁，无存储格式变化。不修改权限、Manifest、签名或原生子模块。用户已授权强停修复、编译、交付及提交推送。

仓库缺少 Harness 引导文件、verify.sh 与 OpenSpec CLI，严格门禁不可运行；记录实际聚焦测试、构建和直接审查证据，不冒充严格门禁通过。
