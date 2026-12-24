# 隔离无关游戏配置对组件安装的影响

## 问题与证据

2026-12-24 的诊断包记录：北京时间 09:35:40 和 09:35:57，`shared-vortek-client-r1` 的 127824 字节下载均已通过校验，但在安装激活前失败。两次调用链相同：`ComponentMutationStop.stop` → `FileRuntimeProfileRepository.list/read` → `RuntimeProfile.validateMaps` → `ZinkComponents.validateValue`，直接原因是 `zink_selection_invalid`，外层错误为 `invalid_runtime_profile`。

当前占用检查在判断组件是否与某游戏相关之前，先完整校验所有游戏的启动参数。一个无关配置的错误因而阻断其他组件安装。已使用当前本地编译类和临时目录中的合成配置复现；未接触手机文件。诊断导出未包含环境映射，不能确定现场无效 Zink 值或具体配置文件，不将其断言为某个旧值。尚未进入设备 Vulkan 初始化，不能以本次错误判断 GPU 兼容性。

## 拟修复范围

1. 将组件维护所需的当前配置归属、组件引用与完整启动配置校验分开；只有确认相关的会话才参与停机或占用判断。
2. 保留相关运行会话、安装任务及组件进程的保护。对存在活动消费者且无法确认归属的情况明确失败，不能简单吞掉配置异常继续覆盖。
3. 启动继续严格校验当前配置，不接纳无效 Zink 值；不迁移、不修补历史字段，不恢复已删除选项。
4. 错误诊断标明配置标识及稳定的原因码，避免所有失败只呈现 `invalid_runtime_profile`；不输出环境值或凭据。
5. 聚焦覆盖安装激活入口、相关/无关配置、真实占用、默认 Box64、PRoot/Hangover 及失败重试。本次不更改驱动载荷、GPU 特性或原生协议。

## 授权与交付

用户以“批准”确认本提案、设计、规格、任务和列明的修改范围。开始实施、验证并在本地构建保持原名、原签名且无 testOnly 的 APK，由用户手动安装。Git 提交推送、组件发布及设备安装分别等待对应授权。

无 HTTP API 合同变化，`api_docs=N/A`。产品行为涉及组件维护隔离，`product_docs=Required`，目标 `docs/product/wine-runtime.md`，验收前保持 Pending。当前已有 `docs/domain/local-game-runtime.md` 仅作为背景资料，未据此宣称新增行为已生效。
