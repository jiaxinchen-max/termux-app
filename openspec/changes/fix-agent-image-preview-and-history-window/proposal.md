# 修复 Agent 图片预览、历史滑动窗口与流式闪烁

## 问题与证据
用户真机反馈：点击图片后会话发生布局变化，图片无法展开；翻到当前历史顶部无法继续加载更早消息。基线 e7f9ef9ce4e75a2c335cc6a95b36e875d3a99a28 已与远端 master-x11-submodule-tmp 核对一致。

源码确认 IdeAgentChat.Source.read 在父消息链上受 MAX_MESSAGES=200、LIMIT=160000 限制；IdeAgentChatView.drain 再截取同样预算的尾部窗口，没有更早游标及边缘加载。因此历史问题是固定尾部截断，并非真正的滑动窗口。

IdeAgentMarkdown.clickableImages 已有点击查看器，但依赖当前 AsyncDrawable 结果，且没有 ConstantState 时直接把原 Drawable 交给查看器。消息使用可选择 TextView、链接事件及 wrap_content 气泡。以上为图片排查点，尚未完成本轮设备复现，不把其中任何一项提前认定为唯一根因。

## 拟修复范围
1. 图片点击可靠打开独立大图预览；查看器使用独立 Drawable 状态，事件不得误触消息折叠、文本选择或软键盘，也不得改变会话气泡尺寸和阅读锚点。
2. 当前会话内向上回看时自动向前加载，向下返回时自动向后加载；按自然消息维护有界窗口，保留可见消息及前后缓冲，不永久截断历史，不累计渲染整段会话。
3. 用户回看历史期间，新回复不强制跳回底部；返回最新消息后恢复跟随。
4. 修复思考及正文持续输出时会话闪烁、阅读位置来回跳动；更新正文时保留当前行和图片状态，只有实际尺寸或阅读状态需要时才调整布局与滚动。

## 补充：思考过程闪烁
用户提供 SeaTalk_VDO_20261215_130802.mp4，下载至工作区 artifacts/agent-chat-flicker/reported.mp4，大小 168326 字节。录屏约 5.02 秒、15.09 fps；解码 73 帧并生成联系图与放大图。0.067、0.133、0.200 秒相邻帧可见相同长消息的不同段落在可视区域内跳转，又回到原先段落；工具栏与输入区域相对稳定。这是视觉证据，不是修复后的设备验证。

源码显示 IdeAgentClient.changed 最短约 60ms 合并刷新；ChatView 的变更行通过无 payload 的 DiffUtil 更新触发完整 Holder.bind，bind 先 release，清空正文和图片，再重新创建图片 Drawable 并绑定；发布结果及 Panel.changed 都会请求 followLatest，布局改变也会请求跟随。上述组合存在内容更新期间重新测量及滚动干扰风险。尚需通过布局/绑定/滚动计数确认各项贡献，不能仅凭视频宣称唯一根因，也不把约 60ms 的刷新节流误写成整页必然每 60ms 重建。

不修改模型上下文压缩、SDK 消息内容、原始 journal、模型连接及凭据。不新增大型图片或文档依赖，不重命名现有文件。不涉及会话列表分页。

## 文档与流程
HTTP API 文档 N/A：仅调整本地显示、历史读取和点击交互。产品文档 Required：验收后更新 docs/product/agent-chat.md，并核对 docs/product/android-development.md，一致性 Pending。

用户已明确“批准”合并后的三项修复，进入实施。仓库缺少 Harness 流程文件、严格检查脚本和 OpenSpec CLI，手工维护规划，不声明严格门禁通过。本次不包含 Git 提交推送、自动安装主 APK 或归档授权。
