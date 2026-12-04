# AndroidIDE 定制 javac

固定 `jiaxinchen-max/AndroidIDE@77ee1a315f34b9ed74a9da94f94a0dc276f72ff6` 的
java-compiler、jdk-compiler 和原始 properties-parser 源码，编译时逐项校验 SHA256。
保留原文件版权；OpenJDK 文件按其 GPLv2 + Classpath Exception 声明使用，AndroidIDE 自有文件保留 GPLv3。
宿主构建适配与生成产物均在 upstream 以外，原文件不修改。

原始生成器从编译器消息资源生成类型化诊断常量，避免依赖预编译 JAR 或外部 AndroidIDE checkout。
此模块当前仅供 JVM 语言组件使用，不进入主 APK/ART，也不初始化原 AndroidIDE Application 或 ToolsManager。
