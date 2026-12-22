# 实施与交付记录

complete-wine-zink-opengl 已获实施、组件发布和本地 APK 构建批准。本轮先清理与 APK 无关的本地组件遗留，释放约 4.6 GiB。组件在指定远端构建，最终 APK 按纠正在本地构建。实现独立 Zink 选择、内嵌菜单、安装维护、glibc/PRoot 私有 GLX/EGL/GLVND 加载和 Hangover 原生 ARM64 分流，无旧数据兼容。

Zink 组件已发布至 wine-zink-20261222-r1，5,903,020 字节，SHA256 553643c35e6e6686a18c62024bce5238a6226d24b01a175687265e96cbc70014，匿名完整下载核验通过。组件库索引提交 e64f473 已推送 main，App 内置索引同步接入，旧条目不变。

Java 41 通过、4 个无关外部资源测试跳过；Python/shell 79 通过；小米11真实 Termux 上下文中，Turnip v6.5/v6.6 × glibc Wine10/PRoot Wine10/Hangover11.16 × PE32/PE64 WGL/WineD3D 共24样例通过。最终本地 APK 54,477,077 字节、签名正常、无 testOnly，原文件名交付 artifacts/wine-zink/。打包的十个脚本／索引与作用域源码一致，X11 复用核验基线库。

直接源码审查无开放 MUST_FIX，15 个已有文件排除本变更后摘要相同；按授权精确提交本次代码，App 代码未推送。小米11已退出 App、熄屏，不自动安装或再次唤醒。Proton、新菜单和真实游戏仍待手动安装验证，Harness 严格门禁缺失，产品一致性和最终验收 Pending，未归档。
