# 内置键盘全应用调用与键区切换（已批准）

## 用户诉求

中英文切换与26键／九宫格切换改为普通键区中的按键；同一套内置键盘应在Termux App的终端、桌面、IDE和文件浏览器中都能调用。补充要求：内置／系统模式选择统一放到应用设置，取消游戏运行Activity的局部选择。

## 规划时的代码证据

KeyboardPanel把language和keyboardLayout加入header；TermuxActivity.toggleBuiltInKeyboard仅覆盖该Activity的主终端、X11和EditText；GameSessionActivity另建控制器。DesktopSessionActivity的按钮仍调用X11SessionView.toggleKeyboard，IDE的IdeKeyboard.show仍显示系统IME。IDE代码区是提供InputConnection的Sora自定义View，不是EditText；IDE项目终端和Linux运行面板也调用IdeKeyboard。文件浏览器的新建名称框位于AlertDialog独立Window，Activity背景层键盘不能可靠接收触摸。

证据见build/agent-tmp/app-wide-floating-keyboard/source-evidence.json。规划阶段仅作只读代码调查，没有把既有库可复用能力说成所有页面已经接入。

## 拟变更

1. 移除顶部中英文及布局切换，将“中/EN”和“九宫格/26键”作为底部公共功能行按键，与数字、空格、回车同区；保留拖动、停靠、收起与设置工具栏。
2. 建立统一的应用内键盘宿主与调用接口，按当前Window和有效输入目标绑定；主终端、独立桌面、Wine、IDE编辑器／Agent输入框／项目终端／运行面板，以及文件浏览器普通字段和输入弹窗接入同一控制器实现。
3. 设置唯一模式入口“设置 → 键盘 → 键盘模式：内置／系统”，全App持久保存，首次默认内置。游戏运行页只保留打开／收起键盘并移除设置入口；其他页面可跳转键盘设置，不保留独立模式选择或绕过设置的“使用系统键盘”按钮。所有已接入页面按同一模式路由，不以只对EditText生效作为“全局”完成标准。
4. 保留全局语言与九宫格偏好、横竖屏几何偏好、纯离线拼音、Unicode桥确认和输入隐私。保留各页面是否自动弹出的时机；无论按钮调用还是已接入输入框的自动打开请求，实际键盘类型均遵循全局模式。布局重置不重置内置／系统模式。

应用存在两套设置：旧Termux SettingsActivity读取root_preferences.xml，底部导航主设置由LocalGamesActivity.renderSettingsRoot生成；主入口必须覆盖后者，并让旧设置和IDE跳到同一键盘菜单。KeyboardSettingsActivity复用为内置详情／预览，统一菜单进入时不重复显示模式项。KeyboardPanel原有“使用系统键盘”旁路统一收口到同一全局偏好。

## 交付与文档

编译主APK供手动安装验证，保留termux-app_apt-android-7-debug_arm64-v8a.apk、原签名和非testOnly。HTTP API为N/A：没有HTTP契约。产品文档Required，沿用docs/product/floating-keyboard.md能力文档，在最终验收后更新；一致性Pending。现有键盘和封面等未提交改动全部保留，不安装、推送或归档。

## 入口缺失修正（用户本轮明确要求）

直接代码核对发现，上轮入口只加在旧Termux SettingsActivity，实际底部导航的主设置由LocalGamesActivity.renderSettingsRoot渲染，仍然仅有“附加键盘”，因此交付路径没有覆盖用户实际入口。按用户“和附加键盘合并到键盘菜单”的要求，主设置改成“键盘”子菜单，包含全局键盘模式、内置键盘设置和原附加键盘配置；旧设置和IDE入口统一跳转该菜单。属于既有已批准全局设置能力的入口修复，不增加输入后端或权限。
