# 自动检测模型上下文窗口

用户明确修正上一轮已批准窗口优化的容量来源：优先解析models接口的模型上下文容量，解析不到才采用连接设置。当前解析器仅识别data[].id且运行时从不查询容量，确实遗漏了用户提供的LM Studio models[].key、loaded_instances[].config.context_length和max_context_length。

补充支持两类目录响应、按当前模型精确匹配与实际加载窗口优先级；启动Agent时在后台进行有界只读元数据查询，再将有效窗口交给现有压缩策略。检测失败、无容量或不支持的服务回退连接设置；不重写用户配置，不按名称猜测，不加载模型，不修改运行限制默认值。

本轮用户明确指定行为，作为已批准上下文窗口优化的纠正性补充实施。外部只读HTTP兼容说明见be/apis/agent-model-discovery.md（已实现并有聚焦验证证据），产品知识docs/product/agent-context.md在最终验收后统一维护。
