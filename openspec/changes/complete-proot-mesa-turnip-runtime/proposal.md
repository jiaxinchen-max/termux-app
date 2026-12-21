# 补齐 proot Mesa/Turnip 能力

## 问题与授权
proot 仅提供 VirGL/LLVMpipe，Turnip 被菜单和组件策略同时屏蔽，启动脚本残留分支没有独立组件挂载。用户在已列出的排查修复范围上明确要求“补全 proot 的相关能力”，不考虑历史数据，并特别要求区分 ARM64 Hangover 与普通 Wine/Box64。此授权覆盖本方案的本地实施。

## 范围
增加 Turnip 版本安装、规范化载荷、冻结挂载、guest ICD、依赖验证和启动错误反馈。逐个核验现有六个 ARM64 glibc/KGSL 载荷后共享资产，保持原组件 ID 与文件名。保留 Mesa VirGL 的独立版本入口。Hangover 不启动外部 Box64；第三方 DXVK 按 Windows PE ABI 选择（同包 ARM64EC 优先，支持 x64/x86），不以 Unix ARM64 架构整体禁用；普通 Wine/Proton 保持 Box64 翻译链。此处由后续 `complete-hangover-dxvk-readiness` 修正。

## 文档分类
不修改 HTTP 契约，api_docs=N/A。product_docs=Required，验收后新增能力文档 docs/product/wine-runtime.md，consistency=Pending。不进行历史迁移、不部署、不发布资产、不提交推送、不归档。
