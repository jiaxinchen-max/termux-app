# GUI 观察稳定性优化交付

用户已授权实施 investigate-agent-gui-stability 的修复范围。已完成有界只读画面观察（区分序列完成、像素变化和应用确认）、截图尺度继承、结构化 GUI 拒绝与不确定执行结果、Linux runtime 日志路由及模型操作指导。原前台/帧/连接/人工输入保护保留，无动作自动重放。

17 项 Java 和 9 项 Node 聚焦测试通过；新增延迟 GTK 回显设备回归，其 Java 编译通过，设备执行和 GTK 源码编译未开展。主 APK 编译通过，交付包使用原文件名、原签名且无 testOnly，ZIP 完整性、16KiB 对齐、所有应用载荷与 Gradle 包等价、新适配器和新 Java 类存在均已确认。复用既有 X11 原生输出，未修改脏原生子模块。

下载文件：/home/user/workspace/artifacts/agent-gui-observation/termux-app_apt-android-7-debug_arm64-v8a.apk

未安装/部署、提交/推送或归档；未改设备现有计算器工程。用户安装后重新启动 Agent 会话加载新工具。历史底层延迟成因未定位，像素变化仍不代表应用确认。严格门禁因仓库脚本与 OpenSpec CLI 缺失不可用；设备验收与产品一致性 Pending。

用户本轮明确要求“推送代码”，已授权本次提交并推送至 master-x11-submodule-tmp。设备验收、产品文档定稿、部署与归档仍待授权或完成。
