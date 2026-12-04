# AndroidIDE Java 格式化器

固定 AndroidIDE `77ee1a3` 所携带的 google-java-format（原版本 1.15.0），原文件不修改，
逐项 SHA256 校验。使用同一 relocated javac，由原 AutoValue 处理器生成辅助类。
源文件保留 Google 版权和 Apache2.0 许可。本目录 LICENSE 摘自仓库既有 Gradle Apache2.0 许可文本。
格式化仅在 native JVM 组件内执行，不进入主 APK。
