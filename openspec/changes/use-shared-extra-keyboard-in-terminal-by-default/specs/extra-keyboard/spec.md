# Terminal统一公共附加键盘

## MODIFIED Requirements

### Requirement: Terminal始终读取公共配置
系统 MUST 让Terminal、全局Agent、IDE Agent和IDE编辑器共享公共附加键盘开关、布局和当前方案。Terminal MUST NOT 以首次确认标记、旧Terminal可见性或properties布局作为自动选择旧配置的条件。

#### Scenario: 从未确认公共设置
- **WHEN** 公共设置中不存在applied标记，或旧标记为false，用户打开Terminal
- **THEN** Terminal立即使用公共方案和开关；无需先进入设置确认。

#### Scenario: 新旧配置冲突
- **WHEN** properties布局或旧工具栏可见性与公共配置不同
- **THEN** Terminal显示公共配置；修改公共开关在各宿主生效，不回写旧Terminal开关。

#### Scenario: 无公共配置
- **WHEN** 公共接口没有可用配置或某字段损坏
- **THEN** 采用公共安全默认值及既有结构校验，不回退Terminal旧布局/显示设置；旧文件保持不被删除。

### Requirement: 共享配置保留宿主语义与独立状态
系统 MUST 保留各宿主独立页码、Terminal原文本输入页与草稿、专用输入动作、样式、宏及上滑键；系统 MUST NOT 将编辑器专属动作名作为普通字符发送至shell。

#### Scenario: 切换及重建
- **WHEN** Terminal切换附加键盘分页、进入文本页、刷新公共配置或重建窗口
- **THEN** 恢复合法Terminal页码和适用的文本草稿，不覆盖其他宿主页码，不发送测试草稿或留下重复按键回调。

#### Scenario: 取消公共设置
- **WHEN** 用户取消公共键盘设置
- **THEN** 配置保持取消前状态，所有宿主继续使用公共配置，不切回旧Terminal配置。

本规范替代`extract-shared-extra-keyboard-preferences`中Terminal首次确认保护要求，规划阶段不改写其历史设备通过记录。
