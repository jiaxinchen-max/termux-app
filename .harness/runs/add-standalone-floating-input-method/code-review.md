# 实施直接代码自审

采用 stellios-code-review 检查本次独立模块和根 settings.gradle 接入，不宣称独立评审。既有游戏封面等改动不在本次范围，没有提交、推送或设备安装。结论：本地实现与验证可交付，设备与最终产品验收 Pending，未归档。

## 已修正问题

- AOSP 词库初始化失败时，UserDict::flush_cache 曾对空 dict_file_ 调用 strdup。增加一处已标明的空指针保护，来源 manifest 保留原始及本地哈希；真实 JNI 失败清理／重试测试通过。Java 前置词库完整性校验，JNI 无候选时不读取分词元数据。
- 居中的静态键帽使用 setSingleLine 会生成超宽滚动布局，在首轮预绘制前不显示。改为固定单行、省略显示；横竖屏实际字形像素断言通过，并目视检查真实 View 渲染图。
- KeyDispatcher 原先按下时缓存 meta，修饰键变化后重复或释放事件仍携带旧状态。改为使用当前状态，释放修饰键先清除对应位；新增两项回归。
- API 21 基础样式含 API 23 属性。将 windowLightStatusBar 放入 values-v23。
- 复核了输入窗口在 WRAP_CONTENT 父容器下的全高测量、insets 布局循环避免、连接切换释放、拒绝上屏保留预编辑、未解析尾部、密码不读取周边、初始化异步及后台结果销毁清理。

## 本地证据

44 项测试，0 失败、0 错误、0 跳过，含真实原生引擎和词库。四 ABI APK 编译成功，Lint 0 错误、8 警告。签名、非 testOnly、无 uses-permission、系统 BIND_INPUT_METHOD 绑定、ZIP／词库完整性、来源 manifest 及 16 KiB ELF／ZIP 对齐通过。主应用 debugRuntimeClasspath 无该模块，不增加主 APK 词库依赖。

剩余 Lint 提示逐项阅读：allowBackup=false 对应的新备份规则建议（本模块无历史输入）；仅运行时构造的两个 View 没有布局编辑器构造器；三个触摸监听器与 Drag 的无障碍 click 提示（普通键已有 OnClick 和 performClick 测试，拖动把手无点击语义，尺寸另有设置滑块）；物理像素布局使用 Gravity.LEFT。未添加全局 Lint 忽略或基线来隐藏提示。

## 边界

Robolectric 渲染不能证明真实系统 IME 窗口、跨应用触摸穿透、宿主不缩放、Wine 和游戏输入闭环。以上及拖动／停靠／旋转的设备体验需用户手动安装验收。当前未发现开放的必须修复项。缺失 Harness/OpenSpec 基础设施，strict gate 为 Unavailable，不能写成通过；最终产品一致性 Pending。
