# 设计

## 根因

OfflineBundleRunner 通过 ComponentInstaller.installLocal 写入固定 versions/vN、.wine-component.properties 和 active.properties，publishRuntime 为 false。该设计允许多版本离线恢复而不按归档顺序覆盖宿主运行目录。

RuntimeComponentVersionsView.reload 先读取上述收据，再对全部 GLIBC 目录组件及宿主 OpenGL 组件无条件用 LocalGamesHost.isRuntimeComponentAvailable 覆盖结果。TermuxRuntimeComponentProbe 检查宿主安装元数据和运行载荷，反映启用后的可运行状态；尚未启用的离线载荷因此被误判。

GlibcRuntimeComponentPreparer 已有路径：宿主不可用但本地收据及目录存在时，调用 activateRuntimeDependency 后等待真实运行时就绪。本修复不能把全局宿主探测改成仅看私有收据，否则启动前检查会被绕过。

## 拟采用的最小修改

1. 对当前目录组件，以 ComponentInstallationReader 的有效收据、正式目录和相应组件载荷验证共同判断已安装；不要再被尚未发布的宿主状态覆盖。
2. 版本列表与操作详情使用同一个判断结果。收据缺失或载荷不完整必须不可选；已安装版本保留卸载、强制重装及当前选中展示。
3. 运行前继续调用既有按需准备及宿主探测。核查启动选择已恢复版本时只激活本地载荷，不重新走联网下载；如果实际实现需要调整其他消费者，限制在同一判断错误范围并重新记录影响。
4. 原有宿主内置版本没有目录收据时继续按实际宿主文件判断。PRoot、普通 Box64 Wine、ARM Hangover 按既有环境及架构策略隔离，不因本地有包暴露不支持的版本。
5. 为 PRoot／Hangover 所选的版本化 VirGLRenderer 补齐宿主准备职责：先验证本地源，通过已有宿主发布通道按需启用，再检查发布载荷就绪。绑定器继续不把 Bionic 宿主程序绑定到 GLIBC 容器内部；未启用、失败或载荷损坏不得直接放行。需覆盖初次准备和已准备容器重新启动／切换宿主版本的入口。
6. 普通安装的本地复用先依据有效收据与载荷；需要宿主发布时使用该本地源，不因未启用下载同一份包。显式强制重装仍严格先卸载后安装，不受普通安装的复用规则影响。

## 边界

Activity/View 只读取安装事实和提交既有操作；Service 继续拥有安装互斥、按需激活和失败传播。任务与恢复包 schema 不变。shell、X11、输入处理、正式目录及下载协议不改。不能修改 TermuxRuntimeComponentProbe 的全局可运行语义来掩盖列表问题。

## 验证

聚焦验证当前有效离线收据且宿主未启用时进入已安装列表，覆盖 Wine、Box64、DXVK、Turnip、Zink、VirGL；缺失载荷或无效收据仍不可用；已启用与内置项不回退；PRoot 宿主渲染器和 Hangover 过滤维持正确。

增加本地已恢复版本的准备验证：启动前从固定目录启用，不触发下载；启用失败不得报告就绪。执行相关 Java/UI 测试和本地 APK 编译，核验原签名、无 testOnly。设备安装由用户手动执行；新 APK 安装后通过版本菜单选择恢复项并启动验证。重装或删除设备组件需另获授权。

## 保护路径与工具限制

扩大检查后预计涉及 RuntimeComponentVersionsView、目录安装状态策略、PRoot 宿主渲染器准备入口、ComponentTaskForegroundService 的普通安装本地复用分支及聚焦测试，不修改 Manifest、签名、构建发布配置或子模块。仓库缺少保护路径策略清单，实施前复核实际差异；若发现保护路径先说明影响、回退与验证并取得批准。

仓库缺少 Harness 引导、严格校验脚本、基线 specs 和 OpenSpec CLI，当前文档按现有目录手工整理，不能声称运行过 CLI 或 strict-run。
