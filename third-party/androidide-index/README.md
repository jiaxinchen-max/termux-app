# AndroidIDE 项目类索引

固定来源 `jiaxinchen-max/AndroidIDE@77ee1a315f34b9ed74a9da94f94a0dc276f72ff6`。
原始 ClassTrie、ClassInfo、IClasspathReader、ZipFileClasspathReader 按锁清单逐字节保存；
构建适配仅在本目录 build.gradle。保留 GPLv3 和各文件版权。

宿主 IdeProjectIndex 以真实 Gradle 模型的源码目录、编译类路径和 Android 平台类路径建立独立模块索引，
使用上游 JAR 读取器及 ClassTrie；源码部分与上游一样索引文件主名称，尚不解析次级声明或实现符号解析。
不包含语言补全、定义跳转或诊断。全部 IO 在后台执行，宿主 minSdk21 保持不变；IDE 索引要求 API26。
