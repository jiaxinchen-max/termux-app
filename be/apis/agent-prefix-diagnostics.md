# Agent 前缀诊断接口

状态：实现及本地验证完成，真实服务和设备验收待进行。对应 `stabilize-agent-request-prefix-cache`。

沿用现有第三方 POST /chat/completions 请求，路由、认证和供应商参数不变。客户端在最终 SDK 请求边界计算私密消息指纹，不向服务增加缓存控制字段。

现有 request_metrics 事件增加 request_prefix 对象，包含比较状态、消息数量、共有前缀数量、从零开始的首次变化消息下标、前次 request_id/attempt 与固定设置变化。字段只含统计、状态及观察器随机密钥的 HMAC，不含消息原文；位置不能替代服务 token 计量，也不能证明服务端 KV 缓存命中。

消费可选 usage.completion_tokens_details.reasoning_tokens，校验非负安全整数且不超过有效输出量；缺失或无效为 null。新增 first_thinking_ms、first_tool_ms，沿用单调时钟，分别记录首次非空思考和工具参数输出。uncached_input_tokens 等于有效 input_tokens 减 cache_read_tokens，缺任一值即 null，不从消息长度估造。

## 请求前缀字段

| 字段 | 语义 |
| --- | --- |
| state | initial 首次；identical 消息相同；appended 仅追加；rewritten 已有消息变化；truncated 仅截短；unavailable 无法比较 |
| message_count / previous_message_count | 本次与前次消息数量；首次的前次数量为 null |
| shared_messages | 从首条起相同的完整消息数量；首次为 null |
| first_changed_message | 前次历史首次不同或被删除的消息下标；首次、相同、仅追加为 null |
| fixed_unchanged | 观察范围内固定设置是否与前次相同；首次为 null |
| fixed_fingerprint / messages_fingerprint | 仅在当前观察器内有比较意义的 HMAC，不在新会话或进程重启后复用 |
| previous_request_id / previous_attempt | 最近一次实际 post 尝试，包含失败尝试；首次为 null |
| reason | unavailable 时的 message_limit 或 unhashable；清空该身份的基线，下次按首次处理 |

固定设置观察范围为 model、tools、tool_choice、functions、function_call、response_format、chat_template_kwargs、reasoning_effort、enable_thinking、parallel_tool_calls。可选 stream_options 用量协商不参与此指纹。对象键排序后比较，数组顺序及消息值保留。每个观察器至多保留 8 个模型身份、每身份至多 4096 条消息摘要；超限不阻止模型请求。

## 用途、导出与整理

主任务和各子任务使用独立观察器，按端点、模型及凭据身份隔离。维护摘要每个逻辑调用独立统计，重试具有单独 attempt。诊断比较前次尝试而非前次成功。Java 侧只允许 UUID 标识、已知用途/状态、有效数值及 HMAC 字段进入日志；维护和子任务诊断不覆盖主任务 UI。

现有运行日志导出包含 ide/agent_request 记录。ide/agent_compaction 记录截图、手动或 token 触发原因及开始/完成/失败状态，不附加会话原文。工具截图结果超过 8 个时进入完整交换边界的摘要整理，保留最新两图所属交换；失败即停止本次发送，包含部分进度已提交后发生失败的情况，原始历史不删除。

原用量缺失/零值、重试归属、维护隔离和未知服务能力协商沿用 `agent-long-session.md`，不引入旧数据兼容。Node 123 项、Java/UI 32 项通过；固定 SDK 与本地 HTTP 服务验证 26 次请求、连续截图及整理边界。真实 LM Studio 缓存表现和设备体验未验证，产品文档待最终验收。

## 图形会话请求关联

状态：客户端实现及本地 HTTP 对照已完成，真实服务日志关联待验。对应 `reduce-agent-gui-round-trip-latency`。

现有流式 `POST /chat/completions` 请求可携带 `X-Client-Request-Id`，其值为本地 `request_id` 加连字符和从零开始的 `attempt`。HTTP 路径、认证、请求体和响应的必填内容沿用现有合同。服务可忽略此头。只有服务日志打印该头或同一已知流完成 ID 时，才能据此直接关联两侧请求。

`ide/agent_request` 增加 `client_request_id`、`provider_completion_id`、`image_count` 和 `image_tokens`。图像数量是最终请求中的图像块次数，含随会话回放的图像。图像用量仅接受服务可选 `usage.prompt_tokens_details.image_tokens` 的有效计数，与已有缓存字段分别校验。完成 ID 仅接受约定的 `chatcmpl-` 格式。服务缺失字段时保持未知，不估算图像编码耗时，不记录 URL 或图像内容。
