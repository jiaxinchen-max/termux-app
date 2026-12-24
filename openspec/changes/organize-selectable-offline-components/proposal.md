# 离线恢复包分类目录与选择性安装

## 目标

用户要求“将恢复包按照组件种类分文件夹保存，保持和前端多级菜单相同的结构，支持一下选择性安装”。保留一个完整恢复包，包内按组件菜单分目录；导入后按同一层级浏览、勾选分类或具体版本，并只安装最终确认的集合。

## 当前依据

- 当前 APK 固化索引含 85 项运行组件，摘要为 `d5dfaf7f6bfc8f93c27204d545f7bbfb1060460bc19cd79065d2f1abc0168da2`。最新编译机恢复包为 1,719,540,220 字节，已包含精简 Wine 10 v3 与 prefix v4。
- `OfflineBundleManifest.path` 固定为 `artifacts/<id>-<version>.archive`；`OfflineComponentsPage` 平铺预览，安装入口没有选择集合；`OfflineBundleRunner` 遍历整个清单。
- 图形驱动菜单已有 Turnip / Zink、Vortek、VirGL；DirectX 菜单已有 DXVK、DXVK GPL Async、VKD3D、WineD3D。分类须保留这些层级。
- `WineComponentCleanup.componentIds` 定义 Wine 重装会删除的自有 prefix，不能只过滤循环而遗漏这些连带影响。

## 变更范围

1. 建立一份 App 与 Python 打包器共用的受控分类表，覆盖全部 85 个 ID。共享组件只存一份，后端适用性作为条目属性。
2. 使用新版本离线清单，路径改为“分类目录/原组件归档文件名”。外层继续支持 7z、ZIP/ZIP64，保持所有内部归档字节、组件 ID 与安装目标不变。
3. 离线页面复用现有设置多级导航，提供分类全选、半选状态、版本勾选、全选/清空、已选数量及大小；默认不勾选。
4. 选择 Wine 时自动纳入它重装会清理的包内自有 prefix，明确显示关联原因及最终清单；缺失关联载荷时在卸载前阻止该选择执行。不扩展成自动创建完整运行环境或猜测运行参数。
5. 只为最终选择集合校验暂存、检查安装工具、计算安装空间并执行先卸载再安装；未选组件不进入安装或卸载链路。实心 7z 可能仍需顺序解码，但未选载荷不暂存。
6. 确认实施后在编译机复用验证缓存重新打包，并以当前 App 生产读取器验证全量和子集。APK 按既有要求在本地编译。

## 不包含

不兼容旧平铺离线包、不迁移旧任务记录、不增加网络回退；不去重、不重打内部归档、不重命名组件，不更改 ARM Hangover 与普通 PRoot Wine 的 ABI 约束。不增加 IDE、apt/npm 等不在运行索引中的资源。不在此阶段提交推送、发布外部资产或自动安装到手机。

## 文档与授权

HTTP API 文档为 N/A：只修改本地归档、资产元数据、界面和前台任务契约，不修改 HTTP 方法、路径或服务端请求响应。产品文档为 Required，用户验收后维护能力文档 `docs/product/component-management.md`，当前该文档尚不存在，不提前把规划写成既有功能。

本轮完成规划与直接审查后等待用户确认，再修改业务代码。当前处于与远端 `master-x11-submodule-tmp` 一致的 detached HEAD；保留已有 Wine 精简改动和 7 个 dirty X11 子模块，不还原、不提交、不推送。Harness 引导文件、strict gate、baseline specs、OpenSpec CLI 缺失，人工落盘四件套并明确记录 Unavailable。
