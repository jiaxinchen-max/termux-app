# 设计（缩减范围已批准）

## 证据
IdeAgentKeysBar按MATCH_PARENT宽度挂载host；IDE传入pageHost，而会话实际位于projectPanelHost。全局Agent传入card，仍需与内部会话内容列对齐。IdeEditorKeysBar受editorHost宽度约束，是本次参照。IdeAgentPanel的ide_agent_scroll视口与composer共享内容列，外层面板左右内边距为8dp。

## 实现
键盘仍挂原浮层host，保持现有垂直IME避让，不移动会话或键盘的纵向宿主。通过composer父面板中的ide_agent_scroll获取水平锚点；无法找到视口的独立测试/宿主安全回退composer边界。使用屏幕坐标换算会话锚点与host的水平关系，并以host内容边界约束有效宽度。使用明确的物理左对齐及leftMargin，避免RTL和非零host padding造成偏移。

利用现有IdeImeController的每帧position同步边界，不增加监听。仅当有效宽度或水平边距变化时更新LayoutParams。会话隐藏、未测量或边界无交集时不显示错误宽度，并释放输入区预留空间。锚点从面板内容列取宽，不能用更窄的输入框文字宽度，也不能受短消息文字长度影响。保留页内横向滚动和多页切换，不强制压缩按键。

## 非目标
按用户最新要求不实现Agent全屏，不新增按钮、宿主状态、返回处理、全屏持久化或工作区切换逻辑。Terminal和编辑器键盘不修改，其他既有未提交工作保持。

## 测试与交付
聚焦单测断言非零水平偏移、窄会话宽宿主、host padding、尺寸变化、RTL和隐藏/未测量边界，以及重复position不请求布局。复核原共享键盘、IME、页码和输入回归。设备用例加入IDE与全局Agent键盘和会话左右边界断言，主包安装后执行；仍需用户手动安装原文件名主APK，测试包更新沿用既有授权。源码直接自审、单测、主/测试包构建、签名、testOnly、对齐及diff检查均记录证据。

回退仅本增量布局和测试代码，无用户数据迁移或删除。当前检出aa4b047为detached HEAD，保持现有分支与改动；此前远端因Connector不支持GitHub传输未能核对，不宣称已同步。Harness owner/workflow/rules、严格脚本、baseline和OpenSpec CLI缺失，严格门禁不可用；最终验收后才维护产品文档。
