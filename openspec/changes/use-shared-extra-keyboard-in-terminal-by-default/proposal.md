# Terminal默认使用公共附加键盘（待确认）

## 目标
根据用户最新要求，取消Terminal的历史配置兼容分支。Terminal、全局Agent、IDE Agent、IDE编辑器从首次打开起共用`termux_extra_keyboard`的开关、布局和选中方案，无需先到公共设置确认。

## 范围
删除`applied`应用标记及其读写、监听和条件分支；Terminal不再按标记回退到`termux.properties`布局或旧工具栏可见性。快捷显示切换也统一写公共开关。按宿主独立保存页码；保留Terminal输入动作、样式、文本输入页及未发送草稿。

## 边界
已有公共配置继续有效，公共配置缺失或非法时使用安全默认值，不自动采用Terminal旧布局/旧显示状态。旧文件不删除、不重写；已有手动“读取终端原配置”草稿导入入口不是自动兼容分支，本次保留。既有IDE一次性配置迁移不在本次删除范围内，也不新增历史兼容要求。保留JSON结构与大小校验。

## 文档及冲突
无HTTP变化，api_docs=N/A。product_docs=Required，目标`docs/product/extra-keyboard.md`及`docs/product/android-development.md`，验收后才更新。本变更明确替代未归档的`extract-shared-extra-keyboard-preferences`中“Terminal首次明确确认后才共享”的要求；旧规划及验证证据保留为历史，不用于证明新行为通过。

## 实施门禁
本次先提交规划，待用户确认后修改业务代码。保持现有分支与聊天性能工作。仓库Harness脚本、owner规则、baseline specs及OpenSpec CLI缺失，手工记录规划，不能声明严格门禁通过。
