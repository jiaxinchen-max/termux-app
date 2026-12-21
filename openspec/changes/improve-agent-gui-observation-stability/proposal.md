# GUI 工具观察稳定性优化

用户“优化一下”已批准上一轮排查提出的修复范围。本变更将该范围具体化，不扩展到计算器业务或自动重放输入。

修复动作完成后固定 100ms 截图易返回旧画面、连续截图尺寸不一致、GUI 失败原因笼统、Linux 运行日志误读 Android 模型的问题。保留前台、当前工程、单次帧令牌和人工输入中断保护。

不改变 HTTP API（api_docs: N/A）。产品能力文档为 docs/product/android-development.md，product_docs: Required，consistency: Pending；待最终验收后再定稿。
