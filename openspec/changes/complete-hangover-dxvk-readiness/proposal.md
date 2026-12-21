# 补齐 Hangover DXVK 与 Turnip 准备完整性

## 问题与确认
上轮将 Hangover 的 DXVK 整体禁用，误把 ARM64 Unix Wine 与 Windows DLL 的 ABI 能力混为一谈；上游明确支持 x86、x64 和 ARM64EC DXVK。另已实机确认 Turnip active 目录可能只有原嵌套包，而准备链路只看安装记录，冻结时报 turnip_selected_library_missing。
用户在上述两项具体缺口说明后要求“补全一下”，确认本轮修复这两项既有能力。沿用当前任务分支，在实施前记录本次修订方案，不重新设计 UI，不增加历史数据迁移。

## 范围
Hangover 恢复 DXVK 和 GPLAsync 的选择、安装、冻结与启动；普通 Wine 使用 x64，Hangover 优先使用同包 ARM64EC，有效 x64 是受支持的显式兼容载荷；x86 进入 syswow64。proot 手动包支持上述架构组合，缺失或混合错误架构必须拒绝。保留 Hangover 自身模拟器，不额外加入独立 Box64。WineD3D 第三方版本和 VKD3D 的新适配不在本轮范围。
Turnip 按规范化文件校验就绪状态，缺失时走同版本正常提取安装，以新目录发布，不就地修改旧版本；失败明确停止。原始嵌套归档保持字节一致，glibc 激活逻辑保留。

## 文档与交付
api_docs=N/A，无 HTTP 契约变化。product_docs=Required，目标 docs/product/wine-runtime.md，最终验收前 consistency=Pending。交付聚焦测试、可用设备探针和保留原文件名且无 testOnly 的 APK；不自动安装 APK、发布资产、推送或归档。
