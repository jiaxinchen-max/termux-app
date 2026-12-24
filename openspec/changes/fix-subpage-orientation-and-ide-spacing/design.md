# 子页面方向继承与 IDE 内容起点设计

## 已有实现

`AppUiActivity.onCreate` 已在 `super.onCreate` 前调用 `AppUiOrientation.apply`，恢复时继续应用保存的 App 方向。上次五个根 Activity 额外在清单声明 `screenOrientation="behind"`，让 Android 在启动事务中先继承前页方向，而不是等 Java 生命周期才改变方向。

本次清单审查发现以下八个普通子页面均继承 `AppUiActivity`，其中 IDE 工作区通过 `IdeActivity` 间接继承，但均未声明初始方向：

| 页面 | Activity |
| --- | --- |
| 游戏编辑 | GameDetailActivity |
| 运行参数 | GameRuntimeOptionsActivity |
| 组件选择 | RuntimeComponentVersionsActivity |
| 游戏资源 | GameAssetsActivity |
| 目录重新授权 | GameReauthorizeActivity |
| 桌面创建 | DesktopCreateActivity |
| 网络文件浏览 | NetworkFileBrowserActivity |
| IDE 工作区 | IdeWorkspaceActivity |

另有两类需要单独审查：`GameLaunchActivity` 在普通启动进度阶段遵循 App 方向，进入原生游戏窗口阶段通过 `applyAppOrientation` 覆盖为游戏方向；`IdeLinuxRunActivity` 是接收请求后立即转发 IDE 工作区的兼容入口，没有持久内容。`GameSessionActivity` 与 `DesktopSessionActivity` 是独立会话，不属于普通 App 页面。

## 初始窗口策略

普通子页面沿用根页面的清单初始方向继承，同时保留公共基类提前申请保存方向的实现。不在每个子页面新增重复 `onResume` 方向代码，也不将 `configChanges` 批量复制到原本依赖重建的页面。

分类审查启动过渡页与无界面转发入口：为初始 App 导航事务提供一致方向，明确保留游戏启动后切换独立方向的逻辑。外部文档选择器及系统授权界面的方向由系统负责，本变更保证返回后的 App 方向和草稿恢复，不承诺控制外部页面。

不覆盖全局 Configuration，不无限等待目标方向/尺寸，不使用延时或首帧阻塞掩盖系统旋转。分屏或系统拒绝方向请求时接受实际配置并正常显示。

## IDE 布局

`IdeActivity` 的根工具栏已经承载根标签，欢迎页标题处于 GONE，单纯再次隐藏标题不能解决内容起点空白。`IdeWelcomeView` 的顶部 24dp、固定最小高度与居中需要一起处理。

手动横屏下欢迎内容改为顶部对齐，取消欢迎容器的固定最小高度约束，顶部采用统一 8dp 小间距；检查标签/标题控件自身内边距，避免小间距叠加成独立空行。保留图标、项目入口、最近项目及原有左右分组，不因压缩空白删减功能。窄窗口内容可滚动，大字体不裁切。竖屏保持合理间距，不强制套用横屏双列。

验证需测量合并工具栏底部至首个实际内容的位置，以及中间所有可见控件的高度，覆盖空项目、已有项目、工具/任务页面往返。不能只断言 `toolbarTabs` 的 parent 正确。

## 修改边界与受保护路径

预计业务路径限于 `termux-ui/src/main/AndroidManifest.xml`、`IdeWelcomeView.java`，按调查结果必要时调整 `IdeActivity.java` 或公共方向 helper，并补聚焦回归。`app` 的最终合并清单只做验证，除非发现当前清单覆盖导致声明丢失。

Activity、Service、任务状态、shell、X11、输入、存储和下载边界：仅 Activity 导航初始方向与欢迎页布局改变；现有 Service、任务执行、shell 资产、X11 原生、输入派发、存储授权及组件下载保持既有实现。游戏启动页的独立方向覆盖是明确的兼容边界，必须单测及源码审查。

仓库未提供 Harness protected-path 策略文件，无法引用真实 policy id，记录为不可用而非自行编造。清单变更只涉及已声明 Activity 的方向字段，不修改 exported、权限或 intent-filter。若实施中需要扩展到会话、权限、原生或执行链路，应先更新方案和确认范围。

## 测试、设备与回滚

新增可失败回归覆盖：普通子页清单完整性；间接继承的 IDE 工作区；启动页自定义方向；保存横屏且系统锁竖屏下初次进入/返回；游戏编辑未保存草稿在方向变化后恢复；IDE 欢迎页实际内容起点、窄横屏、大字体及工具/任务操作。

复用已有方向与统一工具栏回归，不把 API 28 既有主题失败标为通过。编译 APK 后检查合并清单、签名、对齐、原文件名与 testOnly。用户手动安装后，在小米 11 对普通子页首次进入、返回、已有页面复用进行录屏和系统旋转日志核对；设备未验证就记录 Pending。

回滚仅撤销此次具体清单方向字段、欢迎页布局和对应测试；保持先前根页面修复以及当前未提交的控制器/Hangover 差异。最终产品知识更新与归档等待用户验收。

## 2026-12-24 工作区内容起点补修

保存 IDE 根工具栏引用。进入工作区时将整个空工具栏设为 GONE，使工作区从安全区内的内容起点直接开始；通用 reset 页面恢复工具栏，以保留独立任务及设置页的标题和操作。工作区自身的左侧操作栏及面板标题不变，欢迎页横屏合并导航不变。回归测量工作区实际起点，覆盖横竖屏、重建、工作区任务面板开关，以及欢迎页独立任务和设置往返。回滚仅撤销工具栏引用及两处可见性切换；不调整全局 Insets 或方向。
