# AndroidIDE LogSender for Termux

固定 AndroidIDE 77ee1a315f34b9ed74a9da94f94a0dc276f72ff6 的原始 LogSender、安装 provider、logcat reader、Binder/socket/接收服务、Gradle 注入和 LogLine 参考。原字节位于 upstream，均不编译；保留 GPL-3.0-or-later 及 Akash Yadav 版权。

宿主适配使用 ContentProvider 自动安装、可重启的 Binder 连接和设备自带的 logcat。Android 12 起按目标应用 UID 过滤，可接收同 UID 的多个进程。Android 8 至 11 沿用主进程 PID 过滤。没有客户端前台服务、网络端口或 INTERNET 权限。宿主校验用户明确选择的已安装 debug 包、唯一 UID、实际 Binder PID；回传私有 pipe，stop/死亡关闭流及 logcat 子进程。重启信号 receiver 需要 com.termux 的签名权限，普通应用无法触发；provider 不导出。无宿主/未选择/拒绝/断开均不抛出至目标应用。minSdk21 便于应用合并，但 API26 以下不会启动客户端。

AAR 只加入启用注入时的可调试应用 build type runtimeOnly，不改源工程或 release 非调试包。初版 UI 限10分钟、8MiB原始输入、2000行/256Ki字符内存，不保存日志磁盘文件；不采集其他 UID，包括使用独立 UID 的隔离进程。

仅在远程 Linux 使用 Corretto17.0.10+7 和 Android SDK platform34 编译，无依赖下载：

```sh
TERMUX_IDE_REMOTE_BUILD=1 python3 tools/ide/linux-subreaper.py -- \
  python3 third-party/androidide-logsender/build.py \
  --sdk "$ANDROID_HOME" --jdk "$JAVA_HOME" --output logsender.aar
```

主 APK 不编译这些客户端源码，只消费按 SHA 固定、远程构建的 AAR。独立组件禁止本地编译或容器回退。来源构建可在新目录解压对应源码 ZIP 后按同一命令复现，ZIP 时间戳及文件顺序固定；所有 `.class` 的 target 为 Java8。
