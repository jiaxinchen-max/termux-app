# 修复 Wine 组件选中状态并改进游戏库封面与摘要

## 背景与已确认问题

用户要求修复 VKD3D 页“所选版本尚未安装”误报，统一新 Turnip 名称格式，在未设置封面时从游戏 EXE 提取默认图标，并将游戏卡片的目录权限文字改为所用 D3D 组件。

基线为 `d3f0c4f8d34cf93dc72a5ad30b545341280258b8`，已通过无凭据远端查询核对 `master-x11-submodule-tmp` 一致。保持当前 detached checkout 及其他未跟踪工作。

源码与编译产物复现确认：`RuntimeComponentVersions.selectionForKind()` 未对 DXVK/VKD3D 互斥筛选。VKD3D 页收到已保存的 DXVK ID 后原样保留，`RuntimeComponentVersionsActivity.render()` 因该 ID 不在 VKD3D 已安装列表而显示缺失。小米11只读检查确认原生库存存在非空 `vkd3d.7z`，当前游戏保存的是 `shared-dxvk-gplasync-2.7.1-1`，因此该提示不能用来认定 VKD3D 未安装。组件存在与当前选用是不同事实。

基线源码和 APK 将 Mesa27 标为 `Turnip v6.6`，并无独立 v6.7 候选。用户已批准保留既有版本号，仅统一为 `turnip-v6.6` 格式；旧版名称保持不变。

基线 `GameArtworkLoader` 仅解码私有手动封面，没有可复用的 EXE 图标提取器。游戏库网格和列表共用 `renderGameRow()`，原先固定显示目录权限状态。

## 规划行为

1. 版本列表按真实组件类型/家族识别当前选择。其他家族的当前值不显示为本页缺失；同家族真实缺失继续显示，不能用隐藏所有报错代替状态校验。保持 DXVK / GPL Async 双入口及后端限制，浏览不修改 profile。
2. 新 Turnip 候选的索引、Host 名称、版本列表及摘要统一使用其他版本的 `turnip-vX.Y` 格式；版本号保留 v6.6。旧候选、ID、profileValue、文件名、URL、大小与摘要不变。
3. 封面优先级为手动封面、EXE 内嵌图标、现有占位图。只读解析选定 EXE 的 PE32/PE32+ 图标资源，后台有界解码并缓存；不运行 EXE，不写外部游戏目录，不覆盖手动封面。
4. 游戏卡片原权限行改为 `D3D：<当前所选组件名称>`，网格和列表一致；读取已保存 profile，与实际组件 ID 对应，不拿未保存表单或默认值替代。目录权限问题仍在启动面板、编辑页与启动预检中正常报告并阻断。

## 文档分类与实施边界

- `api_docs: N/A`：无 HTTP 契约变化，仅本地组件和只读文件处理/UI 行为。
- `product_docs: Required`：最终验收后更新或建立 `docs/product/wine-runtime.md`，并核对现有 `docs/domain/local-game-runtime.md` 的封面/组件与权限不变量；当前一致性为 Pending，不提前写成已交付产品事实。
- 共享组件页、EXE 解析器及封面缓存为重点评审范围；保护路径清单因仓库 Harness 文件缺失无法读取。影响、回滚和验证见 design.md。
- 本轮规划及实施范围已获用户批准，按本 change 的任务实施和验证。本次用户已单独授权提交并推送到既有 `master-x11-submodule-tmp` 分支；不包含设备安装、远端组件发布、归档或产品文档最终验收。

## 验证计划及限制

覆盖跨家族误报、真实缺失、Host/索引/自定义项、GLIBC/PRoot 限制、命名资源身份、PE 图标正常及损坏输入、封面优先级/缓存失效与卡片摘要。实施后运行聚焦 Java/Robolectric 回归并编译 APK；设备 UI 验证须明确区分已测和待测，不以主机测试代替。仓库缺少 Harness 引导、严格脚本、OpenSpec CLI、基线 specs 和产品文档目录，相关门禁为 Unavailable。

用户已批准本次规划与实施范围；本次仅统一新候选格式为 `turnip-v6.6`，不递增版本号。
