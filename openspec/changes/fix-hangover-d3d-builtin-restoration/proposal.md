# 修复 Hangover 的 D3D 内置依赖恢复

## 问题与授权
小米11的 Hangover 11.16 在 DXVK 启动前清理了 prefix 中的 wined3d.dll，却未恢复所选 Wine 自带的版本。GuJian2 的 d3dcompiler_43 导入链因此报 c0000135。普通 proot Wine 的 shaderInt64 问题，用户已确认切到 Turnip 6.7 正常，不再纳入本次修改。
用户在已说明上述原因和修复方向后明确要求“proot切到6.7之后正常了,修复hangover”，确认本次修复范围。实施前记录本提案、设计、规格、任务；不再次请求相同范围授权。

## 范围
Hangover 清理上一次 D3D 层后恢复当前 Wine 的内置 D3D DLL；随后照常覆盖本次选择的 DXVK。使用 aarch64-windows 对应 system32，i386-windows 对应 syswow64，禁止混入其他 Wine 或错误架构。缺失或损坏的恢复源必须在清理前失败。普通 Box64/FEX 和 glibc 启动行为保持原样，不改组件选择与 UI，不重建用户 prefix。

## 文档和交付
api_docs=N/A，无 HTTP 契约变化。product_docs=Required，能力文档目标 docs/product/wine-runtime.md（当前缺失，验收后补齐），consistency=Pending。交付聚焦回归、真机隔离探针及保持原文件名、无 testOnly 的候选 APK；不自动安装、发布、推送或归档。仓库 Harness 工具缺失，严格门禁据实标记不可执行。
