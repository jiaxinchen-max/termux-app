# 离线恢复与容器准备

## ADDED Requirements

### Requirement: Wine 清理保持共享镜像的一致状态

卸载或强制重装单个 PRoot Wine MUST 清除目标引擎拥有的前缀、模板和组件，MUST NOT 删除仍存在的共享 RootFS 的校验记录。删除共享镜像及其记录 MUST 由明确的共享镜像维护操作控制。

#### Scenario: 恢复包重装普通 Wine 后创建 Hangover 容器

- **WHEN** 当前共享镜像及其记录有效，用户离线重装普通 PRoot Wine 或 Proton
- **THEN** 目标引擎按先卸载再安装处理，共享镜像及校验记录保持一致
- **AND** 后续新建 Hangover 容器不因本次清理报 `rootfs_prebuilt_image_invalid`

#### Scenario: Hangover 与自定义 PRoot Wine 的清理边界

- **WHEN** 单个 Hangover 或自定义 PRoot Wine 执行卸载清理
- **THEN** 目标引擎前缀与其缓存被清理，共享镜像记录不被当作前缀缓存删除
- **AND** 不跟随 Wine 盘符链接删除外部游戏文件

### Requirement: 同组件同版本在固定路径彻底重装

同组件同版本的正式安装目录 MUST 固定，不得包含安装任务或批次 ID。在线安装与离线恢复 MUST 使用相同路径契约。强制重装 MUST 先彻底卸载再在原路径安装，MUST NOT 覆盖合并或跳过卸载。不同版本 MUST 独立共存。

#### Scenario: 重装现有 Hangover 容器使用的 VirGL 客户端

- **WHEN** 容器绑定某 VirGL 客户端，恢复包重装相同 ID、版本和摘要
- **THEN** 卸载后重新发布的正式路径与重装前一致，无需因任务 ID 变化重写绑定
- **AND** 按 Hangover 翻译器验证载荷，后续启动不因人为换目录报路径越界

#### Scenario: 普通 PRoot Wine 的依赖保持架构正确

- **WHEN** 离线重装普通 PRoot Wine 容器使用的 Box64、DXVK 或图形客户端
- **THEN** 按该快照的翻译器校验被替换组件，相同身份重装保持路径一致
- **AND** 不将 ARM Hangover 与 Box64 Wine 的不兼容载荷互换

#### Scenario: 重装失败

- **WHEN** 本次卸载、载荷校验或正式目录发布失败
- **THEN** 当前组件及批次失败，停止后续组件，不报告全部安装完成
- **AND** 消费者不能把未完成目录视为有效安装

#### Scenario: 不同版本共存

- **WHEN** 用户安装同组件的不同版本
- **THEN** 各版本目录独立，不能相互覆盖，也不按安装顺序静默重定向现有容器

### Requirement: GLIBC 激活与当前数据规则不改变

全量离线恢复 MUST 保留 GLIBC 按需激活语义，不按恢复包顺序依次切换宿主运行版本。实现 MUST NOT 添加旧数据迁移、历史格式兼容或伪造缺失共享记录的自动修复。

### Requirement: 离线镜像恢复包括可用环境部署

离线任务选中当前共享 PRoot 镜像时 MUST 在组件载荷安装后运行现有基础环境部署，生成必要运行文件、镜像安装收据与共享 recipe，完成校验后才能把镜像及批次标记成功。未选中共享镜像时 MUST NOT 重建共享环境。

#### Scenario: 选择镜像后创建容器

- **WHEN** 用户从恢复包安装当前共享镜像及相关 Wine 组件
- **THEN** 镜像部署期间显示进度且尚不计入完成数
- **AND** 成功后共享基础环境完整，可进入正常创建 Hangover 或普通 PRoot Wine 容器流程

#### Scenario: 离线准备缺失依赖或部署失败

- **WHEN** 缺少当前镜像、宿主工具、部署失败、取消或进程中断
- **THEN** 不联网补装、不伪造收据、不报告全部成功，停止本次子任务并保留真实失败及清理状态

#### Scenario: 共享记录缺失的就绪状态

- **WHEN** 镜像目录存在但 recipe 或内部安装收据缺失或身份不一致
- **THEN** 设置中的共享环境状态为未完成，不能显示 Ready
