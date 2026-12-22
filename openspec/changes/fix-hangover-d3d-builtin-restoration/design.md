# 设计

## 恢复流程
将 proot 的 D3D 清理实现放进现有 proot_dxvk_runtime.sh，共享一份受管理 DLL 列表。仅在 translator=hangover 时，从 rootfs_component_host 解析当前 SELECTED_CUSTOM_WINE_ROOT（内置为 /usr）下 lib/wine 的架构目录；预检两种架构的 wined3d.dll 及所有存在的受管理 DLL 的 PE/DLL 标志和机器类型，拒绝损坏、符号链接和混合架构。未通过预检不删除目标文件。
清理旧 D3D 文件后，以当前 Hangover 的 ARM64 内置文件恢复 system32，以其 x86 内置文件恢复 syswow64；目标叶子先解除链接再复制，保留 Wine 内置标记。随后既有 DXVK 流程覆盖自己提供的文件，wined3d 等未由 DXVK 提供的依赖留在 prefix。切回内置 WineD3D 也复用恢复流程。仅操作当前 prefix，源组件只读。复制失败通过既有 terminal_failure 生成明确启动错误。

## 验证
使用实际生产函数测试：清理并恢复内置文件、DXVK 覆盖后依赖仍在、多次切换、非 Hangover 行为、来自不同自定义 Wine 的源选择、源缺失/错误架构/符号链接在清理前拒绝、目标符号链接不被跟随。以真机所选 Hangover 的实际 DLL 验证函数，在隔离 prefix 中检查加载结果，禁止冒充完整游戏验收。构建 APK 并核对脚本内容、签名和 testOnly。

## 风险与回退
每次启动只复制有限的内置 D3D 文件，再覆盖 DXVK；不会运行 wineboot 或替换整个 prefix。新代码若失败明确停止，重试可重新复制。回退为撤销本次脚本变更，不涉及源资产或历史数据迁移。不更改原生源码和已有子模块脏改动。
