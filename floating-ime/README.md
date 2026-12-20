# Termux 内置悬浮键盘

本模块是 Android library，命名空间为 `com.termux.floatingime`，经 termux-ui 打包到主 APK。使用固定来源的 AOSP PinyinIME 和离线词库，不注册系统输入法，也没有独立启动图标；不需要额外安装、启用输入法或授予悬浮窗权限。

## 宿主与使用

游戏控制中心“键盘 → 打开内置键盘”、终端原键盘入口和旧 X11 入口使用同一面板。“使用系统键盘”保留原生输入法选择。面板设置可打开内部设置页与输入框示例；`FloatingKeyboardController.showEditor` 可绑定当前普通编辑框。

`FloatingKeyboardController` 的 host 是全屏 FrameLayout，dockContent 必须是其内容兄弟层，不能传 host 自身。悬浮模式不改变内容尺寸；显式停靠才按差值调整 dockContent 底边距，隐藏时恢复。宿主 onPause、会话结束及切换应调用 hide，销毁调用 close。游戏和终端连接必须绑定会话／连接代次；内置键盘不读终端或游戏的周边文字，不经系统 IME 转发。

中文预编辑仅在键盘内，点击候选或空格选词，回车提交字母。Fn 页包含 Esc、方向键和 F1–F12；Ctrl、Alt、Shift 点击保持，再次点击释放。隐藏、取消、失焦和切换时释放旧目标按键。顶部可拖动、停靠、收起，右侧角标可缩放；宽、高、透明度可调整，横竖屏分别记忆位置与尺寸。

密码框禁用拼音，不读取周边文字。键盘代码不请求网络、不保存输入历史或用户词典，只保存布局和校验后的内置词库副本。它与宿主共享现有权限，不代表主 App 没有网络权限。

## 构建与验证

JDK 17、Android SDK 34、NDK 25.1.8937393、CMake 3.22.1：

```sh
./gradlew :floating-ime:testDebugUnitTest :floating-ime:lintDebug
./gradlew -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false :app:assembleDebug
```

交付主 APK：`termux-app_apt-android-7-debug_arm64-v8a.apk`。模块本身输出 AAR。实际 JNI、词库、输入协议、宿主生命周期、布局和 View 渲染由本地测试覆盖；Wine 真机输入、画面比例、鼠标坐标和旋转需用户安装后验收。游戏接收中文的能力仍取决于游戏与 Wine。

来源、许可和唯一上游兼容补丁见 `third_party/aosp-pinyin/upstream.json`，Apache-2.0 与上游 NOTICE 随包提供。宿主 JVM 测试构建的 JNI 库不进入 APK。
