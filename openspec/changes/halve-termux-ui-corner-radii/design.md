# 圆角减半设计

## 盘点及一致性

当前 HEAD 为 `9374dda4757ac70a8770fcde37bdcbb6d9fb0531`，已核对目标远端 `master-x11-submodule-tmp` 一致。本地已有批准的项目导入导出与条目合并改动，保留并以当前工作树为圆角基准，不能按 HEAD 覆盖这些文件。

当前扫描找到 40 个含宿主圆角定义或调用的文件、84 条匹配行，清单与来源 SHA-256 位于 `/home/user/workspace/task-state/halve-termux-ui-corner-radii/corner-inventory.json`，该数字为调查结果，不作为实现中机械替换的指令。另行检查自绘控件、主题继承及蒙版，避免遗漏通过变量传递的半径。

主要拥有者：`values/themes.xml` 的形状样式、`FrostedWindow` 的行/面板令牌、各 drawable/layout（含 layout-land），以及 `IdeWelcomeView`、`IdeAgentPanel`、`IdeAgentModelPicker`、`IdeAgentChatView`、`IdePractice*`、`IdeSignatureWindow` 和设计器宿主控件。

## 半径规则

每处宿主矩形装饰圆角的新逻辑 dp 值为实施前的 0.5 倍；0 仍为 0。像素换算保留半 dp 精度，例如 3dp→1.5dp，不能通过整数 dp 截断为 1dp。共享的主题和程序令牌必须一致；同一半径仅缩放一次，禁止调用方与公共绘制函数双重缩放。

优先用命名尺寸统一共享半径，由主题/XML 引用；Java 从资源读取像素尺寸，或在已有纯几何契约中明确使用新的逻辑半径。若保留 `FrostedWindow.ROW_RADIUS_DP`、`PANEL_RADIUS_DP` 常量，分别改为 3 和 4，并与资源核验，不在通用 `dp()` 或任意 `surface(radius)` 内对所有入参强制减半。

`IdeSignatureWindow` 当前把 padding 值同时当圆角值，实施时拆开圆角计算，保持文本 padding。项目条目和按钮保持现有尺寸、内边距、共享背景及至少 48dp 菜单触区。设计器调整仅限宿主工具条目，不编辑或重写所设计项目的 radius 属性。

同一形状的背景、选中态、按压态、ripple 蒙版、卡片裁剪和弹窗/浮层轮廓使用同一缩小后的值。更新相应注释和既有测试期望，避免代码与说明冲突。

## 排除边界

不批量替换所有名为 radius 的值：`BLUR_RADIUS_DP`、窗口模糊、文字阴影、Slider thumb/halo/tick、圆形/椭圆形图标或按钮、胶囊进度条、`RuntimeModeIcon` 等图标画法、练习插画和运行画面滚动条的几何保持各自语义。系统文件选择器、Android 系统键盘、其他应用、Wine 客户程序及设计器预览项目由各自拥有者控制，不属于 termux-ui 宿主装饰圆角。

## 模块与执行边界

- Activity：只改既有视图样式或 drawable，不新增中间 Activity，不改方向、导航和输入策略。
- Service/任务：不改任务生命周期、安装链路、并发或进程管理。
- shell、X11、存储、组件下载：不改命令、事件、数据路径、资产包或网络契约。
- 不改 Manifest、签名、权限或 Gradle 依赖，不新增偏好设置和旧数据兼容。仓库缺少受保护路径清单；若后续发现必须触及实际受保护配置，先补影响、回滚、验证与相应批准。

## 验证、交付及回滚

更新既有 `FrostedWindowTest` 和 `FrostedWindowDialogTest` 的新令牌及密度换算期望；运行与受影响菜单、项目条目、主题相关的聚焦回归。核对修改清单，确认 0 半径与排除项保持原义，同一面板背景和裁剪值一致。对这类可逆样式调整优先复用已有验证，不添加逐行镜像测试。

本地构建 APK，保持原文件名、签名和无 testOnly，交付可手动安装包。真实设备在安装新包后检查横竖屏、日夜模式、设置/浏览器/桌面/Wine 卡片与 IDE 对话框、输入框和项目菜单；未安装前标为 Pending，不能用旧 APK 验证结果替代。

本次缺少指定 Harness 引导/规则/verify.sh 及 OpenSpec CLI，strict gate 标 Unavailable。可执行的源码核对、聚焦测试和本地构建仍须完成。回滚按本次变更精确撤回，不重置之前已批准的未提交工作。
