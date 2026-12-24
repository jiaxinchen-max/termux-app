# Wine 运行组件打包

## ADDED Requirements

### Requirement: 发布运行包排除可移除的开发与调试材料

GLIBC Wine 10 候选运行包 SHALL 排除开发头文件及经验证可安全移除的 PE 调试信息，记录精确体积与裁剪清单；不得通过删除运行模块达成缩小目标。

#### Scenario: 精简真实成品

- **WHEN** 对已核验来源的 Wine 10 成品进行裁剪
- **THEN** 输出压缩前后大小、展开大小、逐项删除与保留记录，候选包实际小于原包
- **AND** 32/64 位运行模块、字体、主题、声音及许可证仍完整存在

### Requirement: PE 运行语义和 builtin 标记保持

打包器 SHALL 校验所有变更 PE 的架构、Wine builtin 标记、DOS stub 和运行语义；只能接受移除调试信息且保持运行内容的结果。

#### Scenario: 双架构安全裁剪

- **WHEN** 裁剪 i386 和 x86_64 的 Wine DLL/EXE
- **THEN** 原有标记、DOS stub、入口点、运行段、导入导出、重定位和异常展开信息保持有效且等价

#### Scenario: 工具破坏标记或运行段

- **WHEN** 工具导致标记丢失、PE 越界、架构变化或运行内容变化
- **THEN** 拒绝该输出并停止打包，不将其标为可发布

### Requirement: Wine 与 prefix 元数据一致

新候选 Wine、prefix 和索引片段 SHALL 使用同一套明确的组件版本、文件清单与摘要。

#### Scenario: 精简改变文件摘要

- **WHEN** PE 字节或包内容改变
- **THEN** 根据新归档重建 prefix 文件摘要、运行文件摘要和 sourceComponentSha256
- **AND** prefix metadata 的 Wine/prefix 版本分别与候选索引一致，并通过生产恢复器验证

### Requirement: 保留命名与 Android 解包约束

精简候选 SHALL 保留组件 ID、归档命名、安装根、可执行权限和不产生硬链接条目的约束。

#### Scenario: 安装归档完整解压

- **WHEN** 生成目录组件和自定义导入归档
- **THEN** 两者来自同一候选运行树，完整解压后通过文件清单与权限校验，且无硬链接安装要求

### Requirement: 隔离构建与真实验证

裁剪 SHALL 只操作独立候选目录，不改写源成品、线上资产或用户 prefix；正式发布与索引启用需单独授权，不考虑旧数据迁移。

#### Scenario: 裁剪失败

- **WHEN** 任一内容或运行验证失败
- **THEN** 记录失败并保留原输入，不发布候选，也不通过回退用户旧状态掩盖失败

#### Scenario: 缺少设备或门禁

- **WHEN** 无法执行真机测试或 Harness strict gate
- **THEN** 分别标注未验证或 Unavailable，不将静态检查宣称为运行验证或 strict gate 通过
