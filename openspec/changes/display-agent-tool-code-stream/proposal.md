# 工具代码生成预览

用户已批准修复：write/edit的代码参数在生成过程中未进入会话显示，自动接受编辑时仅看到等待状态和执行结果。对manual、accept_edits、auto复用相同显示路径，不改变授权与执行规则。

范围：调用级稳定代码预览，生成中展开，完成后可折叠，尊重手动展开/收起；历史从原有SDK journal恢复。保留自然消息与既有节流，避免抖动。不新增依赖、不自动安装主APK、不推送或归档。

HTTP API不变，api_docs为N/A。用户可见能力变化，product_docs为Required，候选路径docs/product/agent-chat.md，验收前一致性Pending。仓库没有该产品文档，验收后再创建规范知识，不提前宣称已完成。
