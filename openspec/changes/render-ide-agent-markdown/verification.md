# 验证结果（2026-12-13）

- 本地 SDK APK 与设备测试包构建通过；git diff --check 通过。
- emulator-5554：两项集成用例通过，18.025 秒。流式模型为本机 loopback SSE，不连接用户服务。
- 输出尚在流式进行时，实际 TextView 已具备 HeadingSpan、StrongEmphasisSpan、CodeSpan、CodeBlockSpan、BulletListItemSpan、BlockQuoteSpan、LinkSpan、StrikethroughSpan；Markdown 标记不再原样显示，代码正文保留。
- 同一用例验证追加消息、输入焦点、自动滚动、手动暂停/恢复及不改变尺寸的 IME 平移。
- 历史用例验证异步加载、切换会话、Activity 重建和删除；原始 transcript 格式没有改变。测试配置、IDE 偏好和键盘设置恢复，临时工程和会话回收。
- 已查看 rendered.png：标题、加粗、列表、引用、等宽代码块、链接和删除线排版正常，使用现有米白主题。
- 渲染器复用已有 Markwon 4.6.2 core/ext-strikethrough（Apache-2.0，许可证据为缓存 POM）；没有新增依赖版本、WebView 或网络图片加载器。

交付 APK：build/ide-delivery/termux-app-androidide-arm64-debug.apk，已安装模拟器。
大小：46,768,221 字节；相对上一轮签名交付包增加 0 字节（对齐后）。
SHA256：a68a7841dd16a8d6916f07ed70b1168cb71d63b04b88cc09e03b54a2d89b2751

代码未提交、未推送。前一轮 Agent 交互改动和 X11 子模块脏状态均保留。
