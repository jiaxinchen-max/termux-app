# 新建 Android 与 Linux 项目及 Linux 图形运行

## 目标

新建项目先选择 Android 或 Linux。Android 保留现有八种模板及 Gradle 流程；Linux 创建可在设备上构建和运行的桌面程序，并从 IDE 直接打开图形窗口，无需生成和安装 APK。

用户已确认同时支持 GTK 与 Qt，首版只使用 Termux 原生环境。模板采用 GTK 3（C）与 Qt 6 Widgets（C++），复用现有原生依赖；容器迁移后续另行规划。

## 拟议范围

- 统一项目类型选择，Linux 向导提供名称与框架设置，配置后在 Build 面板选择可执行目标，不显示 Android 包名、SDK 或 Gradle 参数。
- Linux 使用 CMake 与 Ninja，提供包含按钮与响应事件的最小图形示例。
- Build 根据项目类型路由，Linux 具备配置、增量构建、清理与重建；Run 保存、构建并运行本次成功产物，Stop 结束该次运行。
- 图形显示复用内置 X11 能力；运行日志、退出状态和错误在 IDE 可见。
- 最近项目、打开及导入识别 Linux 项目；旧 Android 项目继续兼容。

## 边界与文档

本次不接入 Android 自动安装、不实现 APK 免安装运行、不同时默认承诺两类 Linux ABI，也不将图形预览当作真实运行。首版不接入容器编译或运行。

无 HTTP 契约变化，`api_docs` 为不适用。涉及用户能力与流程，`product_docs` 为必需，目标文档为 `docs/product/android-development.md`，用户验收前不定稿。
