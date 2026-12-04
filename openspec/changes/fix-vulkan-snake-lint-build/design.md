# 设计

## 原因
setTypeface 的 style 参数声明为限定常量集合。整数 1 在运行时等价于加粗，但 Android Lint 要求使用 Typeface.BOLD 等命名常量。原有 APK 打包未执行完整 lintDebug，因此未暴露这一阻断。

## 修改
在 SnakeActivity 导入 android.graphics.Typeface，将 setTypeface(null, 1) 替换为 setTypeface(null, Typeface.BOLD)。保持标题外观、构建调度、Gradle 配置与 Lint 策略不变。

## 验证与回滚
在隔离示例副本使用 Gradle 8.7、AGP 8.5.2 和 Android SDK 34 执行真实 Lint。复现前后检查报告，确认没有以 baseline 或 suppress 隐藏错误。回滚仅需还原两行 Java 变更。模拟器设备不可用时，以用户提供日志与同源本机构建记录作为证据，保留设备验证限制。
