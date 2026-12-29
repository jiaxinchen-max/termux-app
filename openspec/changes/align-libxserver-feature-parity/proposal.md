# 对齐 libxserver 独立后端功能

## 目标与来源

将 Termux packages 环境中基于 Xorg 扩展的独立 XServer 组件统一称为 `libxserver`，补齐它与 App 内置 XServer 之间已确认的功能缺口。命名范围按独立项目/组件规划；这里的 libxserver 不表示现有独立服务已经是一个同名共享库。现有服务实际构建为 `Xlorie` 可执行文件，不能据此把 App 的 `libXlorie.so` 当作同一个组件改名。

用户已要求功能对齐、使用 libxserver 名称，并提供编译机；本方案仍待 Stage 1/2 确认。没有修改业务代码、切换分支、发布组件或推送。

## 当前证据

- App 基线为 `31965649c1374ad85d874985b6b6cf322b678813`，已核对远端 `master-x11-submodule-tmp` 同值。
- App 固定独立 XServer 发布为 r9，源码为 `ebf4a76b8e0f24c69a820c1043dc11f9cb92c39b`；普通 `main` 分支不含这套 `hw/lorie` 扩展。
- 编译机 `120.24.191.156:7013`，用户 `builder`，工作空间 `/workspace`。现有 `/workspace/xserver` 是更早的 termuxdc 源码，xorg-server 配方仍为 revision 5；必须从已发布 r9 的正确基线派生构建输入。
- 独立服务缺失手写笔处理及焦点通知；剪贴板响应已发送但 App 外部桥接没有接收分发；共享 GPU copy entry 的 `sourceEncoding` 定义不同；Vortek 被 Java 与 shell 明确限制为内置服务。
- `/workspace/termux-packages` 与本地七个原生子模块均有既有改动，必须保留。

## 用户可见行为

1. 设置和安装任务中将独立扩展后端显示为 libxserver，内置服务显示为 Termux:X11，日志能区分实际后端。
2. 独立后端支持双向文本剪贴板、窗口焦点切换后的输入法刷新、手写笔压力/倾斜/橡皮擦及启停。
3. 独立后端可通过真实窗口与缓冲区 IPC 使用 Vortek；只有完整探针通过后才能启动游戏，失败显示真实阶段和原因。
4. 鼠标、触控、Unicode、分辨率与刷新率，以及 App 已共享的缩放、控制器、键盘、截图、帧率显示继续走公共路径。

## 非目标

- 不更改 GPU 硬件能力，不宣称缺失 Vulkan 扩展的软件或游戏因此兼容。
- 不把独立服务的 glamor/GLX 实现整体替换为内置服务的渲染实现；不改写其他桌面后端。
- 不擅自重命名远端 GitHub 仓库、Debian 包名或上游可执行文件；本次没有创建第二个同功能服务的需求。
- 不处理旧数据兼容、旧值别名、目录迁移或失败时改用另一后端。

## 交付、风险与回滚

先完成协议、事件和 Vortek 实现及聚焦验证；原生组件在 `/workspace` 隔离构建，APK 在本地真实重编。组件发布、Git 提交推送、正式设备安装分别需要明确授权，批准实现不自动包含这些操作。

主要风险为 IPC 生命周期、JNI/线程阻塞、AHB 引用或 FD 泄漏、剪贴板消息长度、窗口销毁与异步 present 竞争，以及共享 termux-render 对 KWin/GNOME/Hyprland 的影响。必须验证受影响消费者；不能混入新旧协议。回滚按同一批源码、组件、APK 配套撤回，不提供旧协议兼容。

无 HTTP API 变更，`api_docs: N/A`。用户验收后完善 `docs/product/xserver-rendering.md`；当前 `product_docs: Required`、一致性 Pending。仓库缺少 Harness bootstrap、strict verify 脚本和 OpenSpec CLI，只能记录手工规划与审核，不能声称严格门禁已通过。
