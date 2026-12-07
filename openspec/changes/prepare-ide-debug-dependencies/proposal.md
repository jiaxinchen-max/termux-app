# 在准备工具链时一并安装调试依赖

## 原因与目标

用户要求“工具链安装时一次性将这些依赖装上”。当前准备脚本只安装通用编译工具，未包含 GDB，也未确认所选 JDK 具有 javac 和 jdk.jdi；调试启动时才发现缺失。

准备工具链将一次收集缺失的 GDB、Bash 与提供 mkfifo 的 coreutils，合并到现有 Termux 包安装事务。复用兼容的完整 JDK 17–21，缺失时补装 OpenJDK 17；准备和检测时验证 javac、jdk.jdi 及本机调试基础命令，失败不得显示全部就绪。

## 范围

仅修改 assets/ide/toolchain.sh、其现有行为测试，以及准备工具链确认文案的中英文资源。沿用用户主动点击准备工具链后的安装流程，不在 Debug 或查看工程时安装。APK 内置 JDI 助手继续复用，无需另行下载。

本次不扩展 GTK/Qt 图形库安装、Android 调试、容器、其他调试器或项目模板。既有普通 Build/Gradle 任务不新增 GDB/JDI 前置条件；不修改项目文件、不替用户静默切换自定义 JDK。

## 文档与验证

本地工具安装行为，无 HTTP 契约变化，api_docs 为 N/A。用户可见能力变化，product_docs 为 Required，最终验收后更新 docs/product/android-development.md；一致性保持 Pending。

验证覆盖缺失依赖的一次安装、已有工具跳过下载、JDI 缺失与自定义 JDK 错误、安装失败和安装后工具不可用、prepare/check 非零退出、普通 Gradle 不受影响。实际运行脚本配合受控工具替身，无网络、不改变开发机包管理器；真实包安装和新 APK 验收另记实际证据。

当前仓库缺 OpenSpec CLI、基线 specs、Harness 引导与 strict 脚本，手工形成规划与直接自审，不宣称严格门禁通过。规划四件套待用户确认后实施；未获本次 Git、安装或归档授权。
