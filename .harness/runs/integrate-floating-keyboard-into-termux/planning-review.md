# 规划直接自审

核对了现有游戏入口经 X11SessionView.toggleKeyboard 使用系统 InputMethodManager，X11 可直接提交 UTF-8/KeyEvent，终端具有现有 InputConnection；主应用 compileSdk34/minSdk21/targetSdk28。设计明确了应用库转换、资源前缀和 manifest 冲突、JNI keep、宿主目标切换与释放、全局解码器所有权、系统键盘互斥、悬浮／停靠差异，以及主 App 已有网络权限不能等同独立 APK 的权限描述。原独立方案44项验证不代替新的集成验证。

直接自审，非独立评审；未发现必须先补充的规划项，实施授权仍待用户确认。缺失 Harness 基础设施，严格门禁不可运行；产品文档及设备验收 Pending。既有未提交工作不覆盖，不自动安装或推送。
