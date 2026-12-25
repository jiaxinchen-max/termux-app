# Agent 长会话模型接口契约

状态：**已按用户确认方案实现；本地回归及固定 SDK 模拟验证通过，设备及真实模型服务验收待进行**。对应 `openspec/changes/optimize-agent-long-session-latency/`。这是 Android 客户端消费的第三方接口，不增加项目服务端路由。

## 模型目录调用时序

目录 URL、Bearer 认证、响应解析和最多 5 秒探测预算沿用 `agent-model-discovery.md`。当前调度：同连接/端点/模型/凭据身份成功探测后直接复用，不定时失效；失败后 30 秒内避免重复探测。仅首次无有效结果、身份变化、用户主动刷新或明确上下文超限后重新探测；手动整理不额外探测。取消不产生负缓存，新发现较小窗口优先。

模型规格上限通常固定；自托管服务可能调整实际加载容量或同名路由。配置未变时优先减少网络等待，相关外部变化由主动刷新或明确超限后的重新探测反映，不因时间流逝或已用 token 增加而假设模型规格改变。

同目录接口文档已同步当前调用时序；不增加旧缓存格式或历史会话迁移。

## 流式推理请求

- 继续使用配置端点的 `POST /chat/completions`（相对于规范化 baseUrl），认证和禁止泄露凭据的边界不变。
- 保留 `model`、`messages`、`tools`、`stream=true` 和用户输出/思考参数策略，请求 `stream_options: {include_usage: true}`。
- 固定指令及工具顺序确定，可变上下文以明确标识的快照追加；快照不是授权，不修改工具调用与结果的配对。
- SDK 对已支持端点的缓存 key 使用稳定不透明会话标识，不含凭据、工程路径或正文。不强制未知端点支持专用缓存参数，不强制长期缓存。
- 只有在有效输出前明确以 400/422 拒绝用量可选字段，才允许一次去掉该字段的能力降级；认证、限流、一般参数错误、超限和取消不适用。记住本次拒绝最多 5 分钟，按连接身份隔离，不持久化密钥。

## 流式响应和客户端事件

继续使用 SDK 解析 SSE，消费服务实际返回的 `usage.prompt_tokens`、`usage.completion_tokens`、`usage.prompt_tokens_details.cached_tokens` 及当前 SDK 支持的提供商计数。保留字段是否存在的语义，缺失、畸形或取消前未收到结尾用量不得伪造为零。只接受非负安全整数；缓存读/写不能超过已知输入。`input_tokens` 保留服务 `prompt_tokens` 的包含缓存总输入语义，不能拿 SDK 扣除缓存后的净输入作命中率分母。提供商把写入包含在 cached_tokens 中时，按固定 SDK 语义扣除本次写入。缺失字段在事件中为 null，不能以 SDK 的初始化零值替代。

当前桥接契约事件 `request_metrics`：包含 `request_id`、`attempt`、`purpose`、状态以及可选的 `first_response_ms`、`first_text_ms`、`elapsed_ms`、输入/输出/缓存 token 和字段存在性。仅传统计，不传原始提示、SSE、认证或私密路径。用途区分主任务、摘要和子任务；重试逐次统计，最终尝试输入用于上下文校准，重试消耗单独统计。

每次真实尝试在 SDK 完成事件前发出统计，request_id 与 attempt 共同确定归属；status 为 stop/toolUse/length/error/aborted/correcting。首响应以正文、思考或工具参数的非空 delta 为准，首字单独记录；时间使用单调时钟。窗口准备耗时由 Android 单独计量。

状态 tooltip 展示最近主请求详情；服务未返回则显示“未返回”，无正文则显示未产生正文。不由本地估算制造命中量，不承诺同一输入必然命中缓存。

## 官方依据与待验证项

- OpenAI 提示词缓存：https://developers.openai.com/api/docs/guides/prompt-caching
- Chat Completions 请求/流式用量：https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create

已实际读取官方页面确认前缀复用和 include_usage 语义。尚未验证用户配置服务是否回传这些字段或命中缓存；不得将 SSE 模拟用例当成真实供应商提速数据。不增加旧数据、旧字段或旧目录迁移。

## 实现与验证边界

固定依赖为 pi-coding-agent 0.73.1 / OpenAI 6.26.0。适配器在 OpenAI 客户端已解析流边界读取计数，不替换 SSE 解析器、不修改上游包。追加快照先等待 SDK 当前消息保存队列完成，使用现有 custom_message 日志和相同时间戳，避免重启后顺序与检查点指纹变化。上游接口变化会明确失败，不增加其他版本兜底。

本地模拟服务验证覆盖连续轮次的实际 HTTP 消息前缀、工具期间快照唯一、规则更新、整理与进程重启、严格单次用量降级。自动测试不证明真实服务已命中缓存或延迟改善；真实缓存与设备验收仍为待验证。
