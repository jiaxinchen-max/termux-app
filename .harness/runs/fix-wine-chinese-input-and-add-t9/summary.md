# Wine中文输入与九宫格实施记录

用户已明确批准方案与保护路径。本轮完成Unicode桥、异步确认/预编辑保留、纯桌面服务与GLIBC/PRoot参数接入、真实JNI九宫格音节消歧与布局记忆，以及原生UTF-8边界/输入内容日志修正。

86条Java/JNI测试、C协议ASan/UBSan、3种真实Wine EDIT收字模式及既有桥/无边框/X11鼠标/退出回归通过。横竖屏T9已原生渲染检查。主APK实际重新编译Xlorie与拼音JNI，原文件名、原签名、非testOnly，下载GET的完整大小/ZIP magic/SHA256与本地产物一致。

构建前native依赖均干净；重新CMake配置应用仓库已有补丁，相关submodule工作树差异属于既有构建前置条件，证据保存于build/agent-tmp/floating-keyboard-text-t9/native-dependencies-before.json及native-configure.log，未新增vendor修复。没有stage、commit、push、安装或操作用户文档。

设备原32位AkelPad、PRoot/Hangover实机收字及最终产品验收仍Pending；严格门禁Unavailable。libXlorie仍为既有4KiB ELF对齐，不宣称整个APK兼容16KiB页设备。详细证据见verification-evidence.json。用户手动安装后继续验收；不归档。
