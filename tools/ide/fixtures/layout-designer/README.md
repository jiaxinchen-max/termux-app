# 设计器输出的 Android 工程验收

将此工程复制到独立构建目录，把设备实际保存的 `main.xml`、引用布局和 values XML 放入 `src/main/res`。使用本地 SDK、JDK17、Gradle 8.7 执行 `assembleDebug`，限制 workers 为2、JVM 堆为1536MiB。

工程使用 AGP 8.6.1 和 SDK34；MainActivity 直接引用生成的 R.layout.main，覆盖资源编译/链接、Java 编译、DEX 与 APK 打包。验收输入需保留 SHA256，不能用手写 main.xml 替代实际设计器输出。构建产物不自动安装或发布；不包含独立 IDE 组件构建任务。
