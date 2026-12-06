# Linux 原生界面设计器增量规格

## ADDED Requirements

### Requirement: 无 X11 的原生设计流程
IDE SHALL 对 .ui 提供 Designer 入口，使用 Android 原生视图展示画布、层级、面板与属性，设计时不启动或占用 X11。

#### Scenario: 打开两种框架
- WHEN 用户打开 Qt Widgets 或 GTK 3 的标准 .ui
- THEN 识别格式、显示支持控件、保留文件中的其他内容并明确说明预览近似。

### Requirement: 常用编辑和历史
IDE SHALL 支持常用控件、水平/垂直布局的新增、选择、拖放重排和跨容器移动、删除、属性修改、撤销与重做，并输出工具链可消费的标准 XML。

#### Scenario: 受限结构
- WHEN 文件包含未知控件、复杂布局、对象引用或不支持结构
- THEN 显示占位并保留内容，拒绝会造成损坏的图形操作，提供源码编辑。

#### Scenario: 非法输入
- WHEN 输入包含 DTD、外部实体、过量节点、过深层级、重复名称或非法移动
- THEN 拒绝操作且保留原草稿与历史。

### Requirement: 安全应用与生命周期
IDE SHALL 保留独立草稿，源码解析失败时保留输入，应用前校验编辑器快照，取消不覆盖编辑器，旋转保留草稿。

#### Scenario: 过期编辑
- WHEN 原编辑器内容或身份发生变化
- THEN 拒绝旧设计器覆盖并提示重新打开。

### Requirement: 模板可直接设计与构建
新建 Qt/GTK 项目 SHALL 包含 main.ui，Qt 通过 AUTOUIC、GTK 通过 GtkBuilder 和嵌入资源构建，示例按钮可响应。

#### Scenario: 旧工程
- WHEN 用户打开原有代码式 Linux 工程或 Android 布局
- THEN 不自动迁移旧项目，原构建运行与 Android 设计器继续可用。
