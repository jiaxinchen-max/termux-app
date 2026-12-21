# glibc Wine预制C盘桌面资源规格

## ADDED Requirements

### Requirement: 随C盘交付WFM和入口
受支持的五种glibc x86-64/WoW64预制prefix必须直接包含用户提供的WFM，并按实际Windows用户提供桌面与开始菜单文件管理器快捷方式。Wine explorer仍管理桌面。

#### Scenario: 新建或重装
- **WHEN** 通过既有预制prefix恢复链路创建全新环境
- **THEN** C:\windows\system32\wfm.exe及两类快捷方式已经释放，无独立桌面资源组件下载或首次启动补丁。

#### Scenario: 直接运行游戏
- **WHEN** 以不启动桌面方式运行游戏
- **THEN** 不自动弹出WFM，沿用游戏原有生命周期。

### Requirement: 默认实际应用白色主题
预制C盘必须直接包含固定摘要的附件light.msstyles，唯一规范目录与默认注册表对应，不能被恢复时的Wine/rootfs源映射覆盖。

#### Scenario: 默认浅色
- **WHEN** 首次启动或明确选择light
- **THEN** 实际加载C:\windows\resources\themes\light\light.msstyles的Blue/NormalSize白色样式及浅色系统颜色。

#### Scenario: 明确深色
- **WHEN** 用户选择dark后启动
- **THEN** 停用浅色样式并应用原经典深色配色；之后可切回light。

### Requirement: 原位更新既有预制组件
沿用五包的组件ID、URL和归档文件名，更新版本、归档摘要及APK bundle元数据。附件二进制不加入APK。

#### Scenario: 全新下载与恢复
- **WHEN** 按新版索引下载并恢复预制包
- **THEN** 索引、归档、manifest、delta和bundle相互匹配，恢复出的附件与用户输入逐字节一致。

#### Scenario: 历史环境与其他架构
- **WHEN** 已有prefix或使用PRoot/ARM/custom Wine
- **THEN** 本功能不增加旧数据迁移、额外下载或强制x64资源依赖；用户通过新建或重装使用新C盘内容。
