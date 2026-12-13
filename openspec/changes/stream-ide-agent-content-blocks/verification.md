# 验证

- 13 项宿主单元测试通过：正文即时可见、围栏关闭、GFM 表格终止、图片语法平衡、结束或中断后尾部刷新，以及思考与正文分离和历史还原。
- 模拟器 emulator-5554 的 4 项专项测试通过：同一真实 SDK/SSE 流先思考再正文；暂停在未完成代码、表格和图片中检查隐藏状态；完整块在后续正文仍生成时显示。PNG 已解码为 Markwon AsyncDrawable，表格和代码分别具有 TableSpan、CodeBlockSpan；原滚动跟随、输入及聊天布局通过。
- 图片曾因每次追加正文重新创建 span 而取消加载。现在按 TextView 与 URL/出现顺序复用 Markwon span；保持进行中的加载和已解码结果，仅取消被移除的图片及关闭的面板。未实现第二套 Markdown 或图片解码引擎。
- 小米11 d779997b 使用原有用户连接配置完成隔离 Plan 会话：禁用全部工具，约 13.171 秒收到实际思考增量，14.209 秒完成并收到 STREAM_PROBE_OK；短正文在结束回调前未单独采样到，因此 live_text_ms 为 0。持续正文渲染由模拟器长流专项验证。测试比较原始加密配置字节，确认未改变用户设置；临时会话和项目已删除。
- 原始正文 transcript 不混入思考；SDK journal 保留服务端提供的 thinking，历史默认折叠。工具参数在完整调用前仅显示阶段状态。
- 复用 Apache-2.0 的 Markwon image 4.6.2 的 scheme API、图片工厂、调度与降采样解码。宿主只添加有界 HTTP(S) 读取及跨快照 span 保留适配。未添加 SVG 或动画 GIF 解码依赖；支持范围由现有 Android 位图解码器决定。HTTP 沿用现有 Android 网络策略，file/content URL 不支持。
- APK 已完成重新压缩、16 KiB 原生库对齐、签名兼容及全 payload 哈希一致性检查，安装到现有模拟器和小米。交付文件、SHA256 与精确体积见 evidence/delivery.json；增加 20,480 字节。bridge 通过 node --check，改动通过 git diff --check。
