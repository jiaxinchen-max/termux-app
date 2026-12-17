# Wine彻底卸载规范（用户已纠正并授权实施）

## ADDED Requirements

### Requirement: 卸载即彻底清除
系统必须令所有可独立卸载Wine/Proton及导入Wine的卸载直接清除独占数据，不提供保留数据模式。删除确认必须说明C盘依赖、注册表、存档会删除。

#### Scenario: 执行卸载
- **WHEN** 用户确认卸载Wine
- **THEN** 删除目标引擎、全部组件安装版本/回执、精确隐藏模板与下载、跨容器目标prefix及就绪状态，不保留旧C盘用于下次重装。

#### Scenario: 取消确认
- **WHEN** 用户取消卸载确认
- **THEN** 不下发卸载命令、不修改文件。

### Requirement: 删除边界保护共享系统和外部文件
系统必须保留其他Wine的C盘、外部游戏、主动备份、导入原包、配置及共用glibc/字体/Box64/图形驱动/DXVK/VKD3D/共享RootFS。可清空无可靠归属的可再生PRoot模板缓存，不能用此理由删除共享系统。

#### Scenario: 跨容器和旧模板
- **GIVEN** Wine10已重装但隐藏模板仍v1，部分容器已切换选择
- **WHEN** 卸载Wine10
- **THEN** 精确Wine10 prefix和模板所有版本/下载均删除，其他Wine的prefix与系统组件保持。

#### Scenario: 盘符符号链接
- **WHEN** prefix包含指向sdcard或游戏目录的盘符链接
- **THEN** 只解除链接不删除目标；发现符号链接祖先或越界身份时拒绝执行。

### Requirement: 未完成卸载可恢复
系统必须在删除前停止消费者、协调目标引擎与模板任务，持久化待清理状态；失败不报告成功，支持已卸载条目继续重试，未完成前不允许重新使用目标引擎。

#### Scenario: 活跃安装冲突
- **WHEN** 安装/初始化/备份等不能安全协调
- **THEN** 删除前报忙，不破坏共享安装；已进入删除的操作需保留待清理标记。

#### Scenario: 部分删除后重试或进程重启
- **WHEN** 删除失败或应用进程退出
- **THEN** 标记保留，后续恢复先继续幂等清理，旧任务不得重新发布已卸载模板；清理完成才解除阻塞并显示成功。

### Requirement: 重装完整恢复
彻底卸载后重新安装必须使用当前资源重新释放prefix，不能复用旧模板或就绪状态。

#### Scenario: 旧模板音频回归
- **WHEN** 清除Wine10及旧模板，再发布当前模板、创建prefix
- **THEN** system32和syswow64均包含winepulse.drv与winealsa.drv；文件验证不冒充实际游戏发声验收。

#### Scenario: 自定义Wine与内置Hangover
- **WHEN** 卸载自定义Wine或清除内置Hangover数据
- **THEN** 自定义条目保留供选择原包重装；Hangover只删除所属容器和模板数据，保留共享引擎并明确显示数据清理结果。
