# Agent模型目录兼容接口

状态：已实现并通过聚焦验证（detect-agent-model-context-window），尚未安装主APK。这是Android客户端消费的第三方只读接口，不新增本项目服务端路由。验证记录见.harness/runs/detect-agent-model-context-window/verification-evidence.json。

- 首选GET `<配置baseUrl>/models`，响应支持`data`数组、`id`标识，也支持`models`数组、`key`标识。
- 标准目录没有当前模型的有效容量或不可用时，允许GET同服务原生`/api/v1/models`。配置末尾`/v1`替换为`/api/v1`；保留反代路径前缀。已有`/api/v1`不重复请求同一URL。
- 认证复用配置的Bearer凭据，经curl标准输入配置传入；不写命令行、环境、响应文件或日志。禁止重定向和跨源请求。
- 容量优先级：精确加载实例`loaded_instances[].config.context_length`，实际加载容量，模型级`context_length`、`context_window`、`max_context_length`。精确匹配ID/返回的变体/实例，排除embedding，仅接受8192～2097152整数。
- 401/403停止探测；其他不支持、无效响应、无当前模型或无容量最终采用连接设置。自动检测有单独5秒网络预算，正API超时更短时从严；随后仍需回收所属进程，受控设备超时场景总耗时约5.8秒。取消会中止并回收所属查询。正常聊天API超时和输出策略不变。
- 手工模型列表沿用配置API时限，可兼容两种目录；不加载模型、不调用推理、不改变已保存的回退窗口。

客户端恢复补充（fix-agent-context-recovery）：新用户轮次及手动整理前重新探测，元数据查询在后台执行；同一引擎闲置时先更新容量再发送本轮请求。探测无有效容量时优先复用同连接、端点、模型及凭据身份的最近验证缓存（24小时、最多32项），之后才采用连接设置。新的较小实际窗口优先于缓存；过期或身份不匹配的缓存不使用。来源显示在上下文tooltip，回退与恢复显示简短通知。HTTP路由、认证和容量解析契约不变，保存的连接设置及默认运行限额不变。
