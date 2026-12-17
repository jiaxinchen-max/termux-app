# 修复 IDE Qt 运行时依赖不同步

## 问题

模拟器 8055 的仓库 Qt 6.12.1 需要 `libcrypto.so.4`，但已安装 OpenSSL 3.6.5 只提供 `.so.3`。Qt 包的 OpenSSL 依赖没有最低版本，重复准备无法升级旧依赖。`uic`、`rcc` 无法启动，构建前置检查隐藏实际加载错误，反复显示通用 Qt 依赖缺失。证据见 `.harness/runs/investigate-ide-qt-runtime-dependency/`。

## 已确认范围

用户在获知诊断、定向升级及兼容包模拟结果后明确要求“据此修复”。本变更将该确认范围落实为规划：主动准备不可用的标准仓库 Qt 时定向选择 OpenSSL；检查失败保留实际加载错误；通过包管理器修复 8055 并验证 Qt 工具与独立示例编译。不扩展到全量依赖升级、Qt 二进制补丁、用户工程修改、APK 部署或其他设备。

## 约束与交付

用户进一步要求“将这个修复落实到工具链安装链路”。沿用已确认变更，明确将 OpenSSL 列入 Qt 安装依赖，并补强全新安装、安装后真实校验和重复准备测试。已核对 UI 的 `confirmPrepareTools`、`runLinux`、服务及 Agent 均使用同一生产脚本；不另建旁路安装命令，也不修改无关 Android 工具链配置。

保持健康环境不联网复用、普通构建不维护包、定制桌面 Qt 保护、禁止自动移除包、保留配置及失败停止。代码改动限原生工具链脚本及聚焦测试。HTTP 契约不变，`api_docs: N/A`；用户可见工具链行为改变，`product_docs: Required`，最终验收后维护 `docs/product/android-development.md`，当前一致性 Pending。

包维护影响 Termux 共享环境；APT 模拟会升级 OpenSSL 并安装 OpenSSL 3 兼容包，不移除包。源码可撤销本次差异；设备不自动卸载或降级。Harness 引导、严格门禁及 OpenSpec CLI 缺失，采用人工规划与直接自审，如实保留验证限制。不提交、推送或归档。
